package com.fsgeomock.provider.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class ResolvedLocation(
    val latitude: Double,
    val longitude: Double,
    val resolvedUrl: String,
    val strategy: String,
    val label: String? = null
) {
    fun formattedCoordinates(): String =
        String.format(Locale.US, "%.6f, %.6f", latitude, longitude)
}

sealed interface ResolveResult {
    data class Success(val location: ResolvedLocation) : ResolveResult
    data class Error(val message: String, val details: String? = null) : ResolveResult
}

data class MockServiceState(
    val isActive: Boolean = false,
    val activeLocation: ResolvedLocation? = null,
    val updatesPushed: Long = 0L,
    val lastUpdatedEpochMs: Long = 0L,
    val lastError: String? = null,
    val mockAppNotSelected: Boolean = false
)

/**
 * Process-scoped state holder allowing MockLocationService and MainActivity
 * to observe active coordinates, update counts, and error states reactively.
 */
object MockLocationRepository {
    private val _state = MutableStateFlow(MockServiceState())
    val state: StateFlow<MockServiceState> = _state.asStateFlow()

    fun setActive(location: ResolvedLocation) {
        _state.value = MockServiceState(
            isActive = true,
            activeLocation = location,
            updatesPushed = 1L,
            lastUpdatedEpochMs = System.currentTimeMillis(),
            lastError = null,
            mockAppNotSelected = false
        )
    }

    fun recordUpdate(timestampMs: Long) {
        val current = _state.value
        if (current.isActive) {
            _state.value = current.copy(
                updatesPushed = current.updatesPushed + 1L,
                lastUpdatedEpochMs = timestampMs
            )
        }
    }

    fun setStopped() {
        _state.value = MockServiceState(isActive = false)
    }

    fun setError(message: String, mockAppNotSelected: Boolean = false) {
        _state.value = MockServiceState(
            isActive = false,
            lastError = message,
            mockAppNotSelected = mockAppNotSelected
        )
    }

    fun clearError() {
        _state.value = _state.value.copy(lastError = null, mockAppNotSelected = false)
    }
}
