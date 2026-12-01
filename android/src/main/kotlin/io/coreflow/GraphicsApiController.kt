package io.coreflow

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * GraphicsApiController: Safe, dynamic, zero-bootloop Android Graphics API manager
 * for CoreFlow Engine (Vulkan / SkiaVK / ANGLE / Updatable GPU Driver / Custom Turnip Inspector).
 *
 * Safety invariants:
 * - Never modifies /system or system.prop (zero bootloop surface).
 * - Runtime HWUI renderer toggles reset automatically on reboot unless re-applied.
 * - ANGLE & SkiaVK actions are strictly fail-closed behind real hardware capability probes.
 * - Every per-app & global setting is 100% reversible via 1-tap resetGraphicsStackToStock().
 */
object GraphicsApiController {

    private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    enum class AppGraphicsMode(val label: String, val shortLabel: String) {
        DEFAULT("System Default", "Auto"),
        ANGLE_VULKAN("ANGLE (Vulkan)", "ANGLE"),
        NATIVE_GLES("Native OpenGL ES", "GLES"),
        UPDATABLE_DRIVER("Updatable GPU Driver", "GameDrv"),
    }

    data class GraphicsStackState(
        val gpuVendor: String = "Unknown",
        val gpuModel: String = "Unknown",
        val vulkanAvailable: Boolean = false,
        val vulkanVersion: String = "Unavailable",
        val vulkanHal: String = "none",
        val angleAvailable: Boolean = false,
        val angleGlobalEnabled: Boolean = false,
        val anglePerAppMap: Map<String, String> = emptyMap(),
        val hwuiRenderer: String = "auto",
        val renderEngineBackend: String = "auto",
        val updatableDriverSupported: Boolean = false,
        val updatableDriverOptInApps: Set<String> = emptySet(),
        val customDriverDetected: Boolean = false,
        val customDriverName: String = "",
        val customDriverSource: String = "Stock OEM",
        val shaderCacheSizeText: String = "--",
        val inspectedAtMs: Long = 0L,
    )

    private fun runRoot(cmd: String): Shell.Result = Shell.cmd(cmd).exec()

    private fun sanitizeLine(lines: List<String>): String =
        lines.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: ""

    private fun parseVulkanVersion(featureLines: List<String>): String {
        // Example: feature:android.hardware.vulkan.version=4198400 (0x401000 = 1.1.0, 0x403000 = 1.3.0, 0x404000 = 1.4.0)
        val raw = featureLines.firstOrNull { it.contains("android.hardware.vulkan.version=") }
            ?.substringAfter("android.hardware.vulkan.version=")
            ?.trim()
            ?.toIntOrNull()
            ?: return "Unavailable"
        val major = (raw ushr 22) and 0x7F
        val minor = (raw ushr 12) and 0x3FF
        val patch = raw and 0xFFF
        return if (major > 0) "Vulkan $major.$minor.$patch" else "Vulkan (0x${raw.toString(16)})"
    }

    private fun inferVendor(model: String, hal: String): String {
        val m = model.lowercase()
        val h = hal.lowercase()
        return when {
            m.contains("adreno") || h.contains("adreno") || h.contains("turnip") || h.contains("freedreno") -> "Qualcomm Adreno"
            m.contains("immortalis") || m.contains("mali") || h.contains("mali") -> "ARM Mali / Immortalis"
            m.contains("xclipse") || h.contains("xclipse") || h.contains("samsung") -> "Samsung Xclipse"
            m.contains("powervr") || h.contains("powervr") -> "Imagination PowerVR"
            else -> "Unknown"
        }
    }

    suspend fun inspectGraphicsStack(daemonGraphics: CoreFlowManager.GraphicsTelemetry? = null): GraphicsStackState =
        withContext(Dispatchers.IO) {
            val script = """
                echo "VK_HAL=$(getprop ro.hardware.vulkan 2>/dev/null)"
                echo "HWUI=$(getprop debug.hwui.renderer 2>/dev/null)"
                echo "RE=$(getprop debug.renderengine.backend 2>/dev/null)"
                echo "GPU_MODEL=$(cat /sys/class/kgsl/kgsl-3d0/gpu_model 2>/dev/null | head -n 1)"
                echo "ANGLE_PROP=$(getprop ro.gfx.angle.supported 2>/dev/null)"
                if [ -f /vendor/lib64/egl/libEGL_angle.so ] || [ -f /system/lib64/libEGL_angle.so ] || [ -d /system_ext/priv-app/ANGLE ] || [ -d /system/priv-app/ANGLE ]; then
                    echo "ANGLE_BIN=1"
                else
                    echo "ANGLE_BIN=0"
                fi
                echo "ANGLE_ALL=$(settings get global angle_gl_driver_all_angle 2>/dev/null)"
                echo "ANGLE_PKGS=$(settings get global angle_gl_driver_selection_pkgs 2>/dev/null)"
                echo "ANGLE_VALS=$(settings get global angle_gl_driver_selection_values 2>/dev/null)"
                echo "UPD_ALL=$(settings get global updatable_driver_all_apps 2>/dev/null)"
                echo "UPD_OPTIN=$(settings get global updatable_driver_production_opt_in_apps 2>/dev/null)"
                echo "UPD_DRV_PKG=$(getprop ro.gfx.driver.0 2>/dev/null)"
                VK_FEAT=$(pm list features 2>/dev/null | grep 'android.hardware.vulkan.version' | head -n 1)
                echo "VK_FEAT=${'$'}VK_FEAT"
                CUSTOM_MOD=""
                for d in /data/adb/modules/*; do
                    [ -d "${'$'}d" ] || continue
                    [ -f "${'$'}d/disable" ] && continue
                    bn=$(basename "${'$'}d")
                    case "$(echo "${'$'}bn" | tr 'A-Z' 'a-z')" in
                        *turnip*|*adreno*|*vulkan_driver*|*gpu_driver*)
                            CUSTOM_MOD="${'$'}bn"
                            break
                            ;;
                    esac
                done
                echo "CUSTOM_MOD=${'$'}CUSTOM_MOD"
                CACHE_KB=$(du -sk /data/user_de/0/*/code_cache/*shader* /data/data/*/code_cache/*shader* 2>/dev/null | awk '{s+=$1} END {print s+0}')
                echo "CACHE_KB=${'$'}CACHE_KB"
            """.trimIndent()

            val res = runRoot(script)
            val kv = mutableMapOf<String, String>()
            for (line in res.out) {
                val idx = line.indexOf('=')
                if (idx > 0) {
                    val k = line.substring(0, idx).trim()
                    val v = line.substring(idx + 1).trim()
                    kv[k] = if (v == "null") "" else v
                }
            }

            val vkHal = kv["VK_HAL"].orEmpty().ifEmpty { daemonGraphics?.vulkanHal.orEmpty().ifEmpty { "none" } }
            val vkFeatLine = kv["VK_FEAT"].orEmpty()
            val vkVersion = if (vkFeatLine.isNotEmpty()) parseVulkanVersion(listOf(vkFeatLine))
                else if (daemonGraphics?.vulkanAvailable == true || vkHal != "none") "Vulkan Ready" else "Unavailable"
            val vkAvail = vkVersion != "Unavailable" || vkHal != "none" || (daemonGraphics?.vulkanAvailable == true)

            val gpuModel = kv["GPU_MODEL"].orEmpty()
                .ifEmpty { daemonGraphics?.gpuModel.orEmpty() }
                .ifEmpty { "System GPU" }
            val gpuVendor = daemonGraphics?.gpuVendor?.takeIf { it != "Unknown" && it.isNotBlank() }
                ?: inferVendor(gpuModel, vkHal)

            val angleAvail = kv["ANGLE_BIN"] == "1" ||
                kv["ANGLE_PROP"]?.lowercase() in setOf("true", "1") ||
                (daemonGraphics?.angleAvailable == true)
            val angleAll = kv["ANGLE_ALL"] == "1"

            val anglePkgs = kv["ANGLE_PKGS"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val angleVals = kv["ANGLE_VALS"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val angleMap = buildMap<String, String> {
                for (i in anglePkgs.indices) {
                    if (i < angleVals.size) put(anglePkgs[i], angleVals[i])
                }
            }

            val updOptIn = kv["UPD_OPTIN"].orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            val updDriverPkg = kv["UPD_DRV_PKG"].orEmpty()
            val updSupported = updDriverPkg.isNotEmpty() || updOptIn.isNotEmpty() || kv["UPD_ALL"].orEmpty().isNotEmpty()

            val customMod = kv["CUSTOM_MOD"].orEmpty()
                .ifEmpty { daemonGraphics?.customDriverName.orEmpty() }
            val customDetected = customMod.isNotEmpty() || (daemonGraphics?.customDriverDetected == true)
            val customSource = when {
                customMod.isNotEmpty() -> "Module: $customMod"
                updDriverPkg.isNotEmpty() -> "Updatable: $updDriverPkg"
                else -> "Stock OEM ($vkHal)"
            }

            val cacheKb = kv["CACHE_KB"]?.toLongOrNull() ?: 0L
            val cacheText = when {
                cacheKb >= 1024L -> String.format(java.util.Locale.US, "%.1f MB", cacheKb / 1024.0)
                cacheKb > 0L -> "$cacheKb KB"
                else -> "Clean (0 KB)"
            }

            GraphicsStackState(
                gpuVendor = gpuVendor,
                gpuModel = gpuModel,
                vulkanAvailable = vkAvail,
                vulkanVersion = vkVersion,
                vulkanHal = vkHal,
                angleAvailable = angleAvail,
                angleGlobalEnabled = angleAll,
                anglePerAppMap = angleMap,
                hwuiRenderer = kv["HWUI"].orEmpty().ifEmpty { daemonGraphics?.hwuiRenderer ?: "auto" },
                renderEngineBackend = kv["RE"].orEmpty().ifEmpty { daemonGraphics?.renderEngineBackend ?: "auto" },
                updatableDriverSupported = updSupported,
                updatableDriverOptInApps = updOptIn,
                customDriverDetected = customDetected,
                customDriverName = customMod,
                customDriverSource = customSource,
                shaderCacheSizeText = cacheText,
                inspectedAtMs = System.currentTimeMillis(),
            )
        }

    /**
     * Runtime-only HWUI renderer switch (resets automatically on reboot -> zero bootloop risk).
     * Valid modes: "auto", "skiavk", "skiagl".
     */
    suspend fun setRuntimeHwuiRenderer(mode: String, vulkanAvailable: Boolean): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val clean = mode.trim().lowercase()
            if (clean !in setOf("auto", "skiavk", "skiagl")) {
                return@withContext false to "Invalid HWUI renderer mode"
            }
            if (clean == "skiavk" && !vulkanAvailable) {
                return@withContext false to "Blocked: Vulkan HAL not detected on this device"
            }
            val cmd = if (clean == "auto") {
                "setprop debug.hwui.renderer \"\""
            } else {
                "setprop debug.hwui.renderer $clean"
            }
            val res = runRoot(cmd)
            if (res.isSuccess) {
                val label = when (clean) {
                    "skiavk" -> "SkiaVK (Vulkan) active for new app launches"
                    "skiagl" -> "SkiaGL (OpenGL ES) active for new app launches"
                    else -> "HWUI Renderer restored to System Auto"
                }
                true to label
            } else {
                false to "Failed to set debug.hwui.renderer"
            }
        }

    /**
     * Global ANGLE (OpenGL ES over Vulkan) toggle — strictly gated on ANGLE availability.
     */
    suspend fun setGlobalAngleMode(enabled: Boolean, angleAvailable: Boolean): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            if (enabled && !angleAvailable) {
                return@withContext false to "Blocked: ANGLE driver is not installed on this ROM"
            }
            val value = if (enabled) "1" else "0"
            val res = runRoot("settings put global angle_gl_driver_all_angle $value")
            if (res.isSuccess) {
                true to (if (enabled) "Global ANGLE (Vulkan) enabled for GLES apps" else "Global ANGLE disabled (Per-App / Default)")
            } else {
                false to "Failed to update angle_gl_driver_all_angle"
            }
        }

    /**
     * Safe, reversible Per-App Graphics Driver selector using official AOSP Global Settings.
     */
    suspend fun setAppGraphicsDriver(
        packageName: String,
        mode: AppGraphicsMode,
        state: GraphicsStackState,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val pkg = packageName.trim()
        if (!PACKAGE_REGEX.matches(pkg)) {
            return@withContext false to "Invalid package name"
        }
        if (mode == AppGraphicsMode.ANGLE_VULKAN && !state.angleAvailable) {
            return@withContext false to "Blocked: ANGLE driver not available on this ROM"
        }
        if (mode == AppGraphicsMode.UPDATABLE_DRIVER && !state.updatableDriverSupported) {
            return@withContext false to "Blocked: Updatable GPU Driver not available on this ROM"
        }

        val newAngleMap = state.anglePerAppMap.toMutableMap()
        val newOptIn = state.updatableDriverOptInApps.toMutableSet()

        when (mode) {
            AppGraphicsMode.DEFAULT -> {
                newAngleMap.remove(pkg)
                newOptIn.remove(pkg)
            }
            AppGraphicsMode.ANGLE_VULKAN -> {
                newAngleMap[pkg] = "angle"
                newOptIn.remove(pkg)
            }
            AppGraphicsMode.NATIVE_GLES -> {
                newAngleMap[pkg] = "native"
                newOptIn.remove(pkg)
            }
            AppGraphicsMode.UPDATABLE_DRIVER -> {
                newAngleMap.remove(pkg)
                newOptIn.add(pkg)
            }
        }

        val cmds = mutableListOf<String>()
        if (newAngleMap.isEmpty()) {
            cmds += "settings delete global angle_gl_driver_selection_pkgs 2>/dev/null || true"
            cmds += "settings delete global angle_gl_driver_selection_values 2>/dev/null || true"
        } else {
            val pkgsStr = newAngleMap.keys.joinToString(",")
            val valsStr = newAngleMap.values.joinToString(",")
            cmds += "settings put global angle_gl_driver_selection_pkgs '$pkgsStr'"
            cmds += "settings put global angle_gl_driver_selection_values '$valsStr'"
        }

        if (newOptIn.isEmpty()) {
            cmds += "settings delete global updatable_driver_production_opt_in_apps 2>/dev/null || true"
        } else {
            val optStr = newOptIn.joinToString(",")
            cmds += "settings put global updatable_driver_production_opt_in_apps '$optStr'"
        }

        val res = runRoot(cmds.joinToString(" && "))
        if (res.isSuccess) {
            true to "$pkg → ${mode.label}"
        } else {
            false to "Failed to apply graphics driver rule for $pkg"
        }
    }

    /**
     * Safely clears stale OpenGL/Skia shader caches (never touches app databases or user data).
     */
    suspend fun flushGpuShaderCaches(packageName: String? = null): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val cmd = if (packageName != null) {
                if (!PACKAGE_REGEX.matches(packageName.trim())) {
                    return@withContext false to "Invalid package name"
                }
                val p = packageName.trim()
                "rm -rf /data/user_de/0/$p/code_cache/*shader* /data/data/$p/code_cache/*shader* 2>/dev/null || true"
            } else {
                "rm -rf /data/user_de/0/*/code_cache/*shader* /data/data/*/code_cache/*shader* 2>/dev/null || true"
            }
            val res = runRoot(cmd)
            if (res.isSuccess) {
                true to (if (packageName != null) "Shader cache cleared for $packageName" else "GPU shader caches flushed cleanly")
            } else {
                false to "Shader cache flush failed"
            }
        }

    /**
     * 1-tap clean rollback of all CoreFlow Graphics API runtime & AOSP global settings to stock OEM defaults.
     */
    suspend fun resetGraphicsStackToStock(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val cmd = """
            setprop debug.hwui.renderer "" 2>/dev/null || true
            settings delete global angle_gl_driver_all_angle 2>/dev/null || true
            settings delete global angle_gl_driver_selection_pkgs 2>/dev/null || true
            settings delete global angle_gl_driver_selection_values 2>/dev/null || true
            settings delete global updatable_driver_all_apps 2>/dev/null || true
            settings delete global updatable_driver_production_opt_in_apps 2>/dev/null || true
            settings delete global updatable_driver_production_opt_out_apps 2>/dev/null || true
        """.trimIndent()
        val res = runRoot(cmd)
        if (res.isSuccess) {
            true to "Graphics API stack restored to stock OEM defaults"
        } else {
            false to "Failed to reset graphics stack"
        }
    }

    fun getAppGraphicsMode(packageName: String, state: GraphicsStackState): AppGraphicsMode {
        if (state.updatableDriverOptInApps.contains(packageName)) return AppGraphicsMode.UPDATABLE_DRIVER
        return when (state.anglePerAppMap[packageName]) {
            "angle" -> AppGraphicsMode.ANGLE_VULKAN
            "native" -> AppGraphicsMode.NATIVE_GLES
            else -> AppGraphicsMode.DEFAULT
        }
    }
}
