package com.charliepup.charlieev.core

/** Decides what to ask next: the most overdue thing, preferring the module already selected (switching costs time). */
class Schedule {
    private class Item(val ask: Ask, var periodMs: Long, var last: Long = Long.MIN_VALUE / 2, var misses: Int = 0)

    private val items = Ioniq5.all.map { Item(it, period(it, false)) }

    /** While the battery page is open, cells are read much more often. */
    var watchingCells = false
        set(v) { field = v; items.forEach { it.periodMs = period(it.ask, v) } }

    private fun period(a: Ask, cells: Boolean): Long = when (a) {
        Ioniq5.MAIN -> 700; Ioniq5.CLIMATE -> 1000; Ioniq5.DRIVE -> 2000
        Ioniq5.PACK2 -> 6000; Ioniq5.BODY -> 8000; Ioniq5.LAMPS, Ioniq5.LAMP_SWITCH -> 7000; Ioniq5.TIRES, Ioniq5.ODO, Ioniq5.AUX -> 30000
        else -> if (cells) 8000 else 45000
    }

    /** Something a car never answers is asked ever less often, but never quite given up on. */
    private fun effective(i: Item): Long = i.periodMs * (1L shl i.misses.coerceAtMost(6)).coerceAtMost(maxOf(1L, 60_000L / i.periodMs))

    fun next(now: Long, currentTx: Int): Ask? = items
        .map { it to (now - it.last).toDouble() / effective(it) }
        .filter { it.second >= 1.0 }
        .maxByOrNull { it.second.coerceAtMost(50.0) + if (it.first.ask.tx == currentTx) 0.6 else 0.0 }?.first?.ask

    fun done(a: Ask, now: Long, ok: Boolean) { items.first { it.ask == a }.let { it.last = now; it.misses = if (ok) 0 else it.misses + 1 } }

    fun restart() { items.forEach { it.last = Long.MIN_VALUE / 2; it.misses = 0 } }
}

/** Stops asking when the car is off, so the app never keeps its computers awake and drains the 12 V battery. */
class SleepGuard {
    private var idleSince = -1L
    private var silent = 0

    /** Returns true when polling should stop. */
    fun shouldSleep(s: Snapshot, now: Long, answered: Boolean): Boolean {
        silent = if (answered) 0 else silent + 1
        if (silent >= 12) return true
        val ign = s.fresh(Sig.IGNITION, now) && s.flag(Sig.IGNITION)
        val unknown = !s.fresh(Sig.IGNITION, now)
        val moving = s.fresh(Sig.SPEED_KMH, now) && (s[Sig.SPEED_KMH] ?: 0.0) > 0
        // If this model reports ignition differently, the gear and the battery relay still tell.
        val inGear = s.fresh(Sig.GEAR, now) && (s[Sig.GEAR] ?: 0.0) != 0.0
        val relay = unknown && s.fresh(Sig.RELAY, now) && s.flag(Sig.RELAY)
        val busy = ign || moving || inGear || relay || (s.fresh(Sig.CHARGING, now) && s.flag(Sig.CHARGING))
        if (busy) { idleSince = -1; return false }
        if (idleSince < 0) idleSince = now
        return now - idleSince > if (unknown) 120_000 else 45_000
    }

    fun reset() { idleSince = -1; silent = 0 }

    companion object {
        /** Above this the car's converter is charging the 12 V battery: the car is on, or charging. */
        const val AWAKE_VOLTS = 13.4
    }
}
