package com.charliepup.charlieev.model

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.sqrt

// The IONIQ 5's lamps, from My IONIQ 5 (ui/CarEffects.kt), placed by projecting points measured off the model.

private val pa = DoubleArray(3)
private val pb = DoubleArray(3)
private fun v(x: Double, y: Double, z: Double) = doubleArrayOf(x, y, z)
private fun smoothstep(e0: Double, e1: Double, x: Double): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0.0, 1.0)
    return (t * t * (3 - 2 * t)).toFloat()
}

/** A lamp as points along one side of the car (x >= 0 is mirrored), as height and depth. */
private class Lamp(val points: List<DoubleArray>)

private fun lamp(vararg p: Triple<Double, Double, Double>) = Lamp(p.map { v(it.first, it.second, it.third) })

// Measured off car.glb.
private val TAIL_LOW = lamp(Triple(0.57, 0.49, -2.26), Triple(0.67, 0.49, -2.233), Triple(0.77, 0.49, -2.19))

/** Head and tail lamps, always lit as in My IONIQ 5. [bright]: the real headlights are on, so they shine. */
fun DrawScope.drawLamps(cam: CarCamera, tailgateOpen: Boolean, bright: Boolean) {
    if (bright) drawShine(cam)
    drawHeadlamps(cam)
    val red = Color(0xFFFF2A2A)
    val hot = Color(0xFFFF8A80)
    if (!tailgateOpen) drawPixelBar(cam, red, hot)
    drawLamp(cam, TAIL_LOW, -1.0, red, hot)
}

/** Depth of the nose across the headlamps, by distance from the middle. */
private fun noseDepth(x: Double): Double {
    val xs = doubleArrayOf(0.45, 0.55, 0.65, 0.75, 0.83)
    val zs = doubleArrayOf(2.255, 2.24, 2.202, 2.113, 1.996)
    var i = 0
    while (i < xs.size - 2 && x > xs[i + 1]) i++
    // A touch proud of the surface.
    return zs[i] + (zs[i + 1] - zs[i]) * ((x - xs[i]) / (xs[i + 1] - xs[i])) + 0.012
}

private const val HEAD_TOP = 0.742
private const val HEAD_BOTTOM = 0.678
private const val HEAD_SIDE = 0.030
private const val HEAD_BASE = 0.024

/** The IONIQ 5's headlamps: two square U-shaped pixel lamps on each side. */
private fun DrawScope.drawHeadlamps(cam: CarCamera) {
    for (side in doubleArrayOf(-1.0, 1.0)) {
        for ((from, to) in listOf(0.47 to 0.605, 0.645 to 0.78)) {
            val mid = (from + to) / 2
            val len = sqrt((mid * 0.7) * (mid * 0.7) + 1.0)
            val k = smoothstep(0.05, 0.4, cam.facing(v(side * mid, 0.71, noseDepth(mid)), v(side * mid * 0.7 / len, 0.0, 1.0 / len)))
            if (k <= 0.01f) continue
            val outline = listOf(
                from to HEAD_TOP, from to HEAD_BOTTOM, mid to HEAD_BOTTOM, to to HEAD_BOTTOM, to to HEAD_TOP,
                to - HEAD_SIDE to HEAD_TOP, to - HEAD_SIDE to HEAD_BOTTOM + HEAD_BASE, mid to HEAD_BOTTOM + HEAD_BASE,
                from + HEAD_SIDE to HEAD_BOTTOM + HEAD_BASE, from + HEAD_SIDE to HEAD_TOP,
            )
            val path = androidx.compose.ui.graphics.Path()
            var ppm = 0f
            var visible = true
            outline.forEachIndexed { i, (x, y) ->
                if (!cam.project(side * x, y, noseDepth(x), pa)) visible = false
                if (i == 0) path.moveTo(pa[0].toFloat(), pa[1].toFloat()) else path.lineTo(pa[0].toFloat(), pa[1].toFloat())
                ppm = cam.pixelsPerMetre(pa[2]).toFloat()
            }
            if (!visible) continue
            path.close()
            fun stroke(width: Float) = androidx.compose.ui.graphics.drawscope.Stroke(width, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            val glow = Color(0xFFCFE4FF)
            drawPath(path, glow.copy(alpha = 0.12f * k), style = stroke(ppm * 0.045f))
            drawPath(path, glow.copy(alpha = 0.28f * k), style = stroke(ppm * 0.020f))
            drawPath(path, Color.White.copy(alpha = 0.97f * k))
        }
    }
}

/** Depth of the rear face across the light bar, by distance from the middle. */
private fun tailDepth(x: Double): Double {
    val xs = doubleArrayOf(0.0, 0.2, 0.4, 0.6, 0.72, 0.79)
    val zs = doubleArrayOf(-2.285, -2.275, -2.246, -2.19, -2.138, -2.082)
    val d = kotlin.math.abs(x)
    var i = 0
    while (i < xs.size - 2 && d > xs[i + 1]) i++
    return zs[i] + (zs[i + 1] - zs[i]) * ((d - xs[i]) / (xs[i + 1] - xs[i]))
}

private const val BAR_LOW = 0.864
private const val BAR_HIGH = 0.936

/**
 * The IONIQ 5's parametric pixel bar: two hollow pixel boxes on each side, with a dim grid of
 * pixels across the middle.
 */
private fun DrawScope.drawPixelBar(cam: CarCamera, glow: Color, core: Color) {
    fun seen(x: Double): Float {
        val len = sqrt((x * 0.7) * (x * 0.7) + 1.0)
        return smoothstep(0.05, 0.4, cam.facing(v(x, 0.9, tailDepth(x)), v(x * 0.7 / len, 0.0, -1.0 / len)))
    }

    // The grid between the boxes: small squares, fading in toward the boxes.
    for (column in -15..15) {
        val x = column * 0.025
        val k = seen(x)
        if (k <= 0.01f) continue
        for (row in 0..3) {
            val y = BAR_LOW + 0.009 + row * 0.018
            if (!cam.project(x, y, tailDepth(x), pa)) continue
            val size = (cam.pixelsPerMetre(pa[2]) * 0.010).toFloat()
            drawRect(
                glow.copy(alpha = (0.28f + 0.22f * (kotlin.math.abs(column) / 15f)) * k),
                Offset(pa[0].toFloat() - size / 2, pa[1].toFloat() - size / 2), androidx.compose.ui.geometry.Size(size, size),
            )
        }
    }

    for (side in doubleArrayOf(-1.0, 1.0)) {
        for ((from, to) in listOf(0.415 to 0.585, 0.625 to 0.79)) {
            val k = seen(side * (from + to) / 2)
            if (k <= 0.01f) continue
            val mid = (from + to) / 2
            val outline = listOf(
                from to BAR_LOW, mid to BAR_LOW, to to BAR_LOW, to to BAR_HIGH, mid to BAR_HIGH, from to BAR_HIGH, from to BAR_LOW,
            )
            val path = androidx.compose.ui.graphics.Path()
            var ppm = 0f
            var visible = true
            outline.forEachIndexed { i, (x, y) ->
                if (!cam.project(side * x, y, tailDepth(x), pa)) visible = false
                if (i == 0) path.moveTo(pa[0].toFloat(), pa[1].toFloat()) else path.lineTo(pa[0].toFloat(), pa[1].toFloat())
                ppm = cam.pixelsPerMetre(pa[2]).toFloat()
            }
            if (!visible) continue
            path.close()
            fun stroke(width: Float) = androidx.compose.ui.graphics.drawscope.Stroke(width, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            drawPath(path, glow.copy(alpha = 0.18f * k), style = stroke(ppm * 0.055f))
            drawPath(path, glow.copy(alpha = 0.95f * k), style = stroke(ppm * 0.022f))
            drawPath(path, core.copy(alpha = 0.9f * k), style = stroke(ppm * 0.007f))
        }
    }
}

/** Glow then bright core, a short piece at a time so each fades as it turns away from view. */
private fun DrawScope.drawLamp(cam: CarCamera, lamp: Lamp, front: Double, glow: Color, core: Color) {
    for (side in doubleArrayOf(-1.0, 1.0)) {
        for ((a, b) in lamp.points.zipWithNext()) {
            val mid = v(side * (a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2)
            val normal = v(side * (a[0] + b[0]) * 0.35, 0.0, front)
            val len = sqrt(normal[0] * normal[0] + 1.0)
            normal[0] /= len; normal[2] /= len
            val seen = smoothstep(0.05, 0.4, cam.facing(mid, normal))
            if (seen <= 0.01f) continue
            if (!cam.project(side * a[0], a[1], a[2], pa) || !cam.project(side * b[0], b[1], b[2], pb)) continue
            val from = Offset(pa[0].toFloat(), pa[1].toFloat())
            val to = Offset(pb[0].toFloat(), pb[1].toFloat())
            val ppm = cam.pixelsPerMetre(pa[2]).toFloat()
            drawLine(glow.copy(alpha = 0.16f * seen), from, to, ppm * 0.11f, StrokeCap.Round)
            drawLine(glow.copy(alpha = 0.35f * seen), from, to, ppm * 0.055f, StrokeCap.Round)
            drawLine(core.copy(alpha = 0.95f * seen), from, to, ppm * 0.022f, StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawShine(cam: CarCamera) {
    for (side in doubleArrayOf(-1.0, 1.0)) for (x in doubleArrayOf(0.54, 0.71)) {
        val len = sqrt((x * 0.7) * (x * 0.7) + 1.0)
        val k = smoothstep(0.05, 0.4, cam.facing(v(side * x, 0.71, noseDepth(x)), v(side * x * 0.7 / len, 0.0, 1.0 / len)))
        if (k <= 0.01f || !cam.project(side * x, 0.71, noseDepth(x), pa)) continue
        val at = Offset(pa[0].toFloat(), pa[1].toFloat()); val r = cam.pixelsPerMetre(pa[2]).toFloat() * 0.4f
        drawCircle(Brush.radialGradient(listOf(Color(0xFFCFE4FF).copy(alpha = 0.5f * k), Color.Transparent), at, r), r, at)
    }
}
