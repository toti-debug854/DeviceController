package com.example.devicecontroller

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.method.ScrollingMovementMethod
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val devices = mutableListOf<Device>()
    private lateinit var adapter: DeviceAdapter
    private lateinit var scanner: DeviceScanner

    private lateinit var tvStatus: TextView
    private lateinit var tvResult: TextView
    private lateinit var spProtocol: Spinner
    private lateinit var etPort: EditText
    private lateinit var etPath: EditText
    private lateinit var etPayload: EditText

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()
    private val finishScanRunnable = Runnable { finishScan() }

    // Tuloy ang scan kahit tanggihan ang permission; mDNS/SSDP ay kadalasang gumagana pa rin.
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { startScan() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvResult = findViewById(R.id.tvResult)
        spProtocol = findViewById(R.id.spProtocol)
        etPort = findViewById(R.id.etPort)
        etPath = findViewById(R.id.etPath)
        etPayload = findViewById(R.id.etPayload)
        val btnScan: Button = findViewById(R.id.btnScan)
        val btnSend: Button = findViewById(R.id.btnSend)
        val rvDevices: RecyclerView = findViewById(R.id.rvDevices)

        tvResult.movementMethod = ScrollingMovementMethod()

        adapter = DeviceAdapter(devices)
        rvDevices.layoutManager = LinearLayoutManager(this)
        rvDevices.adapter = adapter

        spProtocol.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            Protocol.values().map { it.label }
        )

        scanner = DeviceScanner(this) { addDevice(it) }

        btnScan.setOnClickListener {
            if (needsPermission()) {
                permissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                startScan()
            }
        }
        btnSend.setOnClickListener { sendCommand() }
    }

    private fun needsPermission(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) !=
            PackageManager.PERMISSION_GRANTED

    private fun startScan() {
        handler.removeCallbacks(finishScanRunnable)
        devices.clear()
        adapter.notifyDataSetChanged()
        tvStatus.text = "Naghahanap..."
        scanner.start()
        handler.postDelayed(finishScanRunnable, 8000)
    }

    private fun finishScan() {
        scanner.stop()
        tvStatus.text = "Tapos na: ${devices.size} device ang nakita."
    }

    private fun addDevice(d: Device) {
        val index = devices.indexOfFirst { it.host == d.host }
        if (index < 0) {
            devices.add(d)
            adapter.notifyItemInserted(devices.size - 1)
        } else {
            val existing = devices[index]
            if (existing.name == existing.host && d.name != d.host) existing.name = d.name
            if (!existing.type.contains(d.type)) existing.type += ", ${d.type}"
            adapter.notifyItemChanged(index)
        }
        tvStatus.text = "Naghahanap... (${devices.size} nakita)"
    }

    private fun sendCommand() {
        val targets = devices.filter { it.selected }
        if (targets.isEmpty()) {
            Toast.makeText(this, "Pumili muna ng device.", Toast.LENGTH_SHORT).show()
            return
        }
        val protocol = Protocol.values()[spProtocol.selectedItemPosition]
        val portOverride = etPort.text.toString().trim().toIntOrNull()
        val path = etPath.text.toString().trim()
        val payload = etPayload.text.toString()

        tvResult.text = ""
        for (d in targets) {
            io.execute {
                val result = try {
                    CommandSender.send(d.host, portOverride ?: d.port, protocol, path, payload)
                } catch (e: Exception) {
                    "ERROR: ${e.javaClass.simpleName}: ${e.message}"
                }
                runOnUiThread { tvResult.append("${d.name} (${d.host}):\n$result\n\n") }
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(finishScanRunnable)
        scanner.stop()
        io.shutdown()
        super.onDestroy()
    }
}
