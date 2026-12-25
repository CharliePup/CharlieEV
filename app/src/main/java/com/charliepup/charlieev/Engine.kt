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
    val snapshot: Snapshot = Snapshot(), val session: SessionStats? = null, val trend: List<Point> = emptyList(),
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
    private lateinit var realLog: SignalLog
    private lateinit var pretendLog: SignalLog
    val signals: SignalLog get() = if (prefs.demo) pretendLog else realLog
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
        realLog = SignalLog(File(app.filesDir, "signals")); pretendLog = SignalLog(File(app.cacheDir, "demo-signals"))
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
        if (demo) System.currentTimeMillis().let { pretend.fillDemo(it); pretendLog.fillDemo(it) }
        val book = if (demo) pretend else real
        val log = if (demo) pretendLog else realLog
        recorder = Recorder(book::sample) { s -> book.end(s); if (!demo && s.kind == Kind.DRIVE && !s.trivial) nameIt(book, s.start, start = false) }
        // Android restarted the app mid-drive: carry on with the same recording.
        if (!demo) System.currentTimeMillis().let { now -> real.sessions.value.firstOrNull()?.takeIf { now - it.end in 0 until Recorder.GAP }?.let { recorder.resume(it, now); shareSession() } }
        var patient = false
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val address = prefs.address
                if (!demo && address == null) { set(Link.NO_ADAPTER); return }
                if (!demo && !mayUseBluetooth()) { set(Link.NO_PERMISSION); return }
                var ble: BleElm? = null
                try {
                    val link: ElmLink = if (demo) SimCar(System::currentTimeMillis) { delay(it) }.also { it.mode = if (prefs.demoCharging) SimCar.Mode.CHARGE else SimCar.Mode.DRIVE; warmUp() } else {
                        set(Link.CONNECTING)
                        BleElm.connect(app, address!!, patient).also { ble = it }
                    }
                    set(Link.STARTING)
                    val elm = ElmClient(link, ::log)
                    log("Adapter: ${elm.init()}")
                    patient = false
                    talk(elm, log)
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

    /** The demo starts twenty minutes into a drive or charge, so its charts have something to show. */
    private fun warmUp() {
        val now = System.currentTimeMillis(); val c = prefs.demoCharging; val from = now - 20 * 60_000L
        val pts = (0 until 240).map { i ->
            val x = i / 240.0; val soc = if (c) 8 + 23 * x else 78 - 6 * x; val v = 640 + soc * 1.2
            val kw = if (c) -(if (x < .08) 40 + x * 1300 else 152 - 8 * x + 5 * Math.sin(i / 9.0)) else 17 + 34 * Math.sin(i / 7.0) + 8 * Math.sin(i / 1.9)
            val t = if (c) 12 + 17 * x else 9 + 8 * x
            Point(from + i * 5000L, kw, v, kw * 1000 / v, if (c) 245.0 else null, soc, t, t + 3, t + if (c) 6 else 14, if (c) 0.0 else 62 + 38 * Math.sin(i / 23.0))
        }
        _state.update { it.copy(trend = pts) }
        recorder.resume(if (c) SessionStats(Kind.CHARGE, from, now, 8.0, 31.0, kwhIn = 19.4, peakInKw = 157.0, dc = true, tempStart = 12.0, tempEnd = 29.0, maxVolts = 677.0, maxAmps = 236.0)
            else SessionStats(Kind.DRIVE, from, now, 78.0, 72.0, kwhOut = 6.4, kwhIn = 1.3, km = 27.6, peakOutKw = 59.0, peakInKw = 25.0, tempStart = 9.0, tempEnd = 17.0, maxVolts = 733.0, maxAmps = 88.0), now)
    }

    private fun nameIt(book: History, at: Long, start: Boolean) {
        if (!prefs.places) return
        scope.launch { Places.here(app)?.let { p -> book.extra(at) { if (start) it.copy(from = p) else it.copy(to = p) } } }
    }

    private suspend fun talk(elm: ElmClient, signals: SignalLog) {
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
                    if (ask == Ioniq5.MAIN) { 
                        val before = recorder.current?.start
                        recorder.update(_state.value.snapshot, at); shareSession()
                        recorder.current?.let { if (it.start != before && it.kind == Kind.DRIVE && !prefs.demo) nameIt(real, it.start, start = true) }
                        _state.update { it.copy(trend = Trends.add(it.trend, it.snapshot, at)) }
                        signals.add(_state.value.snapshot, at)
                        if (!prefs.demo && at - prefs.lastConnected > 60_000) prefs.lastConnected = at
                    }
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

    /** A one-off look at something, for the Inspect page. */
    data class Look<T>(val running: Boolean = false, val result: T? = null, val problem: String? = null)
    val unit = MutableStateFlow(Look<List<Inspect.Fact>>())
    val quick = MutableStateFlow(Look<Inspect.Quick>())
    fun readUnit() = look(unit) { Inspect.chargingUnit(it) }
    fun readQuick() = look(quick) { e -> Inspect.quick(e).takeIf { it.answered } }

    private fun <T> look(into: MutableStateFlow<Look<T>>, f: suspend (ElmClient) -> T?) {
        if (into.value.running) return
        into.value = Look(running = true)
        scope.launch {
            var asked = false
            val r = errand { asked = true; f(it) }
            into.value = Look(result = r, problem = if (r != null) null else if (asked) "It didn't answer. Switch the car on and try again." else "Connect to the car first, with the car switched on.")
        }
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
