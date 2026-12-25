package com.charliepup.charlieev.ui

import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import com.charliepup.charlieev.R
import com.charliepup.charlieev.core.Sig
import com.charliepup.charlieev.core.Snapshot
import com.charliepup.charlieev.model.CarPose
import com.charliepup.charlieev.model.CarRenderer

fun Snapshot.pose(now: Long): CarPose {
    fun on(s: Sig) = fresh(s, now) && flag(s)
    return CarPose(on(Sig.DOOR_FL), on(Sig.DOOR_FR), on(Sig.DOOR_RL), on(Sig.DOOR_RR), on(Sig.HOOD), on(Sig.TRUNK),
        on(Sig.PLUG_AC) || on(Sig.PLUG_DC) || on(Sig.CHARGING), on(Sig.CHARGING), on(Sig.LIGHTS_ON) && (on(Sig.LIGHTS_LOW) || on(Sig.LIGHTS_HIGH)))
}

/** Tests on emulators without a graphics chip show the still picture. */
var only2D = false

/** Lamp centres on the model, in metres (left side; mirrored for the right). */
private val lamps = listOf(doubleArrayOf(0.52, 0.70, 2.2), doubleArrayOf(0.74, 0.71, 2.13))

/** The IONIQ 5 from My IONIQ 5, following the car: doors, hood, tailgate, charging cable and headlights. Drag it round. */
@Composable fun Car3D(pose: CarPose, dark: Boolean, modifier: Modifier = Modifier) {
    var failed by remember { mutableStateOf(only2D) }; var ready by remember { mutableStateOf(false) }; var moved by remember { mutableIntStateOf(0) }
    var car by remember { mutableStateOf<CarRenderer?>(null) }
    val now by rememberUpdatedState(pose)
    Box(modifier.semantics { contentDescription = "Your car" + if (pose.lights) ", headlights on" else "" }) {
        if (!ready || failed) Image(painterResource(R.drawable.car_still), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        if (!failed) AndroidView({ ctx ->
            TextureView(ctx).also { tv ->
                val r = runCatching { CarRenderer(ctx, tv) }.onFailure { android.util.Log.e("CharlieEV", "3D car unavailable", it) }.getOrNull()
                if (r == null) failed = true else { r.pose = now; r.onReady = { ready = true }; r.onMoved = { moved++ }; car = r }
            }
        }, Modifier.fillMaxSize(), update = { it.alpha = if (ready) 1f else 0f; car?.pose = pose })
        val r = car
        if (r != null && ready && pose.lights) Canvas(Modifier.fillMaxSize()) {
            moved // redraw with the car
            val at = DoubleArray(3); val n = doubleArrayOf(0.0, 0.0, 1.0)
            for (l in lamps) for (side in intArrayOf(1, -1)) {
                val q = doubleArrayOf(l[0] * side, l[1], l[2])
                n[0] = side * 0.35
                val see = r.camera.facing(q, n).coerceIn(0.0, 1.0).toFloat()
                if (see < 0.05f || !r.camera.project(q[0], q[1], q[2], at)) continue
                val o = Offset(at[0].toFloat(), at[1].toFloat()); val m = r.camera.pixelsPerMetre(at[2]).toFloat()
                fun glow(radius: Float, a: Float, c: Color) = drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a * see), Color.Transparent), o, radius), radius, o, blendMode = if (dark) BlendMode.Plus else BlendMode.SrcOver)
                glow(m * 0.42f, 0.5f, Color(0xFFBFE4FF)); glow(m * 0.12f, 1f, Color.White)
            }
        }
    }
}
