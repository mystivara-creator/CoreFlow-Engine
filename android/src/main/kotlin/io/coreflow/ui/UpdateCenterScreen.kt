package io.coreflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowUpdateChecker
import io.coreflow.R
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private const val RELEASES_URL = "https://github.com/mystivara-creator/CoreFlow-Engine/releases"

/**
 * Authentic Xiaomi HyperOS 4 OTA Update Center Screen:
 * - Native MIUIX Scaffold + SmallTopAppBar + GlassIconButton navigation & ⋮ menu
 * - Real HyperOS 4 glass-petals OTA banner WebP asset
 * - Native MIUIX TextButton + spring-animated HyperOS floating popup menu
 */
@Composable
internal fun UpdateCenterScreen(
    strings: AppStrings,
    status: CoreFlowManager.DaemonStatus?,
    report: CoreFlowUpdateChecker.UpdateCheckReport?,
    checking: Boolean,
    onCheckNow: () -> Unit,
    onOpenTrustedUrl: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val onSurface = MiuixTheme.colorScheme.onSurface
    val summaryInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primaryBlue = MiuixTheme.colorScheme.primary
    val okGreen = IosPalette.green(dark)
    val warnOrange = IosPalette.orange(dark)
    val alertRed = IosPalette.red(dark)
    val dividerTint = onSurface.copy(alpha = if (dark) 0.08f else 0.07f)

    var showOverflowMenu by remember { mutableStateOf(false) }

    val installedModule = report?.installedModuleVersion
        ?: status?.version?.let { CoreFlowUpdateChecker.normalizeVersion(it) }
        ?: CoreFlowUpdateChecker.normalizeVersion(BuildConfig.VERSION_NAME)
    val installedApp = report?.installedAppVersion
        ?: CoreFlowUpdateChecker.normalizeVersion(BuildConfig.VERSION_NAME)
    val latestVer = report?.latestVersion ?: installedModule

    val hasUpdate = report?.state == CoreFlowUpdateChecker.UpdateState.UPDATE_AVAILABLE
    val isPendingPublic = report?.state == CoreFlowUpdateChecker.UpdateState.PENDING_PUBLIC_RELEASE
    val isError = report?.state == CoreFlowUpdateChecker.UpdateState.ERROR

    val statusText = when {
        checking -> if (strings.isIndonesian) "Memeriksa pembaruan..." else "Checking for updates..."
        hasUpdate -> if (strings.isIndonesian) "Pembaruan v$latestVer tersedia" else "Update v$latestVer available"
        isPendingPublic -> if (strings.isIndonesian) "Menunggu rilis publik v$latestVer" else "Pending public release v$latestVer"
        isError -> report?.errorMessage?.takeIf { it.isNotBlank() }
            ?: if (strings.isIndonesian) "Gagal memeriksa pembaruan" else "Update check failed"
        report != null -> if (strings.isIndonesian) "Sudah versi terbaru" else "Up to date"
        else -> "${installedModule}.UNIFIED.${BuildConfig.VERSION_CODE}"
    }
    val statusColor = when {
        hasUpdate -> primaryBlue
        isPendingPublic -> warnOrange
        isError -> alertRed
        report != null -> okGreen
        else -> summaryInk
    }

    val primaryDownloadUrl = report?.apkDownloadUrl?.takeIf { report.appUpdateAvailable && it.isNotBlank() }
        ?: report?.zipDownloadUrl?.takeIf { report.moduleUpdateAvailable && it.isNotBlank() }
        ?: report?.releasePageUrl?.takeIf { it.isNotBlank() }
        ?: RELEASES_URL

    val changelogBullets = remember(report?.changelogSummary, strings.isIndonesian) {
        val parsed = report?.changelogSummary
            ?.lineSequence()
            ?.map { it.trim().removePrefix("-").removePrefix("*").removePrefix("•").trim() }
            ?.filter { it.length > 8 && !it.startsWith("#") }
            ?.take(4)
            ?.toList()
            .orEmpty()
        if (parsed.isNotEmpty()) {
            parsed
        } else if (strings.isIndonesian) {
            listOf(
                "Optimasi: RC 2-Node Thermal Twin memprediksi panas sasis dan menyeimbangkan daya sebelum terjadi throttling.",
                "Optimasi: Brain 7 Hardware Longevity melindungi sel baterai tanpa false positive saat fast charging.",
                "Optimasi: Kalibrasi kurva Silicon EDP menyesuaikan efisiensi CPU & GPU secara otonom per perangkat.",
            )
        } else {
            listOf(
                "Optimization: RC 2-Node Thermal Twin predicts chassis heat and paces power smoothly before throttling.",
                "Optimization: Brain 7 Hardware Longevity protects battery cells with zero false positives during fast charge.",
                "Optimization: Silicon EDP knee calibration adapts CPU & GPU efficiency per device automatically.",
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MiuixTheme.colorScheme.surface,
            topBar = {
                SmallTopAppBar(
                    title = "",
                    navigationIcon = {
                        GlassIconButton(onClick = onBack) {
                            HyperOsBackChevron(tint = onSurface)
                        }
                    },
                    actions = {
                        GlassIconButton(onClick = { showOverflowMenu = !showOverflowMenu }) {
                            HyperOsMoreDotsIcon(tint = onSurface)
                        }
                    },
                )
            },
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .scrollEndHaptic(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 4.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Centered Xiaomi HyperOS Updater Hero
                item(key = "ota_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "CoreFlow Engine",
                            fontSize = 32.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.7).sp,
                            color = onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${installedModule}.UNIFIED.${BuildConfig.VERSION_CODE}",
                            style = MiuixTheme.textStyles.footnote1,
                            color = summaryInk,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = statusText,
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.Medium,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Main Xiaomi Updater Experience & Changelog Card with REAL HyperOS WebP Banner
                item(key = "ota_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 24.dp,
                        insideMargin = PaddingValues(18.dp),
                    ) {
                        Text(
                            text = "Unified Physics",
                            style = MiuixTheme.textStyles.headline1,
                            color = onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (strings.isIndonesian) {
                                "Beban termal dan pemrosesan lebih efisien untuk performa mulus jangka panjang"
                            } else {
                                "Closed-loop thermal modeling and adaptive silicon pacing for lasting smooth performance"
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = summaryInk,
                        )

                        Spacer(Modifier.height(14.dp))

                        Image(
                            painter = painterResource(id = R.drawable.hyperos_ota_banner),
                            contentDescription = "HyperOS Update Banner",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(168.dp)
                                .clip(RoundedCornerShape(18.dp)),
                        )

                        Spacer(Modifier.height(16.dp))

                        Text(
                            text = if (strings.isIndonesian) {
                                "Baru: Unified Physics Control Loop mengoptimalkan stabilitas sistem secara menyeluruh"
                            } else {
                                "New: Unified Physics Control Loop optimizes system-wide thermal stability"
                            },
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.SemiBold,
                            color = onSurface,
                        )

                        Spacer(Modifier.height(10.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            changelogBullets.forEach { line ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "•",
                                        style = MiuixTheme.textStyles.body2,
                                        fontWeight = FontWeight.Bold,
                                        color = onSurface,
                                    )
                                    Text(
                                        text = line,
                                        style = MiuixTheme.textStyles.body2,
                                        color = onSurface.copy(alpha = 0.88f),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.75.dp)
                                .background(dividerTint),
                        )
                        Spacer(Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Module v$installedModule",
                                style = MiuixTheme.textStyles.footnote1,
                                color = summaryInk,
                            )
                            Text(
                                text = "Companion v$installedApp",
                                style = MiuixTheme.textStyles.footnote1,
                                color = summaryInk,
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        TextButton(
                            text = when {
                                checking -> if (strings.isIndonesian) "Memeriksa..." else "Checking..."
                                hasUpdate -> if (strings.isIndonesian) "Unduh v$latestVer" else "Download v$latestVer"
                                else -> if (strings.isIndonesian) "Periksa pembaruan" else "Check for updates"
                            },
                            onClick = {
                                if (hasUpdate) {
                                    onOpenTrustedUrl(primaryDownloadUrl)
                                } else {
                                    onCheckNow()
                                }
                            },
                            enabled = !checking,
                            colors = if (hasUpdate) {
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

        // Spring-animated HyperOS Floating Popup Menu (top-right ⋮)
        HyperOsAnimatedOverflowOverlay(
            visible = showOverflowMenu,
            onDismiss = { showOverflowMenu = false },
            items = listOf(
                HyperOsPopupMenuItem(
                    title = if (strings.isIndonesian) "Unduh paket terbaru" else "Download latest package",
                    onClick = {
                        showOverflowMenu = false
                        onOpenTrustedUrl(primaryDownloadUrl)
                    },
                ),
                HyperOsPopupMenuItem(
                    title = if (strings.isIndonesian) "Periksa pembaruan" else "Check for updates",
                    onClick = {
                        showOverflowMenu = false
                        onCheckNow()
                    },
                ),
                HyperOsPopupMenuItem(
                    title = "GitHub Releases",
                    onClick = {
                        showOverflowMenu = false
                        onOpenTrustedUrl(RELEASES_URL)
                    },
                ),
            ),
        )
    }
}

internal data class HyperOsPopupMenuItem(
    val title: String,
    val showDot: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Authentic HyperOS 4 spring-animated floating overflow menu overlay.
 * Scales smoothly from the top-right anchor with soft elevation shadow.
 */
@Composable
internal fun HyperOsAnimatedOverflowOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    items: List<HyperOsPopupMenuItem>,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val menuBg = if (dark) Color(0xFF28282D) else Color.White
    val onSurface = MiuixTheme.colorScheme.onSurface
    val primaryBlue = MiuixTheme.colorScheme.primary

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(120)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (dark) 0.24f else 0.12f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(160)) + scaleIn(
                initialScale = 0.86f,
                transformOrigin = TransformOrigin(1f, 0f),
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 540f),
            ),
            exit = fadeOut(tween(120)) + scaleOut(
                targetScale = 0.90f,
                transformOrigin = TransformOrigin(1f, 0f),
                animationSpec = tween(120),
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 56.dp, end = 14.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(232.dp)
                    .shadow(
                        elevation = 20.dp,
                        shape = RoundedCornerShape(22.dp),
                        ambientColor = Color.Black.copy(alpha = 0.35f),
                        spotColor = Color.Black.copy(alpha = 0.35f),
                    )
                    .clip(RoundedCornerShape(22.dp))
                    .background(menuBg)
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(onClick = item.onClick)
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.title,
                                style = MiuixTheme.textStyles.body1,
                                fontWeight = FontWeight.Medium,
                                color = onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (item.showDot) {
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(primaryBlue),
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
internal fun HyperOsMoreDotsIcon(tint: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val cx = size.width / 2f
        val r = 1.8.dp.toPx()
        drawCircle(color = tint, radius = r, center = Offset(cx, size.height * 0.22f))
        drawCircle(color = tint, radius = r, center = Offset(cx, size.height * 0.50f))
        drawCircle(color = tint, radius = r, center = Offset(cx, size.height * 0.78f))
    }
}
