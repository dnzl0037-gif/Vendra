package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.TrendGranularity
import com.example.ui.DashboardPeriod
import com.example.ui.MainTab
import com.example.ui.MoreSubScreen
import com.example.ui.VendraViewModel
import com.example.ui.components.VendraRevealSplash
import com.example.ui.screens.*
import com.example.ui.theme.VendraTheme

class MainActivity : ComponentActivity() {
    private val vm: VendraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        intent?.data?.let { vm.handleOAuthCallback(it) }

        setContent {
            val ui by vm.uiState.collectAsStateWithLifecycle()

            VendraTheme(themeMode = ui.themeMode) {
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(ui.statusMessage, ui.errorMessage) {
                    val msg = ui.errorMessage ?: ui.statusMessage
                    if (msg != null && ui.activeAccount != null) {
                        snackbarHostState.showSnackbar(msg)
                        vm.clearBannerMessages()
                    }
                }

                when {
                    ui.showRevealSplash -> {
                        VendraRevealSplash(onFinished = vm::finishRevealSplash)
                    }
                    ui.activeAccount == null || ui.activeWorkspace == null -> {
                        AuthScreen(
                            ui = ui,
                            onGoogleSignIn = { vm.startGoogleSignIn(this@MainActivity) },
                            onSignIn = vm::signIn,
                            onRegister = vm::registerAccount,
                            onAcceptPoliciesGoogle = vm::acceptPoliciesAndContinueGoogle,
                            onResendVerification = vm::resendVerificationEmail,
                            onContinueAfterVerification = vm::continueAfterEmailVerification,
                            onRequestPasswordReset = vm::requestPasswordReset,
                            onSubmitNewPassword = vm::submitNewPassword,
                            onNavigateRoute = vm::navigateAuthRoute,
                            onLaunchDemo = vm::launchSampleWorkspace,
                            onClearError = vm::clearBannerMessages,
                        )
                    }
                    else -> {
                        val showBottomBar = ui.currentTab != MainTab.MORE || ui.moreSubScreen == MoreSubScreen.Hub
                        val showRecordSaleFab = ui.currentTab == MainTab.HOME || ui.currentTab == MainTab.SALES

                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            containerColor = MaterialTheme.colorScheme.background,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            floatingActionButton = {
                                if (showRecordSaleFab) {
                                    ExtendedFloatingActionButton(
                                        onClick = { vm.openRecordSale(true) },
                                        icon = { Icon(Icons.Rounded.PointOfSale, contentDescription = null) },
                                        text = { Text("Record Sale") },
                                        shape = RoundedCornerShape(16.dp),
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.testTag("fab_record_sale"),
                                    )
                                }
                            },
                            bottomBar = {
                                if (showBottomBar) {
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        tonalElevation = 0.dp,
                                    ) {
                                        MainTab.entries.forEach { tab ->
                                            val selected = ui.currentTab == tab
                                            val icon = when (tab) {
                                                MainTab.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
                                                MainTab.SALES -> if (selected) Icons.AutoMirrored.Rounded.ReceiptLong else Icons.AutoMirrored.Outlined.ReceiptLong
                                                MainTab.INVENTORY -> if (selected) Icons.Rounded.Inventory2 else Icons.Outlined.Inventory2
                                                MainTab.CUSTOMERS -> if (selected) Icons.Rounded.People else Icons.Outlined.People
                                                MainTab.MORE -> if (selected) Icons.Rounded.GridView else Icons.Outlined.GridView
                                            }
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = { vm.selectTab(tab) },
                                                icon = { Icon(icon, contentDescription = tab.label) },
                                                label = { Text(tab.label, maxLines = 1) },
                                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                                            )
                                        }
                                    }
                                }
                            },
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                AnimatedContent(
                                    targetState = ui.currentTab to ui.moreSubScreen,
                                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                                    label = "vendra_main_content",
                                ) { (tab, moreSub) ->
                                    when (tab) {
                                        MainTab.HOME -> HomeScreen(
                                            ui = ui,
                                            onSwitchWorkspace = vm::switchWorkspace,
                                            onSelectPeriod = vm::setDashboardPeriod,
                                            onOpenRecordSale = { vm.openRecordSale(true) },
                                            onOpenSale = vm::openSaleDetail,
                                            onNavigateMore = vm::openMoreSubScreen,
                                            onOpenActivity = { vm.selectTab(MainTab.SALES) },
                                            onOpenInventoryTab = { vm.selectTab(MainTab.INVENTORY) },
                                            onOpenDashboard = { vm.openSalesDashboard(fromHome = true) },
                                        )
                                        MainTab.SALES -> ActivityScreen(
                                            ui = ui,
                                            onOpenSale = vm::openSaleDetail,
                                            onOpenRecordSale = { vm.openRecordSale(true) },
                                        )
                                        MainTab.INVENTORY -> InventoryManagerScreen(
                                            ui = ui,
                                            activeTemplate = ui.activeTemplateSchema,
                                            showBackButton = false,
                                            pendingScannedBarcode = ui.pendingScannedBarcode,
                                            onConsumeScannedBarcode = vm::consumeScannedBarcode,
                                            onBack = { vm.selectTab(MainTab.HOME) },
                                            onOpenCameraBatch = { vm.openCameraScanner(CameraMode.INVENTORY) },
                                            onOpenBarcodeScan = { vm.openCameraScanner(CameraMode.INVENTORY, barcodeOnly = true) },
                                            onOpenDesigner = { vm.openMoreSubScreen(MoreSubScreen.InventoryDesigner) },
                                            onOpenImport = { vm.openMoreSubScreen(MoreSubScreen.FileImport) },
                                            onSaveProduct = vm::saveProduct,
                                            onToggleArchive = vm::setProductArchived,
                                            onDeleteProduct = vm::deleteProductSafely,
                                            onCheckProductHistory = vm::checkProductHistory,
                                            onAdjustStock = vm::adjustStock,
                                            onStatus = vm::showStatus,
                                        )
                                        MainTab.CUSTOMERS -> PeopleScreen(
                                            ui = ui,
                                            onSaveCustomer = vm::saveCustomer,
                                            onSaveSupplier = vm::saveSupplier,
                                            onSaveStaff = vm::saveStaff,
                                            onOpenSale = vm::openSaleDetail,
                                        )
                                        MainTab.MORE -> when (moreSub) {
                                            MoreSubScreen.Hub -> MoreHubScreen(
                                                ui = ui,
                                                onNavigate = { target ->
                                                    if (target == MoreSubScreen.Dashboard) {
                                                        vm.openSalesDashboard(fromHome = false)
                                                    } else {
                                                        vm.openMoreSubScreen(target)
                                                    }
                                                },
                                                onSignOut = vm::signOut,
                                                onDeleteAccount = vm::deleteCurrentAccount,
                                            )
                                            MoreSubScreen.Dashboard -> SalesDashboardScreen(
                                                ui = ui,
                                                initialGranularity = when (ui.dashboardPeriod) {
                                                    DashboardPeriod.TODAY -> TrendGranularity.DAILY
                                                    DashboardPeriod.WEEK -> TrendGranularity.WEEKLY
                                                    DashboardPeriod.MONTH -> TrendGranularity.MONTHLY
                                                },
                                                onBack = vm::closeSalesDashboard,
                                                onOpenReports = { vm.openMoreSubScreen(MoreSubScreen.Reports) },
                                            )
                                            MoreSubScreen.Reports -> ReportsScreen(
                                                ui = ui,
                                                onExportSalesCsv = vm::exportSalesCsv,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                            )
                                            MoreSubScreen.Insights -> InsightsScreen(
                                                ui = ui,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                            )
                                            MoreSubScreen.FileImport -> FileImportScreen(
                                                ui = ui,
                                                progress = ui.importProgress,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onSendImageToReceiptScanner = vm::onReceiptScanned,
                                                onSendImageToInventoryCamera = vm::onProductPhotoCaptured,
                                                onConfirmMappedImport = vm::confirmMappedImport,
                                                onCancelImport = vm::cancelMappedImport,
                                            )
                                            MoreSubScreen.Products -> ProductsScreen(
                                                ui = ui,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onSaveProduct = vm::saveProduct,
                                                onToggleArchive = vm::setProductArchived,
                                            )
                                            MoreSubScreen.Inventory -> InventoryManagerScreen(
                                                ui = ui,
                                                activeTemplate = ui.activeTemplateSchema,
                                                showBackButton = true,
                                                pendingScannedBarcode = ui.pendingScannedBarcode,
                                                onConsumeScannedBarcode = vm::consumeScannedBarcode,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onOpenCameraBatch = { vm.openCameraScanner(CameraMode.INVENTORY) },
                                                onOpenBarcodeScan = { vm.openCameraScanner(CameraMode.INVENTORY, barcodeOnly = true) },
                                                onOpenDesigner = { vm.openMoreSubScreen(MoreSubScreen.InventoryDesigner) },
                                                onOpenImport = { vm.openMoreSubScreen(MoreSubScreen.FileImport) },
                                                onSaveProduct = vm::saveProduct,
                                                onToggleArchive = vm::setProductArchived,
                                                onDeleteProduct = vm::deleteProductSafely,
                                                onCheckProductHistory = vm::checkProductHistory,
                                                onAdjustStock = vm::adjustStock,
                                                onStatus = vm::showStatus,
                                            )
                                            MoreSubScreen.InventoryDesigner -> CustomInventoryDesignerScreen(
                                                activeSchema = ui.activeTemplateSchema,
                                                savedTemplateNames = ui.inventoryTemplates.map { it.name },
                                                onBack = { vm.selectTab(MainTab.INVENTORY) },
                                                onSaveTemplate = vm::saveInventoryTemplate,
                                            )
                                            MoreSubScreen.CameraScanner -> CameraScannerScreen(
                                                initialMode = ui.cameraInitialMode,
                                                barcodeOnlyMode = ui.cameraBarcodeOnly,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onReceiptScanned = vm::onReceiptScanned,
                                                onProductPhotoCaptured = vm::onProductPhotoCaptured,
                                                onBarcodePicked = vm::onBarcodePicked,
                                            )
                                            MoreSubScreen.ReceiptReview -> {
                                                val parsed = ui.pendingReceiptParsed
                                                val activeWs = ui.activeWorkspace
                                                if (parsed != null && activeWs != null) {
                                                    ReceiptReviewScreen(
                                                        currency = activeWs.baseCurrency,
                                                        parsed = parsed,
                                                        imagePath = ui.pendingReceiptImagePath,
                                                        isBusy = ui.isBusy,
                                                        onBack = { vm.openCameraScanner(CameraMode.RECEIPT) },
                                                        onRescan = { vm.openCameraScanner(CameraMode.RECEIPT) },
                                                        onSave = vm::saveScannedReceipt,
                                                    )
                                                } else {
                                                    CameraScannerScreen(
                                                        initialMode = CameraMode.RECEIPT,
                                                        onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                        onReceiptScanned = vm::onReceiptScanned,
                                                        onProductPhotoCaptured = vm::onProductPhotoCaptured,
                                                    )
                                                }
                                            }
                                            MoreSubScreen.InventoryCameraBatch -> InventoryCameraBatchScreen(
                                                ui = ui,
                                                initialDrafts = ui.batchProductDrafts,
                                                onBack = { vm.selectTab(MainTab.INVENTORY) },
                                                onCaptureAnother = { vm.openCameraScanner(CameraMode.INVENTORY) },
                                                onSaveBatch = vm::saveProductBatch,
                                            )
                                            MoreSubScreen.Invoices -> InvoicesScreen(
                                                ui = ui,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onCreate = vm::createInvoiceOrQuote,
                                                onConvertQuote = vm::convertQuoteToInvoice,
                                                onMarkPaid = vm::markInvoicePaid,
                                                onSharePdf = vm::loadInvoiceLinesAndSharePdf,
                                            )
                                            MoreSubScreen.Expenses -> ExpensesScreen(
                                                ui = ui,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onSaveExpense = vm::saveExpense,
                                                onDeleteExpense = vm::deleteExpense,
                                            )
                                            MoreSubScreen.Workspaces -> WorkspacesScreen(
                                                ui = ui,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onSwitch = vm::switchWorkspace,
                                                onCreate = vm::createWorkspace,
                                            )
                                            MoreSubScreen.Settings -> SettingsScreen(
                                                ui = ui,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onThemeChange = vm::setThemeMode,
                                                onSaveWorkspace = vm::updateWorkspace,
                                            )
                                            MoreSubScreen.Backup -> BackupScreen(
                                                ui = ui,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onExportBackup = vm::exportEncryptedBackup,
                                                onRestoreBackup = vm::restoreEncryptedBackup,
                                            )
                                            MoreSubScreen.Privacy -> PrivacyScreen(
                                                authSessionLabel = ui.authSessionLabel,
                                                accountEmail = ui.activeAccount?.email.orEmpty(),
                                                workspaceCount = ui.workspaces.size,
                                                isBusy = ui.isBusy,
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                                onOpenBackup = { vm.openMoreSubScreen(MoreSubScreen.Backup) },
                                                onDeleteAccount = vm::deleteCurrentAccount,
                                            )
                                            MoreSubScreen.Support -> SupportScreen(
                                                onBack = { vm.openMoreSubScreen(MoreSubScreen.Hub) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Record Sale Modal Sheet
                        if (ui.showRecordSaleSheet) {
                            RecordSaleSheet(
                                ui = ui,
                                onDismiss = { vm.openRecordSale(false) },
                                onSubmit = { customer, items, orderDiscountBps, payments, notes ->
                                    vm.recordSaleWithPercentDiscounts(customer, items, orderDiscountBps, payments, notes)
                                },
                            )
                        }

                        // Receipt / Payment Detail Modal Sheet
                        val selectedSale = ui.selectedSaleId?.let { id -> ui.sales.find { it.id == id } }
                        if (selectedSale != null) {
                            SaleDetailSheet(
                                ui = ui,
                                sale = selectedSale,
                                onDismiss = { vm.openSaleDetail(null) },
                                onAddPayment = vm::addPaymentToSale,
                                onRefund = vm::refundSale,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let { vm.handleOAuthCallback(it) }
    }
}
