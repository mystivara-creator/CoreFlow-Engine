/**
 * @file main.cpp
 * @brief CFAE System Framework / CoreFlow Engine v6.3.0 — Unified Zero-Profile Autonomous Daemon.
 *
 * Pillars:
 *  1. Sovereign Tamper Guard (0444 lease lock, Reclaim-First + 3x/5s circuit breaker, IPC broadcast)
 *  2. Coupled Multi-Domain Orchestration (Compute<->Memory Bus, Rendering<->Scheduler, Headroom<->Thermal)
 *  3. Zero-Wear On-Device Context Learning (CFDNA3 cost-to-gain RAM learning & significant-drift ScreenOff flush)
 *  4. Clean JSON status/config/diag/tamper contract for the Companion App & Telemetry Dialogue Engine.
 * @license Apache-2.0
 */
#include "coreflow/baseline_store.hpp"
#include "coreflow/cli_commands.hpp"
#include "coreflow/control_loop.hpp"
#include "coreflow/config.hpp"
#include "coreflow/cooling_feedback.hpp"
#include "coreflow/daemon_process.hpp"
#include "coreflow/frame_bridge.hpp"
#include "coreflow/hardware_longevity.hpp"
#include "coreflow/input_event_source.hpp"
#include "coreflow/mount_topology.hpp"
#include "coreflow/mutation_coordinator.hpp"
#include "coreflow/neural_predictor.hpp"
#include "coreflow/reactor.hpp"
#include "coreflow/status_serializer.hpp"
#include "coreflow/telemetry_samplers.hpp"
#include "coreflow/thermal_monitor.hpp"
#include "coreflow/types.hpp"
#include "coreflow/unique_fd.hpp"
#include "coreflow/v5/context_engine.hpp"
#include "coreflow/v5/hardware_probe.hpp"
#include "coreflow/v5/storage_memory_actuator.hpp"
#include "coreflow/v5/thermal_envelope_actuator.hpp"
#include "coreflow/v5/thread_scheduler.hpp"
#include "coreflow/v6/app_dna_store.hpp"
#include "coreflow/v6/boot_calm_sanctuary.hpp"
#include "coreflow/v6/causal_verifier.hpp"
#include "coreflow/v6/chassis_temp_fuser.hpp"
#include "coreflow/v6/decision_journal.hpp"
#include "coreflow/v6/edp_knee_calibrator.hpp"
#include "coreflow/v6/frame_pacing_sensor.hpp"
#include "coreflow/v6/graphics_api_probe.hpp"
#include "coreflow/v6/oem_collaboration_map.hpp"
#include "coreflow/v6/schedstat_sensor.hpp"
#include "coreflow/v6/semantic_knob_engine.hpp"
#include "coreflow/v6/synaptic_cortex.hpp"
#include "coreflow/v6/system_observation_learner.hpp"
#include "coreflow/v6/thermal_twin_store.hpp"
#include "coreflow/v6/vmstat_thrashing_sensor.hpp"
#include "coreflow-engine/src/bridge.rs.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cerrno>
#include <chrono>
#include <clocale>
#include <cmath>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string>
#include <string_view>
#include <sys/file.h>
#include <sys/signalfd.h>
#include <sys/stat.h>
#include <sys/timerfd.h>
#include <sys/vfs.h>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>
#include <unordered_map>
#include <vector>

#ifdef __ANDROID__
#include <android/log.h>
#endif

using namespace coreflow;
using namespace coreflow::v5;
using namespace coreflow::daemon;

namespace coreflow::daemon {

ControlLoopOrchestrator::ControlLoopOrchestrator(ControlLoopOptions options)
    : options_(std::move(options)) {}

int ControlLoopOrchestrator::run() {
    const bool sim_mode = options_.sim_mode;
    const std::string& sysfs_root = options_.sysfs_root;
    const std::string& procfs_root = options_.procfs_root;
    const std::string& state_dir = options_.state_dir;
    const std::string& sim_config_path = options_.sim_config_path;
    uint64_t virtual_clock_ms = options_.start_ms;
    auto& baseline = BaselineStore::instance();

    const auto load_active_config = [&]() -> DaemonConfig {
        if (sim_mode) {
            if (!sim_config_path.empty()) {
                return DaemonConfig::load_from_file(sim_config_path);
            }
            return DaemonConfig{};
        }
        return DaemonConfig::load_best_available();
    };
    const auto clock_steady_ms = [&]() noexcept -> uint64_t {
        return sim_mode ? virtual_clock_ms : steady_now_ms();
    };
    const auto clock_epoch_ms = [&]() noexcept -> uint64_t {
        return sim_mode ? virtual_clock_ms : epoch_now_ms();
    };

    // CFAE System Framework / CoreFlow Engine v6.3.0 Runtime Composition
    DaemonConfig config = load_active_config();
    HardwareProbe probe(sysfs_root, procfs_root);
    HardwareTopology topo = probe.discover();
    ThermalMonitor thermal_mon(sysfs_root + "/class/thermal");
    NeuralPredictor neural(state_dir + "/models");
    CentralMutationCoordinator coordinator;
    HardwareLongevityManager longevity(coordinator, sysfs_root, procfs_root);

    ContextEngine context_engine(procfs_root);
    ThreadSchedulerActuator thread_scheduler(
        sim_mode
            ? ThreadSchedulerActuator::ApplierFn([](int32_t, uint32_t, uint32_t) noexcept { return 0; })
            : ThreadSchedulerActuator::ApplierFn{});
    (void)thread_scheduler.probe_support();
    const std::string rom_fp = v6::OemCollaborationMap::discover_rom_fingerprint(procfs_root);
    v6::SystemObservationLearner system_learner;
    const bool skip_initial_obs = sim_mode || (std::getenv("COREFLOW_SKIP_SYSTEM_LEARNING") != nullptr);
    system_learner.initialize(state_dir, kVersion, topo.kernel_version, rom_fp, clock_epoch_ms(), skip_initial_obs);
    // Total fresh reset on CoreFlow version upgrade / kernel change / ROM update:
    // clear stale App DNA, Silicon EDP, and Causal Memory (.map) so the new 24-48h
    // observation cycle learns cleanly from 0%.
    if (!sim_mode) {
        const auto ls = system_learner.snapshot();
        const bool is_fresh_relearn =
            ls.active && ls.active_observed_sec == 0U &&
            (ls.trigger == "version_upgrade" ||
             ls.trigger == "kernel_changed" ||
             ls.trigger == "rom_changed");
        if (is_fresh_relearn) {
            std::error_code uec;
            std::filesystem::remove(state_dir + "/app_dna.map", uec);
            std::filesystem::remove(state_dir + "/silicon_edp.map", uec);
            std::filesystem::remove(state_dir + "/device_effectiveness.map", uec);
            // Also clean any legacy .dat filenames from older builds.
            std::filesystem::remove(state_dir + "/app_dna.dat", uec);
            std::filesystem::remove(state_dir + "/silicon_edp.dat", uec);
            std::filesystem::remove(state_dir + "/causal_memory.dat", uec);
            if (ls.trigger == "kernel_changed" || ls.trigger == "rom_changed") {
                std::filesystem::remove(state_dir + "/oem_collab.map", uec);
                std::filesystem::remove(state_dir + "/thermal_twin.map", uec);
            }
        }
        // Immutable Cold-Boot Baseline per (kernel_version, rom_fingerprint):
        // captured once on clean boot and never overwritten on warm restarts.
        const std::string boot_base_path = state_dir + "/boot_baseline.json";
        const std::string fp_sig = topo.kernel_version + "|" + rom_fp;
        bool need_boot_snapshot = true;
        {
            std::ifstream in(boot_base_path);
            if (in.is_open()) {
                std::string content((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
                if (content.find(fp_sig) != std::string::npos) {
                    need_boot_snapshot = false;
                }
            }
        }
        if (need_boot_snapshot) {
            std::ostringstream bjson;
            bjson << "{\"fingerprint\":" << json_str(fp_sig)
                  << ",\"swappiness\":" << topo.vm.baseline_swappiness
                  << ",\"tcpCongestion\":" << json_str(topo.network.baseline_tcp_congestion)
                  << ",\"governors\":[";
            for (size_t gi = 0U; gi < topo.cpu_clusters.size(); ++gi) {
                if (gi != 0U) bjson << ',';
                bjson << json_str(topo.cpu_clusters[gi].governor);
            }
            bjson << "]}\n";
            std::ofstream out(boot_base_path, std::ios::trunc);
            if (out.is_open()) out << bjson.str();
        }
    }
    v6::OemCollaborationMap oem_map;
    oem_map.initialize(state_dir, topo.kernel_version, rom_fp);
    v6::CausalVerifier causal_verifier;
    causal_verifier.initialize(state_dir, topo.kernel_version, rom_fp);
    v6::EdpKneeCalibrator edp_calibrator;
    edp_calibrator.initialize(state_dir, topo.kernel_version, rom_fp);
    v6::ThermalTwinStore thermal_twin;
    thermal_twin.initialize(state_dir, topo.kernel_version, rom_fp);
    v6::ChassisTempFuser chassis_fuser;
    StorageMemoryActuator storage_memory(baseline, procfs_root, &oem_map, &causal_verifier, &coordinator);
    ThermalEnvelopeActuator thermal_envelope(baseline, &oem_map, &causal_verifier);
    v6::SemanticKnobEngine semantic_knobs(baseline, oem_map, &coordinator, &causal_verifier);
    semantic_knobs.discover(topo, sysfs_root, procfs_root);
    v6::FramePacingSensor frame_pacing;
    frame_pacing.discover(sysfs_root, procfs_root, topo.vblank_irq_token);
    v6::GraphicsApiProbe graphics_probe(sysfs_root);
    graphics_probe.discover(topo.gpu.model);
    bool frame_pacing_quarantine_logged = false;
    v6::SchedstatSensor schedstat_sensor(procfs_root);
    v6::VmstatThrashingSensor vmstat_sensor(procfs_root);
    AndroidFrameEventBridge frame_bridge;
    v6::AppDnaStore app_dna;
    app_dna.initialize(state_dir);
    v6::SynapticCortex synaptic_cortex;
    v6::CortexConsensus last_cortex_consensus{};
    const std::string discovered_ime = ContextEngine::discover_active_ime_package();
    if (!discovered_ime.empty()) {
        context_engine.set_active_ime_package(discovered_ime);
        (void)app_dna.prune_package(discovered_ime);
    }
    (void)app_dna.prune_if([](std::string_view pkg) noexcept -> bool {
        return ContextEngine::is_system_launcher_package(pkg) ||
               ContextEngine::is_background_system_service(pkg);
    });
    (void)app_dna.prune_below_samples(v6::AppDnaStore::kMinSamplesForCommit);

    const auto apply_config_to_subsystems = [&]() {
        context_engine.set_profile(ContextEngine::parse_profile(config.profile));
        context_engine.set_app_rules(
            DaemonConfig::parse_package_list(config.gaming_apps),
            DaemonConfig::parse_package_list(config.excluded_apps),
            DaemonConfig::parse_package_list(config.smoothness_apps),
            DaemonConfig::parse_package_list(config.battery_apps));
        LongevityConfig longevity_cfg{};
        longevity_cfg.enable_battery_step_charging = config.enable_battery_step_charging;
        longevity_cfg.enable_ufs_burst_pacing = config.enable_storage_burst;
        longevity_cfg.night_trickle_charge = config.night_trickle_charge;
        longevity_cfg.battery_step_temp_threshold = config.battery_step_temp_threshold;
        longevity_cfg.stepped_charge_current_ma = config.stepped_charge_current_ma;
        longevity_cfg.top_app_io_weight = config.top_app_io_weight;
        longevity_cfg.background_io_weight = config.background_io_weight;
        longevity.initialize(longevity_cfg);
        longevity.set_bypass_hardware_verified(
            sim_mode || HardwareLongevityManager::is_verified_bypass_soc(topo.soc_model));
    };
    apply_config_to_subsystems();

    const auto pid_target_pressure = [&config](bool generic_fallback) noexcept {
        if (!generic_fallback) return 70.0;
        const double rec = static_cast<double>(config.thermal_recover_celsius);
        const double trip = static_cast<double>(config.thermal_trip_celsius);
        const double span = std::max(1.0, trip - rec);
        const double norm = std::clamp((static_cast<double>(config.pid_target_celsius) - rec) / span, 0.0, 1.0);
        return std::clamp(65.0 + norm * 20.0, 0.0, 85.0);
    };
    bool pid_target_fallback = false;
    bool pid_initialized = false;
    auto pid_controller = engine::new_controller({
        config.pid_kp, config.pid_ki, config.pid_kd, pid_target_pressure(false)});

    EpollReactor reactor;
    NativeInputEventSource input_source(reactor);
    CpuUtilSampler cpu_sampler(procfs_root);
    RenderLoadSampler render_sampler(procfs_root);

    RuntimeStatusData live_status{};
    v6::DecisionJournal decision_journal{};
    live_status.running = true;
    live_status.pid = ::getpid();
    live_status.config = config;
    live_status.ctx.effective_profile = context_engine.profile();
    live_status.topo = topo;
    live_status.thread_stats = thread_scheduler.stats();
    live_status.battery = longevity.sample_battery_telemetry();
    live_status.low_battery_eco = compute_low_battery_eco(live_status.battery);
    live_status.frame_pacing_available = frame_pacing.verified();
    live_status.frame_pacing_verified = frame_pacing.verified();
    live_status.frame_pacing_source = frame_pacing.active_source().empty() ? "unavailable" : frame_pacing.active_source();
    live_status.app_dna_learned = app_dna.learned_count();
    live_status.app_dna_flush_count = app_dna.flush_count();
    live_status.app_dna_entries = app_dna.snapshot_entries();
    live_status.causal_domains = causal_verifier.snapshot_all();
    live_status.causal_effective_count = causal_verifier.effective_count();
    live_status.causal_bypassed_count = causal_verifier.bypassed_count();
    live_status.causal_flush_count = causal_verifier.flush_count();
    live_status.silicon_edp = edp_calibrator.snapshot();
    live_status.ai_backend = std::string(neural.last_prediction().backend);
    if (!sim_mode && config.auto_disable_conflicts) {
        for (const auto& mod_id : detect_active_conflicting_modules()) {
            if (disable_conflicting_module(mod_id)) {
                emit_log(false, "[CoreFlow] Auto-disabled conflicting module (reboot required): " + mod_id);
            }
        }
    }
    live_status.conflicting_modules_json = read_conflicting_modules_json();
    live_status.session.started_steady_ms = clock_steady_ms();

    // Pillar 1: Sovereign Tamper Guard event listener (DecisionJournal + circuit-breaker IPC broadcast)
    // One-off writes from OEM system daemons (e.g. perf-hal during app launch) are logged quietly in
    // DecisionJournal without spamming Android notifications; IPC alerts fire only on repeated
    // write-loop contention (circuit breaker open).
    std::unordered_map<std::string, uint64_t> last_tamper_ipc_ms;
    coordinator.set_tamper_listener([&](const TamperEvent& ev) {
        const auto slash = ev.node_path.find_last_of('/');
        const std::string leaf = slash != std::string::npos ? ev.node_path.substr(slash + 1U) : ev.node_path;
        decision_journal.record(
            clock_epoch_ms(),
            "sovereign",
            ev.circuit_open ? "TamperCircuitOpen" : "TamperBlocked",
            "Perubahan eksternal pada " + leaf + " (nilai=" + ev.observed_value +
                ", target=" + ev.expected_value + ")" +
                (ev.circuit_open ? " - Circuit breaker 30d aktif" : " - Dicatat & dikembalikan"),
            ev.circuit_open ? "quarantined" : (ev.reclaimed ? "reclaimed" : "failed"),
            live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        if (!sim_mode) {
            emit_log(true, "[CFAE][SovereignGuard] External write on " + ev.node_path +
                     " (observed=" + ev.observed_value + ", enforced=" + ev.expected_value +
                     ", reclaimed=" + (ev.reclaimed ? "yes" : "no") +
                     ", breaker=" + (ev.circuit_open ? "OPEN" : "closed") + ")");
        }
        if (!ev.circuit_open || sim_mode) {
            return;
        }
        const uint64_t now_ipc = clock_steady_ms();
        const auto it = last_tamper_ipc_ms.find(ev.node_path);
        if (it == last_tamper_ipc_ms.end() || now_ipc >= it->second + 30'000ULL) {
            last_tamper_ipc_ms[ev.node_path] = now_ipc;
            dispatch_tamper_broadcast(ev);
        }
    });

    v6::BootCalmSanctuary boot_calm;
    const double init_uptime_sec = v6::BootCalmSanctuary::read_kernel_uptime_sec(procfs_root);
    boot_calm.initialize(init_uptime_sec, live_status.session.started_steady_ms);
    bool last_screen_off = probe.is_screen_off(topo);
    v6::BootCalmDecision boot_dec = boot_calm.evaluate({
        .kernel_uptime_sec = init_uptime_sec,
        .now_ms = live_status.session.started_steady_ms,
        .screen_off = last_screen_off,
        .thermal_guard = false,
        .cpu_util_pct = 0.0,
        .io_psi_pct = 0.0,
        .soc_temp_c = -1.0,
        .thermal_velocity_cpm = 0.0,
        .touch_active = false,
        .real_foreground_app = false,
    });
    live_status.boot_settle_active = boot_dec.boot_settle_active;
    live_status.boot_settle_duration_sec = boot_dec.settle_duration_sec;
    live_status.system_learning = system_learner.snapshot();
    live_status.boot_settle_exit_reason = boot_dec.exit_reason;
    live_status.boot_ramp_progress = boot_dec.ramp_alpha;
    live_status.autonomous_regime = compute_autonomous_regime(live_status);
    bool prev_bypass_active = false;
    bool prev_cell_shield_active = false;
    size_t prev_contended_count = 0U;
    ForegroundAppInfo last_fg{};
    MemorySnapshot last_mem_snap = probe.read_memory_snapshot();
    live_status.memory = last_mem_snap;
    decision_journal.record(
        clock_epoch_ms(), "context", "Boot",
        boot_dec.boot_settle_active
            ? "CFAE System Framework v6.3.0 initialized in BOOT_SETTLE sanctuary (Zero-Profile Autonomous)"
            : "CFAE System Framework v6.3.0 initialized (Zero-Profile Autonomous)",
        "verified", -1.0, 0.0, 1.0);
    live_status.episodes = decision_journal.recent(16U);
    uint64_t last_sysfs_active_ms = 0U;
    uint64_t last_state_persist_ms = 0U;
    uint64_t last_jank_episode_ms = 0U;
    uint64_t last_touch_event_ms = 0U;
    uint64_t last_awake_activity_ms = 0U;
    uint32_t thermal_stale_ticks = 0U;
    uint64_t last_thermal_rediscovery_ms = 0U;
    bool prev_thermal_degraded = false;
    bool prev_self_eval_drift = live_status.system_learning.self_evaluation.drift_detected;
    std::string pending_preload_pkg;
    uint64_t pending_preload_since_ms = 0U;
    bool pending_preload_committed = false;

    const auto current_time_bucket = [&]() noexcept -> uint8_t {
        const uint64_t epoch_sec = clock_epoch_ms() / 1000ULL;
        const std::time_t tt = static_cast<std::time_t>(epoch_sec);
        std::tm local_tm{};
        if (::localtime_r(&tt, &local_tm) == nullptr) return 2U;
        const int hr = local_tm.tm_hour;
        if (hr < 6) return 0U;   // night (00-05)
        if (hr < 12) return 1U;  // morning (06-11)
        if (hr < 18) return 2U;  // afternoon (12-17)
        return 3U;               // evening (18-23)
    };
    const auto time_bucket_name = [](uint8_t b) noexcept -> const char* {
        switch (b & 3U) {
            case 0U: return "night";
            case 1U: return "morning";
            case 2U: return "afternoon";
            default: return "evening";
        }
    };
    const auto is_preloader_utility_pkg = [](std::string_view pkg) noexcept -> bool {
        if (pkg.empty()) return true;
        if (ContextEngine::is_system_launcher_package(pkg) ||
            ContextEngine::is_background_system_service(pkg)) {
            return true;
        }
        return pkg == "com.android.quicksearchbox" ||
               pkg == "com.google.android.googlequicksearchbox" ||
               pkg == "com.miui.home" ||
               pkg == "com.android.settings";
    };
    const auto is_jank_corroborated = [&](uint64_t now_ms) noexcept -> bool {
        if (live_status.ctx.mode == ContextMode::Gaming || last_fg.has_game_thread) {
            return true;
        }
        const double gpu_pct = live_status.gpu_busy_pct.value_or(0.0);
        // During LaunchBurst layout inflation, measured_fps dips naturally; only corroborate
        // when real CPU/GPU starvation is present.
        if (live_status.ctx.mode == ContextMode::LaunchBurst) {
            return gpu_pct >= 50.0 ||
                   live_status.runqueue_delay_ms >= 3.0 ||
                   live_status.starvation_pressure >= 0.20;
        }
        const bool recent_touch = (last_touch_event_ms > 0U && now_ms >= last_touch_event_ms &&
                                   (now_ms - last_touch_event_ms) <= 900ULL);
        // Compositor UI blur / animated chat scrolling (SkiaVK) can drive 25-55% GPU or ~35% CPU
        // with near-zero runqueue delay (< 0.1 ms) while display commits pause at 25-45 FPS.
        // Require real GPU saturation (>= 62%, or >= 50% on active touch) or measurable CPU contention.
        const bool touch_with_demand = recent_touch && (
            gpu_pct >= 50.0 ||
            (gpu_pct >= 25.0 && live_status.runqueue_delay_ms >= 0.5) ||
            (live_status.cpu_util_pct >= 50.0 && live_status.runqueue_delay_ms >= 0.5) ||
            live_status.runqueue_delay_ms >= 1.2 ||
            live_status.starvation_pressure >= 0.08);
        return touch_with_demand ||
               gpu_pct >= 62.0 ||
               live_status.runqueue_delay_ms >= 2.0 ||
               live_status.starvation_pressure >= 0.15 ||
               (live_status.cpu_util_pct >= 55.0 && live_status.runqueue_delay_ms >= 0.8);
    };

    (void)frame_bridge.start([&](const FrameEvent& ev) {
        if (boot_dec.boot_settle_active || config.inspection_mode) {
            return;
        }
        if (ev.kind != FrameEventKind::FrameTimelineWindow || ev.frame_count == 0U || ev.missed_frames == 0U) {
            return;
        }
        if (ev.missed_frames * 100ULL >= ev.frame_count * 8ULL) {
            const uint64_t now_ms = clock_steady_ms();
            if (!is_jank_corroborated(now_ms)) {
                return; // Multi-Sensor Adaptive Jank Fusion: ignore uncorroborated LTPO idle FPS dips
            }
            if (last_jank_episode_ms == 0U || now_ms >= last_jank_episode_ms + 15'000ULL) {
                last_jank_episode_ms = now_ms;
                const uint64_t pct = (ev.missed_frames * 100ULL) / ev.frame_count;
                decision_journal.record(
                    clock_epoch_ms(), "uclamp", "FrameJankRescue",
                    "Detected " + std::to_string(pct) + "% frame drop (" +
                        (frame_pacing.active_source().empty() ? std::string("display") : frame_pacing.active_source()) +
                        "); elevating per-TID floor",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
        }
    });
    auto last_thermal_tick = std::chrono::steady_clock::now();

    const auto build_sysfs_ctx = [&](const ContextDecision& raw, uint64_t now_ms, const ForegroundAppInfo& fg) noexcept {
        ContextDecision out = raw;
        // Only prefetch assets for real visible UI apps (never system launchers already resident in RAM).
        if (fg.critical_tids.size() <= 1U || ContextEngine::is_system_launcher_package(fg.package_name)) {
            out.newly_launched_app = false;
        }
        // Anti-flap hysteresis for disk-journaled sysfs actuators: hold Interactive for 3s
        // before relaxing to Efficiency so typing/scrolling does not thrash CFJ4 nodes.
        if (raw.mode == ContextMode::Interactive || raw.mode == ContextMode::LaunchBurst ||
            raw.mode == ContextMode::Gaming) {
            last_sysfs_active_ms = now_ms;
        } else if (raw.mode == ContextMode::Efficiency && last_sysfs_active_ms > 0U &&
                   now_ms >= last_sysfs_active_ms && now_ms - last_sysfs_active_ms < 3000ULL) {
            out.mode = ContextMode::Interactive;
        }
        return out;
    };

    auto thermal_trend = engine::new_thermal_trend_analyzer();
    auto thermal_model = engine::new_thermal_model_estimator();
    if (const auto twin_prior = thermal_twin.prior(); twin_prior.valid) {
        (void)thermal_model->seed_prior(
            twin_prior.r_theta_c_per_w,
            twin_prior.tau_s,
            twin_prior.confidence);
    }
    double thermal_trend_ewma_c = -1.0;
    double closed_loop_power_ewma_w = -1.0;
    double closed_loop_scale_ewma = 1.0;
    double model_conf_ewma = 0.0;
    double model_r_ewma = -1.0;
    double model_tau_ewma = -1.0;
    double model_ta_ewma = -1.0;
    bool model_ewma_init = false;
    double edp_alpha_ewma = v6::EdpKneeCalibrator::kDefaultExponent;
    double edp_knee_ewma = 0.78;
    double edp_blend_ewma = 0.0;
    double edp_obs_scale_ewma = -1.0;
    double edp_obs_power_ewma = -1.0;
    uint32_t edp_steady_streak = 0U;
    int last_scale_dir = 0;
    auto preloader = engine::new_app_preloader();
    std::unordered_map<uint64_t, std::string> preloader_pkg_map;
    load_preloader_state(*preloader, preloader_pkg_map, state_dir);
    bool preloader_dirty = false;
    const auto hash_pkg_fnv1a = [](std::string_view pkg) noexcept -> uint64_t {
        if (pkg.empty()) return 0ULL;
        uint64_t h = 14695981039346656037ULL;
        for (const unsigned char c : pkg) {
            h ^= static_cast<uint64_t>(c);
            h *= 1099511628211ULL;
        }
        return h == 0ULL ? 1ULL : h;
    };
    const auto record_preloader_launch = [&](const std::string& pkg) {
        if (pkg.empty() || is_preloader_utility_pkg(pkg)) return;
        const uint64_t h = hash_pkg_fnv1a(pkg);
        if (preloader_pkg_map.size() >= 64U && !preloader_pkg_map.contains(h)) {
            preloader_pkg_map.erase(preloader_pkg_map.begin());
        }
        preloader_pkg_map[h] = pkg;
        const uint8_t bucket = current_time_bucket();
        preloader->record_launch_bucketed(h, bucket);
        live_status.preloader_bucket = time_bucket_name(bucket);
        preloader_dirty = true;
    };
    const auto build_fg_chain_tids = [&](const ForegroundAppInfo& fg, bool camera_active, uint64_t now_ms_override = 0U) {
        auto tids = fg.critical_tids;
        if (camera_active && config.enable_camera_boost) {
            const auto cam_tids = context_engine.resolve_camera_hal_tids(now_ms_override);
            tids.insert(tids.end(), cam_tids.begin(), cam_tids.end());
        }
        return tids;
    };

    auto to_dna_signature = [](AppEngineClass cls) noexcept -> v6::EngineSignature {
        return cls == AppEngineClass::HeavyGame3D
            ? v6::EngineSignature::HeavyGame3D
            : v6::EngineSignature::StandardUi;
    };

    // Feed-Forward Pre-Emptive Cancel & Coupled Multi-Domain Water-Filling Orchestrator state
    uint64_t feedforward_freeze_until_ms = 0U;
    double prev_gpu_busy_ff = -1.0;
    double prev_cpu_psi_ff = -1.0;
    double prev_io_psi_ff = -1.0;
    engine::SymbioticPlan symbiotic_plan{0, 0.0, 1.0, 1.0, 0.65, false, false, false, 1.0, 1.0, 0.0, 0.0, 0};
    uint8_t prev_symbiotic_regime = 0U;
    uint64_t last_symbiotic_episode_ms = 0U;
    double active_eq_chassis_c = -1.0;
    double electro_current_ewma_a = -1.0;

    const auto compute_effective_thermal_lead = [&](const std::string& fg_pkg) noexcept {
        double lead = symbiotic_plan.thermal_stepdown_lead;
        if (!fg_pkg.empty() && active_eq_chassis_c >= 37.5 &&
            app_dna.samples_for(fg_pkg) >= v6::AppDnaStore::kMinSamplesForCommit) {
            const double thermal_cpm = app_dna.thermal_sensitivity_for(fg_pkg);
            if (thermal_cpm >= 1.5) {
                const double dna_extra = std::clamp((thermal_cpm - 1.5) * 0.025 + 0.02, 0.02, 0.05);
                lead += dna_extra;
            }
        }
        return std::clamp(lead, 0.0, 0.15);
    };

    const auto build_thread_demand = [&](uint64_t now_ms, const std::string& fg_pkg = {}) noexcept {
        const std::string& active_pkg = fg_pkg.empty() ? last_fg.package_name : fg_pkg;
        uint32_t eff_refresh_hz = topo.refresh_hz;
        double eff_app_bias = (!active_pkg.empty())
            ? app_dna.uclamp_bias_for(active_pkg)
            : live_status.active_app_bias;
        if (!active_pkg.empty() &&
            app_dna.samples_for(active_pkg) >= v6::AppDnaStore::kMinSamplesForCommit) {
            // App DNA v3 natural FPS cap: on >= 90 Hz displays, calibrate thread UClamp frame budget
            // to the app's learned 30/45/60 FPS ceiling instead of wasting power chasing panel Hz.
            const double nat_fps = app_dna.natural_fps_cap_for(active_pkg);
            if (topo.refresh_hz >= 90U && nat_fps >= 24.0 && nat_fps <= 65.0) {
                const uint32_t snapped_cap = (nat_fps <= 34.0) ? 30U : ((nat_fps <= 48.0) ? 45U : 60U);
                eff_refresh_hz = std::min(topo.refresh_hz, snapped_cap);
            }
            // App DNA v3 cost-to-gain efficiency weight: gently trim UClamp bias for proven
            // diminishing-return costly apps (< 0.95) whenever live pacing is smooth (not stuttering).
            const double eff_w = app_dna.efficiency_weight_for(active_pkg);
            const bool not_stuttering =
                (live_status.jank_ratio < 0.03) &&
                (!live_status.p99_available || live_status.p99_deadline_util < 0.85);
            if (eff_w < 0.95 && not_stuttering) {
                eff_app_bias = std::clamp(eff_app_bias * (1.0 - (1.0 - eff_w) * 0.35), 0.78, 1.18);
            }
        }

        ThreadDemandContext d{};
        d.little_capacity = topo.little_capacity;
        d.mid_capacity = topo.mid_capacity;
        d.big_capacity = topo.big_capacity;
        d.refresh_hz = eff_refresh_hz;
        d.cpu_psi = live_status.cpu_psi.value_or(0.0);
        d.gpu_busy_pct = live_status.gpu_busy_pct.value_or(0.0);
        d.render_pressure = live_status.render_pressure;
        d.thermal_velocity_cpm = live_status.thermal_velocity_cpm;
        d.jank_ratio = live_status.jank_ratio;
        d.app_uclamp_bias = eff_app_bias;
        d.feedforward_freeze = (now_ms <= feedforward_freeze_until_ms) ||
                               (live_status.ctx.touch_hold_remaining_ms > 0U);
        d.symbiotic_cpu_scale = std::clamp(symbiotic_plan.cpu_uclamp_scale * boot_dec.ramp_uclamp_scale, 0.88, 1.10);
        d.helper_uclamp_ratio = symbiotic_plan.helper_uclamp_ratio;
        d.starvation_pressure = live_status.starvation_pressure;
        d.p99_deadline_util = live_status.p99_available ? live_status.p99_deadline_util : -1.0;
        d.edp_knee_scale = (edp_blend_ewma > 0.001) ? edp_knee_ewma : 0.0;
        d.edp_blend = edp_blend_ewma;
        return d;
    };
    const auto build_storage_telemetry = [&](const MemorySnapshot& mem) noexcept {
        StorageMemoryTelemetry t{};
        t.io_psi = live_status.io_psi.value_or(0.0);
        t.mem_psi = live_status.mem_psi.value_or(0.0);
        t.cpu_psi = live_status.cpu_psi.value_or(0.0);
        t.memory = mem;
        t.io_supply_boost = symbiotic_plan.io_supply_boost || symbiotic_plan.boost_gpu_memory_supply;
        t.capacity_scale = live_status.capacity_scale;
        t.thermal_guard = live_status.thermal_guard;
        t.low_battery_eco = live_status.low_battery_eco;
        t.thrashing_pressure = live_status.thrashing_pressure;
        t.refault_file_per_sec = live_status.refault_file_per_sec;
        t.direct_reclaim_per_sec = live_status.direct_reclaim_per_sec;
        t.pswpin_per_sec = live_status.pswpin_per_sec;
        t.direct_reclaim_storm = live_status.direct_reclaim_storm;
        t.starvation_pressure = live_status.starvation_pressure;
        t.memory_drift_defense =
            !system_learner.is_observing() &&
            system_learner.snapshot().self_evaluation.memory_drift_detected;
        return t;
    };
    const auto build_symbiotic_hints = [&](const std::string& fg_pkg = {}) noexcept {
        const std::string& active_pkg = fg_pkg.empty() ? last_fg.package_name : fg_pkg;
        v6::SymbioticHints h{};
        h.boost_gpu_memory_supply = symbiotic_plan.boost_gpu_memory_supply;
        h.encourage_cluster_spread = symbiotic_plan.encourage_cluster_spread;
        h.memory_bus_scale = symbiotic_plan.memory_bus_scale;
        h.scheduler_responsiveness_scale = symbiotic_plan.scheduler_responsiveness_scale;
        h.thermal_stepdown_lead = compute_effective_thermal_lead(active_pkg);
        h.allow_speculative_boost = last_cortex_consensus.allow_speculative_boost;
        return h;
    };
    const auto is_passive_media_only = [&](const ContextDecision& ctx) noexcept {
        return ctx.mode == ContextMode::Interactive &&
               ctx.media_pipeline_active &&
               !ctx.camera_boost_active &&
               ctx.touch_hold_remaining_ms == 0U &&
               live_status.render_pressure < 0.35 &&
               live_status.cpu_psi.value_or(0.0) < 12.0 &&
               live_status.gpu_busy_pct.value_or(0.0) < 25.0;
    };
    const auto build_envelope_telemetry = [&](const std::string& fg_pkg = {}) noexcept {
        const std::string& active_pkg = fg_pkg.empty() ? last_fg.package_name : fg_pkg;
        EnvelopeTelemetry e{};
        e.cpu_psi = live_status.cpu_psi.value_or(0.0);
        e.gpu_busy_pct = live_status.gpu_busy_pct.value_or(0.0);
        e.render_pressure = live_status.render_pressure;
        e.passive_media_only = is_passive_media_only(live_status.ctx);
        e.scheduler_responsiveness_scale = symbiotic_plan.scheduler_responsiveness_scale;
        e.thermal_stepdown_lead = compute_effective_thermal_lead(active_pkg);
        e.jank_ratio = live_status.jank_ratio;
        e.low_battery_eco = live_status.low_battery_eco;
        e.gpu_headroom_scale = symbiotic_plan.gpu_headroom_scale;
        return e;
    };

    const auto collect_semantic_leaves = [&]() {
        std::vector<std::string> leaves;
        for (const auto& k : semantic_knobs.knobs()) {
            if (std::find(leaves.begin(), leaves.end(), k.leaf) == leaves.end()) {
                leaves.push_back(k.leaf);
            }
        }
        return leaves;
    };
    live_status.semantic_stats = semantic_knobs.stats();
    live_status.semantic_knob_leaves = collect_semantic_leaves();
    live_status.oem_yielded_paths = oem_map.permanently_yielded_paths();
    uint64_t last_refresh_check_ms = 0U;
    double active_outdoor_shift_c = 0.0;
    bool ladder_guard_latched = false;

    const auto collect_contended_paths = [&](uint64_t now_ms) {
        return oem_map.active_contended_paths(now_ms);
    };

    // Single-source active actuator pipeline shared by both the 1s control tick and the 200ms
    // fast foreground-switch path so actuator rules, thermal guard gates, and bypass transitions
    // can never diverge between fast and slow paths.
    const auto apply_active_actuators = [&](const ForegroundAppInfo& fg,
                                            const std::vector<int32_t>& sf_tids,
                                            uint64_t now_ms,
                                            bool is_screen_off,
                                            bool effective_guard,
                                            bool fast_path,
                                            float soc_temp_c,
                                            uint64_t clock_override,
                                            StorageMemoryTelemetry* out_storage_tel = nullptr,
                                            bool* out_battery_sampled = nullptr) {
        const auto chain_tids = is_screen_off
            ? std::vector<int32_t>{}
            : build_fg_chain_tids(fg, live_status.ctx.camera_boost_active, clock_override);
        const auto helper_tids = is_screen_off ? std::vector<int32_t>{} : fg.helper_tids;
        if (boot_dec.allow_uclamp) {
            thread_scheduler.apply(
                live_status.ctx.mode, live_status.ctx.effective_profile,
                live_status.capacity_scale, effective_guard,
                config.enable_frame_smoothness, sf_tids, chain_tids,
                build_thread_demand(now_ms, fg.package_name), helper_tids);
        }
        const auto sysfs_ctx = build_sysfs_ctx(live_status.ctx, now_ms, fg);
        const auto storage_tel = build_storage_telemetry(last_mem_snap);
        if (out_storage_tel != nullptr) {
            *out_storage_tel = storage_tel;
        }
        if (boot_dec.allow_storage_and_symbiotic) {
            storage_memory.apply(
                topo, sysfs_ctx, live_status.ctx.effective_profile,
                config.enable_storage_burst, config.enable_memory_guard, now_ms,
                storage_tel);
        }
        if (boot_dec.allow_envelope_and_semantic) {
            auto sem_hints = build_symbiotic_hints(fg.package_name);
            sem_hints.io_psi = storage_tel.io_psi;
            sem_hints.battery_temp_c = live_status.battery_temp;
            sem_hints.p99_deadline_util = live_status.p99_available ? live_status.p99_deadline_util : -1.0;
            sem_hints.render_pressure = live_status.render_pressure;
            sem_hints.runqueue_delay_ms = live_status.runqueue_delay_ms;
            sem_hints.refault_file_per_sec = storage_tel.refault_file_per_sec;
            sem_hints.direct_reclaim_storm = storage_tel.direct_reclaim_storm;
            sem_hints.cortex_performance_veto = !last_cortex_consensus.allow_performance_governor;
            semantic_knobs.apply(
                sysfs_ctx.mode, live_status.ctx.effective_profile,
                live_status.capacity_scale, effective_guard,
                config.enable_thermal_pacing || config.enable_storage_burst,
                last_mem_snap.valid ? last_mem_snap.available_ratio() : 0.45,
                storage_tel.mem_psi, now_ms,
                is_passive_media_only(live_status.ctx),
                sem_hints);
            bool any_gov_changed = false;
            for (size_t ci = 0U; ci < topo.cpu_clusters.size(); ++ci) {
                if (probe.refresh_cluster_governor(topo.cpu_clusters[ci])) {
                    any_gov_changed = true;
                    if (ci < live_status.topo.cpu_clusters.size()) {
                        live_status.topo.cpu_clusters[ci] = topo.cpu_clusters[ci];
                    }
                }
            }
            if (any_gov_changed) {
                thermal_envelope.on_governor_changed(topo);
            }
        }
        if (boot_dec.allow_envelope_and_semantic || (!fast_path && effective_guard)) {
            thermal_envelope.apply(
                topo, sysfs_ctx.mode, live_status.ctx.effective_profile,
                live_status.capacity_scale, effective_guard,
                config.enable_thermal_pacing,
                build_envelope_telemetry(fg.package_name), now_ms);
        }
        if (!fast_path) {
            longevity.monitor_battery_thermals(soc_temp_c);
        }
        if (!fast_path || config.bypass_on_gaming || config.auto_gaming_thermal_bypass) {
            // Gate automatic gaming bypass by Brain 7/Brain 0 Unplugged, ScreenOff, and Observing vetoes;
            // allow HardwareLongevityManager to observe SOC <= 20% directly so bypass_reason honestly reports "soc_floor".
            const bool cortex_plugged_ok =
                (last_cortex_consensus.veto_mask &
                 (v6::CortexVeto::kUnplugged | v6::CortexVeto::kScreenOff | v6::CortexVeto::kObserving)) == 0U;
            (void)longevity.apply_power_control(
                config.bypass_charging,
                live_status.ctx.mode == ContextMode::Gaming,
                config.bypass_on_gaming && cortex_plugged_ok,
                config.charge_limit_pct,
                config.auto_gaming_thermal_bypass && cortex_plugged_ok,
                active_outdoor_shift_c);
            const bool now_bypass = longevity.is_bypass_active();
            if (now_bypass != prev_bypass_active) {
                live_status.battery = longevity.sample_battery_telemetry();
                if (out_battery_sampled != nullptr) *out_battery_sampled = true;
                decision_journal.record(
                    clock_epoch_ms(), "power",
                    now_bypass ? "BypassEngaged" : "BypassReleased",
                    now_bypass ? ("Charging bypassed (" + live_status.battery.bypass_reason + ")")
                               : "Restored OEM charging path",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                prev_bypass_active = now_bypass;
            }
        }
    };

    const std::string live_status_dir = resolve_live_status_dir(state_dir);
    int fg_timer_fd = -1;
    int thermal_timer_fd = -1;
    bool timers_in_screen_off = false;
    bool awake_idle_cool_active = false;
    bool active_fg_idle_cool = false;
    uint32_t active_thermal_interval_ms = 0U;
    uint64_t last_status_write_ms = 0U;
    ContextMode prev_published_mode = live_status.ctx.mode;
    bool prev_published_guard = live_status.thermal_guard;
    bool prev_published_emergency = live_status.thermal_emergency;
    bool prev_published_bypass = false;

    const auto update_timer_cadence = [&](bool is_screen_off, bool charging_or_warm,
                                          bool fire_fg_now, bool fire_thermal_now,
                                          bool awake_idle_cool = false) {
        if (sim_mode) return;
        const uint32_t base_ms = std::clamp(config.temp_monitor_interval_ms, 1000u, 60000u);
        const uint32_t target_thermal_ms = is_screen_off
            ? std::max(base_ms, charging_or_warm ? 4000u : 10000u)
            : (awake_idle_cool ? std::max(base_ms, 3000u) : base_ms);
        const bool target_fg_idle_cool = !is_screen_off && awake_idle_cool;
        live_status.awake_cadence_hz = target_thermal_ms > 0u
            ? (1000.0 / static_cast<double>(target_thermal_ms))
            : 1.0;
        if (!fire_fg_now && !fire_thermal_now &&
            is_screen_off == timers_in_screen_off &&
            target_thermal_ms == active_thermal_interval_ms &&
            target_fg_idle_cool == active_fg_idle_cool) {
            return;
        }
        timers_in_screen_off = is_screen_off;
        active_thermal_interval_ms = target_thermal_ms;
        active_fg_idle_cool = target_fg_idle_cool;
        if (fg_timer_fd >= 0) {
            itimerspec fts{};
            if (!is_screen_off) {
                const long fg_ns = awake_idle_cool ? 500'000'000L : 200'000'000L;
                fts.it_interval.tv_sec = 0;
                fts.it_interval.tv_nsec = fg_ns;
                fts.it_value.tv_sec = 0;
                fts.it_value.tv_nsec = fire_fg_now ? 50'000'000L : fg_ns;
            }
            (void)::timerfd_settime(fg_timer_fd, 0, &fts, nullptr);
        }
        if (thermal_timer_fd >= 0) {
            itimerspec tts{};
            tts.it_interval.tv_sec = target_thermal_ms / 1000u;
            tts.it_interval.tv_nsec = (target_thermal_ms % 1000u) * 1'000'000L;
            if (fire_thermal_now) {
                tts.it_value.tv_sec = 0;
                tts.it_value.tv_nsec = 50'000'000L;
            } else {
                tts.it_value = tts.it_interval;
            }
            (void)::timerfd_settime(thermal_timer_fd, 0, &tts, nullptr);
        }
    };

    const auto handle_touch = [&](uint64_t now_ms) {
        if (config.inspection_mode || live_status.thermal_emergency) return;
        last_touch_event_ms = now_ms;
        last_awake_activity_ms = now_ms;
        awake_idle_cool_active = false;
        if (last_screen_off) {
            last_screen_off = probe.is_screen_off(topo);
            if (last_screen_off) return;
            // Instant wake-up: re-arm 200 ms foreground timer and base thermal timer within 50 ms.
            update_timer_cadence(false, false, true, true, false);
        } else if (active_fg_idle_cool || active_thermal_interval_ms > std::clamp(config.temp_monitor_interval_ms, 1000u, 60000u)) {
            // Instant <5ms snap-back from 0.33 Hz awake-idle cadence to active 200 ms foreground cadence on touch.
            update_timer_cadence(false, false, true, false, false);
        }
        const uint64_t ctx_clock_override = sim_mode ? now_ms : 0ULL;
        feedforward_freeze_until_ms = std::max<uint64_t>(feedforward_freeze_until_ms, now_ms + uint64_t{700});
        last_touch_event_ms = now_ms;
        context_engine.notify_touch(now_ms);
        if (boot_dec.boot_settle_active) {
            // Touch-Aware Soft Bypass during BOOT_SETTLE: light per-TID UI/SF UClamp ONLY for real apps
            // (never system launchers), keeping 0 sysfs writes and 0 storage preread.
            const bool real_app = !last_fg.package_name.empty() &&
                                  !ContextEngine::is_system_launcher_package(last_fg.package_name);
            if (real_app && !live_status.thermal_guard && !live_status.ctx.app_excluded) {
                const auto sf_tids = context_engine.resolve_surfaceflinger_tids(ctx_clock_override);
                ThreadDemandContext soft_demand = build_thread_demand(now_ms);
                soft_demand.symbiotic_cpu_scale = 0.88;
                thread_scheduler.apply(
                    ContextMode::Interactive, live_status.ctx.effective_profile,
                    live_status.capacity_scale, live_status.thermal_guard,
                    config.enable_frame_smoothness, sf_tids, last_fg.critical_tids,
                    soft_demand, {});
                live_status.thread_stats = thread_scheduler.stats();
            }
            return;
        }
        if (live_status.ctx.mode == ContextMode::Efficiency && !live_status.ctx.app_excluded) {
            ContextSignalInput sig{};
            sig.now_ms = now_ms;
            sig.screen_off = false;
            sig.thermal_guard = live_status.thermal_guard;
            sig.cpu_util_pct = live_status.cpu_util_pct;
            sig.gpu_busy_pct = live_status.gpu_busy_pct;
            sig.foreground_pid = last_fg.pid;
            sig.foreground_package = last_fg.package_name;
            sig.has_game_thread = last_fg.has_game_thread;
            sig.is_camera_app = config.enable_camera_boost && last_fg.is_camera_app;
            sig.has_media_thread = last_fg.has_media_thread;
            sig.refresh_hz = topo.refresh_hz;
            sig.low_battery_eco = live_status.low_battery_eco;
            sig.graphics_api = last_fg.graphics_api;
            sig.cpu_util_valid = true;
            last_touch_event_ms = now_ms;
            live_status.ctx = context_engine.evaluate(sig);
            live_status.autonomous_regime = compute_autonomous_regime(live_status);
            const auto sf_tids = context_engine.resolve_surfaceflinger_tids(ctx_clock_override);
            const auto chain_tids = build_fg_chain_tids(last_fg, live_status.ctx.camera_boost_active, ctx_clock_override);
            thread_scheduler.apply(
                live_status.ctx.mode, live_status.ctx.effective_profile,
                live_status.capacity_scale, live_status.thermal_guard,
                config.enable_frame_smoothness, sf_tids, chain_tids,
                build_thread_demand(now_ms), last_fg.helper_tids);
            live_status.thread_stats = thread_scheduler.stats();
        }
    };

    const auto handle_config_reload = [&](uint64_t) {
        thread_scheduler.reset_all();
        semantic_knobs.rollback_all();
        synaptic_cortex.reset();
        last_cortex_consensus = v6::CortexConsensus{};
        longevity.restore_oem_baseline();
        prev_bypass_active = false;
        (void)baseline.rollback_all();
        oem_map.reset_transient_cooldowns();
        storage_memory.reset_contention();
        thermal_envelope.reset_contention();
        config = load_active_config();
        topo = probe.discover();
        frame_pacing.discover(sysfs_root, procfs_root, topo.vblank_irq_token);
        frame_pacing_quarantine_logged = false;
        semantic_knobs.discover(topo, sysfs_root, procfs_root);
        apply_config_to_subsystems();
        pid_initialized = false;
        last_scale_dir = 0;
        pid_controller = engine::new_controller({
            config.pid_kp, config.pid_ki, config.pid_kd, pid_target_pressure(pid_target_fallback)});
        live_status.config = config;
        live_status.topo = topo;
        live_status.frame_pacing_available = frame_pacing.verified();
        live_status.frame_pacing_verified = frame_pacing.verified();
        live_status.frame_pacing_source = frame_pacing.active_source().empty() ? "unavailable" : frame_pacing.active_source();
        live_status.semantic_stats = semantic_knobs.stats();
        live_status.semantic_knob_leaves = collect_semantic_leaves();
        live_status.oem_yielded_paths = oem_map.permanently_yielded_paths();
        system_learner.reload_from_disk(kVersion, topo.kernel_version, rom_fp, clock_epoch_ms());
        live_status.system_learning = system_learner.snapshot();
        if (!sim_mode && live_status.system_learning.active &&
            live_status.system_learning.trigger == "manual_restart" &&
            live_status.system_learning.active_observed_sec == 0U) {
            app_dna.initialize(state_dir);
            edp_calibrator.initialize(state_dir, topo.kernel_version, rom_fp);
            causal_verifier.initialize(state_dir, topo.kernel_version, rom_fp);
            thermal_twin.clear_all();
            thermal_twin.initialize(state_dir, topo.kernel_version, rom_fp);
            thermal_model->reset();
            live_status.thermal_twin_flushes = 0U;
            live_status.app_dna_learned = app_dna.learned_count();
            live_status.app_dna_entries = app_dna.snapshot_entries();
            live_status.silicon_edp = edp_calibrator.snapshot();
            live_status.causal_domains = causal_verifier.snapshot_all();
            live_status.causal_effective_count = causal_verifier.effective_count();
            live_status.causal_bypassed_count = causal_verifier.bypassed_count();
        }
        if (!sim_mode && config.auto_disable_conflicts) {
            for (const auto& mod_id : detect_active_conflicting_modules()) {
                if (disable_conflicting_module(mod_id)) {
                    emit_log(false, "[CoreFlow] Auto-disabled conflicting module (reboot required): " + mod_id);
                }
            }
        }
        live_status.conflicting_modules_json = read_conflicting_modules_json();
        live_status.ctx.effective_profile = context_engine.profile();
        live_status.autonomous_regime = compute_autonomous_regime(live_status);
        if (!sim_mode) {
            active_thermal_interval_ms = 0U;
            // Fire the first post-reload actuation tick promptly (50 ms) so new settings apply immediately.
            update_timer_cadence(
                last_screen_off,
                live_status.battery.charging || live_status.thermal_guard,
                !last_screen_off,
                true);
            emit_log(false, std::string("[CoreFlow] Configuration reloaded (mode=autonomous, paused=") +
                     (config.inspection_mode ? "yes" : "no") + ").");
        }
        decision_journal.record(
            clock_epoch_ms(), "context", "ConfigReload",
            config.inspection_mode ? "Paused (OEM A/B inspection mode)"
                                   : (std::string("Zero-Profile Autonomous") +
                                      (config.bypass_charging ? " | Bypass ON" : "")),
            "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        live_status.episodes = decision_journal.recent(16U);
        if (!sim_mode) {
            (void)write_status_snapshot(build_status_json(live_status), live_status_dir);
        }
    };

    // Main control path (default 1000 ms): Thermal + PSI + Online RLS/MLP + Rust PID + Dual-Timescale Equilibrium + Orthogonal Symbiotic Orchestrator
    const auto run_control_tick = [&](uint64_t now_ms, double elapsed) {
        if (now_ms >= live_status.session.started_steady_ms) {
            live_status.session.uptime_sec = (now_ms - live_status.session.started_steady_ms) / 1000ULL;
        }

        const auto tb = thermal_mon.sample_bundle(true, sim_mode ? (now_ms * 1'000'000ULL) : 0ULL);
        auto thermal = tb.assessment;
        const float soc_temp = tb.composite_celsius;
        const float batt_temp = tb.battery_celsius;
        double skin_temp = -1.0;
        for (const auto& r : tb.assessment.readings) {
            if (r.valid && r.category == 3 && std::isfinite(r.celsius) && r.celsius > 0.0f && r.celsius < 100.0f) {
                skin_temp = std::max(skin_temp, static_cast<double>(r.celsius));
            }
        }

        if (!thermal.available && (tb.profile.total_valid_sensors > 0 || soc_temp >= 0.0f || skin_temp > 0.0 || batt_temp > 0.0f)) {
            const auto fallback = evaluate_generic_thermal_fallback({
                .soc_temp_celsius = soc_temp,
                .skin_temp_celsius = skin_temp > 0.0 ? static_cast<float>(skin_temp) : tb.skin_celsius,
                .battery_temp_celsius = batt_temp,
                .chassis_recover_celsius = config.thermal_recover_celsius,
                .chassis_trip_celsius = config.thermal_trip_celsius,
                .emergency_margin_celsius = config.thermal_emergency_margin_celsius,
            });
            if (fallback.available) {
                thermal.available = fallback.available;
                thermal.fallback_active = fallback.fallback_active;
                thermal.pressure = fallback.pressure;
                thermal.source = fallback.source;
                thermal.sensor = fallback.sensor;
                thermal.emergency = fallback.emergency;
            }
        }
        if (!pid_initialized || pid_target_fallback != thermal.fallback_active) {
            pid_target_fallback = thermal.fallback_active;
            pid_controller = engine::new_controller({
                config.pid_kp, config.pid_ki, config.pid_kd, pid_target_pressure(pid_target_fallback)});
            pid_initialized = true;
        }

        const bool prev_screen_off = last_screen_off;
        const bool screen_off = probe.is_screen_off(topo);
        last_screen_off = screen_off;
        if (!screen_off && (last_refresh_check_ms == 0U || now_ms >= last_refresh_check_ms + 5000ULL)) {
            last_refresh_check_ms = now_ms;
            if (const auto live_hz = probe.read_live_refresh_hz(topo)) {
                topo.refresh_hz = *live_hz;
                live_status.topo.refresh_hz = *live_hz;
            }
        }
        const double cpu_util = cpu_sampler.sample();
        const auto gpu_busy = screen_off ? std::optional<double>{} : probe.read_gpu_busy_pct(topo);
        const auto cpu_psi = probe.read_psi_avg10("cpu");
        const auto mem_psi = probe.read_psi_avg10("memory");
        const auto io_psi = probe.read_psi_avg10("io");
        last_mem_snap = probe.read_memory_snapshot();

        // Feed-Forward Pre-Emptive Cancel detector:
        // Arm a 700ms UClamp-trim freeze when d(GPU)/dt >= 25%/s or sudden Linux PSI stall spike occurs.
        if (!screen_off) {
            bool transient_spike = false;
            if (gpu_busy.has_value() && std::isfinite(*gpu_busy)) {
                if (prev_gpu_busy_ff >= 0.0) {
                    const double d_gpu_dt = (*gpu_busy - prev_gpu_busy_ff) / elapsed;
                    if (d_gpu_dt >= 25.0 || (*gpu_busy - prev_gpu_busy_ff) >= 18.0) {
                        transient_spike = true;
                    }
                }
                prev_gpu_busy_ff = *gpu_busy;
            }
            if (cpu_psi.has_value() && std::isfinite(*cpu_psi)) {
                if (prev_cpu_psi_ff >= 0.0 && (*cpu_psi - prev_cpu_psi_ff) >= 6.0) {
                    transient_spike = true;
                }
                prev_cpu_psi_ff = *cpu_psi;
            }
            if (io_psi.has_value() && std::isfinite(*io_psi)) {
                if (prev_io_psi_ff >= 0.0 && (*io_psi - prev_io_psi_ff) >= 8.0) {
                    transient_spike = true;
                }
                prev_io_psi_ff = *io_psi;
            }
            if (transient_spike) {
                feedforward_freeze_until_ms = std::max<uint64_t>(feedforward_freeze_until_ms, now_ms + uint64_t{700});
            }
        } else {
            prev_gpu_busy_ff = -1.0;
            prev_cpu_psi_ff = -1.0;
            prev_io_psi_ff = -1.0;
        }

        live_status.soc_temp = soc_temp;
        live_status.battery_temp = batt_temp;
        live_status.battery = longevity.sample_and_update_cell_health(now_ms);
        live_status.low_battery_eco = compute_low_battery_eco(live_status.battery);
        if (live_status.battery.degraded_cell_shield != prev_cell_shield_active) {
            prev_cell_shield_active = live_status.battery.degraded_cell_shield;
            decision_journal.record(
                clock_epoch_ms(), "power",
                prev_cell_shield_active ? "DegradedCellShieldEngaged" : "DegradedCellShieldReleased",
                prev_cell_shield_active
                    ? ("Protected worn cell (" + live_status.battery.cell_health_reason +
                       ", grade=" + live_status.battery.cell_health_grade + ")")
                    : "Battery cell telemetry returned to normal operating range",
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        }
        live_status.thermal_pressure = thermal.pressure;
        live_status.thermal_source = thermal.source;
        live_status.thermal_zones = collect_thermal_zones(tb);
        live_status.cpu_util_pct = cpu_util;
        live_status.gpu_busy_pct = gpu_busy;
        live_status.cpu_psi = cpu_psi;
        live_status.mem_psi = mem_psi;
        live_status.io_psi = io_psi;
        live_status.memory = last_mem_snap;
        live_status.cluster_cur_khz.clear();
        if (!screen_off) {
            live_status.cluster_cur_khz.reserve(topo.cpu_clusters.size());
            bool ext_gov_changed = false;
            for (size_t ci = 0U; ci < topo.cpu_clusters.size(); ++ci) {
                if (probe.refresh_cluster_governor(topo.cpu_clusters[ci])) {
                    ext_gov_changed = true;
                    if (ci < live_status.topo.cpu_clusters.size()) {
                        live_status.topo.cpu_clusters[ci] = topo.cpu_clusters[ci];
                    }
                }
                live_status.cluster_cur_khz.push_back(
                    probe.read_cluster_cur_freq_khz(topo.cpu_clusters[ci]).value_or(0U));
            }
            if (ext_gov_changed) {
                thermal_envelope.on_governor_changed(topo);
            }
        }

        if (std::isfinite(soc_temp) && soc_temp > 0.0f) {
            ++live_status.session.temp_samples;
            live_status.session.temp_sum_celsius += static_cast<double>(soc_temp);
            if (live_status.session.peak_soc_temp_celsius < 0.0 ||
                static_cast<double>(soc_temp) > live_status.session.peak_soc_temp_celsius) {
                live_status.session.peak_soc_temp_celsius = static_cast<double>(soc_temp);
            }
        }

        // Zero-DC-bias complementary chassis fuser: smoothly interpolates 1°C integer battery sensors
        // using fine skin / board_average (xo-therm / ap_therm) AC detail without altering DC truth.
        // Hard thermal safety cutoffs (>= 44C guard, >= 58C emergency) & batteryTemp stay on raw batt_temp.
        const double fused_chassis_c = chassis_fuser.update(
            static_cast<double>(batt_temp),
            skin_temp,
            static_cast<double>(tb.profile.board_average),
            elapsed);
        live_status.thermal_chassis_fused = chassis_fuser.fused_active();
        live_status.thermal_battery_coarse_1c = chassis_fuser.battery_coarse_1c();

        const auto record_history_and_publish = [&](bool refresh_battery) {
            if (refresh_battery) {
                live_status.battery = longevity.sample_battery_telemetry();
            }
            live_status.low_battery_eco = compute_low_battery_eco(live_status.battery);
            live_status.autonomous_regime = compute_autonomous_regime(live_status);
            live_status.app_dna_entries = app_dna.snapshot_entries();
            live_status.contended_paths = collect_contended_paths(now_ms);
            live_status.oem_yielded_paths = oem_map.permanently_yielded_paths();
            if (live_status.contended_paths.size() > prev_contended_count) {
                std::string node_label = std::to_string(live_status.contended_paths.size()) + " sysfs node(s)";
                if (!live_status.contended_paths.empty()) {
                    const auto& first_path = live_status.contended_paths.front();
                    const auto slash = first_path.find_last_of('/');
                    const std::string leaf = slash != std::string::npos ? first_path.substr(slash + 1U) : first_path;
                    if (!leaf.empty()) {
                        node_label = live_status.contended_paths.size() == 1U
                            ? leaf
                            : (leaf + " +" + std::to_string(live_status.contended_paths.size() - 1U));
                    }
                }
                decision_journal.record(
                    clock_epoch_ms(), "thermal", "OEMContention",
                    "Yielded " + node_label + " to OEM cooldown",
                    "oem_yield", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            } else if (live_status.contended_paths.empty() && prev_contended_count > 0U) {
                decision_journal.record(
                    clock_epoch_ms(), "thermal", "OEMRecovery",
                    "Re-acquired full sysfs ownership after cooldown",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            prev_contended_count = live_status.contended_paths.size();
            const size_t active_nodes = baseline.modified_node_count();
            live_status.baseline_nodes = active_nodes;
            live_status.recovery_pending = active_nodes > 0U;
            live_status.locked_nodes = baseline.locked_node_count();
            live_status.guarded_nodes = baseline.guarded_node_count();
            live_status.guarded_paths = baseline.guarded_node_paths();
            live_status.quarantined_nodes = coordinator.quarantined_node_count(now_ms);
            live_status.total_tamper_events = coordinator.total_tamper_events();
            live_status.tamper_events = coordinator.recent_tamper_events(12U);
            live_status.symbiotic_regime = symbiotic_plan.regime;
            live_status.memory_bus_scale = symbiotic_plan.memory_bus_scale;
            live_status.gpu_headroom_scale = symbiotic_plan.gpu_headroom_scale;
            live_status.waterfill_power_transfer_pct = symbiotic_plan.waterfill_power_transfer_pct;
            live_status.scheduler_responsiveness_scale = symbiotic_plan.scheduler_responsiveness_scale;
            live_status.thermal_stepdown_lead = compute_effective_thermal_lead(last_fg.package_name);
            live_status.coupling_mask = symbiotic_plan.coupling_mask;
            live_status.thermal_twin_flushes = thermal_twin.prior().flush_count;
            live_status.app_dna_flush_count = app_dna.flush_count();
            live_status.causal_domains = causal_verifier.snapshot_all();
            live_status.causal_effective_count = causal_verifier.effective_count();
            live_status.causal_bypassed_count = causal_verifier.bypassed_count();
            live_status.causal_flush_count = causal_verifier.flush_count();
            live_status.episodes = decision_journal.recent(16U);
            ++live_status.session.scale_samples;
            live_status.session.scale_sum += live_status.capacity_scale;
            const uint64_t sample_ts = clock_epoch_ms();
            live_status.history.push_back(HistoryPoint{
                .ts_ms = sample_ts,
                .soc_temp = soc_temp >= 0.0f ? static_cast<double>(soc_temp) : -1.0,
                .thermal_pressure = thermal.pressure,
                .cpu_util_pct = cpu_util,
                .capacity_scale = live_status.capacity_scale,
                .mode = live_status.thermal_emergency ? "THERMAL_EMERGENCY"
                        : live_status.thermal_guard ? "THERMAL_GUARD"
                        : live_status.boot_settle_active ? "BOOT_SETTLE"
                        : ContextEngine::mode_name(live_status.ctx.mode),
            });
            if (live_status.history.size() > 60U) {
                live_status.history.erase(live_status.history.begin());
            }
            // Compute jitter-free thermal rise/cool velocity (°C/min) via Rust OLS ring buffer
            // using monotonic steady_clock timestamps and an EWMA-damped composite chassis+die
            // temperature (tau = 15s) so 1-second CPU die bursts never trigger fake ±25°/m swings.
            double raw_trend_c = -1.0;
            const double slow_chassis_c =
                (std::isfinite(fused_chassis_c) && fused_chassis_c > 0.0) ? fused_chassis_c
                : (std::isfinite(batt_temp) && batt_temp > 0.0f) ? static_cast<double>(batt_temp)
                : (std::isfinite(skin_temp) && skin_temp > 0.0) ? skin_temp
                : -1.0;
            if (slow_chassis_c > 0.0 && std::isfinite(soc_temp) && soc_temp > 0.0f) {
                const double die_w = chassis_fuser.fused_active() ? 0.12 : 0.35;
                raw_trend_c = (1.0 - die_w) * slow_chassis_c + die_w * static_cast<double>(soc_temp);
            } else if (slow_chassis_c > 0.0) {
                raw_trend_c = slow_chassis_c;
            } else if (std::isfinite(soc_temp) && soc_temp > 0.0f) {
                raw_trend_c = static_cast<double>(soc_temp);
            }
            if (raw_trend_c > 0.0 && std::isfinite(raw_trend_c)) {
                if (thermal_trend_ewma_c <= 0.0 || !std::isfinite(thermal_trend_ewma_c)) {
                    thermal_trend_ewma_c = raw_trend_c;
                } else {
                    const double alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 15.0);
                    thermal_trend_ewma_c += alpha * (raw_trend_c - thermal_trend_ewma_c);
                }
            }
            const double trip_c = slow_chassis_c > 0.0
                ? std::clamp(static_cast<double>(config.thermal_trip_celsius), 40.0, 52.0)
                : std::clamp(static_cast<double>(config.thermal_trip_celsius) + 30.0, 72.0, 82.0);
            const auto trend = thermal_trend->push_sample(
                now_ms,
                thermal_trend_ewma_c,
                trip_c);
            live_status.thermal_velocity_cpm = trend.velocity_cpm;
            // Online RC chassis identification: total system power (discharging only) vs the
            // slow chassis node. Charging/unknown power poisons the step instead of fabricating data.
            {
                const bool power_ok = live_status.battery.available && !live_status.battery.charging &&
                                      std::isfinite(live_status.battery.power_mw) &&
                                      live_status.battery.power_mw > 0.0;
                const double model_temp = slow_chassis_c > 0.0 ? slow_chassis_c : -1.0;
                live_status.thermal_model = thermal_model->push_sample(
                    now_ms, model_temp,
                    power_ok ? live_status.battery.power_mw / 1000.0 : -1.0,
                    kChassisTargetCelsius);
                thermal_twin.observe_live_model(
                    live_status.thermal_model.valid,
                    live_status.thermal_model.r_theta_c_per_w,
                    live_status.thermal_model.tau_s,
                    live_status.thermal_model.confidence);
            }
            // Adaptive Screen-Off Sleep: disarm 200ms foreground timer and slow control cadence
            // during ScreenOff (10s cool / 4s charging-or-warm), restoring immediately on wake.
            const bool charging_or_warm =
                live_status.battery.charging || live_status.thermal_guard || live_status.thermal_emergency ||
                (std::isfinite(soc_temp) && soc_temp >= 45.0f) ||
                (std::isfinite(batt_temp) && batt_temp >= 39.0f);
            if (screen_off) {
                awake_idle_cool_active = false;
            }
            update_timer_cadence(
                screen_off, charging_or_warm, prev_screen_off && !screen_off, false,
                !screen_off && awake_idle_cool_active);
            if (!sim_mode) {
                const bool now_bypass = longevity.is_bypass_active();
                const bool status_urgent =
                    !screen_off ||
                    live_status.ctx.mode != prev_published_mode ||
                    live_status.thermal_guard != prev_published_guard ||
                    live_status.thermal_emergency != prev_published_emergency ||
                    now_bypass != prev_published_bypass ||
                    last_status_write_ms == 0U ||
                    now_ms < last_status_write_ms ||
                    (now_ms - last_status_write_ms >= 15'000ULL);
                if (status_urgent) {
                    last_status_write_ms = now_ms;
                    prev_published_mode = live_status.ctx.mode;
                    prev_published_guard = live_status.thermal_guard;
                    prev_published_emergency = live_status.thermal_emergency;
                    prev_published_bypass = now_bypass;
                    (void)write_status_snapshot(build_status_json(live_status), live_status_dir);
                }
            }
        };

        // Hard hardware safety cutoff (battery >= 58C or SoC >= 95C)
        if ((batt_temp > 0.0f && batt_temp >= 58.0f) || soc_temp >= 95.0f) {
            const bool entering_emergency = !live_status.thermal_emergency;
            live_status.thermal_emergency = true;
            live_status.thermal_guard = true;
            if (!live_status.session.prev_thermal_guard) {
                ++live_status.session.thermal_guard_events;
                live_status.session.prev_thermal_guard = true;
            }
            live_status.capacity_scale = 0.25;
            if (entering_emergency) {
                thread_scheduler.reset_all();
                semantic_knobs.rollback_all();
                longevity.restore_oem_baseline();
                prev_bypass_active = false;
                (void)baseline.rollback_all();
                decision_journal.record(
                    clock_epoch_ms(), "thermal", "EmergencyCutoff",
                    "Extreme thermal limit reached; restored OEM baseline",
                    "rolled_back", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                if (!sim_mode) {
                    emit_log(true, "[CoreFlow][Safety] Extreme thermal threshold reached; rolled back to OEM baseline.");
                }
            }
            record_history_and_publish(true);
            return;
        }
        live_status.thermal_emergency = false;

        // Both OEM thermal policy and dual-domain generic_fallback emit normalized 0..130 pressure
        // (65 = recovery threshold, 85 = thermal guard trip across chassis OR CPU silicon die).
        const bool thermal_guard =
            thermal.emergency || thermal.severity >= 3 || thermal.pressure >= 85.0 ||
            (live_status.thermal_guard && thermal.pressure > 65.0);
        if (thermal_guard && !live_status.session.prev_thermal_guard) {
            ++live_status.session.thermal_guard_events;
            decision_journal.record(
                clock_epoch_ms(), "thermal", "ThermalGuard",
                "Thermal Guard engaged; smoothly capping headroom",
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        } else if (!thermal_guard && live_status.session.prev_thermal_guard) {
            decision_journal.record(
                clock_epoch_ms(), "thermal", "ThermalRecovered",
                "Thermal Guard released; full headroom restored",
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        }
        live_status.session.prev_thermal_guard = thermal_guard;
        live_status.thermal_guard = thermal_guard;

        // 10s Hybrid CFW2/ONNX + Online RLS thermal & jank-risk lookahead (paused during ScreenOff)
        NeuralPrediction ai{};
        if (!screen_off) {
            const double charging_mw = live_status.battery.charging
                ? std::clamp(live_status.battery.power_mw, 0.0, 25000.0)
                : 0.0;
            ai = neural.infer_and_learn({
                .thermal_pressure = std::clamp(thermal.pressure, 0.0, 130.0),
                .cpu_psi = std::clamp(cpu_psi.value_or(0.0), 0.0, 100.0),
                .memory_psi = std::clamp(mem_psi.value_or(0.0), 0.0, 100.0),
                .io_psi = std::clamp(io_psi.value_or(0.0), 0.0, 100.0),
                .cpu_psi_valid = cpu_psi.has_value(),
                .memory_psi_valid = mem_psi.has_value(),
                .io_psi_valid = io_psi.has_value(),
                .current_scale = live_status.capacity_scale,
                .elapsed_seconds = elapsed,
                .gpu_busy_pct = std::clamp(gpu_busy.value_or(0.0), 0.0, 100.0),
                .render_pressure = std::clamp(live_status.render_pressure, 0.0, 1.0),
                .jank_ratio = live_status.jank_ratio >= 0.0 ? std::clamp(live_status.jank_ratio, 0.0, 1.0) : 0.0,
                .charging_power_mw = charging_mw,
            });
            live_status.ai_predicted_10s = ai.valid ? ai.predicted_pressure_10s : 0.0;
            live_status.ai_confidence = ai.valid ? ai.confidence : 0.0;
            live_status.ai_jank_risk = ai.valid ? ai.jank_risk : 0.0;
            live_status.ai_workload_class = ai.valid ? std::string(ai.workload_class) : "balanced";
            live_status.ai_backend = ai.valid ? std::string(ai.backend) : "embedded-rls-mlp";
        } else {
            live_status.ai_jank_risk = 0.0;
            live_status.ai_workload_class = "idle";
        }

        double eff_pressure = std::clamp(thermal.pressure, 0.0, 130.0);
        if (ai.valid && ai.confidence >= 0.55 && ai.predicted_pressure_10s > eff_pressure) {
            eff_pressure = std::clamp(0.70 * eff_pressure + 0.30 * ai.predicted_pressure_10s, 0.0, 130.0);
        }

        const auto pid_dec = pid_controller->step({
            eff_pressure, elapsed,
            std::clamp(cpu_psi.value_or(0.0), 0.0, 100.0),
            std::clamp(mem_psi.value_or(0.0), 0.0, 100.0),
            std::clamp(io_psi.value_or(0.0), 0.0, 100.0),
            cpu_psi.has_value(), mem_psi.has_value(), io_psi.has_value(),
            85.0, 65.0, 15.0, config.cpu_pressure_boost_pct,
            config.memory_pressure_guard_pct, config.io_pressure_guard_pct,
            config.enable_pid_equilibrium});
        bool equilibrium_guard = false;
        double tick_eq_chassis_c =
            (std::isfinite(batt_temp) && batt_temp >= 44.0f) ? static_cast<double>(batt_temp)
            : (chassis_fuser.fused_active() && std::isfinite(fused_chassis_c) && fused_chassis_c > 0.0)
                ? fused_chassis_c
                : (std::isfinite(batt_temp) && batt_temp > 0.0f ? static_cast<double>(batt_temp)
                                                                 : (skin_temp > 0.0 ? skin_temp : -1.0));
        active_eq_chassis_c = tick_eq_chassis_c;
        double tick_ambient_est_c = (model_ewma_init && model_conf_ewma >= 1.0) ? model_ta_ewma : 28.0;
        active_outdoor_shift_c = (tick_ambient_est_c > 35.0)
            ? std::clamp((tick_ambient_est_c - 35.0) * 0.30, 0.0, 1.5)
            : 0.0;
        double physics_target_scale = 1.0;
        double tick_electro_cap = 1.0;
        const double tick_prev_scale = std::isfinite(live_status.capacity_scale)
            ? std::clamp(live_status.capacity_scale, 0.25, 1.0)
            : 1.0;
        if (pid_dec.valid) {
            double scale = pid_dec.capacity_scale;
            if (ai.valid && ai.confidence >= 0.60 && ai.predicted_pressure_10s > 76.0) {
                // Smoothly blend advisory pre-damp across 76..82 pressure (no step cliff at 80.0),
                // keeping it bounded above 0.65 unless Thermal Guard is active.
                const double ai_floor = thermal_guard ? 0.25 : 0.65;
                const double ai_blend = std::clamp((ai.predicted_pressure_10s - 76.0) / 6.0, 0.0, 1.0);
                const double ai_cap = 1.0 - (1.0 - std::max(ai.recommended_scale, ai_floor)) * ai_blend;
                scale = std::min(scale, ai_cap);
            }
            if (thermal_guard) scale = std::min(scale, 0.75);

            // Phase-matched 30s EWMA of discharging power and applied capacity_scale:
            // Reconstructing unthrottled demand P_demand = P_ewma / s_ewma^alpha using the exact same
            // C0-blended silicon EDP exponent passed to Rust compute_thermal_equilibrium turns the
            // power-budget law into s_power = s_ewma * (P_budget / P_ewma)^(1/alpha), preserving an
            // exact overdamped fixed point at P_ewma == P_budget without step-cliffs or bounce.
            const auto edp_now = edp_calibrator.snapshot();
            live_status.silicon_edp = edp_now;
            const double edp_ewma_k = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 30.0);
            edp_alpha_ewma += edp_ewma_k * (std::clamp(edp_now.effective_exponent, 1.35, 2.80) - edp_alpha_ewma);
            edp_knee_ewma += edp_ewma_k * (std::clamp(edp_now.knee_scale, 0.55, 0.88) - edp_knee_ewma);
            edp_blend_ewma += edp_ewma_k * (std::clamp(edp_now.blend, 0.0, 1.0) - edp_blend_ewma);
            const double edp_alpha = std::clamp(edp_alpha_ewma, 1.35, 2.80);
            const bool discharging_power_ok =
                live_status.battery.available && !live_status.battery.charging &&
                std::isfinite(live_status.battery.power_mw) && live_status.battery.power_mw > 50.0;
            if (discharging_power_ok) {
                const double p_now_w = std::clamp(live_status.battery.power_mw / 1000.0, 0.1, 30.0);
                if (closed_loop_power_ewma_w <= 0.0 || !std::isfinite(closed_loop_power_ewma_w)) {
                    closed_loop_power_ewma_w = p_now_w;
                    closed_loop_scale_ewma = tick_prev_scale;
                } else {
                    const double alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 30.0);
                    closed_loop_power_ewma_w += alpha * (p_now_w - closed_loop_power_ewma_w);
                    closed_loop_scale_ewma += alpha * (tick_prev_scale - closed_loop_scale_ewma);
                }
            }
            const double demand_power_w =
                (closed_loop_power_ewma_w > 0.0 && std::isfinite(closed_loop_power_ewma_w))
                    ? (closed_loop_power_ewma_w / std::pow(std::clamp(closed_loop_scale_ewma, 0.45, 1.0), edp_alpha))
                    : live_status.thermal_model.avg_power_w;

            // Smooth 10s-decimated RLS thermal_model outputs so discrete 10-second model steps
            // never inject sawtooth reversals. Confidence ramps slower (50s) than power EWMA (30s)
            // so rising confidence never pulls capacity_scale downward during an idle cooling lull.
            const double m_alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 25.0);
            const double c_alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 50.0);
            if (live_status.thermal_model.valid &&
                std::isfinite(live_status.thermal_model.r_theta_c_per_w) &&
                std::isfinite(live_status.thermal_model.tau_s) &&
                std::isfinite(live_status.thermal_model.ambient_c)) {
                const double raw_conf = static_cast<double>(live_status.thermal_model.confidence);
                if (!model_ewma_init) {
                    model_ewma_init = true;
                    model_r_ewma = live_status.thermal_model.r_theta_c_per_w;
                    model_tau_ewma = live_status.thermal_model.tau_s;
                    model_ta_ewma = live_status.thermal_model.ambient_c;
                    model_conf_ewma = std::min(raw_conf, 45.0);
                } else {
                    model_r_ewma += m_alpha * (live_status.thermal_model.r_theta_c_per_w - model_r_ewma);
                    model_tau_ewma += m_alpha * (live_status.thermal_model.tau_s - model_tau_ewma);
                    model_ta_ewma += m_alpha * (live_status.thermal_model.ambient_c - model_ta_ewma);
                    model_conf_ewma += c_alpha * (raw_conf - model_conf_ewma);
                }
            } else if (model_ewma_init) {
                model_conf_ewma += c_alpha * (0.0 - model_conf_ewma);
                if (model_conf_ewma < 1.0) {
                    model_conf_ewma = 0.0;
                    model_ewma_init = false;
                }
            }
            const bool smooth_model_valid = model_ewma_init && model_conf_ewma >= 1.0;
            const uint32_t smooth_model_conf = static_cast<uint32_t>(
                std::clamp(std::llround(model_conf_ewma), 0LL, 100LL));
            tick_ambient_est_c = smooth_model_valid ? model_ta_ewma : 28.0;
            active_outdoor_shift_c = (tick_ambient_est_c > 35.0)
                ? std::clamp((tick_ambient_est_c - 35.0) * 0.30, 0.0, 1.5)
                : 0.0;

            const double eq_batt_c = tick_eq_chassis_c;
            // Anchor equilibrium to zero-DC-bias fused battery/chassis temperature (eq_batt_c) so
            // PCB-adjacent skin thermistors with +3..5 C static offsets above battery do not throttle
            // cool 37 C devices prematurely; still honor skin as fallback or >= 45 C hotspot safety.
            const double eq_skin_c = (eq_batt_c <= 0.0 || skin_temp >= 45.0) ? skin_temp : -1.0;
            const auto eq = engine::compute_thermal_equilibrium({
                static_cast<double>(soc_temp),
                eq_batt_c,
                eq_skin_c,
                live_status.thermal_velocity_cpm,
                scale,
                live_status.battery.charging,
                longevity.is_bypass_active(),
                live_status.ctx.mode == ContextMode::LaunchBurst,
                smooth_model_valid,
                smooth_model_conf,
                smooth_model_valid ? model_r_ewma : -1.0,
                smooth_model_valid ? model_tau_ewma : -1.0,
                smooth_model_valid ? model_ta_ewma : -1.0,
                demand_power_w,
                kChassisTargetCelsius,
                edp_alpha,
                edp_blend_ewma > 0.001 ? edp_knee_ewma : 0.0,
                edp_blend_ewma});
            live_status.charging_damped = eq.charging_damped;
            live_status.thermal_model_closed_loop = eq.model_closed_loop_active;
            live_status.effective_chassis_target_c = eq.effective_target_c;
            live_status.power_budget_mw = eq.power_budget_w >= 0.0 ? eq.power_budget_w * 1000.0 : -1.0;
            equilibrium_guard = eq.equilibrium_guard;

            // C0 Piecewise-Linear 4-Stage Smooth Thermal Physics Ladder (40.0C target / 42.0C hard ceiling)
            // + High-Ambient Outdoor Shift (up to 1.5C earlier engagement when ambient > 35.0C)
            // + 0.8C hard-guard hysteresis (zero step-cliffs, zero boundary chatter).
            double ladder_scale_cap = 1.0;
            if (std::isfinite(eq_batt_c) && eq_batt_c > 0.0) {
                const double eff_batt = eq_batt_c + active_outdoor_shift_c;
                const double knee_cap = (edp_blend_ewma > 0.1 && edp_knee_ewma >= 0.55)
                    ? std::clamp(edp_knee_ewma, 0.75, 0.88)
                    : 0.84;
                if (eff_batt >= 42.0 || (std::isfinite(batt_temp) && batt_temp >= 42.0f)) {
                    ladder_guard_latched = true;
                } else if (ladder_guard_latched && eff_batt < 41.2 && (!std::isfinite(batt_temp) || batt_temp < 41.2f)) {
                    ladder_guard_latched = false;
                }
                if (ladder_guard_latched) {
                    equilibrium_guard = true;
                    ladder_scale_cap = 0.62;
                } else if (eff_batt >= 40.5) {
                    const double t = std::clamp((eff_batt - 40.5) / 1.5, 0.0, 1.0);
                    ladder_scale_cap = 0.72 - t * (0.72 - 0.62);
                } else if (eff_batt >= 39.5) {
                    const double t = std::clamp((eff_batt - 39.5) / 1.0, 0.0, 1.0);
                    ladder_scale_cap = knee_cap - t * (knee_cap - 0.72);
                } else if (eff_batt >= 38.5) {
                    const double t = std::clamp((eff_batt - 38.5) / 1.0, 0.0, 1.0);
                    ladder_scale_cap = 0.94 - t * (0.94 - knee_cap);
                } else if (eff_batt > 38.0) {
                    const double t = std::clamp((eff_batt - 38.0) / 0.5, 0.0, 1.0);
                    ladder_scale_cap = 1.00 - t * (1.00 - 0.94);
                }
            } else {
                ladder_guard_latched = false;
            }

            // Law 4 — Electrochemical-Thermodynamic Coupling (I^2*R_int Joule heating & UVLO-margin):
            // Protects aged, cold, high-R_int, or swollen cells from peak current-spike brownouts and
            // internal electrolyte Joule heating while imposing 0% penalty on healthy cells.
            // Joule heating uses a 5s current EWMA (thermal inertia) while UVLO sag margin is instant.
            double electro_cap = 1.0;
            double cell_joule_mw = 0.0;
            {
                const auto& b = live_status.battery;
                if (b.available && !b.charging && !screen_off &&
                    std::isfinite(b.internal_resistance_mohm) &&
                    b.internal_resistance_mohm >= 10.0 && b.internal_resistance_mohm <= 2000.0 &&
                    std::isfinite(b.current_ma) && std::isfinite(b.voltage_mv) && b.voltage_mv > 2500.0) {
                    const double i_inst = std::clamp(std::abs(b.current_ma) / 1000.0, 0.0, 15.0);
                    if (electro_current_ewma_a < 0.0 || !std::isfinite(electro_current_ewma_a)) {
                        electro_current_ewma_a = i_inst;
                    } else {
                        const double i_alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 15.0) / 5.0);
                        electro_current_ewma_a += i_alpha * (i_inst - electro_current_ewma_a);
                    }
                    const double r_ohm = b.internal_resistance_mohm / 1000.0;
                    const double p_joule_w = electro_current_ewma_a * electro_current_ewma_a * r_ohm;
                    cell_joule_mw = p_joule_w * 1000.0;
                    const double v_drop = i_inst * r_ohm;
                    const double v_margin = std::max(0.0, (b.voltage_mv / 1000.0) - 3.35);
                    const double sag_ratio = v_drop / std::max(v_margin + v_drop, 0.15);
                    const double joule_cap = (p_joule_w > 0.35)
                        ? std::clamp(1.0 - (p_joule_w - 0.35) * 0.35, 0.72, 1.0)
                        : 1.0;
                    const double sag_cap = (sag_ratio > 0.35)
                        ? std::clamp(1.0 - (sag_ratio - 0.35) * 0.75, 0.68, 1.0)
                        : 1.0;
                    electro_cap = std::min(joule_cap, sag_cap);
                } else {
                    electro_current_ewma_a = -1.0;
                }
            }
            live_status.cell_joule_loss_mw = cell_joule_mw;
            live_status.electrochemical_scale_cap = electro_cap;
            tick_electro_cap = electro_cap;
            physics_target_scale = std::clamp(
                std::min({eq.effective_scale, ladder_scale_cap, electro_cap}), 0.25, 1.0);
        } else {
            pid_controller->reset();
            ladder_guard_latched = false;
            electro_current_ewma_a = -1.0;
            live_status.charging_damped = false;
            live_status.thermal_model_closed_loop = false;
            live_status.effective_chassis_target_c = kChassisTargetCelsius;
            live_status.power_budget_mw = -1.0;
            live_status.cell_joule_loss_mw = 0.0;
            live_status.electrochemical_scale_cap = 1.0;
        }
        const bool effective_thermal_guard = thermal_guard || equilibrium_guard;
        live_status.thermal_guard = effective_thermal_guard;

        std::vector<int32_t> sf_tids_tick;
        const uint64_t ctx_clock_override = sim_mode ? now_ms : 0ULL;
        if (!screen_off) {
            last_fg = context_engine.resolve_foreground_app(
                topo.cgroups.top_app_procs_path, ctx_clock_override);
            sf_tids_tick = context_engine.resolve_surfaceflinger_tids(ctx_clock_override);
            double rp = render_sampler.sample(last_fg.pid, last_fg.critical_tids, elapsed);
            // Universal zero-eBPF CPU runqueue starvation sensor (/proc/<pid>/task/<tid>/schedstat)
            const auto sched_sample = schedstat_sensor.sample(
                last_fg.pid, last_fg.critical_tids, sf_tids_tick, topo.refresh_hz, elapsed);
            live_status.schedstat_supported = schedstat_sensor.supported();
            live_status.runqueue_delay_ms = sched_sample.available ? sched_sample.peak_wait_ms : 0.0;
            live_status.starvation_pressure = sched_sample.starvation_pressure;
            if (sched_sample.available && sched_sample.exec_ratio > rp) {
                rp = sched_sample.exec_ratio;
            }
            if (sched_sample.starvation_pressure >= 0.35) {
                feedforward_freeze_until_ms = std::max<uint64_t>(feedforward_freeze_until_ms, now_ms + uint64_t{700});
            }
            // Universal zero-eBPF /proc/vmstat working-set refault & direct-reclaim thrashing sensor
            const auto vm_sample = vmstat_sensor.sample(now_ms, config.enable_memory_guard);
            live_status.vmstat_supported = vmstat_sensor.supported();
            live_status.refault_file_per_sec = vm_sample.available ? vm_sample.refault_file_per_sec : 0.0;
            live_status.direct_reclaim_per_sec = vm_sample.available ? vm_sample.direct_reclaim_per_sec : 0.0;
            live_status.pswpin_per_sec = vm_sample.available ? vm_sample.pswpin_per_sec : 0.0;
            live_status.thrashing_pressure = vm_sample.available ? vm_sample.thrashing_pressure : 0.0;
            live_status.direct_reclaim_storm = vm_sample.available && vm_sample.direct_reclaim_storm;
            // Blend GPU busy / CPU PSI floor so Vulkan/GPU-bound scenes always report live render pressure
            const double gpu_floor = gpu_busy.has_value() && *gpu_busy >= 8.0
                ? std::clamp((*gpu_busy / 100.0) * 0.78, 0.0, 0.92)
                : 0.0;
            const double psi_floor = cpu_psi.has_value() && *cpu_psi >= 3.0
                ? std::clamp(*cpu_psi / 65.0, 0.0, 0.65)
                : 0.0;
            live_status.render_pressure = std::clamp(std::max({rp, gpu_floor, psi_floor}), 0.0, 1.0);
        } else {
            live_status.render_pressure = render_sampler.sample(0, {}, elapsed);
            schedstat_sensor.reset();
            (void)vmstat_sensor.sample(now_ms, false);
            live_status.runqueue_delay_ms = 0.0;
            live_status.starvation_pressure = -1.0;
            live_status.refault_file_per_sec = 0.0;
            live_status.direct_reclaim_per_sec = 0.0;
            live_status.pswpin_per_sec = 0.0;
            live_status.thrashing_pressure = 0.0;
            live_status.direct_reclaim_storm = false;
        }

        // Adaptive Post-Boot Thermal Tranquility Protocol (Boot-Calm Sanctuary)
        const bool real_fg_app = !screen_off && !last_fg.package_name.empty() &&
                                 !ContextEngine::is_system_launcher_package(last_fg.package_name);
        const bool touch_active_now = (now_ms <= feedforward_freeze_until_ms) ||
                                      (live_status.ctx.touch_hold_remaining_ms > 0U);
        if (boot_dec.boot_settle_active || boot_dec.needs_late_baseline_snapshot ||
            boot_dec.ramp_alpha < 0.999 || !boot_dec.allow_storage_and_symbiotic) {
            boot_dec = boot_calm.evaluate({
                .kernel_uptime_sec = boot_dec.boot_settle_active
                    ? v6::BootCalmSanctuary::read_kernel_uptime_sec(procfs_root)
                    : -1.0,
                .now_ms = now_ms,
                .screen_off = screen_off,
                .thermal_guard = effective_thermal_guard,
                .cpu_util_pct = cpu_util,
                .io_psi_pct = io_psi.value_or(0.0),
                .soc_temp_c = static_cast<double>(soc_temp),
                .thermal_velocity_cpm = live_status.thermal_velocity_cpm,
                .touch_active = touch_active_now,
                .real_foreground_app = real_fg_app,
            });
            live_status.boot_settle_active = boot_dec.boot_settle_active;
            live_status.boot_settle_duration_sec = boot_dec.settle_duration_sec;
            live_status.boot_settle_exit_reason = boot_dec.exit_reason;
            live_status.boot_ramp_progress = boot_dec.ramp_alpha;
        }

        if (boot_dec.needs_late_baseline_snapshot) {
            // Phase 3 Entry (Screen-ON): Re-discover & capture true post-boot OEM baselines AFTER
            // HyperOS perf-hal & mi_thermald finished boot init, preventing false OEM yields.
            topo = probe.discover();
            frame_pacing.discover(sysfs_root, procfs_root, topo.vblank_irq_token);
            frame_pacing_quarantine_logged = false;
            semantic_knobs.discover(topo, sysfs_root, procfs_root);
            live_status.topo = topo;
            live_status.frame_pacing_available = frame_pacing.verified();
            live_status.frame_pacing_verified = frame_pacing.verified();
            live_status.frame_pacing_source = frame_pacing.active_source().empty() ? "unavailable" : frame_pacing.active_source();
            live_status.semantic_stats = semantic_knobs.stats();
            live_status.semantic_knob_leaves = collect_semantic_leaves();
            decision_journal.record(
                clock_epoch_ms(), "context", "BootSettleComplete",
                "Exited BOOT_SETTLE (" + boot_dec.exit_reason + ", " +
                    std::to_string(static_cast<unsigned>(std::round(boot_dec.settle_duration_sec))) +
                    "s); captured late OEM baseline & started 30s soft-start ramp",
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        }

        // 9-Brain Octopus Architecture (Single Causal Control Bus):
        // Evaluate all 8 Specialist Ganglia + Brain 0 Central Cortex FIRST so headroom ceilings,
        // speculative-boost vetoes, and workload beliefs govern the Rust Water-Filling Orchestrator
        // and all actuators on the SAME tick (zero 1-tick causality lag).
        v6::CortexSensorFrame cortex_frame{};
        cortex_frame.now_ms = now_ms;
        cortex_frame.screen_off = screen_off;
        cortex_frame.observing_or_paused = config.inspection_mode || boot_dec.boot_settle_active;
        cortex_frame.app_excluded = !screen_off && context_engine.is_app_excluded(last_fg.package_name);
        cortex_frame.launch_burst_active = (live_status.ctx.launch_burst_remaining_ms > 0U);
        cortex_frame.foreground_pid = screen_off ? 0 : last_fg.pid;
        cortex_frame.foreground_package = screen_off ? std::string_view{} : std::string_view(last_fg.package_name);
        cortex_frame.has_game_thread = !screen_off && last_fg.has_game_thread;
        cortex_frame.is_camera_app = !screen_off && config.enable_camera_boost && last_fg.is_camera_app;
        cortex_frame.has_media_thread = !screen_off && last_fg.has_media_thread;
        cortex_frame.graphics_api = screen_off ? ForegroundGraphicsApi::Unknown : last_fg.graphics_api;
        cortex_frame.touch_active = touch_active_now;
        cortex_frame.ms_since_last_touch = (last_touch_event_ms > 0U && now_ms >= last_touch_event_ms)
            ? (now_ms - last_touch_event_ms)
            : (touch_active_now ? 0ULL : 60000ULL);
        if (!screen_off && !last_fg.package_name.empty()) {
            cortex_frame.app_dna_samples = app_dna.samples_for(last_fg.package_name);
            cortex_frame.app_dna_bias = app_dna.uclamp_bias_for(last_fg.package_name);
            cortex_frame.app_dna_efficiency_weight = app_dna.efficiency_weight_for(last_fg.package_name);
            cortex_frame.app_dna_thermal_cpm = app_dna.thermal_sensitivity_for(last_fg.package_name);
            cortex_frame.app_dna_natural_fps_cap = app_dna.natural_fps_cap_for(last_fg.package_name);
        }
        const auto& self_eval_now = system_learner.snapshot().self_evaluation;
        const bool learner_active_mode = !system_learner.is_observing();
        cortex_frame.soc_temp_c = std::isfinite(soc_temp) ? static_cast<double>(soc_temp) : -1.0;
        cortex_frame.battery_temp_c = std::isfinite(batt_temp) ? static_cast<double>(batt_temp) : -1.0;
        cortex_frame.effective_chassis_c = tick_eq_chassis_c;
        cortex_frame.ambient_c = tick_ambient_est_c;
        cortex_frame.thermal_pressure = thermal.pressure;
        cortex_frame.thermal_velocity_cpm = live_status.thermal_velocity_cpm;
        cortex_frame.ai_predicted_10s = live_status.ai_predicted_10s;
        cortex_frame.ai_confidence = live_status.ai_confidence;
        cortex_frame.thermal_guard = effective_thermal_guard;
        cortex_frame.thermal_emergency = live_status.thermal_emergency;
        cortex_frame.thermal_drift_detected = learner_active_mode && self_eval_now.thermal_drift_detected;
        cortex_frame.cpu_util_pct = cpu_util;
        cortex_frame.cpu_util_valid = !screen_off;
        cortex_frame.cpu_psi = cpu_psi.value_or(0.0);
        cortex_frame.cpu_psi_valid = cpu_psi.has_value();
        cortex_frame.runqueue_delay_ms = live_status.runqueue_delay_ms;
        cortex_frame.starvation_pressure = std::max(0.0, live_status.starvation_pressure);
        cortex_frame.gpu_busy_pct = gpu_busy.has_value() ? *gpu_busy : -1.0;
        cortex_frame.render_pressure = live_status.render_pressure;
        cortex_frame.measured_fps = live_status.measured_fps;
        cortex_frame.p99_deadline_util = live_status.p99_available ? live_status.p99_deadline_util : -1.0;
        cortex_frame.jank_ratio = live_status.jank_ratio;
        cortex_frame.frame_pacing_verified = live_status.frame_pacing_verified;
        cortex_frame.avail_ram_ratio = last_mem_snap.valid ? last_mem_snap.available_ratio() : 0.45;
        cortex_frame.mem_psi = mem_psi.value_or(0.0);
        cortex_frame.io_psi = io_psi.value_or(0.0);
        cortex_frame.thrashing_pressure = live_status.thrashing_pressure;
        cortex_frame.refault_file_per_sec = live_status.refault_file_per_sec;
        cortex_frame.direct_reclaim_storm = live_status.direct_reclaim_storm;
        cortex_frame.memory_drift_detected = learner_active_mode && self_eval_now.memory_drift_detected;
        cortex_frame.battery_available = live_status.battery.available;
        cortex_frame.charging = live_status.battery.charging;
        cortex_frame.discharging = (live_status.battery.status == "Discharging");
        cortex_frame.bypass_currently_active = longevity.is_bypass_active();
        cortex_frame.battery_capacity_pct = live_status.battery.battery_capacity_pct >= 0
            ? live_status.battery.battery_capacity_pct
            : 100;
        cortex_frame.low_battery_eco = live_status.low_battery_eco;
        cortex_frame.cell_degraded_shield = live_status.battery.degraded_cell_shield;
        cortex_frame.voltage_sag_active = live_status.battery.voltage_sag_active;
        cortex_frame.total_tamper_events = coordinator.total_tamper_events();
        cortex_frame.guarded_nodes = static_cast<uint32_t>(baseline.guarded_node_count());
        cortex_frame.contended_nodes = static_cast<uint32_t>(live_status.contended_paths.size());
        cortex_frame.causal_effective_count = live_status.causal_effective_count;
        cortex_frame.causal_bypassed_count = live_status.causal_bypassed_count;
        cortex_frame.system_health_score = learner_active_mode ? self_eval_now.health_score : 100U;

        last_cortex_consensus = synaptic_cortex.evaluate(cortex_frame);
        if (pid_dec.valid) {
            // Single Unified Headroom Filter (Slew-Rate + 2.5% Asymmetric Reversal Deadband + Cooling-Hold):
            // Combines the overdamped Rust RC Digital Twin + EDP-calibrated Thermal Ladder + Electrochemical
            // I^2*R_int coupling + Self-Eval Drift + Brain 0 authoritative hard/power ceilings into ONE
            // target_scale BEFORE filtering so zero two-stage oscillation or derivative kick can occur.
            double cortex_authority_cap = 1.0;
            if (!screen_off && !boot_dec.boot_settle_active && !config.inspection_mode) {
                if ((last_cortex_consensus.veto_mask & v6::CortexVeto::kThermalHard) != 0U &&
                    std::isfinite(last_cortex_consensus.recommended_headroom)) {
                    cortex_authority_cap = std::min(
                        cortex_authority_cap, std::clamp(last_cortex_consensus.recommended_headroom, 0.25, 1.0));
                }
                if (live_status.low_battery_eco) {
                    cortex_authority_cap = std::min(cortex_authority_cap, 0.85);
                }
            }
            double unified_target = std::clamp(std::min(physics_target_scale, cortex_authority_cap), 0.25, 1.0);
            if (!system_learner.is_observing()) {
                const auto& se = system_learner.snapshot().self_evaluation;
                if (se.thermal_drift_detected) {
                    const double drift_cap = (se.health_score < 60U) ? 0.90 : 0.93;
                    unified_target = std::min(unified_target, drift_cap);
                }
            }
            const double max_drop = std::clamp(0.08 * elapsed, 0.02, 0.20);
            double max_rise = std::clamp(0.06 * elapsed, 0.02, 0.15);
            if (tick_electro_cap < 0.99) {
                max_rise *= std::clamp(tick_electro_cap, 0.45, 1.0);
            }
            double desired_delta = unified_target - tick_prev_scale;
            const int proposed_dir = (desired_delta > 0.002) ? 1 : (desired_delta < -0.002 ? -1 : 0);
            const bool reversing = (last_scale_dir != 0 && proposed_dir != 0 && proposed_dir != last_scale_dir);
            const bool urgent_guard_drop = effective_thermal_guard && (desired_delta < 0.0);
            const bool cooling_hold =
                !urgent_guard_drop && last_scale_dir > 0 && desired_delta < 0.0 &&
                live_status.thermal_velocity_cpm <= -0.30;
            if ((reversing && !urgent_guard_drop && std::abs(desired_delta) < 0.025) || cooling_hold) {
                desired_delta = 0.0;
            }
            const double applied_delta = std::clamp(desired_delta, -max_drop, max_rise);
            double next_scale = std::clamp(tick_prev_scale + applied_delta, 0.25, 1.0);
            // Brain 7 Anti-UVLO Peak-Current Spike Limiter for worn / swollen / high-R_int cells
            if (live_status.battery.voltage_sag_active) {
                next_scale = std::min(next_scale, 0.70);
            } else if (live_status.battery.degraded_cell_shield && !live_status.battery.charging) {
                next_scale = std::min(next_scale, 0.78);
            }
            live_status.capacity_scale = next_scale;
            if (applied_delta > 0.002) {
                last_scale_dir = 1;
            } else if (applied_delta < -0.002) {
                last_scale_dir = -1;
            }
        }

        // Coupled Multi-Domain Symbiotic Orchestrator (Marginal FPS-per-Watt Lagrange Water-Filling):
        // Receives Brain 0's unified capacity_scale, calibrated silicon EDP exponent, and speculative-boost veto.
        if (!screen_off && boot_dec.allow_storage_and_symbiotic) {
            double little_r = 0.0, mid_r = 0.0, big_r = 0.0;
            for (size_t i = 0; i < topo.cpu_clusters.size() && i < live_status.cluster_cur_khz.size(); ++i) {
                const auto& c = topo.cpu_clusters[i];
                const uint64_t max_khz = c.opps_khz.empty() ? 0U : c.opps_khz.back();
                if (max_khz == 0U) continue;
                const double ratio = std::clamp(
                    static_cast<double>(live_status.cluster_cur_khz[i]) / static_cast<double>(max_khz),
                    0.0, 1.0);
                if (c.role == ClusterRole::Little) little_r = std::max(little_r, ratio);
                else if (c.role == ClusterRole::Mid) mid_r = std::max(mid_r, ratio);
                else if (c.role == ClusterRole::Big) big_r = std::max(big_r, ratio);
            }
            symbiotic_plan = engine::compute_symbiotic_plan({
                little_r, mid_r, big_r,
                cpu_util,
                live_status.render_pressure,
                gpu_busy.value_or(0.0),
                cpu_psi.value_or(0.0),
                mem_psi.value_or(0.0),
                io_psi.value_or(0.0),
                last_mem_snap.valid ? last_mem_snap.available_ratio() : 0.45,
                live_status.capacity_scale,
                effective_thermal_guard,
                live_status.starvation_pressure,
                std::clamp(edp_alpha_ewma, 1.35, 2.80),
                last_cortex_consensus.allow_speculative_boost});
            const bool symbiotic_actuation_allowed = !config.inspection_mode;
            if (symbiotic_actuation_allowed &&
                symbiotic_plan.regime != 0U && symbiotic_plan.regime != prev_symbiotic_regime &&
                (last_symbiotic_episode_ms == 0U || now_ms >= last_symbiotic_episode_ms + 30'000ULL)) {
                last_symbiotic_episode_ms = now_ms;
                const std::string desc = symbiotic_plan.regime == 4U
                    ? ("Spread single-cluster hotspot (" +
                       std::to_string(static_cast<unsigned>(std::round(symbiotic_plan.cluster_imbalance * 100.0))) +
                       "% skew) across companion clusters")
                    : symbiotic_plan.regime == 1U
                        ? "GPU-bound water-filling: shifted CPU watts & bus supply to GPU"
                        : symbiotic_plan.regime == 2U
                            ? "CPU draw-call water-filling: shifted GPU watts to parallel CPU workers"
                            : "I/O supply co-pacing: boosted asset read-ahead";
                decision_journal.record(
                    clock_epoch_ms(), "uclamp", "SymbioticBalance", desc,
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            prev_symbiotic_regime = symbiotic_actuation_allowed ? symbiotic_plan.regime : 0U;
        } else {
            symbiotic_plan = {0, 0.0, 1.0, 1.0, 0.65, false, false, false, 1.0, 1.0, 0.0, 0.0, 0};
            prev_symbiotic_regime = 0U;
        }
        synaptic_cortex.sync_orchestrator_bottleneck(symbiotic_plan.regime);
        live_status.synaptic_cortex = synaptic_cortex.snapshot();

        ContextSignalInput sig{};
        sig.now_ms = now_ms;
        sig.screen_off = screen_off;
        sig.thermal_guard = effective_thermal_guard;
        sig.cpu_util_pct = cpu_util;
        sig.gpu_busy_pct = gpu_busy;
        sig.foreground_pid = screen_off ? 0 : last_fg.pid;
        sig.foreground_package = screen_off ? std::string{} : last_fg.package_name;
        sig.has_game_thread = !screen_off && last_fg.has_game_thread;
        sig.is_camera_app = !screen_off && config.enable_camera_boost && last_fg.is_camera_app;
        sig.has_media_thread = !screen_off && last_fg.has_media_thread;
        sig.refresh_hz = topo.refresh_hz;
        sig.low_battery_eco = live_status.low_battery_eco;
        sig.graphics_api = screen_off ? ForegroundGraphicsApi::Unknown : last_fg.graphics_api;
        sig.cpu_util_valid = !screen_off;
        sig.cortex_gaming_override_active = true;
        sig.cortex_gaming_decision = last_cortex_consensus.allow_gaming_mode;
        const ContextMode prev_mode = live_status.ctx.mode;
        live_status.ctx = context_engine.evaluate(sig);
        live_status.autonomous_regime = compute_autonomous_regime(live_status);
        const bool fg_is_launcher = ContextEngine::is_system_launcher_package(last_fg.package_name);
        const bool fg_learnable =
            !last_fg.package_name.empty() &&
            !fg_is_launcher &&
            (last_fg.has_render_thread || last_fg.has_game_thread) &&
            !ContextEngine::is_background_system_service(last_fg.package_name);
        if (boot_dec.allow_learning && fg_learnable && live_status.ctx.newly_launched_app) {
            ++live_status.session.launch_bursts;
            app_dna.record_launch(last_fg.package_name, now_ms, to_dna_signature(last_fg.engine_class));
        }

        // Dwell-gated (>= 5s) & Utility-filtered Time-Bucketed Markov Preloader tracking
        live_status.preloader_bucket = time_bucket_name(current_time_bucket());
        if (!screen_off && boot_dec.allow_learning && config.enable_predictive_preload) {
            if (fg_learnable && !is_preloader_utility_pkg(last_fg.package_name)) {
                if (last_fg.package_name != pending_preload_pkg) {
                    if (!pending_preload_pkg.empty() && !pending_preload_committed) {
                        ++live_status.preloader_dwell_filtered;
                    }
                    pending_preload_pkg = last_fg.package_name;
                    pending_preload_since_ms = now_ms;
                    pending_preload_committed = false;
                } else if (!pending_preload_committed && now_ms >= pending_preload_since_ms &&
                           (now_ms - pending_preload_since_ms) >= 5000ULL) {
                    record_preloader_launch(pending_preload_pkg);
                    pending_preload_committed = true;
                }
            }
        } else if (screen_off) {
            pending_preload_pkg.clear();
            pending_preload_committed = false;
        }

        // Sensor Watchdog & Adaptive Awake Cadence (1 Hz active -> 0.33 Hz cool-idle; <5ms epoll wake on touch)
        if (!std::isfinite(soc_temp) || soc_temp < 0.0f) {
            ++thermal_stale_ticks;
            if (thermal_stale_ticks >= 10U &&
                (last_thermal_rediscovery_ms == 0U || now_ms >= last_thermal_rediscovery_ms + 60'000ULL)) {
                last_thermal_rediscovery_ms = now_ms;
                thermal_mon.invalidate_discovery_cache();
                decision_journal.record(
                    clock_epoch_ms(), "thermal", "ThermalSensorRediscovery",
                    "Thermal sensors stale for 10+ ticks; invalidated cache to self-heal zone topology",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
        } else {
            if (prev_thermal_degraded) {
                decision_journal.record(
                    clock_epoch_ms(), "thermal", "ThermalSensorRecovered",
                    "Thermal sensor stream restored after degraded watchdog window",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                prev_thermal_degraded = false;
            }
            thermal_stale_ticks = 0U;
        }
        if (thermal_stale_ticks >= 5U) {
            live_status.sensor_health = "degraded_thermal";
            prev_thermal_degraded = true;
        } else if (frame_pacing_quarantine_logged) {
            live_status.sensor_health = "degraded_fps";
        } else if (!live_status.battery.available) {
            live_status.sensor_health = "degraded_battery";
        } else {
            live_status.sensor_health = "healthy";
        }
        if (!screen_off) {
            const bool awake_busy =
                touch_active_now ||
                live_status.ctx.mode != ContextMode::Efficiency ||
                live_status.cpu_util_pct >= 20.0 ||
                gpu_busy.value_or(0.0) >= 15.0 ||
                (std::isfinite(soc_temp) && soc_temp >= 42.0f) ||
                live_status.thermal_guard ||
                boot_dec.boot_settle_active;
            if (awake_busy || last_awake_activity_ms == 0U) {
                last_awake_activity_ms = now_ms;
            }
            const bool awake_idle_cool =
                !awake_busy && now_ms >= last_awake_activity_ms &&
                (now_ms - last_awake_activity_ms) >= 10'000ULL;
            awake_idle_cool_active = awake_idle_cool;
            update_timer_cadence(false, live_status.battery.charging, false, false, awake_idle_cool);
        }

        // Pillar 3: Zero-Wear On-Device Context Learning (RAM cost-to-gain; ScreenOff significant-drift flush)
        if (!screen_off) {
            const bool active_workload =
                !boot_dec.boot_settle_active &&
                (live_status.ctx.mode == ContextMode::Interactive ||
                 live_status.ctx.mode == ContextMode::LaunchBurst ||
                 live_status.ctx.mode == ContextMode::Gaming);
            const bool screen_idle_hint =
                !boot_dec.boot_settle_active &&
                live_status.ctx.mode == ContextMode::Efficiency &&
                !touch_active_now &&
                !live_status.ctx.media_pipeline_active &&
                live_status.render_pressure < 0.05 &&
                gpu_busy.value_or(0.0) < 5.0;
            const double render_load_ratio = std::clamp(
                std::max(live_status.render_pressure, gpu_busy.value_or(0.0) / 100.0),
                0.0, 1.0);
            const auto fps_sample = frame_pacing.sample(
                topo.refresh_hz, now_ms, active_workload, &frame_bridge, screen_idle_hint,
                live_status.runqueue_delay_ms, render_load_ratio, gpu_busy.value_or(-1.0));
            // If display mode sysfs fell back to 60Hz (common on Xiaomi/HyperOS DRM panels)
            // yet verified Tier-A measured_fps exceeds current refresh_hz (e.g. 119.8 fps on a
            // 120Hz panel), auto-upgrade refresh_hz to the matching standard panel tier so p99
            // frameBudgetMs (8.33ms) and OverScroller fling hold stay accurate with 0 extra syscalls.
            if (frame_pacing.verified() && fps_sample.available &&
                fps_sample.measured_fps > static_cast<double>(topo.refresh_hz) + 5.0) {
                const double m = fps_sample.measured_fps;
                const uint32_t snapped_hz =
                    m >= 200.0 ? 240U :
                    m >= 152.0 ? 165U :
                    m >= 132.0 ? 144U :
                    m >= 102.0 ? 120U :
                    m >= 78.0  ? 90U  : topo.refresh_hz;
                if (snapped_hz > topo.refresh_hz) {
                    topo.refresh_hz = snapped_hz;
                    live_status.topo.refresh_hz = snapped_hz;
                }
            }
            live_status.frame_pacing_available = fps_sample.available || frame_pacing.verified();
            live_status.frame_pacing_verified = frame_pacing.verified();
            live_status.frame_pacing_source = frame_pacing.active_source().empty() ? "unavailable" : frame_pacing.active_source();
            live_status.measured_fps = fps_sample.measured_fps;
            // Multi-Sensor Adaptive Jank Fusion: suppress uncorroborated LTPO idle FPS dips
            // when there is no active touch, GPU/CPU load, or schedstat starvation (Gaming exempt).
            if (fps_sample.jank_ratio >= 0.08 && !is_jank_corroborated(now_ms)) {
                live_status.jank_ratio = -1.0;
                live_status.p99_frame_time_ms = 0.0;
                live_status.p99_deadline_util = -1.0;
                live_status.p99_available = false;
                ++live_status.suppressed_false_janks;
            } else {
                live_status.jank_ratio = fps_sample.jank_ratio;
                live_status.p99_frame_time_ms = fps_sample.p99_frame_time_ms;
                live_status.p99_deadline_util = fps_sample.p99_deadline_util;
                live_status.p99_available = fps_sample.p99_available;
            }
            live_status.frame_budget_ms = (topo.refresh_hz > 0U)
                ? (1000.0 / static_cast<double>(std::clamp(topo.refresh_hz, 30U, 240U)))
                : fps_sample.frame_budget_ms;
            if (fps_sample.quarantined_fixed_hz && !frame_pacing_quarantine_logged) {
                frame_pacing_quarantine_logged = true;
                decision_journal.record(
                    clock_epoch_ms(), "frame", "FramePacingFailClosed",
                    "Fixed-Hz non-LTPO display clock detected; quarantined unverified VBlank/fps source to prevent false 0% jank trims",
                    "fail_closed", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            if (fg_learnable) {
                if (active_workload && boot_dec.allow_learning) {
                    v6::ContextLearningSample ctx_sample{};
                    ctx_sample.jank_ratio = live_status.jank_ratio;
                    ctx_sample.measured_fps = live_status.measured_fps;
                    ctx_sample.target_fps = static_cast<double>(topo.refresh_hz > 0U ? topo.refresh_hz : 60U);
                    ctx_sample.thermal_velocity_cpm = live_status.thermal_velocity_cpm;
                    ctx_sample.power_mw = live_status.battery.power_mw;
                    ctx_sample.charging = live_status.battery.charging;
                    ctx_sample.low_battery = (live_status.battery.battery_capacity_pct >= 0 &&
                                              live_status.battery.battery_capacity_pct <= 20);
                    ctx_sample.in_wake_ramp = (boot_dec.ramp_alpha < 0.99);
                    ctx_sample.capacity_scale = live_status.capacity_scale;
                    app_dna.observe_context(last_fg.package_name, ctx_sample, now_ms,
                                            to_dna_signature(last_fg.engine_class));
                }
                live_status.active_app_bias = app_dna.uclamp_bias_for(last_fg.package_name);
                live_status.active_app_efficiency_weight = app_dna.efficiency_weight_for(last_fg.package_name);
                live_status.app_dna_learned = app_dna.learned_count();
            } else {
                live_status.active_app_bias = 1.0;
                live_status.active_app_efficiency_weight = 1.0;
            }
        } else {
            frame_pacing.reset();
            live_status.measured_fps = 0.0;
            live_status.jank_ratio = -1.0;
            live_status.p99_frame_time_ms = 0.0;
            live_status.p99_deadline_util = -1.0;
            live_status.p99_available = false;
            live_status.active_app_bias = 1.0;
            live_status.active_app_efficiency_weight = 1.0;
            // Zero-Wear persistence during ScreenOff ONLY (throttled <= 1x / 15 min & gated on significant drift)
            if (boot_dec.allow_learning &&
                (last_state_persist_ms == 0U || now_ms >= last_state_persist_ms + 900'000ULL)) {
                last_state_persist_ms = now_ms;
                (void)app_dna.flush_if_significant();
                (void)causal_verifier.flush_if_significant();
                (void)edp_calibrator.flush_if_significant();
                (void)thermal_twin.flush_if_significant();
                live_status.thermal_twin_flushes = thermal_twin.prior().flush_count;
                live_status.silicon_edp = edp_calibrator.snapshot();
                if (preloader_dirty && save_preloader_state(*preloader, preloader_pkg_map, state_dir)) {
                    preloader_dirty = false;
                }
            }
        }

        if (!boot_dec.boot_settle_active && live_status.ctx.mode != prev_mode) {
            decision_journal.record(
                clock_epoch_ms(), "context", "ModeShift",
                std::string(ContextEngine::mode_name(prev_mode)) + " -> " +
                    ContextEngine::mode_name(live_status.ctx.mode) +
                    (live_status.ctx.foreground_package.empty() ? "" : (" (" + live_status.ctx.foreground_package + ")")),
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        }

        bool battery_sampled_this_tick = false;
        if (!config.inspection_mode) {
            if (boot_dec.boot_settle_active) {
                // Phase 1 (BOOT_SETTLE, first 30s post-boot):
                // 0 sysfs mutations, 0 LaunchBurst/preread I/O so Android boot finishes cleanly.
                // Exception 1: Touch-Aware Soft Bypass on real non-launcher apps.
                // Exception 2: Emergency thermal guard cooling path remains active if device overheats.
                if (boot_dec.allow_touch_soft_uclamp && !live_status.ctx.app_excluded) {
                    const auto& sf_tids = sf_tids_tick;
                    ThreadDemandContext soft_demand = build_thread_demand(now_ms);
                    soft_demand.symbiotic_cpu_scale = 0.88;
                    thread_scheduler.apply(
                        ContextMode::Interactive, live_status.ctx.effective_profile,
                        live_status.capacity_scale, effective_thermal_guard,
                        config.enable_frame_smoothness, sf_tids, last_fg.critical_tids,
                        soft_demand, {});
                } else {
                    thread_scheduler.reset_all();
                }
                if (effective_thermal_guard) {
                    thermal_envelope.apply(
                        topo, ContextMode::Efficiency, live_status.ctx.effective_profile,
                        live_status.capacity_scale, true,
                        config.enable_thermal_pacing,
                        build_envelope_telemetry(), now_ms);
                    longevity.monitor_battery_thermals(soc_temp);
                } else {
                    thermal_envelope.apply(
                        topo, ContextMode::Excluded, live_status.ctx.effective_profile,
                        1.0, false, false,
                        build_envelope_telemetry(), now_ms);
                    if (baseline.has_active_mutations()) {
                        (void)baseline.rollback_all();
                    }
                }
            } else {
                // Phase 3 (Exponential Soft-Start Ramp) & Steady Active Operation:
                // 0-10s: UClamp only -> 10-20s: +ThermalEnvelope & SemanticKnobs -> 20-30s+: +Storage & Symbiotic
                StorageMemoryTelemetry storage_tel{};
                apply_active_actuators(
                    last_fg, sf_tids_tick, now_ms, screen_off, effective_thermal_guard,
                    false, soc_temp, ctx_clock_override, &storage_tel, &battery_sampled_this_tick);

                if (boot_dec.allow_storage_and_symbiotic) {
                    // HyperFluid 9-Hour Anti-Aging Guard: proactive idle memory compaction during cool ScreenOff
                    if (screen_off && config.enable_memory_guard && config.enable_idle_compaction) {
                        if (storage_memory.maybe_run_idle_compaction(topo, storage_tel, soc_temp, now_ms)) {
                            decision_journal.record(
                                clock_epoch_ms(), "memory", "IdleCompaction",
                                "Defragmented RAM during cool ScreenOff idle (anti-aging guard)",
                                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                        }
                    }

                    // HyperFluid Rust Predictive Preloader: warm top predicted next app during calm cool Efficiency
                    // Self-gated against active /proc/vmstat thrashing and self-evaluation memory drift so warm-up
                    // never worsens refault storms or ZRAM pressure.
                    const bool mem_drift_active = system_learner.snapshot().self_evaluation.memory_drift_detected;
                    if (!screen_off && config.enable_memory_guard && config.enable_predictive_preload &&
                        last_cortex_consensus.allow_memory_prefetch &&
                        !mem_drift_active &&
                        live_status.ctx.mode == ContextMode::Efficiency &&
                        !last_fg.package_name.empty() &&
                        (!std::isfinite(soc_temp) || soc_temp < 42.0f) &&
                        storage_tel.mem_psi < 8.0 &&
                        storage_tel.thrashing_pressure < 0.25 &&
                        !storage_tel.direct_reclaim_storm &&
                        (!last_mem_snap.valid || last_mem_snap.available_ratio() >= 0.25)) {
                        const auto pred = preloader->predict_next_bucketed(
                            hash_pkg_fnv1a(last_fg.package_name), current_time_bucket());
                        if (pred.has_prediction) {
                            const auto pit = preloader_pkg_map.find(pred.target_hash);
                            if (pit != preloader_pkg_map.end() &&
                                pit->second != last_fg.package_name &&
                                !is_preloader_utility_pkg(pit->second)) {
                                const uint64_t basis = last_mem_snap.valid
                                    ? last_mem_snap.available_bytes
                                    : topo.total_ram_bytes;
                                const uint64_t warmed = storage_memory.prefetch_cached_package(pit->second, basis, now_ms);
                                if (warmed > 0U) {
                                    live_status.last_predicted_pkg = pit->second;
                                    decision_journal.record(
                                        clock_epoch_ms(), "storage", "PredictivePreload",
                                        "Pre-warmed " + pit->second + " (" +
                                            std::to_string(static_cast<unsigned>(pred.confidence * 100.0)) + "% match)",
                                        "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                                }
                            }
                        }
                    }
                }
            }
        } else {
            thread_scheduler.reset_all();
            semantic_knobs.rollback_all();
        }

        live_status.thread_stats = thread_scheduler.stats();
        live_status.storage_stats = storage_memory.stats();
        live_status.envelope_stats = thermal_envelope.stats();
        live_status.semantic_stats = semantic_knobs.stats();
        {
            const bool vk_active =
                last_fg.graphics_api == ForegroundGraphicsApi::Vulkan ||
                last_fg.graphics_api == ForegroundGraphicsApi::AngleVulkan ||
                last_fg.graphics_api == ForegroundGraphicsApi::SkiaVk;
            live_status.graphics = graphics_probe.sample(
                now_ms,
                last_fg.graphics_api,
                vk_active && live_status.thread_stats.active_boosted_tids > 0U);
        }
        {
            double mean_khz = 0.0;
            size_t khz_cnt = 0U;
            double freq_ratio_weighted = 0.0;
            double cap_weight_sum = 0.0;
            const size_t n_cl = live_status.cluster_cur_khz.size();
            for (size_t ci = 0U; ci < n_cl; ++ci) {
                const uint64_t khz = live_status.cluster_cur_khz[ci];
                if (khz > 0U) {
                    mean_khz += static_cast<double>(khz);
                    ++khz_cnt;
                    if (ci < topo.cpu_clusters.size() && !topo.cpu_clusters[ci].opps_khz.empty()) {
                        const uint64_t max_khz = topo.cpu_clusters[ci].opps_khz.back();
                        if (max_khz > 0U) {
                            const double w = static_cast<double>(std::max<uint64_t>(topo.cpu_clusters[ci].capacity, 128ULL));
                            freq_ratio_weighted += w * std::clamp(
                                static_cast<double>(khz) / static_cast<double>(max_khz), 0.15, 1.0);
                            cap_weight_sum += w;
                        }
                    }
                }
            }
            if (khz_cnt > 0U) mean_khz /= static_cast<double>(khz_cnt);

            if (!battery_sampled_this_tick) {
                live_status.battery = longevity.sample_battery_telemetry();
            }
            const auto& batt_causal = live_status.battery;
            if (cap_weight_sum > 0.0 && !screen_off && !boot_dec.boot_settle_active &&
                batt_causal.available && !batt_causal.charging &&
                std::isfinite(batt_causal.power_mw) && batt_causal.power_mw >= 150.0) {
                const double raw_cpu_freq_scale = std::clamp(freq_ratio_weighted / cap_weight_sum, 0.25, 1.0);
                // Domain-aware silicon load scale (CPU active frequency + GPU utilization):
                // prevents GPU-heavy gaming under EAS cap from landing in a lower scale bin than
                // brief CPU-only bursts with idle GPU (e.g. 74% CPU / 6% GPU at 1.0 W).
                const double cpu_duty = std::clamp(cpu_util / 100.0, 0.0, 1.0);
                const double cpu_active_scale = raw_cpu_freq_scale * (0.45 + 0.55 * std::sqrt(cpu_duty));
                const double gpu_active_scale = gpu_busy.has_value()
                    ? std::clamp(gpu_busy.value() / 100.0, 0.0, 1.0)
                    : cpu_active_scale;
                const double raw_silicon_scale = std::clamp(
                    0.65 * cpu_active_scale + 0.35 * gpu_active_scale, 0.25, 1.0);

                // Phase-match silicon scale against Android's 2-5s battery fuel-gauge averaging window
                // (tau = 4.0s) and require >= 2 consecutive settled ticks before admitting to EDP bins.
                if (edp_obs_scale_ewma <= 0.0 || !std::isfinite(edp_obs_scale_ewma)) {
                    edp_obs_scale_ewma = raw_silicon_scale;
                    edp_obs_power_ewma = batt_causal.power_mw;
                    edp_steady_streak = 0U;
                } else {
                    const bool scale_settled = std::abs(raw_silicon_scale - edp_obs_scale_ewma) <= 0.12;
                    const bool power_settled =
                        std::abs(batt_causal.power_mw - edp_obs_power_ewma) <= 0.25 * std::max(edp_obs_power_ewma, 300.0);
                    const double obs_k = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 15.0) / 4.0);
                    edp_obs_scale_ewma += obs_k * (raw_silicon_scale - edp_obs_scale_ewma);
                    edp_obs_power_ewma += obs_k * (batt_causal.power_mw - edp_obs_power_ewma);
                    if (scale_settled && power_settled) {
                        if (edp_steady_streak < 1000U) ++edp_steady_streak;
                    } else {
                        edp_steady_streak = 0U;
                    }
                }
                v6::EdpObservation eobs{};
                eobs.now_ms = now_ms;
                eobs.effective_scale = std::clamp(edp_obs_scale_ewma, 0.25, 1.0);
                eobs.power_mw = edp_obs_power_ewma;
                eobs.power_available = true;
                eobs.charging = false;
                eobs.screen_off = false;
                eobs.cpu_util_pct = cpu_util;
                eobs.gpu_busy_pct = gpu_busy.has_value() ? std::clamp(*gpu_busy, 0.0, 100.0) : -1.0;  // -1 = unavailable
                eobs.steady_state_checked = true;
                eobs.steady_state_ok = (edp_steady_streak >= 2U);
                edp_calibrator.observe(eobs);
            } else if (screen_off || batt_causal.charging) {
                edp_obs_scale_ewma = -1.0;
                edp_obs_power_ewma = -1.0;
                edp_steady_streak = 0U;
            }
            live_status.silicon_edp = edp_calibrator.snapshot();
            v6::CausalObservation cobs{};
            cobs.now_ms = now_ms;
            cobs.wall_epoch_ms = clock_epoch_ms();
            cobs.dt_sec = elapsed;
            cobs.screen_off = screen_off;
            cobs.boot_settle = boot_dec.boot_settle_active;
            cobs.observing = system_learner.is_observing();
            cobs.thermal_guard = effective_thermal_guard;
            cobs.inspection_mode = config.inspection_mode;
            cobs.launch_burst_active = (live_status.ctx.mode == ContextMode::LaunchBurst);
            cobs.uclamp_cap_active = (live_status.envelope_stats.eas_top_app_cap_pct <= v6::CausalVerifier::kMaxUclampTrialCapPct);
            cobs.uclamp_cap_pct = live_status.envelope_stats.eas_top_app_cap_pct;
            cobs.gpu_cap_active = live_status.envelope_stats.gpu_cap_active;
            cobs.cpu_gov_active = live_status.envelope_stats.cpu_gov_active;
            cobs.semantic_boost_active = (live_status.semantic_stats.active_cpu_gpu_boost > 0U);
            cobs.memory_bus_active = (live_status.semantic_stats.active_memory_bus > 0U);
            cobs.storage_memory_active = live_status.storage_stats.vm_or_storage_active;
            cobs.cpu_util_pct = cpu_util;
            cobs.gpu_busy_available = gpu_busy.has_value() && std::isfinite(*gpu_busy);
            cobs.gpu_busy_pct = cobs.gpu_busy_available ? *gpu_busy : 0.0;
            cobs.power_available = batt_causal.available;
            cobs.charging = batt_causal.charging;
            cobs.power_mw = batt_causal.power_mw;
            cobs.thermal_velocity_cpm = live_status.thermal_velocity_cpm;
            cobs.mean_cluster_khz = mean_khz;
            cobs.jank_ratio = live_status.jank_ratio;
            cobs.starvation_pressure = live_status.starvation_pressure;
            cobs.cpu_psi = cpu_psi.value_or(-1.0);
            cobs.io_psi = io_psi.value_or(-1.0);
            cobs.mem_psi = mem_psi.value_or(-1.0);
            cobs.refault_file_per_sec = live_status.refault_file_per_sec;
            cobs.direct_reclaim_per_sec = live_status.direct_reclaim_per_sec;

            const auto cres = causal_verifier.observe(cobs);
            if (cres.newly_bypassed_mask != 0U) {
                for (size_t di = 0U; di < v6::CausalVerifier::kDomainCount; ++di) {
                    if ((cres.newly_bypassed_mask & (1U << di)) == 0U) continue;
                    const auto dom = static_cast<v6::CausalDomain>(di);
                    const auto snap = causal_verifier.domain_snapshot(dom);
                    decision_journal.record(
                        clock_epoch_ms(), "causal", "CausalBypass",
                        std::string("Auto-bypassed ineffective actuator ") +
                            v6::CausalVerifier::domain_key(dom) +
                            " (" + std::to_string(snap.samples) + " trials, score=" +
                            std::to_string(safe_num(snap.score)) + "); rolled back via BaselineStore",
                        "rolled_back", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                }
            }
            if (cres.newly_reprobed_mask != 0U) {
                for (size_t di = 0U; di < v6::CausalVerifier::kDomainCount; ++di) {
                    if ((cres.newly_reprobed_mask & (1U << di)) == 0U) continue;
                    const auto dom = static_cast<v6::CausalDomain>(di);
                    decision_journal.record(
                        clock_epoch_ms(), "causal", "CausalReprobe",
                        std::string("24h self-healing re-probe re-enabled ") +
                            v6::CausalVerifier::domain_key(dom) +
                            " for fresh high-SNR verification",
                        "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                }
            }
        }
        {
            v6::SystemObservationInput obs_in{};
            obs_in.now_epoch_ms = clock_epoch_ms();
            obs_in.tick_delta_sec = static_cast<uint64_t>(std::max(1.0, std::round(elapsed)));
            obs_in.screen_off = screen_off;
            obs_in.boot_settle_active = boot_dec.boot_settle_active;
            obs_in.soc_model = topo.soc_model;
            obs_in.kernel_version = topo.kernel_version;
            obs_in.umbrella_detected = topo.umbrella.detected;
            obs_in.zram_bytes = topo.zram_bytes;
            obs_in.baseline_swappiness = topo.vm.baseline_swappiness;
            obs_in.baseline_nodes_snapshotted = static_cast<uint32_t>(live_status.baseline_nodes);
            obs_in.thermal_model_valid = live_status.thermal_model.valid;
            obs_in.thermal_model_confidence = live_status.thermal_model.confidence;
            obs_in.thermal_model_steps = live_status.thermal_model.steps;
            obs_in.sustainable_power_mw = live_status.thermal_model.sustainable_w * 1000.0;
            obs_in.thermal_headroom_mw = live_status.thermal_model.headroom_w * 1000.0;
            obs_in.thermal_guard = effective_thermal_guard;
            obs_in.edp_calibrated = live_status.silicon_edp.calibrated;
            obs_in.edp_confidence = live_status.silicon_edp.confidence;
            obs_in.edp_populated_bins = live_status.silicon_edp.populated_bins;
            obs_in.edp_samples = live_status.silicon_edp.total_samples;
            obs_in.memory_health_pct = live_status.storage_stats.memory_health_pct;
            obs_in.refault_file_per_sec = live_status.refault_file_per_sec;
            obs_in.direct_reclaim_per_sec = live_status.direct_reclaim_per_sec;
            obs_in.direct_reclaim_storm = live_status.direct_reclaim_storm;
            obs_in.swap_used_pct = last_mem_snap.valid ? (last_mem_snap.swap_used_ratio() * 100.0) : 0.0;
            obs_in.app_dna_learned = live_status.app_dna_learned;
            obs_in.time_bucket_index = current_time_bucket();
            obs_in.measured_fps = live_status.measured_fps;
            obs_in.suppressed_false_janks = live_status.suppressed_false_janks;
            obs_in.causal_effective_count = live_status.causal_effective_count;
            obs_in.causal_bypassed_count = live_status.causal_bypassed_count;
            if (system_learner.observe_tick(obs_in)) {
                decision_journal.record(
                    obs_in.now_epoch_ms, "learning", "SystemLearningComplete",
                    "Completed 24-48h calibration overlay; continuous 6h self-evaluation & drift correction active",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            live_status.system_learning = system_learner.snapshot();
            const auto& se_now = live_status.system_learning.self_evaluation;
            if (!live_status.system_learning.active && se_now.drift_detected != prev_self_eval_drift) {
                decision_journal.record(
                    obs_in.now_epoch_ms, "learning",
                    se_now.drift_detected ? "SelfEvalDrift" : "SelfEvalRecovered",
                    se_now.summary,
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            prev_self_eval_drift = se_now.drift_detected;
            live_status.autonomous_regime = compute_autonomous_regime(live_status);
        }
        record_history_and_publish(false);
    };

#ifdef COREFLOW_ENABLE_TEST_HOOKS
    if (sim_mode) {
        std::cout << "READY " << build_sim_ready_json(live_status) << "\n" << std::flush;
        std::string cmd_line;
        while (std::getline(std::cin, cmd_line)) {
            if (!cmd_line.empty() && cmd_line.back() == '\r') cmd_line.pop_back();
            std::istringstream iss(cmd_line);
            std::string op;
            if (!(iss >> op)) continue;
            if (op == "STEP") {
                uint64_t step_ms = 0U;
                double step_dt = 1.0;
                if (!(iss >> step_ms >> step_dt)) {
                    std::cout << "ERR invalid_step\n" << std::flush;
                    continue;
                }
                virtual_clock_ms = step_ms;
                run_control_tick(step_ms, std::clamp(step_dt, 0.001, 60.0));
                std::cout << "TICK "
                          << build_sim_tick_json(live_status, step_ms, count_journal_entries(state_dir))
                          << "\n" << std::flush;
            } else if (op == "TOUCH") {
                uint64_t touch_ms = virtual_clock_ms;
                (void)(iss >> touch_ms);
                virtual_clock_ms = std::max(virtual_clock_ms, touch_ms);
                handle_touch(virtual_clock_ms);
                std::cout << "TOUCHED {\"mode\":"
                          << json_str(ContextEngine::mode_name(live_status.ctx.mode))
                          << ",\"uclampMin\":" << live_status.thread_stats.last_util_min
                          << "}\n" << std::flush;
            } else if (op == "RELOAD") {
                uint64_t reload_ms = virtual_clock_ms;
                (void)(iss >> reload_ms);
                virtual_clock_ms = std::max(virtual_clock_ms, reload_ms);
                handle_config_reload(virtual_clock_ms);
                std::cout << "RELOADED {\"ok\":true}\n" << std::flush;
            } else if (op == "STOP") {
                break;
            } else {
                std::cout << "ERR unknown_command\n" << std::flush;
            }
        }
    } else
#endif
    {
        // Fast path 1 (< 5 ms): Touchscreen event -> instant per-TID UI/RenderThread boost + 700ms feed-forward guard
        if (!input_source.start([&](const FrameEvent&) {
                handle_touch(steady_now_ms());
            })) {
            emit_log(false, "[CoreFlow] Touchscreen evdev unavailable; running timer-driven context path.");
        }

        // Signals: SIGINT, SIGTERM, SIGHUP, SIGUSR1 (Sovereign Tamper RESYNC/ENFORCE)
        sigset_t mask{};
        sigemptyset(&mask);
        sigaddset(&mask, SIGINT);
        sigaddset(&mask, SIGTERM);
        sigaddset(&mask, SIGHUP);
        sigaddset(&mask, SIGUSR1);
        if (::pthread_sigmask(SIG_BLOCK, &mask, nullptr) != 0) {
            return 1;
        }

        UniqueFd signal_fd(::signalfd(-1, &mask, SFD_NONBLOCK | SFD_CLOEXEC));
        if (!signal_fd.valid() ||
            !reactor.register_fd(signal_fd.get(), EPOLLIN, [&](uint32_t) {
                signalfd_siginfo info{};
                while (::read(signal_fd.get(), &info, sizeof(info)) == static_cast<ssize_t>(sizeof(info))) {
                    if (info.ssi_signo == SIGUSR1) {
                        const char* sig_env_dir = std::getenv("COREFLOW_STATE_DIR");
                        const std::string sig_state_dir = (sig_env_dir && sig_env_dir[0] != '\0')
                            ? std::string(sig_env_dir) : std::string(kStateDir);
                        const std::string req_path = sig_state_dir + "/tamper_cmd.req";
                        UniqueFd rfd(::open(req_path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
                        if (rfd.valid()) {
                            char rbuf[1024];
                            const ssize_t rn = ::read(rfd.get(), rbuf, sizeof(rbuf) - 1U);
                            rfd.reset();
                            (void)::unlink(req_path.c_str());
                            if (rn > 0) {
                                rbuf[rn] = '\0';
                                std::string line(rbuf, static_cast<size_t>(rn));
                                const auto nl = line.find('\n');
                                if (nl != std::string::npos) line.resize(nl);
                                const auto tab = line.find('\t');
                                if (tab != std::string::npos && tab + 1U < line.size()) {
                                    const std::string action = line.substr(0, tab);
                                    const std::string node = line.substr(tab + 1U);
                                    const uint64_t now_sig_ms = steady_now_ms();
                                    bool resynced = false;
                                    if (node == "*" || node == "ALL") {
                                        for (const auto& k : semantic_knobs.knobs()) {
                                            if (semantic_knobs.force_resync_node(k.path, now_sig_ms)) {
                                                resynced = true;
                                            }
                                        }
                                        coordinator.clear_all_quarantines();
                                    } else {
                                        resynced = semantic_knobs.force_resync_node(node, now_sig_ms);
                                        coordinator.clear_node_quarantine(node);
                                    }
                                    decision_journal.record(
                                        epoch_now_ms(), "sovereign", "TamperResync",
                                        "Perintah " + action + " pada " + node +
                                            (resynced ? " | Sinkronisasi & kunci 0444 dipulihkan"
                                                      : " | Karantina dibersihkan"),
                                        "verified", live_status.soc_temp, live_status.render_pressure,
                                        live_status.capacity_scale);
                                    live_status.locked_nodes = baseline.locked_node_count();
                                    live_status.quarantined_nodes = coordinator.quarantined_node_count(now_sig_ms);
                                    live_status.total_tamper_events = coordinator.total_tamper_events();
                                    live_status.tamper_events = coordinator.recent_tamper_events(12U);
                                    live_status.episodes = decision_journal.recent(16U);
                                    (void)write_status_snapshot(build_status_json(live_status), live_status_dir);
                                }
                            }
                        }
                    } else if (info.ssi_signo == SIGHUP) {
                        handle_config_reload(steady_now_ms());
                    } else {
                        reactor.stop();
                    }
                }
            })) {
            return 1;
        }

        // Fast path 2 (200 ms while screen ON; disarmed while ScreenOff): Rapid foreground app change & launch burst trigger
        fg_timer_fd = reactor.create_timerfd(std::chrono::milliseconds(200), [&](uint32_t) {
            if (last_screen_off || config.inspection_mode || live_status.thermal_emergency) return;
            const auto fg = context_engine.resolve_foreground_app(topo.cgroups.top_app_procs_path);
            const bool changed = fg.pid != last_fg.pid || fg.package_name != last_fg.package_name;
            if (!changed && live_status.ctx.mode != ContextMode::LaunchBurst &&
                live_status.ctx.mode != ContextMode::Interactive) {
                return;
            }
            if (changed) {
                synaptic_cortex.notify_foreground_change(fg.pid, fg.package_name);
                last_cortex_consensus = synaptic_cortex.snapshot().consensus;
                live_status.synaptic_cortex = synaptic_cortex.snapshot();
            }
            last_fg = fg;
            if (boot_dec.boot_settle_active) {
                // Phase 1 (BOOT_SETTLE): observe foreground package only; 0 sysfs writes.
                live_status.ctx.foreground_pid = fg.pid;
                live_status.ctx.foreground_package = fg.package_name;
                return;
            }
            const uint64_t now_ms = steady_now_ms();
            ContextSignalInput sig{};
            sig.now_ms = now_ms;
            sig.screen_off = false;
            sig.thermal_guard = live_status.thermal_guard;
            sig.cpu_util_pct = live_status.cpu_util_pct;
            sig.gpu_busy_pct = live_status.gpu_busy_pct;
            sig.foreground_pid = fg.pid;
            sig.foreground_package = fg.package_name;
            sig.has_game_thread = fg.has_game_thread;
            sig.is_camera_app = config.enable_camera_boost && fg.is_camera_app;
            sig.has_media_thread = fg.has_media_thread;
            sig.refresh_hz = topo.refresh_hz;
            sig.low_battery_eco = live_status.low_battery_eco;
            sig.graphics_api = fg.graphics_api;
            sig.cpu_util_valid = true;
            const ContextMode prev_mode = live_status.ctx.mode;
            live_status.ctx = context_engine.evaluate(sig);
            live_status.autonomous_regime = compute_autonomous_regime(live_status);
            const bool is_launcher = ContextEngine::is_system_launcher_package(fg.package_name);
            const bool fg_learnable =
                !fg.package_name.empty() &&
                !is_launcher &&
                (fg.has_render_thread || fg.has_game_thread) &&
                !ContextEngine::is_background_system_service(fg.package_name);
            if (boot_dec.allow_learning && fg_learnable && live_status.ctx.newly_launched_app) {
                ++live_status.session.launch_bursts;
                app_dna.record_launch(fg.package_name, now_ms, to_dna_signature(fg.engine_class));
                live_status.app_dna_learned = app_dna.learned_count();
                const bool cam_launch = live_status.ctx.camera_boost_active && config.enable_camera_boost;
                decision_journal.record(
                    epoch_now_ms(),
                    cam_launch ? "uclamp" : "storage",
                    cam_launch ? "CameraBoost" : "LaunchBurst",
                    (cam_launch ? "Camera HAL + UI fast-launch: " : "Boosted ") +
                        (fg.package_name.empty() ? std::string("foreground app") : fg.package_name),
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            if (changed) {
                live_status.active_app_bias = fg_learnable ? app_dna.uclamp_bias_for(fg.package_name) : 1.0;
            }
            if (changed || live_status.ctx.mode != prev_mode) {
                const auto sf_tids = boot_dec.allow_uclamp
                    ? context_engine.resolve_surfaceflinger_tids()
                    : std::vector<int32_t>{};
                apply_active_actuators(
                    fg, sf_tids, now_ms, false, live_status.thermal_guard,
                    true, static_cast<float>(live_status.soc_temp), 0ULL);
                live_status.thread_stats = thread_scheduler.stats();
                live_status.storage_stats = storage_memory.stats();
                live_status.envelope_stats = thermal_envelope.stats();
                live_status.semantic_stats = semantic_knobs.stats();
                live_status.contended_paths = collect_contended_paths(now_ms);
                live_status.oem_yielded_paths = oem_map.permanently_yielded_paths();
            }
        });

        // Main control path (default 1000 ms; adaptive 4s/10s during ScreenOff)
        const auto interval = std::chrono::milliseconds(std::clamp(config.temp_monitor_interval_ms, 1000u, 60000u));
        thermal_timer_fd = reactor.create_timerfd(interval, [&](uint32_t) {
            if (safety_halt_requested()) {
                reactor.stop();
                return;
            }
            const auto now_tp = std::chrono::steady_clock::now();
            const double elapsed = std::clamp(
                std::chrono::duration<double>(now_tp - last_thermal_tick).count(), 0.001, 60.0);
            last_thermal_tick = now_tp;
            run_control_tick(steady_now_ms(), elapsed);
        });
        active_thermal_interval_ms = static_cast<uint32_t>(interval.count());
        update_timer_cadence(last_screen_off, live_status.battery.charging, false, false);

        (void)write_status_snapshot(build_status_json(live_status), live_status_dir);
        emit_log(false, "[CFAE] CoreFlow Engine v6.3.0 Unified Autonomous Daemon started (mode=autonomous" +
                 std::string(", storage=") + HardwareProbe::storage_type_name(topo.primary_storage) +
                 ", hz=" + std::to_string(topo.refresh_hz) +
                 ", framePacing=" + (frame_pacing.supported() ? "yes" : "no") +
                 ", appDna=" + std::to_string(app_dna.learned_count()) +
                 ", semanticKnobs=" + std::to_string(semantic_knobs.stats().discovered_total) +
                 ", memBusNodes=" + std::to_string(topo.memory_bus_nodes.size()) +
                 ", oemYielded=" + std::to_string(oem_map.yielded_count()) +
                 ", perThreadUclamp=" + (thread_scheduler.stats().supported ? "yes" : "no") +
                 ", bypassSupported=" + (longevity.is_bypass_supported() ? "yes" : "no") +
                 ", ramStatus=" + (live_status_dir != state_dir ? "yes" : "no") +
                 ", aiBackend=" + live_status.ai_backend + ").");

        reactor.run();
    }

    // Guaranteed clean shutdown, cross-reboot state persistence & OEM baseline restoration
    input_source.stop();
    frame_bridge.stop();
    (void)app_dna.flush_if_dirty();
    (void)causal_verifier.flush_if_dirty();
    (void)edp_calibrator.flush_now();
    (void)thermal_twin.flush_now();
    (void)system_learner.flush_now();
    if (preloader_dirty) {
        (void)save_preloader_state(*preloader, preloader_pkg_map, state_dir);
    }
    thread_scheduler.reset_all();
    semantic_knobs.rollback_all();
    longevity.restore_oem_baseline();
    (void)baseline.rollback_all();
    live_status.running = false;
    live_status.pid = 0;
    live_status.locked_nodes = baseline.locked_node_count();
#ifdef COREFLOW_ENABLE_TEST_HOOKS
    if (sim_mode) {
        const size_t active_mutations = baseline.modified_node_count();
        const size_t j_entries = count_journal_entries(state_dir);
        const bool j_clear = journal_clear(state_dir);
        const uint32_t rem_tids = thread_scheduler.stats().active_boosted_tids;
        std::cout << "STOPPED {\"activeMutations\":" << active_mutations
                  << ",\"journalClear\":" << (j_clear ? "true" : "false")
                  << ",\"journalEntries\":" << j_entries
                  << ",\"remainingBoostedTids\":" << rem_tids
                  << ",\"lockedNodes\":" << live_status.locked_nodes
                  << ",\"bypassActive\":" << (longevity.is_bypass_active() ? "true" : "false")
                  << "}\n" << std::flush;
        return 0;
    }
#endif
    (void)write_status_snapshot(build_status_json(live_status), state_dir);
    if (live_status_dir != state_dir) {
        const std::string ram_status_path = live_status_dir + "/status.json";
        (void)::unlink(ram_status_path.c_str());
    }
    emit_log(false, "[CFAE] CoreFlow Engine v6.3.0 Unified Autonomous Daemon stopped; OEM baseline restored.");
    return 0;
}

} // namespace coreflow::daemon
