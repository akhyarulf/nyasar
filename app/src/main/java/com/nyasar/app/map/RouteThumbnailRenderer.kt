package com.nyasar.app.map

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.ui.components.SNAPSHOT_STYLE_URL
import com.nyasar.app.ui.components.drawTraceOnSnapshot
import com.nyasar.app.ui.components.snapshotCameraFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * Menggambar peta rute sekali (peta dasar OpenFreeMap + garis rute oranye
 * Nyasar + titik mulai/finis) lalu mengompresnya jadi WebP kecil (~20–40 KB,
 * 900×540, kualitas 75). Dipakai saat rute dipublikasikan agar pengguna lain
 * cukup mengunduh gambar jadi, bukan merender peta di HP masing-masing.
 *
 * Best-effort: kegagalan (offline, style gagal dimuat) mengembalikan null —
 * rute tetap terbit, dan kartu memakai cara lama (render lokal).
 */
object RouteThumbnailRenderer {

    private const val WIDTH = 900
    private const val HEIGHT = 540
    private const val WEBP_QUALITY = 75
    /** Sama dengan aksen rekam Nyasar (#FF6B2C). */
    private const val TRACE_COLOR_ARGB = 0xFFFF6B2C.toInt()

    suspend fun renderWebP(context: Context, points: List<TrackPoint>): ByteArray? {
        if (points.size < 2) return null
        val pts = decimate(points)
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        val base: Bitmap = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Bitmap?> { cont ->
                try {
                    val camera = snapshotCameraFor(pts, w, h, 14)
                    val snapshotter = MapSnapshotter(
                        context,
                        MapSnapshotter.Options(WIDTH, HEIGHT)
                            .withStyleBuilder(Style.Builder().fromUri(SNAPSHOT_STYLE_URL))
                            .withCameraPosition(camera)
                            .withPixelRatio(1f)
                    )
                    cont.invokeOnCancellation { runCatching { snapshotter.cancel() } }
                    snapshotter.start(
                        { snapshot ->
                            if (cont.isActive) cont.resume(snapshot.bitmap)
                        },
                        { _ ->
                            if (cont.isActive) cont.resume(null)
                        }
                    )
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        } ?: return null

        return withContext(Dispatchers.Default) {
            try {
                val projected = com.nyasar.app.ui.components.projectPointsForCamera(pts, w, h, 14)
                val withTrace = drawTraceOnSnapshot(
                    base = base,
                    projectedPx = projected,
                    ratio = 1f,
                    strokeViewPx = 5f,
                    traceColorArgb = TRACE_COLOR_ARGB
                ) ?: base
                val out = ByteArrayOutputStream()
                @Suppress("DEPRECATION")
                val format = if (Build.VERSION.SDK_INT >= 30) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                val ok = withTrace.compress(format, WEBP_QUALITY, out)
                if (!ok) null else out.toByteArray()
            } catch (_: Exception) {
                null
            }
        }
    }

    /** Pangkas titik agar gambar tetap cepat digambar dan halus. */
    private fun decimate(points: List<TrackPoint>, maxPoints: Int = 300): List<TrackPoint> {
        if (points.size <= maxPoints) return points
        val step = (points.size - 1).toDouble() / (maxPoints - 1)
        return (0 until maxPoints).map { i ->
            points[(i * step).toInt().coerceIn(0, points.lastIndex)]
        }
    }
}
