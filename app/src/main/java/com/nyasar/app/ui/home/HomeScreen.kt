package com.nyasar.app.ui.home

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.ui.res.stringResource
import com.nyasar.app.R
import com.nyasar.app.ui.waypoint.WaypointCrosshairScreen
import com.nyasar.app.ui.waypoint.rememberCrosshairCameraState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyasar.app.data.db.RouteEntity
import com.nyasar.app.map.StyleVariant
import com.nyasar.app.recording.RecordingStatus
import com.nyasar.app.ui.components.EmptyState
import com.nyasar.app.ui.components.NyasarMapView
import com.nyasar.app.ui.components.ZoomControls
import com.nyasar.app.ui.components.pressScale
import com.nyasar.app.ui.recording.RecordingViewModel
import com.nyasar.app.ui.recording.RecoveryDialog
import com.nyasar.app.ui.theme.LocalFeedCanvas
import com.nyasar.app.ui.theme.LocalFeedCard
import com.nyasar.app.ui.theme.NyasarRadius
import com.nyasar.app.ui.theme.NyasarSpacing
import com.nyasar.app.ui.theme.RecordAccent
import com.nyasar.app.ui.components.AnimatedAppear
import com.nyasar.app.ui.components.Stagger
import kotlin.math.roundToInt

/**
 * P3: the map is the home screen (spec Section 10) -- not a dashboard with a
 * list in front of it. Existing entry points (route list, import, history,
 * settings) are preserved exactly (spec Section 19 rule 8: "pertahankan fitur
 * existing"), just relocated: the route list moves into a bottom sheet
 * reachable from the search bar instead of being the default view.
 *
 * Recording flow entry point (Start Activity, route-less) is unchanged --
 * spec Section 13: "gunakan flow existing", not a second recording flow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel = viewModel(),
    recordingViewModel: RecordingViewModel = viewModel(),
    waypointViewModel: com.nyasar.app.ui.waypoint.WaypointViewModel = viewModel(),
    pendingImportUri: Uri? = null,
    onImportConsumed: () -> Unit = {},
    // PART 4: "Lihat di Peta" from OfflineMapsScreen. One-shot — mirrors
    // pendingImportUri/onImportConsumed immediately above (same file, same
    // established "pending value + consumed callback" idiom for a one-time
    // cross-screen event) rather than a new pattern. Null on every normal
    // Home open, so default/normal Home behavior is untouched unless this
    // is explicitly supplied.
    pendingFocusBounds: org.maplibre.android.geometry.LatLngBounds? = null,
    onFocusBoundsConsumed: () -> Unit = {},
    onOpenRoute: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
    onStartRecording: () -> Unit = {},
    onResumeRecording: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenDrawRoute: () -> Unit = {},
    /** Buka Route Detail PUBLIK (rute milik orang lain) — dipakai kartu
     *  "jelajah peta". Berbeda dari [onOpenRoute], yang membuka preview rute
     *  LOKAL di Library. */
    onOpenPublicRoute: (String) -> Unit = {}
) {
    val routes by viewModel.routes.collectAsState(initial = emptyList())
    val importError by viewModel.importError.collectAsState()
    val currentLocation by viewModel.currentLocation.collectAsState()
    val followMode by viewModel.followMode.collectAsState()
    val rotateWithHeading by viewModel.rotateWithHeading.collectAsState()
    val provider by viewModel.provider.collectAsState()
    val styleVariant by viewModel.styleVariant.collectAsState()
    val selectedBasemap by viewModel.selectedBasemap.collectAsState()
    val offlineOverlayEnabled by viewModel.offlineOverlayEnabled.collectAsState()
    val offlineAreas by viewModel.offlineAreas.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()

    // Task 4 gap (P3 audit): recovery was previously only checked once the
    // user manually opened RecordingScreen, so a process kill while
    // recording never surfaced anything unless the user happened to
    // navigate there themselves. Home is where the app actually reopens
    // to (spec: "MAP ADALAH HOME"), so the check belongs here — reuses
    // RecordingViewModel.checkForRecovery()/RecoveryDialog exactly as
    // RecordingScreen does, no duplicated recovery logic.
    val recoveryCandidate by recordingViewModel.recoveryCandidate.collectAsState()
    LaunchedEffect(Unit) { recordingViewModel.checkForRecovery() }

    // P3J §1/§6: live status of whatever recording is currently running
    // (or not) — see the bottom-action-button block below for why Home
    // needs this. Same service-bound state RecordingScreen itself reads,
    // not a separate signal that could drift out of sync with it.
    val recordingUiState by recordingViewModel.uiState.collectAsState()

    // P3E2: user-created waypoints, tap-to-add on the map.
    val userWaypoints by waypointViewModel.waypoints.collectAsState()
    // v7: only INDEPENDENT pins render on Home — route/activity-linked ones
    // are their own screens' context (see WaypointContext).
    val independentWaypoints by waypointViewModel.independentWaypoints.collectAsState()
    val pendingWaypointTap by waypointViewModel.pendingTap.collectAsState()
    val selectedWaypoint by waypointViewModel.selectedWaypoint.collectAsState()
    val editingWaypoint by waypointViewModel.editingWaypoint.collectAsState()
    val waypointContext by waypointViewModel.context.collectAsState()
    // v7: crosshair picker entry — Home has no route/activity context, so
    // saved pins from here are always independent.
    var showCrosshair by remember { mutableStateOf(false) }

    var showRoutesSheet by remember { mutableStateOf(false) }
    var showBasemapSheet by remember { mutableStateOf(false) }
    var mapInstance by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    // Mode 3D: kamera miring + bangunan 3D (tombol "3D" ala Strava).
    var is3D by remember { mutableStateOf(false) }
    var mapBearing by remember { mutableStateOf(0f) }
    // Waymarked Trails overlays — shared persisted state (ViewModel reads the
    // same DataStore row Recording/RoutePreview use). Required now that all 3
    // map screens borrow ONE MapView: a per-screen set would let whichever
    // screen mounts last strip the others' overlays from the single loaded
    // style. Previously this was a local `remember` (and before that, missing
    // wiring entirely — the checkboxes did nothing on this screen).
    val activeOverlays by viewModel.activeOverlays.collectAsState()
    // "Jalur Saya" overlay: app-wide persisted switch + reactive lines from
    // the same repository the Library reads. The lines flow only parses GPX
    // while the switch is ON (see HomeViewModel.myRouteLines).
    val myRoutesEnabled by viewModel.myRoutesOverlayEnabled.collectAsState()
    // Data-section toggles (picker sheet) — waypoint pins gate, app-wide.
    val waypointsVisible by viewModel.waypointsVisible.collectAsState()
    val myRouteLines by viewModel.myRouteLines.collectAsState()
    // "Jelajah peta": rute PUBLIK di area kamera (konsep Strava). Acuannya
    // peta yang sedang dilihat, bukan posisi pengguna — lihat HomeViewModel.
    val exploreEnabled by viewModel.exploreEnabled.collectAsState()
    val exploreLines by viewModel.exploreRoutes.collectAsState()
    val exploreSelectedId by viewModel.exploreSelectedId.collectAsState()
    val exploreRevision by viewModel.exploreRevision.collectAsState()
    val exploreDetail by viewModel.exploreDetail.collectAsState()
    val exploreNotice by viewModel.exploreNotice.collectAsState()
    val exploreLoading by viewModel.exploreLoading.collectAsState()

    val pickGpx = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { viewModel.importGpx(it) }
    }

    // A GPX opened from a file manager or shared into the app (spec section
    // 5: "Open GPX melalui Android Share/Open With") lands here once -- after
    // import we jump straight to Route Preview instead of leaving the user
    // to find it in the list themselves.
    LaunchedEffect(pendingImportUri) {
        pendingImportUri?.let { uri ->
            viewModel.importGpx(uri) { routeId ->
                onImportConsumed()
                onOpenRoute(routeId)
            }
        }
    }

    // Starts the GPS stream once permission is actually granted. Izin sendiri
    // diminta just-in-time saat tombol lokasi ditekan (pola Strava) — tidak
    // ada dialog izin saat app pertama dibuka.
    LaunchedEffect(Unit) {
        viewModel.startLocationUpdatesIfPermitted()
    }

    val hasLocationPermission = viewModel.hasLocationPermission()
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startLocationUpdatesIfPermitted()
            viewModel.centerOnLocation()
        }
    }

    // PART 4: apply an incoming "focus this area" request once. Uses the
    // exact same MapLibre call NyasarMapView's own initial-focus effect
    // uses (CameraUpdateFactory.newLatLngBounds, same 40px padding) — not a
    // second focus mechanism, just invoked here instead of inside
    // NyasarMapView's style-setup effect, because that effect is
    // deliberately NOT re-keyed on focusBounds (see its own comment on why
    // — re-keying it risks the same camera feedback loop OfflineDownloadScreen
    // already had to work around). Waits for mapInstance so a request that
    // arrives before the map finishes its first frame isn't dropped.
    // Explicitly calls onUserPanned() first (spec: "JANGAN mengaktifkan
    // follow mode saat fokus ke area offline") — reuses the same function
    // an actual manual pan already calls, rather than adding new follow-
    // state; Home then sits statically on the focused area exactly as it
    // would after any other manual pan.
    LaunchedEffect(pendingFocusBounds, mapInstance) {
        val bounds = pendingFocusBounds ?: return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        viewModel.onUserPanned()
        map.moveCamera(
            org.maplibre.android.camera.CameraUpdateFactory.newLatLngBounds(bounds, 40)
        )
        onFocusBoundsConsumed()
    }

    Box(Modifier.fillMaxSize()) {
        // --- MAP: fills the whole screen, everything else floats on top ---
        val userLatLng = currentLocation?.let {
            org.maplibre.android.geometry.LatLng(it.lat, it.lon)
        }
        NyasarMapView(
            modifier = Modifier.fillMaxSize(),
            provider = provider,
            styleVariant = styleVariant,
            basemapEntry = selectedBasemap,
            // Opt into the shared MapView so Home ↔ RoutePreview ↔ Recording
            // reuse one GL surface/tile cache/style instead of rebuilding the
            // map on every screen switch. Basemap/overlays state is persisted
            // in SettingsRepository, so it's identical on all 3 screens.
            shared = true,
            activeOverlays = activeOverlays,
            // "Jalur Saya" overlay — app-wide persisted flag + reactive
            // line data; no active route on Home, so every line renders
            // inactive (gray/dashed).
            myRoutes = myRouteLines,
            // Rute publik di area ini — garis oranye, biru saat dipilih.
            exploreRoutes = exploreLines,
            exploreRevision = exploreRevision,
            exploreSelectedId = exploreSelectedId,
            onExploreRouteClick = { id -> viewModel.selectExploreRoute(id) },
            onCameraIdle = viewModel::onMapCameraIdle,
            // Downloaded-areas overlay (Settings → Offline): green = complete
            // for the active basemap's style, gray = still downloading.
            offlineAreas = if (offlineOverlayEnabled) offlineAreas else emptyList(),
            track = emptyList(),
            waypoints = emptyList(),
            // v7: Home shows INDEPENDENT pins only — route/activity-linked
            // waypoints belong to their own screens (context filtering).
            userWaypoints = independentWaypoints,
            waypointsVisible = waypointsVisible,
            onUserWaypointClick = { id ->
                waypointViewModel.selectWaypoint(independentWaypoints.firstOrNull { it.id == id })
            },
            onMapLongPress = { lat, lon ->
                waypointViewModel.onMapLongPress(lat, lon, currentLocation?.elevationM)
            },
            userLocation = userLatLng,
            userHeadingDeg = currentLocation?.bearingDeg,
            accuracyMeters = currentLocation?.accuracyMeters,
            followUser = followMode,
            rotateWithHeading = rotateWithHeading,
            onUserGesture = viewModel::onUserPanned,
            onMapReady = { mapInstance = it },
            onBearingChanged = { mapBearing = it }
        )

        // --- TOP: unified tab header over the map --------------------------
        // Same compact header recipe as Library/Explore/Profile. Title is the
        // screen name ("Maps"/"Peta") — not the app name, which already lives
        // in the launcher/splash (user feedback 2026-09). The header search
        // action still opens the route sheet; no separate floating pill.
        // --- TOP: kolom cari pil mengambang di atas peta (bentuk Strava). ---
        // Peta adalah layar penuh, jadi tidak ada header solid: kolom cari
        // berbentuk pil kartu feed, duduk di atas peta. Ketuk = buka sheet
        // daftar rute, sama seperti ikon cari sebelumnya.
        // Bar atas bentuk Strava Maps: satu kartu gelap sudut 16dp berisi
        // ikon olahraga oranye + chevron (kiri), teks cari (tengah), dan
        // "Rute" + ikon simpan (kanan). Fungsi tetap: ikon kiri = jelajah
        // rute publik, teks cari = sheet daftar rute, "Rute" = sheet yang sama.
        val searchPillInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPaddingCompat()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp)
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(NyasarRadius.card),
            color = LocalFeedCard.current,
            tonalElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlTonal,
            shadowElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlShadow,
            border = BorderStroke(
                com.nyasar.app.ui.theme.NyasarControl.hairline,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            )
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val exploreHit = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(NyasarRadius.pill))
                        .pressScale(exploreHit)
                        .clickable(
                            interactionSource = exploreHit,
                            indication = null
                        ) {
                            viewModel.toggleExplore()
                            if (!exploreEnabled) {
                                mapInstance?.let { map ->
                                    runCatching { map.projection.visibleRegion.latLngBounds }
                                        .getOrNull()
                                        ?.let { viewModel.onMapCameraIdle(it) }
                                }
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.Hiking,
                        contentDescription = stringResource(R.string.explore_map_cd),
                        tint = RecordAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    Icon(
                        Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(NyasarRadius.pill))
                        .clickable(
                            interactionSource = searchPillInteraction,
                            indication = null,
                            onClick = { showRoutesSheet = true }
                        )
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.route_search_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                val routesHit = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(NyasarRadius.pill))
                        .pressScale(routesHit)
                        .clickable(
                            interactionSource = routesHit,
                            indication = null,
                            onClick = { showRoutesSheet = true }
                        )
                        .padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.BookmarkBorder,
                        contentDescription = stringResource(R.string.routes_dock_title),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.routes_dock_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
        }

        // Baris chip filter di bawah bar atas (bentuk chip Strava: tanpa
        // ikon, pill gelap; yang aktif memakai garis tepi + teks oranye).
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPaddingCompat()
                .padding(start = 12.dp, end = 12.dp, top = 74.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MapFilterChip(
                label = stringResource(R.string.explore_map_cd),
                selected = exploreEnabled,
                onClick = {
                    viewModel.toggleExplore()
                    if (!exploreEnabled) {
                        mapInstance?.let { map ->
                            runCatching { map.projection.visibleRegion.latLngBounds }
                                .getOrNull()
                                ?.let { viewModel.onMapCameraIdle(it) }
                        }
                    }
                }
            )
            MapFilterChip(
                label = stringResource(R.string.library),
                onClick = { showRoutesSheet = true }
            )
        }

        importError?.let {
            // Toast-style banners share one recipe now: shared radius token
            // + the standard fade-and-rise entrance, so every screen's
            // floating banner behaves identically.
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Surface(
                    // Below the header bar — same lane as the GPS banners
                    // (header = status-bar inset + 40dp chip + 10+10 padding
                    // + 1dp hairline; +8dp breathing gap).
                    modifier = Modifier
                        .statusBarsPaddingCompat()
                        .padding(top = 120.dp, start = 16.dp, end = MapTopBannerEndPadding),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.sm)
                ) {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        if (!hasLocationPermission) {
            // Spec Section 12: "jika GPS tidak tersedia, tampilkan state
            // yang jelas. Jangan crash." -- covers permission-denied too,
            // not just a hardware/signal outage.
            // P3J §10 fix: this used to be plain, unclickable text telling
            // the user to go open system settings themselves with no way
            // to get there from the app ("berikan jalur retry/settings").
            // Now the whole banner is a tap target that opens this app's
            // exact permission page.
            val context = androidx.compose.ui.platform.LocalContext.current
            val bannerInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Surface(
                    // Below the header bar (header ~64dp + gap): no overlap
                    // with the header, and nothing else floats here anymore.
                    modifier = Modifier
                        .statusBarsPaddingCompat()
                        .padding(top = 114.dp, start = 16.dp, end = MapTopBannerEndPadding)
                        .pressScale(bannerInteraction)
                        .clickable(
                            interactionSource = bannerInteraction,
                            indication = null
                        ) {
                            context.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", context.packageName, null)
                                )
                            )
                        },
                    color = LocalFeedCard.current,
                    shape = RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.card)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            stringResource(R.string.gps_permission_banner),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.tap_to_open_settings),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        } else if (currentLocation == null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPaddingCompat()
                    .padding(top = 120.dp, start = 16.dp, end = MapTopBannerEndPadding),
                color = LocalFeedCard.current,
                shape = RoundedCornerShape(NyasarRadius.card)
            ) {
                Text(
                    stringResource(R.string.gps_searching),
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        } else {
            // Real accuracy from the last fix (spec P3A GPS UX: "GPS
            // accuracy") — no synthetic/estimated number, straight from
            // GpsFix.accuracyMeters, sumber yang sama dengan stat bar rekam.
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPaddingCompat()
                    .padding(top = 120.dp),
                color = LocalFeedCard.current,
                shape = RoundedCornerShape(NyasarRadius.sm)
            ) {
                Text(
                    "GPS \u00b1${currentLocation?.accuracyMeters?.roundToInt() ?: 0} m",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // --- RIGHT: grouped vertical stack (Layer / Lokasi / Gambar Rute),
        // positioned above bottom bar with matching padding ---
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Tombol bulat terpisah di sisi kanan peta, bentuk Strava Maps:
            // 3D, lapisan peta, lokasi, gambar rute, tambah waypoint.
            com.nyasar.app.ui.components.Map3DButton(
                active = is3D,
                onClick = { is3D = com.nyasar.app.ui.components.toggleMap3D(mapInstance) }
            )
            RoundIconButton(
                icon = Icons.Outlined.Layers,
                contentDescription = stringResource(R.string.map_layer_cd),
                onClick = { showBasemapSheet = true }
            )
            RoundIconButton(
                icon = if (rotateWithHeading) Icons.Outlined.Navigation else Icons.Outlined.MyLocation,
                contentDescription = if (rotateWithHeading) stringResource(R.string.heading_up_mode_cd) else stringResource(R.string.go_to_location_cd),
                tint = if (followMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                onClick = {
                    if (viewModel.hasLocationPermission()) {
                        viewModel.centerOnLocation()
                    } else {
                        locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    }
                }
            )
            RoundIconButton(
                icon = Icons.Outlined.Edit,
                contentDescription = stringResource(R.string.draw_route_cd),
                onClick = onOpenDrawRoute
            )
            // v7: crosshair waypoint picker — Home context = independent
            // pin (no route/activity to link to from here).
            RoundIconButton(
                icon = Icons.Outlined.Place,
                contentDescription = stringResource(R.string.add_waypoint_cd),
                onClick = { showCrosshair = true }
            )
        }

        // Compass — top-end, BELOW the header bar and on the same end lane as
        // the right-hand control column.
        //
        // Two off-by-a-few-dp values used to make it read as clipped against
        // the screen edge (reported from a device screenshot): top = 62.dp put
        // its top edge on the header's hairline, so the dark circle vanished
        // into the dark bar and looked cut off, and end = 12.dp sat 4dp closer
        // to the edge than the four round buttons below it (which use 16.dp),
        // so it looked pressed against the glass. 72.dp matches the banner lane
        // (banners now stop 72dp short of the end, so they cannot collide) and
        // 16.dp matches the control column.
        com.nyasar.app.ui.components.CompassButton(
            bearingDeg = mapBearing,
            onClick = { mapInstance?.let { it.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.bearingTo(0.0)) } },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPaddingCompat()
                .padding(end = 16.dp, top = 120.dp)
                .size(44.dp)
        )

        // --- Status jelajah peta (memuat / kosong / gagal / zoom terlalu
        // jauh). Satu chip di atas bottom bar; tidak menutupi tombol kanan. ---
        if (exploreEnabled && (exploreLoading || exploreNotice != null)) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = 84.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(NyasarRadius.pill),
                tonalElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlTonal
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (exploreLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    Text(
                        stringResource(exploreNotice ?: R.string.explore_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // --- Kartu rute yang diketuk di peta (bentuk kartu rute Strava Maps):
        // judul, chip kesulitan hijau + metrik satu baris, nama pembuat,
        // lalu aksi oranye buka detail. Tombol tutup di kanan atas. ---
        exploreDetail?.let { route ->
            val difficulty = com.nyasar.app.data.supabase.BrowseRepository.DifficultyFilter
                .fromWire(route.difficulty ?: "")
            val trailShape = com.nyasar.app.data.supabase.BrowseRepository.TrailTypeFilter
                .fromWire(route.trailType ?: "")
            val metrics = buildList {
                add("%.2f km".format(route.distanceMeters / 1000.0))
                route.elevationGainM?.let { add("${it.roundToInt()} m") }
                route.movingTimeMs?.takeIf { ms -> ms > 0 }?.let { add(formatShortDuration(it)) }
            }.joinToString(" \u00b7 ")
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 12.dp, end = 12.dp, bottom = 84.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(NyasarRadius.lg))
                    .background(LocalFeedCard.current)
                    .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            route.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            difficulty?.let { FlatTag(stringResource(it.labelRes)) }
                            trailShape?.let { FlatTag(stringResource(it.labelRes)) }
                            Text(
                                metrics,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                route.username ?: stringResource(R.string.browse_unknown_author),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(NyasarRadius.pill))
                                .clickable(onClick = { onOpenPublicRoute(route.id) })
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.NearMe,
                                contentDescription = null,
                                tint = RecordAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(R.string.explore_open_detail),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = RecordAccent
                            )
                        }
                    }
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(onClick = { viewModel.clearExploreSelection() }),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.explore_close_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Zoom +/- removed per feedback — recenter + pinch-to-zoom cover
        // this, the buttons were just extra clutter.

        // --- BOTTOM: live recording pill (tap = back into the session) ---
        // AnimatedContent between hidden/shown so the pill slides up/fades
        // in when a recording starts and back out when it ends, instead of
        // popping. Slide distance is small — it sits at the bottom edge.
        androidx.compose.animation.AnimatedVisibility(
            visible = recordingUiState.status == RecordingStatus.RECORDING ||
                recordingUiState.status == RecordingStatus.PAUSED,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.slideInVertically(
                initialOffsetY = { it / 2 },
                animationSpec = androidx.compose.animation.core.tween(
                    com.nyasar.app.ui.theme.NyasarMotion.BASE_MS,
                    easing = com.nyasar.app.ui.theme.NyasarMotion.EmphasizedDecelerate
                )
            ) + androidx.compose.animation.fadeIn(
                animationSpec = androidx.compose.animation.core.tween(
                    com.nyasar.app.ui.theme.NyasarMotion.BASE_MS,
                    easing = com.nyasar.app.ui.theme.NyasarMotion.EmphasizedDecelerate
                )
            ),
            exit = androidx.compose.animation.slideOutVertically(
                targetOffsetY = { it / 2 },
                animationSpec = androidx.compose.animation.core.tween(
                    com.nyasar.app.ui.theme.NyasarMotion.BASE_MS,
                    easing = com.nyasar.app.ui.theme.NyasarMotion.EmphasizedAccelerate
                )
            ) + androidx.compose.animation.fadeOut(
                animationSpec = androidx.compose.animation.core.tween(
                    com.nyasar.app.ui.theme.NyasarMotion.BASE_MS,
                    easing = com.nyasar.app.ui.theme.NyasarMotion.EmphasizedAccelerate
                )
            )
        ) {
            val pillInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
                    .clip(RoundedCornerShape(NyasarRadius.card))
                    .background(LocalFeedCard.current)
                    .pressScale(pillInteraction)
                    .clickable(
                        interactionSource = pillInteraction,
                        indication = null,
                        onClick = onResumeRecording
                    )
            ) {
                Row(
                    Modifier.padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Lingkaran ikon dengan titik rekam yang berdenyut saat
                    // merekam — satu objek besar, sama seperti byline kartu.
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        RecordingPulseDot(
                            active = recordingUiState.status == RecordingStatus.RECORDING,
                            color = com.nyasar.app.ui.theme.RecordAccent
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (recordingUiState.status == RecordingStatus.PAUSED) stringResource(R.string.recording_paused) else stringResource(R.string.recording_active),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "%.2f km".format(recordingUiState.distanceMeters / 1000.0),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        stringResource(R.string.continue_recording),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }
    }

    if (showBasemapSheet) {
        com.nyasar.app.ui.components.BasemapPickerSheet(
            selected = selectedBasemap,
            onSelect = { entry ->
                viewModel.setBasemap(entry)
                showBasemapSheet = false
            },
            activeOverlays = activeOverlays,
            onToggleOverlay = { overlay ->
                viewModel.toggleOverlay(overlay)
            },
            myRoutesEnabled = myRoutesEnabled,
            onToggleMyRoutes = { viewModel.setMyRoutesOverlayEnabled(!myRoutesEnabled) },
            waypointsVisible = waypointsVisible,
            onToggleWaypoints = { viewModel.setWaypointsVisible(!waypointsVisible) },
            offlineAreasEnabled = offlineOverlayEnabled,
            onToggleOfflineAreas = { viewModel.setOfflineOverlayEnabled(!offlineOverlayEnabled) },
            onDismiss = { showBasemapSheet = false }
        )
    }

    if (showRoutesSheet) {
        RoutesBottomSheet(
            routes = routes,
            searchQuery = searchQuery,
            onSearchQueryChange = viewModel::setSearchQuery,
            onImportClick = { pickGpx.launch("*/*") },
            onOpenRoute = { routeId ->
                showRoutesSheet = false
                onOpenRoute(routeId)
            },
            onDeleteRoute = viewModel::deleteRoute,
            onDismiss = { showRoutesSheet = false }
        )
    }

    recoveryCandidate?.let { candidate ->
        RecoveryDialog(
            activityName = candidate.name,
            onResume = {
                recordingViewModel.resumeRecovered()
                // Jump straight to the live recording UI rather than
                // resuming silently behind Home — user explicitly asked
                // to continue, they should see distance/time ticking.
                // Distinct callback from onStartRecording: the service is
                // already running (resumeRecovered just started it), so
                // this must land on a screen that only observes, not one
                // that calls startRecording() again on top of it.
                onResumeRecording()
            },
            onStopAndSave = recordingViewModel::stopAndSaveRecovered,
            onDiscard = recordingViewModel::discardRecovered
        )
    }

    // v7: crosshair placement overlay — "layar terakhir": rendered ON TOP
    // of this screen's own map, so it opens at exactly the camera position
    // + zoom the user was already looking at (never teleported, never
    // re-zoomed; track lines and overlays stay visible underneath).
    val crosshairTarget by rememberCrosshairCameraState(mapInstance, showCrosshair)
    if (showCrosshair) {
        WaypointCrosshairScreen(
            cameraTarget = crosshairTarget,
            attachments = com.nyasar.app.ui.waypoint.WaypointAttachments(),
            onSave = { lat, lon, name, category, linkedRouteId, linkedActivityId ->
                // Home offers no link options, so the crosshair's picker is
                // hidden and these arrive as null — but forward them as-is
                // instead of discarding, so the crosshair's choice (not a
                // hardcode) is what gets saved.
                waypointViewModel.confirmCrosshairWaypointFrom(lat, lon, name, category, null, linkedRouteId, linkedActivityId)
                showCrosshair = false
            },
            onDismiss = { showCrosshair = false }
        )
    }

    // P3E2: Add Waypoint sheet, opened by a long-press on the map above.
    // v7: attachment options from the current context (Home = independent
    // only; the picker row disappears entirely when no link is offered).
    pendingWaypointTap?.let { tap ->
        val ctx = waypointContext
        com.nyasar.app.ui.waypoint.WaypointFormSheet(
            title = stringResource(R.string.new_waypoint),
            initialName = "",
            initialCategory = com.nyasar.app.data.db.WaypointCategory.POI,
            initialNote = "",
            lat = tap.lat,
            lon = tap.lon,
            elevationM = tap.elevationM,
            attachments = com.nyasar.app.ui.waypoint.WaypointAttachments(
                routeId = (ctx as? com.nyasar.app.ui.waypoint.WaypointContext.Route)?.routeId,
                activityId = (ctx as? com.nyasar.app.ui.waypoint.WaypointContext.Recording)?.activityId
            ),
            initialLinkedRouteId = ctx.defaultRouteId,
            initialLinkedActivityId = ctx.defaultActivityId,
            onDismiss = waypointViewModel::dismissPendingTap,
            onSave = { name, category, note, linkedRouteId, linkedActivityId ->
                waypointViewModel.confirmAdd(name, category, note, linkedRouteId, linkedActivityId)
            }
        )
    }

    // P3E2: tapping an existing user waypoint marker opens this detail
    // sheet (name/category/elevation/koordinat/note/jarak dari user).
    selectedWaypoint?.let { wp ->
        val distance = currentLocation?.let {
            com.nyasar.app.navigation.GeoMath.distanceMeters(
                com.nyasar.app.navigation.LatLng(it.lat, it.lon),
                com.nyasar.app.navigation.LatLng(wp.lat, wp.lon)
            )
        }
        com.nyasar.app.ui.waypoint.WaypointDetailSheet(
            waypoint = wp,
            distanceFromUserMeters = distance,
            onDismiss = { waypointViewModel.selectWaypoint(null) },
            onEdit = { waypointViewModel.startEditing(wp) },
            onDelete = { waypointViewModel.deleteWaypoint(wp) }
        )
    }

    // P3E2: Edit sheet for an existing waypoint, reuses the same form as Add.
    editingWaypoint?.let { wp ->
        val category = com.nyasar.app.data.db.WaypointCategory.fromStorageValue(wp.category)
        com.nyasar.app.ui.waypoint.WaypointFormSheet(
            title = stringResource(R.string.edit_waypoint),
            initialName = wp.name,
            initialCategory = category,
            initialNote = wp.note ?: "",
            lat = wp.lat,
            lon = wp.lon,
            elevationM = wp.elevationM,
            // From Home the only re-link option is this waypoint's own route
            // (if it has one); GPX rows keep their intrinsic link locked.
            attachments = com.nyasar.app.ui.waypoint.WaypointAttachments(
                routeId = wp.linkedRouteId
            ),
            initialLinkedRouteId = wp.linkedRouteId,
            initialLinkedActivityId = wp.linkedActivityId,
            lockAttachment = wp.source == com.nyasar.app.data.db.WaypointEntity.SOURCE_GPX,
            onDismiss = waypointViewModel::dismissEditing,
            onSave = { name, cat, note, linkedRouteId, linkedActivityId ->
                waypointViewModel.confirmEditWithLinks(name, cat, note, linkedRouteId, linkedActivityId)
            },
            onDelete = { waypointViewModel.deleteWaypoint(wp) }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutesBottomSheet(
    routes: List<RouteEntity>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onImportClick: () -> Unit,
    onOpenRoute: (String) -> Unit,
    onDeleteRoute: (RouteEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val filtered = remember(routes, searchQuery) {
        if (searchQuery.isBlank()) routes
        else routes.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }
    var pendingDelete by remember { mutableStateOf<RouteEntity?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // Kanvas redup seperti tab Library: kartu rute duduk di atasnya.
        containerColor = LocalFeedCanvas.current
    ) {
        Column(
            Modifier
                .widthIn(max = com.nyasar.app.ui.theme.NyasarContentWidth.sheetMaxWidth)
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Judul sheet: sebelumnya sheet langsung terbuka dengan kotak input
            // lalu deretan baris, tanpa apa pun yang menjawab "ini daftar
            // apa". Memakai string "Library" yang sudah ada — di aplikasi ini
            // arti istilah itu memang pustaka rute.
            Text(
                stringResource(R.string.library),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 16.dp, bottom = 12.dp)
            )
            Row(
                Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Kolom pencarian: isian lembut tanpa outline, sama dengan
                // kolom cari di tab Library.
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.route_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(NyasarRadius.md),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent
                    )
                )
                Spacer(Modifier.width(NyasarSpacing.sm))
                // Import GPX access -- spec Section 14: "Home Map harus tetap
                // menyediakan cara [Import GPX]". Same picker/parser as before.
                Surface(
                    shape = RoundedCornerShape(NyasarRadius.md),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(56.dp)
                ) {
                    IconButton(onClick = onImportClick) {
                        Icon(
                            Icons.Outlined.Add,
                            contentDescription = stringResource(R.string.import_gpx),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Hiking,
                    title = if (routes.isEmpty()) stringResource(R.string.empty_routes_title)
                    else stringResource(R.string.empty_search_title),
                    description = if (routes.isEmpty()) stringResource(R.string.empty_routes_desc)
                    else stringResource(R.string.empty_search_desc),
                    // Pustaka yang benar-benar kosong: beri jalan keluar di
                    // tempat (aksi yang sama dengan tombol import di atas),
                    // bukan sekadar menyuruh "import file GPX" tanpa tombol.
                    ctaText = if (routes.isEmpty()) stringResource(R.string.import_gpx) else null,
                    onCtaClick = if (routes.isEmpty()) onImportClick else null,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(filtered, key = { _, route -> route.id }) { index, route ->
                        // Entrance bertahap yang sama dengan kartu History,
                        // supaya daftar yang dibuka terasa satu keluarga.
                        AnimatedAppear(delayMs = Stagger.forIndex(index)) {
                            RouteRow(
                                route = route,
                                onClick = { onOpenRoute(route.id) },
                                onDeleteClick = { pendingDelete = route }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(NyasarSpacing.lg))
        }
    }

    // Route Library gap: RouteRepository.delete() existed, no UI ever called
    // it -- a route could be imported but never removed (spec section 15:
    // "Delete" is a required Route Library action).
    pendingDelete?.let { route ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.delete_route)) },
            text = { Text(stringResource(R.string.delete_route_message, route.name)) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteRoute(route)
                    pendingDelete = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun RouteRow(
    route: RouteEntity,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val rowInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val shareInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val deleteInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val importedDate = java.text.SimpleDateFormat("d MMM yyyy", locale).format(java.util.Date(route.importedAtEpochMs))

    // Kartu di atas kanvas redup, sama seperti kartu di tab Library: sudut
    // 24dp, byline lingkaran ikon + nama + tanggal impor, tag datar, dan
    // baris metrik jarak/elevasi.
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NyasarRadius.card))
            .background(LocalFeedCard.current)
            .pressScale(rowInteraction)
            .clickable(interactionSource = rowInteraction, indication = null, onClick = onClick)
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Hiking,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(NyasarSpacing.md))
            Column(Modifier.weight(1f)) {
                Text(
                    route.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    importedDate,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .pressScale(shareInteraction)
                    .clickable(
                        interactionSource = shareInteraction,
                        indication = null,
                        onClick = { shareRouteFile(context, route) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Share,
                    contentDescription = stringResource(R.string.share_gpx_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .pressScale(deleteInteraction)
                    .clickable(
                        interactionSource = deleteInteraction,
                        indication = null,
                        onClick = onDeleteClick
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.delete_route_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)) {
            FlatTag(stringResource(R.string.waypoints, route.waypointCount))
            Spacer(Modifier.height(NyasarSpacing.sm))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NyasarSpacing.md)
            ) {
                Text(
                    "%.1f km".format(route.distanceMeters / 1000.0),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                route.elevationGainM?.let {
                    Text(
                        "+${it.roundToInt()} m",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** Chip filter di baris atas peta (bentuk chip Strava): tinggi 36dp, pil,
 *  latar kartu feed tanpa ikon; yang aktif memakai garis tepi + teks oranye. */
@Composable
private fun MapFilterChip(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(
        onClick = onClick,
        modifier = Modifier
            .height(36.dp)
            .pressScale(interaction),
        interactionSource = interaction,
        shape = RoundedCornerShape(NyasarRadius.pill),
        color = LocalFeedCard.current,
        contentColor = if (selected) RecordAccent else MaterialTheme.colorScheme.onSurface,
        shadowElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlShadow,
        border = if (selected) BorderStroke(1.dp, RecordAccent) else null
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/** Chip kesulitan hijau di kartu rute Strava Maps: sudut 6dp, latar primary. */
@Composable
private fun FlatTag(text: String) {
    Box(
        Modifier
            .height(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1
        )
    }
}

private fun formatShortDuration(ms: Long): String {
    val totalMin = ms / 60_000
    val h = totalMin / 60
    val m = totalMin % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}

/** Route Library "Export/Share" action (spec section 15). File already
 *  lives on disk from import -- just hand it to the share sheet. */
private fun shareRouteFile(context: android.content.Context, route: RouteEntity) {
    val file = java.io.File(route.localGpxFilePath)
    if (!file.exists()) return
    val uri = androidx.core.content.FileProvider.getUriForFile(
        context, "${context.packageName}.fileprovider", file
    )
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "application/gpx+xml"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(android.content.Intent.createChooser(intent, context.getString(R.string.share_route_intent, route.name)))
}

@Composable
private fun RoundIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // Shared map-control recipe: theme surface over any basemap, the
    // app-wide CircleShape, one shared elevation pair, the standard press
    // spring (inside pressScale), and the shared fade-and-rise entrance.
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    com.nyasar.app.ui.components.AnimatedAppear(modifier = modifier) {
        Surface(
            shape = CircleShape,
            color = LocalFeedCard.current,
            tonalElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlTonal,
            shadowElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlShadow,
            // Garis rambut: di tema terang tombol dan basemap sama-sama terang,
            // dan shadow saja tidak cukup memisahkannya.
            border = BorderStroke(
                com.nyasar.app.ui.theme.NyasarControl.hairline,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            ),
            modifier = Modifier
                .size(com.nyasar.app.ui.theme.NyasarControl.mapButton)
                .pressScale(interaction)
        ) {
            IconButton(
                onClick = onClick,
                interactionSource = interaction
            ) {
                Icon(icon, contentDescription = contentDescription, tint = tint)
            }
        }
    }
}

/**
 * Live-recording pulse dot — a small colored dot that gently pulses while a
 * recording is active and holds steady when paused. Used by Home's live
 * recording pill; kept here (single call site) until a second consumer
 * appears, then it moves to ui/components.
 */
@Composable
private fun RecordingPulseDot(color: Color, active: Boolean, modifier: Modifier = Modifier) {
    val infinite = androidx.compose.animation.core.rememberInfiniteTransition(label = "pulseDot")
    val alpha by infinite.animateFloat(
        initialValue = if (active) 1f else 0.4f,
        targetValue = if (active) 0.35f else 0.4f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .size(10.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(color, CircleShape)
    )
}

/** Small shim so this file doesn't need a WindowInsets import wired through
 *  every call site -- fixed padding is fine here (spec: "jangan membuat UI
 *  final terlalu kompleks dulu"); true insets handling can follow later. */
@Composable
private fun Modifier.statusBarsPaddingCompat(): Modifier = this.windowInsetsPadding(WindowInsets.statusBars)

/**
 * End inset for the floating banners pinned under the header (import error,
 * "location permission missing", "searching for GPS").
 *
 * The compass control occupies the top-end corner at end = 12.dp with a 48dp
 * footprint, and it is composed AFTER these banners — so a banner padding only
 * 16.dp on the end runs underneath it and the compass glyph eats the last
 * words of the sentence (seen on a device: "...menampilkan po… Anda di
 * peta."). 12 + 48 + 12dp breathing room = 72dp keeps every banner readable
 * without moving the compass out of thumb reach.
 */
private val MapTopBannerEndPadding = 72.dp
