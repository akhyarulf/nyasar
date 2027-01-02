package com.nyasar.app.ui.flyover3d

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color as AndroidColor
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.awaitCancellation
import com.nyasar.app.BuildConfig
import com.nyasar.app.R
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.ui.theme.NyasarElevation
import com.nyasar.app.ui.theme.NyasarRadius
import com.nyasar.app.ui.theme.RecordAccent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ceil

/**
 * Flyover 3D: peta satelit MapTiler dengan terrain Mapterhorn di dalam WebView
 * (MapLibre GL JS, aset lokal `assets/flyover3d/`), garis rute oranye tumbuh
 * mengikuti kamera miring 60°, plus tombol ekspor MP4 (rekam layar lewat
 * [FlyoverExportService]).
 *
 * Dipakai dari [com.nyasar.app.ui.components.FlyoverOverlay] sehingga tersedia
 * di Route Preview, Route publik, dan Activity Detail.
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

    var ready by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }
    var exporting by remember { mutableStateOf(false) }
    val exportingHolder = remember { mutableStateOf(false) }
    var resultFile by remember { mutableStateOf<File?>(null) }

    // Layar penuh imersif + layar tetap menyala selama Flyover 3D terbuka.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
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

    val webView = remember(context) { WebView(context) }
    val webViewRef = remember { arrayOfNulls<WebView>(1) }
    webViewRef[0] = webView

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
            // Beri waktu MediaRecorder mulai sebelum animasi diputar.
            mainHandler.postDelayed({
                webViewRef[0]?.evaluateJavascript(
                    "window.NyasarFlyover && window.NyasarFlyover.startExport()", null
                )
            }, 400)
        }
    }

    LaunchedEffect(webView, track) {
        errorMsg = null
        // Cadangan bila skrip halaman tidak berjalan sama sekali. Bila JS masih
        // hidup, ambil ringkasan diagnosanya (window.NyasarFlyover.diag) supaya
        // penyebabnya terbaca langsung di layar. Peta yang sudah siap juga
        // dikenali dari diag() (ready=1) seandainya callback onReady tidak sampai.
        val diagJs =
            "(window.NyasarFlyover && window.NyasarFlyover.diag) ? window.NyasarFlyover.diag() : 'diag=tidak-ada'"
        val probe = Runnable {
            if (!ready && errorMsg == null && track.size >= 2) {
                webView.evaluateJavascript(diagJs) { raw ->
                    val detail = raw.orEmpty().trim()
                        .removeSurrounding("\"")
                        .replace("\\\"", "\"")
                    Log.i("Flyover3D", "probe diag: $detail")
                    if (!ready && detail.contains("ready=1")) {
                        ready = true
                        errorMsg = null
                    }
                }
            }
        }
        val watchdog = Runnable {
            if (!ready && errorMsg == null && track.size >= 2) {
                val fallback = context.getString(R.string.flyover_3d_timeout)
                errorMsg = fallback
                Log.w("Flyover3D", "watchdog: peta belum siap setelah 12 dtk")
                webView.evaluateJavascript(diagJs) { raw ->
                    val detail = raw.orEmpty().trim()
                        .removeSurrounding("\"")
                        .replace("\\\"", "\"")
                    Log.w("Flyover3D", "watchdog diag: $detail")
                    if (!ready && detail.isNotEmpty() && detail != "null") {
                        if (detail.contains("ready=1")) {
                            ready = true
                            errorMsg = null
                        } else {
                            errorMsg = fallback + "\n\n" + detail
                        }
                    }
                }
            }
        }
        mainHandler.postDelayed(probe, 4000)
        mainHandler.postDelayed(watchdog, 12000)
        // Dibuat di dalam efek (bukan lewat remember) supaya lint melihat
        // tipe konkret Flyover3DBridge pada addJavascriptInterface.
        val bridge = Flyover3DBridge(
            readyCb = { mainHandler.post { ready = true; errorMsg = null } },
            errorCb = { msg -> mainHandler.post { errorMsg = msg } },
            stateCb = { isPlaying, _ -> mainHandler.post { playing = isPlaying } },
            exportDoneCb = {
                mainHandler.post {
                    if (exportingHolder.value) FlyoverExportService.stop(context)
                }
            }
        )
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
            // Aset Flyover ada di APK; jangan pakai cache lama WebView supaya
            // index.html/maplibre yang baru selalu dipakai setelah update.
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        webView.setBackgroundColor(AndroidColor.BLACK)
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                Log.w(
                    "Flyover3D",
                    "console[${consoleMessage?.messageLevel()}] ${consoleMessage?.message()} " +
                        "(${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()})"
                )
                return super.onConsoleMessage(consoleMessage)
            }
        }
        webView.addJavascriptInterface(bridge, "Android")
        webView.webViewClient = object : WebViewClient() {
            // Aset lokal disajikan lewat origin https (bukan file://) supaya
            // Web Worker dan fetch MapLibre GL JS berjalan normal.
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                return serveFlyoverAsset(context, request?.url)
            }

            override fun onPageFinished(v: WebView?, url: String?) {
                Log.i("Flyover3D", "page finished: $url (pts=${track.size})")
                val payload = buildPayload(context, track, title)
                v?.evaluateJavascript(
                    "window.NyasarFlyover && window.NyasarFlyover.init(" +
                        JSONObject.quote(payload) + ")",
                    null
                )
            }
        }
        webView.loadUrl(FLYOVER_URL)
        try {
            awaitCancellation()
        } finally {
            mainHandler.removeCallbacks(probe)
            mainHandler.removeCallbacks(watchdog)
        }
    }

    // Dialog layar penuh: menjamin WebView mendapat ukuran seluruh layar walau
    // komponen induk hanya setinggi blok peta (mis. peta hero 240 dp).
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
            val controller = dialogWindow?.let { WindowCompat.getInsetsController(it, dialogView) }
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            dialogWindow?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            onDispose { }
        }

        Box(modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize(),
            onRelease = { v ->
                runCatching { v.removeJavascriptInterface("Android") }
                runCatching { v.destroy() }
            }
        )

        if (!ready && errorMsg == null && track.size >= 2) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        if (!ready && errorMsg != null) {
            Surface(
                shape = RoundedCornerShape(NyasarRadius.card),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
            ) {
                Text(
                    text = errorMsg.orEmpty(),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        if (track.size < 2) {
            Text(
                text = stringResource(R.string.flyover_3d_no_track),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            )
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

        if (ready && !exporting) {
            Surface(
                shape = RoundedCornerShape(NyasarRadius.card),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                tonalElevation = NyasarElevation.mapControlTonal,
                shadowElevation = NyasarElevation.mapControlShadow,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(start = 4.dp, end = 8.dp)
                ) {
                    IconButton(onClick = {
                        webView.evaluateJavascript(
                            "window.NyasarFlyover && window.NyasarFlyover.toggle()", null
                        )
                    }) {
                        Icon(
                            imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(
                                if (playing) R.string.flyover_pause_cd else R.string.flyover_play_cd
                            ),
                            tint = RecordAccent
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(NyasarRadius.pill),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.clickable {
                            speed = when (speed) {
                                1f -> 2f
                                2f -> 4f
                                else -> 1f
                            }
                            webView.evaluateJavascript(
                                "window.NyasarFlyover && window.NyasarFlyover.setSpeed(${speed.toInt()})",
                                null
                            )
                        }
                    ) {
                        Text(
                            text = "${speed.toInt()}x",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        if (BuildConfig.MAPTILER_API_KEY.isBlank()) {
                            Toast.makeText(
                                context,
                                context.getString(R.string.flyover_3d_no_key),
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            val mgr = context.getSystemService(MediaProjectionManager::class.java)
                            if (mgr != null) {
                                captureLauncher.launch(mgr.createScreenCaptureIntent())
                            }
                        }
                    }) {
                        Icon(
                            Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.flyover_3d_export))
                    }
                }
            }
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

private const val FLYOVER_HOST = "appassets.androidplatform.net"
private const val FLYOVER_URL = "https://$FLYOVER_HOST/assets/flyover3d/index.html?v=11"

/** Sajikan file di `assets/flyover3d/` untuk URL https://appassets.androidplatform.net/assets/... */
private fun serveFlyoverAsset(context: Context, uri: Uri?): WebResourceResponse? {
    if (uri == null || uri.host != FLYOVER_HOST) return null
    val path = uri.path ?: return null
    if (!path.startsWith("/assets/")) return null
    val assetPath = path.removePrefix("/assets/")
    if (assetPath.contains("..")) return null
    val mime = when {
        assetPath.endsWith(".html") -> "text/html"
        assetPath.endsWith(".js") -> "application/javascript"
        assetPath.endsWith(".css") -> "text/css"
        assetPath.endsWith(".json") -> "application/json"
        assetPath.endsWith(".png") -> "image/png"
        assetPath.endsWith(".jpg") -> "image/jpeg"
        assetPath.endsWith(".webp") -> "image/webp"
        else -> "application/octet-stream"
    }
    val stream = runCatching { context.assets.open(assetPath) }.getOrNull() ?: return null
    val encoding = if (mime.startsWith("text/") || mime == "application/javascript" || mime == "application/json") {
        "utf-8"
    } else {
        null
    }
    val headers = mapOf("Cache-Control" to "no-store")
    return WebResourceResponse(mime, encoding, 200, "OK", headers, stream)
}

/** Jembatan JS -> Kotlin. Method dipanggil di thread WebView, jadi state
 *  Compose diubah lewat main handler. */
internal class Flyover3DBridge(
    private val readyCb: () -> Unit,
    private val errorCb: (String) -> Unit,
    private val stateCb: (Boolean, Boolean) -> Unit,
    private val exportDoneCb: () -> Unit
) {
    @JavascriptInterface
    fun onReady() {
        Log.i("Flyover3D", "js onReady")
        readyCb()
    }

    @JavascriptInterface
    fun onError(message: String?) {
        Log.w("Flyover3D", "js onError: " + message.orEmpty())
        errorCb(message.orEmpty())
    }

    @JavascriptInterface
    fun onState(playing: Boolean, done: Boolean) {
        Log.i("Flyover3D", "js onState playing=$playing done=$done")
        stateCb(playing, done)
    }

    @JavascriptInterface
    fun onFinished() = Unit

    @JavascriptInterface
    fun onLog(message: String?) {
        Log.w("Flyover3D", "js log: " + message.orEmpty())
    }

    @JavascriptInterface
    fun onExportDone() {
        exportDoneCb()
    }
}

private fun buildPayload(context: Context, track: List<TrackPoint>, title: String?): String {
    val points = JSONArray()
    val n = track.size
    if (n > 0) {
        val step = if (n <= 1200) 1 else ceil(n / 1200.0).toInt().coerceAtLeast(1)
        for (i in 0 until n step step) {
            points.put(pointArray(track[i]))
        }
        if ((n - 1) % step != 0) points.put(pointArray(track[n - 1]))
    }
    val labels = JSONObject().apply {
        put("distance", context.getString(R.string.flyover_3d_stat_distance))
        put("elevation", context.getString(R.string.flyover_3d_stat_elevation))
        put("noKey", context.getString(R.string.flyover_3d_no_key))
        put("noTrack", context.getString(R.string.flyover_3d_no_track))
        put("tiles", context.getString(R.string.flyover_3d_tiles_error))
    }
    return JSONObject().apply {
        put("title", title?.trim().orEmpty())
        put("maptilerKey", BuildConfig.MAPTILER_API_KEY)
        put("accent", "#FF6B2C")
        put("points", points)
        put("labels", labels)
    }.toString()
}

private fun pointArray(p: TrackPoint): JSONArray = JSONArray().apply {
    put(p.lat)
    put(p.lon)
    put(p.elevationM ?: JSONObject.NULL)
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
