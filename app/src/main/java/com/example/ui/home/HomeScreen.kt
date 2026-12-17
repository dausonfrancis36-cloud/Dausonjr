package com.example.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.capabilities.FeatureGate
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import com.example.ui.components.DausonBrandHeader
import com.example.ui.components.ModeSelectorSheet
import com.example.ui.components.NewProjectDialog
import com.example.ui.components.StudioBadge
import com.example.ui.components.formatTimestamp
import com.example.ui.components.modeAccentColor
import com.example.ui.components.modeIcon
import com.example.ui.components.studioAccentColor
import com.example.ui.components.studioContainerColor
import com.example.ui.components.studioIcon
import com.example.ui.theme.LocalStudioColors

@Composable
fun HomeScreen(
    state: HomeUiState,
    onOpenStudio: (StudioType, String?) -> Unit,
    onOpenProjects: () -> Unit,
    onOpenMediaLibrary: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModeSelection: () -> Unit,
    onSelectMode: (com.example.domain.model.EditingMode) -> Unit,
    onCreateProject: (
        name: String,
        studioType: StudioType,
        width: Int,
        height: Int,
        fps: Int,
        useProxy: Boolean,
    ) -> Unit,
    onRenameProject: (String, String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onClearStatus: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showModeSheet by remember { mutableStateOf(false) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var projectToRename by remember { mutableStateOf<StudioProject?>(null) }
    var projectToDelete by remember { mutableStateOf<StudioProject?>(null) }

    val studioColors = LocalStudioColors.current
    val currentMode = state.settings.editingMode
    val modeAccent = modeAccentColor(currentMode)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 820.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Brand + Mode Selector Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DausonBrandHeader()
                    Surface(
                        onClick = { showModeSheet = true },
                        modifier = Modifier.testTag("home_mode_selector"),
                        shape = MaterialTheme.shapes.small,
                        color = modeAccent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, modeAccent.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = modeIcon(currentMode),
                                contentDescription = stringResource(R.string.cd_mode_selector),
                                tint = modeAccent,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = currentMode.title.uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = modeAccent,
                            )
                        }
                    }
                }
            }

            state.statusMessage?.let { msg ->
                item {
                    Surface(
                        color = modeAccent.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, modeAccent.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_status_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onClearStatus) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }

            // Hero Workstation Banner
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_studio_hero_1797507188099),
                        contentDescription = stringResource(R.string.cd_hero_banner),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .matchParentSize(),
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0xD80B0D12),
                                        Color(0xBB0B0D12),
                                        Color(0xF00B0D12),
                                    )
                                )
                            ),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StudioBadge(
                                text = "OFFLINE SUITE · V1",
                                accentColor = studioColors.unifiedAccent,
                                containerColor = studioColors.unifiedContainer,
                            )
                            StudioBadge(
                                text = "${state.mediaCount} SHARED ASSETS",
                                accentColor = studioColors.photoAccent,
                                containerColor = studioColors.photoContainer,
                            )
                        }
                        Text(
                            text = "Precision Creative Suite",
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White,
                        )
                        Text(
                            text = "Unified Photo, Video, and Audio project workspace built for offline reliability and hardware-aware 1080p performance.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFCBD5E1),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = { showNewProjectDialog = true },
                                modifier = Modifier.testTag("new_project_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(stringResource(R.string.action_new_project))
                            }
                            FilledTonalButton(
                                onClick = onOpenMediaLibrary,
                                modifier = Modifier.testTag("home_library_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PermMedia,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(stringResource(R.string.nav_library))
                            }
                        }
                    }
                }
            }

            // Editing Mode Overview Strip (Direct link to dedicated Mode Selection Screen)
            item {
                val unlockedModules = FeatureGate.toolsForStudio(StudioType.UNIFIED, currentMode).size
                val totalModules = FeatureGate.allStudioTools.size
                Surface(
                    onClick = onOpenModeSelection,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_open_mode_screen_card"),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, modeAccent.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = modeIcon(currentMode),
                            contentDescription = null,
                            tint = modeAccent,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "${currentMode.title} Mode Active",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                StudioBadge(
                                    text = "$unlockedModules/$totalModules MODULES",
                                    accentColor = modeAccent,
                                    containerColor = modeAccent.copy(alpha = 0.12f),
                                )
                            }
                            Text(
                                text = "${currentMode.subtitle} · Tap to compare & switch modes manually",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = stringResource(R.string.action_explore_modes),
                            tint = modeAccent,
                        )
                    }
                }
            }

            // Three Integrated Studios
            item {
                Text(
                    text = stringResource(R.string.section_creative_studios),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(StudioType.PHOTO, StudioType.VIDEO, StudioType.AUDIO).forEach { studio ->
                        val accent = studioAccentColor(studio)
                        val container = studioContainerColor(studio)
                        val toolCount = FeatureGate.toolsForStudio(studio, currentMode).size
                        Surface(
                            onClick = { onOpenStudio(studio, null) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("launch_studio_${studio.name.lowercase()}"),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Surface(
                                    color = container,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.size(46.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = studioIcon(studio),
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = studio.label,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        StudioBadge(
                                            text = "$toolCount ${currentMode.title.uppercase()} TOOLS",
                                            accentColor = accent,
                                            containerColor = container,
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = studio.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Device Capability Strip
            item {
                val caps = state.capabilities
                Surface(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("device_readiness_card"),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = studioColors.photoAccent,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = caps?.deviceModel ?: "Inspecting Device Hardware...",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (caps != null) {
                                    "${caps.totalRamMb} MB RAM · ${caps.cpuCores} Cores · Target ${caps.recommendedMaxExportHeight}p · ${caps.performanceTier.label}"
                                } else {
                                    "Evaluating MediaCodec encoders and memory headroom"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.nav_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Recent Projects Section Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.section_recent_projects),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    TextButton(
                        onClick = onOpenProjects,
                        modifier = Modifier.testTag("home_view_all_projects"),
                    ) {
                        Text("${state.projects.size} · View All")
                    }
                }
            }

            if (state.projects.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = studioColors.photoAccent,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = stringResource(R.string.empty_projects_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = stringResource(R.string.empty_projects_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            FilledTonalButton(onClick = { showNewProjectDialog = true }) {
                                Text(stringResource(R.string.action_new_project))
                            }
                        }
                    }
                }
            } else {
                items(state.projects, key = { it.id }) { project ->
                    RecentProjectCard(
                        project = project,
                        onOpen = { onOpenStudio(project.studioType, project.id) },
                        onRename = { projectToRename = project },
                        onDelete = { projectToDelete = project },
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showModeSheet) {
        ModeSelectorSheet(
            currentMode = currentMode,
            capabilities = state.capabilities,
            onSelectMode = onSelectMode,
            onDismiss = { showModeSheet = false },
            onOpenModeScreen = onOpenModeSelection,
        )
    }

    if (showNewProjectDialog) {
        NewProjectDialog(
            capabilities = state.capabilities,
            defaultProxyEnabled = state.settings.proxyEditingEnabled,
            onDismiss = { showNewProjectDialog = false },
            onConfirm = { name, studioType, width, height, fps, useProxy ->
                showNewProjectDialog = false
                onCreateProject(name, studioType, width, height, fps, useProxy)
            },
        )
    }

    projectToRename?.let { target ->
        RenameProjectDialog(
            initialName = target.name,
            onDismiss = { projectToRename = null },
            onConfirm = { newName ->
                onRenameProject(target.id, newName)
                projectToRename = null
            },
        )
    }

    projectToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            title = { Text("Delete Project?") },
            text = {
                Text("Remove '${target.name}' from Dauson Studio? Original photos, videos, and audio files on your device are never deleted.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(target.id)
                        projectToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { projectToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun RecentProjectCard(
    project: StudioProject,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val accent = studioAccentColor(project.studioType)
    val container = studioContainerColor(project.studioType)

    Surface(
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_card_${project.id}"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = container,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = studioIcon(project.studioType),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioBadge(
                        text = project.studioType.shortTag,
                        accentColor = accent,
                        containerColor = container,
                    )
                    StudioBadge(
                        text = project.status.label.uppercase(),
                        accentColor = LocalStudioColors.current.unifiedAccent,
                        containerColor = LocalStudioColors.current.unifiedContainer,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val specText = buildString {
                    if (project.studioType != StudioType.AUDIO) {
                        append("${project.manifest.targetWidth}x${project.manifest.targetHeight}")
                        if (project.studioType == StudioType.VIDEO || project.studioType == StudioType.UNIFIED) {
                            append(" · ${project.manifest.targetFps}fps")
                        }
                        append(" · ")
                    }
                    append("${project.manifest.linkedAssetIds.size} assets · ${formatTimestamp(project.updatedAtMillis)}")
                }
                Text(
                    text = specText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(onClick = onRename) {
                Icon(
                    imageVector = Icons.Rounded.DriveFileRenameOutline,
                    contentDescription = stringResource(R.string.action_rename),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun RenameProjectDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.action_rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Project Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
