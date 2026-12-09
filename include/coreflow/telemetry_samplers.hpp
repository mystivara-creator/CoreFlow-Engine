/**
 * @file telemetry_samplers.hpp
 * @brief Lightweight zero-heap CPU utilization & per-thread render-load samplers and daemon JSON/time helpers.
 * @license Apache-2.0
 */
#pragma once

#include <array>
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace coreflow::daemon {

[[nodiscard]] uint64_t steady_now_ms() noexcept;
[[nodiscard]] uint64_t epoch_now_ms() noexcept;
[[nodiscard]] double safe_num(double v, double fallback = 0.0) noexcept;
[[nodiscard]] std::string json_str(std::string_view text);

class CpuUtilSampler {
public:
    explicit CpuUtilSampler(std::string procfs_root = "/proc") noexcept;
    [[nodiscard]] double sample() noexcept;

private:
    std::string stat_path_{"/proc/stat"};
    uint64_t prev_total_{0};
    uint64_t prev_idle_{0};
    double last_pct_{0.0};
};

// Lightweight zero-heap closed-loop RenderThread/GameThread CPU saturation sampler (0.0..1.0).
class RenderLoadSampler {
public:
    static constexpr size_t kMaxSlots = 4U;

    explicit RenderLoadSampler(std::string procfs_root = "/proc") noexcept;
    [[nodiscard]] double sample(int32_t pid, const std::vector<int32_t>& tids, double elapsed_sec) noexcept;

private:
    struct Slot {
        int32_t tid{0};
        uint64_t ticks{0};
        bool valid{false};
    };

    [[nodiscard]] bool read_tid_cpu_ticks(int32_t pid, int32_t tid, uint64_t& out_ticks) const noexcept;

    std::string procfs_root_{"/proc"};
    double clk_tck_{100.0};
    int32_t last_pid_{0};
    std::array<Slot, kMaxSlots> prev_slots_{};
    double last_pressure_{0.0};
};

} // namespace coreflow::daemon
