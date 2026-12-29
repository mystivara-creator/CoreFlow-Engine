/**
 * @file synaptic_cortex.hpp
 * @brief CoreFlow v6.2.4 — 9-Brain Octopus Architecture (1 Central Cortex + 8 Specialist Ganglia + SynapticBus).
 *
 * Implements a deterministic, zero-allocation, physics-constrained neural control bus:
 *  - Brain 0 (Central Cortex): Weighted excitatory/inhibitory consensus + Absolute Physical Cross-Veto.
 *  - Brain 1 (Context & Intent Ganglion): 7-Neuron Bayesian Log-Odds Evidence Network with asymmetric
 *    temporal belief integration (eliminates false 3D Gaming latches on SkiaVK UI blur / utilities).
 *  - Brain 2 (Thermal Physics Ganglion): Fused chassis/battery/SoC + 10s RLS-MLP lookahead + outdoor shift.
 *  - Brain 3 (Compute & Scheduler Ganglion): CPU load, PSI, schedstat runqueue delay & starvation.
 *  - Brain 4 (Graphics & Frame Pacing Ganglion): GPU busy, p99 deadline util, FPS & bottleneck separation.
 *  - Brain 5 (Memory & Compression Ganglion): RAM pressure, mem PSI, file refaults & reclaim storm defense.
 *  - Brain 6 (Storage & I/O Ganglion): io_psi & launch burst demand.
 *  - Brain 7 (Power & Longevity Ganglion): Live charger connection veto, SOC safety floor & battery heat.
 *  - Brain 8 (Sovereign & Integrity Ganglion): Observation sanctuary, tamper events & OEM coexistence health.
 *
 * Guarantees:
 *  - 100% noexcept, zero heap allocations on hot path, < 50 us per tick.
 *  - Zero wakeups during ScreenOff (immediately resets transient excitation & asserts kVetoScreenOff).
 * @license Apache-2.0
 */
#pragma once

#include "coreflow/v5/context_engine.hpp"

#include <array>
#include <cstddef>
#include <cstdint>
#include <string>
#include <string_view>

namespace coreflow::v6 {

enum class GanglionId : uint8_t {
    Context = 0,
    Thermal = 1,
    Compute = 2,
    Graphics = 3,
    Memory = 4,
    Storage = 5,
    Power = 6,
    Sovereign = 7,
    Count = 8,
};

enum class CortexIntent : uint8_t {
    IdleEquilibrium = 0,
    InteractiveUi = 1,
    LaunchBurst = 2,
    MediaPlayback = 3,
    CameraCapture = 4,
    Gaming3D = 5,
    MemoryDefense = 6,
    ThermalGuard = 7,
    ThermalEmergency = 8,
    Observing = 9,
    Excluded = 10,
    ScreenOff = 11,
};

enum class WorkloadBottleneck : uint8_t {
    None = 0,
    GpuBound = 1,
    CpuStarved = 2,
    MemoryBound = 3,
    IoBound = 4,
    ThermalLimited = 5,
};

// Explicit physical cross-veto flags enforced by Brain 0 (Central Cortex)
namespace CortexVeto {
inline constexpr uint32_t kNone = 0U;
inline constexpr uint32_t kScreenOff = 1U << 0;
inline constexpr uint32_t kAppExcluded = 1U << 1;
inline constexpr uint32_t kThermalHard = 1U << 2;
inline constexpr uint32_t kThermalWarm = 1U << 3;
inline constexpr uint32_t kUnplugged = 1U << 4;
inline constexpr uint32_t kLowSocFloor = 1U << 5;
inline constexpr uint32_t kNonGameWorkload = 1U << 6;
inline constexpr uint32_t kMemoryStorm = 1U << 7;
inline constexpr uint32_t kObserving = 1U << 8;
inline constexpr uint32_t kCellDegraded = 1U << 9;
} // namespace CortexVeto

struct GanglionSignal {
    double excitatory{0.0}; // [0.0 .. 1.0] demand / boost excitation
    double inhibitory{0.0}; // [0.0 .. 1.0] brake / cooling / suppression pressure
    double confidence{0.0}; // [0.0 .. 1.0] telemetry/evidence confidence
    uint32_t veto_mask{0U}; // CortexVeto bitmask asserted by this ganglion
    uint8_t state_code{0U}; // Ganglion-local diagnostic state
};

// Individual log-odds neuron activations inside Brain 1 (Context & Intent Ganglion)
struct ContextNeuronActivations {
    double engine_3d{0.0};        // Verified 3D engine thread/library (Unity/UE4/VulkanThread/etc.)
    double graphics_api{0.0};     // Vulkan/GLES positive vs SkiaVK UI negative
    double load_coherence{0.0};   // CPU x GPU sustained coherence (inhibits GPU-only UI blur)
    double frame_pacing{0.0};     // FPSGO/p99/render_pressure active regularity
    double touch_rhythm{0.0};     // Active user touch vs passive idle display
    double semantic_inhibit{0.0}; // Launcher/camera/media/utility non-game inhibition
    double app_dna_prior{0.0};    // Learned App DNA historical prior
    double total_log_odds{0.0};   // Sum of weighted neuron log-odds
    double instant_prob{0.0};     // sigmoid(total_log_odds)
};

struct ContextBeliefState {
    double gaming_prob{0.0};      // Temporally integrated P(Gaming3D) [0.0 .. 1.0]
    double interactive_prob{0.0}; // P(Interactive UI) [0.0 .. 1.0]
    double media_prob{0.0};       // P(Media playback) [0.0 .. 1.0]
    double camera_prob{0.0};      // P(Camera capture) [0.0 .. 1.0]
    double idle_prob{1.0};        // P(Idle equilibrium) [0.0 .. 1.0]
    bool gaming_latched{false};   // Hysteretic Bayesian gaming latch
    ContextNeuronActivations neurons{};
};

struct CortexConsensus {
    CortexIntent dominant_intent{CortexIntent::IdleEquilibrium};
    WorkloadBottleneck bottleneck{WorkloadBottleneck::None};
    uint32_t veto_mask{0U};
    double net_excitation{0.0};       // Weighted excitatory sum across ganglia [0.0 .. 1.0]
    double net_inhibition{0.0};       // Weighted inhibitory sum across ganglia [0.0 .. 1.0]
    double coherence_score{1.0};      // Cross-ganglion agreement [0.0 .. 1.0]
    double recommended_headroom{1.0}; // Smooth physical headroom ceiling [0.25 .. 1.0]
    bool allow_gaming_mode{false};
    bool allow_performance_governor{false};
    bool allow_auto_bypass_charging{false};
    bool allow_speculative_boost{true};
    bool allow_memory_prefetch{true};
};

struct SynapticBusSnapshot {
    static constexpr size_t kGanglionCount = static_cast<size_t>(GanglionId::Count);
    uint64_t tick_count{0};
    uint64_t last_eval_ms{0};
    std::array<GanglionSignal, kGanglionCount> ganglia{};
    ContextBeliefState context_belief{};
    CortexConsensus consensus{};
};

// Zero-allocation sensor frame fed from ControlLoopOrchestrator on every awake tick.
struct CortexSensorFrame {
    uint64_t now_ms{0};
    bool screen_off{false};
    bool observing_or_paused{false};
    bool app_excluded{false};
    bool launch_burst_active{false};

    // Foreground & App signals (Brain 1)
    int32_t foreground_pid{0};
    std::string_view foreground_package{};
    bool has_game_thread{false};
    bool is_camera_app{false};
    bool has_media_thread{false};
    v5::ForegroundGraphicsApi graphics_api{v5::ForegroundGraphicsApi::Unknown};
    uint64_t ms_since_last_touch{60000ULL};
    bool touch_active{false};
    double app_dna_bias{1.0};
    double app_dna_efficiency_weight{1.0};
    double app_dna_thermal_cpm{0.0};
    double app_dna_natural_fps_cap{0.0};
    uint32_t app_dna_samples{0};

    // Thermal signals (Brain 2)
    double soc_temp_c{-1.0};
    double battery_temp_c{-1.0};
    double effective_chassis_c{-1.0};
    double ambient_c{25.0};
    double thermal_pressure{0.0};
    double thermal_velocity_cpm{0.0};
    double ai_predicted_10s{0.0};
    double ai_confidence{0.0};
    bool thermal_guard{false};
    bool thermal_emergency{false};
    bool thermal_drift_detected{false};

    // Compute & Scheduler signals (Brain 3)
    double cpu_util_pct{0.0};
    bool cpu_util_valid{false};
    double cpu_psi{0.0};
    bool cpu_psi_valid{false};
    double runqueue_delay_ms{0.0};
    double starvation_pressure{0.0};

    // Graphics & Frame Pacing signals (Brain 4)
    double gpu_busy_pct{-1.0}; // < 0 means unavailable
    double render_pressure{0.0};
    double measured_fps{0.0};
    double p99_deadline_util{-1.0};
    double jank_ratio{-1.0};
    bool frame_pacing_verified{false};

    // Memory & Storage signals (Brain 5 & 6)
    double avail_ram_ratio{0.5};
    double mem_psi{0.0};
    double io_psi{0.0};
    double thrashing_pressure{0.0};
    double refault_file_per_sec{0.0};
    bool direct_reclaim_storm{false};
    bool memory_drift_detected{false};

    // Power & Charger signals (Brain 7)
    bool battery_available{false};
    bool charging{false};
    bool discharging{false};
    bool bypass_currently_active{false};
    int battery_capacity_pct{100};
    bool low_battery_eco{false};
    bool cell_degraded_shield{false};
    bool voltage_sag_active{false};

    // Sovereign & Integrity signals (Brain 8)
    uint64_t total_tamper_events{0};
    uint32_t guarded_nodes{0};
    uint32_t contended_nodes{0};
    uint32_t causal_effective_count{0};
    uint32_t causal_bypassed_count{0};
    uint32_t system_health_score{100U};
};

class SynapticCortex {
public:
    SynapticCortex() noexcept = default;

    // Resets all temporal belief integrators (e.g. on config reload or ScreenOff).
    void reset() noexcept;

    // Immediate O(1) foreground-switch reset called from 200ms fast fg_timer_fd path
    // so fast-path actuators never see a stale gaming latch from the previous app.
    void notify_foreground_change(int32_t pid, std::string_view pkg) noexcept;

    // Runs all 8 Specialist Ganglia onto the SynapticBus, then arbitrates consensus in Brain 0.
    [[nodiscard]] CortexConsensus evaluate(const CortexSensorFrame& frame) noexcept;

    // Unifies Brain 0's exported bottleneck with the Rust Water-Filling Orchestrator regime
    // whenever no higher-priority Thermal/MemoryStorm override is active.
    void sync_orchestrator_bottleneck(uint8_t symbiotic_regime) noexcept;

    // Read-only diagnostic snapshot for --status / --diag JSON serialization.
    [[nodiscard]] const SynapticBusSnapshot& snapshot() const noexcept { return bus_; }

    [[nodiscard]] static const char* ganglion_name(GanglionId id) noexcept;
    [[nodiscard]] static const char* intent_name(CortexIntent intent) noexcept;
    [[nodiscard]] static const char* bottleneck_name(WorkloadBottleneck b) noexcept;

private:
    SynapticBusSnapshot bus_{};

    // Temporal state for Brain 1 (Context & Intent Ganglion)
    int32_t last_fg_pid_{0};
    std::string last_fg_pkg_;
    uint64_t last_belief_step_ms_{0};
    double gaming_belief_{0.0};
    bool gaming_latched_{false};

    // Temporal hysteresis for Brain 7 (Power SOC floor)
    bool soc_floor_latched_{false};

    void eval_context_ganglion(const CortexSensorFrame& f) noexcept;
    void eval_thermal_ganglion(const CortexSensorFrame& f) noexcept;
    void eval_compute_ganglion(const CortexSensorFrame& f) noexcept;
    void eval_graphics_ganglion(const CortexSensorFrame& f) noexcept;
    void eval_memory_ganglion(const CortexSensorFrame& f) noexcept;
    void eval_storage_ganglion(const CortexSensorFrame& f) noexcept;
    void eval_power_ganglion(const CortexSensorFrame& f) noexcept;
    void eval_sovereign_ganglion(const CortexSensorFrame& f) noexcept;
    void arbitrate_central_cortex(const CortexSensorFrame& f) noexcept;
};

} // namespace coreflow::v6
