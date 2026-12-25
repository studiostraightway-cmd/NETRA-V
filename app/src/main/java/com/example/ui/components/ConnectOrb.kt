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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.network.ConnectionPhase
import com.example.ui.theme.NetraElectricBlue
import com.example.ui.theme.NetraErrorRed
import com.example.ui.theme.NetraNeonPurple
import com.example.ui.theme.YaldaAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val LuminousGreenCore = Color(0xFF86EFAC)
private val EmeraldFlameBright = Color(0xFF10F598)
private val EmeraldFlameDeep = Color(0xFF059669)

/**
 * Performance-engineered Connect Orb with luminous emerald flame & dual light-beam comets:
 * - Single unified animation clock instead of 3 parallel infinite transitions
 * - Automatically pauses on ON_PAUSE/ON_STOP or in Battery Saver mode
 * - Zero Brush/Path allocations inside draw frames (drawWithCache + precomputed 36-point unit circle LUT)
 */
@Composable
fun ConnectOrb(
    phase: ConnectionPhase,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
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
    val isActive = phase == ConnectionPhase.CONNECTED ||
        phase == ConnectionPhase.CONNECTING ||
        phase == ConnectionPhase.RECOVERING

    val targetCoreAccent = when (phase) {
        ConnectionPhase.CONNECTED -> EmeraldFlameBright
        ConnectionPhase.CONNECTING, ConnectionPhase.DISCONNECTING -> NetraElectricBlue
        ConnectionPhase.RECOVERING -> YaldaAmber
        ConnectionPhase.ERROR -> NetraErrorRed
        ConnectionPhase.DISCONNECTED -> EmeraldFlameBright
    }
    val targetSecondary = when (phase) {
        ConnectionPhase.CONNECTED -> NetraElectricBlue
        ConnectionPhase.CONNECTING, ConnectionPhase.DISCONNECTING -> EmeraldFlameBright
        ConnectionPhase.RECOVERING -> NetraErrorRed
        ConnectionPhase.ERROR -> NetraNeonPurple
        ConnectionPhase.DISCONNECTED -> NetraElectricBlue
    }
    val accent by animateColorAsState(targetCoreAccent, spring(stiffness = 280f), label = "orb_accent")
    val accent2 by animateColorAsState(targetSecondary, spring(stiffness = 280f), label = "orb_accent2")

    // Single unified phase clock (0f..1f) drives rotation, flame harmonic wave, and sparks
    val clock = if (shouldAnimate) {
        val infinite = rememberInfiniteTransition(label = "orb_clock")
        val value by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (phase) {
                        ConnectionPhase.CONNECTING, ConnectionPhase.RECOVERING -> 1800
                        ConnectionPhase.CONNECTED -> 3000
                        else -> 4800
                    },
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "clock"
        )
        value
    } else {
        0.18f
    }

    val icon = when (phase) {
        ConnectionPhase.CONNECTED -> Icons.Rounded.Shield
        ConnectionPhase.CONNECTING, ConnectionPhase.RECOVERING -> Icons.Rounded.Sync
        ConnectionPhase.ERROR -> Icons.Rounded.WarningAmber
        else -> Icons.Rounded.PowerSettingsNew
    }

    val ringBrush = remember(accent, accent2) {
        Brush.sweepGradient(listOf(accent, accent2, EmeraldFlameDeep, accent))
    }
    val outerFlamePath = remember { Path() }
    val innerFlamePath = remember { Path() }

    Box(
        modifier = modifier.size(224.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(224.dp)
                .drawWithCache {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val center = Offset(cx, cy)
                    val baseR = size.minDimension * 0.34f
                    val intensity = when (phase) {
                        ConnectionPhase.CONNECTED -> 1.0f
                        ConnectionPhase.CONNECTING, ConnectionPhase.RECOVERING -> 1.12f
                        ConnectionPhase.ERROR -> 0.72f
                        else -> 0.68f
                    }

                    val haloBrush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.28f * intensity),
                            accent2.copy(alpha = 0.13f * intensity),
                            Color.Transparent
                        ),
                        center = center,
                        radius = size.minDimension * 0.50f
                    )
                    val flameBrush = Brush.sweepGradient(
                        colors = listOf(
                            EmeraldFlameBright.copy(alpha = 0.58f * intensity),
                            accent2.copy(alpha = 0.40f * intensity),
                            accent.copy(alpha = 0.65f * intensity),
                            EmeraldFlameBright.copy(alpha = 0.58f * intensity)
                        ),
                        center = center
                    )
                    val beam1Brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.55f to Color.Transparent,
                        0.82f to accent.copy(alpha = 0.45f * intensity),
                        0.96f to LuminousGreenCore.copy(alpha = 0.92f * intensity.coerceAtMost(1f)),
                        1.0f to Color.Transparent,
                        center = center
                    )
                    val beam2Brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.68f to Color.Transparent,
                        0.90f to accent2.copy(alpha = 0.52f),
                        0.98f to accent.copy(alpha = 0.85f),
                        1.0f to Color.Transparent,
                        center = center
                    )

                    val outerGlowStroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
                    val outerCoreStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    val innerStroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
                    val beam1Stroke = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round)
                    val beam2Stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)

                    val beam1R = baseR + 17.dp.toPx()
                    val beam1TopLeft = Offset(cx - beam1R, cy - beam1R)
                    val beam1Size = Size(beam1R * 2f, beam1R * 2f)

                    val beam2R = baseR + 24.dp.toPx()
                    val beam2TopLeft = Offset(cx - beam2R, cy - beam2R)
                    val beam2Size = Size(beam2R * 2f, beam2R * 2f)

                    val flameBaseOuter = baseR + 10.dp.toPx()
                    val flameBaseInner = baseR + 4.dp.toPx()
                    val ampOuter = 6.8.dp.toPx() * intensity
                    val ampInner = 3.8.dp.toPx() * intensity
                    val innerColor = (if (phase == ConnectionPhase.ERROR) NetraErrorRed else LuminousGreenCore)
                        .copy(alpha = 0.56f * intensity.coerceAtMost(1f))

                    onDrawBehind {
                        val beamAngle = clock * 360f
                        val flameRad = clock * TWO_PI
                        val breathe = 1f + 0.045f * sin(flameRad)

                        // 1. Soft cached radial halo
                        drawCircle(
                            brush = haloBrush,
                            center = center,
                            radius = size.minDimension * 0.49f * breathe
                        )

                        // 2. Organic liquid emerald flame (36-point LUT)
                        buildFlamePathLut(outerFlamePath, cx, cy, flameBaseOuter * breathe, ampOuter, flameRad, -flameRad * 2f)
                        drawPath(outerFlamePath, color = accent.copy(alpha = 0.22f * intensity), style = outerGlowStroke)
                        drawPath(outerFlamePath, brush = flameBrush, style = outerCoreStroke)

                        // 3. Inner luminous plasma wave
                        buildFlamePathLut(innerFlamePath, cx, cy, flameBaseInner, ampInner, -flameRad, flameRad * 2f)
                        drawPath(innerFlamePath, color = innerColor, style = innerStroke)

                        // 4. Primary sweeping light-beam comet (cached brush, rotated in draw)
                        rotate(degrees = beamAngle, pivot = center) {
                            drawArc(
                                brush = beam1Brush,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = beam1TopLeft,
                                size = beam1Size,
                                style = beam1Stroke
                            )
                        }

                        // 5. Secondary counter-rotating light beam
                        rotate(degrees = -beamAngle + 145f, pivot = center) {
                            drawArc(
                                brush = beam2Brush,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = beam2TopLeft,
                                size = beam2Size,
                                style = beam2Stroke
                            )
                        }

                        // 6. Lightweight orbital sparks (8 particles)
                        for (i in 0 until SPARK_COUNT) {
                            val angle = SPARK_BASE_ANGLES[i] + flameRad * 0.35f
                            val drift = ((sin(flameRad + i * 1.4f) + 1f) * 0.5f)
                            val sr = baseR + (8f + drift * 18f).dp.toPx()
                            val sparkAlpha = (1f - drift) * 0.78f * intensity.coerceAtMost(1f)
                            if (sparkAlpha > 0.1f) {
                                drawCircle(
                                    color = (if (i % 2 == 0) LuminousGreenCore else accent2).copy(alpha = sparkAlpha),
                                    radius = (1.2f + (1f - drift) * 1.5f).dp.toPx(),
                                    center = Offset(cx + cos(angle) * sr, cy + sin(angle) * sr)
                                )
                            }
                        }
                    }
                }
        ) { /* Zero-allocation drawWithCache */ }

        // Tactile inner glass connect circle with top specular sheen
        Box(
            modifier = Modifier
                .size(142.dp)
                .shadow(
                    elevation = if (isActive) 18.dp else 10.dp,
                    shape = CircleShape,
                    ambientColor = accent,
                    spotColor = accent2
                )
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                        )
                    )
                )
                .border(2.5.dp, ringBrush, CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, color = accent),
                    onClickLabel = contentDescription,
                    onClick = onClick
                )
                .testTag("connect_orb_button"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(142.dp)) {
                drawArc(
                    color = Color.White.copy(alpha = 0.14f),
                    startAngle = 215f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(10.dp.toPx(), 10.dp.toPx()),
                    size = Size(size.width - 20.dp.toPx(), size.height - 20.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = accent,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private const val TWO_PI = (2.0 * PI).toFloat()
private const val FLAME_SEGMENTS = 36
private val UNIT_COS = FloatArray(FLAME_SEGMENTS) { cos(it * TWO_PI / FLAME_SEGMENTS) }
private val UNIT_SIN = FloatArray(FLAME_SEGMENTS) { sin(it * TWO_PI / FLAME_SEGMENTS) }
private val UNIT_THETA = FloatArray(FLAME_SEGMENTS) { it * TWO_PI / FLAME_SEGMENTS }

private const val SPARK_COUNT = 8
private val SPARK_BASE_ANGLES = FloatArray(SPARK_COUNT) { it * TWO_PI / SPARK_COUNT }

private fun buildFlamePathLut(
    path: Path,
    cx: Float,
    cy: Float,
    baseRadius: Float,
    amplitude: Float,
    phase: Float,
    secondaryPhase: Float
) {
    path.reset()
    for (i in 0 until FLAME_SEGMENTS) {
        val theta = UNIT_THETA[i]
        val wave = 0.58f * sin(5f * theta + phase) + 0.42f * cos(9f * theta + secondaryPhase)
        val r = baseRadius + wave * amplitude
        val x = cx + UNIT_COS[i] * r
        val y = cy + UNIT_SIN[i] * r
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
}
