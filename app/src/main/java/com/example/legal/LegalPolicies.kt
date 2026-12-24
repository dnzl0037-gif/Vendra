package com.example.legal

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

data class LegalConsentRecord(
    val accountEmail: String,
    val termsVersion: String,
    val privacyVersion: String,
    val acceptedAtUtc: Long,
    val accepted: Boolean = true,
) {
    fun toJson(): String = JSONObject()
        .put("accountEmail", accountEmail.trim().lowercase())
        .put("termsVersion", termsVersion)
        .put("privacyVersion", privacyVersion)
        .put("acceptedAtUtc", acceptedAtUtc)
        .put("accepted", accepted)
        .toString()

    companion object {
        fun fromJson(raw: String?): LegalConsentRecord? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                LegalConsentRecord(
                    accountEmail = obj.optString("accountEmail"),
                    termsVersion = obj.optString("termsVersion"),
                    privacyVersion = obj.optString("privacyVersion"),
                    acceptedAtUtc = obj.optLong("acceptedAtUtc", 0L),
                    accepted = obj.optBoolean("accepted", false),
                )
            }.getOrNull()
        }
    }
}

enum class LegalDocumentType {
    TERMS,
    PRIVACY,
}

object LegalPolicies {
    const val TERMS_VERSION = "1.0"
    const val PRIVACY_VERSION = "1.0"
    const val EFFECTIVE_DATE = "24 December 2026"

    fun titleFor(type: LegalDocumentType): String = when (type) {
        LegalDocumentType.TERMS -> "Terms and Conditions"
        LegalDocumentType.PRIVACY -> "Privacy Policy"
    }

    fun versionFor(type: LegalDocumentType): String = when (type) {
        LegalDocumentType.TERMS -> TERMS_VERSION
        LegalDocumentType.PRIVACY -> PRIVACY_VERSION
    }

    fun sectionsFor(type: LegalDocumentType): List<Pair<String, String>> = when (type) {
        LegalDocumentType.TERMS -> listOf(
            "1. About VENDRA" to
                "VENDRA is a free, local-first business management application designed to help small and medium businesses record sales, expenses, inventory, customers, suppliers, invoices, and reports directly on their Android device.",
            "2. Account & Responsibilities" to
                "You are responsible for keeping your sign-in credentials confidential, verifying your email address, and entering accurate business figures. Reports and estimated profits reflect only the records you enter and are not audited financial statements or official tax filings.",
            "3. Payments & Records" to
                "Recording payment methods such as Cash, EcoCash, Card, or Bank Transfer logs customer payments inside your ledger only. VENDRA does not process card or mobile money transactions or require a merchant account.",
            "4. Backups & Device Safety" to
                "Your business data stays on this device unless you choose to export an encrypted backup file or share a PDF/CSV document. Uninstalling the app or losing your device without an exported backup may result in permanent data loss.",
            "5. Acceptable Use" to
                "You agree not to misuse the app for unlawful activity, attempt to bypass authentication, or redistribute malicious import files.",
        )
        LegalDocumentType.PRIVACY -> listOf(
            "1. Local-First Data Storage" to
                "Your sales, payments, products, stock movements, customers, suppliers, expenses, invoices, and reports are stored exclusively in VENDRA's private database on your Android device. VENDRA does not silently upload or sync these records to any cloud database or advertising network.",
            "2. Account Authentication Data" to
                "When you create an account or sign in with email or Google, only the minimal identity information required to verify and protect your account (email address, display name, and verification status) is processed by the authentication service. Session tokens are protected on your device using hardware-backed encryption.",
            "3. Document Exports & Imports" to
                "Files you export (encrypted backups, PDF receipts, invoices, or CSV exports) and files you import (CSV/JSON) are accessed solely through the Android document picker when you explicitly choose them.",
            "4. Optional On-Device Insights" to
                "VENDRA Insights calculates summaries directly from your local business records on your phone. Nothing is sent to an external AI service.",
            "5. Signing Out & Control" to
                "Signing out clears your active session tokens while keeping your local business records safe on this device. Contact dnzl0037@gmail.com for questions about your account.",
        )
    }
}

@Composable
fun LegalDocumentDialog(
    type: LegalDocumentType,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(LegalPolicies.titleFor(type), style = MaterialTheme.typography.titleLarge)
                Text(
                    "Version ${LegalPolicies.versionFor(type)} • Effective ${LegalPolicies.EFFECTIVE_DATE}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LegalPolicies.sectionsFor(type).forEach { (heading, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(heading, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                        Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
