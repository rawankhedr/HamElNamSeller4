package com.example.mytalabat.ui.products

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.view.LayoutInflater
import androidx.activity.result.ActivityResultLauncher
import androidx.fragment.app.Fragment
import com.bumptech.glide.Glide
import com.example.mytalabat.R
import com.example.mytalabat.data.model.Product
import com.example.mytalabat.databinding.DialogEditProductBinding

object EditProductDialog {

    fun show(
        fragment: Fragment,
        product: Product,
        onSave: (Product, Uri?) -> Unit
    ) {
        val binding = DialogEditProductBinding.inflate(LayoutInflater.from(fragment.requireContext()))
        var selectedImageUri: Uri? = null

        // Load current product image
        Glide.with(fragment)
            .load(product.picURL)
            .placeholder(R.drawable.ic_shop)
            .centerCrop()
            .into(binding.ivProductImage)

        binding.apply {
            etProductName.setText(product.productName)
            etDescription.setText(product.description)
            etPrice.setText(product.productPrice.toString())
            etQuantity.setText(product.quantityLeft.toString())
            etCategory.setText(product.category)
            switchAvailable.isChecked = product.isAvailable

            // Click on image or button to change photo
            btnChangePhoto.setOnClickListener {
                openImagePicker(fragment) { uri ->
                    selectedImageUri = uri
                    // Show selected image immediately
                    Glide.with(fragment)
                        .load(uri)
                        .centerCrop()
                        .into(binding.ivProductImage)
                }
            }

            ivProductImage.setOnClickListener {
                openImagePicker(fragment) { uri ->
                    selectedImageUri = uri
                    Glide.with(fragment)
                        .load(uri)
                        .centerCrop()
                        .into(binding.ivProductImage)
                }
            }
        }

        AlertDialog.Builder(fragment.requireContext())
            .setTitle("Edit Product")
            .setView(binding.root)
            .setPositiveButton("Save") { _, _ ->
                val updatedProduct = product.copy(
                    productName = binding.etProductName.text.toString().trim(),
                    description = binding.etDescription.text.toString().trim(),
                    productPrice = binding.etPrice.text.toString().toDoubleOrNull() ?: product.productPrice,
                    quantityLeft = binding.etQuantity.text.toString().toIntOrNull() ?: product.quantityLeft,
                    category = binding.etCategory.text.toString().trim(),
                    isAvailable = binding.switchAvailable.isChecked
                )
                onSave(updatedProduct, selectedImageUri)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openImagePicker(fragment: Fragment, onImageSelected: (Uri) -> Unit) {
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        intent.type = "image/*"

        fragment.startActivityForResult(intent, PICK_IMAGE_REQUEST_CODE)

        // Store callback temporarily
        imageSelectionCallback = onImageSelected
    }

    private var imageSelectionCallback: ((Uri) -> Unit)? = null
    private const val PICK_IMAGE_REQUEST_CODE = 1001

    fun handleActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == PICK_IMAGE_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            data?.data?.let { uri ->
                imageSelectionCallback?.invoke(uri)
            }
        }
    }
}