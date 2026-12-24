package com.nyasar.app.ui.trackmaps

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyasar.app.R
import androidx.compose.ui.res.stringResource
import com.nyasar.app.ui.components.EmptyState
import com.nyasar.app.ui.components.NyasarTabHeader
import com.nyasar.app.ui.components.TabHeaderAction
import com.nyasar.app.ui.components.pressScale
import com.nyasar.app.ui.theme.LocalFeedCanvas
import com.nyasar.app.ui.theme.LocalFeedCard
import com.nyasar.app.ui.theme.NyasarRadius
import com.nyasar.app.ui.theme.NyasarSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * PART 2 — combined "Track & Peta" screen. Both sections read existing
 * data only (RouteRepository via TrackAndMapsViewModel, OfflineMapManager
 * via the same ViewModel) — nothing here owns or mutates route/offline-map
 * state, it's a read-only combined view.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackAndMapsScreen(
    viewModel: TrackAndMapsViewModel = viewModel(),
    onOpenRoute: (String) -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onOpenHome: () -> Unit = {},
    onOpenDrawRoute: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val importError by viewModel.importError.collectAsState()
    var searchExpanded by remember { mutableStateOf(false) }
    // Deletion is confirm-first (same pattern as Home's route list): the
    // trash icon only stages the row here, the dialog below performs it.
    var pendingDelete by remember { mutableStateOf<TrackRowUi?>(null) }

    val pickGpx = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { viewModel.importGpx(it) } }

    LaunchedEffect(Unit) { viewModel.load() }

    Column(
        Modifier
            .fillMaxSize()
            .background(LocalFeedCanvas.current)
    ) {
        // Unified tab header (same recipe as Maps/Explore/Profile). Header
        // memakai warna kanvas supaya menyatu dengan daftar di bawahnya.
        NyasarTabHeader(
            containerColor = LocalFeedCanvas.current,
            title = stringResource(R.string.library),
            actions = {
                TabHeaderAction(
                    icon = Icons.Outlined.Search,
                    contentDescription = stringResource(R.string.search_track_cd),
                    onClick = { searchExpanded = !searchExpanded }
                )
            }
        )

        // Import GPX + Gambar Rute — one attached cluster under the header
        // (12dp top, 8dp gap to the filter row below), mirroring Browse's
        // search cluster so both tab screens breathe the same way.
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = { pickGpx.launch("*/*") },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.import_gpx))
            }
            OutlinedButton(
                onClick = onOpenDrawRoute,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.draw_route))
            }
        }

        importError?.let { message ->
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (searchExpanded) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::setSearchQuery,
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
                placeholder = { Text(stringResource(R.string.search_track_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(NyasarRadius.md),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            )
        }

        // Filter pill row
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterPill(stringResource(R.string.filter_all), state.filter == TrackAndMapsFilter.ALL) { viewModel.setFilter(TrackAndMapsFilter.ALL) }
            FilterPill(stringResource(R.string.filter_track), state.filter == TrackAndMapsFilter.TRACK) { viewModel.setFilter(TrackAndMapsFilter.TRACK) }
            FilterPill(stringResource(R.string.offline_maps), state.filter == TrackAndMapsFilter.OFFLINE) { viewModel.setFilter(TrackAndMapsFilter.OFFLINE) }
        }

        if (state.loading) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Column
        }

        // Kartu duduk di atas kanvas redup: margin samping 12dp, jarak
        // antar kartu 12dp, tanpa garis pemisah.
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 8.dp,
                bottom = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.filter != TrackAndMapsFilter.TRACK) {
                item { SectionHeader(stringResource(R.string.offline_maps), onSeeAll = onOpenOfflineMaps) }
                item {
                    OfflineSummaryBanner(
                        count = state.offlineRegionCount,
                        previewNames = state.offlineRegionPreviewNames,
                        onClick = onOpenOfflineMaps
                    )
                }
            }

            if (state.filter != TrackAndMapsFilter.OFFLINE) {
                item { SectionHeader(stringResource(R.string.section_track_gpx), onSeeAll = null) }
                val tracks = state.filteredTracks
                if (tracks.isEmpty()) {
                    item {
                        if (state.searchQuery.isNotBlank()) {
                            EmptyState(
                                icon = Icons.Outlined.Search,
                                title = stringResource(R.string.empty_search_title),
                                description = stringResource(R.string.empty_search_desc),
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        } else {
                            EmptyState(
                                icon = Icons.Outlined.Hiking,
                                title = stringResource(R.string.empty_tracks_title),
                                description = stringResource(R.string.empty_tracks_desc),
                                modifier = Modifier.padding(vertical = 16.dp),
                                ctaText = stringResource(R.string.import_gpx),
                                onCtaClick = { pickGpx.launch("*/*") }
                            )
                        }
                    }
                } else {
                    items(tracks, key = { it.route.id }) { row ->
                        com.nyasar.app.ui.components.AnimatedAppear(
                            delayMs = com.nyasar.app.ui.components.Stagger.forIndex(state.filteredTracks.indexOfFirst { it.route.id == row.route.id })
                        ) {
                            TrackRow(
                                row,
                                onClick = { onOpenRoute(row.route.id) },
                                onDeleteClick = { pendingDelete = row }
                            )
                        }
                    }
                }
            }
        }
    }

    // Delete confirmation — mirrors HomeScreen's route-delete dialog and
    // reuses its existing bilingual strings (delete_route / _message / delete
    // / cancel), so Library and Home word deletion identically.
    pendingDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.delete_route)) },
            text = { Text(stringResource(R.string.delete_route_message, row.route.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteRoute(row.route)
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
private fun SectionHeader(title: String, onSeeAll: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        onSeeAll?.let {
            Text(
                stringResource(R.string.see_all),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable(onClick = it)
            )
        }
    }
}

@Composable
private fun OfflineSummaryBanner(count: Int, previewNames: List<String>, onClick: () -> Unit) {
    val bannerInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(bannerInteraction)
            .clickable(interactionSource = bannerInteraction, indication = null, onClick = onClick),
        shape = RoundedCornerShape(NyasarRadius.card),
        color = LocalFeedCard.current
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Map,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (count == 0) {
                    Text(
                        stringResource(R.string.no_offline_maps),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        stringResource(R.string.download_area_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        stringResource(R.string.offline_count, count),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        previewNames.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackRow(row: TrackRowUi, onClick: () -> Unit, onDeleteClick: () -> Unit) {
    val rowInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val locale = LocalConfiguration.current.locales[0]
    val km = row.route.distanceMeters / 1000.0
    val importedDate = SimpleDateFormat("d MMM yyyy", locale).format(Date(row.route.importedAtEpochMs))
    val offlineLabel = when (row.hasOfflineCoverage) {
        true -> "\u2713 " + stringResource(R.string.offline_ready)
        false -> stringResource(R.string.offline_incomplete)
        null -> stringResource(R.string.checking_status)
    }
    // Kartu di atas kanvas redup, sama seperti kartu di Jelajah: sudut 24dp,
    // tanpa garis pemisah, dengan byline di atas dan tag datar di bawahnya.
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NyasarRadius.card))
            .background(LocalFeedCard.current)
            .pressScale(rowInteraction)
            .clickable(interactionSource = rowInteraction, indication = null, onClick = onClick)
    ) {
        // Byline: lingkaran ikon + nama rute + tanggal impor, lalu tombol
        // hapus di ujung kanan.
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
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    row.route.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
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
            // Same affordance as Home's route list (spec §15: Delete is a
            // required Route Library action) — tap opens the confirm
            // dialog, never deletes directly.
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDeleteClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.delete_route_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)) {
            // Tag datar: status publikasi dan status peta offline.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (row.publishState) {
                    PublishBadge.PUBLIC -> FlatTag(
                        stringResource(R.string.status_published_public),
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    PublishBadge.PRIVATE -> FlatTag(
                        stringResource(R.string.status_published_private),
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    PublishBadge.QUEUED -> FlatTag(
                        stringResource(R.string.status_publish_queued),
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PublishBadge.NONE -> {}
                }
                FlatTag(offlineLabel)
            }
            Spacer(Modifier.height(NyasarSpacing.sm))
            // Baris metrik: jarak dan elevasi dalam satu baris abu-abu.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NyasarSpacing.md)
            ) {
                Text(
                    "%.1f km".format(km),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                row.route.elevationGainM?.let {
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

/** Label datar: tinggi 24dp, sudut 6dp, tanpa bingkai — sama dengan tag di
 *  kartu Jelajah. */
@Composable
private fun FlatTag(
    text: String,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Box(
        Modifier
            .height(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(container)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1
        )
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}
