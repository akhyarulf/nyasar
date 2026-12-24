package com.nyasar.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nyasar.app.R
import com.nyasar.app.ui.theme.LocalFeedCard
import com.nyasar.app.ui.theme.NyasarMotion
import com.nyasar.app.ui.theme.NyasarRadius
import com.nyasar.app.ui.theme.RecordAccent

/**
 * Bottom-bar navigation concept (2026 IA rework — PROJECT_CONTEXT.md):
 *
 *   Browse | Map | Record | Library | Profile
 *
 * - Browse  — public-route browser (search/filter/sort).
 * - Map     — HomeScreen fullscreen map ("home" route string kept).
 * - Record  — the live recording screen.
 * - Library — TrackAndMapsScreen (GPX import/draw/offline maps).
 * - Profile — History + Saved tabs; Settings behind the header's gear icon.
 *
 * Tampilan mengikuti bentuk bar bawah Strava: ikon garis (outlined), tanpa
 * pil indikator, latar kartu feed dengan garis rambut di atas, label kecil di
 * bawah setiap ikon, yang terpilih memakai ikon + label lebih tebal. Tab
 * Record selalu memakai aksen rekam (RecordAccent). Warna tetap palet Nyasar.
 */
val BOTTOM_BAR_ROUTES = setOf("browse", "home", "track-and-maps", "profile")
private const val RECORDING_ROUTE_PREFIX = "recording?"

/**
 * Check if the current route should show the bottom bar.
 */
fun shouldShowBottomBar(route: String?): Boolean {
    if (route == null) return false
    return route in BOTTOM_BAR_ROUTES ||
            // Prefix-match: track-and-maps?pickMode=true must also match,
            // recording?routeId=X&autoStart=Y must also match, and the
            // Profile tab is registered as "profile?tab={tab}" (optional
            // arg), which also lands under this prefix.
            route.startsWith("track-and-maps") ||
            route.startsWith(RECORDING_ROUTE_PREFIX) ||
            route.startsWith("profile") ||
            route.startsWith("activity/")
}

private data class BottomTab(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
    /** Route template to match against currentRoute for the "selected"
     *  highlight — needed only where it differs from [route]. */
    val matchRoute: String = route
)

private val TABS = listOf(
    BottomTab("browse", R.string.nav_browse, Icons.Outlined.Explore),
    // Map = the old HomeScreen, route string deliberately unchanged.
    BottomTab("home", R.string.nav_map, Icons.Outlined.Map),
    // Record goes straight to the live recording screen; ikon lingkaran
    // bergaris dengan plus, seperti tab rekam bar bawah Strava.
    BottomTab(
        route = "recording?autoStart=false",
        labelRes = R.string.nav_record,
        icon = Icons.Outlined.AddCircleOutline,
        matchRoute = "recording?routeId={routeId}&autoStart={autoStart}"
    ),
    BottomTab("track-and-maps", R.string.nav_library, Icons.Outlined.Layers),
    BottomTab(
        route = "profile",
        labelRes = R.string.nav_profile,
        icon = Icons.Outlined.Person,
        matchRoute = "profile?tab={tab}"
    )
)

/**
 * Permanent 5-tab shell. Deliberately dumb — no state of its own, just
 * renders [currentRoute] highlighted and forwards taps. Does NOT decide when
 * it's visible; that's the caller's job, since visibility depends on
 * nav-graph knowledge this component shouldn't need.
 */
@Composable
fun NyasarBottomBar(currentRoute: String?, onTabSelected: (String) -> Unit, modifier: Modifier = Modifier) {
    Surface(color = LocalFeedCard.current, modifier = modifier) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TABS.forEach { tab ->
                    // BUG FIX (kept from the pre-rework bar): use prefix matching for
                    // parameterized tabs, since the actual route can carry different
                    // parameters but must still highlight its tab. Exact match for
                    // plain tabs: "track-and-maps?pickMode=true" is a separate route
                    // (Recording's route picker), NOT the Library tab.
                    val isSelected = when {
                        tab.route == "recording?autoStart=false" -> currentRoute?.startsWith("recording?") == true
                        tab.route == "track-and-maps" -> currentRoute == "track-and-maps"
                        tab.route == "profile" -> currentRoute == tab.matchRoute ||
                            currentRoute?.startsWith("profile?tab=") == true
                        else -> currentRoute == tab.matchRoute
                    }
                    val isRecord = tab.route == "recording?autoStart=false"
                    val interaction = remember { MutableInteractionSource() }
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected || isRecord) 1.08f else 1f,
                        animationSpec = NyasarMotion.press(),
                        label = "tabIconScale"
                    )
                    val tint by animateColorAsState(
                        targetValue = when {
                            isRecord || isSelected -> RecordAccent
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        label = "tabTint"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .pressScale(interaction)
                            .clickable(
                                interactionSource = interaction,
                                indication = null
                            ) { if (!isSelected) onTabSelected(tab.route) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(if (isSelected || isRecord) 44.dp else 28.dp)
                                .height(28.dp)
                                .clip(RoundedCornerShape(NyasarRadius.pill))
                                .background(
                                    if (isSelected || isRecord) RecordAccent.copy(alpha = 0.16f)
                                    else Color.Transparent
                                )
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                tab.icon,
                                contentDescription = stringResource(tab.labelRes),
                                tint = tint,
                                modifier = Modifier.size(if (isRecord) 26.dp else 24.dp)
                            )
                        }
                        Text(
                            stringResource(tab.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                isRecord -> RecordAccent
                                isSelected -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
