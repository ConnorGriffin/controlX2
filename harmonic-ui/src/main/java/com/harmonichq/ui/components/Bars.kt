package com.harmonichq.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicIcons
import com.harmonichq.ui.theme.HarmonicType

/** The five tabs, in the bottom bar's order. Now is the start destination. */
enum class Tab(val title: String, val icon: ImageVector) {
    Now("Now", HarmonicIcons.Now),
    Day("Day", HarmonicIcons.Day),
    Insights("Insights", HarmonicIcons.Insights),
    Overview("Overview", HarmonicIcons.Overview),
    Pump("Pump", HarmonicIcons.Pump),
}

/** A tab's top bar: its title on the left and the gear that opens Settings on the right. */
@Composable
fun TopBar(title: String, onSettings: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = 20.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = HarmonicType.Title, modifier = Modifier.weight(1f))
        IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
            Icon(HarmonicIcons.Settings, contentDescription = "Settings", tint = HarmonicColors.Meta)
        }
    }
}

/** The top bar of a page opened from a tab, such as Settings: Back, then its title. */
@Composable
fun BackTopBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(HarmonicIcons.Back, contentDescription = "Back", tint = HarmonicColors.Ink)
        }
        Text(title, style = HarmonicType.Title)
    }
}

/**
 * The bottom bar: five equal tabs, the selected one's icon on a blue-grey pill.
 * A tab can carry a [Badge]. The bar's colour runs down behind the system navigation bar.
 */
@Composable
fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit, badges: Map<Tab, Badge> = emptyMap()) {
    Column(Modifier.background(HarmonicColors.Surface)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(80.dp)
                .selectableGroup(),
        ) {
            Tab.entries.forEach { tab ->
                val on = tab == selected
                val badge = badges[tab]
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(selected = on, onClick = { onSelect(tab) }, role = Role.Tab)
                        .semantics {
                            contentDescription = when (badge) {
                                null -> tab.title
                                Badge.Alert -> "${tab.title}, needs attention"
                                is Badge.Count -> "${tab.title}, ${badge.count} waiting"
                            }
                        }
                        .padding(top = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier
                            .width(56.dp)
                            .height(30.dp)
                            .background(if (on) HarmonicColors.NavIndicator else HarmonicColors.Surface, RoundedCornerShape(15.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(tab.icon, contentDescription = null, tint = if (on) HarmonicColors.Primary else HarmonicColors.Meta)
                        if (badge != null) {
                            // The pictures put the badge's right edge 8 dp in from the pill's, 3 dp above it.
                            BadgeDot(badge, Modifier.align(Alignment.TopStart).offset(x = 31.dp, y = (-3).dp))
                        }
                    }
                    Text(tab.title, style = HarmonicType.Tab.copy(color = if (on) HarmonicColors.Ink else HarmonicColors.Meta))
                }
            }
        }
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}
