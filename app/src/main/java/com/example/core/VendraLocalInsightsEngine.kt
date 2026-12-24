package com.example.core

import com.example.data.local.*

data class InsightAnswer(
    val question: String,
    val headline: String,
    val details: List<String>,
    val note: String? = null,
)

/**
 * 100% on-device business insights engine.
 * Answers questions strictly from real local SQLite records — never fabricates figures
 * and never transmits private business data off the device.
 */
object VendraLocalInsightsEngine {
    val quickPrompts = listOf(
        "What were my sales this month?",
        "Which products are running low?",
        "Which customers have outstanding balances?",
        "What were my best-selling products?",
        "What were my expenses this month?",
        "Summarise this week's business activity.",
    )

    fun answer(
        question: String,
        currency: String,
        sales: List<SaleEntity>,
        saleLines: List<SaleLineItemEntity>,
        products: List<ProductEntity>,
        expenses: List<ExpenseEntity>,
        nowMs: Long = System.currentTimeMillis(),
    ): InsightAnswer {
        val q = question.trim().lowercase()
        val activeSales = sales.filter { it.status != SaleStatus.REFUNDED && it.status != SaleStatus.CANCELLED }
        val activeSaleIds = activeSales.map { it.id }.toSet()
        val weekStart = DateFormatter.daysAgoStart(6)
        val monthStart = DateFormatter.daysAgoStart(29)

        return when {
            q.contains("low") || q.contains("stock") || q.contains("reorder") -> {
                val low = products.filter { !it.isArchived && !it.isService && it.stockQty <= it.lowStockThreshold }
                    .sortedBy { it.stockQty }
                if (low.isEmpty()) {
                    InsightAnswer(
                        question = question,
                        headline = "No low-stock alerts",
                        details = listOf("All tracked active products are currently above their reorder threshold."),
                    )
                } else {
                    InsightAnswer(
                        question = question,
                        headline = "${low.size} item${if (low.size == 1) "" else "s"} running low",
                        details = low.take(8).map { "${it.name}: ${it.stockQty} ${it.unit} left (reorder at ${it.lowStockThreshold})" },
                    )
                }
            }
            q.contains("outstanding") || q.contains("owe") || q.contains("balance") || q.contains("credit") || q.contains("unpaid") -> {
                val unpaid = activeSales.filter { it.totalMinor > it.paidMinor }
                if (unpaid.isEmpty()) {
                    InsightAnswer(
                        question = question,
                        headline = "No outstanding balances",
                        details = listOf("Every recorded active sale is paid in full."),
                    )
                } else {
                    val grouped = unpaid.groupBy { it.customerNameSnapshot }
                        .mapValues { (_, list) -> list.sumOf { (it.totalMinor - it.paidMinor).coerceAtLeast(0L) } }
                        .entries.sortedByDescending { it.value }
                    val total = grouped.sumOf { it.value }
                    InsightAnswer(
                        question = question,
                        headline = "${MoneyFormatter.format(total, currency)} owed across ${grouped.size} customer${if (grouped.size == 1) "" else "s"}",
                        details = grouped.take(8).map { (name, amt) -> "$name — ${MoneyFormatter.format(amt, currency)}" },
                    )
                }
            }
            q.contains("best") || q.contains("top") || q.contains("popular") -> {
                val validLines = saleLines.filter { it.saleId in activeSaleIds }
                if (validLines.isEmpty()) {
                    InsightAnswer(
                        question = question,
                        headline = "No sales recorded yet",
                        details = listOf("Record a few sales first to see top-selling products."),
                    )
                } else {
                    val top = validLines.groupBy { it.nameSnapshot }
                        .map { (name, lines) -> Triple(name, lines.sumOf { it.quantity }, lines.sumOf { it.lineTotalMinor }) }
                        .sortedByDescending { it.third }
                    InsightAnswer(
                        question = question,
                        headline = "Top product: ${top.first().first}",
                        details = top.take(6).map { (name, qty, rev) -> "$name — $qty sold (${MoneyFormatter.format(rev, currency)})" },
                    )
                }
            }
            q.contains("expense") || q.contains("spend") || q.contains("spent") -> {
                val monthExp = expenses.filter { it.expenseDateUtc >= monthStart }
                if (monthExp.isEmpty()) {
                    InsightAnswer(
                        question = question,
                        headline = "No expenses in the last 30 days",
                        details = listOf("Record business expenses under More → Expenses to track spending and profit estimates."),
                    )
                } else {
                    val total = monthExp.sumOf { it.amountMinor }
                    val byCat = monthExp.groupBy { it.category }
                        .mapValues { (_, list) -> list.sumOf { it.amountMinor } }
                        .entries.sortedByDescending { it.value }
                    InsightAnswer(
                        question = question,
                        headline = "${MoneyFormatter.format(total, currency)} spent (last 30 days)",
                        details = byCat.take(6).map { (cat, amt) -> "$cat — ${MoneyFormatter.format(amt, currency)}" },
                    )
                }
            }
            q.contains("week") || q.contains("summar") || q.contains("activity") -> {
                val weekSales = activeSales.filter { it.createdAtUtc >= weekStart }
                val weekIds = weekSales.map { it.id }.toSet()
                val weekRev = weekSales.sumOf { it.totalMinor }
                val weekExp = expenses.filter { it.expenseDateUtc >= weekStart }.sumOf { it.amountMinor }
                val weekCogs = saleLines.filter { it.saleId in weekIds }.sumOf { it.unitCostMinor * it.quantity }
                val estProfit = weekRev - weekCogs - weekExp
                InsightAnswer(
                    question = question,
                    headline = "7-day revenue: ${MoneyFormatter.format(weekRev, currency)}",
                    details = listOf(
                        "Completed sales: ${weekSales.size}",
                        "Expenses recorded: ${MoneyFormatter.format(weekExp, currency)}",
                        "Estimated profit: ${MoneyFormatter.format(estProfit, currency)}",
                    ),
                    note = "Estimated profit subtracts recorded item costs and expenses. Missing cost entries will affect accuracy.",
                )
            }
            else -> {
                val monthSales = activeSales.filter { it.createdAtUtc >= monthStart }
                val monthIds = monthSales.map { it.id }.toSet()
                val monthRev = monthSales.sumOf { it.totalMinor }
                val monthCollected = monthSales.sumOf { it.paidMinor }
                val monthExp = expenses.filter { it.expenseDateUtc >= monthStart }.sumOf { it.amountMinor }
                val monthCogs = saleLines.filter { it.saleId in monthIds }.sumOf { it.unitCostMinor * it.quantity }
                if (monthSales.isEmpty() && monthExp == 0L) {
                    InsightAnswer(
                        question = question,
                        headline = "No records for the last 30 days",
                        details = listOf("Start recording sales or expenses to unlock live business summaries."),
                    )
                } else {
                    InsightAnswer(
                        question = question,
                        headline = "30-day sales: ${MoneyFormatter.format(monthRev, currency)}",
                        details = listOf(
                            "Transactions: ${monthSales.size}",
                            "Payments collected: ${MoneyFormatter.format(monthCollected, currency)}",
                            "Expenses: ${MoneyFormatter.format(monthExp, currency)}",
                            "Estimated profit: ${MoneyFormatter.format(monthRev - monthCogs - monthExp, currency)}",
                        ),
                        note = "Calculated directly from records stored on this device. Estimates are not audited financial statements.",
                    )
                }
            }
        }
    }
}
