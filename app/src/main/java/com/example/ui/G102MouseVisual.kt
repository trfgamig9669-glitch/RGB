package com.example.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.R
import com.example.controller.RgbLightState
import com.example.ui.theme.BorderNavy
import com.example.ui.theme.ElectricPurple
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.NeonBlueSoft
import com.example.ui.theme.NeonViolet

/**
 * Custom Canvas illustration of the Logitech G102 LIGHTSYNC wired gaming mouse.
 * Reflects verified hardware RGB ON/OFF lighting states with smooth spring-driven
 * neon cyan/purple illumination on the iconic U-shaped LIGHTSYNC arc and G emblem.
 */
@Composable
fun G102MouseVisual(
    rgbState: RgbLightState,
    isConnected: Boolean,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.mouse_visual_description)

    val targetGlow = when {
        !isConnected -> 0.12f
        rgbState == RgbLightState.ON -> 1.0f
        rgbState == RgbLightState.OFF -> 0.0f
        else -> 0.30f // Unknown / freshly connected
    }

    val glowAlpha by animateFloatAsState(
        targetValue = targetGlow,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "rgbGlowAlpha",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "lightsyncPulse")
    val pulseFactor by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseFactor",
    )

    val effectiveGlow = if (rgbState == RgbLightState.ON && isConnected) {
        glowAlpha * pulseFactor
    } else {
        glowAlpha
    }

    Box(
        modifier = modifier
            .aspectRatio(0.68f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f

            // Ambient radial under-glow beneath mouse chassis
            if (effectiveGlow > 0.02f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            NeonBlue.copy(alpha = 0.24f * effectiveGlow),
                            ElectricPurple.copy(alpha = 0.16f * effectiveGlow),
                            Color.Transparent,
                        ),
                        center = Offset(cx, h * 0.60f),
                        radius = w * 0.58f,
                    ),
                    radius = w * 0.58f,
                    center = Offset(cx, h * 0.60f),
                )
            }

            // USB Cable + Stress Relief Boot at top
            val bodyTop = h * 0.15f
            val bodyBottom = h * 0.91f
            val bodyHeight = bodyBottom - bodyTop

            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xFF1E2A4A),
                        Color(0xFF283760),
                    ),
                    startY = 0f,
                    endY = bodyTop,
                ),
                start = Offset(cx, 0f),
                end = Offset(cx, bodyTop),
                strokeWidth = w * 0.028f,
                cap = StrokeCap.Round,
            )

            // Stress relief collar
            drawRoundRect(
                color = Color(0xFF1A2442),
                topLeft = Offset(cx - w * 0.036f, bodyTop - h * 0.035f),
                size = Size(w * 0.072f, h * 0.045f),
                cornerRadius = CornerRadius(w * 0.018f, w * 0.018f),
            )

            // Side thumb buttons (left side silhouette)
            val thumbTop = h * 0.40f
            drawRoundRect(
                color = Color(0xFF1C2747),
                topLeft = Offset(cx - w * 0.285f, thumbTop),
                size = Size(w * 0.032f, h * 0.085f),
                cornerRadius = CornerRadius(w * 0.016f, w * 0.016f),
            )
            drawRoundRect(
                color = Color(0xFF1C2747),
                topLeft = Offset(cx - w * 0.285f, thumbTop + h * 0.098f),
                size = Size(w * 0.030f, h * 0.078f),
                cornerRadius = CornerRadius(w * 0.015f, w * 0.015f),
            )

            // Iconic G102 symmetrical egg-shaped shell path
            val shellPath = Path().apply {
                moveTo(cx, bodyTop)
                // Top-right front curve
                cubicTo(
                    cx + w * 0.19f, bodyTop,
                    cx + w * 0.255f, bodyTop + bodyHeight * 0.08f,
                    cx + w * 0.258f, bodyTop + bodyHeight * 0.30f,
                )
                // Right waist & wide palm curve
                cubicTo(
                    cx + w * 0.260f, bodyTop + bodyHeight * 0.50f,
                    cx + w * 0.282f, bodyTop + bodyHeight * 0.68f,
                    cx + w * 0.245f, bodyTop + bodyHeight * 0.84f,
                )
                // Rear bottom arc
                cubicTo(
                    cx + w * 0.205f, bodyBottom + h * 0.01f,
                    cx - w * 0.205f, bodyBottom + h * 0.01f,
                    cx - w * 0.245f, bodyTop + bodyHeight * 0.84f,
                )
                // Left waist & wide palm curve
                cubicTo(
                    cx - w * 0.282f, bodyTop + bodyHeight * 0.68f,
                    cx - w * 0.260f, bodyTop + bodyHeight * 0.50f,
                    cx - w * 0.258f, bodyTop + bodyHeight * 0.30f,
                )
                // Top-left front curve
                cubicTo(
                    cx - w * 0.255f, bodyTop + bodyHeight * 0.08f,
                    cx - w * 0.19f, bodyTop,
                    cx, bodyTop,
                )
                close()
            }

            // Mouse shell fill
            drawPath(
                path = shellPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF19223E),
                        Color(0xFF111830),
                        Color(0xFF0B1022),
                    ),
                    startY = bodyTop,
                    endY = bodyBottom,
                ),
            )

            // Crisp metallic rim around mouse shell
            drawPath(
                path = shellPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        if (effectiveGlow > 0.2f) {
                            NeonBlue.copy(alpha = 0.45f * effectiveGlow)
                        } else {
                            BorderNavy
                        },
                        BorderNavy.copy(alpha = 0.7f),
                        if (effectiveGlow > 0.2f) {
                            ElectricPurple.copy(alpha = 0.55f * effectiveGlow)
                        } else {
                            BorderNavy
                        },
                    ),
                ),
                style = Stroke(width = w * 0.009f),
            )

            // Split L/R button divider line & angled palm seam
            val seamY = bodyTop + bodyHeight * 0.37f
            drawLine(
                color = Color(0xFF070B17),
                start = Offset(cx, bodyTop + h * 0.005f),
                end = Offset(cx, seamY),
                strokeWidth = w * 0.008f,
            )

            val seamPath = Path().apply {
                moveTo(cx - w * 0.256f, bodyTop + bodyHeight * 0.31f)
                quadraticTo(cx, seamY + h * 0.025f, cx + w * 0.256f, bodyTop + bodyHeight * 0.31f)
            }
            drawPath(
                path = seamPath,
                color = Color(0xFF070B17),
                style = Stroke(width = w * 0.008f),
            )

            // Center scroll wheel housing & rubber wheel
            val wheelW = w * 0.068f
            val wheelH = h * 0.115f
            val wheelTop = bodyTop + bodyHeight * 0.085f
            drawRoundRect(
                color = Color(0xFF070B16),
                topLeft = Offset(cx - wheelW * 0.65f, wheelTop - h * 0.01f),
                size = Size(wheelW * 1.3f, wheelH + h * 0.02f),
                cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
            )
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF28345A), Color(0xFF151C34)),
                ),
                topLeft = Offset(cx - wheelW * 0.5f, wheelTop),
                size = Size(wheelW, wheelH),
                cornerRadius = CornerRadius(w * 0.025f, w * 0.025f),
            )

            // Scroll wheel grooves
            for (g in 1..5) {
                val gy = wheelTop + (wheelH / 6f) * g
                drawLine(
                    color = Color(0xFF0C1224),
                    start = Offset(cx - wheelW * 0.42f, gy),
                    end = Offset(cx + wheelW * 0.42f, gy),
                    strokeWidth = w * 0.005f,
                )
            }

            // Center DPI hardware button silhouette (static visual detail only)
            drawRoundRect(
                color = Color(0xFF1F2A4D),
                topLeft = Offset(cx - w * 0.024f, wheelTop + wheelH + h * 0.026f),
                size = Size(w * 0.048f, h * 0.034f),
                cornerRadius = CornerRadius(w * 0.014f, w * 0.014f),
            )

            // Iconic G102 LIGHTSYNC U-shaped rear LED arc
            val arcPath = Path().apply {
                moveTo(cx - w * 0.212f, bodyTop + bodyHeight * 0.54f)
                cubicTo(
                    cx - w * 0.222f, bodyTop + bodyHeight * 0.72f,
                    cx - w * 0.165f, bodyTop + bodyHeight * 0.875f,
                    cx, bodyTop + bodyHeight * 0.885f,
                )
                cubicTo(
                    cx + w * 0.165f, bodyTop + bodyHeight * 0.875f,
                    cx + w * 0.222f, bodyTop + bodyHeight * 0.72f,
                    cx + w * 0.212f, bodyTop + bodyHeight * 0.54f,
                )
            }

            // Recessed dark diffuser groove
            drawPath(
                path = arcPath,
                color = Color(0xFF060914),
                style = Stroke(
                    width = w * 0.034f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )

            val arcInactiveBrush = Brush.horizontalGradient(
                colors = listOf(Color(0xFF1C243D), Color(0xFF232C4A), Color(0xFF1C243D)),
                startX = cx - w * 0.22f,
                endX = cx + w * 0.22f,
            )

            drawPath(
                path = arcPath,
                brush = arcInactiveBrush,
                style = Stroke(
                    width = w * 0.018f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )

            if (effectiveGlow > 0.01f) {
                val neonArcBrush = Brush.horizontalGradient(
                    colors = listOf(
                        NeonBlue.copy(alpha = effectiveGlow),
                        NeonBlueSoft.copy(alpha = effectiveGlow),
                        NeonViolet.copy(alpha = effectiveGlow),
                        ElectricPurple.copy(alpha = effectiveGlow),
                    ),
                    startX = cx - w * 0.22f,
                    endX = cx + w * 0.22f,
                )

                // Outer bloom
                drawPath(
                    path = arcPath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            NeonBlue.copy(alpha = 0.35f * effectiveGlow),
                            ElectricPurple.copy(alpha = 0.35f * effectiveGlow),
                        ),
                        startX = cx - w * 0.22f,
                        endX = cx + w * 0.22f,
                    ),
                    style = Stroke(
                        width = w * 0.056f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Bright core LED tube
                drawPath(
                    path = arcPath,
                    brush = neonArcBrush,
                    style = Stroke(
                        width = w * 0.019f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            // G Emblem inside palm zone
            val gCenter = Offset(cx, bodyTop + bodyHeight * 0.675f)
            val gRadius = w * 0.054f
            val gColor = if (effectiveGlow > 0.05f) {
                NeonBlueSoft.copy(alpha = (0.3f + 0.7f * effectiveGlow).coerceIn(0f, 1f))
            } else {
                Color(0xFF273356)
            }

            if (effectiveGlow > 0.05f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            NeonBlue.copy(alpha = 0.30f * effectiveGlow),
                            Color.Transparent,
                        ),
                        center = gCenter,
                        radius = gRadius * 2.2f,
                    ),
                    radius = gRadius * 2.2f,
                    center = gCenter,
                )
            }

            drawArc(
                color = gColor,
                startAngle = 35f,
                sweepAngle = 290f,
                useCenter = false,
                topLeft = Offset(gCenter.x - gRadius, gCenter.y - gRadius),
                size = Size(gRadius * 2f, gRadius * 2f),
                style = Stroke(width = w * 0.017f, cap = StrokeCap.Round),
            )
            drawLine(
                color = gColor,
                start = Offset(gCenter.x + gRadius * 0.08f, gCenter.y + gRadius * 0.05f),
                end = Offset(gCenter.x + gRadius * 0.92f, gCenter.y + gRadius * 0.05f),
                strokeWidth = w * 0.017f,
                cap = StrokeCap.Round,
            )
        }
    }
}
