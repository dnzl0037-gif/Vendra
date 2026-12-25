package com.example.camera

import com.example.core.MoneyFormatter
import com.example.data.local.PaymentMethod
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

data class ParsedReceiptLine(
    val name: String,
    val quantity: Int = 1,
    val unitPriceMinor: Long = 0L,
    val lineTotalMinor: Long = 0L,
    val uncertain: Boolean = false,
)

data class ParsedReceipt(
    val merchantName: String = "",
    val receiptNumber: String = "",
    val transactionDateText: String = "",
    val transactionDateUtc: Long = System.currentTimeMillis(),
    val paymentMethod: String = PaymentMethod.CASH,
    val items: List<ParsedReceiptLine> = emptyList(),
    val subtotalMinor: Long = 0L,
    val discountMinor: Long = 0L,
    val taxMinor: Long = 0L,
    val totalMinor: Long = 0L,
    val uncertainFields: Set<String> = emptySet(),
    val validationMessages: List<String> = emptyList(),
    val rawText: String = "",
)

/**
 * Pure-Kotlin structured receipt/invoice parser for on-device OCR output.
 * Always flags uncertain or mismatched calculations so users confirm before saving.
 */
object OcrReceiptParser {

    const val FIELD_MERCHANT = "merchantName"
    const val FIELD_RECEIPT_NO = "receiptNumber"
    const val FIELD_DATE = "transactionDate"
    const val FIELD_SUBTOTAL = "subtotal"
    const val FIELD_DISCOUNT = "discount"
    const val FIELD_TAX = "tax"
    const val FIELD_TOTAL = "total"
    const val FIELD_PAYMENT = "paymentMethod"
    const val FIELD_ITEMS = "items"

    private val moneyRegex = Regex("""(?<!\d)(-?(?:\$|USD|ZiG|ZAR|R|£|€)?\s*\d{1,3}(?:,\d{3})*(?:\.\d{2})|-?(?:\$|USD|ZiG|ZAR|R|£|€)?\s*\d+(?:\.\d{2}))(?!\d)""", RegexOption.IGNORE_CASE)
    private val receiptNoRegex = Regex("""(?:receipt|rcpt|inv(?:oice)?|ref|order|slip|doc|trans(?:action)?)\s*(?:no\.?|num(?:ber)?|#)?\s*[:#]?\s*([A-Z0-9\-/]{3,24})""", RegexOption.IGNORE_CASE)
    private val dateTimePatterns = listOf(
        Regex("""(\d{4}[-/]\d{2}[-/]\d{2})(?:\s+(\d{1,2}:\d{2}(?::\d{2})?))?"""),
        Regex("""(\d{2}[-/]\d{2}[-/]\d{4})(?:\s+(\d{1,2}:\d{2}(?::\d{2})?))?"""),
        Regex("""(\d{1,2}\s+(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\s+\d{4})(?:\s+(\d{1,2}:\d{2}))?""", RegexOption.IGNORE_CASE),
    )

    private val skipMerchantKeywords = listOf(
        "receipt", "tax invoice", "invoice", "duplicate", "customer copy", "welcome", "thank you", "vat no", "tin", "bp no",
    )

    fun parse(rawText: String, fallbackTimeMs: Long = System.currentTimeMillis()): ParsedReceipt {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val uncertain = mutableSetOf<String>()
        val warnings = mutableListOf<String>()

        if (lines.isEmpty()) {
            return ParsedReceipt(
                transactionDateUtc = fallbackTimeMs,
                uncertainFields = setOf(FIELD_MERCHANT, FIELD_TOTAL, FIELD_ITEMS),
                validationMessages = listOf("No readable text detected. Try retaking with brighter lighting or enter details manually."),
                rawText = rawText,
            )
        }

        // 1. Merchant name — first meaningful header line without pure digits/dates/invoice boilerplate
        val merchant = lines.take(6).firstOrNull { line ->
            val lower = line.lowercase(Locale.ROOT)
            val hasLetters = line.count { it.isLetter() } >= 3
            val isBoilerplate = skipMerchantKeywords.any { lower == it || lower.startsWith("$it:") || lower.startsWith("$it #") }
            val isPhoneOrPrice = line.count { it.isDigit() } > line.count { it.isLetter() }
            hasLetters && !isBoilerplate && !isPhoneOrPrice
        } ?: ""
        if (merchant.isBlank()) uncertain.add(FIELD_MERCHANT)

        // 2. Receipt / Invoice number
        val receiptNo = lines.firstNotNullOfOrNull { line ->
            receiptNoRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
        } ?: ""
        if (receiptNo.isBlank()) uncertain.add(FIELD_RECEIPT_NO)

        // 3. Date & time
        var dateText = ""
        var dateUtc = fallbackTimeMs
        for (line in lines) {
            val match = dateTimePatterns.firstNotNullOfOrNull { it.find(line) }
            if (match != null) {
                val dPart = match.groupValues[1]
                val tPart = match.groupValues.getOrNull(2).orEmpty()
                dateText = if (tPart.isNotBlank()) "$dPart $tPart" else dPart
                parseDateUtc(dPart, tPart)?.let { dateUtc = it }
                break
            }
        }
        if (dateText.isBlank()) uncertain.add(FIELD_DATE)

        // 4. Summary totals & payment method
        var subtotal = 0L
        var discount = 0L
        var tax = 0L
        var total = 0L
        var paymentMethod = ""
        var foundPayment = false
        val itemLines = mutableListOf<ParsedReceiptLine>()

        val qtyPrefixRegex = Regex("""^(\d{1,3})\s*[xX×]\s+(.+?)\s+(?:@\s*(\d+(?:[.,]\d{1,2})?)\s+)?(?:\$|USD|ZiG|ZAR|R|£|€)?\s*(\d+(?:,\d{3})*\.\d{2})\s*$""", RegexOption.IGNORE_CASE)
        val qtyMiddleRegex = Regex("""^(.+?)\s+(\d{1,3})\s*[xX×]\s*(?:\$|USD|ZiG|ZAR|R|£|€)?\s*(\d+(?:,\d{3})*\.\d{2})\s+(?:\$|USD|ZiG|ZAR|R|£|€)?\s*(\d+(?:,\d{3})*\.\d{2})\s*$""", RegexOption.IGNORE_CASE)
        val simpleItemRegex = Regex("""^([A-Za-z][A-Za-z0-9\s\-\./,&'()]{1,42}?)\s+(?:\$|USD|ZiG|ZAR|R|£|€)?\s*(\d+(?:,\d{3})*\.\d{2})\s*$""")

        for (line in lines) {
            val lower = line.lowercase(Locale.ROOT)
            val amount = extractLastMoneyMinor(line)

            // Payment method detection
            if (!foundPayment) {
                when {
                    lower.contains("ecocash") || lower.contains("innbucks") || lower.contains("omari") || lower.contains("mobile money") -> {
                        paymentMethod = PaymentMethod.ECOCASH; foundPayment = true
                    }
                    lower.contains("visa") || lower.contains("mastercard") || lower.contains("card") || lower.contains("swipe") || lower.contains("pos") -> {
                        paymentMethod = PaymentMethod.CARD; foundPayment = true
                    }
                    lower.contains("bank") || lower.contains("eft") || lower.contains("rtgs") || lower.contains("transfer") || lower.contains("zipit") -> {
                        paymentMethod = PaymentMethod.BANK_TRANSFER; foundPayment = true
                    }
                    lower.contains("cash") -> {
                        paymentMethod = PaymentMethod.CASH; foundPayment = true
                    }
                }
            }

            // Summary keywords
            when {
                lower.contains("sub total") || lower.contains("subtotal") || lower.contains("sub-total") -> {
                    if (amount != null && amount > 0L) subtotal = amount
                    continue
                }
                lower.contains("discount") || lower.contains("disc ") || lower.startsWith("less ") || lower.contains("savings") -> {
                    if (amount != null && abs(amount) > 0L) discount = abs(amount)
                    continue
                }
                lower.contains("vat") || lower.contains("tax") || lower.contains("gst") -> {
                    if (amount != null && amount >= 0L && !lower.contains("tax invoice") && !lower.contains("vat no") && !lower.contains("vat reg")) {
                        tax = amount
                        continue
                    }
                }
                (lower.contains("grand total") || lower.contains("amount due") || lower.contains("total due") ||
                    Regex("""\btotal\b""").containsMatchIn(lower)) && !lower.contains("subtotal") && !lower.contains("sub-total") && !lower.contains("sub total") && !lower.contains("total qty") && !lower.contains("total items") -> {
                    if (amount != null && amount > 0L) total = amount
                    continue
                }
                lower.contains("change") || lower.contains("tendered") || lower.contains("amount paid") || lower.contains("balance") || lower.contains("paid by") || lower.contains("cash ") && lower.matches(Regex("""^cash\s+[\$0-9.,\s]+$""")) -> {
                    continue
                }
            }

            // Line item extraction
            if (isNonItemLine(lower)) continue

            val m1 = qtyPrefixRegex.find(line)
            if (m1 != null) {
                val qty = m1.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
                val name = m1.groupValues[2].trim()
                val unitRaw = m1.groupValues[3]
                val lineTotal = MoneyFormatter.parseToMinorUnits(m1.groupValues[4]) ?: 0L
                val unitPrice = MoneyFormatter.parseToMinorUnits(unitRaw) ?: if (qty > 0) lineTotal / qty else lineTotal
                val uncertainLine = unitPrice * qty != lineTotal
                if (name.length >= 2 && lineTotal > 0L) {
                    itemLines.add(ParsedReceiptLine(name, qty, unitPrice, lineTotal, uncertain = uncertainLine))
                    continue
                }
            }

            val m2 = qtyMiddleRegex.find(line)
            if (m2 != null) {
                val name = m2.groupValues[1].trim()
                val qty = m2.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1
                val unitPrice = MoneyFormatter.parseToMinorUnits(m2.groupValues[3]) ?: 0L
                val lineTotal = MoneyFormatter.parseToMinorUnits(m2.groupValues[4]) ?: 0L
                val uncertainLine = unitPrice * qty != lineTotal
                if (name.length >= 2 && lineTotal > 0L) {
                    itemLines.add(ParsedReceiptLine(name, qty, unitPrice, lineTotal, uncertain = uncertainLine))
                    continue
                }
            }

            val m3 = simpleItemRegex.find(line)
            if (m3 != null) {
                val name = m3.groupValues[1].trim()
                val lineTotal = MoneyFormatter.parseToMinorUnits(m3.groupValues[2]) ?: 0L
                if (name.length >= 2 && lineTotal > 0L) {
                    itemLines.add(ParsedReceiptLine(name, 1, lineTotal, lineTotal, uncertain = false))
                }
            }
        }

        if (!foundPayment) {
            paymentMethod = PaymentMethod.CASH
            uncertain.add(FIELD_PAYMENT)
        }
        if (itemLines.isEmpty()) uncertain.add(FIELD_ITEMS)

        val itemsSum = itemLines.sumOf { it.lineTotalMinor }
        if (subtotal == 0L && itemsSum > 0L) {
            subtotal = itemsSum
            uncertain.add(FIELD_SUBTOTAL)
        }
        if (total == 0L) {
            total = (subtotal - discount + tax).coerceAtLeast(0L)
            uncertain.add(FIELD_TOTAL)
            warnings.add("Total was not clearly found on the receipt; please verify before saving.")
        }

        // Cross-check calculation integrity
        val expectedFromSummary = (subtotal - discount + tax).coerceAtLeast(0L)
        if (subtotal > 0L && total > 0L && abs(expectedFromSummary - total) > 2L) {
            uncertain.add(FIELD_TOTAL)
            uncertain.add(FIELD_SUBTOTAL)
            warnings.add(
                "Subtotal (${MoneyFormatter.formatPlainDecimal(subtotal)}) - Discount (${MoneyFormatter.formatPlainDecimal(discount)}) + Tax (${MoneyFormatter.formatPlainDecimal(tax)}) = ${MoneyFormatter.formatPlainDecimal(expectedFromSummary)}, which differs from Total (${MoneyFormatter.formatPlainDecimal(total)})."
            )
        }
        if (itemLines.isNotEmpty() && subtotal > 0L && abs(itemsSum - subtotal) > 2L) {
            uncertain.add(FIELD_ITEMS)
            warnings.add(
                "Line items add up to ${MoneyFormatter.formatPlainDecimal(itemsSum)}, but Subtotal is ${MoneyFormatter.formatPlainDecimal(subtotal)}."
            )
        }
        if (itemLines.any { it.uncertain }) {
            uncertain.add(FIELD_ITEMS)
            warnings.add("One or more item quantities and unit prices do not match their line total.")
        }

        return ParsedReceipt(
            merchantName = merchant,
            receiptNumber = receiptNo,
            transactionDateText = dateText,
            transactionDateUtc = dateUtc,
            paymentMethod = paymentMethod,
            items = itemLines,
            subtotalMinor = subtotal,
            discountMinor = discount,
            taxMinor = tax,
            totalMinor = total,
            uncertainFields = uncertain,
            validationMessages = warnings,
            rawText = rawText,
        )
    }

    /**
     * Validates user-edited receipt numbers before allowing save.
     */
    fun validateTotals(
        items: List<ParsedReceiptLine>,
        subtotalMinor: Long,
        discountMinor: Long,
        taxMinor: Long,
        totalMinor: Long,
    ): List<String> {
        val issues = mutableListOf<String>()
        if (totalMinor <= 0L) issues.add("Total must be greater than zero.")
        if (discountMinor < 0L || taxMinor < 0L || subtotalMinor < 0L) {
            issues.add("Amounts cannot be negative.")
        }
        val expected = (subtotalMinor - discountMinor + taxMinor).coerceAtLeast(0L)
        if (subtotalMinor > 0L && abs(expected - totalMinor) > 2L) {
            issues.add("Expected total ${MoneyFormatter.formatPlainDecimal(expected)} does not match entered total ${MoneyFormatter.formatPlainDecimal(totalMinor)}.")
        }
        val itemsSum = items.sumOf { it.lineTotalMinor }
        if (items.isNotEmpty() && subtotalMinor > 0L && abs(itemsSum - subtotalMinor) > 2L) {
            issues.add("Items sum (${MoneyFormatter.formatPlainDecimal(itemsSum)}) differs from subtotal (${MoneyFormatter.formatPlainDecimal(subtotalMinor)}).")
        }
        return issues
    }

    private fun extractLastMoneyMinor(line: String): Long? {
        val matches = moneyRegex.findAll(line).toList()
        if (matches.isEmpty()) return null
        val raw = matches.last().groupValues[1]
            .replace(Regex("""[A-Za-z\$£€R\s]"""), "")
        return MoneyFormatter.parseToMinorUnits(raw)
    }

    private fun isNonItemLine(lower: String): Boolean {
        return lower.startsWith("tel") || lower.startsWith("phone") || lower.startsWith("date") ||
            lower.startsWith("time") || lower.startsWith("cashier") || lower.startsWith("server") ||
            lower.startsWith("receipt") || lower.startsWith("invoice") || lower.startsWith("vat") ||
            lower.startsWith("tin") || lower.startsWith("thank") || lower.startsWith("address") ||
            lower.startsWith("ecocash") || lower.startsWith("card") || lower.startsWith("visa")
    }

    private fun parseDateUtc(datePart: String, timePart: String): Long? {
        val combined = if (timePart.isNotBlank()) "$datePart $timePart" else datePart
        val formats = listOf(
            "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd",
            "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm", "yyyy/MM/dd",
            "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "dd/MM/yyyy",
            "dd-MM-yyyy HH:mm:ss", "dd-MM-yyyy HH:mm", "dd-MM-yyyy",
            "d MMM yyyy HH:mm", "d MMM yyyy", "d MMMM yyyy HH:mm", "d MMMM yyyy",
        )
        for (fmt in formats) {
            val parsed = runCatching {
                SimpleDateFormat(fmt, Locale.ENGLISH).apply { isLenient = false }.parse(combined)
            }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return null
    }
}
