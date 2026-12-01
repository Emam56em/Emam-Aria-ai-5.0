package com.example.feature.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.R
import com.example.core.model.OrbState
import com.example.ui.theme.AuroraCoral
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.AuroraEmerald
import com.example.ui.theme.AuroraIndigo
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun AriaOrb(
    state: OrbState,
    modifier: Modifier = Modifier,
    streamEnergy: Float = 0f
) {
    val orbDescription = stringResource(R.string.cd_aria_orb)
    val infiniteTransition = rememberInfiniteTransition(label = "aria_orb_transition")

    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_phase"
    )

    val fastPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_fast_phase"
    )

    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breathe"
    )

    val targetPrimaryColor = when (state) {
        OrbState.IDLE -> AuroraCyan
        OrbState.THINKING -> AuroraIndigo
        OrbState.SPEAKING -> AuroraEmerald
        OrbState.ERROR -> AuroraCoral
    }
    val targetSecondaryColor = when (state) {
        OrbState.IDLE -> AuroraIndigo
        OrbState.THINKING -> AuroraCyan
        OrbState.SPEAKING -> AuroraCyan
        OrbState.ERROR -> Color(0xFFF59E0B)
    }

    val primaryColor by animateColorAsState(
        targetValue = targetPrimaryColor,
        animationSpec = tween(420),
        label = "orb_primary_color"
    )
    val secondaryColor by animateColorAsState(
        targetValue = targetSecondaryColor,
        animationSpec = tween(420),
        label = "orb_secondary_color"
    )

    val targetAmplitude = when (state) {
        OrbState.IDLE -> 0.04f
        OrbState.THINKING -> 0.085f
        OrbState.SPEAKING -> 0.11f + (streamEnergy.coerceIn(0f, 1f) * 0.06f)
        OrbState.ERROR -> 0.03f
    }
    val waveAmplitude by animateFloatAsState(
        targetValue = targetAmplitude,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 220f),
        label = "orb_amplitude"
    )

    val activePhase = when (state) {
        OrbState.IDLE -> phase
        OrbState.THINKING -> fastPhase
        OrbState.SPEAKING -> fastPhase * 1.4f
        OrbState.ERROR -> phase * 0.5f
    }

    Canvas(
        modifier = modifier.semantics {
            contentDescription = orbDescription
        }
    ) {
        val minDim = size.minDimension
        val center = Offset(size.width / 2f, size.height / 2f)
        val baseRadius = minDim * 0.30f * breathe

        // 1. Ambient outer aura
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryColor.copy(alpha = 0.34f),
                    secondaryColor.copy(alpha = 0.14f),
                    Color.Transparent
                ),
                center = center,
                radius = minDim * 0.5f
            ),
            radius = minDim * 0.5f,
            center = center
        )

        // 2. Speaking / Thinking harmonic outer ripple rings
        if (state == OrbState.SPEAKING || state == OrbState.THINKING) {
            val rippleProgress = (fastPhase / (2f * PI.toFloat())).coerceIn(0f, 1f)
            val rippleRadius = baseRadius * (1.12f + rippleProgress * 0.42f)
            val rippleAlpha = (1f - rippleProgress) * 0.45f
            drawCircle(
                color = primaryColor.copy(alpha = rippleAlpha),
                radius = rippleRadius,
                center = center,
                style = Stroke(width = (minDim * 0.015f).coerceAtLeast(1.5f))
            )
        }

        // 3. Organic harmonic plasma rings
        drawHarmonicRing(
            center = center,
            baseRadius = baseRadius * 1.15f,
            amplitude = baseRadius * waveAmplitude,
            phase = activePhase,
            lobes = if (state == OrbState.SPEAKING) 5 else 3,
            color = secondaryColor.copy(alpha = 0.65f),
            strokeWidth = (minDim * 0.02f).coerceAtLeast(1.5f)
        )

        drawHarmonicRing(
            center = center,
            baseRadius = baseRadius * 1.04f,
            amplitude = baseRadius * waveAmplitude * 0.85f,
            phase = -activePhase * 1.3f,
            lobes = if (state == OrbState.THINKING) 4 else 3,
            color = primaryColor.copy(alpha = 0.85f),
            strokeWidth = (minDim * 0.024f).coerceAtLeast(2f)
        )

        // 4. Luminous core sphere
        val coreOffset = Offset(
            x = center.x + cos(activePhase) * (baseRadius * 0.05f),
            y = center.y + sin(activePhase) * (baseRadius * 0.05f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.94f),
                    primaryColor.copy(alpha = 0.92f),
                    secondaryColor.copy(alpha = 0.85f),
                    secondaryColor.copy(alpha = 0.2f)
                ),
                center = Offset(
                    coreOffset.x - baseRadius * 0.22f,
                    coreOffset.y - baseRadius * 0.22f
                ),
                radius = baseRadius * 1.15f
            ),
            radius = baseRadius * 0.84f,
            center = center
        )

        // 5. Orbiting neural spark nodes for Thinking & Speaking
        val nodeCount = when (state) {
            OrbState.THINKING -> 3
            OrbState.SPEAKING -> 4
            else -> 2
        }
        val orbitRadius = baseRadius * 1.28f
        for (i in 0 until nodeCount) {
            val angle = activePhase + (i * (2f * PI.toFloat() / nodeCount))
            val nx = center.x + cos(angle) * orbitRadius
            val ny = center.y + sin(angle * (if (state == OrbState.THINKING) 1.0 else 0.85)) * orbitRadius
            val nodeRadius = (minDim * 0.026f).coerceAtLeast(2f)
            drawCircle(
                color = if (i % 2 == 0) primaryColor else Color.White.copy(alpha = 0.9f),
                radius = nodeRadius,
                center = Offset(nx, ny.toFloat())
            )
        }
    }
}

private fun DrawScope.drawHarmonicRing(
    center: Offset,
    baseRadius: Float,
    amplitude: Float,
    phase: Float,
    lobes: Int,
    color: Color,
    strokeWidth: Float
) {
    val path = Path()
    val steps = 72
    for (i in 0..steps) {
        val theta = (i.toFloat() / steps) * (2f * PI.toFloat())
        val modulation = sin(theta * lobes + phase) * amplitude +
            cos(theta * (lobes + 2) - phase * 0.7f) * (amplitude * 0.4f)
        val r = baseRadius + modulation
        val x = center.x + cos(theta) * r
        val y = center.y + sin(theta) * r
        if (i == 0) {
            path.moveTo(x, y)
        } else {
            path.lineTo(x, y)
        }
    }
    path.close()
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
    )
}
