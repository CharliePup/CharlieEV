package com.charliepup.charlieev.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.*
import com.charliepup.charlieev.R
import com.charliepup.charlieev.car.Painter
import com.charliepup.charlieev.core.*
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Tab(val label: String, val icon: Int) {
    LIVE("Live", R.drawable.ic_live), BATTERY("Battery", R.drawable.ic_cells), HISTORY("History", R.drawable.ic_history), FAULTS("Faults", R.drawable.ic_faults), SETTINGS("Settings", R.drawable.ic_settings)
}

@Composable fun Root(first: Tab) = AppTheme {
    var tab by rememberSaveable { mutableStateOf(first) }
    val state by Engine.state.collectAsState()
    BackHandler(tab != Tab.LIVE) { tab = Tab.LIVE }
    Scaffold(
        containerColor = colors.ground,
        bottomBar = {
            NavigationBar(containerColor = colors.ground, modifier = Modifier.drawBehind { }) {
                for (t in Tab.entries) NavigationBarItem(selected = t == tab, onClick = { tab = t }, icon = { Icon(painterResource(t.icon), null) }, label = { Text(t.label, maxLines = 1, fontSize = 12.sp) })
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.LIVE -> LiveScreen(state) { tab = Tab.SETTINGS }
                Tab.BATTERY -> BatteryScreen(state)
                Tab.HISTORY -> HistoryScreen()
                Tab.FAULTS -> FaultsScreen(state)
                Tab.SETTINGS -> SettingsScreen(state)
            }
        }
    }
}

@Composable fun Title(text: String) = Text(text, color = colors.ink, fontSize = 26.sp, modifier = Modifier.padding(top = 20.dp, bottom = 12.dp))

@Composable fun Rule() = HorizontalDivider(color = colors.line)

/** The clock tiles use to decide what is out of date, even when no new readings arrive. */
@Composable private fun rememberNow(): Long { val n by produceState(System.currentTimeMillis()) { while (true) { delay(1000); value = System.currentTimeMillis() } }; return n }

@Composable private fun LiveScreen(st: EngineState, openSettings: () -> Unit) {
    val now = rememberNow(); val c = colors
    val d = TileData(st.snapshot, st.session, Engine.prefs.units, now, Engine.history.usualKmPerKwh())
    val tiles = remember { Engine.prefs.phoneTiles }
    LazyVerticalGrid(GridCells.Fixed(2), contentPadding = PaddingValues(horizontal = 20.dp), modifier = Modifier.fillMaxSize()) {
        item(span = { GridItemSpan(2) }) {
            Column(Modifier.padding(top = 16.dp, bottom = 20.dp)) {
                val soc = Tile.SOC.view(d)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f)) {
                        Text(soc.value, style = figure(76), color = c.of(soc), modifier = Modifier.alignByBaseline())
                        Text("%", style = figure(30), color = c.muted, modifier = Modifier.padding(start = 4.dp).alignByBaseline())
                    }
                    Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 170.dp)) {
                        Text(st.headline, color = if (st.link == Link.LIVE) c.regen else c.muted, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        when (st.link) {
                            Link.NO_ADAPTER, Link.NO_PERMISSION -> TextButton(openSettings) { Text("Open settings") }
                            Link.ASLEEP -> TextButton({ Engine.start() }) { Text("Read it now") }
                            else -> {}
                        }
                    }
                }
                ChargePixels(d.s[Sig.SOC] ?: d.s[Sig.SOC_BMS] ?: 0.0, if (soc.level == Level.NORMAL) c.steel else c.alert)
            }
        }
        items(tiles) { t -> TileCell(t, d) }
        item(span = { GridItemSpan(2) }) { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable private fun ChargePixels(level: Double, lit: Color) {
    val off = colors.off
    Canvas(Modifier.fillMaxWidth().padding(top = 10.dp).height(28.dp).semantics { contentDescription = "Battery ${level.roundToInt()} percent" }) {
        val rows = 2; val cols = 25; val pitch = size.width / cols; val s = pitch * 0.8f
        val n = (level / 100 * rows * cols).roundToInt()
        for (i in 0 until rows * cols) drawRect(if (i < n) lit else off, Offset((i / rows) * pitch, (i % rows) * pitch), Size(s, s))
    }
}

@Composable private fun TileCell(t: Tile, d: TileData) {
    val v = t.view(d); val c = colors
    Column(Modifier.drawBehind { drawLine(c.line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }.padding(top = 12.dp, bottom = 12.dp, end = 12.dp).height(92.dp).semantics(mergeDescendants = true) { }) {
        Text(v.label, color = c.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (t == Tile.TIRES || t == Tile.TIRE_TEMP) {
            Row {
                if (v.corners.isEmpty()) Text(v.value, style = figure(27), color = c.of(v), modifier = Modifier.alignByBaseline())
                v.corners.take(2).forEach { (s, l) -> Text(s, style = figure(27), color = c.of(v.copy(level = l)), modifier = Modifier.width(48.dp).alignByBaseline(), maxLines = 1) }
                Text(v.unit, color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp).alignByBaseline())
            }
            Row { v.corners.drop(2).forEach { (s, l) -> Text(s, style = figure(27), color = c.of(v.copy(level = l)), modifier = Modifier.width(48.dp), maxLines = 1) } }
        } else {
            Row {
                Text(v.value, style = figure(38), color = c.of(v), modifier = Modifier.alignByBaseline(), maxLines = 1)
                Text(v.unit, color = c.muted, fontSize = 15.sp, modifier = Modifier.padding(start = 5.dp).alignByBaseline(), maxLines = 1)
            }
            if (t == Tile.POWER) PowerPixels(d.s.powerKw ?: 0.0, v.stale) else Text(v.detail, color = c.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun PowerPixels(kw: Double, stale: Boolean) {
    val c = colors; val lit = if (abs(kw) < 0.5 || stale) 0 else (abs(kw) / 15).toInt().coerceIn(0, 5) + 1
    Canvas(Modifier.padding(top = 6.dp).fillMaxWidth().height(12.dp)) {
        val pitch = minOf(size.width / 13f, 14.dp.toPx()); val s = pitch * 0.8f; val mid = pitch * 6
        for (i in 0 until 6) {
            drawRect(if (kw < 0 && i < lit) c.regen else c.off, Offset(mid - (i + 1) * pitch, 0f), Size(s, s))
            drawRect(if (kw > 0 && i < lit) c.draw else c.off, Offset(mid + pitch * 0.2f + i * pitch, 0f), Size(s, s))
        }
    }
}

@Composable private fun BatteryScreen(st: EngineState) {
    DisposableEffect(Unit) { Engine.watchCells(true); onDispose { Engine.watchCells(false) } }
    val s = st.snapshot; val c = colors; val now = rememberNow(); val u = Engine.prefs.units
    var picked by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Title("Cells")
        if (s.cells.isEmpty()) Text(if (st.link == Link.LIVE) "Reading the cells. This takes a few seconds." else "Cell voltages appear here once the car is connected.", color = c.muted)
        else {
            val list = s.cells.entries.toList(); val avg = s.cells.values.average(); val cols = 16; val rows = (list.size + cols - 1) / cols
            val hi = list.maxBy { it.value }; val lo = list.minBy { it.value }
            val sel = picked?.let { n -> list.firstOrNull { it.key == n } }
            Text(if (sel != null) "Cell ${sel.key + 1}: %.2f V, %+.0f mV from average".format(sel.value, (sel.value - avg) * 1000)
                else "${list.size} cells, average %.3f V. Tap one to see it.".format(avg), color = if (sel != null) c.ink else c.muted, fontSize = 15.sp)
            Canvas(Modifier.padding(vertical = 14.dp).fillMaxWidth().aspectRatio(cols / rows.toFloat())
                .semantics { contentDescription = "${list.size} cells, highest %.2f, lowest %.2f volts".format(hi.value, lo.value) }
                .pointerInput(list.size) { detectTapGestures { o -> val p = size.width / cols.toFloat(); val i = (o.y / p).toInt() * cols + (o.x / p).toInt(); picked = s.cells.keys.elementAtOrNull(i).takeIf { it != picked } } }) {
                val p = size.width / cols; val q = p * 0.82f
                list.forEachIndexed { i, e ->
                    val at = Offset((i % cols) * p, (i / cols) * p)
                    drawRect(Color(Painter.cellColor(c.raw, e.value, avg)), at, Size(q, q))
                    if (e.key == picked) drawRect(c.ink, at, Size(q, q), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Key(c.steel, "Near average"); Key(c.draw, "15 mV low"); Key(c.regen, "15 mV high"); Key(c.alert, "50 mV low") }
            Spacer(Modifier.height(14.dp))
            Fact("Highest", "cell ${hi.key + 1}, %.2f V".format(hi.value)); Fact("Lowest", "cell ${lo.key + 1}, %.2f V".format(lo.value)); Fact("Spread", "%.0f mV".format((hi.value - lo.value) * 1000))
            Fact("Last read", "${((now - s.cellsAt) / 1000).coerceAtLeast(0)} s ago")
        }
        Title("Temperatures")
        if (s.moduleTemps.isEmpty()) Text("Battery temperature sensors appear here once connected.", color = c.muted)
        else {
            val t = s.moduleTemps.entries.toList(); val lo = t.minOf { it.value }; val hi = t.maxOf { it.value }
            for (row in t.chunked(4)) Row(Modifier.fillMaxWidth()) {
                for (e in row) Column(Modifier.weight(1f).drawBehind { drawLine(c.line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }.padding(vertical = 8.dp)) {
                    Text("${u.temp(e.value).roundToInt()}°", style = figure(24), color = if (hi - lo >= 5 && e.value == hi) c.draw else c.ink)
                    Text("Sensor ${e.key + 1}", color = c.muted, fontSize = 12.sp)
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Fact("Coolest to warmest", "${u.temp(lo).roundToInt()} to ${u.temp(hi).roundToInt()} ${u.tempUnit}")
            s[Sig.HEATER]?.let { Fact("Battery heater", "${u.temp(it).roundToInt()} ${u.tempUnit}") }
        }
        Title("Pack")
        val d = TileData(s, st.session, u, now)
        for (t in listOf(Tile.SOH, Tile.SOC_BMS, Tile.VOLTAGE, Tile.CURRENT, Tile.MAX_REGEN, Tile.MAX_DRAW, Tile.ISOLATION, Tile.LIFETIME)) t.view(d).let { Fact(it.label, if (it.value == "–") "–" else "${it.value} ${it.unit}" + if (it.detail.isNotEmpty()) " out, ${it.detail}" else "") }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable private fun Key(col: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Canvas(Modifier.size(10.dp)) { drawRect(col) }; Text(text, color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp), maxLines = 1)
}

@Composable fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) { Text(label, color = colors.muted, modifier = Modifier.weight(1f)); Text(value, color = colors.ink) }
}

@Composable private fun FaultsScreen(st: EngineState) {
    val c = colors; val ctx = LocalContext.current; val scope = Engine.uiScope
    val scan by Engine.scan.collectAsState()
    val moving = st.snapshot.fresh(Sig.SPEED_KMH, System.currentTimeMillis()) && (st.snapshot[Sig.SPEED_KMH] ?: 0.0) > 0
    val can = (st.link == Link.LIVE || st.link == Link.ASLEEP) && !scan.running && (!moving || st.demo)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Title("Fault codes")
        Text("Asks each of the car's computers for the faults it has stored. It only reads: nothing is cleared or changed.", color = c.muted)
        Button({ Engine.startScan(scope) }, enabled = can, modifier = Modifier.padding(vertical = 14.dp), shape = MaterialTheme.shapes.extraSmall) { Text(if (scan.running) "Scanning ${scan.results.size} of ${Faults.modules.size}" else "Scan for fault codes") }
        if (!can && !scan.running) Text(if (moving) "Park first, then scan." else "Connect to the car first, with the car switched on.", color = c.muted)
        scan.problem?.let { Text(it, color = c.alert) }
        val found = scan.results.sumOf { it.faults.size }
        if (scan.results.isNotEmpty() && !scan.running) {
            val answered = scan.results.count { it.problem == null }
            Text(if (answered == 0) "No computer answered. Switch the car on and scan again." else if (found == 0) "No faults stored in the $answered computers that answered." else "$found fault ${if (found == 1) "code" else "codes"} in the $answered computers that answered.", color = c.ink, fontSize = 18.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
        for (r in scan.results.sortedByDescending { it.faults.size }) {
            Rule()
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Text(r.module.name, color = if (r.problem == null) c.ink else c.muted, modifier = Modifier.weight(1f))
                Text(r.problem ?: if (r.faults.isEmpty()) "No faults" else "${r.faults.size}", color = if (r.problem != null) c.muted else if (r.faults.isEmpty()) c.regen else c.draw)
            }
            for (f in r.faults) Row(Modifier.fillMaxWidth().clickable {
                val q = "Hyundai Ioniq 5 ${f.code.replace("-", "")} fault code"
                try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.google.com/search?q=" + android.net.Uri.encode(q)))) } catch (_: Exception) {}
            }.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(f.code, style = figure(24), color = if (f.active) c.alert else c.draw); Text(f.label, color = c.muted, modifier = Modifier.padding(start = 12.dp).weight(1f)); Text("Look it up", color = c.steel)
            }
        }
        if (scan.results.isNotEmpty() && !scan.running) Text("Some computers don't answer on every model, and old stored codes are common on healthy cars.", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 14.dp))
    }
}
