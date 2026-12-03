package io.coreflow.ui

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.coreflow.CoreFlowManager
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Apple Health / Stocks-inspired Interactive Headroom & Thermal Telemetry Chart:
 * - Smooth Monotone Cubic Bezier curves for Headroom % (crisp monochrome ink + vertical area fill)
 *   and SoC Temp °C (delicate semantic secondary curve).
 * - Hairline dashed horizontal reference grid with right-aligned Y-axis labels (100% / 50% / 0%).
 * - Live pulsing halo beacon at the newest Headroom sample (LTPO / Power-Save aware).
 * - Touch & horizontal drag scrubbing with vertical hairline crosshair, dual highlighted nodes,
 *   haptic step feedback, and a floating Liquid Glass readout pill — yielding cleanly to vertical scroll.
 */
@Composable
internal fun LiveHeadroomChartCard(
    history: List<CoreFlowManager.HistorySample>,
    trendLabel: String,
    isIndonesian: Boolean,
) {
    if (history.size < 2) return
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val haptic = LocalHapticFeedback.current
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
    val allowPulse = remember(context, isResumed) {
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

    val pulseAlpha = if (allowPulse) {
        val transition = rememberInfiniteTransition(label = "headroomLiveBeacon")
        val p by transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 0.55f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "beaconAlpha",
        )
        p
    } else {
        0.30f
    }

    var scrubIndex by remember { mutableStateOf<Int?>(null) }
    val activeIdx = scrubIndex?.coerceIn(0, history.lastIndex)
    val displaySample = if (activeIdx != null) history[activeIdx] else history.last()
    val displayHeadroomPct = (displaySample.scale.coerceIn(0f, 1f) * 100f).roundToInt()
    val displayTemp = displaySample.temp?.takeIf { it > 0f }

    val primaryInk = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val secondaryInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val thermalAccent = when {
        displayTemp != null && displayTemp >= 52f -> Color(0xFFFF3B30)
        displayTemp != null && displayTemp >= 44f -> Color(0xFFFF9F0A)
        else -> if (dark) Color(0xFF98989D) else Color(0xFF6E6E73)
    }

    val scales = remember(history) { history.map { it.scale.coerceIn(0f, 1f) } }
    val validTemps = remember(history) { history.mapNotNull { it.temp?.takeIf { t -> t > 0f } } }
    val minTemp = remember(validTemps) {
        if (validTemps.isEmpty()) 25f else (validTemps.min() - 3f).coerceAtLeast(20f)
    }
    val maxTemp = remember(validTemps) {
        if (validTemps.isEmpty()) 55f else (validTemps.max() + 3f).coerceAtLeast(minTemp + 10f)
    }

    val secondsAgo = if (activeIdx != null) (history.lastIndex - activeIdx) else 0
    val timeBadgeText = when {
        activeIdx == null -> "$trendLabel · ${history.size}s"
        secondsAgo == 0 -> if (isIndonesian) "Sekarang" else "Now"
        else -> "-${secondsAgo}s"
    }

    IosGroupedCard(
        insideMargin = PaddingValues(16.dp),
    ) {
        // Apple Health-style header: prominent live/scrubbed KPI + quiet Liquid Glass status capsule
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isIndonesian) "Headroom & Termal" else "Headroom & Thermal",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = secondaryInk,
                )
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "$displayHeadroomPct%",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.6).sp,
                        color = primaryInk,
                    )
                    if (displayTemp != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(bottom = 3.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(thermalAccent),
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f°C", displayTemp),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                                color = thermalAccent,
                            )
                        }
                    }
                }
            }

            // Floating Liquid Glass Timestamp / Scrub Readout Pill
            val pillShape = RoundedCornerShape(999.dp)
            val pillBg = if (activeIdx != null) {
                if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
            } else {
                if (dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.045f)
            }
            val pillRim = if (dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.07f)
            Box(
                modifier = Modifier
                    .clip(pillShape)
                    .background(pillBg)
                    .border(0.7.dp, pillRim, pillShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = timeBadgeText,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = if (activeIdx != null) primaryInk else secondaryInk,
                    maxLines = 1,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Interactive Cubic Bezier Chart with Y-Axis Labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(104.dp)
                    .pointerInput(history.size) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pointerId = down.id
                            val startPos = down.position
                            var scrubbing = false
                            var lastIdx = -1

                            fun indexForX(x: Float): Int {
                                val frac = (x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                return (frac * (history.size - 1)).roundToInt().coerceIn(0, history.lastIndex)
                            }

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) {
                                        break
                                    }
                                    val dx = change.position.x - startPos.x
                                    val dy = change.position.y - startPos.y
                                    if (!scrubbing) {
                                        if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                                            break
                                        }
                                        if (abs(dx) > touchSlop * 0.6f) {
                                            scrubbing = true
                                        }
                                    }
                                    if (scrubbing) {
                                        change.consume()
                                        val idx = indexForX(change.position.x)
                                        if (idx != lastIdx) {
                                            lastIdx = idx
                                            scrubIndex = idx
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }
                            } finally {
                                scrubIndex = null
                            }
                        }
                    },
            ) {
                val w = size.width
                val h = size.height
                if (w <= 4f || h <= 4f) return@Canvas

                val topPad = 8.dp.toPx()
                val bottomPad = 6.dp.toPx()
                val plotH = (h - topPad - bottomPad).coerceAtLeast(1f)

                // Hairline dashed reference grid (100%, 50%, 0%)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                val gridColor = if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.07f)
                for (level in listOf(0f, 0.5f, 1f)) {
                    val y = topPad + plotH * (1f - level)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1f,
                        pathEffect = dashEffect,
                    )
                }

                val count = scales.size
                val stepX = w / (count - 1).coerceAtLeast(1).toFloat()

                // 1. Secondary Smooth SoC Thermal Curve (subtle hairline dashed/thin curve)
                val tempPts = buildList {
                    history.forEachIndexed { idx, sample ->
                        val t = sample.temp?.takeIf { it > 0f }
                        if (t != null) {
                            val norm = ((t - minTemp) / (maxTemp - minTemp)).coerceIn(0f, 1f)
                            add(Offset(idx * stepX, topPad + plotH * (1f - norm)))
                        }
                    }
                }
                if (tempPts.size >= 2) {
                    val tempPath = buildSmoothCubicPath(tempPts)
                    drawPath(
                        path = tempPath,
                        color = thermalAccent.copy(alpha = if (dark) 0.52f else 0.58f),
                        style = Stroke(
                            width = 1.6.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                // 2. Primary Smooth Headroom Curve + Soft Monochrome Area Gradient Fill
                val headroomPts = List(count) { idx ->
                    Offset(idx * stepX, topPad + plotH * (1f - scales[idx]))
                }
                val linePath = buildSmoothCubicPath(headroomPts)
                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(headroomPts.last().x, topPad + plotH)
                    lineTo(headroomPts.first().x, topPad + plotH)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        0.0f to primaryInk.copy(alpha = if (dark) 0.22f else 0.14f),
                        0.85f to primaryInk.copy(alpha = if (dark) 0.03f else 0.02f),
                        1.0f to Color.Transparent,
                        startY = topPad,
                        endY = topPad + plotH,
                    ),
                )
                drawPath(
                    path = linePath,
                    color = primaryInk,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // 3. Interactive Scrubber Crosshair OR Live Pulsing Endpoint Beacon
                if (activeIdx != null) {
                    val pt = headroomPts[activeIdx]
                    drawLine(
                        color = primaryInk.copy(alpha = 0.28f),
                        start = Offset(pt.x, topPad - 2.dp.toPx()),
                        end = Offset(pt.x, topPad + plotH),
                        strokeWidth = 1.2.dp.toPx(),
                    )
                    // Highlighted thermal node if available at scrubbed index
                    history[activeIdx].temp?.takeIf { it > 0f }?.let { t ->
                        val normT = ((t - minTemp) / (maxTemp - minTemp)).coerceIn(0f, 1f)
                        val tPt = Offset(pt.x, topPad + plotH * (1f - normT))
                        drawCircle(color = thermalAccent, radius = 3.5.dp.toPx(), center = tPt)
                    }
                    // Highlighted Headroom node (outer ring + crisp center)
                    drawCircle(color = primaryInk.copy(alpha = 0.20f), radius = 8.dp.toPx(), center = pt)
                    drawCircle(color = primaryInk, radius = 4.2.dp.toPx(), center = pt)
                    drawCircle(color = if (dark) Color(0xFF1C1C1E) else Color.White, radius = 1.8.dp.toPx(), center = pt)
                } else {
                    val lastPt = headroomPts.last()
                    drawCircle(
                        color = primaryInk.copy(alpha = pulseAlpha * 0.45f),
                        radius = 8.5.dp.toPx(),
                        center = lastPt,
                    )
                    drawCircle(
                        color = primaryInk,
                        radius = 3.6.dp.toPx(),
                        center = lastPt,
                    )
                }
            }

            // Right-aligned crisp Apple Health Y-axis labels
            Column(
                modifier = Modifier
                    .height(104.dp)
                    .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = "100%",
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = secondaryInk.copy(alpha = 0.72f),
                )
                Text(
                    text = "50%",
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = secondaryInk.copy(alpha = 0.72f),
                )
                Text(
                    text = "0%",
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = secondaryInk.copy(alpha = 0.72f),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChartLegendItem(color = primaryInk, label = "Headroom")
                ChartLegendItem(color = thermalAccent, label = "SoC °C")
            }
            Text(
                text = if (isIndonesian) "Geser grafik untuk inspeksi" else "Drag chart to inspect",
                fontSize = 10.sp,
                color = secondaryInk.copy(alpha = 0.72f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ChartLegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/**
 * Builds a smooth Catmull-Rom / monotone-clamped Cubic Bezier curve through [points]
 * so telemetry charts never overshoot above 100% or below 0%.
 */
private fun buildSmoothCubicPath(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points[0].x, points[0].y)
    if (points.size == 1) return path
    if (points.size == 2) {
        path.lineTo(points[1].x, points[1].y)
        return path
    }
    for (i in 0 until points.lastIndex) {
        val p0 = points[(i - 1).coerceAtLeast(0)]
        val p1 = points[i]
        val p2 = points[i + 1]
        val p3 = points[(i + 2).coerceAtMost(points.lastIndex)]

        val minY = minOf(p1.y, p2.y)
        val maxY = maxOf(p1.y, p2.y)

        val cp1x = p1.x + (p2.x - p0.x) / 6f
        val cp1y = (p1.y + (p2.y - p0.y) / 6f).coerceIn(minY, maxY)
        val cp2x = p2.x - (p3.x - p1.x) / 6f
        val cp2y = (p2.y - (p3.y - p1.y) / 6f).coerceIn(minY, maxY)

        path.cubicTo(cp1x, cp1y, cp2x, cp2y, p2.x, p2.y)
    }
    return path
}
