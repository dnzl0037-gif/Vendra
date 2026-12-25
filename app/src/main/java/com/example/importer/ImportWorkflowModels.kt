package com.example.importer

import com.example.core.MoneyFormatter

enum class DetectedFileFormat(val label: String, val isTabularCapable: Boolean) {
    CSV("CSV Spreadsheet", true),
    JSON("JSON Data", true),
    XML("XML Document", true),
    TXT("Plain Text", true),
    RTF("Rich Text (RTF)", false),
    DOCX("Word Document (DOCX)", true),
    XLSX("Excel Workbook (XLSX)", true),
    PDF("PDF Document", false),
    IMAGE("Image File", false),
    ZIP("ZIP Archive", false),
    LEGACY_OFFICE("Legacy Binary DOC/XLS", false),
    UNKNOWN("Unsupported File", false),
}

enum class ImportDestination(val label: String) {
    PRODUCTS("Inventory / Products"),
    CUSTOMERS("Customers"),
    SUPPLIERS("Suppliers"),
    PURCHASE_DRAFT("Purchase Draft"),
    SALES_DRAFT("Sales Invoice / Quote Draft"),
    PREVIEW_ONLY("Preview Text Only"),
}

data class ZipEntryPreview(
    val name: String,
    val uncompressedSize: Long,
    val format: DetectedFileFormat,
    val contentBytes: ByteArray,
)

data class ParsedImportFile(
    val fileName: String,
    val fileSizeBytes: Int,
    val format: DetectedFileFormat,
    val headers: List<String> = emptyList(),
    val rows: List<List<String>> = emptyList(),
    val extractedText: String = "",
    val warnings: List<String> = emptyList(),
    val zipEntries: List<ZipEntryPreview> = emptyList(),
    val imageBytes: ByteArray? = null,
    val suggestedDestinations: List<ImportDestination> = emptyList(),
    val isUnsupportedLegacy: Boolean = false,
    val usedPdfOcrFallback: Boolean = false,
)

data class TargetFieldSpec(
    val key: String,
    val label: String,
    val required: Boolean = false,
    val aliases: List<String> = emptyList(),
)

data class MappedImportRow(
    val rowIndex: Int,
    val values: Map<String, String>,
    val validationErrors: List<String> = emptyList(),
    val isDuplicate: Boolean = false,
    val excluded: Boolean = false,
) {
    val isValid: Boolean get() = validationErrors.isEmpty()
}

data class ImportProgressState(
    val processed: Int = 0,
    val total: Int = 0,
    val isRunning: Boolean = false,
)

object ImportSchemaMapper {
    val productFields = listOf(
        TargetFieldSpec("name", "Product Name", required = true, aliases = listOf("name", "product", "productname", "item", "title", "description")),
        TargetFieldSpec("price", "Selling Price", required = true, aliases = listOf("price", "sellingprice", "unitprice", "saleprice", "amount", "retail")),
        TargetFieldSpec("cost", "Cost Price", aliases = listOf("cost", "purchasecost", "unitcost", "buyingprice", "wholesale")),
        TargetFieldSpec("stock", "Stock Qty", aliases = listOf("stock", "qty", "quantity", "stockqty", "onhand", "count")),
        TargetFieldSpec("sku", "SKU", aliases = listOf("sku", "itemcode", "code", "ref")),
        TargetFieldSpec("barcode", "Barcode", aliases = listOf("barcode", "ean", "upc", "gtin")),
        TargetFieldSpec("serialNumber", "Serial #", aliases = listOf("serial", "serialnumber", "sn", "imei")),
        TargetFieldSpec("category", "Category", aliases = listOf("category", "group", "department", "type")),
        TargetFieldSpec("unit", "Unit", aliases = listOf("unit", "uom")),
        TargetFieldSpec("lowStockThreshold", "Min Stock", aliases = listOf("reorder", "lowstock", "lowstockthreshold", "minstock")),
        TargetFieldSpec("supplierName", "Supplier", aliases = listOf("supplier", "vendor", "brand")),
        TargetFieldSpec("isService", "Is Service", aliases = listOf("isservice", "service")),
    )

    val customerFields = listOf(
        TargetFieldSpec("name", "Customer Name", required = true, aliases = listOf("name", "customer", "customername", "fullname", "contact")),
        TargetFieldSpec("phone", "Phone", aliases = listOf("phone", "mobile", "telephone", "whatsapp", "tel")),
        TargetFieldSpec("email", "Email", aliases = listOf("email", "mail")),
        TargetFieldSpec("notes", "Notes / Address", aliases = listOf("notes", "note", "address", "company")),
    )

    val supplierFields = listOf(
        TargetFieldSpec("name", "Supplier Name", required = true, aliases = listOf("name", "supplier", "vendor", "company", "fullname")),
        TargetFieldSpec("phone", "Phone", aliases = listOf("phone", "mobile", "telephone", "contact", "tel")),
        TargetFieldSpec("email", "Email", aliases = listOf("email", "mail")),
        TargetFieldSpec("notes", "Notes / Category", aliases = listOf("notes", "note", "products", "category")),
    )

    val draftLineFields = listOf(
        TargetFieldSpec("name", "Item / Description", required = true, aliases = listOf("name", "item", "product", "description", "title")),
        TargetFieldSpec("qty", "Quantity", required = false, aliases = listOf("qty", "quantity", "count", "stock")),
        TargetFieldSpec("unitPrice", "Unit Price / Cost", required = true, aliases = listOf("unitprice", "price", "cost", "unitcost", "amount", "total")),
    )

    fun fieldsFor(destination: ImportDestination): List<TargetFieldSpec> = when (destination) {
        ImportDestination.PRODUCTS -> productFields
        ImportDestination.CUSTOMERS -> customerFields
        ImportDestination.SUPPLIERS -> supplierFields
        ImportDestination.PURCHASE_DRAFT, ImportDestination.SALES_DRAFT -> draftLineFields
        ImportDestination.PREVIEW_ONLY -> emptyList()
    }

    fun autoMapColumns(headers: List<String>, destination: ImportDestination): Map<String, Int?> {
        val specs = fieldsFor(destination)
        val normalizedHeaders = headers.map { normalize(it) }
        val mapping = mutableMapOf<String, Int?>()
        val usedIndices = mutableSetOf<Int>()
        for (spec in specs) {
            val match = normalizedHeaders.indexOfFirst { h ->
                h.isNotEmpty() && h in spec.aliases
            }.takeIf { it >= 0 && it !in usedIndices }
                ?: normalizedHeaders.indexOfFirst { h ->
                    h.isNotEmpty() && spec.aliases.any { alias -> h.contains(alias) && alias.length >= 4 }
                }.takeIf { it >= 0 && it !in usedIndices }
            mapping[spec.key] = match
            if (match != null) usedIndices.add(match)
        }
        return mapping
    }

    fun buildMappedRows(
        rawRows: List<List<String>>,
        columnMapping: Map<String, Int?>,
        destination: ImportDestination,
        existingProductKeys: Set<String>,
        existingCustomerKeys: Set<String>,
        existingSupplierKeys: Set<String>,
    ): List<MappedImportRow> {
        val specs = fieldsFor(destination)
        val seenKeys = mutableSetOf<String>()
        return rawRows.mapIndexed { idx, row ->
            val values = mutableMapOf<String, String>()
            specs.forEach { spec ->
                val colIdx = columnMapping[spec.key]
                values[spec.key] = if (colIdx != null) row.getOrNull(colIdx)?.trim().orEmpty() else ""
            }
            validateAndCheckDuplicate(idx, values, destination, existingProductKeys, existingCustomerKeys, existingSupplierKeys, seenKeys)
        }
    }

    fun revalidateRows(
        rows: List<MappedImportRow>,
        destination: ImportDestination,
        existingProductKeys: Set<String>,
        existingCustomerKeys: Set<String>,
        existingSupplierKeys: Set<String>,
    ): List<MappedImportRow> {
        val seenKeys = mutableSetOf<String>()
        return rows.mapIndexed { idx, row ->
            val revalidated = validateAndCheckDuplicate(
                idx,
                row.values,
                destination,
                existingProductKeys,
                existingCustomerKeys,
                existingSupplierKeys,
                seenKeys,
            )
            revalidated.copy(excluded = row.excluded)
        }
    }

    private fun validateAndCheckDuplicate(
        rowIndex: Int,
        values: Map<String, String>,
        destination: ImportDestination,
        existingProductKeys: Set<String>,
        existingCustomerKeys: Set<String>,
        existingSupplierKeys: Set<String>,
        seenKeys: MutableSet<String>,
    ): MappedImportRow {
        val errors = mutableListOf<String>()
        val name = values["name"].orEmpty().trim()
        if (name.isEmpty()) errors.add("Name is required")

        val isDuplicate = when (destination) {
            ImportDestination.PRODUCTS -> {
                val priceRaw = values["price"].orEmpty().trim()
                if (priceRaw.isEmpty() || MoneyFormatter.parseToMinorUnits(priceRaw) == null) {
                    errors.add("Valid selling price required")
                } else if ((MoneyFormatter.parseToMinorUnits(priceRaw) ?: -1L) < 0L) {
                    errors.add("Price cannot be negative")
                }
                val costRaw = values["cost"].orEmpty().trim()
                if (costRaw.isNotEmpty() && MoneyFormatter.parseToMinorUnits(costRaw) == null) {
                    errors.add("Invalid cost price")
                }
                val stockRaw = values["stock"].orEmpty().trim()
                if (stockRaw.isNotEmpty() && stockRaw.toIntOrNull() == null) {
                    errors.add("Stock must be a whole number")
                }
                val skuKey = values["sku"].orEmpty().trim().lowercase()
                val bcKey = values["barcode"].orEmpty().trim().lowercase()
                val nameKey = name.lowercase()
                val dup = (skuKey.isNotEmpty() && (skuKey in existingProductKeys || skuKey in seenKeys)) ||
                    (bcKey.isNotEmpty() && (bcKey in existingProductKeys || bcKey in seenKeys)) ||
                    (nameKey.isNotEmpty() && (nameKey in existingProductKeys || nameKey in seenKeys))
                if (skuKey.isNotEmpty()) seenKeys.add(skuKey)
                if (bcKey.isNotEmpty()) seenKeys.add(bcKey)
                if (nameKey.isNotEmpty()) seenKeys.add(nameKey)
                dup
            }
            ImportDestination.CUSTOMERS -> {
                val phoneKey = values["phone"].orEmpty().trim().lowercase()
                val nameKey = name.lowercase()
                val dup = (nameKey.isNotEmpty() && (nameKey in existingCustomerKeys || nameKey in seenKeys)) ||
                    (phoneKey.isNotEmpty() && (phoneKey in existingCustomerKeys || phoneKey in seenKeys))
                if (nameKey.isNotEmpty()) seenKeys.add(nameKey)
                if (phoneKey.isNotEmpty()) seenKeys.add(phoneKey)
                dup
            }
            ImportDestination.SUPPLIERS -> {
                val nameKey = name.lowercase()
                val dup = nameKey.isNotEmpty() && (nameKey in existingSupplierKeys || nameKey in seenKeys)
                if (nameKey.isNotEmpty()) seenKeys.add(nameKey)
                dup
            }
            ImportDestination.PURCHASE_DRAFT, ImportDestination.SALES_DRAFT -> {
                val unitRaw = values["unitPrice"].orEmpty().trim()
                if (unitRaw.isEmpty() || MoneyFormatter.parseToMinorUnits(unitRaw) == null) {
                    errors.add("Valid unit price required")
                }
                val qtyRaw = values["qty"].orEmpty().trim()
                if (qtyRaw.isNotEmpty() && (qtyRaw.toIntOrNull() ?: 0) <= 0) {
                    errors.add("Qty must be at least 1")
                }
                false
            }
            ImportDestination.PREVIEW_ONLY -> false
        }

        return MappedImportRow(
            rowIndex = rowIndex,
            values = values,
            validationErrors = errors,
            isDuplicate = isDuplicate,
        )
    }

    private fun normalize(raw: String): String =
        raw.lowercase().filter { it.isLetterOrDigit() }
}
