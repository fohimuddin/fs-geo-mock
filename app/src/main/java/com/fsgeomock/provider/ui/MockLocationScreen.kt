package com.fsgeomock.provider.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fsgeomock.provider.model.MockServiceState
import com.fsgeomock.provider.model.ResolvedLocation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MockLocationScreen(
    inputText: String,
    onInputChange: (String) -> Unit,
    isResolving: Boolean,
    resolveError: String?,
    resolvedLocation: ResolvedLocation?,
    serviceState: MockServiceState,
    hasLocationPermission: Boolean,
    isMockAppSelected: Boolean,
    onResolveClick: () -> Unit,
    onStartClick: () -> Unit,
    onStopClick: () -> Unit,
    onRequestPermissionsClick: () -> Unit,
    onOpenDeveloperOptionsClick: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val scrollState = rememberScrollState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "F's Geo Mock",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Live Mock Provider Status Card
            StatusCard(serviceState = serviceState)

            // 2. Google Maps Link Input & Resolver
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Google Maps Link",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Paste a link from Google Maps or share a place directly to F's Geo Mock.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = onInputChange,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("https://maps.app.goo.gl/...") },
                        singleLine = false,
                        maxLines = 3,
                        trailingIcon = {
                            if (inputText.isNotEmpty()) {
                                IconButton(onClick = { onInputChange("") }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Clear link")
                                }
                            } else {
                                IconButton(onClick = {
                                    clipboard.getText()?.text?.let(onInputChange)
                                }) {
                                    Icon(Icons.Outlined.ContentPaste, contentDescription = "Paste link")
                                }
                            }
                        }
                    )

                    Button(
                        onClick = onResolveClick,
                        enabled = !isResolving && inputText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isResolving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.size(8.dp))
                            Text("Resolving Link...")
                        } else {
                            Text("Resolve Coordinates")
                        }
                    }

                    if (!resolveError.isNullOrBlank()) {
                        Text(
                            text = resolveError,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // 3. Resolved Coordinates & Start / Stop Controls
            if (resolvedLocation != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = resolvedLocation.label ?: "Resolved Coordinates",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Text(
                            text = resolvedLocation.formattedCoordinates(),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold
                        )

                        Text(
                            text = "Matched via: ${resolvedLocation.strategy}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        HorizontalDivider()

                        if (serviceState.isActive) {
                            Button(
                                onClick = onStopClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text("Stop Mock Location")
                            }
                        } else {
                            Button(
                                onClick = onStartClick,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text("Start Mock Location")
                            }
                        }
                    }
                }
            }

            // 4. Service Error Banner (e.g., SecurityException when mock app not selected)
            if (!serviceState.lastError.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF2F2)),
                    border = BorderStroke(1.dp, Color(0xFFFECACA))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Mock Provider Error",
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = serviceState.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF7F1D1D)
                        )
                        if (serviceState.mockAppNotSelected) {
                            OutlinedButton(onClick = onOpenDeveloperOptionsClick) {
                                Icon(Icons.Outlined.Settings, contentDescription = null)
                                Spacer(Modifier.size(6.dp))
                                Text("Open Developer Options")
                            }
                        }
                    }
                }
            }

            // 5. On-Screen Developer Options & Permissions Setup Guide
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Developer Options Setup Guide",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        text = "1. Open Android Settings -> About phone and tap Build number 7 times to unlock Developer options.\n" +
                            "2. Go to Settings -> System -> Developer options -> Select mock location app.\n" +
                            "3. Choose F's Geo Mock from the list and return to this screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!hasLocationPermission) {
                            OutlinedButton(
                                onClick = onRequestPermissionsClick,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Grant Permissions")
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenDeveloperOptionsClick,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isMockAppSelected) "Dev Options (Ready)" else "Open Dev Options")
                        }
                    }
                }
            }

            // 6. Brief Legal & Policy Notice
            Text(
                text = "Development & QA Notice: Mock locations are intended exclusively for software development and testing. Do not use mock locations to deceive third-party apps, games, or location-verified services.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun StatusCard(serviceState: MockServiceState) {
    val statusTitle = if (serviceState.isActive) "Active" else "Inactive"
    val statusColor = if (serviceState.isActive) Color(0xFF15803D) else Color(0xFF475569)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Provider Status",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = statusTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
            }

            if (serviceState.isActive && serviceState.activeLocation != null) {
                Text(
                    text = serviceState.activeLocation.formattedCoordinates(),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Foreground service active • ${serviceState.updatesPushed} fixes pushed",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "No mock location is currently being broadcast.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
