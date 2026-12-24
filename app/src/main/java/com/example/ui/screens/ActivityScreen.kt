package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.DateFormatter
import com.example.core.MoneyFormatter
import com.example.data.local.PaymentMethod
import com.example.data.local.SaleStatus
import com.example.ui.VendraUiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import com.example.ui.theme.TabularAmountStyle

@Composable
fun ActivityScreen(
    ui: VendraUiState,
    onOpenSale: (String) -> Unit,
    onOpenRecordSale: () -> Unit,
) {
    var segment by remember { mutableIntStateOf(0) } // 0=Sales, 1=Expenses, 2=Payments
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }

    val filteredSales = remember(ui.sales, searchQuery, statusFilter) {
        ui.sales.filter { sale ->
            val matchesStatus = statusFilter == "ALL" || sale.status == statusFilter
            val q = searchQuery.trim().lowercase()
            val matchesSearch = q.isEmpty() ||
                sale.receiptNumber.lowercase().contains(q) ||
                sale.customerNameSnapshot.lowercase().contains(q)
            matchesStatus && matchesSearch
        }
    }

    val filteredExpenses = remember(ui.expenses, searchQuery) {
        ui.expenses.filter { e ->
            val q = searchQuery.trim().lowercase()
            q.isEmpty() || e.description.lowercase().contains(q) || e.category.lowercase().contains(q) || e.payee.lowercase().contains(q)
        }
    }

    val filteredPayments = remember(ui.payments, searchQuery) {
        ui.payments.filter { p ->
            val q = searchQuery.trim().lowercase()
            q.isEmpty() || PaymentMethod.label(p.method).lowercase().contains(q) || p.reference.lowercase().contains(q)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Activity", style = MaterialTheme.typography.headlineMedium)

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Sales", "Expenses", "Payments").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = segment == idx,
                        onClick = { segment = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                        modifier = Modifier.testTag("activity_tab_${label.lowercase()}"),
                    ) { Text(label) }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search receipts, customers, references...") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, "Clear search")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )

            if (segment == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("ALL", SaleStatus.PAID, SaleStatus.PARTIAL, SaleStatus.UNPAID, SaleStatus.REFUNDED).forEach { st ->
                        FilterChip(
                            selected = statusFilter == st,
                            onClick = { statusFilter = st },
                            label = { Text(if (st == "ALL") "All" else st.lowercase().replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (segment) {
                0 -> {
                    if (filteredSales.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                                title = "No matching sales",
                                subtitle = "Record a sale or adjust your search and status filters.",
                                actionLabel = "Record Sale",
                                onAction = onOpenRecordSale,
                            )
                        }
                    } else {
                        items(filteredSales, key = { it.id }) { sale ->
                            SaleTransactionRow(sale = sale, onClick = { onOpenSale(sale.id) })
                        }
                    }
                }
                1 -> {
                    if (filteredExpenses.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Rounded.Receipt,
                                title = "No expenses recorded",
                                subtitle = "Track rent, ZESA, fuel, and supplies from More → Expenses.",
                            )
                        }
                    } else {
                        items(filteredExpenses, key = { it.id }) { exp ->
                            VendraCard(contentPadding = PaddingValues(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(exp.description, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        Text(
                                            "${exp.category} • ${PaymentMethod.label(exp.paymentMethod)} • ${DateFormatter.formatShortDate(exp.expenseDateUtc)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (exp.payee.isNotBlank()) {
                                            Text("Payee: ${exp.payee}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Text(
                                        "-${MoneyFormatter.format(exp.amountMinor, exp.currency)}",
                                        style = TabularAmountStyle.copy(color = MaterialTheme.colorScheme.error),
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (filteredPayments.isEmpty()) {
                        item {
                            EmptyStatePanel(
                                icon = Icons.Rounded.Payments,
                                title = "No payments logged",
                                subtitle = "Payments are tracked separately from sales to support split EcoCash, cash, card, and bank allocations.",
                            )
                        }
                    } else {
                        items(filteredPayments, key = { it.id }) { pay ->
                            VendraCard(
                                onClick = { onOpenSale(pay.saleId) },
                                contentPadding = PaddingValues(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(PaymentMethod.label(pay.method), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                            if (pay.reference.isNotBlank()) {
                                                StatusPill(pay.reference.take(16))
                                            }
                                        }
                                        Text(
                                            DateFormatter.formatRelativeDay(pay.createdAtUtc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        "+${MoneyFormatter.format(pay.amountMinor, pay.currency)}",
                                        style = TabularAmountStyle,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
