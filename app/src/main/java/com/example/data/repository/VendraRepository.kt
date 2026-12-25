package com.example.data.repository

import android.util.Base64
import androidx.room.withTransaction
import com.example.core.DateFormatter
import com.example.core.newId
import com.example.data.local.*
import com.example.security.CryptoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

data class CartItemDraft(
    val productId: String? = null,
    val name: String,
    val quantity: Int,
    val unitPriceMinor: Long,
    val unitCostMinor: Long = 0L,
    val isService: Boolean = false,
    val discountPercentBps: Int = 0,
)

data class PaymentAllocationDraft(
    val method: String,
    val amountMinor: Long,
    val reference: String = "",
    val note: String = "",
)

data class WorkspaceBackupData(
    val workspace: WorkspaceEntity,
    val products: List<ProductEntity>,
    val customers: List<CustomerEntity>,
    val suppliers: List<SupplierEntity>,
    val staff: List<StaffEntity>,
    val sales: List<SaleEntity>,
    val saleLineItems: List<SaleLineItemEntity>,
    val payments: List<PaymentEntity>,
    val inventoryMovements: List<InventoryMovementEntity>,
    val expenses: List<ExpenseEntity>,
    val invoices: List<InvoiceEntity>,
    val invoiceLineItems: List<InvoiceLineItemEntity>,
)

class VendraRepository(
    private val db: VendraDatabase,
) {
    private val dao = db.vendraDao()

    // Reactive streams
    fun observeWorkspaces(accountId: String): Flow<List<WorkspaceEntity>> = dao.observeWorkspaces(accountId)
    fun observeProducts(workspaceId: String): Flow<List<ProductEntity>> = dao.observeProducts(workspaceId)
    fun observeLowStockProducts(workspaceId: String): Flow<List<ProductEntity>> = dao.observeLowStockProducts(workspaceId)
    fun observeProductCategories(workspaceId: String): Flow<List<String>> = dao.observeProductCategories(workspaceId)
    fun observeProductsByCategory(workspaceId: String, category: String): Flow<List<ProductEntity>> =
        dao.observeProductsByCategory(workspaceId, category)
    fun observeCustomers(workspaceId: String): Flow<List<CustomerEntity>> = dao.observeCustomers(workspaceId)
    fun observeSuppliers(workspaceId: String): Flow<List<SupplierEntity>> = dao.observeSuppliers(workspaceId)
    fun observeStaff(workspaceId: String): Flow<List<StaffEntity>> = dao.observeStaff(workspaceId)
    fun observeSales(workspaceId: String): Flow<List<SaleEntity>> = dao.observeSales(workspaceId)
    fun observeSaleLineItems(workspaceId: String): Flow<List<SaleLineItemEntity>> = dao.observeAllSaleLineItems(workspaceId)
    fun observePayments(workspaceId: String): Flow<List<PaymentEntity>> = dao.observePayments(workspaceId)
    fun observeInventoryMovements(workspaceId: String): Flow<List<InventoryMovementEntity>> = dao.observeInventoryMovements(workspaceId)
    fun observeExpenses(workspaceId: String): Flow<List<ExpenseEntity>> = dao.observeExpenses(workspaceId)
    fun observeInvoices(workspaceId: String): Flow<List<InvoiceEntity>> = dao.observeInvoices(workspaceId)
    fun observeInventoryTemplates(workspaceId: String): Flow<List<InventoryTemplateEntity>> = dao.observeInventoryTemplates(workspaceId)
    fun observeScannedReceipts(workspaceId: String): Flow<List<ScannedReceiptEntity>> = dao.observeScannedReceipts(workspaceId)

    suspend fun getAccountById(id: String): AccountEntity? = dao.getAccountById(id)
    suspend fun getAccountByEmail(email: String): AccountEntity? = dao.getAccountByEmail(email.trim().lowercase())
    suspend fun getWorkspaceById(id: String): WorkspaceEntity? = dao.getWorkspaceById(id)
    suspend fun getSaleLineItems(saleId: String): List<SaleLineItemEntity> = dao.getSaleLineItems(saleId)
    suspend fun getPaymentsForSale(saleId: String): List<PaymentEntity> = dao.getPaymentsForSale(saleId)
    suspend fun getInvoiceLineItems(invoiceId: String): List<InvoiceLineItemEntity> = dao.getInvoiceLineItems(invoiceId)
    suspend fun hasAnyAccount(): Boolean = dao.countAccounts() > 0

    /**
     * Permanently removes an account and all of its workspaces/business records from Room SQLite.
     * Returns any stored local image file paths from deleted records so the caller can remove
     * orphaned files safely inside app-private storage.
     */
    suspend fun deleteAccountCompletely(accountId: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val workspaces = dao.getWorkspacesForAccount(accountId)
            val imagePaths = mutableListOf<String>()
            for (ws in workspaces) {
                dao.getProductsSnapshot(ws.id)
                    .mapNotNull { it.imagePath.takeIf { p -> p.isNotBlank() } }
                    .forEach { imagePaths.add(it) }
                dao.getScannedReceiptsSnapshot(ws.id)
                    .mapNotNull { it.imagePath.takeIf { p -> p.isNotBlank() } }
                    .forEach { imagePaths.add(it) }
            }
            dao.deleteAccountCompletely(accountId)
            imagePaths
        }
    }

    /**
     * Links a verified Supabase Google OAuth identity to an existing local account by email
     * (preserving 100% of existing local workspaces and business records), or creates a new
     * isolated local account + default workspace. Never stores OAuth tokens or passwords in SQLite.
     */
    suspend fun linkOrCreateOAuthAccount(
        email: String,
        displayName: String,
    ): Result<Pair<AccountEntity, List<WorkspaceEntity>>> =
        linkOrCreateVerifiedAccount(email = email, displayName = displayName, draft = null)

    /**
     * Links a verified Supabase identity (Google OAuth or confirmed email/password) to an existing
     * local account by email (preserving 100% of existing local workspaces and business records),
     * or creates a new isolated local account + workspace from the user's signup draft.
     */
    suspend fun linkOrCreateVerifiedAccount(
        email: String,
        displayName: String,
        draft: com.example.auth.PendingWorkspaceDraft? = null,
    ): Result<Pair<AccountEntity, List<WorkspaceEntity>>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanEmail = email.trim().lowercase()
            require(cleanEmail.contains("@")) { "Invalid account email." }
            val existing = dao.getAccountByEmail(cleanEmail)
            if (existing != null) {
                val existingWorkspaces = dao.getWorkspacesForAccount(existing.id)
                if (existingWorkspaces.isNotEmpty()) {
                    return@runCatching existing to existingWorkspaces
                }
                val wsName = draft?.workspaceName?.trim()?.takeIf { it.isNotBlank() }
                    ?: "${existing.displayName}'s Business"
                val baseCurrency = draft?.baseCurrency?.takeIf { it.isNotBlank() } ?: "USD"
                val now = System.currentTimeMillis()
                val defaultWs = WorkspaceEntity(
                    id = newId(),
                    accountId = existing.id,
                    name = wsName,
                    businessType = draft?.businessType?.ifBlank { "Retail Shop" } ?: "Retail Shop",
                    baseCurrency = baseCurrency,
                    secondaryCurrency = if (baseCurrency == "USD") "ZiG" else "USD",
                    exchangeRateMicros = 26_500_000L,
                    phone = draft?.phone?.trim().orEmpty().ifBlank { existing.phone },
                    createdAtUtc = now,
                )
                db.withTransaction {
                    dao.insertWorkspace(defaultWs)
                    dao.upsertStaff(
                        StaffEntity(
                            id = newId(),
                            workspaceId = defaultWs.id,
                            name = existing.displayName,
                            phone = defaultWs.phone,
                            role = StaffRole.OWNER,
                            isActive = true,
                            createdAtUtc = now,
                        )
                    )
                    if (draft?.seedSampleData == true) {
                        seedSampleWorkspaceInternal(defaultWs.id, baseCurrency, now)
                    }
                }
                return@runCatching existing to listOf(defaultWs)
            }

            // Create random unguessable local credential hash (account authenticates via Supabase Auth)
            val saltBytes = CryptoEngine.generateSalt()
            val randomSecret = Base64.encodeToString(CryptoEngine.randomBytes(32), Base64.NO_WRAP)
            val now = System.currentTimeMillis()
            val safeName = draft?.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: displayName.trim().ifBlank { cleanEmail.substringBefore("@") }
            val safePhone = draft?.phone?.trim().orEmpty()
            val baseCurrency = draft?.baseCurrency?.takeIf { it.isNotBlank() } ?: "USD"

            val account = AccountEntity(
                id = newId(),
                email = cleanEmail,
                displayName = safeName,
                phone = safePhone,
                passwordHash = CryptoEngine.hashPassword(randomSecret, saltBytes),
                passwordSalt = Base64.encodeToString(saltBytes, Base64.NO_WRAP),
                createdAtUtc = now,
            )
            val workspace = WorkspaceEntity(
                id = newId(),
                accountId = account.id,
                name = draft?.workspaceName?.trim()?.takeIf { it.isNotBlank() } ?: "$safeName's Business",
                businessType = draft?.businessType?.ifBlank { "Retail Shop" } ?: "Retail Shop",
                baseCurrency = baseCurrency,
                secondaryCurrency = if (baseCurrency == "USD") "ZiG" else "USD",
                exchangeRateMicros = 26_500_000L,
                phone = safePhone,
                createdAtUtc = now,
            )
            db.withTransaction {
                dao.insertAccount(account)
                dao.insertWorkspace(workspace)
                dao.upsertStaff(
                    StaffEntity(
                        id = newId(),
                        workspaceId = workspace.id,
                        name = safeName,
                        phone = safePhone,
                        role = StaffRole.OWNER,
                        isActive = true,
                        createdAtUtc = now,
                    )
                )
                if (draft?.seedSampleData == true) {
                    seedSampleWorkspaceInternal(workspace.id, baseCurrency, now)
                }
            }
            account to listOf(workspace)
        }
    }

    // --- Local Account Vault Authentication ---
    suspend fun registerAccount(
        displayName: String,
        email: String,
        phone: String,
        password: String,
        workspaceName: String,
        businessType: String,
        baseCurrency: String,
        seedSampleData: Boolean,
    ): Result<Pair<AccountEntity, WorkspaceEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanEmail = email.trim().lowercase()
            require(displayName.isNotBlank()) { "Please enter your full name." }
            require(cleanEmail.contains("@") && cleanEmail.contains(".")) { "Please enter a valid email address." }
            require(password.length >= 6) { "Password must be at least 6 characters." }
            require(workspaceName.isNotBlank()) { "Please enter a business workspace name." }

            if (dao.getAccountByEmail(cleanEmail) != null) {
                throw IllegalArgumentException("An account with this email already exists on this device.")
            }

            val saltBytes = CryptoEngine.generateSalt()
            val saltB64 = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
            val hashB64 = CryptoEngine.hashPassword(password, saltBytes)
            val now = System.currentTimeMillis()

            val account = AccountEntity(
                id = newId(),
                email = cleanEmail,
                displayName = displayName.trim(),
                phone = phone.trim(),
                passwordHash = hashB64,
                passwordSalt = saltB64,
                createdAtUtc = now,
            )
            val workspace = WorkspaceEntity(
                id = newId(),
                accountId = account.id,
                name = workspaceName.trim(),
                businessType = businessType.ifBlank { "Retail Shop" },
                baseCurrency = baseCurrency,
                secondaryCurrency = if (baseCurrency == "USD") "ZiG" else "USD",
                exchangeRateMicros = 26_500_000L,
                taxEnabled = false,
                taxLabel = "VAT",
                taxRateBasisPoints = 1500,
                phone = phone.trim(),
                createdAtUtc = now,
            )

            db.withTransaction {
                dao.insertAccount(account)
                dao.insertWorkspace(workspace)
                dao.upsertStaff(
                    StaffEntity(
                        id = newId(),
                        workspaceId = workspace.id,
                        name = account.displayName,
                        phone = account.phone,
                        role = StaffRole.OWNER,
                        isActive = true,
                        createdAtUtc = now,
                    )
                )
                if (seedSampleData) {
                    seedSampleWorkspaceInternal(workspace.id, baseCurrency, now)
                }
            }
            account to workspace
        }
    }

    suspend fun signIn(email: String, password: String): Result<Pair<AccountEntity, List<WorkspaceEntity>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val account = dao.getAccountByEmail(email.trim().lowercase())
                    ?: throw IllegalArgumentException("No local account found for that email on this device.")
                val ok = CryptoEngine.verifyPassword(password, account.passwordSalt, account.passwordHash)
                if (!ok) throw IllegalArgumentException("Incorrect password. Please try again.")
                val workspaces = dao.getWorkspacesForAccount(account.id)
                account to workspaces
            }
        }

    /** Creates an explicitly labeled local synthetic demo workspace for instant exploration. */
    suspend fun createDemoAccountAndWorkspace(): Result<Pair<AccountEntity, WorkspaceEntity>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val demoEmail = "demo@vendra.local"
                val existing = dao.getAccountByEmail(demoEmail)
                if (existing != null) {
                    val ws = dao.getWorkspacesForAccount(existing.id).firstOrNull()
                    if (ws != null) return@runCatching existing to ws
                }
                val saltBytes = CryptoEngine.generateSalt()
                val now = System.currentTimeMillis()
                val account = existing ?: AccountEntity(
                    id = newId(),
                    email = demoEmail,
                    displayName = "Tadiwa Moyo",
                    phone = "0772 418 920",
                    passwordHash = CryptoEngine.hashPassword("vendra-demo", saltBytes),
                    passwordSalt = Base64.encodeToString(saltBytes, Base64.NO_WRAP),
                    createdAtUtc = now,
                )
                val workspace = WorkspaceEntity(
                    id = newId(),
                    accountId = account.id,
                    name = "Avondale Mart (Sample)",
                    businessType = "Retail & Groceries",
                    baseCurrency = "USD",
                    secondaryCurrency = "ZiG",
                    exchangeRateMicros = 26_500_000L,
                    taxEnabled = false,
                    taxLabel = "VAT",
                    taxRateBasisPoints = 1500,
                    phone = "0772 418 920",
                    address = "King George Rd, Avondale, Harare",
                    receiptFooter = "Sample local workspace — synthetic data only.",
                    nextSaleNumber = 1007,
                    nextInvoiceNumber = 2003,
                    isDemo = true,
                    createdAtUtc = now,
                )
                db.withTransaction {
                    if (existing == null) dao.insertAccount(account)
                    dao.insertWorkspace(workspace)
                    dao.upsertStaff(
                        StaffEntity(
                            id = newId(),
                            workspaceId = workspace.id,
                            name = "Tadiwa Moyo",
                            phone = "0772 418 920",
                            role = StaffRole.OWNER,
                            isActive = true,
                            createdAtUtc = now,
                        )
                    )
                    seedSampleWorkspaceInternal(workspace.id, "USD", now)
                }
                account to workspace
            }
        }

    // --- Workspaces ---
    suspend fun createWorkspace(
        accountId: String,
        name: String,
        businessType: String,
        baseCurrency: String,
        secondaryCurrency: String,
        exchangeRateMicros: Long,
        phone: String,
        address: String,
    ): Result<WorkspaceEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(name.isNotBlank()) { "Workspace name is required." }
            val now = System.currentTimeMillis()
            val ws = WorkspaceEntity(
                id = newId(),
                accountId = accountId,
                name = name.trim(),
                businessType = businessType.ifBlank { "General Business" },
                baseCurrency = baseCurrency,
                secondaryCurrency = secondaryCurrency,
                exchangeRateMicros = exchangeRateMicros.coerceAtLeast(1L),
                phone = phone.trim(),
                address = address.trim(),
                createdAtUtc = now,
            )
            dao.insertWorkspace(ws)
            ws
        }
    }

    suspend fun updateWorkspace(workspace: WorkspaceEntity) = withContext(Dispatchers.IO) {
        dao.updateWorkspace(workspace)
    }

    // --- Products & Inventory ---
    suspend fun saveProduct(product: ProductEntity, initialStockReason: String = MovementReason.INITIAL) =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val existing = dao.getProductById(product.id)
                dao.upsertProduct(product)
                if (existing == null && !product.isService && product.stockQty != 0) {
                    dao.insertInventoryMovement(
                        InventoryMovementEntity(
                            id = newId(),
                            workspaceId = product.workspaceId,
                            productId = product.id,
                            deltaQty = product.stockQty,
                            reason = initialStockReason,
                            note = "Opening balance",
                            createdAtUtc = System.currentTimeMillis(),
                        )
                    )
                }
            }
        }

    suspend fun setProductArchived(productId: String, archived: Boolean) = withContext(Dispatchers.IO) {
        dao.setProductArchived(productId, archived)
    }

    suspend fun saveProductBatch(products: List<ProductEntity>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            require(products.isNotEmpty()) { "No products to save." }
            val now = System.currentTimeMillis()
            db.withTransaction {
                for (p in products) {
                    dao.upsertProduct(p)
                    if (!p.isService && p.stockQty > 0) {
                        dao.insertInventoryMovement(
                            InventoryMovementEntity(
                                id = newId(),
                                workspaceId = p.workspaceId,
                                productId = p.id,
                                deltaQty = p.stockQty,
                                reason = MovementReason.INITIAL,
                                note = "Inventory camera batch",
                                createdAtUtc = now,
                            )
                        )
                    }
                }
            }
            products.size
        }
    }

    suspend fun getProductHistoryCounts(productId: String): Pair<Int, Int> = withContext(Dispatchers.IO) {
        dao.countSaleLinesForProduct(productId) to dao.countMovementsForProduct(productId)
    }

    suspend fun deleteProductSafely(productId: String) = withContext(Dispatchers.IO) {
        dao.deleteProductById(productId)
    }

    // --- Custom Inventory Designer Templates ---
    suspend fun saveInventoryTemplate(
        workspaceId: String,
        schema: com.example.inventory.InventoryTemplateSchema,
        makeDefault: Boolean = true,
    ): InventoryTemplateEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val existing = dao.getInventoryTemplatesSnapshot(workspaceId)
            .firstOrNull { it.industryKey == schema.industryKey && it.name.equals(schema.name, ignoreCase = true) }
        val entity = InventoryTemplateEntity(
            id = existing?.id ?: newId(),
            workspaceId = workspaceId,
            name = schema.name.trim().ifBlank { "Custom Inventory" },
            industryKey = schema.industryKey,
            schemaJson = schema.toJson(),
            isDefault = makeDefault,
            updatedAtUtc = now,
        )
        db.withTransaction {
            dao.upsertInventoryTemplate(entity)
            if (makeDefault) dao.setDefaultInventoryTemplate(workspaceId, entity.id)
        }
        entity
    }

    suspend fun setDefaultInventoryTemplate(workspaceId: String, templateId: String) = withContext(Dispatchers.IO) {
        dao.setDefaultInventoryTemplate(workspaceId, templateId)
    }

    // --- Scanned Receipts (Explicitly Confirmed Save) ---
    suspend fun saveScannedReceipt(
        workspace: WorkspaceEntity,
        classification: String,
        merchantName: String,
        receiptNumber: String,
        transactionDateUtc: Long,
        paymentMethod: String,
        items: List<com.example.camera.ParsedReceiptLine>,
        subtotalMinor: Long,
        discountMinor: Long,
        taxMinor: Long,
        totalMinor: Long,
        imagePath: String,
        rawOcrText: String,
        addStockForPurchase: Boolean,
    ): Result<ScannedReceiptEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            val receiptId = newId()
            val itemsJson = org.json.JSONArray().apply {
                items.forEach { li ->
                    put(
                        org.json.JSONObject()
                            .put("name", li.name)
                            .put("qty", li.quantity)
                            .put("unitPriceMinor", li.unitPriceMinor)
                            .put("lineTotalMinor", li.lineTotalMinor)
                    )
                }
            }.toString()

            db.withTransaction {
                val linkedId: String? = when (classification) {
                    ReceiptClassification.SALE -> {
                        val freshWs = dao.getWorkspaceById(workspace.id) ?: workspace
                        val docNo = receiptNumber.trim().ifBlank { "VND-${freshWs.nextSaleNumber}" }
                        val saleId = newId()
                        dao.insertSale(
                            SaleEntity(
                                id = saleId,
                                workspaceId = freshWs.id,
                                receiptNumber = docNo,
                                customerNameSnapshot = merchantName.trim().ifBlank { "Walk-in Customer" },
                                currency = freshWs.baseCurrency,
                                subtotalMinor = subtotalMinor,
                                discountMinor = discountMinor,
                                taxMinor = taxMinor,
                                totalMinor = totalMinor,
                                paidMinor = totalMinor,
                                status = SaleStatus.PAID,
                                notes = "Saved from Receipt Scanner",
                                createdAtUtc = transactionDateUtc,
                            )
                        )
                        if (receiptNumber.isBlank()) {
                            dao.updateNextSaleNumber(freshWs.id, freshWs.nextSaleNumber + 1)
                        }
                        if (items.isNotEmpty()) {
                            dao.insertSaleLineItems(
                                items.map { li ->
                                    SaleLineItemEntity(
                                        id = newId(),
                                        saleId = saleId,
                                        nameSnapshot = li.name,
                                        quantity = li.quantity.coerceAtLeast(1),
                                        unitPriceMinor = li.unitPriceMinor,
                                        unitCostMinor = 0L,
                                        lineTotalMinor = li.lineTotalMinor,
                                    )
                                }
                            )
                        }
                        if (totalMinor > 0L) {
                            dao.insertPayment(
                                PaymentEntity(
                                    id = newId(),
                                    workspaceId = freshWs.id,
                                    saleId = saleId,
                                    amountMinor = totalMinor,
                                    currency = freshWs.baseCurrency,
                                    method = paymentMethod,
                                    reference = docNo,
                                    note = "Scanned receipt",
                                    createdAtUtc = transactionDateUtc,
                                )
                            )
                        }
                        saleId
                    }
                    ReceiptClassification.EXPENSE -> {
                        val expId = newId()
                        dao.upsertExpense(
                            ExpenseEntity(
                                id = expId,
                                workspaceId = workspace.id,
                                category = "Scanned Receipt",
                                description = if (receiptNumber.isNotBlank()) "Receipt $receiptNumber" else "Scanned expense receipt",
                                amountMinor = totalMinor,
                                currency = workspace.baseCurrency,
                                paymentMethod = paymentMethod,
                                payee = merchantName.trim().ifBlank { "Unknown merchant" },
                                notes = items.take(5).joinToString("; ") { "${it.quantity}x ${it.name}" },
                                expenseDateUtc = transactionDateUtc,
                                createdAtUtc = now,
                            )
                        )
                        expId
                    }
                    ReceiptClassification.PURCHASE -> {
                        val expId = newId()
                        dao.upsertExpense(
                            ExpenseEntity(
                                id = expId,
                                workspaceId = workspace.id,
                                category = "Stock Purchase",
                                description = if (receiptNumber.isNotBlank()) "Purchase $receiptNumber" else "Scanned purchase receipt",
                                amountMinor = totalMinor,
                                currency = workspace.baseCurrency,
                                paymentMethod = paymentMethod,
                                payee = merchantName.trim().ifBlank { "Supplier" },
                                notes = items.take(6).joinToString("; ") { "${it.quantity}x ${it.name}" },
                                expenseDateUtc = transactionDateUtc,
                                createdAtUtc = now,
                            )
                        )
                        if (addStockForPurchase && items.isNotEmpty()) {
                            val existingProducts = dao.getProductsSnapshot(workspace.id)
                            for (li in items) {
                                val qty = li.quantity.coerceAtLeast(1)
                                val matched = existingProducts.firstOrNull {
                                    it.name.equals(li.name.trim(), ignoreCase = true)
                                }
                                if (matched != null && !matched.isService) {
                                    dao.adjustProductStock(matched.id, qty)
                                    dao.insertInventoryMovement(
                                        InventoryMovementEntity(
                                            id = newId(),
                                            workspaceId = workspace.id,
                                            productId = matched.id,
                                            deltaQty = qty,
                                            reason = MovementReason.RECEIVE,
                                            note = "Purchase receipt ${receiptNumber.ifBlank { merchantName }}",
                                            referenceId = receiptId,
                                            createdAtUtc = now,
                                        )
                                    )
                                } else {
                                    val newProd = ProductEntity(
                                        id = newId(),
                                        workspaceId = workspace.id,
                                        name = li.name.trim(),
                                        category = "Purchased",
                                        costMinor = li.unitPriceMinor,
                                        priceMinor = li.unitPriceMinor,
                                        currency = workspace.baseCurrency,
                                        stockQty = qty,
                                        supplierName = merchantName.trim(),
                                        createdAtUtc = now,
                                    )
                                    dao.upsertProduct(newProd)
                                    dao.insertInventoryMovement(
                                        InventoryMovementEntity(
                                            id = newId(),
                                            workspaceId = workspace.id,
                                            productId = newProd.id,
                                            deltaQty = qty,
                                            reason = MovementReason.RECEIVE,
                                            note = "Created from purchase receipt",
                                            referenceId = receiptId,
                                            createdAtUtc = now,
                                        )
                                    )
                                }
                            }
                        }
                        expId
                    }
                    else -> null
                }

                val saved = ScannedReceiptEntity(
                    id = receiptId,
                    workspaceId = workspace.id,
                    classification = classification,
                    merchantName = merchantName.trim(),
                    receiptNumber = receiptNumber.trim(),
                    transactionDateUtc = transactionDateUtc,
                    paymentMethod = paymentMethod,
                    currency = workspace.baseCurrency,
                    subtotalMinor = subtotalMinor,
                    discountMinor = discountMinor,
                    taxMinor = taxMinor,
                    totalMinor = totalMinor,
                    imagePath = imagePath,
                    rawOcrText = rawOcrText,
                    lineItemsJson = itemsJson,
                    linkedRecordId = linkedId,
                    createdAtUtc = now,
                )
                dao.upsertScannedReceipt(saved)
                saved
            }
        }
    }

    /**
     * Transactional, cancellable import for mapped rows from any supported format.
     * Throws CancellationException cleanly if the user cancels, rolling back the entire transaction.
     */
    suspend fun importMappedRows(
        workspace: WorkspaceEntity,
        destination: com.example.importer.ImportDestination,
        rows: List<com.example.importer.MappedImportRow>,
        skipDuplicates: Boolean,
        sourceFileName: String,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val active = rows.filter { !it.excluded && it.isValid && (!skipDuplicates || !it.isDuplicate) }
            require(active.isNotEmpty()) { "No valid rows ready to import." }
            val now = System.currentTimeMillis()
            var count = 0

            db.withTransaction {
                when (destination) {
                    com.example.importer.ImportDestination.PRODUCTS -> {
                        for (row in active) {
                            kotlinx.coroutines.currentCoroutineContext().let { ctx ->
                                if (ctx[kotlinx.coroutines.Job]?.isActive == false) {
                                    throw kotlinx.coroutines.CancellationException("Import cancelled by user.")
                                }
                            }
                            val v = row.values
                            val isService = v["isService"].orEmpty().lowercase() in setOf("true", "yes", "1", "service")
                            val stockQty = if (isService) 0 else (v["stock"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0)
                            val priceMinor = com.example.core.MoneyFormatter.parseToMinorUnits(v["price"].orEmpty()) ?: 0L
                            val costMinor = com.example.core.MoneyFormatter.parseToMinorUnits(v["cost"].orEmpty()) ?: 0L
                            val product = ProductEntity(
                                id = newId(),
                                workspaceId = workspace.id,
                                name = v["name"].orEmpty().trim(),
                                sku = v["sku"].orEmpty().trim(),
                                barcode = v["barcode"].orEmpty().trim(),
                                serialNumber = v["serialNumber"].orEmpty().trim(),
                                category = v["category"].orEmpty().trim().ifBlank { "General" },
                                unit = v["unit"].orEmpty().trim().ifBlank { "pcs" },
                                supplierName = v["supplierName"].orEmpty().trim(),
                                priceMinor = priceMinor,
                                costMinor = costMinor,
                                currency = workspace.baseCurrency,
                                stockQty = stockQty,
                                lowStockThreshold = v["lowStockThreshold"]?.toIntOrNull()?.coerceAtLeast(0) ?: 5,
                                isService = isService,
                                createdAtUtc = now,
                            )
                            dao.upsertProduct(product)
                            if (!isService && stockQty > 0) {
                                dao.insertInventoryMovement(
                                    InventoryMovementEntity(
                                        id = newId(),
                                        workspaceId = workspace.id,
                                        productId = product.id,
                                        deltaQty = stockQty,
                                        reason = MovementReason.INITIAL,
                                        note = "Imported from $sourceFileName",
                                        createdAtUtc = now,
                                    )
                                )
                            }
                            count++
                            onProgress(count, active.size)
                        }
                    }
                    com.example.importer.ImportDestination.CUSTOMERS -> {
                        for (row in active) {
                            val v = row.values
                            dao.upsertCustomer(
                                CustomerEntity(
                                    id = newId(),
                                    workspaceId = workspace.id,
                                    name = v["name"].orEmpty().trim(),
                                    phone = v["phone"].orEmpty().trim(),
                                    email = v["email"].orEmpty().trim().lowercase(),
                                    notes = v["notes"].orEmpty().trim(),
                                    createdAtUtc = now,
                                )
                            )
                            count++
                            onProgress(count, active.size)
                        }
                    }
                    com.example.importer.ImportDestination.SUPPLIERS -> {
                        for (row in active) {
                            val v = row.values
                            dao.upsertSupplier(
                                SupplierEntity(
                                    id = newId(),
                                    workspaceId = workspace.id,
                                    name = v["name"].orEmpty().trim(),
                                    phone = v["phone"].orEmpty().trim(),
                                    email = v["email"].orEmpty().trim().lowercase(),
                                    notes = v["notes"].orEmpty().trim(),
                                    createdAtUtc = now,
                                )
                            )
                            count++
                            onProgress(count, active.size)
                        }
                    }
                    com.example.importer.ImportDestination.PURCHASE_DRAFT -> {
                        val lines = active.map { r ->
                            val qty = r.values["qty"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                            val unit = com.example.core.MoneyFormatter.parseToMinorUnits(r.values["unitPrice"].orEmpty()) ?: 0L
                            com.example.camera.ParsedReceiptLine(r.values["name"].orEmpty().trim(), qty, unit, unit * qty)
                        }
                        val total = lines.sumOf { it.lineTotalMinor }
                        val itemsJson = org.json.JSONArray().apply {
                            lines.forEach { li ->
                                put(org.json.JSONObject().put("name", li.name).put("qty", li.quantity).put("unitPriceMinor", li.unitPriceMinor).put("lineTotalMinor", li.lineTotalMinor))
                            }
                        }.toString()
                        dao.upsertScannedReceipt(
                            ScannedReceiptEntity(
                                id = newId(),
                                workspaceId = workspace.id,
                                classification = ReceiptClassification.PURCHASE,
                                merchantName = "Draft from $sourceFileName",
                                transactionDateUtc = now,
                                currency = workspace.baseCurrency,
                                subtotalMinor = total,
                                totalMinor = total,
                                lineItemsJson = itemsJson,
                                createdAtUtc = now,
                            )
                        )
                        count = lines.size
                        onProgress(count, active.size)
                    }
                    com.example.importer.ImportDestination.SALES_DRAFT -> {
                        val freshWs = dao.getWorkspaceById(workspace.id) ?: workspace
                        val invId = newId()
                        val lineEntities = active.map { r ->
                            val qty = r.values["qty"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                            val unit = com.example.core.MoneyFormatter.parseToMinorUnits(r.values["unitPrice"].orEmpty()) ?: 0L
                            InvoiceLineItemEntity(
                                id = newId(),
                                invoiceId = invId,
                                nameSnapshot = r.values["name"].orEmpty().trim(),
                                quantity = qty,
                                unitPriceMinor = unit,
                                lineTotalMinor = unit * qty,
                            )
                        }
                        val total = lineEntities.sumOf { it.lineTotalMinor }
                        dao.insertInvoice(
                            InvoiceEntity(
                                id = invId,
                                workspaceId = freshWs.id,
                                docNumber = "INV-${freshWs.nextInvoiceNumber}",
                                type = InvoiceType.INVOICE,
                                customerNameSnapshot = "Draft ($sourceFileName)",
                                currency = freshWs.baseCurrency,
                                subtotalMinor = total,
                                totalMinor = total,
                                dueDateUtc = now + 14L * 86_400_000L,
                                status = InvoiceStatus.DRAFT,
                                notes = "Imported draft from $sourceFileName",
                                createdAtUtc = now,
                            )
                        )
                        dao.updateNextInvoiceNumber(freshWs.id, freshWs.nextInvoiceNumber + 1)
                        dao.insertInvoiceLineItems(lineEntities)
                        count = lineEntities.size
                        onProgress(count, active.size)
                    }
                    com.example.importer.ImportDestination.PREVIEW_ONLY -> Unit
                }
            }
            count
        }.also { res ->
            val err = res.exceptionOrNull()
            if (err is kotlinx.coroutines.CancellationException) throw err
        }
    }

    suspend fun recordStockMovement(
        workspaceId: String,
        productId: String,
        deltaQty: Int,
        reason: String,
        note: String,
    ) = withContext(Dispatchers.IO) {
        require(deltaQty != 0) { "Quantity change must be non-zero." }
        db.withTransaction {
            val product = dao.getProductById(productId) ?: error("Product not found.")
            require(!product.isService) { "Cannot adjust stock for a service item." }
            dao.adjustProductStock(productId, deltaQty)
            dao.insertInventoryMovement(
                InventoryMovementEntity(
                    id = newId(),
                    workspaceId = workspaceId,
                    productId = productId,
                    deltaQty = deltaQty,
                    reason = reason,
                    note = note.trim(),
                    createdAtUtc = System.currentTimeMillis(),
                )
            )
        }
    }

    // --- People ---
    suspend fun saveCustomer(customer: CustomerEntity) = withContext(Dispatchers.IO) {
        dao.upsertCustomer(customer)
    }

    suspend fun deleteCustomer(id: String) = withContext(Dispatchers.IO) {
        dao.deleteCustomerById(id)
    }

    suspend fun saveSupplier(supplier: SupplierEntity) = withContext(Dispatchers.IO) {
        dao.upsertSupplier(supplier)
    }

    suspend fun deleteSupplier(id: String) = withContext(Dispatchers.IO) {
        dao.deleteSupplierById(id)
    }

    suspend fun saveStaff(member: StaffEntity) = withContext(Dispatchers.IO) {
        dao.upsertStaff(member)
    }

    suspend fun deleteStaff(id: String) = withContext(Dispatchers.IO) {
        dao.deleteStaffById(id)
    }

    suspend fun importFromPreview(
        workspace: WorkspaceEntity,
        preview: com.example.importer.ImportPreviewResult,
        skipDuplicates: Boolean,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            var imported = 0
            db.withTransaction {
                when (preview.targetType) {
                    com.example.importer.ImportTargetType.PRODUCTS -> {
                        for (row in preview.products) {
                            if (skipDuplicates && row.isDuplicate) continue
                            val product = ProductEntity(
                                id = newId(),
                                workspaceId = workspace.id,
                                name = row.name,
                                sku = row.sku,
                                category = row.category,
                                unit = row.unit,
                                priceMinor = row.priceMinor,
                                costMinor = row.costMinor,
                                currency = workspace.baseCurrency,
                                stockQty = if (row.isService) 0 else row.stockQty,
                                lowStockThreshold = row.lowStockThreshold,
                                isService = row.isService,
                                createdAtUtc = now,
                            )
                            dao.upsertProduct(product)
                            if (!product.isService && product.stockQty > 0) {
                                dao.insertInventoryMovement(
                                    InventoryMovementEntity(
                                        id = newId(),
                                        workspaceId = workspace.id,
                                        productId = product.id,
                                        deltaQty = product.stockQty,
                                        reason = MovementReason.INITIAL,
                                        note = "File import",
                                        createdAtUtc = now,
                                    )
                                )
                            }
                            imported++
                        }
                    }
                    com.example.importer.ImportTargetType.CUSTOMERS -> {
                        for (row in preview.customers) {
                            if (skipDuplicates && row.isDuplicate) continue
                            dao.upsertCustomer(
                                CustomerEntity(
                                    id = newId(),
                                    workspaceId = workspace.id,
                                    name = row.name,
                                    phone = row.phone,
                                    email = row.email,
                                    notes = row.notes,
                                    createdAtUtc = now,
                                )
                            )
                            imported++
                        }
                    }
                    com.example.importer.ImportTargetType.SUPPLIERS -> {
                        for (row in preview.suppliers) {
                            if (skipDuplicates && row.isDuplicate) continue
                            dao.upsertSupplier(
                                SupplierEntity(
                                    id = newId(),
                                    workspaceId = workspace.id,
                                    name = row.name,
                                    phone = row.phone,
                                    email = row.email,
                                    notes = row.notes,
                                    createdAtUtc = now,
                                )
                            )
                            imported++
                        }
                    }
                }
            }
            imported
        }
    }

    suspend fun recordSaleWithPercentDiscounts(
        workspace: WorkspaceEntity,
        customer: CustomerEntity?,
        items: List<CartItemDraft>,
        orderDiscountPercentBps: Int,
        payments: List<PaymentAllocationDraft>,
        notes: String,
    ): Result<SaleEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(items.isNotEmpty()) { "Add at least one product or service." }
            val priced = com.example.core.PricingEngine.computeCart(
                lines = items.map { Triple(it.unitPriceMinor, it.quantity, it.discountPercentBps) },
                orderDiscountPercentBps = orderDiscountPercentBps,
                taxEnabled = workspace.taxEnabled,
                taxRateBasisPoints = workspace.taxRateBasisPoints,
            )
            val pctNote = buildString {
                if (orderDiscountPercentBps > 0) {
                    append("Order discount: ")
                    append(com.example.core.MoneyFormatter.formatPercentBasisPoints(orderDiscountPercentBps))
                    append(" (-")
                    append(com.example.core.MoneyFormatter.format(priced.orderDiscountMinor, workspace.baseCurrency))
                    append(")")
                }
                if (notes.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(notes.trim())
                }
            }
            recordSaleInternal(
                workspace = workspace,
                customer = customer,
                items = items,
                discountMinor = priced.totalDiscountMinor,
                payments = payments,
                notes = pctNote,
                useItemLineDiscounts = true,
            )
        }
    }

    // --- Transactional Sales, Payments & Stock Deduction ---
    suspend fun recordSale(
        workspace: WorkspaceEntity,
        customer: CustomerEntity?,
        items: List<CartItemDraft>,
        discountMinor: Long,
        payments: List<PaymentAllocationDraft>,
        notes: String,
    ): Result<SaleEntity> = withContext(Dispatchers.IO) {
        runCatching {
            recordSaleInternal(workspace, customer, items, discountMinor, payments, notes, useItemLineDiscounts = false)
        }
    }

    private suspend fun recordSaleInternal(
        workspace: WorkspaceEntity,
        customer: CustomerEntity?,
        items: List<CartItemDraft>,
        discountMinor: Long,
        payments: List<PaymentAllocationDraft>,
        notes: String,
        useItemLineDiscounts: Boolean,
    ): SaleEntity {
        require(items.isNotEmpty()) { "Add at least one product or service." }
        val now = System.currentTimeMillis()
        val subtotal = items.sumOf { it.unitPriceMinor * it.quantity }
        val safeDiscount = discountMinor.coerceIn(0L, subtotal)
        val taxable = subtotal - safeDiscount
        val taxMinor = if (workspace.taxEnabled && workspace.taxRateBasisPoints > 0) {
            com.example.core.PricingEngine.applyPercentBps(taxable, workspace.taxRateBasisPoints)
        } else 0L
        val total = taxable + taxMinor
        val validPayments = payments.filter { it.amountMinor > 0L }
        val paidMinor = validPayments.sumOf { it.amountMinor }.coerceAtMost(total)
        val status = when {
            paidMinor >= total && total > 0L -> SaleStatus.PAID
            paidMinor > 0L -> SaleStatus.PARTIAL
            else -> SaleStatus.UNPAID
        }

        return db.withTransaction {
                val freshWs = dao.getWorkspaceById(workspace.id) ?: workspace
                val receiptNo = "VND-${freshWs.nextSaleNumber}"
                val saleId = newId()
                val sale = SaleEntity(
                    id = saleId,
                    workspaceId = workspace.id,
                    receiptNumber = receiptNo,
                    customerId = customer?.id,
                    customerNameSnapshot = customer?.name ?: "Walk-in Customer",
                    currency = freshWs.baseCurrency,
                    subtotalMinor = subtotal,
                    discountMinor = safeDiscount,
                    taxMinor = taxMinor,
                    totalMinor = total,
                    paidMinor = paidMinor,
                    status = status,
                    notes = notes.trim(),
                    createdAtUtc = now,
                )
                dao.insertSale(sale)
                dao.updateNextSaleNumber(freshWs.id, freshWs.nextSaleNumber + 1)

                val lineEntities = items.map { draft ->
                    val netLine = if (useItemLineDiscounts) {
                        com.example.core.PricingEngine.computeLine(draft.unitPriceMinor, draft.quantity, draft.discountPercentBps).netMinor
                    } else {
                        draft.unitPriceMinor * draft.quantity
                    }
                    SaleLineItemEntity(
                        id = newId(),
                        saleId = saleId,
                        productId = draft.productId,
                        nameSnapshot = draft.name,
                        quantity = draft.quantity,
                        unitPriceMinor = draft.unitPriceMinor,
                        unitCostMinor = draft.unitCostMinor,
                        lineTotalMinor = netLine,
                        isService = draft.isService,
                    )
                }
                dao.insertSaleLineItems(lineEntities)

                for (draft in items) {
                    if (draft.productId != null && !draft.isService) {
                        dao.adjustProductStock(draft.productId, -draft.quantity)
                        dao.insertInventoryMovement(
                            InventoryMovementEntity(
                                id = newId(),
                                workspaceId = freshWs.id,
                                productId = draft.productId,
                                deltaQty = -draft.quantity,
                                reason = MovementReason.SALE,
                                note = "Receipt $receiptNo",
                                referenceId = saleId,
                                createdAtUtc = now,
                            )
                        )
                    }
                }

                for (pay in validPayments) {
                    dao.insertPayment(
                        PaymentEntity(
                            id = newId(),
                            workspaceId = freshWs.id,
                            saleId = saleId,
                            amountMinor = pay.amountMinor,
                            currency = freshWs.baseCurrency,
                            method = pay.method,
                            reference = pay.reference.trim(),
                            note = pay.note.trim(),
                            createdAtUtc = now,
                        )
                    )
                }
                sale
            }
    }

    suspend fun addPaymentToSale(
        saleId: String,
        amountMinor: Long,
        method: String,
        reference: String,
        note: String,
    ): Result<SaleEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(amountMinor > 0L) { "Payment amount must be greater than zero." }
            db.withTransaction {
                val sale = dao.getSaleById(saleId) ?: error("Sale not found.")
                require(sale.status != SaleStatus.REFUNDED && sale.status != SaleStatus.CANCELLED) {
                    "Cannot add payments to a refunded or cancelled sale."
                }
                val balance = (sale.totalMinor - sale.paidMinor).coerceAtLeast(0L)
                require(amountMinor <= balance) { "Payment exceeds remaining balance." }
                val newPaid = sale.paidMinor + amountMinor
                val newStatus = if (newPaid >= sale.totalMinor) SaleStatus.PAID else SaleStatus.PARTIAL
                dao.insertPayment(
                    PaymentEntity(
                        id = newId(),
                        workspaceId = sale.workspaceId,
                        saleId = sale.id,
                        amountMinor = amountMinor,
                        currency = sale.currency,
                        method = method,
                        reference = reference.trim(),
                        note = note.trim(),
                        createdAtUtc = System.currentTimeMillis(),
                    )
                )
                val updated = sale.copy(paidMinor = newPaid, status = newStatus)
                dao.updateSale(updated)
                updated
            }
        }
    }

    suspend fun refundSale(saleId: String, reasonNote: String): Result<SaleEntity> = withContext(Dispatchers.IO) {
        runCatching {
            db.withTransaction {
                val sale = dao.getSaleById(saleId) ?: error("Sale not found.")
                require(sale.status != SaleStatus.REFUNDED) { "This sale is already refunded." }
                val lines = dao.getSaleLineItems(saleId)
                val now = System.currentTimeMillis()
                for (line in lines) {
                    if (line.productId != null && !line.isService) {
                        dao.adjustProductStock(line.productId, line.quantity)
                        dao.insertInventoryMovement(
                            InventoryMovementEntity(
                                id = newId(),
                                workspaceId = sale.workspaceId,
                                productId = line.productId,
                                deltaQty = line.quantity,
                                reason = MovementReason.REFUND,
                                note = "Refund ${sale.receiptNumber}${if (reasonNote.isNotBlank()) ": $reasonNote" else ""}",
                                referenceId = sale.id,
                                createdAtUtc = now,
                            )
                        )
                    }
                }
                val updated = sale.copy(
                    status = SaleStatus.REFUNDED,
                    notes = listOfNotNull(
                        sale.notes.takeIf { it.isNotBlank() },
                        "Refunded on ${DateFormatter.formatShortDate(now)}${if (reasonNote.isNotBlank()) " — $reasonNote" else ""}"
                    ).joinToString("\n")
                )
                dao.updateSale(updated)
                updated
            }
        }
    }

    // --- Expenses ---
    suspend fun saveExpense(expense: ExpenseEntity) = withContext(Dispatchers.IO) {
        dao.upsertExpense(expense)
    }

    suspend fun deleteExpense(id: String) = withContext(Dispatchers.IO) {
        dao.deleteExpenseById(id)
    }

    // --- Invoices & Quotations ---
    suspend fun createInvoiceOrQuote(
        workspace: WorkspaceEntity,
        type: String,
        customer: CustomerEntity?,
        customerNameFallback: String,
        items: List<CartItemDraft>,
        discountMinor: Long,
        dueDateUtc: Long,
        notes: String,
    ): Result<InvoiceEntity> = withContext(Dispatchers.IO) {
        runCatching {
            require(items.isNotEmpty()) { "Add at least one line item." }
            val now = System.currentTimeMillis()
            val subtotal = items.sumOf { it.unitPriceMinor * it.quantity }
            val safeDiscount = discountMinor.coerceIn(0L, subtotal)
            val taxable = subtotal - safeDiscount
            val taxMinor = if (workspace.taxEnabled && workspace.taxRateBasisPoints > 0) {
                (taxable.toBigInteger() * workspace.taxRateBasisPoints.toBigInteger() / 10_000.toBigInteger()).toLong()
            } else 0L
            val total = taxable + taxMinor
            db.withTransaction {
                val freshWs = dao.getWorkspaceById(workspace.id) ?: workspace
                val prefix = if (type == InvoiceType.QUOTATION) "QT" else "INV"
                val number = freshWs.nextInvoiceNumber
                val invoiceId = newId()
                val invoice = InvoiceEntity(
                    id = invoiceId,
                    workspaceId = freshWs.id,
                    docNumber = "$prefix-$number",
                    type = type,
                    customerId = customer?.id,
                    customerNameSnapshot = customer?.name ?: customerNameFallback.ifBlank { "Customer" },
                    currency = freshWs.baseCurrency,
                    subtotalMinor = subtotal,
                    discountMinor = safeDiscount,
                    taxMinor = taxMinor,
                    totalMinor = total,
                    paidMinor = 0L,
                    dueDateUtc = dueDateUtc,
                    status = InvoiceStatus.SENT,
                    notes = notes.trim(),
                    createdAtUtc = now,
                )
                dao.insertInvoice(invoice)
                dao.updateNextInvoiceNumber(freshWs.id, number + 1)
                dao.insertInvoiceLineItems(
                    items.map { draft ->
                        InvoiceLineItemEntity(
                            id = newId(),
                            invoiceId = invoiceId,
                            productId = draft.productId,
                            nameSnapshot = draft.name,
                            quantity = draft.quantity,
                            unitPriceMinor = draft.unitPriceMinor,
                            lineTotalMinor = draft.unitPriceMinor * draft.quantity,
                        )
                    }
                )
                invoice
            }
        }
    }

    suspend fun convertQuoteToInvoice(workspaceId: String, quoteId: String): Result<InvoiceEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                db.withTransaction {
                    val ws = dao.getWorkspaceById(workspaceId) ?: error("Workspace not found.")
                    val quote = dao.getInvoiceById(quoteId) ?: error("Quotation not found.")
                    require(quote.type == InvoiceType.QUOTATION) { "Only quotations can be converted." }
                    val lines = dao.getInvoiceLineItems(quoteId)
                    val newIdStr = newId()
                    val invoice = quote.copy(
                        id = newIdStr,
                        docNumber = "INV-${ws.nextInvoiceNumber}",
                        type = InvoiceType.INVOICE,
                        status = InvoiceStatus.SENT,
                        dueDateUtc = System.currentTimeMillis() + 14L * 86_400_000L,
                        createdAtUtc = System.currentTimeMillis(),
                    )
                    dao.insertInvoice(invoice)
                    dao.updateNextInvoiceNumber(ws.id, ws.nextInvoiceNumber + 1)
                    dao.insertInvoiceLineItems(lines.map { it.copy(id = newId(), invoiceId = newIdStr) })
                    dao.updateInvoice(quote.copy(status = InvoiceStatus.ACCEPTED))
                    invoice
                }
            }
        }

    suspend fun markInvoiceStatus(invoice: InvoiceEntity, newStatus: String, paidMinor: Long = invoice.paidMinor) =
        withContext(Dispatchers.IO) {
            dao.updateInvoice(invoice.copy(status = newStatus, paidMinor = paidMinor))
        }

    // --- Backup Snapshot & Atomic Restore ---
    suspend fun captureWorkspaceSnapshot(workspaceId: String): WorkspaceBackupData = withContext(Dispatchers.IO) {
        val ws = dao.getWorkspaceById(workspaceId) ?: error("Workspace not found.")
        WorkspaceBackupData(
            workspace = ws,
            products = dao.getProductsSnapshot(workspaceId),
            customers = dao.getCustomersSnapshot(workspaceId),
            suppliers = dao.getSuppliersSnapshot(workspaceId),
            staff = dao.getStaffSnapshot(workspaceId),
            sales = dao.getSalesSnapshot(workspaceId),
            saleLineItems = dao.getAllSaleLineItemsSnapshot(workspaceId),
            payments = dao.getPaymentsSnapshot(workspaceId),
            inventoryMovements = dao.getInventoryMovementsSnapshot(workspaceId),
            expenses = dao.getExpensesSnapshot(workspaceId),
            invoices = dao.getInvoicesSnapshot(workspaceId),
            invoiceLineItems = dao.getAllInvoiceLineItemsSnapshot(workspaceId),
        )
    }

    /**
     * Restores a validated backup into a brand-new workspace under the active account
     * with remapped UUIDs so existing workspaces are NEVER overwritten or mixed.
     */
    suspend fun restoreIntoNewWorkspace(accountId: String, data: WorkspaceBackupData): WorkspaceEntity =
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val newWsId = newId()
                val restoredWs = data.workspace.copy(
                    id = newWsId,
                    accountId = accountId,
                    name = "${data.workspace.name} (Restored)",
                    isDemo = false,
                )
                dao.insertWorkspace(restoredWs)

                val prodMap = data.products.associate { it.id to newId() }
                val custMap = data.customers.associate { it.id to newId() }
                val saleMap = data.sales.associate { it.id to newId() }
                val invMap = data.invoices.associate { it.id to newId() }

                dao.insertProducts(data.products.map { it.copy(id = prodMap[it.id]!!, workspaceId = newWsId) })
                dao.insertCustomers(data.customers.map { it.copy(id = custMap[it.id]!!, workspaceId = newWsId) })
                dao.insertSuppliers(data.suppliers.map { it.copy(id = newId(), workspaceId = newWsId) })
                dao.insertStaffList(data.staff.map { it.copy(id = newId(), workspaceId = newWsId) })

                dao.insertSales(data.sales.map {
                    it.copy(
                        id = saleMap[it.id]!!,
                        workspaceId = newWsId,
                        customerId = it.customerId?.let { cid -> custMap[cid] },
                    )
                })
                dao.insertSaleLineItems(data.saleLineItems.mapNotNull { line ->
                    val mappedSale = saleMap[line.saleId] ?: return@mapNotNull null
                    line.copy(
                        id = newId(),
                        saleId = mappedSale,
                        productId = line.productId?.let { pid -> prodMap[pid] },
                    )
                })
                dao.insertPayments(data.payments.mapNotNull { pay ->
                    val mappedSale = saleMap[pay.saleId] ?: return@mapNotNull null
                    pay.copy(id = newId(), workspaceId = newWsId, saleId = mappedSale)
                })
                dao.insertInventoryMovements(data.inventoryMovements.mapNotNull { mov ->
                    val mappedProd = prodMap[mov.productId] ?: return@mapNotNull null
                    mov.copy(
                        id = newId(),
                        workspaceId = newWsId,
                        productId = mappedProd,
                        referenceId = mov.referenceId?.let { r -> saleMap[r] ?: r },
                    )
                })
                dao.insertExpenses(data.expenses.map { it.copy(id = newId(), workspaceId = newWsId) })
                dao.insertInvoices(data.invoices.map {
                    it.copy(
                        id = invMap[it.id]!!,
                        workspaceId = newWsId,
                        customerId = it.customerId?.let { cid -> custMap[cid] },
                    )
                })
                dao.insertInvoiceLineItems(data.invoiceLineItems.mapNotNull { line ->
                    val mappedInv = invMap[line.invoiceId] ?: return@mapNotNull null
                    line.copy(
                        id = newId(),
                        invoiceId = mappedInv,
                        productId = line.productId?.let { pid -> prodMap[pid] },
                    )
                })
                restoredWs
            }
        }

    // --- Synthetic Zimbabwe Demo Seeder ---
    private suspend fun seedSampleWorkspaceInternal(wsId: String, currency: String, now: Long) {
        val day = 86_400_000L
        val p1 = ProductEntity(newId(), wsId, "Mazoe Orange Crush 2L", "Concentrated fruit drink", "Beverages", "BEV-001", false, 320, 450, currency, "btl", 24, 6, supplierName = "Delta Beverages", createdAtUtc = now - 30 * day)
        val p2 = ProductEntity(newId(), wsId, "White Sugar 2kg", "Refined cane sugar", "Groceries", "GRO-102", false, 210, 290, currency, "pack", 4, 8, supplierName = "Star Africa", createdAtUtc = now - 28 * day)
        val p3 = ProductEntity(newId(), wsId, "Cooking Oil 2L", "Pure vegetable oil", "Groceries", "GRO-204", false, 280, 380, currency, "btl", 18, 6, supplierName = "Olivine Industries", createdAtUtc = now - 25 * day)
        val p4 = ProductEntity(newId(), wsId, "Maize Meal 10kg", "Roller meal bag", "Staples", "STP-011", false, 520, 680, currency, "bag", 3, 5, supplierName = "National Foods", createdAtUtc = now - 20 * day)
        val p5 = ProductEntity(newId(), wsId, "Solar Lantern LED", "Rechargeable USB lantern", "Hardware", "HRD-088", false, 850, 1450, currency, "pcs", 11, 3, supplierName = "Harare Solar Direct", createdAtUtc = now - 18 * day)
        val p6 = ProductEntity(newId(), wsId, "Delivery Service (Harare)", "Local courier drop-off", "Services", "SRV-001", true, 0, 500, currency, "trip", 0, 0, durationMinutes = 45, createdAtUtc = now - 15 * day)
        dao.insertProducts(listOf(p1, p2, p3, p4, p5, p6))

        val c1 = CustomerEntity(newId(), wsId, "Chipo Ncube", "+263772304118", "chipo@example.co.zw", "Regular", "Prefers EcoCash receipts", now - 25 * day)
        val c2 = CustomerEntity(newId(), wsId, "Kuda Chikwanda", "+263712889402", "", "Wholesale", "Net 7-day account", now - 18 * day)
        val c3 = CustomerEntity(newId(), wsId, "Rudo Makoni", "+263783551290", "rudo.m@example.co.zw", "VIP", "Bulk monthly orders", now - 14 * day)
        dao.insertCustomers(listOf(c1, c2, c3))

        dao.insertSuppliers(listOf(
            SupplierEntity(newId(), wsId, "National Foods Ltd", "+263242753881", "", "Staples", "Weekly Tuesday delivery", now - 30 * day),
            SupplierEntity(newId(), wsId, "Harare Solar Direct", "+263773992104", "", "Hardware", "COD on pickup", now - 22 * day),
        ))
        dao.insertStaffList(listOf(
            StaffEntity(newId(), wsId, "Farai Sibanda", "0774 112 889", StaffRole.SALESPERSON, true, now - 20 * day),
            StaffEntity(newId(), wsId, "Nyasha Mutasa", "0719 550 221", StaffRole.INVENTORY_MANAGER, true, now - 18 * day),
        ))

        // Historical + Today sales with split payments
        val s1Id = newId()
        dao.insertSale(SaleEntity(s1Id, wsId, "VND-1001", c1.id, c1.name, currency, 10_000, 0, 0, 10_000, 10_000, SaleStatus.PAID, "Split payment example", now - 45 * 60_000L))
        dao.insertSaleLineItems(listOf(
            SaleLineItemEntity(newId(), s1Id, p5.id, p5.name, 4, 1450, 850, 5800, false),
            SaleLineItemEntity(newId(), s1Id, p1.id, p1.name, 8, 450, 320, 3600, false),
            SaleLineItemEntity(newId(), s1Id, p6.id, p6.name, 1, 500, 0, 500, true),
            SaleLineItemEntity(newId(), s1Id, null, "Gift Wrap & Packaging", 1, 100, 0, 100, false),
        ))
        dao.insertPayments(listOf(
            PaymentEntity(newId(), wsId, s1Id, 6000, currency, PaymentMethod.ECOCASH, "MP261224.0942.A183", "First allocation", now - 45 * 60_000L),
            PaymentEntity(newId(), wsId, s1Id, 4000, currency, PaymentMethod.CASH, "", "Balance in USD cash", now - 44 * 60_000L),
        ))

        val s2Id = newId()
        dao.insertSale(SaleEntity(s2Id, wsId, "VND-1002", c2.id, c2.name, currency, 4800, 200, 0, 4600, 2500, SaleStatus.PARTIAL, "Balance due Friday", now - 2 * 3_600_000L))
        dao.insertSaleLineItems(listOf(
            SaleLineItemEntity(newId(), s2Id, p4.id, p4.name, 5, 680, 520, 3400, false),
            SaleLineItemEntity(newId(), s2Id, p3.id, p3.name, 3, 380, 280, 1140, false),
            SaleLineItemEntity(newId(), s2Id, null, "Sack Handling", 1, 260, 0, 260, true),
        ))
        dao.insertPayment(PaymentEntity(newId(), wsId, s2Id, 2500, currency, PaymentMethod.BANK_TRANSFER, "ZB-99814", "Deposit", now - 2 * 3_600_000L))

        val s3Id = newId()
        dao.insertSale(SaleEntity(s3Id, wsId, "VND-1003", c3.id, c3.name, currency, 3600, 0, 0, 3600, 0, SaleStatus.UNPAID, "Monthly credit order", now - 1 * day))
        dao.insertSaleLineItems(listOf(
            SaleLineItemEntity(newId(), s3Id, p2.id, p2.name, 6, 290, 210, 1740, false),
            SaleLineItemEntity(newId(), s3Id, p1.id, p1.name, 4, 450, 320, 1800, false),
            SaleLineItemEntity(newId(), s3Id, null, "Carrier Bags", 1, 60, 0, 60, false),
        ))

        val s4Id = newId()
        dao.insertSale(SaleEntity(s4Id, wsId, "VND-1004", null, "Walk-in Customer", currency, 2900, 0, 0, 2900, 2900, SaleStatus.PAID, "", now - 2 * day))
        dao.insertSaleLineItems(listOf(SaleLineItemEntity(newId(), s4Id, p5.id, p5.name, 2, 1450, 850, 2900, false)))
        dao.insertPayment(PaymentEntity(newId(), wsId, s4Id, 2900, currency, PaymentMethod.CASH, "", "", now - 2 * day))

        val s5Id = newId()
        dao.insertSale(SaleEntity(s5Id, wsId, "VND-1005", c1.id, c1.name, currency, 4120, 0, 0, 4120, 4120, SaleStatus.PAID, "", now - 4 * day))
        dao.insertSaleLineItems(listOf(SaleLineItemEntity(newId(), s5Id, p3.id, p3.name, 8, 380, 280, 3040, false), SaleLineItemEntity(newId(), s5Id, p1.id, p1.name, 2, 450, 320, 900, false), SaleLineItemEntity(newId(), s5Id, null, "Box", 1, 180, 0, 180, false)))
        dao.insertPayment(PaymentEntity(newId(), wsId, s5Id, 4120, currency, PaymentMethod.CARD, "POS-4421", "", now - 4 * day))

        val s6Id = newId()
        dao.insertSale(SaleEntity(s6Id, wsId, "VND-1006", null, "Walk-in Customer", currency, 5400, 0, 0, 5400, 5400, SaleStatus.PAID, "", now - 5 * day))
        dao.insertSaleLineItems(listOf(SaleLineItemEntity(newId(), s6Id, p4.id, p4.name, 6, 680, 520, 4080, false), SaleLineItemEntity(newId(), s6Id, p2.id, p2.name, 4, 290, 210, 1160, false), SaleLineItemEntity(newId(), s6Id, null, "Ties", 1, 160, 0, 160, false)))
        dao.insertPayment(PaymentEntity(newId(), wsId, s6Id, 5400, currency, PaymentMethod.ECOCASH, "MP261219.1105.B012", "", now - 5 * day))

        // Inventory movement log
        dao.insertInventoryMovements(listOf(
            InventoryMovementEntity(newId(), wsId, p1.id, 38, MovementReason.RECEIVE, "Opening stock batch", null, now - 10 * day),
            InventoryMovementEntity(newId(), wsId, p2.id, 14, MovementReason.RECEIVE, "Opening stock batch", null, now - 10 * day),
            InventoryMovementEntity(newId(), wsId, p4.id, 14, MovementReason.RECEIVE, "National Foods invoice #841", null, now - 9 * day),
            InventoryMovementEntity(newId(), wsId, p5.id, 17, MovementReason.RECEIVE, "Solar Direct delivery", null, now - 8 * day),
            InventoryMovementEntity(newId(), wsId, p1.id, -8, MovementReason.SALE, "Receipt VND-1001", s1Id, now - 45 * 60_000L),
            InventoryMovementEntity(newId(), wsId, p4.id, -5, MovementReason.SALE, "Receipt VND-1002", s2Id, now - 2 * 3_600_000L),
        ))

        // Expenses
        dao.insertExpenses(listOf(
            ExpenseEntity(newId(), wsId, "Utilities", "ZESA prepaid electricity", 1800, currency, PaymentMethod.ECOCASH, "ZETDC", "Shop meter", now - 30 * 60_000L, now),
            ExpenseEntity(newId(), wsId, "Fuel & Transport", "Delivery fuel top-up", 1500, currency, PaymentMethod.CASH, "TotalEnergies Avondale", "", now - 2 * day, now),
            ExpenseEntity(newId(), wsId, "Rent", "Shop lease installment", 8500, currency, PaymentMethod.BANK_TRANSFER, "Avondale Properties", "Monthly", now - 5 * day, now),
        ))

        // Invoices & Quotations
        val qId = newId()
        dao.insertInvoice(InvoiceEntity(qId, wsId, "QT-2001", InvoiceType.QUOTATION, c3.id, c3.name, currency, 7250, 0, 0, 7250, 0, now + 14 * day, InvoiceStatus.SENT, "Valid for 14 days", now - 1 * day))
        dao.insertInvoiceLineItems(listOf(
            InvoiceLineItemEntity(newId(), qId, p5.id, p5.name, 5, 1450, 7250)
        ))
        val invId = newId()
        dao.insertInvoice(InvoiceEntity(invId, wsId, "INV-2002", InvoiceType.INVOICE, c2.id, c2.name, currency, 6800, 0, 0, 6800, 2000, now + 7 * day, InvoiceStatus.PARTIAL, "Net 7 days from delivery", now - 3 * day))
        dao.insertInvoiceLineItems(listOf(
            InvoiceLineItemEntity(newId(), invId, p4.id, p4.name, 10, 680, 6800)
        ))
    }
}
