package io.coreflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.coreflow.BuildConfig
import io.coreflow.CoreFlowUpdateChecker
import io.coreflow.R
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Stopwatch
import top.yukonga.miuix.kmp.icon.extended.Timer
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale

/**
 * Authentic Apple iOS 26/27 Native Launch Screen:
 * - Obsidian (#000000) / Alabaster (#F2F2F7) full-bleed canvas with subtle sapphire studio halo
 * - Centered CoreFlow brand squircle framed by a delicate diagonal Liquid Glass rim
 * - Minimalist 12-spoke Apple UIActivityIndicatorView and quiet status line at bottom
 */
@Composable
fun CoreFlowStartupSplash(
    isIndonesian: Boolean,
    statusLabel: String,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val indigoInk = IosPalette.indigo(dark)
    val canvasBg = if (dark) Color.Black else Color(0xFFF2F2F7)
    val inkPrimary = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val inkSecondary = if (dark) Color(0xFF8E8E93) else Color(0xFF6E6E73)
    val emblemShape = RoundedCornerShape(22.dp)
    val emblemRim = if (dark) {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.42f),
            0.5f to blueInk.copy(alpha = 0.24f),
            1f to Color.White.copy(alpha = 0.22f),
        )
    } else {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.98f),
            0.5f to blueInk.copy(alpha = 0.16f),
            1f to Color.White.copy(alpha = 0.88f),
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(canvasBg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Subtle iOS sapphire studio halo behind brand emblem
        Box(
            modifier = Modifier
                .size(340.dp)
                .align(Alignment.Center)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            blueInk.copy(alpha = if (dark) 0.16f else 0.08f),
                            indigoInk.copy(alpha = if (dark) 0.06f else 0.03f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(82.dp)
                    .shadow(
                        elevation = if (dark) 22.dp else 14.dp,
                        shape = emblemShape,
                        ambientColor = blueInk.copy(alpha = if (dark) 0.35f else 0.16f),
                        spotColor = Color.Black.copy(alpha = if (dark) 0.72f else 0.16f),
                    )
                    .clip(emblemShape)
                    .border(1.dp, emblemRim, emblemShape),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_coreflow_brand),
                    contentDescription = "CoreFlow",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = "CoreFlow",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
                color = inkPrimary,
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = "v${BuildConfig.VERSION_NAME}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.3.sp,
                color = inkSecondary,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 28.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IosActivityIndicator(
                size = 20.dp,
                tint = inkSecondary,
            )
            Text(
                text = statusLabel.ifBlank {
                    if (isIndonesian) "Menyiapkan CoreFlow..." else "Preparing CoreFlow..."
                },
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Normal,
                color = inkSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private data class IosWelcomeFeature(
    val icon: ImageVector,
    val accent: Color,
    val title: String,
    val description: String,
)

/**
 * Authentic Apple iOS OBWelcomeController ("Welcome to CoreFlow"):
 * - Clean Apple layout with large centered title, tinted squircle icon+copy rows,
 *   quiet bottom safety footnote, and full-width iOS sapphire pill Continue button.
 */
@Composable
fun CoreFlowOnboardingScreen(
    isIndonesian: Boolean,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val orangeInk = IosPalette.orange(dark)
    val indigoInk = IosPalette.indigo(dark)
    val greenInk = IosPalette.green(dark)
    val haptic = LocalHapticFeedback.current
    val canvasBg = if (dark) Color.Black else Color(0xFFF2F2F7)
    val inkPrimary = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val inkSecondary = if (dark) Color(0xFF8E8E93) else Color(0xFF6E6E73)
    val emblemShape = RoundedCornerShape(18.dp)

    val features = remember(isIndonesian, dark) {
        if (isIndonesian) {
            listOf(
                IosWelcomeFeature(
                    icon = MiuixIcons.Tune,
                    accent = blueInk,
                    title = "Otonom Tanpa Profil Manual",
                    description = "Membaca sentuhan, guliran, dan beban game 3D secara real-time lalu menyesuaikan performa otomatis dalam milidetik.",
                ),
                IosWelcomeFeature(
                    icon = MiuixIcons.Timer,
                    accent = orangeInk,
                    title = "Fisika Termal & Daya Silikon",
                    description = "Mempelajari karakter panas perangkat (RC Thermal & Silicon EDP) agar ponsel tetap adem, stabil, dan efisien.",
                ),
                IosWelcomeFeature(
                    icon = MiuixIcons.Stopwatch,
                    accent = indigoInk,
                    title = "Frame Pacing & App DNA",
                    description = "Menjaga kehalusan layar 60–144Hz dan mempelajari kebiasaan aplikasi favoritmu secara aman di perangkat.",
                ),
                IosWelcomeFeature(
                    icon = MiuixIcons.Ok,
                    accent = greenInk,
                    title = "Aman & Rollback Sekali Ketuk",
                    description = "Setiap perubahan tercatat di jurnal CFJ4, bekerja harmonis bersama OEM, dan dapat dipulihkan ke bawaan pabrik kapan saja.",
                ),
            )
        } else {
            listOf(
                IosWelcomeFeature(
                    icon = MiuixIcons.Tune,
                    accent = blueInk,
                    title = "Zero-Profile Autonomous Engine",
                    description = "Senses touch, scrolling, and 3D games in real time and adapts kernel headroom automatically in milliseconds.",
                ),
                IosWelcomeFeature(
                    icon = MiuixIcons.Timer,
                    accent = orangeInk,
                    title = "Thermal Physics & Silicon Power",
                    description = "Learns your chassis thermal model (RC Thermal & Silicon EDP) to keep temperatures steady and battery efficient.",
                ),
                IosWelcomeFeature(
                    icon = MiuixIcons.Stopwatch,
                    accent = indigoInk,
                    title = "Fluid Frame Pacing & App DNA",
                    description = "Protects 60–144Hz smoothness while learning your daily apps on-device without manual profile switching.",
                ),
                IosWelcomeFeature(
                    icon = MiuixIcons.Ok,
                    accent = greenInk,
                    title = "Zero-Trace OEM Safety",
                    description = "Every node is journaled in CFJ4, cooperates peacefully with vendor daemons, and restores stock defaults in one tap.",
                ),
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(canvasBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(34.dp))

            Box(
                modifier = Modifier
                    .size(64.dp)
                    .shadow(
                        elevation = if (dark) 16.dp else 10.dp,
                        shape = emblemShape,
                        ambientColor = blueInk.copy(alpha = if (dark) 0.28f else 0.14f),
                        spotColor = Color.Black.copy(alpha = if (dark) 0.60f else 0.14f),
                    )
                    .clip(emblemShape)
                    .border(
                        0.9.dp,
                        if (dark) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.92f),
                        emblemShape,
                    ),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_coreflow_brand),
                    contentDescription = "CoreFlow",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = if (isIndonesian) "Selamat Datang di\nCoreFlow" else "Welcome to\nCoreFlow",
                fontSize = 31.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.7).sp,
                color = inkPrimary,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(blueInk.copy(alpha = if (dark) 0.16f else 0.10f))
                    .border(
                        0.6.dp,
                        blueInk.copy(alpha = if (dark) 0.30f else 0.20f),
                        RoundedCornerShape(999.dp),
                    )
                    .padding(horizontal = 11.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · Zero-Profile Autonomous",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = blueInk,
                )
            }

            Spacer(Modifier.height(32.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                for (item in features) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        IosIconBadge(
                            icon = item.icon,
                            tint = item.accent,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = item.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.15).sp,
                                color = inkPrimary,
                            )
                            Text(
                                text = item.description,
                                fontSize = 13.sp,
                                lineHeight = 18.5.sp,
                                color = inkSecondary,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (isIndonesian) {
                    "CoreFlow berjalan 100% lokal di perangkat tanpa pelacakan dan dapat dijeda kapan saja."
                } else {
                    "CoreFlow runs 100% locally on-device with zero telemetry tracking and can be paused anytime."
                },
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            IosPrimaryButton(
                text = if (isIndonesian) "Lanjutkan" else "Continue",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onFinish()
                },
                height = 50.dp,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun parseChangelogInlineMarkdown(
    raw: String,
    strongColor: Color,
    codeColor: Color,
    codeBg: Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    val n = raw.length
    while (i < n) {
        if (i + 1 < n && raw[i] == '*' && raw[i + 1] == '*') {
            val end = raw.indexOf("**", startIndex = i + 2)
            if (end > i + 2) {
                val inner = raw.substring(i + 2, end)
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = strongColor)) {
                    var j = 0
                    while (j < inner.length) {
                        if (inner[j] == '`') {
                            val cEnd = inner.indexOf('`', startIndex = j + 1)
                            if (cEnd > j + 1) {
                                withStyle(
                                    SpanStyle(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        color = codeColor,
                                        background = codeBg,
                                    ),
                                ) {
                                    append(" ${inner.substring(j + 1, cEnd)} ")
                                }
                                j = cEnd + 1
                                continue
                            }
                        }
                        append(inner[j])
                        j++
                    }
                }
                i = end + 2
                continue
            }
        }
        if (raw[i] == '`') {
            val end = raw.indexOf('`', startIndex = i + 1)
            if (end > i + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = codeColor,
                        background = codeBg,
                    ),
                ) {
                    append(" ${raw.substring(i + 1, end)} ")
                }
                i = end + 1
                continue
            }
        }
        append(raw[i])
        i++
    }
}

@Composable
fun CoreFlowChangelogMarkdown(
    markdown: String,
    modifier: Modifier = Modifier,
    maxItems: Int = Int.MAX_VALUE,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val strongColor = MiuixTheme.colorScheme.onSurface
    val bodyColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val codeColor = blueInk
    val codeBg = blueInk.copy(alpha = if (dark) 0.16f else 0.09f)

    val lines = remember(markdown) {
        markdown.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("---") }
            .toList()
    }
    val visibleLines = if (maxItems < lines.size) lines.take(maxItems) else lines

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (line in visibleLines) {
            when {
                line.startsWith("##") -> {
                    val heading = line.trimStart('#').trim()
                    if (heading.isNotEmpty()) {
                        Text(
                            text = parseChangelogInlineMarkdown(heading, strongColor, codeColor, codeBg),
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.Bold,
                            color = strongColor,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") -> {
                    val content = line.drop(2).trim()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(blueInk.copy(alpha = 0.78f)),
                        )
                        Text(
                            text = parseChangelogInlineMarkdown(content, strongColor, codeColor, codeBg),
                            style = MiuixTheme.textStyles.footnote1,
                            color = bodyColor,
                            lineHeight = 19.sp,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                else -> {
                    Text(
                        text = parseChangelogInlineMarkdown(line, strongColor, codeColor, codeBg),
                        style = MiuixTheme.textStyles.footnote1,
                        color = bodyColor,
                        lineHeight = 19.sp,
                    )
                }
            }
        }
    }
}

private fun formatUpdaterBytes(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    return String.format(Locale.US, "%.1f MB", kb / 1024.0)
}

/**
 * Apple iOS 26/27 Liquid Glass Software Update Sheet.
 */
@Composable
fun CoreFlowUpdatePopupDialog(
    isIndonesian: Boolean,
    report: CoreFlowUpdateChecker.UpdateCheckReport,
    onOpenUpdateCenter: () -> Unit,
    onDirectDownload: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val greenInk = IosPalette.green(dark)
    var expandedChangelog by remember { mutableStateOf(false) }

    val directUrl = when {
        report.appUpdateAvailable && !report.apkDownloadUrl.isNullOrBlank() -> report.apkDownloadUrl
        report.moduleUpdateAvailable && !report.zipDownloadUrl.isNullOrBlank() -> report.zipDownloadUrl
        else -> null
    }
    val primarySize = when {
        report.appUpdateAvailable && !report.apkDownloadUrl.isNullOrBlank() -> formatUpdaterBytes(report.apkSizeBytes)
        report.moduleUpdateAvailable && !report.zipDownloadUrl.isNullOrBlank() -> formatUpdaterBytes(report.zipSizeBytes)
        else -> ""
    }
    val primaryLabel = when {
        report.appUpdateAvailable && !report.apkDownloadUrl.isNullOrBlank() -> {
            val base = if (isIndonesian) "Unduh Companion APK" else "Download Companion APK"
            if (primarySize.isNotEmpty()) "$base ($primarySize)" else base
        }
        report.moduleUpdateAvailable && !report.zipDownloadUrl.isNullOrBlank() -> {
            val base = if (isIndonesian) "Unduh Modul ZIP" else "Download Module ZIP"
            if (primarySize.isNotEmpty()) "$base ($primarySize)" else base
        }
        else -> if (isIndonesian) "Buka Update Center" else "Open Update Center"
    }

    val metaParts = buildList {
        val modSz = formatUpdaterBytes(report.zipSizeBytes)
        val apkSz = formatUpdaterBytes(report.apkSizeBytes)
        if (modSz.isNotEmpty()) add("ZIP $modSz")
        if (apkSz.isNotEmpty()) add("APK $apkSz")
        val dateOnly = report.publishedAt.take(10)
        if (dateOnly.length == 10 && dateOnly[4] == '-') add(dateOnly)
    }

    val modalShape = RoundedCornerShape(30.dp)
    val modalBg = if (dark) Color(0xFF1A1A1D).copy(alpha = 0.94f) else Color.White.copy(alpha = 0.95f)
    val modalRim = if (dark) {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.34f),
            0.45f to Color.White.copy(alpha = 0.06f),
            1f to Color.White.copy(alpha = 0.22f),
        )
    } else {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.98f),
            0.5f to Color.Black.copy(alpha = 0.07f),
            1f to Color.White.copy(alpha = 0.88f),
        )
    }
    val wellBg = if (dark) Color.White.copy(alpha = 0.06f) else Color(0xFFF2F2F7)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(if (expandedChangelog) 0.95f else 0.91f)
                .fillMaxHeight(if (expandedChangelog) 0.90f else 0.78f)
                .shadow(
                    elevation = if (dark) 28.dp else 20.dp,
                    shape = modalShape,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.65f else 0.16f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.70f else 0.20f),
                )
                .clip(modalShape)
                .background(modalBg)
                .border(1.1.dp, modalRim, modalShape),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(greenInk),
                        )
                        Text(
                            text = if (isIndonesian) "Pembaruan Perangkat Lunak" else "Software Update",
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Text(
                        text = if (expandedChangelog) {
                            if (isIndonesian) "Perkecil" else "Collapse"
                        } else {
                            if (isIndonesian) "Perbesar" else "Expand"
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.SemiBold,
                        color = blueInk,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(blueInk.copy(alpha = if (dark) 0.16f else 0.10f))
                            .clickable { expandedChangelog = !expandedChangelog }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }

                Spacer(Modifier.height(12.dp))

                if (!expandedChangelog) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(wellBg)
                            .border(
                                0.7.dp,
                                blueInk.copy(alpha = if (dark) 0.24f else 0.16f),
                                RoundedCornerShape(22.dp),
                            )
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "COREFLOW ENGINE",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = blueInk,
                                letterSpacing = 1.4.sp,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "v${report.latestVersion}",
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                letterSpacing = (-0.6).sp,
                            )
                            if (metaParts.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = metaParts.joinToString("  ·  "),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(wellBg)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (report.moduleUpdateAvailable) {
                            val fromMod = report.installedModuleVersion.trim().takeIf { it.isNotEmpty() }
                                ?.let { "v$it" }
                                ?: if (isIndonesian) "Belum terpasang" else "Not installed"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (isIndonesian) "Modul Engine" else "Engine Module",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                Text(
                                    text = "$fromMod  →  v${report.latestVersion}",
                                    style = MiuixTheme.textStyles.footnote1,
                                    fontWeight = FontWeight.SemiBold,
                                    color = blueInk,
                                )
                            }
                        }
                        if (report.appUpdateAvailable) {
                            val fromApp = report.installedAppVersion.trim().takeIf { it.isNotEmpty() }
                                ?.let { "v$it" }
                                ?: "v${CoreFlowUpdateChecker.normalizeVersion(BuildConfig.VERSION_NAME)}"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Companion App",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                                Text(
                                    text = "$fromApp  →  v${report.latestAppVersion.ifBlank { report.latestVersion }}",
                                    style = MiuixTheme.textStyles.footnote1,
                                    fontWeight = FontWeight.SemiBold,
                                    color = blueInk,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }

                Text(
                    text = if (isIndonesian) "Yang Baru di v${report.latestVersion}" else "What's New in v${report.latestVersion}",
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(wellBg)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    if (report.changelogSummary.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            CoreFlowChangelogMarkdown(markdown = report.changelogSummary)
                        }
                    } else {
                        Text(
                            text = if (isIndonesian) {
                                "Peningkatan stabilitas, efisiensi baterai, dan sinkronisasi mesin CoreFlow Engine."
                            } else {
                                "Stability, battery efficiency, and CoreFlow Engine synchronization improvements."
                            },
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                IosPrimaryButton(
                    text = primaryLabel,
                    onClick = {
                        if (directUrl != null) {
                            onDirectDownload(directUrl)
                        } else {
                            onOpenUpdateCenter()
                        }
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IosSecondaryButton(
                        text = "Update Center",
                        onClick = {
                            onDismiss()
                            onOpenUpdateCenter()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    IosSecondaryButton(
                        text = if (isIndonesian) "Nanti Saja" else "Later",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private data class StudioTopic(
    val id: String,
    val badge: String,
    val title: String,
    val shortSummary: String,
    val analogy: String,
    val whatItDoes: String,
    val liveStatus: String,
)

/**
 * CoreFlow Studio: Plain-language interactive guide & live glossary styled in pure monochrome iOS 26.
 * Supports authentic iOS interactive left-edge swipe-back via [IosInteractiveBackContainer].
 */
@Composable
fun CoreFlowStudioScreen(
    isIndonesian: Boolean,
    proMode: Boolean,
    status: io.coreflow.CoreFlowManager.DaemonStatus?,
    graphicsStackState: io.coreflow.GraphicsApiController.GraphicsStackState?,
    onToggleProMode: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val subtleBorder = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
    val inkPrimary = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    var expandedId by remember { mutableStateOf<String?>("auto") }

    val tempText = status?.socTempCelsius?.takeIf { it > 0f }
        ?.let { String.format(Locale.US, "%.1f°C", it) } ?: "--"
    val battPowerW = status?.batteryPower?.powerMw?.takeIf { it > 0f }
        ?.let { String.format(Locale.US, "%.2f W", it / 1000f) } ?: "--"
    val hzText = "${status?.hardware?.refreshHz ?: 60} Hz"
    val dnaCount = status?.hyperFluid?.appDnaLearned ?: 0
    val gpuText = graphicsStackState?.gpuModel?.takeIf { it.isNotBlank() && it != "Unknown" }
        ?: status?.graphics?.gpuModel?.takeIf { it.isNotBlank() && it != "Unknown" }
        ?: "System GPU"
    val vkText = graphicsStackState?.vulkanVersion?.takeIf { it.isNotBlank() }
        ?: if (status?.graphics?.vulkanAvailable == true) "Vulkan Ready" else "Auto"
    val angleText = if (graphicsStackState?.angleAvailable == true || status?.graphics?.angleAvailable == true) {
        if (isIndonesian) "ANGLE Siap" else "ANGLE Ready"
    } else {
        if (isIndonesian) "ANGLE Tidak Tersedia" else "No ANGLE"
    }
    val baselineNodes = status?.baselineNodesSnapshotted ?: 0
    val intel = status?.daemonIntelligence
    val cadenceText = intel?.awakeCadenceHz?.let { hz ->
        if (hz < 0.55f) String.format(Locale.US, "%.2f Hz", hz) else String.format(Locale.US, "%.1f Hz", hz)
    } ?: "1.0 Hz"
    val sensorHealthText = intel?.sensorHealth?.takeIf { it.isNotBlank() } ?: "healthy"
    val suppressedJanks = intel?.suppressedFalseJanks ?: 0L
    val preloaderBucket = intel?.preloaderBucket?.takeIf { it.isNotBlank() } ?: "day"
    val dwellFiltered = intel?.preloaderDwellFiltered ?: 0L

    val topics = remember(
        isIndonesian,
        tempText,
        battPowerW,
        hzText,
        dnaCount,
        gpuText,
        vkText,
        angleText,
        baselineNodes,
        cadenceText,
        sensorHealthText,
        suppressedJanks,
        preloaderBucket,
        dwellFiltered,
        status?.mode,
        status?.uclampSupported,
        status?.oemYieldedNodes,
    ) {
        if (isIndonesian) {
            listOf(
                StudioTopic(
                    id = "auto",
                    badge = "01",
                    title = "Otak Otonom (Zero-Profile)",
                    shortSummary = "Tidak perlu repot ganti mode Gaming / Hemat Daya secara manual.",
                    analogy = "Seperti transmisi otomatis mobil modern: CoreFlow membaca apakah kamu sedang membaca santai, scrolling cepat, atau main game 3D lalu menyesuaikan tenaga mesin sendiri dalam hitungan milidetik.",
                    whatItDoes = "Saat layar diam dan dingin, daemon otomatis melambat ke 0.33 Hz untuk menghemat baterai. Begitu jarimu menyentuh layar, ia langsung bangun dalam < 5 ms.",
                    liveStatus = "Di HP kamu sekarang: Mode ${status?.mode ?: "Siaga"} · Ritme $cadenceText · Sensor $sensorHealthText.",
                ),
                StudioTopic(
                    id = "thermal",
                    badge = "02",
                    title = "Penjaga Suhu & Baterai",
                    shortSummary = "Mencegah HP panas & frame drop sebelum throttling terjadi.",
                    analogy = "Seperti AC pintar yang menurunkan suhu sebelum ruangan terasa gerah, bukan menunggu kepanasan dulu baru bereaksi.",
                    whatItDoes = "CoreFlow mempelajari karakter panas HP-mu (RC Thermal & Silicon EDP) agar performa tetap stabil dan nyaman digenggam tanpa menguras baterai.",
                    liveStatus = "Di HP kamu sekarang: Suhu SoC $tempText · Daya $battPowerW.",
                ),
                StudioTopic(
                    id = "smooth",
                    badge = "03",
                    title = "Kelancaran Layar & Game",
                    shortSummary = "Scroll halus & FPS stabil tanpa boost palsu saat layar diam.",
                    analogy = "Memberi jalur tol prioritas khusus untuk gambar layar saat kamu sedang scroll atau main game, lalu mengembalikan jalur normal begitu kamu berhenti.",
                    whatItDoes = "Menggunakan fusi multi-sensor agar layar LTPO yang turun Hz saat diam tidak salah dianggap lag — hemat daya sekaligus responsif.",
                    liveStatus = "Di HP kamu sekarang: Panel $hzText · UClamp ${if (status?.uclampSupported == true) "Aktif" else "Standar"} · $suppressedJanks jank palsu dicegah.",
                ),
                StudioTopic(
                    id = "dna",
                    badge = "04",
                    title = "App DNA & Preloader Cerdas",
                    shortSummary = "Belajar kebiasaan aplikasi favoritmu secara aman & bersih.",
                    analogy = "Seperti barista yang hafal kopi favoritmu di pagi hari dan teh hangat di malam hari — aplikasi yang sering kamu buka disiapkan lebih cepat.",
                    whatItDoes = "Hanya aplikasi yang benar-benar kamu pakai lama (>= 15 detik) yang masuk App DNA. Keyboard, popup singkat, dan utilitas sistem otomatis disaring.",
                    liveStatus = "Di HP kamu sekarang: $dnaCount App DNA · Sesi $preloaderBucket · $dwellFiltered popup disaring.",
                ),
                StudioTopic(
                    id = "graphics",
                    badge = "05",
                    title = "API Grafis (Vulkan, SkiaVK, ANGLE)",
                    shortSummary = "Memanfaatkan jalur grafis modern Vulkan tanpa risiko bootloop.",
                    analogy = "ANGLE bekerja seperti penerjemah modern yang membuat game OpenGL lama berjalan di mesin Vulkan terbaru agar CPU lebih ringan.",
                    whatItDoes = "Semua pengaturan grafis bersifat dinamis dan bisa di-reset 1 ketuk. Disarankan biarkan Global ANGLE OFF dan aktifkan selektif per-game di tab Aplikasi.",
                    liveStatus = "Di HP kamu sekarang: $gpuText · $vkText · $angleText.",
                ),
                StudioTopic(
                    id = "safety",
                    badge = "06",
                    title = "Keamanan OEM & Rollback 1-Ketuk",
                    shortSummary = "Tidak pernah merusak partisi sistem dan selalu bisa kembali ke bawaan pabrik.",
                    analogy = "Sebelum mengubah satu angka pun, CoreFlow mencatat nilai asli pabrik di buku catatan (CFJ4). Jika terjadi konflik dengan sistem OEM, CoreFlow langsung mengalah dengan sopan.",
                    whatItDoes = "Menghapus modul atau menekan Reset/Rollback akan mengembalikan seluruh pengaturan ke kondisi bawaan pabrik dengan bersih.",
                    liveStatus = "Di HP kamu sekarang: $baselineNodes node baseline dijaga · ${status?.oemYieldedNodes ?: 0} node yield ke OEM.",
                ),
            )
        } else {
            listOf(
                StudioTopic(
                    id = "auto",
                    badge = "01",
                    title = "Autonomous Brain (Zero-Profile)",
                    shortSummary = "No manual Gaming / Battery profile switching needed.",
                    analogy = "Like a modern automatic transmission: CoreFlow senses whether you are reading, scrolling, or playing a 3D game and adapts smoothly in milliseconds.",
                    whatItDoes = "When the screen is calm and cool, the daemon slows down to 0.33 Hz to save battery. The instant you touch the screen, it wakes up in < 5 ms.",
                    liveStatus = "On your phone now: Mode ${status?.mode ?: "Idle"} · Cadence $cadenceText · Sensors $sensorHealthText.",
                ),
                StudioTopic(
                    id = "thermal",
                    badge = "02",
                    title = "Thermal & Battery Guardian",
                    shortSummary = "Prevents overheating & frame drops before throttling hits.",
                    analogy = "Like a smart thermostat that cools the room gently before it gets hot, instead of slamming the brakes after overheating.",
                    whatItDoes = "Learns your device's real heat & power curve (RC Thermal & Silicon EDP) to keep performance steady and comfortable.",
                    liveStatus = "On your phone now: SoC $tempText · Power $battPowerW.",
                ),
                StudioTopic(
                    id = "smooth",
                    badge = "03",
                    title = "Display & Game Fluidity",
                    shortSummary = "Silky scrolling & steady FPS without false boosts when idle.",
                    analogy = "Opens an express lane for rendering threads while you scroll or game, then closes it to save battery the moment the screen is still.",
                    whatItDoes = "Uses multi-sensor jank fusion so LTPO refresh drops while reading are never mistaken for lag.",
                    liveStatus = "On your phone now: $hzText display · UClamp ${if (status?.uclampSupported == true) "Active" else "Standard"} · $suppressedJanks false janks filtered.",
                ),
                StudioTopic(
                    id = "dna",
                    badge = "04",
                    title = "App DNA & Smart Preloader",
                    shortSummary = "Learns your real daily app habits cleanly and safely.",
                    analogy = "Like a barista who remembers your morning coffee and evening tea — your most-used apps open faster without cluttering memory.",
                    whatItDoes = "Only real apps you actively use (>= 15s) enter App DNA. Keyboards, brief popups, and system utilities are filtered out automatically.",
                    liveStatus = "On your phone now: $dnaCount App DNA · Bucket $preloaderBucket · $dwellFiltered transient filtered.",
                ),
                StudioTopic(
                    id = "graphics",
                    badge = "05",
                    title = "Graphics API (Vulkan, SkiaVK, ANGLE)",
                    shortSummary = "Modern Vulkan rendering pipeline with zero bootloop risk.",
                    analogy = "ANGLE acts like a modern translator that lets older OpenGL ES games run on top of Vulkan for lower CPU overhead.",
                    whatItDoes = "All graphics controls are dynamic and 1-tap reversible. Best practice: keep Global ANGLE OFF and enable it selectively per-game in the Apps tab.",
                    liveStatus = "On your phone now: $gpuText · $vkText · $angleText.",
                ),
                StudioTopic(
                    id = "safety",
                    badge = "06",
                    title = "OEM Safety & 1-Tap Rollback",
                    shortSummary = "Never modifies /system and always restores stock factory defaults.",
                    analogy = "Before touching any setting, CoreFlow records the stock factory value in a journal (CFJ4). If your ROM wants control of a node, CoreFlow yields politely.",
                    whatItDoes = "Tapping Reset/Rollback or uninstalling the module cleanly restores every single value back to stock.",
                    liveStatus = "On your phone now: $baselineNodes baseline nodes protected · ${status?.oemYieldedNodes ?: 0} OEM-yielded.",
                ),
            )
        }
    }

    val coreTopics = remember(topics) { topics.take(3) }
    val intelligenceTopics = remember(topics) { topics.drop(3) }

    IosInteractiveBackContainer(onBack = onBack) {
        Scaffold(
            topBar = {
                SmallTopAppBar(
                    title = "CoreFlow Studio",
                    color = Color.Transparent,
                    navigationIcon = {
                        IosLiquidGlassCircleButton(
                            icon = MiuixIcons.Back,
                            contentDescription = "Back",
                            onClick = onBack,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    },
                )
            },
        ) { innerPadding ->
            val surfaceColor = MiuixTheme.colorScheme.surface
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val h = size.height
                            if (h > 1f) {
                                val topPx = innerPadding.calculateTopPadding().toPx()
                                val fadeStart = ((topPx - 10.dp.toPx()) / h).coerceIn(0f, 0.25f)
                                val fadeEnd = ((topPx + 22.dp.toPx()) / h).coerceIn(fadeStart + 0.01f, 0.38f)
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        fadeStart to Color.Transparent,
                                        fadeEnd to Color.Black,
                                        1f to Color.Black,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                        }
                        .overScrollVertical()
                        .scrollEndHaptic(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = innerPadding.calculateTopPadding() + 10.dp,
                        bottom = innerPadding.calculateBottomPadding() + 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 1. Live Device Snapshot Hero Card
                    item {
                        val blueInk = IosPalette.blue(dark)
                        IosGroupedCard(
                            cornerRadius = 26.dp,
                            insideMargin = PaddingValues(18.dp),
                        ) {
                            Text(
                                text = if (isIndonesian) {
                                    "Panduan 1 Menit · Bahasa Manusiawi"
                                } else {
                                    "1-Minute Guide · Zero Kernel Jargon"
                                },
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = blueInk,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = if (isIndonesian) {
                                    "Kamu tidak perlu jadi ahli kernel untuk menikmati CoreFlow."
                                } else {
                                    "You don't need kernel expertise to enjoy CoreFlow."
                                },
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = inkPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (isIndonesian) {
                                    "Ketuk topik di bawah untuk melihat analogi sederhana beserta status langsung dari perangkatmu."
                                } else {
                                    "Tap any topic below for an everyday analogy paired with live telemetry from your phone."
                                },
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(if (dark) Color.Black.copy(alpha = 0.28f) else Color(0xFFF2F2F7))
                                    .border(0.6.dp, subtleBorder, RoundedCornerShape(16.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                StudioSnapshotStat(
                                    label = if (isIndonesian) "Suhu" else "Temp",
                                    value = tempText,
                                    color = IosPalette.orange(dark),
                                    modifier = Modifier.weight(1f),
                                )
                                StudioSnapshotStat(
                                    label = if (isIndonesian) "Layar" else "Display",
                                    value = hzText,
                                    color = IosPalette.teal(dark),
                                    modifier = Modifier.weight(1f),
                                )
                                StudioSnapshotStat(
                                    label = if (isIndonesian) "Daya" else "Power",
                                    value = battPowerW,
                                    color = IosPalette.green(dark),
                                    modifier = Modifier.weight(1f),
                                )
                                StudioSnapshotStat(
                                    label = "App DNA",
                                    value = "$dnaCount",
                                    color = IosPalette.indigo(dark),
                                    modifier = Modifier.weight(0.85f),
                                )
                            }
                        }
                    }

                    // 2. Section 1: Core Engine & Everyday Comfort
                    item {
                        IosSectionHeader(
                            title = if (isIndonesian) "Mesin Inti & Kenyamanan" else "Core Engine & Comfort",
                        )
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            coreTopics.forEach { topic ->
                                StudioTopicAccordionCard(
                                    topic = topic,
                                    expanded = expandedId == topic.id,
                                    dark = dark,
                                    subtleBorder = subtleBorder,
                                    isIndonesian = isIndonesian,
                                    onToggle = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        expandedId = if (expandedId == topic.id) null else topic.id
                                    },
                                )
                            }
                        }
                    }

                    // 3. Section 2: Intelligence, Graphics & Safety
                    item {
                        IosSectionHeader(
                            title = if (isIndonesian) "Kecerdasan, Grafis & Keamanan" else "Intelligence, Graphics & Safety",
                        )
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            intelligenceTopics.forEach { topic ->
                                StudioTopicAccordionCard(
                                    topic = topic,
                                    expanded = expandedId == topic.id,
                                    dark = dark,
                                    subtleBorder = subtleBorder,
                                    isIndonesian = isIndonesian,
                                    onToggle = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        expandedId = if (expandedId == topic.id) null else topic.id
                                    },
                                )
                            }
                        }
                    }

                    // 4. Experience Mode Switcher (iOS 26/27 Side-by-Side Selectable Cards)
                    item {
                        IosSectionHeader(
                            title = if (isIndonesian) "Mode Tampilan Companion" else "Companion Experience Mode",
                        )
                    }
                    item {
                        IosGroupedCard(
                            cornerRadius = 26.dp,
                            insideMargin = PaddingValues(14.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                StudioModeOptionCard(
                                    title = if (isIndonesian) "Mode Lite" else "Lite Mode",
                                    badge = if (isIndonesian) "Rekomendasi" else "Recommended",
                                    desc = if (isIndonesian) {
                                        "Ringkas, bersih, 4 tab tanpa istilah kernel rumit."
                                    } else {
                                        "Clean 4-tab view with plain human language."
                                    },
                                    accent = IosPalette.blue(dark),
                                    selected = !proMode,
                                    dark = dark,
                                    onClick = {
                                        if (proMode) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onToggleProMode(false)
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                                StudioModeOptionCard(
                                    title = if (isIndonesian) "Mode Pro" else "Pro Mode",
                                    badge = if (isIndonesian) "Teknis" else "Technical",
                                    desc = if (isIndonesian) {
                                        "5 tab penuh, Live AI, Graphics API, & audit kernel."
                                    } else {
                                        "Full 5 tabs, Live AI, Graphics API, & audit tools."
                                    },
                                    accent = IosPalette.indigo(dark),
                                    selected = proMode,
                                    dark = dark,
                                    onClick = {
                                        if (!proMode) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onToggleProMode(true)
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                        }
                    }
                }

                // Subtle top scroll fade under SmallTopAppBar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(innerPadding.calculateTopPadding() + 18.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                0.0f to surfaceColor.copy(alpha = 0.94f),
                                0.65f to surfaceColor.copy(alpha = 0.68f),
                                1.0f to Color.Transparent,
                            ),
                        ),
                )
            }
        }
    }
}

@Composable
private fun StudioSnapshotStat(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StudioTopicAccordionCard(
    topic: StudioTopic,
    expanded: Boolean,
    dark: Boolean,
    subtleBorder: Color,
    isIndonesian: Boolean,
    onToggle: () -> Unit,
) {
    val inkPrimary = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val topicTint = when (topic.id) {
        "auto" -> IosPalette.blue(dark)
        "thermal" -> IosPalette.orange(dark)
        "smooth" -> IosPalette.teal(dark)
        "dna" -> IosPalette.purple(dark)
        "graphics" -> IosPalette.indigo(dark)
        else -> IosPalette.green(dark)
    }
    val squircle = RoundedCornerShape(9.dp)
    val activeBorder = if (expanded) {
        topicTint.copy(alpha = if (dark) 0.48f else 0.36f)
    } else {
        null
    }

    IosGroupedCard(
        cornerRadius = 22.dp,
        insideMargin = PaddingValues(15.dp),
        borderColor = activeBorder,
        onClick = onToggle,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(squircle)
                    .background(
                        Brush.verticalGradient(
                            0f to topicTint,
                            1f to topicTint.copy(alpha = 0.85f),
                        ),
                    )
                    .border(
                        0.5.dp,
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.36f),
                            1f to Color.Transparent,
                        ),
                        squircle,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = topic.badge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = topic.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = inkPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = topic.shortSummary,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(topicTint.copy(alpha = if (dark) 0.18f else 0.11f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (expanded) "−" else "+",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = topicTint,
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.6.dp)
                        .background(subtleBorder),
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(topicTint.copy(alpha = if (dark) 0.11f else 0.06f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Column {
                        Text(
                            text = if (isIndonesian) "ANALOGI SEHARI-HARI" else "EVERYDAY ANALOGY",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp,
                            color = topicTint,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = topic.analogy,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = inkPrimary,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = topic.whatItDoes,
                    fontSize = 12.sp,
                    lineHeight = 17.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (dark) Color.White.copy(alpha = 0.05f) else Color(0xFFF2F2F7))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(IosPalette.green(dark)),
                    )
                    Text(
                        text = topic.liveStatus,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = inkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioModeOptionCard(
    title: String,
    badge: String,
    desc: String,
    accent: Color,
    selected: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val inkPrimary = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val shape = RoundedCornerShape(16.dp)
    val bg = when {
        selected -> accent.copy(alpha = if (dark) 0.18f else 0.10f)
        dark -> Color.White.copy(alpha = 0.04f)
        else -> Color(0xFFF5F5F7)
    }
    val border = if (selected) accent else (if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f))

    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 0.8.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(
                text = badge,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = inkPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = desc,
                fontSize = 11.sp,
                lineHeight = 15.5.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
