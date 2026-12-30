package io.coreflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Pure HyperOS 4 Display & Theme Subpage.
 * Mirrors native HyperOS "Display & brightness" + "Visual style":
 * - Side-by-side blue-gradient Light mode / Dark mode visual cards
 * - Dark mode options (Follow system / Auto)
 * - Advanced textures toggle (official MIUIX Blue Switch)
 * - Visual style (Soft glass / Frosted glass blue-ribbon preview cards)
 * - Navigation preferences (Floating navigation bar & Navigation badges)
 */
@Composable
internal fun DisplayThemeScreen(
    isIndonesian: Boolean,
    themeModeIndex: Int,
    onThemeModeChange: (Int) -> Unit,
    advancedTextures: Boolean,
    onAdvancedTexturesChange: (Boolean) -> Unit,
    glassStyleIndex: Int,
    onGlassStyleChange: (Int) -> Unit,
    floatingNavBar: Boolean,
    onFloatingNavBarChange: (Boolean) -> Unit,
    navBadgesEnabled: Boolean,
    onNavBadgesChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val onSurface = MiuixTheme.colorScheme.onSurface
    val summaryInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primaryBlue = MiuixTheme.colorScheme.primary
    val dividerTint = onSurface.copy(alpha = if (dark) 0.08f else 0.07f)

    val isSystemAuto = themeModeIndex == 0 || themeModeIndex == 1
    val isLightSelected = themeModeIndex == 2 || themeModeIndex == 4 || (isSystemAuto && !dark)
    val isDarkSelected = themeModeIndex == 3 || themeModeIndex == 5 || (isSystemAuto && dark)
    var showDarkOptions by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Authentic HyperOS Back Navigation Bar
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
                HyperOsBackChevron(tint = onSurface)
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical()
                .scrollEndHaptic(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Large HyperOS Page Title
            item(key = "title") {
                Text(
                    text = if (isIndonesian) "Tampilan & Tema" else "Display & Theme",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Normal,
                    letterSpacing = (-0.6).sp,
                    color = onSurface,
                    modifier = Modifier.padding(start = 2.dp, top = 2.dp, bottom = 6.dp),
                )
            }

            // 1. Authentic HyperOS Light mode / Dark mode Visual Preview Cards
            item(key = "color_mode_cards") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HyperOsThemeModePreviewCard(
                        label = if (isIndonesian) "Mode terang" else "Light mode",
                        isDarkPreview = false,
                        selected = isLightSelected && !isDarkSelected,
                        primaryBlue = primaryBlue,
                        onSurface = onSurface,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onThemeModeChange(2)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    HyperOsThemeModePreviewCard(
                        label = if (isIndonesian) "Mode gelap" else "Dark mode",
                        isDarkPreview = true,
                        selected = isDarkSelected,
                        primaryBlue = primaryBlue,
                        onSurface = onSurface,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onThemeModeChange(3)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 2. Dark mode options (Follow system / Auto)
            item(key = "dark_mode_options") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDarkOptions = !showDarkOptions }
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (isIndonesian) "Opsi mode gelap" else "Dark mode options",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = onSurface,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (isSystemAuto) {
                                        if (isIndonesian) "Ikuti sistem" else "Follow system"
                                    } else {
                                        if (isIndonesian) "Manual" else "Manual"
                                    },
                                    fontSize = 13.sp,
                                    color = summaryInk,
                                )
                                Text(
                                    text = if (showDarkOptions) "⌄" else "›",
                                    fontSize = 18.sp,
                                    color = summaryInk.copy(alpha = 0.7f),
                                )
                            }
                        }
                        if (showDarkOptions) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .height(0.75.dp)
                                    .background(dividerTint),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onThemeModeChange(if (isSystemAuto) (if (dark) 3 else 2) else 1)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isIndonesian) "Ikuti sistem otomatis" else "Follow system automatically",
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = onSurface,
                                    )
                                    Text(
                                        text = if (isIndonesian) {
                                            "Menyesuaikan mode terang & gelap HyperOS secara otomatis"
                                        } else {
                                            "Automatically match HyperOS light and dark mode"
                                        },
                                        fontSize = 12.sp,
                                        color = summaryInk,
                                    )
                                }
                                Switch(
                                    checked = isSystemAuto,
                                    onCheckedChange = { follow ->
                                        onThemeModeChange(if (follow) 1 else (if (dark) 3 else 2))
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 3. Advanced textures (Authentic HyperOS copy + MIUIX Blue Switch)
            item(key = "advanced_textures") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onAdvancedTexturesChange(!advancedTextures)
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                        ) {
                            Text(
                                text = if (isIndonesian) "Tekstur lanjutan" else "Advanced textures",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = onSurface,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = if (isIndonesian) {
                                    "Menambahkan efek rendering seperti blur di seluruh antarmuka untuk pengalaman visual yang lebih kaya"
                                } else {
                                    "Adds rendering effects like blurring across the system to provide an enhanced visual experience"
                                },
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = summaryInk,
                            )
                        }
                        Switch(
                            checked = advancedTextures,
                            onCheckedChange = onAdvancedTexturesChange,
                        )
                    }
                }
            }

            // 4. Visual style (Soft glass / Frosted glass authentic HyperOS cards)
            item(key = "visual_style") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isIndonesian) "Gaya visual" else "Visual style",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = summaryInk,
                        modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HyperOsVisualStylePreviewCard(
                            label = "Soft glass",
                            isFrosted = false,
                            selected = advancedTextures && glassStyleIndex == 0,
                            primaryBlue = primaryBlue,
                            onSurface = onSurface,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (!advancedTextures) onAdvancedTexturesChange(true)
                                onGlassStyleChange(0)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        HyperOsVisualStylePreviewCard(
                            label = "Frosted glass",
                            isFrosted = true,
                            selected = advancedTextures && glassStyleIndex == 1,
                            primaryBlue = primaryBlue,
                            onSurface = onSurface,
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

            // 5. Navigation preferences (MIUIX Blue Switches)
            item(key = "navigation_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isIndonesian) "Navigasi" else "Navigation",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = summaryInk,
                        modifier = Modifier.padding(start = 6.dp, top = 4.dp),
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onFloatingNavBarChange(!floatingNavBar) }
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (isIndonesian) "Bilah navigasi mengambang" else "Floating navigation bar",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = floatingNavBar,
                                    onCheckedChange = onFloatingNavBarChange,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .height(0.75.dp)
                                    .background(dividerTint),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavBadgesChange(!navBadgesEnabled) }
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (isIndonesian) "Lencana notifikasi navigasi" else "Navigation badges",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = navBadgesEnabled,
                                    onCheckedChange = onNavBadgesChange,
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
private fun HyperOsThemeModePreviewCard(
    label: String,
    isDarkPreview: Boolean,
    selected: Boolean,
    primaryBlue: Color,
    onSurface: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.92f)
                .clip(RoundedCornerShape(26.dp))
                .border(
                    width = 2.5.dp,
                    color = if (selected) primaryBlue else Color.Transparent,
                    shape = RoundedCornerShape(26.dp),
                )
                .padding(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(21.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF4B83FF), Color(0xFF58B4FF)),
                        ),
                    )
                    .padding(horizontal = 12.dp, vertical = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                val pillBg = if (isDarkPreview) Color(0xFF0F1A38).copy(alpha = 0.36f) else Color.White.copy(alpha = 0.38f)
                val lineInk = if (isDarkPreview) Color.White.copy(alpha = 0.38f) else Color(0xFF305CB2).copy(alpha = 0.42f)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    repeat(2) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(pillBg)
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.5.dp)
                                    .clip(CircleShape)
                                    .background(lineInk),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .height(4.5.dp)
                                    .clip(CircleShape)
                                    .background(lineInk),
                            )
                        }
                    }
                }
            }
        }
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) primaryBlue else onSurface,
        )
    }
}

@Composable
private fun HyperOsVisualStylePreviewCard(
    label: String,
    isFrosted: Boolean,
    selected: Boolean,
    primaryBlue: Color,
    onSurface: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.92f)
                .clip(RoundedCornerShape(26.dp))
                .border(
                    width = 2.5.dp,
                    color = if (selected) primaryBlue else Color.Transparent,
                    shape = RoundedCornerShape(26.dp),
                )
                .padding(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(21.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    // Base luminous sky-to-ice backdrop
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFFE6EEF6),
                                Color(0xFF9AD4FF),
                                Color(0xFF198FF0),
                            ),
                            start = Offset(w * 0.75f, 0f),
                            end = Offset(0f, h),
                        ),
                    )
                    // Lower sweeping azure wave
                    val lowerWave = Path().apply {
                        moveTo(0f, h * 0.62f)
                        cubicTo(w * 0.32f, h * 0.50f, w * 0.68f, h * 0.72f, w, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(
                        path = lowerWave,
                        brush = Brush.linearGradient(
                            colors = listOf(Color(0xFF1E9BFF), Color(0xFF0E68D9)),
                            start = Offset(0f, h * 0.55f),
                            end = Offset(w, h),
                        ),
                    )
                    // Diagonal deep cobalt ribbon strokes
                    val ribbon1 = Path().apply {
                        moveTo(-w * 0.08f, h * 0.14f)
                        cubicTo(w * 0.28f, h * 0.38f, w * 0.58f, h * 0.68f, w * 0.82f, h * 1.05f)
                    }
                    drawPath(
                        path = ribbon1,
                        color = Color(0xFF0A2E7A).copy(alpha = 0.62f),
                        style = Stroke(width = w * 0.032f, cap = StrokeCap.Round),
                    )
                    val ribbon2 = Path().apply {
                        moveTo(w * 0.76f, -h * 0.04f)
                        cubicTo(w * 0.62f, h * 0.34f, w * 0.64f, h * 0.66f, w * 0.96f, h * 1.04f)
                    }
                    drawPath(
                        path = ribbon2,
                        color = Color(0xFF0B3588).copy(alpha = 0.55f),
                        style = Stroke(width = w * 0.028f, cap = StrokeCap.Round),
                    )

                    // Center glass capsule pill (Soft = crisp refractive tint, Frosted = milky diffused)
                    val pillW = w * 0.74f
                    val pillH = h * 0.28f
                    val pillLeft = (w - pillW) / 2f
                    val pillTop = (h - pillH) / 2f
                    val cr = CornerRadius(pillH / 2f, pillH / 2f)

                    drawRoundRect(
                        brush = if (isFrosted) {
                            Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.68f),
                                    Color(0xFFD6EAFF).copy(alpha = 0.78f),
                                ),
                                start = Offset(pillLeft, pillTop),
                                end = Offset(pillLeft + pillW, pillTop + pillH),
                            )
                        } else {
                            Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.32f),
                                    Color(0xFFCDE7FF).copy(alpha = 0.44f),
                                ),
                                start = Offset(pillLeft, pillTop),
                                end = Offset(pillLeft + pillW, pillTop + pillH),
                            )
                        },
                        topLeft = Offset(pillLeft, pillTop),
                        size = Size(pillW, pillH),
                        cornerRadius = cr,
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (isFrosted) 0.72f else 0.58f),
                        topLeft = Offset(pillLeft, pillTop),
                        size = Size(pillW, pillH),
                        cornerRadius = cr,
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                }
            }
        }
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) primaryBlue else onSurface,
        )
    }
}

@Composable
internal fun HyperOsBackChevron(tint: Color) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.64f, h * 0.20f)
            lineTo(w * 0.34f, h * 0.50f)
            lineTo(w * 0.64f, h * 0.80f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}
