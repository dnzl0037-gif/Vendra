package com.example.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.example.BuildConfig
import com.example.security.CryptoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Native Android Supabase Auth client supporting:
 * - Google OAuth 2.0 + PKCE (S256)
 * - Email/password registration with mandatory email verification
 * - Single-use email verification links (PKCE code, token_hash, and fragment token verification)
 * - Resend verification email
 * - Forgot password & reset password recovery
 *
 * Security boundaries:
 * - Uses ONLY public Supabase URL, exact custom scheme redirect URI, and public anon/publishable key.
 * - NEVER embeds Google Client Secret or Supabase service_role / sb_secret_* keys.
 * - NEVER authenticates a user whose email is unconfirmed.
 * - NEVER logs tokens, passwords, authorization codes, or PKCE verifiers.
 */
class SupabaseOAuthClient(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/'),
    private val redirectUri: String = BuildConfig.OAUTH_REDIRECT_URI,
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun isConfigured(): Boolean {
        val key = anonKey.trim()
        return supabaseUrl.startsWith("https://") &&
            key.isNotEmpty() &&
            key != "MY_SUPABASE_ANON_KEY" &&
            !key.startsWith("sb_secret_")
    }

    fun isExpectedCallback(uri: Uri?): Boolean {
        if (uri == null) return false
        val expected = Uri.parse(redirectUri)
        return uri.scheme.equals(expected.scheme, ignoreCase = true) &&
            uri.host.equals(expected.host, ignoreCase = true) &&
            uri.path == expected.path
    }

    fun createPkcePair(): PkcePair {
        val verifierBytes = CryptoEngine.randomBytes(32)
        val codeVerifier = base64UrlNoPad(verifierBytes)
        val challengeBytes = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        val codeChallenge = base64UrlNoPad(challengeBytes)
        val state = base64UrlNoPad(CryptoEngine.randomBytes(16))
        return PkcePair(
            codeVerifier = codeVerifier,
            codeChallenge = codeChallenge,
            state = state,
        )
    }

    fun createGoogleSignInRequest(): OAuthStartPayload {
        val pkce = createPkcePair()
        val authorizeUri = Uri.parse("$supabaseUrl/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", redirectUri)
            .appendQueryParameter("code_challenge", pkce.codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", pkce.state)
            .build()

        return OAuthStartPayload(
            authorizeUri = authorizeUri,
            codeVerifier = pkce.codeVerifier,
            state = pkce.state,
        )
    }

    fun openInBrowser(context: Context, uri: Uri): Result<Unit> = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /** Legacy Google OAuth callback helper preserved for compatibility with existing callers and tests. */
    fun parseCallback(uri: Uri, expectedState: String?): OAuthCallbackResult =
        when (val res = parseAuthCallback(uri, expectedState, AuthFlowType.GOOGLE)) {
            is AuthCallbackResult.PkceCode -> OAuthCallbackResult.Success(res.code)
            is AuthCallbackResult.Cancelled -> OAuthCallbackResult.Cancelled(res.message)
            is AuthCallbackResult.Expired -> OAuthCallbackResult.Error(res.message)
            is AuthCallbackResult.Duplicate -> OAuthCallbackResult.Error(res.message)
            is AuthCallbackResult.Invalid -> OAuthCallbackResult.Error(res.message)
            is AuthCallbackResult.TokenHash -> OAuthCallbackResult.Error("Unexpected token callback for Google sign-in.")
            is AuthCallbackResult.ImplicitTokens -> OAuthCallbackResult.Error("Unexpected fragment callback for Google sign-in.")
        }

    /**
     * Parses and validates any Supabase Auth callback returning to
     * `com.aistudio.vendra.bzklmq://auth/callback`, handling errors, expired links,
     * cancellation, CSRF state checks, duplicate replay checks, PKCE codes, token_hash,
     * and fragment-based tokens.
     */
    fun parseAuthCallback(
        uri: Uri,
        expectedState: String?,
        pendingFlow: AuthFlowType? = null,
        isAlreadyConsumed: (String) -> Boolean = { false },
    ): AuthCallbackResult {
        if (!isExpectedCallback(uri)) {
            return AuthCallbackResult.Invalid("Unexpected callback URL.")
        }

        val fragParams = uri.fragment?.takeIf { it.isNotBlank() }?.let {
            Uri.parse("http://localhost/?$it")
        }

        val error = uri.getQueryParameter("error") ?: fragParams?.getQueryParameter("error")
        val errorCode = uri.getQueryParameter("error_code") ?: fragParams?.getQueryParameter("error_code")
        val errorDesc = (uri.getQueryParameter("error_description") ?: fragParams?.getQueryParameter("error_description"))
            ?.replace('+', ' ')
            ?.trim()

        if (!error.isNullOrBlank() || !errorCode.isNullOrBlank()) {
            val combined = "${error.orEmpty()} ${errorCode.orEmpty()} ${errorDesc.orEmpty()}".lowercase()
            return when {
                combined.contains("otp_expired") || combined.contains("expired") ->
                    AuthCallbackResult.Expired(
                        "This verification or reset link has expired. Please request a new email link."
                    )
                error.equals("access_denied", ignoreCase = true) && !combined.contains("invalid") ->
                    AuthCallbackResult.Cancelled("Authentication was cancelled.")
                else ->
                    AuthCallbackResult.Invalid(
                        errorDesc?.takeIf { it.isNotBlank() }
                            ?: "The link is invalid or could not be verified. Please request a new link."
                    )
            }
        }

        val typeParam = (uri.getQueryParameter("type") ?: fragParams?.getQueryParameter("type"))
            ?.trim()?.lowercase().orEmpty()

        val flowHint = when (typeParam) {
            "recovery" -> AuthFlowType.PASSWORD_RECOVERY
            "signup", "email", "email_change" -> AuthFlowType.EMAIL_VERIFY
            else -> pendingFlow
        }

        // 1. Check CSRF state if present on callback and expected locally
        val returnedState = uri.getQueryParameter("state") ?: fragParams?.getQueryParameter("state")
        if (!expectedState.isNullOrBlank() && !returnedState.isNullOrBlank()) {
            val matches = MessageDigest.isEqual(
                expectedState.toByteArray(Charsets.UTF_8),
                returnedState.toByteArray(Charsets.UTF_8),
            )
            if (!matches) {
                return AuthCallbackResult.Invalid(
                    "Link verification failed (security check mismatch). Please start again from VENDRA."
                )
            }
        }

        // 2. Single-use token_hash flow (works across devices/email clients)
        val tokenHash = uri.getQueryParameter("token_hash") ?: fragParams?.getQueryParameter("token_hash")
        if (!tokenHash.isNullOrBlank()) {
            val fingerprint = CryptoEngine.sha256Hex("token_hash:$tokenHash".toByteArray(Charsets.UTF_8))
            if (isAlreadyConsumed(fingerprint)) {
                return AuthCallbackResult.Duplicate("This verification link has already been used.")
            }
            val safeType = when (typeParam) {
                "signup", "email", "email_change", "recovery" -> typeParam
                else -> if (pendingFlow == AuthFlowType.PASSWORD_RECOVERY) "recovery" else "email"
            }
            return AuthCallbackResult.TokenHash(tokenHash, safeType, fingerprint)
        }

        // 3. PKCE authorization code flow
        val code = uri.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            val fingerprint = CryptoEngine.sha256Hex("code:$code".toByteArray(Charsets.UTF_8))
            if (isAlreadyConsumed(fingerprint)) {
                return AuthCallbackResult.Duplicate("This sign-in or verification link has already been used.")
            }
            return AuthCallbackResult.PkceCode(code, flowHint, fingerprint)
        }

        // 4. Implicit fragment tokens (e.g. default Supabase template redirect)
        val accessToken = fragParams?.getQueryParameter("access_token")
        val refreshToken = fragParams?.getQueryParameter("refresh_token")
        if (!accessToken.isNullOrBlank()) {
            val fingerprint = CryptoEngine.sha256Hex("access:$accessToken".toByteArray(Charsets.UTF_8))
            if (isAlreadyConsumed(fingerprint)) {
                return AuthCallbackResult.Duplicate("This verification link has already been used.")
            }
            val expiresIn = fragParams.getQueryParameter("expires_in")?.toLongOrNull() ?: 3600L
            return AuthCallbackResult.ImplicitTokens(
                accessToken = accessToken,
                refreshToken = refreshToken.orEmpty(),
                expiresInSec = expiresIn,
                type = typeParam.ifBlank {
                    if (pendingFlow == AuthFlowType.PASSWORD_RECOVERY) "recovery" else "signup"
                },
                fingerprint = fingerprint,
            )
        }

        return AuthCallbackResult.Invalid("No verification token or authorization code was found in the link.")
    }

    /**
     * Registers a new email/password account in Supabase Auth with mandatory email confirmation.
     * Even if a misconfigured project ever returned session tokens on signup, unconfirmed users
     * are NEVER returned as VerifiedSession.
     */
    suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String,
        phone: String,
        codeChallenge: String? = null,
    ): Result<SignUpOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            requireConfigured()
            val cleanEmail = AuthValidation.normalizeEmail(email)
            val dataObj = JSONObject()
                .put("full_name", displayName.trim())
                .put("name", displayName.trim())
                .put("phone", phone.trim())

            val payload = JSONObject()
                .put("email", cleanEmail)
                .put("password", password)
                .put("data", dataObj)

            if (!codeChallenge.isNullOrBlank()) {
                payload.put("code_challenge", codeChallenge)
                payload.put("code_challenge_method", "S256")
            }

            val url = Uri.parse("$supabaseUrl/auth/v1/signup").buildUpon()
                .appendQueryParameter("redirect_to", redirectUri)
                .build()
                .toString()

            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("apikey", anonKey)
                .header("Content-Type", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapAuthError(
                        statusCode = response.code,
                        rawBody = rawBody,
                        defaultPrefix = "Account creation failed",
                        emailHint = cleanEmail,
                    )
                }

                val json = if (rawBody.isBlank()) JSONObject() else JSONObject(rawBody)
                val userObj = json.optJSONObject("user") ?: json

                // When email confirmation is enabled, Supabase may return HTTP 200 with an empty
                // identities array instead of HTTP 400/422 for an already-registered email.
                val identities = userObj.optJSONArray("identities")
                if (identities != null && identities.length() == 0) {
                    throw AccountAlreadyExistsException(
                        email = cleanEmail,
                        message = "An account with $cleanEmail is already registered. We redirected you to Sign In.",
                    )
                }

                val userId = userObj.optString("id").takeIf { it.isNotBlank() }
                val confirmedAt = extractConfirmedAt(userObj)

                // Mandatory confirmation gate: refuse to auto-authenticate unverified accounts.
                val accessToken = json.optString("access_token")
                val refreshToken = json.optString("refresh_token")
                if (confirmedAt != null && accessToken.isNotBlank() && refreshToken.isNotBlank() && userId != null) {
                    SignUpOutcome.VerifiedSession(parseSessionJson(json))
                } else {
                    SignUpOutcome.VerificationRequired(
                        email = cleanEmail,
                        userId = userId,
                        message = "We sent a verification link to $cleanEmail. Verify your email before signing in.",
                    )
                }
            }
        }
    }

    /** Signs in with email/password via Supabase Auth, blocking any unverified email account. */
    suspend fun signInWithEmail(email: String, password: String): Result<SupabaseSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireConfigured()
                val cleanEmail = AuthValidation.normalizeEmail(email)
                val payload = JSONObject()
                    .put("email", cleanEmail)
                    .put("password", password)
                    .toString()

                val request = Request.Builder()
                    .url("$supabaseUrl/auth/v1/token?grant_type=password")
                    .post(payload.toRequestBody(jsonMediaType))
                    .header("apikey", anonKey)
                    .header("Content-Type", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val lower = rawBody.lowercase()
                        if (lower.contains("email_not_confirmed") || lower.contains("email not confirmed")) {
                            throw EmailNotVerifiedException(
                                email = cleanEmail,
                                message = "Your email address isn't verified yet. Check your inbox or resend the verification email.",
                            )
                        }
                        throw mapAuthError(response.code, rawBody, defaultPrefix = "Sign-in failed")
                    }
                    val session = parseSessionJson(JSONObject(rawBody))
                    if (!session.emailVerified) {
                        throw EmailNotVerifiedException(
                            email = session.email,
                            message = "Your email address isn't verified yet. Please verify it before accessing VENDRA.",
                        )
                    }
                    session
                }
            }
        }

    /** Requests Supabase to send a fresh single-use verification link email. */
    suspend fun resendVerificationEmail(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requireConfigured()
            val cleanEmail = AuthValidation.normalizeEmail(email)
            val payload = JSONObject()
                .put("type", "signup")
                .put("email", cleanEmail)
                .toString()

            val url = Uri.parse("$supabaseUrl/auth/v1/resend").buildUpon()
                .appendQueryParameter("redirect_to", redirectUri)
                .build()
                .toString()

            val request = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(jsonMediaType))
                .header("apikey", anonKey)
                .header("Content-Type", "application/json")
                .build()

            executeVoidAuthRequest(request, "Could not resend verification email")
        }
    }

    /** Requests Supabase to send a single-use password reset link returning to VENDRA's deep link. */
    suspend fun sendPasswordResetEmail(
        email: String,
        codeChallenge: String? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requireConfigured()
            val cleanEmail = AuthValidation.normalizeEmail(email)
            val payload = JSONObject().put("email", cleanEmail)
            if (!codeChallenge.isNullOrBlank()) {
                payload.put("code_challenge", codeChallenge)
                payload.put("code_challenge_method", "S256")
            }

            val url = Uri.parse("$supabaseUrl/auth/v1/recover").buildUpon()
                .appendQueryParameter("redirect_to", redirectUri)
                .build()
                .toString()

            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("apikey", anonKey)
                .header("Content-Type", "application/json")
                .build()

            executeVoidAuthRequest(request, "Could not send password reset email")
        }
    }

    /** Verifies a single-use Supabase token_hash (works even across devices or email clients). */
    suspend fun verifyTokenHash(tokenHash: String, type: String): Result<SupabaseSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireConfigured()
                val payload = JSONObject()
                    .put("token_hash", tokenHash)
                    .put("type", type)
                    .toString()

                val request = Request.Builder()
                    .url("$supabaseUrl/auth/v1/verify")
                    .post(payload.toRequestBody(jsonMediaType))
                    .header("apikey", anonKey)
                    .header("Content-Type", "application/json")
                    .build()

                executeSessionRequest(request)
            }
        }

    /** Validates an access token with Supabase Auth and returns verified user metadata. */
    suspend fun fetchUserWithToken(
        accessToken: String,
        refreshToken: String,
        expiresInSec: Long,
    ): Result<SupabaseSession> = withContext(Dispatchers.IO) {
        runCatching {
            requireConfigured()
            val request = Request.Builder()
                .url("$supabaseUrl/auth/v1/user")
                .get()
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $accessToken")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw mapAuthError(response.code, rawBody, defaultPrefix = "Could not verify session")
                }
                val userObj = JSONObject(rawBody)
                buildSessionFromUser(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtEpochSec = (clockMs() / 1000L) + expiresInSec,
                    userObj = userObj,
                )
            }
        }
    }

    /** Updates the user's password using a verified recovery or active session access token. */
    suspend fun updatePassword(accessToken: String, newPassword: String): Result<SupabaseSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireConfigured()
                val validationError = AuthValidation.validatePassword(newPassword)
                require(validationError == null) { validationError ?: "Invalid password." }

                val payload = JSONObject()
                    .put("password", newPassword)
                    .toString()

                val request = Request.Builder()
                    .url("$supabaseUrl/auth/v1/user")
                    .put(payload.toRequestBody(jsonMediaType))
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $accessToken")
                    .header("Content-Type", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw mapAuthError(response.code, rawBody, defaultPrefix = "Could not update password")
                    }
                    val userObj = JSONObject(rawBody)
                    buildSessionFromUser(
                        accessToken = accessToken,
                        refreshToken = "",
                        expiresAtEpochSec = (clockMs() / 1000L) + 3600L,
                        userObj = userObj,
                    )
                }
            }
        }

    /** Exchanges a PKCE authorization code + verifier for a Supabase session. */
    suspend fun exchangeCodeForSession(authCode: String, codeVerifier: String): Result<SupabaseSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireConfigured()
                val payload = JSONObject()
                    .put("auth_code", authCode)
                    .put("code_verifier", codeVerifier)
                    .toString()

                val request = Request.Builder()
                    .url("$supabaseUrl/auth/v1/token?grant_type=pkce")
                    .post(payload.toRequestBody(jsonMediaType))
                    .header("apikey", anonKey)
                    .header("Content-Type", "application/json")
                    .build()

                executeSessionRequest(request)
            }
        }

    /** Refreshes an expired Supabase session using the stored refresh token. */
    suspend fun refreshSession(refreshToken: String): Result<SupabaseSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                requireConfigured()
                val payload = JSONObject()
                    .put("refresh_token", refreshToken)
                    .toString()

                val request = Request.Builder()
                    .url("$supabaseUrl/auth/v1/token?grant_type=refresh_token")
                    .post(payload.toRequestBody(jsonMediaType))
                    .header("apikey", anonKey)
                    .header("Content-Type", "application/json")
                    .build()

                executeSessionRequest(request)
            }
        }

    /** Best-effort remote session revocation on logout; never blocks local sign-out. */
    suspend fun revokeSession(accessToken: String) = withContext(Dispatchers.IO) {
        if (!isConfigured() || accessToken.isBlank()) return@withContext
        runCatching {
            val request = Request.Builder()
                .url("$supabaseUrl/auth/v1/logout")
                .post("{}".toRequestBody(jsonMediaType))
                .header("apikey", anonKey)
                .header("Authorization", "Bearer $accessToken")
                .build()
            httpClient.newCall(request).execute().close()
        }
    }

    /**
     * Requests permanent deletion of the currently authenticated user's Supabase Auth account
     * via the self-service `delete_own_account` SECURITY DEFINER RPC (verified by `auth.uid()`).
     * Never embeds or transmits any service_role key on the client.
     */
    suspend fun deleteOwnAccount(accessToken: String): RemoteAccountDeleteResult =
        withContext(Dispatchers.IO) {
            if (!isConfigured() || accessToken.isBlank()) {
                return@withContext RemoteAccountDeleteResult.Failed("Remote authentication is unavailable.")
            }
            try {
                val request = Request.Builder()
                    .url("$supabaseUrl/rest/v1/rpc/delete_own_account")
                    .post("{}".toRequestBody(jsonMediaType))
                    .header("apikey", anonKey)
                    .header("Authorization", "Bearer $accessToken")
                    .header("Content-Type", "application/json")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    when {
                        response.isSuccessful -> RemoteAccountDeleteResult.Deleted
                        response.code == 404 -> RemoteAccountDeleteResult.EndpointUnavailable(response.code)
                        else -> {
                            val body = response.body?.string().orEmpty()
                            val mapped = mapAuthError(response.code, body, "Cloud account deletion failed")
                            RemoteAccountDeleteResult.Failed(mapped.message ?: "Cloud account deletion failed.")
                        }
                    }
                }
            } catch (e: Exception) {
                RemoteAccountDeleteResult.Failed(e.message ?: "Could not reach Supabase Auth.")
            }
        }

    private fun requireConfigured() {
        require(isConfigured()) {
            "Add your public SUPABASE_ANON_KEY in Secrets to enable Supabase authentication."
        }
    }

    private fun executeVoidAuthRequest(request: Request, errorPrefix: String) {
        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw mapAuthError(response.code, rawBody, errorPrefix)
            }
        }
    }

    private fun executeSessionRequest(request: Request): SupabaseSession {
        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw mapAuthError(response.code, rawBody, "Authentication failed")
            }
            return parseSessionJson(JSONObject(rawBody))
        }
    }

    private fun parseSessionJson(json: JSONObject): SupabaseSession {
        val accessToken = json.optString("access_token")
        val refreshToken = json.optString("refresh_token")
        if (accessToken.isBlank() || refreshToken.isBlank()) {
            throw IllegalStateException("Incomplete session returned by Supabase Auth.")
        }
        val expiresIn = json.optLong("expires_in", 3600L)
        val expiresAt = (clockMs() / 1000L) + expiresIn
        val userObj = json.optJSONObject("user")
            ?: throw IllegalStateException("No user profile returned by Supabase Auth.")
        return buildSessionFromUser(accessToken, refreshToken, expiresAt, userObj)
    }

    private fun buildSessionFromUser(
        accessToken: String,
        refreshToken: String,
        expiresAtEpochSec: Long,
        userObj: JSONObject,
    ): SupabaseSession {
        val userId = userObj.optString("id")
        val email = AuthValidation.normalizeEmail(userObj.optString("email"))
        if (userId.isBlank() || email.isBlank()) {
            throw IllegalStateException("Account email was not returned by Supabase Auth.")
        }
        val confirmedAt = extractConfirmedAt(userObj)
        val meta = userObj.optJSONObject("user_metadata")
        val displayName = meta?.optString("full_name")?.takeIf { it.isNotBlank() }
            ?: meta?.optString("name")?.takeIf { it.isNotBlank() }
            ?: email.substringBefore("@").replaceFirstChar { it.uppercase() }

        return SupabaseSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSec = expiresAtEpochSec,
            userId = userId,
            email = email,
            displayName = displayName,
            emailVerified = confirmedAt != null,
            emailConfirmedAt = confirmedAt,
        )
    }

    private fun extractConfirmedAt(userObj: JSONObject): String? {
        val emailConfirmed = userObj.optString("email_confirmed_at")
            .takeIf { it.isNotBlank() && it != "null" }
        val confirmed = userObj.optString("confirmed_at")
            .takeIf { it.isNotBlank() && it != "null" }
        return emailConfirmed ?: confirmed
    }

    private fun mapAuthError(
        statusCode: Int,
        rawBody: String,
        defaultPrefix: String,
        emailHint: String = "",
    ): Exception {
        var errorCode = ""
        val parsed = runCatching {
            val obj = JSONObject(rawBody)
            errorCode = obj.optString("error_code").ifBlank { obj.optString("code") }
            obj.optString("error_description")
                .ifBlank { obj.optString("msg") }
                .ifBlank { obj.optString("message") }
                .ifBlank { obj.optString("error") }
        }.getOrNull().orEmpty()

        val lower = "$errorCode $parsed $rawBody".lowercase()
        if (statusCode == 429 || lower.contains("rate limit") || lower.contains("too many requests")) {
            return RateLimitedException("Too many requests. Please wait a minute before trying again.")
        }
        val isDuplicateAccount = lower.contains("user_already_exists") ||
            lower.contains("email_exists") ||
            lower.contains("user already registered") ||
            lower.contains("already been registered") ||
            lower.contains("email address already exists") ||
            lower.contains("account with this email already exists")
        if (isDuplicateAccount) {
            val msg = if (emailHint.isNotBlank()) {
                "An account with $emailHint is already registered. We redirected you to Sign In."
            } else {
                "An account with this email is already registered. Please sign in instead."
            }
            return AccountAlreadyExistsException(email = emailHint, message = msg)
        }
        val friendly = when {
            lower.contains("invalid login credentials") -> "Incorrect email or password."
            lower.contains("otp_expired") || lower.contains("expired") ->
                "This link has expired. Please request a new email."
            lower.contains("same password") ->
                "Please choose a new password different from your current one."
            parsed.isNotBlank() -> "$defaultPrefix: $parsed"
            else -> "$defaultPrefix (HTTP $statusCode)."
        }
        return IllegalStateException(friendly)
    }

    private fun base64UrlNoPad(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    companion object {
        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
}
