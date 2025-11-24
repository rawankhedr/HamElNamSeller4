package com.example.mytalabat.ui.voip

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mytalabat.data.model.CallSignal
import com.example.mytalabat.data.model.UserProfile
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.UserRepository
import com.example.mytalabat.util.Constants
import com.example.mytalabat.util.Resource
import com.google.firebase.database.FirebaseDatabase
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface

class VoipViewModel(
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository
) : ViewModel() {

    private val database = FirebaseDatabase.getInstance("https://mytalabat2-default-rtdb.europe-west1.firebasedatabase.app")

    private val _userProfile = MutableLiveData<Resource<UserProfile>>()
    val userProfile: LiveData<Resource<UserProfile>> = _userProfile

    private val _callSetupState = MutableLiveData<Resource<String>>()
    val callSetupState: LiveData<Resource<String>> = _callSetupState

    init {
        loadUserProfile()
    }

    private fun loadUserProfile() {
        val uid = authRepository.getCurrentUser()?.uid
        if (uid == null) {
            _userProfile.value = Resource.Error("User not authenticated")
            return
        }

        _userProfile.value = Resource.Loading()
        viewModelScope.launch {
            val result = userRepository.getUserProfile(uid)
            _userProfile.value = result
        }
    }

    fun initiateCall(receiverId: String, receiverIp: String, receiverPort: Int, myPort: Int) {
        val currentUser = authRepository.getCurrentUser()
        if (currentUser == null) {
            _callSetupState.value = Resource.Error("User not authenticated")
            return
        }

        _callSetupState.value = Resource.Loading()

        viewModelScope.launch {
            try {
                val profileResult = userRepository.getUserProfile(currentUser.uid)
                if (profileResult !is Resource.Success || profileResult.data == null) {
                    _callSetupState.value = Resource.Error("Failed to load user profile")
                    return@launch
                }

                val callerName = profileResult.data.name

                // Get local IP address for caller
                val callerIp = getLocalIpAddress()
                if (callerIp == null) {
                    _callSetupState.value = Resource.Error("Unable to detect your IP address")
                    return@launch
                }

                // Generate call ID
                val callRef = database.getReference(Constants.CALL_SIGNALS_REF).push()
                val callId = callRef.key ?: throw Exception("Failed to generate call ID")

                // Get receiver profile for name
                val receiverProfileResult = userRepository.getUserProfile(receiverId)
                val receiverName = if (receiverProfileResult is Resource.Success) {
                    receiverProfileResult.data?.name ?: "Unknown"
                } else {
                    "Unknown"
                }

                // Create call signal with caller's IP address
                val callSignal = CallSignal(
                    callId = callId,
                    callerId = currentUser.uid,
                    callerName = callerName,
                    callerIp = callerIp,  // Now includes caller's IP
                    callerPort = myPort,
                    receiverId = receiverId,
                    receiverName = receiverName,
                    status = CallSignal.STATUS_CALLING
                )

                // Save call signal to Firebase
                callRef.setValue(callSignal.toMap()).addOnSuccessListener {
                    Log.d(TAG, "Call signal created: $callId with callerIp: $callerIp")
                    _callSetupState.value = Resource.Success(callId)
                }.addOnFailureListener { e ->
                    Log.e(TAG, "Failed to create call signal", e)
                    _callSetupState.value = Resource.Error("Failed to create call: ${e.message}")
                }

            } catch (e: Exception) {
                Log.e(TAG, "Error initiating call", e)
                _callSetupState.value = Resource.Error(e.message ?: "Failed to initiate call")
            }
        }
    }

    // Get local IP address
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

    companion object {
        private const val TAG = "VoipViewModel"
    }
}