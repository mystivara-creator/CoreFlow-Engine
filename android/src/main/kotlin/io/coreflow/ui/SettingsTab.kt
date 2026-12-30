package io.coreflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.AppPreferences
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowManager
import io.coreflow.GraphicsApiController
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 100% Native MIUIX / HyperOS 4 Settings Tab:
 * - Official ArrowPreference, BasicComponent, Switch, SmallTitle, OverlayDropdownPreference & TextButton
 * - Fluid spring AnimatedVisibility for expandable sections (zero instant snapping)
 * - Studio, Import CoreFlow Config, and Update Center live cleanly in the Top App Bar ⋮ menu
 * - Display & Theme is a clean title-only ArrowPreference leading to DisplayThemeScreen
 */
@Composable
fun SettingsTab(
    strings: AppStrings,
    status: CoreFlowManager.DaemonStatus?,
    busy: Boolean,
    isRefreshing: Boolean,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    onRefresh: () -> Unit,
    neuralModelInfo: CoreFlowManager.InstalledNeuralModelInfo,
    selfAudit: CoreFlowManager.SelfAuditReport?,
    selfAuditBusy: Boolean,
    journalText: String?,
    pollIntervalIndex: Int,
    languageIndex: Int,
    proMode: Boolean,
    graphicsStackState: GraphicsApiController.GraphicsStackState?,
    onRefreshGraphicsStack: () -> Unit,
    onSetHwuiRenderer: (String) -> Unit,
    onToggleGlobalAngle: (Boolean) -> Unit,
    onFlushShaderCache: () -> Unit,
    onResetGraphicsStack: () -> Unit,
    onToggleProMode: (Boolean) -> Unit,
    onOpenDisplayTheme: () -> Unit,
    onOpenAbout: () -> Unit,
    onExportProfile: () -> Unit,
    onImportCfw2: () -> Unit,
    onRemoveCfw2: () -> Unit,
    onPollIntervalChange: (Int) -> Unit,
    onLanguageChange: (Int) -> Unit,
    onRunSelfAudit: () -> Unit,
    onShareSelfAudit: (String) -> Unit,
    onLoadJournal: () -> Unit,
    onShareDiag: () -> Unit,
    onResetOemMap: () -> Unit,
    onRollback: () -> Unit,
    notifGamingEnabled: Boolean = true,
    notifSecurityEnabled: Boolean = true,
    notifThermalEnabled: Boolean = true,
    notifLearningEnabled: Boolean = true,
    onToggleNotifGaming: (Boolean) -> Unit = {},
    onToggleNotifSecurity: (Boolean) -> Unit = {},
    onToggleNotifThermal: (Boolean) -> Unit = {},
    onToggleNotifLearning: (Boolean) -> Unit = {},
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val onSurface = MiuixTheme.colorScheme.onSurface
    val summaryInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val dividerTint = onSurface.copy(alpha = if (dark) 0.08f else 0.07f)

    var confirmRollback by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }
    var showGraphicsStudio by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showSelfAudit by remember { mutableStateOf(false) }

    val pullState = rememberPullToRefreshState()
    val activeNotifCount = listOf(
        notifGamingEnabled,
        notifSecurityEnabled,
        notifThermalEnabled,
        notifLearningEnabled,
    ).count { it }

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
                top = contentPadding.calculateTopPadding() + 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. Top Anchor: About CoreFlow (Native MIUIX ArrowPreference)
            item(key = "about_entry") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                ) {
                    ArrowPreference(
                        title = if (strings.isIndonesian) "Tentang CoreFlow" else "About CoreFlow",
                        endActions = {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                style = MiuixTheme.textStyles.body2,
                                color = summaryInk,
                            )
                        },
                        onClick = onOpenAbout,
                    )
                }
            }

            // 2. Preferences: Title-only Display & Theme + Language + Telemetry Refresh Rate
            item(key = "preferences_group") {
                Column {
                    SmallTitle(
                        text = if (strings.isIndonesian) "Preferensi" else "Preferences",
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            ArrowPreference(
                                title = if (strings.isIndonesian) "Tampilan & Tema" else "Display & Theme",
                                onClick = onOpenDisplayTheme,
                            )
                            SettingsHairline(dividerTint)
                            OverlayDropdownPreference(
                                items = AppPreferences.languageLabels,
                                selectedIndex = languageIndex,
                                title = "Language / Bahasa",
                                onSelectedIndexChange = onLanguageChange,
                            )
                            SettingsHairline(dividerTint)
                            OverlayDropdownPreference(
                                items = AppPreferences.pollIntervalLabels,
                                selectedIndex = pollIntervalIndex,
                                title = if (strings.isIndonesian) "Interval Telemetri" else "Telemetry Refresh Rate",
                                onSelectedIndexChange = onPollIntervalChange,
                            )
                        }
                    }
                }
            }

            // 3. Engine & Safety (100% native MIUIX BasicComponent, Switch, ArrowPreference)
            item(key = "engine_safety_group") {
                Column {
                    SmallTitle(
                        text = if (strings.isIndonesian) "Mesin & Keamanan" else "Engine & Safety",
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            BasicComponent(
                                title = if (strings.isIndonesian) "Mode Pro" else "Pro Mode",
                                summary = if (strings.isIndonesian) {
                                    "Telemetri kernel lengkap, grafik suhu & audit"
                                } else {
                                    "Full kernel telemetry, live chart & audit"
                                },
                                onClick = { onToggleProMode(!proMode) },
                                endActions = {
                                    Switch(
                                        checked = proMode,
                                        onCheckedChange = onToggleProMode,
                                    )
                                },
                            )
                            SettingsHairline(dividerTint)
                            ArrowPreference(
                                title = if (strings.isIndonesian) "Notifikasi" else "Notifications",
                                endActions = {
                                    Text(
                                        text = "$activeNotifCount/4",
                                        style = MiuixTheme.textStyles.body2,
                                        color = summaryInk,
                                    )
                                },
                                onClick = { showNotifications = !showNotifications },
                            )
                            AnimatedVisibility(
                                visible = showNotifications,
                                enter = expandVertically(
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                ) + fadeIn(tween(180)),
                                exit = shrinkVertically(
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                ) + fadeOut(tween(140)),
                            ) {
                                Column {
                                    SettingsHairline(dividerTint)
                                    BasicComponent(
                                        title = if (strings.isIndonesian) "Mode Gaming" else "Gaming Mode",
                                        onClick = { onToggleNotifGaming(!notifGamingEnabled) },
                                        endActions = {
                                            Switch(checked = notifGamingEnabled, onCheckedChange = onToggleNotifGaming)
                                        },
                                    )
                                    SettingsHairline(dividerTint)
                                    BasicComponent(
                                        title = if (strings.isIndonesian) "Penjaga Keamanan & Tamper" else "Security & Tamper Guard",
                                        onClick = { onToggleNotifSecurity(!notifSecurityEnabled) },
                                        endActions = {
                                            Switch(checked = notifSecurityEnabled, onCheckedChange = onToggleNotifSecurity)
                                        },
                                    )
                                    SettingsHairline(dividerTint)
                                    BasicComponent(
                                        title = if (strings.isIndonesian) "Peringatan Termal" else "Thermal Alerts",
                                        onClick = { onToggleNotifThermal(!notifThermalEnabled) },
                                        endActions = {
                                            Switch(checked = notifThermalEnabled, onCheckedChange = onToggleNotifThermal)
                                        },
                                    )
                                    SettingsHairline(dividerTint)
                                    BasicComponent(
                                        title = if (strings.isIndonesian) "Kalibrasi & Pembaruan" else "Calibration & Updates",
                                        onClick = { onToggleNotifLearning(!notifLearningEnabled) },
                                        endActions = {
                                            Switch(checked = notifLearningEnabled, onCheckedChange = onToggleNotifLearning)
                                        },
                                    )
                                }
                            }

                            if (proMode) {
                                SettingsHairline(dividerTint)
                                ArrowPreference(
                                    title = if (strings.isIndonesian) "Studio API Grafis" else "Graphics API Studio",
                                    onClick = { showGraphicsStudio = !showGraphicsStudio },
                                )
                                SettingsHairline(dividerTint)
                                ArrowPreference(
                                    title = if (strings.isIndonesian) "Audit Mandiri Kesehatan" else "Health Self-Audit",
                                    endActions = {
                                        val badge = selfAudit?.let { if (it.passedAll) "PASS" else "WARN" } ?: ""
                                        if (badge.isNotEmpty()) {
                                            Text(
                                                text = badge,
                                                style = MiuixTheme.textStyles.body2,
                                                color = summaryInk,
                                            )
                                        }
                                    },
                                    onClick = {
                                        showSelfAudit = !showSelfAudit
                                        if (showSelfAudit && selfAudit == null && !selfAuditBusy) {
                                            onRunSelfAudit()
                                        }
                                    },
                                )
                                SettingsHairline(dividerTint)
                                ArrowPreference(
                                    title = if (strings.isIndonesian) "Diagnostik & Baseline" else "Diagnostics & Baseline",
                                    endActions = {
                                        Text(
                                            text = "${status?.baselineNodesSnapshotted ?: 0} nodes",
                                            style = MiuixTheme.textStyles.body2,
                                            color = summaryInk,
                                        )
                                    },
                                    onClick = { showDiagnostics = !showDiagnostics },
                                )
                            }
                        }
                    }
                }
            }

            // Pro Expandable: Graphics API Studio
            item(key = "graphics_studio_anim") {
                AnimatedVisibility(
                    visible = proMode && showGraphicsStudio,
                    enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
                    exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) + fadeOut(tween(140)),
                ) {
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

            // Pro Expandable: Self-Audit Card
            item(key = "self_audit_anim") {
                AnimatedVisibility(
                    visible = proMode && showSelfAudit,
                    enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
                    exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) + fadeOut(tween(140)),
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = if (strings.isIndonesian) "Audit Mandiri Sistem" else "System Health Self-Audit",
                            style = MiuixTheme.textStyles.headline2,
                            color = onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        if (selfAudit != null) {
                            Text(
                                text = selfAudit.shareableSummary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = summaryInk,
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TextButton(
                                text = if (selfAuditBusy) {
                                    if (strings.isIndonesian) "Memeriksa..." else "Running..."
                                } else {
                                    if (strings.isIndonesian) "Jalankan Audit" else "Run Audit"
                                },
                                onClick = onRunSelfAudit,
                                enabled = !selfAuditBusy,
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1f),
                            )
                            if (selfAudit != null) {
                                TextButton(
                                    text = if (strings.isIndonesian) "Bagikan" else "Share",
                                    onClick = { onShareSelfAudit(selfAudit.shareableSummary) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // Pro Expandable: Diagnostics & Baseline
            item(key = "diagnostics_anim") {
                AnimatedVisibility(
                    visible = proMode && showDiagnostics,
                    enter = expandVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
                    exit = shrinkVertically(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)) + fadeOut(tween(140)),
                ) {
                    val activeBackend = status?.let { strings.humanizeAiBackend(it.aiBackend) } ?: "Embedded RLS"
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            ArrowPreference(
                                title = "Export & Share Diagnostics (--diag)",
                                enabled = !busy,
                                onClick = onShareDiag,
                            )
                            SettingsHairline(dividerTint)
                            ArrowPreference(
                                title = "Inspect CFJ4 Baseline Journal",
                                enabled = !busy,
                                endActions = {
                                    Text(
                                        text = "${status?.baselineNodesSnapshotted ?: 0} nodes",
                                        style = MiuixTheme.textStyles.body2,
                                        color = summaryInk,
                                    )
                                },
                                onClick = onLoadJournal,
                            )
                            SettingsHairline(dividerTint)
                            ArrowPreference(
                                title = strings.exportProfileTitle,
                                enabled = !busy && status != null,
                                onClick = onExportProfile,
                            )
                            SettingsHairline(dividerTint)
                            ArrowPreference(
                                title = strings.importCfw2Title,
                                enabled = !busy,
                                endActions = {
                                    Text(
                                        text = activeBackend,
                                        style = MiuixTheme.textStyles.body2,
                                        color = summaryInk,
                                    )
                                },
                                onClick = onImportCfw2,
                            )
                            if (neuralModelInfo.cfw2Installed) {
                                SettingsHairline(dividerTint)
                                ArrowPreference(
                                    title = strings.removeCfw2Title,
                                    enabled = !busy,
                                    onClick = onRemoveCfw2,
                                )
                            }
                            SettingsHairline(dividerTint)
                            ArrowPreference(
                                title = if (strings.isIndonesian) "Reset Peta OEM" else "Reset OEM Baseline Map",
                                enabled = !busy,
                                onClick = onResetOemMap,
                            )
                        }
                    }
                }
            }

            if (!journalText.isNullOrBlank()) {
                item(key = "journal_output") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(14.dp),
                    ) {
                        Text(
                            text = journalText.take(2400),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = summaryInk,
                        )
                    }
                }
            }

            // 4. Emergency Recovery (Native MIUIX Card + TextButton)
            item(key = "emergency_recovery") {
                Column {
                    SmallTitle(text = strings.sectionRecovery)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = "CFJ4 Zero-Trace OEM Rollback",
                            style = MiuixTheme.textStyles.headline2,
                            color = onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (strings.isIndonesian) {
                                "Menghentikan CoreFlow dan mengembalikan seluruh node sysfs & pengisian daya ke nilai pabrik OEM."
                            } else {
                                "Stops CoreFlow actuation and restores every modified sysfs & charging node to factory OEM state."
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = summaryInk,
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(
                            text = if (confirmRollback) {
                                if (strings.isIndonesian) "Konfirmasi Rollback Sekarang" else "Confirm Rollback Now"
                            } else {
                                if (strings.isIndonesian) "Pulihkan Baseline OEM" else "Restore OEM Baseline"
                            },
                            onClick = {
                                if (!confirmRollback) {
                                    confirmRollback = true
                                } else {
                                    confirmRollback = false
                                    onRollback()
                                }
                            },
                            enabled = !busy,
                            colors = if (confirmRollback) {
                                ButtonDefaults.textButtonColorsPrimary()
                            } else {
                                ButtonDefaults.textButtonColors()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHairline(color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(0.75.dp)
            .background(color),
    )
}
