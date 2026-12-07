package com.practice.billiardpath.vision

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread

/**
 * Manages MediaProjection screen capture on a dedicated background HandlerThread.
 * Converts ImageReader RGBA frames into Bitmaps with row-stride padding removal.
 */
class ScreenCaptureManager(private val context: Context) {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null

    private var lastFrameTimeMs = 0L
    @Volatile
    private var pendingSingleCaptureCallback: ((Bitmap?) -> Unit)? = null

    val isActive: Boolean
        get() = mediaProjection != null

    fun start(
        resultCode: Int,
        data: Intent,
        screenWidth: Int,
        screenHeight: Int,
        densityDpi: Int,
        onPeriodicFrame: ((Bitmap) -> Unit)? = null,
        minIntervalMs: Long = 500L
    ) {
        stop()

        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = manager.getMediaProjection(resultCode, data) ?: return
        mediaProjection = projection

        val thread = HandlerThread("BilliardVisionCapture").apply { start() }
        workerThread = thread
        val handler = Handler(thread.looper)
        workerHandler = handler

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stop()
            }
        }, handler)

        val captureW = (screenWidth / 2).coerceAtLeast(320)
        val captureH = (screenHeight / 2).coerceAtLeast(240)

        val reader = ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        reader.setOnImageAvailableListener({ r ->
            var image: Image? = null
            try {
                image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                val now = System.currentTimeMillis()
                val singleCb = pendingSingleCaptureCallback
                if (singleCb == null && (onPeriodicFrame == null || now - lastFrameTimeMs < minIntervalMs)) {
                    return@setOnImageAvailableListener
                }
                lastFrameTimeMs = now

                val bitmap = imageToBitmap(image)
                if (singleCb != null) {
                    pendingSingleCaptureCallback = null
                    singleCb(bitmap)
                } else if (bitmap != null) {
                    onPeriodicFrame?.invoke(bitmap)
                }
            } finally {
                image?.close()
            }
        }, handler)

        virtualDisplay = projection.createVirtualDisplay(
            "BilliardPracticeVision",
            captureW,
            captureH,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    fun requestSingleFrame(callback: (Bitmap?) -> Unit) {
        if (!isActive) {
            callback(null)
            return
        }
        pendingSingleCaptureCallback = callback
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width

        val rawBitmap = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        rawBitmap.copyPixelsFromBuffer(buffer)

        return if (rowPadding == 0) {
            rawBitmap
        } else {
            val cropped = Bitmap.createBitmap(rawBitmap, 0, 0, image.width, image.height)
            rawBitmap.recycle()
            cropped
        }
    }

    fun stop() {
        pendingSingleCaptureCallback = null
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
    }
}

