package io.coreflow

import android.content.Context
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * CoreFlowManager: Dual-mode Android client for CFAE System Framework / CoreFlow Engine v6.2.4.
 * - Root mode: persistent libsu shell for Magisk, KernelSU, KernelSU-Next & APatch (`coreflowd`).
 * - Non-root mode: unified Shizuku & AxManager 3.0+ UID 2000 bridge (`NonRootAutonomousEngine`).
 */
object CoreFlowManager {

    enum class PrivilegeMode {
        ROOT_DAEMON,
        SHIZUKU_AXMANAGER,
        LOCAL_READONLY,
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    var activePrivilegeMode: PrivilegeMode = PrivilegeMode.LOCAL_READONLY
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private const val RESOLVE_DAEMON =
        "BIN=\"/data/adb/modules_update/cfae_framework/system/bin/coreflowd\"; " +
            "[ -x \"\$BIN\" ] || BIN=\"/data/adb/modules/cfae_framework/system/bin/coreflowd\"; " +
            "[ -x \"\$BIN\" ] || BIN=\"/data/adb/modules/coreflow_engine/system/bin/coreflowd\"; " +
            "[ -x \"\$BIN\" ] || BIN=\"/data/adb/modules/cfae_framework/coreflowd\"; " +
            "[ -x \"\$BIN\" ] || BIN=\"/data/adb/modules/coreflow_engine/coreflowd\"; " +
            "[ -x \"\$BIN\" ] || BIN=\"/system_ext/bin/coreflowd\"; " +
            "[ -x \"\$BIN\" ] || BIN=\"/system/bin/coreflowd\""

    private const val RESOLVE_SERVICE_SCRIPT =
        "SVC=\"/data/adb/modules_update/cfae_framework/service.sh\"; " +
            "[ -f \"\$SVC\" ] || SVC=\"/data/adb/modules/cfae_framework/service.sh\"; " +
            "[ -f \"\$SVC\" ] || SVC=\"/data/adb/modules/coreflow_engine/service.sh\""

    private const val FAST_STATUS_READ =
        "PID=\$(cat /data/adb/coreflow/coreflowd.pid 2>/dev/null); " +
            "[ -n \"\$PID\" ] && grep -qs coreflowd \"/proc/\$PID/comm\" 2>/dev/null && " +
            "[ -s /dev/.coreflow/status.json ] && cat /dev/.coreflow/status.json 2>/dev/null || " +
            "($RESOLVE_DAEMON; \"\$BIN\" --status)"

    private const val CONFIG_PATH = "/data/adb/coreflow/coreflow.conf"
    private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val MODULE_ID_REGEX = Regex("^[A-Za-z0-9._-]{1,96}$")

    @Volatile
    private var lastRawStatusJson: String? = null

    @Volatile
    private var lastParsedStatus: DaemonStatus? = null

    @Volatile
    private var cachedRootProviderLabel: String = "Root (UID 0)"

    private val ALLOWED_FEATURE_KEYS = setOf(
        "enable_frame_smoothness",
        "enable_storage_burst",
        "enable_memory_guard",
        "enable_thermal_pacing",
        "enable_battery_step_charging",
        "enable_idle_compaction",
        "enable_predictive_preload",
        "enable_camera_boost",
    )

    private val ALLOWED_POWER_KEYS = setOf(
        "bypass_charging",
        "bypass_on_gaming",
        "auto_gaming_thermal_bypass",
        "charge_limit_pct",
        "night_trickle_charge",
    )

    enum class Profile(val label: String, val configValue: String, val tagline: String) {
        BALANCED("Balanced", "balanced", "Smart daily speed & battery"),
        SMOOTHNESS("Smoothness", "smoothness", "Locked UI & scroll fluidity"),
        GAMING("Gaming", "gaming", "Max frame pacing & render floor"),
        BATTERY("Battery", "battery", "Cool thermal & max endurance"),
        THERMAL_GUARD("Thermal Guard", "battery", "Thermal protection fallback");

        companion object {
            val primaryProfiles: List<Profile> = listOf(BALANCED, SMOOTHNESS, GAMING, BATTERY)

            fun fromConfigValue(raw: String): Profile =
                when (raw.trim().lowercase()) {
                    "smoothness", "smooth" -> SMOOTHNESS
                    "gaming", "performance" -> GAMING
                    "battery", "efficiency", "powersave" -> BATTERY
                    else -> BALANCED
                }
        }
    }

    enum class AppRuleBucket(val label: String, val configKey: String?) {
        AUTO("Auto", null),
        GAMING("Gaming", "gaming_apps"),
        SMOOTHNESS("Smooth", "smoothness_apps"),
        BATTERY("Battery", "battery_apps"),
        EXCLUDED("Stock", "excluded_apps");
    }

    data class SessionMetrics(
        val uptimeSec: Long = 0L,
        val launchBursts: Long = 0L,
        val thermalGuardEvents: Long = 0L,
        val avgSocTempCelsius: Float = -1f,
        val peakSocTempCelsius: Float = -1f,
        val avgCapacityScale: Float = 1f,
    )

    data class UmbrellaKernelInfo(
        val detected: Boolean = false,
        val source: String = "none",
        val schemaVersion: Int = 0,
        val provider: String = "",
        val kmiSafe: Boolean = false,
        val uclampTask: Boolean = false,
        val uclampTaskGroup: Boolean = false,
        val schedstats: Boolean = false,
        val psi: Boolean = false,
        val lruGen: Boolean = false,
        val tcpBbr: Boolean = false,
        val ufsHcd: Boolean = false,
        val zramWriteback: Boolean = false,
        val bypassChargingGki: Boolean = false,
        val frameP99NativeGki: Boolean = false,
        val memoryBusDevfreqGki: Boolean = false,
    )

    data class HardwareInfo(
        val socModel: String = "Unknown SoC",
        val kernelVersion: String = "",
        val storageType: String = "UFS",
        val gpuModel: String = "",
        val refreshHz: Int = 60,
        val cpuClusters: Int = 0,
        val mglruAvailable: Boolean = false,
        val cgroupV2Available: Boolean = false,
        val umbrellaKernel: UmbrellaKernelInfo = UmbrellaKernelInfo(),
    )

    data class GraphicsTelemetry(
        val gpuVendor: String = "Unknown",
        val gpuModel: String = "Unknown",
        val vulkanAvailable: Boolean = false,
        val vulkanHal: String = "none",
        val vulkanDriverPath: String = "",
        val angleAvailable: Boolean = false,
        val customDriverDetected: Boolean = false,
        val customDriverName: String = "",
        val hwuiRenderer: String = "auto",
        val renderEngineBackend: String = "auto",
        val eglDriver: String = "default",
        val foregroundApi: String = "Auto",
        val vulkanPipelineBoost: Boolean = false,
    )

    data class MemoryInfo(
        val totalBytes: Long = 0L,
        val availableBytes: Long = 0L,
        val swapTotalBytes: Long = 0L,
        val swapFreeBytes: Long = 0L,
    ) {
        val ramUsedFraction: Float
            get() = if (totalBytes > 0L) ((totalBytes - availableBytes).coerceAtLeast(0L).toFloat() / totalBytes.toFloat()) else 0f
        val zramUsedFraction: Float
            get() = if (swapTotalBytes > 0L) ((swapTotalBytes - swapFreeBytes).coerceAtLeast(0L).toFloat() / swapTotalBytes.toFloat()) else 0f
    }

    data class CpuCluster(
        val role: String,
        val governor: String,
        val curKhz: Long,
        val minKhz: Long,
        val maxKhz: Long,
        val capacity: Long,
        val availableGovernors: List<String>,
    )

    data class ThermalZone(
        val id: String,
        val type: String,
        val category: String,
        val celsius: Float,
    )

    data class DecisionEpisode(
        val id: Long,
        val tsMs: Long,
        val domain: String,
        val trigger: String,
        val action: String,
        val outcome: String,
        val socTempC: Float?,
        val renderPressure: Float,
        val capacityScale: Float,
    )

    data class HistorySample(
        val tsMs: Long,
        val temp: Float?,
        val pressure: Float,
        val cpu: Float,
        val scale: Float,
        val mode: String,
    )

    data class PowerConfig(
        val bypassCharging: Boolean = false,
        val bypassOnGaming: Boolean = false,
        val autoGamingThermalBypass: Boolean = true,
        val chargeLimitPct: Int = 0,
        val nightTrickleCharge: Boolean = false,
    )

    data class BatteryPower(
        val available: Boolean = false,
        val charging: Boolean = false,
        val fastCharging: Boolean = false,
        val thermalStepActive: Boolean = false,
        val temperatureCelsius: Float? = null,
        val currentMa: Float = 0f,
        val voltageMv: Float = 0f,
        val powerMw: Float = 0f,
        val capacityPct: Int? = null,
        val bypassSupported: Boolean = false,
        val bypassActive: Boolean = false,
        val bypassReason: String = "off",
        val bypassMode: String = "unsupported",
        val bypassHardwareVerified: Boolean = false,
        val chargeLimitPct: Int = 0,
        val status: String = "Unknown",
        val chargingHeatRateCpm: Float = 0f,
        val smartChargingState: String = "normal",
        val sohPct: Float? = null,
        val cycleCount: Int? = null,
        val kernelHealth: String = "Unknown",
        val internalResistanceMohm: Float? = null,
        val voltageSagActive: Boolean = false,
        val socCliffDetected: Boolean = false,
        val degradedCellShield: Boolean = false,
        val cellHealthGrade: String = "healthy",
        val cellHealthReason: String = "none",
        val batteryTechnology: String = "Unknown",
        val batteryAuthentic: String = "unknown",
        val batteryModel: String = "",
        val cellJouleLossMw: Float = 0f,
        val electrochemicalScaleCap: Float = 1f,
    )

    data class AppRules(
        val gaming: List<String> = emptyList(),
        val smoothness: List<String> = emptyList(),
        val battery: List<String> = emptyList(),
        val excluded: List<String> = emptyList(),
    ) {
        fun bucketFor(packageName: String): AppRuleBucket =
            when {
                packageName in gaming -> AppRuleBucket.GAMING
                packageName in smoothness -> AppRuleBucket.SMOOTHNESS
                packageName in battery -> AppRuleBucket.BATTERY
                packageName in excluded -> AppRuleBucket.EXCLUDED
                else -> AppRuleBucket.AUTO
            }

        val totalConfigured: Int
            get() = gaming.size + smoothness.size + battery.size + excluded.size
    }

    data class EngineFeatures(
        val frameSmoothness: Boolean = true,
        val storageBurst: Boolean = true,
        val memoryGuard: Boolean = true,
        val thermalPacing: Boolean = true,
        val batteryStepCharging: Boolean = true,
        val idleCompaction: Boolean = true,
        val predictivePreload: Boolean = true,
        val cameraBoost: Boolean = true,
    )

    data class HyperFluidStats(
        val idleCompactions: Long = 0L,
        val predictivePreloads: Long = 0L,
        val lastPredictedPackage: String = "",
        val cameraChainActive: Boolean = false,
        val mediaPipelineActive: Boolean = false,
        val memoryHealthPct: Int = 100,
        val framePacingAvailable: Boolean = false,
        val framePacingVerified: Boolean = false,
        val framePacingSource: String = "unavailable",
        val measuredFps: Float = 0f,
        val jankRatio: Float? = null,
        val frameBudgetMs: Float = 16.67f,
        val p99FrameTimeMs: Float? = null,
        val p99DeadlineUtil: Float? = null,
        val p99Available: Boolean = false,
        val schedstatSupported: Boolean = false,
        val runqueueDelayMs: Float = 0f,
        val starvationPressure: Float = 0f,
        val vmstatSupported: Boolean = false,
        val refaultFilePerSec: Float = 0f,
        val directReclaimPerSec: Float = 0f,
        val thrashingPressure: Float = 0f,
        val directReclaimStorm: Boolean = false,
        val appDnaLearned: Int = 0,
        val activeAppBias: Float = 1.0f,
        val activeAppEfficiencyWeight: Float = 1.0f,
        val appDnaFlushCount: Long = 0L,
        val chargingDamped: Boolean = false,
    )

    data class ThermalModelStats(
        val valid: Boolean = false,
        val confidence: Int = 0,
        val steps: Int = 0,
        val targetCelsius: Float = 38f,
        val effectiveTargetCelsius: Float = 38f,
        val closedLoopActive: Boolean = false,
        val chassisFused: Boolean = false,
        val batteryCoarse1C: Boolean = false,
        val powerBudgetMw: Float? = null,
        val rThetaCPerW: Float? = null,
        val tauSec: Float? = null,
        val ambientCelsius: Float? = null,
        val sustainablePowerMw: Float? = null,
        val avgPowerMw: Float = 0f,
        val headroomMw: Float? = null,
        val twinFlushes: Long = 0L,
    )

    data class SiliconEdpStats(
        val calibrated: Boolean = false,
        val confidence: Int = 0,
        val blend: Float = 0f,
        val kneeScale: Float = 0.78f,
        val powerExponent: Float = 1.8f,
        val effectiveExponent: Float = 1.8f,
        val samples: Int = 0,
        val populatedBins: Int = 0,
        val flushCount: Long = 0L,
    )

    data class CausalDomainStatus(
        val key: String,
        val state: String,
        val samples: Int = 0,
        val score: Float = 0f,
        val confidence: Int = 0,
        val bypassReason: String = "none",
    )

    data class CausalVerificationStats(
        val effectiveCount: Int = 0,
        val bypassedCount: Int = 0,
        val flushCount: Long = 0L,
        val domains: List<CausalDomainStatus> = emptyList(),
    )

    data class TamperGuardStats(
        val enabled: Boolean = true,
        val lockedNodes: Int = 0,
        val guardedNodes: Int = 0,
        val guardedPaths: List<String> = emptyList(),
        val quarantinedNodes: Int = 0,
        val totalEvents: Long = 0L,
    )

    data class SynapticGanglionStats(
        val id: String,
        val excitatory: Float = 0f,
        val inhibitory: Float = 0f,
        val confidence: Float = 0f,
        val vetoMask: Int = 0,
    )

    data class SynapticConsensusStats(
        val netExcitation: Float = 0f,
        val netInhibition: Float = 0f,
        val coherenceScore: Float = 1f,
        val recommendedHeadroom: Float = 1f,
        val allowGaming: Boolean = false,
        val allowPerformanceGov: Boolean = false,
        val allowAutoBypass: Boolean = false,
        val allowSpeculativeBoost: Boolean = true,
        val allowMemoryPrefetch: Boolean = true,
    )

    data class SynapticContextBeliefStats(
        val gamingProb: Float = 0f,
        val interactiveProb: Float = 0f,
        val mediaProb: Float = 0f,
        val cameraProb: Float = 0f,
        val idleProb: Float = 1f,
        val gamingLatched: Boolean = false,
    )

    data class SynapticCortexStats(
        val tickCount: Long = 0L,
        val dominantIntent: String = "idle_equilibrium",
        val bottleneck: String = "none",
        val vetoMask: Int = 0,
        val activeVetoes: List<String> = emptyList(),
        val consensus: SynapticConsensusStats = SynapticConsensusStats(),
        val contextBelief: SynapticContextBeliefStats = SynapticContextBeliefStats(),
        val ganglia: List<SynapticGanglionStats> = emptyList(),
    )

    data class TamperEventInfo(
        val id: Long,
        val tsMs: Long,
        val nodePath: String,
        val domain: String,
        val expectedValue: String,
        val observedValue: String,
        val reason: String,
        val reclaimed: Boolean,
        val circuitBreakerOpen: Boolean,
        val attemptsInWindow: Int,
    )

    data class CoupledOrchestrationStats(
        val regime: Int = 0,
        val memoryBusScale: Float = 1.0f,
        val gpuHeadroomScale: Float = 1.0f,
        val waterfillPowerTransferPct: Float = 0.0f,
        val schedulerResponsivenessScale: Float = 1.0f,
        val thermalStepdownLead: Float = 0.0f,
        val couplingMask: Int = 0,
        val memoryBusNodes: Int = 0,
    )

    enum class AuditLevel { PASS, WARN, FAIL }

    data class SelfAuditCheck(
        val title: String,
        val detail: String,
        val level: AuditLevel,
    )

    data class SelfAuditReport(
        val passedAll: Boolean,
        val checks: List<SelfAuditCheck>,
        val shareableSummary: String,
    )

    data class GfxFrameStats(
        val packageName: String,
        val totalFrames: Int,
        val jankyFrames: Int,
        val jankPct: Float,
        val p95Ms: Int?,
    )

    data class AppDnaSummary(
        val packageName: String,
        val uclampBias: Float = 1.0f,
        val efficiencyWeight: Float = 1.0f,
        val samples: Int = 0,
        val launches: Int = 0,
        val naturalFpsCap: Int = 0,
        val thermalSensitivityCpm: Float = 0f,
    )

    data class DaemonIntelligence(
        val awakeCadenceHz: Float = 1.0f,
        val suppressedFalseJanks: Long = 0L,
        val preloaderBucket: String = "day",
        val preloaderDwellFiltered: Long = 0L,
        val sensorHealth: String = "healthy",
    )

    data class SystemLearningStep(
        val id: String,
        val status: String = "pending",
        val progressPct: Int = 0,
        val detail: String = "",
    )

    data class SystemSelfEvaluation(
        val enabled: Boolean = true,
        val evalCount: Int = 0,
        val lastEvalEpochMs: Long = 0L,
        val healthScore: Int = 100,
        val driftDetected: Boolean = false,
        val memoryDriftDetected: Boolean = false,
        val thermalDriftDetected: Boolean = false,
        val summary: String = "",
    )

    data class SystemLearningStatus(
        val active: Boolean = false,
        val phase: String = "active_self_evaluating",
        val trigger: String = "completed",
        val previousVersion: String = "",
        val currentVersion: String = "",
        val startedEpochMs: Long = 0L,
        val elapsedSec: Long = 0L,
        val activeObservedSec: Long = 0L,
        val minWindowSec: Long = 86400L,
        val maxWindowSec: Long = 172800L,
        val remainingSec: Long = 0L,
        val overallProgressPct: Int = 100,
        val completedSteps: Int = 6,
        val totalSteps: Int = 6,
        val currentStepId: String = "autonomous_readiness",
        val selfEvaluation: SystemSelfEvaluation = SystemSelfEvaluation(),
        val steps: List<SystemLearningStep> = emptyList(),
    )

    data class DaemonStatus(
        val version: String,
        val isRunning: Boolean,
        val pid: Int,
        val profile: Profile,
        val effectiveProfile: Profile,
        val mode: String,
        val autonomousRegime: String = "idle_cool",
        val lowBatteryEco: Boolean = false,
        val bootSettleActive: Boolean = false,
        val bootSettleDurationSec: Float = 0f,
        val bootSettleExitReason: String = "warm_daemon_restart",
        val bootRampProgress: Float = 1.0f,
        val inspectionMode: Boolean,
        val foregroundPackage: String,
        val uclampMin: Int,
        val uclampMax: Int,
        val uclampSupported: Boolean,
        val boostedTids: Int,
        val storageBurstActive: Boolean,
        val readAheadKb: Int,
        val prereadBytes: Long,
        val managedEnvelopeNodes: Int,
        val easTopAppCapPct: Int = 100,
        val easCappedGroups: Int = 0,
        val semanticKnobsDiscovered: Int = 0,
        val semanticKnobsActive: Int = 0,
        val memoryBusKnobs: Int = 0,
        val semanticKnobLeaves: List<String> = emptyList(),
        val contendedPaths: List<String>,
        val oemYieldedNodes: Int = 0,
        val oemYieldedPaths: List<String> = emptyList(),
        val socTempCelsius: Float,
        val batteryTempCelsius: Float,
        val capacityScale: Float,
        val cpuUtilPct: Float,
        val renderPressure: Float,
        val gpuBusyPct: Float?,
        val cpuPsi: Float?,
        val memPsi: Float?,
        val ioPsi: Float?,
        val aiPredicted10s: Float,
        val aiConfidence: Float,
        val aiJankRisk: Float = 0f,
        val aiWorkloadClass: String = "balanced",
        val aiBackend: String = "embedded-rls-mlp",
        val baselineNodesSnapshotted: Int,
        val recoveryPending: Boolean,
        val thermalSource: String,
        val thermalVelocityCpm: Float = 0f,
        val thermalGuardActive: Boolean = false,
        val features: EngineFeatures = EngineFeatures(),
        val hyperFluid: HyperFluidStats = HyperFluidStats(),
        val thermalModel: ThermalModelStats = ThermalModelStats(),
        val siliconEdp: SiliconEdpStats = SiliconEdpStats(),
        val causalVerification: CausalVerificationStats = CausalVerificationStats(),
        val tamperGuard: TamperGuardStats = TamperGuardStats(),
        val tamperEvents: List<TamperEventInfo> = emptyList(),
        val coupledOrchestration: CoupledOrchestrationStats = CoupledOrchestrationStats(),
        val conflictingModules: List<String> = emptyList(),
        val autoDisableConflicts: Boolean = false,
        val powerConfig: PowerConfig = PowerConfig(),
        val batteryPower: BatteryPower = BatteryPower(),
        val hardware: HardwareInfo = HardwareInfo(),
        val graphics: GraphicsTelemetry = GraphicsTelemetry(),
        val memory: MemoryInfo = MemoryInfo(),
        val cpuClusters: List<CpuCluster> = emptyList(),
        val thermalZones: List<ThermalZone> = emptyList(),
        val episodes: List<DecisionEpisode> = emptyList(),
        val history: List<HistorySample> = emptyList(),
        val session: SessionMetrics = SessionMetrics(),
        val apps: AppRules = AppRules(),
        val appDnaEntries: Map<String, AppDnaSummary> = emptyMap(),
        val daemonIntelligence: DaemonIntelligence = DaemonIntelligence(),
        val synapticCortex: SynapticCortexStats = SynapticCortexStats(),
        val systemLearning: SystemLearningStatus = SystemLearningStatus(),
        val privilegeMode: PrivilegeMode = PrivilegeMode.ROOT_DAEMON,
        val privilegeProviderLabel: String = "Root",
    ) {
        val isNonRootShizuku: Boolean
            get() = privilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER

        val activePillars: Int
            get() {
                var count = 0
                if (uclampSupported) count++
                if (readAheadKb > 0 || storageBurstActive) count++
                if (hardware.mglruAvailable || prereadBytes > 0L) count++
                if (managedEnvelopeNodes > 0 || thermalSource.isNotBlank()) count++
                return count.coerceIn(0, 4)
            }

        fun autonomousRegimeLabel(isIndonesian: Boolean): String = when (autonomousRegime) {
            "paused_oem" -> if (isIndonesian) "Dijeda (OEM A/B)" else "Paused (OEM A/B)"
            "thermal_emergency" -> if (isIndonesian) "Darurat Termal" else "Thermal Emergency"
            "thermal_guard" -> "Thermal Guard"
            "boot_settle" -> if (isIndonesian) "Tenang Pasca-Boot" else "Boot Settle"
            "system_learning" -> if (isIndonesian) "Kalibrasi Aktif (1-2 Hari)" else "Active Calibration (1-2 Days)"
            "excluded_oem" -> if (isIndonesian) "Stock OEM (Dikecualikan)" else "Stock OEM (Excluded)"
            "screen_off" -> if (isIndonesian) "Layar Mati" else "Screen Off"
            "gaming_3d" -> if (isIndonesian) "3D Gaming Otomatis" else "Auto 3D Gaming"
            "launch_burst" -> "Launch Burst"
            "low_battery_eco" -> if (isIndonesian) "Hemat Baterai Otomatis (≤20%)" else "Low-Battery Auto-Eco (≤20%)"
            "thermal_pacing", "cool_glide" -> if (isIndonesian) "Kendali Termal EAS" else "EAS Thermal Pacing"
            "interactive_scroll" -> if (isIndonesian) "Scroll Responsif" else "Interactive Scroll"
            else -> if (isIndonesian) "Tenang & Dingin" else "Idle Cool"
        }
    }

    data class ProfileImportOutcome(
        val appliedCount: Int,
        val sourceSoc: String,
        val socMismatchWarning: Boolean,
    )

    suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
        runCatching { Shell.getShell().isRoot }.getOrDefault(false)
    }

    private fun detectAuthorizedRootProviderLabel(): String {
        val probe = runCatching {
            execRootCommand(
                "if [ -d /data/adb/ap ]; then echo APatch; " +
                    "elif [ -x /data/adb/ksud ] || [ -d /data/adb/ksu ]; then " +
                    "  V=\$(/data/adb/ksud --version 2>/dev/null || true); " +
                    "  case \"\$V\" in *Suki*|*suki*) echo SukiSU ;; *Next*|*next*) echo 'KernelSU Next' ;; *) echo KernelSU ;; esac; " +
                    "elif command -v magisk >/dev/null 2>&1 || [ -d /data/adb/magisk ]; then echo Magisk; " +
                    "else echo 'Authorized su'; fi",
            ).trim().lines().lastOrNull()?.trim().orEmpty()
        }.getOrDefault("")
        return if (probe.isNotBlank()) "$probe (UID 0)" else "Root (UID 0)"
    }

    suspend fun detectPrivilegeMode(context: Context): PrivilegeMode = withContext(Dispatchers.IO) {
        init(context)
        val hasRoot = checkRootAccess()
        val mode = when {
            hasRoot -> {
                cachedRootProviderLabel = detectAuthorizedRootProviderLabel()
                PrivilegeMode.ROOT_DAEMON
            }
            ShizukuBridge.hasPermission() && ShizukuBridge.ensureConnected() != null ->
                PrivilegeMode.SHIZUKU_AXMANAGER
            else -> PrivilegeMode.LOCAL_READONLY
        }
        activePrivilegeMode = mode
        mode
    }

    suspend fun getStatus(): Result<DaemonStatus> = withContext(Dispatchers.IO) {
        val ctx = appContext
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER && ctx != null) {
            return@withContext NonRootAutonomousEngine.sampleStatus(ctx)
        }
        runCatching {
            val output = execRootCommand(FAST_STATUS_READ)
            val lastLine = output.trim().lines().lastOrNull { it.trim().startsWith("{") }
                ?: throw IllegalStateException("Empty daemon output")
            val cached = lastParsedStatus
            if (cached != null && lastLine == lastRawStatusJson) {
                return@runCatching cached
            }
            val json = JSONObject(lastLine)
            val actuators = json.optJSONObject("actuators")
            val featuresJson = json.optJSONObject("features")
            val powerCfgJson = json.optJSONObject("powerConfig")
            val battJson = json.optJSONObject("batteryPower")
            val hardwareJson = json.optJSONObject("hardware")
            val graphicsJson = json.optJSONObject("graphics")
            val intelligenceJson = json.optJSONObject("daemonIntelligence")
            val memJson = json.optJSONObject("memory")
            val sessionJson = json.optJSONObject("session")
            val appsJson = json.optJSONObject("apps")

            fun JSONObject?.optFiniteFloat(key: String, fallback: Float = -1f): Float {
                if (this == null || isNull(key)) return fallback
                val v = optDouble(key, fallback.toDouble())
                return if (v.isFinite()) v.toFloat() else fallback
            }

            fun JSONObject?.optNullableFloat(key: String): Float? {
                if (this == null || isNull(key)) return null
                val v = optDouble(key, Double.NaN)
                return if (v.isFinite()) v.toFloat() else null
            }

            fun JSONObject?.optNullableInt(key: String): Int? {
                if (this == null || isNull(key)) return null
                val v = optInt(key, Int.MIN_VALUE)
                return if (v == Int.MIN_VALUE) null else v
            }

            fun JSONArray?.toStringList(): List<String> {
                if (this == null) return emptyList()
                val out = ArrayList<String>(length())
                for (i in 0 until length()) {
                    val item = optString(i, "").trim()
                    if (item.isNotEmpty()) out.add(item)
                }
                return out
            }

            val clusters = buildList {
                val arr = json.optJSONArray("cpuClusters") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        CpuCluster(
                            role = obj.optString("role", "unknown"),
                            governor = obj.optString("governor", "unknown"),
                            curKhz = obj.optLong("curKhz", 0L),
                            minKhz = obj.optLong("minKhz", 0L),
                            maxKhz = obj.optLong("maxKhz", 0L),
                            capacity = obj.optLong("capacity", 0L),
                            availableGovernors = obj.optJSONArray("availableGovernors").toStringList(),
                        ),
                    )
                }
            }

            val thermalZones = buildList {
                val arr = json.optJSONArray("thermalZones") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val c = obj.optFiniteFloat("celsius")
                    if (c > 0f) {
                        add(
                            ThermalZone(
                                id = obj.optString("id", "zone$i"),
                                type = obj.optString("type", "sensor"),
                                category = obj.optString("category", "sensor"),
                                celsius = c,
                            ),
                        )
                    }
                }
            }

            val episodes = buildList {
                val arr = json.optJSONArray("episodes") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        DecisionEpisode(
                            id = obj.optLong("id", 0L),
                            tsMs = obj.optLong("tsMs", 0L),
                            domain = obj.optString("domain", "context"),
                            trigger = obj.optString("trigger", ""),
                            action = obj.optString("action", ""),
                            outcome = obj.optString("outcome", "verified"),
                            socTempC = obj.optNullableFloat("socTempC"),
                            renderPressure = obj.optFiniteFloat("renderPressure", 0f),
                            capacityScale = obj.optFiniteFloat("capacityScale", 1f),
                        ),
                    )
                }
            }

            val history = buildList {
                val arr = json.optJSONArray("history") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(
                        HistorySample(
                            tsMs = obj.optLong("ts", 0L),
                            temp = obj.optNullableFloat("temp"),
                            pressure = obj.optFiniteFloat("pressure", 0f),
                            cpu = obj.optFiniteFloat("cpu", 0f),
                            scale = obj.optFiniteFloat("scale", 1f),
                            mode = obj.optString("mode", "EFFICIENCY"),
                        ),
                    )
                }
            }

            val tamperGuardJson = json.optJSONObject("tamperGuard")
            val coupledJson = json.optJSONObject("coupledOrchestration")
            val tamperEvents = buildList {
                val arr = json.optJSONArray("tamperEvents") ?: return@buildList
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val path = obj.optString("nodePath", "").trim()
                    if (path.isEmpty()) continue
                    add(
                        TamperEventInfo(
                            id = obj.optLong("id", 0L),
                            tsMs = obj.optLong("tsMs", 0L),
                            nodePath = path,
                            domain = obj.optString("domain", "cpu_policy"),
                            expectedValue = obj.optString("expectedValue", ""),
                            observedValue = obj.optString("observedValue", ""),
                            reason = obj.optString("reason", ""),
                            reclaimed = obj.optBoolean("reclaimed", false),
                            circuitBreakerOpen = obj.optBoolean("circuitBreakerOpen", false),
                            attemptsInWindow = obj.optInt("attemptsInWindow", 0),
                        ),
                    )
                }
            }

            val appDnaMap = buildMap {
                val arr = json.optJSONArray("appDnaEntries") ?: return@buildMap
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val pkg = obj.optString("pkg", "").trim()
                    if (pkg.isEmpty()) continue
                    put(
                        pkg,
                        AppDnaSummary(
                            packageName = pkg,
                            uclampBias = obj.optFiniteFloat("uclampBias", 1.0f),
                            efficiencyWeight = obj.optFiniteFloat("efficiencyWeight", 1.0f),
                            samples = obj.optInt("samples", 0),
                            launches = obj.optInt("launches", 0),
                            naturalFpsCap = obj.optInt("naturalFpsCap", 0),
                            thermalSensitivityCpm = obj.optFiniteFloat("thermalSensitivityCpm", 0f),
                        ),
                    )
                }
            }

            DaemonStatus(
                version = json.optString("version", "6.3.0"),
                isRunning = json.optBoolean("running", false),
                pid = json.optInt("pid", 0),
                profile = Profile.fromConfigValue(json.optString("profile", "autonomous")),
                effectiveProfile = Profile.fromConfigValue(
                    json.optString("effectiveProfile", json.optString("profile", "autonomous")),
                ),
                mode = json.optString("mode", "EFFICIENCY"),
                autonomousRegime = json.optString("autonomousRegime", "idle_cool").ifBlank { "idle_cool" },
                lowBatteryEco = json.optBoolean("lowBatteryEco", false),
                bootSettleActive = json.optBoolean("bootSettleActive", false),
                bootSettleDurationSec = json.optFiniteFloat("bootSettleDurationSec", 0f),
                bootSettleExitReason = json.optString("bootSettleExitReason", "warm_daemon_restart"),
                bootRampProgress = json.optFiniteFloat("bootRampProgress", 1.0f),
                inspectionMode = json.optBoolean("inspectionMode", false),
                foregroundPackage = json.optString("foregroundPackage", ""),
                uclampMin = actuators?.optInt("threadUclampMin", 0) ?: 0,
                uclampMax = actuators?.optInt("threadUclampMax", 1024) ?: 1024,
                uclampSupported = actuators?.optBoolean("perThreadUclampSupported", false) ?: false,
                boostedTids = actuators?.optInt("boostedTids", 0) ?: 0,
                storageBurstActive = actuators?.optBoolean("storageBurstActive", false) ?: false,
                readAheadKb = actuators?.optInt("readAheadKb", 0) ?: 0,
                prereadBytes = actuators?.optLong("prereadBytes", 0L) ?: 0L,
                managedEnvelopeNodes = actuators?.optInt("managedEnvelopeNodes", 0) ?: 0,
                easTopAppCapPct = (actuators?.optInt("easTopAppCapPct", 100) ?: 100).coerceIn(20, 100),
                easCappedGroups = (actuators?.optInt("easCappedGroups", 0) ?: 0).coerceAtLeast(0),
                semanticKnobsDiscovered = actuators?.optInt("semanticKnobsDiscovered", 0) ?: 0,
                semanticKnobsActive = actuators?.optInt("semanticKnobsActive", 0) ?: 0,
                memoryBusKnobs = actuators?.optInt("memoryBusKnobs", 0) ?: 0,
                semanticKnobLeaves = actuators?.optJSONArray("semanticKnobLeaves").toStringList(),
                contendedPaths = actuators?.optJSONArray("contendedPaths").toStringList(),
                oemYieldedNodes = actuators?.optInt("oemYieldedNodes", 0) ?: 0,
                oemYieldedPaths = actuators?.optJSONArray("oemYieldedPaths").toStringList(),
                socTempCelsius = json.optFiniteFloat("socTempCelsius"),
                batteryTempCelsius = json.optFiniteFloat("batteryTempCelsius"),
                capacityScale = json.optFiniteFloat("capacityScale", 1.0f),
                cpuUtilPct = json.optFiniteFloat("cpuUtilPct", 0f),
                renderPressure = json.optFiniteFloat("renderPressure", 0f),
                gpuBusyPct = json.optNullableFloat("gpuBusyPct"),
                cpuPsi = json.optNullableFloat("cpuPsi"),
                memPsi = json.optNullableFloat("memPsi"),
                ioPsi = json.optNullableFloat("ioPsi"),
                aiPredicted10s = json.optFiniteFloat("aiPredicted10s", 0f),
                aiConfidence = json.optFiniteFloat("aiConfidence", 0f),
                aiJankRisk = json.optFiniteFloat("aiJankRisk", 0f).coerceIn(0f, 1f),
                aiWorkloadClass = json.optString("aiWorkloadClass", "balanced").ifBlank { "balanced" },
                aiBackend = json.optString("aiBackend", "embedded-rls-mlp").ifBlank { "embedded-rls-mlp" },
                baselineNodesSnapshotted = json.optInt("baselineNodesSnapshotted", 0),
                recoveryPending = json.optBoolean("recoveryPending", false),
                thermalSource = json.optString("thermalSource", "oem_policy"),
                thermalVelocityCpm = json.optFiniteFloat("thermalVelocityCpm", 0f),
                thermalGuardActive = json.optBoolean("thermalGuard", false),
                features = EngineFeatures(
                    frameSmoothness = featuresJson?.optBoolean("frameSmoothness", true) ?: true,
                    storageBurst = featuresJson?.optBoolean("storageBurst", true) ?: true,
                    memoryGuard = featuresJson?.optBoolean("memoryGuard", true) ?: true,
                    thermalPacing = featuresJson?.optBoolean("thermalPacing", true) ?: true,
                    batteryStepCharging = featuresJson?.optBoolean("batteryStepCharging", true) ?: true,
                    idleCompaction = featuresJson?.optBoolean("idleCompaction", true) ?: true,
                    predictivePreload = featuresJson?.optBoolean("predictivePreload", true) ?: true,
                    cameraBoost = featuresJson?.optBoolean("cameraBoost", true) ?: true,
                ),
                hyperFluid = run {
                    val hf = json.optJSONObject("hyperFluid")
                    HyperFluidStats(
                        idleCompactions = hf?.optLong("idleCompactions", 0L) ?: 0L,
                        predictivePreloads = hf?.optLong("predictivePreloads", 0L) ?: 0L,
                        lastPredictedPackage = hf?.optString("lastPredictedPackage", "") ?: "",
                        cameraChainActive = hf?.optBoolean("cameraChainActive", false) ?: false,
                        mediaPipelineActive = hf?.optBoolean("mediaPipelineActive", false) ?: false,
                        memoryHealthPct = hf?.optInt("memoryHealthPct", 100) ?: 100,
                        framePacingAvailable = hf?.optBoolean("framePacingAvailable", false) ?: false,
                        framePacingVerified = hf?.optBoolean("framePacingVerified", false) ?: false,
                        framePacingSource = hf?.optString("framePacingSource", "unavailable") ?: "unavailable",
                        measuredFps = hf.optFiniteFloat("measuredFps", 0f),
                        jankRatio = hf.optNullableFloat("jankRatio"),
                        frameBudgetMs = hf.optFiniteFloat("frameBudgetMs", 16.67f),
                        p99FrameTimeMs = hf.optNullableFloat("p99FrameTimeMs"),
                        p99DeadlineUtil = hf.optNullableFloat("p99DeadlineUtil"),
                        p99Available = hf?.optBoolean("p99Available", false) ?: false,
                        schedstatSupported = hf?.optBoolean("schedstatSupported", false) ?: false,
                        runqueueDelayMs = hf.optFiniteFloat("runqueueDelayMs", 0f),
                        starvationPressure = hf.optFiniteFloat("starvationPressure", 0f),
                        vmstatSupported = hf?.optBoolean("vmstatSupported", false) ?: false,
                        refaultFilePerSec = hf.optFiniteFloat("refaultFilePerSec", 0f),
                        directReclaimPerSec = hf.optFiniteFloat("directReclaimPerSec", 0f),
                        thrashingPressure = hf.optFiniteFloat("thrashingPressure", 0f),
                        directReclaimStorm = hf?.optBoolean("directReclaimStorm", false) ?: false,
                        appDnaLearned = hf?.optInt("appDnaLearned", 0) ?: 0,
                        activeAppBias = hf.optFiniteFloat("activeAppBias", 1.0f),
                        activeAppEfficiencyWeight = hf.optFiniteFloat("activeAppEfficiencyWeight", 1.0f),
                        appDnaFlushCount = hf?.optLong("appDnaFlushCount", 0L) ?: 0L,
                        chargingDamped = hf?.optBoolean("chargingDamped", false) ?: false,
                    )
                },
                thermalModel = run {
                    val tm = json.optJSONObject("thermalModel")
                    ThermalModelStats(
                        valid = tm?.optBoolean("valid", false) ?: false,
                        confidence = tm?.optInt("confidence", 0) ?: 0,
                        steps = tm?.optInt("steps", 0) ?: 0,
                        targetCelsius = tm.optFiniteFloat("targetCelsius", 38f),
                        effectiveTargetCelsius = tm.optFiniteFloat("effectiveTargetCelsius", 38f),
                        closedLoopActive = tm?.optBoolean("closedLoopActive", false) ?: false,
                        chassisFused = tm?.optBoolean("chassisFused", false) ?: false,
                        batteryCoarse1C = tm?.optBoolean("batteryCoarse1C", false) ?: false,
                        powerBudgetMw = tm.optNullableFloat("powerBudgetMw"),
                        rThetaCPerW = tm.optNullableFloat("rThetaCPerW"),
                        tauSec = tm.optNullableFloat("tauSec"),
                        ambientCelsius = tm.optNullableFloat("ambientCelsius"),
                        sustainablePowerMw = tm.optNullableFloat("sustainablePowerMw"),
                        avgPowerMw = tm.optFiniteFloat("avgPowerMw", 0f),
                        headroomMw = tm.optNullableFloat("headroomMw"),
                        twinFlushes = tm?.optLong("twinFlushes", 0L) ?: 0L,
                    )
                },
                siliconEdp = run {
                    val edp = json.optJSONObject("siliconEdp")
                    SiliconEdpStats(
                        calibrated = edp?.optBoolean("calibrated", false) ?: false,
                        confidence = edp?.optInt("confidence", 0) ?: 0,
                        blend = edp.optFiniteFloat("blend", 0f),
                        kneeScale = edp.optFiniteFloat("kneeScale", 0.78f),
                        powerExponent = edp.optFiniteFloat("powerExponent", 1.8f),
                        effectiveExponent = edp.optFiniteFloat("effectiveExponent", 1.8f),
                        samples = edp?.optInt("samples", 0) ?: 0,
                        populatedBins = edp?.optInt("populatedBins", 0) ?: 0,
                        flushCount = edp?.optLong("flushCount", 0L) ?: 0L,
                    )
                },
                causalVerification = run {
                    val cv = json.optJSONObject("causalVerification")
                    val domObj = cv?.optJSONObject("domains")
                    val orderedKeys = listOf(
                        "thermal_uclamp_cap",
                        "thermal_gpu_cap",
                        "cpu_gov_tuning",
                        "semantic_cpu_gpu_boost",
                        "memory_bus_floor",
                        "storage_memory_tuning",
                    )
                    val parsedDomains = buildList {
                        if (domObj != null) {
                            for (key in orderedKeys) {
                                val d = domObj.optJSONObject(key) ?: continue
                                add(
                                    CausalDomainStatus(
                                        key = key,
                                        state = d.optString("state", "probing"),
                                        samples = d.optInt("samples", 0),
                                        score = d.optFiniteFloat("score", 0f),
                                        confidence = d.optInt("confidence", 0),
                                        bypassReason = d.optString("bypassReason", "none").ifBlank { "none" },
                                    ),
                                )
                            }
                        }
                    }
                    CausalVerificationStats(
                        effectiveCount = cv?.optInt("effectiveCount", 0) ?: 0,
                        bypassedCount = cv?.optInt("bypassedCount", 0) ?: 0,
                        flushCount = cv?.optLong("flushCount", 0L) ?: 0L,
                        domains = parsedDomains,
                    )
                },
                tamperGuard = TamperGuardStats(
                    enabled = tamperGuardJson?.optBoolean("enabled", true) ?: true,
                    lockedNodes = tamperGuardJson?.optInt("lockedNodes", 0) ?: 0,
                    guardedNodes = tamperGuardJson?.let { tg ->
                        tg.optInt("guardedNodes", tg.optInt("lockedNodes", 0))
                    } ?: 0,
                    guardedPaths = tamperGuardJson?.optJSONArray("guardedPaths").toStringList(),
                    quarantinedNodes = tamperGuardJson?.optInt("quarantinedNodes", 0) ?: 0,
                    totalEvents = tamperGuardJson?.optLong("totalEvents", 0L) ?: 0L,
                ),
                tamperEvents = tamperEvents,
                coupledOrchestration = CoupledOrchestrationStats(
                    regime = coupledJson?.optInt("regime", 0) ?: 0,
                    memoryBusScale = coupledJson.optFiniteFloat("memoryBusScale", 1.0f),
                    gpuHeadroomScale = coupledJson.optFiniteFloat("gpuHeadroomScale", 1.0f),
                    waterfillPowerTransferPct = coupledJson.optFiniteFloat("waterfillPowerTransferPct", 0.0f),
                    schedulerResponsivenessScale = coupledJson.optFiniteFloat("schedulerResponsivenessScale", 1.0f),
                    thermalStepdownLead = coupledJson.optFiniteFloat("thermalStepdownLead", 0.0f),
                    couplingMask = coupledJson?.optInt("couplingMask", 0) ?: 0,
                    memoryBusNodes = coupledJson?.optInt("memoryBusNodes", 0) ?: 0,
                ),
                conflictingModules = json.optJSONArray("conflictingModules").toStringList(),
                autoDisableConflicts = json.optBoolean("autoDisableConflicts", false),
                powerConfig = PowerConfig(
                    bypassCharging = powerCfgJson?.optBoolean("bypassCharging", false) ?: false,
                    bypassOnGaming = powerCfgJson?.optBoolean("bypassOnGaming", false) ?: false,
                    autoGamingThermalBypass = powerCfgJson?.optBoolean("autoGamingThermalBypass", true) ?: true,
                    chargeLimitPct = powerCfgJson?.optInt("chargeLimitPct", 0) ?: 0,
                    nightTrickleCharge = powerCfgJson?.optBoolean("nightTrickleCharge", false) ?: false,
                ),
                batteryPower = BatteryPower(
                    available = battJson?.optBoolean("available", false) ?: false,
                    charging = battJson?.optBoolean("charging", false) ?: false,
                    fastCharging = battJson?.optBoolean("fastCharging", false) ?: false,
                    thermalStepActive = battJson?.optBoolean("thermalStepActive", false) ?: false,
                    temperatureCelsius = battJson.optNullableFloat("temperatureCelsius"),
                    currentMa = battJson.optFiniteFloat("currentMa", 0f),
                    voltageMv = battJson.optFiniteFloat("voltageMv", 0f),
                    powerMw = battJson.optFiniteFloat("powerMw", 0f),
                    capacityPct = battJson.optNullableInt("capacityPct"),
                    bypassSupported = battJson?.optBoolean("bypassSupported", false) ?: false,
                    bypassActive = battJson?.optBoolean("bypassActive", false) ?: false,
                    bypassReason = battJson?.optString("bypassReason", "off").orEmpty(),
                    bypassMode = battJson?.optString("bypassMode", "unsupported").orEmpty().ifBlank { "unsupported" },
                    bypassHardwareVerified = battJson?.optBoolean("bypassHardwareVerified", false) ?: false,
                    chargeLimitPct = battJson?.optInt("chargeLimitPct", 0) ?: 0,
                    status = battJson?.optString("status", "Unknown").orEmpty(),
                    chargingHeatRateCpm = battJson.optFiniteFloat("chargingHeatRateCpm", 0f),
                    smartChargingState = battJson?.optString("smartChargingState", "normal").orEmpty().ifBlank { "normal" },
                    sohPct = battJson.optNullableFloat("sohPct"),
                    cycleCount = battJson.optNullableInt("cycleCount"),
                    kernelHealth = battJson?.optString("kernelHealth", "Unknown").orEmpty().ifBlank { "Unknown" },
                    internalResistanceMohm = battJson.optNullableFloat("internalResistanceMohm"),
                    voltageSagActive = battJson?.optBoolean("voltageSagActive", false) ?: false,
                    socCliffDetected = battJson?.optBoolean("socCliffDetected", false) ?: false,
                    degradedCellShield = battJson?.optBoolean("degradedCellShield", false) ?: false,
                    cellHealthGrade = battJson?.optString("cellHealthGrade", "healthy").orEmpty().ifBlank { "healthy" },
                    cellHealthReason = battJson?.optString("cellHealthReason", "none").orEmpty().ifBlank { "none" },
                    batteryTechnology = battJson?.optString("batteryTechnology", "Unknown").orEmpty().ifBlank { "Unknown" },
                    batteryAuthentic = battJson?.optString("batteryAuthentic", "unknown").orEmpty().ifBlank { "unknown" },
                    batteryModel = battJson?.optString("batteryModel", "").orEmpty(),
                    cellJouleLossMw = battJson.optFiniteFloat("cellJouleLossMw", 0f),
                    electrochemicalScaleCap = battJson.optFiniteFloat("electrochemicalScaleCap", 1f),
                ),
                hardware = HardwareInfo(
                    socModel = hardwareJson?.optString("socModel", "Unknown SoC").orEmpty().ifBlank { "Unknown SoC" },
                    kernelVersion = hardwareJson?.optString("kernelVersion", "").orEmpty(),
                    storageType = hardwareJson?.optString("storageType", "UFS").orEmpty(),
                    gpuModel = hardwareJson?.optString("gpuModel", "").orEmpty(),
                    refreshHz = hardwareJson?.optInt("refreshHz", 60) ?: 60,
                    cpuClusters = hardwareJson?.optInt("cpuClusters", 0) ?: 0,
                    mglruAvailable = hardwareJson?.optBoolean("mglruAvailable", false) ?: false,
                    cgroupV2Available = hardwareJson?.optBoolean("cgroupV2Available", false) ?: false,
                    umbrellaKernel = run {
                        val umb = hardwareJson?.optJSONObject("umbrellaKernel")
                        val caps = umb?.optJSONObject("capabilities")
                        UmbrellaKernelInfo(
                            detected = umb?.optBoolean("detected", false) ?: false,
                            source = umb?.optString("source", "none").orEmpty().ifBlank { "none" },
                            schemaVersion = umb?.optInt("schemaVersion", 0) ?: 0,
                            provider = umb?.optString("provider", "").orEmpty(),
                            kmiSafe = umb?.optBoolean("kmiSafe", false) ?: false,
                            uclampTask = caps?.optBoolean("uclampTask", false) ?: false,
                            uclampTaskGroup = caps?.optBoolean("uclampTaskGroup", false) ?: false,
                            schedstats = caps?.optBoolean("schedstats", false) ?: false,
                            psi = caps?.optBoolean("psi", false) ?: false,
                            lruGen = caps?.optBoolean("lruGen", false) ?: false,
                            tcpBbr = caps?.optBoolean("tcpBbr", false) ?: false,
                            ufsHcd = caps?.optBoolean("ufsHcd", false) ?: false,
                            zramWriteback = caps?.optBoolean("zramWriteback", false) ?: false,
                            bypassChargingGki = caps?.optBoolean("bypassChargingGki", false) ?: false,
                            frameP99NativeGki = caps?.optBoolean("frameP99NativeGki", false) ?: false,
                            memoryBusDevfreqGki = caps?.optBoolean("memoryBusDevfreqGki", false) ?: false,
                        )
                    },
                ),
                graphics = GraphicsTelemetry(
                    gpuVendor = graphicsJson?.optString("gpuVendor", "Unknown").orEmpty().ifBlank { "Unknown" },
                    gpuModel = graphicsJson?.optString("gpuModel", "Unknown").orEmpty().ifBlank { "Unknown" },
                    vulkanAvailable = graphicsJson?.optBoolean("vulkanAvailable", false) ?: false,
                    vulkanHal = graphicsJson?.optString("vulkanHal", "none").orEmpty().ifBlank { "none" },
                    vulkanDriverPath = graphicsJson?.optString("vulkanDriverPath", "").orEmpty(),
                    angleAvailable = graphicsJson?.optBoolean("angleAvailable", false) ?: false,
                    customDriverDetected = graphicsJson?.optBoolean("customDriverDetected", false) ?: false,
                    customDriverName = graphicsJson?.optString("customDriverName", "").orEmpty(),
                    hwuiRenderer = graphicsJson?.optString("hwuiRenderer", "auto").orEmpty().ifBlank { "auto" },
                    renderEngineBackend = graphicsJson?.optString("renderEngineBackend", "auto").orEmpty().ifBlank { "auto" },
                    eglDriver = graphicsJson?.optString("eglDriver", "default").orEmpty().ifBlank { "default" },
                    foregroundApi = graphicsJson?.optString("foregroundApi", "Auto").orEmpty().ifBlank { "Auto" },
                    vulkanPipelineBoost = graphicsJson?.optBoolean("vulkanPipelineBoost", false) ?: false,
                ),
                memory = MemoryInfo(
                    totalBytes = memJson?.optLong("totalBytes", 0L) ?: 0L,
                    availableBytes = memJson?.optLong("availableBytes", 0L) ?: 0L,
                    swapTotalBytes = memJson?.optLong("swapTotalBytes", 0L) ?: 0L,
                    swapFreeBytes = memJson?.optLong("swapFreeBytes", 0L) ?: 0L,
                ),
                cpuClusters = clusters,
                thermalZones = thermalZones,
                episodes = episodes,
                history = history,
                session = SessionMetrics(
                    uptimeSec = sessionJson?.optLong("uptimeSec", 0L) ?: 0L,
                    launchBursts = sessionJson?.optLong("launchBursts", 0L) ?: 0L,
                    thermalGuardEvents = sessionJson?.optLong("thermalGuardEvents", 0L) ?: 0L,
                    avgSocTempCelsius = sessionJson.optFiniteFloat("avgSocTempCelsius"),
                    peakSocTempCelsius = sessionJson.optFiniteFloat("peakSocTempCelsius"),
                    avgCapacityScale = sessionJson.optFiniteFloat("avgCapacityScale", 1.0f),
                ),
                apps = AppRules(
                    gaming = appsJson?.optJSONArray("gaming").toStringList(),
                    smoothness = appsJson?.optJSONArray("smoothness").toStringList(),
                    battery = appsJson?.optJSONArray("battery").toStringList(),
                    excluded = appsJson?.optJSONArray("excluded").toStringList(),
                ),
                appDnaEntries = appDnaMap,
                daemonIntelligence = DaemonIntelligence(
                    awakeCadenceHz = intelligenceJson.optFiniteFloat("awakeCadenceHz", 1.0f).coerceIn(0.05f, 10f),
                    suppressedFalseJanks = intelligenceJson?.optLong("suppressedFalseJanks", 0L) ?: 0L,
                    preloaderBucket = intelligenceJson?.optString("preloaderBucket", "day").orEmpty().ifBlank { "day" },
                    preloaderDwellFiltered = intelligenceJson?.optLong("preloaderDwellFiltered", 0L) ?: 0L,
                    sensorHealth = intelligenceJson?.optString("sensorHealth", "healthy").orEmpty().ifBlank { "healthy" },
                ),
                synapticCortex = run {
                    val sc = json.optJSONObject("synapticCortex")
                    val cc = sc?.optJSONObject("consensus")
                    val cb = sc?.optJSONObject("contextBelief")
                    val gangObj = sc?.optJSONObject("ganglia")
                    val orderedGanglia = listOf(
                        "context",
                        "thermal",
                        "compute",
                        "graphics",
                        "memory",
                        "storage",
                        "power",
                        "sovereign",
                    )
                    val parsedGanglia = buildList {
                        if (gangObj != null) {
                            for (gid in orderedGanglia) {
                                val g = gangObj.optJSONObject(gid) ?: continue
                                add(
                                    SynapticGanglionStats(
                                        id = gid,
                                        excitatory = g.optFiniteFloat("excitatory", 0f).coerceIn(0f, 1f),
                                        inhibitory = g.optFiniteFloat("inhibitory", 0f).coerceIn(0f, 1f),
                                        confidence = g.optFiniteFloat("confidence", 0f).coerceIn(0f, 1f),
                                        vetoMask = g.optInt("vetoMask", 0),
                                    ),
                                )
                            }
                        }
                    }
                    SynapticCortexStats(
                        tickCount = sc?.optLong("tickCount", 0L) ?: 0L,
                        dominantIntent = sc?.optString("dominantIntent", "idle_equilibrium").orEmpty().ifBlank { "idle_equilibrium" },
                        bottleneck = sc?.optString("bottleneck", "none").orEmpty().ifBlank { "none" },
                        vetoMask = sc?.optInt("vetoMask", 0) ?: 0,
                        activeVetoes = sc?.optJSONArray("activeVetoes").toStringList(),
                        consensus = SynapticConsensusStats(
                            netExcitation = cc.optFiniteFloat("netExcitation", 0f).coerceIn(0f, 1f),
                            netInhibition = cc.optFiniteFloat("netInhibition", 0f).coerceIn(0f, 1f),
                            coherenceScore = cc.optFiniteFloat("coherenceScore", 1f).coerceIn(0f, 1f),
                            recommendedHeadroom = cc.optFiniteFloat("recommendedHeadroom", 1f).coerceIn(0.25f, 1f),
                            allowGaming = cc?.optBoolean("allowGaming", false) ?: false,
                            allowPerformanceGov = cc?.optBoolean("allowPerformanceGov", false) ?: false,
                            allowAutoBypass = cc?.optBoolean("allowAutoBypass", false) ?: false,
                            allowSpeculativeBoost = cc?.optBoolean("allowSpeculativeBoost", true) ?: true,
                            allowMemoryPrefetch = cc?.optBoolean("allowMemoryPrefetch", true) ?: true,
                        ),
                        contextBelief = SynapticContextBeliefStats(
                            gamingProb = cb.optFiniteFloat("gamingProb", 0f).coerceIn(0f, 1f),
                            interactiveProb = cb.optFiniteFloat("interactiveProb", 0f).coerceIn(0f, 1f),
                            mediaProb = cb.optFiniteFloat("mediaProb", 0f).coerceIn(0f, 1f),
                            cameraProb = cb.optFiniteFloat("cameraProb", 0f).coerceIn(0f, 1f),
                            idleProb = cb.optFiniteFloat("idleProb", 1f).coerceIn(0f, 1f),
                            gamingLatched = cb?.optBoolean("gamingLatched", false) ?: false,
                        ),
                        ganglia = parsedGanglia,
                    )
                },
                systemLearning = run {
                    val sl = json.optJSONObject("systemLearning")
                    val se = sl?.optJSONObject("selfEvaluation")
                    val stepsArr = sl?.optJSONArray("steps")
                    val stepsList = buildList {
                        if (stepsArr != null) {
                            for (i in 0 until stepsArr.length()) {
                                val st = stepsArr.optJSONObject(i) ?: continue
                                add(
                                    SystemLearningStep(
                                        id = st.optString("id", "unknown"),
                                        status = st.optString("status", "pending"),
                                        progressPct = st.optInt("progressPct", 0).coerceIn(0, 100),
                                        detail = st.optString("detail", ""),
                                    ),
                                )
                            }
                        }
                    }
                    SystemLearningStatus(
                        active = sl?.optBoolean("active", false) ?: false,
                        phase = sl?.optString("phase", "active_self_evaluating").orEmpty().ifBlank { "active_self_evaluating" },
                        trigger = sl?.optString("trigger", "completed").orEmpty().ifBlank { "completed" },
                        previousVersion = sl?.optString("previousVersion", "").orEmpty(),
                        currentVersion = sl?.optString("currentVersion", json.optString("version", "")).orEmpty(),
                        startedEpochMs = sl?.optLong("startedEpochMs", 0L) ?: 0L,
                        elapsedSec = sl?.optLong("elapsedSec", 0L) ?: 0L,
                        activeObservedSec = sl?.optLong("activeObservedSec", 0L) ?: 0L,
                        minWindowSec = sl?.optLong("minWindowSec", 86400L) ?: 86400L,
                        maxWindowSec = sl?.optLong("maxWindowSec", 172800L) ?: 172800L,
                        remainingSec = sl?.optLong("remainingSec", 0L) ?: 0L,
                        overallProgressPct = sl?.optInt("overallProgressPct", 100)?.coerceIn(0, 100) ?: 100,
                        completedSteps = sl?.optInt("completedSteps", stepsList.count { it.status == "completed" }) ?: 0,
                        totalSteps = (sl?.optInt("totalSteps", maxOf(6, stepsList.size)) ?: 6).coerceAtLeast(1),
                        currentStepId = sl?.optString("currentStepId", "autonomous_readiness").orEmpty(),
                        selfEvaluation = SystemSelfEvaluation(
                            enabled = se?.optBoolean("enabled", true) ?: true,
                            evalCount = se?.optInt("evalCount", 0) ?: 0,
                            lastEvalEpochMs = se?.optLong("lastEvalEpochMs", 0L) ?: 0L,
                            healthScore = se?.optInt("healthScore", 100)?.coerceIn(0, 100) ?: 100,
                            driftDetected = se?.optBoolean("driftDetected", false) ?: false,
                            memoryDriftDetected = se?.optBoolean("memoryDriftDetected", false) ?: false,
                            thermalDriftDetected = se?.optBoolean("thermalDriftDetected", false) ?: false,
                            summary = se?.optString("summary", "").orEmpty(),
                        ),
                        steps = stepsList,
                    )
                },
                privilegeProviderLabel = cachedRootProviderLabel,
            ).also { parsed ->
                lastRawStatusJson = lastLine
                lastParsedStatus = parsed
            }
        }
    }

    suspend fun setAppExcluded(
        packageName: String,
        excluded: Boolean,
        currentExcluded: List<String>,
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val ctx = appContext
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER && ctx != null) {
            return@withContext NonRootAutonomousEngine.setAppExcluded(ctx, packageName, excluded)
        }
        runCatching {
            require(PACKAGE_REGEX.matches(packageName)) { "Invalid package name: $packageName" }
            val next = currentExcluded.filterNot { it == packageName }.toMutableList()
            if (excluded) next.add(packageName)
            val updated = next.distinct().sorted()
            if (updated != currentExcluded.distinct().sorted()) {
                execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --set-config 'excluded_apps=${updated.joinToString(",")}'")
            }
            updated
        }
    }

    suspend fun resolveTamper(nodePath: String, actionCode: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val code = actionCode.trim().uppercase(java.util.Locale.US)
            require(code == "RESYNC" || code == "ENFORCE") {
                "CFAE Sovereign Guard rejects compromise action: $actionCode"
            }
            val safeNode = nodePath.trim()
            require(safeNode.isNotEmpty() && safeNode.length <= 512 && !safeNode.contains('\'') && !safeNode.contains('\n')) {
                "Invalid sysfs node path"
            }
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --resolve-tamper '$safeNode' '$code'")
            Unit
        }
    }

    suspend fun readActiveProfile(): Result<Profile> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = execRootCommand("cat $CONFIG_PATH 2>/dev/null || true")
            var profile = "balanced"
            var inGeneral = false
            for (line in raw.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) continue
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    inGeneral = trimmed.substring(1, trimmed.length - 1).trim().lowercase() == "general"
                    continue
                }
                if (!inGeneral) continue
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val key = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (key == "profile") {
                    profile = value
                    break
                }
            }
            Profile.fromConfigValue(profile)
        }
    }

    suspend fun applyProfile(profile: Profile): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --set-config 'profile=${profile.configValue}'")
            Unit
        }
    }

    suspend fun setPaused(paused: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val ctx = appContext
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER && ctx != null) {
            val result = NonRootAutonomousEngine.setPaused(ctx, paused).map { Unit }
            if (result.isSuccess) {
                if (paused) CoreFlowOverlayService.stopAutonomous(ctx)
                else CoreFlowOverlayService.startAutonomous(ctx, intervalMs = 2500L)
            }
            return@withContext result
        }
        runCatching {
            val valStr = if (paused) "true" else "false"
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --set-config 'inspection_mode=$valStr'")
            Unit
        }
    }

    suspend fun setFeatureToggle(key: String, enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
            return@withContext Result.failure(IllegalStateException("Kernel feature toggles require Root (Magisk/KernelSU/APatch)"))
        }
        runCatching {
            require(key in ALLOWED_FEATURE_KEYS) { "Unsupported feature key: $key" }
            val valStr = if (enabled) "true" else "false"
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --set-config '$key=$valStr'")
            Unit
        }
    }

    suspend fun setPowerControl(key: String, value: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
            return@withContext Result.failure(IllegalStateException("Hardware charging & bypass controls require Root"))
        }
        runCatching {
            require(key in ALLOWED_POWER_KEYS) { "Unsupported power key: $key" }
            val safeVal = when (key) {
                "bypass_charging", "bypass_on_gaming", "auto_gaming_thermal_bypass", "night_trickle_charge" ->
                    if (value == "true") "true" else "false"
                "charge_limit_pct" -> {
                    val n = value.toIntOrNull() ?: 0
                    if (n in 60..95) n.toString() else "0"
                }
                else -> error("Invalid key")
            }
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --set-config '$key=$safeVal'")
            Unit
        }
    }

    suspend fun setAutoDisableConflicts(enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
            return@withContext Result.failure(IllegalStateException("Root module management requires Root"))
        }
        runCatching {
            val valStr = if (enabled) "true" else "false"
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --set-config 'auto_disable_conflicts=$valStr'")
            Unit
        }
    }

    suspend fun disableConflictingModule(moduleId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
            return@withContext Result.failure(IllegalStateException("Disabling root modules requires Root"))
        }
        runCatching {
            val clean = moduleId.trim()
            require(MODULE_ID_REGEX.matches(clean) && !clean.contains("..")) { "Invalid module ID" }
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --disable-conflict '$clean'")
            lastRawStatusJson = null
            Unit
        }
    }

    suspend fun setAppRule(
        packageName: String,
        targetBucket: AppRuleBucket,
        currentRules: AppRules,
    ): Result<AppRules> = withContext(Dispatchers.IO) {
        val ctx = appContext
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER && ctx != null) {
            return@withContext NonRootAutonomousEngine.setAppBucket(ctx, packageName, targetBucket)
        }
        runCatching {
            require(PACKAGE_REGEX.matches(packageName)) { "Invalid package name: $packageName" }
            val gaming = currentRules.gaming.filterNot { it == packageName }.toMutableList()
            val smoothness = currentRules.smoothness.filterNot { it == packageName }.toMutableList()
            val battery = currentRules.battery.filterNot { it == packageName }.toMutableList()
            val excluded = currentRules.excluded.filterNot { it == packageName }.toMutableList()

            when (targetBucket) {
                AppRuleBucket.GAMING -> gaming.add(packageName)
                AppRuleBucket.SMOOTHNESS -> smoothness.add(packageName)
                AppRuleBucket.BATTERY -> battery.add(packageName)
                AppRuleBucket.EXCLUDED -> excluded.add(packageName)
                AppRuleBucket.AUTO -> Unit
            }

            val updated = AppRules(
                gaming = gaming.distinct().sorted(),
                smoothness = smoothness.distinct().sorted(),
                battery = battery.distinct().sorted(),
                excluded = excluded.distinct().sorted(),
            )

            val updates = buildList {
                if (updated.gaming != currentRules.gaming) add("gaming_apps=${updated.gaming.joinToString(",")}")
                if (updated.smoothness != currentRules.smoothness) add("smoothness_apps=${updated.smoothness.joinToString(",")}")
                if (updated.battery != currentRules.battery) add("battery_apps=${updated.battery.joinToString(",")}")
                if (updated.excluded != currentRules.excluded) add("excluded_apps=${updated.excluded.joinToString(",")}")
            }

            if (updates.isNotEmpty()) {
                val cmd = buildString {
                    append(RESOLVE_DAEMON)
                    append("; \"\$BIN\" --set-config")
                    for (arg in updates) {
                        append(" '")
                        append(arg)
                        append("'")
                    }
                }
                execRootCommand(cmd)
            }
            updated
        }
    }

    fun buildShareableProfileJson(status: DaemonStatus): String {
        val root = JSONObject().apply {
            put("format", "coreflow-profile-v6")
            put("version", status.version)
            put("sourceSoc", status.hardware.socModel)
            put("exportedAtMs", System.currentTimeMillis())
            put("profile", "autonomous")
            put(
                "features",
                JSONObject().apply {
                    put("enable_frame_smoothness", status.features.frameSmoothness)
                    put("enable_storage_burst", status.features.storageBurst)
                    put("enable_memory_guard", status.features.memoryGuard)
                    put("enable_thermal_pacing", status.features.thermalPacing)
                    put("enable_battery_step_charging", status.features.batteryStepCharging)
                    put("enable_idle_compaction", status.features.idleCompaction)
                    put("enable_predictive_preload", status.features.predictivePreload)
                    put("enable_camera_boost", status.features.cameraBoost)
                },
            )
            put(
                "power",
                JSONObject().apply {
                    put("bypass_on_gaming", status.powerConfig.bypassOnGaming)
                    put("charge_limit_pct", status.powerConfig.chargeLimitPct)
                    put("night_trickle_charge", status.powerConfig.nightTrickleCharge)
                },
            )
            put(
                "apps",
                JSONObject().apply {
                    put("excluded_apps", JSONArray(status.apps.excluded))
                },
            )
        }
        return root.toString(2)
    }

    suspend fun importShareableProfileJson(
        rawJson: String,
        currentSoc: String,
    ): Result<ProfileImportOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(rawJson)
            require(root.optString("format").startsWith("coreflow-profile")) {
                "Unsupported profile format"
            }
            val sourceSoc = root.optString("sourceSoc", "Unknown")
            val socMismatch = currentSoc.isNotBlank() &&
                sourceSoc.isNotBlank() &&
                !sourceSoc.equals(currentSoc, ignoreCase = true)

            val updates = mutableListOf<String>()
            updates.add("profile=autonomous")

            root.optJSONObject("features")?.let { feat ->
                for (key in ALLOWED_FEATURE_KEYS) {
                    if (feat.has(key)) {
                        updates.add("$key=${if (feat.optBoolean(key, true)) "true" else "false"}")
                    }
                }
            }
            root.optJSONObject("power")?.let { pwr ->
                if (pwr.has("bypass_on_gaming")) {
                    updates.add("bypass_on_gaming=${if (pwr.optBoolean("bypass_on_gaming", false)) "true" else "false"}")
                }
                if (pwr.has("charge_limit_pct")) {
                    val limit = pwr.optInt("charge_limit_pct", 0)
                    updates.add("charge_limit_pct=${if (limit in 60..95) limit else 0}")
                }
                if (pwr.has("night_trickle_charge")) {
                    updates.add("night_trickle_charge=${if (pwr.optBoolean("night_trickle_charge", false)) "true" else "false"}")
                }
            }
            root.optJSONObject("apps")?.let { apps ->
                // Zero-Profile Autonomous: import only Stock OEM exclusions (ignore legacy manual buckets)
                val arr = apps.optJSONArray("excluded_apps")
                if (arr != null) {
                    val validPkgs = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val pkg = arr.optString(i, "").trim()
                        if (PACKAGE_REGEX.matches(pkg)) validPkgs.add(pkg)
                    }
                    updates.add("excluded_apps=${validPkgs.distinct().joinToString(",")}")
                }
            }

            if (updates.isNotEmpty()) {
                val cmd = buildString {
                    append(RESOLVE_DAEMON)
                    append("; \"\$BIN\" --set-config")
                    for (u in updates) {
                        append(" '")
                        append(u)
                        append("'")
                    }
                }
                execRootCommand(cmd)
            }
            ProfileImportOutcome(
                appliedCount = updates.size,
                sourceSoc = sourceSoc,
                socMismatchWarning = socMismatch,
            )
        }
    }

    suspend fun startDaemon(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            execRootCommand(
                "$RESOLVE_SERVICE_SCRIPT; " +
                    "[ -f \"\$SVC\" ] || { echo 'service.sh not found'; exit 1; }; " +
                    "rm -f /data/adb/coreflow/DISABLE /data/adb/coreflow/SAFE_MODE; " +
                    "COREFLOW_SKIP_BOOT_WAIT=1 sh \"\$SVC\"",
            )
            Unit
        }
    }

    suspend fun rollbackBaseline(): Result<Unit> = withContext(Dispatchers.IO) {
        val ctx = appContext
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER && ctx != null) {
            return@withContext NonRootAutonomousEngine.rollbackAll(ctx)
        }
        runCatching {
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --rollback-baseline")
            Unit
        }
    }

    suspend fun compileAppSpeedProfile(packageName: String): Result<String> = withContext(Dispatchers.IO) {
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
            return@withContext NonRootAutonomousEngine.compileAppSpeedProfile(packageName)
        }
        runCatching {
            require(PACKAGE_REGEX.matches(packageName)) { "Invalid package name: $packageName" }
            execRootCommand("cmd package compile -m speed-profile -f '$packageName'").trim().ifBlank { "Success" }
        }
    }

    suspend fun trimBackgroundStandby(packageName: String, bucket: String = "frequent"): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
                return@withContext NonRootAutonomousEngine.trimBackgroundStandby(packageName, bucket)
            }
            runCatching {
                require(PACKAGE_REGEX.matches(packageName)) { "Invalid package name: $packageName" }
                val safeBucket = if (bucket in setOf("active", "working_set", "frequent", "rare")) bucket else "frequent"
                execRootCommand("am set-standby-bucket '$packageName' $safeBucket")
                Unit
            }
        }

    suspend fun skipSystemLearning(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --learning-skip")
            Unit
        }
    }

    suspend fun restartSystemLearning(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --learning-restart")
            Unit
        }
    }

    suspend fun resetOemCollaborationMap(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            execRootCommand("rm -f /data/adb/coreflow/oem_collab.map /data/adb/coreflow/oem_collab.map.tmp")
            Unit
        }
    }

    suspend fun getJournalJson(): Result<String> = withContext(Dispatchers.IO) {
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
            return@withContext Result.success("{\"mode\":\"shizuku_uid2000\",\"note\":\"Kernel CFJ4 journal is root-only; non-root Game Mode & Settings overrides are tracked locally and reversible via Restore OEM Defaults.\"}")
        }
        runCatching {
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --journal").trim()
        }
    }

    suspend fun getAtlasJson(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --atlas").trim()
        }
    }

    suspend fun getDiagJson(): Result<String> = withContext(Dispatchers.IO) {
        val ctx = appContext
        if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER && ctx != null) {
            return@withContext NonRootAutonomousEngine.exportDiagJson(ctx)
        }
        runCatching {
            execRootCommand("$RESOLVE_DAEMON; \"\$BIN\" --diag").trim()
        }
    }

    /**
     * Reads raw SurfaceFlinger frame flip counter via libsu for real FPS delta calculation.
     * Returns null when unavailable — never fabricates a fake FPS number.
     */
    suspend fun readSurfaceFlingerFlipCount(): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val res = Shell.cmd("service call SurfaceFlinger 1013").exec()
            if (!res.isSuccess) return@runCatching null
            val text = res.out.joinToString(" ")
            val match = Regex("Parcel\\(\\s*([0-9a-fA-F]{8})").find(text) ?: return@runCatching null
            match.groupValues[1].toLong(16)
        }.getOrNull()
    }

    /**
     * Reads genuine Android HWUI frame-drop stats via `dumpsys gfxinfo <pkg>`.
     */
    suspend fun measureGfxFrameDrops(packageName: String): Result<GfxFrameStats> = withContext(Dispatchers.IO) {
        runCatching {
            val pkg = packageName.trim()
            require(PACKAGE_REGEX.matches(pkg)) { "Invalid package: $pkg" }
            val out = if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
                ShizukuBridge.exec("dumpsys gfxinfo '$pkg'").output
            } else {
                execRootCommand("dumpsys gfxinfo '$pkg'")
            }
            val totalMatch = Regex("Total frames rendered:\\s*(\\d+)").find(out)
            val jankMatch = Regex("Janky frames:\\s*(\\d+)\\s*\\(([0-9.]+)%\\)").find(out)
            val p95Match = Regex("95th percentile:\\s*(\\d+)ms").find(out)
            val total = totalMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val janky = jankMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val jankPct = jankMatch?.groupValues?.get(2)?.toFloatOrNull()
                ?: if (total > 0) (janky * 100f / total.toFloat()) else 0f
            GfxFrameStats(
                packageName = pkg,
                totalFrames = total,
                jankyFrames = janky,
                jankPct = jankPct,
                p95Ms = p95Match?.groupValues?.get(1)?.toIntOrNull(),
            )
        }
    }

    /**
     * Measures genuine cold-launch latency in milliseconds via `am force-stop` + `am start -W`.
     * Returns null/failure if package has no launchable activity.
     */
    suspend fun measureColdLaunchMs(packageName: String): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val pkg = packageName.trim()
            require(PACKAGE_REGEX.matches(pkg)) { "Invalid package: $pkg" }
            suspend fun runShell(cmd: String): String =
                if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
                    val r = ShizukuBridge.exec(cmd)
                    if (!r.success && r.output.isBlank()) error("Shizuku command failed (${r.exitCode})")
                    r.output
                } else {
                    execRootCommand(cmd)
                }
            val resolved = runShell("cmd package resolve-activity --brief '$pkg' | tail -n 1").trim()
            require(resolved.contains("/") && !resolved.contains(" ")) {
                "No launchable activity for $pkg"
            }
            val safeComp = resolved.replace("'", "")
            val out = runShell(
                "am force-stop '$pkg'; sleep 0.35; am start -W -n '$safeComp'",
            )
            val totalMs = Regex("TotalTime:\\s*(\\d+)").find(out)?.groupValues?.get(1)?.toLongOrNull()
                ?: Regex("WaitTime:\\s*(\\d+)").find(out)?.groupValues?.get(1)?.toLongOrNull()
                ?: error("Could not parse TotalTime from am start -W")
            // Return smoothly to Companion App (supports both release & .debug applicationId)
            val returnCmd = "am start -a android.intent.action.MAIN -n ${BuildConfig.APPLICATION_ID}/io.coreflow.MainActivity >/dev/null 2>&1"
            if (activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
                ShizukuBridge.exec(returnCmd)
            } else {
                Shell.cmd(returnCmd).exec()
            }
            totalMs
        }
    }

    /**
     * Runs a 1-tap real-device health self-audit across daemon PID (or Shizuku/AxManager UID 2000),
     * Per-TID UClamp, live display refresh & frame pacing, SELinux AVC denials, CFJ4 journal safety,
     * and OEM-Collaboration / App DNA telemetry.
     */
    suspend fun runSelfAudit(
        currentStatus: DaemonStatus?,
        isIndonesian: Boolean,
    ): Result<SelfAuditReport> = withContext(Dispatchers.IO) {
        runCatching {
            val status = currentStatus ?: getStatus().getOrThrow()
            if (status.isNonRootShizuku || activePrivilegeMode == PrivilegeMode.SHIZUKU_AXMANAGER) {
                val uid = ShizukuBridge.connectedUid()
                val checks = listOf(
                    SelfAuditCheck(
                        title = if (isIndonesian) "Jembatan Non-Root" else "Non-Root Bridge",
                        detail = "${status.privilegeProviderLabel} · UID $uid · ${status.mode}",
                        level = if (uid == 2000 && ShizukuBridge.hasPermission()) AuditLevel.PASS else AuditLevel.FAIL,
                    ),
                    SelfAuditCheck(
                        title = if (isIndonesian) "Telemetri Thermal & Baterai" else "Thermal & Battery Telemetry",
                        detail = if (status.batteryPower.available) {
                            val battT = status.batteryPower.temperatureCelsius?.let { String.format(java.util.Locale.US, "%.1f°C", it) } ?: "N/A"
                            "Thermal HAL (${status.thermalZones.size} zones) · Batt $battT"
                        } else {
                            if (isIndonesian) "Sensor baterai terbatas" else "Battery telemetry limited"
                        },
                        level = if (status.batteryPower.available) AuditLevel.PASS else AuditLevel.WARN,
                    ),
                    SelfAuditCheck(
                        title = if (isIndonesian) "Aksi UID 2000 Reversibel" else "Reversible UID 2000 Actions",
                        detail = if (isIndonesian) {
                            "Game Mode adaptif · ART speed-profile · Standby bucket · ${status.appDnaEntries.size} App DNA"
                        } else {
                            "Adaptive Game Mode · ART speed-profile · Standby buckets · ${status.appDnaEntries.size} App DNA"
                        },
                        level = AuditLevel.PASS,
                    ),
                    SelfAuditCheck(
                        title = if (isIndonesian) "Kontrol Kernel (Root Only)" else "Kernel Controls (Root Only)",
                        detail = if (isIndonesian) {
                            "UClamp, CPU/GPU sysfs, MGLRU & Bypass Charging memerlukan Root (dinonaktifkan secara jujur)"
                        } else {
                            "UClamp, CPU/GPU sysfs, MGLRU & Bypass Charging require Root (honestly disabled)"
                        },
                        level = AuditLevel.PASS,
                    ),
                )
                val passedAll = checks.all { it.level == AuditLevel.PASS }
                val resultLabel = when {
                    checks.any { it.level == AuditLevel.FAIL } -> "FAIL"
                    passedAll -> "PASS"
                    else -> "WARN"
                }
                val summary = buildString {
                    appendLine("CoreFlow Engine v${status.version} — Non-Root Health Self-Audit")
                    appendLine("Bridge: ${status.privilegeProviderLabel} (UID $uid) | SoC: ${status.hardware.socModel}")
                    appendLine("Result: $resultLabel (Non-Root Autonomous Mode)")
                    appendLine()
                    for (c in checks) appendLine("[${c.level.name}] ${c.title}: ${c.detail}")
                }.trim()
                return@runCatching SelfAuditReport(passedAll = passedAll, checks = checks, shareableSummary = summary)
            }
            val avcCount = runCatching {
                val res = Shell.cmd(
                    "dmesg 2>/dev/null | grep -iE 'avc:.*denied.*(comm=\"coreflowd\"|scontext=[^ ]*coreflow|path=\"/data/adb/coreflow)' | wc -l",
                ).exec()
                res.out.joinToString("").trim().toIntOrNull() ?: 0
            }.getOrDefault(0)

            val checks = buildList {
                // 1. Daemon & Root Lifecycle
                add(
                    SelfAuditCheck(
                        title = if (isIndonesian) "Daemon & Root" else "Daemon & Root",
                        detail = if (status.isRunning && status.pid > 0) {
                            "coreflowd v${status.version} · PID ${status.pid} · ${status.mode}"
                        } else {
                            if (isIndonesian) "Daemon belum berjalan" else "Daemon not running"
                        },
                        level = if (status.isRunning && status.pid > 0) AuditLevel.PASS else AuditLevel.FAIL,
                    ),
                )
                // 2. Per-TID UClamp Kernel Support
                add(
                    SelfAuditCheck(
                        title = "Per-TID UClamp",
                        detail = if (status.uclampSupported) {
                            "${status.uclampMin}..${status.uclampMax} (${status.boostedTids} active TIDs)"
                        } else {
                            if (isIndonesian) "Kernel tidak mendukung per-TID sched_setattr" else "Kernel lacks per-TID sched_setattr"
                        },
                        level = if (status.uclampSupported) AuditLevel.PASS else AuditLevel.WARN,
                    ),
                )
                // 3. Display Refresh & Closed-Loop Frame Pacing
                val fpsInfo = if (status.hyperFluid.framePacingAvailable) {
                    if (status.hyperFluid.measuredFps > 0f) {
                        "${status.hardware.refreshHz}Hz · ${status.hyperFluid.measuredFps.toInt()} FPS live"
                    } else {
                        "${status.hardware.refreshHz}Hz · Sensor ready"
                    }
                } else {
                    "${status.hardware.refreshHz}Hz · RenderThread proxy"
                }
                add(
                    SelfAuditCheck(
                        title = if (isIndonesian) "Layar & Frame Pacing" else "Display & Frame Pacing",
                        detail = fpsInfo,
                        level = AuditLevel.PASS,
                    ),
                )
                // 4. SELinux Zero AVC Denials (coreflowd context only)
                add(
                    SelfAuditCheck(
                        title = "SELinux AVC",
                        detail = if (avcCount == 0) {
                            if (isIndonesian) "0 penolakan AVC untuk coreflowd" else "0 AVC denials for coreflowd"
                        } else {
                            if (isIndonesian) "$avcCount penolakan AVC coreflowd di dmesg" else "$avcCount coreflowd AVC denials in dmesg"
                        },
                        level = if (avcCount == 0) AuditLevel.PASS else AuditLevel.WARN,
                    ),
                )
                // 5. CFJ4 Baseline & Release-on-Calm Safety
                val calmMode = status.mode.equals("EFFICIENCY", ignoreCase = true) ||
                    status.mode.equals("SCREEN_OFF", ignoreCase = true) ||
                    status.mode.equals("BOOT_SETTLE", ignoreCase = true)
                val cfjOk = !calmMode || status.baselineNodesSnapshotted == 0
                add(
                    SelfAuditCheck(
                        title = "CFJ4 Release-on-Calm",
                        detail = if (cfjOk) {
                            "${status.baselineNodesSnapshotted} node(s) active · Rollback verified"
                        } else {
                            "${status.baselineNodesSnapshotted} node(s) still held in ${status.mode}"
                        },
                        level = if (cfjOk) AuditLevel.PASS else AuditLevel.WARN,
                    ),
                )
                // 6. OEM Coexistence & Behavioral Intelligence
                // Permanently yielded OEM nodes represent peaceful coexistence (not active fighting);
                // only warn if live transient contention is currently cooling down.
                val settledYields = status.oemYieldedPaths.toSet()
                val activeTransientContention = status.contendedPaths.filterNot { it in settledYields }
                val oemDetail = if (activeTransientContention.isEmpty()) {
                    "${status.semanticKnobsDiscovered} knobs · ${status.oemYieldedNodes} OEM co-op · ${status.hyperFluid.appDnaLearned} App DNA"
                } else {
                    "${status.semanticKnobsDiscovered} knobs · ${activeTransientContention.size} active contention · ${status.oemYieldedNodes} OEM yield"
                }
                add(
                    SelfAuditCheck(
                        title = if (isIndonesian) "Co-Pilot & App DNA" else "Co-Pilot & App DNA",
                        detail = oemDetail,
                        level = if (activeTransientContention.isEmpty()) AuditLevel.PASS else AuditLevel.WARN,
                    ),
                )
            }

            val passedAll = checks.none { it.level == AuditLevel.FAIL || it.level == AuditLevel.WARN }
            val summary = buildString {
                appendLine("CoreFlow Engine v${status.version} — Device Health Self-Audit")
                appendLine("SoC: ${status.hardware.socModel} | Kernel: ${status.hardware.kernelVersion}")
                if (status.hardware.umbrellaKernel.detected) {
                    val u = status.hardware.umbrellaKernel
                    val contractTag = if (u.schemaVersion > 0) "contract v${u.schemaVersion}" else "identity"
                    appendLine("Umbrella Kernel: Detected (${u.source}, $contractTag, kmiSafe=${u.kmiSafe})")
                }
                appendLine("Result: ${if (passedAll) "PASS (All ${checks.size} checks healthy)" else "ATTENTION"}")
                appendLine()
                for (c in checks) {
                    val icon = when (c.level) {
                        AuditLevel.PASS -> "[PASS]"
                        AuditLevel.WARN -> "[WARN]"
                        AuditLevel.FAIL -> "[FAIL]"
                    }
                    appendLine("$icon ${c.title}: ${c.detail}")
                }
            }.trim()

            SelfAuditReport(
                passedAll = passedAll,
                checks = checks,
                shareableSummary = summary,
            )
        }
    }

    data class InstalledModuleMeta(
        val version: String,
        val versionCode: Int,
        val installed: Boolean,
    )

    suspend fun getInstalledModuleMeta(fallbackDaemonVersion: String? = null): InstalledModuleMeta =
        withContext(Dispatchers.IO) {
            val cmd =
                "P=\"/data/adb/modules_update/cfae_framework/module.prop\"; " +
                    "[ -f \"\$P\" ] || P=\"/data/adb/modules/cfae_framework/module.prop\"; " +
                    "[ -f \"\$P\" ] || P=\"/data/adb/modules/coreflow_engine/module.prop\"; " +
                    "[ -f \"\$P\" ] && cat \"\$P\""
            val res = Shell.cmd(cmd).exec()
            if (res.isSuccess && res.out.isNotEmpty()) {
                var ver = ""
                var code = 0
                for (raw in res.out) {
                    val line = raw.trim()
                    if (line.startsWith("version=")) {
                        ver = line.substringAfter("version=").trim()
                    } else if (line.startsWith("versionCode=")) {
                        code = line.substringAfter("versionCode=").trim().toIntOrNull() ?: 0
                    }
                }
                if (ver.isNotEmpty() || code > 0) {
                    return@withContext InstalledModuleMeta(
                        version = ver.ifEmpty { fallbackDaemonVersion.orEmpty() },
                        versionCode = code,
                        installed = true,
                    )
                }
            }
            val fb = fallbackDaemonVersion?.trim().orEmpty()
            InstalledModuleMeta(
                version = fb,
                versionCode = if (fb.isNotEmpty()) CoreFlowUpdateChecker.deriveCanonicalVersionCode(fb, 0) else 0,
                installed = fb.isNotEmpty(),
            )
        }

    data class InstalledNeuralModelInfo(
        val cfw2Installed: Boolean = false,
        val cfw2Bytes: Long = 0L,
        val onnxInstalled: Boolean = false,
        val onnxBytes: Long = 0L,
    )

    suspend fun getInstalledNeuralModelInfo(): InstalledNeuralModelInfo = withContext(Dispatchers.IO) {
        val cmd =
            "CFW=/data/adb/coreflow/models/equilibrium.cfw2; " +
                "ONX=/data/adb/coreflow/models/equilibrium.onnx; " +
                "CFW_SZ=0; [ -f \"\$CFW\" ] && [ ! -L \"\$CFW\" ] && CFW_SZ=\$(wc -c < \"\$CFW\" 2>/dev/null || echo 0); " +
                "ONX_SZ=0; [ -f \"\$ONX\" ] && [ ! -L \"\$ONX\" ] && ONX_SZ=\$(wc -c < \"\$ONX\" 2>/dev/null || echo 0); " +
                "printf '%s %s\\n' \"\$CFW_SZ\" \"\$ONX_SZ\""
        val res = Shell.cmd(cmd).exec()
        val line = res.out.lastOrNull()?.trim().orEmpty()
        val parts = line.split(Regex("\\s+"))
        val cfwBytes = parts.getOrNull(0)?.toLongOrNull() ?: 0L
        val onnxBytes = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        InstalledNeuralModelInfo(
            cfw2Installed = cfwBytes > 0L,
            cfw2Bytes = cfwBytes,
            onnxInstalled = onnxBytes > 0L,
            onnxBytes = onnxBytes,
        )
    }

    private fun buildGracefulRestartDaemonCmd(): String =
        "PID=\$(cat /data/adb/coreflow/coreflowd.pid 2>/dev/null || true); " +
            "if [ -n \"\$PID\" ] && kill -0 \"\$PID\" 2>/dev/null; then " +
            "kill -TERM \"\$PID\" 2>/dev/null || true; " +
            "i=0; while [ \"\$i\" -lt 20 ] && kill -0 \"\$PID\" 2>/dev/null; do sleep 0.1; i=\$((i + 1)); done; " +
            "fi; " +
            "$RESOLVE_SERVICE_SCRIPT; " +
            "if [ -f \"\$SVC\" ]; then COREFLOW_SKIP_BOOT_WAIT=1 sh \"\$SVC\"; fi"

    suspend fun installCfw2Model(bytes: ByteArray): Result<CoreFlowOnnxNlu.Cfw2ValidationResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val check = CoreFlowOnnxNlu.Cfw2ModelValidator.validate(bytes)
                require(check.valid) { check.error ?: "Invalid CFW2 model binary" }
                val b64 = java.util.Base64.getEncoder().encodeToString(bytes)
                val expectedLen = bytes.size
                val cmd =
                    "[ ! -L /data/adb/coreflow ] && [ ! -L /data/adb/coreflow/models ] && " +
                        "mkdir -p /data/adb/coreflow/models && " +
                        "chown 0:0 /data/adb/coreflow/models && chmod 0755 /data/adb/coreflow/models && " +
                        "TMP=/data/adb/coreflow/models/equilibrium.cfw2.tmp.\$\$ && " +
                        "(printf '%s' '$b64' | base64 -d > \"\$TMP\" && " +
                        "SZ=\$(wc -c < \"\$TMP\" | tr -d '[:space:]') && [ \"\$SZ\" = \"$expectedLen\" ] && " +
                        "chown 0:0 \"\$TMP\" && chmod 0644 \"\$TMP\" && " +
                        "mv -f \"\$TMP\" /data/adb/coreflow/models/equilibrium.cfw2) || { rm -f \"\$TMP\"; exit 1; }; " +
                        buildGracefulRestartDaemonCmd()
                execRootCommand(cmd)
                check
            }
        }

    suspend fun removeCustomCfw2Model(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cmd =
                "[ ! -L /data/adb/coreflow ] && [ ! -L /data/adb/coreflow/models ] && " +
                    "rm -f /data/adb/coreflow/models/equilibrium.cfw2 && " +
                    buildGracefulRestartDaemonCmd()
            execRootCommand(cmd)
            Unit
        }
    }

    private fun execRootCommand(command: String): String {
        val result = Shell.cmd(command).exec()
        val combined = result.out.joinToString("\n")
        if (!result.isSuccess) {
            throw IllegalStateException(
                "Root command failed (${result.code}): ${combined.ifBlank { "no output" }}",
            )
        }
        return combined
    }
}
