package com.charliepup.charlieev.core

/** One moment on the live charts. */
data class Point(
    val t: Long, val kw: Double, val volts: Double?, val amps: Double?, val requestA: Double?,
    val soc: Double?, val tMin: Double?, val tMax: Double?, val heater: Double?, val kmh: Double?,
)

object Trends {
    const val EVERY_MS = 5_000L
    const val KEEP = 720 // an hour

    fun add(l: List<Point>, s: Snapshot, now: Long): List<Point> {
        val kw = s.powerKw ?: return l
        if (l.isNotEmpty() && now - l.last().t < EVERY_MS) return l
        val p = Point(now, kw, s[Sig.PACK_V], s[Sig.PACK_A], s[Sig.REQ_A], s[Sig.SOC] ?: s[Sig.SOC_BMS], s[Sig.TEMP_MIN], s[Sig.TEMP_MAX],
            if (s.fresh(Sig.HEATER, now)) s[Sig.HEATER] else null, if (s.fresh(Sig.SPEED_KMH, now)) s[Sig.SPEED_KMH] else null)
        return (if (l.size >= KEEP) l.drop(l.size - KEEP + 1) else l) + p
    }

    /** The points that belong to a session, thinned to at most [max]. */
    fun since(l: List<Point>, start: Long, max: Int = 240): List<Point> = l.filter { it.t >= start }.let { x -> val step = x.size / max + 1; if (step == 1) x else x.filterIndexed { i, _ -> i % step == 0 || i == x.lastIndex } }

    const val WARM_C = 21.1 // 70 °F, about where fast charging gets quick
    /** Minutes until the coolest sensor reaches 70 °F at the pace of the last ten minutes. null: already there, or not warming. */
    fun minutesToWarm(l: List<Point>): Int? {
        val last = l.lastOrNull()?.tMin?.let { l.last() } ?: return null
        if (last.tMin!! >= WARM_C) return null
        val from = l.firstOrNull { it.tMin != null && last.t - it.t <= 600_000 } ?: return null
        val min = (last.t - from.t) / 60_000.0
        if (min < 3) return null
        val rate = (last.tMin - from.tMin!!) / min
        return if (rate < 0.08) null else Math.ceil((WARM_C - last.tMin) / rate).toInt().coerceAtLeast(1)
    }
}

enum class Kindof { PCT, V, A, KW, KWH, TEMP, SPEED, MV, RPM, PSI, KOHM }

/** Everything kept in the long-term history, by group. Names are also the column names on disk, so don't rename them. */
enum class Signal(val label: String, val group: String, val kind: Kindof, private val need: Sig, private val f: (Snapshot) -> Double? = { it[need] }) {
    CHARGE("Charge level", "Battery", Kindof.PCT, Sig.SOC), TRUE_CHARGE("True charge level", "Battery", Kindof.PCT, Sig.SOC_BMS),
    ENERGY("Energy left", "Battery", Kindof.KWH, Sig.ENERGY_KWH), POWER("Power", "Battery", Kindof.KW, Sig.PACK_A, { it.powerKw }),
    VOLTAGE("Pack voltage", "Battery", Kindof.V, Sig.PACK_V), CURRENT("Pack current", "Battery", Kindof.A, Sig.PACK_A),
    CELL_HIGH("Highest cell", "Battery", Kindof.V, Sig.CELL_MAX), CELL_LOW("Lowest cell", "Battery", Kindof.V, Sig.CELL_MIN),
    CELL_SPREAD("Cell spread", "Battery", Kindof.MV, Sig.CELL_MAX, { it.cellDeltaMv }), ISOLATION("Isolation", "Battery", Kindof.KOHM, Sig.ISOLATION),
    TEMP_LOW("Coolest sensor", "Battery temperature", Kindof.TEMP, Sig.TEMP_MIN), TEMP_HIGH("Warmest sensor", "Battery temperature", Kindof.TEMP, Sig.TEMP_MAX),
    HEATER("Battery heater", "Battery temperature", Kindof.TEMP, Sig.HEATER),
    AUX_V("12 V voltage", "12 V battery", Kindof.V, Sig.AUX_V), AUX_SOC("12 V charge", "12 V battery", Kindof.PCT, Sig.AUX_SOC),
    SPEED("Speed", "Driving", Kindof.SPEED, Sig.SPEED_KMH), PEDAL("Accelerator", "Driving", Kindof.PCT, Sig.PEDAL),
    REAR_RPM("Rear motor", "Driving", Kindof.RPM, Sig.RPM_A), FRONT_RPM("Front motor", "Driving", Kindof.RPM, Sig.RPM_B),
    REGEN("Regen available", "Driving", Kindof.KW, Sig.MAX_REGEN_KW), DRAW("Power available", "Driving", Kindof.KW, Sig.MAX_DRAW_KW),
    TIRE_FL("Front left", "Tires", Kindof.PSI, Sig.PSI_FL), TIRE_FR("Front right", "Tires", Kindof.PSI, Sig.PSI_FR),
    TIRE_RL("Rear left", "Tires", Kindof.PSI, Sig.PSI_RL), TIRE_RR("Rear right", "Tires", Kindof.PSI, Sig.PSI_RR),
    OUTSIDE("Outside", "Climate", Kindof.TEMP, Sig.OUTSIDE_C), CABIN("Cabin", "Climate", Kindof.TEMP, Sig.CABIN_C);

    fun read(s: Snapshot, now: Long): Double? = if (s.fresh(need, now)) f(s) else null
}

fun Units.show(k: Kindof, v: Double): Double = when (k) { Kindof.TEMP -> temp(v); Kindof.SPEED -> dist(v); Kindof.PSI -> pressure(v); else -> v }
fun Units.name(k: Kindof): String = when (k) { Kindof.PCT -> "%"; Kindof.V -> "V"; Kindof.A -> "A"; Kindof.KW -> "kW"; Kindof.KWH -> "kWh"; Kindof.TEMP -> tempUnit; Kindof.SPEED -> speedUnit; Kindof.MV -> "mV"; Kindof.RPM -> "rpm"; Kindof.PSI -> pressureUnit; Kindof.KOHM -> "kΩ" }
/** Enough digits to see a change in a range this wide. */
fun figures(v: Double, span: Double): String = if (span >= 20) "%.0f".format(v) else if (span >= 1) "%.1f".format(v) else "%.2f".format(v)
