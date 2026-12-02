package com.example.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassTintDark
import kotlin.math.min

/**
 * Physics-inspired AGSL Liquid Glass Fragment Shader for Android 13+ (API 33+).
 *
 * Parameter Tuning Notes:
 * - uEdgeFalloff (0.10..0.60, default 0.28): Controls the normalized perimeter band width where
 *   curved refraction and dispersion occur. Lower values create a razor-thin jewel bevel;
 *   higher values produce a thick, domed liquid meniscus.
 * - uLensZoom (0.90..1.15, default 1.04): Subtle central magnification (< 1.0 = concave lens,
 *   > 1.0 = convex magnifying glass) simulating optical glass thickness.
 * - uRefractionCurve (1.0..4.0, default 2.2): Exponent shaping the perimeter falloff curve.
 *   Higher powers keep the central typography crisp while concentrating bending at the rim.
 * - uDispersion (0.00..0.30, default 0.08): Chromatic aberration offset along the SDF edge normal,
 *   splitting R/G/B backdrop samples into prismatic fringes along curved glass edges.
 */
const val SHRED_LIQUID_GLASS_AGSL = """
    uniform shader content;
    uniform float2 uSize;
    uniform float uCornerRadius;
    uniform float uRefraction;
    uniform float uEdgeFalloff;
    uniform float uLensZoom;
    uniform float uRefractionCurve;
    uniform float uDispersion;
    uniform float uTintAlpha;

    float sdRoundedBox(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + float2(r);
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    half4 main(float2 fragCoord) {
        float2 safeSize = max(uSize, float2(2.0, 2.0));
        float2 halfSize = safeSize * 0.5;
        float2 center = halfSize;
        float2 p = fragCoord - center;

        float maxRadius = min(halfSize.x, halfSize.y);
        float r = clamp(uCornerRadius, 1.0, maxRadius);

        // Exact rounded-box signed distance field
        float dist = sdRoundedBox(p, halfSize, r);

        // Smooth edge proximity factor normalized by uEdgeFalloff * min(width, height)
        float minDim = min(safeSize.x, safeSize.y);
        float zoneWidth = max(uEdgeFalloff * minDim, 1.0);
        float inward = max(-dist, 0.0);
        float edgeFactor = clamp(1.0 - (inward / zoneWidth), 0.0, 1.0);

        // Surface normal via finite-difference SDF gradient (guarded for zero-length at center)
        float2 eps = float2(1.5, 0.0);
        float gx = sdRoundedBox(p + eps.xy, halfSize, r) - sdRoundedBox(p - eps.xy, halfSize, r);
        float gy = sdRoundedBox(p + eps.yx, halfSize, r) - sdRoundedBox(p - eps.yx, halfSize, r);
        float2 grad = float2(gx, gy);
        float gradLen = length(grad);
        float2 normal = gradLen > 0.0001 ? (grad / gradLen) : float2(0.0, 0.0);

        // Exponential falloff curve keeping center legible while bending perimeter rays
        float curveWeight = edgeFactor > 0.0001 ? pow(edgeFactor, max(uRefractionCurve, 1.0)) : 0.0;

        // Center convex lens magnification + perimeter refraction warp along edge normal
        float safeZoom = clamp(uLensZoom, 0.5, 1.5);
        float2 zoomedCoord = (fragCoord - center) / safeZoom + center;
        float refractPixels = uRefraction * curveWeight * minDim * 0.14;
        float2 refractedBase = zoomedCoord - normal * refractPixels;

        // Prismatic RGB chromatic dispersion along refracted edge normal
        float dispPixels = uDispersion * curveWeight * minDim * 0.10;
        float2 minBound = float2(0.5, 0.5);
        float2 maxBound = safeSize - float2(0.5, 0.5);

        float2 coordR = clamp(refractedBase + normal * dispPixels, minBound, maxBound);
        float2 coordG = clamp(refractedBase, minBound, maxBound);
        float2 coordB = clamp(refractedBase - normal * dispPixels, minBound, maxBound);

        half4 sampleR = content.eval(coordR);
        half4 sampleG = content.eval(coordG);
        half4 sampleB = content.eval(coordB);

        half3 glassRgb = half3(sampleR.r, sampleG.g, sampleB.b);

        // Subtle obsidian tint scrim + internal caustic depth shading
        half3 obsidianTint = half3(0.028, 0.042, 0.072);
        float topLight = clamp(dot(-normal, float2(-0.707, -0.707)), 0.0, 1.0);
        half causticSheen = half(curveWeight * topLight * 0.14);
        half edgeDepth = half(curveWeight * 0.08);

        half3 shaded = mix(glassRgb, obsidianTint, half(clamp(uTintAlpha, 0.05, 0.90)));
        shaded += half3(causticSheen * 0.75, causticSheen * 0.95, causticSheen);
        shaded -= half3(edgeDepth * 0.35);
        shaded = clamp(shaded, half3(0.0), half3(1.0));

        float insideMask = 1.0 - smoothstep(-1.0, 1.0, dist);
        half outAlpha = clamp(sampleG.a, half(0.92), half(1.0)) * half(insideMask);
        return half4(shaded * outAlpha, outAlpha);
    }
"""

@Immutable
data class LiquidGlassState(
    val cornerRadiusDp: Float = 24f,
    val blurRadiusDp: Float = 18f,
    val refractionStrength: Float = 0.45f,
    val specularRimAlpha: Float = 0.75f,
    val tintScrimAlpha: Float = 0.42f,
    val accentGlowAlpha: Float = 0.35f,
    val edgeFalloff: Float = 0.28f,
    val lensZoom: Float = 1.04f,
    val refractionCurve: Float = 2.2f,
    val dispersion: Float = 0.08f
) {
    companion object {
        val Default = LiquidGlassState()
    }
}

@Stable
class LiquidGlassBackdropSource(
    val graphicsLayer: GraphicsLayer
) {
    var hostOffsetInRoot by mutableStateOf(Offset.Zero)
}

val LocalLiquidGlassBackdrop = compositionLocalOf<LiquidGlassBackdropSource?> { null }

/**
 * Wraps a visual layer (such as an animated nebula backdrop or underlying screen) so child
 * [LiquidGlassSurface] composables can sample, blur, refract, and disperse it in real time.
 */
@Composable
fun LiquidGlassBackdropHost(
    modifier: Modifier = Modifier,
    backdropContent: @Composable BoxScope.() -> Unit,
    overlayContent: @Composable BoxScope.() -> Unit
) {
    val backdropLayer = rememberGraphicsLayer()
    val backdropSource = remember(backdropLayer) { LiquidGlassBackdropSource(backdropLayer) }

    Box(
        modifier = modifier.onGloballyPositioned { coords ->
            backdropSource.hostOffsetInRoot = coords.positionInRoot()
        }
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    backdropLayer.record {
                        this@drawWithContent.drawContent()
                    }
                    drawLayer(backdropLayer)
                },
            content = backdropContent
        )

        CompositionLocalProvider(LocalLiquidGlassBackdrop provides backdropSource) {
            overlayContent()
        }
    }
}

/**
 * Multi-layer physics-inspired Liquid Glass Surface:
 * - Layer 1: Backdrop Blur + AGSL SDF Refraction + Chromatic Dispersion (API 33+), Blur-only (API 31-32),
 *   or multi-stop frosted obsidian fallback (API < 31).
 * - Layer 2: Directional Specular Rim (1.2.dp) & Inner Depth Highlight (0.8.dp).
 * - Layer 3: Optional Ambient Accent Glow (Electric Cyan, Neon Violet, or Warning Amber).
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    state: LiquidGlassState = LiquidGlassState.Default,
    accentColor: Color? = ElectricCyan,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val backdropSource = LocalLiquidGlassBackdrop.current
    val shape = remember(state.cornerRadiusDp) { RoundedCornerShape(state.cornerRadiusDp.dp) }

    // Track card root coordinates without triggering composition on scroll
    var surfaceOffsetInRoot by remember { mutableStateOf(Offset.Zero) }

    // Pre-allocate AGSL RuntimeShader once on API 33+ (zero per-frame allocations)
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(SHRED_LIQUID_GLASS_AGSL)
        } else {
            null
        }
    }

    val cornerPx = with(density) { state.cornerRadiusDp.dp.toPx() }
    val blurPx = with(density) { state.blurRadiusDp.dp.toPx() }

    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                surfaceOffsetInRoot = coords.positionInRoot()
            }
            .clip(shape)
    ) {
        // LAYER 1: Backdrop Capture + Blur + AGSL Refraction & Dispersion
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val w = size.width.coerceAtLeast(2f)
                    val h = size.height.coerceAtLeast(2f)
                    val maxRadius = min(w, h) * 0.5f
                    val clampedCorner = cornerPx.coerceIn(1f, maxRadius)

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null) {
                        runtimeShader.setFloatUniform("uSize", w, h)
                        runtimeShader.setFloatUniform("uCornerRadius", clampedCorner)
                        runtimeShader.setFloatUniform("uRefraction", state.refractionStrength)
                        runtimeShader.setFloatUniform("uEdgeFalloff", state.edgeFalloff)
                        runtimeShader.setFloatUniform("uLensZoom", state.lensZoom)
                        runtimeShader.setFloatUniform("uRefractionCurve", state.refractionCurve)
                        runtimeShader.setFloatUniform("uDispersion", state.dispersion)
                        runtimeShader.setFloatUniform("uTintAlpha", state.tintScrimAlpha)

                        val shaderEffect = RenderEffect.createRuntimeShaderEffect(
                            runtimeShader,
                            "content"
                        )
                        val composedEffect = if (blurPx > 0.5f) {
                            val blurEffect = RenderEffect.createBlurEffect(
                                blurPx,
                                blurPx,
                                Shader.TileMode.CLAMP
                            )
                            RenderEffect.createChainEffect(shaderEffect, blurEffect)
                        } else {
                            shaderEffect
                        }
                        renderEffect = composedEffect.asComposeRenderEffect()
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f) {
                        renderEffect = RenderEffect.createBlurEffect(
                            blurPx,
                            blurPx,
                            Shader.TileMode.CLAMP
                        ).asComposeRenderEffect()
                    } else {
                        renderEffect = null
                    }
                }
                .drawWithCache {
                    val fallbackBrush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF141E33).copy(alpha = (state.tintScrimAlpha + 0.34f).coerceIn(0.45f, 0.94f)),
                            GlassTintDark.copy(alpha = (state.tintScrimAlpha + 0.42f).coerceIn(0.55f, 0.96f))
                        )
                    )
                    val api31ScrimColor = GlassTintDark.copy(alpha = state.tintScrimAlpha)

                    onDrawWithContent {
                        val layer = backdropSource?.graphicsLayer
                        if (layer != null && layer.size.width > 0 && layer.size.height > 0) {
                            val hostPos = backdropSource.hostOffsetInRoot
                            val dx = -(surfaceOffsetInRoot.x - hostPos.x)
                            val dy = -(surfaceOffsetInRoot.y - hostPos.y)
                            translate(left = dx, top = dy) {
                                drawLayer(layer)
                            }
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                drawRect(color = api31ScrimColor)
                            }
                        } else {
                            drawRect(brush = fallbackBrush)
                        }
                    }
                }
        )

        // LAYER 2 & 3: Directional Specular Rim, Inner Depth & Ambient Accent Glow
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithCache {
                    val strokePx = 1.2.dp.toPx()
                    val innerStrokePx = 0.8.dp.toPx()
                    val insetPx = 1.6.dp.toPx()
                    val cornerRadius = CornerRadius(cornerPx, cornerPx)
                    val innerCornerPx = (cornerPx - insetPx).coerceAtLeast(0f)
                    val innerCornerRadius = CornerRadius(innerCornerPx, innerCornerPx)

                    val rimAlpha = state.specularRimAlpha.coerceIn(0f, 1f)
                    val specularBrush = Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = 0.78f * rimAlpha),
                        0.28f to (accentColor ?: Color.White).copy(alpha = 0.34f * rimAlpha),
                        0.55f to Color.White.copy(alpha = 0.08f * rimAlpha),
                        0.82f to Color.White.copy(alpha = 0.05f * rimAlpha),
                        1.0f to Color.White.copy(alpha = 0.28f * rimAlpha),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )

                    val innerRimBrush = Brush.linearGradient(
                        0.0f to Color.White.copy(alpha = 0.22f * rimAlpha),
                        0.45f to Color.Transparent,
                        1.0f to (accentColor ?: Color.White).copy(alpha = 0.14f * rimAlpha),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height)
                    )

                    val glowAlpha = state.accentGlowAlpha.coerceIn(0f, 1f)
                    val radialGlowBrush = if (accentColor != null && glowAlpha > 0.01f) {
                        Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.22f * glowAlpha),
                                accentColor.copy(alpha = 0.07f * glowAlpha),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.18f, size.height * 0.12f),
                            radius = size.maxDimension * 0.85f
                        )
                    } else null

                    val glowBorderStroke = 2.0.dp.toPx()

                    onDrawBehind {
                        if (radialGlowBrush != null) {
                            drawRoundRect(
                                brush = radialGlowBrush,
                                cornerRadius = cornerRadius
                            )
                        }
                        if (accentColor != null && glowAlpha > 0.01f) {
                            drawRoundRect(
                                color = accentColor.copy(alpha = 0.26f * glowAlpha),
                                cornerRadius = cornerRadius,
                                style = Stroke(width = glowBorderStroke)
                            )
                        }
                        if (rimAlpha > 0.01f) {
                            drawRoundRect(
                                brush = innerRimBrush,
                                topLeft = Offset(insetPx, insetPx),
                                size = Size(
                                    width = (size.width - insetPx * 2f).coerceAtLeast(1f),
                                    height = (size.height - insetPx * 2f).coerceAtLeast(1f)
                                ),
                                cornerRadius = innerCornerRadius,
                                style = Stroke(width = innerStrokePx)
                            )
                            drawRoundRect(
                                brush = specularBrush,
                                cornerRadius = cornerRadius,
                                style = Stroke(width = strokePx)
                            )
                        }
                    }
                }
        )

        // Foreground Content
        Box(content = content)
    }
}
