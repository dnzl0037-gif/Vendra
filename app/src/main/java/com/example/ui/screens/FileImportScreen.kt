package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.MoneyFormatter
import com.example.importer.FileImportEngine
import com.example.importer.ImportPreviewResult
import com.example.importer.ImportTargetType
import com.example.ui.VendraUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun FileImportScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
    onConfirmImport: (ImportPreviewResult, Boolean) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ws = ui.activeWorkspace ?: return

    var targetType by remember { mutableStateOf(ImportTargetType.PRODUCTS) }
    var preview by remember { mutableStateOf<ImportPreviewResult?>(null) }
    var parseError by remember { mutableStateOf<String?>(null) }
    var isParsing by remember { mutableStateOf(false) }
    var skipDuplicates by remember { mutableStateOf(true) }

    val existingProductKeys = remember(ui.products) {
        ui.products.flatMap { listOfNotNull(it.sku.takeIf { s -> s.isNotBlank() }, it.name) }
            .map { it.trim().lowercase() }.toSet()
    }
    val existingCustomerKeys = remember(ui.customers) {
        ui.customers.flatMap { listOfNotNull(it.name, it.phone.takeIf { p -> p.isNotBlank() }) }
            .map { it.trim().lowercase() }.toSet()
    }
    val existingSupplierKeys = remember(ui.suppliers) {
        ui.suppliers.map { it.name.trim().lowercase() }.toSet()
    }

    val openDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isParsing = true
            parseError = null
            preview = null
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes()
                    } ?: error("Could not read selected file.")
                    require(bytes.size <= FileImportEngine.MAX_FILE_BYTES) {
                        "File exceeds the 2 MB limit. Split it into smaller batches and try again."
                    }
                    FileImportEngine.parse(
                        rawContent = bytes.toString(Charsets.UTF_8),
                        targetType = targetType,
                        existingProductKeys = existingProductKeys,
                        existingCustomerKeys = existingCustomerKeys,
                        existingSupplierKeys = existingSupplierKeys,
                    ).getOrThrow()
                }
            }
            isParsing = false
            res.fold(
                onSuccess = { preview = it },
                onFailure = { parseError = it.message ?: "Could not parse the selected file." }
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("File Import Centre", onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Import destination", style = MaterialTheme.typography.titleMedium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ImportTargetType.entries.forEachIndexed { idx, type ->
                                SegmentedButton(
                                    selected = targetType == type,
                                    onClick = {
                                        targetType = type
                                        preview = null
                                        parseError = null
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(idx, ImportTargetType.entries.size),
                                    modifier = Modifier.testTag("import_target_${type.name.lowercase()}"),
                                ) {
                                    Text(
                                        when (type) {
                                            ImportTargetType.PRODUCTS -> "Inventory"
                                            ImportTargetType.CUSTOMERS -> "Customers"
                                            ImportTargetType.SUPPLIERS -> "Suppliers"
                                        },
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Text(
                            when (targetType) {
                                ImportTargetType.PRODUCTS -> "CSV / JSON columns: name, price, cost, sku, category, unit, stock, reorder, isService."
                                ImportTargetType.CUSTOMERS -> "CSV / JSON columns: name, phone, email, notes."
                                ImportTargetType.SUPPLIERS -> "CSV / JSON columns: name, phone, email, notes."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = {
                                openDocLauncher.launch(
                                    arrayOf("text/csv", "text/comma-separated-values", "application/json", "text/plain", "*/*")
                                )
                            },
                            enabled = !isParsing && !ui.isBusy,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("import_pick_file_button"),
                        ) {
                            if (isParsing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Choose CSV or JSON File")
                            }
                        }
                    }
                }
            }

            if (parseError != null) {
                item {
                    AuthBanner(parseError!!, isError = true)
                }
            }

            preview?.let { p ->
                item {
                    VendraCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Preview ready", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${p.validCount} valid • ${p.duplicateCount} duplicate${if (p.duplicateCount == 1) "" else "s"} • ${p.skippedInvalidRows} skipped",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            p.warnings.forEach { w ->
                                Text(w, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Skip duplicates", style = MaterialTheme.typography.titleSmall)
                                    Text("Existing records are never overwritten.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(checked = skipDuplicates, onCheckedChange = { skipDuplicates = it })
                            }
                            val countToImport = if (skipDuplicates) p.validCount - p.duplicateCount else p.validCount
                            Button(
                                onClick = {
                                    onConfirmImport(p, skipDuplicates)
                                    preview = null
                                },
                                enabled = countToImport > 0 && !ui.isBusy,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("import_confirm_button"),
                            ) {
                                Text("Import $countToImport Record${if (countToImport == 1) "" else "s"}")
                            }
                        }
                    }
                }

                when (p.targetType) {
                    ImportTargetType.PRODUCTS -> items(p.products.take(30)) { row ->
                        VendraCard(contentPadding = PaddingValues(12.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(row.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        if (row.isDuplicate) StatusPill("DUPLICATE")
                                    }
                                    Text("${row.category} • ${row.stockQty} ${row.unit}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(MoneyFormatter.format(row.priceMinor, ws.baseCurrency), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    ImportTargetType.CUSTOMERS -> items(p.customers.take(30)) { row ->
                        VendraCard(contentPadding = PaddingValues(12.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(row.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        if (row.isDuplicate) StatusPill("DUPLICATE")
                                    }
                                    Text(listOf(row.phone, row.email).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "No contact details" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    ImportTargetType.SUPPLIERS -> items(p.suppliers.take(30)) { row ->
                        VendraCard(contentPadding = PaddingValues(12.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(row.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        if (row.isDuplicate) StatusPill("DUPLICATE")
                                    }
                                    Text(listOf(row.phone, row.email).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "No contact details" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
