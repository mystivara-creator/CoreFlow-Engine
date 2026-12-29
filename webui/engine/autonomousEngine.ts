/**
 * CFAE System Framework / CoreFlow Engine v6.3.0 — Unified Zero-Profile Autonomous WebUI Data Contract, Validators & Preview Simulator.
 */

export type PerformanceProfile = 'autonomous' | 'balanced' | 'smoothness' | 'battery' | 'gaming';
export type AppRuleCategory = 'default' | 'gaming' | 'smoothness' | 'battery' | 'excluded';

export interface AppDnaEntrySummary {
  pkg: string;
  uclampBias: number;
  efficiencyWeight: number;
  samples: number;
  launches: number;
}

export type ContextModeName =
  | 'BOOT_SETTLE'
  | 'LAUNCH_BURST'
  | 'INTERACTIVE'
  | 'GAMING'
  | 'EFFICIENCY'
  | 'SCREEN_OFF'
  | 'EXCLUDED'
  | 'THERMAL_GUARD'
  | 'THERMAL_EMERGENCY';

export interface CoreFlowFeatures {
  frameSmoothness: boolean;
  storageBurst: boolean;
  memoryGuard: boolean;
  thermalPacing: boolean;
  batteryStepCharging: boolean;
  idleCompaction: boolean;
  predictivePreload: boolean;
  cameraBoost: boolean;
}

export interface HyperFluidTelemetry {
  idleCompactions: number;
  predictivePreloads: number;
  lastPredictedPackage: string;
  cameraChainActive: boolean;
  mediaPipelineActive: boolean;
  memoryHealthPct: number;
  framePacingAvailable: boolean;
  measuredFps: number;
  jankRatio: number | null;
  appDnaLearned: number;
  activeAppBias: number;
  activeAppEfficiencyWeight: number;
  appDnaFlushCount: number;
  chargingDamped: boolean;
}

export interface TamperGuardTelemetry {
  enabled: boolean;
  lockedNodes: number;
  guardedNodes: number;
  guardedPaths: string[];
  quarantinedNodes: number;
  totalEvents: number;
}

export interface CoupledOrchestrationTelemetry {
  regime: number;
  memoryBusScale: number;
  gpuHeadroomScale?: number;
  waterfillPowerTransferPct?: number;
  schedulerResponsivenessScale: number;
  thermalStepdownLead: number;
  couplingMask: number;
  memoryBusNodes: number;
}

export interface CoreFlowPowerConfig {
  bypassCharging: boolean;
  bypassOnGaming: boolean;
  chargeLimitPct: number;
}

export interface CoreFlowAppRules {
  gaming: string[];
  smoothness: string[];
  battery: string[];
  excluded: string[];
}

export interface CoreFlowActuatorStats {
  perThreadUclampSupported: boolean;
  boostedTids: number;
  threadUclampMin: number;
  threadUclampMax: number;
  storageBurstActive: boolean;
  readAheadKb: number;
  backgroundIsolated: boolean;
  prereadFiles: number;
  prereadBytes: number;
  managedEnvelopeNodes: number;
  easTopAppCapPct: number;
  easCappedGroups: number;
  semanticKnobsDiscovered: number;
  semanticKnobsActive: number;
  memoryBusKnobs: number;
  semanticKnobLeaves: string[];
  contendedNodes: number;
  contendedPaths: string[];
  oemYieldedNodes: number;
  oemYieldedPaths: string[];
}

export interface UmbrellaKernelCapabilities {
  uclampTask: boolean;
  uclampTaskGroup: boolean;
  schedstats: boolean;
  psi: boolean;
  lruGen: boolean;
  tcpBbr: boolean;
  ufsHcd: boolean;
  zramWriteback: boolean;
  bypassChargingGki: boolean;
  frameP99NativeGki: boolean;
  memoryBusDevfreqGki: boolean;
}

export interface UmbrellaKernelInfo {
  detected: boolean;
  source: 'sysfs' | 'proc_version' | 'none';
  schemaVersion: number;
  provider: string;
  kmiSafe: boolean;
  capabilities: UmbrellaKernelCapabilities;
}

export interface CoreFlowHardwareInfo {
  socModel: string;
  kernelVersion: string;
  storageType: string;
  gpuModel: string;
  ramBytes: number;
  zramBytes: number;
  refreshHz: number;
  cpuClusters: number;
  mglruAvailable: boolean;
  cgroupV2Available: boolean;
  umbrellaKernel: UmbrellaKernelInfo;
}

export interface CpuClusterSnapshot {
  role: string;
  governor: string;
  curKhz: number;
  minKhz: number;
  maxKhz: number;
  capacity: number;
}

export interface ThermalZoneSnapshot {
  id: string;
  type: string;
  category: string;
  celsius: number;
}

export interface MemorySnapshot {
  totalBytes: number;
  availableBytes: number;
  swapTotalBytes: number;
  swapFreeBytes: number;
}

export interface DecisionEpisode {
  id: number;
  tsMs: number;
  domain: string;
  trigger: string;
  action: string;
  outcome: string;
  socTempC: number | null;
  renderPressure: number;
  capacityScale: number;
}

export interface BatteryPowerTelemetry {
  available: boolean;
  charging: boolean;
  fastCharging: boolean;
  thermalStepActive: boolean;
  bypassSupported: boolean;
  bypassActive: boolean;
  bypassReason: string;
  bypassMode?: 'power_path' | 'charge_pause' | 'unsupported';
  bypassHardwareVerified?: boolean;
  capacityPct: number | null;
  temperatureCelsius: number | null;
  currentMa: number;
  voltageMv: number;
  powerMw: number;
  chargeLimitUa: number;
  oemBaselineUa: number;
  status: string;
  smartChargingState?: string;
  sohPct?: number | null;
  cycleCount?: number | null;
  kernelHealth?: string;
  internalResistanceMohm?: number | null;
  voltageSagActive?: boolean;
  socCliffDetected?: boolean;
  degradedCellShield?: boolean;
  cellHealthGrade?: string;
  cellHealthReason?: string;
  batteryTechnology?: string;
  batteryAuthentic?: 'authentic' | 'aftermarket' | 'unknown';
  batteryModel?: string;
  cellJouleLossMw?: number;
  electrochemicalScaleCap?: number;
}

export interface SessionSummary {
  uptimeSec: number;
  launchBursts: number;
  thermalGuardEvents: number;
  avgSocTempCelsius: number | null;
  peakSocTempCelsius: number | null;
  avgCapacityScale: number;
}

export interface HistorySample {
  ts: number;
  temp: number | null;
  pressure: number;
  cpu: number;
  scale: number;
  mode: string;
}

export interface ThermalModelTelemetry {
  valid: boolean;
  confidence: number;
  steps: number;
  closedLoopActive: boolean;
  chassisFused: boolean;
  powerBudgetMw: number | null;
  rThetaCPerW: number | null;
  tauSec: number | null;
  sustainablePowerMw: number | null;
  twinFlushes?: number;
}

export interface SiliconEdpTelemetry {
  calibrated: boolean;
  confidence: number;
  blend: number;
  kneeScale: number;
  powerExponent: number;
  effectiveExponent: number;
  samples: number;
  populatedBins: number;
}

export interface CausalDomainTelemetry {
  key: string;
  state: string;
  samples: number;
  score: number;
  confidence: number;
  bypassReason?: string;
}

export interface CausalVerificationTelemetry {
  effectiveCount: number;
  bypassedCount: number;
  domains: CausalDomainTelemetry[];
}

export interface GraphicsTelemetry {
  gpuVendor: string;
  gpuModel: string;
  vulkanAvailable: boolean;
  vulkanHal: string;
  vulkanDriverPath: string;
  angleAvailable: boolean;
  customDriverDetected: boolean;
  customDriverName: string;
  hwuiRenderer: string;
  renderEngineBackend: string;
  eglDriver: string;
  foregroundApi: string;
  vulkanPipelineBoost: boolean;
}

export interface DaemonIntelligenceTelemetry {
  awakeCadenceHz: number;
  suppressedFalseJanks: number;
  preloaderBucket: string;
  preloaderDwellFiltered: number;
  sensorHealth: string;
}

export interface SynapticGanglionTelemetry {
  id: string;
  excitatory: number;
  inhibitory: number;
  confidence: number;
  vetoMask: number;
}

export interface SynapticConsensusTelemetry {
  netExcitation: number;
  netInhibition: number;
  coherenceScore: number;
  recommendedHeadroom: number;
  allowGaming: boolean;
  allowPerformanceGov: boolean;
  allowAutoBypass: boolean;
  allowSpeculativeBoost: boolean;
  allowMemoryPrefetch: boolean;
}

export interface SynapticContextBeliefTelemetry {
  gamingProb: number;
  interactiveProb: number;
  mediaProb: number;
  cameraProb: number;
  idleProb: number;
  gamingLatched: boolean;
}

export interface SynapticCortexTelemetry {
  tickCount: number;
  dominantIntent: string;
  bottleneck: string;
  vetoMask: number;
  activeVetoes: string[];
  consensus: SynapticConsensusTelemetry;
  contextBelief: SynapticContextBeliefTelemetry;
  ganglia: SynapticGanglionTelemetry[];
}

export interface CoreFlowV5Status {
  version: string;
  running: boolean;
  pid: number;
  profile: PerformanceProfile;
  effectiveProfile: PerformanceProfile;
  autonomousRegime: string;
  lowBatteryEco: boolean;
  inspectionMode: boolean;
  mode: ContextModeName;
  bootSettleActive: boolean;
  bootSettleDurationSec: number;
  bootSettleExitReason: string;
  bootRampProgress: number;
  foregroundPackage: string;
  foregroundPid: number;
  capacityScale: number;
  thermalGuard: boolean;
  socTempCelsius: number | null;
  batteryTempCelsius: number | null;
  thermalPressure: number;
  thermalVelocityCpm: number;
  thermalSource: string;
  cpuUtilPct: number;
  renderPressure: number;
  gpuBusyPct: number | null;
  cpuPsi: number | null;
  memPsi: number | null;
  ioPsi: number | null;
  aiPredicted10s: number;
  aiConfidence: number;
  baselineNodesSnapshotted: number;
  recoveryPending: boolean;
  features: CoreFlowFeatures;
  hyperFluid: HyperFluidTelemetry;
  thermalModel?: ThermalModelTelemetry;
  siliconEdp?: SiliconEdpTelemetry;
  causalVerification?: CausalVerificationTelemetry;
  tamperGuard: TamperGuardTelemetry;
  coupledOrchestration: CoupledOrchestrationTelemetry;
  conflictingModules: string[];
  powerConfig: CoreFlowPowerConfig;
  apps: CoreFlowAppRules;
  appDnaEntries: AppDnaEntrySummary[];
  actuators: CoreFlowActuatorStats;
  hardware: CoreFlowHardwareInfo;
  graphics: GraphicsTelemetry;
  daemonIntelligence: DaemonIntelligenceTelemetry;
  synapticCortex?: SynapticCortexTelemetry;
  systemLearning: SystemLearningTelemetry;
  memory: MemorySnapshot;
  cpuClusters: CpuClusterSnapshot[];
  thermalZones: ThermalZoneSnapshot[];
  episodes: DecisionEpisode[];
  batteryPower: BatteryPowerTelemetry;
  session: SessionSummary;
  history: HistorySample[];
}

export interface SystemLearningStep {
  id: string;
  status: 'pending' | 'in_progress' | 'completed';
  progressPct: number;
  detail: string;
}

export interface SystemSelfEvaluation {
  enabled: boolean;
  evalCount: number;
  lastEvalEpochMs: number;
  healthScore: number;
  driftDetected: boolean;
  memoryDriftDetected: boolean;
  thermalDriftDetected: boolean;
  summary: string;
}

export interface SystemLearningTelemetry {
  active: boolean;
  phase: 'observing' | 'active_self_evaluating';
  trigger: string;
  previousVersion: string;
  currentVersion: string;
  startedEpochMs: number;
  elapsedSec: number;
  activeObservedSec: number;
  minWindowSec: number;
  maxWindowSec: number;
  remainingSec: number;
  overallProgressPct: number;
  completedSteps: number;
  totalSteps: number;
  currentStepId: string;
  selfEvaluation: SystemSelfEvaluation;
  steps: SystemLearningStep[];
}

export interface ReactionLogEvent {
  id: string;
  timestamp: string;
  type: 'INFO' | 'THERMAL' | 'BOOST' | 'BASELINE';
  tag: string;
  message: string;
}

export interface PillarReadinessItem {
  id: string;
  name: string;
  ready: boolean;
  detail: string;
}

export function formatAutonomousRegime(regime: string, isId: boolean): string {
  switch (regime) {
    case 'paused_oem':
      return isId ? 'Dijeda (OEM A/B)' : 'Paused (OEM A/B)';
    case 'thermal_emergency':
      return isId ? 'Darurat Termal' : 'Thermal Emergency';
    case 'thermal_guard':
      return 'Thermal Guard';
    case 'boot_settle':
      return isId ? 'Tenang Pasca-Boot' : 'Boot Settle';
    case 'system_learning':
      return isId ? 'Mengamati Sistem (1-2 Hari)' : 'Observing System (1-2 Days)';
    case 'excluded_oem':
      return isId ? 'Stock OEM (Dikecualikan)' : 'Stock OEM (Excluded)';
    case 'screen_off':
      return isId ? 'Layar Mati' : 'Screen Off';
    case 'gaming_3d':
      return isId ? '3D Gaming Otomatis' : 'Auto 3D Gaming';
    case 'launch_burst':
      return 'Launch Burst';
    case 'low_battery_eco':
      return isId ? 'Hemat Baterai Otomatis (≤20%)' : 'Low-Battery Auto-Eco (≤20%)';
    case 'thermal_pacing':
    case 'cool_glide':
      return isId ? 'Kendali Termal EAS' : 'EAS Thermal Pacing';
    case 'interactive_scroll':
      return isId ? 'Scroll Responsif' : 'Interactive Scroll';
    default:
      return isId ? 'Tenang & Dingin' : 'Idle Cool';
  }
}

export const PROFILE_META: Record<
  PerformanceProfile,
  { label: string; tagline: string; taglineId: string }
> = {
  autonomous: {
    label: 'Autonomous',
    tagline: '100% Zero-Profile unified real-time engine',
    taglineId: 'Mesin otonom murni 100% tanpa profil manual',
  },
  balanced: {
    label: 'Autonomous',
    tagline: 'Smart daily speed, fluidity & cool battery',
    taglineId: 'Seimbang: mulus, buka cepat & baterai adem',
  },
  smoothness: {
    label: 'Smoothness',
    tagline: 'Higher UI & SurfaceFlinger floor for locked scrolling',
    taglineId: 'Floor UI & SurfaceFlinger lebih tinggi untuk scroll mulus',
  },
  battery: {
    label: 'Auto-Eco',
    tagline: 'Lean launch burst & rapid core sleep for max SOT',
    taglineId: 'Efisiensi maksimum & suhu dingin untuk daya tahan harian',
  },
  gaming: {
    label: 'Auto 3D Gaming',
    tagline: 'Sustained frame pacing, I/O isolation & PID thermal guard',
    taglineId: 'Frame stabil, isolasi background & penjaga termal PID',
  },
};

export const MODE_LABELS: Record<
  string,
  { label: string; labelId: string; tone: 'success' | 'warning' | 'error' | 'neutral' }
> = {
  BOOT_SETTLE: { label: 'Boot Settle', labelId: 'Tenang Pasca-Boot', tone: 'neutral' },
  LAUNCH_BURST: { label: 'Launch Burst', labelId: 'Lonjakan Buka', tone: 'success' },
  INTERACTIVE: { label: 'Interactive', labelId: 'Interaktif', tone: 'success' },
  GAMING: { label: 'Gaming', labelId: 'Gaming', tone: 'success' },
  EFFICIENCY: { label: 'Efficiency', labelId: 'Efisiensi', tone: 'neutral' },
  SCREEN_OFF: { label: 'Screen Off', labelId: 'Layar Mati', tone: 'neutral' },
  EXCLUDED: { label: 'OEM Stock', labelId: 'OEM Standar', tone: 'neutral' },
  THERMAL_GUARD: { label: 'Thermal Guard', labelId: 'Jaga Suhu', tone: 'warning' },
  THERMAL_EMERGENCY: { label: 'Thermal Cutoff', labelId: 'Darurat Suhu', tone: 'error' },
};

const isRecord = (v: unknown): v is Record<string, unknown> =>
  typeof v === 'object' && v !== null && !Array.isArray(v);

const isFiniteNum = (v: unknown): v is number =>
  typeof v === 'number' && Number.isFinite(v);

const PACKAGE_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{1,126}$/;

export function isValidPackageName(pkg: string): boolean {
  const trimmed = pkg.trim();
  return PACKAGE_RE.test(trimmed) && trimmed.includes('.');
}

export function sanitizePackageList(packages: string[]): string[] {
  const seen = new Set<string>();
  const out: string[] = [];
  for (const raw of packages) {
    const trimmed = raw.trim();
    if (!isValidPackageName(trimmed)) continue;
    const key = trimmed.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(trimmed);
    if (out.length >= 64) break;
  }
  return out;
}

export function parseInstalledPackages(rawPmOutput: string): string[] {
  const pkgs: string[] = [];
  for (const line of rawPmOutput.split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    const pkg = trimmed.startsWith('package:') ? trimmed.slice('package:'.length).trim() : trimmed;
    if (isValidPackageName(pkg)) pkgs.push(pkg);
  }
  return Array.from(new Set(pkgs)).sort((a, b) => a.localeCompare(b));
}

export function getPackageRuleCategory(apps: CoreFlowAppRules, pkg: string): AppRuleCategory {
  const lower = pkg.trim().toLowerCase();
  if (!lower) return 'default';
  if (apps.excluded.some((x) => x.toLowerCase() === lower)) return 'excluded';
  if (apps.gaming.some((x) => x.toLowerCase() === lower)) return 'gaming';
  if (apps.smoothness.some((x) => x.toLowerCase() === lower)) return 'smoothness';
  if (apps.battery.some((x) => x.toLowerCase() === lower)) return 'battery';
  return 'default';
}

export function assignPackageRule(
  apps: CoreFlowAppRules,
  rawPkg: string,
  category: AppRuleCategory
): CoreFlowAppRules {
  const pkg = rawPkg.trim();
  if (!isValidPackageName(pkg)) return apps;
  const lower = pkg.toLowerCase();
  const next: CoreFlowAppRules = {
    gaming: apps.gaming.filter((x) => x.toLowerCase() !== lower),
    smoothness: apps.smoothness.filter((x) => x.toLowerCase() !== lower),
    battery: apps.battery.filter((x) => x.toLowerCase() !== lower),
    excluded: apps.excluded.filter((x) => x.toLowerCase() !== lower),
  };
  if (category !== 'default') {
    next[category] = sanitizePackageList([...next[category], pkg]);
  }
  return next;
}

export function formatDuration(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) return '0m';
  const total = Math.floor(seconds);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  if (h > 0) return `${h}h ${m}m`;
  if (m > 0) return `${m}m ${s}s`;
  return `${s}s`;
}

export function computePillarReadiness(status: CoreFlowV5Status): {
  readyCount: number;
  total: number;
  pillars: PillarReadinessItem[];
} {
  const p1 = status.actuators.perThreadUclampSupported && status.features.frameSmoothness;
  const p2 = status.hardware.storageType !== 'Unknown' && status.features.storageBurst;
  const p3 = status.features.memoryGuard;
  const p4 = status.features.thermalPacing && status.thermalSource !== 'unavailable';
  const pillars: PillarReadinessItem[] = [
    {
      id: 'p1',
      name: 'Frame Smoothness',
      ready: p1,
      detail: status.actuators.perThreadUclampSupported
        ? `Per-TID UClamp (${status.actuators.boostedTids} TIDs)`
        : 'Kernel lacks per-TID UClamp',
    },
    {
      id: 'p2',
      name: 'Storage Burst & QoS',
      ready: p2,
      detail:
        status.hardware.storageType !== 'Unknown'
          ? `${status.hardware.storageType} · ${status.actuators.readAheadKb || 'OEM'} KB`
          : 'Storage queue pending',
    },
    {
      id: 'p3',
      name: 'Memory & Pre-Read',
      ready: p3,
      detail: status.hardware.mglruAvailable
        ? `MGLRU Active · ${status.actuators.prereadFiles} prefetched`
        : `Adaptive VM · ${status.actuators.prereadFiles} prefetched`,
    },
    {
      id: 'p4',
      name: 'Thermal PID Guard',
      ready: p4,
      detail: `${Math.round(status.capacityScale * 100)}% headroom`,
    },
  ];
  return {
    readyCount: pillars.filter((p) => p.ready).length,
    total: 4,
    pillars,
  };
}

const ALLOWED_SET_CONFIG_KEYS = new Set([
  'profile',
  'inspection_mode',
  'enable_frame_smoothness',
  'enable_storage_burst',
  'enable_memory_guard',
  'enable_thermal_pacing',
  'enable_battery_step_charging',
  'enable_idle_compaction',
  'enable_predictive_preload',
  'enable_camera_boost',
  'bypass_charging',
  'bypass_on_gaming',
  'charge_limit_pct',
  'gaming_apps',
  'smoothness_apps',
  'battery_apps',
  'excluded_apps',
]);

const APP_LIST_KEYS = new Set(['gaming_apps', 'smoothness_apps', 'battery_apps', 'excluded_apps']);

// Builds a shell-safe single-quoted argument string for `coreflowd --set-config`.
export function buildSafeSetConfigArg(key: string, value: string): string | null {
  if (!ALLOWED_SET_CONFIG_KEYS.has(key)) return null;
  if (key === 'profile') {
    if (!['autonomous', 'balanced', 'smoothness', 'battery', 'gaming'].includes(value)) return null;
  } else if (key === 'charge_limit_pct') {
    if (!/^\d{1,3}$/.test(value)) return null;
    const num = Number(value);
    if (!(num === 0 || (num >= 60 && num <= 95))) return null;
  } else if (APP_LIST_KEYS.has(key)) {
    if (value.length > 0) {
      const items = value.split(',').map((s) => s.trim()).filter(Boolean);
      if (items.some((item) => !isValidPackageName(item))) return null;
      value = sanitizePackageList(items).join(',');
    }
  } else {
    if (value !== 'true' && value !== 'false') return null;
  }
  return `'${key}=${value}'`;
}

const parseProfile = (raw: unknown): PerformanceProfile =>
  raw === 'autonomous' || raw === 'smoothness' || raw === 'battery' || raw === 'gaming' ? raw : 'autonomous';

export function parseV5Status(raw: unknown): CoreFlowV5Status {
  if (!isRecord(raw)) throw new Error('Invalid status JSON root');
  if (
    typeof raw.running !== 'boolean' ||
    !isFiniteNum(raw.pid) ||
    typeof raw.mode !== 'string' ||
    !isRecord(raw.features) ||
    !isRecord(raw.apps) ||
    !isRecord(raw.actuators) ||
    !isRecord(raw.hardware) ||
    !isRecord(raw.batteryPower)
  ) {
    throw new Error('Unexpected CoreFlow status schema');
  }
  const profile = parseProfile(raw.profile);
  const effectiveProfile = typeof raw.effectiveProfile === 'string' ? parseProfile(raw.effectiveProfile) : profile;

  const features = raw.features;
  const hf = isRecord(raw.hyperFluid) ? raw.hyperFluid : {};
  const tg = isRecord(raw.tamperGuard) ? raw.tamperGuard : {};
  const co = isRecord(raw.coupledOrchestration) ? raw.coupledOrchestration : {};
  const powerCfg = isRecord(raw.powerConfig) ? raw.powerConfig : {};
  const apps = raw.apps;
  const actuators = raw.actuators;
  const hw = raw.hardware;
  const mem = isRecord(raw.memory) ? raw.memory : {};
  const batt = raw.batteryPower;
  const sess = isRecord(raw.session) ? raw.session : {};
  const historyRaw = Array.isArray(raw.history) ? raw.history : [];
  const clustersRaw = Array.isArray(raw.cpuClusters) ? raw.cpuClusters : [];
  const zonesRaw = Array.isArray(raw.thermalZones) ? raw.thermalZones : [];
  const episodesRaw = Array.isArray(raw.episodes) ? raw.episodes : [];
  const appDnaRaw = Array.isArray(raw.appDnaEntries) ? raw.appDnaEntries : [];

  return {
    version: typeof raw.version === 'string' ? raw.version : '6.3.0',
    running: raw.running,
    pid: raw.pid,
    profile,
    effectiveProfile,
    autonomousRegime: typeof raw.autonomousRegime === 'string' && raw.autonomousRegime.length > 0
      ? raw.autonomousRegime
      : 'idle_cool',
    lowBatteryEco: raw.lowBatteryEco === true,
    inspectionMode: raw.inspectionMode === true,
    mode: (raw.mode as ContextModeName) ?? 'EFFICIENCY',
    bootSettleActive: raw.bootSettleActive === true,
    bootSettleDurationSec: isFiniteNum(raw.bootSettleDurationSec) ? raw.bootSettleDurationSec : 0,
    bootSettleExitReason:
      typeof raw.bootSettleExitReason === 'string' ? raw.bootSettleExitReason : 'warm_daemon_restart',
    bootRampProgress: isFiniteNum(raw.bootRampProgress)
      ? Math.max(0, Math.min(1, raw.bootRampProgress))
      : 1,
    foregroundPackage: typeof raw.foregroundPackage === 'string' ? raw.foregroundPackage : '',
    foregroundPid: isFiniteNum(raw.foregroundPid) ? raw.foregroundPid : 0,
    capacityScale: isFiniteNum(raw.capacityScale) ? Math.max(0.2, Math.min(1, raw.capacityScale)) : 1,
    thermalGuard: raw.thermalGuard === true,
    socTempCelsius: isFiniteNum(raw.socTempCelsius) ? raw.socTempCelsius : null,
    batteryTempCelsius: isFiniteNum(raw.batteryTempCelsius) ? raw.batteryTempCelsius : null,
    thermalPressure: isFiniteNum(raw.thermalPressure) ? raw.thermalPressure : 0,
    thermalVelocityCpm: isFiniteNum(raw.thermalVelocityCpm) ? raw.thermalVelocityCpm : 0,
    thermalSource: typeof raw.thermalSource === 'string' ? raw.thermalSource : 'unavailable',
    cpuUtilPct: isFiniteNum(raw.cpuUtilPct) ? raw.cpuUtilPct : 0,
    renderPressure: isFiniteNum(raw.renderPressure) ? Math.max(0, Math.min(1, raw.renderPressure)) : 0,
    gpuBusyPct: isFiniteNum(raw.gpuBusyPct) ? raw.gpuBusyPct : null,
    cpuPsi: isFiniteNum(raw.cpuPsi) ? raw.cpuPsi : null,
    memPsi: isFiniteNum(raw.memPsi) ? raw.memPsi : null,
    ioPsi: isFiniteNum(raw.ioPsi) ? raw.ioPsi : null,
    aiPredicted10s: isFiniteNum(raw.aiPredicted10s) ? raw.aiPredicted10s : 0,
    aiConfidence: isFiniteNum(raw.aiConfidence) ? raw.aiConfidence : 0,
    baselineNodesSnapshotted: isFiniteNum(raw.baselineNodesSnapshotted) ? raw.baselineNodesSnapshotted : 0,
    recoveryPending: raw.recoveryPending === true,
    features: {
      frameSmoothness: features.frameSmoothness !== false,
      storageBurst: features.storageBurst !== false,
      memoryGuard: features.memoryGuard !== false,
      thermalPacing: features.thermalPacing !== false,
      batteryStepCharging: features.batteryStepCharging !== false,
      idleCompaction: features.idleCompaction !== false,
      predictivePreload: features.predictivePreload !== false,
      cameraBoost: features.cameraBoost !== false,
    },
    hyperFluid: {
      idleCompactions: isFiniteNum(hf.idleCompactions) ? hf.idleCompactions : 0,
      predictivePreloads: isFiniteNum(hf.predictivePreloads) ? hf.predictivePreloads : 0,
      lastPredictedPackage: typeof hf.lastPredictedPackage === 'string' ? hf.lastPredictedPackage : '',
      cameraChainActive: hf.cameraChainActive === true,
      mediaPipelineActive: hf.mediaPipelineActive === true,
      memoryHealthPct: isFiniteNum(hf.memoryHealthPct) ? hf.memoryHealthPct : 100,
      framePacingAvailable: hf.framePacingAvailable === true,
      measuredFps: isFiniteNum(hf.measuredFps) ? hf.measuredFps : 0,
      jankRatio: isFiniteNum(hf.jankRatio) ? hf.jankRatio : null,
      appDnaLearned: isFiniteNum(hf.appDnaLearned) ? hf.appDnaLearned : 0,
      activeAppBias: isFiniteNum(hf.activeAppBias) ? hf.activeAppBias : 1.0,
      activeAppEfficiencyWeight: isFiniteNum(hf.activeAppEfficiencyWeight) ? hf.activeAppEfficiencyWeight : 1.0,
      appDnaFlushCount: isFiniteNum(hf.appDnaFlushCount) ? hf.appDnaFlushCount : 0,
      chargingDamped: hf.chargingDamped === true,
    },
    thermalModel: (() => {
      const tm = (raw.thermalModel && typeof raw.thermalModel === 'object'
        ? raw.thermalModel
        : {}) as Record<string, unknown>;
      return {
        valid: tm.valid === true,
        confidence: isFiniteNum(tm.confidence) ? tm.confidence : 0,
        steps: isFiniteNum(tm.steps) ? tm.steps : 0,
        closedLoopActive: tm.closedLoopActive === true,
        chassisFused: tm.chassisFused === true,
        powerBudgetMw: isFiniteNum(tm.powerBudgetMw) ? tm.powerBudgetMw : null,
        rThetaCPerW: isFiniteNum(tm.rThetaCPerW) ? tm.rThetaCPerW : null,
        tauSec: isFiniteNum(tm.tauSec) ? tm.tauSec : null,
        sustainablePowerMw: isFiniteNum(tm.sustainablePowerMw) ? tm.sustainablePowerMw : null,
        twinFlushes: isFiniteNum(tm.twinFlushes) ? tm.twinFlushes : 0,
      };
    })(),
    siliconEdp: (() => {
      const edp = (raw.siliconEdp && typeof raw.siliconEdp === 'object'
        ? raw.siliconEdp
        : {}) as Record<string, unknown>;
      return {
        calibrated: edp.calibrated === true,
        confidence: isFiniteNum(edp.confidence) ? edp.confidence : 0,
        blend: isFiniteNum(edp.blend) ? edp.blend : 0,
        kneeScale: isFiniteNum(edp.kneeScale) ? edp.kneeScale : 0.78,
        powerExponent: isFiniteNum(edp.powerExponent) ? edp.powerExponent : 1.8,
        effectiveExponent: isFiniteNum(edp.effectiveExponent) ? edp.effectiveExponent : 1.8,
        samples: isFiniteNum(edp.samples) ? edp.samples : 0,
        populatedBins: isFiniteNum(edp.populatedBins) ? edp.populatedBins : 0,
      };
    })(),
    causalVerification: (() => {
      const cv = (raw.causalVerification && typeof raw.causalVerification === 'object'
        ? raw.causalVerification
        : {}) as Record<string, unknown>;
      const doms = (cv.domains && typeof cv.domains === 'object'
        ? cv.domains
        : {}) as Record<string, unknown>;
      const keys = [
        'thermal_uclamp_cap',
        'thermal_gpu_cap',
        'cpu_gov_tuning',
        'semantic_cpu_gpu_boost',
        'memory_bus_floor',
        'storage_memory_tuning',
      ];
      const domains: CausalDomainTelemetry[] = [];
      for (const k of keys) {
        const entry = doms[k];
        if (entry && typeof entry === 'object') {
          const e = entry as Record<string, unknown>;
          domains.push({
            key: k,
            state: typeof e.state === 'string' ? e.state : 'probing',
            samples: isFiniteNum(e.samples) ? e.samples : 0,
            score: isFiniteNum(e.score) ? e.score : 0,
            confidence: isFiniteNum(e.confidence) ? e.confidence : 0,
            bypassReason: typeof e.bypassReason === 'string' && e.bypassReason.length > 0 ? e.bypassReason : 'none',
          });
        }
      }
      return {
        effectiveCount: isFiniteNum(cv.effectiveCount) ? cv.effectiveCount : 0,
        bypassedCount: isFiniteNum(cv.bypassedCount) ? cv.bypassedCount : 0,
        domains,
      };
    })(),
    tamperGuard: {
      enabled: tg.enabled !== false,
      lockedNodes: isFiniteNum(tg.lockedNodes) ? tg.lockedNodes : 0,
      guardedNodes: isFiniteNum(tg.guardedNodes) ? tg.guardedNodes : (isFiniteNum(tg.lockedNodes) ? tg.lockedNodes : 0),
      guardedPaths: Array.isArray(tg.guardedPaths)
        ? tg.guardedPaths.filter((x): x is string => typeof x === 'string')
        : [],
      quarantinedNodes: isFiniteNum(tg.quarantinedNodes) ? tg.quarantinedNodes : 0,
      totalEvents: isFiniteNum(tg.totalEvents) ? tg.totalEvents : 0,
    },
    coupledOrchestration: {
      regime: isFiniteNum(co.regime) ? co.regime : 0,
      memoryBusScale: isFiniteNum(co.memoryBusScale) ? co.memoryBusScale : 1.0,
      gpuHeadroomScale: isFiniteNum(co.gpuHeadroomScale) ? co.gpuHeadroomScale : 1.0,
      waterfillPowerTransferPct: isFiniteNum(co.waterfillPowerTransferPct) ? co.waterfillPowerTransferPct : 0.0,
      schedulerResponsivenessScale: isFiniteNum(co.schedulerResponsivenessScale) ? co.schedulerResponsivenessScale : 1.0,
      thermalStepdownLead: isFiniteNum(co.thermalStepdownLead) ? co.thermalStepdownLead : 0.0,
      couplingMask: isFiniteNum(co.couplingMask) ? co.couplingMask : 0,
      memoryBusNodes: isFiniteNum(co.memoryBusNodes) ? co.memoryBusNodes : 0,
    },
    conflictingModules: Array.isArray(raw.conflictingModules)
      ? raw.conflictingModules.filter((x): x is string => typeof x === 'string')
      : [],
    powerConfig: {
      bypassCharging: powerCfg.bypassCharging === true,
      bypassOnGaming: powerCfg.bypassOnGaming === true,
      chargeLimitPct: isFiniteNum(powerCfg.chargeLimitPct) ? powerCfg.chargeLimitPct : 0,
    },
    apps: {
      gaming: Array.isArray(apps.gaming) ? apps.gaming.filter((x): x is string => typeof x === 'string') : [],
      smoothness: Array.isArray(apps.smoothness) ? apps.smoothness.filter((x): x is string => typeof x === 'string') : [],
      battery: Array.isArray(apps.battery) ? apps.battery.filter((x): x is string => typeof x === 'string') : [],
      excluded: Array.isArray(apps.excluded) ? apps.excluded.filter((x): x is string => typeof x === 'string') : [],
    },
    appDnaEntries: appDnaRaw
      .filter((d): d is Record<string, unknown> => isRecord(d) && typeof d.pkg === 'string' && d.pkg.length > 0)
      .map((d) => ({
        pkg: d.pkg as string,
        uclampBias: isFiniteNum(d.uclampBias) ? d.uclampBias : 1.0,
        efficiencyWeight: isFiniteNum(d.efficiencyWeight) ? d.efficiencyWeight : 1.0,
        samples: isFiniteNum(d.samples) ? d.samples : 0,
        launches: isFiniteNum(d.launches) ? d.launches : 0,
      })),
    actuators: {
      perThreadUclampSupported: actuators.perThreadUclampSupported === true,
      boostedTids: isFiniteNum(actuators.boostedTids) ? actuators.boostedTids : 0,
      threadUclampMin: isFiniteNum(actuators.threadUclampMin) ? actuators.threadUclampMin : 0,
      threadUclampMax: isFiniteNum(actuators.threadUclampMax) ? actuators.threadUclampMax : 1024,
      storageBurstActive: actuators.storageBurstActive === true,
      readAheadKb: isFiniteNum(actuators.readAheadKb) ? actuators.readAheadKb : 0,
      backgroundIsolated: actuators.backgroundIsolated === true,
      prereadFiles: isFiniteNum(actuators.prereadFiles) ? actuators.prereadFiles : 0,
      prereadBytes: isFiniteNum(actuators.prereadBytes) ? actuators.prereadBytes : 0,
      managedEnvelopeNodes: isFiniteNum(actuators.managedEnvelopeNodes) ? actuators.managedEnvelopeNodes : 0,
      easTopAppCapPct: isFiniteNum(actuators.easTopAppCapPct) ? Math.min(100, Math.max(20, Math.round(actuators.easTopAppCapPct))) : 100,
      easCappedGroups: isFiniteNum(actuators.easCappedGroups) ? Math.max(0, Math.round(actuators.easCappedGroups)) : 0,
      semanticKnobsDiscovered: isFiniteNum(actuators.semanticKnobsDiscovered) ? actuators.semanticKnobsDiscovered : 0,
      semanticKnobsActive: isFiniteNum(actuators.semanticKnobsActive) ? actuators.semanticKnobsActive : 0,
      memoryBusKnobs: isFiniteNum(actuators.memoryBusKnobs) ? actuators.memoryBusKnobs : 0,
      semanticKnobLeaves: Array.isArray(actuators.semanticKnobLeaves)
        ? actuators.semanticKnobLeaves.filter((x): x is string => typeof x === 'string')
        : [],
      contendedNodes: isFiniteNum(actuators.contendedNodes) ? actuators.contendedNodes : 0,
      contendedPaths: Array.isArray(actuators.contendedPaths)
        ? actuators.contendedPaths.filter((x): x is string => typeof x === 'string')
        : [],
      oemYieldedNodes: isFiniteNum(actuators.oemYieldedNodes) ? actuators.oemYieldedNodes : 0,
      oemYieldedPaths: Array.isArray(actuators.oemYieldedPaths)
        ? actuators.oemYieldedPaths.filter((x): x is string => typeof x === 'string')
        : [],
    },
    hardware: {
      socModel: typeof hw.socModel === 'string' ? hw.socModel : 'Unknown SoC',
      kernelVersion: typeof hw.kernelVersion === 'string' ? hw.kernelVersion : 'Unknown',
      storageType: typeof hw.storageType === 'string' ? hw.storageType : 'Unknown',
      gpuModel: typeof hw.gpuModel === 'string' ? hw.gpuModel : 'unavailable',
      ramBytes: isFiniteNum(hw.ramBytes) ? hw.ramBytes : 0,
      zramBytes: isFiniteNum(hw.zramBytes) ? hw.zramBytes : 0,
      refreshHz: isFiniteNum(hw.refreshHz) ? hw.refreshHz : 60,
      cpuClusters: isFiniteNum(hw.cpuClusters) ? hw.cpuClusters : 0,
      mglruAvailable: hw.mglruAvailable === true,
      cgroupV2Available: hw.cgroupV2Available === true,
      umbrellaKernel: (() => {
        const umb = isRecord(hw.umbrellaKernel) ? hw.umbrellaKernel : {};
        const caps = isRecord(umb.capabilities) ? umb.capabilities : {};
        const rawSource = typeof umb.source === 'string' ? umb.source : 'none';
        const source: UmbrellaKernelInfo['source'] =
          rawSource === 'sysfs' || rawSource === 'proc_version' ? rawSource : 'none';
        return {
          detected: umb.detected === true,
          source,
          schemaVersion: isFiniteNum(umb.schemaVersion) ? umb.schemaVersion : 0,
          provider: typeof umb.provider === 'string' ? umb.provider : '',
          kmiSafe: umb.kmiSafe === true,
          capabilities: {
            uclampTask: caps.uclampTask === true,
            uclampTaskGroup: caps.uclampTaskGroup === true,
            schedstats: caps.schedstats === true,
            psi: caps.psi === true,
            lruGen: caps.lruGen === true,
            tcpBbr: caps.tcpBbr === true,
            ufsHcd: caps.ufsHcd === true,
            zramWriteback: caps.zramWriteback === true,
            bypassChargingGki: caps.bypassChargingGki === true,
            frameP99NativeGki: caps.frameP99NativeGki === true,
            memoryBusDevfreqGki: caps.memoryBusDevfreqGki === true,
          },
        };
      })(),
    },
    graphics: (() => {
      const gfx = isRecord(raw.graphics) ? raw.graphics : {};
      return {
        gpuVendor: typeof gfx.gpuVendor === 'string' ? gfx.gpuVendor : 'Unknown',
        gpuModel: typeof gfx.gpuModel === 'string' ? gfx.gpuModel : (typeof hw.gpuModel === 'string' ? hw.gpuModel : 'Unknown'),
        vulkanAvailable: gfx.vulkanAvailable === true,
        vulkanHal: typeof gfx.vulkanHal === 'string' ? gfx.vulkanHal : '',
        vulkanDriverPath: typeof gfx.vulkanDriverPath === 'string' ? gfx.vulkanDriverPath : '',
        angleAvailable: gfx.angleAvailable === true,
        customDriverDetected: gfx.customDriverDetected === true,
        customDriverName: typeof gfx.customDriverName === 'string' ? gfx.customDriverName : '',
        hwuiRenderer: typeof gfx.hwuiRenderer === 'string' ? gfx.hwuiRenderer : 'auto',
        renderEngineBackend: typeof gfx.renderEngineBackend === 'string' ? gfx.renderEngineBackend : 'auto',
        eglDriver: typeof gfx.eglDriver === 'string' ? gfx.eglDriver : 'default',
        foregroundApi: typeof gfx.foregroundApi === 'string' ? gfx.foregroundApi : 'Unknown',
        vulkanPipelineBoost: gfx.vulkanPipelineBoost === true,
      };
    })(),
    daemonIntelligence: (() => {
      const di = isRecord(raw.daemonIntelligence) ? raw.daemonIntelligence : {};
      const cadence = isFiniteNum(di.awakeCadenceHz) ? Math.max(0.05, Math.min(10, di.awakeCadenceHz)) : 1.0;
      return {
        awakeCadenceHz: cadence,
        suppressedFalseJanks: isFiniteNum(di.suppressedFalseJanks) ? Math.max(0, Math.round(di.suppressedFalseJanks)) : 0,
        preloaderBucket: typeof di.preloaderBucket === 'string' && di.preloaderBucket.length > 0 ? di.preloaderBucket : 'day',
        preloaderDwellFiltered: isFiniteNum(di.preloaderDwellFiltered) ? Math.max(0, Math.round(di.preloaderDwellFiltered)) : 0,
        sensorHealth: typeof di.sensorHealth === 'string' && di.sensorHealth.length > 0 ? di.sensorHealth : 'healthy',
      };
    })(),
    synapticCortex: (() => {
      if (!isRecord(raw.synapticCortex)) return undefined;
      const sc = raw.synapticCortex;
      const cc = isRecord(sc.consensus) ? sc.consensus : {};
      const cb = isRecord(sc.contextBelief) ? sc.contextBelief : {};
      const gangObj = isRecord(sc.ganglia) ? sc.ganglia : {};
      const orderedGanglia = ['context', 'thermal', 'compute', 'graphics', 'memory', 'storage', 'power', 'sovereign'];
      const ganglia: SynapticGanglionTelemetry[] = orderedGanglia.map((id) => {
        const g = isRecord(gangObj[id]) ? gangObj[id] : {};
        return {
          id,
          excitatory: isFiniteNum(g.excitatory) ? Math.max(0, Math.min(1, g.excitatory)) : 0,
          inhibitory: isFiniteNum(g.inhibitory) ? Math.max(0, Math.min(1, g.inhibitory)) : 0,
          confidence: isFiniteNum(g.confidence) ? Math.max(0, Math.min(1, g.confidence)) : 0,
          vetoMask: isFiniteNum(g.vetoMask) ? Math.max(0, Math.round(g.vetoMask)) : 0,
        };
      });
      return {
        tickCount: isFiniteNum(sc.tickCount) ? Math.max(0, Math.round(sc.tickCount)) : 0,
        dominantIntent: typeof sc.dominantIntent === 'string' && sc.dominantIntent.length > 0 ? sc.dominantIntent : 'idle_equilibrium',
        bottleneck: typeof sc.bottleneck === 'string' && sc.bottleneck.length > 0 ? sc.bottleneck : 'none',
        vetoMask: isFiniteNum(sc.vetoMask) ? Math.max(0, Math.round(sc.vetoMask)) : 0,
        activeVetoes: Array.isArray(sc.activeVetoes)
          ? sc.activeVetoes.filter((x): x is string => typeof x === 'string')
          : [],
        consensus: {
          netExcitation: isFiniteNum(cc.netExcitation) ? Math.max(0, Math.min(1, cc.netExcitation)) : 0,
          netInhibition: isFiniteNum(cc.netInhibition) ? Math.max(0, Math.min(1, cc.netInhibition)) : 0,
          coherenceScore: isFiniteNum(cc.coherenceScore) ? Math.max(0, Math.min(1, cc.coherenceScore)) : 1,
          recommendedHeadroom: isFiniteNum(cc.recommendedHeadroom) ? Math.max(0.25, Math.min(1, cc.recommendedHeadroom)) : 1,
          allowGaming: cc.allowGaming === true,
          allowPerformanceGov: cc.allowPerformanceGov === true,
          allowAutoBypass: cc.allowAutoBypass === true,
          allowSpeculativeBoost: cc.allowSpeculativeBoost !== false,
          allowMemoryPrefetch: cc.allowMemoryPrefetch !== false,
        },
        contextBelief: {
          gamingProb: isFiniteNum(cb.gamingProb) ? Math.max(0, Math.min(1, cb.gamingProb)) : 0,
          interactiveProb: isFiniteNum(cb.interactiveProb) ? Math.max(0, Math.min(1, cb.interactiveProb)) : 0,
          mediaProb: isFiniteNum(cb.mediaProb) ? Math.max(0, Math.min(1, cb.mediaProb)) : 0,
          cameraProb: isFiniteNum(cb.cameraProb) ? Math.max(0, Math.min(1, cb.cameraProb)) : 0,
          idleProb: isFiniteNum(cb.idleProb) ? Math.max(0, Math.min(1, cb.idleProb)) : 1,
          gamingLatched: cb.gamingLatched === true,
        },
        ganglia,
      };
    })(),
    systemLearning: (() => {
      const sl = isRecord(raw.systemLearning) ? raw.systemLearning : {};
      const se = isRecord(sl.selfEvaluation) ? sl.selfEvaluation : {};
      const stepsRaw = Array.isArray(sl.steps) ? sl.steps : [];
      const steps: SystemLearningStep[] = stepsRaw
        .filter((item): item is Record<string, unknown> => isRecord(item))
        .map((item) => {
          const st = item.status === 'completed' || item.status === 'in_progress' ? item.status : 'pending';
          return {
            id: typeof item.id === 'string' ? item.id : 'unknown',
            status: st,
            progressPct: isFiniteNum(item.progressPct) ? Math.max(0, Math.min(100, Math.round(item.progressPct))) : 0,
            detail: typeof item.detail === 'string' ? item.detail : '',
          };
        });
      return {
        active: sl.active === true,
        phase: sl.phase === 'observing' ? 'observing' : 'active_self_evaluating',
        trigger: typeof sl.trigger === 'string' ? sl.trigger : 'completed',
        previousVersion: typeof sl.previousVersion === 'string' ? sl.previousVersion : '',
        currentVersion: typeof sl.currentVersion === 'string' ? sl.currentVersion : (typeof raw.version === 'string' ? raw.version : '6.3.0'),
        startedEpochMs: isFiniteNum(sl.startedEpochMs) ? sl.startedEpochMs : 0,
        elapsedSec: isFiniteNum(sl.elapsedSec) ? Math.max(0, Math.round(sl.elapsedSec)) : 0,
        activeObservedSec: isFiniteNum(sl.activeObservedSec) ? Math.max(0, Math.round(sl.activeObservedSec)) : 0,
        minWindowSec: isFiniteNum(sl.minWindowSec) ? Math.max(3600, Math.round(sl.minWindowSec)) : 86400,
        maxWindowSec: isFiniteNum(sl.maxWindowSec) ? Math.max(3600, Math.round(sl.maxWindowSec)) : 172800,
        remainingSec: isFiniteNum(sl.remainingSec) ? Math.max(0, Math.round(sl.remainingSec)) : 0,
        overallProgressPct: isFiniteNum(sl.overallProgressPct) ? Math.max(0, Math.min(100, Math.round(sl.overallProgressPct))) : 100,
        completedSteps: isFiniteNum(sl.completedSteps) ? Math.max(0, Math.round(sl.completedSteps)) : steps.filter((x) => x.status === 'completed').length,
        totalSteps: isFiniteNum(sl.totalSteps) ? Math.max(1, Math.round(sl.totalSteps)) : Math.max(6, steps.length),
        currentStepId: typeof sl.currentStepId === 'string' ? sl.currentStepId : 'autonomous_readiness',
        selfEvaluation: {
          enabled: se.enabled !== false,
          evalCount: isFiniteNum(se.evalCount) ? Math.max(0, Math.round(se.evalCount)) : 0,
          lastEvalEpochMs: isFiniteNum(se.lastEvalEpochMs) ? se.lastEvalEpochMs : 0,
          healthScore: isFiniteNum(se.healthScore) ? Math.max(0, Math.min(100, Math.round(se.healthScore))) : 100,
          driftDetected: se.driftDetected === true,
          memoryDriftDetected: se.memoryDriftDetected === true,
          thermalDriftDetected: se.thermalDriftDetected === true,
          summary: typeof se.summary === 'string' ? se.summary : '',
        },
        steps,
      };
    })(),
    memory: {
      totalBytes: isFiniteNum(mem.totalBytes) ? mem.totalBytes : (isFiniteNum(hw.ramBytes) ? hw.ramBytes : 0),
      availableBytes: isFiniteNum(mem.availableBytes) ? mem.availableBytes : 0,
      swapTotalBytes: isFiniteNum(mem.swapTotalBytes) ? mem.swapTotalBytes : (isFiniteNum(hw.zramBytes) ? hw.zramBytes : 0),
      swapFreeBytes: isFiniteNum(mem.swapFreeBytes) ? mem.swapFreeBytes : 0,
    },
    cpuClusters: clustersRaw
      .filter((c): c is Record<string, unknown> => isRecord(c))
      .map((c) => ({
        role: typeof c.role === 'string' ? c.role : 'cpu',
        governor: typeof c.governor === 'string' ? c.governor : 'schedutil',
        curKhz: isFiniteNum(c.curKhz) ? c.curKhz : 0,
        minKhz: isFiniteNum(c.minKhz) ? c.minKhz : 0,
        maxKhz: isFiniteNum(c.maxKhz) ? c.maxKhz : 0,
        capacity: isFiniteNum(c.capacity) ? c.capacity : 0,
      })),
    thermalZones: zonesRaw
      .filter((z): z is Record<string, unknown> => isRecord(z) && isFiniteNum(z.celsius))
      .map((z) => ({
        id: typeof z.id === 'string' ? z.id : '',
        type: typeof z.type === 'string' ? z.type : 'sensor',
        category: typeof z.category === 'string' ? z.category : 'sensor',
        celsius: z.celsius as number,
      })),
    episodes: episodesRaw
      .filter((e): e is Record<string, unknown> => isRecord(e) && isFiniteNum(e.id))
      .map((e) => ({
        id: e.id as number,
        tsMs: isFiniteNum(e.tsMs) ? e.tsMs : 0,
        domain: typeof e.domain === 'string' ? e.domain : 'context',
        trigger: typeof e.trigger === 'string' ? e.trigger : 'Event',
        action: typeof e.action === 'string' ? e.action : '',
        outcome: typeof e.outcome === 'string' ? e.outcome : 'verified',
        socTempC: isFiniteNum(e.socTempC) ? e.socTempC : null,
        renderPressure: isFiniteNum(e.renderPressure) ? e.renderPressure : 0,
        capacityScale: isFiniteNum(e.capacityScale) ? e.capacityScale : 1,
      })),
    batteryPower: {
      available: batt.available === true,
      charging: batt.charging === true,
      fastCharging: batt.fastCharging === true,
      thermalStepActive: batt.thermalStepActive === true,
      bypassSupported: batt.bypassSupported === true,
      bypassActive: batt.bypassActive === true,
      bypassReason: typeof batt.bypassReason === 'string' ? batt.bypassReason : 'off',
      bypassMode:
        batt.bypassMode === 'power_path' || batt.bypassMode === 'charge_pause' || batt.bypassMode === 'unsupported'
          ? batt.bypassMode
          : batt.bypassSupported === true
            ? 'charge_pause'
            : 'unsupported',
      bypassHardwareVerified: batt.bypassHardwareVerified === true,
      capacityPct: isFiniteNum(batt.capacityPct) ? batt.capacityPct : null,
      temperatureCelsius: isFiniteNum(batt.temperatureCelsius) ? batt.temperatureCelsius : null,
      currentMa: isFiniteNum(batt.currentMa) ? batt.currentMa : 0,
      voltageMv: isFiniteNum(batt.voltageMv) ? batt.voltageMv : 0,
      powerMw: isFiniteNum(batt.powerMw) ? batt.powerMw : 0,
      chargeLimitUa: isFiniteNum(batt.chargeLimitUa) ? batt.chargeLimitUa : 0,
      oemBaselineUa: isFiniteNum(batt.oemBaselineUa) ? batt.oemBaselineUa : 0,
      status: typeof batt.status === 'string' && batt.status.length > 0 ? batt.status : 'Unavailable',
      smartChargingState: typeof batt.smartChargingState === 'string' && batt.smartChargingState.length > 0 ? batt.smartChargingState : 'normal',
      sohPct: isFiniteNum(batt.sohPct) ? batt.sohPct : null,
      cycleCount: isFiniteNum(batt.cycleCount) ? batt.cycleCount : null,
      kernelHealth: typeof batt.kernelHealth === 'string' && batt.kernelHealth.length > 0 ? batt.kernelHealth : 'Unknown',
      internalResistanceMohm: isFiniteNum(batt.internalResistanceMohm) ? batt.internalResistanceMohm : null,
      voltageSagActive: batt.voltageSagActive === true,
      socCliffDetected: batt.socCliffDetected === true,
      degradedCellShield: batt.degradedCellShield === true,
      cellHealthGrade: typeof batt.cellHealthGrade === 'string' && batt.cellHealthGrade.length > 0 ? batt.cellHealthGrade : 'healthy',
      cellHealthReason: typeof batt.cellHealthReason === 'string' && batt.cellHealthReason.length > 0 ? batt.cellHealthReason : 'none',
      batteryTechnology:
        typeof batt.batteryTechnology === 'string' && batt.batteryTechnology.length > 0
          ? batt.batteryTechnology
          : 'Unknown',
      batteryAuthentic:
        batt.batteryAuthentic === 'authentic' || batt.batteryAuthentic === 'aftermarket'
          ? batt.batteryAuthentic
          : 'unknown',
      batteryModel: typeof batt.batteryModel === 'string' ? batt.batteryModel : '',
      cellJouleLossMw: isFiniteNum(batt.cellJouleLossMw) ? batt.cellJouleLossMw : 0,
      electrochemicalScaleCap: isFiniteNum(batt.electrochemicalScaleCap) ? batt.electrochemicalScaleCap : 1,
    },
    session: {
      uptimeSec: isFiniteNum(sess.uptimeSec) ? sess.uptimeSec : 0,
      launchBursts: isFiniteNum(sess.launchBursts) ? sess.launchBursts : 0,
      thermalGuardEvents: isFiniteNum(sess.thermalGuardEvents) ? sess.thermalGuardEvents : 0,
      avgSocTempCelsius: isFiniteNum(sess.avgSocTempCelsius) ? sess.avgSocTempCelsius : null,
      peakSocTempCelsius: isFiniteNum(sess.peakSocTempCelsius) ? sess.peakSocTempCelsius : null,
      avgCapacityScale: isFiniteNum(sess.avgCapacityScale) ? sess.avgCapacityScale : 1,
    },
    history: historyRaw
      .filter((h): h is Record<string, unknown> => isRecord(h) && isFiniteNum(h.ts))
      .map((h) => ({
        ts: h.ts as number,
        temp: isFiniteNum(h.temp) ? h.temp : null,
        pressure: isFiniteNum(h.pressure) ? h.pressure : 0,
        cpu: isFiniteNum(h.cpu) ? h.cpu : 0,
        scale: isFiniteNum(h.scale) ? h.scale : 1,
        mode: typeof h.mode === 'string' ? h.mode : 'EFFICIENCY',
      })),
  };
}

export function computeHealthScore(status: CoreFlowV5Status): number {
  let score = 100;
  if (status.mode === 'THERMAL_EMERGENCY') score -= 45;
  else if (status.thermalGuard) score -= 22;
  else if (status.thermalPressure >= 65) score -= 10;
  if (status.actuators.contendedNodes > 0) score -= Math.min(12, status.actuators.contendedNodes * 4);
  if (status.recoveryPending) score -= 15;
  return Math.max(15, Math.min(100, Math.round(score)));
}

export const PREVIEW_INSTALLED_PACKAGES: string[] = [
  'com.miHoYo.GenshinImpact',
  'com.kurogame.wutheringwaves.global',
  'com.mobile.legends',
  'com.instagram.android',
  'com.android.chrome',
  'com.whatsapp',
  'com.spotify.music',
  'com.google.android.youtube',
  'com.android.camera',
];

export function createPreviewStatus(): CoreFlowV5Status {
  const now = Date.now();
  return {
    version: '6.3.0',
    running: true,
    pid: 1428,
    profile: 'autonomous',
    effectiveProfile: 'autonomous',
    autonomousRegime: 'interactive_scroll',
    lowBatteryEco: false,
    inspectionMode: false,
    mode: 'INTERACTIVE',
    bootSettleActive: false,
    bootSettleDurationSec: 0,
    bootSettleExitReason: 'warm_daemon_restart',
    bootRampProgress: 1.0,
    foregroundPackage: 'com.android.chrome',
    foregroundPid: 8421,
    capacityScale: 0.96,
    thermalGuard: false,
    socTempCelsius: 37.8,
    batteryTempCelsius: 33.4,
    thermalPressure: 41.2,
    thermalVelocityCpm: 0.1,
    thermalSource: 'android-thermal-preview',
    cpuUtilPct: 24.5,
    renderPressure: 0.34,
    gpuBusyPct: 18.0,
    cpuPsi: 1.2,
    memPsi: 0.3,
    ioPsi: 0.4,
    aiPredicted10s: 42.5,
    aiConfidence: 0.84,
    baselineNodesSnapshotted: 14,
    recoveryPending: false,
    features: {
      frameSmoothness: true,
      storageBurst: true,
      memoryGuard: true,
      thermalPacing: true,
      batteryStepCharging: true,
      idleCompaction: true,
      predictivePreload: true,
      cameraBoost: true,
    },
    hyperFluid: {
      idleCompactions: 2,
      predictivePreloads: 5,
      lastPredictedPackage: 'com.whatsapp',
      cameraChainActive: false,
      mediaPipelineActive: false,
      memoryHealthPct: 94,
      framePacingAvailable: true,
      measuredFps: 119.4,
      jankRatio: 0.008,
      appDnaLearned: 12,
      activeAppBias: 0.94,
      activeAppEfficiencyWeight: 1.04,
      appDnaFlushCount: 2,
      chargingDamped: false,
    },
    tamperGuard: {
      enabled: true,
      lockedNodes: 6,
      guardedNodes: 6,
      guardedPaths: ['/proc/sys/vm/swappiness', '/proc/sys/net/ipv4/tcp_congestion_control'],
      quarantinedNodes: 0,
      totalEvents: 0,
    },
    coupledOrchestration: {
      regime: 0,
      memoryBusScale: 1.0,
      schedulerResponsivenessScale: 1.0,
      thermalStepdownLead: 0.0,
      couplingMask: 0,
      memoryBusNodes: 2,
      gpuHeadroomScale: 1.0,
      waterfillPowerTransferPct: 0.0,
    },
    conflictingModules: [],
    powerConfig: {
      bypassCharging: false,
      bypassOnGaming: true,
      chargeLimitPct: 85,
    },
    apps: {
      gaming: [],
      smoothness: [],
      battery: [],
      excluded: ['com.android.camera'],
    },
    appDnaEntries: [
      { pkg: 'com.miHoYo.GenshinImpact', uclampBias: 1.12, efficiencyWeight: 0.96, samples: 18, launches: 4 },
      { pkg: 'com.instagram.android', uclampBias: 0.98, efficiencyWeight: 1.05, samples: 24, launches: 11 },
      { pkg: 'com.android.chrome', uclampBias: 0.94, efficiencyWeight: 1.04, samples: 15, launches: 7 },
    ],
    actuators: {
      perThreadUclampSupported: true,
      boostedTids: 4,
      threadUclampMin: 288,
      threadUclampMax: 983,
      storageBurstActive: false,
      readAheadKb: 128,
      backgroundIsolated: true,
      prereadFiles: 18,
      prereadBytes: 42 * 1024 * 1024,
      managedEnvelopeNodes: 8,
      easTopAppCapPct: 100,
      easCappedGroups: 0,
      semanticKnobsDiscovered: 25,
      semanticKnobsActive: 6,
      memoryBusKnobs: 2,
      semanticKnobLeaves: ['boost', 'pl', 'bus_split', 'adrenoboost', 'iostats', 'vfs_cache_pressure'],
      contendedNodes: 0,
      contendedPaths: [],
      oemYieldedNodes: 2,
      oemYieldedPaths: ['/proc/sys/walt/sched_min_task_util_for_boost', '/sys/devices/system/cpu/cpufreq/policy0/walt/pl'],
    },
    hardware: {
      socModel: 'Preview ARM64 SoC',
      kernelVersion: '6.1.75-android15-preview',
      storageType: 'UFS',
      gpuModel: 'Adreno / Mali Preview',
      ramBytes: 12 * 1024 * 1024 * 1024,
      zramBytes: 4 * 1024 * 1024 * 1024,
      refreshHz: 120,
      cpuClusters: 3,
      mglruAvailable: true,
      cgroupV2Available: true,
      umbrellaKernel: {
        detected: false,
        source: 'none',
        schemaVersion: 0,
        provider: '',
        kmiSafe: false,
        capabilities: {
          uclampTask: false,
          uclampTaskGroup: false,
          schedstats: false,
          psi: false,
          lruGen: false,
          tcpBbr: false,
          ufsHcd: false,
          zramWriteback: false,
          bypassChargingGki: false,
          frameP99NativeGki: false,
          memoryBusDevfreqGki: false,
        },
      },
    },
    graphics: {
      gpuVendor: 'Qualcomm',
      gpuModel: 'Adreno / Mali Preview',
      vulkanAvailable: true,
      vulkanHal: 'vulkan.adreno.so',
      vulkanDriverPath: '/vendor/lib64/hw/vulkan.adreno.so',
      angleAvailable: true,
      customDriverDetected: false,
      customDriverName: '',
      hwuiRenderer: 'skiavk',
      renderEngineBackend: 'skiavkthreaded',
      eglDriver: 'default',
      foregroundApi: 'Vulkan',
      vulkanPipelineBoost: true,
    },
    daemonIntelligence: {
      awakeCadenceHz: 1.0,
      suppressedFalseJanks: 7,
      preloaderBucket: 'day',
      preloaderDwellFiltered: 14,
      sensorHealth: 'healthy',
    },
    synapticCortex: {
      tickCount: 120,
      dominantIntent: 'interactive_ui',
      bottleneck: 'none',
      vetoMask: 16,
      activeVetoes: ['unplugged'],
      consensus: {
        netExcitation: 0.42,
        netInhibition: 0.14,
        coherenceScore: 0.98,
        recommendedHeadroom: 0.96,
        allowGaming: false,
        allowPerformanceGov: false,
        allowAutoBypass: false,
        allowSpeculativeBoost: true,
        allowMemoryPrefetch: true,
      },
      contextBelief: {
        gamingProb: 0.04,
        interactiveProb: 0.68,
        mediaProb: 0.0,
        cameraProb: 0.0,
        idleProb: 0.32,
        gamingLatched: false,
      },
      ganglia: [
        { id: 'context', excitatory: 0.44, inhibitory: 0.19, confidence: 0.92, vetoMask: 0 },
        { id: 'thermal', excitatory: 0.0, inhibitory: 0.14, confidence: 0.95, vetoMask: 0 },
        { id: 'compute', excitatory: 0.38, inhibitory: 0.0, confidence: 0.9, vetoMask: 0 },
        { id: 'graphics', excitatory: 0.32, inhibitory: 0.0, confidence: 0.9, vetoMask: 0 },
        { id: 'memory', excitatory: 0.18, inhibitory: 0.0, confidence: 0.88, vetoMask: 0 },
        { id: 'storage', excitatory: 0.12, inhibitory: 0.0, confidence: 0.8, vetoMask: 0 },
        { id: 'power', excitatory: 0.0, inhibitory: 0.0, confidence: 0.98, vetoMask: 16 },
        { id: 'sovereign', excitatory: 0.0, inhibitory: 0.0, confidence: 0.98, vetoMask: 0 },
      ],
    },
    systemLearning: {
      active: false,
      phase: 'active_self_evaluating',
      trigger: 'completed',
      previousVersion: '',
      currentVersion: '6.3.0',
      startedEpochMs: now - 36 * 3600 * 1000,
      elapsedSec: 36 * 3600,
      activeObservedSec: 8 * 3600,
      minWindowSec: 86400,
      maxWindowSec: 172800,
      remainingSec: 0,
      overallProgressPct: 100,
      completedSteps: 6,
      totalSteps: 6,
      currentStepId: 'autonomous_readiness',
      selfEvaluation: {
        enabled: true,
        evalCount: 4,
        lastEvalEpochMs: now - 1800 * 1000,
        healthScore: 94,
        driftDetected: false,
        memoryDriftDetected: false,
        thermalDriftDetected: false,
        summary: 'Healthy (score 94/100): mem 86%, 4 effective causal domains, 18 apps profiled',
      },
      steps: [
        { id: 'hardware_baseline', status: 'completed', progressPct: 100, detail: 'Snapdragon 8 Gen 3 · ZRAM 4.0 GB · OEM swappiness 100' },
        { id: 'thermal_characterization', status: 'completed', progressPct: 100, detail: 'Calibrated (78% conf, ~1850 mW sustainable)' },
        { id: 'silicon_edp_profiling', status: 'completed', progressPct: 100, detail: 'EDP knee profiled (6 bins, 85% conf)' },
        { id: 'memory_storage_baseline', status: 'completed', progressPct: 100, detail: 'Baseline mem health 86% (1420 active observations)' },
        { id: 'usage_app_dna', status: 'completed', progressPct: 100, detail: '18 apps learned across 4/4 daily periods' },
        { id: 'autonomous_readiness', status: 'completed', progressPct: 100, detail: 'Autonomous engine active with continuous 6h self-evaluation' },
      ],
    },
    memory: {
      totalBytes: 12 * 1024 * 1024 * 1024,
      availableBytes: 4.8 * 1024 * 1024 * 1024,
      swapTotalBytes: 4 * 1024 * 1024 * 1024,
      swapFreeBytes: 2.6 * 1024 * 1024 * 1024,
    },
    cpuClusters: [
      { role: 'little', governor: 'walt', curKhz: 1459200, minKhz: 595200, maxKhz: 2016000, capacity: 384 },
      { role: 'mid', governor: 'walt', curKhz: 1958400, minKhz: 710400, maxKhz: 2803200, capacity: 768 },
      { role: 'big', governor: 'walt', curKhz: 2304000, minKhz: 844800, maxKhz: 3187200, capacity: 1024 },
    ],
    thermalZones: [
      { id: 'tz0', type: 'cpu-0-0', category: 'compute', celsius: 38.4 },
      { id: 'tz1', type: 'gpuss-0', category: 'compute', celsius: 36.8 },
      { id: 'tz2', type: 'skin-msm', category: 'skin', celsius: 34.2 },
      { id: 'tz3', type: 'battery', category: 'battery', celsius: 33.4 },
    ],
    episodes: [
      {
        id: 3,
        tsMs: now - 4000,
        domain: 'storage',
        trigger: 'LaunchBurst',
        action: 'Boosted com.android.chrome',
        outcome: 'verified',
        socTempC: 37.8,
        renderPressure: 0.34,
        capacityScale: 0.96,
      },
      {
        id: 2,
        tsMs: now - 14000,
        domain: 'power',
        trigger: 'BypassReady',
        action: 'CFJ4 verified input_suspend charging node',
        outcome: 'verified',
        socTempC: 37.2,
        renderPressure: 0.18,
        capacityScale: 0.98,
      },
      {
        id: 1,
        tsMs: now - 26000,
        domain: 'context',
        trigger: 'ModeShift',
        action: 'EFFICIENCY -> INTERACTIVE (com.android.chrome)',
        outcome: 'verified',
        socTempC: 36.9,
        renderPressure: 0.22,
        capacityScale: 0.98,
      },
    ],
    batteryPower: {
      available: true,
      charging: false,
      fastCharging: false,
      thermalStepActive: false,
      bypassSupported: true,
      bypassActive: false,
      bypassReason: 'off',
      bypassMode: 'charge_pause',
      bypassHardwareVerified: true,
      capacityPct: 78,
      temperatureCelsius: 33.4,
      currentMa: -460,
      voltageMv: 4120,
      powerMw: 1895,
      chargeLimitUa: 3000000,
      oemBaselineUa: 3000000,
      status: 'Discharging',
      smartChargingState: 'normal',
      sohPct: 94,
      cycleCount: 142,
      kernelHealth: 'Good',
      internalResistanceMohm: 98,
      voltageSagActive: false,
      socCliffDetected: false,
      degradedCellShield: false,
      cellHealthGrade: 'healthy',
      cellHealthReason: 'none',
      batteryTechnology: 'Li-poly',
      batteryAuthentic: 'authentic',
      batteryModel: 'BN6D_NVT-5520mAh',
      cellJouleLossMw: 20.7,
      electrochemicalScaleCap: 1.0,
    },
    session: {
      uptimeSec: 2540,
      launchBursts: 14,
      thermalGuardEvents: 0,
      avgSocTempCelsius: 37.2,
      peakSocTempCelsius: 41.6,
      avgCapacityScale: 0.97,
    },
    history: Array.from({ length: 20 }, (_, i) => ({
      ts: now - (19 - i) * 2000,
      temp: Number((37.0 + Math.sin(i * 0.4) * 1.2).toFixed(1)),
      pressure: Number((40 + Math.sin(i * 0.4) * 6).toFixed(1)),
      cpu: Number((22 + Math.abs(Math.cos(i * 0.5)) * 18).toFixed(1)),
      scale: 0.96,
      mode: i % 6 === 0 ? 'LAUNCH_BURST' : 'INTERACTIVE',
    })),
  };
}

export function stepPreviewStatus(prev: CoreFlowV5Status, tick: number): CoreFlowV5Status {
  const modes: ContextModeName[] = ['INTERACTIVE', 'LAUNCH_BURST', 'GAMING', 'EFFICIENCY'];
  const nextMode = modes[tick % modes.length];
  const temp = Number((36.5 + (nextMode === 'GAMING' ? 4.2 : nextMode === 'LAUNCH_BURST' ? 1.8 : 0.4) + Math.sin(tick * 0.6) * 0.6).toFixed(1));
  const pressure = Number((nextMode === 'GAMING' ? 62 : nextMode === 'LAUNCH_BURST' ? 48 : 34).toFixed(1));
  const scale = nextMode === 'GAMING' ? 0.91 : 0.98;
  const cpu = Number((nextMode === 'GAMING' ? 54 : nextMode === 'LAUNCH_BURST' ? 42 : 16).toFixed(1));
  const nextRegime = prev.inspectionMode
    ? 'paused_oem'
    : nextMode === 'GAMING'
      ? 'gaming_3d'
      : nextMode === 'LAUNCH_BURST'
        ? 'launch_burst'
        : scale < 0.88
          ? 'thermal_pacing'
          : nextMode === 'INTERACTIVE'
            ? 'interactive_scroll'
            : 'idle_cool';
  const nextPoint: HistorySample = { ts: Date.now(), temp, pressure, cpu, scale, mode: nextMode };
  return {
    ...prev,
    mode: nextMode,
    effectiveProfile: 'autonomous',
    autonomousRegime: nextRegime,
    foregroundPackage:
      nextMode === 'GAMING' ? 'com.miHoYo.GenshinImpact' :
      nextMode === 'LAUNCH_BURST' ? 'com.instagram.android' : 'com.android.chrome',
    socTempCelsius: temp,
    thermalPressure: pressure,
    thermalVelocityCpm: nextMode === 'GAMING' ? 0.9 : nextMode === 'EFFICIENCY' ? -0.7 : 0.1,
    cpuUtilPct: cpu,
    renderPressure: nextMode === 'GAMING' ? 0.62 : nextMode === 'LAUNCH_BURST' ? 0.48 : 0.18,
    gpuBusyPct: nextMode === 'GAMING' ? 68 : nextMode === 'LAUNCH_BURST' ? 24 : 8,
    capacityScale: scale,
    graphics: {
      ...prev.graphics,
      foregroundApi: nextMode === 'GAMING' ? 'Vulkan' : 'GLES+SkiaVK',
      vulkanPipelineBoost: nextMode === 'GAMING',
    },
    daemonIntelligence: {
      ...prev.daemonIntelligence,
      awakeCadenceHz: nextMode === 'EFFICIENCY' ? 0.33 : 1.0,
      suppressedFalseJanks: prev.daemonIntelligence.suppressedFalseJanks + (nextMode === 'EFFICIENCY' ? 1 : 0),
    },
    actuators: {
      ...prev.actuators,
      boostedTids: nextMode === 'EFFICIENCY' ? 0 : 4,
      threadUclampMin: nextMode === 'LAUNCH_BURST' ? 512 : nextMode === 'GAMING' ? 384 : nextMode === 'INTERACTIVE' ? 288 : 0,
      threadUclampMax: Math.round(1024 * scale),
      storageBurstActive: nextMode === 'LAUNCH_BURST',
      readAheadKb: nextMode === 'LAUNCH_BURST' ? 512 : 128,
      backgroundIsolated: nextMode !== 'EFFICIENCY',
    },
    session: {
      ...prev.session,
      uptimeSec: prev.session.uptimeSec + 2,
      launchBursts: prev.session.launchBursts + (nextMode === 'LAUNCH_BURST' ? 1 : 0),
      peakSocTempCelsius: Math.max(prev.session.peakSocTempCelsius ?? temp, temp),
    },
    history: [...prev.history, nextPoint].slice(-60),
  };
}
