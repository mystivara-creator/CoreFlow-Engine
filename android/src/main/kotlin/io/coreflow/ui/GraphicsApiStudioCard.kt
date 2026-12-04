package io.coreflow.ui

import android.content.Context
import android.graphics.RuntimeShader
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.coreflow.CoreFlowManager
import io.coreflow.GraphicsApiController
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI

/**
 * Hardware-accelerated AGSL RuntimeShader (Android 13+ / API 33+, SkiaVK/SkiaGL GPU pipeline).
 * Consolidated directly inside GraphicsApiStudioCard.kt to keep the UI source tree lean.
 *
 * Battery & LTPO QC invariants:
 * - Reuses a single ShaderBrush instance (zero per-frame allocations).
 * - Zero-recomposition draw-phase `iTime` animation read via [State].
 * - Automatically pauses animation when app is not RESUMED, Power Saver is active,
 *   or Android Animator Duration Scale is disabled (0f), preserving LTPO idle refresh drops.
 */
private const val COREFLOW_AURORA_AGSL = """
    uniform float2 iResolution;
    uniform float iTime;
    uniform half4 uColorA;
    uniform half4 uColorB;
    uniform half4 uBaseColor;
    uniform float uIntensity;

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / max(iResolution, float2(1.0, 1.0));
        float wave1 = sin(uv.x * 3.4 + iTime * 0.75) * cos(uv.y * 2.6 - iTime * 0.55);
        float wave2 = sin((uv.x * 2.1 - uv.y * 2.8) + iTime * 0.45);
        float blend = clamp(0.5 + 0.35 * wave1 + 0.15 * wave2, 0.0, 1.0);
        half4 glow = mix(uColorA, uColorB, half(blend));
        float radial = 1.0 - smoothstep(0.15, 1.15, distance(uv, float2(0.82, 0.18)));
        float alpha = clamp((0.12 + 0.22 * radial) * uIntensity, 0.0, 0.42);
        return mix(uBaseColor, glow, half(alpha));
    }
"""

@Composable
private fun Modifier.coreFlowGpuAuroraBackground(
    baseColor: Color,
    primaryGlow: Color,
    secondaryGlow: Color,
    intensity: Float = 0.85f,
): Modifier {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val allowMotion = remember(context, isResumed) {
        if (!isResumed) {
            false
        } else {
            val powerSave = runCatching {
                (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
            }.getOrDefault(false)
            val animScale = runCatching {
                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            }.getOrDefault(1f)
            !powerSave && animScale > 0f
        }
    }

    val phaseState: State<Float>? = if (allowMotion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val transition = rememberInfiniteTransition(label = "coreflow_agsl_aurora")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 16000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "aurora_phase",
        )
    } else {
        null
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(COREFLOW_AURORA_AGSL) }
        val brush = remember(shader) { ShaderBrush(shader) }
        return this.drawWithCache {
            shader.setFloatUniform("iResolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            shader.setFloatUniform("uColorA", primaryGlow.red, primaryGlow.green, primaryGlow.blue, 1f)
            shader.setFloatUniform("uColorB", secondaryGlow.red, secondaryGlow.green, secondaryGlow.blue, 1f)
            shader.setFloatUniform("uBaseColor", baseColor.red, baseColor.green, baseColor.blue, 1f)
            shader.setFloatUniform("uIntensity", intensity.coerceIn(0f, 1.2f))
            onDrawBehind {
                shader.setFloatUniform("iTime", phaseState?.value ?: 0.9f)
                drawRect(brush = brush)
            }
        }
    }

    return this.drawWithCache {
        val fallbackBrush = Brush.linearGradient(
            colors = listOf(
                baseColor,
                primaryGlow.copy(alpha = (0.14f * intensity).coerceIn(0f, 0.25f)),
                secondaryGlow.copy(alpha = (0.10f * intensity).coerceIn(0f, 0.20f)),
            ),
        )
        onDrawBehind {
            drawRect(brush = fallbackBrush)
        }
    }
}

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
    val blueInk = IosPalette.blue(isDark)
    val greenInk = IosPalette.green(isDark)
    val indigoInk = IosPalette.indigo(isDark)
    val tealInk = IosPalette.teal(isDark)
    val purpleInk = IosPalette.purple(isDark)
    val glowPrimary = if (isDark) Color(0xFF0A84FF) else Color(0xFF5AC8FA)
    val glowSecondary = if (isDark) Color(0xFF5E5CE6) else Color(0xFF9C98F5)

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
        "Auto (OEM)",
        "SkiaVK (Vulkan)",
        "SkiaGL (GLES)",
    )

    val agslLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "AGSL Active" else "GPU Fallback"

    IosGroupedCard(
        cornerRadius = 26.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // AGSL RuntimeShader Sapphire-Indigo Aurora Header (LTPO & Power-Save aware)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .coreFlowGpuAuroraBackground(
                        baseColor = MiuixTheme.colorScheme.surfaceContainer,
                        primaryGlow = glowPrimary,
                        secondaryGlow = glowSecondary,
                        intensity = if (isDark) 0.58f else 0.48f,
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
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
                        val statusAccent = if (vkBoost) greenInk else blueInk
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(statusAccent.copy(alpha = if (isDark) 0.18f else 0.11f))
                                .clickable(enabled = !busy, onClick = onRefreshStack)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = if (vkBoost) "VK Boost · $fgApi" else "Live: $fgApi",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = statusAccent,
                                maxLines = 1,
                            )
                        }
                    }

                    // 3 equal-width non-truncating telemetry chips
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GraphicsMiniChip(
                            label = if (angleAvailable) "ANGLE Ready" else "No ANGLE",
                            highlight = angleAvailable,
                            accent = indigoInk,
                            modifier = Modifier.weight(1f),
                        )
                        GraphicsMiniChip(
                            label = agslLabel,
                            highlight = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                            accent = tealInk,
                            modifier = Modifier.weight(1f),
                        )
                        GraphicsMiniChip(
                            label = "Cache: ${stackState?.shaderCacheSizeText ?: "--"}",
                            highlight = false,
                            accent = blueInk,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Crisp 1-line Runtime HWUI Renderer Selector (Zero-Bootloop, resets on reboot)
            OverlayDropdownPreference(
                title = if (isIndonesian) "Renderer HWUI" else "HWUI Renderer",
                summary = if (isIndonesian) {
                    "Runtime aman · Otomatis reset saat reboot"
                } else {
                    "Safe runtime-only · Auto-resets on reboot"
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

            // Crisp 1-line Global ANGLE (OpenGL ES over Vulkan) Toggle (iOS 26/27 Liquid Glass Switch)
            IosInsetDivider(startIndent = 16.dp)
            IosSwitchRow(
                title = if (isIndonesian) "ANGLE Global" else "Global ANGLE",
                summary = if (!angleAvailable) {
                    if (isIndonesian) "Driver ANGLE tidak tersedia di ROM ini"
                    else "ANGLE driver not installed on this ROM"
                } else if (stackState?.angleGlobalEnabled == true) {
                    if (isIndonesian) "OpenGL ES → Vulkan aktif · Pengecualian per-app di tab Aplikasi"
                    else "OpenGL ES → Vulkan active · Per-app overrides in Apps tab"
                } else {
                    if (isIndonesian) "OpenGL ES → Vulkan · Atau aktifkan per-game di tab Aplikasi"
                    else "OpenGL ES → Vulkan · Or enable per-game in Apps tab"
                },
                checked = stackState?.angleGlobalEnabled == true,
                enabled = !busy && angleAvailable,
                onCheckedChange = onToggleGlobalAngle,
            )

            IosInsetDivider(startIndent = 16.dp)

            // Custom GPU / Updatable Driver Inspector + Balanced 2-Button Action Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isIndonesian) "Driver GPU / Vulkan" else "GPU / Vulkan Driver",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stackState?.customDriverSource ?: "Stock OEM",
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (stackState?.customDriverDetected == true) purpleInk
                        else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val perAppCount = (stackState?.anglePerAppMap?.size ?: 0) +
                    (stackState?.updatableDriverOptInApps?.size ?: 0)
                val perAppLabel = if (isIndonesian) {
                    "$perAppCount aplikasi"
                } else {
                    if (perAppCount == 1) "1 app" else "$perAppCount apps"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "RenderEngine: ${stackState?.renderEngineBackend ?: "auto"} · Per-app: $perAppLabel",
                        fontSize = 11.5.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (isIndonesian) "Probe Ulang" else "Re-probe",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = blueInk,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = !busy, onClick = onRefreshStack)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Symmetrical, single-line, equal-height 2-button iOS footer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IosSecondaryButton(
                        text = if (isIndonesian) "Hapus Shader" else "Flush Cache",
                        onClick = onFlushShaderCache,
                        enabled = !busy,
                        height = 42.dp,
                        modifier = Modifier.weight(1f),
                    )
                    IosPrimaryButton(
                        text = "Reset Stock",
                        onClick = onResetToStock,
                        enabled = !busy,
                        height = 42.dp,
                        modifier = Modifier.weight(1f),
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
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (highlight) accent.copy(alpha = if (dark) 0.18f else 0.11f)
                else MiuixTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
            )
            .padding(horizontal = 6.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Medium,
            color = if (highlight) accent else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
