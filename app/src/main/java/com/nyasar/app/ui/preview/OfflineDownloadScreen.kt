package com.nyasar.app.ui.preview

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.nyasar.app.ui.theme.LocalFeedCanvas
import com.nyasar.app.ui.theme.LocalFeedCard
import com.nyasar.app.ui.theme.NyasarRadius
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyasar.app.R
import com.nyasar.app.location.LocationRepository
import com.nyasar.app.ui.components.NyasarMapView
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap

/**
 * Two entry modes, per spec §20-23:
 *  - routeId != null: preselects the route's track bounding box (shortcut
 *    from Route Preview → "Download Map Offline", §23). The picker is
 *    still shown and resizable, not a black-box auto-download.
 *  - routeId == null: free area picker (§20 "User HARUS bisa download map
 *    walaupun TIDAK ADA GPX"), previously not possible at all — this
 *    screen required a route unconditionally.
 *
 * Area selection UX (§22 "map, bounding box, drag/resize, Around Me"):
 * rather than a custom draggable overlay (which would fight MapLibre's own
 * pan/pinch gesture handling — see NyasarMapView's onUserGesture doc), the
 * box is a fixed-size frame overlaid on screen and the user pans/zooms the
 * MAP underneath it. The frame's screen corners are converted to lat/lon
 * via MapLibreMap.projection whenever the camera settles, so "drag to
 * resize" becomes "pinch to resize, pan to move" — same gesture vocabulary
 * as the rest of the app, no gesture-recognizer conflicts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineDownloadScreen(
    routeId: String? = null,
    viewModel: OfflineDownloadViewModel = viewModel(),
    onOpenOfflineMaps: () -> Unit = {},
    onBack: () -> Unit
) {
    val isFreeArea = routeId == null
    LaunchedEffect(routeId) { routeId?.let { viewModel.load(it) } }
    val state by viewModel.uiState.collectAsState()
    val provider by viewModel.activeProvider.collectAsState()
    val context = LocalContext.current
    val locationRepository = remember { LocationRepository(context) }
    val scope = rememberCoroutineScope()
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var mapWidthPx by remember { mutableStateOf(0) }
    var mapHeightPx by remember { mutableStateOf(0) }

    // Izin lokasi diminta just-in-time saat tombol "Di sekitar saya"
    // ditekan (pola Strava) — tidak ada dialog izin saat app pertama dibuka.
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch {
                val fix = locationRepository.observeLocation().first()
                mapInstance?.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(LatLng(fix.lat, fix.lon), 13.0)
                )
            }
        }
    }

    // Recomputes the picker box's geographic bounds from whatever screen
    // rect the frame occupies, using the map's current projection. Wired to
    // MapLibre's camera-idle listener so it re-runs after every pan/pinch
    // settles — "drag to resize" becomes pinch-to-resize, pan-to-move.
    // Screen rect comes from the actual MapView pixel size (onSizeChanged
    // below), not any assumed viewport API, so this only depends on
    // confirmed MapLibreMap surface: .projection and addOnCameraIdleListener.
    fun recomputeBoundsFromViewport(map: MapLibreMap, framePaddingFraction: Float = 0.12f) {
        if (mapWidthPx == 0 || mapHeightPx == 0) return
        val proj = map.projection
        val left = mapWidthPx * framePaddingFraction
        val right = mapWidthPx * (1f - framePaddingFraction)
        val top = mapHeightPx * framePaddingFraction
        val bottom = mapHeightPx * (1f - framePaddingFraction)
        val ne = proj.fromScreenLocation(android.graphics.PointF(right, top))
        val sw = proj.fromScreenLocation(android.graphics.PointF(left, bottom))
        val bounds = LatLngBounds.from(ne.latitude, ne.longitude, sw.latitude, sw.longitude)
        viewModel.setBounds(bounds)
    }

    Scaffold(
        containerColor = LocalFeedCanvas.current,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = LocalFeedCanvas.current),
                title = { Text(if (isFreeArea) stringResource(R.string.download_area_offline) else stringResource(R.string.prepare_offline_map)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (!isFreeArea && state.bounds == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    NyasarMapView(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { size ->
                                mapWidthPx = size.width
                                mapHeightPx = size.height
                                mapInstance?.let { recomputeBoundsFromViewport(it) }
                            },
                        provider = provider,
                        // Preview the basemap that will actually be
                        // downloaded (the active one), not the default
                        // provider style — what-you-see is what-you-get.
                        basemapEntry = state.basemap,
                        track = emptyList(),
                        focusBounds = state.bounds,
                        onMapReady = { map ->
                            mapInstance = map
                            // Camera-idle listener is now the only trigger
                            // for the very first recompute too (it fires
                            // once the initial camera position settles).
                            // A manual call here used to race onSizeChanged
                            // (fires once MapView reports its real pixel
                            // size, from 0x0) — both landing back-to-back on
                            // first render made the camera visibly jump/
                            // zoom right after opening this screen.
                            map.addOnCameraIdleListener { recomputeBoundsFromViewport(map) }
                        }
                    )

                    // Fixed picker frame — see recomputeBoundsFromViewport doc.
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(1f - 2 * 0.12f)
                            .fillMaxHeight(1f - 2 * 0.12f)
                            .border(2.dp, MaterialTheme.colorScheme.primary)
                    )

                    if (isFreeArea) {
                        FilledIconButton(
                            onClick = {
                                if (!locationRepository.hasLocationPermission()) {
                                    locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                                } else {
                                    scope.launch {
                                        val fix = locationRepository.observeLocation().first()
                                        mapInstance?.animateCamera(
                                            CameraUpdateFactory.newLatLngZoom(LatLng(fix.lat, fix.lon), 13.0)
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
                        ) {
                            Icon(Icons.Outlined.MyLocation, contentDescription = stringResource(R.string.around_me_cd))
                        }
                    }
                }
            }

            Surface(color = LocalFeedCard.current) {
                Column(Modifier.padding(16.dp).fillMaxWidth()) {
                    // Which basemap will actually be downloaded — previously
                    // this screen never said, and the download silently used
                    // a different style than the map the user was viewing.
                    state.basemap?.let { basemap ->
                        Text(
                            stringResource(R.string.offline_basemap_label, basemap.gpxName),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        if (isFreeArea) {
                            stringResource(R.string.offline_free_area_hint)
                        } else {
                            stringResource(R.string.offline_route_area_hint, state.routeName ?: "")
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    state.estimatedTileCount?.let { count ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            // Explicit "Perkiraan ukuran" framing per spec —
                            // never state a size as if it were exact, since
                            // real tile weight varies a lot by style/zoom
                            // content density (see formatEstimatedSize doc).
                            stringResource(R.string.estimated_size, formatEstimatedSize(count, stringResource(R.string.offline_size_tiles, count))),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(12.dp))

                    // Free-area name field (spec §21 example: "Lawu",
                    // "Klotok" — a real label, not "area-offline-<ts>").
                    // Route downloads already have a real name (the
                    // route's own), so this only applies to isFreeArea.
                    if (isFreeArea && (state.downloadState is DownloadState.Idle || state.downloadState is DownloadState.Error)) {
                        OutlinedTextField(
                            value = state.areaName,
                            onValueChange = viewModel::setAreaName,
                            label = { Text(stringResource(R.string.area_name)) },
                            placeholder = { Text(stringResource(R.string.area_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    // Zoom level choice (spec §22, explicitly listed control).
                    // Only shown before a download starts — changing it
                    // mid/post-download wouldn't do anything meaningful.
                    if (state.downloadState is DownloadState.Idle || state.downloadState is DownloadState.Error) {
                        Text(stringResource(R.string.detail_level), style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(4.dp))
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = state.maxZoom == 16.0,
                                onClick = { viewModel.setMaxZoom(16.0) },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                            ) { Text(stringResource(R.string.standard)) }
                            SegmentedButton(
                                selected = state.maxZoom == 18.0,
                                onClick = { viewModel.setMaxZoom(18.0) },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                            ) { Text(stringResource(R.string.high_detail)) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))

                    when (val ds = state.downloadState) {
                        is DownloadState.Idle -> {
                            // Blocked states render as an explicit reason +
                            // disabled button — never a silently dead button.
                            state.blockedReason?.let { reason ->
                                Text(
                                    when (reason) {
                                        DownloadBlockedReason.PolicyNotAllowed -> stringResource(R.string.offline_policy_blocked)
                                        DownloadBlockedReason.MissingKey -> stringResource(R.string.offline_missing_key)
                                        DownloadBlockedReason.AlreadyDownloaded -> stringResource(R.string.offline_already_downloaded)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                            }
                            Button(
                                onClick = { viewModel.startDownload(routeId ?: "area") },
                                shape = RoundedCornerShape(NyasarRadius.pill),
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                enabled = state.bounds != null && state.blockedReason == null
                            ) {
                                Text(
                                    stringResource(
                                        if (state.blockedReason is DownloadBlockedReason.AlreadyDownloaded)
                                            R.string.offline_already_downloaded_short
                                        else R.string.download_area
                                    )
                                )
                            }
                        }
                        is DownloadState.Loading -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.preparing_download))
                        }
                        is DownloadState.InProgress -> {
                            LinearProgressIndicator(
                                progress = ds.percentage / 100f,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Mengunduh… ${ds.percentage.toInt()}% · ${formatBytes(state.completedSizeBytes)}"
                            )
                            Spacer(Modifier.height(8.dp))
                            // Cancel is only shown/wired once activeRegion is
                            // set (see ViewModel.cancelDownload doc) — that's
                            // the real signal the engine can actually stop
                            // this download, never a button that's shown
                            // regardless and silently does nothing.
                            if (state.activeRegion != null) {
                                OutlinedButton(
                                    onClick = viewModel::cancelDownload,
                                    shape = RoundedCornerShape(NyasarRadius.pill),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.cancel_download))
                                }
                            }
                        }
                        is DownloadState.Done -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Outlined.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.download_complete), style = MaterialTheme.typography.titleMedium)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                state.routeName ?: state.areaName.trim().ifBlank { stringResource(R.string.offline_default_area_name) },
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                stringResource(R.string.estimated_size, formatBytes(state.completedSizeBytes)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.offline_map_available),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onOpenOfflineMaps,
                                    shape = RoundedCornerShape(NyasarRadius.pill)
                                ) { Text(stringResource(R.string.open_map)) }
                                TextButton(onClick = onBack) { Text(stringResource(R.string.done)) }
                            }
                        }
                        is DownloadState.Error -> {
                            Text(
                                stringResource(R.string.download_failed, ds.message),
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { viewModel.startDownload(routeId ?: "area") },
                                shape = RoundedCornerShape(NyasarRadius.pill)
                            ) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Very rough MB estimate — real tile weight varies a lot by style/zoom
 *  content density, but a ballpark beats no number at all (spec §22).
 *  Framed explicitly as an estimate ("~X MB"), never a bare/implied-exact
 *  figure. */
private fun formatEstimatedSize(tileCount: Int, tilesSuffix: String): String {
    val estimatedMb = tileCount * 0.015 // ~15KB/tile rough average for vector styles
    return if (estimatedMb >= 1) "~%.0f MB $tilesSuffix".format(estimatedMb) else "< 1 MB"
}

/** Real, measured size from OfflineRegionStatus — used once a download is
 *  actually in progress or done, never the pre-download estimate. */
private fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024) "%.2f GB".format(mb / 1024.0) else "%.1f MB".format(mb)
}
