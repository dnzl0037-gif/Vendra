package com.example.auth

import org.json.JSONObject

/**
 * Encodes/decodes non-sensitive business workspace setup preferences while a newly
 * registered user confirms their email address. NEVER stores passwords or tokens.
 */
object PendingDraftCodec {
    fun encode(draft: PendingWorkspaceDraft): String = JSONObject()
        .put("displayName", draft.displayName)
        .put("email", draft.email)
        .put("phone", draft.phone)
        .put("workspaceName", draft.workspaceName)
        .put("businessType", draft.businessType)
        .put("baseCurrency", draft.baseCurrency)
        .put("seedSampleData", draft.seedSampleData)
        .toString()

    fun decode(raw: String?): PendingWorkspaceDraft? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val obj = JSONObject(raw)
            PendingWorkspaceDraft(
                displayName = obj.optString("displayName"),
                email = obj.optString("email"),
                phone = obj.optString("phone"),
                workspaceName = obj.optString("workspaceName"),
                businessType = obj.optString("businessType", "Retail Shop"),
                baseCurrency = obj.optString("baseCurrency", "USD"),
                seedSampleData = obj.optBoolean("seedSampleData", false),
            )
        }.getOrNull()
    }
}
