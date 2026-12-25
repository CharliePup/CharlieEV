package com.charliepup.charlieev.core

/** Reads that identify a computer, and the short check every OBD2 car understands. Nothing here changes anything. */
object Inspect {
    /** Standard identification numbers (ISO 14229). The serial number and VIN are left out on purpose. */
    private val ids = listOf(0xF187 to "Part number", 0xF191 to "Hardware", 0xF193 to "Hardware version", 0xF195 to "Software version", 0xF189 to "Software", 0xF18B to "Made on", 0xF1A0 to "Database version", 0xF100 to "Version")

    data class Fact(val label: String, val value: String)

    suspend fun chargingUnit(elm: ElmClient): List<Fact>? {
        val out = ArrayList<Fact>(); var heard = false
        for ((did, name) in ids) when (val r = elm.read(0x7E5, did)) {
            is Reply.Data -> { heard = true; text(did, r.bytes)?.let { out += Fact(name, it) } }
            is Reply.Refused -> heard = true
            is Reply.Silent -> {}
        }
        return if (heard) out else null
    }

    fun text(did: Int, b: ByteArray): String? {
        if (did == 0xF18B && b.size in 3..4 && b.all { it.toInt() and 0x0F <= 9 && it.toInt() shr 4 and 0x0F <= 9 }) {
            val h = b.map { "%02X".format(it) }; return if (h.size == 4) "${h[0]}${h[1]}-${h[2]}-${h[3]}" else "20${h[0]}-${h[1]}-${h[2]}"
        }
        val s = b.map { (it.toInt() and 0xFF).toChar() }.joinToString("").trim('\u0000', ' ', '\u00FF', '\u00AA')
        if (s.length >= 2 && s.all { it in ' '..'~' }) return s
        val x = b.dropLastWhile { it == 0.toByte() || it == 0xAA.toByte() || it == 0xFF.toByte() }
        return if (x.isEmpty()) null else x.joinToString(" ") { "%02X".format(it) }
    }

    data class Quick(val answered: Boolean, val stored: List<String> = emptyList(), val pending: List<String> = emptyList(), val calibration: List<String> = emptyList())

    /** The basic check any code reader does, asked of the two main computers. */
    suspend fun quick(elm: ElmClient): Quick {
        var answered = false; val stored = LinkedHashSet<String>(); val pending = LinkedHashSet<String>(); val cal = LinkedHashSet<String>()
        for (tx in listOf(0x7E2, 0x7E4)) {
            (elm.basic(tx, "03") as? Reply.Data)?.let { codes(it.bytes, 0x43)?.let { c -> answered = true; stored += c } }
            (elm.basic(tx, "07") as? Reply.Data)?.let { codes(it.bytes, 0x47)?.let { c -> answered = true; pending += c } }
            (elm.basic(tx, "0904") as? Reply.Data)?.bytes?.takeIf { it.size > 3 && it[0] == 0x49.toByte() && it[1] == 0x04.toByte() }?.let { b ->
                answered = true; b.drop(3).chunked(16).forEach { c -> text(0, c.toByteArray())?.let { cal += it } }
            }
        }
        return Quick(answered, stored.toList(), pending.toList(), cal.toList())
    }

    fun codes(b: ByteArray, service: Int): List<String>? {
        if (b.size < 2 || b[0].toInt() and 0xFF != service) return null
        return b.drop(2).chunked(2).filter { it.size == 2 && (it[0].toInt() or it[1].toInt()) != 0 }.map { Faults.code(it[0].toInt() and 0xFF, it[1].toInt() and 0xFF, 0).substringBefore('-') }
    }
}
