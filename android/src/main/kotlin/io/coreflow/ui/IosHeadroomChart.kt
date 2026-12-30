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
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.coreflow.CoreFlowManager
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Native HyperOS 4 interactive headroom & thermal telemetry chart.
 * Uses MIUIX primary blue for headroom and restrained neutral/warm styling for SoC temperature,
 * with zero per-frame allocations in drawWithCache.
 */
@Composable
internal fun LiveHeadroomChartCard(
    history: List<CoreFlowManager.HistorySample>,
    trendLabel: String,
    isIndonesian: Boolean,
    batteryTempCelsius: Float? = null,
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

    val pulseAlphaState: State<Float>? = if (allowPulse) {
        val transition = rememberInfiniteTransition(label = "headroomLiveBeacon")
        transition.animateFloat(
            initialValue = 0.20f,
            targetValue = 0.48f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "beaconAlpha",
        )
    } else {
        null
    }

    var scrubIndex by remember { mutableStateOf<Int?>(null) }
    val activeIdx = scrubIndex?.coerceIn(0, history.lastIndex)
    val displaySample = if (activeIdx != null) history[activeIdx] else history.last()
    val displayHeadroomPct = (displaySample.scale.coerceIn(0f, 1f) * 100f).roundToInt()
    val displayTemp = displaySample.temp?.takeIf { it > 0f }

    val primaryInk = MiuixTheme.colorScheme.primary
    val onSurface = MiuixTheme.colorScheme.onSurface
    val secondaryInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val thermalAccent = when {
        displayTemp != null && displayTemp >= 48f -> IosPalette.red(dark)
        displayTemp != null && displayTemp >= 42f -> IosPalette.orange(dark)
        else -> onSurface.copy(alpha = 0.55f)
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
    val timeLabel = when {
        activeIdx == null -> "$trendLabel · ${history.size}s"
        secondsAgo == 0 -> if (isIndonesian) "Sekarang" else "Now"
        else -> "-${secondsAgo}s"
    }
    val validBattTemp = batteryTempCelsius?.takeIf { it > 0f }
    val pillBg = onSurface.copy(alpha = if (dark) 0.065f else 0.045f)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        cornerRadius = 20.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isIndonesian) "Suhu Langsung" else "Live Temperature",
                    style = MiuixTheme.textStyles.footnote1,
                    color = secondaryInk,
                    maxLines = 1,
                )
                Spacer(Modifier.height(1.dp))
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = displayTemp?.let { String.format(Locale.US, "%.1f°C", it) } ?: "$displayHeadroomPct%",
                        style = MiuixTheme.textStyles.title2,
                        fontWeight = FontWeight.Bold,
                        color = if (displayTemp != null && displayTemp >= 42f) thermalAccent else onSurface,
                    )
                    Text(
                        text = if (activeIdx != null) "$displayHeadroomPct% · $timeLabel" else timeLabel,
                        style = MiuixTheme.textStyles.footnote1,
                        color = if (activeIdx != null) primaryInk else secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }
            if (validBattTemp != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = String.format(Locale.US, "Batt %.1f°C", validBattTemp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = secondaryInk,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(96.dp)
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
                                    if (!change.pressed) break
                                    val dx = change.position.x - startPos.x
                                    val dy = change.position.y - startPos.y
                                    if (!scrubbing) {
                                        if (abs(dy) > touchSlop && abs(dy) > abs(dx)) break
                                        if (abs(dx) > touchSlop * 0.6f) scrubbing = true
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
                    }
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        if (w <= 4f || h <= 4f) {
                            onDrawBehind {}
                        } else {
                            val topPad = 8.dp.toPx()
                            val bottomPad = 6.dp.toPx()
                            val plotH = (h - topPad - bottomPad).coerceAtLeast(1f)
                            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                            val gridColor = onSurface.copy(alpha = if (dark) 0.08f else 0.06f)
                            val gridYs = floatArrayOf(topPad + plotH, topPad + plotH * 0.5f, topPad)

                            val count = scales.size
                            val stepX = w / (count - 1).coerceAtLeast(1).toFloat()

                            val tempPts = buildList {
                                history.forEachIndexed { idx, sample ->
                                    val t = sample.temp?.takeIf { it > 0f }
                                    if (t != null) {
                                        val norm = ((t - minTemp) / (maxTemp - minTemp)).coerceIn(0f, 1f)
                                        add(Offset(idx * stepX, topPad + plotH * (1f - norm)))
                                    }
                                }
                            }
                            val tempPath = if (tempPts.size >= 2) buildSmoothCubicPath(tempPts) else null
                            val tempStroke = Stroke(
                                width = 1.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            )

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
                            val fillBrush = Brush.verticalGradient(
                                0.0f to primaryInk.copy(alpha = if (dark) 0.18f else 0.12f),
                                0.85f to primaryInk.copy(alpha = 0.02f),
                                1.0f to Color.Transparent,
                                startY = topPad,
                                endY = topPad + plotH,
                            )
                            val lineStroke = Stroke(
                                width = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            )

                            val scrubPt = activeIdx?.let { headroomPts[it] }
                            val scrubTempPt = activeIdx?.let { idx ->
                                history[idx].temp?.takeIf { it > 0f }?.let { t ->
                                    val normT = ((t - minTemp) / (maxTemp - minTemp)).coerceIn(0f, 1f)
                                    Offset(scrubPt!!.x, topPad + plotH * (1f - normT))
                                }
                            }
                            val lastPt = headroomPts.last()
                            val nodeBg = if (dark) Color(0xFF1F1F1F) else Color.White

                            onDrawBehind {
                                for (y in gridYs) {
                                    drawLine(
                                        color = gridColor,
                                        start = Offset(0f, y),
                                        end = Offset(w, y),
                                        strokeWidth = 1f,
                                        pathEffect = dashEffect,
                                    )
                                }

                                if (tempPath != null) {
                                    drawPath(
                                        path = tempPath,
                                        color = thermalAccent.copy(alpha = if (dark) 0.48f else 0.55f),
                                        style = tempStroke,
                                    )
                                }

                                drawPath(path = fillPath, brush = fillBrush)
                                drawPath(path = linePath, color = primaryInk, style = lineStroke)

                                if (scrubPt != null) {
                                    drawLine(
                                        color = primaryInk.copy(alpha = 0.28f),
                                        start = Offset(scrubPt.x, topPad - 2.dp.toPx()),
                                        end = Offset(scrubPt.x, topPad + plotH),
                                        strokeWidth = 1.dp.toPx(),
                                    )
                                    if (scrubTempPt != null) {
                                        drawCircle(color = thermalAccent, radius = 3.dp.toPx(), center = scrubTempPt)
                                    }
                                    drawCircle(color = primaryInk.copy(alpha = 0.20f), radius = 7.dp.toPx(), center = scrubPt)
                                    drawCircle(color = primaryInk, radius = 3.8.dp.toPx(), center = scrubPt)
                                    drawCircle(color = nodeBg, radius = 1.6.dp.toPx(), center = scrubPt)
                                } else {
                                    val pulseAlpha = pulseAlphaState?.value ?: 0.28f
                                    drawCircle(
                                        color = primaryInk.copy(alpha = pulseAlpha * 0.40f),
                                        radius = 7.5.dp.toPx(),
                                        center = lastPt,
                                    )
                                    drawCircle(
                                        color = primaryInk,
                                        radius = 3.2.dp.toPx(),
                                        center = lastPt,
                                    )
                                }
                            }
                        }
                    },
            )

            Column(
                modifier = Modifier
                    .height(96.dp)
                    .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = "100%",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = secondaryInk.copy(alpha = 0.7f),
                )
                Text(
                    text = "50%",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = secondaryInk.copy(alpha = 0.7f),
                )
                Text(
                    text = "0%",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = secondaryInk.copy(alpha = 0.7f),
                )
            }
        }

        Spacer(Modifier.height(10.dp))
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
                text = if (isIndonesian) "Geser untuk inspeksi" else "Drag to inspect",
                style = MiuixTheme.textStyles.footnote1,
                color = secondaryInk,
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
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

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
