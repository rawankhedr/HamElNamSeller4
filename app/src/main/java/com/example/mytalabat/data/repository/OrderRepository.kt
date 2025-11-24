package com.example.mytalabat.data.repository

import android.util.Log
import com.example.mytalabat.data.model.Order
import com.example.mytalabat.util.Resource
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

class OrderRepository {
    companion object {
        private const val TAG = "OrderRepository"
        private const val FIREBASE_TIMEOUT = 10000L // 10 seconds
    }

    private val database = FirebaseDatabase.getInstance(
        "https://mytalabat2-default-rtdb.europe-west1.firebasedatabase.app"
    ).apply {
        try {
            setPersistenceEnabled(true)// Cache data locally for offline access
        } catch (e: Exception) {
            Log.w(TAG, "Persistence already enabled", e)
        }
    }

    fun getSellerOrders(shopId: String): Flow<Resource<List<Order>>> = callbackFlow {
        trySend(Resource.Loading())
        // Query orders filtered by shopId
        val ordersRef = database.getReference("orders")
            .orderByChild("shopId")
            .equalTo(shopId)

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                try {
                    val orders = mutableListOf<Order>()
                    var parsedCount = 0
                    // Parse each order from Firebase snapshot
                    for (orderSnapshot in snapshot.children) {
                        try {
                            orderSnapshot.getValue(Order::class.java)?.let { order ->
                                orders.add(order)
                                parsedCount++
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error parsing order: ${orderSnapshot.key}", e)
                        }
                    }
                    Log.d(TAG, "Parsed $parsedCount orders from ${snapshot.childrenCount} snapshots")
                    // Sort by newest first for better UX
                    orders.sortByDescending { it.createdAt }
                    trySend(Resource.Success(orders))
                } catch (e: Exception) {
                    Log.e(TAG, "Error processing orders", e)
                    trySend(Resource.Error("Error processing orders: ${e.message}"))
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Firebase listener cancelled: ${error.message}")
                trySend(Resource.Error(error.message))
            }
        }

        ordersRef.addValueEventListener(listener)
        // Clean up listener when Flow is cancelled
        awaitClose {
            Log.d(TAG, "Removing Firebase listener for shop: $shopId")
            ordersRef.removeEventListener(listener)
        }
    }

    suspend fun updateOrderStatus(orderId: String, status: String): Resource<Unit> {
        return try {
            withTimeout(FIREBASE_TIMEOUT) {
                database.getReference("orders")
                    .child(orderId)
                    .child("status")
                    .setValue(status)
                    .await()
                Log.d(TAG, "Order $orderId status updated to $status")
                Resource.Success(Unit)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update order status for $orderId", e)
            Resource.Error(e.message ?: "Failed to update order status")
        }
    }

    suspend fun updateOrderFields(orderId: String, updates: Map<String, Any>): Resource<Unit> {
        return try {
            withTimeout(FIREBASE_TIMEOUT) {
                database.getReference("orders")
                    .child(orderId)
                    .updateChildren(updates)
                    .await()
                Log.d(TAG, "Order $orderId fields updated: $updates")
                Resource.Success(Unit)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update order fields for $orderId", e)
            Resource.Error(e.message ?: "Failed to update order fields")
        }
    }

    /**
     * ✅ FIXED: Now properly checks if available quantity >= quantity needed
     */
    suspend fun checkInventoryAvailability(
        productId: String,
        quantityNeeded: Int
    ): Resource<Boolean> {
        return try {
            withTimeout(FIREBASE_TIMEOUT) {
                val productRef = database.getReference("products").child(productId)
                val snapshot = productRef.get().await()
// Read current inventory data from Firebase
                val currentQuantity = snapshot.child("quantityLeft").getValue(Int::class.java) ?: 0
                val isAvailable = snapshot.child("isAvailable").getValue(Boolean::class.java) ?: false

                //CRITICAL FIX: Check both availability AND sufficient quantity
                when {
                    !isAvailable -> {
                        Log.w(TAG, "Product $productId: marked as unavailable")
                        Resource.Error("Product is not available")
                    }
                    currentQuantity < quantityNeeded -> {
                        //this is the key check that prevents overselling!
                        Log.w(TAG, "Product $productId: insufficient stock (available: $currentQuantity, needed: $quantityNeeded)")
                        Resource.Error("Insufficient inventory. Available: $currentQuantity, Needed: $quantityNeeded")
                    }
                    else -> {
                        Log.d(TAG, "Product $productId: stock OK (available: $currentQuantity, needed: $quantityNeeded)")
                        Resource.Success(true)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check inventory for $productId", e)
            Resource.Error(e.message ?: "Failed to check inventory")
        }
    }

    suspend fun updateProductQuantity(productId: String, quantityOrdered: Int): Resource<Unit> {
        return try {
            withTimeout(FIREBASE_TIMEOUT) {
                val productRef = database.getReference("products").child(productId)
                val snapshot = productRef.get().await()
                val currentQuantity = snapshot.child("quantityLeft").getValue(Int::class.java) ?: 0
                // Calculate new quantity, ensure it never goes negative
                val newQuantity = (currentQuantity - quantityOrdered).coerceAtLeast(0)
// Update both quantity and availability in one operation
                val updates = hashMapOf<String, Any>(
                    "quantityLeft" to newQuantity,
                    "isAvailable" to (newQuantity > 0)
                )

                productRef.updateChildren(updates).await()
                Log.d(TAG, "Product $productId: quantity updated from $currentQuantity to $newQuantity")
                Resource.Success(Unit)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update product quantity for $productId", e)
            Resource.Error(e.message ?: "Failed to update product quantity")
        }
    }

    suspend fun getProductDetails(productId: String): Resource<Pair<String, Int>> {
        return try {
            withTimeout(FIREBASE_TIMEOUT) {
                val productRef = database.getReference("products").child(productId)
                val snapshot = productRef.get().await()
                val productName = snapshot.child("productName").getValue(String::class.java) ?: ""
                val quantityLeft = snapshot.child("quantityLeft").getValue(Int::class.java) ?: 0
                Log.d(TAG, "Product $productId details: $productName, quantity: $quantityLeft")
                Resource.Success(Pair(productName, quantityLeft))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get product details for $productId", e)
            Resource.Error(e.message ?: "Failed to get product details")
        }
    }

    suspend fun checkMultipleProductsInventory(
        productChecks: List<Pair<String, Int>>
    ): Resource<Map<String, Boolean>> {
        return try {
            withTimeout(FIREBASE_TIMEOUT * 2) {
                val results = mutableMapOf<String, Boolean>()
                for ((productId, quantityNeeded) in productChecks) {
                    val checkResult = checkInventoryAvailability(productId, quantityNeeded)
                    results[productId] = checkResult is Resource.Success
                }
                Resource.Success(results)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check multiple products inventory", e)
            Resource.Error(e.message ?: "Failed to check inventory")
        }
    }

    suspend fun fixProductAvailability(productId: String): Resource<Unit> {
        return try {
            withTimeout(FIREBASE_TIMEOUT) {
                val productRef = database.getReference("products").child(productId)
                val snapshot = productRef.get().await()
                val quantityLeft = snapshot.child("quantityLeft").getValue(Int::class.java) ?: 0
                val shouldBeAvailable = quantityLeft > 0
                productRef.child("isAvailable").setValue(shouldBeAvailable).await()
                Log.d(TAG, "Product $productId availability fixed: $shouldBeAvailable")
                Resource.Success(Unit)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fix product availability for $productId", e)
            Resource.Error(e.message ?: "Failed to fix product availability")
        }
    }
    /**
     * Enables Firebase data synchronization for offline support.
     * Keeps local cache in sync with server.
     */

    fun keepAlive() {
        try {
            database.reference.keepSynced(true)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to enable keepSynced", e)
        }
    }
    /**
     * Disables Firebase data synchronization.
     * Call when app goes to background to save resources.
     */
    fun disableKeepAlive() {
        try {
            database.reference.keepSynced(false)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to disable keepSynced", e)
        }
    }
}