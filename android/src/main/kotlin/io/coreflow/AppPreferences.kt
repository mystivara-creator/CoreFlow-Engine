package io.coreflow

import android.content.Context
import top.yukonga.miuix.kmp.theme.ColorSchemeMode

object AppPreferences {
    private const val PREFS_NAME = "coreflow_companion_prefs"
    private const val KEY_THEME_MODE = "theme_mode_index"
    private const val KEY_POLL_INTERVAL_IDX = "poll_interval_index"
    private const val KEY_LANGUAGE_IDX = "language_index"

    val themeModeLabels: List<String> = listOf(
        "Monet System",
        "System",
        "Light",
        "Dark",
        "Monet Light",
        "Monet Dark",
    )

    val themeModes: List<ColorSchemeMode> = listOf(
        ColorSchemeMode.MonetSystem,
        ColorSchemeMode.System,
        ColorSchemeMode.Light,
        ColorSchemeMode.Dark,
        ColorSchemeMode.MonetLight,
        ColorSchemeMode.MonetDark,
    )

    val pollIntervalLabels: List<String> = listOf(
        "Fast (1.5s)",
        "Balanced (2.5s)",
        "Battery Saver (5.0s)",
    )

    val pollIntervalValuesMs: List<Long> = listOf(1500L, 2500L, 5000L)

    val languageLabels: List<String> = listOf(
        "System Default",
        "English",
        "Bahasa Indonesia",
    )

    fun getThemeModeIndex(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_THEME_MODE, 0)
            .coerceIn(0, themeModes.lastIndex)

    fun setThemeModeIndex(context: Context, index: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_THEME_MODE, index.coerceIn(0, themeModes.lastIndex))
            .apply()
    }

    fun getPollIntervalIndex(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_POLL_INTERVAL_IDX, 1)
            .coerceIn(0, pollIntervalValuesMs.lastIndex)

    fun setPollIntervalIndex(context: Context, index: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_POLL_INTERVAL_IDX, index.coerceIn(0, pollIntervalValuesMs.lastIndex))
            .apply()
    }

    private const val KEY_PRE_POWERSAVE_PROFILE = "pre_powersave_profile"
    private const val KEY_FLOATING_NAV_BAR = "floating_nav_bar"
    private const val KEY_NAV_BADGES = "nav_badges_enabled"

    fun getLanguageIndex(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LANGUAGE_IDX, 0)
            .coerceIn(0, languageLabels.lastIndex)

    fun setLanguageIndex(context: Context, index: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LANGUAGE_IDX, index.coerceIn(0, languageLabels.lastIndex))
            .apply()
    }

    fun getFloatingNavBar(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FLOATING_NAV_BAR, true)

    fun setFloatingNavBar(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FLOATING_NAV_BAR, enabled)
            .apply()
    }

    fun getNavBadgesEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NAV_BADGES, true)

    fun setNavBadgesEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NAV_BADGES, enabled)
            .apply()
    }

    private const val KEY_PRO_MODE = "pro_mode_enabled"
    private const val KEY_GLASS_STYLE = "hyperos_glass_style_index"
    private const val KEY_ADVANCED_TEXTURES = "hyperos_advanced_textures"

    val glassStyleLabels: List<String> = listOf(
        "Clear",
        "Tinted",
    )

    fun isProMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PRO_MODE, false)

    fun setProMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PRO_MODE, enabled)
            .apply()
    }

    fun getGlassStyleIndex(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_GLASS_STYLE, 0)
            .coerceIn(0, glassStyleLabels.lastIndex)

    fun setGlassStyleIndex(context: Context, index: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_GLASS_STYLE, index.coerceIn(0, glassStyleLabels.lastIndex))
            .apply()
    }

    fun getAdvancedTextures(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ADVANCED_TEXTURES, true)

    fun setAdvancedTextures(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ADVANCED_TEXTURES, enabled)
            .apply()
    }

    private const val KEY_UPDATE_ETAG = "update_release_etag"
    private const val KEY_UPDATE_RELEASE_JSON = "update_release_json"
    private const val KEY_UPDATE_MANIFEST_JSON = "update_manifest_json"
    private const val KEY_UPDATE_CHECKED_AT_MS = "update_checked_at_ms"

    fun getUpdateCheckedAtMs(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_UPDATE_CHECKED_AT_MS, 0L)

    fun setUpdateCheckedAtMs(context: Context, tsMs: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_UPDATE_CHECKED_AT_MS, tsMs)
            .apply()
    }

    fun getUpdateReleaseEtag(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_UPDATE_ETAG, null)

    fun getCachedReleaseJson(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_UPDATE_RELEASE_JSON, null)

    fun setCachedReleasePayload(context: Context, json: String, etag: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UPDATE_RELEASE_JSON, json)
            .apply {
                if (!etag.isNullOrBlank()) putString(KEY_UPDATE_ETAG, etag)
            }
            .apply()
    }

    fun getCachedManifestJson(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_UPDATE_MANIFEST_JSON, null)

    fun setCachedManifestJson(context: Context, json: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UPDATE_MANIFEST_JSON, json)
            .apply()
    }

    fun getPrePowerSaveProfile(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PRE_POWERSAVE_PROFILE, null)

    fun setPrePowerSaveProfile(context: Context, configValue: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (configValue.isNullOrBlank()) remove(KEY_PRE_POWERSAVE_PROFILE)
                else putString(KEY_PRE_POWERSAVE_PROFILE, configValue)
            }
            .apply()
    }

    private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed_v6"
    private const val KEY_NOTIF_GAMING = "notif_channel_gaming"
    private const val KEY_NOTIF_SECURITY = "notif_channel_security"
    private const val KEY_NOTIF_THERMAL = "notif_channel_thermal"
    private const val KEY_NOTIF_LEARNING = "notif_channel_learning"

    fun isOnboardingCompleted(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ONBOARDING_COMPLETED, false)

    fun setOnboardingCompleted(context: Context, completed: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONBOARDING_COMPLETED, completed)
            .apply()
    }

    fun isNotifGamingEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_GAMING, true)

    fun setNotifGamingEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIF_GAMING, enabled)
            .apply()
    }

    fun isNotifSecurityEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_SECURITY, true)

    fun setNotifSecurityEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIF_SECURITY, enabled)
            .apply()
    }

    fun isNotifThermalEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_THERMAL, true)

    fun setNotifThermalEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIF_THERMAL, enabled)
            .apply()
    }

    fun isNotifLearningEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIF_LEARNING, true)

    fun setNotifLearningEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIF_LEARNING, enabled)
            .apply()
    }
}
