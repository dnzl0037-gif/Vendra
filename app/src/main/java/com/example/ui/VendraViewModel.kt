package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.AuthCallbackResult
import com.example.auth.AuthFlowType
import com.example.auth.AuthProviderType
import com.example.auth.AuthValidation
import com.example.auth.EmailNotVerifiedException
import com.example.auth.PendingDraftCodec
import com.example.auth.PendingWorkspaceDraft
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
import com.example.export.DocumentExporter
import com.example.security.SecureSessionStore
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
    data class ForgotPassword(val prefillEmail: String = "") : AuthUiRoute()
    data class PasswordResetSent(val email: String) : AuthUiRoute()
    data class ResetPassword(val email: String) : AuthUiRoute()
    data object PasswordResetSuccess : AuthUiRoute()
}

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
    val authRoute: AuthUiRoute = AuthUiRoute.SignIn,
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
    private var pendingVerifiedTransition: Pair<AccountEntity, List<WorkspaceEntity>>? = null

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
                savedProvider == AuthProviderType.GOOGLE -> "Google OAuth (Supabase) — cached locally"
                savedProvider == AuthProviderType.EMAIL && sessionStore.isEmailVerified -> "Email verified (Supabase)"
                savedProvider == AuthProviderType.LOCAL_DEMO -> "Local Sample Workspace (synthetic demo)"
                sessionStore.hasSupabaseSession() -> "Supabase Auth — cached locally"
                else -> "Local Account Vault"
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
                                "Email verified (Supabase) — active session"
                            } else {
                                "Google OAuth (Supabase) — verified"
                            }
                            _ui.update { it.copy(authSessionLabel = label, isEmailVerified = fresh.emailVerified) }
                        }
                        .onFailure {
                            val label = if (savedProvider == AuthProviderType.EMAIL) {
                                "Email verified — offline / re-auth needed online"
                            } else {
                                "Google OAuth — offline / re-auth needed online"
                            }
                            _ui.update { it.copy(authSessionLabel = label) }
                        }
                } else {
                    val label = if (savedProvider == AuthProviderType.EMAIL) {
                        "Email verified (Supabase) — active session"
                    } else {
                        "Google OAuth (Supabase) — active session"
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

    // --- Authentication & Verification ---
    fun navigateAuthRoute(route: AuthUiRoute) {
        if (route is AuthUiRoute.SignIn || route is AuthUiRoute.SignUp) {
            if (_ui.value.authRoute is AuthUiRoute.ResetPassword) {
                sessionStore.clearPendingRecovery()
            }
        }
        _ui.update { it.copy(authRoute = route, errorMessage = null, statusMessage = null) }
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
    ) {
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
                    errorMessage = "Add your public SUPABASE_ANON_KEY in Secrets to enable email registration & verification."
                )
            }
            return
        }

        val cleanEmail = AuthValidation.normalizeEmail(email)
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

        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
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
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = e.message ?: "Unable to create account.",
                        )
                    }
                }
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
                    errorMessage = "Add your public SUPABASE_ANON_KEY in Secrets to enable email sign-in."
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
            _ui.update { it.copy(errorMessage = "Add your public SUPABASE_ANON_KEY in Secrets first.") }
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
                it.copy(errorMessage = "Add your public SUPABASE_ANON_KEY in Secrets to reset your password.")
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
                authSessionLabel = "Email verified (Supabase) — active session",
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
                            authSessionLabel = "Local Sample Workspace (synthetic demo)",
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
                                authSessionLabel = "Google OAuth (Supabase) — verified",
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
                                errorMessage = e.message ?: "Could not open local workspace for Google account."
                            )
                        }
                    }
                )
            }
        }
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
                            authSessionLabel = "Email verified (Supabase)",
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
                            authSessionLabel = "Email verified (Supabase) — active session",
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
