package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.camera.OcrReceiptParser
import com.example.camera.ParsedReceipt
import com.example.camera.ParsedReceiptLine
import com.example.core.MoneyFormatter
import com.example.data.local.PaymentMethod
import com.example.data.local.ReceiptClassification
import com.example.ui.components.VendraCard
import com.example.ui.theme.VendraThemeExtras
import java.io.File

@Composable
fun ReceiptReviewScreen(
    currency: String,
    parsed: ParsedReceipt,
    imagePath: String,
    isBusy: Boolean,
    onBack: () -> Unit,
    onRescan: () -> Unit,
    onSave: (
        classification: String,
        merchantName: String,
        receiptNumber: String,
        transactionDateUtc: Long,
        paymentMethod: String,
        items: List<ParsedReceiptLine>,
        subtotalMinor: Long,
        discountMinor: Long,
        taxMinor: Long,
        totalMinor: Long,
        imagePath: String,
        rawOcrText: String,
        addStockForPurchase: Boolean,
    ) -> Unit,
) {
    BackHandler(onBack = onBack)
    val ext = VendraThemeExtras.colors

    var classification by remember { mutableStateOf(ReceiptClassification.EXPENSE) }
    var merchant by remember(parsed) { mutableStateOf(parsed.merchantName) }
    var receiptNo by remember(parsed) { mutableStateOf(parsed.receiptNumber) }
    var dateText by remember(parsed) { mutableStateOf(parsed.transactionDateText) }
    var paymentMethod by remember(parsed) { mutableStateOf(parsed.paymentMethod) }
    var subtotalText by remember(parsed) { mutableStateOf(MoneyFormatter.formatPlainDecimal(parsed.subtotalMinor)) }
    var discountText by remember(parsed) { mutableStateOf(MoneyFormatter.formatPlainDecimal(parsed.discountMinor)) }
    var taxText by remember(parsed) { mutableStateOf(MoneyFormatter.formatPlainDecimal(parsed.taxMinor)) }
    var totalText by remember(parsed) { mutableStateOf(MoneyFormatter.formatPlainDecimal(parsed.totalMinor)) }
    var addStockForPurchase by remember { mutableStateOf(false) }
    var showRawText by remember { mutableStateOf(false) }

    val items = remember(parsed) { mutableStateListOf<ParsedReceiptLine>().apply { addAll(parsed.items) } }

    val subtotalMinor = MoneyFormatter.parseToMinorUnits(subtotalText) ?: 0L
    val discountMinor = MoneyFormatter.parseToMinorUnits(discountText) ?: 0L
    val taxMinor = MoneyFormatter.parseToMinorUnits(taxText) ?: 0L
    val totalMinor = MoneyFormatter.parseToMinorUnits(totalText) ?: 0L

    val liveValidationIssues = remember(items.toList(), subtotalMinor, discountMinor, taxMinor, totalMinor) {
        OcrReceiptParser.validateTotals(items.toList(), subtotalMinor, discountMinor, taxMinor, totalMinor)
    }

    val uncertainBorder = BorderStroke(1.5.dp, ext.warning)

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Review Scanned Receipt", onBack) {
            TextButton(onClick = onRescan, modifier = Modifier.testTag("receipt_rescan_button")) {
                Text("Rescan")
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Preview Thumbnail + Classification
            item {
                VendraCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (imagePath.isNotBlank() && File(imagePath).exists()) {
                            AsyncImage(
                                model = File(imagePath),
                                contentDescription = "Scanned receipt thumbnail",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Classify receipt", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                            Text(
                                "Review highlighted fields before saving. Nothing is saved automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ReceiptClassification.all.forEachIndexed { idx, code ->
                            val shortLabel = when (code) {
                                ReceiptClassification.SALE -> "Sale"
                                ReceiptClassification.PURCHASE -> "Purchase"
                                else -> "Expense"
                            }
                            SegmentedButton(
                                selected = classification == code,
                                onClick = { classification = code },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                                modifier = Modifier.testTag("receipt_class_${code.lowercase()}"),
                            ) { Text(shortLabel, maxLines = 1) }
                        }
                    }
                    if (classification == ReceiptClassification.PURCHASE) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = addStockForPurchase, onCheckedChange = { addStockForPurchase = it })
                            Text(
                                "Match line items by name/SKU to receive stock into inventory",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            // Validation Warnings Banner
            if (liveValidationIssues.isNotEmpty() || parsed.validationMessages.isNotEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = ext.warningContainer,
                        border = uncertainBorder,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.WarningAmber, null, tint = ext.onWarningContainer, modifier = Modifier.size(18.dp))
                                Text(
                                    "Please check these calculations",
                                    style = MaterialTheme.typography.labelLarge.copy(color = ext.onWarningContainer, fontWeight = FontWeight.SemiBold),
                                )
                            }
                            (liveValidationIssues + parsed.validationMessages).distinct().forEach { msg ->
                                Text("• $msg", style = MaterialTheme.typography.bodySmall.copy(color = ext.onWarningContainer))
                            }
                        }
                    }
                }
            }

            // Receipt Header Details
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Receipt Details", style = MaterialTheme.typography.titleMedium)
                        val merchUncertain = OcrReceiptParser.FIELD_MERCHANT in parsed.uncertainFields && merchant.isBlank()
                        OutlinedTextField(
                            value = merchant,
                            onValueChange = { merchant = it },
                            label = { Text(if (merchUncertain) "Merchant / Customer Name *" else "Merchant / Customer Name") },
                            isError = merchUncertain,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("receipt_merchant_input"),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = receiptNo,
                                onValueChange = { receiptNo = it },
                                label = { Text("Receipt #") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("receipt_number_input"),
                            )
                            OutlinedTextField(
                                value = dateText,
                                onValueChange = { dateText = it },
                                label = { Text("Date / Time") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text("Payment method", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(PaymentMethod.CASH, PaymentMethod.ECOCASH, PaymentMethod.CARD, PaymentMethod.BANK_TRANSFER).forEach { pm ->
                                FilterChip(
                                    selected = paymentMethod == pm,
                                    onClick = { paymentMethod = pm },
                                    label = { Text(PaymentMethod.label(pm), maxLines = 1) },
                                )
                            }
                        }
                    }
                }
            }

            // Extracted Line Items
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Line Items (${items.size})", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = {
                        items.add(ParsedReceiptLine(name = "", quantity = 1, unitPriceMinor = 0L, lineTotalMinor = 0L, uncertain = true))
                    }) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Line")
                    }
                }
            }

            itemsIndexed(items) { index, line ->
                VendraCard(contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = line.name,
                                onValueChange = { newName -> items[index] = line.copy(name = newName, uncertain = false) },
                                label = { Text("Item description") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { items.removeAt(index) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove line", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = line.quantity.toString(),
                                onValueChange = { qStr ->
                                    val q = qStr.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                    items[index] = line.copy(quantity = q, lineTotalMinor = line.unitPriceMinor * q, uncertain = false)
                                },
                                label = { Text("Qty") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(0.6f),
                            )
                            OutlinedTextField(
                                value = MoneyFormatter.formatPlainDecimal(line.unitPriceMinor),
                                onValueChange = { pStr ->
                                    val unit = MoneyFormatter.parseToMinorUnits(pStr) ?: 0L
                                    items[index] = line.copy(unitPriceMinor = unit, lineTotalMinor = unit * line.quantity, uncertain = false)
                                },
                                label = { Text("Unit ($currency)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                MoneyFormatter.format(line.lineTotalMinor, currency),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }
            }

            // Summary Totals
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Totals ($currency)", style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = {
                                val sum = items.sumOf { it.lineTotalMinor }
                                if (sum > 0L) subtotalText = MoneyFormatter.formatPlainDecimal(sum)
                                val sub = MoneyFormatter.parseToMinorUnits(subtotalText) ?: sum
                                val calcTotal = (sub - discountMinor + taxMinor).coerceAtLeast(0L)
                                totalText = MoneyFormatter.formatPlainDecimal(calcTotal)
                            }) {
                                Text("Recalculate")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = subtotalText,
                                onValueChange = { subtotalText = it },
                                label = { Text("Subtotal") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = discountText,
                                onValueChange = { discountText = it },
                                label = { Text("Discount") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = taxText,
                                onValueChange = { taxText = it },
                                label = { Text("Tax / VAT") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = totalText,
                                onValueChange = { totalText = it },
                                label = { Text("Total") },
                                isError = totalMinor <= 0L || OcrReceiptParser.FIELD_TOTAL in parsed.uncertainFields && liveValidationIssues.isNotEmpty(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("receipt_total_input"),
                            )
                        }
                    }
                }
            }

            // Expandable raw OCR text
            if (parsed.rawText.isNotBlank()) {
                item {
                    VendraCard(contentPadding = PaddingValues(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Raw OCR Text", style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = { showRawText = !showRawText }) {
                                Text(if (showRawText) "Hide" else "Show")
                            }
                        }
                        if (showRawText) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                parsed.rawText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            Button(
                onClick = {
                    onSave(
                        classification,
                        merchant.trim().ifBlank { "Scanned Receipt" },
                        receiptNo.trim(),
                        parsed.transactionDateUtc,
                        paymentMethod,
                        items.filter { it.name.isNotBlank() && it.lineTotalMinor >= 0L },
                        subtotalMinor,
                        discountMinor,
                        taxMinor,
                        totalMinor,
                        imagePath,
                        parsed.rawText,
                        addStockForPurchase,
                    )
                },
                enabled = !isBusy && totalMinor > 0L,
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(50.dp).testTag("receipt_save_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save as ${ReceiptClassification.label(classification)}")
                }
            }
        }
    }
}
