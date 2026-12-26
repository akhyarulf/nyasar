package com.nyasar.app.ui.history

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.nyasar.app.recording.ShareMetric
import com.nyasar.app.recording.SportMetrics
import com.nyasar.app.recording.SportType
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nyasar.app.data.db.ActivityEntity
import com.nyasar.app.map.providers.TileProviderFactory
import com.nyasar.app.ui.map.MapSnapshotHelper
import com.nyasar.app.ui.map.MapSnapshotResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import com.nyasar.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.nyasar.app.ui.components.EmptyState
import com.nyasar.app.ui.components.LocalFeedScrollState
import com.nyasar.app.ui.components.drawRouteTrace
import kotlinx.coroutines.flow.first
import com.nyasar.app.ui.components.pressScale
import com.nyasar.app.ui.theme.LocalFeedCanvas
import com.nyasar.app.ui.theme.LocalFeedCard
import com.nyasar.app.ui.theme.NyasarRadius
import com.nyasar.app.ui.theme.NyasarSpacing
import com.nyasar.app.ui.theme.NyasarStatValue

/**
 * Card-per-activity layout (spec ref: Strava's Activities feed) — was a
 * flat single-line ListItem before, which read as "kesederhana banget"
 * next to the reference. Each card shows the same stats as before
 * (distance/elevation gain/time) laid out like the reference's 3-column
 * row, plus a drawn route-shape thumbnail where the old row had nothing
 * visual at all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityHistoryScreen(
    viewModel: ActivityHistoryViewModel = viewModel(),
    onOpenActivity: (String) -> Unit,
    onShareActivity: (String) -> Unit,
    onShareGpx: (String) -> Unit,
    onBack: () -> Unit
) {
    // Standalone wrapper (kept for the "profile?tab=history" nested entry,
    // which needs its own back arrow): same content, own Scaffold header.
    //
    // The filter trigger lives in that header now (reference-app placement:
    // controls in the bar, one full-width search field below it) — hence the
    // sheet state sits here rather than inside the content.
    var showFilters by remember { mutableStateOf(false) }
    val sportFilter by viewModel.sportFilter.collectAsState()
    val monthFilter by viewModel.monthFilter.collectAsState()
    Scaffold(
        containerColor = LocalFeedCanvas.current,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = LocalFeedCanvas.current
                ),
                title = { Text(stringResource(R.string.history)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    // Green only when a filter is applied: the icon is a
                    // state readout, not a permanently lit button.
                    IconButton(onClick = { showFilters = true }) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.history_filter_button),
                            tint = if (sportFilter != null || monthFilter != null) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            ActivityHistoryContent(
                viewModel = viewModel,
                onOpenActivity = onOpenActivity,
                onShareActivity = onShareActivity,
                onShareGpx = onShareGpx,
                emptyCta = onBack
            )
        }
    }
    if (showFilters) {
        HistoryFilterSheet(viewModel = viewModel, onDismiss = { showFilters = false })
    }
}

/**
 * History content without its own Scaffold/TopAppBar — embedded directly by
 * ProfileScreen's History sub-tab (IA rework 2026). [emptyCta] is the action
 * for the empty-state button (standalone: pop back; embedded: go to Record).
 */
@Composable
fun ActivityHistoryEmbedded(
    viewModel: ActivityHistoryViewModel = viewModel(),
    onOpenActivity: (String) -> Unit,
    onShareActivity: (String) -> Unit,
    onShareGpx: (String) -> Unit,
    emptyCta: () -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        ActivityHistoryContent(
            viewModel = viewModel,
            onOpenActivity = onOpenActivity,
            onShareActivity = onShareActivity,
            onShareGpx = onShareGpx,
            emptyCta = emptyCta
        )
    }
}

@Composable
private fun ActivityHistoryContent(
    viewModel: ActivityHistoryViewModel,
    onOpenActivity: (String) -> Unit,
    onShareActivity: (String) -> Unit,
    onShareGpx: (String) -> Unit,
    emptyCta: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val thumbnails by viewModel.thumbnails.collectAsState()
    val monthFilter by viewModel.monthFilter.collectAsState()

    Box(Modifier.fillMaxSize().background(LocalFeedCanvas.current)) {
        when (state.loadState) {
                HistoryLoadState.LOADING -> {
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                }
                HistoryLoadState.ERROR -> {
                    Text(
                        stringResource(R.string.history_load_error),
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                HistoryLoadState.LOADED -> {
                    // One full-width search field and a summary line sit
                    // between the header and the feed; filters/sort live in
                    // the sheet behind the header icon. Both render as
                    // nothing until there is data (or a filter is on), so a
                    // fresh history still looks like a plain list.
                    Column(Modifier.fillMaxSize()) {
                        if (state.activities.isNotEmpty() || state.filtersActive) {
                            HistorySearchBar(viewModel)
                        }
                        if (state.activities.isNotEmpty()) {
                            HistorySummaryStrip(
                                monthKey = monthFilter,
                                count = state.activities.size,
                                totalMeters = state.activities.sumOf { it.distanceMeters }
                            )
                        }
                        if (state.activities.isEmpty()) {
                            if (state.filtersActive) {
                                // Filtered to zero — a plain no-matches state,
                                // NOT the get-started EmptyState: its CTA
                                // ("Kamu belum punya apa-apa, mulai rekam")
                                // is a lie while a filter is on.
                                Column(
                                    Modifier.fillMaxWidth().weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        stringResource(R.string.history_filter_no_matches),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(24.dp)
                                    )
                                    TextButton(onClick = {
                                        viewModel.setSportFilter(null)
                                        viewModel.setMonthFilter(null)
                                        viewModel.setSearchQuery("")
                                    }) {
                                        Text(stringResource(R.string.history_filter_reset))
                                    }
                                }
                            } else {
                                EmptyState(
                                    icon = Icons.Outlined.Hiking,
                                    title = stringResource(R.string.empty_history_title),
                                    description = stringResource(R.string.empty_history_desc),
                                    ctaText = stringResource(R.string.start_recording),
                                    onCtaClick = emptyCta,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else {
                            // State daftar dibagikan ke kartu lewat
                            // LocalFeedScrollState: kartu menunda pembuatan
                            // snapshot peta selama daftar bergerak, jadi
                            // snapshotter native tidak pernah boot di tengah
                            // gestur scroll (pola yang sama dengan Explore).
                            val feedListState = rememberLazyListState()
                            CompositionLocalProvider(LocalFeedScrollState provides feedListState) {
                            LazyColumn(
                                Modifier.weight(1f),
                                // No horizontal padding: the feed rows are
                                // full-bleed now (map included), separated by
                                // hairlines instead of floating in a margin.
                                state = feedListState,
                                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                            // itemsIndexed: indeks sudah tersedia, jadi delay
                            // stagger tidak perlu dicari ulang. Dulu tiap kartu
                            // memanggil indexOfFirst atas seluruh daftar di
                            // dalam items — biayanya tumbuh kuadratik per daftar.
                            // contentType memberi tahu Compose bahwa semua item
                            // di sini sejenis, sehingga slot subkomposisi bisa
                            // dipakai ulang saat scroll.
                            itemsIndexed(
                                items = state.activities,
                                key = { _, activity -> activity.id },
                                contentType = { _, _ -> "activity" }
                            ) { index, activity ->
                                // Staggered entrance — each card fades+rises
                                // slightly after the previous one (capped so
                                // long lists don't wait), the app-wide list
                                // entrance.
                                com.nyasar.app.ui.components.AnimatedAppear(
                                    delayMs = com.nyasar.app.ui.components.Stagger.forIndex(index)
                                ) {
                                    ActivityCard(
                                        activity = activity,
                                        thumbnail = thumbnails[activity.id],
                                        onThumbnailNeeded = { viewModel.loadThumbnail(activity.id) },
                                        onClick = { onOpenActivity(activity.id) },
                                        onShare = { onShareActivity(activity.id) },
                                        onShareGpx = { onShareGpx(activity.id) }
                                    )
                                }
                            }
                        }                        // LazyColumn close
                        }                        // LocalFeedScrollState provider close
                    }                            // else (list non-empty) close
                    }                            // Column (filter bar + list) close
                }                                // LOADED branch close
            }                                    // when close
        }                                        // Box close
    }

/**
 * Filter + sort sheet, opened by the filter icon in the screen header.
 *
 * Live-applied on purpose: history is already in memory, so a chip toggles
 * the list instantly and there is nothing to "Apply" — a draft copy would
 * only introduce a second state that can disagree with the feed. The footer
 * button therefore closes instead of confirming, and "Hapus filter" is the
 * only reset.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HistoryFilterSheet(
    viewModel: ActivityHistoryViewModel,
    onDismiss: () -> Unit
) {
    val sortMode by viewModel.sortMode.collectAsState()
    val sportFilter by viewModel.sportFilter.collectAsState()
    val monthFilter by viewModel.monthFilter.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Text(
                stringResource(R.string.history_filter_button),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(14.dp))
            HistoryFilterBar(viewModel)
            Spacer(Modifier.height(16.dp))
            FilterSectionTitle(stringResource(R.string.history_filter_sort))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                HistorySort.entries.forEach { sort ->
                    FilterChip(
                        selected = sort == sortMode,
                        onClick = { viewModel.setSortMode(sort) },
                        label = { Text(stringResource(sort.labelRes)) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        // Footer outside the scroll area: with every chip row expanded on a
        // short screen, "Selesai" must never be the thing that scrolls away.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = {
                    viewModel.setSportFilter(null)
                    viewModel.setMonthFilter(null)
                    viewModel.setSortMode(HistorySort.NEWEST)
                },
                enabled = sportFilter != null || monthFilter != null || sortMode != HistorySort.NEWEST
            ) { Text(stringResource(R.string.history_filter_reset)) }
            Spacer(Modifier.weight(1f))
            Button(onClick = onDismiss) { Text(stringResource(R.string.history_filter_done)) }
        }
    }
}

/** Section label inside the filter sheet — same recipe as the Settings
 *  screen's section headers, so sheets and settings read as one system. */
@Composable
private fun FilterSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * Sheet body for the filter pill: sport + month chips as wrapped flows (no
 * horizontal scrolling — a sheet is the one place where every option should
 * be visible at once, and off-screen chips there read as a truncated list).
 * Combined = AND; options come from the data, so only sports/months that
 * actually exist are offered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryFilterBar(
    viewModel: ActivityHistoryViewModel,
    modifier: Modifier = Modifier
) {
    val sportOptions by viewModel.sportOptions.collectAsState()
    val monthOptions by viewModel.monthOptions.collectAsState()
    val sportFilter by viewModel.sportFilter.collectAsState()
    val monthFilter by viewModel.monthFilter.collectAsState()
    if (sportOptions.size <= 1 && monthOptions.size <= 1) return
    // Active locale — AppCompatDelegate.setApplicationLocales keeps this in
    // sync with the LANGUAGE setting, so chip labels follow it (EN must
    // read "January 2026", not "Januari 2026").
    val locale = LocalConfiguration.current.locales[0]
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (sportOptions.size > 1) {
            FilterSectionTitle(stringResource(R.string.history_filter_sport))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = sportFilter == null,
                    onClick = { viewModel.setSportFilter(null) },
                    label = { Text(stringResource(com.nyasar.app.R.string.filter_all)) }
                )
                sportOptions.forEach { sport ->
                    FilterChip(
                        selected = sportFilter == sport,
                        onClick = {
                            viewModel.setSportFilter(if (sportFilter == sport) null else sport)
                        },
                        label = {
                            // Same UNSPECIFIED → Hike fallback the cards use:
                            // the raw HelpOutline glyph put a "?" in the filter
                            // bar, which reads as "this filter is broken".
                            Icon(
                                (SportType.fromString(sport).takeIf { it != SportType.UNSPECIFIED }
                                    ?: SportType.HIKE).icon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(stringResource(SportType.fromString(sport).labelRes))
                        }
                    )
                }
            }
        }
        if (monthOptions.size > 1) {
            FilterSectionTitle(stringResource(R.string.history_filter_month))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // "Semua bulan", not a second identical "All" pill: two
                // look-alike "All" chips stacked in adjacent rows left it
                // ambiguous which one meant "everything".
                FilterChip(
                    selected = monthFilter == null,
                    onClick = { viewModel.setMonthFilter(null) },
                    label = { Text(stringResource(com.nyasar.app.R.string.filter_all_months)) }
                )
                monthOptions.forEach { bucket ->
                    FilterChip(
                        selected = monthFilter == bucket.key,
                        onClick = {
                            viewModel.setMonthFilter(if (monthFilter == bucket.key) null else bucket.key)
                        },
                        label = { Text(formatMonthLabel(bucket, locale)) }
                    )
                }
            }
        }
    }
}

/** Label chip bulan — memakai locale aktif (setting LANGUAGE), jadi bahasa
 *  chip, ringkasan, dan tanggal kartu selalu sejalan. */
private fun formatMonthLabel(
    bucket: ActivityHistoryViewModel.MonthBucket,
    locale: Locale
): String =
    SimpleDateFormat("MMMM yyyy", locale).format(Date(bucket.newestEpochMs)) +
        " (" + bucket.count + ")"

/** "2026-11" → "November 2026" — locale aktif, sama dengan chip bulan. */
private fun formatMonthKey(key: String, locale: Locale): String =
    runCatching {
        SimpleDateFormat("yyyy-MM", Locale.ROOT).parse(key)?.let {
            SimpleDateFormat("MMMM yyyy", locale).format(it)
        }
    }.getOrNull() ?: key

/**
 * Full-width search field for the feed head. Filters and sort live in the
 * sheet behind the header icon, so this row holds exactly one control —
 * the reference app's activities screen has one wide field under the tabs
 * and nothing beside it. Replaces the old outlined search + sort icon + two
 * permanently visible chip rows, which put ~110dp of chrome above the first
 * activity and pushed the feed below the fold on a 5" phone.
 */
@Composable
private fun HistorySearchBar(
    viewModel: ActivityHistoryViewModel,
    modifier: Modifier = Modifier
) {
    val searchQuery by viewModel.searchQuery.collectAsState()
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
    ) {
        // Filled, not outlined: an outline pill on the near-black canvas read
        // as a wireframe box. Filled surfaceContainerHigh gives it the same
        // weight as the reference app's search field.
        TextField(
            value = searchQuery,
            onValueChange = { viewModel.setSearchQuery(it) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    stringResource(R.string.history_search_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            leadingIcon = {
                Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(20.dp))
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            shape = RoundedCornerShape(50),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent
            )
        )
    }
}

/**
 * Statistik bulanan yang mengikuti tampilan saat ini: jumlah aktivitas +
 * total km dari daftar yang sedang tampil, disebut bulannya bila filter
 * bulan aktif ("November 2026 · 3 aktivitas · 42,50 km"). Tanpa filter
 * bulan → hanya jumlah + total. Dihitung dari state, bukan state baru.
 */
@Composable
private fun HistorySummaryStrip(
    monthKey: String?,
    count: Int,
    totalMeters: Double,
    modifier: Modifier = Modifier
) {
    // Only a weight change, no filled strip: this line is information, not a
    // control. The old rounded surfaceVariant bar read as a disabled button
    // and out-shouted the selected filter chip right above it.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        val locale = LocalConfiguration.current.locales[0]
        val activities = pluralStringResource(R.plurals.history_summary_activities, count, count)
        val distance = "%.2f km".format(totalMeters / 1000.0)
        val summary = if (monthKey != null) {
            stringResource(
                R.string.history_summary_month,
                formatMonthKey(monthKey, locale),
                activities,
                distance
            )
        } else {
            stringResource(R.string.history_summary_all, activities, distance)
        }
        Text(
            summary,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp)
        )
    }
}

@Composable
private fun ActivityCard(
    activity: ActivityEntity,
    thumbnail: List<Pair<Double, Double>>?,
    onThumbnailNeeded: () -> Unit,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onShareGpx: () -> Unit
) {
    LaunchedEffect(activity.id) { onThumbnailNeeded() }
    val cardInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val locale = LocalConfiguration.current.locales[0]

    // Real map snapshot state — stores bitmap + bounds together
    val context = LocalContext.current
    val provider = remember { TileProviderFactory.default() }
    var mapSnapshotResult by remember { mutableStateOf<MapSnapshotResult?>(null) }
    // Garis rute gaya Strava: menggambar dirinya sekali dari awal ke akhir.
    val routeProgress = remember { Animatable(0f) }
    LaunchedEffect(activity.id, mapSnapshotResult) {
        routeProgress.snapTo(0f)
        routeProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1500, easing = FastOutSlowInEasing)
        )
    }
    val feedListState = LocalFeedScrollState.current
    LaunchedEffect(activity.id, thumbnail) {
        val track = thumbnail ?: return@LaunchedEffect
        if (track.size < 2) return@LaunchedEffect
        // Tunggu daftar diam dulu: boot renderer native saat jari masih
        // menggeser adalah tersendat yang paling terasa, dan kartu yang cuma
        // melintas memang tidak perlu snapshot sama sekali.
        feedListState?.let { state ->
            snapshotFlow { state.isScrollInProgress }.first { !it }
        }
        mapSnapshotResult = MapSnapshotHelper.getOrGenerate(
            context = context,
            activityId = activity.id,
            trackPoints = track,
            widthPx = 1080,
            heightPx = 640,
            styleUrl = provider.styleUrl()
        )
    }

    // Feed row, not a card: full-bleed with a hairline on top, so the map can
    // run edge to edge (reference-app anatomy). A rounded tile with 16dp side
    // margins pushed the map into a small inset frame and made every row look
    // like an equal-weight widget instead of a feed entry.
    // Kartu feed di atas kanvas redup, sama seperti kartu Jelajah, Library,
    // dan tab Profil: sudut 24dp, satu warna kartu, tanpa divider.
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NyasarRadius.card))
            .background(LocalFeedCard.current)
            .pressScale(cardInteraction)
            .clickable(
                interactionSource = cardInteraction,
                indication = null,
                onClick = onClick
            )
    ) {
        Column {
            Column(Modifier.padding(16.dp)) {
                // Header: icon + sport label + date
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Rounded square, not a circle: the reference feed frames
                    // identities in a superellipse-ish tile, and that single
                    // shape choice is what stops the header reading as
                    // "generic Material list with a dot icon".
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            // Hike icon fallback for UNSPECIFIED — the raw
                            // HelpOutline "?" glyph read as a broken card
                            // (same report as the Browse card).
                            Icon(
                                (SportType.fromString(activity.sportType).takeIf { it != SportType.UNSPECIFIED }
                                    ?: SportType.HIKE).icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        // Two-line identity block: bold who/what, quiet when.
                        // The size gap between the two lines is the hierarchy
                        // the old bodySmall/bodySmall pair was missing.
                        Text(
                            stringResource(SportType.fromString(activity.sportType).labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            formatDate(activity.startedAtEpochMs, locale),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                // Wikiloc-style draft chip — a draft must be visibly NOT a
                // regular finished activity (its publish is deferred).
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(activity.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (activity.status == com.nyasar.app.data.db.ActivityStatus.DRAFT) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                stringResource(R.string.draft_chip),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                // 3-column stat row — sport-aware: middle column is Pace for running, Elev Gain for hiking
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(NyasarSpacing.md)
                ) {
                    val metric = SportType.fromString(activity.sportType).primaryMetric
                    if (metric == ShareMetric.DURATION) {
                        // Gym/yoga/raket/bola: Strava menonjolkan waktu, bukan
                        // jarak atau tempo.
                        StatColumn(
                            label = stringResource(R.string.time),
                            value = formatDuration(activity.elapsedTimeMs),
                            modifier = Modifier.weight(1f)
                        )
                        StatColumn(
                            label = stringResource(R.string.stat_moving_time),
                            value = formatDuration(activity.movingTimeMs),
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        StatColumn(
                            label = stringResource(R.string.distance),
                            value = "%.2f km".format(activity.distanceMeters / 1000.0),
                            modifier = Modifier.weight(1f)
                        )
                        when (metric) {
                            ShareMetric.PACE -> StatColumn(
                                label = stringResource(R.string.pace),
                                value = SportMetrics.formatPacePerKm(activity.distanceMeters, activity.movingTimeMs),
                                modifier = Modifier.weight(1f)
                            )
                            ShareMetric.SWIM_PACE -> StatColumn(
                                label = stringResource(R.string.stat_pace_100m),
                                value = SportMetrics.formatPacePer100m(activity.distanceMeters, activity.movingTimeMs),
                                modifier = Modifier.weight(1f)
                            )
                            ShareMetric.ROW_PACE -> StatColumn(
                                label = stringResource(R.string.stat_pace_500m),
                                value = SportMetrics.formatPacePer500m(activity.distanceMeters, activity.movingTimeMs),
                                modifier = Modifier.weight(1f)
                            )
                            ShareMetric.DISTANCE -> StatColumn(
                                label = stringResource(R.string.stat_moving_time),
                                value = formatDuration(activity.movingTimeMs),
                                modifier = Modifier.weight(1f)
                            )
                            ShareMetric.SPEED -> StatColumn(
                                label = stringResource(R.string.speed),
                                value = SportMetrics.formatSpeedKmh(activity.avgSpeedKmh, activity.distanceMeters, activity.movingTimeMs),
                                modifier = Modifier.weight(1f)
                            )
                            else -> StatColumn(
                                label = stringResource(R.string.elev_gain),
                                value = "${activity.elevationGainM?.roundToInt() ?: 0} m",
                                modifier = Modifier.weight(1f)
                            )
                        }
                        // Left-aligned like the other two: a flush-right "Time"
                        // read as a separate block and opened a hole mid-row.
                        StatColumn(
                            label = stringResource(R.string.time),
                            value = formatDuration(activity.elapsedTimeMs),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Route thumbnail — real map snapshot (fallback to grid)
            // Aspect ratio matches the snapshot bitmap (1080×640) so
            // ContentScale.FillBounds doesn't distort the map tiles.
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1080f / 640f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                when {
                    thumbnail == null -> {
                        CircularProgressIndicator(
                            Modifier.align(Alignment.Center).size(20.dp),
                            strokeWidth = 2.dp
                        )
                    }
                    thumbnail.size < 2 -> { /* no track to draw */ }
                    else -> {
                        // Show real map snapshot if available, else fallback to grid
                        val snapshotResult = mapSnapshotResult
                        if (snapshotResult != null) {
                            // Dibungkus sekali per snapshot, bukan per draw.
                            val snapshotImage = remember(snapshotResult) {
                                snapshotResult.bitmap.asImageBitmap()
                            }
                            Image(
                                bitmap = snapshotImage,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.FillBounds
                            )
                        }
                        // Draw the route line in the SAME coordinate space this
                        // Canvas actually occupies on screen (size.width/height —
                        // the Compose layout size), NOT the raw pixel dimensions
                        // of the snapshot bitmap. The Image above already stretches
                        // the bitmap to fill this exact container via
                        // ContentScale.FillBounds, so drawing against size.width/
                        // height here is what keeps the two aligned. Using the
                        // bitmap's own width/height instead (as before) put the
                        // route line in a different coordinate space than what
                        // FillBounds actually renders on screen, so the line ended
                        // up misaligned or nearly invisible depending on how far
                        // the bitmap's native resolution diverged from the
                        // on-screen size.
                        // Fallback grid color (derived from onSurface, not hardcoded
                        // black): 0x18000000 vanished against the dark theme's
                        // near-black card background. Hoisted out of the Canvas:
                        // MaterialTheme.colorScheme is a composable read and may
                        // not be called inside the DrawScope lambda.
                        val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
                        // drawWithCache: proyeksi jalur + angka grid dihitung
                        // SEKALI per ukuran kartu. Dulu semuanya dikerjakan di
                        // fase draw, jadi setiap frame scroll memproyeksikan
                        // ulang seluruh titik GPS untuk setiap kartu History
                        // yang terlihat — biaya yang sama yang sudah dibuang
                        // dari kartu Explore.
                        Canvas(
                            Modifier
                                .fillMaxSize()
                                .drawWithCache {
                                    val canvasWidth = size.width
                                    val canvasHeight = size.height
                                    val gridSpacing = 40.dp.toPx()
                                    val gridStroke = 0.5.dp.toPx()
                                    val bounds = snapshotResult?.bounds
                                    // Snapshot ready → pakai bounds-nya supaya
                                    // garis menempel di tile; belum ada
                                    // snapshot → pas di tengah kanvas.
                                    val routePath = if (bounds != null) {
                                        MapSnapshotHelper.trackPath(
                                            trackPoints = thumbnail,
                                            bounds = bounds,
                                            widthPx = canvasWidth,
                                            heightPx = canvasHeight
                                        )
                                    } else {
                                        fitPathInCenter(thumbnail, canvasWidth, canvasHeight)
                                    }
                                    onDrawBehind {
                                        // Fallback grid if no snapshot
                                        if (snapshotResult == null) {
                                            var gx = 0f
                                            while (gx <= canvasWidth) {
                                                drawLine(gridColor, Offset(gx, 0f), Offset(gx, canvasHeight), strokeWidth = gridStroke)
                                                gx += gridSpacing
                                            }
                                            var gy = 0f
                                            while (gy <= canvasHeight) {
                                                drawLine(gridColor, Offset(0f, gy), Offset(canvasWidth, gy), strokeWidth = gridStroke)
                                                gy += gridSpacing
                                            }
                                        }
                                        routePath?.let {
                                            drawRouteTrace(path = it, progress = routeProgress.value)
                                        }
                                    }
                                }
                        ) { }
                    }
                }
            }

            // Action row: two share targets, evenly spread across the full
            // width like a feed footer (reference-app anatomy) instead of two
            // small icons huddled in the middle of an otherwise empty bar.
            // Baris aksi ikon 40dp rata kanan, pola yang sama dengan kartu
            // feed Jelajah: ikon tenang, tanpa garis pemisah.
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val shareGpxInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .pressScale(shareGpxInteraction)
                        .clickable(
                            interactionSource = shareGpxInteraction,
                            indication = null,
                            onClick = onShareGpx
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.bagikan_gpx),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val shareCardInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .pressScale(shareCardInteraction)
                        .clickable(
                            interactionSource = shareCardInteraction,
                            indication = null,
                            onClick = onShare
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Image,
                        contentDescription = stringResource(R.string.share_card_cd),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Reference-app stat block: small quiet label on top, numbers much larger
 *  and heavier below. The previous 14sp/16sp pair made every number read like
 *  body copy, so a card had no focal point — the eye landed on the title and
 *  stopped. A 17sp bold number over a 12sp caption is the whole trick. */
@Composable
private fun StatColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier, horizontalAlignment = Alignment.Start) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            value,
            style = NyasarStatValue,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Jalur rute tanpa bounds snapshot: dipaskan ke tengah kanvas, 80% dari
 *  sisi terpendek. Dipisah dari DrawScope supaya bisa di-cache per ukuran
 *  (lihat drawWithCache di ActivityCard). */
private fun fitPathInCenter(
    points: List<Pair<Double, Double>>,
    canvasWidth: Float,
    canvasHeight: Float
): Path? {
    if (points.size < 2) return null
    val lons = points.map { it.first }
    val lats = points.map { it.second }
    val minLon = lons.min(); val maxLon = lons.max()
    val minLat = lats.min(); val maxLat = lats.max()
    val lonSpan = (maxLon - minLon).takeIf { it > 0.0 } ?: 1.0
    val latSpan = (maxLat - minLat).takeIf { it > 0.0 } ?: 1.0
    val cosLat = cos(Math.toRadians((minLat + maxLat) / 2.0)).toFloat()
    val lonDegWidth = (lonSpan * cosLat).toFloat()
    val latDegHeight = latSpan.toFloat()
    val maxDimen = maxOf(lonDegWidth, latDegHeight)
    val targetSize = min(canvasWidth, canvasHeight) * 0.8f
    val scale = if (maxDimen > 0f) targetSize / maxDimen else 1f
    val routeWidth = lonDegWidth * scale
    val routeHeight = latDegHeight * scale
    val offsetX = (canvasWidth - routeWidth) / 2f
    val offsetY = (canvasHeight - routeHeight) / 2f
    val path = Path()
    points.forEachIndexed { index, (lon, lat) ->
        val x = offsetX + ((lon - minLon).toFloat() * cosLat) * scale
        val y = offsetY + routeHeight - ((lat - minLat).toFloat() * scale)
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    return path
}

private fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%dh %02dm".format(h, m) else "%dm %02ds".format(m, s)
}

private fun formatDate(epochMs: Long, locale: Locale): String =
    SimpleDateFormat("d MMM yyyy, HH:mm", locale).format(Date(epochMs))
