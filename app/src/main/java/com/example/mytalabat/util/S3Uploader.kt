package com.example.mytalabat.util

import android.content.Context
import android.net.Uri
import android.util.Log
import com.amazonaws.auth.BasicAWSCredentials
import com.amazonaws.mobileconnectors.s3.transferutility.TransferListener
import com.amazonaws.mobileconnectors.s3.transferutility.TransferObserver
import com.amazonaws.mobileconnectors.s3.transferutility.TransferState
import com.amazonaws.mobileconnectors.s3.transferutility.TransferUtility
import com.amazonaws.regions.Region
import com.amazonaws.regions.Regions
import com.amazonaws.services.s3.AmazonS3Client
import com.amazonaws.services.s3.model.CannedAccessControlList
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object S3Uploader {
    // ✅  S3 Bucket credentials
    private const val ACCESS_KEY = ""
    private const val SECRET_KEY = ""
    private const val BUCKET_NAME = "hamelnam"
    private const val BUCKET_REGION = "eu-north-1"

    private lateinit var s3Client: AmazonS3Client
    private lateinit var transferUtility: TransferUtility
    private var isInitialized = false

    fun initialize(context: Context) {
        if (isInitialized) return

        val credentials = BasicAWSCredentials(ACCESS_KEY, SECRET_KEY)
        s3Client = AmazonS3Client(credentials, Region.getRegion(Regions.fromName(BUCKET_REGION)))
        transferUtility = TransferUtility.builder()
            .context(context)
            .s3Client(s3Client)
            .build()

        isInitialized = true
        Log.d("S3Uploader", "✅ S3Uploader initialized successfully")
    }

    suspend fun uploadImage(
        context: Context,
        uri: Uri,
        folder: String
    ): String = suspendCancellableCoroutine { continuation ->
        try {
            initialize(context)

            // Generate unique filename
            val timestamp = System.currentTimeMillis()
            val fileName = "$folder/${UUID.randomUUID()}_$timestamp.jpg"

            // Get file from URI
            val file = getFileFromUri(context, uri)

            Log.d("S3Uploader", "📤 Starting upload to: $fileName")

            // Upload to S3 with PublicRead ACL
            val uploadObserver: TransferObserver = transferUtility.upload(
                BUCKET_NAME,
                fileName,
                file,
                CannedAccessControlList.PublicRead  // 🔑 KEY FIX: Allow public read access
            )

            uploadObserver.setTransferListener(object : TransferListener {
                override fun onStateChanged(id: Int, state: TransferState?) {
                    Log.d("S3Uploader", "Upload state: $state")

                    when (state) {
                        TransferState.COMPLETED -> {
                            // Construct the S3 URL
                            val s3Url = "https://$BUCKET_NAME.s3.$BUCKET_REGION.amazonaws.com/$fileName"
                            Log.d("S3Uploader", "✅ Upload completed: $s3Url")

                            // Clean up temp file
                            file.delete()

                            if (continuation.isActive) {
                                continuation.resume(s3Url)
                            }
                        }
                        TransferState.FAILED -> {
                            Log.e("S3Uploader", "❌ Upload failed")
                            file.delete()
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    Exception("Failed to upload image to S3")
                                )
                            }
                        }
                        TransferState.CANCELED -> {
                            Log.e("S3Uploader", "❌ Upload canceled")
                            file.delete()
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    Exception("Upload canceled")
                                )
                            }
                        }
                        else -> {
                            // IN_PROGRESS, WAITING, etc.
                            Log.d("S3Uploader", "Upload in progress: $state")
                        }
                    }
                }

                override fun onProgressChanged(id: Int, bytesCurrent: Long, bytesTotal: Long) {
                    if (bytesTotal > 0) {
                        val percentage = ((bytesCurrent.toFloat() / bytesTotal.toFloat()) * 100).toInt()
                        Log.d("S3Uploader", "Progress: $percentage%")
                    }
                }

                override fun onError(id: Int, ex: Exception?) {
                    Log.e("S3Uploader", "🚨 Upload error", ex)
                    file.delete()
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            ex ?: Exception("Unknown upload error")
                        )
                    }
                }
            })

            continuation.invokeOnCancellation {
                uploadObserver.cleanTransferListener()
                file.delete()
                Log.d("S3Uploader", "Upload canceled by coroutine")
            }

        } catch (e: Exception) {
            Log.e("S3Uploader", "🚨 Upload preparation error", e)
            if (continuation.isActive) {
                continuation.resumeWithException(e)
            }
        }
    }

    private fun getFileFromUri(context: Context, uri: Uri): File {
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw Exception("Cannot open file from URI: $uri")

        val tempFile = File(context.cacheDir, "temp_upload_${UUID.randomUUID()}.jpg")
        tempFile.outputStream().use { output ->
            inputStream.copyTo(output)
        }
        inputStream.close()

        Log.d("S3Uploader", "📁 Temporary file created: ${tempFile.absolutePath}")
        return tempFile
    }
}