package com.charliepup.charlieev.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.Engine
import com.charliepup.charlieev.R

enum class Tab(val label: String, val icon: Int) {
    DASHBOARD("Dashboard", R.drawable.ic_space_dashboard), INSPECT("Inspect", R.drawable.ic_monitor_heart), SESSIONS("Sessions", R.drawable.ic_history), SETTINGS("Settings", R.drawable.ic_settings)
}

/** Bumped when the update notification is tapped. */
val openUpdates = mutableIntStateOf(0)

@Composable fun Root(first: Tab, scrollTo: Int = 0) = AppTheme {
    var tab by rememberSaveable { mutableStateOf(first) }; var updates by remember { mutableStateOf(false) }
    val asked by openUpdates
    LaunchedEffect(asked) { if (asked > 0) { updates = true; tab = Tab.SETTINGS } }
    val state by Engine.state.collectAsState()
    BackHandler(tab != Tab.DASHBOARD) { tab = Tab.DASHBOARD }
    Scaffold(
        containerColor = colors.ground,
        bottomBar = {
            NavigationBar(containerColor = colors.card, tonalElevation = 0.dp) {
                for (t in Tab.entries) NavigationBarItem(t == tab, { updates = false; tab = t }, { Glyph(t.icon, if (t == tab) colors.on else colors.muted, 24.dp) }, label = { Text(t.label, maxLines = 1, fontSize = 12.sp) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = colors.steel, selectedTextColor = colors.ink, unselectedTextColor = colors.muted))
            }
        },
    ) { pad ->
        Box(Modifier.background(Brush.verticalGradient(0f to colors.glow, 0.45f to colors.ground)).padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.DASHBOARD -> Dashboard(state, scrollTo, { updates = true; tab = Tab.SETTINGS }) { updates = false; tab = Tab.SETTINGS }
                Tab.INSPECT -> InspectScreen(state)
                Tab.SESSIONS -> SessionsScreen()
                Tab.SETTINGS -> key(updates, asked) { SettingsScreen(state, updates) }
            }
        }
    }
}
