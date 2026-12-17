package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.LocalStudioColors

/**
 * Original geometric emblem for Dauson Studio combining an optical prism aperture
 * with an acoustic waveform pulse.
 */
@Composable
fun DausonEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
) {
    val studioColors = LocalStudioColors.current
    val cyan = studioColors.photoAccent
    val indigo = studioColors.videoAccent
    val amber = studioColors.audioAccent
    val brandDesc = stringResource(R.string.cd_brand_logo)

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = brandDesc }
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) * 0.44f

        // Outer octagonal prism ring (left cyan, right amber/indigo)
        val leftArcPath = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx - r * 0.72f, cy - r * 0.72f)
            lineTo(cx - r, cy)
            lineTo(cx - r * 0.72f, cy + r * 0.72f)
            lineTo(cx, cy + r)
        }
        drawPath(
            path = leftArcPath,
            brush = Brush.linearGradient(listOf(cyan, indigo)),
            style = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        val rightArcPath = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + r * 0.72f, cy - r * 0.72f)
            lineTo(cx + r, cy)
            lineTo(cx + r * 0.72f, cy + r * 0.72f)
            lineTo(cx, cy + r)
        }
        drawPath(
            path = rightArcPath,
            brush = Brush.linearGradient(listOf(amber, Color(0xFFF97316))),
            style = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Central acoustic waveform pulse bridging the prism
        val wavePath = Path().apply {
            moveTo(cx - r * 0.58f, cy)
            lineTo(cx - r * 0.30f, cy)
            lineTo(cx - r * 0.16f, cy - r * 0.42f)
            lineTo(cx + r * 0.02f, cy + r * 0.40f)
            lineTo(cx + r * 0.20f, cy - r * 0.26f)
            lineTo(cx + r * 0.34f, cy)
            lineTo(cx + r * 0.58f, cy)
        }
        drawPath(
            path = wavePath,
            brush = Brush.horizontalGradient(
                colors = listOf(cyan, Color.White, amber),
                startX = cx - r * 0.58f,
                endX = cx + r * 0.58f,
            ),
            style = Stroke(width = w * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Precision center node
        drawCircle(
            color = Color.White,
            radius = w * 0.04f,
            center = Offset(cx, cy),
        )
    }
}

@Composable
fun DausonBrandHeader(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DausonEmblem(size = if (compact) 32.dp else 40.dp)
        Column {
            Text(
                text = "DAUSON STUDIO",
                style = if (compact) {
                    MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                    )
                } else {
                    MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp,
                    )
                },
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (!compact) {
                Text(
                    text = stringResource(R.string.brand_tagline),
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalStudioColors.current.photoAccent,
                )
            }
        }
    }
}
