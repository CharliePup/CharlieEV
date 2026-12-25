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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.*
import com.charliepup.charlieev.R
import com.charliepup.charlieev.core.Tile
import kotlinx.coroutines.launch

private enum class Page { MAIN, ADAPTER, PHONE, CAR }

@Composable fun SettingsScreen(st: EngineState) {
    var page by remember { mutableStateOf(Page.MAIN) }
    BackHandler(page != Page.MAIN) { page = Page.MAIN }
    val back = { page = Page.MAIN }
    when (page) {
        Page.MAIN -> Main(st) { page = it }
        Page.ADAPTER -> Adapter(back)
        Page.PHONE -> TileList("Tiles on the phone", "", Engine.prefs.phoneTiles, { Engine.prefs.phoneTiles = it }, back)
        Page.CAR -> TileList("Tiles in the car", "The car screen shows the first 8.", Engine.prefs.carTiles, { Engine.prefs.carTiles = it }, back)
    }
}

@Composable private fun Main(st: EngineState, go: (Page) -> Unit) {
    val ctx = LocalContext.current; val p = Engine.prefs; val scope = rememberCoroutineScope()
    var demo by remember { mutableStateOf(p.demo) }; var metric by remember { mutableStateOf(p.metric) }; var bg by remember { mutableStateOf(p.background) }
    var capture by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Title("Settings")
        Line("Adapter", if (p.address == null) "Not chosen yet" else p.adapterName + ". " + if (st.demo) "Demo is on" else st.headline) { go(Page.ADAPTER) }
        Flip("Demo car", "Made-up readings, to look around without a car", demo) { demo = it; p.demo = it; if (it) LinkService.stop(ctx); Engine.restart(); if (!it) LinkService.start(ctx) }
        Flip("Record in the background", "Reconnects by itself when you get in the car", bg) { bg = it; p.background = it }
        Flip("Metric units", "°C, km and bar", metric) { metric = it; p.metric = it }
        Title("Screens")
        Line("Tiles on the phone", "Choose and reorder") { go(Page.PHONE) }
        Line("Tiles in the car", "Choose and reorder") { go(Page.CAR) }
        Line("Preview the car screen", "What Android Auto will show") { ctx.startActivity(Intent(ctx, CarPreviewActivity::class.java)) }
        Title("Fix wrong readings")
        Text("If a number looks wrong, make a full capture with the car on and parked, then share the log with whoever maintains the app. It holds the raw answers from the car, not its VIN or your location.", color = colors.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
        Line("Make a full capture", capture ?: "Takes about a minute") {
            if (capture?.startsWith("Reading") != true) scope.launch {
                capture = "Reading…"
                capture = if (Engine.captureAll { i, n -> capture = "Reading $i of $n" }) "Done. Now share the log." else "Couldn't finish. Connect to the car first."
            }
        }
        Line("Share the car log", "Recent raw answers, as a text file") { shareFile(ctx, Engine.writeLog(), "text/plain", "Share the car log") }
        Rule()
        Text("CharlieEV ${BuildConfig.VERSION_NAME}. Not made or approved by Hyundai. Decoding from the Open Vehicles project and the Ioniq 5 community. Set things up before you drive.", color = colors.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 16.dp))
    }
}

@Composable private fun Line(title: String, detail: String, onClick: () -> Unit) { Rule(); Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)) { Text(title, color = colors.ink, fontSize = 17.sp); Text(detail, color = colors.muted, fontSize = 14.sp) } }

@Composable private fun Flip(title: String, detail: String, on: Boolean, set: (Boolean) -> Unit) {
    Rule()
    Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, color = colors.ink, fontSize = 17.sp); Text(detail, color = colors.muted, fontSize = 14.sp) }
        Switch(on, set)
    }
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp)) {
        item { TextButton(back, contentPadding = PaddingValues(0.dp), modifier = Modifier.padding(top = 8.dp)) { Text("Back to settings") }; Title("Choose your adapter") }
        item { Text("Plug it in, switch the car on, and close any other app that uses it: the adapter can only talk to one at a time. Don't pair it in Android's own Bluetooth settings.", color = c.muted, modifier = Modifier.padding(bottom = 14.dp)) }
        if (!allowed) item { Button({ ask.launch(bluetoothPermissions) }, shape = MaterialTheme.shapes.extraSmall) { Text("Allow Bluetooth") } }
        problem?.let { item { Text(it, color = c.alert) } }
        if (allowed && problem == null && found.isEmpty()) item { Text("Searching…", color = c.muted) }
        items(found.values.sortedWith(compareByDescending<Found> { it.likely }.thenByDescending { it.signal }), key = { it.address }) { f ->
            Line(f.name, if (f.likely) "Looks like an OBD adapter" else "Bluetooth device") {
                Engine.prefs.address = f.address; Engine.prefs.adapterName = f.name; Engine.prefs.demo = false
                Engine.restart(); LinkService.start(ctx); back()
            }
        }
    }
}

@Composable private fun TileList(title: String, note: String, start: List<Tile>, save: (List<Tile>) -> Unit, back: () -> Unit) {
    var on by remember { mutableStateOf(start) }; val c = colors
    fun set(l: List<Tile>) { on = l; save(l) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp)) {
        item { TextButton(back, contentPadding = PaddingValues(0.dp), modifier = Modifier.padding(top = 8.dp)) { Text("Back to settings") }; Title(title); if (note.isNotEmpty()) Text(note, color = c.muted, modifier = Modifier.padding(bottom = 10.dp)) }
        items(on + Tile.entries.filter { it !in on }, key = { it.name }) { t ->
            val i = on.indexOf(t)
            Row(Modifier.animateItem().fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(i >= 0, { if (it) set(on + t) else if (on.size > 1) set(on - t) })
                Text(t.label, color = if (i >= 0) c.ink else c.muted, fontSize = 17.sp, modifier = Modifier.weight(1f))
                if (i >= 0) {
                    IconButton({ set(on.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) { Icon(painterResource(R.drawable.ic_up), "Move ${t.label} up") }
                    IconButton({ set(on.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < on.lastIndex) { Icon(painterResource(R.drawable.ic_down), "Move ${t.label} down") }
                }
            }
        }
    }
}
