package com.example.mytalabat.ui.voip

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.example.mytalabat.data.remote.FirebaseDataSource
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.UserRepository
import com.example.mytalabat.databinding.FragmentVoipBinding
import com.example.mytalabat.util.Resource

class VoipFragment : Fragment() {

    private var _binding: FragmentVoipBinding? = null
    private val binding get() = _binding!!

    private val viewModel: VoipViewModel by viewModels {
        val dataSource = FirebaseDataSource()
        VoipViewModelFactory(
            AuthRepository(dataSource),
            UserRepository(dataSource)
        )
    }

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Toast.makeText(requireContext(), "Microphone permission granted", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(requireContext(), "Microphone permission is required for calling", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVoipBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        checkAudioPermission()
        setupObservers()
        setupListeners()
    }

    private fun checkAudioPermission() {
        when {
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED -> {
                // Permission already granted
            }
            else -> {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun setupObservers() {
        viewModel.callSetupState.observe(viewLifecycleOwner) { resource ->
            when (resource) {
                is Resource.Loading -> {
                    binding.progressBar.visibility = View.VISIBLE
                    binding.btnStartCall.isEnabled = false
                }
                is Resource.Success -> {
                    binding.progressBar.visibility = View.GONE
                    binding.btnStartCall.isEnabled = true

                    resource.data?.let { callId ->
                        // Navigate to Active Call Activity
                        val intent = Intent(requireContext(), ActiveCallActivity::class.java).apply {
                            putExtra("CALL_ID", callId)
                            putExtra("IS_CALLER", true)
                            putExtra("RECEIVER_ID", binding.etReceiverId.text.toString())
                            putExtra("RECEIVER_IP", binding.etReceiverIp.text.toString())
                            putExtra("RECEIVER_PORT", binding.etReceiverPort.text.toString().toInt())
                            putExtra("MY_PORT", binding.etMyPort.text.toString().toInt())
                        }
                        startActivity(intent)
                    }
                }
                is Resource.Error -> {
                    binding.progressBar.visibility = View.GONE
                    binding.btnStartCall.isEnabled = true
                    Toast.makeText(requireContext(), "Failed to start call: ${resource.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun setupListeners() {
        binding.btnStartCall.setOnClickListener {
            if (validateInputs()) {
                if (ContextCompat.checkSelfPermission(
                        requireContext(),
                        Manifest.permission.RECORD_AUDIO
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    Toast.makeText(requireContext(), "Microphone permission required", Toast.LENGTH_SHORT).show()
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    return@setOnClickListener
                }

                val receiverId = binding.etReceiverId.text.toString().trim()
                val receiverIp = binding.etReceiverIp.text.toString().trim()
                val receiverPort = binding.etReceiverPort.text.toString().toInt()
                val myPort = binding.etMyPort.text.toString().toInt()

                viewModel.initiateCall(receiverId, receiverIp, receiverPort, myPort)
            }
        }
    }

    private fun validateInputs(): Boolean {
        val receiverId = binding.etReceiverId.text.toString().trim()
        val receiverIp = binding.etReceiverIp.text.toString().trim()
        val receiverPort = binding.etReceiverPort.text.toString().trim()
        val myPort = binding.etMyPort.text.toString().trim()

        if (receiverId.isEmpty()) {
            binding.tilReceiverId.error = "Receiver ID is required"
            return false
        }
        binding.tilReceiverId.error = null

        if (receiverIp.isEmpty()) {
            binding.tilReceiverIp.error = "IP address is required"
            return false
        }
        binding.tilReceiverIp.error = null

        if (receiverPort.isEmpty()) {
            binding.tilReceiverPort.error = "Port is required"
            return false
        }

        val port = receiverPort.toIntOrNull()
        if (port == null || port !in 1024..65535) {
            binding.tilReceiverPort.error = "Port must be between 1024-65535"
            return false
        }
        binding.tilReceiverPort.error = null

        if (myPort.isEmpty()) {
            binding.tilMyPort.error = "Your listening port is required"
            return false
        }

        val localPort = myPort.toIntOrNull()
        if (localPort == null || localPort !in 1024..65535) {
            binding.tilMyPort.error = "Port must be between 1024-65535"
            return false
        }
        binding.tilMyPort.error = null

        return true
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}