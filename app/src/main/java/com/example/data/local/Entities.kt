package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object SaleStatus {
    const val PAID = "PAID"
    const val PARTIAL = "PARTIAL"
    const val UNPAID = "UNPAID"
    const val REFUNDED = "REFUNDED"
    const val CANCELLED = "CANCELLED"
}

object PaymentMethod {
    const val CASH = "CASH"
    const val ECOCASH = "ECOCASH"
    const val CARD = "CARD"
    const val BANK_TRANSFER = "BANK_TRANSFER"
    const val OTHER = "OTHER"

    val all = listOf(CASH, ECOCASH, CARD, BANK_TRANSFER, OTHER)

    fun label(code: String): String = when (code) {
        CASH -> "Cash"
        ECOCASH -> "EcoCash"
        CARD -> "Card"
        BANK_TRANSFER -> "Bank Transfer"
        else -> "Other"
    }
}

object MovementReason {
    const val INITIAL = "INITIAL"
    const val SALE = "SALE"
    const val RECEIVE = "RECEIVE"
    const val ADJUSTMENT = "ADJUSTMENT"
    const val DAMAGED = "DAMAGED"
    const val REFUND = "REFUND"
    const val TRANSFER = "TRANSFER"
}

object InvoiceType {
    const val INVOICE = "INVOICE"
    const val QUOTATION = "QUOTATION"
}

object InvoiceStatus {
    const val DRAFT = "DRAFT"
    const val SENT = "SENT"
    const val ACCEPTED = "ACCEPTED"
    const val PARTIAL = "PARTIAL"
    const val PAID = "PAID"
    const val OVERDUE = "OVERDUE"
    const val VOID = "VOID"
}

object StaffRole {
    const val OWNER = "OWNER"
    const val ADMIN = "ADMIN"
    const val MANAGER = "MANAGER"
    const val SALESPERSON = "SALESPERSON"
    const val INVENTORY_MANAGER = "INVENTORY_MANAGER"
    const val ACCOUNTANT = "ACCOUNTANT"

    val all = listOf(OWNER, ADMIN, MANAGER, SALESPERSON, INVENTORY_MANAGER, ACCOUNTANT)

    fun label(role: String): String = when (role) {
        OWNER -> "Owner"
        ADMIN -> "Admin"
        MANAGER -> "Manager"
        SALESPERSON -> "Salesperson"
        INVENTORY_MANAGER -> "Inventory Manager"
        ACCOUNTANT -> "Accountant"
        else -> role
    }

    fun summary(role: String): String = when (role) {
        OWNER -> "Full workspace control, backup & settings"
        ADMIN -> "Manage staff, sales, stock & reports"
        MANAGER -> "Oversee sales, expenses & inventory"
        SALESPERSON -> "Record sales, view catalogue & customers"
        INVENTORY_MANAGER -> "Stock receiving, adjustments & alerts"
        ACCOUNTANT -> "Financial reports, invoices & expenses"
        else -> "Custom local role"
    }
}

@Entity(
    tableName = "accounts",
    indices = [Index(value = ["email"], unique = true)]
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val email: String,
    val displayName: String,
    val phone: String,
    val passwordHash: String,
    val passwordSalt: String,
    val createdAtUtc: Long,
)

@Entity(
    tableName = "workspaces",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index("accountId")]
)
data class WorkspaceEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val name: String,
    val businessType: String,
    val baseCurrency: String = "USD",
    val secondaryCurrency: String = "ZiG",
    val exchangeRateMicros: Long = 26_500_000L, // Configurable; default planning placeholder
    val taxEnabled: Boolean = false,
    val taxLabel: String = "VAT",
    val taxRateBasisPoints: Int = 1500, // 15.00%
    val phone: String = "",
    val address: String = "",
    val receiptFooter: String = "Thank you for your business. Powered by VENDRA.",
    val nextSaleNumber: Int = 1001,
    val nextInvoiceNumber: Int = 2001,
    val isDemo: Boolean = false,
    val createdAtUtc: Long,
)

@Entity(
    tableName = "products",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId"), Index(value = ["workspaceId", "sku"])]
)
data class ProductEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val name: String,
    val description: String = "",
    val category: String = "General",
    val sku: String = "",
    val isService: Boolean = false,
    val costMinor: Long = 0L,
    val priceMinor: Long = 0L,
    val currency: String = "USD",
    val unit: String = "pcs",
    val stockQty: Int = 0,
    val lowStockThreshold: Int = 5,
    val durationMinutes: Int = 0,
    val supplierName: String = "",
    val barcode: String = "",
    val serialNumber: String = "",
    val imagePath: String = "",
    val customFieldsJson: String = "{}",
    val isArchived: Boolean = false,
    val createdAtUtc: Long,
)

@Entity(
    tableName = "customers",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId"), Index(value = ["workspaceId", "phone"])]
)
data class CustomerEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val name: String,
    val phone: String = "",
    val email: String = "",
    val category: String = "Regular",
    val notes: String = "",
    val createdAtUtc: Long,
)

@Entity(
    tableName = "suppliers",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId")]
)
data class SupplierEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val name: String,
    val phone: String = "",
    val email: String = "",
    val category: String = "Wholesale",
    val notes: String = "",
    val createdAtUtc: Long,
)

@Entity(
    tableName = "staff",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId")]
)
data class StaffEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val name: String,
    val phone: String = "",
    val role: String = StaffRole.SALESPERSON,
    val isActive: Boolean = true,
    val createdAtUtc: Long,
)

@Entity(
    tableName = "sales",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId"), Index("customerId"), Index("createdAtUtc")]
)
data class SaleEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val receiptNumber: String,
    val customerId: String? = null,
    val customerNameSnapshot: String = "Walk-in Customer",
    val currency: String,
    val subtotalMinor: Long,
    val discountMinor: Long = 0L,
    val taxMinor: Long = 0L,
    val totalMinor: Long,
    val paidMinor: Long,
    val status: String,
    val notes: String = "",
    val createdAtUtc: Long,
)

@Entity(
    tableName = "sale_line_items",
    foreignKeys = [
        ForeignKey(
            entity = SaleEntity::class,
            parentColumns = ["id"],
            childColumns = ["saleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("saleId"), Index("productId")]
)
data class SaleLineItemEntity(
    @PrimaryKey val id: String,
    val saleId: String,
    val productId: String? = null,
    val nameSnapshot: String,
    val quantity: Int,
    val unitPriceMinor: Long,
    val unitCostMinor: Long,
    val lineTotalMinor: Long,
    val isService: Boolean = false,
)

@Entity(
    tableName = "payments",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = SaleEntity::class,
            parentColumns = ["id"],
            childColumns = ["saleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId"), Index("saleId"), Index("createdAtUtc")]
)
data class PaymentEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val saleId: String,
    val amountMinor: Long,
    val currency: String,
    val method: String,
    val reference: String = "",
    val note: String = "",
    val createdAtUtc: Long,
)

@Entity(
    tableName = "inventory_movements",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId"), Index("productId"), Index("createdAtUtc")]
)
data class InventoryMovementEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val productId: String,
    val deltaQty: Int,
    val reason: String,
    val note: String = "",
    val referenceId: String? = null,
    val createdAtUtc: Long,
)

@Entity(
    tableName = "expenses",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId"), Index("expenseDateUtc")]
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val category: String,
    val description: String,
    val amountMinor: Long,
    val currency: String,
    val paymentMethod: String,
    val payee: String = "",
    val notes: String = "",
    val expenseDateUtc: Long,
    val createdAtUtc: Long,
)

@Entity(
    tableName = "invoices",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId"), Index("customerId")]
)
data class InvoiceEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val docNumber: String,
    val type: String, // INVOICE or QUOTATION
    val customerId: String? = null,
    val customerNameSnapshot: String,
    val currency: String,
    val subtotalMinor: Long,
    val discountMinor: Long = 0L,
    val taxMinor: Long = 0L,
    val totalMinor: Long,
    val paidMinor: Long = 0L,
    val dueDateUtc: Long,
    val status: String,
    val notes: String = "",
    val createdAtUtc: Long,
)

@Entity(
    tableName = "invoice_line_items",
    foreignKeys = [
        ForeignKey(
            entity = InvoiceEntity::class,
            parentColumns = ["id"],
            childColumns = ["invoiceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("invoiceId")]
)
data class InvoiceLineItemEntity(
    @PrimaryKey val id: String,
    val invoiceId: String,
    val productId: String? = null,
    val nameSnapshot: String,
    val quantity: Int,
    val unitPriceMinor: Long,
    val lineTotalMinor: Long,
)

object ReceiptClassification {
    const val SALE = "SALE"
    const val PURCHASE = "PURCHASE"
    const val EXPENSE = "EXPENSE"

    val all = listOf(SALE, PURCHASE, EXPENSE)

    fun label(code: String): String = when (code) {
        SALE -> "Sales receipt"
        PURCHASE -> "Purchase receipt"
        EXPENSE -> "Expense receipt"
        else -> code
    }
}

@Entity(
    tableName = "inventory_templates",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId")]
)
data class InventoryTemplateEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val name: String,
    val industryKey: String,
    val schemaJson: String,
    val isDefault: Boolean = false,
    val updatedAtUtc: Long,
)

@Entity(
    tableName = "scanned_receipts",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("workspaceId"), Index("createdAtUtc")]
)
data class ScannedReceiptEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val classification: String, // SALE, PURCHASE, EXPENSE
    val merchantName: String,
    val receiptNumber: String = "",
    val transactionDateUtc: Long,
    val paymentMethod: String = PaymentMethod.CASH,
    val currency: String = "USD",
    val subtotalMinor: Long = 0L,
    val discountMinor: Long = 0L,
    val taxMinor: Long = 0L,
    val totalMinor: Long = 0L,
    val imagePath: String = "",
    val rawOcrText: String = "",
    val lineItemsJson: String = "[]",
    val linkedRecordId: String? = null,
    val createdAtUtc: Long,
)
