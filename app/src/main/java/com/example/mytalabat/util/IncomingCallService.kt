package com.example.mytalabat.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.mytalabat.data.model.CallSignal
import com.example.mytalabat.ui.voip.ActiveCallActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.*

object IncomingCallService {

    private const val TAG = "IncomingCallService"
    private const val CHANNEL_ID = "incoming_calls"
    private const val CHANNEL_NAME = "Incoming Calls"
    private const val NOTIFICATION_ID = 1001

    private var database: FirebaseDatabase? = null
    private var auth: FirebaseAuth? = null
    private var callSignalListener: ChildEventListener? = null
    private var context: Context? = null
    private var isInitialized = false

    // Track which calls we've already notified about to prevent duplicates
    private val notifiedCallIds = mutableSetOf<String>()

    fun initialize(appContext: Context) {
        if (isInitialized) {
            Log.d(TAG, "Already initialized, reinitializing...")
            cleanup()
        }

        context = appContext.applicationContext
        database = FirebaseDatabase.getInstance("https://mytalabat2-default-rtdb.europe-west1.firebasedatabase.app")
        auth = FirebaseAuth.getInstance()

        createNotificationChannel(appContext)
        startListeningForCalls()
        isInitialized = true

        Log.d(TAG, "IncomingCallService initialized")
    }

    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for incoming VoIP calls"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 1000, 500, 1000, 500, 1000)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    null
                )
                setBypassDnd(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }

            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun startListeningForCalls() {
        val currentUserId = auth?.currentUser?.uid
        if (currentUserId == null) {
            Log.w(TAG, "User not authenticated, cannot listen for calls")
            return
        }

        val callSignalsRef = database?.getReference(Constants.CALL_SIGNALS_REF)

        callSignalListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                handleCallSignal(snapshot, currentUserId)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                handleCallStatusChange(snapshot, currentUserId)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val callId = snapshot.key ?: return
                notifiedCallIds.remove(callId)
                dismissCallNotification()
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Failed to listen for calls", error.toException())
            }
        }

        callSignalsRef?.addChildEventListener(callSignalListener!!)
        Log.d(TAG, "Started listening for incoming calls for user: $currentUserId")
    }

    private fun handleCallSignal(snapshot: DataSnapshot, currentUserId: String) {
        try {
            val receiverId = snapshot.child("receiverId").getValue(String::class.java) ?: return

            // Check if this call is for the current user
            if (receiverId != currentUserId) {
                return
            }

            val callId = snapshot.key ?: return

            // Check if we already notified for this call
            if (notifiedCallIds.contains(callId)) {
                return
            }

            val status = snapshot.child("status").getValue(String::class.java) ?: CallSignal.STATUS_CALLING
            val callerName = snapshot.child("callerName").getValue(String::class.java) ?: "Unknown"
            val callerIp = snapshot.child("callerIp").getValue(String::class.java) ?: ""
            val callerPort = snapshot.child("callerPort").getValue(Int::class.java) ?: 0

            Log.d(TAG, "Incoming call from $callerName (status: $status, IP: $callerIp, Port: $callerPort)")

            when (status) {
                CallSignal.STATUS_CALLING -> {
                    // Update status to ringing
                    snapshot.ref.child("status").setValue(CallSignal.STATUS_RINGING)

                    // Mark as notified
                    notifiedCallIds.add(callId)

                    // Show incoming call notification
                    showIncomingCallNotification(callId, callerName, callerIp, callerPort)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error handling call signal", e)
        }
    }

    private fun handleCallStatusChange(snapshot: DataSnapshot, currentUserId: String) {
        try {
            val receiverId = snapshot.child("receiverId").getValue(String::class.java) ?: return

            if (receiverId != currentUserId) {
                return
            }

            val callId = snapshot.key ?: return
            val status = snapshot.child("status").getValue(String::class.java) ?: return

            Log.d(TAG, "Call $callId status changed to: $status")

            when (status) {
                CallSignal.STATUS_ACCEPTED,
                CallSignal.STATUS_REJECTED,
                CallSignal.STATUS_ENDED,
                CallSignal.STATUS_MISSED -> {
                    notifiedCallIds.remove(callId)
                    dismissCallNotification()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error handling call status change", e)
        }
    }

    private fun showIncomingCallNotification(
        callId: String,
        callerName: String,
        callerIp: String,
        callerPort: Int
    ) {
        val ctx = context ?: return

        // Intent to open active call activity (Answer)
        val answerIntent = Intent(ctx, ActiveCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("CALL_ID", callId)
            putExtra("IS_CALLER", false)
            putExtra("REMOTE_IP", callerIp)
            putExtra("REMOTE_PORT", callerPort)
            putExtra("MY_PORT", 5001) // Default receiver port
        }

        val answerPendingIntent = PendingIntent.getActivity(
            ctx,
            callId.hashCode(),
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Reject intent - uses broadcast receiver
        val rejectIntent = Intent(ctx, CallActionReceiver::class.java).apply {
            action = CallActionReceiver.ACTION_REJECT_CALL
            putExtra("CALL_ID", callId)
        }

        val rejectPendingIntent = PendingIntent.getBroadcast(
            ctx,
            callId.hashCode() + 1,
            rejectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle("📞 Incoming call")
            .setContentText("$callerName is calling...")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(false)
            .setOngoing(true)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
            .setVibrate(longArrayOf(0, 1000, 500, 1000, 500, 1000))
            .setContentIntent(answerPendingIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Decline",
                rejectPendingIntent
            )
            .addAction(
                android.R.drawable.ic_menu_call,
                "Answer",
                answerPendingIntent
            )
            .setFullScreenIntent(answerPendingIntent, true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        try {
            if (NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, notification)
                Log.d(TAG, "Incoming call notification shown for call: $callId from $callerName")
            } else {
                Log.w(TAG, "Notifications are disabled - cannot show incoming call notification")
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception showing notification", e)
        }
    }

    private fun dismissCallNotification() {
        val ctx = context ?: return
        val notificationManager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
        Log.d(TAG, "Call notification dismissed")
    }

    fun cleanup() {
        callSignalListener?.let {
            database?.getReference(Constants.CALL_SIGNALS_REF)?.removeEventListener(it)
        }
        callSignalListener = null
        notifiedCallIds.clear()
        isInitialized = false
        Log.d(TAG, "IncomingCallService cleaned up")
    }

    fun isInitialized(): Boolean = isInitialized

    // Reinitialize when user logs in
    fun reinitialize() {
        context?.let { ctx ->
            cleanup()
            initialize(ctx)
        }
    }
}