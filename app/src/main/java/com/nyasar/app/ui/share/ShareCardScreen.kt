package com.nyasar.app.ui.share

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.nyasar.app.AppLinks
import com.nyasar.app.data.db.ActivityEntity
import com.nyasar.app.gpx.model.TrackPoint
import com.nyasar.app.data.supabase.PublishRepository
import com.nyasar.app.map.providers.TileProviderFactory
import com.nyasar.app.ui.components.AnimatedAppear
import com.nyasar.app.ui.components.Stagger
import com.nyasar.app.ui.components.pressScale
import com.nyasar.app.ui.map.MapSnapshotHelper
import com.nyasar.app.ui.theme.LocalFeedCanvas
import com.nyasar.app.ui.theme.LocalFeedCard
import com.nyasar.app.ui.theme.NyasarMotion
import com.nyasar.app.ui.theme.NyasarRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import com.nyasar.app.R
import androidx.compose.ui.res.stringResource

/**
 * Strava-like share activity screen with a HorizontalPager carousel of
 * 6 free templates. All templates are immediately usable — no subscription
 * or paywall of any kind.
 *
 * Flow: pager shows card previews → user swipes to pick template →
 * taps "Bagikan" → Android share sheet (Intent.ACTION_SEND).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ShareCardScreen(
    activity: ActivityEntity,
    trackPoints: List<TrackPoint>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val templates = ShareCardGenerator.TEMPLATES

    // Pre-generate map snapshot + all bitmaps on first composition
    var bitmaps by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    LaunchedEffect(activity.id, trackPoints.size) {
        // TWO map snapshots (both disk-cached), one per map-bearing frame:
        //   - full-bleed "map" template → the CARD's own 1080x1920 aspect.
        //     Its bitmap is drawn edge-to-edge with zero cropping, so the
        //     route overlay (full bounds → full canvas) is pixel-exact —
        //     the same 1:1 math as the History thumbnail. The previous
        //     single 1080x1344 snapshot was cover-cropped to 9:16 here,
        //     cutting 15% off each side and shifting the GPS line off its
        //     tiles ("garis GPS tidak sesuai map", 2026-09 report).
        //   - dark card's inset frame → 1080x1344 portrait, matching
        //     CARD_INSET_ASPECT in ShareCardGenerator for the same
        //     zero-crop guarantee inside the rounded inset card.
        val trackPairs = trackPoints.map { it.lat to it.lon }
        val styleUrl = TileProviderFactory.default().styleUrl()
        val fullSnapshot = withContext(Dispatchers.IO) {
            MapSnapshotHelper.generateSync(
                context = context,
                activityId = activity.id,
                trackPoints = trackPairs,
                widthPx = 1080,
                heightPx = 1920,
                styleUrl = styleUrl
            )
        }
        val insetSnapshot = withContext(Dispatchers.IO) {
            MapSnapshotHelper.generateSync(
                context = context,
                activityId = activity.id,
                trackPoints = trackPairs,
                widthPx = 1080,
                heightPx = 1344,
                styleUrl = styleUrl
            )
        }
        bitmaps = withContext(Dispatchers.Default) {
            templates.associateWith { tpl ->
                ShareCardGenerator.generate(
                    context, activity, trackPoints, tpl,
                    mapSnapshot = fullSnapshot?.bitmap,
                    mapBounds = fullSnapshot?.bounds,
                    insetSnapshot = insetSnapshot?.bitmap,
                    insetBounds = insetSnapshot?.bounds
                )
            }
        }
    }

    val pagerState = rememberPagerState(pageCount = { templates.size })

    // Link temani gambar di share sheet (resolves ONCE per screen):
    //   - aktivitas sudah ter-publish ke cloud → deep link Route Detail
    //     (https://app.nyasarnyaman.my.id/route?id=…) — HP dengan app
    //     langsung terbuka ke detail, browser tampil landing rute.
    //   - belum / offline / belum login → landing download — SELALU valid,
    //     tidak ada alasan menahan share sampai rute di-publish. Probing
    //     timeout-safe: gagal apa pun diam-diam jatuh ke landing.
    var shareLink by remember { mutableStateOf(AppLinks.BASE) }
    LaunchedEffect(activity.id) {
        runCatching {
            withContext(Dispatchers.IO) {
                PublishRepository().fetchPublishedMeta(sourceActivityId = activity.id)
            }?.cloudRouteId?.let { shareLink = AppLinks.routeLink(it) }
        }
    }

    Scaffold(
        containerColor = LocalFeedCanvas.current,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = LocalFeedCanvas.current),
                title = { Text(stringResource(R.string.share_activity)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.close_cd2))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Card carousel — the 9:16 card must FIT the pager's real
            // viewport, not size itself from the screen width: the space
            // left under the "Share Activity" bar is often shorter than
            // width×16/9, so the card's top slid underneath the bar
            // (2026-09 bug report). Fit is height-driven with a width cap —
            // the ratio stays exactly 9:16, only the preview scales.
            // Preview only: exported/saved PNGs are untouched (1080×1920).
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
            // 8dp top/bottom breathing room; the card still never exceeds
            // what's visible between the header and the dot indicators.
            val availableHeight = (maxHeight - 16.dp).coerceAtLeast(1.dp)
            val cardWidth = minOf(maxWidth, availableHeight * 9f / 16f).coerceAtLeast(1.dp)
            val cardHeight = cardWidth * 16f / 9f
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 0.dp),
                pageSpacing = 16.dp
            ) { page ->
                val tpl = templates[page]
                val bmp = bitmaps[tpl]
                val cardInteraction = remember { MutableInteractionSource() }
                // Center the fitted card inside the page slot. required*
                // because pager pages arrive with fixed-size constraints
                // that would coerce plain width/height back to full view.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AnimatedAppear(delayMs = Stagger.forIndex(page)) {
                Card(
                    modifier = Modifier
                        .requiredWidth(cardWidth)
                        .requiredHeight(cardHeight)
                        .pressScale(cardInteraction, pressedScale = 0.97f),
                    shape = RoundedCornerShape(NyasarRadius.card),
                    colors = CardDefaults.cardColors(containerColor = LocalFeedCard.current)
                ) {
                    if (bmp != null) {
                        // For transparent templates, show checkerboard hint
                        val isTransparent = tpl in listOf("stats", "route", "grid", "minimal", "sticker")
                        Box(Modifier.fillMaxSize()) {
                            if (isTransparent) {
                                // Checkerboard background to indicate transparency
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .background(Color(0xFFCCCCCC))
                                )
                                // Draw checkerboard pattern
                                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                    val tileSize = 24.dp.toPx()
                                    for (row in 0..(size.height / tileSize).toInt()) {
                                        for (col in 0..(size.width / tileSize).toInt()) {
                                            if ((row + col) % 2 == 0) {
                                                drawRect(
                                                    Color(0xFFAAAAAA),
                                                    topLeft = androidx.compose.ui.geometry.Offset(
                                                        col * tileSize, row * tileSize
                                                    ),
                                                    size = androidx.compose.ui.geometry.Size(tileSize, tileSize)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = stringResource(
                                    when (tpl) {
                                        "map" -> R.string.share_tpl_map
                                        "stats" -> R.string.share_tpl_stats
                                        "dark_card" -> R.string.share_tpl_dark
                                        "route" -> R.string.share_tpl_route
                                        "grid" -> R.string.share_tpl_grid
                                        "minimal" -> R.string.share_tpl_minimal
                                        else -> R.string.share_tpl_sticker
                                    }
                                ),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                        }
                    } else {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Color.Gray)
                        ) {
                            CircularProgressIndicator(
                                Modifier.align(Alignment.Center).size(32.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
                }
                }
            }
            }

            // Dot indicators — active dot animates its size/color, so the
            // page change is felt, not hard-cut (same fast spring as the
            // rest of the app).
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                templates.forEachIndexed { index, _ ->
                    val isActive = pagerState.currentPage == index
                    val dotSize by animateDpAsState(
                        targetValue = if (isActive) 10.dp else 8.dp,
                        animationSpec = NyasarMotion.press(),
                        label = "dotSize"
                    )
                    Box(
                        Modifier
                            .padding(horizontal = 4.dp)
                            .size(dotSize)
                            .clip(CircleShape)
                            .background(
                                if (isActive) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            )
                    )
                }
            }

            // Share + Save buttons
            Button(
                onClick = {
                    val tpl = templates[pagerState.currentPage]
                    val bmp = bitmaps[tpl] ?: return@Button
                    scope.launch {
                        val ok = shareImage(context, bmp, activity.name, shareLink)
                        // Bug fix: this silently did nothing on failure
                        // before (share sheet just never opened, no error,
                        // no indication anything was wrong) — only show a
                        // Toast on failure since a successful share already
                        // has its own visible confirmation, the system
                        // chooser sheet opening.
                        if (!ok) {
                            Toast.makeText(context, context.getString(R.string.share_failed), Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(48.dp),
                enabled = bitmaps.isNotEmpty(),
                shape = RoundedCornerShape(NyasarRadius.pill)
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.share_activity), style = MaterialTheme.typography.titleMedium)
            }

            Spacer(Modifier.height(12.dp))

            OutlinedButton(
                onClick = {
                    val tpl = templates[pagerState.currentPage]
                    val bmp = bitmaps[tpl] ?: return@OutlinedButton
                    scope.launch {
                        val ok = saveToGallery(context, bmp, activity.name)
                        // Bug fix: saved successfully but gave no feedback
                        // at all — no toast, no snackbar, nothing — so the
                        // user had no way to tell it worked short of
                        // opening their gallery app to check.
                        val messageRes = if (ok) R.string.saved_to_gallery_success else R.string.saved_to_gallery_failed
                        Toast.makeText(context, context.getString(messageRes), Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(48.dp),
                enabled = bitmaps.isNotEmpty(),
                shape = RoundedCornerShape(NyasarRadius.pill)
            ) {
                Text(stringResource(R.string.save_to_gallery))
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

private suspend fun shareImage(
    context: android.content.Context,
    bitmap: Bitmap,
    name: String,
    link: String
): Boolean {
    return withContext(Dispatchers.IO) {
        try {
            val safeName = name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            // MUST live under cache/exports — that subpath is the only cache
            // location declared in res/xml/file_paths.xml, and FileProvider
            // refuses to share anything outside its declared paths
            // (IllegalArgumentException → share sheet never opened → the
            // "Failed to open share menu" toast; GPX exports already use
            // this exact directory, see GpxExporter).
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "share_${safeName}_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                // Teks temani bawa string resource (bilingual) + link —
                // bukan lagi hard-code English.
                putExtra(
                    android.content.Intent.EXTRA_TEXT,
                    context.getString(R.string.share_text_body, name, link)
                )
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = android.content.Intent.createChooser(intent, context.getString(R.string.share_via))
            // Bug fix: context here can be a non-Activity context depending
            // on how LocalContext.current resolves in this composition —
            // startActivity() on ACTION_CHOOSER from a non-Activity context
            // requires FLAG_ACTIVITY_NEW_TASK or it silently throws
            // (caught below, but previously swallowed with only
            // e.printStackTrace() — invisible to the user, which is
            // exactly "tombol gaada lanjutannya": the chooser sheet simply
            // never opened, no crash, no error shown, nothing).
            chooser.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}

private suspend fun saveToGallery(
    context: android.content.Context, bitmap: Bitmap, name: String
): Boolean {
    return withContext(Dispatchers.IO) {
        try {
            val safeName = name.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val filename = "Nyasar_${safeName}_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Nyasar")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                    ?: return@withContext false
                context.contentResolver.openOutputStream(uri)?.use { s ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, s)
                } ?: return@withContext false
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                FileOutputStream(File(dir, filename)).use { s ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, s)
                }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}
