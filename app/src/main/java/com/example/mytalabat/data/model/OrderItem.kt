package com.example.mytalabat.data.model

data class OrderItem(
    val productId: String = "",
    val productName: String = "",
    val quantity: Int = 0,
    val price: Double = 0.0
) {
    constructor() : this("", "", 0, 0.0)

    fun toMap(): Map<String, Any> {
        return mapOf(
            "productId" to productId,
            "productName" to productName,
            "quantity" to quantity,
            "price" to price
        )
    }
}