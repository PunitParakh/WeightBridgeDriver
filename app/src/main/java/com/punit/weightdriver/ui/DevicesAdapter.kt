package com.punit.weightdriver.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.punit.weightdriver.R
import com.punit.weightdriver.core.DeviceKey

class DevicesAdapter(private val listener: OnDeviceClick)
    : ListAdapter<DeviceKey, DevicesAdapter.VH>(DIFF) {

    interface OnDeviceClick {
        fun onDeviceClick(device: DeviceKey)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_device, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        holder.bind(item)
        holder.itemView.setOnClickListener { listener.onDeviceClick(item) }
    }

    class VH(v: View): RecyclerView.ViewHolder(v) {
        private val title: TextView = v.findViewById(R.id.txtTitle)
        private val subtitle: TextView = v.findViewById(R.id.txtSubtitle)
        // item_device must contain a badge view (txtBadge) — if not present, remove these lines
//        private val badge: TextView? = v.findViewById(R.id.txtBadge)

        fun bind(dk: DeviceKey) {
            val serialPart = dk.serial?.let { " (S:$it)" } ?: ""
            title.text = "VID:${dk.vid} PID:${dk.pid}$serialPart"
            subtitle.text = "Vendor ID: ${dk.vid}  Product ID: ${dk.pid}"

//            badge?.text = "Connected" // adapter only shows connected devices
//            badge?.setBackgroundResource(R.drawable.badge_connected)
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<DeviceKey>() {
            override fun areItemsTheSame(oldItem: DeviceKey, newItem: DeviceKey): Boolean {
                return oldItem.vid == newItem.vid && oldItem.pid == newItem.pid &&
                        (oldItem.serial == newItem.serial)
            }
            override fun areContentsTheSame(oldItem: DeviceKey, newItem: DeviceKey) = oldItem == newItem
        }
    }
}
