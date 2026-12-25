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
import com.example.core.CountryDialCodes
import com.example.core.MoneyFormatter
import com.example.core.PhoneFormatter
import com.example.data.local.WorkspaceEntity
import com.example.legal.LegalDocumentDialog
import com.example.legal.LegalDocumentType
import com.example.ui.VendraUiState
import com.example.ui.components.GlobalPhoneNumberField
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard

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
        var selectedPhoneCountry by remember { mutableStateOf(CountryDialCodes.defaultCountry()) }
        var phone by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Workspace") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Business Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = type, onValueChange = { type = it }, label = { Text("Business Type") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = base, onValueChange = { base = it.uppercase() }, label = { Text("Base Currency") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = sec, onValueChange = { sec = it }, label = { Text("Secondary") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = rate, onValueChange = { rate = it }, label = { Text("Rate (1 $base = ? $sec)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth())
                    GlobalPhoneNumberField(
                        selectedCountry = selectedPhoneCountry,
                        onCountryChange = { selectedPhoneCountry = it },
                        nationalNumber = phone,
                        onNationalNumberChange = { phone = it },
                        label = "Business Phone",
                        placeholder = "Local number",
                        selectorTestTag = "workspace_phone_country_picker",
                        inputTestTag = "workspace_phone_input",
                    )
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    val rateMicros = MoneyFormatter.parseRateToMicros(rate) ?: 26_500_000L
                    if (name.isNotBlank()) {
                        onCreate(name, type, base, sec, rateMicros, PhoneFormatter.normalizeGlobalPhone(phone, selectedPhoneCountry), address)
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
    val parsedPhone = remember(ws.id) { CountryDialCodes.parseE164(ws.phone) }
    var selectedPhoneCountry by remember(ws.id) { mutableStateOf(parsedPhone.first) }
    var phone by remember(ws.id) { mutableStateOf(parsedPhone.second) }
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
                        GlobalPhoneNumberField(
                            selectedCountry = selectedPhoneCountry,
                            onCountryChange = { selectedPhoneCountry = it },
                            nationalNumber = phone,
                            onNationalNumberChange = { phone = it },
                            label = "Phone on Receipts",
                            placeholder = "Local or international",
                            selectorTestTag = "settings_phone_country_picker",
                            inputTestTag = "settings_phone_input",
                        )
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
                                        phone = PhoneFormatter.normalizeGlobalPhone(phone, selectedPhoneCountry),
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
    accountEmail: String = "",
    workspaceCount: Int = 0,
    isBusy: Boolean = false,
    onBack: () -> Unit,
    onOpenBackup: () -> Unit,
    onDeleteAccount: () -> Unit = {},
) {
    BackHandler(onBack = onBack)
    var openLegalDoc by remember { mutableStateOf<LegalDocumentType?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        SubScreenHeader("Privacy & Security", onBack)
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                VendraCard {
                    Text("Account & Session Status", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(authSessionLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Your sign-in session is encrypted on this device. Signing out clears your active session without deleting your business records.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onOpenBackup, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.EnhancedEncryption, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export Encrypted Backup")
                    }
                }
            }
            item {
                VendraCard {
                    Text("Your Data Stays on This Device", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("Sales, payments, customers, products, stock movements, expenses, and invoices are stored privately on your phone. VENDRA does not upload your business records to cloud databases, advertisers, or external AI services.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                VendraCard {
                    Text("Backups & Switching Phones", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("Because business records stay on this device, signing in on a new phone does not transfer your history automatically. Export an encrypted backup regularly from More → Encrypted Backup.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Legal Documents", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(
                            onClick = { openLegalDoc = LegalDocumentType.TERMS },
                            modifier = Modifier.fillMaxWidth().testTag("privacy_open_terms_button"),
                        ) {
                            Icon(Icons.Rounded.Description, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("View Terms and Conditions")
                        }
                        OutlinedButton(
                            onClick = { openLegalDoc = LegalDocumentType.PRIVACY },
                            modifier = Modifier.fillMaxWidth().testTag("privacy_open_policy_button"),
                        ) {
                            Icon(Icons.Rounded.PrivacyTip, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("View Privacy Policy")
                        }
                    }
                }
            }
            item {
                VendraCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Delete Cloud Account",
                            style = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.error),
                        )
                        Text(
                            "Permanently delete your Supabase cloud sign-in. Your local businesses, sales, inventory, imported documents, images and backups will remain on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { showDeleteConfirm = true },
                            enabled = !isBusy && accountEmail.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("privacy_delete_account_button"),
                        ) {
                            Icon(Icons.Rounded.DeleteForever, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Delete Cloud Account")
                        }
                    }
                }
            }
            item {
                VendraCard {
                    Text("Important Notice", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("VENDRA is a free business record-keeping tool. It is not a substitute for audited accounts or certified tax/fiscalisation systems.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    openLegalDoc?.let { docType ->
        LegalDocumentDialog(
            type = docType,
            onDismiss = { openLegalDoc = null },
        )
    }

    if (showDeleteConfirm) {
        DeleteAccountConfirmationDialog(
            accountEmail = accountEmail,
            workspaceCount = workspaceCount,
            onConfirmDelete = {
                showDeleteConfirm = false
                onDeleteAccount()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

@Composable
fun DeleteAccountConfirmationDialog(
    accountEmail: String,
    workspaceCount: Int,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var acknowledged by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.DeleteForever,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text("Delete Cloud Account?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "You are about to permanently delete the Supabase cloud login for $accountEmail.",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Text(
                    text = "Only the cloud authentication account will be deleted. All $workspaceCount local workspace${if (workspaceCount == 1) "" else "s"}, business records, imported files, photos, receipts and encrypted backups on this device will be preserved. This action cannot be undone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = acknowledged,
                            onCheckedChange = { acknowledged = it },
                            modifier = Modifier.testTag("delete_account_confirm_checkbox"),
                        )
                        Text(
                            text = "I understand the cloud login will be permanently deleted.",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                enabled = acknowledged,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("delete_account_confirm_button"),
            ) {
                Text("Delete Cloud Account")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag("delete_account_cancel_button"),
            ) {
                Text("Cancel")
            }
        },
    )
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
                    Text("Email: dnzl0037@gmail.com\nPhone / WhatsApp: 0718645719", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = {
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:dnzl0037@gmail.com")).apply {
                            putExtra(Intent.EXTRA_SUBJECT, "VENDRA Support Request")
                        }
                        runCatching { context.startActivity(intent) }
                    }, modifier = Modifier.fillMaxWidth().testTag("support_email_button")) {
                        Icon(Icons.Rounded.Email, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Email Support")
                    }
                }
            }
        }
    }
}
