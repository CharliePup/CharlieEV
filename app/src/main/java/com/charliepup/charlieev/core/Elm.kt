package com.charliepup.charlieev.core

import java.io.IOException

/** A text connection to an ELM327-style adapter. */
interface ElmLink {
    /** Sends one command and returns everything up to the adapter's ">" prompt. Throws [LinkLost] when the link is gone. */
    suspend fun send(command: String, timeoutMs: Long): String
}

class LinkLost(message: String) : IOException(message)

sealed class Reply {
    /** The service's payload, from the response service byte on (e.g. 62 01 01 …). */
    data class Data(val bytes: ByteArray) : Reply()
    /** The module answered "no" (7F xx code). */
    data class Refused(val code: Int) : Reply()
    /** Nothing, or nothing usable. */
    data class Silent(val why: String) : Reply()
}

/** Puts the CAN frames an ELM327 prints (headers on, spaces off) back together. */
object Frames {
    private val hex = Regex("^[0-9A-F]+$")

    fun parse(text: String, responseId: Int): Reply {
        val lines = text.uppercase().split('\r', '\n').map { it.replace(" ", "").trim('>', '\u0000') }.filter { it.isNotEmpty() }
        val id = "%03X".format(responseId)
        val frames = lines.filter { hex.matches(it) && it.length >= 5 && it.startsWith(id) && it.length % 2 == 1 }.map { bytes(it.substring(3)) }
        var refused: Int? = null
        var expected = -1
        var nextSeq = 1
        var buf = ByteArray(0)
        for (f in frames) {
            val pci = f[0].toInt() and 0xFF
            when (pci shr 4) {
                0 -> {
                    val n = pci and 0x0F
                    if (n == 0 || f.size < n + 1) continue
                    val p = f.copyOfRange(1, n + 1)
                    if (p[0] == 0x7F.toByte() && p.size >= 3) {
                        val code = p[2].toInt() and 0xFF
                        if (code != 0x78) refused = code // 78: "wait, the answer is coming"
                    } else return Reply.Data(p)
                }
                1 -> {
                    if (f.size < 2) continue
                    expected = ((pci and 0x0F) shl 8) or (f[1].toInt() and 0xFF)
                    buf = f.copyOfRange(2, f.size); nextSeq = 1
                }
                2 -> {
                    if (expected < 0) continue
                    if ((pci and 0x0F) != nextSeq) return Reply.Silent("frame lost")
                    nextSeq = (nextSeq + 1) and 0x0F
                    buf += f.copyOfRange(1, f.size)
                }
            }
            if (expected in 1..buf.size) return Reply.Data(buf.copyOf(expected))
        }
        if (expected > 0) return Reply.Silent("incomplete")
        refused?.let { return Reply.Refused(it) }
        return Reply.Silent(lines.firstOrNull { !hex.matches(it) } ?: "no answer")
    }

    fun frameCount(payload: Int): Int = if (payload <= 7) 1 else 1 + (payload - 6 + 6) / 7

    fun bytes(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

/**
 * Talks to one car module at a time through the adapter. Read-only by design: [read] only sends service 22
 * (read a value) and [readFaults] only sends service 19 (read stored fault codes).
 */
class ElmClient(private val link: ElmLink, private val log: (String) -> Unit = {}) {
    private var module = -1
    /** How many frames each answer took last time: telling the adapter saves it waiting for more. */
    private val learned = HashMap<Int, Int>()
    private var useCounts = true

    private suspend fun raw(cmd: String, timeoutMs: Long): String {
        val r = link.send(cmd, timeoutMs)
        log("$cmd -> ${r.trim().replace('\r', '|').replace("\n", "")}")
        return r
    }

    /** Returns the adapter's name. */
    suspend fun init(): String {
        module = -1
        raw("ATZ", 4000)
        raw("ATE0", 1500)
        for (c in listOf("ATL0", "ATS0", "ATH1", "ATCAF1", "ATAL", "ATSP6", "ATAT1", "ATST64")) raw(c, 1500)
        return raw("ATI", 1500).trim('\r', '\n', ' ', '>')
    }

    /** 12 V as the adapter measures it at the plug. No CAN traffic, so it doesn't wake the car. */
    suspend fun volts(): Double? = Regex("(\\d+\\.\\d+)").find(raw("ATRV", 1500))?.value?.toDoubleOrNull()?.takeIf { it in 5.0..20.0 }

    private suspend fun select(tx: Int) {
        if (tx == module) return
        val h = "%03X".format(tx)
        module = -1
        raw("ATSH$h", 1500)
        raw("ATCRA%03X".format(tx + 8), 1500)
        // Flow control, needed for long answers from modules outside 7E0-7E7.
        raw("ATFCSH$h", 1500)
        raw("ATFCSD300000", 1500)
        raw("ATFCSM1", 1500)
        module = tx
    }

    /** Reads data identifier [did] from the module at [tx]. The returned bytes start right after the identifier. */
    suspend fun read(tx: Int, did: Int): Reply {
        select(tx)
        val key = (tx shl 16) or did
        val base = "22%04X".format(did)
        val n = learned[key]?.takeIf { useCounts && it in 1..15 }
        var r = Frames.parse(raw(if (n != null) base + "%X".format(n) else base, 3000), tx + 8)
        if (n != null && r is Reply.Silent) {
            learned.remove(key)
            r = Frames.parse(raw(base, 3000), tx + 8)
            // Worked without the hint: this adapter doesn't like it.
            if (r is Reply.Data) useCounts = false
        }
        if (r !is Reply.Data) return r
        val b = r.bytes
        if (b.size < 4 || b[0] != 0x62.toByte() || (((b[1].toInt() and 0xFF) shl 8) or (b[2].toInt() and 0xFF)) != did)
            return Reply.Silent("answer to something else")
        if (useCounts) learned[key] = Frames.frameCount(b.size)
        return Reply.Data(b.copyOfRange(3, b.size))
    }

    /** One of the few read-only requests of the basic OBD2 standard. Anything else is turned away here. */
    suspend fun basic(tx: Int, request: String): Reply {
        require(request in setOf("03", "07", "0904")) { "Not a read" }
        select(tx); return Frames.parse(raw(request, 5000), tx + 8)
    }

    /** Asks a module for its stored fault codes. Never clears anything. */
    suspend fun readFaults(tx: Int): Reply { select(tx); return Frames.parse(raw("1902FF", 6000), tx + 8) }
}
