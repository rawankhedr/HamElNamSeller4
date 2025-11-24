package com.example.mytalabat.ui.addproduct

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.ProductRepository
import com.example.mytalabat.data.repository.UserRepository

class AddProductViewModelFactory(
    private val application: Application,
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
    private val productRepository: ProductRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AddProductViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return AddProductViewModel(
                application,
                authRepository,
                userRepository,
                productRepository
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}