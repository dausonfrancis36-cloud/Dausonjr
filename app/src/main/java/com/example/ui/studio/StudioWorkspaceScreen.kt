package com.example.ui.studio

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.capabilities.FeatureGate
import com.example.domain.capabilities.StudioToolDescriptor
import com.example.domain.model.EditingMode
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import com.example.ui.components.CapabilityWarningCard
import com.example.ui.components.ModeSelectorSheet
import com.example.ui.components.NewProjectDialog
import com.example.ui.components.StudioBadge
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatTimestamp
import com.example.ui.components.modeAccentColor
import com.example.ui.components.modeIcon
import com.example.ui.components.studioAccentColor
import com.example.ui.components.studioContainerColor
import com.example.ui.components.studioIcon
import com.example.ui.theme.LocalStudioColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioWorkspaceScreen(
    state: StudioWorkspaceUiState,
    onSwitchStudio: (StudioType) -> Unit,
    onOpenProject: (String) -> Unit,
    onCloseProject: () -> Unit,
    onSelectMode: (EditingMode) -> Unit,
    onOpenModeSelection: () -> Unit,
    onOpenPhotoEditor: (String?) -> Unit = {},
    onOpenVideoTrimmer: (String?) -> Unit = {},
    onCreateProject: (
        name: String,
        studioType: StudioType,
        width: Int,
        height: Int,
        fps: Int,
        useProxy: Boolean,
    ) -> Unit,
    onImportAndLinkMedia: (android.net.Uri, MediaType) -> Unit,
    onLinkExistingAsset: (MediaAsset) -> Unit,
    onUnlinkAsset: (String) -> Unit,
    onSaveSnapshot: () -> Unit,
    onClearStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showModeSheet by remember { mutableStateOf(false) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showLinkLibraryDialog by remember { mutableStateOf(false) }

    val activeProject = state.activeProject
    val currentMode = state.settings.editingMode
    val studioAccent = studioAccentColor(state.activeStudio)
    val studioContainer = studioContainerColor(state.activeStudio)

    if (activeProject != null) {
        BackHandler { onCloseProject() }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> uri?.let { onImportAndLinkMedia(it, MediaType.PHOTO) } },
    )
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> uri?.let { onImportAndLinkMedia(it, MediaType.VIDEO) } },
    )
    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let { onImportAndLinkMedia(it, MediaType.AUDIO) } },
    )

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
            // Top Studio Selector & Mode Badge
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (activeProject != null) {
                            IconButton(onClick = onCloseProject) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_back),
                                )
                            }
                        }
                        Text(
                            text = activeProject?.name ?: state.activeStudio.label,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Surface(
                        onClick = { showModeSheet = true },
                        shape = MaterialTheme.shapes.small,
                        color = modeAccentColor(currentMode).copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, modeAccentColor(currentMode).copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = modeIcon(currentMode),
                                contentDescription = stringResource(R.string.cd_mode_selector),
                                tint = modeAccentColor(currentMode),
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = currentMode.title.uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = modeAccentColor(currentMode),
                            )
                        }
                    }
                }
            }

            // Studio Tabs (when browsing hub or switching studios)
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(StudioType.PHOTO, StudioType.VIDEO, StudioType.AUDIO, StudioType.UNIFIED).forEach { studio ->
                        FilterChip(
                            selected = state.activeStudio == studio,
                            onClick = { onSwitchStudio(studio) },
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
            }

            state.statusMessage?.let { msg ->
                item {
                    Surface(
                        color = studioContainer,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, studioAccent.copy(alpha = 0.4f)),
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

            if (activeProject == null) {
                // Studio Project Launcher Card
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                        border = BorderStroke(1.dp, studioAccent.copy(alpha = 0.35f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = studioIcon(state.activeStudio),
                                    contentDescription = null,
                                    tint = studioAccent,
                                )
                                Text(
                                    text = "${state.activeStudio.label} Workspace",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }
                            Text(
                                text = state.activeStudio.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { showNewProjectDialog = true },
                                    modifier = Modifier.testTag("studio_create_project_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("New ${state.activeStudio.shortTag} Project")
                                }
                                if (state.activeStudio == StudioType.PHOTO) {
                                    FilledTonalButton(
                                        onClick = { onOpenPhotoEditor(null) },
                                        modifier = Modifier.testTag("studio_open_photo_editor_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PhotoLibrary,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Open Photo Editor")
                                    }
                                }
                                if (state.activeStudio == StudioType.VIDEO) {
                                    FilledTonalButton(
                                        onClick = { onOpenVideoTrimmer(null) },
                                        modifier = Modifier.testTag("studio_open_video_trimmer_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCut,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(stringResource(R.string.video_trim_action))
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.studioProjects.isNotEmpty()) {
                    item {
                        Text(
                            text = "Open Existing ${state.activeStudio.shortTag} Project",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    items(state.studioProjects, key = { it.id }) { project ->
                        Surface(
                            onClick = { onOpenProject(project.id) },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = project.name,
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        text = "${project.manifest.linkedAssetIds.size} linked media · Updated ${formatTimestamp(project.updatedAtMillis)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                StudioBadge(
                                    text = "OPEN",
                                    accentColor = studioAccent,
                                    containerColor = studioContainer,
                                )
                            }
                        }
                    }
                }
            } else {
                // Active Project Header & Manifest Status
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, studioAccent.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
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
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    StudioBadge(
                                        text = activeProject.studioType.shortTag,
                                        accentColor = studioAccent,
                                        containerColor = studioContainer,
                                    )
                                    StudioBadge(
                                        text = "SCHEMA V${activeProject.manifest.schemaVersion}",
                                        accentColor = LocalStudioColors.current.unifiedAccent,
                                        containerColor = LocalStudioColors.current.unifiedContainer,
                                    )
                                    if (activeProject.manifest.useProxyMedia) {
                                        StudioBadge(
                                            text = "PROXY ON",
                                            accentColor = LocalStudioColors.current.audioAccent,
                                            containerColor = LocalStudioColors.current.audioContainer,
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = onSaveSnapshot,
                                    modifier = Modifier.testTag("save_snapshot_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Save,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Autosave")
                                }
                            }

                            if (activeProject.studioType == StudioType.PHOTO) {
                                Button(
                                    onClick = { onOpenPhotoEditor(activeProject.id) },
                                    modifier = Modifier.testTag("workspace_open_photo_editor_button"),
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Launch Photo Editor")
                                }
                            }
                            if (activeProject.studioType == StudioType.VIDEO) {
                                Button(
                                    onClick = { onOpenVideoTrimmer(activeProject.id) },
                                    modifier = Modifier.testTag("workspace_open_video_trimmer_button"),
                                ) {
                                    Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.video_trim_action))
                                }
                            }

                            val specs = buildString {
                                if (activeProject.studioType != StudioType.AUDIO) {
                                    append("${activeProject.manifest.targetWidth}x${activeProject.manifest.targetHeight}")
                                    if (activeProject.studioType != StudioType.PHOTO) {
                                        append(" @ ${activeProject.manifest.targetFps}fps")
                                    }
                                    append(" · ")
                                } else {
                                    append("${activeProject.manifest.audioSampleRateHz / 1000} kHz PCM · ")
                                }
                                append("Autosaved ${formatTimestamp(activeProject.lastAutosavedAtMillis)}")
                            }
                            Text(
                                text = specs,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Linked Project Media Bin (Real working Phase 1 project-media integration)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Project Media Bin (${state.linkedAssets.size})",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            OutlinedButton(
                                onClick = { showLinkLibraryDialog = true },
                                modifier = Modifier.testTag("link_from_library_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Link Library")
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (activeProject.studioType != StudioType.AUDIO) {
                                FilledTonalButton(
                                    onClick = {
                                        photoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.action_import_photo))
                                }
                            }
                            if (activeProject.studioType == StudioType.VIDEO || activeProject.studioType == StudioType.UNIFIED) {
                                FilledTonalButton(
                                    onClick = {
                                        videoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                ) {
                                    Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.action_import_video))
                                }
                            }
                            if (activeProject.studioType != StudioType.PHOTO) {
                                FilledTonalButton(
                                    onClick = { audioPicker.launch(arrayOf("audio/*")) },
                                ) {
                                    Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.action_import_audio))
                                }
                            }
                        }
                    }
                }

                if (state.linkedAssets.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "No media linked to this project yet. Import media or link existing assets from the Shared Media Library.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else {
                    items(state.linkedAssets, key = { it.id }) { asset ->
                        LinkedProjectAssetRow(
                            asset = asset,
                            onUnlink = { onUnlinkAsset(asset.id) },
                        )
                    }
                }
            }

            // Hardware warnings for active mode
            val modeWarnings = FeatureGate.evaluateModeCompatibilityWarnings(currentMode, state.capabilities)
            if (modeWarnings.isNotEmpty()) {
                items(modeWarnings, key = { it.id }) { warning ->
                    CapabilityWarningCard(warning = warning)
                }
            }

            // Cumulative Mode Tool Catalog (honestly labeled with Phase roadmap status)
            val unlockedTools = FeatureGate.toolsForStudio(state.activeStudio, currentMode)
            val lockedTools = FeatureGate.lockedToolsForStudio(state.activeStudio, currentMode)

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${currentMode.title} Mode Toolset (${unlockedTools.size} Modules)",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Cumulative tools unlocked by ${currentMode.title} mode. Mode permissions are live now; studio editing engines roll out in Phases 3–8.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            items(unlockedTools, key = { it.id }) { tool ->
                StudioToolRoadmapRow(tool = tool, unlockedByMode = true)
            }

            if (lockedTools.isNotEmpty()) {
                item {
                    Text(
                        text = "Higher-Mode Modules (${lockedTools.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(lockedTools, key = { it.id }) { tool ->
                    StudioToolRoadmapRow(tool = tool, unlockedByMode = false)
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
            initialStudio = state.activeStudio,
            capabilities = state.capabilities,
            defaultProxyEnabled = state.settings.proxyEditingEnabled,
            onDismiss = { showNewProjectDialog = false },
            onConfirm = { name, studioType, width, height, fps, useProxy ->
                showNewProjectDialog = false
                onCreateProject(name, studioType, width, height, fps, useProxy)
            },
        )
    }

    if (showLinkLibraryDialog) {
        val linkedIds = activeProject?.manifest?.linkedAssetIds?.toSet().orEmpty()
        val available = state.libraryAssets.filterNot { it.id in linkedIds }
        AlertDialog(
            onDismissRequest = { showLinkLibraryDialog = false },
            title = { Text("Link from Shared Media Library") },
            text = {
                if (available.isEmpty()) {
                    Text(
                        text = "No unlinked assets available in your Shared Media Library. Import photos, videos, or audio first.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(260.dp),
                    ) {
                        items(available, key = { it.id }) { asset ->
                            Surface(
                                onClick = {
                                    onLinkExistingAsset(asset)
                                    showLinkLibraryDialog = false
                                },
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = asset.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${asset.mediaType.label} · ${formatFileSize(asset.fileSizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = "Link",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLinkLibraryDialog = false }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun LinkedProjectAssetRow(
    asset: MediaAsset,
    onUnlink: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (asset.mediaType == MediaType.AUDIO) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(LocalStudioColors.current.audioContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = LocalStudioColors.current.audioAccent,
                    )
                }
            } else {
                AsyncImage(
                    model = asset.effectiveUriString,
                    contentDescription = asset.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = asset.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    append(asset.mediaType.label)
                    if (asset.resolutionLabel.isNotEmpty()) append(" · ${asset.resolutionLabel}")
                    if (asset.durationMs > 0L) append(" · ${formatDuration(asset.durationMs)}")
                    append(" · ${formatFileSize(asset.fileSizeBytes)}")
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(onClick = onUnlink) {
                Icon(
                    imageVector = Icons.Rounded.LinkOff,
                    contentDescription = "Unlink asset",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StudioToolRoadmapRow(
    tool: StudioToolDescriptor,
    unlockedByMode: Boolean,
) {
    val accent = modeAccentColor(tool.requiredMode)
    Surface(
        color = if (unlockedByMode) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = 1.dp,
            color = if (unlockedByMode) accent.copy(alpha = 0.28f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = when {
                    !unlockedByMode -> Icons.Rounded.Lock
                    tool.isAvailableNow -> Icons.Rounded.CheckCircle
                    else -> Icons.Rounded.Schedule
                },
                contentDescription = null,
                tint = if (unlockedByMode) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tool.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (unlockedByMode) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(1f),
                    )
                    StudioBadge(
                        text = when {
                            !unlockedByMode -> "REQUIRES ${tool.requiredMode.title.uppercase()}"
                            tool.isAvailableNow -> "ACTIVE · ${tool.targetPhaseLabel.uppercase()}"
                            else -> tool.targetPhaseLabel.uppercase()
                        },
                        accentColor = if (unlockedByMode) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        containerColor = if (unlockedByMode) {
                            accent.copy(alpha = 0.12f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
