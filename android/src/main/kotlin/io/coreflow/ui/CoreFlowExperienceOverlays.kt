package io.coreflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun CoreFlowStartupSplash(
    isIndonesian: Boolean,
    statusLabel: String,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "CoreFlowSplashAnim")
    val sweepAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "RingSweep",
    )
    val pulse by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "CorePulse",
    )

    val bgColor = MiuixTheme.colorScheme.background
    val cyan = Color(0xFF00E5FF)
    val emerald = Color(0xFF10B981)
    val violet = Color(0xFF818CF8)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Box(
                modifier = Modifier.size(92.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 4.5.dp.toPx()
                    val pad = strokeWidth / 2f
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    drawCircle(
                        color = cyan.copy(alpha = 0.14f * pulse),
                        radius = size.minDimension * 0.48f,
                    )
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                cyan.copy(alpha = 0.35f),
                                cyan,
                                emerald,
                                violet,
                                Color.Transparent,
                            ),
                        ),
                        startAngle = sweepAngle,
                        sweepAngle = 250f,
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
                Text(
                    text = "CF",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MiuixTheme.colorScheme.onBackground,
                )
            }

            Spacer(Modifier.height(22.dp))
            Text(
                text = "CoreFlow Engine",
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(cyan.copy(alpha = 0.14f))
                    .border(BorderStroke(1.dp, cyan.copy(alpha = 0.35f)), RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · Zero-Profile Autonomous",
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.SemiBold,
                    color = cyan,
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = statusLabel.ifBlank {
                    if (isIndonesian) "Menyiapkan telemetri otonom..." else "Initializing autonomous telemetry..."
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private data class OnboardingPillar(
    val badge: String,
    val title: String,
    val description: String,
    val accent: Color,
)

@Composable
fun CoreFlowOnboardingScreen(
    isIndonesian: Boolean,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pillars = if (isIndonesian) {
        listOf(
            OnboardingPillar(
                badge = "OTONOM 100%",
                title = "Tanpa Profil Manual (Zero-Profile)",
                description = "CoreFlow adalah daemon kernel C++23 + Rust yang membaca sentuhan, scroll, beban aplikasi, dan game 3D secara real-time — cukup pasang dan pakai tanpa gonta-ganti profil.",
                accent = Color(0xFF00E5FF),
            ),
            OnboardingPillar(
                badge = "FISIKA TERMAL & EDP",
                title = "Model RC Termal & Lutut Silikon",
                description = "Mempelajari karakteristik panas casing (R_θ, τ) dan kurva daya silikon (CFEDP2) langsung dari perangkatmu. Otomatis menyesuaikan anggaran daya di suhu ruangan maupun saat memakai cooler.",
                accent = Color(0xFF10B981),
            ),
            OnboardingPillar(
                badge = "P99 & KAUSAL",
                title = "Kendali Frame p99 & Verifikasi Kausal",
                description = "Menjaga respons layar 60–144Hz tetap mulus dengan kendali deadline p99, sekaligus menguji efektivitas tiap knob kernel (CFEM2) agar fitur tanpa manfaat otomatis dilewati.",
                accent = Color(0xFFA78BFA),
            ),
            OnboardingPillar(
                badge = "AMAN & ZERO-WEAR",
                title = "Rollback Penuh & Co-op OEM",
                description = "Setiap perubahan tercatat di jurnal CFJ4 untuk pemulihan instan, bekerja kooperatif dengan daemon OEM tanpa perang tulis, serta mendukung eksklusi Stock OEM per aplikasi.",
                accent = Color(0xFFF59E0B),
            ),
        )
    } else {
        listOf(
            OnboardingPillar(
                badge = "100% AUTONOMOUS",
                title = "Zero-Profile Adaptive Control",
                description = "CoreFlow is a native C++23 + Rust kernel daemon that adapts in real time to touch, scrolling, app launches, and 3D games — install once and let it work with zero manual profile switching.",
                accent = Color(0xFF00E5FF),
            ),
            OnboardingPillar(
                badge = "RC THERMAL & EDP",
                title = "Online Thermal Physics & Silicon Knee",
                description = "Learns your device's real chassis thermal model (R_θ, τ) and silicon power curve (CFEDP2) on-device — automatically scaling power headroom for ambient heat or external coolers.",
                accent = Color(0xFF10B981),
            ),
            OnboardingPillar(
                badge = "P99 & CAUSAL",
                title = "Per-Frame p99 & Causal Verification",
                description = "Protects 60–144Hz fluidity via p99 frame deadline control while continuously verifying each kernel actuator (CFEM2) and auto-bypassing ineffective OEM knobs.",
                accent = Color(0xFFA78BFA),
            ),
            OnboardingPillar(
                badge = "SAFE & ZERO-WEAR",
                title = "CFJ4 Rollback & OEM Co-op",
                description = "Every change is journaled in CFJ4 for clean recovery, cooperates peacefully with vendor daemons without write-wars, and supports per-app Stock OEM exclusion.",
                accent = Color(0xFFF59E0B),
            ),
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF00E5FF).copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = if (isIndonesian) "SELAMAT DATANG · v${BuildConfig.VERSION_NAME}" else "WELCOME · v${BuildConfig.VERSION_NAME}",
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF00E5FF),
                )
            }
            Text(
                text = if (isIndonesian) "Kenalan dengan CoreFlow Engine" else "Meet CoreFlow Engine",
                style = MiuixTheme.textStyles.title1,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onBackground,
            )
            Text(
                text = if (isIndonesian) {
                    "Mesin optimasi kernel Android otonom berbasis fisika untuk performa stabil, suhu terjaga, dan efisiensi daya nyata."
                } else {
                    "An autonomous, physics-driven Android kernel framework built for steady frame pacing, controlled thermals, and real power efficiency."
                },
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(4.dp))

            for (pillar in pillars) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            BorderStroke(1.dp, pillar.accent.copy(alpha = 0.28f)),
                            RoundedCornerShape(16.dp),
                        ),
                    insideMargin = PaddingValues(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(pillar.accent),
                        )
                        Text(
                            text = pillar.badge,
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.Bold,
                            color = pillar.accent,
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = pillar.title,
                        style = MiuixTheme.textStyles.headline2,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = pillar.description,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(10.dp))
        TextButton(
            text = if (isIndonesian) "Mulai Gunakan CoreFlow" else "Get Started",
            onClick = onFinish,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.fillMaxWidth(),
        )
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
                    // Render inline backticks inside bold spans cleanly as well.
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
    val accent = Color(0xFF0D84FF)
    val strongColor = MiuixTheme.colorScheme.onSurface
    val bodyColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val codeColor = Color(0xFF0284C7)
    val codeBg = accent.copy(alpha = 0.10f)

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
                                .padding(top = 6.dp)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(accent),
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
    if (kb < 1024.0) return String.format("%.0f KB", kb)
    return String.format("%.1f MB", kb / 1024.0)
}

@Composable
fun CoreFlowUpdatePopupDialog(
    isIndonesian: Boolean,
    report: CoreFlowUpdateChecker.UpdateCheckReport,
    onOpenUpdateCenter: () -> Unit,
    onDirectDownload: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val hyperBlue = Color(0xFF0D84FF)
    val hyperCyan = Color(0xFF00C2FF)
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(if (expandedChangelog) 0.96f else 0.92f)
                .fillMaxHeight(if (expandedChangelog) 0.92f else 0.80f)
                .border(BorderStroke(1.dp, hyperBlue.copy(alpha = 0.22f)), RoundedCornerShape(26.dp)),
            insideMargin = PaddingValues(0.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                // HyperOS Updater Top Bar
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
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(hyperBlue),
                        )
                        Text(
                            text = if (isIndonesian) "Pembaruan Sistem" else "System Updater",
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
                        color = hyperBlue,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(hyperBlue.copy(alpha = 0.10f))
                            .clickable { expandedChangelog = !expandedChangelog }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Signature Xiaomi / HyperOS Updater Hero Banner (compact when expanded)
                if (!expandedChangelog) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        hyperBlue.copy(alpha = 0.14f),
                                        hyperCyan.copy(alpha = 0.08f),
                                        MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    ),
                                ),
                            )
                            .border(
                                BorderStroke(1.dp, hyperBlue.copy(alpha = 0.18f)),
                                RoundedCornerShape(20.dp),
                            )
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "CFAE · COREFLOW ENGINE",
                                style = MiuixTheme.textStyles.footnote1,
                                fontWeight = FontWeight.Bold,
                                color = hyperBlue,
                                letterSpacing = 1.4.sp,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "v${report.latestVersion}",
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                letterSpacing = (-0.5).sp,
                            )
                            if (metaParts.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = metaParts.joinToString("  ·  "),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.72f))
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Version Diff Pills (Module Engine + Companion App)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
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
                                    color = MiuixTheme.colorScheme.onSurface,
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
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }

                // Scrollable "What's New" Changelog Section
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
                        .clip(RoundedCornerShape(16.dp))
                        .background(MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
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

                // Xiaomi Updater Bottom Action Bar
                TextButton(
                    text = primaryLabel,
                    onClick = {
                        if (directUrl != null) {
                            onDirectDownload(directUrl)
                        } else {
                            onOpenUpdateCenter()
                        }
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        text = if (isIndonesian) "Update Center" else "Update Center",
                        onClick = {
                            onDismiss()
                            onOpenUpdateCenter()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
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
    val accent: Color,
)

/**
 * CoreFlow Studio: Plain-language interactive guide & live glossary inside the Companion App.
 * Translates every kernel/physics/graphics concept into everyday analogies backed by real
 * live telemetry from the user's own device.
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
    var expandedId by remember { mutableStateOf<String?>("auto") }

    val tempText = status?.socTempCelsius?.takeIf { it > 0f }
        ?.let { String.format(java.util.Locale.US, "%.1f°C", it) } ?: "--"
    val battPowerW = status?.batteryPower?.powerMw?.takeIf { it > 0f }
        ?.let { String.format(java.util.Locale.US, "%.2f W", it / 1000f) } ?: "--"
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
        if (hz < 0.55f) String.format(java.util.Locale.US, "%.2f Hz", hz) else String.format(java.util.Locale.US, "%.1f Hz", hz)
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
                    accent = Color(0xFF3482FF),
                ),
                StudioTopic(
                    id = "thermal",
                    badge = "02",
                    title = "Penjaga Suhu & Baterai",
                    shortSummary = "Mencegah HP panas & frame drop sebelum throttling terjadi.",
                    analogy = "Seperti AC pintar yang menurunkan suhu sebelum ruangan terasa gerah, bukan menunggu kepanasan dulu baru bereaksi.",
                    whatItDoes = "CoreFlow mempelajari karakter panas HP-mu (RC Thermal & Silicon EDP) agar performa tetap stabil dan nyaman digenggam tanpa menguras baterai.",
                    liveStatus = "Di HP kamu sekarang: Suhu SoC $tempText · Daya $battPowerW.",
                    accent = Color(0xFF10B981),
                ),
                StudioTopic(
                    id = "smooth",
                    badge = "03",
                    title = "Kelancaran Layar & Game",
                    shortSummary = "Scroll halus & FPS stabil tanpa boost palsu saat layar diam.",
                    analogy = "Memberi jalur tol prioritas khusus untuk gambar layar saat kamu sedang scroll atau main game, lalu mengembalikan jalur normal begitu kamu berhenti.",
                    whatItDoes = "Menggunakan fusi multi-sensor agar layar LTPO yang turun Hz saat diam tidak salah dianggap lag — hemat daya sekaligus responsif.",
                    liveStatus = "Di HP kamu sekarang: Panel $hzText · UClamp ${if (status?.uclampSupported == true) "Aktif" else "Standar"} · $suppressedJanks jank palsu dicegah.",
                    accent = Color(0xFF8B5CF6),
                ),
                StudioTopic(
                    id = "dna",
                    badge = "04",
                    title = "App DNA & Preloader Cerdas",
                    shortSummary = "Belajar kebiasaan aplikasi favoritmu secara aman & bersih.",
                    analogy = "Seperti barista yang hafal kopi favoritmu di pagi hari dan teh hangat di malam hari — aplikasi yang sering kamu buka disiapkan lebih cepat.",
                    whatItDoes = "Hanya aplikasi yang benar-benar kamu pakai lama (>= 15 detik) yang masuk App DNA. Keyboard, popup singkat, dan utilitas sistem otomatis disaring.",
                    liveStatus = "Di HP kamu sekarang: $dnaCount App DNA · Sesi $preloaderBucket · $dwellFiltered popup disaring.",
                    accent = Color(0xFFEC4899),
                ),
                StudioTopic(
                    id = "graphics",
                    badge = "05",
                    title = "API Grafis (Vulkan, SkiaVK, ANGLE)",
                    shortSummary = "Memanfaatkan jalur grafis modern Vulkan tanpa risiko bootloop.",
                    analogy = "ANGLE bekerja seperti penerjemah modern yang membuat game OpenGL lama berjalan di mesin Vulkan terbaru agar CPU lebih ringan.",
                    whatItDoes = "Semua pengaturan grafis bersifat dinamis dan bisa di-reset 1 ketuk. Disarankan biarkan Global ANGLE OFF dan aktifkan selektif per-game di tab Aplikasi.",
                    liveStatus = "Di HP kamu sekarang: $gpuText · $vkText · $angleText.",
                    accent = Color(0xFF06B6D4),
                ),
                StudioTopic(
                    id = "safety",
                    badge = "06",
                    title = "Keamanan OEM & Rollback 1-Ketuk",
                    shortSummary = "Tidak pernah merusak partisi sistem dan selalu bisa kembali ke bawaan pabrik.",
                    analogy = "Sebelum mengubah satu angka pun, CoreFlow mencatat nilai asli pabrik di buku catatan (CFJ4). Jika terjadi konflik dengan sistem OEM, CoreFlow langsung mengalah dengan sopan.",
                    whatItDoes = "Menghapus modul atau menekan Reset/Rollback akan mengembalikan seluruh pengaturan ke kondisi bawaan pabrik dengan bersih.",
                    liveStatus = "Di HP kamu sekarang: $baselineNodes node baseline dijaga · ${status?.oemYieldedNodes ?: 0} node yield ke OEM.",
                    accent = Color(0xFFF59E0B),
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
                    accent = Color(0xFF3482FF),
                ),
                StudioTopic(
                    id = "thermal",
                    badge = "02",
                    title = "Thermal & Battery Guardian",
                    shortSummary = "Prevents overheating & frame drops before throttling hits.",
                    analogy = "Like a smart thermostat that cools the room gently before it gets hot, instead of slamming the brakes after overheating.",
                    whatItDoes = "Learns your device's real heat & power curve (RC Thermal & Silicon EDP) to keep performance steady and comfortable.",
                    liveStatus = "On your phone now: SoC $tempText · Power $battPowerW.",
                    accent = Color(0xFF10B981),
                ),
                StudioTopic(
                    id = "smooth",
                    badge = "03",
                    title = "Display & Game Fluidity",
                    shortSummary = "Silky scrolling & steady FPS without false boosts when idle.",
                    analogy = "Opens an express lane for rendering threads while you scroll or game, then closes it to save battery the moment the screen is still.",
                    whatItDoes = "Uses multi-sensor jank fusion so LTPO refresh drops while reading are never mistaken for lag.",
                    liveStatus = "On your phone now: $hzText display · UClamp ${if (status?.uclampSupported == true) "Active" else "Standard"} · $suppressedJanks false janks filtered.",
                    accent = Color(0xFF8B5CF6),
                ),
                StudioTopic(
                    id = "dna",
                    badge = "04",
                    title = "App DNA & Smart Preloader",
                    shortSummary = "Learns your real daily app habits cleanly and safely.",
                    analogy = "Like a barista who remembers your morning coffee and evening tea — your most-used apps open faster without cluttering memory.",
                    whatItDoes = "Only real apps you actively use (>= 15s) enter App DNA. Keyboards, brief popups, and system utilities are filtered out automatically.",
                    liveStatus = "On your phone now: $dnaCount App DNA · Bucket $preloaderBucket · $dwellFiltered transient filtered.",
                    accent = Color(0xFFEC4899),
                ),
                StudioTopic(
                    id = "graphics",
                    badge = "05",
                    title = "Graphics API (Vulkan, SkiaVK, ANGLE)",
                    shortSummary = "Modern Vulkan rendering pipeline with zero bootloop risk.",
                    analogy = "ANGLE acts like a modern translator that lets older OpenGL ES games run on top of Vulkan for lower CPU overhead.",
                    whatItDoes = "All graphics controls are dynamic and 1-tap reversible. Best practice: keep Global ANGLE OFF and enable it selectively per-game in the Apps tab.",
                    liveStatus = "On your phone now: $gpuText · $vkText · $angleText.",
                    accent = Color(0xFF06B6D4),
                ),
                StudioTopic(
                    id = "safety",
                    badge = "06",
                    title = "OEM Safety & 1-Tap Rollback",
                    shortSummary = "Never modifies /system and always restores stock factory defaults.",
                    analogy = "Before touching any setting, CoreFlow records the stock factory value in a journal (CFJ4). If your ROM wants control of a node, CoreFlow yields politely.",
                    whatItDoes = "Tapping Reset/Rollback or uninstalling the module cleanly restores every single value back to stock.",
                    liveStatus = "On your phone now: $baselineNodes baseline nodes protected · ${status?.oemYieldedNodes ?: 0} OEM-yielded.",
                    accent = Color(0xFFF59E0B),
                ),
            )
        }
    }

    val coreTopics = remember(topics) { topics.take(3) }
    val intelligenceTopics = remember(topics) { topics.drop(3) }

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = "CoreFlow Studio",
                color = Color.Transparent,
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        Icon(
                            imageVector = MiuixIcons.Back,
                            contentDescription = "Back",
                            tint = MiuixTheme.colorScheme.onSurface,
                        )
                    }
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
                    start = 14.dp,
                    end = 14.dp,
                    top = innerPadding.calculateTopPadding() + 10.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 1. Live Device Snapshot Hero Card
                item {
                    val primary = MiuixTheme.colorScheme.primary
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(0.9.dp, subtleBorder, RoundedCornerShape(22.dp)),
                        cornerRadius = 22.dp,
                        insideMargin = PaddingValues(0.dp),
                        pressFeedbackType = PressFeedbackType.None,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            primary.copy(alpha = if (dark) 0.14f else 0.07f),
                                            Color.Transparent,
                                        ),
                                    ),
                                )
                                .padding(18.dp),
                        ) {
                            Text(
                                text = if (isIndonesian) {
                                    "Panduan 1 Menit · Bahasa Manusiawi"
                                } else {
                                    "1-Minute Guide · Zero Kernel Jargon"
                                },
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = primary,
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
                                color = MiuixTheme.colorScheme.onSurface,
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
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (dark) Color.Black.copy(alpha = 0.28f) else Color(0xFFF3F6FA))
                                    .border(0.6.dp, subtleBorder, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                StudioSnapshotStat(
                                    label = if (isIndonesian) "Suhu" else "Temp",
                                    value = tempText,
                                    accent = Color(0xFF10B981),
                                    modifier = Modifier.weight(1f),
                                )
                                StudioSnapshotStat(
                                    label = if (isIndonesian) "Layar" else "Display",
                                    value = hzText,
                                    accent = Color(0xFF3482FF),
                                    modifier = Modifier.weight(1f),
                                )
                                StudioSnapshotStat(
                                    label = if (isIndonesian) "Daya" else "Power",
                                    value = battPowerW,
                                    accent = Color(0xFF8B5CF6),
                                    modifier = Modifier.weight(1f),
                                )
                                StudioSnapshotStat(
                                    label = "App DNA",
                                    value = "$dnaCount",
                                    accent = Color(0xFFEC4899),
                                    modifier = Modifier.weight(0.85f),
                                )
                            }
                        }
                    }
                }

                // 2. Section 1: Core Engine & Everyday Comfort
                item {
                    SmallTitle(
                        text = if (isIndonesian) "Mesin Inti & Kenyamanan" else "Core Engine & Comfort",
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
                    SmallTitle(
                        text = if (isIndonesian) "Kecerdasan, Grafis & Keamanan" else "Intelligence, Graphics & Safety",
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

                // 4. Experience Mode Switcher (Xiaomi Side-by-Side Selectable Cards)
                item {
                    SmallTitle(
                        text = if (isIndonesian) "Mode Tampilan Companion" else "Companion Experience Mode",
                    )
                }
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(0.8.dp, subtleBorder, RoundedCornerShape(20.dp)),
                        insideMargin = PaddingValues(14.dp),
                        pressFeedbackType = PressFeedbackType.None,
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

            // Assertive top fade scrim under SmallTopAppBar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(innerPadding.calculateTopPadding() + 18.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            0.0f to surfaceColor.copy(alpha = 0.94f),
                            0.65f to surfaceColor.copy(alpha = 0.70f),
                            1.0f to Color.Transparent,
                        ),
                    ),
            )
        }
    }
}

@Composable
private fun StudioSnapshotStat(
    label: String,
    value: String,
    accent: Color,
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
            color = accent,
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
    val borderColor = if (expanded) topic.accent.copy(alpha = if (dark) 0.45f else 0.35f) else subtleBorder
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(if (expanded) 1.dp else 0.75.dp, borderColor, RoundedCornerShape(18.dp)),
        insideMargin = PaddingValues(15.dp),
        pressFeedbackType = PressFeedbackType.Sink,
        onClick = onToggle,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(topic.accent.copy(alpha = if (dark) 0.18f else 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = topic.badge,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = topic.accent,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = topic.title,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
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
                    .background(topic.accent.copy(alpha = if (expanded) 0.16f else 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (expanded) "−" else "+",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = topic.accent,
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
                        .clip(RoundedCornerShape(12.dp))
                        .background(topic.accent.copy(alpha = if (dark) 0.14f else 0.09f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Column {
                        Text(
                            text = if (isIndonesian) "ANALOGI SEHARI-HARI" else "EVERYDAY ANALOGY",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp,
                            color = topic.accent,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = topic.analogy,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = MiuixTheme.colorScheme.onSurface,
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
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (dark) Color.White.copy(alpha = 0.05f) else Color(0xFFF3F6FA))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(topic.accent),
                    )
                    Text(
                        text = topic.liveStatus,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = topic.accent,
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
    selected: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeBlue = Color(0xFF3482FF)
    val shape = RoundedCornerShape(15.dp)
    val bg = when {
        selected && dark -> activeBlue.copy(alpha = 0.16f)
        selected -> activeBlue.copy(alpha = 0.08f)
        dark -> Color.White.copy(alpha = 0.04f)
        else -> Color(0xFFF5F7FA)
    }
    val border = if (selected) activeBlue else (if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f))

    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.6.dp else 0.8.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(
                text = badge,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) activeBlue else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) activeBlue else MiuixTheme.colorScheme.onSurface,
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
