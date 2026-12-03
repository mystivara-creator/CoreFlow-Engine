package io.coreflow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.AppPreferences
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowUpdateChecker
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Backup
import top.yukonga.miuix.kmp.icon.extended.File
import top.yukonga.miuix.kmp.icon.extended.HorizontalSplit
import top.yukonga.miuix.kmp.icon.extended.Import
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.icon.extended.Share
import top.yukonga.miuix.kmp.icon.extended.Theme
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.icon.extended.Translate
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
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
                start = 12.dp,
                end = 12.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Dual-Source CFAE Update Center (Module + Companion APK + Pending Public Release Guard)
            item { SmallTitle(text = strings.sectionUpdateCenter) }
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
                SmallTitle(
                    text = if (strings.isIndonesian) "Tampilan & Panduan" else "Experience & Guide",
                )
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = if (strings.isIndonesian) "Mode Pro (Tampilan Teknis)" else "Pro Mode (Technical View)",
                        summary = if (strings.isIndonesian) {
                            "Tampilkan metrik kernel lengkap, Graphics API Studio, dan alat audit"
                        } else {
                            "Show full kernel metrics, Graphics API Studio, and audit tools"
                        },
                        checked = proMode,
                        onCheckedChange = onToggleProMode,
                        startAction = { SettingLeadingIcon(MiuixIcons.Layers, Color(0xFF6366F1)) },
                    )
                    ArrowPreference(
                        title = "CoreFlow Studio",
                        summary = if (strings.isIndonesian) {
                            "Panduan santai tiap fitur CoreFlow dengan status langsung dari HP-mu"
                        } else {
                            "Plain-language guide to every CoreFlow feature with live device status"
                        },
                        startAction = { SettingLeadingIcon(MiuixIcons.Info, Color(0xFF3482FF)) },
                        onClick = onOpenStudio,
                    )
                }
            }

            if (proMode) {
                // Graphics API Studio (Vulkan / SkiaVK / ANGLE / Custom GPU Driver / AGSL Shader)
                item { SmallTitle(text = if (strings.isIndonesian) "Studio API Grafis" else "Graphics API Studio") }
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

            // Authentic Xiaomi HyperOS 4 Visual Theme & Glass Style (Display & Brightness style)
            item {
                SmallTitle(
                    text = if (strings.isIndonesian) "Tampilan & Gaya Kaca" else "Display & Visual Style",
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
                XiaomiHyperOsGlassStyleCard(
                    isIndonesian = strings.isIndonesian,
                    advancedTextures = advancedTextures,
                    glassStyleIndex = glassStyleIndex,
                    onAdvancedTexturesChange = onAdvancedTexturesChange,
                    onGlassStyleChange = onGlassStyleChange,
                )
            }

            // App Preferences & Navigation
            item { SmallTitle(text = strings.sectionAppSettings) }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    OverlayDropdownPreference(
                        items = AppPreferences.languageLabels,
                        selectedIndex = languageIndex,
                        title = "Language / Bahasa",
                        summary = "Instant switch between English and Bahasa Indonesia",
                        startAction = { SettingLeadingIcon(MiuixIcons.Translate) },
                        onSelectedIndexChange = onLanguageChange,
                    )
                    OverlayDropdownPreference(
                        items = AppPreferences.pollIntervalLabels,
                        selectedIndex = pollIntervalIndex,
                        title = if (strings.isIndonesian) "Interval Telemetri" else "Telemetry Refresh Rate",
                        summary = if (strings.isIndonesian) {
                            "Seberapa sering statistik daemon diperbarui saat aplikasi dibuka"
                        } else {
                            "How often live daemon stats update while app is open"
                        },
                        startAction = { SettingLeadingIcon(MiuixIcons.Timer) },
                        onSelectedIndexChange = onPollIntervalChange,
                    )
                    SwitchPreference(
                        checked = floatingNavBar,
                        onCheckedChange = onFloatingNavBarChange,
                        title = strings.floatingBarTitle,
                        summary = strings.floatingBarSummary,
                        startAction = { SettingLeadingIcon(MiuixIcons.HorizontalSplit) },
                    )
                    SwitchPreference(
                        checked = navBadgesEnabled,
                        onCheckedChange = onNavBadgesChange,
                        title = strings.navBadgesTitle,
                        summary = strings.navBadgesSummary,
                        startAction = { SettingLeadingIcon(MiuixIcons.Layers) },
                    )
                }
            }

            if (proMode) {
            // Profile Backup & Share (SAF with SoC Provenance)
            item { SmallTitle(text = strings.sectionProfileTransfer) }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = strings.exportProfileTitle,
                        summary = strings.exportProfileSummary,
                        startAction = { SettingLeadingIcon(MiuixIcons.Backup) },
                        enabled = !busy && status != null,
                        onClick = onExportProfile,
                    )
                    ArrowPreference(
                        title = strings.importProfileTitle,
                        summary = strings.importProfileSummary,
                        startAction = { SettingLeadingIcon(MiuixIcons.Import) },
                        enabled = !busy,
                        onClick = onImportProfile,
                    )
                }
            }

            // Phase A/B Daemon Neural Model Manager (CFW2 Micro-MLP / Optional ONNX Add-on)
            item { SmallTitle(text = strings.sectionNeuralModel) }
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
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = strings.importCfw2Title,
                        summary = "$modelStatusSummary\n${strings.importCfw2Summary}",
                        startAction = { SettingLeadingIcon(MiuixIcons.File) },
                        enabled = !busy,
                        onClick = onImportCfw2,
                    )
                    if (neuralModelInfo.cfw2Installed) {
                        ArrowPreference(
                            title = strings.removeCfw2Title,
                            summary = strings.removeCfw2Summary,
                            startAction = { SettingLeadingIcon(MiuixIcons.Layers) },
                            enabled = !busy,
                            onClick = onRemoveCfw2,
                        )
                    }
                }
            }

            // 1-Tap Device Health Self-Audit (v6.2 Cross-Device Readiness Check)
            item { SmallTitle(text = strings.sectionSelfAudit) }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(16.dp),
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
            item { SmallTitle(text = strings.sectionCoexistence) }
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

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(16.dp),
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
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "Export & Share Diagnostics (--diag)",
                        summary = "Generate coreflow-diag-v${BuildConfig.VERSION_NAME}.json (Atlas + Status + CFJ4 Journal)",
                        startAction = { SettingLeadingIcon(MiuixIcons.Share) },
                        enabled = !busy,
                        onClick = onShareDiag,
                    )
                    ArrowPreference(
                        title = "Inspect CFJ4 Baseline Journal",
                        summary = "${status?.baselineNodesSnapshotted ?: 0} OEM sysfs nodes currently held",
                        startAction = { SettingLeadingIcon(MiuixIcons.File) },
                        enabled = !busy,
                        onClick = onLoadJournal,
                    )
                }
            }

            if (!journalText.isNullOrBlank()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        insideMargin = PaddingValues(14.dp),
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
            item { SmallTitle(text = strings.sectionRecovery) }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(16.dp),
                    pressFeedbackType = PressFeedbackType.Sink,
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

            // Dedicated About Entry (KernelSU / HyperOS 4 Style)
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = strings.aboutTitle,
                        summary = "${strings.aboutSummary} · v${BuildConfig.VERSION_NAME}",
                        startAction = { SettingLeadingIcon(MiuixIcons.Info) },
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(16.dp),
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
                    .clip(RoundedCornerShape(14.dp))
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
                        color = Color(0xFF0D84FF),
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
    val bgAlpha = if (tint != null) 0.13f else 0.08f
    Box(
        modifier = Modifier
            .padding(end = 12.dp)
            .size(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(iconColor.copy(alpha = bgAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Authentic Xiaomi HyperOS 4 Display & Brightness visual theme selector:
 * Side-by-side sky-gradient Light/Dark preview cards with active blue outer ring,
 * paired with Follow System and Monet Dynamic Color switches.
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

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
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

            SwitchPreference(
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
                startAction = { SettingLeadingIcon(MiuixIcons.Theme) },
            )
            SwitchPreference(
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
                startAction = { SettingLeadingIcon(MiuixIcons.Layers) },
            )
        }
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
    val activeBlue = Color(0xFF3482FF)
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
 * Authentic Xiaomi HyperOS 4 Advanced Textures & Visual Style selector:
 * - "Advanced textures" toggle (real-time GPU blur + edge softening)
 * - Side-by-side "Soft glass" vs "Frosted glass" visual preview cards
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
    val hairline = if (dark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.06f)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = if (isIndonesian) "Tekstur lanjutan" else "Advanced textures",
                summary = if (isIndonesian) {
                    "Menambahkan efek blur kaca dan gradasi tepi halus pada navigasi dan layar"
                } else {
                    "Adds real-time glass blur and edge softening across navigation and boundaries"
                },
                checked = advancedTextures,
                onCheckedChange = { enabled ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onAdvancedTexturesChange(enabled)
                },
                startAction = { SettingLeadingIcon(MiuixIcons.Theme, Color(0xFF0EA5E9)) },
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(0.6.dp)
                    .background(hairline),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isIndonesian) "Gaya visual kaca" else "Visual style",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = AppPreferences.glassStyleLabels[glassStyleIndex.coerceIn(0, 1)],
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF3482FF),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    XiaomiGlassStylePreviewTile(
                        label = "Soft glass",
                        isFrosted = false,
                        selected = glassStyleIndex == 0,
                        enabled = advancedTextures,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (!advancedTextures) onAdvancedTexturesChange(true)
                            onGlassStyleChange(0)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    XiaomiGlassStylePreviewTile(
                        label = "Frosted glass",
                        isFrosted = true,
                        selected = glassStyleIndex == 1,
                        enabled = advancedTextures,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (!advancedTextures) onAdvancedTexturesChange(true)
                            onGlassStyleChange(1)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun XiaomiGlassStylePreviewTile(
    label: String,
    isFrosted: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBlue = Color(0xFF3482FF)
    val outerShape = RoundedCornerShape(22.dp)
    val innerShape = RoundedCornerShape(17.dp)
    val pillShape = RoundedCornerShape(999.dp)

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
                    if (selected && enabled) {
                        Modifier.border(2.2.dp, activeBlue, outerShape)
                    } else {
                        Modifier.border(1.dp, Color.Transparent, outerShape)
                    },
                )
                .padding(4.dp)
                .graphicsLayer { alpha = if (enabled) 1f else 0.48f },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(innerShape),
                contentAlignment = Alignment.Center,
            ) {
                // HyperOS 4 abstract blue sweeping ribbon backdrop
                HyperOsRibbonArtwork(modifier = Modifier.fillMaxSize())

                // Center Glass Capsule Preview (uses the exact live AGSL optical shader)
                val density = LocalDensity.current
                var previewPillSize by remember { mutableStateOf(IntSize.Zero) }
                val previewBlurPx = with(density) { (if (isFrosted) 24.dp else 6.dp).toPx() }
                val previewRefractPx = with(density) { (if (isFrosted) 2.5.dp else 11.dp).toPx() }
                val previewChromaPx = with(density) { (if (isFrosted) 0.dp else 2.dp).toPx() }
                val previewGlassEffect = remember(previewPillSize, previewBlurPx, previewRefractPx, previewChromaPx, isFrosted) {
                    buildHyperOsGlassRenderEffect(
                        sizePx = previewPillSize,
                        blurRadiusPx = previewBlurPx,
                        refractionPx = previewRefractPx,
                        chromaticPx = previewChromaPx,
                        isFrostedGlass = isFrosted,
                        dark = false,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .height(42.dp)
                        .clip(pillShape),
                ) {
                    // Optical refracted / frosted inner ribbon preview (1:1 glass lens over zoomed ribbon)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { if (it != previewPillSize) previewPillSize = it }
                            .graphicsLayer {
                                clip = true
                                renderEffect = previewGlassEffect
                            },
                    ) {
                        HyperOsRibbonArtwork(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = if (isFrosted) 1.35f else 1.48f
                                    scaleY = if (isFrosted) 2.8f else 3.2f
                                },
                        )
                    }
                    // Translucent glass veil + physical rim highlight
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                if (isFrosted) {
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.44f),
                                            Color(0xFFEAF2FA).copy(alpha = 0.38f),
                                        ),
                                    )
                                } else {
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.20f),
                                            Color.White.copy(alpha = 0.12f),
                                        ),
                                    )
                                },
                            )
                            .border(
                                width = if (isFrosted) 0.9.dp else 1.2.dp,
                                brush = Brush.verticalGradient(
                                    colors = if (isFrosted) {
                                        listOf(
                                            Color.White.copy(alpha = 0.78f),
                                            Color.White.copy(alpha = 0.25f),
                                        )
                                    } else {
                                        listOf(
                                            Color.White.copy(alpha = 0.96f),
                                            Color.White.copy(alpha = 0.42f),
                                        )
                                    },
                                ),
                                shape = pillShape,
                            ),
                    )
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected && enabled) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected && enabled) activeBlue else MiuixTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun HyperOsRibbonArtwork(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Soft pearl-ice base
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFD5E1EC), Color(0xFFE6EEF6), Color(0xFF8FD3FE)),
            ),
        )
        // Lower-left azure wave
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1D8BFF), Color(0xFF0284C7), Color.Transparent),
                center = Offset(w * 0.22f, h * 0.94f),
                radius = w * 0.68f,
            ),
            center = Offset(w * 0.22f, h * 0.94f),
            radius = w * 0.68f,
        )
        // Upper-left sweeping ribbon
        val leftRibbon = Path().apply {
            moveTo(-w * 0.08f, h * 0.14f)
            cubicTo(w * 0.34f, h * 0.24f, w * 0.38f, h * 0.62f, w * 0.94f, h * 0.74f)
            lineTo(w * 0.94f, h * 0.96f)
            cubicTo(w * 0.44f, h * 0.80f, w * 0.24f, h * 0.44f, -w * 0.08f, h * 0.42f)
            close()
        }
        drawPath(
            path = leftRibbon,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF0B4DBB), Color(0xFF2B8DFF), Color(0xFF60C3FF)),
                start = Offset(0f, h * 0.15f),
                end = Offset(w, h * 0.85f),
            ),
        )
        // Deep obsidian-blue curved edge accent (top-right swoop)
        val rightSwoop = Path().apply {
            moveTo(w * 0.86f, -h * 0.05f)
            cubicTo(w * 0.66f, h * 0.34f, w * 0.70f, h * 0.68f, w * 1.05f, h * 0.84f)
        }
        drawPath(
            path = rightSwoop,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF0A1D3D), Color(0xFF1D4ED8), Color(0xFF38BDF8)),
            ),
            style = Stroke(width = w * 0.14f, cap = StrokeCap.Round),
        )
        // Crisp dark hairline curve like HyperOS 4 wallpaper
        val hairlinePath = Path().apply {
            moveTo(w * 0.80f, -h * 0.04f)
            cubicTo(w * 0.60f, h * 0.34f, w * 0.64f, h * 0.70f, w * 0.98f, h * 0.92f)
        }
        drawPath(
            path = hairlinePath,
            color = Color(0xFF0A1424).copy(alpha = 0.82f),
            style = Stroke(width = w * 0.025f, cap = StrokeCap.Round),
        )
    }
}


