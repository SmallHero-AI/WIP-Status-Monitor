package com.practice.billiardpath.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.practice.billiardpath.R
import com.practice.billiardpath.overlay.OverlayGuideService

class MainActivity : AppCompatActivity() {

    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvVisionLog: TextView

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        updatePermissionStatus()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(this, "未授與通知權限，前景服務通知可能無法顯示", Toast.LENGTH_SHORT).show()
        }
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "請先授予懸浮視窗權限", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            val serviceIntent = Intent(this, OverlayGuideService::class.java).apply {
                action = OverlayGuideService.ACTION_ENABLE_VISION
                putExtra(OverlayGuideService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(OverlayGuideService.EXTRA_PROJECTION_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            tvVisionLog.text = "辨識狀態：MediaProjection 已授權並連結懸浮面板「單幀辨識」"
        } else {
            tvVisionLog.text = "辨識狀態：使用者取消畫面擷取授權"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvVisionLog = findViewById(R.id.tvVisionLog)

        findViewById<MaterialButton>(R.id.btnOpenPractice).setOnClickListener {
            startActivity(Intent(this, PracticeActivity::class.java))
        }

        findViewById<MaterialButton>(R.id.btnGrantOverlay).setOnClickListener {
            requestOverlayPermission()
        }

        findViewById<MaterialButton>(R.id.btnStartOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "請先授予「顯示在其他應用程式上層」權限", Toast.LENGTH_SHORT).show()
                requestOverlayPermission()
                return@setOnClickListener
            }
            ensureNotificationPermission()
            val intent = Intent(this, OverlayGuideService::class.java)
            ContextCompat.startForegroundService(this, intent)
        }

        findViewById<MaterialButton>(R.id.btnStopOverlay).setOnClickListener {
            val stopIntent = Intent(this, OverlayGuideService::class.java).apply {
                action = OverlayGuideService.ACTION_STOP
            }
            startService(stopIntent)
        }

        findViewById<MaterialButton>(R.id.btnStartVisionDemo).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "請先授予懸浮視窗權限", Toast.LENGTH_SHORT).show()
                requestOverlayPermission()
                return@setOnClickListener
            }
            ensureNotificationPermission()
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
        }

        updatePermissionStatus()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
    }

    private fun updatePermissionStatus() {
        val granted = Settings.canDrawOverlays(this)
        tvOverlayStatus.text = getString(
            if (granted) R.string.overlay_permission_granted else R.string.overlay_permission_missing
        )
        tvOverlayStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (granted) R.color.accent_emerald else R.color.accent_amber
            )
        )
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermissionLauncher.launch(intent)
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

