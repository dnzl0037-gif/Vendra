package com.example

import com.example.core.SalesTrendAnalytics
import com.example.core.TrendGranularity
import com.example.data.local.ExpenseEntity
import com.example.data.local.PaymentEntity
import com.example.data.local.PaymentMethod
import com.example.data.local.SaleEntity
import com.example.data.local.SaleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class SalesTrendAnalyticsTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcMillis(year: Int, month1Based: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance(utc).apply {
            set(year, month1Based - 1, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun sale(
        id: String,
        totalMinor: Long,
        createdAtUtc: Long,
        status: String = SaleStatus.PAID,
    ) = SaleEntity(
        id = id,
        workspaceId = "ws1",
        receiptNumber = "RCP-$id",
        currency = "USD",
        subtotalMinor = totalMinor,
        totalMinor = totalMinor,
        paidMinor = if (status == SaleStatus.PAID) totalMinor else 0L,
        status = status,
        createdAtUtc = createdAtUtc,
    )

    private fun expense(id: String, amountMinor: Long, dateUtc: Long) = ExpenseEntity(
        id = id,
        workspaceId = "ws1",
        category = "Supplies",
        description = "Test expense",
        amountMinor = amountMinor,
        currency = "USD",
        paymentMethod = PaymentMethod.CASH,
        expenseDateUtc = dateUtc,
        createdAtUtc = dateUtc,
    )

    private fun payment(id: String, saleId: String, amountMinor: Long, method: String, dateUtc: Long) = PaymentEntity(
        id = id,
        workspaceId = "ws1",
        saleId = saleId,
        amountMinor = amountMinor,
        currency = "USD",
        method = method,
        createdAtUtc = dateUtc,
    )

    @Test
    fun dailyReport_aggregatesBucketsExcludesRefundsAndComputesGrowth() {
        val now = utcMillis(2026, 12, 25, 15)
        val sales = listOf(
            sale("1", 5_000L, utcMillis(2026, 12, 25, 9)),     // Today
            sale("2", 3_000L, utcMillis(2026, 12, 25, 14)),    // Today
            sale("3", 4_000L, utcMillis(2026, 12, 20, 10)),    // Within 14 days
            sale("4", 9_999L, utcMillis(2026, 12, 25, 11), SaleStatus.REFUNDED),
            sale("5", 8_888L, utcMillis(2026, 12, 24, 11), SaleStatus.CANCELLED),
            sale("prior", 6_000L, utcMillis(2026, 12, 5, 10)), // Prior 14-day window (Nov 28 - Dec 11)
        )
        val expenses = listOf(
            expense("e1", 2_500L, utcMillis(2026, 12, 25, 8)),
        )
        val payments = listOf(
            payment("p1", "1", 5_000L, PaymentMethod.CASH, now),
            payment("p2", "2", 3_000L, PaymentMethod.ECOCASH, now),
            payment("p3", "3", 4_000L, PaymentMethod.CASH, now),
            payment("p4", "4", 9_999L, PaymentMethod.CARD, now), // Refunded sale excluded
        )

        val report = SalesTrendAnalytics.buildReport(
            granularity = TrendGranularity.DAILY,
            sales = sales,
            expenses = expenses,
            payments = payments,
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )

        assertEquals(14, report.points.size)
        assertEquals(12_000L, report.totalRevenueMinor)
        assertEquals(2_500L, report.totalExpensesMinor)
        assertEquals(9_500L, report.totalNetMinor)
        assertEquals(3, report.totalSalesCount)
        assertEquals(4_000L, report.averageOrderMinor)
        assertEquals(6_000L, report.previousPeriodRevenueMinor)
        assertEquals(100.0, report.growthPercent!!, 0.01)
        assertEquals("+100.0% vs prior", report.formatGrowthLabel())

        val today = report.points.last()
        assertEquals("Today", today.label)
        assertEquals(8_000L, today.revenueMinor)
        assertEquals(2_500L, today.expensesMinor)
        assertEquals(5_500L, today.netMinor)
        assertEquals(2, today.salesCount)

        assertNotNull(report.peakPoint)
        assertEquals(today.startUtcMillis, report.peakPoint!!.startUtcMillis)

        // Payment share excludes refunded sale "4"
        assertEquals(2, report.paymentBreakdown.size)
        assertEquals(PaymentMethod.CASH, report.paymentBreakdown[0].method)
        assertEquals(9_000L, report.paymentBreakdown[0].amountMinor)
        assertEquals(0.75f, report.paymentBreakdown[0].fraction, 0.001f)
        assertEquals(PaymentMethod.ECOCASH, report.paymentBreakdown[1].method)
        assertEquals(3_000L, report.paymentBreakdown[1].amountMinor)
    }

    @Test
    fun weeklyAndMonthlyReports_returnExpectedBucketCounts() {
        val now = utcMillis(2026, 12, 25, 12)
        val sales = listOf(
            sale("w1", 10_000L, utcMillis(2026, 12, 22, 10)),
            sale("w2", 7_500L, utcMillis(2026, 11, 10, 10)),
            sale("m1", 20_000L, utcMillis(2026, 2, 14, 10)),
            sale("old", 99_999L, utcMillis(2025, 11, 1, 10)), // Outside 12-month window
        )

        val weekly = SalesTrendAnalytics.buildReport(
            granularity = TrendGranularity.WEEKLY,
            sales = sales,
            expenses = emptyList(),
            payments = emptyList(),
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )
        assertEquals(12, weekly.points.size)
        assertEquals(17_500L, weekly.totalRevenueMinor)
        assertEquals(2, weekly.totalSalesCount)

        val monthly = SalesTrendAnalytics.buildReport(
            granularity = TrendGranularity.MONTHLY,
            sales = sales,
            expenses = emptyList(),
            payments = emptyList(),
            nowMillis = now,
            timeZone = utc,
            locale = Locale.US,
        )
        assertEquals(12, monthly.points.size)
        assertEquals(37_500L, monthly.totalRevenueMinor)
        assertEquals(3, monthly.totalSalesCount)
        assertEquals("Dec", monthly.points.last().label)
        assertEquals("Jan", monthly.points.first().label)
    }

    @Test
    fun emptyDataset_reportsNoActivityAndNullGrowth() {
        val report = SalesTrendAnalytics.buildReport(
            granularity = TrendGranularity.MONTHLY,
            sales = emptyList(),
            expenses = emptyList(),
            payments = emptyList(),
            nowMillis = utcMillis(2026, 12, 25),
            timeZone = utc,
            locale = Locale.US,
        )
        assertFalse(report.hasAnyActivity)
        assertNull(report.peakPoint)
        assertNull(report.growthPercent)
        assertEquals("No prior sales", report.formatGrowthLabel())
        assertTrue(report.paymentBreakdown.isEmpty())
    }
}
