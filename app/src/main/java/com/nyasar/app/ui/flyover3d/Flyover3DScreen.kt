package com.nyasar.app.ui.flyover3d

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nyasar.app.R
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.map.StyleVariant
import com.nyasar.app.map.providers.MapTilerProvider
import com.nyasar.app.ui.components.FlyoverController
import com.nyasar.app.ui.components.FlyoverStatsCard
import com.nyasar.app.ui.components.NyasarMapView
import com.nyasar.app.ui.theme.NyasarElevation
import com.nyasar.app.ui.theme.NyasarRadius
import com.nyasar.app.ui.theme.RecordAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Flyover 3D: peta satelit MapTiler dengan kamera miring 3D + ekspor MP4.
 *
 * Sengaja memakai MapView native (MapLibre Android) yang sama dengan Flyover
 * biasa — jalur WebView/WebGL yang dipakai sebelumnya tetap hitam di sebagian
 * GPU Android. Peta satelitnya memakai gaya "satellite" MapTiler, sama dengan
 * tombol lapisan Satelit di peta utama.
 */
@Composable
fun Flyover3DScreen(
    track: List<TrackPoint>,
    title: String?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val controller = remember { FlyoverController() }
    val provider = remember { MapTilerProvider() }
    val hasKey = remember { provider.isConfigured() }
    val hasTrack = track.size >= 2

    var exporting by remember { mutableStateOf(false) }
    val exportingHolder = remember { mutableStateOf(false) }
    var resultFile by remember { mutableStateOf<File?>(null) }

    // Layar penuh imersif + layar tetap menyala selama Flyover 3D terbuka.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        val insets = window?.let { WindowCompat.getInsetsController(it, view) }
        insets?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            insets?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (exportingHolder.value) {
                FlyoverExportService.stop(context)
                exportingHolder.value = false
            }
        }
    }

    // Terima hasil rekaman dari service.
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    FlyoverExportService.ACTION_DONE -> {
                        exporting = false
                        exportingHolder.value = false
                        val path = intent.getStringExtra(FlyoverExportService.EXTRA_PATH)
                        if (path != null) resultFile = File(path)
                    }
                    FlyoverExportService.ACTION_ERROR -> {
                        exporting = false
                        exportingHolder.value = false
                        Toast.makeText(
                            context,
                            context.getString(R.string.flyover_3d_record_error),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(FlyoverExportService.ACTION_DONE)
            addAction(FlyoverExportService.ACTION_ERROR)
        }
        ContextCompat.registerReceiver(
            context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    // Mulai Flyover otomatis saat layar terbuka. Bila peta belum siap,
    // NyasarMapView memutar ulang permintaan ini setelah gaya peta termuat.
    LaunchedEffect(hasKey, hasTrack) {
        if (hasKey && hasTrack) controller.start()
    }

    // Izin rekam layar sistem (MediaProjection).
    val captureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val out = FlyoverExportService.newOutputFile(context)
            exporting = true
            exportingHolder.value = true
            FlyoverExportService.start(context, result.resultCode, data, out.absolutePath)
            // Beri waktu MediaRecorder mulai sebelum animasi diputar ulang
            // dari awal.
            mainHandler.postDelayed({ controller.start() }, 400)
        }
    }

    // Hentikan rekaman setelah animasi + kamera penutup selesai.
    LaunchedEffect(exporting) {
        if (!exporting) return@LaunchedEffect
        snapshotFlow { controller.playing }.first { it }
        snapshotFlow { controller.playing to controller.progress }
            .first { (playing, progress) -> !playing && progress >= 0.999f }
        delay(2200)
        if (exportingHolder.value) FlyoverExportService.stop(context)
    }

    Dialog(
        onDismissRequest = { if (!exporting) onClose() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        DisposableEffect(dialogView) {
            val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
            val insets = dialogWindow?.let { WindowCompat.getInsetsController(it, dialogView) }
            insets?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insets?.hide(WindowInsetsCompat.Type.systemBars())
            dialogWindow?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            onDispose { }
        }

        Box(modifier.fillMaxSize().background(Color.Black)) {
            if (hasKey && hasTrack) {
                NyasarMapView(
                    modifier = Modifier.fillMaxSize(),
                    provider = provider,
                    styleVariant = StyleVariant.SATELLITE,
                    shared = false,
                    track = track,
                    trackColorOverride = "#FF6B2C",
                    showTrackEndpoints = true,
                    fitBoundsPaddingPx = 80,
                    flyover = controller,
                    replayKey = controller.replayKey
                )
                FlyoverStatsCard(
                    track = track,
                    progress = controller.progress,
                    title = title,
                    sportType = null,
                    speedUnit = "kmh",
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 12.dp, top = 64.dp, end = 72.dp)
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(NyasarRadius.card),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (!hasKey) R.string.flyover_3d_no_key else R.string.flyover_3d_no_track
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            if (!exporting) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                    tonalElevation = NyasarElevation.mapControlTonal,
                    shadowElevation = NyasarElevation.mapControlShadow,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 12.dp, top = 12.dp)
                        .size(44.dp)
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.flyover_3d_close_cd),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (hasKey && hasTrack && !exporting) {
                Flyover3DControlBar(
                    controller = controller,
                    onExport = {
                        val mgr = context.getSystemService(MediaProjectionManager::class.java)
                        if (mgr != null) {
                            captureLauncher.launch(mgr.createScreenCaptureIntent())
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .fillMaxWidth()
                )
            }

            resultFile?.let { file ->
                AlertDialog(
                    onDismissRequest = { resultFile = null },
                    properties = DialogProperties(usePlatformDefaultWidth = true),
                    title = { Text(stringResource(R.string.flyover_3d_saved_title)) },
                    text = { Text(stringResource(R.string.flyover_3d_saved_body, file.name)) },
                    confirmButton = {
                        TextButton(onClick = {
                            shareVideo(context, file, title)
                            resultFile = null
                        }) {
                            Text(stringResource(R.string.flyover_3d_share))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { resultFile = null }) {
                            Text(stringResource(R.string.flyover_3d_close))
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun Flyover3DControlBar(
    controller: FlyoverController,
    onExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progressLabel = stringResource(R.string.flyover_progress_cd)
    Surface(
        shape = RoundedCornerShape(NyasarRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
        tonalElevation = NyasarElevation.mapControlTonal,
        shadowElevation = NyasarElevation.mapControlShadow,
        modifier = modifier
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(start = 4.dp, end = 8.dp)
            ) {
                IconButton(onClick = { controller.togglePlay() }) {
                    Icon(
                        imageVector = if (controller.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(
                            if (controller.playing) R.string.flyover_pause_cd else R.string.flyover_play_cd
                        ),
                        tint = RecordAccent
                    )
                }
                Surface(
                    shape = RoundedCornerShape(NyasarRadius.pill),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.clickable { controller.cycleSpeed() }
                ) {
                    Text(
                        text = "${controller.speed.toInt()}x",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { controller.reCenter() }) {
                    Icon(
                        Icons.Outlined.MyLocation,
                        contentDescription = stringResource(R.string.flyover_recenter_cd),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                TextButton(onClick = onExport) {
                    Icon(
                        Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.flyover_3d_export))
                }
            }
            Slider(
                value = controller.progress,
                onValueChange = { controller.seek(it) },
                valueRange = 0f..1f,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .semantics { contentDescription = progressLabel }
            )
        }
    }
}

private fun shareVideo(context: Context, file: File, title: String?) {
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull() ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(
        intent,
        context.getString(R.string.flyover_3d_share_chooser, title.orEmpty().trim())
    )
    if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(chooser) }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
