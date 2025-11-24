package com.example.mytalabat.util

import android.view.View
import com.google.android.material.snackbar.Snackbar

object SnackbarHelper {

    fun showNewOrderSnackbar(view: View, orderId: String, buyerName: String, totalPrice: Double) {
        Snackbar.make(
            view,
            "🔔 NEW ORDER from $buyerName - $${String.format("%.2f", totalPrice)}",
            Snackbar.LENGTH_LONG
        ).setBackgroundTint(view.context.getColor(android.R.color.holo_blue_bright))
            .setTextColor(view.context.getColor(android.R.color.white))
            .setAction("VIEW") {
                // Action handled by fragment
            }
            .show()
    }

    fun showOrderAutoRejectedSnackbar(view: View, orderId: String, reason: String) {
        Snackbar.make(
            view,
            "❌ Order #${orderId.takeLast(8)} AUTO-REJECTED - $reason",
            Snackbar.LENGTH_LONG
        ).setBackgroundTint(view.context.getColor(android.R.color.holo_red_dark))
            .setTextColor(view.context.getColor(android.R.color.white))
            .show()
    }

    fun showLowStockSnackbar(view: View, productName: String, quantityLeft: Int) {
        Snackbar.make(
            view,
            "⚠️ Low Stock: $productName ($quantityLeft left)",
            Snackbar.LENGTH_LONG
        ).setBackgroundTint(view.context.getColor(android.R.color.holo_orange_dark))
            .setTextColor(view.context.getColor(android.R.color.white))
            .show()
    }

    fun showOutOfStockSnackbar(view: View, productName: String) {
        Snackbar.make(
            view,
            "❌ Out of Stock: $productName",
            Snackbar.LENGTH_LONG
        ).setBackgroundTint(view.context.getColor(android.R.color.holo_red_dark))
            .setTextColor(view.context.getColor(android.R.color.white))
            .show()
    }

    fun showOrderStatusSnackbar(view: View, status: String) {
        val message = when (status) {
            "preparing" -> "Order is being prepared"
            "delivering" -> "Order marked as delivering"
            "completed" -> "Order completed"
            "cancelled" -> "Order cancelled"
            else -> "Order status updated"
        }

        val color = when (status) {
            "preparing" -> android.R.color.holo_blue_dark
            "delivering" -> android.R.color.holo_purple
            "completed" -> android.R.color.holo_green_dark
            "cancelled" -> android.R.color.holo_red_dark
            else -> android.R.color.darker_gray
        }

        Snackbar.make(view, message, Snackbar.LENGTH_SHORT)
            .setBackgroundTint(view.context.getColor(color))
            .setTextColor(view.context.getColor(android.R.color.white))
            .show()
    }
}