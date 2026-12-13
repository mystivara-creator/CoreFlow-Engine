/**
 * @file cli_commands.hpp
 * @brief CoreFlow daemon one-shot CLI handlers (--status, --set-config, --resolve-tamper, --stop, --learning-*, --sim-loop).
 * @license Apache-2.0
 */
#pragma once

#include <cstdint>
#include <string>
#include <string_view>

namespace coreflow::daemon {

#ifdef COREFLOW_ENABLE_TEST_HOOKS
struct SimLoopOptions {
    bool enabled{false};
    std::string sysfs_root;
    std::string procfs_root;
    std::string state_dir;
    std::string config_path;
    uint64_t start_ms{1000ULL};
};

[[nodiscard]] bool sim_safe_tmp_path(std::string_view p) noexcept;
[[nodiscard]] bool parse_sim_loop_args(int argc, char* argv[], SimLoopOptions& out);
[[nodiscard]] bool prepare_sim_boot_id_file(const std::string& state_dir, std::string& out_boot_id_path);
#endif

struct CliDispatchResult {
    bool handled{false};
    int exit_code{0};
    bool fork_daemon{false};
#ifdef COREFLOW_ENABLE_TEST_HOOKS
    SimLoopOptions sim_opts{};
#endif
};

[[nodiscard]] int handle_resolve_tamper_cli(std::string_view node_path, std::string_view code);
[[nodiscard]] int handle_disable_conflict_cli(std::string_view module_id);
[[nodiscard]] int stop_daemon();
[[nodiscard]] CliDispatchResult dispatch_cli_command(int argc, char* argv[]);

} // namespace coreflow::daemon
