package com.example.inventory

import org.json.JSONArray
import org.json.JSONObject

enum class InventoryFieldType(val label: String) {
    TEXT("Text"),
    NUMBER("Number"),
    DECIMAL("Decimal"),
    DROPDOWN("Dropdown"),
}

data class InventoryFieldDef(
    val key: String,
    val label: String,
    val type: InventoryFieldType = InventoryFieldType.TEXT,
    val options: List<String> = emptyList(),
    val isProtected: Boolean = false,
    val isCore: Boolean = false,
    val visible: Boolean = true,
    val columnWidthDp: Int = 120,
)

data class InventoryTemplateSchema(
    val industryKey: String,
    val name: String,
    val defaultUnit: String = "pcs",
    val rowHeightDp: Int = 52,
    val fields: List<InventoryFieldDef>,
) {
    fun toJson(): String {
        val arr = JSONArray()
        fields.forEach { f ->
            val obj = JSONObject()
                .put("key", f.key)
                .put("label", f.label)
                .put("type", f.type.name)
                .put("protected", f.isProtected)
                .put("core", f.isCore)
                .put("visible", f.visible)
                .put("width", f.columnWidthDp)
            val opts = JSONArray()
            f.options.forEach { opts.put(it) }
            obj.put("options", opts)
            arr.put(obj)
        }
        return JSONObject()
            .put("industryKey", industryKey)
            .put("name", name)
            .put("defaultUnit", defaultUnit)
            .put("rowHeightDp", rowHeightDp.coerceIn(40, 96))
            .put("fields", arr)
            .toString()
    }

    companion object {
        fun fromJson(raw: String?): InventoryTemplateSchema? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val root = JSONObject(raw)
                val arr = root.optJSONArray("fields") ?: return null
                val list = mutableListOf<InventoryFieldDef>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val optArr = o.optJSONArray("options")
                    val opts = mutableListOf<String>()
                    if (optArr != null) {
                        for (j in 0 until optArr.length()) {
                            val v = optArr.optString(j)
                            if (v.isNotBlank()) opts.add(v)
                        }
                    }
                    val type = runCatching { InventoryFieldType.valueOf(o.optString("type")) }
                        .getOrDefault(InventoryFieldType.TEXT)
                    val key = o.optString("key")
                    val protected = o.optBoolean("protected", false) || key in InventoryTemplates.protectedCoreKeys
                    list.add(
                        InventoryFieldDef(
                            key = key,
                            label = o.optString("label", key),
                            type = type,
                            options = opts,
                            isProtected = protected,
                            isCore = o.optBoolean("core", false) || key in InventoryTemplates.allCoreKeys,
                            visible = o.optBoolean("visible", true) || protected,
                            columnWidthDp = o.optInt("width", 120).coerceIn(72, 260),
                        )
                    )
                }
                InventoryTemplateSchema(
                    industryKey = root.optString("industryKey", "custom"),
                    name = root.optString("name", "Custom"),
                    defaultUnit = root.optString("defaultUnit", "pcs"),
                    rowHeightDp = root.optInt("rowHeightDp", 52).coerceIn(40, 96),
                    fields = ensureProtectedFields(list),
                )
            }.getOrNull()
        }

        private fun ensureProtectedFields(fields: List<InventoryFieldDef>): List<InventoryFieldDef> {
            val result = fields.toMutableList()
            for (core in InventoryTemplates.protectedCoreFieldDefs) {
                if (result.none { it.key == core.key }) {
                    result.add(0, core)
                }
            }
            return result
        }
    }
}

object InventoryTemplates {
    val protectedCoreKeys = setOf("name", "stockQty", "costMinor", "priceMinor")
    val allCoreKeys = setOf("name", "sku", "barcode", "serialNumber", "category", "supplierName", "stockQty", "unit", "lowStockThreshold", "costMinor", "priceMinor")
    val commonUnits = listOf("pcs", "box", "pack", "kg", "g", "L", "mL", "m", "set", "plate", "session", "hr")

    val protectedCoreFieldDefs = listOf(
        InventoryFieldDef("name", "Product Name", InventoryFieldType.TEXT, isProtected = true, isCore = true, visible = true, columnWidthDp = 160),
        InventoryFieldDef("stockQty", "Stock Qty", InventoryFieldType.NUMBER, isProtected = true, isCore = true, visible = true, columnWidthDp = 96),
        InventoryFieldDef("costMinor", "Cost Price", InventoryFieldType.DECIMAL, isProtected = true, isCore = true, visible = true, columnWidthDp = 104),
        InventoryFieldDef("priceMinor", "Selling Price", InventoryFieldType.DECIMAL, isProtected = true, isCore = true, visible = true, columnWidthDp = 110),
    )

    private fun baseFields(extra: List<InventoryFieldDef>): List<InventoryFieldDef> = listOf(
        InventoryFieldDef("name", "Product Name", InventoryFieldType.TEXT, isProtected = true, isCore = true, visible = true, columnWidthDp = 160),
        InventoryFieldDef("sku", "SKU", InventoryFieldType.TEXT, isCore = true, visible = true, columnWidthDp = 100),
        InventoryFieldDef("barcode", "Barcode", InventoryFieldType.TEXT, isCore = true, visible = false, columnWidthDp = 130),
        InventoryFieldDef("category", "Category", InventoryFieldType.TEXT, isCore = true, visible = true, columnWidthDp = 112),
        InventoryFieldDef("stockQty", "Stock Qty", InventoryFieldType.NUMBER, isProtected = true, isCore = true, visible = true, columnWidthDp = 92),
        InventoryFieldDef("unit", "Unit", InventoryFieldType.TEXT, isCore = true, visible = false, columnWidthDp = 76),
        InventoryFieldDef("lowStockThreshold", "Min Stock", InventoryFieldType.NUMBER, isCore = true, visible = true, columnWidthDp = 88),
        InventoryFieldDef("costMinor", "Cost Price", InventoryFieldType.DECIMAL, isProtected = true, isCore = true, visible = true, columnWidthDp = 102),
        InventoryFieldDef("priceMinor", "Selling Price", InventoryFieldType.DECIMAL, isProtected = true, isCore = true, visible = true, columnWidthDp = 108),
        InventoryFieldDef("supplierName", "Supplier", InventoryFieldType.TEXT, isCore = true, visible = false, columnWidthDp = 124),
        InventoryFieldDef("serialNumber", "Serial #", InventoryFieldType.TEXT, isCore = true, visible = false, columnWidthDp = 124),
    ) + extra

    val presets: List<InventoryTemplateSchema> = listOf(
        InventoryTemplateSchema(
            industryKey = "retail",
            name = "Retail",
            defaultUnit = "pcs",
            fields = baseFields(
                listOf(
                    InventoryFieldDef("brand", "Brand", InventoryFieldType.TEXT, columnWidthDp = 110),
                    InventoryFieldDef("shelfLocation", "Shelf / Aisle", InventoryFieldType.TEXT, columnWidthDp = 110),
                )
            ),
        ),
        InventoryTemplateSchema(
            industryKey = "clothing",
            name = "Clothing",
            defaultUnit = "pcs",
            fields = baseFields(
                listOf(
                    InventoryFieldDef("size", "Size", InventoryFieldType.DROPDOWN, listOf("XS", "S", "M", "L", "XL", "XXL"), columnWidthDp = 84),
                    InventoryFieldDef("color", "Colour", InventoryFieldType.TEXT, columnWidthDp = 96),
                    InventoryFieldDef("material", "Fabric", InventoryFieldType.TEXT, columnWidthDp = 110),
                )
            ),
        ),
        InventoryTemplateSchema(
            industryKey = "electronics",
            name = "Electronics",
            defaultUnit = "pcs",
            fields = baseFields(
                listOf(
                    InventoryFieldDef("warranty", "Warranty", InventoryFieldType.DROPDOWN, listOf("None", "3 Months", "6 Months", "12 Months", "24 Months"), columnWidthDp = 110),
                    InventoryFieldDef("condition", "Condition", InventoryFieldType.DROPDOWN, listOf("New", "Refurbished", "Used"), columnWidthDp = 104),
                    InventoryFieldDef("modelNumber", "Model #", InventoryFieldType.TEXT, columnWidthDp = 112),
                )
            ).map { if (it.key == "serialNumber") it.copy(visible = true) else it },
        ),
        InventoryTemplateSchema(
            industryKey = "groceries",
            name = "Groceries",
            defaultUnit = "pack",
            fields = baseFields(
                listOf(
                    InventoryFieldDef("expiryDate", "Expiry Date", InventoryFieldType.TEXT, columnWidthDp = 112),
                    InventoryFieldDef("batchNo", "Batch #", InventoryFieldType.TEXT, columnWidthDp = 100),
                    InventoryFieldDef("packWeight", "Weight / Vol", InventoryFieldType.TEXT, columnWidthDp = 104),
                )
            ),
        ),
        InventoryTemplateSchema(
            industryKey = "restaurants",
            name = "Restaurants",
            defaultUnit = "plate",
            fields = baseFields(
                listOf(
                    InventoryFieldDef("prepTime", "Prep Time (min)", InventoryFieldType.NUMBER, columnWidthDp = 112),
                    InventoryFieldDef("station", "Kitchen Station", InventoryFieldType.DROPDOWN, listOf("Grill", "Cold", "Bar", "Bakery", "Takeaway"), columnWidthDp = 116),
                    InventoryFieldDef("allergens", "Allergens", InventoryFieldType.TEXT, columnWidthDp = 116),
                )
            ),
        ),
        InventoryTemplateSchema(
            industryKey = "hardware",
            name = "Hardware",
            defaultUnit = "pcs",
            fields = baseFields(
                listOf(
                    InventoryFieldDef("dimensions", "Dimensions", InventoryFieldType.TEXT, columnWidthDp = 116),
                    InventoryFieldDef("material", "Material", InventoryFieldType.TEXT, columnWidthDp = 104),
                    InventoryFieldDef("binLocation", "Bin / Bay", InventoryFieldType.TEXT, columnWidthDp = 96),
                )
            ),
        ),
        InventoryTemplateSchema(
            industryKey = "beauty",
            name = "Beauty",
            defaultUnit = "pcs",
            fields = baseFields(
                listOf(
                    InventoryFieldDef("shade", "Shade / Variant", InventoryFieldType.TEXT, columnWidthDp = 112),
                    InventoryFieldDef("volume", "Volume (mL)", InventoryFieldType.TEXT, columnWidthDp = 96),
                    InventoryFieldDef("expiryDate", "Expiry Date", InventoryFieldType.TEXT, columnWidthDp = 112),
                )
            ),
        ),
        InventoryTemplateSchema(
            industryKey = "services",
            name = "Services",
            defaultUnit = "session",
            fields = baseFields(
                listOf(
                    InventoryFieldDef("duration", "Duration (min)", InventoryFieldType.NUMBER, columnWidthDp = 110),
                    InventoryFieldDef("staffSkill", "Specialist", InventoryFieldType.TEXT, columnWidthDp = 110),
                )
            ),
        ),
        InventoryTemplateSchema(
            industryKey = "custom",
            name = "Custom Inventory",
            defaultUnit = "pcs",
            fields = baseFields(emptyList()),
        ),
    )

    fun decodeCustomValues(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.opt(k)
                if (v != null && v != JSONObject.NULL) {
                    map[k] = v.toString()
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    fun encodeCustomValues(values: Map<String, String>): String {
        val obj = JSONObject()
        values.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v.trim())
        }
        return obj.toString()
    }

    fun sanitizeFieldKey(label: String): String {
        val base = label.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
        return if (base.isEmpty()) "field_${System.currentTimeMillis() % 10_000}" else "custom_$base"
    }
}
