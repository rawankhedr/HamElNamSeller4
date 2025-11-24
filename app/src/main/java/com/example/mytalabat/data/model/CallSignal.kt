package com.example.mytalabat.data.model

data class CallSignal(
    val callId: String = "",
    val callerId: String = "",
    val callerName: String = "",
    val callerIp: String = "",
    val callerPort: Int = 0,
    val receiverId: String = "",
    val receiverName: String = "",
    val receiverIp: String = "",
    val receiverPort: Int = 0,
    val status: String = STATUS_CALLING,
    val timestamp: Long = System.currentTimeMillis()
) {
    constructor() : this("", "", "", "", 0, "", "", "", 0, STATUS_CALLING, 0L)

    fun toMap(): Map<String, Any> {
        return mapOf(
            "callId" to callId,
            "callerId" to callerId,
            "callerName" to callerName,
            "callerIp" to callerIp,
            "callerPort" to callerPort,
            "receiverId" to receiverId,
            "receiverName" to receiverName,
            "receiverIp" to receiverIp,
            "receiverPort" to receiverPort,
            "status" to status,
            "timestamp" to timestamp
        )
    }

    companion object {
        const val STATUS_CALLING = "calling"
        const val STATUS_RINGING = "ringing"
        const val STATUS_ACCEPTED = "accepted"
        const val STATUS_REJECTED = "rejected"
        const val STATUS_ENDED = "ended"
        const val STATUS_MISSED = "missed"
    }
}