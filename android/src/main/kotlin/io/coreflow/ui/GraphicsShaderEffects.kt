package io.coreflow.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import kotlin.math.PI

/**
 * Hardware-accelerated AGSL RuntimeShader (Android 13+ / API 33+, SkiaVK/SkiaGL GPU pipeline).
 * Renders a subtle, organic ambient aurora mesh directly on the GPU with zero CPU bitmap allocation.
 * Automatically falls back to a smooth Compose gradient Brush on API < 33.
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
fun Modifier.coreFlowGpuAuroraBackground(
    baseColor: Color,
    primaryGlow: Color,
    secondaryGlow: Color,
    intensity: Float = 0.85f,
    animate: Boolean = true,
): Modifier {
    val timeSec: Float = if (animate && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val transition = rememberInfiniteTransition(label = "coreflow_agsl_aurora")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "aurora_phase",
        )
        phase
    } else {
        0f
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(COREFLOW_AURORA_AGSL) }
        return this.drawWithCache {
            shader.setFloatUniform("iResolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            shader.setFloatUniform("iTime", timeSec)
            shader.setFloatUniform("uColorA", primaryGlow.red, primaryGlow.green, primaryGlow.blue, 1f)
            shader.setFloatUniform("uColorB", secondaryGlow.red, secondaryGlow.green, secondaryGlow.blue, 1f)
            shader.setFloatUniform("uBaseColor", baseColor.red, baseColor.green, baseColor.blue, 1f)
            shader.setFloatUniform("uIntensity", intensity.coerceIn(0f, 1.2f))
            val brush = ShaderBrush(shader)
            onDrawBehind {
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
