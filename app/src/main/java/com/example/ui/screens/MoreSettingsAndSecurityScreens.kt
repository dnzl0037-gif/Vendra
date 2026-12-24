package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.MoneyFormatter
import com.example.data.local.WorkspaceEntity
import com.example.ui.VendraUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import com.example.ui.theme.VendraThemeExtras

@Composable
fun WorkspacesScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
    onSwitch: (WorkspaceEntity) -> Unit,
    onCreate: (String, String, String, String, Long, String, String) -> Unit,
) {
    BackHandler(onBack = onBack)
    var showCreate by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Business Workspaces", onBack) {
            FilledTonalButton(onClick = { showCreate = true }, modifier = Modifier.padding(end = 8.dp)) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("New")
            }
        }
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(
                    "Each workspace keeps strictly isolated local records, currency, tax settings, staff, and reports.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(ui.workspaces, key = { it.id }) { ws ->
                val active = ws.id == ui.activeWorkspace?.id
                VendraCard(onClick = { onSwitch(ws) }, contentPadding = PaddingValues(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ws.name, style = MaterialTheme.typography.titleMedium)
                            Text("${ws.businessType} • ${ws.baseCurrency}/${ws.secondaryCurrency}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (active) StatusPill("Active") else TextButton(onClick = { onSwitch(ws) }) { Text("Switch") }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("Retail Shop") }
        var base by remember { mutableStateOf("USD") }
        var sec by remember { mutableStateOf("ZiG") }
        var rate by remember { mutableStateOf("26.5") }
        var phone by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Workspace") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Business Name") }, singleLine = true)
                    OutlinedTextField(value = type, onValueChange = { type = it }, label = { Text("Business Type") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = base, onValueChange = { base = it.uppercase() }, label = { Text("Base Currency") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = sec, onValueChange = { sec = it }, label = { Text("Secondary") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = rate, onValueChange = { rate = it }, label = { Text("Rate (1 $base = ? $sec)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Business Phone") }, singleLine = true)
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val rateMicros = MoneyFormatter.parseRateToMicros(rate) ?: 26_500_000L
                    if (name.isNotBlank()) {
                        onCreate(name, type, base, sec, rateMicros, phone, address)
                        showCreate = false
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun SettingsScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
    onThemeChange: (String) -> Unit,
    onSaveWorkspace: (WorkspaceEntity) -> Unit,
) {
    BackHandler(onBack = onBack)
    val ws = ui.activeWorkspace ?: return
    var name by remember(ws.id) { mutableStateOf(ws.name) }
    var phone by remember(ws.id) { mutableStateOf(ws.phone) }
    var address by remember(ws.id) { mutableStateOf(ws.address) }
    var rateText by remember(ws.id) { mutableStateOf(MoneyFormatter.formatExchangeRate(ws.exchangeRateMicros)) }
    var taxEnabled by remember(ws.id) { mutableStateOf(ws.taxEnabled) }
    var taxLabel by remember(ws.id) { mutableStateOf(ws.taxLabel) }
    var taxPct by remember(ws.id) { mutableStateOf((ws.taxRateBasisPoints / 100.0).toString()) }
    var footer by remember(ws.id) { mutableStateOf(ws.receiptFooter) }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Settings & Appearance", onBack)
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                VendraCard {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("LIGHT" to "Arctic Light", "DARK" to "Dark", "SYSTEM" to "System").forEachIndexed { idx, (code, label) ->
                            SegmentedButton(
                                selected = ui.themeMode == code,
                                onClick = { onThemeChange(code) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                                modifier = Modifier.testTag("theme_${code.lowercase()}"),
                            ) { Text(label) }
                        }
                    }
                }
            }
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Business Identity & Currency", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Business Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone on Receipts") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(
                            value = rateText,
                            onValueChange = { rateText = it },
                            label = { Text("Exchange Rate (1 ${ws.baseCurrency} → ${ws.secondaryCurrency})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Text("Exchange rates are strictly user-configured — never hardcoded or fetched silently.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        HorizontalDivider()
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Apply Tax on New Sales", style = MaterialTheme.typography.titleSmall)
                                Text("Does not claim ZIMRA fiscalisation.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = taxEnabled, onCheckedChange = { taxEnabled = it })
                        }
                        if (taxEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = taxLabel, onValueChange = { taxLabel = it }, label = { Text("Tax Label") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = taxPct, onValueChange = { taxPct = it }, label = { Text("Rate %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }
                        OutlinedTextField(value = footer, onValueChange = { footer = it }, label = { Text("Receipt Footer") }, modifier = Modifier.fillMaxWidth())
                        Button(
                            onClick = {
                                val parsedRate = MoneyFormatter.parseRateToMicros(rateText) ?: ws.exchangeRateMicros
                                val parsedBps = ((taxPct.toDoubleOrNull() ?: 0.0) * 100).toInt().coerceIn(0, 10_000)
                                onSaveWorkspace(
                                    ws.copy(
                                        name = name.trim().ifBlank { ws.name },
                                        phone = phone.trim(),
                                        address = address.trim(),
                                        exchangeRateMicros = parsedRate,
                                        taxEnabled = taxEnabled,
                                        taxLabel = taxLabel.trim().ifBlank { "Tax" },
                                        taxRateBasisPoints = parsedBps,
                                        receiptFooter = footer.trim(),
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) { Text("Save Settings") }
                    }
                }
            }
        }
    }
}

@Composable
fun BackupScreen(
    ui: VendraUiState,
    onBack: () -> Unit,
    onExportBackup: (Uri, String) -> Unit,
    onRestoreBackup: (Uri, String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val ws = ui.activeWorkspace ?: return
    var exportPassphrase by remember { mutableStateOf("") }
    var restorePassphrase by remember { mutableStateOf("") }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null && exportPassphrase.length >= 6) onExportBackup(uri, exportPassphrase) }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) pendingRestoreUri = uri }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Encrypted Backup & Restore", onBack)
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)) {
                    Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.EnhancedEncryption, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(
                            "Backups are encrypted with AES-256-GCM + PBKDF2-SHA256 (100,000 iterations) using your chosen passphrase. Losing your passphrase makes a backup unrecoverable. Files are saved via Android's document picker — choose a trusted destination.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Export Encrypted Backup", style = MaterialTheme.typography.titleMedium)
                        Text("Workspace: ${ws.name} (${ui.sales.size} sales, ${ui.products.size} items)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = exportPassphrase,
                            onValueChange = { exportPassphrase = it },
                            label = { Text("Backup passphrase (min 6 chars)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("backup_export_passphrase"),
                        )
                        Button(
                            onClick = { exportLauncher.launch("vendra_${ws.name.lowercase().replace(" ", "_")}.vendra") },
                            enabled = exportPassphrase.length >= 6 && !ui.isBusy,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("backup_export_button"),
                        ) {
                            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Choose Location & Export")
                        }
                    }
                }
            }
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Restore From Backup", style = MaterialTheme.typography.titleMedium)
                        Text("Restores into a brand-new workspace by default so existing records are never overwritten.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = restorePassphrase,
                            onValueChange = { restorePassphrase = it },
                            label = { Text("Backup passphrase") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(
                            onClick = { restoreLauncher.launch(arrayOf("application/json", "*/*")) },
                            enabled = !ui.isBusy,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Icon(Icons.Rounded.Restore, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Select Backup File to Restore")
                        }
                    }
                }
            }
        }
    }

    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            title = { Text("Confirm Restore") },
            text = { Text("VENDRA will validate integrity and decrypt this file, then create a new restored workspace under your account without modifying existing data.") },
            confirmButton = {
                Button(onClick = {
                    if (restorePassphrase.isNotEmpty()) {
                        onRestoreBackup(uri, restorePassphrase)
                        pendingRestoreUri = null
                    }
                }) { Text("Decrypt & Restore") }
            },
            dismissButton = { TextButton(onClick = { pendingRestoreUri = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun PrivacyScreen(
    authSessionLabel: String,
    onBack: () -> Unit,
    onOpenBackup: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Privacy & Security", onBack)
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                VendraCard {
                    Text("Authentication & Session Status", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(authSessionLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Supabase handles Google OAuth tokens encrypted via Android Keystore. Offline sessions remain truthful and never claim online re-verification. Signing out never deletes local business records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onOpenBackup, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.EnhancedEncryption, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export Encrypted Backup (.vendra)")
                    }
                }
            }
            item {
                VendraCard {
                    Text("Local-First Storage Promise", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("All sales, payments, customers, products, inventory movements, expenses, and invoices are stored solely inside VENDRA's private on-device SQLite database. Business data is not uploaded to any cloud database, analytics provider, or AI service.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                VendraCard {
                    Text("Important Data-Loss Notice", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("Because data stays strictly on this device, signing in on a different phone does not transfer your business records. Android cloud auto-backup is intentionally disabled (`allowBackup=false`). Export encrypted backups regularly using More → Encrypted Backup & Restore.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                VendraCard {
                    Text("Compliance & Legal Readiness", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("This build does not claim ZIMRA fiscalisation, tax filing approval, or legal certification. Before commercial release in Zimbabwe, review privacy notices and terms against the Cyber and Data Protection Act, POTRAZ requirements, Consumer Protection Act, and record-retention laws with qualified legal counsel.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun SupportScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Help & Support", onBack)
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                VendraCard {
                    Text("VENDRA Support", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("Email: dnzl0037@gmail.com\nWhatsApp (supplied): 0718645719", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:dnzl0037@gmail.com")).apply {
                            putExtra(Intent.EXTRA_SUBJECT, "VENDRA Support Request")
                        }
                        runCatching { context.startActivity(intent) }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Email, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Email Support")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Confirm international phone format (+263...) with the owner before publishing direct wa.me links.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
fun PlansScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ext = VendraThemeExtras.colors
    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Plans & Pricing", onBack)
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Surface(shape = MaterialTheme.shapes.medium, color = ext.warningContainer) {
                    Text(
                        "Planning assumptions only — live billing is not enabled in this release. Local historical records are never locked behind a subscription.",
                        style = MaterialTheme.typography.bodySmall.copy(color = ext.onWarningContainer),
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            item {
                PlanCard("Starter", "Free", "Core sales, expenses, customers, catalogue, receipts, and basic reports.", true)
            }
            item {
                PlanCard("Business Pro", "USD 7.99 / mo (planned)", "Advanced inventory, invoices, quotations, detailed reports, and supplier management.", false)
            }
            item {
                PlanCard("Business Premium", "USD 19.99 / mo (planned)", "Multi-branch capabilities, advanced staff permissions, and deeper analytics.", false)
            }
        }
    }
}

@Composable
private fun PlanCard(name: String, price: String, desc: String, current: Boolean) {
    VendraCard {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            if (current) StatusPill("Current")
        }
        Spacer(Modifier.height(4.dp))
        Text(price, style = MaterialTheme.typography.titleSmall.copy(color = MaterialTheme.colorScheme.primary))
        Spacer(Modifier.height(6.dp))
        Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
