package io.coreflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.coreflow.CoreFlowManager
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class LearningStepCopy(
    val titleId: String,
    val titleEn: String,
    val descId: String,
    val descEn: String,
)

private val LEARNING_STEP_COPY = mapOf(
    "hardware_baseline" to LearningStepCopy(
        titleId = "Pemetaan Hardware & Baseline OEM",
        titleEn = "Hardware & OEM Baseline Mapping",
        descId = "Membaca SoC, kernel, CPU/GPU, ZRAM, serta mengunci baseline pabrikan untuk rollback 100% utuh.",
        descEn = "Snapshots SoC, kernel, CPU/GPU, ZRAM, and factory baselines for 100% lossless rollback.",
    ),
    "thermal_characterization" to LearningStepCopy(
        titleId = "Karakterisasi Termal & Daya Sasis",
        titleEn = "Thermal & Chassis Power Characterization",
        descId = "Mempelajari laju panas sasis, hambatan termal, dan batas daya berkelanjutan.",
        descEn = "Learns chassis heating rate, thermal resistance, and sustainable power budget.",
    ),
    "silicon_edp_profiling" to LearningStepCopy(
        titleId = "Kurva Efisiensi Silikon (EDP)",
        titleEn = "Silicon Efficiency Curve (EDP)",
        descId = "Mengamati titik efisiensi optimal antara frekuensi CPU/GPU dan konsumsi daya.",
        descEn = "Profiles the efficiency knee between CPU/GPU frequencies and power draw.",
    ),
    "memory_storage_baseline" to LearningStepCopy(
        titleId = "Pola Memori, ZRAM & Storage",
        titleEn = "Memory, ZRAM & Storage Baseline",
        descId = "Merekam pola tekanan RAM, refault file, dan ZRAM agar koreksi VM mencegah thrashing.",
        descEn = "Observes RAM pressure, file refaults, and ZRAM patterns to prevent thrashing.",
    ),
    "usage_app_dna" to LearningStepCopy(
        titleId = "Kebiasaan & App DNA Pengguna",
        titleEn = "Usage Habits & App DNA",
        descId = "Mempelajari aplikasi yang sering dibuka, pola scroll/gaming, dan ritme layar.",
        descEn = "Learns frequently used apps, scroll/gaming habits, and natural display cadence.",
    ),
    "autonomous_readiness" to LearningStepCopy(
        titleId = "Validasi Kalibrasi & Evaluasi 6 Jam",
        titleEn = "Calibration Validation & 6h Self-Evaluation",
        descId = "Setelah kalibrasi 24–48 jam selesai, daemon beralih ke evaluasi drift otomatis tiap 6 jam.",
        descEn = "Graduates to continuous 6-hour drift self-evaluation once 24–48h calibration completes.",
    ),
)

private fun formatRemainingText(remainingSec: Long, isId: Boolean): String {
    if (remainingSec <= 0L) {
        return if (isId) "Finalisasi..." else "Finalizing..."
    }
    val hours = remainingSec / 3600L
    val mins = (remainingSec % 3600L) / 60L
    return if (hours > 0L) {
        if (isId) "~${hours}j ${mins}m tersisa" else "~${hours}h ${mins}m left"
    } else {
        if (isId) "~${mins.coerceAtLeast(1L)}m tersisa" else "~${mins.coerceAtLeast(1L)}m left"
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
    val warnInk = IosPalette.orange(dark)
    var expanded by remember(learning.active) { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
    ) {
        if (learning.active) {
            val progressFraction = (learning.overallProgressPct.coerceIn(0, 100)) / 100f
            BasicComponent(
                title = if (isIndonesian) "Kalibrasi Aktif" else "Active Calibration",
                summary = if (isIndonesian) {
                    "Langkah ${learning.completedSteps}/${learning.totalSteps} · ${formatRemainingText(learning.remainingSec, true)}"
                } else {
                    "Step ${learning.completedSteps}/${learning.totalSteps} · ${formatRemainingText(learning.remainingSec, false)}"
                },
                onClick = { expanded = !expanded },
                endActions = {
                    Text(
                        text = "${learning.overallProgressPct}%",
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.primary,
                    )
                },
            )
            LinearProgressIndicator(
                progress = progressFraction.coerceIn(0.02f, 1f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            )
            if (expanded) {
                if (learning.steps.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        learning.steps.forEach { step ->
                            LearningStepRow(
                                step = step,
                                isIndonesian = isIndonesian,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        text = if (isIndonesian) "Selesaikan" else "Finish",
                        onClick = onSkip,
                        enabled = !busy,
                        insideMargin = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
        } else {
            val driftDetected = learning.selfEvaluation.driftDetected
            val summaryText = buildString {
                append(
                    learning.selfEvaluation.summary.ifBlank {
                        if (isIndonesian) {
                            "Evaluasi & koreksi berkala setiap 6 jam"
                        } else {
                            "Self-evaluating every 6h"
                        }
                    },
                )
                if (learning.selfEvaluation.memoryDriftDetected) {
                    append(if (isIndonesian) " · Drift memori" else " · Memory drift")
                }
                if (learning.selfEvaluation.thermalDriftDetected) {
                    append(if (isIndonesian) " · Drift termal" else " · Thermal drift")
                }
            }
            BasicComponent(
                title = if (isIndonesian) "Evaluasi Mandiri" else "Self-Evaluation",
                summary = summaryText,
                onClick = { expanded = !expanded },
                endActions = {
                    Text(
                        text = "${learning.selfEvaluation.healthScore}/100",
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.Medium,
                        color = if (driftDetected) warnInk else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                },
            )
            if (expanded && learning.steps.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    learning.steps.forEach { step ->
                        LearningStepRow(
                            step = step,
                            isIndonesian = isIndonesian,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isIndonesian) {
                                "${learning.completedSteps}/${learning.totalSteps} langkah · ${learning.selfEvaluation.evalCount}x eval"
                            } else {
                                "${learning.completedSteps}/${learning.totalSteps} steps · ${learning.selfEvaluation.evalCount} evals"
                            },
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(
                            text = if (isIndonesian) "Kalibrasi Ulang" else "Recalibrate",
                            onClick = onRestart,
                            enabled = !busy,
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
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
) {
    val copy = LEARNING_STEP_COPY[step.id]
    val title = copy?.let { if (isIndonesian) it.titleId else it.titleEn } ?: step.id
    val desc = copy?.let { if (isIndonesian) it.descId else it.descEn }.orEmpty()
    val isDone = step.status == "completed"
    val isCurrent = step.status == "in_progress"
    val stateLabel = when {
        isDone -> if (isIndonesian) "Selesai" else "Done"
        isCurrent -> "${step.progressPct}%"
        else -> if (isIndonesian) "Menunggu" else "Pending"
    }
    val stateColor = when {
        isCurrent -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stateLabel,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.Medium,
                color = stateColor,
                maxLines = 1,
            )
        }
        if (desc.isNotBlank()) {
            Text(
                text = desc,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
