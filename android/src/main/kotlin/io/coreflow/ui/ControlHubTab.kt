package io.coreflow.ui

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon as AndroidIcon
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.CoreFlowBypassTileService
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowOverlayService
import io.coreflow.CoreFlowTileService
import io.coreflow.R
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.HorizontalSplit
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Stopwatch
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale

/**
 * CoreFlow v6.1 Autonomous Co-Pilot Control Hub.
 * Follows the strict "Absent, Not Disabled" principle: hardware controls appear only
 * when CoreFlow Atlas proves the underlying kernel interface exists on this device.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ControlHubTab(
    strings: AppStrings,
    status: CoreFlowManager.DaemonStatus?,
    busy: Boolean,
    isRefreshing: Boolean,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    onToggleFeature: (key: String, label: String, enabled: Boolean) -> Unit,
    onSetPowerControl: (key: String, value: String, msg: String) -> Unit,
    onMessage: (String) -> Unit,
    proMode: Boolean = false,
    onOpenStudio: () -> Unit = {},
    onToggleProMode: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val overlayRunning by CoreFlowOverlayService.running.collectAsState()
    var hudIntervalIdx by rememberSaveable { mutableIntStateOf(1) }
    val hudIntervalLabels = remember { listOf("Fast (1.0s)", "Balanced (1.5s)", "Battery (2.5s)") }
    val hudIntervalValues = remember { listOf(1000L, 1500L, 2500L) }

    val features = status?.features ?: CoreFlowManager.EngineFeatures()
    val powerCfg = status?.powerConfig ?: CoreFlowManager.PowerConfig()
    val batt = status?.batteryPower ?: CoreFlowManager.BatteryPower()
    val mem = status?.memory ?: CoreFlowManager.MemoryInfo()
    val clusters = status?.cpuClusters.orEmpty()
    val zones = status?.thermalZones.orEmpty()

    val chargeLimitOptions = remember { listOf("Off", "80%", "85%", "90%") }
    val chargeLimitValues = remember { listOf(0, 80, 85, 90) }
    val chargeLimitIdx = chargeLimitValues.indexOf(powerCfg.chargeLimitPct).coerceAtLeast(0)
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val greenInk = IosPalette.green(dark)
    val indigoInk = IosPalette.indigo(dark)
    val orangeInk = IosPalette.orange(dark)
    val redInk = IosPalette.red(dark)
    val tealInk = IosPalette.teal(dark)
    val purpleInk = IosPalette.purple(dark)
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
                bottom = contentPadding.calculateBottomPadding() + 26.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!proMode) {
                val activeCount = listOf(
                    features.frameSmoothness,
                    features.thermalPacing,
                    features.storageBurst,
                    features.cameraBoost,
                    features.batteryStepCharging,
                ).count { it }
                val summaryDot = when {
                    activeCount >= 4 -> greenInk
                    activeCount >= 2 -> blueInk
                    else -> orangeInk
                }

                // Compact iOS 26/27 Active Controls Status Pill Card
                item {
                    IosGroupedCard(
                        cornerRadius = 22.dp,
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(summaryDot.copy(alpha = if (dark) 0.16f else 0.10f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(summaryDot),
                                )
                                Text(
                                    text = "$activeCount/5 ${if (strings.isIndonesian) "Aktif" else "Active"}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = summaryDot,
                                    maxLines = 1,
                                )
                            }
                            Text(
                                text = if (activeCount == 5) {
                                    if (strings.isIndonesian) {
                                        "Semua kontrol otomatis aktif"
                                    } else {
                                        "All everyday protections active"
                                    }
                                } else {
                                    if (strings.isIndonesian) {
                                        "Disesuaikan sesuai pilihanmu"
                                    } else {
                                        "Customized to your preferences"
                                    }
                                },
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Group 1: Performance & Fluidity
                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) "Performa & Kelancaran" else "Performance & Fluidity",
                    )
                }
                item {
                    IosGroupedCard {
                        IosSwitchRow(
                            title = if (strings.isIndonesian) "Jaga Layar Tetap Mulus" else "Keep Display Smooth",
                            summary = if (strings.isIndonesian) {
                                "Mengurangi patah-patah saat scroll dan bermain game"
                            } else {
                                "Reduces stutter during scrolling and gaming"
                            },
                            checked = features.frameSmoothness,
                            enabled = !busy,
                            onCheckedChange = { enabled ->
                                onToggleFeature("enable_frame_smoothness", "Smooth Display", enabled)
                            },
                        )
                        IosInsetDivider()
                        IosSwitchRow(
                            title = if (strings.isIndonesian) "Percepat Buka Aplikasi" else "Faster App Launches",
                            summary = if (strings.isIndonesian) {
                                "Menyiapkan aplikasi favorit agar terbuka lebih sigap"
                            } else {
                                "Prepares favorite apps so they open faster"
                            },
                            checked = features.storageBurst,
                            enabled = !busy,
                            onCheckedChange = { enabled ->
                                onToggleFeature("enable_storage_burst", "Fast Launch", enabled)
                            },
                        )
                        IosInsetDivider()
                        IosSwitchRow(
                            title = if (strings.isIndonesian) "Boost Kamera" else "Camera Boost",
                            summary = if (strings.isIndonesian) {
                                "Membuka kamera dan mengambil foto lebih responsif"
                            } else {
                                "Makes camera launch and capture feel snappier"
                            },
                            checked = features.cameraBoost,
                            enabled = !busy,
                            onCheckedChange = { enabled ->
                                onToggleFeature("enable_camera_boost", "Camera Boost", enabled)
                            },
                        )
                    }
                }

                // Group 2: Thermal & Battery Care
                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) "Suhu & Baterai" else "Thermal & Battery",
                    )
                }
                item {
                    IosGroupedCard {
                        IosSwitchRow(
                            title = if (strings.isIndonesian) "Jaga Suhu Tetap Adem" else "Keep Device Cool",
                            summary = if (strings.isIndonesian) {
                                "Menahan panas berlebih secara halus"
                            } else {
                                "Gently paces heat before the device gets warm"
                            },
                            checked = features.thermalPacing,
                            enabled = !busy,
                            onCheckedChange = { enabled ->
                                onToggleFeature("enable_thermal_pacing", "Thermal Care", enabled)
                            },
                        )
                        IosInsetDivider()
                        IosSwitchRow(
                            title = if (strings.isIndonesian) "Jaga Kesehatan Baterai" else "Battery Care",
                            summary = if (strings.isIndonesian) {
                                "Menjaga suhu saat mengisi daya agar baterai awet"
                            } else {
                                "Protects battery temperature during charging"
                            },
                            checked = features.batteryStepCharging,
                            enabled = !busy,
                            onCheckedChange = { enabled ->
                                onToggleFeature("enable_battery_step_charging", "Battery Care", enabled)
                            },
                        )
                        if (batt.bypassSupported) {
                            val simpleBypassVerified = batt.bypassHardwareVerified && status?.isNonRootShizuku != true
                            val simpleChargePause = batt.bypassMode == "charge_pause"
                            IosInsetDivider(startIndent = 60.dp)
                            IosSwitchRow(
                                title = if (simpleChargePause) {
                                    if (strings.isIndonesian) "Jeda Cas saat Gaming (VBUS Cut)" else "Charge Pause in Games (VBUS Cut)"
                                } else {
                                    if (strings.isIndonesian) "Bypass Charging saat Gaming" else "Bypass Charging in Games"
                                },
                                summary = when {
                                    !batt.bypassHardwareVerified ->
                                        if (strings.isIndonesian) {
                                            "Belum bisa diaktifkan secara luas — hanya tersedia pada perangkat yang sudah diuji langsung oleh pembuat (PARROTPRO)"
                                        } else {
                                            "Not broadly enabled yet — restricted to creator-verified hardware (PARROTPRO) for PMIC & battery safety"
                                        }
                                    simpleChargePause ->
                                        if (strings.isIndonesian) {
                                            "Hentikan pengisian saat bermain (mode VBUS Cut: baterai turun perlahan saat dijeda)"
                                        } else {
                                            "Pause charging during games (VBUS Cut mode: battery still drains slowly while paused)"
                                        }
                                    else ->
                                        if (strings.isIndonesian) {
                                            "Alirkan daya langsung dari charger saat bermain agar HP tetap dingin"
                                        } else {
                                            "Route charger power directly during games to keep battery cool"
                                        }
                                },
                                leadingIcon = { IosIconBadge(MiuixIcons.HorizontalSplit, tint = tealInk) },
                                checked = simpleBypassVerified && powerCfg.bypassOnGaming,
                                enabled = !busy && simpleBypassVerified,
                                onCheckedChange = { enabled ->
                                    onSetPowerControl(
                                        "bypass_on_gaming",
                                        if (enabled) "true" else "false",
                                        if (enabled) "Gaming Bypass/Charge Pause enabled" else "Gaming Bypass/Charge Pause disabled",
                                    )
                                },
                            )
                        }
                    }
                }

                // Group 3: Guide & Advanced (iOS 26/27 Grouped Disclosure Rows)
                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) "Panduan & Lanjutan" else "Guide & Advanced",
                    )
                }
                item {
                    IosGroupedCard {
                        IosDisclosureRow(
                            title = "CoreFlow Studio",
                            summary = if (strings.isIndonesian) {
                                "Pelajari cara kerja setiap kontrol dalam 1 menit"
                            } else {
                                "Learn what each control does in 1 minute"
                            },
                            leadingIcon = { IosIconBadge(MiuixIcons.Info, tint = blueInk) },
                            onClick = onOpenStudio,
                        )
                        IosInsetDivider(startIndent = 60.dp)
                        IosDisclosureRow(
                            title = if (strings.isIndonesian) "Buka Mode Pro" else "Switch to Pro Mode",
                            summary = if (strings.isIndonesian) {
                                "Akses klaster CPU, Thermal Zone, dan kontrol hardware lengkap"
                            } else {
                                "Access CPU clusters, Thermal Zones, and full hardware controls"
                            },
                            leadingIcon = { IosIconBadge(MiuixIcons.Tune, tint = indigoInk) },
                            onClick = { onToggleProMode(true) },
                        )
                    }
                }
            } else {
            // 0. Autonomous Co-Pilot Dynamic Subsystem Knobs
            item { IosSectionHeader(title = strings.sectionCopilot) }
            item {
                val discovered = status?.semanticKnobsDiscovered ?: 0
                val active = status?.semanticKnobsActive ?: 0
                val yielded = status?.oemYieldedNodes ?: 0
                val leaves = status?.semanticKnobLeaves.orEmpty()
                val hf = status?.hyperFluid ?: CoreFlowManager.HyperFluidStats()
                val isBootSettle = status?.bootSettleActive == true ||
                    status?.mode.equals("BOOT_SETTLE", ignoreCase = true)
                val rampPct = (((status?.bootRampProgress ?: 1f) * 100f).toInt()).coerceIn(0, 100)
                val isSoftRamp = !isBootSettle && status?.isRunning == true && rampPct < 100

                IosGroupedCard(
                    insideMargin = PaddingValues(16.dp),
                ) {
                    if (isBootSettle || isSoftRamp) {
                        val badgeText = if (isBootSettle) {
                            val sec = (status?.bootSettleDurationSec ?: 0f).toInt().coerceAtLeast(0)
                            if (strings.isIndonesian) {
                                "BOOT_SETTLE · Menenangkan termal pasca-boot (${sec}s · 0 tulis sysfs)"
                            } else {
                                "BOOT_SETTLE · Post-boot thermal calm sanctuary (${sec}s · 0 sysfs writes)"
                            }
                        } else {
                            if (strings.isIndonesian) {
                                "Soft-Start Aktif · Otoritas aktuasi ${rampPct}%"
                            } else {
                                "Soft-Start Active · Actuation authority ${rampPct}%"
                            }
                        }
                        val softAccent = if (isBootSettle) indigoInk else blueInk
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(softAccent.copy(alpha = if (dark) 0.16f else 0.10f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = badgeText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = softAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = "Discovered",
                            value = "$discovered",
                            accent = blueInk,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "Co-Pilot",
                            value = if (isBootSettle) {
                                "Sanctuary"
                            } else if (active > 0) {
                                "$active ${strings.copilotActive}"
                            } else {
                                strings.copilotStandby
                            },
                            accent = if (!isBootSettle && active > 0) greenInk else indigoInk,
                            modifier = Modifier.weight(1.25f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = "OEM Yield",
                            value = "$yielded",
                            accent = if (yielded > 0) orangeInk else tealInk,
                            modifier = Modifier.weight(0.9f).fillMaxHeight(),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val fpsValue = when {
                        hf.measuredFps >= 12f && hf.jankRatio != null -> {
                            val jankPct = (hf.jankRatio * 100f).toInt().coerceIn(0, 100)
                            "${hf.measuredFps.toInt()} FPS · ${jankPct}%"
                        }
                        hf.framePacingAvailable -> "Ready"
                        else -> "RT Proxy"
                    }
                    val fpsAccent = when {
                        hf.jankRatio != null && hf.jankRatio >= 0.05f -> orangeInk
                        else -> greenInk
                    }
                    val dnaValue = String.format(Locale.US, "%d · %.2fx", hf.appDnaLearned, hf.activeAppBias)
                    val thermalEqValue = when {
                        batt.bypassActive && batt.bypassMode == "charge_pause" ->
                            if (strings.isIndonesian) "Jeda Cas" else "Chg Pause"
                        batt.bypassActive -> "Bypass"
                        hf.chargingDamped -> "Chg Damped"
                        else -> "Optimal"
                    }
                    val thermalEqAccent = when {
                        batt.bypassActive -> greenInk
                        hf.chargingDamped -> orangeInk
                        else -> blueInk
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricPill(
                            label = strings.labelFramePacing,
                            value = fpsValue,
                            accent = fpsAccent,
                            modifier = Modifier.weight(1.15f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = strings.labelAppDna,
                            value = dnaValue,
                            accent = purpleInk,
                            modifier = Modifier.weight(1.05f).fillMaxHeight(),
                        )
                        MetricPill(
                            label = strings.labelThermalEq,
                            value = thermalEqValue,
                            accent = thermalEqAccent,
                            modifier = Modifier.weight(0.95f).fillMaxHeight(),
                        )
                    }
                    if (leaves.isNotEmpty()) {
                        var showKnobs by remember { mutableStateOf(false) }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.055f else 0.04f))
                                .clickable { showKnobs = !showKnobs }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (strings.isIndonesian) {
                                    "Node kernel aktif (${leaves.size})"
                                } else {
                                    "Active kernel nodes (${leaves.size})"
                                },
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Text(
                                text = if (showKnobs) "⌃" else "⌄",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        if (showKnobs) {
                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (leaf in leaves.take(12)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.07f else 0.05f))
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = leaf,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 1. CPU & EAS Scheduler Domain
            item { IosSectionHeader(title = strings.sectionCpu) }
            item {
                IosGroupedCard {
                    if (clusters.isNotEmpty()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            for (c in clusters) {
                                val curMhz = if (c.curKhz > 0L) "${c.curKhz / 1000L} MHz" else "--"
                                val rangeMhz = if (c.maxKhz > 0L) "${c.minKhz / 1000L}–${c.maxKhz / 1000L} MHz" else "--"
                                val frac = if (c.maxKhz > 0L && c.curKhz > 0L) {
                                    (c.curKhz.toFloat() / c.maxKhz.toFloat()).coerceIn(0.05f, 1f)
                                } else {
                                    0f
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${c.role.uppercase(Locale.US)} · ${c.governor}",
                                            style = MiuixTheme.textStyles.body2,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "$curMhz  ($rangeMhz)",
                                            fontSize = 11.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                    val barColor = if (frac >= 0.85f) orangeInk else blueInk
                                    UsageBar(fraction = frac, color = barColor)
                                }
                            }
                        }
                        IosInsetDivider()
                    }
                    IosSwitchRow(
                        checked = features.frameSmoothness,
                        onCheckedChange = { onToggleFeature("enable_frame_smoothness", "Frame Smoothness", it) },
                        title = "Per-TID Frame Smoothness",
                        summary = "Closed-loop RenderThread/GameThread UClamp (${status?.uclampMin ?: 0}..${status?.uclampMax ?: 1024})",
                        enabled = !busy,
                    )
                }
            }

            // 2. GPU, Display & Thermal Zones Domain
            item { IosSectionHeader(title = strings.sectionGpuThermal) }
            item {
                IosGroupedCard {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricPill(
                                label = "GPU Model",
                                value = status?.hardware?.gpuModel?.ifBlank { "Devfreq" } ?: "--",
                                accent = purpleInk,
                                modifier = Modifier
                                    .weight(1.25f)
                                    .fillMaxHeight(),
                            )
                            MetricPill(
                                label = "GPU Busy",
                                value = status?.gpuBusyPct?.let { "${it.toInt().coerceIn(0, 100)}%" } ?: "--",
                                accent = indigoInk,
                                modifier = Modifier
                                    .weight(0.8f)
                                    .fillMaxHeight(),
                            )
                            MetricPill(
                                label = "Refresh",
                                value = status?.hardware?.refreshHz?.let { "$it Hz" } ?: "--",
                                accent = blueInk,
                                modifier = Modifier
                                    .weight(0.8f)
                                    .fillMaxHeight(),
                            )
                        }
                        if (zones.isNotEmpty()) {
                            val zonePairs = zones.take(6).chunked(2)
                            for (pair in zonePairs) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    for (z in pair) {
                                        val zColor = when {
                                            z.celsius >= 55f -> redInk
                                            z.celsius >= 45f -> orangeInk
                                            else -> tealInk
                                        }
                                        MetricPill(
                                            label = z.type,
                                            value = String.format(Locale.US, "%.1f°C", z.celsius),
                                            accent = zColor,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                        )
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    IosInsetDivider()
                    IosSwitchRow(
                        checked = features.thermalPacing,
                        onCheckedChange = { onToggleFeature("enable_thermal_pacing", "Thermal Pacing", it) },
                        title = "Rust PID + RLS Thermal Pacing",
                        summary = "Source: ${status?.thermalSource ?: "oem_policy"} · Managed: ${status?.managedEnvelopeNodes ?: 0} nodes",
                        enabled = !busy,
                    )
                }
            }

            // 3. Power & CFJ4 Bypass Charging Domain
            item { IosSectionHeader(title = strings.sectionPower) }
            item {
                IosGroupedCard {
                    if (batt.available) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricPill(
                                label = "Battery",
                                value = batt.capacityPct?.let { "$it%" } ?: batt.status,
                                accent = if (batt.bypassActive) greenInk else blueInk,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            MetricPill(
                                label = "Power",
                                value = if (batt.powerMw > 0f) String.format(Locale.US, "%.1f W", batt.powerMw / 1000f) else "--",
                                accent = orangeInk,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                            MetricPill(
                                label = "Batt Temp",
                                value = batt.temperatureCelsius?.let { String.format(Locale.US, "%.1f°C", it) } ?: "--",
                                accent = if ((batt.temperatureCelsius ?: 0f) >= 42f) orangeInk else tealInk,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                        IosInsetDivider()
                    }

                    val rootOnly = status?.isNonRootShizuku == true
                    // Capability-driven ("Absent, Not Disabled"): show Bypass controls ONLY if kernel supports it
                    if (batt.bypassSupported) {
                        val bypassUnlocked = batt.bypassHardwareVerified && !rootOnly
                        val isChargePause = batt.bypassMode == "charge_pause"
                        if (!batt.bypassHardwareVerified) {
                            Text(
                                text = if (strings.isIndonesian) {
                                    "Fitur Bypass / Jeda Cas belum bisa diaktifkan secara luas — hanya tersedia pada perangkat yang sudah diuji langsung oleh pembuat (PARROTPRO) demi keamanan PMIC & baterai."
                                } else {
                                    "Bypass / Charge Pause is not broadly enabled yet — restricted to hardware directly tested by the creator (PARROTPRO) for PMIC & battery safety."
                                },
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                            IosInsetDivider()
                        }
                        IosSwitchRow(
                            checked = bypassUnlocked && powerCfg.bypassCharging,
                            onCheckedChange = {
                                onSetPowerControl(
                                    "bypass_charging",
                                    if (it) "true" else "false",
                                    if (it) "Bypass/Charge Pause enabled (CFJ4 protected)" else "Bypass/Charge Pause disabled",
                                )
                            },
                            title = if (isChargePause) {
                                if (strings.isIndonesian) "Jeda Cas (VBUS Cut)" else "Charge Pause (VBUS Cut)"
                            } else {
                                "Bypass Charging (Power-Path)"
                            },
                            summary = when {
                                !batt.bypassHardwareVerified ->
                                    if (strings.isIndonesian) {
                                        "Terkunci — hanya aktif pada perangkat yang terverifikasi pembuat (PARROTPRO)"
                                    } else {
                                        "Locked — restricted to creator-verified hardware (PARROTPRO)"
                                    }
                                batt.bypassActive ->
                                    if (isChargePause) {
                                        if (strings.isIndonesian) {
                                            "Aktif (${batt.bypassReason}) — arus VBUS diputus (baterai turun perlahan)"
                                        } else {
                                            "Active (${batt.bypassReason}) — VBUS input cut (battery drains slowly)"
                                        }
                                    } else {
                                        "Active (${batt.bypassReason}) — powering phone directly without heating battery"
                                    }
                                isChargePause ->
                                    if (strings.isIndonesian) {
                                        "Memutus arus masuk VBUS (ideal untuk Batas Cas & jeda panas, bukan 0 mA gaming bypass)"
                                    } else {
                                        "Cuts VBUS input (best for Charge Ceiling & thermal pause, not 0 mA gaming bypass)"
                                    }
                                else ->
                                    "Suspend battery charging while plugged in (zero-trace CFJ4 rollback)"
                            },
                            enabled = !busy && bypassUnlocked,
                        )
                        IosInsetDivider()
                        IosSwitchRow(
                            checked = bypassUnlocked && powerCfg.bypassOnGaming,
                            onCheckedChange = {
                                onSetPowerControl(
                                    "bypass_on_gaming",
                                    if (it) "true" else "false",
                                    if (it) "Auto Bypass/Charge Pause in Games enabled" else "Auto Bypass/Charge Pause in Games disabled",
                                )
                            },
                            title = if (isChargePause) {
                                if (strings.isIndonesian) "Auto Jeda Cas saat Gaming" else "Auto Charge Pause in Gaming"
                            } else {
                                if (strings.isIndonesian) "Auto Bypass saat Gaming" else "Auto Bypass in Gaming Mode"
                            },
                            summary = when {
                                !batt.bypassHardwareVerified ->
                                    if (strings.isIndonesian) {
                                        "Terkunci hingga hardware PMIC perangkat ini diuji langsung oleh pembuat"
                                    } else {
                                        "Locked until this device PMIC is directly verified by the creator"
                                    }
                                isChargePause ->
                                    if (strings.isIndonesian) {
                                        "Hentikan pengisian saat game aktif (mode VBUS Cut: baterai tetap turun perlahan)"
                                    } else {
                                        "Pause charging during active games (VBUS Cut mode: battery still drains slowly)"
                                    }
                                else ->
                                    "Automatically engage bypass charging whenever a game is active"
                            },
                            enabled = !busy && bypassUnlocked,
                        )
                        IosInsetDivider()
                        OverlayDropdownPreference(
                            items = chargeLimitOptions,
                            selectedIndex = if (bypassUnlocked) chargeLimitIdx else 0,
                            title = if (strings.isIndonesian) "Batas Cas Baterai (Charge Ceiling)" else "Battery Charge Ceiling",
                            summary = if (!batt.bypassHardwareVerified) {
                                if (strings.isIndonesian) {
                                    "Terkunci — hanya aktif pada perangkat yang sudah diuji langsung oleh pembuat (PARROTPRO)"
                                } else {
                                    "Locked — restricted to creator-verified hardware (PARROTPRO)"
                                }
                            } else if (strings.isIndonesian) {
                                "Jeda pengisian saat mencapai target % dengan histeresis 3% untuk umur baterai"
                            } else {
                                "Pause charging at target % with 3% hysteresis to extend battery lifespan"
                            },
                            enabled = !busy && bypassUnlocked,
                            onSelectedIndexChange = { idx ->
                                val target = chargeLimitValues[idx]
                                onSetPowerControl(
                                    "charge_limit_pct",
                                    target.toString(),
                                    if (target == 0) "Charge Ceiling disabled" else "Charge Ceiling set to $target%",
                                )
                            },
                        )
                        IosInsetDivider()
                    }
                    val smartSummary = when {
                        rootOnly -> if (strings.isIndonesian) "Memerlukan Root (sysfs power_supply)" else "Root Only (kernel power_supply sysfs)"
                        batt.smartChargingState == "cell_shield_gentle" ->
                            if (strings.isIndonesian) "Degraded-Cell Shield · Arus cas dibatasi lembut (≤1.2A)" else "Degraded-Cell Shield · Gentle charging active (≤1.2A)"
                        batt.smartChargingState == "night_trickle" ->
                            if (strings.isIndonesian) "Night Trickle aktif (23:00–06:00)" else "Night Trickle active (23:00–06:00)"
                        batt.thermalStepActive ->
                            String.format(Locale.US, "Thermal taper active (+%.2f°C/min)", batt.chargingHeatRateCpm)
                        batt.charging && batt.chargingHeatRateCpm > 0.05f ->
                            String.format(Locale.US, "Smart Charging 2.0 · +%.2f°C/min", batt.chargingHeatRateCpm)
                        else ->
                            if (strings.isIndonesian) "Smart Charging 2.0 · Lindungi baterai dari panas & lonjakan arus" else "Smart Charging 2.0 · Protects battery from heat-rate spikes"
                    }
                    if (batt.available) {
                        val cellColor = when (batt.cellHealthGrade) {
                            "critical" -> redInk
                            "degraded" -> orangeInk
                            "aging" -> orangeInk
                            else -> greenInk
                        }
                        val cellBadge = if (batt.degradedCellShield) {
                            "${batt.cellHealthGrade.uppercase(Locale.US)} · SHIELD"
                        } else {
                            batt.cellHealthGrade.uppercase(Locale.US)
                        }
                        val cellMetrics = buildString {
                            if (batt.voltageMv > 0f) append("${batt.voltageMv.toInt()} mV") else append("-- mV")
                            batt.sohPct?.let { append(" · SoH ${it.toInt()}%") }
                            batt.internalResistanceMohm?.let { append(" · R_int ${it.toInt()} mΩ") }
                            if (batt.cellJouleLossMw >= 0.5f) {
                                append(" · Joule ${batt.cellJouleLossMw.toInt()} mW")
                            }
                            if (batt.electrochemicalScaleCap < 0.99f) {
                                append(" · I²R ${(batt.electrochemicalScaleCap * 100f).toInt()}%")
                            }
                            batt.cycleCount?.let { append(" · $it cyc") }
                        }
                        val cellIdentity = buildList {
                            if (batt.batteryTechnology.isNotBlank() &&
                                !batt.batteryTechnology.equals("Unknown", ignoreCase = true)
                            ) {
                                add(batt.batteryTechnology)
                            }
                            when (batt.batteryAuthentic) {
                                "authentic" -> add(if (strings.isIndonesian) "OEM Ori" else "OEM Authentic")
                                "aftermarket" -> add(if (strings.isIndonesian) "Non-OEM · Gantian" else "Aftermarket Cell")
                            }
                            if (batt.batteryModel.isNotBlank()) {
                                add(batt.batteryModel)
                            }
                        }.joinToString(" · ")
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (strings.isIndonesian) "Kesehatan Sel (Brain 7)" else "Battery Cell Health (Brain 7)",
                                    style = MiuixTheme.textStyles.body2,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                BadgeTag(cellBadge, cellColor)
                            }
                            Text(
                                text = cellMetrics,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            if (cellIdentity.isNotEmpty()) {
                                Text(
                                    text = cellIdentity,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = if (batt.batteryAuthentic == "aftermarket") orangeInk else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            if (batt.batteryAuthentic == "aftermarket") {
                                Text(
                                    text = if (strings.isIndonesian) {
                                        "Baterai Non-OEM / gantian terdeteksi (authentic=0): batas termal pengisian diperketat −2.0°C dan arus dibatasi ≤1.5A untuk keamanan sel."
                                    } else {
                                        "Non-OEM / replacement battery detected (authentic=0): charging thermal taper tightened by −2.0°C and capped ≤1.5A for cell safety."
                                    },
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = orangeInk,
                                )
                            }
                            if (batt.degradedCellShield) {
                                Text(
                                    text = if (strings.isIndonesian) {
                                        "Degraded-Cell Shield aktif (${batt.cellHealthReason.replace('_', ' ')}): CoreFlow menahan lonjakan arus, pengisian cepat, dan batas 80% untuk mencegah mati mendadak. Software tidak dapat memperbaiki sel baterai yang kembung secara fisik — segera ganti baterai."
                                    } else {
                                        "Degraded-Cell Shield active (${batt.cellHealthReason.replace('_', ' ')}): CoreFlow limits peak current spikes, fast charging, and caps at 80% to prevent sudden shutdowns. Software cannot repair a physically swollen cell — please replace the battery."
                                    },
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = redInk,
                                )
                            }
                        }
                        IosInsetDivider()
                    }
                    IosSwitchRow(
                        checked = features.batteryStepCharging,
                        onCheckedChange = { onToggleFeature("enable_battery_step_charging", "Smart Charging 2.0", it) },
                        title = "Smart Charging 2.0 Guard",
                        summary = smartSummary,
                        enabled = !busy && !rootOnly,
                    )
                    IosInsetDivider()
                    IosSwitchRow(
                        checked = powerCfg.nightTrickleCharge,
                        onCheckedChange = {
                            onSetPowerControl(
                                "night_trickle_charge",
                                if (it) "true" else "false",
                                if (it) "Night Trickle Charge (23:00–06:00) enabled" else "Night Trickle Charge disabled",
                            )
                        },
                        title = if (strings.isIndonesian) "Pengisian Malam Lembut (23:00–06:00)" else "Night Trickle Charge (23:00–06:00)",
                        summary = if (rootOnly) {
                            if (strings.isIndonesian) "Memerlukan Root" else "Root Only"
                        } else if (strings.isIndonesian) {
                            "Turunkan arus pengisian otomatis saat tidur untuk umur baterai lebih panjang"
                        } else {
                            "Gently steps down charging current overnight to reduce Li-Ion wear"
                        },
                        enabled = !busy && !rootOnly,
                    )
                }
            }

            // 4. Memory & Storage Domain
            item { IosSectionHeader(title = strings.sectionMemStorage) }
            item {
                IosGroupedCard {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (mem.totalBytes > 0L) {
                            val usedGb = (mem.totalBytes - mem.availableBytes).coerceAtLeast(0L) / (1024.0 * 1024.0 * 1024.0)
                            val totGb = mem.totalBytes / (1024.0 * 1024.0 * 1024.0)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("RAM Usage", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
                                Text(
                                    String.format(Locale.US, "%.1f / %.1f GB", usedGb, totGb),
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            UsageBar(fraction = mem.ramUsedFraction, color = indigoInk)
                        }
                        if (mem.swapTotalBytes > 0L) {
                            val usedZ = (mem.swapTotalBytes - mem.swapFreeBytes).coerceAtLeast(0L) / (1024.0 * 1024.0 * 1024.0)
                            val totZ = mem.swapTotalBytes / (1024.0 * 1024.0 * 1024.0)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("ZRAM / Swap", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
                                Text(
                                    String.format(Locale.US, "%.1f / %.1f GB", usedZ, totZ),
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            UsageBar(fraction = mem.zramUsedFraction, color = tealInk)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricPill(
                                label = "CPU PSI",
                                value = status?.cpuPsi?.let { String.format(Locale.US, "%.1f%%", it) } ?: "--",
                                accent = blueInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            MetricPill(
                                label = "Mem PSI",
                                value = status?.memPsi?.let { String.format(Locale.US, "%.1f%%", it) } ?: "--",
                                accent = indigoInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            MetricPill(
                                label = "I/O PSI",
                                value = status?.ioPsi?.let { String.format(Locale.US, "%.1f%%", it) } ?: "--",
                                accent = tealInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        val hf = status?.hyperFluid ?: CoreFlowManager.HyperFluidStats()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricPill(
                                label = "Mem Health",
                                value = "${hf.memoryHealthPct}%",
                                accent = if (hf.memoryHealthPct >= 75) greenInk else orangeInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            MetricPill(
                                label = "Compactions",
                                value = "${hf.idleCompactions}",
                                accent = blueInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            MetricPill(
                                label = "Preloads",
                                value = "${hf.predictivePreloads}",
                                accent = purpleInk,
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                    }
                    val hf = status?.hyperFluid ?: CoreFlowManager.HyperFluidStats()
                    IosInsetDivider()
                    IosSwitchRow(
                        checked = features.storageBurst,
                        onCheckedChange = { onToggleFeature("enable_storage_burst", "Storage Burst", it) },
                        title = "Dynamic ${status?.hardware?.storageType ?: "UFS"} Launch Burst",
                        summary = "Active read-ahead: ${status?.readAheadKb ?: 0} KB · Background I/O isolation",
                        enabled = !busy,
                    )
                    IosInsetDivider()
                    IosSwitchRow(
                        checked = features.memoryGuard,
                        onCheckedChange = { onToggleFeature("enable_memory_guard", "Memory Guard", it) },
                        title = "MGLRU & Smart Pre-Read",
                        summary = if (status?.hardware?.mglruAvailable == true) {
                            "Linux MGLRU active · Working-set anti-stutter guard"
                        } else {
                            "Working-set anti-stutter & posix_fadvise pre-warm"
                        },
                        enabled = !busy,
                    )
                    IosInsetDivider()
                    IosSwitchRow(
                        checked = features.idleCompaction,
                        onCheckedChange = { onToggleFeature("enable_idle_compaction", "Idle Compaction", it) },
                        title = if (strings.isIndonesian) "Anti-Aging Memory Compaction" else "9-Hour Anti-Aging Compaction",
                        summary = if (strings.isIndonesian) {
                            "Defragmentasi RAM otomatis saat layar mati & dingin (< 42°C)"
                        } else {
                            "Proactive RAM defragmentation during cool ScreenOff idle (< 42°C)"
                        },
                        enabled = !busy,
                    )
                    IosInsetDivider()
                    IosSwitchRow(
                        checked = features.predictivePreload,
                        onCheckedChange = { onToggleFeature("enable_predictive_preload", "Predictive Preloader", it) },
                        title = "Rust Predictive App Preloader",
                        summary = if (hf.lastPredictedPackage.isNotBlank()) {
                            "Last pre-warmed: ${hf.lastPredictedPackage}"
                        } else if (strings.isIndonesian) {
                            "Prediksi Markov (<1 KB RAM) menghangatkan APK/SO sebelum dibuka"
                        } else {
                            "Markov predictor (<1 KB RAM) pre-warms APK/SO pages before launch"
                        },
                        enabled = !busy,
                    )
                    IosInsetDivider()
                    IosSwitchRow(
                        checked = features.cameraBoost,
                        onCheckedChange = { onToggleFeature("enable_camera_boost", "Camera Full-Chain", it) },
                        title = if (strings.isIndonesian) "Fast-Launch Kamera & Video Chain" else "Fast-Launch Camera & Video Chain",
                        summary = if (strings.isIndonesian) {
                            "Boost Per-TID UClamp untuk cameraserver, Camera HAL & MediaCodec"
                        } else {
                            "Per-TID UClamp full-chain boost for cameraserver, Camera HAL & MediaCodec"
                        },
                        enabled = !busy,
                    )
                }
            }

            // 5. Floating Game HUD & Quick Settings Tiles
            item { IosSectionHeader(title = strings.sectionHudTiles) }
            item {
                IosGroupedCard {
                    IosSwitchRow(
                        checked = overlayRunning,
                        onCheckedChange = { enable ->
                            if (enable) {
                                if (!Settings.canDrawOverlays(context)) {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    context.startActivity(intent)
                                    onMessage("Enable 'Display over other apps' then toggle HUD on")
                                } else {
                                    CoreFlowOverlayService.start(context, hudIntervalValues[hudIntervalIdx])
                                    onMessage("Real FPS Game HUD started — tap HUD pill to expand Game Panel")
                                }
                            } else {
                                CoreFlowOverlayService.stop(context)
                                onMessage("Floating Game HUD stopped")
                            }
                        },
                        title = "Floating Real FPS Game HUD",
                        summary = "Draggable HUD with live FPS, Temp, Render % & tap-to-expand Game Panel",
                    )
                    IosInsetDivider()
                    OverlayDropdownPreference(
                        items = hudIntervalLabels,
                        selectedIndex = hudIntervalIdx,
                        title = "HUD Polling Rate",
                        onSelectedIndexChange = { newIdx ->
                            hudIntervalIdx = newIdx
                            if (overlayRunning) CoreFlowOverlayService.start(context, hudIntervalValues[newIdx])
                        },
                    )
                    IosInsetDivider()
                    IosDisclosureRow(
                        title = "Pin Quick Settings Tile (Autonomous / Pause)",
                        summary = "1-tap Autonomous ↔ Paused (Stock OEM A/B) toggle with live SoC temp & headroom",
                        onClick = {
                            val sbm = context.getSystemService(StatusBarManager::class.java) ?: return@IosDisclosureRow
                            sbm.requestAddTileService(
                                ComponentName(context, CoreFlowTileService::class.java),
                                context.getString(R.string.qs_tile_label),
                                AndroidIcon.createWithResource(context, R.drawable.ic_coreflow_tile),
                                context.mainExecutor,
                            ) { res ->
                                onMessage(
                                    if (res == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                                        "Autonomous Tile added to Control Center"
                                    } else {
                                        "Autonomous Tile already added or cancelled"
                                    },
                                )
                            }
                        },
                    )
                    if (batt.bypassSupported && batt.bypassHardwareVerified) {
                        IosInsetDivider()
                        IosDisclosureRow(
                            title = if (batt.bypassMode == "charge_pause") {
                                "Pin Quick Settings Tile (Charge Pause)"
                            } else {
                                "Pin Quick Settings Tile (Bypass Charging)"
                            },
                            summary = if (batt.bypassMode == "charge_pause") {
                                "1-tap Charge Pause (VBUS Cut) ON/OFF right from Control Center"
                            } else {
                                "1-tap Bypass Charging ON/OFF right from Control Center"
                            },
                            onClick = {
                                val sbm = context.getSystemService(StatusBarManager::class.java) ?: return@IosDisclosureRow
                                sbm.requestAddTileService(
                                    ComponentName(context, CoreFlowBypassTileService::class.java),
                                    context.getString(R.string.qs_bypass_tile_label),
                                    AndroidIcon.createWithResource(context, R.drawable.ic_bypass_tile),
                                    context.mainExecutor,
                                ) { res ->
                                    onMessage(
                                        if (res == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                                            "Bypass Tile added to Control Center"
                                        } else {
                                            "Bypass Tile already added or cancelled"
                                        },
                                    )
                                }
                            },
                        )
                    }
                }
            }

            item {
                IosSectionHeader(
                    title = if (strings.isIndonesian) "Panduan & Mode" else "Guide & Mode",
                )
            }
            item {
                IosGroupedCard {
                    IosDisclosureRow(
                        title = "CoreFlow Studio",
                        summary = if (strings.isIndonesian) {
                            "Panduan bahasa santai untuk setiap fitur & sensor CoreFlow"
                        } else {
                            "Plain-language guide for every CoreFlow subsystem"
                        },
                        leadingIcon = { IosIconBadge(MiuixIcons.Info, tint = blueInk) },
                        onClick = onOpenStudio,
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosDisclosureRow(
                        title = if (strings.isIndonesian) "Kembali ke Mode Lite" else "Switch to Lite Mode",
                        summary = if (strings.isIndonesian) {
                            "Tampilan ringkas 4 tab tanpa metrik kernel teknis"
                        } else {
                            "Clean 4-tab view without technical kernel telemetry"
                        },
                        leadingIcon = { IosIconBadge(MiuixIcons.Tune, tint = indigoInk) },
                        onClick = { onToggleProMode(false) },
                    )
                }
            }

            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun UsageBar(fraction: Float, color: Color) {
    val clamped = fraction.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)),
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(color),
            )
        }
    }
}

