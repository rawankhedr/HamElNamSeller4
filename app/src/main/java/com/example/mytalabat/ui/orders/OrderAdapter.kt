package com.example.mytalabat.ui.orders

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.mytalabat.data.model.Order
import com.example.mytalabat.databinding.ItemOrderBinding
import java.text.SimpleDateFormat
import java.util.*

class OrderAdapter(
    private val onAcceptClick: (Order) -> Unit,
    private val onRejectClick: (Order) -> Unit,
    private val onMarkReadyClick: (Order) -> Unit
) : ListAdapter<Order, OrderAdapter.OrderViewHolder>(OrderDiffCallback()) {

    // CRITICAL FIX: Create date formatter once, reuse for all items
    companion object {
        private val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OrderViewHolder {
        val binding = ItemOrderBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return OrderViewHolder(binding)
    }

    override fun onBindViewHolder(holder: OrderViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    // OPTIMIZATION: Use onBindViewHolder with payloads to update only changed parts
    override fun onBindViewHolder(holder: OrderViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) {
            super.onBindViewHolder(holder, position, payloads)
        } else {
            // Partial update for status changes only
            holder.updateStatus(getItem(position))
        }
    }

    inner class OrderViewHolder(
        private val binding: ItemOrderBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        // Cache the current order to avoid redundant updates
        private var currentOrder: Order? = null

        fun bind(order: Order) {
            // Avoid redundant binding if order hasn't changed
            if (currentOrder?.orderId == order.orderId &&
                currentOrder?.status == order.status) {
                return
            }
            currentOrder = order

            binding.apply {
                // Use string concatenation instead of string templates for better performance
                tvOrderId.text = "Order #" + order.orderId.takeLast(8)
                tvBuyerName.text = "Buyer: " + order.buyerName
                tvTotalPrice.text = "$" + String.format(Locale.US, "%.2f", order.totalPrice)
                tvStatus.text = "Status: " + order.status.uppercase(Locale.US)
                // Reuse the static date formatter
                tvDate.text = dateFormat.format(Date(order.createdAt))

                // Build items text efficiently using StringBuilder
                val itemsBuilder = StringBuilder()
                for ((index, item) in order.items.withIndex()) {
                    if (index > 0) itemsBuilder.append('\n')
                    itemsBuilder.append("• ")
                        .append(item.productName)
                        .append(" x")
                        .append(item.quantity)
                        .append(" - $")
                        .append(String.format(Locale.US, "%.2f", item.price * item.quantity))
                }
                tvItems.text = itemsBuilder.toString()

                updateButtonsAndColor(order)
            }
        }

        // Partial update for status changes
        fun updateStatus(order: Order) {
            currentOrder = order
            binding.apply {
                tvStatus.text = "Status: " + order.status.uppercase(Locale.US)
                updateButtonsAndColor(order)
            }
        }

        private fun updateButtonsAndColor(order: Order) {
            binding.apply {
                // Show/hide buttons based on status
                when (order.status) {
                    "pending" -> {
                        btnAccept.visibility = View.VISIBLE
                        btnReject.visibility = View.VISIBLE
                        btnReady.visibility = View.GONE
                        tvStatus.setTextColor(itemView.context.getColor(android.R.color.holo_orange_dark))
                    }
                    "preparing" -> {
                        btnAccept.visibility = View.GONE
                        btnReject.visibility = View.VISIBLE
                        btnReady.visibility = View.VISIBLE
                        tvStatus.setTextColor(itemView.context.getColor(android.R.color.holo_blue_dark))
                    }
                    "delivering" -> {
                        btnAccept.visibility = View.GONE
                        btnReject.visibility = View.GONE
                        btnReady.visibility = View.GONE
                        tvStatus.setTextColor(itemView.context.getColor(android.R.color.holo_purple))
                    }
                    "delivery by shop" -> {
                        btnAccept.visibility = View.GONE
                        btnReject.visibility = View.GONE
                        btnReady.visibility = View.GONE
                        tvStatus.setTextColor(itemView.context.getColor(android.R.color.holo_blue_light))
                    }
                    "completed" -> {
                        btnAccept.visibility = View.GONE
                        btnReject.visibility = View.GONE
                        btnReady.visibility = View.GONE
                        tvStatus.setTextColor(itemView.context.getColor(android.R.color.holo_green_dark))
                    }
                    "cancelled" -> {
                        btnAccept.visibility = View.GONE
                        btnReject.visibility = View.GONE
                        btnReady.visibility = View.GONE
                        tvStatus.setTextColor(itemView.context.getColor(android.R.color.holo_red_dark))
                    }
                    else -> {
                        btnAccept.visibility = View.GONE
                        btnReject.visibility = View.GONE
                        btnReady.visibility = View.GONE
                    }
                }

                // Set click listeners only once (they persist)
                if (!btnAccept.hasOnClickListeners()) {
                    btnAccept.setOnClickListener { onAcceptClick(order) }
                }
                if (!btnReject.hasOnClickListeners()) {
                    btnReject.setOnClickListener { onRejectClick(order) }
                }
                if (!btnReady.hasOnClickListeners()) {
                    btnReady.setOnClickListener { onMarkReadyClick(order) }
                }
            }
        }
    }

    class OrderDiffCallback : DiffUtil.ItemCallback<Order>() {
        override fun areItemsTheSame(oldItem: Order, newItem: Order): Boolean {
            return oldItem.orderId == newItem.orderId
        }

        override fun areContentsTheSame(oldItem: Order, newItem: Order): Boolean {
            return oldItem == newItem
        }

        // OPTIMIZATION: Return payloads for partial updates
        override fun getChangePayload(oldItem: Order, newItem: Order): Any? {
            // If only status changed, return a payload
            return if (oldItem.orderId == newItem.orderId &&
                oldItem.status != newItem.status &&
                oldItem.items == newItem.items) {
                "STATUS_CHANGED"
            } else {
                null
            }
        }
    }
}