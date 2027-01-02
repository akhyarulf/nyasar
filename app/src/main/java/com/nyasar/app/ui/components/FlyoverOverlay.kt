package com.nyasar.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nyasar.app.R
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.recording.ShareMetric
import com.nyasar.app.recording.SportType
import com.nyasar.app.ui.theme.NyasarElevation
import com.nyasar.app.ui.theme.NyasarRadius
import com.nyasar.app.ui.theme.RecordAccent
import com.nyasar.app.util.SpeedUtils
import kotlin.math.roundToInt

/**
 * Overlay Flyover ala Strava, digambar di atas peta layar penuh:
 *
 * - Kartu statistik di kiri atas: judul, pace/speed waktu nyata, jarak, dan
 *   elevasi yang naik mengikuti ujung garis. Bisa disembunyikan.
 * - Bilah kontrol di bawah: putar/jeda, kecepatan 1x/2x/4x, tombol Re-Center,
 *   tombol tampil/sembunyi statistik, dan bilah geser progres.
 *
 * [sportType] null untuk rute (tanpa kolom pace/speed, sama seperti Strava).
 */
@Composable
fun FlyoverOverlay(
    controller: FlyoverController,
    track: List<TrackPoint>,
    modifier: Modifier = Modifier,
    title: String? = null,
    sportType: SportType? = null,
    speedUnit: String = "kmh"
) {
    if (!controller.active) return
    // Flyover 3D (peta satelit MapTiler + kamera miring + ekspor MP4) dibuka
    // dari tombol di bilah kontrol, menutupi peta 2D sampai ditutup.
    var show3D by remember { mutableStateOf(false) }
    if (show3D) {
        com.nyasar.app.ui.flyover3d.Flyover3DScreen(
            track = track,
            title = title,
            onClose = { show3D = false },
            modifier = modifier
        )
        return
    }
    Box(modifier) {
        if (controller.statsVisible && track.size >= 2) {
            FlyoverStatsCard(
                track = track,
                progress = controller.progress,
                title = title,
                sportType = sportType,
                speedUnit = speedUnit,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 64.dp, end = 72.dp)
            )
        }
        FlyoverControlBar(
            controller = controller,
            onOpen3D = {
                if (controller.playing) controller.togglePlay()
                show3D = true
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .fillMaxWidth()
        )
    }
}

@Composable
internal fun FlyoverStatsCard(
    track: List<TrackPoint>,
    progress: Float,
    title: String?,
    sportType: SportType?,
    speedUnit: String,
    modifier: Modifier = Modifier
) {
    val data = remember(track) { buildFlyoverStats(track) }
    val eased = flyoverEasing(progress.coerceIn(0f, 1f))
    val targetDist = data.totalDist * eased
    val gainNow = data.gainAt(targetDist)
    val speedNow = data.speedAt(targetDist)
    val metric = sportType?.primaryMetric
    val paceLabel = when (metric) {
        ShareMetric.PACE -> stringResource(R.string.share_stat_pace)
        ShareMetric.SWIM_PACE -> stringResource(R.string.share_stat_pace_100m)
        ShareMetric.ROW_PACE -> stringResource(R.string.share_stat_pace_500m)
        ShareMetric.SPEED -> stringResource(R.string.share_stat_speed)
        else -> null
    }
    val paceValue = when {
        metric == null || speedNow == null -> null
        else -> formatFlyoverSpeed(speedNow, metric, speedUnit)
    }

    Surface(
        shape = RoundedCornerShape(NyasarRadius.md),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        tonalElevation = NyasarElevation.mapControlTonal,
        shadowElevation = NyasarElevation.mapControlShadow,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (paceLabel != null) {
                    FlyoverStatValue(label = paceLabel, value = paceValue ?: "—")
                }
                FlyoverStatValue(
                    label = stringResource(R.string.stat_distance),
                    value = SpeedUtils.formatDistanceWithUnit(targetDist, speedUnit)
                )
                FlyoverStatValue(
                    label = stringResource(R.string.elevation_gain),
                    value = if (data.totalGain > 0.0) "+${gainNow.roundToInt()} m" else "—"
                )
            }
        }
    }
}

@Composable
private fun FlyoverStatValue(label: String, value: String) {
    Column {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun FlyoverControlBar(
    controller: FlyoverController,
    onOpen3D: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progressLabel = stringResource(R.string.flyover_progress_cd)
    Surface(
        shape = RoundedCornerShape(NyasarRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
        tonalElevation = NyasarElevation.mapControlTonal,
        shadowElevation = NyasarElevation.mapControlShadow,
        modifier = modifier
    ) {
        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 4.dp, end = 8.dp)
            ) {
                IconButton(onClick = { controller.togglePlay() }) {
                    Icon(
                        imageVector = if (controller.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (controller.playing) R.string.flyover_pause_cd else R.string.flyover_play_cd
                        ),
                        tint = RecordAccent
                    )
                }
                Surface(
                    shape = RoundedCornerShape(NyasarRadius.pill),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.clickable { controller.cycleSpeed() }
                ) {
                    Text(
                        text = "${controller.speed.toInt()}x",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { controller.toggleStats() }) {
                    Icon(
                        imageVector = if (controller.statsVisible) {
                            Icons.Outlined.Visibility
                        } else {
                            Icons.Outlined.VisibilityOff
                        },
                        contentDescription = stringResource(R.string.flyover_stats_toggle_cd),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = { controller.reCenter() }) {
                    Icon(
                        imageVector = Icons.Outlined.MyLocation,
                        contentDescription = stringResource(R.string.flyover_recenter_cd),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onOpen3D) {
                    Icon(
                        imageVector = Icons.Filled.Terrain,
                        contentDescription = stringResource(R.string.flyover_3d_cd),
                        tint = RecordAccent
                    )
                }
            }
            Slider(
                value = controller.progress,
                onValueChange = { controller.seek(it) },
                valueRange = 0f..1f,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .semantics { contentDescription = progressLabel }
            )
        }
    }
}

/** Data statistik Flyover: jarak & naik per titik, plus kecepatan waktu nyata
 *  (dari timestamp GPS, jendela 10 detik) bila titik punya waktu. */
private class FlyoverStatsData(
    val dist: DoubleArray,
    val gain: DoubleArray,
    val speedKmh: DoubleArray?,
    val totalDist: Double,
    val totalGain: Double
) {
    fun gainAt(target: Double): Double {
        val n = dist.size
        if (n < 2 || target <= 0.0) return 0.0
        if (target >= totalDist) return totalGain
        var idx = 1
        while (idx < n - 1 && dist[idx] < target) idx++
        val span = (dist[idx] - dist[idx - 1]).coerceAtLeast(1e-9)
        val f = ((target - dist[idx - 1]) / span).coerceIn(0.0, 1.0)
        return gain[idx - 1] + (gain[idx] - gain[idx - 1]) * f
    }

    fun speedAt(target: Double): Double? {
        val speeds = speedKmh ?: return null
        val n = dist.size
        if (n == 0) return null
        var idx = 0
        while (idx < n - 1 && dist[idx] < target) idx++
        // Cari nilai valid terdekat (titik tanpa timestamp = NaN).
        for (step in 0..80) {
            val back = idx - step
            if (back >= 0) {
                val v = speeds[back]
                if (!v.isNaN()) return v
            }
            val fwd = idx + step
            if (step > 0 && fwd < n) {
                val v = speeds[fwd]
                if (!v.isNaN()) return v
            }
        }
        return null
    }
}

private fun buildFlyoverStats(track: List<TrackPoint>): FlyoverStatsData {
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
    val validIdx = (0 until n).filter { track[it].timestampEpochMs != null }
    val speeds: DoubleArray? = if (validIdx.size >= 2) {
        val out = DoubleArray(n) { Double.NaN }
        var j = 0
        for (k in validIdx.indices) {
            val i = validIdx[k]
            val t = track[i].timestampEpochMs ?: continue
            while (j < k - 1 && t - (track[validIdx[j + 1]].timestampEpochMs ?: t) >= 10_000L) j++
            if (j < k) {
                val t0 = track[validIdx[j]].timestampEpochMs ?: continue
                val dt = t - t0
                val dd = dist[i] - dist[validIdx[j]]
                if (dt >= 1000L && dd > 0.0) {
                    out[i] = (dd / 1000.0) / (dt / 3_600_000.0)
                }
            }
        }
        if (out.any { !it.isNaN() }) out else null
    } else {
        null
    }
    return FlyoverStatsData(dist, gain, speeds, totalDist, totalGain)
}

private fun formatFlyoverSpeed(speedKmh: Double, metric: ShareMetric, speedUnit: String): String? =
    when (metric) {
        ShareMetric.PACE -> SpeedUtils.formatPace(speedKmh, speedUnit)
        ShareMetric.SPEED -> SpeedUtils.formatSpeed(speedKmh, speedUnit)
        ShareMetric.SWIM_PACE -> formatPacePer(speedKmh, 100.0)
        ShareMetric.ROW_PACE -> formatPacePer(speedKmh, 500.0)
        else -> null
    }

/** Pace per [meters] meter dari kecepatan km/jam, mis. "2:05 /100m". */
private fun formatPacePer(speedKmh: Double, meters: Double): String {
    if (speedKmh <= 0.0) return "-"
    val sec = meters / (speedKmh * 1000.0 / 3600.0)
    if (sec.isNaN() || sec.isInfinite() || sec > 99 * 60) return "-"
    val m = (sec / 60).toInt()
    val s = (sec - m * 60).toInt()
    return "%d:%02d /%dm".format(m, s, meters.toInt())
}
