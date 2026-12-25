package com.charliepup.charlieev.core

/** One thing to ask the car: which module, which value. */
data class Ask(val tx: Int, val did: Int, val name: String)

/**
 * Ioniq 5 (E-GMP) decoding. Byte positions follow the Open Vehicles project's Ioniq 5 module (MIT licence, see NOTICE.md),
 * cross-checked with the community's Torque tables. Positions count from the first byte after the identifier.
 */
object Ioniq5 {
    val MAIN = Ask(0x7E4, 0x0101, "Battery main")
    val PACK2 = Ask(0x7E4, 0x0105, "Battery second page")
    val CELLS = listOf(0x0102, 0x0103, 0x0104, 0x010A, 0x010B, 0x010C).map { Ask(0x7E4, it, "Cells %04X".format(it)) }
    val CLIMATE = Ask(0x7B3, 0x0100, "Speed and climate")
    val DRIVE = Ask(0x7E2, 0xE004, "Gear and pedal")
    val TIRES = Ask(0x7A0, 0xC00B, "Tires")
    val ODO = Ask(0x7C6, 0xB002, "Odometer")
    val BODY = Ask(0x770, 0xBC03, "Doors and ignition")

    val LAMPS = Ask(0x770, 0xBC09, "Headlights")
    val LAMP_SWITCH = Ask(0x770, 0xBC10, "Headlight switch")
    val AUX = Ask(0x7E5, 0xE011, "12 V battery")

    val all = listOf(MAIN, PACK2) + CELLS + listOf(CLIMATE, DRIVE, TIRES, ODO, BODY, LAMPS, LAMP_SWITCH, AUX)

    /** Extra read-only pages worth having in a log, to work out what differs on newer cars. */
    val extraForLog = (0x0106..0x0111).filter { it !in 0x010A..0x010C }.map { Ask(0x7E4, it, "Battery %04X".format(it)) } +
        (0xE001..0xE00F).filter { it != 0xE004 }.map { Ask(0x7E2, it, "Vehicle control %04X".format(it)) } +
        (0xE001..0xE010).map { Ask(0x7E5, it, "Charger unit %04X".format(it)) } +
        listOf(0xBC04, 0xBC07).map { Ask(0x770, it, "Body %04X".format(it)) }

    /** Usable energy of the 84 kWh pack, used only when the car's own figure looks wrong. */
    const val PACK_KWH = 84.0

    fun decode(ask: Ask, d: ByteArray): Decoded = when (ask) {
        MAIN -> main(d)
        PACK2 -> pack2(d)
        CLIMATE -> values {
            u8(d, 5)?.let { put(Sig.CABIN_C, it / 2.0 - 40) }
            u8(d, 6)?.let { put(Sig.OUTSIDE_C, it / 2.0 - 40) }
            u8(d, 29)?.takeIf { it < 255 }?.let { put(Sig.SPEED_KMH, it.toDouble()) }
        }
        DRIVE -> values {
            u8(d, 9)?.takeIf { it <= 200 }?.let { put(Sig.PEDAL, it / 2.0) }
            u8(d, 14)?.let { it and 0x0F }?.takeIf { it in setOf(0, 5, 6, 7) }?.let { put(Sig.GEAR, it.toDouble()) }
        }
        TIRES -> values {
            val psi = listOf(Sig.PSI_FL, Sig.PSI_FR, Sig.PSI_RL, Sig.PSI_RR)
            val temp = listOf(Sig.TIRE_C_FL, Sig.TIRE_C_FR, Sig.TIRE_C_RL, Sig.TIRE_C_RR)
            for (i in 0..3) {
                // 0 and 255: the sensor hasn't reported yet.
                u8(d, 4 + i * 5)?.takeIf { it in 1..254 }?.let { put(psi[i], it / 5.0) }
                u8(d, 5 + i * 5)?.takeIf { it in 1..254 }?.let { put(temp[i], it - 50.0) }
            }
        }
        ODO -> values {
            val km = u24(d, 6); val mi = u24(d, 9)
            if (km != null && km in 1..2_000_000) put(Sig.ODO_KM, km.toDouble())
            else if (mi != null && mi in 1..2_000_000) put(Sig.ODO_KM, mi * KM_PER_MI)
        }
        BODY -> values {
            u8(d, 5)?.let { flag(Sig.IGNITION, it and 0x60 != 0); flag(Sig.HOOD, it and 1 != 0) }
            u8(d, 4)?.let {
                flag(Sig.TRUNK, it and 0x80 != 0); flag(Sig.DOOR_FL, it and 0x20 != 0); flag(Sig.DOOR_FR, it and 0x10 != 0)
                flag(Sig.DOOR_RL, it and 0x04 != 0); flag(Sig.DOOR_RR, it and 0x01 != 0)
            }
        }
        LAMPS -> values {
            u8(d, 6)?.let { flag(Sig.LIGHTS_LOW, it and 0xC0 == 0xC0) }; u8(d, 7)?.let { flag(Sig.LIGHTS_HIGH, it and 0x03 == 0x03) }
        }
        LAMP_SWITCH -> values { u8(d, 4)?.let { flag(Sig.LIGHTS_ON, it and 0xF0 == 0xF0) } }
        AUX -> values { u8(d, 20)?.takeIf { it in 1..100 }?.let { put(Sig.AUX_SOC, it.toDouble()) } }
        else -> CELLS.indexOf(ask).let { if (it >= 0) cells(it * 32, d) else Decoded() }
    }

    private fun main(d: ByteArray): Decoded {
        val temps = (0..4).mapNotNull { i -> s8(d, 16 + i)?.let { i to it.toDouble() } }.filter { it.second in -45.0..110.0 }.toMap()
        return values(temps) {
            u8(d, 4)?.takeIf { it <= 200 }?.let { put(Sig.SOC_BMS, it / 2.0) }
            u16(d, 7)?.let { put(Sig.REQ_A, it / 10.0) }
            u8(d, 9)?.let {
                flag(Sig.RELAY, it and 0x01 != 0); flag(Sig.PLUG_AC, it and 0x20 != 0)
                flag(Sig.PLUG_DC, it and 0x40 != 0); flag(Sig.CHARGING, it and 0x80 != 0)
            }
            s16(d, 10)?.let { put(Sig.PACK_A, it / 10.0) }
            u16(d, 12)?.let { put(Sig.PACK_V, it / 10.0) }
            s8(d, 14)?.let { put(Sig.TEMP_MAX, it.toDouble()) }
            s8(d, 15)?.let { put(Sig.TEMP_MIN, it.toDouble()) }
            s8(d, 22)?.let { put(Sig.INLET, it.toDouble()) }
            u8(d, 23)?.let { put(Sig.CELL_MAX, it / 50.0) }
            u8(d, 24)?.let { put(Sig.CELL_MAX_NO, it.toDouble()) }
            u8(d, 25)?.let { put(Sig.CELL_MIN, it / 50.0) }
            u8(d, 26)?.let { put(Sig.CELL_MIN_NO, it.toDouble()) }
            u8(d, 29)?.let { put(Sig.AUX_V, it / 10.0) }
            u32(d, 38)?.let { put(Sig.CUM_KWH_IN, it / 10.0) }
            u32(d, 42)?.let { put(Sig.CUM_KWH_OUT, it / 10.0) }
            u32(d, 46)?.let { put(Sig.OP_SECONDS, it.toDouble()) }
            s16(d, 53)?.let { put(Sig.RPM_A, it.toDouble()) }
            s16(d, 55)?.let { put(Sig.RPM_B, it.toDouble()) }
            u16(d, 57)?.let { put(Sig.ISOLATION, it.toDouble()) }
        }
    }

    private fun pack2(d: ByteArray): Decoded {
        val at = (9..15).toList() + (39..42)
        val temps = at.mapIndexedNotNull { i, b -> s8(d, b)?.let { 5 + i to it.toDouble() } }.filter { it.second in -45.0..110.0 }.toMap()
        return values(temps) {
            u16(d, 16)?.let { put(Sig.MAX_REGEN_KW, it / 100.0) }
            u16(d, 18)?.let { put(Sig.MAX_DRAW_KW, it / 100.0) }
            s8(d, 23)?.let { put(Sig.HEATER, it.toDouble()) }
            u16(d, 25)?.takeIf { it in 1..1200 }?.let { put(Sig.SOH, it / 10.0) }
            val soc = u8(d, 31)?.takeIf { it <= 200 }?.let { it / 2.0 }
            soc?.let { put(Sig.SOC, it) }
            u16(d, 28)?.let { raw ->
                val kwh = raw * 2 / 1000.0
                // Two public sources read these bytes differently, so only believe a figure that fits the charge level.
                val est = soc?.let { it / 100 * PACK_KWH }
                if (est != null && est > 2) put(Sig.ENERGY_KWH, if (kwh in est * 0.7..est * 1.3) kwh else est)
            }
        }
    }

    /** The first 4 bytes say which of the 32 cells exist, so any pack size is handled without knowing it. */
    private fun cells(base: Int, d: ByteArray): Decoded {
        val present = u32(d, 0) ?: return Decoded()
        val out = LinkedHashMap<Int, Double>()
        for (i in 0 until 32) {
            if (present and (0x80000000L shr i) == 0L) continue
            val v = (u8(d, 4 + i) ?: break) / 50.0
            if (v in 1.5..4.6) out[base + i] = v
        }
        return Decoded(cells = out)
    }

    const val KM_PER_MI = 1.609344

    private inline fun values(temps: Map<Int, Double> = emptyMap(), f: MutableMap<Sig, Double>.() -> Unit) =
        Decoded(values = LinkedHashMap<Sig, Double>().apply(f), moduleTemps = temps)
    private fun MutableMap<Sig, Double>.flag(s: Sig, on: Boolean) { put(s, if (on) 1.0 else 0.0) }
    private fun u8(d: ByteArray, i: Int): Int? = if (i < d.size) d[i].toInt() and 0xFF else null
    private fun s8(d: ByteArray, i: Int): Int? = if (i < d.size) d[i].toInt() else null
    private fun u16(d: ByteArray, i: Int): Int? = if (i + 1 < d.size) (u8(d, i)!! shl 8) or u8(d, i + 1)!! else null
    private fun s16(d: ByteArray, i: Int): Int? = u16(d, i)?.toShort()?.toInt()
    private fun u24(d: ByteArray, i: Int): Int? = if (i + 2 < d.size) (u16(d, i)!! shl 8) or u8(d, i + 2)!! else null
    private fun u32(d: ByteArray, i: Int): Long? = if (i + 3 < d.size) (u16(d, i)!!.toLong() shl 16) or u16(d, i + 2)!!.toLong() else null
}
