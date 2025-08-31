package com.punit.weightdriver.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.tabs.TabLayout
import com.punit.weightdriver.R
import com.punit.weightdriver.core.UsbReaderService

class MainActivity : AppCompatActivity() {

    private lateinit var txtStatus: TextView
    private lateinit var txtDevice: TextView
    private lateinit var switchAutoInsert: SwitchMaterial
    private lateinit var switchClipboardOnly: SwitchMaterial
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var btnAccessibility: Button
    private lateinit var btnBattery: Button
    private lateinit var rvHistory: RecyclerView
    private lateinit var tabLayout: TabLayout

    private lateinit var historyAdapter: HistoryAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        txtStatus = findViewById(R.id.txtStatus)
        txtDevice = findViewById(R.id.txtDevice)
        switchAutoInsert = findViewById(R.id.switchAutoInsert)
        switchClipboardOnly = findViewById(R.id.switchClipboardOnly)
        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        btnAccessibility = findViewById(R.id.btnAccessibility)
        btnBattery = findViewById(R.id.btnBattery)
        rvHistory = findViewById(R.id.rvHistory)
        tabLayout = findViewById(R.id.tabLayout)

        // Setup history adapter
        historyAdapter = HistoryAdapter()
        rvHistory.layoutManager = LinearLayoutManager(this)
        rvHistory.adapter = historyAdapter

        // Start Service
        btnStart.setOnClickListener {
            ContextCompat.startForegroundService(
                this,
                Intent(this, UsbReaderService::class.java)
            )
            txtStatus.text = "Status: Running"
        }

        // Stop Service
        btnStop.setOnClickListener {
            stopService(Intent(this, UsbReaderService::class.java))
            txtStatus.text = "Status: Stopped"
            txtDevice.text = "Device: None"
        }

        // Accessibility settings
        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        // Battery optimization settings
        btnBattery.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                startActivity(intent)
            } else {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                intent.data = Uri.parse("package:$packageName")
                startActivity(intent)
            }
        }

        // Tabs → switch between DevicesFragment and History
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                when (tab.position) {
                    0 -> { // Devices
                        supportFragmentManager.beginTransaction()
                            .replace(R.id.fragmentContainer, DevicesFragment())
                            .commit()
                        rvHistory.visibility = RecyclerView.GONE
                    }
                    1 -> { // Recent
                        supportFragmentManager.beginTransaction()
                            .replace(R.id.fragmentContainer, androidx.fragment.app.Fragment()) // empty fragment
                            .commit()
                        rvHistory.visibility = RecyclerView.VISIBLE
                    }
                }
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        // Default tab = Devices
        tabLayout.getTabAt(0)?.select()
    }
}
