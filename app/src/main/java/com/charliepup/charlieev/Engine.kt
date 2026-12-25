package com.charliepup.charlieev

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import com.charliepup.charlieev.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Link { NO_ADAPTER, NO_PERMISSION, CONNECTING, STARTING, LIVE, ASLEEP }

data class EngineState(
    val link: Link = Link.NO_ADAPTER, val note: String = "", val demo: Boolean = false,
    val snapshot: Snapshot = Snapshot(), val session: SessionStats? = null,
) {
    val headline get() = when (link) {
        Link.NO_ADAPTER -> "Choose your adapter in Settings"
        Link.NO_PERMISSION -> "Allow Bluetooth to connect"
        Link.CONNECTING -> note.ifEmpty { "Looking for the adapter" }
        Link.STARTING -> "Waking the adapter"
        Link.LIVE -> if (demo) "Demo car" else "Connected"
        Link.ASLEEP -> "Car is off"
    }
}

/** The one place that talks to the car. The phone screens, the car screen and the notification all just watch [state]. */
@SuppressLint("StaticFieldLeak") // Only ever holds the application context.
object Engine {
    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private lateinit var app: Context
    lateinit var prefs: Prefs; private set
    private lateinit var real: History
    private lateinit var pretend: History
    val history: History get() = if (prefs.demo) pretend else real

    private val plan = Schedule()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val errands = Channel<suspend (ElmClient) -> Unit>(4)
    private val lines = ArrayDeque<String>()
    private var lock: PowerManager.WakeLock? = null
    private var recorder = Recorder()

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext; prefs = Prefs(app)
        real = History(File(app.filesDir, "sessions")); pretend = History(File(app.cacheDir, "demo"))
    }

    fun mayUseBluetooth(c: Context = app) = c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Starts, or if already running wakes, the connection. */
    @Synchronized fun start() {
        wake.trySend(Unit)
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    @Synchronized fun stop() { job?.cancel(); job = null }

    /** After the adapter, the demo switch or the permission changed. */
    @Synchronized fun restart() {
        val old = job; old?.cancel()
        job = scope.launch { old?.join(); _state.value = EngineState(); run() }
    }

    fun watchCells(on: Boolean) { plan.watchingCells = on }

    private suspend fun run() {
        val demo = prefs.demo
        if (demo && pretend.sessions.value.isEmpty()) pretend.fillDemo(System.currentTimeMillis())
        val book = if (demo) pretend else real
        recorder = Recorder(book::sample, book::end)
        var patient = false
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val address = prefs.address
                if (!demo && address == null) { set(Link.NO_ADAPTER); return }
                if (!demo && !mayUseBluetooth()) { set(Link.NO_PERMISSION); return }
                var ble: BleElm? = null
                try {
                    val link: ElmLink = if (demo) SimCar(System::currentTimeMillis) { delay(it) } else {
                        set(Link.CONNECTING)
                        BleElm.connect(app, address!!, patient).also { ble = it }
                    }
                    set(Link.STARTING)
                    val elm = ElmClient(link, ::log)
                    log("Adapter: ${elm.init()}")
                    patient = false
                    talk(elm)
                } catch (e: LinkLost) {
                    log("Link lost: ${e.message}")
                    // First a quick try, then a patient one that costs next to nothing while the car is away.
                    patient = !patient
                    set(Link.CONNECTING, if (e.message == "Bluetooth is off") "Bluetooth is off" else "")
                    awake(false)
                } catch (e: SecurityException) { set(Link.NO_PERMISSION); return } finally { ble?.close() }
                recorder.idle(System.currentTimeMillis()); shareSession()
                delay(if (_state.value.note.isEmpty()) 2_000 else 15_000)
            }
        } finally { awake(false); recorder.finish(); shareSession() }
    }

    private suspend fun talk(elm: ElmClient) {
        val guard = SleepGuard(); var tx = -1
        plan.restart()
        while (true) {
            currentCoroutineContext().ensureActive()
            set(Link.LIVE); awake(true)
            while (true) {
                errands.tryReceive().getOrNull()?.let { it(elm); guard.reset() }
                if (wake.tryReceive().isSuccess) guard.reset()
                val now = System.currentTimeMillis()
                val ask = plan.next(now, tx)
                if (ask == null) { delay(40); continue }
                val reply = elm.read(ask.tx, ask.did); tx = ask.tx
                val at = System.currentTimeMillis()
                plan.done(ask, at, reply is Reply.Data)
                if (reply is Reply.Data) {
                    val d = Ioniq5.decode(ask, reply.bytes)
                    _state.update { it.copy(snapshot = it.snapshot.plus(d, at)) }
                    if (ask == Ioniq5.MAIN) { recorder.update(_state.value.snapshot, at); shareSession() }
                }
                if (guard.shouldSleep(_state.value.snapshot, at, reply !is Reply.Silent)) break
            }
            sleep(elm); guard.reset(); plan.restart()
        }
    }

    /** The car is off: only the adapter's own voltmeter is read, which puts nothing on the car's network. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun sleep(elm: ElmClient) {
        log("Car looks off: quiet now"); set(Link.ASLEEP); awake(false)
        while (wake.tryReceive().isSuccess) { /* only a new request counts */ }
        var wasHigh = true; var lastProbe = System.currentTimeMillis()
        while (true) {
            if (withTimeoutOrNull(15_000) { wake.receive() } != null) { log("Woken by the user"); return }
            if (!errands.isEmpty) return
            val now = System.currentTimeMillis()
            recorder.idle(now); shareSession()
            val v = elm.volts()
            if (v != null) _state.update { it.copy(snapshot = it.snapshot.plus(Decoded(mapOf(Sig.ADAPTER_V to v)), now)) }
            val high = v != null && v >= SleepGuard.AWAKE_VOLTS
            // The car also tops up its 12 V battery by itself while parked: one look, and only now and then.
            if (high && (!wasHigh || now - lastProbe > 300_000) || v == null && now - lastProbe > 600_000) {
                lastProbe = now
                var s = Snapshot()
                for (a in listOf(Ioniq5.BODY, Ioniq5.MAIN, Ioniq5.DRIVE)) (elm.read(a.tx, a.did) as? Reply.Data)?.let { s = s.plus(Ioniq5.decode(a, it.bytes), now) }
                if (s.flag(Sig.IGNITION) || s.flag(Sig.CHARGING) || (s[Sig.GEAR] ?: 0.0) != 0.0 || s[Sig.IGNITION] == null && s.flag(Sig.RELAY)) { log("Car is on"); return }
            }
            wasHigh = high
        }
    }

    private fun set(l: Link, note: String = "") = _state.update { it.copy(link = l, note = note, demo = prefs.demo) }
    private fun shareSession() = _state.update { if (it.session === recorder.current) it else it.copy(session = recorder.current) }

    @SuppressLint("WakelockTimeout")
    private fun awake(on: Boolean) {
        val l = lock ?: app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "charlieev:recording").apply { setReferenceCounted(false) }.also { lock = it }
        if (on && !l.isHeld) l.acquire(12 * 3_600_000L) else if (!on && l.isHeld) l.release()
    }

    // ---- one-off jobs, run between readings ----

    /** null when there's no connection to run it on. */
    private suspend fun <T> errand(block: suspend (ElmClient) -> T): T? {
        val l = _state.value.link
        if (l != Link.LIVE && l != Link.ASLEEP) return null
        val out = CompletableDeferred<T?>()
        errands.send { e -> try { out.complete(block(e)) } catch (x: LinkLost) { out.complete(null); throw x } catch (x: CancellationException) { out.complete(null); throw x } }
        wake.trySend(Unit)
        return withTimeoutOrNull(180_000) { out.await() }
    }

    data class Scan(val running: Boolean = false, val results: List<ModuleResult> = emptyList(), val problem: String? = null)
    val scan = MutableStateFlow(Scan())
    /** Outlives a tab change, so leaving the page doesn't cut a scan short. */
    val uiScope: CoroutineScope get() = scope

    fun startScan(on: CoroutineScope) {
        if (scan.value.running) return
        scan.value = Scan(running = true)
        on.launch {
            val ok = errand { e -> Faults.scan(e) { _, r -> scan.update { it.copy(results = it.results + r) } }; true } ?: false
            scan.update { it.copy(running = false, problem = if (ok) null else "The scan was interrupted. Check the connection and scan again.") }
        }
    }

    /** Reads every known page and some neighbours once, so the raw answers end up in the log. */
    suspend fun captureAll(progress: (Int, Int) -> Unit): Boolean = errand { e ->
        val list = Ioniq5.all + Ioniq5.extraForLog
        log("---- full capture ----")
        list.forEachIndexed { i, a -> log("# ${a.name}"); e.read(a.tx, a.did); progress(i + 1, list.size) }
        log("---- end of capture ----"); true
    } ?: false

    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private fun log(s: String) = synchronized(lines) { lines.addLast("${clock.format(Date())} $s"); while (lines.size > 6000) lines.removeFirst() }

    /** The recent raw conversation with the car. The app never asks for the VIN, so it isn't in here. */
    fun writeLog(): File = File(File(app.cacheDir, "share").apply { mkdirs() }, "charlieev-car-log.txt").apply {
        val s = _state.value.snapshot
        writeText("CharlieEV ${BuildConfig.VERSION_NAME}\nAdapter: ${prefs.adapterName}${if (prefs.demo) " (DEMO)" else ""}\n\nDecoded now:\n" +
            s.readings.entries.joinToString("\n") { "${it.key} = ${it.value.value}" } + "\ncells = ${s.cells.size}\nmodule temps = ${s.moduleTemps}\n\n" + synchronized(lines) { lines.joinToString("\n") })
    }
}
