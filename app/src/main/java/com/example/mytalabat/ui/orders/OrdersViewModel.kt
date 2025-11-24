package com.example.mytalabat.ui.orders

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.mytalabat.data.model.Order
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.OrderRepository
import com.example.mytalabat.util.NotificationHelper
import com.example.mytalabat.util.Resource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

class OrdersViewModel(
    application: Application,
    private val authRepository: AuthRepository,
    private val orderRepository: OrderRepository
) : AndroidViewModel(application) {
    private val TAG = "OrdersViewModel"
    // StateFlow for real-time order updates
    private val _ordersFlow = MutableStateFlow<Resource<List<Order>>>(Resource.Loading())
    val ordersFlow: StateFlow<Resource<List<Order>>> = _ordersFlow
    // LiveData for order action results (accept, reject, etc.)
    private val _updateState = MutableLiveData<Resource<Unit>>()
    val updateState: LiveData<Resource<Unit>> = _updateState
    // LiveData for auto-rejection events
    private val _autoRejectEvent = MutableLiveData<AutoRejectEvent>()
    val autoRejectEvent: LiveData<AutoRejectEvent> = _autoRejectEvent

    // LiveData for stock alert events (low stock, out of stock)
    private val _stockAlertEvent = MutableLiveData<StockAlert>()
    val stockAlertEvent: LiveData<StockAlert> = _stockAlertEvent

    // LiveData for new order notifications
    private val _newOrderEvent = MutableLiveData<NewOrderEvent>()
    val newOrderEvent: LiveData<NewOrderEvent> = _newOrderEvent
    // Track which orders we've already processed to avoid duplicate processing
    private val processedOrderIds = mutableSetOf<String>()
    // Track orders currently being processed (prevent concurrent processing)
    private val processingOrderIds = mutableSetOf<String>()
    // Flag to skip processing on first load (existing orders)
    private var isFirstLoad = true
    // Job for managing the orders Flow collection
    private var ordersJob: Job? = null

    // ✅ Track currently pending orders to detect conflicts
    private var currentPendingOrders = listOf<Order>()

    init {
        NotificationHelper.createNotificationChannels(application)
    }

    fun loadOrders() {
        ordersJob?.cancel()
        val shopId = authRepository.getCurrentUser()?.uid ?: return
        Log.d(TAG, "Loading orders for shop: $shopId")

        ordersJob = viewModelScope.launch {
            orderRepository.getSellerOrders(shopId)
                .distinctUntilChanged()// Only emit when data actually changes
                .collectLatest { resource ->
                    _ordersFlow.value = resource
                    when (resource) {
                        is Resource.Success -> {
                            val currentOrders = resource.data ?: emptyList()
                            Log.d(TAG, "Orders loaded: ${currentOrders.size} orders")

                            if (isFirstLoad) {
                                isFirstLoad = false
                                currentOrders.forEach {
                                    processedOrderIds.add(it.orderId)
                                }
                                currentPendingOrders = currentOrders.filter { it.status == "pending" }
                                Log.d(TAG, "First load - marked ${currentOrders.size} orders as processed")
                            } else {
                                processNewPendingOrders(currentOrders)
                                // ✅ Check if any pending orders need auto-rejection due to stock changes
                                checkPendingOrdersInventory(currentOrders)
                            }
                        }
                        is Resource.Error -> {
                            Log.e(TAG, "Error loading orders: ${resource.message}")
                        }
                        else -> {}
                    }
                }
        }
    }

    private fun processNewPendingOrders(currentOrders: List<Order>) {
        viewModelScope.launch {
            val newPendingOrders = currentOrders.filter { order ->
                order.status == "pending" &&
                        !processedOrderIds.contains(order.orderId) &&
                        !processingOrderIds.contains(order.orderId)
            }

            if (newPendingOrders.isEmpty()) {
                return@launch
            }

            Log.d(TAG, "Found ${newPendingOrders.size} new pending orders to process")

            for (order in newPendingOrders) {
                processingOrderIds.add(order.orderId)
                processedOrderIds.add(order.orderId)
                Log.d(TAG, "Processing new order: ${order.orderId}")

                NotificationHelper.showNewOrderNotification(
                    getApplication(),
                    order.orderId,
                    order.buyerName,
                    order.totalPrice
                )

                _newOrderEvent.postValue(
                    NewOrderEvent.NewOrder(order.orderId, order.buyerName, order.totalPrice)
                )

                launch {
                    checkAndAutoRejectIfNeeded(order)
                    processingOrderIds.remove(order.orderId)
                }

                delay(100)
            }

            // ✅ Update current pending orders list
            currentPendingOrders = currentOrders.filter { it.status == "pending" }
        }
    }

    /**
     * ✅ NEW: Periodically check if pending orders still have sufficient inventory
     * This catches cases where Order A was accepted and consumed stock,
     * making Order B (still pending) impossible to fulfill
     */
    private fun checkPendingOrdersInventory(currentOrders: List<Order>) {
        viewModelScope.launch {
            val pendingOrders = currentOrders.filter { it.status == "pending" }

            for (order in pendingOrders) {
                // Skip if already being processed
                if (processingOrderIds.contains(order.orderId)) continue

                // Check if inventory is still sufficient
                var canFulfill = true
                val inventoryErrors = mutableListOf<String>()

                for (item in order.items) {
                    val checkResult = orderRepository.checkInventoryAvailability(
                        item.productId,
                        item.quantity
                    )

                    if (checkResult is Resource.Error) {
                        canFulfill = false
                        inventoryErrors.add(item.productName)
                        Log.w(TAG, "Pending order ${order.orderId}: ${item.productName} now insufficient")
                    }
                }

                // Auto-reject if can no longer fulfill
                if (!canFulfill) {
                    Log.d(TAG, "Auto-rejecting pending order ${order.orderId} due to stock depletion")
                    val result = orderRepository.updateOrderStatus(order.orderId, "cancelled")

                    if (result is Resource.Success) {
                        NotificationHelper.showOrderStatusNotification(
                            getApplication(),
                            order.orderId,
                            "cancelled"
                        )
                        _autoRejectEvent.postValue(
                            AutoRejectEvent.Rejected(
                                order.orderId,
                                "Insufficient stock: ${inventoryErrors.joinToString(", ")}"
                            )
                        )
                    }
                }
            }
        }
    }

    private suspend fun checkAndAutoRejectIfNeeded(order: Order) {
        try {
            Log.d(TAG, "Checking inventory for order: ${order.orderId}")
            var canFulfill = true
            val inventoryErrors = mutableListOf<String>()

            val inventoryChecks = order.items.map { item ->
                viewModelScope.launch {
                    val checkResult = orderRepository.checkInventoryAvailability(
                        item.productId,
                        item.quantity
                    )
                    when (checkResult) {
                        is Resource.Success -> {
                            Log.d(TAG, "✓ ${item.productName}: Inventory OK")
                        }
                        is Resource.Error -> {
                            synchronized(inventoryErrors) {
                                canFulfill = false
                                inventoryErrors.add(item.productName)
                            }
                            Log.e(TAG, "✗ ${item.productName}: Insufficient stock")
                        }
                        else -> {}
                    }
                }
            }

            inventoryChecks.forEach { it.join() }

            if (!canFulfill) {
                Log.d(TAG, "Auto-rejecting order due to insufficient inventory: ${order.orderId}")
                val result = orderRepository.updateOrderStatus(order.orderId, "cancelled")

                if (result is Resource.Success) {
                    NotificationHelper.showOrderStatusNotification(
                        getApplication(),
                        order.orderId,
                        "cancelled"
                    )
                    _autoRejectEvent.postValue(
                        AutoRejectEvent.Rejected(
                            order.orderId,
                            "Insufficient stock: ${inventoryErrors.joinToString(", ")}"
                        )
                    )
                }
            } else {
                Log.d(TAG, "Order has sufficient inventory - awaiting seller action: ${order.orderId}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking inventory for order: ${order.orderId}", e)
        }
    }

    /**
     * ✅ FIXED: Now re-checks inventory and deducts stock immediately when accepting
     */
    fun acceptOrder(order: Order) {
        Log.d(TAG, "Attempting to accept order: ${order.orderId}")
        _updateState.value = Resource.Loading()

        viewModelScope.launch {
            try {
                // ✅ STEP 1: Re-check inventory availability
                var canFulfill = true
                val inventoryErrors = mutableListOf<String>()

                for (item in order.items) {
                    val checkResult = orderRepository.checkInventoryAvailability(
                        item.productId,
                        item.quantity
                    )

                    if (checkResult is Resource.Error) {
                        canFulfill = false
                        inventoryErrors.add("${item.productName} (available stock insufficient)")
                        Log.e(TAG, "Cannot accept order ${order.orderId}: ${item.productName} insufficient")
                    }
                }

                if (!canFulfill) {
                    // ✅ Reject if inventory is now insufficient
                    _updateState.postValue(
                        Resource.Error("Cannot accept order: ${inventoryErrors.joinToString(", ")}")
                    )

                    // Auto-reject the order
                    orderRepository.updateOrderStatus(order.orderId, "cancelled")
                    _autoRejectEvent.postValue(
                        AutoRejectEvent.Rejected(
                            order.orderId,
                            "Insufficient stock: ${inventoryErrors.joinToString(", ")}"
                        )
                    )
                    return@launch
                }

                // ✅ STEP 2: Deduct inventory immediately (reserve stock)
                Log.d(TAG, "Reserving inventory for order: ${order.orderId}")
                for (item in order.items) {
                    val deductResult = orderRepository.updateProductQuantity(
                        item.productId,
                        item.quantity
                    )

                    if (deductResult is Resource.Error) {
                        Log.e(TAG, "Failed to deduct inventory for ${item.productName}")
                        _updateState.postValue(
                            Resource.Error("Failed to reserve inventory: ${item.productName}")
                        )
                        return@launch
                    }

                    // Check for stock alerts after deduction
                    val productDetails = orderRepository.getProductDetails(item.productId)
                    if (productDetails is Resource.Success) {
                        val (productName, quantityLeft) = productDetails.data!!
                        when {
                            quantityLeft == 0 -> {
                                NotificationHelper.showOutOfStockAlert(getApplication(), productName)
                                _stockAlertEvent.postValue(StockAlert.OutOfStock(productName))
                            }
                            quantityLeft in 1..5 -> {
                                NotificationHelper.showLowStockAlert(getApplication(), productName, quantityLeft)
                                _stockAlertEvent.postValue(StockAlert.LowStock(productName, quantityLeft))
                            }
                        }
                    }
                }

                // ✅ STEP 3: Update order status to "preparing"
                val result = orderRepository.updateOrderStatus(order.orderId, "preparing")

                if (result is Resource.Success) {
                    Log.d(TAG, "Order accepted and inventory reserved: ${order.orderId}")
                    NotificationHelper.showOrderStatusNotification(
                        getApplication(),
                        order.orderId,
                        "preparing"
                    )
                    _updateState.postValue(Resource.Success(Unit))
                } else {
                    Log.e(TAG, "Failed to update order status: ${result.message}")
                    _updateState.postValue(result)
                }

            } catch (e: Exception) {
                Log.e(TAG, "Exception while accepting order", e)
                _updateState.postValue(Resource.Error("Error: ${e.message}"))
            }
        }
    }

    fun rejectOrder(order: Order) {
        Log.d(TAG, "Manually rejecting order: ${order.orderId}")
        _updateState.value = Resource.Loading()
        viewModelScope.launch {
            val result = orderRepository.updateOrderStatus(order.orderId, "cancelled")

            if (result is Resource.Success) {
                Log.d(TAG, "Order rejected successfully")
                NotificationHelper.showOrderStatusNotification(
                    getApplication(),
                    order.orderId,
                    "cancelled"
                )
            } else if (result is Resource.Error) {
                Log.e(TAG, "Failed to reject order: ${result.message}")
            }
            _updateState.postValue(result)
        }
    }

    /**
     * ✅ FIXED: Now only updates status, inventory already deducted during accept
     */
    fun markAsReadyForDelivery(order: Order, deliveryByShop: Boolean, customStatus: String) {
        Log.d(TAG, "Marking order as ready - status: $customStatus, orderId: ${order.orderId}")
        _updateState.value = Resource.Loading()

        viewModelScope.launch {
            try {
                // ✅ Just update status - inventory was already deducted when accepted
                val statusResult = orderRepository.updateOrderStatus(order.orderId, customStatus)

                if (statusResult is Resource.Success) {
                    Log.d(TAG, "Order status updated to $customStatus")
                    NotificationHelper.showOrderStatusNotification(
                        getApplication(),
                        order.orderId,
                        customStatus
                    )
                    _updateState.postValue(Resource.Success(Unit))
                } else {
                    Log.e(TAG, "Failed to update order status")
                    _updateState.postValue(statusResult)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Exception while marking as ready", e)
                _updateState.postValue(Resource.Error("Error: ${e.message}"))
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        ordersJob?.cancel()
        processedOrderIds.clear()
        processingOrderIds.clear()
        isFirstLoad = true
        Log.d(TAG, "ViewModel cleared")
    }

    sealed class AutoRejectEvent {
        data class Rejected(val orderId: String, val reason: String) : AutoRejectEvent()
    }

    sealed class StockAlert {
        data class OutOfStock(val productName: String) : StockAlert()
        data class LowStock(val productName: String, val quantityLeft: Int) : StockAlert()
    }

    sealed class NewOrderEvent {
        data class NewOrder(val orderId: String, val buyerName: String, val totalPrice: Double) : NewOrderEvent()
    }
}