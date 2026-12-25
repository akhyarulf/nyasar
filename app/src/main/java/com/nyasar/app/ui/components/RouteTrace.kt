package com.nyasar.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import com.nyasar.app.ui.theme.NyasarTrackGreen
import com.nyasar.app.ui.theme.RecordAccent

/**
 * Garis rute gaya Strava untuk peta statis (kartu Jelajah, detail rute,
 * Riwayat): satu garis oranye solid tanpa casing, ujung dan sambungan bulat,
 * titik mulai hijau, bendera finis kotak-kotak, plus titik "motor" di ujung
 * gambar saat animasi berjalan.
 *
 * Warna tetap palet Nyasar ([RecordAccent]); bentuk dan gerak mengikuti Strava.
 *
 * @param progress 0..1 — 0 belum digambar, 1 garis penuh dengan penanda.
 */
fun DrawScope.drawRouteTrace(
    path: Path,
    progress: Float,
    lineColor: Color = RecordAccent,
    strokeWidth: Float = 4.dp.toPx(),
    showMarkers: Boolean = true
) {
    val p = progress.coerceIn(0f, 1f)
    if (p <= 0f) return
    val measure = PathMeasure()
    measure.setPath(path, false)
    val length = measure.length
    if (length <= 0f) return

    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    if (p >= 1f) {
        drawPath(path, color = lineColor, style = stroke)
    } else {
        val segment = Path()
        measure.getSegment(0f, length * p, segment, true)
        drawPath(segment, color = lineColor, style = stroke)
    }

    val start = measure.getPosition(0f)
    val end = measure.getPosition(if (p >= 1f) length else length * p)

    if (p < 1f) {
        // Titik "motor" di ujung garis yang sedang tumbuh.
        drawCircle(Color.White, radius = strokeWidth * 1.35f, center = end)
        drawCircle(lineColor, radius = strokeWidth * 0.85f, center = end)
    } else if (showMarkers) {
        val radius = strokeWidth * 1.7f
        drawStartDot(start, radius)
        drawFinishFlag(end, radius)
    }
}

/** Titik mulai: hijau di tengah, cincin putih, tepi gelap tipis. */
private fun DrawScope.drawStartDot(center: Offset, radius: Float) {
    drawCircle(Color(0xFF141413), radius = radius, center = center)
    drawCircle(Color.White, radius = radius * 0.82f, center = center)
    drawCircle(NyasarTrackGreen, radius = radius * 0.58f, center = center)
}

/** Bendera finis Strava: lingkaran kotak-kotak hitam-putih dengan tepi gelap. */
private fun DrawScope.drawFinishFlag(center: Offset, radius: Float) {
    val dark = Color(0xFF141413)
    val circle = Path().apply {
        addOval(
            Rect(
                left = center.x - radius,
                top = center.y - radius,
                right = center.x + radius,
                bottom = center.y + radius
            )
        )
    }
    drawCircle(Color.White, radius = radius, center = center)
    clipPath(circle) {
        val cell = radius * 2f / 3f
        val left = center.x - radius
        val top = center.y - radius
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                if ((row + col) % 2 == 0) {
                    drawRect(
                        color = dark,
                        topLeft = Offset(left + col * cell, top + row * cell),
                        size = Size(cell, cell)
                    )
                }
            }
        }
    }
    drawCircle(dark, radius = radius, center = center, style = Stroke(width = radius * 0.3f))
}
