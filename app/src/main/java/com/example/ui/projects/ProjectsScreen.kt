package com.example.ui.projects

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ProjectStatus
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import com.example.ui.components.NewProjectDialog
import com.example.ui.components.StudioBadge
import com.example.ui.components.formatTimestamp
import com.example.ui.components.studioAccentColor
import com.example.ui.components.studioContainerColor
import com.example.ui.components.studioIcon
import com.example.ui.theme.LocalStudioColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProjectsScreen(
    state: ProjectsUiState,
    onReturnHome: () -> Unit,
    onOpenProject: (StudioType, String) -> Unit,
    onSelectStudioFilter: (StudioType?) -> Unit,
    onSelectStatusFilter: (ProjectStatus?) -> Unit,
    onCreateProject: (
        name: String,
        studioType: StudioType,
        width: Int,
        height: Int,
        fps: Int,
        useProxy: Boolean,
    ) -> Unit,
    onUpdateStatus: (String, ProjectStatus) -> Unit,
    onRenameProject: (String, String) -> Unit,
    onDeleteProject: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showNewDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<StudioProject?>(null) }
    var deleteTarget by remember { mutableStateOf<StudioProject?>(null) }

    val studioColors = LocalStudioColors.current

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        IconButton(onClick = onReturnHome) {
                            Icon(
                                imageVector = Icons.Rounded.Home,
                                contentDescription = stringResource(R.string.nav_home),
                            )
                        }
                        Column {
                            Text(
                                text = "Projects",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = "Local Room workspace & versioned project manifests",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Button(
                        onClick = { showNewDialog = true },
                        modifier = Modifier.testTag("projects_new_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("New")
                    }
                }
            }

            // Studio Filter Chips
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.selectedStudioFilter == null,
                        onClick = { onSelectStudioFilter(null) },
                        label = { Text("All Studios") },
                    )
                    StudioType.entries.forEach { studio ->
                        FilterChip(
                            selected = state.selectedStudioFilter == studio,
                            onClick = { onSelectStudioFilter(studio) },
                            label = { Text(studio.shortTag) },
                        )
                    }
                }
            }

            // Status Filter Chips
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.selectedStatusFilter == null,
                        onClick = { onSelectStatusFilter(null) },
                        label = { Text("Any Status") },
                    )
                    ProjectStatus.entries.forEach { status ->
                        FilterChip(
                            selected = state.selectedStatusFilter == status,
                            onClick = { onSelectStatusFilter(status) },
                            label = { Text(status.label) },
                        )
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
                            FilledTonalButton(onClick = { showNewDialog = true }) {
                                Text(stringResource(R.string.action_new_project))
                            }
                        }
                    }
                }
            } else {
                items(state.projects, key = { it.id }) { project ->
                    ProjectManageCard(
                        project = project,
                        onOpen = { onOpenProject(project.studioType, project.id) },
                        onChangeStatus = { newStatus -> onUpdateStatus(project.id, newStatus) },
                        onRename = { renameTarget = project },
                        onDelete = { deleteTarget = project },
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showNewDialog) {
        NewProjectDialog(
            initialStudio = state.selectedStudioFilter ?: StudioType.VIDEO,
            capabilities = state.capabilities,
            defaultProxyEnabled = state.settings.proxyEditingEnabled,
            onDismiss = { showNewDialog = false },
            onConfirm = { name, studioType, width, height, fps, useProxy ->
                showNewDialog = false
                onCreateProject(name, studioType, width, height, fps, useProxy)
            },
        )
    }

    renameTarget?.let { target ->
        var editedName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.action_rename)) },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    label = { Text("Project Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameProject(target.id, editedName)
                        renameTarget = null
                    },
                    enabled = editedName.isNotBlank(),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete Project?") },
            text = { Text("Delete '${target.name}'? Original media files on your device are untouched.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(target.id)
                        deleteTarget = null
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
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ProjectManageCard(
    project: StudioProject,
    onOpen: () -> Unit,
    onChangeStatus: (ProjectStatus) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val accent = studioAccentColor(project.studioType)
    val container = studioContainerColor(project.studioType)
    var statusMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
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
                    Box {
                        Surface(
                            onClick = { statusMenuExpanded = true },
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.extraSmall,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Text(
                                text = project.status.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = statusMenuExpanded,
                            onDismissRequest = { statusMenuExpanded = false },
                        ) {
                            ProjectStatus.entries.forEach { status ->
                                DropdownMenuItem(
                                    text = { Text(status.label) },
                                    onClick = {
                                        onChangeStatus(status)
                                        statusMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Created ${formatTimestamp(project.createdAtMillis)} · Modified ${formatTimestamp(project.updatedAtMillis)}",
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
