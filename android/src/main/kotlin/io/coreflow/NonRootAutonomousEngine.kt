package io.coreflow

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * CoreFlow Non-Root Autonomous Engine (UID 2000 via Shizuku / AxManager 3.0+).
 *
 * Strictly obeys the CoreFlow Telemetry Honesty Contract:
 * - Reads real Android framework & procfs telemetry (dumpsys thermalservice, dumpsys battery,
 *   dumpsys gfxinfo framestats, dumpsys activity/window, /proc/meminfo, /proc/stat).
 * - Applies ONLY genuinely effective, 100% reversible UID-2000 optimizations:
 *   1) Android 13+ Game Mode thermal-aware switching (`cmd game mode`)
 *   2) Reversible App Standby Bucket restraint (`am set-standby-bucket`)
 *   3) On-demand / cool-charging ART `speed-profile` hygiene (`cmd package compile`)
 *   4) Baseline-captured `cached_apps_freezer` management
 * - Never fakes root-only kernel controls (uclamp, schedutil/walt, GPU devfreq, MGLRU, bypass).
 */
object NonRootAutonomousEngine {

    private const val PREFS_NAME = "coreflow_nonroot_state"
    private const val KEY_PAUSED = "paused_oem"
    private const val KEY_EXCLUDED = "excluded_apps"
    private const val KEY_GAMING = "gaming_apps"
    private const val KEY_FREEZER_BASELINE = "baseline_cached_apps_freezer"
    private const val KEY_FREEZER_MODIFIED = "modified_cached_apps_freezer"
    private const val KEY_GAME_MODES_MODIFIED = "modified_game_modes"
    private const val KEY_GAME_MODE_BASELINES = "game_mode_baselines"

    private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val KNOWN_GAME_HINTS = listOf(
        "genshin", "honkai", "starrail", "pubg", "mobile.legends", "codm",
        "freefire", "wildrift", "fortnite", "roblox", "minecraft", "wuthering",
        "zenless", "carx", "asphalt", "arena.breakout", "valorant", "brawlstars",
    )

    private val lock = Any()
    private val startedMs = System.currentTimeMillis()
    private val historyBuf = ArrayDeque<CoreFlowManager.HistorySample>(64)
    private val episodeBuf = ArrayDeque<CoreFlowManager.DecisionEpisode>(32)
    private val appDnaMap = LinkedHashMap<String, MutableAppDna>()
    private val appliedGameModes = HashMap<String, String>()

    private var episodeSeq = 1L
    private var prevCpuTotal = 0L
    private var prevCpuIdle = 0L
    private var prevBattTempC: Float? = null
    private var prevBattTempMs = 0L
    private var cachedSocModel = ""
    private var cachedKernelVersion = ""
    private var cachedProviderLabel = "Shizuku / AxManager"
    private var lastThermalVelocityCpm = 0f
    private var tempSampleCount = 0L
    private var tempSumC = 0.0
    private var peakSocC = -1f
    private var thermalGuardEvents = 0L
    private var prevThermalGuard = false
    private var prevCellShieldActive = false
    private var lastDnaForegroundPackage = ""
    private var lastGameModeForegroundPackage = ""

    // Brain 7 Non-Root Degraded-Cell Guardian state (real telemetry only)
    private var cellPrevSocPct: Int? = null
    private var cellPrevSocMs = 0L
    private var cellPrevCharging: Boolean? = null
    private var cellVoltageSagActive = false
    private var cellSocCliffLatchUntilMs = 0L
    private var cellVoltageSagLatchUntilMs = 0L
    private var cellPrevVoltageMv = 0f
    private var cellPrevCurrentMa = 0f
    private var cellRintMohmEma = 0f
    private var cellRintSamples = 0

    private data class MutableAppDna(
        var samples: Int = 0,
        var launches: Int = 0,
        var fpsSum: Double = 0.0,
        var fpsCount: Int = 0,
        var heatVelocitySum: Double = 0.0,
        var heatCount: Int = 0,
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isPaused(context: Context): Boolean = prefs(context).getBoolean(KEY_PAUSED, false)

    fun hasPendingGameModeRecovery(context: Context): Boolean =
        prefs(context).getStringSet(KEY_GAME_MODES_MODIFIED, emptySet()).orEmpty().isNotEmpty()

    fun getExcludedApps(context: Context): List<String> =
        prefs(context).getStringSet(KEY_EXCLUDED, emptySet()).orEmpty().sorted()

    fun getGamingApps(context: Context): List<String> =
        prefs(context).getStringSet(KEY_GAMING, emptySet()).orEmpty().sorted()

    private fun recordEpisode(
        domain: String,
        trigger: String,
        action: String,
        outcome: String,
        socTempC: Float?,
        renderPressure: Float,
        capacityScale: Float,
    ) {
        synchronized(lock) {
            if (episodeBuf.size >= 24) episodeBuf.removeFirst()
            episodeBuf.addLast(
                CoreFlowManager.DecisionEpisode(
                    id = episodeSeq++,
                    tsMs = System.currentTimeMillis(),
                    domain = domain,
                    trigger = trigger,
                    action = action,
                    outcome = outcome,
                    socTempC = socTempC,
                    renderPressure = renderPressure,
                    capacityScale = capacityScale,
                ),
            )
        }
    }

    suspend fun setPaused(context: Context, paused: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            prefs(context).edit().putBoolean(KEY_PAUSED, paused).apply()
            if (paused) {
                rollbackGameModesInternal(context)
            }
            recordEpisode(
                domain = "shizuku",
                trigger = "ConfigReload",
                action = if (paused) "Paused (Stock OEM A/B)" else "Resumed Shizuku / AxManager autonomous mode",
                outcome = "verified",
                socTempC = prevBattTempC,
                renderPressure = 0f,
                capacityScale = 1f,
            )
            paused
        }
    }

    suspend fun setAppExcluded(context: Context, packageName: String, excluded: Boolean): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(PACKAGE_REGEX.matches(packageName)) { "Invalid package name" }
                val set = prefs(context).getStringSet(KEY_EXCLUDED, emptySet()).orEmpty().toMutableSet()
                if (excluded) {
                    val modified = prefs(context).getStringSet(KEY_GAME_MODES_MODIFIED, emptySet()).orEmpty()
                    if (packageName in modified || packageName in appliedGameModes) {
                        if (!restoreGameModeBaseline(context, packageName)) {
                            throw IllegalStateException("Game Mode baseline unavailable or restore failed for $packageName")
                        }
                    }
                    set.add(packageName)
                } else {
                    set.remove(packageName)
                }
                prefs(context).edit().putStringSet(KEY_EXCLUDED, set).apply()
                set.sorted()
            }
        }

    suspend fun setAppBucket(
        context: Context,
        packageName: String,
        bucket: CoreFlowManager.AppRuleBucket,
    ): Result<CoreFlowManager.AppRules> = withContext(Dispatchers.IO) {
        runCatching {
            require(PACKAGE_REGEX.matches(packageName)) { "Invalid package name" }
            val p = prefs(context)
            val excluded = p.getStringSet(KEY_EXCLUDED, emptySet()).orEmpty().toMutableSet()
            val gaming = p.getStringSet(KEY_GAMING, emptySet()).orEmpty().toMutableSet()
            excluded.remove(packageName)
            gaming.remove(packageName)
            when (bucket) {
                CoreFlowManager.AppRuleBucket.EXCLUDED -> excluded.add(packageName)
                CoreFlowManager.AppRuleBucket.GAMING -> gaming.add(packageName)
                else -> Unit
            }
            p.edit()
                .putStringSet(KEY_EXCLUDED, excluded)
                .putStringSet(KEY_GAMING, gaming)
                .apply()
            CoreFlowManager.AppRules(
                gaming = gaming.sorted(),
                excluded = excluded.sorted(),
            )
        }
    }

    /**
     * Real ART speed-profile compilation for a specific app (safe, reversible, Android framework native).
     */
    suspend fun compileAppSpeedProfile(packageName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(PACKAGE_REGEX.matches(packageName)) { "Invalid package name" }
            val out = ShizukuBridge.exec("cmd package compile -m speed-profile -f '$packageName'")
            if (!out.success) {
                throw IllegalStateException(out.output.ifBlank { "ART compile failed (exit ${out.exitCode})" })
            }
            recordEpisode(
                domain = "shizuku",
                trigger = "ArtProfileOptimize",
                action = "Compiled ART speed-profile for $packageName",
                outcome = "verified",
                socTempC = prevBattTempC,
                renderPressure = 0f,
                capacityScale = 1f,
            )
            out.output.trim().ifBlank { "Success" }
        }
    }

    /**
     * Applies reversible background standby restraint for non-essential apps under UID 2000.
     */
    suspend fun trimBackgroundStandby(packageName: String, bucket: String = "frequent"): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(PACKAGE_REGEX.matches(packageName)) { "Invalid package name" }
                val safeBucket = if (bucket in setOf("active", "working_set", "frequent", "rare")) bucket else "frequent"
                val out = ShizukuBridge.exec("am set-standby-bucket '$packageName' $safeBucket")
                if (!out.success) {
                    throw IllegalStateException(out.output.ifBlank { "Standby bucket update failed" })
                }
            }
        }

    suspend fun restoreGameModeOverrides(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { rollbackGameModesInternal(context) }
    }

    suspend fun rollbackAll(context: Context): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            rollbackGameModesInternal(context)
            val p = prefs(context)
            if (p.getBoolean(KEY_FREEZER_MODIFIED, false)) {
                val orig = p.getString(KEY_FREEZER_BASELINE, null)
                val restore = if (orig.isNullOrBlank() || orig == "null") {
                    ShizukuBridge.exec("settings delete global cached_apps_freezer")
                } else {
                    ShizukuBridge.exec("settings put global cached_apps_freezer '$orig'")
                }
                if (!restore.success) {
                    throw IllegalStateException("cached_apps_freezer restore failed: ${restore.output}")
                }
                val readback = ShizukuBridge.exec("settings get global cached_apps_freezer")
                val expected = if (orig.isNullOrBlank() || orig == "null") "null" else orig
                if (!readback.success || readback.output.trim() != expected) {
                    throw IllegalStateException("cached_apps_freezer restore not verified; rollback marker retained")
                }
                p.edit().putBoolean(KEY_FREEZER_MODIFIED, false).apply()
            }
            recordEpisode(
                domain = "shizuku",
                trigger = "RollbackBaseline",
                action = "Restored all non-root Game Mode & Settings overrides to OEM defaults",
                outcome = "rolled_back",
                socTempC = prevBattTempC,
                renderPressure = 0f,
                capacityScale = 1f,
            )
        }
    }

    private fun gameModeBaselines(context: Context): MutableMap<String, String> {
        val raw = prefs(context).getStringSet(KEY_GAME_MODE_BASELINES, emptySet()).orEmpty()
        return raw.mapNotNull { entry ->
            val split = entry.split("=", limit = 2)
            if (split.size == 2 && PACKAGE_REGEX.matches(split[0]) &&
                split[1] in setOf("standard", "performance", "battery", "custom")) {
                split[0] to split[1]
            } else null
        }.toMap().toMutableMap()
    }

    private fun parseReportedGameMode(output: String): String? =
        Regex("current mode:\\s*(standard|performance|battery|custom)", RegexOption.IGNORE_CASE)
            .find(output)?.groupValues?.getOrNull(1)?.lowercase()

    private suspend fun captureGameModeBaseline(context: Context, packageName: String): String? {
        val existing = gameModeBaselines(context)[packageName]
        if (existing != null) return existing
        // A legacy modified marker without a stored baseline cannot be reconstructed safely.
        // Never mistake the already-mutated mode for the user's original preference.
        if (packageName in prefs(context).getStringSet(KEY_GAME_MODES_MODIFIED, emptySet()).orEmpty()) {
            return null
        }
        // list-modes reports the active user-selected mode. If the platform cannot report it,
        // do not mutate: guessing "standard" would overwrite an OEM/user preference on rollback.
        val query = ShizukuBridge.exec("cmd game list-modes '$packageName'")
        if (!query.success) return null
        val mode = parseReportedGameMode(query.output) ?: return null
        val baselines = gameModeBaselines(context)
        baselines[packageName] = mode
        prefs(context).edit().putStringSet(
            KEY_GAME_MODE_BASELINES,
            baselines.map { (pkg, value) -> "$pkg=$value" }.toSet(),
        ).apply()
        return mode
    }

    private suspend fun restoreGameModeBaseline(context: Context, packageName: String): Boolean {
        val baseline = gameModeBaselines(context)[packageName] ?: return false
        val result = ShizukuBridge.exec("cmd game mode $baseline '$packageName'")
        if (!result.success) return false
        val verify = ShizukuBridge.exec("cmd game list-modes '$packageName'")
        if (!verify.success || parseReportedGameMode(verify.output) != baseline) return false
        val p = prefs(context)
        val modified = p.getStringSet(KEY_GAME_MODES_MODIFIED, emptySet()).orEmpty() - packageName
        val baselines = gameModeBaselines(context).apply { remove(packageName) }
        p.edit()
            .putStringSet(KEY_GAME_MODES_MODIFIED, modified)
            .putStringSet(KEY_GAME_MODE_BASELINES, baselines.map { (pkg, value) -> "$pkg=$value" }.toSet())
            .apply()
        appliedGameModes.remove(packageName)
        return true
    }

    private suspend fun rollbackGameModesInternal(context: Context) {
        val p = prefs(context)
        val persisted = p.getStringSet(KEY_GAME_MODES_MODIFIED, emptySet()).orEmpty()
        val allPkgs = (persisted + appliedGameModes.keys).toSet()
        val failures = mutableListOf<String>()
        for (pkg in allPkgs) {
            if (!PACKAGE_REGEX.matches(pkg) || !restoreGameModeBaseline(context, pkg)) {
                failures.add("$pkg: baseline unavailable or restore failed")
            }
        }
        if (failures.isNotEmpty()) {
            throw IllegalStateException("Game Mode rollback incomplete; original mode metadata retained: ${failures.joinToString()}")
        }
    }

    suspend fun sampleStatus(context: Context): Result<CoreFlowManager.DaemonStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val provider = ShizukuBridge.detectProviderKind(context)
            cachedProviderLabel = provider.displayName

            if (cachedSocModel.isEmpty() || cachedKernelVersion.isEmpty()) {
                val idOut = ShizukuBridge.exec(
                    "echo SOC=$(getprop ro.soc.model 2>/dev/null); " +
                        "echo HW=$(getprop ro.hardware 2>/dev/null); " +
                        "echo KERN=$(uname -r 2>/dev/null)",
                )
                if (idOut.success) {
                    var soc = ""
                    var hw = ""
                    for (line in idOut.output.lineSequence()) {
                        when {
                            line.startsWith("SOC=") -> soc = line.removePrefix("SOC=").trim()
                            line.startsWith("HW=") -> hw = line.removePrefix("HW=").trim()
                            line.startsWith("KERN=") -> cachedKernelVersion = line.removePrefix("KERN=").trim()
                        }
                    }
                    cachedSocModel = soc.ifBlank { hw.ifBlank { Build.HARDWARE } }
                }
            }

            // Single batched lightweight shell call to minimize IPC/battery overhead.
            val batchCmd = buildString {
                append("echo '---BATT---'; dumpsys battery 2>/dev/null; ")
                append("echo \"sys_current_now: \$(cat /sys/class/power_supply/battery/current_now 2>/dev/null)\"; ")
                append("echo \"sys_voltage_now: \$(cat /sys/class/power_supply/battery/voltage_now 2>/dev/null)\"; ")
                append("echo '---THERM---'; dumpsys thermalservice 2>/dev/null | head -n 90; ")
                append("echo '---MEM---'; head -n 20 /proc/meminfo 2>/dev/null; ")
                append("echo '---STAT---'; head -n 1 /proc/stat 2>/dev/null; ")
                append("echo '---FG---'; dumpsys activity activities 2>/dev/null | grep -E 'mResumedActivity|topResumedActivity' | head -n 2; ")
                append("echo '---DISP---'; dumpsys display 2>/dev/null | grep -m 1 -E 'renderFrameRate|refreshRate|mRefreshRate|DisplayModeRecord' | head -n 2; ")
                append("echo '---CPU---'; for p in /sys/devices/system/cpu/cpufreq/policy*; do ")
                append("[ -d \"\$p\" ] || continue; ")
                append("echo \"POL:\${p##*/}:\$(cat \$p/scaling_governor 2>/dev/null):\$(cat \$p/scaling_cur_freq 2>/dev/null):\$(cat \$p/cpuinfo_min_freq 2>/dev/null):\$(cat \$p/cpuinfo_max_freq 2>/dev/null)\"; ")
                append("done")
            }

            val res = ShizukuBridge.exec(batchCmd)
            if (!res.success) {
                throw IllegalStateException("Shizuku/AxManager telemetry command failed (exit ${res.exitCode}): ${res.output}")
            }

            val sections = splitSections(res.output)
            val nowMs = System.currentTimeMillis()
            val battery = parseBattery(context, sections["BATT"].orEmpty(), nowMs)
            val (thermalStatus, zones, socTempC) = parseThermal(sections["THERM"].orEmpty(), battery.temperatureCelsius)
            val memory = parseMemInfo(sections["MEM"].orEmpty())
            val cpuUtil = parseCpuUtil(sections["STAT"].orEmpty())
            val fgPkg = parseForegroundPackage(sections["FG"].orEmpty())
            // Retry persisted Game Mode rollbacks while the package is no longer foregrounded.
            val pendingGameModes = prefs(context).getStringSet(KEY_GAME_MODES_MODIFIED, emptySet()).orEmpty()
            for (pendingPkg in pendingGameModes) {
                if (pendingPkg != fgPkg) restoreGameModeBaseline(context, pendingPkg)
            }
            val refreshHz = parseRefreshHz(sections["DISP"].orEmpty())
            val clusters = parseCpuClusters(sections["CPU"].orEmpty())

            // Compute chassis temperature velocity (°C/min)
            val refBattC = battery.temperatureCelsius
            var instantThermalVelocityCpm = 0f
            if (refBattC != null && refBattC > 0f) {
                val prevC = prevBattTempC
                if (prevC != null && prevBattTempMs > 0L && nowMs > prevBattTempMs) {
                    val dtMin = ((nowMs - prevBattTempMs).toDouble() / 60_000.0).coerceAtLeast(0.05)
                    val instantVel = ((refBattC - prevC) / dtMin).toFloat().coerceIn(-6f, 6f)
                    instantThermalVelocityCpm = instantVel
                    lastThermalVelocityCpm = lastThermalVelocityCpm * 0.7f + instantVel * 0.3f
                }
                prevBattTempC = refBattC
                prevBattTempMs = nowMs
            }

            val effectiveSocC = if (socTempC > 0f) socTempC else (refBattC ?: -1f)
            if (effectiveSocC > 0f) {
                tempSampleCount++
                tempSumC += effectiveSocC.toDouble()
                if (effectiveSocC > peakSocC) peakSocC = effectiveSocC
            }

            val lowBatteryEco = battery.voltageSagActive ||
                (!battery.charging && (battery.capacityPct ?: 100) in 1..20) ||
                (battery.degradedCellShield && !battery.charging && (battery.capacityPct ?: 100) in 1..30)
            val thermalGuard = thermalStatus >= 3 || (refBattC != null && refBattC >= 42.0f)
            val thermalEmergency = thermalStatus >= 4 || (refBattC != null && refBattC >= 52.0f)
            if (thermalGuard && !prevThermalGuard) {
                thermalGuardEvents++
                recordEpisode(
                    domain = "thermal",
                    trigger = "ThermalGuard",
                    action = "Android Thermal HAL severity $thermalStatus; stepping back non-root boost",
                    outcome = "verified",
                    socTempC = effectiveSocC.takeIf { it > 0f },
                    renderPressure = (cpuUtil / 100f).coerceIn(0f, 1f),
                    capacityScale = 0.70f,
                )
            }
            prevThermalGuard = thermalGuard

            if (battery.degradedCellShield != prevCellShieldActive) {
                recordEpisode(
                    domain = "power",
                    trigger = if (battery.degradedCellShield) "DegradedCellShieldEngaged" else "DegradedCellShieldReleased",
                    action = if (battery.degradedCellShield) {
                        "Brain 7 non-root shield active (${battery.cellHealthGrade}: ${battery.cellHealthReason}); locking Game Mode to battery & capping boost"
                    } else {
                        "Brain 7 non-root shield cleared (${battery.cellHealthGrade})"
                    },
                    outcome = "verified",
                    socTempC = effectiveSocC.takeIf { it > 0f },
                    renderPressure = (cpuUtil / 100f).coerceIn(0f, 1f),
                    capacityScale = if (battery.voltageSagActive) 0.70f else 0.78f,
                )
                prevCellShieldActive = battery.degradedCellShield
            }

            // Frame pacing sample via dumpsys gfxinfo for active user app (optional, best-effort)
            var measuredFps = 0f
            var jankRatio: Float? = null
            var p99Ms: Float? = null
            if (fgPkg.isNotBlank() && !fgPkg.contains("launcher") && fgPkg != BuildConfig.APPLICATION_ID) {
                val gfx = ShizukuBridge.exec(
                    "dumpsys gfxinfo '$fgPkg' 2>/dev/null | grep -E 'Total frames rendered|Janky frames|99th percentile' | head -n 4; " +
                        "echo ---FRAMESTATS---; dumpsys gfxinfo '$fgPkg' framestats 2>/dev/null | awk '/^Flags,/ { header=$0; found=1; next } found { lines[++n]=$0; if (n>219) { for (i=1; i<220; i++) lines[i]=lines[i+1]; n=219 } } END { if (found) { print header; for (i=1; i<=n; i++) print lines[i] } }'",
                )
                if (gfx.success) {
                    val parsedGfx = parseGfxInfo(gfx.output)
                    measuredFps = parsedGfx.first
                    jankRatio = parsedGfx.second
                    p99Ms = parsedGfx.third
                }
            }

            val paused = isPaused(context)
            val excludedApps = getExcludedApps(context)
            val gamingApps = getGamingApps(context)
            val isExcluded = fgPkg in excludedApps
            val isGame = fgPkg.isNotBlank() && !isExcluded && (
                fgPkg in gamingApps || KNOWN_GAME_HINTS.any { fgPkg.lowercase().contains(it) }
                )

            val capacityScale = when {
                thermalEmergency -> 0.40f
                thermalGuard || battery.voltageSagActive -> 0.70f
                battery.degradedCellShield && !battery.charging -> 0.78f
                lowBatteryEco -> 0.80f
                refBattC != null && refBattC >= 40.5f -> 0.84f
                refBattC != null && refBattC >= 38.5f -> 0.91f
                else -> 1.0f
            }

            val mode = when {
                isExcluded -> "EXCLUDED"
                isGame -> "GAMING"
                cpuUtil >= 25f -> "INTERACTIVE"
                else -> "EFFICIENCY"
            }

            val autonomousRegime = when {
                paused -> "paused_oem"
                thermalEmergency -> "thermal_emergency"
                thermalGuard -> "thermal_guard"
                isExcluded -> "excluded_oem"
                battery.voltageSagActive || lowBatteryEco -> "low_battery_eco"
                isGame -> "gaming_3d"
                capacityScale < 0.88f -> "thermal_pacing"
                mode == "INTERACTIVE" -> "interactive_scroll"
                else -> "idle_cool"
            }

            // Restore the previous foreground game's exact user-selected mode before switching apps.
            if (lastGameModeForegroundPackage.isNotBlank() && lastGameModeForegroundPackage != fgPkg) {
                restoreGameModeBaseline(context, lastGameModeForegroundPackage)
            }
            lastGameModeForegroundPackage = if (isGame) fgPkg else ""

            // Reversible UID 2000 actuation: thermal-aware Android 13+ Game Mode (`cmd game`).
            // Baseline capture is mandatory; unsupported query ABIs fail closed without mutation.
            if (!paused && isGame && Build.VERSION.SDK_INT >= 33) {
                val baselineMode = captureGameModeBaseline(context, fgPkg)
                val desiredGameMode = when {
                    thermalGuard || thermalEmergency || lowBatteryEco || battery.degradedCellShield ||
                        (refBattC != null && refBattC >= 40.5f) -> "battery"
                    refBattC == null || refBattC < 38.5f -> "performance"
                    else -> "standard"
                }
                if (baselineMode != null && appliedGameModes[fgPkg] != desiredGameMode) {
                    // Journal intent before actuation: even a command that times out after writing
                    // remains recoverable across process death or provider disconnection.
                    val p = prefs(context)
                    val persisted = p.getStringSet(KEY_GAME_MODES_MODIFIED, emptySet()).orEmpty().toMutableSet()
                    persisted.add(fgPkg)
                    p.edit().putStringSet(KEY_GAME_MODES_MODIFIED, persisted).apply()

                    val gmRes = ShizukuBridge.exec("cmd game mode $desiredGameMode '$fgPkg'")
                    val gmVerify = if (gmRes.success) {
                        ShizukuBridge.exec("cmd game list-modes '$fgPkg'")
                    } else {
                        ShizukuBridge.ShellOutput(false, gmRes.exitCode, gmRes.output, gmRes.uid)
                    }
                    if (gmRes.success && gmVerify.success && parseReportedGameMode(gmVerify.output) == desiredGameMode) {
                        appliedGameModes[fgPkg] = desiredGameMode
                        recordEpisode(
                            domain = "shizuku",
                            trigger = "GameModeAdaptive",
                            action = "cmd game mode $desiredGameMode -> $fgPkg (batt=${refBattC?.let { "%.1f°C".format(it) } ?: "N/A"})",
                            outcome = "verified",
                            socTempC = effectiveSocC.takeIf { it > 0f },
                            renderPressure = (cpuUtil / 100f).coerceIn(0f, 1f),
                            capacityScale = capacityScale,
                        )
                    } else {
                        // A failed or unverifiable write is rolled back immediately when possible.
                        restoreGameModeBaseline(context, fgPkg)
                    }
                }
            }

            // Observe App DNA v3 in memory (natural FPS & thermal sensitivity)
            if (fgPkg.isBlank() || fgPkg.contains("launcher") || fgPkg == BuildConfig.APPLICATION_ID) {
                lastDnaForegroundPackage = ""
            }
            if (fgPkg.isNotBlank() && !fgPkg.contains("launcher") && fgPkg != BuildConfig.APPLICATION_ID) {
                synchronized(lock) {
                    val dna = appDnaMap.getOrPut(fgPkg) { MutableAppDna() }
                    if (fgPkg != lastDnaForegroundPackage) {
                        dna.launches = (dna.launches + 1).coerceAtMost(100_000)
                        lastDnaForegroundPackage = fgPkg
                    }
                    dna.samples++
                    if (measuredFps >= 15f) {
                        dna.fpsSum += measuredFps
                        dna.fpsCount++
                    }
                    // Cooling is not a zero-heating observation for positive thermal sensitivity.
                    if (instantThermalVelocityCpm > 0.01f) {
                        dna.heatVelocitySum += instantThermalVelocityCpm
                        dna.heatCount++
                    }
                }
            }

            val renderPressure = (cpuUtil / 100f).coerceIn(0f, 1f)
            val thermalPressure = when {
                thermalEmergency -> 105f
                thermalGuard -> 88f
                refBattC != null && refBattC > 30f -> ((refBattC - 30f) / 14f * 85f).coerceIn(0f, 100f)
                else -> (thermalStatus * 22f).coerceIn(0f, 100f)
            }

            val historySnapshot: List<CoreFlowManager.HistorySample>
            val episodesSnapshot: List<CoreFlowManager.DecisionEpisode>
            val dnaSnapshot: Map<String, CoreFlowManager.AppDnaSummary>
            synchronized(lock) {
                if (historyBuf.size >= 60) historyBuf.removeFirst()
                historyBuf.addLast(
                    CoreFlowManager.HistorySample(
                        tsMs = nowMs,
                        temp = effectiveSocC.takeIf { it > 0f },
                        pressure = thermalPressure,
                        cpu = cpuUtil,
                        scale = capacityScale,
                        mode = mode,
                    ),
                )
                historySnapshot = historyBuf.toList()
                episodesSnapshot = episodeBuf.toList().reversed()
                dnaSnapshot = appDnaMap.mapValues { (pkg, d) ->
                    val avgFps = if (d.fpsCount > 0) (d.fpsSum / d.fpsCount).roundToInt() else 0
                    val avgHeat = if (d.heatCount > 0) (d.heatVelocitySum / d.heatCount).toFloat() else 0f
                    CoreFlowManager.AppDnaSummary(
                        packageName = pkg,
                        uclampBias = 1.0f,
                        efficiencyWeight = if (avgHeat > 0.4f) 1.15f else 1.0f,
                        samples = d.samples,
                        launches = d.launches,
                        naturalFpsCap = avgFps,
                        thermalSensitivityCpm = avgHeat,
                    )
                }
            }

            val memHealthPct = (100 - (memory.ramUsedFraction * 65f).roundToInt()).coerceIn(25, 100)
            val frameBudgetMs = if (refreshHz > 0) 1000f / refreshHz.toFloat() else 16.67f

            CoreFlowManager.DaemonStatus(
                version = BuildConfig.VERSION_NAME,
                isRunning = true,
                pid = 0, // Companion bridge has no daemon PID; never substitute its UID as a PID.
                profile = CoreFlowManager.Profile.BALANCED,
                effectiveProfile = if (thermalGuard) CoreFlowManager.Profile.THERMAL_GUARD else CoreFlowManager.Profile.BALANCED,
                mode = mode,
                autonomousRegime = autonomousRegime,
                lowBatteryEco = lowBatteryEco,
                inspectionMode = paused,
                foregroundPackage = fgPkg,
                uclampMin = 0,
                uclampMax = 1024,
                uclampSupported = false,
                boostedTids = 0,
                storageBurstActive = false,
                readAheadKb = 0,
                prereadBytes = 0L,
                managedEnvelopeNodes = appliedGameModes.size,
                contendedPaths = emptyList(),
                socTempCelsius = effectiveSocC,
                batteryTempCelsius = refBattC ?: -1f,
                capacityScale = capacityScale,
                cpuUtilPct = cpuUtil,
                renderPressure = renderPressure,
                gpuBusyPct = null,
                cpuPsi = null,
                memPsi = null,
                ioPsi = null,
                aiPredicted10s = thermalPressure,
                aiConfidence = 0f,
                aiWorkloadClass = if (isGame) "gpu_heavy" else if (cpuUtil >= 30f) "interactive" else "balanced",
                aiBackend = "shizuku-uid2000",
                baselineNodesSnapshotted = appliedGameModes.size,
                recoveryPending = prefs(context).getStringSet(KEY_GAME_MODES_MODIFIED, emptySet()).orEmpty().isNotEmpty(),
                thermalSource = "android_thermalservice ($cachedProviderLabel)",
                thermalVelocityCpm = lastThermalVelocityCpm,
                thermalGuardActive = thermalGuard,
                hyperFluid = CoreFlowManager.HyperFluidStats(
                    memoryHealthPct = memHealthPct,
                    framePacingAvailable = measuredFps > 0f,
                    framePacingVerified = measuredFps > 0f,
                    framePacingSource = if (measuredFps > 0f) "dumpsys_gfxinfo" else "unavailable",
                    measuredFps = measuredFps,
                    jankRatio = jankRatio,
                    frameBudgetMs = frameBudgetMs,
                    p99FrameTimeMs = p99Ms,
                    p99DeadlineUtil = p99Ms?.let { (it / frameBudgetMs).coerceIn(0f, 3f) },
                    p99Available = p99Ms != null,
                    appDnaLearned = dnaSnapshot.size,
                ),
                batteryPower = battery,
                hardware = CoreFlowManager.HardwareInfo(
                    socModel = cachedSocModel.ifBlank { Build.HARDWARE },
                    kernelVersion = cachedKernelVersion,
                    storageType = "UFS",
                    gpuModel = "ADB Shell Read-Only",
                    refreshHz = refreshHz,
                    cpuClusters = clusters.size,
                    mglruAvailable = false,
                    cgroupV2Available = false,
                ),
                memory = memory,
                cpuClusters = clusters,
                thermalZones = zones,
                episodes = episodesSnapshot,
                history = historySnapshot,
                session = CoreFlowManager.SessionMetrics(
                    uptimeSec = ((nowMs - startedMs) / 1000L).coerceAtLeast(0L),
                    launchBursts = 0L,
                    thermalGuardEvents = thermalGuardEvents,
                    avgSocTempCelsius = if (tempSampleCount > 0L) (tempSumC / tempSampleCount).toFloat() else -1f,
                    peakSocTempCelsius = peakSocC,
                    avgCapacityScale = capacityScale,
                ),
                apps = CoreFlowManager.AppRules(
                    gaming = gamingApps,
                    excluded = excludedApps,
                ),
                appDnaEntries = dnaSnapshot,
                daemonIntelligence = CoreFlowManager.DaemonIntelligence(
                    awakeCadenceHz = 0.5f,
                    sensorHealth = if (zones.isNotEmpty() || battery.available) "healthy" else "degraded_thermal",
                ),
                systemLearning = CoreFlowManager.SystemLearningStatus(
                    active = false,
                    phase = "active_self_evaluating",
                    trigger = "shizuku_non_root",
                    currentVersion = BuildConfig.VERSION_NAME,
                    overallProgressPct = 100,
                    completedSteps = 6,
                    totalSteps = 6,
                    selfEvaluation = CoreFlowManager.SystemSelfEvaluation(
                        enabled = true,
                        evalCount = 1,
                        healthScore = memHealthPct,
                        driftDetected = thermalGuard,
                        thermalDriftDetected = thermalGuard,
                        summary = "$cachedProviderLabel UID 2000 active · Game Mode & ART hygiene ready (kernel sysfs requires Root)",
                    ),
                ),
                privilegeMode = CoreFlowManager.PrivilegeMode.SHIZUKU_AXMANAGER,
                privilegeProviderLabel = cachedProviderLabel,
            )
        }
    }

    suspend fun exportDiagJson(context: Context): Result<String> = withContext(Dispatchers.IO) {
        sampleStatus(context).map { st ->
            JSONObject().apply {
                put("reportFormat", "coreflow-diag-v6-shizuku")
                put("version", BuildConfig.VERSION_NAME)
                put("privilegeMode", st.privilegeMode.name)
                put("provider", st.privilegeProviderLabel)
                put("uid", ShizukuBridge.connectedUid())
                put("socModel", st.hardware.socModel)
                put("kernelVersion", st.hardware.kernelVersion)
                put("refreshHz", st.hardware.refreshHz)
                put("socTempC", st.socTempCelsius)
                put("batteryTempC", st.batteryTempCelsius)
                put("batteryPct", st.batteryPower.capacityPct ?: -1)
                put("charging", st.batteryPower.charging)
                put("voltageMv", st.batteryPower.voltageMv)
                put("currentMa", st.batteryPower.currentMa)
                put("powerMw", st.batteryPower.powerMw)
                put("cpuUtilPct", st.cpuUtilPct)
                put("thermalZonesCount", st.thermalZones.size)
                put("autonomousRegime", st.autonomousRegime)
                put("appliedGameModes", JSONObject().apply {
                    for ((k, v) in appliedGameModes.toMap()) put(k, v)
                })
                put("episodes", JSONArray().apply {
                    st.episodes.take(12).forEach { ep ->
                        put(JSONObject().apply {
                            put("trigger", ep.trigger)
                            put("action", ep.action)
                            put("outcome", ep.outcome)
                        })
                    }
                })
            }.toString(2)
        }
    }

    private fun splitSections(raw: String): Map<String, String> {
        val map = HashMap<String, StringBuilder>()
        var current = "HEAD"
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("---") && trimmed.endsWith("---") && trimmed.length > 6) {
                current = trimmed.removePrefix("---").removeSuffix("---")
                map.putIfAbsent(current, StringBuilder())
            } else {
                map.getOrPut(current) { StringBuilder() }.append(line).append('\n')
            }
        }
        return map.mapValues { it.value.toString() }
    }

    private fun parseBattery(context: Context, raw: String, nowMs: Long): CoreFlowManager.BatteryPower {
        var level: Int? = null
        var tempDeciC: Int? = null
        var voltageMv = 0f
        var currentUa = 0f
        var statusCode = 1
        var healthCode = 1
        var plugged = 0
        var sysCurrentRaw: Float? = null
        var sysVoltageRaw: Float? = null
        var batteryTechnology = "Unknown"
        for (line in raw.lineSequence()) {
            val t = line.trim()
            when {
                t.startsWith("level:") -> level = t.substringAfter(':').trim().toIntOrNull()
                t.startsWith("temperature:") -> tempDeciC = t.substringAfter(':').trim().toIntOrNull()
                t.startsWith("voltage:") -> voltageMv = t.substringAfter(':').trim().toFloatOrNull() ?: 0f
                t.startsWith("current now:") -> currentUa = t.substringAfter(':').trim().toFloatOrNull() ?: 0f
                t.startsWith("sys_current_now:") -> sysCurrentRaw = t.substringAfter(':').trim().toFloatOrNull()
                t.startsWith("sys_voltage_now:") -> sysVoltageRaw = t.substringAfter(':').trim().toFloatOrNull()
                t.startsWith("status:") -> statusCode = t.substringAfter(':').trim().toIntOrNull() ?: 1
                t.startsWith("health:") -> healthCode = t.substringAfter(':').trim().toIntOrNull() ?: 1
                t.startsWith("technology:") -> {
                    val tech = t.substringAfter(':').trim()
                    if (tech.isNotEmpty()) batteryTechnology = tech
                }
                t.startsWith("AC powered: true") || t.startsWith("USB powered: true") || t.startsWith("Wireless powered: true") ->
                    plugged = 1
            }
        }
        val charging = statusCode == 2 || plugged == 1
        val fuelGaugeUsesMicroUnits = sysVoltageRaw != null && sysVoltageRaw > 20_000f
        if (voltageMv <= 0f && sysVoltageRaw != null && sysVoltageRaw > 0f) {
            voltageMv = if (fuelGaugeUsesMicroUnits) sysVoltageRaw / 1000f else sysVoltageRaw
        }
        if (voltageMv <= 0f || healthCode == 1 || batteryTechnology == "Unknown") {
            val stickyIntent = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            if (voltageMv <= 0f && stickyIntent != null) {
                val stickyVoltage = stickyIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
                if (stickyVoltage > 0) {
                    voltageMv = if (stickyVoltage > 20_000) stickyVoltage / 1000f else stickyVoltage.toFloat()
                }
            }
            if (healthCode == 1 && stickyIntent != null) {
                healthCode = stickyIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, 1)
            }
            if (batteryTechnology == "Unknown" && stickyIntent != null) {
                val stickyTech = stickyIntent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.trim().orEmpty()
                if (stickyTech.isNotEmpty()) batteryTechnology = stickyTech
            }
        }
        var currentMa = when {
            abs(currentUa) > 0f ->
                if (fuelGaugeUsesMicroUnits || abs(currentUa) > 20_000f) abs(currentUa) / 1000f else abs(currentUa)
            sysCurrentRaw != null && abs(sysCurrentRaw) > 0f ->
                if (fuelGaugeUsesMicroUnits || abs(sysCurrentRaw) > 20_000f) abs(sysCurrentRaw) / 1000f else abs(sysCurrentRaw)
            else -> 0f
        }
        // Android 15+ SELinux denies UID 2000 (shell) direct reads of /sys/class/power_supply/battery/current_now,
        // while dumpsys battery omits current_now on AOSP/MediaTek. Android's public BatteryManager SDK talks
        // directly to the IHealth AIDL HAL inside the app process with zero SELinux restriction.
        if (currentMa <= 0f) {
            val bm = runCatching {
                context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            }.getOrNull()
            if (bm != null) {
                val nowProp = runCatching {
                    bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                }.getOrDefault(Int.MIN_VALUE)
                val avgProp = runCatching {
                    bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
                }.getOrDefault(Int.MIN_VALUE)
                val validNow = nowProp != Int.MIN_VALUE && nowProp != 0
                val validAvg = avgProp != Int.MIN_VALUE && avgProp != 0
                val chosen = when {
                    validNow -> nowProp
                    validAvg -> avgProp
                    else -> 0
                }
                if (chosen != 0) {
                    val absVal = abs(chosen.toFloat())
                    currentMa = if (absVal > 10_000f) absVal / 1000f else absVal
                }
            }
        }
        val powerMw = if (voltageMv > 0f && currentMa > 0f) (voltageMv * currentMa) / 1000f else 0f
        val statusLabel = when (statusCode) {
            2 -> "Charging"
            3 -> "Discharging"
            4 -> "Not Charging"
            5 -> "Full"
            else -> if (charging) "Charging" else "Discharging"
        }
        val kernelHealth = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Unspec failure"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Unknown"
        }

        // Brain 7 Non-Root Degraded-Cell Guardian physics (mirrors native C++ evaluate_cell_health_step)
        var voltageSagActive: Boolean
        var socCliffDetected: Boolean
        var rintValidMohm: Float? = null
        synchronized(lock) {
            // 1. Dynamic online internal resistance: R_int = |dV| / |dI|
            val signedCurrentMa = if (currentMa > 0f) (if (charging) currentMa else -currentMa) else 0f
            if (voltageMv in 2500f..5000f && abs(signedCurrentMa) > 10f) {
                if (cellPrevVoltageMv in 2500f..5000f && abs(cellPrevCurrentMa) > 10f) {
                    val dV = abs(voltageMv - cellPrevVoltageMv)
                    val dI = abs(signedCurrentMa - cellPrevCurrentMa)
                    if (dI >= 250f && dV >= 15f) {
                        val rSample = (dV / dI) * 1000f
                        if (rSample in 20f..1500f) {
                            cellRintMohmEma = if (cellRintSamples == 0) rSample else (cellRintMohmEma * 0.75f + rSample * 0.25f)
                            cellRintSamples++
                        }
                    }
                }
                cellPrevVoltageMv = voltageMv
                cellPrevCurrentMa = signedCurrentMa
            }
            if (cellRintSamples >= 3 && cellRintMohmEma > 0f) {
                rintValidMohm = cellRintMohmEma
            }

            // 2. Real-time UVLO voltage sag (< 3550 mV at >= 20% SOC discharging; release >= 3720 mV or charging)
            val soc = level
            if (!charging && soc != null && soc >= 20 && voltageMv in 2500f..3549.9f) {
                cellVoltageSagActive = true
                cellVoltageSagLatchUntilMs = maxOf(cellVoltageSagLatchUntilMs, nowMs + 1_800_000L)
            } else if (charging || voltageMv >= 3720f || (soc != null && soc < 15)) {
                cellVoltageSagActive = false
            }

            // 3. SOC cliff (rapid discharging drop) or vertical plug-in rebound (>= +15% in <= 2 min)
            if (soc != null && soc in 0..100) {
                val prevSoc = cellPrevSocPct
                val prevChg = cellPrevCharging
                var cliffTriggered = false
                if (prevSoc != null && cellPrevSocMs > 0L && nowMs > cellPrevSocMs) {
                    val dtMs = nowMs - cellPrevSocMs
                    val dropPct = prevSoc - soc
                    val jumpPct = soc - prevSoc
                    val dischargingDrop = (prevChg == false && !charging) && (
                        (dropPct >= 10 && dtMs <= 300_000L) ||
                            (dropPct >= 6 && dtMs <= 60_000L)
                        )
                    val plugInRebound = charging && jumpPct >= 15 && dtMs <= 120_000L
                    if (dischargingDrop || plugInRebound) {
                        cellSocCliffLatchUntilMs = maxOf(cellSocCliffLatchUntilMs, nowMs + 1_800_000L)
                        cliffTriggered = true
                    }
                }
                // Keep a rolling 5-minute window anchor during continuous discharge so gradual
                // rapid drops (e.g. 1% every 15s) accumulate and trigger; reset on charging state
                // change, upward rebound while discharging, window expiry, or after trigger.
                val resetAnchor = prevSoc == null ||
                    cliffTriggered ||
                    prevChg != charging ||
                    (nowMs - cellPrevSocMs) >= 300_000L ||
                    (!charging && soc > prevSoc)
                if (resetAnchor) {
                    cellPrevSocPct = soc
                    cellPrevSocMs = nowMs
                    cellPrevCharging = charging
                }
            }

            voltageSagActive = cellVoltageSagActive
            socCliffDetected = nowMs < cellSocCliffLatchUntilMs
        }

        val recentSag = nowMs < cellVoltageSagLatchUntilMs
        val kernelBad = healthCode == BatteryManager.BATTERY_HEALTH_DEAD ||
            healthCode == BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE ||
            healthCode == BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE
        val rintCritical = (rintValidMohm ?: 0f) >= 350f
        val rintDegraded = (rintValidMohm ?: 0f) >= 250f
        val rintAging = (rintValidMohm ?: 0f) >= 180f

        val reasons = ArrayList<String>(4)
        if (voltageSagActive || recentSag) reasons.add("voltage_sag")
        if (socCliffDetected) reasons.add("soc_cliff")
        if (rintDegraded) reasons.add("high_rint") else if (rintAging) reasons.add("elevated_rint")
        if (kernelBad) reasons.add("kernel_${kernelHealth.lowercase().replace(' ', '_')}")

        val grade = when {
            kernelBad || voltageSagActive || (socCliffDetected && (recentSag || rintCritical)) || rintCritical -> "critical"
            recentSag || socCliffDetected || rintDegraded -> "degraded"
            rintAging -> "aging"
            else -> "healthy"
        }
        val degradedShield = grade == "degraded" || grade == "critical"

        return CoreFlowManager.BatteryPower(
            available = level != null || tempDeciC != null,
            charging = charging,
            fastCharging = charging && powerMw >= 15_000f,
            temperatureCelsius = tempDeciC?.let { it / 10f },
            currentMa = currentMa,
            voltageMv = voltageMv,
            powerMw = powerMw,
            capacityPct = level,
            bypassSupported = false,
            bypassReason = "root_required",
            bypassMode = "unsupported",
            bypassHardwareVerified = false,
            status = statusLabel,
            kernelHealth = kernelHealth,
            internalResistanceMohm = rintValidMohm,
            voltageSagActive = voltageSagActive,
            socCliffDetected = socCliffDetected,
            degradedCellShield = degradedShield,
            cellHealthGrade = grade,
            cellHealthReason = if (reasons.isEmpty()) "none" else reasons.joinToString("+"),
            batteryTechnology = batteryTechnology,
            batteryAuthentic = "unknown",
            batteryModel = "",
        )
    }

    private fun parseThermal(raw: String, battFallbackC: Float?): Triple<Int, List<CoreFlowManager.ThermalZone>, Float> {
        var severity = 0
        val zones = ArrayList<CoreFlowManager.ThermalZone>()
        var hottestCompute = -1f
        val tempRegex = Regex("""Temperature\{mValue=([0-9.\-]+),\s*mType=(\d+),\s*mName=([^,]+),\s*mStatus=(\d+)\}""")
        for (line in raw.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("Thermal Status:")) {
                severity = t.substringAfter(':').trim().toIntOrNull() ?: severity
            }
            val m = tempRegex.find(t) ?: continue
            val value = m.groupValues[1].toFloatOrNull() ?: continue
            if (!value.isFinite() || value <= 0f || value > 120f) continue
            val typeId = m.groupValues[2].toIntOrNull() ?: 0
            val name = m.groupValues[3].trim()
            val category = when (typeId) {
                0, 1 -> "compute"
                2 -> "battery"
                3 -> "skin"
                else -> "board"
            }
            if (category == "compute" && value > hottestCompute) {
                hottestCompute = value
            }
            if (zones.size < 10) {
                zones.add(CoreFlowManager.ThermalZone("hal_${zones.size}", name, category, value))
            }
        }
        if (zones.isEmpty() && battFallbackC != null && battFallbackC > 0f) {
            zones.add(CoreFlowManager.ThermalZone("battery", "battery", "battery", battFallbackC))
        }
        return Triple(severity, zones, hottestCompute)
    }

    private fun parseMemInfo(raw: String): CoreFlowManager.MemoryInfo {
        var totalKb = 0L
        var availKb = 0L
        var swapTotalKb = 0L
        var swapFreeKb = 0L
        for (line in raw.lineSequence()) {
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 2) continue
            val v = parts[1].toLongOrNull() ?: continue
            when (parts[0]) {
                "MemTotal:" -> totalKb = v
                "MemAvailable:" -> availKb = v
                "SwapTotal:" -> swapTotalKb = v
                "SwapFree:" -> swapFreeKb = v
            }
        }
        return CoreFlowManager.MemoryInfo(
            totalBytes = totalKb * 1024L,
            availableBytes = availKb * 1024L,
            swapTotalBytes = swapTotalKb * 1024L,
            swapFreeBytes = swapFreeKb * 1024L,
        )
    }

    private fun parseCpuUtil(raw: String): Float {
        val parts = raw.trim().split(Regex("\\s+"))
        if (parts.size < 8 || parts[0] != "cpu") return 0f
        val user = parts[1].toLongOrNull() ?: 0L
        val nice = parts[2].toLongOrNull() ?: 0L
        val sys = parts[3].toLongOrNull() ?: 0L
        val idle = parts[4].toLongOrNull() ?: 0L
        val iowait = parts[5].toLongOrNull() ?: 0L
        val irq = parts[6].toLongOrNull() ?: 0L
        val softirq = parts[7].toLongOrNull() ?: 0L
        val total = user + nice + sys + idle + iowait + irq + softirq
        val idleAll = idle + iowait
        val util = if (prevCpuTotal > 0L && total > prevCpuTotal) {
            val dTotal = (total - prevCpuTotal).toFloat()
            val dIdle = (idleAll - prevCpuIdle).coerceAtLeast(0L).toFloat()
            (((dTotal - dIdle) / dTotal) * 100f).coerceIn(0f, 100f)
        } else {
            0f
        }
        prevCpuTotal = total
        prevCpuIdle = idleAll
        return util
    }

    private fun parseForegroundPackage(raw: String): String {
        val pkgRegex = Regex("""([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)/""")
        return pkgRegex.find(raw)?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun parseRefreshHz(raw: String): Int {
        val hzRegex = Regex("""(?:renderFrameRate|refreshRate|mRefreshRate|fps)[=:\s]+([0-9]{2,3}(?:\.[0-9]+)?)""")
        val v = hzRegex.find(raw)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.roundToInt()
        return if (v != null && v in 30..240) v else 60
    }

    private fun parseCpuClusters(raw: String): List<CoreFlowManager.CpuCluster> {
        val list = ArrayList<CoreFlowManager.CpuCluster>()
        for (line in raw.lineSequence()) {
            if (!line.startsWith("POL:")) continue
            val parts = line.split(':')
            if (parts.size < 6) continue
            val cur = parts[3].trim().toLongOrNull() ?: 0L
            val min = parts[4].trim().toLongOrNull() ?: 0L
            val max = parts[5].trim().toLongOrNull() ?: 0L
            if (max <= 0L) continue
            val role = when (list.size) {
                0 -> "little"
                1 -> "mid"
                else -> "big"
            }
            list.add(
                CoreFlowManager.CpuCluster(
                    role = role,
                    governor = parts[2].trim().ifBlank { "schedutil" },
                    curKhz = cur,
                    minKhz = min,
                    maxKhz = max,
                    capacity = when (role) {
                        "little" -> 384L
                        "mid" -> 768L
                        else -> 1024L
                    },
                    availableGovernors = emptyList(),
                ),
            )
        }
        return list
    }

    private fun parseGfxInfo(raw: String): Triple<Float, Float?, Float?> {
        var total = 0L
        var janky = 0L
        var p99: Float? = null
        var completedColumn = -1
        val completionTimes = ArrayList<Long>(180)
        var inFrameStats = false
        for (line in raw.lineSequence()) {
            val t = line.trim()
            when {
                t.startsWith("Total frames rendered:") ->
                    total = t.substringAfter(':').trim().toLongOrNull() ?: 0L
                t.startsWith("Janky frames:") ->
                    janky = t.substringAfter(':').trim().substringBefore(' ').toLongOrNull() ?: 0L
                t.startsWith("99th percentile:") ->
                    p99 = t.substringAfter(':').trim().removeSuffix("ms").trim().toFloatOrNull()
                t.startsWith("Flags,") -> {
                    completedColumn = t.split(',').indexOf("FrameCompleted")
                    inFrameStats = completedColumn >= 0
                }
                inFrameStats && t.isNotEmpty() && !t.startsWith("---") -> {
                    val columns = t.split(',')
                    if (completedColumn in columns.indices) {
                        columns[completedColumn].trim().toLongOrNull()
                            ?.takeIf { it > 0L }?.let(completionTimes::add)
                    }
                }
            }
        }
        val ratio = if (total >= 15L) (janky.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
        // FPS comes from actual frame completion timestamps, never from panel refresh rate.
        val measuredFps = if (completionTimes.size >= 15) {
            val spanNs = completionTimes.last() - completionTimes.first()
            if (spanNs > 0L) ((completionTimes.size - 1) * 1_000_000_000.0 / spanNs).toFloat() else 0f
        } else 0f
        return Triple(measuredFps.takeIf { it in 1f..240f } ?: 0f, ratio, p99)
    }
}
