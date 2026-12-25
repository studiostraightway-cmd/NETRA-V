package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.network.ConnectionPhase
import com.example.ui.theme.NetraElectricBlue
import com.example.ui.theme.NetraEmerald
import com.example.ui.theme.NetraErrorRed
import com.example.ui.theme.NetraNeonPurple
import com.example.ui.theme.YaldaAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Performance-engineered 3D orthographic wireframe Earth globe:
 * - Automatically pauses rotation when screen/app is paused or in Battery Saver mode
 * - Zero heap allocations during animation frames (reused Paths + precomputed trig LUTs)
 * - Lean dot-matrix continents (~90 dots) and 15° graticule for ultra-low CPU/GPU load
 */
@Composable
fun CyberGlobe(
    phase: ConnectionPhase,
    modifier: Modifier = Modifier,
    batterySaver: Boolean = false
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            isResumed = when (event) {
                Lifecycle.Event.ON_RESUME -> true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> false
                else -> isResumed
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val shouldAnimate = isResumed && !batterySaver

    val targetPrimary = when (phase) {
        ConnectionPhase.CONNECTED, ConnectionPhase.CONNECTING, ConnectionPhase.DISCONNECTING -> NetraEmerald
        ConnectionPhase.RECOVERING -> YaldaAmber
        ConnectionPhase.ERROR -> NetraErrorRed
        ConnectionPhase.DISCONNECTED -> NetraElectricBlue
    }
    val targetSecondary = when (phase) {
        ConnectionPhase.CONNECTED, ConnectionPhase.CONNECTING, ConnectionPhase.DISCONNECTING -> NetraElectricBlue
        ConnectionPhase.RECOVERING -> NetraElectricBlue
        ConnectionPhase.ERROR -> NetraNeonPurple
        ConnectionPhase.DISCONNECTED -> NetraNeonPurple
    }

    val primary by animateColorAsState(targetPrimary, spring(stiffness = 220f), label = "globe_primary")
    val secondary by animateColorAsState(targetSecondary, spring(stiffness = 220f), label = "globe_secondary")
    val isActive = phase == ConnectionPhase.CONNECTED || phase == ConnectionPhase.CONNECTING || phase == ConnectionPhase.RECOVERING

    val rotationDeg = if (shouldAnimate) {
        val infinite = rememberInfiniteTransition(label = "globe_spin")
        val anim by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (phase == ConnectionPhase.CONNECTING) 22000 else 44000,
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "globe_rot"
        )
        anim
    } else {
        28f // Crisp static view centering Europe/Middle East/Africa
    }

    val arcPath = remember { Path() }
    val gridPath = remember { Path() }

    Canvas(
        modifier = modifier.drawWithCache {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = size.minDimension * 0.45f
            val center = Offset(cx, cy)

            val haloBrush = Brush.radialGradient(
                colors = listOf(
                    primary.copy(alpha = if (isActive) 0.20f else 0.13f),
                    secondary.copy(alpha = if (isActive) 0.09f else 0.07f),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 1.22f
            )
            val rimBrush = Brush.sweepGradient(
                colors = listOf(
                    primary.copy(alpha = if (isActive) 0.62f else 0.40f),
                    secondary.copy(alpha = 0.22f),
                    NetraEmerald.copy(alpha = if (isActive) 0.52f else 0.26f),
                    primary.copy(alpha = if (isActive) 0.62f else 0.40f)
                ),
                center = center
            )

            val latStroke = Stroke(width = 0.75.dp.toPx())
            val eqStroke = Stroke(width = 1.2.dp.toPx())
            val arcStroke = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round)
            val rimStroke = Stroke(width = 1.4.dp.toPx())
            val dotFront = 2.0.dp.toPx()
            val dotMid = 1.35.dp.toPx()
            val beaconHaloR = 5.5.dp.toPx()
            val beaconCoreR = 2.4.dp.toPx()

            onDrawBehind {
                if (radius <= 0f) return@onDrawBehind
                val rotRad = (rotationDeg * DEG_TO_RAD).toFloat()

                // 1. Cached outer atmospheric Fresnel halo
                drawCircle(brush = haloBrush, center = center, radius = radius * 1.22f)

                // 2. Latitude parallels using precomputed LUT
                for (i in LAT_INDICES.indices) {
                    val cosLat = LAT_COS[i]
                    val sinLat = LAT_SIN[i]
                    val isEquator = LAT_INDICES[i] == 0
                    gridPath.reset()
                    var started = false
                    var prevFront = false
                    for (j in 0 until LON_STEPS) {
                        val lon = LON_RADS[j] + rotRad
                        val x3 = cosLat * sin(lon)
                        val z3 = cosLat * cos(lon)
                        val yr = sinLat * COS_TILT - z3 * SIN_TILT
                        val zr = sinLat * SIN_TILT + z3 * COS_TILT
                        val isFront = zr >= -0.04f
                        if (isFront) {
                            val px = cx + x3 * radius
                            val py = cy - yr * radius
                            if (!started || !prevFront) {
                                gridPath.moveTo(px, py)
                                started = true
                            } else {
                                gridPath.lineTo(px, py)
                            }
                        }
                        prevFront = isFront
                    }
                    drawPath(
                        path = gridPath,
                        color = (if (isEquator) primary else secondary).copy(
                            alpha = when {
                                isEquator && isActive -> 0.40f
                                isEquator -> 0.28f
                                isActive -> 0.20f
                                else -> 0.13f
                            }
                        ),
                        style = if (isEquator) eqStroke else latStroke
                    )
                }

                // 3. Longitude meridians (every 36° = 10 clean meridians)
                for (m in 0 until 10) {
                    val baseLon = (m * 36.0 * DEG_TO_RAD).toFloat() + rotRad
                    val sinLon = sin(baseLon)
                    val cosLon = cos(baseLon)
                    gridPath.reset()
                    var started = false
                    var prevFront = false
                    for (k in MERIDIAN_LAT_SIN.indices) {
                        val cosLat = MERIDIAN_LAT_COS[k]
                        val sinLat = MERIDIAN_LAT_SIN[k]
                        val x3 = cosLat * sinLon
                        val z3 = cosLat * cosLon
                        val yr = sinLat * COS_TILT - z3 * SIN_TILT
                        val zr = sinLat * SIN_TILT + z3 * COS_TILT
                        val isFront = zr >= -0.04f
                        if (isFront) {
                            val px = cx + x3 * radius
                            val py = cy - yr * radius
                            if (!started || !prevFront) {
                                gridPath.moveTo(px, py)
                                started = true
                            } else {
                                gridPath.lineTo(px, py)
                            }
                        }
                        prevFront = isFront
                    }
                    drawPath(
                        path = gridPath,
                        color = secondary.copy(alpha = if (isActive) 0.18f else 0.11f),
                        style = latStroke
                    )
                }

                // 4. Sparse continent dot-matrix (depth-attenuated)
                for (pt in GlobeData.continentDots) {
                    val lon = pt.lonRad + rotRad
                    val x3 = pt.cosLat * sin(lon)
                    val z3 = pt.cosLat * cos(lon)
                    val yr = pt.sinLat * COS_TILT - z3 * SIN_TILT
                    val zr = pt.sinLat * SIN_TILT + z3 * COS_TILT
                    if (zr > 0.04f) {
                        val depthAlpha = (0.20f + 0.65f * zr).coerceIn(0f, 0.88f)
                        drawCircle(
                            color = primary.copy(alpha = depthAlpha * (if (isActive) 0.92f else 0.72f)),
                            radius = if (zr > 0.55f) dotFront else dotMid,
                            center = Offset(cx + x3 * radius, cy - yr * radius)
                        )
                    }
                }

                // 5. Great-circle glowing relay arcs
                val arcColor = if (isActive) NetraEmerald else primary
                for (pair in GlobeData.relayLinks) {
                    drawGreatCircleArc(
                        a = GlobeData.relayNodes[pair.first],
                        b = GlobeData.relayNodes[pair.second],
                        rotRad = rotRad,
                        cx = cx,
                        cy = cy,
                        radius = radius,
                        color = arcColor,
                        stroke = arcStroke,
                        path = arcPath
                    )
                }

                // 6. Global relay beacons
                for (node in GlobeData.relayNodes) {
                    val lon = node.lonRad + rotRad
                    val x3 = node.cosLat * sin(lon)
                    val z3 = node.cosLat * cos(lon)
                    val yr = node.sinLat * COS_TILT - z3 * SIN_TILT
                    val zr = node.sinLat * SIN_TILT + z3 * COS_TILT
                    if (zr > 0.10f) {
                        val pt = Offset(cx + x3 * radius, cy - yr * radius)
                        drawCircle(
                            color = NetraEmerald.copy(alpha = 0.25f * zr),
                            radius = beaconHaloR,
                            center = pt
                        )
                        drawCircle(
                            color = BeaconCoreColor.copy(alpha = 0.85f * zr),
                            radius = beaconCoreR,
                            center = pt
                        )
                    }
                }

                // 7. Cached outer rim highlight
                drawCircle(brush = rimBrush, center = center, radius = radius, style = rimStroke)
            }
        }
    ) { /* All drawing handled in zero-alloc drawWithCache */ }
}

private fun DrawScope.drawGreatCircleArc(
    a: SpherePoint,
    b: SpherePoint,
    rotRad: Float,
    cx: Float,
    cy: Float,
    radius: Float,
    color: Color,
    stroke: Stroke,
    path: Path
) {
    val lonA = a.lonRad + rotRad
    val lonB = b.lonRad + rotRad
    val ax = a.cosLat * sin(lonA)
    val ay = a.sinLat
    val az = a.cosLat * cos(lonA)
    val bx = b.cosLat * sin(lonB)
    val by = b.sinLat
    val bz = b.cosLat * cos(lonB)

    path.reset()
    var started = false
    val steps = 10
    for (i in 0..steps) {
        val t = i / steps.toFloat()
        var x = ax + (bx - ax) * t
        var y = ay + (by - ay) * t
        var z = az + (bz - az) * t
        val len = sqrt(x * x + y * y + z * z).coerceAtLeast(0.001f)
        val lift = 1f + ARC_LIFT_SIN[i] * 0.17f
        x = (x / len) * lift
        y = (y / len) * lift
        z = (z / len) * lift
        val yr = y * COS_TILT - z * SIN_TILT
        val zr = y * SIN_TILT + z * COS_TILT
        if (zr > 0.02f) {
            val px = cx + x * radius
            val py = cy - yr * radius
            if (!started) {
                path.moveTo(px, py)
                started = true
            } else {
                path.lineTo(px, py)
            }
        }
    }
    if (started) {
        drawPath(path = path, color = color.copy(alpha = 0.44f), style = stroke)
    }
}

private const val DEG_TO_RAD = PI / 180.0
private const val TILT_RAD = 18.0 * DEG_TO_RAD
private val COS_TILT = cos(TILT_RAD).toFloat()
private val SIN_TILT = sin(TILT_RAD).toFloat()
private val BeaconCoreColor = Color(0xFFB9FFD8)

private val LAT_INDICES = intArrayOf(-60, -30, 0, 30, 60)
private val LAT_COS = FloatArray(LAT_INDICES.size) { cos(LAT_INDICES[it] * DEG_TO_RAD).toFloat() }
private val LAT_SIN = FloatArray(LAT_INDICES.size) { sin(LAT_INDICES[it] * DEG_TO_RAD).toFloat() }

private const val LON_STEPS = 25 // 15° steps around full 360°
private val LON_RADS = FloatArray(LON_STEPS) { (it * 15.0 * DEG_TO_RAD).toFloat() }

private val MERIDIAN_LAT_DEGS = intArrayOf(-80, -60, -40, -20, 0, 20, 40, 60, 80)
private val MERIDIAN_LAT_COS = FloatArray(MERIDIAN_LAT_DEGS.size) { cos(MERIDIAN_LAT_DEGS[it] * DEG_TO_RAD).toFloat() }
private val MERIDIAN_LAT_SIN = FloatArray(MERIDIAN_LAT_DEGS.size) { sin(MERIDIAN_LAT_DEGS[it] * DEG_TO_RAD).toFloat() }

private val ARC_LIFT_SIN = FloatArray(11) { sin((it / 10.0) * PI).toFloat() }

private class SpherePoint(latDeg: Float, lonDeg: Float) {
    val sinLat: Float = sin(latDeg * DEG_TO_RAD).toFloat()
    val cosLat: Float = cos(latDeg * DEG_TO_RAD).toFloat()
    val lonRad: Float = (lonDeg * DEG_TO_RAD).toFloat()
}

private object GlobeData {
    // Lean, iconic continent clusters (~95 dots total for effortless 60fps rendering)
    val continentDots: List<SpherePoint> = buildList {
        fun fillRegion(latMin: Int, latMax: Int, lonMin: Int, lonMax: Int, stepLat: Int, stepLon: Int) {
            var lat = latMin
            while (lat <= latMax) {
                var lon = lonMin
                while (lon <= lonMax) {
                    add(SpherePoint(lat.toFloat(), lon.toFloat()))
                    lon += stepLon
                }
                lat += stepLat
            }
        }
        // North America
        fillRegion(34, 62, -124, -76, 14, 16)
        // South America
        fillRegion(-34, 6, -70, -44, 14, 14)
        // Europe
        fillRegion(42, 62, -4, 30, 10, 12)
        // Africa
        fillRegion(-24, 28, -8, 36, 14, 15)
        // Middle East (Iran / Gulf)
        fillRegion(20, 38, 42, 60, 9, 10)
        // Asia
        fillRegion(24, 58, 66, 124, 14, 18)
        // Japan & Australia
        add(SpherePoint(35f, 136f))
        add(SpherePoint(38f, 140f))
        fillRegion(-32, -18, 120, 148, 14, 14)
    }

    val relayNodes: List<SpherePoint> = listOf(
        SpherePoint(50.1f, 8.7f),    // Frankfurt
        SpherePoint(51.5f, -0.1f),   // London
        SpherePoint(35.7f, 51.4f),   // Tehran
        SpherePoint(25.2f, 55.3f),   // Dubai
        SpherePoint(1.3f, 103.8f),   // Singapore
        SpherePoint(35.7f, 139.7f),  // Tokyo
        SpherePoint(40.7f, -74.0f),  // New York
        SpherePoint(-33.9f, 151.2f)  // Sydney
    )

    val relayLinks: List<Pair<Int, Int>> = listOf(
        0 to 1, 0 to 2, 2 to 3, 3 to 4, 4 to 5, 1 to 6, 4 to 7, 0 to 6
    )
}
