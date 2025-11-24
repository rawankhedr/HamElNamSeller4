package com.example.mytalabat.ui.products

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.example.mytalabat.data.model.Product
import com.example.mytalabat.data.remote.FirebaseDataSource
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.ProductRepository
import com.example.mytalabat.databinding.FragmentProductsBinding
import com.example.mytalabat.ui.addproduct.AddProductFragment
import com.example.mytalabat.util.Resource
import com.example.mytalabat.util.SnackbarHelper
import kotlinx.coroutines.launch

class ProductsFragment : Fragment() {
    private var _binding: FragmentProductsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ProductsViewModel by viewModels {
        ProductsViewModelFactoryWithApp(
            requireActivity().application,
            AuthRepository(FirebaseDataSource()),
            ProductRepository()
        )
    }

    private lateinit var productAdapter: ProductAdapter
    private val checkedProducts = mutableSetOf<String>() // Track which products we've alerted for

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProductsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupRecyclerView()
        setupObservers()
        setupListeners()
        viewModel.loadProducts()
    }

    private fun setupRecyclerView() {
        productAdapter = ProductAdapter(
            onEditClick = { product ->
                EditProductDialog.show(this, product) { updatedProduct, imageUri ->
                    // If image was changed, upload it first
                    if (imageUri != null) {
                        viewModel.updateProductWithNewImage(updatedProduct, imageUri)
                    } else {
                        // No image change, just update other fields
                        viewModel.updateProduct(updatedProduct)
                    }
                }
            },
            onDeleteClick = { product ->
                viewModel.deleteProduct(product.productId)
            }
        )

        binding.rvProducts.apply {
            layoutManager = GridLayoutManager(requireContext(), 2)
            adapter = productAdapter
        }
    }

    private fun setupObservers() {
        lifecycleScope.launch {
            viewModel.productsFlow.collect { resource ->
                when (resource) {
                    is Resource.Loading -> {
                        binding.progressBar.visibility = View.VISIBLE
                        binding.tvEmpty.visibility = View.GONE
                    }
                    is Resource.Success -> {
                        binding.progressBar.visibility = View.GONE
                        val products = resource.data ?: emptyList()

                        if (products.isEmpty()) {
                            binding.tvEmpty.visibility = View.VISIBLE
                            binding.rvProducts.visibility = View.GONE
                        } else {
                            binding.tvEmpty.visibility = View.GONE
                            binding.rvProducts.visibility = View.VISIBLE
                            productAdapter.submitList(products)

                            // Check for stock alerts
                            checkProductStockLevels(products)
                        }
                    }
                    is Resource.Error -> {
                        binding.progressBar.visibility = View.GONE
                        Toast.makeText(context, resource.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        viewModel.updateState.observe(viewLifecycleOwner) { resource ->
            when (resource) {
                is Resource.Loading -> {
                    binding.progressBar.visibility = View.VISIBLE
                }
                is Resource.Success -> {
                    binding.progressBar.visibility = View.GONE
                    Toast.makeText(context, "Product updated!", Toast.LENGTH_SHORT).show()
                }
                is Resource.Error -> {
                    binding.progressBar.visibility = View.GONE
                    Toast.makeText(context, resource.message, Toast.LENGTH_LONG).show()
                }
            }
        }

        viewModel.deleteState.observe(viewLifecycleOwner) { resource ->
            when (resource) {
                is Resource.Loading -> {
                    binding.progressBar.visibility = View.VISIBLE
                }
                is Resource.Success -> {
                    binding.progressBar.visibility = View.GONE
                    Toast.makeText(context, "Product deleted!", Toast.LENGTH_SHORT).show()
                }
                is Resource.Error -> {
                    binding.progressBar.visibility = View.GONE
                    Toast.makeText(context, resource.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun checkProductStockLevels(products: List<Product>) {
        for (product in products) {
            val key = "${product.productId}_${product.quantityLeft}"

            // Only alert once per product per stock level
            if (!checkedProducts.contains(key)) {
                checkedProducts.add(key)

                when {
                    product.quantityLeft == 0 -> {
                        // Out of stock alert
                        view?.let { v ->
                            SnackbarHelper.showOutOfStockSnackbar(v, product.productName)
                        }
                    }
                    product.quantityLeft in 1..5 -> {
                        // Low stock alert
                        view?.let { v ->
                            SnackbarHelper.showLowStockSnackbar(v, product.productName, product.quantityLeft)
                        }
                    }
                }
            }
        }
    }

    private fun setupListeners() {
        binding.fabAddProduct.setOnClickListener {
            parentFragmentManager.beginTransaction()
                .replace(android.R.id.content, AddProductFragment())
                .addToBackStack(null)
                .commit()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        EditProductDialog.handleActivityResult(requestCode, resultCode, data)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        checkedProducts.clear()
        _binding = null
    }
}