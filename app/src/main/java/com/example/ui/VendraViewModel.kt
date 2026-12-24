package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.OAuthCallbackResult
import com.example.auth.SupabaseOAuthClient
import com.example.backup.EncryptedBackupManager
import com.example.core.DateFormatter
import com.example.core.newId
import com.example.data.local.*
import com.example.data.repository.CartItemDraft
import com.example.data.repository.PaymentAllocationDraft
import com.example.data.repository.VendraRepository
import com.example.export.DocumentExporter
import com.example.security.SecureSessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MainTab(val label: String) {
    HOME("Home"),
    ACTIVITY("Activity"),
    REPORTS("Reports"),
    PEOPLE("People"),
    MORE("More"),
}

sealed class MoreSubScreen {
    data object Hub : MoreSubScreen()
    data object Products : MoreSubScreen()
    data object Inventory : MoreSubScreen()
    data object Invoices : MoreSubScreen()
    data object Expenses : MoreSubScreen()
    data object Workspaces : MoreSubScreen()
    data object Settings : MoreSubScreen()
    data object Backup : MoreSubScreen()
    data object Privacy : MoreSubScreen()
    data object Support : MoreSubScreen()
    data object Plans : MoreSubScreen()
}

data class DashboardSummary(
    val todayRevenueMinor: Long = 0L,
    val todaySalesCount: Int = 0,
    val todayExpensesMinor: Long = 0L,
    val todayEstimatedProfitMinor: Long = 0L,
    val totalOutstandingMinor: Long = 0L,
    val lowStockCount: Int = 0,
    val inventoryValuationMinor: Long = 0L,
)

data class VendraUiState(
    val isBooting: Boolean = true,
    val showRevealSplash: Boolean = true,
    val themeMode: String = "LIGHT",
    val activeAccount: AccountEntity? = null,
    val authSessionLabel: String = "Signed out",
    val hasExistingAccount: Boolean = false,
    val workspaces: List<WorkspaceEntity> = emptyList(),
    val activeWorkspace: WorkspaceEntity? = null,
    val products: List<ProductEntity> = emptyList(),
    val customers: List<CustomerEntity> = emptyList(),
    val suppliers: List<SupplierEntity> = emptyList(),
    val staff: List<StaffEntity> = emptyList(),
    val sales: List<SaleEntity> = emptyList(),
    val saleLineItems: List<SaleLineItemEntity> = emptyList(),
    val payments: List<PaymentEntity> = emptyList(),
    val inventoryMovements: List<InventoryMovementEntity> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val invoices: List<InvoiceEntity> = emptyList(),
    val dashboard: DashboardSummary = DashboardSummary(),
    val currentTab: MainTab = MainTab.HOME,
    val moreSubScreen: MoreSubScreen = MoreSubScreen.Hub,
    val showRecordSaleSheet: Boolean = false,
    val selectedSaleId: String? = null,
    val selectedSaleLines: List<SaleLineItemEntity> = emptyList(),
    val selectedSalePayments: List<PaymentEntity> = emptyList(),
    val selectedInvoiceLines: Map<String, List<InvoiceLineItemEntity>> = emptyMap(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isBusy: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class VendraViewModel(application: Application) : AndroidViewModel(application) {
    private val db = VendraDatabase.getInstance(application)
    private val repo = VendraRepository(db)
    private val sessionStore = SecureSessionStore(application)
    private val supabaseOAuth = SupabaseOAuthClient()

    private val _ui = MutableStateFlow(
        VendraUiState(themeMode = sessionStore.themeMode)
    )
    val uiState: StateFlow<VendraUiState> = _ui.asStateFlow()

    private val activeAccountId = MutableStateFlow<String?>(null)
    private val activeWorkspaceId = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            val hasAny = repo.hasAnyAccount()
            val savedAccId = sessionStore.activeAccountId
            val savedWsId = sessionStore.activeWorkspaceId
            val account = savedAccId?.let { repo.getAccountById(it) }
            val workspace = if (account != null && savedWsId != null) {
                repo.getWorkspaceById(savedWsId)?.takeIf { it.accountId == account.id }
            } else null

            val sessionLabel = when {
                account == null -> "Signed out"
                sessionStore.hasSupabaseSession() -> "Google OAuth (Supabase) — cached locally"
                else -> "Local Account Vault (offline)"
            }
            _ui.update {
                it.copy(
                    isBooting = false,
                    hasExistingAccount = hasAny,
                    activeAccount = account,
                    authSessionLabel = sessionLabel,
                    activeWorkspace = workspace,
                )
            }
            activeAccountId.value = account?.id
            activeWorkspaceId.value = workspace?.id

            // Non-blocking background token refresh when returning with an existing Supabase session.
            // Never prevents access to already stored local business data while offline.
            val refreshToken = sessionStore.supabaseRefreshToken
            val nowSec = System.currentTimeMillis() / 1000L
            if (account != null && !refreshToken.isNullOrBlank()) {
                if (sessionStore.supabaseExpiresAtEpochSec < nowSec + 300L) {
                    supabaseOAuth.refreshSession(refreshToken)
                        .onSuccess { fresh ->
                            sessionStore.supabaseAccessToken = fresh.accessToken
                            sessionStore.supabaseRefreshToken = fresh.refreshToken
                            sessionStore.supabaseExpiresAtEpochSec = fresh.expiresAtEpochSec
                            sessionStore.supabaseUserId = fresh.userId
                            sessionStore.supabaseUserEmail = fresh.email
                            _ui.update { it.copy(authSessionLabel = "Google OAuth (Supabase) — verified") }
                        }
                        .onFailure {
                            _ui.update { it.copy(authSessionLabel = "Google OAuth — offline / re-auth needed online") }
                        }
                } else {
                    _ui.update { it.copy(authSessionLabel = "Google OAuth (Supabase) — active session") }
                }
            }
        }

        // Observe workspaces scoped strictly to active account
        viewModelScope.launch {
            activeAccountId.flatMapLatest { accId ->
                if (accId == null) flowOf(emptyList()) else repo.observeWorkspaces(accId)
            }.collect { list ->
                val currentWsId = activeWorkspaceId.value
                val resolved = list.find { it.id == currentWsId } ?: list.firstOrNull()
                if (resolved?.id != currentWsId) {
                    activeWorkspaceId.value = resolved?.id
                    sessionStore.activeWorkspaceId = resolved?.id
                }
                _ui.update { it.copy(workspaces = list, activeWorkspace = resolved) }
            }
        }

        // Observe all business records scoped strictly to active workspace
        viewModelScope.launch {
            activeWorkspaceId.flatMapLatest { wsId ->
                if (wsId == null) {
                    flowOf(null)
                } else {
                    combine(
                        combine(
                            repo.observeProducts(wsId),
                            repo.observeCustomers(wsId),
                            repo.observeSuppliers(wsId),
                            repo.observeStaff(wsId),
                        ) { p, c, sup, st -> Quad(p, c, sup, st) },
                        combine(
                            repo.observeSales(wsId),
                            repo.observeSaleLineItems(wsId),
                            repo.observePayments(wsId),
                            repo.observeInventoryMovements(wsId),
                        ) { s, sli, pay, mv -> Quad(s, sli, pay, mv) },
                        combine(
                            repo.observeExpenses(wsId),
                            repo.observeInvoices(wsId),
                        ) { ex, inv -> ex to inv },
                    ) { q1, q2, p3 ->
                        WorkspaceSnapshotFlow(
                            products = q1.first,
                            customers = q1.second,
                            suppliers = q1.third,
                            staff = q1.fourth,
                            sales = q2.first,
                            saleLineItems = q2.second,
                            payments = q2.third,
                            movements = q2.fourth,
                            expenses = p3.first,
                            invoices = p3.second,
                        )
                    }
                }
            }.collect { snap ->
                if (snap == null) {
                    _ui.update {
                        it.copy(
                            products = emptyList(),
                            customers = emptyList(),
                            suppliers = emptyList(),
                            staff = emptyList(),
                            sales = emptyList(),
                            saleLineItems = emptyList(),
                            payments = emptyList(),
                            inventoryMovements = emptyList(),
                            expenses = emptyList(),
                            invoices = emptyList(),
                            dashboard = DashboardSummary(),
                        )
                    }
                } else {
                    val dashboard = computeDashboard(snap.sales, snap.saleLineItems, snap.expenses, snap.products)
                    _ui.update {
                        it.copy(
                            products = snap.products,
                            customers = snap.customers,
                            suppliers = snap.suppliers,
                            staff = snap.staff,
                            sales = snap.sales,
                            saleLineItems = snap.saleLineItems,
                            payments = snap.payments,
                            inventoryMovements = snap.movements,
                            expenses = snap.expenses,
                            invoices = snap.invoices,
                            dashboard = dashboard,
                        )
                    }
                }
            }
        }
    }

    private fun computeDashboard(
        sales: List<SaleEntity>,
        lineItems: List<SaleLineItemEntity>,
        expenses: List<ExpenseEntity>,
        products: List<ProductEntity>,
    ): DashboardSummary {
        val todayStart = DateFormatter.startOfDayUtc(System.currentTimeMillis())
        val activeSales = sales.filter { it.status != SaleStatus.REFUNDED && it.status != SaleStatus.CANCELLED }
        val todaySales = activeSales.filter { it.createdAtUtc >= todayStart }
        val todaySaleIds = todaySales.map { it.id }.toSet()
        val todayRevenue = todaySales.sumOf { it.totalMinor }
        val todayCogs = lineItems.filter { it.saleId in todaySaleIds }.sumOf { it.unitCostMinor * it.quantity }
        val todayExpenses = expenses.filter { it.expenseDateUtc >= todayStart }.sumOf { it.amountMinor }
        val outstanding = activeSales.sumOf { (it.totalMinor - it.paidMinor).coerceAtLeast(0L) }
        val activeProducts = products.filter { !it.isArchived && !it.isService }
        val lowStock = activeProducts.count { it.stockQty <= it.lowStockThreshold }
        val valuation = activeProducts.sumOf { it.stockQty.coerceAtLeast(0).toLong() * it.costMinor }
        return DashboardSummary(
            todayRevenueMinor = todayRevenue,
            todaySalesCount = todaySales.size,
            todayExpensesMinor = todayExpenses,
            todayEstimatedProfitMinor = todayRevenue - todayCogs - todayExpenses,
            totalOutstandingMinor = outstanding,
            lowStockCount = lowStock,
            inventoryValuationMinor = valuation,
        )
    }

    fun finishRevealSplash() {
        _ui.update { it.copy(showRevealSplash = false) }
    }

    fun clearBannerMessages() {
        _ui.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun setThemeMode(mode: String) {
        sessionStore.themeMode = mode
        _ui.update { it.copy(themeMode = mode) }
    }

    fun selectTab(tab: MainTab) {
        _ui.update { it.copy(currentTab = tab, moreSubScreen = if (tab != MainTab.MORE) MoreSubScreen.Hub else it.moreSubScreen) }
    }

    fun openMoreSubScreen(screen: MoreSubScreen) {
        _ui.update { it.copy(currentTab = MainTab.MORE, moreSubScreen = screen) }
    }

    fun openRecordSale(open: Boolean) {
        _ui.update { it.copy(showRecordSaleSheet = open) }
    }

    // --- Authentication ---
    fun registerAccount(
        displayName: String,
        email: String,
        phone: String,
        password: String,
        workspaceName: String,
        businessType: String,
        baseCurrency: String,
        seedSampleData: Boolean,
    ) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repo.registerAccount(
                displayName, email, phone, password, workspaceName, businessType, baseCurrency, seedSampleData
            )
            result.fold(
                onSuccess = { (acc, ws) ->
                    sessionStore.activeAccountId = acc.id
                    sessionStore.activeWorkspaceId = ws.id
                    activeAccountId.value = acc.id
                    activeWorkspaceId.value = ws.id
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            hasExistingAccount = true,
                            activeAccount = acc,
                            activeWorkspace = ws,
                            currentTab = MainTab.HOME,
                            statusMessage = "Local account and workspace ready."
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Unable to create account.") }
                }
            )
        }
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            val result = repo.signIn(email, password)
            result.fold(
                onSuccess = { (acc, workspaces) ->
                    val ws = workspaces.firstOrNull()
                    sessionStore.activeAccountId = acc.id
                    sessionStore.activeWorkspaceId = ws?.id
                    activeAccountId.value = acc.id
                    activeWorkspaceId.value = ws?.id
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            activeAccount = acc,
                            workspaces = workspaces,
                            activeWorkspace = ws,
                            currentTab = MainTab.HOME,
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Sign-in failed.") }
                }
            )
        }
    }

    fun launchSampleWorkspace() {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            repo.createDemoAccountAndWorkspace().fold(
                onSuccess = { (acc, ws) ->
                    sessionStore.activeAccountId = acc.id
                    sessionStore.activeWorkspaceId = ws.id
                    activeAccountId.value = acc.id
                    activeWorkspaceId.value = ws.id
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            hasExistingAccount = true,
                            activeAccount = acc,
                            activeWorkspace = ws,
                            currentTab = MainTab.HOME,
                            statusMessage = "Opened sample Harare retail workspace (synthetic data)."
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message) }
                }
            )
        }
    }

    // --- Supabase Google OAuth 2.0 + PKCE ---
    fun startGoogleSignIn(context: Context) {
        if (!supabaseOAuth.isConfigured()) {
            _ui.update {
                it.copy(
                    errorMessage = "Add your public SUPABASE_ANON_KEY in AI Studio Secrets to enable Google Sign-In."
                )
            }
            return
        }
        val req = supabaseOAuth.createGoogleSignInRequest()
        sessionStore.pendingPkceVerifier = req.codeVerifier
        sessionStore.pendingOAuthState = req.state
        _ui.update { it.copy(errorMessage = null, statusMessage = null, isBusy = true) }

        supabaseOAuth.openInBrowser(context, req.authorizeUri).fold(
            onSuccess = {
                _ui.update { it.copy(isBusy = false) }
            },
            onFailure = { e ->
                sessionStore.clearPendingOAuth()
                _ui.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = e.message ?: "Could not open browser for Google Sign-In."
                    )
                }
            }
        )
    }

    fun handleOAuthCallback(uri: Uri) {
        if (!supabaseOAuth.isExpectedCallback(uri)) return
        val expectedState = sessionStore.pendingOAuthState
        val verifier = sessionStore.pendingPkceVerifier
        // Single-use PKCE state: clear immediately to prevent replay.
        sessionStore.clearPendingOAuth()

        when (val result = supabaseOAuth.parseCallback(uri, expectedState)) {
            is OAuthCallbackResult.Cancelled -> {
                _ui.update { it.copy(isBusy = false, showRevealSplash = false, errorMessage = result.message) }
            }
            is OAuthCallbackResult.Error -> {
                _ui.update { it.copy(isBusy = false, showRevealSplash = false, errorMessage = result.message) }
            }
            is OAuthCallbackResult.Success -> {
                if (verifier.isNullOrBlank()) {
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            showRevealSplash = false,
                            errorMessage = "Sign-in session expired. Please tap Continue with Google again."
                        )
                    }
                    return
                }
                viewModelScope.launch {
                    _ui.update { it.copy(isBusy = true, showRevealSplash = false, errorMessage = null) }
                    supabaseOAuth.exchangeCodeForSession(result.code, verifier).fold(
                        onSuccess = { session ->
                            // Persist tokens encrypted via Android Keystore AES-256-GCM
                            sessionStore.supabaseAccessToken = session.accessToken
                            sessionStore.supabaseRefreshToken = session.refreshToken
                            sessionStore.supabaseExpiresAtEpochSec = session.expiresAtEpochSec
                            sessionStore.supabaseUserId = session.userId
                            sessionStore.supabaseUserEmail = session.email

                            repo.linkOrCreateOAuthAccount(session.email, session.displayName).fold(
                                onSuccess = { (acc, workspaces) ->
                                    val ws = workspaces.firstOrNull()
                                    sessionStore.activeAccountId = acc.id
                                    sessionStore.activeWorkspaceId = ws?.id
                                    activeAccountId.value = acc.id
                                    activeWorkspaceId.value = ws?.id
                                    _ui.update {
                                        it.copy(
                                            isBusy = false,
                                            hasExistingAccount = true,
                                            activeAccount = acc,
                                            authSessionLabel = "Google OAuth (Supabase) — verified",
                                            workspaces = workspaces,
                                            activeWorkspace = ws,
                                            currentTab = MainTab.HOME,
                                            statusMessage = "Signed in with Google (${acc.email})."
                                        )
                                    }
                                },
                                onFailure = { e ->
                                    _ui.update {
                                        it.copy(
                                            isBusy = false,
                                            errorMessage = e.message ?: "Could not open local workspace for Google account."
                                        )
                                    }
                                }
                            )
                        },
                        onFailure = { e ->
                            _ui.update {
                                it.copy(
                                    isBusy = false,
                                    errorMessage = e.message ?: "Failed to complete Google Sign-In."
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    fun signOut() {
        // Best-effort remote session revocation; never deletes local business records.
        val tokenToRevoke = sessionStore.supabaseAccessToken
        sessionStore.clearSessionOnly()
        if (!tokenToRevoke.isNullOrBlank()) {
            viewModelScope.launch { supabaseOAuth.revokeSession(tokenToRevoke) }
        }
        activeAccountId.value = null
        activeWorkspaceId.value = null
        _ui.update {
            it.copy(
                activeAccount = null,
                activeWorkspace = null,
                workspaces = emptyList(),
                products = emptyList(),
                customers = emptyList(),
                suppliers = emptyList(),
                staff = emptyList(),
                sales = emptyList(),
                saleLineItems = emptyList(),
                payments = emptyList(),
                inventoryMovements = emptyList(),
                expenses = emptyList(),
                invoices = emptyList(),
                selectedSaleId = null,
                selectedSaleLines = emptyList(),
                selectedSalePayments = emptyList(),
                dashboard = DashboardSummary(),
                currentTab = MainTab.HOME,
                moreSubScreen = MoreSubScreen.Hub,
                statusMessage = "Signed out safely. Local business data stays on this device."
            )
        }
    }

    // --- Workspaces ---
    fun switchWorkspace(workspace: WorkspaceEntity) {
        val activeAcc = _ui.value.activeAccount ?: return
        if (workspace.accountId != activeAcc.id) {
            _ui.update { it.copy(errorMessage = "This workspace belongs to a different local account.") }
            return
        }
        sessionStore.activeWorkspaceId = workspace.id
        activeWorkspaceId.value = workspace.id
        _ui.update {
            it.copy(
                activeWorkspace = workspace,
                selectedSaleId = null,
                selectedSaleLines = emptyList(),
                selectedSalePayments = emptyList(),
                statusMessage = "Switched to ${workspace.name}"
            )
        }
    }

    fun createWorkspace(
        name: String,
        businessType: String,
        baseCurrency: String,
        secondaryCurrency: String,
        exchangeRateMicros: Long,
        phone: String,
        address: String,
    ) {
        val accId = _ui.value.activeAccount?.id ?: return
        viewModelScope.launch {
            repo.createWorkspace(accId, name, businessType, baseCurrency, secondaryCurrency, exchangeRateMicros, phone, address).fold(
                onSuccess = { ws ->
                    switchWorkspace(ws)
                    _ui.update { it.copy(statusMessage = "Created workspace ${ws.name}") }
                },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    fun updateWorkspace(workspace: WorkspaceEntity) {
        viewModelScope.launch {
            repo.updateWorkspace(workspace)
            _ui.update { it.copy(statusMessage = "Workspace settings saved locally.") }
        }
    }

    // --- Sales & Payments ---
    fun recordSale(
        customer: CustomerEntity?,
        items: List<CartItemDraft>,
        discountMinor: Long,
        payments: List<PaymentAllocationDraft>,
        notes: String,
        onSaved: (SaleEntity) -> Unit = {},
    ) {
        val ws = _ui.value.activeWorkspace ?: return
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            repo.recordSale(ws, customer, items, discountMinor, payments, notes).fold(
                onSuccess = { sale ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            showRecordSaleSheet = false,
                            statusMessage = "Saved receipt ${sale.receiptNumber} locally."
                        )
                    }
                    onSaved(sale)
                    openSaleDetail(sale.id)
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Failed to record sale.") }
                }
            )
        }
    }

    fun openSaleDetail(saleId: String?) {
        if (saleId == null) {
            _ui.update { it.copy(selectedSaleId = null, selectedSaleLines = emptyList(), selectedSalePayments = emptyList()) }
            return
        }
        viewModelScope.launch {
            val lines = repo.getSaleLineItems(saleId)
            val pays = repo.getPaymentsForSale(saleId)
            _ui.update { it.copy(selectedSaleId = saleId, selectedSaleLines = lines, selectedSalePayments = pays) }
        }
    }

    fun addPaymentToSale(saleId: String, amountMinor: Long, method: String, reference: String, note: String) {
        viewModelScope.launch {
            repo.addPaymentToSale(saleId, amountMinor, method, reference, note).fold(
                onSuccess = {
                    val pays = repo.getPaymentsForSale(saleId)
                    _ui.update {
                        it.copy(
                            selectedSalePayments = pays,
                            statusMessage = "Payment recorded."
                        )
                    }
                },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    fun refundSale(saleId: String, reason: String) {
        viewModelScope.launch {
            repo.refundSale(saleId, reason).fold(
                onSuccess = {
                    _ui.update { it.copy(statusMessage = "Sale refunded and stock restored.") }
                },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    // --- Products & Inventory ---
    fun saveProduct(product: ProductEntity) {
        viewModelScope.launch {
            runCatching { repo.saveProduct(product) }.fold(
                onSuccess = { _ui.update { it.copy(statusMessage = "Saved ${product.name}.") } },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    fun setProductArchived(productId: String, archived: Boolean) {
        viewModelScope.launch {
            repo.setProductArchived(productId, archived)
            _ui.update { it.copy(statusMessage = if (archived) "Item archived." else "Item restored.") }
        }
    }

    fun adjustStock(productId: String, deltaQty: Int, reason: String, note: String) {
        val wsId = _ui.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            runCatching { repo.recordStockMovement(wsId, productId, deltaQty, reason, note) }.fold(
                onSuccess = { _ui.update { it.copy(statusMessage = "Stock updated.") } },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    // --- People ---
    fun saveCustomer(customer: CustomerEntity) = viewModelScope.launch {
        repo.saveCustomer(customer)
        _ui.update { it.copy(statusMessage = "Customer saved.") }
    }
    fun deleteCustomer(id: String) = viewModelScope.launch { repo.deleteCustomer(id) }

    fun saveSupplier(supplier: SupplierEntity) = viewModelScope.launch {
        repo.saveSupplier(supplier)
        _ui.update { it.copy(statusMessage = "Supplier saved.") }
    }
    fun deleteSupplier(id: String) = viewModelScope.launch { repo.deleteSupplier(id) }

    fun saveStaff(member: StaffEntity) = viewModelScope.launch {
        repo.saveStaff(member)
        _ui.update { it.copy(statusMessage = "Staff member saved.") }
    }
    fun deleteStaff(id: String) = viewModelScope.launch { repo.deleteStaff(id) }

    // --- Expenses ---
    fun saveExpense(expense: ExpenseEntity) = viewModelScope.launch {
        repo.saveExpense(expense)
        _ui.update { it.copy(statusMessage = "Expense saved locally.") }
    }
    fun deleteExpense(id: String) = viewModelScope.launch {
        repo.deleteExpense(id)
        _ui.update { it.copy(statusMessage = "Expense deleted.") }
    }

    // --- Invoices & Quotations ---
    fun createInvoiceOrQuote(
        type: String,
        customer: CustomerEntity?,
        customerFallback: String,
        items: List<CartItemDraft>,
        discountMinor: Long,
        dueDateUtc: Long,
        notes: String,
    ) {
        val ws = _ui.value.activeWorkspace ?: return
        viewModelScope.launch {
            repo.createInvoiceOrQuote(ws, type, customer, customerFallback, items, discountMinor, dueDateUtc, notes).fold(
                onSuccess = { inv ->
                    _ui.update { it.copy(statusMessage = "Created ${inv.docNumber}.") }
                },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    fun convertQuoteToInvoice(quoteId: String) {
        val wsId = _ui.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            repo.convertQuoteToInvoice(wsId, quoteId).fold(
                onSuccess = { inv -> _ui.update { it.copy(statusMessage = "Converted to invoice ${inv.docNumber}.") } },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    fun markInvoicePaid(invoice: InvoiceEntity) {
        viewModelScope.launch {
            repo.markInvoiceStatus(invoice, InvoiceStatus.PAID, invoice.totalMinor)
            _ui.update { it.copy(statusMessage = "Marked ${invoice.docNumber} as Paid.") }
        }
    }

    fun loadInvoiceLinesAndSharePdf(invoice: InvoiceEntity) {
        val ws = _ui.value.activeWorkspace ?: return
        viewModelScope.launch {
            val lines = repo.getInvoiceLineItems(invoice.id)
            DocumentExporter.shareInvoicePdf(getApplication(), ws, invoice, lines)
        }
    }

    // --- Encrypted Backup & Restore via SAF ---
    fun exportEncryptedBackup(uri: Uri, passphrase: String) {
        val ws = _ui.value.activeWorkspace ?: return
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                val snapshot = repo.captureWorkspaceSnapshot(ws.id)
                val encryptedJson = withContext(Dispatchers.Default) {
                    EncryptedBackupManager.createEncryptedBackup(snapshot, passphrase)
                }
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(encryptedJson.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open selected destination.")
                }
            }.fold(
                onSuccess = {
                    _ui.update { it.copy(isBusy = false, statusMessage = "Encrypted backup exported successfully.") }
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Backup export failed.") }
                }
            )
        }
    }

    fun restoreEncryptedBackup(uri: Uri, passphrase: String) {
        val accId = _ui.value.activeAccount?.id ?: return
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            runCatching {
                val content = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Could not read selected file.")
                }
                val parsed = withContext(Dispatchers.Default) {
                    EncryptedBackupManager.decryptAndValidateBackup(content, passphrase).getOrThrow()
                }
                repo.restoreIntoNewWorkspace(accId, parsed)
            }.fold(
                onSuccess = { restoredWs ->
                    switchWorkspace(restoredWs)
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Restored into new workspace: ${restoredWs.name}"
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Restore failed.") }
                }
            )
        }
    }

    fun exportSalesCsv(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val csv = DocumentExporter.buildSalesCsv(_ui.value.sales)
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open selected file.")
                }
            }.fold(
                onSuccess = { _ui.update { it.copy(statusMessage = "Sales CSV exported.") } },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
    private data class WorkspaceSnapshotFlow(
        val products: List<ProductEntity>,
        val customers: List<CustomerEntity>,
        val suppliers: List<SupplierEntity>,
        val staff: List<StaffEntity>,
        val sales: List<SaleEntity>,
        val saleLineItems: List<SaleLineItemEntity>,
        val payments: List<PaymentEntity>,
        val movements: List<InventoryMovementEntity>,
        val expenses: List<ExpenseEntity>,
        val invoices: List<InvoiceEntity>,
    )
}
