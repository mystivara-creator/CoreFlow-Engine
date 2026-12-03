package io.coreflow.ui

import android.content.Context
import android.graphics.RuntimeShader
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowUpdateChecker
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Pause
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale
import kotlin.math.PI

@Composable
fun HomeTab(
    strings: AppStrings,
    hasRoot: Boolean?,
    status: CoreFlowManager.DaemonStatus?,
    lastError: String?,
    busy: Boolean,
    isRefreshing: Boolean,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    onTogglePause: (Boolean) -> Unit,
    onToggleBypass: (Boolean) -> Unit,
    onStartDaemon: () -> Unit,
    onOpenDialogue: (String?) -> Unit = {},
    updateReport: CoreFlowUpdateChecker.UpdateCheckReport? = null,
    onOpenUpdateCenter: () -> Unit = {},
    proMode: Boolean = false,
    onOpenStudio: () -> Unit = {},
    onToggleProMode: (Boolean) -> Unit = {},
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val pullState = rememberPullToRefreshState()

    PullToRefresh(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        pullToRefreshState = pullState,
        topAppBarScrollBehavior = scrollBehavior,
        contentPadding = PaddingValues(top = contentPadding.calculateTopPadding()),
        refreshTexts = strings.pullToRefreshTexts,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical()
                .scrollEndHaptic()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hasRoot == false || lastError != null) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(16.dp),
                        pressFeedbackType = PressFeedbackType.Sink,
                        onClick = onRefresh,
                    ) {
                        Text(
                            text = if (hasRoot == false) "Root Permission Needed" else "Daemon Connection Notice",
                            style = MiuixTheme.textStyles.headline1,
                            color = Color(0xFFEF4444),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = lastError ?: "Grant root access to CoreFlow Companion in Magisk, KernelSU, or APatch.",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            if (updateReport != null &&
                (updateReport.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE ||
                    updateReport.state == CoreFlowUpdateChecker.UpdateState.PENDING_PUBLIC_RELEASE)
            ) {
                item {
                    val accent = if (updateReport.pendingPublicRelease) Color(0xFFF59E0B) else Color(0xFF38BDF8)
                    val titleText = if (updateReport.pendingPublicRelease) {
                        "${strings.updatePendingRelease} · v${updateReport.latestVersion}"
                    } else {
                        "${strings.updateAvailable} · v${updateReport.latestVersion}"
                    }
                    val detailText = buildString {
                        val parts = mutableListOf<String>()
                        if (updateReport.moduleUpdateAvailable) parts.add(strings.updateModuleLabel)
                        if (updateReport.appUpdateAvailable) parts.add(strings.updateAppLabel)
                        append(parts.joinToString(" + "))
                        append(
                            if (strings.isIndonesian) {
                                " · Ketuk untuk membuka Pusat Pembaruan"
                            } else {
                                " · Tap to open Update Center"
                            },
                        )
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(14.dp),
                        pressFeedbackType = PressFeedbackType.Sink,
                        onClick = onOpenUpdateCenter,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(accent),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = titleText,
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                )
                                Text(
                                    text = detailText,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
            }

            if (!proMode) {
                // Simple Mode (Default): HyperOS 4 Glass + Living Core Orb + 2x2 Bento Ringkas
                item {
                    val haptic = LocalHapticFeedback.current
                    val isRunning = status?.isRunning == true
                    val isPaused = status?.inspectionMode == true
                    val isThermalGuard = status?.thermalGuardActive == true
                    val isGaming = isRunning && !isPaused && status?.mode.equals("GAMING", ignoreCase = true)

                    val orbPrimary = when {
                        !isRunning -> Color(0xFFEF4444)
                        isPaused -> Color(0xFFF59E0B)
                        isThermalGuard -> Color(0xFFF97316)
                        isGaming -> Color(0xFF6366F1)
                        else -> Color(0xFF10B981)
                    }
                    val orbSecondary = when {
                        !isRunning -> Color(0xFFF97316)
                        isPaused -> Color(0xFFFBBF24)
                        isThermalGuard -> Color(0xFFF59E0B)
                        isGaming -> Color(0xFFA855F7)
                        else -> Color(0xFF06B6D4)
                    }
                    val orbSpeed = when {
                        !isRunning -> 0.35f
                        isPaused -> 0.45f
                        isGaming -> 1.15f
                        isThermalGuard -> 0.85f
                        else -> 0.72f
                    }
                    val heroSurfaceTint = if (dark) {
                        orbPrimary.copy(alpha = 0.08f)
                    } else {
                        orbPrimary.copy(alpha = 0.05f)
                    }
                    val heroBorderColor = orbPrimary.copy(alpha = if (dark) 0.28f else 0.20f)

                    val simpleTitle = when {
                        status == null -> if (strings.isIndonesian) "Menghubungkan..." else "Connecting..."
                        !isRunning -> if (strings.isIndonesian) "CoreFlow Berhenti" else "CoreFlow Stopped"
                        isPaused -> if (strings.isIndonesian) "Dijeda · Mode Bawaan" else "Paused · Stock Mode"
                        isThermalGuard -> if (strings.isIndonesian) "Menjaga Suhu Tetap Adem" else "Protecting Temperature"
                        isGaming -> if (strings.isIndonesian) "Mode Gaming Aktif" else "Gaming Mode Active"
                        else -> if (strings.isIndonesian) "Optimal · Adem & Mulus" else "Optimal · Cool & Smooth"
                    }
                    val simpleSub = when {
                        !isRunning -> if (strings.isIndonesian) {
                            "CoreFlow sedang nonaktif. Ketuk bola untuk menyalakan kembali."
                        } else {
                            "CoreFlow is inactive. Tap the orb to start it again."
                        }
                        isPaused -> if (strings.isIndonesian) {
                            "Perangkat berjalan dalam mode standar pabrik. Ketuk bola untuk melanjutkan."
                        } else {
                            "Running in stock factory mode. Tap the orb to resume."
                        }
                        isThermalGuard -> if (strings.isIndonesian) {
                            "CoreFlow menurunkan beban panas secara halus agar HP tetap nyaman."
                        } else {
                            "CoreFlow gently eases thermal load to keep your phone comfortable."
                        }
                        isGaming -> if (strings.isIndonesian) {
                            "Fokus stabilitas frame dan sentuhan responsif tanpa bikin cepat panas."
                        } else {
                            "Focused on steady frame pacing and crisp touch without overheating."
                        }
                        else -> if (strings.isIndonesian) {
                            "Bekerja otomatis di latar belakang — kamu tidak perlu mengatur apa pun."
                        } else {
                            "Working automatically in the background — no manual tuning needed."
                        }
                    }
                    val tapHint = when {
                        !isRunning -> if (strings.isIndonesian) "Ketuk bola untuk mengaktifkan →" else "Tap orb to activate →"
                        isPaused -> if (strings.isIndonesian) "Ketuk bola untuk melanjutkan →" else "Tap orb to resume →"
                        else -> if (strings.isIndonesian) "Ketuk bola untuk CoreFlow Studio →" else "Tap orb for CoreFlow Studio →"
                    }

                    val onOrbTap: () -> Unit = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        when {
                            !isRunning && !busy -> onStartDaemon()
                            isPaused && !busy -> onTogglePause(false)
                            else -> onOpenStudio()
                        }
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, heroBorderColor, RoundedCornerShape(22.dp)),
                        insideMargin = PaddingValues(0.dp),
                        pressFeedbackType = PressFeedbackType.None,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            heroSurfaceTint,
                                            Color.Transparent,
                                        ),
                                    ),
                                )
                                .padding(horizontal = 20.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CoreFlowLivingOrb(
                                primaryColor = orbPrimary,
                                secondaryColor = orbSecondary,
                                speedMultiplier = orbSpeed,
                                isActive = isRunning && !isPaused,
                                dark = dark,
                                onClick = onOrbTap,
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = simpleTitle,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = simpleSub,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(12.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(orbPrimary.copy(alpha = if (dark) 0.16f else 0.11f))
                                    .border(0.75.dp, orbPrimary.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
                                    .clickable(onClick = onOrbTap)
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = tapHint,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = orbPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // 2x2 Bento Ringkas: Suhu, Kelancaran, Daya, CoreFlow Studio
                item {
                    val socC = status?.socTempCelsius?.takeIf { it > 0f }
                    val tempValue = if (socC != null) String.format(Locale.US, "%.0f°C", socC) else "--"
                    val tempStatus = when {
                        socC == null -> if (strings.isIndonesian) "Memantau" else "Reading"
                        socC < 41f -> if (strings.isIndonesian) "Adem" else "Cool"
                        socC < 46f -> if (strings.isIndonesian) "Hangat" else "Warm"
                        else -> if (strings.isIndonesian) "Panas" else "Hot"
                    }
                    val tempAccent = when {
                        socC == null || socC < 41f -> Color(0xFF10B981)
                        socC < 46f -> Color(0xFFF59E0B)
                        else -> Color(0xFFEF4444)
                    }

                    val refreshHz = status?.hardware?.refreshHz ?: 60
                    val smoothValue = "$refreshHz Hz"
                    val isGamingNow = status?.mode.equals("GAMING", ignoreCase = true)
                    val smoothStatus = when {
                        isGamingNow -> if (strings.isIndonesian) "Mode Gaming" else "Gaming Mode"
                        refreshHz >= 90 -> if (strings.isIndonesian) "Sangat Mulus" else "Ultra Smooth"
                        else -> if (strings.isIndonesian) "Mulus" else "Smooth"
                    }
                    val smoothAccent = if (isGamingNow) Color(0xFF6366F1) else Color(0xFF38BDF8)

                    val pwrW = status?.batteryPower?.powerMw?.takeIf { it > 0f }?.div(1000f)
                    val powerValue = if (pwrW != null) String.format(Locale.US, "%.1f W", pwrW) else "--"
                    val powerStatus = when {
                        pwrW == null -> if (strings.isIndonesian) "Efisien" else "Efficient"
                        pwrW < 2.2f -> if (strings.isIndonesian) "Hemat" else "Low Draw"
                        pwrW < 4.0f -> if (strings.isIndonesian) "Normal" else "Balanced"
                        else -> if (strings.isIndonesian) "Tinggi" else "High Draw"
                    }
                    val powerAccent = Color(0xFF8B5CF6)

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BentoMetricTile(
                                title = if (strings.isIndonesian) "Suhu" else "Temperature",
                                value = tempValue,
                                subtitle = tempStatus,
                                accent = tempAccent,
                                dark = dark,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            BentoMetricTile(
                                title = if (strings.isIndonesian) "Kelancaran" else "Smoothness",
                                value = smoothValue,
                                subtitle = smoothStatus,
                                accent = smoothAccent,
                                dark = dark,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BentoMetricTile(
                                title = if (strings.isIndonesian) "Daya" else "Power",
                                value = powerValue,
                                subtitle = powerStatus,
                                accent = powerAccent,
                                dark = dark,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            BentoMetricTile(
                                title = "CoreFlow Studio",
                                value = if (strings.isIndonesian) "Panduan" else "Guide",
                                subtitle = if (strings.isIndonesian) "1 Menit · Buka →" else "1-Min · Open →",
                                accent = MiuixTheme.colorScheme.primary,
                                dark = dark,
                                emphasized = true,
                                onClick = onOpenStudio,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                }

                // Subtle single-line footer to switch to Pro Mode
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        pressFeedbackType = PressFeedbackType.Sink,
                        onClick = { onToggleProMode(true) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (strings.isIndonesian) {
                                    "Ingin metrik kernel lengkap?"
                                } else {
                                    "Want full kernel telemetry?"
                                },
                                fontSize = 12.5.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = if (strings.isIndonesian) "Mode Pro →" else "Pro Mode →",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else {
            // Pro Mode: Full Technical Dashboard
            item {
                val isRunning = status?.isRunning == true
                val isPaused = status?.inspectionMode == true
                val isThermalGuard = status?.thermalGuardActive == true
                val isBootSettle = status?.bootSettleActive == true ||
                    status?.mode.equals("BOOT_SETTLE", ignoreCase = true)
                val isSoftRamp = isRunning && !isBootSettle && (status?.bootRampProgress ?: 1f) < 0.99f
                val dotColor = when {
                    !isRunning -> Color(0xFFEF4444)
                    isPaused -> Color(0xFFF59E0B)
                    isThermalGuard -> Color(0xFFF97316)
                    isBootSettle -> Color(0xFF38BDF8)
                    status?.lowBatteryEco == true -> Color(0xFF10B981)
                    else -> Color(0xFF22C55E)
                }
                val heroBgColor = when {
                    !isRunning -> if (dark) Color(0xFF331B1E) else Color(0xFFFDECEC)
                    isPaused -> if (dark) Color(0xFF332917) else Color(0xFFFEF6E4)
                    isThermalGuard -> if (dark) Color(0xFF382316) else Color(0xFFFFF1E6)
                    isBootSettle -> if (dark) Color(0xFF152A38) else Color(0xFFE6F4FE)
                    else -> if (dark) Color(0xFF1E3628) else Color(0xFFE7F6ED)
                }
                val headline = when {
                    status == null -> if (strings.isIndonesian) "Menghubungkan..." else "Connecting..."
                    !isRunning -> if (strings.isIndonesian) "Engine Berhenti" else "Engine Stopped"
                    isPaused -> if (strings.isIndonesian) "Dijeda · Mode OEM" else "Paused · OEM Mode"
                    isThermalGuard -> strings.humanizeMode("THERMAL_GUARD")
                    isBootSettle -> {
                        val sec = status.bootSettleDurationSec.toInt().coerceAtLeast(0)
                        "${strings.humanizeMode("BOOT_SETTLE")} · ${sec}s"
                    }
                    isSoftRamp -> {
                        val pct = ((status.bootRampProgress * 100f).toInt()).coerceIn(0, 100)
                        "${if (strings.isIndonesian) "Otonom" else "Autonomous"} · Ramp ${pct}%"
                    }
                    else -> status.autonomousRegimeLabel(strings.isIndonesian)
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(color = heroBgColor),
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // Subtle HyperOS Watermark Emblem (KernelSU style)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(54.dp)
                                .clip(CircleShape)
                                .border(2.5.dp, dotColor.copy(alpha = 0.30f), CircleShape)
                                .background(dotColor.copy(alpha = 0.08f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPaused) MiuixIcons.Pause else MiuixIcons.Ok,
                                contentDescription = null,
                                tint = dotColor.copy(alpha = 0.55f),
                                modifier = Modifier.size(28.dp),
                            )
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 62.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(dotColor),
                                )
                                Text(
                                    text = headline,
                                    style = MiuixTheme.textStyles.headline1,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = status?.foregroundPackage?.takeIf { it.isNotBlank() }?.let { "Foreground: $it" }
                                    ?: status?.hardware?.socModel
                                    ?: "Waiting for CoreFlow v6 telemetry",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(end = 62.dp),
                            )

                            // Compact Live Badges: Refresh Hz + Co-Pilot Knobs + Pillars
                            Spacer(Modifier.height(10.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val hz = status?.hardware?.refreshHz ?: 60
                                HeroStatusBadge(
                                    text = "$hz Hz",
                                    accent = Color(0xFF38BDF8),
                                )
                                val discovered = status?.semanticKnobsDiscovered ?: 0
                                val activeKnobs = status?.semanticKnobsActive ?: 0
                                HeroStatusBadge(
                                    text = if (activeKnobs > 0) {
                                        "Co-Pilot $activeKnobs/$discovered"
                                    } else if (discovered > 0) {
                                        "${strings.copilotStandby} ($discovered)"
                                    } else {
                                        strings.copilotStandby
                                    },
                                    accent = if (activeKnobs > 0) Color(0xFF22C55E) else Color(0xFFA78BFA),
                                )
                                HeroStatusBadge(
                                    text = status?.let { "${it.activePillars}/4 Pillars" } ?: "--/4",
                                    accent = dotColor,
                                )
                            }
                        }
                    }

                    // Uniform 4-Metric Row
                    Spacer(Modifier.height(14.dp))
                    val tempColor = when {
                        (status?.socTempCelsius ?: 0f) >= 55f -> Color(0xFFEF4444)
                        (status?.socTempCelsius ?: 0f) >= 46f -> Color(0xFFF59E0B)
                        else -> Color(0xFF22C55E)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = "SoC Temp",
                            value = status?.socTempCelsius?.takeIf { it >= 0f }
                                ?.let { String.format(Locale.US, "%.1f°C", it) } ?: "--",
                            accent = tempColor,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Render",
                            value = status?.let { "${(it.renderPressure * 100f).toInt().coerceIn(0, 100)}%" } ?: "--",
                            accent = Color(0xFF38BDF8),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "UClamp",
                            value = status?.let { "${it.uclampMin}" } ?: "--",
                            accent = Color(0xFFA78BFA),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Headroom",
                            value = status?.let { "${(it.capacityScale * 100f).toInt().coerceIn(0, 100)}%" } ?: "--",
                            accent = Color(0xFF34D399),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }

                    // 4-Pillar Compact Strip
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PillarChip("UClamp", status?.uclampSupported == true, Modifier.weight(1f).fillMaxHeight())
                        PillarChip(
                            "Storage",
                            (status?.readAheadKb ?: 0) > 0 || status?.storageBurstActive == true,
                            Modifier.weight(1f).fillMaxHeight(),
                        )
                        PillarChip(
                            "MGLRU",
                            status?.hardware?.mglruAvailable == true || (status?.prereadBytes ?: 0L) > 0L,
                            Modifier.weight(1f).fillMaxHeight(),
                        )
                        PillarChip(
                            "Thermal",
                            (status?.managedEnvelopeNodes ?: 0) > 0 || !status?.thermalSource.isNullOrBlank(),
                            Modifier.weight(1f).fillMaxHeight(),
                        )
                    }

                    // Action Row: Pause A/B + Capability-Driven Bypass Quick Toggle
                    Spacer(Modifier.height(14.dp))
                    val bypassSupported = status?.batteryPower?.bypassSupported == true
                    val bypassActive = status?.batteryPower?.bypassActive == true
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isRunning) {
                            TextButton(
                                text = if (isPaused) strings.resumeEngine else strings.pauseCompare,
                                onClick = { onTogglePause(!isPaused) },
                                enabled = !busy,
                                colors = if (isPaused) {
                                    ButtonDefaults.textButtonColorsPrimary()
                                } else {
                                    ButtonDefaults.textButtonColors()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (bypassSupported) {
                                TextButton(
                                    text = if (bypassActive) strings.bypassOn else strings.bypassOff,
                                    onClick = { onToggleBypass(!status.powerConfig.bypassCharging) },
                                    enabled = !busy,
                                    colors = if (bypassActive) {
                                        ButtonDefaults.textButtonColorsPrimary()
                                    } else {
                                        ButtonDefaults.textButtonColors()
                                    },
                                    modifier = Modifier.weight(0.75f),
                                )
                            }
                        } else {
                            TextButton(
                                text = strings.startEngine,
                                onClick = onStartDaemon,
                                enabled = !busy && hasRoot == true,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Pillar 1 & 4: Compact Sovereign Guard + 1-Tap Dialogue Console Quick-Access Card
            item {
                val locked = status?.tamperGuard?.lockedNodes ?: 0
                val tamperCount = status?.tamperGuard?.totalEvents ?: 0L
                val conflictCount = status?.conflictingModules?.size ?: 0
                val guardColor = when {
                    conflictCount > 0 -> Color(0xFFEF4444)
                    tamperCount > 0L -> Color(0xFFF59E0B)
                    else -> Color(0xFF38BDF8)
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(
                        color = if (dark) Color(0xFF101722) else MiuixTheme.colorScheme.surfaceContainer,
                    ),
                    insideMargin = PaddingValues(14.dp),
                    pressFeedbackType = PressFeedbackType.Sink,
                    onClick = { onOpenDialogue(null) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.dialogueQuickCardTitle,
                                style = MiuixTheme.textStyles.body1,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = strings.dialogueQuickCardSummary,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.size(10.dp))
                        HeroStatusBadge(
                            text = if (tamperCount > 0L) "Guard !$tamperCount" else "0444 · $locked",
                            accent = guardColor,
                        )
                    }
                }
            }

            // Live Telemetry Sparkline Card (shown once history has >= 2 samples)
            val history = status?.history.orEmpty()
            if (history.size >= 2) {
                item {
                    SmallTitle(text = strings.sectionSparkline)
                }
                item {
                    LiveSparklineCard(
                        history = history,
                        trendLabel = strings.formatTrend(status?.thermalVelocityCpm ?: 0f),
                    )
                }
            }

            // Live Zero-Profile Autonomous Engine Card (Replaces Legacy 4-Profile Grid)
            item {
                SmallTitle(text = strings.sectionProfile)
            }

            item {
                val regimeLabel = status?.autonomousRegimeLabel(strings.isIndonesian)
                    ?: if (strings.isIndonesian) "Menghubungkan..." else "Connecting..."
                val regimeColor = when (status?.autonomousRegime) {
                    "paused_oem" -> Color(0xFFF59E0B)
                    "thermal_emergency", "thermal_guard" -> Color(0xFFF97316)
                    "gaming_3d" -> Color(0xFFEF4444)
                    "thermal_pacing", "cool_glide" -> Color(0xFF38BDF8)
                    "low_battery_eco" -> Color(0xFF10B981)
                    "interactive_scroll", "launch_burst" -> Color(0xFFA78BFA)
                    else -> Color(0xFF22C55E)
                }
                val hz = status?.hardware?.refreshHz ?: 60
                val flingHoldMs = when {
                    status?.lowBatteryEco == true -> 500
                    hz >= 115 -> 950
                    hz >= 85 -> 850
                    else -> 750
                }
                val dnaCount = status?.hyperFluid?.appDnaLearned ?: 0
                val easCapPct = (status?.easTopAppCapPct ?: 100).coerceIn(20, 100)
                val easCapText = if (easCapPct < 100) "$easCapPct%" else "Max"
                val easCapAccent = if (easCapPct < 100) Color(0xFF38BDF8) else Color(0xFF22C55E)
                val aiBackendCompact = strings.humanizeAiBackendCompact(status?.aiBackend ?: "embedded-rls-mlp")
                val ecoActive = status?.lowBatteryEco == true
                val explanation = when (status?.autonomousRegime) {
                    "paused_oem" -> if (strings.isIndonesian) {
                        "Semua node kernel & UClamp dikembalikan ke bawaan pabrik untuk perbandingan objektif A/B."
                    } else {
                        "All kernel nodes and UClamp floors are restored to factory OEM defaults for objective A/B comparison."
                    }
                    "gaming_3d" -> if (strings.isIndonesian) {
                        "Engine 3D terdeteksi otomatis — UClamp per-TID, bus memori, & batas daya EAS ($easCapText) menjaga FPS stabil."
                    } else {
                        "3D game engine auto-detected — per-TID UClamp, memory bus, and EAS power ceiling ($easCapText) pace steady FPS."
                    }
                    "low_battery_eco" -> if (strings.isIndonesian) {
                        "Baterai ≤20% tanpa charger: memangkas lonjakan daya puncak (EAS $easCapText, fling 500ms) sambil menjaga scroll mulus."
                    } else {
                        "Battery ≤20% off-charger: trimming peak voltage draw (EAS $easCapText, 500ms fling) while keeping scrolling smooth."
                    }
                    "thermal_pacing", "cool_glide" -> if (strings.isIndonesian) {
                        "Kendali Termal EAS aktif — membatasi puncak tegangan Big-core ($easCapText) & mengunci background di klaster Little tanpa bikin lag."
                    } else {
                        "EAS Thermal Pacing active — capping peak Big-core voltage knee ($easCapText) and pinning background tasks to Little cores."
                    }
                    "interactive_scroll" -> if (strings.isIndonesian) {
                        "Jalur sentuh <5ms & OverScroller hold ${flingHoldMs}ms (${hz}Hz) aktif dengan jank rescue otomatis ≥3%."
                    } else {
                        "<5ms touch path & ${flingHoldMs}ms OverScroller hold (${hz}Hz) active with automatic ≥3% frame-drop rescue."
                    }
                    else -> if (strings.isIndonesian) {
                        "100% Otonom tanpa profil manual — menyatukan sentuhan <5ms, deteksi game 3D, Kendali Termal EAS multi-cgroup, dan App DNA."
                    } else {
                        "100% Zero-Profile autonomous — unifying <5ms touch, auto 3D gaming, multi-cgroup EAS thermal pacing, and App DNA."
                    }
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            BorderStroke(1.dp, regimeColor.copy(alpha = 0.35f)),
                            RoundedCornerShape(16.dp),
                        ),
                    insideMargin = PaddingValues(14.dp),
                    pressFeedbackType = PressFeedbackType.Sink,
                    onClick = {
                        onOpenDialogue(
                            if (strings.isIndonesian) "Status suhu & beban sekarang?" else "Current thermal & load status?",
                        )
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(regimeColor),
                            )
                            Text(
                                text = regimeLabel,
                                style = MiuixTheme.textStyles.headline2,
                                fontWeight = FontWeight.Bold,
                                color = regimeColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HeroStatusBadge(
                            text = if (ecoActive) "Auto-Eco ≤20%" else "Zero-Profile",
                            accent = if (ecoActive) Color(0xFF10B981) else regimeColor,
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = explanation,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = "EAS Cap",
                            value = easCapText,
                            accent = easCapAccent,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "App DNA",
                            value = "$dnaCount",
                            accent = Color(0xFFA78BFA),
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Hybrid AI",
                            value = aiBackendCompact,
                            accent = Color(0xFF34D399),
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    val tm = status?.thermalModel
                    val edp = status?.siliconEdp
                    val cv = status?.causalVerification
                    val budgetText = when {
                        tm?.powerBudgetMw != null -> String.format(Locale.US, "%.2fW", tm.powerBudgetMw / 1000f)
                        tm?.valid == true && tm.sustainablePowerMw != null -> String.format(Locale.US, "%.2fW", tm.sustainablePowerMw / 1000f)
                        tm != null && tm.steps > 0 -> "${tm.confidence}%"
                        else -> "--"
                    }
                    val budgetAccent = if (tm?.closedLoopActive == true) Color(0xFF22C55E) else Color(0xFF38BDF8)
                    val edpText = when {
                        edp?.calibrated == true -> String.format(Locale.US, "%.2fx", edp.kneeScale)
                        edp != null && edp.samples > 0 -> "${edp.populatedBins}/8"
                        else -> "--"
                    }
                    val edpAccent = if (edp?.calibrated == true) Color(0xFF06B6D4) else Color(0xFF94A3B8)
                    val causalText = if (cv != null) "${cv.effectiveCount}✓ / ${cv.bypassedCount}⊘" else "--"
                    val causalAccent = if ((cv?.effectiveCount ?: 0) > 0) Color(0xFF10B981) else Color(0xFFF59E0B)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = if (tm?.closedLoopActive == true) "RC Budget" else "RC Model",
                            value = budgetText,
                            accent = budgetAccent,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "EDP Knee",
                            value = edpText,
                            accent = edpAccent,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Causal",
                            value = causalText,
                            accent = causalAccent,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }

            // Session Impact Card
            item {
                SmallTitle(text = strings.sectionSession)
            }

            item {
                val session = status?.session
                val prereadMb = (status?.prereadBytes ?: 0L) / (1024.0 * 1024.0)
                val cfjNodes = status?.baselineNodesSnapshotted ?: 0
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(14.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = "Uptime",
                            value = formatUptime(session?.uptimeSec ?: 0L),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Bursts",
                            value = "${session?.launchBursts ?: 0}",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Pre-Read",
                            value = String.format(Locale.US, "%.1f MB", prereadMb),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = "Avg / Peak",
                            value = if (session != null && session.avgSocTempCelsius >= 0f) {
                                String.format(
                                    Locale.US,
                                    "%.0f/%.0f°C",
                                    session.avgSocTempCelsius,
                                    session.peakSocTempCelsius.coerceAtLeast(session.avgSocTempCelsius),
                                )
                            } else {
                                "--"
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "OEM Yield",
                            value = "${status?.oemYieldedNodes ?: 0}",
                            accent = if ((status?.oemYieldedNodes ?: 0) > 0) Color(0xFF38BDF8) else Color(0xFF22C55E),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "CFJ4 Active",
                            value = if (cfjNodes == 0) "0 (OEM)" else "$cfjNodes",
                            accent = if (cfjNodes == 0) Color(0xFF22C55E) else Color(0xFFA78BFA),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }

            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun HeroStatusBadge(
    text: String,
    accent: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(accent.copy(alpha = 0.16f))
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiveSparklineCard(
    history: List<CoreFlowManager.HistorySample>,
    trendLabel: String,
) {
    val temps = history.mapNotNull { it.temp?.takeIf { t -> t > 0f } }
    val scales = history.map { it.scale.coerceIn(0.25f, 1f) }
    val latestTemp = temps.lastOrNull()
    val latestScale = scales.lastOrNull() ?: 1f

    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegendDot(
                    color = Color(0xFFF59E0B),
                    text = latestTemp?.let { String.format(Locale.US, "SoC %.1f°C", it) } ?: "SoC --",
                )
                LegendDot(
                    color = Color(0xFF38BDF8),
                    text = "Headroom ${(latestScale * 100f).toInt()}%",
                )
            }
            Text(
                text = "$trendLabel · ${history.size}s",
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(10.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Subtle horizontal guide lines
            val guideColor = Color.Gray.copy(alpha = 0.16f)
            drawLine(guideColor, Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 1f)
            drawLine(guideColor, Offset(0f, h * 0.75f), Offset(w, h * 0.75f), strokeWidth = 1f)

            // Draw Headroom curve (blue, 0..1)
            if (scales.size >= 2) {
                val scalePath = Path()
                scales.forEachIndexed { idx, v ->
                    val x = w * idx.toFloat() / (scales.size - 1).toFloat()
                    val y = h - (v * h * 0.85f) - h * 0.05f
                    if (idx == 0) scalePath.moveTo(x, y) else scalePath.lineTo(x, y)
                }
                drawPath(
                    path = scalePath,
                    color = Color(0xFF38BDF8),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round),
                )
            }

            // Draw SoC Temp curve (amber, normalized 25..75°C)
            if (temps.size >= 2) {
                val minT = (temps.min() - 3f).coerceAtLeast(20f)
                val maxT = (temps.max() + 3f).coerceAtLeast(minT + 10f)
                val linePath = Path()
                val fillPath = Path()
                temps.forEachIndexed { idx, t ->
                    val x = w * idx.toFloat() / (temps.size - 1).toFloat()
                    val norm = ((t - minT) / (maxT - minT)).coerceIn(0f, 1f)
                    val y = h - (norm * h * 0.85f) - h * 0.05f
                    if (idx == 0) {
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                }
                fillPath.lineTo(w, h)
                fillPath.close()
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFF59E0B).copy(alpha = 0.22f), Color.Transparent),
                    ),
                )
                drawPath(
                    path = linePath,
                    color = Color(0xFFF59E0B),
                    style = Stroke(width = 4f, cap = StrokeCap.Round),
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
internal fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color? = null,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f))
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (accent != null) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
            }
            Text(
                text = label,
                fontSize = 10.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PillarChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val dotColor = if (active) Color(0xFF22C55E) else Color(0xFF64748B)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.30f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(Modifier.size(5.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatUptime(sec: Long): String {
    if (sec <= 0L) return "0m"
    val hours = sec / 3600L
    val mins = (sec % 3600L) / 60L
    return if (hours > 0L) "${hours}h ${mins}m" else "${mins}m"
}

/**
 * HyperOS 4 Glass + Living Aura AGSL shader for the Simple Mode Core Orb (API 33+).
 *
 * Battery & LTPO QC invariants:
 * - Single remembered RuntimeShader + ShaderBrush (zero per-frame allocations).
 * - Automatically pauses animation when app is not RESUMED, Power Saver is active,
 *   or Android Animator Duration Scale == 0f, preserving LTPO idle refresh drops.
 */
private const val COREFLOW_LIVING_ORB_AGSL = """
    uniform float2 iResolution;
    uniform float iTime;
    uniform half4 uColorA;
    uniform half4 uColorB;
    uniform half4 uCoreHighlight;
    uniform float uActive;

    half4 main(float2 fragCoord) {
        float2 uv = (fragCoord / max(iResolution, float2(1.0, 1.0))) * 2.0 - 1.0;
        float dist = length(uv);
        float angle = atan(uv.y, uv.x);

        float swirl1 = sin(uv.x * 2.8 + iTime) * cos(uv.y * 2.6 - iTime * 0.8);
        float swirl2 = sin(angle * 2.0 + iTime * 0.9 - dist * 2.4);
        float mixFactor = clamp(0.5 + 0.34 * swirl1 + 0.16 * swirl2, 0.0, 1.0);

        half4 plasma = mix(uColorA, uColorB, half(mixFactor));

        // Soft glowing core + glass rim specular
        float innerGlow = 1.0 - smoothstep(0.0, 0.82, dist);
        float specular = 1.0 - smoothstep(0.0, 0.52, distance(uv, float2(-0.34, -0.36)));
        float rim = smoothstep(0.68, 0.98, dist) * (1.0 - smoothstep(0.96, 1.02, dist));

        half4 col = mix(plasma * half(0.72 + 0.28 * uActive), uCoreHighlight, half(innerGlow * 0.32 + specular * 0.42 + rim * 0.26));
        return half4(col.rgb, half(1.0));
    }
"""

@Composable
private fun CoreFlowLivingOrb(
    primaryColor: Color,
    secondaryColor: Color,
    speedMultiplier: Float,
    isActive: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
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

    val durationMs = (9000f / speedMultiplier.coerceIn(0.35f, 1.5f)).toInt().coerceIn(5500, 22000)
    val orbPhase: Float = if (allowMotion) {
        val transition = rememberInfiniteTransition(label = "coreflow_living_orb")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = durationMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orb_phase",
        )
        phase
    } else {
        1.15f
    }

    val haloPulse: Float = if (allowMotion && isActive) {
        val transition = rememberInfiniteTransition(label = "coreflow_orb_halo")
        val pulse by transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 0.42f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = (durationMs / 2).coerceIn(2600, 6000), easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "halo_alpha",
        )
        pulse
    } else {
        0.24f
    }

    val highlightColor = if (dark) Color(0xFFE0F2FE) else Color.White

    Box(
        modifier = Modifier
            .size(136.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Soft breathing outer aura halo
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = haloPulse),
                            secondaryColor.copy(alpha = haloPulse * 0.45f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        // Core Living Glass Sphere (108.dp)
        val orbModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = remember { RuntimeShader(COREFLOW_LIVING_ORB_AGSL) }
            val shaderBrush = remember(shader) { ShaderBrush(shader) }
            Modifier
                .size(108.dp)
                .clip(CircleShape)
                .drawWithCache {
                    shader.setFloatUniform("iResolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    onDrawBehind {
                        shader.setFloatUniform("iTime", orbPhase)
                        shader.setFloatUniform("uColorA", primaryColor.red, primaryColor.green, primaryColor.blue, 1f)
                        shader.setFloatUniform("uColorB", secondaryColor.red, secondaryColor.green, secondaryColor.blue, 1f)
                        shader.setFloatUniform("uCoreHighlight", highlightColor.red, highlightColor.green, highlightColor.blue, 1f)
                        shader.setFloatUniform("uActive", if (isActive) 1f else 0.35f)
                        drawCircle(brush = shaderBrush)
                    }
                }
        } else {
            Modifier
                .size(108.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            highlightColor.copy(alpha = 0.72f),
                            primaryColor,
                            secondaryColor,
                        ),
                        center = Offset(72f, 72f),
                    ),
                )
        }

        Box(
            modifier = orbModifier
                .border(
                    width = 1.25.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (dark) 0.48f else 0.75f),
                            primaryColor.copy(alpha = 0.25f),
                            secondaryColor.copy(alpha = 0.50f),
                        ),
                    ),
                    shape = CircleShape,
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "CF",
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp,
                color = Color.White.copy(alpha = 0.94f),
            )
        }
    }
}

@Composable
private fun BentoMetricTile(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    dark: Boolean,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val tintColor = if (emphasized) {
        accent.copy(alpha = if (dark) 0.14f else 0.08f)
    } else {
        accent.copy(alpha = if (dark) 0.06f else 0.03f)
    }
    val borderColor = accent.copy(
        alpha = when {
            emphasized && dark -> 0.36f
            emphasized -> 0.28f
            dark -> 0.16f
            else -> 0.12f
        },
    )

    val tileContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(tintColor)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Text(
                    text = title,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = value,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = if (emphasized) accent else MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
                color = if (emphasized) accent.copy(alpha = 0.90f) else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Card(
            modifier = modifier.border(1.dp, borderColor, RoundedCornerShape(18.dp)),
            insideMargin = PaddingValues(0.dp),
            pressFeedbackType = PressFeedbackType.Sink,
            onClick = onClick,
        ) {
            tileContent()
        }
    } else {
        Card(
            modifier = modifier.border(1.dp, borderColor, RoundedCornerShape(18.dp)),
            insideMargin = PaddingValues(0.dp),
            pressFeedbackType = PressFeedbackType.None,
        ) {
            tileContent()
        }
    }
}

