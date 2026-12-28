/**
 * @file system_observation_learner.hpp
 * @brief CoreFlow v6.2+: Multi-Day System Observation & Continuous Self-Evaluation Engine.
 *
 * On fresh install, version upgrade, or kernel/ROM change, CoreFlow runs a non-blocking
 * 24-48 hour active calibration & self-correction overlay while the autonomous daemon
 * protects and tunes the device immediately after BOOT_SETTLE. During this window, it
 * calibrates the thermal RC model, silicon EDP knee, memory/ZRAM baseline, and App DNA.
 *
 * After graduating from initial calibration, the engine continues periodic independent
 * self-evaluation (health scoring, baseline drift detection, and causal effectiveness checks).
 *
 * @license Apache-2.0
 */
#pragma once

#include <array>
#include <cstdint>
#include <string>

namespace coreflow::v6 {

enum class LearningStepStatus : uint8_t {
    Pending = 0,
    InProgress = 1,
    Completed = 2,
};

struct LearningStepSnapshot {
    std::string id;
    LearningStepStatus status{LearningStepStatus::Pending};
    uint32_t progress_pct{0};
    std::string detail;
};

struct SelfEvaluationSnapshot {
    bool enabled{true};
    uint32_t eval_count{0};
    uint64_t last_eval_epoch_ms{0};
    uint32_t health_score{100};
    bool drift_detected{false};
    bool memory_drift_detected{false};
    bool thermal_drift_detected{false};
    std::string summary{"Waiting for initial observation phase to complete"};
};

struct SystemLearningSnapshot {
    bool active{false};
    std::string phase{"active_self_evaluating"}; // "observing" | "active_self_evaluating"
    std::string trigger{"completed"};            // "fresh_install" | "version_upgrade" | "kernel_changed" | "rom_changed" | "manual_restart" | "completed"
    std::string previous_version;
    std::string current_version;
    uint64_t started_epoch_ms{0};
    uint64_t elapsed_sec{0};
    uint64_t active_observed_sec{0};
    uint64_t min_window_sec{86400ULL};
    uint64_t max_window_sec{172800ULL};
    uint64_t remaining_sec{0};
    uint32_t overall_progress_pct{100};
    uint32_t completed_steps{6};
    uint32_t total_steps{6};
    std::string current_step_id{"autonomous_readiness"};
    SelfEvaluationSnapshot self_evaluation{};
    std::array<LearningStepSnapshot, 6> steps{};
};

struct SystemObservationInput {
    uint64_t now_epoch_ms{0};
    uint64_t tick_delta_sec{1};
    bool screen_off{false};
    bool boot_settle_active{false};

    // Hardware & OEM baseline context
    std::string soc_model;
    std::string kernel_version;
    bool umbrella_detected{false};
    uint64_t zram_bytes{0};
    uint32_t baseline_swappiness{0};
    uint32_t baseline_nodes_snapshotted{0};

    // Thermal model telemetry
    bool thermal_model_valid{false};
    uint32_t thermal_model_confidence{0};
    uint64_t thermal_model_steps{0};
    double sustainable_power_mw{0.0};
    double thermal_headroom_mw{0.0};
    bool thermal_guard{false};

    // Silicon EDP telemetry
    bool edp_calibrated{false};
    uint32_t edp_confidence{0};
    uint32_t edp_populated_bins{0};
    uint64_t edp_samples{0};

    // Memory / storage telemetry
    uint32_t memory_health_pct{100};
    double refault_file_per_sec{0.0};
    double direct_reclaim_per_sec{0.0};
    bool direct_reclaim_storm{false};
    double swap_used_pct{0.0};

    // User habits & App DNA
    uint32_t app_dna_learned{0};
    uint32_t time_bucket_index{0}; // 0=night, 1=morning, 2=afternoon, 3=evening
    double measured_fps{0.0};
    uint64_t suppressed_false_janks{0};

    // Causal verification (used during continuous self-evaluation)
    uint32_t causal_effective_count{0};
    uint32_t causal_bypassed_count{0};
};

class SystemObservationLearner {
public:
    static constexpr uint64_t kMinObservationSec = 24ULL * 3600ULL;  // 1 full day minimum
    static constexpr uint64_t kMaxObservationSec = 48ULL * 3600ULL;  // 2 full days maximum
    static constexpr uint64_t kSelfEvalIntervalSec = 6ULL * 3600ULL; // 6-hour autonomous self-audit
    static constexpr uint64_t kDriftRecoveryEvalIntervalSec = 900ULL; // 15-min recovery check when drift is active
    static constexpr uint64_t kPersistIntervalSec = 600ULL;          // Persist at most every 10 min

    static constexpr const char* kStateFilename = "system_learning.cfsl";

    void initialize(const std::string& state_dir,
                    const std::string& engine_version,
                    const std::string& kernel_version,
                    const std::string& rom_fingerprint,
                    uint64_t now_epoch_ms,
                    bool skip_initial_observation = false) noexcept;

    /**
     * @brief Reloads persisted state (e.g. after CLI --learning-skip / --learning-restart + SIGHUP).
     */
    void reload_from_disk(const std::string& engine_version,
                          const std::string& kernel_version,
                          const std::string& rom_fingerprint,
                          uint64_t now_epoch_ms) noexcept;

    /**
     * @brief Advances observation progress or runs periodic self-evaluation.
     * Returns true on the single tick when the observation phase graduates to active mode.
     */
    bool observe_tick(const SystemObservationInput& in) noexcept;

    /**
     * @brief Immediately completes the observation phase (user override).
     */
    bool skip_observation(uint64_t now_epoch_ms) noexcept;

    /**
     * @brief Restarts a fresh 1-2 day observation phase (user override).
     */
    bool restart_observation(uint64_t now_epoch_ms, const std::string& reason = "manual_restart") noexcept;

    /**
     * @brief Durably persists current observation/self-evaluation state immediately (e.g. on clean shutdown).
     */
    bool flush_now() noexcept;

    /**
     * @brief Static CLI helpers that mutate system_learning.cfsl directly before sending SIGHUP.
     */
    static bool write_skip_command(const std::string& state_dir,
                                   const std::string& engine_version,
                                   const std::string& kernel_version,
                                   const std::string& rom_fingerprint,
                                   uint64_t now_epoch_ms) noexcept;

    static bool write_restart_command(const std::string& state_dir,
                                      const std::string& engine_version,
                                      const std::string& kernel_version,
                                      const std::string& rom_fingerprint,
                                      uint64_t now_epoch_ms) noexcept;

    [[nodiscard]] bool is_observing() const noexcept { return observing_; }
    [[nodiscard]] const SystemLearningSnapshot& snapshot() const noexcept { return snapshot_; }
    [[nodiscard]] static const char* step_status_str(LearningStepStatus s) noexcept;

private:
    bool load_state_file() noexcept;
    bool persist_state_file() noexcept;
    void refresh_snapshot(const SystemObservationInput* in, uint64_t now_epoch_ms) noexcept;
    void run_self_evaluation(const SystemObservationInput& in) noexcept;

    std::string state_dir_;
    std::string state_path_;
    std::string engine_version_;
    std::string previous_version_;
    std::string kernel_version_;
    std::string rom_fingerprint_;

    bool initialized_{false};
    bool observing_{false};
    std::string trigger_{"completed"};
    uint64_t started_epoch_ms_{0};
    uint64_t completed_epoch_ms_{0};
    uint64_t active_observed_sec_{0};
    uint64_t mem_samples_{0};
    uint32_t time_buckets_mask_{0};
    uint64_t last_persist_epoch_ms_{0};

    // Baseline memory stats observed during learning (used later for drift detection)
    double baseline_avg_mem_health_{80.0};
    double baseline_reclaim_storm_rate_{0.0};
    uint64_t storm_ticks_window_{0};
    uint64_t eval_ticks_window_{0};
    uint64_t thermal_guard_ticks_window_{0};
    double mem_health_sum_window_{0.0};

    SelfEvaluationSnapshot self_eval_{};
    SystemLearningSnapshot snapshot_{};
};

} // namespace coreflow::v6
