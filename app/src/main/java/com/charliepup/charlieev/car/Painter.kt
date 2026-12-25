package com.charliepup.charlieev.car

import android.content.Context
import android.graphics.*
import androidx.core.content.res.ResourcesCompat
import com.charliepup.charlieev.EngineState
import com.charliepup.charlieev.Link
import com.charliepup.charlieev.Palette
import com.charliepup.charlieev.R
import com.charliepup.charlieev.core.*
import com.charliepup.charlieev.core.Point
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CarPage(val label: String) { DRIVING("Driving"), BATTERY("Battery"), CHARGING("Charging");
    val next get() = entries[(ordinal + 1) % entries.size]
}

/** Draws the car display. Plain drawing, so the phone's preview shows exactly the same picture. */
class Painter(context: Context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bold: Typeface = font(context, R.font.figtree_bold, Typeface.DEFAULT_BOLD)
    private val medium: Typeface = font(context, R.font.figtree_medium, Typeface.DEFAULT)
    private var k = Palette.night
    private val tabs = ArrayList<Pair<RectF, CarPage>>()
    private val path = Path()
    private val o = RectF()
    /** The height of the whole picture, so corners and margins match between big and small cards. */
    private var unit = 720f

    private fun font(c: Context, id: Int, other: Typeface) = try { ResourcesCompat.getFont(c, id) ?: other } catch (_: Exception) { other }

    /** The page whose name is at this spot, if any. */
    fun pageAt(x: Float, y: Float): CarPage? = tabs.firstOrNull { it.first.contains(x, y) }?.second

    fun draw(c: Canvas, area: Rect, st: EngineState, tiles: List<Tile>, units: Units, usual: Double, page: CarPage, night: Boolean, now: Long) {
        k = if (night) Palette.night else Palette.day
        tabs.clear()
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, c.width * 0.6f, max(1f, c.height.toFloat()), k.glow, k.ground, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, c.width.toFloat(), c.height.toFloat(), p); p.shader = null
        if (area.width() < 80 || area.height() < 80) return
        unit = min(area.width(), area.height()).toFloat()
        val w = area.width().toFloat(); val h = area.height().toFloat(); val pad = min(w, h) * 0.03f
        val body = RectF(area.left + pad, area.top + h * 0.125f, area.right - pad, area.bottom - pad)
        val d = TileData(st.snapshot, st.session, units, now, usual)
        header(c, RectF(area.left + pad, area.top.toFloat(), area.right - pad, body.top), st, page)
        when (page) {
            CarPage.DRIVING -> driving(c, body, d, tiles, st.trend, pad)
            CarPage.BATTERY -> battery(c, body, d, st.trend, pad)
            CarPage.CHARGING -> charging(c, body, d, st, pad)
        }
    }

    private fun header(c: Canvas, r: RectF, st: EngineState, page: CarPage) {
        val size = r.height() * 0.36f; val y = r.centerY() + size * 0.36f; val wide = r.width() > r.height() * 9
        p.typeface = bold; p.textSize = size
        val gap = size * 1.1f; val ws = CarPage.entries.map { p.measureText(it.label) }
        val total = ws.sum() + gap * CarPage.entries.size
        // In the middle when there's room (Android Auto's own button sits top right), otherwise from the left.
        var x = if (wide) r.centerX() - total / 2 else r.left
        for ((i, pg) in CarPage.entries.withIndex()) {
            val b = RectF(x, r.top + r.height() * 0.14f, x + ws[i] + gap, r.bottom - r.height() * 0.14f)
            if (pg == page) { p.color = k.inner; c.drawRoundRect(b, b.height() / 2, b.height() / 2, p) }
            text(c, pg.label, x + gap / 2, y, size, if (pg == page) k.ink else k.muted, if (pg == page) bold else medium)
            tabs += RectF(b.left, r.top, b.right, r.bottom) to pg; x = b.right
        }
        if (wide) {
            p.color = if (st.link == Link.LIVE) k.regen else k.draw; c.drawCircle(r.left + size * 0.5f, r.centerY(), size * 0.22f, p)
            fit(c, st.headline, r.left + size * 1.1f, y, size * 0.82f, r.centerX() - total / 2 - r.left - size * 2, k.muted, medium)
        }
    }

    // ---- pages ----

    private fun driving(c: Canvas, r: RectF, d: TileData, tiles: List<Tile>, trend: List<Point>, gap: Float) {
        val a = r.width() / r.height()
        val (cols, rows) = when { a > 2.5f -> 8 to 2; a > 1.9f -> 6 to 2; a > 1.25f -> 4 to 2; a > 0.8f -> 3 to 3; else -> 2 to 4 }
        cells(r, cols, rows, gap * 0.7f).zip(tiles).forEach { (b, t) -> tile(c, b, t, d, trend) }
    }

    private fun battery(c: Canvas, r: RectF, d: TileData, trend: List<Point>, gap: Float) {
        val wide = r.width() / r.height() > 1.3f
        val left = if (wide) RectF(r.left, r.top, r.left + r.width() * 0.56f, r.bottom) else RectF(r.left, r.top, r.right, r.top + r.height() * 0.44f)
        val rest = if (wide) RectF(left.right + gap, r.top, r.right, r.bottom) else RectF(r.left, left.bottom + gap, r.right, r.bottom)
        val b = card(c, left); val s = d.s; val cs = s.cells.values
        val ls = b.height() * 0.075f
        text(c, "Cells", b.left, b.top + ls, ls, k.muted, medium)
        if (cs.isEmpty()) text(c, "Reading the cells", b.left, b.top + ls * 3, ls * 1.1f, k.ink, medium)
        else {
            val avg = cs.average(); val facts = listOf("lowest" to "%.2f V".format(cs.min()), "average" to "%.2f V".format(avg), "highest" to "%.2f V".format(cs.max()), "spread" to "%.0f mV".format((cs.max() - cs.min()) * 1000))
            facts.forEachIndexed { i, (n, v) -> val x = b.left + i * b.width() / 4; fit(c, v, x, b.top + ls * 2.7f, ls * 1.35f, b.width() * 0.23f, k.ink, bold); fit(c, n, x, b.top + ls * 3.8f, ls * 0.85f, b.width() * 0.23f, k.muted, medium) }
            heat(c, RectF(b.left, b.top + ls * 4.6f, b.right, b.bottom), cs, 24)
        }
        val (top, mid, low) = cells(rest, 1, 3, gap)
        sensors(c, top, d); chart(c, mid, "Battery temperature", tempLines(trend), d.units) { d.units.temp(it) }
        cells(low, 3, 1, gap * 0.7f).zip(listOf(Tile.SOH, Tile.HEATER, Tile.LIFETIME)).forEach { (x, t) -> tile(c, x, t, d, trend) }
    }

    private fun charging(c: Canvas, r: RectF, d: TileData, st: EngineState, gap: Float) {
        val s = d.session?.takeIf { it.kind == Kind.CHARGE }
        if (s == null) {
            val b = card(c, r); val z = min(b.height() * 0.09f, b.width() * 0.05f)
            text(c, "Not charging", b.left, b.centerY() - z * 0.4f, z * 1.3f, k.ink, bold)
            fit(c, "Plug in and this page opens by itself, with live power, current and temperature.", b.left, b.centerY() + z, z * 0.75f, b.width(), k.muted, medium)
            return
        }
        val t = Trends.since(st.trend, s.start); val now = d.s
        val power = listOf(Line(t.map { it.t to -it.kw }, k.regen)); val amps = listOf(Line(t.mapNotNull { x -> x.requestA?.let { x.t to it } }, k.cool), Line(t.mapNotNull { x -> x.amps?.let { x.t to -it } }, k.regen))
        val kw = "%.0f kW".format(-(now.powerKw ?: 0.0))
        fun ring(b0: RectF) {
            val b = card(c, b0); val ls = min(b.height() * 0.07f, b.width() * 0.1f)
            text(c, if (s.dc) "DC fast charge" else "AC charge", b.left, b.top + ls, ls, k.regen, bold)
            val soc = now[Sig.SOC] ?: now[Sig.SOC_BMS] ?: 0.0
            val area = RectF(b.left, b.top + ls * 1.6f, b.right, b.bottom - ls * 2.6f)
            ring(c, area, soc / 100, k.regen, Tile.num(soc), "%", (s.socStart ?: 0.0) / 100)
            fit(c, "from ${s.socStart?.roundToInt() ?: "?"}%, ${Tile.ENERGY.view(d).value} kWh in the battery", b.left, b.bottom - ls * 0.4f, ls * 0.95f, b.width(), k.muted, medium)
        }
        val time = Tile.CHARGE.view(d)
        fun number(b0: RectF, label: String, v: String, u: String) = value(c, card(c, b0), label, v, u, "", k.ink, null)
        val none = d.units
        if (r.width() / r.height() > 1.3f) {
            val u = r.width() / 12
            ring(RectF(r.left, r.top, r.left + u * 3 - gap, r.bottom))
            val m = cells(RectF(r.left + u * 3, r.top, r.left + u * 9.6f - gap, r.bottom), 2, 2, gap)
            chart(c, m[0], "Charging power", power, none, kw, true) { it }
            chart(c, m[1], "Current: asked for and getting", amps, none, "%.0f A".format(-(now[Sig.PACK_A] ?: 0.0)), true) { it }
            chart(c, m[2], "Pack voltage", listOf(Line(t.mapNotNull { x -> x.volts?.let { x.t to it } }, k.steel)), none, "%.0f V".format(now[Sig.PACK_V] ?: 0.0)) { it }
            chart(c, m[3], "Battery temperature", tempLines(t), d.units) { d.units.temp(it) }
            val e = cells(RectF(r.left + u * 9.6f, r.top, r.right, r.bottom), 1, 3, gap)
            number(e[0], "Charging for", Tile.duration(s.seconds), ""); number(e[1], "Added", time.value, "kWh"); tile(c, e[2], Tile.CELLS, d, t)
        } else {
            val rows = cells(r, 1, 3, gap); val top = cells(rows[0], 2, 1, gap); ring(top[0])
            val two = cells(top[1], 1, 2, gap); number(two[0], "Charging for", Tile.duration(s.seconds), ""); number(two[1], "Added", time.value, "kWh")
            chart(c, rows[1], "Charging power", power, none, kw, true) { it }; chart(c, rows[2], "Battery temperature", tempLines(t), d.units) { d.units.temp(it) }
        }
    }

    private fun tempLines(t: List<Point>) = listOf(Line(t.mapNotNull { x -> x.tMax?.let { x.t to it } }, k.draw), Line(t.mapNotNull { x -> x.tMin?.let { x.t to it } }, k.steel))

    private fun sensors(c: Canvas, r: RectF, d: TileData) {
        val b = card(c, r); val ls = b.height() * 0.15f; val t = d.s.moduleTemps.values.toList()
        text(c, "Battery sensors", b.left, b.top + ls, ls, k.muted, medium)
        if (t.isEmpty()) return
        val per = (t.size + 1) / 2
        cells(RectF(b.left, b.top + ls * 1.6f, b.right, b.bottom), per, 2, b.height() * 0.045f).zip(t).forEach { (x, v) -> block(c, x, "${d.units.temp(v).roundToInt()}°", warm(k, v)) }
    }

    // ---- one tile ----

    fun tile(c: Canvas, r: RectF, t: Tile, d: TileData, trend: List<Point>) {
        val b = card(c, r); val v = t.view(d); val s = d.s; val u = d.units
        val ls = min(b.height() * 0.13f, b.width() * 0.15f)
        val under = RectF(b.left, b.top + ls * 1.55f, b.right, b.bottom)
        fun label() = fit(c, v.label, b.left, b.top + ls * 0.95f, ls, b.width(), k.muted, medium)
        when (t) {
            Tile.SOC -> { label(); val x = (s[Sig.SOC] ?: s[Sig.SOC_BMS]); ring(c, under, (x ?: 0.0) / 100, if (v.level == Level.NORMAL) k.steel else k.alert, x?.roundToInt()?.toString() ?: "–", "%", null, v.stale) }
            Tile.REAR, Tile.FRONT, Tile.MOTORS -> { label(); val f = (t.bar(d) as? Bar.Fill)?.x ?: 0.0; ring(c, under, f, k.steel, v.value, "rpm", null, v.stale) }
            Tile.TIRES, Tile.TIRE_TEMP -> { label(); if (v.corners.isEmpty()) dash(c, under) else {
                val col = v.corners.map { when (it.second) { Level.ALERT -> k.alert; Level.WATCH -> k.draw; else -> k.regen } }
                cells(under, 2, 2, b.height() * 0.045f).zip(v.corners).forEachIndexed { i, (x, y) -> block(c, x, y.first, if (v.stale) k.off else if (t == Tile.TIRES) col[i] else k.steel) } } }
            Tile.CLIMATE -> { label(); val x = cells(under, 1, 2, b.height() * 0.05f)
                s[Sig.CABIN_C]?.let { block(c, x[0], "In ${u.temp(it).roundToInt()}°", warm(k, it)) } ?: dash(c, x[0]); s[Sig.OUTSIDE_C]?.let { block(c, x[1], "Out ${u.temp(it).roundToInt()}°", warm(k, it)) } }
            Tile.CELLS, Tile.CELL_DELTA -> { label(); if (s.cells.isEmpty()) dash(c, under) else {
                val num = under.height() * 0.24f; heat(c, RectF(under.left, under.top, under.right, under.bottom - num * 1.35f), s.cells.values, 16)
                val e = text(c, v.value, b.left, b.bottom, num, color(v), bold); fit(c, if (b.width() < num * 4.6f) "mV" else "mV spread", e + num * 0.25f, b.bottom, num * 0.62f, b.right - e - num * 0.25f, k.muted, medium) } }
            Tile.PACK -> { label(); listOf(v.value to "V", (s[Sig.PACK_A]?.roundToInt()?.toString() ?: "–") to "A", (s.powerKw?.let { "%.1f".format(it) } ?: "–") to "kW").forEachIndexed { i, (n, un) ->
                val y = under.top + under.height() * (0.28f + i * 0.345f); val z = under.height() * 0.27f; val e = fit(c, n, b.left, y, z, b.width() - z * 1.15f, if (v.stale) k.muted else k.ink, bold); text(c, un, e + z * 0.2f, y, z * 0.6f, k.muted, medium) } }
            Tile.PACK_TEMP, Tile.HEATER -> {
                val pts = Trends.since(trend, d.now - 1_800_000, 60); val lines = if (t == Tile.HEATER) listOf(Line(pts.mapNotNull { x -> x.heater?.let { x.t to it } }, k.draw)) else tempLines(pts)
                val eta = if (t == Tile.HEATER) Trends.minutesToWarm(trend)?.let { "${u.temp(Trends.WARM_C).roundToInt()}° in $it min" } else null
                val end = value(c, b, v.label, v.value, v.unit, eta ?: v.detail, if (v.stale) k.muted else s[if (t == Tile.HEATER) Sig.HEATER else Sig.TEMP_MIN]?.let { warm(k, it) } ?: k.muted, null)
                plot(c, RectF(b.left, end, b.right, b.bottom), lines, false)
            }
            Tile.LIGHTS -> { label(); lamp(c, under, v) }
            Tile.TRIP -> { val x = d.session?.takeIf { it.kind == Kind.DRIVE }; val end = value(c, b, v.label, v.value, v.unit, "", color(v), null); if (x != null) { val z = b.height() * 0.13f
                fit(c, "%.1f kWh used".format(x.netKwh), b.left, end + z * 0.9f, z, b.width(), k.ink, medium); fit(c, Tile.duration(x.seconds), b.left, end + z * 2.3f, z, b.width(), k.muted, medium) } }
            Tile.POWER, Tile.SPEED -> { val kw = s.powerKw ?: 0.0; val col = if (t == Tile.SPEED) color(v) else if (v.stale) k.muted else if (kw < -0.5) k.regen else if (kw > 0.5) k.draw else k.ink
                val end = value(c, b, v.label, v.value, v.unit, v.detail, col, t.bar(d)); val pts = Trends.since(trend, d.now - 300_000, 60)
                // The last five minutes, in the space above the bar.
                val room = RectF(b.left, end, b.right, b.bottom - b.height() * 0.17f)
                if (room.height() > b.height() * 0.16f) plot(c, room, listOf(Line(pts.mapNotNull { x -> (if (t == Tile.POWER) x.kw else x.kmh)?.let { x.t to it } }, k.muted)), false) }
            Tile.AUX -> value(c, b, v.label, v.value, v.unit, s[Sig.AUX_SOC]?.let { "${it.roundToInt()}% charged" } ?: v.detail, color(v), t.bar(d))
            Tile.RANGE, Tile.ENERGY -> value(c, b, v.label, v.value, v.unit, if (t == Tile.RANGE) s[Sig.ENERGY_KWH]?.let { "%.0f kWh left".format(it) } ?: "" else "", color(v), t.bar(d))
            Tile.EFFICIENCY -> value(c, b, v.label, v.value, v.unit, "usually %.1f".format(u.efficiency(d.usualKmPerKwh)), color(v), t.bar(d))
            else -> value(c, b, v.label, v.value, v.unit, v.detail, color(v), t.bar(d))
        }
    }

    /** Label, big number, a word, and a bar along the bottom. Returns where the free space under the words starts. */
    private fun value(c: Canvas, b: RectF, label: String, v: String, unit: String, detail: String, col: Int, bar: Bar?): Float {
        val h = b.height(); val ls = min(h * 0.13f, b.width() * 0.15f)
        fit(c, label, b.left, b.top + ls * 0.95f, ls, b.width(), k.muted, medium)
        val vs = min(h * 0.3f, b.width() * 0.38f); val y = b.top + ls * 1.6f + vs * 0.95f
        p.typeface = medium; p.textSize = ls * 1.05f; val uw = if (unit.isEmpty()) 0f else p.measureText(unit) + ls * 0.35f
        val e = fit(c, v, b.left, y, vs, b.width() - uw, col, bold)
        if (unit.isNotEmpty()) text(c, unit, e + ls * 0.35f, y, ls * 1.05f, k.muted, medium)
        if (detail.isNotEmpty()) fit(c, detail, b.left, y + ls * 1.45f, ls, b.width(), k.muted, medium)
        bar?.let { bar(c, RectF(b.left, b.bottom - h * 0.095f, b.right, b.bottom), it, col) }
        return y + ls * (if (detail.isNotEmpty()) 2f else 0.6f)
    }

    private fun bar(c: Canvas, r: RectF, b: Bar, col: Int) {
        val rr = r.height() / 2
        when (b) {
            is Bar.Fill -> { val t = RectF(r.left, r.centerY() - rr * 0.7f, r.right, r.centerY() + rr * 0.7f); p.color = k.off; c.drawRoundRect(t, rr, rr, p); if (b.x > 0) { p.color = k.steel; c.drawRoundRect(RectF(t.left, t.top, t.left + max(t.height(), t.width() * b.x.toFloat()), t.bottom), rr, rr, p) } }
            is Bar.Middle -> { val t = RectF(r.left, r.centerY() - rr * 0.7f, r.right, r.centerY() + rr * 0.7f); p.color = k.off; c.drawRoundRect(t, rr, rr, p); val m = t.centerX(); val e = m + t.width() / 2 * b.x.toFloat()
                p.color = if (b.x < 0) k.regen else k.draw; c.drawRoundRect(RectF(min(m, e), t.top, max(m, e), t.bottom), rr * 0.5f, rr * 0.5f, p); p.color = k.muted; c.drawRect(m - rr * 0.18f, r.top - rr * 0.3f, m + rr * 0.18f, r.bottom + rr * 0.3f, p) }
            is Bar.Pixels -> { val n = 12; val pitch = r.width() / n; val lit = (b.x * n).roundToInt(); for (i in 0 until n) { p.color = if (i < lit) (b.temp?.let { warm(k, it) } ?: k.steel) else k.off; val s = pitch * 0.78f; c.drawRoundRect(RectF(r.left + i * pitch, r.top, r.left + i * pitch + s, r.bottom), rr * 0.4f, rr * 0.4f, p) } }
        }
    }

    // ---- pieces ----

    /** Returns the space inside the card. */
    private fun card(c: Canvas, r: RectF): RectF { val q = min(min(r.width(), r.height()) * 0.1f, unit * 0.035f); p.color = k.card; p.style = Paint.Style.FILL; c.drawRoundRect(r, q * 1.15f, q * 1.15f, p); return RectF(r.left + q, r.top + q, r.right - q, r.bottom - q) }

    private fun cells(r: RectF, cols: Int, rows: Int, gap: Float): List<RectF> {
        val w = (r.width() - gap * (cols - 1)) / cols; val h = (r.height() - gap * (rows - 1)) / rows
        return (0 until cols * rows).map { i -> val x = r.left + (i % cols) * (w + gap); val y = r.top + (i / cols) * (h + gap); RectF(x, y, x + w, y + h) }
    }

    private fun block(c: Canvas, r: RectF, s: String, col: Int) {
        p.color = col; val q = min(r.width(), r.height()) * 0.16f; c.drawRoundRect(r, q, q, p)
        p.typeface = bold; var z = r.height() * 0.5f; p.textSize = z; val w = p.measureText(s); if (w > r.width() * 0.86f) z *= r.width() * 0.86f / w; p.textSize = z
        text(c, s, r.centerX() - p.measureText(s) / 2, r.centerY() + z * 0.35f, z, if (col == k.off) k.muted else k.on, bold)
    }

    /** Open at the bottom, like a gauge. [from]: a mark where the charge began. */
    private fun ring(c: Canvas, r: RectF, x: Double, col: Int, value: String, unit: String, from: Double?, stale: Boolean = false) {
        val s = min(r.width(), r.height() * 1.12f); val w = s * 0.1f; val cx = r.centerX(); val cy = r.centerY() + s * 0.06f
        o.set(cx - s / 2 + w / 2, cy - s / 2 + w / 2, cx + s / 2 - w / 2, cy + s / 2 - w / 2)
        p.style = Paint.Style.STROKE; p.strokeWidth = w; p.strokeCap = Paint.Cap.ROUND
        p.color = k.off; c.drawArc(o, 135f, 270f, false, p)
        val f = x.coerceIn(0.0, 1.0).toFloat()
        if (f > 0.004f) { p.color = if (stale) k.muted else if (from != null) k.steel else col; c.drawArc(o, 135f, 270f * f, false, p) }
        if (from != null && f > from) { p.color = col; val a = from.toFloat(); c.drawArc(o, 135f + 270f * a, 270f * (f - a), false, p) }
        p.style = Paint.Style.FILL
        val z = s * 0.29f; p.typeface = bold; p.textSize = z; val tw = min(p.measureText(value), s * 0.62f)
        fit(c, value, cx - tw / 2, cy + z * 0.34f, z, s * 0.62f, if (stale || value == "–") k.muted else k.ink, bold)
        p.typeface = medium; p.textSize = s * 0.13f; text(c, unit, cx - p.measureText(unit) / 2, cy + z * 0.34f + s * 0.17f, s * 0.13f, k.muted, medium)
    }

    private fun heat(c: Canvas, r: RectF, v: Collection<Double>, per: Int) {
        val avg = v.average(); val rows = (v.size + per - 1) / per; val px = r.width() / per; val py = min(r.height() / rows, px * 1.3f)
        v.forEachIndexed { i, x -> p.color = cellColor(k, x, avg); val a = r.left + (i % per) * px; val b = r.top + (i / per) * py; val q = min(px, py) * 0.18f; c.drawRoundRect(RectF(a, b, a + px * 0.86f, b + py * 0.86f), q, q, p) }
    }

    /** Headlamp made of light pixels; beams only when they are on. */
    private fun lamp(c: Canvas, r: RectF, v: TileView) {
        val on = v.value == "On" || v.value == "High"; val z = min(r.width() / 3.4f, r.height() * 0.24f); val x0 = r.left; val y0 = r.top + r.height() * 0.08f
        p.color = if (on) k.steel else k.off
        for (i in 0..1) for (j in 0..1) c.drawRoundRect(RectF(x0 + i * z * 0.62f, y0 + j * z * 0.95f, x0 + i * z * 0.62f + z * 0.52f, y0 + j * z * 0.95f + z * 0.8f), z * 0.1f, z * 0.1f, p)
        if (on) for (j in 0..2) c.drawRoundRect(RectF(x0 + z * 1.55f, y0 + z * (0.12f + j * 0.65f), x0 + z * (if (v.value == "High") 3.3f else 2.7f), y0 + z * (0.3f + j * 0.65f)), z * 0.1f, z * 0.1f, p)
        fit(c, v.value, r.left, r.bottom, r.height() * 0.26f, r.width(), if (v.stale || v.value == "–") k.muted else k.ink, bold)
    }

    private fun dash(c: Canvas, r: RectF) { text(c, "–", r.left, r.top + r.height() * 0.5f, r.height() * 0.4f, k.muted, bold) }

    class Line(val pts: List<Pair<Long, Double>>, val color: Int)

    private fun chart(c: Canvas, r: RectF, title: String, lines: List<Line>, u: Units, now: String? = null, zero: Boolean = false, f: (Double) -> Double) {
        val b = card(c, r); val ls = min(b.height() * 0.15f, b.width() * 0.055f)
        val all = lines.flatMap { it.pts }.map { f(it.second) }
        val right = now ?: if (lines.size == 2 && lines.all { it.pts.isNotEmpty() }) "${f(lines[1].pts.last().second).roundToInt()} to ${f(lines[0].pts.last().second).roundToInt()}${u.tempUnit}" else ""
        p.typeface = bold; p.textSize = ls * 1.25f; val rw = p.measureText(right)
        text(c, right, b.right - rw, b.top + ls * 1.05f, ls * 1.25f, k.ink, bold); fit(c, title, b.left, b.top + ls, ls, b.width() - rw - ls, k.muted, medium)
        if (all.size < 4) return
        val a = RectF(b.left, b.top + ls * 2f, b.right, b.bottom); val lo = if (zero) min(0.0, all.min()) else all.min(); val hi = all.max()
        p.typeface = medium; p.textSize = ls * 0.8f; val lw = max(p.measureText("%.0f".format(hi)), p.measureText("%.0f".format(lo))) + ls * 0.5f
        text(c, "%.0f".format(hi), a.left, a.top + ls * 0.7f, ls * 0.8f, k.muted, medium); text(c, "%.0f".format(lo), a.left, a.bottom, ls * 0.8f, k.muted, medium)
        plot(c, RectF(a.left + lw, a.top, a.right, a.bottom), lines.map { l -> Line(l.pts.map { it.first to f(it.second) }, l.color) }, zero)
    }

    private fun plot(c: Canvas, r: RectF, lines: List<Line>, zero: Boolean) {
        val all = lines.flatMap { it.pts }; if (all.size < 4 || r.height() < 6) return
        var lo = all.minOf { it.second }; var hi = all.maxOf { it.second }; if (zero) lo = min(0.0, lo)
        if (hi - lo < 1) { hi += 0.5; lo -= 0.5 }
        val t0 = all.minOf { it.first }; val span = max(1L, all.maxOf { it.first } - t0); val w = max(2f, r.height() * 0.035f)
        p.color = k.line; c.drawRect(r.left, r.bottom - 1f, r.right, r.bottom, p); c.drawRect(r.left, r.top, r.right, r.top + 1f, p)
        for (l in lines) {
            if (l.pts.size < 2) continue
            path.reset(); l.pts.forEachIndexed { i, (t, v) -> val x = r.left + r.width() * (t - t0) / span; val y = r.bottom - w - ((v - lo) / (hi - lo)).toFloat() * (r.height() - 2 * w); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
            p.style = Paint.Style.STROKE; p.strokeWidth = w; p.strokeJoin = Paint.Join.ROUND; p.strokeCap = Paint.Cap.ROUND; p.color = l.color; c.drawPath(path, p); p.style = Paint.Style.FILL
        }
    }

    private fun color(v: TileView) = when { v.stale || v.value == "–" -> k.muted; v.level == Level.ALERT -> k.alert; v.level == Level.WATCH -> k.draw; else -> k.ink }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, f: Typeface): Float {
        p.textSize = size; p.color = color; p.typeface = f; p.style = Paint.Style.FILL; c.drawText(s, x, y, p); return x + p.measureText(s)
    }
    /** Same, made smaller if it wouldn't fit. */
    private fun fit(c: Canvas, s: String, x: Float, y: Float, size: Float, max: Float, color: Int, f: Typeface): Float {
        p.textSize = size; p.typeface = f; val w = p.measureText(s); return text(c, s, x, y, if (w > max && w > 0) size * max(0f, max) / w else size, color, f)
    }

    companion object {
        fun cellColor(k: Palette, v: Double, avg: Double): Int { val mv = (v - avg) * 1000; return when { mv < -50 -> k.alert; mv < -15 -> k.draw; mv > 15 -> k.cool; else -> k.regen } }
        fun warm(k: Palette, c: Double): Int = when (Warmth.of(c)) { Warmth.COLD -> k.cool; Warmth.COOL -> k.steel; Warmth.IDEAL -> k.regen; Warmth.WARM -> k.draw; Warmth.HOT -> k.alert }
    }
}
