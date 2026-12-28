package io.coreflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.coreflow.CoreFlowManager
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class LearningStepCopy(
    val titleId: String,
    val titleEn: String,
    val descId: String,
    val descEn: String,
)

private val LEARNING_STEP_COPY = mapOf(
    "hardware_baseline" to LearningStepCopy(
        titleId = "1. Pemetaan Hardware & Baseline OEM",
        titleEn = "1. Hardware & OEM Baseline Mapping",
        descId = "Membaca SoC, kernel (termasuk Umbrella Kernel), CPU/GPU, ZRAM, serta mengunci baseline swappiness & MGLRU pabrikan agar rollback selalu 100% utuh.",
        descEn = "Reads SoC, kernel (including Umbrella Kernel), CPU/GPU, ZRAM, and snapshots factory swappiness & MGLRU baselines for 100% lossless rollback.",
    ),
    "thermal_characterization" to LearningStepCopy(
        titleId = "2. Karakterisasi Termal & Daya Sasis",
        titleEn = "2. Thermal & Chassis Power Characterization",
        descId = "Mempelajari laju panas sasis, hambatan termal (R_theta), dan batas daya berkelanjutan (mW) untuk memperhalus pengendalian suhu secara mandiri.",
        descEn = "Learns chassis heating rate, thermal resistance (R_theta), and sustainable power budget (mW) to sharpen live thermal pacing.",
    ),
    "silicon_edp_profiling" to LearningStepCopy(
        titleId = "3. Pemetaan Kurva Efisiensi Silikon (EDP)",
        titleEn = "3. Silicon Efficiency Curve (EDP) Profiling",
        descId = "Mengamati titik efisiensi terbaik antara frekuensi CPU/GPU dan konsumsi daya pada perangkat ini.",
        descEn = "Observes the optimal efficiency knee between CPU/GPU frequencies and power draw on this silicon.",
    ),
    "memory_storage_baseline" to LearningStepCopy(
        titleId = "4. Observasi Pola Memori, ZRAM & Storage",
        titleEn = "4. Memory, ZRAM & Storage Pattern Observation",
        descId = "Merekam pola penggunaan RAM, refault file, direct reclaim, dan ZRAM agar koreksi memori otomatis mencegah thrashing.",
        descEn = "Records live RAM pressure, file refaults, direct reclaim, and ZRAM patterns so self-correcting VM tuning prevents thrashing.",
    ),
    "usage_app_dna" to LearningStepCopy(
        titleId = "5. Pembelajaran Kebiasaan & App DNA Pengguna",
        titleEn = "5. User Habits & App DNA Learning",
        descId = "Mengamati aplikasi yang sering dibuka di berbagai waktu, pola scroll/gaming, dan ritme frame layar.",
        descEn = "Learns frequently used apps across daily periods, interactive vs gaming habits, and natural display frame cadence.",
    ),
    "autonomous_readiness" to LearningStepCopy(
        titleId = "6. Validasi Kalibrasi & Evaluasi Mandiri 6 Jam",
        titleEn = "6. Calibration Validation & 6h Self-Evaluation",
        descId = "CoreFlow sudah aktif mengoptimasi sejak awal; setelah 24–48 jam kalibrasi selesai, daemon beralih ke audit & koreksi drift otomatis setiap 6 jam.",
        descEn = "CoreFlow is already actively tuning; once 24–48h calibration completes, it graduates to continuous 6-hour drift self-correction.",
    ),
)

private fun formatTriggerLabel(trigger: String, prevVersion: String, isId: Boolean): String = when (trigger) {
    "fresh_install" -> if (isId) "Instalasi Baru" else "Fresh Install"
    "version_upgrade" -> if (prevVersion.isNotBlank()) {
        if (isId) "Pembaruan dari v$prevVersion" else "Upgraded from v$prevVersion"
    } else {
        if (isId) "Pembaruan Versi" else "Version Upgrade"
    }
    "kernel_changed" -> if (isId) "Perubahan Kernel" else "Kernel Changed"
    "rom_changed" -> if (isId) "Pembaruan ROM" else "ROM Updated"
    "manual_restart" -> if (isId) "Kalibrasi Ulang" else "Re-Calibrating"
    else -> if (isId) "Kalibrasi Sistem" else "System Calibration"
}

private fun formatRemainingText(remainingSec: Long, isId: Boolean): String {
    if (remainingSec <= 0L) {
        return if (isId) "Menyelesaikan validasi akhir..." else "Finalizing readiness check..."
    }
    val hours = remainingSec / 3600L
    val mins = (remainingSec % 3600L) / 60L
    return if (hours > 0L) {
        if (isId) "~${hours}j ${mins}m tersisa (24–48 jam)" else "~${hours}h ${mins}m left (24–48h window)"
    } else {
        if (isId) "~${mins.coerceAtLeast(1L)} menit tersisa" else "~${mins.coerceAtLeast(1L)} min left"
    }
}

@Composable
fun SystemLearningCard(
    learning: CoreFlowManager.SystemLearningStatus,
    isIndonesian: Boolean,
    busy: Boolean,
    onSkip: () -> Unit,
    onRestart: () -> Unit,
) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val blueInk = IosPalette.blue(dark)
    val greenInk = IosPalette.green(dark)
    val orangeInk = IosPalette.orange(dark)
    var expanded by remember(learning.active) { mutableStateOf(learning.active) }

    if (learning.active) {
        IosGroupedCard(insideMargin = PaddingValues(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(blueInk.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = formatTriggerLabel(learning.trigger, learning.previousVersion, isIndonesian),
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.SemiBold,
                        color = blueInk,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(greenInk.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = if (isIndonesian) "Aktif · Kalibrasi & Koreksi" else "Active · Self-Calibrating",
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.SemiBold,
                        color = greenInk,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = if (isIndonesian) {
                    "CoreFlow aktif sambil mengamati & mengkoreksi sistem Anda"
                } else {
                    "CoreFlow is active while observing & self-correcting your system"
                },
                style = MiuixTheme.textStyles.headline2,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = if (isIndonesian) {
                    "Optimasi dan proteksi sudah berjalan sejak awal. Selama 1–2 hari ke depan, daemon mengamati hasil nyata untuk mengkalibrasi dan mengkoreksi keputusan secara mandiri."
                } else {
                    "Optimization and protection are active immediately. Over the next 1–2 days, the daemon observes real outcomes to calibrate and self-correct autonomously."
                },
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isIndonesian) {
                        "Langkah ${learning.completedSteps}/${learning.totalSteps} selesai (${learning.overallProgressPct}%)"
                    } else {
                        "${learning.completedSteps}/${learning.totalSteps} steps done (${learning.overallProgressPct}%)"
                    },
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = formatRemainingText(learning.remainingSec, isIndonesian),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            Spacer(Modifier.height(6.dp))

            val progressFraction = (learning.overallProgressPct.coerceIn(4, 100)) / 100f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .height(7.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(blueInk),
                )
            }

            Spacer(Modifier.height(12.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                learning.steps.forEach { step ->
                    LearningStepRow(
                        step = step,
                        isIndonesian = isIndonesian,
                        blueInk = blueInk,
                        greenInk = greenInk,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isIndonesian) {
                        "Sudah aktif · 24–48j untuk koreksi presisi."
                    } else {
                        "Already active · 24–48h sharpens calibration."
                    },
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .border(
                            width = 1.dp,
                            color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable(enabled = !busy, onClick = onSkip)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (isIndonesian) "Selesaikan Kalibrasi" else "Finish Calibration",
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    } else {
        val accent = if (learning.selfEvaluation.driftDetected) orangeInk else greenInk
        IosGroupedCard(
            insideMargin = PaddingValues(16.dp),
            onClick = { expanded = !expanded },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (isIndonesian) "Evaluasi Mandiri Aktif" else "Autonomous Self-Evaluation",
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "${learning.selfEvaluation.healthScore}/100",
                                style = MiuixTheme.textStyles.footnote1,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                            )
                        }
                    }
                    Text(
                        text = learning.selfEvaluation.summary.ifBlank {
                            if (isIndonesian) {
                                "Kalibrasi selesai · evaluasi & koreksi berkala setiap 6 jam"
                            } else {
                                "Calibration complete · self-evaluating every 6h"
                            }
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    if (learning.selfEvaluation.driftDetected) {
                        Spacer(Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (learning.selfEvaluation.memoryDriftDetected) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(orangeInk.copy(alpha = 0.14f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = if (isIndonesian) "Drift Memori · Preload Dijeda" else "Memory Drift · Preload Paused",
                                        style = MiuixTheme.textStyles.footnote1,
                                        fontWeight = FontWeight.SemiBold,
                                        color = orangeInk,
                                    )
                                }
                            }
                            if (learning.selfEvaluation.thermalDriftDetected) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(orangeInk.copy(alpha = 0.14f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = if (isIndonesian) "Drift Termal · Headroom Diredam" else "Thermal Drift · Headroom Damped",
                                        style = MiuixTheme.textStyles.footnote1,
                                        fontWeight = FontWeight.SemiBold,
                                        color = orangeInk,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (isIndonesian) "Audit pemulihan otomatis tiap 15 menit" else "Auto-recovery re-audit every 15 min",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                Text(
                    text = if (expanded) "▲" else "▼",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            if (expanded && learning.steps.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isIndonesian) {
                            "Jejak langkah (${learning.completedSteps}/${learning.totalSteps}) · ${learning.selfEvaluation.evalCount}x evaluasi"
                        } else {
                            "Learning trail (${learning.completedSteps}/${learning.totalSteps}) · ${learning.selfEvaluation.evalCount} evals"
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                width = 1.dp,
                                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable(enabled = !busy, onClick = onRestart)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (isIndonesian) "Amati Ulang" else "Re-Observe",
                            style = MiuixTheme.textStyles.footnote1,
                            fontWeight = FontWeight.SemiBold,
                            color = blueInk,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    learning.steps.forEach { step ->
                        LearningStepRow(
                            step = step,
                            isIndonesian = isIndonesian,
                            blueInk = blueInk,
                            greenInk = greenInk,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LearningStepRow(
    step: CoreFlowManager.SystemLearningStep,
    isIndonesian: Boolean,
    blueInk: Color,
    greenInk: Color,
) {
    val copy = LEARNING_STEP_COPY[step.id]
    val title = copy?.let { if (isIndonesian) it.titleId else it.titleEn } ?: step.id
    val desc = copy?.let { if (isIndonesian) it.descId else it.descEn }.orEmpty()
    val isDone = step.status == "completed"
    val isCurrent = step.status == "in_progress"
    val dotColor = when {
        isDone -> greenInk
        isCurrent -> blueInk
        else -> MiuixTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isCurrent) blueInk.copy(alpha = 0.10f)
                else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f),
            )
            .padding(11.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = title,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = when {
                    isDone -> if (isIndonesian) "Selesai" else "Done"
                    isCurrent -> "${step.progressPct}%"
                    else -> if (isIndonesian) "Menunggu" else "Pending"
                },
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.SemiBold,
                color = if (isDone) greenInk else if (isCurrent) blueInk else MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        if (desc.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = desc,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                lineHeight = 16.sp,
            )
        }
        if (step.detail.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = step.detail,
                style = MiuixTheme.textStyles.footnote1,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.82f),
            )
        }
    }
}
