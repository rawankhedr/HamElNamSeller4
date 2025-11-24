package com.example.mytalabat.ui.products

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.mytalabat.R
import com.example.mytalabat.data.model.Product
import com.example.mytalabat.databinding.ItemProductBinding

class ProductAdapter(
    private val onEditClick: (Product) -> Unit,
    private val onDeleteClick: (Product) -> Unit
) : ListAdapter<Product, ProductAdapter.ProductViewHolder>(ProductDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProductViewHolder {
        val binding = ItemProductBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ProductViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ProductViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ProductViewHolder(
        private val binding: ItemProductBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(product: Product) {
            binding.apply {
                tvProductName.text = product.productName
                tvPrice.text = "$${String.format("%.2f", product.productPrice)}"
                tvQuantity.text = "Stock: ${product.quantityLeft}"
                tvCategory.text = product.category

                // Show/hide out of stock label
                if (product.quantityLeft == 0) {
                    tvOutOfStock.visibility = View.VISIBLE
                    tvQuantity.setTextColor(itemView.context.getColor(android.R.color.holo_red_dark))
                } else {
                    tvOutOfStock.visibility = View.GONE

                    // Change quantity text color if low stock
                    if (product.quantityLeft in 1..5) {
                        tvQuantity.setTextColor(itemView.context.getColor(android.R.color.holo_orange_dark))
                    } else {
                        tvQuantity.setTextColor(itemView.context.getColor(android.R.color.darker_gray))
                    }
                }

                Glide.with(itemView.context)
                    .load(product.picURL)
                    .placeholder(R.drawable.ic_shop)
                    .error(R.drawable.ic_shop)
                    .centerCrop()
                    .into(ivProduct)

                btnEdit.setOnClickListener {
                    onEditClick(product)
                }

                btnDelete.setOnClickListener {
                    onDeleteClick(product)
                }
            }
        }
    }

    class ProductDiffCallback : DiffUtil.ItemCallback<Product>() {
        override fun areItemsTheSame(oldItem: Product, newItem: Product): Boolean {
            return oldItem.productId == newItem.productId
        }

        override fun areContentsTheSame(oldItem: Product, newItem: Product): Boolean {
            return oldItem == newItem
        }
    }
}