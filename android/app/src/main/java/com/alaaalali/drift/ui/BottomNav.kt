package com.alaaalali.drift.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alaaalali.drift.R
import com.alaaalali.drift.ui.theme.ActiveSpaltPalette
import com.alaaalali.drift.ui.theme.DriftMono
import com.alaaalali.drift.ui.theme.SpaltPalette

// 1em like HomeScreen: the CSS mocks scale to phone size.
private const val EM = 16f

enum class NavTab(@StringRes val labelRes: Int) {
    Home(R.string.nav_home),
    Alarm(R.string.nav_alarm),
    Trends(R.string.nav_trends),
    More(R.string.nav_more),
}

/**
 * Active tab for a route: detail screens (report, sleep setup) stay under the
 * section they belong to, so the bar never goes blank.
 */
fun navTabForRoute(route: String): NavTab = when (route) {
    "alarm" -> NavTab.Alarm
    "trends", "report" -> NavTab.Trends
    "settings" -> NavTab.More
    else -> NavTab.Home
}

/** Persistent bottom bar of the app shell: visible on every normal route. */
@Composable
fun BottomNav(active: NavTab, onSelect: (NavTab) -> Unit, modifier: Modifier = Modifier) {
    val palette = ActiveSpaltPalette
    Row(
        modifier
            .fillMaxWidth()
            .background(palette.bg)
            // TalkBack: "tab 2 of 4" instead of four unlabelled tabs.
            .semantics { collectionInfo = CollectionInfo(rowCount = 1, columnCount = NavTab.entries.size) }
            // Immersive mode hides the system bars, so their inset is 0 while the
            // gesture area stays. The union takes the larger of the two: the bar
            // never sits under the gesture and never gets double padding.
            .windowInsetsPadding(
                WindowInsets.navigationBars
                    .union(WindowInsets.mandatorySystemGestures)
                    .only(WindowInsetsSides.Bottom)
            )
            .padding(horizontal = (1.25f * EM).dp, vertical = (0.25f * EM).dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        for (tab in NavTab.entries) {
            NavItem(
                label = stringResource(tab.labelRes),
                palette = palette,
                on = tab == active,
            ) { onSelect(tab) }
        }
    }
}

@Composable
private fun NavItem(label: String, palette: SpaltPalette, on: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .pressScale(interaction)
            // selectable wraps text and underline: the whole visible tab reacts,
            // and TalkBack announces the tab and whether it is selected.
            .selectable(
                selected = on,
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Tab,
                onClick = onClick,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                fontFamily = DriftMono,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (0.14f * EM * 0.54f).sp,
                color = if (on) palette.clock else palette.nav,
                maxLines = 1,
                softWrap = false,
            )
        }
        Box(
            Modifier
                .padding(top = (0.22f * EM).dp)
                .width((1.2f * EM).dp)
                .height((0.15f * EM).dp)
                .background(if (on) palette.navline else Color.Transparent)
        )
    }
}
