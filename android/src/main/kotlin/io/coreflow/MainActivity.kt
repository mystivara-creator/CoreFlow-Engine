package io.coreflow

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.core.view.WindowCompat
import io.coreflow.ui.CoreFlowApp
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {
    private val deepLinkTab = mutableIntStateOf(-1)
    private val deepLinkPrompt = mutableStateOf<String?>(null)
    private val systemDarkMode = mutableStateOf(false)
    private val themeSnapshot = mutableStateOf<ImageBitmap?>(null)
    private val themeTransitionToken = mutableIntStateOf(0)
    private val shizukuRefreshToken = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CoreFlowManager.init(applicationContext)
        ShizukuBridge.registerListeners {
            shizukuRefreshToken.intValue += 1
        }
        enableEdgeToEdge()
        systemDarkMode.value = isNightMode(resources.configuration)
        consumeIntent(intent)
        setContent {
            var themeModeIndex by remember {
                mutableIntStateOf(AppPreferences.getThemeModeIndex(this))
            }
            val selectedMode = AppPreferences.themeModes[themeModeIndex]
            val isSysDark = systemDarkMode.value
            val effectiveDark = when (selectedMode) {
                ColorSchemeMode.Dark, ColorSchemeMode.MonetDark -> true
                ColorSchemeMode.Light, ColorSchemeMode.MonetLight -> false
                else -> isSysDark
            }
            // Nothing Phone Monochrome Industrial palette: high-contrast matte silver/obsidian keyColor
            val themeController = remember(selectedMode, isSysDark) {
                ThemeController(
                    colorSchemeMode = selectedMode,
                    keyColor = if (effectiveDark) Color(0xFFEBEBEB) else Color(0xFF141414),
                )
            }

            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !effectiveDark
                controller.isAppearanceLightNavigationBars = !effectiveDark
                window.decorView.setBackgroundColor(
                    if (effectiveDark) android.graphics.Color.BLACK else 0xFFF4F4F4.toInt(),
                )
            }

            val snapshot = themeSnapshot.value
            val token = themeTransitionToken.intValue
            val overlayAlpha = remember(token) { Animatable(1f) }
            LaunchedEffect(token) {
                if (themeSnapshot.value != null) {
                    overlayAlpha.snapTo(1f)
                    overlayAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = 360,
                            easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f),
                        ),
                    )
                    themeSnapshot.value = null
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (effectiveDark) Color.Black else Color(0xFFF4F4F4)),
            ) {
                MiuixTheme(controller = themeController) {
                    CoreFlowApp(
                        themeModeIndex = themeModeIndex,
                        onThemeModeChange = { newIdx ->
                            if (newIdx != themeModeIndex) {
                                triggerSmoothThemeCrossfade()
                                themeModeIndex = newIdx
                                AppPreferences.setThemeModeIndex(this@MainActivity, newIdx)
                            }
                        },
                        pendingTab = deepLinkTab.intValue.takeIf { it >= 0 },
                        pendingDialoguePrompt = deepLinkPrompt.value,
                        onConsumeDeepLink = {
                            deepLinkTab.intValue = -1
                            deepLinkPrompt.value = null
                        },
                        shizukuRefreshToken = shizukuRefreshToken.intValue,
                    )
                }

                if (snapshot != null) {
                    Image(
                        bitmap = snapshot,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = overlayAlpha.value },
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        ShizukuBridge.unregisterListeners()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        val nowDark = isNightMode(newConfig)
        if (nowDark != systemDarkMode.value) {
            triggerSmoothThemeCrossfade()
            systemDarkMode.value = nowDark
        }
        super.onConfigurationChanged(newConfig)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun isNightMode(config: Configuration): Boolean =
        (config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun triggerSmoothThemeCrossfade() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val animScale = runCatching {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        if (animScale <= 0f) return
        val root = window?.decorView ?: return
        if (!root.isAttachedToWindow || root.width <= 0 || root.height <= 0) return
        val captured = runCatching {
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            root.draw(canvas)
            bmp.asImageBitmap()
        }.getOrNull() ?: return
        themeSnapshot.value = captured
        themeTransitionToken.intValue += 1
    }

    private fun consumeIntent(intent: Intent?) {
        if (intent == null) return
        val tab = intent.getIntExtra(EXTRA_OPEN_TAB, -1)
        if (tab in 0..4) {
            deepLinkTab.intValue = tab
        }
        val prompt = intent.getStringExtra(EXTRA_FORENSIC_PROMPT)?.trim()
        if (!prompt.isNullOrEmpty()) {
            deepLinkPrompt.value = prompt
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "io.coreflow.EXTRA_OPEN_TAB"
        const val EXTRA_FORENSIC_PROMPT = "io.coreflow.EXTRA_FORENSIC_PROMPT"
    }
}
