package com.charliepup.charlieev.car

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import androidx.car.app.*
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.charliepup.charlieev.Engine
import com.charliepup.charlieev.LinkService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class DashService : CarAppService() {
    // A personal app that isn't on the Play Store: any Android Auto host may show it.
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    override fun onCreateSession(): Session = DashSession()
}

class DashSession : Session() {
    private var screen: DashScreen? = null
    override fun onCreateScreen(intent: Intent): Screen { LinkService.start(carContext.applicationContext); return DashScreen(carContext).also { screen = it } }
    override fun onCarConfigurationChanged(newConfiguration: Configuration) { screen?.redraw() }
}

class DashScreen(c: CarContext) : Screen(c), SurfaceCallback {
    private val painter = Painter()
    private var surface: SurfaceContainer? = null
    private var visible: Rect? = null
    private var page = CarPage.TILES

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                try { carContext.getCarService(AppManager::class.java).setSurfaceCallback(this@DashScreen) } catch (_: Exception) { /* the car already left */ }
                // Twice a second is as fast as the readings change, and leaves the phone cool.
                lifecycleScope.launch { while (isActive) { redraw(); delay(500) } }
            }
        })
    }

    override fun onGetTemplate(): Template = NavigationTemplate.Builder()
        .setActionStrip(ActionStrip.Builder().addAction(Action.Builder().setTitle(page.next).setOnClickListener { flip() }.build()).build())
        .build()

    private fun flip() { page = CarPage.entries[(page.ordinal + 1) % CarPage.entries.size]; Engine.watchCells(page == CarPage.BATTERY); invalidate(); redraw() }

    override fun onSurfaceAvailable(s: SurfaceContainer) { surface = s; redraw() }
    override fun onSurfaceDestroyed(s: SurfaceContainer) { surface = null }
    override fun onVisibleAreaChanged(r: Rect) { visible = Rect(r); redraw() }

    /** Everything here runs on the main thread, so the surface can't disappear halfway through. */
    fun redraw() {
        val sc = surface ?: return; val s = sc.surface?.takeIf { it.isValid } ?: return
        val area = visible?.takeIf { !it.isEmpty } ?: Rect(0, 0, sc.width, sc.height)
        try {
            val c = s.lockCanvas(null) ?: return
            try { painter.draw(c, area, Engine.state.value, Engine.prefs.carTiles, Engine.prefs.units, Engine.history.usualKmPerKwh(), page, carContext.isDarkMode, System.currentTimeMillis()) }
            finally { s.unlockCanvasAndPost(c) }
        } catch (_: Exception) { /* the car screen went away while drawing */ }
    }
}
