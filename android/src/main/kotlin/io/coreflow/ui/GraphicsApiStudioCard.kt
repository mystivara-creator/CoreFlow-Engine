package io.coreflow.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.CoreFlowManager
import io.coreflow.GraphicsApiController
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
fun GraphicsApiStudioCard(
    strings: AppStrings,
    daemonGraphics: CoreFlowManager.GraphicsTelemetry?,
    stackState: GraphicsApiController.GraphicsStackState?,
    busy: Boolean,
    onRefreshStack: () -> Unit,
    onSetHwuiRenderer: (String) -> Unit,
    onToggleGlobalAngle: (Boolean) -> Unit,
    onFlushShaderCache: () -> Unit,
    onResetToStock: () -> Unit,
) {
    val isIndonesian = strings.isIndonesian
    val isDark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val accentPrimary = MiuixTheme.colorScheme.primary
    val accentSecondary = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)

    val gpuModel = stackState?.gpuModel?.takeIf { it.isNotBlank() && it != "Unknown" }
        ?: daemonGraphics?.gpuModel?.takeIf { it.isNotBlank() && it != "Unknown" }
        ?: "System GPU"
    val gpuVendor = stackState?.gpuVendor?.takeIf { it != "Unknown" }
        ?: daemonGraphics?.gpuVendor?.takeIf { it != "Unknown" }
        ?: "GPU Pipeline"
    val vulkanAvailable = stackState?.vulkanAvailable ?: (daemonGraphics?.vulkanAvailable == true)
    val vulkanLabel = stackState?.vulkanVersion?.takeIf { it.isNotBlank() }
        ?: if (vulkanAvailable) "Vulkan (${daemonGraphics?.vulkanHal ?: "Ready"})" else "Unavailable"
    val angleAvailable = stackState?.angleAvailable ?: (daemonGraphics?.angleAvailable == true)
    val fgApi = daemonGraphics?.foregroundApi?.takeIf { it.isNotBlank() } ?: "Auto"
    val vkBoost = daemonGraphics?.vulkanPipelineBoost == true

    val hwuiCurrent = (stackState?.hwuiRenderer ?: daemonGraphics?.hwuiRenderer ?: "auto").lowercase()
    val hwuiIndex = when (hwuiCurrent) {
        "skiavk" -> 1
        "skiagl" -> 2
        else -> 0
    }
    val hwuiItems = listOf(
        if (isIndonesian) "Auto (OEM Default)" else "Auto (OEM Default)",
        "SkiaVK (Vulkan)",
        "SkiaGL (OpenGL ES)",
    )

    val agslLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "AGSL GPU Active" else "Compose Fallback"

    Card(
        modifier = Modifier.fillMaxWidth(),
        pressFeedbackType = PressFeedbackType.None,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // AGSL RuntimeShader GPU Aurora Hero Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .coreFlowGpuAuroraBackground(
                        baseColor = MiuixTheme.colorScheme.surfaceContainer,
                        primaryGlow = if (vkBoost) Color(0xFF6366F1) else accentPrimary,
                        secondaryGlow = accentSecondary,
                        intensity = if (isDark) 0.95f else 0.65f,
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = gpuModel,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "$gpuVendor · $vulkanLabel",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (vkBoost) Color(0xFF10B981).copy(alpha = 0.18f)
                                    else accentPrimary.copy(alpha = 0.14f),
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (vkBoost) "VK Boost · $fgApi" else "Live: $fgApi",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (vkBoost) Color(0xFF10B981) else accentPrimary,
                            )
                        }
                    }

                    // Compact telemetry chips row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GraphicsMiniChip(
                            label = if (angleAvailable) "ANGLE Ready" else "No ANGLE",
                            highlight = angleAvailable,
                            modifier = Modifier.weight(1f),
                        )
                        GraphicsMiniChip(
                            label = agslLabel,
                            highlight = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                            modifier = Modifier.weight(1f),
                        )
                        GraphicsMiniChip(
                            label = "Cache: ${stackState?.shaderCacheSizeText ?: "--"}",
                            highlight = false,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Runtime HWUI Renderer Selector (Zero-Bootloop, resets on reboot)
            OverlayDropdownPreference(
                title = if (isIndonesian) "Renderer HWUI (Runtime Aman)" else "HWUI Renderer (Safe Runtime)",
                summary = if (isIndonesian) {
                    "Aktif untuk aplikasi baru, otomatis kembali normal saat reboot (bebas bootloop)"
                } else {
                    "Applies to new app launches, auto-resets on reboot (zero bootloop risk)"
                },
                items = hwuiItems,
                selectedIndex = hwuiIndex,
                enabled = !busy,
                onSelectedIndexChange = { idx ->
                    val mode = when (idx) {
                        1 -> "skiavk"
                        2 -> "skiagl"
                        else -> "auto"
                    }
                    onSetHwuiRenderer(mode)
                },
            )

            // Global ANGLE (OpenGL ES over Vulkan) Toggle
            SwitchPreference(
                title = if (isIndonesian) "Global ANGLE (OpenGL ES → Vulkan)" else "Global ANGLE (OpenGL ES → Vulkan)",
                summary = if (!angleAvailable) {
                    if (isIndonesian) "Driver ANGLE tidak tersedia pada ROM ini (diblokir otomatis)"
                    else "ANGLE driver not installed on this ROM (fail-closed)"
                } else if (stackState?.angleGlobalEnabled == true) {
                    if (isIndonesian) "Aktif global · Atur pengecualian per-aplikasi di tab Aplikasi"
                    else "Active globally · Configure per-app overrides in Apps tab"
                } else {
                    if (isIndonesian) "Nonaktif global · Bisa diaktifkan khusus per-game di tab Aplikasi"
                    else "Global off · Enable selectively per-game in Apps tab"
                },
                checked = stackState?.angleGlobalEnabled == true,
                enabled = !busy && angleAvailable,
                onCheckedChange = onToggleGlobalAngle,
            )

            // Custom GPU / Updatable Driver Inspector Block
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isIndonesian) "Driver GPU / Vulkan Aktif" else "Active GPU / Vulkan Driver",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stackState?.customDriverSource ?: "Stock OEM",
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (stackState?.customDriverDetected == true) Color(0xFF10B981)
                        else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }

                val perAppCount = (stackState?.anglePerAppMap?.size ?: 0) +
                    (stackState?.updatableDriverOptInApps?.size ?: 0)
                Text(
                    text = if (isIndonesian) {
                        "RenderEngine: ${stackState?.renderEngineBackend ?: "auto"} · Override per-app aktif: $perAppCount aplikasi (kelola di tab Aplikasi)"
                    } else {
                        "RenderEngine: ${stackState?.renderEngineBackend ?: "auto"} · Active per-app rules: $perAppCount apps (manage in Apps tab)"
                    },
                    fontSize = 11.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Action Row: Refresh, Flush Shader Cache, Reset Stock
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        text = if (isIndonesian) "Probe" else "Probe",
                        onClick = onRefreshStack,
                        enabled = !busy,
                        modifier = Modifier.weight(0.9f),
                    )
                    TextButton(
                        text = if (isIndonesian) "Bersihkan Shader" else "Flush Shaders",
                        onClick = onFlushShaderCache,
                        enabled = !busy,
                        modifier = Modifier.weight(1.3f),
                    )
                    TextButton(
                        text = if (isIndonesian) "Reset Stock" else "Reset Stock",
                        onClick = onResetToStock,
                        enabled = !busy,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1.1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun GraphicsMiniChip(
    label: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (highlight) MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
            )
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Medium,
            color = if (highlight) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
