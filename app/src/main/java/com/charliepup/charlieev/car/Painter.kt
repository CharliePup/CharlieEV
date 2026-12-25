package com.charliepup.charlieev.car

import android.graphics.*
import com.charliepup.charlieev.EngineState
import com.charliepup.charlieev.Link
import com.charliepup.charlieev.Palette
import com.charliepup.charlieev.core.*
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CarPage(val next: String) { TILES("Battery"), BATTERY("Tiles") }

/** Draws the car screen. Plain drawing, so the phone can show exactly the same picture as a preview. */
class Painter {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val num = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val word = Typeface.create("sans-serif", Typeface.NORMAL)
    private lateinit var k: Palette

    fun draw(c: Canvas, area: Rect, st: EngineState, tiles: List<Tile>, units: Units, usual: Double, page: CarPage, night: Boolean, now: Long) {
        k = if (night) Palette.night else Palette.day
        c.drawColor(k.ground)
        if (area.width() < 60 || area.height() < 60) return
        val w = area.width().toFloat(); val h = area.height().toFloat(); val pad = minOf(w, h) * 0.045f
        val l = area.left + pad; val r = area.right - pad; val t = area.top + pad * 0.8f; val b = area.bottom - pad * 0.6f
        val d = TileData(st.snapshot, st.session, units, now, usual)
        val headH = (b - t) * 0.19f
        header(c, l, t, r, t + headH, d, st)
        val top = t + headH + pad * 0.5f
        if (page == CarPage.TILES) grid(c, l, top, r, b, d, tiles) else battery(c, l, top, r, b, d)
    }

    /** Charge level as a double row of square pixels, like the car's own lights. */
    private fun header(c: Canvas, l: Float, t: Float, r: Float, b: Float, d: TileData, st: EngineState) {
        val soc = Tile.SOC.view(d); val h = b - t
        val x = text(c, soc.value, l, b - h * 0.14f, h * 0.98f, color(soc), num)
        val x2 = text(c, "%", x + h * 0.08f, b - h * 0.14f, h * 0.42f, k.muted, num)
        val from = x2 + h * 0.35f
        if (st.link != Link.LIVE) { fit(c, st.headline, from, b - h * 0.3f, h * 0.44f, r - from, k.muted, word); return }
        val level = d.s[Sig.SOC] ?: d.s[Sig.SOC_BMS] ?: 0.0
        val rows = 2; val gap = h * 0.07f; val size = (h * 0.72f - gap) / rows
        val cols = ((r - from + gap) / (size + gap)).toInt().coerceIn(1, 50)
        val total = cols * rows; val lit = (level / 100 * total).roundToInt()
        p.style = Paint.Style.FILL
        for (i in 0 until total) {
            val cx = from + (i / rows) * (size + gap); val cy = t + h * 0.14f + (i % rows) * (size + gap)
            p.color = if (i < lit) (if (soc.level == Level.NORMAL) k.steel else k.alert) else k.off
            c.drawRect(cx, cy, cx + size, cy + size, p)
        }
    }

    private fun grid(c: Canvas, l: Float, t: Float, r: Float, b: Float, d: TileData, tiles: List<Tile>) {
        val wide = (r - l) / (b - t) > 1.25f
        val cols = if (wide) 4 else 2; val rows = if (wide) 2 else 4
        val cw = (r - l) / cols; val ch = (b - t) / rows
        p.color = k.line; p.strokeWidth = maxOf(1f, (b - t) * 0.004f)
        for (i in 0 until rows) c.drawLine(l, t + i * ch, r, t + i * ch, p)
        tiles.take(8).forEachIndexed { i, tile -> tile(c, l + (i % cols) * cw, t + (i / cols) * ch, cw, ch, tile, tile.view(d), d) }
    }

    private fun tile(c: Canvas, x: Float, y: Float, w: Float, h: Float, tile: Tile, v: TileView, d: TileData) {
        val right = w * 0.92f
        fit(c, v.label, x, y + h * 0.24f, h * 0.155f, right, k.muted, word)
        val col = color(v)
        if (tile == Tile.TIRES || tile == Tile.TIRE_TEMP) {
            if (v.corners.isEmpty()) { val e = text(c, v.value, x, y + h * 0.56f, h * 0.31f, col, num); text(c, v.unit, e + h * 0.06f, y + h * 0.56f, h * 0.14f, k.muted, word); return }
            var e = x
            v.corners.forEachIndexed { i, (s, l) ->
                val end = fit(c, s, x + (i % 2) * right * 0.36f, y + h * (if (i < 2) 0.56f else 0.88f), h * 0.31f, right * 0.31f, color(v.copy(level = l)), num)
                if (i == 1) e = end
            }
            text(c, v.unit, e + h * 0.06f, y + h * 0.56f, h * 0.14f, k.muted, word)
            return
        }
        p.textSize = h * 0.17f; p.typeface = word
        val uw = if (v.unit.isEmpty()) 0f else p.measureText(v.unit) + h * 0.05f
        val e = fit(c, v.value, x, y + h * 0.66f, h * 0.46f, right - uw, col, num)
        if (v.unit.isNotEmpty()) text(c, v.unit, e + h * 0.05f, y + h * 0.66f, h * 0.17f, k.muted, word)
        if (tile == Tile.POWER) power(c, x, y + h * 0.77f, right, h * 0.11f, d.s.powerKw ?: 0.0, v.stale)
        else if (v.detail.isNotEmpty()) fit(c, v.detail, x, y + h * 0.87f, h * 0.14f, right, k.muted, word)
    }

    /** Regen fills left from the middle, use fills right. */
    private fun power(c: Canvas, x: Float, y: Float, w: Float, size0: Float, kw: Double, stale: Boolean) {
        val n = 6; val gap = size0 * 0.22f; val size = minOf(size0, (w - gap * 13) / 13)
        val mid = x + n * (size + gap)
        val lit = if (abs(kw) < 0.5) 0 else (abs(kw) / 15).toInt().coerceIn(0, n - 1) + 1
        for (i in 0 until n) {
            p.color = if (kw < 0 && i < lit && !stale) k.regen else k.off
            c.drawRect(mid - (i + 1) * (size + gap), y, mid - (i + 1) * (size + gap) + size, y + size, p)
            p.color = if (kw > 0 && i < lit && !stale) k.draw else k.off
            c.drawRect(mid + gap + i * (size + gap), y, mid + gap + i * (size + gap) + size, y + size, p)
        }
        p.color = k.muted; c.drawRect(mid - gap * 0.35f, y - size * 0.2f, mid + gap * 0.35f, y + size * 1.2f, p)
    }

    /** Every cell as one pixel, coloured by how far it sits from the average. */
    private fun battery(c: Canvas, l: Float, t: Float, r: Float, b: Float, d: TileData) {
        val h = b - t; val side = listOf(Tile.CELL_DELTA, Tile.PACK_TEMP, Tile.AUX, Tile.SOH)
        val wide = (r - l) / h > 1.25f
        val gr = if (wide) l + (r - l) * 0.62f else r
        val gb = if (wide) b else t + h * 0.5f
        val cells = d.s.cells
        if (cells.isEmpty()) fit(c, "Reading the cells…", l, t + h * 0.2f, h * 0.08f, gr - l, k.muted, word)
        else {
            val per = if (wide) 24 else 24; val rows = (cells.size + per - 1) / per
            val avg = cells.values.average(); val pitch = minOf((gr - l) / per, (gb - t - h * 0.14f) / rows); val s = pitch * 0.8f
            fit(c, "${cells.size} cells, average %.2f V".format(avg), l, t + h * 0.08f, h * 0.075f, gr - l, k.muted, word)
            cells.values.forEachIndexed { i, v ->
                p.color = cellColor(k, v, avg); val x = l + (i % per) * pitch; val y = t + h * 0.14f + (i / per) * pitch
                c.drawRect(x, y, x + s, y + s, p)
            }
        }
        if (wide) { val cw = (r - gr) / 2 - h * 0.03f; side.forEachIndexed { i, x -> tile(c, gr + h * 0.06f + (i % 2) * cw, t + (i / 2) * h / 2, cw, h / 2, x, x.view(d), d) } }
        else side.forEachIndexed { i, x -> tile(c, l + (i % 2) * (r - l) / 2, gb + (i / 2) * h / 4, (r - l) / 2, h / 4, x, x.view(d), d) }
    }

    private fun color(v: TileView) = when { v.stale || v.value == "–" -> k.muted; v.level == Level.ALERT -> k.alert; v.level == Level.WATCH -> k.draw; else -> k.ink }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, f: Typeface): Float {
        p.textSize = size; p.color = color; p.typeface = f; p.style = Paint.Style.FILL; c.drawText(s, x, y, p); return x + p.measureText(s)
    }
    /** Same, made smaller if it wouldn't fit. */
    private fun fit(c: Canvas, s: String, x: Float, y: Float, size: Float, max: Float, color: Int, f: Typeface): Float {
        p.textSize = size; p.typeface = f; val w = p.measureText(s); return text(c, s, x, y, if (w > max) size * max / w else size, color, f)
    }

    companion object {
        fun cellColor(k: Palette, v: Double, avg: Double): Int { val mv = (v - avg) * 1000; return when { mv < -50 -> k.alert; mv < -15 -> k.draw; mv > 15 -> k.regen; else -> k.steel } }
    }
}
