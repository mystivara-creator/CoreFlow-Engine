> **P1 feature-accountability correction (2026-11-09):** Historical v3.0.x entries are release-history records, not proof of current functionality. SurfaceFlinger control, SkiaVK renderer engagement, DEX2OAT tuning, generalized GPU capability unlocking, and Power HAL actuation claims are superseded where not backed by current source. See `docs/architecture/P1_FEATURE_ACCOUNTABILITY_REPORT.md`.

# CFAE System Framework Release History

## v6.3.0 — Unified Physics Engine: Single Causal Control Bus, Persistent Digital Thermal Twin, Lagrange Water-Filling, Electrochemical I²R Coupling & 6-Domain Causal Falsification
- **Law 1 — Single Causal Control Bus (`src/daemon/control_loop.cpp`, `src/v6/synaptic_cortex.cpp`):**
  - Eliminated two-stage feedback lag by evaluating the 9-Brain `SynapticCortex` *before* unified headroom filtering and Rust coupled orchestration, syncing bottleneck arbitration (`sync_orchestrator_bottleneck`) and applying one coherent control decision per tick.
- **Law 2 — Persistent Digital Thermal Twin (`CFTM1`, `include/coreflow/v6/thermal_twin_store.hpp`, `rust/src/thermal_model.rs`):**
  - Persisted identified chassis RC thermal parameters (`R_theta`, `tau`, `ambient`, confidence) across reboots with automatic OTA/kernel invalidation, Bayesian prior seeding (`ThermalModelEstimator::seed_prior`) with tightened covariance and unexcited drift guarding, and `ScreenOff` gap prior carry-over (`twinFlushes` telemetry).
  - Anchored `compute_thermal_equilibrium` to zero-DC-bias battery chassis temperature (`eq_batt_c`) and dampened CPU die bleed in `thermal_velocity_cpm` so steady browsing stays cool and flat (`scale = 1.000`) without PCB-offset phantom drift.
- **Law 3 — Marginal FPS-per-Watt Lagrange Water-Filling (`rust/src/orchestrator.rs`, `src/v5/thermal_envelope_actuator.cpp`):**
  - Added coupled CPU/GPU thermal-power water-filling in the Rust Orchestrator (`gpuHeadroomScale`, `waterfillPowerTransferPct`) driven by real-time bottleneck detection and calibrated silicon EDP exponent, wired directly into `ThermalEnvelopeActuator` GPU ceiling modulation.
- **Law 4 — Electrochemical–Thermodynamic Coupling (`src/kernel/hardware_longevity.cpp`, `src/daemon/control_loop.cpp`):**
  - Added real-time PMIC fuel-gauge internal resistance (`R_int`) reading (`/sys/class/qcom-battery/resistance` & `battery/resistance`) and 5-second discharging current EWMA to compute instantaneous cell Joule heating ($P_{\text{Joule}} = I^2 R_{\text{int}}$, `cellJouleLossMw`) and UVLO margin capping (`electrochemicalScaleCap`).
- **Law 5 — Complete 6-Domain Causal Falsification (`CFEM3`, `src/v6/causal_verifier.cpp`, `src/v5/storage_memory_actuator.cpp`):**
  - Extended `CFEM3` persistence and telemetry with explicit `bypassReason` diagnostics per causal domain, gated `StorageMemoryActuator` active flag strictly on genuine memory/I/O pressure, broadened `MemoryBusFloor` draw-call preconditions, added UX regression penalties to `ThermalUclampCap`, and raised non-gaming SkiaVK GPU-only jank corroboration thresholds.
- **Companion App & WebUI Unified Physics Telemetry + HyperOS Midnight Slate MIUIX Glass (`android/`, `webui/`):**
  - Exposed `twinFlushes`, `gpuHeadroomScale`, `waterfillPowerTransferPct`, `cellJouleLossMw`, `electrochemicalScaleCap`, and `causalVerification.domains.*.bypassReason` across Android Companion (`LiveFeedTab`, `ControlHubTab`, `CoreFlowDialogueEngine`) and WebUI (`App.tsx`, `autonomousEngine.ts`).
  - Restyled the Android Companion App to **HyperOS Midnight Slate + MIUIX Ice-Blue** (`ThemeController` MIUIX Ice-Blue accent `#4DA3FF`, Midnight Slate surfaces `#0B0E14` / `#141923`, MIUIX tinted squircle icon badges, clean stroke-free `22.dp` cards, classic green active switches) and upgraded the AGSL **Optical Liquid Glass & Frosted Glass** pipeline (refined Snell bevel lensing, dual-frequency satin frosted micro-grain, higher optical backdrop vibrancy, deeper progressive boundary blur, and cool Ice-Blue caustic rim speculars) (`versionCode = 65200`).

## v6.2.5 — ThermalModel Collinearity Guard, UI-Blur Jank Precision & Qualcomm GKI 6.6 `qcom-battery` / `bus_dcvs` Discovery
- **ThermalModel Physical Collinearity Guard (`rust/src/thermal_model.rs`):**
  - Tightened mobile chassis thermal resistance plausibility to `1.0..=14.0 °C/W` and rejected simultaneous cold-ambient (`< 16.0 °C`) + high-`R_theta` (`> 10.5 °C/W`) collinearity drift under calm narrow-power excitation, keeping `ambientCelsius` and `rThetaCPerW` strictly physical while preserving genuine Peltier cooler and winter outdoor adaptation.
- **UI-Blur Zero-Starvation `FrameJankRescue` Precision (`src/daemon/control_loop.cpp`):**
  - Refined `is_jank_corroborated()` so compositor UI blur (`15–28%` GPU load with `< 0.1 ms` CPU runqueue delay and light CPU load) no longer triggers unnecessary `FrameJankRescue` episodes during static or transitioning UI screens while keeping real GPU/CPU-bound scroll and 3D gaming jank fully protected.
- **Qualcomm SM6475 / GKI 6.6 Power, Honest Bypass Classification & Memory Bus Discovery (`HardwareLongevityManager` & `HardwareProbe`):**
  - Added read-back-verified discovery and `BaselineStore`/SELinux allowlisting of `/sys/class/qcom-battery/input_suspend`, `/sys/class/qcom-battery/typec_mode` (USB-C CC physical plug detection eliminating `Discharging` ping-pong on PM7250b VBUS-cut PMICs while releasing immediately on unplug), and `/sys/class/qcom-battery/restrict_chg` + `restrict_cur` (enabling Smart Charging 2.0 thermal taper, Night Trickle, and Brain 7 Gentle Charge when `constant_charge_current_max` is absent).
  - Added honest **Bypass Mode Classification** (`power_path` vs `charge_pause` vs `unsupported`) and a fail-closed **Creator-Verified Hardware Gate** restricting Bypass Charging / Charge Pause controls in both `coreflowd` and all Companion/WebUI toggles strictly to creator-tested hardware (`PARROTPRO` / `SM6475`) with a transparent bilingual explanation on unverified devices.
  - Added real **Battery Chemistry & Authenticity Detection** (`/sys/class/power_supply/battery/technology`, `/sys/class/qcom-battery/authentic`, `battery_type`/`model_name`, plus Non-Root `dumpsys battery` parity): tightens Smart Charging 2.0 thermal taper (`-2.0°C`) and current cap (`<= 1500 mA`) on non-OEM/replacement cells (`authentic=0`) and `-0.5°C` on soft-pouch `Li-poly` cells, displaying verified chemistry & OEM/aftermarket status in Brain 7 Battery Cell Health without fabricating unknown labels.
  - Added runtime discovery of `/sys/devices/system/cpu/bus_dcvs/{DDR,LLCC,L3}` memory bus `min_freq` nodes (with `available_frequencies` inheritance, thermal/volt/debug voter exclusion, and path deduplication) so coupled memory-bus orchestration activates safely on modern Qualcomm GKI 6.6 SoCs.
- **Active Calibration Overlay, Thermal Envelope Cap & HyperOS Overlay Precision (`control_loop.cpp`, `thermal_envelope_actuator.cpp`, `system_observation_learner.cpp`, `context_engine.cpp`):**
  - Converted 1–2 day System Observation into a **non-blocking Active Calibration & Self-Correction Overlay**: CoreFlow now activates its full autonomous control, Smart Charging 2.0, Charge Ceiling, and TamperGuard immediately after `BOOT_SETTLE` while continuously observing live outcomes to calibrate and self-correct (`ThermalModel`, `EdpKneeCalibrator`, `AppDNA`, `CFEM3`).
  - Clamped CPU `hispeed_freq` to never exceed the OEM factory baseline during `THERMAL_GUARD`, `ScreenOff`, or warm non-gaming scaling (preventing Big-cluster `walt/hispeed_freq` from stepping above factory `1190000 kHz` during thermal throttling).
  - Fixed fresh-relearn state cleanup on version upgrade / kernel change / ROM update / `--learning-restart` to clear the real persisted `.map` files (`app_dna.map`, `silicon_edp.map`, `device_effectiveness.map`, plus `oem_collab.map` on kernel/ROM change) and reset `SystemObservationLearner` self-evaluation counters and drift flags cleanly from `0%`.
  - Extended read-only `probe_battery_telemetry()` to detect Qualcomm `restrict_chg`/`restrict_cur` so `atlas.powerControl.stepChargingSupported` accurately reports `true` on PM7250b hardware.
  - Filtered `com.xiaomi.aiservice` and `com.miui.voiceassist`, demoted `RenderThread`-bearing system overlays below real visible apps, and suppressed spurious `LAUNCH_BURST` spikes on background system overlays (`versionCode = 65100`).

## v6.2.4 — 9-Brain SynapticCortex, Sovereign Multi-Domain Tuning, Brain 7 Degraded-Cell Guardian, Non-Root Shizuku/AxManager & Nothing Monochrome UI
- **9-Brain `SynapticCortex` Cognitive Architecture (`CFEM3` + Bayesian Context + Cross-Brain Vetoes):**
  - Replaced scattered heuristic gating with a unified **Central Cortex (Brain 0) + 8 Specialized Ganglia** (Context, Thermal, Graphics/GPU, Scheduler, Memory/ZRAM, Storage I/O, Power/Battery, and Tamper/Integrity) sharing an excitatory/inhibitory consensus bus and strict cross-brain veto algebra (`kThermalGuard`, `kThermalEmergency`, `kUnplugged`, `kScreenOff`, `kCellDegraded`, etc.).
  - Deeply integrated the 24–48 h `SystemObservationLearner` and **App DNA v3 (`CFDNA3`)** (learned `naturalFpsCap`, positive heating `thermalSensitivityCpm`, and transition launch counts) directly into cortex consensus and actuators, alongside **Causal Verification v3 (`CFEM3`)** with `LaunchBurst` confounder guarding.
- **Sovereign Multi-Domain Kernel Tuning & Active TamperGuard:**
  - Expanded coupled physics tuning across CPU governors/schedutil/WALT, GPU devfreq, VM/ZRAM swappiness & compression, UFS/block storage queues, and network congestion control (automatic **TCP BBR** when supported by the kernel) while strictly preserving OEM baseline capture and 100% reversible rollback.
  - Upgraded **TamperGuard** to actively guard managed kernel paths (`guardedNodes` / `guardedPaths`) against external drift and tampering, exposing live guard status and recovery actions in both WebUI and Android Companion.
- **Brain 7 — Battery Health & Degraded-Cell Guardian (`VoltageSagGuard`):**
  - Probes real `/sys/class/power_supply/battery/` telemetry (`charge_full / charge_full_design` SoH %, `cycle_count`, kernel `health`), estimates online dynamic internal resistance (`R_int = |dV| / |dI|`), and detects real-time UVLO voltage sag (`< 3550 mV` at `>= 20%` SOC), discharging SOC cliffs, and vertical plug-in SOC rebounds.
  - When `degradedCellShield` activates (`degraded` / `critical`), Brain 7 + Brain 0 veto `performance` governors and speculative boosts, cap peak current headroom (`0.70x` sag / `0.78x` degraded), enforce gentle `<= 1.2 A` charging (`cell_shield_gentle`), apply a protective automatic `80%` ceiling (`cell_shield_80`) when no user cap is set, raise the bypass SOC floor to `30%/35%`, and display an honest physical battery replacement safety warning across WebUI, Companion App, and high-priority notifications.
- **Unified Non-Root Mode via Shizuku & AxManager 3.0+ (`UID 2000`):**
  - Added `ShizukuBridge` (`dev.rikka.shizuku:api:13.1.5` + `provider:13.1.5`, AIDL `ICoreFlowShellService` + `CoreFlowShellUserService`) with verified `UID 2000` validation and asynchronous 8-second timeout isolation.
  - Added `NonRootAutonomousEngine`: honest `UID 2000` live telemetry, full Brain 7 degraded-cell detection parity (`dumpsys battery` / `BatteryManager`), baseline-captured reversible Android 13+ `cmd game mode` adaptation (automatically locking to `battery` mode when `degradedCellShield` is active), per-app ART `speed-profile` compilation, standby bucket hygiene, and automatic AxManager `UID 2000` WebUI fallback (`coreflow-api.js`).
- **Real-Device Field Hardening (PARROTPRO / HyperOS):**
  - Filtered MIUI/HyperOS search & speech overlays (`com.android.quicksearchbox`, `com.miui.securityadd.home`, `com.xiaomi.mibrain.speech`) and added a 6-second per-package `LaunchBurst` anti-flap cooldown to eliminate rapid overlay focus ping-pong spikes and inflated launch counts.
  - Added a **Zero-Starvation UI Guard** in `FramePacingSensor` and tightened `is_jank_corroborated` so static-UI tap decay and non-starved transitions (`gpuBusy < 10%`, `runqueueDelay < 1 ms`) never emit false `FrameJankRescue` events or saturate `AppDNA` `uclampBias` at `1.18`.
- **Nothing Phone Monochrome Industrial Design, Smart Charging 2.0 & Packaging Polish:**
  - Restyled both the Android Companion App and WebUI in a clean matte monochrome industrial aesthetic (flat stroke-free cards, crisp contrast, green active switches, monochrome hardware glyphs) with bilingual Indonesian/English support.
  - Added **Smart Charging 2.0** (`chargingHeatRateCpm` adaptive thermal taper + independent `night_trickle_charge` 23:00–06:00 window), extracted `ControlLoopOrchestrator` (Stage 5 modularization), cleaned up the module display name (`CoreFlow Engine`), and modernized `customize.sh` (`versionCode = 65000`).

## v6.2.3 — Multi-SoC Fairness (Exynos / Tensor / MediaTek / Mali), Closed-Loop Self-Evaluation & Daemon Modularization
- **Multi-SoC Fairness Across Chipset Vendors:**
  - **Unified CPU `rate_limit_us` (`schedutil` / `sched_pixel`):** `HardwareProbe` and `ThermalEnvelopeActuator` now probe and adaptively tune unified `rate_limit_us` on Google Tensor (`sched_pixel`), Samsung Exynos, and generic GKI `schedutil` governors when split `up_rate_limit_us` is absent.
  - **Non-Qualcomm GPU Floor Parity (`min_freq` / `gpu_min_clock`):** Mali, Immortalis, Xclipse, PowerVR, and MediaTek devfreq GPUs now receive a gentle `30–45%` OPP floor during cool heavy 3D Gaming with immediate OEM rollback whenever warm, idle, or under `thermalGuard`.
  - **Multi-SoC Memory Bus Discovery:** Extended devfreq memory bus probing beyond Qualcomm (`ddr`/`llcc`/`bwmon`/`bus_dcvs`) to Samsung Exynos & Google Tensor (`devfreq_mif`, `devfreq_int`, `devfreq_dsu`, `devfreq_bci`) and MediaTek (`dvfsrc`, `emi`).
- **Closed-Loop Self-Evaluation Drift Damping & Fast Recovery:** Continuous self-evaluation (`SystemObservationLearner`) now separates `memoryDriftDetected` vs `thermalDriftDetected`, applies severity-aware thermal ceiling damping (`0.90–0.93`) on thermal drift, pauses `PredictivePreload` on memory drift, re-audits every **15 minutes** during active drift for automatic recovery, logs `SelfEvalDrift`/`SelfEvalRecovered` in `DecisionJournal`, and uses hardened POSIX `O_NOFOLLOW`/`0600`/`fsync`/`renameat` persistence with clean-shutdown flushing and NTP backward wall-clock jump protection.
- **Daemon Architecture Hardening & Modularization (Stages 1–4):**
  - Split `src/daemon/main.cpp` (4,225 → ~2,300 lines, −45%) into four acyclic, single-responsibility modules with zero behavior change (`telemetry_samplers`, `daemon_process`, `status_serializer`, `cli_commands`; `versionCode = 64900`, 26/26 CTests passing).
  - Unified the active actuator pipeline (`apply_active_actuators`) across both the 1 s control loop and the 200 ms fast foreground-switch path while eliminating duplicate battery sysfs reads.
  - Added self-healing thermal zone cache invalidation (`ThermalMonitor::invalidate_discovery_cache`) to the Sensor Watchdog after 10 stale ticks (rate-limited 1x/60 s), fixed `SIGUSR1` `--resolve-tamper ALL` to clear all node quarantines (`CentralMutationCoordinator::clear_all_quarantines`), and skipped redundant `.debug` `am broadcast` forks when the debug companion package is not installed.

## v6.2.2 — 1-2 Day System Observation Sanctuary, Continuous Self-Evaluation & Umbrella ZRAM/Jank Hardening
- **Multi-Day System Observation & Continuous Self-Evaluation (`SystemObservationLearner`, `CFSL1`):**
  - Automatically enters a zero-mutation 24–48 hour observation sanctuary on fresh install, version upgrade, kernel change, or ROM change so the daemon calibrates Thermal Model, Silicon EDP knee, OEM baselines, memory/ZRAM patterns, and App DNA before actively mutating sysfs/cgroup nodes.
  - Deep-sleep safe (`CLOCK_MONOTONIC` timers, zero wakelocks) with reduced awake polling cadence during observation (`2000ms` telemetry, `1000ms` foreground).
  - Runs autonomous 6-hour self-evaluation cycles after activation (`healthScore`, `driftDetected`, summary) and supports `--learning-skip` / `--learning-restart` via CLI (`SIGHUP`).
- **WebUI & Android Companion Step-by-Step Learning Trail:** Added `SystemLearningCard` in both WebUI (`webui/components/SystemLearningCard.tsx`) and Android Companion (`SystemLearningCard.kt`) showing live 6-step progress, plain-language explanations for each step, and post-graduation self-evaluation status (`versionCode = 64800`).
- **Umbrella Kernel / ZRAM Swappiness & Jank Corroboration Fixes:**
  - `HardwareProbe` now snapshots OEM `baseline_swappiness` (`1..200`); `StorageMemoryActuator` anchors ZRAM swappiness to OEM baseline and prioritizes dominant file-refault storms over `pswpin` when ZRAM still has free headroom (`swap_used < 75%`).
  - Tightened `is_jank_corroborated` schedstat thresholds (`runqueue_delay_ms >= 2.0`, `starvation_pressure >= 0.15`) and suppressed uncorroborated `p99` metrics alongside `jank_ratio` to prevent false `FrameJankRescue` boosts on idle/static screens.

## v6.2.1 — Umbrella Kernel Detection & Mystivara Capability Contract v1
- **Native Umbrella Kernel Detection (`HardwareProbe`):** Added fail-closed read-only runtime detection of **Umbrella Kernel** (`mystivara-creator/Umbrella-Project`):
  - **Primary (`sysfs`):** Reads `/sys/kernel/umbrella/version` (`0444`) and `/sys/kernel/umbrella/capabilities` (`0444`) to parse the full v1 capability contract (`schema_version`, `kernel_provider`, `kmi_safe`, `uclamp_task`, `uclamp_task_group`, `schedstats`, `psi`, `lru_gen`, `tcp_bbr`, `ufs_hcd`, `zram_writeback`, plus explicit fail-closed GKI flags `bypass_charging_gki`, `frame_p99_native_gki`, and `memory_bus_devfreq_gki`).
  - **Fallback (`proc_version`):** Detects Umbrella kernel release/banner identity (`-Umbrella-Mystivara`, `Umbrella@Mystivara`) from `/proc/sys/kernel/osrelease` and `/proc/version` while keeping capability flags fail-closed (`false`) when sysfs nodes are absent.
- **Full-Stack Telemetry & UI Parity:** Exposed `umbrellaKernel` across `--status` (`hardware.umbrellaKernel`), `--atlas`, `--capabilities` (with `umbrellaKernelDetected`), and `--diag`; added `[UMBRELLA]` installer reporting in `customize.sh`, Hardware Atlas Umbrella Kernel synergy card in WebUI (`module/webroot`), and `UmbrellaKernelInfo` parsing + self-audit summary support in the Android Companion app (`versionCode = 64700`).

## v6.2.0 — iOS 26/27 Liquid Glass Polish, Floating Apps Search Orb, Refractive Droplet & Performance Pass
- **iOS 26/27 Settings Design System & Semantic Palette (Companion App, Miuix Foundation Preserved):** Unified all screens (`HomeTab`, `ControlHubTab`, `LiveFeedTab`, `AppsTab`, `SystemTab`, `AboutScreen`, `CoreFlowStudioScreen`, `CoreFlowOnboardingScreen`, `GraphicsApiStudioCard`, `IosHeadroomChart`) around crisp OLED/Alabaster surfaces accented with Apple `IosPalette` semantics (`Blue`/`Green`/`Indigo`/`Orange`/`Red`/`Teal`/`Purple`/`Pink`) and 30.dp Apple Settings squircle icon badges (`IosIconBadge`).
- **Dynamic 3D Liquid Glass Shaders, Sliding Droplet Optics & Keyboard-Docked Search:** Upgraded `HYPEROS_LIQUID_GLASS_AGSL` and `LIQUID_GLASS_SWITCH_AGSL` v3 with velocity-reactive upper meniscus/caustic slide reflections and wider convex dome optics; composited the `dockCompositeLayer` refractive sliding droplet over foreground tab icons/labels; removed the inline search bar from `AppsTab` in favor of a detached 58.dp Liquid Glass Search Orb next to the dock (visible exclusively on the Apps tab) that morphs smoothly above the IME keyboard (`IosLiquidGlassKeyboardSearchBar`).
- **Authentic iOS Navigation, Launch & Interactive Telemetry (`IosNavigationKit.kt`, `IosHeadroomChart.kt`):** Added `UINavigationController` parallax push/pop transitions (`CubicBezierEasing(0.32, 0.72, 0, 1)`), interactive left-edge swipe-back gesture (`IosInteractiveBackContainer`), Apple Launch Screen with sapphire studio halo + zero-recomp 12-spoke `IosActivityIndicator`, `OBWelcomeController` onboarding, and Monotone Cubic Bezier `IosHeadroomChart` with touch-scrub crosshair.
- **Runtime, Compose & Daemon Polling Optimizations:** Eliminated shader/beacon frame recompositions via draw-phase `State<Float>` reads and `drawWithCache`, added `pagerProgressProvider` lambda and `repeatOnLifecycle(STARTED)` polling, bounded `AppCatalog` icons in `LruCache(192)` with precomputed lowercase search keys, and added zero-fork `/dev/.coreflow/status.json` read + JSON memoization in `CoreFlowManager`.
- **Version Parity & Dead-Code Audit:** Synchronized `6.2.0` (`versionCode = 64600`) across Android Companion, C++23 daemon, Rust core, Magisk/KernelSU module, WebUI, and automated test suites, hardened `CoreFlowUpdateChecker` post-Rebuild epoch comparison, and verified clean compilation without unused code/imports.

## v6.1.5 — Graphics API Studio, Universal App DNA & Adaptive Daemon Intelligence
- **CoreFlow Graphics API Engine & Studio (Daemon + Companion App):** Added zero-subprocess `GraphicsApiProbe` (GPU vendor/model, Vulkan HAL, ANGLE readiness, custom Turnip/Adreno module detection, runtime `debug.hwui.renderer` & `debug.renderengine.backend`), streaming `/proc/<pid>/maps` Vulkan ICD vs Zygote loader classification (`Vulkan` / `ANGLE (Vulkan)` / `SkiaVK` / `OpenGL ES`), extended GPU/Vulkan worker thread boost (`VkThread`, `vkQueue*`, `angle_worker`, `skia_vk`, `kgsl_worker`), safe runtime `GraphicsApiController` with OEM baseline capture/restore, readback verification, shader cache hygiene (skipping SystemUI & Companion), Per-App Graphics Driver selector in `AppsTab`, and an LTPO/Power-Save-aware **AGSL `RuntimeShader`** Graphics API Studio card in Settings.
- **4-Layer Universal App DNA Protection (OEM-Agnostic):** Added a 15-sample probation gate (`AppDnaStore::kMinSamplesForCommit`) so transient popups/pickers never pollute `app_dna.map`, Probation-First Tiered LRU eviction protecting primary user apps, dual-mode Android 12–17 Binary XML (`ABX\0`) + Plain XML active IME auto-discovery (`default_input_method`), OEM-agnostic structural filtering, and automatic startup pruning with zero-wear persistence.
- **Autonomous Daemon Intelligence & Self-Management:** Added **Multi-Sensor Adaptive Jank Fusion** (eliminating LTPO static-screen false `FrameJankRescue` boosts while keeping 3D Gaming exempt), **Time-Bucketed + ≥5s Dwell-Gated `AppPreloader` (`CFM2`)** (Night/Morning/Afternoon/Evening habits with global fallback), **Adaptive Awake Cadence (`1.0 Hz ↔ 0.33 Hz`)** with `< 5 ms` epoll touch snap-back, and a **Runtime Sensor Watchdog** exposed via `daemonIntelligence` in `status.json`.
- **QC Hardening:** Guarded `MainActivity` theme crossfade bitmap capture on `RESUMED` lifecycle + Reduced Motion, cleared transient `debug.hwui.renderer` in `uninstall.sh`, and consolidated `GraphicsShaderEffects.kt` into `GraphicsApiStudioCard.kt`.

## v6.1.4 — iOS-Style Zero-Refresh Theme Transition & Faster Android 17 / HyperOS 4 OEM Co-op
- **iOS-Style Smooth Dark/Light Theme Crossfade (Companion App):** Added in-place `uiMode` configuration handling (`android:configChanges`) and a `360 ms` GPU-accelerated snapshot crossfade (`CubicBezierEasing`) in `MainActivity` with synchronized status/navigation bar contrast — switching Dark ↔ Light mode from HyperOS Control Center or Settings is now silky smooth with zero Activity refresh, zero scroll reset, and zero splash replay.
- **Faster Slow-Cadence OEM Auto-Yield (`SemanticKnobEngine`):** Tightened cumulative slow-cadence OEM rewrite detection from `6` → `4` rewrites so HyperOS 4 / Android 17 `perfd` WALT writes (`sched_min_task_util_for_boost` / `colocation`) hand over cleanly to `OemCollaborationMap` with minimal reclaim noise while keeping the fast `3x/5s` Sovereign Tamper Guard intact.

## v6.1.3 — LTPO Demand-Gated Jank Guard, Hysteretic Stutter Confirmation & HyperOS Updater Polish
- **Demand-Gated LTPO / Slow-Scroll Jank Guard:** Upgraded `FramePacingSensor::sample()` so content-driven / variable-refresh FPS dips during light render load (`< 22%` render load and `< 2 ms` runqueue delay) remain neutral instead of triggering false `FrameJankRescue` boosts or inflating `AppDnaStore` `uclampBias` to `1.18`.
- **Hysteretic Stutter Confirmation & Fail-Closed `SafetyHold` (from `Autonomous-Engine`):** Adopted 2-tick consecutive stutter confirmation (`kStutterEnterTicks = 2`) before emitting `FrameJankRescue` journal episodes, and hardened `marker_exists()` so unexpected `lstat` errors other than `ENOENT`/`ENOTDIR` fail closed into a safety hold.
- **IME Keyboard Hygiene & Automatic Legacy `AppDNA` Pruning:** Filtered IME keyboards (Gboard, SwiftKey, etc.) and transient system utilities from `AppDNA` / `AppPreloader` learning, and added `AppDnaStore::prune_if()` on daemon startup to automatically purge legacy background/launcher/IME entries from `app_dna.map` with zero manual user cleanup.
- **Companion App UX Polish (`v6.1.3`):** Includes the native Xiaomi / HyperOS System Updater modal with formatted scrollable & expandable Markdown changelog and removes 3D card tilt wobble during scrolling across all tabs.

## v6.1.2 — Android 15 Foreground Resolver, Dynamic Multi-CRTC p99 & Zero-Wear Hardening
- **Canonical AOSP `top-app` + Android 15 Leaf Resolution:** Fixed `HardwareProbe` to prefer canonical `top-app/cgroup.procs` over the generic process-count heuristic (preventing `background` cgroup hijacking), added a bounded Android 15 `uid_*/pid_*/cgroup.procs` leaf scan, and upgraded the `/proc` fallback with an `O(1)` sticky PID cache + 1000 ms throttle and expanded HyperOS/Android background service hygiene for clean `AppDNA` learning.
- **Zero-Wear RAM Telemetry & Adaptive Screen-Off Sleep:** Relocated live `status.json` snapshots to RAM `tmpfs` (`/dev/.coreflow/status.json` with automatic `/data/adb/coreflow` fallback) to eliminate continuous UFS/F2FS flash wear, and upgraded the epoll scheduler to disarm the 200 ms foreground timer and slow the thermal loop to `10s` cool / `4s` charging-or-warm during `SCREEN_OFF` (cutting idle wakeups by ~98% with `< 50 ms` instant wake-up).
- **1 Hz Hot-Path Efficiency & Broader Hardware Support:** Eliminated duplicate battery sysfs reads, vector audit-trail copies (`BaselineStore::modified_node_count()`), redundant `/proc/uptime` reads after Boot-Calm completion, and unnecessary Screen-Off GPU/cluster/neural polling; extended live thermal topology rediscovery to 1 hour; expanded Bypass Charging discovery to sibling `power_supply/{usb,main,dc}/input_suspend` and `battery_input_suspend`; and added Qualcomm GKI 6.6 `bwmon`/`bus_dcvs` memory bus devfreq patterns.
- **Dynamic Multi-CRTC `measured_fps` Selection:** Upgraded `FramePacingSensor` to scan sibling Qualcomm `sde-crtc-*` nodes and dynamically pick the active non-zero CRTC instead of stopping at an idle secondary CRTC (`0.0 fps`), keeping `p99` deadline control active under load.
- **WebUI & Companion Parity:** Synced the KernelSU/Magisk WebUI with Phase 1–3 physics telemetry (`RC Budget`, `EDP Knee`, `Causal`), and made `CFEM2` domain chips in Companion App tappable to inspect live score, sample count, and confidence.
- **One-Step Release Automation:** Bundled `update.json` directly inside `release.yml` so every future release ships Module ZIP, Companion APK, `SHA256SUMS.txt`, and `update.json` atomically.

## v6.1.1 — Physics-Driven Thermal/EDP Control, Causal Verification & Companion Sync
- **Closed-Loop RC Thermal Model & Power Budget (`P_budget`):** Online RLS chassis thermal resistance (`R_θ`), time constant (`τ`), and sustainable power estimation with dual-layer 1°C integer battery quantization fusion (`ChassisTempFuser`) — automatically adapts headroom to ambient temperature and external coolers.
- **Per-Frame `p99` Deadline Control & Online Silicon EDP Knee (`CFEDP2`):** Zero-heap 64-entry `p99` frame deadline controller with static-screen/LTPO idle protection, coupled with steady-state CPU+GPU silicon EDP knee calibration, bounded rolling bin EWMA, and boot-time self-healing (`CFEDP2` auto-upgrade).
- **Online Causal Verification (`CFEM2`):** Natural-experiment verification across 6 actuator domains with automatic rollback and bypass of ineffective OEM knobs, high-SNR load preconditions, `VerifiedEffective` hysteresis, and `CFEM2` auto-upgrade.
- **Accuracy & OEM Co-op Polish:** Eliminated false-positive `GAMING` ("3D Auto") detection on non-game UI/media apps, added live 90/120/144Hz panel refresh rate detection (`p120`/`Hz` DRM parsing + Tier-A `measured_fps` auto-snap), and added slow-cadence OEM daemon auto-yield (`perfd`/`joyose` WALT contention).
- **Companion App Sync (`v6.1.1`):** Added live RC Thermal Model, Silicon EDP Knee, `p99`/runqueue telemetry, and 6-domain `CFEM2` causal status cards in Home, Live AI Feed, and Dialogue Console.

## v6.1.0-R — Unified 100% Zero-Profile Autonomous Engine
- **100% Zero-Profile Autonomy:** Eliminated all manual global profiles (`Balanced / Smoothness / Gaming / Battery`) and legacy manual per-app override buckets across C++23 daemon, Rust core, Companion App, Quick Settings Tile, Floating HUD, and MD3 WebUI. Legacy config keys parse cleanly without error while `excluded_apps` (Stock OEM) is 100% preserved.
- **Physics-Driven Real-Time Adaptation:** Refresh-rate-adaptive `OverScroller` fling hold (`60Hz: 750ms`, `90Hz: 850ms`, `120Hz+: 950ms`, `Low-Battery Eco: 500ms`), tightened automatic frame-drop Jank Rescue (`>= 3%`), automatic 2-tick 3D game-engine thread detection, **Multi-Cgroup EAS Thermal-Power Pacing** (`top-app`, `foreground`, `system-background`, `background` `cpu.uclamp.max` ceilings with instant launch/jank lift + EWMA slow-thermal velocity), and automatic **Low-Battery Eco (`<= 20%` discharging, ~15% trim while keeping scrolling smooth)**.
- **Live App DNA & Regime Telemetry:** Exposed `autonomousRegime`, `lowBatteryEco`, and `appDnaEntries` in `--status`; replaced Home 2×2 profile grid with **Live Autonomous Engine Card** and Apps 5-bucket chips with live **App DNA** badges + single **Exclude (Stock OEM)** switch.
- **Retrained 12-Intent ONNX NLU (`cfae_nlu_intent.onnx`):** Honest Zero-Profile explanations for gaming/battery/smoothness queries plus natural-language `RESYNC`, `Pause (A/B Compare)`, and `Resume Autonomous` commands.

## v6.0.0-R — Sovereign Rebuild (CFAE System Framework)
- **Sovereign Tamper Guard:** 0444 lock on leased root nodes, Reclaim-First with 3x/5s circuit breaker, OEM daemon escalation, `CoreFlowTamperReceiver` (RESYNC/ENFORCE/REPORT/WHY), pre-install hard-block of competing tuners.
- **Coupled Multi-Domain Orchestration:** Rust `SymbioticPlan` coupling, safe devfreq discovery, OPP/max_freq-capped memory bus.
- **Zero-Wear Context Learning:** `CFDNA2` store with cost-to-gain metrics, flushed only on long SCREEN_OFF or clean shutdown; `CFDNA1` backward compatible.
- **Sovereign Dialogue Console:** deterministic ID/EN `CoreFlowDialogueEngine`, `CFAE TELEMETRY LINK` in app and WebUI.
- **Hardening:** crash-safe 0444 recovery via CFJ4, `O_NOFOLLOW` on App DNA temp writes, scoped `setattr` sepolicy.

## v6.2.0 — Closed-Loop Intelligence & Cross-SoC Architecture

> **Closed-Loop Milestone (`v6.2.0`, `versionCode=62000`)**: Evolves CoreFlow from open-loop heuristics into a true closed-loop, self-calibrating Android system engine — trimming power automatically when frames are locked, rescuing micro-stutters on demand, remembering per-app behavioral DNA & Markov launch patterns across reboots, balancing fast die bursts against slow chassis/charging heat, and adding a 1-tap **Device Health Self-Audit**.

### Closed-Loop Performance & Behavioral Learning (`coreflowd v6.2.0`)
- **Zero-Fork Display Frame Pacing Sensor (`FramePacingSensor` + `AndroidFrameEventBridge`)**: Reads live kernel presentation cadence across Qualcomm SDE (`sde-crtc-*/measured_fps`), Xiaomi `mi_display`, MediaTek `fpsgo`, and Exynos/Pixel panel nodes with natural cadence anchoring (`30/60/90/120 Hz`) and static-screen protection (`< 12 FPS` neutral) so static reading never triggers false boosts.
- **Closed-Loop Rust UClamp Feedback (`compute_uclamp_target`)**: Automatically trims UClamp floors (`0.84x–0.88x`) when frame delivery is rock-solid (`jank < 1.5%`) to save battery & heat, and smoothly rescues frames (`+18%`, capped at `75%` silicon capacity) when real jank spikes (`>= 5%`).
- **Role-Tiered Asymmetric Per-TID UClamp**: Separates Tier-1 primary UI/Render/Game threads (`100%` target floor) from Tier-2 pipeline workers (`hwuiTask`, `MediaCodec`, `AudioTrack`, `CrRendererMain`, GPU workers at `65%` floor) for silky smoothness without waking unnecessary big cores.
- **Persistent Cross-Reboot Markov Preloader & Per-App Behavioral DNA (`AppDnaStore`)**: Persists both Rust Markov launch transitions (`CFM1` -> `/data/adb/coreflow/preloader.state`) and per-app EWMA optimal UClamp bias (`CFDNA1` -> `/data/adb/coreflow/app_dna.map`, bounded 64-entry LRU) atomically on `ScreenOff` (max once per 10 min) and clean shutdown.
- **Dual-Timescale Thermal Equilibrium (`compute_thermal_equilibrium`)**: Separates brief CPU die launch-burst spikes on a cool chassis (`< 38.5°C`) from slow battery/skin heat equilibrium (`>= 40°C`), with automatic charging-aware damping (`charging_damped`) that unlocks when CFJ4 Bypass Charging is active.
- **Cross-SoC Semantic Discovery**: Added MediaTek GED (`ged_boost_enable`, `boost_gpu_enable`, `boost_extra`, `gpu_boost_level`) & FPSGO (`boost_affinity`, `fpsgo_enable`) semantic knobs plus `/sys/class/panel` refresh-rate probing for Samsung Exynos / OnePlus / Oppo panels.

### Companion App v6.2.0 & WebUI Parity
- **1-Tap Device Health Self-Audit (`SystemTab`)**: Verifies daemon PID, Per-TID UClamp, live Hz / Frame Pacing, zero SELinux AVC denials (`dmesg`), CFJ4 Release-on-Calm cleanliness, and OEM Coexistence / App DNA counts with 1-tap shareable summary.
- **Closed-Loop Intelligence Telemetry (`ControlHubTab` & WebUI)**: Live Frame Pacing FPS & Jank %, learned App DNA count & active bias multiplier, Dual-Timescale Thermal status, plus full WebUI parity for Semantic Co-Pilot knob chips and Persistent OEM Yield paths.

## v6.1.0 — Autonomous Co-Pilot & HyperOS 4 Companion Overhaul

- **Dynamic Semantic Knob Discovery (`SemanticKnobEngine`)**: Autonomously scans safe WALT/Adreno/UFS/VM kernel knobs, applies instant LaunchBurst/Gaming reflexes, and restores every node cleanly to OEM baseline on calm (`Release-on-Calm`), while explicitly denylisting Qualcomm refcounted `sched_boost` and respecting OEM-disabled `rtg_boost_freq == 0`.
- **Persistent OEM-Collaboration Map (`OemCollaborationMap`)**: Escalating cooldown (`30s -> 2m -> 10m -> permanent yield`) persisted across reboots and auto-reset on kernel/ROM OTA changes.
- **HyperOS 4 Companion App Polish**: New obsidian silicon Tux adaptive icon, native Miuix `PullToRefresh`, playful `PressFeedbackType.Tilt` 3D cards (decoupled from refresh), Floating Frosted-Glass Pill Bar, dedicated `AboutScreen`, and dark-mode luminance fix.

## v6.0.0 — CoreFlow v6 NextGen (Atlas, Live AI Feed, Control Hub, Bypass Charging & Real FPS Game HUD)

> **Next-Generation Milestone (`v6.0.0`, `versionCode=60000`)**: Combines CoreFlow's lean native **C++20 + Rust** 4-pillar daemon (`~600 KB`, `~0.0%` idle battery) with capability-driven kernel discovery (**CoreFlow Atlas**), transparent **Verified Decision Episodes**, **CFJ4-Protected Bypass Charging & Charge Ceiling**, and a redesigned 5-tab **Miuix Compose Companion App** with **Real FPS Game HUD**.

### Engine & Kernel Architecture (`coreflowd v6.0.0`)
- **CoreFlow Atlas (`coreflowd --atlas`)**: Single-pass capability manifest exposing discovered EAS CPU clusters (live MHz, governors, available governors, OPP bounds, capacity), GPU (`KGSL`, `Mali`, `MediaTek GED`, `Xclipse`), storage queues, live **Thermal Zones** (`compute / battery / skin / board`), memory/ZRAM/PSI, and safe power-control nodes.
- **Verified Live Decision Episodes (`coreflowd --episodes`)**: Zero-allocation 32-slot `DecisionJournal` ring buffer recording every boot, mode shift, launch burst, thermal guard, OEM contention yield/recovery, and bypass charging change with read-back outcome (`verified / oem_yield / rolled_back`).
- **CFJ4-Protected Bypass Charging & Charge Ceiling %**: Fail-closed discovery of unambiguous charging control nodes (`input_suspend`, `charging_enabled`, `battery_charging_enabled`) under `/sys/class/power_supply/*` with `[power]` config (`bypass_charging`, `bypass_on_gaming`, `charge_limit_pct` with 3% hysteresis) and 100% clean OEM rollback on stop/uninstall/emergency.
- **Diagnostic Bundle v6 (`coreflow-diag-v6`)**: `coreflowd --diag` and `action.sh [status|atlas|episodes|journal|diag|rollback]` now bundle the full hardware Atlas alongside live status and CFJ4 journal.

### CoreFlow Companion App v6.0.0 (Miuix Compose + `libsu`)
- **5-Tab HyperOS Miuix Architecture (`Home · Control · Live AI · Apps · Settings`)**:
  - **Home**: Aligned uniform-height metric pills, **Live SoC Temp & Headroom Sparkline Canvas**, 4-Pillar readiness strip, uniform 2x2 profile cards, 1-tap **Pause (A/B Compare)**, and quick **Bypass Charging** button (shown only if kernel supports it).
  - **Capability-Driven Control Hub ("Absent, Not Disabled")**: Per-cluster EAS frequency bars, GPU busy % & live color-coded **Thermal Zones**, **Bypass Charging / Auto Bypass in Games / Charge Ceiling (Off · 80% · 85% · 90%)**, RAM/ZRAM/PSI stall gauges, and live Engine Pillar switches.
  - **Live Engine Feed**: Chronological verified decision timeline + live 10s AI thermal prediction & confidence.
  - **Deep Per-App Inspector**: Tap any app to inspect its **Effective State** (`Using Global` vs `Override Active`), auto-bypass status, 5-mode override chips, and 1-tap Reset to Global.
  - **Real FPS Floating Game HUD & Expandable Mini Panel**: Real SurfaceFlinger frame-delta FPS counter (`--` when unavailable, never fabricated) + tap-to-expand Game Panel (`BAL / SMT / GAM / BAT`, 1-tap Pause A/B, 1-tap Bypass Charging).
  - **Dual Quick Settings Tiles**: Both **CoreFlow Mode** and **CoreFlow Bypass** tiles with 1-tap Control Center pinning.
  - **Bilingual UI (English + Bahasa Indonesia)**, live Miuix/Monet theme switcher, **SAF Profile Backup & Share** (`coreflow-profile-v6.json` with SoC provenance check), Creator GitHub profile (`@mystivara-creator`), and AI/Platform Partner credits (`Claude`, `ChatGPT`, `Gemini`, `GitHub`).

### Licensing & Design Contract
- Added [docs/DESIGN.md](docs/DESIGN.md) and original architecture SVG diagrams under `docs/assets/`.
- Adopted the transparent **CoreFlow Community Source-Available License v1.0** (`LICENSE`): free for personal use, auditing, and learning while protecting `@mystivara-creator`'s authorship against unauthorized rebranding or resale.

## v5.1.0 — The Lean 4-Pillar Generation (Major Upgrade from v3.1.0)

> **Direct Upgrade from `v3.1.0` → `v5.1.0`**: This is the first public release of the **v5.x CoreFlow Engine**, consolidating the complete `v5.0.0`–`v5.0.2` 4-pillar architecture overhaul together with all `v5.1.0` cross-SoC, closed-loop render, and WebUI upgrades into one battle-tested release.

### Compatibility & Requirements
- **Android**: Android 13+ (**API 33+**, ARM64 / `arm64-v8a`) — broadened from API 35 with dynamic `dlopen("libandroid.so")` Thermal API compatibility.
- **Root Solutions**: **KernelSU**, **KernelSU-Next**, **APatch**, and **Magisk** (for Magisk users, open the WebUI via **KsuWebUI** or **MMRL**).
- **Upgrade Safety**: Atomic hot-upgrade via `customize.sh` with read-only 4-pillar preflight readiness probe, ELF64 AArch64 verification, conflict advisory, and automatic **CFJ4 Zero-Trace OEM Rollback**.

### Major Architecture Leap (Since v3.1.0)
- **Lean 4-Pillar Native Architecture (`C++20` + `Rust`)**:
  1. **Pillar 1 — Per-TID `SYS_sched_setattr` UClamp**: Boosts only the foreground app's real critical render/game/UI threads (`RenderThread`, `UIThread`, `UnityMain`, `GameThread`, `EmuThread`, `CrRendererMain`, etc.) instead of blasting whole-cluster CPU frequencies. Self-calibrates directly from discovered EAS cluster capacities and display refresh rate.
  2. **Pillar 2 — Dynamic UFS/eMMC Launch Burst & Background QoS**: Delivers instant I/O launch bursts when opening apps (now with **200ms** foreground polling) while protecting foreground smoothness from background I/O contention.
  3. **Pillar 3 — MGLRU Anti-Stutter Memory & Smart Pre-Read**: Automatically enables Linux MGLRU when supported, protects working sets under live RAM/ZRAM/PSI pressure, and pre-warms app libraries/assets safely via `posix_fadvise`.
  4. **Pillar 4 — Rust PID + Online RLS/MLP Thermal Pacing**: Smooth, zero-oscillation thermal envelope control with cached trip points and dynamic thermal headroom scaling before stock OEM throttling clips frame pacing.
- **Zero-Overhead Daemon & HyperOS/Android 15 Foreground Resolver**: Eliminated unnecessary `fsync`/cgroup overhead with deadband write suppression, anti-flap hysteresis, and `RenderThread` + `oom_score_adj` foreground ranking.
- **CFJ4 Transactional Baseline Journal & `--journal`**: Every sysfs mutation is journaled with strict ownership checks; uninstalling or rolling back restores factory OEM values cleanly without overwriting values changed externally by the OEM.
- **Apache-2.0 License**: Transitioned repository license and standardized all source headers to `Apache-2.0`.

### What's New in v5.1.0
- **Closed-Loop Render Load Feedback (`RenderLoadSampler`)**: Measures live `RenderThread` / `GameThread` CPU saturation via `/proc/<pid>/task/<tid>/stat` and feeds `render_pressure` directly into `ThreadSchedulerActuator` so per-TID UClamp scales with actual frame-budget demand.
- **Timed Exponential-Backoff OEM Coexistence**: Replaced permanent node surrender in `StorageMemoryActuator` and `ThermalEnvelopeActuator` with automatic cooldown recovery (`30s → 60s → 120s → 240s → 300s`) plus transparent `actuators.contendedPaths` visibility.
- **Expanded Cross-SoC & Hardware Detection**:
  - **MediaTek GED / `gpufreqv2`** GPU utilization probing (`/sys/kernel/ged/hal/gpu_utilization`, `/sys/module/ged/parameters/gpu_loading`, `/proc/mali/utilization`) plus devfreq matching for `xclipse`, `pvr`/`rgx`, `panfrost`/`panthor`.
  - **GPU-less Game-Engine Auto-Gaming Fallback** for Unity/Unreal/Godot/Emulator threads when GPU sysfs is absent.
  - **OLED / AOD Screen-Off Detection** via DRM DPMS (`/sys/class/drm/*/dpms`), `bl_power`, and `fb*/blank`.
  - **Custom CPU Governors** (`sugov_ext`, `sched_pixel`, `uag`, `scx`, etc.) and unambiguous **Dual-Cell Fast-Charging** primary battery selection.
- **4-Profile Per-App Rules & Faster 200ms Launch Detection**: Added `smoothness_apps` and `battery_apps` alongside `gaming_apps` and `excluded_apps`, with foreground polling cut from `500ms` to `200ms`.
- **Material Design 3 WebUI Control Center & Quick Settings Tile**:
  - **1-Tap Pause / Resume (Instant A/B Compare)** and **Start CoreFlow** recovery button.
  - **Session Impact & 4-Pillar Readiness** card (`uptime`, launch bursts, pre-read MB, avg/peak SoC temp, thermal guard count, CFJ4 journaled nodes).
  - **Installed App Picker** (`cmd package` / `pm list packages -3`) with search and 1-tap `Auto / Gaming / Smooth / Battery / Stock` override chips.
  - **Transparent OEM Coexistence Yield** panel and 1-click **Export Diag** (`coreflowd --diag` / `action.sh diag` privacy-safe diagnostic bundle).
  - Synced Android **Quick Settings Tile** (`CoreFlowManager.kt` / `CoreFlowTileService.kt`) with v5.1.0 JSON schema and 4-profile cycling (`Balanced`, `Smoothness`, `Gaming`, `Battery`).

## v5.0.2 — Zero-Overhead Daemon, RenderThread Ranking & Advanced Installer

- Eliminated unnecessary fsync/cgroup CPU overhead with anti-flap hysteresis and deadband write suppression.
- Improved foreground app resolution via `RenderThread` ranking to avoid false switches to bound background services on HyperOS/Android 15.
- Upgraded `customize.sh` with read-only 4-pillar preflight readiness probe, ELF64 AArch64 verification, conflict advisory, and atomic hot-upgrade.
- Transitioned repository license to Apache-2.0.

## v5.0.1 — Autonomous Self-Calibrating Actuators & CFJ4 Journal Reader

- Made all 4 pillars self-calibrating from discovered EAS cluster capacities, display refresh rate, storage queue geometry, and live RAM/ZRAM/PSI telemetry.
- Added HyperOS `oom_score_adj` foreground resolver, thermal trip-point caching, automatic Linux MGLRU enablement, and `coreflowd --journal` CFJ4 reader.

## v5.0.0 — Lean 4-Pillar Architecture Refactor

- Refactored CoreFlow into the lean 4-pillar architecture: Per-TID `SYS_sched_setattr` UClamp, Dynamic UFS/eMMC Launch Burst & Background QoS, MGLRU Anti-Stutter Memory & `posix_fadvise` Smart Pre-Read, and Rust PID + Online RLS/MLP Thermal Pacing with CFJ4 OEM rollback.

## Unreleased — v4.0.0 GPU integration (device acceptance required)

- Route the existing `GpuCandidateProvider` through `GlobalDecisionEngine` into the bounded KGSL paired-level actuator. Admission requires a discovered GPU domain, validated writable KGSL endpoints, live `gpuclk` readback matching the driver's advertised OPP table, GPU-bound/gaming workload evidence, actual FrameTimeline deadline misses, valid thermal pressure, and at least 0.35 thermal headroom.
- Evaluate GPU outcomes in the isolated `gpu` reward domain using FrameTimeline miss rate, live KGSL/devfreq clock mean and spread, and thermal-pressure change. Missing evidence rolls back as inconclusive; significant clock instability or thermal regression penalizes the trial and restores the captured `BaselineStore` pair.
- `ThermalStabilization` preemption restores the GPU paired-level lease through the controller's ownership-checked `BaselineStore` rollback path. No CPU/I/O/Memory reward samples are borrowed for GPU UCB exploration.
- KGSL is now **limited autonomous actuation**, not general GPU optimization. Only the Qualcomm paired-level path is covered; unsupported or ambiguous multi-GPU surfaces remain inactive. Physical device ABI and sustained gaming/thermal behavior remain unaccepted until `BOOT_STABILITY`, `GAMING_LOAD`, `THERMAL_RECOVERY`, and `ROLLBACK_RECOVERY` pass on the target device.
- FrameTimeline capture remains dependent on Android Perfetto permission and fresh samples. Vulkan cache hooks exist in the implicit layer, but installed/configured files do not prove Android application-process loader activation. Runtime interception remains unverified.
- SkiaVK/HWUI renderer changes, VRS, and pipeline prewarming remain inactive. v4.0.0 remains an unpublished build candidate pending physical-device acceptance.

## v4.0.0 — Transactional GPU, Vulkan Cache Persistence & FrameTimeline (build candidate; device acceptance pending)

### Native GPU actuation
- Register `GpuCandidateProvider` in `GlobalDecisionEngine` and route its candidate through the autonomous tuner only for classified GPU-bound/gaming workload windows with fresh GPU utilization, actual FrameTimeline misses, valid thermal pressure, and at least 0.35 thermal headroom.
- Validate Qualcomm KGSL `num_pwrlevels` against the `gpu_available_frequencies` entry count, enforce `max_pwrlevel <= min_pwrlevel`, and require the live `gpuclk` sample to match a driver-advertised OPP before and after mutation.
- Treat KGSL limits as one `GpuDevfreq` lease with paired `BaselineStore` snapshots, invariant-preserving write/rollback ordering, readback, and ownership verification. A GPU-specific outcome window evaluates FrameTimeline misses, clock mean/spread, and thermal-pressure deltas; incomplete evidence or regression restores the OEM pair.
- Keep GPU UCB rewards isolated under the `gpu` candidate domain. CI success does not replace target-device `BOOT_STABILITY`, `GAMING_LOAD`, `THERMAL_RECOVERY`, and `ROLLBACK_RECOVERY` acceptance; keep PR #29 Draft until all four target-device gates pass.

### Vulkan pipeline-cache persistence
- Intercept `vkCreatePipelineCache`, `vkGetPipelineCacheData`, and `vkDestroyPipelineCache` in the existing implicit layer.
- Validate the Vulkan v1 cache header, vendor/device identity, and `pipelineCacheUUID`; isolate cache files in app-private storage and use bounded, exclusive temporary writes with `fsync` and `renameat`.
- Report cache persistence interception separately from pipeline prewarming; SkiaVK/HWUI renderer changes and VRS remain inactive.

### FrameTimeline and release integrity
- Consume Perfetto FrameTimeline captures on a dedicated worker and connect them to RenderBooster/workload evidence after lifecycle promotion; actual trace permissions and fresh samples remain device-dependent.
- RenderBooster can trigger bounded UClamp bursts from validated input/frame events, with thermal admission and deterministic lease restoration. Display refresh-rate control is not implemented.
- Align CMake, C++, Rust, module, configuration, and WebUI package metadata to `4.0.0`.


## v3.1.0 — Smart Multi-Domain Scheduler Tuning, Predictive AI Backend & Full-Tree Hardening

### Smart Multi-Domain Scheduler & Tunable Evaluator (`AutonomousTuner`)
- **Coordinated Block I/O, VM & EAS CPUFreq Transactions**: Dynamically discovers physical block queues (`/sys/block/sd*`, `mmcblk*`, `nvme*`), available schedulers (`mq-deadline`, `kyber`, `bfq`, `none`), coupled `iosched/*` tunables (`read_expire`, `writes_starved`, `fifo_batch`), queue depth controls (`read_ahead_kb`, `nr_requests`, `rq_affinity`), `/proc/sys/vm/*` nodes (`page-cluster`, `vfs_cache_pressure`), and EAS CPUFreq governor rate-limit nodes (`/sys/devices/system/cpu/cpufreq/policy*/{schedutil,walt}/{up_rate_limit_us,down_rate_limit_us}`).
- **UCB1 Contextual Bandit & Empirical Before/After Validation**: Selects candidates only when measured Linux PSI (`cpu`, `memory`, `io`) indicates contention, executes `Required-before` → `Coupled-with` transactions via `BaselineStore`, and evaluates empirical utility improvement ($\Delta U$) over a 3-tick observation window—retaining beneficial configurations (`IMPROVED`) and rolling back neutral or regressing trials (`REGRESSED` / `NEUTRAL`) in reverse dependency order.

### Predictive AI Backend (`NeuralPredictor`)
- **Hybrid ONNX Runtime C-API + Online RLS & 6×8×2 Micro-MLP**: Dynamically loads `libonnxruntime.so` via `dlopen` when `equilibrium.onnx` is present, paired with an embedded zero-dependency 4-parameter Recursive Least Squares (RLS) thermal state-space filter and 6×8×2 Micro-MLP with online NLMS output-layer adaptation.
- **Proactive 10-Second Horizon Pacing**: Forecasts 10-second thermal pressure and thermal velocity ($\Delta P/\text{s}$) to pre-pace capacity budgets strictly within Safety Admission invariants.

### Universal Vulkan 1.4 Capability Bridge & Multi-Vendor GPU Optimizer (`VulkanController` & `VkLayer_coreflow`)
- **Dual-Mode Implicit Layer (`libVkLayer_coreflow.so`)**: Implements Khronos Vulkan 1.4 Implicit Layer (`VK_LAYER_COREFLOW_universal_bridge`) supporting **Opsi A (`safe_hardware`)** (completes Vulkan 1.4 `indexTypeUint8`, `lineRasterization`, `pushDescriptors`, `globalPriorityQuery`, `shaderFloatControls2`, `maintenance5/6/7`, `descriptorBuffer`, and `graphicsPipelineLibrary` without spoofing missing silicon RTU/FP64 units) and **Opsi B (`full_capability_override`)** (completes full Ray Tracing, RT Pipeline, Ray Query, Mesh Shaders, Cooperative Matrix, and Shader Float64 reporting guarded by `vkCreateDevice` extension filtering so vendor ICDs never fail with `VK_ERROR_EXTENSION_NOT_PRESENT`).
- **Universal Multi-Vendor GPU Surface Coordination**: Dynamically probes native Vulkan ICD capabilities via `dlopen("libvulkan.so")` alongside kernel GPU surfaces across Qualcomm Adreno (`/sys/class/kgsl/kgsl-3d0`), ARM Mali / Immortalis (`/sys/class/devfreq/*mali*`), Samsung Xclipse RDNA, Imagination PowerVR, and generic AOSP devfreq nodes with `BaselineStore` rollback protection.

### Full-Tree Audit & Release Hardening
- **Unified Daemon & Test ABI**: Synchronized `AutonomousTuner`, `CandidateStats`, `BlockQueueSurface`, `AutonomousDecisionSnapshot`, and `TunerTelemetryInput` across `coreflowd` (`src/daemon/main.cpp`) and deterministic host tests (`tests/test_autonomous_tuner.cpp`, `tests/test_vulkan_controller.cpp`).
- **Atomic Configuration Persistence**: Preserves `[device_adaptation]`, `[pid_equilibrium]`, `[hardware_longevity]`, and `[vulkan_engine]` sections when committing policy updates from the Material Design 3 WebUI and Android Quick Settings bridge.
- **Container & Custom-Kernel Journal Resilience**: Added fallback boot identity handling in `BaselineStore` when `/proc/sys/kernel/random/boot_id` is absent.
- **Android 15+ (API 35+) Native Target Alignment**: Enforced `ANDROID_MIN_API=35` (`aarch64-none-linux-android35`) across CI workflows, NDK toolchain scripts, Kotlin Gradle configuration, and `customize.sh` module installer guards with zero Clang 21 / GCC compiler warnings.

## v3.0.R — CFAE System Framework (Autonomous Mutation Safety & Coordinated Optimization)

### Coordinated Mutation Architecture
- **5-Layer Safety Pipeline**: Transitioned from isolated single-parameter mutation to coordinated transaction optimization spanning Reasoning Engine, Dependency Analyzer, Mutation Planner, Safety Admission Gate, Transaction Coordinator, and Outcome Learning.
- **12 Invariants of Safety**: Formally enforces zero write without verified baseline, immediate readback verification after each mutation, immutable external intervention guards (never overwriting Android/OEM adjustments), and idempotent journal rollback.
- **Dependency Provenance**: DAG-based relationship tracking with explicit edges (Required-before, Requires, Coupled-with, Conflicts-with, Unknown). Unknown edge relationships default strictly to isolated evaluation.

### Scheduling, Block I/O & Multi-Domain Equilibrium
- **Autonomous Multi-Domain Scheduler & Tunable Evaluator (`AutonomousTuner`)**: Dynamically discovers physical block queues (`/sys/block/sd*`, `mmcblk*`, `nvme*`), available schedulers (`mq-deadline`, `kyber`, `bfq`, `none`), coupled `iosched/*` tunables (`read_expire`, `writes_starved`, `fifo_batch`), queue controls (`read_ahead_kb`, `nr_requests`, `rq_affinity`), and `/proc/sys/vm/*` nodes (`page-cluster`, `vfs_cache_pressure`). Selects candidates via UCB1 Contextual Bandit only when measured PSI indicates contention, executes `Required-before` (`queue/scheduler`) -> `Coupled-with` (`iosched/*`) transactions, and measures empirical Before/After utility improvement ($\Delta U$) over a 3-tick observation window — retaining beneficial mutations (`IMPROVED`) and automatically rolling back non-beneficial or regressing mutations (`REGRESSED` / `NEUTRAL`) in reverse dependency order.
- **Hybrid ONNX Runtime C-API + Online RLS & 6×8×2 Micro-MLP Predictor (`NeuralPredictor`)**: Dynamically loads `libonnxruntime.so` via `dlopen` when `equilibrium.onnx` is present, with a built-in zero-dependency Online Recursive Least Squares + 6×8×2 Micro-MLP engine that continuously learns device thermal/PSI dynamics and forecasts 10-second horizon pressure to proactively pace capacity within Safety Admission invariants.
- **Semantic UClamp 2.0 Discovery**: Dynamic topology-aware discovery of Android cgroup v2 hierarchy across `/sys/fs/cgroup` and `/dev/cpuctl` with automatic encoding detection (percentage vs capacity 0-1024), scaling foreground interactive responsiveness while honoring OEM thermal limits.
- **Real-Time Pressure Stall Information (PSI)**: Multi-resource equilibrium tracking (CPU, memory, I/O) that throttles artificial boosting under contention to prevent system stalls.

### Multi-Sensor Thermal Matrix & Guard
- **Sensor Fusion & Cooling Loop**: Evaluates compute (CPU/GPU), battery, skin, and board thermal zones alongside Android HAL thermal severity status. Paces clocks and clamps uclamp floors during elevated temperatures until temperatures normalize.
- **Active Thermal Mitigation**: Keeps the daemon active to cool down the SoC during hot trips rather than exiting abruptly, reserving emergency exit only for physical shutdown limits.

### Hardware Longevity & Storage Health
- **Battery Stepped Charging Protection**: Automatically steps down charging current (`constant_charge_current_max`) during high thermal loads or heavy gaming workloads to preserve lithium-ion battery chemistry, reverting only when safe.
- **UFS Storage Write Pacing**: Applies cgroup v2 relative I/O weighting to reduce storage contention, burst amplification, and background app frame drops.

### Packaging, Daemon Persistence & Material Design 3 WebUI
- **Detached Session & Cgroup Survival (`--daemon`)**: Double-fork POSIX session isolation (`setsid`), automatic migration out of Android app/WebView UID cgroups into root system cgroups, OOM killer protection (`oom_score_adj -900`), and non-terminating `UclampGovernor::resync()` / `FrequencyController` recovery across transient OEM PowerHAL touch boosts so `coreflowd` continues running uninterrupted when closing the WebUI.
- **Direct Flashable Module**: CI build produces a clean, single flashable module archive for KernelSU, KernelSU Next, Magisk, and APatch without double-nested zip packaging.
- **Material Design 3 WebUI**: Minimalist Google Material Design 3 interface with soft backdrop blur (`backdrop-blur-2xl`), unified tonal palette, responsive mobile header, and truncation-safe hardware thermal zone inspector.

## Unreleased — fused thermal sensing and active cooling feedback

- Evaluate recognized CPU/GPU, battery and skin sensors alongside Android thermal status.
- Preserve all sensor readings in status JSON and compare policy-relative limits.
- Keep mitigation active at OEM hot trips; reserve thermal exit for critical/emergency/shutdown.
- Log matched-sensor cooling trends over ten-second mitigation windows, including mixed outcomes.
- Refresh sensor discovery and test fusion, hot/critical distinction and sensor-switch feedback.

## Unreleased — cross-device thermal policy correction

- Replace shared Celsius cutoffs with Android/OEM thermal policy pressure.
- Fallback to sensor-specific OEM passive/hot/critical trips; never guess a universal limit.
- Separate CPU/GPU, battery and skin diagnostics; use documented millidegree units.
- Ignore stale Celsius cutoffs from existing configs and show OEM/Auto in native WebUI.
- Charging reductions use battery temperature only; unknown policy retains baseline.
- Add mixed-sensor, >128-zone, missing-policy, sentinel and unit regression cases.

## Unreleased — hybrid equilibrium implementation

- C++23 runtime with a Rust 2024 PID/state controller through cxx.
- Discovered CPU/GPU frequency ceilings, OEM ownership and journaled restoration.
- Bounded charging reduction and correctly formatted optional cgroup-v2 I/O weights.
- Restored singleton lifecycle, native JSON status, PSI/sensor failure handling and WebUI controls.
- Architecture Studio with source inspection, explicit integration limits, illustrative simulator and blueprint export.
- Host/Rust/bridge regression tests; ARM64 hybrid build added to CI. Device performance validation remains required.

# CoreFlow release history

## v2.0.0 Modern C++20 hardening (main development line)

- Lightweight epoll reactor with timerfd thermal cadence and RAII descriptor ownership.
- Bounded top-app UClamp writes using semantic cgroup discovery across Android/Linux controller mounts, with runtime encoding detection.
- Fsync-backed same-boot write-ahead journal, read-back-verified node recovery and guarded daemon restart.
- Safe fatal signal termination with journal recovery on next launch, not unsafe synchronous signal-handler rollback.
- Native `--status`, `--stop` and `--rollback-baseline` commands with a single-instance PID lock.
- KernelSU/Magisk late-boot supervisor, safe-mode boot guard and persistent configuration.
- Four-state stability policy (Balanced, SustainedLoad, PressureGuard, ThermalGuard) driven by thermal headroom and Linux PSI.\n- React dashboard mirrors the native stability model and clearly labels browser-only simulation.
- Expanded native regression tests, sanitizer CI, shell validation and full ARM64 module packaging.
- Disabled unverified vendor display overrides, arbitrary task migration and unsafe memory-policy mutations.

These safeguards reduce risk but do not guarantee atomic recovery or device-wide compatibility.

## Archived releases from the prior architecture

## v3.1.2 — Context-aware trial retention

- Persist bounded trial-admission history per device/firmware/kernel scope. An
  elapsed cooldown alone no longer reopens an unsuccessful measured trial.
- Defer regressing, neutral-unretained and inconclusive trials until relevant
  conditions or the live starting configuration materially change.
- Suppress nearby scalar variants on a failed surface without claiming that each
  member of a failed cohort independently caused regression. Distinct categorical
  alternatives can still compete through normal capability and safety gates.
- Hold accepted live settings against repeated fine-tuning in matching conditions;
  release an unneeded accepted configuration only after a material change and
  three consecutive no-need samples. Existing immediate safety recovery remains.
- Use measured thermal/CPU/memory/PSI/latency/render changes, foreground identity,
  display period, and known charging transitions; ignore transient trend labels
  and lost telemetry as reasons to retry.
- Preserve trial metadata before observation, move verified plans into their owner
  without copying, and make failed persistence visible while holding new trials.
- Expose trial-memory readiness, record counts and proposal holds in the WebUI.

## v3.1.1 — Native CPU visibility & outcome evidence checkpoint

- Keep native CPUFreq policies visible even without an active CPU write. Publish
  live governors, advertised alternatives and read-only current/min/max frequency.
- Explain CPU no-write decisions separately from resource proposals, including
  missing alternatives, equal/worse scores, grants, baselines and held dependencies.
- Show execution activity instead of a policy NO_ACTION badge during measurement;
  identify interactivity state separately from the optimization plan.
- Carry the last measured outcome, reason, raw before/after means, sample counts
  and metric scores through native status, the journal view and exported trace.
- Detect new PSI/latency pressure from zero baselines, suppress changes within
  sensor/noise limits, require per-metric paired coverage, and make charging-context mismatches inconclusive.
- Trace resource proposal evidence and vendor origin instead of treating a
  firmware operating point as an unexplained numeric step.
- Reject overflowing advertised OPP values before MHz conversion.
- Preserve per-target authority, journal/read-back, dependency rollback and
  persistent sample/experience formats. CPU writes are never forced for display.

## v3.1.0 — Persistence & usability checkpoint

- Add a durable lifetime sample sequence beside session counters, with batched
  ID reservations, clean-shutdown checkpoints and fail-visible corruption handling.
- Keep fresh baseline/outcome windows after boot while reloading scoped experience
  and revalidating retained candidates through the existing safety gates.
- Make experience writes exclusive, private, atomic and fsync-backed; bound reads,
  reject malformed numeric records and preserve dirty state on failed writes.
- Preserve experience and session counting across discovery-only refreshes.
- Add persistent system/light/dark appearance and reduced-motion controls with
  accessible, short interaction and page transitions.
- Explain each engine setting, its default, units and tradeoffs; add draft-only
  settings choices, inline validation, change review and discard controls.
- Distinguish lifetime/session samples and memory continuity in the live console;
  include lifetime IDs in native CSV without merging daemon sessions.
- Correct release metadata to describe implemented capabilities and prepare the
  maintenance checkpoint and device acceptance record.

- Refresh the README with CoreFlow branding, practical setup and diagnostic guides.
- Harden resource/agent/frame allocation-failure boundaries and revoke advisory
  permissions when constraints or state updates fail.
- Remove repeated classification string allocations and sort only requested ranking
  results; require available frame evidence and strict numeric/CPU-list parsing.
- Validate complete vendor JSON, declared hint values and bounded input/scanning.
- Persist bandit variance with full-precision V3 experience and V2 read compatibility.
- Harden bounded subprocess allocation/argument/descriptor handling and GPU directory
  cleanup. See `docs/NATIVE_AUDIT_2026-11.md` for findings and checks.

- Replace fixed CPU-first scheduling with coordinated resource plans and justified
  governor companions, using live settings and bounded subtree rediscovery.
- Keep verified cooling active through thermal confidence dips; allow stabilizing
  DVFS-demand steps without performance boosts or thermal-protection overrides.
- Preserve ordered recovery journals and unwind dependents before their anchors;
  measure each cohort under one outcome identity without per-component credit.
- Expose thermal stabilization and plan membership in the WebUI.

- Remove the intermediate resource-first priority: compare read-only CPU/resource
  proposals against keeping current values, based on measured domain demand.
- Permit independently justified cross-domain members in one measured plan;
  filter grants/relevance before bounded ranking and reject stale proposals.
- Stop equal-prior governor churn and preserve accepted settings during Idle.
- Enforce the CPU domain grant in coarse and target-bound governor authorization;
  a denied CPU option cannot block an independently granted resource proposal.
- Explain current/last selection, candidate funnel and measured outcome separately
  in native status and the offline WebUI.

## v3.0.2 — Automatic operation and scoped control recovery

- Activate bounded optimization automatically during installation.
- Preserve engine operation when a vendor changes an individual tuning target.
- Simplify engine settings and retain explicit stop/recovery controls.
- Pin frontend dependencies and scope CSS source detection.
- Remove unjournaled boot-time framework overrides and forced daemon priority.
- Reject dangling configuration symlinks during installation.
- Trigger build validation when the frontend lockfile changes.
- Attribute SurfaceFlinger collection to an unambiguous package-qualified layer;
  expose unavailable reasons and presentation-proxy semantics in the WebUI.
- Make foreground observation retryable and insensitive to cgroup row order.
- Cancel pending outcome trials on observed workload transitions without learning
  a false benefit or regression; preserve recovery obligations.
- Filter interactivity boosts by measured pressure and enforce launch deadlines.
- Correct the legacy frame parser to use actual presentation intervals.
- Use only newly collected frames for each outcome sample, keeping interaction
  hysteresis history separate from the before/after measurement.
- Roll back inconclusive rendering trials when either comparison window has
  fewer than two valid rendering samples; log both windows' rendering coverage.

- Repair KernelSU-native log/CSV saving to Download with explicit completion and
  failure feedback, bounded private staging, and non-overwriting exports.
- Refresh actual tagged daemon logcat separately from supervisor output; make
  journal reload failures visible without overwriting unsaved engine settings.
- Correct journal filters, preserve diagnostic values and use readable mobile cards.
- Keep measured native telemetry/history separate from preview data and simulated
  controls; preserve unavailable readings and prevent duplicate sample exports.
- Normalize procfs vector separators before durable journaling, retaining strict
  journal validation and pre-write recovery guarantees.

## v3.0.1 — Closed-Loop Adaptive Coupling & Unattended Release Checkpoint

- **Cross-domain StrategyCatalog (`src/understand/strategy_catalog.cpp`)**: Added zero-I/O multi-domain coupling across I/O scheduler posture (`LowLatencyNone`, `DeadlineFair`, `BudgetFair`), CPUFreq governor posture (`EnergyAwareDynamic` `schedutil`/`walt`/`sugov`), foreground `cpu.uclamp.min`, GPU floor (`kgsl` / `devfreq` / `mali` / `ged`), and VM pressure under `DailyMultitasking`, `SustainedGaming`, `MemoryRelief`, and `ThermalStabilization` regimes.
- **Discovery & UFS/GPU capability unlocking**: Prioritized `procfs` and `cgroup` roots before `sysfs` with non-tunable bus pruning and reserved vendor-knob slots so `/proc/sys/vm/*`, `/dev/cpuctl/*`, UFS block queues (`/block/*/queue/*` on `/ufshc` controllers), Qualcomm KGSL (`min_pwrlevel` inverted power-level scale, `gpuclk`, `gpu_freq_table`), Mali/devfreq, and OEM PowerHAL/perf JSON hints are reliably discovered without hardcoded values.
- **Dynamic 60–144Hz frame pacing & warm equilibrium (`48–52°C`)**: Parsed live display refresh period from `SurfaceFlinger --latency` headers, classified `WorkloadClass::GpuBound`, separated warm sustained gaming equilibrium (`48–51.9°C`) from `ThermalGuard` stress (`>= 52°C`), and enabled single-pending verified zero-harm `Neutral` retention alongside `Beneficial` outcomes.
- **Portrait-ready KernelSU WebUI**: Replaced horizontal-overflow top tabs on portrait screens (`< lg`) with an accessible hamburger menu drawer, collapsible mobile daemon control strip, and 1-tap Adaptive + Interactivity profile configuration while preserving all `CoreFlowControl` safety gates.
- **PowerHAL cpufreq boundary alignment**: Unified `Consultation::classifySurface`, `TunableDiscovery`, `EcosystemKnowledge`, and `ResourceActuator` so CPU policy frequency bounds and telemetry (`scaling_min_freq`, `scaling_max_freq`, `scaling_cur_freq`) remain strictly outside generic resource actuation alongside `scaling_governor`, preventing PowerHAL conflicts and unnecessary sysfs frequency-table scans while keeping secondary cpufreq tunables and GPU `OrderedScale` controls active.
- **Minimal on-device runtime overhead (C++20)**: Replaced slice-polling sleeps with single-timer `clock_nanosleep(CLOCK_MONOTONIC)` + background-worker signal masking and exact interactivity boost-expiry wake clamping; eliminated per-tick heap/stream churn across PSI (`string_view`), `/proc/diskstats` streaming `from_chars`, thermal-zone classification, phase-aligned `openat` `/proc/<pid>/stat` profiling, zero-allocation `cgroup.procs` and `LaunchObservation` parsing, `std::to_chars` `status.json` serialization, and non-spinning arena-free ONNX Runtime inference.
- **Universal system framework & hardware Vulkan rendering**: Configured module as an autonomous system optimization framework (`CoreFlow System Framework`) without vendor lock-in; expanded dynamic GPU capability discovery across Qualcomm (Adreno/KGSL), ARM (Mali/Immortalis), Imagination (PowerVR), Samsung/AMD (Xclipse/RDNA), VeriSilicon (Vivante/Galcore), and Intel; enabled universal hardware Vulkan discovery with software-fallback rejection, Skia Vulkan pipeline engagement (`debug.hwui.renderer=skiavk`, partial updates, reduced task splitting, RenderThread priority -10), DEX2OAT multi-thread compiler unshackling, and low-latency frame pacing.
- **Daemon handle & LMK resilience**: Hardened runtime process supervision with Android Low Memory Killer protection (`oom_score_adj -800`), elevated scheduling niceness (`renice -10`), prioritized I/O (`ionice`), and dynamic system-background cgroup attachment.
- **Safety invariants preserved**: Ships `mutation_mode=observe` and `mutation_armed=false` by default; keeps CRC32 v2 pre-write journaling, `O_NOFOLLOW` + `fstat` kernel-FS verification, live read-back checks, `SAFE_MODE` / `DISABLE` holds, accurate `Neutral` retention decision-trace attribution, and deterministic rollback.

## v3.0.0 — Architecture & Feature Freeze

- Freeze milestone for the CoreFlow Autonomous architecture and supported contracts.
- Preserve observe-only release defaults and explicit mutation authorization.
- Feature additions are deferred during freeze; fixes require regression validation.
- Release status is determined by CI results for the exact tagged commit.
- Device-specific behavior and thermal-model calibration are not universally certified.

## v2.4.0 — Full capability authority

- Removed separate `allow_cpu_governor` authorization; CPUFreq uses the global Adaptive + armed authority.
- Per-domain `grant_*` flags remain explicit default-deny consultation gates. A grant never bypasses Adaptive/arming, candidate evidence, exact-target authorization, journaling, read-back verification, or rollback.
- Interactivity boosts honor the corresponding `grant_gpu`, `grant_cgroup`, and `grant_block_queue` consultation gates, and apply eligible intents in a policy batch rather than one intent per tick.
- Expanded launch-window, readahead, and GPU-step configuration ranges; kernel-advertised capability and fatal-surface policy remain authoritative.
- Kept observe-only release defaults, global arming, thermal protection, fatal-surface exclusions, durable journaling, read-back verification, and rollback.

# Changelog

## Unreleased — WebUI redesign: CoreFlow Pulse

- Rebuilt the webroot layout around a structured runtime dashboard: device telemetry, four-stage decision pipeline, baseline/outcome progress, authority and safety state, consultation reason cards, namespace reasons, capability matrix, and expandable detailed telemetry.
- Rebuilt Policy, Journal, and Project & AI layouts with responsive native controls; restored the full Project & AI profile/acknowledgement page and added Perplexity.
- Replaced Material web components and the Lit runtime with native HTML/CSS/JavaScript. The page uses system fonts, has no browser runtime vendor step, and makes no external font, CDN, image, or script requests.
- Preserved the fixed control-command builders, config validation, Adaptive safety confirmation, SAFE_MODE gate, DISABLE kill switch, daemon-supervisor lifecycle commands, and text-only rendering of daemon data.
- Updated render-contract tests and CI packaging to verify the native WebUI and exclude the previous vendored component runtime from the module payload.

## Unreleased — Hardening on v2.4.0: authorization, journal recovery, bounded telemetry

### Security and correctness
- Per-domain grants are real and default-deny. `grant_<domain>` keys authorize resource domains and eligible interactivity boosts; the legacy `allow_cpu_governor` key remains parseable for compatibility/diagnostics but is not authority for CPUFreq governor changes. Capability alone cannot write (ADR 0006).
- A successful boost restore was treated as a failure, so boosts never left the journal and their paths stayed blocked after the first use. Fixed by accepting `RolledBack` for restores, following `mutation.cpp`.
- Journal commit, clear, and restore results are no longer discarded. Failures set `recovery_required_`, and new boosts are refused until a commit succeeds.
- A boost is never re-read as its own baseline. Crash recovery adopts journal entries on start. A corrupt journal blocks boosts and is not overwritten.
- The deadline arithmetic for the launch window saturates instead of wrapping.
- `ftruncate` in the decision trace is checked. A failed truncate counts as a failed batch.
- `FrameTelemetrySource` no longer uses `popen`. It runs `dumpsys` through a bounded runner: no shell, absolute path, 500 ms timeout, 256 KiB output cap, child killed on either limit. The poll rate is capped at 5 Hz.
- Telemetry rows are parsed strictly: exactly three fields, each checked for overflow. The earlier parser accepted overflow and extra fields.
- Devfreq load parsing is strict. `12garbage` and `8.5@abc` are rejected. This changes behaviour for inputs that were accepted before.

### Tests
- 21 host test binaries pass in the normal build, and 21 pass under ASan and UBSan with `-fno-sanitize-recover`.
- New: `bounded_process`, `interactivity_boost` (fault injection for journal, restore, and recovery), `interactivity_deadline`, `strict_parse` (integers, devfreq grammar, telemetry rows), and `authorization_gate`.
- `psi_parser_regex` silences one GCC false positive (`-Wmaybe-uninitialized` in libstdc++ `<regex>`) under sanitizers. The reason is recorded in the file.

### Not done
- Android ARM64 build and device validation.
- At the time of this initial hardening snapshot, `launch_detector` and `render_collector` were not yet wired into the loop; this status was superseded by the later v2.4.0 Render Signals integration noted below.
- Historical gap at the initial hardening snapshot: boost targets still relied on literal paths. The current source routes the boost target selection through discovered writable capabilities, but the journal path remains a configured runtime path rather than a discovered kernel capability.
- Peer-thread ownership and PID identity checks (handoff P2) are not implemented.
- Trailing whitespace in `autonomous.cpp` predates this release and is not changed here.

## v2.4.0 — Render Signals and Interactivity Pipeline

### Render and launch observation
- Integrated the bounded `frame_latency` parser, deterministic `launch_detector`, and `render_collector` from the render-engine update. The collector reports unavailable pressure as unavailable rather than treating it as zero.
- Added host tests for render collection, signal parsing, and frame-analyzer integration. ADR 0005 documents the render/launch/frame-pacing domains. Status was superseded by subsequent v2.4.0 integration: launch detection and bounded launch observation are called from the live loop when supported capabilities are discovered; GPU-busy mapping and device-outcome validation remain incomplete.

### Bounded interactivity adaptation
- Added foreground-change, GPU-busy, and SurfaceFlinger frame telemetry sources plus a deterministic interactivity state model and policy.
- Interactivity remains observe-only by default. Boosts require `interactivity_mode=adaptive`, `mutation_mode=adaptive`, and `mutation_armed=true`; thermal guard and safety holds suppress boosts.
- Added bounded, expiring boost intents with journal-before-write, read-back verification and restoration paths. The boost target domains honor their corresponding explicit `grant_gpu`, `grant_cgroup`, or `grant_block_queue` gate.
- Configuration clamps launch windows, jank threshold, uclamp values, GPU steps, readahead, and boost duration.

### Validation
- Host build and deterministic test suite: see the merge validation results for this source package.
- Android ARM64 build and target-device behavior have not been certified by this host run.

## v2.3.0 — Production Hardening Candidate

### Safety and recovery
- Mutation journal writes use a checksummed v2 format. The loader remains backward-compatible with v1 journals so a pending journal created by an earlier version can still be recovered after an upgrade.
- Journal operations are bounded (256 entries, 4096 bytes per field, 1 MiB per file), use a unique exclusive temporary to prevent hard-link truncation, reject embedded NULs and duplicate paths, refuse symlink/non-regular journal files, and fail closed on truncation or checksum mismatch.
- Resource actuator writes now operate through a no-follow descriptor that is checked with `fstat` before the write, rather than re-opening a path through a stream after the earlier path check. The final write gate also requires procfs, sysfs, or cgroup filesystem semantics so a journal path cannot redirect recovery into an ordinary data file. The live value is still read back and verified.
- Resource baseline capture refuses to proceed if recovery cannot be checked because the mutation journal is not configured.
- Observe-only/disarmed defaults are unchanged.

### Release and packaging
- Version metadata is aligned to `2.3.0` / `v2.3.0`, `versionCode=2300`, including CMake, runtime, module metadata, updater feed, README, and build-status documentation.
- CMake discovers source and `*_tests.cpp` files dynamically. Source platform membership is explicit when tagged and otherwise inferred from platform headers; each test source gets a matching test target.
- Tunable discovery uses mounted kernel interface roots and bounded traversal, avoids following discovered symlinks, and leaves unclaimed writable nodes out of mutation candidacy. Discovery remains evidence, not authorization.
- ADR 0002 records dynamic packaging; ADR 0003 remains Proposed and keeps system-property mutation out of this release; ADR 0004 records journal v2 compatibility and bounds.

### Validation
- The v2.3.0 candidate must pass its own host tests, safety/source-release contracts, ASan/UBSan and Android ARM64 production workflow before publication.
- The v2.2.5 CI results are not carried forward as evidence for the new journal/actuator code. Physical-device installation, long-run and recovery tests remain to be completed by the operator.

## v2.2.5 — Evidence-Based Resource Reasoning & Release Validation

### Changed

- Refined EffectModel eligibility to use semantic evidence, runtime context, and risk rather than assuming that a writable interface implies benefit.
- Memory-pressure handling no longer assumes arbitrary numeric tunables, such as swappiness, will stabilize memory. Stabilizing candidates require relevant domain and vendor evidence.
- Utilization-clamp candidates are considered stabilizing only in relevant thermal or throttling contexts.
- Physical block-queue controls (`read_ahead_kb` and `nr_requests`) remain eligible for evaluation when device capability, policy, and runtime evidence permit them. They are not globally disabled; stress and safety gates remain.
- Aligned release version metadata across CMake, runtime configuration, module metadata, updater metadata, README, and packaged default configuration.

### Safety

- Default mode remains `mutation_mode=observe`.
- Mutation remains disarmed by default (`mutation_armed=false`).
- Superseded: CPUFreq now follows the global Adaptive/armed authority; the legacy flag is ignored.
- Discovery does not grant mutation authority. Policy authorization, capability checks, bounded writes, journaling, read-back verification, safety holds, and rollback remain required.
- Fatal and protected surfaces remain outside the normal mutation path.

### Validation

- Host deterministic tests: passed in GitHub Actions.
- Android 14+ ARM64 production build and package validation: passed in GitHub Actions.
- ASan + UBSan: passed in GitHub Actions.

### Scope and limitations

- CI success does not certify behavior on every Android device.
- KernelSU/Magisk installation, device-specific behavior, sustained observation, and recovery testing should be validated on the target device before enabling Adaptive mode.
- Publish the public release only with the verified CI-produced ZIP and matching release metadata.

---

## v2.2.0 — Final development snapshot (not yet device-certified)

### Merged improvements (post-merge audit)
- Expanded `ResourceActuator::mutationTargetAllowed` beyond the hard-coded seven VM paths: now admits all EffectModel-prior VM sysctls (`watermark_scale_factor`, `page-cluster` included) and physical block-queue numeric nodes (`/sys/block/<dev>/queue/{read_ahead_kb,nr_requests}`). Virtual devices and scheduler tokens remain denied.
- Aligned actuator allow-list with consultation `SurfaceClass::Admissible` and the existing EffectModel I/O priors so `grant_block_queue=yes` can actually take effect.
- Updated host tests to assert physical queue admission and continued virtual/scheduler denial.

### Included
- Capability-bound resource authorization and consultation Allow/Defer/Deny ledger exposed in runtime status and WebUI.
- Expanded domain evidence summaries and aligned module/CMake/runtime version identity (`v2.2.0`, `versionCode 2200`).
- Updated handoff and readiness documentation to distinguish completed host validation from outstanding Android/device gates.

### Not certified
- Android NDK/ARM64 + ONNX Runtime link, KernelSU/Magisk install tests, and real-device soak/recovery validation remain outstanding.
- Settings DB observation, grant/revoke control API, and grant TTL remain intentionally out of scope until their permission and authority boundaries are reviewed.

## Unreleased — Consultation brain and user grants

### Changed
- Source tree reorganized by role: `observe/` (eyes), `understand/` and `balance/` (reasoning and brain), `mutation/` (hands), `conscience/` (memory), `runtime/`, and `autonomous/`.
- Discovery no longer decides mutation admissibility by itself. It asks `balance/consultation` through `classifySurface`.

### Added
- Expose the bounded consultation ledger in the read-only `status.json` snapshot: cumulative counts by reason plus each namespace's latest reason and whether runtime need was present.
- Render consultation reason counts and last namespace decisions in the WebUI's live Brain panel. Older daemon snapshots remain readable and show an explicit unavailable message.
- Consultation: every resource candidate gets an Allow, Defer, or Deny verdict with a reason. Order: observe-only namespaces and kernel-critical surfaces are denied; missing observation, baseline, semantic knowledge, stress compatibility, runtime need, and EffectModel benefit are deferred; user permission is checked last.
- Per-namespace user grants: `grant_memory`, `grant_block_queue`, `grant_scheduler` (default `no`). A device need never grants permission on its own.
- Bounded consultation ledger for status and diagnostics.
- `coreflow_consultation_tests` and an end-to-end test proving that no kernel value changes without a user grant.

### Safety
- Build properties and settings database are observed, never written, in this build.
- Benefit judgment reuses EffectModel's single eligibility definition; no second threshold was introduced.

## v2.2.0 — Adaptive reasoning + 15-domain capability expansion

### Added
- Bounded multi-stage decision review: observation validation, candidate generation,
  evidence/risk review, ambiguity handling, and proposal-only output.
- Fifteen additional domain capability descriptors with detected/observable/unavailable
  evidence levels; domain discovery never grants actuator authority.
- Live status JSON and WebUI summary for expanded domain coverage.

### Safety
- Existing policy permits, actuator verification, rollback, and quarantined interfaces
  remain authoritative. Newly catalogued domains are observation-only.


## v2.1.0 — Hardening (status truth + agent visibility)

### Fixed
- **Adaptive shown as Observe on Live page**: `status.json` now publishes `mode` as
  `adaptive`/`observe` (config tokens). `primaryBlocker` accepts case-insensitive mode
  so legacy `ADAPTIVE`/`DISABLED` log tokens cannot force `OBSERVE_MODE`.
- **Confidence gate in status blocker** aligned to 0.60 (Balance default).

### Improved
### Polish
- `skip_reason` + observation epoch progress (`observation_samples` / `observation_target=5`) in status.json
- WebUI Brain shows observation epoch and skip/wait reason (no silent NO_ACTION)
- `default.conf` `min_confidence=0.60` aligned with Balance EngineConfig

- **DecisionAgent** proposal summaries include resource, utility, benefit, risk, confidence.
- **ResourceMutationController** records `lastAgentReason()`; published in status as
  `brain.agent_mode` / `brain.agent_reason`.
- **WebUI** Brain panel shows Decision agent row.
- Host tests: `ADAPTIVE` mode must not map to `OBSERVE_MODE`.
- `DEVICE_VALIDATION.md` staged checklist for real-device RC evidence.


## Unreleased — v2.1.0 safety and observability follow-up

This is a source hardening continuation of the supplied v2.1.0 tree, not a version reset or new public release.

- Added `policy_authorized` as a distinct capability fact; `writable`/`permission_granted` evidence and model inference no longer substitute for the explicit policy gate.
- Restricted the production `ResourceMutationController` and central resource actuator to seven exact VM paths with semantic priors; other resource paths are denied for new writes. The separate CPUFreq path remains behind its explicit `allow_cpu_governor` opt-in (default `no`). Block-device queue writes (`scheduler`, `nr_requests`, `read_ahead_kb`) are quarantined across discovery, baseline capture, ranking/selection and the central actuator, including fallback paths.
- Kept journal-based restore available for recovery from changes recorded by older builds; the new-write guard is intentionally not applied to restore.
- Added live device/ecosystem data to `status.json` and the WebUI: manufacturer/model, Android/API, kernel/ABI, SoC/board, interface presence, discovered capabilities and policy-ready count.
- Added regression coverage for policy authorization and protected block queue targets, plus WebUI contract/render assertions.
- Migrated the native build contract to C++20 for host and Android NDK builds.
- Connected `ScoringDecisionAgent` to the real resource-candidate ranking path. It returns explainable ranked proposals only; policy authorization, MutationAuthority, journal, actuator verification, ExperienceMemory scoring and rollback remain downstream.
- Added a KernelSU / KernelSU Next `updateJson` feed. A GitHub Release workflow validates the versioned install ZIP and attaches a release-specific `update.json` so the manager can detect newer `versionCode` values.
- Host build/CTest passed in this work. Android NDK/ARM64 linking, Android ONNX integration and device-level behavior still require the operator's CI and staged validation.

## v2.1.0 — Balance pass (community evaluation target)

Identity: **Observe. Understand. Balance. Adapt.**

Authority was fail-closed to a fault: real devices often never reached
`mutation_allowed_by_context`, so Adaptive could not adapt. This pass keeps every
hard safety stop (journal, verify, rollback, Idle/disarm/kill-switch, CPU opt-in)
and opens the dead bands that blocked useful Low/Moderate resource mutation.

### Balance changes (real-device impact)
- **Context confidence** gate: `0.70` → `0.60` (mutation + stabilizing).
- **Config `min_confidence`**: `0.70` → `0.60` (MutationAuthority / controllers).
- **Thermal headroom**: `< 50°C` → `< 52°C` (still below ThermalGuard enter 55°C).
- **Memory headroom**: `≥ 0.18` → `≥ 0.14` (Pressure still enters at 0.10).
- **CpuBound classification**: util `≥ 0.80` → `≥ 0.72`; Sustained rising util `≥ 0.65` → `≥ 0.60`.
- **Policy Normal / CpuBound**: Moderate confidence `0.85` → `0.72`.
- **Policy Normal**: mild activity with headroom may take **Low** (was Hold-only).
- **EffectModel**: confidence multipliers raised (`0.85`→`0.92` numeric, `0.75`→`0.88` scheduler);
  utility floor `0.05` → `0.02`; scheduler justify includes Normal / moderate load.

### Still hard (unchanged on purpose)
- Default remains observe-only until Adaptive + armed.
- Superseded: no separate CPU governor opt-in is required.
- ThermalGuard / Pressure: only `stabilizing_only` resource writes; never CPU governor.
- Journal before write, read-back verify, regression restore, one write per epoch.

### Also in this tree
- `IDecisionAgent` + `ScoringDecisionAgent` (interface ready; ranking still EffectModel).
- `DEVELOPMENT_ROADMAP.md` for post-community agentic work.

## Unreleased (audit fixes originally on v2.1.0 source)

### Added: live engine status for the WebUI (eyes, brain, hands)
The WebUI used to re-read `/proc` through a shell and guess decisions from log regexes, so
it never saw what the engine itself saw or decided.
- **C++**: `status_snapshot` (host-tested). The daemon writes `/data/adb/coreflow/status.json`
  atomically (temp file + rename, mode 0600) once per cycle, and a final `running:false`
  snapshot at shutdown. Writing is best-effort and cannot affect control.
- **Content**: eyes (the engine's own telemetry), brain (state, workload, context gates, plan,
  mode/armed, what `MutationAuthority` would grant now, baseline and cooldown), hands (changes
  held, applied values, verified/rolled-back/failed counters, last change).
- **`blocker` code**: one stable answer to "why is the engine not acting?", from a fixed
  evaluation order (stopped, safety hold, observe, not armed, baseline, observing, change
  held, cooldown, context idle/confidence/headroom, no candidates, ready).
- **WebUI**: new default page "Live engine" with a decision pipeline and Eyes/Brain/Hands
  panels. Read-only; polls only while visible; reports a missing, stale or stopped daemon.
  Rendering uses `textContent` only.
- **Tests**: strict-JSON validation of the writer (NaN, quotes, control characters, size caps),
  blocker ordering, atomic write; a cross-language test that feeds real C++ output to the
  WebUI parser and checks both sides agree on every field and blocker code; an end-to-end
  smoke test running the real `app.js` against a fake DOM and KernelSU bridge. Writer and
  reader mutants were all caught.

### Changed (behavior): graded safety instead of a hard block
Before, ThermalGuard and Pressure blocked every write at three separate layers, and
the daemon restored any change the moment such a state began. Those are the moments
the tuning priors were written for, so the engine was idle exactly when needed.
- **Context**: new `stabilizing_allowed_by_context` (non-Idle, confidence >= 0.70, and
  stressed: ThermalGuard/Pressure or missing thermal/memory headroom). Heavy I/O no
  longer blocks proactive tuning.
- **Policy**: a stressed but trustworthy context yields a `stabilizing_only` plan at
  Low intervention (Memory/Io candidates). Low confidence or Idle is still a hard hold.
- **EffectModel**: marks a candidate `stabilizing` only when it answers thermal stress
  by lowering load or answers memory pressure in the prior's memory direction.
  Schedulers are never stabilizing.
- **Authority**: a stabilizing plan gets a Resource permit only. It never gets a CPU
  governor permit. In ThermalGuard/Pressure any non-stabilizing plan gets nothing.
- **Daemon**: the immediate restore under stress is skipped only for a held
  stabilizing resource write while the plan still permits one (`shouldRestoreEpochNow`,
  host-tested). Idle, disarm, kill switch, SAFE_MODE, low confidence, any CPU governor
  change, and a measured regression still restore. The observation window, outcome
  hold and one-write-per-epoch limit still apply.
- **Resource rejection**: `rejectLastMutation()` previously only cleared a list. A
  regressed candidate is now suppressed for 120 controller cycles, as the CPU
  controller already did.
- Trace and log gain `stabilizing_only`.
- Unchanged: journal before write, read-back verify, rollback, boot-loop guard,
  kill switch, SAFE_MODE, `allow_cpu_governor` opt-in.

### Fixed
- **Scheduler selector values** (`queue/scheduler`): the kernel reads back the
  active token in brackets (`[mq-deadline] kyber none`) but accepts only the bare
  token on write. Verification and baseline capture now use the comparable active
  token, so rollback writes a value the kernel accepts. Journals written by earlier
  builds are normalized on restore.
- **Installer legacy flag**: `/sdcard/CoreFlow/enable_adaptive` no longer arms Adaptive
  (shared storage is writable by any app). Only an explicit Volume Down press does;
  timeout means observe, as the on-screen text states.
- **CPU governor permit**: `MutationAuthority` now refuses the CPUFreq permit unless
  the global Adaptive/armed gate, matching the controller-side authority.
- **Resource apply result**: a `NoChange` outcome is reported as `Skipped`, not
  `Verified`. The journal is no longer dropped while another resource is still changed.
- **WebUI shell interpolation**: `mutation_mode` is quoted in the config-write script.

### Tests
- Regression tests for selector comparison, scheduler rollback to the bare token,
  legacy journal normalization, and CPU permit gating. Verified to fail on the
  pre-fix behavior.
- Installer harness: 10/10 (previously 2 of 12 cases failed). Flag cases now assert the flag is ignored.

### Removed
- Dead `webui_adaptive_pending` branch in `service.sh` (nothing ever created the marker).

### Known gaps
- Scheduler behavior is verified with regular files, not real sysfs. Device validation is still required.
- Stabilizing priors (direction and step of each knob) are source-level assumptions, not device measurements.
- `autonomous.cpp` and `decision_trace.cpp` cannot be built on the host; they were syntax-checked with `-Werror` against a stub `android/log.h` only. The NDK build is still required.
- No dedicated test yet for the `ReadFailed`/journal-retention path in `applyCandidate`.
## v2.1.0 — Fully Autonomous Capability-Driven Engine

### Architecture
- **EffectModel** ranks discovered writable resources using a consistent benefit/risk/confidence utility and structured resource identity. Unknown numeric controls remain ineligible until semantics are defined.
- I/O queue controls require observed I/O activity; CPU utilization or load alone is not sufficient evidence to tune them.
- **ResourceMutationController**: candidate generation is now capability-matrix driven, not a hard-coded resource name list. Baseline capture covers every `mutation_ready` Memory / Io / Scheduler capability.
- **PolicyEngine**: more proactive under Warming / Elevated / active workloads while remaining fail-closed on Idle and when context headroom is missing. Candidates are taken from the resource model.
- **MutationAuthority**: issues permits only for eligible `Candidate` plans; `ReduceIntervention` is hold/recovery-only and never starts a new write.

### Discovery
- Expanded VM tunables: `vm.min_free_kbytes`, `vm.dirty_expire_centisecs`, `vm.dirty_writeback_centisecs` in addition to swappiness / dirty ratios / vfs_cache_pressure.

### Safety (unchanged contract)
- Release default remains observe-only (`mutation_mode=observe`, `mutation_armed=false`).
- Journal → bounded write → read-back verify → rollback.
- Boot-loop guard and SAFE_MODE preserved.

### Context gate
- `ThermalGuard` and `Pressure` block new optimization writes. Recovery and rollback remain available through the controller's restoration path.

### Intent
The engine discovers what the device exposes, scores what is safe and useful to change, applies at most one verified mutation per epoch, measures outcome, and rolls back. Resource identity is not pre-selected by the packager.

## v2.0.1
- Release-candidate source package with observe-only defaults, ONNX thermal predictor, host tests, and safety contracts.

