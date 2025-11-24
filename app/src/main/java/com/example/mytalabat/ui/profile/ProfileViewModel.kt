package com.example.mytalabat.ui.profile

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.mytalabat.data.model.UserProfile
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.UserRepository
import com.example.mytalabat.util.Resource
import com.example.mytalabat.util.S3Uploader
import kotlinx.coroutines.launch

class ProfileViewModel(
    application: Application,
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository
) : AndroidViewModel(application) {

    private val _userProfile = MutableLiveData<Resource<UserProfile>>()
    val userProfile: LiveData<Resource<UserProfile>> = _userProfile

    private val _updateState = MutableLiveData<Resource<Unit>>()
    val updateState: LiveData<Resource<Unit>> = _updateState

    private val _photoUploadState = MutableLiveData<Resource<String>>()
    val photoUploadState: LiveData<Resource<String>> = _photoUploadState

    init {
        S3Uploader.initialize(application)
        loadUserProfile()
    }

    private fun loadUserProfile() {
        val userId = authRepository.getCurrentUser()?.uid
        if (userId == null) {
            _userProfile.value = Resource.Error("User not logged in")
            return
        }

        _userProfile.value = Resource.Loading()
        viewModelScope.launch {
            val result = userRepository.getUserProfile(userId)
            _userProfile.postValue(result)
        }
    }

    fun updateProfile(name: String, phoneNumber: String) {
        val userId = authRepository.getCurrentUser()?.uid
        if (userId == null) {
            _updateState.value = Resource.Error("User not logged in")
            return
        }

        _updateState.value = Resource.Loading()
        viewModelScope.launch {
            val updates = mapOf(
                "name" to name,
                "phoneNumber" to phoneNumber
            )
            val result = userRepository.updateUserProfile(userId, updates)
            _updateState.postValue(result)

            if (result is Resource.Success) {
                loadUserProfile()
            }
        }
    }

    fun uploadProfilePhoto(uri: Uri) {
        val userId = authRepository.getCurrentUser()?.uid
        if (userId == null) {
            _photoUploadState.value = Resource.Error("User not logged in")
            return
        }

        _photoUploadState.value = Resource.Loading()
        viewModelScope.launch {
            try {
                val url = S3Uploader.uploadImage(getApplication(), uri, "profiles")
                Log.d("ProfileViewModel", "Photo uploaded: $url")

                val result = userRepository.updateProfilePictureUrl(userId, url)
                if (result is Resource.Success) {
                    _photoUploadState.postValue(Resource.Success(url))
                    loadUserProfile()
                } else {
                    _photoUploadState.postValue(Resource.Error(result.message ?: "Upload failed"))
                }
            } catch (e: Exception) {
                Log.e("ProfileViewModel", "Error uploading photo", e)
                _photoUploadState.postValue(Resource.Error(e.message ?: "Upload failed"))
            }
        }
    }

    fun reloadProfile() {
        loadUserProfile()
    }

    fun signOut() {
        authRepository.signOut()
    }
}