package com.example.core

import com.example.data.local.ExpenseEntity
import com.example.data.local.PaymentEntity
import com.example.data.local.PaymentMethod
import com.example.data.local.SaleEntity
import com.example.data.local.SaleStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class TrendGranularity(
    val label: String,
    val windowLabel: String,
    val rangeTitle: String,
    val bucketCount: Int,
) {
    DAILY("Daily", "Last 14 days", "Daily Sales Trend", 14),
    WEEKLY("Weekly", "Last 12 weeks", "Weekly Sales Trend", 12),
    MONTHLY("Monthly", "Last 12 months", "Monthly Sales Trend", 12),
}

data class SalesTrendPoint(
    val label: String,
    val detailLabel: String,
    val startUtcMillis: Long,
    val endUtcMillis: Long,
    val revenueMinor: Long,
    val expensesMinor: Long,
    val salesCount: Int,
) {
    val netMinor: Long get() = revenueMinor - expensesMinor
    val averageOrderMinor: Long get() = if (salesCount > 0) revenueMinor / salesCount else 0L
}

data class PaymentShareSlice(
    val method: String,
    val label: String,
    val amountMinor: Long,
    val fraction: Float,
)

data class SalesTrendReport(
    val granularity: TrendGranularity,
    val points: List<SalesTrendPoint>,
    val totalRevenueMinor: Long,
    val totalExpensesMinor: Long,
    val totalSalesCount: Int,
    val previousPeriodRevenueMinor: Long,
    val paymentBreakdown: List<PaymentShareSlice>,
) {
    val totalNetMinor: Long get() = totalRevenueMinor - totalExpensesMinor
    val averageBucketMinor: Long get() = if (points.isNotEmpty()) totalRevenueMinor / points.size else 0L
    val averageOrderMinor: Long get() = if (totalSalesCount > 0) totalRevenueMinor / totalSalesCount else 0L
    val peakPoint: SalesTrendPoint? get() = points.filter { it.revenueMinor > 0L }.maxByOrNull { it.revenueMinor }

    /**
     * Exact percentage change against the immediately preceding equal-length window.
     * Returns null when the previous period had zero revenue so the UI never shows a fake percentage.
     */
    val growthPercent: Double?
        get() = if (previousPeriodRevenueMinor <= 0L) {
            null
        } else {
            ((totalRevenueMinor - previousPeriodRevenueMinor).toDouble() / previousPeriodRevenueMinor.toDouble()) * 100.0
        }

    val hasAnyActivity: Boolean
        get() = totalRevenueMinor > 0L || totalExpensesMinor > 0L || totalSalesCount > 0

    fun formatGrowthLabel(): String {
        val pct = growthPercent
        return when {
            pct != null -> {
                val sign = if (pct > 0.0) "+" else if (pct < 0.0) "-" else ""
                String.format(Locale.US, "%s%.1f%% vs prior", sign, abs(pct))
            }
            totalRevenueMinor > 0L -> "New activity"
            else -> "No prior sales"
        }
    }
}

/**
 * Pure local analytics engine that aggregates real SQLite sales, expenses, and payments into
 * daily, weekly, and monthly trend buckets using exact integer minor units.
 */
object SalesTrendAnalytics {

    fun buildReport(
        granularity: TrendGranularity,
        sales: List<SaleEntity>,
        expenses: List<ExpenseEntity>,
        payments: List<PaymentEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
        locale: Locale = Locale.getDefault(),
    ): SalesTrendReport {
        val activeSales = sales.filter {
            it.status != SaleStatus.REFUNDED && it.status != SaleStatus.CANCELLED
        }

        val buckets = createBuckets(granularity, nowMillis, timeZone, locale)
        if (buckets.isEmpty()) {
            return SalesTrendReport(
                granularity = granularity,
                points = emptyList(),
                totalRevenueMinor = 0L,
                totalExpensesMinor = 0L,
                totalSalesCount = 0,
                previousPeriodRevenueMinor = 0L,
                paymentBreakdown = emptyList(),
            )
        }

        val windowStart = buckets.first().startUtcMillis
        val windowEnd = buckets.last().endUtcMillis
        val priorWindowStart = computePriorWindowStart(granularity, windowStart, timeZone)

        val revenues = LongArray(buckets.size)
        val expenseTotals = LongArray(buckets.size)
        val counts = IntArray(buckets.size)
        val activeSaleIdsInWindow = HashSet<String>()
        var priorRevenue = 0L

        for (sale in activeSales) {
            val ts = sale.createdAtUtc
            if (ts in priorWindowStart until windowStart) {
                priorRevenue += sale.totalMinor
                continue
            }
            if (ts < windowStart || ts > windowEnd) continue
            val idx = findBucketIndex(buckets, ts) ?: continue
            revenues[idx] += sale.totalMinor
            counts[idx] += 1
            activeSaleIdsInWindow.add(sale.id)
        }

        for (expense in expenses) {
            val ts = expense.expenseDateUtc
            if (ts < windowStart || ts > windowEnd) continue
            val idx = findBucketIndex(buckets, ts) ?: continue
            expenseTotals[idx] += expense.amountMinor
        }

        val points = buckets.mapIndexed { idx, b ->
            SalesTrendPoint(
                label = b.label,
                detailLabel = b.detailLabel,
                startUtcMillis = b.startUtcMillis,
                endUtcMillis = b.endUtcMillis,
                revenueMinor = revenues[idx],
                expensesMinor = expenseTotals[idx],
                salesCount = counts[idx],
            )
        }

        val methodTotals = HashMap<String, Long>()
        for (payment in payments) {
            if (payment.saleId in activeSaleIdsInWindow && payment.amountMinor > 0L) {
                methodTotals[payment.method] = (methodTotals[payment.method] ?: 0L) + payment.amountMinor
            }
        }
        val paymentSum = methodTotals.values.sum()
        val breakdown = if (paymentSum > 0L) {
            methodTotals.entries
                .sortedByDescending { it.value }
                .map { (method, amount) ->
                    PaymentShareSlice(
                        method = method,
                        label = PaymentMethod.label(method),
                        amountMinor = amount,
                        fraction = amount.toFloat() / paymentSum.toFloat(),
                    )
                }
        } else {
            emptyList()
        }

        return SalesTrendReport(
            granularity = granularity,
            points = points,
            totalRevenueMinor = revenues.sum(),
            totalExpensesMinor = expenseTotals.sum(),
            totalSalesCount = counts.sum(),
            previousPeriodRevenueMinor = priorRevenue,
            paymentBreakdown = breakdown,
        )
    }

    private data class BucketWindow(
        val label: String,
        val detailLabel: String,
        val startUtcMillis: Long,
        val endUtcMillis: Long,
    )

    private fun createBuckets(
        granularity: TrendGranularity,
        nowMillis: Long,
        timeZone: TimeZone,
        locale: Locale,
    ): List<BucketWindow> {
        val count = granularity.bucketCount
        val cal = Calendar.getInstance(timeZone, locale).apply {
            firstDayOfWeek = Calendar.MONDAY
            timeInMillis = nowMillis
            resetToStartOfDay()
        }

        val result = ArrayList<BucketWindow>(count)
        when (granularity) {
            TrendGranularity.DAILY -> {
                val shortFmt = SimpleDateFormat("d/M", locale).apply { this.timeZone = timeZone }
                val dayFmt = SimpleDateFormat("EEE", locale).apply { this.timeZone = timeZone }
                val detailFmt = SimpleDateFormat("EEE, dd MMM yyyy", locale).apply { this.timeZone = timeZone }
                cal.add(Calendar.DAY_OF_YEAR, -(count - 1))
                repeat(count) { idx ->
                    val start = cal.timeInMillis
                    val date = Date(start)
                    val label = if (idx == count - 1) "Today" else if (count - 1 - idx < 7) dayFmt.format(date) else shortFmt.format(date)
                    val detail = detailFmt.format(date)
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                    val end = cal.timeInMillis - 1L
                    result.add(BucketWindow(label, detail, start, end))
                }
            }
            TrendGranularity.WEEKLY -> {
                val shortFmt = SimpleDateFormat("d MMM", locale).apply { this.timeZone = timeZone }
                val detailFmt = SimpleDateFormat("dd MMM", locale).apply { this.timeZone = timeZone }
                cal.moveToStartOfWeekMonday()
                cal.add(Calendar.WEEK_OF_YEAR, -(count - 1))
                repeat(count) {
                    val start = cal.timeInMillis
                    val label = shortFmt.format(Date(start))
                    val weekEndPreview = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 6) }.timeInMillis
                    val detail = "${detailFmt.format(Date(start))} – ${detailFmt.format(Date(weekEndPreview))}"
                    cal.add(Calendar.WEEK_OF_YEAR, 1)
                    val end = cal.timeInMillis - 1L
                    result.add(BucketWindow(label, detail, start, end))
                }
            }
            TrendGranularity.MONTHLY -> {
                val shortFmt = SimpleDateFormat("MMM", locale).apply { this.timeZone = timeZone }
                val detailFmt = SimpleDateFormat("MMMM yyyy", locale).apply { this.timeZone = timeZone }
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.add(Calendar.MONTH, -(count - 1))
                repeat(count) {
                    val start = cal.timeInMillis
                    val date = Date(start)
                    val label = shortFmt.format(date)
                    val detail = detailFmt.format(date)
                    cal.add(Calendar.MONTH, 1)
                    val end = cal.timeInMillis - 1L
                    result.add(BucketWindow(label, detail, start, end))
                }
            }
        }
        return result
    }

    private fun computePriorWindowStart(
        granularity: TrendGranularity,
        currentWindowStart: Long,
        timeZone: TimeZone,
    ): Long {
        val cal = Calendar.getInstance(timeZone).apply {
            firstDayOfWeek = Calendar.MONDAY
            timeInMillis = currentWindowStart
        }
        when (granularity) {
            TrendGranularity.DAILY -> cal.add(Calendar.DAY_OF_YEAR, -granularity.bucketCount)
            TrendGranularity.WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, -granularity.bucketCount)
            TrendGranularity.MONTHLY -> cal.add(Calendar.MONTH, -granularity.bucketCount)
        }
        return cal.timeInMillis
    }

    private fun findBucketIndex(buckets: List<BucketWindow>, timestamp: Long): Int? {
        for (i in buckets.indices) {
            val b = buckets[i]
            if (timestamp in b.startUtcMillis..b.endUtcMillis) return i
        }
        return null
    }

    private fun Calendar.resetToStartOfDay() {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun Calendar.moveToStartOfWeekMonday() {
        val day = get(Calendar.DAY_OF_WEEK)
        val delta = when (day) {
            Calendar.SUNDAY -> -6
            else -> Calendar.MONDAY - day
        }
        add(Calendar.DAY_OF_YEAR, delta)
    }
}
