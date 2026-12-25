package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.CountryDialCodes
import com.example.core.MoneyFormatter
import com.example.core.PhoneFormatter
import com.example.core.newId
import com.example.data.local.*
import com.example.ui.VendraUiState
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.GlobalPhoneNumberField
import com.example.ui.components.InitialAvatar
import com.example.ui.components.StatusPill
import com.example.ui.components.VendraCard
import com.example.ui.theme.TabularAmountStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(
    ui: VendraUiState,
    onSaveCustomer: (CustomerEntity) -> Unit,
    onSaveSupplier: (SupplierEntity) -> Unit,
    onSaveStaff: (StaffEntity) -> Unit,
    onOpenSale: (String) -> Unit,
) {
    val ws = ui.activeWorkspace ?: return
    var segment by remember { mutableIntStateOf(0) } // 0=Customers, 1=Suppliers, 2=Staff
    var search by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var selectedCustomer by remember { mutableStateOf<CustomerEntity?>(null) }

    val customerBalances = remember(ui.sales) {
        ui.sales.filter { it.customerId != null && it.status != SaleStatus.REFUNDED && it.status != SaleStatus.CANCELLED }
            .groupBy { it.customerId!! }
            .mapValues { (_, list) -> list.sumOf { (it.totalMinor - it.paidMinor).coerceAtLeast(0L) } }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("People", style = MaterialTheme.typography.headlineMedium)
                FilledTonalButton(onClick = { showAddDialog = true }, modifier = Modifier.testTag("add_person_button")) {
                    Icon(Icons.Rounded.PersonAdd, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(when (segment) { 0 -> "Customer"; 1 -> "Supplier"; else -> "Staff" })
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Customers", "Suppliers", "Staff").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = segment == idx,
                        onClick = { segment = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                    ) { Text(label) }
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search name or phone...") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (segment) {
                0 -> {
                    val list = ui.customers.filter {
                        val q = search.trim().lowercase()
                        q.isEmpty() || it.name.lowercase().contains(q) || it.phone.lowercase().contains(q)
                    }
                    if (list.isEmpty()) {
                        item { EmptyStatePanel(Icons.Rounded.People, "No customers yet", "Add customers to track credit balances and receipt history.", "Add Customer", onAction = { showAddDialog = true }) }
                    } else {
                        items(list, key = { it.id }) { c ->
                            val bal = customerBalances[c.id] ?: 0L
                            VendraCard(onClick = { selectedCustomer = c }, contentPadding = PaddingValues(14.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    InitialAvatar(c.name)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(c.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        Text(c.phone.ifBlank { "No phone" } + " • ${c.category}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        if (bal > 0L) {
                                            Text(MoneyFormatter.format(bal, ws.baseCurrency), style = TabularAmountStyle.copy(color = MaterialTheme.colorScheme.error))
                                            Text("Owes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                        } else {
                                            StatusPill("Clear")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    val list = ui.suppliers.filter {
                        val q = search.trim().lowercase()
                        q.isEmpty() || it.name.lowercase().contains(q) || it.phone.lowercase().contains(q)
                    }
                    if (list.isEmpty()) {
                        item { EmptyStatePanel(Icons.Rounded.LocalShipping, "No suppliers yet", "Save suppliers to link deliveries and wholesale contacts.", "Add Supplier", onAction = { showAddDialog = true }) }
                    } else {
                        items(list, key = { it.id }) { s ->
                            VendraCard(contentPadding = PaddingValues(14.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    InitialAvatar(s.name, containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(s.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        Text(s.phone.ifBlank { "No phone" } + " • ${s.category}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (s.notes.isNotBlank()) Text(s.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    item {
                        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Text(
                                    "Local-only staff roster: roles and activity do not automatically sync across separate staff devices.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items(ui.staff, key = { it.id }) { st ->
                        VendraCard(contentPadding = PaddingValues(14.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                InitialAvatar(st.name)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(st.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                    Text(StaffRole.summary(st.role), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusPill(StaffRole.label(st.role))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var selectedCountry by remember { mutableStateOf(CountryDialCodes.defaultCountry()) }
        var phone by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var category by remember { mutableStateOf(if (segment == 0) "Regular" else "Wholesale") }
        var role by remember { mutableStateOf(StaffRole.SALESPERSON) }
        var notes by remember { mutableStateOf("") }
        val fullPhone = remember(phone, selectedCountry) {
            PhoneFormatter.normalizeGlobalPhone(phone, selectedCountry)
        }
        val normalizedDigits = remember(fullPhone) { PhoneFormatter.comparableDigits(fullPhone) }
        val isDuplicateCustomer = segment == 0 && normalizedDigits.isNotBlank() &&
            ui.customers.any { existing ->
                if (existing.phone.isBlank()) return@any false
                val existingDigits = PhoneFormatter.comparableDigits(existing.phone)
                val existingNormalized = PhoneFormatter.comparableDigits(
                    PhoneFormatter.normalizeGlobalPhone(existing.phone, selectedCountry)
                )
                existingDigits == normalizedDigits || existingNormalized == normalizedDigits
            }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text(when (segment) { 0 -> "Add Customer"; 1 -> "Add Supplier"; else -> "Add Staff Member" }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Full Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    GlobalPhoneNumberField(
                        selectedCountry = selectedCountry,
                        onCountryChange = { selectedCountry = it },
                        nationalNumber = phone,
                        onNationalNumberChange = { phone = it },
                        label = "Phone",
                        placeholder = "Local number",
                        isError = isDuplicateCustomer,
                        selectorTestTag = "person_phone_country_picker",
                        inputTestTag = "person_phone_input",
                    )
                    if (isDuplicateCustomer) {
                        Text("Warning: A customer with this phone number already exists.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (segment != 2) {
                        OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    } else {
                        var roleMenu by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(onClick = { roleMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Role: ${StaffRole.label(role)}")
                            }
                            DropdownMenu(expanded = roleMenu, onDismissRequest = { roleMenu = false }) {
                                StaffRole.all.forEach { r ->
                                    DropdownMenuItem(text = { Text(StaffRole.label(r)) }, onClick = { role = r; roleMenu = false })
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isBlank()) return@Button
                    val now = System.currentTimeMillis()
                    when (segment) {
                        0 -> onSaveCustomer(CustomerEntity(newId(), ws.id, name.trim(), fullPhone, email.trim(), category.trim(), notes.trim(), now))
                        1 -> onSaveSupplier(SupplierEntity(newId(), ws.id, name.trim(), fullPhone, email.trim(), category.trim(), notes.trim(), now))
                        else -> onSaveStaff(StaffEntity(newId(), ws.id, name.trim(), fullPhone, role, true, now))
                    }
                    showAddDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } }
        )
    }

    selectedCustomer?.let { customer ->
        val customerSales = remember(ui.sales, customer.id) {
            ui.sales.filter { it.customerId == customer.id }
        }
        val activeSales = customerSales.filter { it.status != SaleStatus.REFUNDED && it.status != SaleStatus.CANCELLED }
        val totalSpent = activeSales.sumOf { it.totalMinor }
        val balanceOwed = activeSales.sumOf { (it.totalMinor - it.paidMinor).coerceAtLeast(0L) }

        ModalBottomSheet(onDismissRequest = { selectedCustomer = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    InitialAvatar(customer.name, size = 48.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(customer.name, style = MaterialTheme.typography.titleLarge)
                        Text(
                            listOfNotNull(customer.phone.takeIf { it.isNotBlank() }, customer.email.takeIf { it.isNotBlank() }, customer.category).joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { selectedCustomer = null }) {
                        Icon(Icons.Rounded.Close, "Close")
                    }
                }
                if (customer.notes.isNotBlank()) {
                    Text(customer.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VendraCard(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                        Text("Total Purchased", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(MoneyFormatter.format(totalSpent, ws.baseCurrency), style = TabularAmountStyle)
                    }
                    VendraCard(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                        Text("Balance Owed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            MoneyFormatter.format(balanceOwed, ws.baseCurrency),
                            style = TabularAmountStyle.copy(color = if (balanceOwed > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
                        )
                    }
                }
                Text("PURCHASE HISTORY (${customerSales.size})", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (customerSales.isEmpty()) {
                    Text("No sales recorded for this customer yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    customerSales.take(8).forEach { sale ->
                        SaleTransactionRow(
                            sale = sale,
                            onClick = {
                                selectedCustomer = null
                                onOpenSale(sale.id)
                            },
                        )
                    }
                }
            }
        }
    }
}
