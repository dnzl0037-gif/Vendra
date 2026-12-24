package com.example

import android.net.Uri
import android.util.Base64
import com.example.auth.OAuthCallbackResult
import com.example.auth.SupabaseOAuthClient
import com.example.backup.EncryptedBackupManager
import com.example.data.local.*
import com.example.data.repository.WorkspaceBackupData
import com.example.security.CryptoEngine
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VendraSecurityAndOAuthTest {

    @Test
    fun cryptoEngine_pbkdf2AndAesGcmRoundTrip() {
        val salt = CryptoEngine.generateSalt()
        val hash = CryptoEngine.hashPassword("SecurePass123", salt)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)

        assertTrue(CryptoEngine.verifyPassword("SecurePass123", saltB64, hash))
        assertFalse(CryptoEngine.verifyPassword("WrongPass", saltB64, hash))

        val key = CryptoEngine.deriveKey("BackupPass!9".toCharArray(), salt, 10_000)
        val secret = "VENDRA ledger integrity payload".toByteArray(Charsets.UTF_8)
        val encrypted = CryptoEngine.encryptAesGcm(secret, key)
        val decrypted = CryptoEngine.decryptAesGcm(encrypted.ivBase64, encrypted.ciphertextBase64, key)
        assertArrayEquals(secret, decrypted)
    }

    @Test
    fun encryptedBackup_roundTripAndTamperRejection() {
        val now = System.currentTimeMillis()
        val ws = WorkspaceEntity(
            id = "ws-1",
            accountId = "acc-1",
            name = "Test Shop",
            businessType = "Retail",
            baseCurrency = "USD",
            secondaryCurrency = "ZiG",
            exchangeRateMicros = 26_500_000L,
            createdAtUtc = now,
        )
        val backupData = WorkspaceBackupData(
            workspace = ws,
            products = listOf(ProductEntity("p-1", ws.id, "Mazoe 2L", priceMinor = 450, costMinor = 320, stockQty = 12, createdAtUtc = now)),
            customers = listOf(CustomerEntity("c-1", ws.id, "Chipo Ncube", "+263772000111", createdAtUtc = now)),
            suppliers = emptyList(),
            staff = emptyList(),
            sales = listOf(SaleEntity("s-1", ws.id, "VND-1001", "c-1", "Chipo Ncube", "USD", 900, 0, 0, 900, 900, SaleStatus.PAID, createdAtUtc = now)),
            saleLineItems = listOf(SaleLineItemEntity("li-1", "s-1", "p-1", "Mazoe 2L", 2, 450, 320, 900, false)),
            payments = listOf(PaymentEntity("pay-1", ws.id, "s-1", 900, "USD", PaymentMethod.ECOCASH, "MP123", "", now)),
            inventoryMovements = emptyList(),
            expenses = emptyList(),
            invoices = emptyList(),
            invoiceLineItems = emptyList(),
        )

        val encrypted = EncryptedBackupManager.createEncryptedBackup(backupData, "StrongPass#2026")
        assertFalse("Plaintext business name must not leak into encrypted backup", encrypted.contains("Mazoe 2L"))
        assertFalse("Plaintext customer name must not leak into encrypted backup", encrypted.contains("Chipo Ncube"))

        val restored = EncryptedBackupManager.decryptAndValidateBackup(encrypted, "StrongPass#2026")
        assertTrue(restored.isSuccess)
        val data = restored.getOrThrow()
        assertEquals("Test Shop", data.workspace.name)
        assertEquals(1, data.products.size)
        assertEquals(900L, data.sales.first().totalMinor)

        // Wrong passphrase must fail cleanly
        assertTrue(EncryptedBackupManager.decryptAndValidateBackup(encrypted, "WrongPassphrase").isFailure)

        // Corrupted JSON must fail cleanly
        assertTrue(EncryptedBackupManager.decryptAndValidateBackup("{not valid json", "StrongPass#2026").isFailure)

        // Short passphrase rejected on export
        assertThrows(IllegalArgumentException::class.java) {
            EncryptedBackupManager.createEncryptedBackup(backupData, "123")
        }
    }

    @Test
    fun supabaseOAuthClient_buildsExactPkceAuthorizeUrl() {
        val client = SupabaseOAuthClient(
            supabaseUrl = "https://vvpgexianmenycsqayur.supabase.co",
            redirectUri = "com.aistudio.vendra.bzklmq://auth/callback",
            anonKey = "public-anon-test-key",
        )
        assertTrue(client.isConfigured())

        val req = client.createGoogleSignInRequest()
        assertEquals("https", req.authorizeUri.scheme)
        assertEquals("vvpgexianmenycsqayur.supabase.co", req.authorizeUri.host)
        assertEquals("/auth/v1/authorize", req.authorizeUri.path)
        assertEquals("google", req.authorizeUri.getQueryParameter("provider"))
        assertEquals("com.aistudio.vendra.bzklmq://auth/callback", req.authorizeUri.getQueryParameter("redirect_to"))
        assertEquals("S256", req.authorizeUri.getQueryParameter("code_challenge_method"))
        assertFalse(req.authorizeUri.getQueryParameter("code_challenge").isNullOrBlank())
        assertTrue(req.codeVerifier.length >= 43)
    }

    @Test
    fun supabaseOAuthClient_parsesCallbackResultsAndRejectsMismatches() {
        val client = SupabaseOAuthClient(
            supabaseUrl = "https://vvpgexianmenycsqayur.supabase.co",
            redirectUri = "com.aistudio.vendra.bzklmq://auth/callback",
            anonKey = "public-anon-test-key",
        )

        val okUri = Uri.parse("com.aistudio.vendra.bzklmq://auth/callback?code=auth_code_123&state=state_abc")
        assertTrue(client.isExpectedCallback(okUri))
        val ok = client.parseCallback(okUri, "state_abc")
        assertTrue(ok is OAuthCallbackResult.Success && ok.code == "auth_code_123")

        val mismatchUri = Uri.parse("com.aistudio.vendra.bzklmq://auth/callback?code=auth_code_123&state=tampered")
        assertTrue(client.parseCallback(mismatchUri, "state_abc") is OAuthCallbackResult.Error)

        val cancelUri = Uri.parse("com.aistudio.vendra.bzklmq://auth/callback?error=access_denied&error_description=User+cancelled")
        assertTrue(client.parseCallback(cancelUri, "state_abc") is OAuthCallbackResult.Cancelled)

        val noCodeUri = Uri.parse("com.aistudio.vendra.bzklmq://auth/callback?state=state_abc")
        assertTrue(client.parseCallback(noCodeUri, "state_abc") is OAuthCallbackResult.Error)

        val wrongHostUri = Uri.parse("com.aistudio.vendra.bzklmq://other/callback?code=123")
        assertFalse(client.isExpectedCallback(wrongHostUri))
        assertTrue(client.parseCallback(wrongHostUri, null) is OAuthCallbackResult.Error)
    }
}
