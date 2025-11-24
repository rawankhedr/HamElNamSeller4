package com.example.mytalabat.data.model

data class Order(
    val orderId: String = "",
    val buyerId: String = "",
    val buyerName: String = "",
    val shopId: String = "",
    val shopName: String = "",
    val items: List<OrderItem> = emptyList(),
    val totalPrice: Double = 0.0,
    val status: String = "pending", // pending, cancelled, preparing, pickup, delivering, completed
    val createdAt: Long = System.currentTimeMillis(),
    val buyerPhone: String = "",
    val deliveryType: String = "delivery" // "pickup" or "delivery"
) {
    constructor() : this("", "", "", "", "", emptyList(), 0.0, "pending", 0L, "", "delivery")

    fun toMap(): Map<String, Any> {
        return mapOf(
            "orderId" to orderId,
            "buyerId" to buyerId,
            "buyerName" to buyerName,
            "shopId" to shopId,
            "shopName" to shopName,
            "items" to items.map { it.toMap() },
            "totalPrice" to totalPrice,
            "status" to status,
            "createdAt" to createdAt,
            "buyerPhone" to buyerPhone,
            "deliveryType" to deliveryType
        )
    }
}