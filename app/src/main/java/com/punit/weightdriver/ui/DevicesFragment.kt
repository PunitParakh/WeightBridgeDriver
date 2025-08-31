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

class DevicesFragment : Fragment(), DevicesAdapter.OnDeviceClick {

    private lateinit var recycler: RecyclerView
    private lateinit var adapter: DevicesAdapter
    private lateinit var emptyView: TextView

    private val monitor by lazy { UsbDeviceMonitor.getInstance(requireContext()) }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val v = inflater.inflate(R.layout.fragment_devices, container, false)
        recycler = v.findViewById(R.id.recyclerDevices)
        emptyView = v.findViewById(R.id.txtEmptyDevices)

        adapter = DevicesAdapter(this)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter

        return v
    }

    override fun onStart() {
        super.onStart()
        // Subscribe to connected set from monitor and update UI
        viewLifecycleOwner.lifecycleScope.launch {
            monitor.connected.collectLatest { connectedSet ->
                val list: List<DeviceKey> = connectedSet.toList().sortedWith(compareBy({ it.vid }, { it.pid }))
                adapter.submitList(list)
                if (list.isEmpty()) {
                    emptyView.visibility = View.VISIBLE
                    recycler.visibility = View.GONE
                } else {
                    emptyView.visibility = View.GONE
                    recycler.visibility = View.VISIBLE
                }
            }
        }
    }

    override fun onDeviceClick(device: DeviceKey) {
        // For now show a simple edit / info action. You can expand to a dialog later.
        // We'll just log / no-op to avoid crashes:
        // Toast.makeText(requireContext(), "Clicked ${device.vid}:${device.pid}", Toast.LENGTH_SHORT).show()
    }
}
