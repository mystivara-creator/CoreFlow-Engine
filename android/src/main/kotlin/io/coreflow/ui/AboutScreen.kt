package io.coreflow.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.BuildConfig
import io.coreflow.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Community
import top.yukonga.miuix.kmp.icon.extended.File
import top.yukonga.miuix.kmp.icon.extended.Link
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.io.File as IoFile
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val GITHUB_AVATAR_URL = "https://avatars.githubusercontent.com/u/265683726?v=4&s=240"
private const val GITHUB_AVATAR_CACHE_FILE = "mystivara_github_avatar_v1.png"

private enum class SocialGlyphKind {
    INSTAGRAM,
    PINTEREST,
    THREADS,
    YOUTUBE,
    FACEBOOK,
}

private data class SocialQuickLink(
    val label: String,
    val url: String,
    val glyph: SocialGlyphKind,
)

private val CREATOR_SOCIAL_LINKS = listOf(
    SocialQuickLink(
        label = "Instagram",
        url = "https://instagram.com/mystivara",
        glyph = SocialGlyphKind.INSTAGRAM,
    ),
    SocialQuickLink(
        label = "Pinterest",
        url = "https://www.pinterest.com/mystivara/",
        glyph = SocialGlyphKind.PINTEREST,
    ),
    SocialQuickLink(
        label = "Threads",
        url = "https://www.threads.net/@mystivara",
        glyph = SocialGlyphKind.THREADS,
    ),
    SocialQuickLink(
        label = "YouTube",
        url = "https://youtube.com/@mystivara1",
        glyph = SocialGlyphKind.YOUTUBE,
    ),
    SocialQuickLink(
        label = "Facebook",
        url = "https://www.facebook.com/share/1EVJ8AWYkQ/",
        glyph = SocialGlyphKind.FACEBOOK,
    ),
)

private enum class SponsorLogoKind {
    CLAUDE,
    CHATGPT,
    GEMINI,
    GITHUB,
}

private data class SponsorLogoEntry(
    val name: String,
    val url: String,
    val kind: SponsorLogoKind,
)

private val ABOUT_SPONSOR_LOGOS = listOf(
    SponsorLogoEntry("Claude", "https://claude.ai", SponsorLogoKind.CLAUDE),
    SponsorLogoEntry("ChatGPT", "https://chatgpt.com", SponsorLogoKind.CHATGPT),
    SponsorLogoEntry("Gemini", "https://gemini.google.com", SponsorLogoKind.GEMINI),
    SponsorLogoEntry("GitHub", "https://github.com/mystivara-creator/CoreFlow-Engine", SponsorLogoKind.GITHUB),
)

@Composable
fun AboutScreen(
    strings: AppStrings,
    daemonVersion: String?,
    onBack: () -> Unit,
) {
    var showLicensePage by rememberSaveable { mutableStateOf(false) }

    BackHandler {
        if (showLicensePage) {
            showLicensePage = false
        } else {
            onBack()
        }
    }

    AnimatedContent(
        targetState = showLicensePage,
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface),
        transitionSpec = {
            iosParallaxRouteTransition(isForward = targetState)
        },
        label = "about_subpage_nav",
    ) { inLicensePage ->
        if (inLicensePage) {
            AboutLicenseSubPage(
                strings = strings,
                onBack = { showLicensePage = false },
            )
        } else {
            AboutOverviewPage(
                strings = strings,
                daemonVersion = daemonVersion,
                onOpenLicense = { showLicensePage = true },
                onBack = onBack,
            )
        }
    }
}

@Composable
private fun AboutOverviewPage(
    strings: AppStrings,
    daemonVersion: String?,
    onOpenLicense: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val ver = daemonVersion?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME

    var githubAvatar by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(Unit) {
        githubAvatar = loadCachedGitHubAvatar(context)
    }

    val cardBg = if (dark) {
        Color(0xFF1C1C1E).copy(alpha = 0.92f)
    } else {
        Color.White.copy(alpha = 0.96f)
    }
    val cardColors = CardDefaults.defaultColors(color = cardBg)
    val cardRim = if (dark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.04f)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.95f), Color.Black.copy(alpha = 0.05f)))
    }
    val hairlineColor = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)

    IosInteractiveBackContainer(onBack = onBack) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Subtle Pure Monochrome Studio Luminance Mist Backdrop
            HyperOsAboutAuroraBackdrop(dark = dark, modifier = Modifier.fillMaxSize())

            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    SmallTopAppBar(
                        title = "",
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
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val h = size.height
                            if (h > 1f) {
                                val topPadPx = innerPadding.calculateTopPadding().toPx()
                                val fadeStart = ((topPadPx - 8.dp.toPx()) / h).coerceIn(0f, 0.25f)
                                val fadeEnd = ((topPadPx + 18.dp.toPx()) / h).coerceIn(fadeStart + 0.01f, 0.35f)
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
                        top = innerPadding.calculateTopPadding() + 26.dp,
                        bottom = innerPadding.calculateBottomPadding() + 28.dp,
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 1. Minimalist Apple Studio Brand Identity
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .shadow(
                                        elevation = 14.dp,
                                        shape = RoundedCornerShape(20.dp),
                                        ambientColor = Color.Black.copy(alpha = if (dark) 0.55f else 0.16f),
                                        spotColor = Color.Black.copy(alpha = if (dark) 0.55f else 0.16f),
                                    )
                                    .clip(RoundedCornerShape(20.dp))
                                    .border(1.dp, Color.White.copy(alpha = if (dark) 0.18f else 0.80f), RoundedCornerShape(20.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        openAboutUrl(context, "https://github.com/mystivara-creator/CoreFlow-Engine")
                                    },
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_coreflow_brand),
                                    contentDescription = "CoreFlow Engine",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            Spacer(Modifier.height(18.dp))

                            val titleBrush = if (dark) {
                                Brush.horizontalGradient(
                                    listOf(Color(0xFFFFFFFF), Color(0xFFE5E5EA), Color(0xFFC7C7CC)),
                                )
                            } else {
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF0A0A0C), Color(0xFF1C1C1E), Color(0xFF3A3A3C)),
                                )
                            }

                            Text(
                                text = "CoreFlow Engine",
                                style = TextStyle(
                                    brush = titleBrush,
                                    fontSize = 31.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.5).sp,
                                    textAlign = TextAlign.Center,
                                ),
                            )

                            Spacer(Modifier.height(6.dp))

                            Text(
                                text = ver,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.4.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    // 2. Specs Card (Engine / Version / Architecture)
                    item {
                        val cardShape = RoundedCornerShape(26.dp)
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .border(0.8.dp, cardRim, cardShape),
                            colors = cardColors,
                            cornerRadius = 26.dp,
                            insideMargin = PaddingValues(0.dp),
                            pressFeedbackType = PressFeedbackType.None,
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                XiaomiSpecRow(
                                    label = if (strings.isIndonesian) "Nama Engine" else "Engine name",
                                    value = "CoreFlow Engine",
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp)
                                        .height(0.6.dp)
                                        .background(hairlineColor),
                                )
                                XiaomiSpecRow(
                                    label = if (strings.isIndonesian) "Versi Framework" else "Engine version",
                                    value = "v$ver",
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp)
                                        .height(0.6.dp)
                                        .background(hairlineColor),
                                )
                                XiaomiSpecRow(
                                    label = if (strings.isIndonesian) "Arsitektur" else "Architecture",
                                    value = "C++23 · Rust · Miuix",
                                )
                            }
                        }
                    }

                    // 3. Creator Profile (Real GitHub Photo) + Support & Official Links
                    item {
                        val cardShape = RoundedCornerShape(26.dp)
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .border(0.8.dp, cardRim, cardShape),
                            colors = cardColors,
                            cornerRadius = 26.dp,
                            insideMargin = PaddingValues(0.dp),
                            pressFeedbackType = PressFeedbackType.None,
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                // Real GitHub Profile Header
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            openAboutUrl(context, "https://github.com/mystivara-creator")
                                        }
                                        .padding(horizontal = 18.dp, vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                            .background(IosPalette.blue(dark).copy(alpha = if (dark) 0.14f else 0.10f))
                                            .border(
                                                1.dp,
                                                IosPalette.blue(dark).copy(alpha = if (dark) 0.34f else 0.24f),
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val avatar = githubAvatar
                                        if (avatar != null) {
                                            Image(
                                                bitmap = avatar,
                                                contentDescription = "Mystivara GitHub Avatar",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Text(
                                                text = "M",
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = IosPalette.blue(dark),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Mystivara",
                                            fontSize = 16.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MiuixTheme.colorScheme.onSurface,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "@mystivara-creator · Creator & Maintainer",
                                            fontSize = 12.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = "›",
                                        fontSize = 20.sp,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.7f),
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp)
                                        .height(0.6.dp)
                                        .background(hairlineColor),
                                )

                                // Official Creator & Community Channels (Apple Settings Squircle Icons)
                                ArrowPreference(
                                    title = if (strings.isIndonesian) "Dukung di SociaBuzz" else "Support on SociaBuzz",
                                    summary = "sociabuzz.com/hylentzzbroo",
                                    startAction = {
                                        AboutBrandIconBadge(tint = IosPalette.pink(dark)) {
                                            SociaBuzzGlyph(color = Color.White, modifier = Modifier.size(16.dp))
                                        }
                                    },
                                    onClick = {
                                        openAboutUrl(context, "https://sociabuzz.com/hylentzzbroo")
                                    },
                                )
                                ArrowPreference(
                                    title = if (strings.isIndonesian) "Situs Resmi Mystivara" else "Official Website",
                                    summary = "mystivara-creator.github.io",
                                    startAction = {
                                        AboutIconWell(icon = MiuixIcons.Link, tint = IosPalette.teal(dark))
                                    },
                                    onClick = {
                                        openAboutUrl(context, "https://mystivara-creator.github.io")
                                    },
                                )
                                ArrowPreference(
                                    title = if (strings.isIndonesian) "Saluran Telegram" else "Telegram Channel",
                                    summary = "t.me/VaraProjects",
                                    startAction = {
                                        AboutBrandIconBadge(tint = IosPalette.blue(dark)) {
                                            TelegramGlyph(color = Color.White, modifier = Modifier.size(16.dp))
                                        }
                                    },
                                    onClick = {
                                        openAboutUrl(context, "https://t.me/VaraProjects")
                                    },
                                )
                                ArrowPreference(
                                    title = if (strings.isIndonesian) "Komunitas Telegram" else "Telegram Discussion",
                                    summary = "t.me/VaraProjectsDiscussion",
                                    startAction = {
                                        AboutIconWell(icon = MiuixIcons.Community, tint = IosPalette.indigo(dark))
                                    },
                                    onClick = {
                                        openAboutUrl(context, "https://t.me/VaraProjectsDiscussion")
                                    },
                                )
                                ArrowPreference(
                                    title = strings.aboutViewGithub,
                                    summary = "github.com/mystivara-creator/CoreFlow-Engine",
                                    startAction = {
                                        AboutBrandIconBadge(
                                            tint = if (dark) Color(0xFF3A3A3C) else Color(0xFF1C1C1E),
                                        ) {
                                            GitHubGlyph(
                                                color = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    },
                                    onClick = {
                                        openAboutUrl(context, "https://github.com/mystivara-creator/CoreFlow-Engine")
                                    },
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp)
                                        .height(0.6.dp)
                                        .background(hairlineColor),
                                )

                                // Compact iOS Tinted Social Media Strip
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    for (social in CREATOR_SOCIAL_LINKS) {
                                        val socialTint = when (social.glyph) {
                                            SocialGlyphKind.INSTAGRAM -> IosPalette.pink(dark)
                                            SocialGlyphKind.PINTEREST -> IosPalette.red(dark)
                                            SocialGlyphKind.THREADS -> IosPalette.purple(dark)
                                            SocialGlyphKind.YOUTUBE -> IosPalette.orange(dark)
                                            SocialGlyphKind.FACEBOOK -> IosPalette.blue(dark)
                                        }
                                        Column(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(14.dp))
                                                .clickable {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    openAboutUrl(context, social.url)
                                                }
                                                .padding(horizontal = 6.dp, vertical = 6.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        socialTint.copy(alpha = if (dark) 0.16f else 0.11f),
                                                    )
                                                    .border(
                                                        0.7.dp,
                                                        socialTint.copy(alpha = if (dark) 0.28f else 0.18f),
                                                        CircleShape,
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                SocialBrandGlyph(
                                                    kind = social.glyph,
                                                    color = socialTint,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            Spacer(Modifier.height(5.dp))
                                            Text(
                                                text = social.label,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Separate License Card (Opens Dedicated Second Page)
                    item {
                        val cardShape = RoundedCornerShape(26.dp)
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .border(0.8.dp, cardRim, cardShape),
                            colors = cardColors,
                            cornerRadius = 26.dp,
                            insideMargin = PaddingValues(0.dp),
                            pressFeedbackType = PressFeedbackType.None,
                        ) {
                            ArrowPreference(
                                title = if (strings.isIndonesian) "Lisensi" else "License",
                                summary = "CoreFlow Community Source-Available v1.0",
                                startAction = {
                                    AboutIconWell(icon = MiuixIcons.File, tint = IosPalette.purple(dark))
                                },
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenLicense()
                                },
                            )
                        }
                    }

                    // 5. Logo-Only Monochrome AI & Platform Sponsors Footer + "Autonomous Co-Pilot" Signature
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(top = 14.dp, bottom = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                for (sponsor in ABOUT_SPONSOR_LOGOS) {
                                    val markTint = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.78f)
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.045f),
                                            )
                                            .border(
                                                0.7.dp,
                                                if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f),
                                                CircleShape,
                                            )
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                openAboutUrl(context, sponsor.url)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        SponsorLogoGlyph(
                                            kind = sponsor.kind,
                                            color = markTint,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            Text(
                                text = "Autonomous Co-Pilot",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 1.4.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.78f),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dedicated second page for reading the complete CoreFlow Community Source-Available License v1.0.
 */
@Composable
private fun AboutLicenseSubPage(
    strings: AppStrings,
    onBack: () -> Unit,
) {
    val context = LocalContext.current

    IosInteractiveBackContainer(onBack = onBack) {
        Scaffold(
            topBar = {
                SmallTopAppBar(
                    title = if (strings.isIndonesian) "Lisensi" else "License",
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .scrollEndHaptic(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 12.dp,
                    bottom = innerPadding.calculateBottomPadding() + 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(18.dp),
                    ) {
                        Text(
                            text = "CoreFlow Community Source-Available License v1.0",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Copyright (c) 2025–2026 Mystivara Creator (@mystivara-creator). All rights reserved.",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(12.dp))
                        IosInsetDivider(startIndent = 0.dp, endIndent = 0.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (strings.isIndonesian) {
                                "CoreFlow Engine (CFAE System Framework) dan CoreFlow Companion dibuat serta dipelihara oleh Mystivara Creator dengan kolaborasi rekayasa AI yang transparan (Claude, ChatGPT, dan Gemini). Karena perangkat lunak root Android menuntut kepercayaan penuh pengguna, seluruh kode sumber sengaja dibuka untuk diaudit dan dipelajari sambil tetap menghormati karya asli penulisnya."
                            } else {
                                "CoreFlow Engine (CFAE System Framework) and CoreFlow Companion are authored and maintained by Mystivara Creator, built with transparent AI engineering collaboration (Claude, ChatGPT, and Gemini). Because rooted Android software requires full user trust, the complete source code is intentionally kept visible and auditable while respecting the author's original work."
                            },
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }

                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) "1. Yang Bebas Kamu Lakukan" else "1. Permitted Use",
                    )
                }
                item {
                    LicenseSectionCard(
                        bullets = if (strings.isIndonesian) {
                            listOf(
                                "Mengunduh, memasang, dan menjalankan rilis resmi CoreFlow Engine & CoreFlow Companion secara gratis di perangkat Android pribadimu.",
                                "Membaca, memeriksa, dan melakukan audit keamanan pada setiap file kode sumber di repositori resmi.",
                                "Membangun dari source code untuk pengujian perangkat pribadi, riset, dan pembelajaran edukatif.",
                                "Mengirimkan pull request, laporan bug, terjemahan, dan ide ke repositori resmi CoreFlow-Engine.",
                            )
                        } else {
                            listOf(
                                "Download, install, and run official CoreFlow Engine & CoreFlow Companion builds free of charge on your personal Android devices.",
                                "Read, inspect, and security-audit every source file in the official repository.",
                                "Build from source for personal device testing, research, and educational learning.",
                                "Submit pull requests, bug reports, translations, and ideas back to the official repository.",
                            )
                        },
                    )
                }

                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) "2. Memerlukan Izin Tertulis Penulis" else "2. Requires Prior Written Permission",
                    )
                }
                item {
                    LicenseSectionCard(
                        bullets = if (strings.isIndonesian) {
                            listOf(
                                "Melakukan rebranding, mengganti nama, atau menerbitkan ulang CoreFlow (atau modul/APK turunan darinya) sebagai produk milik sendiri.",
                                "Menjual, menyertakan ke dalam aplikasi/ROM berbayar, memonetisasi melalui paywall/shortlink, atau mendistribusikan produk komersial dari codebase ini.",
                                "Mendistribusikan ulang binary atau fork modifikasi secara publik tanpa izin eksplisit dan atribusi jelas ke @mystivara-creator.",
                            )
                        } else {
                            listOf(
                                "Rebranding, renaming, or republishing CoreFlow (or derivative modules/APKs built substantially from this codebase) as your own product.",
                                "Selling, bundling into paid apps/ROMs, monetizing via paywalls/shortlinks, or distributing commercial products based on this codebase.",
                                "Redistributing modified binaries or forks publicly without explicit permission and clear attribution to @mystivara-creator.",
                            )
                        },
                    )
                }

                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) "3. Komponen Open-Source Pihak Ketiga" else "3. Third-Party Open-Source Components",
                    )
                }
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = if (strings.isIndonesian) {
                                "Proyek ini menggunakan pustaka open-source pihak ketiga termasuk Miuix Compose, libsu, cxx, AndroidX, ONNX Runtime, React, Tailwind CSS, dan Vite yang tetap tunduk pada lisensi open-source masing-masing (Apache-2.0, MIT, dll.)."
                            } else {
                                "This project depends on third-party open-source libraries including Miuix Compose, libsu, cxx, AndroidX, ONNX Runtime, React, Tailwind CSS, and Vite, which remain governed by their respective open-source licenses (Apache-2.0, MIT, etc.)."
                            },
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }

                item {
                    IosSectionHeader(
                        title = if (strings.isIndonesian) "4. Penafian Garansi" else "4. Disclaimer of Warranty",
                    )
                }
                item {
                    IosGroupedCard(
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = "THIS SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE, AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY CLAIM, DAMAGES, OR OTHER LIABILITY ARISING FROM THE USE OF THIS SOFTWARE.",
                            fontSize = 11.5.sp,
                            lineHeight = 17.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }

                item {
                    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
                    IosGroupedCard(
                        modifier = Modifier.navigationBarsPadding(),
                    ) {
                        ArrowPreference(
                            title = if (strings.isIndonesian) "Lihat LICENSE di GitHub" else "View LICENSE on GitHub",
                            summary = "github.com/mystivara-creator/CoreFlow-Engine/blob/main/LICENSE",
                            startAction = {
                                AboutIconWell(icon = MiuixIcons.Link, tint = IosPalette.indigo(dark))
                            },
                            onClick = {
                                openAboutUrl(context, "https://github.com/mystivara-creator/CoreFlow-Engine/blob/main/LICENSE")
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseSectionCard(bullets: List<String>) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val dotInk = IosPalette.blue(dark)
    IosGroupedCard(
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (line in bullets) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 7.dp)
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(dotInk),
                    )
                    Text(
                        text = line,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun XiaomiSpecRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Text(
            text = value,
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Apple iOS 26/27 Studio Atmospheric Halo backdrop for About screen (subtle sapphire-indigo-teal mist).
 */
@Composable
private fun HyperOsAboutAuroraBackdrop(
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (dark) {
            drawRect(color = Color(0xFF000000))
            // Soft sapphire studio halo behind brand icon
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(IosPalette.blue(true).copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(w * 0.50f, h * 0.14f),
                    radius = w * 0.90f,
                ),
                center = Offset(w * 0.50f, h * 0.14f),
                radius = w * 0.90f,
            )
            // Delicate indigo ambient depth
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(IosPalette.indigo(true).copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(w * 0.18f, h * 0.42f),
                    radius = w * 0.85f,
                ),
                center = Offset(w * 0.18f, h * 0.42f),
                radius = w * 0.85f,
            )
            // Quiet teal lower highlight
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(IosPalette.teal(true).copy(alpha = 0.08f), Color.Transparent),
                    center = Offset(w * 0.84f, h * 0.56f),
                    radius = w * 0.72f,
                ),
                center = Offset(w * 0.84f, h * 0.56f),
                radius = w * 0.72f,
            )
        } else {
            drawRect(color = Color(0xFFF2F2F7))
            // Soft alabaster pearl studio halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.92f), Color.Transparent),
                    center = Offset(w * 0.50f, h * 0.12f),
                    radius = w * 0.92f,
                ),
                center = Offset(w * 0.50f, h * 0.12f),
                radius = w * 0.92f,
            )
            // Subtle iOS sapphire atmospheric wash
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(IosPalette.blue(false).copy(alpha = 0.11f), Color.Transparent),
                    center = Offset(w * 0.18f, h * 0.22f),
                    radius = w * 0.80f,
                ),
                center = Offset(w * 0.18f, h * 0.22f),
                radius = w * 0.80f,
            )
            // Subtle cool indigo depth
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(IosPalette.indigo(false).copy(alpha = 0.08f), Color.Transparent),
                    center = Offset(w * 0.85f, h * 0.36f),
                    radius = w * 0.80f,
                ),
                center = Offset(w * 0.85f, h * 0.36f),
                radius = w * 0.80f,
            )
        }
    }
}

@Composable
private fun AboutIconWell(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color? = null,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    IosIconBadge(
        icon = icon,
        tint = tint ?: IosPalette.blue(dark),
        modifier = Modifier.padding(end = 12.dp),
    )
}

@Composable
private fun AboutBrandIconBadge(
    tint: Color? = null,
    content: @Composable () -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val squircle = RoundedCornerShape(8.dp)
    if (tint != null) {
        Box(
            modifier = Modifier
                .padding(end = 12.dp)
                .size(30.dp)
                .clip(squircle)
                .background(
                    Brush.verticalGradient(
                        0f to tint,
                        1f to tint.copy(alpha = 0.86f),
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
            content()
        }
    } else {
        val wellBg = if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.06f)
        Box(
            modifier = Modifier
                .padding(end = 12.dp)
                .size(30.dp)
                .clip(squircle)
                .background(wellBg),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

@Composable
private fun SponsorLogoGlyph(
    kind: SponsorLogoKind,
    color: Color,
    modifier: Modifier = Modifier,
) {
    when (kind) {
        SponsorLogoKind.CLAUDE -> {
            // Anthropic Claude geometric 10-ray starburst
            Canvas(modifier = modifier) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val rOuter = size.minDimension * 0.46f
                val rInner = size.minDimension * 0.11f
                val stroke = size.minDimension * 0.10f
                for (i in 0 until 10) {
                    val angle = (i * 36.0 - 90.0) * PI / 180.0
                    val len = if (i % 2 == 0) rOuter else rOuter * 0.78f
                    drawLine(
                        color = color,
                        start = Offset(c.x + (cos(angle) * rInner).toFloat(), c.y + (sin(angle) * rInner).toFloat()),
                        end = Offset(c.x + (cos(angle) * len).toFloat(), c.y + (sin(angle) * len).toFloat()),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
        SponsorLogoKind.CHATGPT -> {
            // OpenAI 6-petal interlocking rosette mark
            Canvas(modifier = modifier) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val orbit = size.minDimension * 0.22f
                val petalR = size.minDimension * 0.23f
                val stroke = Stroke(width = size.minDimension * 0.085f, cap = StrokeCap.Round)
                for (i in 0 until 6) {
                    val angle = (i * 60.0 - 30.0) * PI / 180.0
                    val pc = Offset(c.x + (cos(angle) * orbit).toFloat(), c.y + (sin(angle) * orbit).toFloat())
                    drawCircle(color = color, radius = petalR, center = pc, style = stroke)
                }
            }
        }
        SponsorLogoKind.GEMINI -> {
            // Google DeepMind Gemini 4-point concave sparkle
            Canvas(modifier = modifier) {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val cy = h / 2f
                val path = Path().apply {
                    moveTo(cx, h * 0.04f)
                    quadraticTo(cx, cy, w * 0.96f, cy)
                    quadraticTo(cx, cy, cx, h * 0.96f)
                    quadraticTo(cx, cy, w * 0.04f, cy)
                    quadraticTo(cx, cy, cx, h * 0.04f)
                    close()
                }
                drawPath(path = path, color = color)
            }
        }
        SponsorLogoKind.GITHUB -> {
            GitHubGlyph(color = color, modifier = modifier)
        }
    }
}

@Composable
private fun GitHubGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.095f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Outer head silhouette + cat ears + collar notch
        val path = Path().apply {
            moveTo(w * 0.34f, h * 0.88f)
            lineTo(w * 0.34f, h * 0.72f)
            cubicTo(w * 0.14f, h * 0.67f, w * 0.12f, h * 0.44f, w * 0.22f, h * 0.31f)
            lineTo(w * 0.21f, h * 0.14f)
            lineTo(w * 0.36f, h * 0.22f)
            quadraticTo(w * 0.50f, h * 0.18f, w * 0.64f, h * 0.22f)
            lineTo(w * 0.79f, h * 0.14f)
            lineTo(w * 0.78f, h * 0.31f)
            cubicTo(w * 0.88f, h * 0.44f, w * 0.86f, h * 0.67f, w * 0.66f, h * 0.72f)
            lineTo(w * 0.66f, h * 0.88f)
        }
        drawPath(path = path, color = color, style = stroke)
    }
}

@Composable
private fun TelegramGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.92f, h * 0.16f)
            lineTo(w * 0.10f, h * 0.48f)
            lineTo(w * 0.38f, h * 0.58f)
            lineTo(w * 0.76f, h * 0.30f)
            lineTo(w * 0.48f, h * 0.64f)
            lineTo(w * 0.76f, h * 0.84f)
            close()
        }
        drawPath(path = path, color = color)
    }
}

@Composable
private fun SociaBuzzGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    // Heart + spark emblem for creator support
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val heart = Path().apply {
            moveTo(w * 0.50f, h * 0.86f)
            cubicTo(w * 0.14f, h * 0.62f, w * 0.08f, h * 0.30f, w * 0.28f, h * 0.18f)
            cubicTo(w * 0.40f, h * 0.11f, w * 0.50f, h * 0.23f, w * 0.50f, h * 0.30f)
            cubicTo(w * 0.50f, h * 0.23f, w * 0.60f, h * 0.11f, w * 0.72f, h * 0.18f)
            cubicTo(w * 0.92f, h * 0.30f, w * 0.86f, h * 0.62f, w * 0.50f, h * 0.86f)
            close()
        }
        drawPath(path = heart, color = color)
    }
}

@Composable
private fun SocialBrandGlyph(
    kind: SocialGlyphKind,
    color: Color,
    modifier: Modifier = Modifier,
) {
    when (kind) {
        SocialGlyphKind.INSTAGRAM -> {
            Canvas(modifier = modifier) {
                val w = size.width
                val h = size.height
                val stroke = Stroke(width = w * 0.10f)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.12f),
                    size = Size(w * 0.76f, h * 0.76f),
                    cornerRadius = CornerRadius(w * 0.22f, h * 0.22f),
                    style = stroke,
                )
                drawCircle(
                    color = color,
                    radius = w * 0.18f,
                    center = Offset(w * 0.50f, h * 0.50f),
                    style = stroke,
                )
                drawCircle(
                    color = color,
                    radius = w * 0.055f,
                    center = Offset(w * 0.72f, h * 0.28f),
                )
            }
        }
        SocialGlyphKind.PINTEREST -> {
            Canvas(modifier = modifier) {
                val w = size.width
                val h = size.height
                val sw = w * 0.12f
                drawCircle(
                    color = color,
                    radius = w * 0.24f,
                    center = Offset(w * 0.52f, h * 0.40f),
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.44f, h * 0.46f),
                    end = Offset(w * 0.33f, h * 0.88f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round,
                )
            }
        }
        SocialGlyphKind.THREADS -> {
            Canvas(modifier = modifier) {
                val w = size.width
                val h = size.height
                val sw = Stroke(width = w * 0.10f, cap = StrokeCap.Round)
                drawArc(
                    color = color,
                    startAngle = 35f,
                    sweepAngle = 295f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.14f),
                    size = Size(w * 0.72f, h * 0.72f),
                    style = sw,
                )
                drawCircle(
                    color = color,
                    radius = w * 0.16f,
                    center = Offset(w * 0.50f, h * 0.52f),
                    style = sw,
                )
            }
        }
        SocialGlyphKind.YOUTUBE -> {
            Canvas(modifier = modifier) {
                val w = size.width
                val h = size.height
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.06f, h * 0.20f),
                    size = Size(w * 0.88f, h * 0.60f),
                    cornerRadius = CornerRadius(w * 0.18f, h * 0.18f),
                    style = Stroke(width = w * 0.10f),
                )
                val tri = Path().apply {
                    moveTo(w * 0.42f, h * 0.36f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.42f, h * 0.64f)
                    close()
                }
                drawPath(path = tri, color = color)
            }
        }
        SocialGlyphKind.FACEBOOK -> {
            Canvas(modifier = modifier) {
                val w = size.width
                val h = size.height
                val sw = w * 0.13f
                val fPath = Path().apply {
                    moveTo(w * 0.52f, h * 0.88f)
                    lineTo(w * 0.52f, h * 0.30f)
                    quadraticTo(w * 0.52f, h * 0.14f, w * 0.70f, h * 0.14f)
                }
                drawPath(path = fPath, color = color, style = Stroke(width = sw, cap = StrokeCap.Round))
                drawLine(
                    color = color,
                    start = Offset(w * 0.34f, h * 0.46f),
                    end = Offset(w * 0.68f, h * 0.46f),
                    strokeWidth = sw,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

private suspend fun loadCachedGitHubAvatar(context: Context): ImageBitmap? = withContext(Dispatchers.IO) {
    val cacheFile = IoFile(context.cacheDir, GITHUB_AVATAR_CACHE_FILE)
    val cachedBitmap = if (cacheFile.exists() && cacheFile.length() in 128L..512_000L) {
        runCatching { BitmapFactory.decodeFile(cacheFile.absolutePath)?.asImageBitmap() }.getOrNull()
    } else {
        null
    }
    if (cachedBitmap != null && System.currentTimeMillis() - cacheFile.lastModified() < 24L * 3600_000L) {
        return@withContext cachedBitmap
    }

    val freshBytes = runCatching {
        val conn = (URL(GITHUB_AVATAR_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4000
            readTimeout = 4000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CoreFlow-Companion/${BuildConfig.VERSION_NAME}")
        }
        try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size in 128..512_000) bytes else null
                }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    if (freshBytes != null) {
        runCatching { cacheFile.writeBytes(freshBytes) }
        val decoded = runCatching {
            BitmapFactory.decodeByteArray(freshBytes, 0, freshBytes.size)?.asImageBitmap()
        }.getOrNull()
        if (decoded != null) return@withContext decoded
    }

    cachedBitmap
}

private fun openAboutUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
