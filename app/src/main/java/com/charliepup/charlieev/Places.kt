package com.charliepup.charlieev

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** The name of the town or neighbourhood the phone is in, to title a drive. Only the name is kept, never the position. */
object Places {
    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") @Suppress("DEPRECATION")
    suspend fun here(c: Context): String? {
        if (!allowed(c)) return null
        return try {
            val lm = c.getSystemService(LocationManager::class.java)
            val p = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { it in lm.allProviders && lm.isProviderEnabled(it) } ?: return null
            val at = withTimeoutOrNull(20_000) { suspendCancellableCoroutine<android.location.Location?> { k -> lm.getCurrentLocation(p, null, { it.run() }) { l -> if (k.isActive) k.resume(l) } } } ?: return null
            Geocoder(c, Locale.getDefault()).getFromLocation(at.latitude, at.longitude, 1)?.firstOrNull()?.let { it.subLocality ?: it.locality ?: it.subAdminArea }
        } catch (_: Exception) { null }
    }
}
