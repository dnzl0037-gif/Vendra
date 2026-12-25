package com.example.auth

import android.net.Uri
import android.util.Patterns

enum class AuthFlowType(val wireValue: String) {
    GOOGLE("google"),
    EMAIL_VERIFY("email_verify"),
    PASSWORD_RECOVERY("password_recovery");

    companion object {
        fun fromWire(value: String?): AuthFlowType? = entries.find { it.wireValue == value }
    }
}

enum class AuthProviderType(val wireValue: String) {
    GOOGLE("GOOGLE"),
    EMAIL("EMAIL"),
    LOCAL_DEMO("LOCAL_DEMO");

    companion object {
        fun fromWire(value: String?): AuthProviderType? = entries.find { it.wireValue == value }
    }
}

data class SupabaseSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long,
    val userId: String,
    val email: String,
    val displayName: String,
    val emailVerified: Boolean = true,
    val emailConfirmedAt: String? = null,
)

data class OAuthStartPayload(
    val authorizeUri: Uri,
    val codeVerifier: String,
    val state: String,
)

data class PkcePair(
    val codeVerifier: String,
    val codeChallenge: String,
    val state: String,
)

sealed class SignUpOutcome {
    /** Mandatory email confirmation pending — no authenticated session is granted. */
    data class VerificationRequired(
        val email: String,
        val userId: String?,
        val message: String,
    ) : SignUpOutcome()

    /** Only returned when Supabase explicitly marks email_confirmed_at / confirmed_at as non-empty. */
    data class VerifiedSession(
        val session: SupabaseSession,
    ) : SignUpOutcome()
}

sealed class OAuthCallbackResult {
    data class Success(val code: String) : OAuthCallbackResult()
    data class Cancelled(val message: String) : OAuthCallbackResult()
    data class Error(val message: String) : OAuthCallbackResult()
}

sealed class AuthCallbackResult {
    data class PkceCode(
        val code: String,
        val flowHint: AuthFlowType?,
        val fingerprint: String,
    ) : AuthCallbackResult()

    data class TokenHash(
        val tokenHash: String,
        val type: String,
        val fingerprint: String,
    ) : AuthCallbackResult()

    data class ImplicitTokens(
        val accessToken: String,
        val refreshToken: String,
        val expiresInSec: Long,
        val type: String,
        val fingerprint: String,
    ) : AuthCallbackResult()

    data class Expired(val message: String) : AuthCallbackResult()
    data class Invalid(val message: String) : AuthCallbackResult()
    data class Cancelled(val message: String) : AuthCallbackResult()
    data class Duplicate(val message: String) : AuthCallbackResult()
}

/** Raised when Supabase rejects login or returns a user whose email is not yet confirmed. */
class EmailNotVerifiedException(
    val email: String,
    message: String = "Please verify your email address before signing in.",
) : IllegalStateException(message)

/** Raised when Supabase rate-limits signup, resend, or password reset emails. */
class RateLimitedException(
    message: String = "Too many requests. Please wait a moment and try again.",
) : IllegalStateException(message)

/** Raised when registration is attempted for an email address that is already registered. */
class AccountAlreadyExistsException(
    val email: String,
    message: String = "An account with this email is already registered. Please sign in instead.",
) : IllegalStateException(message)

/** Result of attempting to delete the authenticated user's Supabase Auth account via RPC. */
sealed class RemoteAccountDeleteResult {
    data object Deleted : RemoteAccountDeleteResult()
    data class EndpointUnavailable(val statusCode: Int) : RemoteAccountDeleteResult()
    data class Failed(val message: String) : RemoteAccountDeleteResult()
}

object AuthValidation {
    const val MIN_PASSWORD_LENGTH = 8
    const val RESEND_COOLDOWN_SECONDS = 60L

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun normalizeEmail(raw: String): String = raw.trim().lowercase()

    fun isValidEmail(raw: String): Boolean {
        val clean = normalizeEmail(raw)
        return clean.isNotEmpty() && clean.length <= 254 && EMAIL_REGEX.matches(clean)
    }

    fun validatePassword(password: String): String? = when {
        password.length < MIN_PASSWORD_LENGTH ->
            "Password must be at least $MIN_PASSWORD_LENGTH characters."
        else -> null
    }

    fun validateRegistration(
        displayName: String,
        email: String,
        password: String,
        confirmPassword: String,
        workspaceName: String,
    ): String? = when {
        displayName.trim().isBlank() -> "Please enter your full name."
        !isValidEmail(email) -> "Please enter a valid email address."
        validatePassword(password) != null -> validatePassword(password)
        password != confirmPassword -> "Passwords do not match."
        workspaceName.trim().isBlank() -> "Please enter a business workspace name."
        else -> null
    }

    fun remainingCooldownSeconds(cooldownUntilEpochMs: Long, nowMs: Long): Long {
        val remainingMs = cooldownUntilEpochMs - nowMs
        return if (remainingMs <= 0L) 0L else (remainingMs + 999L) / 1000L
    }
}

/** Pending workspace draft saved encrypted while a new user confirms their email address. */
data class PendingWorkspaceDraft(
    val displayName: String,
    val email: String,
    val phone: String,
    val workspaceName: String,
    val businessType: String,
    val baseCurrency: String,
    val seedSampleData: Boolean,
)
