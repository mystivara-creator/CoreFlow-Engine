package io.coreflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.AppPreferences
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowManager
import io.coreflow.GraphicsApiController
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Pure HyperOS 4 Settings Tab.
 * - Studio, Import CoreFlow Config, and Update Center live cleanly in the Top App Bar ⋮ menu.
 * - Display & Theme is a clean title-only row that transitions into DisplayThemeScreen.
 * - About CoreFlow is anchored at the top like HyperOS Settings and transitions into AboutScreen.
 * - Every switch uses official MIUIX HyperOS Blue Switch.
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
    val primaryBlue = MiuixTheme.colorScheme.primary
    val alertRed = IosPalette.red(dark)
    val dividerTint = onSurface.copy(alpha = if (dark) 0.08f else 0.07f)
    val pillBg = onSurface.copy(alpha = if (dark) 0.10f else 0.065f)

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
                start = 14.dp,
                end = 14.dp,
                top = contentPadding.calculateTopPadding() + 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. Top Entry: About CoreFlow (HyperOS Settings top anchor -> My Device aesthetic)
            item(key = "about_entry") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                ) {
                    SettingsNavRow(
                        title = if (strings.isIndonesian) "Tentang CoreFlow" else "About CoreFlow",
                        valueText = "v${BuildConfig.VERSION_NAME}",
                        onClick = onOpenAbout,
                    )
                }
            }

            // 2. Preferences: Clean Display & Theme (NO extra description!) + Language + Telemetry Rate
            item(key = "preferences_group") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        text = if (strings.isIndonesian) "Preferensi" else "Preferences",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = summaryInk,
                        modifier = Modifier.padding(start = 10.dp, top = 2.dp),
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            // Title ONLY (no subtitle/summary text per HyperOS specification)
                            SettingsNavRow(
                                title = if (strings.isIndonesian) "Tampilan & Tema" else "Display & Theme",
                                onClick = onOpenDisplayTheme,
                            )
                            SettingsInsetDivider(dividerTint)
                            OverlayDropdownPreference(
                                items = AppPreferences.languageLabels,
                                selectedIndex = languageIndex,
                                title = "Language / Bahasa",
                                onSelectedIndexChange = onLanguageChange,
                            )
                            SettingsInsetDivider(dividerTint)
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

            // 3. Engine & Safety
            item(key = "engine_safety_group") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        text = if (strings.isIndonesian) "Mesin & Keamanan" else "Engine & Safety",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = summaryInk,
                        modifier = Modifier.padding(start = 10.dp, top = 2.dp),
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            SettingsSwitchRow(
                                title = if (strings.isIndonesian) "Mode Pro" else "Pro Mode",
                                summary = if (strings.isIndonesian) {
                                    "Telemetri kernel lengkap, grafik suhu & audit"
                                } else {
                                    "Full kernel telemetry, live chart & audit"
                                },
                                checked = proMode,
                                onCheckedChange = onToggleProMode,
                            )
                            SettingsInsetDivider(dividerTint)
                            SettingsNavRow(
                                title = if (strings.isIndonesian) "Notifikasi" else "Notifications",
                                valueText = "$activeNotifCount/4",
                                expanded = showNotifications,
                                onClick = { showNotifications = !showNotifications },
                            )
                            if (showNotifications) {
                                SettingsInsetDivider(dividerTint)
                                SettingsSwitchRow(
                                    title = if (strings.isIndonesian) "Mode Gaming" else "Gaming Mode",
                                    checked = notifGamingEnabled,
                                    onCheckedChange = onToggleNotifGaming,
                                )
                                SettingsInsetDivider(dividerTint)
                                SettingsSwitchRow(
                                    title = if (strings.isIndonesian) "Penjaga Keamanan & Tamper" else "Security & Tamper Guard",
                                    checked = notifSecurityEnabled,
                                    onCheckedChange = onToggleNotifSecurity,
                                )
                                SettingsInsetDivider(dividerTint)
                                SettingsSwitchRow(
                                    title = if (strings.isIndonesian) "Peringatan Termal" else "Thermal Alerts",
                                    checked = notifThermalEnabled,
                                    onCheckedChange = onToggleNotifThermal,
                                )
                                SettingsInsetDivider(dividerTint)
                                SettingsSwitchRow(
                                    title = if (strings.isIndonesian) "Kalibrasi & Pembaruan" else "Calibration & Updates",
                                    checked = notifLearningEnabled,
                                    onCheckedChange = onToggleNotifLearning,
                                )
                            }

                            if (proMode) {
                                SettingsInsetDivider(dividerTint)
                                SettingsNavRow(
                                    title = if (strings.isIndonesian) "Studio API Grafis" else "Graphics API Studio",
                                    expanded = showGraphicsStudio,
                                    onClick = { showGraphicsStudio = !showGraphicsStudio },
                                )
                                SettingsInsetDivider(dividerTint)
                                SettingsNavRow(
                                    title = if (strings.isIndonesian) "Audit Mandiri Kesehatan" else "Health Self-Audit",
                                    valueText = selfAudit?.let { if (it.passedAll) "PASS" else "WARN" } ?: "",
                                    expanded = showSelfAudit,
                                    onClick = {
                                        showSelfAudit = !showSelfAudit
                                        if (showSelfAudit && selfAudit == null && !selfAuditBusy) {
                                            onRunSelfAudit()
                                        }
                                    },
                                )
                                SettingsInsetDivider(dividerTint)
                                SettingsNavRow(
                                    title = if (strings.isIndonesian) "Diagnostik & Baseline" else "Diagnostics & Baseline",
                                    valueText = "${status?.baselineNodesSnapshotted ?: 0} nodes",
                                    expanded = showDiagnostics,
                                    onClick = { showDiagnostics = !showDiagnostics },
                                )
                            }
                        }
                    }
                }
            }

            // Pro Expandable: Graphics API Studio
            if (proMode && showGraphicsStudio) {
                item(key = "graphics_studio_card") {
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
            if (proMode && showSelfAudit) {
                item(key = "self_audit_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = if (strings.isIndonesian) "Audit Mandiri Sistem" else "System Health Self-Audit",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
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
                            Spacer(Modifier.height(10.dp))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(CircleShape)
                                    .background(primaryBlue)
                                    .clickable(enabled = !selfAuditBusy) { onRunSelfAudit() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (selfAuditBusy) {
                                        if (strings.isIndonesian) "Memeriksa..." else "Running..."
                                    } else {
                                        if (strings.isIndonesian) "Jalankan Audit" else "Run Audit"
                                    },
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.onPrimary,
                                )
                            }
                            if (selfAudit != null) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(CircleShape)
                                        .background(pillBg)
                                        .clickable { onShareSelfAudit(selfAudit.shareableSummary) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (strings.isIndonesian) "Bagikan" else "Share",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Pro Expandable: Diagnostics, Profile Export, CFW2 & CFJ4 Journal
            if (proMode && showDiagnostics) {
                item(key = "diagnostics_card") {
                    val activeBackend = status?.let { strings.humanizeAiBackend(it.aiBackend) } ?: "Embedded RLS"
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            SettingsNavRow(
                                title = "Export & Share Diagnostics (--diag)",
                                onClick = { if (!busy) onShareDiag() },
                            )
                            SettingsInsetDivider(dividerTint)
                            SettingsNavRow(
                                title = "Inspect CFJ4 Baseline Journal",
                                valueText = "${status?.baselineNodesSnapshotted ?: 0} nodes",
                                onClick = { if (!busy) onLoadJournal() },
                            )
                            SettingsInsetDivider(dividerTint)
                            SettingsNavRow(
                                title = strings.exportProfileTitle,
                                onClick = { if (!busy && status != null) onExportProfile() },
                            )
                            SettingsInsetDivider(dividerTint)
                            SettingsNavRow(
                                title = strings.importCfw2Title,
                                valueText = activeBackend,
                                onClick = { if (!busy) onImportCfw2() },
                            )
                            if (neuralModelInfo.cfw2Installed) {
                                SettingsInsetDivider(dividerTint)
                                SettingsNavRow(
                                    title = strings.removeCfw2Title,
                                    onClick = { if (!busy) onRemoveCfw2() },
                                )
                            }
                            SettingsInsetDivider(dividerTint)
                            SettingsNavRow(
                                title = if (strings.isIndonesian) "Reset Peta OEM" else "Reset OEM Baseline Map",
                                onClick = { if (!busy) onResetOemMap() },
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

            // 4. Emergency Recovery
            item(key = "emergency_recovery") {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        text = strings.sectionRecovery,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = summaryInk,
                        modifier = Modifier.padding(start = 10.dp, top = 2.dp),
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = "CFJ4 Zero-Trace OEM Rollback",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (strings.isIndonesian) {
                                "Menghentikan CoreFlow dan mengembalikan seluruh node sysfs & pengisian daya ke nilai pabrik OEM."
                            } else {
                                "Stops CoreFlow actuation and restores every modified sysfs & charging node to factory OEM state."
                            },
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = summaryInk,
                        )
                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(CircleShape)
                                .background(if (confirmRollback) alertRed else pillBg)
                                .clickable(enabled = !busy) {
                                    if (!confirmRollback) {
                                        confirmRollback = true
                                    } else {
                                        confirmRollback = false
                                        onRollback()
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (confirmRollback) {
                                    if (strings.isIndonesian) "Konfirmasi Rollback Sekarang" else "Confirm Rollback Now"
                                } else {
                                    if (strings.isIndonesian) "Pulihkan Baseline OEM" else "Restore OEM Baseline"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (confirmRollback) MiuixTheme.colorScheme.onPrimary else onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    valueText: String = "",
    expanded: Boolean? = null,
    onClick: () -> Unit,
) {
    val onSurface = MiuixTheme.colorScheme.onSurface
    val summaryInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (valueText.isNotEmpty()) {
                Text(
                    text = valueText,
                    fontSize = 13.sp,
                    color = summaryInk,
                    maxLines = 1,
                )
            }
            Text(
                text = when (expanded) {
                    true -> "⌄"
                    else -> "›"
                },
                fontSize = 18.sp,
                color = summaryInk.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val onSurface = MiuixTheme.colorScheme.onSurface
    val summaryInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    fontSize = 12.sp,
                    color = summaryInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun SettingsInsetDivider(color: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(0.75.dp)
            .background(color),
    )
}
