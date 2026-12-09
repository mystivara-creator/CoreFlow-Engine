#pragma once
#include <string>
#include <chrono>
#include <string_view>
#include <vector>
#include <array>
#include <cstddef>
#include <cstdint>
#include <mutex>
#include <unordered_map>

namespace coreflow {
struct ThermalSensorReading {
    std::string id, type;
    int category{0}; // 0 diagnostic/unknown, 1 compute, 2 battery, 3 skin, 4 board/power
    float celsius{-1};
    bool valid{false}, policy_available{false};
    uint64_t sample_timestamp_ns{0};
    uint64_t source_mtime_ns{0};
    uint64_t freshness_sample_span_ns{0};
    uint32_t freshness_samples_count{0};
    bool freshness_valid{false};
    bool freshness_stale{false};
    double pressure{0};
    double velocity_celsius_per_sec{0.0};
    bool velocity_valid{false};
    uint32_t velocity_samples_count{0};
    double velocity_sample_duration_sec{0.0};
};
struct TemperatureTrendSample {
    float celsius{-1.0f};
    uint64_t timestamp_ns{0};
};

struct TemperatureVelocityReading {
    double velocity_celsius_per_sec{0.0}; // d(temp)/dt in °C/s. Negative = cooling, positive = warming.
    bool valid{false};                   // True only if backed by valid actual physical sensor readings.
    uint32_t valid_samples_count{0};     // Number of valid actual temperature sensor samples in window.
    double sample_duration_sec{0.0};     // Time delta elapsed across the samples in seconds.
    float current_temperature_celsius{-1.0f}; // Most recent valid temperature in °C.
    uint64_t timestamp_ns{0};            // Monotonic timestamp of the reading in nanoseconds.
};

struct ThermalSensorFreshness final {
    bool valid{false};
    bool stale{false};
    uint32_t samples{0};
    uint64_t sample_span_ns{0};
    uint64_t last_sample_ns{0};
};

class ThermalSensorFreshnessTracker final {
public:
    void record_sample(float celsius, uint64_t source_mtime_ns,
                       uint64_t timestamp_ns) noexcept;
    [[nodiscard]] ThermalSensorFreshness evaluate(uint64_t now_ns) const noexcept;
    void reset() noexcept;

private:
    int64_t last_milli_celsius_{-1};
    uint64_t first_sample_ns_{0};
    uint64_t last_sample_ns_{0};
    uint64_t last_progress_ns_{0};
    uint64_t last_source_mtime_ns_{0};
    uint32_t samples_{0};
    uint32_t unchanged_samples_{0};
    bool progress_seen_{false};
    bool stale_{false};
};

class TemperatureTrendTracker {
public:
    explicit TemperatureTrendTracker(size_t capacity = 8) noexcept;

    // Records an actual physical temperature reading with an explicit nanosecond monotonic timestamp.
    // Invalid readings (celsius < 0.0f, NaN, or non-finite) do not enter history.
    void record_sample(float celsius, uint64_t timestamp_ns) noexcept;

    // Evaluates current temperature velocity in °C/s via linear regression across the sample window.
    [[nodiscard]] TemperatureVelocityReading evaluate_velocity() const noexcept;

    // Clears all history (e.g. on sensor failure, stall, or state reset).
    void reset() noexcept;

    [[nodiscard]] size_t sample_count() const noexcept { return count_; }

private:
    static constexpr size_t kMaxSamples = 16;
    std::array<TemperatureTrendSample, kMaxSamples> samples_{};
    size_t count_{0};
    size_t capacity_{8};
};

struct ThermalAssessment {
    bool available{false};
    bool emergency{false};
    double pressure{0}; // Policy-relative index, never a temperature in Celsius.
    int severity{-1};
    std::string source{"unavailable"};
    std::string sensor;
    std::vector<ThermalSensorReading> readings;
    TemperatureVelocityReading temperature_velocity{};
    bool incomplete{false};
    bool degraded{false};
    bool platform_status_valid{false};
    bool headroom_valid{false};
    float headroom_value{-1.0f};
    bool sysfs_trip_policy_valid{false};
    bool sensor_readings_complete{true};
    bool fallback_active{false};
};
struct MultiSensorProfile {
    float cpu_average{-1.0f};
    float cpu_peak{-1.0f};
    float gpu_average{-1.0f};
    float board_average{-1.0f};
    float battery{-1.0f};
    float skin{-1.0f};
    float composite_soc{-1.0f};
    size_t valid_cpu_count{0};
    size_t valid_gpu_count{0};
    size_t total_valid_sensors{0};
};

struct ThermalBundle {
    ThermalAssessment assessment;
    MultiSensorProfile profile;
    float composite_celsius{-1.0f};
    float battery_celsius{-1.0f};
    float skin_celsius{-1.0f};
};

struct GenericThermalFallbackInput {
    float soc_temp_celsius{-1.0f};
    float skin_temp_celsius{-1.0f};
    float battery_temp_celsius{-1.0f};
    float chassis_recover_celsius{40.0f};
    float chassis_trip_celsius{44.0f};
    float emergency_margin_celsius{12.0f};
};

[[nodiscard]] ThermalAssessment assessment_from_android_severity(int severity);
[[nodiscard]] ThermalAssessment apply_android_headroom(ThermalAssessment base, float headroom);
[[nodiscard]] ThermalAssessment fuse_thermal_assessments(ThermalAssessment platform, ThermalAssessment sensors);
[[nodiscard]] ThermalAssessment evaluate_generic_thermal_fallback(
    const GenericThermalFallbackInput& input) noexcept;

class ThermalMonitor {
public:
    explicit ThermalMonitor(std::string_view sysfs_root = "/sys/class/thermal");
    [[nodiscard]] float hottest_celsius() const;
    [[nodiscard]] float composite_celsius() const;
    [[nodiscard]] float battery_celsius() const;
    [[nodiscard]] float skin_celsius() const;
    [[nodiscard]] MultiSensorProfile multi_sensor_profile() const;
    [[nodiscard]] ThermalAssessment assess(bool headroom = true) const;
    [[nodiscard]] ThermalBundle sample_bundle(bool headroom = true, uint64_t virtual_now_ns = 0) const;
    [[nodiscard]] TemperatureVelocityReading current_temperature_velocity() const;
    void record_temperature_sample(float celsius, uint64_t timestamp_ns) const;
    void invalidate_discovery_cache() const noexcept;
private:
    struct Sensor {
        std::string path;
        std::string temp_path;
        std::string type;
        int category{0};
        bool is_hwmon{false};
        bool trips_cached{false};
        float cached_passive{-1.0f};
        float cached_hot{-1.0f};
        float cached_critical{-1.0f};
        float cached_hyst{0.0f};
    };
    std::string sysfs_root_;
    mutable std::mutex monitor_mutex_;
    mutable std::vector<Sensor> sensors_;
    mutable std::chrono::steady_clock::time_point discovery_at_{};
    mutable uint64_t discovery_at_virtual_ns_{0};
    mutable TemperatureTrendTracker trend_tracker_{8};
    mutable std::unordered_map<std::string, TemperatureTrendTracker> sensor_trend_trackers_;
    mutable std::unordered_map<std::string, ThermalSensorFreshnessTracker> sensor_freshness_trackers_;
    void discover_sensors_locked(uint64_t virtual_now_ns = 0) const;
    float hottest_category_locked(int category) const;
    float battery_celsius_locked() const;
    MultiSensorProfile multi_sensor_profile_locked() const;
    ThermalBundle sample_bundle_locked(bool use_headroom, uint64_t virtual_now_ns = 0) const;
};
}
