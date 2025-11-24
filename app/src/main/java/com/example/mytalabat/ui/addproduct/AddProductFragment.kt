package com.example.mytalabat.ui.addproduct

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.bumptech.glide.Glide
import com.example.mytalabat.R
import com.example.mytalabat.data.remote.FirebaseDataSource
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.ProductRepository
import com.example.mytalabat.data.repository.UserRepository
import com.example.mytalabat.databinding.FragmentAddProductBinding
import com.example.mytalabat.util.Resource

class AddProductFragment : Fragment() {
    private var _binding: FragmentAddProductBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AddProductViewModel by viewModels {
        val dataSource = FirebaseDataSource()
        AddProductViewModelFactory(
            requireActivity().application,
            AuthRepository(dataSource),
            UserRepository(dataSource),
            ProductRepository()
        )
    }

    private var selectedImageUri: Uri? = null

    private val imagePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                selectedImageUri = uri
                Glide.with(this)
                    .load(uri)
                    .centerCrop()
                    .into(binding.ivProductPreview)
                binding.tvSelectImage.text = "Image selected"
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAddProductBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupObservers()
        setupListeners()
    }

    private fun setupObservers() {
        viewModel.addProductState.observe(viewLifecycleOwner) { resource ->
            when (resource) {
                is Resource.Loading -> {
                    showLoading(true)
                }
                is Resource.Success -> {
                    showLoading(false)
                    Toast.makeText(context, "Product added successfully!", Toast.LENGTH_SHORT).show()
                    parentFragmentManager.popBackStack()
                }
                is Resource.Error -> {
                    showLoading(false)
                    Toast.makeText(context, resource.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun setupListeners() {
        binding.btnSelectImage.setOnClickListener {
            openImagePicker()
        }

        binding.ivProductPreview.setOnClickListener {
            openImagePicker()
        }

        binding.btnAddProduct.setOnClickListener {
            validateAndAddProduct()
        }

        binding.btnCancel.setOnClickListener {
            parentFragmentManager.popBackStack()
        }
    }

    private fun openImagePicker() {
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        intent.type = "image/*"
        imagePickerLauncher.launch(intent)
    }

    private fun validateAndAddProduct() {
        val name = binding.etProductName.text.toString().trim()
        val description = binding.etDescription.text.toString().trim()
        val priceStr = binding.etPrice.text.toString().trim()
        val quantityStr = binding.etQuantity.text.toString().trim()
        val category = binding.etCategory.text.toString().trim()

        when {
            name.isEmpty() -> {
                binding.etProductName.error = "Required"
                return
            }
            description.isEmpty() -> {
                binding.etDescription.error = "Required"
                return
            }
            priceStr.isEmpty() -> {
                binding.etPrice.error = "Required"
                return
            }
            quantityStr.isEmpty() -> {
                binding.etQuantity.error = "Required"
                return
            }
            category.isEmpty() -> {
                binding.etCategory.error = "Required"
                return
            }
            selectedImageUri == null -> {
                Toast.makeText(context, "Please select a product image", Toast.LENGTH_SHORT).show()
                return
            }
        }

        val price = priceStr.toDoubleOrNull()
        val quantity = quantityStr.toIntOrNull()

        if (price == null || price <= 0) {
            binding.etPrice.error = "Invalid price"
            return
        }

        if (quantity == null || quantity < 0) {
            binding.etQuantity.error = "Invalid quantity"
            return
        }

        viewModel.addProduct(
            name = name,
            description = description,
            price = price,
            quantity = quantity,
            category = category,
            imageUri = selectedImageUri!!
        )
    }

    private fun showLoading(isLoading: Boolean) {
        binding.progressBar.visibility = if (isLoading) View.VISIBLE else View.GONE
        binding.btnAddProduct.isEnabled = !isLoading
        binding.btnSelectImage.isEnabled = !isLoading
        binding.etProductName.isEnabled = !isLoading
        binding.etDescription.isEnabled = !isLoading
        binding.etPrice.isEnabled = !isLoading
        binding.etQuantity.isEnabled = !isLoading
        binding.etCategory.isEnabled = !isLoading
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}