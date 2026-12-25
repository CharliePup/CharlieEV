package com.charliepup.charlieev

import android.content.Context
import android.content.SharedPreferences
import com.charliepup.charlieev.core.Tile
import com.charliepup.charlieev.core.Units

class Prefs(c: Context) {
    val sp: SharedPreferences = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var address: String?
        get() = sp.getString("address", null)
        set(v) = sp.edit().putString("address", v).apply()
    var adapterName: String
        get() = sp.getString("adapterName", null) ?: "Adapter"
        set(v) = sp.edit().putString("adapterName", v).apply()
    var demo: Boolean
        get() = sp.getBoolean("demo", false)
        set(v) = sp.edit().putBoolean("demo", v).apply()
    var metric: Boolean
        get() = sp.getBoolean("metric", false)
        set(v) = sp.edit().putBoolean("metric", v).apply()
    /** Keep listening for the car after the app is closed, so drives are recorded by themselves. */
    var background: Boolean
        get() = sp.getBoolean("background", true)
        set(v) = sp.edit().putBoolean("background", v).apply()
    var phoneTiles: List<Tile>
        get() = Tile.parse(sp.getString("phoneTiles", null), Tile.phoneDefault)
        set(v) = sp.edit().putString("phoneTiles", v.joinToString(",") { it.name }).apply()
    var carTiles: List<Tile>
        get() = Tile.parse(sp.getString("carTiles", null), Tile.carDefault)
        set(v) = sp.edit().putString("carTiles", v.joinToString(",") { it.name }).apply()
    /** The demo car is charging instead of driving. */
    var demoCharging: Boolean
        get() = sp.getBoolean("demoCharging", false)
        set(v) = sp.edit().putBoolean("demoCharging", v).apply()
    /** Title drives by town. Off until the user turns it on. */
    var places: Boolean
        get() = sp.getBoolean("places", false)
        set(v) = sp.edit().putBoolean("places", v).apply()
    var lastConnected: Long
        get() = sp.getLong("lastConnected", 0)
        set(v) = sp.edit().putLong("lastConnected", v).apply()
    fun open(section: String) = sp.getBoolean("open.$section", true)
    fun setOpen(section: String, on: Boolean) = sp.edit().putBoolean("open.$section", on).apply()
    val units get() = Units(metric)
}
