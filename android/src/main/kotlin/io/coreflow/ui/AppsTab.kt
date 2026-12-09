package io.coreflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.CoreFlowManager
import io.coreflow.InstalledAppEntry
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale

@Composable
fun AppsTab(
    strings: AppStrings,
    apps: List<InstalledAppEntry>,
    loading: Boolean,
    bypassOnGaming: Boolean,
    excludedApps: List<String>,
    appDnaEntries: Map<String, CoreFlowManager.AppDnaSummary>,
    isRefreshing: Boolean,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    onReloadApps: () -> Unit,
    onToggleExcluded: (String, Boolean) -> Unit,
    graphicsStackState: io.coreflow.GraphicsApiController.GraphicsStackState? = null,
    onSetAppGraphicsDriver: (String, io.coreflow.GraphicsApiController.AppGraphicsMode) -> Unit = { _, _ -> },
    privilegeMode: CoreFlowManager.PrivilegeMode = CoreFlowManager.PrivilegeMode.ROOT_DAEMON,
    onOptimizeAppArt: (String) -> Unit = {},
    proMode: Boolean = false,
    searchQuery: String = "",
    isSearchActive: Boolean = false,
    onOpenSearch: () -> Unit = {},
    onClearSearch: () -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val greenInk = IosPalette.green(dark)
    val orangeInk = IosPalette.orange(dark)
    val indigoInk = IosPalette.indigo(dark)
    val purpleInk = IosPalette.purple(dark)

    var filterMode by rememberSaveable { mutableIntStateOf(0) } // 0 = All, 1 = Games (Auto), 2 = Stock OEM (Excluded)
    var expandedPackage by rememberSaveable { mutableStateOf<String?>(null) }

    val excludedSet = remember(excludedApps) { excludedApps.toSet() }
    val gamesCount = remember(apps) { apps.count { it.isGame } }

    val filtered = remember(apps, searchQuery, filterMode, excludedSet, appDnaEntries) {
        val q = searchQuery.trim().lowercase(Locale.US)
        apps.filter { entry ->
            val matchesFilter = when (filterMode) {
                1 -> entry.isGame
                2 -> entry.packageName in excludedSet
                else -> true
            }
            val matchesQuery = q.isEmpty() ||
                entry.labelLower.contains(q) ||
                entry.packageLower.contains(q)
            matchesFilter && matchesQuery
        }.sortedWith(
            compareByDescending<InstalledAppEntry> { it.packageName in excludedSet }
                .thenByDescending { appDnaEntries.containsKey(it.packageName) }
                .thenBy { it.labelLower },
        )
    }

    val pullState = rememberPullToRefreshState()

    PullToRefresh(
        isRefreshing = isRefreshing || loading,
        onRefresh = onReloadApps,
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Structured Zero-Profile Summary Strip (Calm in Lite Mode, Technical in Pro Mode)
            item {
                val heroChipInk = if (proMode) indigoInk else blueInk
                IosGroupedCard(
                    cornerRadius = 24.dp,
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(heroChipInk.copy(alpha = if (dark) 0.16f else 0.10f))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(greenInk),
                            )
                            Text(
                                text = if (proMode) {
                                    "App DNA · ${appDnaEntries.size}"
                                } else {
                                    if (strings.isIndonesian) {
                                        "Otomatis · ${appDnaEntries.size} dipelajari"
                                    } else {
                                        "Auto · ${appDnaEntries.size} learned"
                                    }
                                },
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = heroChipInk,
                                maxLines = 1,
                            )
                        }
                        if (excludedSet.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(orangeInk.copy(alpha = if (dark) 0.18f else 0.11f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "${excludedSet.size} ${if (strings.isIndonesian) "Pabrik" else "Stock"}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = orangeInk,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (proMode) {
                            if (strings.isIndonesian) {
                                "CoreFlow otomatis mengenali game 3D & melatih App DNA tiap aplikasi. Ketuk ikon cari di pojok kanan bawah untuk filter cepat."
                            } else {
                                "CoreFlow automatically detects 3D games and learns each app's DNA. Tap the bottom-right search orb for Spotlight filtering."
                            }
                        } else {
                            if (strings.isIndonesian) {
                                "Semua aplikasi dioptimalkan otomatis. Gunakan ikon cari di kanan bawah atau ketuk aplikasi untuk mode bawaan pabrik."
                            } else {
                                "All apps are optimized automatically. Use the bottom-right search orb or tap an app for stock factory mode."
                            }
                        },
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }

            if (searchQuery.isNotBlank() && !isSearchActive) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(999.dp))
                            .background(blueInk.copy(alpha = if (dark) 0.16f else 0.10f))
                            .border(0.75.dp, blueInk.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                            .clickable { onOpenSearch() }
                            .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (strings.isIndonesian) {
                                "Filter aktif: \"${searchQuery.trim()}\""
                            } else {
                                "Active filter: \"${searchQuery.trim()}\""
                            },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = blueInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(blueInk.copy(alpha = if (dark) 0.24f else 0.16f))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onClearSearch()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.size(8.dp)) {
                                val stroke = 1.5.dp.toPx()
                                drawLine(
                                    color = blueInk,
                                    start = Offset(0f, 0f),
                                    end = Offset(size.width, size.height),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    color = blueInk,
                                    start = Offset(size.width, 0f),
                                    end = Offset(0f, size.height),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                }
            }

            // iOS 26/27 Animated Sliding-Pill Segmented Control
            item {
                val tabs = listOf(
                    "${strings.filterAll} (${apps.size})",
                    "${strings.filterGames} ($gamesCount)",
                    "${if (proMode) strings.filterRules else (if (strings.isIndonesian) "Pabrik" else "Stock")} (${excludedSet.size})",
                )
                IosSegmentedControl(
                    items = tabs,
                    selectedIndex = filterMode,
                    onSelect = { filterMode = it },
                )
            }

            if (loading) {
                item {
                    IosGroupedCard(cornerRadius = 24.dp, insideMargin = PaddingValues(18.dp)) {
                        Text(
                            text = strings.loadingApps,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    IosGroupedCard(cornerRadius = 24.dp, insideMargin = PaddingValues(18.dp)) {
                        Text(text = strings.noMatchingApps, style = MiuixTheme.textStyles.body1)
                        Spacer(Modifier.height(10.dp))
                        IosSecondaryButton(
                            text = strings.reloadApps,
                            onClick = onReloadApps,
                            height = 42.dp,
                        )
                    }
                }
            } else {
                item {
                    IosSectionHeader(title = "${strings.installedAppsHeader} (${filtered.size})")
                }

                items(
                    items = filtered,
                    key = { it.packageName },
                    contentType = { "app_card" },
                ) { app ->
                    val isExcluded = app.packageName in excludedSet
                    val dna = appDnaEntries[app.packageName]
                    val isExpanded = expandedPackage == app.packageName
                    val badgeColor = when {
                        isExcluded -> orangeInk
                        dna != null -> greenInk
                        else -> blueInk
                    }
                    val badgeText = when {
                        isExcluded -> if (proMode) "Stock OEM" else (if (strings.isIndonesian) "Pabrik" else "Stock")
                        dna != null && proMode -> String.format(Locale.US, "DNA %.2fx", dna.uclampBias)
                        dna != null -> if (strings.isIndonesian) "Dioptimalkan" else "Optimized"
                        else -> if (strings.isIndonesian) "Otomatis" else "Auto"
                    }

                    IosGroupedCard(
                        cornerRadius = 24.dp,
                        insideMargin = PaddingValues(14.dp),
                        borderColor = if (isExcluded) orangeInk.copy(alpha = 0.45f) else null,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            expandedPackage = if (isExpanded) null else app.packageName
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (app.icon != null) {
                                Image(
                                    bitmap = app.icon,
                                    contentDescription = app.label,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(11.dp)),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(blueInk.copy(alpha = if (dark) 0.16f else 0.10f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = app.label.take(1).uppercase(),
                                        fontWeight = FontWeight.Bold,
                                        color = blueInk,
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = app.label,
                                        style = MiuixTheme.textStyles.body1,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (app.isGame) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(purpleInk.copy(alpha = if (dark) 0.18f else 0.10f))
                                                .padding(horizontal = 5.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = "3D AUTO",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = purpleInk,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = app.packageName,
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(badgeColor.copy(alpha = if (isExcluded) 0.16f else (if (dark) 0.15f else 0.09f)))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = badgeText,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeColor,
                                    maxLines = 1,
                                )
                            }
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            Column(modifier = Modifier.padding(top = 12.dp)) {
                                IosInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                                Spacer(Modifier.height(10.dp))
                                if (proMode) {
                                    if (dna != null) {
                                        val v3Suffix = buildString {
                                            if (dna.naturalFpsCap > 0) append(" · ~${dna.naturalFpsCap} FPS")
                                            if (dna.thermalSensitivityCpm > 0.05f) {
                                                append(String.format(Locale.US, " · +%.2f°C/m", dna.thermalSensitivityCpm))
                                            }
                                        }
                                        Text(
                                            text = if (strings.isIndonesian) {
                                                String.format(
                                                    Locale.US,
                                                    "App DNA v3: Bias %.2fx · Efisiensi %.2fx · %d sampel · %d launch%s",
                                                    dna.uclampBias,
                                                    dna.efficiencyWeight,
                                                    dna.samples,
                                                    dna.launches,
                                                    v3Suffix,
                                                )
                                            } else {
                                                String.format(
                                                    Locale.US,
                                                    "App DNA v3: Bias %.2fx · Efficiency %.2fx · %d samples · %d launches%s",
                                                    dna.uclampBias,
                                                    dna.efficiencyWeight,
                                                    dna.samples,
                                                    dna.launches,
                                                    v3Suffix,
                                                )
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = indigoInk,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                    } else {
                                        Text(
                                            text = if (strings.isIndonesian) {
                                                "Belum ada DNA tersimpan — CoreFlow akan otomatis mempelajari pola beban saat aplikasi dibuka."
                                            } else {
                                                "No DNA learned yet — CoreFlow will automatically learn workload behavior on launch."
                                            },
                                            fontSize = 11.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                    }
                                } else {
                                    Text(
                                        text = when {
                                            isExcluded -> if (strings.isIndonesian) {
                                                "Aplikasi ini berjalan dengan perilaku bawaan pabrik tanpa intervensi CoreFlow."
                                            } else {
                                                "This app runs in stock factory mode without CoreFlow tuning."
                                            }
                                            dna != null -> if (strings.isIndonesian) {
                                                val fpsNote = if (dna.naturalFpsCap > 0) " (~${dna.naturalFpsCap} FPS)" else ""
                                                "CoreFlow telah mempelajari pola pemakaian aplikasi ini (${dna.launches}x dibuka$fpsNote) untuk kelancaran & hemat daya optimal."
                                            } else {
                                                val fpsNote = if (dna.naturalFpsCap > 0) " (~${dna.naturalFpsCap} FPS)" else ""
                                                "CoreFlow has learned this app's usage pattern (${dna.launches} launches$fpsNote) for optimal smoothness and efficiency."
                                            }
                                            else -> if (strings.isIndonesian) {
                                                "Dioptimalkan otomatis — CoreFlow menyesuaikan tenaga & suhu saat aplikasi ini dibuka."
                                            } else {
                                                "Automatically optimized — CoreFlow balances speed and temperature whenever you open this app."
                                            }
                                        },
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                }

                                if (bypassOnGaming && app.isGame && !isExcluded) {
                                    Text(
                                        text = strings.autoBypassHint,
                                        fontSize = 10.5.sp,
                                        color = greenInk,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                }

                                val wellBg = if (dark) Color(0xFF1A1A1A) else Color(0xFFF0F0F0)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(wellBg),
                                ) {
                                    CompositionLocalProvider(LocalLiquidGlassSurfaceColor provides wellBg) {
                                        IosSwitchRow(
                                            checked = isExcluded,
                                            onCheckedChange = { checked ->
                                                onToggleExcluded(app.packageName, checked)
                                            },
                                            title = if (proMode) {
                                                if (strings.isIndonesian) "Kecualikan (Stock OEM)" else "Exclude (Stock OEM)"
                                            } else {
                                                if (strings.isIndonesian) "Gunakan Mode Pabrik" else "Use Stock Factory Mode"
                                            },
                                            summary = if (strings.isIndonesian) {
                                                "Lepas seluruh kendali CoreFlow saat aplikasi ini di latar depan"
                                            } else {
                                                "Bypass CoreFlow completely while this app is in foreground"
                                            },
                                        )
                                    }
                                }

                                if (privilegeMode != CoreFlowManager.PrivilegeMode.LOCAL_READONLY) {
                                    Spacer(Modifier.height(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(
                                                1.dp,
                                                MiuixTheme.colorScheme.outline.copy(alpha = 0.28f),
                                                RoundedCornerShape(12.dp),
                                            )
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onOptimizeAppArt(app.packageName)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (strings.isIndonesian) {
                                                "Optimalkan ART Speed-Profile (Percepat Launch)"
                                            } else {
                                                "Optimize ART Speed-Profile (Faster Launch)"
                                            },
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MiuixTheme.colorScheme.onSurface,
                                        )
                                    }
                                }

                                if (proMode && graphicsStackState != null) {
                                    val activeMode = io.coreflow.GraphicsApiController.getAppGraphicsMode(
                                        app.packageName,
                                        graphicsStackState,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = if (strings.isIndonesian) {
                                            "API Grafis Per-Aplikasi (ANGLE / Driver GPU)"
                                        } else {
                                            "Per-App Graphics API (ANGLE / GPU Driver)"
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        io.coreflow.GraphicsApiController.AppGraphicsMode.entries.forEach { mode ->
                                            val selected = activeMode == mode
                                            val supported = when (mode) {
                                                io.coreflow.GraphicsApiController.AppGraphicsMode.ANGLE_VULKAN -> graphicsStackState.angleAvailable
                                                io.coreflow.GraphicsApiController.AppGraphicsMode.UPDATABLE_DRIVER -> graphicsStackState.updatableDriverSupported
                                                else -> true
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(11.dp))
                                                    .background(
                                                        when {
                                                            selected -> blueInk
                                                            !supported -> MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.35f)
                                                            else -> MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
                                                        },
                                                    )
                                                    .border(
                                                        0.8.dp,
                                                        if (selected) blueInk else Color.Transparent,
                                                        RoundedCornerShape(11.dp),
                                                    )
                                                    .clickable(enabled = supported) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onSetAppGraphicsDriver(app.packageName, mode)
                                                    }
                                                    .padding(vertical = 7.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = mode.shortLabel,
                                                    fontSize = 11.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = when {
                                                        selected -> if (dark) Color(0xFF0A0A0A) else Color.White
                                                        !supported -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
                                                        else -> MiuixTheme.colorScheme.onSurface
                                                    },
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
