package com.example.devicecontroller

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class DeviceAdapter(private val items: List<Device>) :
    RecyclerView.Adapter<DeviceAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val checkBox: CheckBox = view.findViewById(R.id.cbSelected)
        val name: TextView = view.findViewById(R.id.tvName)
        val info: TextView = view.findViewById(R.id.tvInfo)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_device, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val device = items[position]
        holder.name.text = device.name
        holder.info.text = "${device.host}:${device.port} · ${device.type}"

        holder.checkBox.setOnCheckedChangeListener(null)
        holder.checkBox.isChecked = device.selected
        holder.checkBox.setOnCheckedChangeListener { _, checked -> device.selected = checked }
        holder.itemView.setOnClickListener { holder.checkBox.toggle() }
    }

    override fun getItemCount(): Int = items.size
    }
