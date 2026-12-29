import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AppWindow,
  Battery,
  BatteryCharging,
  BookOpen,
  ChevronRight,
  ClipboardCopy,
  Cpu,
  ExternalLink,
  FileJson,
  FileText,
  Flame,
  Gamepad2,
  HardDrive,
  MemoryStick,
  Pause,
  Play,
  Plus,
  Radio,
  RefreshCw,
  RotateCcw,
  Search,
  Settings,
  ShieldAlert,
  Sliders,
  Sparkles,
  Trash2,
  X,
} from 'lucide-react';
import {
  AccentSeed,
  applyAppearance,
  readAppearance,
  resolveIsDark,
  saveAppearance,
  Theme,
} from './bridge/appearance';
import { execNativeKsuShell, hasNativeKernelSuBridge } from './bridge/daemonBridge';
import { BaselineGuardianCard } from './components/BaselineGuardianCard';
import { LiveReactionStream } from './components/LiveReactionStream';
import { PixelHeader } from './components/PixelHeader';
import { SystemLearningCard } from './components/SystemLearningCard';
import {
  AppDnaEntrySummary,
  buildSafeSetConfigArg,
  computeHealthScore,
  computePillarReadiness,
  CoreFlowFeatures,
  CoreFlowV5Status,
  createPreviewStatus,
  formatAutonomousRegime,
  formatDuration,
  HistorySample,
  isValidPackageName,
  MODE_LABELS,
  parseInstalledPackages,
  parseV5Status,
  PREVIEW_INSTALLED_PACKAGES,
  ReactionLogEvent,
  sanitizePackageList,
  stepPreviewStatus,
} from './engine/autonomousEngine';

const RESOLVE_BIN =
  'BIN="/data/adb/modules_update/cfae_framework/system/bin/coreflowd"; ' +
  '[ -x "$BIN" ] || BIN="/data/adb/modules/cfae_framework/system/bin/coreflowd"; ' +
  '[ -x "$BIN" ] || BIN="/data/adb/modules/coreflow_engine/system/bin/coreflowd"; ' +
  '[ -x "$BIN" ] || BIN="/system_ext/bin/coreflowd"; ' +
  '[ -x "$BIN" ] || BIN="/system/bin/coreflowd"';
const RESOLVE_SERVICE =
  'SVC="/data/adb/modules_update/cfae_framework/service.sh"; ' +
  '[ -f "$SVC" ] || SVC="/data/adb/modules/cfae_framework/service.sh"; ' +
  '[ -f "$SVC" ] || SVC="/data/adb/modules/coreflow_engine/service.sh"';
const LOG_PATH = '/data/adb/coreflow/logs/coreflowd.log';
const LANG_KEY = 'coreflow_webui_lang';
const PRO_MODE_KEY = 'coreflow_webui_pro_mode';
const GLASS_STYLE_KEY = 'coreflow_webui_glass_style';
const GITHUB_AVATAR_URL = 'https://avatars.githubusercontent.com/u/265683726?v=4&s=160';

const extractJsonObject = (raw: string): unknown => {
  const lines = raw
    .trim()
    .split('\n')
    .map((l) => l.trim())
    .filter(Boolean);
  for (let i = lines.length - 1; i >= 0; i--) {
    if (lines[i].startsWith('{') && lines[i].endsWith('}')) {
      try {
        return JSON.parse(lines[i]);
      } catch {
        // continue
      }
    }
  }
  throw new Error('Daemon did not return valid JSON');
};

const execChecked = async (cmd: string): Promise<string> => {
  const res = await execNativeKsuShell(cmd);
  if (res.errno !== 0) throw new Error(res.stderr || res.stdout || 'Native command failed');
  return res.stdout;
};

const formatBytes = (bytes: number): string => {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 MB';
  const gb = bytes / (1024 * 1024 * 1024);
  if (gb >= 1) return `${gb.toFixed(1)} GB`;
  return `${Math.round(bytes / (1024 * 1024))} MB`;
};

const formatClock = (tsMs: number): string => {
  if (!tsMs || tsMs <= 0) return '--:--:--';
  const d = new Date(tsMs);
  return d.toTimeString().slice(0, 8);
};

const formatTrend = (vel: number, isId: boolean): string => {
  if (vel >= 0.15) return `+${vel.toFixed(1)}°/m`;
  if (vel <= -0.15) return `${vel.toFixed(1)}°/m`;
  return isId ? 'Stabil' : 'Stable';
};

const DualSparkline: React.FC<{
  samples: HistorySample[];
  trendLabel: string;
  isId: boolean;
}> = ({ samples, trendLabel, isId }) => {
  const valid = samples.filter((s) => s.temp !== null && Number.isFinite(s.temp));
  if (valid.length < 2) {
    return (
      <div
        className="flex h-16 items-center justify-center rounded-xl text-xs"
        style={{
          background: 'var(--md-sys-color-surface-container)',
          color: 'var(--md-sys-color-on-surface-variant)',
        }}
      >
        {isId ? 'Mengumpulkan telemetri termal live...' : 'Collecting live thermal telemetry...'}
      </div>
    );
  }
  const temps = valid.map((s) => s.temp as number);
  const minT = Math.max(20, Math.floor(Math.min(...temps) - 3));
  const maxT = Math.max(minT + 10, Math.ceil(Math.max(...temps) + 3));
  const span = Math.max(1, maxT - minT);
  const width = 320;
  const height = 64;

  const tempPoints = valid
    .map((s, idx) => {
      const x = (idx / (valid.length - 1)) * width;
      const y = height - (((s.temp as number) - minT) / span) * (height - 10) - 5;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');

  const scalePoints = valid
    .map((s, idx) => {
      const x = (idx / (valid.length - 1)) * width;
      const y = height - Math.max(0.2, Math.min(1, s.scale)) * (height - 10) - 5;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');

  return (
    <div
      className="rounded-xl p-3"
      style={{
        background: 'var(--md-sys-color-surface-container)',
        border: '1px solid var(--md-sys-color-outline-variant)',
      }}
    >
      <div className="mb-1.5 flex items-center justify-between gap-2 text-[11px]">
        <div className="flex items-center gap-3 min-w-0">
          <span className="inline-flex items-center gap-1.5 font-medium truncate">
            <span className="h-2 w-2 rounded-full shrink-0" style={{ background: '#f59e0b' }} />
            <span className="font-mono font-semibold tabular-nums">
              {temps[temps.length - 1].toFixed(1)}°C
            </span>
          </span>
          <span className="inline-flex items-center gap-1.5 font-medium truncate">
            <span className="h-2 w-2 rounded-full shrink-0" style={{ background: '#38bdf8' }} />
            <span className="font-mono font-semibold tabular-nums">
              {Math.round(valid[valid.length - 1].scale * 100)}%
            </span>
          </span>
        </div>
        <span
          className="font-mono text-[10px] font-medium shrink-0"
          style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
        >
          {trendLabel} · {valid.length}s
        </span>
      </div>
      <svg viewBox={`0 0 ${width} ${height}`} className="h-14 w-full overflow-visible">
        <line x1="0" y1={height * 0.25} x2={width} y2={height * 0.25} stroke="currentColor" strokeOpacity="0.1" />
        <line x1="0" y1={height * 0.75} x2={width} y2={height * 0.75} stroke="currentColor" strokeOpacity="0.1" />
        <polyline
          fill="none"
          stroke="#38bdf8"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
          points={scalePoints}
        />
        <polyline
          fill="none"
          stroke="#f59e0b"
          strokeWidth="2.4"
          strokeLinecap="round"
          strokeLinejoin="round"
          points={tempPoints}
        />
      </svg>
    </div>
  );
};

type NavTab = 'home' | 'control' | 'live' | 'apps' | 'system';
type GlassStyle = 'clear' | 'tinted';

const CREATOR_CHANNELS = [
  {
    id: 'sociabuzz',
    titleId: 'Dukung di SociaBuzz',
    titleEn: 'Support on SociaBuzz',
    summary: 'sociabuzz.com/hylentzzbroo',
    url: 'https://sociabuzz.com/hylentzzbroo',
    color: '#76b82a',
    tag: 'SB',
  },
  {
    id: 'website',
    titleId: 'Situs Resmi Mystivara',
    titleEn: 'Official Website',
    summary: 'mystivara-creator.github.io',
    url: 'https://mystivara-creator.github.io',
    color: '#3482ff',
    tag: 'WEB',
  },
  {
    id: 'tg-channel',
    titleId: 'Saluran Telegram',
    titleEn: 'Telegram Channel',
    summary: 't.me/VaraProjects',
    url: 'https://t.me/VaraProjects',
    color: '#2aabee',
    tag: 'TG',
  },
  {
    id: 'tg-group',
    titleId: 'Komunitas Telegram',
    titleEn: 'Telegram Discussion',
    summary: 't.me/VaraProjectsDiscussion',
    url: 'https://t.me/VaraProjectsDiscussion',
    color: '#0ea5e9',
    tag: 'GRP',
  },
  {
    id: 'github',
    titleId: 'Repositori GitHub',
    titleEn: 'GitHub Repository',
    summary: 'github.com/mystivara-creator/CoreFlow-Engine',
    url: 'https://github.com/mystivara-creator/CoreFlow-Engine',
    color: '#64748b',
    tag: 'GH',
  },
];

const CREATOR_SOCIALS = [
  { label: 'Instagram', short: 'IG', color: '#e1306c', url: 'https://instagram.com/mystivara' },
  { label: 'Pinterest', short: 'PI', color: '#e60023', url: 'https://www.pinterest.com/mystivara/' },
  { label: 'Threads', short: '@', color: '#64748b', url: 'https://www.threads.net/@mystivara' },
  { label: 'YouTube', short: 'YT', color: '#ff0000', url: 'https://youtube.com/@mystivara1' },
  { label: 'Facebook', short: 'FB', color: '#1877f2', url: 'https://www.facebook.com/share/1EVJ8AWYkQ/' },
];

const AI_SPONSORS = [
  { name: 'Claude', badge: 'CL', color: '#d97757', url: 'https://claude.ai' },
  { name: 'ChatGPT', badge: 'AI', color: '#10a37f', url: 'https://chatgpt.com' },
  { name: 'Gemini', badge: 'GM', color: '#4285f4', url: 'https://gemini.google.com' },
  { name: 'GitHub', badge: 'GH', color: '#8b5cf6', url: 'https://github.com/mystivara-creator/CoreFlow-Engine' },
];

const ACCENT_SEEDS: { id: AccentSeed; label: string; swatch: string }[] = [
  { id: 'ocean', label: 'Ocean', swatch: '#0b57d0' },
  { id: 'emerald', label: 'Emerald', swatch: '#006c4c' },
  { id: 'amber', label: 'Amber', swatch: '#b27b00' },
];

export const App: React.FC = () => {
  const [isNativeBridge] = useState(() => hasNativeKernelSuBridge());
  const [appearance, setAppearance] = useState(() => readAppearance());
  const [lang, setLang] = useState<'id' | 'en'>(() => {
    try {
      const saved = window.localStorage.getItem(LANG_KEY);
      if (saved === 'id' || saved === 'en') return saved;
      return navigator.language.toLowerCase().startsWith('id') || navigator.language.toLowerCase().startsWith('in')
        ? 'id'
        : 'en';
    } catch {
      return 'en';
    }
  });
  const [proMode, setProMode] = useState<boolean>(() => {
    try {
      return window.localStorage.getItem(PRO_MODE_KEY) === 'true';
    } catch {
      return false;
    }
  });
  const [glassStyle, setGlassStyle] = useState<GlassStyle>(() => {
    try {
      const saved = window.localStorage.getItem(GLASS_STYLE_KEY);
      return saved === 'tinted' || saved === 'frosted' ? 'tinted' : 'clear';
    } catch {
      return 'clear';
    }
  });
  const [showStudio, setShowStudio] = useState(false);
  const [studioExpandedId, setStudioExpandedId] = useState<string | null>('auto');
  const [showLicense, setShowLicense] = useState(false);
  const [avatarFailed, setAvatarFailed] = useState(false);

  const [activeTab, setActiveTab] = useState<NavTab>('home');
  const [nativeConnected, setNativeConnected] = useState(false);
  const [status, setStatus] = useState<CoreFlowV5Status>(() => createPreviewStatus());
  const [savingKey, setSavingKey] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [journalJson, setJournalJson] = useState<string | null>(null);
  const [diagJson, setDiagJson] = useState<string | null>(null);
  const [restoring, setRestoring] = useState(false);
  const [starting, setStarting] = useState(false);
  const [logs, setLogs] = useState<ReactionLogEvent[]>([]);

  // Per-App Stock OEM Exclusion & filter state
  const [installedApps, setInstalledApps] = useState<string[]>(() =>
    hasNativeKernelSuBridge() ? [] : PREVIEW_INSTALLED_PACKAGES
  );
  const [loadingApps, setLoadingApps] = useState(false);
  const [appSearch, setAppSearch] = useState('');
  const [appFilter, setAppFilter] = useState<'all' | 'rules'>('all');
  const [manualPkg, setManualPkg] = useState('');

  const isId = lang === 'id';
  const isDark = resolveIsDark(appearance.theme);
  useEffect(() => {
    applyAppearance(appearance);
  }, [appearance]);

  const updateProMode = (next: boolean) => {
    setProMode(next);
    if (!next && activeTab === 'live') {
      setActiveTab('home');
    }
    try {
      window.localStorage.setItem(PRO_MODE_KEY, next ? 'true' : 'false');
    } catch {
      // ignore storage errors
    }
  };

  const updateGlassStyle = (next: GlassStyle) => {
    setGlassStyle(next);
    try {
      window.localStorage.setItem(GLASS_STYLE_KEY, next);
    } catch {
      // ignore storage errors
    }
  };

  const toggleTheme = () => {
    const theme: Theme = isDark ? 'light' : 'dark';
    const next = { ...appearance, theme };
    setAppearance(next);
    saveAppearance(next);
  };

  const toggleLang = () => {
    const next = lang === 'id' ? 'en' : 'id';
    setLang(next);
    try {
      window.localStorage.setItem(LANG_KEY, next);
    } catch {
      // ignore storage errors
    }
  };

  const handleSelectAccent = (accent: AccentSeed) => {
    const next = { ...appearance, accent };
    setAppearance(next);
    saveAppearance(next);
  };

  const addLog = useCallback((type: ReactionLogEvent['type'], tag: string, message: string) => {
    setLogs((prev) =>
      [
        {
          id: `evt-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
          timestamp: new Date().toTimeString().slice(0, 8),
          type,
          tag,
          message,
        },
        ...prev,
      ].slice(0, 40)
    );
  }, []);

  const refreshNative = useCallback(async () => {
    const raw = await execChecked(`${RESOLVE_BIN}; "$BIN" --status`);
    const parsed = parseV5Status(extractJsonObject(raw));
    setStatus(parsed);
    setNativeConnected(true);
    setErrorMsg(null);
  }, []);

  const loadInstalledApps = useCallback(async () => {
    if (!isNativeBridge) {
      setInstalledApps(PREVIEW_INSTALLED_PACKAGES);
      return;
    }
    setLoadingApps(true);
    try {
      const res = await execNativeKsuShell(
        '/system/bin/cmd package list packages -3 2>/dev/null || /system/bin/pm list packages -3 2>/dev/null',
        12000
      );
      if (res.errno === 0 && res.stdout.trim()) {
        setInstalledApps(parseInstalledPackages(res.stdout));
      }
    } catch {
      // Manual fallback remains available
    } finally {
      setLoadingApps(false);
    }
  }, [isNativeBridge]);

  useEffect(() => {
    if (activeTab === 'apps' && installedApps.length === 0 && !loadingApps) {
      void loadInstalledApps();
    }
  }, [activeTab, installedApps.length, loadingApps, loadInstalledApps]);

  useEffect(() => {
    if (!isNativeBridge) {
      let tick = 1;
      const timer = window.setInterval(() => {
        setStatus((prev) => (prev.running && !prev.inspectionMode ? stepPreviewStatus(prev, tick++) : prev));
      }, 2500);
      return () => window.clearInterval(timer);
    }

    let disposed = false;
    let inFlight = false;
    const poll = async () => {
      if (inFlight || disposed) return;
      inFlight = true;
      try {
        await refreshNative();
        const logRes = await execNativeKsuShell(`/system/bin/tail -n 12 ${LOG_PATH} 2>/dev/null`);
        if (!disposed && logRes.errno === 0 && logRes.stdout.trim()) {
          const lines = logRes.stdout
            .trim()
            .split(/\r?\n/)
            .map((l) => l.trim())
            .filter(Boolean)
            .slice(-12)
            .reverse();
          setLogs(
            lines.map((msg, i) => ({
              id: `native-${i}-${msg.slice(0, 24)}`,
              timestamp: '--:--:--',
              type: msg.includes('Safety') || msg.includes('Thermal') ? 'THERMAL' : 'INFO',
              tag: 'coreflowd',
              message: msg.slice(0, 320),
            }))
          );
        }
      } catch (err) {
        if (!disposed) {
          setNativeConnected(false);
          setErrorMsg(String(err));
        }
      } finally {
        inFlight = false;
      }
    };

    void poll();
    const timer = window.setInterval(() => void poll(), 3000);
    return () => {
      disposed = true;
      window.clearInterval(timer);
    };
  }, [isNativeBridge, refreshNative]);

  const applyConfigUpdates = async (
    pairs: [string, string][],
    optimisticUpdate: (prev: CoreFlowV5Status) => CoreFlowV5Status,
    successNote: string
  ) => {
    const args: string[] = [];
    for (const [k, v] of pairs) {
      const safeArg = buildSafeSetConfigArg(k, v);
      if (!safeArg) {
        setErrorMsg(`Invalid configuration value for ${k}`);
        return;
      }
      args.push(safeArg);
    }
    setSavingKey(pairs[0][0]);
    setFeedback(null);
    setErrorMsg(null);
    try {
      if (isNativeBridge) {
        await execChecked(`${RESOLVE_BIN}; "$BIN" --set-config ${args.join(' ')}`);
      }
      setStatus(optimisticUpdate);
      setFeedback(successNote);
      addLog('BOOST', 'Config', successNote);
      if (isNativeBridge) {
        window.setTimeout(() => void refreshNative().catch(() => {}), 450);
      }
    } catch (err) {
      setErrorMsg(`Failed to apply configuration: ${String(err)}`);
    } finally {
      setSavingKey(null);
    }
  };

  const handleTogglePause = () => {
    const nextPaused = !status.inspectionMode;
    void applyConfigUpdates(
      [['inspection_mode', nextPaused ? 'true' : 'false']],
      (prev) => ({
        ...prev,
        inspectionMode: nextPaused,
        autonomousRegime: nextPaused ? 'paused_oem' : 'idle_cool',
      }),
      nextPaused
        ? isId
          ? 'CoreFlow dijeda (Mode OEM A/B aktif)'
          : 'CoreFlow paused (OEM A/B compare active)'
        : isId
          ? 'CoreFlow Otonom dilanjutkan'
          : 'CoreFlow Autonomous resumed'
    );
  };

  const handleTogglePowerFlag = (
    key: 'bypass_charging' | 'bypass_on_gaming',
    field: 'bypassCharging' | 'bypassOnGaming',
    label: string
  ) => {
    const nextVal = !status.powerConfig[field];
    void applyConfigUpdates(
      [[key, nextVal ? 'true' : 'false']],
      (prev) => ({
        ...prev,
        powerConfig: { ...prev.powerConfig, [field]: nextVal },
        batteryPower:
          field === 'bypassCharging'
            ? { ...prev.batteryPower, bypassActive: nextVal }
            : prev.batteryPower,
      }),
      `${label} ${nextVal ? 'ON' : 'OFF'}`
    );
  };

  const handleChargeLimit = (pct: number) => {
    void applyConfigUpdates(
      [['charge_limit_pct', String(pct)]],
      (prev) => ({ ...prev, powerConfig: { ...prev.powerConfig, chargeLimitPct: pct } }),
      pct === 0
        ? isId
          ? 'Batas cas dimatikan'
          : 'Charge ceiling disabled'
        : isId
          ? `Batas cas diatur ke ${pct}%`
          : `Charge ceiling set to ${pct}%`
    );
  };

  const handleStartDaemon = async () => {
    setStarting(true);
    setErrorMsg(null);
    setFeedback(null);
    try {
      if (isNativeBridge) {
        await execChecked(
          `${RESOLVE_SERVICE}; rm -f /data/adb/coreflow/DISABLE /data/adb/coreflow/SAFE_MODE; ` +
            'COREFLOW_SKIP_BOOT_WAIT=1 sh "$SVC"'
        );
        await refreshNative();
      } else {
        setStatus((prev) => ({ ...prev, running: true, pid: 1428, inspectionMode: false }));
      }
      addLog('BOOST', 'Daemon', 'CFAE System Framework v6.3.0 Unified Autonomous daemon started.');
      setFeedback(isId ? 'Daemon CoreFlow aktif.' : 'CoreFlow daemon started.');
    } catch (err) {
      setErrorMsg(`Unable to start daemon: ${String(err)}`);
    } finally {
      setStarting(false);
    }
  };

  const handleToggleFeature = (
    configKey: string,
    featureField: keyof CoreFlowFeatures,
    label: string
  ) => {
    const nextVal = !status.features[featureField];
    void applyConfigUpdates(
      [[configKey, nextVal ? 'true' : 'false']],
      (prev) => ({
        ...prev,
        features: { ...prev.features, [featureField]: nextVal },
      }),
      `${label} ${nextVal ? 'ON' : 'OFF'}`
    );
  };

  const handleToggleExcluded = (pkg: string, excluded: boolean) => {
    const trimmed = pkg.trim();
    if (!isValidPackageName(trimmed)) {
      setErrorMsg(
        isId
          ? 'Masukkan nama paket Android yang valid (contoh: com.android.camera)'
          : 'Enter a valid Android package name (e.g. com.android.camera)'
      );
      return;
    }
    const lower = trimmed.toLowerCase();
    const baseExcluded = status.apps.excluded.filter((x) => x.toLowerCase() !== lower);
    const nextExcluded = excluded ? sanitizePackageList([...baseExcluded, trimmed]) : baseExcluded;
    void applyConfigUpdates(
      [['excluded_apps', nextExcluded.join(',')]],
      (prev) => ({ ...prev, apps: { ...prev.apps, excluded: nextExcluded } }),
      excluded ? `${trimmed} → Stock OEM` : `${trimmed} → Autonomous`
    );
  };

  const handleViewJournal = async () => {
    if (!isNativeBridge) {
      setJournalJson(
        JSON.stringify(
          { format: 'CFJ4', entryCount: status.baselineNodesSnapshotted, entries: [] },
          null,
          2
        )
      );
      return;
    }
    try {
      const raw = await execChecked(`${RESOLVE_BIN}; "$BIN" --journal`);
      setJournalJson(JSON.stringify(extractJsonObject(raw), null, 2));
      setErrorMsg(null);
    } catch (err) {
      setErrorMsg(`Unable to read CFJ4 journal: ${String(err)}`);
    }
  };

  const handleExportDiag = async () => {
    try {
      let pretty = '';
      if (!isNativeBridge) {
        pretty = JSON.stringify(
          {
            reportFormat: 'coreflow-diag-v6',
            version: status.version,
            generatedAtMs: Date.now(),
            status,
          },
          null,
          2
        );
      } else {
        const raw = await execChecked(`${RESOLVE_BIN}; "$BIN" --diag`);
        pretty = JSON.stringify(extractJsonObject(raw), null, 2);
      }
      setDiagJson(pretty);
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(pretty).catch(() => {});
        setFeedback(isId ? 'Diagnostik diekspor & disalin ke clipboard.' : 'Diagnostic report copied to clipboard.');
      } else {
        setFeedback(isId ? 'Diagnostik siap di bawah.' : 'Diagnostic report generated below.');
      }
      setErrorMsg(null);
    } catch (err) {
      setErrorMsg(`Unable to export diagnostics: ${String(err)}`);
    }
  };

  const handleRestoreBaseline = async () => {
    if (
      !window.confirm(
        isId
          ? 'Pulihkan semua node kernel CoreFlow ke nilai bawaan OEM dan hentikan coreflowd?'
          : 'Restore all CoreFlow-managed kernel nodes to OEM baseline and stop coreflowd?'
      )
    ) {
      return;
    }
    setRestoring(true);
    try {
      if (isNativeBridge) {
        await execChecked(`${RESOLVE_BIN}; "$BIN" --rollback-baseline`);
        setJournalJson(null);
        await refreshNative();
      } else {
        setStatus((prev) => ({ ...prev, running: false, baselineNodesSnapshotted: 0 }));
      }
      addLog('BASELINE', 'Rollback', 'OEM factory baseline restored cleanly.');
      setFeedback(isId ? 'Baseline OEM berhasil dipulihkan.' : 'OEM baseline restored cleanly.');
    } catch (err) {
      setErrorMsg(`Restore failed: ${String(err)}`);
    } finally {
      setRestoring(false);
    }
  };

  const handleLearningSkip = async () => {
    setRestoring(true);
    try {
      if (isNativeBridge) {
        await execChecked(`${RESOLVE_BIN}; "$BIN" --learning-skip`);
        await refreshNative();
      } else {
        setStatus((prev) => ({
          ...prev,
          systemLearning: {
            ...prev.systemLearning,
            active: false,
            phase: 'active_self_evaluating',
            overallProgressPct: 100,
            completedSteps: prev.systemLearning.totalSteps,
          },
        }));
      }
      setFeedback(
        isId
          ? 'Kalibrasi awal diselesaikan · evaluasi & koreksi mandiri berkala 6 jam aktif.'
          : 'Initial calibration finalized · continuous 6-hour self-evaluation active.'
      );
    } catch (err) {
      setErrorMsg(`Learning skip failed: ${String(err)}`);
    } finally {
      setRestoring(false);
    }
  };

  const handleLearningRestart = async () => {
    setRestoring(true);
    try {
      if (isNativeBridge) {
        await execChecked(`${RESOLVE_BIN}; "$BIN" --learning-restart`);
        await refreshNative();
      } else {
        setStatus((prev) => ({
          ...prev,
          systemLearning: {
            ...prev.systemLearning,
            active: true,
            phase: 'observing',
            trigger: 'manual_restart',
            overallProgressPct: 16,
            completedSteps: 1,
            remainingSec: 86400,
          },
        }));
      }
      setFeedback(
        isId
          ? 'Kalibrasi & koreksi mandiri 1–2 hari dimulai ulang (optimasi tetap aktif).'
          : 'Restarted 1–2 day active calibration & self-correction overlay.'
      );
    } catch (err) {
      setErrorMsg(`Learning restart failed: ${String(err)}`);
    } finally {
      setRestoring(false);
    }
  };

  const healthScore = useMemo(() => computeHealthScore(status), [status]);
  const readiness = useMemo(() => computePillarReadiness(status), [status]);
  const rawModeMeta = MODE_LABELS[status.mode] ?? { label: status.mode, labelId: status.mode, tone: 'neutral' as const };
  const modeLabel = status.inspectionMode
    ? isId
      ? 'Dijeda · OEM'
      : 'Paused · OEM'
    : isId
      ? rawModeMeta.labelId
      : rawModeMeta.label;

  const regimeLabel = formatAutonomousRegime(status.autonomousRegime, isId);
  const excludedSet = useMemo(
    () => new Set(status.apps.excluded.map((x) => x.toLowerCase())),
    [status.apps.excluded]
  );
  const appDnaByPkg = useMemo(() => {
    const map = new Map<string, AppDnaEntrySummary>();
    for (const d of status.appDnaEntries) {
      map.set(d.pkg.toLowerCase(), d);
    }
    return map;
  }, [status.appDnaEntries]);

  const totalExcluded = status.apps.excluded.length;

  const filteredInstalledApps = useMemo(() => {
    const q = appSearch.trim().toLowerCase();
    const list = installedApps.filter((pkg) => {
      const lower = pkg.toLowerCase();
      if (appFilter === 'rules' && !excludedSet.has(lower)) return false;
      return !q || lower.includes(q);
    });
    return [...list].sort((a, b) => {
      const ea = excludedSet.has(a.toLowerCase()) ? 0 : 1;
      const eb = excludedSet.has(b.toLowerCase()) ? 0 : 1;
      if (ea !== eb) return ea - eb;
      const da = appDnaByPkg.has(a.toLowerCase()) ? 0 : 1;
      const db = appDnaByPkg.has(b.toLowerCase()) ? 0 : 1;
      return da !== db ? da - db : a.localeCompare(b);
    });
  }, [installedApps, appSearch, appFilter, excludedSet, appDnaByPkg]);

  const navTabs: { id: NavTab; label: string; Icon: React.FC<{ className?: string }> }[] = proMode
    ? [
        { id: 'home', label: isId ? 'Beranda' : 'Home', Icon: Activity },
        { id: 'control', label: isId ? 'Kontrol' : 'Control', Icon: Sliders },
        { id: 'live', label: 'Live AI', Icon: Radio },
        { id: 'apps', label: isId ? 'Aplikasi' : 'Apps', Icon: AppWindow },
        { id: 'system', label: isId ? 'Setelan' : 'Settings', Icon: Settings },
      ]
    : [
        { id: 'home', label: isId ? 'Beranda' : 'Home', Icon: Activity },
        { id: 'control', label: isId ? 'Kontrol' : 'Control', Icon: Sliders },
        { id: 'apps', label: isId ? 'Aplikasi' : 'Apps', Icon: AppWindow },
        { id: 'system', label: isId ? 'Setelan' : 'Settings', Icon: Settings },
      ];

  const trendText = formatTrend(status.thermalVelocityCpm, isId);
  const ramUsedGb = Math.max(0, status.memory.totalBytes - status.memory.availableBytes) / 1024 ** 3;
  const ramTotGb = status.memory.totalBytes / 1024 ** 3;
  const ramFrac = status.memory.totalBytes > 0 ? Math.min(1, ramUsedGb / Math.max(0.1, ramTotGb)) : 0;
  const zramUsedGb = Math.max(0, status.memory.swapTotalBytes - status.memory.swapFreeBytes) / 1024 ** 3;
  const zramTotGb = status.memory.swapTotalBytes / 1024 ** 3;
  const zramFrac = status.memory.swapTotalBytes > 0 ? Math.min(1, zramUsedGb / Math.max(0.1, zramTotGb)) : 0;

  const socTempVal = status.socTempCelsius !== null ? `${Math.round(status.socTempCelsius)}°C` : '--';
  const socTempPct = Math.max(8, Math.min(100, (((status.socTempCelsius ?? 34) - 25) / 30) * 100));
  const socTempColor =
    status.socTempCelsius === null || status.socTempCelsius < 41
      ? '#22c55e'
      : status.socTempCelsius < 46
        ? '#f59e0b'
        : '#ef4444';
  const powerW = status.batteryPower.powerMw > 0 ? status.batteryPower.powerMw / 1000 : null;
  const powerVal = powerW !== null ? `${powerW.toFixed(1)} W` : '--';
  const powerPct = Math.max(10, Math.min(100, ((powerW ?? 1.5) / 6.0) * 100));
  const hzPct = Math.max(25, Math.min(100, (status.hardware.refreshHz / 120) * 100));
  const cadenceLabel =
    status.daemonIntelligence.awakeCadenceHz < 0.55
      ? `${status.daemonIntelligence.awakeCadenceHz.toFixed(2)} Hz`
      : `${status.daemonIntelligence.awakeCadenceHz.toFixed(1)} Hz`;
  const sensorHealthy =
    !status.daemonIntelligence.sensorHealth ||
    status.daemonIntelligence.sensorHealth.toLowerCase() === 'healthy';

  return (
    <div
      className="min-h-screen flex flex-col font-sans antialiased"
      style={{
        background: 'var(--md-sys-color-background)',
        color: 'var(--md-sys-color-on-surface)',
      }}
    >
      <PixelHeader
        isDark={isDark}
        onToggleTheme={toggleTheme}
        lang={lang}
        onToggleLang={toggleLang}
        modeLabel={modeLabel}
        version={status.version}
        healthScore={healthScore}
        nativeMode={isNativeBridge}
        nativeConnected={nativeConnected}
        proMode={proMode}
        onToggleProMode={() => updateProMode(!proMode)}
        onOpenStudio={() => setShowStudio(true)}
      />

      <main className="mx-auto w-full max-w-4xl flex-1 space-y-4 px-3.5 pt-4 pb-28 sm:px-5">
        {!isNativeBridge && (
          <div
            className="rounded-xl px-3.5 py-2 text-[11px] font-medium leading-snug"
            style={{
              background: 'var(--md-sys-color-warning-container)',
              color: 'var(--md-sys-color-on-warning-container)',
            }}
          >
            {isId
              ? 'Mode Pratinjau Browser — di Android root (Magisk / KSU / APatch), semua kontrol terhubung langsung ke coreflowd.'
              : 'Browser Preview Mode — on rooted Android (Magisk / KSU / APatch), changes apply live to coreflowd.'}
          </div>
        )}

        {feedback && (
          <div
            className="rounded-xl px-3.5 py-2 text-xs font-medium"
            style={{
              background: 'var(--md-sys-color-success-container)',
              color: 'var(--md-sys-color-on-success-container)',
            }}
          >
            {feedback}
          </div>
        )}

        {errorMsg && (
          <div
            className="rounded-xl px-3.5 py-2 text-xs font-medium"
            style={{
              background: 'var(--md-sys-color-error-container)',
              color: 'var(--md-sys-color-on-error-container)',
            }}
          >
            {errorMsg}
          </div>
        )}

        {/* ========================= TAB 1: HOME ========================= */}
        {activeTab === 'home' && !proMode && (
          <div className="space-y-4">
            <SystemLearningCard
              learning={status.systemLearning}
              isId={isId}
              busy={restoring}
              onSkip={() => void handleLearningSkip()}
              onRestart={() => void handleLearningRestart()}
            />
            {/* Lite Mode: Authentic HyperOS 4 Soft-Glass Live Engine Hero */}
            <section className="cf-soft-horizon space-y-4 p-4 sm:p-5">
              <div className="flex items-center justify-between gap-2">
                <span
                  className="inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-[11px] font-semibold"
                  style={{
                    background: !status.running
                      ? 'rgba(239,68,68,0.14)'
                      : status.inspectionMode
                        ? 'rgba(245,158,11,0.14)'
                        : status.thermalGuard
                          ? 'rgba(249,115,22,0.14)'
                          : 'rgba(34,197,94,0.14)',
                    color: !status.running
                      ? '#ef4444'
                      : status.inspectionMode
                        ? '#f59e0b'
                        : status.thermalGuard
                          ? '#f97316'
                          : '#22c55e',
                  }}
                >
                  <span className="h-1.5 w-1.5 rounded-full bg-current" />
                  {!status.running
                    ? isId ? 'Nonaktif' : 'Stopped'
                    : status.inspectionMode
                      ? isId ? 'Dijeda' : 'Paused'
                      : status.thermalGuard
                        ? isId ? 'Penjaga Suhu' : 'Thermal Guard'
                        : status.mode === 'GAMING'
                          ? isId ? 'Mode Gaming' : 'Gaming Mode'
                          : isId ? 'Aktif · Optimal' : 'Active · Optimal'}
                </span>
                <span className="text-[11px] font-medium" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                  {!status.running
                    ? isId ? 'Engine Mati' : 'Engine Off'
                    : status.inspectionMode
                      ? isId ? 'Mode Pabrik' : 'Stock Mode'
                      : isId ? 'Otonom' : 'Autonomous'}
                </span>
              </div>

              <div className="space-y-1">
                <h1 className="text-lg sm:text-xl font-bold tracking-tight">
                  {!status.running
                    ? isId ? 'CoreFlow Sedang Berhenti' : 'CoreFlow Engine Stopped'
                    : status.inspectionMode
                      ? isId ? 'Berjalan di Mode Pabrik' : 'Running in Stock Mode'
                      : status.thermalGuard
                        ? isId ? 'Menjaga Suhu Tetap Nyaman' : 'Keeping Temperature Safe'
                        : status.mode === 'GAMING'
                          ? isId ? 'Performa Gaming Stabil' : 'Steady Gaming Performance'
                          : isId ? 'Adem & Mulus Otomatis' : 'Cool & Smooth Automatically'}
                </h1>
                <p className="text-xs leading-relaxed" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                  {!status.running
                    ? isId
                      ? 'Aktifkan kembali agar CoreFlow menjaga suhu, kelancaran, dan baterai secara otomatis.'
                      : 'Start CoreFlow to automatically balance temperature, smoothness, and battery.'
                    : status.inspectionMode
                      ? isId
                        ? 'Semua pengaturan dikembalikan ke standar pabrik sementara waktu.'
                        : 'All kernel tuning is temporarily paused in stock factory mode.'
                      : isId
                        ? 'CoreFlow menyesuaikan performa secara diam-diam di latar belakang — tanpa perlu diatur manual.'
                        : 'CoreFlow silently balances performance in the background — no manual setup needed.'}
                </p>
              </div>

              {/* Integrated 3-Column Vitals Bar with Precision Gauges */}
              <div
                className="grid grid-cols-3 gap-3 rounded-2xl p-3"
                style={{
                  background: isDark ? 'rgba(0,0,0,0.28)' : 'rgba(243,246,250,0.92)',
                  border: '1px solid var(--md-sys-color-outline-variant)',
                }}
              >
                <div className="space-y-1.5">
                  <div className="text-[10.5px] font-medium" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                    {isId ? 'Suhu' : 'Temp'}
                  </div>
                  <div className="font-mono text-sm font-bold tabular-nums">{socTempVal}</div>
                  <div className="h-1.5 w-full overflow-hidden rounded-full" style={{ background: 'var(--md-sys-color-surface-container-highest)' }}>
                    <div className="h-full rounded-full transition-all" style={{ width: `${socTempPct}%`, background: socTempColor }} />
                  </div>
                </div>
                <div className="space-y-1.5">
                  <div className="text-[10.5px] font-medium" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                    {isId ? 'Layar' : 'Display'}
                  </div>
                  <div className="font-mono text-sm font-bold tabular-nums">{status.hardware.refreshHz} Hz</div>
                  <div className="h-1.5 w-full overflow-hidden rounded-full" style={{ background: 'var(--md-sys-color-surface-container-highest)' }}>
                    <div className="h-full rounded-full transition-all" style={{ width: `${hzPct}%`, background: '#3482ff' }} />
                  </div>
                </div>
                <div className="space-y-1.5">
                  <div className="text-[10.5px] font-medium" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                    {isId ? 'Daya' : 'Power'}
                  </div>
                  <div className="font-mono text-sm font-bold tabular-nums">{powerVal}</div>
                  <div className="h-1.5 w-full overflow-hidden rounded-full" style={{ background: 'var(--md-sys-color-surface-container-highest)' }}>
                    <div className="h-full rounded-full transition-all" style={{ width: `${powerPct}%`, background: '#38bdf8' }} />
                  </div>
                </div>
              </div>

              <div className="flex items-center gap-2.5">
                {status.running ? (
                  <button
                    type="button"
                    disabled={savingKey !== null}
                    onClick={handleTogglePause}
                    className="md3-btn-tonal flex-1"
                  >
                    {status.inspectionMode ? <Play className="h-3.5 w-3.5" /> : <Pause className="h-3.5 w-3.5" />}
                    <span>
                      {status.inspectionMode
                        ? isId ? 'Lanjutkan' : 'Resume'
                        : isId ? 'Jeda' : 'Pause'}
                    </span>
                  </button>
                ) : (
                  <button
                    type="button"
                    disabled={starting}
                    onClick={() => void handleStartDaemon()}
                    className="md3-btn-tonal flex-1"
                  >
                    <Play className="h-3.5 w-3.5" />
                    <span>{starting ? '...' : isId ? 'Aktifkan' : 'Start'}</span>
                  </button>
                )}
                <button
                  type="button"
                  onClick={() => setShowStudio(true)}
                  className="md3-btn-filled flex-[1.2]"
                >
                  <BookOpen className="h-3.5 w-3.5" />
                  <span>CoreFlow Studio</span>
                </button>
              </div>
            </section>

            {/* Lite Mode: Active Protections Card */}
            <section className="md3-card-elevated space-y-3 p-4">
              <h2 className="text-xs font-bold tracking-tight">
                {isId ? 'Perlindungan Aktif Sekarang' : 'Active Protections Right Now'}
              </h2>
              <div className="space-y-2.5">
                {[
                  {
                    title: isId ? 'Penjaga Suhu Adaptif' : 'Adaptive Thermal Guard',
                    detail:
                      status.running && !status.inspectionMode
                        ? status.thermalGuard
                          ? isId ? 'Aktif menurunkan panas secara halus' : 'Actively easing heat smoothly'
                          : isId ? `Suhu ${socTempVal} · Siaga penuh (${cadenceLabel})` : `Temp ${socTempVal} · Standing guard (${cadenceLabel})`
                        : isId ? 'Menunggu CoreFlow aktif' : 'Waiting for CoreFlow to run',
                    color: status.thermalGuard ? '#f97316' : '#22c55e',
                  },
                  {
                    title: isId ? 'Kelancaran Layar & Sentuhan' : 'Display & Touch Fluidity',
                    detail:
                      status.running && !status.inspectionMode
                        ? status.mode === 'GAMING'
                          ? isId ? 'Mode Gaming · Frame & sentuhan diprioritaskan' : 'Gaming Mode · Prioritizing steady frames & touch'
                          : isId ? `${status.hardware.refreshHz} Hz · Menjaga guliran tetap halus` : `${status.hardware.refreshHz} Hz · Keeping scrolling fluid`
                        : isId ? 'Menggunakan pengaturan bawaan pabrik' : 'Using stock factory behavior',
                    color: '#3482ff',
                  },
                  {
                    title: isId ? 'Efisiensi Daya & Baterai' : 'Battery & Power Efficiency',
                    detail:
                      status.running && !status.inspectionMode
                        ? status.batteryPower.bypassActive
                          ? isId ? 'Bypass Charging aktif · Baterai tetap dingin' : 'Bypass Charging active · Battery stays cool'
                          : isId ? `Konsumsi ${powerVal} · Otomatis hemat saat diam` : `Drawing ${powerVal} · Auto-saving when idle`
                        : isId ? 'Penghematan otonom tidak aktif' : 'Autonomous power saving inactive',
                    color: '#38bdf8',
                  },
                ].map((item, idx) => (
                  <div
                    key={item.title}
                    className={`flex items-start gap-2.5 ${idx > 0 ? 'pt-2.5' : ''}`}
                    style={idx > 0 ? { borderTop: '1px solid var(--md-sys-color-outline-variant)' } : undefined}
                  >
                    <span
                      className="mt-1.5 h-2 w-2 shrink-0 rounded-full"
                      style={{ background: status.running && !status.inspectionMode ? item.color : '#94a3b8' }}
                    />
                    <div className="min-w-0 flex-1">
                      <div className="text-xs font-semibold">{item.title}</div>
                      <p className="text-[11px]" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                        {item.detail}
                      </p>
                    </div>
                  </div>
                ))}
              </div>
            </section>

            {/* Quick Pro Mode Footer */}
            <button
              type="button"
              onClick={() => updateProMode(true)}
              className="md3-card-elevated flex w-full items-center justify-between gap-2 px-4 py-3 text-left"
            >
              <span className="text-xs" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                {isId ? 'Ingin metrik kernel lengkap?' : 'Want full kernel telemetry?'}
              </span>
              <span className="text-xs font-semibold" style={{ color: 'var(--md-sys-color-primary)' }}>
                {isId ? 'Mode Pro →' : 'Pro Mode →'}
              </span>
            </button>
          </div>
        )}

        {activeTab === 'home' && proMode && (
          <div className="space-y-4">
            <SystemLearningCard
              learning={status.systemLearning}
              isId={isId}
              busy={restoring}
              onSkip={() => void handleLearningSkip()}
              onRestart={() => void handleLearningRestart()}
            />
            {/* Hero Status Card */}
            <section className="md3-card-elevated space-y-3.5 p-4">
              <div className="flex items-start justify-between gap-2">
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span
                      className="h-2.5 w-2.5 shrink-0 rounded-full"
                      style={{
                        background: !status.running
                          ? '#ef4444'
                          : status.inspectionMode || status.thermalGuard
                            ? '#f59e0b'
                            : status.bootSettleActive || status.mode === 'BOOT_SETTLE'
                              ? '#38bdf8'
                              : '#22c55e',
                      }}
                    />
                    <h1 className="truncate text-base font-bold tracking-tight">
                      {regimeLabel}
                    </h1>
                  </div>
                  <p
                    className="mt-0.5 truncate font-mono text-[11px]"
                    style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                  >
                    {status.foregroundPackage || status.hardware.socModel}
                  </p>
                </div>
                <span className="md3-badge md3-badge-primary font-mono shrink-0">
                  {readiness.readyCount}/4 {isId ? 'Pilar' : 'Pillars'}
                </span>
              </div>

              {(status.bootSettleActive ||
                status.mode === 'BOOT_SETTLE' ||
                (status.running && status.bootRampProgress < 0.99)) && (
                <div
                  className="flex items-center justify-between gap-2 rounded-xl px-3 py-2 text-[11px] font-semibold"
                  style={{
                    background: 'rgba(56, 189, 248, 0.13)',
                    color: '#38bdf8',
                    border: '1px solid rgba(56, 189, 248, 0.25)',
                  }}
                >
                  <span className="truncate">
                    {status.bootSettleActive || status.mode === 'BOOT_SETTLE'
                      ? isId
                        ? `BOOT_SETTLE · Menenangkan termal pasca-boot (${Math.round(status.bootSettleDurationSec)}s · 0 tulis sysfs)`
                        : `BOOT_SETTLE · Post-boot thermal calm sanctuary (${Math.round(status.bootSettleDurationSec)}s · 0 sysfs writes)`
                      : isId
                        ? `Soft-Start Aktif · Otoritas aktuasi ${Math.round(status.bootRampProgress * 100)}%`
                        : `Soft-Start Active · Actuation authority ${Math.round(status.bootRampProgress * 100)}%`}
                  </span>
                  <span className="font-mono text-[10px] shrink-0">
                    {status.bootSettleActive || status.mode === 'BOOT_SETTLE'
                      ? 'SANCTUARY'
                      : `${Math.round(status.bootRampProgress * 100)}%`}
                  </span>
                </div>
              )}

              {/* 4 Uniform Metric Tiles */}
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
                <div className="cf-metric-tile">
                  <div className="cf-metric-label">
                    <span className="h-1.5 w-1.5 rounded-full" style={{ background: '#22c55e' }} />
                    SoC Temp
                  </div>
                  <div className="cf-metric-value">
                    {status.socTempCelsius !== null ? `${status.socTempCelsius.toFixed(1)}°C` : '--'}
                  </div>
                </div>
                <div className="cf-metric-tile">
                  <div className="cf-metric-label">
                    <span className="h-1.5 w-1.5 rounded-full" style={{ background: '#38bdf8' }} />
                    Render
                  </div>
                  <div className="cf-metric-value">{Math.round(status.renderPressure * 100)}%</div>
                </div>
                <div className="cf-metric-tile">
                  <div className="cf-metric-label">
                    <span className="h-1.5 w-1.5 rounded-full" style={{ background: '#a78bfa' }} />
                    UClamp
                  </div>
                  <div className="cf-metric-value">{status.actuators.threadUclampMin}</div>
                </div>
                <div className="cf-metric-tile">
                  <div className="cf-metric-label">
                    <span className="h-1.5 w-1.5 rounded-full" style={{ background: '#34d399' }} />
                    Headroom
                  </div>
                  <div className="cf-metric-value">{Math.round(status.capacityScale * 100)}%</div>
                </div>
              </div>

              {/* Quick Actions Row */}
              <div className="flex items-center gap-2">
                {status.running ? (
                  <>
                    <button
                      type="button"
                      disabled={savingKey !== null}
                      onClick={handleTogglePause}
                      className={`${status.inspectionMode ? 'md3-btn-filled' : 'md3-btn-tonal'} flex-1`}
                    >
                      {status.inspectionMode ? <Play className="h-3.5 w-3.5" /> : <Pause className="h-3.5 w-3.5" />}
                      <span>
                        {status.inspectionMode
                          ? isId
                            ? 'Lanjutkan'
                            : 'Resume'
                          : isId
                            ? 'Jeda (A/B)'
                            : 'Pause (A/B)'}
                      </span>
                    </button>
                    {status.batteryPower.bypassSupported && (
                      <button
                        type="button"
                        disabled={savingKey !== null}
                        onClick={() => handleTogglePowerFlag('bypass_charging', 'bypassCharging', 'Bypass Charging')}
                        className={`${status.batteryPower.bypassActive ? 'md3-btn-filled' : 'md3-btn-tonal'} flex-1`}
                      >
                        <BatteryCharging className="h-3.5 w-3.5" />
                        <span>
                          {status.batteryPower.bypassActive
                            ? isId
                              ? 'Bypass Aktif'
                              : 'Bypass ON'
                            : isId
                              ? 'Bypass Mati'
                              : 'Bypass OFF'}
                        </span>
                      </button>
                    )}
                  </>
                ) : (
                  <button
                    type="button"
                    disabled={starting}
                    onClick={() => void handleStartDaemon()}
                    className="md3-btn-filled w-full"
                  >
                    <Play className="h-3.5 w-3.5" />
                    <span>{starting ? '...' : isId ? 'Jalankan CoreFlow Engine' : 'Start CoreFlow Engine'}</span>
                  </button>
                )}
              </div>

              <DualSparkline samples={status.history} trendLabel={trendText} isId={isId} />
            </section>

            {/* Live Zero-Profile Autonomous Engine Card (Synced with DaemonIntelligence & Graphics) */}
            <div className="space-y-2">
              <div className="cf-section-title">
                {isId ? 'Mesin Otonom Real-Time' : 'Real-Time Autonomous Engine'}
              </div>
              <section className="md3-card-elevated space-y-3 p-4">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    <span
                      className="h-2.5 w-2.5 shrink-0 rounded-full"
                      style={{
                        background: status.inspectionMode
                          ? '#f59e0b'
                          : status.lowBatteryEco
                            ? '#10b981'
                            : '#22c55e',
                      }}
                    />
                    <span className="truncate text-sm font-bold">{regimeLabel}</span>
                  </div>
                  <span className="md3-badge md3-badge-primary shrink-0">
                    {status.lowBatteryEco ? 'Auto-Eco ≤20%' : 'Zero-Profile'}
                  </span>
                </div>
                <p
                  className="text-xs leading-relaxed"
                  style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                >
                  {isId
                    ? '100% Otonom tanpa profil manual — menyatukan jalur sentuh <5ms, OverScroller adaptif Hz, deteksi game 3D otomatis, Kendali Termal EAS multi-cgroup, Low-Battery Eco ≤20%, dan App DNA secara real-time.'
                    : '100% Zero-Profile autonomous — unifying <5ms touch response, Hz-adaptive OverScroller hold, automatic 3D gaming detection, multi-cgroup EAS thermal pacing, Low-Battery Eco ≤20%, and App DNA in real time.'}
                </p>
                <div className="grid grid-cols-3 gap-2">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">EAS Cap</div>
                    <div className="cf-metric-value">
                      {status.actuators.easTopAppCapPct < 100
                        ? `${status.actuators.easTopAppCapPct}%`
                        : 'Max'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">App DNA</div>
                    <div className="cf-metric-value">{status.hyperFluid.appDnaLearned}</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Fling Hold</div>
                    <div className="cf-metric-value">
                      {status.lowBatteryEco
                        ? '500ms'
                        : status.hardware.refreshHz >= 115
                          ? '950ms'
                          : status.hardware.refreshHz >= 85
                            ? '850ms'
                            : '750ms'}
                    </div>
                  </div>
                </div>
                <div className="grid grid-cols-3 gap-2">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">
                      {status.thermalModel?.closedLoopActive
                        ? status.thermalModel.twinFlushes
                          ? `RC Twin (${status.thermalModel.twinFlushes}×)`
                          : 'RC Budget'
                        : 'RC Model'}
                    </div>
                    <div className="cf-metric-value">
                      {status.thermalModel?.powerBudgetMw != null
                        ? `${(status.thermalModel.powerBudgetMw / 1000).toFixed(2)}W`
                        : status.thermalModel?.sustainablePowerMw != null
                          ? `${(status.thermalModel.sustainablePowerMw / 1000).toFixed(2)}W`
                          : status.thermalModel && status.thermalModel.steps > 0
                            ? `${status.thermalModel.confidence}%`
                            : '--'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">
                      {(status.coupledOrchestration.waterfillPowerTransferPct ?? 0) > 0.5
                        ? 'Water-Fill'
                        : 'EDP Knee'}
                    </div>
                    <div className="cf-metric-value">
                      {(status.coupledOrchestration.waterfillPowerTransferPct ?? 0) > 0.5
                        ? `GPU ${(status.coupledOrchestration.gpuHeadroomScale ?? 1).toFixed(2)}x`
                        : status.siliconEdp?.calibrated
                          ? `${status.siliconEdp.kneeScale.toFixed(2)}x`
                          : status.siliconEdp && status.siliconEdp.samples > 0
                            ? `${status.siliconEdp.populatedBins}/8`
                            : '--'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Causal</div>
                    <div className="cf-metric-value">
                      {status.causalVerification
                        ? `${status.causalVerification.effectiveCount}✓ / ${status.causalVerification.bypassedCount}⊘`
                        : '--'}
                    </div>
                  </div>
                </div>
                <div className="grid grid-cols-3 gap-2">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">
                      <span
                        className="h-1.5 w-1.5 rounded-full"
                        style={{ background: status.daemonIntelligence.awakeCadenceHz < 0.55 ? '#10b981' : '#38bdf8' }}
                      />
                      {isId ? 'Ritme' : 'Cadence'}
                    </div>
                    <div className="cf-metric-value">{cadenceLabel}</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">
                      <span
                        className="h-1.5 w-1.5 rounded-full"
                        style={{ background: sensorHealthy ? '#22c55e' : '#f59e0b' }}
                      />
                      {isId ? 'Sensor' : 'Sensors'}
                    </div>
                    <div className="cf-metric-value">
                      {sensorHealthy ? (isId ? 'Sehat' : 'Healthy') : status.daemonIntelligence.sensorHealth}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">
                      <span className="h-1.5 w-1.5 rounded-full" style={{ background: '#818cf8' }} />
                      {status.daemonIntelligence.suppressedFalseJanks > 0 ? 'Jank Guard' : 'Preload'}
                    </div>
                    <div className="cf-metric-value">
                      {status.daemonIntelligence.suppressedFalseJanks > 0
                        ? `${status.daemonIntelligence.suppressedFalseJanks} · ${status.daemonIntelligence.preloaderBucket}`
                        : status.daemonIntelligence.preloaderBucket}
                    </div>
                  </div>
                </div>
              </section>

              {status.synapticCortex && (
                <section className="cf-panel p-4 space-y-3" aria-label="9-Brain Synaptic Cortex">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <div className="text-[11px] font-bold uppercase tracking-wider" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                        {isId ? '9-Brain Synaptic Cortex' : '9-Brain Synaptic Cortex'}
                      </div>
                      <div className="text-sm font-bold tracking-tight mt-0.5">
                        {status.synapticCortex.dominantIntent.replace(/_/g, ' ')}
                        {status.synapticCortex.bottleneck !== 'none'
                          ? ` · ${status.synapticCortex.bottleneck.replace(/_/g, ' ')}`
                          : ''}
                      </div>
                    </div>
                    <div className="flex flex-wrap items-center gap-1.5">
                      <span className="md3-badge md3-badge-success">
                        {`${Math.round(status.synapticCortex.consensus.coherenceScore * 100)}% ${isId ? 'koheren' : 'coherent'}`}
                      </span>
                      {status.synapticCortex.activeVetoes.map((veto) => (
                        <span key={veto} className="md3-badge md3-badge-warning">
                          {`VETO: ${veto.replace(/_/g, ' ')}`}
                        </span>
                      ))}
                    </div>
                  </div>
                  <div className="grid grid-cols-4 gap-1.5">
                    {status.synapticCortex.ganglia.map((g) => (
                      <div key={g.id} className="cf-metric-tile !p-2">
                        <div className="cf-metric-label capitalize truncate">{g.id}</div>
                        <div className="cf-metric-value !text-[11px] font-mono tabular-nums">
                          {`E${Math.round(g.excitatory * 100)} · I${Math.round(g.inhibitory * 100)}`}
                        </div>
                      </div>
                    ))}
                  </div>
                </section>
              )}
            </div>

            {/* Session Impact 2x3 Uniform Grid */}
            <div className="space-y-2">
              <div className="cf-section-title">{isId ? 'Dampak Sesi' : 'Session Impact'}</div>
              <section className="md3-card-elevated p-3.5">
                <div className="grid grid-cols-3 gap-2">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Uptime</div>
                    <div className="cf-metric-value">{formatDuration(status.session.uptimeSec)}</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Bursts</div>
                    <div className="cf-metric-value">{status.session.launchBursts}</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Pre-Read</div>
                    <div className="cf-metric-value">{formatBytes(status.actuators.prereadBytes)}</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Avg / Peak</div>
                    <div className="cf-metric-value">
                      {status.session.avgSocTempCelsius !== null
                        ? `${Math.round(status.session.avgSocTempCelsius)}/${Math.round(
                            status.session.peakSocTempCelsius ?? status.session.avgSocTempCelsius
                          )}°`
                        : '--'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Guards</div>
                    <div className="cf-metric-value">{status.session.thermalGuardEvents}</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">CFJ4</div>
                    <div className="cf-metric-value">{status.baselineNodesSnapshotted}</div>
                  </div>
                </div>
              </section>
            </div>

            {/* Quick Pro Footer */}
            <div className="md3-card-elevated flex items-center justify-between gap-2 px-4 py-3 text-xs">
              <button
                type="button"
                onClick={() => setShowStudio(true)}
                className="font-semibold"
                style={{ color: 'var(--md-sys-color-primary)' }}
              >
                CoreFlow Studio
              </button>
              <button
                type="button"
                onClick={() => updateProMode(false)}
                className="font-medium"
                style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
              >
                {isId ? 'Ganti ke Mode Lite →' : 'Switch to Lite Mode →'}
              </button>
            </div>
          </div>
        )}

        {/* ========================= TAB 2: CONTROL HUB ========================= */}
        {activeTab === 'control' && !proMode && (
          <div className="space-y-4">
            <div className="space-y-2">
              <div className="cf-section-title">
                {isId ? 'Performa & Kelancaran' : 'Performance & Smoothness'}
              </div>
              <section className="md3-card-elevated space-y-3 p-4">
                <FeatureRow
                  Icon={Sparkles}
                  title={isId ? 'Guliran & Frame Halus' : 'Smooth Scrolling & Frames'}
                  desc={isId ? 'Menjaga animasi & respons sentuhan tetap lancar di segala aplikasi' : 'Keeps scrolling, animations, and touch crisp across all apps'}
                  enabled={status.features.frameSmoothness}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_frame_smoothness', 'frameSmoothness', 'Frame Smoothness')}
                />
                <FeatureRow
                  Icon={HardDrive}
                  title={isId ? 'Buka Aplikasi Lebih Cepat' : 'Faster App Launches'}
                  desc={isId ? 'Mempercepat bacaan penyimpanan saat membuka aplikasi berat' : 'Accelerates storage read bursts when opening heavy apps'}
                  enabled={status.features.storageBurst}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_storage_burst', 'storageBurst', 'Storage Burst')}
                />
                <FeatureRow
                  Icon={MemoryStick}
                  title={isId ? 'Jaga Memori Tetap Lega' : 'Keep Memory Clean'}
                  desc={isId ? 'Mencegah patah-patah saat berpindah banyak aplikasi' : 'Prevents stutter when switching between multiple apps'}
                  enabled={status.features.memoryGuard}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_memory_guard', 'memoryGuard', 'Memory Guard')}
                />
              </section>
            </div>

            <div className="space-y-2">
              <div className="cf-section-title">
                {isId ? 'Suhu & Baterai' : 'Thermal & Battery'}
              </div>
              <section className="md3-card-elevated space-y-3 p-4">
                <FeatureRow
                  Icon={Flame}
                  title={isId ? 'Penjaga Suhu Adaptif' : 'Adaptive Thermal Guard'}
                  desc={isId ? 'Mencegah HP cepat panas dengan pengaturan tenaga yang halus' : 'Prevents overheating with gentle real-time thermal pacing'}
                  enabled={status.features.thermalPacing}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_thermal_pacing', 'thermalPacing', 'Thermal Pacing')}
                />
                {status.batteryPower.bypassSupported && (
                  <FeatureRow
                    Icon={Gamepad2}
                    title={isId ? 'Bypass Otomatis saat Gaming' : 'Auto Bypass in Gaming'}
                    desc={isId ? 'Daya langsung ke sistem saat main game sambil dicas' : 'Powers system directly while gaming on charger to keep battery cool'}
                    enabled={status.powerConfig.bypassOnGaming}
                    disabled={savingKey !== null}
                    onToggle={() => handleTogglePowerFlag('bypass_on_gaming', 'bypassOnGaming', 'Auto Bypass Gaming')}
                  />
                )}
                <FeatureRow
                  Icon={Battery}
                  title={isId ? 'Pelindung Pengisian Cepat' : 'Fast-Charge Thermal Guard'}
                  desc={isId ? 'Menjaga kesehatan baterai saat suhu pengisian meningkat' : 'Protects battery longevity when charging temperatures rise'}
                  enabled={status.features.batteryStepCharging}
                  disabled={savingKey !== null}
                  onToggle={() =>
                    handleToggleFeature('enable_battery_step_charging', 'batteryStepCharging', 'Step Charging')
                  }
                />
              </section>
            </div>

            <div className="md3-card-elevated flex items-center justify-between gap-2 px-4 py-3 text-xs">
              <button
                type="button"
                onClick={() => setShowStudio(true)}
                className="font-semibold"
                style={{ color: 'var(--md-sys-color-primary)' }}
              >
                {isId ? 'Buka CoreFlow Studio' : 'Open CoreFlow Studio'}
              </button>
              <button
                type="button"
                onClick={() => updateProMode(true)}
                className="font-medium"
                style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
              >
                {isId ? 'Kontrol Lengkap (Pro) →' : 'Full Controls (Pro) →'}
              </button>
            </div>
          </div>
        )}

        {activeTab === 'control' && proMode && (
          <div className="space-y-4">
            {/* CPU Clusters */}
            <div className="space-y-2">
              <div className="cf-section-title">{isId ? 'CPU & Penjadwal EAS' : 'CPU & EAS Scheduler'}</div>
              <section className="md3-card-elevated space-y-3 p-4">
                {status.cpuClusters.length > 0 && (
                  <div className="space-y-2.5">
                    {status.cpuClusters.map((c, idx) => {
                      const frac = c.maxKhz > 0 && c.curKhz > 0 ? Math.min(1, Math.max(0.05, c.curKhz / c.maxKhz)) : 0;
                      return (
                        <div key={`${c.role}-${idx}`} className="space-y-1">
                          <div className="flex items-center justify-between text-xs">
                            <span className="font-semibold uppercase">
                              {c.role} · <span className="font-mono font-normal opacity-80">{c.governor}</span>
                            </span>
                            <span className="font-mono text-[11px] tabular-nums opacity-85">
                              {c.curKhz > 0 ? `${Math.round(c.curKhz / 1000)} MHz` : '--'}
                              {c.maxKhz > 0 ? ` / ${Math.round(c.maxKhz / 1000)}` : ''}
                            </span>
                          </div>
                          <div className="md3-progress-track">
                            <div className="md3-progress-bar" style={{ width: `${Math.round(frac * 100)}%` }} />
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}

                <FeatureRow
                  Icon={Sparkles}
                  title="Per-TID Frame Smoothness"
                  desc={`UClamp ${status.actuators.threadUclampMin}..${status.actuators.threadUclampMax} (${status.actuators.boostedTids} TIDs)`}
                  enabled={status.features.frameSmoothness}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_frame_smoothness', 'frameSmoothness', 'Frame Smoothness')}
                />
              </section>
            </div>

            {/* GPU, Graphics API & Thermal Zones */}
            <div className="space-y-2">
              <div className="cf-section-title">{isId ? 'GPU, API Grafis & Zona Termal' : 'GPU, Graphics API & Thermal Zones'}</div>
              <section className="md3-card-elevated space-y-3 p-4">
                <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">GPU</div>
                    <div className="cf-metric-value">{status.graphics.gpuModel || status.hardware.gpuModel || 'Devfreq'}</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">GPU Busy</div>
                    <div className="cf-metric-value">
                      {status.gpuBusyPct !== null ? `${Math.round(status.gpuBusyPct)}%` : '--'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Vulkan / ANGLE</div>
                    <div className="cf-metric-value">
                      {status.graphics.vulkanAvailable ? 'VK' : 'GL'} · {status.graphics.angleAvailable ? 'ANGLE' : 'Std'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">HWUI / Active</div>
                    <div className="cf-metric-value">
                      {status.graphics.hwuiRenderer} · {status.graphics.foregroundApi}
                    </div>
                  </div>
                </div>
                {status.thermalZones.length > 0 && (
                  <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
                    {status.thermalZones.slice(0, 6).map((z, idx) => (
                      <div key={`${z.id}-${idx}`} className="cf-metric-tile">
                        <div className="cf-metric-label">{z.type}</div>
                        <div className="cf-metric-value">{z.celsius.toFixed(1)}°C</div>
                      </div>
                    ))}
                  </div>
                )}
                <FeatureRow
                  Icon={Flame}
                  title="Rust PID + RLS Thermal Pacing"
                  desc={`${Math.round(status.capacityScale * 100)}% headroom · ${status.actuators.managedEnvelopeNodes} nodes`}
                  enabled={status.features.thermalPacing}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_thermal_pacing', 'thermalPacing', 'Thermal Pacing')}
                />
              </section>
            </div>

            {/* Power & CFJ4 Bypass Charging */}
            <div className="space-y-2">
              <div className="cf-section-title">{isId ? 'Daya & Bypass Charging' : 'Power & Bypass Charging'}</div>
              <section className="md3-card-elevated space-y-3 p-4">
                {status.batteryPower.available && (
                  <div className="grid grid-cols-3 gap-2">
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">Battery</div>
                      <div className="cf-metric-value">
                        {status.batteryPower.capacityPct !== null
                          ? `${status.batteryPower.capacityPct}%`
                          : status.batteryPower.status}
                      </div>
                    </div>
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">Power</div>
                      <div className="cf-metric-value">
                        {status.batteryPower.powerMw > 0
                          ? `${(status.batteryPower.powerMw / 1000).toFixed(1)} W`
                          : '--'}
                      </div>
                    </div>
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">Batt Temp</div>
                      <div className="cf-metric-value">
                        {status.batteryPower.temperatureCelsius !== null
                          ? `${status.batteryPower.temperatureCelsius.toFixed(1)}°C`
                          : '--'}
                      </div>
                    </div>
                  </div>
                )}

                {status.batteryPower.available && (
                  <div
                    className="rounded-2xl p-3 space-y-1.5"
                    style={{
                      background: status.batteryPower.degradedCellShield
                        ? 'color-mix(in srgb, #ef4444 12%, var(--md-sys-color-surface-container))'
                        : 'var(--md-sys-color-surface-container)',
                    }}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="text-xs font-bold">
                        {isId ? 'Kesehatan Sel Baterai (Brain 7)' : 'Battery Cell Health (Brain 7)'}
                      </span>
                      <span
                        className={
                          status.batteryPower.degradedCellShield
                            ? 'md3-badge md3-badge-warning'
                            : 'md3-badge md3-badge-success'
                        }
                      >
                        {(status.batteryPower.cellHealthGrade || 'healthy').toUpperCase()}
                        {status.batteryPower.degradedCellShield ? ' · SHIELD' : ''}
                      </span>
                    </div>
                    <div className="font-mono text-[11px]" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                      {status.batteryPower.voltageMv > 0 ? `${Math.round(status.batteryPower.voltageMv)} mV` : '-- mV'}
                      {status.batteryPower.sohPct != null ? ` · SoH ${Math.round(status.batteryPower.sohPct)}%` : ''}
                      {status.batteryPower.internalResistanceMohm != null
                        ? ` · R_int ${Math.round(status.batteryPower.internalResistanceMohm)} mΩ`
                        : ''}
                      {(status.batteryPower.cellJouleLossMw ?? 0) >= 0.5
                        ? ` · Joule ${Math.round(status.batteryPower.cellJouleLossMw ?? 0)} mW`
                        : ''}
                      {(status.batteryPower.electrochemicalScaleCap ?? 1) < 0.99
                        ? ` · I²R ${Math.round((status.batteryPower.electrochemicalScaleCap ?? 1) * 100)}%`
                        : ''}
                      {status.batteryPower.cycleCount != null ? ` · ${status.batteryPower.cycleCount} cyc` : ''}
                    </div>
                    {((status.batteryPower.batteryTechnology && status.batteryPower.batteryTechnology !== 'Unknown') ||
                      (status.batteryPower.batteryAuthentic && status.batteryPower.batteryAuthentic !== 'unknown') ||
                      Boolean(status.batteryPower.batteryModel)) && (
                      <div className="font-mono text-[11px]" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                        {[
                          status.batteryPower.batteryTechnology && status.batteryPower.batteryTechnology !== 'Unknown'
                            ? status.batteryPower.batteryTechnology
                            : null,
                          status.batteryPower.batteryAuthentic === 'authentic'
                            ? isId ? 'OEM Ori' : 'OEM Authentic'
                            : status.batteryPower.batteryAuthentic === 'aftermarket'
                              ? isId ? 'Non-OEM · Gantian' : 'Aftermarket Cell'
                              : null,
                          status.batteryPower.batteryModel || null,
                        ]
                          .filter(Boolean)
                          .join(' · ')}
                      </div>
                    )}
                    {status.batteryPower.batteryAuthentic === 'aftermarket' && (
                      <p className="text-[11px] leading-relaxed" style={{ color: '#f59e0b' }}>
                        {isId
                          ? 'Baterai terdeteksi Non-OEM / gantian (authentic=0): batas termal pengisian diperketat −2.0°C dan arus dibatasi ≤1.5A demi keamanan sel.'
                          : 'Non-OEM / replacement battery detected (authentic=0): charging thermal taper tightened by −2.0°C and capped ≤1.5A for cell safety.'}
                      </p>
                    )}
                    {status.batteryPower.degradedCellShield && (
                      <p className="text-[11px] leading-relaxed" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                        {isId
                          ? 'Degraded-Cell Shield aktif: lonjakan arus & pengisian cepat ditahan untuk mencegah mati mendadak dan panas. Software tidak bisa memperbaiki baterai kembung — segera ganti sel baterai.'
                          : 'Degraded-Cell Shield active: peak current spikes and fast-charging are limited to prevent sudden shutdowns and excess heat. Software cannot repair a physically swollen cell — please replace the battery.'}
                      </p>
                    )}
                  </div>
                )}

                {status.batteryPower.bypassSupported && (() => {
                  const bypassVerified = status.batteryPower.bypassHardwareVerified === true;
                  const isChargePause = status.batteryPower.bypassMode === 'charge_pause';
                  const bypassTitle = isChargePause
                    ? (isId ? 'Jeda Cas (VBUS Cut · CFJ4)' : 'Charge Pause (VBUS Cut · CFJ4)')
                    : 'Bypass Charging (Power-Path · CFJ4)';
                  const bypassDesc = !bypassVerified
                    ? (isId
                        ? 'Terkunci — hanya aktif pada perangkat yang sudah diuji langsung oleh pembuat (PARROTPRO).'
                        : 'Locked — only enabled on hardware directly tested by the creator (PARROTPRO).')
                    : status.batteryPower.bypassActive
                      ? `Active (${status.batteryPower.bypassReason})`
                      : isChargePause
                        ? (isId
                            ? 'Memutus arus VBUS masuk (baterai tetap turun perlahan). Ideal untuk Batas Cas & jeda panas, bukan 0 mA gaming bypass.'
                            : 'Cuts VBUS input (battery discharges slowly while paused). Best for Charge Ceiling & thermal pause, not 0 mA gaming bypass.')
                        : (isId
                            ? 'Alirkan daya langsung ke sistem tanpa memanaskan baterai'
                            : 'Power device directly while plugged in without heating battery');
                  return (
                    <>
                      {!bypassVerified && (
                        <div
                          className="rounded-2xl p-3 text-[11px] leading-relaxed"
                          style={{
                            background: 'var(--md-sys-color-surface-container)',
                            color: 'var(--md-sys-color-on-surface-variant)',
                          }}
                        >
                          {isId
                            ? 'Fitur Bypass / Jeda Cas belum bisa diaktifkan secara luas — hanya tersedia pada perangkat yang sudah diuji langsung oleh pembuat (PARROTPRO) demi keamanan PMIC & baterai.'
                            : 'Bypass / Charge Pause is not broadly enabled yet — restricted to hardware directly verified by the creator (PARROTPRO) for PMIC & battery safety.'}
                        </div>
                      )}
                      <FeatureRow
                        Icon={BatteryCharging}
                        title={bypassTitle}
                        desc={bypassDesc}
                        enabled={bypassVerified && status.powerConfig.bypassCharging}
                        disabled={savingKey !== null || !bypassVerified}
                        onToggle={() => handleTogglePowerFlag('bypass_charging', 'bypassCharging', bypassTitle)}
                      />
                      <FeatureRow
                        Icon={Gamepad2}
                        title={
                          isChargePause
                            ? (isId ? 'Auto Jeda Cas saat Gaming' : 'Auto Charge Pause in Gaming')
                            : (isId ? 'Auto Bypass saat Gaming' : 'Auto Bypass in Gaming')
                        }
                        desc={
                          !bypassVerified
                            ? (isId
                                ? 'Terkunci hingga hardware PMIC perangkat ini terverifikasi langsung.'
                                : 'Locked until this device PMIC is directly verified.')
                            : isChargePause
                              ? (isId
                                  ? 'Hentikan pengisian saat bermain (mode VBUS Cut: baterai tetap berkurang perlahan)'
                                  : 'Pause charging during games (VBUS Cut mode: battery still drains slowly)')
                              : (isId
                                  ? 'Aktifkan Bypass Charging otomatis saat game berjalan'
                                  : 'Automatically engage bypass charging during Gaming Mode')
                        }
                        enabled={bypassVerified && status.powerConfig.bypassOnGaming}
                        disabled={savingKey !== null || !bypassVerified}
                        onToggle={() => handleTogglePowerFlag('bypass_on_gaming', 'bypassOnGaming', 'Auto Bypass Gaming')}
                      />
                      <div className="space-y-1.5 pt-1">
                        <div className="flex items-center justify-between text-xs">
                          <span className="font-semibold">
                            {isId ? 'Batas Cas Baterai (Charge Ceiling)' : 'Battery Charge Ceiling'}
                          </span>
                          <span className="font-mono text-[11px] opacity-75">
                            {!bypassVerified
                              ? (isId ? 'TERKUNCI' : 'LOCKED')
                              : status.powerConfig.chargeLimitPct === 0
                                ? 'OFF'
                                : `${status.powerConfig.chargeLimitPct}%`}
                          </span>
                        </div>
                        <div className="cf-seg-bar grid-cols-4">
                          {[0, 80, 85, 90].map((pct) => (
                            <button
                              key={pct}
                              type="button"
                              disabled={savingKey !== null || !bypassVerified}
                              onClick={() => handleChargeLimit(pct)}
                              className={`cf-seg-btn ${bypassVerified && status.powerConfig.chargeLimitPct === pct ? 'is-active' : ''}`}
                            >
                              {pct === 0 ? 'Off' : `${pct}%`}
                            </button>
                          ))}
                        </div>
                      </div>
                    </>
                  );
                })()}

                <FeatureRow
                  Icon={Battery}
                  title={isId ? 'Penjaga Step-Charging Termal' : 'Thermal Step-Charging Guard'}
                  desc={
                    status.batteryPower.thermalStepActive
                      ? 'Stepped down due to battery heat'
                      : isId
                        ? 'Menjaga umur baterai saat fast-charging panas'
                        : 'Protects battery longevity during hot fast-charging'
                  }
                  enabled={status.features.batteryStepCharging}
                  disabled={savingKey !== null}
                  onToggle={() =>
                    handleToggleFeature('enable_battery_step_charging', 'batteryStepCharging', 'Step Charging')
                  }
                />
              </section>
            </div>

            {/* Memory & Storage */}
            <div className="space-y-2">
              <div className="cf-section-title">{isId ? 'Memori & Penyimpanan' : 'Memory & Storage'}</div>
              <section className="md3-card-elevated space-y-3 p-4">
                {ramTotGb > 0 && (
                  <div className="space-y-1">
                    <div className="flex justify-between text-xs">
                      <span className="font-medium">RAM</span>
                      <span className="font-mono text-[11px] tabular-nums opacity-80">
                        {ramUsedGb.toFixed(1)} / {ramTotGb.toFixed(1)} GB
                      </span>
                    </div>
                    <div className="md3-progress-track">
                      <div className="md3-progress-bar" style={{ width: `${Math.round(ramFrac * 100)}%`, background: '#38bdf8' }} />
                    </div>
                  </div>
                )}
                {zramTotGb > 0 && (
                  <div className="space-y-1">
                    <div className="flex justify-between text-xs">
                      <span className="font-medium">ZRAM / Swap</span>
                      <span className="font-mono text-[11px] tabular-nums opacity-80">
                        {zramUsedGb.toFixed(1)} / {zramTotGb.toFixed(1)} GB
                      </span>
                    </div>
                    <div className="md3-progress-track">
                      <div className="md3-progress-bar" style={{ width: `${Math.round(zramFrac * 100)}%`, background: '#a78bfa' }} />
                    </div>
                  </div>
                )}
                <div className="grid grid-cols-3 gap-2">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">CPU PSI</div>
                    <div className="cf-metric-value">
                      {status.cpuPsi !== null ? `${status.cpuPsi.toFixed(1)}%` : '--'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Mem PSI</div>
                    <div className="cf-metric-value">
                      {status.memPsi !== null ? `${status.memPsi.toFixed(1)}%` : '--'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">I/O PSI</div>
                    <div className="cf-metric-value">
                      {status.ioPsi !== null ? `${status.ioPsi.toFixed(1)}%` : '--'}
                    </div>
                  </div>
                </div>
                <div className="grid grid-cols-3 gap-2">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Mem Health</div>
                    <div className="cf-metric-value">{status.hyperFluid.memoryHealthPct}%</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Compactions</div>
                    <div className="cf-metric-value">{status.hyperFluid.idleCompactions}</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Preloads</div>
                    <div className="cf-metric-value">{status.hyperFluid.predictivePreloads}</div>
                  </div>
                </div>
                <div className="grid grid-cols-3 gap-2">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Frame Pacing</div>
                    <div className="cf-metric-value">
                      {status.hyperFluid.measuredFps >= 12 && status.hyperFluid.jankRatio !== null
                        ? `${Math.round(status.hyperFluid.measuredFps)} FPS · ${Math.round(status.hyperFluid.jankRatio * 100)}%`
                        : status.hyperFluid.framePacingAvailable
                          ? 'Ready'
                          : 'RT Proxy'}
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">App DNA</div>
                    <div className="cf-metric-value">
                      {status.hyperFluid.appDnaLearned} · {status.hyperFluid.activeAppBias.toFixed(2)}x
                    </div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">Thermal Eq</div>
                    <div className="cf-metric-value">
                      {status.batteryPower.bypassActive
                        ? 'Bypass'
                        : status.hyperFluid.chargingDamped
                          ? 'Chg Damped'
                          : 'Optimal'}
                    </div>
                  </div>
                </div>
                <FeatureRow
                  Icon={HardDrive}
                  title={`${status.hardware.storageType} Launch Burst`}
                  desc={`Read-ahead: ${status.actuators.readAheadKb || 'OEM'} KB · I/O isolation`}
                  enabled={status.features.storageBurst}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_storage_burst', 'storageBurst', 'Storage Burst')}
                />
                <FeatureRow
                  Icon={MemoryStick}
                  title="MGLRU & Smart Pre-Read"
                  desc={status.hardware.mglruAvailable ? 'Linux MGLRU active · anti-stutter guard' : 'Adaptive VM anti-stutter guard'}
                  enabled={status.features.memoryGuard}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_memory_guard', 'memoryGuard', 'Memory Guard')}
                />
                <FeatureRow
                  Icon={MemoryStick}
                  title={isId ? 'Anti-Aging Memory Compaction' : '9-Hour Anti-Aging Compaction'}
                  desc={
                    isId
                      ? 'Defragmentasi RAM otomatis saat layar mati & dingin (< 42°C)'
                      : 'Proactive RAM defragmentation during cool ScreenOff idle (< 42°C)'
                  }
                  enabled={status.features.idleCompaction}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_idle_compaction', 'idleCompaction', 'Idle Compaction')}
                />
                <FeatureRow
                  Icon={Sparkles}
                  title="Rust Predictive App Preloader"
                  desc={
                    status.hyperFluid.lastPredictedPackage
                      ? `Last pre-warmed: ${status.hyperFluid.lastPredictedPackage}`
                      : isId
                        ? 'Prediksi Markov (<1 KB RAM) hangatkan APK/SO sebelum dibuka'
                        : 'Markov predictor (<1 KB RAM) warms APK/SO pages before launch'
                  }
                  enabled={status.features.predictivePreload}
                  disabled={savingKey !== null}
                  onToggle={() =>
                    handleToggleFeature('enable_predictive_preload', 'predictivePreload', 'Predictive Preloader')
                  }
                />
                <FeatureRow
                  Icon={Activity}
                  title={isId ? 'Fast-Launch Kamera & Video Chain' : 'Fast-Launch Camera & Video Chain'}
                  desc={
                    isId
                      ? 'Boost Per-TID UClamp untuk cameraserver, Camera HAL & MediaCodec'
                      : 'Per-TID UClamp full-chain boost for cameraserver, Camera HAL & MediaCodec'
                  }
                  enabled={status.features.cameraBoost}
                  disabled={savingKey !== null}
                  onToggle={() => handleToggleFeature('enable_camera_boost', 'cameraBoost', 'Camera Full-Chain')}
                />
              </section>
            </div>
          </div>
        )}

        {/* ========================= TAB 3: LIVE AI FEED ========================= */}
        {activeTab === 'live' && (
          <div className="space-y-4">
            <div className="space-y-2">
              <div className="cf-section-title">
                {isId ? 'Prediktor AI & Konteks Live' : 'Live AI Predictor & Context'}
              </div>
              <section className="md3-card-elevated space-y-3 p-4">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    <span
                      className="h-2.5 w-2.5 shrink-0 rounded-full"
                      style={{ background: status.actuators.contendedNodes > 0 ? '#f59e0b' : '#22c55e' }}
                    />
                    <h2 className="truncate text-sm font-bold">
                      {regimeLabel} · {modeLabel}
                    </h2>
                  </div>
                  <span
                    className={
                      status.actuators.contendedNodes > 0
                        ? 'md3-badge md3-badge-warning'
                        : 'md3-badge md3-badge-success'
                    }
                  >
                    {status.actuators.contendedNodes > 0
                      ? `OEM Yield (${status.actuators.contendedNodes})`
                      : isId
                        ? 'Adaptif'
                        : 'Adaptive'}
                  </span>
                </div>

                <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">{isId ? 'Prediksi 10d' : '10s Forecast'}</div>
                    <div className="cf-metric-value">{Math.round(status.aiPredicted10s)}%</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">{isId ? 'Akurasi AI' : 'Confidence'}</div>
                    <div className="cf-metric-value">{Math.round(status.aiConfidence * 100)}%</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">{isId ? 'Beban CPU' : 'CPU Load'}</div>
                    <div className="cf-metric-value">{Math.round(status.cpuUtilPct)}%</div>
                  </div>
                  <div className="cf-metric-tile">
                    <div className="cf-metric-label">{isId ? 'Tren Suhu' : 'Trend'}</div>
                    <div className="cf-metric-value">{trendText}</div>
                  </div>
                </div>
              </section>
            </div>

            <div className="space-y-2">
              <div className="cf-section-title">
                {isId ? `Log Keputusan Terverifikasi (${status.episodes.length})` : `Verified Decision Episodes (${status.episodes.length})`}
              </div>
              {status.episodes.length === 0 ? (
                <div className="md3-card-elevated p-4 text-xs" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                  {isId
                    ? 'Mesin memantau secara tenang — belum ada mutasi baru.'
                    : 'Engine observing calmly — no new mutations needed yet.'}
                </div>
              ) : (
                <div className="space-y-2">
                  {status.episodes.map((ep) => {
                    const badgeClass =
                      ep.outcome === 'oem_yield'
                        ? 'md3-badge md3-badge-warning'
                        : ep.outcome === 'rolled_back'
                          ? 'md3-badge md3-badge-error'
                          : 'md3-badge md3-badge-success';
                    return (
                      <div key={ep.id} className="md3-card-elevated space-y-1.5 p-3.5">
                        <div className="flex items-center justify-between gap-2">
                          <div className="flex items-center gap-1.5 min-w-0">
                            <span className="md3-badge md3-badge-primary uppercase">{ep.domain}</span>
                            <span className="truncate text-xs font-bold">{ep.trigger}</span>
                          </div>
                          <span className={badgeClass}>
                            {ep.outcome === 'oem_yield'
                              ? 'OEM Yield'
                              : isId
                                ? 'Terverifikasi'
                                : 'Verified'}
                          </span>
                        </div>
                        <p className="text-xs leading-snug">{ep.action}</p>
                        <div
                          className="flex items-center justify-between font-mono text-[10px]"
                          style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                        >
                          <span>{formatClock(ep.tsMs)}</span>
                          <span>
                            {ep.socTempC !== null ? `${ep.socTempC.toFixed(1)}°C · ` : ''}
                            RP {Math.round(ep.renderPressure * 100)}% · Scale {Math.round(ep.capacityScale * 100)}%
                          </span>
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          </div>
        )}

        {/* ========================= TAB 4: APPS ========================= */}
        {activeTab === 'apps' && (
          <div className="space-y-4">
            <section className="md3-card-elevated space-y-3 p-4">
              <div className="flex items-center justify-between gap-2">
                <h2 className="text-sm font-bold">
                  {isId ? `Aturan Aplikasi (${installedApps.length})` : `Installed Apps (${installedApps.length})`}
                </h2>
                <button
                  type="button"
                  disabled={loadingApps}
                  className="md3-btn-tonal"
                  onClick={() => void loadInstalledApps()}
                >
                  <RefreshCw className={`h-3.5 w-3.5 ${loadingApps ? 'animate-spin' : ''}`} />
                  <span>{loadingApps ? '...' : isId ? 'Muat Ulang' : 'Refresh'}</span>
                </button>
              </div>

              <div className="relative">
                <Search
                  className="pointer-events-none absolute left-3 top-1/2 h-3.5 w-3.5 -translate-y-1/2"
                  style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                />
                <input
                  type="text"
                  value={appSearch}
                  onChange={(e) => setAppSearch(e.target.value)}
                  placeholder={isId ? 'Cari nama paket...' : 'Search package name...'}
                  className="w-full rounded-xl py-2 pl-9 pr-3 font-mono text-xs"
                  style={{
                    background: 'var(--md-sys-color-surface-container)',
                    border: '1px solid var(--md-sys-color-outline-variant)',
                    color: 'var(--md-sys-color-on-surface)',
                  }}
                />
              </div>

              <div className="cf-seg-bar grid-cols-2">
                <button
                  type="button"
                  onClick={() => setAppFilter('all')}
                  className={`cf-seg-btn ${appFilter === 'all' ? 'is-active' : ''}`}
                >
                  {isId ? `Semua (${installedApps.length})` : `All (${installedApps.length})`}
                </button>
                <button
                  type="button"
                  onClick={() => setAppFilter('rules')}
                  className={`cf-seg-btn ${appFilter === 'rules' ? 'is-active' : ''}`}
                >
                  {isId ? `Stock OEM (${totalExcluded})` : `Stock OEM (${totalExcluded})`}
                </button>
              </div>

              <div className="max-h-96 space-y-2 overflow-y-auto pr-0.5">
                {filteredInstalledApps.length === 0 ? (
                  <div className="py-4 text-center text-xs" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                    {loadingApps ? '...' : isId ? 'Tidak ada paket yang cocok.' : 'No matching packages.'}
                  </div>
                ) : (
                  filteredInstalledApps.slice(0, 60).map((pkg) => {
                    const isExcluded = excludedSet.has(pkg.toLowerCase());
                    const dna = appDnaByPkg.get(pkg.toLowerCase());
                    return (
                      <div
                        key={pkg}
                        className="flex items-center justify-between gap-3 rounded-xl p-3"
                        style={{
                          background: 'var(--md-sys-color-surface-container)',
                          border: isExcluded
                            ? '1px solid #f59e0b'
                            : '1px solid var(--md-sys-color-outline-variant)',
                        }}
                      >
                        <div className="min-w-0 flex-1 space-y-0.5">
                          <div className="truncate font-mono text-xs font-semibold">{pkg}</div>
                          <div
                            className="text-[10.5px]"
                            style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                          >
                            {isExcluded
                              ? isId
                                ? 'Dikecualikan — berjalan penuh sebagai Stock OEM'
                                : 'Excluded — running unmodified Stock OEM'
                              : dna
                                ? `App DNA · Bias ${dna.uclampBias.toFixed(2)}x · Eff ${dna.efficiencyWeight.toFixed(2)}x (${dna.samples}s)`
                                : isId
                                  ? 'Dikelola otonom oleh CoreFlow'
                                  : 'Autonomously managed by CoreFlow'}
                          </div>
                        </div>
                        <button
                          type="button"
                          disabled={savingKey !== null}
                          onClick={() => handleToggleExcluded(pkg, !isExcluded)}
                          className="shrink-0 rounded-lg px-2.5 py-1.5 text-[11px] font-semibold"
                          style={{
                            background: isExcluded
                              ? '#f59e0b'
                              : 'var(--md-sys-color-surface-container-high)',
                            color: isExcluded
                              ? '#111827'
                              : 'var(--md-sys-color-on-surface)',
                          }}
                        >
                          {isExcluded
                            ? 'Stock OEM'
                            : isId
                              ? 'Otonom'
                              : 'Autonomous'}
                        </button>
                      </div>
                    );
                  })
                )}
              </div>
            </section>

            {/* Manual Stock OEM Exclusion Entry */}
            <section className="md3-card-elevated space-y-3 p-4">
              <h2 className="text-sm font-bold">
                {isId ? 'Kecualikan Paket Manual (Stock OEM)' : 'Manual Stock OEM Exclusion'}
              </h2>
              <div className="flex flex-wrap gap-2">
                <input
                  type="text"
                  value={manualPkg}
                  onChange={(e) => setManualPkg(e.target.value)}
                  placeholder="com.example.package"
                  className="min-w-[160px] flex-1 rounded-xl px-3 py-2 font-mono text-xs"
                  style={{
                    background: 'var(--md-sys-color-surface-container)',
                    border: '1px solid var(--md-sys-color-outline-variant)',
                    color: 'var(--md-sys-color-on-surface)',
                  }}
                />
                <button
                  type="button"
                  className="md3-btn-filled"
                  onClick={() => {
                    handleToggleExcluded(manualPkg, true);
                    setManualPkg('');
                  }}
                >
                  <Plus className="h-3.5 w-3.5" />
                  <span>{isId ? 'Kecualikan' : 'Exclude'}</span>
                </button>
              </div>

              {totalExcluded > 0 && (
                <div className="flex flex-wrap gap-1.5 pt-1">
                  {status.apps.excluded.map((pkg) => (
                    <span key={pkg} className="md3-badge md3-badge-neutral gap-1.5 font-mono">
                      <span>{pkg}</span>
                      <span className="opacity-70">(Stock OEM)</span>
                      <button
                        type="button"
                        aria-label={`Remove ${pkg}`}
                        onClick={() => handleToggleExcluded(pkg, false)}
                      >
                        <Trash2 className="h-3 w-3" />
                      </button>
                    </span>
                  ))}
                </div>
              )}
            </section>
          </div>
        )}

        {/* ========================= TAB 5: SYSTEM ========================= */}
        {activeTab === 'system' && (
          <div className="space-y-4">
            {/* Experience Mode & HyperOS 4 Glass Style */}
            <div className="space-y-2">
              <div className="cf-section-title">
                {isId ? 'Mode Tampilan & Gaya Kaca' : 'Experience Mode & Glass Style'}
              </div>
              <section className="md3-card-elevated space-y-3 p-4">
                <div className="space-y-1.5">
                  <div className="flex items-center justify-between text-xs">
                    <span className="font-semibold">{isId ? 'Mode Pengalaman' : 'Experience Mode'}</span>
                    <span className="text-[11px] font-medium" style={{ color: 'var(--md-sys-color-primary)' }}>
                      {proMode ? (isId ? 'Mode Pro (5 Tab)' : 'Pro Mode (5 Tabs)') : (isId ? 'Mode Lite (4 Tab)' : 'Lite Mode (4 Tabs)')}
                    </span>
                  </div>
                  <div className="cf-seg-bar grid-cols-2">
                    <button
                      type="button"
                      onClick={() => updateProMode(false)}
                      className={`cf-seg-btn ${!proMode ? 'is-active' : ''}`}
                    >
                      {isId ? 'Mode Lite' : 'Lite Mode'}
                    </button>
                    <button
                      type="button"
                      onClick={() => updateProMode(true)}
                      className={`cf-seg-btn ${proMode ? 'is-active' : ''}`}
                    >
                      {isId ? 'Mode Pro' : 'Pro Mode'}
                    </button>
                  </div>
                </div>

                <div className="space-y-1.5">
                  <div className="flex items-center justify-between text-xs">
                    <span className="font-semibold">Liquid Glass</span>
                    <span className="text-[11px] font-medium" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                      {glassStyle === 'tinted' ? 'Tinted' : 'Clear'}
                    </span>
                  </div>
                  <div className="cf-seg-bar grid-cols-2">
                    <button
                      type="button"
                      onClick={() => updateGlassStyle('clear')}
                      className={`cf-seg-btn ${glassStyle === 'clear' ? 'is-active' : ''}`}
                    >
                      Clear
                    </button>
                    <button
                      type="button"
                      onClick={() => updateGlassStyle('tinted')}
                      className={`cf-seg-btn ${glassStyle === 'tinted' ? 'is-active' : ''}`}
                    >
                      Tinted
                    </button>
                  </div>
                  <p
                    className="text-[11px] leading-snug"
                    style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                  >
                    {isId
                      ? 'Clear lebih transparan menampakkan konten di bawahnya. Tinted menambah opasitas dan kontras.'
                      : 'Clear is more transparent, revealing the content beneath. Tinted increases opacity and adds more contrast.'}
                  </p>
                </div>

                <div className="flex items-center justify-between gap-2 pt-1">
                  <span className="text-xs font-semibold">{isId ? 'Palet Aksen' : 'Accent Palette'}</span>
                  <div className="flex items-center gap-2">
                    {ACCENT_SEEDS.map((opt) => (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => handleSelectAccent(opt.id)}
                        className="h-6 w-6 rounded-full"
                        aria-label={opt.label}
                        style={{
                          background: opt.swatch,
                          boxShadow:
                            appearance.accent === opt.id
                              ? '0 0 0 2px var(--md-sys-color-surface), 0 0 0 4px var(--md-sys-color-primary)'
                              : 'none',
                        }}
                      />
                    ))}
                  </div>
                </div>

                <div className="grid grid-cols-2 gap-2">
                  <button type="button" onClick={toggleTheme} className="md3-btn-tonal w-full">
                    {isDark ? (isId ? 'Mode Terang' : 'Light Mode') : isId ? 'Mode Gelap' : 'Dark Mode'}
                  </button>
                  <button type="button" onClick={toggleLang} className="md3-btn-tonal w-full">
                    {isId ? 'Switch to English' : 'Ganti ke Indonesia'}
                  </button>
                </div>

                <button
                  type="button"
                  onClick={() => setShowStudio(true)}
                  className="flex w-full items-center justify-between rounded-xl px-3.5 py-2.5 text-left"
                  style={{
                    background: 'var(--md-sys-color-surface-container)',
                    border: '1px solid var(--md-sys-color-outline-variant)',
                  }}
                >
                  <div className="flex items-center gap-2.5 min-w-0">
                    <BookOpen className="h-4 w-4 shrink-0" style={{ color: 'var(--md-sys-color-primary)' }} />
                    <div className="min-w-0">
                      <div className="text-xs font-bold">CoreFlow Studio</div>
                      <div className="truncate text-[10.5px]" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                        {isId ? 'Panduan interaktif bahasa manusiawi + status live HP' : 'Plain-language interactive guide + live device snapshot'}
                      </div>
                    </div>
                  </div>
                  <ChevronRight className="h-4 w-4 shrink-0 opacity-60" />
                </button>
              </section>
            </div>

            {/* Hardware Atlas & Graphics Stack (Pro Mode) */}
            {proMode && (
              <div className="space-y-2">
                <div className="cf-section-title">{isId ? 'Atlas Perangkat Keras' : 'Hardware Atlas'}</div>
                <section className="md3-card-elevated space-y-3 p-4">
                  <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">SoC</div>
                      <div className="cf-metric-value">{status.hardware.socModel}</div>
                    </div>
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">Storage</div>
                      <div className="cf-metric-value">{status.hardware.storageType}</div>
                    </div>
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">Display</div>
                      <div className="cf-metric-value">{status.hardware.refreshHz} Hz</div>
                    </div>
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">RAM / ZRAM</div>
                      <div className="cf-metric-value">
                        {formatBytes(status.hardware.ramBytes)} / {formatBytes(status.hardware.zramBytes)}
                      </div>
                    </div>
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">Vulkan / ANGLE</div>
                      <div className="cf-metric-value">
                        {status.graphics.vulkanAvailable ? 'Vulkan' : 'GLES'} · {status.graphics.angleAvailable ? 'ANGLE' : 'None'}
                      </div>
                    </div>
                    <div className="cf-metric-tile">
                      <div className="cf-metric-label">MGLRU / UClamp</div>
                      <div className="cf-metric-value">
                        {status.hardware.mglruAvailable ? 'ON' : 'OFF'} ·{' '}
                        {status.actuators.perThreadUclampSupported ? 'TID' : 'OFF'}
                      </div>
                    </div>
                  </div>

                  {status.hardware.umbrellaKernel.detected && (
                    <div
                      className="rounded-xl p-3 text-xs space-y-1.5"
                      style={{ background: 'var(--md-sys-color-primary-container)', color: 'var(--md-sys-color-on-primary-container)' }}
                    >
                      <div className="flex items-center justify-between gap-2 font-bold">
                        <span>
                          Umbrella Kernel {status.hardware.umbrellaKernel.schemaVersion > 0 ? `· Contract v${status.hardware.umbrellaKernel.schemaVersion}` : ''}
                        </span>
                        <span className="font-mono text-[10px] opacity-85">
                          {status.hardware.umbrellaKernel.source === 'sysfs' ? 'sysfs' : 'identity'}
                          {status.hardware.umbrellaKernel.kmiSafe ? ' · KMI-safe' : ''}
                        </span>
                      </div>
                      <div className="font-mono text-[10.5px] opacity-90 truncate">
                        {status.hardware.kernelVersion}
                      </div>
                      {status.hardware.umbrellaKernel.source === 'sysfs' && (
                        <div className="flex flex-wrap gap-1 pt-0.5">
                          {status.hardware.umbrellaKernel.capabilities.uclampTask && (
                            <span className="rounded-md px-1.5 py-0.5 font-mono text-[10px] bg-black/10">UClamp</span>
                          )}
                          {status.hardware.umbrellaKernel.capabilities.psi && (
                            <span className="rounded-md px-1.5 py-0.5 font-mono text-[10px] bg-black/10">PSI</span>
                          )}
                          {status.hardware.umbrellaKernel.capabilities.schedstats && (
                            <span className="rounded-md px-1.5 py-0.5 font-mono text-[10px] bg-black/10">Schedstat</span>
                          )}
                          {status.hardware.umbrellaKernel.capabilities.lruGen && (
                            <span className="rounded-md px-1.5 py-0.5 font-mono text-[10px] bg-black/10">MGLRU</span>
                          )}
                          {status.hardware.umbrellaKernel.capabilities.tcpBbr && (
                            <span className="rounded-md px-1.5 py-0.5 font-mono text-[10px] bg-black/10">BBR</span>
                          )}
                          {status.hardware.umbrellaKernel.capabilities.ufsHcd && (
                            <span className="rounded-md px-1.5 py-0.5 font-mono text-[10px] bg-black/10">UFS</span>
                          )}
                          {status.hardware.umbrellaKernel.capabilities.zramWriteback && (
                            <span className="rounded-md px-1.5 py-0.5 font-mono text-[10px] bg-black/10">ZRAM-WB</span>
                          )}
                        </div>
                      )}
                    </div>
                  )}

                  {status.actuators.semanticKnobsDiscovered > 0 && (
                    <div className="rounded-xl p-3 text-xs space-y-2" style={{ background: 'var(--md-sys-color-surface-container)' }}>
                      <div className="flex items-center justify-between font-bold">
                        <span>
                          Co-Pilot Knobs ({status.actuators.semanticKnobsActive}/{status.actuators.semanticKnobsDiscovered})
                        </span>
                        <span className="font-mono text-[10.5px] opacity-80">
                          OEM Yield: {status.actuators.oemYieldedNodes}
                        </span>
                      </div>
                      {status.actuators.semanticKnobLeaves.length > 0 && (
                        <div className="flex flex-wrap gap-1.5">
                          {status.actuators.semanticKnobLeaves.slice(0, 12).map((leaf) => (
                            <span
                              key={leaf}
                              className="rounded-md px-2 py-0.5 font-mono text-[10px]"
                              style={{ background: 'var(--md-sys-color-secondary-container)' }}
                            >
                              {leaf}
                            </span>
                          ))}
                        </div>
                      )}
                    </div>
                  )}

                  {status.actuators.oemYieldedPaths.length > 0 && (
                    <div
                      className="rounded-xl p-3 text-xs space-y-1"
                      style={{ background: 'var(--md-sys-color-surface-container)' }}
                    >
                      <div className="font-bold">
                        {isId
                          ? `Kolaborasi OEM (${status.actuators.oemYieldedPaths.length} node diserahkan)`
                          : `OEM Collaboration (${status.actuators.oemYieldedPaths.length} nodes yielded)`}
                      </div>
                      <ul className="list-disc pl-4 font-mono text-[10.5px] opacity-85">
                        {status.actuators.oemYieldedPaths.map((p) => (
                          <li key={p} className="truncate">{p}</li>
                        ))}
                      </ul>
                    </div>
                  )}

                  {status.actuators.contendedPaths.length > 0 && (
                    <div
                      className="rounded-xl p-3 text-xs space-y-1"
                      style={{
                        background: 'var(--md-sys-color-warning-container)',
                        color: 'var(--md-sys-color-on-warning-container)',
                      }}
                    >
                      <div className="flex items-center gap-1.5 font-bold">
                        <ShieldAlert className="h-3.5 w-3.5" />
                        <span>OEM Yield ({status.actuators.contendedPaths.length} nodes)</span>
                      </div>
                      <ul className="list-disc pl-4 font-mono text-[10.5px]">
                        {status.actuators.contendedPaths.map((p) => (
                          <li key={p} className="truncate">{p}</li>
                        ))}
                      </ul>
                    </div>
                  )}
                </section>
              </div>
            )}

            {/* CFJ4 Recovery & Diagnostics */}
            <BaselineGuardianCard
              nodesSnapshotted={status.baselineNodesSnapshotted}
              nativeMode={isNativeBridge}
              baselineStatus={status.baselineNodesSnapshotted > 0 ? 'protected' : 'restored'}
            />

            <section className="md3-card-elevated space-y-3 p-4">
              <h2 className="text-sm font-bold">
                {isId ? 'Diagnostik & Pemulihan CFJ4' : 'CFJ4 Diagnostics & Recovery'}
              </h2>
              <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
                <button type="button" className="md3-btn-tonal w-full" onClick={() => void handleViewJournal()}>
                  <FileJson className="h-3.5 w-3.5" />
                  <span>CFJ4</span>
                </button>
                <button type="button" className="md3-btn-tonal w-full" onClick={() => void handleExportDiag()}>
                  <ClipboardCopy className="h-3.5 w-3.5" />
                  <span>Diag</span>
                </button>
                {status.running ? (
                  <button
                    type="button"
                    disabled={restoring}
                    className="md3-btn-filled col-span-2 sm:col-span-1 w-full"
                    onClick={() => void handleRestoreBaseline()}
                  >
                    <RotateCcw className="h-3.5 w-3.5" />
                    <span>{restoring ? '...' : isId ? 'Pulihkan OEM' : 'Restore OEM'}</span>
                  </button>
                ) : (
                  <button
                    type="button"
                    disabled={starting}
                    className="md3-btn-filled col-span-2 sm:col-span-1 w-full"
                    onClick={() => void handleStartDaemon()}
                  >
                    <Play className="h-3.5 w-3.5" />
                    <span>{starting ? '...' : isId ? 'Jalankan' : 'Start'}</span>
                  </button>
                )}
              </div>
              {journalJson && (
                <pre
                  className="max-h-48 overflow-auto rounded-xl p-3 font-mono text-[10.5px]"
                  style={{ background: 'var(--md-sys-color-surface-container)' }}
                >
                  {journalJson}
                </pre>
              )}
              {diagJson && (
                <pre
                  className="max-h-48 overflow-auto rounded-xl p-3 font-mono text-[10.5px]"
                  style={{ background: 'var(--md-sys-color-surface-container)' }}
                >
                  {diagJson}
                </pre>
              )}
            </section>

            {/* About CoreFlow (Synced 100% with Companion App AboutScreen.kt) */}
            <div className="space-y-2">
              <div className="cf-section-title">{isId ? 'Tentang CoreFlow' : 'About CoreFlow'}</div>
              <section className="md3-card-elevated space-y-3.5 p-4">
                <a
                  href="https://github.com/mystivara-creator"
                  target="_blank"
                  rel="noreferrer"
                  className="flex items-center justify-between gap-3 rounded-2xl p-3"
                  style={{
                    background: 'var(--md-sys-color-surface-container)',
                    border: '1px solid var(--md-sys-color-outline-variant)',
                  }}
                >
                  <div className="flex items-center gap-3 min-w-0">
                    {!avatarFailed ? (
                      <img
                        src={GITHUB_AVATAR_URL}
                        alt="Mystivara Creator"
                        onError={() => setAvatarFailed(true)}
                        className="h-11 w-11 shrink-0 rounded-full object-cover"
                        style={{ border: '1.5px solid var(--md-sys-color-outline-variant)' }}
                      />
                    ) : (
                      <div
                        className="flex h-11 w-11 shrink-0 items-center justify-center rounded-full font-bold text-sm"
                        style={{
                          background: 'var(--md-sys-color-primary-container)',
                          color: 'var(--md-sys-color-on-primary-container)',
                        }}
                      >
                        MC
                      </div>
                    )}
                    <div className="min-w-0">
                      <div className="text-sm font-bold truncate">Mystivara Creator</div>
                      <div
                        className="text-[11px] truncate"
                        style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                      >
                        @mystivara-creator · CoreFlow Engine v{status.version}
                      </div>
                    </div>
                  </div>
                  <ExternalLink className="h-4 w-4 shrink-0 opacity-65" />
                </a>

                {/* Official Channels: SociaBuzz, Website, Telegram, GitHub */}
                <div
                  className="divide-y rounded-2xl overflow-hidden"
                  style={{
                    background: 'var(--md-sys-color-surface-container)',
                    border: '1px solid var(--md-sys-color-outline-variant)',
                    borderColor: 'var(--md-sys-color-outline-variant)',
                  }}
                >
                  {CREATOR_CHANNELS.map((ch) => (
                    <a
                      key={ch.id}
                      href={ch.url}
                      target="_blank"
                      rel="noreferrer"
                      className="flex items-center justify-between gap-3 px-3.5 py-2.5"
                      style={{ borderColor: 'var(--md-sys-color-outline-variant)' }}
                    >
                      <div className="flex items-center gap-2.5 min-w-0">
                        <span
                          className="flex h-7 w-7 shrink-0 items-center justify-center rounded-lg text-[10px] font-bold"
                          style={{ background: `${ch.color}22`, color: ch.color }}
                        >
                          {ch.tag}
                        </span>
                        <div className="min-w-0">
                          <div className="text-xs font-semibold truncate">{isId ? ch.titleId : ch.titleEn}</div>
                          <div
                            className="text-[10.5px] truncate"
                            style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                          >
                            {ch.summary}
                          </div>
                        </div>
                      </div>
                      <ChevronRight className="h-4 w-4 shrink-0 opacity-50" />
                    </a>
                  ))}
                </div>

                {/* Social Media Strip */}
                <div className="grid grid-cols-5 gap-1.5">
                  {CREATOR_SOCIALS.map((soc) => (
                    <a
                      key={soc.label}
                      href={soc.url}
                      target="_blank"
                      rel="noreferrer"
                      title={soc.label}
                      className="flex flex-col items-center justify-center gap-1 rounded-xl py-2"
                      style={{
                        background: 'var(--md-sys-color-surface-container)',
                        border: '1px solid var(--md-sys-color-outline-variant)',
                      }}
                    >
                      <span
                        className="flex h-7 w-7 items-center justify-center rounded-full text-[10px] font-bold"
                        style={{ background: `${soc.color}22`, color: soc.color }}
                      >
                        {soc.short}
                      </span>
                      <span className="text-[9.5px] font-medium truncate max-w-full px-1">
                        {soc.label}
                      </span>
                    </a>
                  ))}
                </div>

                {/* Separated License Page Trigger Card */}
                <button
                  type="button"
                  onClick={() => setShowLicense(true)}
                  className="flex w-full items-center justify-between gap-3 rounded-2xl px-3.5 py-3 text-left"
                  style={{
                    background: 'var(--md-sys-color-surface-container)',
                    border: '1px solid var(--md-sys-color-outline-variant)',
                  }}
                >
                  <div className="flex items-center gap-2.5 min-w-0">
                    <FileText className="h-4 w-4 shrink-0" style={{ color: 'var(--md-sys-color-primary)' }} />
                    <div className="min-w-0">
                      <div className="text-xs font-bold">
                        {isId ? 'Lisensi & Kebijakan Sumber' : 'License & Source Policy'}
                      </div>
                      <div
                        className="text-[10.5px] truncate"
                        style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                      >
                        CoreFlow Community Source-Available License v1.0
                      </div>
                    </div>
                  </div>
                  <ChevronRight className="h-4 w-4 shrink-0 opacity-60" />
                </button>

                {/* Bottom Logo-Only AI Sponsors + Autonomous Co-Pilot Footer */}
                <div className="pt-2 space-y-2.5 text-center">
                  <div className="flex items-center justify-center gap-3">
                    {AI_SPONSORS.map((sp) => (
                      <a
                        key={sp.name}
                        href={sp.url}
                        target="_blank"
                        rel="noreferrer"
                        title={sp.name}
                        aria-label={sp.name}
                        className="flex h-9 w-9 items-center justify-center rounded-full text-[11px] font-extrabold"
                        style={{
                          background: `${sp.color}1e`,
                          color: sp.color,
                          border: `1px solid ${sp.color}38`,
                        }}
                      >
                        {sp.badge}
                      </a>
                    ))}
                  </div>
                  <div
                    className="inline-flex items-center gap-1.5 text-[11px] font-semibold tracking-wide"
                    style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
                  >
                    <Cpu className="h-3.5 w-3.5 opacity-80" />
                    <span>Autonomous Co-Pilot</span>
                  </div>
                </div>
              </section>
            </div>

            {proMode && <LiveReactionStream logs={logs} nativeMode={isNativeBridge} />}
          </div>
        )}
      </main>

      {/* HyperOS 4 Bottom Progressive Blur Curtain & Real-Glass Floating Capsule Dock */}
      <div className="cf-bottom-blur-curtain" aria-hidden="true" />
      <nav className="cf-floating-dock-wrap" aria-label="Primary navigation">
        <div
          className={`cf-floating-dock ${navTabs.length === 5 ? 'grid-cols-5' : 'grid-cols-4'}`}
          data-glass={glassStyle}
        >
          {navTabs.map(({ id, label, Icon }) => {
            const active = activeTab === id;
            return (
              <button
                key={id}
                type="button"
                onClick={() => setActiveTab(id)}
                className={`cf-dock-tab ${active ? 'is-active' : ''}`}
                aria-current={active ? 'page' : undefined}
              >
                <Icon className="h-[18px] w-[18px] shrink-0" />
                <span className="leading-none truncate max-w-full px-1">{label}</span>
              </button>
            );
          })}
        </div>
      </nav>

      {/* CoreFlow Studio Modal (Plain-Language Guide + Live Device Telemetry) */}
      {showStudio && (
        <div
          className="fixed inset-0 z-50 flex items-end sm:items-center justify-center p-3 sm:p-5"
          style={{ background: 'rgba(10, 14, 22, 0.56)', backdropFilter: 'blur(10px)' }}
          onClick={() => setShowStudio(false)}
        >
          <div
            className="md3-card-elevated w-full max-w-xl max-h-[86vh] overflow-y-auto p-4 sm:p-5 space-y-3.5"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between gap-2">
              <div>
                <div className="text-[11px] font-bold uppercase tracking-wider" style={{ color: 'var(--md-sys-color-primary)' }}>
                  CoreFlow Studio
                </div>
                <h2 className="text-base font-bold">
                  {isId ? 'Panduan 1 Menit · Bahasa Manusiawi' : '1-Minute Guide · Plain Language'}
                </h2>
              </div>
              <button
                type="button"
                onClick={() => setShowStudio(false)}
                className="md3-icon-btn"
                aria-label="Close CoreFlow Studio"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="grid grid-cols-4 gap-2">
              <div className="cf-metric-tile">
                <div className="cf-metric-label">{isId ? 'Suhu' : 'Temp'}</div>
                <div className="cf-metric-value">{socTempVal}</div>
              </div>
              <div className="cf-metric-tile">
                <div className="cf-metric-label">{isId ? 'Layar' : 'Display'}</div>
                <div className="cf-metric-value">{status.hardware.refreshHz} Hz</div>
              </div>
              <div className="cf-metric-tile">
                <div className="cf-metric-label">{isId ? 'Ritme' : 'Cadence'}</div>
                <div className="cf-metric-value">{cadenceLabel}</div>
              </div>
              <div className="cf-metric-tile">
                <div className="cf-metric-label">App DNA</div>
                <div className="cf-metric-value">{status.hyperFluid.appDnaLearned}</div>
              </div>
            </div>

            <div className="space-y-2">
              {[
                {
                  id: 'auto',
                  badge: '01',
                  title: isId ? 'Otak Otonom (Zero-Profile)' : 'Autonomous Brain (Zero-Profile)',
                  summary: isId ? 'Adaptasi otomatis tanpa gonta-ganti mode manual.' : 'Adapts smoothly with zero manual profile switching.',
                  analogy: isId
                    ? 'Seperti transmisi otomatis mobil modern: saat diam ia melambat ke 0.33 Hz demi hemat daya, dan bangun <5 ms begitu jarimu menyentuh layar.'
                    : 'Like a modern automatic transmission: slows to 0.33 Hz when calm & cool, and wakes in <5 ms the instant you touch the screen.',
                  live: isId
                    ? `Mode ${status.mode} · Ritme ${cadenceLabel} · Sensor ${status.daemonIntelligence.sensorHealth}`
                    : `Mode ${status.mode} · Cadence ${cadenceLabel} · Sensors ${status.daemonIntelligence.sensorHealth}`,
                },
                {
                  id: 'thermal',
                  badge: '02',
                  title: isId ? 'Penjaga Suhu & Baterai' : 'Thermal & Battery Guardian',
                  summary: isId ? 'Mencegah panas berlebih sebelum frame drop terjadi.' : 'Prevents overheating before throttling hits.',
                  analogy: isId
                    ? 'Seperti AC pintar yang mempelajari karakter panas HP-mu (RC Thermal & Silicon EDP) agar tetap nyaman digenggam.'
                    : 'Like a smart thermostat learning your chassis heat & silicon power curve (RC Thermal & EDP) for steady comfort.',
                  live: isId ? `SoC ${socTempVal} · Daya ${powerVal}` : `SoC ${socTempVal} · Power ${powerVal}`,
                },
                {
                  id: 'smooth',
                  badge: '03',
                  title: isId ? 'Kelancaran Layar & Game' : 'Display & Game Fluidity',
                  summary: isId ? 'Scroll mulus & anti boost palsu di layar LTPO.' : 'Silky scrolling & zero false boosts on LTPO panels.',
                  analogy: isId
                    ? 'Memberi jalur prioritas UClamp hanya saat kamu aktif scroll/gaming, dan menyaring penurunan Hz LTPO agar tidak salah dianggap lag.'
                    : 'Prioritizes rendering threads during active scrolling/gaming while filtering out LTPO idle refresh drops.',
                  live: isId
                    ? `Panel ${status.hardware.refreshHz} Hz · ${status.daemonIntelligence.suppressedFalseJanks} jank palsu disaring`
                    : `${status.hardware.refreshHz} Hz display · ${status.daemonIntelligence.suppressedFalseJanks} false janks filtered`,
                },
                {
                  id: 'dna',
                  badge: '04',
                  title: isId ? 'App DNA & Preloader Cerdas' : 'App DNA & Smart Preloader',
                  summary: isId ? 'Belajar kebiasaan aplikasi favorit secara bersih.' : 'Learns real daily app habits cleanly.',
                  analogy: isId
                    ? 'Hanya aplikasi yang dipakai >= 15 detik yang masuk App DNA — keyboard & popup singkat otomatis disaring.'
                    : 'Only apps used >= 15s enter App DNA — keyboards and transient popups are filtered out.',
                  live: isId
                    ? `${status.hyperFluid.appDnaLearned} App DNA · Sesi ${status.daemonIntelligence.preloaderBucket} · ${status.daemonIntelligence.preloaderDwellFiltered} disaring`
                    : `${status.hyperFluid.appDnaLearned} App DNA · Bucket ${status.daemonIntelligence.preloaderBucket} · ${status.daemonIntelligence.preloaderDwellFiltered} filtered`,
                },
                {
                  id: 'graphics',
                  badge: '05',
                  title: isId ? 'API Grafis (Vulkan & ANGLE)' : 'Graphics API (Vulkan & ANGLE)',
                  summary: isId ? 'Jalur grafis modern Vulkan tanpa risiko bootloop.' : 'Modern Vulkan graphics stack with safe rollback.',
                  analogy: isId
                    ? 'ANGLE menerjemahkan game OpenGL lama ke Vulkan agar CPU lebih ringan. Biarkan Global ANGLE OFF dan aktifkan selektif per-game di Companion App.'
                    : 'ANGLE translates legacy OpenGL games onto Vulkan for lower CPU overhead. Keep Global ANGLE OFF and apply selectively per game.',
                  live: `${status.graphics.gpuModel || status.hardware.gpuModel} · ${status.graphics.vulkanAvailable ? 'Vulkan' : 'GLES'} · ${status.graphics.angleAvailable ? 'ANGLE Ready' : 'No ANGLE'}`,
                },
                {
                  id: 'safety',
                  badge: '06',
                  title: isId ? 'Keamanan OEM & Rollback CFJ4' : 'OEM Safety & CFJ4 Rollback',
                  summary: isId ? 'Selalu bisa kembali ke bawaan pabrik 1 ketuk.' : 'Always 1-tap reversible back to factory stock.',
                  analogy: isId
                    ? 'Setiap nilai asli dicatat di jurnal CFJ4 sebelum diubah. Jika sistem OEM mengambil alih node, CoreFlow langsung mengalah dengan sopan.'
                    : 'Every factory value is journaled in CFJ4 first. If your ROM claims a node, CoreFlow yields gracefully.',
                  live: isId
                    ? `${Math.max(status.tamperGuard.guardedNodes, status.tamperGuard.lockedNodes)} node dijaga Sovereign · ${status.baselineNodesSnapshotted} baseline · ${status.actuators.oemYieldedNodes} yield OEM`
                    : `${Math.max(status.tamperGuard.guardedNodes, status.tamperGuard.lockedNodes)} Sovereign-guarded · ${status.baselineNodesSnapshotted} baseline · ${status.actuators.oemYieldedNodes} OEM-yielded`,
                },
              ].map((topic) => {
                const open = studioExpandedId === topic.id;
                return (
                  <div
                    key={topic.id}
                    className="rounded-2xl overflow-hidden"
                    style={{
                      background: 'var(--md-sys-color-surface-container)',
                      border: '1px solid var(--md-sys-color-outline-variant)',
                    }}
                  >
                    <button
                      type="button"
                      onClick={() => setStudioExpandedId(open ? null : topic.id)}
                      className="flex w-full items-center justify-between gap-2.5 p-3 text-left"
                    >
                      <div className="flex items-center gap-2.5 min-w-0">
                        <span
                          className="flex h-7 w-7 shrink-0 items-center justify-center rounded-lg font-mono text-[11px] font-bold"
                          style={{
                            background: 'var(--md-sys-color-primary-container)',
                            color: 'var(--md-sys-color-on-primary-container)',
                          }}
                        >
                          {topic.badge}
                        </span>
                        <div className="min-w-0">
                          <div className="text-xs font-bold truncate">{topic.title}</div>
                          <div className="text-[10.5px] truncate" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                            {topic.summary}
                          </div>
                        </div>
                      </div>
                      <span className="font-mono text-sm font-bold opacity-70">{open ? '−' : '+'}</span>
                    </button>
                    {open && (
                      <div
                        className="px-3 pb-3 pt-2 space-y-2 text-xs"
                        style={{ borderTop: '1px solid var(--md-sys-color-outline-variant)' }}
                      >
                        <p className="leading-relaxed" style={{ color: 'var(--md-sys-color-on-surface-variant)' }}>
                          {topic.analogy}
                        </p>
                        <div
                          className="rounded-xl px-2.5 py-1.5 font-mono text-[10.5px] font-semibold"
                          style={{
                            background: 'var(--md-sys-color-surface-container-high)',
                            color: 'var(--md-sys-color-primary)',
                          }}
                        >
                          {topic.live}
                        </div>
                      </div>
                    )}
                  </div>
                );
              })}
            </div>

            <div className="grid grid-cols-2 gap-2 pt-1">
              <button
                type="button"
                onClick={() => updateProMode(false)}
                className={`${!proMode ? 'md3-btn-filled' : 'md3-btn-tonal'} w-full`}
              >
                {isId ? 'Mode Lite' : 'Lite Mode'}
              </button>
              <button
                type="button"
                onClick={() => updateProMode(true)}
                className={`${proMode ? 'md3-btn-filled' : 'md3-btn-tonal'} w-full`}
              >
                {isId ? 'Mode Pro' : 'Pro Mode'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Separated License Modal (Matches Companion App Page 2 License Screen) */}
      {showLicense && (
        <div
          className="fixed inset-0 z-50 flex items-end sm:items-center justify-center p-3 sm:p-5"
          style={{ background: 'rgba(10, 14, 22, 0.56)', backdropFilter: 'blur(10px)' }}
          onClick={() => setShowLicense(false)}
        >
          <div
            className="md3-card-elevated w-full max-w-lg max-h-[82vh] overflow-y-auto p-4 sm:p-5 space-y-3"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between gap-2">
              <div>
                <div className="text-[11px] font-bold uppercase tracking-wider" style={{ color: 'var(--md-sys-color-primary)' }}>
                  {isId ? 'Lisensi Resmi' : 'Official License'}
                </div>
                <h2 className="text-sm font-bold">CoreFlow Community Source-Available License v1.0</h2>
              </div>
              <button
                type="button"
                onClick={() => setShowLicense(false)}
                className="md3-icon-btn"
                aria-label="Close License"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div
              className="space-y-2.5 rounded-2xl p-3.5 text-xs leading-relaxed"
              style={{
                background: 'var(--md-sys-color-surface-container)',
                color: 'var(--md-sys-color-on-surface-variant)',
              }}
            >
              <p>
                {isId
                  ? 'Hak Cipta © Mystivara Creator. CoreFlow Engine dirilis secara transparan untuk penggunaan pribadi, riset kernel, dan audit keamanan.'
                  : 'Copyright © Mystivara Creator. CoreFlow Engine is released transparently for personal use, kernel research, and security auditing.'}
              </p>
              <p>
                {isId
                  ? '✓ Diizinkan: Memasang secara gratis di perangkat pribadi, mempelajari kode sumber, melaporkan bug, dan mengirim kontribusi resmi melalui GitHub.'
                  : '✓ Permitted: Free installation on personal devices, studying source code, reporting bugs, and submitting official contributions via GitHub.'}
              </p>
              <p>
                {isId
                  ? '✕ Dilarang: Mengubah nama/rebrand, menjual ulang dalam paket berbayar, atau menghapus atribusi pembuat asli tanpa izin tertulis.'
                  : '✕ Prohibited: Rebranding, commercial resale in paid bundles, or stripping original author attribution without written consent.'}
              </p>
              <p>
                {isId
                  ? 'Dikembangkan oleh Mystivara Creator berkolaborasi secara terbuka bersama Autonomous Co-Pilot (Claude, ChatGPT, Gemini).'
                  : 'Authored by Mystivara Creator in open collaboration with Autonomous Co-Pilot (Claude, ChatGPT, Gemini).'}
              </p>
            </div>

            <div className="flex items-center justify-end gap-2">
              <a
                href="https://github.com/mystivara-creator/CoreFlow-Engine/blob/main/LICENSE"
                target="_blank"
                rel="noreferrer"
                className="md3-btn-tonal"
              >
                <ExternalLink className="h-3.5 w-3.5" />
                <span>GitHub LICENSE</span>
              </a>
              <button type="button" onClick={() => setShowLicense(false)} className="md3-btn-filled">
                {isId ? 'Tutup' : 'Close'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

const FeatureRow: React.FC<{
  Icon: React.FC<{ className?: string }>;
  title: string;
  desc: string;
  enabled: boolean;
  disabled: boolean;
  onToggle: () => void;
}> = ({ Icon, title, desc, enabled, disabled, onToggle }) => (
  <div
    className="flex items-center justify-between gap-3 pt-2.5"
    style={{ borderTop: '1px solid var(--md-sys-color-outline-variant)' }}
  >
    <div className="flex items-start gap-2.5 min-w-0">
      <Icon className="mt-0.5 h-4 w-4 shrink-0 opacity-85" />
      <div className="min-w-0">
        <div className="text-xs font-semibold leading-snug">{title}</div>
        <p
          className="text-[11px] leading-snug"
          style={{ color: 'var(--md-sys-color-on-surface-variant)' }}
        >
          {desc}
        </p>
      </div>
    </div>
    <button
      type="button"
      role="switch"
      aria-checked={enabled}
      aria-label={title}
      disabled={disabled}
      onClick={onToggle}
      className="cf-ios-switch"
    >
      <span className="cf-ios-switch-thumb" />
    </button>
  </div>
);

export default App;
