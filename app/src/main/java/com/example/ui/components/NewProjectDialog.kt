package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.CapabilityWarning
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.PerformanceTier
import com.example.domain.model.StudioType
import com.example.domain.model.WarningSeverity

private data class ResolutionPreset(
    val label: String,
    val width: Int,
    val height: Int,
)

private val resolutionPresets = listOf(
    ResolutionPreset("720p HD", 1280, 720),
    ResolutionPreset("1080p FHD", 1920, 1080),
    ResolutionPreset("4K UHD", 3840, 2160),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewProjectDialog(
    initialStudio: StudioType = StudioType.VIDEO,
    capabilities: DeviceCapabilities?,
    defaultProxyEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (
        name: String,
        studioType: StudioType,
        width: Int,
        height: Int,
        fps: Int,
        useProxy: Boolean,
    ) -> Unit,
) {
    var projectName by remember { mutableStateOf("") }
    var selectedStudio by remember { mutableStateOf(initialStudio) }
    var selectedResolution by remember {
        mutableStateOf(
            if (capabilities?.performanceTier == PerformanceTier.ENTRY) {
                resolutionPresets[0]
            } else {
                resolutionPresets[1]
            }
        )
    }
    var selectedFps by remember { mutableIntStateOf(30) }
    var useProxy by remember { mutableStateOf(defaultProxyEnabled) }

    val show4kWarning = selectedResolution.width >= 3840 &&
        capabilities?.performanceTier != PerformanceTier.HIGH &&
        selectedStudio != StudioType.AUDIO

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.action_new_project),
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = projectName,
                    onValueChange = { projectName = it },
                    label = { Text("Project Name") },
                    placeholder = { Text("Untitled ${selectedStudio.label}") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_project_name_input"),
                )

                Text(
                    text = "Target Studio",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioType.entries.forEach { studio ->
                        val selected = studio == selectedStudio
                        FilterChip(
                            selected = selected,
                            onClick = { selectedStudio = studio },
                            modifier = Modifier.testTag("studio_chip_${studio.name.lowercase()}"),
                            leadingIcon = {
                                Icon(
                                    imageVector = studioIcon(studio),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(studio.shortTag) },
                        )
                    }
                }

                if (selectedStudio != StudioType.AUDIO) {
                    Text(
                        text = "Canvas / Export Resolution",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        resolutionPresets.forEach { preset ->
                            FilterChip(
                                selected = selectedResolution == preset,
                                onClick = { selectedResolution = preset },
                                label = { Text(preset.label) },
                            )
                        }
                    }
                }

                if (selectedStudio == StudioType.VIDEO || selectedStudio == StudioType.UNIFIED) {
                    Text(
                        text = "Frame Rate",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(24, 30, 60).forEach { fps ->
                            FilterChip(
                                selected = selectedFps == fps,
                                onClick = { selectedFps = fps },
                                label = { Text("${fps}fps") },
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Proxy Editing",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Use lower-res preview media during timeline work.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = useProxy,
                                onCheckedChange = { useProxy = it },
                            )
                        }
                    }
                }

                if (show4kWarning) {
                    CapabilityWarningCard(
                        warning = CapabilityWarning(
                            id = "4k_advisory",
                            title = "4K Headroom Advisory",
                            message = "This device targets ${capabilities?.recommendedMaxExportHeight ?: 1080}p reliably. Enable Proxy Editing if working with 4K sources.",
                            severity = WarningSeverity.CAUTION,
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalName = projectName.ifBlank { "${selectedStudio.label} Project" }
                    onConfirm(
                        finalName,
                        selectedStudio,
                        selectedResolution.width,
                        selectedResolution.height,
                        selectedFps,
                        useProxy,
                    )
                },
                modifier = Modifier.testTag("create_project_confirm_button"),
            ) {
                Text(stringResource(R.string.action_create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
