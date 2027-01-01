package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.network.ConnectionPhase
import com.example.storage.ServerEntity

/**
 * Offline map backdrop for the dashboard.
 *
 * The map is built from bundled, simplified Natural Earth 1:110m land outlines.
 * It does not request tiles, geolocate the handset, or run an animation loop.
 * Pins represent imported node labels: city-level when a city is explicit,
 * otherwise an approximate country centroid.
 */
@Composable
fun OfflineWorldMapBackdrop(
    servers: List<ServerEntity>,
    selectedServer: ServerEntity?,
    phase: ConnectionPhase,
    modifier: Modifier = Modifier
) {
    data class Marker(
        val point: ServerGeoPoint,
        val count: Int,
        val selected: Boolean
    )

    val markers = remember(servers, selectedServer?.id) {
        val all = if (selectedServer != null && servers.none { it.id == selectedServer.id }) {
            servers + selectedServer
        } else servers
        all.mapNotNull { node ->
            ServerMapLocationResolver.resolve(node)?.let { node to it }
        }.groupBy { (_, point) -> point.latitude to point.longitude }
            .map { (_, mappedNodes) ->
                val chosen = mappedNodes.firstOrNull { it.first.id == selectedServer?.id } ?: mappedNodes.first()
                Marker(
                    point = chosen.second,
                    count = mappedNodes.size,
                    selected = mappedNodes.any { it.first.id == selectedServer?.id }
                )
            }
    }
    val isLive = phase == ConnectionPhase.CONNECTED ||
        phase == ConnectionPhase.CONNECTING ||
        phase == ConnectionPhase.RECOVERING
    val landTint = MaterialTheme.colorScheme.onSurfaceVariant
    val pinTint = MaterialTheme.colorScheme.primary

    Canvas(
        modifier = modifier.drawWithCache {
            val mapWidth = size.width * 0.98f
            val mapHeight = mapWidth * 0.50f
            val mapLeft = (size.width - mapWidth) / 2f
            val mapTop = (size.height - mapHeight) / 2f

            val landPaths = OfflineWorldMapData.rings.map { ring ->
                Path().apply {
                    if (ring.size >= 6) {
                        var index = 0
                        while (index + 1 < ring.size) {
                            val lon = ring[index]
                            val lat = ring[index + 1]
                            val x = mapLeft + ((lon + 180f) / 360f) * mapWidth
                            val y = mapTop + ((90f - lat) / 180f) * mapHeight
                            if (index == 0) moveTo(x, y) else lineTo(x, y)
                            index += 2
                        }
                        close()
                    }
                }
            }
            val gridStroke = Stroke(width = 0.55.dp.toPx())
            val borderStroke = Stroke(width = 0.45.dp.toPx())

            onDrawBehind {
                // Subtle graticule provides geographic context without drawing attention from the globe.
                for (lat in listOf(-60f, -30f, 0f, 30f, 60f)) {
                    val y = mapTop + ((90f - lat) / 180f) * mapHeight
                    drawLine(
                        color = landTint.copy(alpha = 0.11f),
                        start = Offset(mapLeft, y),
                        end = Offset(mapLeft + mapWidth, y),
                        strokeWidth = gridStroke.width
                    )
                }
                for (lon in listOf(-120f, -60f, 0f, 60f, 120f)) {
                    val x = mapLeft + ((lon + 180f) / 360f) * mapWidth
                    drawLine(
                        color = landTint.copy(alpha = 0.085f),
                        start = Offset(x, mapTop),
                        end = Offset(x, mapTop + mapHeight),
                        strokeWidth = gridStroke.width
                    )
                }

                landPaths.forEach { path ->
                    drawPath(path, color = landTint.copy(alpha = 0.115f))
                    drawPath(
                        path,
                        color = landTint.copy(alpha = 0.15f),
                        style = borderStroke
                    )
                }

                markers.forEach { marker ->
                    val x = mapLeft + ((marker.point.longitude + 180f) / 360f) * mapWidth
                    val y = mapTop + ((90f - marker.point.latitude.coerceIn(-84f, 84f)) / 180f) * mapHeight
                    val isSelected = marker.selected
                    val core = if (isSelected && isLive) Color(0xFF86EFAC) else pinTint
                    val baseRadius = if (isSelected) 3.8.dp.toPx() else 2.3.dp.toPx()
                    val haloRadius = baseRadius + if (isSelected) 8.dp.toPx() else 3.5.dp.toPx()

                    drawCircle(
                        color = core.copy(alpha = if (isSelected && isLive) 0.18f else 0.11f),
                        radius = haloRadius,
                        center = Offset(x, y)
                    )
                    if (isSelected) {
                        drawCircle(
                            color = core.copy(alpha = 0.75f),
                            radius = baseRadius + 3.dp.toPx(),
                            center = Offset(x, y),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                    drawCircle(
                        color = core.copy(alpha = if (isSelected) 0.96f else 0.76f),
                        radius = baseRadius + (marker.count.coerceAtMost(6) - 1) * 0.18.dp.toPx(),
                        center = Offset(x, y)
                    )
                }
            }
        }
    ) { /* Cached paths and map geometry are drawn by drawWithCache. */ }
}
