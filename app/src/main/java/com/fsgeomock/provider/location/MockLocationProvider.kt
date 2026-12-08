package com.fsgeomock.provider.location

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices

class MockLocationNotEnabledException(
    message: String = "F's Geo Mock is not selected as the Mock location app in Developer Options.",
    cause: Throwable? = null
) : SecurityException(message, cause)

/**
 * Injects mock GPS coordinates via Android's LocationManager test provider API
 * (addTestProvider / setTestProviderLocation) and mirrors fixes into Google Play
 * Services FusedLocationProviderClient so apps using either API receive updates.
 */
class MockLocationProvider(private val context: Context) {

    private val locationManager: LocationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    private val managedProviders = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER
    )

    private var providersInitialized = false

    /**
     * Checks AppOps to determine if the user has selected this app under
     * Developer Options -> Select mock location app.
     */
    fun isMockLocationAppSelected(): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appOps.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_MOCK_LOCATION,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    @Throws(MockLocationNotEnabledException::class)
    fun startMocking() {
        try {
            for (provider in managedProviders) {
                registerTestProvider(provider)
            }
            // Also enable FusedLocationProvider mock mode when Google Play Services is available
            runCatching { fusedClient.setMockMode(true) }
            providersInitialized = true
        } catch (se: SecurityException) {
            throw MockLocationNotEnabledException(cause = se)
        }
    }

    @SuppressLint("MissingPermission")
    @Throws(MockLocationNotEnabledException::class)
    fun pushLocation(latitude: Double, longitude: Double, altitudeMeters: Double = 15.0) {
        if (!providersInitialized) {
            startMocking()
        }

        try {
            for (provider in managedProviders) {
                val mockLocation = buildMockLocation(
                    provider = provider,
                    latitude = latitude,
                    longitude = longitude,
                    altitudeMeters = altitudeMeters
                )
                locationManager.setTestProviderLocation(provider, mockLocation)
            }

            val fusedLocation = buildMockLocation(
                provider = LocationManager.GPS_PROVIDER,
                latitude = latitude,
                longitude = longitude,
                altitudeMeters = altitudeMeters
            )
            runCatching { fusedClient.setMockLocation(fusedLocation) }
        } catch (se: SecurityException) {
            providersInitialized = false
            throw MockLocationNotEnabledException(cause = se)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopMocking() {
        for (provider in managedProviders) {
            runCatching { locationManager.setTestProviderEnabled(provider, false) }
            runCatching { locationManager.removeTestProvider(provider) }
        }
        runCatching { fusedClient.setMockMode(false) }
        providersInitialized = false
    }

    private fun registerTestProvider(providerName: String) {
        // Remove any stale test provider before re-registering
        runCatching { locationManager.removeTestProvider(providerName) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            locationManager.addTestProvider(
                providerName,
                /* requiresNetwork = */ providerName == LocationManager.NETWORK_PROVIDER,
                /* requiresSatellite = */ providerName == LocationManager.GPS_PROVIDER,
                /* requiresCell = */ false,
                /* hasMonetaryCost = */ false,
                /* supportsAltitude = */ true,
                /* supportsSpeed = */ true,
                /* supportsBearing = */ true,
                ProviderProperties.POWER_USAGE_LOW,
                ProviderProperties.ACCURACY_FINE
            )
        } else {
            @Suppress("DEPRECATION")
            locationManager.addTestProvider(
                providerName,
                /* requiresNetwork = */ providerName == LocationManager.NETWORK_PROVIDER,
                /* requiresSatellite = */ providerName == LocationManager.GPS_PROVIDER,
                /* requiresCell = */ false,
                /* hasMonetaryCost = */ false,
                /* supportsAltitude = */ true,
                /* supportsSpeed = */ true,
                /* supportsBearing = */ true,
                Criteria.POWER_LOW,
                Criteria.ACCURACY_FINE
            )
        }

        locationManager.setTestProviderEnabled(providerName, true)
    }

    private fun buildMockLocation(
        provider: String,
        latitude: Double,
        longitude: Double,
        altitudeMeters: Double
    ): Location {
        return Location(provider).apply {
            this.latitude = latitude
            this.longitude = longitude
            this.altitude = altitudeMeters
            this.accuracy = 3.0f
            this.bearing = 0f
            this.speed = 0f
            this.time = System.currentTimeMillis()
            this.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                this.verticalAccuracyMeters = 2.0f
                this.speedAccuracyMetersPerSecond = 0.1f
                this.bearingAccuracyDegrees = 1.0f
            }
        }
    }
}
