package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.inventory.InventoryFieldDef
import com.example.inventory.InventoryFieldType
import com.example.inventory.InventoryTemplateSchema
import com.example.inventory.InventoryTemplates
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import kotlin.math.roundToInt

@Composable
fun CustomInventoryDesignerScreen(
    activeSchema: InventoryTemplateSchema,
    savedTemplateNames: List<String>,
    onBack: () -> Unit,
    onSaveTemplate: (InventoryTemplateSchema) -> Unit,
) {
    BackHandler(onBack = onBack)

    var templateName by remember(activeSchema) { mutableStateOf(activeSchema.name) }
    var industryKey by remember(activeSchema) { mutableStateOf(activeSchema.industryKey) }
    var defaultUnit by remember(activeSchema) { mutableStateOf(activeSchema.defaultUnit) }
    var rowHeightDp by remember(activeSchema) { mutableIntStateOf(activeSchema.rowHeightDp) }
    val fields = remember(activeSchema) {
        mutableStateListOf<InventoryFieldDef>().apply { addAll(activeSchema.fields) }
    }
    var showAddField by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Inventory Designer", onBack) {
            FilledTonalButton(
                onClick = {
                    val schema = InventoryTemplateSchema(
                        industryKey = industryKey,
                        name = templateName.trim().ifBlank { "Custom Inventory" },
                        defaultUnit = defaultUnit,
                        rowHeightDp = rowHeightDp,
                        fields = fields.toList(),
                    )
                    onSaveTemplate(schema)
                },
                modifier = Modifier.padding(end = 8.dp).testTag("designer_save_template_button"),
            ) {
                Icon(Icons.Rounded.Save, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save")
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Industry Presets Strip
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("INDUSTRY TEMPLATES", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        InventoryTemplates.presets.forEach { preset ->
                            FilterChip(
                                selected = industryKey == preset.industryKey,
                                onClick = {
                                    industryKey = preset.industryKey
                                    templateName = preset.name
                                    defaultUnit = preset.defaultUnit
                                    rowHeightDp = preset.rowHeightDp
                                    fields.clear()
                                    fields.addAll(preset.fields)
                                },
                                label = { Text(preset.name) },
                                modifier = Modifier.testTag("template_preset_${preset.industryKey}"),
                            )
                        }
                    }
                    if (savedTemplateNames.isNotEmpty()) {
                        Text(
                            "Saved templates: ${savedTemplateNames.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Template Metadata & Table Density
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = templateName,
                            onValueChange = { templateName = it },
                            label = { Text("Template name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("designer_template_name"),
                        )
                        Text("Default measurement unit", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            InventoryTemplates.commonUnits.forEach { u ->
                                FilterChip(
                                    selected = defaultUnit == u,
                                    onClick = { defaultUnit = u },
                                    label = { Text(u) },
                                )
                            }
                        }
                        Text("Table row height: ${rowHeightDp}dp", style = MaterialTheme.typography.labelMedium)
                        Slider(
                            value = rowHeightDp.toFloat(),
                            onValueChange = { rowHeightDp = it.roundToInt().coerceIn(40, 96) },
                            valueRange = 40f..96f,
                        )
                    }
                }
            }

            // Field / Column Header List
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Columns & Fields (${fields.size})", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Protected core fields cannot be removed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = { showAddField = true }, modifier = Modifier.testTag("designer_add_field_button")) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Field")
                    }
                }
            }

            itemsIndexed(fields, key = { _, f -> f.key }) { idx, field ->
                VendraCard(contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedTextField(
                                value = field.label,
                                onValueChange = { newLabel -> fields[idx] = field.copy(label = newLabel) },
                                label = { Text("Header (${field.type.label})") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Column {
                                IconButton(
                                    onClick = {
                                        if (idx > 0) {
                                            val item = fields.removeAt(idx)
                                            fields.add(idx - 1, item)
                                        }
                                    },
                                    enabled = idx > 0,
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move field up")
                                }
                                IconButton(
                                    onClick = {
                                        if (idx < fields.lastIndex) {
                                            val item = fields.removeAt(idx)
                                            fields.add(idx + 1, item)
                                        }
                                    },
                                    enabled = idx < fields.lastIndex,
                                ) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move field down")
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (field.isProtected) {
                                    StatusPill("Protected")
                                } else {
                                    FilterChip(
                                        selected = field.visible,
                                        onClick = { fields[idx] = field.copy(visible = !field.visible) },
                                        label = { Text(if (field.visible) "Visible" else "Hidden") },
                                    )
                                }
                                if (field.type == InventoryFieldType.DROPDOWN && field.options.isNotEmpty()) {
                                    Text(
                                        field.options.take(3).joinToString("/"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (!field.isProtected) {
                                IconButton(onClick = { fields.removeAt(idx) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove optional field", tint = MaterialTheme.colorScheme.error)
                                }
                            } else {
                                Icon(Icons.Rounded.Lock, contentDescription = "Protected field", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp).size(18.dp))
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Width ${field.columnWidthDp}dp", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = field.columnWidthDp.toFloat(),
                                onValueChange = { fields[idx] = field.copy(columnWidthDp = it.roundToInt().coerceIn(72, 240)) },
                                valueRange = 72f..240f,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddField) {
        var newLabel by remember { mutableStateOf("") }
        var newType by remember { mutableStateOf(InventoryFieldType.TEXT) }
        var newOptions by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddField = false },
            title = { Text("Add Custom Field") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        label = { Text("Field / column name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("designer_new_field_name"),
                    )
                    Text("Field type", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        InventoryFieldType.entries.forEach { t ->
                            FilterChip(
                                selected = newType == t,
                                onClick = { newType = t },
                                label = { Text(t.label) },
                            )
                        }
                    }
                    if (newType == InventoryFieldType.DROPDOWN) {
                        OutlinedTextField(
                            value = newOptions,
                            onValueChange = { newOptions = it },
                            label = { Text("Options (comma separated)") },
                            placeholder = { Text("e.g. Small, Medium, Large") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newLabel.trim()
                        if (clean.isNotEmpty()) {
                            val key = InventoryTemplates.sanitizeFieldKey(clean)
                            val uniqueKey = if (fields.any { it.key == key }) "${key}_${fields.size}" else key
                            val opts = if (newType == InventoryFieldType.DROPDOWN) {
                                newOptions.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                            } else emptyList()
                            fields.add(
                                InventoryFieldDef(
                                    key = uniqueKey,
                                    label = clean,
                                    type = newType,
                                    options = opts,
                                    isProtected = false,
                                    isCore = false,
                                    visible = true,
                                    columnWidthDp = 120,
                                )
                            )
                            showAddField = false
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("designer_confirm_add_field"),
                ) { Text("Add Field") }
            },
            dismissButton = {
                TextButton(onClick = { showAddField = false }) { Text("Cancel") }
            },
        )
    }
}
