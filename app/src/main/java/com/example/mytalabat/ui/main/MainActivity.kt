package com.example.mytalabat.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.example.mytalabat.R
import com.example.mytalabat.databinding.ActivityMainBinding
import com.example.mytalabat.ui.auth.login.LoginActivity
import com.example.mytalabat.ui.orders.OrdersFragment
import com.example.mytalabat.ui.products.ProductsFragment
import com.example.mytalabat.ui.profile.ProfileFragment
import com.example.mytalabat.util.IncomingCallService
import com.example.mytalabat.ui.voip.VoipFragment
import com.google.firebase.auth.FirebaseAuth

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    companion object {
        private const val NOTIFICATION_PERMISSION_CODE = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Check if user is logged in
        if (FirebaseAuth.getInstance().currentUser == null) {
            navigateToLogin()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Request notification permission for Android 13+
        requestNotificationPermission()

        // Initialize incoming call service
        initializeIncomingCallService()

        setupViewPager()
        setupBottomNavigation()
    }

    private fun navigateToLogin() {
        val intent = Intent(this, LoginActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        startActivity(intent)
        finish()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    NOTIFICATION_PERMISSION_CODE
                )
            }
        }
    }

    private fun initializeIncomingCallService() {
        // Initialize the incoming call listener for VoIP
        IncomingCallService.initialize(applicationContext)
    }

    private fun setupViewPager() {
        val fragments = listOf(
            ProductsFragment(),  // Home/Products tab (index 0)
            OrdersFragment(),    // Orders tab (index 1)
            VoipFragment(),      // VoIP Call tab (index 2)
            ProfileFragment()    // Profile tab (index 3)
        )

        binding.viewPager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = fragments.size
            override fun createFragment(position: Int): Fragment = fragments[position]
        }

        // Keep all fragments in memory to prevent recreation
        binding.viewPager.offscreenPageLimit = 3

        // Enable swipe between pages
        binding.viewPager.isUserInputEnabled = true

        // Listen to page changes to update bottom nav
        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                // Update bottom navigation selection
                val menuItemId = when (position) {
                    0 -> R.id.nav_home
                    1 -> R.id.nav_orders
                    2 -> R.id.nav_voip
                    3 -> R.id.nav_profile
                    else -> R.id.nav_home
                }
                binding.bottomNavigation.selectedItemId = menuItemId
            }
        })
    }

    private fun setupBottomNavigation() {
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            val position = when (item.itemId) {
                R.id.nav_home -> 0
                R.id.nav_orders -> 1
                R.id.nav_voip -> 2
                R.id.nav_profile -> 3
                else -> 0
            }
            binding.viewPager.currentItem = position
            true
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            NOTIFICATION_PERMISSION_CODE -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    // Permission granted
                } else {
                    // Permission denied - user won't get call notifications
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Don't cleanup here to keep receiving calls in background
    }
}