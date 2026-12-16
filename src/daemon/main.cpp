/**
 * @file main.cpp
 * @brief CFAE System Framework / CoreFlow Engine v6.2.4 — Thin Daemon Entry Point.
 *
 * Responsibilities:
 *  - Process locale/umask hygiene & CLI command dispatch (cli_commands.cpp)
 *  - PID singleton locking, daemonization, cgroup escape & OOM protection (daemon_process.cpp)
 *  - Durable CFJ4 crash-recovery preflight (BaselineStore::recover_pending)
 *  - Delegating the unified autonomous control loop to ControlLoopOrchestrator (control_loop.cpp)
 * @license Apache-2.0
 */
#include "coreflow/baseline_store.hpp"
#include "coreflow/cli_commands.hpp"
#include "coreflow/control_loop.hpp"
#include "coreflow/daemon_process.hpp"
#include "coreflow/unique_fd.hpp"

#include <cerrno>
#include <clocale>
#include <cstdlib>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

using namespace coreflow;
using namespace coreflow::daemon;

int main(int argc, char* argv[]) {
    (void)::umask(0077);
    (void)::setenv("LC_ALL", "C", 1);
    (void)std::setlocale(LC_ALL, "C");

    const CliDispatchResult cli = dispatch_cli_command(argc, argv);
    if (cli.handled) return cli.exit_code;
    const bool fork_daemon = cli.fork_daemon;

    ControlLoopOptions loop_opts{};
#ifdef COREFLOW_ENABLE_TEST_HOOKS
    const SimLoopOptions& sim_opts = cli.sim_opts;
    loop_opts.sim_mode = sim_opts.enabled;
    if (loop_opts.sim_mode) {
        (void)::setenv("COREFLOW_TEST_SKIP_FSYNC", "1", 1);
        loop_opts.sysfs_root = sim_opts.sysfs_root;
        loop_opts.procfs_root = sim_opts.procfs_root;
        loop_opts.state_dir = sim_opts.state_dir;
        loop_opts.sim_config_path = sim_opts.config_path;
        loop_opts.start_ms = sim_opts.start_ms;
    } else {
        loop_opts.state_dir = kStateDir;
    }
#else
    loop_opts.sim_mode = false;
    loop_opts.state_dir = kStateDir;
#endif

    UniqueFd pid_lock;
    if (!loop_opts.sim_mode) {
        if (safety_halt_requested()) {
            emit_log(true, "[CoreFlow] Safety marker active; refusing runtime start.");
            return 2;
        }
        if (daemon_pid() > 0) return 0;
        if (!service_launcher_authorized()) {
            emit_log(true, "[CoreFlow] Launch rejected: service.sh must hold service.lock.");
            return 2;
        }

        if (fork_daemon) {
            if (!daemonize_process()) return 1;
        } else {
            (void)::setsid();
            for (int fd = 3; fd < 256; ++fd) (void)::close(fd);
        }

        escape_app_cgroups_and_protect_oom();
        install_signal_hardening();

        if (!write_pid(pid_lock)) {
            if (errno == EWOULDBLOCK || errno == EAGAIN) return 0;
            emit_log(true, "[CoreFlow] Unable to acquire PID singleton lock.");
            return 1;
        }
    }

    auto& baseline = BaselineStore::instance();
    if (!baseline.recover_pending()) {
        emit_log(true, "[CoreFlow] Durable CFJ4 journal recovery failed; refusing new mutations.");
        clear_pid(pid_lock);
        return 1;
    }

    ControlLoopOrchestrator orchestrator(std::move(loop_opts));
    const int rc = orchestrator.run();
    if (pid_lock.valid()) {
        clear_pid(pid_lock);
    }
    return rc;
}
