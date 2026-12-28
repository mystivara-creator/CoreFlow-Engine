package io.coreflow.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import io.coreflow.AppPreferences
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowUpdateChecker
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Backup
import top.yukonga.miuix.kmp.icon.extended.File
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.HorizontalSplit
import top.yukonga.miuix.kmp.icon.extended.Import
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Share
import top.yukonga.miuix.kmp.icon.extended.Theme
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.icon.extended.Translate
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale

@Composable
fun SystemTab(
    strings: AppStrings,
    status: CoreFlowManager.DaemonStatus?,
    updateReport: CoreFlowUpdateChecker.UpdateCheckReport?,
    updateBusy: Boolean,
    journalText: String?,
    selfAuditReport: CoreFlowManager.SelfAuditReport?,
    auditBusy: Boolean,
    busy: Boolean,
    isRefreshing: Boolean,
    themeModeIndex: Int,
    pollIntervalIndex: Int,
    languageIndex: Int,
    floatingNavBar: Boolean,
    navBadgesEnabled: Boolean,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenTrustedUrl: (String) -> Unit,
    onThemeModeChange: (Int) -> Unit,
    onPollIntervalChange: (Int) -> Unit,
    onLanguageChange: (Int) -> Unit,
    onFloatingNavBarChange: (Boolean) -> Unit,
    onNavBadgesChange: (Boolean) -> Unit,
    onExportProfile: () -> Unit,
    onImportProfile: () -> Unit,
    neuralModelInfo: CoreFlowManager.InstalledNeuralModelInfo = CoreFlowManager.InstalledNeuralModelInfo(),
    onImportCfw2: () -> Unit = {},
    onRemoveCfw2: () -> Unit = {},
    graphicsStackState: io.coreflow.GraphicsApiController.GraphicsStackState? = null,
    onRefreshGraphicsStack: () -> Unit = {},
    onSetHwuiRenderer: (String) -> Unit = {},
    onToggleGlobalAngle: (Boolean) -> Unit = {},
    onFlushShaderCache: () -> Unit = {},
    onResetGraphicsStack: () -> Unit = {},
    proMode: Boolean = false,
    onToggleProMode: (Boolean) -> Unit = {},
    onOpenStudio: () -> Unit = {},
    glassStyleIndex: Int = 0,
    advancedTextures: Boolean = true,
    onGlassStyleChange: (Int) -> Unit = {},
    onAdvancedTexturesChange: (Boolean) -> Unit = {},
    onRunSelfAudit: () -> Unit,
    onShareSelfAudit: (String) -> Unit,
    onLoadJournal: () -> Unit,
    onShareDiag: () -> Unit,
    onResetOemMap: () -> Unit,
    onRollback: () -> Unit,
    onOpenAbout: () -> Unit,
    notifGamingEnabled: Boolean = true,
    notifSecurityEnabled: Boolean = true,
    notifThermalEnabled: Boolean = true,
    notifLearningEnabled: Boolean = true,
    onToggleNotifGaming: (Boolean) -> Unit = {},
    onToggleNotifSecurity: (Boolean) -> Unit = {},
    onToggleNotifThermal: (Boolean) -> Unit = {},
    onToggleNotifLearning: (Boolean) -> Unit = {},
    onToggleAutoGamingThermalBypass: (Boolean) -> Unit = {},
    onToggleAutoDisableConflicts: (Boolean) -> Unit = {},
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val greenInk = IosPalette.green(dark)
    val indigoInk = IosPalette.indigo(dark)
    val orangeInk = IosPalette.orange(dark)
    val redInk = IosPalette.red(dark)
    val tealInk = IosPalette.teal(dark)
    val purpleInk = IosPalette.purple(dark)
    val grayInk = IosPalette.gray(dark)
    var confirmRollback by remember { mutableStateOf(false) }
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
            // Dual-Source CFAE Update Center (Module + Companion APK + Pending Public Release Guard)
            item { IosSectionHeader(title = strings.sectionUpdateCenter) }
            item {
                UpdateCenterCard(
                    strings = strings,
                    status = status,
                    report = updateReport,
                    checking = updateBusy,
                    onCheckNow = onCheckUpdates,
                    onOpenTrustedUrl = onOpenTrustedUrl,
                )
            }

            // Simple / Pro Experience Mode & CoreFlow Studio Guide
            item {
                IosSectionHeader(
                    title = if (strings.isIndonesian) "Tampilan & Panduan" else "Experience & Guide",
                )
            }
            item {
                IosGroupedCard {
                    IosSwitchRow(
                        title = if (strings.isIndonesian) "Mode Pro (Tampilan Teknis)" else "Pro Mode (Technical View)",
                        summary = if (strings.isIndonesian) {
                            "Tampilkan metrik kernel lengkap, Graphics API Studio, dan alat audit"
                        } else {
                            "Show full kernel metrics, Graphics API Studio, and audit tools"
                        },
                        checked = proMode,
                        onCheckedChange = onToggleProMode,
                        leadingIcon = { IosIconBadge(MiuixIcons.Layers, tint = purpleInk) },
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosDisclosureRow(
                        title = "CoreFlow Studio",
                        summary = if (strings.isIndonesian) {
                            "Panduan santai tiap fitur CoreFlow dengan status langsung dari HP-mu"
                        } else {
                            "Plain-language guide to every CoreFlow feature with live device status"
                        },
                        leadingIcon = { IosIconBadge(MiuixIcons.Info, tint = blueInk) },
                        onClick = onOpenStudio,
                    )
                }
            }

            if (proMode) {
                // Graphics API Studio (Vulkan / SkiaVK / ANGLE / Custom GPU Driver / AGSL Shader)
                item { IosSectionHeader(title = if (strings.isIndonesian) "Studio API Grafis" else "Graphics API Studio") }
                item {
                    GraphicsApiStudioCard(
                        strings = strings,
                        daemonGraphics = status?.graphics,
                        stackState = graphicsStackState,
                        busy = busy,
                        onRefreshStack = onRefreshGraphicsStack,
                        onSetHwuiRenderer = onSetHwuiRenderer,
                        onToggleGlobalAngle = onToggleGlobalAngle,
                        onFlushShaderCache = onFlushShaderCache,
                        onResetToStock = onResetGraphicsStack,
                    )
                }
            }

            // Authentic iOS Display Theme + Extreme Crystal Clear Liquid Glass (Clear / Tinted)
            item {
                IosSectionHeader(
                    title = if (strings.isIndonesian) "Tampilan & Tema" else "Display & Theme",
                )
            }
            item {
                XiaomiHyperOsThemePickerCard(
                    isIndonesian = strings.isIndonesian,
                    themeModeIndex = themeModeIndex,
                    onThemeModeChange = onThemeModeChange,
                )
            }
            item {
                IosSectionHeader(
                    title = "Liquid Glass",
                )
            }
            item {
                XiaomiHyperOsGlassStyleCard(
                    isIndonesian = strings.isIndonesian,
                    advancedTextures = advancedTextures,
                    glassStyleIndex = glassStyleIndex,
                    onAdvancedTexturesChange = onAdvancedTexturesChange,
                    onGlassStyleChange = onGlassStyleChange,
                )
            }

            // App Preferences & Navigation
            item { IosSectionHeader(title = strings.sectionAppSettings) }
            item {
                IosGroupedCard {
                    OverlayDropdownPreference(
                        items = AppPreferences.languageLabels,
                        selectedIndex = languageIndex,
                        title = "Language / Bahasa",
                        summary = "Instant switch between English and Bahasa Indonesia",
                        startAction = { SettingLeadingIcon(MiuixIcons.Translate, tint = blueInk) },
                        onSelectedIndexChange = onLanguageChange,
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    OverlayDropdownPreference(
                        items = AppPreferences.pollIntervalLabels,
                        selectedIndex = pollIntervalIndex,
                        title = if (strings.isIndonesian) "Interval Telemetri" else "Telemetry Refresh Rate",
                        summary = if (strings.isIndonesian) {
                            "Seberapa sering statistik daemon diperbarui saat aplikasi dibuka"
                        } else {
                            "How often live daemon stats update while app is open"
                        },
                        startAction = { SettingLeadingIcon(MiuixIcons.Timer, tint = orangeInk) },
                        onSelectedIndexChange = onPollIntervalChange,
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosSwitchRow(
                        checked = floatingNavBar,
                        onCheckedChange = onFloatingNavBarChange,
                        title = strings.floatingBarTitle,
                        summary = strings.floatingBarSummary,
                        leadingIcon = { IosIconBadge(MiuixIcons.HorizontalSplit, tint = blueInk) },
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosSwitchRow(
                        checked = navBadgesEnabled,
                        onCheckedChange = onNavBadgesChange,
                        title = strings.navBadgesTitle,
                        summary = strings.navBadgesSummary,
                        leadingIcon = { IosIconBadge(MiuixIcons.Layers, tint = redInk) },
                    )
                }
            }

            // Engine Safety & Protection (Root only)
            if (status != null && !status.isNonRootShizuku) {
                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) "Keamanan Mesin & Konflik" else "Engine Safety & Conflicts",
                    )
                }
                item {
                    IosGroupedCard {
                        val bypassVerified = status.batteryPower.bypassHardwareVerified
                        val isChargePause = status.batteryPower.bypassMode == "charge_pause"
                        IosSwitchRow(
                            checked = bypassVerified && status.powerConfig.autoGamingThermalBypass,
                            onCheckedChange = onToggleAutoGamingThermalBypass,
                            title = if (isChargePause) {
                                if (strings.isIndonesian) {
                                    "Jeda Cas Otomatis Gaming ≥39.5°C"
                                } else {
                                    "Auto Gaming Charge Pause (≥39.5°C)"
                                }
                            } else {
                                if (strings.isIndonesian) {
                                    "Bypass Otomatis Gaming ≥39.5°C"
                                } else {
                                    "Auto Gaming Thermal Bypass (≥39.5°C)"
                                }
                            },
                            summary = when {
                                status.batteryPower.bypassSupported && !bypassVerified ->
                                    if (strings.isIndonesian) {
                                        "Belum bisa diaktifkan secara luas — hanya pada perangkat yang sudah diuji langsung oleh pembuat (PARROTPRO)"
                                    } else {
                                        "Not broadly enabled yet — restricted to creator-verified hardware (PARROTPRO) for PMIC & battery safety"
                                    }
                                isChargePause ->
                                    if (strings.isIndonesian) {
                                        "Hentikan pengisian sementara (VBUS Cut) jika gaming + cas mencapai 39.5°C"
                                    } else {
                                        "Temporarily pause charging (VBUS Cut) if gaming + charging reaches 39.5°C"
                                    }
                                else ->
                                    if (strings.isIndonesian) {
                                        "Alihkan daya charger langsung ke sistem saat gaming + cas menyentuh 39.5°C"
                                    } else {
                                        "Route charger power directly to system if gaming + charging reaches 39.5°C"
                                    }
                            },
                            leadingIcon = { IosIconBadge(MiuixIcons.Tune, tint = orangeInk) },
                            enabled = !busy && status.batteryPower.bypassSupported && bypassVerified,
                        )
                        IosInsetDivider(startIndent = 60.dp)
                        IosSwitchRow(
                            checked = status.autoDisableConflicts,
                            onCheckedChange = onToggleAutoDisableConflicts,
                            title = if (strings.isIndonesian) {
                                "Nonaktifkan Otomatis Modul Bentrok"
                            } else {
                                "Auto-Disable Conflicting Modules"
                            },
                            summary = if (strings.isIndonesian) {
                                "Otomatis menonaktifkan modul tuning lain yang terdeteksi bentrok (butuh reboot)"
                            } else {
                                "Automatically disable detected conflicting tuning modules (reboot required)"
                            },
                            leadingIcon = { IosIconBadge(MiuixIcons.Settings, tint = redInk) },
                            enabled = !busy,
                        )
                    }
                }
            }

            // Live 4-Channel Notification Controls (Root & Non-Root parity)
            item {
                IosSectionHeader(
                    title = if (strings.isIndonesian) "Notifikasi Langsung (4 Saluran)" else "Live Notifications (4 Channels)",
                )
            }
            item {
                IosGroupedCard {
                    IosSwitchRow(
                        checked = notifGamingEnabled,
                        onCheckedChange = onToggleNotifGaming,
                        title = if (strings.isIndonesian) "Sesi Gaming" else "Gaming Sessions",
                        summary = if (strings.isIndonesian) {
                            "Info mulai game dan ringkasan FPS/suhu setelah sesi ≥1 menit"
                        } else {
                            "Game start alerts and FPS/thermal summary after ≥1 min sessions"
                        },
                        leadingIcon = { IosIconBadge(MiuixIcons.Home, tint = greenInk) },
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosSwitchRow(
                        checked = notifSecurityEnabled,
                        onCheckedChange = onToggleNotifSecurity,
                        title = if (strings.isIndonesian) "Sovereign Guard & Konflik" else "Sovereign Guard & Conflicts",
                        summary = if (strings.isIndonesian) {
                            "Peringatan TamperBlocked dan modul bentrok (cooldown 5 menit)"
                        } else {
                            "TamperBlocked and conflicting module alerts (5-min cooldown)"
                        },
                        leadingIcon = { IosIconBadge(MiuixIcons.Settings, tint = redInk) },
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosSwitchRow(
                        checked = notifThermalEnabled,
                        onCheckedChange = onToggleNotifThermal,
                        title = if (strings.isIndonesian) "Keamanan Termal & Pengisian" else "Thermal & Charging Safety",
                        summary = if (strings.isIndonesian) {
                            "Thermal Guard (≥42°C), Bypass Charging, dan Night Trickle"
                        } else {
                            "Thermal Guard (≥42°C), Bypass Charging, and Night Trickle"
                        },
                        leadingIcon = { IosIconBadge(MiuixIcons.Timer, tint = orangeInk) },
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosSwitchRow(
                        checked = notifLearningEnabled,
                        onCheckedChange = onToggleNotifLearning,
                        title = if (strings.isIndonesian) "Observasi & Evaluasi Mandiri" else "Observation & Self-Evaluation",
                        summary = if (strings.isIndonesian) {
                            "Status selesai observasi 24–48 jam dan deteksi drift sistem"
                        } else {
                            "24–48h observation completion and self-evaluation drift alerts"
                        },
                        leadingIcon = { IosIconBadge(MiuixIcons.Info, tint = blueInk) },
                    )
                }
            }

            if (proMode) {
            // Profile Backup & Share (SAF with SoC Provenance)
            item { IosSectionHeader(title = strings.sectionProfileTransfer) }
            item {
                IosGroupedCard {
                    IosDisclosureRow(
                        title = strings.exportProfileTitle,
                        summary = strings.exportProfileSummary,
                        leadingIcon = { IosIconBadge(MiuixIcons.Backup, tint = greenInk) },
                        enabled = !busy && status != null,
                        onClick = onExportProfile,
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosDisclosureRow(
                        title = strings.importProfileTitle,
                        summary = strings.importProfileSummary,
                        leadingIcon = { IosIconBadge(MiuixIcons.Import, tint = tealInk) },
                        enabled = !busy,
                        onClick = onImportProfile,
                    )
                }
            }

            // Phase A/B Daemon Neural Model Manager (CFW2 Micro-MLP / Optional ONNX Add-on)
            item { IosSectionHeader(title = strings.sectionNeuralModel) }
            item {
                val activeBackend = status?.let { strings.humanizeAiBackend(it.aiBackend) } ?: "Embedded RLS"
                val modelStatusSummary = buildString {
                    append(if (strings.isIndonesian) "Mesin aktif: $activeBackend" else "Active engine: $activeBackend")
                    if (neuralModelInfo.cfw2Installed) {
                        append(" · equilibrium.cfw2 (${neuralModelInfo.cfw2Bytes} B)")
                    }
                    if (neuralModelInfo.onnxInstalled) {
                        append(" · equilibrium.onnx (${neuralModelInfo.onnxBytes / 1024L} KB)")
                    }
                }
                IosGroupedCard {
                    IosDisclosureRow(
                        title = strings.importCfw2Title,
                        summary = "$modelStatusSummary\n${strings.importCfw2Summary}",
                        leadingIcon = { IosIconBadge(MiuixIcons.File, tint = indigoInk) },
                        enabled = !busy,
                        onClick = onImportCfw2,
                    )
                    if (neuralModelInfo.cfw2Installed) {
                        IosInsetDivider(startIndent = 60.dp)
                        IosDisclosureRow(
                            title = strings.removeCfw2Title,
                            summary = strings.removeCfw2Summary,
                            leadingIcon = { IosIconBadge(MiuixIcons.Layers, tint = orangeInk) },
                            enabled = !busy,
                            onClick = onRemoveCfw2,
                        )
                    }
                }
            }

            // 1-Tap Device Health Self-Audit (v6.2 Cross-Device Readiness Check)
            item { IosSectionHeader(title = strings.sectionSelfAudit) }
            item {
                IosGroupedCard(
                    insideMargin = PaddingValues(18.dp),
                ) {
                    if (selfAuditReport != null) {
                        Text(
                            text = if (selfAuditReport.passedAll) strings.auditPassAll else strings.auditAttention,
                            style = MiuixTheme.textStyles.headline2,
                            color = if (selfAuditReport.passedAll) greenInk else orangeInk,
                        )
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (check in selfAuditReport.checks) {
                                val dotColor = when (check.level) {
                                    CoreFlowManager.AuditLevel.PASS -> greenInk
                                    CoreFlowManager.AuditLevel.WARN -> orangeInk
                                    CoreFlowManager.AuditLevel.FAIL -> redInk
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(dotColor),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = check.title,
                                            style = MiuixTheme.textStyles.body2,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = check.detail,
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IosSecondaryButton(
                                text = if (auditBusy) strings.runningAudit else strings.runSelfAudit,
                                onClick = onRunSelfAudit,
                                enabled = !busy && !auditBusy,
                                height = 42.dp,
                                modifier = Modifier.weight(1f),
                            )
                            IosPrimaryButton(
                                text = strings.shareAudit,
                                onClick = { onShareSelfAudit(selfAuditReport.shareableSummary) },
                                enabled = !busy && !auditBusy,
                                height = 42.dp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Text(
                            text = if (strings.isIndonesian) {
                                "Verifikasi otomatis daemon, Per-TID UClamp, Hz/Frame Pacing, SELinux AVC, CFJ4 & Peta OEM dalam 1 ketukan."
                            } else {
                                "Automatically verifies daemon health, Per-TID UClamp, live Hz/Frame Pacing, SELinux AVC, CFJ4 & OEM Map in 1 tap."
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(12.dp))
                        IosPrimaryButton(
                            text = if (auditBusy) strings.runningAudit else strings.runSelfAudit,
                            onClick = onRunSelfAudit,
                            enabled = !busy && !auditBusy,
                            height = 44.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Persistent OEM-Collaboration Map & Diagnostics
            item { IosSectionHeader(title = strings.sectionCoexistence) }
            item {
                val yielded = status?.oemYieldedPaths.orEmpty()
                val yieldedSet = yielded.toSet()
                val activeContended = status?.contendedPaths.orEmpty().filterNot { it in yieldedSet }
                val headerText = when {
                    activeContended.isNotEmpty() -> "${activeContended.size} Node(s) in Auto-Cooldown Backoff"
                    yielded.isNotEmpty() -> "${strings.oemCooperatingTitle} · ${yielded.size} Yielded"
                    else -> "Zero OEM Contention · Full Ownership"
                }
                val headerColor = when {
                    activeContended.isNotEmpty() -> orangeInk
                    yielded.isNotEmpty() -> MiuixTheme.colorScheme.onSurface
                    else -> greenInk
                }

                IosGroupedCard(
                    insideMargin = PaddingValues(18.dp),
                ) {
                    Text(
                        text = headerText,
                        style = MiuixTheme.textStyles.headline2,
                        color = headerColor,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (activeContended.isEmpty() && yielded.isEmpty()) {
                        Text(
                            text = if (strings.isIndonesian) {
                                "CoreFlow Autonomous Co-Pilot berjalan harmonis bersama OEM tanpa konflik."
                            } else {
                                "CoreFlow Autonomous Co-Pilot is cleanly cooperating with OEM thermal & storage policies."
                            },
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    } else {
                        if (activeContended.isNotEmpty()) {
                            Text(
                                text = activeContended.joinToString("\n"),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = orangeInk,
                            )
                        }
                        if (yielded.isNotEmpty()) {
                            if (activeContended.isNotEmpty()) Spacer(Modifier.height(8.dp))
                            Text(
                                text = strings.oemCooperatingSummary,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = yielded.joinToString("\n"),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(10.dp))
                            IosSecondaryButton(
                                text = strings.resetOemMap,
                                onClick = onResetOemMap,
                                enabled = !busy,
                                height = 42.dp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item {
                IosGroupedCard {
                    IosDisclosureRow(
                        title = "Export & Share Diagnostics (--diag)",
                        summary = "Generate coreflow-diag-v${BuildConfig.VERSION_NAME}.json (Atlas + Status + CFJ4 Journal)",
                        leadingIcon = { IosIconBadge(MiuixIcons.Share, tint = blueInk) },
                        enabled = !busy,
                        onClick = onShareDiag,
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosDisclosureRow(
                        title = "Inspect CFJ4 Baseline Journal",
                        summary = "${status?.baselineNodesSnapshotted ?: 0} OEM sysfs nodes currently held",
                        leadingIcon = { IosIconBadge(MiuixIcons.File, tint = orangeInk) },
                        enabled = !busy,
                        onClick = onLoadJournal,
                    )
                }
            }

            if (!journalText.isNullOrBlank()) {
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = journalText.take(2400),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            }

            // Emergency Recovery
            item { IosSectionHeader(title = strings.sectionRecovery) }
            item {
                IosGroupedCard(
                    insideMargin = PaddingValues(18.dp),
                    onClick = { if (!busy) confirmRollback = !confirmRollback },
                ) {
                    Text(
                        text = "CFJ4 Zero-Trace OEM Rollback",
                        style = MiuixTheme.textStyles.headline2,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Stops CoreFlow actuation and restores every modified sysfs & charging node to its exact factory OEM value.",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (!confirmRollback) {
                        IosSecondaryButton(
                            text = "Restore OEM Baseline",
                            onClick = { confirmRollback = true },
                            enabled = !busy,
                            height = 44.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        IosPrimaryButton(
                            text = "Confirm Rollback Now",
                            onClick = {
                                confirmRollback = false
                                onRollback()
                            },
                            enabled = !busy,
                            height = 44.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Dedicated About Entry (MIUIX × iOS 26/27 Grouped Row)
            item {
                IosGroupedCard {
                    IosDisclosureRow(
                        title = strings.aboutTitle,
                        summary = strings.aboutSummary,
                        valueText = "v${BuildConfig.VERSION_NAME}",
                        leadingIcon = { IosIconBadge(MiuixIcons.Info, tint = grayInk) },
                        onClick = onOpenAbout,
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun UpdateCenterCard(
    strings: AppStrings,
    status: CoreFlowManager.DaemonStatus?,
    report: CoreFlowUpdateChecker.UpdateCheckReport?,
    checking: Boolean,
    onCheckNow: () -> Unit,
    onOpenTrustedUrl: (String) -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val badgeColor = when (report?.state) {
        CoreFlowUpdateChecker.UpdateState.UP_TO_DATE -> IosPalette.green(dark)
        CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE -> blueInk
        CoreFlowUpdateChecker.UpdateState.PENDING_PUBLIC_RELEASE -> IosPalette.orange(dark)
        CoreFlowUpdateChecker.UpdateState.ERROR -> IosPalette.red(dark)
        null -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    val headline = when {
        checking -> strings.updateChecking
        report == null -> if (strings.isIndonesian) {
            "Periksa pembaruan Modul & Companion App dari GitHub resmi"
        } else {
            "Check Module & Companion App updates from official GitHub releases"
        }
        report.state == CoreFlowUpdateChecker.UpdateState.UP_TO_DATE -> strings.updateUpToDate
        report.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE ->
            "${strings.updateAvailable} · v${report.latestVersion}"
        report.state == CoreFlowUpdateChecker.UpdateState.PENDING_PUBLIC_RELEASE ->
            "${strings.updatePendingRelease} (v${report.latestVersion})"
        else -> strings.updateError
    }

    val installedModVer = report?.installedModuleVersion?.takeIf { it.isNotEmpty() }
        ?: status?.version?.takeIf { it.isNotEmpty() }
        ?: "—"
    val installedAppVer = report?.installedAppVersion?.takeIf { it.isNotEmpty() }
        ?: CoreFlowUpdateChecker.normalizeVersion(BuildConfig.VERSION_NAME)

    IosGroupedCard(
        insideMargin = PaddingValues(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
            )
            Text(
                text = headline,
                style = MiuixTheme.textStyles.headline2,
                color = if (report != null) badgeColor else MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))

        UpdateComponentRow(
            label = strings.updateModuleLabel,
            installed = if (installedModVer == "—") "—" else "v$installedModVer",
            latest = report?.latestVersion?.takeIf { it.isNotEmpty() }?.let { "v$it" },
            updateNeeded = report?.moduleUpdateAvailable == true,
            pendingRelease = report?.pendingPublicRelease == true,
            isIndonesian = strings.isIndonesian,
        )
        Spacer(Modifier.height(6.dp))
        UpdateComponentRow(
            label = strings.updateAppLabel,
            installed = "v$installedAppVer",
            latest = report?.latestAppVersion?.takeIf { it.isNotEmpty() }?.let { "v$it" },
            updateNeeded = report?.appUpdateAvailable == true,
            pendingRelease = report?.pendingPublicRelease == true,
            isIndonesian = strings.isIndonesian,
        )

        if (report?.versionSkewDetected == true) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = strings.updateSkewWarning,
                style = MiuixTheme.textStyles.footnote1,
                color = IosPalette.orange(dark),
            )
        }

        if (report?.pendingPublicRelease == true) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = strings.updatePendingHint,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }

        val changelog = report?.changelogSummary?.takeIf {
            it.isNotBlank() && report.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE
        }
        if (changelog != null) {
            var expandedInline by remember(changelog) { mutableStateOf(false) }
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (strings.isIndonesian) "Catatan Perubahan" else "What's New",
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (expandedInline) {
                            if (strings.isIndonesian) "Ringkas" else "Show less"
                        } else {
                            if (strings.isIndonesian) "Lihat semua" else "Expand all"
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.SemiBold,
                        color = blueInk,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedInline = !expandedInline }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                CoreFlowChangelogMarkdown(
                    markdown = changelog,
                    maxItems = if (expandedInline) Int.MAX_VALUE else 3,
                )
            }
        }

        val errMsg = report?.errorMessage?.takeIf {
            it.isNotBlank() && report.state == CoreFlowUpdateChecker.UpdateState.ERROR
        }
        if (errMsg != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = errMsg,
                style = MiuixTheme.textStyles.footnote1,
                color = IosPalette.red(dark),
            )
        }

        Spacer(Modifier.height(12.dp))

        // Direct verified download buttons (only when real public Release assets exist)
        val zipUrl = report?.zipDownloadUrl?.takeIf { report.moduleUpdateAvailable && it.isNotBlank() }
        val apkUrl = report?.apkDownloadUrl?.takeIf { report.appUpdateAvailable && it.isNotBlank() }
        val hasDirectDownload = zipUrl != null || apkUrl != null
        if (hasDirectDownload) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (zipUrl != null) {
                    val sizeTag = formatBytesShort(report?.zipSizeBytes ?: 0L)
                    IosPrimaryButton(
                        text = if (sizeTag.isNotEmpty()) "${strings.updateDownloadModule} ($sizeTag)" else strings.updateDownloadModule,
                        onClick = { onOpenTrustedUrl(zipUrl) },
                        height = 42.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (apkUrl != null) {
                    val sizeTag = formatBytesShort(report?.apkSizeBytes ?: 0L)
                    IosPrimaryButton(
                        text = if (sizeTag.isNotEmpty()) "${strings.updateDownloadApk} ($sizeTag)" else strings.updateDownloadApk,
                        onClick = { onOpenTrustedUrl(apkUrl) },
                        height = 42.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasDirectDownload) {
                IosSecondaryButton(
                    text = if (checking) strings.updateChecking else strings.updateCheckNow,
                    onClick = onCheckNow,
                    enabled = !checking,
                    height = 42.dp,
                    modifier = Modifier.weight(1f),
                )
            } else {
                IosPrimaryButton(
                    text = if (checking) strings.updateChecking else strings.updateCheckNow,
                    onClick = onCheckNow,
                    enabled = !checking,
                    height = 42.dp,
                    modifier = Modifier.weight(1f),
                )
            }
            if (report != null && (report.pendingPublicRelease || report.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE)) {
                IosSecondaryButton(
                    text = strings.updateOpenReleases,
                    onClick = { onOpenTrustedUrl(report.releasePageUrl) },
                    height = 42.dp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun UpdateComponentRow(
    label: String,
    installed: String,
    latest: String?,
    updateNeeded: Boolean,
    pendingRelease: Boolean,
    isIndonesian: Boolean,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (latest != null && updateNeeded) "$installed → $latest" else installed,
                style = MiuixTheme.textStyles.footnote1,
                fontFamily = FontFamily.Monospace,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        val statusText = when {
            latest == null -> if (isIndonesian) "Belum dicek" else "Not checked"
            updateNeeded && pendingRelease -> if (isIndonesian) "Menunggu Rilis" else "Pending"
            updateNeeded -> if (isIndonesian) "Update Ada" else "Update"
            else -> if (isIndonesian) "Mutakhir" else "Latest"
        }
        val statusColor = when {
            latest == null -> MiuixTheme.colorScheme.onSurfaceVariantSummary
            updateNeeded && pendingRelease -> IosPalette.orange(dark)
            updateNeeded -> IosPalette.blue(dark)
            else -> IosPalette.green(dark)
        }
        Text(
            text = statusText,
            style = MiuixTheme.textStyles.footnote1,
            fontWeight = FontWeight.SemiBold,
            color = statusColor,
        )
    }
}

private fun formatBytesShort(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}

@Composable
private fun SettingLeadingIcon(
    icon: ImageVector,
    tint: Color? = null,
) {
    IosIconBadge(
        icon = icon,
        tint = tint,
        modifier = Modifier.padding(end = 12.dp),
    )
}

/**
 * Apple iOS 26/27 Display & Appearance visual theme selector
 * styled inside an iOS concentric grouped card with Liquid Glass toggles.
 */
@Composable
private fun XiaomiHyperOsThemePickerCard(
    isIndonesian: Boolean,
    themeModeIndex: Int,
    onThemeModeChange: (Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val indigoInk = IosPalette.indigo(dark)
    val pinkInk = IosPalette.pink(dark)
    val systemDark = isSystemInDarkTheme()

    val followSystem = themeModeIndex == 0 || themeModeIndex == 1
    val isMonet = themeModeIndex == 0 || themeModeIndex == 4 || themeModeIndex == 5
    val isDarkSelected = when (themeModeIndex) {
        0, 1 -> systemDark
        3, 5 -> true
        else -> false
    }

    IosGroupedCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            XiaomiThemePreviewTile(
                label = if (isIndonesian) "Mode terang" else "Light",
                isDarkPreview = false,
                selected = !isDarkSelected,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onThemeModeChange(if (isMonet) 4 else 2)
                },
                modifier = Modifier.weight(1f),
            )
            XiaomiThemePreviewTile(
                label = if (isIndonesian) "Mode gelap" else "Dark",
                isDarkPreview = true,
                selected = isDarkSelected,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onThemeModeChange(if (isMonet) 5 else 3)
                },
                modifier = Modifier.weight(1f),
            )
        }

        IosInsetDivider(startIndent = 16.dp)
        IosSwitchRow(
            title = if (isIndonesian) "Ikuti tema sistem" else "Automatic",
            summary = if (isIndonesian) {
                "Otomatis menyesuaikan mode terang/gelap sistem"
            } else {
                "Automatically match system light and dark appearance"
            },
            checked = followSystem,
            onCheckedChange = { enabled ->
                if (enabled) {
                    onThemeModeChange(if (isMonet) 0 else 1)
                } else {
                    val next = when {
                        isDarkSelected && isMonet -> 5
                        isDarkSelected -> 3
                        isMonet -> 4
                        else -> 2
                    }
                    onThemeModeChange(next)
                }
            },
            leadingIcon = { IosIconBadge(MiuixIcons.Theme, tint = indigoInk) },
        )
        IosInsetDivider(startIndent = 60.dp)
        IosSwitchRow(
            title = if (isIndonesian) "Warna dinamis Monet" else "Monet dynamic tint",
            summary = if (isIndonesian) {
                "Izinkan sistem menyesuaikan aksen halus dari wallpaper"
            } else {
                "Allow subtle system wallpaper tint adaptation"
            },
            checked = isMonet,
            onCheckedChange = { monetOn ->
                val next = when {
                    followSystem && monetOn -> 0
                    followSystem -> 1
                    isDarkSelected && monetOn -> 5
                    isDarkSelected -> 3
                    monetOn -> 4
                    else -> 2
                }
                onThemeModeChange(next)
            },
            leadingIcon = { IosIconBadge(MiuixIcons.Layers, tint = pinkInk) },
        )
    }
}

@Composable
private fun XiaomiThemePreviewTile(
    label: String,
    isDarkPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val activeInk = IosPalette.blue(dark)
    val inactiveBorder = if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.10f)
    val outerShape = RoundedCornerShape(22.dp)
    val innerShape = RoundedCornerShape(17.dp)

    val canvasBrush = if (isDarkPreview) {
        Brush.verticalGradient(listOf(Color(0xFF0A0D18), Color(0xFF141B2D)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFEAF2FF), Color(0xFFF2F5FA)))
    }
    val mockCardBg = if (isDarkPreview) Color(0xFF1C1C1E) else Color.White
    val mockCardBorder = if (isDarkPreview) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
    val mockLinePrimary = if (isDarkPreview) Color(0xFFE5E5EA).copy(alpha = 0.85f) else Color(0xFF1C1C1E).copy(alpha = 0.78f)
    val mockLineSecondary = if (isDarkPreview) Color(0xFF8E8E93).copy(alpha = 0.55f) else Color(0xFF8E8E93).copy(alpha = 0.50f)

    Column(
        modifier = modifier
            .clip(outerShape)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.06f)
                .clip(outerShape)
                .border(
                    width = if (selected) 2.dp else 0.9.dp,
                    color = if (selected) activeInk else inactiveBorder,
                    shape = outerShape,
                )
                .padding(4.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(innerShape)
                    .background(canvasBrush)
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Miniature Dynamic Island / iOS status pill
                Box(
                    modifier = Modifier
                        .size(width = 30.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(if (isDarkPreview) Color(0xFF2C2C2E) else Color(0xFF1C1C1E).copy(alpha = 0.82f)),
                )
                Spacer(Modifier.height(2.dp))
                repeat(2) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(mockCardBg)
                            .border(0.6.dp, mockCardBorder, RoundedCornerShape(11.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.76f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(mockLinePrimary),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.50f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(mockLineSecondary),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) activeInk else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/**
 * Apple iOS 26 Extreme Crystal Clear Liquid Glass Settings panel (Clear vs Tinted):
 * - Top concentric 26.dp high-contrast monochrome architectural ribbon & geometric grid banner
 *   hosting a live AGSL Liquid Glass capsule with 3 monochrome icons updating instantaneously.
 * - Concentric grouped card with monochrome iOS checkmark rows ("Clear" / "Tinted") + GPU AGSL switch.
 * - Explanatory Apple-style section footnote directly beneath.
 */
@Composable
private fun XiaomiHyperOsGlassStyleCard(
    isIndonesian: Boolean,
    advancedTextures: Boolean,
    glassStyleIndex: Int,
    onAdvancedTexturesChange: (Boolean) -> Unit,
    onGlassStyleChange: (Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val isTinted = glassStyleIndex == 1
    val bannerShape = RoundedCornerShape(26.dp)
    val pillShape = RoundedCornerShape(999.dp)
    val density = LocalDensity.current

    val bannerBackdropLayer = rememberGraphicsLayer()
    var bannerPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var pillPosInRoot by remember { mutableStateOf(Offset.Zero) }
    var previewPillSize by remember { mutableStateOf(IntSize.Zero) }
    var previewActiveSlot by remember { mutableIntStateOf(0) }

    val previewAnimatedSlot by animateFloatAsState(
        targetValue = previewActiveSlot.toFloat(),
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 460f),
        label = "previewGlassSlot",
    )

    // Extreme Crystal Clear Glass optical parameters (matches HyperOsFloatingPillNavBar v3)
    val previewBlurPx = with(density) { (if (isTinted) 22.dp else 3.dp).toPx() }
    val previewRefractPx = with(density) { (if (isTinted) 4.dp else 22.dp).toPx() }
    val previewChromaPx = with(density) { (if (isTinted) 0.35.dp else 3.5.dp).toPx() }
    val previewGlassEffect = remember(previewPillSize, previewBlurPx, previewRefractPx, previewChromaPx, isTinted, dark) {
        buildHyperOsGlassRenderEffect(
            sizePx = previewPillSize,
            blurRadiusPx = previewBlurPx,
            refractionPx = previewRefractPx,
            chromaticPx = previewChromaPx,
            isFrostedGlass = isTinted,
            dark = dark,
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Live Pixel-Exact Apple Monochrome Liquid Glass Preview Banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
                .clip(bannerShape)
                .graphicsLayer { alpha = if (advancedTextures) 1f else 0.58f }
                .onGloballyPositioned { coords ->
                    val pos = coords.positionInRoot()
                    if ((pos - bannerPosInRoot).getDistanceSquared() > 0.25f) {
                        bannerPosInRoot = pos
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            AppleLiquidGlassBannerArtwork(
                dark = dark,
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        if (advancedTextures && size.width >= 1f && size.height >= 1f) {
                            bannerBackdropLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(bannerBackdropLayer)
                        } else {
                            drawContent()
                        }
                    },
            )

            // Floating Live AGSL Extreme Crystal Clear Liquid Glass Capsule Preview
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .height(58.dp)
                    .clip(pillShape)
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        if ((pos - pillPosInRoot).getDistanceSquared() > 0.25f) {
                            pillPosInRoot = pos
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (advancedTextures) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { if (it != previewPillSize) previewPillSize = it }
                            .graphicsLayer {
                                clip = true
                                renderEffect = previewGlassEffect
                            }
                            .drawWithContent {
                                if (bannerBackdropLayer.size.width > 0 && bannerBackdropLayer.size.height > 0) {
                                    translate(
                                        left = bannerPosInRoot.x - pillPosInRoot.x,
                                        top = bannerPosInRoot.y - pillPosInRoot.y,
                                    ) {
                                        drawLayer(bannerBackdropLayer)
                                    }
                                }
                            },
                    )
                }

                // Optical material veil + blazing diagonal dual-corner Fresnel specular rim
                val veilBrush = when {
                    !advancedTextures -> Brush.verticalGradient(
                        listOf(
                            if (dark) Color(0xFF1F2024).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.92f),
                            if (dark) Color(0xFF17181B).copy(alpha = 0.90f) else Color(0xFFF2F2F7).copy(alpha = 0.90f),
                        ),
                    )
                    isTinted && dark -> Brush.verticalGradient(
                        listOf(Color(0xFF1C1C1E).copy(alpha = 0.68f), Color(0xFF121214).copy(alpha = 0.64f)),
                    )
                    isTinted -> Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.66f), Color(0xFFF2F2F7).copy(alpha = 0.58f)),
                    )
                    dark -> Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.16f), Color(0xFF0A0A0C).copy(alpha = 0.22f)),
                    )
                    else -> Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.05f)),
                    )
                }
                val rimBrush = Brush.linearGradient(
                    0.00f to Color.White.copy(alpha = if (dark) (if (isTinted) 0.34f else 0.72f) else 0.98f),
                    0.40f to Color.White.copy(alpha = if (dark) 0.08f else (if (isTinted) 0.34f else 0.42f)),
                    0.66f to Color.White.copy(alpha = if (dark) 0.07f else 0.24f),
                    1.00f to Color.White.copy(alpha = if (dark) (if (isTinted) 0.22f else 0.48f) else 0.86f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(veilBrush)
                        .border(if (isTinted) 0.9.dp else 1.25.dp, rimBrush, pillShape),
                )

                // Interactive 3-icon strip with spring-animated Liquid Glass active droplet
                val activePreviewInk = IosPalette.blue(dark)
                val mutedTint = if (dark) Color.White.copy(alpha = 0.72f) else Color(0xFF111113).copy(alpha = 0.65f)
                val previewIcons = remember { listOf(MiuixIcons.Home, MiuixIcons.Tune, MiuixIcons.Settings) }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 5.dp, vertical = 5.dp),
                ) {
                    val slotW = maxWidth / previewIcons.size
                    val slotWPx = (constraints.maxWidth.toFloat() / previewIcons.size).coerceAtLeast(1f)

                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset { IntOffset(x = (previewAnimatedSlot * slotWPx).roundToInt(), y = 0) }
                            .size(width = slotW, height = 48.dp)
                            .clip(pillShape)
                            .background(
                                Brush.verticalGradient(
                                    colors = if (dark) {
                                        listOf(
                                            Color.White.copy(alpha = if (isTinted) 0.22f else 0.24f),
                                            Color.White.copy(alpha = 0.06f),
                                            Color.White.copy(alpha = 0.16f),
                                        )
                                    } else {
                                        listOf(
                                            Color.White.copy(alpha = if (isTinted) 0.78f else 0.48f),
                                            Color.White.copy(alpha = if (isTinted) 0.42f else 0.16f),
                                            Color.White.copy(alpha = if (isTinted) 0.64f else 0.36f),
                                        )
                                    },
                                ),
                            )
                            .border(
                                width = 1.15.dp,
                                brush = Brush.linearGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.68f else 0.98f),
                                    0.44f to Color.White.copy(alpha = if (dark) 0.14f else 0.34f),
                                    1.00f to Color.White.copy(alpha = if (dark) 0.40f else 0.84f),
                                ),
                                shape = pillShape,
                            ),
                    )

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        previewIcons.forEachIndexed { idx, iconVec ->
                            val isSelected = previewActiveSlot == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(pillShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) {
                                        if (!isSelected) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            previewActiveSlot = idx
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = iconVec,
                                    contentDescription = null,
                                    tint = if (isSelected) activePreviewInk else mutedTint,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Apple iOS 26/27 Checkmark Selection Card (Clear / Tinted + Advanced Textures)
        IosGroupedCard {
            IosCheckmarkRow(
                title = "Clear",
                selected = glassStyleIndex == 0,
                enabled = true,
                dimmed = !advancedTextures,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (!advancedTextures) onAdvancedTexturesChange(true)
                    onGlassStyleChange(0)
                },
            )
            IosInsetDivider(startIndent = 16.dp)
            IosCheckmarkRow(
                title = "Tinted",
                selected = glassStyleIndex == 1,
                enabled = true,
                dimmed = !advancedTextures,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (!advancedTextures) onAdvancedTexturesChange(true)
                    onGlassStyleChange(1)
                },
            )
            IosInsetDivider(startIndent = 16.dp)
            IosSwitchRow(
                title = if (isIndonesian) "Tekstur lanjutan (GPU AGSL)" else "Advanced textures (GPU AGSL)",
                summary = if (isIndonesian) {
                    "Aktifkan refraksi kaca cair real-time dan efek blur tepi saat menggulir"
                } else {
                    "Enable real-time Liquid Glass refraction and scroll edge blur"
                },
                checked = advancedTextures,
                onCheckedChange = { enabled ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onAdvancedTexturesChange(enabled)
                },
                leadingIcon = { IosIconBadge(MiuixIcons.Theme, tint = IosPalette.teal(dark)) },
            )
        }

        // Apple-style explanatory footnote
        IosSectionFooter(
            text = if (isIndonesian) {
                "Clear lebih jernih dan membiaskan konten di bawahnya secara dramatis layaknya lensa kaca cair. Tinted menambah opasitas untuk kontras lebih tinggi."
            } else {
                "Clear is crystal-transparent, dramatically refracting the content beneath like a curved glass lens. Tinted increases opacity for higher contrast."
            },
        )
    }
}

/**
 * Luminous Apple iOS 26/27 Sapphire-Cyan-Indigo Glass Wave Wallpaper Backdrop for the live preview.
 * High-contrast fluid gradients and crisp studio grid lines maximize visible Snell edge bending,
 * convex lens magnification, and RGB prism dispersion inside the live glass pill.
 */
@Composable
private fun AppleLiquidGlassBannerArtwork(
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Nothing Phone Monochrome Industrial backdrop
        drawRect(
            brush = Brush.linearGradient(
                colors = if (dark) {
                    listOf(Color(0xFF080808), Color(0xFF141414), Color(0xFF0A0A0A))
                } else {
                    listOf(Color(0xFFECECEC), Color(0xFFF7F7F7), Color(0xFFE3E3E3))
                },
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
        )
        // Precision Swiss architectural grid lines
        val gridColor = if (dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.07f)
        val step = 18.dp.toPx()
        var gx = step * 0.5f
        while (gx < w) {
            drawLine(color = gridColor, start = Offset(gx, 0f), end = Offset(gx, h), strokeWidth = 1f)
            gx += step
        }
        var gy = step * 0.5f
        while (gy < h) {
            drawLine(color = gridColor, start = Offset(0f, gy), end = Offset(w, gy), strokeWidth = 1f)
            gy += step
        }

        // Monochrome brushed titanium wave
        val topWave = Path().apply {
            moveTo(-w * 0.05f, h * 0.24f)
            cubicTo(w * 0.28f, -h * 0.08f, w * 0.56f, h * 0.58f, w * 1.06f, h * 0.16f)
            lineTo(w * 1.06f, h * 0.62f)
            cubicTo(w * 0.62f, h * 0.88f, w * 0.28f, h * 0.30f, -w * 0.05f, h * 0.60f)
            close()
        }
        drawPath(
            path = topWave,
            brush = Brush.linearGradient(
                colors = if (dark) {
                    listOf(Color(0xFF262626), Color(0xFF454545), Color(0xFF1C1C1C))
                } else {
                    listOf(Color(0xFFC8C8C8), Color(0xFF9E9E9E), Color(0xFFD6D6D6))
                },
                start = Offset(0f, h * 0.10f),
                end = Offset(w, h * 0.85f),
            ),
        )
        // High-contrast obsidian/silver diagonal swoop
        val deepArc = Path().apply {
            moveTo(w * 0.10f, h * 1.08f)
            cubicTo(w * 0.34f, h * 0.38f, w * 0.66f, h * 0.64f, w * 0.94f, -h * 0.10f)
        }
        drawPath(
            path = deepArc,
            brush = Brush.linearGradient(
                colors = if (dark) {
                    listOf(Color(0xFF1F1F1F), Color(0xFFD4D4D4), Color(0xFF3A3A3A))
                } else {
                    listOf(Color(0xFF2B2B2B), Color(0xFF707070), Color(0xFFCFCFCF))
                },
                start = Offset(w * 0.10f, h),
                end = Offset(w * 0.94f, 0f),
            ),
            style = Stroke(width = h * 0.18f, cap = StrokeCap.Round),
        )
        // Signature Nothing Red razor highlight arc
        val glowArc = Path().apply {
            moveTo(-w * 0.04f, h * 0.82f)
            cubicTo(w * 0.32f, h * 0.46f, w * 0.66f, h * 0.90f, w * 1.04f, h * 0.44f)
        }
        drawPath(
            path = glowArc,
            color = IosPalette.nothingRed.copy(alpha = if (dark) 0.78f else 0.72f),
            style = Stroke(width = h * 0.055f, cap = StrokeCap.Round),
        )
    }
}


