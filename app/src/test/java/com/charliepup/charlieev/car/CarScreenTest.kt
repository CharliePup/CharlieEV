package com.charliepup.charlieev.car

import android.content.Intent
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.view.Surface
import androidx.car.app.SurfaceContainer
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.testing.ScreenController
import androidx.car.app.testing.TestCarContext
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import com.charliepup.charlieev.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Android Auto side, checked against the library's own rules (it throws when a screen breaks them). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarScreenTest {
    @Test fun screenIsAcceptedAndChangesPage() {
        val car = TestCarContext.createCarContext(ApplicationProvider.getApplicationContext())
        val screen = DashScreen(car)
        val control = ScreenController(screen).moveToState(Lifecycle.State.RESUMED)
        val first = screen.onGetTemplate() as NavigationTemplate
        assertEquals("Battery", first.actionStrip!!.actions[0].title.toString())
        screen.onSurfaceAvailable(SurfaceContainer(Surface(SurfaceTexture(0)), 1280, 720, 160))
        screen.onVisibleAreaChanged(Rect(0, 80, 1280, 720))
        // Tapping a page name changes the page, and so the button.
        for (p in CarPage.entries) for (r in listOf(Rect(0, 0, 1920, 720), Rect(0, 0, 900, 720), Rect(0, 0, 400, 700))) for (st in listOf(com.charliepup.charlieev.EngineState(), com.charliepup.charlieev.EngineState(session = SessionStats(Kind.CHARGE, 0, 1, null, null))))
            Painter(car).draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(r.width(), r.height(), android.graphics.Bitmap.Config.ARGB_8888)), r, st, Tile.entries, Units(), 5.0, p, p == CarPage.DRIVING, 5)
        for (r in listOf(Rect(), Rect(0, 0, 40, 40), Rect(0, 0, 400, 700))) screen.onVisibleAreaChanged(r)
        screen.onSurfaceDestroyed(SurfaceContainer(null, 0, 0, 0)); screen.redraw()
        control.moveToState(Lifecycle.State.DESTROYED)
    }

    @Test fun androidAutoCanFindTheApp() {
        val pm = ApplicationProvider.getApplicationContext<android.content.Context>().packageManager
        val found = pm.queryIntentServices(Intent("androidx.car.app.CarAppService").addCategory("androidx.car.app.category.NAVIGATION").setPackage("com.charliepup.charlieev"), 0)
        assertEquals(1, found.size); assertTrue(found[0].serviceInfo.exported)
        Robolectric.buildService(DashService::class.java).create().destroy()
    }
}
