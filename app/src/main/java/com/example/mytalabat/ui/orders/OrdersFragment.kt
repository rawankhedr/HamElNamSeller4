package com.example.mytalabat.ui.orders

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.mytalabat.data.remote.FirebaseDataSource
import com.example.mytalabat.data.repository.AuthRepository
import com.example.mytalabat.data.repository.OrderRepository
import com.example.mytalabat.databinding.FragmentOrdersBinding
import com.example.mytalabat.util.Resource
import com.example.mytalabat.util.SnackbarHelper
import kotlinx.coroutines.launch

class OrdersFragment : Fragment() {

    private var _binding: FragmentOrdersBinding? = null
    private val binding get() = _binding!!

    private val viewModel: OrdersViewModel by viewModels {
        OrdersViewModelFactory(
            requireActivity().application,
            AuthRepository(FirebaseDataSource()),
            OrderRepository()
        )
    }

    private lateinit var orderAdapter: OrderAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOrdersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupObservers()
        viewModel.loadOrders()
    }

    private fun setupRecyclerView() {
        orderAdapter = OrderAdapter(
            onAcceptClick = { order ->
                showAcceptDialog(order)
            },
            onRejectClick = { order ->
                showRejectDialog(order)
            },
            onMarkReadyClick = { order ->
                showMarkReadyDialog(order)
            }
        )

        binding.rvOrders.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = orderAdapter
        }
    }

    private fun showAcceptDialog(order: com.example.mytalabat.data.model.Order) {
        AlertDialog.Builder(requireContext())
            .setTitle("Accept Order")
            .setMessage("Accept this order and start preparing it?")
            .setPositiveButton("Yes") { _, _ ->
                viewModel.acceptOrder(order)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showRejectDialog(order: com.example.mytalabat.data.model.Order) {
        AlertDialog.Builder(requireContext())
            .setTitle("Reject Order")
            .setMessage("Are you sure you want to reject this order? This action cannot be undone.")
            .setPositiveButton("Yes") { _, _ ->
                viewModel.rejectOrder(order)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showMarkReadyDialog(order: com.example.mytalabat.data.model.Order) {
        // If it's a pickup order, skip the delivery choice
        if (order.deliveryType == "pickup") {
            val messageText = "Mark this order as ready for pickup?\n"

            AlertDialog.Builder(requireContext())
                .setTitle("Ready for Pickup")
                .setMessage(messageText)
                .setPositiveButton("Yes, Ready") { _, _ ->
                    viewModel.markAsReadyForDelivery(order, false, "pickup")
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        // For delivery orders, ask who will deliver
        val messageText = "Who will deliver this order?\n"

        AlertDialog.Builder(requireContext())
            .setTitle("Choose Delivery Method")
            .setMessage(messageText)
            .setPositiveButton("Shop") { _, _ ->
                // Shop delivers - change status to "delivery by shop"
                viewModel.markAsReadyForDelivery(order, true, "delivery by shop")
            }
            .setNegativeButton("Delivery App") { _, _ ->
                // Delivery app delivers - change status to "delivering"
                viewModel.markAsReadyForDelivery(order, false, "delivering")
            }
            .setNeutralButton("Cancel") { _, _ ->
                // Cancel the order
                viewModel.rejectOrder(order)
            }
            .show()
    }

    private fun setupObservers() {
        lifecycleScope.launch {
            viewModel.ordersFlow.collect { resource ->
                when (resource) {
                    is Resource.Loading -> {
                        binding.progressBar.visibility = View.VISIBLE
                        binding.tvEmpty.visibility = View.GONE
                    }
                    is Resource.Success -> {
                        binding.progressBar.visibility = View.GONE
                        val orders = resource.data ?: emptyList()

                        if (orders.isEmpty()) {
                            binding.tvEmpty.visibility = View.VISIBLE
                            binding.rvOrders.visibility = View.GONE
                        } else {
                            binding.tvEmpty.visibility = View.GONE
                            binding.rvOrders.visibility = View.VISIBLE
                            orderAdapter.submitList(orders)
                        }
                    }
                    is Resource.Error -> {
                        binding.progressBar.visibility = View.GONE
                        Toast.makeText(context, resource.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        viewModel.updateState.observe(viewLifecycleOwner) { resource ->
            when (resource) {
                is Resource.Loading -> {
                    binding.progressBar.visibility = View.VISIBLE
                }
                is Resource.Success -> {
                    binding.progressBar.visibility = View.GONE
                    view?.let { v ->
                        SnackbarHelper.showOrderStatusSnackbar(v, "updated")
                    }
                }
                is Resource.Error -> {
                    binding.progressBar.visibility = View.GONE
                    Toast.makeText(context, resource.message, Toast.LENGTH_LONG).show()
                }
            }
        }

        // New order notification
        viewModel.newOrderEvent.observe(viewLifecycleOwner) { event ->
            when (event) {
                is OrdersViewModel.NewOrderEvent.NewOrder -> {
                    view?.let { v ->
                        SnackbarHelper.showNewOrderSnackbar(
                            v,
                            event.orderId,
                            event.buyerName,
                            event.totalPrice
                        )
                    }
                }
            }
        }

        // Auto-reject event (only happens when insufficient inventory)
        viewModel.autoRejectEvent.observe(viewLifecycleOwner) { event ->
            when (event) {
                is OrdersViewModel.AutoRejectEvent.Rejected -> {
                    view?.let { v ->
                        SnackbarHelper.showOrderAutoRejectedSnackbar(
                            v,
                            event.orderId,
                            event.reason
                        )
                    }
                }
            }
        }

        // Stock alerts
        viewModel.stockAlertEvent.observe(viewLifecycleOwner) { alert ->
            when (alert) {
                is OrdersViewModel.StockAlert.OutOfStock -> {
                    view?.let { v ->
                        SnackbarHelper.showOutOfStockSnackbar(v, alert.productName)
                    }
                }
                is OrdersViewModel.StockAlert.LowStock -> {
                    view?.let { v ->
                        SnackbarHelper.showLowStockSnackbar(
                            v,
                            alert.productName,
                            alert.quantityLeft
                        )
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}