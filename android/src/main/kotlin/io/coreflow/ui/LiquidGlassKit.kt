package io.coreflow.ui

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader as AndroidShader
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import kotlin.math.abs
import kotlin.math.roundToInt

/* ============================================================================
 * CoreFlow MIUIX Compose × Apple iOS 26/27 Liquid Glass UI Kit
 *
 * Modular home for:
 * - IosPalette: Apple iOS 26/27 Settings semantic color tokens
 * - LocalLiquidGlassSurfaceColor: exact container surface propagation for optical refraction
 * - HyperOsBoundaryBlurCurtain: zero-allocation 2-tier progressive GPU scroll edge blur
 * - buildHyperOsGlassRenderEffect: chained GPU Blur + AGSL Optical Liquid Glass (Clear / Tinted)
 * - HyperOsFloatingPillNavBar: 5-tab Liquid Glass dock + Layer-3 3D tab refraction + Search Orb
 * - IosLiquidGlassKeyboardSearchBar: floating glass pill docked cleanly above the IME keyboard
 * - IosLiquidGlassSwitch: physically-based Snell's Law AGSL Liquid Glass toggle switch
 * - IosLiquidGlassCircleButton & IosSegmentedControl: authentic iOS 26/27 controls
 * - Concentric 26.dp iOS Grouped Cards, Dividers, Headers, Footers & Rows
 * ============================================================================ */

internal object IosPalette {
    val nothingRed = Color(0xFFF2555A)

    fun blue(dark: Boolean) = if (dark) Color(0xFF4DA3FF) else Color(0xFF1F75FE)
    fun green(dark: Boolean) = if (dark) Color(0xFF34C77B) else Color(0xFF1F9D5D)
    fun indigo(dark: Boolean) = if (dark) Color(0xFF7BB8FF) else Color(0xFF3D6EB5)
    fun orange(dark: Boolean) = if (dark) Color(0xFFE0A854) else Color(0xFFB87B1E)
    fun red(dark: Boolean) = if (dark) Color(0xFFF2555A) else Color(0xFFD93036)
    fun teal(dark: Boolean) = if (dark) Color(0xFF64B8C4) else Color(0xFF2B7E8C)
    fun purple(dark: Boolean) = if (dark) Color(0xFF8FA4C4) else Color(0xFF526480)
    fun pink(dark: Boolean) = if (dark) Color(0xFFF2555A) else Color(0xFFD93036)
    fun gray(dark: Boolean) = if (dark) Color(0xFF7E8898) else Color(0xFF757E8D)
}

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

    val midBlurPx = with(density) { (if (isFrostedGlass) 20.dp else 14.dp).toPx() }
    val deepBlurPx = with(density) { (if (isFrostedGlass) 40.dp else 28.dp).toPx() }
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

        // Pronounced HyperOS 3 × iOS 26 optical glass bevel + clean 3D convex center magnification
        float bevelWidth = clamp(radius * 0.44, 11.0, 28.0);
        float edgeT = clamp(1.0 - (depth / bevelWidth), 0.0, 1.0);
        float curve = pow(edgeT, 1.80);

        float2 convexPull = (p / max(radius, 1.0)) * (radius * 0.082 * (1.0 - uFrosted));
        float2 refractOffset = normal * (curve * uRefraction) + convexPull * (1.0 - edgeT * 0.34);

        float2 minB = float2(1.0, 1.0);
        float2 maxB = size - float2(1.0, 1.0);
        float2 baseCoord = clamp(fragCoord - refractOffset, minB, maxB);
        half4 centerSample = uContent.eval(baseCoord);

        half3 rgb = centerSample.rgb;
        if (uChromatic > 0.01) {
            float chromaMask = smoothstep(0.28, 1.0, edgeT);
            float chromaShift = curve * chromaMask * uChromatic;
            float2 rCoord = clamp(baseCoord - normal * chromaShift, minB, maxB);
            float2 bCoord = clamp(baseCoord + normal * chromaShift, minB, maxB);
            rgb = half3(
                uContent.eval(rCoord).r,
                centerSample.g,
                uContent.eval(bCoord).b
            );
        }

        // Optical vibrancy lift (keeps Clear glass luminous & Frosted glass richly saturated)
        half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
        rgb = mix(half3(luma, luma, luma), rgb, half(uVibrancy));

        // Dual-frequency satin etched micro-grain strictly in Frosted Glass mode
        if (uFrosted > 0.5) {
            float fineGrain = (hash12(floor(fragCoord)) - 0.5) * 0.026;
            float softGrain = (hash12(floor(fragCoord * 0.5)) - 0.5) * 0.012;
            half g = half(fineGrain + softGrain);
            rgb += half3(g, g, g);
        }

        // Extreme Crystal Clear transparency vs HyperOS Midnight Slate Frosted contrast
        if (uIsDark > 0.5) {
            half darkScale = half(0.99 - 0.22 * uFrosted);
            half3 slateLift = half3(half(0.014 + 0.044 * uFrosted), half(0.017 + 0.052 * uFrosted), half(0.024 + 0.068 * uFrosted));
            rgb = clamp(rgb * darkScale + slateLift, half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        } else {
            half lightMix = half(0.018 + 0.300 * uFrosted);
            rgb = clamp(mix(rgb, half3(0.97, 0.985, 1.0), lightMix), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
        }

        // Glass wall refractive depth shadow right inside the outer bezel (creates tangible 3D bulge)
        float innerWall = smoothstep(0.45, 0.78, edgeT) * (1.0 - smoothstep(0.84, 0.98, edgeT));
        float wallAmt = innerWall * (1.0 - 0.52 * uFrosted) * (uIsDark > 0.5 ? 0.145 : 0.115);
        rgb = max(rgb - half3(half(wallAmt), half(wallAmt), half(wallAmt)), half3(0.0, 0.0, 0.0));

        // Dual-Corner Diagonal Fresnel Specular Catchlights + Upper Studio Arch + Cool Ice-Blue Caustic Rim
        float outerRim = smoothstep(0.70, 1.0, edgeT);
        float innerRibbon = smoothstep(0.48, 0.74, edgeT) * (1.0 - smoothstep(0.82, 0.96, edgeT));
        float upperMeniscus = smoothstep(0.16, 0.70, edgeT) * (1.0 - smoothstep(0.84, 0.98, edgeT)) * smoothstep(0.05, 0.78, -normal.y);
        float lowerCaustic = smoothstep(0.42, 0.86, edgeT) * (1.0 - smoothstep(0.90, 0.99, edgeT)) * smoothstep(0.22, 0.92, normal.y);
        float keyLight = pow(clamp(dot(normal, normalize(float2(-0.44, -0.90))), 0.0, 1.0), 1.40);
        float bounceLight = pow(clamp(dot(normal, normalize(float2(0.44, 0.90))), 0.0, 1.0), 1.60);
        float topEdge = clamp(dot(normal, float2(0.0, -1.0)), 0.0, 1.0);
        float specular =
            outerRim * (keyLight * (0.58 - 0.20 * uFrosted) + bounceLight * (0.38 - 0.14 * uFrosted) + topEdge * (0.20 - 0.06 * uFrosted)) +
            innerRibbon * (keyLight * (0.24 - 0.10 * uFrosted) + bounceLight * (0.16 - 0.07 * uFrosted)) +
            upperMeniscus * (0.20 - 0.10 * uFrosted);
        float causticVal = lowerCaustic * (0.18 - 0.08 * uFrosted) * (uIsDark > 0.5 ? 0.82 : 0.72);
        half3 causticTint = uIsDark > 0.5 ? half3(0.76, 0.89, 1.0) : half3(0.92, 0.96, 1.0);

        half specVal = half(specular * (uIsDark > 0.5 ? 0.78 : 0.98));
        rgb = clamp(rgb + half3(specVal, specVal, specVal) + causticTint * half(causticVal), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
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
                setFloatUniform("uVibrancy", if (isFrostedGlass) 1.24f else if (dark) 1.30f else 1.26f)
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
 * - Sleek 58.dp floating optical glass pill with Clear (crystal lens) vs Tinted (frosted) modes
 *   and diagonal dual-corner specular catchlights.
 * - True Layer-3 3D Magnifying Droplet: samples both the page backdrop and [dockCompositeLayer]
 *   (which records Layer 1 + Resting Pill + Foreground Tab Icons/Labels), rendering the active
 *   lens ON TOP of the tab row so icons and labels physically refract and magnify inside the 3D bulge.
 * - Optional detached 58.dp Circular Liquid Glass Search Orb (`showSearchOrb`), morphing smoothly
 *   into a full-width keyboard-docked Liquid Glass Search Pill ([IosLiquidGlassKeyboardSearchBar]).
 */
@Composable
internal fun HyperOsFloatingPillNavBar(
    tabs: List<NavTabSpec>,
    selectedIndex: Int,
    pagerProgressProvider: () -> Float,
    backdropLayer: GraphicsLayer,
    contentPosInRoot: Offset,
    advancedTextures: Boolean,
    isFrostedGlass: Boolean,
    onSelect: (Int) -> Unit,
    isPagerScrollingProvider: () -> Boolean = { false },
    showSearchOrb: Boolean = false,
    isSearchActive: Boolean = false,
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onSearchOpen: () -> Unit = {},
    onSearchClose: () -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val pillShape = RoundedCornerShape(999.dp)
    val activeInk = IosPalette.blue(dark)
    val inactiveInk = if (dark) Color(0xFFA0A0A8) else Color(0xFF56565B)
    val dockHeight = 58.dp
    val indicatorBaseHeight = 50.dp
    val dockHeightPx = with(density) { dockHeight.toPx() }
    val dockInsetPx = with(density) { 4.dp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .padding(horizontal = 15.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = isSearchActive && showSearchOrb,
            transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(
                    initialScale = 0.88f,
                    transformOrigin = TransformOrigin(1f, 0.5f),
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
                )) togetherWith (fadeOut(tween(115)) + scaleOut(
                    targetScale = 0.92f,
                    transformOrigin = TransformOrigin(1f, 0.5f),
                )) using SizeTransform(clip = false)
            },
            label = "navDockOrSearchPill",
        ) { searchMode ->
            if (searchMode) {
                IosLiquidGlassKeyboardSearchBar(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    onClose = onSearchClose,
                    backdropLayer = backdropLayer,
                    contentPosInRoot = contentPosInRoot,
                    advancedTextures = advancedTextures,
                    isFrostedGlass = isFrostedGlass,
                )
            } else {
                var dockShellPosInRoot by remember { mutableStateOf(Offset.Zero) }
                var pillPosInRoot by remember { mutableStateOf(Offset.Zero) }
                var pillSizePx by remember { mutableStateOf(IntSize.Zero) }
                var dropletSizePx by remember { mutableStateOf(IntSize.Zero) }
                var dragSlotFloat by remember { mutableStateOf<Float?>(null) }
                var isScrubbing by remember { mutableStateOf(false) }
                var lastScrubSlot by remember { mutableIntStateOf(-1) }
                var tapMorphToken by remember { mutableIntStateOf(0) }
                var tapMorphActive by remember { mutableStateOf(false) }

                val tabItemsLayer = rememberGraphicsLayer()

                var latchedShowSearchOrb by remember { mutableStateOf(showSearchOrb) }
                LaunchedEffect(showSearchOrb, isScrubbing) {
                    if (!isScrubbing) {
                        latchedShowSearchOrb = showSearchOrb
                    }
                }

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
                        delay(210L)
                        tapMorphActive = false
                    }
                }

                val maxSlot = (tabs.size - 1).coerceAtLeast(0).toFloat()
                val selectedSlot = tabs.indexOfFirst { it.index == selectedIndex }.coerceAtLeast(0).toFloat().coerceIn(0f, maxSlot)
                val latestSelectedSlotState = rememberUpdatedState(selectedSlot)
                val latestPagerProgressProvider by rememberUpdatedState(pagerProgressProvider)
                val latestIsPagerScrollingProvider by rememberUpdatedState(isPagerScrollingProvider)
                val slotAnim = remember { Animatable(selectedSlot) }
                LaunchedEffect(maxSlot) {
                    snapshotFlow {
                        val dragVal = dragSlotFloat
                        val scrubbing = isScrubbing
                        val pagerScrolling = latestIsPagerScrollingProvider()
                        val pagerVal = latestPagerProgressProvider().coerceIn(0f, maxSlot)
                        val selVal = latestSelectedSlotState.value
                        when {
                            scrubbing && dragVal != null -> true to dragVal.coerceIn(0f, maxSlot)
                            pagerScrolling -> true to pagerVal
                            else -> false to selVal
                        }
                    }.collectLatest { (instantSnap, target) ->
                        if (instantSnap) {
                            slotAnim.snapTo(target)
                        } else {
                            slotAnim.animateTo(
                                targetValue = target,
                                animationSpec = spring(dampingRatio = 0.78f, stiffness = 780f),
                            )
                        }
                    }
                }

                val dropletMorph by animateFloatAsState(
                    targetValue = if (isScrubbing || tapMorphActive || anyTabPressed) 1f else 0f,
                    animationSpec = spring(dampingRatio = 0.56f, stiffness = 420f),
                    label = "floatingGlassDropletMorph",
                )
                val orbProgress by animateFloatAsState(
                    targetValue = if (latchedShowSearchOrb) 1f else 0f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
                    label = "detachedSearchOrbMorph",
                )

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

                // Active Layer-3 Magnifying Droplet: ultra-clear 0.35.dp blur so icons & labels remain crystal sharp
                val dropletBlurPx = with(density) { 0.35.dp.toPx() }
                val dropletRefractPx = with(density) { 10.dp.toPx() }
                val dropletChromaPx = with(density) { 2.2.dp.toPx() }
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
                            listOf(Color(0xFF161E2E).copy(alpha = 0.72f), Color(0xFF0E1420).copy(alpha = 0.78f))
                        } else {
                            listOf(Color(0xFFFAFCFF).copy(alpha = 0.72f), Color(0xFFEFF4FC).copy(alpha = 0.66f))
                        },
                    )
                    else -> Brush.verticalGradient(
                        if (dark) {
                            listOf(Color(0xFF161E2E).copy(alpha = 0.22f), Color(0xFF0C111C).copy(alpha = 0.28f))
                        } else {
                            listOf(Color.White.copy(alpha = 0.18f), Color(0xFFF2F6FC).copy(alpha = 0.10f))
                        },
                    )
                }

                val capsuleRimBrush = if (dark) {
                    Brush.linearGradient(
                        0.00f to Color(0xFFD8EBFF).copy(alpha = if (isFrostedGlass) 0.34f else 0.58f),
                        0.36f to Color.White.copy(alpha = 0.08f),
                        0.66f to Color(0xFF4DA3FF).copy(alpha = 0.09f),
                        1.00f to Color(0xFFB8DAFF).copy(alpha = if (isFrostedGlass) 0.24f else 0.42f),
                    )
                } else {
                    Brush.linearGradient(
                        0.00f to Color.White.copy(alpha = 0.98f),
                        0.38f to Color.White.copy(alpha = if (isFrostedGlass) 0.48f else 0.70f),
                        0.66f to Color(0xFF1F75FE).copy(alpha = 0.08f),
                        1.00f to Color.White.copy(alpha = if (isFrostedGlass) 0.80f else 0.96f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 5-Tab Floating Liquid Glass Pill Dock
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .height(dockHeight + 14.dp)
                            .onGloballyPositioned { coords ->
                                val pos = coords.positionInRoot()
                                if ((pos - dockShellPosInRoot).getDistanceSquared() > 0.25f) {
                                    dockShellPosInRoot = pos
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val slotCount = tabs.size.coerceAtLeast(1)
                        val slotWidthDp = (maxWidth - 8.dp) / slotCount
                        val slotWidthPx = ((constraints.maxWidth.toFloat() - dockInsetPx * 2f) / slotCount).coerceAtLeast(1f)
                        val dockShellHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

                        val latestTabs by rememberUpdatedState(tabs)
                        val latestSlotWidthPx by rememberUpdatedState(slotWidthPx)
                        val latestMaxSlot by rememberUpdatedState(maxSlot)
                        val latestOnSelect by rememberUpdatedState(onSelect)

                        Box(
                            modifier = Modifier.fillMaxSize(),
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

                            // LAYER 2: Interactive Surface + Resting Pill + Foreground Tab Items
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 4.dp)
                                    .pointerInput(Unit) {
                                        try {
                                            detectHorizontalDragGestures(
                                                onDragStart = { startOffset ->
                                                    isScrubbing = true
                                                    val sw = latestSlotWidthPx.coerceAtLeast(1f)
                                                    val currentTabs = latestTabs
                                                    val pos = ((startOffset.x / sw) - 0.5f).coerceIn(0f, latestMaxSlot)
                                                    dragSlotFloat = pos
                                                    val idx = pos.roundToInt().coerceIn(0, currentTabs.lastIndex)
                                                    lastScrubSlot = idx
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    latestOnSelect(currentTabs[idx].index)
                                                },
                                                onHorizontalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val sw = latestSlotWidthPx.coerceAtLeast(1f)
                                                    val currentTabs = latestTabs
                                                    val cur = dragSlotFloat ?: latestPagerProgressProvider()
                                                    val next = (cur + dragAmount / sw).coerceIn(0f, latestMaxSlot)
                                                    dragSlotFloat = next
                                                    val idx = next.roundToInt().coerceIn(0, currentTabs.lastIndex)
                                                    if (idx != lastScrubSlot) {
                                                        lastScrubSlot = idx
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        latestOnSelect(currentTabs[idx].index)
                                                    }
                                                },
                                                onDragEnd = {
                                                    val currentTabs = latestTabs
                                                    val finalIdx = (dragSlotFloat ?: latestPagerProgressProvider())
                                                        .roundToInt()
                                                        .coerceIn(0, currentTabs.lastIndex)
                                                    latestOnSelect(currentTabs[finalIdx].index)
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
                                        } finally {
                                            isScrubbing = false
                                            dragSlotFloat = null
                                            lastScrubSlot = -1
                                        }
                                    },
                            ) {
                                // Subtle resting glass selection pill (fades out cleanly as Layer-3 lens blooms)
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .offset {
                                            IntOffset(
                                                x = (slotAnim.value * slotWidthPx).roundToInt(),
                                                y = 0,
                                            )
                                        }
                                        .size(width = slotWidthDp, height = indicatorBaseHeight)
                                        .clip(pillShape),
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val w = size.width
                                        val h = size.height
                                        val r = CornerRadius(h / 2f, h / 2f)
                                        val fillFade = 1f - 0.88f * dropletMorph
                                        drawRoundRect(
                                            brush = Brush.verticalGradient(
                                                0.00f to if (dark) {
                                                    Color(0xFF4DA3FF).copy(alpha = 0.22f * fillFade)
                                                } else {
                                                    Color(0xFF1F75FE).copy(alpha = 0.12f * fillFade)
                                                },
                                                0.50f to if (dark) {
                                                    Color(0xFF4DA3FF).copy(alpha = 0.13f * fillFade)
                                                } else {
                                                    Color(0xFF1F75FE).copy(alpha = 0.07f * fillFade)
                                                },
                                                1.00f to if (dark) {
                                                    Color(0xFF4DA3FF).copy(alpha = 0.17f * fillFade)
                                                } else {
                                                    Color(0xFF1F75FE).copy(alpha = 0.10f * fillFade)
                                                },
                                            ),
                                            cornerRadius = r,
                                        )
                                        if (fillFade > 0.04f) {
                                            drawRoundRect(
                                                brush = Brush.linearGradient(
                                                    0.00f to Color(0xFFD6EAFF).copy(alpha = (if (dark) 0.48f else 0.94f) * fillFade),
                                                    0.42f to Color(0xFF4DA3FF).copy(alpha = (if (dark) 0.14f else 0.26f) * fillFade),
                                                    1.00f to Color.White.copy(alpha = (if (dark) 0.28f else 0.86f) * fillFade),
                                                    start = Offset(0f, 0f),
                                                    end = Offset(w, h),
                                                ),
                                                topLeft = Offset(0.5f, 0.5f),
                                                size = Size((w - 1f).coerceAtLeast(1f), (h - 1f).coerceAtLeast(1f)),
                                                cornerRadius = r,
                                                style = Stroke(width = 0.9.dp.toPx()),
                                            )
                                        }
                                    }
                                }

                                // Foreground Tab Items (recorded cleanly into tabItemsLayer without Layer-1 background)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(dockHeight)
                                        .align(Alignment.Center)
                                        .drawWithContent {
                                            if (advancedTextures && dropletMorph > 0.01f) {
                                                tabItemsLayer.record {
                                                    this@drawWithContent.drawContent()
                                                }
                                                drawLayer(tabItemsLayer)
                                            } else {
                                                drawContent()
                                            }
                                        },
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
                                                1.06f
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
                                                            .background(IosPalette.red(dark))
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
                                                fontSize = if (latchedShowSearchOrb) 9.5.sp else 10.sp,
                                                letterSpacing = if (latchedShowSearchOrb) (-0.15).sp else 0.sp,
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

                        // LAYER 3 (Non-clickable Sibling Above Tab Row): True 3D Magnifying Liquid Glass Droplet
                        // Refracts BOTH page backdrop (overhangs) AND tabItemsLayer (transparent Tab Row)!
                        if (dropletMorph > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .offset {
                                            IntOffset(
                                                x = (slotAnim.value * slotWidthPx).roundToInt(),
                                                y = 0,
                                            )
                                        }
                                        .size(width = slotWidthDp, height = indicatorBaseHeight)
                                        .graphicsLayer {
                                            alpha = dropletMorph
                                            scaleX = 1f + 0.14f * dropletMorph
                                            scaleY = 1f + 0.18f * dropletMorph
                                            transformOrigin = TransformOrigin.Center
                                        }
                                        .shadow(
                                            elevation = 10.dp * dropletMorph,
                                            shape = pillShape,
                                            ambientColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.16f),
                                            spotColor = Color.Black.copy(alpha = if (dark) 0.58f else 0.22f),
                                        )
                                        .clip(pillShape),
                                ) {
                                    if (advancedTextures) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .onSizeChanged { if (it != dropletSizePx) dropletSizePx = it }
                                                .graphicsLayer {
                                                    clip = true
                                                    renderEffect = dropletRenderEffect
                                                }
                                                .drawWithContent {
                                                    val localX = dockInsetPx + slotAnim.value * slotWidthPx
                                                    val localY = (dockShellHeightPx - size.height) * 0.5f
                                                    if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                                        val dropletRootX = dockShellPosInRoot.x + localX
                                                        val dropletRootY = dockShellPosInRoot.y + localY
                                                        translate(
                                                            left = contentPosInRoot.x - dropletRootX,
                                                            top = contentPosInRoot.y - dropletRootY,
                                                        ) {
                                                            drawLayer(backdropLayer)
                                                        }
                                                    }
                                                    drawRect(
                                                        color = if (dark) {
                                                            Color(0xFF14161C).copy(alpha = 0.10f)
                                                        } else {
                                                            Color.White.copy(alpha = 0.10f)
                                                        },
                                                    )
                                                    if (tabItemsLayer.size.width > 0 && tabItemsLayer.size.height > 0) {
                                                        translate(
                                                            left = -(slotAnim.value * slotWidthPx),
                                                            top = -((dockHeightPx - size.height) * 0.5f),
                                                        ) {
                                                            drawLayer(tabItemsLayer)
                                                        }
                                                    }
                                                },
                                        )
                                    }

                                    // Razor-sharp optical Fresnel rim + Light-mode glass silhouette + studio catchlights
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val w = size.width
                                        val h = size.height
                                        val r = CornerRadius(h / 2f, h / 2f)
                                        drawRoundRect(
                                            brush = Brush.verticalGradient(
                                                0.00f to Color.White.copy(alpha = if (dark) 0.04f else 0.03f),
                                                0.26f to Color.Transparent,
                                                1.00f to Color.Transparent,
                                            ),
                                            cornerRadius = r,
                                        )
                                        if (!dark) {
                                            drawRoundRect(
                                                color = Color(0xFF0A1020).copy(alpha = 0.11f),
                                                topLeft = Offset(0.5f, 0.5f),
                                                size = Size((w - 1f).coerceAtLeast(1f), (h - 1f).coerceAtLeast(1f)),
                                                cornerRadius = r,
                                                style = Stroke(width = 0.85.dp.toPx()),
                                            )
                                        }
                                        val inset = 1.4.dp.toPx()
                                        drawRoundRect(
                                            brush = Brush.linearGradient(
                                                0.00f to Color.White.copy(alpha = if (dark) 0.78f else 0.99f),
                                                0.28f to Color.Transparent,
                                                0.72f to Color.Transparent,
                                                1.00f to Color.White.copy(alpha = if (dark) 0.54f else 0.92f),
                                                start = Offset(0f, 0f),
                                                end = Offset(w, h),
                                            ),
                                            topLeft = Offset(inset, inset),
                                            size = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f)),
                                            cornerRadius = CornerRadius((h / 2f - inset).coerceAtLeast(1f)),
                                            style = Stroke(width = 1.35.dp.toPx()),
                                        )
                                        drawRoundRect(
                                            brush = Brush.linearGradient(
                                                0.00f to Color.White.copy(alpha = if (dark) 0.90f else 1.0f),
                                                0.40f to Color.White.copy(alpha = if (dark) 0.22f else 0.42f),
                                                0.64f to Color.White.copy(alpha = if (dark) 0.16f else 0.30f),
                                                1.00f to Color.White.copy(alpha = if (dark) 0.62f else 0.92f),
                                                start = Offset(0f, 0f),
                                                end = Offset(w, h),
                                            ),
                                            topLeft = Offset(0.5f, 0.5f),
                                            size = Size((w - 1f).coerceAtLeast(1f), (h - 1f).coerceAtLeast(1f)),
                                            cornerRadius = r,
                                            style = Stroke(width = 1.35.dp.toPx()),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Detached 58.dp Circular Liquid Glass Search Orb (Apps tab only)
                    if (latchedShowSearchOrb || orbProgress > 0.01f) {
                        Row(
                            modifier = Modifier
                                .width((dockHeight + 10.dp) * orbProgress)
                                .graphicsLayer {
                                    alpha = orbProgress
                                    scaleX = 0.72f + 0.28f * orbProgress
                                    scaleY = 0.72f + 0.28f * orbProgress
                                    transformOrigin = TransformOrigin(1f, 0.5f)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Spacer(Modifier.width(10.dp))
                            IosLiquidGlassCircleButton(
                                icon = MiuixIcons.Search,
                                contentDescription = "Search apps",
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSearchOpen()
                                },
                                tint = if (searchQuery.isNotBlank()) IosPalette.blue(dark) else MiuixTheme.colorScheme.onSurface,
                                size = dockHeight,
                                iconSize = 21.dp,
                                backdropLayer = backdropLayer,
                                contentPosInRoot = contentPosInRoot,
                                advancedTextures = advancedTextures,
                                isFrostedGlass = isFrostedGlass,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Keyboard-Docked Floating Liquid Glass Search Pill (iOS 26/27 & HyperOS Spotlight style):
 * Rises flush directly above the IME keyboard, refracting scrolled apps underneath in real time,
 * auto-focusing the [BasicTextField], and featuring a crisp Canvas clear button + trailing Done action.
 */
@Composable
internal fun IosLiquidGlassKeyboardSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    backdropLayer: GraphicsLayer,
    contentPosInRoot: Offset,
    advancedTextures: Boolean,
    isFrostedGlass: Boolean,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val pillShape = RoundedCornerShape(999.dp)

    var barPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var barSizePx by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(Unit) {
        delay(60L)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    val barBlurPx = with(density) { (if (isFrostedGlass) 24.dp else 3.5.dp).toPx() }
    val barRefractPx = with(density) { (if (isFrostedGlass) 5.dp else 18.dp).toPx() }
    val barChromaPx = with(density) { (if (isFrostedGlass) 0.5.dp else 2.8.dp).toPx() }
    val barRenderEffect = remember(barSizePx, barBlurPx, barRefractPx, barChromaPx, isFrostedGlass, dark) {
        buildHyperOsGlassRenderEffect(
            sizePx = barSizePx,
            blurRadiusPx = barBlurPx,
            refractionPx = barRefractPx,
            chromaticPx = barChromaPx,
            isFrostedGlass = isFrostedGlass,
            dark = dark,
        )
    }

    val veilBrush = when {
        !advancedTextures -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF1E1E22).copy(alpha = 0.96f), Color(0xFF161618).copy(alpha = 0.96f))
            } else {
                listOf(Color.White.copy(alpha = 0.97f), Color(0xFFF4F6FA).copy(alpha = 0.97f))
            },
        )
        isFrostedGlass -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF20222A).copy(alpha = 0.74f), Color(0xFF161820).copy(alpha = 0.78f))
            } else {
                listOf(Color.White.copy(alpha = 0.74f), Color(0xFFF3F6FB).copy(alpha = 0.68f))
            },
        )
        else -> Brush.verticalGradient(
            if (dark) {
                listOf(Color(0xFF1E2026).copy(alpha = 0.24f), Color(0xFF121418).copy(alpha = 0.30f))
            } else {
                listOf(Color.White.copy(alpha = 0.20f), Color(0xFFF6F8FC).copy(alpha = 0.14f))
            },
        )
    }

    val rimBrush = if (dark) {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = if (isFrostedGlass) 0.34f else 0.58f),
            0.45f to Color.White.copy(alpha = 0.08f),
            1.0f to Color.White.copy(alpha = if (isFrostedGlass) 0.24f else 0.40f),
        )
    } else {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = 0.99f),
            0.45f to Color.Black.copy(alpha = 0.08f),
            1.0f to Color.White.copy(alpha = 0.92f),
        )
    }

    val blueAccent = IosPalette.blue(dark)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .shadow(
                elevation = if (dark) 22.dp else 16.dp,
                shape = pillShape,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.54f else 0.14f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.60f else 0.18f),
            )
            .clip(pillShape)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                if ((pos - barPosInRoot).getDistanceSquared() > 0.25f) {
                    barPosInRoot = pos
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (advancedTextures) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .onSizeChanged { if (it != barSizePx) barSizePx = it }
                    .graphicsLayer {
                        clip = true
                        renderEffect = barRenderEffect
                    }
                    .drawWithContent {
                        if (backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                            translate(
                                left = contentPosInRoot.x - barPosInRoot.x,
                                top = contentPosInRoot.y - barPosInRoot.y,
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
                .background(veilBrush)
                .border(BorderStroke(1.15.dp, rimBrush), pillShape),
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 18.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = MiuixIcons.Search,
                contentDescription = "Search",
                tint = blueAccent,
                modifier = Modifier.size(19.dp),
            )

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    cursorBrush = SolidColor(blueAccent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboardController?.hide()
                            onClose()
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                if (query.isEmpty()) {
                    Text(
                        text = "Search app name or package...",
                        fontSize = 15.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (query.isNotEmpty()) {
                val clearFg = if (dark) Color(0xFFE5E5EA) else Color(0xFF3A3A3C)
                val clearBg = if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f)
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(clearBg)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onQueryChange("")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(9.dp)) {
                        val stroke = 1.6.dp.toPx()
                        drawLine(
                            color = clearFg,
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = clearFg,
                            start = Offset(size.width, 0f),
                            end = Offset(0f, size.height),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .clip(pillShape)
                    .background(blueAccent.copy(alpha = if (dark) 0.20f else 0.12f))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        keyboardController?.hide()
                        onClose()
                    }
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Done",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = blueAccent,
                    maxLines = 1,
                )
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
    uniform float uSlidePos;
    uniform float uVelocity;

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
        half3 emeraldGlow = uIsDark > 0.5 ? half3(0.03, 0.48, 0.22) : half3(0.04, 0.78, 0.32);
        half3 shadowRgb = mix(neutralShadow, emeraldGlow, half(uIsOn * uLiquid * (uIsDark > 0.5 ? 0.38 : 0.82)));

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

        // Full optical meniscus (0.34 * thumbR) + convex center dome magnification + strong Snell refraction
        float depth = max(-dThumb, 0.0);
        float bevelW = max(thumbR * 0.34, 5.0);
        float edgeT = clamp(1.0 - depth / bevelW, 0.0, 1.0);

        float sinTheta = pow(edgeT, 2.25);
        float cosTheta = sqrt(max(1.0 - sinTheta * sinTheta, 0.018));
        float snellBend = min(sinTheta / max(cosTheta, 0.18), 3.70);
        float refractDist = snellBend * thumbR * 0.24 * uLiquid;
        float2 domePull = (pThumb / max(thumbR, 1.0)) * (thumbR * 0.085 * uLiquid * (1.0 - edgeT * 0.35));
        float2 refractCoord = fragCoord - normal * refractDist + domePull;

        // Subtle optical dispersion strictly on outermost curved bevel
        float chromaMask = smoothstep(0.72, 1.0, edgeT);
        float chromaShift = refractDist * 0.024 * chromaMask;
        float sampleSoft = 0.75 + 2.2 * edgeT * edgeT;
        half3 refracted = half3(
            evalUnderScene(refractCoord + normal * chromaShift, trackR, sampleSoft).r,
            evalUnderScene(refractCoord, trackR, sampleSoft).g,
            evalUnderScene(refractCoord - normal * chromaShift, trackR, sampleSoft).b
        );

        float overTrack = 1.0 - smoothstep(-0.9, 0.9, dTrack);

        // Inner glass meniscus depth + overlap contour where lens crosses track
        float innerBevelShade = smoothstep(0.24, 0.64, edgeT) * (1.0 - smoothstep(0.75, 0.96, edgeT));
        float overlapLine = smoothstep(0.76, 0.97, edgeT) * overTrack;
        half wallDark = half((innerBevelShade * 0.065 + overlapLine * 0.28) * (uIsDark > 0.5 ? 1.15 : 1.0));
        half3 glassRgb = refracted * (half(1.0) - wallDark);

        // Soft crystal center sheen so OFF-state glass pops cleanly on Dark #1C1C1E cards
        half bodyLift = half((1.0 - smoothstep(0.0, 0.72, edgeT)) * (uIsDark > 0.5 ? 0.075 : 0.045));
        glassRgb = clamp(glassRgb + half3(bodyLift, bodyLift, bodyLift), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));

        // Grazing-angle Total Internal Reflection along the outermost curved glass wrap
        float razorRim = smoothstep(0.76, 0.98, edgeT);
        float tirWeight = razorRim * (1.0 - overTrack * 0.68);
        half3 neutralTir = uIsDark > 0.5 ? half3(0.74, 0.80, 0.88) : half3(0.62, 0.68, 0.76);
        half3 tirTone = mix(
            neutralTir,
            half3(uTrackColor.r * 0.92, uTrackColor.g * 0.98, uTrackColor.b * 0.94),
            half(uIsOn)
        );
        glassRgb = mix(glassRgb, tirTone, half(tirWeight * (uIsOn > 0.5 ? 0.68 : 0.46)));

        // Crisp 1px outer glass rim definition
        float outerEdge = smoothstep(0.91, 1.0, edgeT);
        half edgeShade = half(outerEdge * (1.0 - overTrack * 0.5) * (uIsDark > 0.5 ? 0.04 : 0.13));
        glassRgb = max(glassRgb - half3(edgeShade, edgeShade, edgeShade), half3(0.0, 0.0, 0.0));

        // Dynamic Studio Light Sweep responding to real-time slide position + drag/snap velocity
        float tiltX = clamp((uSlidePos - 0.5) * 0.45 + uVelocity * 0.28, -0.56, 0.56);
        float2 keyDir = normalize(float2(-0.34 + tiltX, -0.94));
        float2 botDir = normalize(float2(0.42 - tiltX * 0.65, 0.90));
        float2 pNorm = pThumb / max(uThumbHalf, float2(1.0, 1.0));

        // Upper curved meniscus reflection ribbon moving dynamically as user slides
        float upperArch = smoothstep(-0.08, -0.76, pNorm.y) * smoothstep(0.10, 0.64, edgeT) * (1.0 - smoothstep(0.84, 0.98, edgeT));
        float keySweep = pow(clamp(dot(normal, keyDir), 0.0, 1.0), 2.1);
        float sweepSheen = upperArch * (0.28 + 0.58 * keySweep);

        // Lower caustic bounce arc (silver-blue when OFF, luminous emerald when ON)
        float lowerArch = smoothstep(0.14, 0.78, pNorm.y) * smoothstep(0.30, 0.84, edgeT) * (1.0 - smoothstep(0.90, 0.99, edgeT));
        float botSweep = pow(clamp(dot(normal, botDir), 0.0, 1.0), 2.3);
        float lowerEnergy = lowerArch * (0.22 + 0.50 * botSweep);
        half3 bounceTint = mix(half3(0.84, 0.90, 0.98), half3(0.42, 1.00, 0.68), half(uIsOn));

        // Twin crisp Fresnel diagonal catchlights across shoulders & crest
        float ulShoulder = pow(clamp(dot(normal, normalize(float2(-0.52 + tiltX * 0.4, -0.85))), 0.0, 1.0), 3.4);
        float llShoulder = pow(clamp(dot(normal, normalize(float2(-0.48 + tiltX * 0.3, 0.88))), 0.0, 1.0), 3.6);
        float topGlint = pow(clamp(dot(normal, normalize(float2(0.10 + tiltX * 0.5, -0.99))), 0.0, 1.0), 2.6);
        float botGlint = pow(clamp(dot(normal, normalize(float2(0.18 - tiltX * 0.4, 0.98))), 0.0, 1.0), 2.8);
        float rightCrest = pow(clamp(dot(normal, normalize(float2(0.86 - tiltX * 0.25, -0.50))), 0.0, 1.0), 3.6);

        float shoulderBand = smoothstep(0.18, 0.62, edgeT) * (1.0 - smoothstep(0.78, 0.97, edgeT));
        float crispHighlight = smoothstep(0.62, 0.84, edgeT) * (1.0 - smoothstep(0.89, 0.99, edgeT));

        float specEnergy =
            shoulderBand * (ulShoulder * 0.58 + llShoulder * 0.42) +
            crispHighlight * (topGlint * 0.50 + botGlint * 0.36 + rightCrest * 0.34) +
            sweepSheen * 0.55;

        float specScale = uIsDark > 0.5 ? 0.86 : 0.96;
        half3 specColor = half3(half(specEnergy * specScale), half(specEnergy * specScale), half(specEnergy * specScale));
        half3 causticBounce = bounceTint * half(lowerEnergy * (uIsDark > 0.5 ? 0.48 : 0.40));
        glassRgb = clamp(glassRgb + specColor + causticBounce, half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));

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
 * - Zero-recomposition draw-phase animation state reads (`thumbFractionState`, `liquidMorphState`,
 *   `isOnAmountState`, `trackColorState` read strictly inside GPU draw callbacks).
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
        ?: if (dark) Color(0xFF141923) else Color(0xFFFFFFFF)

    val currentChecked by rememberUpdatedState(checked)
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var flashToken by remember { mutableIntStateOf(0) }
    var flashLiquid by remember { mutableStateOf(false) }
    var lastObservedChecked by remember { mutableStateOf(checked) }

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
    val targetIsOn = targetFraction >= 0.5f

    val thumbFractionState: State<Float> = animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (isDragging) {
            spring(dampingRatio = 0.88f, stiffness = 980f)
        } else {
            spring(dampingRatio = 0.66f, stiffness = 480f)
        },
        label = "iosSwitchThumbPos",
    )
    val liquidMorphState: State<Float> = animateFloatAsState(
        targetValue = if (isInteracting) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.60f, stiffness = 440f),
        label = "iosSwitchLiquidMorph",
    )

    // Classic crisp green active switch track
    val activeGreen = if (dark) Color(0xFF30D158) else Color(0xFF34C759)
    val offTrack = if (dark) Color(0xFF283142) else Color(0xFFD6DCE6)
    val isOnAmountState: State<Float> = animateFloatAsState(
        targetValue = if (targetIsOn) 1f else 0f,
        animationSpec = tween(170),
        label = "iosSwitchOnBlend",
    )
    val trackColorState: State<Color> = animateColorAsState(
        targetValue = if (targetIsOn) activeGreen else offTrack,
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
        val prevFrac = remember { floatArrayOf(if (checked) 1f else 0f) }
        val smoothedVel = remember { floatArrayOf(0f) }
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
                val thumbBaseW = 16.0.dp.toPx()
                val thumbMorphW = 7.0.dp.toPx()
                val thumbVelW = 2.2.dp.toPx()
                val thumbBaseH = 10.2.dp.toPx()
                val thumbMorphH = 7.3.dp.toPx()
                val restTravel = (trackHalfW - thumbBaseW - 2.0.dp.toPx()).coerceAtLeast(1f)
                val activeTravelDelta = 2.6.dp.toPx()
                onDrawBehind {
                    val thumbFraction = thumbFractionState.value
                    val liquidMorph = liquidMorphState.value
                    val isOnAmount = isOnAmountState.value
                    val trackColor = trackColorState.value
                    val deltaFrac = thumbFraction - prevFrac[0]
                    prevFrac[0] = thumbFraction
                    smoothedVel[0] = (smoothedVel[0] * 0.72f + (deltaFrac * 18f).coerceIn(-1f, 1f) * 0.28f).coerceIn(-1f, 1f)
                    val velImpulse = smoothedVel[0] * liquidMorph

                    val thumbHalfW = thumbBaseW + thumbMorphW * liquidMorph + thumbVelW * abs(velImpulse)
                    val thumbHalfH = thumbBaseH + thumbMorphH * liquidMorph
                    val activeTravel = restTravel + activeTravelDelta * liquidMorph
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
                    shader.setFloatUniform("uSlidePos", thumbFraction)
                    shader.setFloatUniform("uVelocity", velImpulse)
                    translate(left = -bx, top = -by) {
                        drawRect(brush = brush, topLeft = Offset.Zero, size = Size(totalW, totalH))
                    }
                }
            },
        )
    } else {
        // API < 33 fallback: zero-recomposition draw-phase reads
        Box(modifier = gestureModifier, contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val thumbFraction = thumbFractionState.value
                val liquidMorph = liquidMorphState.value
                val trackColor = trackColorState.value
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
                        activeGreen.copy(alpha = 0.16f * liquidMorph)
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
            Brush.verticalGradient(listOf(Color(0xFF182233).copy(alpha = 0.24f), Color(0xFF0E1420).copy(alpha = 0.30f)))
        } else {
            Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color(0xFFF2F6FC).copy(alpha = 0.14f)))
        }
        hasLiveBackdrop -> if (dark) {
            Brush.verticalGradient(listOf(Color(0xFF182233).copy(alpha = 0.70f), Color(0xFF0F1624).copy(alpha = 0.76f)))
        } else {
            Brush.verticalGradient(listOf(Color(0xFFFAFCFF).copy(alpha = 0.74f), Color(0xFFEFF4FC).copy(alpha = 0.66f)))
        }
        dark -> Brush.verticalGradient(
            listOf(Color(0xFF1C2434).copy(alpha = 0.80f), Color(0xFF121824).copy(alpha = 0.76f)),
        )
        else -> Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.90f), Color(0xFFF2F5FA).copy(alpha = 0.84f)),
        )
    }
    val orbRim = if (dark) {
        Brush.linearGradient(
            0.0f to Color(0xFFD8EBFF).copy(alpha = if (hasLiveBackdrop && !isFrostedGlass) 0.58f else 0.40f),
            0.45f to Color(0xFF4DA3FF).copy(alpha = 0.10f),
            1.0f to Color(0xFFB8DAFF).copy(alpha = if (hasLiveBackdrop && !isFrostedGlass) 0.40f else 0.24f),
        )
    } else {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = 0.99f),
            0.46f to Color(0xFF1F75FE).copy(alpha = 0.09f),
            1.0f to Color.White.copy(alpha = 0.92f),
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
    cornerRadius: Dp = 22.dp,
    insideMargin: PaddingValues = PaddingValues(0.dp),
    containerColor: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val ignoredBorder = borderColor
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(cornerRadius)
    val cardBg = containerColor ?: if (dark) Color(0xFF141923) else Color(0xFFFFFFFF)

    CompositionLocalProvider(LocalLiquidGlassSurfaceColor provides cardBg) {
        if (onClick != null) {
            Card(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(shape),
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
                    .clip(shape),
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
 * Inset Hairline Divider (HyperOS Midnight Slate precision).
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
            .height(0.65.dp)
            .background(if (dark) Color(0xFF222938) else Color(0xFFE4E8F0)),
    )
}

/**
 * MIUIX HyperOS Tinted Squircle Glyph Badge (30.dp, 10.dp corners):
 * Restores authentic MIUIX identity with soft 16% Ice-Blue / semantic tint fill and crisp glyph,
 * staying calm and refined on HyperOS Midnight Slate surfaces.
 */
@Composable
internal fun IosIconBadge(
    icon: ImageVector,
    tint: Color? = null,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val accent = tint ?: IosPalette.blue(dark)
    val isAlertRed = accent == IosPalette.nothingRed || accent == IosPalette.red(dark)
    val shape = RoundedCornerShape(10.dp)
    val bgColor = when {
        isAlertRed -> accent.copy(alpha = if (dark) 0.22f else 0.14f)
        else -> accent.copy(alpha = if (dark) 0.16f else 0.12f)
    }
    val iconColor = accent
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(shape)
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(16.dp),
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
    dimmed: Boolean = false,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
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
                tint = IosPalette.blue(dark).copy(alpha = contentAlpha),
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
