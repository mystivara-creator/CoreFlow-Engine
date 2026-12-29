package io.coreflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Original HyperOS-inspired primitives for the CoreFlow Companion.
 * This implementation does not bundle Xiaomi assets or claim official affiliation.
 */
internal object HyperOsPalette {
    val blueLight = Color(0xFF3482F6)
    val blueDark = Color(0xFF4D9CFF)
    val greenLight = Color(0xFF2EAD68)
    val greenDark = Color(0xFF42C982)
    val orangeLight = Color(0xFFE99A25)
    val orangeDark = Color(0xFFFFB547)
    val redLight = Color(0xFFE65353)
    val redDark = Color(0xFFFF6868)

    fun blue(dark: Boolean) = if (dark) blueDark else blueLight
    fun green(dark: Boolean) = if (dark) greenDark else greenLight
    fun orange(dark: Boolean) = if (dark) orangeDark else orangeLight
    fun red(dark: Boolean) = if (dark) redDark else redLight
    fun surface(dark: Boolean) = if (dark) Color(0xFF1A1C20) else Color.White
    fun canvas(dark: Boolean) = if (dark) Color(0xFF101114) else Color(0xFFF5F6F8)
    fun divider(dark: Boolean) = if (dark) Color(0xFF2A2D33) else Color(0xFFE9EBEF)
}

internal object HyperOsTokens {
    val cardRadius = 22.dp
    val controlRadius = 15.dp
    val iconBadgeSize = 38.dp
    val horizontalInset = 18.dp
    val rowVerticalInset = 13.dp
}

@Composable
internal fun HyperOsCard(
    modifier: Modifier = Modifier,
    radius: Dp = HyperOsTokens.cardRadius,
    inset: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(0.dp),
    color: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(radius)
    val background = color ?: HyperOsPalette.surface(dark)
    if (onClick == null) {
        Card(
            modifier = modifier.fillMaxWidth().clip(shape),
            colors = CardDefaults.defaultColors(color = background),
            cornerRadius = radius,
            insideMargin = inset,
            content = content,
        )
    } else {
        Card(
            modifier = modifier.fillMaxWidth().clip(shape),
            colors = CardDefaults.defaultColors(color = background),
            cornerRadius = radius,
            insideMargin = inset,
            onClick = onClick,
            content = content,
        )
    }
}

@Composable
internal fun HyperOsSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!trailing.isNullOrBlank()) {
            Text(trailing, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
internal fun HyperOsIconBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val badgeBg = tint.copy(alpha = if (dark) 0.20f else 0.12f)
    Box(
        modifier = modifier.size(HyperOsTokens.iconBadgeSize).clip(RoundedCornerShape(13.dp)).background(badgeBg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun HyperOsDivider(startIndent: Dp = 66.dp, endIndent: Dp = 16.dp) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Box(
        Modifier.fillMaxWidth().padding(start = startIndent, end = endIndent).height(0.7.dp)
            .background(HyperOsPalette.divider(dark)),
    )
}

@Composable
internal fun HyperOsSettingsRow(
    title: String,
    summary: String? = null,
    value: String? = null,
    leading: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = HyperOsTokens.rowVerticalInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leading != null) leading()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    summary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = if (enabled) 1f else 0.45f),
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Text(value, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (trailing != null) trailing()
    }
}

@Composable
internal fun HyperOsStatusDot(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
internal fun HyperOsSelectedMark() {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Icon(
        imageVector = MiuixIcons.Ok,
        contentDescription = "Selected",
        tint = HyperOsPalette.blue(dark),
        modifier = Modifier.size(18.dp),
    )
}

@Composable
internal fun HyperOsFootnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 5.dp),
    )
}

@Composable
internal fun HyperOsSpacing(height: Dp = 8.dp) {
    Spacer(Modifier.height(height))
}
