import React, { useState } from 'react';
import { CheckCircle2, ChevronDown, ChevronUp, Circle, Loader2, RefreshCw, ShieldCheck, Sparkles } from 'lucide-react';
import { SystemLearningStep, SystemLearningTelemetry } from '../engine/autonomousEngine';

interface SystemLearningCardProps {
  learning: SystemLearningTelemetry;
  isId: boolean;
  busy?: boolean;
  onSkip?: () => void;
  onRestart?: () => void;
}

interface StepCopy {
  titleId: string;
  titleEn: string;
  descId: string;
  descEn: string;
}

const STEP_COPY: Record<string, StepCopy> = {
  hardware_baseline: {
    titleId: '1. Pemetaan Hardware & Baseline OEM',
    titleEn: '1. Hardware & OEM Baseline Mapping',
    descId: 'Membaca SoC, kernel (termasuk kontrak Umbrella Kernel), klaster CPU/GPU, ZRAM, serta mengunci baseline swappiness & MGLRU pabrikan agar rollback selalu 100% utuh.',
    descEn: 'Reads SoC, kernel (including Umbrella Kernel contract), CPU/GPU clusters, ZRAM, and snapshots factory swappiness & MGLRU baselines for 100% lossless rollback.',
  },
  thermal_characterization: {
    titleId: '2. Karakterisasi Termal & Daya Sasis',
    titleEn: '2. Thermal & Chassis Power Characterization',
    descId: 'Mempelajari laju panas sasis, hambatan termal (R_theta), dan batas daya berkelanjutan (mW) untuk memperhalus pengendalian suhu secara mandiri.',
    descEn: 'Learns chassis heating rate, thermal resistance (R_theta), and sustainable power budget (mW) to sharpen live thermal pacing.',
  },
  silicon_edp_profiling: {
    titleId: '3. Pemetaan Kurva Efisiensi Silikon (EDP)',
    titleEn: '3. Silicon Efficiency Curve (EDP) Profiling',
    descId: 'Mengamati titik efisiensi terbaik (sweet spot) antara frekuensi CPU/GPU dan konsumsi daya pada perangkat ini.',
    descEn: 'Observes the optimal efficiency knee between CPU/GPU frequencies and power draw on this specific silicon.',
  },
  memory_storage_baseline: {
    titleId: '4. Observasi Pola Memori, ZRAM & Storage',
    titleEn: '4. Memory, ZRAM & Storage Pattern Observation',
    descId: 'Merekam pola penggunaan RAM, refault file, direct reclaim, dan ZRAM agar koreksi memori otomatis mencegah thrashing.',
    descEn: 'Records live RAM pressure, file refaults, direct reclaim, and ZRAM patterns so self-correcting VM tuning prevents thrashing.',
  },
  usage_app_dna: {
    titleId: '5. Pembelajaran Kebiasaan & App DNA Pengguna',
    titleEn: '5. User Habits & App DNA Learning',
    descId: 'Mengamati aplikasi yang sering dibuka di berbagai waktu (pagi, siang, sore, malam), pola scroll/gaming, dan ritme frame layar.',
    descEn: 'Learns frequently used apps across daily periods, interactive vs gaming habits, and natural display frame cadence.',
  },
  autonomous_readiness: {
    titleId: '6. Validasi Kalibrasi & Evaluasi Mandiri 6 Jam',
    titleEn: '6. Calibration Validation & 6h Self-Evaluation',
    descId: 'CoreFlow sudah aktif mengoptimasi sejak awal; setelah 24–48 jam kalibrasi selesai, daemon beralih ke audit & koreksi drift otomatis setiap 6 jam.',
    descEn: 'CoreFlow is already actively tuning; once 24–48h calibration completes, it graduates to continuous 6-hour drift self-correction.',
  },
};

function formatRemaining(sec: number, isId: boolean): string {
  if (!Number.isFinite(sec) || sec <= 0) {
    return isId ? 'Finalisasi...' : 'Finalizing...';
  }
  const h = Math.floor(sec / 3600);
  const m = Math.floor((sec % 3600) / 60);
  if (h > 0) {
    return isId ? `~${h}j ${m}m tersisa` : `~${h}h ${m}m left`;
  }
  return isId ? `~${Math.max(1, m)}m tersisa` : `~${Math.max(1, m)}m left`;
}

function formatTrigger(trigger: string, prevVersion: string, isId: boolean): string {
  switch (trigger) {
    case 'fresh_install':
      return isId ? 'Instalasi Baru' : 'Fresh Install';
    case 'version_upgrade':
      return prevVersion
        ? (isId ? `Upgrade v${prevVersion}` : `From v${prevVersion}`)
        : (isId ? 'Pembaruan' : 'Upgraded');
    case 'kernel_changed':
      return isId ? 'Kernel Baru' : 'Kernel Changed';
    case 'rom_changed':
      return isId ? 'ROM Baru' : 'ROM Updated';
    case 'manual_restart':
      return isId ? 'Kalibrasi Ulang' : 'Recalibrating';
    default:
      return isId ? 'Kalibrasi' : 'Calibration';
  }
}

export const SystemLearningCard: React.FC<SystemLearningCardProps> = ({
  learning,
  isId,
  busy = false,
  onSkip,
  onRestart,
}) => {
  const [expanded, setExpanded] = useState<boolean>(false);

  const renderStep = (step: SystemLearningStep) => {
    const copy = STEP_COPY[step.id];
    const title = copy ? (isId ? copy.titleId : copy.titleEn) : step.id;
    const desc = copy ? (isId ? copy.descId : copy.descEn) : '';
    const isDone = step.status === 'completed';
    const isCurrent = step.status === 'in_progress';

    return (
      <div
        key={step.id}
        className="rounded-2xl p-3 transition-colors"
        style={{
          background: isCurrent
            ? 'color-mix(in srgb, var(--cf-accent, #0a84ff) 8%, transparent)'
            : 'color-mix(in srgb, var(--cf-surface, rgba(128,128,128,0.06)) 65%, transparent)',
        }}
      >
        <div className="flex items-start gap-2.5">
          <div className="mt-0.5 shrink-0">
            {isDone ? (
              <CheckCircle2 className="h-4 w-4 text-emerald-500" />
            ) : isCurrent ? (
              <Loader2 className="h-4 w-4 animate-spin text-sky-500" />
            ) : (
              <Circle className="h-4 w-4 opacity-40" />
            )}
          </div>
          <div className="min-w-0 flex-1">
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold">{title}</span>
              <span className="shrink-0 whitespace-nowrap text-[11px] font-medium opacity-75">
                {isDone
                  ? (isId ? 'Selesai' : 'Done')
                  : isCurrent
                    ? `${step.progressPct}%`
                    : (isId ? 'Menunggu' : 'Pending')}
              </span>
            </div>
            {desc && (
              <p className="mt-1 text-[11px] leading-relaxed opacity-75">{desc}</p>
            )}
            {step.detail && (
              <p className="mt-1.5 rounded-lg bg-black/5 px-2 py-1 font-mono text-[10px] opacity-85 dark:bg-white/5">
                {step.detail}
              </p>
            )}
          </div>
        </div>
      </div>
    );
  };

  if (learning.active) {
    const currentStep =
      learning.steps.find((s) => s.id === learning.currentStepId) ??
      learning.steps.find((s) => s.status === 'in_progress');
    const currentCopy = currentStep ? STEP_COPY[currentStep.id] : undefined;
    const currentTitle = currentCopy
      ? (isId ? currentCopy.titleId : currentCopy.titleEn)
      : (currentStep?.id ?? '');

    return (
      <section
        className="rounded-3xl p-4 shadow-sm"
        style={{
          background: 'color-mix(in srgb, var(--cf-accent, #0a84ff) 7%, var(--cf-card, transparent))',
        }}
      >
        <div className="flex items-start justify-between gap-3">
          <div className="flex min-w-0 items-start gap-2.5">
            <div className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-2xl bg-sky-500/15 text-sky-500">
              <Sparkles className="h-5 w-5" />
            </div>
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-1.5">
                <span className="whitespace-nowrap rounded-full bg-sky-500/15 px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-sky-600 dark:text-sky-300">
                  {formatTrigger(learning.trigger, learning.previousVersion, isId)}
                </span>
                <span className="whitespace-nowrap rounded-full bg-emerald-500/15 px-2 py-0.5 text-[10px] font-semibold text-emerald-600 dark:text-emerald-300">
                  {isId ? 'Aktif · Kalibrasi' : 'Active · Calibrating'}
                </span>
              </div>
              <h3 className="mt-1.5 text-sm font-bold leading-snug">
                {isId ? 'Kalibrasi & Koreksi Mandiri Aktif' : 'Active Calibration & Self-Correction'}
              </h3>
              <p className="mt-1 text-xs opacity-75">
                {isId
                  ? 'Optimasi sudah bekerja sejak awal. Kalibrasi 24–48 jam berjalan di latar untuk memperhalus koreksi otomatis.'
                  : 'Optimization is already live. 24–48h background calibration continuously sharpens self-correction.'}
              </p>
            </div>
          </div>
        </div>

        <div className="mt-3.5">
          <div className="flex items-center justify-between gap-2 text-xs font-medium">
            <span className="truncate">
              {isId
                ? `${learning.completedSteps}/${learning.totalSteps} langkah · ${learning.overallProgressPct}%`
                : `${learning.completedSteps}/${learning.totalSteps} steps · ${learning.overallProgressPct}%`}
            </span>
            <span className="shrink-0 whitespace-nowrap opacity-75">
              {formatRemaining(learning.remainingSec, isId)}
            </span>
          </div>
          <div className="mt-1.5 h-1.5 w-full overflow-hidden rounded-full bg-black/10 dark:bg-white/10">
            <div
              className="h-full rounded-full bg-sky-500 transition-all duration-500"
              style={{ width: `${Math.max(4, learning.overallProgressPct)}%` }}
            />
          </div>
        </div>

        {!expanded && currentStep && (
          <div className="mt-2.5 flex items-center justify-between gap-2 rounded-xl bg-black/5 px-3 py-2 text-xs dark:bg-white/5">
            <span className="truncate font-medium">{currentTitle}</span>
            <span className="shrink-0 whitespace-nowrap font-semibold text-sky-500">
              {currentStep.progressPct}%
            </span>
          </div>
        )}

        {expanded && (
          <div className="mt-3 space-y-2">
            {learning.steps.map(renderStep)}
          </div>
        )}

        <div className="mt-3 flex items-center justify-between gap-2 pt-1">
          <button
            type="button"
            onClick={() => setExpanded((v) => !v)}
            className="shrink-0 whitespace-nowrap rounded-xl bg-black/5 px-3 py-1.5 text-xs font-medium opacity-80 transition hover:bg-black/10 dark:bg-white/10 dark:hover:bg-white/15"
          >
            {expanded
              ? (isId ? 'Sembunyikan' : 'Hide Steps')
              : (isId ? `Detail (${learning.totalSteps})` : `Details (${learning.totalSteps})`)}
          </button>
          {onSkip && (
            <button
              type="button"
              disabled={busy}
              onClick={onSkip}
              className="shrink-0 whitespace-nowrap rounded-xl bg-black/10 px-3.5 py-1.5 text-xs font-semibold transition hover:bg-black/15 disabled:opacity-50 dark:bg-white/15 dark:hover:bg-white/20"
            >
              {isId ? 'Selesaikan' : 'Finish'}
            </button>
          )}
        </div>
      </section>
    );
  }

  return (
    <section
      className="rounded-3xl border p-3.5"
      style={{
        borderColor: learning.selfEvaluation.driftDetected
          ? 'rgba(245, 158, 11, 0.45)'
          : 'var(--cf-border, rgba(128,128,128,0.2))',
        background: 'var(--cf-card, transparent)',
      }}
    >
      <div className="flex items-center justify-between gap-2">
        <button
          type="button"
          onClick={() => setExpanded((v) => !v)}
          className="flex min-w-0 flex-1 items-center gap-2.5 text-left"
        >
          <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-emerald-500/15 text-emerald-500">
            <ShieldCheck className="h-4 w-4" />
          </div>
          <div className="min-w-0 flex-1">
            <div className="flex items-center gap-2">
              <span className="truncate text-xs font-bold">
                {isId ? 'Evaluasi Mandiri Aktif' : 'Autonomous Self-Evaluation Active'}
              </span>
              <span className="rounded-full bg-emerald-500/15 px-2 py-0.5 text-[10px] font-semibold text-emerald-600 dark:text-emerald-300">
                {learning.selfEvaluation.healthScore}/100
              </span>
            </div>
            <p className="truncate text-[11px] opacity-70">
              {learning.selfEvaluation.summary ||
                (isId
                  ? 'Kalibrasi awal selesai · evaluasi & koreksi sistem secara berkala'
                  : 'Initial calibration complete · self-evaluating system periodically')}
            </p>
            {learning.selfEvaluation.driftDetected && (
              <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
                {learning.selfEvaluation.memoryDriftDetected && (
                  <span className="rounded-full bg-amber-500/15 px-2 py-0.5 text-[10px] font-semibold text-amber-600 dark:text-amber-300">
                    {isId ? 'Drift Memori · Preload Dijeda' : 'Memory Drift · Preload Paused'}
                  </span>
                )}
                {learning.selfEvaluation.thermalDriftDetected && (
                  <span className="rounded-full bg-orange-500/15 px-2 py-0.5 text-[10px] font-semibold text-orange-600 dark:text-orange-300">
                    {isId ? 'Drift Termal · Headroom Diredam' : 'Thermal Drift · Headroom Damped'}
                  </span>
                )}
                <span className="text-[10px] opacity-65">
                  {isId ? 'Pemulihan otomatis tiap 15m' : 'Auto-recovery check every 15m'}
                </span>
              </div>
            )}
          </div>
          {expanded ? <ChevronUp className="h-4 w-4 opacity-60" /> : <ChevronDown className="h-4 w-4 opacity-60" />}
        </button>
      </div>

      {expanded && (
        <div className="mt-3 space-y-2 border-t border-black/10 pt-3 dark:border-white/10">
          <div className="flex items-center justify-between gap-2 text-[11px] opacity-75">
            <span className="truncate">
              {isId
                ? `Jejak (${learning.completedSteps}/${learning.totalSteps}) · ${learning.selfEvaluation.evalCount}x eval`
                : `Trail (${learning.completedSteps}/${learning.totalSteps}) · ${learning.selfEvaluation.evalCount} evals`}
            </span>
            {onRestart && (
              <button
                type="button"
                disabled={busy}
                onClick={onRestart}
                className="inline-flex shrink-0 items-center gap-1 whitespace-nowrap rounded-lg bg-black/5 px-2.5 py-1 text-[11px] font-semibold hover:bg-black/10 disabled:opacity-50 dark:bg-white/10 dark:hover:bg-white/15"
              >
                <RefreshCw className="h-3 w-3" />
                {isId ? 'Kalibrasi Ulang' : 'Recalibrate'}
              </button>
            )}
          </div>
          {learning.steps.map(renderStep)}
        </div>
      )}
    </section>
  );
};
