package com.charliepup.charlieev

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.charliepup.charlieev.core.Kind
import com.charliepup.charlieev.core.Tile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class App : Application() {
    override fun onCreate() { super.onCreate(); Engine.init(this) }
}

/** Keeps the connection alive while the app isn't on screen. All the work happens in [Engine]. */
class LinkService : Service() {
    private val scope = MainScope()
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { Engine.stop(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Car connection", NotificationManager.IMPORTANCE_LOW))
        try { startForeground(1, note(Engine.state.value.headline), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) }
        catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        Engine.start()
        scope.coroutineContext.cancelChildren()
        scope.launch {
            Engine.state.map { text(it) }.distinctUntilChanged().collect { nm.notify(1, note(it)) }
        }
        return START_STICKY
    }

    private fun text(s: EngineState): String {
        val x = s.session ?: return s.headline
        val u = Engine.prefs.units
        // Whole minutes only, so the notification isn't redrawn every second.
        return if (x.kind == Kind.DRIVE) "Recording a drive: ${Tile.duration(x.seconds)}, ${u.dist(x.km).toInt()} ${u.distUnit}" else "Recording a charge: ${Tile.duration(x.seconds)}, ${x.kwhIn.toInt()} kWh"
    }

    private fun note(text: String): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_pixels).setContentTitle("CharlieEV").setContentText(text).setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .addAction(Notification.Action.Builder(null, "Stop", PendingIntent.getService(this, 1, Intent(this, LinkService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build())
        .build()

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val CHANNEL = "link"; const val STOP = "stop"
        fun start(c: Context) {
            if (!Engine.prefs.demo && Engine.prefs.address != null && Engine.mayUseBluetooth(c))
                try { c.startForegroundService(Intent(c, LinkService::class.java)); return } catch (_: Exception) { /* not allowed from here: run without it */ }
            Engine.start()
        }
        fun stop(c: Context) { c.stopService(Intent(c, LinkService::class.java)) }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED && Engine.prefs.background && !Engine.prefs.demo && Engine.prefs.address != null) LinkService.start(c)
    }
}
