package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VendraDao {
    // Accounts
    @Query("SELECT * FROM accounts ORDER BY createdAtUtc ASC")
    fun observeAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun countAccounts(): Int

    @Query("SELECT * FROM accounts WHERE LOWER(email) = LOWER(:email) LIMIT 1")
    suspend fun getAccountByEmail(email: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getAccountById(id: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAccount(account: AccountEntity)

    @Query("DELETE FROM workspaces WHERE accountId = :accountId")
    suspend fun deleteWorkspacesForAccount(accountId: String)

    @Query("DELETE FROM accounts WHERE id = :accountId")
    suspend fun deleteAccountById(accountId: String)

    /**
     * Deletes an account and every workspace (plus cascaded products, sales, customers,
     * suppliers, staff, expenses, invoices, movements, templates, and scanned receipts)
     * in a single atomic transaction. Workspaces are deleted first to satisfy RESTRICT FK.
     */
    @Transaction
    suspend fun deleteAccountCompletely(accountId: String) {
        deleteWorkspacesForAccount(accountId)
        deleteAccountById(accountId)
    }

    // Workspaces
    @Query("SELECT * FROM workspaces WHERE accountId = :accountId ORDER BY createdAtUtc ASC")
    fun observeWorkspaces(accountId: String): Flow<List<WorkspaceEntity>>

    @Query("SELECT * FROM workspaces WHERE accountId = :accountId ORDER BY createdAtUtc ASC")
    suspend fun getWorkspacesForAccount(accountId: String): List<WorkspaceEntity>

    @Query("SELECT * FROM workspaces WHERE id = :id LIMIT 1")
    suspend fun getWorkspaceById(id: String): WorkspaceEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertWorkspace(workspace: WorkspaceEntity)

    @Update
    suspend fun updateWorkspace(workspace: WorkspaceEntity)

    @Query("UPDATE workspaces SET nextSaleNumber = :nextNumber WHERE id = :workspaceId")
    suspend fun updateNextSaleNumber(workspaceId: String, nextNumber: Int)

    @Query("UPDATE workspaces SET nextInvoiceNumber = :nextNumber WHERE id = :workspaceId")
    suspend fun updateNextInvoiceNumber(workspaceId: String, nextNumber: Int)

    // Products & Services
    @Query("SELECT * FROM products WHERE workspaceId = :workspaceId ORDER BY isArchived ASC, name COLLATE NOCASE ASC")
    fun observeProducts(workspaceId: String): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE workspaceId = :workspaceId")
    suspend fun getProductsSnapshot(workspaceId: String): List<ProductEntity>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getProductById(id: String): ProductEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProduct(product: ProductEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProducts(products: List<ProductEntity>)

    @Query("UPDATE products SET stockQty = stockQty + :delta WHERE id = :productId")
    suspend fun adjustProductStock(productId: String, delta: Int)

    @Query("UPDATE products SET isArchived = :archived WHERE id = :productId")
    suspend fun setProductArchived(productId: String, archived: Boolean)

    @Query("DELETE FROM products WHERE id = :productId")
    suspend fun deleteProductById(productId: String)

    @Query("SELECT COUNT(*) FROM sale_line_items WHERE productId = :productId")
    suspend fun countSaleLinesForProduct(productId: String): Int

    @Query("SELECT COUNT(*) FROM inventory_movements WHERE productId = :productId")
    suspend fun countMovementsForProduct(productId: String): Int

    @Query("SELECT * FROM products WHERE workspaceId = :workspaceId AND barcode = :barcode LIMIT 1")
    suspend fun getProductByBarcode(workspaceId: String, barcode: String): ProductEntity?

    @Query("SELECT * FROM products WHERE workspaceId = :workspaceId AND isArchived = 0 AND isService = 0 AND stockQty <= lowStockThreshold ORDER BY stockQty ASC, name COLLATE NOCASE ASC")
    fun observeLowStockProducts(workspaceId: String): Flow<List<ProductEntity>>

    @Query("SELECT DISTINCT category FROM products WHERE workspaceId = :workspaceId AND isArchived = 0 AND TRIM(category) != '' ORDER BY category COLLATE NOCASE ASC")
    fun observeProductCategories(workspaceId: String): Flow<List<String>>

    @Query("SELECT * FROM products WHERE workspaceId = :workspaceId AND isArchived = 0 AND LOWER(category) = LOWER(:category) ORDER BY name COLLATE NOCASE ASC")
    fun observeProductsByCategory(workspaceId: String, category: String): Flow<List<ProductEntity>>

    // Customers
    @Query("SELECT * FROM customers WHERE workspaceId = :workspaceId ORDER BY name COLLATE NOCASE ASC")
    fun observeCustomers(workspaceId: String): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers WHERE workspaceId = :workspaceId")
    suspend fun getCustomersSnapshot(workspaceId: String): List<CustomerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomer(customer: CustomerEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCustomers(customers: List<CustomerEntity>)

    @Query("DELETE FROM customers WHERE id = :id")
    suspend fun deleteCustomerById(id: String)

    // Suppliers
    @Query("SELECT * FROM suppliers WHERE workspaceId = :workspaceId ORDER BY name COLLATE NOCASE ASC")
    fun observeSuppliers(workspaceId: String): Flow<List<SupplierEntity>>

    @Query("SELECT * FROM suppliers WHERE workspaceId = :workspaceId")
    suspend fun getSuppliersSnapshot(workspaceId: String): List<SupplierEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupplier(supplier: SupplierEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSuppliers(suppliers: List<SupplierEntity>)

    @Query("DELETE FROM suppliers WHERE id = :id")
    suspend fun deleteSupplierById(id: String)

    // Staff
    @Query("SELECT * FROM staff WHERE workspaceId = :workspaceId ORDER BY name COLLATE NOCASE ASC")
    fun observeStaff(workspaceId: String): Flow<List<StaffEntity>>

    @Query("SELECT * FROM staff WHERE workspaceId = :workspaceId")
    suspend fun getStaffSnapshot(workspaceId: String): List<StaffEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStaff(member: StaffEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStaffList(members: List<StaffEntity>)

    @Query("DELETE FROM staff WHERE id = :id")
    suspend fun deleteStaffById(id: String)

    // Sales & Line Items
    @Query("SELECT * FROM sales WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    fun observeSales(workspaceId: String): Flow<List<SaleEntity>>

    @Query("SELECT * FROM sales WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    suspend fun getSalesSnapshot(workspaceId: String): List<SaleEntity>

    @Query("SELECT * FROM sales WHERE id = :saleId LIMIT 1")
    suspend fun getSaleById(saleId: String): SaleEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSale(sale: SaleEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSales(sales: List<SaleEntity>)

    @Update
    suspend fun updateSale(sale: SaleEntity)

    @Query("SELECT * FROM sale_line_items WHERE saleId = :saleId")
    suspend fun getSaleLineItems(saleId: String): List<SaleLineItemEntity>

    @Query("SELECT sli.* FROM sale_line_items sli INNER JOIN sales s ON s.id = sli.saleId WHERE s.workspaceId = :workspaceId")
    fun observeAllSaleLineItems(workspaceId: String): Flow<List<SaleLineItemEntity>>

    @Query("SELECT sli.* FROM sale_line_items sli INNER JOIN sales s ON s.id = sli.saleId WHERE s.workspaceId = :workspaceId")
    suspend fun getAllSaleLineItemsSnapshot(workspaceId: String): List<SaleLineItemEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSaleLineItems(items: List<SaleLineItemEntity>)

    // Payments
    @Query("SELECT * FROM payments WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    fun observePayments(workspaceId: String): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    suspend fun getPaymentsSnapshot(workspaceId: String): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE saleId = :saleId ORDER BY createdAtUtc ASC")
    suspend fun getPaymentsForSale(saleId: String): List<PaymentEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPayment(payment: PaymentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPayments(payments: List<PaymentEntity>)

    // Inventory Movements
    @Query("SELECT * FROM inventory_movements WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    fun observeInventoryMovements(workspaceId: String): Flow<List<InventoryMovementEntity>>

    @Query("SELECT * FROM inventory_movements WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    suspend fun getInventoryMovementsSnapshot(workspaceId: String): List<InventoryMovementEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertInventoryMovement(movement: InventoryMovementEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertInventoryMovements(movements: List<InventoryMovementEntity>)

    // Expenses
    @Query("SELECT * FROM expenses WHERE workspaceId = :workspaceId ORDER BY expenseDateUtc DESC, createdAtUtc DESC")
    fun observeExpenses(workspaceId: String): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE workspaceId = :workspaceId ORDER BY expenseDateUtc DESC")
    suspend fun getExpensesSnapshot(workspaceId: String): List<ExpenseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpense(expense: ExpenseEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertExpenses(expenses: List<ExpenseEntity>)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteExpenseById(id: String)

    // Invoices & Quotations
    @Query("SELECT * FROM invoices WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    fun observeInvoices(workspaceId: String): Flow<List<InvoiceEntity>>

    @Query("SELECT * FROM invoices WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    suspend fun getInvoicesSnapshot(workspaceId: String): List<InvoiceEntity>

    @Query("SELECT * FROM invoices WHERE id = :id LIMIT 1")
    suspend fun getInvoiceById(id: String): InvoiceEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertInvoice(invoice: InvoiceEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertInvoices(invoices: List<InvoiceEntity>)

    @Update
    suspend fun updateInvoice(invoice: InvoiceEntity)

    @Query("SELECT * FROM invoice_line_items WHERE invoiceId = :invoiceId")
    suspend fun getInvoiceLineItems(invoiceId: String): List<InvoiceLineItemEntity>

    @Query("SELECT ili.* FROM invoice_line_items ili INNER JOIN invoices i ON i.id = ili.invoiceId WHERE i.workspaceId = :workspaceId")
    suspend fun getAllInvoiceLineItemsSnapshot(workspaceId: String): List<InvoiceLineItemEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertInvoiceLineItems(items: List<InvoiceLineItemEntity>)

    // Inventory Templates (Custom Inventory Designer)
    @Query("SELECT * FROM inventory_templates WHERE workspaceId = :workspaceId ORDER BY isDefault DESC, updatedAtUtc DESC")
    fun observeInventoryTemplates(workspaceId: String): Flow<List<InventoryTemplateEntity>>

    @Query("SELECT * FROM inventory_templates WHERE workspaceId = :workspaceId ORDER BY isDefault DESC, updatedAtUtc DESC")
    suspend fun getInventoryTemplatesSnapshot(workspaceId: String): List<InventoryTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInventoryTemplate(template: InventoryTemplateEntity)

    @Query("DELETE FROM inventory_templates WHERE id = :id")
    suspend fun deleteInventoryTemplateById(id: String)

    @Query("UPDATE inventory_templates SET isDefault = (CASE WHEN id = :templateId THEN 1 ELSE 0 END) WHERE workspaceId = :workspaceId")
    suspend fun setDefaultInventoryTemplate(workspaceId: String, templateId: String)

    // Scanned Receipts & Purchase/Expense Drafts
    @Query("SELECT * FROM scanned_receipts WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    fun observeScannedReceipts(workspaceId: String): Flow<List<ScannedReceiptEntity>>

    @Query("SELECT * FROM scanned_receipts WHERE workspaceId = :workspaceId ORDER BY createdAtUtc DESC")
    suspend fun getScannedReceiptsSnapshot(workspaceId: String): List<ScannedReceiptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScannedReceipt(receipt: ScannedReceiptEntity)

    @Query("DELETE FROM scanned_receipts WHERE id = :id")
    suspend fun deleteScannedReceiptById(id: String)
}
