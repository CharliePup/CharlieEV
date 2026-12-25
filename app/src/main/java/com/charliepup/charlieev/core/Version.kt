package com.charliepup.charlieev.core

object Version {
    /** "v0.3.14" is newer than "0.3.9". Anything that isn't plain numbers is never newer. */
    fun newer(offered: String, have: String): Boolean {
        val a = parts(offered) ?: return false; val b = parts(have) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) { val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 }); if (d != 0) return d > 0 }
        return false
    }
    private fun parts(s: String): List<Int>? = s.trim().removePrefix("v").split('.').map { it.toIntOrNull() ?: return null }
}
