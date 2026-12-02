package com.example.ui.glass

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.NeonViolet
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.VioletGlow
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Interactive "Optics Lab" Liquid Glass tuning sheet.
 * Renders using [LiquidGlassSurface] over the live dashboard backdrop so every slider change
 * updates AGSL uniforms (uEdgeFalloff, uLensZoom, uRefractionCurve, uDispersion, etc.) at 60-90 FPS.
 */
@Composable
fun OpticsControlsSheet(
    visible: Boolean,
    state: LiquidGlassState,
    onStateChange: (LiquidGlassState) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianDeep.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            LiquidGlassSurface(
                state = state,
                accentColor = ElectricCyan,
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .heightIn(max = 620.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .testTag("optics_controls_sheet")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    // Drag pill & header
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(42.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.35f))
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ElectricCyan.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "Optics Lab icon",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Optics & Shader Controls",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = InkPrimary
                                )
                                val pipelineTag = when {
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                                        "AGSL RuntimeShader + SDF Dispersion"
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                                        "RenderEffect Backdrop Blur"
                                    else ->
                                        "Multi-Layer Gradient Fallback"
                                }
                                Text(
                                    text = pipelineTag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan
                                )
                            }
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("optics_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close Optics Lab",
                                tint = InkSecondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SectionTitle(
                            title = "CORE SURFACE & BLUR",
                            accent = ElectricCyan
                        )

                        OpticSliderRow(
                            label = "Corner Radius",
                            valueText = "${state.cornerRadiusDp.roundToInt()} dp",
                            value = state.cornerRadiusDp,
                            valueRange = 8f..40f,
                            accent = ElectricCyan,
                            testTag = "slider_corner_radius",
                            onValueChange = { onStateChange(state.copy(cornerRadiusDp = it)) }
                        )

                        OpticSliderRow(
                            label = "Blur Intensity",
                            valueText = "${state.blurRadiusDp.roundToInt()} dp",
                            value = state.blurRadiusDp,
                            valueRange = 0f..40f,
                            accent = ElectricCyan,
                            testTag = "slider_blur_intensity",
                            onValueChange = { onStateChange(state.copy(blurRadiusDp = it)) }
                        )

                        OpticSliderRow(
                            label = "AGSL Refraction",
                            valueText = String.format(Locale.US, "%.2f", state.refractionStrength),
                            value = state.refractionStrength,
                            valueRange = 0f..1f,
                            accent = ElectricCyan,
                            testTag = "slider_agsl_refraction",
                            onValueChange = { onStateChange(state.copy(refractionStrength = it)) }
                        )

                        OpticSliderRow(
                            label = "Specular Rim",
                            valueText = "${(state.specularRimAlpha * 100).roundToInt()}%",
                            value = state.specularRimAlpha,
                            valueRange = 0f..1f,
                            accent = ElectricCyan,
                            testTag = "slider_specular_rim",
                            onValueChange = { onStateChange(state.copy(specularRimAlpha = it)) }
                        )

                        OpticSliderRow(
                            label = "Tint Scrim",
                            valueText = "${(state.tintScrimAlpha * 100).roundToInt()}%",
                            value = state.tintScrimAlpha,
                            valueRange = 0.10f..0.85f,
                            accent = ElectricCyan,
                            testTag = "slider_tint_scrim",
                            onValueChange = { onStateChange(state.copy(tintScrimAlpha = it)) }
                        )

                        OpticSliderRow(
                            label = "Accent Glow",
                            valueText = "${(state.accentGlowAlpha * 100).roundToInt()}%",
                            value = state.accentGlowAlpha,
                            valueRange = 0f..1f,
                            accent = ElectricCyan,
                            testTag = "slider_accent_glow",
                            onValueChange = { onStateChange(state.copy(accentGlowAlpha = it)) }
                        )

                        Spacer(modifier = Modifier.height(6.dp))
                        SectionTitle(
                            title = "OPTICAL AGSL UNIFORMS",
                            accent = VioletGlow
                        )

                        OpticSliderRow(
                            label = "Edge Falloff (uEdgeFalloff)",
                            valueText = "${(state.edgeFalloff * 100).roundToInt()}%",
                            value = state.edgeFalloff,
                            valueRange = 0.10f..0.60f,
                            accent = VioletGlow,
                            testTag = "slider_edge_falloff",
                            onValueChange = { onStateChange(state.copy(edgeFalloff = it)) }
                        )

                        OpticSliderRow(
                            label = "Lens Magnification (uLensZoom)",
                            valueText = String.format(Locale.US, "%.2fx", state.lensZoom),
                            value = state.lensZoom,
                            valueRange = 0.90f..1.15f,
                            accent = VioletGlow,
                            testTag = "slider_lens_zoom",
                            onValueChange = { onStateChange(state.copy(lensZoom = it)) }
                        )

                        OpticSliderRow(
                            label = "Refraction Curve (uRefractionCurve)",
                            valueText = String.format(Locale.US, "%.2f", state.refractionCurve),
                            value = state.refractionCurve,
                            valueRange = 1.0f..4.0f,
                            accent = VioletGlow,
                            testTag = "slider_refraction_curve",
                            onValueChange = { onStateChange(state.copy(refractionCurve = it)) }
                        )

                        OpticSliderRow(
                            label = "Chromatic Dispersion (uDispersion)",
                            valueText = "${(state.dispersion * 100).roundToInt()}%",
                            value = state.dispersion,
                            valueRange = 0.00f..0.30f,
                            accent = VioletGlow,
                            testTag = "slider_chromatic_dispersion",
                            onValueChange = { onStateChange(state.copy(dispersion = it)) }
                        )
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = onReset,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = NeonViolet.copy(alpha = 0.28f),
                                contentColor = InkPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("optics_reset_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Reset all 10 optics sliders",
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Reset All 10 Parameters",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(
    title: String,
    accent: Color
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = accent,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun OpticSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = InkPrimary
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = accent
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = InkMuted.copy(alpha = 0.28f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}
