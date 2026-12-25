package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.InsightAnswer
import com.example.core.VendraLocalInsightsEngine
import com.example.ui.VendraUiState
import com.example.ui.components.VendraCard

@Composable
fun InsightsScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val ws = ui.activeWorkspace ?: return
    var query by remember { mutableStateOf("") }
    val history = remember { mutableStateListOf<InsightAnswer>() }

    fun ask(prompt: String) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        val answer = VendraLocalInsightsEngine.answer(
            question = clean,
            currency = ws.baseCurrency,
            sales = ui.sales,
            saleLines = ui.saleLineItems,
            products = ui.products,
            expenses = ui.expenses,
        )
        history.add(0, answer)
        query = ""
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("VENDRA Insights", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text(
                        "On-device only — answers are computed from your real local records and never leave this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            // Compact health snapshot: calculated locally from this workspace's records.
            val activeProducts = ui.products.filter { !it.isArchived }
            val lowStock = activeProducts.count { !it.isService && it.stockQty <= it.lowStockThreshold }
            val unpaidInvoices = ui.invoices.count { it.status != "PAID" && it.status != "CANCELLED" }
            val completedSales = ui.sales.filter { it.status != "REFUNDED" && it.status != "CANCELLED" }
            val revenue = completedSales.sumOf { it.totalMinor }
            val expenseTotal = ui.expenses.sumOf { it.amountMinor }
            val healthScore = (
                100 - (lowStock * 8).coerceAtMost(32) -
                    (unpaidInvoices * 5).coerceAtMost(25) -
                    (if (completedSales.isNotEmpty() && revenue <= expenseTotal) 18 else 0) -
                    (if (activeProducts.isEmpty()) 10 else 0)
                ).coerceIn(0, 100)
            val healthLabel = when {
                healthScore >= 80 -> "Looking healthy"
                healthScore >= 55 -> "Needs attention"
                else -> "Needs a closer look"
            }
            VendraCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Business health", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                            Text(healthLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("\$healthScore/100", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary), modifier = Modifier.testTag("business_health_score"))
                    }
                    LinearProgressIndicator(
                        progress = { healthScore / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                    )
                    val healthNotes = buildList {
                        if (lowStock > 0) add(lowStock.toString() + " item(s) at or below low-stock level")
                        if (unpaidInvoices > 0) add(unpaidInvoices.toString() + " invoice(s) still unpaid")
                        if (completedSales.isNotEmpty() && revenue <= expenseTotal) add("Recorded expenses meet or exceed recorded sales")
                        if (isEmpty()) add("No urgent issues found in the records available")
                    }
                    Text(healthNotes.take(2).joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Indicative score based on saved records on this device.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VendraLocalInsightsEngine.quickPrompts.forEach { prompt ->
                    AssistChip(
                        onClick = { ask(prompt) },
                        label = { Text(prompt, maxLines = 1) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Ask about sales, stock, balances…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("insights_query_input"),
                )
                IconButton(
                    onClick = { ask(query) },
                    enabled = query.trim().isNotEmpty(),
                    modifier = Modifier.size(48.dp).testTag("insights_ask_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Ask Insights", tint = MaterialTheme.colorScheme.primary)
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (history.isEmpty()) {
                    item {
                        VendraCard(contentPadding = PaddingValues(18.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Tap a question above to inspect your business", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text(
                                    "Answers use only recorded sales, expenses, stock quantities, and customer balances in ${ws.name}.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(history) { item ->
                        VendraCard(contentPadding = PaddingValues(16.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(item.question, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(item.headline, style = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.primary))
                                item.details.forEach { d ->
                                    Text("• $d", style = MaterialTheme.typography.bodySmall)
                                }
                                if (item.note != null) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                        Text(
                                            item.note,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(8.dp),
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
}
