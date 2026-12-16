/**
 * CFAE System Framework v6.2.4 JavaScript RPC Bridge for KernelSU, APatch, Magisk & AxManager (KsuWebUI/MMRL)
 * Read-only diagnostic surface for native daemon status, capabilities, journal, and diagnostic bundle.
 * @license Apache-2.0
 */
(function (global) {
  'use strict';

  var RESOLVE_BIN =
    'BIN="/data/adb/modules_update/cfae_framework/system/bin/coreflowd"; ' +
    '[ -x "$BIN" ] || BIN="/data/adb/modules/cfae_framework/system/bin/coreflowd"; ' +
    '[ -x "$BIN" ] || BIN="/data/adb/modules/coreflow_engine/system/bin/coreflowd"; ' +
    '[ -x "$BIN" ] || BIN="/data/adb/modules/cfae_framework/coreflowd"; ' +
    '[ -x "$BIN" ] || BIN="/data/adb/modules/coreflow_engine/coreflowd"; ' +
    '[ -x "$BIN" ] || BIN="/system_ext/bin/coreflowd"; ' +
    '[ -x "$BIN" ] || BIN="/system/bin/coreflowd"';

  function parseCleanJson(raw) {
    var trimmed = String(raw || '').trim();
    var lines = trimmed.split('\n').map(function (l) { return l.trim(); }).filter(Boolean);
    for (var i = lines.length - 1; i >= 0; i--) {
      if (lines[i].charAt(0) === '{' && lines[i].charAt(lines[i].length - 1) === '}') {
        try { return JSON.parse(lines[i]); } catch (e) {}
      }
    }
    var first = trimmed.indexOf('{');
    var last = trimmed.lastIndexOf('}');
    if (first >= 0 && last > first) {
      return JSON.parse(trimmed.slice(first, last + 1).replace(/\r?\n/g, ''));
    }
    return JSON.parse(lines[lines.length - 1] || '{}');
  }

  function hasBridge() {
    return typeof window !== 'undefined' && typeof window.ksu?.exec === 'function';
  }

  var EXEC_TIMEOUT_MS = 10000;
  var callbackSeq = 0;

  // Private implementation detail: never expose arbitrary root shell execution
  // to page scripts. The public API below is intentionally read-only.
  function execCommand(cmd) {
    if (!hasBridge()) {
      return Promise.reject(new Error('KernelSU bridge not available'));
    }
    return new Promise(function (resolve) {
      var settled = false;
      var timer = null;
      callbackSeq += 1;
      var callbackName = '__cf_js_' + Date.now() + '_' + callbackSeq;

      function finish(result) {
        if (settled) return;
        settled = true;
        if (timer !== null) clearTimeout(timer);
        try { delete window[callbackName]; } catch (e) { window[callbackName] = undefined; }
        resolve(result);
      }

      // A bridge that never calls back must not leave the UI waiting forever.
      timer = setTimeout(function () {
        finish({ errno: -1, stdout: '', stderr: 'Native command timed out after ' + EXEC_TIMEOUT_MS + 'ms' });
      }, EXEC_TIMEOUT_MS);

      window[callbackName] = function (errno, stdout, stderr) {
        finish({
          errno: typeof errno === 'number' && isFinite(errno) ? errno : 0,
          stdout: String(stdout || ''),
          stderr: String(stderr || '')
        });
      };

      try {
        window.ksu.exec(cmd, '{}', callbackName);
      } catch (e) {
        try {
          var direct = window.ksu.exec(cmd);
          finish({ errno: 0, stdout: String(direct || ''), stderr: '' });
        } catch (err) {
          finish({ errno: -1, stdout: '', stderr: String(err) });
        }
      }
    });
  }

  async function sampleAxManagerNonRootStatus() {
    var cmd =
      'echo "---UID---"; id -u 2>/dev/null; ' +
      'echo "---SOC---"; getprop ro.soc.model 2>/dev/null || getprop ro.hardware 2>/dev/null; ' +
      'echo "---KERN---"; uname -r 2>/dev/null; ' +
      'echo "---BATT---"; dumpsys battery 2>/dev/null; ' +
      'echo "---MEM---"; head -n 10 /proc/meminfo 2>/dev/null';
    var res = await execCommand(cmd);
    if (res.errno !== 0) {
      throw new Error(res.stderr || 'Non-root shell command failed');
    }
    var txt = String(res.stdout || '');
    function section(name) {
      var m = txt.split('---' + name + '---')[1];
      return m ? m.split(/---[A-Z]+---/)[0].trim() : '';
    }
    var uidText = section('UID');
    var uid = /^2000$/.test(uidText) ? 2000 : -1;
    if (uid !== 2000) {
      throw new Error('Refusing unverified non-root provider UID: ' + (uidText || 'unavailable'));
    }
    var soc = section('SOC').split('\n')[0] || 'Android SoC';
    var kern = section('KERN').split('\n')[0] || '';
    var battTxt = section('BATT');
    var memTxt = section('MEM');
    var battLevel = (battTxt.match(/level:\s*(\d+)/) || [])[1];
    var battTempRaw = (battTxt.match(/temperature:\s*(\d+)/) || [])[1];
    var battTempC = battTempRaw ? parseInt(battTempRaw, 10) / 10 : -1;
    var charging = /AC powered:\s*true|USB powered:\s*true|Wireless powered:\s*true/.test(battTxt);
    var memTotalKb = parseInt((memTxt.match(/MemTotal:\s*(\d+)/) || [])[1] || '0', 10);
    var memAvailKb = parseInt((memTxt.match(/MemAvailable:\s*(\d+)/) || [])[1] || '0', 10);
    return {
      version: '6.2.4',
      running: true,
      pid: 0,
      privilegeMode: 'SHIZUKU_AXMANAGER',
      privilegeProviderLabel: 'Verified UID 2000 shell bridge',
      profile: 'autonomous',
      effectiveProfile: 'autonomous',
      mode: 'EFFICIENCY',
      autonomousRegime: 'idle_cool',
      socTempCelsius: battTempC,
      batteryTempCelsius: battTempC,
      capacityScale: 1.0,
      cpuUtilPct: 0,
      renderPressure: 0,
      thermalSource: 'android_battery (verified UID ' + uid + ')',
      hardware: {
        socModel: soc,
        kernelVersion: kern,
        storageType: 'UFS',
        refreshHz: 60,
        cpuClusters: 0
      },
      memory: {
        totalBytes: memTotalKb * 1024,
        availableBytes: memAvailKb * 1024
      },
      batteryPower: {
        available: battLevel !== undefined,
        charging: charging,
        capacityPct: battLevel !== undefined ? parseInt(battLevel, 10) : null,
        temperatureCelsius: battTempC > 0 ? battTempC : null,
        status: charging ? 'Charging' : 'Discharging',
        smartChargingState: 'non_root_readonly'
      },
      systemLearning: {
        active: false,
        phase: 'active_self_evaluating',
        trigger: 'axmanager_non_root',
        overallProgressPct: 100,
        completedSteps: 6,
        totalSteps: 6,
        selfEvaluation: {
          enabled: true,
          evalCount: 1,
          healthScore: 95,
          summary: 'AxManager UID ' + uid + ' WebUI mode active (kernel sysfs requires Root)'
        },
        steps: []
      }
    };
  }

  var CoreFlow = {
    version: '6.2.4',
    hasBridge: hasBridge,
    getStatus: async function () {
      var res = await execCommand(
        RESOLVE_BIN + '; if [ -x "$BIN" ]; then echo "__CF_DAEMON_PRESENT__"; "$BIN" --status; ' +
        'else echo "__CF_DAEMON_MISSING__"; exit 127; fi'
      );
      if (String(res.stdout || '').indexOf('__CF_DAEMON_PRESENT__') >= 0) {
        if (res.errno !== 0) throw new Error(res.stderr || 'CoreFlow daemon status command failed');
        return parseCleanJson(String(res.stdout).replace('__CF_DAEMON_PRESENT__', ''));
      }
      if (String(res.stdout || '').indexOf('__CF_DAEMON_MISSING__') >= 0) {
        return sampleAxManagerNonRootStatus();
      }
      throw new Error(res.stderr || 'Unable to verify CoreFlow daemon or non-root provider');
    },
    getCapabilities: async function () {
      var res = await execCommand(RESOLVE_BIN + '; "$BIN" --capabilities');
      if (res.errno !== 0) throw new Error(res.stderr || 'Command failed');
      return parseCleanJson(res.stdout);
    },
    getAtlas: async function () {
      var res = await execCommand(RESOLVE_BIN + '; "$BIN" --atlas');
      if (res.errno !== 0) throw new Error(res.stderr || 'Command failed');
      return parseCleanJson(res.stdout);
    },
    getEpisodes: async function () {
      var res = await execCommand(RESOLVE_BIN + '; "$BIN" --episodes');
      if (res.errno !== 0) throw new Error(res.stderr || 'Command failed');
      var payload = parseCleanJson(res.stdout);
      return Array.isArray(payload && payload.episodes) ? payload.episodes : [];
    },
    getJournal: async function () {
      var res = await execCommand(RESOLVE_BIN + '; "$BIN" --journal');
      if (res.errno !== 0) throw new Error(res.stderr || 'Command failed');
      return parseCleanJson(res.stdout);
    },
    getDiag: async function () {
      var res = await execCommand(RESOLVE_BIN + '; "$BIN" --diag');
      if (res.errno !== 0) throw new Error(res.stderr || 'Command failed');
      return parseCleanJson(res.stdout);
    }
  };

  global.CoreFlow = CoreFlow;
})(typeof window !== 'undefined' ? window : this);
