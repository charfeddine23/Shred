package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.DeviceStorageTelemetry
import com.example.engine.formatBytes
import com.example.ui.glass.LiquidGlassState
import com.example.ui.glass.LiquidGlassSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.NeonViolet
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.VioletGlow
import com.example.ui.theme.WarningAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Rich, animated obsidian-and-nebula mesh gradient backdrop with high-contrast luminous ribbons
 * and geometric grid lines so AGSL refraction and RGB chromatic dispersion are clearly visible
 * as cards scroll over it.
 */
@Composable
fun AnimatedObsidianNebula(
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "nebula_motion")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "nebula_phase"
    )

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianDeep)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Cyan plasma orb
        val cyanCenter = Offset(
            x = w * (0.22f + 0.16f * cos(phase)),
            y = h * (0.20f + 0.10f * sin(phase * 1.2f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    ElectricCyan.copy(alpha = 0.36f),
                    ElectricCyan.copy(alpha = 0.11f),
                    Color.Transparent
                ),
                center = cyanCenter,
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = cyanCenter
        )

        // Neon Violet nebula cloud
        val violetCenter = Offset(
            x = w * (0.82f + 0.12f * sin(phase * 0.9f)),
            y = h * (0.46f + 0.14f * cos(phase))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    NeonViolet.copy(alpha = 0.48f),
                    VioletGlow.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = violetCenter,
                radius = w * 0.78f
            ),
            radius = w * 0.78f,
            center = violetCenter
        )

        // Warm Amber accent flare near lower third
        val amberCenter = Offset(
            x = w * (0.30f + 0.18f * sin(phase * 0.7f)),
            y = h * (0.82f + 0.08f * cos(phase * 1.1f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    WarningAmber.copy(alpha = 0.24f),
                    WarningAmber.copy(alpha = 0.06f),
                    Color.Transparent
                ),
                center = amberCenter,
                radius = w * 0.62f
            ),
            radius = w * 0.62f,
            center = amberCenter
        )

        // Crisp diagonal optical grid & refraction reference lines
        val spacing = 56.dp.toPx()
        val lineColor = Color.White.copy(alpha = 0.055f)
        var x = 0f
        while (x < w) {
            drawLine(
                color = lineColor,
                start = Offset(x, 0f),
                end = Offset(x, h),
                strokeWidth = 1.dp.toPx()
            )
            x += spacing
        }
        var y = 0f
        while (y < h) {
            drawLine(
                color = lineColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.dp.toPx()
            )
            y += spacing
        }

        // Luminous diagonal prism ribbon for crisp edge chromatic dispersion contrast
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    ElectricCyan.copy(alpha = 0.28f),
                    VioletGlow.copy(alpha = 0.30f),
                    WarningAmber.copy(alpha = 0.20f),
                    Color.Transparent
                ),
                start = Offset(0f, h * 0.18f),
                end = Offset(w, h * 0.68f)
            ),
            start = Offset(-w * 0.1f, h * 0.18f),
            end = Offset(w * 1.1f, h * 0.68f),
            strokeWidth = 3.dp.toPx()
        )
    }
}

/**
 * Glowing Pulse Gauge hero card powered by [LiquidGlassSurface].
 */
@Composable
fun StoragePulseGauge(
    telemetry: DeviceStorageTelemetry,
    reclaimableBytes: Long,
    reclaimedSessionBytes: Long,
    isScanning: Boolean,
    glassState: LiquidGlassState,
    onPulseScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animatedUsedFraction by animateFloatAsState(
        targetValue = telemetry.usedFraction,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "used_fraction"
    )
    val pulseTransition = rememberInfiniteTransition(label = "pulse_ring")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    LiquidGlassSurface(
        state = glassState,
        accentColor = ElectricCyan,
        modifier = modifier
            .fillMaxWidth()
            .testTag("pulse_gauge_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier.size(116.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 10.dp.toPx()
                    val pad = strokeWidth / 2f
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    val topLeft = Offset(pad, pad)

                    // Track
                    drawArc(
                        color = Color.White.copy(alpha = 0.08f),
                        startAngle = 135f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )

                    // Used Storage Arc
                    val sweep = (270f * animatedUsedFraction).coerceIn(4f, 270f)
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(ElectricCyan, VioletGlow, WarningAmber, ElectricCyan)
                        ),
                        startAngle = 135f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )

                    if (isScanning) {
                        drawArc(
                            color = ElectricCyan.copy(alpha = pulseAlpha),
                            startAngle = 135f,
                            sweepAngle = 270f,
                            useCenter = false,
                            topLeft = Offset(pad + 6.dp.toPx(), pad + 6.dp.toPx()),
                            size = Size(arcSize.width - 12.dp.toPx(), arcSize.height - 12.dp.toPx()),
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${(animatedUsedFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = InkPrimary
                    )
                    Text(
                        text = "USED",
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Storage Pulse",
                    style = MaterialTheme.typography.titleLarge,
                    color = InkPrimary
                )
                Text(
                    text = "${formatBytes(telemetry.usedBytes)} / ${formatBytes(telemetry.totalBytes)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (reclaimableBytes > 0L) WarningAmber else ElectricCyan)
                    )
                    Text(
                        text = if (reclaimableBytes > 0L) {
                            "${formatBytes(reclaimableBytes)} reclaimable"
                        } else if (reclaimedSessionBytes > 0L) {
                            "${formatBytes(reclaimedSessionBytes)} shredded today"
                        } else {
                            "${formatBytes(telemetry.availableBytes)} free"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (reclaimableBytes > 0L) WarningAmber else InkMuted
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onPulseScan,
                    enabled = !isScanning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = ObsidianDeep,
                        disabledContainerColor = ElectricCyan.copy(alpha = 0.45f),
                        disabledContentColor = ObsidianDeep
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("pulse_scan_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Radar,
                        contentDescription = "Run Pulse Scan",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isScanning) "Scanning..." else "Pulse Scan",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
