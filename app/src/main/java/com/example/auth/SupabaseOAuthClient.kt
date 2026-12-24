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

data class SupabaseSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long,
    val userId: String,
    val email: String,
    val displayName: String,
)

data class OAuthStartPayload(
    val authorizeUri: Uri,
    val codeVerifier: String,
    val state: String,
)

sealed class OAuthCallbackResult {
    data class Success(val code: String) : OAuthCallbackResult()
    data class Cancelled(val message: String) : OAuthCallbackResult()
    data class Error(val message: String) : OAuthCallbackResult()
}

/**
 * Native Android OAuth 2.0 + PKCE (S256) client for Supabase Auth Google Sign-In.
 *
 * Security boundaries:
 * - Uses ONLY the public Supabase URL, exact custom scheme redirect URI, and public anon key (BuildConfig.SUPABASE_ANON_KEY).
 * - NEVER embeds Google Client Secret or Supabase service_role keys.
 * - NEVER logs tokens, authorization codes, or PKCE verifiers.
 * - Only contacts Supabase Auth endpoints; business records remain strictly on device.
 */
class SupabaseOAuthClient(
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/'),
    private val redirectUri: String = BuildConfig.OAUTH_REDIRECT_URI,
    private val anonKey: String = BuildConfig.SUPABASE_ANON_KEY,
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun isConfigured(): Boolean {
        val key = anonKey.trim()
        return supabaseUrl.startsWith("https://") &&
            key.isNotEmpty() &&
            key != "MY_SUPABASE_ANON_KEY"
    }

    fun isExpectedCallback(uri: Uri?): Boolean {
        if (uri == null) return false
        val expected = Uri.parse(redirectUri)
        return uri.scheme.equals(expected.scheme, ignoreCase = true) &&
            uri.host.equals(expected.host, ignoreCase = true) &&
            uri.path == expected.path
    }

    /**
     * Generates a fresh single-use PKCE verifier/challenge (S256) and CSRF state,
     * and constructs the Supabase /auth/v1/authorize URL for Google OAuth.
     */
    fun createGoogleSignInRequest(): OAuthStartPayload {
        val verifierBytes = CryptoEngine.randomBytes(32)
        val codeVerifier = base64UrlNoPad(verifierBytes)
        val challengeBytes = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        val codeChallenge = base64UrlNoPad(challengeBytes)
        val state = base64UrlNoPad(CryptoEngine.randomBytes(16))

        val authorizeUri = Uri.parse("$supabaseUrl/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", redirectUri)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .build()

        return OAuthStartPayload(
            authorizeUri = authorizeUri,
            codeVerifier = codeVerifier,
            state = state,
        )
    }

    /** Launches the authorize URI in an external browser (Android Custom Tabs / system browser). */
    fun openInBrowser(context: Context, uri: Uri): Result<Unit> = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /**
     * Validates the returned OAuth callback URI, checks error/cancellation params,
     * and validates CSRF state when echoed back by the auth server.
     */
    fun parseCallback(uri: Uri, expectedState: String?): OAuthCallbackResult {
        if (!isExpectedCallback(uri)) {
            return OAuthCallbackResult.Error("Unexpected sign-in callback URL.")
        }

        val error = uri.getQueryParameter("error")
        val errorDesc = uri.getQueryParameter("error_description")
        if (!error.isNullOrBlank()) {
            return if (error.equals("access_denied", ignoreCase = true)) {
                OAuthCallbackResult.Cancelled("Google sign-in was cancelled.")
            } else {
                val friendly = errorDesc?.replace('+', ' ')?.takeIf { it.isNotBlank() } ?: error
                OAuthCallbackResult.Error("Google sign-in failed: $friendly")
            }
        }

        // Check fragment-based errors just in case provider returned error in fragment
        val fragment = uri.fragment.orEmpty()
        if (fragment.contains("error=")) {
            val fragParams = Uri.parse("http://localhost/?$fragment")
            val fErr = fragParams.getQueryParameter("error")
            val fDesc = fragParams.getQueryParameter("error_description")
            return if (fErr.equals("access_denied", ignoreCase = true)) {
                OAuthCallbackResult.Cancelled("Google sign-in was cancelled.")
            } else {
                OAuthCallbackResult.Error("Google sign-in failed: ${fDesc ?: fErr ?: "Unknown error"}")
            }
        }

        val returnedState = uri.getQueryParameter("state")
        if (!expectedState.isNullOrBlank() && !returnedState.isNullOrBlank()) {
            val matches = MessageDigest.isEqual(
                expectedState.toByteArray(Charsets.UTF_8),
                returnedState.toByteArray(Charsets.UTF_8),
            )
            if (!matches) {
                return OAuthCallbackResult.Error("Sign-in verification failed (state mismatch). Please try again.")
            }
        }

        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank()) {
            return OAuthCallbackResult.Error("No authorization code was returned from Google sign-in.")
        }
        return OAuthCallbackResult.Success(code)
    }

    /**
     * Exchanges the authorization code + PKCE code_verifier for a Supabase session.
     */
    suspend fun exchangeCodeForSession(authCode: String, codeVerifier: String): Result<SupabaseSession> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(isConfigured()) {
                    "Add your public SUPABASE_ANON_KEY in AI Studio Secrets to enable Google Sign-In."
                }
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
                require(isConfigured()) { "Supabase anon key is not configured." }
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

    private fun executeSessionRequest(request: Request): SupabaseSession {
        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val msg = runCatching {
                    val obj = JSONObject(rawBody)
                    obj.optString("error_description")
                        .ifBlank { obj.optString("msg") }
                        .ifBlank { obj.optString("error") }
                }.getOrNull().orEmpty().ifBlank { "HTTP ${response.code}" }
                throw IllegalStateException("Supabase sign-in failed: $msg")
            }

            val json = JSONObject(rawBody)
            val accessToken = json.optString("access_token")
            val refreshToken = json.optString("refresh_token")
            if (accessToken.isBlank() || refreshToken.isBlank()) {
                throw IllegalStateException("Incomplete session returned by Supabase Auth.")
            }
            val expiresIn = json.optLong("expires_in", 3600L)
            val expiresAt = (System.currentTimeMillis() / 1000L) + expiresIn

            val userObj = json.optJSONObject("user")
                ?: throw IllegalStateException("No user profile returned by Supabase Auth.")
            val userId = userObj.optString("id")
            val email = userObj.optString("email").trim().lowercase()
            if (userId.isBlank() || email.isBlank()) {
                throw IllegalStateException("Google account email was not provided.")
            }
            val meta = userObj.optJSONObject("user_metadata")
            val displayName = meta?.optString("full_name")?.takeIf { it.isNotBlank() }
                ?: meta?.optString("name")?.takeIf { it.isNotBlank() }
                ?: email.substringBefore("@").replaceFirstChar { it.uppercase() }

            return SupabaseSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtEpochSec = expiresAt,
                userId = userId,
                email = email,
                displayName = displayName,
            )
        }
    }

    private fun base64UrlNoPad(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}
