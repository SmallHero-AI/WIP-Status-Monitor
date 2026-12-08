package com.practice.billiardpath.overlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.practice.billiardpath.R
import com.practice.billiardpath.math.BankPathCalculator
import com.practice.billiardpath.math.Point2D
import com.practice.billiardpath.math.TableBounds
import com.practice.billiardpath.ui.MainActivity
import com.practice.billiardpath.vision.HsvPracticeBallDetector
import com.practice.billiardpath.vision.ScreenCaptureManager

/**
 * Foreground service hosting:
 * 1) Full-screen transparent OverlayCanvasView (supports touch-passthrough lock)
 * 2) Draggable floating control panel (1..10 bounces, mirror toggle, table edit toggle)
 * 3) Optional MediaProjection single-frame capture wired to TableVisionAnalyzer
 */
class OverlayGuideService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayCanvasView: OverlayCanvasView
    private lateinit var canvasParams: WindowManager.LayoutParams

    private lateinit var controlPanelView: View
    private lateinit var panelParams: WindowManager.LayoutParams

    private lateinit var tvOverlayBounces: TextView
    private lateinit var tvOverlayStatusLine: TextView
    private lateinit var btnToggleTouchLock: Button
    private lateinit var btnToggleMirrorOverlay: Button
    private lateinit var btnToggleTableEdit: Button
    private lateinit var btnToggleVisibility: Button

    private val mainHandler = Handler(Looper.getMainLooper())
    private val visionDetector = HsvPracticeBallDetector(sampleStep = 3)
    private var captureManager: ScreenCaptureManager? = null

    private var viewsAttached = false
    private var isCollapsed = true

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        captureManager = ScreenCaptureManager(this)
        createNotificationChannel()
        startForegroundSafely(includeMediaProjection = false)
        attachOverlayViews()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_ENABLE_VISION -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                }
                if (resultCode == Activity.RESULT_OK && data != null) {
                    startForegroundSafely(includeMediaProjection = true)
                    val (w, h, dpi) = getScreenMetrics()
                    captureManager?.start(
                        resultCode = resultCode,
                        data = data,
                        screenWidth = w,
                        screenHeight = h,
                        densityDpi = dpi
                    )
                    tvOverlayStatusLine.text = "畫面擷取架構已就緒，可點擊「單幀辨識」"
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundSafely(includeMediaProjection: Boolean) {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val type = if (includeMediaProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (includeMediaProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                0
            }
            if (type != 0) {
                startForeground(NOTIFICATION_ID, notification, type)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun attachOverlayViews() {
        if (viewsAttached) return

        overlayCanvasView = OverlayCanvasView(this)
        canvasParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        controlPanelView = LayoutInflater.from(this).inflate(R.layout.overlay_control_panel, null)
        panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 120
        }

        bindControlPanelEvents()

        overlayCanvasView.onStatusChanged = { status ->
            tvOverlayStatusLine.text = status
        }

        windowManager.addView(overlayCanvasView, canvasParams)
        windowManager.addView(controlPanelView, panelParams)
        viewsAttached = true
    }

    private fun bindControlPanelEvents() {
        tvOverlayBounces = controlPanelView.findViewById(R.id.tvOverlayBounces)
        tvOverlayStatusLine = controlPanelView.findViewById(R.id.tvOverlayStatusLine)
        btnToggleTouchLock = controlPanelView.findViewById(R.id.btnToggleTouchLock)
        btnToggleMirrorOverlay = controlPanelView.findViewById(R.id.btnToggleMirrorOverlay)
        btnToggleTableEdit = controlPanelView.findViewById(R.id.btnToggleTableEdit)
        btnToggleVisibility = controlPanelView.findViewById(R.id.btnToggleVisibility)

        val panelBody = controlPanelView.findViewById<View>(R.id.panelBody)
        val btnCollapse = controlPanelView.findViewById<TextView>(R.id.btnToggleCollapse)
        val dragHandle = controlPanelView.findViewById<View>(R.id.panelDragHandle)

        // Allow dragging the floating control panel around screen
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        dragHandle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = panelParams.x
                    initialY = panelParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    panelParams.x = initialX + (event.rawX - initialTouchX).toInt()
                    panelParams.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(controlPanelView, panelParams)
                    true
                }
                else -> false
            }
        }

        btnCollapse.setOnClickListener {
            isCollapsed = !isCollapsed
            panelBody.visibility = if (isCollapsed) View.GONE else View.VISIBLE
            btnCollapse.text = if (isCollapsed) "⚙ 設定（展開）" else "✕ 收合設定"
        }

        controlPanelView.findViewById<Button>(R.id.btnFullScreenOverlay).setOnClickListener {
            overlayCanvasView.setFullScreenBounds()
        }

        val seekBounces = controlPanelView.findViewById<SeekBar>(R.id.seekOverlayBounces)
        seekBounces.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val bounces = progress + BankPathCalculator.MIN_BOUNCES
                tvOverlayBounces.text = "反彈段數：$bounces / 10"
                overlayCanvasView.maxBounces = bounces
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnToggleTouchLock.setOnClickListener {
            val newLocked = !overlayCanvasView.touchLocked
            overlayCanvasView.touchLocked = newLocked
            canvasParams.flags = if (newLocked) {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            } else {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            }
            windowManager.updateViewLayout(overlayCanvasView, canvasParams)
            btnToggleTouchLock.text = if (newLocked) "鎖定穿透: 開" else "鎖定穿透: 關"
        }

        btnToggleMirrorOverlay.setOnClickListener {
            val next = !overlayCanvasView.showMirrorGuide
            overlayCanvasView.showMirrorGuide = next
            btnToggleMirrorOverlay.text = if (next) "鏡像點: 開" else "鏡像點: 關"
        }

        btnToggleTableEdit.setOnClickListener {
            val next = !overlayCanvasView.tableEditMode
            overlayCanvasView.tableEditMode = next
            btnToggleTableEdit.text = if (next) "框線調整: 開" else "框線調整: 關"
        }

        btnToggleVisibility.setOnClickListener {
            val next = !overlayCanvasView.overlayVisible
            overlayCanvasView.overlayVisible = next
            btnToggleVisibility.text = if (next) "隱藏線條" else "顯示線條"
        }

        controlPanelView.findViewById<Button>(R.id.btnDetectOnce).setOnClickListener {
            runSingleFrameVision()
        }

        controlPanelView.findViewById<Button>(R.id.btnCloseOverlay).setOnClickListener {
            stopSelf()
        }
    }

    private fun runSingleFrameVision() {
        val manager = captureManager
        if (manager == null || !manager.isActive) {
            tvOverlayStatusLine.text = "尚未開啟 MediaProjection，請由主畫面啟動偵測架構"
            return
        }
        tvOverlayStatusLine.text = "單幀畫面擷取與 HSV 分析中..."
        manager.requestSingleFrame { bitmap ->
            if (bitmap == null) {
                mainHandler.post {
                    tvOverlayStatusLine.text = "擷取影格失敗"
                }
                return@requestSingleFrame
            }

            val viewW = overlayCanvasView.width.coerceAtLeast(1).toFloat()
            val viewH = overlayCanvasView.height.coerceAtLeast(1).toFloat()
            val scaleX = bitmap.width / viewW
            val scaleY = bitmap.height / viewH

            val currentBounds = overlayCanvasView.getCurrentTableBounds()
            val scaledHint = TableBounds(
                left = currentBounds.left * scaleX,
                top = currentBounds.top * scaleY,
                right = currentBounds.right * scaleX,
                bottom = currentBounds.bottom * scaleY
            )

            val result = visionDetector.analyze(bitmap, calibratedTableHint = scaledHint)
            bitmap.recycle()

            val mappedCue = result.cueBall?.let {
                Point2D(it.center.x / scaleX, it.center.y / scaleY)
            }
            val mappedTarget = result.targetBall?.let {
                Point2D(it.center.x / scaleX, it.center.y / scaleY)
            }

            mainHandler.post {
                overlayCanvasView.applyDetectedPositions(mappedCue, mappedTarget)
                tvOverlayStatusLine.text = result.diagnosticNote
            }
        }
    }

    private fun getScreenMetrics(): Triple<Int, Int, Int> {
        val dpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), dpi)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(dm)
            Triple(dm.widthPixels, dm.heightPixels, dpi)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notify_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openMainIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openMainIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, OverlayGuideService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_billiard_notify)
            .setContentTitle(getString(R.string.notify_title))
            .setContentText(getString(R.string.notify_text))
            .setContentIntent(pendingOpen)
            .addAction(0, "停止", pendingStop)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        captureManager?.stop()
        captureManager = null
        if (viewsAttached) {
            runCatching { windowManager.removeView(overlayCanvasView) }
            runCatching { windowManager.removeView(controlPanelView) }
            viewsAttached = false
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "billiard_overlay_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_STOP = "com.practice.billiardpath.ACTION_STOP"
        const val ACTION_ENABLE_VISION = "com.practice.billiardpath.ACTION_ENABLE_VISION"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_PROJECTION_DATA = "extra_projection_data"
    }
}

