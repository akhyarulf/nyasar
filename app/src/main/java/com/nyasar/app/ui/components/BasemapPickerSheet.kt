package com.nyasar.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DirectionsBike
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Terrain
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nyasar.app.R
import com.nyasar.app.map.BasemapEntry
import com.nyasar.app.map.OverlayLayer
import com.nyasar.app.map.providers.TileProviderFactory
import com.nyasar.app.ui.map.MapSnapshotHelper
import com.nyasar.app.ui.theme.NyasarRadius

/**
 * Basemap + overlay + data picker — bottom sheet with three WRAPPED GRID
 * sections, styled to match (spec: reference Strava screenshot — tiles are
 * small, exactly 4 per row, and every option is visible at once instead of
 * hiding most of the catalog behind a horizontal swipe). Each section is
 * laid out by [PickerGrid]: items chunked into rows of 4, each cell given
 * Modifier.weight(1f) — the row DIVIDES its width between cells instead of
 * measuring fixed-width children, so 4-per-row is true by construction on
 * every screen and density. (The previous FlowRow + computed-dp approach
 * wrapped to 3+3+2 on the user's device: FlowRow measures fixed-width
 * children and wraps on any rounding overflow, so no dp arithmetic could
 * guarantee it.)
 *
 * Compactness: the vertical rhythm is compact (titleMedium headers,
 * labelSmall labels, 8dp gutters, tight spacers) so Map Types (2 rows)
 * + Overlays (1 row) + Data (1 row) fit inside the sheet's default
 * height on normal phones — nothing hidden below the fold.
 * verticalScroll remains only as a fallback for very short screens.
 *
 * Basemaps: all 8 World [BasemapEntry] catalog entries (Liberty Topo,
 * Liberty Satellite, OpenMapTiles OSM Topo,
 * OpenStreetMap, OpenTopoMap, OpenHikingMap, CyclOSM, UtagawaMTB) —
 * country variants were removed from the catalog entirely
 * (BasemapCatalog.kt), not merely hidden here.
 *
 * Overlays: the 3 Waymarked Trails layers (Hiking, Cycling, MTB) —
 * third-party map content, same for every user. Styled identically to
 * basemaps (icon tile + label, selection shown as a border + check badge
 * rather than a Material Checkbox) so the sections read as one picker UI.
 *
 * Data: the user's OWN map data — "Jalur Saya" (all saved Library routes),
 * Waypoint pins, and downloaded-area coverage. Split out from the Waymarked
 * row because it's a different category (personal data vs third-party map
 * content), and to give the downloaded-areas overlay a discoverable home
 * screen-side (previously reachable only via Settings → Offline). All three
 * toggles are persisted app-wide in DataStore (see SettingsRepository) and
 * default OFF.
 *
 * Uniform tiles: every section is a 4-per-row grid, including the ones
 * that have fewer than 4 items. [PickerGrid] pads each row with empty
 * weighted cells, because the row divides its width between its actual
 * children — without padding, 3 overlay tiles stretched to 1/3 width and a
 * single Data tile (public route detail hides the waypoint/offline toggles)
 * filled the entire sheet and pushed the sheet into a scroll. The sheet's
 * content is sized to fit without scrolling on normal phones; the scroll
 * container stays only as a fallback for short screens.
 *
 * Selection semantics: basemaps are a radio group (exactly one), overlays
 * and Data layers are checkboxes (any number) — exposed via
 * selectable/toggleable with the matching [Role] so TalkBack announces the
 * selected state instead of a bare "button".
 *
 * Thumbnails: real map previews backed by
 * [com.nyasar.app.ui.map.MapSnapshotHelper.generateBasemapPreview] (each
 * entry's own real upstream style/tiles via MapLibre's snapshotter, disk
 * cached). Overlay/Data tiles use a plain Material icon per layer instead —
 * none of them are standalone basemaps, so an icon says what the layer
 * *is* more clearly than a mostly-empty snapshot would.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BasemapPickerSheet(
    selected: BasemapEntry,
    onSelect: (BasemapEntry) -> Unit,
    /** Waymarked Trails overlays (spec: GPX Studio reference "Overlays"
     *  section) — defaults keep every existing call site working
     *  unchanged (no overlays shown/togglable) until a screen opts in. */
    activeOverlays: Set<OverlayLayer> = emptySet(),
    onToggleOverlay: (OverlayLayer) -> Unit = {},
    /** "Jalur Saya" overlay — draws every saved Library route as a line
     *  on the map. Independent of the Waymarked Trails set: those are
     *  raster tile layers from a server, this is the user's own GPX data
     *  (see MyRoutesOverlay), so it gets its own persisted boolean. */
    myRoutesEnabled: Boolean = false,
    onToggleMyRoutes: () -> Unit = {},
    /** Waypoint pins on the map (GPX route waypoints + user-created
     *  waypoints). Hidden on every screen while false. */
    waypointsVisible: Boolean = false,
    onToggleWaypoints: () -> Unit = {},
    /** Hide the Waypoint tile entirely (DrawRoute: its draft pins are the
     *  screen's content — an app-wide hide toggle there is confusing). */
    showWaypointsToggle: Boolean = true,
    /** Hide the downloaded-areas tile (screens without coverage data). */
    showOfflineAreasToggle: Boolean = true,
    /** Downloaded-area coverage overlay — green = complete, gray =
     *  incomplete, only for the active basemap's style. */
    offlineAreasEnabled: Boolean = false,
    onToggleOfflineAreas: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val purgeContext = LocalContext.current
    // P3K audit fix: one-time purge of any basemap thumbnail cached under
    // a stale version, so a wrong/identical-looking PNG left over from
    // before the RasterStyleJson/MapSnapshotHelper cache-key fix can
    // never be served again, even on a device that already had bad
    // thumbnails on disk. Cheap (single directory listing) and safe to
    // run every time the sheet opens.
    LaunchedEffect(Unit) {
        MapSnapshotHelper.purgeStaleBasemapPreviews(purgeContext)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        // verticalScroll: FALLBACK for very short screens only — the compact
        // rhythm below (2+1+1 tile rows, small headers, tight spacers) is
        // designed to fit the sheet's default height WITHOUT scrolling, so
        // every section is visible the moment the sheet opens. On tiny
        // screens this scroll prevents the Data section from clipping.
        Column(
            Modifier
                .widthIn(max = com.nyasar.app.ui.theme.NyasarContentWidth.sheetMaxWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
        ) {
            Text(stringResource(R.string.map_types_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))

            // Exactly-4-per-row by construction — see PickerGrid's doc.
            PickerGrid(items = BasemapEntry.ordered) { entry ->
                BasemapTile(
                    entry = entry,
                    isSelected = entry == selected,
                    onClick = { onSelect(entry) }
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            LayerSectionHeader(
                title = stringResource(R.string.overlays_title),
                subtitle = stringResource(R.string.overlays_subtitle),
                actionLabel = if (activeOverlays.isNotEmpty()) {
                    stringResource(R.string.layers_clear_action)
                } else null,
                onAction = if (activeOverlays.isNotEmpty()) {
                    { activeOverlays.toList().forEach(onToggleOverlay) }
                } else null
            )
            Spacer(Modifier.height(8.dp))

            // Overlays grid: the 3 Waymarked Trails layers — third-party map
            // content, same for every user. User-owned layers (routes/
            // waypoints/downloaded areas) live in the "Data" section below.
            PickerGrid(items = OverlayLayer.entries) { overlay ->
                OverlayTile(
                    overlay = overlay,
                    isChecked = overlay in activeOverlays,
                    onClick = { onToggleOverlay(overlay) }
                )
            }
            // Attribution for the Waymarked Trails tile data — shown only
            // while an overlay is actually on, where it is a licence
            // requirement rather than decorative text.
            if (activeOverlays.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.overlays_attribution),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            val anyDataActive = myRoutesEnabled ||
                (showWaypointsToggle && waypointsVisible) ||
                (showOfflineAreasToggle && offlineAreasEnabled)
            LayerSectionHeader(
                title = stringResource(R.string.data_title),
                subtitle = stringResource(R.string.data_subtitle),
                actionLabel = if (anyDataActive) {
                    stringResource(R.string.layers_clear_action)
                } else null,
                onAction = if (anyDataActive) {
                    {
                        if (myRoutesEnabled) onToggleMyRoutes()
                        if (showWaypointsToggle && waypointsVisible) onToggleWaypoints()
                        if (showOfflineAreasToggle && offlineAreasEnabled) onToggleOfflineAreas()
                    }
                } else null
            )
            Spacer(Modifier.height(8.dp))

            // Data grid: the user's own layers — Jalur Saya (saved routes),
            // waypoint pins, downloaded-area coverage. Same 4-per-row wrap;
            // same border+check-badge toggle language as the sections above;
            // each toggle persists app-wide via SettingsRepository.
            val dataTiles = listOfNotNull(
                DataTile(stringResource(R.string.data_my_routes), Icons.Outlined.Route, Color(0xFF42A5F5), myRoutesEnabled, onToggleMyRoutes),
                if (showWaypointsToggle) DataTile(stringResource(R.string.data_waypoints), Icons.Outlined.Place, Color(0xFFE8734D), waypointsVisible, onToggleWaypoints) else null,
                if (showOfflineAreasToggle) DataTile(stringResource(R.string.data_offline_areas), Icons.Outlined.Layers, Color(0xFF6BAE4D), offlineAreasEnabled, onToggleOfflineAreas) else null
            )
            PickerGrid(items = dataTiles) { tile ->
                DataToggleTile(
                    label = tile.label,
                    icon = tile.icon,
                    tint = tile.tint,
                    isChecked = tile.isChecked,
                    onClick = tile.onClick
                )
            }
        }
    }
}

/** Deterministic 4-per-row grid — the layout primitive behind every
 *  section in this sheet. Items are chunked into rows of 4 and every cell
 *  gets RowScope.weight(1f): the row DIVIDES its width evenly between its
 *  cells instead of measuring fixed-width children, so exactly 4 per row
 *  holds by construction on any screen width and density. (FlowRow was
 *  replaced because it measures fixed-width children and wraps the 4th
 *  tile on sub-pixel overflow — unfixable from dp arithmetic.)
 *
 *  Partial rows are PADDED with empty weighted cells up to 4. The row
 *  splits its width between its children, so without padding a 3-item
 *  section (Overlays) rendered 1/3-width tiles — visibly larger than the
 *  1/4-width basemap tiles — and a 1-item section (Data on public route
 *  detail) rendered one tile as wide as the whole sheet. Padding keeps
 *  every tile in every section exactly the same size. */
@Composable
private fun <T> PickerGrid(
    items: List<T>,
    content: @Composable (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(4).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { item ->
                    // weight(1f): cell width = (rowWidth - gaps) / cellsInRow,
                    // computed by the layout system itself — no rounding drift.
                    Box(Modifier.weight(1f)) { content(item) }
                }
                // Fill the row out to 4 cells so a short section keeps the
                // same tile width as a full row (see this function's doc).
                repeat(4 - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Section header with an optional trailing text action ("Turn off"), so a
 *  section that has layers switched on can be reset without hunting for the
 *  individual tiles. Kept to two text lines tall and only shown when there
 *  is actually something to clear. */
@Composable
private fun LayerSectionHeader(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(NyasarRadius.sm))
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

/** Plain data for one Data-section toggle so PickerGrid can map it. */
private data class DataTile(
    val label: String,
    val icon: ImageVector,
    val tint: Color,
    val isChecked: Boolean,
    val onClick: () -> Unit
)

/** One basemap tile — real map-snapshot thumbnail, label below, selection
 *  shown as a primary-color border (radio-style: exactly one basemap is
 *  ever selected). Fills its PickerGrid cell, so every tile in a row is
 *  identically sized by the grid itself. */
@Composable
private fun BasemapTile(
    entry: BasemapEntry,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NyasarRadius.sm))
            // Radio semantics: exactly one basemap is active, so TalkBack
            // announces "selected" instead of a bare button.
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(NyasarRadius.md),
            color = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 1.dp,
            border = if (isSelected) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            }
        ) {
            BasemapThumbnail(
                entry = entry,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            entry.pickerLabel,
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/** One overlay tile — same shape/size/selection-border language as
 *  [BasemapTile] (spec: the two sections should look like one picker),
 *  but overlays are multi-select (checkboxes, not radio) so on top of the
 *  border, a checked tile also gets a small check badge — without that
 *  second cue, a selected overlay tile and a selected (radio) basemap
 *  tile would be visually identical despite meaning different things
 *  ("the" choice vs. "one of possibly several" choices). */
@Composable
private fun OverlayTile(
    overlay: OverlayLayer,
    isChecked: Boolean,
    onClick: () -> Unit
) {
    DataToggleTile(
        label = stringResource(overlay.labelRes),
        icon = overlayIcon(overlay),
        tint = overlayTint(overlay),
        isChecked = isChecked,
        onClick = onClick
    )
}

/** One Data-section tile — the user's own layers (Jalur Saya, waypoint
 *  pins, downloaded-area coverage). Same shape/selection language as
 *  [OverlayTile] (border + check badge) with its own icon/tint and no
 *  per-layer variants: each is a single on/off switch over one data
 *  source, persisted app-wide via SettingsRepository. */
@Composable
private fun DataToggleTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    isChecked: Boolean,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NyasarRadius.sm))
            // Checkbox semantics: overlays/Data layers are independent
            // on/off switches, so the selected state is announced as
            // "checked" rather than as a plain button.
            .toggleable(value = isChecked, role = Role.Checkbox) { onClick() }
            .semantics(mergeDescendants = true) {}
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(NyasarRadius.md),
            color = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 1.dp,
            border = if (isChecked) {
                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            }
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.fillMaxSize(0.42f).align(Alignment.Center)
                )
                if (isChecked) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(18.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(3.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (isChecked) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

private fun overlayIcon(overlay: OverlayLayer): ImageVector = when (overlay) {
    OverlayLayer.HIKING -> Icons.Outlined.DirectionsWalk
    OverlayLayer.CYCLING -> Icons.Outlined.DirectionsBike
    OverlayLayer.MTB -> Icons.Outlined.Terrain
}

@Composable
private fun overlayTint(overlay: OverlayLayer): Color = when (overlay) {
    OverlayLayer.HIKING -> Color(0xFFE8734D)
    OverlayLayer.CYCLING -> Color(0xFF4D8FE8)
    OverlayLayer.MTB -> Color(0xFF6BAE4D)
}

/**
 * Real map preview per entry (P3J follow-up: was purely procedural Canvas
 * art, which is why it never visually matched any reference screenshot —
 * it was never meant to be a map, just a colored placeholder). Now backed
 * by [com.nyasar.app.ui.map.MapSnapshotHelper.generateBasemapPreview],
 * which renders each entry's own real upstream style/tiles (the exact
 * same [TileProvider.styleUrlFor] URL the actual map uses) via MapLibre's
 * own snapshotter — no gpx.studio involved, no live network required at
 * grid-render time beyond the one-shot snapshot itself, and it's disk
 * cached (one file per entry) so switching sheets/screens doesn't
 * re-fetch. Falls back to a flat tinted placeholder only while the
 * snapshot is loading or if it fails outright (offline, upstream down).
 */
@Composable
private fun BasemapThumbnail(entry: BasemapEntry, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // "Ikuti Tema" dipratinjau dengan gaya yang cocok dengan tema aktif.
    val darkTheme = com.nyasar.app.ui.theme.LocalNyasarDarkTheme.current
    val themedEntry = remember(entry, darkTheme) { entry.resolveForTheme(darkTheme) }
    var bitmap by remember(themedEntry) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember(themedEntry) { mutableStateOf(false) }

    LaunchedEffect(themedEntry) {
        bitmap = null
        failed = false
        val sizePx = with(density) { 200.dp.roundToPx() }
        val styleUrl = try {
            entryStyleUrl(themedEntry, context)
        } catch (e: Exception) {
            null
        }
        if (styleUrl == null) {
            failed = true
            return@LaunchedEffect
        }
        // P3K audit fix: cache key now folds in the entry's own source
        // fingerprint (its real tile template / style URL, not just its
        // gpxKey) so that if two entries ever ended up with the same
        // gpxKey by mistake, or one entry's rasterUrl changes later, they
        // can never collide on — or reuse — the same cached thumbnail
        // file. Actual invalidation is still driven by
        // MapSnapshotHelper.BASEMAP_PREVIEW_CACHE_VERSION; this is a
        // second, independent safeguard against key collisions.
        val sourceFingerprint = styleUrl.hashCode().toUInt().toString(16)
        val result = MapSnapshotHelper.generateBasemapPreview(
            context = context,
            cacheKey = "basemap_${themedEntry.gpxKey}_$sourceFingerprint",
            styleUrl = styleUrl,
            widthPx = sizePx,
            heightPx = sizePx
        )
        if (result != null) bitmap = result else failed = true
    }

    Box(modifier.fillMaxSize()) {
        val bmp = bitmap
        when {
            bmp != null -> Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            failed -> GenericScene(themedEntry, Modifier.fillMaxSize())
            else -> Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}

/** Same resolution TileProvider.styleUrlFor uses for the real map — kept
 *  as a tiny local wrapper only so this file doesn't need to carry a
 *  TileProvider instance just to call one function on it. */
private fun entryStyleUrl(entry: BasemapEntry, context: android.content.Context): String {
    val provider = TileProviderFactory.default()
    return provider.styleUrlFor(entry, context)
}

/** Shared look for the 6 catalog entries with no bespoke scene — a flat
 *  tint (stable per entry, from its ordinal, so it doesn't shift between
 *  recompositions) plus a centered icon distinguishing raster (globe —
 *  OpenStreetMap-family tile servers) from vector (layered stack icon —
 *  hosted MapLibre style JSON). Also the fallback whenever a real
 *  snapshot fails to load (offline, upstream down), for any entry. */
@Composable
private fun GenericScene(entry: BasemapEntry, modifier: Modifier = Modifier) {
    val tints = listOf(
        Color(0xFF3D5A73), Color(0xFF5C6B3D), Color(0xFF734B3D),
        Color(0xFF3D6B5C), Color(0xFF56497A), Color(0xFF7A5649)
    )
    val tint = tints[entry.ordinal % tints.size]
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(tint, tint.copy(alpha = 0.75f))))
        }
        Icon(
            imageVector = if (entry.isRaster) Icons.Outlined.Public else Icons.Outlined.Layers,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.fillMaxSize(0.4f)
        )
    }
}
