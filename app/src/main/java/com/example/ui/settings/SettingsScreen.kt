package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.capabilities.FeatureGate
import com.example.domain.model.CodecSupport
import com.example.domain.model.EditingMode
import com.example.ui.components.CapabilityWarningCard
import com.example.ui.components.StudioBadge
import com.example.ui.components.formatFileSize
import com.example.ui.components.modeAccentColor
import com.example.ui.components.modeIcon
import com.example.ui.theme.LocalStudioColors

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onSelectMode: (EditingMode) -> Unit,
    onOpenModeSelection: () -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onToggleProxyEditing: (Boolean) -> Unit,
    onToggleAutosave: (Boolean) -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onClearCache: () -> Unit,
    onClearStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    val currentMode = state.settings.editingMode

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 860.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text(
                    text = "Settings & Device Diagnostics",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "Manual editing mode control, workspace performance guards, and live Android hardware inspection.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.statusMessage?.let { msg ->
                item {
                    Surface(
                        color = studioColors.unifiedContainer,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, studioColors.unifiedAccent.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onClearStatus) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }

            // Cumulative Editing Mode Selector
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Editing Mode (Cumulative)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    OutlinedButton(
                        onClick = onOpenModeSelection,
                        modifier = Modifier.testTag("settings_open_mode_screen_button"),
                    ) {
                        Text(stringResource(R.string.action_explore_modes))
                    }
                }
            }

            items(EditingMode.entries, key = { it.name }) { mode ->
                val selected = mode == currentMode
                val accent = modeAccentColor(mode)
                val toolCount = FeatureGate.allStudioTools.count { mode.includes(it.requiredMode) }
                Surface(
                    onClick = { onSelectMode(mode) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_mode_${mode.name.lowercase()}"),
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        if (selected) 1.5.dp else 1.dp,
                        if (selected) accent else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = modeIcon(mode),
                            contentDescription = null,
                            tint = accent,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = mode.title,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                StudioBadge(
                                    text = "$toolCount MODULES",
                                    accentColor = accent,
                                    containerColor = accent.copy(alpha = 0.12f),
                                )
                            }
                            Text(
                                text = mode.bulletPoints.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = if (selected) "${mode.title} active" else "Select ${mode.title}",
                            tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val warnings = FeatureGate.evaluateModeCompatibilityWarnings(currentMode, state.capabilities)
            if (warnings.isNotEmpty()) {
                items(warnings, key = { it.id }) { warning ->
                    CapabilityWarningCard(warning = warning)
                }
            }

            // Workspace Preferences
            item {
                Text(
                    text = "Workspace & Performance",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                        SettingSwitchRow(
                            title = "Dark Studio Interface",
                            subtitle = "Obsidian dark theme optimized for color grading accuracy.",
                            checked = state.settings.darkThemeEnabled,
                            onCheckedChange = onToggleDarkTheme,
                            testTag = "switch_dark_theme",
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingSwitchRow(
                            title = "Default Proxy Editing",
                            subtitle = "Downscale timeline previews to conserve RAM on 6GB devices.",
                            checked = state.settings.proxyEditingEnabled,
                            onCheckedChange = onToggleProxyEditing,
                            testTag = "switch_proxy_editing",
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingSwitchRow(
                            title = "Automatic Project Autosave",
                            subtitle = "Save versioned manifest snapshots locally during workspace changes.",
                            checked = state.settings.autosaveEnabled,
                            onCheckedChange = onToggleAutosave,
                            testTag = "switch_autosave",
                        )
                    }
                }
            }

            // Device Capability Diagnostics
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Hardware Capability Profile",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    OutlinedButton(
                        onClick = onRefreshDiagnostics,
                        enabled = !state.isRefreshing,
                        modifier = Modifier.testTag("refresh_capabilities_button"),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.action_refresh))
                    }
                }
            }

            state.capabilities?.let { caps ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = caps.deviceModel,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                StudioBadge(
                                    text = caps.performanceTier.label.uppercase(),
                                    accentColor = studioColors.photoAccent,
                                    containerColor = studioColors.photoContainer,
                                )
                            }
                            Text(
                                text = caps.performanceTier.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            DiagnosticRow("OS & Board", "${caps.androidVersionLabel} · ${caps.hardwareBoard}")
                            DiagnosticRow("Memory (Avail / Total)", "${caps.availableRamMb} MB / ${caps.totalRamMb} MB")
                            DiagnosticRow("CPU & ABI", "${caps.cpuCores} cores · ${caps.supportedAbis.firstOrNull() ?: "unknown"}")
                            DiagnosticRow("OpenGL ES", caps.openGlEsVersion)
                            DiagnosticRow("Internal Storage Free", "${caps.availableStorageMb} MB / ${caps.totalStorageMb} MB")
                            DiagnosticRow(
                                "Recommended Target",
                                "${caps.recommendedMaxExportWidth}x${caps.recommendedMaxExportHeight} @ ${caps.recommendedMaxFps}fps (Preview ${(caps.recommendedPreviewScale * 100).toInt()}%)",
                            )
                        }
                    }
                }

                item {
                    Text(
                        text = "MediaCodec Hardware Acceleration",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                items(caps.codecSupportList, key = { it.mimeType }) { codec ->
                    CodecRow(codec = codec)
                }
            }

            // Local Storage & Cache Management
            item {
                Text(
                    text = "Local Storage & Cache",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DiagnosticRow("Project Manifests", formatFileSize(state.storageStats.projectFilesBytes))
                        DiagnosticRow("Proxy & Cache", formatFileSize(state.storageStats.proxyAndCacheBytes))
                        DiagnosticRow("Total Studio Footprint", formatFileSize(state.storageStats.totalManagedBytes))
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onClearCache,
                            modifier = Modifier.testTag("clear_cache_button"),
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.action_clear_cache))
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun CodecRow(codec: CodecSupport) {
    val studioColors = LocalStudioColors.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = codec.displayName, style = MaterialTheme.typography.titleSmall)
                val capText = if (codec.maxWidth > 0) {
                    "${codec.mimeType} · up to ${codec.maxWidth}x${codec.maxHeight} @ ${codec.maxFrameRate}fps"
                } else {
                    codec.mimeType
                }
                Text(
                    text = capText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioBadge(
                    text = if (codec.hasHardwareDecoder) "HW DEC" else "SW DEC",
                    accentColor = if (codec.hasHardwareDecoder) studioColors.unifiedAccent else studioColors.mutedText,
                    containerColor = if (codec.hasHardwareDecoder) studioColors.unifiedContainer else MaterialTheme.colorScheme.surfaceContainer,
                )
                StudioBadge(
                    text = if (codec.hasHardwareEncoder) "HW ENC" else "SW ENC",
                    accentColor = if (codec.hasHardwareEncoder) studioColors.photoAccent else studioColors.mutedText,
                    containerColor = if (codec.hasHardwareEncoder) studioColors.photoContainer else MaterialTheme.colorScheme.surfaceContainer,
                )
            }
        }
    }
}
