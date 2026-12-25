package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.camera.ImageTools
import com.example.core.MoneyFormatter
import com.example.core.newId
import com.example.data.local.ProductEntity
import com.example.ui.VendraUiState
import com.example.ui.components.VendraCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class BatchProductDraft(
    val id: String = newId(),
    val imagePath: String = "",
    val barcode: String = "",
    val name: String = "",
    val qty: String = "1",
    val cost: String = "",
    val price: String = "",
    val category: String = "General",
    val sku: String = "",
    val serialNumber: String = "",
    val supplierName: String = "",
    val description: String = "",
)

/**
 * Multi-product Inventory Camera batch entry screen.
 * Allows photographing/selecting multiple items, attaching detected barcodes, and entering details manually.
 */
@Composable
fun InventoryCameraBatchScreen(
    ui: VendraUiState,
    initialDrafts: List<BatchProductDraft>,
    onBack: () -> Unit,
    onCaptureAnother: () -> Unit,
    onSaveBatch: (List<ProductEntity>) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ws = ui.activeWorkspace ?: return
    val drafts = remember { mutableStateListOf<BatchProductDraft>().apply { addAll(initialDrafts) } }

    // Keep newly captured items arriving from the camera screen synced
    LaunchedEffect(initialDrafts.size) {
        initialDrafts.forEach { incoming ->
            if (drafts.none { it.id == incoming.id }) drafts.add(incoming)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            uris.forEach { uri ->
                val saved = withContext(Dispatchers.IO) { ImageTools.copyUriToPrivateImages(context, uri, "prod") }
                saved.onSuccess { file ->
                    drafts.add(BatchProductDraft(imagePath = file.absolutePath))
                }
            }
        }
    }

    val validProducts = drafts.mapNotNull { d ->
        val priceMinor = MoneyFormatter.parseToMinorUnits(d.price) ?: 0L
        if (d.name.isBlank() || priceMinor <= 0L) null else {
            ProductEntity(
                id = newId(),
                workspaceId = ws.id,
                name = d.name.trim(),
                description = d.description.trim(),
                category = d.category.trim().ifBlank { "General" },
                sku = d.sku.trim(),
                barcode = d.barcode.trim(),
                serialNumber = d.serialNumber.trim(),
                imagePath = d.imagePath,
                supplierName = d.supplierName.trim(),
                costMinor = MoneyFormatter.parseToMinorUnits(d.cost) ?: 0L,
                priceMinor = priceMinor,
                currency = ws.baseCurrency,
                stockQty = d.qty.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                createdAtUtc = System.currentTimeMillis(),
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Inventory Capture (${drafts.size})", onBack) {
            TextButton(onClick = onCaptureAnother, modifier = Modifier.testTag("batch_capture_more_button")) {
                Icon(Icons.Rounded.CameraAlt, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            "Enter or confirm each item's details manually before saving. Barcodes fill automatically when detected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onCaptureAnother, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.CameraAlt, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Take Photo")
                    }
                    OutlinedButton(
                        onClick = { galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Images")
                    }
                }
            }

            itemsIndexed(drafts, key = { _, item -> item.id }) { idx, d ->
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (d.imagePath.isNotBlank() && File(d.imagePath).exists()) {
                                AsyncImage(
                                    model = File(d.imagePath),
                                    contentDescription = "Captured product image",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Inventory2, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Product ${idx + 1}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                if (d.barcode.isNotBlank()) {
                                    Text("Barcode: ${d.barcode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            IconButton(onClick = { drafts.removeAt(idx) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove item", tint = MaterialTheme.colorScheme.error)
                            }
                        }

                        OutlinedTextField(
                            value = d.name,
                            onValueChange = { drafts[idx] = d.copy(name = it) },
                            label = { Text("Product name *") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = d.qty,
                                onValueChange = { drafts[idx] = d.copy(qty = it) },
                                label = { Text("Qty") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(0.7f),
                            )
                            OutlinedTextField(
                                value = d.cost,
                                onValueChange = { drafts[idx] = d.copy(cost = it) },
                                label = { Text("Cost (${ws.baseCurrency})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = d.price,
                                onValueChange = { drafts[idx] = d.copy(price = it) },
                                label = { Text("Price *") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = d.category,
                                onValueChange = { drafts[idx] = d.copy(category = it) },
                                label = { Text("Category") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = d.sku,
                                onValueChange = { drafts[idx] = d.copy(sku = it) },
                                label = { Text("SKU") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = d.barcode,
                                onValueChange = { drafts[idx] = d.copy(barcode = it) },
                                label = { Text("Barcode") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = d.serialNumber,
                                onValueChange = { drafts[idx] = d.copy(serialNumber = it) },
                                label = { Text("Serial #") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        OutlinedTextField(
                            value = d.supplierName,
                            onValueChange = { drafts[idx] = d.copy(supplierName = it) },
                            label = { Text("Supplier (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = d.description,
                            onValueChange = { drafts[idx] = d.copy(description = it) },
                            label = { Text("Description (optional)") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            Button(
                onClick = { onSaveBatch(validProducts) },
                enabled = validProducts.isNotEmpty() && !ui.isBusy,
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(50.dp).testTag("batch_save_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Save, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Save ${validProducts.size} Item${if (validProducts.size == 1) "" else "s"} to Inventory")
            }
        }
    }
}
