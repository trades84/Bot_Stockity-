package com.trades84.botstockity

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var updateManager: UpdateManager
    private var launchedOverlay = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateManager = UpdateManager(this)
        openFloatingPanelOrAskPermission()
    }

    override fun onResume() {
        super.onResume()
        if (!launchedOverlay && Settings.canDrawOverlays(this)) {
            startFloatingPanel()
        }
    }

    private fun openFloatingPanelOrAskPermission() {
        if (Settings.canDrawOverlays(this)) {
            startFloatingPanel()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.rgb(10, 17, 29))
        }
        root.addView(TextView(this).apply {
            text = "BOT STOCKITY"
            textSize = 25f
            setTextColor(Color.CYAN)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Izinkan tampil di atas aplikasi lain agar panel floating dapat dibuka."
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 18)
        })
        root.addView(Button(this).apply {
            text = "AKTIFKAN IZIN PANEL"
            setOnClickListener {
                startActivity(Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + packageName)
                ))
            }
        })
        setContentView(root)
    }

    private fun startFloatingPanel() {
        if (launchedOverlay) return
        launchedOverlay = true
        startService(Intent(this, OverlayService::class.java))
        finish()
    }
}
