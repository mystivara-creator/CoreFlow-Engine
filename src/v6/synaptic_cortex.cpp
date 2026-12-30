/**
 * @file synaptic_cortex.cpp
 * @brief CoreFlow v6.2.4 — 9-Brain Octopus Architecture Implementation.
 * @license Apache-2.0
 */
#include "coreflow/v6/synaptic_cortex.hpp"

#include <algorithm>
#include <cmath>

namespace coreflow::v6 {

namespace {

constexpr size_t gidx(GanglionId id) noexcept {
    return static_cast<size_t>(id);
}

inline double clamp01(double v) noexcept {
    if (!std::isfinite(v)) return 0.0;
    return std::clamp(v, 0.0, 1.0);
}

inline double sigmoid(double x) noexcept {
    if (!std::isfinite(x)) return 0.0;
    const double c = std::clamp(x, -12.0, 12.0);
    return 1.0 / (1.0 + std::exp(-c));
}

} // namespace

const char* SynapticCortex::ganglion_name(GanglionId id) noexcept {
    switch (id) {
        case GanglionId::Context: return "context";
        case GanglionId::Thermal: return "thermal";
        case GanglionId::Compute: return "compute";
        case GanglionId::Graphics: return "graphics";
        case GanglionId::Memory: return "memory";
        case GanglionId::Storage: return "storage";
        case GanglionId::Power: return "power";
        case GanglionId::Sovereign: return "sovereign";
        case GanglionId::Count: break;
    }
    return "unknown";
}

const char* SynapticCortex::intent_name(CortexIntent intent) noexcept {
    switch (intent) {
        case CortexIntent::IdleEquilibrium: return "idle_equilibrium";
        case CortexIntent::InteractiveUi: return "interactive_ui";
        case CortexIntent::LaunchBurst: return "launch_burst";
        case CortexIntent::MediaPlayback: return "media_playback";
        case CortexIntent::CameraCapture: return "camera_capture";
        case CortexIntent::Gaming3D: return "gaming_3d";
        case CortexIntent::MemoryDefense: return "memory_defense";
        case CortexIntent::ThermalGuard: return "thermal_guard";
        case CortexIntent::ThermalEmergency: return "thermal_emergency";
        case CortexIntent::Observing: return "observing";
        case CortexIntent::Excluded: return "excluded";
        case CortexIntent::ScreenOff: return "screen_off";
    }
    return "idle_equilibrium";
}

const char* SynapticCortex::bottleneck_name(WorkloadBottleneck b) noexcept {
    switch (b) {
        case WorkloadBottleneck::None: return "none";
        case WorkloadBottleneck::GpuBound: return "gpu_bound";
        case WorkloadBottleneck::CpuStarved: return "cpu_starved";
        case WorkloadBottleneck::MemoryBound: return "memory_bound";
        case WorkloadBottleneck::IoBound: return "io_bound";
        case WorkloadBottleneck::ThermalLimited: return "thermal_limited";
    }
    return "none";
}

void SynapticCortex::reset() noexcept {
    bus_ = SynapticBusSnapshot{};
    last_fg_pid_ = 0;
    last_fg_pkg_.clear();
    last_belief_step_ms_ = 0;
    gaming_belief_ = 0.0;
    gaming_latched_ = false;
    soc_floor_latched_ = false;
}

void SynapticCortex::notify_foreground_change(int32_t pid, std::string_view pkg) noexcept {
    if (pid == last_fg_pid_ && pkg == last_fg_pkg_) return;
    last_fg_pid_ = pid;
    last_fg_pkg_.assign(pkg.data(), pkg.size());
    gaming_belief_ = 0.0;
    gaming_latched_ = false;
    last_belief_step_ms_ = 0;
    bus_.context_belief.gaming_prob = 0.0;
    bus_.context_belief.gaming_latched = false;
    bus_.consensus.allow_gaming_mode = false;
    bus_.consensus.allow_performance_governor = false;
}

void SynapticCortex::eval_context_ganglion(const CortexSensorFrame& f) noexcept {
    auto& sig = bus_.ganglia[gidx(GanglionId::Context)];
    sig = GanglionSignal{};
    auto& belief = bus_.context_belief;
    belief.neurons = ContextNeuronActivations{};

    // Foreground switch or ScreenOff/Excluded immediately resets temporal gaming belief.
    const bool fg_changed =
        (f.foreground_pid != last_fg_pid_) ||
        (f.foreground_package != last_fg_pkg_);
    if (fg_changed) {
        last_fg_pid_ = f.foreground_pid;
        last_fg_pkg_.assign(f.foreground_package.data(), f.foreground_package.size());
        gaming_belief_ = 0.0;
        gaming_latched_ = false;
        last_belief_step_ms_ = 0;
    }

    if (f.screen_off) {
        gaming_belief_ = 0.0;
        gaming_latched_ = false;
        last_belief_step_ms_ = 0;
        belief.gaming_prob = 0.0;
        belief.interactive_prob = 0.0;
        belief.media_prob = 0.0;
        belief.camera_prob = 0.0;
        belief.idle_prob = 1.0;
        belief.gaming_latched = false;
        sig.inhibitory = 1.0;
        sig.confidence = 1.0;
        sig.veto_mask = CortexVeto::kScreenOff | CortexVeto::kNonGameWorkload;
        return;
    }

    if (f.app_excluded) {
        gaming_belief_ = 0.0;
        gaming_latched_ = false;
        belief.gaming_prob = 0.0;
        belief.interactive_prob = 0.0;
        belief.media_prob = 0.0;
        belief.camera_prob = 0.0;
        belief.idle_prob = 1.0;
        belief.gaming_latched = false;
        sig.inhibitory = 1.0;
        sig.confidence = 1.0;
        sig.veto_mask = CortexVeto::kAppExcluded | CortexVeto::kNonGameWorkload;
        return;
    }

    const bool fast_3d = f.has_game_thread;
    const bool is_launcher = v5::ContextEngine::is_system_launcher_package(f.foreground_package);
    const bool is_utility = v5::ContextEngine::is_non_game_utility_package(f.foreground_package);
    const bool is_cam = f.is_camera_app || v5::ContextEngine::is_camera_package(f.foreground_package);
    const bool is_skia_ui = (f.graphics_api == v5::ForegroundGraphicsApi::SkiaVk);

    // Hard non-game workload veto: empty foreground, camera, launcher, pure media,
    // known utility/UI apps, OR SkiaVK HWUI renderer without a verified 3D game engine thread.
    const bool hard_non_game =
        f.foreground_package.empty() ||
        is_cam ||
        is_launcher ||
        (!fast_3d && (f.has_media_thread || is_utility || is_skia_ui));

    if (hard_non_game) {
        gaming_belief_ = 0.0;
        gaming_latched_ = false;
        belief.neurons.semantic_inhibit = -4.0;
        if (is_skia_ui && !fast_3d) belief.neurons.graphics_api = -2.6;
        belief.neurons.total_log_odds = -6.0;
        belief.neurons.instant_prob = 0.0;
        sig.veto_mask |= CortexVeto::kNonGameWorkload;
    } else {
        auto& n = belief.neurons;

        // Neuron 1: Verified 3D Engine Signature (Unity/UE4/VulkanThread/EmuThread/etc.)
        n.engine_3d = fast_3d ? 2.8 : -1.5;

        // Neuron 2: Graphics Pipeline API (Native Vulkan/ANGLE/GLES vs SkiaVK UI)
        switch (f.graphics_api) {
            case v5::ForegroundGraphicsApi::Vulkan:
            case v5::ForegroundGraphicsApi::AngleVulkan:
                n.graphics_api = 1.5;
                break;
            case v5::ForegroundGraphicsApi::OpenGles:
                n.graphics_api = (f.gpu_busy_pct >= 45.0) ? 0.9 : 0.2;
                break;
            case v5::ForegroundGraphicsApi::SkiaVk:
                n.graphics_api = fast_3d ? 0.0 : -2.6;
                break;
            case v5::ForegroundGraphicsApi::Unknown:
                n.graphics_api = 0.0;
                break;
        }

        // Neuron 3: CPU x GPU Load Coherence (real 3D games drive coherent CPU + GPU;
        // UI blur/compositor spikes drive GPU high with low CPU).
        const bool has_gpu = (f.gpu_busy_pct >= 0.0);
        const double gpu = has_gpu ? std::clamp(f.gpu_busy_pct, 0.0, 100.0) : 0.0;
        const double cpu = f.cpu_util_valid ? std::clamp(f.cpu_util_pct, 0.0, 100.0) : -1.0;

        if (fast_3d) {
            if ((has_gpu && gpu >= 38.0) || (cpu >= 42.0)) {
                n.load_coherence = 1.6;
            } else if ((!has_gpu || gpu < 20.0) && (cpu < 0.0 || cpu < 25.0)) {
                // Idle game lobby / pause screen: must outweigh engine_3d (+2.8) + Vulkan (+1.5)
                // even on devices without frame_pacing_verified so belief cleanly decays below 0.36.
                n.load_coherence = -5.6;
            } else {
                n.load_coherence = -2.2;
            }
        } else {
            if (has_gpu && gpu >= 65.0) {
                if (cpu < 0.0 || cpu >= 32.0) {
                    n.load_coherence = 2.4; // Strong coherent GPU + CPU load
                } else if (cpu < 24.0) {
                    // Classic GPU-only UI blur / animated canvas with idle CPU -> inhibit!
                    n.load_coherence = -1.6;
                } else {
                    n.load_coherence = 0.5;
                }
            } else if (has_gpu && gpu >= 52.0 && cpu >= 48.0) {
                n.load_coherence = 2.0; // Balanced heavy 3D workload
            } else if (!has_gpu || gpu < 28.0) {
                n.load_coherence = -2.8;
            } else {
                n.load_coherence = -0.8;
            }
        }

        // Neuron 4: Frame Pacing & Render Pressure Regularity
        if (f.frame_pacing_verified) {
            const bool active_fps = (f.measured_fps >= 24.0);
            const bool heavy_render = (f.render_pressure >= 0.52) ||
                                      (f.p99_deadline_util >= 0.62);
            if (active_fps && heavy_render) {
                n.frame_pacing = 0.9;
            } else if (f.measured_fps < 15.0 && f.render_pressure < 0.22) {
                n.frame_pacing = -1.5; // Static UI screen
            }
        } else if (f.render_pressure >= 0.65) {
            n.frame_pacing = 0.5;
        }

        // Neuron 5: Touch / Interaction Cadence
        if (f.touch_active || f.ms_since_last_touch <= 8000ULL) {
            n.touch_rhythm = 0.35;
        } else if (!fast_3d && f.ms_since_last_touch >= 20000ULL) {
            // Unattended static/animated screen with no 3D game engine thread -> inhibit
            n.touch_rhythm = -0.9;
        }

        // Neuron 6: Semantic Inhibition (0 here since hard_non_game is false)
        n.semantic_inhibit = 0.0;

        // Neuron 7: Historical App DNA Prior (learned over time on this device)
        if (f.app_dna_samples >= 20U) {
            if (!fast_3d && f.app_dna_efficiency_weight >= 1.10 && f.app_dna_bias <= 0.82) {
                // Historically light, cool UI/utility app
                n.app_dna_prior = -1.1;
            } else if (f.app_dna_bias >= 1.05 && f.app_dna_thermal_cpm >= 1.5) {
                // Historically heavy, warm 3D workload
                n.app_dna_prior = 0.8;
            }
        }

        n.total_log_odds = n.engine_3d + n.graphics_api + n.load_coherence +
                           n.frame_pacing + n.touch_rhythm + n.semantic_inhibit +
                           n.app_dna_prior;
        n.instant_prob = sigmoid(n.total_log_odds);

        // Rate-limited asymmetric temporal leaky integrator (>= 750 ms per step)
        const bool step_ready =
            (last_belief_step_ms_ == 0U) ||
            (f.now_ms >= last_belief_step_ms_ + 750ULL) ||
            (f.now_ms < last_belief_step_ms_);
        if (step_ready) {
            last_belief_step_ms_ = f.now_ms;
            if (n.instant_prob >= gaming_belief_) {
                const double alpha_up = fast_3d ? 0.58 : 0.28;
                gaming_belief_ += alpha_up * (n.instant_prob - gaming_belief_);
            } else {
                const double alpha_down = 0.32;
                gaming_belief_ += alpha_down * (n.instant_prob - gaming_belief_);
            }
            gaming_belief_ = clamp01(gaming_belief_);

            const double latch_enter = fast_3d ? 0.70 : 0.76;
            const double latch_exit = 0.36;
            if (!gaming_latched_ && gaming_belief_ >= latch_enter) {
                gaming_latched_ = true;
            } else if (gaming_latched_ && gaming_belief_ <= latch_exit) {
                gaming_latched_ = false;
            }
        }
    }

    // Compute normalized multi-class posterior beliefs for telemetry & downstream ganglia
    belief.gaming_prob = clamp01(gaming_belief_);
    belief.gaming_latched = gaming_latched_;
    belief.camera_prob = is_cam ? 0.95 : 0.0;
    belief.media_prob = (!is_cam && f.has_media_thread && !gaming_latched_) ? 0.88 : 0.0;
    const double ui_activity = clamp01(
        (f.touch_active ? 0.65 : 0.0) +
        (f.launch_burst_active ? 0.75 : 0.0) +
        (f.cpu_util_valid ? std::clamp((f.cpu_util_pct - 20.0) / 50.0, 0.0, 0.55) : 0.0) +
        std::clamp(f.render_pressure * 0.45, 0.0, 0.45));
    belief.interactive_prob = (gaming_latched_ || is_cam) ? 0.15 : ui_activity;
    const double peak_active = std::max({belief.gaming_prob, belief.camera_prob,
                                         belief.media_prob, belief.interactive_prob});
    belief.idle_prob = clamp01(1.0 - peak_active);

    // Emit Brain 1 Synaptic Signal
    sig.excitatory = clamp01(std::max({
        belief.gaming_prob,
        f.launch_burst_active ? 0.90 : 0.0,
        belief.camera_prob * 0.85,
        belief.interactive_prob * 0.65,
    }));
    sig.inhibitory = hard_non_game ? 0.65 : clamp01(belief.idle_prob * 0.60);
    sig.confidence = (f.gpu_busy_pct >= 0.0 || f.cpu_util_valid || fast_3d || hard_non_game) ? 0.92 : 0.55;
    sig.state_code = gaming_latched_ ? 3U : (is_cam ? 4U : (f.has_media_thread ? 2U : (f.touch_active ? 1U : 0U)));
}

void SynapticCortex::eval_thermal_ganglion(const CortexSensorFrame& f) noexcept {
    auto& sig = bus_.ganglia[gidx(GanglionId::Thermal)];
    sig = GanglionSignal{};

    const double chassis_c = (f.effective_chassis_c > 0.0)
        ? f.effective_chassis_c
        : (f.battery_temp_c > 0.0 ? f.battery_temp_c : -1.0);
    // High-ambient outdoor shift (up to 1.5C earlier braking when ambient > 35C)
    const double ambient_shift = (std::isfinite(f.ambient_c) && f.ambient_c > 35.0)
        ? std::clamp((f.ambient_c - 35.0) * 0.30, 0.0, 1.5)
        : 0.0;
    const double eff_chassis = (chassis_c > 0.0) ? (chassis_c + ambient_shift) : -1.0;

    double brake = 0.0;
    if (f.thermal_emergency) {
        brake = 1.0;
        sig.veto_mask |= (CortexVeto::kThermalHard | CortexVeto::kThermalWarm);
        sig.state_code = 4U;
    } else if (f.thermal_guard || (eff_chassis >= 42.0)) {
        brake = 0.90;
        sig.veto_mask |= (CortexVeto::kThermalHard | CortexVeto::kThermalWarm);
        sig.state_code = 3U;
    } else if (eff_chassis >= 40.5) {
        // C0 smooth ramp 0.68 -> 0.90 across [40.5 .. 42.0]
        const double t = std::clamp((eff_chassis - 40.5) / 1.5, 0.0, 1.0);
        brake = 0.68 + t * (0.90 - 0.68);
        sig.veto_mask |= CortexVeto::kThermalWarm;
        sig.state_code = 2U;
    } else if (eff_chassis >= 39.5) {
        // C0 smooth ramp 0.45 -> 0.68 across [39.5 .. 40.5]
        const double t = std::clamp((eff_chassis - 39.5) / 1.0, 0.0, 1.0);
        brake = 0.45 + t * (0.68 - 0.45);
        sig.veto_mask |= CortexVeto::kThermalWarm;
        sig.state_code = 2U;
    } else if (eff_chassis >= 38.0) {
        // C0 smooth ramp 0.22 -> 0.45 across [38.0 .. 39.5]
        const double t = std::clamp((eff_chassis - 38.0) / 1.5, 0.0, 1.0);
        brake = 0.22 + t * (0.45 - 0.22);
        sig.veto_mask |= CortexVeto::kThermalWarm;
        sig.state_code = 1U;
    } else if (eff_chassis >= 37.0) {
        // Gentle pre-warm lead-in 0.00 -> 0.22 across [37.0 .. 38.0] (no veto asserted yet)
        const double t = std::clamp((eff_chassis - 37.0) / 1.0, 0.0, 1.0);
        brake = t * 0.22;
        sig.state_code = 0U;
    }

    // Fuse 10s RLS-MLP predictive lookahead & thermal velocity
    if (f.ai_confidence >= 0.55 && f.ai_predicted_10s > 72.0) {
        brake = std::max(brake, clamp01((f.ai_predicted_10s - 72.0) / 28.0) * 0.75);
    }
    if (f.thermal_velocity_cpm > 0.8 && eff_chassis >= 37.5) {
        brake = clamp01(brake + std::clamp((f.thermal_velocity_cpm - 0.8) * 0.12, 0.0, 0.25));
    }
    // App DNA v3 proactive thermal foresight: for committed apps (>= 15 samples) with proven
    // heating sensitivity (>= 1.2 C/min), smoothly ramp anticipatory braking across 36.5..37.5C.
    if (f.app_dna_samples >= 15U && f.app_dna_thermal_cpm >= 1.2 && eff_chassis > 36.5) {
        const double warm_ramp = std::clamp((eff_chassis - 36.5) / 1.0, 0.0, 1.0);
        const double dna_lead = std::clamp((f.app_dna_thermal_cpm - 1.2) * 0.08, 0.0, 0.14) * warm_ramp;
        brake = clamp01(brake + dna_lead);
    }
    // SystemObservationLearner self-evaluation thermal drift defense (post-observation only)
    if (f.thermal_drift_detected && !f.observing_or_paused) {
        brake = clamp01(brake + 0.10);
    }

    sig.excitatory = 0.0; // Thermal ganglion is purely protective/inhibitory
    sig.inhibitory = clamp01(brake);
    sig.confidence = (chassis_c > 0.0 || f.soc_temp_c > 0.0) ? 0.95 : 0.40;
}

void SynapticCortex::eval_compute_ganglion(const CortexSensorFrame& f) noexcept {
    auto& sig = bus_.ganglia[gidx(GanglionId::Compute)];
    sig = GanglionSignal{};
    if (f.screen_off) return;

    const double cpu_norm = f.cpu_util_valid ? clamp01(f.cpu_util_pct / 85.0) : 0.0;
    const double psi_norm = f.cpu_psi_valid ? clamp01(f.cpu_psi / 35.0) : 0.0;
    const double rq_norm = clamp01(f.runqueue_delay_ms / 8.0);
    const double starv_norm = clamp01(f.starvation_pressure);

    sig.excitatory = clamp01(0.35 * cpu_norm + 0.25 * psi_norm + 0.25 * rq_norm + 0.15 * starv_norm);
    sig.inhibitory = (cpu_norm < 0.15 && psi_norm < 0.05 && rq_norm < 0.10) ? 0.35 : 0.0;
    sig.confidence = (f.cpu_util_valid || f.cpu_psi_valid) ? 0.90 : 0.40;
    sig.state_code = (rq_norm >= 0.50 || starv_norm >= 0.50) ? 2U : (cpu_norm >= 0.55 ? 1U : 0U);
}

void SynapticCortex::eval_graphics_ganglion(const CortexSensorFrame& f) noexcept {
    auto& sig = bus_.ganglia[gidx(GanglionId::Graphics)];
    sig = GanglionSignal{};
    if (f.screen_off) return;

    const double gpu_norm = (f.gpu_busy_pct >= 0.0) ? clamp01(f.gpu_busy_pct / 90.0) : 0.0;
    const double p99_norm_raw = (f.p99_deadline_util >= 0.0) ? clamp01(f.p99_deadline_util / 1.15) : 0.0;
    // App DNA v3 natural FPS cap awareness: when a committed app (>= 15 samples) has a learned
    // 24..65 FPS cap (e.g. 60 FPS game on a 120 Hz panel) and is smoothly meeting >= 94% of that
    // ceiling with < 3% jank, dampen panel-Hz p99 over-excitation so Brain 4 does not chase unreachable FPS.
    const bool meeting_natural_cap =
        (f.app_dna_samples >= 15U) &&
        (f.app_dna_natural_fps_cap >= 24.0 && f.app_dna_natural_fps_cap <= 65.0) &&
        (f.measured_fps >= f.app_dna_natural_fps_cap * 0.94) &&
        (f.jank_ratio >= 0.0 && f.jank_ratio < 0.03);
    const double p99_norm = meeting_natural_cap ? (p99_norm_raw * 0.65) : p99_norm_raw;
    const double rp_norm = clamp01(f.render_pressure);
    const double jank_norm = (f.jank_ratio >= 0.0) ? clamp01(f.jank_ratio * 3.0) : 0.0;

    sig.excitatory = clamp01(std::max({
        0.45 * gpu_norm + 0.35 * rp_norm + 0.20 * p99_norm,
        p99_norm * 0.90,
        jank_norm * 0.80,
    }));
    sig.inhibitory = (gpu_norm < 0.15 && rp_norm < 0.15) ? 0.30 : 0.0;
    sig.confidence = (f.gpu_busy_pct >= 0.0 || f.frame_pacing_verified) ? 0.90 : 0.45;
    sig.state_code = (p99_norm >= 0.78 || jank_norm >= 0.30) ? 2U : (gpu_norm >= 0.60 ? 1U : 0U);
}

void SynapticCortex::eval_memory_ganglion(const CortexSensorFrame& f) noexcept {
    auto& sig = bus_.ganglia[gidx(GanglionId::Memory)];
    sig = GanglionSignal{};
    if (f.screen_off) return;

    const double scarcity = clamp01((0.35 - f.avail_ram_ratio) / 0.25);
    const double psi_norm = clamp01(f.mem_psi / 25.0);
    const double thrash = clamp01(f.thrashing_pressure);
    const bool storm = f.direct_reclaim_storm || f.mem_psi >= 15.0 || f.avail_ram_ratio < 0.15;
    const bool drift_defense = f.memory_drift_detected && !f.observing_or_paused;

    sig.excitatory = clamp01(std::max({scarcity, psi_norm, thrash}));
    sig.inhibitory = storm ? 0.85 : clamp01(thrash * 0.50);
    if (drift_defense) {
        sig.inhibitory = std::max(sig.inhibitory, 0.55);
    }
    if (storm) {
        sig.veto_mask |= CortexVeto::kMemoryStorm;
    }
    sig.confidence = 0.88;
    sig.state_code = storm ? 2U : ((sig.excitatory >= 0.45 || drift_defense) ? 1U : 0U);
}

void SynapticCortex::eval_storage_ganglion(const CortexSensorFrame& f) noexcept {
    auto& sig = bus_.ganglia[gidx(GanglionId::Storage)];
    sig = GanglionSignal{};
    if (f.screen_off) return;

    const double io_norm = clamp01(f.io_psi / 25.0);
    sig.excitatory = clamp01(std::max(io_norm, f.launch_burst_active ? 0.85 : 0.0));
    sig.inhibitory = 0.0;
    sig.confidence = 0.80;
    sig.state_code = f.launch_burst_active ? 2U : (io_norm >= 0.40 ? 1U : 0U);
}

void SynapticCortex::eval_power_ganglion(const CortexSensorFrame& f) noexcept {
    auto& sig = bus_.ganglia[gidx(GanglionId::Power)];
    sig = GanglionSignal{};

    const bool cell_degraded = f.cell_degraded_shield || f.voltage_sag_active;
    const int soc_cutoff = cell_degraded ? 30 : 20;
    const int soc_resume = cell_degraded ? 35 : 25;

    // Lithium-ion SOC safety floor with 20%/25% hysteresis (raised to 30%/35% when cell is degraded)
    if (f.battery_available) {
        if (f.battery_capacity_pct <= soc_cutoff) {
            soc_floor_latched_ = true;
        } else if (soc_floor_latched_ && f.battery_capacity_pct >= soc_resume) {
            soc_floor_latched_ = false;
        }
    }

    // Absolute Unplugged Veto: if running on battery ("Discharging"), auto bypass is IMPOSSIBLE.
    // Note: while bypass is already active on a plugged cable, kernels report "Not charging"
    // (charging=false AND discharging=false), so only active "Discharging" or missing charger triggers veto.
    const bool charger_present = f.charging || (!f.discharging && f.bypass_currently_active);
    if (!f.battery_available || f.discharging || !charger_present) {
        sig.veto_mask |= CortexVeto::kUnplugged;
    }
    if (soc_floor_latched_ || f.low_battery_eco) {
        sig.veto_mask |= CortexVeto::kLowSocFloor;
    }
    if (cell_degraded) {
        sig.veto_mask |= CortexVeto::kCellDegraded;
    }

    sig.excitatory = (f.charging && f.battery_temp_c >= (cell_degraded ? 36.5 : 39.5)) ? 0.85 : 0.0;
    const double cell_brake = f.voltage_sag_active ? 0.80 : (f.cell_degraded_shield ? 0.65 : 0.0);
    sig.inhibitory = clamp01(std::max(
        cell_brake,
        (f.low_battery_eco ? 0.55 : 0.0) +
        (soc_floor_latched_ ? 0.35 : 0.0)));
    sig.confidence = f.battery_available ? 0.98 : 0.25;
    sig.state_code = cell_degraded ? 3U : (f.charging ? 2U : (f.low_battery_eco ? 1U : 0U));
}

void SynapticCortex::eval_sovereign_ganglion(const CortexSensorFrame& f) noexcept {
    auto& sig = bus_.ganglia[gidx(GanglionId::Sovereign)];
    sig = GanglionSignal{};

    if (f.observing_or_paused) {
        sig.veto_mask |= CortexVeto::kObserving;
        sig.inhibitory = 1.0;
        sig.confidence = 1.0;
        sig.state_code = 1U;
        return;
    }

    const double contention_drag = clamp01(static_cast<double>(f.contended_nodes) * 0.15);
    const double health_drag = (f.system_health_score < 70U)
        ? std::clamp(static_cast<double>(70U - f.system_health_score) / 100.0, 0.0, 0.20)
        : 0.0;
    sig.excitatory = (f.total_tamper_events > 0U) ? 0.40 : 0.0;
    sig.inhibitory = clamp01(contention_drag + health_drag);
    sig.confidence = (f.guarded_nodes > 0U || f.causal_effective_count > 0U) ? 0.98 : 0.85;
    sig.state_code = (f.total_tamper_events > 0U) ? 2U : ((f.guarded_nodes > 0U) ? 3U : 0U);
}

void SynapticCortex::arbitrate_central_cortex(const CortexSensorFrame& f) noexcept {
    auto& c = bus_.consensus;
    c = CortexConsensus{};

    uint32_t combined_vetoes = 0U;
    for (const auto& g : bus_.ganglia) {
        combined_vetoes |= g.veto_mask;
    }
    c.veto_mask = combined_vetoes;

    const auto& g_ctx = bus_.ganglia[gidx(GanglionId::Context)];
    const auto& g_thm = bus_.ganglia[gidx(GanglionId::Thermal)];
    const auto& g_cpu = bus_.ganglia[gidx(GanglionId::Compute)];
    const auto& g_gfx = bus_.ganglia[gidx(GanglionId::Graphics)];
    const auto& g_mem = bus_.ganglia[gidx(GanglionId::Memory)];
    const auto& g_io  = bus_.ganglia[gidx(GanglionId::Storage)];
    const auto& g_pwr = bus_.ganglia[gidx(GanglionId::Power)];
    const auto& g_sov = bus_.ganglia[gidx(GanglionId::Sovereign)];

    // Weighted cross-ganglion excitation vs inhibition balance
    c.net_excitation = clamp01(
        0.30 * g_ctx.excitatory +
        0.25 * g_gfx.excitatory +
        0.22 * g_cpu.excitatory +
        0.13 * g_mem.excitatory +
        0.10 * g_io.excitatory);
    c.net_inhibition = clamp01(std::max({
        g_thm.inhibitory,
        g_sov.inhibitory,
        0.65 * g_pwr.inhibitory + 0.35 * g_mem.inhibitory,
    }));

    // Cross-ganglion coherence: detects contradiction (e.g. Graphics excited by UI blur
    // while Context asserts non-game veto, or Compute excited while Thermal hard-braking).
    double conflict = 0.0;
    if ((combined_vetoes & CortexVeto::kNonGameWorkload) != 0U && g_gfx.excitatory > 0.55) {
        conflict += 0.35 * g_gfx.excitatory;
    }
    if ((combined_vetoes & CortexVeto::kThermalHard) != 0U && c.net_excitation > 0.50) {
        conflict += 0.35 * c.net_excitation;
    }
    c.coherence_score = clamp01(1.0 - conflict);

    // Absolute Physical Cross-Veto Arbitration
    const bool screen_off = (combined_vetoes & CortexVeto::kScreenOff) != 0U;
    const bool excluded = (combined_vetoes & CortexVeto::kAppExcluded) != 0U;
    const bool observing = (combined_vetoes & CortexVeto::kObserving) != 0U;
    const bool thermal_hard = (combined_vetoes & CortexVeto::kThermalHard) != 0U;
    const bool thermal_warm = (combined_vetoes & CortexVeto::kThermalWarm) != 0U;
    const bool unplugged = (combined_vetoes & CortexVeto::kUnplugged) != 0U;
    const bool low_soc = (combined_vetoes & CortexVeto::kLowSocFloor) != 0U;
    const bool non_game = (combined_vetoes & CortexVeto::kNonGameWorkload) != 0U;
    const bool mem_storm = (combined_vetoes & CortexVeto::kMemoryStorm) != 0U;
    const bool cell_degraded = (combined_vetoes & CortexVeto::kCellDegraded) != 0U;

    c.allow_gaming_mode =
        !screen_off && !excluded && !non_game && bus_.context_belief.gaming_latched;

    const bool meeting_natural_cap =
        (f.app_dna_samples >= 15U) &&
        (f.app_dna_natural_fps_cap >= 24.0 && f.app_dna_natural_fps_cap <= 65.0) &&
        (f.measured_fps >= f.app_dna_natural_fps_cap * 0.94) &&
        (f.jank_ratio >= 0.0 && f.jank_ratio < 0.03);
    const bool p99_heavy = (f.p99_deadline_util >= 0.85) && !meeting_natural_cap;
    const bool real_heavy_demand =
        (g_gfx.excitatory >= 0.65) || (g_cpu.excitatory >= 0.70) ||
        p99_heavy || (f.render_pressure >= 0.70);
    c.allow_performance_governor =
        c.allow_gaming_mode &&
        !observing && !thermal_hard && !thermal_warm && !low_soc && !cell_degraded &&
        real_heavy_demand;

    // Auto bypass charging (gaming_thermal or bypass_on_gaming) is architecturally vetoed when unplugged!
    c.allow_auto_bypass_charging =
        !screen_off && !observing && !unplugged && !low_soc;

    c.allow_speculative_boost =
        !screen_off && !excluded && !observing && !thermal_hard && !f.voltage_sag_active;

    c.allow_memory_prefetch =
        !screen_off && !excluded && !observing && !mem_storm && !f.memory_drift_detected;

    // Smooth headroom ceiling driven by Thermal + Power (including Degraded-Cell anti-UVLO cap)
    if (f.thermal_emergency) {
        c.recommended_headroom = 0.25;
    } else if (thermal_hard) {
        c.recommended_headroom = 0.62;
    } else {
        const double thermal_cap = 1.0 - 0.35 * g_thm.inhibitory;
        const double power_cap = f.voltage_sag_active
            ? 0.70
            : (cell_degraded ? 0.78 : (f.low_battery_eco ? 0.85 : 1.0));
        c.recommended_headroom = std::clamp(std::min(thermal_cap, power_cap), 0.25, 1.0);
    }

    // Bottleneck separation across ganglia
    if (thermal_hard || f.thermal_emergency) {
        c.bottleneck = WorkloadBottleneck::ThermalLimited;
    } else if (mem_storm || g_mem.excitatory >= 0.65) {
        c.bottleneck = WorkloadBottleneck::MemoryBound;
    } else if (g_io.excitatory >= 0.65 && !f.launch_burst_active) {
        c.bottleneck = WorkloadBottleneck::IoBound;
    } else if (g_cpu.excitatory >= 0.55 && g_cpu.excitatory >= g_gfx.excitatory + 0.12) {
        c.bottleneck = WorkloadBottleneck::CpuStarved;
    } else if (g_gfx.excitatory >= 0.55) {
        c.bottleneck = WorkloadBottleneck::GpuBound;
    } else {
        c.bottleneck = WorkloadBottleneck::None;
    }

    // Dominant Consensus Intent
    if (screen_off) {
        c.dominant_intent = CortexIntent::ScreenOff;
    } else if (excluded) {
        c.dominant_intent = CortexIntent::Excluded;
    } else if (observing) {
        c.dominant_intent = CortexIntent::Observing;
    } else if (f.thermal_emergency) {
        c.dominant_intent = CortexIntent::ThermalEmergency;
    } else if (thermal_hard) {
        c.dominant_intent = CortexIntent::ThermalGuard;
    } else if (mem_storm) {
        c.dominant_intent = CortexIntent::MemoryDefense;
    } else if (f.launch_burst_active) {
        c.dominant_intent = CortexIntent::LaunchBurst;
    } else if (c.allow_gaming_mode) {
        c.dominant_intent = CortexIntent::Gaming3D;
    } else if (bus_.context_belief.camera_prob >= 0.80) {
        c.dominant_intent = CortexIntent::CameraCapture;
    } else if (bus_.context_belief.media_prob >= 0.80) {
        c.dominant_intent = CortexIntent::MediaPlayback;
    } else if (bus_.context_belief.interactive_prob >= 0.35 || g_cpu.excitatory >= 0.55) {
        c.dominant_intent = CortexIntent::InteractiveUi;
    } else {
        c.dominant_intent = CortexIntent::IdleEquilibrium;
    }
}

CortexConsensus SynapticCortex::evaluate(const CortexSensorFrame& frame) noexcept {
    ++bus_.tick_count;
    bus_.last_eval_ms = frame.now_ms;

    // 1. Evaluate all 8 Specialist Ganglia in parallel conceptual layer onto the SynapticBus
    eval_context_ganglion(frame);
    eval_thermal_ganglion(frame);
    eval_compute_ganglion(frame);
    eval_graphics_ganglion(frame);
    eval_memory_ganglion(frame);
    eval_storage_ganglion(frame);
    eval_power_ganglion(frame);
    eval_sovereign_ganglion(frame);

    // 2. Arbitrate unified consensus + physical cross-vetoes in Brain 0 (Central Cortex)
    arbitrate_central_cortex(frame);
    return bus_.consensus;
}

void SynapticCortex::sync_orchestrator_bottleneck(uint8_t symbiotic_regime) noexcept {
    // Preserve high-priority physical overrides (ThermalLimited / MemoryBound) unconditionally.
    if (bus_.consensus.bottleneck == WorkloadBottleneck::ThermalLimited ||
        bus_.consensus.bottleneck == WorkloadBottleneck::MemoryBound) {
        return;
    }
    if (bus_.consensus.bottleneck != WorkloadBottleneck::None) {
        return;
    }
    switch (symbiotic_regime) {
        case 1U: // REGIME_GPU_BOUND
            bus_.consensus.bottleneck = WorkloadBottleneck::GpuBound;
            break;
        case 2U: // REGIME_CPU_DRAW_BOUND
        case 4U: // REGIME_SINGLE_HOTSPOT_SPREAD
            bus_.consensus.bottleneck = WorkloadBottleneck::CpuStarved;
            break;
        case 3U: // REGIME_MEMORY_IO_STARVED
            bus_.consensus.bottleneck = WorkloadBottleneck::IoBound;
            break;
        default:
            break;
    }
}

} // namespace coreflow::v6
