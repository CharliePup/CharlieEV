package com.charliepup.charlieev.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** Sideways drags read the chart; up and down still scrolls the page. Lifting the finger clears it. */
fun Modifier.pointerInputScrub(at: (Float?) -> Unit) = pointerInput(Unit) {
    val left = 40.dp.toPx()
    fun f(x: Float) = ((x - left) / (size.width - left)).coerceIn(0f, 1f)
    awaitEachGesture {
        val d = awaitFirstDown(requireUnconsumed = false)
        val s = awaitHorizontalTouchSlopOrCancellation(d.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
        at(f(s.position.x)); horizontalDrag(s.id) { at(f(it.position.x)); it.consume() }; at(null)
    }
}
