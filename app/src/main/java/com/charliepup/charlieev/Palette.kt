package com.charliepup.charlieev

/** One set of colours for the phone and the car. Built around the car's own steel blue. */
class Palette(val ground: Int, val line: Int, val ink: Int, val muted: Int, val steel: Int, val off: Int, val regen: Int, val draw: Int, val alert: Int) {
    companion object {
        val night = Palette(0xFF14212D.toInt(), 0xFF2E4356.toInt(), 0xFFEDF3F7.toInt(), 0xFFA5B8C7.toInt(), 0xFF8FB8D8.toInt(), 0xFF26394A.toInt(), 0xFF76D3AD.toInt(), 0xFFF3B95F.toInt(), 0xFFFF8571.toInt())
        val day = Palette(0xFFE6EDF2.toInt(), 0xFFBCCBD7.toInt(), 0xFF14222E.toInt(), 0xFF4A6072.toInt(), 0xFF2F6D9B.toInt(), 0xFFCBD8E1.toInt(), 0xFF0F7A56.toInt(), 0xFF995A00.toInt(), 0xFFBC2F1B.toInt())
    }
}
