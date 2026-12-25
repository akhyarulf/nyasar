package com.nyasar.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nyasar.app.recording.SportType
import com.nyasar.app.ui.theme.NyasarRadius

/**
 * Wikiloc-style fixed-pastel difficulty badge, extracted from the browse
 * card so the detail screen shows the IDENTICAL chip (same hue per level
 * across themes/locales — the level reads at a glance in both places).
 */
@Composable
fun DifficultyChip(label: String, wire: String, modifier: Modifier = Modifier) {
    val (fg, bg) = when (wire) {
        "easy" -> Color(0xFF1B5E20) to Color(0xFFE3F2E4)
        "moderate" -> Color(0xFF9A6A00) to Color(0xFFFFF1DB)
        "difficult" -> Color(0xFFB3261E) to Color(0xFFFCE8E6)
        else -> Color(0xFF6A1B9A) to Color(0xFFF3E5F5)
    }
    Surface(color = bg, shape = RoundedCornerShape(NyasarRadius.xs), modifier = modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/** Neutral chip for the trail shape (loop / out-and-back / point-to-point)
 *  — same extraction story as [DifficultyChip]. */
@Composable
fun TrailTypeChip(label: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(NyasarRadius.xs),
        modifier = modifier
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/** Chip jenis olahraga — bentuk sama dengan [TrailTypeChip], dengan ikon
 *  kecil di kiri. */
@Composable
fun SportChip(sportType: SportType, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(NyasarRadius.xs),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                sportType.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(sportType.labelRes),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Satu baris chip rute yang sama di semua detail: Preview rute, Detail
 * aktivitas, dan Detail rute publik. Urutan tetap: kesulitan, bentuk jalur,
 * jenis olahraga. Chip yang datanya kosong tidak ditampilkan.
 */
@Composable
fun RouteChipsRow(
    difficultyLabel: String? = null,
    difficultyWire: String? = null,
    trailLabel: String? = null,
    sportType: SportType? = null,
    modifier: Modifier = Modifier
) {
    val sport = sportType?.takeIf { it != SportType.UNSPECIFIED }
    val hasDifficulty = difficultyLabel != null && difficultyWire != null
    if (!hasDifficulty && trailLabel == null && sport == null) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (hasDifficulty && difficultyLabel != null && difficultyWire != null) {
            DifficultyChip(difficultyLabel, difficultyWire)
        }
        trailLabel?.let { TrailTypeChip(it) }
        sport?.let { SportChip(it) }
    }
}
