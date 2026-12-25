package com.nyasar.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nyasar.app.R
import com.nyasar.app.ui.theme.NyasarElevation
import com.nyasar.app.ui.theme.RecordAccent
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapLibreMap

/** Sudut kemiringan kamera untuk mode 3D. MapLibre membatasi maksimum 60°. */
const val MAP_3D_TILT_DEG = 55.0

/**
 * Tombol bulat "3D" di peta (bentuk tombol 3D Strava). Aktif = teks oranye.
 * Menekan sekali memiringkan kamera, menekan lagi mengembalikan peta datar.
 */
@Composable
fun Map3DButton(
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = NyasarElevation.mapControlTonal,
        shadowElevation = NyasarElevation.mapControlShadow,
        modifier = modifier
            .size(44.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.map_3d_label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (active) RecordAccent else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Miringkan kamera ke mode 3D (55°) kalau belum miring. Peta yang sudah
 * miring dibiarkan apa adanya. Mengembalikan true bila peta miring.
 * Dipakai tombol putar di Preview rute / Detail rute publik: animasi garis
 * berjalan dengan kamera miring 3D.
 */
fun tiltMap3D(map: MapLibreMap?): Boolean {
    map ?: return false
    val cam = map.cameraPosition
    if (cam.tilt >= MAP_3D_TILT_DEG / 2.0) return true
    val position = CameraPosition.Builder(cam)
        .tilt(MAP_3D_TILT_DEG)
        .build()
    map.animateCamera(CameraUpdateFactory.newCameraPosition(position), 600)
    return true
}

/**
 * Miringkan kamera ke mode 3D (55°), atau kembali datar (0°) kalau sudah
 * miring. Mengembalikan true bila peta sekarang dalam mode 3D.
 */
fun toggleMap3D(map: MapLibreMap?): Boolean {
    map ?: return false
    val cam = map.cameraPosition
    val to3D = cam.tilt < MAP_3D_TILT_DEG / 2.0
    val position = CameraPosition.Builder(cam)
        .tilt(if (to3D) MAP_3D_TILT_DEG else 0.0)
        .build()
    map.animateCamera(CameraUpdateFactory.newCameraPosition(position), 600)
    return to3D
}
