package com.example

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.auth.AccountAlreadyExistsException
import com.example.auth.AuthCallbackResult
import com.example.auth.AuthFlowType
import com.example.auth.AuthValidation
import com.example.auth.EmailNotVerifiedException
import com.example.auth.PendingDraftCodec
import com.example.auth.PendingWorkspaceDraft
import com.example.auth.RateLimitedException
import com.example.auth.SignUpOutcome
import com.example.auth.SupabaseOAuthClient
import com.example.data.local.ProductEntity
import com.example.data.local.VendraDatabase
import com.example.data.repository.VendraRepository
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VendraEmailAuthVerificationTest {

    private val supabaseUrl = "https://vvpgexianmenycsqayur.supabase.co"
    private val redirectUri = "com.aistudio.vendra.bzklmq://auth/callback"
    private val anonKey = "public-anon-test-key"

    private fun buildClient(handler: (Request, String) -> Response): SupabaseOAuthClient {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val bodyStr = req.body?.let { body ->
                val buf = Buffer()
                body.writeTo(buf)
                buf.readUtf8()
            }.orEmpty()
            handler(req, bodyStr)
        }
        val okHttp = OkHttpClient.Builder().addInterceptor(interceptor).build()
        return SupabaseOAuthClient(
            supabaseUrl = supabaseUrl,
            redirectUri = redirectUri,
            anonKey = anonKey,
            httpClient = okHttp,
            clockMs = { 1_760_000_000_000L },
        )
    }

    private fun jsonResponse(req: Request, code: Int, json: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun validation_enforcesEmailPasswordAndRegistrationRules() {
        assertTrue(AuthValidation.isValidEmail("owner@vendra.co.zw"))
        assertFalse(AuthValidation.isValidEmail("not-an-email"))
        assertNotNull(AuthValidation.validatePassword("short"))
        assertNull(AuthValidation.validatePassword("StrongPass123"))

        assertNotNull(
            AuthValidation.validateRegistration("Chipo", "bad", "StrongPass1", "StrongPass1", "Shop")
        )
        assertNotNull(
            AuthValidation.validateRegistration("Chipo", "chipo@shop.co.zw", "1234567", "1234567", "Shop")
        )
        assertNotNull(
            AuthValidation.validateRegistration("Chipo", "chipo@shop.co.zw", "StrongPass1", "Mismatch1", "Shop")
        )
        assertNotNull(
            AuthValidation.validateRegistration("Chipo", "chipo@shop.co.zw", "StrongPass1", "StrongPass1", "")
        )
        assertNull(
            AuthValidation.validateRegistration("Chipo", "chipo@shop.co.zw", "StrongPass1", "StrongPass1", "Avondale Mart")
        )
    }

    @Test
    fun isConfigured_rejectsServiceSecretAndPlaceholderKeys() {
        val secretClient = SupabaseOAuthClient(supabaseUrl, redirectUri, "sb_secret_never_allow")
        assertFalse(secretClient.isConfigured())

        val placeholderClient = SupabaseOAuthClient(supabaseUrl, redirectUri, "MY_SUPABASE_ANON_KEY")
        assertFalse(placeholderClient.isConfigured())
    }

    @Test
    fun signUpWithEmail_requiresVerificationAndNeverAutoAuthenticatesUnconfirmedUser() = runTest {
        var capturedUrl = ""
        var capturedBody = ""
        val client = buildClient { req, body ->
            capturedUrl = req.url.toString()
            capturedBody = body
            // Simulate even a misconfigured server returning tokens WITHOUT email_confirmed_at!
            jsonResponse(
                req,
                200,
                """
                {
                  "access_token": "should_not_be_trusted",
                  "refresh_token": "should_not_be_trusted",
                  "user": {
                    "id": "user-123",
                    "email": "new@shop.co.zw",
                    "email_confirmed_at": null
                  }
                }
                """.trimIndent(),
            )
        }

        val pkce = client.createPkcePair()
        val result = client.signUpWithEmail(
            email = "New@Shop.co.zw",
            password = "StrongPassword9",
            displayName = "Tinashe",
            phone = "0772000111",
            codeChallenge = pkce.codeChallenge,
        )

        assertTrue(result.isSuccess)
        val outcome = result.getOrThrow()
        assertTrue("Unconfirmed user MUST require verification", outcome is SignUpOutcome.VerificationRequired)
        assertEquals("new@shop.co.zw", (outcome as SignUpOutcome.VerificationRequired).email)
        assertTrue(capturedUrl.startsWith("$supabaseUrl/auth/v1/signup"))
        assertEquals(redirectUri, Uri.parse(capturedUrl).getQueryParameter("redirect_to"))
        assertTrue(capturedBody.contains("\"code_challenge_method\":\"S256\""))
    }

    @Test
    fun signInWithEmail_blocksUnverifiedAndAllowsConfirmedUsers() = runTest {
        var mode = "error_unconfirmed"
        val client = buildClient { req, _ ->
            when (mode) {
                "error_unconfirmed" -> jsonResponse(
                    req,
                    400,
                    """{"error":"email_not_confirmed","error_description":"Email not confirmed"}""",
                )
                "ok_unconfirmed" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "access_token": "tok_a",
                      "refresh_token": "tok_r",
                      "expires_in": 3600,
                      "user": { "id": "u-1", "email": "owner@shop.co.zw", "email_confirmed_at": null }
                    }
                    """.trimIndent(),
                )
                else -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "access_token": "tok_a",
                      "refresh_token": "tok_r",
                      "expires_in": 3600,
                      "user": {
                        "id": "u-1",
                        "email": "owner@shop.co.zw",
                        "email_confirmed_at": "2026-12-24T12:00:00Z",
                        "user_metadata": { "full_name": "Rudo Moyo" }
                      }
                    }
                    """.trimIndent(),
                )
            }
        }

        val errRes = client.signInWithEmail("owner@shop.co.zw", "StrongPass1")
        assertTrue(errRes.exceptionOrNull() is EmailNotVerifiedException)

        mode = "ok_unconfirmed"
        val unconfirmed200 = client.signInWithEmail("owner@shop.co.zw", "StrongPass1")
        assertTrue(unconfirmed200.exceptionOrNull() is EmailNotVerifiedException)

        mode = "ok_confirmed"
        val confirmed = client.signInWithEmail("owner@shop.co.zw", "StrongPass1")
        assertTrue(confirmed.isSuccess)
        assertTrue(confirmed.getOrThrow().emailVerified)
        assertEquals("Rudo Moyo", confirmed.getOrThrow().displayName)
    }

    @Test
    fun parseAuthCallback_handlesExpiredInvalidCancelledDuplicateAndRecoveryLinks() {
        val client = SupabaseOAuthClient(supabaseUrl, redirectUri, anonKey)
        val consumed = mutableSetOf<String>()

        // 1. Expired link (query param)
        val expiredQuery = Uri.parse("$redirectUri?error=access_denied&error_code=otp_expired&error_description=Email+link+is+invalid+or+has+expired")
        assertTrue(client.parseAuthCallback(expiredQuery, null) is AuthCallbackResult.Expired)

        // 2. Expired link (fragment)
        val expiredFrag = Uri.parse("$redirectUri#error=access_denied&error_code=otp_expired&error_description=Link+expired")
        assertTrue(client.parseAuthCallback(expiredFrag, null) is AuthCallbackResult.Expired)

        // 3. User cancellation
        val cancelled = Uri.parse("$redirectUri?error=access_denied&error_description=User+cancelled")
        assertTrue(client.parseAuthCallback(cancelled, null) is AuthCallbackResult.Cancelled)

        // 4. Invalid / wrong scheme / missing params
        assertTrue(client.parseAuthCallback(Uri.parse("https://evil.example/auth/callback?code=abc"), null) is AuthCallbackResult.Invalid)
        assertTrue(client.parseAuthCallback(Uri.parse("$redirectUri"), null) is AuthCallbackResult.Invalid)
        assertTrue(
            client.parseAuthCallback(Uri.parse("$redirectUri?code=abc&state=bad"), expectedState = "good") is AuthCallbackResult.Invalid
        )

        // 5. Single-use token_hash + duplicate replay protection
        val tokenHashUri = Uri.parse("$redirectUri?token_hash=th_single_use_1&type=signup")
        val first = client.parseAuthCallback(tokenHashUri, null, isAlreadyConsumed = { it in consumed })
        assertTrue(first is AuthCallbackResult.TokenHash)
        consumed.add((first as AuthCallbackResult.TokenHash).fingerprint)
        val second = client.parseAuthCallback(tokenHashUri, null, isAlreadyConsumed = { it in consumed })
        assertTrue(second is AuthCallbackResult.Duplicate)

        // 6. Recovery link classification
        val recoveryUri = Uri.parse("$redirectUri?code=rec_code_9&type=recovery")
        val recovery = client.parseAuthCallback(recoveryUri, null)
        assertTrue(recovery is AuthCallbackResult.PkceCode && recovery.flowHint == AuthFlowType.PASSWORD_RECOVERY)

        // 7. Implicit fragment tokens
        val fragUri = Uri.parse("$redirectUri#access_token=at_1&refresh_token=rt_1&expires_in=3600&type=signup")
        assertTrue(client.parseAuthCallback(fragUri, null) is AuthCallbackResult.ImplicitTokens)
    }

    @Test
    fun resendVerificationEmail_cooldownAndRateLimit() = runTest {
        var respondCode = 200
        var capturedUrl = ""
        var capturedBody = ""
        val client = buildClient { req, body ->
            capturedUrl = req.url.toString()
            capturedBody = body
            if (respondCode == 200) jsonResponse(req, 200, "{}")
            else jsonResponse(req, 429, """{"msg":"For security purposes, you can only request this after 60 seconds."}""")
        }

        val ok = client.resendVerificationEmail("owner@shop.co.zw")
        assertTrue(ok.isSuccess)
        assertTrue(capturedUrl.startsWith("$supabaseUrl/auth/v1/resend"))
        assertEquals(redirectUri, Uri.parse(capturedUrl).getQueryParameter("redirect_to"))
        assertTrue(capturedBody.contains("\"type\":\"signup\""))

        respondCode = 429
        val limited = client.resendVerificationEmail("owner@shop.co.zw")
        assertTrue(limited.exceptionOrNull() is RateLimitedException)

        // 60-second cooldown calculation checks
        val now = 1_000_000L
        val until = now + 60_000L
        assertEquals(60L, AuthValidation.remainingCooldownSeconds(until, now))
        assertEquals(25L, AuthValidation.remainingCooldownSeconds(until, now + 35_000L))
        assertEquals(0L, AuthValidation.remainingCooldownSeconds(until, now + 60_000L))
        assertEquals(0L, AuthValidation.remainingCooldownSeconds(until, now + 90_000L))
    }

    @Test
    fun passwordReset_andUpdatePasswordFlow() = runTest {
        var lastMethod = ""
        var lastUrl = ""
        var lastAuth = ""
        var lastBody = ""
        val client = buildClient { req, body ->
            lastMethod = req.method
            lastUrl = req.url.toString()
            lastAuth = req.header("Authorization").orEmpty()
            lastBody = body
            when {
                req.url.encodedPath == "/auth/v1/recover" -> jsonResponse(req, 200, "{}")
                req.url.encodedPath == "/auth/v1/verify" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "access_token": "rec_at",
                      "refresh_token": "rec_rt",
                      "expires_in": 3600,
                      "user": { "id": "u-9", "email": "owner@shop.co.zw", "email_confirmed_at": "2026-12-01T10:00:00Z" }
                    }
                    """.trimIndent(),
                )
                req.url.encodedPath == "/auth/v1/user" && req.method == "PUT" -> jsonResponse(
                    req,
                    200,
                    """{"id":"u-9","email":"owner@shop.co.zw","email_confirmed_at":"2026-12-01T10:00:00Z"}""",
                )
                else -> jsonResponse(req, 404, "{}")
            }
        }

        val pkce = client.createPkcePair()
        val sendReset = client.sendPasswordResetEmail("owner@shop.co.zw", pkce.codeChallenge)
        assertTrue(sendReset.isSuccess)
        assertEquals("POST", lastMethod)
        assertTrue(lastUrl.startsWith("$supabaseUrl/auth/v1/recover"))
        assertEquals(redirectUri, Uri.parse(lastUrl).getQueryParameter("redirect_to"))

        val verified = client.verifyTokenHash("rec_token_hash", "recovery")
        assertTrue(verified.isSuccess)
        assertEquals("rec_at", verified.getOrThrow().accessToken)

        // Short password rejected before hitting network
        assertTrue(client.updatePassword("rec_at", "short").isFailure)

        val updated = client.updatePassword("rec_at", "NewSecurePass!9")
        assertTrue(updated.isSuccess)
        assertEquals("PUT", lastMethod)
        assertEquals("Bearer rec_at", lastAuth)
        assertTrue(lastBody.contains("NewSecurePass!9"))
    }

    @Test
    fun pendingDraftCodec_neverStoresPasswordsAndPreservesLocalRecords() = runTest {
        val draft = PendingWorkspaceDraft(
            displayName = "Farai",
            email = "farai@mart.co.zw",
            phone = "0772111222",
            workspaceName = "Farai Mart",
            businessType = "Retail Shop",
            baseCurrency = "USD",
            seedSampleData = false,
        )
        val encoded = PendingDraftCodec.encode(draft)
        assertFalse(encoded.lowercase().contains("password"))
        assertEquals(draft, PendingDraftCodec.decode(encoded))

        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            VendraDatabase::class.java,
        ).allowMainThreadQueries().build()

        try {
            val repo = VendraRepository(db)
            val first = repo.linkOrCreateVerifiedAccount(draft.email, draft.displayName, draft).getOrThrow()
            val ws = first.second.first()
            assertEquals("Farai Mart", ws.name)

            // Store a real local business record
            repo.saveProduct(
                ProductEntity(
                    id = "prod-preserve",
                    workspaceId = ws.id,
                    name = "Cooking Oil 2L",
                    priceMinor = 420,
                    costMinor = 310,
                    stockQty = 15,
                    createdAtUtc = System.currentTimeMillis(),
                )
            )

            // Re-linking after sign-out / password reset must preserve 100% of local records
            val second = repo.linkOrCreateVerifiedAccount(draft.email, draft.displayName, null).getOrThrow()
            assertEquals(first.first.id, second.first.id)
            assertEquals(ws.id, second.second.first().id)
            val snapshot = repo.captureWorkspaceSnapshot(ws.id)
            assertEquals(1, snapshot.products.size)
            assertEquals("Cooking Oil 2L", snapshot.products.first().name)
        } finally {
            db.close()
        }
    }

    @Test
    fun signUpWithEmail_detectsAlreadyRegisteredAccountsAcrossErrorAndObfuscatedResponses() = runTest {
        var mode = "http_422"
        val client = buildClient { req, _ ->
            when (mode) {
                "http_422" -> jsonResponse(
                    req,
                    422,
                    """{"code":"user_already_exists","msg":"User already registered"}""",
                )
                "http_400" -> jsonResponse(
                    req,
                    400,
                    """{"error_code":"email_exists","error_description":"A user with this email address has already been registered"}""",
                )
                "obfuscated_200" -> jsonResponse(
                    req,
                    200,
                    """{"id":"existing-id","email":"taken@shop.co.zw","identities":[]}""",
                )
                else -> jsonResponse(
                    req,
                    200,
                    """{"user":{"id":"fresh-id","email":"fresh@shop.co.zw","identities":[{"id":"id-1"}]}}""",
                )
            }
        }

        // 1. Explicit 422 user_already_exists
        val r422 = client.signUpWithEmail("Taken@Shop.co.zw", "StrongPass1!", "Ada", "", null)
        val e422 = r422.exceptionOrNull()
        assertTrue(e422 is AccountAlreadyExistsException)
        assertEquals("taken@shop.co.zw", (e422 as AccountAlreadyExistsException).email)

        // 2. Explicit 400 email_exists
        mode = "http_400"
        val r400 = client.signUpWithEmail("taken@shop.co.zw", "StrongPass1!", "Ada", "", null)
        assertTrue(r400.exceptionOrNull() is AccountAlreadyExistsException)

        // 3. Supabase HTTP 200 obfuscated empty identities array
        mode = "obfuscated_200"
        val rObf = client.signUpWithEmail("taken@shop.co.zw", "StrongPass1!", "Ada", "", null)
        val eObf = rObf.exceptionOrNull()
        assertTrue(eObf is AccountAlreadyExistsException)
        assertTrue(eObf!!.message!!.contains("Sign In", ignoreCase = true))

        // 4. Genuine new signup with non-empty identities proceeds to verification
        mode = "fresh_200"
        val rFresh = client.signUpWithEmail("fresh@shop.co.zw", "StrongPass1!", "Ada", "", null)
        assertTrue(rFresh.isSuccess)
        assertTrue(rFresh.getOrThrow() is SignUpOutcome.VerificationRequired)

        // 5. Local Room account lookup finds existing account case-insensitively
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            VendraDatabase::class.java,
        ).allowMainThreadQueries().build()
        try {
            val repo = VendraRepository(db)
            val draft = PendingWorkspaceDraft("Ada", "taken@shop.co.zw", "", "Ada Shop", "Retail", "USD", false)
            repo.linkOrCreateVerifiedAccount("taken@shop.co.zw", "Ada", draft).getOrThrow()
            assertNotNull(repo.getAccountByEmail("TAKEN@SHOP.CO.ZW"))
            assertNull(repo.getAccountByEmail("brandnew@shop.co.zw"))
        } finally {
            db.close()
        }
    }
}
