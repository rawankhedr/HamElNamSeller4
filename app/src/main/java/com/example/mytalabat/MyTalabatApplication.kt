package com.example.mytalabat

import android.app.Application
import android.util.Log
import com.example.mytalabat.util.IncomingCallService
import com.example.mytalabat.util.NotificationHelper
import com.google.firebase.auth.FirebaseAuth

class MyTalabatApplication : Application() {

    companion object {
        private const val TAG = "MyTalabatApplication"
    }

    override fun onCreate() {
        super.onCreate()

        // Create notification channels and start Firebase listeners
        NotificationHelper.createNotificationChannels(this)

        // Listen for auth state changes to manage IncomingCallService
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            if (auth.currentUser != null) {
                Log.d(TAG, "User logged in: ${auth.currentUser?.uid}")
                // User is logged in, start listening for incoming calls
                IncomingCallService.initialize(applicationContext)
            } else {
                Log.d(TAG, "User logged out")
                // User logged out, stop listening
                IncomingCallService.cleanup()
            }
        }

        Log.d(TAG, "Application initialized")
    }

    override fun onTerminate() {
        super.onTerminate()
        IncomingCallService.cleanup()
        NotificationHelper.cleanup()
    }
}