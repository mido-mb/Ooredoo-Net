package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.AirplanemodeInactive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CockpitWhite
import com.example.ui.theme.CrimsonBright
import com.example.ui.theme.CrimsonCore
import com.example.ui.theme.CrimsonDarkEdge
import com.example.ui.theme.CrimsonDeep
import com.example.ui.theme.CrimsonGlow
import com.example.ui.theme.DeepSlateSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.WarningAmber
import kotlin.math.min

@Composable
fun RadarAirplaneButton(
    isRunning: Boolean,
    targetAirplaneOn: Boolean,
    progressFraction: Float,
    pulseEventId: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "button_press_scale",
    )

    // Continuous radar sweep & breathing animations
    val infiniteTransition = rememberInfiniteTransition(label = "radar_infinite")

    val radarSweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "radar_sweep",
    )

    val idleBreath by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "idle_breath",
    )

    val sonarWave1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sonar_wave_1",
    )

    val sonarWave2 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, delayMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sonar_wave_2",
    )

    // Smooth airplane banking / hover float
    val planeHover by infiniteTransition.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "plane_hover",
    )

    val planeRotation by animateFloatAsState(
        targetValue = when {
            !isRunning -> 0f
            targetAirplaneOn -> 26f
            else -> -18f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "plane_rotation",
    )

    // Burst shockwave triggered on every ON/OFF cycle flip
    val burstProgress = remember { Animatable(1f) }
    LaunchedEffect(pulseEventId) {
        if (pulseEventId > 0L) {
            burstProgress.snapTo(0f)
            burstProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
            )
        }
    }

    val ringAccentColor by animateColorAsState(
        targetValue = when {
            !isRunning -> CrimsonCore.copy(alpha = 0.7f)
            targetAirplaneOn -> CrimsonBright
            else -> SignalEmerald
        },
        animationSpec = tween(350),
        label = "ring_accent",
    )

    val buttonOuterHighlight by animateColorAsState(
        targetValue = when {
            isRunning && targetAirplaneOn -> CrimsonBright
            isRunning && !targetAirplaneOn -> Color(0xFFEA2F3B)
            else -> CrimsonCore
        },
        animationSpec = tween(350),
        label = "btn_highlight",
    )

    val cdText = stringResource(R.string.btn_airplane_cd)

    Box(
        modifier = modifier
            .aspectRatio(1f),
        contentAlignment = Alignment.Center,
    ) {
        // Outer radar rings, sonar waves, sweep wedge, and circular progress arc
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasSize = min(size.width, size.height)
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = canvasSize / 2f
            val bezelRadius = maxRadius * 0.74f
            val progressRadius = maxRadius * 0.79f

            // Subtle ambient radial glow behind button
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ringAccentColor.copy(alpha = if (isRunning) 0.34f else 0.18f),
                        ringAccentColor.copy(alpha = if (isRunning) 0.12f else 0.05f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = maxRadius * if (isRunning) 1.0f else idleBreath * 0.94f,
                ),
                radius = maxRadius,
                center = center,
            )

            // Static faint tactical grid rings
            listOf(0.86f, 0.97f).forEach { factor ->
                drawCircle(
                    color = HairlineBorder.copy(alpha = if (isRunning) 0.65f else 0.4f),
                    radius = maxRadius * factor,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }

            // Crosshair ticks at N/E/S/W
            val tickInner = maxRadius * 0.83f
            val tickOuter = maxRadius * 0.90f
            val tickColor = ringAccentColor.copy(alpha = if (isRunning) 0.75f else 0.35f)
            for (angle in listOf(0f, 90f, 180f, 270f)) {
                rotate(degrees = angle, pivot = center) {
                    drawLine(
                        color = tickColor,
                        start = Offset(center.x, center.y - tickOuter),
                        end = Offset(center.x, center.y - tickInner),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }

            // Expanding sonar pulse rings when active
            if (isRunning) {
                listOf(sonarWave1, sonarWave2).forEach { wave ->
                    val r = bezelRadius + (maxRadius - bezelRadius) * wave
                    val alpha = (1f - wave) * 0.55f
                    drawCircle(
                        color = ringAccentColor.copy(alpha = alpha),
                        radius = r,
                        center = center,
                        style = Stroke(width = (2.5f * (1f - wave * 0.5f)).dp.toPx()),
                    )
                }

                // Rotating radar sweep wedge
                rotate(degrees = radarSweepAngle, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0f to Color.Transparent,
                            0.75f to Color.Transparent,
                            0.94f to ringAccentColor.copy(alpha = 0.22f),
                            1f to ringAccentColor.copy(alpha = 0.50f),
                            center = center,
                        ),
                        startAngle = -60f,
                        sweepAngle = 60f,
                        useCenter = true,
                        topLeft = Offset(center.x - maxRadius * 0.96f, center.y - maxRadius * 0.96f),
                        size = Size(maxRadius * 1.92f, maxRadius * 1.92f),
                    )
                }
            }

            // Toggle shockwave burst animation on each ON/OFF flip
            if (burstProgress.value < 1f) {
                val b = burstProgress.value
                val r = bezelRadius * 0.95f + (maxRadius - bezelRadius * 0.7f) * b
                drawCircle(
                    color = (if (targetAirplaneOn) CrimsonGlow else SignalEmerald).copy(alpha = (1f - b) * 0.8f),
                    radius = r,
                    center = center,
                    style = Stroke(width = (6f * (1f - b)).dp.toPx()),
                )
            }

            // Recessed bezel track
            drawCircle(
                color = DeepSlateSurface,
                radius = bezelRadius,
                center = center,
            )
            drawCircle(
                color = HairlineBorder,
                radius = bezelRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )

            // Progress ring track
            val trackDiameter = progressRadius * 2f
            val arcTopLeft = Offset(center.x - progressRadius, center.y - progressRadius)
            drawArc(
                color = HairlineBorder.copy(alpha = 0.55f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = arcTopLeft,
                size = Size(trackDiameter, trackDiameter),
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
            )

            // Active countdown arc
            if (isRunning) {
                val sweep = (progressFraction.coerceIn(0f, 1f)) * 360f
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to ringAccentColor,
                        0.5f to if (targetAirplaneOn) WarningAmber else SignalEmerald,
                        1f to ringAccentColor,
                        center = center,
                    ),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = Size(trackDiameter, trackDiameter),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }

        // Tactile Big Red Airplane Sphere Button (66% of canvas box)
        Box(
            modifier = Modifier
                .fillMaxSize(0.65f)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .shadow(
                    elevation = if (isRunning) 28.dp else 18.dp,
                    shape = CircleShape,
                    ambientColor = CrimsonBright,
                    spotColor = CrimsonBright,
                )
                .clip(CircleShape)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            buttonOuterHighlight,
                            CrimsonCore,
                            CrimsonDeep,
                            CrimsonDarkEdge,
                        ),
                        center = Offset.Unspecified,
                    ),
                )
                .semantics {
                    contentDescription = cdText
                }
                .testTag("big_red_airplane_button")
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onClick()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            // Top glass specular rim highlight
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                drawArc(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.34f),
                            Color.White.copy(alpha = 0.04f),
                            Color.Transparent,
                        ),
                    ),
                    startAngle = 205f,
                    sweepAngle = 130f,
                    useCenter = false,
                    topLeft = Offset(center.x - r * 0.88f, center.y - r * 0.88f),
                    size = Size(r * 1.76f, r * 1.76f),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                )
                drawCircle(
                    color = Color.White.copy(alpha = if (isRunning) 0.24f else 0.14f),
                    radius = r * 0.96f,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                AnimatedContent(
                    targetState = isRunning && !targetAirplaneOn,
                    transitionSpec = {
                        (fadeIn(tween(220)) + scaleIn(initialScale = 0.78f)) togetherWith
                            (fadeOut(tween(180)) + scaleOut(targetScale = 1.18f))
                    },
                    label = "airplane_icon_switch",
                ) { isOffPhase ->
                    Icon(
                        imageVector = if (isOffPhase) {
                            Icons.Rounded.AirplanemodeInactive
                        } else {
                            Icons.Rounded.AirplanemodeActive
                        },
                        contentDescription = null,
                        tint = CockpitWhite,
                        modifier = Modifier
                            .size(84.dp)
                            .graphicsLayer {
                                rotationZ = planeRotation
                                translationY = if (isRunning) {
                                    planeHover * 1.4f
                                } else {
                                    planeHover * 0.8f
                                }
                            },
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = if (isRunning) {
                        stringResource(R.string.btn_tap_to_stop)
                    } else {
                        stringResource(R.string.btn_tap_to_start)
                    },
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 16.sp,
                        letterSpacing = 0.2.sp,
                    ),
                    color = CockpitWhite,
                )
            }
        }
    }
}
