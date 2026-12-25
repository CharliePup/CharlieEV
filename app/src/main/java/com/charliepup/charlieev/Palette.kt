package com.charliepup.charlieev

/** One set of colours for the phone and the car. The accent is a lit-up version of the car's own Lucid Blue. */
class Palette(val dark: Boolean, val ground: Int, val glow: Int, val card: Int, val inner: Int, val line: Int, val ink: Int, val muted: Int, val steel: Int, val off: Int,
              val regen: Int, val draw: Int, val alert: Int, val cool: Int, /** Text on top of a coloured block. */ val on: Int) {
    companion object {
        val night = Palette(true, 0xFF0A0F17.toInt(), 0xFF16293B.toInt(), 0xFF141C28.toInt(), 0xFF1D2836.toInt(), 0xFF2A3646.toInt(), 0xFFF1F5FA.toInt(), 0xFF9CAABC.toInt(), 0xFF5CB6F0.toInt(), 0xFF243040.toInt(),
            0xFF45D39E.toInt(), 0xFFFFC24A.toInt(), 0xFFFF7468.toInt(), 0xFF8CA8FF.toInt(), 0xFF0A1420.toInt())
        val day = Palette(false, 0xFFE8EEF4.toInt(), 0xFFD3E2EE.toInt(), 0xFFFFFFFF.toInt(), 0xFFEEF3F7.toInt(), 0xFFD3DDE6.toInt(), 0xFF0F1B28.toInt(), 0xFF526377.toInt(), 0xFF1B74B4.toInt(), 0xFFD5DEE7.toInt(),
            0xFF0E7F57.toInt(), 0xFF9A5B00.toInt(), 0xFFC0311F.toInt(), 0xFF3B5BC4.toInt(), 0xFFFFFFFF.toInt())
    }
    fun mix(a: Int, b: Int, t: Float): Int { fun c(s: Int) = ((a ushr s and 255) * (1 - t) + (b ushr s and 255) * t).toInt() shl s
    return (255 shl 24) or c(16) or c(8) or c(0) }
    /** A quiet tint of a colour on a card. */
    fun tint(c: Int) = mix(card, c, 0.2f)
}
