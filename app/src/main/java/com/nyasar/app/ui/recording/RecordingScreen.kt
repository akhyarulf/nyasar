package com.nyasar.app.ui.recording

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.GpsNotFixed
import androidx.compose.material.icons.outlined.GpsOff
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.outlined.LocationSearching
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.nyasar.app.map.StyleVariant
import com.nyasar.app.recording.RecordingService
import com.nyasar.app.recording.RecordingStatus
import com.nyasar.app.recording.RecordingUiState
import com.nyasar.app.recording.SportType
import com.nyasar.app.recording.ShareMetric
import com.nyasar.app.ui.components.CameraFollowMode
import com.nyasar.app.ui.components.CompassButton
import com.nyasar.app.ui.components.AnimatedAppear
import com.nyasar.app.ui.components.AnimatedStatText
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.nyasar.app.ui.components.pressScale
import com.nyasar.app.ui.theme.LocalFeedCard
import com.nyasar.app.ui.theme.NyasarMotion
import com.nyasar.app.ui.theme.NyasarRadius
import androidx.compose.ui.res.stringResource
import com.nyasar.app.R
import com.nyasar.app.ui.waypoint.WaypointCrosshairScreen
import android.Manifest
import android.os.Build
import com.nyasar.app.data.settings.SettingsRepository
import com.nyasar.app.ui.components.NyasarMapView
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLng
import kotlin.math.roundToInt

/**
 * P2 gap closed: the map is now the dominant element here too (spec section
 * 3, "SANGAT PENTING: saat recording, map harus menampilkan posisi, heading,
 * dan jejak yang sudah dilewati, digambar realtime") — this used to be a
 * stats-only screen with no map at all.
 *
 * PART 4: shows the picked GPX track (previewTrack, from "Pilih Jalur" or
 * routeId) alongside the live recorded track (state.recordedTrack) and the
 * current GPS position — together, for the whole session (IDLE through
 * PAUSED), not just before recording starts. No off-route detection or
 * warning: the user reads both lines on the map and judges for themselves
 * whether they're near the planned route.
 *
 * routeId is accepted primarily to link the saved activity in the
 * database, but its track (via previewRouteId/previewTrack below) is now
 * also drawn on the map like a Track Picker selection.
 *
 * Provider is exposed by RecordingViewModel from the persisted Settings
 * value (same source Home/RoutePreview read) so the basemap+provider pair —
 * and therefore the shared-map style key — is identical on all 3 map screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingScreen(
    routeId: String? = null,
    /** Sesi backtrack: garis pemandu = jejak aktivitas ini, dibalik. Rute
     *  (routeId) tetap menang kalau user memilih rute di tengah sesi; sesi
     *  tetap direkam seperti sesi lain, jadi tidak ada layar navigasi khusus. */
    backtrackActivityId: String? = null,
    autoStart: Boolean = true,
    viewModel: RecordingViewModel = viewModel(),
    // Recording tanpa rute dulu tidak punya jalan untuk menaruh waypoint,
    // hanya Home. WaypointViewModel yang sama, waypoint berlaku global dan
    // tidak terikat rute/aktivitas mana pun.
    waypointViewModel: com.nyasar.app.ui.waypoint.WaypointViewModel = viewModel(),
    onExit: () -> Unit,
    // Only shown before the user taps Play (RecordingStatus.IDLE) — see
    // RecordingControls below. Once recording has actually started there's
    // no sensible "add a route" action anymore (the session is already
    // running route-less or with the route it started with), so this is
    // never shown mid-recording.
    onAddRoute: () -> Unit = {},
    // PART 3: return path for a track picked via "Pilih Jalur" — set by
    // MainActivity when TrackAndMapsScreen (in pick mode) pops back with a
    // selection, same MainActivity-hoisted-state pattern already used for
    // pendingImportUri/pendingFocusBounds elsewhere in this codebase, not
    // a new mechanism.
    pendingSelectedRouteId: String? = null,
    onSelectedRouteConsumed: () -> Unit = {},
    // PART 3 bottom-bar-overlap fix: reports true exactly while the bottom
    // tab bar must stay hidden (RECORDING, PAUSED, or the Summary overlay)
    // so MainActivity can suppress it without this screen needing any
    // knowledge of the bar itself.
    onRecordingActiveChanged: (Boolean) -> Unit = {},
    // v0.9.3 poin 5: CTA dari banner "rute belum tercakup area offline"
    // (IDLE + route terpasang + titik awal di luar area lengkap) — menuju
    // daftar area offline untuk mengunduh sebelum mulai merekam.
    onOpenOfflineMaps: () -> Unit = {},
    // Baris "Pengaturan" di panel opsi sheet kontrol — rute Settings yang
    // sama dengan layar lain (bukan sheet baru di dalam layar ini).
    onOpenSettings: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsState()
    val recoveryCandidate by viewModel.recoveryCandidate.collectAsState()
    val recoveryInProgress by viewModel.recoveryInProgress.collectAsState()
    var recoveryChecked by remember { mutableStateOf(false) }
    // PART 3.5 QA fix — see the LaunchedEffect below for the bug this
    // guards against. Consumed exactly once per screen visit, same
    // "boolean flips true and never back" shape as `recoveryChecked` right
    // above it.
    var autoStartConsumed by remember { mutableStateOf(false) }

    // POST_NOTIFICATIONS explainer (API 33+), own first-time-relevant-moment
    // onboarding when the user is about to record. Audit
    // showed notifications in this app serve exactly ONE purpose: the
    // RecordingService foreground notification ("Recording aktif" + live
    // distance, channel "Recording", IMPORTANCE_LOW) — so the right moment
    // to explain/request is when the user first reaches the Recording
    // screen, not app-open (previously it was piggybacked onto the location
    // dialog's buttons with zero notification context). Persisted via
    // DataStore so it shows once per install; every exit path marks it
    // shown. "Nanti Saja" skips the request entirely — recording itself is
    // unaffected (the service still runs; only the visible progress
    // notification is lost, see RecordingService's updateNotification
    // comments). Requesting here (context: user is about to record) instead
    // of at app-open follows the same "explain why, then ask" pattern as
    // the location onboarding, independently of that dialog's outcome.
    val notifContext = androidx.compose.ui.platform.LocalContext.current
    val settingsRepository = remember { SettingsRepository(notifContext) }
    val settingsForNotif by settingsRepository.settings.collectAsState(initial = null)
    val notifScope = rememberCoroutineScope()
    var showNotifOnboarding by remember { mutableStateOf(false) }
    LaunchedEffect(settingsForNotif, state.status) {
        val s = settingsForNotif ?: return@LaunchedEffect
        // Only raise it while IDLE: the user resuming an already-running
        // session (RECORDING/PAUSED) or staring at the Summary overlay
        // (STOPPED) must not get ambushed by a permission dialog — in those
        // states notifications are already moot for the running session.
        // It still pops the moment they're back on a fresh IDLE screen.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            state.status == RecordingStatus.IDLE &&
            !s.notificationOnboardingShown
        ) showNotifOnboarding = true
    }
    val notifGateArmed = settingsForNotif?.notificationOnboardingShown == false
    // Remembers which routeId the gated start was meant to use (manual Start
    // can pass previewRouteId ?: routeId), so the dialog's own buttons
    // reproduce the exact call the gate intercepted.
    var pendingNotifGateStartRoute by remember { mutableStateOf<String?>(null) }
    // Backtrack: user menutup garis jejak lama (X) sebelum mulai. Sesi yang
    // dimulai setelahnya harus merekam bebas — tanpa garis, dan tanpa alarm
    // menyimpang dari jalur yang sudah dilepas. Reset saat garis dimuat ulang.
    var backtrackGuideCleared by remember { mutableStateOf(false) }
    // ------------------------------------------------------------------
    // Start-flow gate chain: notifikasi -> lokasi -> battery.
    //
    // Same architecture as the original notification gate (BUG FIX
    // "setelah dialog permission notification, langsung otomatis
    // recording"): each gate holds the routeId of the REAL start attempt it
    // intercepted in its own pending*GateStartRoute slot, and a gate's
    // dialog answers only ever continue that held attempt. A dialog raised
    // by a mere screen visit has nothing held — answering it can never
    // start a recording, however the user answers. Gates chain forward:
    // resolving one gate hands the held route to the next, and only the
    // last gate (battery) finally calls viewModel.startRecording(). No two
    // dialogs ever overlap: each gate's dialog is raised from the previous
    // gate's RESULT callback (system popup already gone), never from the
    // button click itself.
    val gateScope = rememberCoroutineScope()
    val gateContext = androidx.compose.ui.platform.LocalContext.current
    var pendingBatteryGateStartRoute by remember { mutableStateOf<String?>(null) }
    var showBatteryOnboarding by remember { mutableStateOf(false) }
    // Battery SAVER gate — beda dari gate pengecualian optimasi di atas:
    // mode hemat daya adalah toggle milik user yang membuat Android menahan
    // pembaruan lokasi, jadi percobaan mulai ditahan dulu di sini.
    var pendingBatterySaverStartRoute by remember { mutableStateOf<String?>(null) }
    var showBatterySaverDialog by remember { mutableStateOf(false) }
    // Status live mode hemat daya — dipakai banner selama sesi berjalan.
    // Dibaca ulang saat broadcast sistem masuk, bukan polling.
    var batterySaverActive by remember { mutableStateOf(false) }

    DisposableEffect(gateContext) {
        batterySaverActive =
            gateContext.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
                batterySaverActive =
                    gateContext.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
            }
        }
        // Broadcast sistem (bukan dari app lain): RECEIVER_NOT_EXPORTED is
        // the correct choice on API 33+, and ContextCompat keeps it working
        // below that without a version branch here.
        androidx.core.content.ContextCompat.registerReceiver(
            gateContext,
            receiver,
            android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { runCatching { gateContext.unregisterReceiver(receiver) } }
    }
    var pendingLocationGateStartRoute by remember { mutableStateOf<String?>(null) }
    var showLocationOnboarding by remember { mutableStateOf(false) }
    var showLocationServicesOffDialog by remember { mutableStateOf(false) }
    var showLocationDeniedBanner by remember { mutableStateOf(false) }

    // Background-location gate — ADVISORY, bukan syarat start. Auto-resume
    // setelah reboot butuh ACCESS_BACKGROUND_LOCATION (FGS bertipe location
    // tidak boleh dimulai dari background tanpanya), tapi rekaman sendiri
    // tetap jalan tanpa izin itu. Karena itu gate ini TIDAK pernah membatalkan
    // percobaan start: "Nanti saja" langsung memulai, "Buka pengaturan"
    // membuka halaman yang tepat lalu melanjutkan start dari result callback.
    // Android 11+ tidak punya dialog runtime untuk izin ini, jadi satu-satunya
    // jalur adalah Settings aplikasi (BackgroundLocationPermission).
    var pendingBackgroundGateStartRoute by remember { mutableStateOf<String?>(null) }
    var showBackgroundOnboarding by remember { mutableStateOf(false) }

    fun startHeldRecording(routeId: String?) {
        pendingBackgroundGateStartRoute = null
        viewModel.startRecording(
            routeId,
            if (backtrackGuideCleared) null else backtrackActivityId
        )
    }

    fun advanceToBackgroundLocationGate(startRouteId: String?) {
        val needed = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
            !com.nyasar.app.location.BackgroundLocationPermission.isGranted(gateContext) &&
            settingsForNotif?.backgroundLocationOnboardingShown == false
        if (needed) {
            pendingBackgroundGateStartRoute = startRouteId
            showBackgroundOnboarding = true
        } else {
            startHeldRecording(startRouteId)
        }
    }

    val backgroundLocationSettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        gateScope.launch { settingsRepository.setBackgroundLocationOnboardingShown() }
        pendingBackgroundGateStartRoute?.let { startHeldRecording(it) }
    }

    fun resolveBackgroundOnboarding(openSettings: Boolean) {
        showBackgroundOnboarding = false
        gateScope.launch { settingsRepository.setBackgroundLocationOnboardingShown() }
        if (openSettings) {
            try {
                backgroundLocationSettings.launch(
                    com.nyasar.app.location.BackgroundLocationPermission.settingsIntent(gateContext)
                )
                return // lanjut dari result callback saat activity kembali
            } catch (_: Exception) {
                // Tidak ada halaman Settings yang bisa dibuka: perlakukan
                // seperti skip supaya percobaan start tidak menggantung.
            }
        }
        pendingBackgroundGateStartRoute?.let { startHeldRecording(it) }
    }

    fun advanceToBatteryGate(startRouteId: String?) {
        // Battery-optimization gate (Gap 2) — advisory only: recording works
        // without the exemption, vendor battery savers (MIUI/Samsung/etc.)
        // just make screen-off/background tracking less reliable. One-time
        // DataStore flag keeps the explainer from nagging on every start;
        // the Settings screen row re-opens the same system sheet on demand.
        val pm = gateContext.getSystemService(android.os.PowerManager::class.java)
        val ignoring = pm?.isIgnoringBatteryOptimizations(gateContext.packageName) ?: true
        if (!ignoring && settingsForNotif?.batteryOptimizationOnboardingShown == false) {
            pendingBatteryGateStartRoute = startRouteId
            showBatteryOnboarding = true
        } else {
            // Gate terakhir (advisory): tawarkan izin lokasi sepanjang waktu
            // sekali saja, lalu mulai. Lihat advanceToBackgroundLocationGate.
            advanceToBackgroundLocationGate(startRouteId)
        }
    }

    // Battery SAVER gate — dijalankan SEBELUM gate pengecualian optimasi.
    // Mode hemat daya bukan sekadar "background dibatasi": Android sendiri
    // menahan frekuensi pembaruan lokasi, jadi jejak GPS bisa bolong dan
    // jarak terhitung kurang. Percobaan mulai ditahan, dialog menjelaskan:
    //  - "Buka Pengaturan" -> kembali ke sini dan lanjut (banner di layar
    //    rekam yang mengingatkan kalau mode masih hidup),
    //  - "Batal"/tap luar -> percobaan dibatalkan, tidak ada sesi yang
    //    dimulai diam-diam (kontrak held-attempt yang sama dengan gate lain).
    fun advanceToBatterySaverGate(startRouteId: String?) {
        val saverOn = gateContext.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
        if (saverOn) {
            pendingBatterySaverStartRoute = startRouteId
            showBatterySaverDialog = true
        } else {
            advanceToBatteryGate(startRouteId)
        }
    }

    // Location gate (Gap 1 fix) — startLocationCollection() silently returns
    // without ACCESS_FINE_LOCATION (RecordingService), which used to leave a
    // "RECORDING" session with a ticking timer and a foreground notification
    // but ZERO GPS points. No start attempt proceeds past this gate unless
    // the permission is granted right now.
    //
    // SECOND gate condition ("izin lokasi granted tapi layanan lokasi HP
    // mati, kok masih bisa record?"): permission and the DEVICE's location
    // master switch are independent. With the master switch off, FusedLocation
    // never emits a single fix — same dead session as the permission gap, but
    // invisible to a permission-only check. The gate now requires BOTH; the
    // dialog for the services-off case deep-links to system Settings.
    fun advanceToLocationGate(startRouteId: String?) {
        if (!viewModel.hasLocationPermission()) {
            pendingLocationGateStartRoute = startRouteId
            showLocationOnboarding = true
        } else if (!viewModel.hasLocationServicesEnabled()) {
            pendingLocationGateStartRoute = startRouteId
            showLocationServicesOffDialog = true
        } else {
            advanceToBatterySaverGate(startRouteId)
        }
    }

    fun gateAutoStart(startRouteId: String?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && notifGateArmed) {
            pendingNotifGateStartRoute = startRouteId
            showNotifOnboarding = true
        } else {
            advanceToLocationGate(startRouteId)
        }
    }

    // Battery SAVER settings launcher — pola yang sama dengan sheet
    // pengecualian optimasi di bawah: dinaikkan lewat launcher supaya start
    // yang tertahan dilanjutkan setelah activity kembali foreground (bukan
    // saat sheet sistem masih menutupi). Kalau user kembali dengan mode hemat
    // masih hidup, sesi tetap dilanjutkan: aplikasi hiking tidak boleh
    // memaksa ubah pengaturan sistem untuk bisa mulai — banner di layar rekam
    // yang menjaga state tetap jujur.
    val batterySaverSettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        pendingBatterySaverStartRoute?.let { heldRouteId ->
            pendingBatterySaverStartRoute = null
            advanceToBatteryGate(heldRouteId)
        }
    }
    fun launchBatterySaverSettings(): Boolean {
        // ACTION_BATTERY_SAVER_SETTINGS = halaman toggle hemat daya; fallback
        // ke halaman Settings utama untuk ROM yang mencopot intent itu.
        val intents = listOf(
            android.content.Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS),
            android.content.Intent(android.provider.Settings.ACTION_SETTINGS)
        )
        for (intent in intents) {
            try {
                batterySaverSettings.launch(intent)
                return true
            } catch (_: Exception) { /* try the next intent */ }
        }
        return false
    }
    fun resolveBatterySaver(openSettings: Boolean) {
        showBatterySaverDialog = false
        if (openSettings && launchBatterySaverSettings()) return // lanjut dari result callback
        // Batal (atau tidak ada halaman pengaturan yang bisa dibuka): drop
        // percobaan mulai yang tertahan.
        pendingBatterySaverStartRoute = null
    }

    // Battery-optimization explainer resolution. The system sheet is raised
    // through a StartActivityForResult launcher so the held start continues
    // from its RESULT callback — our activity is foreground again by then,
    // which matters on Android 12+ (a foreground service must not be started
    // while a system sheet fully covers the activity).
    val batteryPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        // Allow or deny both land here; isIgnoringBatteryOptimizations()
        // says which, but recording proceeds either way — the exemption is
        // optional. This is the last gate: continue the held attempt now.
        // Sheet baterai selesai — gate background-location masih tersisa.
        pendingBatteryGateStartRoute?.let { held ->
            pendingBatteryGateStartRoute = null
            advanceToBackgroundLocationGate(held)
        }
    }
    fun launchBatterySheet(): Boolean {
        val packageUri = android.net.Uri.parse("package:${gateContext.packageName}")
        val intents = listOf(
            android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(packageUri),
            // Fallback: some OEM builds strip the direct dialog intent —
            // degrade to the app's system settings page instead of crashing.
            android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(packageUri)
        )
        for (intent in intents) {
            try {
                batteryPermission.launch(intent)
                return true
            } catch (_: Exception) { /* try the next intent */ }
        }
        return false
    }
    fun resolveBatteryOnboarding(allow: Boolean) {
        showBatteryOnboarding = false
        gateScope.launch { settingsRepository.setBatteryOptimizationOnboardingShown() }
        if (allow && launchBatterySheet()) return // continues from the sheet's result callback
        // "Nanti saja" pada gate baterai: lanjut ke gate terakhir, jangan
        // langsung start (kalau tidak, gate background-location terlewat).
        pendingBatteryGateStartRoute?.let { held ->
            pendingBatteryGateStartRoute = null
            advanceToBackgroundLocationGate(held)
        }
    }

    // Location explainer resolution. Grant hands the held attempt to the
    // next gate; skip DROPS it (deliberate — see the denied banner below:
    // this app refuses to run a session that would silently record
    // nothing). A fresh Start tap later re-enters the chain as a new
    // attempt.
    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            // Refresh the IDLE screen's GPS preview dot with the newly
            // granted permission (same call the screen makes on entry).
            showLocationDeniedBanner = false
            viewModel.startLocationUpdatesIfPermitted()
            // Continue the chain ONLY when a real start attempt is held.
            // The denied banner's standalone "Izinkan" path raises this
            // same dialog with nothing held — granting from there must
            // merely clear the banner, never start a recording.
            pendingLocationGateStartRoute?.let { heldRouteId ->
                pendingLocationGateStartRoute = null
                advanceToBatterySaverGate(heldRouteId)
            }
        } else {
            // Denied (or "don't ask again" — the system popup will never
            // re-appear, so a retry loop would dead-end). Drop the held
            // start and surface the persistent banner with a shortcut to
            // system settings; the user grants there and taps Start again.
            showLocationDeniedBanner = true
        }
        pendingLocationGateStartRoute = null
    }
    fun resolveLocationOnboarding(requestPermission: Boolean) {
        showLocationOnboarding = false
        if (requestPermission) {
            locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            pendingLocationGateStartRoute = null
        }
    }

    // Notification gate (existing behavior — see BUG FIX below). Its
    // launcher lives here, after the location gate, because its RESULT
    // callback is what hands the held attempt to advanceToLocationGate —
    // chaining from the button click instead would raise the location
    // dialog while the SYSTEM notification popup is still up (two dialogs
    // overlapping — exactly what the gate chain must never do).
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Denial is non-fatal — recording still runs, just without the
        // progress notification. The gate chain continues here, not while
        // the system popup is up.
        pendingNotifGateStartRoute?.let { interceptedRouteId ->
            pendingNotifGateStartRoute = null
            advanceToLocationGate(interceptedRouteId)
        }
    }
    // BUG FIX ("setelah dialog permission notification, langsung otomatis
    // recording"): the dialog's buttons used to call viewModel.startRecording()
    // unconditionally. The dialog is raised by TWO different triggers — an
    // intercepted start attempt (gateAutoStart above, which records the route
    // in pendingNotifGateStartRoute) and the user's FIRST VISIT to this screen
    // while IDLE (the LaunchedEffect near the top of this function). For the
    // visit trigger there is no start to reproduce, yet the old buttons
    // started one anyway (falling back to `routeId`), so merely answering the
    // explainer — Allow or "Nanti Saja" — kicked off a recording session the
    // user never asked for. Fix (now extended to the whole 3-gate chain):
    // answering the dialog only resolves that gate's decision; recording
    // proceeds ONLY when a real start attempt was intercepted
    // (pending*GateStartRoute != null), replaying the exact call the gate
    // held back.
    fun resolveNotifOnboarding(requestPermission: Boolean) {
        showNotifOnboarding = false
        notifScope.launch { settingsRepository.setNotificationOnboardingShown() }
        if (requestPermission) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            // Chain continues in the launcher's result callback.
        } else {
            pendingNotifGateStartRoute?.let { interceptedRouteId ->
                pendingNotifGateStartRoute = null
                advanceToLocationGate(interceptedRouteId)
            }
        }
    }
    // P3J §6: guards the Stop button — see the AlertDialog near the bottom
    // of this function for why.
    var showStopConfirm by remember { mutableStateOf(false) }

    // v0.9.2 gentle exit reminder: the floating back button and the system
    // back gesture used to leave silently while the service was actually
    // recording — the user could land mid-session on a screen with no live
    // distance. Recording itself keeps running in the background either way
    // (RecordingService owns the session); this dialog is only a reminder,
    // matching the "guard the press, not the action" style of showStopConfirm.
    // IDLE/STOPPED show the same two-button screen exit as before.
    val recordingInProgress = state.status == RecordingStatus.RECORDING ||
        state.status == RecordingStatus.PAUSED
    var showExitConfirm by remember { mutableStateOf(false) }
    BackHandler(enabled = recordingInProgress) { showExitConfirm = true }
    var showNotMovingFromStop by remember { mutableStateOf(false) }
    var showBasemapSheet by remember { mutableStateOf(false) }
    val styleVariant by viewModel.styleVariant.collectAsState()
    val selectedBasemap by viewModel.selectedBasemap.collectAsState()
    val offlineOverlayEnabled by viewModel.offlineOverlayEnabled.collectAsState()
    val offlineAreas by viewModel.offlineAreas.collectAsState()
    // Waymarked Trails overlays — shared persisted state from the ViewModel
    // (same DataStore row Home/RoutePreview read). With one shared MapView,
    // per-screen overlay sets would strip/restore overlays on every switch.
    val activeOverlays by viewModel.activeOverlays.collectAsState()
    // "Jalur Saya" overlay: app-wide persisted switch + reactive lines.
    val myRoutesEnabled by viewModel.myRoutesOverlayEnabled.collectAsState()
    // Data-section toggles (picker sheet) — waypoint pins gate, app-wide.
    val waypointsVisible by viewModel.waypointsVisible.collectAsState()
    val myRouteLines by viewModel.myRouteLines.collectAsState()
    // Provider comes from the ViewModel (persisted setting, same source Home
    // uses) — the old `remember { TileProviderFactory.default() }` pinned
    // MapTiler even after the user changed provider in Settings, and could
    // disagree with Home's provider (which also broke shared-map style-key
    // equality between the two screens).
    val provider by viewModel.provider.collectAsState()
    val userWaypoints by waypointViewModel.waypoints.collectAsState()
    // v7: independent pins + waypoints linked to THIS session's activity
    // (or its route while still IDLE) — other routes'/activities' pins stay
    // out of the recording map. Explicit null checks on purpose: a null
    // member in the session-id set would otherwise make `null in set`
    // match every unlinked id field and leak OTHER routes' pins in.
    val independentWaypoints by waypointViewModel.independentWaypoints.collectAsState()
    val visibleUserWaypoints = buildList {
        addAll(independentWaypoints)
        addAll(userWaypoints.filter { wp ->
            wp.source != com.nyasar.app.data.db.WaypointEntity.SOURCE_GPX && (
                (state.activityId != null && wp.linkedActivityId == state.activityId) ||
                    (routeId != null && wp.linkedRouteId == routeId)
                )
        })
    }.distinctBy { it.id }
    val pendingWaypointTap by waypointViewModel.pendingTap.collectAsState()
    val selectedWaypoint by waypointViewModel.selectedWaypoint.collectAsState()
    val editingWaypoint by waypointViewModel.editingWaypoint.collectAsState()
    val waypointContext by waypointViewModel.context.collectAsState()

    // Part 3: the service can legitimately report STOPPED right after a
    // just-finished session (or a stray leftover from before this screen's
    // current visit) — per the spec, the UI must treat that identically to
    // IDLE (same two buttons, same everything), never show a dead-end
    // "STOPPED" state with nothing to press. This is purely a display-time
    // normalization; state.status itself (and everything derived from it
    // in RecordingViewModel, e.g. the readyForNewSession autostart guard
    // already elsewhere in this file) is untouched.
    val effectiveStatus = if (state.status == RecordingStatus.STOPPED) RecordingStatus.IDLE else state.status

    // --- PART 3: "Pilih Jalur" — a route picked from Track & Peta while
    // still IDLE, previewed on the map before recording starts. Also seeded
    // from the `routeId` parameter (PART 4 fix — arriving here already
    // "attached" to a route, e.g. from Route Preview via Start Activity's
    // "Record Only" option, previously never populated previewTrack at all,
    // so that route's GPX line silently never appeared on this screen even
    // though the activity being recorded was linked to it in the database).
    // Cleared the moment the user returns from the Summary screen (a
    // finished session shouldn't silently carry a stale picked-track into
    // the next one) — never re-seeded from routeId after that, since a
    // fresh IDLE session from here on is genuinely route-less unless the
    // user picks again via "Pilih Jalur".
    var previewRouteId by remember { mutableStateOf(routeId) }
    var previewRouteName by remember { mutableStateOf<String?>(null) }
    var previewTrack by remember { mutableStateOf<List<com.nyasar.app.gpx.model.TrackPoint>>(emptyList()) }
    var showSportFilterSheet by remember { mutableStateOf(false) }
    // v7: full-screen crosshair picker state.
    var showCrosshair by remember { mutableStateOf(false) }
    val pickerContext = androidx.compose.ui.platform.LocalContext.current
    val routeRepository = remember { com.nyasar.app.data.repository.RouteRepository(pickerContext) }

    // v7: waypoint attachment context = the LIVE recording. While IDLE the
    // activity row doesn't exist yet, so the context falls back to the
    // attached route; once recording starts (state.activityId mints) the
    // context switches to activity-linking automatically.
    LaunchedEffect(state.activityId, routeId) {
        waypointViewModel.setContext(
            com.nyasar.app.ui.waypoint.WaypointContext.Recording(
                activityId = state.activityId,
                routeId = routeId
            )
        )
    }

    LaunchedEffect(pendingSelectedRouteId) {
        val picked = pendingSelectedRouteId ?: return@LaunchedEffect
        previewRouteId = picked
        onSelectedRouteConsumed()
    }

    LaunchedEffect(previewRouteId) {
        val id = previewRouteId
        if (id == null) {
            previewRouteName = null
            previewTrack = emptyList()
            return@LaunchedEffect
        }
        val route = routeRepository.getRoute(id) ?: return@LaunchedEffect
        previewRouteName = route.name
        previewTrack = try {
            routeRepository.loadDocument(route).allTrackPoints
        } catch (e: Exception) {
            emptyList()
        }
    }

    // Backtrack: garis pemandu dari jejak aktivitas lama, dibalik — titik awal
    // aktivitas lama jadi tujuan, titik akhirnya jadi start. Sesi ini tetap
    // sesi rekam biasa (lihat backtrackActivityId), jadi tidak ada layar
    // navigasi terpisah: peta, kartu statistik, dan tombol Start sama persis
    // dengan navigasi dari Library/Explore. Kurang dari 2 titik bukan jalur,
    // jadi jangan menggambar garis dari satu titik GPS.
    LaunchedEffect(backtrackActivityId) {
        val id = backtrackActivityId ?: return@LaunchedEffect
        val points = try {
            com.nyasar.app.data.db.AppDatabase.get(pickerContext).activityDao().getPoints(id)
        } catch (e: Exception) {
            emptyList()
        }
        if (points.size < 2) return@LaunchedEffect
        backtrackGuideCleared = false
        previewRouteName = pickerContext.getString(R.string.backtrack_active_label)
        previewTrack = points
            .map { com.nyasar.app.gpx.model.TrackPoint(it.lat, it.lon, it.elevationM, it.timestampMs) }
            .reversed()
    }

    // --- PART 3: Summary screen, shown after Stop is confirmed instead of
    // exiting immediately. Snapshotted once (not read live from `state`)
    // so it stays stable on screen even if the service moves on / resets
    // for a future session while the user is still looking at it.
    var stopRequested by remember { mutableStateOf(false) }
    var summarySnapshot by remember { mutableStateOf<RecordingUiState?>(null) }
    // Live state captured the moment the user confirms Stop. The service's
    // final STOPPED emission zeroes stats and nulls activityId (see
    // publishState), so the review form must be built from THIS pre-stop
    // snapshot — otherwise Save renamed nothing and Discard deleted
    // nothing (silent no-ops against a null id).
    var pendingStopSnapshot by remember { mutableStateOf<RecordingUiState?>(null) }

    LaunchedEffect(stopRequested, state.status) {
        if (stopRequested && state.status == RecordingStatus.STOPPED) {
            // Prefer the pre-stop snapshot: the STOPPED emission here has
            // already zeroed stats and nulled activityId (publishState),
            // which used to leave the review form with a null activity id.
            val snap = pendingStopSnapshot?.takeIf { it.activityId != null } ?: state
            summarySnapshot = snap
            pendingStopSnapshot = null
            stopRequested = false
        }
    }

    LaunchedEffect(effectiveStatus, summarySnapshot) {
        onRecordingActiveChanged(
            effectiveStatus == RecordingStatus.RECORDING ||
                effectiveStatus == RecordingStatus.PAUSED ||
                summarySnapshot != null
        )
    }

    // Settings > Recording > "keep screen awake" (spec) — a real device
    // effect, not a stored-but-unused flag: keeps the screen on for as long
    // as this composable is on screen while recording is actually active.
    // Reuses the `settingsRepository` created for the POST_NOTIFICATIONS
    // explainer above — same SettingsRepository singleton-per-context over
    // the same DataStore file; a second declaration here is a Kotlin
    // "Conflicting declarations" compile error, not a separate instance.
    // Each `.map {}` is hoisted into `remember`: calling a Flow operator
    // directly in composition allocates a new Flow on every recomposition
    // (lint: FlowOperatorInvokedInComposition). Same shape as
    // rememberDefaultPublishVisibility().
    val keepScreenOnFlow = remember(settingsRepository) {
        settingsRepository.settings.map { it.keepScreenOnWhileRecording }
    }
    val keepScreenOn by keepScreenOnFlow.collectAsState(initial = true)
    val speedUnitFlow = remember(settingsRepository) {
        settingsRepository.settings.map { it.speedUnit }
    }
    val speedUnit by speedUnitFlow.collectAsState(initial = "kmh")
    // Recording options sheet (gear, top-end): the three switches that change
    // what happens DURING a session, reachable from the map instead of only
    // from Settings. Same DataStore flow, so flipping one here is the same
    // write the Settings screen performs.
    val autoPauseFlow = remember(settingsRepository) {
        settingsRepository.settings.map { it.autoPauseEnabled }
    }
    val autoPauseEnabled by autoPauseFlow.collectAsState(initial = true)
    // Opt-in: `initial = false` matches SettingsRepository's own default, so
    // the first frame before DataStore emits can never flash a hint the user
    // has not asked for.
    val offRouteAlertsFlow = remember(settingsRepository) {
        settingsRepository.settings.map { it.offRouteAlertsEnabled }
    }
    val offRouteAlertsEnabled by offRouteAlertsFlow.collectAsState(initial = false)
    val optionsScope = rememberCoroutineScope()
    // Panel opsi sesi (jeda otomatis, layar nyala, peringatan menyimpang,
    // Pengaturan) dibuka DI DALAM sheet kontrol, bukan sheet modal terpisah.
    // Handle sheet dan ikon gear di atas peta sama-sama men-toggle state ini:
    // dua jalan masuk, satu permukaan — pola yang sama dengan aplikasi
    // referensi, dan peta tidak lagi tertutup modal hanya untuk ganti satu
    // switch.
    // rememberSaveable: baris "Pengaturan" di panel ini MENINGGALKAN layar.
    // Tanpa ini, user kembali dari Settings dan mendapati panel yang baru ia
    // pakai sudah tertutup lagi.
    var controlsExpanded by rememberSaveable { mutableStateOf(false) }
    val panelHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    // Satu jalur untuk handle sheet DAN ikon gear: keduanya memanggil ini,
    // jadi isyarat getar dan hasilnya tidak mungkin berbeda.
    fun setPanelExpanded(open: Boolean) {
        if (controlsExpanded == open) return
        controlsExpanded = open
        panelHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }
    // Didaftarkan SETELAH BackHandler(recordingInProgress) di atas supaya back
    // menutup panel opsi dulu — satu langkah mundur yang wajar untuk lapisan
    // yang baru dibuka — baru setelah itu berfungsi seperti biasa.
    BackHandler(enabled = controlsExpanded) { setPanelExpanded(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(keepScreenOn, state.status) {
        val shouldKeepOn = keepScreenOn && state.status != RecordingStatus.STOPPED
        view.keepScreenOn = shouldKeepOn
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(Unit) {
        viewModel.checkForRecovery()
        recoveryChecked = true
    }

    // Izin lokasi diminta lewat gate start di layar ini (pola Strava); ini
    // hanya memulai pratinjau GPS pra-rekam begitu izin benar-benar ada.
    LaunchedEffect(Unit) {
        viewModel.startLocationUpdatesIfPermitted()
    }

    LaunchedEffect(recoveryChecked, recoveryCandidate, recoveryInProgress, state.status) {
        // Part 2 fix (BUG #2/#15 "Stop -> Start membuat session baru"): the
        // guard used to require state.status == IDLE specifically, which
        // meant a STOPPED status still lingering in this ViewModel's
        // observed state (e.g. this screen re-entered before the previous
        // RecordingService instance's onServiceDisconnected/rebind had
        // fully cycled — see RecordingServiceConnection's autoCreate
        // binding) would silently prevent autoStart from ever firing again,
        // stranding the screen showing a stale "SELESAI" status forever.
        // engine.start() at the service level now always begins a fresh
        // RecordingEngine() instance regardless of the previous session's
        // final status (see RecordingService.handleStart()), so it's safe
        // to also treat STOPPED here as "ready for a new session" — a
        // STOPPED status can only mean the previous session already fully
        // completed and persisted, never an in-progress one.
        //
        // PART 3.5 QA fix: this effect is keyed on `state.status`, which
        // also flips to STOPPED the moment the user's OWN "Selesaikan" on
        // *this* screen visit completes — without the autoStartConsumed
        // guard below, that re-satisfied readyForNewSession + autoStart
        // and silently called startRecording() again the instant Stop
        // finished, *while the Summary overlay was still showing*, with no
        // user action at all. That's a session starting behind the user's
        // back between STATE 4 (Summary) and STATE 1 (Idle) — not merely
        // cosmetic: handleStart()'s RECORDING/PAUSED guard would then
        // silently no-op the user's actual next "Mulai Rekam" tap, since a
        // ghost session would already be RECORDING. autoStart is only ever
        // meant to fire once per screen visit (the original "arrived here
        // already meaning to record" case) — a genuine second recording
        // must come from the user's own tap on RecordingControls' Start
        // button (unaffected by this guard, since that's a separate,
        // direct viewModel.startRecording() call, not this effect).
        val readyForNewSession = state.status == RecordingStatus.IDLE || state.status == RecordingStatus.STOPPED
        if (recoveryChecked && recoveryCandidate == null && !recoveryInProgress && autoStart && !autoStartConsumed && readyForNewSession) {
            autoStartConsumed = true
            gateAutoStart(routeId)
        }
    }

    // Bug fix: "MEMULAI..." was able to hang forever with no explanation
    // and no way out. autoStart always fires startRecording() above, but
    // nothing previously verified the service actually left IDLE — if
    // binding raced or silently failed (see RecordingServiceConnection's
    // BIND_AUTO_CREATE-vs-checkForRecovery timing), the screen just sat on
    // the IDLE default forever. This gives it a bounded wait, one retry,
    // then a real error state instead of an infinite spinner.
    var startStuck by remember { mutableStateOf(false) }
    LaunchedEffect(recoveryChecked, recoveryCandidate, recoveryInProgress, autoStart) {
        if (!recoveryChecked || recoveryCandidate != null || recoveryInProgress || !autoStart) return@LaunchedEffect
        kotlinx.coroutines.delay(6_000L)
        // While any gate-explainer dialog is up, the user hasn't had a
        // chance to start anything yet — the watchdog must not "retry"
        // into the gate chain again or flip startStuck behind the modal.
        if (showNotifOnboarding || showLocationOnboarding || showBatteryOnboarding ||
            showBatterySaverDialog
        ) return@LaunchedEffect
        if (state.status == RecordingStatus.IDLE || state.status == RecordingStatus.STOPPED) {
            // One retry — covers the case where the first startRecording()
            // call landed on a service instance that hadn't finished
            // binding yet (autoCreate binds and creates near-simultaneously
            // with the first ACTION_START intent being sent).
            gateAutoStart(routeId)
            kotlinx.coroutines.delay(6_000L)
            if (!showNotifOnboarding && !showLocationOnboarding && !showBatteryOnboarding &&
                !showBatterySaverDialog &&
                (state.status == RecordingStatus.IDLE || state.status == RecordingStatus.STOPPED)
            ) {
                startStuck = true
            }
        }
    }

    // Own-explainer dialog for POST_NOTIFICATIONS (API 33+) — see the
    // comment block at its state declarations above. Triggered by the
    // first start attempt (auto or the startStuck retry) or by the user's
    // manual Start tap; never on mere screen visits.
    if (showNotifOnboarding) {
        AlertDialog(
            onDismissRequest = {
                showNotifOnboarding = false
                // Outside-tap dismiss: close only — any intercepted start is
                // dropped and the user stays on IDLE, free to tap Start
                // themselves (recording must never be a side effect of
                // dismissing this dialog).
                pendingNotifGateStartRoute = null
                notifScope.launch { settingsRepository.setNotificationOnboardingShown() }
            },
            title = { Text(stringResource(R.string.notif_onboarding_title)) },
            text = { Text(stringResource(R.string.notif_onboarding_body)) },
            confirmButton = {
                TextButton(onClick = { resolveNotifOnboarding(requestPermission = true) }) {
                    Text(stringResource(R.string.notif_onboarding_allow))
                }
            },
            dismissButton = {
                // Nanti Saja: no request — recording still runs fine
                // without the progress notification.
                TextButton(onClick = { resolveNotifOnboarding(requestPermission = false) }) {
                    Text(stringResource(R.string.notif_onboarding_skip))
                }
            }
        )
    }

    // Location explainer (Gate 2 of 3) — raised ONLY from gateAutoStart's
    // chain (a real start attempt was intercepted) or by the user granting
    // from the denied banner. Never by a screen visit: with nothing held in
    // pendingLocationGateStartRoute, answering this dialog can never start
    // a recording.
    if (showLocationOnboarding) {
        AlertDialog(
            onDismissRequest = {
                showLocationOnboarding = false
                // Same dismiss semantics as the notification gate: an
                // outside tap drops the held attempt without starting.
                pendingLocationGateStartRoute = null
            },
            title = { Text(stringResource(R.string.location_gate_title)) },
            text = { Text(stringResource(R.string.location_gate_body)) },
            confirmButton = {
                TextButton(onClick = { resolveLocationOnboarding(requestPermission = true) }) {
                    Text(stringResource(R.string.location_gate_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { resolveLocationOnboarding(requestPermission = false) }) {
                    Text(stringResource(R.string.onboarding_skip))
                }
            }
        )
    }

    // Location SERVICES OFF explainer — the permission was granted but the
    // device's master location switch (Quick Settings) is off. "Buka
    // Pengaturan" deep-links to the system Location Settings page; the held
    // attempt continues from the dialog being dismissed (the user returns to
    // this screen after toggling — the banner below keeps the state honest
    // if they return without enabling). "Batal" drops the held attempt.
    if (showLocationServicesOffDialog) {
        AlertDialog(
            onDismissRequest = {
                showLocationServicesOffDialog = false
                pendingLocationGateStartRoute = null
            },
            title = { Text(stringResource(R.string.location_services_off_title)) },
            text = { Text(stringResource(R.string.location_services_off_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showLocationServicesOffDialog = false
                    gateContext.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                    )
                }) {
                    Text(stringResource(R.string.location_services_off_open))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showLocationServicesOffDialog = false
                    pendingLocationGateStartRoute = null
                }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Battery SAVER explainer (gate sebelum gate optimasi) — kartu mengambang
    // bergaya referensi (Strava): judul tebal, isi mengalir, dua aksi teks
    // rata kanan. Kontrak held-attempt sama persis dengan gate lain: dialog
    // ini hanya bisa lanjut kalau ada percobaan mulai yang benar-benar
    // tertahan di pendingBatterySaverStartRoute.
    if (showBatterySaverDialog) {
        com.nyasar.app.ui.components.BatterySaverDialog(
            title = stringResource(R.string.battery_saver_dialog_title),
            body = stringResource(R.string.battery_saver_dialog_body),
            confirmText = stringResource(R.string.battery_saver_dialog_open),
            dismissText = stringResource(R.string.cancel),
            onConfirm = { resolveBatterySaver(openSettings = true) },
            onDismiss = { resolveBatterySaver(openSettings = false) }
        )
    }

    // Background-location explainer (gate terakhir, advisory). Kedua aksi
    // memulai rekaman; bedanya hanya apakah halaman Settings dibuka dulu.
    if (showBackgroundOnboarding) {
        AlertDialog(
            onDismissRequest = {
                showBackgroundOnboarding = false
                pendingBackgroundGateStartRoute?.let { startHeldRecording(it) }
            },
            title = { Text(stringResource(R.string.background_location_gate_title)) },
            text = { Text(stringResource(R.string.background_location_gate_body)) },
            confirmButton = {
                TextButton(onClick = { resolveBackgroundOnboarding(openSettings = true) }) {
                    Text(stringResource(R.string.background_location_gate_open))
                }
            },
            dismissButton = {
                TextButton(onClick = { resolveBackgroundOnboarding(openSettings = false) }) {
                    Text(stringResource(R.string.onboarding_skip))
                }
            }
        )
    }

    // Battery-optimization explainer (Gate 3 of 3) — same held-attempt
    // contract. "Nanti Saja" skips without opening any system UI; "Izinkan"
    // opens the PowerManager sheet and the start continues from its result.
    if (showBatteryOnboarding) {
        AlertDialog(
            onDismissRequest = {
                showBatteryOnboarding = false
                pendingBatteryGateStartRoute = null
            },
            title = { Text(stringResource(R.string.battery_gate_title)) },
            text = { Text(stringResource(R.string.battery_gate_body)) },
            confirmButton = {
                TextButton(onClick = { resolveBatteryOnboarding(allow = true) }) {
                    Text(stringResource(R.string.battery_gate_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { resolveBatteryOnboarding(allow = false) }) {
                    Text(stringResource(R.string.onboarding_skip))
                }
            }
        )
    }

    recoveryCandidate?.let { candidate ->
        RecoveryDialog(
            activityName = candidate.name,
            onResume = viewModel::resumeRecovered,
            onStopAndSave = {
                viewModel.stopAndSaveRecovered()
                onExit()
            },
            onDiscard = {
                viewModel.discardRecovered()
                onExit()
            }
        )
    }

    // Pre-record preview: RecordingService (state.currentLat/Lon) has no
    // GPS fix at all until the user actually taps Start (ACTION_START).
    // Before this, that meant recenter/"where am I" was dead on the SIAP
    // screen — this falls back to the ViewModel's own preview subscription
    // (same LocationRepository pattern HomeScreen already uses) so the
    // very first fix on-screen isn't gated behind starting a recording.
    // RecordingViewModel itself stops this the moment recording actually
    // starts, so it's never a second GPS source alongside the service.
    val previewLocation by viewModel.previewLocation.collectAsState()
    val userLatLng = if (state.currentLat != null && state.currentLon != null) {
        LatLng(state.currentLat!!, state.currentLon!!)
    } else previewLocation?.let { LatLng(it.lat, it.lon) }

    // Jarak menyimpang dari jalur (petunjuk keamanan opsional, Paket D):
    // TrackMatcher sudah memiliki matematika segmennya, jadi dipakai ulang di
    // sini alih-alih menulis polyline walk kedua. Dibangun sekali per jalur
    // (O(n)), ditanyakan sekali per fix GPS.
    val routeMatcher = remember(previewTrack) {
        if (previewTrack.size >= 2) com.nyasar.app.navigation.TrackMatcher(previewTrack) else null
    }
    // NOTE: TrackMatcher/GeoMath speak their own LatLng (navigation package),
    // NOT MapLibre's — converted explicitly here; passing userLatLng directly
    // is a type error, not just a stylistic difference.
    val offRouteMeters = remember(routeMatcher, state.currentLat, state.currentLon, previewLocation) {
        val position = if (state.currentLat != null && state.currentLon != null) {
            com.nyasar.app.navigation.LatLng(state.currentLat!!, state.currentLon!!)
        } else {
            previewLocation?.let { com.nyasar.app.navigation.LatLng(it.lat, it.lon) }
        }
        if (routeMatcher == null || position == null) null
        else routeMatcher.match(position)?.distanceFromTrackMeters
    }

    // Camera/follow/orientation state (spec P3 §14-16, gap closed —
    // previously followUser was hardcoded true with no manual-pan escape,
    // no Recenter, no compass, no Heading-Up option at all).
    val cameraMode by viewModel.cameraMode.collectAsState()
    val followMode by viewModel.followMode.collectAsState()
    val headingUp by viewModel.headingUp.collectAsState()
    // Heading sensor datang ~16 Hz. Dulu nilainya dibaca langsung (`by`) di
    // body layar ini, jadi SELURUH layar rekam — peta, stat bar, kartu, enam
    // cek layanan lokasi — merekomposisi 16x/detik hanya untuk memutar panah
    // penanda dan bearing kamera. Sekarang yang dibaca di sini hanya nilai
    // yang sudah dibulatkan 5°, jadi recomposition turun ke beberapa kali per
    // detik saat berbelok dan nol saat diam. 5° tidak terlihat: panah penanda
    // kecil dan kamera sudah di-throttle 300ms.
    val headingFlowState = viewModel.displayHeadingDeg.collectAsState()
    val displayHeadingDeg by remember(headingFlowState) {
        derivedStateOf {
            // Nullable: belum ada heading (GPS baru dapat posisi) harus tetap
            // null, bukan 0° — 0° berarti "menghadap utara" bagi peta.
            headingFlowState.value?.let { (kotlin.math.round(it / 5f) * 5f) % 360f }
        }
    }
    var mapInstance by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }
    var mapBearing by remember { mutableStateOf(0f) }
    var map3D by remember { mutableStateOf(false) }
    // Ukur tinggi asli stat bar, bukan menebak offset dp tetap untuk tombol
    // di atasnya.
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Master switch layanan lokasi: satu pembacaan per layar-fokus, bukan
    // per recomposition (dulu 6x di body → ~100 binder call/detik).
    val locationServicesEnabled = rememberLocationServicesEnabled(viewModel::hasLocationServicesEnabled)
    var statBarHeight by remember { mutableStateOf(180.dp) }
    val bottomClearance = statBarHeight + 12.dp
    // Geometric transform untuk animasi kartu statistik -> layar penuh ala
    // Strava: posisi kartu di dalam root dipakai sebagai titik awal, jadi
    // layar penuh terlihat mengembang dari kotak kecil itu sendiri.
    var statsCardBounds by remember { mutableStateOf(Rect.Zero) }
    var rootOriginInWindow by remember { mutableStateOf(Offset.Zero) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                rootOriginInWindow = it.localToRoot(Offset.Zero)
                rootSize = it.size
            }
    ) {
        NyasarMapView(
            modifier = Modifier.fillMaxSize(),
            provider = provider,
            styleVariant = styleVariant,
            basemapEntry = selectedBasemap,
            // Opt into the shared MapView so Home ↔ RoutePreview ↔ Recording
            // reuse one GL surface/tile cache/style instead of rebuilding the
            // map on every screen switch.
            shared = true,
            activeOverlays = activeOverlays,
            // "Jalur Saya" overlay — app-wide persisted flag + reactive line
            // data. previewRouteId (the "Pilih Jalur" pick, or the routeId
            // this screen was launched with) is the active route: it renders
            // solid accent while the user's other saved routes stay gray/
            // dashed. The Pilih Jalur flow itself is untouched — this only
            // restyles the line it already draws via track = previewTrack.
            myRoutes = myRouteLines,
            // Downloaded-areas overlay (Settings → Offline): green = complete
            // for the active basemap's style, gray = still downloading.
            offlineAreas = if (offlineOverlayEnabled) offlineAreas else emptyList(),
            activeRouteId = previewRouteId,
            // PART 4 fix: previously this only showed the picked GPX line
            // while IDLE, then went empty the moment recording started —
            // based on a mistaken assumption that actualTrack (the live
            // recorded line) would "replace" it. They're not the same
            // thing: track is the planned GPX route to follow, actualTrack
            // is the trail the user has actually walked so far. Spec Part 4
            // Test 2/4 require the GPX line to stay visible through
            // RECORDING and PAUSED too, not just IDLE — the user reads both
            // lines together to judge for themselves whether they're still
            // near the planned route (no off-route warning, just the map).
            track = previewTrack,
            actualTrack = state.recordedTrack,
            userLocation = userLatLng,
            userHeadingDeg = displayHeadingDeg,
            followUser = followMode,
            rotateWithHeading = headingUp,
            onUserGesture = viewModel::onUserPanned,
            onBearingChanged = { mapBearing = it },
            onMapReady = { mapInstance = it },
            userWaypoints = visibleUserWaypoints,
            waypointsVisible = waypointsVisible,
            onUserWaypointClick = { id ->
                waypointViewModel.selectWaypoint(visibleUserWaypoints.firstOrNull { it.id == id })
            },
            onMapLongPress = { lat, lon ->
                waypointViewModel.onMapLongPress(lat, lon, state.recordedTrack.lastOrNull()?.elevationM)
            }
        )

        // Selubung peta — "peta mundur, UI maju". Di referensi, peta sengaja
        // diredupkan supaya kartu gelap dan tombol oranye jadi satu-satunya
        // yang menyala; di app ini peta krem penuh saturasi bersaing dengan
        // UI di atasnya.
        //
        // Kenapa selubung, bukan style peta kustom: app punya 9 basemap
        // (vector MapTiler/OpenFreeMap + raster + satelit) dengan skema warna
        // yang tidak seragam. Merombak paint property per layer rapuh dan
        // hanya berlaku untuk satu gaya; lapisan netral semi-transparan
        // bekerja sama untuk semuanya, termasuk basemap yang nanti
        // ditambahkan. Efeknya menurunkan kontras seluruh peta (bukan sekadar
        // menggelapkan), jadi warna krem dan biru laut ikut pudar.
        //
        // Konsekuensi yang disengaja: garis jejak rekam (digambar di dalam
        // peta) ikut sedikit meredup. Alpha dipegang rendah (0.10 terang /
        // 0.16 gelap) supaya peta tetap TAJAM: percobaan 18/22% membuat garis
        // pantai, nama kota, dan tepi jalan ikut pudar — hasilnya terbaca
        // seperti kaca berembun, bukan peta yang tenang. Nadanya netral-dingin
        // (#6F7370), bukan abu-hangat yang membuat krem basemap makin
        // kecoklatan.
        val mapVeil = if (androidx.compose.foundation.isSystemInDarkTheme()) {
            Color(0xFF0B0C0B).copy(alpha = 0.16f)
        } else {
            Color(0xFF6F7370).copy(alpha = 0.10f)
        }
        Box(Modifier.fillMaxSize().background(mapVeil))

        // Floating back/minimize button (Strava-style). Resepnya SAMA dengan
        // gear/kompas/pin/layers: permukaan tema solid 52dp + elevation token
        // bersama. Versi lama memakai hitam transparan 60% berukuran 44dp,
        // sehingga peta tembus lewat tombol ini dan ia terlihat pucat di
        // samping tetangganya yang pekat — dua bahasa visual di satu kolom.
        val backInteraction = remember { MutableInteractionSource() }
        Surface(
            onClick = {
                if (recordingInProgress) showExitConfirm = true else onExit()
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 12.dp)
                .size(48.dp)
                .pressScale(backInteraction),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlTonal,
            shadowElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlShadow
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.exit),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp)
                )
                // v0.9.3 affordance: while the session is live the back
                // button asks first (exit-confirmation dialog below) — the
                // red dot makes the changed behavior guessable from the
                // press-target itself instead of only after the dialog.
                if (recordingInProgress) {
                    Text(
                        "●",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 8.dp)
                    )
                }
            }
        }

        // Chip status (SIAP / MEREKAM · ±5 m · GPS) TIDAK lagi melayang di
        // atas peta — dipindah ke header kartu statistik di bawah (lihat
        // RecordingStatusText di dalam kartu), jadi bagian atas layar hanya
        // berisi tombol back + gear + kompas dan pandangan peta tetap lega.

        // v0.9.3 battery heads-up — shown ONLY on the IDLE screen (while the
        // user is still deciding to start): the recorder runs off the main
        // battery, so a dying phone stops recording (auto-resume cannot help
        // a dead phone — see PROJECT_CONTEXT). Non-blocking on purpose (same
        // philosophy as the storageError banner): informational, never a
        // gate. Recomputed when the status changes / the screen re-enters —
        // good enough for a ±monthly heads-up, no battery polling loop.
        val lowBatteryPct = remember(state.status) {
            val am = notifContext.getSystemService(android.os.BatteryManager::class.java)
            val level = am?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (level in 1..15) level else null
        }
        val phonePluggedIn = remember(state.status) {
            val sticky = notifContext.registerReceiver(
                null,
                android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
            )
            (sticky?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        }
        // Berbagi SATU lane banner (kini di bawah: melayang tepat di atas
        // kartu statistik) dengan storageError / banner lokasi — dirender
        // hanya saat tidak ada banner lain yang aktif, jadi lane itu tidak
        // pernah menumpuk dua pesan.
        if (state.status == RecordingStatus.IDLE && lowBatteryPct != null && !phonePluggedIn &&
            !state.storageError && !showLocationDeniedBanner && locationServicesEnabled
        ) {
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    // Selebar kartu (margin 16dp simetris, bukan lagi inset
                    // 72dp yang bikin tepi kanannya patah di samping tombol
                    // peta): kolom tombol peta justru naik otomatis saat lane
                    // ini aktif (lihat mapButtonsBottom), jadi tidak menimpa.
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = bottomClearance + 8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.md),
                    tonalElevation = 3.dp,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.BatteryAlert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.battery_low_banner, lowBatteryPct),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        // v0.9.3 poin 5 — offline-coverage heads-up: route terpasang saat
        // IDLE dan titik awal rute berada di luar SEMUA area offline yang
        // lengkap. Semantik complete+bounds yang sama dengan overlay
        // hijau/abu di peta — banner tidak pernah bertentangan dengan yang
        // dilihat user di peta. Advisory, bukan gate (filosofi sama dengan
        // banner baterai), dan memakai lane banner bawah yang sama: dirender hanya
        // saat tidak ada banner lain yang memilikinya. CTA langsung ke
        // Offline Maps untuk mengunduh sebelum mulai.
        val routeStartUncovered = remember(state.status, previewTrack, offlineAreas) {
            if (state.status != RecordingStatus.IDLE || previewTrack.isEmpty()) {
                false
            } else {
                val start = previewTrack.first()
                val covered = offlineAreas.any { area ->
                    area.complete && area.bounds.contains(
                        org.maplibre.android.geometry.LatLng(start.lat, start.lon)
                    )
                }
                !covered
            }
        }
        if (routeStartUncovered && !state.storageError && !showLocationDeniedBanner &&
            locationServicesEnabled && !(lowBatteryPct != null && !phonePluggedIn)
        ) {
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    // Selebar kartu (margin 16dp simetris, bukan lagi inset
                    // 72dp yang bikin tepi kanannya patah di samping tombol
                    // peta): kolom tombol peta justru naik otomatis saat lane
                    // ini aktif (lihat mapButtonsBottom), jadi tidak menimpa.
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = bottomClearance + 8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.md),
                    tonalElevation = 3.dp,
                    shadowElevation = 2.dp
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(
                            stringResource(R.string.offline_route_uncovered_banner),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            style = MaterialTheme.typography.labelMedium
                        )
                        TextButton(
                            onClick = onOpenOfflineMaps,
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text(stringResource(R.string.offline_route_uncovered_cta))
                        }
                    }
                }
            }
        }

        // P3I §20/26: surfaced separately from GPS health — this is about
        // whether points are actually being saved (storage full, disk
        // error), not about signal quality. Recording keeps running
        // in-memory regardless; this just tells the user not to trust that
        // everything will still be there after Stop.
        if (state.storageError) {
            // Appears with the shared fade-and-rise (AnimatedAppear starts
            // invisible and animates in — same family as Home banners)
            // instead of popping in mid-recording. Lane-nya sekarang di
            // BAWAH (melayang di atas kartu statistik) — dulu di bawah baris
            // kontrol atas, dan sempat menimpa tombol back di perangkat
            // ber-inset.
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    // Lane bawah: melayang 8dp di atas kartu statistik, jadi
                    // pesan ini duduk dekat dengan statistik yang sedang
                    // dibaca (pola notifikasi bawah Strava) dan tidak lagi
                    // berebut ruang dengan tombol back / chip status di atas.
                    // Tingginya mengikuti statBarHeight, jadi saat kartu
                    // berubah tinggi bannernya ikut menyesuaikan.
                    // Selebar kartu (margin 16dp simetris, bukan lagi inset
                    // 72dp yang bikin tepi kanannya patah di samping tombol
                    // peta): kolom tombol peta justru naik otomatis saat lane
                    // ini aktif (lihat mapButtonsBottom), jadi tidak menimpa.
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = bottomClearance + 8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.md),
                    tonalElevation = 3.dp,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.storage_error),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        // Banner mode hemat daya SELAMA sesi live — satu-satunya tempat yang
        // tersisa untuk memberi tahu kenapa jejak bisa bolong saat Android
        // menahan pembaruan lokasi. Lane yang sama dengan banner lain (bawah,
        // di atas kartu statistik), dan hanya dirender kalau lane itu tidak
        // dipakai banner lain.
        if (batterySaverActive && recordingInProgress && !state.storageError &&
            !showLocationDeniedBanner && locationServicesEnabled
        ) {
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = bottomClearance + 8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.md),
                    tonalElevation = 3.dp,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.BatteryAlert,
                            contentDescription = null,
                            tint = com.nyasar.app.ui.theme.WarningAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.battery_saver_banner),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        // Gap 1 companion UX: a start attempt that survived the whole gate
        // chain with location still denied CAN legitimately happen (grant
        // flow raced, OEM quirk) — and the service would then run a session
        // that never accepts a single GPS fix. Rather than silently doing
        // that, the IDLE screen carries a persistent banner explaining
        // exactly that, with a one-tap grant (re-enters the gate chain with
        // the currently attached route) and a system-settings shortcut for
        // the "don't ask again" case. Persist until permission is granted —
        // same persistence philosophy as storageError above.
        // Location SERVICES OFF banner — companion of the denied banner
        // above, for the other half of the failure matrix (permission
        // granted, device master switch off). Recomputed each entry/return
        // from Settings so toggling location on and coming back clears it
        // without any manual dismiss. Same styling/persistence philosophy.
        if (!showLocationDeniedBanner && !locationServicesEnabled) {
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    // Lane banner bawah yang sama dengan banner lain — lihat
                    // komentar di banner storage-error untuk riwayat lane-nya.
                    // Selebar kartu (margin 16dp simetris, bukan lagi inset
                    // 72dp yang bikin tepi kanannya patah di samping tombol
                    // peta): kolom tombol peta justru naik otomatis saat lane
                    // ini aktif (lihat mapButtonsBottom), jadi tidak menimpa.
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = bottomClearance + 8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.md),
                    tonalElevation = 3.dp,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
                    ) {
                        Icon(
                            Icons.Outlined.LocationOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            stringResource(R.string.location_services_off_banner),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f)
                        )
                        // Warna tombol disamakan dengan isi banner (sebelumnya
                        // ikut warna primary, jadi tombol ini tampak paling
                        // redup di atas latar merah).
                        TextButton(
                            onClick = {
                                gateContext.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(
                                stringResource(R.string.location_services_off_open),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        if (showLocationDeniedBanner) {
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    // Lane banner bawah yang sama dengan banner lain — lihat
                    // komentar di banner storage-error.
                    // Selebar kartu (margin 16dp simetris, bukan lagi inset
                    // 72dp yang bikin tepi kanannya patah di samping tombol
                    // peta): kolom tombol peta justru naik otomatis saat lane
                    // ini aktif (lihat mapButtonsBottom), jadi tidak menimpa.
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = bottomClearance + 8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.md),
                    tonalElevation = 3.dp,
                    shadowElevation = 2.dp
                ) {
                    // Dua aksi tidak muat sebaris dengan teks dua baris di
                    // layar sempit: pesan naik ke atas (dengan ikon), tombol
                    // turun ke baris sendiri rata kanan — pola alert card,
                    // bukan teks yang terjepit.
                    Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.LocationOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.location_denied_banner),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    showLocationDeniedBanner = false
                                    showLocationOnboarding = true
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    stringResource(R.string.location_denied_grant),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            TextButton(
                                onClick = {
                                    gateContext.startActivity(
                                        android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                            .setData(android.net.Uri.parse("package:${gateContext.packageName}"))
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    stringResource(R.string.location_denied_settings),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Kompas: murni "kembali ke utara". Heading-up hanya bisa dicapai
        // lewat siklus 3-status tombol recenter di bawah. Ditaruh DI BAWAH
        // gear (top 12 + 52 + 8 = 72) — susunan kolom kanan yang sama dengan
        // referensi: pengaturan paling atas, dial kompas menempel di bawahnya.
        // Semua tombol di kolom kanan kini 52dp (dulu 44/48): satu ukuran
        // untuk seluruh kolom supaya tepi kanannya rata, dan target sentuh
        // lebih besar untuk dipakai sambil berjalan.
        // Kompas Strava: hanya tampil saat peta diputar — saat utara-up
        // kolom kanan atas hanya berisi gear, seperti layar rekam Strava.
        val bearingNormalized = ((mapBearing % 360f) + 360f) % 360f
        val showCompass = bearingNormalized > 0.5f && bearingNormalized < 359.5f
        if (showCompass) {
            CompassButton(
                bearingDeg = mapBearing,
                onClick = {
                    viewModel.resetToNorthUp()
                    mapInstance?.let { map ->
                        val reset = org.maplibre.android.camera.CameraPosition.Builder()
                            .target(map.cameraPosition.target)
                            .zoom(map.cameraPosition.zoom)
                            .bearing(0.0)
                            .build()
                        map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(reset))
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .safeDrawingPadding()
                    .padding(top = 68.dp, end = 12.dp),
                diameter = 48.dp
            )
        }

        // Recording options — gear paling atas di kolom kanan (posisi yang
        // sama dengan referensi), kompas menempel di bawahnya. Deliberately NOT a new row inside the
        // stat card: the card already owns an expand affordance, and a second
        // control there fought it. Same map-control recipe as the buttons
        // below (theme surface, shared elevation tokens, press spring).
        // Fungsi sama dengan menggeser/mengetuk handle sheet kontrol di bawah:
        // keduanya membuka panel opsi sesi yang sama.
        val optionsInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Surface(
            onClick = { setPanelExpanded(!controlsExpanded) },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlTonal,
            shadowElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlShadow,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(top = 12.dp, end = 12.dp)
                .size(48.dp)
                .pressScale(optionsInteraction)
        ) {
            Icon(
                Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.rec_options_cd),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(12.dp)
            )
        }

        // Off-route hint — only while recording on an attached route, only
        // when the pref is on, and only while no other top-lane banner is
        // already talking. That lane holds exactly ONE message by design
        // (storage/GPS banners are mutually exclusive conditions); this one
        // joins the same rotation instead of stacking on top of them.
        val otherTopBanner = state.storageError || showLocationDeniedBanner ||
            !locationServicesEnabled
        val showOffRouteHint = offRouteAlertsEnabled && routeMatcher != null &&
            effectiveStatus == RecordingStatus.RECORDING && !otherTopBanner &&
            offRouteMeters != null && offRouteMeters > OFF_ROUTE_THRESHOLD_METERS
        if (showOffRouteHint) {
            com.nyasar.app.ui.components.AnimatedAppear(
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Surface(
                    // Lane banner bawah yang sama dengan banner error
                    // (melayang di atas kartu statistik) — dijaga di atas
                    // supaya tidak menimpa banner lain.
                    // Selebar kartu (margin 16dp simetris, bukan lagi inset
                    // 72dp yang bikin tepi kanannya patah di samping tombol
                    // peta): kolom tombol peta justru naik otomatis saat lane
                    // ini aktif (lihat mapButtonsBottom), jadi tidak menimpa.
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = bottomClearance + 8.dp),
                    // tertiaryContainer, not errorContainer: straying from a
                    // route is advice, not a failure — errors stay red.
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(com.nyasar.app.ui.theme.NyasarRadius.md),
                    tonalElevation = 3.dp,
                    shadowElevation = 2.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Text(
                            stringResource(
                                R.string.off_route_hint,
                                formatOffRouteDistance(offRouteMeters ?: 0.0)
                            ),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        // Mid-hike escape: one tap turns the alert off for
                        // good (same DataStore write the sheet makes), so a
                        // user who intentionally left the route is not
                        // nagged every fix.
                        TextButton(onClick = {
                            optionsScope.launch { settingsRepository.setOffRouteAlertsEnabled(false) }
                        }) {
                            Text(
                                stringResource(R.string.off_route_mute),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }
        }

        // Lane banner bawah: saat salah satu banner tampil, kolom tombol
        // peta ikut naik supaya banner bisa memakai lebar penuh (margin 16dp
        // simetris) tanpa bertabrakan. 96dp sedikit lebih longgar dari banner
        // tertinggi (dua baris teks + tombol aksi) supaya tidak pernah
        // bersentuhan; bergerak dengan animasi dp yang sama dengan bahasa
        // gerak layar ini.
        val bannerLaneActive = state.storageError ||
            showLocationDeniedBanner ||
            !locationServicesEnabled ||
            (batterySaverActive && recordingInProgress) ||
            routeStartUncovered ||
            showOffRouteHint ||
            (state.status == RecordingStatus.IDLE && lowBatteryPct != null && !phonePluggedIn)
        val mapButtonsBottom by animateDpAsState(
            targetValue = if (bannerLaneActive) bottomClearance + 96.dp else bottomClearance,
            label = "mapButtonsLift"
        )

        // v7: crosshair waypoint picker — saved pin links to the live
        // activity (context set above), user can switch to independent
        // in-form. IDLE: falls back to the attached route via context.
        // Same map-control recipe as Home's RoundIconButton (theme surface,
        // shared elevation tokens, press spring, fade-and-rise entrance).
        val addWaypointInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        com.nyasar.app.ui.components.AnimatedAppear(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding()
                .padding(end = 12.dp, bottom = mapButtonsBottom + 170.dp)
        ) {
            Surface(
                onClick = { showCrosshair = true },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlTonal,
                shadowElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlShadow,
                modifier = Modifier
                    .size(48.dp)
                    .pressScale(addWaypointInteraction)
            ) {
                Icon(
                    Icons.Outlined.Place,
                    contentDescription = stringResource(R.string.add_waypoint_cd),
                    tint = MaterialTheme.colorScheme.onSurface,
                    // padding 12dp = ikon tetap 24dp: yang bertambah hanya
                    // area sentuh, bukan bobot visual ikonnya.
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Layer switcher — same pattern as HomeScreen: opens the Strava-style
        // BasemapPickerSheet (grid with thumbnails), positioned above the recenter button.
        // Same shared map-control recipe as the waypoint button above.
        // Tombol 3D — urutan kolom kanan Strava: layers, 3D, recenter.
        com.nyasar.app.ui.components.Map3DButton(
            active = map3D,
            onClick = { map3D = com.nyasar.app.ui.components.toggleMap3D(mapInstance) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding()
                .padding(end = 12.dp, bottom = mapButtonsBottom + 58.dp)
        )

        val layersInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        com.nyasar.app.ui.components.AnimatedAppear(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding()
                .padding(end = 12.dp, bottom = mapButtonsBottom + 114.dp)
        ) {
            Box {
                Surface(
                    onClick = { showBasemapSheet = true },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlTonal,
                    shadowElevation = com.nyasar.app.ui.theme.NyasarElevation.mapControlShadow,
                    modifier = Modifier
                        .size(48.dp)
                        .pressScale(layersInteraction)
                ) {
                    Icon(
                        Icons.Outlined.Layers,
                        contentDescription = stringResource(R.string.map_layer_cd),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                // Lencana jumlah lapisan aktif di peta — gaya Strava.
                val activeLayerCount = activeOverlays.size +
                    (if (myRoutesEnabled) 1 else 0) +
                    (if (waypointsVisible) 1 else 0) +
                    (if (offlineOverlayEnabled) 1 else 0)
                if (activeLayerCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-4).dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            activeLayerCount.coerceAtMost(9).toString(),
                            color = Color(0xFF1A1A1A),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Recenter — siklus 3 status: lepas dari GPS -> ikut posisi (utara
        // di atas) -> ikut posisi + arah hadap.
        FilledIconButton(
            onClick = viewModel::recenter,
            // Kontainer tetap satu keluarga dengan pin/layers/gear (permukaan
            // tema). Versi sebelumnya menyalakan kontainer dengan `primary`
            // saat mengikuti posisi — di atas peta krem tombol sage pucat itu
            // justru terbaca nonaktif, dan ia satu-satunya lingkaran berwarna
            // di kolom. Status sekarang dibawa oleh WARNA IKON (sage saat
            // mengikuti, abu saat lepas) dan bentuk ikonnya, bukan oleh blok
            // warna kedua.
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (cameraMode != CameraFollowMode.FREE) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .safeDrawingPadding()
                .padding(end = 12.dp, bottom = mapButtonsBottom)
                .size(48.dp)
        ) {
            Icon(
                when (cameraMode) {
                    CameraFollowMode.FREE -> Icons.Outlined.LocationSearching
                    CameraFollowMode.FOLLOW_NORTH_UP -> Icons.Outlined.MyLocation
                    CameraFollowMode.FOLLOW_HEADING -> Icons.Outlined.Navigation
                },
                contentDescription = when (cameraMode) {
                    CameraFollowMode.FREE -> stringResource(R.string.recenter_free_cd)
                    CameraFollowMode.FOLLOW_NORTH_UP -> stringResource(R.string.recenter_follow_cd)
                    CameraFollowMode.FOLLOW_HEADING -> stringResource(R.string.recenter_heading_cd)
                }
            )
        }

        // Catatan: pill "Mencari sinyal GPS…" DIHAPUS dari tengah peta.
        // Status itu kini hidup sebagai pita berwarna di kepala kartu
        // statistik (lihat acquiringGps), jadi peta tidak lagi tertutup
        // kotak melayang yang tidak bisa ditutup user.

        // Bug fix: replaces an infinite "MEMULAI..." with an actual
        // explanation + a way out once the retry above has also failed.
        // Deliberately doesn't try to guess *why* (permission vs airplane
        // mode vs a genuine bind race) — RecordingService's own
        // permission/GPS-health surfaces already cover the specific
        // reasons; this is just the fallback for "nothing happened and the
        // user has been staring at a spinner".
        if (startStuck) {
            Surface(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        stringResource(R.string.recording_not_started),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.check_gps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onExit) { Text(stringResource(R.string.exit_recording)) }
                        Button(onClick = {
                            startStuck = false
                            gateAutoStart(routeId)
                        }) { Text(stringResource(R.string.try_again)) }
                    }
                }
            }
        }

        // Strava-style stat card — theme-adaptive surface (was a hardcoded
        // near-black that ignored the light theme): big 3-column primary
        // stats (Time/Distance/Elevation gain), expand affordance top-right,
        // secondary stats (moving-time-only vs speed) folded into the
        // expanded state instead of always shown, keeping the collapsed
        // card matching the reference design.
        var statsExpanded by remember { mutableStateOf(false) }
        // Back menutup statistik penuh dulu sebelum keluar layar.
        BackHandler(enabled = statsExpanded) { statsExpanded = false }
        val statsTransition = updateTransition(targetState = statsExpanded, label = "statsExpand")
        val statsExpandProgress by statsTransition.animateFloat(
            transitionSpec = {
                if (targetState) tween(NyasarMotion.SLOW_MS, easing = NyasarMotion.EmphasizedDecelerate)
                else tween(NyasarMotion.BASE_MS, easing = NyasarMotion.EmphasizedAccelerate)
            },
            label = "statsExpandProgress"
        ) { if (it) 1f else 0f }
        val statsCardInteraction = remember { MutableInteractionSource() }
        // Kartu statistik MELAYANG + sheet kontrol terpisah (anatomi Strava):
        // kartu gelap dengan keempat sudut membulat, mengambang 16dp dari tepi
        // layar, lalu sheet kontrol selebar layar di bawahnya. Sebelumnya
        // keduanya satu Surface yang menempel ke tepi bawah dengan hanya
        // sudut-atas membulat — hasilnya terbaca sebagai panel aplikasi yang
        // menempel, bukan overlay di atas peta.
        //
        // navigationBarsPadding() pindah ke DALAM sheet kontrol supaya latar
        // sheet tetap menyentuh tepi bawah layar (tidak ada pita kosong),
        // tapi isi tombol tetap tidak tertutup gesture bar — bug lama "baris
        // stat terakhir terpotong" tetap tertangani.
        //
        // onSizeChanged ada di Column pembungkus: bottomClearance (tombol peta
        // di kanan) harus mengukur SELURUH tumpukan kartu+sheet, bukan salah
        // satunya, kalau tidak tombol recenter/layers akan tumpang tindih.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer { alpha = 1f - statsExpandProgress }
                .onSizeChanged { size ->
                    statBarHeight = with(density) { size.height.toDp() }
                }
        ) {
            // ── Kartu statistik (kartu feed di atas peta) ──
            // Ketuk di mana saja pada kartu untuk membuka statistik penuh,
            // seperti Strava — bukan hanya ikon di pojok.
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .onGloballyPositioned { statsCardBounds = it.boundsInRoot() }
                    .pressScale(statsCardInteraction)
                    .clickable(
                        interactionSource = statsCardInteraction,
                        indication = null
                    ) { statsExpanded = true },
                // Radius 16dp, lebih kecil dari kartu kontrol 24dp (bentuk
                // kartu stat Strava). Tanpa bayangan — kartu duduk di atas peta
                // yang sudah diredupkan, seperti kanvas feed.
                shape = RoundedCornerShape(NyasarRadius.card),
                color = LocalFeedCard.current,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
            Column {
                // ── Header band ──
                // Anatomi kartu Strava: pita tipis selebar kartu di bagian
                // atas. Selama belum ada fix, pita itu berbunyi "Mencari
                // sinyal GPS…" (pill yang dulu melayang di tengah peta sudah
                // dihapus); setelah fix ia jadi status sesi. Tombol expand
                // duduk di ujung kanan pita, bukan baris terpisah — jadi
                // tidak ada lagi teks kecil menggantung sendirian.
                val acquiringGps = userLatLng == null && !startStuck
                val gpsIcon = when {
                    acquiringGps -> Icons.Outlined.LocationSearching
                    state.gpsHealth == com.nyasar.app.recording.GpsHealth.LOST -> Icons.Outlined.GpsOff
                    state.gpsHealth == com.nyasar.app.recording.GpsHealth.WEAK -> Icons.Outlined.GpsNotFixed
                    else -> Icons.Outlined.GpsFixed
                }
                val bandColor = MaterialTheme.colorScheme.onPrimaryContainer
                // Pita status selebar kartu di bagian atas (bentuk kartu
                // Strava): latar primaryContainer, ikon GPS + status di
                // tengah, tombol perluas di ujung kanan.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Row(
                        Modifier
                            .align(Alignment.Center)
                            .padding(start = 44.dp, end = 44.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            gpsIcon,
                            contentDescription = null,
                            tint = bandColor,
                            modifier = Modifier.size(18.dp)
                        )
                        if (acquiringGps) {
                            Text(
                                stringResource(R.string.gps_searching),
                                color = bandColor,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            RecordingStatusText(
                                effectiveStatus,
                                state.isAutoPaused,
                                state.gpsHealth,
                                state.gpsAccuracyMeters,
                                state.gpsProvider,
                                onBand = true
                            )
                        }
                    }
                    val expandInteraction = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = { statsExpanded = true },
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 4.dp)
                            .size(40.dp)
                            .pressScale(expandInteraction),
                        interactionSource = expandInteraction
                    ) {
                        Icon(
                            Icons.Outlined.OpenInFull,
                            contentDescription = stringResource(R.string.expand_stats_cd),
                            tint = bandColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                // Strava: Waktu | Rata2 split/kecepatan | Jarak (km), tiga
                // kolom sama lebar.
                val sportMetric = SportType.fromString(state.sportType).primaryMetric
                val splitUnit = if (speedUnit == "mph") "mi" else "km"
                val speedUnitLabel = stringResource(
                    if (speedUnit == "mph") R.string.speed_unit_mph else R.string.speed_unit_kmh
                )
                val centerLabel: String
                val centerValue: String
                when (sportMetric) {
                    ShareMetric.SPEED -> {
                        centerLabel = stringResource(R.string.recording_stat_avg_speed_label, speedUnitLabel)
                        centerValue = com.nyasar.app.util.SpeedUtils.speedValue(state.avgSpeedKmh, speedUnit, 1)
                    }
                    ShareMetric.SWIM_PACE -> {
                        centerLabel = stringResource(R.string.share_stat_pace_100m)
                        centerValue = com.nyasar.app.recording.SportMetrics
                            .formatPacePer100m(state.distanceMeters, state.movingTimeMs)
                            .substringBefore(" ")
                    }
                    ShareMetric.ROW_PACE -> {
                        centerLabel = stringResource(R.string.share_stat_pace_500m)
                        centerValue = com.nyasar.app.recording.SportMetrics
                            .formatPacePer500m(state.distanceMeters, state.movingTimeMs)
                            .substringBefore(" ")
                    }
                    else -> {
                        centerLabel = stringResource(R.string.recording_stat_avg_split, splitUnit)
                        centerValue = com.nyasar.app.util.SpeedUtils
                            .formatPace(state.avgSpeedKmh, speedUnit)
                            .substringBefore(" ")
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BigStatBlock(
                        formatDuration(state.elapsedTimeMs),
                        stringResource(R.string.recording_time),
                        modifier = Modifier.weight(1f)
                    )
                    BigStatBlock(
                        centerValue,
                        centerLabel,
                        modifier = Modifier.weight(1f)
                    )
                    BigStatBlock(
                        "%.2f".format(state.distanceMeters / 1000.0),
                        stringResource(R.string.stat_distance) + " (km)",
                        modifier = Modifier.weight(1f)
                    )
                }

                }
            }

            Spacer(Modifier.height(12.dp))

            // ── Kartu kontrol (mengambang di atas peta) ──
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = NyasarRadius.lg, topEnd = NyasarRadius.lg),
                color = LocalFeedCard.current,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Column(Modifier.navigationBarsPadding()) {
                Column(
                    Modifier
                        // Rapat ke atas dan ke bawah: setiap dp di sini memakan
                        // peta di belakangnya.
                        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp)
                ) {
                // Handle geser ala bottom sheet Strava — penanda visual bahwa
                // panel ini adalah lapisan terpisah dari kartu di atasnya.
                // Sekarang juga affordance: ketuk atau geser naik membuka panel
                // opsi sesi, geser turun menutupnya. Ikon gear di atas peta
                // memanggil state yang sama, jadi keduanya tidak bisa berbeda
                // hasil.
                val handleInteraction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        // Bar 4dp terlalu kecil untuk jari: target sentuhnya 24dp.
                        .height(24.dp)
                        .pointerInput(Unit) {
                            var dragTotal = 0f
                            detectVerticalDragGestures(
                                onDragStart = { dragTotal = 0f },
                                onVerticalDrag = { _, dy -> dragTotal += dy },
                                onDragEnd = {
                                    if (dragTotal < -20f) setPanelExpanded(true)
                                    else if (dragTotal > 20f) setPanelExpanded(false)
                                }
                            )
                        }
                        .clickable(
                            interactionSource = handleInteraction,
                            indication = null,
                            onClickLabel = stringResource(R.string.rec_options_cd)
                        ) { setPanelExpanded(!controlsExpanded) },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .width(40.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                    )
                }
                Spacer(Modifier.height(8.dp))
                RecordingControls(
                    status = effectiveStatus,
                    routeName = previewRouteName,
                    onStart = { gateAutoStart(previewRouteId ?: routeId) },
                    onPause = viewModel::pauseRecording,
                    onResume = viewModel::resumeRecording,
                    onStop = { showStopConfirm = true },
                    onAddRoute = onAddRoute,
                    // Backtrack tidak punya baris rute: menutup nama berarti
                    // melepas garis jejak lama supaya bisa merekam bebas.
                    onClearRoute = {
                        previewRouteId = null
                        if (backtrackActivityId != null) {
                            backtrackGuideCleared = true
                            previewTrack = emptyList()
                            previewRouteName = null
                        }
                    },
                selectedSportType = state.sportType,
                onSportSelected = { type -> viewModel.selectSportType(type) },
                onShowSportFilter = { showSportFilterSheet = true }
                )
                }
                // Panel opsi sesi: tumbuh dari bawah sheet, tetap di dalam
                // permukaan yang sama (peta tidak tertutup modal).
                AnimatedVisibility(
                    visible = controlsExpanded,
                    enter = expandVertically(animationSpec = NyasarMotion.enter()) +
                        fadeIn(animationSpec = NyasarMotion.enter()),
                    exit = shrinkVertically(animationSpec = NyasarMotion.exit()) +
                        fadeOut(animationSpec = NyasarMotion.exit())
                ) {
                    RecordingOptionsPanel(
                        autoPauseEnabled = autoPauseEnabled,
                        onAutoPauseChange = { enabled ->
                            optionsScope.launch { settingsRepository.setAutoPauseEnabled(enabled) }
                        },
                        keepScreenOn = keepScreenOn,
                        onKeepScreenOnChange = { enabled ->
                            optionsScope.launch { settingsRepository.setKeepScreenOnWhileRecording(enabled) }
                        },
                        offRouteAlertsEnabled = offRouteAlertsEnabled,
                        onOffRouteAlertsChange = { enabled ->
                            optionsScope.launch { settingsRepository.setOffRouteAlertsEnabled(enabled) }
                        },
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                }
            }
        }

        // Strava-style FULL-SCREEN stats overlay — the whole stat card opens
        // this. The overlay starts as the card's exact rectangle (scale +
        // translation anchored at the card) and grows into a full-screen
        // surface, so the expansion visibly comes out of the small box.
        if (statsExpanded || statsExpandProgress > 0.001f) {
            val rootW = rootSize.width.toFloat().coerceAtLeast(1f)
            val rootH = rootSize.height.toFloat().coerceAtLeast(1f)
            val cardLeft = statsCardBounds.left - rootOriginInWindow.x
            val cardTop = statsCardBounds.top - rootOriginInWindow.y
            val fromScaleX = (statsCardBounds.width / rootW).coerceIn(0.05f, 1f)
            val fromScaleY = (statsCardBounds.height / rootH).coerceIn(0.05f, 1f)
            val corner = NyasarRadius.card * (1f - statsExpandProgress)
            RecordingStatsOverlay(
                state = state,
                speedUnit = speedUnit,
                status = effectiveStatus,
                routeName = previewRouteName,
                onCollapse = { statsExpanded = false },
                onOpenOptions = {
                    statsExpanded = false
                    setPanelExpanded(true)
                },
                onStart = { gateAutoStart(previewRouteId ?: routeId) },
                onPause = viewModel::pauseRecording,
                onResume = viewModel::resumeRecording,
                onStop = { showStopConfirm = true },
                onAddRoute = onAddRoute,
                onClearRoute = { previewRouteId = null },
                selectedSportType = state.sportType,
                onSportSelected = { type -> viewModel.selectSportType(type) },
                onShowSportFilter = { showSportFilterSheet = true },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = statsExpandProgress
                        scaleX = fromScaleX + (1f - fromScaleX) * p
                        scaleY = fromScaleY + (1f - fromScaleY) * p
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = cardLeft * (1f - p)
                        translationY = cardTop * (1f - p)
                        alpha = p
                    },
                cornerRadius = corner
            )
        }

        // PART 3: full-screen review form shown once a Stop is confirmed
        // and the service has actually finished persisting it (see the
        // stopRequested/summarySnapshot effect above) — replaces the old
        // behavior of exiting the screen immediately on Stop. This form
        // allows the user to review stats and save/discard.
        // "Kembali" does NOT call onExit(): the user stays on this same
        // screen, which is now back to the two-button IDLE state.
        summarySnapshot?.let { summary ->
            val publishViewModel: com.nyasar.app.ui.publish.PublishViewModel = viewModel()
            val canPublishNow = publishViewModel.canPublish
            PostRecordingForm(
                summary = summary,
                speedUnit = speedUnit,
                canPublish = canPublishNow,
                onSave = { title, _, sportType, difficulty, diffDesc, trailType, description, isPublic ->
                    // "Save = publish" (konsep 2026-09): ONE call — local save
                    // first, auto-backup, then publish (or offline-queue).
                    // The screen pops right after the local save commits
                    // (onSaved) — the upload never blocks the UI.
                    val savedActivityId = summary.activityId
                    if (savedActivityId != null) {
                    publishViewModel.saveAndPublish(
                        activityId = savedActivityId,
                        title = title,
                        sportType = sportType,
                        difficulty = difficulty,
                        difficultyDescription = diffDesc,
                        trailType = trailType,
                        description = description,
                        isPublic = isPublic
                    ) { _ ->
                        summarySnapshot = null
                        previewRouteId = null
                    }
                    } else {
                        // Defensive (snapshot contract guarantees non-null) —
                        // never strand the user on a dead review form.
                        summarySnapshot = null
                        previewRouteId = null
                    }
                },
                onSaveDraft = { title, sportType, difficulty, diffDesc, trailType, description, isPublic ->
                    val savedActivityId = summary.activityId
                    if (savedActivityId != null) {
                        // Wikiloc-style draft: save + backup, publish DEFERRED
                        // until the user opens it from History.
                        publishViewModel.saveAsDraft(
                            activityId = savedActivityId,
                            title = title,
                            sportType = sportType,
                            difficulty = difficulty,
                            difficultyDescription = diffDesc,
                            trailType = trailType,
                            description = description,
                            isPublic = isPublic
                        )
                    }
                    summarySnapshot = null
                    previewRouteId = null
                },
                onDiscard = {
                    viewModel.discardRecording(summary.activityId)
                    summarySnapshot = null
                    previewRouteId = null
                },
                onBack = {
                    summarySnapshot = null
                    previewRouteId = null
                }
            )

            // Poin 6 (v0.9.2): dialog non-blocking "rute serupa" — muncul
            // sebelum save+publish berjalan; form review tetap di belakang.
            // "Tetap Simpan" melanjutkan alur, "Batal" menutup prompt
            // tanpa menyimpan apa pun (user tetap di form).
            val duplicatePrompt by publishViewModel.duplicatePrompt.collectAsState()
            duplicatePrompt?.let { prompt ->
                AlertDialog(
                    onDismissRequest = { publishViewModel.dismissDuplicatePrompt() },
                    title = { Text(stringResource(R.string.duplicate_route_prompt_title)) },
                    text = {
                        Text(
                            stringResource(
                                R.string.duplicate_route_prompt_message,
                                com.nyasar.app.util.SpeedUtils.formatDistanceWithUnit(
                                    prompt.distanceMeters, speedUnit
                                ),
                                prompt.routeName
                            )
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { prompt.onConfirm() }) {
                            Text(stringResource(R.string.duplicate_route_prompt_confirm))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { publishViewModel.dismissDuplicatePrompt() }) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                )
            }
        }
    }

    // Same threshold spirit as the "Belum bergerak?" stop guard: mention
    // the live distance only once it's meaningful (>50 m) — below that the
    // number makes the reminder feel naggy instead of reassuring.
    val exitConfirmMessage =
        if (state.distanceMeters > 50.0) {
            stringResource(
                R.string.exit_confirm_message_with_distance,
                com.nyasar.app.util.SpeedUtils.formatDistanceWithUnit(
                    state.distanceMeters, speedUnit
                )
            )
        } else stringResource(R.string.exit_confirm_message)

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text(stringResource(R.string.exit_confirm_title)) },
            text = { Text(exitConfirmMessage) },
            confirmButton = {
                TextButton(onClick = {
                    showExitConfirm = false
                    // Immediate positive feedback that leaving did NOT stop
                    // the recording — the status-bar chip is the only other
                    // proof and it is off-screen by the time the user asks
                    // themselves "eh, masih jalan ga rekamannya?".
                    android.widget.Toast.makeText(
                        notifContext,
                        notifContext.getString(R.string.exit_recording_background_notice),
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    onExit()
                }) { Text(stringResource(R.string.exit_confirm_exit)) }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) {
                    Text(stringResource(R.string.exit_confirm_stay))
                }
            }
        )
    }

    if (showSportFilterSheet) {
        SportFilterSheet(
            selectedSport = SportType.fromString(state.sportType),
            onSelectSport = { type ->
                viewModel.selectSportType(type)
                showSportFilterSheet = false
            },
            onDismiss = { showSportFilterSheet = false }
        )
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

    // P3J §6 fix: Stop used to end the recording immediately on a single
    // tap — no protection against an accidental press, unlike RecoveryDialog
    // below which already required a deliberate choice for the
    // crash-recovery case. This closes that gap for the everyday "I meant
    // to tap Pause" case too, without touching what happens after the user
    // actually confirms (still the exact same viewModel.stopRecording() +
    // onExit() call as before).
    if (showStopConfirm) {
        AlertDialog(
            onDismissRequest = { showStopConfirm = false },
            title = { Text(stringResource(R.string.stop_confirm_title)) },
            text = { Text(stringResource(R.string.stop_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showStopConfirm = false
                    // Check if user never moved before actually stopping.
                    // Distance-only check (no elapsed-time qualifier): a
                    // start→stop within a few seconds used to bypass this
                    // guard entirely and persist an empty "0m01s / 0.00 km"
                    // activity. Now ANY stop below 5m total distance gets
                    // the "Belum bergerak?" choice first.
                    val totalDistance = state.distanceMeters
                    if (totalDistance < RecordingService.NOT_MOVING_DISTANCE_THRESHOLD_METERS) {
                        showNotMovingFromStop = true
                    } else {
                        stopRequested = true
                        pendingStopSnapshot = state
                        viewModel.stopRecording()
                    }
                }) { Text(stringResource(R.string.stop_and_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirm = false }) { Text(stringResource(R.string.cancel_btn)) }
            }
        )
    }

    // "Belum bergerak?" prompt: shown when (a) auto-pause fires but the
    // user never moved (distance < 5m), OR (b) user taps Finish while
    // distance is still < 5m. Non-blocking — recording continues in the
    // background. "Buang" stops + deletes the activity.
    val showNotMovingDialog = state.showNotMovingPrompt || showNotMovingFromStop
    if (showNotMovingDialog) {
        AlertDialog(
            onDismissRequest = {
                if (showNotMovingFromStop) {
                    showNotMovingFromStop = false
                } else {
                    viewModel.dismissNotMovingPrompt()
                }
            },
            title = { Text(stringResource(R.string.not_moving_title)) },
            text = {
                Text(stringResource(R.string.not_moving_message))
            },
            confirmButton = {
                TextButton(onClick = {
                    if (showNotMovingFromStop) {
                        showNotMovingFromStop = false
                    } else {
                        viewModel.dismissNotMovingPrompt()
                    }
                }) { Text(stringResource(R.string.continue_recording)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showNotMovingFromStop = false
                    viewModel.discardNotMoving()
                    onExit()
                }) { Text(stringResource(R.string.discard)) }
            }
        )
    }

    // v7: crosshair picker — same screen the other map screens open.
    // v7 "layar terakhir": the crosshair overlay reads THIS screen's live
    // camera, so it opens at exactly the last position+zoom the user was
    // viewing — no teleport, no re-zoom.
    val crosshairTarget by com.nyasar.app.ui.waypoint.rememberCrosshairCameraState(mapInstance, showCrosshair)
    if (showCrosshair) {
        WaypointCrosshairScreen(
            cameraTarget = crosshairTarget,
            attachments = com.nyasar.app.ui.waypoint.WaypointAttachments(
                routeId = routeId,
                activityId = state.activityId
            ),
            initialLinkedRouteId = waypointContext.defaultRouteId,
            initialLinkedActivityId = waypointContext.defaultActivityId,
            onSave = { lat, lon, name, category, linkedRouteId, linkedActivityId ->
                waypointViewModel.confirmCrosshairWaypointFrom(lat, lon, name, category, null, linkedRouteId, linkedActivityId)
                showCrosshair = false
            },
            onDismiss = { showCrosshair = false }
        )
    }

    // Sheet waypoint yang sama seperti sebelumnya — Add lewat long-press,
    // Detail saat marker disentuh, Edit dari Detail. Tidak ada implementasi
    // form/detail kedua.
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
                routeId = (ctx as? com.nyasar.app.ui.waypoint.WaypointContext.Recording)?.routeId
                    ?: (ctx as? com.nyasar.app.ui.waypoint.WaypointContext.Route)?.routeId,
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

    selectedWaypoint?.let { wp ->
        val distance = userLatLng?.let {
            com.nyasar.app.navigation.GeoMath.distanceMeters(
                com.nyasar.app.navigation.LatLng(it.latitude, it.longitude),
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
            attachments = com.nyasar.app.ui.waypoint.WaypointAttachments(
                routeId = routeId,
                activityId = state.activityId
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

@Composable
fun RecoveryDialog(
    activityName: String,
    onResume: () -> Unit,
    onStopAndSave: () -> Unit,
    onDiscard: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { /* must pick one — no dismiss-to-lose-data */ },
        title = { Text(stringResource(R.string.previous_recording_active)) },
        text = { Text(stringResource(R.string.unsaved_recording_message, activityName)) },
        confirmButton = {
            TextButton(onClick = onResume) { Text(stringResource(R.string.resume_btn)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onStopAndSave) { Text(stringResource(R.string.stop_and_save)) }
                TextButton(onClick = onDiscard) { Text(stringResource(R.string.discard)) }
            }
        }
    )
}

@Composable
private fun BigStatBlock(
    value: String,
    label: String,
    compact: Boolean = false,
    isHero: Boolean = false,
    modifier: Modifier = Modifier
) {
    // Clamp fontScale so 3 big stat numbers never overlap on narrow
    // screens or when the user has system font scaling > 130%.
    // Only the stat value is clamped; the label inherits the normal
    // font scale so accessibility text elsewhere is unaffected.
    val currentDensity = LocalDensity.current
    val clampedDensity = Density(
        density = currentDensity.density,
        fontScale = currentDensity.fontScale.coerceAtMost(1.15f)
    )
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides clampedDensity) {
            // Live stats tick via the shared AnimatedStatText (fast slide+
            // fade between values) so GPS updates feel continuous rather
            // than flashing — same animation family as the Home pill.
            AnimatedStatText(
                value = value,
                // Angka tegas ala referensi: tabular figures (lebar digit
                // sama, jadi "00:59" tidak bergeser saat detik naik dan kolom
                // statistik tetap rata), tracking lebih rapat, dan metrik
                // utama satu tingkat lebih besar. Ukuran metrik samping
                // sengaja tidak dinaikkan: kolom waktu hanya selebar ~100dp,
                // "00:00:00" di atas headlineMedium sudah mentok di sana.
                style = (if (compact) MaterialTheme.typography.titleLarge
                         else MaterialTheme.typography.headlineMedium).copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    letterSpacing = (-0.5).sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            // Label Title Case biasa, seperti kartu Strava: bobot visual
            // sepenuhnya milik angka.
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Tombol sisi kontrol rekam — lingkaran berwarna tipis (bukan solid) dengan
 * label kecil di bawahnya, mengikuti anatomi kontrol bawah Strava. Dipakai
 * untuk tombol sekunder di state JEDA; state IDLE memakai ukuran, warna, dan
 * jarak label yang sama persis supaya ketiganya terbaca sebagai satu keluarga
 * tombol (sebelumnya state IDLE pakai lingkaran solid, state JEDA pakai pill
 * selebar layar — tombol yang fungsinya sama terlihat seperti dua aplikasi).
 */
@Composable
private fun ControlCircle(
    onClick: () -> Unit,
    containerColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    label: String? = null,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Box(
            modifier = Modifier
                .size(size)
                .pressScale(interaction)
                .clip(CircleShape)
                .background(containerColor)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) { content() }
        if (label != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 104.dp)
            )
        }
    }
}

/**
 * Tombol utama (Start / Jeda / Lanjutkan) — 88dp, warna primary, ikon besar.
 * Satu komponen untuk ketiga state supaya perpindahan Start→Jeda→Lanjutkan
 * terasa sebagai perubahan state pada tombol yang sama, bukan tiga tombol
 * berbeda. `pulse` hanya menambah denyut napas saat idle/jeda.
 */
@Composable
private fun HeroControl(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    pulse: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    // Transisi dibuat tanpa syarat (bukan `if (pulse)`) supaya urutan
    // komposisi tetap stabil saat flag berubah; saat pulse=false target
    // sama dengan nilai awal sehingga tidak ada gerak.
    // State-nya sengaja TIDAK dibaca lewat `by` di body: nilainya dibaca di
    // graphicsLayer (fase draw), jadi animasi 900ms tetap jalan mulus tanpa
    // merekomposisi tombol ini tiap frame.
    val pulseScale = androidx.compose.animation.core.rememberInfiniteTransition(label = "heroPulse").animateFloat(
        initialValue = 1f,
        targetValue = if (pulse) 1.03f else 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                900,
                easing = androidx.compose.animation.core.FastOutSlowInEasing
            ),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "heroPulseScale"
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier
                .size(80.dp)
                // Bayangan dilepas dari tombol lain: aksen oranye ini harus
                // terbaca "melayang" di atas sheet, bukan menempel rata.
                .shadow(elevation = 10.dp, shape = CircleShape)
                .graphicsLayer {
                    scaleX = pulseScale.value
                    scaleY = pulseScale.value
                }
                .pressScale(interaction, pressedScale = 0.92f),
            interactionSource = interaction,
            colors = IconButtonDefaults.filledIconButtonColors(
                // Aksen rekam, bukan `primary`: sage di atas kartu gelap
                // terbaca sebagai tombol nonaktif (lihat RecordAccent).
                // Ikon putih di atas oranye, seperti tombol utama Strava.
                containerColor = com.nyasar.app.ui.theme.RecordAccent,
                contentColor = Color.White
            )
        ) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(34.dp))
        }
        if (label != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 104.dp)
            )
        }
    }
}

@Composable
private fun RecordingControls(
    status: RecordingStatus,
    routeName: String?,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onAddRoute: () -> Unit,
    onClearRoute: (() -> Unit)? = null,
    selectedSportType: String = "UNSPECIFIED",
    onSportSelected: (com.nyasar.app.recording.SportType) -> Unit = {},
    onShowSportFilter: () -> Unit = {}
) {
    val sportType = com.nyasar.app.recording.SportType.fromString(selectedSportType)

    // State swaps (Start <-> Pause <-> Resume/Finish) crossfade+scale
    // through the shared motion tokens instead of hard-cutting between
    // completely different layouts; the default SizeTransform also
    // animates the height change between them.
    AnimatedContent(
        targetState = status,
        transitionSpec = {
            (fadeIn(animationSpec = NyasarMotion.enter()) +
                scaleIn(initialScale = 0.94f, animationSpec = NyasarMotion.enter()))
                .togetherWith(
                    fadeOut(animationSpec = NyasarMotion.exit()) +
                        scaleOut(targetScale = 0.94f, animationSpec = NyasarMotion.exit())
                )
        },
        label = "recordingControls"
    ) { controlStatus ->
    when (controlStatus) {
        // Spec PART 3 STATE 1: exactly two labeled buttons, always both
        // visible regardless of whether a track is attached — "Pilih
        // Jalur" is how you attach one, not something that disappears
        // once you have. No Stop/Pause/Resume/third button here at all.
        RecordingStatus.IDLE -> {
            // Kolom eksplisit: content lambda AnimatedContent itu BoxScope, jadi
            // dua saudara (baris nama jalur + baris tombol) MENUMPUK di tengah.
            // Itulah sebabnya nama jalur panjang tergambar di belakang tombol
            // Start dan terbaca terpotong dua bagian ("argo kelam k...dal tok")
            // padahal teksnya utuh satu baris. Column ini yang menegakkan
            // urutan nama -> jeda -> tombol.
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            // Nama jalur sebagai pill: lebar dibatasi 92% sheet dan teks
            // di-ellipsis DI DALAMNYA, jadi nama panjang tidak pernah menyentuh
            // tombol samping dan batas potongnya terlihat disengaja.
            routeName?.let { name ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(0.92f)
                ) {
                    Row(
                        modifier = Modifier.padding(
                            start = 10.dp,
                            end = if (onClearRoute != null) 2.dp else 10.dp,
                            top = 2.dp,
                            bottom = 2.dp
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.Route,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (onClearRoute != null) {
                            IconButton(onClick = onClearRoute, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.detach_route_cd),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            // Tiga kolom: jenis olahraga | Start | tambah rute.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Sport button (bottom-left) — press-scale circle, and the
                // icon crossfade+zooms when the user picks a different sport
                // from the filter sheet instead of hard-swapping.
                val sportInteraction = remember { MutableInteractionSource() }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable(
                        interactionSource = sportInteraction,
                        indication = null,
                        onClick = onShowSportFilter
                    )
                ) {
                    // Tombol olahraga gaya Strava: lingkaran sisi 56dp;
                    // saat olahraga dipilih ia berwarna aksen rekam lembut
                    // dengan lencana centang kecil di ujung atas.
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .pressScale(sportInteraction)
                            .clip(CircleShape)
                            .background(
                                if (sportType == com.nyasar.app.recording.SportType.UNSPECIFIED)
                                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
                                else com.nyasar.app.ui.theme.RecordAccent.copy(alpha = 0.20f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = sportType,
                            transitionSpec = {
                                (fadeIn(animationSpec = NyasarMotion.fast()) +
                                    scaleIn(initialScale = 0.6f, animationSpec = NyasarMotion.fast()))
                                    .togetherWith(
                                        fadeOut(animationSpec = NyasarMotion.exit()) +
                                            scaleOut(targetScale = 0.6f, animationSpec = NyasarMotion.exit())
                                    )
                            },
                            label = "sportIcon"
                        ) { animatedSport ->
                            Icon(
                                // "?" terasa seperti tombol bantuan; plus
                                // netral membaca "belum dipilih, tap untuk
                                // memilih" — labelnya tetap "Tidak
                                // ditentukan" sampai user memilih jenis.
                                if (animatedSport == com.nyasar.app.recording.SportType.UNSPECIFIED) Icons.Outlined.Add
                                else animatedSport.icon,
                                contentDescription = stringResource(R.string.select_sport_cd),
                                tint = if (animatedSport == com.nyasar.app.recording.SportType.UNSPECIFIED)
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                else com.nyasar.app.ui.theme.RecordAccent,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        if (sportType != com.nyasar.app.recording.SportType.UNSPECIFIED) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 2.dp, end = 2.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(com.nyasar.app.ui.theme.RecordAccent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    AnimatedContent(
                        targetState = sportType,
                        transitionSpec = {
                            fadeIn(animationSpec = NyasarMotion.fast())
                                .togetherWith(fadeOut(animationSpec = NyasarMotion.exit()))
                        },
                        label = "sportLabel"
                    ) { animatedSport ->
                        // Label olahraga teks polos di bawah tombol, seperti
                        // "Berlari" pada layar rekam Strava.
                        Text(
                            stringResource(animatedSport.labelRes),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 104.dp)
                        )
                    }
                }
                
                // Start button (center)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Tombol utama: denyut napas halus mengundang tap saat
                    // idle — detail gerak yang sama dengan referensi, tanpa
                    // mengubah ukuran tombolnya sendiri.
                    HeroControl(
                        icon = Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.start_recording),
                        onClick = onStart,
                        pulse = true
                    )
                }
                
                // Add Route button (bottom-right) — same press feedback as
                // the sport button so both side controls feel identical.
                val addRouteInteraction = remember { MutableInteractionSource() }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable(
                        interactionSource = addRouteInteraction,
                        indication = null,
                        onClick = onAddRoute
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .pressScale(addRouteInteraction)
                            .clip(CircleShape)
                            // Nada redup (permukaan tertinggi dengan alpha 0.55,
                            // ikon onSurfaceVariant): sebelumnya lingkaran ini
                            // hampir seterang tombol rekam sehingga layar punya
                            // dua pusat perhatian.
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Route,
                            contentDescription = stringResource(R.string.pick_route_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.add_route_label),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.widthIn(max = 68.dp)
                    )
                }
            }
            }
        }
        // Spec PART 3 STATE 2: ONLY Pause. Stop is deliberately absent
        // here — the previous build showed both, which is exactly the
        // "gampang salah pencet Stop sambil jalan" risk the spec calls
        // out. Selesaikan only becomes reachable from PAUSED below.
        RecordingStatus.RECORDING -> {
            // Tombol primary yang sama dengan Start (88dp, warna primary),
            // hanya ikonnya berganti — transisi Start→Jeda terbaca sebagai
            // perubahan state, bukan tombol lain yang muncul.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                HeroControl(
                    icon = Icons.Default.Pause,
                    contentDescription = stringResource(R.string.pause_recording),
                    onClick = onPause
                )
            }
        }
        // Spec PART 3 STATE 3: Lanjutkan + Selesaikan, side by side.
        RecordingStatus.PAUSED -> {
            // Dua lingkaran berlabel, gaya yang sama persis dengan IDLE:
            // lanjutkan tetap tombol utama 88dp, selesai jadi lingkaran
            // sekunder 64dp bernada error. Sebelumnya state ini memakai dua
            // pill selebar layar — tombol yang sama terlihat beda fungsi.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeroControl(
                    icon = Icons.Default.PlayArrow,
                    contentDescription = stringResource(R.string.continue_recording),
                    onClick = onResume,
                    label = stringResource(R.string.continue_recording)
                )
                ControlCircle(
                    onClick = onStop,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    label = stringResource(R.string.finish_recording)
                ) {
                    Icon(
                        Icons.Default.Stop,
                        contentDescription = stringResource(R.string.finish_recording),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
        // STOPPED never reaches here — RecordingScreen normalizes it to
        // IDLE before calling this (see effectiveStatus).
        else -> {}
    }
    }
}

/**
 * Strava-style FULL-SCREEN stats overlay for an in-progress recording.
 * One scrollable page: a huge hero timer (Strava's record-page anatomy),
 * the primary distance row, then every stat Nyasar tracks in aligned
 * 2-column groups — moving time, current/avg/max speed, pace, elevation
 * gain/loss, max/min elevation, GPS points recorded. Max/min elevation and
 * max speed are display-layer reductions over data that already exists
 * (same pattern as RecordingSummaryOverlay); nothing new is tracked here.
 * The live recording controls ride along at the bottom so expanding never
 * strands the session, and every value keeps the shared AnimatedStatText
 * live-tick animation.
 */
@Composable
private fun RecordingStatsOverlay(
    state: RecordingUiState,
    speedUnit: String,
    status: RecordingStatus,
    routeName: String?,
    onCollapse: () -> Unit,
    onOpenOptions: () -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onAddRoute: () -> Unit,
    onClearRoute: (() -> Unit)?,
    selectedSportType: String,
    onSportSelected: (com.nyasar.app.recording.SportType) -> Unit,
    onShowSportFilter: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 0.dp
) {
    val elevations = remember(state.recordedTrack) { state.recordedTrack.mapNotNull { it.elevationM } }
    // Short unit label for the speed grid ("km/h" or "mph") — see
    // SpeedUtils.speedValue.
    val speedUnitLabel = stringResource(
        if (speedUnit == "mph") R.string.speed_unit_mph else R.string.speed_unit_kmh
    )
    val sportMetric = SportType.fromString(state.sportType).primaryMetric
    val splitUnit = if (speedUnit == "mph") "mi" else "km"
    val centerLabel: String
    val centerValue: String
    when (sportMetric) {
        ShareMetric.SPEED -> {
            centerLabel = stringResource(R.string.recording_stat_avg_speed_label, speedUnitLabel)
            centerValue = com.nyasar.app.util.SpeedUtils.speedValue(state.avgSpeedKmh, speedUnit, 1)
        }
        ShareMetric.SWIM_PACE -> {
            centerLabel = stringResource(R.string.share_stat_pace_100m)
            centerValue = com.nyasar.app.recording.SportMetrics
                .formatPacePer100m(state.distanceMeters, state.movingTimeMs)
                .substringBefore(" ")
        }
        ShareMetric.ROW_PACE -> {
            centerLabel = stringResource(R.string.share_stat_pace_500m)
            centerValue = com.nyasar.app.recording.SportMetrics
                .formatPacePer500m(state.distanceMeters, state.movingTimeMs)
                .substringBefore(" ")
        }
        else -> {
            centerLabel = stringResource(R.string.recording_stat_avg_split, splitUnit)
            centerValue = com.nyasar.app.util.SpeedUtils
                .formatPace(state.avgSpeedKmh, speedUnit)
                .substringBefore(" ")
        }
    }
    // Split per km langsung dari jejak yang sedang direkam — bar abu-abu
    // bawah mengikuti jumlah split nyata (placeholder 3 bar sebelum 1 km).
    val liveSplits = remember(state.recordedTrack) {
        if (state.recordedTrack.size < 2) emptyList()
        else com.nyasar.app.ui.components.computeSplits(
            state.recordedTrack.mapIndexed { index, point ->
                com.nyasar.app.data.db.ActivityPointEntity(
                    activityId = "",
                    sequence = index,
                    lat = point.lat,
                    lon = point.lon,
                    elevationM = point.elevationM,
                    speedMps = null,
                    accuracyMeters = 0f,
                    timestampMs = point.timestampEpochMs ?: 0L
                )
            }
        )
    }
    val scrimInteraction = remember { MutableInteractionSource() }
    Surface(
        // Strava: ketuk di mana saja di luar tombol/kontrol untuk menutup
        // statistik penuh. Tombol (ciutkan, gear) dan kontrol rekam punya
        // clickable sendiri, jadi ketukan di situ tidak ikut menutup.
        modifier = modifier.clickable(
            interactionSource = scrimInteraction,
            indication = null,
            onClick = onCollapse
        ),
        shape = RoundedCornerShape(cornerRadius),
        color = LocalFeedCard.current,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(Modifier.fillMaxSize()) {
            var statsViewportPx by remember { mutableStateOf(0) }
            val statsDensity = LocalDensity.current
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { statsViewportPx = it.height }
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScrollCompat()
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = with(statsDensity) { statsViewportPx.toDp() })
                            .statusBarsPadding()
                            .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                    // Baris atas ala Strava: ciutkan di kiri, timer besar di
                    // tengah, gear di kanan.
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val collapseInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onCollapse,
                            modifier = Modifier.size(48.dp).pressScale(collapseInteraction),
                            interactionSource = collapseInteraction
                        ) {
                            Icon(
                                Icons.Outlined.CloseFullscreen,
                                contentDescription = stringResource(R.string.collapse_stats_cd),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Box(
                            Modifier.weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedStatText(
                                value = formatDuration(state.elapsedTimeMs),
                                style = MaterialTheme.typography.displayMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                    letterSpacing = (-0.5).sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        val overlayGearInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onOpenOptions,
                            modifier = Modifier.size(48.dp).pressScale(overlayGearInteraction),
                            interactionSource = overlayGearInteraction
                        ) {
                            Icon(
                                Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.rec_options_cd),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(28.dp))

                    // Metrik tengah (pace / split / kecepatan), besar di tengah.
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AnimatedStatText(
                            value = centerValue,
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                                letterSpacing = (-1).sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            centerLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(40.dp))

                    // Jarak — hero kedua, besar di tengah.
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AnimatedStatText(
                            value = "%.2f".format(state.distanceMeters / 1000.0),
                            style = MaterialTheme.typography.displayLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                                letterSpacing = (-1).sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.stat_distance) + " (km)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(36.dp))

                    // Bar split ala Strava: bar abu-abu membulat, sama lebar.
                    val barCount = liveSplits.size.coerceIn(0, 12).let { if (it == 0) 3 else it }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        repeat(barCount) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.recording_split_label, splitUnit),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(28.dp))

                    // Speed group — divider + both rows move as ONE section
                    // so SpaceBetween spreads whole groups, not rows.
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Spacer(Modifier.height(20.dp))
                        Row(Modifier.fillMaxWidth()) {
                            // Numeric value only; the unit lives in the
                            // label as the localized SHORT form — the full
                            // "km/h" inside a titleLarge value ellipsized
                            // to "0.0 k…" in a third-width column (2026-09
                            // narrow-screen report). Labels: Speed (km/h).
                            BigStatBlock(
                                com.nyasar.app.util.SpeedUtils.speedValue(state.currentSpeedKmh, speedUnit, 1),
                                stringResource(R.string.recording_stat_speed) +
                                    " (" + speedUnitLabel + ")",
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            BigStatBlock(
                                com.nyasar.app.util.SpeedUtils.speedValue(state.avgSpeedKmh, speedUnit, 1),
                                stringResource(R.string.recording_stat_avg_speed) +
                                    " (" + speedUnitLabel + ")",
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            BigStatBlock(
                                com.nyasar.app.util.SpeedUtils.speedValue(state.maxSpeedKmh, speedUnit, 1),
                                stringResource(R.string.recording_stat_max_speed) +
                                    " (" + speedUnitLabel + ")",
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(Modifier.fillMaxWidth()) {
                            BigStatBlock(
                                com.nyasar.app.util.SpeedUtils.formatPace(state.avgSpeedKmh, speedUnit),
                                stringResource(R.string.pace),
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            BigStatBlock(
                                formatDuration(state.movingTimeMs),
                                stringResource(R.string.recording_stat_moving_time),
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            BigStatBlock(
                                state.pointCount.toString(),
                                stringResource(R.string.recording_stat_gps_points),
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    // Elevation group — gain / loss / max / min (max & min
                    // derived from the same recordedTrack points the map
                    // draws), also one section: divider + both rows.
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Spacer(Modifier.height(20.dp))
                        Row(Modifier.fillMaxWidth()) {
                            BigStatBlock(
                                state.elevationGainM.roundToInt().toString(),
                                stringResource(R.string.stat_elev_gain_up) + " (m)",
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            BigStatBlock(
                                state.elevationLossM.roundToInt().toString(),
                                stringResource(R.string.stat_elev_gain_down) + " (m)",
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(Modifier.fillMaxWidth()) {
                            BigStatBlock(
                                elevations.maxOrNull()?.roundToInt()?.toString() ?: "-",
                                stringResource(R.string.stat_max_elevation) + " (m)",
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            BigStatBlock(
                                elevations.minOrNull()?.roundToInt()?.toString() ?: "-",
                                stringResource(R.string.stat_min_elevation) + " (m)",
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            }

            // Lembar kontrol menempel bawah, sudut atas membulat + handle,
            // sama seperti kartu kontrol di layar ringkas.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(topStart = NyasarRadius.lg, topEnd = NyasarRadius.lg),
                color = LocalFeedCard.current,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Column(Modifier.navigationBarsPadding()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .width(40.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                        )
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                    ) {
                        RecordingControls(
                            status = status,
                            routeName = routeName,
                            onStart = onStart,
                            onPause = onPause,
                            onResume = onResume,
                            onStop = onStop,
                            onAddRoute = onAddRoute,
                            onClearRoute = onClearRoute,
                            selectedSportType = selectedSportType,
                            onSportSelected = onSportSelected,
                            onShowSportFilter = onShowSportFilter
                        )
                    }
                }
            }
        }
    }
}

/**
 * Spec PART 3 STATE 4. Reads only fields RecordingUiState already tracks
 * (distance/duration/movingTime/elevationGain/elevationLoss) plus max/min
 * elevation, derived here from the same recordedTrack points already used
 * to draw the live line — not a new tracked stat, just a display-layer
 * reduction over data that already exists. Shown/omitted individually per
 * spec ("jika tersedia").
 */
@Composable
private fun RecordingSummaryOverlay(summary: RecordingUiState, onBack: () -> Unit) {
    val elevations = remember(summary.recordedTrack) { summary.recordedTrack.mapNotNull { it.elevationM } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(
            Modifier.fillMaxSize().padding(24.dp).verticalScrollCompat(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.recording_finished), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(32.dp))

            SummaryRow(stringResource(R.string.stat_distance), "%.2f km".format(summary.distanceMeters / 1000.0))
            SummaryRow(stringResource(R.string.stat_duration), formatDuration(summary.elapsedTimeMs))
            if (summary.movingTimeMs > 0) {
                SummaryRow(stringResource(R.string.stat_walking_time), formatDuration(summary.movingTimeMs))
            }
            SummaryRow(stringResource(R.string.stat_elev_gain_up), "+${summary.elevationGainM.roundToInt()} m")
            SummaryRow(stringResource(R.string.stat_elev_gain_down), "-${summary.elevationLossM.roundToInt()} m")
            elevations.maxOrNull()?.let { SummaryRow(stringResource(R.string.stat_max_elevation), "${it.roundToInt()} m") }
            elevations.minOrNull()?.let { SummaryRow(stringResource(R.string.stat_min_elevation), "${it.roundToInt()} m") }

            Spacer(Modifier.height(40.dp))
            Button(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(stringResource(R.string.back_to_recording), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Modifier.verticalScrollCompat(): Modifier =
    this.then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))

/** Straying more than this from the attached route raises the hint. Wide
 *  on purpose: a forest trail's own GPX is noisy and a phone's GPS wanders
 *  ±10–15 m under canopy, so a tight threshold would cry wolf. */
private const val OFF_ROUTE_THRESHOLD_METERS = 60.0

/** "120 m" / "1,4 km" — coarse on purpose (rounded to 10 m): the hint is a
 *  nudge, not a measurement, and a jittering "117 m→123 m→118 m" reads as
 *  broken rather than informative. */
private fun formatOffRouteDistance(meters: Double): String =
    if (meters < 1000.0) "${((meters / 10.0).roundToInt() * 10)} m"
    else "%.1f km".format(meters / 1000.0)

/**
 * Master switch layanan lokasi sebagai state, bukan panggilan sistem yang
 * diulang: dibaca sekali saat pertama tampil, lalu disegarkan setiap layar
 * kembali fokus — persis momen user pulang dari Settings setelah menyalakan
 * lokasi. Sebelumnya dicek di body composable, yang berarti 6 binder call per
 * recomposition (dan layar ini sempat merekomposisi 16x/detik karena heading).
 */
@Composable
private fun rememberLocationServicesEnabled(check: () -> Boolean): Boolean {
    val lifecycleOwner = LocalLifecycleOwner.current
    val enabled = remember { mutableStateOf(check()) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enabled.value = check()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return enabled.value
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
