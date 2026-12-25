package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.MoreSubScreen
import com.example.ui.VendraUiState
import com.example.ui.components.VendraCard

@Composable
fun MoreHubScreen(
    ui: VendraUiState,
    onNavigate: (MoreSubScreen) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit = {},
) {
    val ws = ui.activeWorkspace
    val acc = ui.activeAccount
    var showDeleteDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("More", style = MaterialTheme.typography.headlineMedium)
        }

        // Account & Workspace summary card
        item {
            VendraCard(contentPadding = PaddingValues(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(acc?.displayName ?: "Owner", style = MaterialTheme.typography.titleMedium)
                        Text(acc?.email ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (ws != null) {
                            Spacer(Modifier.height(4.dp))
                            Text("Active: ${ws.name} (${ws.baseCurrency})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        item {
            Text("OPERATIONS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(6.dp))
            VendraCard(contentPadding = PaddingValues(0.dp)) {
                MoreRow("Scan Receipt (OCR)", "Capture or import receipt photos", Icons.Rounded.DocumentScanner, "more_scan_receipt") { onNavigate(MoreSubScreen.CameraScanner) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Inventory Camera", "Batch capture products & barcodes", Icons.Rounded.PhotoCamera, "more_inventory_camera") { onNavigate(MoreSubScreen.InventoryCameraBatch) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Inventory Designer", "9 industry templates & custom fields", Icons.Rounded.DashboardCustomize, "more_inventory_designer") { onNavigate(MoreSubScreen.InventoryDesigner) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Sales Dashboard", "Interactive daily, weekly & monthly charts", Icons.AutoMirrored.Rounded.ShowChart, "more_dashboard") { onNavigate(MoreSubScreen.Dashboard) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Reports & Analytics", "Revenue, expenses, profit & CSV", Icons.Rounded.BarChart, "more_reports") { onNavigate(MoreSubScreen.Reports) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("VENDRA Insights", "On-device business Q&A", Icons.Rounded.Insights, "more_insights") { onNavigate(MoreSubScreen.Insights) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Products & Services", "${ui.products.count { !it.isArchived }} active items", Icons.Rounded.Category, "more_products") { onNavigate(MoreSubScreen.Products) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Invoices & Quotations", "${ui.invoices.size} documents", Icons.Rounded.Description, "more_invoices") { onNavigate(MoreSubScreen.Invoices) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Expenses", "${ui.expenses.size} entries", Icons.Rounded.Receipt, "more_expenses") { onNavigate(MoreSubScreen.Expenses) }
            }
        }

        item {
            Text("DATA & SETTINGS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(6.dp))
            VendraCard(contentPadding = PaddingValues(0.dp)) {
                MoreRow("File Import Centre", "CSV, XLSX, DOCX, PDF, JSON, XML, TXT, RTF, ZIP", Icons.Rounded.UploadFile, "more_import") { onNavigate(MoreSubScreen.FileImport) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Business Workspaces", "${ui.workspaces.size} workspace${if (ui.workspaces.size == 1) "" else "s"}", Icons.Rounded.AddBusiness, "more_workspaces") { onNavigate(MoreSubScreen.Workspaces) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Encrypted Backup", "Export or restore backups", Icons.Rounded.EnhancedEncryption, "more_backup") { onNavigate(MoreSubScreen.Backup) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Settings", "Currency, tax & theme", Icons.Rounded.Settings, "more_settings") { onNavigate(MoreSubScreen.Settings) }
            }
        }

        item {
            Text("TRUST & SUPPORT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(6.dp))
            VendraCard(contentPadding = PaddingValues(0.dp)) {
                MoreRow("Privacy & Security", "Terms, privacy & data safety", Icons.Rounded.VerifiedUser, "more_privacy") { onNavigate(MoreSubScreen.Privacy) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Help & Support", "dnzl0037@gmail.com • 0718645719", Icons.Rounded.SupportAgent, "more_support") { onNavigate(MoreSubScreen.Support) }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sign_out_button"),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sign Out Safely (keeps local data)")
                }
                TextButton(
                    onClick = { showDeleteDialog = true },
                    enabled = !ui.isBusy && acc != null,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("more_delete_account_button"),
                ) {
                    Icon(Icons.Rounded.DeleteForever, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Delete Account Permanently")
                }
            }
        }
    }

    if (showDeleteDialog && acc != null) {
        DeleteAccountConfirmationDialog(
            accountEmail = acc.email,
            workspaceCount = ui.workspaces.size,
            onConfirmDelete = {
                showDeleteDialog = false
                onDeleteAccount()
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

@Composable
private fun MoreRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
