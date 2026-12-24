package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
    ],
    version = 1,
    exportSchema = false,
)
abstract class VendraDatabase : RoomDatabase() {
    abstract fun vendraDao(): VendraDao

    companion object {
        private const val DB_NAME = "vendra_local_store.db"

        @Volatile
        private var INSTANCE: VendraDatabase? = null

        fun getInstance(context: Context): VendraDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VendraDatabase::class.java,
                    DB_NAME
                )
                    // Never use fallbackToDestructiveMigration so updates cannot silently wipe user records.
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
