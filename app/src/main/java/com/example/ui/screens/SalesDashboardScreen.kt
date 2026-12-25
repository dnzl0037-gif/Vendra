package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.MoneyFormatter
import com.example.core.SalesTrendAnalytics
import com.example.core.SalesTrendPoint
import com.example.core.TrendGranularity
import com.example.ui.VendraUiState
import com.example.ui.components.ChartDisplayMode
import com.example.ui.components.InteractiveSalesTrendChart
import com.example.ui.components.LocalOnlyBadge
import com.example.ui.components.NetProfitTrendBarChart
import com.example.ui.components.PaymentBreakdownDonutChart
import com.example.ui.components.VendraCard
import com.example.ui.theme.TabularAmountStyle
import com.example.ui.theme.VendraThemeExtras

/**
 * Full interactive Sales Dashboard Screen visualizing daily, weekly, and monthly sales trends,
 * expenses overlay, diverging net cash flow, payment method breakdown, and period-by-period rows.
 */
@Composable
fun SalesDashboardScreen(
    ui: VendraUiState,
    initialGranularity: TrendGranularity = TrendGranularity.DAILY,
    onBack: () -> Unit,
    onOpenReports: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val ws = ui.activeWorkspace ?: return
    val ext = VendraThemeExtras.colors

    var granularity by remember { mutableStateOf(initialGranularity) }
    var displayMode by remember { mutableStateOf(ChartDisplayMode.LINE) }
    var showExpenses by remember { mutableStateOf(true) }

    val report = remember(ui.sales, ui.expenses, ui.payments, granularity) {
        SalesTrendAnalytics.buildReport(
            granularity = granularity,
            sales = ui.sales,
            expenses = ui.expenses,
            payments = ui.payments,
        )
    }

    var selectedIndex by remember(granularity, report.points.size) {
        val defaultIdx = report.points.indexOfLast { it.revenueMinor > 0L || it.expensesMinor > 0L }
            .takeIf { it >= 0 }
            ?: (report.points.lastIndex).takeIf { it >= 0 }
        mutableStateOf(defaultIdx)
    }

    val selectedPoint: SalesTrendPoint? = selectedIndex?.takeIf { it in report.points.indices }?.let { report.points[it] }
    val growth = report.growthPercent
    val convertedRevenue = MoneyFormatter.convertMinor(report.totalRevenueMinor, ws.exchangeRateMicros)

    Column(modifier = Modifier.fillMaxSize()) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("dashboard_back_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Sales Dashboard",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${ws.name} • ${ws.baseCurrency}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LocalOnlyBadge(modifier = Modifier.padding(end = 8.dp))
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Daily / Weekly / Monthly Switcher
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    TrendGranularity.entries.forEachIndexed { idx, g ->
                        SegmentedButton(
                            selected = granularity == g,
                            onClick = { granularity = g },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = TrendGranularity.entries.size),
                            modifier = Modifier.testTag("dashboard_tab_${g.name.lowercase()}"),
                        ) {
                            Text(g.label, maxLines = 1)
                        }
                    }
                }
            }

            // Hero Summary Card
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = Color.Transparent,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Brush.linearGradient(listOf(ext.heroStart, ext.heroEnd)))
                            .padding(20.dp),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = granularity.windowLabel,
                                    style = MaterialTheme.typography.labelLarge.copy(color = ext.onHeroMuted),
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = when {
                                        growth != null && growth > 0.0 -> Color(0xFF059669).copy(alpha = 0.28f)
                                        growth != null && growth < 0.0 -> Color(0xFFDC2626).copy(alpha = 0.30f)
                                        else -> Color.White.copy(alpha = 0.14f)
                                    },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (growth != null && growth != 0.0) {
                                            Icon(
                                                imageVector = if (growth > 0.0) Icons.AutoMirrored.Rounded.TrendingUp else Icons.AutoMirrored.Rounded.TrendingDown,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                        Text(
                                            text = report.formatGrowthLabel(),
                                            style = MaterialTheme.typography.labelSmall.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = MoneyFormatter.format(report.totalRevenueMinor, ws.baseCurrency),
                                style = MaterialTheme.typography.displaySmall.copy(color = ext.onHero),
                            )
                            if (ws.secondaryCurrency.isNotBlank() && ws.exchangeRateMicros > 0L) {
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "≈ ${MoneyFormatter.format(convertedRevenue, ws.secondaryCurrency)}  @ 1:${MoneyFormatter.formatExchangeRate(ws.exchangeRateMicros)}",
                                    style = MaterialTheme.typography.bodySmall.copy(color = ext.onHeroMuted),
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                DashboardHeroStat(
                                    label = "Net Cash Flow",
                                    value = MoneyFormatter.format(report.totalNetMinor, ws.baseCurrency),
                                    modifier = Modifier.weight(1f),
                                )
                                DashboardHeroStat(
                                    label = "Avg Order",
                                    value = MoneyFormatter.format(report.averageOrderMinor, ws.baseCurrency),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // Primary Interactive Sales Trend Chart Card
            item {
                VendraCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(granularity.rangeTitle, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Tap or drag to inspect any period",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Chart Mode & Expenses Overlay Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = displayMode == ChartDisplayMode.LINE,
                            onClick = { displayMode = ChartDisplayMode.LINE },
                            label = { Text("Line") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ShowChart, null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("chart_mode_line"),
                        )
                        FilterChip(
                            selected = displayMode == ChartDisplayMode.BAR,
                            onClick = { displayMode = ChartDisplayMode.BAR },
                            label = { Text("Bars") },
                            leadingIcon = { Icon(Icons.Rounded.BarChart, null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("chart_mode_bar"),
                        )
                        Spacer(Modifier.weight(1f))
                        FilterChip(
                            selected = showExpenses,
                            onClick = { showExpenses = !showExpenses },
                            label = { Text("Expenses") },
                            modifier = Modifier.testTag("chart_toggle_expenses"),
                        )
                    }

                    // Selected point inspector + accessible prev/next steppers
                    if (selectedPoint != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = {
                                        val cur = selectedIndex ?: 0
                                        if (cur > 0) selectedIndex = cur - 1
                                    },
                                    enabled = (selectedIndex ?: 0) > 0,
                                    modifier = Modifier.testTag("chart_prev_point"),
                                ) {
                                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous period")
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedPoint.detailLabel,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Rev ${MoneyFormatter.format(selectedPoint.revenueMinor, ws.baseCurrency)}",
                                            style = TabularAmountStyle.copy(color = MaterialTheme.colorScheme.primary),
                                        )
                                        if (showExpenses) {
                                            Text(
                                                text = "Exp ${MoneyFormatter.format(selectedPoint.expensesMinor, ws.baseCurrency)}",
                                                style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium),
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${selectedPoint.salesCount} sale${if (selectedPoint.salesCount == 1) "" else "s"} • Net ${MoneyFormatter.format(selectedPoint.netMinor, ws.baseCurrency)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val cur = selectedIndex ?: 0
                                        if (cur < report.points.lastIndex) selectedIndex = cur + 1
                                    },
                                    enabled = (selectedIndex ?: 0) < report.points.lastIndex,
                                    modifier = Modifier.testTag("chart_next_point"),
                                ) {
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next period")
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    InteractiveSalesTrendChart(
                        report = report,
                        currency = ws.baseCurrency,
                        displayMode = displayMode,
                        selectedIndex = selectedIndex,
                        onSelectIndex = { selectedIndex = it },
                        showExpensesOverlay = showExpenses,
                        modifier = Modifier.testTag("sales_trend_canvas"),
                    )

                    Spacer(Modifier.height(8.dp))

                    // Legend strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LegendDot(MaterialTheme.colorScheme.primary, "Revenue")
                        if (showExpenses) {
                            LegendDot(MaterialTheme.colorScheme.error, "Expenses")
                        }
                    }
                }
            }

            // 2x2 KPI Insight Strip
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val peak = report.peakPoint
                        DashboardKpiTile(
                            label = "Best ${granularity.label.removeSuffix("ly").replace("Dai", "Day")}",
                            value = if (peak != null) MoneyFormatter.format(peak.revenueMinor, ws.baseCurrency) else "—",
                            sub = peak?.label ?: "No sales yet",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        DashboardKpiTile(
                            label = "Avg per ${granularity.label.removeSuffix("ly").replace("Dai", "Day")}",
                            value = MoneyFormatter.format(report.averageBucketMinor, ws.baseCurrency),
                            sub = "${report.points.size} periods",
                            accent = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DashboardKpiTile(
                            label = "Total Sales",
                            value = "${report.totalSalesCount}",
                            sub = "Completed orders",
                            accent = ext.success,
                            modifier = Modifier.weight(1f),
                        )
                        DashboardKpiTile(
                            label = "Total Expenses",
                            value = MoneyFormatter.format(report.totalExpensesMinor, ws.baseCurrency),
                            sub = granularity.windowLabel,
                            accent = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Diverging Net Cash Flow Chart
            item {
                VendraCard(contentPadding = PaddingValues(16.dp)) {
                    Text("Net Cash Flow", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Revenue minus recorded expenses per period",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    NetProfitTrendBarChart(
                        report = report,
                        currency = ws.baseCurrency,
                        selectedIndex = selectedIndex,
                        onSelectIndex = { selectedIndex = it },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        LegendDot(ext.success, "Positive")
                        LegendDot(MaterialTheme.colorScheme.error, "Negative")
                    }
                }
            }

            // Payment Mix Donut Chart
            item {
                VendraCard(contentPadding = PaddingValues(16.dp)) {
                    Text("Payment Method Share", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Tap a slice or method to inspect",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    PaymentBreakdownDonutChart(
                        slices = report.paymentBreakdown,
                        currency = ws.baseCurrency,
                    )
                }
            }

            // Period Breakdown Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Period Breakdown", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onOpenReports) {
                        Text("P&L & CSV")
                    }
                }
            }

            // Tappable Period Rows (latest first) synced with charts
            val indexedPointsReversed = report.points.mapIndexed { idx, p -> idx to p }.asReversed()
            itemsIndexed(indexedPointsReversed, key = { _, pair -> pair.second.startUtcMillis }) { _, (origIdx, point) ->
                val isSelected = origIdx == selectedIndex
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
                    border = androidx.compose.foundation.BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else ext.cardBorder,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { selectedIndex = origIdx },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = point.detailLabel,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                ),
                            )
                            Text(
                                text = "${point.salesCount} sale${if (point.salesCount == 1) "" else "s"}" +
                                    if (point.expensesMinor > 0L) " • Exp ${MoneyFormatter.format(point.expensesMinor, ws.baseCurrency)}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = MoneyFormatter.format(point.revenueMinor, ws.baseCurrency),
                                style = TabularAmountStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                            )
                            Text(
                                text = "Net ${MoneyFormatter.format(point.netMinor, ws.baseCurrency)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (point.netMinor >= 0L) ext.success else MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Refunded and cancelled sales are excluded. Prior-period comparison compares ${granularity.windowLabel.lowercase()} against the immediately preceding equal window.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DashboardHeroStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.12f),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(color = Color.White.copy(alpha = 0.78f)))
            Spacer(Modifier.height(2.dp))
            Text(value, style = TabularAmountStyle.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DashboardKpiTile(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    VendraCard(modifier = modifier, contentPadding = PaddingValues(14.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleLarge.copy(color = accent), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
