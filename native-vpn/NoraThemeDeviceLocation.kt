package com.v2ray.ang.ui.main

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** One bounded, coarse, foreground-only platform request. No client network or persistence. */
internal class NoraThemeDeviceLocation(private val context: Context) {
    fun allowed(): Boolean = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // Check again inside the guarded single-provider operation.
    @Suppress("DEPRECATION")
    suspend fun acquire(): NoraThemeForegroundFix? {
        if (!allowed()) return null
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = LocationManager.NETWORK_PROVIDER
        if (!manager.isProviderEnabled(provider)) return null
        val location = suspendCancellableCoroutine<Location?> { continuation ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val cancel = CancellationSignal()
                continuation.invokeOnCancellation { cancel.cancel() }
                manager.getCurrentLocation(provider, cancel, context.mainExecutor) { value ->
                    if (continuation.isActive) continuation.resume(value)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (continuation.isActive) continuation.resume(location)
                    }
                    override fun onProviderDisabled(provider: String) {
                        removeListener(manager, this)
                        if (continuation.isActive) continuation.resume(null)
                    }
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                }
                // The operation is launched on the UI looper and uses a single bounded listener.
                manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                continuation.invokeOnCancellation { removeListener(manager, listener) }
            }
        } ?: return null
        if (!location.hasAccuracy() || !allowed()) return null
        return NoraThemeForegroundFix(
            location.latitude, location.longitude, location.accuracy.toDouble(),
            location.elapsedRealtimeNanos / 1_000_000L
        )
    }

    private fun removeListener(manager: LocationManager, listener: LocationListener) {
        try {
            manager.removeUpdates(listener)
        } catch (_: SecurityException) {
            // The grant was already revoked; there is no authorized active listener.
        }
    }
}
