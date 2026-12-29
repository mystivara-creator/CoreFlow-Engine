package io.coreflow.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowUpdateChecker
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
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
    onSkipLearning: () -> Unit = {},
    onRestartLearning: () -> Unit = {},
    privilegeMode: CoreFlowManager.PrivilegeMode = CoreFlowManager.PrivilegeMode.ROOT_DAEMON,
    shizukuProviderLabel: String = "Shizuku / AxManager",
    shizukuBinderAlive: Boolean = false,
    onConnectShizuku: () -> Unit = {},
    onDisableConflict: (String) -> Unit = {},
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val greenInk = IosPalette.green(dark)
    val indigoInk = IosPalette.indigo(dark)
    val orangeInk = IosPalette.orange(dark)
    val redInk = IosPalette.red(dark)
    val tealInk = IosPalette.teal(dark)
    val purpleInk = IosPalette.purple(dark)
    var pendingDisableConflict by remember { mutableStateOf<String?>(null) }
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
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 10.dp,
                bottom = contentPadding.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (privilegeMode == CoreFlowManager.PrivilegeMode.LOCAL_READONLY) {
                item {
                    val primaryBtnBg = if (dark) Color(0xFFF2F2F2) else Color(0xFF141414)
                    val primaryBtnFg = if (dark) Color(0xFF0A0A0A) else Color(0xFFFFFFFF)
                    IosGroupedCard(
                        insideMargin = PaddingValues(18.dp),
                        borderColor = if (shizukuBinderAlive) MiuixTheme.colorScheme.onSurface.copy(alpha = 0.28f) else redInk.copy(alpha = 0.45f),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (shizukuBinderAlive) MiuixTheme.colorScheme.onSurface else redInk),
                            )
                            Text(
                                text = if (strings.isIndonesian) {
                                    "MODE NON-ROOT · SHIZUKU / AXMANAGER"
                                } else {
                                    "NON-ROOT MODE · SHIZUKU / AXMANAGER"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                color = if (shizukuBinderAlive) MiuixTheme.colorScheme.onSurface else redInk,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (strings.isIndonesian) {
                                "Hubungkan $shizukuProviderLabel (Tanpa Root)"
                            } else {
                                "Connect $shizukuProviderLabel (No Root Needed)"
                            },
                            style = MiuixTheme.textStyles.headline1,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (shizukuBinderAlive) {
                                if (strings.isIndonesian) {
                                    "Layanan $shizukuProviderLabel aktif! Ketuk tombol di bawah untuk mengizinkan akses UID 2000 (telemetri termal & FPS nyata, Game Mode adaptif, optimasi ART speed-profile)."
                                } else {
                                    "$shizukuProviderLabel service is running! Tap below to grant UID 2000 access for live thermal/FPS telemetry, adaptive Game Mode, and ART speed-profile optimization."
                                }
                            } else {
                                if (strings.isIndonesian) {
                                    "Tidak ada Root terdeteksi. Aktifkan Shizuku atau AxManager 3.0+ melalui Wireless Debugging, atau berikan izin Root (Magisk/KernelSU/APatch) untuk kendali kernel penuh."
                                } else {
                                    "No Root detected. Start Shizuku or AxManager 3.0+ via Wireless Debugging, or grant Root (Magisk/KernelSU/APatch) for full kernel control."
                                }
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(primaryBtnBg)
                                    .clickable { onConnectShizuku() }
                                    .padding(vertical = 11.dp, horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (shizukuBinderAlive) {
                                        if (strings.isIndonesian) "Izinkan $shizukuProviderLabel" else "Authorize $shizukuProviderLabel"
                                    } else {
                                        if (strings.isIndonesian) "Hubungkan Shizuku / AxManager" else "Connect Shizuku / AxManager"
                                    },
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryBtnFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(
                                        1.dp,
                                        MiuixTheme.colorScheme.outline.copy(alpha = 0.35f),
                                        RoundedCornerShape(14.dp),
                                    )
                                    .clickable { onRefresh() }
                                    .padding(vertical = 11.dp, horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (strings.isIndonesian) "Cek Ulang" else "Retry",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            } else if (privilegeMode == CoreFlowManager.PrivilegeMode.SHIZUKU_AXMANAGER) {
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(redInk),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${status?.privilegeProviderLabel ?: shizukuProviderLabel} · UID 2000 ACTIVE",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.7.sp,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (strings.isIndonesian) {
                                        "Mode Non-Root Jujur · Game Mode adaptif, ART speed-profile & telemetri nyata aktif (kontrol kernel memerlukan Root)"
                                    } else {
                                        "Honest Non-Root Mode · Adaptive Game Mode, ART speed-profile & live telemetry active (kernel controls require Root)"
                                    },
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
            } else if (lastError != null) {
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(18.dp),
                        onClick = onRefresh,
                    ) {
                        Text(
                            text = "Daemon Connection Notice",
                            style = MiuixTheme.textStyles.headline1,
                            color = redInk,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = lastError,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            if (status != null && (status.systemLearning.active || status.systemLearning.steps.isNotEmpty())) {
                item {
                    SystemLearningCard(
                        learning = status.systemLearning,
                        isIndonesian = strings.isIndonesian,
                        busy = busy,
                        onSkip = onSkipLearning,
                        onRestart = onRestartLearning,
                    )
                }
            }

            if (updateReport != null &&
                (updateReport.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE ||
                    updateReport.state == CoreFlowUpdateChecker.UpdateState.PENDING_PUBLIC_RELEASE)
            ) {
                item {
                    val accent = if (updateReport.pendingPublicRelease) orangeInk else blueInk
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
                    IosGroupedCard(
                        insideMargin = PaddingValues(16.dp),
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
                                    .background(if (updateReport.pendingPublicRelease) orangeInk else greenInk),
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
                // Lite Mode (Default): Apple iOS 26/27 Clean Engine & Protection Overview
                item {
                    val haptic = LocalHapticFeedback.current
                    val isRunning = status?.isRunning == true
                    val isPaused = status?.inspectionMode == true
                    val isThermalGuard = status?.thermalGuardActive == true
                    val isGaming = isRunning && !isPaused && status?.mode.equals("GAMING", ignoreCase = true)

                    val statusColor = when {
                        !isRunning -> redInk
                        isPaused -> orangeInk
                        isThermalGuard -> orangeInk
                        isGaming -> indigoInk
                        else -> greenInk
                    }
                    val horizonA = when {
                        !isRunning -> orangeInk
                        isPaused -> orangeInk
                        isGaming -> indigoInk
                        else -> blueInk
                    }
                    val horizonB = if (isGaming) purpleInk else tealInk

                    val statusBadge = when {
                        status == null -> if (strings.isIndonesian) "Menghubungkan" else "Connecting"
                        !isRunning -> if (strings.isIndonesian) "Nonaktif" else "Stopped"
                        isPaused -> if (strings.isIndonesian) "Dijeda" else "Paused"
                        isThermalGuard -> if (strings.isIndonesian) "Penjaga Suhu" else "Thermal Guard"
                        isGaming -> if (strings.isIndonesian) "Mode Gaming" else "Gaming Mode"
                        else -> if (strings.isIndonesian) "Aktif · Optimal" else "Active · Optimal"
                    }
                    val regimeBadge = when {
                        !isRunning -> if (strings.isIndonesian) "Engine Mati" else "Engine Off"
                        isPaused -> if (strings.isIndonesian) "Mode Pabrik" else "Stock Mode"
                        else -> if (strings.isIndonesian) "Otonom" else "Autonomous"
                    }

                    val heroTitle = when {
                        status == null -> if (strings.isIndonesian) "Menyiapkan CoreFlow..." else "Connecting to CoreFlow..."
                        !isRunning -> if (strings.isIndonesian) "CoreFlow Sedang Berhenti" else "CoreFlow Engine Stopped"
                        isPaused -> if (strings.isIndonesian) "Berjalan di Mode Pabrik" else "Running in Stock Mode"
                        isThermalGuard -> if (strings.isIndonesian) "Menjaga Suhu Tetap Nyaman" else "Keeping Temperature Safe"
                        isGaming -> if (strings.isIndonesian) "Performa Gaming Stabil" else "Steady Gaming Performance"
                        else -> if (strings.isIndonesian) "Adem & Mulus Otomatis" else "Cool & Smooth Automatically"
                    }
                    val heroSubtitle = when {
                        !isRunning -> if (strings.isIndonesian) {
                            "Aktifkan kembali agar CoreFlow menjaga suhu, kelancaran, dan baterai secara otomatis."
                        } else {
                            "Start CoreFlow to automatically balance temperature, smoothness, and battery."
                        }
                        isPaused -> if (strings.isIndonesian) {
                            "Semua pengaturan dikembalikan ke standar pabrik sementara waktu."
                        } else {
                            "All kernel tuning is temporarily paused in stock factory mode."
                        }
                        isThermalGuard -> if (strings.isIndonesian) {
                            "Beban panas diturunkan secara halus agar HP tetap nyaman digenggam tanpa patah-patah."
                        } else {
                            "Gently easing thermal load so your phone stays comfortable without stutter."
                        }
                        isGaming -> if (strings.isIndonesian) {
                            "Memprioritaskan kestabilan frame dan respons sentuhan sambil menjaga panas tetap terkendali."
                        } else {
                            "Prioritizing steady frame pacing and crisp touch while keeping thermals in check."
                        }
                        else -> if (strings.isIndonesian) {
                            "CoreFlow menyesuaikan performa secara diam-diam di latar belakang — tanpa perlu diatur manual."
                        } else {
                            "CoreFlow silently balances performance in the background — no manual setup needed."
                        }
                    }

                    val socC = status?.socTempCelsius?.takeIf { it > 0f }
                    val tempValue = if (socC != null) String.format(Locale.US, "%.0f°C", socC) else "--"
                    val tempProgress = ((socC ?: 34f) - 25f).div(30f).coerceIn(0.08f, 1f)
                    val tempColor = when {
                        socC != null && socC >= 46f -> redInk
                        socC != null && socC >= 39f -> orangeInk
                        else -> tealInk
                    }

                    val refreshHz = status?.hardware?.refreshHz ?: 60
                    val hzValue = "$refreshHz Hz"
                    val hzProgress = (refreshHz.toFloat() / 120f).coerceIn(0.25f, 1f)

                    val pwrW = status?.batteryPower?.powerMw?.takeIf { it > 0f }?.div(1000f)
                    val powerValue = if (pwrW != null) String.format(Locale.US, "%.1f W", pwrW) else "--"
                    val powerProgress = ((pwrW ?: 1.5f) / 6.0f).coerceIn(0.10f, 1f)

                    val cardShape = RoundedCornerShape(26.dp)
                    val glassRim = if (dark) {
                        Brush.linearGradient(
                            0f to Color.White.copy(alpha = 0.20f),
                            0.5f to Color.White.copy(alpha = 0.04f),
                            1f to Color.White.copy(alpha = 0.12f),
                        )
                    } else {
                        Brush.linearGradient(
                            0f to Color.White.copy(alpha = 0.94f),
                            0.5f to Color.Black.copy(alpha = 0.06f),
                            1f to Color.White.copy(alpha = 0.80f),
                        )
                    }
                    val cardBase = MiuixTheme.colorScheme.surfaceContainer

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(CardDefaults.CornerRadius)),
                        cornerRadius = CardDefaults.CornerRadius,
                        insideMargin = PaddingValues(0.dp),
                        pressFeedbackType = PressFeedbackType.None,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .coreFlowSoftHorizonBackdrop(
                                    baseColor = cardBase,
                                    accentA = horizonA,
                                    accentB = horizonB,
                                    isActive = isRunning && !isPaused,
                                    dark = dark,
                                )
                                .padding(horizontal = 20.dp, vertical = 20.dp),
                        ) {
                            // Top status pill + autonomous regime tag
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(statusColor.copy(alpha = if (dark) 0.18f else 0.11f))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(statusColor),
                                    )
                                    Text(
                                        text = statusBadge,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = statusColor,
                                        maxLines = 1,
                                    )
                                }
                                Text(
                                    text = regimeBadge,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                )
                            }

                            Spacer(Modifier.height(14.dp))

                            // Clear, expressive human headline
                            Text(
                                text = heroTitle,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = heroSubtitle,
                                fontSize = 12.5.sp,
                                lineHeight = 17.5.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Spacer(Modifier.height(16.dp))

                            // Integrated 3-Column Vitals Bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        if (dark) Color.Black.copy(alpha = 0.30f) else Color(0xFFF2F2F7),
                                    )
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                LiteVitalGaugeColumn(
                                    label = if (strings.isIndonesian) "Suhu" else "Temp",
                                    value = tempValue,
                                    progress = tempProgress,
                                    accent = tempColor,
                                    dark = dark,
                                    modifier = Modifier.weight(1f),
                                )
                                LiteVitalGaugeColumn(
                                    label = if (strings.isIndonesian) "Layar" else "Display",
                                    value = hzValue,
                                    progress = hzProgress,
                                    accent = blueInk,
                                    dark = dark,
                                    modifier = Modifier.weight(1f),
                                )
                                LiteVitalGaugeColumn(
                                    label = if (strings.isIndonesian) "Daya" else "Power",
                                    value = powerValue,
                                    progress = powerProgress,
                                    accent = indigoInk,
                                    dark = dark,
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            Spacer(Modifier.height(14.dp))

                            // Action Strip: iOS Secondary + Blue Primary CTA Pill Buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                IosSecondaryButton(
                                    text = when {
                                        !isRunning -> if (strings.isIndonesian) "Aktifkan" else "Start"
                                        isPaused -> if (strings.isIndonesian) "Lanjutkan" else "Resume"
                                        else -> if (strings.isIndonesian) "Jeda" else "Pause"
                                    },
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        when {
                                            !isRunning -> onStartDaemon()
                                            isPaused -> onTogglePause(false)
                                            else -> onTogglePause(true)
                                        }
                                    },
                                    enabled = !busy,
                                    height = 44.dp,
                                    modifier = Modifier.weight(1f),
                                )
                                IosPrimaryButton(
                                    text = "CoreFlow Studio",
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenStudio()
                                    },
                                    height = 44.dp,
                                    modifier = Modifier.weight(1.2f),
                                )
                            }
                        }
                    }
                }

                // Live Autonomous Protections Card
                item {
                    val isRunning = status?.isRunning == true
                    val isPaused = status?.inspectionMode == true
                    val isActive = isRunning && !isPaused
                    val socC = status?.socTempCelsius?.takeIf { it > 0f }
                    val refreshHz = status?.hardware?.refreshHz ?: 60
                    val pwrW = status?.batteryPower?.powerMw?.takeIf { it > 0f }?.div(1000f)
                    val isGamingNow = isActive && status?.mode.equals("GAMING", ignoreCase = true)
                    val isThermalNow = isActive && status?.thermalGuardActive == true
                    val isBypassNow = status?.batteryPower?.bypassActive == true

                    IosGroupedCard(
                        insideMargin = PaddingValues(18.dp),
                    ) {
                        Text(
                            text = if (strings.isIndonesian) {
                                "Perlindungan Aktif Sekarang"
                            } else {
                                "Active Protections Right Now"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(14.dp))

                        LiteProtectionRow(
                            title = if (strings.isIndonesian) "Penjaga Suhu Adaptif" else "Adaptive Thermal Guard",
                            detail = when {
                                !isActive -> if (strings.isIndonesian) "Menunggu CoreFlow aktif" else "Waiting for CoreFlow to run"
                                isThermalNow -> if (strings.isIndonesian) "Aktif menurunkan panas secara halus" else "Actively easing heat smoothly"
                                socC != null && socC < 41f -> if (strings.isIndonesian) "Suhu nyaman (${String.format(Locale.US, "%.0f°C", socC)}) · Siaga penuh" else "Cool (${String.format(Locale.US, "%.0f°C", socC)}) · Standing guard"
                                socC != null -> if (strings.isIndonesian) "Memantau suhu hangat (${String.format(Locale.US, "%.0f°C", socC)})" else "Balancing warm load (${String.format(Locale.US, "%.0f°C", socC)})"
                                else -> if (strings.isIndonesian) "Memantau sensor suhu otomatis" else "Monitoring thermal sensors"
                            },
                            active = isActive,
                            accent = if (isThermalNow) orangeInk else greenInk,
                        )

                        Spacer(Modifier.height(11.dp))
                        IosInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                        Spacer(Modifier.height(11.dp))

                        val smoothEnabled = status?.features?.frameSmoothness ?: true
                        val smoothActive = isActive && smoothEnabled
                        LiteProtectionRow(
                            title = if (strings.isIndonesian) "Kelancaran Layar & Sentuhan" else "Display & Touch Fluidity",
                            detail = when {
                                !isActive -> if (strings.isIndonesian) "Menggunakan pengaturan bawaan pabrik" else "Using stock factory behavior"
                                !smoothEnabled -> if (strings.isIndonesian) "Dimatikan di Kontrol · Menggunakan pengaturan bawaan" else "Disabled in Control · Using stock behavior"
                                isGamingNow -> if (strings.isIndonesian) "Mode Gaming · Frame & respons sentuhan diprioritaskan" else "Gaming Mode · Prioritizing steady frames & touch"
                                else -> if (strings.isIndonesian) "$refreshHz Hz · Menjaga guliran tetap halus" else "$refreshHz Hz · Keeping scrolling fluid"
                            },
                            active = smoothActive,
                            accent = blueInk,
                        )

                        Spacer(Modifier.height(11.dp))
                        IosInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                        Spacer(Modifier.height(11.dp))

                        val isChargePauseMode = status?.batteryPower?.bypassMode == "charge_pause"
                        LiteProtectionRow(
                            title = if (strings.isIndonesian) "Efisiensi Daya & Baterai" else "Battery & Power Efficiency",
                            detail = when {
                                !isActive -> if (strings.isIndonesian) "Penghematan otonom tidak aktif" else "Autonomous power saving inactive"
                                isBypassNow && isChargePauseMode ->
                                    if (strings.isIndonesian) "Jeda Cas (VBUS Cut) aktif · Pengisian ditahan sementara"
                                    else "Charge Pause (VBUS Cut) active · Charging paused"
                                isBypassNow -> if (strings.isIndonesian) "Bypass Charging aktif · Baterai tetap dingin" else "Bypass Charging active · Battery stays cool"
                                pwrW != null -> if (strings.isIndonesian) "Konsumsi ${String.format(Locale.US, "%.1f W", pwrW)} · Otomatis hemat saat diam" else "Drawing ${String.format(Locale.US, "%.1f W", pwrW)} · Auto-saving when idle"
                                else -> if (strings.isIndonesian) "Menyesuaikan daya secara otomatis" else "Balancing power draw automatically"
                            },
                            active = isActive,
                            accent = if (isBypassNow) greenInk else indigoInk,
                        )
                    }
                }

                // Subtle single-line footer to switch to Pro Mode
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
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
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = if (strings.isIndonesian) "Mode Pro ›" else "Pro Mode ›",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = blueInk,
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else {
            // Pro Mode: Full Technical Dashboard (iOS 26/27 Settings Color System)
            item {
                val isRunning = status?.isRunning == true
                val isPaused = status?.inspectionMode == true
                val isThermalGuard = status?.thermalGuardActive == true
                val isBootSettle = status?.bootSettleActive == true ||
                    status?.mode.equals("BOOT_SETTLE", ignoreCase = true)
                val isSoftRamp = isRunning && !isBootSettle && (status?.bootRampProgress ?: 1f) < 0.99f
                val dotColor = when {
                    !isRunning -> redInk
                    isPaused -> orangeInk
                    isThermalGuard -> orangeInk
                    else -> greenInk
                }
                val heroBgColor = MiuixTheme.colorScheme.surfaceContainer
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

                val proHeroShape = RoundedCornerShape(CardDefaults.CornerRadius)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(proHeroShape),
                    colors = CardDefaults.defaultColors(color = heroBgColor),
                    cornerRadius = CardDefaults.CornerRadius,
                    insideMargin = PaddingValues(18.dp),
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        val statusCircleAccent = when {
                            !isRunning -> redInk
                            isPaused || isThermalGuard -> orangeInk
                            else -> MiuixTheme.colorScheme.onSurface
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(statusCircleAccent.copy(alpha = if (isRunning && !isPaused && !isThermalGuard) 0.08f else 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isPaused) MiuixIcons.Pause else MiuixIcons.Ok,
                                contentDescription = null,
                                tint = statusCircleAccent,
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 56.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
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
                                    ?: "Waiting for CoreFlow v6.3 telemetry",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(end = 56.dp),
                            )

                            // Compact Live Badges: Restrained Neutral HyperOS 4 Pills
                            Spacer(Modifier.height(10.dp))
                            val neutralBadgeInk = MiuixTheme.colorScheme.onSurfaceSecondary
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val hz = status?.hardware?.refreshHz ?: 60
                                HeroStatusBadge(
                                    text = "$hz Hz",
                                    accent = neutralBadgeInk,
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
                                    accent = neutralBadgeInk,
                                )
                                HeroStatusBadge(
                                    text = status?.let { "${it.activePillars}/4 Pillars" } ?: "--/4",
                                    accent = neutralBadgeInk,
                                )
                            }
                        }
                    }

                    // Uniform 4-Metric Row (Restrained HyperOS 4 neutral accents; amber/red only on heat)
                    Spacer(Modifier.height(14.dp))
                    val neutralMetricInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    val tempColor = when {
                        (status?.socTempCelsius ?: 0f) >= 50f -> redInk
                        (status?.socTempCelsius ?: 0f) >= 41f -> orangeInk
                        else -> neutralMetricInk
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MetricPill(
                            label = "Temp",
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
                            accent = neutralMetricInk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "UClamp",
                            value = status?.let { "${it.uclampMin}" } ?: "--",
                            accent = neutralMetricInk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Headroom",
                            value = status?.let { "${(it.capacityScale * 100f).toInt().coerceIn(0, 100)}%" } ?: "--",
                            accent = neutralMetricInk,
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

                    // Action Row: Monochrome iOS Pill Controls
                    Spacer(Modifier.height(14.dp))
                    val bypassSupported =
                        status?.batteryPower?.bypassSupported == true &&
                            status?.batteryPower?.bypassHardwareVerified == true
                    val bypassActive = status?.batteryPower?.bypassActive == true
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isRunning) {
                            if (isPaused) {
                                IosPrimaryButton(
                                    text = strings.resumeEngine,
                                    onClick = { onTogglePause(false) },
                                    enabled = !busy,
                                    height = 42.dp,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                IosSecondaryButton(
                                    text = strings.pauseCompare,
                                    onClick = { onTogglePause(true) },
                                    enabled = !busy,
                                    height = 42.dp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (bypassSupported) {
                                if (bypassActive) {
                                    IosPrimaryButton(
                                        text = strings.bypassOn,
                                        onClick = { onToggleBypass(!status.powerConfig.bypassCharging) },
                                        enabled = !busy,
                                        height = 42.dp,
                                        modifier = Modifier.weight(0.75f),
                                    )
                                } else {
                                    IosSecondaryButton(
                                        text = strings.bypassOff,
                                        onClick = { onToggleBypass(!status.powerConfig.bypassCharging) },
                                        enabled = !busy,
                                        height = 42.dp,
                                        modifier = Modifier.weight(0.75f),
                                    )
                                }
                            }
                        } else {
                            IosPrimaryButton(
                                text = strings.startEngine,
                                onClick = onStartDaemon,
                                enabled = !busy && hasRoot == true,
                                height = 42.dp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            val conflicts = if (status?.isNonRootShizuku == true) emptyList() else status?.conflictingModules.orEmpty()
            if (conflicts.isNotEmpty()) {
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (strings.isIndonesian) {
                                    "Modul Bentrok Terdeteksi (${conflicts.size})"
                                } else {
                                    "Conflicting Modules Detected (${conflicts.size})"
                                },
                                style = MiuixTheme.textStyles.body1,
                                fontWeight = FontWeight.SemiBold,
                            )
                            HeroStatusBadge(
                                text = if (strings.isIndonesian) "BENTROK" else "CONFLICT",
                                accent = redInk,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (strings.isIndonesian) {
                                "Modul berikut dapat berebut kendali kernel dengan CoreFlow. Nonaktifkan 1-tap (berlaku setelah reboot)."
                            } else {
                                "These modules may fight CoreFlow over kernel knobs. Disable 1-tap (takes effect after reboot)."
                            },
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(10.dp))
                        conflicts.forEachIndexed { idx, modId ->
                            if (idx > 0) Spacer(Modifier.height(8.dp))
                            val confirming = pendingDisableConflict == modId
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = modId,
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.size(10.dp))
                                if (!confirming) {
                                    IosSecondaryButton(
                                        text = if (strings.isIndonesian) "Nonaktifkan" else "Disable",
                                        onClick = { pendingDisableConflict = modId },
                                        enabled = !busy,
                                        height = 36.dp,
                                    )
                                } else {
                                    IosPrimaryButton(
                                        text = if (strings.isIndonesian) "Konfirmasi" else "Confirm",
                                        onClick = {
                                            pendingDisableConflict = null
                                            onDisableConflict(modId)
                                        },
                                        enabled = !busy,
                                        height = 36.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Pillar 1 & 4: Compact Sovereign Guard + 1-Tap Dialogue Console Quick-Access Card
            item {
                val guarded = maxOf(
                    status?.tamperGuard?.guardedNodes ?: 0,
                    status?.tamperGuard?.lockedNodes ?: 0,
                )
                val tamperCount = status?.tamperGuard?.totalEvents ?: 0L
                val conflictCount = status?.conflictingModules?.size ?: 0
                val guardColor = when {
                    conflictCount > 0 -> redInk
                    tamperCount > 0L -> orangeInk
                    else -> greenInk
                }
                IosGroupedCard(
                    insideMargin = PaddingValues(16.dp),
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
                                maxLines = 2,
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
                            text = if (tamperCount > 0L) "Guard !$tamperCount" else "Guard · $guarded",
                            accent = guardColor,
                        )
                    }
                }
            }

            // Apple Health / Stocks Interactive Headroom & Thermal Chart
            val history = status?.history.orEmpty()
            if (history.size >= 2) {
                item {
                    IosSectionHeader(title = strings.sectionSparkline)
                }
                item {
                    LiveHeadroomChartCard(
                        history = history,
                        trendLabel = strings.formatTrend(status?.thermalVelocityCpm ?: 0f),
                        isIndonesian = strings.isIndonesian,
                    )
                }
            }

            // Live Zero-Profile Autonomous Engine Card
            item {
                IosSectionHeader(title = strings.sectionProfile)
            }

            item {
                val regimeLabel = status?.autonomousRegimeLabel(strings.isIndonesian)
                    ?: if (strings.isIndonesian) "Menghubungkan..." else "Connecting..."
                val regimeDotColor = when (status?.autonomousRegime) {
                    "paused_oem" -> orangeInk
                    "thermal_emergency" -> redInk
                    "thermal_guard" -> orangeInk
                    else -> greenInk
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

                IosGroupedCard(
                    insideMargin = PaddingValues(16.dp),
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
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(regimeDotColor),
                            )
                            Text(
                                text = regimeLabel,
                                style = MiuixTheme.textStyles.headline2,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HeroStatusBadge(
                            text = if (ecoActive) "Auto-Eco ≤20%" else "Zero-Profile",
                            accent = if (ecoActive) tealInk else indigoInk,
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
                            accent = orangeInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "App DNA",
                            value = "$dnaCount",
                            accent = purpleInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Hybrid AI",
                            value = aiBackendCompact,
                            accent = indigoInk,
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
                    val edpText = when {
                        edp?.calibrated == true -> String.format(Locale.US, "%.2fx", edp.kneeScale)
                        edp != null && edp.samples > 0 -> "${edp.populatedBins}/8"
                        else -> "--"
                    }
                    val causalText = if (cv != null) "${cv.effectiveCount}✓ / ${cv.bypassedCount}⊘" else "--"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = if (tm?.closedLoopActive == true) "RC Budget" else "RC Model",
                            value = budgetText,
                            accent = tealInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "EDP Knee",
                            value = edpText,
                            accent = blueInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Causal",
                            value = causalText,
                            accent = greenInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    val intel = status?.daemonIntelligence
                    val cadenceHz = intel?.awakeCadenceHz ?: 1.0f
                    val cadenceText = if (cadenceHz < 0.55f) {
                        String.format(Locale.US, "%.2f Hz", cadenceHz)
                    } else {
                        String.format(Locale.US, "%.1f Hz", cadenceHz)
                    }
                    val sensorRaw = intel?.sensorHealth.orEmpty()
                    val sensorOk = sensorRaw.isBlank() || sensorRaw.equals("healthy", ignoreCase = true)
                    val sensorText = when {
                        sensorOk -> if (strings.isIndonesian) "Sehat" else "Healthy"
                        else -> sensorRaw.replaceFirstChar { it.uppercase() }
                    }
                    val sensorAccent = if (sensorOk) greenInk else orangeInk
                    val jankFiltered = intel?.suppressedFalseJanks ?: 0L
                    val bucketRaw = intel?.preloaderBucket.orEmpty().ifBlank { "day" }
                    val jankText = if (jankFiltered > 0L) "$jankFiltered · $bucketRaw" else bucketRaw.replaceFirstChar { it.uppercase() }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = if (strings.isIndonesian) "Ritme" else "Cadence",
                            value = cadenceText,
                            accent = blueInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = if (strings.isIndonesian) "Sensor" else "Sensors",
                            value = sensorText,
                            accent = sensorAccent,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = if (jankFiltered > 0L) "Jank Guard" else "Preload",
                            value = jankText,
                            accent = purpleInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }

            // Session Impact Card
            item {
                IosSectionHeader(title = strings.sectionSession)
            }

            item {
                val session = status?.session
                val prereadMb = (status?.prereadBytes ?: 0L) / (1024.0 * 1024.0)
                val cfjNodes = status?.baselineNodesSnapshotted ?: 0
                IosGroupedCard(
                    insideMargin = PaddingValues(16.dp),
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
                            accent = indigoInk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Bursts",
                            value = "${session?.launchBursts ?: 0}",
                            accent = greenInk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Pre-Read",
                            value = String.format(Locale.US, "%.1f MB", prereadMb),
                            accent = tealInk,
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
                            accent = orangeInk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "OEM Yield",
                            value = "${status?.oemYieldedNodes ?: 0}",
                            accent = if ((status?.oemYieldedNodes ?: 0) > 0) orangeInk else greenInk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                        MetricPill(
                            label = "CFJ4 Active",
                            value = if (cfjNodes == 0) "0 (OEM)" else "$cfjNodes",
                            accent = blueInk,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }

            // Clean Pro Mode quick navigation footer (CoreFlow Studio & Lite Mode)
            item {
                IosGroupedCard(
                    insideMargin = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "CoreFlow Studio",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = blueInk,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenStudio)
                                .padding(vertical = 2.dp),
                        )
                        Text(
                            text = if (strings.isIndonesian) "Ganti ke Mode Lite ›" else "Switch to Lite Mode ›",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onToggleProMode(false) }
                                .padding(vertical = 2.dp),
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
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(accent.copy(alpha = if (dark) 0.14f else 0.08f))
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
internal fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color? = null,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f))
            .padding(horizontal = 8.dp, vertical = 9.dp),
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
                fontSize = 9.5.sp,
                letterSpacing = (-0.1).sp,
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
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val dotColor = if (active) {
        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.82f)
    } else {
        IosPalette.gray(dark).copy(alpha = 0.45f)
    }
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
 * Authentic HyperOS 4 / iOS 26/27 Soft-Glass ambient horizon shader (API 33+).
 * Renders a restrained, silky sapphire-indigo-teal mist along the upper edge of a neutral obsidian/porcelain
 * glass card — zero per-frame ShaderBrush allocations, zero recompositions, and LTPO/Power-Save safe.
 */
private const val COREFLOW_HORIZON_WAVE_AGSL = """
    uniform float2 iResolution;
    uniform float iTime;
    uniform half4 uBaseColor;
    uniform half4 uAccentA;
    uniform half4 uAccentB;
    uniform float uIntensity;

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / max(iResolution, float2(1.0, 1.0));
        float wave = sin(uv.x * 3.1 + iTime * 0.65) * 0.08 + cos(uv.x * 1.9 - iTime * 0.45) * 0.05;
        float topGlow = 1.0 - smoothstep(0.0, 0.58 + wave, uv.y);
        float blend = clamp(0.5 + 0.5 * sin(uv.x * 2.4 + iTime * 0.5), 0.0, 1.0);
        half4 tint = mix(uAccentA, uAccentB, half(blend));
        float alpha = clamp(topGlow * uIntensity, 0.0, 0.24);
        return mix(uBaseColor, tint, half(alpha));
    }
"""

@Composable
private fun Modifier.coreFlowSoftHorizonBackdrop(
    baseColor: Color,
    accentA: Color,
    accentB: Color,
    isActive: Boolean,
    dark: Boolean,
): Modifier {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var powerSaveMode by remember(context) {
        mutableStateOf(
            runCatching {
                (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
            }.getOrDefault(false),
        )
    }
    DisposableEffect(context, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            powerSaveMode = runCatching {
                (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
            }.getOrDefault(false)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                powerSaveMode = runCatching {
                    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
                }.getOrDefault(false)
            }
        }
        val registered = runCatching {
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
            true
        }.getOrDefault(false)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (registered) {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    val allowMotion = remember(context, isResumed, powerSaveMode) {
        if (!isResumed || powerSaveMode) {
            false
        } else {
            val animScale = runCatching {
                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            }.getOrDefault(1f)
            animScale > 0f
        }
    }

    val phaseState: State<Float>? = if (allowMotion && isActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val transition = rememberInfiniteTransition(label = "coreflow_soft_horizon")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "horizon_phase",
        )
    } else {
        null
    }

    val intensity = when {
        !isActive -> 0.06f
        dark -> 0.19f
        else -> 0.11f
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(COREFLOW_HORIZON_WAVE_AGSL) }
        val brush = remember(shader) { ShaderBrush(shader) }
        return this.drawWithCache {
            shader.setFloatUniform("iResolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            onDrawBehind {
                shader.setFloatUniform("iTime", phaseState?.value ?: 0.85f)
                shader.setFloatUniform("uBaseColor", baseColor.red, baseColor.green, baseColor.blue, 1f)
                shader.setFloatUniform("uAccentA", accentA.red, accentA.green, accentA.blue, 1f)
                shader.setFloatUniform("uAccentB", accentB.red, accentB.green, accentB.blue, 1f)
                shader.setFloatUniform("uIntensity", intensity)
                drawRect(brush = brush)
            }
        }
    }

    return this.background(
        Brush.verticalGradient(
            colors = listOf(
                accentA.copy(alpha = intensity * 0.7f),
                baseColor,
            ),
        ),
    )
}

@Composable
private fun LiteVitalGaugeColumn(
    label: String,
    value: String,
    progress: Float,
    accent: Color,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.5.dp)
                .clip(CircleShape)
                .background(if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0.08f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(accent),
            )
        }
    }
}

@Composable
private fun LiteProtectionRow(
    title: String,
    detail: String,
    active: Boolean,
    accent: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(
                    if (active) accent.copy(alpha = 0.14f) else MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (active) accent else Color(0xFF8E8E93)),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = detail,
                fontSize = 11.5.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


