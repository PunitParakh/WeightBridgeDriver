package com.punit.weightdriver.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.punit.weightdriver.R
import com.punit.weightdriver.core.DeviceKey
import com.punit.weightdriver.core.UsbDeviceMonitor
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DevicesFragment : Fragment() {

    private lateinit var recycler: RecyclerView
    private lateinit var txtEmpty: TextView
    private val adapter = DeviceAdapter()

    private lateinit var monitor: UsbDeviceMonitor
    private var current: List<DeviceKey> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val v = inflater.inflate(R.layout.fragment_devices, container, false)
        recycler = v.findViewById(R.id.recyclerDevices)
        txtEmpty = v.findViewById(R.id.txtEmptyDevices)

        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter

        monitor = UsbDeviceMonitor.getInstance(requireContext())

        return v
    }

    override fun onResume() {
        super.onResume()
        viewLifecycleOwner.lifecycleScope.launch {
            monitor.connected.collectLatest { set ->
                current = set.toList()
                adapter.submit(current)
                updateVisibility()
            }
        }
    }

    private fun updateVisibility() {
        if (current.isEmpty()) {
            recycler.visibility = View.GONE
            txtEmpty.visibility = View.VISIBLE
        } else {
            recycler.visibility = View.VISIBLE
            txtEmpty.visibility = View.GONE
        }
    }

    inner class DeviceAdapter : RecyclerView.Adapter<DeviceAdapter.VH>() {
        private var items: List<DeviceKey> = emptyList()
        fun submit(list: List<DeviceKey>) { items = list; notifyDataSetChanged() }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.txtTitle)
            val subtitle: TextView = v.findViewById(R.id.txtSubtitle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_device, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val d = items[position]
            val serial = d.serial?.takeIf { it.isNotBlank() } ?: "—"
            holder.title.text = "VID:${d.vid} PID:${d.pid}"
            holder.subtitle.text = "Serial: $serial"
        }

        override fun getItemCount(): Int = items.size
    }
}
