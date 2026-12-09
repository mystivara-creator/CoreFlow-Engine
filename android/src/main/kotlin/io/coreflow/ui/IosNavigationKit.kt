package io.coreflow.ui

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/* ============================================================================
 * CoreFlow iOS 26 Native Motion, Navigation & Monochrome Control Primitives
 *
 * - IosPushPopEasing: authentic Apple UINavigationController Bezier curve
 * - iosParallaxRouteTransition: push/pop parallax slide with dimming & z-layering
 * - IosInteractiveBackContainer: left-edge interactive swipe-back with spring snap
 * - IosPrimaryButton / IosSecondaryButton: monochrome iOS 26 tactile pill buttons
 * - IosActivityIndicator: authentic 12-spoke Apple spinner (LTPO/Power-Save safe)
 * ============================================================================ */

internal val IosPushPopEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

/**
 * Authentic iOS UINavigationController push/pop parallax transition:
 * - Push: incoming screen slides cleanly from 100% -> 0% on top while outgoing parallax-shifts -28% with gentle dim.
 * - Pop: outgoing top screen slides smoothly 0% -> 100% revealing the underlying screen gliding -28% -> 0%.
 */
internal fun iosParallaxRouteTransition(isForward: Boolean): ContentTransform {
    return if (isForward) {
        (slideInHorizontally(
            animationSpec = tween(durationMillis = 360, easing = IosPushPopEasing),
            initialOffsetX = { it },
        ) + fadeIn(tween(120)) togetherWith slideOutHorizontally(
            animationSpec = tween(durationMillis = 360, easing = IosPushPopEasing),
            targetOffsetX = { -(it * 0.28f).toInt() },
        ) + fadeOut(tween(340, easing = IosPushPopEasing), targetAlpha = 0.84f)).apply {
            targetContentZIndex = 1f
        }
    } else {
        (slideInHorizontally(
            animationSpec = tween(durationMillis = 340, easing = IosPushPopEasing),
            initialOffsetX = { -(it * 0.28f).toInt() },
        ) + fadeIn(tween(320, easing = IosPushPopEasing), initialAlpha = 0.84f) togetherWith slideOutHorizontally(
            animationSpec = tween(durationMillis = 340, easing = IosPushPopEasing),
            targetOffsetX = { it },
        )).apply {
            targetContentZIndex = 0f
        }
    }
}

/**
 * Authentic iOS interactive left-edge swipe-back wrapper for pushed sub-pages.
 * Swipe from the leading 30.dp edge to interactively drag the page with a subtle left shadow;
 * releasing past 32% width completes the pop with haptic feedback, otherwise snaps back smoothly.
 */
@Composable
internal fun IosInteractiveBackContainer(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    edgeWidth: Dp = 30.dp,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnBack by rememberUpdatedState(onBack)
    val edgePx = with(density) { edgeWidth.toPx() }
    val dragOffsetX = remember { Animatable(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(edgePx) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.position.x > edgePx) return@awaitEachGesture
                    val pointerId = down.id
                    val startPos = down.position
                    var dragging = false
                    var lastX = startPos.x
                    var velocityDx = 0f
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                if (dragging) {
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val shouldPop = dragOffsetX.value > w * 0.30f || velocityDx > 24f
                                    if (shouldPop) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch {
                                            dragOffsetX.animateTo(
                                                targetValue = w,
                                                animationSpec = tween(190, easing = IosPushPopEasing),
                                            )
                                            currentOnBack()
                                        }
                                    } else {
                                        scope.launch {
                                            dragOffsetX.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(dampingRatio = 0.82f, stiffness = 540f),
                                            )
                                        }
                                    }
                                }
                                break
                            }
                            val totalDx = change.position.x - startPos.x
                            val totalDy = change.position.y - startPos.y
                            if (!dragging) {
                                if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                    break
                                }
                                if (totalDx > touchSlop && totalDx > abs(totalDy)) {
                                    dragging = true
                                }
                            }
                            if (dragging) {
                                change.consume()
                                velocityDx = change.position.x - lastX
                                lastX = change.position.x
                                val clamped = totalDx.coerceIn(0f, size.width.toFloat())
                                scope.launch { dragOffsetX.snapTo(clamped) }
                            }
                        }
                    } catch (_: Throwable) {
                        if (dragOffsetX.value > 0f) {
                            scope.launch {
                                dragOffsetX.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 560f))
                            }
                        }
                    }
                }
            }
            .graphicsLayer {
                translationX = dragOffsetX.value
            }
            .drawWithContent {
                drawContent()
                val dx = dragOffsetX.value
                if (dx > 1f) {
                    val shadowW = 18.dp.toPx()
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f)),
                            startX = -shadowW,
                            endX = 0f,
                        ),
                        topLeft = Offset(-shadowW, 0f),
                        size = androidx.compose.ui.geometry.Size(shadowW, size.height),
                    )
                }
            },
    ) {
        content()
    }
}

/**
 * Pure monochrome iOS 26 high-contrast pill primary button (Obsidian in Light Mode, Alabaster in Dark Mode).
 */
@Composable
internal fun IosPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 46.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp),
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
        label = "iosPrimaryBtnScale",
    )
    val shape = RoundedCornerShape(999.dp)
    val bgColor = if (enabled) {
        IosPalette.blue(dark)
    } else {
        if (dark) Color(0xFF242424) else Color(0xFFE0E0E0)
    }
    val fgColor = if (enabled) {
        if (dark) Color(0xFF0A0A0A) else Color.White
    } else {
        if (dark) Color(0xFF8E8E93) else Color(0xFF7A7A7A)
    }

    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgColor)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.15).sp,
            color = fgColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Pure monochrome iOS 26 translucent glass secondary pill button.
 */
@Composable
internal fun IosSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 46.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
        label = "iosSecondaryBtnScale",
    )
    val shape = RoundedCornerShape(999.dp)
    val bgColor = if (dark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.065f)
    val fgColor = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val rimBrush = if (dark) {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.24f),
            0.5f to Color.White.copy(alpha = 0.05f),
            1f to Color.White.copy(alpha = 0.14f),
        )
    } else {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.92f),
            0.5f to Color.Black.copy(alpha = 0.06f),
            1f to Color.White.copy(alpha = 0.76f),
        )
    }

    Box(
        modifier = modifier
            .height(height)
            .alpha(if (enabled) 1f else 0.42f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgColor)
            .border(0.8.dp, rimBrush, shape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.15).sp,
            color = fgColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Authentic Apple UIActivityIndicatorView (12-spoke monochrome radial spinner).
 * Automatically freezes cleanly when Power Saver or Animator Scale = 0 is active.
 */
@Composable
internal fun IosActivityIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tint: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val allowMotion = remember(context, isResumed) {
        if (!isResumed) {
            false
        } else {
            val powerSave = runCatching {
                (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
            }.getOrDefault(false)
            val animScale = runCatching {
                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            }.getOrDefault(1f)
            !powerSave && animScale > 0f
        }
    }

    val stepState: State<Float>? = if (allowMotion) {
        val transition = rememberInfiniteTransition(label = "iosActivitySpinner")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 12f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 960, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "iosSpinnerStep",
        )
    } else {
        null
    }

    Canvas(modifier = modifier.size(size)) {
        val phase = (stepState?.value?.toInt() ?: 0) % 12
        val spokes = 12
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val outerR = this.size.minDimension * 0.46f
        val innerR = this.size.minDimension * 0.24f
        val strokeW = (this.size.minDimension * 0.095f).coerceAtLeast(1.6f)

        for (i in 0 until spokes) {
            val angleRad = (i * (360.0 / spokes) - 90.0) * (PI / 180.0)
            val distFromHead = (phase - i + spokes) % spokes
            val alpha = (1.0f - (distFromHead / spokes.toFloat()) * 0.80f).coerceIn(0.18f, 1.0f)
            val cosA = cos(angleRad).toFloat()
            val sinA = sin(angleRad).toFloat()
            drawLine(
                color = tint.copy(alpha = alpha),
                start = Offset(cx + cosA * innerR, cy + sinA * innerR),
                end = Offset(cx + cosA * outerR, cy + sinA * outerR),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
        }
    }
}
