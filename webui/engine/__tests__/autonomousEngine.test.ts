import test from 'node:test';
import assert from 'node:assert/strict';
import {
  assignPackageRule,
  buildSafeSetConfigArg,
  computeHealthScore,
  computePillarReadiness,
  createPreviewStatus,
  formatDuration,
  getPackageRuleCategory,
  isValidPackageName,
  parseInstalledPackages,
  parseV5Status,
  sanitizePackageList,
  stepPreviewStatus,
} from '../autonomousEngine.ts';

test('isValidPackageName and sanitizePackageList accept real Android packages and reject injection attempts', () => {
  assert.equal(isValidPackageName('com.miHoYo.GenshinImpact'), true);
  assert.equal(isValidPackageName('org.mozilla.firefox'), true);
  assert.equal(isValidPackageName('notapackage'), false);
  assert.equal(isValidPackageName('com.app;rm -rf /'), false);
  assert.equal(isValidPackageName("com.app' && id"), false);
  assert.equal(isValidPackageName('com.app\n[general]'), false);

  assert.deepEqual(
    sanitizePackageList([
      ' com.miHoYo.GenshinImpact ',
      'COM.MIHOYO.GENSHINIMPACT',
      'bad;inject',
      'com.android.camera',
    ]),
    ['com.miHoYo.GenshinImpact', 'com.android.camera']
  );
});

test('buildSafeSetConfigArg allowlists only safe keys and single-quoted values', () => {
  assert.equal(buildSafeSetConfigArg('profile', 'autonomous'), "'profile=autonomous'");
  assert.equal(buildSafeSetConfigArg('profile', 'smoothness'), "'profile=smoothness'");
  assert.equal(buildSafeSetConfigArg('profile', 'extreme_hack'), null);
  assert.equal(buildSafeSetConfigArg('enable_frame_smoothness', 'true'), "'enable_frame_smoothness=true'");
  assert.equal(buildSafeSetConfigArg('enable_frame_smoothness', '1;id'), null);
  assert.equal(buildSafeSetConfigArg('excluded_apps', ''), "'excluded_apps='");
  assert.equal(buildSafeSetConfigArg('excluded_apps', 'com.android.camera'), "'excluded_apps=com.android.camera'");
  assert.equal(buildSafeSetConfigArg('gaming_apps', 'com.app$(whoami)'), null);
  assert.equal(buildSafeSetConfigArg('bypass_charging', 'true'), "'bypass_charging=true'");
  assert.equal(buildSafeSetConfigArg('bypass_on_gaming', 'false'), "'bypass_on_gaming=false'");
  assert.equal(buildSafeSetConfigArg('enable_idle_compaction', 'true'), "'enable_idle_compaction=true'");
  assert.equal(buildSafeSetConfigArg('enable_predictive_preload', 'true'), "'enable_predictive_preload=true'");
  assert.equal(buildSafeSetConfigArg('enable_camera_boost', 'false'), "'enable_camera_boost=false'");
  assert.equal(buildSafeSetConfigArg('charge_limit_pct', '85'), "'charge_limit_pct=85'");
  assert.equal(buildSafeSetConfigArg('charge_limit_pct', '0'), "'charge_limit_pct=0'");
  assert.equal(buildSafeSetConfigArg('charge_limit_pct', '45'), null);
  assert.equal(buildSafeSetConfigArg('charge_limit_pct', '100'), null);
  assert.equal(buildSafeSetConfigArg('unknown_key', 'true'), null);
});

test('parseV5Status parses live daemon payload and rejects malformed schema', () => {
  const sample = createPreviewStatus();
  const parsed = parseV5Status(sample);
  assert.equal(parsed.version, '6.3.0');
  assert.equal(parsed.profile, 'autonomous');
  assert.equal(parsed.effectiveProfile, 'autonomous');
  assert.equal(parsed.autonomousRegime, 'interactive_scroll');
  assert.equal(parsed.lowBatteryEco, false);
  assert.ok(Array.isArray(parsed.appDnaEntries) && parsed.appDnaEntries.length > 0);
  assert.equal(parsed.hardware.storageType, 'UFS');
  assert.equal(parsed.graphics.vulkanAvailable, true);
  assert.equal(parsed.graphics.angleAvailable, true);
  assert.equal(parsed.graphics.hwuiRenderer, 'skiavk');
  assert.equal(parsed.daemonIntelligence.awakeCadenceHz, 1.0);
  assert.equal(parsed.daemonIntelligence.sensorHealth, 'healthy');
  assert.equal(parsed.daemonIntelligence.preloaderBucket, 'day');
  assert.equal(parsed.actuators.perThreadUclampSupported, true);
  assert.equal(parsed.actuators.semanticKnobsDiscovered, 25);
  assert.equal(parsed.actuators.oemYieldedNodes, 2);
  assert.ok(parsed.actuators.semanticKnobLeaves.length > 0);
  assert.equal(parsed.hyperFluid.framePacingAvailable, true);
  assert.equal(parsed.hyperFluid.appDnaLearned, 12);
  assert.equal(parsed.tamperGuard.enabled, true);
  assert.equal(parsed.coupledOrchestration.memoryBusScale, 1.0);
  assert.deepEqual(parsed.conflictingModules, []);
  assert.equal(parsed.powerConfig.chargeLimitPct, 85);
  assert.equal(parsed.batteryPower.bypassSupported, true);
  assert.equal(parsed.batteryPower.bypassMode, 'charge_pause');
  assert.equal(parsed.batteryPower.bypassHardwareVerified, true);
  assert.equal(parsed.batteryPower.batteryTechnology, 'Li-poly');
  assert.equal(parsed.batteryPower.batteryAuthentic, 'authentic');
  assert.ok(parsed.cpuClusters.length > 0);
  assert.ok(parsed.episodes.length > 0);
  assert.deepEqual(parsed.apps.excluded, ['com.android.camera']);
  assert.equal(parsed.session.launchBursts, 14);
  assert.equal(parsed.bootSettleActive, false);
  assert.equal(parsed.bootSettleExitReason, 'warm_daemon_restart');
  assert.equal(parsed.bootRampProgress, 1.0);
  const settling = parseV5Status({
    ...sample,
    mode: 'BOOT_SETTLE',
    autonomousRegime: 'boot_settle',
    bootSettleActive: true,
    bootSettleDurationSec: 22.5,
    bootSettleExitReason: 'settling',
    bootRampProgress: 0.0,
  });
  assert.equal(settling.mode, 'BOOT_SETTLE');
  assert.equal(settling.autonomousRegime, 'boot_settle');
  assert.equal(settling.bootSettleActive, true);
  assert.equal(settling.bootSettleDurationSec, 22.5);
  assert.equal(settling.bootRampProgress, 0.0);
  assert.equal(parsed.hardware.umbrellaKernel.detected, false);
  assert.equal(parsed.hardware.umbrellaKernel.source, 'none');
  const umbrellaParsed = parseV5Status({
    ...sample,
    hardware: {
      ...sample.hardware,
      kernelVersion: '6.6.144-Umbrella-Mystivara',
      umbrellaKernel: {
        detected: true,
        source: 'sysfs',
        schemaVersion: 1,
        provider: 'umbrella',
        kmiSafe: true,
        capabilities: {
          uclampTask: true,
          uclampTaskGroup: true,
          schedstats: true,
          psi: true,
          lruGen: true,
          tcpBbr: true,
          ufsHcd: true,
          zramWriteback: true,
          bypassChargingGki: false,
          frameP99NativeGki: false,
          memoryBusDevfreqGki: false,
        },
      },
    },
  });
  assert.equal(umbrellaParsed.hardware.umbrellaKernel.detected, true);
  assert.equal(umbrellaParsed.hardware.umbrellaKernel.source, 'sysfs');
  assert.equal(umbrellaParsed.hardware.umbrellaKernel.schemaVersion, 1);
  assert.equal(umbrellaParsed.hardware.umbrellaKernel.kmiSafe, true);
  assert.equal(umbrellaParsed.hardware.umbrellaKernel.capabilities.tcpBbr, true);
  assert.equal(umbrellaParsed.hardware.umbrellaKernel.capabilities.bypassChargingGki, false);
  assert.throws(() => parseV5Status(null));
  assert.throws(() => parseV5Status({ running: true }));
});

test('per-app Stock OEM exclusion toggle and pm output parsing work safely', () => {
  let rules = createPreviewStatus().apps;
  assert.equal(getPackageRuleCategory(rules, 'com.android.camera'), 'excluded');
  assert.equal(getPackageRuleCategory(rules, 'com.miHoYo.GenshinImpact'), 'default');
  rules = assignPackageRule(rules, 'com.miHoYo.GenshinImpact', 'excluded');
  assert.equal(getPackageRuleCategory(rules, 'com.miHoYo.GenshinImpact'), 'excluded');
  rules = assignPackageRule(rules, 'com.miHoYo.GenshinImpact', 'default');
  assert.equal(getPackageRuleCategory(rules, 'com.miHoYo.GenshinImpact'), 'default');

  const parsedPm = parseInstalledPackages(
    'package:com.whatsapp\npackage:com.android.chrome\npackage:bad;cmd\npackage:com.whatsapp\n'
  );
  assert.deepEqual(parsedPm, ['com.android.chrome', 'com.whatsapp']);
});

test('computeHealthScore, computePillarReadiness, formatDuration, and stepPreviewStatus stay bounded and clean', () => {
  let state = createPreviewStatus();
  assert.equal(computePillarReadiness(state).readyCount, 4);
  assert.equal(formatDuration(3665), '1h 1m');
  assert.equal(formatDuration(125), '2m 5s');
  for (let i = 0; i < 10; i++) {
    state = stepPreviewStatus(state, i);
    const score = computeHealthScore(state);
    assert.ok(score >= 15 && score <= 100);
  }
  assert.ok(state.history.length <= 60);
  const emergency = { ...state, mode: 'THERMAL_EMERGENCY' as const, thermalGuard: true };
  assert.ok(computeHealthScore(emergency) < computeHealthScore(state));
});

test('parseV5Status parses 9-Brain synapticCortex and guardedNodes/guardedPaths accurately', () => {
  const parsed = parseV5Status({
    version: '6.3.0',
    running: true,
    pid: 1234,
    mode: 'GAMING',
    features: {},
    apps: {},
    actuators: {},
    hardware: {},
    batteryPower: {},
    tamperGuard: {
      enabled: true,
      lockedNodes: 2,
      guardedNodes: 4,
      guardedPaths: ['/proc/sys/vm/swappiness', '/proc/sys/net/ipv4/tcp_congestion_control'],
      quarantinedNodes: 0,
      totalEvents: 1,
    },
    synapticCortex: {
      tickCount: 42,
      dominantIntent: 'gaming_3d',
      bottleneck: 'gpu_bound',
      vetoMask: 16,
      activeVetoes: ['unplugged'],
      consensus: {
        netExcitation: 0.78,
        netInhibition: 0.12,
        coherenceScore: 0.96,
        recommendedHeadroom: 0.94,
        allowGaming: true,
        allowPerformanceGov: true,
        allowAutoBypass: false,
        allowSpeculativeBoost: true,
        allowMemoryPrefetch: true,
      },
      contextBelief: {
        gamingProb: 0.91,
        interactiveProb: 0.15,
        mediaProb: 0.0,
        cameraProb: 0.0,
        idleProb: 0.09,
        gamingLatched: true,
      },
      ganglia: {
        context: { excitatory: 0.91, inhibitory: 0.05, confidence: 0.92, vetoMask: 0 },
        thermal: { excitatory: 0.0, inhibitory: 0.12, confidence: 0.95, vetoMask: 0 },
        graphics: { excitatory: 0.84, inhibitory: 0.0, confidence: 0.9, vetoMask: 0 },
        power: { excitatory: 0.0, inhibitory: 0.0, confidence: 0.98, vetoMask: 16 },
      },
    },
  });
  assert.equal(parsed.tamperGuard.guardedNodes, 4);
  assert.deepEqual(parsed.tamperGuard.guardedPaths, [
    '/proc/sys/vm/swappiness',
    '/proc/sys/net/ipv4/tcp_congestion_control',
  ]);
  assert.ok(parsed.synapticCortex);
  assert.equal(parsed.synapticCortex.dominantIntent, 'gaming_3d');
  assert.equal(parsed.synapticCortex.bottleneck, 'gpu_bound');
  assert.deepEqual(parsed.synapticCortex.activeVetoes, ['unplugged']);
  assert.equal(parsed.synapticCortex.consensus.allowAutoBypass, false);
  assert.equal(parsed.synapticCortex.contextBelief.gamingLatched, true);
  assert.equal(parsed.synapticCortex.ganglia.length, 8);
});

test('parseV5Status parses Brain 7 battery cell health and degraded-cell shield telemetry', () => {
  const parsed = parseV5Status({
    version: '6.3.0',
    running: true,
    pid: 2048,
    mode: 'EFFICIENCY',
    features: {},
    apps: {},
    actuators: {},
    hardware: {},
    batteryPower: {
      available: true,
      charging: false,
      capacityPct: 42,
      temperatureCelsius: 36.2,
      voltageMv: 3480,
      currentMa: -920,
      powerMw: 3201,
      status: 'Discharging',
      smartChargingState: 'cell_shield_gentle',
      sohPct: 71.5,
      cycleCount: 612,
      kernelHealth: 'Good',
      internalResistanceMohm: 385.0,
      voltageSagActive: true,
      socCliffDetected: true,
      degradedCellShield: true,
      cellHealthGrade: 'critical',
      cellHealthReason: 'voltage_sag+soc_cliff+high_rint',
    },
    synapticCortex: {
      tickCount: 88,
      dominantIntent: 'low_battery_eco',
      bottleneck: 'power_bound',
      vetoMask: 512,
      activeVetoes: ['cell_degraded'],
    },
  });
  assert.equal(parsed.batteryPower.smartChargingState, 'cell_shield_gentle');
  assert.equal(parsed.batteryPower.sohPct, 71.5);
  assert.equal(parsed.batteryPower.cycleCount, 612);
  assert.equal(parsed.batteryPower.kernelHealth, 'Good');
  assert.equal(parsed.batteryPower.internalResistanceMohm, 385.0);
  assert.equal(parsed.batteryPower.voltageSagActive, true);
  assert.equal(parsed.batteryPower.socCliffDetected, true);
  assert.equal(parsed.batteryPower.degradedCellShield, true);
  assert.equal(parsed.batteryPower.cellHealthGrade, 'critical');
  assert.equal(parsed.batteryPower.cellHealthReason, 'voltage_sag+soc_cliff+high_rint');
  assert.deepEqual(parsed.synapticCortex?.activeVetoes, ['cell_degraded']);
});

test('parseV5Status parses v6.3.0 Unified Physics Engine telemetry accurately', () => {
  const parsed = parseV5Status({
    version: '6.3.0',
    running: true,
    pid: 4096,
    mode: 'GAMING',
    features: {},
    apps: {},
    actuators: {},
    hardware: {},
    batteryPower: {
      available: true,
      charging: false,
      capacityPct: 68,
      temperatureCelsius: 37.8,
      voltageMv: 3880,
      currentMa: -1450,
      powerMw: 5626,
      status: 'Discharging',
      internalResistanceMohm: 120.0,
      cellJouleLossMw: 252.3,
      electrochemicalScaleCap: 0.88,
    },
    coupledOrchestration: {
      regime: 2,
      memoryBusScale: 1.15,
      schedulerResponsivenessScale: 0.92,
      thermalStepdownLead: 0.25,
      couplingMask: 7,
      memoryBusNodes: 3,
      gpuHeadroomScale: 1.06,
      waterfillPowerTransferPct: 8.5,
    },
    thermalModel: {
      valid: true,
      confidence: 85,
      closedLoopActive: true,
      rTheta: 4.82,
      tau: 490.4,
      ambient: 26.43,
      sustainablePowerMw: 1940,
      twinFlushes: 3,
    },
    causalVerification: {
      enabled: true,
      effectiveCount: 3,
      bypassedCount: 1,
      domains: {
        storage_memory_tuning: {
          state: 'effective',
          sampleCount: 18,
          effectiveRatio: 0.82,
          avgImprovementPct: 19.5,
          bypassReason: '',
        },
        memory_bus_floor: {
          state: 'bypassed',
          sampleCount: 12,
          effectiveRatio: 0.25,
          avgImprovementPct: -1.4,
          bypassReason: 'no_measurable_gain',
        },
      },
    },
  });
  assert.equal(parsed.version, '6.3.0');
  assert.equal(parsed.batteryPower.cellJouleLossMw, 252.3);
  assert.equal(parsed.batteryPower.electrochemicalScaleCap, 0.88);
  assert.equal(parsed.coupledOrchestration.gpuHeadroomScale, 1.06);
  assert.equal(parsed.coupledOrchestration.waterfillPowerTransferPct, 8.5);
  assert.equal(parsed.thermalModel?.twinFlushes, 3);
  const storageDom = parsed.causalVerification?.domains.find((d) => d.key === 'storage_memory_tuning');
  const busDom = parsed.causalVerification?.domains.find((d) => d.key === 'memory_bus_floor');
  assert.equal(storageDom?.bypassReason, 'none');
  assert.equal(busDom?.bypassReason, 'no_measurable_gain');
});


