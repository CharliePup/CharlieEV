package com.charliepup.charlieev.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.*
import com.charliepup.charlieev.R
import com.charliepup.charlieev.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val clock: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)
private val longDay = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault())
private val dayKey = SimpleDateFormat("yyyyMMdd", Locale.US)

private fun dayTitle(t: Long): String { val today = System.currentTimeMillis(); return when (dayKey.format(Date(t))) { dayKey.format(Date(today)) -> "Today"; dayKey.format(Date(today - 86_400_000)) -> "Yesterday"; else -> longDay.format(Date(t)) } }

private fun name(s: SessionStats, e: History.Extra?): String {
    if (s.kind == Kind.CHARGE) return if (s.dc) "DC fast charge" else "AC charge"
    if (e?.from != null && e.to != null) return if (e.from == e.to) "Around ${e.from}" else "${e.from} to ${e.to}"
    return when (Calendar.getInstance().apply { timeInMillis = s.start }.get(Calendar.HOUR_OF_DAY)) { in 5..11 -> "Morning drive"; in 12..16 -> "Afternoon drive"; in 17..21 -> "Evening drive"; else -> "Night drive" }
}
private enum class Show(val label: String, val kind: Kind?) { ALL("All", null), DRIVES("Drives", Kind.DRIVE), CHARGES("Charges", Kind.CHARGE) }

@Composable fun SessionsScreen() {
    val book = Engine.history; val all by book.sessions.collectAsState(); val extras by book.extras.collectAsState(); val live by Engine.state.collectAsState()
    var open by remember { mutableStateOf<SessionStats?>(null) }; var signals by remember { mutableStateOf(false) }
    if (signals) { SignalsScreen { signals = false }; return }
    open?.let { s -> BackHandler { open = null }; Detail(s, extras[s.start]) { open = null }; return }
    val c = colors; val u = Engine.prefs.units; var show by remember { mutableStateOf(Show.ALL) }; var menu by remember { mutableStateOf(false) }; val ctx = LocalContext.current
    val done = all.filter { it.start != live.session?.start && (show.kind == null || it.kind == show.kind) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) { Title("Sessions", Modifier.weight(1f)); Box { IconButton({ menu = true }) { Glyph(R.drawable.ic_more_horiz, c.ink, 24.dp, "More") }
            DropdownMenu(menu, { menu = false }, containerColor = c.inner) { DropdownMenuItem({ Text("Signal history") }, { menu = false; signals = true }); DropdownMenuItem({ Text("Share all as CSV") }, { menu = false; shareFile(ctx, summaryCsv(ctx, all, extras), "text/csv", "Share all sessions") }) } } } }
        item { Choice(Show.entries, show, { it.label }) { show = it } }
        val month = done.filter { it.start > System.currentTimeMillis() - 30L * 86_400_000 }
        if (month.isNotEmpty()) item { val dr = month.filter { it.kind == Kind.DRIVE }; val km = dr.sumOf { it.km }; val used = dr.sumOf { it.netKwh }
            Column(Modifier.fillMaxWidth().border(1.dp, c.line, CardShape).padding(16.dp)) { Text("Last 30 days", color = c.muted, fontSize = 14.sp); Row(Modifier.padding(top = 8.dp)) {
                Sum(if (km > 0) "%.0f".format(u.dist(km)) else "–", "${u.distUnit} driven", c.ink); Sum(if (used > 1) "%.1f".format(u.efficiency(km / used)) else "–", "${u.effUnit} average", c.steel); Sum("%.0f".format(month.filter { it.kind == Kind.CHARGE }.sumOf { it.kwhIn }), "kWh charged", c.regen) } } }
        live.session?.takeIf { show.kind == null || it.kind == show.kind }?.let { s -> item { Panel { Row(verticalAlignment = Alignment.CenterVertically) { Badge(if (s.kind == Kind.DRIVE) R.drawable.ic_route else R.drawable.ic_bolt, c.regen); Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(if (s.kind == Kind.DRIVE) "Driving now" else "Charging now", color = c.ink, style = figure(17)); Text("Recording, ${Tile.duration(s.seconds)}", color = c.regen, fontSize = 14.sp) }
            Text(if (s.kind == Kind.DRIVE) "%.1f ${u.distUnit}".format(u.dist(s.km)) else "+%.1f kWh".format(s.kwhIn), color = c.ink, style = figure(20)) } } } }
        if (done.isEmpty()) item { Panel { Text(if (all.isEmpty()) "Drives and charges record themselves while the adapter is connected. Finished ones show up here." else "None yet.", color = c.muted) } }
        for ((_, list) in done.groupBy { dayKey.format(Date(it.start)) }) {
            item(key = "d" + list[0].start) { val km = list.sumOf { it.km }; val used = list.filter { it.kind == Kind.DRIVE }.sumOf { it.netKwh }
                Row(Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp)) { Text(dayTitle(list[0].start), color = c.muted, modifier = Modifier.weight(1f)); if (km > 0) Text("%.1f ${u.distUnit}".format(u.dist(km)), color = c.ink); if (km > 1 && used > .05) Text("%.1f ${u.effUnit}".format(u.efficiency(km / used)), color = c.steel, modifier = Modifier.padding(start = 12.dp)) } }
            items(list, key = { it.start }) { s -> SessionCard(s, extras[s.start], u) { open = s } }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable private fun RowScope.Sum(v: String, label: String, tint: Color) = Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Text(v, style = figure(26), color = tint); Text(label, color = colors.muted, fontSize = 13.sp, maxLines = 1) }

private fun tagIcon(t: String?) = when (t) { "home" -> R.drawable.ic_home; "work" -> R.drawable.ic_work; else -> null }

@Composable private fun SessionCard(s: SessionStats, e: History.Extra?, u: Units, open: () -> Unit) = Panel(onClick = open) { val c = colors; val drive = s.kind == Kind.DRIVE
    Row(verticalAlignment = Alignment.CenterVertically) {
        Badge(if (drive) R.drawable.ic_route else R.drawable.ic_bolt, if (drive) c.steel else c.draw)
        Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(name(s, e), color = c.ink, style = figure(17), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)); tagIcon(e?.tag)?.let { Box(Modifier.padding(start = 6.dp)) { Glyph(it, c.cool, 17.dp, e?.tag) } } }
            Text("${clock.format(Date(s.start))}, ${Tile.duration(s.seconds)}", color = c.muted, fontSize = 14.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(if (drive) s.kmPerKwh?.let { "%.1f".format(u.efficiency(it)) } ?: "–" else "+%.1f".format(s.kwhIn), color = if (drive) c.steel else c.regen, style = figure(20))
            Text(if (drive) "${u.effUnit}, %.1f ${u.distUnit}".format(u.dist(s.km)) else "kWh", color = c.muted, fontSize = 13.sp)
        }
    }
    if (s.socStart != null && s.socEnd != null) Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) { Text("${s.socStart.roundToInt()}%", color = c.muted, fontSize = 14.sp, modifier = Modifier.width(40.dp)); ChangePixels(s.socStart, s.socEnd, s.kind, Modifier.weight(1f)); Text("${s.socEnd.roundToInt()}%", color = c.ink, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp)) }
}

@Composable private fun Back(text: String, close: () -> Unit) = BackTo(text, close)

@Composable fun BackTo(text: String, close: () -> Unit) = Row(Modifier.padding(top = 10.dp).clip(BoxShape).clickable(onClick = close).padding(vertical = 10.dp).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_arrow_back, colors.steel, 22.dp); Text(text, color = colors.steel, modifier = Modifier.padding(start = 6.dp)) }

@Composable private fun Detail(s: SessionStats, e: History.Extra?, close: () -> Unit) {
    val c = colors; val u = Engine.prefs.units; val ctx = LocalContext.current; val book = Engine.history; var ask by remember { mutableStateOf(false) }; val drive = s.kind == Kind.DRIVE
    val x by produceState<List<Sample>?>(null, s) { value = withContext(Dispatchers.IO) { book.samples(s) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Back("Sessions", close) }; if (book.csv(s).exists()) IconButton({ shareFile(ctx, book.csv(s), "text/csv", "Share this recording") }) { Glyph(R.drawable.ic_share, c.steel, 22.dp, "Share as CSV") } }
        Column { Text(name(s, e), color = c.ink, style = figure(24)); Text("${longDay.format(Date(s.start))}, ${clock.format(Date(s.start))} to ${clock.format(Date(s.end))}", color = c.muted, fontSize = 15.sp) }
        Row { Text(if (drive) "%.1f".format(u.dist(s.km)) else "%.0f".format(s.peakInKw), style = figure(56), color = c.ink, modifier = Modifier.alignByBaseline()); Text(if (drive) u.distUnit else "kW peak", color = c.muted, fontSize = 20.sp, modifier = Modifier.padding(start = 6.dp).alignByBaseline()) }
        if (s.socStart != null && s.socEnd != null) Panel { Row { Text("Battery", color = c.ink, modifier = Modifier.weight(1f)); Text("${Tile.num(s.socStart)}% to ${Tile.num(s.socEnd)}%", color = c.muted) }; ChangePixels(s.socStart, s.socEnd, s.kind, Modifier.padding(vertical = 10.dp).fillMaxWidth()); Text("%.1f%% ".format(kotlin.math.abs(s.socEnd - s.socStart)) + if (drive) "used on this drive" else "added during this charge", color = c.muted, fontSize = 14.sp) }
        val temps = if (s.tempStart != null && s.tempEnd != null) "${u.temp(s.tempStart).roundToInt()} to ${u.temp(s.tempEnd).roundToInt()}" to u.tempUnit else null
        val hours = s.seconds / 3600.0
        val boxes = buildList {
            fun put(i: Int, t: Color, v: String, n: String) = add(Quad(i, t, v, n))
            put(R.drawable.ic_schedule, c.cool, Tile.duration(s.seconds), "Time")
            if (drive) { put(R.drawable.ic_bolt, c.draw, "%.1f kWh".format(s.netKwh), "Energy used"); put(R.drawable.ic_query_stats, c.steel, s.kmPerKwh?.let { "%.1f".format(u.efficiency(it)) } ?: "–", u.effUnit); put(R.drawable.ic_battery_charging_full, c.regen, "%.1f kWh".format(s.kwhIn), "Regen"); put(R.drawable.ic_speed, c.draw, "%.0f kW".format(s.peakOutKw), "Peak power"); if (hours > .01) put(R.drawable.ic_route, c.steel, "%.0f ${u.speedUnit}".format(u.dist(s.km / hours)), "Average speed") }
            else { put(R.drawable.ic_bolt, c.draw, "%.1f kWh".format(s.kwhIn), "Added"); if (hours > .01) put(R.drawable.ic_speed, c.regen, "%.0f kW".format(s.kwhIn / hours), "Average power"); put(R.drawable.ic_ev_station, c.steel, if (s.dc) "DC" else "AC", "Type"); if (s.maxVolts > 0) put(R.drawable.ic_battery_charging_full, c.steel, "%.0f V".format(s.maxVolts), "Highest voltage"); if (s.maxAmps > 0) put(R.drawable.ic_query_stats, c.draw, "%.0f A".format(s.maxAmps), "Highest current") }
            temps?.let { put(R.drawable.ic_device_thermostat, c.alert, it.first + it.second, "Battery temp") }
        }
        for (r in boxes.chunked(3)) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (q in r) Column(Modifier.weight(1f).fillMaxHeight().clip(CardShape).then(Modifier).cardColor().padding(13.dp)) { Glyph(q.icon, q.tint, 22.dp); Text(q.value, color = c.ink, style = figure(16), modifier = Modifier.padding(top = 14.dp)); Text(q.name, color = c.muted, fontSize = 13.sp) }; repeat(3 - r.size) { Spacer(Modifier.weight(1f)) } }
        val y = x; if (y != null && y.size > 3) {
            Panel { Chart(if (drive) "Power, regen below zero" else "Charging power", "kW", listOf(Series("", if (drive) c.steel else c.regen, y.map { it.t to if (drive) it.kw else -it.kw })), zero = true, area = true) }
            if (drive) Panel { Chart("Speed", u.speedUnit, listOf(Series("", c.steel, y.mapNotNull { q -> q.kmh?.let { q.t to u.dist(it) } })), zero = true, area = true) }
            Panel { Chart("Battery level", "%", listOf(Series("", c.regen, y.mapNotNull { q -> q.soc?.let { q.t to it } })), area = true) }
            Panel { Chart("Battery temperature", u.tempUnit, listOf(Series("warmest", c.draw, y.mapNotNull { q -> q.tMax?.let { q.t to u.temp(it) } }), Series("coolest", c.steel, y.mapNotNull { q -> q.tMin?.let { q.t to u.temp(it) } }))) }
        }
        if (drive) Panel { Text("Tag this drive", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, n) in listOf("home" to "Home", "work" to "Work")) FilterChip(e?.tag == k, { book.extra(s.start) { it.copy(tag = if (it.tag == k) null else k) } }, { Text(n) }, leadingIcon = { Glyph(tagIcon(k)!!, if (e?.tag == k) c.on else c.muted, 18.dp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.steel, selectedLabelColor = c.on)) } }
        TextButton({ ask = true }) { Text("Delete this recording", color = c.alert) }
        Spacer(Modifier.height(8.dp))
    }
    if (ask) AlertDialog({ ask = false }, confirmButton = { TextButton({ book.delete(s); close() }) { Text("Delete", color = c.alert) } }, dismissButton = { TextButton({ ask = false }) { Text("Keep") } }, title = { Text("Delete this recording?") }, text = { Text("It can't be brought back.") })
}
private class Quad(val icon: Int, val tint: Color, val value: String, val name: String)

@Composable private fun Modifier.cardColor() = this.then(Modifier.background(colors.card))

private fun summaryCsv(c: android.content.Context, all: List<SessionStats>, x: Map<Long, History.Extra>) = java.io.File(java.io.File(c.cacheDir, "share").apply { mkdirs() }, "charlieev-sessions.csv").apply {
    fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
    val iso = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    writeText("kind,start,end,from,to,tag,km,kwh_used,kwh_in,charge_start,charge_end,peak_out_kw,peak_in_kw\n" + all.joinToString("\n") { s -> val e = x[s.start]; listOf(s.kind.name.lowercase(), iso.format(Date(s.start)), iso.format(Date(s.end)), q(e?.from), q(e?.to), e?.tag ?: "", "%.1f".format(Locale.US, s.km), "%.2f".format(Locale.US, s.kwhOut), "%.2f".format(Locale.US, s.kwhIn), s.socStart ?: "", s.socEnd ?: "", "%.0f".format(Locale.US, s.peakOutKw), "%.0f".format(Locale.US, s.peakInKw)).joinToString(",") } + "\n")
}

private enum class Span(val label: String, val ms: Long) { DAY("Day", 86_400_000L), WEEK("Week", 7 * 86_400_000L), MONTH("Month", 30 * 86_400_000L) }

@Composable private fun SignalsScreen(close: () -> Unit) {
    val c = colors; val u = Engine.prefs.units; var on by remember { mutableStateOf<Signal?>(null) }; var span by remember { mutableStateOf(Span.DAY) }
    BackHandler { if (on != null) on = null else close() }
    val s = on
    if (s == null) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
        item { Back("Sessions", close); Title("Signal history"); Text("Every reading over time, kept on this phone for 60 days.", color = c.muted) }
        for ((g, list) in Signal.entries.groupBy { it.group }) item(key = g) { Text(g, color = c.ink, style = figure(18), modifier = Modifier.padding(top = 20.dp, bottom = 10.dp, start = 4.dp)); Column(Modifier.clip(CardShape).cardColor()) { list.forEachIndexed { i, x -> if (i > 0) HorizontalDivider(color = c.line, modifier = Modifier.padding(start = 60.dp))
            Row(Modifier.fillMaxWidth().clickable { on = x }.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Badge(groupIcon(g), groupTint(g), 34.dp); Text(x.label, color = c.ink, modifier = Modifier.padding(start = 12.dp).weight(1f)); Text(u.name(x.kind), color = c.muted, fontSize = 14.sp); Glyph(R.drawable.ic_chevron_right, c.muted, 22.dp) } } } }
        item { Spacer(Modifier.height(20.dp)) }
    } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Back("Signal history") { on = null }; Title(if (s.group == "Tires") s.label + " tire" else s.label)
        Choice(Span.entries, span, { it.label }) { span = it }
        val pts by produceState<List<Pair<Long, Double>>?>(null, s, span) { value = null; val to = System.currentTimeMillis(); value = withContext(Dispatchers.IO) { Engine.signals.read(s, to - span.ms, to) } }
        val p = pts?.map { it.first to u.show(s.kind, it.second) }
        Spacer(Modifier.height(12.dp))
        if (p == null) Text("Loading", color = c.muted) else if (p.size < 4) Panel { Text("Nothing recorded in this time. Readings are saved while the car is on and connected.", color = c.muted) }
        else { Panel { Chart(s.label, u.name(s.kind), listOf(Series("", groupTint(s.group), p)), height = 240.dp); Text("Gaps are times the car was off.", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(12.dp)); val r = p.maxOf { it.second } - p.minOf { it.second }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Stat("Lowest", figures(p.minOf { it.second }, r), u.name(s.kind)); Stat("Average", figures(p.map { it.second }.average(), r), u.name(s.kind)); Stat("Highest", figures(p.maxOf { it.second }, r), u.name(s.kind)) } }
    }
}
private fun groupIcon(g: String) = when (g) { "Battery" -> R.drawable.ic_grid_view; "Battery temperature", "Climate" -> R.drawable.ic_device_thermostat; "12 V battery" -> R.drawable.ic_electric_car; "Tires" -> R.drawable.ic_tire_repair; else -> R.drawable.ic_speed }
@Composable private fun groupTint(g: String) = when (g) { "Battery" -> colors.regen; "Battery temperature" -> colors.alert; "12 V battery" -> colors.draw; "Climate" -> colors.cool; else -> colors.steel }
