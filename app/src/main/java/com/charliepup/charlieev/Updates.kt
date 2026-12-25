package com.charliepup.charlieev

import android.app.*
import android.app.job.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.FileProvider
import com.charliepup.charlieev.core.Kind
import com.charliepup.charlieev.core.Version
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The read-only GitHub key, encrypted with a key that never leaves this phone's secure hardware. */
private class KeyBox(c: Context) {
    private val sp = c.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("updates", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("updates", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    val present get() = sp.contains("key")
    fun read(): String? = try {
        val b = Base64.decode(sp.getString("key", null) ?: return null, Base64.NO_WRAP)
        val x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, b, 0, 12)); String(x.doFinal(b, 12, b.size - 12))
    } catch (_: Exception) { null }
    fun write(v: String?) {
        if (v == null) { sp.edit().remove("key").apply(); return }
        val x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.ENCRYPT_MODE, secret())
        sp.edit().putString("key", Base64.encodeToString(x.iv + x.doFinal(v.toByteArray()), Base64.NO_WRAP)).apply()
    }
}

/** Finds new versions among the app's own GitHub releases and installs them, keeping Android Auto happy. */
object Updates {
    private const val REPO = "https://api.github.com/repos/CharliePup/CharlieEV"
    private const val PLAY = "com.android.vending"
    const val OPEN = "open_updates"

    data class Release(val version: String, val notes: String, val asset: String, val size: Long, val sha256: String?)
    data class State(val hasKey: Boolean = false, val ready: Release? = null, val busy: String? = null, val problem: String? = null, val checkedAt: Long = 0)

    val state = MutableStateFlow(State())
    private lateinit var app: Context
    private lateinit var box: KeyBox
    private val sp get() = app.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Install through Shizuku instead of Android's own installer. */
    var shizuku: Boolean
        get() = sp.getBoolean("shizuku", false)
        set(v) = sp.edit().putBoolean("shizuku", v).apply()

    fun init(c: Context) {
        app = c.applicationContext; box = KeyBox(app)
        state.value = State(hasKey = box.present, checkedAt = sp.getLong("checked", 0))
        File(app.cacheDir, "update").deleteRecursively() // the file of an update that has been installed
        schedule()
    }

    private fun schedule() {
        val js = app.getSystemService(JobScheduler::class.java)
        if (!box.present) { js.cancel(1); return }
        if (js.getPendingJob(1) == null) js.schedule(JobInfo.Builder(1, ComponentName(app, UpdateJob::class.java)).setPeriodic(6 * 3_600_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    }

    fun setKey(k: String?) {
        val v = k?.trim()?.takeIf { it.isNotEmpty() }
        if (v != null && (v.length < 20 || !v.all { it in '!'..'~' })) { state.update { it.copy(problem = "That doesn't look like a GitHub key. Copy the whole line that starts with github_pat_.") }; return }
        try { box.write(v) } catch (_: Exception) { state.update { it.copy(problem = "This phone couldn't store the key safely.") }; return }
        state.value = State(hasKey = v != null); schedule(); if (v != null) checkNow()
    }

    fun checkNow() { if (state.value.busy == null) scope.launch { check(false) } }

    /** Looks for a newer release. [tell]: send a notification, once per version. */
    suspend fun check(tell: Boolean) = withContext(Dispatchers.IO) {
        val key = box.read() ?: run { if (box.present) state.update { it.copy(problem = "The key can't be read any more. Paste a new one.") }; return@withContext }
        state.update { it.copy(busy = "Checking", problem = null) }
        try {
            val c = open("$REPO/releases/latest", key, "application/vnd.github+json")
            val code = c.responseCode
            if (code == 404 && open(REPO, key, "application/vnd.github+json").let { val ok = it.responseCode == 200; it.disconnect(); ok }) { done(null); return@withContext } // no release yet
            if (code != 200) throw IOException(explain(code))
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() }); val list = j.getJSONArray("assets")
            val a = (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { it.getString("name") == "CharlieEV.apk" }
            val r = a?.let { Release(j.getString("tag_name").removePrefix("v"), j.optString("body").trim(), it.getString("url"), it.getLong("size"), it.optString("digest").takeIf { d -> d.startsWith("sha256:") }?.substring(7)) }
            val fresh = r?.takeIf { Version.newer(it.version, BuildConfig.VERSION_NAME) && it.asset.startsWith("$REPO/") }
            done(fresh); if (tell && fresh != null) notifyOnce(fresh)
        } catch (e: Exception) { android.util.Log.w("CharlieEV", "Update check failed", e); state.update { it.copy(busy = null, problem = e.words("Couldn't reach GitHub. Check your connection and try again.")) } }
    }

    private fun done(r: Release?) { val now = System.currentTimeMillis(); sp.edit().putLong("checked", now).apply(); state.update { it.copy(ready = r, busy = null, problem = null, checkedAt = now) } }

    private fun explain(code: Int) = when (code) {
        401 -> "GitHub didn't accept the key. It may have expired: make a new one and paste it here."
        403, 429 -> "GitHub turned the request down for now. Try again in an hour."
        404 -> "This key can't see the CharlieEV repo. Make one that has CharlieEV selected and Contents set to read."
        else -> "GitHub answered with error $code. Try again later."
    }
    /** Our own messages are IOExceptions exactly; the system's connection errors are kinds of it. */
    private fun Exception.words(other: String) = if (javaClass == IOException::class.java) message ?: other else other

    private fun open(u: String, key: String?, accept: String) = (URL(u).openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false; connectTimeout = 15_000; readTimeout = 30_000
        setRequestProperty("Accept", accept); setRequestProperty("User-Agent", "CharlieEV"); key?.let { setRequestProperty("Authorization", "Bearer $it") }
    }

    // ---- download and install ----

    /** A drive or charge is being recorded: installing would interrupt it. */
    val recording: Kind? get() = Engine.state.value.takeIf { !it.demo && it.link == Link.LIVE }?.session?.kind

    fun install(a: Activity) {
        val r = state.value.ready ?: return
        if (state.value.busy != null || !mayInstall(a)) return
        state.update { it.copy(busy = "Downloading", problem = null) }
        scope.launch {
            try { val f = download(r); state.update { it.copy(busy = null) }; hand(a, f) }
            catch (e: Exception) { android.util.Log.w("CharlieEV", "Download failed", e); state.update { it.copy(busy = null, problem = e.words("The download stopped. Try again.")) } }
        }
    }

    /** Puts this same version back, only so that Android records it as installed by Google Play. */
    fun repair(a: Activity) {
        if (state.value.busy != null || !mayInstall(a)) return
        state.update { it.copy(busy = "Preparing", problem = null) }
        scope.launch {
            try { val f = File(folder(), "CharlieEV.apk"); File(app.applicationInfo.sourceDir).copyTo(f, overwrite = true); state.update { it.copy(busy = null) }; hand(a, f) }
            catch (_: Exception) { state.update { it.copy(busy = null, problem = "Couldn't prepare the install. Try again.") } }
        }
    }

    private fun mayInstall(a: Activity): Boolean {
        if (shizuku) return ShizukuInstall.ready(a) { state.update { s -> s.copy(problem = it) } }
        if (app.packageManager.canRequestPackageInstalls()) return true
        state.update { it.copy(problem = "Allow CharlieEV to install apps on the screen that opened, then come back and tap again.") }
        try { a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))) } catch (_: Exception) {}
        return false
    }

    private fun folder() = File(app.cacheDir, "update").apply { mkdirs() }

    private fun download(r: Release): File {
        val key = box.read() ?: throw IOException("The key can't be read any more. Paste a new one.")
        var c = open(r.asset, key, "application/octet-stream")
        // GitHub sends the file from another address. The key is not passed on to it.
        repeat(3) { if (c.responseCode in 300..399) { val to = c.getHeaderField("Location") ?: throw IOException(explain(c.responseCode)); if (!to.startsWith("https://")) throw IOException("GitHub sent an unsafe address."); c.disconnect(); c = open(to, null, "application/octet-stream") } }
        if (c.responseCode != 200) throw IOException(explain(c.responseCode))
        val f = File(folder(), "CharlieEV.apk"); val sum = MessageDigest.getInstance("SHA-256"); var n = 0L; var shown = -1
        c.inputStream.use { i -> f.outputStream().use { o -> val b = ByteArray(65536); while (true) { val k = i.read(b); if (k < 0) break; o.write(b, 0, k); sum.update(b, 0, k); n += k; val p = (n * 100 / r.size.coerceAtLeast(1)).toInt(); if (p != shown) { shown = p; state.update { it.copy(busy = "Downloading $p%") } } } } }
        val hash = sum.digest().joinToString("") { "%02x".format(it) }
        if (n != r.size || r.sha256 != null && !hash.equals(r.sha256, true)) { f.delete(); throw IOException("The download arrived damaged. Try again.") }
        // Android refuses anything signed with another key by itself; this gives a clear message first.
        val pm = app.packageManager; val theirs = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNING_CERTIFICATES); val ours = pm.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        if (theirs?.packageName != app.packageName || theirs.signingInfo?.apkContentsSigners?.toSet() != ours.signingInfo?.apkContentsSigners?.toSet()) { f.delete(); throw IOException("The file isn't a CharlieEV made with the same key, so it wasn't installed.") }
        return f
    }

    private suspend fun hand(a: Activity, f: File) {
        if (shizuku) {
            state.update { it.copy(busy = "Installing") }
            val out = ShizukuInstall.install(f) // when it works, Android closes the app here
            state.update { it.copy(busy = null, problem = if (out.contains("Success")) null else "Shizuku couldn't install it: ${out.take(160)}") }
        } else withContext(Dispatchers.Main) {
            // The same request CharlieAuto makes: Android's installer, asked to note Google Play as the source.
            @Suppress("DEPRECATION") val i = Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(FileProvider.getUriForFile(app, "com.charliepup.charlieev.files", f), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true).putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, PLAY).putExtra(Intent.EXTRA_RETURN_RESULT, true)
            try { @Suppress("DEPRECATION") a.startActivityForResult(i, 4711) } catch (_: Exception) { state.update { it.copy(problem = "Android's installer didn't open. Try again.") } }
        }
    }

    /** What Android Auto looks at: does Android say this app came from Google Play? */
    fun fromPlay(): Boolean = try { app.packageManager.getInstallSourceInfo(app.packageName).installingPackageName == PLAY } catch (_: Exception) { false }

    private fun notifyOnce(r: Release) {
        if (sp.getString("told", null) == r.version) return
        val nm = app.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel("updates", "New versions", NotificationManager.IMPORTANCE_DEFAULT))
        nm.notify(2, Notification.Builder(app, "updates").setSmallIcon(R.drawable.ic_pixels).setContentTitle("CharlieEV ${r.version} is ready").setContentText("Tap to see what's new and install it.").setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(app, 2, Intent(app, MainActivity::class.java).putExtra(OPEN, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
        sp.edit().putString("told", r.version).apply()
    }
}

class UpdateJob : JobService() {
    private var job: Job? = null
    override fun onStartJob(p: JobParameters): Boolean { job = MainScope().launch { try { Updates.check(true) } finally { jobFinished(p, false) } }; return true }
    override fun onStopJob(p: JobParameters): Boolean { job?.cancel(); return false }
}
