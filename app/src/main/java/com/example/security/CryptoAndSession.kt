package com.example.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives using established JCA/Android Keystore APIs.
 * Never invents custom cryptography or hardcodes encryption keys.
 */
object CryptoEngine {
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    const val PASSWORD_ITERATIONS = 65_536
    const val BACKUP_ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private const val SALT_BYTES = 16

    fun randomBytes(count: Int): ByteArray {
        val out = ByteArray(count)
        SecureRandom().nextBytes(out)
        return out
    }

    fun generateSalt(): ByteArray = randomBytes(SALT_BYTES)

    fun deriveKey(secret: CharArray, salt: ByteArray, iterations: Int = PASSWORD_ITERATIONS): ByteArray {
        val spec = PBEKeySpec(secret, salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun hashPassword(password: String, salt: ByteArray): String {
        val derived = deriveKey(password.toCharArray(), salt, PASSWORD_ITERATIONS)
        return Base64.encodeToString(derived, Base64.NO_WRAP)
    }

    fun verifyPassword(password: String, saltBase64: String, expectedHashBase64: String): Boolean {
        val salt = runCatching { Base64.decode(saltBase64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(expectedHashBase64, Base64.NO_WRAP) }.getOrNull() ?: return false
        val actual = deriveKey(password.toCharArray(), salt, PASSWORD_ITERATIONS)
        return MessageDigest.isEqual(actual, expected)
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    data class EncryptedPayload(
        val ivBase64: String,
        val ciphertextBase64: String,
    )

    fun encryptAesGcm(plaintext: ByteArray, keyBytes: ByteArray): EncryptedPayload {
        val iv = randomBytes(GCM_IV_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val key = SecretKeySpec(keyBytes, "AES")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedPayload(
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
        )
    }

    fun decryptAesGcm(ivBase64: String, ciphertextBase64: String, keyBytes: ByteArray): ByteArray {
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val key = SecretKeySpec(keyBytes, "AES")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }
}

/**
 * Stores sensitive session and UI preference values encrypted with an Android Keystore AES-256-GCM key.
 */
class SecureSessionStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        val keyGen = javax.crypto.KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun putEncrypted(key: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(key).apply()
            return
        }
        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val combined = "${Base64.encodeToString(cipher.iv, Base64.NO_WRAP)}:${Base64.encodeToString(encrypted, Base64.NO_WRAP)}"
            prefs.edit().putString(key, combined).apply()
        }
    }

    private fun getDecrypted(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return runCatching {
            val parts = stored.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val data = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrNull()
    }

    var activeAccountId: String?
        get() = getDecrypted(KEY_ACCOUNT_ID)
        set(value) = putEncrypted(KEY_ACCOUNT_ID, value)

    var activeWorkspaceId: String?
        get() = getDecrypted(KEY_WORKSPACE_ID)
        set(value) = putEncrypted(KEY_WORKSPACE_ID, value)

    var supabaseAccessToken: String?
        get() = getDecrypted(KEY_SB_ACCESS_TOKEN)
        set(value) = putEncrypted(KEY_SB_ACCESS_TOKEN, value)

    var supabaseRefreshToken: String?
        get() = getDecrypted(KEY_SB_REFRESH_TOKEN)
        set(value) = putEncrypted(KEY_SB_REFRESH_TOKEN, value)

    var supabaseExpiresAtEpochSec: Long
        get() = getDecrypted(KEY_SB_EXPIRES_AT)?.toLongOrNull() ?: 0L
        set(value) = putEncrypted(KEY_SB_EXPIRES_AT, if (value > 0L) value.toString() else null)

    var supabaseUserId: String?
        get() = getDecrypted(KEY_SB_USER_ID)
        set(value) = putEncrypted(KEY_SB_USER_ID, value)

    var supabaseUserEmail: String?
        get() = getDecrypted(KEY_SB_USER_EMAIL)
        set(value) = putEncrypted(KEY_SB_USER_EMAIL, value)

    var pendingPkceVerifier: String?
        get() = getDecrypted(KEY_PKCE_VERIFIER)
        set(value) = putEncrypted(KEY_PKCE_VERIFIER, value)

    var pendingOAuthState: String?
        get() = getDecrypted(KEY_OAUTH_STATE)
        set(value) = putEncrypted(KEY_OAUTH_STATE, value)

    var pendingAuthFlow: String?
        get() = getDecrypted(KEY_PENDING_AUTH_FLOW)
        set(value) = putEncrypted(KEY_PENDING_AUTH_FLOW, value)

    var authProvider: String?
        get() = getDecrypted(KEY_AUTH_PROVIDER)
        set(value) = putEncrypted(KEY_AUTH_PROVIDER, value)

    var isEmailVerified: Boolean
        get() = getDecrypted(KEY_EMAIL_VERIFIED) == "true"
        set(value) = putEncrypted(KEY_EMAIL_VERIFIED, if (value) "true" else "false")

    var pendingVerificationEmail: String?
        get() = getDecrypted(KEY_PENDING_VERIFY_EMAIL)
        set(value) = putEncrypted(KEY_PENDING_VERIFY_EMAIL, value)

    var pendingWorkspaceDraftJson: String?
        get() = getDecrypted(KEY_PENDING_WORKSPACE_DRAFT)
        set(value) = putEncrypted(KEY_PENDING_WORKSPACE_DRAFT, value)

    var pendingRecoveryAccessToken: String?
        get() = getDecrypted(KEY_RECOVERY_ACCESS_TOKEN)
        set(value) = putEncrypted(KEY_RECOVERY_ACCESS_TOKEN, value)

    var resendCooldownUntilMs: Long
        get() = getDecrypted(KEY_RESEND_COOLDOWN_UNTIL)?.toLongOrNull() ?: 0L
        set(value) = putEncrypted(KEY_RESEND_COOLDOWN_UNTIL, if (value > 0L) value.toString() else null)

    var themeMode: String
        get() = prefs.getString(KEY_THEME_MODE, "LIGHT") ?: "LIGHT"
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value).apply()

    fun saveLegalConsent(record: com.example.legal.LegalConsentRecord) {
        val emailKey = record.accountEmail.trim().lowercase()
        val map = runCatching {
            val existing = getDecrypted(KEY_LEGAL_CONSENTS)
            if (existing.isNullOrBlank()) org.json.JSONObject() else org.json.JSONObject(existing)
        }.getOrElse { org.json.JSONObject() }
        map.put(emailKey, org.json.JSONObject(record.toJson()))
        putEncrypted(KEY_LEGAL_CONSENTS, map.toString())
    }

    fun getLegalConsent(email: String): com.example.legal.LegalConsentRecord? {
        val emailKey = email.trim().lowercase()
        if (emailKey.isBlank()) return null
        return runCatching {
            val raw = getDecrypted(KEY_LEGAL_CONSENTS) ?: return null
            val map = org.json.JSONObject(raw)
            val entry = map.optJSONObject(emailKey) ?: return null
            com.example.legal.LegalConsentRecord.fromJson(entry.toString())
        }.getOrNull()
    }

    fun removeLegalConsent(email: String) {
        val emailKey = email.trim().lowercase()
        if (emailKey.isBlank()) return
        runCatching {
            val existing = getDecrypted(KEY_LEGAL_CONSENTS) ?: return
            val map = org.json.JSONObject(existing)
            if (map.has(emailKey)) {
                map.remove(emailKey)
                putEncrypted(KEY_LEGAL_CONSENTS, map.toString())
            }
        }
    }

    fun hasAcceptedLatestPolicies(
        email: String,
        termsVersion: String = com.example.legal.LegalPolicies.TERMS_VERSION,
        privacyVersion: String = com.example.legal.LegalPolicies.PRIVACY_VERSION,
    ): Boolean {
        val rec = getLegalConsent(email) ?: return false
        return rec.accepted && rec.termsVersion == termsVersion && rec.privacyVersion == privacyVersion
    }

    var hasSeenIntroReveal: Boolean
        get() = prefs.getBoolean(KEY_SEEN_INTRO, false)
        set(value) = prefs.edit().putBoolean(KEY_SEEN_INTRO, value).apply()

    fun hasSupabaseSession(): Boolean =
        !supabaseRefreshToken.isNullOrBlank() || !supabaseAccessToken.isNullOrBlank()

    fun isCallbackHashConsumed(hash: String): Boolean {
        if (hash.isBlank()) return false
        val existing = getDecrypted(KEY_CONSUMED_CALLBACK_HASHES)
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        return hash in existing
    }

    fun recordConsumedCallbackHash(hash: String) {
        if (hash.isBlank()) return
        val existing = getDecrypted(KEY_CONSUMED_CALLBACK_HASHES)
            ?.split(",")
            ?.filter { it.isNotBlank() }
            ?.toMutableList()
            ?: mutableListOf()
        if (hash !in existing) {
            existing.add(hash)
            val trimmed = if (existing.size > MAX_CONSUMED_HASHES) {
                existing.takeLast(MAX_CONSUMED_HASHES)
            } else {
                existing
            }
            putEncrypted(KEY_CONSUMED_CALLBACK_HASHES, trimmed.joinToString(","))
        }
    }

    fun clearPendingOAuth() {
        prefs.edit()
            .remove(KEY_PKCE_VERIFIER)
            .remove(KEY_OAUTH_STATE)
            .remove(KEY_PENDING_AUTH_FLOW)
            .apply()
    }

    fun clearPendingVerification() {
        prefs.edit()
            .remove(KEY_PENDING_VERIFY_EMAIL)
            .remove(KEY_PENDING_WORKSPACE_DRAFT)
            .apply()
    }

    fun clearPendingRecovery() {
        prefs.edit()
            .remove(KEY_RECOVERY_ACCESS_TOKEN)
            .apply()
    }

    /** Clears only authentication credentials and active session pointers — NEVER deletes local business records. */
    fun clearSessionOnly() {
        prefs.edit()
            .remove(KEY_ACCOUNT_ID)
            .remove(KEY_WORKSPACE_ID)
            .remove(KEY_SB_ACCESS_TOKEN)
            .remove(KEY_SB_REFRESH_TOKEN)
            .remove(KEY_SB_EXPIRES_AT)
            .remove(KEY_SB_USER_ID)
            .remove(KEY_SB_USER_EMAIL)
            .remove(KEY_AUTH_PROVIDER)
            .remove(KEY_EMAIL_VERIFIED)
            .remove(KEY_PKCE_VERIFIER)
            .remove(KEY_OAUTH_STATE)
            .remove(KEY_PENDING_AUTH_FLOW)
            .remove(KEY_RECOVERY_ACCESS_TOKEN)
            .apply()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "vendra_session_master_key"
        private const val PREFS_NAME = "vendra_secure_session"
        private const val MAX_CONSUMED_HASHES = 20
        private const val KEY_ACCOUNT_ID = "enc_account_id"
        private const val KEY_WORKSPACE_ID = "enc_workspace_id"
        private const val KEY_SB_ACCESS_TOKEN = "enc_sb_access_token"
        private const val KEY_SB_REFRESH_TOKEN = "enc_sb_refresh_token"
        private const val KEY_SB_EXPIRES_AT = "enc_sb_expires_at"
        private const val KEY_SB_USER_ID = "enc_sb_user_id"
        private const val KEY_SB_USER_EMAIL = "enc_sb_user_email"
        private const val KEY_AUTH_PROVIDER = "enc_auth_provider"
        private const val KEY_EMAIL_VERIFIED = "enc_email_verified"
        private const val KEY_PENDING_VERIFY_EMAIL = "enc_pending_verify_email"
        private const val KEY_PENDING_WORKSPACE_DRAFT = "enc_pending_workspace_draft"
        private const val KEY_RECOVERY_ACCESS_TOKEN = "enc_recovery_access_token"
        private const val KEY_RESEND_COOLDOWN_UNTIL = "enc_resend_cooldown_until"
        private const val KEY_CONSUMED_CALLBACK_HASHES = "enc_consumed_cb_hashes"
        private const val KEY_LEGAL_CONSENTS = "enc_legal_consents"
        private const val KEY_PKCE_VERIFIER = "enc_pkce_verifier"
        private const val KEY_OAUTH_STATE = "enc_oauth_state"
        private const val KEY_PENDING_AUTH_FLOW = "enc_pending_auth_flow"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_SEEN_INTRO = "seen_intro"
    }
}
