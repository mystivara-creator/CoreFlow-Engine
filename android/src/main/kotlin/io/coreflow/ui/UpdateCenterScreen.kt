package io.coreflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowManager
import io.coreflow.CoreFlowUpdateChecker
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

private const val RELEASES_URL = "https://github.com/mystivara-creator/CoreFlow-Engine/releases"

/**
 * Pure HyperOS 4 OTA Update Center Screen.
 * Mirrors native Xiaomi HyperOS Updater:
 * - Centered bold "CoreFlow Engine" hero + version build string
 * - Top-right 3-dot HyperOS popup menu (Download latest package, GitHub Releases, Check now)
 * - Sculptural frosted blue glass fan-blades card + release changelog + bottom pill CTA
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
    val pillBg = onSurface.copy(alpha = if (dark) 0.10f else 0.065f)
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: Back < on left, ⋮ menu on right (Xiaomi Updater layout)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    HyperOsBackChevron(tint = onSurface)
                }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { showOverflowMenu = !showOverflowMenu },
                    contentAlignment = Alignment.Center,
                ) {
                    HyperOsMoreDotsIcon(tint = onSurface)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .scrollEndHaptic(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Centered Xiaomi HyperOS Updater Hero
                item(key = "ota_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 10.dp),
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
                            fontSize = 13.sp,
                            color = summaryInk,
                            letterSpacing = 0.2.sp,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = statusText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Main Xiaomi Updater Experience & Changelog Card
                item(key = "ota_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 24.dp,
                        insideMargin = PaddingValues(18.dp),
                    ) {
                        Text(
                            text = if (strings.isIndonesian) "Unified Physics" else "Unified Physics",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (strings.isIndonesian) {
                                "Beban termal dan pemrosesan lebih efisien untuk performa mulus jangka panjang"
                            } else {
                                "Closed-loop thermal modeling and adaptive silicon pacing for lasting smooth performance"
                            },
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            color = summaryInk,
                        )

                        Spacer(Modifier.height(14.dp))

                        // Sculptural HyperOS Frosted Blue Glass Fan Artwork
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(162.dp)
                                .clip(RoundedCornerShape(18.dp)),
                        ) {
                            HyperOsOtaFanArtwork(modifier = Modifier.fillMaxSize())
                        }

                        Spacer(Modifier.height(16.dp))

                        Text(
                            text = if (strings.isIndonesian) {
                                "Baru: Unified Physics Control Loop mengoptimalkan stabilitas sistem secara menyeluruh"
                            } else {
                                "New: Unified Physics Control Loop optimizes system-wide thermal stability"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 19.sp,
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
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = onSurface,
                                    )
                                    Text(
                                        text = line,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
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

                        // Compact Module & App version strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Module v$installedModule",
                                fontSize = 12.sp,
                                color = summaryInk,
                            )
                            Text(
                                text = "Companion v$installedApp",
                                fontSize = 12.sp,
                                color = summaryInk,
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        // Bottom Full-Width Pill Button (matching Xiaomi Community / Check Updates pill)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(CircleShape)
                                .background(if (hasUpdate) primaryBlue else pillBg)
                                .clickable(enabled = !checking) {
                                    if (hasUpdate) {
                                        onOpenTrustedUrl(primaryDownloadUrl)
                                    } else {
                                        onCheckNow()
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = when {
                                    checking -> if (strings.isIndonesian) "Memeriksa..." else "Checking..."
                                    hasUpdate -> if (strings.isIndonesian) "Unduh v$latestVer" else "Download v$latestVer"
                                    else -> if (strings.isIndonesian) "Periksa pembaruan" else "Check for updates"
                                },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (hasUpdate) MiuixTheme.colorScheme.onPrimary else onSurface,
                            )
                        }
                    }
                }
            }
        }

        // Authentic HyperOS Floating Popup Menu (top-right ⋮)
        if (showOverflowMenu) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showOverflowMenu = false },
            )
            HyperOsFloatingPopupMenu(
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
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 54.dp, end = 14.dp),
            )
        }
    }
}

@Composable
private fun HyperOsOtaFanArtwork(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Soft ice-blue backdrop matching Xiaomi HyperOS 4 Updater banner
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFDCE9F8), Color(0xFFEEF5FC)),
            ),
        )
        val cx = w * 0.50f
        val cy = h * 0.98f

        data class BladeSpec(
            val c1x: Float,
            val c1y: Float,
            val tx: Float,
            val ty: Float,
            val c2x: Float,
            val c2y: Float,
        )
        val blades = listOf(
            BladeSpec(-0.34f, -0.10f, -0.39f, -0.78f, -0.14f, -0.38f),
            BladeSpec(-0.24f, -0.22f, -0.24f, -0.88f, -0.04f, -0.36f),
            BladeSpec(-0.13f, -0.32f, -0.06f, -0.92f, 0.04f, -0.32f),
            BladeSpec(-0.01f, -0.36f, 0.14f, -0.90f, 0.11f, -0.28f),
            BladeSpec(0.11f, -0.31f, 0.32f, -0.76f, 0.19f, -0.17f),
            BladeSpec(0.20f, -0.18f, 0.44f, -0.44f, 0.23f, -0.06f),
        )
        blades.forEach { b ->
            val path = Path().apply {
                moveTo(cx, cy)
                cubicTo(
                    cx + w * b.c1x,
                    cy + h * b.c1y,
                    cx + w * b.tx * 1.06f,
                    cy + h * b.ty * 0.78f,
                    cx + w * b.tx,
                    cy + h * b.ty,
                )
                cubicTo(
                    cx + w * b.tx * 0.65f,
                    cy + h * b.ty * 0.70f,
                    cx + w * b.c2x,
                    cy + h * b.c2y,
                    cx,
                    cy,
                )
                close()
            }
            drawPath(
                path = path,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.90f),
                        Color(0xFFB3DAFF).copy(alpha = 0.74f),
                        Color(0xFF479BFF).copy(alpha = 0.84f),
                    ),
                    start = Offset(cx + w * b.tx, cy + h * b.ty),
                    end = Offset(cx, cy),
                ),
            )
            drawPath(
                path = path,
                color = Color(0xFF2D82F6).copy(alpha = 0.55f),
                style = Stroke(width = 1.2.dp.toPx()),
            )
        }
    }
}

internal data class HyperOsPopupMenuItem(
    val title: String,
    val showDot: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
internal fun HyperOsFloatingPopupMenu(
    items: List<HyperOsPopupMenuItem>,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val menuBg = if (dark) Color(0xFF26262A) else Color.White
    val onSurface = MiuixTheme.colorScheme.onSurface
    val primaryBlue = MiuixTheme.colorScheme.primary
    val borderColor = onSurface.copy(alpha = if (dark) 0.10f else 0.08f)

    Box(
        modifier = modifier
            .width(226.dp)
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
                        fontSize = 15.sp,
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
    @Suppress("UNUSED_VARIABLE")
    val unusedBorder = borderColor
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
