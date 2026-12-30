package io.coreflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowUpdateChecker
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale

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
    val alertRed = IosPalette.red(dark)
    val warnOrange = IosPalette.orange(dark)
    val okGreen = IosPalette.green(dark)
    val primaryBlue = MiuixTheme.colorScheme.primary
    val onSurface = MiuixTheme.colorScheme.onSurface
    val summaryInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val haptic = LocalHapticFeedback.current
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
                top = contentPadding.calculateTopPadding() + 4.dp,
                bottom = contentPadding.calculateBottomPadding() + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (privilegeMode == CoreFlowManager.PrivilegeMode.LOCAL_READONLY) {
                item(key = "non_root_connect") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = if (strings.isIndonesian) {
                                "Hubungkan $shizukuProviderLabel"
                            } else {
                                "Connect $shizukuProviderLabel"
                            },
                            style = MiuixTheme.textStyles.headline1,
                            color = onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (shizukuBinderAlive) {
                                if (strings.isIndonesian) {
                                    "Layanan $shizukuProviderLabel aktif. Izinkan akses UID 2000 untuk telemetri nyata, Game Mode adaptif, dan optimasi ART."
                                } else {
                                    "$shizukuProviderLabel service is running. Authorize UID 2000 access for live telemetry, adaptive Game Mode, and ART optimization."
                                }
                            } else {
                                if (strings.isIndonesian) {
                                    "Root tidak terdeteksi. Aktifkan Shizuku / AxManager via Wireless Debugging, atau berikan izin Root untuk kendali kernel penuh."
                                } else {
                                    "No Root detected. Start Shizuku / AxManager via Wireless Debugging, or grant Root for full kernel control."
                                }
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = summaryInk,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TextButton(
                                text = if (strings.isIndonesian) "Cek Ulang" else "Retry",
                                onClick = onRefresh,
                                modifier = Modifier.weight(0.75f),
                            )
                            TextButton(
                                text = if (shizukuBinderAlive) {
                                    if (strings.isIndonesian) "Izinkan" else "Authorize"
                                } else {
                                    if (strings.isIndonesian) "Hubungkan" else "Connect"
                                },
                                onClick = onConnectShizuku,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1.25f),
                            )
                        }
                    }
                }
            } else if (privilegeMode == CoreFlowManager.PrivilegeMode.SHIZUKU_AXMANAGER) {
                item(key = "non_root_active") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    ) {
                        BasicComponent(
                            title = "${status?.privilegeProviderLabel ?: shizukuProviderLabel} · UID 2000",
                            summary = if (strings.isIndonesian) {
                                "Mode Non-Root aktif · Game Mode adaptif, ART & telemetri nyata (kontrol kernel perlu Root)"
                            } else {
                                "Non-Root active · Adaptive Game Mode, ART & live telemetry (kernel controls require Root)"
                            },
                        )
                    }
                }
            } else if (lastError != null) {
                item(key = "daemon_error") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    ) {
                        BasicComponent(
                            title = if (strings.isIndonesian) "Koneksi Daemon" else "Daemon Connection",
                            summary = lastError,
                            onClick = onRefresh,
                        )
                    }
                }
            }

            if (status != null && (status.systemLearning.active || status.systemLearning.steps.isNotEmpty())) {
                item(key = "system_learning") {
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
                item(key = "update_banner") {
                    val titleText = if (updateReport.pendingPublicRelease) {
                        "${strings.updatePendingRelease} · v${updateReport.latestVersion}"
                    } else {
                        "${strings.updateAvailable} · v${updateReport.latestVersion}"
                    }
                    val detailText = buildList {
                        if (updateReport.moduleUpdateAvailable) add(strings.updateModuleLabel)
                        if (updateReport.appUpdateAvailable) add(strings.updateAppLabel)
                    }.joinToString(" + ").ifBlank {
                        if (strings.isIndonesian) "Buka Pusat Pembaruan" else "Open Update Center"
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    ) {
                        ArrowPreference(
                            title = titleText,
                            summary = detailText,
                            onClick = onOpenUpdateCenter,
                        )
                    }
                }
            }

            if (!proMode) {
                item(key = "lite_hero") {
                    val isRunning = status?.isRunning == true
                    val isPaused = status?.inspectionMode == true
                    val isThermalGuard = status?.thermalGuardActive == true
                    val isGaming = isRunning && !isPaused && status?.mode.equals("GAMING", ignoreCase = true)

                    val statusDot = when {
                        !isRunning -> alertRed
                        isPaused || isThermalGuard -> warnOrange
                        else -> okGreen
                    }
                    val regimeTag = when {
                        !isRunning -> if (strings.isIndonesian) "Berhenti" else "Stopped"
                        isPaused -> if (strings.isIndonesian) "Mode Pabrik" else "Stock"
                        isThermalGuard -> if (strings.isIndonesian) "Penjaga Suhu" else "Thermal"
                        isGaming -> "Gaming"
                        else -> if (strings.isIndonesian) "Otonom" else "Autonomous"
                    }
                    val heroTitle = when {
                        status == null -> if (strings.isIndonesian) "Menyiapkan CoreFlow..." else "Connecting..."
                        !isRunning -> if (strings.isIndonesian) "CoreFlow Berhenti" else "CoreFlow Stopped"
                        isPaused -> if (strings.isIndonesian) "Berjalan di Mode Pabrik" else "Running in Stock Mode"
                        isThermalGuard -> if (strings.isIndonesian) "Menjaga Suhu Aman" else "Keeping Temperature Safe"
                        isGaming -> if (strings.isIndonesian) "Performa Gaming Stabil" else "Steady Gaming Performance"
                        else -> if (strings.isIndonesian) "Adem & Mulus Otomatis" else "Cool & Smooth Automatically"
                    }
                    val heroSubtitle = when {
                        !isRunning -> if (strings.isIndonesian) {
                            "Aktifkan kembali agar CoreFlow menyeimbangkan suhu, kelancaran, dan daya otomatis."
                        } else {
                            "Start CoreFlow to automatically balance temperature, smoothness, and battery."
                        }
                        isPaused -> if (strings.isIndonesian) {
                            "Semua pengaturan kernel dikembalikan ke standar pabrik sementara."
                        } else {
                            "All kernel tuning is temporarily paused in factory stock mode."
                        }
                        isThermalGuard -> if (strings.isIndonesian) {
                            "Menurunkan beban panas secara halus agar perangkat tetap nyaman."
                        } else {
                            "Gently easing thermal load so your device stays comfortable."
                        }
                        isGaming -> if (strings.isIndonesian) {
                            "Memprioritaskan kestabilan frame dan sentuhan sambil menjaga suhu."
                        } else {
                            "Prioritizing steady frames and touch response while pacing heat."
                        }
                        else -> if (strings.isIndonesian) {
                            "Menyeimbangkan performa di latar belakang tanpa pengaturan manual."
                        } else {
                            "Balancing performance silently in the background without manual setup."
                        }
                    }

                    val socC = status?.socTempCelsius?.takeIf { it > 0f }
                    val tempValue = if (socC != null) String.format(Locale.US, "%.0f°C", socC) else "--"
                    val tempInk = when {
                        socC != null && socC >= 48f -> alertRed
                        socC != null && socC >= 42f -> warnOrange
                        else -> onSurface
                    }
                    val hzValue = "${status?.hardware?.refreshHz ?: 60} Hz"
                    val pwrW = status?.batteryPower?.powerMw?.takeIf { it > 0f }?.div(1000f)
                    val powerValue = if (pwrW != null) String.format(Locale.US, "%.1f W", pwrW) else "--"

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        insideMargin = PaddingValues(16.dp),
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
                                        .background(statusDot),
                                )
                                Text(
                                    text = heroTitle,
                                    style = MiuixTheme.textStyles.title4,
                                    fontWeight = FontWeight.SemiBold,
                                    color = onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = regimeTag,
                                style = MiuixTheme.textStyles.footnote1,
                                color = summaryInk,
                                maxLines = 1,
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = heroSubtitle,
                            style = MiuixTheme.textStyles.body2,
                            color = summaryInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            HomeStatColumn(
                                label = if (strings.isIndonesian) "Suhu" else "Temp",
                                value = tempValue,
                                valueColor = tempInk,
                                modifier = Modifier.weight(1f),
                            )
                            HomeStatColumn(
                                label = if (strings.isIndonesian) "Layar" else "Display",
                                value = hzValue,
                                valueColor = onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            HomeStatColumn(
                                label = if (strings.isIndonesian) "Daya" else "Power",
                                value = powerValue,
                                valueColor = onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TextButton(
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
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = "Studio",
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenStudio()
                                },
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                item(key = "lite_protections_title") {
                    SmallTitle(
                        text = if (strings.isIndonesian) "Perlindungan Aktif" else "Active Protections",
                    )
                }

                item(key = "lite_protections_card") {
                    val isActive = status?.isRunning == true && status.inspectionMode != true
                    val socC = status?.socTempCelsius?.takeIf { it > 0f }
                    val refreshHz = status?.hardware?.refreshHz ?: 60
                    val pwrW = status?.batteryPower?.powerMw?.takeIf { it > 0f }?.div(1000f)
                    val isThermalNow = isActive && status?.thermalGuardActive == true
                    val isGamingNow = isActive && status?.mode.equals("GAMING", ignoreCase = true)
                    val isBypassNow = status?.batteryPower?.bypassActive == true
                    val smoothEnabled = status?.features?.frameSmoothness ?: true
                    val isChargePauseMode = status?.batteryPower?.bypassMode == "charge_pause"

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    ) {
                        BasicComponent(
                            title = if (strings.isIndonesian) "Penjaga Suhu Adaptif" else "Adaptive Thermal Guard",
                            summary = when {
                                !isActive -> if (strings.isIndonesian) "Menunggu CoreFlow aktif" else "Waiting for CoreFlow"
                                isThermalNow -> if (strings.isIndonesian) "Menurunkan panas secara halus" else "Easing heat smoothly"
                                socC != null -> String.format(Locale.US, "%.0f°C · %s", socC, if (strings.isIndonesian) "Siaga penuh" else "Standing guard")
                                else -> if (strings.isIndonesian) "Memantau sensor otomatis" else "Monitoring sensors"
                            },
                            endActions = {
                                Text(
                                    text = when {
                                        !isActive -> if (strings.isIndonesian) "Mati" else "Off"
                                        isThermalNow -> if (strings.isIndonesian) "Aktif" else "Limiting"
                                        else -> if (strings.isIndonesian) "Siaga" else "Ready"
                                    },
                                    style = MiuixTheme.textStyles.body2,
                                    color = if (isThermalNow) warnOrange else summaryInk,
                                )
                            },
                        )
                        BasicComponent(
                            title = if (strings.isIndonesian) "Kelancaran Layar & Sentuhan" else "Display & Touch Fluidity",
                            summary = when {
                                !isActive -> if (strings.isIndonesian) "Pengaturan bawaan pabrik" else "Stock factory behavior"
                                !smoothEnabled -> if (strings.isIndonesian) "Dimatikan di Kontrol" else "Disabled in Control"
                                isGamingNow -> if (strings.isIndonesian) "Mode Gaming · Frame & sentuhan" else "Gaming · Steady frames & touch"
                                else -> "$refreshHz Hz · ${if (strings.isIndonesian) "Guliran halus" else "Fluid scrolling"}"
                            },
                            endActions = {
                                Text(
                                    text = if (isActive && smoothEnabled) {
                                        if (strings.isIndonesian) "Aktif" else "On"
                                    } else {
                                        if (strings.isIndonesian) "Mati" else "Off"
                                    },
                                    style = MiuixTheme.textStyles.body2,
                                    color = summaryInk,
                                )
                            },
                        )
                        BasicComponent(
                            title = if (strings.isIndonesian) "Efisiensi Daya & Baterai" else "Battery & Power Efficiency",
                            summary = when {
                                !isActive -> if (strings.isIndonesian) "Penghematan otonom nonaktif" else "Autonomous power saving off"
                                isBypassNow && isChargePauseMode -> if (strings.isIndonesian) "Jeda Cas (VBUS Cut) aktif" else "Charge Pause (VBUS Cut) active"
                                isBypassNow -> if (strings.isIndonesian) "Bypass Charging aktif" else "Bypass Charging active"
                                pwrW != null -> String.format(Locale.US, "%.1f W · %s", pwrW, if (strings.isIndonesian) "Otomatis hemat" else "Auto-saving")
                                else -> if (strings.isIndonesian) "Menyesuaikan daya otomatis" else "Balancing power draw"
                            },
                            endActions = {
                                Text(
                                    text = when {
                                        !isActive -> if (strings.isIndonesian) "Mati" else "Off"
                                        isBypassNow -> "Bypass"
                                        else -> if (strings.isIndonesian) "Aktif" else "On"
                                    },
                                    style = MiuixTheme.textStyles.body2,
                                    color = if (isBypassNow) primaryBlue else summaryInk,
                                )
                            },
                        )
                    }
                }

                item(key = "lite_pro_switch") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    ) {
                        ArrowPreference(
                            title = if (strings.isIndonesian) "Mode Pro" else "Pro Mode",
                            summary = if (strings.isIndonesian) {
                                "Telemetri kernel lengkap, grafik termal & CFAE"
                            } else {
                                "Full kernel telemetry, thermal chart & CFAE"
                            },
                            onClick = { onToggleProMode(true) },
                        )
                    }
                }
            } else {
                // Pro Mode: 1. Fresh Sculptural HyperOS 4 Hero Card
                item(key = "pro_hero") {
                    val isRunning = status?.isRunning == true
                    val isPaused = status?.inspectionMode == true
                    val isThermalGuard = status?.thermalGuardActive == true
                    val isBootSettle = status?.bootSettleActive == true ||
                        status?.mode.equals("BOOT_SETTLE", ignoreCase = true)
                    val isSoftRamp = isRunning && !isBootSettle && (status?.bootRampProgress ?: 1f) < 0.99f
                    val dotColor = when {
                        !isRunning -> alertRed
                        isPaused || isThermalGuard -> warnOrange
                        else -> okGreen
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
                            "${if (strings.isIndonesian) "Otonom" else "Autonomous"} · ${pct}%"
                        }
                        else -> status.autonomousRegimeLabel(strings.isIndonesian)
                    }
                    val activeKnobs = status?.semanticKnobsActive ?: 0
                    val discovered = status?.semanticKnobsDiscovered ?: 0
                    val heroSubtitle = status?.foregroundPackage?.takeIf { it.isNotBlank() }
                        ?: status?.hardware?.socModel
                        ?: "CoreFlow Engine"

                    val headroomPct = status?.let { (it.capacityScale * 100f).toInt().coerceIn(0, 100) }
                    val socTemp = status?.socTempCelsius?.takeIf { it >= 0f }
                    val primaryBlue = MiuixTheme.colorScheme.primary
                    val ringColor = when {
                        socTemp != null && socTemp >= 48f -> alertRed
                        socTemp != null && socTemp >= 42f -> warnOrange
                        else -> primaryBlue
                    }
                    val targetSweep = if (socTemp != null) {
                        ((socTemp - 22f) / 38f).coerceIn(0.08f, 1f) * 360f
                    } else {
                        48f
                    }
                    val animatedSweep by animateFloatAsState(
                        targetValue = targetSweep,
                        animationSpec = tween(durationMillis = 520),
                        label = "heroThermalRingSweep",
                    )

                    val bypassSupported =
                        status?.batteryPower?.bypassSupported == true &&
                            status?.batteryPower?.bypassHardwareVerified == true
                    val bypassActive = status?.batteryPower?.bypassActive == true
                    val dividerTint = onSurface.copy(alpha = if (dark) 0.08f else 0.07f)

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        cornerRadius = 22.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Headroom",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = summaryInk,
                                )
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = headroomPct?.toString() ?: "--",
                                        fontSize = 44.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-1.5).sp,
                                        color = onSurface,
                                        lineHeight = 46.sp,
                                    )
                                    if (headroomPct != null) {
                                        Text(
                                            text = "%",
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = summaryInk,
                                            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.5.dp)
                                            .clip(CircleShape)
                                            .background(dotColor),
                                    )
                                    Text(
                                        text = headline,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    text = heroSubtitle,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = summaryInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(Modifier.width(12.dp))

                            // Sculptural Circular Thermal Gauge Ring
                            Box(
                                modifier = Modifier.size(86.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                val trackColor = onSurface.copy(alpha = if (dark) 0.10f else 0.08f)
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val strokePx = 6.5.dp.toPx()
                                    val inset = strokePx / 2f
                                    val arcSize = androidx.compose.ui.geometry.Size(
                                        size.width - strokePx,
                                        size.height - strokePx,
                                    )
                                    val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
                                    drawArc(
                                        color = trackColor,
                                        startAngle = -90f,
                                        sweepAngle = 360f,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                                    )
                                    drawArc(
                                        color = ringColor,
                                        startAngle = -90f,
                                        sweepAngle = animatedSweep,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = Stroke(width = strokePx, cap = StrokeCap.Round),
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = socTemp?.let { String.format(Locale.US, "%.1f°", it) } ?: "--",
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (socTemp != null && socTemp >= 42f) ringColor else onSurface,
                                    )
                                    Text(
                                        text = "SoC",
                                        fontSize = 10.sp,
                                        color = summaryInk,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.75.dp)
                                .background(dividerTint),
                        )
                        Spacer(Modifier.height(10.dp))

                        // Breathable 3-Column Inline Metrics Strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HomeHeroInlineStat(
                                label = "Render",
                                value = status?.let { "${(it.renderPressure * 100f).toInt().coerceIn(0, 100)}%" } ?: "--",
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .width(0.75.dp)
                                    .fillMaxHeight()
                                    .padding(vertical = 2.dp)
                                    .background(dividerTint),
                            )
                            HomeHeroInlineStat(
                                label = "UClamp",
                                value = status?.let { "${it.uclampMin}" } ?: "--",
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .width(0.75.dp)
                                    .fillMaxHeight()
                                    .padding(vertical = 2.dp)
                                    .background(dividerTint),
                            )
                            HomeHeroInlineStat(
                                label = "Co-Pilot",
                                value = if (discovered > 0) "$activeKnobs / $discovered" else "--",
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        val neutralPillBg = onSurface.copy(alpha = if (dark) 0.09f else 0.06f)
                        val primaryTextColor = MiuixTheme.colorScheme.onPrimary
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (isRunning) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(CircleShape)
                                        .background(if (busy) primaryBlue.copy(alpha = 0.55f) else primaryBlue)
                                        .clickable(enabled = !busy) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onTogglePause(!isPaused)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (isPaused) {
                                            if (strings.isIndonesian) "Lanjutkan" else "Resume"
                                        } else {
                                            if (strings.isIndonesian) "Jeda (A/B)" else "Pause (A/B)"
                                        },
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = primaryTextColor,
                                        maxLines = 1,
                                    )
                                }
                                if (bypassSupported) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .clip(CircleShape)
                                            .background(if (bypassActive) primaryBlue else neutralPillBg)
                                            .clickable(enabled = !busy) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onToggleBypass(!status.powerConfig.bypassCharging)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (bypassActive) strings.bypassOn else strings.bypassOff,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (bypassActive) primaryTextColor else onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(CircleShape)
                                        .background(if (!busy && hasRoot == true) primaryBlue else neutralPillBg)
                                        .clickable(enabled = !busy && hasRoot == true) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onStartDaemon()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = strings.startEngine,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (!busy && hasRoot == true) primaryTextColor else summaryInk,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                val conflicts = if (status?.isNonRootShizuku == true) emptyList() else status?.conflictingModules.orEmpty()
                if (conflicts.isNotEmpty()) {
                    item(key = "conflicts_title") {
                        SmallTitle(
                            text = if (strings.isIndonesian) {
                                "Modul Bentrok (${conflicts.size})"
                            } else {
                                "Conflicting Modules (${conflicts.size})"
                            },
                        )
                    }
                    item(key = "conflicts_card") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                        ) {
                            conflicts.forEach { modId ->
                                val confirming = pendingDisableConflict == modId
                                BasicComponent(
                                    title = modId,
                                    summary = if (strings.isIndonesian) {
                                        "Dapat berebut kendali kernel (berlaku setelah reboot)"
                                    } else {
                                        "May conflict over kernel knobs (applies after reboot)"
                                    },
                                    endActions = {
                                        TextButton(
                                            text = if (!confirming) {
                                                if (strings.isIndonesian) "Nonaktifkan" else "Disable"
                                            } else {
                                                if (strings.isIndonesian) "Konfirmasi" else "Confirm"
                                            },
                                            onClick = {
                                                if (!confirming) {
                                                    pendingDisableConflict = modId
                                                } else {
                                                    pendingDisableConflict = null
                                                    onDisableConflict(modId)
                                                }
                                            },
                                            enabled = !busy,
                                            colors = if (confirming) {
                                                ButtonDefaults.textButtonColorsPrimary()
                                            } else {
                                                ButtonDefaults.textButtonColors()
                                            },
                                            insideMargin = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                // 2. Live Temperature & Headroom (Grouped Chart Card directly below Hero)
                val history = status?.history.orEmpty()
                if (history.size >= 2) {
                    item(key = "chart_card") {
                        LiveHeadroomChartCard(
                            history = history,
                            trendLabel = strings.formatTrend(status?.thermalVelocityCpm ?: 0f),
                            isIndonesian = strings.isIndonesian,
                            batteryTempCelsius = status?.batteryPower?.temperatureCelsius,
                        )
                    }
                }

                // 3. Session Impact — Dense, Symmetrical HyperOS 4 Bento Grid
                item(key = "session_card") {
                    val session = status?.session
                    val prereadMb = (status?.prereadBytes ?: 0L) / (1024.0 * 1024.0)
                    val cfjNodes = status?.baselineNodesSnapshotted ?: 0
                    val avgScaleFrac = (session?.avgCapacityScale ?: status?.capacityScale ?: 1f).coerceIn(0f, 1f)
                    val avgScalePct = (avgScaleFrac * 100f).toInt().coerceIn(0, 100)
                    val thermalGuards = session?.thermalGuardEvents ?: 0
                    val activePillars = status?.activePillars ?: 0
                    val avgPeak = if (session != null && session.avgSocTempCelsius >= 0f) {
                        String.format(
                            Locale.US,
                            "%.0f° / %.0f°C",
                            session.avgSocTempCelsius,
                            session.peakSocTempCelsius.coerceAtLeast(session.avgSocTempCelsius),
                        )
                    } else {
                        "--"
                    }
                    val tileBg = onSurface.copy(alpha = if (dark) 0.055f else 0.04f)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = strings.sectionSession,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = summaryInk,
                            modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            // Left Tall Bento Card: Session Uptime & Thermal Stability
                            Card(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                cornerRadius = 20.dp,
                                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column {
                                        Text(
                                            text = if (strings.isIndonesian) "Uptime Sesi" else "Session Uptime",
                                            fontSize = 11.5.sp,
                                            color = summaryInk,
                                            maxLines = 1,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = formatUptime(session?.uptimeSec ?: 0L),
                                            fontSize = 26.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = (-0.6).sp,
                                            color = onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = if (strings.isIndonesian) {
                                                "$avgScalePct% rata-rata headroom"
                                            } else {
                                                "$avgScalePct% avg headroom"
                                            },
                                            fontSize = 11.sp,
                                            color = summaryInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.padding(top = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Thermal Guard",
                                                fontSize = 11.sp,
                                                color = summaryInk,
                                                maxLines = 1,
                                            )
                                            Text(
                                                text = "$thermalGuards",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (thermalGuards > 0) warnOrange else onSurface,
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(CircleShape)
                                                .background(tileBg),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(avgScaleFrac)
                                                    .fillMaxHeight()
                                                    .clip(CircleShape)
                                                    .background(primaryBlue),
                                            )
                                        }
                                    }
                                }
                            }

                            // Right Stacked 2 Compact Bento Cards
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 20.dp,
                                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = "Launch Bursts",
                                        fontSize = 11.5.sp,
                                        color = summaryInk,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "${session?.launchBursts ?: 0}",
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = onSurface,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = String.format(Locale.US, "Pre-Read %.1f MB", prereadMb),
                                        fontSize = 11.sp,
                                        color = summaryInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 20.dp,
                                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = if (strings.isIndonesian) "Rata / Puncak SoC" else "Avg / Peak SoC",
                                        fontSize = 11.5.sp,
                                        color = summaryInk,
                                        maxLines = 1,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = avgPeak,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = if (strings.isIndonesian) {
                                            "$activePillars/4 Pilar Aktif"
                                        } else {
                                            "$activePillars/4 Pillars Active"
                                        },
                                        fontSize = 11.sp,
                                        color = summaryInk,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        // Slim Grouped Integrity Strip
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "OEM Yield · CFJ4 Baseline",
                                    fontSize = 12.sp,
                                    color = summaryInk,
                                    maxLines = 1,
                                )
                                Text(
                                    text = "${status?.oemYieldedNodes ?: 0} yield · ${if (cfjNodes == 0) "OEM" else "$cfjNodes nodes"}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // 4. Unified Physics Engine (Grouped 2x2 Bento Card)
                item(key = "engine_card") {
                    val easCapPct = (status?.easTopAppCapPct ?: 100).coerceIn(20, 100)
                    val easCapText = if (easCapPct < 100) "EAS $easCapPct%" else "EAS Max"
                    val cadenceHz = status?.daemonIntelligence?.awakeCadenceHz ?: 1.0f
                    val cadenceText = if (cadenceHz < 0.55f) {
                        String.format(Locale.US, "%.2f Hz", cadenceHz)
                    } else {
                        String.format(Locale.US, "%.1f Hz", cadenceHz)
                    }

                    val dnaCount = status?.hyperFluid?.appDnaLearned ?: 0
                    val aiBackendCompact = strings.humanizeAiBackendCompact(status?.aiBackend ?: "embedded-rls-mlp")
                    val tm = status?.thermalModel
                    val edp = status?.siliconEdp
                    val cv = status?.causalVerification

                    val budgetText = when {
                        tm?.powerBudgetMw != null -> String.format(Locale.US, "%.2f W", tm.powerBudgetMw / 1000f)
                        tm?.valid == true && tm.sustainablePowerMw != null -> String.format(Locale.US, "%.2f W", tm.sustainablePowerMw / 1000f)
                        tm != null && tm.steps > 0 -> "${tm.confidence}%"
                        else -> "--"
                    }
                    val twinSub = when {
                        tm != null && tm.twinFlushes > 0 -> "Twin ${tm.twinFlushes}× · ${tm.confidence}%"
                        tm != null && tm.valid -> "${tm.confidence}% conf"
                        else -> if (strings.isIndonesian) "Kalibrasi RC" else "RC Learning"
                    }
                    val edpSub = when {
                        edp?.calibrated == true -> String.format(Locale.US, "Knee %.2fx", edp.kneeScale)
                        edp != null && edp.samples > 0 -> "EDP ${edp.populatedBins}/8 bins"
                        else -> "EDP --"
                    }
                    val causalText = if (cv != null) "${cv.effectiveCount} ok · ${cv.bypassedCount} skip" else "--"

                    val sensorRaw = status?.daemonIntelligence?.sensorHealth.orEmpty()
                    val sensorOk = sensorRaw.isBlank() || sensorRaw.equals("healthy", ignoreCase = true)
                    val sensorText = if (sensorOk) {
                        if (strings.isIndonesian) "Sehat" else "Healthy"
                    } else {
                        sensorRaw.replaceFirstChar { it.uppercase() }
                    }
                    val guarded = maxOf(
                        status?.tamperGuard?.guardedNodes ?: 0,
                        status?.tamperGuard?.lockedNodes ?: 0,
                    )
                    val tamperCount = status?.tamperGuard?.totalEvents ?: 0L
                    val guardSub = if (tamperCount > 0L) {
                        if (strings.isIndonesian) "!$tamperCount ditahan" else "!$tamperCount blocked"
                    } else {
                        if (strings.isIndonesian) "$guarded dijaga" else "$guarded guarded"
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 6.dp, end = 4.dp, top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = strings.sectionProfile,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = summaryInk,
                                maxLines = 1,
                            )
                            Text(
                                text = "$easCapText · $cadenceText",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = primaryBlue,
                                maxLines = 1,
                            )
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            insideMargin = PaddingValues(10.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    HomeBentoTile(
                                        label = if (tm?.closedLoopActive == true) "Thermal Twin" else "RC Thermal",
                                        value = budgetText,
                                        subtitle = twinSub,
                                        onClick = {
                                            onOpenDialogue(
                                                if (strings.isIndonesian) "Status suhu & beban sekarang?" else "Current thermal & load status?",
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                    HomeBentoTile(
                                        label = "App DNA · AI",
                                        value = if (strings.isIndonesian) "$dnaCount App" else "$dnaCount Apps",
                                        subtitle = aiBackendCompact,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    HomeBentoTile(
                                        label = "Causal · EDP",
                                        value = causalText,
                                        subtitle = edpSub,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                    HomeBentoTile(
                                        label = if (strings.isIndonesian) "Sensor · Guard" else "Sensors · Guard",
                                        value = sensorText,
                                        subtitle = guardSub,
                                        valueColor = if (sensorOk) onSurface else warnOrange,
                                        subtitleColor = if (tamperCount > 0L) warnOrange else summaryInk,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Quick Access (Compact Grouped Action Card anchored at bottom)
                item(key = "quick_access_card") {
                    val guarded = maxOf(
                        status?.tamperGuard?.guardedNodes ?: 0,
                        status?.tamperGuard?.lockedNodes ?: 0,
                    )
                    val tamperCount = status?.tamperGuard?.totalEvents ?: 0L
                    val guardSub = if (tamperCount > 0L) {
                        if (strings.isIndonesian) "!$tamperCount ditahan · AI" else "!$tamperCount blocked · AI"
                    } else {
                        if (strings.isIndonesian) "$guarded dijaga · AI" else "$guarded guarded · AI"
                    }
                    val tileBg = onSurface.copy(alpha = if (dark) 0.055f else 0.04f)

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(10.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(tileBg)
                                        .clickable { onOpenDialogue(null) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "CFAE Console",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(1.dp))
                                        Text(
                                            text = guardSub,
                                            fontSize = 11.sp,
                                            color = if (tamperCount > 0L) warnOrange else summaryInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = "›",
                                        fontSize = 17.sp,
                                        color = summaryInk.copy(alpha = 0.65f),
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(tileBg)
                                        .clickable(onClick = onOpenStudio)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "CoreFlow Studio",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(1.dp))
                                        Text(
                                            text = if (strings.isIndonesian) "Grafis & Pro" else "Graphics & Pro",
                                            fontSize = 11.sp,
                                            color = summaryInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = "›",
                                        fontSize = 17.sp,
                                        color = summaryInk.copy(alpha = 0.65f),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(tileBg)
                                    .clickable { onToggleProMode(false) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (strings.isIndonesian) "Ganti ke Mode Lite" else "Switch to Lite Mode",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = onSurface.copy(alpha = 0.82f),
                                )
                                Text(
                                    text = "›",
                                    fontSize = 17.sp,
                                    color = summaryInk.copy(alpha = 0.65f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeroInlineStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeBentoTile(
    label: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MiuixTheme.colorScheme.onSurface,
    subtitleColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    onClick: (() -> Unit)? = null,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val tileBg = MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.055f else 0.04f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tileBg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = subtitle,
            fontSize = 11.sp,
            color = subtitleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeStatColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.headline1,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeKeyValueRow(
    title: String,
    value: String,
    valueColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    onClick: (() -> Unit)? = null,
) {
    BasicComponent(
        title = title,
        onClick = onClick,
        endActions = {
            Text(
                text = value,
                style = MiuixTheme.textStyles.body2,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
internal fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color? = null,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val isWarningOrAlert = accent == IosPalette.red(dark) ||
        accent == IosPalette.orange(dark) ||
        accent == IosPalette.nothingRed
    val valueColor = if (isWarningOrAlert && accent != null) {
        accent
    } else {
        MiuixTheme.colorScheme.onSurface
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.055f else 0.038f))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            fontSize = 10.5.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            softWrap = false,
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
