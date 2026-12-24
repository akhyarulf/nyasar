package com.nyasar.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nyasar.app.R

/**
 * One header recipe for all four bottom-bar tabs (Browse, Map, Library,
 * Profile — Record keeps its own full-screen recording UI on purpose).
 *
 * Design (2026-09 rework v3, user feedback): a compact brand-anchored bar —
 * one row, the launcher-style logo mark in a rounded brand chip, the tab
 * title beside it, then trailing actions. Title-only: the subtitle slot was
 * removed so the header height is structurally IDENTICAL on all four tabs —
 * no caller can silently grow one tab's bar by passing an extra line.
 * Height: status-bar inset + 48dp content + 10/10 padding + 1dp hairline.
 * The row enforces heightIn(min = 48.dp) — TabHeaderAction's IconButton
 * size — so headers WITHOUT trailing actions still reach the same 68dp
 * band; otherwise the 40dp brand chip alone left them 8dp shorter
 * (the 2026-09 "Explore header looks smaller" report).
 *
 * The topographic contour motif stays as the map-brand personality but is
 * clipped to the shorter bar. Colors still come from the M3 scheme so
 * light/dark both read correctly with zero hardcoding.
 */
@Composable
fun NyasarTabHeader(
    title: String,
    actions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surface
) {
    // Seamless with the page, not a band: the reference app's headers sit on
    // the same near-black canvas as the feed, and the hairline below does all
    // the separating. A lighter header strip was the single biggest reason
    // the four tabs looked like a "dashboard" instead of a feed.
    Surface(color = containerColor, modifier = modifier) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
            ) {
                // Topographic contour motif — matchParentSize, NOT
                // fillMaxSize: the Box wraps the Row below (no fixed height
                // anymore), and a fillMaxSize child would size the Box to
                // the FULL incoming constraint (Scaffold's topBar slot is
                // screen-tall) — the header then swallowed the entire
                // screen and covered every tab's content (2026-09 report).
                // matchParentSize sizes the Canvas to the Box AFTER the Row
                // has determined its compact height, without influencing
                // the Box's own size.
                val contourColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
                Canvas(Modifier.matchParentSize()) {
                    for (i in 0..2) {
                        val y = size.height * (0.35f + i * 0.28f)
                        val path = Path().apply {
                            moveTo(-24f, y)
                            cubicTo(
                                size.width * 0.22f, y - 18f,
                                size.width * 0.52f, y + 18f,
                                size.width + 24f, y
                            )
                        }
                        drawPath(path, contourColor, style = Stroke(width = 1.5f))
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                        // Reserve the action button's height INSIDE the
                        // padding — after it, not before: pre-padding min
                        // 48dp would be a no-op (the padded row is already
                        // 60dp). Applied here, the content lane is always
                        // 48dp tall, so action-less tabs (Browse) end up at
                        // the same 68dp band as tabs with an IconButton,
                        // with the brand chip centered in the extra 8dp.
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Brand mark: the actual launcher foreground artwork on a
                    // rounded brand chip — the app icon in miniature, same
                    // artwork the splash + web favicon use. Anchors the
                    // header visually instead of a floating text kicker.
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                brandMarkPainter(),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        // Narrow-width hardening (sw320dp audit): default is
                        // Clip — a title squeezed by a small screen + large
                        // system font scale would cut mid-letter instead of
                        // degrading gracefully.
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    actions()
                }
            }
            // Hairline separation from the content below — the same visual
            // job tonalElevation does for the bottom bar, mirrored up top.
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/**
 * The launcher foreground artwork as a painter: the splash logo PNG —
 * the same artwork as the launcher icon, hi-res — so header, splash, and
 * app icon share one visual source of truth.
 */
@Composable
private fun brandMarkPainter() = painterResource(com.nyasar.app.R.drawable.splash_logo)

/** Trailing action inside [NyasarTabHeader] — onSurface-tinted icon button. */
@Composable
fun TabHeaderAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface
        )
    }
}

/** Small gap helper between trailing actions. */
@Composable
fun TabHeaderActionSpacer() {
    Spacer(Modifier.width(4.dp))
}
