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
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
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
) {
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
                        leadingIcon = { IosIconBadge(MiuixIcons.Layers, Color(0xFF6366F1)) },
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosDisclosureRow(
                        title = "CoreFlow Studio",
                        summary = if (strings.isIndonesian) {
                            "Panduan santai tiap fitur CoreFlow dengan status langsung dari HP-mu"
                        } else {
                            "Plain-language guide to every CoreFlow feature with live device status"
                        },
                        leadingIcon = { IosIconBadge(MiuixIcons.Info, Color(0xFF0A84FF)) },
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

            // Authentic Xiaomi HyperOS 4 Display Theme + Apple iOS 27 Liquid Glass (Clear / Tinted)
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
                        startAction = { SettingLeadingIcon(MiuixIcons.Translate, Color(0xFF0EA5E9)) },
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
                        startAction = { SettingLeadingIcon(MiuixIcons.Timer, Color(0xFFF59E0B)) },
                        onSelectedIndexChange = onPollIntervalChange,
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosSwitchRow(
                        checked = floatingNavBar,
                        onCheckedChange = onFloatingNavBarChange,
                        title = strings.floatingBarTitle,
                        summary = strings.floatingBarSummary,
                        leadingIcon = { IosIconBadge(MiuixIcons.HorizontalSplit, Color(0xFF0A84FF)) },
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosSwitchRow(
                        checked = navBadgesEnabled,
                        onCheckedChange = onNavBadgesChange,
                        title = strings.navBadgesTitle,
                        summary = strings.navBadgesSummary,
                        leadingIcon = { IosIconBadge(MiuixIcons.Layers, Color(0xFF8B5CF6)) },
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
                        leadingIcon = { IosIconBadge(MiuixIcons.Backup, Color(0xFF10B981)) },
                        enabled = !busy && status != null,
                        onClick = onExportProfile,
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosDisclosureRow(
                        title = strings.importProfileTitle,
                        summary = strings.importProfileSummary,
                        leadingIcon = { IosIconBadge(MiuixIcons.Import, Color(0xFF0A84FF)) },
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
                        leadingIcon = { IosIconBadge(MiuixIcons.File, Color(0xFFA78BFA)) },
                        enabled = !busy,
                        onClick = onImportCfw2,
                    )
                    if (neuralModelInfo.cfw2Installed) {
                        IosInsetDivider(startIndent = 60.dp)
                        IosDisclosureRow(
                            title = strings.removeCfw2Title,
                            summary = strings.removeCfw2Summary,
                            leadingIcon = { IosIconBadge(MiuixIcons.Layers, Color(0xFFF59E0B)) },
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
                            color = if (selfAuditReport.passedAll) Color(0xFF22C55E) else Color(0xFFF59E0B),
                        )
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (check in selfAuditReport.checks) {
                                val dotColor = when (check.level) {
                                    CoreFlowManager.AuditLevel.PASS -> Color(0xFF22C55E)
                                    CoreFlowManager.AuditLevel.WARN -> Color(0xFFF59E0B)
                                    CoreFlowManager.AuditLevel.FAIL -> Color(0xFFEF4444)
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
                            TextButton(
                                text = if (auditBusy) strings.runningAudit else strings.runSelfAudit,
                                onClick = onRunSelfAudit,
                                enabled = !busy && !auditBusy,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = strings.shareAudit,
                                onClick = { onShareSelfAudit(selfAuditReport.shareableSummary) },
                                enabled = !busy && !auditBusy,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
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
                        TextButton(
                            text = if (auditBusy) strings.runningAudit else strings.runSelfAudit,
                            onClick = onRunSelfAudit,
                            enabled = !busy && !auditBusy,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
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
                    activeContended.isNotEmpty() -> Color(0xFFF59E0B)
                    yielded.isNotEmpty() -> Color(0xFF38BDF8)
                    else -> Color(0xFF22C55E)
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
                                color = Color(0xFFF59E0B),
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
                            TextButton(
                                text = strings.resetOemMap,
                                onClick = onResetOemMap,
                                enabled = !busy,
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
                        leadingIcon = { IosIconBadge(MiuixIcons.Share, Color(0xFF38BDF8)) },
                        enabled = !busy,
                        onClick = onShareDiag,
                    )
                    IosInsetDivider(startIndent = 60.dp)
                    IosDisclosureRow(
                        title = "Inspect CFJ4 Baseline Journal",
                        summary = "${status?.baselineNodesSnapshotted ?: 0} OEM sysfs nodes currently held",
                        leadingIcon = { IosIconBadge(MiuixIcons.File, Color(0xFF6366F1)) },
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
                        TextButton(
                            text = "Restore OEM Baseline",
                            onClick = { confirmRollback = true },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        TextButton(
                            text = "Confirm Rollback Now",
                            onClick = {
                                confirmRollback = false
                                onRollback()
                            },
                            enabled = !busy,
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Dedicated About Entry (MIUIX × iOS 27 Grouped Row)
            item {
                IosGroupedCard {
                    IosDisclosureRow(
                        title = strings.aboutTitle,
                        summary = strings.aboutSummary,
                        valueText = "v${BuildConfig.VERSION_NAME}",
                        leadingIcon = { IosIconBadge(MiuixIcons.Info, Color(0xFF0A84FF)) },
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
    val badgeColor = when (report?.state) {
        CoreFlowUpdateChecker.UpdateState.UP_TO_DATE -> Color(0xFF22C55E)
        CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE -> Color(0xFF38BDF8)
        CoreFlowUpdateChecker.UpdateState.PENDING_PUBLIC_RELEASE -> Color(0xFFF59E0B)
        CoreFlowUpdateChecker.UpdateState.ERROR -> Color(0xFFEF4444)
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
                color = Color(0xFFF59E0B),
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
                        color = Color(0xFF0A84FF),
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
                color = Color(0xFFEF4444),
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
                    TextButton(
                        text = if (sizeTag.isNotEmpty()) "${strings.updateDownloadModule} ($sizeTag)" else strings.updateDownloadModule,
                        onClick = { onOpenTrustedUrl(zipUrl) },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (apkUrl != null) {
                    val sizeTag = formatBytesShort(report?.apkSizeBytes ?: 0L)
                    TextButton(
                        text = if (sizeTag.isNotEmpty()) "${strings.updateDownloadApk} ($sizeTag)" else strings.updateDownloadApk,
                        onClick = { onOpenTrustedUrl(apkUrl) },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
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
            TextButton(
                text = if (checking) strings.updateChecking else strings.updateCheckNow,
                onClick = onCheckNow,
                enabled = !checking,
                colors = if (hasDirectDownload) {
                    ButtonDefaults.textButtonColors()
                } else {
                    ButtonDefaults.textButtonColorsPrimary()
                },
                modifier = Modifier.weight(1f),
            )
            if (report != null && (report.pendingPublicRelease || report.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE)) {
                TextButton(
                    text = strings.updateOpenReleases,
                    onClick = { onOpenTrustedUrl(report.releasePageUrl) },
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
            updateNeeded && pendingRelease -> Color(0xFFF59E0B)
            updateNeeded -> Color(0xFF38BDF8)
            else -> Color(0xFF22C55E)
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
    val iconColor = tint ?: MiuixTheme.colorScheme.onSurfaceVariantSummary
    val bgAlpha = if (tint != null) 0.14f else 0.08f
    Box(
        modifier = Modifier
            .padding(end = 12.dp)
            .size(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(iconColor.copy(alpha = bgAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(17.dp),
        )
    }
}

/**
 * Authentic Xiaomi HyperOS 4 Display & Brightness visual theme selector
 * styled inside an iOS 27 concentric grouped card with Liquid Glass toggles.
 */
@Composable
private fun XiaomiHyperOsThemePickerCard(
    isIndonesian: Boolean,
    themeModeIndex: Int,
    onThemeModeChange: (Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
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
                label = if (isIndonesian) "Mode terang" else "Light mode",
                isDarkPreview = false,
                selected = !isDarkSelected,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onThemeModeChange(if (isMonet) 4 else 2)
                },
                modifier = Modifier.weight(1f),
            )
            XiaomiThemePreviewTile(
                label = if (isIndonesian) "Mode gelap" else "Dark mode",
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
            title = if (isIndonesian) "Ikuti tema sistem" else "Follow system theme",
            summary = if (isIndonesian) {
                "Otomatis menyesuaikan mode terang/gelap HyperOS"
            } else {
                "Automatically match system light and dark mode"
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
            leadingIcon = { IosIconBadge(MiuixIcons.Theme, Color(0xFF0A84FF)) },
        )
        IosInsetDivider(startIndent = 60.dp)
        IosSwitchRow(
            title = if (isIndonesian) "Warna dinamis Monet" else "Monet dynamic color",
            summary = if (isIndonesian) {
                "Serasikan aksen tombol dengan palet wallpaper perangkat"
            } else {
                "Adapt accent color to your device wallpaper palette"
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
            leadingIcon = { IosIconBadge(MiuixIcons.Layers, Color(0xFF8B5CF6)) },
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
    val activeBlue = Color(0xFF0A84FF)
    val outerShape = RoundedCornerShape(22.dp)
    val innerShape = RoundedCornerShape(17.dp)

    val skyBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF4C7BFF),
            Color(0xFF569BFF),
            Color(0xFF63C3FF),
        ),
    )
    val mockCardBg = if (isDarkPreview) {
        Color(0xFF28559A).copy(alpha = 0.82f)
    } else {
        Color(0xFFBBD8FF).copy(alpha = 0.68f)
    }
    val mockLinePrimary = if (isDarkPreview) {
        Color(0xFF8FB5E6).copy(alpha = 0.85f)
    } else {
        Color(0xFF5A84C6).copy(alpha = 0.72f)
    }
    val mockLineSecondary = if (isDarkPreview) {
        Color(0xFF7CA5DC).copy(alpha = 0.55f)
    } else {
        Color(0xFF6F96D1).copy(alpha = 0.50f)
    }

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
                .then(
                    if (selected) {
                        Modifier.border(2.2.dp, activeBlue, outerShape)
                    } else {
                        Modifier.border(1.dp, Color.Transparent, outerShape)
                    },
                )
                .padding(4.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(innerShape)
                    .background(skyBrush)
                    .padding(horizontal = 12.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) {
                repeat(2) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(mockCardBg)
                            .padding(horizontal = 10.dp, vertical = 9.dp),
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
                                .fillMaxWidth(0.52f)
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
            color = if (selected) activeBlue else MiuixTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Apple iOS 27 Liquid Glass Settings panel (Clear vs Tinted):
 * - Top concentric 26.dp sweeping azure/cobalt wave preview banner hosting a live AGSL
 *   Liquid Glass capsule with 3 monochrome icons updating instantaneously between Clear & Tinted.
 * - Concentric grouped card with iOS checkmark rows ("Clear" / "Tinted") + Advanced textures switch.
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

    val previewBlurPx = with(density) { (if (isTinted) 24.dp else 6.dp).toPx() }
    val previewRefractPx = with(density) { (if (isTinted) 4.5.dp else 15.dp).toPx() }
    val previewChromaPx = with(density) { (if (isTinted) 0.4.dp else 2.2.dp).toPx() }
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
        // Live Pixel-Exact Apple Liquid Glass Preview Banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
                .clip(bannerShape)
                .border(
                    0.7.dp,
                    if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f),
                    bannerShape,
                )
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

            // Floating Live AGSL Liquid Glass Capsule Preview (interactive 3-icon dock)
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .height(56.dp)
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

                // Optical material veil + diagonal dual-corner Fresnel specular rim
                val veilBrush = when {
                    !advancedTextures -> Brush.verticalGradient(
                        listOf(
                            if (dark) Color(0xFF1F2229).copy(alpha = 0.92f) else Color.White.copy(alpha = 0.92f),
                            if (dark) Color(0xFF181A20).copy(alpha = 0.90f) else Color(0xFFF3F6FA).copy(alpha = 0.90f),
                        ),
                    )
                    isTinted && dark -> Brush.verticalGradient(
                        listOf(Color(0xFF1C2028).copy(alpha = 0.66f), Color(0xFF12151C).copy(alpha = 0.62f)),
                    )
                    isTinted -> Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.64f), Color(0xFFEDF3FA).copy(alpha = 0.56f)),
                    )
                    dark -> Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.18f), Color(0xFF0E1622).copy(alpha = 0.22f)),
                    )
                    else -> Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.10f)),
                    )
                }
                val rimBrush = Brush.linearGradient(
                    0.00f to Color.White.copy(alpha = if (dark) (if (isTinted) 0.32f else 0.56f) else 0.96f),
                    0.42f to Color.White.copy(alpha = if (dark) 0.08f else (if (isTinted) 0.34f else 0.44f)),
                    0.66f to Color.White.copy(alpha = if (dark) 0.06f else 0.24f),
                    1.00f to Color.White.copy(alpha = if (dark) (if (isTinted) 0.20f else 0.36f) else 0.80f),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(veilBrush)
                        .border(if (isTinted) 0.9.dp else 1.15.dp, rimBrush, pillShape),
                )

                // Interactive 3-icon strip with spring-animated Liquid Glass active droplet
                val iconTint = if (dark) Color.White else Color(0xFF0A0C12)
                val mutedTint = if (dark) Color.White.copy(alpha = 0.70f) else Color(0xFF11141B).copy(alpha = 0.65f)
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
                            .size(width = slotW, height = 46.dp)
                            .clip(pillShape)
                            .background(
                                Brush.verticalGradient(
                                    colors = if (dark) {
                                        listOf(
                                            Color.White.copy(alpha = if (isTinted) 0.22f else 0.28f),
                                            Color.White.copy(alpha = 0.08f),
                                            Color.White.copy(alpha = 0.18f),
                                        )
                                    } else {
                                        listOf(
                                            Color.White.copy(alpha = if (isTinted) 0.78f else 0.56f),
                                            Color.White.copy(alpha = if (isTinted) 0.42f else 0.22f),
                                            Color.White.copy(alpha = if (isTinted) 0.64f else 0.44f),
                                        )
                                    },
                                ),
                            )
                            .border(
                                width = 1.1.dp,
                                brush = Brush.linearGradient(
                                    0.00f to Color.White.copy(alpha = if (dark) 0.60f else 0.98f),
                                    0.44f to Color.White.copy(alpha = if (dark) 0.14f else 0.34f),
                                    1.00f to Color.White.copy(alpha = if (dark) 0.34f else 0.80f),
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
                                    tint = if (isSelected) iconTint else mutedTint,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Apple iOS 27 Checkmark Selection Card (Clear / Tinted + Advanced Textures)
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
                leadingIcon = { IosIconBadge(MiuixIcons.Theme, Color(0xFF0EA5E9)) },
            )
        }

        // Apple-style explanatory footnote
        IosSectionFooter(
            text = if (isIndonesian) {
                "Clear lebih transparan dan membiaskan konten di bawahnya secara jernih. Tinted menambah opasitas dan kontras untuk keterbacaan lebih tinggi."
            } else {
                "Clear is more transparent, revealing the content beneath. Tinted increases opacity and adds more contrast."
            },
        )
    }
}

@Composable
private fun AppleLiquidGlassBannerArtwork(
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Luminous cyan-cobalt sweeping wallpaper backdrop (Apple Liquid Glass Settings style)
        drawRect(
            brush = Brush.linearGradient(
                colors = if (dark) {
                    listOf(Color(0xFF072B52), Color(0xFF0D4E8C), Color(0xFF0E7490))
                } else {
                    listOf(Color(0xFF1CB5E0), Color(0xFF38BDF8), Color(0xFFBAE6FD))
                },
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
        )
        // Upper sweeping curved cyan ribbon
        val topWave = Path().apply {
            moveTo(-w * 0.05f, h * 0.24f)
            cubicTo(w * 0.28f, -h * 0.08f, w * 0.56f, h * 0.54f, w * 1.06f, h * 0.16f)
            lineTo(w * 1.06f, h * 0.62f)
            cubicTo(w * 0.62f, h * 0.86f, w * 0.28f, h * 0.30f, -w * 0.05f, h * 0.60f)
            close()
        }
        drawPath(
            path = topWave,
            brush = Brush.linearGradient(
                colors = if (dark) {
                    listOf(Color(0xFF38BDF8), Color(0xFF0284C7), Color(0xFF1D4ED8))
                } else {
                    listOf(Color(0xFF0284C7), Color(0xFF0EA5E9), Color(0xFF2563EB))
                },
                start = Offset(0f, h * 0.10f),
                end = Offset(w, h * 0.85f),
            ),
        )
        // Deep cobalt-sapphire diagonal swoop (creates vivid optical refraction edge inside capsule)
        val deepArc = Path().apply {
            moveTo(w * 0.12f, h * 1.08f)
            cubicTo(w * 0.36f, h * 0.42f, w * 0.64f, h * 0.62f, w * 0.94f, -h * 0.10f)
        }
        drawPath(
            path = deepArc,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0F2D6B), Color(0xFF1D4ED8), Color(0xFF38BDF8)),
                start = Offset(w * 0.12f, h),
                end = Offset(w * 0.94f, 0f),
            ),
            style = Stroke(width = h * 0.24f, cap = StrokeCap.Round),
        )
        // Crisp luminous turquoise highlight arc
        val glowArc = Path().apply {
            moveTo(-w * 0.04f, h * 0.84f)
            cubicTo(w * 0.32f, h * 0.50f, w * 0.66f, h * 0.92f, w * 1.04f, h * 0.46f)
        }
        drawPath(
            path = glowArc,
            color = Color(0xFF7DD3FC).copy(alpha = if (dark) 0.55f else 0.78f),
            style = Stroke(width = h * 0.10f, cap = StrokeCap.Round),
        )
    }
}


