package com.charliepup.charlieev.core

data class CarModule(val tx: Int, val name: String)
data class Fault(val code: String, val status: Int) {
    val active get() = status and 0x01 != 0
    val confirmed get() = status and 0x08 != 0
    val pending get() = status and 0x04 != 0
    val label get() = when { active -> "Active now"; confirmed -> "Stored"; else -> "Pending" }
}
data class ModuleResult(val module: CarModule, val faults: List<Fault>, val problem: String?)

object Faults {
    val modules = listOf(
        CarModule(0x7E4, "Battery management"), CarModule(0x7E2, "Vehicle control"), CarModule(0x7E5, "Charging unit (ICCU)"),
        CarModule(0x7E3, "Motor control"), CarModule(0x7D1, "Brakes and stability"), CarModule(0x7D4, "Power steering"),
        CarModule(0x7D2, "Airbags"), CarModule(0x770, "Power and lighting gateway"), CarModule(0x7A0, "Body control"),
        CarModule(0x7C6, "Instrument cluster"), CarModule(0x7B3, "Climate control"), CarModule(0x7D0, "Front radar"),
        CarModule(0x7C4, "Front camera"), CarModule(0x730, "Driver assistance"), CarModule(0x7B7, "Corner radar"), CarModule(0x7B1, "Parking"),
    )

    /** Payload of a 19 02 answer: 59 02, a mask, then 4 bytes per code. Tests that simply haven't run are left out. */
    fun parse(p: ByteArray): List<Fault>? {
        if (p.size < 3 || p[0] != 0x59.toByte() || p[1] != 0x02.toByte()) return null
        val out = ArrayList<Fault>()
        var i = 3
        while (i + 3 < p.size) {
            val a = p[i].toInt() and 0xFF; val b = p[i + 1].toInt() and 0xFF; val c = p[i + 2].toInt() and 0xFF
            val st = p[i + 3].toInt() and 0xFF
            if ((a or b or c) != 0 && st and 0x0D != 0) out += Fault(code(a, b, c), st)
            i += 4
        }
        return out.distinctBy { it.code }.sortedByDescending { it.active }
    }

    fun code(a: Int, b: Int, c: Int): String = "%c%d%X%02X-%02X".format("PCBU"[a shr 6], (a shr 4) and 3, a and 0x0F, b, c)

    suspend fun scan(elm: ElmClient, progress: (Int, ModuleResult) -> Unit) {
        modules.forEachIndexed { i, m ->
            val r = when (val reply = elm.readFaults(m.tx)) {
                is Reply.Data -> parse(reply.bytes)?.let { ModuleResult(m, it, null) } ?: ModuleResult(m, emptyList(), "Unexpected answer")
                is Reply.Refused -> ModuleResult(m, emptyList(), "Doesn't share its codes")
                is Reply.Silent -> ModuleResult(m, emptyList(), if (reply.why.contains("incomplete") || reply.why.contains("lost")) "Answer was cut off, try again" else "No answer")
            }
            progress(i + 1, r)
        }
    }
}
