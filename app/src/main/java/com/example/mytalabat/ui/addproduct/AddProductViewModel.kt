package com.example.mytalabat.ui.addproduct

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.mytalabat.data.model.Product
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.ProductRepository
import com.example.mytalabat.data.repository.UserRepository
import com.example.mytalabat.util.Resource
import com.example.mytalabat.util.S3Uploader
import kotlinx.coroutines.launch

class AddProductViewModel(
    application: Application,
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
    private val productRepository: ProductRepository
) : AndroidViewModel(application) {

    private val _addProductState = MutableLiveData<Resource<String>>()
    val addProductState: LiveData<Resource<String>> = _addProductState

    init {
        S3Uploader.initialize(application)
    }

    fun addProduct(
        name: String,
        description: String,
        price: Double,
        quantity: Int,
        category: String,
        imageUri: Uri
    ) {
        _addProductState.value = Resource.Loading()

        viewModelScope.launch {
            try {
                val userId = authRepository.getCurrentUser()?.uid
                    ?: throw Exception("User not logged in")

                // Get user profile for shop name
                val profileResult = userRepository.getUserProfile(userId)
                val shopName = when (profileResult) {
                    is Resource.Success -> profileResult.data?.name ?: "My Shop"
                    else -> "My Shop"
                }

                // Upload image to S3
                Log.d("AddProductViewModel", "Uploading image...")
                val imageUrl = S3Uploader.uploadImage(
                    getApplication(),
                    imageUri,
                    "products"
                )
                Log.d("AddProductViewModel", "Image uploaded: $imageUrl")

                // Create product
                val product = Product(
                    productName = name,
                    description = description,
                    picURL = imageUrl,
                    productPrice = price,
                    quantityLeft = quantity,
                    shopId = userId,
                    shopName = shopName,
                    category = category,
                    isAvailable = true
                )

                // Add to Firebase
                val result = productRepository.addProduct(product)
                _addProductState.postValue(result)

            } catch (e: Exception) {
                Log.e("AddProductViewModel", "Error adding product", e)
                _addProductState.postValue(
                    Resource.Error(e.message ?: "Failed to add product")
                )
            }
        }
    }
}