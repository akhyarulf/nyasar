package com.nyasar.app.ui.flyover3d

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nyasar.app.R
import java.io.File

/**
 * Layanan latar untuk ekspor Flyover 3D menjadi file MP4.
 *
 * Merekam layar (MediaProjection + MediaRecorder, H.264/MP4) selama animasi
 * Flyover 3D berjalan penuh di layar, lalu menyimpan file ke
 * `cacheDir/exports/flyover_<waktu>.mp4`. File itu bisa dibagikan lewat
 * FileProvider (lihat `file_paths.xml`: `cache-path exports/`).
 *
 * Android 10+ mewajibkan foreground service sebelum MediaProjection dipakai;
 * Android 14+ juga mewajibkan tipe `mediaProjection` dan izin
 * FOREGROUND_SERVICE_MEDIA_PROJECTION (ada di manifest).
 */
class FlyoverExportService : Service() {

    private var recorder: MediaRecorder? = null
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var outputPath: String? = null
    private var stopping = false
    private val handler = Handler(Looper.getMainLooper())
    private val timeoutRunnable = Runnable {
        // Pengaman: kalau ada gangguan dan sinyal selesai tidak datang,
        // rekaman berhenti sendiri (maks. 90 detik).
        finishExport(true)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                outputPath = intent.getStringExtra(EXTRA_PATH)
                startAsForeground()
                val result = startRecording(resultCode, data, outputPath)
                if (result != null) {
                    broadcastError(result)
                    stopSelf()
                } else {
                    handler.postDelayed(timeoutRunnable, MAX_DURATION_MS)
                }
            }
            ACTION_STOP -> {
                if (recorder == null && projection == null) {
                    stopSelf()
                } else {
                    finishExport(true)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.flyover_export_notif_channel),
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
    }

    private fun startAsForeground() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.flyover_export_notif_title))
            .setContentText(getString(R.string.flyover_export_notif_body))
            .setSmallIcon(R.drawable.ic_navigation)
            .setOngoing(true)
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    /** Mulai merekam; mengembalikan pesan error bila gagal, atau null bila sukses. */
    private fun startRecording(resultCode: Int, data: Intent?, path: String?): String? {
        if (resultCode != Activity.RESULT_OK || data == null || path.isNullOrBlank()) {
            return "invalid_request"
        }
        return try {
            val mgr = getSystemService(MediaProjectionManager::class.java)
                ?: return "no_projection_manager"
            val proj = mgr.getMediaProjection(resultCode, data)
                ?: return "no_projection"
            projection = proj
            // Android 14+ mewajibkan Callback terdaftar sebelum createVirtualDisplay.
            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    if (!stopping) finishExport(true)
                }
            }, handler)
            val metrics = resources.displayMetrics
            val width = ((metrics.widthPixels / 2) * 2).coerceAtLeast(2)
            val height = ((metrics.heightPixels / 2) * 2).coerceAtLeast(2)
            File(path).parentFile?.mkdirs()
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            rec.setVideoSize(width, height)
            rec.setVideoFrameRate(30)
            rec.setVideoEncodingBitRate(8_000_000)
            rec.setOutputFile(path)
            rec.prepare()
            val surface = rec.surface
            virtualDisplay = proj.createVirtualDisplay(
                "nyasar_flyover",
                width,
                height,
                metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                null
            )
            rec.start()
            recorder = rec
            null
        } catch (t: Throwable) {
            cleanupRecorder()
            runCatching { projection?.stop() }
            projection = null
            t.message ?: "start_failed"
        }
    }

    private fun finishExport(success: Boolean) {
        if (stopping) return
        stopping = true
        handler.removeCallbacks(timeoutRunnable)
        val saveOk = cleanupRecorder()
        runCatching { projection?.stop() }
        projection = null
        val path = outputPath
        if (success && saveOk && path != null && File(path).length() > 0L) {
            broadcast(Intent(ACTION_DONE).setPackage(packageName).putExtra(EXTRA_PATH, path))
        } else {
            if (path != null) runCatching { File(path).delete() }
            broadcastError("record_failed")
        }
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    /** Hentikan dan lepas MediaRecorder + VirtualDisplay; true bila file berhasil ditutup. */
    private fun cleanupRecorder(): Boolean {
        var ok = true
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        val rec = recorder
        recorder = null
        if (rec != null) {
            ok = runCatching { rec.stop() }.isSuccess
            runCatching { rec.reset() }
            runCatching { rec.release() }
        }
        return ok
    }

    private fun broadcastError(message: String) {
        broadcast(
            Intent(ACTION_ERROR)
                .setPackage(packageName)
                .putExtra(EXTRA_MESSAGE, message)
        )
    }

    private fun broadcast(intent: Intent) {
        runCatching { sendBroadcast(intent) }
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeoutRunnable)
        if (!stopping) {
            cleanupRecorder()
            runCatching { projection?.stop() }
            projection = null
        }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "nyasar_flyover_export"
        private const val NOTIF_ID = 4712
        private const val MAX_DURATION_MS = 90_000L

        const val ACTION_START = "com.nyasar.app.action.FLYOVER_EXPORT_START"
        const val ACTION_STOP = "com.nyasar.app.action.FLYOVER_EXPORT_STOP"
        const val ACTION_DONE = "com.nyasar.app.action.FLYOVER_EXPORT_DONE"
        const val ACTION_ERROR = "com.nyasar.app.action.FLYOVER_EXPORT_ERROR"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_PATH = "path"
        const val EXTRA_MESSAGE = "message"

        /** Nama file MP4 baru di `cacheDir/exports`. */
        fun newOutputFile(context: Context): File {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            return File(dir, "flyover_${System.currentTimeMillis()}.mp4")
        }

        /** Mulai perekaman layar dengan izin [resultCode]/[data] dari dialog sistem. */
        fun start(context: Context, resultCode: Int, data: Intent, path: String) {
            val intent = Intent(context, FlyoverExportService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
                putExtra(EXTRA_PATH, path)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        /** Hentikan perekaman dan selesaikan file MP4. */
        fun stop(context: Context) {
            val intent = Intent(context, FlyoverExportService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
