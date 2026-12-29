/**
 * @file status_serializer.hpp
 * @brief CoreFlow daemon runtime status model and JSON serializers (--status, --atlas, --capabilities, --journal, --episodes, --diag).
 * @license Apache-2.0
 */
#pragma once

#include "coreflow/config.hpp"
#include "coreflow/hardware_longevity.hpp"
#include "coreflow/mutation_coordinator.hpp"
#include "coreflow/thermal_monitor.hpp"
#include "coreflow/v5/context_engine.hpp"
#include "coreflow/v5/hardware_probe.hpp"
#include "coreflow/v5/storage_memory_actuator.hpp"
#include "coreflow/v5/thermal_envelope_actuator.hpp"
#include "coreflow/v5/thread_scheduler.hpp"
#include "coreflow/v6/app_dna_store.hpp"
#include "coreflow/v6/causal_verifier.hpp"
#include "coreflow/v6/decision_journal.hpp"
#include "coreflow/v6/edp_knee_calibrator.hpp"
#include "coreflow/v6/graphics_api_probe.hpp"
#include "coreflow/v6/semantic_knob_engine.hpp"
#include "coreflow/v6/synaptic_cortex.hpp"
#include "coreflow/v6/system_observation_learner.hpp"
#include "coreflow-engine/src/bridge.rs.h"

#include <array>
#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>
#include <sys/types.h>
#include <vector>

namespace coreflow::daemon {

struct SessionMetrics {
    uint64_t started_steady_ms{0};
    uint64_t uptime_sec{0};
    uint64_t launch_bursts{0};
    uint64_t thermal_guard_events{0};
    uint64_t temp_samples{0};
    double temp_sum_celsius{0.0};
    double peak_soc_temp_celsius{-1.0};
    uint64_t scale_samples{0};
    double scale_sum{0.0};
    bool prev_thermal_guard{false};
};

struct HistoryPoint {
    uint64_t ts_ms{0};
    double soc_temp{-1.0};
    double thermal_pressure{0.0};
    double cpu_util_pct{0.0};
    double capacity_scale{1.0};
    std::string mode{"EFFICIENCY"};
};

struct ThermalZoneSnapshot {
    std::string id;
    std::string type;
    std::string category;
    double celsius{-1.0};
};

struct RuntimeStatusData {
    bool running{false};
    pid_t pid{0};
    DaemonConfig config{};
    v5::HardwareTopology topo{};
    v5::ContextDecision ctx{};
    bool thermal_guard{false};
    bool thermal_emergency{false};
    double soc_temp{-1.0};
    double battery_temp{-1.0};
    double thermal_pressure{0.0};
    std::string thermal_source{"unavailable"};
    double cpu_util_pct{0.0};
    double render_pressure{0.0};
    double thermal_velocity_cpm{0.0};
    // Online RC chassis model (rust/src/thermal_model.rs) driving closed-loop P_budget when confidence >= 45.
    engine::ThermalModelResult thermal_model{};
    bool thermal_model_closed_loop{false};
    bool thermal_chassis_fused{false};
    bool thermal_battery_coarse_1c{false};
    double effective_chassis_target_c{38.0};
    double power_budget_mw{-1.0};
    std::optional<double> gpu_busy_pct{};
    std::optional<double> cpu_psi{};
    std::optional<double> mem_psi{};
    std::optional<double> io_psi{};
    double capacity_scale{1.0};
    double ai_predicted_10s{0.0};
    double ai_confidence{0.0};
    v5::ThreadSchedulerStats thread_stats{};
    v5::StorageMemoryStats storage_stats{};
    v5::ThermalEnvelopeStats envelope_stats{};
    v6::SemanticKnobStats semantic_stats{};
    std::vector<std::string> semantic_knob_leaves{};
    std::vector<std::string> contended_paths{};
    std::vector<std::string> oem_yielded_paths{};
    BatteryPowerTelemetry battery{};
    v5::MemorySnapshot memory{};
    std::vector<uint64_t> cluster_cur_khz{};
    std::vector<ThermalZoneSnapshot> thermal_zones{};
    std::vector<v6::DecisionEpisode> episodes{};
    SessionMetrics session{};
    size_t baseline_nodes{0};
    bool recovery_pending{false};
    std::string last_predicted_pkg{};
    bool frame_pacing_available{false};
    bool frame_pacing_verified{false};
    std::string frame_pacing_source{"unavailable"};
    double measured_fps{0.0};
    double jank_ratio{-1.0};
    // Phase 3: Per-frame p99 deadline telemetry (strictly fail-closed on unproven/non-LTPO)
    double frame_budget_ms{16.6667};
    double p99_frame_time_ms{0.0};
    double p99_deadline_util{-1.0};
    bool p99_available{false};
    // Universal zero-eBPF schedstat starvation & /proc/vmstat thrashing telemetry
    bool schedstat_supported{false};
    double runqueue_delay_ms{0.0};
    double starvation_pressure{-1.0};
    bool vmstat_supported{false};
    double refault_file_per_sec{0.0};
    double direct_reclaim_per_sec{0.0};
    double pswpin_per_sec{0.0};
    double thrashing_pressure{0.0};
    bool direct_reclaim_storm{false};
    size_t app_dna_learned{0};
    double active_app_bias{1.0};
    double active_app_efficiency_weight{1.0};
    uint64_t app_dna_flush_count{0};
    bool charging_damped{false};
    bool boot_settle_active{false};
    double boot_settle_duration_sec{0.0};
    std::string boot_settle_exit_reason{"warm_daemon_restart"};
    double boot_ramp_progress{1.0};
    // Pillar 1: Sovereign Tamper Guard
    size_t locked_nodes{0};
    size_t guarded_nodes{0};
    std::vector<std::string> guarded_paths{};
    size_t quarantined_nodes{0};
    uint64_t total_tamper_events{0};
    std::vector<TamperEvent> tamper_events{};
    std::string conflicting_modules_json{"[]"};
    // Pillar 2: Coupled Multi-Domain Orchestration & Marginal FPS-per-Watt Water-Filling
    uint8_t symbiotic_regime{0};
    double memory_bus_scale{1.0};
    double gpu_headroom_scale{1.0};
    double waterfill_power_transfer_pct{0.0};
    double scheduler_responsiveness_scale{1.0};
    double thermal_stepdown_lead{0.0};
    uint8_t coupling_mask{0};
    // Electrochemical I^2*R_int & Persistent Digital Thermal Twin telemetry
    double cell_joule_loss_mw{0.0};
    double electrochemical_scale_cap{1.0};
    uint64_t thermal_twin_flushes{0};
    // Hybrid CFW2 + ONNX Neural Engine telemetry
    double ai_jank_risk{0.0};
    std::string ai_workload_class{"balanced"};
    std::string ai_backend{"embedded-rls-mlp"};
    // Unified Zero-Profile Autonomous Engine telemetry
    bool low_battery_eco{false};
    std::string autonomous_regime{"idle_cool"};
    // Online Causal Verification (`device_effectiveness.map`, CFEM1)
    std::array<v6::CausalDomainSnapshot, v6::CausalVerifier::kDomainCount> causal_domains{};
    uint32_t causal_effective_count{0};
    uint32_t causal_bypassed_count{0};
    uint64_t causal_flush_count{0};
    // Graphics API & Renderer Pipeline Telemetry (Vulkan / ANGLE / SkiaVK / Custom Driver)
    v6::GraphicsApiSnapshot graphics{};
    // Autonomous Daemon Intelligence & Self-Management Telemetry
    double awake_cadence_hz{1.0};
    uint64_t suppressed_false_janks{0};
    std::string preloader_bucket{"day"};
    uint64_t preloader_dwell_filtered{0};
    std::string sensor_health{"healthy"};
    // Phase 3: Online Silicon EDP Knee Discovery (`silicon_edp.map`, CFEDP2)
    v6::EdpSnapshot silicon_edp{};
    // Multi-Day System Observation & Continuous Self-Evaluation (`system_learning.cfsl`, CFSL1)
    v6::SystemLearningSnapshot system_learning{};
    // 9-Brain Octopus Architecture (`SynapticBus` + `CentralCortex` + 8 Specialist Ganglia)
    v6::SynapticBusSnapshot synaptic_cortex{};
    std::vector<v6::AppDnaEntry> app_dna_entries{};
    std::vector<HistoryPoint> history{};
};

[[nodiscard]] bool compute_low_battery_eco(const BatteryPowerTelemetry& b) noexcept;
[[nodiscard]] std::string compute_autonomous_regime(const RuntimeStatusData& s);
[[nodiscard]] std::vector<ThermalZoneSnapshot> collect_thermal_zones(const coreflow::ThermalBundle& tb);

[[nodiscard]] std::string serialize_app_dna_entries(const std::vector<v6::AppDnaEntry>& entries);
[[nodiscard]] std::string serialize_string_array(const std::vector<std::string>& items);
[[nodiscard]] std::string serialize_tamper_events_array(const std::vector<TamperEvent>& events);
[[nodiscard]] std::string serialize_episodes_array(const std::vector<v6::DecisionEpisode>& episodes);
[[nodiscard]] std::string serialize_umbrella_json(const v5::UmbrellaKernelInfo& u);

[[nodiscard]] std::string build_status_json(const RuntimeStatusData& s);
[[nodiscard]] std::string build_readonly_status_json();
[[nodiscard]] std::string build_atlas_json();
[[nodiscard]] std::string build_capabilities_json();
[[nodiscard]] std::string build_journal_json();

void print_readonly_status();
void print_atlas();
void print_capabilities();
void print_journal();
void print_episodes();
void print_diag();

#ifdef COREFLOW_ENABLE_TEST_HOOKS
[[nodiscard]] std::string build_sim_ready_json(const RuntimeStatusData& s);
[[nodiscard]] std::string build_sim_tick_json(const RuntimeStatusData& s, uint64_t now_ms, size_t journal_entries);
#endif

} // namespace coreflow::daemon
