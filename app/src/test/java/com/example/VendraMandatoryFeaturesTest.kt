package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.camera.OcrReceiptParser
import com.example.camera.ParsedReceiptLine
import com.example.data.local.*
import com.example.data.repository.VendraRepository
import com.example.export.InventoryPdfExporter
import com.example.importer.*
import com.example.inventory.InventoryFieldDef
import com.example.inventory.InventoryFieldType
import com.example.inventory.InventoryTemplateSchema
import com.example.inventory.InventoryTemplates
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VendraMandatoryFeaturesTest {
    private lateinit var context: Context
    private lateinit var db: VendraDatabase
    private lateinit var repo: VendraRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, VendraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = VendraRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    // --- 1. Room v1 -> v2 Non-Destructive Migration ---
    @Test
    fun roomMigration_1_to_2_preservesExistingDataAndAddsNewSchema() {
        val dbFile = context.getDatabasePath("migration_test_v1.db")
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val raw = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        raw.execSQL("CREATE TABLE accounts (id TEXT NOT NULL PRIMARY KEY, email TEXT NOT NULL, displayName TEXT NOT NULL, phone TEXT NOT NULL, passwordHash TEXT NOT NULL, passwordSalt TEXT NOT NULL, createdAtUtc INTEGER NOT NULL)")
        raw.execSQL("CREATE TABLE workspaces (id TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, name TEXT NOT NULL, businessType TEXT NOT NULL, baseCurrency TEXT NOT NULL, secondaryCurrency TEXT NOT NULL, exchangeRateMicros INTEGER NOT NULL, taxEnabled INTEGER NOT NULL, taxLabel TEXT NOT NULL, taxRateBasisPoints INTEGER NOT NULL, phone TEXT NOT NULL, address TEXT NOT NULL, receiptFooter TEXT NOT NULL, nextSaleNumber INTEGER NOT NULL, nextInvoiceNumber INTEGER NOT NULL, isDemo INTEGER NOT NULL, createdAtUtc INTEGER NOT NULL)")
        raw.execSQL("CREATE TABLE products (id TEXT NOT NULL PRIMARY KEY, workspaceId TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, category TEXT NOT NULL, sku TEXT NOT NULL, isService INTEGER NOT NULL, costMinor INTEGER NOT NULL, priceMinor INTEGER NOT NULL, currency TEXT NOT NULL, unit TEXT NOT NULL, stockQty INTEGER NOT NULL, lowStockThreshold INTEGER NOT NULL, durationMinutes INTEGER NOT NULL, supplierName TEXT NOT NULL, isArchived INTEGER NOT NULL, createdAtUtc INTEGER NOT NULL)")
        raw.execSQL("INSERT INTO accounts VALUES ('a1','owner@vendra.test','Owner','0771','h','s',1000)")
        raw.execSQL("INSERT INTO workspaces VALUES ('w1','a1','Avondale Shop','Retail','USD','ZiG',26500000,0,'VAT',1500,'','','',1001,2001,0,1000)")
        raw.execSQL("INSERT INTO products VALUES ('p1','w1','Mazoe 2L','Drink','Beverages','BEV-1',0,300,450,'USD','btl',15,5,0,'Delta',0,1000)")

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbFile.name)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) = Unit
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val support = helper.writableDatabase
        VendraDatabase.MIGRATION_1_2.migrate(support)

        // Existing product is preserved with default new columns
        support.query("SELECT name, barcode, serialNumber, imagePath, customFieldsJson FROM products WHERE id = 'p1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Mazoe 2L", c.getString(0))
            assertEquals("", c.getString(1))
            assertEquals("", c.getString(2))
            assertEquals("", c.getString(3))
            assertEquals("{}", c.getString(4))
        }
        // New tables exist and accept inserts
        support.execSQL("INSERT INTO inventory_templates VALUES ('t1','w1','Retail','retail','{}',1,2000)")
        support.execSQL("INSERT INTO scanned_receipts VALUES ('r1','w1','EXPENSE','OK Mart','R-1',2000,'CASH','USD',1000,0,0,1000,'','','[]',NULL,2000)")
        support.query("SELECT COUNT(*) FROM scanned_receipts").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
        }
        helper.close()
        raw.close()
        dbFile.delete()
    }

    // --- 2. OCR Receipt Parser ---
    @Test
    fun ocrReceiptParser_extractsStructuredFieldsAndValidatesTotals() {
        val sample = """
            OK Zimbabwe Avondale
            Receipt No: RCP-4412
            2026-12-24 14:25
            2 x Cooking Oil 2L    7.60
            1 x Maize Meal 10kg   6.80
            Subtotal: 14.40
            Discount: 0.40
            VAT: 2.10
            Total: 16.10
            Paid via EcoCash
        """.trimIndent()

        val parsed = OcrReceiptParser.parse(sample)
        assertTrue(parsed.merchantName.contains("OK Zimbabwe", ignoreCase = true))
        assertEquals("RCP-4412", parsed.receiptNumber)
        assertEquals(1440L, parsed.subtotalMinor)
        assertEquals(40L, parsed.discountMinor)
        assertEquals(210L, parsed.taxMinor)
        assertEquals(1610L, parsed.totalMinor)
        assertEquals(PaymentMethod.ECOCASH, parsed.paymentMethod)
        assertTrue(parsed.items.isNotEmpty())
        assertTrue(parsed.validationMessages.none { it.contains("mismatch", ignoreCase = true) })
    }

    @Test
    fun ocrReceiptParser_flagsMismatchAndEmptyTextHonestly() {
        val mismatched = """
            Quick Mart
            Subtotal: 10.00
            Total: 25.00
        """.trimIndent()
        val res = OcrReceiptParser.parse(mismatched)
        assertTrue(res.validationMessages.any { it.contains("differs from Total", ignoreCase = true) })

        val empty = OcrReceiptParser.parse("   ")
        assertTrue(empty.uncertainFields.contains(OcrReceiptParser.FIELD_TOTAL))
    }

    // --- 3. Inventory Templates & PDF Export ---
    @Test
    fun inventoryTemplate_roundTripsJsonAndProtectsCoreFields() {
        assertEquals(9, InventoryTemplates.presets.size)
        val schema = InventoryTemplateSchema(
            industryKey = "clothing",
            name = "Boutique",
            defaultUnit = "pcs",
            rowHeightDp = 64,
            fields = listOf(
                InventoryFieldDef("custom_season", "Season", InventoryFieldType.DROPDOWN, listOf("Summer", "Winter"), isProtected = false, isCore = false, visible = true, columnWidthDp = 110),
            ),
        )
        val decoded = InventoryTemplateSchema.fromJson(schema.toJson())
        assertNotNull(decoded)
        // Protected core fields are ALWAYS restored even if omitted from JSON
        InventoryTemplates.protectedCoreKeys.forEach { coreKey ->
            assertTrue("Missing protected core key $coreKey", decoded!!.fields.any { it.key == coreKey && it.isProtected })
        }
        assertTrue(decoded!!.fields.any { it.key == "custom_season" && it.options == listOf("Summer", "Winter") })

        val encodedVals = InventoryTemplates.encodeCustomValues(mapOf("custom_season" to "Summer", "blank" to "  "))
        val decodedVals = InventoryTemplates.decodeCustomValues(encodedVals)
        assertEquals(mapOf("custom_season" to "Summer"), decodedVals)
    }

    @Test
    fun inventoryPdfExporter_readsCoreAndCustomTemplateCellsCorrectly() {
        val p1 = ProductEntity(
            "p1", "w1", "Solar Lantern", sku = "SOL-1", barcode = "600123",
            serialNumber = "SN-99", costMinor = 800, priceMinor = 1400, stockQty = 2,
            lowStockThreshold = 5, customFieldsJson = """{"warranty":"12 Months"}""", createdAtUtc = 1000L,
        )
        val custom = InventoryTemplates.decodeCustomValues(p1.customFieldsJson)
        assertEquals("Solar Lantern", InventoryPdfExporter.readCellValue(p1, InventoryFieldDef("name", "Name"), custom))
        assertEquals("SOL-1", InventoryPdfExporter.readCellValue(p1, InventoryFieldDef("sku", "SKU"), custom))
        assertEquals("600123", InventoryPdfExporter.readCellValue(p1, InventoryFieldDef("barcode", "Barcode"), custom))
        assertEquals("SN-99", InventoryPdfExporter.readCellValue(p1, InventoryFieldDef("serialNumber", "Serial"), custom))
        assertEquals("12 Months", InventoryPdfExporter.readCellValue(p1, InventoryFieldDef("warranty", "Warranty"), custom))
        assertEquals("$14.00", InventoryPdfExporter.readCellValue(p1, InventoryFieldDef("priceMinor", "Price"), custom))
    }

    // --- 4. Multi-Format File Import Parser ---
    @Test
    fun multiFormatParser_handlesCsvJsonXmlTxtRtf() {
        // CSV (semicolon delimited)
        val csv = "name;price;stock\nBread;1.50;20\nMilk;2.00;10".toByteArray()
        val csvRes = MultiFormatFileParser.parse("items.csv", "text/csv", csv).getOrThrow()
        assertEquals(DetectedFileFormat.CSV, csvRes.format)
        assertEquals(2, csvRes.rows.size)

        // JSON wrapped object
        val json = """{"items":[{"name":"Soap","price":"1.25","sku":"SP-1"}]}""".toByteArray()
        val jsonRes = MultiFormatFileParser.parse("items.json", "application/json", json).getOrThrow()
        assertEquals(DetectedFileFormat.JSON, jsonRes.format)
        assertEquals(1, jsonRes.rows.size)

        // XML (valid)
        val xml = """<inventory><item><name>Salt</name><price>0.80</price></item></inventory>""".toByteArray()
        val xmlRes = MultiFormatFileParser.parse("items.xml", "application/xml", xml).getOrThrow()
        assertEquals(DetectedFileFormat.XML, xmlRes.format)
        assertEquals(1, xmlRes.rows.size)

        // XML XXE block
        val xxe = """<!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><r><item><name>&xxe;</name></item></r>""".toByteArray()
        assertTrue(MultiFormatFileParser.parse("evil.xml", "application/xml", xxe).isFailure)

        // TXT (pipe-delimited)
        val txt = "name | price | stock\nRice | 3.50 | 8".toByteArray()
        val txtRes = MultiFormatFileParser.parse("list.txt", "text/plain", txt).getOrThrow()
        assertEquals(DetectedFileFormat.TXT, txtRes.format)
        assertEquals(1, txtRes.rows.size)

        // RTF
        val rtf = """{\rtf1\ansi{\fonttbl{\f0 Arial;}}Invoice Total\par USD 45.00}""".toByteArray()
        val rtfRes = MultiFormatFileParser.parse("note.rtf", "application/rtf", rtf).getOrThrow()
        assertEquals(DetectedFileFormat.RTF, rtfRes.format)
        assertTrue(rtfRes.extractedText.contains("Invoice Total"))
        assertTrue(rtfRes.extractedText.contains("USD 45.00"))
    }

    @Test
    fun multiFormatParser_handlesSyntheticXlsxDocxPdfZipAndLegacyRejection() {
        // Synthetic XLSX with shared strings + sparse column refs (A1, C1)
        val xlsxBytes = buildZip(
            "xl/sharedStrings.xml" to """<sst><si><t>Product Name</t></si><si><t>Price</t></si><si><t>Sugar 2kg</t></si></sst>""".toByteArray(),
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
                <row r="2"><c r="A2" t="s"><v>2</v></c><c r="C2"><v>2.90</v></c></row>
            </sheetData></worksheet>""".toByteArray(),
        )
        val xlsxRes = MultiFormatFileParser.parse("stock.xlsx", null, xlsxBytes).getOrThrow()
        assertEquals(DetectedFileFormat.XLSX, xlsxRes.format)
        assertEquals("Product Name", xlsxRes.headers[0])
        assertEquals("Price", xlsxRes.headers[2])
        assertEquals("Sugar 2kg", xlsxRes.rows[0][0])
        assertEquals("2.90", xlsxRes.rows[0][2])

        // Synthetic DOCX with paragraph + table
        val docxBytes = buildZip(
            "word/document.xml" to """<w:document><w:body>
                <w:p><w:r><w:t>Supplier Price List</w:t></w:r></w:p>
                <w:tbl>
                    <w:tr><w:tc><w:p><w:r><w:t>Name</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Price</w:t></w:r></w:p></w:tc></w:tr>
                    <w:tr><w:tc><w:p><w:r><w:t>Tea</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>3.20</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
            </w:body></w:document>""".toByteArray(),
        )
        val docxRes = MultiFormatFileParser.parse("pricelist.docx", null, docxBytes).getOrThrow()
        assertEquals(DetectedFileFormat.DOCX, docxRes.format)
        assertTrue(docxRes.extractedText.contains("Supplier Price List"))
        assertEquals(listOf("Tea", "3.20"), docxRes.rows[0])

        // Synthetic digital PDF with FlateDecode stream
        val pdfStreamPlain = "BT /F1 12 Tf (Harare Hardware Quote USD 120.00) Tj ET".toByteArray(Charsets.ISO_8859_1)
        val deflated = deflate(pdfStreamPlain)
        val pdfOut = ByteArrayOutputStream().apply {
            write("%PDF-1.4\n1 0 obj << /Filter /FlateDecode >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
            write(deflated)
            write("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()
        val pdfRes = MultiFormatFileParser.parse("quote.pdf", "application/pdf", pdfOut).getOrThrow()
        assertEquals(DetectedFileFormat.PDF, pdfRes.format)
        assertTrue(pdfRes.extractedText.contains("Harare Hardware Quote"))

        // Safe ZIP archive inspection
        val goodZip = buildZip("items.csv" to "name,price\nOil,3.80".toByteArray())
        val zipRes = MultiFormatFileParser.parse("bundle.zip", "application/zip", goodZip).getOrThrow()
        assertEquals(DetectedFileFormat.ZIP, zipRes.format)
        assertEquals(1, zipRes.zipEntries.size)
        assertEquals(DetectedFileFormat.CSV, zipRes.zipEntries[0].format)

        // ZIP-slip traversal attack MUST fail
        val evilZip = buildZip("../evil.csv" to "name,price\nHack,0.01".toByteArray())
        assertTrue(MultiFormatFileParser.parse("bad.zip", "application/zip", evilZip).isFailure)

        // Legacy binary OLE2 DOC/XLS must be honestly flagged unsupported
        val ole2 = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(), 0, 0)
        val legacyRes = MultiFormatFileParser.parse("old_sheet.xls", null, ole2).getOrThrow()
        assertEquals(DetectedFileFormat.LEGACY_OFFICE, legacyRes.format)
        assertTrue(legacyRes.isUnsupportedLegacy)

        // Empty file rejected
        assertTrue(MultiFormatFileParser.parse("empty.csv", "text/csv", ByteArray(0)).isFailure)
    }

    // --- 5. Repository End-to-End Persistence ---
    @Test
    fun repository_handlesBatchProductsReceiptPurchaseAndDuplicateSafeImport() = runBlocking {
        val (acc, ws) = repo.registerAccount(
            displayName = "Owner",
            email = "test@vendra.app",
            phone = "0771",
            password = "password123",
            workspaceName = "Main Shop",
            businessType = "Retail",
            baseCurrency = "USD",
            seedSampleData = false,
        ).getOrThrow()
        assertNotNull(acc.id)

        // Batch product save from Inventory Camera
        val batch = listOf(
            ProductEntity("bp1", ws.id, "Widget A", sku = "W-1", barcode = "6001234", costMinor = 200, priceMinor = 400, stockQty = 5, createdAtUtc = 1000L),
            ProductEntity("bp2", ws.id, "Widget B", sku = "W-2", costMinor = 300, priceMinor = 600, stockQty = 3, createdAtUtc = 1000L),
        )
        assertEquals(2, repo.saveProductBatch(batch).getOrThrow())
        val (salesHist, movHist) = repo.getProductHistoryCounts("bp1")
        assertEquals(0, salesHist)
        assertEquals(1, movHist)

        // Purchase receipt with addStockForPurchase increases stock for existing Widget A
        repo.saveScannedReceipt(
            workspace = ws,
            classification = ReceiptClassification.PURCHASE,
            merchantName = "Wholesale Depot",
            receiptNumber = "PO-99",
            transactionDateUtc = System.currentTimeMillis(),
            paymentMethod = PaymentMethod.BANK_TRANSFER,
            items = listOf(ParsedReceiptLine("Widget A", quantity = 4, unitPriceMinor = 200, lineTotalMinor = 800)),
            subtotalMinor = 800,
            discountMinor = 0,
            taxMinor = 0,
            totalMinor = 800,
            imagePath = "",
            rawOcrText = "PO-99",
            addStockForPurchase = true,
        ).getOrThrow()
        assertEquals(9, db.vendraDao().getProductById("bp1")?.stockQty)
        assertEquals(1, db.vendraDao().getExpensesSnapshot(ws.id).size)

        // Sales receipt creates Sale + Payment
        repo.saveScannedReceipt(
            workspace = ws,
            classification = ReceiptClassification.SALE,
            merchantName = "Walk-in",
            receiptNumber = "SR-77",
            transactionDateUtc = System.currentTimeMillis(),
            paymentMethod = PaymentMethod.CASH,
            items = listOf(ParsedReceiptLine("Widget A", quantity = 1, unitPriceMinor = 400, lineTotalMinor = 400)),
            subtotalMinor = 400,
            discountMinor = 0,
            taxMinor = 0,
            totalMinor = 400,
            imagePath = "",
            rawOcrText = "SR-77",
            addStockForPurchase = false,
        ).getOrThrow()
        assertEquals(1, db.vendraDao().getSalesSnapshot(ws.id).size)

        // Duplicate-safe mapped import skips existing Widget A and inserts new Widget C
        val existingKeys = setOf("w-1", "6001234", "widget a", "w-2", "widget b")
        val mapping = ImportSchemaMapper.autoMapColumns(listOf("name", "price", "stock", "sku"), ImportDestination.PRODUCTS)
        val mapped = ImportSchemaMapper.buildMappedRows(
            rawRows = listOf(
                listOf("Widget A", "9.99", "50", "W-1"), // duplicate — must NOT overwrite 4.00
                listOf("Widget C", "7.50", "12", "W-3"), // new
                listOf("", "5.00", "2", "W-BAD"),        // invalid
            ),
            columnMapping = mapping,
            destination = ImportDestination.PRODUCTS,
            existingProductKeys = existingKeys,
            existingCustomerKeys = emptySet(),
            existingSupplierKeys = emptySet(),
        )
        assertTrue(mapped[0].isDuplicate)
        assertFalse(mapped[2].isValid)

        val imported = repo.importMappedRows(ws, ImportDestination.PRODUCTS, mapped, skipDuplicates = true, sourceFileName = "test.csv").getOrThrow()
        assertEquals(1, imported)
        assertEquals(400L, db.vendraDao().getProductById("bp1")?.priceMinor) // Original price preserved!
        assertTrue(db.vendraDao().getProductsSnapshot(ws.id).any { it.name == "Widget C" && it.stockQty == 12 })
    }

    private fun buildZip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun deflate(input: ByteArray): ByteArray {
        val def = Deflater()
        def.setInput(input)
        def.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!def.finished()) {
            val n = def.deflate(buf)
            out.write(buf, 0, n)
        }
        def.end()
        return out.toByteArray()
    }
}
