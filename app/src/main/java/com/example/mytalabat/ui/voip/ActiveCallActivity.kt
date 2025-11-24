package com.example.mytalabat.ui.voip

import android.Manifest
import android.content.pm.PackageManager
import android.media.*
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.mytalabat.data.model.CallSignal
import com.example.mytalabat.databinding.ActivityActiveCallBinding
import com.example.mytalabat.util.Constants
import com.google.firebase.database.*
import kotlinx.coroutines.*
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Inet4Address
import java.net.NetworkInterface

class ActiveCallActivity : AppCompatActivity() {

    private lateinit var binding: ActivityActiveCallBinding
    private val database = FirebaseDatabase.getInstance("https://mytalabat2-default-rtdb.europe-west1.firebasedatabase.app")

    // Call info
    private var callId: String = ""
    private var isCaller: Boolean = true
    private var receiverId: String = ""
    private var receiverName: String = ""
    private var remoteIp: String = ""
    private var remotePort: Int = 0
    private var myPort: Int = 0

    // Call state
    private var callStatus: String = CallSignal.STATUS_CALLING
    private var isCallConnected = false
    private var callStartTime: Long = 0

    // Audio components
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var sendSocket: DatagramSocket? = null
    private var receiveSocket: DatagramSocket? = null

    // Audio settings - improved quality
    private val sampleRate = 16000  // Increased from 8000
    private val bufferSize by lazy {
        val minSize = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        maxOf(minSize, 4096) // Ensure minimum buffer size
    }

    // Coroutine jobs
    private var sendJob: Job? = null
    private var receiveJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // UI state
    private var isMuted = false
    private var isSpeakerOn = false

    // Handlers
    private val handler = Handler(Looper.getMainLooper())
    private val durationHandler = Handler(Looper.getMainLooper())

    // Firebase listener
    private var callSignalListener: ValueEventListener? = null

    // Ringing timer
    private val ringingRunnable = object : Runnable {
        override fun run() {
            if (callStatus == CallSignal.STATUS_CALLING || callStatus == CallSignal.STATUS_RINGING) {
                val elapsed = System.currentTimeMillis() - callStartTime
                if (elapsed >= Constants.CALL_TIMEOUT_DURATION) {
                    onCallTimeout()
                } else {
                    handler.postDelayed(this, Constants.RINGING_INTERVAL)
                }
            }
        }
    }

    // Duration updater
    private val durationRunnable = object : Runnable {
        override fun run() {
            if (isCallConnected) {
                val duration = (System.currentTimeMillis() - callStartTime) / 1000
                val minutes = duration / 60
                val seconds = duration % 60
                binding.tvCallDuration.text = String.format("%02d:%02d", minutes, seconds)
                durationHandler.postDelayed(this, 1000)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityActiveCallBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Check audio permission
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Microphone permission required", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // Get call info from intent
        callId = intent.getStringExtra("CALL_ID") ?: ""
        isCaller = intent.getBooleanExtra("IS_CALLER", true)
        receiverId = intent.getStringExtra("RECEIVER_ID") ?: ""
        receiverName = intent.getStringExtra("RECEIVER_NAME") ?: ""
        myPort = intent.getIntExtra("MY_PORT", 0)

        // Handle reject action from notification
        val action = intent.getStringExtra("ACTION")
        if (action == "reject") {
            rejectCallAndFinish()
            return
        }

        if (callId.isEmpty()) {
            Toast.makeText(this, "Invalid call data", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // For caller, get remote info from intent
        if (isCaller) {
            remoteIp = intent.getStringExtra("RECEIVER_IP") ?: ""
            remotePort = intent.getIntExtra("RECEIVER_PORT", 0)
        }

        callStartTime = System.currentTimeMillis()

        setupUI()
        setupListeners()
        startListeningToCallSignal()

        if (isCaller) {
            handler.post(ringingRunnable)
        }
    }

    private fun rejectCallAndFinish() {
        val callRef = database.getReference(Constants.CALL_SIGNALS_REF).child(callId)
        callRef.child("status").setValue(CallSignal.STATUS_REJECTED)
        finish()
    }

    private fun setupUI() {
        if (isCaller) {
            binding.tvCallerName.text = if (receiverName.isNotEmpty()) receiverName else "Calling..."
            binding.tvCallStatus.text = "Calling..."
            binding.cardRinging.visibility = View.VISIBLE
            binding.layoutIncomingCallButtons.visibility = View.GONE
            binding.layoutCallButtons.visibility = View.GONE
            binding.fabCancelCall.visibility = View.VISIBLE
        } else {
            binding.tvCallerName.text = "Incoming Call"
            binding.tvCallStatus.text = "Incoming call"
            binding.cardRinging.visibility = View.GONE
            binding.layoutIncomingCallButtons.visibility = View.VISIBLE
            binding.layoutCallButtons.visibility = View.GONE
            binding.fabCancelCall.visibility = View.GONE
        }
    }

    private fun setupListeners() {
        binding.fabAccept.setOnClickListener {
            acceptCall()
        }

        binding.fabReject.setOnClickListener {
            rejectCall()
        }

        binding.fabCancelCall.setOnClickListener {
            cancelCall()
        }

        binding.fabEndCall.setOnClickListener {
            endCall()
        }

        binding.fabMute.setOnClickListener {
            toggleMute()
        }

        binding.fabSpeaker.setOnClickListener {
            toggleSpeaker()
        }
    }

    private fun startListeningToCallSignal() {
        val callRef = database.getReference(Constants.CALL_SIGNALS_REF).child(callId)

        callSignalListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    onCallEnded("Call ended")
                    return
                }

                val status = snapshot.child("status").getValue(String::class.java) ?: CallSignal.STATUS_CALLING
                val prevStatus = callStatus
                callStatus = status

                Log.d(TAG, "Call status changed: $prevStatus -> $status")

                // Update caller/receiver names from Firebase
                if (!isCaller) {
                    // Receiver gets caller's info
                    val callerName = snapshot.child("callerName").getValue(String::class.java) ?: "Unknown"
                    runOnUiThread {
                        binding.tvCallerName.text = callerName
                    }

                    // Get caller's connection info for receiver
                    remoteIp = snapshot.child("callerIp").getValue(String::class.java) ?: ""
                    remotePort = snapshot.child("callerPort").getValue(Int::class.java) ?: 0

                    Log.d(TAG, "Receiver got caller info - IP: $remoteIp, Port: $remotePort")
                } else {
                    // Caller gets receiver's info
                    val name = snapshot.child("receiverName").getValue(String::class.java) ?: "Unknown"
                    runOnUiThread {
                        binding.tvCallerName.text = name
                    }

                    // IMPORTANT: When call is accepted, get receiver's IP and port from Firebase
                    if (status == CallSignal.STATUS_ACCEPTED) {
                        val receiverIp = snapshot.child("receiverIp").getValue(String::class.java) ?: ""
                        val receiverPort = snapshot.child("receiverPort").getValue(Int::class.java) ?: 0

                        if (receiverIp.isNotEmpty() && receiverPort != 0) {
                            remoteIp = receiverIp
                            remotePort = receiverPort
                            Log.d(TAG, "Caller got receiver info - IP: $remoteIp, Port: $remotePort")
                        }
                    }
                }

                when (status) {
                    CallSignal.STATUS_RINGING -> {
                        if (isCaller && prevStatus != CallSignal.STATUS_RINGING) {
                            runOnUiThread {
                                binding.tvCallStatus.text = "Ringing..."
                            }
                        }
                    }
                    CallSignal.STATUS_ACCEPTED -> {
                        if (!isCallConnected) {
                            onCallAccepted()
                        }
                    }
                    CallSignal.STATUS_REJECTED -> {
                        onCallRejected()
                    }
                    CallSignal.STATUS_ENDED -> {
                        onCallEnded("Call ended")
                    }
                    CallSignal.STATUS_MISSED -> {
                        onCallMissed()
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.e(TAG, "Failed to listen to call signal", error.toException())
                onCallEnded("Connection error")
            }
        }

        callRef.addValueEventListener(callSignalListener!!)
    }

    private fun acceptCall() {
        // Get local IP for receiver
        val localIp = getLocalIpAddress()
        if (localIp == null) {
            Toast.makeText(this, "Unable to detect your IP address", Toast.LENGTH_SHORT).show()
            return
        }

        // Use a default port if not set
        if (myPort == 0) {
            myPort = 5001 // Default receiver port
        }

        val callRef = database.getReference(Constants.CALL_SIGNALS_REF).child(callId)

        // Update with receiver's connection info and accept status
        val updates = mapOf(
            "status" to CallSignal.STATUS_ACCEPTED,
            "receiverIp" to localIp,
            "receiverPort" to myPort
        )

        callRef.updateChildren(updates).addOnSuccessListener {
            Log.d(TAG, "Call accepted with IP: $localIp, Port: $myPort")
        }.addOnFailureListener { e ->
            Log.e(TAG, "Failed to accept call", e)
            Toast.makeText(this, "Failed to accept call", Toast.LENGTH_SHORT).show()
        }
    }

    private fun getLocalIpAddress(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (!address.isLoopbackAddress && address is Inet4Address) {
                        val hostAddress = address.hostAddress
                        if (hostAddress != null && !hostAddress.startsWith("127.")) {
                            return hostAddress
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error getting local IP", e)
        }
        return null
    }

    private fun rejectCall() {
        val callRef = database.getReference(Constants.CALL_SIGNALS_REF).child(callId)
        callRef.child("status").setValue(CallSignal.STATUS_REJECTED).addOnSuccessListener {
            Log.d(TAG, "Call rejected")
            finish()
        }
    }

    private fun cancelCall() {
        val callRef = database.getReference(Constants.CALL_SIGNALS_REF).child(callId)
        callRef.child("status").setValue(CallSignal.STATUS_ENDED).addOnSuccessListener {
            Log.d(TAG, "Call cancelled")
            finish()
        }
    }

    private fun endCall() {
        val callRef = database.getReference(Constants.CALL_SIGNALS_REF).child(callId)
        callRef.child("status").setValue(CallSignal.STATUS_ENDED).addOnSuccessListener {
            Log.d(TAG, "Call ended")
            finish()
        }
    }

    private fun onCallAccepted() {
        handler.removeCallbacks(ringingRunnable)

        // Validate connection info
        if (remoteIp.isEmpty() || remotePort == 0) {
            Log.e(TAG, "Invalid remote connection info: IP=$remoteIp, Port=$remotePort")
            Toast.makeText(this, "Connection info not available. IP: $remoteIp, Port: $remotePort", Toast.LENGTH_LONG).show()
            endCall()
            return
        }

        isCallConnected = true
        callStartTime = System.currentTimeMillis()

        runOnUiThread {
            binding.tvCallStatus.text = "Connected"
            binding.cardRinging.visibility = View.GONE
            binding.layoutIncomingCallButtons.visibility = View.GONE
            binding.layoutCallButtons.visibility = View.VISIBLE
            binding.fabCancelCall.visibility = View.GONE
            binding.tvCallDuration.visibility = View.VISIBLE
            binding.tvCallDuration.text = "00:00"
        }

        // Start audio streaming
        try {
            initializeAudioComponents()
            startAudioStreaming()
            durationHandler.post(durationRunnable)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start audio", e)
            runOnUiThread {
                Toast.makeText(this, "Failed to start audio: ${e.message}", Toast.LENGTH_LONG).show()
            }
            endCall()
        }
    }

    private fun onCallRejected() {
        handler.removeCallbacks(ringingRunnable)
        runOnUiThread {
            binding.tvCallStatus.text = "Call rejected"
            Toast.makeText(this, "Call was rejected", Toast.LENGTH_SHORT).show()
        }
        handler.postDelayed({
            finish()
        }, 2000)
    }

    private fun onCallEnded(message: String) {
        handler.removeCallbacks(ringingRunnable)
        durationHandler.removeCallbacks(durationRunnable)
        isCallConnected = false

        runOnUiThread {
            binding.tvCallStatus.text = message
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
        handler.postDelayed({
            finish()
        }, 2000)
    }

    private fun onCallMissed() {
        handler.removeCallbacks(ringingRunnable)
        runOnUiThread {
            binding.tvCallStatus.text = "No answer"
            Toast.makeText(this, "Call was not answered", Toast.LENGTH_SHORT).show()
        }
        handler.postDelayed({
            finish()
        }, 2000)
    }

    private fun onCallTimeout() {
        handler.removeCallbacks(ringingRunnable)

        if (isCaller) {
            val callRef = database.getReference(Constants.CALL_SIGNALS_REF).child(callId)
            callRef.child("status").setValue(CallSignal.STATUS_MISSED)
        }

        runOnUiThread {
            binding.tvCallStatus.text = "No answer"
            Toast.makeText(this, "Call timeout", Toast.LENGTH_SHORT).show()
        }
        handler.postDelayed({
            finish()
        }, 2000)
    }

    private fun initializeAudioComponents() {
        // Check permission again
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("Microphone permission not granted")
        }

        // Initialize AudioRecord for capturing microphone
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )

        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            throw Exception("Failed to initialize AudioRecord")
        }

        // Initialize AudioTrack for playing received audio
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val audioFormat = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        audioTrack = AudioTrack(
            audioAttributes,
            audioFormat,
            bufferSize,
            AudioTrack.MODE_STREAM,
            AudioManager.AUDIO_SESSION_ID_GENERATE
        )

        if (audioTrack?.state != AudioTrack.STATE_INITIALIZED) {
            throw Exception("Failed to initialize AudioTrack")
        }

        // Initialize sockets
        sendSocket = DatagramSocket()
        receiveSocket = DatagramSocket(myPort)
        receiveSocket?.soTimeout = 5000 // 5 second timeout

        // Set audio mode
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        audioRecord?.startRecording()
        audioTrack?.play()

        Log.d(TAG, "Audio components initialized - myPort: $myPort, remoteIP: $remoteIp, remotePort: $remotePort")
    }

    private fun startAudioStreaming() {
        // Send audio job
        sendJob = scope.launch {
            try {
                val buffer = ByteArray(bufferSize)
                val remoteAddress = InetAddress.getByName(remoteIp)

                while (isActive && isCallConnected) {
                    if (!isMuted) {
                        val readBytes = audioRecord?.read(buffer, 0, buffer.size) ?: 0
                        if (readBytes > 0) {
                            val packet = DatagramPacket(
                                buffer,
                                readBytes,
                                remoteAddress,
                                remotePort
                            )
                            sendSocket?.send(packet)
                        }
                    } else {
                        // Small delay when muted to prevent busy waiting
                        delay(10)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error sending audio", e)
                if (isCallConnected) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            this@ActiveCallActivity,
                            "Audio send error: ${e.message}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }

        // Receive audio job
        receiveJob = scope.launch {
            try {
                val buffer = ByteArray(bufferSize)
                while (isActive && isCallConnected) {
                    try {
                        val packet = DatagramPacket(buffer, buffer.size)
                        receiveSocket?.receive(packet)
                        audioTrack?.write(buffer, 0, packet.length)
                    } catch (e: java.net.SocketTimeoutException) {
                        // Timeout is normal, continue listening
                        continue
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error receiving audio", e)
            }
        }
    }

    private fun toggleMute() {
        isMuted = !isMuted
        binding.fabMute.alpha = if (isMuted) 0.5f else 1.0f

        if (isMuted) {
            binding.fabMute.setImageResource(android.R.drawable.ic_lock_silent_mode)
            Toast.makeText(this, "Muted", Toast.LENGTH_SHORT).show()
        } else {
            binding.fabMute.setImageResource(android.R.drawable.ic_btn_speak_now)
            Toast.makeText(this, "Unmuted", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleSpeaker() {
        isSpeakerOn = !isSpeakerOn
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        audioManager.isSpeakerphoneOn = isSpeakerOn

        binding.fabSpeaker.alpha = if (isSpeakerOn) 1.0f else 0.5f

        Toast.makeText(
            this,
            if (isSpeakerOn) "Speaker on" else "Speaker off",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun cleanup() {
        handler.removeCallbacks(ringingRunnable)
        durationHandler.removeCallbacks(durationRunnable)
        isCallConnected = false

        // Cancel coroutine jobs
        sendJob?.cancel()
        receiveJob?.cancel()
        scope.cancel()

        // Stop and release audio components
        try {
            audioRecord?.stop()
            audioRecord?.release()
            audioRecord = null

            audioTrack?.stop()
            audioTrack?.release()
            audioTrack = null

            sendSocket?.close()
            sendSocket = null

            receiveSocket?.close()
            receiveSocket = null

            // Reset audio mode
            val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
            audioManager.mode = AudioManager.MODE_NORMAL
            audioManager.isSpeakerphoneOn = false
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing audio components", e)
        }

        // Remove Firebase listener
        callSignalListener?.let {
            database.getReference(Constants.CALL_SIGNALS_REF).child(callId).removeEventListener(it)
        }
        callSignalListener = null
    }

    override fun onDestroy() {
        super.onDestroy()
        cleanup()
    }

    override fun onBackPressed() {
        // Prevent accidental back press during call
        if (isCallConnected) {
            Toast.makeText(this, "Press end call to disconnect", Toast.LENGTH_SHORT).show()
        } else {
            super.onBackPressed()
        }
    }

    companion object {
        private const val TAG = "ActiveCallActivity"
    }
}