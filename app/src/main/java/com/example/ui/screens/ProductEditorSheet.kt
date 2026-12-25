package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.camera.ImageTools
import com.example.core.MoneyFormatter
import com.example.core.newId
import com.example.data.local.MovementReason
import com.example.data.local.ProductEntity
import com.example.data.local.SupplierEntity
import com.example.inventory.InventoryFieldType
import com.example.inventory.InventoryTemplateSchema
import com.example.inventory.InventoryTemplates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ProductHistoryInfo(
    val saleLineCount: Int,
    val movementCount: Int,
) {
    val hasHistory: Boolean get() = saleLineCount > 0 || movementCount > 0
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductEditorSheet(
    workspaceId: String,
    currency: String,
    existing: ProductEntity?,
    suppliers: List<SupplierEntity>,
    activeTemplate: InventoryTemplateSchema,
    pendingScannedBarcode: String?,
    onConsumeScannedBarcode: () -> Unit,
    onRequestBarcodeScan: () -> Unit,
    onCheckHistory: suspend (String) -> ProductHistoryInfo,
    onDismiss: () -> Unit,
    onSave: (ProductEntity) -> Unit,
    onToggleArchive: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var description by remember(existing) { mutableStateOf(existing?.description.orEmpty()) }
    var category by remember(existing) { mutableStateOf(existing?.category ?: "General") }
    var sku by remember(existing) { mutableStateOf(existing?.sku.orEmpty()) }
    var barcode by remember(existing) { mutableStateOf(existing?.barcode.orEmpty()) }
    var serialNumber by remember(existing) { mutableStateOf(existing?.serialNumber.orEmpty()) }
    var supplierName by remember(existing) { mutableStateOf(existing?.supplierName.orEmpty()) }
    var unit by remember(existing) { mutableStateOf(existing?.unit ?: activeTemplate.defaultUnit) }
    var isService by remember(existing) { mutableStateOf(existing?.isService ?: false) }
    var costText by remember(existing) {
        mutableStateOf(if (existing != null && existing.costMinor > 0L) MoneyFormatter.formatPlainDecimal(existing.costMinor) else "")
    }
    var priceText by remember(existing) {
        mutableStateOf(if (existing != null && existing.priceMinor > 0L) MoneyFormatter.formatPlainDecimal(existing.priceMinor) else "")
    }
    var stockText by remember(existing) { mutableStateOf(existing?.stockQty?.toString() ?: "0") }
    var lowThresholdText by remember(existing) { mutableStateOf(existing?.lowStockThreshold?.toString() ?: "5") }
    var imagePath by remember(existing) { mutableStateOf(existing?.imagePath.orEmpty()) }

    val customValues = remember(existing) {
        mutableStateMapOf<String, String>().apply {
            putAll(InventoryTemplates.decodeCustomValues(existing?.customFieldsJson))
        }
    }
    val customFields = remember(activeTemplate) {
        activeTemplate.fields.filter { !it.isCore }
    }

    var supplierMenuExpanded by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var deleteDialogHistory by remember { mutableStateOf<ProductHistoryInfo?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(pendingScannedBarcode) {
        if (!pendingScannedBarcode.isNullOrBlank()) {
            barcode = pendingScannedBarcode
            onConsumeScannedBarcode()
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                ImageTools.copyUriToPrivateImages(context, uri, "product").getOrNull()?.absolutePath
            }
            if (saved != null) imagePath = saved
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (existing == null) "Add Product / Service" else "Edit Item",
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close editor")
                }
            }

            if (formError != null) {
                AuthBanner(formError!!, isError = true)
            }

            // Product Image Picker Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    if (imagePath.isNotBlank() && File(imagePath).exists()) {
                        AsyncImage(
                            model = File(imagePath),
                            contentDescription = "Product photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Inventory2,
                            contentDescription = "No product photo",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("product_pick_photo_button"),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (imagePath.isBlank()) "Add Photo" else "Change Photo")
                    }
                    if (imagePath.isNotBlank()) {
                        TextButton(
                            onClick = { imagePath = "" },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Remove photo")
                        }
                    }
                }
            }

            // Service vs Stocked Product toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Service item (no stock count)", style = MaterialTheme.typography.titleSmall)
                    Text("Turn on for labour, delivery, or consultations.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = isService, onCheckedChange = { isService = it })
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it; formError = null },
                label = { Text("Product or service name *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("product_name_input"),
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = costText,
                    onValueChange = { costText = it },
                    label = { Text("Cost ($currency)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("product_cost_input"),
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it; formError = null },
                    label = { Text("Selling price ($currency) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("product_price_input"),
                )
            }

            if (!isService) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = stockText,
                        onValueChange = { stockText = it.filter { c -> c.isDigit() || c == '-' } },
                        label = { Text(if (existing == null) "Opening stock" else "Stock qty") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        enabled = existing == null,
                        modifier = Modifier.weight(1f).testTag("product_stock_input"),
                    )
                    OutlinedTextField(
                        value = lowThresholdText,
                        onValueChange = { lowThresholdText = it.filter { c -> c.isDigit() } },
                        label = { Text("Min stock alert") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("product_min_stock_input"),
                    )
                }
                if (existing != null) {
                    Text(
                        "Use Receive / Adjust / Damaged on the product card to change stock with an audit trail.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("product_category_input"),
                )
                OutlinedTextField(
                    value = unit,
                    onValueChange = { unit = it },
                    label = { Text("Unit") },
                    singleLine = true,
                    modifier = Modifier.weight(0.75f).testTag("product_unit_input"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                InventoryTemplates.commonUnits.take(8).forEach { u ->
                    FilterChip(
                        selected = unit.equals(u, ignoreCase = true),
                        onClick = { unit = u },
                        label = { Text(u) },
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = barcode,
                    onValueChange = { barcode = it },
                    label = { Text("Barcode") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("product_barcode_input"),
                )
                FilledTonalIconButton(
                    onClick = onRequestBarcodeScan,
                    modifier = Modifier.size(48.dp).testTag("product_scan_barcode_button"),
                ) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Scan barcode")
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = sku,
                    onValueChange = { sku = it },
                    label = { Text("SKU") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("product_sku_input"),
                )
                OutlinedTextField(
                    value = serialNumber,
                    onValueChange = { serialNumber = it },
                    label = { Text("Serial #") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("product_serial_input"),
                )
            }

            // Supplier selector with free-text entry
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = supplierName,
                    onValueChange = { supplierName = it },
                    label = { Text("Supplier") },
                    singleLine = true,
                    trailingIcon = {
                        if (suppliers.isNotEmpty()) {
                            IconButton(onClick = { supplierMenuExpanded = true }) {
                                Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Choose supplier")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("product_supplier_input"),
                )
                DropdownMenu(
                    expanded = supplierMenuExpanded,
                    onDismissRequest = { supplierMenuExpanded = false },
                ) {
                    suppliers.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.name) },
                            onClick = {
                                supplierName = s.name
                                supplierMenuExpanded = false
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Description / notes") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            // Dynamic custom fields from active inventory template
            if (customFields.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    "${activeTemplate.name} Fields",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                )
                customFields.forEach { field ->
                    val currentVal = customValues[field.key].orEmpty()
                    when (field.type) {
                        InventoryFieldType.DROPDOWN -> {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(field.label, style = MaterialTheme.typography.labelMedium)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    field.options.forEach { opt ->
                                        FilterChip(
                                            selected = currentVal == opt,
                                            onClick = { customValues[field.key] = if (currentVal == opt) "" else opt },
                                            label = { Text(opt) },
                                        )
                                    }
                                }
                            }
                        }
                        InventoryFieldType.NUMBER -> {
                            OutlinedTextField(
                                value = currentVal,
                                onValueChange = { customValues[field.key] = it.filter { c -> c.isDigit() || c == '-' } },
                                label = { Text(field.label) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        InventoryFieldType.DECIMAL -> {
                            OutlinedTextField(
                                value = currentVal,
                                onValueChange = { customValues[field.key] = it },
                                label = { Text(field.label) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        InventoryFieldType.TEXT -> {
                            OutlinedTextField(
                                value = currentVal,
                                onValueChange = { customValues[field.key] = it },
                                label = { Text(field.label) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    val cleanName = name.trim()
                    if (cleanName.isEmpty()) {
                        formError = "Product name is required."
                        return@Button
                    }
                    val priceMinor = MoneyFormatter.parseToMinorUnits(priceText)
                    if (priceMinor == null || priceMinor < 0L) {
                        formError = "Enter a valid selling price (e.g. 12.50)."
                        return@Button
                    }
                    val costMinor = if (costText.isBlank()) 0L else {
                        MoneyFormatter.parseToMinorUnits(costText)?.coerceAtLeast(0L)
                            ?: run {
                                formError = "Enter a valid cost price."
                                return@Button
                            }
                    }
                    val entity = ProductEntity(
                        id = existing?.id ?: newId(),
                        workspaceId = workspaceId,
                        name = cleanName,
                        description = description.trim(),
                        category = category.trim().ifBlank { "General" },
                        sku = sku.trim(),
                        isService = isService,
                        costMinor = costMinor,
                        priceMinor = priceMinor,
                        currency = existing?.currency ?: currency,
                        unit = unit.trim().ifBlank { activeTemplate.defaultUnit },
                        stockQty = if (isService) 0 else (existing?.stockQty ?: stockText.toIntOrNull()?.coerceAtLeast(0) ?: 0),
                        lowStockThreshold = lowThresholdText.toIntOrNull()?.coerceAtLeast(0) ?: 5,
                        durationMinutes = existing?.durationMinutes ?: 0,
                        supplierName = supplierName.trim(),
                        barcode = barcode.trim(),
                        serialNumber = serialNumber.trim(),
                        imagePath = imagePath,
                        customFieldsJson = InventoryTemplates.encodeCustomValues(customValues.toMap()),
                        isArchived = existing?.isArchived ?: false,
                        createdAtUtc = existing?.createdAtUtc ?: System.currentTimeMillis(),
                    )
                    onSave(entity)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("product_save_button"),
            ) {
                Icon(Icons.Rounded.Save, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (existing == null) "Save Item" else "Save Changes")
            }

            if (existing != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onToggleArchive(existing.id, !existing.isArchived) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("product_archive_button"),
                    ) {
                        Icon(if (existing.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (existing.isArchived) "Restore" else "Archive")
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                deleteDialogHistory = onCheckHistory(existing.id)
                                showDeleteConfirm = true
                            }
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("product_delete_button"),
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete")
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && existing != null) {
        val hist = deleteDialogHistory ?: ProductHistoryInfo(0, 0)
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(if (hist.hasHistory) "Item Has History" else "Delete \"${existing.name}\"?") },
            text = {
                Text(
                    if (hist.hasHistory) {
                        "This item is linked to ${hist.saleLineCount} sale line(s) and ${hist.movementCount} stock movement(s). " +
                            "Deleting it will remove its stock movement history (sales receipt snapshots stay preserved). " +
                            "Archiving is safer so your audit trail stays complete."
                    } else {
                        "This will permanently remove \"${existing.name}\" from this device."
                    }
                )
            },
            confirmButton = {
                if (hist.hasHistory) {
                    Button(
                        onClick = {
                            showDeleteConfirm = false
                            onToggleArchive(existing.id, true)
                        },
                        modifier = Modifier.testTag("product_confirm_archive_instead"),
                    ) { Text("Archive Instead") }
                } else {
                    Button(
                        onClick = {
                            showDeleteConfirm = false
                            onDelete(existing.id)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("product_confirm_delete"),
                    ) { Text("Delete") }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hist.hasHistory) {
                        TextButton(
                            onClick = {
                                showDeleteConfirm = false
                                onDelete(existing.id)
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("Delete Anyway") }
                    }
                    TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
fun StockActionDialog(
    product: ProductEntity,
    onDismiss: () -> Unit,
    onApply: (deltaQty: Int, reason: String, note: String) -> Unit,
) {
    var mode by remember { mutableStateOf(MovementReason.RECEIVE) }
    var qtyText by remember { mutableStateOf("1") }
    var note by remember { mutableStateOf("") }
    var directionAdd by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Update Stock — ${product.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Current stock: ${product.stockQty} ${product.unit}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        MovementReason.RECEIVE to "Receive",
                        MovementReason.ADJUSTMENT to "Adjust",
                        MovementReason.DAMAGED to "Damaged",
                    ).forEach { (code, label) ->
                        FilterChip(
                            selected = mode == code,
                            onClick = {
                                mode = code
                                directionAdd = code == MovementReason.RECEIVE
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag("stock_mode_${code.lowercase()}"),
                        )
                    }
                }
                if (mode == MovementReason.ADJUSTMENT) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = directionAdd, onClick = { directionAdd = true }, label = { Text("+ Increase") })
                        FilterChip(selected = !directionAdd, onClick = { directionAdd = false }, label = { Text("- Decrease") })
                    }
                }
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it.filter { c -> c.isDigit() } },
                    label = { Text("Quantity (${product.unit})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("stock_qty_input"),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Reason / supplier ref") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("stock_note_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = qtyText.toIntOrNull() ?: 0
                    if (qty > 0) {
                        val delta = when (mode) {
                            MovementReason.RECEIVE -> qty
                            MovementReason.DAMAGED -> -qty
                            else -> if (directionAdd) qty else -qty
                        }
                        onApply(delta, mode, note.trim())
                    }
                },
                enabled = (qtyText.toIntOrNull() ?: 0) > 0,
                modifier = Modifier.testTag("stock_confirm_button"),
            ) { Text("Update") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
