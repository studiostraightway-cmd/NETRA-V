package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Lightweight, GPU-friendly NETRA VPN atmospheric background:
 * Deep navy canvas with restrained Neon Purple & Electric Blue ambient halos
 * and subtle geometric orbital rings. Adapts smoothly to Dark & Light modes.
 */
@Composable
fun YaldaAtmosphereBox(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val purple = MaterialTheme.colorScheme.primary
    val electricBlue = MaterialTheme.colorScheme.secondary
    val outline = MaterialTheme.colorScheme.outline

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Restrained Neon Purple ambient halo (top-right / top-end)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(purple.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(w * 0.85f, h * 0.10f),
                    radius = maxOf(w, h) * 0.55f
                ),
                center = Offset(w * 0.85f, h * 0.10f),
                radius = maxOf(w, h) * 0.55f
            )

            // Restrained Electric Blue ambient halo (bottom-left)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(electricBlue.copy(alpha = 0.12f), Color.Transparent),
                    center = Offset(w * 0.12f, h * 0.88f),
                    radius = maxOf(w, h) * 0.50f
                ),
                center = Offset(w * 0.12f, h * 0.88f),
                radius = maxOf(w, h) * 0.50f
            )

            // Minimal crisp orbital contour arcs (very low draw cost)
            val cornerCenter = Offset(w * 0.96f, h * 0.04f)
            val r = minOf(w, h) * 0.36f
            drawCircle(
                color = purple.copy(alpha = 0.08f),
                radius = r,
                center = cornerCenter,
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = electricBlue.copy(alpha = 0.06f),
                radius = r * 0.72f,
                center = cornerCenter,
                style = Stroke(width = 1.dp.toPx())
            )

            // Subtle lower grid node arc
            drawCircle(
                color = outline.copy(alpha = 0.18f),
                radius = minOf(w, h) * 0.28f,
                center = Offset(w * 0.04f, h * 0.96f),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        content()
    }
}
