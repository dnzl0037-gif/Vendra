package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AccountEntity::class,
        WorkspaceEntity::class,
        ProductEntity::class,
        CustomerEntity::class,
        SupplierEntity::class,
        StaffEntity::class,
        SaleEntity::class,
        SaleLineItemEntity::class,
        PaymentEntity::class,
        InventoryMovementEntity::class,
        ExpenseEntity::class,
        InvoiceEntity::class,
        InvoiceLineItemEntity::class,
        InventoryTemplateEntity::class,
        ScannedReceiptEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class VendraDatabase : RoomDatabase() {
    abstract fun vendraDao(): VendraDao

    companion object {
        private const val DB_NAME = "vendra_local_store.db"

        /**
         * Non-destructive migration from schema v1 to v2.
         * Preserves all existing accounts, workspaces, products, sales, customers, suppliers, and movements.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN barcode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN serialNumber TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN imagePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN customFieldsJson TEXT NOT NULL DEFAULT '{}'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS inventory_templates (
                        id TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        name TEXT NOT NULL,
                        industryKey TEXT NOT NULL,
                        schemaJson TEXT NOT NULL,
                        isDefault INTEGER NOT NULL DEFAULT 0,
                        updatedAtUtc INTEGER NOT NULL,
                        FOREIGN KEY(workspaceId) REFERENCES workspaces(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_inventory_templates_workspaceId ON inventory_templates(workspaceId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS scanned_receipts (
                        id TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        classification TEXT NOT NULL,
                        merchantName TEXT NOT NULL,
                        receiptNumber TEXT NOT NULL DEFAULT '',
                        transactionDateUtc INTEGER NOT NULL,
                        paymentMethod TEXT NOT NULL DEFAULT 'CASH',
                        currency TEXT NOT NULL DEFAULT 'USD',
                        subtotalMinor INTEGER NOT NULL DEFAULT 0,
                        discountMinor INTEGER NOT NULL DEFAULT 0,
                        taxMinor INTEGER NOT NULL DEFAULT 0,
                        totalMinor INTEGER NOT NULL DEFAULT 0,
                        imagePath TEXT NOT NULL DEFAULT '',
                        rawOcrText TEXT NOT NULL DEFAULT '',
                        lineItemsJson TEXT NOT NULL DEFAULT '[]',
                        linkedRecordId TEXT,
                        createdAtUtc INTEGER NOT NULL,
                        FOREIGN KEY(workspaceId) REFERENCES workspaces(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_scanned_receipts_workspaceId ON scanned_receipts(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_scanned_receipts_createdAtUtc ON scanned_receipts(createdAtUtc)")
            }
        }

        @Volatile
        private var INSTANCE: VendraDatabase? = null

        fun getInstance(context: Context): VendraDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VendraDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    // Never use fallbackToDestructiveMigration so updates cannot silently wipe user records.
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
