package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.DateFormatter
import com.example.core.MoneyFormatter
import com.example.core.PricingEngine
import com.example.data.local.*
import com.example.data.repository.CartItemDraft
import com.example.data.repository.PaymentAllocationDraft
import com.example.export.DocumentExporter
import com.example.ui.VendraUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.TabularAmountStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordSaleSheet(
    ui: VendraUiState,
    onDismiss: () -> Unit,
    onSubmit: (CustomerEntity?, List<CartItemDraft>, Int, List<PaymentAllocationDraft>, String) -> Unit,
) {
    val ws = ui.activeWorkspace ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val activeProducts = remember(ui.products) { ui.products.filter { !it.isArchived } }

    var cart by remember { mutableStateOf<List<CartItemDraft>>(emptyList()) }
    var selectedCustomer by remember { mutableStateOf<CustomerEntity?>(null) }
    var customerMenu by remember { mutableStateOf(false) }
    var productMenu by remember { mutableStateOf(false) }
    var showCustomItemDialog by remember { mutableStateOf(false) }
    var discountPercentText by remember { mutableStateOf("") }
    var itemDiscountEditIndex by remember { mutableStateOf<Int?>(null) }
    var notes by remember { mutableStateOf("") }

    // Split payments support (e.g., USD 60 EcoCash + USD 40 Cash)
    var splitAllocations by remember { mutableStateOf(listOf(PaymentMethod.CASH to "")) }
    var autoFillFull by remember { mutableStateOf(true) }

    val orderDiscountBps = PricingEngine.parsePercentToBps(discountPercentText)
    val pricing = remember(cart, orderDiscountBps, ws.taxEnabled, ws.taxRateBasisPoints) {
        PricingEngine.computeCart(
            lines = cart.map { Triple(it.unitPriceMinor, it.quantity, it.discountPercentBps) },
            orderDiscountPercentBps = orderDiscountBps,
            taxEnabled = ws.taxEnabled,
            taxRateBasisPoints = ws.taxRateBasisPoints,
        )
    }
    val subtotal = pricing.grossSubtotalMinor
    val discountMinor = pricing.totalDiscountMinor
    val taxMinor = pricing.taxMinor
    val total = pricing.totalMinor

    val effectivePayments = remember(splitAllocations, autoFillFull, total) {
        if (autoFillFull && splitAllocations.size == 1 && total > 0L) {
            listOf(PaymentAllocationDraft(splitAllocations.first().first, total))
        } else {
            splitAllocations.mapNotNull { (method, amtStr) ->
                val minor = MoneyFormatter.parseToMinorUnits(amtStr) ?: 0L
                if (minor > 0L) PaymentAllocationDraft(method, minor) else null
            }
        }
    }
    val paidTotal = effectivePayments.sumOf { it.amountMinor }.coerceAtMost(total)
    val balanceDue = (total - paidTotal).coerceAtLeast(0L)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Record Sale", style = MaterialTheme.typography.headlineSmall)
                    Text("${ws.name} • ${ws.baseCurrency}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close")
                }
            }

            // Customer picker
            Box {
                OutlinedButton(
                    onClick = { customerMenu = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(Icons.Rounded.Person, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(selectedCustomer?.name ?: "Walk-in Customer", modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ArrowDropDown, null)
                }
                DropdownMenu(expanded = customerMenu, onDismissRequest = { customerMenu = false }) {
                    DropdownMenuItem(text = { Text("Walk-in Customer") }, onClick = { selectedCustomer = null; customerMenu = false })
                    ui.customers.forEach { c ->
                        DropdownMenuItem(text = { Text("${c.name}${if (c.phone.isNotBlank()) " (${c.phone})" else ""}") }, onClick = { selectedCustomer = c; customerMenu = false })
                    }
                }
            }

            // Add Catalogue / Custom Items
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.weight(1f)) {
                    FilledTonalButton(
                        onClick = { productMenu = true },
                        modifier = Modifier.fillMaxWidth().testTag("add_catalogue_item"),
                    ) {
                        Icon(Icons.Rounded.AddShoppingCart, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Item")
                    }
                    DropdownMenu(expanded = productMenu, onDismissRequest = { productMenu = false }) {
                        if (activeProducts.isEmpty()) {
                            DropdownMenuItem(text = { Text("No catalogue items yet") }, onClick = { productMenu = false })
                        } else {
                            activeProducts.forEach { p ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(p.name, fontWeight = FontWeight.Medium)
                                            Text(
                                                "${MoneyFormatter.format(p.priceMinor, ws.baseCurrency)}${if (!p.isService) " • ${p.stockQty} in stock" else " • Service"}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                    onClick = {
                                        val idx = cart.indexOfFirst { it.productId == p.id }
                                        cart = if (idx >= 0) {
                                            cart.toMutableList().apply { set(idx, get(idx).copy(quantity = get(idx).quantity + 1)) }
                                        } else {
                                            cart + CartItemDraft(p.id, p.name, 1, p.priceMinor, p.costMinor, p.isService)
                                        }
                                        productMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = { showCustomItemDialog = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Custom Line")
                }
            }

            // Cart items
            if (cart.isNotEmpty()) {
                VendraCard(contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        cart.forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    val lp = PricingEngine.computeLine(item.unitPriceMinor, item.quantity, item.discountPercentBps)
                                    Text(item.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                    Text(
                                        buildString {
                                            append(MoneyFormatter.format(item.unitPriceMinor, ws.baseCurrency))
                                            if (item.discountPercentBps > 0) {
                                                append(" • -${MoneyFormatter.formatPercentBasisPoints(item.discountPercentBps)} (-${MoneyFormatter.format(lp.discountMinor, ws.baseCurrency)})")
                                            }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (item.discountPercentBps > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(
                                        onClick = { itemDiscountEditIndex = idx },
                                        contentPadding = PaddingValues(0.dp),
                                        modifier = Modifier.heightIn(min = 36.dp),
                                    ) {
                                        Text(
                                            if (item.discountPercentBps > 0) "Edit item %" else "+ Item discount %",
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        cart = cart.toMutableList().apply {
                                            if (item.quantity <= 1) removeAt(idx) else set(idx, item.copy(quantity = item.quantity - 1))
                                        }
                                    }
                                ) { Icon(Icons.Rounded.RemoveCircleOutline, "Decrease quantity") }
                                Text("${item.quantity}", style = TabularAmountStyle)
                                IconButton(
                                    onClick = {
                                        cart = cart.toMutableList().apply { set(idx, item.copy(quantity = item.quantity + 1)) }
                                    }
                                ) { Icon(Icons.Rounded.AddCircleOutline, "Increase quantity") }
                            }
                            if (idx < cart.lastIndex) HorizontalDivider()
                        }
                    }
                }
            }

            // Transaction-level Percentage Discount & Totals
            OutlinedTextField(
                value = discountPercentText,
                onValueChange = { discountPercentText = it },
                label = { Text("Whole-sale discount (%)") },
                supportingText = {
                    if (orderDiscountBps > 0) {
                        Text("${MoneyFormatter.formatPercentBasisPoints(orderDiscountBps)} off = -${MoneyFormatter.format(pricing.orderDiscountMinor, ws.baseCurrency)}")
                    } else {
                        Text("Enter a percentage (e.g. 15 for 15% off).")
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("sale_discount_percent"),
            )

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SummaryRow("Subtotal", MoneyFormatter.format(subtotal, ws.baseCurrency))
                    if (pricing.itemDiscountTotalMinor > 0L) {
                        SummaryRow("Item discounts", "-${MoneyFormatter.format(pricing.itemDiscountTotalMinor, ws.baseCurrency)}")
                    }
                    if (pricing.orderDiscountMinor > 0L) {
                        SummaryRow(
                            "Sale discount (${MoneyFormatter.formatPercentBasisPoints(orderDiscountBps)})",
                            "-${MoneyFormatter.format(pricing.orderDiscountMinor, ws.baseCurrency)}",
                        )
                    }
                    if (taxMinor > 0L) SummaryRow("${ws.taxLabel} (${MoneyFormatter.formatPercentBasisPoints(ws.taxRateBasisPoints)})", MoneyFormatter.format(taxMinor, ws.baseCurrency))
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Total", style = MaterialTheme.typography.titleMedium)
                        Text(MoneyFormatter.format(total, ws.baseCurrency), style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.primary))
                    }
                }
            }

            // Split Payments
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Payment Allocation", style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Paid in full", style = MaterialTheme.typography.bodySmall)
                        Switch(
                            checked = autoFillFull,
                            onCheckedChange = {
                                autoFillFull = it
                                if (!it && splitAllocations.size == 1 && total > 0L) {
                                    splitAllocations = listOf(splitAllocations.first().first to MoneyFormatter.formatPlainDecimal(total))
                                }
                            },
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }

                splitAllocations.forEachIndexed { idx, (method, amt) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        var mMenu by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { mMenu = true }) {
                                Text(PaymentMethod.label(method))
                            }
                            DropdownMenu(expanded = mMenu, onDismissRequest = { mMenu = false }) {
                                PaymentMethod.all.forEach { pm ->
                                    DropdownMenuItem(text = { Text(PaymentMethod.label(pm)) }, onClick = {
                                        splitAllocations = splitAllocations.toMutableList().apply { set(idx, pm to amt) }
                                        mMenu = false
                                    })
                                }
                            }
                        }
                        if (!autoFillFull) {
                            OutlinedTextField(
                                value = amt,
                                onValueChange = { v ->
                                    splitAllocations = splitAllocations.toMutableList().apply { set(idx, method to v) }
                                },
                                label = { Text("Amount") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Text(
                                MoneyFormatter.format(total, ws.baseCurrency),
                                style = TabularAmountStyle,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (splitAllocations.size > 1) {
                            IconButton(onClick = {
                                splitAllocations = splitAllocations.toMutableList().apply { removeAt(idx) }
                            }) { Icon(Icons.Rounded.Close, "Remove payment") }
                        }
                    }
                }

                if (!autoFillFull) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = {
                            val nextMethod = if (splitAllocations.any { it.first == PaymentMethod.ECOCASH }) PaymentMethod.CASH else PaymentMethod.ECOCASH
                            splitAllocations = splitAllocations + (nextMethod to "")
                        }) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Split payment")
                        }
                        Text(
                            if (balanceDue > 0L) "Balance due: ${MoneyFormatter.format(balanceDue, ws.baseCurrency)}" else "Fully allocated",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (balanceDue > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Receipt note (optional)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            Text(
                "Note: Selecting EcoCash, Card, or Bank Transfer records your payment entry locally and does not verify an external provider settlement.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = { onSubmit(selectedCustomer, cart, orderDiscountBps, effectivePayments, notes) },
                enabled = cart.isNotEmpty() && !ui.isBusy,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("save_sale_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Save Sale • ${MoneyFormatter.format(total, ws.baseCurrency)}")
            }
        }
    }

    itemDiscountEditIndex?.let { editIdx ->
        val current = cart.getOrNull(editIdx)
        if (current != null) {
            var pctText by remember(editIdx) {
                mutableStateOf(
                    if (current.discountPercentBps > 0) {
                        MoneyFormatter.formatPercentBasisPoints(current.discountPercentBps).removeSuffix("%")
                    } else ""
                )
            }
            val parsedBps = PricingEngine.parsePercentToBps(pctText)
            val previewLine = PricingEngine.computeLine(current.unitPriceMinor, current.quantity, parsedBps)
            AlertDialog(
                onDismissRequest = { itemDiscountEditIndex = null },
                title = { Text("Discount: ${current.name}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = pctText,
                            onValueChange = { pctText = it },
                            label = { Text("Discount %") },
                            supportingText = {
                                Text("Reduction: -${MoneyFormatter.format(previewLine.discountMinor, ws.baseCurrency)} • Net: ${MoneyFormatter.format(previewLine.netMinor, ws.baseCurrency)}")
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        cart = cart.toMutableList().apply {
                            set(editIdx, current.copy(discountPercentBps = parsedBps))
                        }
                        itemDiscountEditIndex = null
                    }) { Text("Apply") }
                },
                dismissButton = {
                    TextButton(onClick = { itemDiscountEditIndex = null }) { Text("Cancel") }
                },
            )
        } else {
            itemDiscountEditIndex = null
        }
    }

    if (showCustomItemDialog) {
        var name by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("") }
        var qty by remember { mutableStateOf("1") }
        AlertDialog(
            onDismissRequest = { showCustomItemDialog = false },
            title = { Text("Custom Line Item") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Description") }, singleLine = true)
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Unit Price (${ws.baseCurrency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = qty, onValueChange = { qty = it }, label = { Text("Quantity") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val pMinor = MoneyFormatter.parseToMinorUnits(price) ?: 0L
                    val q = qty.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    if (name.isNotBlank() && pMinor > 0L) {
                        cart = cart + CartItemDraft(null, name.trim(), q, pMinor, 0L, false)
                        showCustomItemDialog = false
                    }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showCustomItemDialog = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaleDetailSheet(
    ui: VendraUiState,
    sale: SaleEntity,
    onDismiss: () -> Unit,
    onAddPayment: (String, Long, String, String, String) -> Unit,
    onRefund: (String, String) -> Unit,
) {
    val ws = ui.activeWorkspace ?: return
    val context = LocalContext.current
    val balanceDue = (sale.totalMinor - sale.paidMinor).coerceAtLeast(0L)
    var showAddPayment by remember { mutableStateOf(false) }
    var showRefundConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(sale.receiptNumber, style = MonoCodeStyle.copy(color = MaterialTheme.colorScheme.primary))
                    Text(sale.customerNameSnapshot, style = MaterialTheme.typography.headlineSmall)
                    Text(DateFormatter.formatDateTime(sale.createdAtUtc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusPill(sale.status)
            }

            // Items
            VendraCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ITEMS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    ui.selectedSaleLines.forEach { li ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(li.nameSnapshot, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                                Text("${li.quantity} × ${MoneyFormatter.format(li.unitPriceMinor, sale.currency)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(MoneyFormatter.format(li.lineTotalMinor, sale.currency), style = TabularAmountStyle)
                        }
                    }
                    HorizontalDivider()
                    SummaryRow("Subtotal", MoneyFormatter.format(sale.subtotalMinor, sale.currency))
                    if (sale.discountMinor > 0L) SummaryRow("Discount", "-${MoneyFormatter.format(sale.discountMinor, sale.currency)}")
                    if (sale.taxMinor > 0L) SummaryRow(ws.taxLabel, MoneyFormatter.format(sale.taxMinor, sale.currency))
                    SummaryRow("Total", MoneyFormatter.format(sale.totalMinor, sale.currency), bold = true)
                    SummaryRow("Paid", MoneyFormatter.format(sale.paidMinor, sale.currency))
                    if (balanceDue > 0L) SummaryRow("Balance Due", MoneyFormatter.format(balanceDue, sale.currency), bold = true, color = MaterialTheme.colorScheme.error)
                }
            }

            // Payment allocations
            if (ui.selectedSalePayments.isNotEmpty()) {
                VendraCard(contentPadding = PaddingValues(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("PAYMENT ALLOCATIONS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ui.selectedSalePayments.forEach { p ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${PaymentMethod.label(p.method)}${if (p.reference.isNotBlank()) " • ${p.reference}" else ""}", style = MaterialTheme.typography.bodyMedium)
                                Text(MoneyFormatter.format(p.amountMinor, p.currency), style = TabularAmountStyle)
                            }
                        }
                    }
                }
            }

            // Actions
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { DocumentExporter.shareSalePdf(context, ws, sale, ui.selectedSaleLines, ui.selectedSalePayments) },
                    modifier = Modifier.weight(1f).testTag("share_receipt_pdf"),
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share PDF")
                }
                OutlinedButton(
                    onClick = { DocumentExporter.shareSaleText(context, ws, sale, ui.selectedSaleLines, ui.selectedSalePayments) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("WhatsApp Text")
                }
            }

            if (balanceDue > 0L && sale.status != SaleStatus.REFUNDED) {
                FilledTonalButton(
                    onClick = { showAddPayment = true },
                    modifier = Modifier.fillMaxWidth().testTag("add_payment_button"),
                ) {
                    Icon(Icons.Rounded.AddCard, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Record Balance Payment (${MoneyFormatter.format(balanceDue, sale.currency)})")
                }
            }

            if (sale.status != SaleStatus.REFUNDED && sale.status != SaleStatus.CANCELLED) {
                TextButton(
                    onClick = { showRefundConfirm = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Refund Sale & Restore Stock")
                }
            }
        }
    }

    if (showAddPayment) {
        var amount by remember { mutableStateOf(MoneyFormatter.formatPlainDecimal(balanceDue)) }
        var method by remember { mutableStateOf(PaymentMethod.ECOCASH) }
        var reference by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddPayment = false },
            title = { Text("Record Payment") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount (${sale.currency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(PaymentMethod.CASH, PaymentMethod.ECOCASH, PaymentMethod.CARD).forEach { m ->
                            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(PaymentMethod.label(m)) })
                        }
                    }
                    OutlinedTextField(value = reference, onValueChange = { reference = it }, label = { Text("Reference (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val minor = MoneyFormatter.parseToMinorUnits(amount) ?: 0L
                    if (minor > 0L) {
                        onAddPayment(sale.id, minor, method, reference, "")
                        showAddPayment = false
                    }
                }) { Text("Save Payment") }
            },
            dismissButton = { TextButton(onClick = { showAddPayment = false }) { Text("Cancel") } }
        )
    }

    if (showRefundConfirm) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRefundConfirm = false },
            title = { Text("Refund ${sale.receiptNumber}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This marks the receipt as Refunded and restores sold stock quantities atomically in your local ledger.")
                    OutlinedTextField(value = reason, onValueChange = { reason = it }, label = { Text("Reason (optional)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        onRefund(sale.id, reason)
                        showRefundConfirm = false
                    }
                ) { Text("Confirm Refund") }
            },
            dismissButton = { TextButton(onClick = { showRefundConfirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    bold: Boolean = false,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            label,
            style = if (bold) MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.bodySmall,
            color = if (bold) color else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = if (bold) TabularAmountStyle.copy(color = color) else MaterialTheme.typography.bodySmall.copy(color = color),
        )
    }
}
