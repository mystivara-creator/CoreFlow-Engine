/**
 * @file hardware_longevity.hpp
 * @brief Battery Thermal Step-Charging & UFS Storage Longevity Subsystem
 * @author mystivara-creator
 * @license Apache-2.0
 */

#pragma once

#include <string>
#include <chrono>
#include <mutex>
#include <vector>
#include <cstdint>
#include "types.hpp"
#include <string_view>

namespace coreflow {
class CentralMutationCoordinator;
enum class MutationDomain : uint8_t;
enum class ControllerPriority : uint8_t;

struct LongevityConfig {
    bool enable_battery_step_charging{true};
    bool enable_ufs_burst_pacing{true};
    float battery_step_temp_threshold{41.5f}; ///< Thermal threshold to step down charging
    uint32_t stepped_charge_current_ma{1500};   ///< Reduced charging current during high loads
    uint32_t top_app_io_weight{800};             ///< cgroups v2 I/O priority for foreground
    uint32_t background_io_weight{50};           ///< cgroups v2 I/O limit for background apps
    bool night_trickle_charge{false};            ///< Smart Charging 2.0: gentle overnight step-charge (23:00-06:00)
};

struct BatteryPowerTelemetry {
    bool available{false};
    bool charging{false};
    bool fast_charging{false};
    bool thermal_step_active{false};
    double temperature_celsius{-1.0};
    double current_ma{0.0};
    double voltage_mv{0.0};
    double power_mw{0.0};
    uint64_t charge_limit_ua{0};
    uint64_t oem_baseline_ua{0};
    int battery_capacity_pct{-1};
    bool bypass_supported{false};
    bool bypass_active{false};
    uint32_t charge_limit_pct{0};
    std::string bypass_reason{"off"};
    std::string bypass_mode{"unsupported"};    // "power_path" | "charge_pause" | "unsupported"
    bool bypass_hardware_verified{false};      // true only on creator-verified hardware (PARROTPRO / SM6475)
    std::string bypass_node_path{};
    std::string status{"Unknown"};
    double charging_heat_rate_cpm{0.0};
    std::string smart_charging_state{"normal"};
    // Brain 7 — Battery Cell Health & Degraded-Cell Guardian (real power_supply physics)
    double soh_pct{-1.0};                  // charge_full / charge_full_design * 100 (-1 = unavailable)
    int cycle_count{-1};                   // battery cycle_count (-1 = unavailable)
    std::string kernel_health{"Unknown"};  // /sys/class/power_supply/battery/health
    double internal_resistance_mohm{-1.0}; // online dynamic |dV| / |dI| in mOhm (-1 = insufficient transitions)
    bool voltage_sag_active{false};        // live voltage < 3550mV while discharging at >= 20% SOC
    bool soc_cliff_detected{false};        // rapid SOC cliff (>= 10%/5m) or vertical plug-in jump (>= 15%/2m)
    bool degraded_cell_shield{false};      // unified active protection shield for worn/swollen cells
    std::string cell_health_grade{"healthy"}; // "healthy" | "aging" | "degraded" | "critical"
    std::string cell_health_reason{"none"};   // primary measured cause
    std::string battery_technology{"Unknown"};// /sys/class/power_supply/battery/technology (Li-poly, Li-ion, etc.)
    std::string battery_authentic{"unknown"}; // "authentic" | "aftermarket" | "unknown" (from kernel authentic node)
    std::string battery_model{};              // qcom-battery/battery_type or power_supply/battery/model_name
};

struct CellHealthTrackerState {
    double prev_voltage_mv{-1.0};
    double prev_current_ma{0.0};
    bool prev_charging{false};
    uint64_t prev_sample_ms{0};
    int anchor_soc_pct{-1};
    uint64_t anchor_soc_ms{0};
    int plug_baseline_soc_pct{-1};
    uint64_t plug_transition_ms{0};
    double r_int_ewma_mohm{-1.0};
    uint32_t r_int_samples{0};
    bool voltage_sag_latched{false};
    uint64_t soc_cliff_until_ms{0};
};

class HardwareLongevityManager {
public:
    explicit HardwareLongevityManager(CentralMutationCoordinator& coordinator, std::string sys_root = "/sys",
                                      std::string proc_root = "/proc");
    ~HardwareLongevityManager();
    HardwareLongevityManager(const HardwareLongevityManager&) = delete;
    HardwareLongevityManager& operator=(const HardwareLongevityManager&) = delete;

    /// Dynamically discover battery and storage control nodes
    void initialize(const LongevityConfig& config);

    /// Gate bypass/charge-pause actuation to creator-verified hardware platforms
    void set_bypass_hardware_verified(bool verified) noexcept;
    [[nodiscard]] bool is_bypass_hardware_verified() const noexcept;
    [[nodiscard]] static bool is_verified_bypass_soc(std::string_view soc_model) noexcept;

    /// Evaluate battery thermal load and step-charge if overheating (or gentle-charging degraded cell)
    bool monitor_battery_thermals(float current_soc_temp);

    /// Apply CFJ4-journaled Bypass Charging & Charge Ceiling % (fail-closed when unsupported)
    bool apply_power_control(bool manual_bypass, bool gaming_mode,
                             bool bypass_on_gaming, uint32_t charge_limit_pct,
                             bool auto_gaming_thermal_bypass = false,
                             double outdoor_shift_c = 0.0);

    /// Apply UFS storage write pacing to minimize write amplification and frame stutter
    bool apply_storage_pacing();

    /// Revert any battery/storage/bypass changes back to OEM factory baseline
    void restore_oem_baseline();

    [[nodiscard]] bool is_battery_guarded() const noexcept;
    [[nodiscard]] bool is_bypass_supported() const noexcept;
    [[nodiscard]] bool is_bypass_active() const noexcept;
    [[nodiscard]] bool is_storage_paced() const noexcept;
    [[nodiscard]] bool is_degraded_cell_shield_active() const noexcept;
    [[nodiscard]] std::string battery_node_path() const;
    [[nodiscard]] BatteryPowerTelemetry sample_battery_telemetry() const;
    [[nodiscard]] BatteryPowerTelemetry sample_and_update_cell_health(uint64_t now_ms);
    [[nodiscard]] static BatteryPowerTelemetry probe_battery_telemetry(std::string_view sys_root = "/sys");

    /// Deterministic electrochemical cell-health evaluator (SoH, dynamic R_int, Voltage Sag, SOC Cliff).
    static void evaluate_cell_health_step(
        BatteryPowerTelemetry& tel,
        uint64_t now_ms,
        CellHealthTrackerState& state) noexcept;

    /// Quantization-proof charging heat-rate estimator (handles 1.0C integer sensors without derivative spikes).
    [[nodiscard]] static double step_charging_heat_rate(
        double temp_c, double dt_sec,
        double& last_change_c, double& unchanged_sec, double& rate_ewma_cpm) noexcept;

    /// Hard lithium-ion SOC floor for bypass charging: auto-release at <= 20%
    /// and require >= 25% hysteresis before re-enabling to prevent UVLO brownout.
    static constexpr int kBypassMinSocFloorPct = 20;
    static constexpr int kBypassResumeSocPct = 25;
    static constexpr int kDegradedBypassMinSocFloorPct = 30;
    static constexpr int kDegradedBypassResumeSocPct = 35;

private:
    struct PendingLeaseRelease {
        MutationDomain domain;
        std::string transaction_id;
    };

    // Strict lock-ordering invariant (T7):
    // `mutex_` is NEVER held while calling CentralMutationCoordinator methods
    // (acquire_lease / release_lease) or MountTopologyResolver filesystem walks.
    CentralMutationCoordinator& coordinator_;
    std::string root_;
    std::string proc_root_;
    std::string controller_name_;
    mutable std::mutex mutex_;

    LongevityConfig config_;
    std::string battery_dir_;
    std::string qcom_battery_dir_;
    std::string battery_node_;
    std::string restrict_chg_node_;
    std::string battery_temp_node_;
    std::string battery_status_node_;
    std::string battery_current_node_;
    std::string battery_voltage_node_;
    std::string battery_capacity_node_;
    std::string bypass_node_;
    std::string bypass_enable_val_;
    std::string bypass_disable_val_;
    std::string bypass_mode_{"unsupported"};
    bool bypass_hardware_verified_{true};
    std::string typec_mode_node_;
    bool battery_is_lipoly_{false};
    bool battery_is_aftermarket_{false};
    bool battery_stepped_{false};
    bool bypass_active_{false};
    bool ceiling_latched_{false};
    bool gaming_thermal_bypass_latched_{false};
    bool soc_floor_latched_{false};
    uint32_t active_charge_limit_pct_{0};
    std::string bypass_reason_{"off"};
    bool storage_paced_{false};
    uint64_t charge_baseline_ua_{0};
    uint64_t last_charge_ua_{0};
    bool battery_mutation_active_{false};
    std::chrono::steady_clock::time_point next_storage_probe_{};
    std::string battery_transaction_id_;
    std::string storage_transaction_id_;
    uint64_t transaction_generation_{0};
    std::vector<std::string> storage_mutation_paths_;
    // Smart Charging 2.0 quantization-proof heat-rate telemetry & state
    double prev_charge_temp_c_{-100.0};
    std::chrono::steady_clock::time_point prev_charge_sample_tp_{};
    double charge_unchanged_sec_{0.0};
    double charging_heat_rate_cpm_{0.0};
    bool night_trickle_active_{false};
    bool cell_shield_gentle_active_{false};
    // Brain 7 electrochemical cell-health tracker
    CellHealthTrackerState cell_health_state_{};
    bool degraded_cell_shield_{false};
    bool voltage_sag_active_{false};
    bool soc_cliff_detected_{false};
    std::string cell_health_grade_{"healthy"};
    std::string cell_health_reason_{"none"};

    void discover_battery_node();
    void refresh_battery_identity_locked() noexcept;
    void flush_releases(std::vector<PendingLeaseRelease>& releases) noexcept;
    void queue_power_release_if_idle_locked(std::vector<PendingLeaseRelease>& releases);
    bool rollback_battery_locked(std::vector<PendingLeaseRelease>& releases) noexcept;
    bool rollback_bypass_locked(std::vector<PendingLeaseRelease>& releases) noexcept;
    bool rollback_storage_locked(std::vector<PendingLeaseRelease>& releases) noexcept;
    bool handle_preemption(MutationDomain domain, std::string_view transaction_id) noexcept;
};

} // namespace coreflow

