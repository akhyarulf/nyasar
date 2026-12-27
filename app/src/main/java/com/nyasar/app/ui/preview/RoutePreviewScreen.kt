package com.nyasar.app.ui.preview

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyasar.app.R
import com.nyasar.app.data.db.WaypointCategory
import com.nyasar.app.data.db.WaypointEntity
import com.nyasar.app.data.supabase.BrowseRepository
import com.nyasar.app.gpx.model.GpxWaypoint
import com.nyasar.app.map.StyleVariant
import com.nyasar.app.ui.publish.PublishLibraryRouteSheet
import com.nyasar.app.navigation.ElevationStats
import com.nyasar.app.ui.components.AnimatedAppear
import com.nyasar.app.ui.components.BasemapPickerSheet
import com.nyasar.app.ui.components.CompassButton
import com.nyasar.app.ui.components.DifficultyChip
import com.nyasar.app.ui.components.ElevationProfile
import com.nyasar.app.ui.components.InlineStat
import com.nyasar.app.ui.components.InlineStatsGrid
import com.nyasar.app.ui.components.NyasarMapView
import com.nyasar.app.ui.components.SummaryStatTile
import com.nyasar.app.ui.components.TrailTypeChip
import com.nyasar.app.ui.components.pressScale
import com.nyasar.app.ui.theme.NyasarElevation
import com.nyasar.app.ui.theme.NyasarRadius
import com.nyasar.app.ui.waypoint.WaypointCrosshairScreen
import com.nyasar.app.ui.waypoint.WaypointFormSheet
import com.nyasar.app.ui.waypoint.rememberCrosshairCameraState
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import kotlin.math.roundToInt

/**
 * Route Viewer — Komoot/ActivityDetail-style layout with a Wikiloc-style
 * full-screen map mode:
 *
 * - MAP ON TOP (collapsed): a fixed-height map block (~38% of the screen,
 *   matching the reference screenshot's balance). TWO entry points, ONE
 *   destination: the expand button (bottom-right control stack, launcher
 *   icon per the project's own Recording-stats convention) OR tapping
 *   anywhere on the collapsed map opens FULL-SCREEN MAP MODE. Full-screen
 *   is a separate full-size overlay Box (the established project pattern
 *   for over-the-page viewers: WaypointCrosshairScreen) that
 *   re-hosts the same map state with the SAME control set, plus the
 *   floating elevation card ("ketika map penuh baru terlihat elevasinya").
 *   It closes via its own back arrow or the system back gesture
 *   (BackHandler) — returning to Route Detail with all state intact.
 * - DATA BELOW: a scrollable section styled like ActivityDetailScreen —
 *   title, stat tiles (same soft-tile visual), waypoint list with category
 *   icons, offline-map entry — so both detail screens read as siblings.
 * - PINNED CTA: Start Navigation lives in a bottom bar (never scrolls away),
 *   padded for the navigation bar like Recording's controls. Stats tiles,
 *   waypoint list and Start Navigation belong ONLY to the collapsed Route
 *   Detail — full-screen mode deliberately omits them.
 * - Fully localized (strings.xml only) and theme-tokenized
 *   (NyasarRadius/NyasarElevation/NyasarMotion + shared RoundIconButton
 *   recipe with AnimatedAppear + pressScale), responsive on small and large
 *   phones.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutePreviewScreen(
    routeId: String,
    viewModel: RoutePreviewViewModel = viewModel(),
    onStartNavigation: (String) -> Unit,
    onDownloadOfflineMap: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    LaunchedEffect(routeId) { viewModel.load(routeId) }
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val editScope = androidx.compose.runtime.rememberCoroutineScope()
    val publishEditViewModel: com.nyasar.app.ui.publish.PublishViewModel = viewModel()
    val waypointViewModel: com.nyasar.app.ui.waypoint.WaypointViewModel = viewModel()
    // v7: DB rows for this route (GPX-imported + user pins linked here) and
    // independent pins — the two extra marker sources this screen feeds the
    // map alongside the parsed-GPX layer.
    val dbWaypoints by viewModel.dbWaypoints.collectAsState()
    val userWaypoints by waypointViewModel.independentWaypoints.collectAsState()
    val editingWaypointState by waypointViewModel.editingWaypoint.collectAsState()
    LaunchedEffect(routeId) {
        waypointViewModel.setContext(com.nyasar.app.ui.waypoint.WaypointContext.Route(routeId))
    }

    // GPS state collection (mirrors HomeScreen pattern)
    val currentLocation by viewModel.currentLocation.collectAsState()
    val followMode by viewModel.followMode.collectAsState()
    val rotateWithHeading by viewModel.rotateWithHeading.collectAsState()
    // Basemap: shared persisted selection (same DataStore row Home and
    // Recording read/write).
    val currentBasemap by viewModel.selectedBasemap.collectAsState()
    val currentProvider by viewModel.provider.collectAsState()
    val activeOverlays by viewModel.activeOverlays.collectAsState()
    val myRoutesEnabled by viewModel.myRoutesOverlayEnabled.collectAsState()
    // Data-section toggles (picker sheet) — waypoint pins gate, app-wide.
    val waypointsVisible by viewModel.waypointsVisible.collectAsState()
    val myRouteLines by viewModel.myRouteLines.collectAsState()
    val offlineOverlayEnabled by viewModel.offlineOverlayEnabled.collectAsState()
    val offlineAreas by viewModel.offlineAreas.collectAsState()

    // Start location updates once permission is granted
    LaunchedEffect(Unit) { viewModel.startLocationUpdatesIfPermitted() }

    // Izin lokasi diminta just-in-time saat tombol lokasi ditekan (pola
    // Strava) — tidak ada dialog izin saat app pertama dibuka.
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startLocationUpdatesIfPermitted()
            viewModel.centerOnLocation()
        }
    }

    var selectedWaypoint by remember { mutableStateOf<GpxWaypoint?>(null) }
    var selectedDbWaypoint by remember { mutableStateOf<WaypointEntity?>(null) }
    var showCrosshair by remember { mutableStateOf(false) }
    // Publish this imported route to Browse (sisa Slice 1) — same sheet form
    // as activity publish; the ViewModel picks the library-route pipeline.
    var showPublishSheet by remember { mutableStateOf(false) }
    // ONE edit form for this route (2026-11 de-dup): the screen used to
    // carry TWO identical EditPublicationPage blocks — one behind the
    // title's "Edit route" button, one behind the map's CloudUpload/Edit
    // pill — both calling editPublished(...) with the same payload. There is
    // now a single entry point (the overflow menu) and a single flag.
    var showEditForm by remember { mutableStateOf(false) }
    // Overflow menu + delete confirmation. These routes are the user's OWN
    // library data: delete belongs on the detail too, not only in the
    // Library list.
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    // Highlight marker position when user scrubs the elevation chart
    var highlightLatLng by remember { mutableStateOf<LatLng?>(null) }

    // ---------------------------------------------------------------------------
    // Full-screen map mode (Wikiloc pattern). mapExpanded is the single source
    // of truth for BOTH entry points — the expand control button and a tap
    // anywhere on the collapsed map. While it's true, the screen draws a
    // full-size overlay Box AFTER (on top of) the collapsed layout; the
    // collapsed layout keeps composing underneath unchanged, so closing
    // restores Route Detail exactly as the user left it. The system back
    // gesture and the overlay's own back arrow both just clear the flag.
    // ---------------------------------------------------------------------------
    var mapExpanded by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = mapExpanded) { mapExpanded = false }
    // Flyover ala Strava (peta penuh 3D): kontrol putar/jeda, kecepatan,
    // geser progres, Re-Center, dan overlay statistik.
    val flyover = remember { com.nyasar.app.ui.components.FlyoverController() }
    // Tombol putar di peta ringkas membuka peta penuh lalu memulai Flyover.
    var pendingPlay by remember { mutableStateOf(false) }
    // Peta penuh ditutup -> Flyover berhenti.
    LaunchedEffect(mapExpanded) {
        if (!mapExpanded) flyover.stop()
    }
    // Mode 3D: kamera miring + bangunan 3D.
    var is3D by remember { mutableStateOf(false) }
    // Two live MapView instances (collapsed + full-screen overlay): each
    // NyasarMapView(shared = false) owns a real GL surface, so when the
    // overlay mounts it must NOT steal the shared `activeMap` routing —
    // after close, the collapsed map is the one still alive.
    var collapsedMapInstance by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    var fullscreenMapInstance by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    val activeMap = if (mapExpanded) fullscreenMapInstance else collapsedMapInstance
    // Camera handoff: snapshotted from the collapsed map the moment
    // full-screen opens, applied to the overlay map on its onMapReady (which
    // fires after the pipeline's own track-bounds fit, so this wins).
    var fullscreenStartCamera by remember { mutableStateOf<org.maplibre.android.camera.CameraPosition?>(null) }
    var mapBearing by remember { mutableStateOf(0f) }
    var showBasemapSheet by remember { mutableStateOf(false) }
    var currentStyleVariant by remember { mutableStateOf(StyleVariant.OUTDOOR) }
    // Elevation card height (full-screen mode) — right-side controls lift
    // above it.
    var elevationCardHeightDp by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    // Full-screen default fit: same margin as the collapsed map PLUS fixed
    // clearance under the floating elevation card. The card measures
    // ≈152dp (120dp chart + 4×8dp paddings — keep in sync with
    // ElevationSection below) + 16dp breathing room. Deliberately a
    // CONSTANT, not the measured card height: the map pipeline captures
    // its fit padding when the style effect launches, which happens before
    // the card's size callback ever fires — a measured value would still
    // be 0dp at capture time and the fix would silently no-op.
    val fullscreenFitExtraBottomPx = with(density) { 168.dp.toPx() }.toInt()

    // v7 "layar terakhir": the crosshair overlay reads the ACTIVE map's live
    // camera, so it opens at exactly the last position+zoom the user was
    // viewing — no teleport, no re-zoom.
    val crosshairTarget by rememberCrosshairCameraState(activeMap, showCrosshair)

    val configuration = LocalConfiguration.current
    val screenHeightDp = configuration.screenHeightDp.dp
    // Unified hero map (browse-referensi): FIXED 240dp full-bleed at the top
    // — the same block height and position as browse Route Detail and
    // ActivityDetail, instead of the old 38%-of-screen split.
    val collapsedMapHeight = 240.dp
    // Default fit zooms out a bit more than the app-wide 80px so the track
    // doesn't run under the floating controls (expand button, elevation
    // card edge) — same margin applies to the full-screen map's larger
    // right-side control stack. Both this screen's instances share it.
    val fitBoundsPaddingPx = with(density) { 72.dp.toPx() }.toInt()

    // Waypoint tap plumbing shared by both map hosts (values captured once).
    val gpxWaypointsForMap = state.waypoints.filter { gpxWp ->
        dbWaypoints.none { db ->
            db.source == WaypointEntity.SOURCE_GPX &&
                db.name == gpxWp.name &&
                kotlin.math.abs(db.lat - gpxWp.lat) <= WaypointEntity.GPX_COORD_MATCH_DEGREES &&
                kotlin.math.abs(db.lon - gpxWp.lon) <= WaypointEntity.GPX_COORD_MATCH_DEGREES
        }
    }
    val allDbWaypoints = dbWaypoints + userWaypoints

    // Is this route's bounding box already inside a COMPLETE offline download?
    // Offline regions are rectangles, so rectangle-contains-rectangle is exact
    // (same rule as OfflineRegion.covers). Basemap-agnostic on purpose — the
    // coverage overlay on the map doesn't filter by style either.
    val offlineCoverageReady = remember(state.track, offlineAreas) {
        if (state.track.isEmpty()) return@remember false
        val builder = org.maplibre.android.geometry.LatLngBounds.Builder()
        state.track.forEach { builder.include(LatLng(it.lat, it.lon)) }
        val routeBounds = builder.build()
        offlineAreas.any { area ->
            area.complete &&
                area.bounds.latitudeSouth <= routeBounds.latitudeSouth &&
                area.bounds.latitudeNorth >= routeBounds.latitudeNorth &&
                area.bounds.longitudeWest <= routeBounds.longitudeWest &&
                area.bounds.longitudeEast >= routeBounds.longitudeEast
        }
    }

    // Unified top bar (browse-referensi): "Route Detail" title + back on a
    // Surface over the map block — replaces the old floating round pill, and
    // the map hero now sits DIRECTLY under it like every other detail screen.
    Column(Modifier.fillMaxSize()) {
        Surface(color = com.nyasar.app.ui.theme.LocalFeedCanvas.current) {
            Box {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.route_detail_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    // Owner actions live HERE instead of floating over the map:
                    // edit / publish / share / delete are occasional, while the
                    // three always-visible pills used to cover a big slice of
                    // the 240dp map hero (and push the route title into a
                    // two-line wrap). One overflow keeps the map clean and
                    // gives every action a label instead of a bare icon.
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.route_detail_more),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                DropdownMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { showMoreMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.edit_route)) },
                        leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                        onClick = {
                            showMoreMenu = false
                            showEditForm = true
                        }
                    )
                    if (state.publishStatus == PublishStatus.NOT_PUBLISHED) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.publish_title)) },
                            leadingIcon = { Icon(Icons.Outlined.CloudUpload, contentDescription = null) },
                            onClick = {
                                showMoreMenu = false
                                showPublishSheet = true
                            }
                        )
                    }
                    state.gpxFilePath?.let { path ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share_gpx)) },
                            leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                            onClick = {
                                showMoreMenu = false
                                shareRouteGpx(context, path, displayRouteName(state.name))
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.delete_route),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showMoreMenu = false
                            showDeleteConfirm = true
                        }
                    )
                }
            }
        }

        // =========================== SCROLLING CONTENT ===========================
        // MAP + data section scroll TOGETHER as one column (browse-referensi):
        // map scrolls away with the rest, giving the data full screen when
        // reading. The Pinned CTA bar below stays fixed.
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
        // =============================== MAP BLOCK ===============================
        Box(
            Modifier
                .fillMaxWidth()
                .height(collapsedMapHeight)
        ) {
            val userLatLng = currentLocation?.let { LatLng(it.lat, it.lon) }

            // Tap-anywhere-on-map opens full-screen (Wikiloc pattern), via
            // NyasarMapView's own onMapClick hook: its listeners fire for
            // taps the map itself didn't treat as a marker click (marker
            // taps route to the waypoint handlers instead), and pans/zooms
            // never count as clicks. Using the map-level hook avoids relying
            // on Compose clickable above an AndroidView touch surface.
            NyasarMapView(
                modifier = Modifier.fillMaxSize(),
                fitBoundsPaddingPx = fitBoundsPaddingPx,
                onMapClick = { _, _ ->
                    // Entry point (b): tap anywhere on the collapsed map.
                    fullscreenStartCamera = collapsedMapInstance?.cameraPosition
                    mapExpanded = true
                },
                provider = currentProvider,
                styleVariant = currentStyleVariant,
                basemapEntry = currentBasemap,
                // BUG FIX ("pin gak muncul di Route Viewer padahal di Activity
                // Detail muncul"): this screen uses a PRIVATE instance via the
                // full setStyle pipeline — the exact pipeline proven to render
                // pins on-device (see the longer historical note in git).
                shared = false,
                activeOverlays = activeOverlays,
                // "Jalur Saya" overlay — this screen's route renders solid
                // accent; other saved routes render gray/dashed when on.
                myRoutes = myRouteLines,
                // Downloaded-areas overlay (Settings → Offline): green =
                // complete for the active basemap's style, gray = downloading.
                offlineAreas = if (offlineOverlayEnabled) offlineAreas else emptyList(),
                activeRouteId = routeId,
                track = state.track,
                // This screen always shows the PLANNED route — keep the app
                // blue. The full-load heuristic without an actualTrack reads
                // the list as a walked path (green, ActivityDetail semantics)
                // which was never this screen's look.
                // Start/finish dots (the static browse preview has them, this
                // live map didn't — so the blue line had no direction).
                showTrackEndpoints = true,
                // v7 merge filter: the GPX layer keeps only waypoints WITHOUT
                // a DB counterpart for this route — every merged one is
                // already in dbWaypoints, without this each imported waypoint
                // would render twice after the merge feature.
                waypoints = gpxWaypointsForMap,
                userWaypoints = allDbWaypoints,
                waypointsVisible = waypointsVisible,
                highlightPoint = highlightLatLng,
                onWaypointClick = { selectedWaypoint = it },
                onUserWaypointClick = { id ->
                    allDbWaypoints.firstOrNull { it.id == id }?.let { selectedDbWaypoint = it }
                },
                onMapReady = {
                    collapsedMapInstance = it
                    mapBearing = it.cameraPosition.bearing.toFloat()
                },
                onBearingChanged = { mapBearing = it },
                userLocation = userLatLng,
                userHeadingDeg = currentLocation?.bearingDeg,
                accuracyMeters = currentLocation?.accuracyMeters,
                followUser = followMode,
                rotateWithHeading = rotateWithHeading,
                onUserGesture = viewModel::onUserPanned
            )

            // Follow the elevation-chart scrub with a short camera nudge
            LaunchedEffect(highlightLatLng) {
                val map = activeMap ?: return@LaunchedEffect
                val point = highlightLatLng ?: return@LaunchedEffect
                map.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(point, map.cameraPosition.zoom),
                    200
                )
            }

            // No floating action pills here any more (2026-11): share /
            // publish-edit / offline-download moved into the top bar's
            // overflow menu. The hero map keeps ONLY the compass and the
            // full-screen launcher, so the track is never covered by chrome.
            // --- Right-side controls. Route Detail's collapsed map is kept
            // --- MINIMAL by design: ONLY the full-screen launcher. The
            // --- layers / add-waypoint / location trio lives in full-screen
            // --- mode alone — on the small preview map it crowded the
            // --- track and duplicated controls users reach again in one
            // --- tap anyway. The expand button is one of TWO ways into
            // --- full-screen mode (the other: tapping the map itself).
            // Lifted off the map's bottom edge (match the top-row's 8dp
            // status-bar rhythm) so the launcher floats free instead of
            // hugging the map/data boundary.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                com.nyasar.app.ui.components.Map3DButton(
                    active = is3D,
                    onClick = { is3D = com.nyasar.app.ui.components.toggleMap3D(collapsedMapInstance) }
                )
                // Launch full-screen map mode (same state the map-tap sets).
                // Icon follows the project's own expand convention (Recording
                // stats use OpenInFull for the same "grow this view" action);
                // UnfoldMore/UnfoldLess described an in-place resizer this
                // button no longer is.
                RoundIconButton(
                    icon = Icons.Outlined.OpenInFull,
                    contentDescription = stringResource(R.string.map_expand_cd),
                    onClick = {
                        // Entry point (a): the launcher button. Same snapshot
                        // + same state as the map-tap entry — one destination.
                        fullscreenStartCamera = collapsedMapInstance?.cameraPosition
                        mapExpanded = true
                    }
                )
            }

            // Tombol putar — buka Flyover layar penuh ala Strava.
            com.nyasar.app.ui.components.RouteMapReplayButton(
                onClick = {
                    pendingPlay = true
                    mapExpanded = true
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
            )
        }

        // ============================= DATA SECTION ==============================
        // Same scroll container as the map above: title → stats → elevation →
        // waypoint list → offline entry.
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(16.dp))
            // Title: the stored name is a FILE NAME ("PUNCAK ARGOKLONO.gpx"),
            // so the extension is dropped for display only — share/export still
            // hand over the real file. The old inline "Edit route" button is
            // gone (it duplicated the map pill behind the same form) which also
            // gives the title the full row width instead of a two-line wrap.
            Text(
                displayRouteName(state.name).ifBlank { stringResource(R.string.default_route_name) },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            // Corrupt/unreadable GPX: the screen used to render "0.0 km" with
            // no explanation and no way out.
            if (state.track.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(NyasarRadius.md),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            stringResource(R.string.route_detail_broken_file),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = { showDeleteConfirm = true }) {
                            Text(stringResource(R.string.delete_route))
                        }
                    }
                }
            }
            // Publish status badge (Library "mana yang sudah dipublish"):
            // PUBLIC / PRIVATE / QUEUED / NOT PUBLISHED. The last one used to
            // render NOTHING at all, so an unpublished route looked identical
            // to a published one apart from a cryptic cloud icon.
            when (state.publishStatus) {
                PublishStatus.PUBLIC -> StatusBadge(
                    text = stringResource(R.string.status_published_public),
                    container = MaterialTheme.colorScheme.primaryContainer,
                    content = MaterialTheme.colorScheme.onPrimaryContainer
                )
                PublishStatus.PRIVATE -> StatusBadge(
                    text = stringResource(R.string.status_published_private),
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer
                )
                PublishStatus.QUEUED -> StatusBadge(
                    text = stringResource(R.string.status_publish_queued),
                    container = MaterialTheme.colorScheme.surfaceVariant,
                    content = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PublishStatus.NOT_PUBLISHED -> StatusBadge(
                    text = stringResource(R.string.route_detail_unpublished),
                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                    content = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // Trail metadata from the published row — the SAME chips Browse and
            // the publish form use. publishedMeta already carried difficulty +
            // trail type, but the screen only ever used them to prefill the
            // edit sheet.
            val publishedMeta = state.publishedMeta
            val difficultyFilter = publishedMeta?.difficulty
                ?.let { BrowseRepository.DifficultyFilter.fromWire(it) }
            val trailTypeFilter = publishedMeta?.trailType
                ?.let { BrowseRepository.TrailTypeFilter.fromWire(it) }
            if (difficultyFilter != null || trailTypeFilter != null) {
                // Baris chip yang sama dengan Detail aktivitas dan Detail rute
                // publik.
                com.nyasar.app.ui.components.RouteChipsRow(
                    difficultyLabel = difficultyFilter?.let { stringResource(it.labelRes) },
                    difficultyWire = difficultyFilter?.wire,
                    trailLabel = trailTypeFilter?.let { stringResource(it.labelRes) },
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            Spacer(Modifier.height(12.dp))

            // Stats — Strava-style INLINE grid (muted label over bold value,
            // 3 per row, no tiles): the shared shape with browse Route Detail
            // and ActivityDetail. This screen's own data: distance, gain, loss
            // — plus the average gradient, derived from the two numbers already
            // on screen (gain ÷ distance), exactly like Browse.
            val tiles = buildList {
                add(InlineStat(stringResource(R.string.stat_distance), "%.1f km".format(state.distanceKm)))
                state.elevationGainM?.let { gainM ->
                    add(
                        InlineStat(
                            label = stringResource(R.string.elevation_gain),
                            value = "+${gainM.roundToInt()} m",
                            hint = state.distanceKm.takeIf { km -> km > 0.0 && gainM > 0.0 }?.let { km ->
                                stringResource(
                                    R.string.route_detail_avg_grade,
                                    "%.0f%%".format(gainM / (km * 1000.0) * 100.0)
                                )
                            }
                        )
                    )
                }
                state.elevationLossM?.let { add(InlineStat(stringResource(R.string.stat_elev_loss), "−${it.roundToInt()} m")) }
            }
            InlineStatsGrid(tiles)

            // ── Elevation Profile section (shared visual with browse Route
            // Detail): interactive chart + summary cells. Scrubbing nudges
            // the collapsed map's camera via highlightLatLng. Hidden when
            // the track has no elevation data.
            val elevationProfile = remember(state.track) {
                ElevationStats.toElevationProfile(state.track)
            }
            if (elevationProfile.size >= 2) {
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.route_detail_elevation_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                ElevationProfile(
                    points = elevationProfile,
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    onPointSelected = { _, point ->
                        highlightLatLng = LatLng(point.lat, point.lon)
                    }
                )
                Spacer(Modifier.height(12.dp))
                // Summary cells — ONLY highest/lowest here: gain & loss are
                // already in the header stats above (de-dup fix), repeating
                // them read as double data. Read from the PROFILE that is
                // actually plotted: RouteEntity's cached values can be null
                // on an older import, and "0 m" next to a 1700 m chart is
                // worse than no tile at all.
                Row(Modifier.fillMaxWidth()) {
                    SummaryStatTile(
                        "${elevationProfile.maxOf { it.elevationM }.roundToInt()} m",
                        stringResource(R.string.stat_highest_point),
                        Modifier.weight(1f)
                    )
                    SummaryStatTile(
                        "${elevationProfile.minOf { it.elevationM }.roundToInt()} m",
                        stringResource(R.string.stat_lowest_point),
                        Modifier.weight(1f)
                    )
                }
            } else if (state.track.isNotEmpty()) {
                // Track exists but carries no <ele> samples: say it instead of
                // silently omitting the whole section.
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.route_detail_no_elevation_data),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Waypoint list (DB rows: GPX-imported + user pins linked here).
            // Tapping opens the same detail sheet as tapping the map marker.
            if (dbWaypoints.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    stringResource(R.string.waypoints, dbWaypoints.size),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(8.dp))
                dbWaypoints.forEach { wp ->
                    WaypointListRow(
                        waypoint = wp,
                        onClick = { selectedDbWaypoint = wp }
                    )
                }
            }

            // ── Route file (provenance). All of this was already in
            // RouteEntity but never shown, which left a large dead gap under
            // the stats on routes without waypoints — and gave the user no
            // idea WHERE this route came from or how complete it is.
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.route_detail_file_section),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            DetailRow(
                stringResource(R.string.route_detail_imported),
                formatImportedAt(state.importedAtEpochMs)
            )
            DetailRow(
                stringResource(R.string.route_detail_point_count),
                "${state.track.size}"
            )
            DetailRow(stringResource(R.string.route_detail_format), "GPX")

            Spacer(Modifier.height(12.dp))
            // Offline: ONE state-aware entry. The map pill and this text
            // button used to do the exact same thing; now the row tells the
            // truth — when the route's bounding box is already inside a
            // completed download, there is nothing left to prepare.
            if (offlineCoverageReady) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.route_detail_offline_ready),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                TextButton(onClick = { onDownloadOfflineMap(routeId) }) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.prepare_offline))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        }

        // ============================ PINNED CTA BAR =============================
        // Never scrolls away (Komoot-style), padded above the gesture nav bar.
        Surface(tonalElevation = NyasarElevation.cardTonal) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Button(
                    onClick = { onStartNavigation(routeId) },
                    shape = RoundedCornerShape(NyasarRadius.pill),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(Icons.Outlined.Navigation, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.start_nav), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }

    // ===================== FULL-SCREEN MAP MODE OVERLAY =====================
    // Drawn AFTER (so ON TOP of) the whole collapsed layout when active —
    // the same in-place overlay pattern as WaypointCrosshairScreen. Reuses the identical map state (same ViewModel flows,
    // same basemap/overlays/track) and the same control set; adds the
    // floating elevation card. Deliberately omits stat tiles, the waypoint
    // LIST, and Start Navigation — those stay Route-Detail-only (spec).
    if (mapExpanded) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            val userLatLng = currentLocation?.let { LatLng(it.lat, it.lon) }

            NyasarMapView(
                modifier = Modifier.fillMaxSize(),
                fitBoundsPaddingPx = fitBoundsPaddingPx,
                fitBoundsExtraBottomPx = fullscreenFitExtraBottomPx,
                provider = currentProvider,
                styleVariant = currentStyleVariant,
                basemapEntry = currentBasemap,
                shared = false,
                activeOverlays = activeOverlays,
                myRoutes = myRouteLines,
                offlineAreas = if (offlineOverlayEnabled) offlineAreas else emptyList(),
                activeRouteId = routeId,
                replayKey = flyover.replayKey,
                flyover = flyover,
                track = state.track,
                // Start/finish dots (the static browse preview has them, this
                // live map didn't — so the blue line had no direction).
                showTrackEndpoints = true,
                waypoints = gpxWaypointsForMap,
                userWaypoints = allDbWaypoints,
                waypointsVisible = waypointsVisible,
                highlightPoint = highlightLatLng,
                onWaypointClick = { selectedWaypoint = it },
                onUserWaypointClick = { id ->
                    allDbWaypoints.firstOrNull { it.id == id }?.let { selectedDbWaypoint = it }
                },
                onMapReady = { map ->
                    fullscreenMapInstance = map
                    // Camera handoff: the map pipeline just fit the track's
                    // bounds; re-apply the collapsed map's exact camera so
                    // full-screen opens where the user was looking.
                    fullscreenStartCamera?.let { keep ->
                        map.moveCamera(CameraUpdateFactory.newCameraPosition(keep))
                    }
                    if (pendingPlay) {
                        pendingPlay = false
                        is3D = true
                        flyover.start()
                    }
                },
                onBearingChanged = { mapBearing = it },
                userLocation = userLatLng,
                userHeadingDeg = currentLocation?.bearingDeg,
                accuracyMeters = currentLocation?.accuracyMeters,
                followUser = followMode,
                rotateWithHeading = rotateWithHeading,
                onUserGesture = viewModel::onUserPanned
            )

            // Elevation-chart scrub keeps nudging the camera in full-screen.
            LaunchedEffect(highlightLatLng) {
                val map = activeMap ?: return@LaunchedEffect
                val point = highlightLatLng ?: return@LaunchedEffect
                map.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(point, map.cameraPosition.zoom),
                    200
                )
            }

            // --- Floating top pills (status-bar aware). Back HERE means
            // --- "leave full-screen", not "leave Route Detail".
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 8.dp)
            ) {
                RoundIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    onClick = { mapExpanded = false }
                )
            }

            CompassButton(
                bearingDeg = mapBearing,
                onClick = { activeMap?.let { it.animateCamera(CameraUpdateFactory.bearingTo(0.0)) } },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(end = 16.dp, top = 76.dp)
                    .size(44.dp)
            )

            // --- Same right-side control set as the collapsed map, minus the
            // --- expand launcher (already full-screen). Controls lift above
            // --- the floating elevation card so nothing hides behind it.
            if (!flyover.active) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp)
                        .offset(y = -(elevationCardHeightDp + 12.dp)),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    com.nyasar.app.ui.components.Map3DButton(
                        active = is3D,
                        onClick = { is3D = com.nyasar.app.ui.components.toggleMap3D(fullscreenMapInstance) }
                    )
                    RoundIconButton(icon = Icons.Outlined.Layers, contentDescription = stringResource(R.string.map_layer_cd)) {
                        showBasemapSheet = true
                    }
                    RoundIconButton(icon = Icons.Outlined.Place, contentDescription = stringResource(R.string.add_waypoint_cd)) {
                        showCrosshair = true
                    }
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
                }

                // Tombol putar di peta penuh — memulai Flyover ala Strava.
                com.nyasar.app.ui.components.RouteMapReplayButton(
                    onClick = {
                        is3D = true
                        flyover.start()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .offset(y = -(elevationCardHeightDp + 12.dp))
                        .padding(start = 16.dp)
                )

                // --- Elevation card: floating at the bottom of the full map —
                // --- same ElevationSection chart as before (identical component,
                // --- same scrub→highlight camera link), just re-hosted here.
                AnimatedAppear(modifier = Modifier.align(Alignment.BottomCenter)) {
                    Surface(
                        shape = RoundedCornerShape(NyasarRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = NyasarElevation.cardTonal,
                        shadowElevation = NyasarElevation.floatingShadow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .onSizeChanged { with(density) { elevationCardHeightDp = it.height.toDp() } }
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            ElevationSection(state) { highlightLatLng = it }
                        }
                    }
                }
            }

            // Overlay Flyover ala Strava: judul, jarak, elevasi + kontrol.
            com.nyasar.app.ui.components.FlyoverOverlay(
                controller = flyover,
                track = state.track,
                title = displayRouteName(state.name).ifBlank {
                    stringResource(R.string.default_route_name)
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    // ============================ OVERLAYS / SHEETS ============================
    selectedWaypoint?.let { wp ->
        WaypointDetailSheet(waypoint = wp, onDismiss = { selectedWaypoint = null })
    }

    if (showBasemapSheet) {
        BasemapPickerSheet(
            selected = currentBasemap,
            onSelect = { entry ->
                viewModel.setBasemap(entry)
                showBasemapSheet = false
            },
            activeOverlays = activeOverlays,
            onToggleOverlay = { overlay -> viewModel.toggleOverlay(overlay) },
            myRoutesEnabled = myRoutesEnabled,
            onToggleMyRoutes = { viewModel.setMyRoutesOverlayEnabled(!myRoutesEnabled) },
            waypointsVisible = waypointsVisible,
            onToggleWaypoints = { viewModel.setWaypointsVisible(!waypointsVisible) },
            offlineAreasEnabled = offlineOverlayEnabled,
            onToggleOfflineAreas = { viewModel.setOfflineOverlayEnabled(!offlineOverlayEnabled) },
            onDismiss = { showBasemapSheet = false }
        )
    }

    // Publish sheet (Fase 2 sisa Slice 1) — same form as activity publish;
    // counts feed the transparency line inside the sheet.
    if (showPublishSheet) {
        PublishLibraryRouteSheet(
            routeId = routeId,
            pointCount = state.track.size,
            waypointCount = state.waypoints.size,
            onDismiss = {
                showPublishSheet = false
                viewModel.refreshPublishStatus(routeId)
            }
        )
    }

    // THE edit form (single copy — see showEditForm's declaration). Name +
    // difficulty + trail type + description + visibility, prefilled from the
    // published row when there is one; saving patches that row (never a second
    // publish) and renames the local route, so the title/chips/badge update in
    // place without re-entering the screen.
    if (showEditForm) {
        val meta = state.publishedMeta
        com.nyasar.app.ui.publish.EditPublicationPage(
            title = stringResource(R.string.edit_route_page_title),
            initialName = state.name.orEmpty(),
            meta = com.nyasar.app.ui.publish.PublishRepositoryMeta(
                isPublic = meta?.isPublic
                    ?: (state.publishStatus == PublishStatus.PUBLIC),
                difficulty = meta?.difficulty,
                difficultyDescription = meta?.difficultyDescription,
                trailType = meta?.trailType,
                description = meta?.description
            ),
            onDismiss = { showEditForm = false },
            onSave = { title, _, difficulty, diffDesc, trailType, desc, isPublic ->
                showEditForm = false
                editScope.launch {
                    publishEditViewModel.editPublished(
                        sourceId = routeId,
                        isActivity = false,
                        title = title,
                        difficulty = difficulty,
                        difficultyDescription = diffDesc,
                        trailType = trailType,
                        description = desc,
                        isPublic = isPublic
                    )
                    // load() = full live refresh: Room name + publish badge +
                    // latest metadata (dequeue-on-success already cleared the
                    // queue, so QUEUED disappears immediately).
                    viewModel.load(routeId)
                }
            }
        )
    }

    // Delete (library routes are the user's own data — mirrors the Library
    // list's confirmation dialog, same strings).
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.delete_route)) },
            text = {
                Text(
                    stringResource(
                        R.string.delete_route_message,
                        displayRouteName(state.name).ifBlank {
                            stringResource(R.string.default_route_name)
                        }
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteRoute(routeId) { onBack() }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // v7 waypoint overlays (detail/crosshair/edit) — emitted after everything
    // so they draw on top of collapsed layout AND full-screen map alike.
    selectedDbWaypoint?.let { wp ->
        com.nyasar.app.ui.waypoint.WaypointDetailSheet(
            waypoint = wp,
            distanceFromUserMeters = currentLocation?.let {
                com.nyasar.app.navigation.GeoMath.distanceMeters(
                    com.nyasar.app.navigation.LatLng(it.lat, it.lon),
                    com.nyasar.app.navigation.LatLng(wp.lat, wp.lon)
                )
            },
            onDismiss = { selectedDbWaypoint = null },
            onEdit = {
                waypointViewModel.startEditing(wp)
                selectedDbWaypoint = null
            },
            onDelete = {
                waypointViewModel.deleteWaypoint(wp)
                selectedDbWaypoint = null
            }
        )
    }

    if (showCrosshair) {
        WaypointCrosshairScreen(
            cameraTarget = crosshairTarget,
            attachments = com.nyasar.app.ui.waypoint.WaypointAttachments(
                routeId = routeId,
                routeName = state.name
            ),
            initialLinkedRouteId = routeId,
            onSave = { lat, lon, name, category, linkedRouteId, linkedActivityId ->
                waypointViewModel.confirmCrosshairWaypointFrom(
                    lat = lat, lon = lon, name = name, category = category,
                    note = null, linkedRouteId = linkedRouteId, linkedActivityId = linkedActivityId
                )
                showCrosshair = false
            },
            onDismiss = { showCrosshair = false }
        )
    }

    editingWaypointState?.let { wp ->
        val category = WaypointCategory.fromStorageValue(wp.category)
        WaypointFormSheet(
            title = stringResource(R.string.edit_waypoint),
            initialName = wp.name,
            initialCategory = category,
            initialNote = wp.note ?: "",
            lat = wp.lat,
            lon = wp.lon,
            elevationM = wp.elevationM,
            attachments = com.nyasar.app.ui.waypoint.WaypointAttachments(
                routeId = routeId,
                routeName = state.name
            ),
            initialLinkedRouteId = wp.linkedRouteId,
            initialLinkedActivityId = wp.linkedActivityId,
            lockAttachment = wp.source == WaypointEntity.SOURCE_GPX,
            onDismiss = { waypointViewModel.dismissEditing() },
            onSave = { name, cat, note, linkedRouteId, linkedActivityId ->
                waypointViewModel.confirmEditWithLinks(name, cat, note, linkedRouteId, linkedActivityId)
            },
            onDelete = { waypointViewModel.deleteWaypoint(wp) }
        )
    }
}

// ---------------------------------------------------------------------------
// Data-section pieces
// ---------------------------------------------------------------------------

/** One waypoint row in the scrollable list: colored category disc + name +
 *  coordinates — mirrors the map marker's icon/color coding so list and map
 *  read as one dataset. */
@Composable
private fun WaypointListRow(waypoint: WaypointEntity, onClick: () -> Unit) {
    val category = WaypointCategory.fromStorageValue(waypoint.category)
    val rowInteraction = remember { MutableInteractionSource() }
    Surface(
        shape = RoundedCornerShape(NyasarRadius.md),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .pressScale(rowInteraction)
            .clickable(interactionSource = rowInteraction, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .background(category.color.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    category.icon,
                    contentDescription = stringResource(category.labelRes),
                    tint = category.color,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    waypoint.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "%.5f, %.5f".format(waypoint.lat, waypoint.lon),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (waypoint.source == WaypointEntity.SOURCE_GPX) {
                Icon(
                    Icons.Outlined.Landscape,
                    contentDescription = stringResource(R.string.gpx_badge),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** Elevation profile (full-screen floating card content). Same chart
 *  component and data path as before; scrubbing reports the highlighted
 *  track point back to the map via [onHighlight]. */
@Composable
private fun ElevationSection(state: RoutePreviewUiState, onHighlight: (LatLng) -> Unit) {
    val elevationResult = remember(state.track) {
        val profile = ElevationStats.toElevationProfile(state.track)
        val trackIndices = mutableListOf<Int>()
        var cumDist = 0.0
        var lastPt: com.nyasar.app.gpx.model.TrackPoint? = null
        var profileIdx = 0
        state.track.forEachIndexed { trackIdx, tp ->
            lastPt?.let { prev ->
                cumDist += com.nyasar.app.navigation.GeoMath.distanceMeters(
                    com.nyasar.app.navigation.LatLng(prev.lat, prev.lon),
                    com.nyasar.app.navigation.LatLng(tp.lat, tp.lon)
                )
            }
            lastPt = tp
            if (tp.elevationM != null && profileIdx < profile.size) {
                trackIndices.add(trackIdx)
                profileIdx++
            }
        }
        profile to trackIndices
    }
    val elevationPoints = elevationResult.first
    val trackIndexMap = elevationResult.second
    if (elevationPoints.size >= 2) {
        ElevationProfile(
            points = elevationPoints,
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
            onPointSelected = { profileIdx, _ ->
                val trackIdx = trackIndexMap.getOrNull(profileIdx)
                if (trackIdx != null) {
                    val tp = state.track.getOrNull(trackIdx)
                    if (tp != null) {
                        onHighlight(LatLng(tp.lat, tp.lon))
                    }
                }
            }
        )
    }
}

@Composable
private fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String?,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    // Shared map-control recipe — SAME as HomeScreen's RoundIconButton:
    // theme surface over any basemap, app-wide CircleShape, the shared
    // NyasarElevation.mapControl* tokens, the standard press spring
    // (pressScale), and the shared fade-and-rise entrance.
    val interaction = remember { MutableInteractionSource() }
    AnimatedAppear(modifier = modifier) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = NyasarElevation.mapControlTonal,
            shadowElevation = NyasarElevation.mapControlShadow,
            modifier = Modifier
                                    .size(44.dp)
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

/** GPX-layer waypoint detail (parsed straight from the file — pre-merge
 *  rows). Kept for parity with map taps on the filtered GPX layer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaypointDetailSheet(waypoint: GpxWaypoint, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.widthIn(max = com.nyasar.app.ui.theme.NyasarContentWidth.sheetMaxWidth).fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.LocationOn, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(waypoint.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(16.dp))
            DetailRow(stringResource(R.string.coordinate), "%.5f, %.5f".format(waypoint.lat, waypoint.lon))
            waypoint.elevationM?.let { DetailRow(stringResource(R.string.elevation), "${it.roundToInt()} m") }
            waypoint.description?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    androidx.compose.material3.Surface(
        color = container,
        contentColor = content,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(999.dp),
        modifier = Modifier.padding(top = 6.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Display form of a library route's name. The stored value is the imported
 *  FILE name ("PUNCAK ARGOKLONO.gpx"), which reads as a filename, not a route.
 *  Only the extension is stripped — the name itself is the user's, so it is
 *  never title-cased behind their back. Blank/null falls back to the
 *  localized default at the call site. */
private fun displayRouteName(name: String?): String =
    name.orEmpty().trim().replace(Regex("(?i)\\.gpx$"), "").trim()

/** "Diimpor" value — locale date, no time (the exact minute never matters and
 *  a full timestamp just wraps in this row). */
private fun formatImportedAt(epochMs: Long): String {
    if (epochMs <= 0L) return "—"
    return java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
        .format(java.util.Date(epochMs))
}

/** Spec: "Export GPX" / "Share route" — the route's original GPX already
 *  lives on disk (RouteRepository.gpxFile), so this just hands that file
 *  to the share sheet via FileProvider, no re-export needed. */
private fun shareRouteGpx(context: android.content.Context, gpxFilePath: String, routeName: String) {
    val file = java.io.File(gpxFilePath)
    if (!file.exists()) return
    val uri = androidx.core.content.FileProvider.getUriForFile(
        context, "${context.packageName}.fileprovider", file
    )
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "application/gpx+xml"
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(android.content.Intent.createChooser(intent, context.getString(R.string.share_route_intent, routeName)))
}
