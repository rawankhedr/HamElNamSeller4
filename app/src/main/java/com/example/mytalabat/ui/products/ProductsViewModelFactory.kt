package com.example.mytalabat.ui.products

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.ProductRepository

class ProductsViewModelFactory(
    private val authRepository: AuthRepository,
    private val productRepository: ProductRepository
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ProductsViewModel::class.java)) {
            // Get application from the AndroidViewModel
            throw IllegalStateException("ProductsViewModelFactory needs Application context")
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

// Updated factory that accepts Application
class ProductsViewModelFactoryWithApp(
    private val application: Application,
    private val authRepository: AuthRepository,
    private val productRepository: ProductRepository
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ProductsViewModel::class.java)) {
            return ProductsViewModel(application, authRepository, productRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}