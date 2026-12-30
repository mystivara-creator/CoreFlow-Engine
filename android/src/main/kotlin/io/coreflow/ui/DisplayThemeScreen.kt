package io.coreflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.R
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * Authentic HyperOS 4 Display & Theme Subpage built 100% on native MIUIX components:
 * - Collapsing GlassTopAppBar with MiuixScrollBehavior & progressive blur
 * - Real HyperOS 4 raster WebP preview assets for Light/Dark mode and Soft/Frosted glass
 * - Native MIUIX ArrowPreference, BasicComponent, Switch, SmallTitle & spring expand animations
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
    val primaryBlue = MiuixTheme.colorScheme.primary
    val surfaceColor = MiuixTheme.colorScheme.surface
    val dividerTint = onSurface.copy(alpha = if (dark) 0.08f else 0.07f)

    val scrollBehavior = MiuixScrollBehavior()
    val blurActive = advancedTextures && isRuntimeShaderSupported()
    val backdrop = if (blurActive) rememberLayerBackdrop(backgroundColor = surfaceColor) else null

    val isSystemAuto = themeModeIndex == 0 || themeModeIndex == 1
    val isDarkSelected = themeModeIndex == 3 || themeModeIndex == 5 || (isSystemAuto && dark)
    val isLightSelected = !isDarkSelected
    var showDarkOptions by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = surfaceColor,
        topBar = {
            GlassTopAppBar(
                title = if (isIndonesian) "Tampilan & Tema" else "Display & Theme",
                progressiveBlur = blurActive,
                backdrop = backdrop,
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    GlassIconButton(onClick = onBack) {
                        HyperOsBackChevron(tint = onSurface)
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .overScrollVertical()
                .scrollEndHaptic()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Authentic HyperOS Light mode / Dark mode Visual Preview Cards (Real WebP Assets)
            item(key = "color_mode_cards") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HyperOsAssetPreviewCard(
                        drawableRes = R.drawable.hyperos_theme_light,
                        label = if (isIndonesian) "Mode terang" else "Light mode",
                        selected = isLightSelected,
                        primaryBlue = primaryBlue,
                        onSurface = onSurface,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onThemeModeChange(2)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    HyperOsAssetPreviewCard(
                        drawableRes = R.drawable.hyperos_theme_dark,
                        label = if (isIndonesian) "Mode gelap" else "Dark mode",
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

            // 2. Dark mode options (Native MIUIX ArrowPreference + Spring Expand)
            item(key = "dark_mode_options") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                ) {
                    Column {
                        ArrowPreference(
                            title = if (isIndonesian) "Opsi mode gelap" else "Dark mode options",
                            endActions = {
                                Text(
                                    text = if (isSystemAuto) {
                                        if (isIndonesian) "Ikuti sistem" else "Follow system"
                                    } else {
                                        "Manual"
                                    },
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            },
                            onClick = { showDarkOptions = !showDarkOptions },
                        )
                        AnimatedVisibility(
                            visible = showDarkOptions,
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
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .height(0.75.dp)
                                        .background(dividerTint),
                                )
                                BasicComponent(
                                    title = if (isIndonesian) "Ikuti sistem otomatis" else "Follow system automatically",
                                    summary = if (isIndonesian) {
                                        "Menyesuaikan mode terang & gelap HyperOS secara otomatis"
                                    } else {
                                        "Automatically match HyperOS light and dark mode"
                                    },
                                    onClick = {
                                        onThemeModeChange(if (isSystemAuto) (if (dark) 3 else 2) else 1)
                                    },
                                    endActions = {
                                        Switch(
                                            checked = isSystemAuto,
                                            onCheckedChange = { follow ->
                                                onThemeModeChange(if (follow) 1 else (if (dark) 3 else 2))
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 3. Advanced textures (Native MIUIX BasicComponent + Switch)
            item(key = "advanced_textures") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                ) {
                    BasicComponent(
                        title = if (isIndonesian) "Tekstur lanjutan" else "Advanced textures",
                        summary = if (isIndonesian) {
                            "Menambahkan efek rendering seperti blur di seluruh sistem untuk pengalaman visual yang lebih kaya"
                        } else {
                            "Adds rendering effects like blurring across the system to provide an enhanced visual experience"
                        },
                        onClick = { onAdvancedTexturesChange(!advancedTextures) },
                        endActions = {
                            Switch(
                                checked = advancedTextures,
                                onCheckedChange = onAdvancedTexturesChange,
                            )
                        },
                    )
                }
            }

            // 4. Visual style (Real HyperOS 4 Soft glass / Frosted glass WebP Assets)
            item(key = "visual_style") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallTitle(
                        text = if (isIndonesian) "Gaya visual" else "Visual style",
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HyperOsAssetPreviewCard(
                            drawableRes = R.drawable.hyperos_glass_soft,
                            label = "Soft glass",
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
                        HyperOsAssetPreviewCard(
                            drawableRes = R.drawable.hyperos_glass_frosted,
                            label = "Frosted glass",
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

            // 5. Navigation preferences (Native MIUIX BasicComponent + Switch)
            item(key = "navigation_section") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SmallTitle(
                        text = if (isIndonesian) "Navigasi" else "Navigation",
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            BasicComponent(
                                title = if (isIndonesian) "Bilah navigasi mengambang" else "Floating navigation bar",
                                onClick = { onFloatingNavBarChange(!floatingNavBar) },
                                endActions = {
                                    Switch(
                                        checked = floatingNavBar,
                                        onCheckedChange = onFloatingNavBarChange,
                                    )
                                },
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .height(0.75.dp)
                                    .background(dividerTint),
                            )
                            BasicComponent(
                                title = if (isIndonesian) "Lencana notifikasi navigasi" else "Navigation badges",
                                onClick = { onNavBadgesChange(!navBadgesEnabled) },
                                endActions = {
                                    Switch(
                                        checked = navBadgesEnabled,
                                        onCheckedChange = onNavBadgesChange,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HyperOsAssetPreviewCard(
    drawableRes: Int,
    label: String,
    selected: Boolean,
    primaryBlue: Color,
    onSurface: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 480f),
        label = "hyperOsPreviewScale",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) primaryBlue else Color.Transparent,
        animationSpec = tween(220),
        label = "hyperOsPreviewBorder",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) primaryBlue else onSurface,
        animationSpec = tween(220),
        label = "hyperOsPreviewLabel",
    )

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(26.dp))
                .border(
                    width = 2.5.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(26.dp),
                )
                .padding(4.dp),
        ) {
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(21.dp)),
            )
        }
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = labelColor,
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
