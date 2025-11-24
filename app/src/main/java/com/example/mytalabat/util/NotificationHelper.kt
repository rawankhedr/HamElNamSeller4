package com.example.mytalabat.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.mytalabat.ui.main.MainActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*

object NotificationHelper {
    private const val TAG = "NotificationHelper"
    private const val CHANNEL_ID_ORDERS = "orders_channel"
    private const val CHANNEL_ID_INVENTORY = "inventory_channel"
    private const val CHANNEL_ID_GENERAL = "general_channel"

    private var ordersReference: DatabaseReference? = null
    private var productsReference: DatabaseReference? = null
    private var ordersListener: ValueEventListener? = null
    private var productsListener: ValueEventListener? = null
    private var lastKnownPendingOrderIds = mutableSetOf<String>()
    private var lastKnownProductStocks = mutableMapOf<String, Pair<Int, Boolean>>() // productId to (quantity, isAvailable)
    private var isFirstOrderLoad = true
    private var isFirstProductLoad = true

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val orderChannel = NotificationChannel(
                CHANNEL_ID_ORDERS,
                "Order Notifications",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for new orders and order updates"
                enableVibration(true)
                enableLights(true)
            }

            val inventoryChannel = NotificationChannel(
                CHANNEL_ID_INVENTORY,
                "Inventory Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts for low stock and inventory updates"
                enableVibration(true)
                enableLights(true)
            }

            val generalChannel = NotificationChannel(
                CHANNEL_ID_GENERAL,
                "General Notifications",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "General app notifications" }

            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            notificationManager.createNotificationChannel(orderChannel)
            notificationManager.createNotificationChannel(inventoryChannel)
            notificationManager.createNotificationChannel(generalChannel)

            Log.d(TAG, "Notification channels created")
        }

        // Start listeners after channels are created
        startListeningForNewOrders(context)
        startListeningForInventoryChanges(context)
    }

    fun cleanup() {
        ordersReference?.let { ref ->
            ordersListener?.let { listener ->
                ref.removeEventListener(listener)
            }
        }
        productsReference?.let { ref ->
            productsListener?.let { listener ->
                ref.removeEventListener(listener)
            }
        }
        ordersReference = null
        productsReference = null
        ordersListener = null
        productsListener = null
        lastKnownPendingOrderIds.clear()
        lastKnownProductStocks.clear()
        isFirstOrderLoad = true
        isFirstProductLoad = true
        Log.d(TAG, "Cleanup completed")
    }

    private fun startListeningForNewOrders(context: Context) {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid
        if (currentUserId == null) {
            Log.e(TAG, "No user logged in, cannot listen for orders")
            return
        }

        ordersReference = FirebaseDatabase.getInstance(
            "https://mytalabat2-default-rtdb.europe-west1.firebasedatabase.app"
        ).getReference(Constants.ORDERS_REF)

        ordersListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                Log.d(TAG, "Orders data changed, processing...")

                // Collect all current pending orders for this shop
                val currentPendingOrderIds = mutableSetOf<String>()

                for (orderSnapshot in snapshot.children) {
                    try {
                        val shopId = orderSnapshot.child("shopId").getValue(String::class.java)

                        // Only process orders for current seller's shop
                        if (shopId != currentUserId) continue

                        val orderId = orderSnapshot.child("orderId").getValue(String::class.java) ?: continue
                        val status = orderSnapshot.child("status").getValue(String::class.java) ?: "pending"

                        // Track all pending orders
                        if (status == "pending") {
                            currentPendingOrderIds.add(orderId)

                            // Check if this is a NEW pending order
                            if (!isFirstOrderLoad && !lastKnownPendingOrderIds.contains(orderId)) {
                                // NEW pending order detected!
                                val buyerName = orderSnapshot.child("buyerName").getValue(String::class.java) ?: "Customer"
                                val totalPrice = orderSnapshot.child("totalPrice").getValue(Double::class.java) ?: 0.0

                                Log.d(TAG, "🔔 NEW PENDING ORDER: $orderId from $buyerName")
                                showNewOrderNotification(context, orderId, buyerName, totalPrice)
                            }
                        }

                    } catch (e: Exception) {
                        Log.e(TAG, "Error processing order", e)
                    }
                }

                if (isFirstOrderLoad) {
                    // First load, just store current pending orders
                    lastKnownPendingOrderIds.addAll(currentPendingOrderIds)
                    isFirstOrderLoad = false
                    Log.d(TAG, "Initial order load complete. Tracking ${currentPendingOrderIds.size} pending orders")
                } else {
                    // Update our tracking set
                    lastKnownPendingOrderIds.clear()
                    lastKnownPendingOrderIds.addAll(currentPendingOrderIds)
                    Log.d(TAG, "Updated pending orders tracking: ${currentPendingOrderIds.size} orders")
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Error listening for orders: ${error.message}")
            }
        }

        ordersReference?.addValueEventListener(ordersListener!!)
        Log.d(TAG, "Started listening for new orders for seller: $currentUserId")
    }

    private fun startListeningForInventoryChanges(context: Context) {
        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid
        if (currentUserId == null) {
            Log.e(TAG, "No user logged in, cannot listen for inventory")
            return
        }

        productsReference = FirebaseDatabase.getInstance(
            "https://mytalabat2-default-rtdb.europe-west1.firebasedatabase.app"
        ).getReference(Constants.PRODUCTS_REF)

        productsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                Log.d(TAG, "Products data changed, checking inventory...")

                for (productSnapshot in snapshot.children) {
                    try {
                        val shopId = productSnapshot.child("shopId").getValue(String::class.java)

                        // Only process products for current seller's shop
                        if (shopId != currentUserId) continue

                        val productId = productSnapshot.child("productId").getValue(String::class.java) ?: continue
                        val productName = productSnapshot.child("productName").getValue(String::class.java) ?: "Product"
                        val quantityLeft = productSnapshot.child("quantityLeft").getValue(Int::class.java) ?: 0
                        val isAvailable = productSnapshot.child("isAvailable").getValue(Boolean::class.java) ?: true

                        val currentState = Pair(quantityLeft, isAvailable)
                        val previousState = lastKnownProductStocks[productId]

                        if (isFirstProductLoad) {
                            // First load, just store current states
                            lastKnownProductStocks[productId] = currentState
                        } else {
                            // Check for out of stock condition
                            if (previousState != null) {
                                val (prevQuantity, prevAvailable) = previousState
                                val wasInStock = prevQuantity > 0 && prevAvailable
                                val isNowOutOfStock = quantityLeft == 0 || !isAvailable

                                if (wasInStock && isNowOutOfStock) {
                                    // Product just went out of stock!
                                    Log.d(TAG, "❌ OUT OF STOCK: $productName (was: $prevQuantity/$prevAvailable, now: $quantityLeft/$isAvailable)")
                                    showOutOfStockAlert(context, productName, productId)
                                }
                            }

                            // Always update the state
                            lastKnownProductStocks[productId] = currentState
                        }

                    } catch (e: Exception) {
                        Log.e(TAG, "Error processing product", e)
                    }
                }

                if (isFirstProductLoad) {
                    isFirstProductLoad = false
                    Log.d(TAG, "Initial product load complete. Tracking ${lastKnownProductStocks.size} products")
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Error listening for products: ${error.message}")
            }
        }

        productsReference?.addValueEventListener(productsListener!!)
        Log.d(TAG, "Started listening for inventory changes for seller: $currentUserId")
    }

    /** SAFELY send notification */
    private fun notifySafe(context: Context, id: Int, notification: android.app.Notification) {
        try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.notify(id, notification)
            Log.d(TAG, "Notification sent successfully: ID $id")
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException when showing notification", e)
        } catch (e: Exception) {
            Log.e(TAG, "Exception when showing notification", e)
        }
    }

    fun showNewOrderNotification(
        context: Context,
        orderId: String,
        buyerName: String,
        totalPrice: Double,
        intent: Intent? = null
    ) {
        val notificationIntent = intent ?: Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("NAVIGATE_TO", "orders")
            putExtra("ORDER_ID", orderId)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            orderId.hashCode(),
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_ORDERS)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle("🔔 New Order Received!")
            .setContentText("Order from $buyerName - $${"%.2f".format(totalPrice)}")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("New order from $buyerName\nTotal: $${"%.2f".format(totalPrice)}\nOrder ID: #${orderId.takeLast(8)}")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .build()

        notifySafe(context, orderId.hashCode(), notification)
        Log.d(TAG, "New order notification created for: $orderId")
    }

    fun showOrderStatusNotification(
        context: Context,
        orderId: String,
        status: String,
        intent: Intent? = null
    ) {
        val pendingIntent = intent?.let {
            PendingIntent.getActivity(
                context,
                orderId.hashCode(),
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        val statusText = when (status) {
            "accepted", "preparing" -> "Order is being prepared"
            "delivering" -> "Order is out for delivery"
            "delivery by shop" -> "Order is being delivered by shop"
            "pickup" -> "Order is ready for pickup"
            "completed" -> "Order completed"
            "cancelled" -> "Order cancelled"
            else -> "Order status updated"
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_ORDERS)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Order Update")
            .setContentText(statusText)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Order #${orderId.takeLast(8)}\n$statusText")
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .apply { pendingIntent?.let { setContentIntent(it) } }
            .build()

        notifySafe(context, orderId.hashCode(), notification)
    }

    fun showLowStockAlert(
        context: Context,
        productName: String,
        quantityLeft: Int,
        intent: Intent? = null
    ) {
        val notificationIntent = intent ?: Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("NAVIGATE_TO", "products")
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            productName.hashCode(),
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_INVENTORY)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("⚠️ Low Stock Alert")
            .setContentText("$productName - Only $quantityLeft left")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Low stock alert!\n\nProduct: $productName\nQuantity remaining: $quantityLeft")
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notifySafe(context, productName.hashCode(), notification)
    }

    fun showOutOfStockAlert(
        context: Context,
        productName: String,
        intent: Intent? = null
    ) {
        val notificationIntent = intent ?: Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("NAVIGATE_TO", "products")
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            productName.hashCode(),
            notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_INVENTORY)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("❌ Out of Stock")
            .setContentText("$productName is now out of stock")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Out of stock!\n\nProduct: $productName\nPlease restock soon.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .build()

        notifySafe(context, productName.hashCode(), notification)
        Log.d(TAG, "Out of stock notification created for: $productName")
    }

    private fun showOutOfStockAlert(context: Context, productName: String, productId: String) {
        showOutOfStockAlert(context, productName, null)
    }

    fun showGeneralNotification(
        context: Context,
        title: String,
        message: String,
        notificationId: Int = System.currentTimeMillis().toInt(),
        intent: Intent? = null
    ) {
        val pendingIntent = intent?.let {
            PendingIntent.getActivity(
                context,
                notificationId,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID_GENERAL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .apply { pendingIntent?.let { setContentIntent(it) } }
            .build()

        notifySafe(context, notificationId, notification)
    }
}