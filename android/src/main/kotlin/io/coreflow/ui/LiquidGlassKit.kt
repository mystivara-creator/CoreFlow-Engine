package io.coreflow.ui

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader as AndroidShader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import kotlin.math.roundToInt

/* ============================================================================
 * CoreFlow MIUIX Compose × Apple iOS 26/27 Liquid Glass UI Kit
 *
 * Modular home for:
 * - Scroll Edge Progressive GPU Blur Curtains (HyperOsBoundaryBlurCurtain)
 * - Chained GPU Blur + AGSL Optical Liquid Glass Shader (Clear / Tinted)
 * - Floating Frosted Glass Dock with Interactive 3D Reflective Liquid Glass Lens
 * - Analytical AGSL Convex Liquid Glass Toggle Switch (zero boxy shadow artifact)
 * - Concentric 26.dp iOS Grouped Cards, Dividers, Headers, Footers & Rows
 * ============================================================================ */

internal data class NavTabSpec(
    val index: Int,
    val icon: ImageVector,
    val label: String,
    val badgeCount: Int = 0,
)

/**
 * Apple iOS 26/27 Scroll Edge Effect + 2-tier progressive GPU blur at top & bottom boundaries.
 * Keeps TopAppBar titles and subtitles razor sharp while smoothly dissolving scrolled cards beneath.
 */
@Composable
internal fun HyperOsBoundaryBlurCurtain(
    isTop: Boolean,
    height: Dp,
    backdropLayer: GraphicsLayer,
    contentPosInRoot: Offset,
    surfaceColor: Color,
    advancedTextures: Boolean,
    isFrostedGlass: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var curtainPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var deepPosInRoot by remember { mutableStateOf(Offset.Zero) }

    val midBlurPx = with(density) { (if (isFrostedGlass) 20.dp else 14.dp).toPx() }
    val deepBlurPx = with(density) { (if (isFrostedGlass) 40.dp else 30.dp).toPx() }

    val midMaskBrush = remember(isTop) {
        if (isTop) {
            Brush.verticalGradient(
                0.00f to Color.Black,
                0.56f to Color.Black,
                0.82f to Color.Black.copy(alpha = 0.45f),
                1.00f to Color.Transparent,
            )
        } else {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.20f to Color.Black.copy(alpha = 0.45f),
                0.50f to Color.Black,
                1.00f to Color.Black,
            )
        }
    }

    val deepMaskBrush = remember(isTop) {
        if (isTop) {
            Brush.verticalGradient(
                0.00f to Color.Black,
                0.52f to Color.Black.copy(alpha = 0.82f),
                1.00f to Color.Transparent,
            )
        } else {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.50f to Color.Black.copy(alpha = 0.80f),
                1.00f to Color.Black,
            )
        }
    }

    val scrimBrush = remember(isTop, surfaceColor, advancedTextures, isFrostedGlass) {
        val peakAlpha = when {
            !advancedTextures -> 0.98f
            isTop -> 0.92f
            isFrostedGlass -> 0.82f
            else -> 0.68f
        }
        val midAlpha = when {
            !advancedTextures -> 0.86f
            isTop -> 0.68f
            isFrostedGlass -> 0.46f
            else -> 0.30f
        }
        val tailAlpha = when {
            !advancedTextures -> 0.34f
            isTop -> 0.22f
            isFrostedGlass -> 0.14f
            else -> 0.08f
        }
        if (isTop) {
            Brush.verticalGradient(
                0.00f to surfaceColor.copy(alpha = peakAlpha),
                0.54f to surfaceColor.copy(alpha = midAlpha),
                0.82f to surfaceColor.copy(alpha = tailAlpha),
                1.00f to Color.Transparent,
            )
        } else {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.22f to surfaceColor.copy(alpha = tailAlpha),
                0.54f to surfaceColor.copy(alpha = midAlpha),
                1.00f to surfaceColor.copy(alpha = peakAlpha),
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                if ((pos - curtainPosInRoot).getDistanceSquared() > 0.25f) {
                    curtainPosInRoot = pos
                }
            },
    ) {
        if (advancedTextures) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = midMaskBrush, blendMode = BlendMode.DstIn)
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            clip = true
                            renderEffect = BlurEffect(midBlurPx, midBlurPx, TileMode.Clamp)
                        }
                        .drawWithContent {
                            if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                translate(
                                    left = contentPosInRoot.x - curtainPosInRoot.x,
                                    top = contentPosInRoot.y - curtainPosInRoot.y,
                                ) {
                                    drawLayer(backdropLayer)
                                }
                            }
                        },
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height * 0.66f)
                    .align(if (isTop) Alignment.TopCenter else Alignment.BottomCenter)
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        if ((pos - deepPosInRoot).getDistanceSquared() > 0.25f) {
                            deepPosInRoot = pos
                        }
                    }
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = deepMaskBrush, blendMode = BlendMode.DstIn)
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            clip = true
                            renderEffect = BlurEffect(deepBlurPx, deepBlurPx, TileMode.Clamp)
                        }
                        .drawWithContent {
                            if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                translate(
                                    left = contentPosInRoot.x - deepPosInRoot.x,
                                    top = contentPosInRoot.y - deepPosInRoot.y,
                                ) {
                                    drawLayer(backdropLayer)
                                }
                            }
                        },
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimBrush),
        )
    }
}

/**
 * Apple iOS 26/27 Liquid Glass AGSL optical shader (API 33+):
 * Chained directly after hardware GPU Gaussian blur:
 * - Analytical capsule SDF + Snell's Law curved edge lensing
 * - Optical RGB prism dispersion along curved glass bevels
 * - Luminous vibrancy lift & fine satin micro-grain for Tinted glass
 * - Razor-thin directional Fresnel rim reflection (zero thick hazy band)
 */
private const val HYPEROS_LIQUID_GLASS_AGSL = """
    uniform shader uContent;
    uniform float2 iResolution;
    uniform float uRefraction;
    uniform float uChromatic;
    uniform float uVibrancy;
    uniform float uFrosted;
    uniform float uIsDark;

    float sdCapsule(float2 p, float2 halfSize, float radius) {
        float2 q = abs(p) - (halfSize - float2(radius, radius));
        return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - radius;
    }

    float hash12(float2 p) {
        float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
        p3 += dot(p3, p3.yzx + float3(33.33, 33.33, 33.33));
        return fract((p3.x + p3.y) * p3.z);
    }

    half4 main(float2 fragCoord) {
        float2 size = max(iResolution, float2(4.0, 4.0));
        float2 center = size * 0.5;
        float2 p = fragCoord - center;
        float radius = min(center.x, center.y);

        float d = sdCapsule(p, center, radius);
        float depth = max(-d, 0.0);

        float2 eps = float2(1.0, 0.0);
        float gx = sdCapsule(p + eps.xy, center, radius) - sdCapsule(p - eps.xy, center, radius);
        float gy = sdCapsule(p + eps.yx, center, radius) - sdCapsule(p - eps.yx, center, radius);
        float2 grad = float2(gx, gy);
        float2 normal = grad / max(length(grad), 0.0001);

        float bevelWidth = max(radius * 0.72, 14.0);
        float edgeT = clamp(1.0 - (depth / bevelWidth), 0.0, 1.0);
        float curve = edgeT * edgeT * (2.35 - 1.35 * edgeT);

        float2 convexPull = (p / max(radius, 1.0)) * (radius * 0.052 * (1.0 - uFrosted));
        float2 refractOffset = normal * (curve * uRefraction) + convexPull * (1.0 - edgeT * 0.40);

        float2 minB = float2(1.0, 1.0);
        float2 maxB = size - float2(1.0, 1.0);
        float2 baseCoord = clamp(fragCoord - refractOffset, minB, maxB);
        half4 centerSample = uContent.eval(baseCoord);

        half3 rgb = centerSample.rgb;
        if (uChromatic > 0.01) {
            float chromaShift = curve * uChromatic;
            float2 rCoord = clamp(baseCoord - normal * chromaShift, minB, maxB);
            float2 bCoord = clamp(baseCoord + normal * chromaShift, minB, maxB);
            rgb = half3(
                uContent.eval(rCoord).r,
                centerSample.g,
                uContent.eval(bCoord).b
            );
        }

        half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
        rgb = mix(half3(luma, luma, luma), rgb, half(uVibrancy));

        if (uFrosted > 0.5) {
            float grain = (hash12(floor(fragCoord)) - 0.5) * 0.022;
            half g = half(grain);
            rgb += half3(g, g, g);
        }

        if (uIsDark > 0.5) {
            half darkScale = half(0.95 - 0.22 * uFrosted);
            half darkLift = half(0.025 + 0.045 * uFrosted);
            rgb = clamp(rgb * darkScale + half3(darkLift, darkLift, darkLift), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        } else {
            half lightMix = half(0.08 + 0.28 * uFrosted);
            rgb = clamp(mix(rgb, half3(1.0, 1.0, 1.0), lightMix), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        }

        // Razor-thin directional Fresnel rim reflection (crisp optical glint, never thick haze)
        float rimBand = smoothstep(0.86, 1.0, edgeT);
        float topLight = clamp(dot(normal, normalize(float2(-0.15, -0.99))), 0.0, 1.0);
        float bottomBounce = clamp(dot(normal, normalize(float2(0.18, 0.98))), 0.0, 1.0);
        float specular = rimBand * (topLight * (0.24 - 0.08 * uFrosted) + bottomBounce * (0.12 - 0.04 * uFrosted));
        float topSheen = (1.0 - smoothstep(0.0, 0.26, fragCoord.y / size.y)) * (0.024 - 0.010 * uFrosted);
        half specVal = half((specular + topSheen) * (uIsDark > 0.5 ? 0.40 : 0.78));

        rgb = clamp(rgb + half3(specVal, specVal, specVal), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        return half4(rgb, half(1.0));
    }
"""

internal fun buildHyperOsGlassRenderEffect(
    sizePx: IntSize,
    blurRadiusPx: Float,
    refractionPx: Float,
    chromaticPx: Float,
    isFrostedGlass: Boolean,
    dark: Boolean,
): RenderEffect {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sizePx.width > 4 && sizePx.height > 4) {
        val chained = runCatching {
            val shader = RuntimeShader(HYPEROS_LIQUID_GLASS_AGSL).apply {
                setFloatUniform("iResolution", sizePx.width.toFloat(), sizePx.height.toFloat())
                setFloatUniform("uRefraction", refractionPx)
                setFloatUniform("uChromatic", chromaticPx)
                setFloatUniform("uVibrancy", if (isFrostedGlass) 1.16f else if (dark) 1.34f else 1.30f)
                setFloatUniform("uFrosted", if (isFrostedGlass) 1f else 0f)
                setFloatUniform("uIsDark", if (dark) 1f else 0f)
            }
            val blurEffect = AndroidRenderEffect.createBlurEffect(
                blurRadiusPx,
                blurRadiusPx,
                AndroidShader.TileMode.CLAMP,
            )
            val opticalEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "uContent")
            AndroidRenderEffect.createChainEffect(opticalEffect, blurEffect).asComposeRenderEffect()
        }.getOrNull()
        if (chained != null) return chained
    }
    return BlurEffect(blurRadiusPx, blurRadiusPx, TileMode.Clamp)
}

/**
 * Refined iOS 26/27 Floating Glass Dock bottom navigation bar:
 * - Sleek 58.dp floating frosted glass pill with smooth GPU blur, razor-thin glossy rim,
 *   and soft floating shadow beneath.
 * - Active tab pill sits cleanly inside the dock (50.dp raised neutral glass pill with crisp
 *   specular reflection hairline), and fluidly expands into a magnifying, reflective 3D Liquid
 *   Glass droplet lens when tapped, pressed, or slid across tabs.
 */
@Composable
internal fun HyperOsFloatingPillNavBar(
    tabs: List<NavTabSpec>,
    selectedIndex: Int,
    pagerProgress: Float,
    backdropLayer: GraphicsLayer,
    contentPosInRoot: Offset,
    advancedTextures: Boolean,
    isFrostedGlass: Boolean,
    onSelect: (Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val pillShape = RoundedCornerShape(999.dp)

    var pillPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var pillSizePx by remember { mutableStateOf(IntSize.Zero) }
    var dropletPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var dropletSizePx by remember { mutableStateOf(IntSize.Zero) }
    var dragSlotFloat by remember { mutableStateOf<Float?>(null) }
    var isScrubbing by remember { mutableStateOf(false) }
    var lastScrubSlot by remember { mutableIntStateOf(-1) }
    var tapMorphActive by remember { mutableStateOf(false) }

    LaunchedEffect(tapMorphActive) {
        if (tapMorphActive) {
            delay(340L)
            tapMorphActive = false
        }
    }

    val maxSlot = (tabs.size - 1).coerceAtLeast(0).toFloat()
    val targetSlot = (dragSlotFloat ?: pagerProgress).coerceIn(0f, maxSlot)
    val animatedSlot by animateFloatAsState(
        targetValue = targetSlot,
        animationSpec = if (isScrubbing) {
            spring(dampingRatio = 0.86f, stiffness = 920f)
        } else {
            spring(dampingRatio = 0.72f, stiffness = 440f)
        },
        label = "floatingGlassSlot",
    )
    val dropletMorph by animateFloatAsState(
        targetValue = if (isScrubbing || tapMorphActive) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 460f),
        label = "floatingGlassDropletMorph",
    )

    val dockBlurPx = with(density) { (if (isFrostedGlass) 30.dp else 16.dp).toPx() }
    val dockRefractPx = with(density) { (if (isFrostedGlass) 4.dp else 10.dp).toPx() }
    val dockChromaPx = with(density) { (if (isFrostedGlass) 0.dp else 1.6.dp).toPx() }

    val dockRenderEffect = remember(pillSizePx, dockBlurPx, dockRefractPx, dockChromaPx, isFrostedGlass, dark) {
        buildHyperOsGlassRenderEffect(
            sizePx = pillSizePx,
            blurRadiusPx = dockBlurPx,
            refractionPx = dockRefractPx,
            chromaticPx = dockChromaPx,
            isFrostedGlass = isFrostedGlass,
            dark = dark,
        )
    }

    // Active Liquid Glass Lens: crisp 3.dp blur + strong 18.dp Snell's Law curved edge refraction + prism dispersion
    val dropletBlurPx = with(density) { 3.dp.toPx() }
    val dropletRefractPx = with(density) { 18.dp.toPx() }
    val dropletChromaPx = with(density) { 2.6.dp.toPx() }
    val dropletRenderEffect = remember(dropletSizePx, dropletBlurPx, dropletRefractPx, dropletChromaPx, dark) {
        buildHyperOsGlassRenderEffect(
            sizePx = dropletSizePx,
            blurRadiusPx = dropletBlurPx,
            refractionPx = dropletRefractPx,
            chromaticPx = dropletChromaPx,
            isFrostedGlass = false,
            dark = dark,
        )
    }

    val glassVeilBrush = when {
        !advancedTextures -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF1C1C1E).copy(alpha = 0.94f), Color(0xFF161618).copy(alpha = 0.94f))
            } else {
                listOf(Color.White.copy(alpha = 0.95f), Color(0xFFF5F7FA).copy(alpha = 0.95f))
            },
        )
        isFrostedGlass -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF20222A).copy(alpha = 0.72f), Color(0xFF16181F).copy(alpha = 0.78f))
            } else {
                listOf(Color(0xFFFCFDFF).copy(alpha = 0.74f), Color(0xFFF2F5FA).copy(alpha = 0.68f))
            },
        )
        else -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF22252E).copy(alpha = 0.52f), Color(0xFF151820).copy(alpha = 0.60f))
            } else {
                listOf(Color.White.copy(alpha = 0.56f), Color(0xFFF3F6FB).copy(alpha = 0.46f))
            },
        )
    }

    val capsuleRimBrush = if (dark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.24f),
                Color.White.copy(alpha = 0.06f),
                Color.White.copy(alpha = 0.14f),
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.94f),
                Color.White.copy(alpha = 0.46f),
                Color.Black.copy(alpha = 0.08f),
            ),
        )
    }

    val activeInk = if (dark) Color(0xFFFFFFFF) else Color(0xFF0A0C12)
    val inactiveInk = if (dark) Color(0xFF8E97A6) else Color(0xFF565E6B)
    val dockHeight = 58.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(dockHeight + 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            // LAYER 1: Floating Frosted Glass Pill Dock Background
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(dockHeight)
                    .align(Alignment.Center)
                    .shadow(
                        elevation = if (dark) 20.dp else 14.dp,
                        shape = pillShape,
                        ambientColor = Color.Black.copy(alpha = if (dark) 0.56f else 0.15f),
                        spotColor = Color.Black.copy(alpha = if (dark) 0.60f else 0.17f),
                    )
                    .clip(pillShape)
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        if ((pos - pillPosInRoot).getDistanceSquared() > 0.25f) {
                            pillPosInRoot = pos
                        }
                    },
            ) {
                if (advancedTextures) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .onSizeChanged { newSize ->
                                if (newSize != pillSizePx) {
                                    pillSizePx = newSize
                                }
                            }
                            .graphicsLayer {
                                clip = true
                                renderEffect = dockRenderEffect
                            }
                            .drawWithContent {
                                if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                    translate(
                                        left = contentPosInRoot.x - pillPosInRoot.x,
                                        top = contentPosInRoot.y - pillPosInRoot.y,
                                    ) {
                                        drawLayer(backdropLayer)
                                    }
                                }
                            },
                    )
                }

                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(glassVeilBrush)
                        .border(
                            BorderStroke(0.85.dp, capsuleRimBrush),
                            pillShape,
                        ),
                )
            }

            // LAYER 2: Interactive Surface — Sleek 3D Glass Active Pill (expands into reflective Liquid Glass lens on tap/slide)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
            ) {
                val slotCount = tabs.size.coerceAtLeast(1)
                val slotWidthDp = maxWidth / slotCount
                val slotWidthPx = (constraints.maxWidth.toFloat() / slotCount).coerceAtLeast(1f)
                val extraW = 5.dp * dropletMorph
                val indicatorWidthDp = slotWidthDp + extraW
                val indicatorHeightDp = 50.dp + 14.dp * dropletMorph
                val extraWpx = with(density) { extraW.toPx() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(tabs, slotWidthPx) {
                            detectHorizontalDragGestures(
                                onDragStart = { startOffset ->
                                    isScrubbing = true
                                    val pos = ((startOffset.x / slotWidthPx) - 0.5f).coerceIn(0f, maxSlot)
                                    dragSlotFloat = pos
                                    val idx = pos.roundToInt().coerceIn(0, tabs.lastIndex)
                                    lastScrubSlot = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(tabs[idx].index)
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    val cur = dragSlotFloat ?: pagerProgress
                                    val next = (cur + dragAmount / slotWidthPx).coerceIn(0f, maxSlot)
                                    dragSlotFloat = next
                                    val idx = next.roundToInt().coerceIn(0, tabs.lastIndex)
                                    if (idx != lastScrubSlot) {
                                        lastScrubSlot = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelect(tabs[idx].index)
                                    }
                                },
                                onDragEnd = {
                                    val finalIdx = (dragSlotFloat ?: pagerProgress).roundToInt().coerceIn(0, tabs.lastIndex)
                                    onSelect(tabs[finalIdx].index)
                                    isScrubbing = false
                                    dragSlotFloat = null
                                    lastScrubSlot = -1
                                },
                                onDragCancel = {
                                    isScrubbing = false
                                    dragSlotFloat = null
                                    lastScrubSlot = -1
                                },
                            )
                        },
                ) {
                    // Active Tab Indicator: clean raised glass pill -> reflective 3D Liquid Glass magnifying lens on tap/slide
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset {
                                IntOffset(
                                    x = (animatedSlot * slotWidthPx - extraWpx * 0.5f).roundToInt(),
                                    y = 0,
                                )
                            }
                            .size(width = indicatorWidthDp, height = indicatorHeightDp)
                            .shadow(
                                elevation = (4.dp + 10.dp * dropletMorph),
                                shape = pillShape,
                                ambientColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.14f),
                                spotColor = Color.Black.copy(alpha = if (dark) 0.52f else 0.17f),
                            )
                            .clip(pillShape)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                if ((pos - dropletPosInRoot).getDistanceSquared() > 0.25f) {
                                    dropletPosInRoot = pos
                                }
                            },
                    ) {
                        if (advancedTextures && dropletMorph > 0.04f) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .alpha(dropletMorph)
                                    .onSizeChanged { if (it != dropletSizePx) dropletSizePx = it }
                                    .graphicsLayer {
                                        clip = true
                                        renderEffect = dropletRenderEffect
                                    }
                                    .drawWithContent {
                                        if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                            translate(
                                                left = contentPosInRoot.x - dropletPosInRoot.x,
                                                top = contentPosInRoot.y - dropletPosInRoot.y,
                                            ) {
                                                drawLayer(backdropLayer)
                                            }
                                        }
                                    },
                            )
                        }

                        // Crisp Optical Glass Body + Sharp Top/Bottom Specular Reflection Ribbons
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val r = CornerRadius(h / 2f, h / 2f)

                            // Translucent neutral glass fill (clears up during Liquid Glass morph to reveal bent refraction)
                            val fillFade = 1f - 0.52f * dropletMorph
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.00f to if (dark) Color.White.copy(alpha = 0.17f * fillFade + 0.05f * dropletMorph) else Color.White.copy(alpha = 0.76f * fillFade + 0.16f * dropletMorph),
                                    0.50f to if (dark) Color.White.copy(alpha = 0.10f * fillFade) else Color.White.copy(alpha = 0.50f * fillFade),
                                    1.00f to if (dark) Color.White.copy(alpha = 0.13f * fillFade + 0.04f * dropletMorph) else Color(0xFFEAF0F7).copy(alpha = 0.60f * fillFade + 0.14f * dropletMorph),
                                ),
                                cornerRadius = r,
                            )

                            // Crisp inner curved specular reflection ribbon (top & bottom optical glints)
                            val inset = 1.5.dp.toPx()
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.24f + 0.34f * dropletMorph else 0.72f + 0.26f * dropletMorph),
                                    0.22f to Color.Transparent,
                                    0.78f to Color.Transparent,
                                    1.00f to Color.White.copy(alpha = if (dark) 0.14f + 0.22f * dropletMorph else 0.45f + 0.35f * dropletMorph),
                                ),
                                topLeft = Offset(inset, inset),
                                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                                cornerRadius = CornerRadius((h / 2f - inset).coerceAtLeast(1f)),
                                style = Stroke(width = (0.75.dp + 0.55.dp * dropletMorph).toPx()),
                            )

                            // Razor-sharp outer specular rim
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.36f + 0.36f * dropletMorph else 0.96f),
                                    0.45f to Color.White.copy(alpha = if (dark) 0.08f + 0.12f * dropletMorph else 0.38f),
                                    1.00f to Color.White.copy(alpha = if (dark) 0.18f + 0.24f * dropletMorph else 0.74f),
                                ),
                                topLeft = Offset(0.5f, 0.5f),
                                size = Size((w - 1f).coerceAtLeast(1f), (h - 1f).coerceAtLeast(1f)),
                                cornerRadius = r,
                                style = Stroke(width = (0.85.dp + 0.45.dp * dropletMorph).toPx()),
                            )
                        }
                    }

                    // Foreground Tab Items (Crisp Monochrome — Zero Blue Accent)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(dockHeight)
                            .align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        tabs.forEachIndexed { slotIdx, tab ->
                            val activeByScrub = dragSlotFloat?.roundToInt()
                            val selected = if (activeByScrub != null) {
                                activeByScrub == slotIdx
                            } else {
                                tab.index == selectedIndex
                            }
                            val contentTint by animateColorAsState(
                                targetValue = if (selected) activeInk else inactiveInk,
                                animationSpec = tween(150),
                                label = "pillTint",
                            )
                            val itemScale by animateFloatAsState(
                                targetValue = if (selected && (isScrubbing || tapMorphActive)) 1.08f else if (selected) 1.02f else 1.0f,
                                animationSpec = spring(dampingRatio = 0.66f, stiffness = 480f),
                                label = "pillItemScale",
                            )

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(pillShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {
                                            tapMorphActive = true
                                            if (tab.index != selectedIndex) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSelect(tab.index)
                                            }
                                        },
                                    )
                                    .graphicsLayer {
                                        scaleX = itemScale
                                        scaleY = itemScale
                                    }
                                    .padding(horizontal = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Box(contentAlignment = Alignment.TopEnd) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.label,
                                        tint = contentTint,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    if (tab.badgeCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .offset(x = 7.dp, y = (-4).dp)
                                                .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFFF3B30))
                                                .padding(horizontal = 4.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = if (tab.badgeCount > 99) "99" else "${tab.badgeCount}",
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = tab.label,
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = contentTint,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Analytical AGSL Ray-Optics Shader for Apple's authentic iOS 26/27 Liquid Glass Toggle Switch (API 33+):
 * - Matches Apple's Liquid Glass switch reference (`IMG_da`):
 *   - At rest (uLiquid = 0): crisp pure white elongated pill nested inside the solid green/gray track
 *     with a strictly finite-radius soft shadow (ZERO rectangular box cutoff in Light or Dark mode!).
 *   - When pressed, held, dragged, or tapped (uLiquid -> 1): inflates taller AND overhangs the end
 *     of the solid track so both the green pill and pure card crescent show crystal-clear inside,
 *     with true Snell's Law curved edge refraction, Total Internal Reflection emerald rim wrapping,
 *     inner meniscus depth contour, crisp curved top/bottom specular glass reflections, and a
 *     soft finite-support caustic shadow!
 */
private const val LIQUID_GLASS_SWITCH_AGSL = """
    uniform float2 iResolution;
    uniform float2 uTrackCenter;
    uniform float2 uTrackHalf;
    uniform float2 uThumbCenter;
    uniform float2 uThumbHalf;
    uniform float4 uTrackColor;
    uniform float4 uSurfaceColor;
    uniform float uIsOn;
    uniform float uIsDark;
    uniform float uLiquid;
    uniform float uShadowRadius;

    float sdCapsule(float2 p, float2 halfSize, float radius) {
        float2 q = abs(p) - (halfSize - float2(radius, radius));
        return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - radius;
    }

    half3 evalUnderScene(float2 pos, float trackR) {
        float dTr = sdCapsule(pos - uTrackCenter, uTrackHalf, trackR);
        float trMask = 1.0 - smoothstep(-0.85, 0.85, dTr);
        return mix(half3(uSurfaceColor.rgb), half3(uTrackColor.rgb), half(trMask));
    }

    half4 main(float2 fragCoord) {
        float trackR = min(uTrackHalf.x, uTrackHalf.y);
        float thumbR = min(uThumbHalf.x, uThumbHalf.y);

        // 1. Solid Capsule Track + Strictly Finite-Support Soft Drop Shadow (0.000 alpha before box edges!)
        float dTrack = sdCapsule(fragCoord - uTrackCenter, uTrackHalf, trackR);
        float trackAlpha = 1.0 - smoothstep(-0.85, 0.85, dTrack);

        float2 shadowCenter = uThumbCenter + float2(0.0, thumbR * (0.10 + 0.08 * uLiquid));
        float2 shadowHalf = uThumbHalf * float2(0.96, 0.94);
        float dShadow = sdCapsule(fragCoord - shadowCenter, shadowHalf, thumbR * 0.94);
        float sRad = max(uShadowRadius * (0.55 + 0.45 * uLiquid), 2.5);
        float shadowFade = 1.0 - smoothstep(0.0, sRad, max(dShadow, 0.0));
        float shadowStrength = (uIsDark > 0.5 ? 0.34 : 0.14) + 0.04 * uLiquid;
        float shadowAlpha = shadowFade * shadowFade * shadowStrength;

        // Subtle translucent emerald caustic tint in the soft shadow when ON + pressed (like Apple IMG_da)
        half3 shadowTint = mix(
            half3(0.0, 0.0, 0.0),
            half3(0.00, 0.62, 0.22),
            half(uIsOn * uLiquid * (uIsDark > 0.5 ? 0.22 : 0.42))
        );

        float outShadowA = shadowAlpha * (1.0 - trackAlpha * 0.45);
        half3 bgRgb = mix(shadowTint, half3(uTrackColor.rgb), half(trackAlpha * (1.0 - shadowAlpha * 0.26)));
        float bgAlpha = clamp(trackAlpha + outShadowA * (1.0 - trackAlpha), 0.0, 1.0);
        if (trackAlpha < 0.01) {
            bgRgb = shadowTint;
        }

        // 2. Thumb Capsule (Crisp White Pill at rest -> Crystal Convex Liquid Glass Lens on interaction)
        float2 pThumb = fragCoord - uThumbCenter;
        float dThumb = sdCapsule(pThumb, uThumbHalf, thumbR);
        float thumbMask = 1.0 - smoothstep(-0.85, 0.85, dThumb);

        if (thumbMask <= 0.001) {
            return half4(bgRgb * half(bgAlpha), half(bgAlpha));
        }

        half3 restWhite = half3(1.0, 1.0, 1.0);
        if (uLiquid <= 0.01) {
            float depthR = max(-dThumb, 0.0);
            float subtleRim = (1.0 - smoothstep(0.0, 1.4, depthR)) * (uIsDark > 0.5 ? 0.05 : 0.03);
            half3 pillRgb = restWhite - half3(subtleRim, subtleRim, subtleRim);
            half3 finalRgb = mix(bgRgb, pillRgb, half(thumbMask));
            float finalAlpha = clamp(thumbMask + bgAlpha * (1.0 - thumbMask), 0.0, 1.0);
            return half4(finalRgb * half(finalAlpha), half(finalAlpha));
        }

        // Surface normal & curved optical meniscus of the pressed convex glass lens
        float2 eps = float2(0.85, 0.0);
        float gx = sdCapsule(pThumb + eps.xy, uThumbHalf, thumbR) - sdCapsule(pThumb - eps.xy, uThumbHalf, thumbR);
        float gy = sdCapsule(pThumb + eps.yx, uThumbHalf, thumbR) - sdCapsule(pThumb - eps.yx, uThumbHalf, thumbR);
        float2 grad = float2(gx, gy);
        float2 normal = grad / max(length(grad), 0.0001);

        float depth = max(-dThumb, 0.0);
        float bevelW = max(thumbR * 0.48, 5.0);
        float edgeT = clamp(1.0 - depth / bevelW, 0.0, 1.0);
        float curve = edgeT * edgeT * (2.5 - 1.5 * edgeT);

        // Snell's Law curved edge refraction + convex lens magnification (crystal-clear center!)
        float2 convexPull = (pThumb / max(thumbR, 1.0)) * (thumbR * 0.095 * uLiquid);
        float refractStrength = thumbR * 0.52 * uLiquid;
        float2 refractCoord = fragCoord - normal * (curve * refractStrength) - convexPull * (1.0 - edgeT * 0.45);

        // Chromatic RGB prism dispersion along curved glass bevel
        float chromaShift = curve * thumbR * 0.055 * uLiquid;
        half3 refracted = half3(
            evalUnderScene(refractCoord - normal * chromaShift, trackR).r,
            evalUnderScene(refractCoord, trackR).g,
            evalUnderScene(refractCoord + normal * chromaShift, trackR).b
        );

        // Inner dark meniscus bevel contour (creates real 3D thick-glass wall depth like IMG_da)
        float innerMeniscus = smoothstep(0.42, 0.72, edgeT) * (1.0 - smoothstep(0.76, 0.96, edgeT));
        float sideWeight = 0.55 + 0.45 * abs(normal.x);
        half3 glassRgb = mix(refracted, refracted * half(0.76), half(innerMeniscus * sideWeight * (uIsDark > 0.5 ? 0.36 : 0.24)));

        // Total Internal Reflection: crisp vibrant emerald-green rim wraps completely around the glass wall!
        float outerCausticBand = smoothstep(0.72, 0.98, edgeT);
        float extremeRim = smoothstep(0.88, 1.0, edgeT);
        half3 neutralCaustic = uIsDark > 0.5 ? half3(0.74, 0.78, 0.84) : half3(0.48, 0.52, 0.58);
        half3 emeraldCaustic = half3(0.00, 0.82, 0.30);
        half3 causticColor = mix(neutralCaustic, emeraldCaustic, half(uIsOn));

        glassRgb = mix(glassRgb, causticColor, half(outerCausticBand * (uIsOn > 0.5 ? 0.74 : 0.42)));
        glassRgb = mix(glassRgb, causticColor * half(0.86), half(extremeRim * (uIsOn > 0.5 ? 0.50 : 0.28)));

        // Crisp Apple iOS 26 Curved Glass Reflections (top glossy ribbon, bottom internal reflection, side glint)
        float topLight = clamp(dot(normal, normalize(float2(-0.18, -0.98))), 0.0, 1.0);
        float bottomLight = clamp(dot(normal, normalize(float2(0.18, 0.98))), 0.0, 1.0);
        float sideGlint = pow(clamp(abs(normal.x), 0.0, 1.0), 3.0) * smoothstep(0.68, 0.94, edgeT);

        // Razor-sharp white reflection ribbons tucked right inside the top & bottom curved glass wall
        float specRibbon = smoothstep(0.62, 0.82, edgeT) * (1.0 - smoothstep(0.86, 0.98, edgeT));
        float topSpec = specRibbon * (0.35 + 0.65 * topLight);
        float bottomSpec = specRibbon * (0.20 + 0.55 * bottomLight);

        // Subtle curved dome light catch on upper glass shoulder
        float domeY = clamp((pThumb.y + thumbR) / max(thumbR * 2.0, 1.0), 0.0, 1.0);
        float upperShoulder = (1.0 - smoothstep(0.06, 0.32, domeY)) * smoothstep(0.0, 0.45, edgeT) * (1.0 - smoothstep(0.62, 0.90, edgeT)) * 0.26;

        half totalSpec = half((topSpec * 0.86 + bottomSpec * 0.64 + sideGlint * 0.40 + upperShoulder) * (uIsDark > 0.5 ? 0.78 : 0.96));
        glassRgb = clamp(glassRgb + half3(totalSpec, totalSpec, totalSpec), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));

        // Blend smoothly between crisp white pill (rest) and crystal-clear reflective Liquid Glass (pressed/dragged)
        half3 thumbRgb = mix(restWhite, glassRgb, half(uLiquid));
        half3 finalRgb = mix(bgRgb, thumbRgb, half(thumbMask));
        float finalAlpha = clamp(thumbMask + bgAlpha * (1.0 - thumbMask), 0.0, 1.0);
        return half4(finalRgb * half(finalAlpha), half(finalAlpha));
    }
"""

/**
 * Authentic Apple iOS 26/27 Liquid Glass Toggle Switch:
 * - Solid vibrant green capsule track (#00D34B / #30D158) when ON, neutral iOS gray when OFF.
 * - Crisp white elongated pill at rest with zero boxy shadow artifact in Light or Dark mode.
 * - On press, hold, drag, or toggle (including tapping the parent IosSwitchRow!), smoothly
 *   inflates taller & overhangs the track, transforming into a crystal-clear refracting convex
 *   Liquid Glass capsule with curved specular reflections and emerald caustic rim.
 */
@Composable
internal fun IosLiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var flashLiquid by remember { mutableStateOf(false) }
    var lastObservedChecked by remember { mutableStateOf(checked) }

    // Also trigger the signature Liquid Glass morph whenever checked changes via tapping the parent row!
    LaunchedEffect(checked) {
        if (checked != lastObservedChecked) {
            lastObservedChecked = checked
            flashLiquid = true
        }
    }

    LaunchedEffect(flashLiquid) {
        if (flashLiquid) {
            delay(420L)
            flashLiquid = false
        }
    }

    val isInteracting = isPressed || isDragging || flashLiquid
    val targetFraction = (dragFraction ?: if (checked) 1f else 0f).coerceIn(0f, 1f)

    val thumbFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (isDragging) {
            spring(dampingRatio = 0.88f, stiffness = 980f)
        } else {
            spring(dampingRatio = 0.66f, stiffness = 480f)
        },
        label = "iosSwitchThumbPos",
    )
    val liquidMorph by animateFloatAsState(
        targetValue = if (isInteracting) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 460f),
        label = "iosSwitchLiquidMorph",
    )

    val activeGreen = if (dark) Color(0xFF30D158) else Color(0xFF00D34B)
    val offTrack = if (dark) Color(0xFF39393D) else Color(0xFFE5E5EA)
    val surfaceBg = if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val isOnAmount by animateFloatAsState(
        targetValue = if (thumbFraction >= 0.5f) 1f else 0f,
        animationSpec = tween(180),
        label = "iosSwitchOnBlend",
    )
    val trackColor by animateColorAsState(
        targetValue = if (thumbFraction >= 0.5f) activeGreen else offTrack,
        animationSpec = tween(180),
        label = "iosSwitchTrackColor",
    )

    // Generous 76.dp x 46.dp canvas ensures finite-support drop shadow reaches exact 0.000 alpha
    // well before all four canvas bounds (eliminating any boxy shadow cutoff in Light mode).
    val switchWidth = 76.dp
    val switchHeight = 46.dp

    val gestureModifier = modifier
        .size(width = switchWidth, height = switchHeight)
        .alpha(if (enabled) 1f else 0.45f)
        .semantics {
            role = Role.Switch
            toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
        }
        .pointerInput(enabled, checked) {
            if (!enabled) return@pointerInput
            detectTapGestures(
                onPress = {
                    isPressed = true
                    val released = tryAwaitRelease()
                    isPressed = false
                    if (released) {
                        flashLiquid = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCheckedChange(!checked)
                    }
                },
            )
        }
        .pointerInput(enabled, checked) {
            if (!enabled) return@pointerInput
            detectHorizontalDragGestures(
                onDragStart = {
                    isDragging = true
                    dragFraction = if (checked) 1f else 0f
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    val travelPx = (size.width - size.height * 0.72f).coerceAtLeast(1f)
                    val cur = dragFraction ?: if (checked) 1f else 0f
                    dragFraction = (cur + dragAmount / travelPx).coerceIn(0f, 1f)
                },
                onDragEnd = {
                    val finalOn = (dragFraction ?: if (checked) 1f else 0f) >= 0.5f
                    isDragging = false
                    dragFraction = null
                    flashLiquid = true
                    if (finalOn != checked) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onCheckedChange(finalOn)
                    }
                },
                onDragCancel = {
                    isDragging = false
                    dragFraction = null
                },
            )
        }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(LIQUID_GLASS_SWITCH_AGSL) }
        val brush = remember(shader) { ShaderBrush(shader) }
        Box(
            modifier = gestureModifier.drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val trackHalfW = 24.dp.toPx()
                val trackHalfH = 12.dp.toPx()
                val trackCenterX = w * 0.5f
                val trackCenterY = h * 0.5f
                val shadowRadiusPx = 4.0.dp.toPx()
                onDrawBehind {
                    // Rest: 30.dp x 20.dp crisp white pill inside 48.dp x 24.dp solid track.
                    // Pressed/Dragged: expands to 40.dp x 32.dp (4.dp taller above & below + 5.5.dp overhang!)
                    val thumbHalfW = (15.0.dp + 5.0.dp * liquidMorph).toPx()
                    val thumbHalfH = (10.0.dp + 6.0.dp * liquidMorph).toPx()
                    val restTravel = (trackHalfW - 15.0.dp.toPx() - 2.0.dp.toPx()).coerceAtLeast(1f)
                    val activeTravel = restTravel + 4.5.dp.toPx() * liquidMorph
                    val thumbCenterX = trackCenterX - activeTravel + (activeTravel * 2f) * thumbFraction

                    shader.setFloatUniform("iResolution", w, h)
                    shader.setFloatUniform("uTrackCenter", trackCenterX, trackCenterY)
                    shader.setFloatUniform("uTrackHalf", trackHalfW, trackHalfH)
                    shader.setFloatUniform("uThumbCenter", thumbCenterX, trackCenterY)
                    shader.setFloatUniform("uThumbHalf", thumbHalfW, thumbHalfH)
                    shader.setFloatUniform("uTrackColor", trackColor.red, trackColor.green, trackColor.blue, 1f)
                    shader.setFloatUniform("uSurfaceColor", surfaceBg.red, surfaceBg.green, surfaceBg.blue, 1f)
                    shader.setFloatUniform("uIsOn", isOnAmount)
                    shader.setFloatUniform("uIsDark", if (dark) 1f else 0f)
                    shader.setFloatUniform("uLiquid", liquidMorph)
                    shader.setFloatUniform("uShadowRadius", shadowRadiusPx)
                    drawRect(brush = brush)
                }
            },
        )
    } else {
        // API < 33 fallback: crisp white pill at rest -> taller reflective crystal glass on interaction
        Box(modifier = gestureModifier, contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val trackW = 48.dp.toPx()
                val trackH = 24.dp.toPx()
                val trackLeft = (w - trackW) / 2f
                val trackTop = (h - trackH) / 2f
                val trackR = CornerRadius(trackH / 2f, trackH / 2f)

                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(trackLeft, trackTop),
                    size = Size(trackW, trackH),
                    cornerRadius = trackR,
                )

                val knobW = (30.dp + 10.dp * liquidMorph).toPx()
                val knobH = (20.dp + 12.dp * liquidMorph).toPx()
                val restTravel = (trackW / 2f - 15.dp.toPx() - 2.dp.toPx()).coerceAtLeast(1f)
                val travel = restTravel + 4.5.dp.toPx() * liquidMorph
                val cx = w * 0.5f - travel + (travel * 2f) * thumbFraction
                val cy = h * 0.5f
                val left = cx - knobW / 2f
                val top = cy - knobH / 2f
                val knobCorner = CornerRadius(knobH / 2f, knobH / 2f)

                drawRoundRect(
                    color = Color.Black.copy(alpha = if (dark) 0.28f else 0.12f),
                    topLeft = Offset(left, top + 1.4.dp.toPx()),
                    size = Size(knobW, knobH),
                    cornerRadius = knobCorner,
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 1f - 0.88f * liquidMorph),
                    topLeft = Offset(left, top),
                    size = Size(knobW, knobH),
                    cornerRadius = knobCorner,
                )
                if (liquidMorph > 0.02f) {
                    val rimAccent = if (thumbFraction >= 0.5f) Color(0xFF00D44B) else Color(0xFF8E8E93)
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to rimAccent.copy(alpha = 0.90f * liquidMorph),
                            0.5f to Color.White.copy(alpha = 0.78f * liquidMorph),
                            1.0f to rimAccent.copy(alpha = 0.92f * liquidMorph),
                            startY = top,
                            endY = top + knobH,
                        ),
                        topLeft = Offset(left, top),
                        size = Size(knobW, knobH),
                        cornerRadius = knobCorner,
                        style = Stroke(width = 1.6.dp.toPx()),
                    )
                    val inset = 1.6.dp.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = 0.95f * liquidMorph),
                            0.35f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1.0f to Color.White.copy(alpha = 0.80f * liquidMorph),
                            startY = top + inset,
                            endY = top + knobH - inset,
                        ),
                        topLeft = Offset(left + inset, top + inset),
                        size = Size((knobW - inset * 2f).coerceAtLeast(1f), (knobH - inset * 2f).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius((knobH / 2f - inset).coerceAtLeast(1f)),
                        style = Stroke(width = 1.1.dp.toPx()),
                    )
                }
            }
        }
    }
}

/**
 * Apple iOS 26/27 Title-Case Section Header (never ALL-CAPS, refined spacing & hierarchy).
 */
@Composable
internal fun IosSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

/**
 * Apple iOS 26/27 Grouped Section Footnote (explains options cleanly beneath a grouped card).
 */
@Composable
internal fun IosSectionFooter(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.5.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.85f),
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp),
    )
}

/**
 * MIUIX Compose × iOS 26/27 Concentric Grouped Inset Card (26.dp rounded corners + delicate optical rim).
 */
@Composable
internal fun IosGroupedCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    insideMargin: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(cornerRadius)
    val cardBg = if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val rimColor = if (dark) Color.White.copy(alpha = 0.085f) else Color.Black.copy(alpha = 0.055f)

    if (onClick != null) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .border(0.65.dp, rimColor, shape),
            colors = CardDefaults.defaultColors(color = cardBg),
            cornerRadius = cornerRadius,
            insideMargin = insideMargin,
            pressFeedbackType = PressFeedbackType.Sink,
            onClick = onClick,
            content = content,
        )
    } else {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .border(0.65.dp, rimColor, shape),
            colors = CardDefaults.defaultColors(color = cardBg),
            cornerRadius = cornerRadius,
            insideMargin = insideMargin,
            pressFeedbackType = PressFeedbackType.None,
            content = content,
        )
    }
}

/**
 * Apple iOS 26/27 Inset Hairline Divider (never touches outer card edges; aligns cleanly with text start).
 */
@Composable
internal fun IosInsetDivider(
    startIndent: Dp = 16.dp,
    endIndent: Dp = 16.dp,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = startIndent, end = endIndent)
            .height(0.55.dp)
            .background(if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.07f)),
    )
}

/**
 * iOS 26/27 Rounded-Square Tinted Leading Icon Badge (32.dp squircle).
 */
@Composable
internal fun IosIconBadge(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(tint.copy(alpha = if (dark) 0.18f else 0.13f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(17.dp),
        )
    }
}

/**
 * MIUIX Compose × iOS 26/27 Grouped Switch Row featuring IosLiquidGlassSwitch.
 */
@Composable
internal fun IosSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    lineHeight = 16.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 0.92f else 0.45f),
                )
            }
        }
        IosLiquidGlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

/**
 * Apple iOS 26/27 Checkmark Selection Row (matches Clear ✓ / Tinted Liquid Glass settings).
 */
@Composable
internal fun IosCheckmarkRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = MiuixIcons.Ok,
                contentDescription = "Selected",
                tint = Color(0xFF0A84FF),
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/**
 * Apple iOS 26/27 Grouped Navigation / Disclosure Row with optional trailing value and chevron.
 */
@Composable
internal fun IosDisclosureRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    valueText: String? = null,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leadingIcon != null) {
            leadingIcon()
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    lineHeight = 16.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 0.92f else 0.45f),
                )
            }
        }
        if (!valueText.isNullOrBlank()) {
            Text(
                text = valueText,
                fontSize = 13.5.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "›",
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.55f),
        )
    }
}
