package com.fsgeomock.provider.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.fsgeomock.provider.MainActivity
import com.fsgeomock.provider.R
import com.fsgeomock.provider.location.MockLocationNotEnabledException
import com.fsgeomock.provider.location.MockLocationProvider
import com.fsgeomock.provider.model.MockLocationRepository
import com.fsgeomock.provider.model.ResolvedLocation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MockLocationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var mockProvider: MockLocationProvider
    private var updateJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        mockProvider = MockLocationProvider(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMockingAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val lat = intent.getDoubleExtra(EXTRA_LATITUDE, Double.NaN)
                val lng = intent.getDoubleExtra(EXTRA_LONGITUDE, Double.NaN)
                val resolvedUrl = intent.getStringExtra(EXTRA_RESOLVED_URL).orEmpty()
                val strategy = intent.getStringExtra(EXTRA_STRATEGY).orEmpty()
                val label = intent.getStringExtra(EXTRA_LABEL)

                if (lat.isNaN() || lng.isNaN()) {
                    MockLocationRepository.setError("Invalid coordinates passed to MockLocationService.")
                    stopSelf()
                    return START_NOT_STICKY
                }

                val target = ResolvedLocation(
                    latitude = lat,
                    longitude = lng,
                    resolvedUrl = resolvedUrl,
                    strategy = strategy,
                    label = label
                )
                startMockingLocation(target)
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun startMockingLocation(location: ResolvedLocation) {
        updateJob?.cancel()

        // Enter foreground immediately to satisfy Android's 5-second startForeground contract
        val notification = buildNotification(location)
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)

        try {
            mockProvider.startMocking()
            mockProvider.pushLocation(location.latitude, location.longitude)
            MockLocationRepository.setActive(location)
        } catch (e: MockLocationNotEnabledException) {
            MockLocationRepository.setError(
                message = "Select F's Geo Mock as your Mock location app in Android Developer Options, then try again.",
                mockAppNotSelected = true
            )
            stopMockingAndSelf()
            return
        } catch (e: Exception) {
            MockLocationRepository.setError(
                message = "Failed to initialize mock location provider: ${e.localizedMessage}"
            )
            stopMockingAndSelf()
            return
        }

        // Continuously refresh timestamps every 1,000 ms so apps do not discard stale GPS fixes
        updateJob = serviceScope.launch {
            while (isActive) {
                delay(UPDATE_INTERVAL_MS)
                try {
                    mockProvider.pushLocation(location.latitude, location.longitude)
                    MockLocationRepository.recordUpdate(System.currentTimeMillis())
                } catch (e: MockLocationNotEnabledException) {
                    MockLocationRepository.setError(
                        message = "Mock location permission was revoked in Developer Options.",
                        mockAppNotSelected = true
                    )
                    stopMockingAndSelf()
                    break
                } catch (_: Exception) {
                    // Continue retrying on transient provider errors until stopped
                }
            }
        }
    }

    private fun stopMockingAndSelf() {
        updateJob?.cancel()
        updateJob = null
        mockProvider.stopMocking()
        if (MockLocationRepository.state.value.lastError == null) {
            MockLocationRepository.setStopped()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        updateJob?.cancel()
        mockProvider.stopMocking()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(location: ResolvedLocation): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, MockLocationService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val coordsText = location.formattedCoordinates()
        val contentText = if (!location.label.isNullOrBlank()) {
            "${location.label} • $coordsText"
        } else {
            coordsText
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppPendingIntent)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.notification_action_stop),
                stopPendingIntent
            )
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "fsgeomock_foreground_location"
        private const val NOTIFICATION_ID = 4201
        private const val UPDATE_INTERVAL_MS = 1_000L

        const val ACTION_START = "com.fsgeomock.provider.action.START"
        const val ACTION_STOP = "com.fsgeomock.provider.action.STOP"

        private const val EXTRA_LATITUDE = "extra_latitude"
        private const val EXTRA_LONGITUDE = "extra_longitude"
        private const val EXTRA_RESOLVED_URL = "extra_resolved_url"
        private const val EXTRA_STRATEGY = "extra_strategy"
        private const val EXTRA_LABEL = "extra_label"

        fun start(context: Context, location: ResolvedLocation) {
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LATITUDE, location.latitude)
                putExtra(EXTRA_LONGITUDE, location.longitude)
                putExtra(EXTRA_RESOLVED_URL, location.resolvedUrl)
                putExtra(EXTRA_STRATEGY, location.strategy)
                putExtra(EXTRA_LABEL, location.label)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MockLocationService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
