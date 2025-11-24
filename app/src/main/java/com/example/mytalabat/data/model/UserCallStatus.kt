package com.example.mytalabat.data.model

data class UserCallStatus(
    val userId: String = "",
    val userName: String = "",
    val isOnline: Boolean = false,
    val ipAddress: String = "",
    val listeningPort: Int = 0,
    val inCall: Boolean = false,
    val lastSeen: Long = System.currentTimeMillis()
) {
    constructor() : this("", "", false, "", 0, false, 0L)

    fun toMap(): Map<String, Any> {
        return mapOf(
            "userId" to userId,
            "userName" to userName,
            "isOnline" to isOnline,
            "ipAddress" to ipAddress,
            "listeningPort" to listeningPort,
            "inCall" to inCall,
            "lastSeen" to lastSeen
        )
    }
}