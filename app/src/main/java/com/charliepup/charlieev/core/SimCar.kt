package com.charliepup.charlieev.core

import kotlin.math.PI
import kotlin.math.sin

/** A pretend adapter plugged into a pretend 84 kWh Ioniq 5: for the demo, and to test everything else without a car. */
class SimCar(private val clock: () -> Long, var asleep: Boolean = false, private val delay: suspend (Long) -> Unit = {}) : ElmLink {
    enum class Mode { DRIVE, CHARGE, PARKED }
    var mode = Mode.DRIVE
    private var header = 0x7E4
    private val born = clock()
    val asked = ArrayList<String>()

    override suspend fun send(command: String, timeoutMs: Long): String {
        asked += command
        if (asked.size > 5000) asked.subList(0, 2500).clear()
        delay(if (command.startsWith("AT")) 25 else 90)
        return when {
            command == "ATZ" -> "\r\rELM327 v1.4b\r\r>"
            command == "ATI" -> "Demo car\r\r>"
            command == "ATRV" -> if (asleep) "12.9V\r\r>" else "14.4V\r\r>"
            command.startsWith("ATSH") -> { header = command.substring(4).toInt(16); "OK\r\r>" }
            command.startsWith("AT") -> "OK\r\r>"
            asleep -> "NO DATA\r\r>"
            command == "1902FF" -> faults()
            command == "03" || command == "07" -> frames(header + 8, byteArrayOf((0x40 + command.toInt()).toByte(), 0))
            command == "0904" -> frames(header + 8, byteArrayOf(0x49, 0x04, 0x01) + "DEMO-CAL".toByteArray().copyOf(16))
            command.startsWith("22") -> value(command.substring(2, 6).toInt(16))
            else -> "?\r\r>"
        }
    }

    private fun value(did: Int): String {
        val p = when (header to did) {
            (0x7E4 to 0x0101) -> main()
            (0x7E4 to 0x0105) -> second()
            (0x7B3 to 0x0100) -> ByteArray(37).also { it[5] = ((21 + 40) * 2).toByte(); it[6] = ((4 + 40) * 2).toByte(); it[29] = kmh().toInt().toByte() }
            (0x7E2 to 0xE004) -> ByteArray(24).also { it[14] = if (mode == Mode.DRIVE) 5 else 0; it[9] = (kw().coerceAtLeast(0.0) * 1.5).toInt().coerceAtMost(200).toByte() }
            (0x7A0 to 0xC00B) -> ByteArray(21).also { for ((i, psi) in listOf(36.0, 36.4, 35.2, 31.0).withIndex()) { it[4 + i * 5] = (psi * 5).toInt().toByte(); it[5 + i * 5] = (62 + i).toByte() } }
            (0x7C6 to 0xB002) -> ByteArray(12).also { it[9] = 0; it[10] = (4312 shr 8).toByte(); it[11] = 4312.toByte() }
            (0x770 to 0xBC03) -> ByteArray(8).also { it[5] = if (mode == Mode.DRIVE) 0x60 else 0 }
            (0x770 to 0xBC09) -> ByteArray(8).also { it[6] = 0xC0.toByte() }
            (0x770 to 0xBC10) -> ByteArray(8).also { it[4] = 0xF0.toByte() }
            (0x7E5 to 0xE011) -> ByteArray(28).also { it[20] = 88 }
            (0x7E5 to 0xF187) -> "DEMO-PART-01".toByteArray()
            (0x7E5 to 0xF195) -> "DEMO 1.0".toByteArray()
            (0x7E5 to 0xF18B) -> byteArrayOf(0x20, 0x26, 0x03, 0x14)
            else -> cellBase(did)?.takeIf { header == 0x7E4 }?.let { cells(it) }
                ?: return "%03X037F2231AAAAAAAA\r\r>".format(header + 8)
        }
        return frames(header + 8, byteArrayOf(0x62, (did shr 8).toByte(), did.toByte()) + p)
    }

    private fun sec() = (clock() - born) / 1000.0
    private fun kmh() = if (mode != Mode.DRIVE) 0.0 else (62 + 38 * sin(sec() / 23) + 9 * sin(sec() / 5)).coerceAtLeast(0.0)
    private fun kw() = when (mode) { Mode.DRIVE -> 17 + 34 * sin(sec() / 9 + PI / 4) + 8 * sin(sec() / 2.3); Mode.CHARGE -> -148 + 6 * sin(sec() / 30); Mode.PARKED -> 0.3 }
    private fun temp() = if (mode == Mode.CHARGE) (29 + sec() / 120).coerceAtMost(38.0) else (17 + sec() / 100).coerceAtMost(23.0)
    private fun soc() = when (mode) { Mode.CHARGE -> (31 + sec() / 20).coerceAtMost(80.0); else -> (72 - sec() / 200).coerceAtLeast(5.0) }

    private fun main() = ByteArray(59).also { d ->
        val v = 640 + soc() * 1.2
        d[4] = (soc() * 1.92).toInt().toByte()
        d[9] = when (mode) { Mode.CHARGE -> 0xC1; Mode.DRIVE -> 0x01; Mode.PARKED -> 0x00 }.toByte()
        put16(d, 10, (kw() * 1000 / v * 10).toInt()); put16(d, 12, (v * 10).toInt())
        d[14] = (temp() + 3).toInt().toByte(); d[15] = temp().toInt().toByte()
        for (i in 0..4) d[16 + i] = (temp() + i % 4).toInt().toByte()
        d[22] = 20
        d[23] = (cellV(41) * 50).toInt().toByte(); d[24] = 42; d[25] = (cellV(117) * 50).toInt().toByte(); d[26] = 118
        d[29] = (14.4 * 10).toInt().toByte()
        put32(d, 38, 13420); put32(d, 42, 13015); put32(d, 46, 512 * 3600)
        if (mode == Mode.CHARGE) put16(d, 7, 2450)
        put16(d, 53, (kmh() * 87).toInt()); put16(d, 55, (if (kw() > 24) kmh() * 86 else 0.0).toInt()); put16(d, 57, 1000)
    }

    private fun second() = ByteArray(43).also { d ->
        for (i in 9..15) d[i] = (temp() + i % 4).toInt().toByte()
        for (i in 39..42) d[i] = (temp() + i % 3).toInt().toByte()
        put16(d, 16, 19800); put16(d, 18, 23900); d[23] = (temp() + if (mode == Mode.DRIVE) 14 else 6).toInt().toByte(); put16(d, 25, 1000)
        put16(d, 28, (soc() / 100 * 84 * 500).toInt()); d[31] = (soc() * 2).toInt().toByte()
    }

    private fun cellV(n: Int) = 3.62 + soc() * 0.004 + (if (n == 41) 0.021 else if (n == 117) -0.02 else (n * 7919 % 3 - 1) * 0.0)
    private fun cellBase(did: Int) = Ioniq5.CELLS.indexOfFirst { it.did == did }.takeIf { it >= 0 }?.times(32)
    private fun cells(base: Int) = ByteArray(36).also { d -> put32(d, 0, -1); for (i in 0 until 32) d[4 + i] = (cellV(base + i) * 50).toInt().toByte() }

    private fun faults(): String = when (header) {
        0x7E4, 0x7E2, 0x7E5, 0x7A0, 0x7C6 -> frames(header + 8, byteArrayOf(0x59, 0x02, 0xFF.toByte()))
        0x7D1 -> frames(header + 8, byteArrayOf(0x59, 0x02, 0xFF.toByte(), 0x40, 0x35, 0x11, 0x08, 0xC1.toByte(), 0x21, 0x00, 0x50))
        else -> "NO DATA\r\r>"
    }

    companion object {
        /** Splits a payload into the lines an adapter prints. */
        fun frames(id: Int, p: ByteArray): String {
            val h = "%03X".format(id)
            fun hx(b: List<Byte>) = b.joinToString("") { "%02X".format(it) }
            if (p.size <= 7) return h + "%02X".format(p.size) + hx(p.toList()).padEnd(14, 'A') + "\r\r>"
            val sb = StringBuilder(h + "1%03X".format(p.size) + hx(p.take(6)) + "\r")
            p.drop(6).chunked(7).forEachIndexed { i, c -> sb.append(h + "2%X".format((i + 1) and 15) + hx(c).padEnd(14, 'A') + "\r") }
            return "$sb\r>"
        }
        private fun put16(d: ByteArray, i: Int, v: Int) { d[i] = (v shr 8).toByte(); d[i + 1] = v.toByte() }
        private fun put32(d: ByteArray, i: Int, v: Int) { put16(d, i, v ushr 16); put16(d, i + 2, v) }
    }
}
