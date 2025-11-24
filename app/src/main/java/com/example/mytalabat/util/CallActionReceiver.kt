package com.example.mytalabat.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.mytalabat.data.model.CallSignal
import com.google.firebase.database.FirebaseDatabase

class CallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return

        val action = intent.action
        val callId = intent.getStringExtra("CALL_ID")

        if (callId == null) {
            Log.e(TAG, "Call ID is null")
            return
        }

        when (action) {
            ACTION_REJECT_CALL -> {
                rejectCall(callId)
            }
        }
    }

    private fun rejectCall(callId: String) {
        val database = FirebaseDatabase.getInstance()
        val callRef = database.getReference(Constants.CALL_SIGNALS_REF).child(callId)

        callRef.child("status").setValue(CallSignal.Companion.STATUS_REJECTED)
            .addOnSuccessListener {
                Log.d(TAG, "Call rejected via notification")
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to reject call", e)
            }
    }

    companion object {
        private const val TAG = "CallActionReceiver"
        const val ACTION_REJECT_CALL = "com.example.mytalabat.ACTION_REJECT_CALL"
    }
}