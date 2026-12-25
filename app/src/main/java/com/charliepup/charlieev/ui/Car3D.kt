package com.charliepup.charlieev.ui

import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import com.charliepup.charlieev.R
import com.charliepup.charlieev.core.Sig
import com.charliepup.charlieev.core.Snapshot
import com.charliepup.charlieev.model.CarCamera
import com.charliepup.charlieev.model.CarPose
import com.charliepup.charlieev.model.CarRenderer
import com.charliepup.charlieev.model.drawLamps

fun Snapshot.pose(now: Long): CarPose {
    fun on(s: Sig) = fresh(s, now) && flag(s)
    return CarPose(on(Sig.DOOR_FL), on(Sig.DOOR_FR), on(Sig.DOOR_RL), on(Sig.DOOR_RR), on(Sig.HOOD), on(Sig.TRUNK),
        on(Sig.PLUG_AC) || on(Sig.PLUG_DC) || on(Sig.CHARGING), on(Sig.CHARGING), on(Sig.LIGHTS_ON) && (on(Sig.LIGHTS_LOW) || on(Sig.LIGHTS_HIGH)))
}

/** Tests on emulators without a graphics chip show the still picture. */
var only2D = false

/** The IONIQ 5 from My IONIQ 5, following the car: doors, hood, tailgate and charging cable. Drag it round. */
@Composable fun Car3D(pose: CarPose, modifier: Modifier = Modifier) {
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
        val still = remember { CarCamera() }
        Canvas(Modifier.fillMaxSize()) {
            if (r != null && ready && !failed) {
                moved // redraw with the car
                if (r.camera.width == size.width.toInt() && r.camera.height == size.height.toInt()) drawLamps(r.camera, pose.trunk, pose.lights)
            } else { still.setSize(size.width.toInt(), size.height.toInt()); still.update(); drawLamps(still, false, pose.lights) }
        }
    }
}
