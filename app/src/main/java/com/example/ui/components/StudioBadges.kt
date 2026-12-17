package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.domain.model.CapabilityWarning
import com.example.domain.model.EditingMode
import com.example.domain.model.StudioType
import com.example.domain.model.WarningSeverity
import com.example.ui.theme.LocalStudioColors

@Composable
fun studioAccentColor(studioType: StudioType): Color {
    val colors = LocalStudioColors.current
    return when (studioType) {
        StudioType.PHOTO -> colors.photoAccent
        StudioType.VIDEO -> colors.videoAccent
        StudioType.AUDIO -> colors.audioAccent
        StudioType.UNIFIED -> colors.unifiedAccent
    }
}

@Composable
fun studioContainerColor(studioType: StudioType): Color {
    val colors = LocalStudioColors.current
    return when (studioType) {
        StudioType.PHOTO -> colors.photoContainer
        StudioType.VIDEO -> colors.videoContainer
        StudioType.AUDIO -> colors.audioContainer
        StudioType.UNIFIED -> colors.unifiedContainer
    }
}

fun studioIcon(studioType: StudioType): ImageVector =
    when (studioType) {
        StudioType.PHOTO -> Icons.Rounded.PhotoCamera
        StudioType.VIDEO -> Icons.Rounded.Movie
        StudioType.AUDIO -> Icons.Rounded.GraphicEq
        StudioType.UNIFIED -> Icons.Rounded.Layers
    }

@Composable
fun modeAccentColor(mode: EditingMode): Color {
    val colors = LocalStudioColors.current
    return when (mode) {
        EditingMode.STANDARD -> colors.photoAccent
        EditingMode.PROFESSIONAL -> colors.videoAccent
        EditingMode.ADVANCED -> colors.audioAccent
    }
}

fun modeIcon(mode: EditingMode): ImageVector =
    when (mode) {
        EditingMode.STANDARD -> Icons.Rounded.Tune
        EditingMode.PROFESSIONAL -> Icons.Rounded.Layers
        EditingMode.ADVANCED -> Icons.Rounded.AutoAwesome
    }

@Composable
fun StudioBadge(
    text: String,
    accentColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = MaterialTheme.shapes.extraSmall,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = accentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun CapabilityWarningCard(
    warning: CapabilityWarning,
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    val isCaution = warning.severity == WarningSeverity.CAUTION
    val accent = if (isCaution) studioColors.warningAccent else studioColors.photoAccent
    val container = if (isCaution) studioColors.warningContainer else studioColors.photoContainer

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = container.copy(alpha = 0.65f),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = if (isCaution) Icons.Rounded.WarningAmber else Icons.Rounded.Info,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = warning.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = warning.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                warning.recommendedAlternative?.let { alternative ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = alternative,
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                    )
                }
            }
        }
    }
}
