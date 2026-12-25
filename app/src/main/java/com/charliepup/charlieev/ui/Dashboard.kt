package com.charliepup.charlieev.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.*
import com.charliepup.charlieev.R
import com.charliepup.charlieev.car.Painter
import com.charliepup.charlieev.core.*
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

/** The clock used to decide what is out of date, even when no new readings arrive. */
@Composable fun rememberNow(): Long { val n by produceState(System.currentTimeMillis()) { while (true) { delay(1000); value = System.currentTimeMillis() } }; return n }

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Dashboard(st: EngineState, scrollTo: Int, updates: () -> Unit, settings: () -> Unit) {
    val now = rememberNow(); val c = colors; val u = Engine.prefs.units
    val d = TileData(st.snapshot, st.session, u, now, Engine.history.usualKmPerKwh()); val s = st.snapshot
    var info by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { Engine.watchCells(true); onDispose { Engine.watchCells(false) } }
    val scroll = rememberScrollState()
    LaunchedEffect(scrollTo) { if (scrollTo > 0) { delay(3000); scroll.scrollTo((scroll.maxValue * scrollTo) / 100) } }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("IONIQ 5", color = c.ink, style = figure(24))
                if (st.link != Link.LIVE && Engine.prefs.lastConnected > 0) Text("Last connected " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(Engine.prefs.lastConnected)), color = c.muted, fontSize = 13.sp) }
            Box(Modifier.widthIn(max = 220.dp)) { Status(st.headline, if (st.link == Link.LIVE) c.regen else if (st.link == Link.ASLEEP) c.muted else c.draw) }
        }
        val up by Updates.state.collectAsState()
        up.ready?.let { r -> Spacer(Modifier.height(12.dp)); Panel(onClick = updates) { Row(verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_download, c.regen, 22.dp); Text("Version ${r.version} is ready", color = c.ink, modifier = Modifier.padding(start = 10.dp).weight(1f)); Glyph(R.drawable.ic_chevron_right, c.muted, 22.dp) } } }
        when (st.link) {
            Link.NO_ADAPTER, Link.NO_PERMISSION -> TextButton(settings, contentPadding = PaddingValues(0.dp)) { Text("Open settings") }
            Link.ASLEEP -> TextButton({ Engine.start() }, contentPadding = PaddingValues(0.dp)) { Text("Read it now") }
            else -> {}
        }
        Box {
            Car3D(s.pose(now), Modifier.fillMaxWidth().aspectRatio(1.47f))
            Row(Modifier.align(Alignment.TopEnd).clip(BoxShape).clickable { info = true }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_info, c.muted, 18.dp); Text("Car info", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(start = 5.dp)) }
        }
        Hero(d)
        Engine.prefs.phoneTiles.chunked(2).forEach { r -> Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { r.forEach { TileCard(it, d) }; if (r.size == 1) Spacer(Modifier.weight(1f)) } }
        PowerSection(st, d); CellSection(st, now); TempSection(st, d); LifetimeSection(s)
        Spacer(Modifier.height(20.dp))
    }
    if (info) ModalBottomSheet({ info = false }, containerColor = c.card) { CarInfo(d) }
}

@Composable private fun Hero(d: TileData) { val c = colors; val soc = Tile.SOC.view(d); val e = Tile.ENERGY.view(d); val charging = d.session?.kind == Kind.CHARGE
    val tint = if (soc.level != Level.NORMAL) c.alert else if (charging) c.regen else c.steel
    Row(verticalAlignment = Alignment.Bottom) {
        Row(Modifier.weight(1f)) { Text(soc.value, style = figure(68), color = c.of(soc).let { if (it == c.draw) c.alert else it }, modifier = Modifier.alignByBaseline()); Text("%", style = figure(28), color = c.muted, modifier = Modifier.padding(start = 6.dp).alignByBaseline()) }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 10.dp)) { Text("${e.value} kWh", style = figure(22), color = c.of(e)); Text("energy left", color = c.muted, fontSize = 14.sp) }
    }
    Pixels((d.s[Sig.SOC] ?: d.s[Sig.SOC_BMS] ?: 0.0) / 100, if (soc.stale) c.muted else tint, 3, 25, Modifier.padding(top = 4.dp).semantics { contentDescription = "Battery ${soc.value} percent" }, 11.dp)
    if (charging) Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { val x = d.session!!
        Stat("Charging at", "%.0f".format(-(d.s.powerKw ?: 0.0)), "kW", c.regen); Stat("Added", "%.1f".format(x.kwhIn), "kWh"); Stat("For", Tile.duration(x.seconds)) }
}

@Composable private fun RowScope.TileCard(t: Tile, d: TileData) { val v = t.view(d); val c = colors
    val tint = when { v.stale || v.value == "–" -> c.muted; t == Tile.POWER -> { val k = d.s.powerKw ?: 0.0; if (k < -0.5) c.regen else if (k > 0.5) c.draw else c.ink }
        t == Tile.PACK_TEMP -> Color(Painter.warm(c.raw, d.s[Sig.TEMP_MIN] ?: 25.0)); else -> c.of(v) }
    Column(Modifier.weight(1f).height(126.dp).clip(CardShape).background(c.card).padding(16.dp).semantics(mergeDescendants = true) {}) {
        val aside = if (t.bar(d) != null) v.detail else ""
        Row { Text(v.label, color = c.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)); if (aside.isNotEmpty()) Text(aside, color = tint, fontSize = 14.sp, maxLines = 1) }
        if (v.corners.isNotEmpty()) Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { v.corners.chunked(2).forEachIndexed { row, r -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            r.forEach { (n, l) -> Box(Modifier.weight(1f).height(29.dp).background(if (v.stale) c.off else if (l == Level.ALERT) c.alert else if (l == Level.WATCH) c.draw else c.regen, BoxShape), contentAlignment = Alignment.Center) { Text(n, style = figure(16), color = if (v.stale) c.muted else c.on) } }
            Text(if (row == 0) v.unit else "", color = c.muted, fontSize = 12.sp, modifier = Modifier.width(24.dp)) } } }
        else {
            Row { Text(v.value, style = figure(30), color = tint, maxLines = 1, modifier = Modifier.alignByBaseline()); Text(v.unit, color = c.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 5.dp).alignByBaseline()) }
            Spacer(Modifier.weight(1f)); val b = t.bar(d)
            if (b != null) BarView(b) else Text(if (t == Tile.PACK) "${d.s[Sig.PACK_A]?.roundToInt() ?: "–"} A" else v.detail, color = c.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable private fun PowerSection(st: EngineState, d: TileData) = Section("power", "Power", R.drawable.ic_bolt) { val c = colors; val s = st.snapshot
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val a = Tile.REAR.view(d); val b = Tile.FRONT.view(d)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Ring(abs(s[Sig.RPM_A] ?: 0.0) / 15000, c.steel, a.value, "rpm", Modifier.fillMaxWidth(0.86f)); Text("Rear motor", color = c.muted, fontSize = 14.sp) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Ring(abs(s[Sig.RPM_B] ?: 0.0) / 15000, c.steel, b.value, "rpm", Modifier.fillMaxWidth(0.86f)); Text("Front motor", color = c.muted, fontSize = 14.sp) }
    }
    Spacer(Modifier.height(12.dp))
    Stats(Tile.VOLTAGE.view(d).stat("Voltage"), Tile.CURRENT.view(d).stat("Current"), Tile.PEDAL.view(d).stat(), Tile.MAX_REGEN.view(d).stat("Can regen"), Tile.MAX_DRAW.view(d).stat("Can use"), Tile.ISOLATION.view(d).stat())
    val t = Trends.since(st.trend, System.currentTimeMillis() - 1_800_000)
    if (st.session?.kind == Kind.CHARGE) Chart("Charging power", "kW", listOf(Series("", c.regen, t.map { it.t to -it.kw })), zero = true, area = true)
    else Chart("Last half hour", "kW", listOf(Series("", c.steel, t.map { it.t to it.kw })), zero = true, area = true)
}

@Composable private fun CellSection(st: EngineState, now: Long) { val s = st.snapshot; val c = colors
    Section("cells", "Cell voltages", R.drawable.ic_grid_view, if (s.cells.isEmpty()) "" else "${s.cells.size} cells") {
        if (s.cells.isEmpty()) { Text(if (st.link == Link.LIVE) "Reading the cells. This takes a few seconds." else "Every cell shows up here once the car is connected.", color = c.muted); return@Section }
        val list = s.cells.entries.toList(); val avg = s.cells.values.average(); val hi = list.maxBy { it.value }; val lo = list.minBy { it.value }
        Stats(Triple("Lowest", "%.2f".format(lo.value), "V"), Triple("Average", "%.2f".format(avg), "V"), Triple("Highest", "%.2f".format(hi.value), "V"), Triple("Spread", "%.0f".format((hi.value - lo.value) * 1000), "mV"), per = 4)
        var picked by remember { mutableStateOf<Int?>(null) }; val cols = 12; val rows = (list.size + cols - 1) / cols
        val m = rememberTextMeasurer(); val tiny = TextStyle(fontFamily = Figtree, fontSize = 10.sp, color = c.on)
        Canvas(Modifier.padding(top = 12.dp).fillMaxWidth().aspectRatio(cols * 1.25f / rows)
            .semantics { contentDescription = "${list.size} cells. Highest is ${hi.key + 1}, lowest is ${lo.key + 1}." }
            .pointerInput(list.size) { detectTapGestures { o -> val i = (o.y / (size.height / rows.toFloat())).toInt() * cols + (o.x / (size.width / cols.toFloat())).toInt(); picked = list.getOrNull(i)?.key.takeIf { it != picked } } }) {
            val w = size.width / cols; val h = size.height / rows; val g = 2.dp.toPx()
            list.forEachIndexed { i, e -> val o = Offset((i % cols) * w, (i / cols) * h); val z = Size(w - g, h - g)
                drawRoundRect(Color(Painter.cellColor(c.raw, e.value, avg)), o, z, CornerRadius(4.dp.toPx()))
                if (e.key == picked) drawRoundRect(c.ink, o, z, CornerRadius(4.dp.toPx()), style = Stroke(2.dp.toPx()))
                val t = m.measure("${e.key + 1}", tiny); drawText(t, topLeft = Offset(o.x + (z.width - t.size.width) / 2, o.y + (z.height - t.size.height) / 2)) }
        }
        val sel = list.firstOrNull { it.key == picked }
        Text(if (sel != null) "Cell ${sel.key + 1}: %.2f V, %+.0f mV from average".format(sel.value, (sel.value - avg) * 1000) else "Tap a cell to read it. Read ${((now - s.cellsAt) / 1000).coerceAtLeast(0)} s ago.", color = if (sel != null) c.ink else c.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { Key(c.regen, "Near average"); Key(c.cool, "15 mV up"); Key(c.draw, "15 down"); Key(c.alert, "50 down") }
    }
}

@Composable private fun TempSection(st: EngineState, d: TileData) = Section("temps", "Battery temperature", R.drawable.ic_device_thermostat) { val s = st.snapshot; val c = colors; val u = d.units
    val t = s.moduleTemps.entries.toList()
    if (t.isEmpty()) { Text("The battery's sensors show up here once the car is connected.", color = c.muted); return@Section }
    fun f(x: Double) = u.temp(x).roundToInt().toString()
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { for (r in t.chunked(8)) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (e in r) Column(Modifier.weight(1f).background(Color(Painter.warm(c.raw, e.value)), BoxShape).padding(vertical = 6.dp).semantics(mergeDescendants = true) { contentDescription = "Sensor ${e.key + 1}" }, horizontalAlignment = Alignment.CenterHorizontally) { Text("${f(e.value)}°", style = figure(14), color = c.on, maxLines = 1); Text("${e.key + 1}", color = c.on, fontSize = 11.sp, lineHeight = 13.sp) }
        repeat(8 - r.size) { Spacer(Modifier.weight(1f)) } } }
    Row(Modifier.padding(top = 10.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { fun g(x: Int) = u.temp(x.toDouble()).roundToInt()
    Key(c.cool, "under ${g(10)}°"); Key(c.steel, "to ${g(20)}°"); Key(c.regen, "to ${g(35)}°"); Key(c.draw, "to ${g(45)}°"); Key(c.alert, "over") }
    val lo = t.minOf { it.value }; val hi = t.maxOf { it.value }
    val eta = Trends.minutesToWarm(st.trend)
    Stats(Triple("Coolest", f(lo), u.tempUnit), Triple("Average", f(t.map { it.value }.average()), u.tempUnit), Triple("Warmest", f(hi), u.tempUnit),
        Triple("Heater", s[Sig.HEATER]?.let(::f) ?: "–", u.tempUnit), Triple("To ${f(Trends.WARM_C)}${u.tempUnit}", if (lo >= Trends.WARM_C) "Ready" else eta?.toString() ?: "–", if (eta != null && lo < Trends.WARM_C) "min" else ""), Triple("Difference", (if (u.metric) hi - lo else (hi - lo) * 1.8).roundToInt().toString(), u.tempUnit))
    val p = Trends.since(st.trend, 0)
    Chart("Last hour", u.tempUnit, listOf(Series("warmest", c.draw, p.mapNotNull { x -> x.tMax?.let { x.t to u.temp(it) } }), Series("coolest", c.steel, p.mapNotNull { x -> x.tMin?.let { x.t to u.temp(it) } })), band = u.temp(20.0)..u.temp(35.0))
    Text("Shaded: the range this app calls ideal.", color = c.muted, fontSize = 13.sp)
}

@Composable private fun LifetimeSection(s: Snapshot) = Section("life", "Battery lifetime", R.drawable.ic_battery_charging_full) { val c = colors
    val out = s[Sig.CUM_KWH_OUT]; val into = s[Sig.CUM_KWH_IN]
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Stat("Taken out", out?.roundToInt()?.toString() ?: "–", "kWh"); Stat("Put in", into?.roundToInt()?.toString() ?: "–", "kWh"); Stat("Comes back", if (out != null && into != null && into > 50) "%.1f".format(out / into * 100) else "–", "%") }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Stat("Health", s[Sig.SOH]?.let(Tile::num) ?: "–", "%"); Stat("True charge", s[Sig.SOC_BMS]?.let(Tile::num) ?: "–", "%"); Stat("Hours on", s[Sig.OP_SECONDS]?.let { "%,d".format((it / 3600).roundToInt()) } ?: "–", "h") }
    Text("Regen counts as energy put in, so this isn't the same as what you've paid for.", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
}

@Composable private fun Key(col: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically) { Canvas(Modifier.size(10.dp)) { drawRoundRect(col, cornerRadius = CornerRadius(2.dp.toPx())) }; Text(text, color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp), maxLines = 1) }

@Composable private fun CarInfo(d: TileData) = Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) { val s = d.s
    Text("Car info", color = colors.ink, style = figure(24), modifier = Modifier.padding(bottom = 10.dp))
    fun x(t: Tile) = t.view(d).let { if (it.value == "–") "–" else "${it.value} ${it.unit}".trim() }
    Fact("Odometer", x(Tile.ODOMETER)); Fact("Gear", x(Tile.GEAR)); Fact("Headlights", x(Tile.LIGHTS))
    val open = listOf(Sig.DOOR_FL to "front left", Sig.DOOR_FR to "front right", Sig.DOOR_RL to "rear left", Sig.DOOR_RR to "rear right", Sig.HOOD to "hood", Sig.TRUNK to "tailgate")
    Fact("Doors", if (open.all { s[it.first] == null }) "–" else open.filter { s.flag(it.first) }.joinToString { it.second }.ifEmpty { "All closed" }.replaceFirstChar { it.uppercase() })
    Fact("12 V battery", x(Tile.AUX) + (s[Sig.AUX_SOC]?.let { ", ${it.roundToInt()}% charged" } ?: "")); Fact("Cabin", x(Tile.CABIN)); Fact("Outside", x(Tile.OUTSIDE))
    Fact("Battery cells", if (s.cells.isEmpty()) "–" else "${s.cells.size} in a row"); Fact("Adapter", if (Engine.prefs.demo) "Demo car" else Engine.prefs.adapterName)
}
