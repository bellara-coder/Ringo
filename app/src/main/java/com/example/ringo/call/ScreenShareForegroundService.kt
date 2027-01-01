package com.example.ringo.call

import android.app.Activity
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.ringo.RingoApp
import java.io.ByteArrayOutputStream

class ScreenShareForegroundService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_DATA_INTENT = "extra_data_intent"
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var lastFrameSentMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as RingoApp
        app.container.callScheduler.ensureNotificationChannels()

        val notif = NotificationCompat.Builder(this, CallScheduler.CHANNEL_SERVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Ringo Screen Sharing Active")
            .setContentText("Your screen is visible to Ringo during this call")
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(2002, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(2002, notif)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val dataIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_DATA_INTENT)
        }

        if (resultCode != Activity.RESULT_OK || dataIntent == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val mpm = getSystemService(MediaProjectionManager::class.java)
        projection = mpm?.getMediaProjection(resultCode, dataIntent)
        val dm = resources.displayMetrics
        val width = (dm.widthPixels / 2).coerceAtLeast(360)
        val height = (dm.heightPixels / 2).coerceAtLeast(640)
        val dpi = dm.densityDpi

        handlerThread = HandlerThread("RingoScreenCapture").apply { start() }
        val handler = Handler(handlerThread!!.looper)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ reader ->
                val now = System.currentTimeMillis()
                val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    if (now - lastFrameSentMs >= 1100L) {
                        lastFrameSentMs = now
                        val plane = img.planes[0]
                        val buffer = plane.buffer
                        val pixelStride = plane.pixelStride
                        val rowStride = plane.rowStride
                        val rowPadding = rowStride - pixelStride * width
                        val bmp = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888)
                        bmp.copyPixelsFromBuffer(buffer)
                        val cropped = Bitmap.createBitmap(bmp, 0, 0, width, height)
                        val out = ByteArrayOutputStream()
                        cropped.compress(Bitmap.CompressFormat.JPEG, 55, out)
                        app.container.liveClient.sendVideoJpegFrame(out.toByteArray())
                        bmp.recycle()
                        cropped.recycle()
                    }
                } finally {
                    img.close()
                }
            }, handler)
        }

        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                CallForegroundService.setScreenSharing(false)
                stopSelf()
            }
        }, handler)

        virtualDisplay = projection?.createVirtualDisplay(
            "RingoScreenShare",
            width,
            height,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            handler
        )
        CallForegroundService.setScreenSharing(true)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        CallForegroundService.setScreenSharing(false)
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { projection?.stop() }
        runCatching { handlerThread?.quitSafely() }
        super.onDestroy()
    }
}
