package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.DateFormatter
import com.example.core.MoneyFormatter
import com.example.data.local.PaymentMethod
import com.example.data.local.SaleStatus
import com.example.ui.VendraUiState
import com.example.ui.components.VendraCard
import com.example.ui.theme.TabularAmountStyle
import com.example.ui.theme.VendraThemeExtras

@Composable
fun ReportsScreen(
    ui: VendraUiState,
    onExportSalesCsv: (android.net.Uri) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }
    val ws = ui.activeWorkspace ?: return
    val ext = VendraThemeExtras.colors
    var period by remember { mutableIntStateOf(1) } // 0=Today, 1=7D, 2=30D, 3=All

    val cutoff = remember(period) {
        when (period) {
            0 -> DateFormatter.startOfDayUtc(System.currentTimeMillis())
            1 -> DateFormatter.daysAgoStart(6)
            2 -> DateFormatter.daysAgoStart(29)
            else -> 0L
        }
    }

    val activeSales = remember(ui.sales, cutoff) {
        ui.sales.filter { it.createdAtUtc >= cutoff && it.status != SaleStatus.REFUNDED && it.status != SaleStatus.CANCELLED }
    }
    val saleIds = remember(activeSales) { activeSales.map { it.id }.toSet() }
    val periodExpenses = remember(ui.expenses, cutoff) {
        ui.expenses.filter { it.expenseDateUtc >= cutoff }
    }
    val periodPayments = remember(ui.payments, saleIds) {
        ui.payments.filter { it.saleId in saleIds }
    }

    val totalRevenue = activeSales.sumOf { it.totalMinor }
    val totalCogs = ui.saleLineItems.filter { it.saleId in saleIds }.sumOf { it.unitCostMinor * it.quantity }
    val totalExpenses = periodExpenses.sumOf { it.amountMinor }
    val estProfit = totalRevenue - totalCogs - totalExpenses
    val outstanding = activeSales.sumOf { (it.totalMinor - it.paidMinor).coerceAtLeast(0L) }

    val paymentTotals = remember(periodPayments) {
        PaymentMethod.all.map { m -> m to periodPayments.filter { it.method == m }.sumOf { it.amountMinor } }
            .filter { it.second > 0L }
            .sortedByDescending { it.second }
    }

    val topProducts = remember(ui.saleLineItems, saleIds) {
        ui.saleLineItems.filter { it.saleId in saleIds }
            .groupBy { it.nameSnapshot }
            .map { (name, items) -> Triple(name, items.sumOf { it.quantity }, items.sumOf { it.lineTotalMinor }) }
            .sortedByDescending { it.third }
            .take(5)
    }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) onExportSalesCsv(uri) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                    Text("Reports", style = MaterialTheme.typography.headlineMedium)
                }
                OutlinedButton(
                    onClick = { csvLauncher.launch("vendra_sales_${ws.baseCurrency.lowercase()}.csv") },
                    modifier = Modifier.testTag("export_csv_button"),
                ) {
                    Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("CSV")
                }
            }
        }

        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Today", "7 Days", "30 Days", "All").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = period == idx,
                        onClick = { period = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4),
                    ) { Text(label, maxLines = 1) }
                }
            }
        }

        // Profit & Loss Summary Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReportKpiCard("Revenue", MoneyFormatter.format(totalRevenue, ws.baseCurrency), "${activeSales.size} sales", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    ReportKpiCard("Expenses", MoneyFormatter.format(totalExpenses, ws.baseCurrency), "${periodExpenses.size} entries", MaterialTheme.colorScheme.error, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReportKpiCard(
                        "Est. Net Profit",
                        MoneyFormatter.format(estProfit, ws.baseCurrency),
                        "Rev − COGS − Exp",
                        if (estProfit >= 0L) ext.success else MaterialTheme.colorScheme.error,
                        Modifier.weight(1f),
                    )
                    ReportKpiCard("Outstanding", MoneyFormatter.format(outstanding, ws.baseCurrency), "Unpaid balances", ext.warning, Modifier.weight(1f))
                }
            }
        }

        // Revenue vs Expenses Bar Chart
        item {
            val primaryColor = MaterialTheme.colorScheme.primary
            val errorColor = MaterialTheme.colorScheme.error
            val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            VendraCard {
                Text("Cash Flow Comparison", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text("Revenue vs recorded expenses for selected period", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))

                val maxVal = maxOf(totalRevenue, totalExpenses, totalCogs, 1L).toFloat()
                Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
                    val barHeight = 20.dp.toPx()
                    val gap = 18.dp.toPx()
                    val w = size.width
                    val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())

                    listOf(
                        Triple(0f, totalRevenue.toFloat(), primaryColor),
                        Triple(barHeight + gap, totalCogs.toFloat(), errorColor.copy(alpha = 0.55f)),
                        Triple((barHeight + gap) * 2, totalExpenses.toFloat(), errorColor),
                    ).forEach { (y, value, color) ->
                        drawRoundRect(trackColor, Offset(0f, y), Size(w, barHeight), radius)
                        val fillW = (w * (value / maxVal)).coerceAtLeast(if (value > 0f) 6.dp.toPx() else 0f)
                        if (fillW > 0f) drawRoundRect(color, Offset(0f, y), Size(fillW, barHeight), radius)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Revenue: ${MoneyFormatter.format(totalRevenue, ws.baseCurrency)}", style = MaterialTheme.typography.labelSmall, color = primaryColor)
                    Text("COGS: ${MoneyFormatter.format(totalCogs, ws.baseCurrency)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Exp: ${MoneyFormatter.format(totalExpenses, ws.baseCurrency)}", style = MaterialTheme.typography.labelSmall, color = errorColor)
                }
            }
        }

        // Payment Methods Breakdown
        item {
            VendraCard {
                Text("Payment Methods", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                if (paymentTotals.isEmpty()) {
                    Text("No recorded payments in this period.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val sumPay = paymentTotals.sumOf { it.second }.coerceAtLeast(1L).toFloat()
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        paymentTotals.forEach { (method, amt) ->
                            val frac = (amt.toFloat() / sumPay).coerceIn(0f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(PaymentMethod.label(method), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                                    Text("${MoneyFormatter.format(amt, ws.baseCurrency)} (${(frac * 100).toInt()}%)", style = TabularAmountStyle)
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(frac)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(MaterialTheme.colorScheme.primary),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Products
        item {
            VendraCard {
                Text("Top Selling Items", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                if (topProducts.isEmpty()) {
                    Text("No item sales in this period.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        topProducts.forEachIndexed { idx, (name, qty, total) ->
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${idx + 1}. $name", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                                    Text("$qty sold", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(MoneyFormatter.format(total, ws.baseCurrency), style = TabularAmountStyle)
                            }
                        }
                    }
                }
            }
        }

        // Inventory Valuation Card
        item {
            VendraCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Inventory Valuation (Cost)", style = MaterialTheme.typography.titleMedium)
                        Text("Active stocked products × recorded unit cost", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        MoneyFormatter.format(ui.dashboard.inventoryValuationMinor, ws.baseCurrency),
                        style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }

        item {
            Text(
                "Note: All figures are calculated locally from your workspace ledger in ${ws.baseCurrency}. Estimated profit reflects revenue minus recorded cost of goods sold and recorded expenses; it does not represent statutory ZIMRA tax filing figures.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun ReportKpiCard(
    label: String,
    value: String,
    sub: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    VendraCard(modifier = modifier, contentPadding = PaddingValues(14.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleLarge.copy(color = accent))
        Spacer(Modifier.height(2.dp))
        Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
