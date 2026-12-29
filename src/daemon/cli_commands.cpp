#include "coreflow/cli_commands.hpp"

#include "coreflow/baseline_store.hpp"
#include "coreflow/config.hpp"
#include "coreflow/daemon_process.hpp"
#include "coreflow/status_serializer.hpp"
#include "coreflow/telemetry_samplers.hpp"
#include "coreflow/unique_fd.hpp"
#include "coreflow/v5/hardware_probe.hpp"
#include "coreflow/v6/oem_collaboration_map.hpp"
#include "coreflow/v6/system_observation_learner.hpp"

#include <algorithm>
#include <cctype>
#include <cerrno>
#include <charconv>
#include <chrono>
#include <csignal>
#include <cstdlib>
#include <fcntl.h>
#include <filesystem>
#include <iostream>
#include <string>
#include <string_view>
#include <thread>
#include <unistd.h>
#include <utility>
#include <vector>

namespace coreflow::daemon {

namespace {

constexpr const char* kCliUsage =
    "Usage: coreflowd [--daemon|--status|--capabilities|--atlas|--episodes|--journal|--diag|--recover-only|--stop|--rollback-baseline|--learning-skip|--learning-restart|--set-config key=value ...|--resolve-tamper <node> <RESYNC|ENFORCE>|--disable-conflict <module_id>]\n";

} // namespace

int handle_disable_conflict_cli(std::string_view module_id) {
    if (!disable_conflicting_module(module_id)) {
        std::cerr << "Unable to disable conflicting module (invalid id or not found): " << module_id << "\n";
        return 1;
    }
    const pid_t pid = daemon_pid();
    bool signaled = false;
    if (pid > 0) {
        signaled = (::kill(pid, SIGHUP) == 0);
    }
    std::cout << "{\"ok\":true,\"moduleId\":" << json_str(module_id)
              << ",\"rebootRequired\":true,\"daemonSignaled\":" << (signaled ? "true" : "false") << "}\n" << std::flush;
    return 0;
}

int handle_resolve_tamper_cli(std::string_view node_path, std::string_view code) {
    if (node_path.empty() || node_path.size() > 512U) {
        std::cerr << "Invalid node path for --resolve-tamper.\n";
        return 2;
    }
    for (unsigned char c : node_path) {
        if (c < 0x20 || c >= 0x7F || c == '\t' || c == '\n' || c == '\r') {
            std::cerr << "Invalid character in node path.\n";
            return 2;
        }
    }
    std::string upper_code(code);
    std::transform(upper_code.begin(), upper_code.end(), upper_code.begin(),
                   [](unsigned char c) { return static_cast<char>(std::toupper(c)); });
    if (upper_code != "RESYNC" && upper_code != "ENFORCE") {
        std::cerr << "Unsupported tamper action code (expected RESYNC or ENFORCE): " << code << "\n";
        return 2;
    }
    if (!ensure_secure_state_dir()) {
        std::cerr << "Unable to prepare CFAE state directory.\n";
        return 1;
    }
    const char* env_dir = std::getenv("COREFLOW_STATE_DIR");
    const std::string state_dir = (env_dir && env_dir[0] != '\0') ? std::string(env_dir) : std::string(kStateDir);
    UniqueFd dir(::open(state_dir.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW));
    if (!dir.valid()) return 1;
    const std::string tmp = "tamper_cmd.req.tmp." + std::to_string(::getpid());
    UniqueFd fd(::openat(dir.get(), tmp.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600));
    if (!fd.valid()) return 1;
    const std::string payload = upper_code + "\t" + std::string(node_path) + "\n";
    size_t off = 0;
    while (off < payload.size()) {
        const ssize_t n = ::write(fd.get(), payload.data() + off, payload.size() - off);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) {
            (void)::unlinkat(dir.get(), tmp.c_str(), 0);
            return 1;
        }
        off += static_cast<size_t>(n);
    }
    (void)::fsync(fd.get());
    if (::renameat(dir.get(), tmp.c_str(), dir.get(), "tamper_cmd.req") != 0) {
        (void)::unlinkat(dir.get(), tmp.c_str(), 0);
        return 1;
    }
    const pid_t pid = daemon_pid();
    bool signaled = false;
    if (pid > 0) {
        signaled = (::kill(pid, SIGUSR1) == 0);
    }
    std::cout << "{\"ok\":true,\"action\":" << json_str(upper_code)
              << ",\"node\":" << json_str(node_path)
              << ",\"daemonSignaled\":" << (signaled ? "true" : "false") << "}\n" << std::flush;
    return 0;
}

int stop_daemon() {
    const pid_t pid = daemon_pid();
    if (pid > 0) {
        if (::kill(pid, SIGTERM) != 0 && errno != ESRCH) return 1;
        for (int i = 0; i < 80; ++i) {
            if (!process_is_coreflowd(pid)) break;
            std::this_thread::sleep_for(std::chrono::milliseconds(50));
        }
        if (process_is_coreflowd(pid)) return 1;
    }
    if (!BaselineStore::instance().recover_pending()) return 1;
    return journal_clear() ? 0 : 1;
}

#ifdef COREFLOW_ENABLE_TEST_HOOKS
bool sim_safe_tmp_path(std::string_view p) noexcept {
    if (p.size() < 6U || p.size() > 384U) return false;
    if (p.rfind("/tmp/", 0) != 0 && p.rfind("/dev/shm/", 0) != 0) return false;
    if (p.find("..") != std::string_view::npos ||
        p.find('\0') != std::string_view::npos ||
        p.find('\n') != std::string_view::npos ||
        p.find('\r') != std::string_view::npos) {
        return false;
    }
    return true;
}

bool parse_sim_loop_args(int argc, char* argv[], SimLoopOptions& out) {
    out = {};
    out.enabled = true;
    for (int i = 2; i < argc; ++i) {
        const std::string_view arg(argv[i]);
        auto next_val = [&](std::string& dst) -> bool {
            if (i + 1 >= argc) return false;
            dst = argv[++i];
            return true;
        };
        if (arg == "--sysfs-root") {
            if (!next_val(out.sysfs_root)) return false;
        } else if (arg == "--procfs-root") {
            if (!next_val(out.procfs_root)) return false;
        } else if (arg == "--state-dir") {
            if (!next_val(out.state_dir)) return false;
        } else if (arg == "--config") {
            if (!next_val(out.config_path)) return false;
        } else if (arg == "--start-ms") {
            std::string raw;
            if (!next_val(raw)) return false;
            uint64_t ms = 0U;
            const auto r = std::from_chars(raw.data(), raw.data() + raw.size(), ms);
            if (r.ec != std::errc{} || r.ptr != raw.data() + raw.size() || ms == 0U) return false;
            out.start_ms = ms;
        } else {
            return false;
        }
    }
    if (!sim_safe_tmp_path(out.sysfs_root) ||
        !sim_safe_tmp_path(out.procfs_root) ||
        !sim_safe_tmp_path(out.state_dir)) {
        return false;
    }
    if (!out.config_path.empty() && !sim_safe_tmp_path(out.config_path)) {
        return false;
    }
    return true;
}

bool prepare_sim_boot_id_file(const std::string& state_dir, std::string& out_boot_id_path) {
    if (!ensure_secure_state_dir(state_dir.c_str())) return false;
    out_boot_id_path = state_dir + "/boot_id";
    const std::string token = "cfsim-boot-" + std::to_string(::getpid()) + "\n";
    UniqueFd fd(::open(out_boot_id_path.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600));
    if (!fd.valid()) return false;
    return ::write(fd.get(), token.data(), token.size()) == static_cast<ssize_t>(token.size());
}
#endif

CliDispatchResult dispatch_cli_command(int argc, char* argv[]) {
    CliDispatchResult res{};

#ifdef COREFLOW_ENABLE_TEST_HOOKS
    if (argc >= 2 && std::string_view(argv[1]) == "--sim-loop") {
        if (!parse_sim_loop_args(argc, argv, res.sim_opts)) {
            std::cerr << "Usage: coreflowd_sim --sim-loop --sysfs-root /tmp/... --procfs-root /tmp/... --state-dir /tmp/... [--config /tmp/...] [--start-ms <ms>]\n";
            res.handled = true;
            res.exit_code = 2;
            return res;
        }
        std::string sim_boot_id_path;
        if (!prepare_sim_boot_id_file(res.sim_opts.state_dir, sim_boot_id_path)) {
            std::cerr << "[CF-Sim] Unable to initialize isolated state directory: " << res.sim_opts.state_dir << "\n";
            res.handled = true;
            res.exit_code = 1;
            return res;
        }
        (void)::setenv("COREFLOW_TEST_STATE_DIR", res.sim_opts.state_dir.c_str(), 1);
        (void)::setenv("COREFLOW_STATE_DIR", res.sim_opts.state_dir.c_str(), 1);
        (void)::setenv("COREFLOW_TEST_BOOT_ID_PATH", sim_boot_id_path.c_str(), 1);
        return res;
    }
#endif

    if (argc >= 2 && std::string_view(argv[1]) == "--resolve-tamper") {
        res.handled = true;
        if (argc != 4) {
            std::cerr << "Usage: coreflowd --resolve-tamper <node_path> <RESYNC|ENFORCE>\n";
            res.exit_code = 2;
            return res;
        }
        res.exit_code = handle_resolve_tamper_cli(argv[2], argv[3]);
        return res;
    }

    if (argc >= 2 && std::string_view(argv[1]) == "--disable-conflict") {
        res.handled = true;
        if (argc != 3) {
            std::cerr << "Usage: coreflowd --disable-conflict <module_id>\n";
            res.exit_code = 2;
            return res;
        }
        res.exit_code = handle_disable_conflict_cli(argv[2]);
        return res;
    }

    if (argc >= 2 && std::string_view(argv[1]) == "--set-config") {
        res.handled = true;
        if (argc < 3) {
            std::cerr << "Usage: coreflowd --set-config key=value [key=value ...]\n";
            res.exit_code = 2;
            return res;
        }
        std::vector<std::pair<std::string, std::string>> updates;
        for (int i = 2; i < argc; ++i) {
            const std::string_view arg(argv[i]);
            const size_t eq = arg.find('=');
            if (eq == std::string_view::npos || eq == 0U) {
                std::cerr << "Invalid key=value argument: " << arg << "\n";
                res.exit_code = 2;
                return res;
            }
            updates.emplace_back(
                DaemonConfig::trim(std::string(arg.substr(0, eq))),
                DaemonConfig::trim(std::string(arg.substr(eq + 1U))));
        }
        (void)ensure_secure_state_dir();
        const std::string conf_path = std::string(kStateDir) + "/coreflow.conf";
        if (!DaemonConfig::update_config_file(conf_path, updates)) {
            std::cerr << "Rejected or failed configuration update.\n";
            res.exit_code = 1;
            return res;
        }
        const pid_t pid = daemon_pid();
        if (pid > 0) (void)::kill(pid, SIGHUP);
        res.exit_code = 0;
        return res;
    }

    if (argc == 2) {
        const std::string_view cmd(argv[1]);
        if (cmd == "--status") {
            const pid_t live = daemon_pid();
            if (live > 0 && print_live_status_snapshot(live)) {
                res.handled = true;
                res.exit_code = 0;
                return res;
            }
            print_readonly_status();
            res.handled = true;
            res.exit_code = 0;
            return res;
        }
        if (cmd == "--capabilities") {
            print_capabilities();
            res.handled = true;
            res.exit_code = 0;
            return res;
        }
        if (cmd == "--atlas") {
            print_atlas();
            res.handled = true;
            res.exit_code = 0;
            return res;
        }
        if (cmd == "--episodes") {
            print_episodes();
            res.handled = true;
            res.exit_code = 0;
            return res;
        }
        if (cmd == "--journal") {
            print_journal();
            res.handled = true;
            res.exit_code = 0;
            return res;
        }
        if (cmd == "--diag") {
            print_diag();
            res.handled = true;
            res.exit_code = 0;
            return res;
        }
        if (cmd == "--recover-only") {
            res.handled = true;
            if (daemon_pid() > 0) {
                res.exit_code = 0;
                return res;
            }
            res.exit_code = BaselineStore::instance().recover_pending() ? 0 : 1;
            return res;
        }
        if (cmd == "--stop" || cmd == "--rollback-baseline") {
            res.handled = true;
            res.exit_code = stop_daemon();
            return res;
        }
        if (cmd == "--learning-skip") {
            res.handled = true;
            (void)ensure_secure_state_dir();
            v5::HardwareProbe probe_cli;
            const auto topo_cli = probe_cli.discover();
            const std::string rom_cli = v6::OemCollaborationMap::discover_rom_fingerprint("/proc");
            const bool ok = v6::SystemObservationLearner::write_skip_command(
                kStateDir, kVersion, topo_cli.kernel_version, rom_cli, epoch_now_ms());
            const pid_t pid = daemon_pid();
            if (pid > 0) (void)::kill(pid, SIGHUP);
            res.exit_code = ok ? 0 : 1;
            return res;
        }
        if (cmd == "--learning-restart") {
            res.handled = true;
            (void)ensure_secure_state_dir();
            std::error_code rec;
            std::filesystem::remove(std::string(kStateDir) + "/app_dna.map", rec);
            std::filesystem::remove(std::string(kStateDir) + "/silicon_edp.map", rec);
            std::filesystem::remove(std::string(kStateDir) + "/device_effectiveness.map", rec);
            std::filesystem::remove(std::string(kStateDir) + "/thermal_twin.map", rec);
            std::filesystem::remove(std::string(kStateDir) + "/app_dna.dat", rec);
            std::filesystem::remove(std::string(kStateDir) + "/silicon_edp.dat", rec);
            std::filesystem::remove(std::string(kStateDir) + "/causal_memory.dat", rec);
            v5::HardwareProbe probe_cli;
            const auto topo_cli = probe_cli.discover();
            const std::string rom_cli = v6::OemCollaborationMap::discover_rom_fingerprint("/proc");
            const bool ok = v6::SystemObservationLearner::write_restart_command(
                kStateDir, kVersion, topo_cli.kernel_version, rom_cli, epoch_now_ms());
            const pid_t pid = daemon_pid();
            if (pid > 0) (void)::kill(pid, SIGHUP);
            res.exit_code = ok ? 0 : 1;
            return res;
        }
        if (cmd == "--daemon" || cmd == "-d") {
            res.fork_daemon = true;
            return res;
        }
        std::cerr << kCliUsage;
        res.handled = true;
        res.exit_code = 2;
        return res;
    }

    if (argc != 1) {
        std::cerr << kCliUsage;
        res.handled = true;
        res.exit_code = 2;
        return res;
    }

    return res;
}

} // namespace coreflow::daemon
