/**
 * @file control_loop.hpp
 * @brief CoreFlow Engine v6.2.4 — Extracted ControlLoopOrchestrator (Stage 5).
 *
 * Encapsulates the unified zero-profile autonomous runtime loop, foreground/touch
 * event dispatch, actuator pipeline, self-evaluation telemetry, and deterministic
 * CF-Sim step driver cleanly outside main.cpp.
 * @license Apache-2.0
 */
#pragma once

#include <cstdint>
#include <string>

namespace coreflow::daemon {

struct ControlLoopOptions {
    bool sim_mode{false};
    std::string sysfs_root{"/sys"};
    std::string procfs_root{"/proc"};
    std::string state_dir{};
    std::string sim_config_path{};
    uint64_t start_ms{0ULL};
};

class ControlLoopOrchestrator {
public:
    explicit ControlLoopOrchestrator(ControlLoopOptions options);

    /// Runs the unified zero-profile autonomous control loop (or deterministic CF-Sim driver).
    /// Returns process exit code (0 on clean shutdown).
    int run();

private:
    ControlLoopOptions options_;
};

} // namespace coreflow::daemon
