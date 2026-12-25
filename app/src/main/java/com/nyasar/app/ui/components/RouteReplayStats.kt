package com.nyasar.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nyasar.app.R
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.ui.theme.LocalNyasarMotionEnabled
import com.nyasar.app.ui.theme.NyasarElevation
import com.nyasar.app.ui.theme.NyasarRadius
import kotlin.math.roundToInt

/**
 * Chip angka jarak + elevasi yang naik mengikuti animasi garis rute (tombol
 * putar di Detail aktivitas). Tersembunyi sebelum tombol putar pertama kali
 * ditekan; setelah animasi selesai angka tetap menampilkan total rute.
 */
@Composable
fun RouteReplayStats(
    track: List<TrackPoint>,
    replayKey: Int,
    modifier: Modifier = Modifier
) {
    if (replayKey == 0 || track.size < 2) return
    val motionEnabled = LocalNyasarMotionEnabled.current
    val durationMs = remember(track) { adaptiveFlyoverDurationMs(track) }
    val progress = remember { Animatable(0f) }
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(replayKey) {
        started = true
        progress.snapTo(0f)
        if (!motionEnabled) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = durationMs.toInt(),
                    easing = FastOutSlowInEasing
                )
            )
        }
    }
    if (!started) return

    val cumulative = remember(track) {
        val n = track.size
        val dist = DoubleArray(n)
        val gain = DoubleArray(n)
        var totalDist = 0.0
        var totalGain = 0.0
        var lastEle: Double? = null
        for (i in 0 until n) {
            if (i > 0) {
                val a = track[i - 1]
                val b = track[i]
                val dLat = Math.toRadians(b.lat - a.lat)
                val dLon = Math.toRadians(b.lon - a.lon) *
                    kotlin.math.cos(Math.toRadians((a.lat + b.lat) / 2.0))
                totalDist += 6371000.0 * kotlin.math.sqrt(dLat * dLat + dLon * dLon)
            }
            val ele = track[i].elevationM
            if (ele != null) {
                val prev = lastEle
                if (prev != null && ele > prev) totalGain += ele - prev
                lastEle = ele
            }
            dist[i] = totalDist
            gain[i] = totalGain
        }
        Triple(dist, gain, totalGain)
    }
    val dist = cumulative.first
    val gain = cumulative.second
    val hasElevation = cumulative.third > 0.0

    val targetDist = dist.last() * progress.value
    var idx = 0
    while (idx < dist.lastIndex && dist[idx] < targetDist) idx++
    val gainNow = if (idx == 0) {
        0.0
    } else {
        val span = (dist[idx] - dist[idx - 1]).coerceAtLeast(1e-9)
        val f = ((targetDist - dist[idx - 1]) / span).coerceIn(0.0, 1.0)
        gain[idx - 1] + (gain[idx] - gain[idx - 1]) * f
    }

    Surface(
        shape = RoundedCornerShape(NyasarRadius.pill),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        tonalElevation = NyasarElevation.mapControlTonal,
        shadowElevation = NyasarElevation.mapControlShadow,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ReplayStatValue(
                label = stringResource(R.string.stat_distance),
                value = "%.2f km".format(targetDist / 1000.0)
            )
            ReplayStatValue(
                label = stringResource(R.string.elevation_gain),
                value = if (hasElevation) "+${gainNow.roundToInt()} m" else "—"
            )
        }
    }
}

@Composable
private fun ReplayStatValue(label: String, value: String) {
    Column {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
