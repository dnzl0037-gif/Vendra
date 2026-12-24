package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.DateFormatter
import com.example.core.MoneyFormatter
import com.example.core.newId
import com.example.data.local.*
import com.example.data.repository.CartItemDraft
import com.example.ui.VendraUiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.TabularAmountStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreenHeader(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
        },
        actions = { action() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
fun ProductsScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
    onSaveProduct: (ProductEntity) -> Unit,
    onToggleArchive: (String, Boolean) -> Unit,
) {
    BackHandler(onBack = onBack)
    val ws = ui.activeWorkspace ?: return
    var showArchived by remember { mutableStateOf(false) }
    var showDialog by remember { mutableStateOf(false) }
    val filtered = ui.products.filter { it.isArchived == showArchived }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Products & Services", onBack) {
            FilledTonalButton(onClick = { showDialog = true }, modifier = Modifier.padding(end = 8.dp)) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !showArchived, onClick = { showArchived = false }, label = { Text("Active") })
            FilterChip(selected = showArchived, onClick = { showArchived = true }, label = { Text("Archived") })
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (filtered.isEmpty()) {
                item {
                    EmptyStatePanel(
                        Icons.Rounded.Category,
                        if (showArchived) "No archived items" else "No catalogue items yet",
                        "Add products or services with prices, costs, and low-stock thresholds.",
                        if (!showArchived) "Add Item" else null,
                        if (!showArchived) ({ showDialog = true }) else null,
                    )
                }
            } else {
                items(filtered, key = { it.id }) { p ->
                    VendraCard(contentPadding = PaddingValues(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(p.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                    if (!p.isService && p.stockQty <= p.lowStockThreshold && !p.isArchived) StatusPill("LOW STOCK")
                                    if (p.isService) StatusPill("Service")
                                }
                                Text(
                                    "${p.category}${if (p.sku.isNotBlank()) " • ${p.sku}" else ""}${if (!p.isService) " • ${p.stockQty} ${p.unit}" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    "Cost ${MoneyFormatter.format(p.costMinor, p.currency)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(MoneyFormatter.format(p.priceMinor, p.currency), style = TabularAmountStyle)
                                TextButton(onClick = { onToggleArchive(p.id, !p.isArchived) }) {
                                    Text(if (p.isArchived) "Restore" else "Archive", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        var name by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("General") }
        var sku by remember { mutableStateOf("") }
        var isService by remember { mutableStateOf(false) }
        var cost by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("10") }
        var threshold by remember { mutableStateOf("5") }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Add Catalogue Item") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isService, onCheckedChange = { isService = it })
                        Text("This is a service (no stock tracked)")
                    }
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true)
                    OutlinedTextField(value = sku, onValueChange = { sku = it }, label = { Text("SKU / Code (optional)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Price") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = cost, onValueChange = { cost = it }, label = { Text("Cost") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    }
                    if (!isService) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Opening Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = threshold, onValueChange = { threshold = it }, label = { Text("Alert At") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val priceMinor = MoneyFormatter.parseToMinorUnits(price) ?: 0L
                    val costMinor = MoneyFormatter.parseToMinorUnits(cost) ?: 0L
                    if (name.isNotBlank() && priceMinor > 0L) {
                        onSaveProduct(
                            ProductEntity(
                                id = newId(),
                                workspaceId = ws.id,
                                name = name.trim(),
                                category = category.trim().ifBlank { "General" },
                                sku = sku.trim(),
                                isService = isService,
                                costMinor = costMinor,
                                priceMinor = priceMinor,
                                currency = ws.baseCurrency,
                                stockQty = if (isService) 0 else (qty.toIntOrNull() ?: 0),
                                lowStockThreshold = threshold.toIntOrNull() ?: 5,
                                createdAtUtc = System.currentTimeMillis(),
                            )
                        )
                        showDialog = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
    onAdjustStock: (String, Int, String, String) -> Unit,
    showBackButton: Boolean = true,
    onOpenProducts: (() -> Unit)? = null,
    onOpenImport: (() -> Unit)? = null,
) {
    if (showBackButton) {
        BackHandler(onBack = onBack)
    }
    val ws = ui.activeWorkspace ?: return
    val stocked = ui.products.filter { !it.isArchived && !it.isService }
    val productMap = remember(ui.products) { ui.products.associateBy { it.id } }
    var adjustTarget by remember { mutableStateOf<ProductEntity?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (showBackButton) {
            SubScreenHeader("Inventory & Movements", onBack)
        } else {
            TopAppBar(
                title = { Text("Inventory", style = MaterialTheme.typography.headlineMedium) },
                actions = {
                    if (onOpenImport != null) {
                        IconButton(onClick = onOpenImport) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = "Import CSV or JSON")
                        }
                    }
                    if (onOpenProducts != null) {
                        FilledTonalButton(
                            onClick = onOpenProducts,
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Items")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                VendraCard {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Stock Valuation (Cost)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(MoneyFormatter.format(ui.dashboard.inventoryValuationMinor, ws.baseCurrency), style = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.primary))
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Low Stock", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${ui.dashboard.lowStockCount}", style = MaterialTheme.typography.headlineSmall.copy(color = if (ui.dashboard.lowStockCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface))
                        }
                    }
                }
            }

            item { Text("STOCK ON HAND", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(stocked, key = { it.id }) { p ->
                VendraCard(contentPadding = PaddingValues(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(p.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                if (p.stockQty <= p.lowStockThreshold) StatusPill("LOW STOCK")
                            }
                            Text("Threshold: ${p.lowStockThreshold} ${p.unit}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${p.stockQty} ${p.unit}", style = TabularAmountStyle)
                            FilledTonalButton(onClick = { adjustTarget = p }) { Text("Adjust") }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Text("RECENT MOVEMENT LOG", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (ui.inventoryMovements.isEmpty()) {
                item { Text("No movements recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(ui.inventoryMovements.take(20), key = { it.id }) { mv ->
                    val name = productMap[mv.productId]?.name ?: "Item"
                    VendraCard(contentPadding = PaddingValues(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                                Text("${mv.reason}${if (mv.note.isNotBlank()) " • ${mv.note}" else ""} • ${DateFormatter.formatRelativeDay(mv.createdAtUtc)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                text = if (mv.deltaQty > 0) "+${mv.deltaQty}" else "${mv.deltaQty}",
                                style = TabularAmountStyle.copy(color = if (mv.deltaQty > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error),
                            )
                        }
                    }
                }
            }
        }
    }

    adjustTarget?.let { p ->
        var reason by remember { mutableStateOf(MovementReason.RECEIVE) }
        var qtyStr by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adjustTarget = null },
            title = { Text("Adjust Stock: ${p.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(MovementReason.RECEIVE, MovementReason.ADJUSTMENT, MovementReason.DAMAGED).forEach { r ->
                            FilterChip(selected = reason == r, onClick = { reason = r }, label = { Text(r.lowercase().replaceFirstChar { it.uppercase() }) })
                        }
                    }
                    OutlinedTextField(
                        value = qtyStr,
                        onValueChange = { qtyStr = it },
                        label = { Text(if (reason == MovementReason.DAMAGED) "Damaged qty (deducted)" else if (reason == MovementReason.RECEIVE) "Quantity received" else "Adjustment (+/-)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Reference / note") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val raw = qtyStr.toIntOrNull() ?: 0
                    val delta = if (reason == MovementReason.DAMAGED) -kotlin.math.abs(raw) else raw
                    if (delta != 0) {
                        onAdjustStock(p.id, delta, reason, note)
                        adjustTarget = null
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { adjustTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun InvoicesScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
    onCreate: (String, CustomerEntity?, String, List<CartItemDraft>, Long, Long, String) -> Unit,
    onConvertQuote: (String) -> Unit,
    onMarkPaid: (InvoiceEntity) -> Unit,
    onSharePdf: (InvoiceEntity) -> Unit,
) {
    BackHandler(onBack = onBack)
    val ws = ui.activeWorkspace ?: return
    var showCreate by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Invoices & Quotations", onBack) {
            FilledTonalButton(onClick = { showCreate = true }, modifier = Modifier.padding(end = 8.dp)) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New")
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (ui.invoices.isEmpty()) {
                item {
                    EmptyStatePanel(
                        Icons.Rounded.Description,
                        "No invoices or quotations yet",
                        "Create numbered quotes, convert accepted quotes to invoices, and share crisp PDFs.",
                        "Create Document",
                        onAction = { showCreate = true },
                    )
                }
            } else {
                items(ui.invoices, key = { it.id }) { inv ->
                    VendraCard(contentPadding = PaddingValues(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(inv.docNumber, style = MonoCodeStyle.copy(color = MaterialTheme.colorScheme.primary))
                                Text(inv.customerNameSnapshot, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text("Due ${DateFormatter.formatShortDate(inv.dueDateUtc)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(MoneyFormatter.format(inv.totalMinor, inv.currency), style = TabularAmountStyle)
                                Spacer(Modifier.height(4.dp))
                                StatusPill(inv.status)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onSharePdf(inv) }) {
                                Icon(Icons.Rounded.PictureAsPdf, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF")
                            }
                            if (inv.type == InvoiceType.QUOTATION && inv.status != InvoiceStatus.ACCEPTED) {
                                FilledTonalButton(onClick = { onConvertQuote(inv.id) }) { Text("Convert to Invoice") }
                            } else if (inv.type == InvoiceType.INVOICE && inv.status != InvoiceStatus.PAID) {
                                FilledTonalButton(onClick = { onMarkPaid(inv) }) { Text("Mark Paid") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var docType by remember { mutableStateOf(InvoiceType.INVOICE) }
        var customerName by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("1") }
        var unitPrice by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New Document") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = docType == InvoiceType.INVOICE, onClick = { docType = InvoiceType.INVOICE }, label = { Text("Invoice") })
                        FilterChip(selected = docType == InvoiceType.QUOTATION, onClick = { docType = InvoiceType.QUOTATION }, label = { Text("Quotation") })
                    }
                    OutlinedTextField(value = customerName, onValueChange = { customerName = it }, label = { Text("Customer name") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Line item description") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Qty") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(0.4f))
                        OutlinedTextField(value = unitPrice, onValueChange = { unitPrice = it }, label = { Text("Price (${ws.baseCurrency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(0.6f))
                    }
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Terms / validity note") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val pMinor = MoneyFormatter.parseToMinorUnits(unitPrice) ?: 0L
                    val q = qty.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    if (customerName.isNotBlank() && desc.isNotBlank() && pMinor > 0L) {
                        onCreate(
                            docType,
                            null,
                            customerName.trim(),
                            listOf(CartItemDraft(null, desc.trim(), q, pMinor)),
                            0L,
                            System.currentTimeMillis() + 14L * 86_400_000L,
                            notes.trim(),
                        )
                        showCreate = false
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ExpensesScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
    onSaveExpense: (ExpenseEntity) -> Unit,
    onDeleteExpense: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val ws = ui.activeWorkspace ?: return
    var showAdd by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Expenses", onBack) {
            FilledTonalButton(onClick = { showAdd = true }, modifier = Modifier.padding(end = 8.dp)) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (ui.expenses.isEmpty()) {
                item {
                    EmptyStatePanel(Icons.Rounded.Receipt, "No expenses yet", "Log rent, utilities, fuel, and supplies for accurate estimated profit.", "Add Expense", onAction = { showAdd = true })
                }
            } else {
                items(ui.expenses, key = { it.id }) { e ->
                    VendraCard(contentPadding = PaddingValues(14.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(e.description, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text("${e.category} • ${PaymentMethod.label(e.paymentMethod)} • ${DateFormatter.formatShortDate(e.expenseDateUtc)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (e.payee.isNotBlank()) Text("Payee: ${e.payee}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("-${MoneyFormatter.format(e.amountMinor, e.currency)}", style = TabularAmountStyle.copy(color = MaterialTheme.colorScheme.error))
                                IconButton(onClick = { onDeleteExpense(e.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, "Delete expense", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        var desc by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Utilities") }
        var amount by remember { mutableStateOf("") }
        var payee by remember { mutableStateOf("") }
        var method by remember { mutableStateOf(PaymentMethod.CASH) }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add Expense") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, singleLine = true)
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category (Rent, Utilities, Fuel...)") }, singleLine = true)
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount (${ws.baseCurrency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = payee, onValueChange = { payee = it }, label = { Text("Supplier / Payee") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(PaymentMethod.CASH, PaymentMethod.ECOCASH, PaymentMethod.BANK_TRANSFER).forEach { m ->
                            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(PaymentMethod.label(m)) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amtMinor = MoneyFormatter.parseToMinorUnits(amount) ?: 0L
                    if (desc.isNotBlank() && amtMinor > 0L) {
                        val now = System.currentTimeMillis()
                        onSaveExpense(ExpenseEntity(newId(), ws.id, category.trim().ifBlank { "General" }, desc.trim(), amtMinor, ws.baseCurrency, method, payee.trim(), "", now, now))
                        showAdd = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}
