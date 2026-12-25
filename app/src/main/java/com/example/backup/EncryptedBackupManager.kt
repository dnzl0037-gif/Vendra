package com.example.backup

import android.util.Base64
import com.example.data.local.*
import com.example.data.repository.WorkspaceBackupData
import com.example.security.CryptoEngine
import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned, AES-256-GCM encrypted backup serializer using PBKDF2WithHmacSHA256 key derivation.
 * Validates schema version and SHA-256 checksum completely before returning data for transactional restore.
 */
object EncryptedBackupManager {
    private const val BACKUP_FORMAT = "VENDRA_ENCRYPTED_BACKUP"
    private const val SCHEMA_VERSION = 1

    fun createEncryptedBackup(data: WorkspaceBackupData, passphrase: String): String {
        require(passphrase.length >= 6) { "Use a backup passphrase of at least 6 characters." }
        val payloadJson = serializeWorkspace(data).toString()
        val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8)
        val checksum = CryptoEngine.sha256Hex(payloadBytes)

        val inner = JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAtUtc", System.currentTimeMillis())
            put("sha256", checksum)
            put("payload", payloadJson)
        }

        val salt = CryptoEngine.generateSalt()
        val key = CryptoEngine.deriveKey(passphrase.toCharArray(), salt, CryptoEngine.BACKUP_ITERATIONS)
        val encrypted = CryptoEngine.encryptAesGcm(inner.toString().toByteArray(Charsets.UTF_8), key)

        val envelope = JSONObject().apply {
            put("format", BACKUP_FORMAT)
            put("version", SCHEMA_VERSION)
            put("kdf", "PBKDF2WithHmacSHA256")
            put("iterations", CryptoEngine.BACKUP_ITERATIONS)
            put("cipher", "AES-256-GCM")
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", encrypted.ivBase64)
            put("ciphertext", encrypted.ciphertextBase64)
        }
        return envelope.toString(2)
    }

    fun decryptAndValidateBackup(envelopeText: String, passphrase: String): Result<WorkspaceBackupData> =
        runCatching {
            require(passphrase.isNotEmpty()) { "Enter the backup passphrase." }
            val envelope = try {
                JSONObject(envelopeText)
            } catch (e: Exception) {
                throw IllegalArgumentException("This file is not a valid VENDRA backup JSON.")
            }
            val format = envelope.optString("format")
            if (format != BACKUP_FORMAT) {
                throw IllegalArgumentException("Unrecognized backup format. Choose a VENDRA encrypted backup file.")
            }
            val version = envelope.optInt("version", -1)
            if (version != SCHEMA_VERSION) {
                throw IllegalArgumentException("Unsupported backup version ($version).")
            }
            val iterations = envelope.optInt("iterations", CryptoEngine.BACKUP_ITERATIONS).coerceAtLeast(10_000)
            val salt = Base64.decode(envelope.getString("salt"), Base64.NO_WRAP)
            val iv = envelope.getString("iv")
            val ciphertext = envelope.getString("ciphertext")

            val key = CryptoEngine.deriveKey(passphrase.toCharArray(), salt, iterations)
            val decryptedBytes = try {
                CryptoEngine.decryptAesGcm(iv, ciphertext, key)
            } catch (e: Exception) {
                throw IllegalArgumentException("Wrong passphrase or corrupted/tampered backup file.")
            }

            val inner = JSONObject(String(decryptedBytes, Charsets.UTF_8))
            val expectedHash = inner.getString("sha256")
            val payloadStr = inner.getString("payload")
            val actualHash = CryptoEngine.sha256Hex(payloadStr.toByteArray(Charsets.UTF_8))
            if (expectedHash != actualHash) {
                throw IllegalArgumentException("Backup integrity check failed. File may be corrupted.")
            }
            deserializeWorkspace(JSONObject(payloadStr))
        }

    private fun serializeWorkspace(data: WorkspaceBackupData): JSONObject {
        val ws = data.workspace
        return JSONObject().apply {
            put("workspace", JSONObject().apply {
                put("id", ws.id)
                put("accountId", ws.accountId)
                put("name", ws.name)
                put("businessType", ws.businessType)
                put("baseCurrency", ws.baseCurrency)
                put("secondaryCurrency", ws.secondaryCurrency)
                put("exchangeRateMicros", ws.exchangeRateMicros)
                put("taxEnabled", ws.taxEnabled)
                put("taxLabel", ws.taxLabel)
                put("taxRateBasisPoints", ws.taxRateBasisPoints)
                put("phone", ws.phone)
                put("address", ws.address)
                put("receiptFooter", ws.receiptFooter)
                put("nextSaleNumber", ws.nextSaleNumber)
                put("nextInvoiceNumber", ws.nextInvoiceNumber)
                put("createdAtUtc", ws.createdAtUtc)
            })
            put("products", JSONArray().apply {
                data.products.forEach { p ->
                    put(JSONObject().apply {
                        put("id", p.id); put("workspaceId", p.workspaceId); put("name", p.name)
                        put("description", p.description); put("category", p.category); put("sku", p.sku)
                        put("isService", p.isService); put("costMinor", p.costMinor); put("priceMinor", p.priceMinor)
                        put("currency", p.currency); put("unit", p.unit); put("stockQty", p.stockQty)
                        put("lowStockThreshold", p.lowStockThreshold); put("durationMinutes", p.durationMinutes)
                        put("supplierName", p.supplierName); put("barcode", p.barcode); put("serialNumber", p.serialNumber)
                        put("imagePath", p.imagePath); put("customFieldsJson", p.customFieldsJson)
                        put("isArchived", p.isArchived); put("createdAtUtc", p.createdAtUtc)
                    })
                }
            })
            put("customers", JSONArray().apply {
                data.customers.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id); put("workspaceId", c.workspaceId); put("name", c.name)
                        put("phone", c.phone); put("email", c.email); put("category", c.category)
                        put("notes", c.notes); put("createdAtUtc", c.createdAtUtc)
                    })
                }
            })
            put("suppliers", JSONArray().apply {
                data.suppliers.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id); put("workspaceId", s.workspaceId); put("name", s.name)
                        put("phone", s.phone); put("email", s.email); put("category", s.category)
                        put("notes", s.notes); put("createdAtUtc", s.createdAtUtc)
                    })
                }
            })
            put("staff", JSONArray().apply {
                data.staff.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id); put("workspaceId", m.workspaceId); put("name", m.name)
                        put("phone", m.phone); put("role", m.role); put("isActive", m.isActive); put("createdAtUtc", m.createdAtUtc)
                    })
                }
            })
            put("sales", JSONArray().apply {
                data.sales.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id); put("workspaceId", s.workspaceId); put("receiptNumber", s.receiptNumber)
                        put("customerId", s.customerId ?: JSONObject.NULL); put("customerNameSnapshot", s.customerNameSnapshot)
                        put("currency", s.currency); put("subtotalMinor", s.subtotalMinor); put("discountMinor", s.discountMinor)
                        put("taxMinor", s.taxMinor); put("totalMinor", s.totalMinor); put("paidMinor", s.paidMinor)
                        put("status", s.status); put("notes", s.notes); put("createdAtUtc", s.createdAtUtc)
                    })
                }
            })
            put("saleLineItems", JSONArray().apply {
                data.saleLineItems.forEach { li ->
                    put(JSONObject().apply {
                        put("id", li.id); put("saleId", li.saleId); put("productId", li.productId ?: JSONObject.NULL)
                        put("nameSnapshot", li.nameSnapshot); put("quantity", li.quantity)
                        put("unitPriceMinor", li.unitPriceMinor); put("unitCostMinor", li.unitCostMinor)
                        put("lineTotalMinor", li.lineTotalMinor); put("isService", li.isService)
                    })
                }
            })
            put("payments", JSONArray().apply {
                data.payments.forEach { pay ->
                    put(JSONObject().apply {
                        put("id", pay.id); put("workspaceId", pay.workspaceId); put("saleId", pay.saleId)
                        put("amountMinor", pay.amountMinor); put("currency", pay.currency); put("method", pay.method)
                        put("reference", pay.reference); put("note", pay.note); put("createdAtUtc", pay.createdAtUtc)
                    })
                }
            })
            put("inventoryMovements", JSONArray().apply {
                data.inventoryMovements.forEach { mv ->
                    put(JSONObject().apply {
                        put("id", mv.id); put("workspaceId", mv.workspaceId); put("productId", mv.productId)
                        put("deltaQty", mv.deltaQty); put("reason", mv.reason); put("note", mv.note)
                        put("referenceId", mv.referenceId ?: JSONObject.NULL); put("createdAtUtc", mv.createdAtUtc)
                    })
                }
            })
            put("expenses", JSONArray().apply {
                data.expenses.forEach { e ->
                    put(JSONObject().apply {
                        put("id", e.id); put("workspaceId", e.workspaceId); put("category", e.category)
                        put("description", e.description); put("amountMinor", e.amountMinor); put("currency", e.currency)
                        put("paymentMethod", e.paymentMethod); put("payee", e.payee); put("notes", e.notes)
                        put("expenseDateUtc", e.expenseDateUtc); put("createdAtUtc", e.createdAtUtc)
                    })
                }
            })
            put("invoices", JSONArray().apply {
                data.invoices.forEach { inv ->
                    put(JSONObject().apply {
                        put("id", inv.id); put("workspaceId", inv.workspaceId); put("docNumber", inv.docNumber)
                        put("type", inv.type); put("customerId", inv.customerId ?: JSONObject.NULL)
                        put("customerNameSnapshot", inv.customerNameSnapshot); put("currency", inv.currency)
                        put("subtotalMinor", inv.subtotalMinor); put("discountMinor", inv.discountMinor)
                        put("taxMinor", inv.taxMinor); put("totalMinor", inv.totalMinor); put("paidMinor", inv.paidMinor)
                        put("dueDateUtc", inv.dueDateUtc); put("status", inv.status); put("notes", inv.notes)
                        put("createdAtUtc", inv.createdAtUtc)
                    })
                }
            })
            put("invoiceLineItems", JSONArray().apply {
                data.invoiceLineItems.forEach { ili ->
                    put(JSONObject().apply {
                        put("id", ili.id); put("invoiceId", ili.invoiceId); put("productId", ili.productId ?: JSONObject.NULL)
                        put("nameSnapshot", ili.nameSnapshot); put("quantity", ili.quantity)
                        put("unitPriceMinor", ili.unitPriceMinor); put("lineTotalMinor", ili.lineTotalMinor)
                    })
                }
            })
        }
    }

    private fun deserializeWorkspace(obj: JSONObject): WorkspaceBackupData {
        val w = obj.getJSONObject("workspace")
        val ws = WorkspaceEntity(
            id = w.getString("id"),
            accountId = w.optString("accountId", ""),
            name = w.getString("name"),
            businessType = w.optString("businessType", "Retail"),
            baseCurrency = w.optString("baseCurrency", "USD"),
            secondaryCurrency = w.optString("secondaryCurrency", "ZiG"),
            exchangeRateMicros = w.optLong("exchangeRateMicros", 26_500_000L),
            taxEnabled = w.optBoolean("taxEnabled", false),
            taxLabel = w.optString("taxLabel", "VAT"),
            taxRateBasisPoints = w.optInt("taxRateBasisPoints", 1500),
            phone = w.optString("phone", ""),
            address = w.optString("address", ""),
            receiptFooter = w.optString("receiptFooter", ""),
            nextSaleNumber = w.optInt("nextSaleNumber", 1001),
            nextInvoiceNumber = w.optInt("nextInvoiceNumber", 2001),
            isDemo = false,
            createdAtUtc = w.optLong("createdAtUtc", System.currentTimeMillis()),
        )

        fun <T> readArray(key: String, map: (JSONObject) -> T): List<T> {
            val arr = obj.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).map { map(arr.getJSONObject(it)) }
        }
        fun JSONObject.optNullableString(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() && it != "null" }

        return WorkspaceBackupData(
            workspace = ws,
            products = readArray("products") {
                ProductEntity(
                    id = it.getString("id"),
                    workspaceId = it.getString("workspaceId"),
                    name = it.getString("name"),
                    description = it.optString("description"),
                    category = it.optString("category", "General"),
                    sku = it.optString("sku"),
                    isService = it.optBoolean("isService"),
                    costMinor = it.optLong("costMinor"),
                    priceMinor = it.optLong("priceMinor"),
                    currency = it.optString("currency", ws.baseCurrency),
                    unit = it.optString("unit", "pcs"),
                    stockQty = it.optInt("stockQty"),
                    lowStockThreshold = it.optInt("lowStockThreshold", 5),
                    durationMinutes = it.optInt("durationMinutes"),
                    supplierName = it.optString("supplierName"),
                    barcode = it.optString("barcode", ""),
                    serialNumber = it.optString("serialNumber", ""),
                    imagePath = it.optString("imagePath", ""),
                    customFieldsJson = it.optString("customFieldsJson", "{}"),
                    isArchived = it.optBoolean("isArchived"),
                    createdAtUtc = it.optLong("createdAtUtc"),
                )
            },
            customers = readArray("customers") {
                CustomerEntity(it.getString("id"), it.getString("workspaceId"), it.getString("name"),
                    it.optString("phone"), it.optString("email"), it.optString("category", "Regular"),
                    it.optString("notes"), it.optLong("createdAtUtc"))
            },
            suppliers = readArray("suppliers") {
                SupplierEntity(it.getString("id"), it.getString("workspaceId"), it.getString("name"),
                    it.optString("phone"), it.optString("email"), it.optString("category", "Wholesale"),
                    it.optString("notes"), it.optLong("createdAtUtc"))
            },
            staff = readArray("staff") {
                StaffEntity(it.getString("id"), it.getString("workspaceId"), it.getString("name"),
                    it.optString("phone"), it.optString("role", StaffRole.SALESPERSON),
                    it.optBoolean("isActive", true), it.optLong("createdAtUtc"))
            },
            sales = readArray("sales") {
                SaleEntity(it.getString("id"), it.getString("workspaceId"), it.getString("receiptNumber"),
                    it.optNullableString("customerId"), it.optString("customerNameSnapshot", "Walk-in Customer"),
                    it.optString("currency", ws.baseCurrency), it.optLong("subtotalMinor"),
                    it.optLong("discountMinor"), it.optLong("taxMinor"), it.optLong("totalMinor"),
                    it.optLong("paidMinor"), it.optString("status", SaleStatus.PAID),
                    it.optString("notes"), it.optLong("createdAtUtc"))
            },
            saleLineItems = readArray("saleLineItems") {
                SaleLineItemEntity(it.getString("id"), it.getString("saleId"), it.optNullableString("productId"),
                    it.getString("nameSnapshot"), it.optInt("quantity", 1), it.optLong("unitPriceMinor"),
                    it.optLong("unitCostMinor"), it.optLong("lineTotalMinor"), it.optBoolean("isService"))
            },
            payments = readArray("payments") {
                PaymentEntity(it.getString("id"), it.getString("workspaceId"), it.getString("saleId"),
                    it.optLong("amountMinor"), it.optString("currency", ws.baseCurrency),
                    it.optString("method", PaymentMethod.CASH), it.optString("reference"),
                    it.optString("note"), it.optLong("createdAtUtc"))
            },
            inventoryMovements = readArray("inventoryMovements") {
                InventoryMovementEntity(it.getString("id"), it.getString("workspaceId"), it.getString("productId"),
                    it.optInt("deltaQty"), it.optString("reason", MovementReason.ADJUSTMENT),
                    it.optString("note"), it.optNullableString("referenceId"), it.optLong("createdAtUtc"))
            },
            expenses = readArray("expenses") {
                ExpenseEntity(it.getString("id"), it.getString("workspaceId"), it.optString("category", "General"),
                    it.optString("description"), it.optLong("amountMinor"), it.optString("currency", ws.baseCurrency),
                    it.optString("paymentMethod", PaymentMethod.CASH), it.optString("payee"),
                    it.optString("notes"), it.optLong("expenseDateUtc"), it.optLong("createdAtUtc"))
            },
            invoices = readArray("invoices") {
                InvoiceEntity(it.getString("id"), it.getString("workspaceId"), it.getString("docNumber"),
                    it.optString("type", InvoiceType.INVOICE), it.optNullableString("customerId"),
                    it.optString("customerNameSnapshot", "Customer"), it.optString("currency", ws.baseCurrency),
                    it.optLong("subtotalMinor"), it.optLong("discountMinor"), it.optLong("taxMinor"),
                    it.optLong("totalMinor"), it.optLong("paidMinor"), it.optLong("dueDateUtc"),
                    it.optString("status", InvoiceStatus.SENT), it.optString("notes"), it.optLong("createdAtUtc"))
            },
            invoiceLineItems = readArray("invoiceLineItems") {
                InvoiceLineItemEntity(it.getString("id"), it.getString("invoiceId"), it.optNullableString("productId"),
                    it.getString("nameSnapshot"), it.optInt("quantity", 1),
                    it.optLong("unitPriceMinor"), it.optLong("lineTotalMinor"))
            },
        )
    }
}
