package com.charliepup.charlieev.core

import kotlin.math.abs
import kotlin.math.roundToInt

enum class Level { NORMAL, WATCH, ALERT }

/** What one tile shows. [stale]: the reading is old. [value] is "–" when the car hasn't given it. */
data class TileView(val label: String, val value: String, val unit: String = "", val detail: String = "", val level: Level = Level.NORMAL, val stale: Boolean = false,
    /** For the four-value tiles: front left, front right, rear left, rear right, each with its own level. */
    val corners: List<Pair<String, Level>> = emptyList())

/** The little graphic under a number. All from 0 to 1, except [Middle]: -1 (full regen) to 1 (full power). */
sealed class Bar { data class Fill(val x: Double) : Bar(); data class Pixels(val x: Double, val temp: Double? = null) : Bar(); data class Middle(val x: Double) : Bar() }

/** How a battery temperature reads. The edges are this app's own choice. */
enum class Warmth(val word: String) { COLD("cold"), COOL("cool"), IDEAL("ideal"), WARM("warm"), HOT("hot");
    companion object { fun of(c: Double) = when { c < 10 -> COLD; c < 20 -> COOL; c <= 35 -> IDEAL; c <= Limits.TEMP_WATCH -> WARM; else -> HOT } } }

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
    TIRE_TEMP("Tire temps"), LIFETIME("Lifetime energy"), ODOMETER("Odometer"),
    PACK("Pack"), REAR("Rear motor"), FRONT("Front motor"), CLIMATE("Climate"), LIGHTS("Headlights"), CELLS("Cells");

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
                TileView(label, "%.1f".format(abs(kw)), "kW", if (kw < -0.5) (if (s.flag(Sig.CHARGING)) "charging" else "regen") else if (kw > 0.5) "using" else "", stale = !s.fresh(Sig.PACK_A, now))
            }
            SPEED -> one(Sig.SPEED_KMH, units.speedUnit) { units.dist(it).roundToInt().toString() }
            PACK_TEMP -> one(Sig.TEMP_MIN, units.tempUnit, { high(s[Sig.TEMP_MAX] ?: it, Limits.TEMP_WATCH, Limits.TEMP_ALERT) }, s[Sig.TEMP_MIN]?.let { Warmth.of(it).word } ?: "") { t(it) }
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
            PACK -> one(Sig.PACK_V, "V") { it.roundToInt().toString() }
            REAR -> one(Sig.RPM_A, "rpm") { abs(it).roundToInt().toString() }
            FRONT -> one(Sig.RPM_B, "rpm") { abs(it).roundToInt().toString() }
            CLIMATE -> one(Sig.CABIN_C, units.tempUnit, detail = s[Sig.OUTSIDE_C]?.let { "outside ${t(it)}°" } ?: "") { t(it) }
            LIGHTS -> one(Sig.LIGHTS_LOW) { if (s[Sig.LIGHTS_ON] == 0.0) "Off" else if (s.flag(Sig.LIGHTS_HIGH)) "High" else if (it > 0) "On" else "Off" }
            CELLS -> CELL_DELTA.view(d).copy(label = label)
            ODOMETER -> one(Sig.ODO_KM, units.distUnit) { "%,d".format(units.dist(it).roundToInt()) }
        }
    }

    fun bar(d: TileData): Bar? = with(d) {
        fun f(x: Double?, max: Double) = x?.let { Bar.Fill((abs(it) / max).coerceIn(0.0, 1.0)) }
        when (this@Tile) {
            SOC, RANGE, ENERGY -> (s[Sig.SOC] ?: s[Sig.SOC_BMS])?.let { Bar.Pixels(it / 100) }
            SOC_BMS -> f(s[Sig.SOC_BMS], 100.0); SOH -> f(s[Sig.SOH], 100.0); PEDAL -> f(s[Sig.PEDAL], 100.0); AUX -> f(s[Sig.AUX_SOC], 100.0)
            SPEED -> f(s[Sig.SPEED_KMH], 160.0)
            POWER -> s.powerKw?.let { Bar.Middle((it / 160).coerceIn(-1.0, 1.0)) }
            CURRENT -> s[Sig.PACK_A]?.let { Bar.Middle((it / 300).coerceIn(-1.0, 1.0)) }
            PACK_TEMP -> s[Sig.TEMP_MIN]?.let { Bar.Pixels(((it + 10) / 60).coerceIn(0.05, 1.0), it) }
            HEATER -> s[Sig.HEATER]?.let { Bar.Pixels(((it + 10) / 80).coerceIn(0.05, 1.0), it) }
            MAX_REGEN -> f(s[Sig.MAX_REGEN_KW], 250.0); MAX_DRAW -> f(s[Sig.MAX_DRAW_KW], 250.0)
            REAR -> f(s[Sig.RPM_A], 15000.0); FRONT -> f(s[Sig.RPM_B], 15000.0); MOTORS -> f(maxOf(abs(s[Sig.RPM_A] ?: 0.0), abs(s[Sig.RPM_B] ?: 0.0)), 15000.0)
            EFFICIENCY -> f(session?.kmPerKwh, 10.0)
            else -> null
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
        val phoneDefault = listOf(POWER, SPEED, RANGE, TRIP, EFFICIENCY, PACK, AUX, TIRES, PACK_TEMP, HEATER)
        val carDefault = listOf(SOC, POWER, RANGE, TRIP, TIRES, PACK_TEMP, CELLS, AUX, SPEED, PACK, EFFICIENCY, REAR, CLIMATE, HEATER, LIGHTS, FRONT)
        fun parse(s: String?, fallback: List<Tile>): List<Tile> =
            s?.split(',')?.mapNotNull { n -> entries.firstOrNull { it.name == n } }?.distinct()?.ifEmpty { null } ?: fallback
        fun num(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(v)
        fun duration(sec: Long) = if (sec >= 3600) "${sec / 3600} h ${sec % 3600 / 60} min" else "${sec / 60} min"
    }
}
