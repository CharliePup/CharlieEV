package com.charliepup.charlieev.core

import kotlin.math.abs
import kotlin.math.roundToInt

enum class Level { NORMAL, WATCH, ALERT }

/** What one tile shows. [stale]: the reading is old. [value] is "–" when the car hasn't given it. */
data class TileView(val label: String, val value: String, val unit: String = "", val detail: String = "", val level: Level = Level.NORMAL, val stale: Boolean = false,
    /** For the four-value tiles: front left, front right, rear left, rear right, each with its own level. */
    val corners: List<Pair<String, Level>> = emptyList())

data class Units(val metric: Boolean = false) {
    fun temp(c: Double) = if (metric) c else c * 9 / 5 + 32
    val tempUnit get() = if (metric) "°C" else "°F"
    fun dist(km: Double) = if (metric) km else km / Ioniq5.KM_PER_MI
    val distUnit get() = if (metric) "km" else "mi"
    val speedUnit get() = if (metric) "km/h" else "mph"
    fun pressure(psi: Double) = if (metric) psi * 0.0689476 else psi
    val pressureUnit get() = if (metric) "bar" else "psi"
    fun pressureText(psi: Double) = if (metric) "%.1f".format(pressure(psi)) else psi.roundToInt().toString()
    fun efficiency(kmPerKwh: Double) = dist(kmPerKwh)
    val effUnit get() = "$distUnit/kWh"
}

/** Limits are this app's own choices, not Hyundai's. */
object Limits {
    const val TIRE_WATCH = 32.0; const val TIRE_ALERT = 28.0
    const val DELTA_WATCH = 50.0; const val DELTA_ALERT = 100.0
    const val AUX_WATCH = 12.2; const val AUX_ALERT = 11.8
    const val TEMP_WATCH = 45.0; const val TEMP_ALERT = 55.0
}

/** Everything a tile may need. [usualKmPerKwh]: from the recorded drives, for the range estimate. */
data class TileData(val s: Snapshot, val session: SessionStats?, val units: Units, val now: Long, val usualKmPerKwh: Double = 5.3)

enum class Tile(val label: String) {
    SOC("Battery"), ENERGY("Energy left"), RANGE("Range estimate"), POWER("Power"), SPEED("Speed"),
    PACK_TEMP("Battery temp"), CELL_DELTA("Cell spread"), AUX("12 V battery"), TIRES("Tires"),
    TRIP("This drive"), CHARGE("This charge"), EFFICIENCY("Efficiency"), OUTSIDE("Outside"), CABIN("Cabin"), GEAR("Gear"),
    VOLTAGE("Pack voltage"), CURRENT("Pack current"), MAX_REGEN("Regen available"), MAX_DRAW("Power available"),
    SOC_BMS("True charge level"), SOH("Battery health"), CELL_MAX("Highest cell"), CELL_MIN("Lowest cell"),
    MOTORS("Motor speed"), PEDAL("Accelerator"), HEATER("Battery heater"), ISOLATION("Isolation"),
    TIRE_TEMP("Tire temps"), LIFETIME("Lifetime energy"), ODOMETER("Odometer");

    fun view(d: TileData): TileView = with(d) {
        fun one(sig: Sig, unit: String = "", level: (Double) -> Level = { Level.NORMAL }, detail: String = "", f: (Double) -> String): TileView {
            val v = s[sig] ?: return TileView(label, "–", unit)
            return TileView(label, f(v), unit, detail, level(v), !s.fresh(sig, now))
        }
        fun low(v: Double, watch: Double, alert: Double) = if (v < alert) Level.ALERT else if (v < watch) Level.WATCH else Level.NORMAL
        fun high(v: Double, watch: Double, alert: Double) = if (v > alert) Level.ALERT else if (v > watch) Level.WATCH else Level.NORMAL
        fun t(c: Double) = units.temp(c).roundToInt().toString()
        when (this@Tile) {
            SOC -> if (s[Sig.SOC] != null) one(Sig.SOC, "%", { low(it, 15.0, 8.0) }) { num(it) } else one(Sig.SOC_BMS, "%") { num(it) }.copy(detail = "true level")
            SOC_BMS -> one(Sig.SOC_BMS, "%") { num(it) }
            ENERGY -> one(Sig.ENERGY_KWH, "kWh") { "%.1f".format(it) }
            RANGE -> one(Sig.ENERGY_KWH, units.distUnit) { units.dist(it * (session?.takeIf { x -> x.km > 8 }?.kmPerKwh ?: usualKmPerKwh)).roundToInt().toString() }
            POWER -> {
                val kw = s.powerKw ?: return@with TileView(label, "–", "kW")
                TileView(label, "%.0f".format(abs(kw)), "kW", if (kw < -0.5) (if (s.flag(Sig.CHARGING)) "charging" else "regen") else if (kw > 0.5) "using" else "", stale = !s.fresh(Sig.PACK_A, now))
            }
            SPEED -> one(Sig.SPEED_KMH, units.speedUnit) { units.dist(it).roundToInt().toString() }
            PACK_TEMP -> one(Sig.TEMP_MIN, units.tempUnit, { high(s[Sig.TEMP_MAX] ?: it, Limits.TEMP_WATCH, Limits.TEMP_ALERT) }, s[Sig.TEMP_MAX]?.let { "warmest ${t(it)}°" } ?: "") { t(it) }
            CELL_DELTA -> {
                val mv = s.cellDeltaMv ?: return@with TileView(label, "–", "mV")
                TileView(label, mv.roundToInt().toString(), "mV", "", high(mv, Limits.DELTA_WATCH, Limits.DELTA_ALERT), !s.fresh(Sig.CELL_MAX, now))
            }
            AUX -> if (s.fresh(Sig.AUX_V, now) || s[Sig.ADAPTER_V] == null) one(Sig.AUX_V, "V", { low(it, Limits.AUX_WATCH, Limits.AUX_ALERT) }) { "%.1f".format(it) }
                else one(Sig.ADAPTER_V, "V", { low(it, Limits.AUX_WATCH, Limits.AUX_ALERT) }, "at the adapter") { "%.1f".format(it) }
            TIRES -> tires(d, listOf(Sig.PSI_FL, Sig.PSI_FR, Sig.PSI_RL, Sig.PSI_RR), units.pressureUnit, { units.pressureText(it) }) { low(it, Limits.TIRE_WATCH, Limits.TIRE_ALERT) }
            TIRE_TEMP -> tires(d, listOf(Sig.TIRE_C_FL, Sig.TIRE_C_FR, Sig.TIRE_C_RL, Sig.TIRE_C_RR), units.tempUnit, { t(it) }) { Level.NORMAL }
            TRIP -> session?.takeIf { it.kind == Kind.DRIVE }?.let { TileView(label, "%.1f".format(units.dist(it.km)), units.distUnit, "%.1f kWh, ${duration(it.seconds)}".format(it.netKwh)) } ?: TileView(label, "–", units.distUnit)
            CHARGE -> session?.takeIf { it.kind == Kind.CHARGE }?.let { TileView(label, "%.1f".format(it.kwhIn), "kWh", duration(it.seconds)) } ?: TileView(label, "–", "kWh")
            EFFICIENCY -> session?.kmPerKwh?.let { TileView(label, "%.1f".format(units.efficiency(it)), units.effUnit) } ?: TileView(label, "–", units.effUnit)
            OUTSIDE -> one(Sig.OUTSIDE_C, units.tempUnit) { t(it) }
            CABIN -> one(Sig.CABIN_C, units.tempUnit) { t(it) }
            GEAR -> one(Sig.GEAR) { when (it.toInt()) { 0 -> "P"; 5 -> "D"; 6 -> "N"; 7 -> "R"; else -> "–" } }
            VOLTAGE -> one(Sig.PACK_V, "V") { it.roundToInt().toString() }
            CURRENT -> one(Sig.PACK_A, "A") { it.roundToInt().toString() }
            MAX_REGEN -> one(Sig.MAX_REGEN_KW, "kW") { it.roundToInt().toString() }
            MAX_DRAW -> one(Sig.MAX_DRAW_KW, "kW") { it.roundToInt().toString() }
            SOH -> one(Sig.SOH, "%") { num(it) }
            CELL_MAX -> one(Sig.CELL_MAX, "V", detail = s[Sig.CELL_MAX_NO]?.let { "cell ${it.toInt()}" } ?: "") { "%.2f".format(it) }
            CELL_MIN -> one(Sig.CELL_MIN, "V", detail = s[Sig.CELL_MIN_NO]?.let { "cell ${it.toInt()}" } ?: "") { "%.2f".format(it) }
            MOTORS -> { val a = abs(s[Sig.RPM_A] ?: 0.0); val b = abs(s[Sig.RPM_B] ?: 0.0); one(Sig.RPM_A, "rpm") { maxOf(a, b).roundToInt().toString() } }
            PEDAL -> one(Sig.PEDAL, "%") { it.roundToInt().toString() }
            HEATER -> one(Sig.HEATER, units.tempUnit) { t(it) }
            ISOLATION -> one(Sig.ISOLATION, "kΩ") { it.roundToInt().toString() }
            LIFETIME -> one(Sig.CUM_KWH_OUT, "kWh", detail = s[Sig.CUM_KWH_IN]?.let { "${it.roundToInt()} in" } ?: "") { it.roundToInt().toString() }
            ODOMETER -> one(Sig.ODO_KM, units.distUnit) { "%,d".format(units.dist(it).roundToInt()) }
        }
    }

    /** Four values: front pair in [TileView.value], rear pair in [TileView.detail]. */
    private fun tires(d: TileData, sigs: List<Sig>, unit: String, f: (Double) -> String, level: (Double) -> Level): TileView {
        val v = sigs.map { d.s[it] }
        if (v.all { it == null }) return TileView(label, "–", unit)
        fun x(i: Int) = v[i]?.let(f) ?: "–"
        return TileView(label, "${x(0)}  ${x(1)}", unit, "${x(2)}  ${x(3)}", v.filterNotNull().map(level).maxBy { it.ordinal }, sigs.none { d.s.fresh(it, d.now) },
            v.mapIndexed { i, x -> x(i) to (x?.let(level) ?: Level.NORMAL) })
    }

    companion object {
        val phoneDefault = listOf(POWER, SPEED, ENERGY, RANGE, PACK_TEMP, CELL_DELTA, AUX, TIRES, TRIP, EFFICIENCY, OUTSIDE, SOH)
        val carDefault = listOf(POWER, RANGE, PACK_TEMP, TIRES, EFFICIENCY, TRIP, AUX, CELL_DELTA)
        fun parse(s: String?, fallback: List<Tile>): List<Tile> =
            s?.split(',')?.mapNotNull { n -> entries.firstOrNull { it.name == n } }?.distinct()?.ifEmpty { null } ?: fallback
        fun num(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(v)
        fun duration(sec: Long) = if (sec >= 3600) "${sec / 3600} h ${sec % 3600 / 60} min" else "${sec / 60} min"
    }
}
