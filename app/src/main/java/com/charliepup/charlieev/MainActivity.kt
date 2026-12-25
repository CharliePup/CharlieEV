package com.charliepup.charlieev

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import com.charliepup.charlieev.car.CarPage
import com.charliepup.charlieev.car.Painter
import com.charliepup.charlieev.ui.Root
import com.charliepup.charlieev.ui.Tab
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        if (b == null && intent.getBooleanExtra("demo", false) && BuildConfig.DEBUG) { Engine.prefs.demo = true; Engine.restart() }
        val first = Tab.entries.firstOrNull { it.name == intent.getStringExtra("tab") } ?: Tab.LIVE
        setContent { Root(first) }
    }

    override fun onStart() { super.onStart(); LinkService.start(this) }

    override fun onDestroy() {
        if (isFinishing && !Engine.prefs.background) { LinkService.stop(this); Engine.stop() }
        super.onDestroy()
    }
}

/** Shows exactly what the car screen draws. Tap to change page. */
class CarPreviewActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (intent.getBooleanExtra("demo", false) && BuildConfig.DEBUG) { Engine.prefs.demo = true; Engine.restart() } else Engine.start()
        setContentView(Dash(this))
        window.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
    }

    private class Dash(c: Context) : View(c) {
        private val painter = Painter()
        private var page = CarPage.TILES
        init { setOnClickListener { page = CarPage.entries[(page.ordinal + 1) % CarPage.entries.size]; Engine.watchCells(page == CarPage.BATTERY); invalidate() } }
        override fun onDraw(c: Canvas) {
            val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            painter.draw(c, Rect(0, 0, width, height), Engine.state.value, Engine.prefs.carTiles, Engine.prefs.units, Engine.history.usualKmPerKwh(), page, night, System.currentTimeMillis())
            postInvalidateDelayed(500)
        }
    }
}

val bluetoothPermissions = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

fun shareFile(c: Context, f: File, type: String, title: String) {
    val shared = File(File(c.cacheDir, "share").apply { mkdirs() }, f.name).also { if (it != f) f.copyTo(it, overwrite = true) }
    val uri = FileProvider.getUriForFile(c, "com.charliepup.charlieev.files", shared)
    c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), title))
}
