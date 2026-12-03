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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.TransformOrigin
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
import kotlin.math.abs
import kotlin.math.roundToInt

/* ============================================================================
 * CoreFlow MIUIX Compose × Apple iOS 26/27 Liquid Glass UI Kit
 *
 * Modular home for:
 * - LocalLiquidGlassSurfaceColor: exact container surface propagation for optical refraction
 * - HyperOsBoundaryBlurCurtain: zero-allocation 2-tier progressive GPU scroll edge blur
 * - buildHyperOsGlassRenderEffect: chained GPU Blur + AGSL Optical Liquid Glass (Clear / Tinted)
 * - HyperOsFloatingPillNavBar: floating Liquid Glass dock with zero-jank 3D droplet lens
 * - IosLiquidGlassSwitch: physically-based Snell's Law AGSL Liquid Glass toggle switch
 * - IosLiquidGlassCircleButton & IosSegmentedControl: authentic iOS 26 controls
 * - Concentric 26.dp iOS Grouped Cards, Dividers, Headers, Footers & Rows
 * ============================================================================ */

/**
 * Propagates the exact background surface color of the enclosing card or container so
 * [IosLiquidGlassSwitch] refracts the true surrounding surface without color mismatch.
 */
internal val LocalLiquidGlassSurfaceColor = compositionLocalOf<Color?> { null }

internal data class NavTabSpec(
    val index: Int,
    val icon: ImageVector,
    val label: String,
    val badgeCount: Int = 0,
)

/**
 * Apple iOS 26/27 Scroll Edge Effect + 2-tier progressive GPU blur at top & bottom boundaries.
 * Keeps TopAppBar titles and subtitles razor sharp while smoothly dissolving scrolled cards beneath.
 * Both [BlurEffect] instances are remembered to guarantee zero per-frame native allocations.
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

    val midBlurPx = with(density) { (if (isFrostedGlass) 18.dp else 12.dp).toPx() }
    val deepBlurPx = with(density) { (if (isFrostedGlass) 36.dp else 26.dp).toPx() }
    val midBlurEffect = remember(midBlurPx) { BlurEffect(midBlurPx, midBlurPx, TileMode.Clamp) }
    val deepBlurEffect = remember(deepBlurPx) { BlurEffect(deepBlurPx, deepBlurPx, TileMode.Clamp) }

    val midMaskBrush = remember(isTop) {
        if (isTop) {
            Brush.verticalGradient(
                0.00f to Color.Black,
                0.52f to Color.Black,
                0.80f to Color.Black.copy(alpha = 0.42f),
                1.00f to Color.Transparent,
            )
        } else {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.24f to Color.Black.copy(alpha = 0.40f),
                0.54f to Color.Black,
                1.00f to Color.Black,
            )
        }
    }

    val deepMaskBrush = remember(isTop) {
        if (isTop) {
            Brush.verticalGradient(
                0.00f to Color.Black,
                0.48f to Color.Black.copy(alpha = 0.80f),
                1.00f to Color.Transparent,
            )
        } else {
            Brush.verticalGradient(
                0.00f to Color.Transparent,
                0.52f to Color.Black.copy(alpha = 0.78f),
                1.00f to Color.Black,
            )
        }
    }

    val scrimBrush = remember(isTop, surfaceColor, advancedTextures, isFrostedGlass) {
        val peakAlpha = when {
            !advancedTextures -> 0.96f
            isTop -> 0.88f
            isFrostedGlass -> 0.72f
            else -> 0.46f
        }
        val midAlpha = when {
            !advancedTextures -> 0.80f
            isTop -> 0.58f
            isFrostedGlass -> 0.36f
            else -> 0.18f
        }
        val tailAlpha = when {
            !advancedTextures -> 0.28f
            isTop -> 0.16f
            isFrostedGlass -> 0.10f
            else -> 0.04f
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
                0.24f to surfaceColor.copy(alpha = tailAlpha),
                0.56f to surfaceColor.copy(alpha = midAlpha),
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
                            renderEffect = midBlurEffect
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
                    .height(height * 0.62f)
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
                            renderEffect = deepBlurEffect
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
 * Apple iOS 26 Extreme Crystal Clear Liquid Glass AGSL optical shader (API 33+):
 * Chained directly after hardware GPU Gaussian blur:
 * - 3D convex dome magnification across the clear center + strong Snell's Law curved edge lensing
 * - Vivid perimeter-focused RGB prism chromatic dispersion along the curved optical bevel
 * - Glass thickness internal depth contour + blazing dual-corner diagonal Fresnel specular glints
 * - Crisp Clear (ultra-transparent crystal lens) vs Tinted (satin frosted micro-grain) separation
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

        // Pronounced iOS 26 optical glass bevel + 3D convex center magnification
        float bevelWidth = clamp(radius * 0.48, 12.0, 30.0);
        float edgeT = clamp(1.0 - (depth / bevelWidth), 0.0, 1.0);
        float curve = pow(edgeT, 1.85);

        float2 convexPull = (p / max(radius, 1.0)) * (radius * 0.068 * (1.0 - uFrosted));
        float2 refractOffset = normal * (curve * uRefraction) + convexPull * (1.0 - edgeT * 0.42);

        float2 minB = float2(1.0, 1.0);
        float2 maxB = size - float2(1.0, 1.0);
        float2 baseCoord = clamp(fragCoord - refractOffset, minB, maxB);
        half4 centerSample = uContent.eval(baseCoord);

        half3 rgb = centerSample.rgb;
        if (uChromatic > 0.01) {
            float chromaMask = smoothstep(0.32, 1.0, edgeT);
            float chromaShift = curve * chromaMask * uChromatic;
            float2 rCoord = clamp(baseCoord - normal * chromaShift, minB, maxB);
            float2 bCoord = clamp(baseCoord + normal * chromaShift, minB, maxB);
            rgb = half3(
                uContent.eval(rCoord).r,
                centerSample.g,
                uContent.eval(bCoord).b
            );
        }

        // Optical vibrancy lift (keeps Clear glass luminous & vivid without artificial tinting)
        half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
        rgb = mix(half3(luma, luma, luma), rgb, half(uVibrancy));

        // Subtle satin micro-grain strictly in Tinted mode
        if (uFrosted > 0.5) {
            float grain = (hash12(floor(fragCoord)) - 0.5) * 0.022;
            half g = half(grain);
            rgb += half3(g, g, g);
        }

        // Extreme Crystal Clear transparency vs Tinted frosted contrast
        if (uIsDark > 0.5) {
            half darkScale = half(0.99 - 0.25 * uFrosted);
            half darkLift = half(0.012 + 0.048 * uFrosted);
            rgb = clamp(rgb * darkScale + half3(darkLift, darkLift, darkLift), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        } else {
            half lightMix = half(0.015 + 0.285 * uFrosted);
            rgb = clamp(mix(rgb, half3(1.0, 1.0, 1.0), lightMix), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        }

        // Glass wall refractive depth shadow right inside the outer bezel (creates tangible 3D bulge)
        float innerWall = smoothstep(0.48, 0.80, edgeT) * (1.0 - smoothstep(0.84, 0.98, edgeT));
        float wallAmt = innerWall * (1.0 - 0.55 * uFrosted) * (uIsDark > 0.5 ? 0.14 : 0.075);
        rgb = max(rgb - half3(half(wallAmt), half(wallAmt), half(wallAmt)), half3(0.0, 0.0, 0.0));

        // Blazing Apple iOS 26 Dual-Corner Diagonal Fresnel Specular Catchlights + Internal Caustic Ribbon
        float outerRim = smoothstep(0.74, 1.0, edgeT);
        float innerRibbon = smoothstep(0.54, 0.76, edgeT) * (1.0 - smoothstep(0.82, 0.96, edgeT));
        float keyLight = pow(clamp(dot(normal, normalize(float2(-0.44, -0.90))), 0.0, 1.0), 1.45);
        float bounceLight = pow(clamp(dot(normal, normalize(float2(0.44, 0.90))), 0.0, 1.0), 1.65);
        float topEdge = clamp(dot(normal, float2(0.0, -1.0)), 0.0, 1.0);
        float specular =
            outerRim * (keyLight * (0.52 - 0.22 * uFrosted) + bounceLight * (0.34 - 0.14 * uFrosted) + topEdge * (0.16 - 0.07 * uFrosted)) +
            innerRibbon * (keyLight * (0.20 - 0.10 * uFrosted) + bounceLight * (0.14 - 0.07 * uFrosted));

        half specVal = half(specular * (uIsDark > 0.5 ? 0.68 : 0.96));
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
                setFloatUniform("uVibrancy", if (isFrostedGlass) 1.12f else if (dark) 1.24f else 1.22f)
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
 * Authentic Apple iOS 26/27 Floating Liquid Glass Dock bottom navigation bar:
 * - Sleek 58.dp floating optical glass pill with distinct Clear (crystal refraction) vs
 *   Tinted (high-contrast frosted glass) modes and diagonal dual-corner specular catchlights.
 * - Active tab pill sits cleanly inside the dock (50.dp) and blooms immediately on touch-down,
 *   tap, or horizontal scrub via zero-recomposition GPU scaling (never recompiles AGSL shaders
 *   mid-animation and has zero 1-frame backdrop lag).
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
    var dropletSizePx by remember { mutableStateOf(IntSize.Zero) }
    var dragSlotFloat by remember { mutableStateOf<Float?>(null) }
    var isScrubbing by remember { mutableStateOf(false) }
    var lastScrubSlot by remember { mutableIntStateOf(-1) }
    var tapMorphToken by remember { mutableIntStateOf(0) }
    var tapMorphActive by remember { mutableStateOf(false) }

    // Per-tab interaction sources so touch-down immediately blooms the Liquid Glass lens
    val tabInteractions = remember(tabs.size) { List(tabs.size) { MutableInteractionSource() } }
    var anyTabPressed = false
    for (source in tabInteractions) {
        val pressed by source.collectIsPressedAsState()
        if (pressed) anyTabPressed = true
    }

    LaunchedEffect(tapMorphToken) {
        if (tapMorphToken > 0) {
            tapMorphActive = true
            delay(320L)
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
        targetValue = if (isScrubbing || tapMorphActive || anyTabPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 420f),
        label = "floatingGlassDropletMorph",
    )

    // Extreme Crystal Clear Glass (ultra-low blur + vivid Snell edge lensing) vs Tinted satin glass
    val dockBlurPx = with(density) { (if (isFrostedGlass) 26.dp else 3.5.dp).toPx() }
    val dockRefractPx = with(density) { (if (isFrostedGlass) 5.5.dp else 20.dp).toPx() }
    val dockChromaPx = with(density) { (if (isFrostedGlass) 0.5.dp else 3.2.dp).toPx() }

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

    // Active Liquid Glass Magnifying Droplet: razor-clear 1.5.dp blur + dramatic 26.dp Snell refraction + 4.dp prism
    val dropletBlurPx = with(density) { 1.5.dp.toPx() }
    val dropletRefractPx = with(density) { 26.dp.toPx() }
    val dropletChromaPx = with(density) { 4.0.dp.toPx() }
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
                listOf(Color(0xFF1E2028).copy(alpha = 0.70f), Color(0xFF14161D).copy(alpha = 0.76f))
            } else {
                listOf(Color(0xFFFCFDFF).copy(alpha = 0.68f), Color(0xFFF2F5FA).copy(alpha = 0.62f))
            },
        )
        else -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF1D1F24).copy(alpha = 0.18f), Color(0xFF101216).copy(alpha = 0.24f))
            } else {
                listOf(Color.White.copy(alpha = 0.14f), Color(0xFFF6F7FA).copy(alpha = 0.06f))
            },
        )
    }

    // Blazing diagonal dual-corner specular rim (Apple iOS 26 signature highlight)
    val capsuleRimBrush = if (dark) {
        Brush.linearGradient(
            0.00f to Color.White.copy(alpha = if (isFrostedGlass) 0.30f else 0.54f),
            0.36f to Color.White.copy(alpha = 0.06f),
            0.66f to Color.White.copy(alpha = 0.05f),
            1.00f to Color.White.copy(alpha = if (isFrostedGlass) 0.20f else 0.38f),
        )
    } else {
        Brush.linearGradient(
            0.00f to Color.White.copy(alpha = 0.98f),
            0.38f to Color.White.copy(alpha = if (isFrostedGlass) 0.44f else 0.66f),
            0.66f to Color.Black.copy(alpha = 0.08f),
            1.00f to Color.White.copy(alpha = if (isFrostedGlass) 0.76f else 0.94f),
        )
    }

    val activeInk = if (dark) Color(0xFFFFFFFF) else Color(0xFF0A0A0C)
    val inactiveInk = if (dark) Color(0xFF98989D) else Color(0xFF56565B)
    val dockHeight = 58.dp
    val indicatorBaseHeight = 50.dp
    val dockInsetPx = with(density) { 4.dp.toPx() }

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
                .height(dockHeight + 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            // LAYER 1: Floating Liquid Glass Pill Dock Background
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(dockHeight)
                    .align(Alignment.Center)
                    .shadow(
                        elevation = if (dark) 22.dp else 16.dp,
                        shape = pillShape,
                        ambientColor = Color.Black.copy(alpha = if (dark) 0.56f else 0.14f),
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
                            BorderStroke(if (isFrostedGlass) 0.9.dp else 1.2.dp, capsuleRimBrush),
                            pillShape,
                        ),
                )
            }

            // LAYER 2: Interactive Surface — Raised Glass Pill -> Immersive Magnifying 3D Liquid Glass Droplet
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
            ) {
                val slotCount = tabs.size.coerceAtLeast(1)
                val slotWidthDp = maxWidth / slotCount
                val slotWidthPx = (constraints.maxWidth.toFloat() / slotCount).coerceAtLeast(1f)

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
                    // Fixed layout size + buoyant GPU scaling (1.12x W, 1.28x H) = ZERO shader recompilation!
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset {
                                IntOffset(
                                    x = (animatedSlot * slotWidthPx).roundToInt(),
                                    y = 0,
                                )
                            }
                            .size(width = slotWidthDp, height = indicatorBaseHeight)
                            .graphicsLayer {
                                scaleX = 1f + 0.12f * dropletMorph
                                scaleY = 1f + 0.28f * dropletMorph
                                transformOrigin = TransformOrigin.Center
                            }
                            .shadow(
                                elevation = (3.dp + 12.dp * dropletMorph),
                                shape = pillShape,
                                ambientColor = Color.Black.copy(alpha = if (dark) 0.44f else 0.12f),
                                spotColor = Color.Black.copy(alpha = if (dark) 0.52f else 0.16f),
                            )
                            .clip(pillShape),
                    ) {
                        if (advancedTextures && dropletMorph > 0.03f) {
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
                                            val dropletRootX = pillPosInRoot.x + dockInsetPx + animatedSlot * slotWidthPx
                                            val dropletRootY = pillPosInRoot.y + dockInsetPx
                                            translate(
                                                left = contentPosInRoot.x - dropletRootX,
                                                top = contentPosInRoot.y - dropletRootY,
                                            ) {
                                                drawLayer(backdropLayer)
                                            }
                                        }
                                    },
                            )
                        }

                        // Crisp Extreme Crystal Glass Body + Blazing Dual-Corner Specular Catchlights
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val r = CornerRadius(h / 2f, h / 2f)

                            // Clears out deeply during Liquid Glass morph so extreme Snell refraction pops
                            val fillFade = 1f - 0.80f * dropletMorph
                            val lightBaseTop = if (isFrostedGlass) 0.72f else 0.42f
                            val lightBaseMid = if (isFrostedGlass) 0.48f else 0.20f
                            val lightBaseBot = if (isFrostedGlass) 0.60f else 0.32f
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.00f to if (dark) {
                                        Color.White.copy(alpha = 0.15f * fillFade + 0.04f * dropletMorph)
                                    } else {
                                        Color.White.copy(alpha = lightBaseTop * fillFade + 0.10f * dropletMorph)
                                    },
                                    0.50f to if (dark) {
                                        Color.White.copy(alpha = 0.08f * fillFade)
                                    } else {
                                        Color.White.copy(alpha = lightBaseMid * fillFade)
                                    },
                                    1.00f to if (dark) {
                                        Color.White.copy(alpha = 0.11f * fillFade + 0.03f * dropletMorph)
                                    } else {
                                        Color(0xFFEFF1F5).copy(alpha = lightBaseBot * fillFade + 0.08f * dropletMorph)
                                    },
                                ),
                                cornerRadius = r,
                            )

                            // Inner diagonal specular reflection ribbon (top-left + bottom-right optical glints)
                            val inset = 1.4.dp.toPx()
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.30f + 0.46f * dropletMorph else 0.84f + 0.16f * dropletMorph),
                                    0.28f to Color.Transparent,
                                    0.72f to Color.Transparent,
                                    1.00f to Color.White.copy(alpha = if (dark) 0.20f + 0.32f * dropletMorph else 0.58f + 0.34f * dropletMorph),
                                    start = Offset(0f, 0f),
                                    end = Offset(w, h),
                                ),
                                topLeft = Offset(inset, inset),
                                size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                                cornerRadius = CornerRadius((h / 2f - inset).coerceAtLeast(1f)),
                                style = Stroke(width = (0.8.dp + 0.65.dp * dropletMorph).toPx()),
                            )

                            // Razor-sharp outer diagonal Fresnel rim
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.44f + 0.44f * dropletMorph else 0.99f),
                                    0.40f to Color.White.copy(alpha = if (dark) 0.08f + 0.12f * dropletMorph else 0.34f),
                                    0.64f to Color.White.copy(alpha = if (dark) 0.06f + 0.10f * dropletMorph else 0.26f),
                                    1.00f to Color.White.copy(alpha = if (dark) 0.26f + 0.34f * dropletMorph else 0.88f),
                                    start = Offset(0f, 0f),
                                    end = Offset(w, h),
                                ),
                                topLeft = Offset(0.5f, 0.5f),
                                size = Size((w - 1f).coerceAtLeast(1f), (h - 1f).coerceAtLeast(1f)),
                                cornerRadius = r,
                                style = Stroke(width = (0.9.dp + 0.55.dp * dropletMorph).toPx()),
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
                            val interactionSource = tabInteractions[slotIdx]
                            val contentTint by animateColorAsState(
                                targetValue = if (selected) activeInk else inactiveInk,
                                animationSpec = tween(150),
                                label = "pillTint",
                            )
                            val itemScale by animateFloatAsState(
                                targetValue = if (selected && (isScrubbing || tapMorphActive || anyTabPressed)) {
                                    1.07f
                                } else if (selected) {
                                    1.02f
                                } else {
                                    1.0f
                                },
                                animationSpec = spring(dampingRatio = 0.66f, stiffness = 480f),
                                label = "pillItemScale",
                            )

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(pillShape)
                                    .clickable(
                                        interactionSource = interactionSource,
                                        indication = null,
                                        onClick = {
                                            tapMorphToken += 1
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
 * Physically-Based Analytical AGSL Ray-Optics Shader for Apple's authentic iOS 26/27 Liquid Glass Switch:
 * - Exact Porter-Duff premultiplied SrcOver compositing (zero dark anti-aliased edge halos).
 * - At rest (uLiquid = 0): crisp pure white elongated capsule nested cleanly inside the solid track
 *   with a finite-support soft shadow (zero boxy cutoff in Light or Dark mode).
 * - When pressed, held, dragged, or toggled (uLiquid -> 1):
 *   - Inflates taller (+4.dp above/below) and overhangs the track end (+7.5.dp) to reveal both
 *     the vibrant green track and a crisp pure-surface crescent through the crystal-clear center.
 *   - True Snell's Law curved dome refraction along the outer bevel naturally bends rays inward
 *     into the green track, producing the signature vibrant emerald-green refracted outer rim
 *     without artificial painted rings, plus authentic subtle dark-emerald inner overlap contour
 *     on the left edge, focused twin glossy corner glints, delicate RGB dispersion, and a soft
 *     finite-support emerald caustic glow on the surface beneath.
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

    half3 evalUnderScene(float2 pos, float trackR, float softness) {
        float dTr = sdCapsule(pos - uTrackCenter, uTrackHalf, trackR);
        float trMask = 1.0 - smoothstep(-softness, softness, dTr);
        return mix(half3(uSurfaceColor.rgb), half3(uTrackColor.rgb), half(trMask));
    }

    half4 srcOver(half4 src, half4 dst) {
        return src + dst * (half(1.0) - src.a);
    }

    half4 main(float2 fragCoord) {
        float trackR = min(uTrackHalf.x, uTrackHalf.y);
        float thumbR = min(uThumbHalf.x, uThumbHalf.y);

        // 1. Solid Capsule Track (premultiplied)
        float dTrack = sdCapsule(fragCoord - uTrackCenter, uTrackHalf, trackR);
        float trackAlpha = 1.0 - smoothstep(-0.75, 0.75, dTrack);
        half4 dst = half4(half3(uTrackColor.rgb) * half(trackAlpha), half(trackAlpha));

        // 2. Finite-Support Soft Drop Shadow + Airy Emerald Caustic Glow when ON & Liquid
        float2 shadowCenter = uThumbCenter + float2(0.0, thumbR * (0.08 + 0.05 * uLiquid));
        float2 shadowHalf = uThumbHalf * float2(0.98, 0.96);
        float dShadow = sdCapsule(fragCoord - shadowCenter, shadowHalf, thumbR * 0.96);
        float sRad = max(uShadowRadius * (0.52 + 0.62 * uLiquid), 3.0);
        float shadowFalloff = 1.0 - smoothstep(0.0, sRad, max(dShadow, 0.0));
        float shadowCurve = shadowFalloff * shadowFalloff;

        float shadowStrength = (uIsDark > 0.5 ? 0.30 : 0.11) * (1.0 - 0.42 * uIsOn * uLiquid) + 0.055 * uIsOn * uLiquid;
        float shadowAlpha = shadowCurve * shadowStrength;
        half3 neutralShadow = half3(0.0, 0.0, 0.0);
        half3 emeraldGlow = uIsDark > 0.5 ? half3(0.02, 0.42, 0.18) : half3(0.04, 0.76, 0.30);
        half3 shadowRgb = mix(neutralShadow, emeraldGlow, half(uIsOn * uLiquid * (uIsDark > 0.5 ? 0.35 : 0.82)));

        float effShadowA = shadowAlpha * (1.0 - trackAlpha * 0.55);
        dst = srcOver(half4(shadowRgb * half(effShadowA), half(effShadowA)), dst);

        // 3. Thumb Capsule (Crisp White Pill at rest -> Crystal-Clear Snell Liquid Glass Lens)
        float2 pThumb = fragCoord - uThumbCenter;
        float dThumb = sdCapsule(pThumb, uThumbHalf, thumbR);
        float thumbMask = 1.0 - smoothstep(-0.75, 0.75, dThumb);

        if (thumbMask <= 0.001) {
            return dst;
        }

        half3 restWhite = half3(1.0, 1.0, 1.0);
        if (uLiquid <= 0.008) {
            float depthR = max(-dThumb, 0.0);
            float subtleRim = (1.0 - smoothstep(0.0, 1.35, depthR)) * (uIsDark > 0.5 ? 0.05 : 0.032);
            half3 pillRgb = restWhite - half3(subtleRim, subtleRim, subtleRim);
            return srcOver(half4(pillRgb * half(thumbMask), half(thumbMask)), dst);
        }

        // Outward unit normal of the glass capsule
        float2 eps = float2(0.75, 0.0);
        float gx = sdCapsule(pThumb + eps.xy, uThumbHalf, thumbR) - sdCapsule(pThumb - eps.xy, uThumbHalf, thumbR);
        float gy = sdCapsule(pThumb + eps.yx, uThumbHalf, thumbR) - sdCapsule(pThumb - eps.yx, uThumbHalf, thumbR);
        float2 grad = float2(gx, gy);
        float2 normal = grad / max(length(grad), 0.0001);

        // Crisp flat crystal interior + tight curved optical meniscus (0.28 * thumbR)
        float depth = max(-dThumb, 0.0);
        float bevelW = max(thumbR * 0.28, 4.0);
        float edgeT = clamp(1.0 - depth / bevelW, 0.0, 1.0);

        // Steep Snell's Law dome bend concentrated right at the outer curved bezel:
        // Preserves the crystal-clear U-shaped surface clearance above/right/below the track,
        // while bending grazing outer rays cleanly into the track to form the thin emerald rim!
        float sinTheta = pow(edgeT, 2.45);
        float cosTheta = sqrt(max(1.0 - sinTheta * sinTheta, 0.018));
        float snellBend = min(sinTheta / max(cosTheta, 0.19), 3.60);
        float refractDist = snellBend * thumbR * 0.205 * uLiquid;
        float2 refractCoord = fragCoord - normal * refractDist;

        // Ultra-subtle optical dispersion confined strictly to outermost bezel (zero yellow halo)
        float chromaMask = smoothstep(0.76, 1.0, edgeT);
        float chromaShift = refractDist * 0.022 * chromaMask;
        float sampleSoft = 0.75 + 2.2 * edgeT * edgeT;
        half3 refracted = half3(
            evalUnderScene(refractCoord + normal * chromaShift, trackR, sampleSoft).r,
            evalUnderScene(refractCoord, trackR, sampleSoft).g,
            evalUnderScene(refractCoord - normal * chromaShift, trackR, sampleSoft).b
        );

        float overTrack = 1.0 - smoothstep(-0.9, 0.9, dTrack);

        // Delicate inner glass meniscus wall + razor-thin dark-emerald edge where glass overlaps track
        float innerBevelShade = smoothstep(0.25, 0.65, edgeT) * (1.0 - smoothstep(0.75, 0.96, edgeT));
        float overlapLine = smoothstep(0.76, 0.97, edgeT) * overTrack;
        half wallDark = half((innerBevelShade * 0.065 + overlapLine * 0.28) * (uIsDark > 0.5 ? 1.2 : 1.0));
        half3 glassRgb = refracted * (half(1.0) - wallDark);

        // Grazing-angle Total Internal Reflection along the outermost curved glass edge (razor-thin emerald wrap)
        float razorRim = smoothstep(0.78, 0.98, edgeT);
        float tirWeight = razorRim * (1.0 - overTrack * 0.72);
        half3 neutralTir = uIsDark > 0.5 ? half3(0.56, 0.60, 0.66) : half3(0.58, 0.62, 0.68);
        half3 tirTone = mix(
            neutralTir,
            half3(uTrackColor.r * 0.92, uTrackColor.g * 0.98, uTrackColor.b * 0.94),
            half(uIsOn)
        );
        glassRgb = mix(glassRgb, tirTone, half(tirWeight * (uIsOn > 0.5 ? 0.66 : 0.36)));

        // Crisp 1px outer glass rim definition
        float outerEdge = smoothstep(0.91, 1.0, edgeT);
        half edgeShade = half(outerEdge * (1.0 - overTrack * 0.5) * (uIsDark > 0.5 ? 0.04 : 0.14));
        glassRgb = max(glassRgb - half3(edgeShade, edgeShade, edgeShade), half3(0.0, 0.0, 0.0));

        // Focused Apple iOS 26 Glossy Glass Reflections (twin left-shoulder glints + crisp top/bottom highlights)
        float ulShoulder = pow(clamp(dot(normal, normalize(float2(-0.55, -0.83))), 0.0, 1.0), 3.6);
        float llShoulder = pow(clamp(dot(normal, normalize(float2(-0.52, 0.85))), 0.0, 1.0), 3.8);
        float topGlint = pow(clamp(dot(normal, normalize(float2(0.10, -0.99))), 0.0, 1.0), 2.8);
        float botGlint = pow(clamp(dot(normal, normalize(float2(0.15, 0.99))), 0.0, 1.0), 3.0);
        float rightCrest = pow(clamp(dot(normal, normalize(float2(0.88, -0.48))), 0.0, 1.0), 4.0);

        float shoulderBand = smoothstep(0.18, 0.60, edgeT) * (1.0 - smoothstep(0.76, 0.96, edgeT));
        float crispHighlight = smoothstep(0.60, 0.80, edgeT) * (1.0 - smoothstep(0.86, 0.97, edgeT));

        float specEnergy =
            shoulderBand * (ulShoulder * 0.62 + llShoulder * 0.48) +
            crispHighlight * (topGlint * 0.44 + botGlint * 0.34 + rightCrest * 0.28);

        half totalSpec = half(specEnergy * (uIsDark > 0.5 ? 0.72 : 0.90));
        glassRgb = clamp(glassRgb + half3(totalSpec, totalSpec, totalSpec), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));

        // Smooth morph between crisp white resting pill and crystal-clear optical Liquid Glass lens
        half3 thumbRgb = mix(restWhite, glassRgb, half(uLiquid));
        return srcOver(half4(thumbRgb * half(thumbMask), half(thumbMask)), dst);
    }
"""

/**
 * Authentic Apple iOS 26/27 Liquid Glass Toggle Switch:
 * - Compact 56.dp × 32.dp layout footprint aligned cleanly to row padding, while rendering its
 *   inflated Liquid Glass overhang & finite-support caustic shadow inside a positive-coordinate
 *   translated 84.dp × 56.dp shader canvas (zero clipping, zero boxy shadow edges).
 * - Unified [awaitEachGesture] gesture pipeline: instant touch-down glass bloom, 1:1 horizontal
 *   scrub with midpoint haptic tick, cooperative vertical scroll release, and guaranteed cleanup.
 */
@Composable
internal fun IosLiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    surfaceColor: Color? = null,
) {
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val resolvedSurfaceBg = surfaceColor
        ?: LocalLiquidGlassSurfaceColor.current
        ?: if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)

    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var flashToken by remember { mutableIntStateOf(0) }
    var flashLiquid by remember { mutableStateOf(false) }
    var lastObservedChecked by remember { mutableStateOf(checked) }

    // Trigger the signature Liquid Glass morph when toggled via the parent row as well
    LaunchedEffect(checked) {
        if (checked != lastObservedChecked) {
            lastObservedChecked = checked
            flashToken += 1
        }
    }

    LaunchedEffect(flashToken) {
        if (flashToken > 0) {
            flashLiquid = true
            delay(380L)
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
        animationSpec = spring(dampingRatio = 0.60f, stiffness = 440f),
        label = "iosSwitchLiquidMorph",
    )

    val activeGreen = if (dark) Color(0xFF30D158) else Color(0xFF0DCA52)
    val offTrack = if (dark) Color(0xFF39393D) else Color(0xFFE5E5EA)
    val isOnAmount by animateFloatAsState(
        targetValue = if (thumbFraction >= 0.5f) 1f else 0f,
        animationSpec = tween(170),
        label = "iosSwitchOnBlend",
    )
    val trackColor by animateColorAsState(
        targetValue = if (thumbFraction >= 0.5f) activeGreen else offTrack,
        animationSpec = tween(170),
        label = "iosSwitchTrackColor",
    )

    val layoutWidth = 56.dp
    val layoutHeight = 32.dp
    val bleedX = 14.dp
    val bleedY = 12.dp

    val gestureModifier = modifier
        .size(width = layoutWidth, height = layoutHeight)
        .alpha(if (enabled) 1f else 0.45f)
        .semantics {
            role = Role.Switch
            toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            val touchSlop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val pointerId = down.id
                val startPos = down.position
                val startChecked = currentChecked
                isPressed = true
                var dragging = false
                var lastHalf = startChecked
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            if (dragging) {
                                val finalOn = (dragFraction ?: if (startChecked) 1f else 0f) >= 0.5f
                                flashToken += 1
                                if (finalOn != startChecked) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnCheckedChange(finalOn)
                                }
                            } else if (!change.isConsumed) {
                                change.consume()
                                flashToken += 1
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnCheckedChange(!startChecked)
                            }
                            break
                        }
                        val totalDx = change.position.x - startPos.x
                        val totalDy = change.position.y - startPos.y
                        if (!dragging) {
                            if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                // Yield vertical gesture to parent LazyColumn cleanly
                                break
                            }
                            if (abs(totalDx) > touchSlop) {
                                dragging = true
                                isDragging = true
                                dragFraction = if (startChecked) 1f else 0f
                            }
                        }
                        if (dragging) {
                            change.consume()
                            val travelPx = (size.width * 0.52f).coerceAtLeast(1f)
                            val base = if (startChecked) 1f else 0f
                            val nextFrac = (base + totalDx / travelPx).coerceIn(0f, 1f)
                            dragFraction = nextFrac
                            val nowHalf = nextFrac >= 0.5f
                            if (nowHalf != lastHalf) {
                                lastHalf = nowHalf
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                } finally {
                    isPressed = false
                    isDragging = false
                    dragFraction = null
                }
            }
        }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(LIQUID_GLASS_SWITCH_AGSL) }
        val brush = remember(shader) { ShaderBrush(shader) }
        Box(
            modifier = gestureModifier.drawWithCache {
                val bx = bleedX.toPx()
                val by = bleedY.toPx()
                val totalW = (size.width + bx * 2f).coerceAtLeast(1f)
                val totalH = (size.height + by * 2f).coerceAtLeast(1f)
                val trackHalfW = 26.dp.toPx()
                val trackHalfH = 12.2.dp.toPx()
                val trackCenterX = totalW * 0.5f
                val trackCenterY = totalH * 0.5f
                val shadowRadiusPx = 6.0.dp.toPx()
                onDrawBehind {
                    // Rest: 32.dp x 20.4.dp crisp white capsule inside 52.dp x 24.4.dp solid track.
                    // Pressed/Dragged: expands to 46.dp x 35.dp (+5.3.dp above/below, +7.6.dp overhang).
                    val thumbHalfW = (16.0.dp + 7.0.dp * liquidMorph).toPx()
                    val thumbHalfH = (10.2.dp + 7.3.dp * liquidMorph).toPx()
                    val restTravel = (trackHalfW - 16.0.dp.toPx() - 2.0.dp.toPx()).coerceAtLeast(1f)
                    val activeTravel = restTravel + 2.6.dp.toPx() * liquidMorph
                    val thumbCenterX = trackCenterX - activeTravel + (activeTravel * 2f) * thumbFraction

                    shader.setFloatUniform("iResolution", totalW, totalH)
                    shader.setFloatUniform("uTrackCenter", trackCenterX, trackCenterY)
                    shader.setFloatUniform("uTrackHalf", trackHalfW, trackHalfH)
                    shader.setFloatUniform("uThumbCenter", thumbCenterX, trackCenterY)
                    shader.setFloatUniform("uThumbHalf", thumbHalfW, thumbHalfH)
                    shader.setFloatUniform("uTrackColor", trackColor.red, trackColor.green, trackColor.blue, 1f)
                    shader.setFloatUniform("uSurfaceColor", resolvedSurfaceBg.red, resolvedSurfaceBg.green, resolvedSurfaceBg.blue, 1f)
                    shader.setFloatUniform("uIsOn", isOnAmount)
                    shader.setFloatUniform("uIsDark", if (dark) 1f else 0f)
                    shader.setFloatUniform("uLiquid", liquidMorph)
                    shader.setFloatUniform("uShadowRadius", shadowRadiusPx)
                    translate(left = -bx, top = -by) {
                        drawRect(brush = brush, topLeft = Offset.Zero, size = Size(totalW, totalH))
                    }
                }
            },
        )
    } else {
        // API < 33 fallback: crisp white pill at rest -> taller crystal-clear glass rim on interaction
        Box(modifier = gestureModifier, contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val trackW = 52.dp.toPx()
                val trackH = 24.4.dp.toPx()
                val trackLeft = (w - trackW) / 2f
                val trackTop = (h - trackH) / 2f
                val trackR = CornerRadius(trackH / 2f, trackH / 2f)

                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(trackLeft, trackTop),
                    size = Size(trackW, trackH),
                    cornerRadius = trackR,
                )

                val knobW = (32.dp + 14.dp * liquidMorph).toPx()
                val knobH = (20.4.dp + 14.6.dp * liquidMorph).toPx()
                val restTravel = (trackW / 2f - 16.dp.toPx() - 2.dp.toPx()).coerceAtLeast(1f)
                val travel = restTravel + 2.6.dp.toPx() * liquidMorph
                val cx = w * 0.5f - travel + (travel * 2f) * thumbFraction
                val cy = h * 0.5f
                val left = cx - knobW / 2f
                val top = cy - knobH / 2f
                val knobCorner = CornerRadius(knobH / 2f, knobH / 2f)

                drawRoundRect(
                    color = if (thumbFraction >= 0.5f && liquidMorph > 0.1f) {
                        Color(0xFF0EC954).copy(alpha = 0.14f * liquidMorph)
                    } else {
                        Color.Black.copy(alpha = if (dark) 0.28f else 0.12f)
                    },
                    topLeft = Offset(left, top + 1.4.dp.toPx()),
                    size = Size(knobW, knobH),
                    cornerRadius = knobCorner,
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 1f - 0.92f * liquidMorph),
                    topLeft = Offset(left, top),
                    size = Size(knobW, knobH),
                    cornerRadius = knobCorner,
                )
                if (liquidMorph > 0.02f) {
                    val rimAccent = if (thumbFraction >= 0.5f) activeGreen else Color(0xFF8E8E93)
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to rimAccent.copy(alpha = 0.88f * liquidMorph),
                            0.5f to rimAccent.copy(alpha = 0.64f * liquidMorph),
                            1.0f to rimAccent.copy(alpha = 0.90f * liquidMorph),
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
                        brush = Brush.linearGradient(
                            0.0f to Color.White.copy(alpha = 0.92f * liquidMorph),
                            0.35f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1.0f to Color.White.copy(alpha = 0.76f * liquidMorph),
                            start = Offset(left + inset, top + inset),
                            end = Offset(left + knobW - inset, top + knobH - inset),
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
 * Apple iOS 26/27 Floating Circular Liquid Glass Action Button (TopAppBar Back / Refresh orb).
 * When [backdropLayer] is supplied, samples and refracts scrolling content directly through the
 * circular crystal orb via live AGSL Snell lensing + diagonal dual-corner specular catchlights.
 */
@Composable
internal fun IosLiquidGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurface,
    size: Dp = 38.dp,
    iconSize: Dp = 19.dp,
    backdropLayer: GraphicsLayer? = null,
    contentPosInRoot: Offset = Offset.Zero,
    advancedTextures: Boolean = true,
    isFrostedGlass: Boolean = false,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val density = LocalDensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 1.09f else 1f,
        animationSpec = spring(dampingRatio = 0.60f, stiffness = 500f),
        label = "iosGlassOrbScale",
    )

    var orbPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var orbSizePx by remember { mutableStateOf(IntSize.Zero) }
    val hasLiveBackdrop = backdropLayer != null && advancedTextures

    val orbBlurPx = with(density) { (if (isFrostedGlass) 18.dp else 2.5.dp).toPx() }
    val orbRefractPx = with(density) { (if (isFrostedGlass) 4.dp else 16.dp).toPx() }
    val orbChromaPx = with(density) { (if (isFrostedGlass) 0.4.dp else 2.4.dp).toPx() }
    val orbRenderEffect = remember(hasLiveBackdrop, orbSizePx, orbBlurPx, orbRefractPx, orbChromaPx, isFrostedGlass, dark) {
        if (hasLiveBackdrop) {
            buildHyperOsGlassRenderEffect(
                sizePx = orbSizePx,
                blurRadiusPx = orbBlurPx,
                refractionPx = orbRefractPx,
                chromaticPx = orbChromaPx,
                isFrostedGlass = isFrostedGlass,
                dark = dark,
            )
        } else {
            null
        }
    }

    val orbBg = when {
        hasLiveBackdrop && !isFrostedGlass -> if (dark) {
            Brush.verticalGradient(listOf(Color(0xFF202226).copy(alpha = 0.22f), Color(0xFF121418).copy(alpha = 0.28f)))
        } else {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color(0xFFF4F5F8).copy(alpha = 0.12f)))
        }
        hasLiveBackdrop -> if (dark) {
            Brush.verticalGradient(listOf(Color(0xFF22242A).copy(alpha = 0.68f), Color(0xFF16181E).copy(alpha = 0.72f)))
        } else {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.72f), Color(0xFFF2F4F8).copy(alpha = 0.64f)))
        }
        dark -> Brush.verticalGradient(
            listOf(Color(0xFF2A2A2E).copy(alpha = 0.78f), Color(0xFF1C1C1E).copy(alpha = 0.74f)),
        )
        else -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.88f), Color(0xFFF5F5F7).copy(alpha = 0.82f)),
        )
    }
    val orbRim = if (dark) {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = if (hasLiveBackdrop && !isFrostedGlass) 0.54f else 0.36f),
            0.45f to Color.White.copy(alpha = 0.06f),
            1.0f to Color.White.copy(alpha = if (hasLiveBackdrop && !isFrostedGlass) 0.36f else 0.22f),
        )
    } else {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = 0.99f),
            0.46f to Color.Black.copy(alpha = 0.08f),
            1.0f to Color.White.copy(alpha = 0.90f),
        )
    }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (dark) 10.dp else 6.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.42f else 0.10f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.46f else 0.13f),
            )
            .clip(CircleShape)
            .onGloballyPositioned { coords ->
                if (hasLiveBackdrop) {
                    val pos = coords.positionInRoot()
                    if ((pos - orbPosInRoot).getDistanceSquared() > 0.25f) {
                        orbPosInRoot = pos
                    }
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (hasLiveBackdrop && backdropLayer != null && orbRenderEffect != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .onSizeChanged { if (it != orbSizePx) orbSizePx = it }
                    .graphicsLayer {
                        clip = true
                        renderEffect = orbRenderEffect
                    }
                    .drawWithContent {
                        if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                            translate(
                                left = contentPosInRoot.x - orbPosInRoot.x,
                                top = contentPosInRoot.y - orbPosInRoot.y,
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
                .background(orbBg)
                .border(if (hasLiveBackdrop && !isFrostedGlass) 1.1.dp else 0.9.dp, orbRim, CircleShape),
        )
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Apple iOS 26/27 Spring-Animated Pill Segmented Control with raised Liquid Glass selection thumb.
 */
@Composable
internal fun IosSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (items.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val pillShape = RoundedCornerShape(999.dp)
    val trackBg = if (dark) Color(0xFF1C1C1E) else Color(0xFFE5E5EA)
    val trackBorder = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.055f)
    val clampedIndex = selectedIndex.coerceIn(0, items.lastIndex)

    val animatedSlot by animateFloatAsState(
        targetValue = clampedIndex.toFloat(),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "iosSegmentedSlot",
    )

    val thumbBg = if (dark) {
        Brush.verticalGradient(listOf(Color(0xFF3E3E42), Color(0xFF313135)))
    } else {
        Brush.verticalGradient(listOf(Color.White, Color(0xFFF8F8FA)))
    }
    val thumbRim = if (dark) {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = 0.28f),
            0.5f to Color.White.copy(alpha = 0.04f),
            1.0f to Color.White.copy(alpha = 0.16f),
        )
    } else {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = 0.98f),
            0.5f to Color.Black.copy(alpha = 0.06f),
            1.0f to Color.White.copy(alpha = 0.88f),
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(pillShape)
            .background(trackBg)
            .border(0.65.dp, trackBorder, pillShape)
            .padding(3.5.dp),
    ) {
        val count = items.size.coerceAtLeast(1)
        val slotW = maxWidth / count
        val slotWPx = (constraints.maxWidth.toFloat() / count).coerceAtLeast(1f)

        // Sliding Raised Liquid Glass Selection Capsule
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset(x = (animatedSlot * slotWPx).roundToInt(), y = 0) }
                .size(width = slotW, height = 33.dp)
                .shadow(
                    elevation = if (dark) 6.dp else 3.dp,
                    shape = pillShape,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.36f else 0.10f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.42f else 0.12f),
                )
                .clip(pillShape)
                .background(thumbBg)
                .border(0.8.dp, thumbRim, pillShape),
        )

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { idx, label ->
                val selected = idx == clampedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(pillShape)
                        .clickable(
                            enabled = enabled,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            if (!selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(idx)
                            }
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) {
                            MiuixTheme.colorScheme.onSurface
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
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
 * Automatically provides [LocalLiquidGlassSurfaceColor] so nested [IosLiquidGlassSwitch] controls
 * refract the exact card surface color seamlessly.
 */
@Composable
internal fun IosGroupedCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    insideMargin: PaddingValues = PaddingValues(0.dp),
    containerColor: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(cornerRadius)
    val cardBg = containerColor ?: if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val rimColor = borderColor ?: if (dark) Color.White.copy(alpha = 0.085f) else Color.Black.copy(alpha = 0.055f)
    val rimWidth = if (borderColor != null) 0.95.dp else 0.65.dp

    CompositionLocalProvider(LocalLiquidGlassSurfaceColor provides cardBg) {
        if (onClick != null) {
            Card(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .border(rimWidth, rimColor, shape),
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
                    .border(rimWidth, rimColor, shape),
                colors = CardDefaults.defaultColors(color = cardBg),
                cornerRadius = cornerRadius,
                insideMargin = insideMargin,
                pressFeedbackType = PressFeedbackType.None,
                content = content,
            )
        }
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
 * Pure monochrome iOS 26 rounded-square leading icon badge (32.dp squircle).
 * Defaults to refined monochrome ink; pass [tint] only for explicit semantic states.
 */
@Composable
internal fun IosIconBadge(
    icon: ImageVector,
    tint: Color? = null,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val fg = tint ?: if (dark) Color(0xFFE5E5EA) else Color(0xFF1C1C1E)
    val bg = if (tint != null) {
        tint.copy(alpha = if (dark) 0.16f else 0.11f)
    } else {
        if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.055f)
    }
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(17.dp),
        )
    }
}

/**
 * MIUIX Compose × iOS 26/27 Grouped Switch Row featuring [IosLiquidGlassSwitch].
 * End padding (16.dp) aligns cleanly with [IosDisclosureRow] and [IosCheckmarkRow].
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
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
 * Apple iOS 26/27 Monochrome Checkmark Selection Row (matches Clear ✓ / Tinted Liquid Glass settings).
 */
@Composable
internal fun IosCheckmarkRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    dimmed: Boolean = false,
) {
    val contentAlpha = when {
        !enabled -> 0.45f
        dimmed -> 0.62f
        else -> 1f
    }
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
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = contentAlpha),
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = MiuixIcons.Ok,
                contentDescription = "Selected",
                tint = MiuixTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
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
