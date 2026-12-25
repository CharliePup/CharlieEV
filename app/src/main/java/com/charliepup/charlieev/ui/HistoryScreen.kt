package com.charliepup.charlieev.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.Engine
import com.charliepup.charlieev.core.*
import com.charliepup.charlieev.shareFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private val dateTime: DateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

@Composable fun HistoryScreen() {
    val all by Engine.history.sessions.collectAsState(); val u = Engine.prefs.units; val c = colors
    val live by Engine.state.collectAsState()
    var open by remember { mutableStateOf<SessionStats?>(null) }
    open?.let { s -> BackHandler { open = null }; Detail(s, u) { open = null }; return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp)) {
        item { Title("Drives and charges") }
        live.session?.let { s -> item { Text(if (s.kind == Kind.DRIVE) "Recording this drive: ${Tile.duration(s.seconds)}" else "Recording this charge: ${Tile.duration(s.seconds)}", color = c.regen, modifier = Modifier.padding(bottom = 12.dp)) } }
        val done = all.filter { it.start != live.session?.start }
        if (done.isEmpty()) item { Text("Drives and charging sessions record themselves while the adapter is connected. Finished ones show up here.", color = c.muted) }
        items(done, key = { it.start }) { s ->
            Column(Modifier.clickable { open = s }.fillMaxWidth()) {
                Rule()
                Text(dateTime.format(Date(s.start)), color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                Row(Modifier.padding(bottom = 10.dp)) {
                    val (big, unit) = headline(s, u)
                    Text(big, style = figure(30), color = c.ink, modifier = Modifier.alignByBaseline()); Text(unit, color = c.muted, modifier = Modifier.padding(start = 5.dp).weight(1f).alignByBaseline())
                    Text(if (s.kind == Kind.DRIVE) s.kmPerKwh?.let { "%.1f ${u.effUnit}".format(u.efficiency(it)) } ?: "" else "${s.socStart?.roundToInt() ?: "?"} to ${s.socEnd?.roundToInt() ?: "?"}%", color = c.ink, modifier = Modifier.alignByBaseline())
                }
            }
        }
    }
}

private fun headline(s: SessionStats, u: Units) = if (s.kind == Kind.DRIVE) "%.1f".format(u.dist(s.km)) to "${u.distUnit} drive, ${Tile.duration(s.seconds)}"
    else "+%.1f".format(s.kwhIn) to "kWh ${if (s.dc) "fast charge" else "charge"}, ${Tile.duration(s.seconds)}"

@Composable private fun Detail(s: SessionStats, u: Units, close: () -> Unit) {
    val c = colors; val ctx = LocalContext.current; var ask by remember { mutableStateOf(false) }
    val data by produceState<List<Sample>?>(null, s) { value = withContext(Dispatchers.IO) { Engine.history.samples(s) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        TextButton(close, contentPadding = PaddingValues(0.dp), modifier = Modifier.padding(top = 8.dp)) { Text("Back to history") }
        Text(dateTime.format(Date(s.start)), color = c.muted)
        val (big, unit) = headline(s, u)
        Row(Modifier.padding(bottom = 8.dp)) { Text(big, style = figure(52), color = c.ink, modifier = Modifier.alignByBaseline()); Text(unit, color = c.muted, modifier = Modifier.padding(start = 6.dp).alignByBaseline()) }
        Fact("Battery", "${s.socStart?.let(Tile::num) ?: "?"} to ${s.socEnd?.let(Tile::num) ?: "?"}%")
        if (s.kind == Kind.DRIVE) {
            Fact("Energy used", "%.1f kWh".format(s.netKwh)); Fact("Recovered by regen", "%.1f kWh".format(s.kwhIn))
            s.kmPerKwh?.let { Fact("Efficiency", "%.1f ${u.effUnit}".format(u.efficiency(it))) }
            Fact("Peak power", "${s.peakOutKw.roundToInt()} kW")
        } else {
            Fact("Energy into the battery", "%.1f kWh".format(s.kwhIn)); Fact("Peak power", "${s.peakInKw.roundToInt()} kW")
            if (s.seconds > 0) Fact("Average power", "${(s.kwhIn / (s.seconds / 3600.0)).roundToInt()} kW")
        }
        if (s.tempStart != null && s.tempEnd != null) Fact("Battery temperature", "${u.temp(s.tempStart).roundToInt()} to ${u.temp(s.tempEnd).roundToInt()} ${u.tempUnit}")
        val x = data
        if (x != null && x.size > 2) {
            Chart(if (s.kind == Kind.DRIVE) "Power (below zero is regen)" else "Charging power", "kW", c.steel, x, true) { if (s.kind == Kind.DRIVE) it.kw else -it.kw }
            if (s.kind == Kind.DRIVE) Chart("Speed", u.speedUnit, c.steel, x, true) { it.kmh?.let(u::dist) }
            Chart("Battery level", "%", c.steel, x, false) { it.soc }
            Chart("Coolest battery sensor", u.tempUnit, c.steel, x, false) { it.tMin?.let(u::temp) }
        }
        Row(Modifier.padding(vertical = 16.dp)) {
            TextButton({ shareFile(ctx, Engine.history.csv(s), "text/csv", "Share this recording") }) { Text("Share as CSV") }
            TextButton({ ask = true }) { Text("Delete", color = c.alert) }
        }
    }
    if (ask) AlertDialog({ ask = false }, confirmButton = { TextButton({ Engine.history.delete(s); close() }) { Text("Delete", color = c.alert) } }, dismissButton = { TextButton({ ask = false }) { Text("Keep") } },
        title = { Text("Delete this recording?") }, text = { Text("It can't be brought back.") })
}

/** One measure per chart, each with its own scale. */
@Composable private fun Chart(title: String, unit: String, line: Color, all: List<Sample>, zero: Boolean, f: (Sample) -> Double?) {
    val pts = all.mapNotNull { s -> f(s)?.let { s.t to it } }; if (pts.size < 3) return
    var lo = pts.minOf { it.second }; var hi = pts.maxOf { it.second }
    if (zero) { lo = minOf(lo, 0.0); hi = maxOf(hi, 0.0) }
    if (hi - lo < 1) { hi += 0.5; lo -= 0.5 }
    val c = colors; val t0 = pts.first().first; val span = (pts.last().first - t0).coerceAtLeast(1)
    Row(Modifier.padding(top = 20.dp, bottom = 6.dp)) { Text(title, color = c.ink, modifier = Modifier.weight(1f)); Text("${pts.minOf { it.second }.roundToInt()} to ${pts.maxOf { it.second }.roundToInt()} $unit", color = c.muted, fontSize = 13.sp) }
    Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = "$title over ${Tile.duration(span / 1000)}" }) {
        fun y(v: Double) = ((hi - v) / (hi - lo) * size.height).toFloat()
        drawLine(c.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        if (lo < 0 && hi > 0) drawLine(c.muted, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx())
        val path = Path(); var last = 0L
        pts.forEachIndexed { i, (t, v) -> val x = ((t - t0).toFloat() / span) * size.width; if (i == 0 || t - last > 90_000) path.moveTo(x, y(v)) else path.lineTo(x, y(v)); last = t }
        drawPath(path, line, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
    }
    Row(Modifier.fillMaxWidth()) { Text("Start", color = c.muted, fontSize = 12.sp, modifier = Modifier.weight(1f)); Text(Tile.duration(span / 1000), color = c.muted, fontSize = 12.sp) }
}
