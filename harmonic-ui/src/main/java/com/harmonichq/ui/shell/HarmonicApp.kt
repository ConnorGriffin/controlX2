package com.harmonichq.ui.shell

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.harmonichq.ui.components.BackTopBar
import com.harmonichq.ui.components.Badge
import com.harmonichq.ui.components.BottomBar
import com.harmonichq.ui.components.CardRow
import com.harmonichq.ui.components.HarmonicCard
import com.harmonichq.ui.components.NavRail
import com.harmonichq.ui.components.Tab
import com.harmonichq.ui.components.TopBar
import com.harmonichq.ui.now.NowLink
import com.harmonichq.ui.now.NowPage
import com.harmonichq.ui.now.NowPanelHost
import com.harmonichq.ui.now.NowPanels
import com.harmonichq.ui.theme.HarmonicColors
import com.harmonichq.ui.theme.HarmonicTheme

private const val SETTINGS = "settings"
private const val CONTROLX2 = "controlx2"

/**
 * Harmonic's phone app: five tabs with Now first, and Settings behind the gear.
 *
 * The tabs sit on a bottom bar, or on a rail from 600 dp wide. Each tab keeps its place
 * when he switches away and back. Back from another tab returns to Now, and Back from Now
 * leaves the app. Settings opens over any tab and Back returns to that tab.
 *
 * [now] feeds Now, and its Bolus and Log carbs panels, which slide up over the tabs too.
 *
 * [controlX2] is ControlX2's own app, shown full screen from Settings until each of its
 * screens is replaced. [openControlX2] opens it directly, for ControlX2's launcher shortcuts.
 */
@Composable
fun HarmonicApp(
    openControlX2: Boolean = false,
    badges: Map<Tab, Badge> = emptyMap(),
    now: NowLink = NowLink.None,
    navController: NavHostController = rememberNavController(),
    controlX2: @Composable () -> Unit,
) {
    val activity = LocalContext.current as? ComponentActivity
    // Draw edge to edge behind see-through system bars, with light icons on the dark canvas.
    // ControlX2's theme repaints the bars, so the shell paints them again when ControlX2 leaves.
    val shellBars = { activity?.enableEdgeToEdge(statusBarStyle = DarkBars, navigationBarStyle = DarkBars) }
    DisposableEffect(activity) {
        shellBars()
        onDispose {}
    }
    LaunchedEffect(openControlX2) {
        if (openControlX2 && navController.currentDestination?.route != CONTROLX2) navController.navigate(CONTROLX2)
    }

    HarmonicTheme {
        val entry by navController.currentBackStackEntryAsState()
        val tab = Tab.entries.firstOrNull { it.name == entry?.destination?.route }
        val wide = LocalConfiguration.current.screenWidthDp >= 600
        val onSelect: (Tab) -> Unit = { navController.selectTab(it) }
        val scope = rememberCoroutineScope()
        val panels = remember(now) { NowPanels(now, scope) }
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize().background(HarmonicColors.Canvas)) {
                if (tab != null && wide) NavRail(selected = tab, badges = badges, onSelect = onSelect)
                Column(Modifier.weight(1f)) {
                    Box(Modifier.weight(1f)) {
                        NavHost(navController, startDestination = Tab.Now.name) {
                            Tab.entries.forEach { t ->
                                composable(t.name) {
                                    if (t == Tab.Now) NowPage(now, panels, onSettings = { navController.navigate(SETTINGS) })
                                    else TabPage(t, onSettings = { navController.navigate(SETTINGS) })
                                }
                            }
                            composable(SETTINGS) {
                                SettingsPage(
                                    onBack = { navController.popBackStack() },
                                    onControlX2 = { navController.navigate(CONTROLX2) },
                                )
                            }
                            composable(CONTROLX2) {
                                controlX2()
                                DisposableEffect(Unit) { onDispose { shellBars() } }
                            }
                        }
                    }
                    if (tab != null && !wide) BottomBar(selected = tab, badges = badges, onSelect = onSelect)
                }
            }
            NowPanelHost(panels, now)
        }
    }
}

private val DarkBars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)

/** Switches tab, saving the one he leaves and restoring the one he opens. */
private fun NavHostController.selectTab(tab: Tab) = navigate(tab.name) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

/** A tab not built yet: its title and the gear, nothing else. */
@Composable
private fun TabPage(tab: Tab, onSettings: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar(tab.title, onSettings)
    }
}

/** Settings. Until Harmonic's own settings are built it holds the way into ControlX2. */
@Composable
private fun SettingsPage(onBack: () -> Unit, onControlX2: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        BackTopBar("Settings", onBack)
        HarmonicCard(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp)) {
            CardRow("ControlX2", onClick = onControlX2)
        }
    }
}
