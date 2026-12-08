package com.fsgeomock.provider

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.fsgeomock.provider.location.LocationPermissionHelper
import com.fsgeomock.provider.location.MockLocationProvider
import com.fsgeomock.provider.model.MockLocationRepository
import com.fsgeomock.provider.model.ResolveResult
import com.fsgeomock.provider.model.ResolvedLocation
import com.fsgeomock.provider.resolver.MapsLinkResolver
import com.fsgeomock.provider.service.MockLocationService
import com.fsgeomock.provider.ui.MockLocationScreen
import com.fsgeomock.provider.ui.theme.FsGeoMockTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val linkResolver = MapsLinkResolver()
    private lateinit var mockProvider: MockLocationProvider

    private var inputText by mutableStateOf("")
    private var isResolving by mutableStateOf(false)
    private var resolveError by mutableStateOf<String?>(null)
    private var resolvedLocation by mutableStateOf<ResolvedLocation?>(null)
    private var hasLocationPermission by mutableStateOf(false)
    private var isMockAppSelected by mutableStateOf(false)
    private var pendingStartAfterPermission = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshSystemPreconditions()
        if (pendingStartAfterPermission && hasLocationPermission) {
            pendingStartAfterPermission = false
            startMockServiceIfReady()
        } else {
            pendingStartAfterPermission = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mockProvider = MockLocationProvider(applicationContext)
        refreshSystemPreconditions()
        handleIncomingShareIntent(intent)

        setContent {
            FsGeoMockTheme {
                val serviceState by MockLocationRepository.state.collectAsStateWithLifecycle()

                MockLocationScreen(
                    inputText = inputText,
                    onInputChange = {
                        inputText = it
                        resolveError = null
                    },
                    isResolving = isResolving,
                    resolveError = resolveError,
                    resolvedLocation = resolvedLocation,
                    serviceState = serviceState,
                    hasLocationPermission = hasLocationPermission,
                    isMockAppSelected = isMockAppSelected,
                    onResolveClick = { resolveCurrentInput() },
                    onStartClick = { handleStartRequested() },
                    onStopClick = { MockLocationService.stop(this) },
                    onRequestPermissionsClick = { requestRuntimePermissions() },
                    onOpenDeveloperOptionsClick = {
                        LocationPermissionHelper.openDeveloperOptions(this)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSystemPreconditions()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                inputText = sharedText
                resolveCurrentInput()
            }
        }
    }

    private fun resolveCurrentInput() {
        val query = inputText.trim()
        if (query.isEmpty()) {
            resolveError = "Paste a Google Maps link before resolving."
            return
        }

        isResolving = true
        resolveError = null
        MockLocationRepository.clearError()

        lifecycleScope.launch {
            when (val result = linkResolver.resolve(query)) {
                is ResolveResult.Success -> {
                    resolvedLocation = result.location
                    resolveError = null
                }
                is ResolveResult.Error -> {
                    resolvedLocation = null
                    resolveError = listOfNotNull(result.message, result.details).joinToString(" ")
                }
            }
            isResolving = false
        }
    }

    private fun handleStartRequested() {
        refreshSystemPreconditions()
        if (!hasLocationPermission) {
            pendingStartAfterPermission = true
            requestRuntimePermissions()
            return
        }
        startMockServiceIfReady()
    }

    private fun startMockServiceIfReady() {
        val target = resolvedLocation ?: return
        if (!mockProvider.isMockLocationAppSelected()) {
            MockLocationRepository.setError(
                message = "F's Geo Mock is not selected as the Mock location app. Open Developer Options -> Select mock location app -> F's Geo Mock.",
                mockAppNotSelected = true
            )
            return
        }
        MockLocationRepository.clearError()
        MockLocationService.start(this, target)
    }

    private fun requestRuntimePermissions() {
        permissionLauncher.launch(LocationPermissionHelper.requiredRuntimePermissions())
    }

    private fun refreshSystemPreconditions() {
        hasLocationPermission = LocationPermissionHelper.hasFineLocationPermission(this)
        isMockAppSelected = mockProvider.isMockLocationAppSelected()
    }
}
