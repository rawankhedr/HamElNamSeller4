package com.example.mytalabat.ui.products

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.mytalabat.data.model.Product
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.ProductRepository
import com.example.mytalabat.util.Resource
import com.example.mytalabat.util.S3Uploader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class ProductsViewModel(
    application: Application,
    private val authRepository: AuthRepository,
    private val productRepository: ProductRepository
) : AndroidViewModel(application) {

    private val _productsFlow = MutableStateFlow<Resource<List<Product>>>(Resource.Loading())
    val productsFlow: StateFlow<Resource<List<Product>>> = _productsFlow

    private val _updateState = MutableLiveData<Resource<Unit>>()
    val updateState: LiveData<Resource<Unit>> = _updateState

    private val _deleteState = MutableLiveData<Resource<Unit>>()
    val deleteState: LiveData<Resource<Unit>> = _deleteState

    init {
        S3Uploader.initialize(application)
    }

    fun loadProducts() {
        val shopId = authRepository.getCurrentUser()?.uid ?: return

        viewModelScope.launch {
            productRepository.getSellerProducts(shopId).collect { resource ->
                _productsFlow.value = resource
            }
        }
    }

    fun updateProduct(product: Product) {
        _updateState.value = Resource.Loading()

        viewModelScope.launch {
            val updates = mapOf(
                "productName" to product.productName,
                "description" to product.description,
                "productPrice" to product.productPrice,
                "quantityLeft" to product.quantityLeft,
                "category" to product.category,
                "isAvailable" to product.isAvailable
            )

            val result = productRepository.updateProduct(product.productId, updates)
            _updateState.postValue(result)
        }
    }

    fun updateProductWithNewImage(product: Product, imageUri: Uri) {
        _updateState.value = Resource.Loading()

        viewModelScope.launch {
            try {
                // Upload new image to S3
                Log.d("ProductsViewModel", "Uploading new product image...")
                val imageUrl = S3Uploader.uploadImage(
                    getApplication(),
                    imageUri,
                    "products"
                )
                Log.d("ProductsViewModel", "Image uploaded: $imageUrl")

                // Update product with new image URL and other fields
                val updates = mapOf(
                    "productName" to product.productName,
                    "description" to product.description,
                    "productPrice" to product.productPrice,
                    "quantityLeft" to product.quantityLeft,
                    "category" to product.category,
                    "isAvailable" to product.isAvailable,
                    "picURL" to imageUrl
                )

                val result = productRepository.updateProduct(product.productId, updates)
                _updateState.postValue(result)

            } catch (e: Exception) {
                Log.e("ProductsViewModel", "Error updating product with new image", e)
                _updateState.postValue(
                    Resource.Error(e.message ?: "Failed to update product image")
                )
            }
        }
    }

    fun deleteProduct(productId: String) {
        _deleteState.value = Resource.Loading()

        viewModelScope.launch {
            val result = productRepository.deleteProduct(productId)
            _deleteState.postValue(result)
        }
    }
}