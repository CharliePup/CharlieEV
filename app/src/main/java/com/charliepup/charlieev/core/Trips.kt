package com.charliepup.charlieev.core

enum class Kind { DRIVE, CHARGE }

data class Sample(val t: Long, val soc: Double?, val kw: Double, val kmh: Double?, val tMin: Double?, val tMax: Double?, val outC: Double?)

data class SessionStats(
    val kind: Kind, val start: Long, val end: Long,
    val socStart: Double?, val socEnd: Double?,
    val kwhOut: Double = 0.0, val kwhIn: Double = 0.0, val km: Double = 0.0,
    val peakOutKw: Double = 0.0, val peakInKw: Double = 0.0,
    val dc: Boolean = false, val tempStart: Double? = null, val tempEnd: Double? = null,
    val maxVolts: Double = 0.0, val maxAmps: Double = 0.0,
) {
    val netKwh get() = kwhOut - kwhIn
    /** Only after a real distance: the first few hundred metres give silly numbers. */
    val kmPerKwh: Double? get() = if (kind == Kind.DRIVE && km > 1.0 && netKwh > 0.05) km / netKwh else null
    val seconds get() = (end - start) / 1000
    /** Too short to be worth keeping. */
    val trivial get() = if (kind == Kind.DRIVE) km < 0.3 else kwhIn < 0.05
}

/** Spots drives and charging sessions by itself and adds them up from the live readings. */
class Recorder(private val onSample: (SessionStats, Sample) -> Unit = { _, _ -> }, private val onEnd: (SessionStats) -> Unit = {}) {
    var current: SessionStats? = null; private set
    private var lastAt = 0L
    private var lastKw = 0.0
    private var lastKmh = 0.0
    private var lastSample = 0L
    private var chargeSeen = 0
    private var quietSince = -1L

    /** Call after each new main battery reading. */
    fun update(s: Snapshot, now: Long) {
        val kw = s.powerKw ?: return
        val kmh = if (s.fresh(Sig.SPEED_KMH, now)) s[Sig.SPEED_KMH] ?: 0.0 else 0.0
        if (current != null && now - lastAt > GAP) finish()
        val charging = s.flag(Sig.CHARGING) && kmh == 0.0 && kw < -0.2 && (s[Sig.GEAR] ?: 0.0) == 0.0
        chargeSeen = if (charging) chargeSeen + 1 else 0
        val cur = current
        if (cur == null) {
            if (kmh > 0) begin(Kind.DRIVE, s, now) else if (chargeSeen >= 3) begin(Kind.CHARGE, s, now)
        } else {
            add(cur, s, now, kw, kmh)
            val over = when (cur.kind) {
                Kind.DRIVE -> chargeSeen >= 3 || (s.fresh(Sig.IGNITION, now) && !s.flag(Sig.IGNITION) && kmh == 0.0)
                Kind.CHARGE -> kmh > 0 || !charging
            }
            if (!over) quietSince = -1 else if (quietSince < 0) quietSince = now
            // A charge gets a minute's grace (chargers pause); starting to move or plugging in ends things at once.
            val grace = if (cur.kind == Kind.CHARGE && kmh == 0.0) 60_000 else if (chargeSeen >= 3 || kmh > 0) 0 else 20_000
            if (quietSince >= 0 && now - quietSince >= grace) finish()
        }
        lastAt = now; lastKw = kw; lastKmh = kmh
    }

    /** Carries on with a session that is already under way (the demo starts in the middle of one). */
    fun resume(s: SessionStats, now: Long) { current = s; lastAt = now; lastSample = 0; quietSince = -1 }

    private fun begin(k: Kind, s: Snapshot, now: Long) {
        current = SessionStats(k, now, now, s[Sig.SOC] ?: s[Sig.SOC_BMS], s[Sig.SOC] ?: s[Sig.SOC_BMS], dc = s.flag(Sig.PLUG_DC), tempStart = s[Sig.TEMP_MIN], tempEnd = s[Sig.TEMP_MIN])
        lastSample = 0; quietSince = -1
    }

    private fun add(c: SessionStats, s: Snapshot, now: Long, kw: Double, kmh: Double) {
        val h = (now - lastAt).coerceIn(0, 10_000) / 3_600_000.0 // a longer hole in the data isn't guessed at
        val avg = (kw + lastKw) / 2
        val n = c.copy(
            end = now, socEnd = s[Sig.SOC] ?: s[Sig.SOC_BMS] ?: c.socEnd, tempEnd = s[Sig.TEMP_MIN] ?: c.tempEnd,
            kwhOut = c.kwhOut + maxOf(avg, 0.0) * h, kwhIn = c.kwhIn + maxOf(-avg, 0.0) * h,
            km = c.km + (kmh + lastKmh) / 2 * h,
            peakOutKw = maxOf(c.peakOutKw, kw), peakInKw = maxOf(c.peakInKw, -kw), dc = c.dc || s.flag(Sig.PLUG_DC),
            maxVolts = maxOf(c.maxVolts, s[Sig.PACK_V] ?: 0.0), maxAmps = maxOf(c.maxAmps, Math.abs(s[Sig.PACK_A] ?: 0.0)),
        )
        current = n
        if (now - lastSample >= if (c.kind == Kind.DRIVE) 5_000 else 15_000) {
            lastSample = now
            onSample(n, Sample(now, n.socEnd, kw, kmh, s[Sig.TEMP_MIN], s[Sig.TEMP_MAX], s[Sig.OUTSIDE_C]))
        }
    }

    fun finish() { current?.let { current = null; quietSince = -1; onEnd(it) } }

    /** Closes a session once the car has been quiet for long enough (called while the car sleeps). */
    fun idle(now: Long) { if (current != null && now - lastAt > GAP) finish() }

    companion object { const val GAP = 300_000L }
}
