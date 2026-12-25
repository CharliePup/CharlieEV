package com.charliepup.charlieev

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import rikka.shizuku.Shizuku
import java.io.File

/**
 * Installs CharlieEV over itself through Shizuku, with the rights of a computer connected by cable, noting Google Play
 * as the source. For phones where Android's own installer ignores that note. Based on CharlieAuto (from Layby, MIT).
 * Only this one command, on this one file, is ever run.
 */
object ShizukuInstall {
    private const val PKG = "moe.shizuku.privileged.api"

    /** True when it can go ahead. Otherwise opens what's needed and says so through [tell]. */
    fun ready(a: Activity, tell: (String) -> Unit): Boolean {
        fun go(i: Intent?) { try { i?.let(a::startActivity) } catch (_: Exception) {} }
        if (try { a.packageManager.getPackageInfo(PKG, 0); false } catch (_: Exception) { true }) { tell("Install Shizuku from the page that opened, start it, then come back and tap again."); go(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$PKG"))); return false }
        if (try { !Shizuku.pingBinder() } catch (_: Throwable) { true }) { tell("Start Shizuku (it shows the steps for Wireless debugging), then come back and tap again."); go(a.packageManager.getLaunchIntentForPackage(PKG)); return false }
        if (try { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (_: Throwable) { false }) return true
        tell("Allow CharlieEV in Shizuku, then tap again."); try { Shizuku.requestPermission(4712) } catch (_: Throwable) {}
        return false
    }

    fun install(f: File): String = try {
        // The call isn't public in Shizuku's library since version 12; installer apps all reach it this way.
        val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java); m.isAccessible = true
        val p = m.invoke(null, arrayOf("pm", "install", "-r", "-i", "com.android.vending", "-S", f.length().toString()), null, null) as Process
        p.outputStream.use { o -> f.inputStream().use { it.copyTo(o) } }
        val t = (p.inputStream.bufferedReader().readText() + "\n" + p.errorStream.bufferedReader().readText()).trim(); p.waitFor(); t
    } catch (e: Throwable) { "error: ${e.message ?: e.javaClass.simpleName}" }
}
