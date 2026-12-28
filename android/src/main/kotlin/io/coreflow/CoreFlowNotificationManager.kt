package io.coreflow

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * CoreFlow Live 4-Channel Event Notification Manager.
 *
 * Works identically across Root (UID 0) and Non-Root Shizuku/AxManager (UID 2000) modes:
 *  1. Gaming Session (`coreflow_gaming_channel`): Start Game + End Game summary (>= 60s)
 *  2. Sovereign Guard & Conflicts (`coreflow_security_channel`): TamperBlocked + Conflicting Modules (5-min cooldown)
 *  3. Thermal & Charging Safety (`coreflow_thermal_channel`): ThermalGuard (>=42C), Bypass Charging, Night Trickle (10-min cooldown)
 *  4. Learning & Self-Evaluation (`coreflow_learning_channel`): Observation Complete + Self-Eval drift/recovery
 *
 * Zero extra polling or wakeups: piggybacks on status transitions already polled by CoreFlowApp / CoreFlowOverlayService.
 */
object CoreFlowNotificationManager {

    const val CHANNEL_GAMING = "coreflow_gaming_channel"
    const val CHANNEL_SECURITY = "coreflow_security_channel"
    const val CHANNEL_THERMAL = "coreflow_thermal_channel"
    const val CHANNEL_LEARNING = "coreflow_learning_channel"

    private const val ID_GAMING = 6241
    private const val ID_SECURITY_TAMPER = 6242
    private const val ID_SECURITY_CONFLICT = 6243
    private const val ID_THERMAL_GUARD = 6244
    private const val ID_THERMAL_BYPASS = 6245
    private const val ID_THERMAL_TRICKLE = 6246
    private const val ID_LEARNING = 6247
    private const val ID_THERMAL_CELL_SHIELD = 6248

    private const val SECURITY_COOLDOWN_MS = 5 * 60 * 1000L
    private const val THERMAL_COOLDOWN_MS = 10 * 60 * 1000L
    private const val MIN_GAME_SUMMARY_MS = 60 * 1000L

    private val lock = Any()
    @Volatile
    private var channelsCreated = false

    // Gaming session state
    private var activeGamePkg: String? = null
    private var gameStartMs: Long = 0L
    private var gameFpsSum: Double = 0.0
    private var gameFpsSamples: Int = 0
    private var gamePeakTempC: Float = -1f
    private var gameP99Sum: Double = 0.0
    private var gameP99Samples: Int = 0

    // Transition tracking
    private var lastTamperTotal: Long = -1L
    private var lastConflictKey: String = ""
    private var lastThermalGuard: Boolean = false
    private var lastBypassActive: Boolean = false
    private var lastBypassReason: String = ""
    private var lastSmartChargingState: String = ""
    private var lastCellShieldActive: Boolean = false
    private var lastLearningActive: Boolean? = null
    private var lastSelfEvalDrift: Boolean = false

    // Anti-spam cooldown timestamps
    private val lastPostedMs = HashMap<String, Long>()

    fun ensureChannels(context: Context) {
        if (channelsCreated || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val isId = isIndonesianLocale(context)
        val channels = listOf(
            NotificationChannel(
                CHANNEL_GAMING,
                if (isId) "Sesi Gaming" else "Gaming Sessions",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = if (isId) {
                    "Notifikasi saat game dimulai dan ringkasan FPS/suhu setelah sesi selesai"
                } else {
                    "Alerts when a game starts and FPS/temperature summary when the session ends"
                }
            },
            NotificationChannel(
                CHANNEL_SECURITY,
                if (isId) "Sovereign Guard & Konflik Modul" else "Sovereign Guard & Module Conflicts",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = if (isId) {
                    "Peringatan gangguan parameter kernel (TamperBlocked) dan modul bentrok"
                } else {
                    "Alerts for external kernel parameter tampering and conflicting modules"
                }
            },
            NotificationChannel(
                CHANNEL_THERMAL,
                if (isId) "Keamanan Termal & Pengisian" else "Thermal & Charging Safety",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = if (isId) {
                    "Notifikasi Thermal Guard (>=42°C), Bypass Charging, dan Night Trickle"
                } else {
                    "Notifications for Thermal Guard (>=42°C), Bypass Charging, and Night Trickle"
                }
            },
            NotificationChannel(
                CHANNEL_LEARNING,
                if (isId) "Kalibrasi & Evaluasi Mandiri" else "Calibration & Self-Evaluation",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = if (isId) {
                    "Status selesai kalibrasi sistem 24-48 jam dan deteksi drift"
                } else {
                    "Completion alerts for 24-48h system calibration and self-evaluation drift"
                }
            },
        )
        channels.forEach { nm.createNotificationChannel(it) }
        channelsCreated = true
    }

    fun onStatusUpdate(context: Context, status: CoreFlowManager.DaemonStatus) {
        val appCtx = context.applicationContext
        ensureChannels(appCtx)
        val nowMs = System.currentTimeMillis()
        val isId = isIndonesianLocale(appCtx)

        synchronized(lock) {
            handleGamingTransition(appCtx, status, nowMs, isId)
            handleSecurityTransitions(appCtx, status, nowMs, isId)
            handleThermalTransitions(appCtx, status, nowMs, isId)
            handleLearningTransitions(appCtx, status, nowMs, isId)
        }
    }

    private fun handleGamingTransition(
        context: Context,
        status: CoreFlowManager.DaemonStatus,
        nowMs: Long,
        isId: Boolean,
    ) {
        val inGame = status.autonomousRegime == "gaming_3d" &&
            status.foregroundPackage.isNotBlank() &&
            !status.foregroundPackage.startsWith("io.coreflow.") &&
            !status.inspectionMode
        val curPkg = if (inGame) status.foregroundPackage else null
        val prevPkg = activeGamePkg

        if (curPkg != null) {
            val temp = status.batteryPower.temperatureCelsius ?: status.socTempCelsius.takeIf { it > 0f }
            if (prevPkg == null) {
                activeGamePkg = curPkg
                gameStartMs = nowMs
                gameFpsSum = 0.0
                gameFpsSamples = 0
                gamePeakTempC = temp ?: -1f
                gameP99Sum = 0.0
                gameP99Samples = 0

                if (AppPreferences.isNotifGamingEnabled(context)) {
                    val appLabel = resolveAppLabel(context, curPkg)
                    val modeTag = if (status.isNonRootShizuku) "Non-Root UID 2000" else "Autonomous"
                    val title = if (isId) "Mode Gaming Aktif · $appLabel" else "Gaming Mode Active · $appLabel"
                    val body = if (isId) {
                        "CoreFlow ($modeTag) menyesuaikan pacing & termal (target ≤40°C)."
                    } else {
                        "CoreFlow ($modeTag) adapting frame pacing & thermals (≤40°C target)."
                    }
                    postNotification(context, CHANNEL_GAMING, ID_GAMING, title, body, highPriority = false)
                }
            } else {
                if (status.hyperFluid.measuredFps >= 10f) {
                    gameFpsSum += status.hyperFluid.measuredFps
                    gameFpsSamples++
                }
                status.hyperFluid.p99FrameTimeMs?.takeIf { it > 0f && it < 200f }?.let {
                    gameP99Sum += it
                    gameP99Samples++
                }
                if (temp != null && temp > gamePeakTempC) {
                    gamePeakTempC = temp
                }
            }
        } else if (prevPkg != null) {
            val durationMs = nowMs - gameStartMs
            val avgFps = if (gameFpsSamples > 0) gameFpsSum / gameFpsSamples else -1.0
            val avgP99 = if (gameP99Samples > 0) gameP99Sum / gameP99Samples else -1.0
            val peakTemp = gamePeakTempC
            activeGamePkg = null
            gameStartMs = 0L

            if (durationMs >= MIN_GAME_SUMMARY_MS && AppPreferences.isNotifGamingEnabled(context)) {
                val appLabel = resolveAppLabel(context, prevPkg)
                val mins = (durationMs / 60_000L).coerceAtLeast(1L)
                val metrics = buildList {
                    if (avgFps > 0.0) add(String.format(Locale.US, "Avg %.0f FPS", avgFps))
                    if (avgP99 > 0.0) add(String.format(Locale.US, "p99 %.1f ms", avgP99))
                    if (peakTemp > 0f) add(String.format(Locale.US, "Peak %.1f°C", peakTemp))
                }.joinToString(" · ")
                val title = if (isId) "Ringkasan Gaming · $appLabel (${mins}m)" else "Gaming Summary · $appLabel (${mins}m)"
                val body = if (metrics.isNotEmpty()) {
                    metrics
                } else if (isId) {
                    "Sesi selesai (${mins} menit). Konfigurasi dikembalikan ke profil harian."
                } else {
                    "Session finished (${mins} min). Returned to daily equilibrium."
                }
                postNotification(context, CHANNEL_GAMING, ID_GAMING, title, body, highPriority = false)
            }
        }
    }

    private fun handleSecurityTransitions(
        context: Context,
        status: CoreFlowManager.DaemonStatus,
        nowMs: Long,
        isId: Boolean,
    ) {
        if (!AppPreferences.isNotifSecurityEnabled(context)) return

        // 1. Sovereign TamperBlocked
        val totalTamper = status.tamperGuard.totalEvents
        if (lastTamperTotal >= 0L && totalTamper > lastTamperTotal) {
            if (canPost("tamper", nowMs, SECURITY_COOLDOWN_MS)) {
                val latest = status.tamperEvents.lastOrNull()
                val nodeShort = latest?.nodePath?.substringAfterLast('/') ?: "sysfs"
                val title = if (isId) "Sovereign Guard: Intervensi Diblokir" else "Sovereign Guard: Tamper Blocked"
                val body = if (isId) {
                    "Perubahan eksternal pada $nodeShort dipulihkan otomatis (total $totalTamper kejadian)."
                } else {
                    "External override on $nodeShort was reclaimed automatically ($totalTamper total)."
                }
                postNotification(context, CHANNEL_SECURITY, ID_SECURITY_TAMPER, title, body, highPriority = true)
            }
        }
        lastTamperTotal = totalTamper

        // 2. Conflicting Modules
        val conflicts = status.conflictingModules
        val conflictKey = conflicts.sorted().joinToString(",")
        if (conflicts.isNotEmpty() && conflictKey != lastConflictKey) {
            if (canPost("conflict:$conflictKey", nowMs, SECURITY_COOLDOWN_MS)) {
                val listText = conflicts.take(3).joinToString(", ")
                val title = if (isId) {
                    "Modul Bentrok Terdeteksi (${conflicts.size})"
                } else {
                    "Conflicting Module(s) Detected (${conflicts.size})"
                }
                val body = if (isId) {
                    "$listText dapat bentrok dengan CoreFlow. Buka aplikasi untuk menonaktifkan 1-tap."
                } else {
                    "$listText may fight CoreFlow. Open app for 1-tap disable."
                }
                postNotification(context, CHANNEL_SECURITY, ID_SECURITY_CONFLICT, title, body, highPriority = true)
            }
        }
        lastConflictKey = conflictKey
    }

    private fun handleThermalTransitions(
        context: Context,
        status: CoreFlowManager.DaemonStatus,
        nowMs: Long,
        isId: Boolean,
    ) {
        if (!AppPreferences.isNotifThermalEnabled(context)) return

        // 1. Thermal Guard (>= 42C)
        val tgActive = status.thermalGuardActive || status.autonomousRegime == "thermal_emergency"
        if (tgActive && !lastThermalGuard && canPost("thermal_guard", nowMs, THERMAL_COOLDOWN_MS)) {
            val batt = status.batteryPower.temperatureCelsius
            val tempStr = batt?.let { String.format(Locale.US, "%.1f°C", it) } ?: "≥42°C"
            val title = if (isId) "Thermal Guard Aktif ($tempStr)" else "Thermal Guard Active ($tempStr)"
            val body = if (isId) {
                "Suhu melewati batas aman. CoreFlow menahan daya agar perangkat cepat dingin."
            } else {
                "Temperature crossed safety limit. CoreFlow is pacing power to cool down."
            }
            postNotification(context, CHANNEL_THERMAL, ID_THERMAL_GUARD, title, body, highPriority = false)
        }
        lastThermalGuard = tgActive

        // 2. Bypass Charging / Charge Pause transition (manual, gaming, or gaming_thermal >= 39.5C)
        val bpActive = status.batteryPower.bypassActive
        val bpReason = status.batteryPower.bypassReason
        val isChargePause = status.batteryPower.bypassMode == "charge_pause"
        if (bpActive && (!lastBypassActive || bpReason != lastBypassReason) &&
            canPost("bypass:$bpReason", nowMs, THERMAL_COOLDOWN_MS)
        ) {
            val title = if (isChargePause) {
                if (isId) "Jeda Cas Aktif (VBUS Cut)" else "Charge Pause Active (VBUS Cut)"
            } else {
                if (isId) "Bypass Charging Aktif" else "Bypass Charging Active"
            }
            val body = when (bpReason) {
                "gaming_thermal" -> if (isChargePause) {
                    if (isId) {
                        "Suhu baterai ≥39.5°C saat gaming. Pengisian dijeda sementara (VBUS Cut) untuk meredam panas."
                    } else {
                        "Battery ≥39.5°C while gaming. Charging paused (VBUS Cut) to reduce heat."
                    }
                } else if (isId) {
                    "Suhu baterai ≥39.5°C saat gaming. Daya dialihkan langsung ke sistem untuk mencegah panas."
                } else {
                    "Battery ≥39.5°C while gaming. Routing power directly to system to prevent heat."
                }
                "gaming" -> if (isChargePause) {
                    if (isId) "Jeda cas otomatis (VBUS Cut) aktif selama sesi gaming."
                    else "Automatic Charge Pause (VBUS Cut) active during gaming session."
                } else if (isId) {
                    "Bypass otomatis aktif selama sesi gaming."
                } else {
                    "Automatic bypass active during gaming session."
                }
                "cell_shield_80" -> if (isId) {
                    "Degraded-Cell Shield membatasi pengisian di 80% untuk melindungi sel baterai yang sudah lemah."
                } else {
                    "Degraded-Cell Shield capped charging at 80% to protect the weakened battery cell."
                }
                else -> if (isChargePause) {
                    if (isId) "Pengisian baterai dijeda sementara (VBUS Cut) untuk menjaga suhu & batas cas."
                    else "Battery charging paused (VBUS Cut) to protect battery temperature & charge ceiling."
                } else if (isId) {
                    "Pengisian baterai dijeda; perangkat ditenagai langsung dari charger."
                } else {
                    "Battery charging paused; device powered directly from charger."
                }
            }
            postNotification(context, CHANNEL_THERMAL, ID_THERMAL_BYPASS, title, body, highPriority = false)
        }
        lastBypassActive = bpActive
        lastBypassReason = bpReason

        // 3. Night Trickle / Thermal Taper / Cell-Shield Gentle Charge
        val scState = status.batteryPower.smartChargingState
        if ((scState == "night_trickle" || scState == "thermal_taper" || scState == "cell_shield_gentle") &&
            scState != lastSmartChargingState &&
            canPost("smart_charge:$scState", nowMs, THERMAL_COOLDOWN_MS)
        ) {
            val title = when (scState) {
                "night_trickle" -> if (isId) "Night Trickle Charge Aktif" else "Night Trickle Charge Active"
                "cell_shield_gentle" -> if (isId) "Gentle Charge Pelindung Sel Aktif" else "Cell-Shield Gentle Charge Active"
                else -> if (isId) "Thermal Charging Taper Aktif" else "Thermal Charging Taper Active"
            }
            val body = when (scState) {
                "night_trickle" -> if (isId) {
                    "Arus pengisian diturunkan lembut untuk menjaga kesehatan baterai semalaman."
                } else {
                    "Charging current gently tapered to protect overnight battery health."
                }
                "cell_shield_gentle" -> if (isId) {
                    "Arus pengisian dibatasi ≤1.2A untuk menahan panas & pembengkakan pada sel baterai lemah."
                } else {
                    "Charging current limited to ≤1.2A to reduce heat and stress on the weakened battery cell."
                }
                else -> if (isId) {
                    "Arus charger diturunkan sementara karena suhu baterai meningkat."
                } else {
                    "Charger current tapered temporarily due to rising battery temperature."
                }
            }
            postNotification(context, CHANNEL_THERMAL, ID_THERMAL_TRICKLE, title, body, highPriority = false)
        }
        lastSmartChargingState = scState

        // 4. Degraded-Cell Shield Alert (Brain 7 — honest physical battery replacement safety warning)
        val cellShield = status.batteryPower.degradedCellShield
        if (cellShield && !lastCellShieldActive && canPost("cell_shield", nowMs, THERMAL_COOLDOWN_MS)) {
            val grade = status.batteryPower.cellHealthGrade.uppercase(Locale.US)
            val title = if (isId) {
                "Pelindung Sel Baterai Aktif ($grade)"
            } else {
                "Battery Cell Shield Active ($grade)"
            }
            val body = if (isId) {
                "CoreFlow mendeteksi indikasi sel baterai lemah (voltage sag / lonjakan SOC) dan membatasi arus puncak serta fast-charging untuk mencegah mati mendadak. Software tidak dapat memperbaiki sel kembung—segera periksa atau ganti baterai fisik."
            } else {
                "CoreFlow detected degraded-cell signs (voltage sag / SOC cliff) and is limiting peak current and fast-charging to prevent sudden shutdowns. Software cannot repair a swollen cell—please inspect or replace the physical battery soon."
            }
            postNotification(context, CHANNEL_THERMAL, ID_THERMAL_CELL_SHIELD, title, body, highPriority = true)
        }
        lastCellShieldActive = cellShield
    }

    private fun handleLearningTransitions(
        context: Context,
        status: CoreFlowManager.DaemonStatus,
        nowMs: Long,
        isId: Boolean,
    ) {
        if (!AppPreferences.isNotifLearningEnabled(context)) return

        val sl = status.systemLearning
        val prevActive = lastLearningActive
        if (prevActive == true && !sl.active &&
            (sl.phase == "active_self_evaluating" || sl.phase == "completed")
        ) {
            if (canPost("learning_complete", nowMs, THERMAL_COOLDOWN_MS)) {
                val title = if (isId) "Kalibrasi Sistem Selesai" else "System Calibration Complete"
                val body = if (isId) {
                    "CoreFlow selesai memetakan perangkat Anda dan kini menjalankan evaluasi & koreksi mandiri berkala tiap 6 jam."
                } else {
                    "CoreFlow finished calibrating to your device and is now running continuous 6-hour self-evaluation."
                }
                postNotification(context, CHANNEL_LEARNING, ID_LEARNING, title, body, highPriority = false)
            }
        }
        lastLearningActive = sl.active

        val drift = sl.selfEvaluation.driftDetected
        if (drift && !lastSelfEvalDrift && canPost("self_eval_drift", nowMs, THERMAL_COOLDOWN_MS)) {
            val title = if (isId) "Evaluasi Mandiri: Drift Terdeteksi" else "Self-Evaluation: Drift Detected"
            val body = sl.selfEvaluation.summary.ifBlank {
                if (isId) "CoreFlow sedang mengkalibrasi ulang parameter termal/memori."
                else "CoreFlow is recalibrating thermal/memory parameters."
            }
            postNotification(context, CHANNEL_LEARNING, ID_LEARNING, title, body, highPriority = false)
        }
        lastSelfEvalDrift = drift
    }

    private fun canPost(key: String, nowMs: Long, cooldownMs: Long): Boolean {
        val prev = lastPostedMs[key] ?: 0L
        if (nowMs - prev < cooldownMs) return false
        lastPostedMs[key] = nowMs
        return true
    }

    private fun postNotification(
        context: Context,
        channelId: String,
        notifId: Int,
        title: String,
        body: String,
        highPriority: Boolean,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notifId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_coreflow_tile)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notifId, notif) }
    }

    private fun resolveAppLabel(context: Context, pkg: String): String =
        runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
        }.getOrDefault(pkg.substringAfterLast('.'))

    private fun isIndonesianLocale(context: Context): Boolean {
        return when (AppPreferences.getLanguageIndex(context)) {
            2 -> true
            1 -> false
            else -> Locale.getDefault().language.equals("in", ignoreCase = true) ||
                Locale.getDefault().language.equals("id", ignoreCase = true)
        }
    }
}
