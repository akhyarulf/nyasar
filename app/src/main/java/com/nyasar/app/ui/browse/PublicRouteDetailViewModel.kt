package com.nyasar.app.ui.browse

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nyasar.app.R
import com.nyasar.app.data.repository.RouteRepository
import com.nyasar.app.data.settings.SettingsRepository
import com.nyasar.app.data.supabase.BrowseRepository
import com.nyasar.app.data.supabase.CloudSyncSignals
import com.nyasar.app.data.supabase.SharedSocialState
import com.nyasar.app.data.supabase.SocialRepository
import com.nyasar.app.data.supabase.SupabaseClientProvider
import io.github.jan.supabase.gotrue.auth
import com.nyasar.app.gpx.GpxParser
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.map.TileProvider
import com.nyasar.app.map.providers.TileProviderFactory
import com.nyasar.app.navigation.ElevationStats
import com.nyasar.app.ui.components.ElevationPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why the detail's elevation chart could not be built. Each case needs a
 *  different action from the user (retry / network / nothing to show), so they
 *  are distinguished instead of collapsing into one generic "unavailable". */
enum class ElevationUnavailableReason {
    /** Storage object missing, unreadable, or the GPX failed to parse. */
    NO_FILE,
    /** Download timed out / connection problem — retrying can help. */
    NETWORK,
    /** File parsed fine but carries no <ele> samples (lat/lon-only GPX). */
    NO_ELEVATION
}

/**
 * ViewModel for a single PUBLIC route's detail screen (Fase 2 slice 2):
 * loads the row + publisher username, decodes track_polyline for the map
 * preview, runs the Download-GPX flow ("full open", Keputusan poin 6) and
 * the Save-to-Library flow (download -> import as a LOCAL RouteEntity ->
 * open Route Preview, from which MULAI NAVIGASI works — navigation needs
 * a real GPX on disk, which the lossy track_polyline can never provide).
 *
 * Sealed states, no boolean flags — same style as BrowseViewModel.
 */
class PublicRouteDetailViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = BrowseRepository()
    private val socialRepository = SocialRepository()
    private val publishRepository = com.nyasar.app.data.supabase.PublishRepository()
    private val routeRepository = RouteRepository(application)
    private val settingsRepository = SettingsRepository(application)

    /** Tile provider for the full-screen interactive map — same persisted
     *  setting every other map screen reads (Home/Recording/RoutePreview). */
    val provider: StateFlow<TileProvider> = settingsRepository.settings
        .map { TileProviderFactory.byId(it.providerId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, TileProviderFactory.default())

    // Basemap + overlay state for the fullscreen map's layer picker (2026-09
    // user request: every other map screen has the BasemapPickerSheet, browse
    // Route Detail's fullscreen map was the last one without it). All flags
    // share the SAME app-wide DataStore keys as RoutePreview/Home — the
    // map picture stays identical across screens, exactly the "one shared
    // DataStore" rule the other screens' comments describe.
    val selectedBasemap: StateFlow<com.nyasar.app.map.BasemapEntry> = settingsRepository.settings
        .map { com.nyasar.app.map.BasemapEntry.fromId(it.basemapId) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.nyasar.app.map.BasemapEntry.LIBERTY_TOPO)

    fun setBasemap(entry: com.nyasar.app.map.BasemapEntry) {
        viewModelScope.launch { settingsRepository.setBasemapId(entry.gpxKey) }
    }

    val activeOverlays: StateFlow<Set<com.nyasar.app.map.OverlayLayer>> = settingsRepository.settings
        .map { prefs ->
            prefs.overlayIds.mapNotNull { id ->
                com.nyasar.app.map.OverlayLayer.entries.firstOrNull { it.id == id }
            }.toSet()
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun toggleOverlay(overlay: com.nyasar.app.map.OverlayLayer) {
        val next = if (overlay in activeOverlays.value) activeOverlays.value - overlay
        else activeOverlays.value + overlay
        viewModelScope.launch { settingsRepository.setOverlayIds(next.map { it.id }.toSet()) }
    }

    val myRoutesOverlayEnabled: StateFlow<Boolean> = settingsRepository.settings
        .map { it.myRoutesOverlayEnabled }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setMyRoutesOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setMyRoutesOverlayEnabled(enabled) }
    }

    /** Route ids accenting in the Jalur-Saya overlay: this fullscreen map's
     *  track belongs to a CLOUD route that has no local id yet, so no line
     *  is accented here (null activeRouteId) — unlike RoutePreview. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val myRouteLines: StateFlow<List<com.nyasar.app.map.MyRouteLine>> =
        myRoutesOverlayEnabled
            .flatMapLatest { enabled ->
                if (enabled) routeRepository.observeOverlayLines(true) else flowOf(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    sealed class State {
        data object Loading : State()
        data class Ready(
            val route: BrowseRepository.RouteDetail,
            val track: List<TrackPoint>,
            /** Pull-to-refresh in flight — content stays visible, the screen
             *  only shows the M3 refresh indicator while true. */
            val isRefreshing: Boolean = false
        ) : State()
        data class Error(val messageRes: Int) : State()
    }

    sealed class DownloadState {
        data object Idle : DownloadState()
        data object InProgress : DownloadState()
        /** GPX XML + suggested file name — the screen writes the cache file
         *  and fires the share intent (same FileProvider path as P3G export). */
        data class Ready(val gpxXml: String, val fileName: String) : DownloadState()
        data class Error(val messageRes: Int) : DownloadState()
    }

    /** Save-to-Library lifecycle: idle -> saving -> Saved(localRouteId) |
     *  Error. [Saved.localRouteId] is consumed once by the screen to
     *  navigate to the route's preview. */
    sealed class SaveState {
        data object Idle : SaveState()
        data object Saving : SaveState()
        data class Saved(val localRouteId: String) : SaveState()
        data class Error(val messageRes: Int) : SaveState()
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Rute yang sudah dicoba diisi gambar WebP-nya selama ViewModel ini hidup
     *  (satu percobaan per rute, jadi refresh tidak memicu render berulang). */
    private val thumbnailHealAttempted = HashSet<String>()

    /** Pemilik membuka rute publik LAMA yang belum punya gambar peta kecil →
     *  gambar sekali di HP ini lalu unggah dengan sesi login pemilik (best-
     *  effort, di latar belakang, tanpa mengganggu tampilan). Rute orang lain,
     *  rute privat, dan rute yang gambarnya sudah ada tidak disentuh. */
    private fun healThumbnailIfOwner(route: BrowseRepository.RouteDetail, track: List<TrackPoint>) {
        if (!route.isPublic) return
        if (!thumbnailHealAttempted.add(route.id)) return
        val client = SupabaseClientProvider.client
        val uid = client.auth.currentUserOrNull()?.id
        if (uid == null || uid != route.userId) return
        val appContext = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            com.nyasar.app.data.supabase.RouteThumbnails.healMissing(
                client = client,
                context = appContext,
                routeId = route.id,
                userId = uid,
                track = track
            )
        }
    }

    private val _download = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val download: StateFlow<DownloadState> = _download.asStateFlow()

    private val _save = MutableStateFlow<SaveState>(SaveState.Idle)
    val save: StateFlow<SaveState> = _save.asStateFlow()

    /** Local library id of this cloud route, or null when it was never
     *  saved. Saves are idempotent (the import id is derived from the cloud
     *  row), so a second save can never create a duplicate copy — the screen
     *  uses this to swap "Save & navigate" for "Open route". */
    private val _libraryRouteId = MutableStateFlow<String?>(null)
    val libraryRouteId: StateFlow<String?> = _libraryRouteId.asStateFlow()

    /** Deterministic local id for a cloud route — same prefix the import
     *  uses, so "is it saved?" is a single primary-key lookup. */
    private fun libraryIdFor(routeId: String) = "public-$routeId"

    fun resolveLibrary(routeId: String) {
        viewModelScope.launch {
            _libraryRouteId.value = routeRepository.findRoute(libraryIdFor(routeId))?.id
        }
    }

    /** Elevation-profile lifecycle for the detail chart (Strava-style
     *  "Elevation" section). track_polyline is LOSSY — lat/lon only, no
     *  elevation — so the honest source is the ORIGINAL GPX: downloaded
     *  once, parsed, converted via the same [ElevationStats] the activity
     *  detail chart uses. Any failure (no file, corrupt, no ele tags) is
     *  [Unavailable] and the section simply doesn't render — the screen
     *  never shows a broken/empty chart. */
    sealed class ElevationState {
        data object Idle : ElevationState()
        data object Loading : ElevationState()
        data class Ready(val profile: List<ElevationPoint>) : ElevationState()
        data class Unavailable(val reason: ElevationUnavailableReason) : ElevationState()
    }

    private val _elevation = MutableStateFlow<ElevationState>(ElevationState.Idle)
    val elevation: StateFlow<ElevationState> = _elevation.asStateFlow()

    /** Signed-in user liked this route (filled heart on the action row). */
    private val _liked = MutableStateFlow(false)
    val liked = _liked.asStateFlow()

    /** Like toggle in flight (button disabled). */
    private val _likePending = MutableStateFlow(false)
    val likePending = _likePending.asStateFlow()

    /** Signed-in user bookmarked this route (saved_routes — private
     *  Wikiloc-style list, separate from the public like). */
    private val _saved = MutableStateFlow(false)
    val saved = _saved.asStateFlow()

    /** Save toggle in flight (button disabled). */
    private val _savePending = MutableStateFlow(false)
    val savePending = _savePending.asStateFlow()

    /** Visibility toggle in flight (owner's Public⇄Private switch disabled
     *  while the file moves buckets). */
    private val _visibilityPending = MutableStateFlow(false)
    val visibilityPending = _visibilityPending.asStateFlow()

    /**
     * Owner-only: flip this route Everyone⇄Only-you. Optimistic on the row's
     * `isPublic`; the repository result (which reflects the ordered
     * file-move-then-row-flip dance and its failure modes) settles it
     * authoritatively. Only reachable from the owner's own detail — anon and
     * non-owner callers are ignored (the switch isn't even rendered). */
    fun setVisibility(route: BrowseRepository.RouteDetail, isPublic: Boolean) {
        val myId = SupabaseClientProvider.client.auth.currentUserOrNull()?.id ?: return
        if (route.userId != myId) return
        if (_visibilityPending.value) return
        if (route.isPublic == isPublic) return
        _visibilityPending.value = true
        // Optimistic
        _state.value = when (val s = _state.value) {
            is State.Ready -> s.copy(route = s.route.copy(isPublic = isPublic))
            else -> s
        }
        viewModelScope.launch {
            val settled = publishRepository.setRouteVisibility(
                SupabaseClientProvider.client, route.id, isPublic
            )
            _state.value = when (val s = _state.value) {
                is State.Ready -> s.copy(route = s.route.copy(isPublic = settled))
                else -> s
            }
            _visibilityPending.value = false
            // Baru dijadikan publik: rute lama belum punya gambar peta kecil.
            if (settled && isPublic) {
                (_state.value as? State.Ready)?.let { s ->
                    healThumbnailIfOwner(s.route, s.track)
                }
            }
        }
    }

    /** Comments thread + post lifecycle for the detail section. */
    sealed class CommentsState {
        data object Loading : CommentsState()
        data class Ready(
            val comments: List<SocialRepository.CommentRow>,
            /** True while the post request is in flight. */
            val posting: Boolean = false
        ) : CommentsState()
        data class Error(val messageRes: Int) : CommentsState()
    }

    private val _comments = MutableStateFlow<CommentsState>(CommentsState.Loading)
    val comments = _comments.asStateFlow()

    /** Likes are only toggled when signed in; the screen routes anonymous
     *  taps to auth. Server count is authoritative on response. */
    fun toggleLike(route: BrowseRepository.RouteDetail) {
        if (!SupabaseClientProvider.isConfigured) return
        if (_likePending.value) return
        val wasLiked = _liked.value
        _liked.value = !wasLiked
        _state.value = (_state.value as? State.Ready)?.let { s ->
            s.copy(route = s.route.copy(likesCount = (s.route.likesCount + if (wasLiked) -1 else 1).coerceAtLeast(0)))
        } ?: _state.value
        _likePending.value = true
        viewModelScope.launch {
            when (val outcome = socialRepository.toggleLike(SupabaseClientProvider.client, route.id)) {
                is SocialRepository.ToggleOutcome.Success -> {
                    _liked.value = outcome.liked
                    SharedSocialState.onLikedToggled(route.id, outcome.liked)
                    _state.value = (_state.value as? State.Ready)?.let { s ->
                        s.copy(route = s.route.copy(likesCount = outcome.likesCount))
                    } ?: _state.value
                }
                is SocialRepository.ToggleOutcome.Failure -> {
                    _liked.value = wasLiked
                    _state.value = (_state.value as? State.Ready)?.let { s ->
                        s.copy(route = s.route.copy(likesCount = route.likesCount))
                    } ?: _state.value
                }
            }
            _likePending.value = false
        }
    }

    /** Load liked/saved-state + comments once the route row is on screen.
     *  Reads the PROCESS-WIDE [SharedSocialState] first (a Browse/Saved
     *  toggle is already reflected), then refines with this route's
     *  authoritative fetch — cheap and always current. */
    fun loadSocial(routeId: String) {
        _liked.value = routeId in SharedSocialState.likedIds.value
        _saved.value = routeId in SharedSocialState.savedIds.value
        resolveLibrary(routeId)
        if (!SupabaseClientProvider.isConfigured) return
        // AUTO-REFRESH (realtime requirement): a like/unlike by ANOTHER user
        // (likes_count arrives via the routes UPDATE event), a new comment
        // from someone else, or the app returning from background — each
        // silently re-reads this route's counters + comment thread. collect
        // is idempotent-guarded: loadSocial can be called repeatedly
        // (screen re-entry) without stacking duplicate collectors because
        // each call launches on this VM's scope and the VM dies with the
        // screen — but re-entry on the SAME VM (back navigation) would
        // stack, so guard with a flag.
        if (!socialCollectorActive) {
            socialCollectorActive = true
            CloudSyncSignals.start(SupabaseClientProvider.client)
            viewModelScope.launch {
                CloudSyncSignals.events.collect { _ ->
                    if (_state.value is State.Ready) {
                        // refresh() = route row (likes_count/comments_count)
                        // + liked/saved mirror; loadSocialInner = comment
                        // thread. Together they re-render the whole screen.
                        refresh(routeId)
                        loadSocialInner(routeId)
                    }
                }
            }
        }
        loadSocialInner(routeId)
    }

    /** True once the signal collector is launched for this VM's lifetime. */
    private var socialCollectorActive = false

    /** The original fetch-only body of loadSocial (likes/bookmarks + comments). */
    private fun loadSocialInner(routeId: String) {
        viewModelScope.launch {
            val client = SupabaseClientProvider.client
            SharedSocialState.reload(client)
            _liked.value = routeId in SharedSocialState.likedIds.value
            _saved.value = routeId in SharedSocialState.savedIds.value
            when (val outcome = socialRepository.fetchComments(client, routeId)) {
                is SocialRepository.CommentsOutcome.Success ->
                    _comments.value = CommentsState.Ready(outcome.comments)
                is SocialRepository.CommentsOutcome.Failure ->
                    // Non-blocking: the detail's core content is the route,
                    // comments degrade to an empty section with retry via
                    // reopening the screen.
                    _comments.value = CommentsState.Ready(emptyList())
            }
        }
    }

    fun postComment(routeId: String, text: String) {
        val current = _comments.value
        if (current !is CommentsState.Ready || current.posting) return
        if (text.isBlank()) return
        _comments.value = current.copy(posting = true)
        viewModelScope.launch {
            when (val outcome = socialRepository.postComment(SupabaseClientProvider.client, routeId, text)) {
                is SocialRepository.PostOutcome.Success -> {
                    _comments.value = (current.copy(
                        comments = listOf(outcome.comment) + current.comments,
                        posting = false
                    ))
                    // Counter on the route row bumps via the DB trigger; sync UI.
                    _state.value = (_state.value as? State.Ready)?.let { s ->
                        s.copy(route = s.route.copy(commentsCount = s.route.commentsCount + 1))
                    } ?: _state.value
                }
                is SocialRepository.PostOutcome.Failure -> {
                    _comments.value = current.copy(posting = false)
                }
            }
        }
    }

    /** Save (bookmark) toggle on the detail action row: optimistic flip
     *  with rollback — no counter (saved_routes is private). */
    fun toggleSave(routeId: String) {
        if (!SupabaseClientProvider.isConfigured) return
        if (_savePending.value) return
        val wasSaved = _saved.value
        _saved.value = !wasSaved
        _savePending.value = true
        viewModelScope.launch {
            val nowSaved = when (val outcome = socialRepository.toggleSave(SupabaseClientProvider.client, routeId)) {
                is SocialRepository.SaveOutcome.Success -> outcome.saved
                is SocialRepository.SaveOutcome.Failure -> wasSaved // roll back
            }
            _saved.value = nowSaved
            // Write-through: Saved list & Browse cards update in the same frame.
            SharedSocialState.onSavedToggled(routeId, nowSaved)
            _savePending.value = false
        }
    }

    /** Delete the signed-in user's own comment: optimistic removal, restore
     *  on failure. comments_count syncs via the same DB-trigger path as post. */
    fun deleteComment(comment: SocialRepository.CommentRow) {
        val current = _comments.value
        if (current !is CommentsState.Ready) return
        _comments.value = current.copy(comments = current.comments.filterNot { it.id == comment.id })
        viewModelScope.launch {
            when (socialRepository.deleteComment(SupabaseClientProvider.client, comment.id)) {
                is SocialRepository.DeleteCommentOutcome.Success -> {
                    _state.value = (_state.value as? State.Ready)?.let { s ->
                        s.copy(route = s.route.copy(commentsCount = (s.route.commentsCount - 1).coerceAtLeast(0)))
                    } ?: _state.value
                }
                is SocialRepository.DeleteCommentOutcome.Failure -> {
                    // Roll back: re-insert at its original position.
                    val state = _comments.value as? CommentsState.Ready ?: return@launch
                    val without = state.comments.filterNot { it.id == comment.id }
                    val index = current.comments.indexOfFirst { it.id == comment.id }
                    val restored = if (index >= without.size) without + comment
                    else without.subList(0, index) + comment + without.subList(index, without.size)
                    _comments.value = state.copy(comments = restored)
                }
            }
        }
    }

    /** Submit an abuse report (route or comment target). Result delivered
     *  through [onDone] so the dialog can close + toast without the VM
     *  holding UI context. */
    fun submitReport(
        routeId: String? = null,
        commentId: String? = null,
        reason: SocialRepository.ReportReason,
        note: String?,
        onDone: (Boolean) -> Unit
    ) {
        if (!SupabaseClientProvider.isConfigured) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            val ok = when (socialRepository.submitReport(
                client = SupabaseClientProvider.client,
                routeId = routeId,
                commentId = commentId,
                reason = reason.wire,
                note = note
            )) {
                is SocialRepository.ReportOutcome.Success -> true
                is SocialRepository.ReportOutcome.Failure -> false
            }
            onDone(ok)
        }
    }

    /**
     * Download a route's GPX, healing a missing storage object first.
     *
     *  Background: migration 0008's orphan sweep mis-parsed the object name
     *  (storage.foldername() drops the file name, so index [2] was always
     *  NULL) and deleted EVERY GPX file in both buckets. 0009 stops that, but
     *  the rows it already emptied have no file left — the elevation chart and
     *  "Export GPX" then report "the GPX file could not be read" forever.
     *
     *  Only the OWNER can heal this, and only from local data: the original
     *  GPX still exists on their device (the Library file it was imported
     *  from, or the recorded activity), so it is re-exported and re-uploaded
     *  once, then read back. Other people's files have to be restored
     *  server-side; for them this is a plain download.
     */
    private suspend fun fetchGpx(route: BrowseRepository.RouteDetail): BrowseRepository.GpxOutcome {
        val client = SupabaseClientProvider.client
        val first = repository.downloadGpx(client, route)
        if (first !is BrowseRepository.GpxOutcome.Failure ||
            first.error != BrowseRepository.BrowseError.NO_GPX_FILE
        ) {
            return first
        }
        if (!healMissingGpx(route)) return first
        return repository.downloadGpx(client, route)
    }

    /** Re-upload this route's GPX from local data when the owner is looking at
     *  it and Storage no longer has the object. Runs at most once per load;
     *  any failure just falls through to the normal "could not be read"
     *  message. */
    private suspend fun healMissingGpx(route: BrowseRepository.RouteDetail): Boolean {
        return try {
            val client = SupabaseClientProvider.client
            val uid = client.auth.currentUserOrNull()?.id ?: return false
            if (uid != route.userId) return false
            val xml = withContext(Dispatchers.IO) { localGpxXml(route) } ?: return false
            val restored = publishRepository.reuploadGpx(
                client = client,
                routeId = route.id,
                userId = uid,
                isPublic = route.isPublic,
                gpxXml = xml
            )
            Log.i(TAG, "healMissingGpx(${route.id}): restored=$restored")
            restored
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "healMissingGpx(${route.id}) failed", e)
            false
        }
    }

    /** The original GPX bytes rebuildable on THIS device for a published row:
     *  a Library route's imported file, or a re-export of the recorded
     *  activity. Null when neither exists (published on another phone). */
    private suspend fun localGpxXml(route: BrowseRepository.RouteDetail): ByteArray? {
        route.sourceRouteId?.let { id ->
            routeRepository.getRoute(id)?.let { entity ->
                val file = java.io.File(entity.localGpxFilePath)
                if (file.exists()) return file.readBytes()
            }
        }
        route.sourceActivityId?.let { id ->
            val db = com.nyasar.app.data.db.AppDatabase.get(getApplication<Application>())
            val activity = db.activityDao().getById(id) ?: return@let
            val points = db.activityDao().getPoints(id)
            if (points.isEmpty()) return@let
            val waypoints = db.waypointDao().getForActivity(id)
            val file = com.nyasar.app.gpx.GpxExporter.exportActivity(
                getApplication<Application>(), activity, points, waypoints
            )
            try {
                return file.readBytes()
            } finally {
                file.delete()
            }
        }
        return null
    }

    /** Fired once from the Ready screen — NOT inside load(), so the detail
     *  renders immediately and the chart streams in when the GPX arrives
     *  (same progressive pattern as the browse cards' tile previews). */
    fun loadElevation(route: BrowseRepository.RouteDetail) {
        if (_elevation.value is ElevationState.Loading) return
        viewModelScope.launch {
            _elevation.value = ElevationState.Loading
            _elevation.value = withContext(Dispatchers.IO) {
                try {
                    when (val outcome = fetchGpx(route)) {
                        is BrowseRepository.GpxOutcome.Success -> {
                            val points = GpxParser()
                                .parse(outcome.gpxXml.byteInputStream(), route.name)
                                .allTrackPoints
                            val profile = ElevationStats.toElevationProfile(points)
                            if (profile.size >= 2) {
                                ElevationState.Ready(profile)
                            } else {
                                // Parsed, but no usable elevation samples — a
                                // lat/lon-only GPX, NOT a broken file.
                                Log.w(
                                    TAG,
                                    "elevation: ${points.size} track points, ${profile.size} with elevation"
                                )
                                ElevationState.Unavailable(ElevationUnavailableReason.NO_ELEVATION)
                            }
                        }
                        is BrowseRepository.GpxOutcome.Failure -> {
                            Log.w(TAG, "elevation: gpx download failed (${outcome.error})")
                            ElevationState.Unavailable(
                                if (outcome.error == BrowseRepository.BrowseError.NETWORK) {
                                    ElevationUnavailableReason.NETWORK
                                } else {
                                    ElevationUnavailableReason.NO_FILE
                                }
                            )
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "elevation profile failed", e)
                    ElevationState.Unavailable(ElevationUnavailableReason.NO_FILE)
                }
            }
        }
    }

    private companion object {
        const val TAG = "PublicRouteDetailVM"
    }

    fun load(routeId: String) {
        viewModelScope.launch {
            _state.value = State.Loading
            if (!SupabaseClientProvider.isConfigured) {
                _state.value = State.Error(R.string.browse_error_not_configured)
                return@launch
            }
            when (val outcome = repository.detail(SupabaseClientProvider.client, routeId)) {
                is BrowseRepository.DetailOutcome.Success -> {
                    val track = BrowseRepository.decodeTrack(outcome.route.trackPolyline)
                    _state.value = State.Ready(
                        route = outcome.route,
                        track = track
                    )
                    healThumbnailIfOwner(outcome.route, track)
                }
                is BrowseRepository.DetailOutcome.Failure -> {
                    _state.value = State.Error(errorResFor(outcome.error))
                }
            }
        }
    }

    /**
     * Pull-to-refresh: re-fetch the route + social state WITHOUT dropping
     * the current content (no Loading swap — the screen's refresh indicator
     * is driven by [State.Ready.isRefreshing]). Also re-syncs the process-
     * wide SharedSocialState so like/save flags settle to server truth in
     * the same pass. Failure keeps the visible list and just stops the
     * indicator — a transient network hiccup must never blank a loaded
     * detail.
     */
    fun refresh(routeId: String) {
        if (!SupabaseClientProvider.isConfigured) return
        val current = _state.value as? State.Ready ?: return
        if (current.isRefreshing) return
        _state.value = current.copy(isRefreshing = true)
        viewModelScope.launch {
            val client = SupabaseClientProvider.client
            when (val outcome = repository.detail(client, routeId)) {
                is BrowseRepository.DetailOutcome.Success -> {
                    val track = BrowseRepository.decodeTrack(outcome.route.trackPolyline)
                    _state.value = State.Ready(
                        route = outcome.route,
                        track = track,
                        isRefreshing = false
                    )
                    healThumbnailIfOwner(outcome.route, track)
                }
                is BrowseRepository.DetailOutcome.Failure -> {
                    (_state.value as? State.Ready)?.let { s ->
                        _state.value = s.copy(isRefreshing = false)
                    }
                }
            }
            SharedSocialState.reload(client)
            _liked.value = routeId in SharedSocialState.likedIds.value
            _saved.value = routeId in SharedSocialState.savedIds.value
        }
    }

    fun downloadGpx(route: BrowseRepository.RouteDetail) {
        if (_download.value is DownloadState.InProgress) return
        viewModelScope.launch {
            _download.value = DownloadState.InProgress
            when (val outcome = fetchGpx(route)) {
                is BrowseRepository.GpxOutcome.Success ->
                    _download.value = DownloadState.Ready(outcome.gpxXml, outcome.fileName)
                is BrowseRepository.GpxOutcome.Failure ->
                    _download.value = DownloadState.Error(errorResFor(outcome.error))
            }
        }
    }

    fun downloadConsumed() {
        _download.value = DownloadState.Idle
    }

    /**
     * Save-to-Library: fetch + decompress the ORIGINAL GPX, import it as a
     * local RouteEntity (same path as a manual GPX import), and report the
     * new local route id. The lossy track_polyline is never used here —
     * saving must yield a route that can actually be navigated offline.
     */
    fun saveToLibrary(route: BrowseRepository.RouteDetail) {
        if (_save.value is SaveState.Saving) return
        viewModelScope.launch {
            _save.value = SaveState.Saving
            when (val outcome = fetchGpx(route)) {
                is BrowseRepository.GpxOutcome.Success -> {
                    _save.value = try {
                        val entity = routeRepository.importFromGpxXml(
                            xml = outcome.gpxXml,
                            displayName = route.name,
                            // Idempotent: re-saving the same cloud route
                            // returns the existing library row instead of
                            // importing a second copy.
                            preferredId = libraryIdFor(route.id)
                        )
                        _libraryRouteId.value = entity.id
                        // Konsep backup tanpa tombol: rute tersimpan ke library
                        // langsung di-upsert ke backup pribadi.
                        com.nyasar.app.backup.BackupManager.scheduleRouteBackup(
                            getApplication(), entity.id
                        )
                        SaveState.Saved(entity.id)
                    } catch (e: Exception) {
                        android.util.Log.e("PublicRouteDetailVM", "saveToLibrary import failed", e)
                        SaveState.Error(R.string.browse_save_failed)
                    }
                }
                is BrowseRepository.GpxOutcome.Failure ->
                    _save.value = SaveState.Error(errorResFor(outcome.error))
            }
        }
    }

    fun saveConsumed() {
        _save.value = SaveState.Idle
    }

    private fun errorResFor(error: BrowseRepository.BrowseError): Int = when (error) {
        BrowseRepository.BrowseError.NOT_CONFIGURED -> R.string.browse_error_not_configured
        BrowseRepository.BrowseError.NETWORK -> R.string.browse_error_network
        BrowseRepository.BrowseError.NOT_FOUND -> R.string.browse_error_not_found
        BrowseRepository.BrowseError.NO_GPX_FILE -> R.string.browse_error_no_gpx
        BrowseRepository.BrowseError.UNKNOWN -> R.string.browse_error_unknown
    }
}
