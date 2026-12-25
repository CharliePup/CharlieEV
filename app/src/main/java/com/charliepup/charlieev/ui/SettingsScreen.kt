package com.charliepup.charlieev.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.*
import com.charliepup.charlieev.R
import com.charliepup.charlieev.core.Tile

private enum class Page { MAIN, ADAPTER, PHONE, CAR, UPDATES }

@Composable fun SettingsScreen(st: EngineState, updates: Boolean = false) {
    var page by remember { mutableStateOf(if (updates) Page.UPDATES else Page.MAIN) }
    BackHandler(page != Page.MAIN) { page = Page.MAIN }
    val back = { page = Page.MAIN }
    when (page) {
        Page.MAIN -> Main(st) { page = it }
        Page.ADAPTER -> Adapter(back)
        Page.UPDATES -> UpdateScreen(back)
        Page.PHONE -> TileList("Dashboard cards", "", Engine.prefs.phoneTiles, { Engine.prefs.phoneTiles = it }, back)
        Page.CAR -> TileList("Car display tiles", "A wide screen shows the first 16. A narrow or split one shows fewer, from the top.", Engine.prefs.carTiles, { Engine.prefs.carTiles = it }, back)
    }
}

@Composable private fun Main(st: EngineState, go: (Page) -> Unit) {
    val ctx = LocalContext.current; val p = Engine.prefs; val c = colors
    var demo by remember { mutableStateOf(p.demo) }; var metric by remember { mutableStateOf(p.metric) }; var bg by remember { mutableStateOf(p.background) }
    var charge by remember { mutableStateOf(p.demoCharging) }; var places by remember { mutableStateOf(p.places && Places.allowed(ctx)) }
    fun named(on: Boolean) { places = on; p.places = on; LinkService.start(ctx) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { named(it) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Title("Settings")
        Group("Car") {
            Line("Adapter", if (p.address == null) "Not chosen yet" else p.adapterName + ", " + if (st.demo) "demo is on" else st.headline.lowercase(), R.drawable.ic_electric_car) { go(Page.ADAPTER) }
            Flip("Record in the background", "Reconnects by itself when you get in the car", bg) { bg = it; p.background = it }
            Flip("Name drives by place", "Uses your rough location at the start and end. Only the town's name is kept.", places) { if (it && !Places.allowed(ctx)) ask.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION) else named(it) }
        }
        Group("Display") {
            Line("Dashboard cards", "Choose and reorder", R.drawable.ic_space_dashboard) { go(Page.PHONE) }
            Line("Car display tiles", "Choose and reorder", R.drawable.ic_grid_view) { go(Page.CAR) }
            Line("Preview the car display", "What Android Auto will show", R.drawable.ic_speed) { ctx.startActivity(Intent(ctx, CarPreviewActivity::class.java)) }
            Flip("Metric units", "°C, km and bar", metric) { metric = it; p.metric = it }
        }
        Group("App") {
            val up by Updates.state.collectAsState()
            Line("Updates", up.ready?.let { "Version ${it.version} is ready" } ?: if (up.hasKey) "Version ${BuildConfig.VERSION_NAME}" else "Set up updates from GitHub", R.drawable.ic_download) { go(Page.UPDATES) }
        }
        Group("Try it without a car") {
            Flip("Demo car", "Made-up readings, kept apart from yours", demo) { demo = it; p.demo = it; if (it) LinkService.stop(ctx); Engine.restart(); if (!it) LinkService.start(ctx) }
            if (demo) Choice(listOf(false, true), charge, { if (it) "Charging" else "Driving" }, Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { charge = it; p.demoCharging = it; Engine.restart() }
        }
        Text("CharlieEV ${BuildConfig.VERSION_NAME}. Not made or approved by Hyundai. Set things up before you drive.\n\nDecoding: Open Vehicles and the IONIQ 5 community. 3D car: based on \u201c2024 Hyundai Ioniq 5 N\u201d by Ddiaz Design, CC BY-NC 4.0, modified. Icons: Material Symbols, Apache 2.0. Typeface: Figtree, OFL 1.1.", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 18.dp))
    }
}

@Composable private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) { Text(title, color = colors.muted, fontSize = 15.sp, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp)); Column(Modifier.fillMaxWidth().clip(CardShape).background(colors.card).padding(vertical = 6.dp), content = content) }

@Composable private fun Line(title: String, detail: String, icon: Int? = null, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) { Badge(icon, colors.steel, 36.dp); Spacer(Modifier.width(12.dp)) }
    Column(Modifier.weight(1f)) { Text(title, color = colors.ink, fontSize = 16.sp); Text(detail, color = colors.muted, fontSize = 14.sp) }; Glyph(R.drawable.ic_chevron_right, colors.muted, 22.dp)
}

@Composable private fun Flip(title: String, detail: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Text(title, color = colors.ink, fontSize = 16.sp); Text(detail, color = colors.muted, fontSize = 14.sp) }; Switch(on, set)
}

private data class Found(val address: String, val name: String, val signal: Int) {
    val likely get() = listOf("veepeak", "obd", "vlink", "vgate", "icar", "elm", "carista", "konnwei").any { name.contains(it, ignoreCase = true) }
}

@SuppressLint("MissingPermission")
@Composable private fun Adapter(back: () -> Unit) {
    val ctx = LocalContext.current; val c = colors
    var allowed by remember { mutableStateOf(bluetoothPermissions.all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> allowed = bluetoothPermissions.all { r[it] == true || ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } }
    val found = remember { mutableStateMapOf<String, Found>() }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(if (android.os.Build.VERSION.SDK_INT >= 33) bluetoothPermissions + android.Manifest.permission.POST_NOTIFICATIONS else bluetoothPermissions) }
    if (allowed) DisposableEffect(Unit) {
        val scanner = ctx.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) { val n = r.scanRecord?.deviceName ?: r.device.name ?: return; found[r.device.address] = Found(r.device.address, n, r.rssi) }
            override fun onScanFailed(code: Int) { problem = "The search didn't start. Turn Bluetooth off and on, then try again." }
        }
        if (scanner == null) problem = "Bluetooth is off. Turn it on, then come back here."
        else try { scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb) } catch (_: Exception) { problem = "The search didn't start. Allow Bluetooth for CharlieEV." }
        onDispose { try { scanner?.stopScan(cb) } catch (_: Exception) {} }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        item { TextButton(back, contentPadding = PaddingValues(0.dp), modifier = Modifier.padding(top = 8.dp)) { Text("Back to settings") }; Title("Choose your adapter") }
        item { Text("Plug it in, switch the car on, and close any other app that uses it: the adapter can only talk to one at a time. Don't pair it in Android's own Bluetooth settings.", color = c.muted, modifier = Modifier.padding(bottom = 14.dp)) }
        if (!allowed) item { Button({ ask.launch(bluetoothPermissions) }, shape = BoxShape) { Text("Allow Bluetooth") } }
        problem?.let { item { Text(it, color = c.alert) } }
        if (allowed && problem == null && found.isEmpty()) item { Text("Searching…", color = c.muted) }
        items(found.values.sortedWith(compareByDescending<Found> { it.likely }.thenByDescending { it.signal }), key = { it.address }) { f ->
            Box(Modifier.padding(bottom = 10.dp).clip(CardShape).background(c.card)) { Line(f.name, if (f.likely) "Looks like an OBD adapter" else "Bluetooth device") {
                Engine.prefs.address = f.address; Engine.prefs.adapterName = f.name; Engine.prefs.demo = false
                Engine.restart(); LinkService.start(ctx); back()
            } }
        }
    }
}

@Composable private fun TileList(title: String, note: String, start: List<Tile>, save: (List<Tile>) -> Unit, back: () -> Unit) {
    var on by remember { mutableStateOf(start) }; val c = colors
    fun set(l: List<Tile>) { on = l; save(l) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        item { TextButton(back, contentPadding = PaddingValues(0.dp), modifier = Modifier.padding(top = 8.dp)) { Text("Back to settings") }; Title(title); if (note.isNotEmpty()) Text(note, color = c.muted, modifier = Modifier.padding(bottom = 10.dp)) }
        items(on + Tile.entries.filter { it !in on }, key = { it.name }) { t ->
            val i = on.indexOf(t)
            Row(Modifier.animateItem().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(i >= 0, { if (it) set(on + t) else if (on.size > 1) set(on - t) })
                Text(t.label, color = if (i >= 0) c.ink else c.muted, fontSize = 17.sp, modifier = Modifier.weight(1f))
                if (i >= 0) {
                    IconButton({ set(on.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) { Icon(painterResource(R.drawable.ic_keyboard_arrow_up), "Move ${t.label} up") }
                    IconButton({ set(on.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < on.lastIndex) { Icon(painterResource(R.drawable.ic_keyboard_arrow_down), "Move ${t.label} down") }
                }
            }
        }
    }
}
