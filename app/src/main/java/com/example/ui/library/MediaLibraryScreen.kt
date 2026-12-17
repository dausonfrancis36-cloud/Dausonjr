package com.example.ui.library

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
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Verified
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
import com.example.domain.model.AssetAvailability
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import com.example.ui.components.StudioBadge
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatSampleRate
import com.example.ui.theme.LocalStudioColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaLibraryScreen(
    state: MediaLibraryUiState,
    onSelectFilter: (MediaType?) -> Unit,
    onImportMedia: (android.net.Uri, MediaType) -> Unit,
    onImportCancelled: () -> Unit,
    onRelinkMedia: (String, android.net.Uri) -> Unit,
    onVerifyLinks: () -> Unit,
    onDeleteAsset: (String) -> Unit,
    onClearStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    var pendingRelinkAsset by remember { mutableStateOf<MediaAsset?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) onImportMedia(uri, MediaType.PHOTO) else onImportCancelled()
        },
    )
    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) onImportMedia(uri, MediaType.VIDEO) else onImportCancelled()
        },
    )
    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) onImportMedia(uri, MediaType.AUDIO) else onImportCancelled()
        },
    )

    val relinkVisualPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            val target = pendingRelinkAsset
            pendingRelinkAsset = null
            if (uri != null && target != null) {
                onRelinkMedia(target.id, uri)
            }
        },
    )
    val relinkAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            val target = pendingRelinkAsset
            pendingRelinkAsset = null
            if (uri != null && target != null) {
                onRelinkMedia(target.id, uri)
            }
        },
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
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Shared Media Library",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            text = "Zero-permission Photo Picker & SAF audio import. Originals are never overwritten.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = onVerifyLinks,
                        enabled = !state.isVerifying,
                        modifier = Modifier.testTag("verify_media_links_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(if (state.isVerifying) "Checking..." else "Verify Links")
                    }
                }
            }

            // Import Action Strip
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("library_import_photo_button"),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.action_import_photo))
                    }
                    FilledTonalButton(
                        onClick = {
                            videoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        modifier = Modifier.testTag("library_import_video_button"),
                    ) {
                        Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.action_import_video))
                    }
                    FilledTonalButton(
                        onClick = { audioPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.testTag("library_import_audio_button"),
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.action_import_audio))
                    }
                }
            }

            // Filter Chips
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.selectedFilter == null,
                        onClick = { onSelectFilter(null) },
                        label = { Text("All") },
                    )
                    MediaType.entries.forEach { type ->
                        FilterChip(
                            selected = state.selectedFilter == type,
                            onClick = { onSelectFilter(type) },
                            label = { Text(type.label) },
                        )
                    }
                }
            }

            state.statusMessage?.let { msg ->
                item {
                    Surface(
                        color = studioColors.photoContainer,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, studioColors.photoAccent.copy(alpha = 0.4f)),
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

            if (state.assets.isEmpty()) {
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
                                imageVector = Icons.Rounded.PermMedia,
                                contentDescription = null,
                                tint = studioColors.photoAccent,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = stringResource(R.string.empty_media_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = stringResource(R.string.empty_media_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(state.assets, key = { it.id }) { asset ->
                    MediaAssetCard(
                        asset = asset,
                        onRelink = {
                            pendingRelinkAsset = asset
                            when (asset.mediaType) {
                                MediaType.PHOTO -> relinkVisualPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                                MediaType.VIDEO -> relinkVisualPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                                MediaType.AUDIO -> relinkAudioPicker.launch(arrayOf("audio/*"))
                            }
                        },
                        onDelete = { onDeleteAsset(asset.id) },
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun MediaAssetCard(
    asset: MediaAsset,
    onRelink: () -> Unit,
    onDelete: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    val (accent, container) = when (asset.mediaType) {
        MediaType.PHOTO -> studioColors.photoAccent to studioColors.photoContainer
        MediaType.VIDEO -> studioColors.videoAccent to studioColors.videoContainer
        MediaType.AUDIO -> studioColors.audioAccent to studioColors.audioContainer
    }
    val isMissing = asset.availability == AssetAvailability.MISSING_ORIGINAL

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            1.dp,
            if (isMissing) MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("media_asset_${asset.id}"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (asset.mediaType == MediaType.AUDIO) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(container),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(28.dp),
                    )
                }
            } else {
                AsyncImage(
                    model = asset.effectiveUriString,
                    contentDescription = asset.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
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
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioBadge(
                        text = asset.mediaType.label.uppercase(),
                        accentColor = accent,
                        containerColor = container,
                    )
                    StudioBadge(
                        text = if (isMissing) "MISSING" else "READY",
                        accentColor = if (isMissing) MaterialTheme.colorScheme.error else studioColors.unifiedAccent,
                        containerColor = if (isMissing) MaterialTheme.colorScheme.errorContainer else studioColors.unifiedContainer,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val details = buildList {
                    if (asset.resolutionLabel.isNotEmpty()) add(asset.resolutionLabel)
                    if (asset.durationMs > 0L) add(formatDuration(asset.durationMs))
                    val sr = formatSampleRate(asset.sampleRateHz)
                    if (sr.isNotEmpty()) add(sr)
                    add(formatFileSize(asset.fileSizeBytes))
                }.joinToString(" · ")
                Text(
                    text = details,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isMissing) {
                FilledTonalButton(onClick = onRelink) {
                    Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.action_relink))
                }
            } else {
                IconButton(onClick = onRelink) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = stringResource(R.string.action_relink),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
