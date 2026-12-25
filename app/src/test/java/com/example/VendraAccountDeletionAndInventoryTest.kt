package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.auth.PendingWorkspaceDraft
import com.example.auth.RemoteAccountDeleteResult
import com.example.auth.SupabaseOAuthClient
import com.example.data.local.CustomerEntity
import com.example.data.local.ExpenseEntity
import com.example.data.local.PaymentMethod
import com.example.data.local.ProductEntity
import com.example.data.local.SaleEntity
import com.example.data.local.SaleLineItemEntity
import com.example.data.local.SaleStatus
import com.example.data.local.VendraDatabase
import com.example.data.repository.VendraRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VendraAccountDeletionAndInventoryTest {

    private fun buildClient(handler: (Request) -> Response): SupabaseOAuthClient {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
        return SupabaseOAuthClient(
            supabaseUrl = "https://vvpgexianmenycsqayur.supabase.co",
            redirectUri = "com.aistudio.vendra.bzklmq://auth/callback",
            anonKey = "public-anon-test-key",
            httpClient = okHttp,
        )
    }

    private fun response(req: Request, code: Int, body: String = "{}"): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Status $code")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun deleteAccountCompletely_removesOnlyTargetAccountAndCascadesAllData() = runTest {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            VendraDatabase::class.java,
        ).allowMainThreadQueries().build()

        try {
            val repo = VendraRepository(db)
            val dao = db.vendraDao()
            val now = System.currentTimeMillis()

            // Create Alice & Bob accounts with workspaces and rich child records
            val aliceDraft = PendingWorkspaceDraft("Alice", "alice@shop.co.zw", "", "Alice Mart", "Retail", "USD", false)
            val bobDraft = PendingWorkspaceDraft("Bob", "bob@shop.co.zw", "", "Bob Hardware", "Hardware", "USD", false)

            val (aliceAcc, aliceWsList) = repo.linkOrCreateVerifiedAccount("alice@shop.co.zw", "Alice", aliceDraft).getOrThrow()
            val (bobAcc, bobWsList) = repo.linkOrCreateVerifiedAccount("bob@shop.co.zw", "Bob", bobDraft).getOrThrow()
            val aliceWs = aliceWsList.first()
            val bobWs = bobWsList.first()

            repo.saveProduct(
                ProductEntity(
                    id = "p-alice",
                    workspaceId = aliceWs.id,
                    name = "Alice Oil",
                    category = "Groceries",
                    priceMinor = 400,
                    costMinor = 250,
                    stockQty = 5,
                    imagePath = "/data/user/0/com.example/files/alice_oil.jpg",
                    createdAtUtc = now,
                )
            )
            dao.upsertCustomer(CustomerEntity("c-alice", aliceWs.id, "Alice Buyer", "+263771000001", "", "Regular", "", now))
            dao.insertSale(
                SaleEntity("s-alice", aliceWs.id, "RCP-1", null, "Alice Buyer", "USD", 400, 0, 0, 400, 400, SaleStatus.PAID, "", now)
            )
            dao.insertSaleLineItems(
                listOf(SaleLineItemEntity("sl-alice", "s-alice", "p-alice", "Alice Oil", 1, 400, 250, 400, false))
            )
            dao.upsertExpense(
                ExpenseEntity("e-alice", aliceWs.id, "Rent", "Shop rent", 10_000, "USD", PaymentMethod.CASH, "", "", now, now)
            )

            repo.saveProduct(
                ProductEntity(
                    id = "p-bob",
                    workspaceId = bobWs.id,
                    name = "Bob Hammer",
                    category = "Tools",
                    priceMinor = 1500,
                    costMinor = 900,
                    stockQty = 10,
                    createdAtUtc = now,
                )
            )

            // Delete Alice completely
            val deletedImagePaths = repo.deleteAccountCompletely(aliceAcc.id).getOrThrow()
            assertEquals(listOf("/data/user/0/com.example/files/alice_oil.jpg"), deletedImagePaths)

            // Alice and ALL her records must be completely gone
            assertNull(repo.getAccountByEmail("alice@shop.co.zw"))
            assertNull(repo.getWorkspaceById(aliceWs.id))
            assertTrue(dao.getProductsSnapshot(aliceWs.id).isEmpty())
            assertTrue(dao.getCustomersSnapshot(aliceWs.id).isEmpty())
            assertTrue(dao.getSalesSnapshot(aliceWs.id).isEmpty())
            assertTrue(dao.getExpensesSnapshot(aliceWs.id).isEmpty())

            // Bob and ALL his records must remain untouched
            assertNotNull(repo.getAccountByEmail("bob@shop.co.zw"))
            assertEquals(bobAcc.id, repo.getAccountByEmail("bob@shop.co.zw")!!.id)
            assertEquals(1, dao.getProductsSnapshot(bobWs.id).size)
            assertEquals("Bob Hammer", dao.getProductsSnapshot(bobWs.id).first().name)

            // Alice can re-create her account cleanly using the same email
            val (recreated, recreatedWs) = repo.linkOrCreateVerifiedAccount("alice@shop.co.zw", "Alice New", aliceDraft).getOrThrow()
            assertNotNull(recreated)
            assertTrue(recreated.id != aliceAcc.id)
            assertEquals(1, recreatedWs.size)
            assertTrue(dao.getProductsSnapshot(recreatedWs.first().id).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun inventoryDaoQueries_filterLowStockCategoriesAndExcludeServicesOrArchived() = runTest {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            VendraDatabase::class.java,
        ).allowMainThreadQueries().build()

        try {
            val repo = VendraRepository(db)
            val now = System.currentTimeMillis()
            val draft = PendingWorkspaceDraft("Owner", "inv@shop.co.zw", "", "Inv Shop", "Retail", "USD", false)
            val (_, wsList) = repo.linkOrCreateVerifiedAccount("inv@shop.co.zw", "Owner", draft).getOrThrow()
            val wsId = wsList.first().id

            repo.saveProduct(ProductEntity("1", wsId, "Sugar 2kg", category = "Groceries", stockQty = 2, lowStockThreshold = 5, createdAtUtc = now))
            repo.saveProduct(ProductEntity("2", wsId, "Cooking Oil", category = "Groceries", stockQty = 0, lowStockThreshold = 4, createdAtUtc = now))
            repo.saveProduct(ProductEntity("3", wsId, "Juice 1L", category = "Beverages", stockQty = 20, lowStockThreshold = 5, createdAtUtc = now))
            repo.saveProduct(ProductEntity("4", wsId, "Delivery", category = "Services", isService = true, stockQty = 0, lowStockThreshold = 5, createdAtUtc = now))
            repo.saveProduct(ProductEntity("5", wsId, "Old Item", category = "ArchiveCat", stockQty = 0, lowStockThreshold = 5, isArchived = true, createdAtUtc = now))

            val lowStock = repo.observeLowStockProducts(wsId).first()
            assertEquals(listOf("Cooking Oil", "Sugar 2kg"), lowStock.map { it.name })

            val categories = repo.observeProductCategories(wsId).first()
            assertEquals(listOf("Beverages", "Groceries", "Services"), categories)

            val beverages = repo.observeProductsByCategory(wsId, "beverages").first()
            assertEquals(listOf("Juice 1L"), beverages.map { it.name })
        } finally {
            db.close()
        }
    }

    @Test
    fun deleteOwnAccount_mapsHttpResponsesAccuratelyWithoutServiceKey() = runTest {
        var mode = 204
        var authHeader = ""
        val client = buildClient { req ->
            authHeader = req.header("Authorization").orEmpty()
            when (mode) {
                204 -> response(req, 204, "")
                404 -> response(req, 404, """{"message":"Could not find the function public.delete_own_account"}""")
                else -> response(req, 401, """{"message":"Invalid JWT"}""")
            }
        }

        val ok = client.deleteOwnAccount("user_jwt_token")
        assertTrue(ok is RemoteAccountDeleteResult.Deleted)
        assertEquals("Bearer user_jwt_token", authHeader)

        mode = 404
        val missing = client.deleteOwnAccount("user_jwt_token")
        assertTrue(missing is RemoteAccountDeleteResult.EndpointUnavailable)

        mode = 401
        val fail = client.deleteOwnAccount("user_jwt_token")
        assertTrue(fail is RemoteAccountDeleteResult.Failed)
    }
}
