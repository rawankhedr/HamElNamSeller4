package com.example.mytalabat.data.repository

import android.util.Log
import com.example.mytalabat.data.model.Product
import com.example.mytalabat.util.Constants
import com.example.mytalabat.util.Resource
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class ProductRepository {
    private val database: FirebaseDatabase by lazy {
        FirebaseDatabase.getInstance(
            "https://mytalabat2-default-rtdb.europe-west1.firebasedatabase.app"
        )
    }

    suspend fun addProduct(product: Product): Resource<String> {
        return withContext(Dispatchers.IO) {
            try {
                val productRef = database.getReference(Constants.PRODUCTS_REF).push()
                val productId = productRef.key ?: throw Exception("Failed to generate product ID")

                // Ensure availability is set correctly based on quantity
                val isAvailable = product.quantityLeft > 0
                val productWithId = product.copy(
                    productId = productId,
                    isAvailable = isAvailable
                )

                productRef.setValue(productWithId.toMap()).await()
                Log.d("ProductRepository", "Product added: $productId with availability: $isAvailable")
                Resource.Success(productId)
            } catch (e: Exception) {
                Log.e("ProductRepository", "Error adding product", e)
                Resource.Error(e.message ?: "Failed to add product")
            }
        }
    }

    suspend fun updateProduct(productId: String, updates: Map<String, Any>): Resource<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                val mutableUpdates = updates.toMutableMap()

                // If quantity is being updated, ensure availability is also updated
                if (mutableUpdates.containsKey("quantityLeft")) {
                    val quantity = mutableUpdates["quantityLeft"] as? Int ?: 0
                    mutableUpdates["isAvailable"] = quantity > 0
                    Log.d("ProductRepository", "Updating availability: ${quantity > 0} for quantity: $quantity")
                }

                database.getReference(Constants.PRODUCTS_REF)
                    .child(productId)
                    .updateChildren(mutableUpdates)
                    .await()

                Log.d("ProductRepository", "Product updated: $productId")
                Resource.Success(Unit)
            } catch (e: Exception) {
                Log.e("ProductRepository", "Error updating product", e)
                Resource.Error(e.message ?: "Failed to update product")
            }
        }
    }

    suspend fun deleteProduct(productId: String): Resource<Unit> {
        return withContext(Dispatchers.IO) {
            try {
                database.getReference(Constants.PRODUCTS_REF)
                    .child(productId)
                    .removeValue()
                    .await()
                Log.d("ProductRepository", "Product deleted: $productId")
                Resource.Success(Unit)
            } catch (e: Exception) {
                Log.e("ProductRepository", "Error deleting product", e)
                Resource.Error(e.message ?: "Failed to delete product")
            }
        }
    }

    fun getSellerProducts(shopId: String): Flow<Resource<List<Product>>> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                try {
                    val products = mutableListOf<Product>()
                    for (productSnapshot in snapshot.children) {
                        val product = productSnapshot.getValue(Product::class.java)
                        if (product != null && product.shopId == shopId) {
                            // Ensure availability matches quantity
                            val correctedProduct = product.copy(
                                isAvailable = product.quantityLeft > 0
                            )
                            products.add(correctedProduct)
                        }
                    }
                    products.sortByDescending { it.createdAt }
                    Log.d("ProductRepository", "Loaded ${products.size} products")
                    trySend(Resource.Success(products))
                } catch (e: Exception) {
                    Log.e("ProductRepository", "Error parsing products", e)
                    trySend(Resource.Error(e.message ?: "Failed to load products"))
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e("ProductRepository", "Database error: ${error.message}")
                trySend(Resource.Error(error.message))
            }
        }

        val ref = database.getReference(Constants.PRODUCTS_REF)
        ref.addValueEventListener(listener)

        awaitClose { ref.removeEventListener(listener) }
    }
}