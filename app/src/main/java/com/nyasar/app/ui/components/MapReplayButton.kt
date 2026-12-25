package com.nyasar.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nyasar.app.R
import com.nyasar.app.ui.theme.NyasarElevation
import com.nyasar.app.ui.theme.RecordAccent

/**
 * Tombol putar bulat di sudut peta rute (bentuk tombol play Strava).
 * Menekannya memutar ulang animasi garis rute dari titik mulai ke finis.
 * Dipakai di semua peta preview: Preview rute, Detail aktivitas, dan Detail
 * rute publik.
 */
@Composable
fun RouteMapReplayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = NyasarElevation.mapControlTonal,
        shadowElevation = NyasarElevation.mapControlShadow,
        modifier = modifier.size(44.dp)
    ) {
        IconButton(onClick = onClick) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.map_replay_cd),
                tint = RecordAccent,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
