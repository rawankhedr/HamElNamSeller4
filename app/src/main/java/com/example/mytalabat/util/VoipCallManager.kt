package com.example.mytalabat.util

import android.util.Log
import com.example.mytalabat.data.model.CallSignal
import com.example.mytalabat.data.model.UserCallStatus
import com.google.firebase.database.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

class VoipCallManager(private val database: FirebaseDatabase) {

    private val callSignalsRef = database.getReference(Constants.CALL_SIGNALS_REF)
    private val userStatusRef = database.getReference(Constants.USER_CALL_STATUS_REF)

    companion object {
        private const val TAG = "VoipCallManager"
    }

    // Update user's online status and connection info
    suspend fun updateUserStatus(userStatus: UserCallStatus) {
        try {
            userStatusRef.child(userStatus.userId)
                .setValue(userStatus.toMap())
                .await()
            Log.d(TAG, "User status updated: ${userStatus.userId}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update user status", e)
            throw e
        }
    }

    // Get user's current status
    suspend fun getUserStatus(userId: String): UserCallStatus? {
        return try {
            val snapshot = userStatusRef.child(userId).get().await()
            if (snapshot.exists()) {
                UserCallStatus(
                    userId = snapshot.child("userId").getValue(String::class.java) ?: "",
                    userName = snapshot.child("userName").getValue(String::class.java) ?: "",
                    isOnline = snapshot.child("isOnline").getValue(Boolean::class.java) ?: false,
                    ipAddress = snapshot.child("ipAddress").getValue(String::class.java) ?: "",
                    listeningPort = snapshot.child("listeningPort").getValue(Int::class.java) ?: 0,
                    inCall = snapshot.child("inCall").getValue(Boolean::class.java) ?: false,
                    lastSeen = snapshot.child("lastSeen").getValue(Long::class.java) ?: 0L
                )
            } else null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get user status", e)
            null
        }
    }

    // Initiate a call
    suspend fun initiateCall(callSignal: CallSignal): String {
        return try {
            val callId = UUID.randomUUID().toString()
            val signalWithId = callSignal.copy(callId = callId)

            callSignalsRef.child(callId)
                .setValue(signalWithId.toMap())
                .await()

            Log.d(TAG, "Call initiated: $callId")
            callId
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initiate call", e)
            throw e
        }
    }

    // Update call status
    suspend fun updateCallStatus(callId: String, status: String) {
        try {
            callSignalsRef.child(callId)
                .child("status")
                .setValue(status)
                .await()
            Log.d(TAG, "Call status updated: $callId -> $status")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update call status", e)
            throw e
        }
    }

    // Accept call and provide receiver's connection info
    suspend fun acceptCall(callId: String, receiverIp: String, receiverPort: Int) {
        try {
            val updates = mapOf(
                "status" to CallSignal.STATUS_ACCEPTED,
                "receiverIp" to receiverIp,
                "receiverPort" to receiverPort
            )
            callSignalsRef.child(callId)
                .updateChildren(updates)
                .await()
            Log.d(TAG, "Call accepted: $callId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to accept call", e)
            throw e
        }
    }

    // Reject call
    suspend fun rejectCall(callId: String) {
        updateCallStatus(callId, CallSignal.STATUS_REJECTED)
    }

    // End call
    suspend fun endCall(callId: String) {
        updateCallStatus(callId, CallSignal.STATUS_ENDED)
    }

    // Mark call as missed
    suspend fun markCallMissed(callId: String) {
        updateCallStatus(callId, CallSignal.STATUS_MISSED)
    }

    // Listen for incoming calls for a specific user
    fun listenForIncomingCalls(userId: String): Flow<CallSignal?> = callbackFlow {
        val query = callSignalsRef
            .orderByChild("receiverId")
            .equalTo(userId)

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val callSignal = parseCallSignal(snapshot)
                if (callSignal != null && callSignal.status == CallSignal.STATUS_CALLING) {
                    trySend(callSignal)
                }
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                val callSignal = parseCallSignal(snapshot)
                trySend(callSignal)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Listen for calls cancelled", error.toException())
            }
        }

        query.addChildEventListener(listener)

        awaitClose {
            query.removeEventListener(listener)
        }
    }

    // Listen for call status changes
    fun listenForCallUpdates(callId: String): Flow<CallSignal?> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val callSignal = parseCallSignal(snapshot)
                trySend(callSignal)
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Listen for call updates cancelled", error.toException())
            }
        }

        callSignalsRef.child(callId).addValueEventListener(listener)

        awaitClose {
            callSignalsRef.child(callId).removeEventListener(listener)
        }
    }

    // Delete call signal after call ends
    suspend fun deleteCallSignal(callId: String) {
        try {
            callSignalsRef.child(callId).removeValue().await()
            Log.d(TAG, "Call signal deleted: $callId")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete call signal", e)
        }
    }

    // Clean up old call signals (optional - for maintenance)
    suspend fun cleanupOldCalls(maxAgeMs: Long = 24 * 60 * 60 * 1000) {
        try {
            val cutoffTime = System.currentTimeMillis() - maxAgeMs
            val snapshot = callSignalsRef
                .orderByChild("timestamp")
                .endAt(cutoffTime.toDouble())
                .get()
                .await()

            for (child in snapshot.children) {
                child.ref.removeValue().await()
                Log.d(TAG, "Cleaned up old call: ${child.key}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to cleanup old calls", e)
        }
    }

    private fun parseCallSignal(snapshot: DataSnapshot): CallSignal? {
        return try {
            CallSignal(
                callId = snapshot.child("callId").getValue(String::class.java) ?: "",
                callerId = snapshot.child("callerId").getValue(String::class.java) ?: "",
                callerName = snapshot.child("callerName").getValue(String::class.java) ?: "",
                callerIp = snapshot.child("callerIp").getValue(String::class.java) ?: "",
                callerPort = snapshot.child("callerPort").getValue(Int::class.java) ?: 0,
                receiverId = snapshot.child("receiverId").getValue(String::class.java) ?: "",
                receiverName = snapshot.child("receiverName").getValue(String::class.java) ?: "",
                receiverIp = snapshot.child("receiverIp").getValue(String::class.java) ?: "",
                receiverPort = snapshot.child("receiverPort").getValue(Int::class.java) ?: 0,
                status = snapshot.child("status").getValue(String::class.java) ?: CallSignal.STATUS_CALLING,
                timestamp = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse call signal", e)
            null
        }
    }
}