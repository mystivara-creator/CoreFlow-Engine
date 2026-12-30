package io.coreflow.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.BuildConfig
import io.coreflow.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.io.File as IoFile
import java.net.HttpURLConnection
import java.net.URL

private const val GITHUB_AVATAR_URL = "https://avatars.githubusercontent.com/u/265683726?v=4&s=240"
private const val GITHUB_AVATAR_CACHE_FILE = "mystivara_github_avatar_v1.png"

private const val URL_CREATOR_GITHUB = "https://github.com/mystivara-creator"
private const val URL_SOCIABUZZ = "https://sociabuzz.com/hylentzzbroo"
private const val URL_OFFICIAL_WEBSITE = "https://mystivara-creator.github.io"
private const val URL_TELEGRAM_CHANNEL = "https://t.me/VaraProjects"
private const val URL_TELEGRAM_DISCUSSION = "https://t.me/VaraProjectsDiscussion"
private const val URL_INSTAGRAM = "https://instagram.com/mystivara"
private const val URL_YOUTUBE = "https://youtube.com/@mystivara1"
private const val URL_THREADS = "https://www.threads.net/@mystivara"

private enum class BrandIconKind {
    SOCIABUZZ,
    WEBSITE,
    TELEGRAM_CHANNEL,
    TELEGRAM_DISCUSSION,
    GITHUB,
}

/**
 * Pure HyperOS 4 About CoreFlow screen designed with authentic HyperOS "My Device" visual language:
 * - Full-bleed atmospheric deep navy-to-plum backdrop (dark) / luminous sky-pearl backdrop (light)
 * - Centered CoreFlow Engine hero wordmark + version
 * - Translucent frosted rounded cards floating over the gradient
 * - Clean social links displaying ONLY title text + authentic source brand icons (zero raw URLs)
 */
@Composable
fun AboutScreen(
    strings: AppStrings,
    daemonVersion: String?,
    onOpenUpdateCenter: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f

    val heroText = if (dark) Color.White else Color(0xFF111214)
    val heroSub = if (dark) Color.White.copy(alpha = 0.64f) else Color(0xFF111214).copy(alpha = 0.56f)
    val cardBg = if (dark) Color.White.copy(alpha = 0.085f) else Color.White.copy(alpha = 0.76f)
    val cardBorder = if (dark) Color.White.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.90f)
    val dividerTint = if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFF111214).copy(alpha = 0.07f)

    val resolvedVersion = daemonVersion
        ?.trim()
        ?.removePrefix("v")
        ?.takeIf { it.isNotBlank() }
        ?: BuildConfig.VERSION_NAME

    var creatorAvatar by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(Unit) {
        creatorAvatar = withContext(Dispatchers.IO) {
            loadOrFetchAvatar(context.cacheDir)
        }
    }

    fun openUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (dark) Color(0xFF0D1B49) else Color(0xFFE5EEFF)),
    ) {
        // Full-bleed HyperOS 4 My Device atmospheric gradient canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (dark) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0D1B49),
                            Color(0xFF102057),
                            Color(0xFF181A44),
                        ),
                    ),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF471E54).copy(alpha = 0.75f), Color.Transparent),
                        center = Offset(w * 0.88f, h * 0.22f),
                        radius = w * 0.72f,
                    ),
                    radius = w * 0.72f,
                    center = Offset(w * 0.88f, h * 0.22f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF15378F).copy(alpha = 0.65f), Color.Transparent),
                        center = Offset(w * 0.14f, h * 0.30f),
                        radius = w * 0.68f,
                    ),
                    radius = w * 0.68f,
                    center = Offset(w * 0.14f, h * 0.30f),
                )
            } else {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFE3EDFF),
                            Color(0xFFEDF2FC),
                            Color(0xFFF4F2FA),
                        ),
                    ),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFE4D2FA).copy(alpha = 0.78f), Color.Transparent),
                        center = Offset(w * 0.86f, h * 0.20f),
                        radius = w * 0.70f,
                    ),
                    radius = w * 0.70f,
                    center = Offset(w * 0.86f, h * 0.20f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFC5DCFF).copy(alpha = 0.72f), Color.Transparent),
                        center = Offset(w * 0.14f, h * 0.28f),
                        radius = w * 0.68f,
                    ),
                    radius = w * 0.68f,
                    center = Offset(w * 0.14f, h * 0.28f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Back Navigation Chevron
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    HyperOsBackChevron(tint = heroText)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .scrollEndHaptic(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 1. Centered HyperOS My Device Hero Wordmark
                item(key = "about_hero") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp, bottom = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_coreflow_brand),
                            contentDescription = "CoreFlow Engine",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .border(1.dp, cardBorder, RoundedCornerShape(18.dp)),
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "CoreFlow Engine",
                            fontSize = 31.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.6).sp,
                            color = heroText,
                        )
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = resolvedVersion,
                            fontSize = 14.5.sp,
                            color = heroSub,
                            letterSpacing = 0.2.sp,
                        )
                    }
                }

                // 2. Translucent Card 1: Engine Identity (My Device style)
                item(key = "engine_info") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(cardBg)
                            .border(0.75.dp, cardBorder, RoundedCornerShape(22.dp)),
                    ) {
                        AboutMyDeviceKeyValueRow(
                            title = if (strings.isIndonesian) "Nama engine" else "Engine name",
                            value = "CoreFlow Engine",
                            textColor = heroText,
                            valueColor = heroSub,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(0.75.dp)
                                .background(dividerTint),
                        )
                        AboutMyDeviceKeyValueRow(
                            title = if (strings.isIndonesian) "Versi engine" else "Engine version",
                            value = "v$resolvedVersion",
                            textColor = heroText,
                            valueColor = heroSub,
                            showChevron = true,
                            onClick = onOpenUpdateCenter,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(0.75.dp)
                                .background(dividerTint),
                        )
                        AboutMyDeviceKeyValueRow(
                            title = if (strings.isIndonesian) "Arsitektur" else "Architecture",
                            value = "C++23 · Rust · Miuix",
                            textColor = heroText,
                            valueColor = heroSub,
                        )
                    }
                }

                // 3. Translucent Card 2: Developer & Clean Brand Links (NO RAW URLS!)
                item(key = "developer_community") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(cardBg)
                            .border(0.75.dp, cardBorder, RoundedCornerShape(22.dp)),
                    ) {
                        // Creator Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openUrl(URL_CREATOR_GITHUB) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (creatorAvatar != null) {
                                Image(
                                    bitmap = creatorAvatar!!,
                                    contentDescription = "Mystivara",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.linearGradient(
                                                colors = listOf(Color(0xFF5C7CFA), Color(0xFF9775FA)),
                                            ),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "M",
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Mystivara",
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = heroText,
                                )
                                Text(
                                    text = "@mystivara-creator · Creator",
                                    fontSize = 12.sp,
                                    color = heroSub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "›",
                                fontSize = 19.sp,
                                color = heroSub,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(0.75.dp)
                                .background(dividerTint),
                        )

                        // Clean social rows: Title ONLY + authentic source brand icon (ZERO raw URLs)
                        AboutBrandLinkRow(
                            title = "Support on SociaBuzz",
                            iconKind = BrandIconKind.SOCIABUZZ,
                            textColor = heroText,
                            chevronColor = heroSub,
                            onClick = { openUrl(URL_SOCIABUZZ) },
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(0.75.dp)
                                .background(dividerTint),
                        )
                        AboutBrandLinkRow(
                            title = "Official Website",
                            iconKind = BrandIconKind.WEBSITE,
                            textColor = heroText,
                            chevronColor = heroSub,
                            onClick = { openUrl(URL_OFFICIAL_WEBSITE) },
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(0.75.dp)
                                .background(dividerTint),
                        )
                        AboutBrandLinkRow(
                            title = "Telegram Channel",
                            iconKind = BrandIconKind.TELEGRAM_CHANNEL,
                            textColor = heroText,
                            chevronColor = heroSub,
                            onClick = { openUrl(URL_TELEGRAM_CHANNEL) },
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(0.75.dp)
                                .background(dividerTint),
                        )
                        AboutBrandLinkRow(
                            title = "Telegram Discussion",
                            iconKind = BrandIconKind.TELEGRAM_DISCUSSION,
                            textColor = heroText,
                            chevronColor = heroSub,
                            onClick = { openUrl(URL_TELEGRAM_DISCUSSION) },
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(0.75.dp)
                                .background(dividerTint),
                        )
                        AboutBrandLinkRow(
                            title = "GitHub Repository",
                            iconKind = BrandIconKind.GITHUB,
                            textColor = heroText,
                            chevronColor = heroSub,
                            onClick = { openUrl("https://github.com/mystivara-creator/CoreFlow-Engine") },
                        )
                    }
                }

                // 4. Compact Creator Social Pill Strip (clean labels, zero raw URLs)
                item(key = "creator_socials") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "Instagram" to URL_INSTAGRAM,
                            "YouTube" to URL_YOUTUBE,
                            "Threads" to URL_THREADS,
                        ).forEach { (label, url) ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(cardBg)
                                    .border(0.75.dp, cardBorder, RoundedCornerShape(16.dp))
                                    .clickable { openUrl(url) }
                                    .padding(vertical = 11.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = heroText,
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

@Composable
private fun AboutMyDeviceKeyValueRow(
    title: String,
    value: String,
    textColor: Color,
    valueColor: Color,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = textColor,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = value,
                fontSize = 13.5.sp,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showChevron) {
                Text(
                    text = "›",
                    fontSize = 19.sp,
                    color = valueColor,
                )
            }
        }
    }
}

@Composable
private fun AboutBrandLinkRow(
    title: String,
    iconKind: BrandIconKind,
    textColor: Color,
    chevronColor: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AboutBrandIconBadge(kind = iconKind)
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "›",
            fontSize = 19.sp,
            color = chevronColor,
        )
    }
}

@Composable
private fun AboutBrandIconBadge(kind: BrandIconKind) {
    val bgColor = when (kind) {
        BrandIconKind.SOCIABUZZ -> Color(0xFF76CC11) // Authentic SociaBuzz lime green
        BrandIconKind.WEBSITE -> Color(0xFF2673FF) // HyperOS blue globe
        BrandIconKind.TELEGRAM_CHANNEL -> Color(0xFF2AABEE) // Authentic Telegram blue
        BrandIconKind.TELEGRAM_DISCUSSION -> Color(0xFF229ED9) // Authentic Telegram discussion blue
        BrandIconKind.GITHUB -> Color(0xFF24292F) // Authentic GitHub charcoal
    }
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(17.dp)) {
            val w = size.width
            val h = size.height
            when (kind) {
                BrandIconKind.SOCIABUZZ -> {
                    // Heart / Support emblem
                    val heart = Path().apply {
                        moveTo(w * 0.50f, h * 0.84f)
                        cubicTo(w * 0.14f, h * 0.60f, w * 0.08f, h * 0.30f, w * 0.28f, h * 0.20f)
                        cubicTo(w * 0.40f, h * 0.14f, w * 0.48f, h * 0.24f, w * 0.50f, h * 0.32f)
                        cubicTo(w * 0.52f, h * 0.24f, w * 0.60f, h * 0.14f, w * 0.72f, h * 0.20f)
                        cubicTo(w * 0.92f, h * 0.30f, w * 0.86f, h * 0.60f, w * 0.50f, h * 0.84f)
                        close()
                    }
                    drawPath(path = heart, color = Color.White)
                }

                BrandIconKind.WEBSITE -> {
                    // Globe emblem
                    val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(color = Color.White, radius = w * 0.42f, style = stroke)
                    drawLine(
                        color = Color.White,
                        start = Offset(w * 0.08f, h * 0.50f),
                        end = Offset(w * 0.92f, h * 0.50f),
                        strokeWidth = 1.4.dp.toPx(),
                    )
                    val meridian = Path().apply {
                        moveTo(w * 0.50f, h * 0.08f)
                        cubicTo(w * 0.30f, h * 0.30f, w * 0.30f, h * 0.70f, w * 0.50f, h * 0.92f)
                        cubicTo(w * 0.70f, h * 0.70f, w * 0.70f, h * 0.30f, w * 0.50f, h * 0.08f)
                    }
                    drawPath(path = meridian, color = Color.White, style = stroke)
                }

                BrandIconKind.TELEGRAM_CHANNEL -> {
                    // Authentic Telegram paper-plane glyph
                    val plane = Path().apply {
                        moveTo(w * 0.90f, h * 0.16f)
                        lineTo(w * 0.10f, h * 0.48f)
                        lineTo(w * 0.36f, h * 0.58f)
                        lineTo(w * 0.76f, h * 0.32f)
                        lineTo(w * 0.46f, h * 0.65f)
                        lineTo(w * 0.44f, h * 0.86f)
                        lineTo(w * 0.58f, h * 0.72f)
                        lineTo(w * 0.78f, h * 0.86f)
                        close()
                    }
                    drawPath(path = plane, color = Color.White)
                }

                BrandIconKind.TELEGRAM_DISCUSSION -> {
                    // Chat bubble emblem
                    val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val bubble = Path().apply {
                        moveTo(w * 0.18f, h * 0.22f)
                        lineTo(w * 0.82f, h * 0.22f)
                        lineTo(w * 0.82f, h * 0.66f)
                        lineTo(w * 0.40f, h * 0.66f)
                        lineTo(w * 0.18f, h * 0.84f)
                        close()
                    }
                    drawPath(path = bubble, color = Color.White, style = stroke)
                }

                BrandIconKind.GITHUB -> {
                    // Code / Repo brackets emblem
                    val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val left = Path().apply {
                        moveTo(w * 0.38f, h * 0.26f)
                        lineTo(w * 0.16f, h * 0.50f)
                        lineTo(w * 0.38f, h * 0.74f)
                    }
                    val right = Path().apply {
                        moveTo(w * 0.62f, h * 0.26f)
                        lineTo(w * 0.84f, h * 0.50f)
                        lineTo(w * 0.62f, h * 0.74f)
                    }
                    drawPath(path = left, color = Color.White, style = stroke)
                    drawPath(path = right, color = Color.White, style = stroke)
                }
            }
        }
    }
}

private fun loadOrFetchAvatar(cacheDir: IoFile): ImageBitmap? {
    val cached = IoFile(cacheDir, GITHUB_AVATAR_CACHE_FILE)
    if (cached.exists() && cached.length() > 256L) {
        runCatching {
            BitmapFactory.decodeFile(cached.absolutePath)?.asImageBitmap()
        }.getOrNull()?.let { return it }
    }
    return runCatching {
        val conn = (URL(GITHUB_AVATAR_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            instanceFollowRedirects = true
        }
        conn.inputStream.use { input ->
            val bytes = input.readBytes()
            if (bytes.size > 256) {
                runCatching { cached.writeBytes(bytes) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            } else {
                null
            }
        }
    }.getOrNull()
}
