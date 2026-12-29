<p align="center">
  <img src="docs/assets/coreflow-v6-banner.svg" width="100%" alt="CFAE System Framework / CoreFlow Engine">
</p>

<p align="center">
  <strong>Android 13+ (API 33+) · ARM64 · Zero-Profile Autonomous C++23 + Rust Daemon · 9-Brain Synaptic Cortex · Hybrid CFW2/ONNX Neural Engine · Monochrome Companion App &amp; WebUI · Root (Magisk / KernelSU / APatch) + Non-Root (Shizuku / AxManager)</strong>
</p>

<p align="center">
  <a href="https://github.com/mystivara-creator/CoreFlow-Engine/releases"><img src="https://img.shields.io/github/v/release/mystivara-creator/CoreFlow-Engine?label=Release&color=2563EB" alt="Latest Release"></a>
  <a href="https://github.com/mystivara-creator/CoreFlow-Engine/actions"><img src="https://img.shields.io/github/actions/workflow/status/mystivara-creator/CoreFlow-Engine/build.yml?label=Engine%20CI" alt="Engine CI"></a>
  <a href="https://github.com/mystivara-creator/CoreFlow-Engine/actions/workflows/build-apk.yml"><img src="https://img.shields.io/github/actions/workflow/status/mystivara-creator/CoreFlow-Engine/build-apk.yml?label=Companion%20APK" alt="Companion APK CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-CoreFlow%20CSAL%20v1.0-0F766E" alt="License"></a>
  <a href="https://sociabuzz.com/hylentzzbroo"><img src="https://img.shields.io/badge/Support%20on-SociaBuzz-76B82A?logo=buymeacoffee&logoColor=white" alt="Support on SociaBuzz"></a>
</p>

<p align="center">
  <a href="#end-to-end-architecture">Architecture</a> ·
  <a href="#hybrid-cfw2--onnx-neural-engine">Hybrid AI Engine</a> ·
  <a href="#companion-app--bundled-webui">Companion App</a> ·
  <a href="#offline--google-colab-training-pipeline">ML Training &amp; Colab</a> ·
  <a href="#source-tree-map">Source Tree</a> ·
  <a href="#documentation-hub">All Docs</a> ·
  <a href="#requirements--installation">Install</a> ·
  <a href="#support-the-project">Support</a>
</p>

---

## What is CoreFlow Engine?

**CFAE System Framework / CoreFlow Engine** is a **Zero-Profile Autonomous** hardware stability, thermal physics, and efficiency orchestration framework for Android.

Instead of forcing users to juggle manual profiles (`Balanced / Gaming / Battery`) or static kernel tweaks that fight OEM daemons, CoreFlow runs **one unified physics-driven autonomous loop** that adapts continuously to real measured demand:

- **Dual-Mode Operation (Root + Non-Root)**:
  - **Rooted Devices** (*Magisk / KernelSU / KernelSU-Next / APatch / SukiSU*): Native **C++23 + Rust** daemon (`coreflowd`, targeting `< 0.3%` idle CPU, `< 3 MB` RSS, and zero polling wakeups while the screen is off) orchestrating per-TID `UClamp`, EAS thermal-power pacing, GPU/memory-bus devfreq, ZRAM/MGLRU memory defense, UFS/eMMC I/O bursts, TCP congestion control, and hardware-safe Bypass & Smart Charging.
  - **Non-Root Devices** (*Shizuku / AxManager `UID 2000`*): Honest telemetry (Thermal HAL, battery, FPS), thermal-aware `cmd game mode` adaptation, standby bucket hygiene, App DNA profiling, and 1-tap ART `speed-profile` maintenance — without ever faking kernel-only controls.
- **Multi-SoC Fairness Across Silicon Vendors**: Zero hardcoded device lookup tables. Discovers and adapts across **Qualcomm Snapdragon**, **MediaTek Dimensity/Helio**, **Samsung Exynos**, and **Google Tensor**, including native **Umbrella Kernel** capability detection.
- **Minimal Escape Hatches Only**: 1-tap **Pause (OEM A/B Compare)** and per-app **Exclude (Stock OEM)**, backed by deterministic write-ahead rollback.

<p align="center">
  <img src="docs/assets/coreflow-v6-pillars.svg" width="100%" alt="CoreFlow Engineering Pillars">
</p>

---

## End-to-End Architecture

<p align="center">
  <img src="docs/assets/coreflow-v6-architecture.svg" width="100%" alt="CoreFlow Architecture Overview">
</p>

CoreFlow operates as a closed-loop, zero-allocation pipeline from live silicon discovery down to verified kernel actuation and user-facing telemetry:

### 1. Hardware Discovery (`CoreFlow Atlas` · `--atlas`)
Single-pass runtime topology and capability discovery with zero hardcoded SoC tables:
- **Compute & Interconnect**: EAS CPU clusters, OPP tables, available governors (`walt`, `sugov_ext`, `sched_pixel`, `schedutil`, etc.), GPU (`KGSL`, `Mali`/`Immortalis`, `MediaTek GED`, `Xclipse`, `PowerVR`), and memory-bus `devfreq` (`ddr`/`llcc`/`bwmon`, `devfreq_mif`/`int`/`dsu`/`bci`, `dvfsrc`/`emi`).
- **Memory, Storage & Network**: `ZRAM` compression algorithm & OEM `baseline_swappiness`, Linux `MGLRU`, `cgroup v2`, `PSI`, `/proc/vmstat` thrashing & `schedstat` runqueue sensors, UFS/eMMC block queues, and TCP congestion / qdisc stack (`bbr` + `fq`).
- **Display, Thermal & Power**: DRM DPMS screen state, live refresh rate & frame pacing, multi-zone thermal classification (`compute`, `skin`, `battery`, `board`) with self-healing watchdog rediscovery, and fail-closed charging control node probing.

### 2. 9-Brain Synaptic Cortex (`Central Cortex + 8 Specialist Ganglia`)
`coreflowd` arbitrates decisions through a deterministic, zero-heap-allocation neural control bus (`< 50 µs/tick`, zero wakeups during `ScreenOff`):
- **Brain 0 — Central Cortex**: Computes weighted cross-ganglion consensus (`dominantIntent`, `bottleneck`, `coherenceScore`, smooth headroom ceiling) and enforces **Absolute Physical Cross-Veto Laws** (unplugged battery vetoes automatic gaming bypass; non-game UI / `SkiaVK` blur / launchers / camera / media are vetoed from 3D Gaming; warm/hard thermal limits veto `performance` governor and speculative boosts; `ScreenOff` preserves 100% of CPUIdle C-states).
- **8 Specialist Ganglia**:
  1. **Context & Intent**: 7-neuron Bayesian log-odds evidence network (3D engine threads/libraries, Graphics API `Vulkan/GLES` vs `SkiaVK`, CPU×GPU load coherence, frame pacing, touch cadence, semantic inhibition, App DNA prior) with hysteretic temporal integration.
  2. **Thermal Physics**: Fused chassis/battery/SoC model, 10-second neural lookahead, high-ambient outdoor shift, and App DNA thermal foresight.
  3. **Compute & Scheduler**: CPU utilization, CPU PSI, `schedstat` runqueue delay, and starvation pressure.
  4. **Graphics & Frame Pacing**: GPU busy %, render pressure, `p99` deadline utilization, and App DNA natural FPS cap awareness (preventing wasted boost on naturally 60 FPS engines running on 90–144 Hz panels).
  5. **Memory & Compression**: Available RAM ratio, memory PSI, file refaults, direct-reclaim storms, and self-evaluation memory drift defense.
  6. **Storage & I/O**: I/O PSI and launch-burst asset supply demand.
  7. **Power & Longevity**: Live charger status, lithium-ion SOC safety floor (`20%` cutoff / `25%` resume hysteresis), and battery temperature.
  8. **Sovereign & Integrity**: Active calibration overlay, tamper event alertness, OEM contention awareness, and system health tracking.

### 3. Boot-Calm Sanctuary, Active Calibration Overlay, App DNA & Causal Verification
- **Boot-Calm Sanctuary & 1–2 Day Active Calibration Overlay**: On cold boot, `BootCalmSanctuary` waits ~30 seconds for OEM init (`perf-hal`, `mi_thermald`) to settle before capturing true factory baselines. Immediately afterward, full autonomous tuning activates while `SystemObservationLearner` runs as a non-blocking 24–48h calibration overlay (on fresh installs, version upgrades, or kernel/ROM changes) that characterizes device thermals, silicon EDP curves, memory patterns, and user habits, then graduates to continuous 6-hour self-audits and 15-minute drift self-correction.
- **Zero-Wear On-Device App DNA**: Learns each app's optimal UClamp bias, natural FPS ceiling, positive heating sensitivity (`°C/min`), and cost-to-gain efficiency weight in RAM — flushing atomically to flash only during `ScreenOff` when meaningful drift occurs.
- **Self-Verifying Causal Effectiveness**: Continuously measures before/after causal impact of tuning domains under matched load with confounder guards; ineffective domains auto-bypass cleanly and self-heal via periodic re-probing.

### 4. Thermal Physics, High-Ambient Shift & Smart Charging
- **Dual-Domain Thermal Fusion & Rust Control Core (`rust/`)**: Combines Android Thermal HAL with a composite chassis/battery/die RC thermal model, online silicon EDP knee calibration, OLS thermal velocity (`°C/min`), hysteretic PID, and slew-rate limiting.
- **Continuous 4-Stage Thermal Ladder**: Smoothly ramps headroom down across `38.5°C → 39.5°C → 40.5°C → 42.0°C` chassis limits (with automatic earlier engagement up to `1.5°C` when ambient temperature exceeds `35°C`) — zero step-cliffs and zero boundary chatter.
- **Smart Charging & CFJ4-Protected Bypass**: Tracks charging heat-rate (`°C/min`) for proactive thermal taper, optional gentle night trickle charging, charge ceiling (`80% / 85% / 90%`), and thermal-safety gaming bypass charging — strictly fail-closed when unplugged or at the 20% SOC floor.

### 5. Hybrid CFW2 + ONNX Neural Engine
See the full specification in [docs/architecture/CFW2_ONNX_NEURAL_ENGINE.md](docs/architecture/CFW2_ONNX_NEURAL_ENGINE.md).

| Tier | Engine | Footprint | Role |
|---|---|---|---|
| **Tier 1 (Optional Add-on)** | Dynamic ONNX Runtime C-API (`dlopen` on trusted root-owned paths + `/data/adb/coreflow/models/equilibrium.onnx`) | **`0 B` in module ZIP** | Live ONNX execution with startup dry-run self-test and 3-strike circuit breaker |
| **Tier 2 (Primary Native)** | **`CFW2` Micro-MLP** (`/data/adb/coreflow/models/equilibrium.cfw2`) + Online RLS/NLMS | **`1.7 KB` disk · `< 2 µs/tick`** | CRC32 & `O_NOFOLLOW` verified `10→16→12→3` FP32 network trained from real device diagnostics |
| **Tier 3 (Built-in Fallback)** | Embedded physics-calibrated `10→16→12→3` RLS-MLP | **Compiled in binary** | Always-available baseline adapting online per device |

- **Advisory-Only Contract**: Neural predictions (`aiPredicted10s`, `aiJankRisk`, `aiWorkloadClass`) are strictly bounded advisory inputs — they can never override OEM thermal ceilings, `CFJ4` allowlists, or hardware safety cutoffs.

### 6. Sovereign Control Plane (`CFJ4`, `ActiveTamperGuard` & OEM Co-op)
Every kernel and charging mutation passes through one audited write-ahead baseline journal (`CFJ4`):
- **Sovereign Tamper Guard**: Protects core equilibrium nodes (`swappiness`, CPU `scaling_governor`, TCP congestion control) with `0444` locking, Reclaim-First recovery, and circuit-breaker quarantine against external kernel tweakers — while cooperatively yielding via `OemCollaborationMap` whenever native OEM daemons (`perf-hal`, `mi_thermald`) legitimately own a node.
- **Guaranteed Rollback & Boot-Loop Protection**: Clean 1-tap restore on Pause/Exclude/Uninstall (`--recover-only`, `--rollback-baseline`) plus automatic `SAFE_MODE` protection against early boot crashes (see [SECURITY.md](SECURITY.md)).

---

## Companion App & Bundled WebUI

Works directly across **Magisk, KernelSU, KernelSU-Next, APatch, SukiSU**, and **Non-Root Shizuku / AxManager** — **no KsuWebUI or MMRL required** for the Companion App, while the bundled WebUI remains available as a zero-APK option.

- **Monochrome Industrial Design**: Clean Nothing-inspired monochrome aesthetic with high-contrast typography, flat cards, clear semantic status accents, and instant **English / Bahasa Indonesia** localization.
- **Home**: Live telemetry pills (`SoC Temp`, `Render`, `UClamp`, `Headroom`), temperature & headroom sparkline, autonomous regime card, System Observation progress & self-evaluation health card, 1-tap **Pause (A/B Compare)**, and quick **Bypass Charging** toggle (when hardware-supported).
- **Control Hub**: Per-cluster live EAS frequency & governor readout, GPU & thermal zones, Smart Charging & Bypass Charging controls, RAM/ZRAM & PSI stall telemetry, Graphics API inspector, Floating Real FPS HUD controls, and **2 Quick Settings Tiles** (*CoreFlow Auto ↔ Paused* + *Bypass Charging*).
- **Live AI Feed & `CFAE TELEMETRY LINK`**:
  - **9-Brain Synaptic Cortex** live consensus card (dominant intent, bottleneck, coherence %, active physical vetoes, and 8 specialist ganglia), **Thermal RC / Silicon EDP / Causal Verification** inspector, and live `DecisionEpisode` stream.
  - **On-Demand ARM64 ONNX NLU (`0 MB` background RAM)**: Lazy-loaded only while the console tab is open and closed on `ON_STOP`, providing Indonesian & English natural-language telemetry diagnostics and 1-tap session anomaly analysis.
- **Apps & App DNA**: Real app catalog with learned per-app UClamp bias, natural FPS cap, thermal sensitivity badges, automatic 3D game indicators, and per-app **Exclude (Stock OEM)** toggle.
- **Settings, Neural Model Manager & Self-Audit**: SAF `.cfw2` neural model importer (with client-side CRC32 verification), Device Health Self-Audit, Update Center, SAF profile export/import, privacy-safe `--diag` share sheet, CFJ4 journal inspector, and Emergency OEM Rollback.

---

## Offline & Google Colab Training Pipeline

All Python training utilities in [`tools/`](tools/) run on **pure Python 3 (zero external dependencies)** — no GPU needed, finishing in seconds locally or inside **Google Colab**:

```bash
git clone https://github.com/mystivara-creator/CoreFlow-Engine.git
cd CoreFlow-Engine

# 1. Train a personalized CFW2 model from exported coreflow-diag-*.json bundles
python3 tools/train_cfw2_from_diag.py \
  --diag coreflow-diag-1.json coreflow-diag-2.json \
  --epochs 120 --activation tanh \
  -o equilibrium.cfw2

# 2. Verify header, dimensions, weight bounds, and IEEE CRC32
python3 tools/onnx_to_cfw2.py --inspect equilibrium.cfw2

# 3. (Optional) Compile an external PyTorch/ONNX opset-13 10->16->12->3 MLP into CFW2
python3 tools/onnx_to_cfw2.py --from-onnx custom_model.onnx -o equilibrium.cfw2

# 4. (Optional) Verify or re-export Companion App ONNX NLU + Session Anomaly assets
python3 tools/train_companion_onnx.py --dry-run
```

Import the generated `equilibrium.cfw2` via **Companion App → Settings → Neural Model Manager** — `coreflowd` verifies CRC32/bounds and switches `aiBackend` to `cfw2-micro-mlp`.

---

## Source Tree Map

```text
CoreFlow-Engine/
├── src/                  # C++23 native daemon (coreflowd): daemon/, kernel/, v5/, v6/
├── include/coreflow/     # Public C++23 headers, config, thermal, synaptic, learning & neural contracts
├── rust/                 # Rust static core (PID, OLS thermal velocity, equilibrium, UClamp, orchestrator)
├── android/              # Kotlin + Jetpack Compose (Miuix) Companion App (Root + Shizuku/AxManager)
├── module/               # Magisk / KernelSU / APatch module scripts, service.sh, customize.sh, default.conf
├── webui/                # Bundled WebUI frontend (TypeScript + React + Vite, synced into module/webroot/)
├── tools/                # Pure-Python CFW2/ONNX trainers, compiler, Android NDK builder & CF-DVS validator
├── tests/                # Host C++/ASan/UBSan/TSan tests, Multi-SoC CF-Sim farm, CLI & lifecycle suites
├── config/               # Reference default configuration synced with module/system/etc/coreflow/default.conf
├── docs/                 # Architecture blueprints, security, design, tuning, device validation & audits
└── .github/workflows/    # CI/CD: Host C++, Sanitizers, Rust, WebUI, Module, ARM64 ZIP & Companion APK
```

---

## Documentation Hub

All version-specific release history lives in **[CHANGELOG.md](CHANGELOG.md)** and **[GitHub Releases](https://github.com/mystivara-creator/CoreFlow-Engine/releases)**. Technical references live in `docs/`:

### Core Governance
| Document | Description |
|---|---|
| [CHANGELOG.md](CHANGELOG.md) | Complete versioned release history and engineering milestones |
| [SECURITY.md](SECURITY.md) | Trust boundaries, root/SELinux model, CFJ4 recovery & safety guarantees |
| [LICENSE](LICENSE) | CoreFlow Community Source-Available License v1.0 |
| [NOTICE](NOTICE) | Third-party attribution and dependency notices |

### Architecture & Engineering Guides
| Document | Description |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | High-level system architecture and subsystem interactions |
| [docs/ARCHITECTURE_UNIFIED.md](docs/ARCHITECTURE_UNIFIED.md) | Unified runtime architecture: modular daemon, active calibration overlay, Multi-SoC parity & invariants |
| [docs/architecture/CFW2_ONNX_NEURAL_ENGINE.md](docs/architecture/CFW2_ONNX_NEURAL_ENGINE.md) | Hybrid 3-tier `CFW2` + ONNX Runtime spec, binary layout & Colab guide |
| [docs/DESIGN.md](docs/DESIGN.md) | Companion App & WebUI design language and Telemetry Honesty Contract |
| [docs/EQUILIBRIUM_BLUEPRINT.md](docs/EQUILIBRIUM_BLUEPRINT.md) | Thermal equilibrium, PID dynamics, and headroom control blueprint |
| [docs/TUNING.md](docs/TUNING.md) | Configuration keys and safe operational thresholds |
| [docs/P2D6_GENERIC_PROVIDER_AND_HAL_OWNERSHIP.md](docs/P2D6_GENERIC_PROVIDER_AND_HAL_OWNERSHIP.md) | Generic thermal/hardware providers and HAL ownership rules |

### Contracts, Audits & Validation
| Document | Description |
|---|---|
| [docs/architecture/CDDP_P0_CONTRACT.md](docs/architecture/CDDP_P0_CONTRACT.md) | CoreFlow Deterministic Daemon Protocol (CDDP) contract |
| [docs/architecture/DIRECT_ADAPTIVE_RUNTIME.md](docs/architecture/DIRECT_ADAPTIVE_RUNTIME.md) | Direct adaptive runtime control-loop architecture |
| [docs/architecture/OWNERSHIP_CONTENTION_RETRY.md](docs/architecture/OWNERSHIP_CONTENTION_RETRY.md) | OEM contention detection, backoff, and ownership retry semantics |
| [docs/audits/UNIFIED_MUTATION_OWNERSHIP_AUDIT.md](docs/audits/UNIFIED_MUTATION_OWNERSHIP_AUDIT.md) | Unified sysfs mutation ownership and rollback audit |
| [docs/DEVICE_TEST.md](docs/DEVICE_TEST.md) | On-device verification checklist and A/B benchmarking guide |
| [docs/DEVICE_VALIDATION_SUITE.md](docs/DEVICE_VALIDATION_SUITE.md) | CoreFlow Device Validation Suite (`CF-DVS`) protocol and pass criteria |
| [docs/schemas/cf-dvs-report.schema.json](docs/schemas/cf-dvs-report.schema.json) | JSON Schema for `CF-DVS` validation bundles |
| [docs/CI_AND_GITHUB_SETTINGS.md](docs/CI_AND_GITHUB_SETTINGS.md) | GitHub Actions CI gates, sanitizer builds, and release signing setup |

---

## Requirements & Installation

- **Device**: Android 13+ (**API 33+**, ARM64 / `arm64-v8a`)
- **Mode**:
  - **Root Mode**: Magisk, KernelSU, KernelSU-Next, APatch, or SukiSU
  - **Non-Root Mode**: Shizuku or AxManager (`UID 2000` ADB shell bridge)

### 1. Root Module (Full Kernel Orchestration)
1. Download the latest **`CFAE-System-Framework-*-arm64.zip`** from [GitHub Releases](https://github.com/mystivara-creator/CoreFlow-Engine/releases).
2. Flash in **KernelSU / KernelSU-Next / APatch / Magisk** (supports atomic hot-upgrade and automatic conflicting-module safety checks).
3. Reboot once on first install.

### 2. CoreFlow Companion App (Recommended for Root & Required for Non-Root)
1. Download the latest **`CoreFlow-Companion-*-release.apk`** from [GitHub Releases](https://github.com/mystivara-creator/CoreFlow-Engine/releases).
2. Install and grant either **Root** access or **Shizuku / AxManager** permission.
3. *(Root alternative)* Open the bundled **WebUI** directly inside KernelSU / APatch (or via KsuWebUI / MMRL on Magisk).

---

## Native CLI Reference

```sh
coreflowd --status            # Live JSON telemetry (9-Brain Cortex, thermal, clusters, episodes)
coreflowd --atlas             # Full capability-driven hardware & kernel Atlas JSON
coreflowd --episodes          # Recent verified decision episodes
coreflowd --journal           # Inspect CFJ4 baseline rollback journal
coreflowd --diag              # One-shot privacy-safe diagnostic bundle
coreflowd --recover-only      # Replay pending same-boot CFJ4 journal without starting daemon
coreflowd --set-config key=v  # Atomic configuration update + live SIGHUP reload
coreflowd --learning-skip     # Finalize 1–2 day calibration overlay & enter 6h self-evaluation
coreflowd --learning-restart  # Reset learned maps & restart 1–2 day active calibration overlay
coreflowd --rollback-baseline # Stop daemon & restore every modified kernel node to captured baseline
sh action.sh clear-safety     # Clear boot-loop SAFE_MODE/disable markers & reset boot_attempts
```

### Local Host Build & Verification
```sh
cmake -S . -B build-host -DCMAKE_BUILD_TYPE=Release
cmake --build build-host -j
ctest --test-dir build-host --output-on-failure
cargo clippy --manifest-path rust/Cargo.toml --all-targets -- -D warnings
```

---

## Support the Project

CoreFlow Engine & Companion App are built independently with heavy focus on real-hardware testing, kernel safety, and zero-bloat engineering. If CoreFlow helps your daily driver stay cooler, smoother, and longer-lasting, you can support ongoing development directly via **SociaBuzz**:

<p align="center">
  <a href="https://sociabuzz.com/hylentzzbroo">
    <img src="https://img.shields.io/badge/Support%20Creator%20via-SociaBuzz%20(%40hylentzzbroo)-76B82A?style=for-the-badge&logo=buymeacoffee&logoColor=white" alt="Support on SociaBuzz">
  </a>
</p>

- Direct link: **https://sociabuzz.com/hylentzzbroo**

---

## Creator & AI Engineering Credits

- **Creator & Maintainer**: **[Mystivara Creator](https://github.com/mystivara-creator)** (`@mystivara-creator`)
- **Powered By · AI & Platform Partners**:
  - **Claude** (*Anthropic*) — Systems architecture & hardening
  - **ChatGPT** (*OpenAI*) — Prototyping & ideation
  - **Gemini** (*Google DeepMind*) — Native C++/Rust engine, Hybrid CFW2/ONNX AI & Miuix Compose engineering
  - **GitHub** — Actions CI/CD, ARM64 NDK builds & release hosting

---

## License

CoreFlow Engine & CoreFlow Companion are distributed under the **[CoreFlow Community Source-Available License v1.0](LICENSE)**:
- **Free & transparent**: You are welcome to download, use personally, inspect, audit, and learn from the entire codebase.
- **Respect authorship**: Please do not rebrand, resell, or redistribute modified forks/binaries as your own work without prior permission from `@mystivara-creator`.
