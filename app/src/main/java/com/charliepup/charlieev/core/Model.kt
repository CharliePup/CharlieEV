package com.charliepup.charlieev.core

/** Everything the app can read as a single number. [staleSec]: after this long without a new reading it is shown dimmed. */
enum class Sig(val staleSec: Int) {
    SOC(60), SOC_BMS(20), PACK_V(20), PACK_A(20),
    TEMP_MAX(20), TEMP_MIN(20), INLET(20), HEATER(60),
    CELL_MAX(20), CELL_MAX_NO(20), CELL_MIN(20), CELL_MIN_NO(20),
    AUX_V(20), RPM_A(20), RPM_B(20), ISOLATION(20), REQ_A(20),
    RELAY(20), PLUG_AC(20), PLUG_DC(20), CHARGING(20),
    CUM_KWH_IN(20), CUM_KWH_OUT(20), OP_SECONDS(20),
    SOH(120), ENERGY_KWH(60), MAX_REGEN_KW(60), MAX_DRAW_KW(60),
    SPEED_KMH(10), CABIN_C(30), OUTSIDE_C(30),
    GEAR(20), PEDAL(15), ODO_KM(180), IGNITION(60),
    DOOR_FL(60), DOOR_FR(60), DOOR_RL(60), DOOR_RR(60), HOOD(60), TRUNK(60),
    PSI_FL(180), PSI_FR(180), PSI_RL(180), PSI_RR(180),
    TIRE_C_FL(180), TIRE_C_FR(180), TIRE_C_RL(180), TIRE_C_RR(180),
    ADAPTER_V(120), AUX_SOC(180), LIGHTS_ON(30), LIGHTS_LOW(30), LIGHTS_HIGH(30),
}

data class Reading(val value: Double, val at: Long)

/** An unchangeable picture of the car at one moment. */
data class Snapshot(
    val readings: Map<Sig, Reading> = emptyMap(),
    /** Cell number (0-based) to volts. Sorted. */
    val cells: Map<Int, Double> = emptyMap(),
    val cellsAt: Long = 0,
    /** Sensor number (0-based) to °C. Sorted. */
    val moduleTemps: Map<Int, Double> = emptyMap(),
) {
    operator fun get(s: Sig): Double? = readings[s]?.value
    fun flag(s: Sig): Boolean = (get(s) ?: 0.0) != 0.0
    fun fresh(s: Sig, now: Long): Boolean = readings[s]?.let { now - it.at <= s.staleSec * 1000L } ?: false

    /** Positive: energy leaving the battery. Negative: regen or charging. */
    val powerKw: Double? get() { val v = get(Sig.PACK_V) ?: return null; val a = get(Sig.PACK_A) ?: return null; return v * a / 1000.0 }
    val cellDeltaMv: Double? get() {
        val hi = get(Sig.CELL_MAX) ?: return null; val lo = get(Sig.CELL_MIN) ?: return null
        return (hi - lo) * 1000.0
    }

    fun plus(d: Decoded, now: Long): Snapshot = copy(
        readings = if (d.values.isEmpty()) readings else readings + d.values.mapValues { Reading(it.value, now) },
        cells = if (d.cells.isEmpty()) cells else (cells + d.cells).toSortedMap(),
        cellsAt = if (d.cells.isEmpty()) cellsAt else now,
        moduleTemps = if (d.moduleTemps.isEmpty()) moduleTemps else (moduleTemps + d.moduleTemps).toSortedMap(),
    )
}

data class Decoded(
    val values: Map<Sig, Double> = emptyMap(),
    val cells: Map<Int, Double> = emptyMap(),
    val moduleTemps: Map<Int, Double> = emptyMap(),
)
