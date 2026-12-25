package com.charliepup.charlieev.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.charliepup.charlieev.Engine
import com.charliepup.charlieev.R
import com.charliepup.charlieev.car.Painter
import com.charliepup.charlieev.core.*
import java.text.DateFormat
import java.util.Date
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

val CardShape = RoundedCornerShape(22.dp)
val BoxShape = RoundedCornerShape(12.dp)

@Composable fun Title(text: String, modifier: Modifier = Modifier) = Text(text, color = colors.ink, style = figure(32), modifier = modifier.padding(top = 18.dp, bottom = 14.dp))

@Composable fun Glyph(id: Int, tint: Color, size: Dp = 20.dp, label: String? = null) = Icon(painterResource(id), label, tint = tint, modifier = Modifier.size(size))

/** The round-cornered tinted square an icon sits in. */
@Composable fun Badge(id: Int, tint: Color, size: Dp = 44.dp) = Box(Modifier.size(size).background(Color(colors.raw.tint(tint.toArgb())), RoundedCornerShape(size * 0.28f)), contentAlignment = Alignment.Center) { Glyph(id, tint, size * 0.54f) }

@Composable fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(CardShape).background(colors.card).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp), content = content)

/** A panel that folds away and remembers it. */
@Composable fun Section(key: String, title: String, icon: Int, note: String = "", content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(Engine.prefs.open(key)) }
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(CardShape).background(colors.card)) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Fold" else "Open") { open = !open; Engine.prefs.setOpen(key, open) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, colors.steel); Text(title, color = colors.ink, style = figure(18), modifier = Modifier.padding(start = 10.dp).weight(1f))
            if (note.isNotEmpty()) Text(note, color = colors.muted, fontSize = 14.sp, modifier = Modifier.padding(end = 6.dp))
            Glyph(if (open) R.drawable.ic_keyboard_arrow_up else R.drawable.ic_keyboard_arrow_down, colors.muted, 22.dp)
        }
        if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), content = content)
    }
}

/** A small box with a name and a number. */
@Composable fun RowScope.Stat(label: String, value: String, unit: String = "", tint: Color? = null) = Column(Modifier.weight(1f).clip(BoxShape).background(colors.inner).padding(horizontal = 10.dp, vertical = 9.dp).semantics(mergeDescendants = true) {}) {
    Text(label, color = colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row { Text(value, style = figure(18), color = if (value == "–") colors.muted else tint ?: colors.ink, maxLines = 1, modifier = Modifier.alignByBaseline()); if (unit.isNotEmpty()) Text(unit, color = colors.muted, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 3.dp).alignByBaseline()) }
}
@Composable fun Stats(vararg v: Triple<String, String, String>, per: Int = 3) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (r in v.toList().chunked(per)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { r.forEach { Stat(it.first, it.second, it.third) }; repeat(per - r.size) { Spacer(Modifier.weight(1f)) } }
}
fun TileView.stat(name: String = label) = Triple(name, value, unit)

@Composable fun Fact(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) { Text(label, color = colors.muted, modifier = Modifier.weight(1f)); Text(value, color = colors.ink, modifier = Modifier.padding(start = 12.dp)) }

/** One of several, as a row of buttons in a tray. */
@Composable fun <T> Choice(all: List<T>, on: T, name: (T) -> String, modifier: Modifier = Modifier, pick: (T) -> Unit) = Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.card).padding(4.dp)) {
    for (x in all) Box(Modifier.weight(1f).clip(BoxShape).background(if (x == on) colors.steel else Color.Transparent).clickable { pick(x) }.heightIn(min = 44.dp), contentAlignment = Alignment.Center) { Text(name(x), color = if (x == on) colors.on else colors.muted, fontSize = 15.sp, maxLines = 1) }
}

@Composable fun PillButton(text: String, enabled: Boolean = true, onClick: () -> Unit) = Button(onClick, enabled = enabled, shape = BoxShape, modifier = Modifier.heightIn(min = 48.dp)) { Text(text, fontSize = 16.sp) }

@Composable fun Status(text: String, tint: Color) = Row(Modifier.clip(CircleShape).background(colors.card).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(9.dp).background(tint, CircleShape)); Text(text, color = colors.ink, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp), maxLines = 2)
}

/** Rows of light pixels filled up to [level] (0 to 1). */
@Composable fun Pixels(level: Double, lit: Color, rows: Int, cols: Int, modifier: Modifier = Modifier, height: Dp = 12.dp) { val off = colors.off
    Canvas(modifier.fillMaxWidth().height(height * rows + 5.dp * (rows - 1))) {
        val pitch = size.width / cols; val w = pitch - 5.dp.toPx().coerceAtMost(pitch * 0.25f); val h = height.toPx(); val n = (level * cols).roundToInt()
        for (r in 0 until rows) for (i in 0 until cols) drawRoundRect(if (i < n) lit else off, Offset(i * pitch, r * (h + 5.dp.toPx())), Size(w, h), CornerRadius(3.dp.toPx()))
    }
}

/** Where a session started and ended, as pixels: what was there, what changed, what was free. */
@Composable fun ChangePixels(from: Double, to: Double, kind: Kind, modifier: Modifier = Modifier) { val c = colors
    Canvas(modifier.height(11.dp)) {
        val n = 24; val pitch = size.width / n; val w = pitch * 0.72f; val a = (min(from, to) / 100 * n).roundToInt(); val b = max(a + if (from != to) 1 else 0, (max(from, to) / 100 * n).roundToInt())
        for (i in 0 until n) drawRoundRect(if (kind == Kind.DRIVE) (if (i < a) c.steel else if (i < b) c.muted else c.off) else (if (i < a) c.muted else if (i < b) c.regen else c.off), Offset(i * pitch, 0f), Size(w, size.height), CornerRadius(3.dp.toPx()))
    }
}

@Composable fun BarView(b: Bar, modifier: Modifier = Modifier) { val c = colors
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val r = CornerRadius(size.height / 2); val h = size.height * 0.75f; val y = (size.height - h) / 2
        when (b) {
            is Bar.Fill -> { drawRoundRect(c.off, Offset(0f, y), Size(size.width, h), r); if (b.x > 0) drawRoundRect(c.steel, Offset(0f, y), Size(max(h, size.width * b.x.toFloat()), h), r) }
            is Bar.Middle -> { drawRoundRect(c.off, Offset(0f, y), Size(size.width, h), r); val m = size.width / 2; val w = m * b.x.toFloat(); drawRoundRect(if (w < 0) c.regen else c.draw, Offset(min(m, m + w), y), Size(kotlin.math.abs(w), h), CornerRadius(h / 4)); drawRect(c.muted, Offset(m - 1.dp.toPx(), -3.dp.toPx()), Size(2.dp.toPx(), size.height + 6.dp.toPx())) }
            is Bar.Pixels -> { val n = 14; val p = size.width / n; val lit = (b.x * n).roundToInt(); val col = b.temp?.let { Color(Painter.warm(c.raw, it)) } ?: c.steel; for (i in 0 until n) drawRoundRect(if (i < lit) col else c.off, Offset(i * p, 0f), Size(p * 0.76f, size.height), CornerRadius(3.dp.toPx())) }
        }
    }
}

/** A gauge open at the bottom. */
@Composable fun Ring(x: Double, tint: Color, value: String, unit: String, modifier: Modifier = Modifier) { val c = colors
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width * 0.095f; val s = Size(size.width - w, size.height - w); val o = Offset(w / 2, w / 2)
            drawArc(c.off, 135f, 270f, false, o, s, style = Stroke(w, cap = StrokeCap.Round)); val f = x.coerceIn(0.0, 1.0).toFloat()
            if (f > 0.004f) drawArc(tint, 135f, 270f * f, false, o, s, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(value, style = figure(24), color = if (value == "–") c.muted else c.ink, maxLines = 1); Text(unit, color = c.muted, fontSize = 13.sp) }
    }
}

class Series(val name: String, val color: Color, val pts: List<Pair<Long, Double>>)
private val clock: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)
private val dayName = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault())

/** One measure over time, with a labelled scale. Drag along it to read a value. [band]: a shaded good range. */
@Composable fun Chart(title: String, unit: String, lines: List<Series>, modifier: Modifier = Modifier, zero: Boolean = false, area: Boolean = false, band: ClosedFloatingPointRange<Double>? = null, height: Dp = 150.dp) {
    val c = colors; val all = lines.flatMap { it.pts }
    Column(modifier.padding(top = 14.dp)) {
        var at by remember(title) { mutableStateOf<Float?>(null) }
        val t0 = all.minOfOrNull { it.first } ?: 0; val t1 = all.maxOfOrNull { it.first } ?: 1; val span = max(1L, t1 - t0)
        val near = at?.let { x -> val t = t0 + (span * x).toLong(); lines.mapNotNull { l -> l.pts.minByOrNull { kotlin.math.abs(it.first - t) }?.let { l to it } } }
        val far = span > 36 * 3_600_000L
        var lo = all.minOfOrNull { it.second } ?: 0.0; var hi = all.maxOfOrNull { it.second } ?: 1.0
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.ink, fontSize = 16.sp, modifier = Modifier.weight(1f))
            if (near != null && near.isNotEmpty()) Text(near.joinToString("  ") { figures(it.second.second, hi - lo) } + " $unit, " + (if (far) dayName.format(Date(near[0].second.first)) + " " else "") + clock.format(Date(near[0].second.first)), color = c.steel, fontSize = 14.sp)
            else if (lines.size > 1) lines.forEach { Box(Modifier.padding(start = 10.dp, end = 5.dp).size(9.dp).background(it.color, RoundedCornerShape(2.dp))); Text(it.name, color = c.muted, fontSize = 13.sp) }
        }
        if (all.size < 4) { Text("Not enough readings yet.", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp)); return@Column }
        if (zero) { lo = min(0.0, lo); hi = max(0.0, hi) }
        if (hi - lo < 0.02) { hi += 0.5; lo -= 0.5 }
        val step = nice((hi - lo) / 3); lo = Math.floor(lo / step + 1e-6) * step; hi = Math.ceil(hi / step - 1e-6) * step
        if (unit == "%" && hi > 100) hi = 100.0
        val m = rememberTextMeasurer(); val small = TextStyle(fontFamily = Figtree, fontSize = 12.sp, color = c.muted)
        Canvas(Modifier.padding(top = 8.dp).fillMaxWidth().height(height).semantics { contentDescription = "$title from ${figures(lo, hi - lo)} to ${figures(hi, hi - lo)} $unit" }
            .pointerInputDrag { at = it }) {
            val left = 40.dp.toPx(); val base = size.height - 20.dp.toPx(); val w = size.width - left
            fun y(v: Double) = (4.dp.toPx() + (hi - v) / (hi - lo) * (base - 4.dp.toPx())).toFloat()
            fun x(t: Long) = left + w * ((t - t0).toFloat() / span)
            band?.let { val a = y(min(hi, it.endInclusive)); val b = y(max(lo, it.start)); if (b > a) drawRect(c.regen.copy(alpha = 0.12f), Offset(left, a), Size(w, b - a)) }
            var v = lo; while (v <= hi + step / 2) { drawLine(c.line, Offset(left, y(v)), Offset(size.width, y(v)), 1.dp.toPx()); label(m, figures(v, step * 3).removeSuffix(".00").removeSuffix(".0"), small, Offset(0f, y(v) - 8.dp.toPx())); v += step }
            if (lo < 0 && hi > 0) drawLine(c.muted, Offset(left, y(0.0)), Offset(size.width, y(0.0)), 1.dp.toPx())
            for (i in 0..2) { val t = t0 + span * i / 2; val s = if (far) dayName.format(Date(t)) else clock.format(Date(t)); val tw = m.measure(s, small).size.width; label(m, s, small, Offset((x(t) - tw * i / 2f), base + 5.dp.toPx())) }
            for (l in lines) {
                val path = Path(); var last = 0L; var startX = 0f; val holes = max(90_000L, span / 40)
                fun fill(endX: Float) { if (area) drawPath(Path().apply { addPath(path); lineTo(endX, y(max(lo, 0.0).coerceAtMost(hi))); lineTo(startX, y(max(lo, 0.0).coerceAtMost(hi))); close() }, l.color.copy(alpha = 0.16f)) }
                var px = 0f; val whole = Path()
                l.pts.forEachIndexed { i, (t, q) -> val cx = x(t); if (i == 0 || t - last > holes) { if (i > 0) { fill(px); whole.addPath(path); path.reset() }; path.moveTo(cx, y(q)); startX = cx } else path.lineTo(cx, y(q)); last = t; px = cx }
                fill(px); whole.addPath(path); drawPath(whole, l.color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            near?.forEach { (l, q) -> drawLine(c.muted, Offset(x(q.first), 0f), Offset(x(q.first), base), 1.dp.toPx()); drawCircle(c.card, 6.dp.toPx(), Offset(x(q.first), y(q.second))); drawCircle(l.color, 4.dp.toPx(), Offset(x(q.first), y(q.second))) }
        }
    }
}

private fun DrawScope.label(m: TextMeasurer, s: String, st: TextStyle, o: Offset) { drawText(m.measure(s, st), topLeft = o) }
private fun nice(x: Double): Double { val p = Math.pow(10.0, Math.floor(Math.log10(x))); val f = x / p; return p * if (f <= 1) 1.0 else if (f <= 2) 2.0 else if (f <= 5) 5.0 else 10.0 }

private fun Modifier.pointerInputDrag(at: (Float?) -> Unit) = this.then(Modifier.pointerInputScrub(at))
