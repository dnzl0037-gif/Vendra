package com.example.importer

import com.example.core.MoneyFormatter
import org.json.JSONArray
import org.json.JSONObject

enum class ImportTargetType(val label: String) {
    PRODUCTS("Inventory / Products"),
    CUSTOMERS("Customers"),
    SUPPLIERS("Suppliers"),
}

data class ImportedProductRow(
    val name: String,
    val sku: String,
    val category: String,
    val unit: String,
    val priceMinor: Long,
    val costMinor: Long,
    val stockQty: Int,
    val lowStockThreshold: Int,
    val isService: Boolean,
    val isDuplicate: Boolean,
)

data class ImportedCustomerRow(
    val name: String,
    val phone: String,
    val email: String,
    val notes: String,
    val isDuplicate: Boolean,
)

data class ImportedSupplierRow(
    val name: String,
    val phone: String,
    val email: String,
    val notes: String,
    val isDuplicate: Boolean,
)

data class ImportPreviewResult(
    val targetType: ImportTargetType,
    val totalRowsParsed: Int,
    val skippedInvalidRows: Int,
    val warnings: List<String> = emptyList(),
    val products: List<ImportedProductRow> = emptyList(),
    val customers: List<ImportedCustomerRow> = emptyList(),
    val suppliers: List<ImportedSupplierRow> = emptyList(),
) {
    val validCount: Int
        get() = when (targetType) {
            ImportTargetType.PRODUCTS -> products.size
            ImportTargetType.CUSTOMERS -> customers.size
            ImportTargetType.SUPPLIERS -> suppliers.size
        }

    val duplicateCount: Int
        get() = when (targetType) {
            ImportTargetType.PRODUCTS -> products.count { it.isDuplicate }
            ImportTargetType.CUSTOMERS -> customers.count { it.isDuplicate }
            ImportTargetType.SUPPLIERS -> suppliers.count { it.isDuplicate }
        }
}

/**
 * Safe, zero-dependency CSV (RFC-4180) and JSON parser for the File Import Centre.
 * Enforces size/row limits, normalizes column aliases, detects duplicates, and never
 * mutates existing records directly.
 */
object FileImportEngine {
    const val MAX_FILE_BYTES = 2 * 1024 * 1024 // 2 MB safety ceiling
    const val MAX_ROWS = 1_000

    fun parseCsvRows(rawInput: String): List<List<String>> {
        val input = rawInput.removePrefix("\uFEFF")
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < input.length && input[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(field.toString().trim())
                    field.setLength(0)
                }
                ch == '\r' || ch == '\n' -> {
                    if (ch == '\r' && i + 1 < input.length && input[i + 1] == '\n') i++
                    currentRow.add(field.toString().trim())
                    field.setLength(0)
                    if (currentRow.any { it.isNotEmpty() }) {
                        rows.add(currentRow)
                    }
                    currentRow = mutableListOf()
                }
                else -> field.append(ch)
            }
            i++
        }
        currentRow.add(field.toString().trim())
        if (currentRow.any { it.isNotEmpty() }) {
            rows.add(currentRow)
        }
        return rows
    }

    fun parse(
        rawContent: String,
        targetType: ImportTargetType,
        existingProductKeys: Set<String> = emptySet(),
        existingCustomerKeys: Set<String> = emptySet(),
        existingSupplierKeys: Set<String> = emptySet(),
    ): Result<ImportPreviewResult> = runCatching {
        val byteLen = rawContent.toByteArray(Charsets.UTF_8).size
        require(byteLen <= MAX_FILE_BYTES) { "File is larger than 2 MB. Split it into smaller batches and try again." }
        val trimmed = rawContent.removePrefix("\uFEFF").trim()
        require(trimmed.isNotEmpty()) { "Selected file is empty." }

        val maps: List<Map<String, String>> = if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            parseJsonToMaps(trimmed)
        } else {
            val rows = parseCsvRows(trimmed)
            require(rows.size >= 2) { "CSV needs a header row and at least one data row." }
            val headers = rows.first().map { normalizeKey(it) }
            rows.drop(1).map { row ->
                headers.mapIndexedNotNull { idx, h ->
                    if (h.isEmpty()) null else h to (row.getOrNull(idx) ?: "")
                }.toMap()
            }
        }

        val warnings = mutableListOf<String>()
        val cappedMaps = if (maps.size > MAX_ROWS) {
            warnings.add("Only the first $MAX_ROWS rows were previewed.")
            maps.take(MAX_ROWS)
        } else {
            maps
        }

        when (targetType) {
            ImportTargetType.PRODUCTS -> buildProductPreview(cappedMaps, existingProductKeys, warnings)
            ImportTargetType.CUSTOMERS -> buildCustomerPreview(cappedMaps, existingCustomerKeys, warnings)
            ImportTargetType.SUPPLIERS -> buildSupplierPreview(cappedMaps, existingSupplierKeys, warnings)
        }
    }

    private fun parseJsonToMaps(trimmed: String): List<Map<String, String>> {
        val arr: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> {
                val root = JSONObject(trimmed)
                val firstArrayKey = listOf("items", "products", "customers", "suppliers", "data", "rows")
                    .firstOrNull { root.optJSONArray(it) != null }
                requireNotNull(firstArrayKey) { "JSON must be an array or contain an items/products/customers/suppliers array." }
                root.getJSONArray(firstArrayKey)
            }
        }
        val out = mutableListOf<Map<String, String>>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val map = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.opt(k)
                if (v != null && v != JSONObject.NULL) {
                    map[normalizeKey(k)] = v.toString().trim()
                }
            }
            out.add(map)
        }
        require(out.isNotEmpty()) { "No valid JSON objects found in file." }
        return out
    }

    private fun buildProductPreview(
        rows: List<Map<String, String>>,
        existingKeys: Set<String>,
        warnings: List<String>,
    ): ImportPreviewResult {
        val items = mutableListOf<ImportedProductRow>()
        var invalid = 0
        for (row in rows) {
            val name = row.firstOf("name", "product", "item", "title", "description")
            val priceStr = row.firstOf("price", "sellingprice", "unitprice", "saleprice", "amount")
            if (name.isBlank()) {
                invalid++
                continue
            }
            val priceMinor = MoneyFormatter.parseToMinorUnits(priceStr)?.coerceAtLeast(0L)
            if (priceMinor == null) {
                invalid++
                continue
            }
            val costMinor = MoneyFormatter.parseToMinorUnits(row.firstOf("cost", "purchasecost", "unitcost"))?.coerceAtLeast(0L) ?: 0L
            val sku = row.firstOf("sku", "code", "barcode", "itemcode")
            val category = row.firstOf("category", "group", "department").ifBlank { "General" }
            val unit = row.firstOf("unit", "uom").ifBlank { "unit" }
            val stockQty = row.firstOf("stock", "qty", "quantity", "stockqty", "onhand").toIntOrNull()?.coerceAtLeast(0) ?: 0
            val lowThreshold = row.firstOf("reorder", "lowstock", "lowstockthreshold", "minstock").toIntOrNull()?.coerceAtLeast(0) ?: 5
            val isService = row.firstOf("isservice", "service", "type").lowercase() in setOf("true", "yes", "1", "service")
            val dupKey = (sku.ifBlank { name }).trim().lowercase()
            val isDup = dupKey in existingKeys || items.any { (it.sku.ifBlank { it.name }).trim().lowercase() == dupKey }

            items.add(
                ImportedProductRow(
                    name = name,
                    sku = sku,
                    category = category,
                    unit = unit,
                    priceMinor = priceMinor,
                    costMinor = costMinor,
                    stockQty = stockQty,
                    lowStockThreshold = lowThreshold,
                    isService = isService,
                    isDuplicate = isDup,
                )
            )
        }
        return ImportPreviewResult(ImportTargetType.PRODUCTS, rows.size, invalid, warnings, products = items)
    }

    private fun buildCustomerPreview(
        rows: List<Map<String, String>>,
        existingKeys: Set<String>,
        warnings: List<String>,
    ): ImportPreviewResult {
        val items = mutableListOf<ImportedCustomerRow>()
        var invalid = 0
        for (row in rows) {
            val name = row.firstOf("name", "customer", "fullname", "contact")
            if (name.isBlank()) {
                invalid++
                continue
            }
            val phone = row.firstOf("phone", "mobile", "telephone", "whatsapp")
            val email = row.firstOf("email", "mail").lowercase()
            val notes = row.firstOf("notes", "note", "address", "company")
            val dupKey = name.trim().lowercase()
            val isDup = dupKey in existingKeys || (phone.isNotBlank() && phone.trim().lowercase() in existingKeys) ||
                items.any { it.name.trim().lowercase() == dupKey }

            items.add(ImportedCustomerRow(name, phone, email, notes, isDup))
        }
        return ImportPreviewResult(ImportTargetType.CUSTOMERS, rows.size, invalid, warnings, customers = items)
    }

    private fun buildSupplierPreview(
        rows: List<Map<String, String>>,
        existingKeys: Set<String>,
        warnings: List<String>,
    ): ImportPreviewResult {
        val items = mutableListOf<ImportedSupplierRow>()
        var invalid = 0
        for (row in rows) {
            val name = row.firstOf("name", "supplier", "vendor", "company", "fullname")
            if (name.isBlank()) {
                invalid++
                continue
            }
            val phone = row.firstOf("phone", "mobile", "telephone", "contact")
            val email = row.firstOf("email", "mail").lowercase()
            val notes = row.firstOf("notes", "note", "products", "category")
            val dupKey = name.trim().lowercase()
            val isDup = dupKey in existingKeys || items.any { it.name.trim().lowercase() == dupKey }

            items.add(ImportedSupplierRow(name, phone, email, notes, isDup))
        }
        return ImportPreviewResult(ImportTargetType.SUPPLIERS, rows.size, invalid, warnings, suppliers = items)
    }

    private fun normalizeKey(raw: String): String =
        raw.lowercase().filter { it.isLetterOrDigit() }

    private fun Map<String, String>.firstOf(vararg keys: String): String {
        for (k in keys) {
            val v = this[k]
            if (!v.isNullOrBlank()) return v
        }
        return ""
    }
}
