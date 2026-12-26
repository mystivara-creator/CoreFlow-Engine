/**
 * @file daemon_process.hpp
 * @brief CoreFlow daemon process lifecycle, signal hardening, atomic snapshot I/O, and IPC helpers.
 * @license Apache-2.0
 */
#pragma once

#include "coreflow/mutation_coordinator.hpp"
#include "coreflow/unique_fd.hpp"
#include "coreflow-engine/src/bridge.rs.h"

#include <cstddef>
#include <cstdint>
#include <string>
#include <string_view>
#include <sys/types.h>
#include <unordered_map>
#include <vector>

namespace coreflow::daemon {

inline constexpr char kStateDir[] = "/data/adb/coreflow";
inline constexpr char kRamStatusDir[] = "/dev/.coreflow";
inline constexpr char kPidPath[] = "/data/adb/coreflow/coreflowd.pid";
inline constexpr char kVersion[] = "6.2.4";
// Nominal chassis (battery/skin node) comfort target; closed-loop equilibrium adapts
// effective target between 38.0 C and 41.5 C when online RC ambient identification has confidence >= 45.
inline constexpr double kChassisTargetCelsius = 38.0;

void emit_log(bool is_error, const std::string& message);
void install_signal_hardening() noexcept;

[[nodiscard]] bool marker_exists(const char* path) noexcept;
[[nodiscard]] bool safety_halt_requested() noexcept;
[[nodiscard]] bool process_is_coreflowd(pid_t pid);
[[nodiscard]] pid_t daemon_pid();
[[nodiscard]] bool service_launcher_authorized();
[[nodiscard]] bool ensure_secure_state_dir(const char* dir = kStateDir);
[[nodiscard]] bool write_pid(UniqueFd& lock);
void clear_pid(const UniqueFd& lock) noexcept;

[[nodiscard]] bool journal_clear(const std::string& state_dir = kStateDir);
[[nodiscard]] size_t count_journal_entries(const std::string& state_dir = kStateDir);
[[nodiscard]] std::string resolve_live_status_dir(const std::string& state_dir) noexcept;
[[nodiscard]] bool write_status_snapshot(std::string_view payload, const std::string& state_dir = kStateDir) noexcept;

[[nodiscard]] bool save_preloader_state(const engine::AppPreloader& preloader,
                                        const std::unordered_map<uint64_t, std::string>& pkg_map,
                                        const std::string& state_dir = kStateDir) noexcept;
void load_preloader_state(engine::AppPreloader& preloader,
                          std::unordered_map<uint64_t, std::string>& pkg_map,
                          const std::string& state_dir = kStateDir) noexcept;

[[nodiscard]] bool read_status_snapshot_from_path(const char* path, pid_t expected_pid, std::string& out_payload);
[[nodiscard]] bool read_live_status_snapshot_str(pid_t expected_pid, std::string& out_payload);
[[nodiscard]] bool print_live_status_snapshot(pid_t expected_pid);

void escape_app_cgroups_and_protect_oom();
[[nodiscard]] bool daemonize_process() noexcept;

[[nodiscard]] std::vector<std::string> detect_active_conflicting_modules();
[[nodiscard]] bool disable_conflicting_module(std::string_view module_id);
[[nodiscard]] std::string read_conflicting_modules_json();
[[nodiscard]] std::string serialize_tamper_event_json(const TamperEvent& ev);
void dispatch_tamper_broadcast(const TamperEvent& ev) noexcept;

} // namespace coreflow::daemon
