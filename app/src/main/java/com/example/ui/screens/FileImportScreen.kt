package com.example.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.camera.ImageTools
import com.example.camera.MlKitScannerService
import com.example.camera.OcrReceiptParser
import com.example.camera.ParsedReceipt
import com.example.camera.PdfOcrHelper
import com.example.importer.*
import com.example.ui.VendraUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import com.example.ui.theme.VendraThemeExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FileImportScreen(
    ui: VendraUiState,
    progress: ImportProgressState = ImportProgressState(),
    onBack: () -> Unit,
    onSendImageToReceiptScanner: (ParsedReceipt, String) -> Unit = { _, _ -> },
    onSendImageToInventoryCamera: (String, String) -> Unit = { _, _ -> },
    onConfirmMappedImport: (ImportDestination, List<MappedImportRow>, Boolean, String) -> Unit,
    onCancelImport: () -> Unit = {},
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = VendraThemeExtras.colors

    var parsedFile by remember { mutableStateOf<ParsedImportFile?>(null) }
    var destination by remember { mutableStateOf(ImportDestination.PRODUCTS) }
    var columnMapping by remember { mutableStateOf<Map<String, Int?>>(emptyMap()) }
    var mappedRows by remember { mutableStateOf<List<MappedImportRow>>(emptyList()) }
    var skipDuplicates by remember { mutableStateOf(true) }
    var isParsing by remember { mutableStateOf(false) }
    var parseError by remember { mutableStateOf<String?>(null) }
    var editingRow by remember { mutableStateOf<MappedImportRow?>(null) }

    val existingProductKeys = remember(ui.products) {
        ui.products.flatMap { listOfNotNull(it.sku.takeIf { s -> s.isNotBlank() }, it.barcode.takeIf { b -> b.isNotBlank() }, it.name) }
            .map { it.trim().lowercase() }.toSet()
    }
    val existingCustomerKeys = remember(ui.customers) {
        ui.customers.flatMap { listOfNotNull(it.name, it.phone.takeIf { p -> p.isNotBlank() }) }
            .map { it.trim().lowercase() }.toSet()
    }
    val existingSupplierKeys = remember(ui.suppliers) {
        ui.suppliers.map { it.name.trim().lowercase() }.toSet()
    }

    fun applyParsedFile(file: ParsedImportFile) {
        parsedFile = file
        parseError = null
        val chosen = file.suggestedDestinations.firstOrNull()
            ?: if (file.headers.isNotEmpty()) ImportDestination.PRODUCTS else ImportDestination.PREVIEW_ONLY
        destination = chosen
        if (file.headers.isNotEmpty() && chosen != ImportDestination.PREVIEW_ONLY) {
            val map = ImportSchemaMapper.autoMapColumns(file.headers, chosen)
            columnMapping = map
            mappedRows = ImportSchemaMapper.buildMappedRows(
                file.rows, map, chosen, existingProductKeys, existingCustomerKeys, existingSupplierKeys,
            )
        } else {
            columnMapping = emptyMap()
            mappedRows = emptyList()
        }
    }

    fun parseBytes(name: String, mime: String?, bytes: ByteArray) {
        scope.launch {
            isParsing = true
            parseError = null
            val res = withContext(Dispatchers.IO) {
                MultiFormatFileParser.parse(
                    fileName = name,
                    mimeType = mime,
                    bytes = bytes,
                    pdfOcrFallback = { PdfOcrHelper.extractScannedPdfText(context, it) },
                )
            }
            isParsing = false
            res.fold(
                onSuccess = ::applyParsedFile,
                onFailure = { parseError = it.message ?: "Could not read selected file." }
            )
        }
    }

    val openDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isParsing = true
            parseError = null
            parsedFile = null
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri)
                    var displayName = "imported_file"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) displayName = c.getString(0) ?: displayName
                    }
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not open selected file.")
                    Triple(displayName, mime, bytes)
                }
            }
            loaded.fold(
                onSuccess = { (name, mime, bytes) -> parseBytes(name, mime, bytes) },
                onFailure = {
                    isParsing = false
                    parseError = it.message ?: "Could not read file."
                }
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("File Import Centre", onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Step 1: Select File
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Select a file (local-only)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Supported: CSV, JSON, XML, TXT, RTF, DOCX, XLSX, PDF (digital + scanned OCR), Images (JPG/PNG/WEBP/HEIC), and ZIP archives. " +
                                "Legacy binary .doc / .xls files must be converted to .docx / .xlsx / .csv first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = {
                                openDocLauncher.launch(arrayOf("*/*"))
                            },
                            enabled = !isParsing && !progress.isRunning,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("import_pick_file_button"),
                        ) {
                            if (isParsing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                                Text("Reading & validating…")
                            } else {
                                Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (parsedFile == null) "Choose File" else "Choose Different File")
                            }
                        }
                    }
                }
            }

            if (parseError != null) {
                item { AuthBanner(parseError!!, isError = true) }
            }

            if (progress.isRunning) {
                item {
                    VendraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Saving records safely… (${progress.processed} / ${progress.total})",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            val frac = if (progress.total > 0) progress.processed.toFloat() / progress.total else 0f
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = onCancelImport, modifier = Modifier.testTag("import_cancel_button")) {
                                Text("Cancel (rolls back partial batch)")
                            }
                        }
                    }
                }
            }

            parsedFile?.let { file ->
                // Step 2: File Identification Banner
                item {
                    VendraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(file.fileName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                StatusPill(file.format.label)
                            }
                            Text(
                                "${formatBytes(file.fileSizeBytes)}${if (file.rows.isNotEmpty()) " • ${file.rows.size} row(s) • ${file.headers.size} col(s)" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            file.warnings.forEach { w ->
                                Text(w, style = MaterialTheme.typography.bodySmall, color = if (file.isUnsupportedLegacy) MaterialTheme.colorScheme.error else ext.onWarningContainer)
                            }
                        }
                    }
                }

                // Image Handoff
                if (file.format == DetectedFileFormat.IMAGE && file.imageBytes != null) {
                    item {
                        VendraCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Choose what to do with this image", style = MaterialTheme.typography.titleMedium)
                                Button(
                                    onClick = {
                                        scope.launch {
                                            isParsing = true
                                            val result = withContext(Dispatchers.IO) {
                                                val bmp = ImageTools.decodeBytesToBitmap(file.imageBytes).getOrNull() ?: return@withContext null
                                                val path = ImageTools.saveToPrivateImages(context, bmp, "receipt").absolutePath
                                                val text = MlKitScannerService.recognizeText(bmp).getOrDefault("")
                                                OcrReceiptParser.parse(text) to path
                                            }
                                            isParsing = false
                                            if (result != null) onSendImageToReceiptScanner(result.first, result.second)
                                            else parseError = "Could not decode selected image."
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("import_image_to_receipt"),
                                ) {
                                    Icon(Icons.Rounded.DocumentScanner, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Scan as Receipt / Expense (OCR)")
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            isParsing = true
                                            val result = withContext(Dispatchers.IO) {
                                                val bmp = ImageTools.decodeBytesToBitmap(file.imageBytes).getOrNull() ?: return@withContext null
                                                val path = ImageTools.saveToPrivateImages(context, bmp, "product").absolutePath
                                                val bc = MlKitScannerService.scanBarcodes(bmp).getOrDefault(emptyList()).firstOrNull().orEmpty()
                                                path to bc
                                            }
                                            isParsing = false
                                            if (result != null) onSendImageToInventoryCamera(result.first, result.second)
                                            else parseError = "Could not decode selected image."
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("import_image_to_inventory"),
                                ) {
                                    Icon(Icons.Rounded.Inventory2, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Add to Inventory Camera Batch")
                                }
                            }
                        }
                    }
                }

                // ZIP Contents Selector
                if (file.format == DetectedFileFormat.ZIP && file.zipEntries.isNotEmpty()) {
                    item {
                        Text("ZIP Contents (${file.zipEntries.size} safe files) — tap one to import", style = MaterialTheme.typography.titleMedium)
                    }
                    items(file.zipEntries) { entry ->
                        VendraCard(
                            onClick = { parseBytes(entry.name.substringAfterLast('/'), null, entry.contentBytes) },
                            contentPadding = PaddingValues(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${entry.format.label} • ${formatBytes(entry.uncompressedSize.toInt())}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = "Open archive entry")
                            }
                        }
                    }
                }

                // Destination Selector for Tabular Files
                if (file.headers.isNotEmpty() && !file.isUnsupportedLegacy) {
                    item {
                        VendraCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("2. Choose destination", style = MaterialTheme.typography.titleMedium)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ImportDestination.entries.filter { it != ImportDestination.PREVIEW_ONLY }.forEach { dest ->
                                        FilterChip(
                                            selected = destination == dest,
                                            onClick = {
                                                destination = dest
                                                val map = ImportSchemaMapper.autoMapColumns(file.headers, dest)
                                                columnMapping = map
                                                mappedRows = ImportSchemaMapper.buildMappedRows(
                                                    file.rows, map, dest, existingProductKeys, existingCustomerKeys, existingSupplierKeys,
                                                )
                                            },
                                            label = { Text(dest.label) },
                                            modifier = Modifier.testTag("import_dest_${dest.name.lowercase()}"),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Step 5: Column Mapping
                    item {
                        VendraCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("3. Map columns to fields", style = MaterialTheme.typography.titleMedium)
                                ImportSchemaMapper.fieldsFor(destination).forEach { spec ->
                                    ColumnMappingRow(
                                        spec = spec,
                                        headers = file.headers,
                                        selectedIndex = columnMapping[spec.key],
                                        onSelect = { newIdx ->
                                            val updated = columnMapping.toMutableMap()
                                            updated[spec.key] = newIdx
                                            columnMapping = updated
                                            mappedRows = ImportSchemaMapper.buildMappedRows(
                                                file.rows, updated, destination, existingProductKeys, existingCustomerKeys, existingSupplierKeys,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Step 6-9: Summary, Duplicates, Confirm
                    val validRows = mappedRows.filter { !it.excluded && it.isValid }
                    val invalidRows = mappedRows.filter { !it.excluded && !it.isValid }
                    val dupRows = validRows.filter { it.isDuplicate }
                    val readyCount = if (skipDuplicates) validRows.count { !it.isDuplicate } else validRows.size

                    item {
                        VendraCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("4. Review & confirm", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${validRows.size} valid • ${dupRows.size} duplicate(s) • ${invalidRows.size} invalid (tap a row to fix)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Skip duplicates", style = MaterialTheme.typography.titleSmall)
                                        Text("Existing records are never overwritten.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Switch(checked = skipDuplicates, onCheckedChange = { skipDuplicates = it })
                                }
                                Button(
                                    onClick = {
                                        onConfirmMappedImport(destination, mappedRows, skipDuplicates, file.fileName)
                                    },
                                    enabled = readyCount > 0 && !progress.isRunning,
                                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("import_confirm_button"),
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Confirm Import ($readyCount row${if (readyCount == 1) "" else "s"})")
                                }
                            }
                        }
                    }

                    // Preview & inline-fixable rows
                    items(mappedRows.take(50), key = { it.rowIndex }) { row ->
                        val title = row.values["name"].orEmpty().ifBlank { "(Missing name)" }
                        val borderColor = when {
                            row.excluded -> MaterialTheme.colorScheme.outlineVariant
                            !row.isValid -> MaterialTheme.colorScheme.error
                            row.isDuplicate -> ext.warning
                            else -> ext.cardBorder
                        }
                        Surface(
                            onClick = { editingRow = row },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, borderColor),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "#${row.rowIndex + 1} $title",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    when {
                                        row.excluded -> StatusPill("SKIPPED")
                                        !row.isValid -> StatusPill("FIX")
                                        row.isDuplicate -> StatusPill("DUPLICATE")
                                    }
                                }
                                if (row.validationErrors.isNotEmpty()) {
                                    Text(row.validationErrors.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                } else {
                                    Text(
                                        row.values.entries.filter { it.key != "name" && it.value.isNotBlank() }
                                            .take(4).joinToString(" • ") { "${it.key}: ${it.value}" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Extracted Text Preview (for PDF / DOCX / RTF / TXT / XML)
                if (file.extractedText.isNotBlank()) {
                    item {
                        VendraCard {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Extracted Text Preview", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    file.extractedText.take(2500),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (file.format == DetectedFileFormat.PDF || file.format == DetectedFileFormat.TXT || file.format == DetectedFileFormat.DOCX || file.format == DetectedFileFormat.RTF) {
                                    OutlinedButton(
                                        onClick = {
                                            val parsedReceipt = OcrReceiptParser.parse(file.extractedText)
                                            onSendImageToReceiptScanner(parsedReceipt, "")
                                        },
                                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("import_text_to_receipt_review"),
                                    ) {
                                        Icon(Icons.Rounded.ReceiptLong, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Review as Receipt / Expense / Quote")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Inline Row Correction Dialog
    editingRow?.let { target ->
        val specs = ImportSchemaMapper.fieldsFor(destination)
        val edits = remember(target) { mutableStateMapOf<String, String>().apply { putAll(target.values) } }
        var excluded by remember(target) { mutableStateOf(target.excluded) }
        AlertDialog(
            onDismissRequest = { editingRow = null },
            title = { Text("Edit Row #${target.rowIndex + 1}") },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Exclude this row")
                            Switch(checked = excluded, onCheckedChange = { excluded = it })
                        }
                    }
                    items(specs) { spec ->
                        OutlinedTextField(
                            value = edits[spec.key].orEmpty(),
                            onValueChange = { edits[spec.key] = it },
                            label = { Text(if (spec.required) "${spec.label} *" else spec.label) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val replaced = mappedRows.map { r ->
                        if (r.rowIndex == target.rowIndex) r.copy(values = edits.toMap(), excluded = excluded) else r
                    }
                    mappedRows = ImportSchemaMapper.revalidateRows(
                        replaced, destination, existingProductKeys, existingCustomerKeys, existingSupplierKeys,
                    )
                    editingRow = null
                }) { Text("Save Row") }
            },
            dismissButton = {
                TextButton(onClick = { editingRow = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ColumnMappingRow(
    spec: TargetFieldSpec,
    headers: List<String>,
    selectedIndex: Int?,
    onSelect: (Int?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            if (spec.required) "${spec.label} *" else spec.label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(0.9f),
        )
        Box(modifier = Modifier.weight(1.1f)) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    selectedIndex?.let { headers.getOrNull(it) } ?: "Ignore",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Choose column")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(text = { Text("Ignore") }, onClick = { onSelect(null); expanded = false })
                headers.forEachIndexed { idx, h ->
                    DropdownMenuItem(
                        text = { Text(h) },
                        onClick = { onSelect(idx); expanded = false },
                    )
                }
            }
        }
    }
}

private fun formatBytes(bytes: Int): String = when {
    bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / (1024f * 1024f))
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
