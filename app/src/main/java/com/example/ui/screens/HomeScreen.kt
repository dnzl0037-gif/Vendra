package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.DateFormatter
import com.example.core.MoneyFormatter
import com.example.core.SalesTrendAnalytics
import com.example.core.TrendGranularity
import com.example.data.local.SaleEntity
import com.example.data.local.WorkspaceEntity
import com.example.ui.DashboardPeriod
import com.example.ui.MoreSubScreen
import com.example.ui.VendraUiState
import com.example.ui.components.*
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.TabularAmountStyle
import com.example.ui.theme.VendraThemeExtras

@Composable
fun HomeScreen(
    ui: VendraUiState,
    onSwitchWorkspace: (WorkspaceEntity) -> Unit,
    onSelectPeriod: (DashboardPeriod) -> Unit,
    onOpenRecordSale: () -> Unit,
    onOpenSale: (String) -> Unit,
    onNavigateMore: (MoreSubScreen) -> Unit,
    onOpenActivity: () -> Unit,
    onOpenInventoryTab: () -> Unit,
    onOpenDashboard: () -> Unit,
) {
    val ws = ui.activeWorkspace ?: return
    val ext = VendraThemeExtras.colors
    var wsMenuExpanded by remember { mutableStateOf(false) }

    val period = ui.dashboardPeriod
    val periodRevenue = ui.dashboard.periodRevenueMinor
    val periodSalesCount = ui.dashboard.periodSalesCount
    val periodExpenses = ui.dashboard.periodExpensesMinor
    val periodProfit = ui.dashboard.periodEstimatedProfitMinor
    val convertedPeriod = MoneyFormatter.convertMinor(periodRevenue, ws.exchangeRateMicros)

    val homeGranularity = when (period) {
        DashboardPeriod.TODAY -> TrendGranularity.DAILY
        DashboardPeriod.WEEK -> TrendGranularity.WEEKLY
        DashboardPeriod.MONTH -> TrendGranularity.MONTHLY
    }
    val homeTrendReport = remember(ui.sales, ui.expenses, ui.payments, homeGranularity) {
        SalesTrendAnalytics.buildReport(
            granularity = homeGranularity,
            sales = ui.sales,
            expenses = ui.expenses,
            payments = ui.payments,
        )
    }
    var homeChartMode by remember { mutableStateOf(ChartDisplayMode.LINE) }
    var homeSelectedIdx by remember(homeGranularity, homeTrendReport.points.size) {
        val defaultIdx = homeTrendReport.points.indexOfLast { it.revenueMinor > 0L || it.expensesMinor > 0L }
            .takeIf { it >= 0 } ?: homeTrendReport.points.lastIndex.takeIf { it >= 0 }
        mutableStateOf(defaultIdx)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Header with Workspace Switcher
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { wsMenuExpanded = true }
                            .padding(vertical = 4.dp, horizontal = 4.dp)
                            .testTag("workspace_switcher"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        VendraMonogram(size = 28.dp)
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = ws.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(Icons.Rounded.KeyboardArrowDown, "Switch workspace", modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "${ws.businessType} • ${ws.baseCurrency}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    DropdownMenu(expanded = wsMenuExpanded, onDismissRequest = { wsMenuExpanded = false }) {
                        ui.workspaces.forEach { w ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(w.name, fontWeight = if (w.id == ws.id) FontWeight.Bold else FontWeight.Normal)
                                        Text("${w.businessType} (${w.baseCurrency})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        if (w.id == ws.id) Icons.Rounded.CheckCircle else Icons.Rounded.Storefront,
                                        contentDescription = null,
                                        tint = if (w.id == ws.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    wsMenuExpanded = false
                                    onSwitchWorkspace(w)
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Manage workspaces") },
                            leadingIcon = { Icon(Icons.Rounded.AddBusiness, null) },
                            onClick = {
                                wsMenuExpanded = false
                                onNavigateMore(MoreSubScreen.Workspaces)
                            },
                        )
                    }
                }
                if (ws.isDemo) {
                    StatusPill("DEMO")
                }
            }
        }

        // Real SQLite-backed Period Filter
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                DashboardPeriod.entries.forEachIndexed { idx, p ->
                    SegmentedButton(
                        selected = period == p,
                        onClick = { onSelectPeriod(p) },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = DashboardPeriod.entries.size),
                        modifier = Modifier.testTag("home_period_${p.name.lowercase()}"),
                    ) {
                        Text(p.label, maxLines = 1)
                    }
                }
            }
        }

        // Hero Revenue Card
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
                                text = period.revenueHeading,
                                style = MaterialTheme.typography.labelLarge.copy(color = ext.onHeroMuted),
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.14f),
                            ) {
                                Text(
                                    text = "$periodSalesCount sale${if (periodSalesCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.labelSmall.copy(color = Color.White),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = MoneyFormatter.format(periodRevenue, ws.baseCurrency),
                            style = MaterialTheme.typography.displaySmall.copy(color = ext.onHero),
                        )
                        if (ws.secondaryCurrency.isNotBlank() && ws.exchangeRateMicros > 0L) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "≈ ${MoneyFormatter.format(convertedPeriod, ws.secondaryCurrency)}  @ 1:${MoneyFormatter.formatExchangeRate(ws.exchangeRateMicros)}",
                                style = MaterialTheme.typography.bodySmall.copy(color = ext.onHeroMuted),
                            )
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            HeroSubStat(
                                label = "Est. Profit",
                                value = MoneyFormatter.format(periodProfit, ws.baseCurrency),
                                modifier = Modifier.weight(1f),
                            )
                            HeroSubStat(
                                label = "Expenses",
                                value = MoneyFormatter.format(periodExpenses, ws.baseCurrency),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        // Profit Estimate Clarification Note + Key KPI Pair
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                VendraCard(
                    modifier = Modifier.weight(1f),
                    onClick = onOpenActivity,
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Icon(Icons.Rounded.Schedule, null, tint = ext.warning, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = MoneyFormatter.format(ui.dashboard.totalOutstandingMinor, ws.baseCurrency),
                        style = TabularAmountStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    )
                    Text(
                        text = "Outstanding",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                VendraCard(
                    modifier = Modifier.weight(1f),
                    onClick = onOpenInventoryTab,
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Icon(
                        Icons.Rounded.Inventory2,
                        null,
                        tint = if (ui.dashboard.lowStockCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${ui.dashboard.lowStockCount} alert${if (ui.dashboard.lowStockCount == 1) "" else "s"}",
                        style = TabularAmountStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    )
                    Text(
                        text = "Low Stock",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Interactive Sales Trend Preview Card
        item {
            val activePoint = homeSelectedIdx?.takeIf { it in homeTrendReport.points.indices }?.let { homeTrendReport.points[it] }
            VendraCard(contentPadding = PaddingValues(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(homeGranularity.rangeTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (activePoint != null) {
                                "${activePoint.detailLabel}: ${MoneyFormatter.format(activePoint.revenueMinor, ws.baseCurrency)}"
                            } else {
                                homeGranularity.windowLabel
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = if (activePoint != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (activePoint != null) FontWeight.Medium else FontWeight.Normal,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(
                        onClick = onOpenDashboard,
                        modifier = Modifier.testTag("home_open_dashboard_button"),
                    ) {
                        Text("Dashboard")
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = homeChartMode == ChartDisplayMode.LINE,
                        onClick = { homeChartMode = ChartDisplayMode.LINE },
                        label = { Text("Line") },
                        modifier = Modifier.testTag("home_chart_line"),
                    )
                    FilterChip(
                        selected = homeChartMode == ChartDisplayMode.BAR,
                        onClick = { homeChartMode = ChartDisplayMode.BAR },
                        label = { Text("Bars") },
                        modifier = Modifier.testTag("home_chart_bar"),
                    )
                }
                Spacer(Modifier.height(8.dp))
                InteractiveSalesTrendChart(
                    report = homeTrendReport,
                    currency = ws.baseCurrency,
                    displayMode = homeChartMode,
                    selectedIndex = homeSelectedIdx,
                    onSelectIndex = { homeSelectedIdx = it },
                    showExpensesOverlay = true,
                    compact = true,
                    modifier = Modifier.testTag("home_sales_trend_chart"),
                )
            }
        }

        // Quick Actions Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Quick Actions", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuickActionTile("Sale", Icons.Rounded.PointOfSale, Modifier.weight(1f).testTag("quick_sale"), onOpenRecordSale)
                    QuickActionTile("Scan", Icons.Rounded.DocumentScanner, Modifier.weight(1f).testTag("quick_scan_receipt")) {
                        onNavigateMore(MoreSubScreen.CameraScanner)
                    }
                    QuickActionTile("Import", Icons.Rounded.UploadFile, Modifier.weight(1f).testTag("quick_import")) {
                        onNavigateMore(MoreSubScreen.FileImport)
                    }
                    QuickActionTile("Expense", Icons.Rounded.Receipt, Modifier.weight(1f).testTag("quick_expense")) {
                        onNavigateMore(MoreSubScreen.Expenses)
                    }
                }
            }
        }

        // Low-Stock Alert Banner (if any)
        if (ui.dashboard.lowStockCount > 0) {
            val lowItems = ui.products.filter { !it.isArchived && !it.isService && it.stockQty <= it.lowStockThreshold }
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .clickable { onOpenInventoryTab() },
                    shape = MaterialTheme.shapes.large,
                    color = ext.warningContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = ext.onWarningContainer)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${lowItems.size} item${if (lowItems.size == 1) "" else "s"} running low",
                                style = MaterialTheme.typography.titleSmall.copy(color = ext.onWarningContainer, fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                lowItems.take(3).joinToString(" • ") { "${it.name} (${it.stockQty} left)" },
                                style = MaterialTheme.typography.bodySmall.copy(color = ext.onWarningContainer.copy(alpha = 0.85f)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = ext.onWarningContainer)
                    }
                }
            }
        }

        // Recent Transactions
        item {
            SectionHeader(
                title = "Recent Transactions",
                actionLabel = "See all",
                onAction = onOpenActivity,
            )
        }

        if (ui.sales.isEmpty()) {
            item {
                VendraCard {
                    EmptyStatePanel(
                        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                        title = "No sales recorded yet",
                        subtitle = "Record your first sale to start tracking revenue, receipts, and stock movements offline.",
                        actionLabel = "Record Sale",
                        onAction = onOpenRecordSale,
                    )
                }
            }
        } else {
            items(ui.sales.take(6), key = { it.id }) { sale ->
                SaleTransactionRow(sale = sale, onClick = { onOpenSale(sale.id) })
            }
        }

        // Calculation Transparency Footer
        item {
            Text(
                text = "Est. Profit = ${period.label} revenue minus recorded item costs and expenses. Records stay private on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun HeroSubStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.12f),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(color = Color.White.copy(alpha = 0.78f)))
            Spacer(modifier = Modifier.height(2.dp))
            Text(value, style = TabularAmountStyle.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val ext = VendraThemeExtras.colors
    Surface(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .heightIn(min = 76.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, ext.cardBorder),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
fun SaleTransactionRow(sale: SaleEntity, onClick: () -> Unit) {
    VendraCard(onClick = onClick, contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InitialAvatar(name = sale.customerNameSnapshot, size = 42.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sale.customerNameSnapshot,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(sale.receiptNumber, style = MonoCodeStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        DateFormatter.formatRelativeDay(sale.createdAtUtc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = MoneyFormatter.format(sale.totalMinor, sale.currency),
                    style = TabularAmountStyle,
                )
                Spacer(modifier = Modifier.height(4.dp))
                StatusPill(sale.status)
            }
        }
    }
}
