package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
) {
    val ws = ui.activeWorkspace
    val acc = ui.activeAccount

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
                MoreRow("Products & Services", "${ui.products.count { !it.isArchived }} active catalogue items", Icons.Rounded.Category, "more_products") { onNavigate(MoreSubScreen.Products) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Inventory & Movements", "${ui.dashboard.lowStockCount} low-stock alerts", Icons.Rounded.Inventory2, "more_inventory") { onNavigate(MoreSubScreen.Inventory) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Invoices & Quotations", "${ui.invoices.size} documents • PDF share", Icons.Rounded.Description, "more_invoices") { onNavigate(MoreSubScreen.Invoices) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Expenses", "${ui.expenses.size} recorded expenses", Icons.Rounded.Receipt, "more_expenses") { onNavigate(MoreSubScreen.Expenses) }
            }
        }

        item {
            Text("WORKSPACE & DATA SAFETY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(6.dp))
            VendraCard(contentPadding = PaddingValues(0.dp)) {
                MoreRow("Business Workspaces", "${ui.workspaces.size} local workspace${if (ui.workspaces.size == 1) "" else "s"}", Icons.Rounded.AddBusiness, "more_workspaces") { onNavigate(MoreSubScreen.Workspaces) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Encrypted Backup & Restore", "AES-256-GCM JSON export/import", Icons.Rounded.EnhancedEncryption, "more_backup") { onNavigate(MoreSubScreen.Backup) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Settings & Appearance", "Currency, exchange rate, tax, theme", Icons.Rounded.Settings, "more_settings") { onNavigate(MoreSubScreen.Settings) }
            }
        }

        item {
            Text("TRUST & SUPPORT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(6.dp))
            VendraCard(contentPadding = PaddingValues(0.dp)) {
                MoreRow("Plans & Pricing (Planning)", "Starter • Business Pro • Premium", Icons.Rounded.WorkspacePremium, "more_plans") { onNavigate(MoreSubScreen.Plans) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Privacy & Security", "Local-only policy & threat model", Icons.Rounded.VerifiedUser, "more_privacy") { onNavigate(MoreSubScreen.Privacy) }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                MoreRow("Help & Support", "dnzl0037@gmail.com • 0718645719", Icons.Rounded.SupportAgent, "more_support") { onNavigate(MoreSubScreen.Support) }
            }
        }

        item {
            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sign_out_button"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sign Out Safely (keeps local data)")
            }
        }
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
