package com.example.ui.modes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.capabilities.FeatureAccessState
import com.example.domain.capabilities.FeatureGate
import com.example.domain.model.EditingMode
import com.example.domain.model.StudioType
import com.example.ui.components.CapabilityWarningCard
import com.example.ui.components.StudioBadge
import com.example.ui.components.modeAccentColor
import com.example.ui.components.modeIcon
import com.example.ui.components.studioAccentColor
import com.example.ui.components.studioContainerColor
import com.example.ui.components.studioIcon
import com.example.ui.theme.LocalStudioColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModeSelectionScreen(
    state: ModeSelectionUiState,
    onSelectMode: (EditingMode) -> Unit,
    onToggleProxyEditing: (Boolean) -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onClearFeedback: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onNavigateBack() }

    val studioColors = LocalStudioColors.current
    val currentMode = state.settings.editingMode
    val currentAccent = modeAccentColor(currentMode)
    var inspectedStudio by remember { mutableStateOf(StudioType.PHOTO) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 980.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top Bar with Back Navigation & Active Mode Badge
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("mode_screen_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.mode_screen_title),
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = "Cumulative manual control · Offline persisted",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    StudioBadge(
                        text = "ACTIVE: ${currentMode.title.uppercase()}",
                        accentColor = currentAccent,
                        containerColor = currentAccent.copy(alpha = 0.14f),
                    )
                }
            }

            // Explanation & Project Preservation Banner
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
                        Text(
                            text = stringResource(R.string.mode_screen_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = studioColors.unifiedAccent,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "${state.projectCount} existing project(s) & ${state.mediaCount} shared media asset(s) stay safe when switching modes.",
                                style = MaterialTheme.typography.labelMedium,
                                color = studioColors.unifiedAccent,
                            )
                        }
                    }
                }
            }

            // Error Feedback Banner (if preference write failed)
            state.errorMessage?.let { errorMsg ->
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mode_error_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = errorMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onClearFeedback) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }

            // Confirmation Feedback Banner (when mode changes)
            state.confirmationMessage?.let { confirmationMsg ->
                item {
                    Surface(
                        color = currentAccent.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, currentAccent.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mode_confirmation_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = currentAccent,
                            )
                            Text(
                                text = confirmationMsg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onClearFeedback) {
                                Text("OK")
                            }
                        }
                    }
                }
            }

            // Three Cumulative Mode Cards (Responsive: 3 columns on wide displays, stacked on compact)
            item {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val isWideLayout = maxWidth >= 760.dp
                    if (isWideLayout) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            EditingMode.entries.forEach { mode ->
                                ModeTierCard(
                                    mode = mode,
                                    isSelected = mode == currentMode,
                                    onSelect = { onSelectMode(mode) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            EditingMode.entries.forEach { mode ->
                                ModeTierCard(
                                    mode = mode,
                                    isSelected = mode == currentMode,
                                    onSelect = { onSelectMode(mode) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            // Hardware Readiness & Non-Blocking Recommendations
            item {
                val caps = state.capabilities
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Memory,
                                    contentDescription = null,
                                    tint = studioColors.photoAccent,
                                )
                                Column {
                                    Text(
                                        text = caps?.deviceModel ?: "Inspecting Device Hardware...",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        text = if (caps != null) {
                                            "${caps.availableRamMb} / ${caps.totalRamMb} MB RAM · ${caps.cpuCores} cores · OpenGL ES ${caps.openGlEsVersion} · ${caps.performanceTier.label}"
                                        } else {
                                            "Checking RAM, OpenGL ES, storage, and MediaCodec support"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onRefreshDiagnostics,
                                enabled = !state.isRefreshingCapabilities,
                                modifier = Modifier.testTag("mode_refresh_capabilities"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(stringResource(R.string.action_refresh))
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Proxy Editing Headroom Guard",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Recommended alternative on 6GB / entry hardware when exploring Professional or Advanced modes.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.settings.proxyEditingEnabled,
                                onCheckedChange = onToggleProxyEditing,
                                modifier = Modifier.testTag("mode_proxy_switch"),
                            )
                        }
                    }
                }
            }

            val warnings = FeatureGate.evaluateModeCompatibilityWarnings(currentMode, state.capabilities)
            if (warnings.isNotEmpty()) {
                items(warnings, key = { it.id }) { warning ->
                    CapabilityWarningCard(warning = warning)
                }
            }

            // Cumulative Feature-Access Matrix by Studio
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Cumulative Feature Access (${currentMode.title})",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Live output from centralized FeatureGate rules. Creative studio engines launch progressively in Phases 3–8 and are labeled honestly below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(StudioType.PHOTO, StudioType.VIDEO, StudioType.AUDIO).forEach { studio ->
                            val studioUnlockedCount = FeatureGate.toolsForStudio(studio, currentMode).size
                            val studioTotalCount = FeatureGate.accessMatrixForStudio(studio, currentMode).size
                            FilterChip(
                                selected = inspectedStudio == studio,
                                onClick = { inspectedStudio = studio },
                                leadingIcon = {
                                    Icon(
                                        imageVector = studioIcon(studio),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                label = { Text("${studio.shortTag} ($studioUnlockedCount/$studioTotalCount)") },
                                modifier = Modifier.testTag("mode_matrix_chip_${studio.name.lowercase()}"),
                            )
                        }
                    }
                }
            }

            val matrix = FeatureGate.accessMatrixForStudio(inspectedStudio, currentMode)
            items(matrix, key = { it.feature.name }) { access ->
                FeatureMatrixRow(access = access)
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun ModeTierCard(
    mode: EditingMode,
    isSelected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = modeAccentColor(mode)
    val totalCount = FeatureGate.allStudioTools.size
    val unlockedCount = FeatureGate.toolsForStudio(StudioType.UNIFIED, mode).size
    val photoCount = FeatureGate.toolsForStudio(StudioType.PHOTO, mode).size
    val videoCount = FeatureGate.toolsForStudio(StudioType.VIDEO, mode).size
    val audioCount = FeatureGate.toolsForStudio(StudioType.AUDIO, mode).size

    Surface(
        onClick = onSelect,
        modifier = modifier.testTag("mode_card_${mode.name.lowercase()}"),
        shape = MaterialTheme.shapes.large,
        color = if (isSelected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) accent else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = modeIcon(mode),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = mode.title.uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (isSelected) "${mode.title} active" else "Select ${mode.title}",
                    tint = if (isSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isSelected) {
                    StudioBadge(
                        text = "CURRENT MODE",
                        accentColor = accent,
                        containerColor = accent.copy(alpha = 0.18f),
                    )
                }
                StudioBadge(
                    text = "$unlockedCount / $totalCount MODULES",
                    accentColor = accent,
                    containerColor = accent.copy(alpha = 0.12f),
                )
            }

            Text(
                text = mode.subtitle,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                mode.bulletPoints.forEach { bullet ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium,
                            color = accent,
                        )
                        Text(
                            text = bullet,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            Text(
                text = "Cumulative access: Photo ($photoCount) · Video ($videoCount) · Audio ($audioCount)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.weight(1f, fill = false))

            if (isSelected) {
                Surface(
                    color = accent.copy(alpha = 0.18f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Active Mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                        )
                    }
                }
            } else {
                Button(
                    onClick = onSelect,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mode_select_button_${mode.name.lowercase()}"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent.copy(alpha = 0.2f),
                        contentColor = accent,
                    ),
                ) {
                    Text("Switch to ${mode.title}")
                }
            }
        }
    }
}

@Composable
private fun FeatureMatrixRow(access: FeatureAccessState) {
    val studioAccent = studioAccentColor(access.descriptor.studioType)
    val studioContainer = studioContainerColor(access.descriptor.studioType)
    val modeAccent = modeAccentColor(access.descriptor.requiredMode)

    Surface(
        color = if (access.unlockedByMode) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = 1.dp,
            color = if (access.unlockedByMode) {
                modeAccent.copy(alpha = 0.3f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = if (access.unlockedByMode) Icons.Rounded.Schedule else Icons.Rounded.Lock,
                contentDescription = null,
                tint = if (access.unlockedByMode) modeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = access.descriptor.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (access.unlockedByMode) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(1f),
                    )
                    StudioBadge(
                        text = if (access.unlockedByMode) {
                            if (access.implementedInCurrentBuild) "READY" else access.descriptor.targetPhaseLabel.uppercase()
                        } else {
                            "REQUIRES ${access.descriptor.requiredMode.title.uppercase()}"
                        },
                        accentColor = if (access.unlockedByMode) studioAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        containerColor = if (access.unlockedByMode) studioContainer else MaterialTheme.colorScheme.surfaceContainer,
                    )
                }
                Text(
                    text = access.descriptor.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
