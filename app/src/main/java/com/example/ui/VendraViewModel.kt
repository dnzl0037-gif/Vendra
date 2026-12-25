package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.AccountAlreadyExistsException
import com.example.auth.AuthCallbackResult
import com.example.auth.AuthFlowType
import com.example.auth.AuthProviderType
import com.example.auth.AuthValidation
import com.example.auth.EmailNotVerifiedException
import com.example.auth.PendingDraftCodec
import com.example.auth.PendingWorkspaceDraft
import com.example.auth.RemoteAccountDeleteResult
import com.example.auth.SignUpOutcome
import com.example.auth.SupabaseOAuthClient
import com.example.auth.SupabaseSession
import com.example.backup.EncryptedBackupManager
import com.example.core.DateFormatter
import com.example.core.newId
import com.example.data.local.*
import com.example.data.repository.CartItemDraft
import com.example.data.repository.PaymentAllocationDraft
import com.example.data.repository.VendraRepository
import com.example.camera.ParsedReceipt
import com.example.camera.ParsedReceiptLine
import com.example.export.DocumentExporter
import com.example.importer.ImportDestination
import com.example.importer.ImportPreviewResult
import com.example.importer.ImportProgressState
import com.example.importer.MappedImportRow
import com.example.inventory.InventoryTemplateSchema
import com.example.inventory.InventoryTemplates
import com.example.legal.LegalConsentRecord
import com.example.legal.LegalPolicies
import com.example.security.SecureSessionStore
import com.example.ui.screens.BatchProductDraft
import com.example.ui.screens.CameraMode
import com.example.ui.screens.ProductHistoryInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class AuthUiRoute {
    data object SignIn : AuthUiRoute()
    data object SignUp : AuthUiRoute()
    data class VerificationPending(val email: String) : AuthUiRoute()
    data class VerificationSuccess(val email: String) : AuthUiRoute()
    data class AcceptPolicies(val email: String, val displayName: String) : AuthUiRoute()
    data class ForgotPassword(val prefillEmail: String = "") : AuthUiRoute()
    data class PasswordResetSent(val email: String) : AuthUiRoute()
    data class ResetPassword(val email: String) : AuthUiRoute()
    data object PasswordResetSuccess : AuthUiRoute()
}

enum class MainTab(val label: String) {
    HOME("Home"),
    SALES("Sales"),
    INVENTORY("Inventory"),
    CUSTOMERS("Customers"),
    MORE("More"),
}

enum class DashboardPeriod(val label: String, val revenueHeading: String) {
    TODAY("Daily", "Today's Revenue"),
    WEEK("Weekly", "Last 7 Days Revenue"),
    MONTH("Monthly", "Last 30 Days Revenue"),
}

sealed class MoreSubScreen {
    data object Hub : MoreSubScreen()
    data object Dashboard : MoreSubScreen()
    data object Reports : MoreSubScreen()
    data object Insights : MoreSubScreen()
    data object FileImport : MoreSubScreen()
    data object Products : MoreSubScreen()
    data object Inventory : MoreSubScreen()
    data object InventoryDesigner : MoreSubScreen()
    data object CameraScanner : MoreSubScreen()
    data object ReceiptReview : MoreSubScreen()
    data object InventoryCameraBatch : MoreSubScreen()
    data object Invoices : MoreSubScreen()
    data object Expenses : MoreSubScreen()
    data object Workspaces : MoreSubScreen()
    data object Settings : MoreSubScreen()
    data object Backup : MoreSubScreen()
    data object Privacy : MoreSubScreen()
    data object Support : MoreSubScreen()
}

data class DashboardSummary(
    val todayRevenueMinor: Long = 0L,
    val todaySalesCount: Int = 0,
    val todayExpensesMinor: Long = 0L,
    val todayEstimatedProfitMinor: Long = 0L,
    val periodRevenueMinor: Long = 0L,
    val periodSalesCount: Int = 0,
    val periodExpensesMinor: Long = 0L,
    val periodEstimatedProfitMinor: Long = 0L,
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
    val inventoryTemplates: List<InventoryTemplateEntity> = emptyList(),
    val scannedReceipts: List<ScannedReceiptEntity> = emptyList(),
    val activeTemplateSchema: InventoryTemplateSchema = InventoryTemplates.presets.first(),
    val importProgress: ImportProgressState = ImportProgressState(),
    val pendingReceiptParsed: ParsedReceipt? = null,
    val pendingReceiptImagePath: String = "",
    val batchProductDrafts: List<BatchProductDraft> = emptyList(),
    val cameraInitialMode: CameraMode = CameraMode.RECEIPT,
    val cameraBarcodeOnly: Boolean = false,
    val pendingScannedBarcode: String? = null,
    val dashboardPeriod: DashboardPeriod = DashboardPeriod.TODAY,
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
    val authRoute: AuthUiRoute = AuthUiRoute.SignIn,
    val prefillSignInEmail: String? = null,
    val resendCooldownSeconds: Int = 0,
    val isEmailVerified: Boolean = false,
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
    private var cooldownJob: Job? = null
    private var importJob: Job? = null
    private var pendingVerifiedTransition: Pair<AccountEntity, List<WorkspaceEntity>>? = null
    private var pendingGoogleSession: SupabaseSession? = null
    private var dashboardReturnToHome: Boolean = false

    init {
        startCooldownTickerIfNeeded()
        viewModelScope.launch {
            val hasAny = repo.hasAnyAccount()
            val savedAccId = sessionStore.activeAccountId
            val savedWsId = sessionStore.activeWorkspaceId
            val savedProvider = AuthProviderType.fromWire(sessionStore.authProvider)
            val savedPendingEmail = sessionStore.pendingVerificationEmail
            val savedRecoveryToken = sessionStore.pendingRecoveryAccessToken

            val rawAccount = savedAccId?.let { repo.getAccountById(it) }
            // Strictly block returning into authenticated workspace if email account is unverified.
            val isBlockedUnverified = savedProvider == AuthProviderType.EMAIL && !sessionStore.isEmailVerified
            val account = if (isBlockedUnverified) null else rawAccount
            val workspace = if (account != null && savedWsId != null) {
                repo.getWorkspaceById(savedWsId)?.takeIf { it.accountId == account.id }
            } else null

            val initialAuthRoute = when {
                !savedRecoveryToken.isNullOrBlank() ->
                    AuthUiRoute.ResetPassword(sessionStore.supabaseUserEmail.orEmpty())
                account == null && !savedPendingEmail.isNullOrBlank() ->
                    AuthUiRoute.VerificationPending(savedPendingEmail)
                isBlockedUnverified && rawAccount != null ->
                    AuthUiRoute.VerificationPending(rawAccount.email)
                !hasAny -> AuthUiRoute.SignUp
                else -> AuthUiRoute.SignIn
            }

            val sessionLabel = when {
                account == null && !savedPendingEmail.isNullOrBlank() -> "Email verification pending"
                account == null -> "Signed out"
                savedProvider == AuthProviderType.GOOGLE -> "Signed in with Google"
                savedProvider == AuthProviderType.EMAIL && sessionStore.isEmailVerified -> "Email verified"
                savedProvider == AuthProviderType.LOCAL_DEMO -> "Sample workspace (demo data)"
                sessionStore.hasSupabaseSession() -> "Signed in"
                else -> "Signed in locally"
            }

            _ui.update {
                it.copy(
                    isBooting = false,
                    hasExistingAccount = hasAny,
                    activeAccount = account,
                    authSessionLabel = sessionLabel,
                    activeWorkspace = workspace,
                    authRoute = initialAuthRoute,
                    isEmailVerified = sessionStore.isEmailVerified,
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
                            if (savedProvider == AuthProviderType.EMAIL && !fresh.emailVerified) {
                                // Account is no longer confirmed on server; lock authenticated features.
                                lockUnverifiedAccount(fresh.email)
                                return@onSuccess
                            }
                            persistVerifiedSession(fresh, savedProvider ?: AuthProviderType.GOOGLE)
                            val label = if (savedProvider == AuthProviderType.EMAIL) {
                                "Email verified — active session"
                            } else {
                                "Signed in with Google — verified"
                            }
                            _ui.update { it.copy(authSessionLabel = label, isEmailVerified = fresh.emailVerified) }
                        }
                        .onFailure {
                            val label = if (savedProvider == AuthProviderType.EMAIL) {
                                "Email verified — offline"
                            } else {
                                "Signed in with Google — offline"
                            }
                            _ui.update { it.copy(authSessionLabel = label) }
                        }
                } else {
                    val label = if (savedProvider == AuthProviderType.EMAIL) {
                        "Email verified — active session"
                    } else {
                        "Signed in with Google — active session"
                    }
                    _ui.update { it.copy(authSessionLabel = label) }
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
                            repo.observeInventoryTemplates(wsId),
                            repo.observeScannedReceipts(wsId),
                        ) { ex, inv, tmpl, rcpt -> Quad(ex, inv, tmpl, rcpt) },
                    ) { q1, q2, q3 ->
                        WorkspaceSnapshotFlow(
                            products = q1.first,
                            customers = q1.second,
                            suppliers = q1.third,
                            staff = q1.fourth,
                            sales = q2.first,
                            saleLineItems = q2.second,
                            payments = q2.third,
                            movements = q2.fourth,
                            expenses = q3.first,
                            invoices = q3.second,
                            inventoryTemplates = q3.third,
                            scannedReceipts = q3.fourth,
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
                            inventoryTemplates = emptyList(),
                            scannedReceipts = emptyList(),
                            activeTemplateSchema = InventoryTemplates.presets.first(),
                            dashboard = DashboardSummary(),
                        )
                    }
                } else {
                    val dashboard = computeDashboard(
                        sales = snap.sales,
                        lineItems = snap.saleLineItems,
                        expenses = snap.expenses,
                        products = snap.products,
                        period = _ui.value.dashboardPeriod,
                    )
                    val resolvedSchema = snap.inventoryTemplates
                        .firstOrNull { it.isDefault }
                        ?.let { InventoryTemplateSchema.fromJson(it.schemaJson) }
                        ?: snap.inventoryTemplates.firstOrNull()
                            ?.let { InventoryTemplateSchema.fromJson(it.schemaJson) }
                        ?: InventoryTemplates.presets.first()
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
                            inventoryTemplates = snap.inventoryTemplates,
                            scannedReceipts = snap.scannedReceipts,
                            activeTemplateSchema = resolvedSchema,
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
        period: DashboardPeriod,
    ): DashboardSummary {
        val todayStart = DateFormatter.startOfDayUtc(System.currentTimeMillis())
        val periodStart = when (period) {
            DashboardPeriod.TODAY -> todayStart
            DashboardPeriod.WEEK -> DateFormatter.daysAgoStart(6)
            DashboardPeriod.MONTH -> DateFormatter.daysAgoStart(29)
        }
        val activeSales = sales.filter { it.status != SaleStatus.REFUNDED && it.status != SaleStatus.CANCELLED }

        val todaySales = activeSales.filter { it.createdAtUtc >= todayStart }
        val todaySaleIds = todaySales.map { it.id }.toSet()
        val todayRevenue = todaySales.sumOf { it.totalMinor }
        val todayCogs = lineItems.filter { it.saleId in todaySaleIds }.sumOf { it.unitCostMinor * it.quantity }
        val todayExpenses = expenses.filter { it.expenseDateUtc >= todayStart }.sumOf { it.amountMinor }

        val periodSales = activeSales.filter { it.createdAtUtc >= periodStart }
        val periodSaleIds = periodSales.map { it.id }.toSet()
        val periodRevenue = periodSales.sumOf { it.totalMinor }
        val periodCogs = lineItems.filter { it.saleId in periodSaleIds }.sumOf { it.unitCostMinor * it.quantity }
        val periodExpenses = expenses.filter { it.expenseDateUtc >= periodStart }.sumOf { it.amountMinor }

        val outstanding = activeSales.sumOf { (it.totalMinor - it.paidMinor).coerceAtLeast(0L) }
        val activeProducts = products.filter { !it.isArchived && !it.isService }
        val lowStock = activeProducts.count { it.stockQty <= it.lowStockThreshold }
        val valuation = activeProducts.sumOf { it.stockQty.coerceAtLeast(0).toLong() * it.costMinor }
        return DashboardSummary(
            todayRevenueMinor = todayRevenue,
            todaySalesCount = todaySales.size,
            todayExpensesMinor = todayExpenses,
            todayEstimatedProfitMinor = todayRevenue - todayCogs - todayExpenses,
            periodRevenueMinor = periodRevenue,
            periodSalesCount = periodSales.size,
            periodExpensesMinor = periodExpenses,
            periodEstimatedProfitMinor = periodRevenue - periodCogs - periodExpenses,
            totalOutstandingMinor = outstanding,
            lowStockCount = lowStock,
            inventoryValuationMinor = valuation,
        )
    }

    fun setDashboardPeriod(period: DashboardPeriod) {
        _ui.update { state ->
            state.copy(
                dashboardPeriod = period,
                dashboard = computeDashboard(
                    sales = state.sales,
                    lineItems = state.saleLineItems,
                    expenses = state.expenses,
                    products = state.products,
                    period = period,
                ),
            )
        }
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
        if (screen == MoreSubScreen.Dashboard) {
            dashboardReturnToHome = false
        }
        _ui.update { it.copy(currentTab = MainTab.MORE, moreSubScreen = screen) }
    }

    fun openSalesDashboard(fromHome: Boolean) {
        dashboardReturnToHome = fromHome
        _ui.update { it.copy(currentTab = MainTab.MORE, moreSubScreen = MoreSubScreen.Dashboard) }
    }

    fun closeSalesDashboard() {
        if (dashboardReturnToHome) {
            dashboardReturnToHome = false
            _ui.update { it.copy(currentTab = MainTab.HOME, moreSubScreen = MoreSubScreen.Hub) }
        } else {
            _ui.update { it.copy(currentTab = MainTab.MORE, moreSubScreen = MoreSubScreen.Hub) }
        }
    }

    fun openRecordSale(open: Boolean) {
        _ui.update { it.copy(showRecordSaleSheet = open) }
    }

    // --- Authentication & Verification ---
    fun navigateAuthRoute(route: AuthUiRoute) {
        if (route is AuthUiRoute.SignIn || route is AuthUiRoute.SignUp) {
            if (_ui.value.authRoute is AuthUiRoute.ResetPassword) {
                sessionStore.clearPendingRecovery()
            }
            if (_ui.value.authRoute is AuthUiRoute.AcceptPolicies) {
                pendingGoogleSession = null
            }
        }
        _ui.update {
            it.copy(
                authRoute = route,
                prefillSignInEmail = if (route is AuthUiRoute.SignIn) it.prefillSignInEmail else null,
                errorMessage = null,
                statusMessage = null,
            )
        }
    }

    fun registerAccount(
        displayName: String,
        email: String,
        phone: String,
        password: String,
        confirmPassword: String,
        workspaceName: String,
        businessType: String,
        baseCurrency: String,
        seedSampleData: Boolean,
        acceptedTerms: Boolean,
        acceptedPrivacy: Boolean,
    ) {
        if (!acceptedTerms || !acceptedPrivacy) {
            _ui.update {
                it.copy(
                    errorMessage = "Please accept both the Terms and Conditions and the Privacy Policy to create an account.",
                    statusMessage = null,
                )
            }
            return
        }
        val validationError = AuthValidation.validateRegistration(
            displayName = displayName,
            email = email,
            password = password,
            confirmPassword = confirmPassword,
            workspaceName = workspaceName,
        )
        if (validationError != null) {
            _ui.update { it.copy(errorMessage = validationError, statusMessage = null) }
            return
        }
        if (!supabaseOAuth.isConfigured()) {
            _ui.update {
                it.copy(
                    errorMessage = "Account registration is temporarily unavailable. Please try again later."
                )
            }
            return
        }

        val cleanEmail = AuthValidation.normalizeEmail(email)
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }

            // 1. Check if this email already has a registered local account on this device.
            val existingLocal = repo.getAccountByEmail(cleanEmail)
            if (existingLocal != null) {
                redirectExistingAccountToSignIn(cleanEmail)
                return@launch
            }

            sessionStore.saveLegalConsent(
                LegalConsentRecord(
                    accountEmail = cleanEmail,
                    termsVersion = LegalPolicies.TERMS_VERSION,
                    privacyVersion = LegalPolicies.PRIVACY_VERSION,
                    acceptedAtUtc = System.currentTimeMillis(),
                    accepted = true,
                )
            )
            val draft = PendingWorkspaceDraft(
                displayName = displayName.trim(),
                email = cleanEmail,
                phone = phone.trim(),
                workspaceName = workspaceName.trim(),
                businessType = businessType.ifBlank { "Retail Shop" },
                baseCurrency = baseCurrency,
                seedSampleData = seedSampleData,
            )
            val pkce = supabaseOAuth.createPkcePair()
            sessionStore.pendingPkceVerifier = pkce.codeVerifier
            sessionStore.pendingOAuthState = pkce.state
            sessionStore.pendingAuthFlow = AuthFlowType.EMAIL_VERIFY.wireValue
            sessionStore.pendingVerificationEmail = cleanEmail
            sessionStore.pendingWorkspaceDraftJson = PendingDraftCodec.encode(draft)

            supabaseOAuth.signUpWithEmail(
                email = cleanEmail,
                password = password,
                displayName = displayName,
                phone = phone,
                codeChallenge = pkce.codeChallenge,
            ).fold(
                onSuccess = { outcome ->
                    when (outcome) {
                        is SignUpOutcome.VerificationRequired -> {
                            startResendCooldown()
                            _ui.update {
                                it.copy(
                                    isBusy = false,
                                    activeAccount = null,
                                    activeWorkspace = null,
                                    isEmailVerified = false,
                                    authSessionLabel = "Email verification pending",
                                    authRoute = AuthUiRoute.VerificationPending(outcome.email),
                                    statusMessage = outcome.message,
                                )
                            }
                        }
                        is SignUpOutcome.VerifiedSession -> {
                            // Only reached if Supabase explicitly returned email_confirmed_at / confirmed_at.
                            sessionStore.clearPendingOAuth()
                            completeVerifiedEmailLogin(outcome.session, draft, showSuccessScreen = true)
                        }
                    }
                },
                onFailure = { e ->
                    sessionStore.clearPendingOAuth()
                    if (e is AccountAlreadyExistsException) {
                        sessionStore.clearPendingVerification()
                        redirectExistingAccountToSignIn(e.email.ifBlank { cleanEmail }, e.message)
                    } else {
                        _ui.update {
                            it.copy(
                                isBusy = false,
                                errorMessage = e.message ?: "Unable to create account.",
                            )
                        }
                    }
                }
            )
        }
    }

    private fun redirectExistingAccountToSignIn(
        email: String,
        customMessage: String? = null,
    ) {
        val message = customMessage
            ?: "An account with $email is already registered. We redirected you to Sign In — enter your password, continue with Google, or reset your password."
        _ui.update {
            it.copy(
                isBusy = false,
                authRoute = AuthUiRoute.SignIn,
                prefillSignInEmail = email,
                errorMessage = null,
                statusMessage = message,
            )
        }
    }

    fun signIn(email: String, password: String) {
        val cleanEmail = AuthValidation.normalizeEmail(email)
        if (!AuthValidation.isValidEmail(cleanEmail)) {
            _ui.update { it.copy(errorMessage = "Please enter a valid email address.", statusMessage = null) }
            return
        }
        if (password.isEmpty()) {
            _ui.update { it.copy(errorMessage = "Please enter your password.", statusMessage = null) }
            return
        }
        if (!supabaseOAuth.isConfigured()) {
            _ui.update {
                it.copy(
                    errorMessage = "Sign-in is temporarily unavailable. Please try again later."
                )
            }
            return
        }

        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            supabaseOAuth.signInWithEmail(cleanEmail, password).fold(
                onSuccess = { session ->
                    if (!session.emailVerified) {
                        lockUnverifiedAccount(session.email)
                        return@fold
                    }
                    sessionStore.clearPendingVerification()
                    completeVerifiedEmailLogin(session, draft = null, showSuccessScreen = false)
                },
                onFailure = { e ->
                    if (e is EmailNotVerifiedException) {
                        sessionStore.pendingVerificationEmail = e.email
                        sessionStore.isEmailVerified = false
                        _ui.update {
                            it.copy(
                                isBusy = false,
                                activeAccount = null,
                                activeWorkspace = null,
                                isEmailVerified = false,
                                authSessionLabel = "Email verification pending",
                                authRoute = AuthUiRoute.VerificationPending(e.email),
                                errorMessage = e.message,
                            )
                        }
                    } else {
                        _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Sign-in failed.") }
                    }
                }
            )
        }
    }

    fun resendVerificationEmail(email: String) {
        val cleanEmail = AuthValidation.normalizeEmail(email)
        if (!AuthValidation.isValidEmail(cleanEmail)) {
            _ui.update { it.copy(errorMessage = "Invalid email address.") }
            return
        }
        val remaining = AuthValidation.remainingCooldownSeconds(
            sessionStore.resendCooldownUntilMs,
            System.currentTimeMillis()
        )
        if (remaining > 0L) {
            _ui.update {
                it.copy(
                    resendCooldownSeconds = remaining.toInt(),
                    errorMessage = "Please wait ${remaining}s before requesting another verification email."
                )
            }
            startCooldownTickerIfNeeded()
            return
        }
        if (!supabaseOAuth.isConfigured()) {
            _ui.update { it.copy(errorMessage = "Email service is temporarily unavailable. Please try again later.") }
            return
        }

        val pkce = supabaseOAuth.createPkcePair()
        sessionStore.pendingPkceVerifier = pkce.codeVerifier
        sessionStore.pendingOAuthState = pkce.state
        sessionStore.pendingAuthFlow = AuthFlowType.EMAIL_VERIFY.wireValue
        sessionStore.pendingVerificationEmail = cleanEmail

        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            supabaseOAuth.resendVerificationEmail(cleanEmail).fold(
                onSuccess = {
                    startResendCooldown()
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "A fresh verification link was sent to $cleanEmail.",
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = e.message ?: "Could not resend verification email.",
                        )
                    }
                }
            )
        }
    }

    fun requestPasswordReset(email: String) {
        val cleanEmail = AuthValidation.normalizeEmail(email)
        if (!AuthValidation.isValidEmail(cleanEmail)) {
            _ui.update { it.copy(errorMessage = "Please enter a valid email address.", statusMessage = null) }
            return
        }
        if (!supabaseOAuth.isConfigured()) {
            _ui.update {
                it.copy(errorMessage = "Password reset is temporarily unavailable. Please try again later.")
            }
            return
        }

        val pkce = supabaseOAuth.createPkcePair()
        sessionStore.pendingPkceVerifier = pkce.codeVerifier
        sessionStore.pendingOAuthState = pkce.state
        sessionStore.pendingAuthFlow = AuthFlowType.PASSWORD_RECOVERY.wireValue

        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            supabaseOAuth.sendPasswordResetEmail(cleanEmail, pkce.codeChallenge).fold(
                onSuccess = {
                    startResendCooldown()
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            authRoute = AuthUiRoute.PasswordResetSent(cleanEmail),
                            statusMessage = "If an account exists for $cleanEmail, a reset link has been sent.",
                        )
                    }
                },
                onFailure = { e ->
                    sessionStore.clearPendingOAuth()
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = e.message ?: "Could not send password reset email.",
                        )
                    }
                }
            )
        }
    }

    fun submitNewPassword(newPassword: String, confirmPassword: String) {
        val err = AuthValidation.validatePassword(newPassword)
            ?: if (newPassword != confirmPassword) "Passwords do not match." else null
        if (err != null) {
            _ui.update { it.copy(errorMessage = err, statusMessage = null) }
            return
        }
        val recoveryToken = sessionStore.pendingRecoveryAccessToken
        if (recoveryToken.isNullOrBlank()) {
            _ui.update {
                it.copy(
                    errorMessage = "Your reset session expired. Please request a new password reset link.",
                    authRoute = AuthUiRoute.ForgotPassword(),
                )
            }
            return
        }

        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
            supabaseOAuth.updatePassword(recoveryToken, newPassword).fold(
                onSuccess = {
                    sessionStore.clearPendingRecovery()
                    supabaseOAuth.revokeSession(recoveryToken)
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            authRoute = AuthUiRoute.PasswordResetSuccess,
                            statusMessage = "Password updated. You can now sign in with your new password.",
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = e.message ?: "Could not update password. Request a new reset link.",
                        )
                    }
                }
            )
        }
    }

    fun continueAfterEmailVerification() {
        val ready = pendingVerifiedTransition
        pendingVerifiedTransition = null
        if (ready == null) {
            _ui.update { it.copy(authRoute = AuthUiRoute.SignIn) }
            return
        }
        val (acc, workspaces) = ready
        val ws = workspaces.firstOrNull()
        sessionStore.activeAccountId = acc.id
        sessionStore.activeWorkspaceId = ws?.id
        activeAccountId.value = acc.id
        activeWorkspaceId.value = ws?.id
        _ui.update {
            it.copy(
                hasExistingAccount = true,
                activeAccount = acc,
                workspaces = workspaces,
                activeWorkspace = ws,
                isEmailVerified = true,
                authSessionLabel = "Email verified — active session",
                currentTab = MainTab.HOME,
                statusMessage = "Welcome to VENDRA, ${acc.displayName}.",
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
                    sessionStore.authProvider = AuthProviderType.LOCAL_DEMO.wireValue
                    sessionStore.isEmailVerified = false
                    activeAccountId.value = acc.id
                    activeWorkspaceId.value = ws.id
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            hasExistingAccount = true,
                            activeAccount = acc,
                            activeWorkspace = ws,
                            authSessionLabel = "Sample workspace (demo data)",
                            currentTab = MainTab.HOME,
                            statusMessage = "Opened sample Harare retail workspace."
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message) }
                }
            )
        }
    }

    // --- Google Sign-In ---
    fun startGoogleSignIn(context: Context) {
        if (!supabaseOAuth.isConfigured()) {
            _ui.update {
                it.copy(
                    errorMessage = "Google Sign-In is temporarily unavailable. Please try again later."
                )
            }
            return
        }
        val req = supabaseOAuth.createGoogleSignInRequest()
        sessionStore.pendingPkceVerifier = req.codeVerifier
        sessionStore.pendingOAuthState = req.state
        sessionStore.pendingAuthFlow = AuthFlowType.GOOGLE.wireValue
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

    /**
     * Handles all Supabase Auth callbacks returning to `com.aistudio.vendra.bzklmq://auth/callback`:
     * Google OAuth, email verification links, and password recovery links.
     */
    fun handleOAuthCallback(uri: Uri) {
        if (!supabaseOAuth.isExpectedCallback(uri)) return
        val expectedState = sessionStore.pendingOAuthState
        val verifier = sessionStore.pendingPkceVerifier
        val pendingFlow = AuthFlowType.fromWire(sessionStore.pendingAuthFlow)

        val parsed = supabaseOAuth.parseAuthCallback(
            uri = uri,
            expectedState = expectedState,
            pendingFlow = pendingFlow,
            isAlreadyConsumed = sessionStore::isCallbackHashConsumed,
        )

        // Single-use PKCE state: clear immediately to prevent replay for non-duplicate callbacks.
        if (parsed !is AuthCallbackResult.Duplicate) {
            sessionStore.clearPendingOAuth()
        }

        when (parsed) {
            is AuthCallbackResult.Cancelled -> {
                _ui.update { it.copy(isBusy = false, showRevealSplash = false, errorMessage = parsed.message) }
            }
            is AuthCallbackResult.Expired -> {
                val pendingEmail = sessionStore.pendingVerificationEmail
                val nextRoute = when {
                    pendingFlow == AuthFlowType.PASSWORD_RECOVERY -> AuthUiRoute.ForgotPassword()
                    !pendingEmail.isNullOrBlank() -> AuthUiRoute.VerificationPending(pendingEmail)
                    else -> AuthUiRoute.SignIn
                }
                _ui.update {
                    it.copy(
                        isBusy = false,
                        showRevealSplash = false,
                        authRoute = nextRoute,
                        errorMessage = parsed.message,
                    )
                }
            }
            is AuthCallbackResult.Duplicate -> {
                _ui.update {
                    it.copy(
                        isBusy = false,
                        showRevealSplash = false,
                        errorMessage = parsed.message,
                    )
                }
            }
            is AuthCallbackResult.Invalid -> {
                _ui.update {
                    it.copy(
                        isBusy = false,
                        showRevealSplash = false,
                        errorMessage = parsed.message,
                    )
                }
            }
            is AuthCallbackResult.PkceCode -> {
                if (verifier.isNullOrBlank()) {
                    val hint = when (parsed.flowHint) {
                        AuthFlowType.PASSWORD_RECOVERY ->
                            "This reset link must be opened on the device where you requested it, or request a new reset email."
                        AuthFlowType.EMAIL_VERIFY ->
                            "This verification link expired or was opened from a different session. Tap Resend Verification Email."
                        else -> "Sign-in session expired. Please tap Continue with Google again."
                    }
                    _ui.update { it.copy(isBusy = false, showRevealSplash = false, errorMessage = hint) }
                    return
                }
                sessionStore.recordConsumedCallbackHash(parsed.fingerprint)
                viewModelScope.launch {
                    _ui.update { it.copy(isBusy = true, showRevealSplash = false, errorMessage = null) }
                    supabaseOAuth.exchangeCodeForSession(parsed.code, verifier).fold(
                        onSuccess = { session ->
                            routeVerifiedCallbackSession(session, parsed.flowHint ?: AuthFlowType.GOOGLE)
                        },
                        onFailure = { e ->
                            _ui.update {
                                it.copy(
                                    isBusy = false,
                                    errorMessage = e.message ?: "Link expired or invalid. Please try again."
                                )
                            }
                        }
                    )
                }
            }
            is AuthCallbackResult.TokenHash -> {
                sessionStore.recordConsumedCallbackHash(parsed.fingerprint)
                val targetFlow = if (parsed.type == "recovery") {
                    AuthFlowType.PASSWORD_RECOVERY
                } else {
                    AuthFlowType.EMAIL_VERIFY
                }
                viewModelScope.launch {
                    _ui.update { it.copy(isBusy = true, showRevealSplash = false, errorMessage = null) }
                    supabaseOAuth.verifyTokenHash(parsed.tokenHash, parsed.type).fold(
                        onSuccess = { session ->
                            routeVerifiedCallbackSession(session, targetFlow)
                        },
                        onFailure = { e ->
                            _ui.update {
                                it.copy(
                                    isBusy = false,
                                    errorMessage = e.message ?: "Verification link expired or invalid. Request a new email."
                                )
                            }
                        }
                    )
                }
            }
            is AuthCallbackResult.ImplicitTokens -> {
                sessionStore.recordConsumedCallbackHash(parsed.fingerprint)
                val targetFlow = if (parsed.type == "recovery") {
                    AuthFlowType.PASSWORD_RECOVERY
                } else {
                    AuthFlowType.EMAIL_VERIFY
                }
                viewModelScope.launch {
                    _ui.update { it.copy(isBusy = true, showRevealSplash = false, errorMessage = null) }
                    supabaseOAuth.fetchUserWithToken(
                        accessToken = parsed.accessToken,
                        refreshToken = parsed.refreshToken,
                        expiresInSec = parsed.expiresInSec,
                    ).fold(
                        onSuccess = { session ->
                            routeVerifiedCallbackSession(session, targetFlow)
                        },
                        onFailure = { e ->
                            _ui.update {
                                it.copy(
                                    isBusy = false,
                                    errorMessage = e.message ?: "Could not verify the link. Please request a new email."
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    private suspend fun routeVerifiedCallbackSession(session: SupabaseSession, flow: AuthFlowType) {
        when (flow) {
            AuthFlowType.PASSWORD_RECOVERY -> {
                // Keep recovery token encrypted in Keystore ONLY until user chooses a new password.
                sessionStore.pendingRecoveryAccessToken = session.accessToken
                sessionStore.supabaseUserEmail = session.email
                _ui.update {
                    it.copy(
                        isBusy = false,
                        activeAccount = null,
                        activeWorkspace = null,
                        authRoute = AuthUiRoute.ResetPassword(session.email),
                        statusMessage = "Identity confirmed. Set a new password for ${session.email}.",
                    )
                }
            }
            AuthFlowType.EMAIL_VERIFY -> {
                if (!session.emailVerified) {
                    lockUnverifiedAccount(session.email)
                    return
                }
                val draft = PendingDraftCodec.decode(sessionStore.pendingWorkspaceDraftJson)
                completeVerifiedEmailLogin(session, draft, showSuccessScreen = true)
            }
            AuthFlowType.GOOGLE -> {
                val existingLocal = repo.getAccountByEmail(session.email)
                if (existingLocal == null && !sessionStore.hasAcceptedLatestPolicies(session.email)) {
                    pendingGoogleSession = session
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            activeAccount = null,
                            activeWorkspace = null,
                            authRoute = AuthUiRoute.AcceptPolicies(
                                email = session.email,
                                displayName = session.displayName,
                            ),
                            statusMessage = null,
                            errorMessage = null,
                        )
                    }
                    return
                }
                completeGoogleLogin(session)
            }
        }
    }

    fun acceptPoliciesAndContinueGoogle(acceptedTerms: Boolean, acceptedPrivacy: Boolean) {
        if (!acceptedTerms || !acceptedPrivacy) {
            _ui.update {
                it.copy(errorMessage = "Please accept both the Terms and Conditions and the Privacy Policy to continue.")
            }
            return
        }
        val session = pendingGoogleSession
        if (session == null) {
            _ui.update {
                it.copy(
                    authRoute = AuthUiRoute.SignIn,
                    errorMessage = "Your sign-in session expired. Please tap Continue with Google again.",
                )
            }
            return
        }
        sessionStore.saveLegalConsent(
            LegalConsentRecord(
                accountEmail = session.email,
                termsVersion = LegalPolicies.TERMS_VERSION,
                privacyVersion = LegalPolicies.PRIVACY_VERSION,
                acceptedAtUtc = System.currentTimeMillis(),
                accepted = true,
            )
        )
        pendingGoogleSession = null
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            completeGoogleLogin(session)
        }
    }

    private suspend fun completeGoogleLogin(session: SupabaseSession) {
        persistVerifiedSession(session, AuthProviderType.GOOGLE)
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
                        authSessionLabel = "Signed in with Google — verified",
                        isEmailVerified = session.emailVerified,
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
                        errorMessage = e.message ?: "Could not open workspace for Google account."
                    )
                }
            }
        )
    }

    private suspend fun completeVerifiedEmailLogin(
        session: SupabaseSession,
        draft: PendingWorkspaceDraft?,
        showSuccessScreen: Boolean,
    ) {
        persistVerifiedSession(session, AuthProviderType.EMAIL)
        sessionStore.clearPendingVerification()
        repo.linkOrCreateVerifiedAccount(session.email, session.displayName, draft).fold(
            onSuccess = { (acc, workspaces) ->
                if (showSuccessScreen) {
                    pendingVerifiedTransition = acc to workspaces
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            hasExistingAccount = true,
                            isEmailVerified = true,
                            authSessionLabel = "Email verified",
                            authRoute = AuthUiRoute.VerificationSuccess(session.email),
                            statusMessage = "Email verified successfully.",
                        )
                    }
                } else {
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
                            workspaces = workspaces,
                            activeWorkspace = ws,
                            isEmailVerified = true,
                            authSessionLabel = "Email verified — active session",
                            currentTab = MainTab.HOME,
                        )
                    }
                }
            },
            onFailure = { e ->
                _ui.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = e.message ?: "Could not open local workspace.",
                    )
                }
            }
        )
    }

    private fun persistVerifiedSession(session: SupabaseSession, provider: AuthProviderType) {
        sessionStore.supabaseAccessToken = session.accessToken
        sessionStore.supabaseRefreshToken = session.refreshToken
        sessionStore.supabaseExpiresAtEpochSec = session.expiresAtEpochSec
        sessionStore.supabaseUserId = session.userId
        sessionStore.supabaseUserEmail = session.email
        sessionStore.authProvider = provider.wireValue
        sessionStore.isEmailVerified = session.emailVerified
    }

    private fun lockUnverifiedAccount(email: String) {
        sessionStore.clearSessionOnly()
        sessionStore.pendingVerificationEmail = email
        activeAccountId.value = null
        activeWorkspaceId.value = null
        _ui.update {
            it.copy(
                isBusy = false,
                activeAccount = null,
                activeWorkspace = null,
                isEmailVerified = false,
                authSessionLabel = "Email verification pending",
                authRoute = AuthUiRoute.VerificationPending(email),
                errorMessage = "Please verify your email address before accessing VENDRA.",
            )
        }
    }

    private fun startResendCooldown() {
        val untilMs = System.currentTimeMillis() + (AuthValidation.RESEND_COOLDOWN_SECONDS * 1000L)
        sessionStore.resendCooldownUntilMs = untilMs
        startCooldownTickerIfNeeded()
    }

    private fun startCooldownTickerIfNeeded() {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            while (true) {
                val rem = AuthValidation.remainingCooldownSeconds(
                    sessionStore.resendCooldownUntilMs,
                    System.currentTimeMillis()
                ).toInt()
                _ui.update { it.copy(resendCooldownSeconds = rem) }
                if (rem <= 0) break
                delay(1000L)
            }
        }
    }

    fun signOut() {
        // Best-effort remote session revocation; never deletes local business records.
        val tokenToRevoke = sessionStore.supabaseAccessToken
        pendingVerifiedTransition = null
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
                isEmailVerified = false,
                authSessionLabel = "Signed out",
                authRoute = AuthUiRoute.SignIn,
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

    /**
     * Permanently deletes the signed-in account and all of its workspaces/business records from
     * the local Room database, removes stored consent/session state, and attempts self-service
     * cloud account removal via Supabase RPC (`delete_own_account`) when signed in remotely.
     */
    fun deleteCurrentAccount() {
        val account = _ui.value.activeAccount ?: return
        val accountId = account.id
        val accountEmail = account.email
        val accessToken = sessionStore.supabaseAccessToken
        val provider = AuthProviderType.fromWire(sessionStore.authProvider)
        val isDemoAccount = provider == AuthProviderType.LOCAL_DEMO

        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }

            val remoteOutcome: RemoteAccountDeleteResult? = if (!isDemoAccount && !accessToken.isNullOrBlank()) {
                val res = supabaseOAuth.deleteOwnAccount(accessToken)
                if (res !is RemoteAccountDeleteResult.Deleted) {
                    supabaseOAuth.revokeSession(accessToken)
                }
                res
            } else {
                null
            }

            val deleteResult = repo.deleteAccountCompletely(accountId)
            deleteResult.fold(
                onSuccess = { imagePaths ->
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val baseDir = getApplication<Application>().filesDir.canonicalFile
                        val prefix = baseDir.path + java.io.File.separator
                        imagePaths.forEach { rawPath ->
                            runCatching {
                                val target = java.io.File(rawPath).canonicalFile
                                if (target.path.startsWith(prefix) && target.isFile) {
                                    target.delete()
                                }
                            }
                        }
                    }

                    pendingVerifiedTransition = null
                    pendingGoogleSession = null
                    sessionStore.removeLegalConsent(accountEmail)
                    sessionStore.clearPendingOAuth()
                    sessionStore.clearPendingVerification()
                    sessionStore.clearPendingRecovery()
                    sessionStore.clearSessionOnly()
                    val remainingAccounts = repo.hasAnyAccount()
                    activeAccountId.value = null
                    activeWorkspaceId.value = null

                    val message = when (remoteOutcome) {
                        is RemoteAccountDeleteResult.Deleted, null ->
                            "Your account ($accountEmail) and all of its data have been permanently deleted. To use VENDRA again with this email, create a new account."
                        is RemoteAccountDeleteResult.EndpointUnavailable ->
                            "Your account ($accountEmail) and all data on this device have been permanently deleted. To also remove the cloud login in Supabase, run supabase/delete_own_account.sql in your Supabase SQL Editor."
                        is RemoteAccountDeleteResult.Failed ->
                            "Your account ($accountEmail) and all data on this device were permanently deleted, but cloud deletion could not be completed: ${remoteOutcome.message}"
                    }

                    _ui.update {
                        it.copy(
                            isBusy = false,
                            hasExistingAccount = remainingAccounts,
                            activeAccount = null,
                            activeWorkspace = null,
                            isEmailVerified = false,
                            authSessionLabel = "Signed out",
                            authRoute = AuthUiRoute.SignUp,
                            prefillSignInEmail = null,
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
                            inventoryTemplates = emptyList(),
                            scannedReceipts = emptyList(),
                            selectedSaleId = null,
                            selectedSaleLines = emptyList(),
                            selectedSalePayments = emptyList(),
                            dashboard = DashboardSummary(),
                            currentTab = MainTab.HOME,
                            moreSubScreen = MoreSubScreen.Hub,
                            statusMessage = message,
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = e.message ?: "Could not delete account from local database.",
                        )
                    }
                },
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
    fun recordSaleWithPercentDiscounts(
        customer: CustomerEntity?,
        items: List<CartItemDraft>,
        orderDiscountPercentBps: Int,
        payments: List<PaymentAllocationDraft>,
        notes: String,
        onSaved: (SaleEntity) -> Unit = {},
    ) {
        val ws = _ui.value.activeWorkspace ?: return
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            repo.recordSaleWithPercentDiscounts(ws, customer, items, orderDiscountPercentBps, payments, notes).fold(
                onSuccess = { sale ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            showRecordSaleSheet = false,
                            statusMessage = "Saved receipt ${sale.receiptNumber}."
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
                            statusMessage = "Saved receipt ${sale.receiptNumber}."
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

    fun importFromPreview(
        preview: ImportPreviewResult,
        skipDuplicates: Boolean,
        onDone: (Int) -> Unit = {},
    ) {
        val ws = _ui.value.activeWorkspace ?: return
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            repo.importFromPreview(ws, preview, skipDuplicates).fold(
                onSuccess = { count ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Imported $count record${if (count == 1) "" else "s"} into ${ws.name}."
                        )
                    }
                    onDone(count)
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Import failed.") }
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

    fun showStatus(message: String) {
        _ui.update { it.copy(statusMessage = message) }
    }

    // --- CameraX, OCR Receipt Scanner & Inventory Camera Batch ---
    fun openCameraScanner(mode: CameraMode, barcodeOnly: Boolean = false) {
        _ui.update {
            it.copy(
                currentTab = MainTab.MORE,
                moreSubScreen = MoreSubScreen.CameraScanner,
                cameraInitialMode = mode,
                cameraBarcodeOnly = barcodeOnly,
            )
        }
    }

    fun onReceiptScanned(parsed: ParsedReceipt, imagePath: String) {
        _ui.update {
            it.copy(
                pendingReceiptParsed = parsed,
                pendingReceiptImagePath = imagePath,
                currentTab = MainTab.MORE,
                moreSubScreen = MoreSubScreen.ReceiptReview,
            )
        }
    }

    fun onProductPhotoCaptured(imagePath: String, detectedBarcode: String) {
        _ui.update { state ->
            val updated = state.batchProductDrafts + BatchProductDraft(
                imagePath = imagePath,
                barcode = detectedBarcode,
            )
            state.copy(
                batchProductDrafts = updated,
                currentTab = MainTab.MORE,
                moreSubScreen = MoreSubScreen.InventoryCameraBatch,
            )
        }
    }

    fun onBarcodePicked(barcode: String) {
        _ui.update {
            it.copy(
                pendingScannedBarcode = barcode,
                currentTab = MainTab.INVENTORY,
                moreSubScreen = MoreSubScreen.Hub,
            )
        }
    }

    fun consumeScannedBarcode() {
        _ui.update { it.copy(pendingScannedBarcode = null) }
    }

    fun saveScannedReceipt(
        classification: String,
        merchantName: String,
        receiptNumber: String,
        transactionDateUtc: Long,
        paymentMethod: String,
        items: List<ParsedReceiptLine>,
        subtotalMinor: Long,
        discountMinor: Long,
        taxMinor: Long,
        totalMinor: Long,
        imagePath: String,
        rawOcrText: String,
        addStockForPurchase: Boolean,
    ) {
        val ws = _ui.value.activeWorkspace ?: return
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            repo.saveScannedReceipt(
                workspace = ws,
                classification = classification,
                merchantName = merchantName,
                receiptNumber = receiptNumber,
                transactionDateUtc = transactionDateUtc,
                paymentMethod = paymentMethod,
                items = items,
                subtotalMinor = subtotalMinor,
                discountMinor = discountMinor,
                taxMinor = taxMinor,
                totalMinor = totalMinor,
                imagePath = imagePath,
                rawOcrText = rawOcrText,
                addStockForPurchase = addStockForPurchase,
            ).fold(
                onSuccess = {
                    val label = ReceiptClassification.label(classification)
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            pendingReceiptParsed = null,
                            pendingReceiptImagePath = "",
                            currentTab = if (classification == ReceiptClassification.SALE) MainTab.SALES else MainTab.HOME,
                            moreSubScreen = MoreSubScreen.Hub,
                            statusMessage = "$label saved locally.",
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Could not save scanned receipt.") }
                }
            )
        }
    }

    fun saveProductBatch(products: List<ProductEntity>) {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null) }
            repo.saveProductBatch(products).fold(
                onSuccess = { count ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            batchProductDrafts = emptyList(),
                            currentTab = MainTab.INVENTORY,
                            moreSubScreen = MoreSubScreen.Hub,
                            statusMessage = "Saved $count product${if (count == 1) "" else "s"} to inventory.",
                        )
                    }
                },
                onFailure = { e ->
                    _ui.update { it.copy(isBusy = false, errorMessage = e.message ?: "Could not save products.") }
                }
            )
        }
    }

    suspend fun checkProductHistory(productId: String): ProductHistoryInfo {
        val (salesCount, movCount) = repo.getProductHistoryCounts(productId)
        return ProductHistoryInfo(salesCount, movCount)
    }

    fun deleteProductSafely(productId: String) {
        viewModelScope.launch {
            runCatching { repo.deleteProductSafely(productId) }.fold(
                onSuccess = { _ui.update { it.copy(statusMessage = "Product deleted.") } },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message ?: "Could not delete product.") } }
            )
        }
    }

    fun saveInventoryTemplate(schema: InventoryTemplateSchema) {
        val wsId = _ui.value.activeWorkspace?.id ?: return
        viewModelScope.launch {
            runCatching { repo.saveInventoryTemplate(wsId, schema, makeDefault = true) }.fold(
                onSuccess = {
                    _ui.update {
                        it.copy(
                            activeTemplateSchema = schema,
                            currentTab = MainTab.INVENTORY,
                            moreSubScreen = MoreSubScreen.Hub,
                            statusMessage = "Saved inventory template: ${schema.name}.",
                        )
                    }
                },
                onFailure = { e -> _ui.update { it.copy(errorMessage = e.message ?: "Could not save template.") } }
            )
        }
    }

    fun confirmMappedImport(
        destination: ImportDestination,
        rows: List<MappedImportRow>,
        skipDuplicates: Boolean,
        sourceFileName: String,
    ) {
        val ws = _ui.value.activeWorkspace ?: return
        importJob?.cancel()
        importJob = viewModelScope.launch {
            _ui.update { it.copy(importProgress = ImportProgressState(0, rows.size, isRunning = true), errorMessage = null) }
            try {
                repo.importMappedRows(
                    workspace = ws,
                    destination = destination,
                    rows = rows,
                    skipDuplicates = skipDuplicates,
                    sourceFileName = sourceFileName,
                    onProgress = { done, total ->
                        _ui.update { it.copy(importProgress = ImportProgressState(done, total, isRunning = true)) }
                    },
                ).fold(
                    onSuccess = { count ->
                        val nextTab = when (destination) {
                            ImportDestination.PRODUCTS -> MainTab.INVENTORY
                            ImportDestination.CUSTOMERS, ImportDestination.SUPPLIERS -> MainTab.CUSTOMERS
                            else -> MainTab.HOME
                        }
                        _ui.update {
                            it.copy(
                                importProgress = ImportProgressState(),
                                currentTab = nextTab,
                                moreSubScreen = MoreSubScreen.Hub,
                                statusMessage = "Imported $count item${if (count == 1) "" else "s"} from $sourceFileName.",
                            )
                        }
                    },
                    onFailure = { e ->
                        _ui.update {
                            it.copy(
                                importProgress = ImportProgressState(),
                                errorMessage = e.message ?: "Import failed.",
                            )
                        }
                    }
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
                _ui.update {
                    it.copy(
                        importProgress = ImportProgressState(),
                        statusMessage = "Import cancelled safely — no partial changes were saved.",
                    )
                }
            }
        }
    }

    fun cancelMappedImport() {
        importJob?.cancel()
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
        val inventoryTemplates: List<InventoryTemplateEntity>,
        val scannedReceipts: List<ScannedReceiptEntity>,
    )
}
