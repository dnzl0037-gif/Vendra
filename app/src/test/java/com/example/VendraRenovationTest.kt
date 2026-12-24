package com.example

import com.example.core.DateFormatter
import com.example.core.PricingEngine
import com.example.core.VendraLocalInsightsEngine
import com.example.data.local.ExpenseEntity
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleLineItemEntity
import com.example.data.local.SaleStatus
import com.example.importer.FileImportEngine
import com.example.importer.ImportTargetType
import com.example.legal.LegalConsentRecord
import com.example.legal.LegalPolicies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VendraRenovationTest {

    // --- PricingEngine tests ---

    @Test
    fun pricingEngine_parsePercentAndSimpleDiscount() {
        assertEquals(1500, PricingEngine.parsePercentToBps("15"))
        assertEquals(1250, PricingEngine.parsePercentToBps("12.5%"))
        assertEquals(725, PricingEngine.parsePercentToBps("7,25"))
        assertEquals(0, PricingEngine.parsePercentToBps(""))
        assertEquals(0, PricingEngine.parsePercentToBps("-5"))
        assertEquals(10_000, PricingEngine.parsePercentToBps("150"))

        val line = PricingEngine.computeLine(unitPriceMinor = 10_000L, quantity = 1, discountPercentBps = 1500)
        assertEquals(10_000L, line.grossMinor)
        assertEquals(1_500L, line.discountMinor)
        assertEquals(8_500L, line.netMinor)
    }

    @Test
    fun pricingEngine_combinedItemAndOrderDiscountsWithTax() {
        // Item 1: 2 x $10.00 = $20.00, 10% off -> $2.00 off, $18.00 net
        // Item 2: 1 x $20.00 = $20.00, 0% off  -> $0.00 off, $20.00 net
        // Subtotal after item discounts = $38.00
        // Order discount 5% of $38.00 = $1.90 -> taxable = $36.10
        // Tax 15% of $36.10 = $5.415 -> half-up rounds to $5.42 (542 minor)
        // Total = $36.10 + $5.42 = $41.52 (4152 minor)
        val cart = PricingEngine.computeCart(
            lines = listOf(
                Triple(1_000L, 2, 1_000),
                Triple(2_000L, 1, 0),
            ),
            orderDiscountPercentBps = 500,
            taxEnabled = true,
            taxRateBasisPoints = 1_500,
        )
        assertEquals(4_000L, cart.grossSubtotalMinor)
        assertEquals(200L, cart.itemDiscountTotalMinor)
        assertEquals(3_800L, cart.subtotalAfterItemDiscountsMinor)
        assertEquals(190L, cart.orderDiscountMinor)
        assertEquals(390L, cart.totalDiscountMinor)
        assertEquals(3_610L, cart.taxableMinor)
        assertEquals(542L, cart.taxMinor)
        assertEquals(4_152L, cart.totalMinor)
    }

    @Test
    fun pricingEngine_halfUpRoundingAndClamping() {
        // 1 cent at 50% = 0.5 cent -> rounds half-up to 1 cent
        assertEquals(1L, PricingEngine.applyPercentBps(1L, 5_000))
        // Negative / zero inputs produce zero discount
        assertEquals(0L, PricingEngine.applyPercentBps(-500L, 1_500))
        assertEquals(0L, PricingEngine.applyPercentBps(500L, -100))
        // Over 100% clamps safely to 100%
        assertEquals(500L, PricingEngine.applyPercentBps(500L, 25_000))
    }

    // --- FileImportEngine tests ---

    @Test
    fun fileImport_csvProductsWithBomQuotesAndDuplicates() {
        val csv = "\uFEFFName,SKU,Category,Price,Cost,Stock,Reorder\n" +
            "\"Maize Meal, 10kg\",MZ-10,Groceries,7.50,5.20,12,5\n" +
            "Cooking Oil 2L,OIL-2,Groceries,4.00,3.10,4,5\n" +
            "Duplicate Oil,OIL-2,Groceries,4.00,3.10,8,5\n" +
            ",BAD-1,Groceries,2.00,1.00,1,1\n" +
            "No Price Item,NP-1,Groceries,abc,1.00,1,1\n"

        val result = FileImportEngine.parse(
            rawContent = csv,
            targetType = ImportTargetType.PRODUCTS,
            existingProductKeys = setOf("mz-10"),
        ).getOrThrow()

        assertEquals(5, result.totalRowsParsed)
        assertEquals(2, result.skippedInvalidRows)
        assertEquals(3, result.validCount)
        assertEquals(2, result.duplicateCount) // MZ-10 (existing) and OIL-2 (intra-file duplicate)
        assertEquals("Maize Meal, 10kg", result.products[0].name)
        assertEquals(750L, result.products[0].priceMinor)
        assertTrue(result.products[0].isDuplicate)
        assertFalse(result.products[1].isDuplicate)
        assertTrue(result.products[2].isDuplicate)
    }

    @Test
    fun fileImport_jsonCustomersAndSuppliersWrappedObject() {
        val json = """
            {
              "customers": [
                {"name": "Tendai Moyo", "phone": "0772111222", "email": "TENDAI@EXAMPLE.COM"},
                {"name": "Rudo Chikwanda", "phone": "0773000111"},
                {"phone": "0774000000"}
              ]
            }
        """.trimIndent()

        val custPreview = FileImportEngine.parse(
            rawContent = json,
            targetType = ImportTargetType.CUSTOMERS,
            existingCustomerKeys = setOf("0772111222"),
        ).getOrThrow()

        assertEquals(3, custPreview.totalRowsParsed)
        assertEquals(1, custPreview.skippedInvalidRows)
        assertEquals(2, custPreview.validCount)
        assertEquals(1, custPreview.duplicateCount)
        assertEquals("tendai@example.com", custPreview.customers[0].email)
        assertTrue(custPreview.customers[0].isDuplicate)

        val supJson = """[{"vendor":"Harare Wholesale","contact":"0711999888"}]"""
        val supPreview = FileImportEngine.parse(
            rawContent = supJson,
            targetType = ImportTargetType.SUPPLIERS,
        ).getOrThrow()
        assertEquals(1, supPreview.validCount)
        assertEquals("Harare Wholesale", supPreview.suppliers.first().name)
        assertEquals("0711999888", supPreview.suppliers.first().phone)
    }

    @Test
    fun fileImport_rejectsOversizedPayload() {
        val oversized = "a".repeat(FileImportEngine.MAX_FILE_BYTES + 10)
        val res = FileImportEngine.parse(oversized, ImportTargetType.PRODUCTS)
        assertTrue(res.isFailure)
    }

    // --- VendraLocalInsightsEngine tests ---

    @Test
    fun insightsEngine_reportsRealMetricsAndHonestEmptyState() {
        val now = System.currentTimeMillis()
        val emptyAnswer = VendraLocalInsightsEngine.answer(
            question = "What were my sales this month?",
            currency = "USD",
            sales = emptyList(),
            saleLines = emptyList(),
            products = emptyList(),
            expenses = emptyList(),
            nowMs = now,
        )
        assertTrue(emptyAnswer.headline.contains("No records", ignoreCase = true))

        val products = listOf(
            ProductEntity(
                id = "p1", workspaceId = "w1", name = "Bread", category = "Bakery", sku = "BR1",
                isService = false, costMinor = 100L, priceMinor = 120L, currency = "USD",
                unit = "loaf", stockQty = 2, lowStockThreshold = 5, isArchived = false, createdAtUtc = now,
            ),
            ProductEntity(
                id = "p2", workspaceId = "w1", name = "Sugar 2kg", category = "Groceries", sku = "SG2",
                isService = false, costMinor = 200L, priceMinor = 280L, currency = "USD",
                unit = "pack", stockQty = 20, lowStockThreshold = 5, isArchived = false, createdAtUtc = now,
            ),
        )
        val sales = listOf(
            SaleEntity("s1", "w1", "VND-1", "c1", "Kudzai", "USD", 560L, 0L, 0L, 560L, 260L, SaleStatus.PARTIAL, "", now),
            SaleEntity("s2", "w1", "VND-2", "c2", "Rufaro", "USD", 120L, 0L, 0L, 120L, 120L, SaleStatus.REFUNDED, "", now),
        )
        val lines = listOf(
            SaleLineItemEntity("l1", "s1", "p2", "Sugar 2kg", 2, 280L, 200L, 560L, false),
        )
        val expenses = listOf(
            ExpenseEntity(
                id = "e1", workspaceId = "w1", category = "Transport", description = "Delivery fuel",
                amountMinor = 100L, currency = "USD", paymentMethod = "Cash",
                expenseDateUtc = DateFormatter.startOfDayUtc(now), createdAtUtc = now,
            ),
        )

        val lowStock = VendraLocalInsightsEngine.answer("Which products are running low?", "USD", sales, lines, products, expenses, now)
        assertTrue(lowStock.headline.contains("1 item", ignoreCase = true))
        assertTrue(lowStock.details.first().contains("Bread"))

        val balances = VendraLocalInsightsEngine.answer("Which customers have outstanding balances?", "USD", sales, lines, products, expenses, now)
        assertTrue(balances.headline.contains("$3.00"))
        assertTrue(balances.details.first().contains("Kudzai"))

        val top = VendraLocalInsightsEngine.answer("What were my best-selling products?", "USD", sales, lines, products, expenses, now)
        assertTrue(top.headline.contains("Sugar 2kg"))

        val exp = VendraLocalInsightsEngine.answer("What were my expenses this month?", "USD", sales, lines, products, expenses, now)
        assertTrue(exp.headline.contains("$1.00"))

        val week = VendraLocalInsightsEngine.answer("Summarise this week's business activity.", "USD", sales, lines, products, expenses, now)
        assertTrue(week.headline.contains("$5.60")) // Excludes refunded sale s2
        assertTrue(week.details.any { it.contains("$0.60") }) // 5.60 - 4.00 cogs - 1.00 exp = 0.60
    }

    // --- LegalConsentRecord tests ---

    @Test
    fun legalConsentRecord_jsonRoundTripAndValidation() {
        val original = LegalConsentRecord(
            accountEmail = "Owner@Example.COM ",
            termsVersion = LegalPolicies.TERMS_VERSION,
            privacyVersion = LegalPolicies.PRIVACY_VERSION,
            acceptedAtUtc = 1_766_600_000_000L,
            accepted = true,
        )
        val json = original.toJson()
        val parsed = LegalConsentRecord.fromJson(json)
        assertNotNull(parsed)
        assertEquals("owner@example.com", parsed?.accountEmail)
        assertEquals(LegalPolicies.TERMS_VERSION, parsed?.termsVersion)
        assertEquals(LegalPolicies.PRIVACY_VERSION, parsed?.privacyVersion)
        assertEquals(1_766_600_000_000L, parsed?.acceptedAtUtc)
        assertTrue(parsed?.accepted == true)

        assertNull(LegalConsentRecord.fromJson(null))
        assertNull(LegalConsentRecord.fromJson(""))
        assertNull(LegalConsentRecord.fromJson("{not-json"))
    }
}
