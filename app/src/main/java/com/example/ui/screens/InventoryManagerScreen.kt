package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.DateFormatter
import com.example.core.MoneyFormatter
import com.example.data.local.ProductEntity
import com.example.export.InventoryPdfExporter
import com.example.inventory.InventoryTemplateSchema
import com.example.inventory.InventoryTemplates
import com.example.ui.VendraUiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import com.example.ui.theme.TabularAmountStyle
import com.example.ui.theme.VendraThemeExtras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class InventoryFilter(val label: String) {
    ALL("All"),
    LOW("Low Stock"),
    OUT("Out of Stock"),
    SERVICES("Services"),
    ARCHIVED("Archived"),
}

private enum class InventorySort(val label: String) {
    NAME("Name"),
    STOCK_LOW("Stock (Low-High)"),
    PRICE_HIGH("Price (High-Low)"),
    VALUE_HIGH("Valuation"),
}

@Composable
fun InventoryManagerScreen(
    ui: VendraUiState,
    activeTemplate: InventoryTemplateSchema,
    showBackButton: Boolean = true,
    pendingScannedBarcode: String? = null,
    onConsumeScannedBarcode: () -> Unit = {},
    onBack: () -> Unit,
    onOpenCameraBatch: () -> Unit,
    onOpenBarcodeScan: () -> Unit,
    onOpenDesigner: () -> Unit,
    onOpenImport: () -> Unit,
    onSaveProduct: (ProductEntity) -> Unit,
    onToggleArchive: (String, Boolean) -> Unit,
    onDeleteProduct: (String) -> Unit,
    onCheckProductHistory: suspend (String) -> ProductHistoryInfo,
    onAdjustStock: (productId: String, deltaQty: Int, reason: String, note: String) -> Unit,
    onStatus: (String) -> Unit,
) {
    if (showBackButton) {
        BackHandler(onBack = onBack)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ws = ui.activeWorkspace ?: return
    val ext = VendraThemeExtras.colors

    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(InventoryFilter.ALL) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var sortBy by remember { mutableStateOf(InventorySort.NAME) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var tableView by remember { mutableStateOf(false) }
    var showMovements by remember { mutableStateOf(false) }

    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var stockTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var previewPdfFile by remember { mutableStateOf<File?>(null) }

    val categories = remember(ui.products) {
        ui.products.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filteredProducts = remember(ui.products, searchQuery, filter, selectedCategory, sortBy) {
        val q = searchQuery.trim().lowercase()
        val base = ui.products.filter { p ->
            val matchesFilter = when (filter) {
                InventoryFilter.ALL -> !p.isArchived
                InventoryFilter.LOW -> !p.isArchived && !p.isService && p.stockQty <= p.lowStockThreshold && p.stockQty > 0
                InventoryFilter.OUT -> !p.isArchived && !p.isService && p.stockQty <= 0
                InventoryFilter.SERVICES -> !p.isArchived && p.isService
                InventoryFilter.ARCHIVED -> p.isArchived
            }
            val matchesCat = selectedCategory == null || p.category.equals(selectedCategory, ignoreCase = true)
            val matchesQuery = q.isEmpty() ||
                p.name.lowercase().contains(q) ||
                p.sku.lowercase().contains(q) ||
                p.barcode.lowercase().contains(q) ||
                p.serialNumber.lowercase().contains(q) ||
                p.supplierName.lowercase().contains(q) ||
                p.category.lowercase().contains(q)
            matchesFilter && matchesCat && matchesQuery
        }
        when (sortBy) {
            InventorySort.NAME -> base.sortedBy { it.name.lowercase() }
            InventorySort.STOCK_LOW -> base.sortedBy { if (it.isService) Int.MAX_VALUE else it.stockQty }
            InventorySort.PRICE_HIGH -> base.sortedByDescending { it.priceMinor }
            InventorySort.VALUE_HIGH -> base.sortedByDescending { it.stockQty.coerceAtLeast(0).toLong() * it.costMinor }
        }
    }

    val activeStocked = remember(ui.products) { ui.products.filter { !it.isArchived && !it.isService } }
    val costValuation = remember(activeStocked) { activeStocked.sumOf { it.stockQty.coerceAtLeast(0).toLong() * it.costMinor } }
    val retailValue = remember(activeStocked) { activeStocked.sumOf { it.stockQty.coerceAtLeast(0).toLong() * it.priceMinor } }
    val lowCount = remember(activeStocked) { activeStocked.count { it.stockQty <= it.lowStockThreshold } }

    Column(modifier = Modifier.fillMaxSize()) {
        if (showBackButton) {
            SubScreenHeader("Inventory", onBack) {
                IconButton(onClick = { tableView = !tableView }, modifier = Modifier.testTag("inventory_toggle_view")) {
                    Icon(
                        if (tableView) Icons.Rounded.ViewAgenda else Icons.Rounded.TableChart,
                        contentDescription = if (tableView) "Switch to card view" else "Switch to table view",
                    )
                }
                IconButton(
                    onClick = {
                        editingProduct = null
                        showEditor = true
                    },
                    modifier = Modifier.testTag("inventory_add_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add product")
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("Inventory", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Template: ${activeTemplate.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    IconButton(onClick = { tableView = !tableView }, modifier = Modifier.testTag("inventory_toggle_view")) {
                        Icon(
                            if (tableView) Icons.Rounded.ViewAgenda else Icons.Rounded.TableChart,
                            contentDescription = if (tableView) "Switch to card view" else "Switch to table view",
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            editingProduct = null
                            showEditor = true
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("inventory_add_button"),
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // KPI Summary Pair
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VendraCard(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                        Text("Cost Valuation", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(MoneyFormatter.format(costValuation, ws.baseCurrency), style = TabularAmountStyle)
                        Text(
                            "Retail: ${MoneyFormatter.format(retailValue, ws.baseCurrency)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    VendraCard(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                        Text("Active Stock Alerts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "$lowCount low / out",
                            style = TabularAmountStyle.copy(color = if (lowCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
                        )
                        Text(
                            "${ui.products.count { !it.isArchived }} total active",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Interactive Low-Stock Alert Banner
            if (lowCount > 0) {
                val outItems = activeStocked.filter { it.stockQty <= 0 }
                val lowOnlyItems = activeStocked.filter { it.stockQty in 1..it.lowStockThreshold }
                item {
                    Surface(
                        color = ext.warningContainer,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .clickable {
                                showMovements = false
                                filter = if (outItems.isNotEmpty() && lowOnlyItems.isEmpty()) InventoryFilter.OUT else InventoryFilter.LOW
                            }
                            .testTag("inventory_low_stock_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = "Low stock alert", tint = ext.onWarningContainer)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        if (outItems.isNotEmpty()) append("${outItems.size} out of stock")
                                        if (outItems.isNotEmpty() && lowOnlyItems.isNotEmpty()) append(" • ")
                                        if (lowOnlyItems.isNotEmpty()) append("${lowOnlyItems.size} running low")
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        color = ext.onWarningContainer,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                                Text(
                                    text = (outItems + lowOnlyItems).take(3).joinToString(" • ") { "${it.name} (${it.stockQty} left)" },
                                    style = MaterialTheme.typography.bodySmall.copy(color = ext.onWarningContainer.copy(alpha = 0.85f)),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "View low stock items", tint = ext.onWarningContainer)
                        }
                    }
                }
            }

            // Quick Actions Strip (Camera, Designer, PDF, Import)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(onClick = onOpenCameraBatch, modifier = Modifier.heightIn(min = 48.dp).testTag("inventory_camera_button")) {
                        Icon(Icons.Rounded.PhotoCamera, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Camera")
                    }
                    OutlinedButton(onClick = onOpenDesigner, modifier = Modifier.heightIn(min = 48.dp).testTag("inventory_designer_button")) {
                        Icon(Icons.Rounded.DashboardCustomize, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Designer")
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val file = withContext(Dispatchers.IO) {
                                    InventoryPdfExporter.generateInventoryPdf(context, ws, filteredProducts, activeTemplate)
                                }
                                previewPdfFile = file
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("inventory_pdf_button"),
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("PDF")
                    }
                    OutlinedButton(onClick = onOpenImport, modifier = Modifier.heightIn(min = 48.dp).testTag("inventory_import_button")) {
                        Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import")
                    }
                    OutlinedButton(
                        onClick = { showMovements = !showMovements },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("inventory_history_toggle"),
                    ) {
                        Icon(Icons.Rounded.History, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (showMovements) "Items" else "History")
                    }
                }
            }

            if (showMovements) {
                item {
                    Text("Stock Movement History (${ui.inventoryMovements.size})", style = MaterialTheme.typography.titleMedium)
                }
                if (ui.inventoryMovements.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            Icons.Rounded.History,
                            "No stock movements yet",
                            "Receive, adjust, mark damaged, or record a sale to populate the audit log.",
                        )
                    }
                } else {
                    items(ui.inventoryMovements.take(80), key = { it.id }) { mv ->
                        val prodName = ui.products.find { it.id == mv.productId }?.name ?: "Product"
                        VendraCard(contentPadding = PaddingValues(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(prodName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                    Text(
                                        "${mv.reason} • ${DateFormatter.formatRelativeDay(mv.createdAtUtc)}${if (mv.note.isNotBlank()) " • ${mv.note}" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    if (mv.deltaQty > 0) "+${mv.deltaQty}" else "${mv.deltaQty}",
                                    style = TabularAmountStyle.copy(
                                        color = if (mv.deltaQty >= 0) ext.success else MaterialTheme.colorScheme.error,
                                    ),
                                )
                            }
                        }
                    }
                }
            } else {
                // Search + Sort Row
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search name, SKU, barcode, serial…") },
                            leadingIcon = { Icon(Icons.Rounded.Search, null) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("inventory_search_input"),
                        )
                        Box {
                            FilledTonalIconButton(
                                onClick = { sortMenuExpanded = true },
                                modifier = Modifier.size(48.dp).testTag("inventory_sort_button"),
                            ) {
                                Icon(Icons.Rounded.Sort, contentDescription = "Sort inventory")
                            }
                            DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                                InventorySort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.label, fontWeight = if (sortBy == s) FontWeight.Bold else FontWeight.Normal) },
                                        onClick = {
                                            sortBy = s
                                            sortMenuExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                // Filter & Category Chips
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            InventoryFilter.entries.forEach { f ->
                                FilterChip(
                                    selected = filter == f,
                                    onClick = { filter = f },
                                    label = { Text(f.label) },
                                    modifier = Modifier.testTag("inventory_filter_${f.name.lowercase()}"),
                                )
                            }
                        }
                        if (categories.size > 1) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilterChip(
                                    selected = selectedCategory == null,
                                    onClick = { selectedCategory = null },
                                    label = { Text("All categories") },
                                )
                                categories.forEach { cat ->
                                    FilterChip(
                                        selected = selectedCategory == cat,
                                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                        label = { Text(cat) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (filteredProducts.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Rounded.Inventory2,
                            title = if (ui.products.isEmpty()) "No inventory items yet" else "No matching items",
                            subtitle = if (ui.products.isEmpty()) {
                                "Add products manually, capture with the Inventory Camera, or import from CSV/XLSX/JSON."
                            } else {
                                "Try clearing your search or changing the active filter."
                            },
                            actionLabel = "Add Product",
                            onAction = {
                                editingProduct = null
                                showEditor = true
                            },
                        )
                    }
                } else if (tableView) {
                    item {
                        InventoryTemplateTable(
                            products = filteredProducts,
                            template = activeTemplate,
                            onRowClick = { p ->
                                editingProduct = p
                                showEditor = true
                            },
                        )
                    }
                } else {
                    items(filteredProducts, key = { it.id }) { p ->
                        InventoryProductCard(
                            product = p,
                            onEdit = {
                                editingProduct = p
                                showEditor = true
                            },
                            onAdjust = { stockTarget = p },
                        )
                    }
                }
            }
        }
    }

    if (showEditor) {
        ProductEditorSheet(
            workspaceId = ws.id,
            currency = ws.baseCurrency,
            existing = editingProduct,
            suppliers = ui.suppliers,
            activeTemplate = activeTemplate,
            pendingScannedBarcode = pendingScannedBarcode,
            onConsumeScannedBarcode = onConsumeScannedBarcode,
            onRequestBarcodeScan = onOpenBarcodeScan,
            onCheckHistory = onCheckProductHistory,
            onDismiss = { showEditor = false },
            onSave = { entity ->
                onSaveProduct(entity)
                showEditor = false
            },
            onToggleArchive = { id, archived ->
                onToggleArchive(id, archived)
                showEditor = false
            },
            onDelete = { id ->
                onDeleteProduct(id)
                showEditor = false
            },
        )
    }

    stockTarget?.let { target ->
        StockActionDialog(
            product = target,
            onDismiss = { stockTarget = null },
            onApply = { delta, reason, note ->
                onAdjustStock(target.id, delta, reason, note)
                stockTarget = null
            },
        )
    }

    previewPdfFile?.let { file ->
        InventoryPdfPreviewDialog(
            pdfFile = file,
            onDismiss = { previewPdfFile = null },
            onStatus = onStatus,
        )
    }
}

@Composable
private fun InventoryProductCard(
    product: ProductEntity,
    onEdit: () -> Unit,
    onAdjust: () -> Unit,
) {
    val isLow = !product.isService && !product.isArchived && product.stockQty <= product.lowStockThreshold
    val isOut = !product.isService && !product.isArchived && product.stockQty <= 0
    val margin = product.priceMinor - product.costMinor

    VendraCard(onClick = onEdit, contentPadding = PaddingValues(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (product.imagePath.isNotBlank() && File(product.imagePath).exists()) {
                    AsyncImage(
                        model = File(product.imagePath),
                        contentDescription = product.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        if (product.isService) Icons.Rounded.MiscellaneousServices else Icons.Rounded.Inventory2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        product.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    when {
                        product.isArchived -> StatusPill("ARCHIVED")
                        product.isService -> StatusPill("Service")
                        isOut -> StatusPill("OUT OF STOCK")
                        isLow -> StatusPill("LOW STOCK")
                    }
                }
                Text(
                    buildString {
                        append(product.category)
                        if (product.sku.isNotBlank()) append(" • ${product.sku}")
                        if (product.barcode.isNotBlank()) append(" • BC:${product.barcode}")
                        if (product.serialNumber.isNotBlank()) append(" • SN:${product.serialNumber}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        MoneyFormatter.format(product.priceMinor, product.currency),
                        style = TabularAmountStyle,
                    )
                    if (!product.isService) {
                        Text(
                            "Stock: ${product.stockQty} ${product.unit}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (product.costMinor > 0L) {
                        Text(
                            "Margin ${MoneyFormatter.format(margin, product.currency)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (!product.isService && !product.isArchived) {
                FilledTonalIconButton(
                    onClick = onAdjust,
                    modifier = Modifier.size(48.dp).testTag("inventory_adjust_${product.id}"),
                ) {
                    Icon(Icons.Rounded.Exposure, contentDescription = "Adjust stock for ${product.name}")
                }
            }
        }
    }
}

@Composable
private fun InventoryTemplateTable(
    products: List<ProductEntity>,
    template: InventoryTemplateSchema,
    onRowClick: (ProductEntity) -> Unit,
) {
    val ext = VendraThemeExtras.colors
    val visibleCols = template.fields.filter { it.visible }.ifEmpty { InventoryTemplates.protectedCoreFieldDefs }
    val rowHeight = template.rowHeightDp.coerceIn(40, 96).dp

    VendraCard(contentPadding = PaddingValues(0.dp)) {
        Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Row(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 8.dp, vertical = 10.dp),
            ) {
                visibleCols.forEach { col ->
                    Text(
                        col.label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(col.columnWidthDp.dp).padding(horizontal = 6.dp),
                    )
                }
            }
            HorizontalDivider()
            products.forEach { p ->
                val isLow = !p.isService && !p.isArchived && p.stockQty <= p.lowStockThreshold
                val customValues = remember(p.customFieldsJson) { InventoryTemplates.decodeCustomValues(p.customFieldsJson) }
                Row(
                    modifier = Modifier
                        .height(rowHeight)
                        .background(if (isLow) ext.warningContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerLowest)
                        .clickable { onRowClick(p) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    visibleCols.forEach { col ->
                        Text(
                            InventoryPdfExporter.readCellValue(p, col, customValues),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(col.columnWidthDp.dp).padding(horizontal = 6.dp),
                        )
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
