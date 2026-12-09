/**
 * @file main.cpp
 * @brief CFAE System Framework / CoreFlow Engine v6.2.2 — Unified Zero-Profile Autonomous Daemon.
 *
 * Pillars:
 *  1. Sovereign Tamper Guard (0444 lease lock, Reclaim-First + 3x/5s circuit breaker, IPC broadcast)
 *  2. Coupled Multi-Domain Orchestration (Compute<->Memory Bus, Rendering<->Scheduler, Headroom<->Thermal)
 *  3. Zero-Wear On-Device Context Learning (CFDNA2 cost-to-gain RAM learning & significant-drift ScreenOff flush)
 *  4. Clean JSON status/config/diag/tamper contract for the Companion App & Telemetry Dialogue Engine.
 * @license Apache-2.0
 */
#include "coreflow/baseline_store.hpp"
#include "coreflow/config.hpp"
#include "coreflow/cooling_feedback.hpp"
#include "coreflow/frame_bridge.hpp"
#include "coreflow/hardware_longevity.hpp"
#include "coreflow/input_event_source.hpp"
#include "coreflow/mount_topology.hpp"
#include "coreflow/mutation_coordinator.hpp"
#include "coreflow/neural_predictor.hpp"
#include "coreflow/reactor.hpp"
#include "coreflow/thermal_monitor.hpp"
#include "coreflow/types.hpp"
#include "coreflow/unique_fd.hpp"
#include "coreflow/v5/context_engine.hpp"
#include "coreflow/v5/hardware_probe.hpp"
#include "coreflow/v5/storage_memory_actuator.hpp"
#include "coreflow/v5/thermal_envelope_actuator.hpp"
#include "coreflow/v5/thread_scheduler.hpp"
#include "coreflow/v6/app_dna_store.hpp"
#include "coreflow/v6/boot_calm_sanctuary.hpp"
#include "coreflow/v6/causal_verifier.hpp"
#include "coreflow/v6/chassis_temp_fuser.hpp"
#include "coreflow/v6/decision_journal.hpp"
#include "coreflow/v6/edp_knee_calibrator.hpp"
#include "coreflow/v6/frame_pacing_sensor.hpp"
#include "coreflow/v6/graphics_api_probe.hpp"
#include "coreflow/v6/oem_collaboration_map.hpp"
#include "coreflow/v6/schedstat_sensor.hpp"
#include "coreflow/v6/semantic_knob_engine.hpp"
#include "coreflow/v6/system_observation_learner.hpp"
#include "coreflow/v6/vmstat_thrashing_sensor.hpp"
#include "coreflow-engine/src/bridge.rs.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cerrno>
#include <charconv>
#include <chrono>
#include <clocale>
#include <cmath>
#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <iostream>
#include <sstream>
#include <string>
#include <string_view>
#include <sys/file.h>
#include <sys/signalfd.h>
#include <sys/stat.h>
#include <sys/timerfd.h>
#include <sys/vfs.h>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>
#include <unordered_map>
#include <vector>

#ifdef __ANDROID__
#include <android/log.h>
#endif

using namespace coreflow;
using namespace coreflow::v5;

namespace {

constexpr char kStateDir[] = "/data/adb/coreflow";
constexpr char kRamStatusDir[] = "/dev/.coreflow";
constexpr char kPidPath[] = "/data/adb/coreflow/coreflowd.pid";
constexpr char kVersion[] = "6.2.2";

void emit_log(bool is_error, const std::string& message) {
    if (is_error) std::cerr << message << "\n";
    else std::cout << message << "\n";
#ifdef __ANDROID__
    __android_log_write(
        is_error ? ANDROID_LOG_WARN : ANDROID_LOG_INFO,
        "CoreFlow",
        message.c_str());
#endif
}

// Async-signal-safe fatal handoff to Android debuggerd
constexpr int kFatalSignalSlots = 128;
struct sigaction old_sigaction[kFatalSignalSlots]{};
sigset_t fatal_unblock_sets[kFatalSignalSlots]{};
volatile sig_atomic_t old_sigaction_valid[kFatalSignalSlots]{};

void on_fatal_signal(int signum) {
    constexpr char msg[] = "[CoreFlow] Fatal signal; handing off to debuggerd; next boot will recover CFJ4 journal.\n";
    if (::write(STDERR_FILENO, msg, sizeof(msg) - 1U) < 0) {}
    if (signum > 0 && signum < kFatalSignalSlots && old_sigaction_valid[signum] != 0) {
        if (::sigaction(signum, &old_sigaction[signum], nullptr) == 0 &&
            ::sigprocmask(SIG_UNBLOCK, &fatal_unblock_sets[signum], nullptr) == 0) {
            (void)::raise(signum);
        }
    }
    ::_exit(128 + signum);
}

void install_signal_hardening() noexcept {
    struct sigaction ignore_sa{};
    ignore_sa.sa_handler = SIG_IGN;
    sigemptyset(&ignore_sa.sa_mask);
    (void)::sigaction(SIGPIPE, &ignore_sa, nullptr);

    struct sigaction fatal_sa{};
    fatal_sa.sa_handler = on_fatal_signal;
    sigemptyset(&fatal_sa.sa_mask);
    for (int sig : {SIGSEGV, SIGABRT, SIGBUS, SIGFPE, SIGILL, SIGTRAP, SIGSYS}) {
        if (sig <= 0 || sig >= kFatalSignalSlots) continue;
        sigset_t set{};
        if (::sigemptyset(&set) == 0 && ::sigaddset(&set, sig) == 0) {
            fatal_unblock_sets[sig] = set;
            if (::sigaction(sig, &fatal_sa, &old_sigaction[sig]) == 0) {
                old_sigaction_valid[sig] = 1;
            }
        }
    }
}

bool marker_exists(const char* path) noexcept {
    struct stat st{};
    return ::lstat(path, &st) == 0;
}

bool safety_halt_requested() noexcept {
    return marker_exists("/data/adb/coreflow/SAFE_MODE") ||
           marker_exists("/data/adb/coreflow/DISABLE") ||
           marker_exists("/data/adb/modules/cfae_framework/disable") ||
           marker_exists("/data/adb/modules/coreflow_engine/disable");
}

uint64_t steady_now_ms() noexcept {
    return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count());
}

uint64_t epoch_now_ms() noexcept {
    return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count());
}

double safe_num(double v, double fallback = 0.0) noexcept {
    return std::isfinite(v) ? v : fallback;
}

std::string json_str(std::string_view text) {
    std::string out = "\"";
    for (unsigned char c : text) {
        if (c == '\"' || c == '\\') { out.push_back('\\'); out.push_back(static_cast<char>(c)); }
        else if (c == '\n') out += "\\n";
        else if (c == '\r') out += "\\r";
        else if (c == '\t') out += "\\t";
        else if (c >= 32 && c < 127) out.push_back(static_cast<char>(c));
        else out.push_back('?');
    }
    out.push_back('\"');
    return out;
}

bool process_is_coreflowd(pid_t pid) {
    if (pid <= 0) return false;
    if (::kill(pid, 0) != 0 && errno != EPERM) return false;
    const std::string cmd_path = "/proc/" + std::to_string(pid) + "/cmdline";
    UniqueFd fd(::open(cmd_path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return false;
    char buf[256];
    ssize_t n = 0;
    do { n = ::read(fd.get(), buf, sizeof(buf)); } while (n < 0 && errno == EINTR);
    if (n <= 0) return false;
    const std::string_view raw(buf, static_cast<size_t>(n));
    const size_t nul = raw.find('\0');
    const std::string_view argv0 = nul == std::string_view::npos ? raw : raw.substr(0, nul);
    const size_t slash = argv0.find_last_of('/');
    const std::string_view base = slash == std::string_view::npos ? argv0 : argv0.substr(slash + 1);
    return base == "coreflowd";
}

pid_t daemon_pid() {
    UniqueFd fd(::open(kPidPath, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return 0;
    struct stat st{};
    if (::fstat(fd.get(), &st) != 0 || !S_ISREG(st.st_mode)) return 0;
    char buf[32];
    ssize_t n = 0;
    do { n = ::read(fd.get(), buf, sizeof(buf)); } while (n < 0 && errno == EINTR);
    if (n <= 0) return 0;
    const std::string trimmed = DaemonConfig::trim(std::string(buf, static_cast<size_t>(n)));
    long value = 0;
    const auto r = std::from_chars(trimmed.data(), trimmed.data() + trimmed.size(), value);
    if (r.ec != std::errc{} || r.ptr != trimmed.data() + trimmed.size() || value < 1 || value > 2147483647L) {
        return 0;
    }
    return process_is_coreflowd(static_cast<pid_t>(value)) ? static_cast<pid_t>(value) : 0;
}

bool service_launcher_authorized() {
    const pid_t parent = ::getppid();
    if (parent <= 1) return false;
    UniqueFd state_dir(::open(kStateDir, O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW));
    if (!state_dir.valid()) return false;
    UniqueFd service_lock(::openat(state_dir.get(), "service.lock", O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW));
    if (!service_lock.valid()) return false;
    UniqueFd owner_fd(::openat(service_lock.get(), "owner.pid", O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!owner_fd.valid()) return false;
    struct stat st{};
    if (::fstat(owner_fd.get(), &st) != 0 || !S_ISREG(st.st_mode)) return false;
    char buf[32];
    ssize_t n = 0;
    do { n = ::read(owner_fd.get(), buf, sizeof(buf)); } while (n < 0 && errno == EINTR);
    if (n <= 0) return false;
    const std::string trimmed = DaemonConfig::trim(std::string(buf, static_cast<size_t>(n)));
    long owner_pid = 0;
    const auto r = std::from_chars(trimmed.data(), trimmed.data() + trimmed.size(), owner_pid);
    return r.ec == std::errc{} && r.ptr == trimmed.data() + trimmed.size() &&
           owner_pid == static_cast<long>(parent) &&
           (::kill(parent, 0) == 0 || errno == EPERM);
}

bool ensure_secure_state_dir(const char* dir = kStateDir) {
    if (dir == nullptr || dir[0] == '\0') return false;
    if (::mkdir(dir, 0700) != 0 && errno != EEXIST) return false;
    struct stat st{};
    if (::lstat(dir, &st) != 0 || !S_ISDIR(st.st_mode)) return false;
    (void)::chmod(dir, 0700);
    return true;
}

bool write_pid(UniqueFd& lock) {
    if (!ensure_secure_state_dir()) return false;
    lock.reset(::open(kPidPath, O_RDWR | O_CREAT | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK, 0600));
    if (!lock.valid()) return false;
    struct stat st{};
    if (::fstat(lock.get(), &st) != 0 || !S_ISREG(st.st_mode)) return false;
    if (::flock(lock.get(), LOCK_EX | LOCK_NB) != 0) return false;
    (void)::fchmod(lock.get(), 0600);
    const auto pid = std::to_string(::getpid());
    if (::ftruncate(lock.get(), 0) != 0 || ::lseek(lock.get(), 0, SEEK_SET) < 0) return false;
    if (::write(lock.get(), pid.data(), pid.size()) != static_cast<ssize_t>(pid.size())) return false;
    return ::fsync(lock.get()) == 0;
}

void clear_pid(const UniqueFd& lock) noexcept {
    if (lock.valid() && ::ftruncate(lock.get(), 0) == 0) (void)::fsync(lock.get());
}

bool journal_clear(const std::string& state_dir = kStateDir) {
    const std::string jpath = state_dir + "/baseline.journal";
    UniqueFd fd(::open(jpath.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return errno == ENOENT;
    struct stat st{};
    if (::fstat(fd.get(), &st) != 0 || !S_ISREG(st.st_mode) || st.st_size < 0 || st.st_size > 65536) {
        return false;
    }
    char buf[4096];
    std::string raw;
    while (raw.size() <= 65536U) {
        const ssize_t n = ::read(fd.get(), buf, sizeof(buf));
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        raw.append(buf, static_cast<size_t>(n));
    }
    std::istringstream ss(raw);
    std::string header;
    if (!std::getline(ss, header) ||
        (header.rfind("CFJ1\t", 0) != 0 && header.rfind("CFJ2\t", 0) != 0 &&
         header.rfind("CFJ3\t", 0) != 0 && header.rfind("CFJ4\t", 0) != 0)) {
        return false;
    }
    std::string line;
    while (std::getline(ss, line)) {
        if (!DaemonConfig::trim(line).empty()) return false;
    }
    return true;
}

size_t count_journal_entries(const std::string& state_dir = kStateDir) {
    const std::string jpath = state_dir + "/baseline.journal";
    UniqueFd fd(::open(jpath.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return 0;
    struct stat st{};
    if (::fstat(fd.get(), &st) != 0 || !S_ISREG(st.st_mode) || st.st_size <= 0 || st.st_size > 65536) {
        return 0;
    }
    char buf[4096];
    std::string raw;
    while (raw.size() <= 65536U) {
        const ssize_t n = ::read(fd.get(), buf, sizeof(buf));
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        raw.append(buf, static_cast<size_t>(n));
    }
    std::istringstream ss(raw);
    std::string header;
    if (!std::getline(ss, header) || header.rfind("CFJ", 0) != 0) return 0;
    size_t count = 0;
    std::string line;
    while (std::getline(ss, line)) {
        if (!DaemonConfig::trim(line).empty()) ++count;
    }
    return count;
}

std::string resolve_live_status_dir(const std::string& state_dir) noexcept {
    if (state_dir != kStateDir) return state_dir;
    struct statfs sfs{};
    constexpr unsigned long kTmpfsMagic = 0x01021994UL;
    if (::statfs("/dev", &sfs) != 0 ||
        static_cast<unsigned long>(sfs.f_type) != kTmpfsMagic) {
        return state_dir;
    }
    if (!ensure_secure_state_dir(kRamStatusDir)) {
        return state_dir;
    }
    return kRamStatusDir;
}

bool write_status_snapshot(std::string_view payload, const std::string& state_dir = kStateDir) noexcept {
    if (payload.empty() || payload.size() > 512U * 1024U || !ensure_secure_state_dir(state_dir.c_str())) {
        return false;
    }
    UniqueFd dir(::open(state_dir.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW));
    if (!dir.valid()) return false;
    static std::atomic<uint64_t> nonce{0};
    const uint64_t seq = nonce.fetch_add(1U, std::memory_order_relaxed) + 1U;
    const std::string tmp = "status.json.tmp." + std::to_string(::getpid()) + "." + std::to_string(seq);
    UniqueFd fd(::openat(dir.get(), tmp.c_str(), O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600));
    if (!fd.valid()) return false;
    size_t off = 0;
    while (off < payload.size()) {
        const ssize_t n = ::write(fd.get(), payload.data() + off, payload.size() - off);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) { (void)::unlinkat(dir.get(), tmp.c_str(), 0); return false; }
        off += static_cast<size_t>(n);
    }
    if (::renameat(dir.get(), tmp.c_str(), dir.get(), "status.json") != 0) {
        (void)::unlinkat(dir.get(), tmp.c_str(), 0);
        return false;
    }
    return true;
}

bool save_preloader_state(const engine::AppPreloader& preloader,
                          const std::unordered_map<uint64_t, std::string>& pkg_map,
                          const std::string& state_dir = kStateDir) noexcept {
    if (!ensure_secure_state_dir(state_dir.c_str())) return false;
    const rust::String exported = preloader.export_state();
    std::ostringstream out;
    out << std::string_view(exported.data(), exported.size());
    for (const auto& [hash, pkg] : pkg_map) {
        if (hash == 0ULL || pkg.empty() || pkg.find('\n') != std::string::npos || pkg.find('\t') != std::string::npos) {
            continue;
        }
        out << "P\t" << hash << '\t' << pkg << '\n';
    }
    const std::string payload = out.str();
    if (payload.empty() || payload.size() > 64U * 1024U) return false;

    UniqueFd dir(::open(state_dir.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW));
    if (!dir.valid()) return false;
    const std::string tmp = "preloader.state.tmp." + std::to_string(::getpid());
    UniqueFd fd(::openat(dir.get(), tmp.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600));
    if (!fd.valid()) return false;
    size_t off = 0;
    while (off < payload.size()) {
        const ssize_t n = ::write(fd.get(), payload.data() + off, payload.size() - off);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) { (void)::unlinkat(dir.get(), tmp.c_str(), 0); return false; }
        off += static_cast<size_t>(n);
    }
    (void)::fsync(fd.get());
    if (::renameat(dir.get(), tmp.c_str(), dir.get(), "preloader.state") != 0) {
        (void)::unlinkat(dir.get(), tmp.c_str(), 0);
        return false;
    }
    return true;
}

void load_preloader_state(engine::AppPreloader& preloader,
                          std::unordered_map<uint64_t, std::string>& pkg_map,
                          const std::string& state_dir = kStateDir) noexcept {
    const std::string path = state_dir + "/preloader.state";
    UniqueFd fd(::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return;
    struct stat st{};
    if (::fstat(fd.get(), &st) != 0 || !S_ISREG(st.st_mode) || st.st_size <= 0 || st.st_size > 65536) {
        return;
    }
    std::string raw(static_cast<size_t>(st.st_size), '\0');
    size_t off = 0;
    while (off < raw.size()) {
        const ssize_t n = ::read(fd.get(), raw.data() + off, raw.size() - off);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        off += static_cast<size_t>(n);
    }
    raw.resize(off);
    std::istringstream ss(raw);
    std::ostringstream rust_payload;
    std::string line;
    while (std::getline(ss, line)) {
        if (line.rfind("P\t", 0) == 0) {
            const size_t tab2 = line.find('\t', 2U);
            if (tab2 != std::string::npos && tab2 > 2U && tab2 + 1U < line.size()) {
                uint64_t h = 0ULL;
                const auto r = std::from_chars(line.data() + 2U, line.data() + tab2, h);
                if (r.ec == std::errc{} && r.ptr == line.data() + tab2 && h != 0ULL && pkg_map.size() < 64U) {
                    pkg_map[h] = line.substr(tab2 + 1U);
                }
            }
        } else {
            rust_payload << line << '\n';
        }
    }
    const std::string payload = rust_payload.str();
    if (!payload.empty()) {
        (void)preloader.import_state(rust::Str(payload.data(), payload.size()));
    }
}

bool read_status_snapshot_from_path(const char* path, pid_t expected_pid, std::string& out_payload) {
    UniqueFd fd(::open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return false;
    struct stat st{};
    if (::fstat(fd.get(), &st) != 0 || !S_ISREG(st.st_mode) || st.st_size <= 0 || st.st_size > 512 * 1024) {
        return false;
    }
    std::string payload(static_cast<size_t>(st.st_size), '\0');
    size_t off = 0;
    while (off < payload.size()) {
        const ssize_t n = ::read(fd.get(), payload.data() + off, payload.size() - off);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return false;
        off += static_cast<size_t>(n);
    }
    const std::string pid_field = "\"pid\":" + std::to_string(expected_pid) + ",";
    if (payload.find("\"running\":true") == std::string::npos ||
        payload.find(pid_field) == std::string::npos ||
        payload.front() != '{' || payload.back() != '}') {
        return false;
    }
    out_payload = std::move(payload);
    return true;
}

bool read_live_status_snapshot_str(pid_t expected_pid, std::string& out_payload) {
    if (expected_pid <= 0) return false;
    if (read_status_snapshot_from_path("/dev/.coreflow/status.json", expected_pid, out_payload)) {
        return true;
    }
    return read_status_snapshot_from_path("/data/adb/coreflow/status.json", expected_pid, out_payload);
}

bool print_live_status_snapshot(pid_t expected_pid) {
    std::string payload;
    if (!read_live_status_snapshot_str(expected_pid, payload)) return false;
    std::cout << payload << "\n" << std::flush;
    return true;
}

void escape_app_cgroups_and_protect_oom() {
    const std::string pid_line = std::to_string(::getpid()) + "\n";
    MountTopologyResolver topology{};
    for (const auto& mount : topology.discover_cgroup_mounts()) {
        for (const char* file : {"/cgroup.procs", "/tasks"}) {
            const std::string path = mount.mount_point + file;
            UniqueFd fd(::open(path.c_str(), O_WRONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
            if (fd.valid()) {
                if (::write(fd.get(), pid_line.data(), pid_line.size()) > 0) {}
                break;
            }
        }
    }
    UniqueFd oom(::open("/proc/self/oom_score_adj", O_WRONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (oom.valid()) {
        constexpr char val[] = "-900\n";
        if (::write(oom.get(), val, sizeof(val) - 1U) > 0) {}
    }
}

bool daemonize_process() noexcept {
    const pid_t first = ::fork();
    if (first < 0) return false;
    if (first > 0) ::_exit(0);
    if (::setsid() < 0) return false;
    const pid_t second = ::fork();
    if (second < 0) return false;
    if (second > 0) ::_exit(0);
    (void)::umask(0077);
    if (::chdir("/") != 0) {}
    for (int fd = 3; fd < 256; ++fd) (void)::close(fd);
    const int null_fd = ::open("/dev/null", O_RDONLY | O_CLOEXEC);
    if (null_fd >= 0) {
        (void)::dup2(null_fd, STDIN_FILENO);
        if (null_fd > STDERR_FILENO) (void)::close(null_fd);
    }
    (void)ensure_secure_state_dir();
    const std::string logs_dir = std::string(kStateDir) + "/logs";
    (void)::mkdir(logs_dir.c_str(), 0700);
    (void)::chmod(logs_dir.c_str(), 0700);
    const std::string log_path = logs_dir + "/coreflowd.log";
    const int log_fd = ::open(log_path.c_str(), O_WRONLY | O_CREAT | O_APPEND | O_CLOEXEC | O_NOFOLLOW, 0600);
    if (log_fd >= 0) {
        (void)::dup2(log_fd, STDOUT_FILENO);
        (void)::dup2(log_fd, STDERR_FILENO);
        if (log_fd > STDERR_FILENO) (void)::close(log_fd);
    }
    return true;
}

class CpuUtilSampler {
public:
    explicit CpuUtilSampler(std::string procfs_root = "/proc") noexcept
        : stat_path_(procfs_root.empty() ? std::string("/proc/stat") : (std::move(procfs_root) + "/stat")) {}

    double sample() noexcept {
        UniqueFd fd(::open(stat_path_.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
        if (!fd.valid()) return last_pct_;
        char buf[512];
        const ssize_t n = ::read(fd.get(), buf, sizeof(buf));
        if (n <= 0) return last_pct_;
        std::istringstream ss(std::string(buf, static_cast<size_t>(n)));
        std::string label;
        uint64_t u = 0, ni = 0, s = 0, id = 0, iw = 0, irq = 0, sirq = 0, st = 0;
        if (!(ss >> label >> u >> ni >> s >> id >> iw >> irq >> sirq >> st) || label != "cpu") {
            return last_pct_;
        }
        const uint64_t total = u + ni + s + id + iw + irq + sirq + st;
        const uint64_t idle = id + iw;
        if (prev_total_ > 0U && total > prev_total_ && idle >= prev_idle_) {
            const double ratio = 1.0 - static_cast<double>(idle - prev_idle_) /
                                       static_cast<double>(total - prev_total_);
            last_pct_ = std::clamp(ratio * 100.0, 0.0, 100.0);
        }
        prev_total_ = total;
        prev_idle_ = idle;
        return last_pct_;
    }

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

    explicit RenderLoadSampler(std::string procfs_root = "/proc") noexcept
        : procfs_root_(procfs_root.empty() ? std::string("/proc") : std::move(procfs_root)) {
        const long hz = ::sysconf(_SC_CLK_TCK);
        clk_tck_ = (hz > 0) ? static_cast<double>(hz) : 100.0;
    }

    double sample(int32_t pid, const std::vector<int32_t>& tids, double elapsed_sec) noexcept {
        if (pid <= 0 || tids.empty() || elapsed_sec <= 0.05) {
            last_pid_ = 0;
            prev_slots_ = {};
            last_pressure_ = 0.0;
            return 0.0;
        }
        if (pid != last_pid_) {
            last_pid_ = pid;
            prev_slots_ = {};
        }
        double peak_ratio = 0.0;
        const size_t limit = std::min<size_t>(tids.size(), kMaxSlots);
        std::array<Slot, kMaxSlots> next_slots{};
        size_t next_count = 0U;
        for (size_t i = 0; i < limit; ++i) {
            const int32_t tid = tids[i];
            if (tid <= 0) continue;
            uint64_t total_ticks = 0U;
            if (!read_tid_cpu_ticks(pid, tid, total_ticks)) continue;
            next_slots[next_count++] = Slot{tid, total_ticks, true};
            for (const auto& prev : prev_slots_) {
                if (prev.valid && prev.tid == tid && total_ticks >= prev.ticks) {
                    const double delta_sec = static_cast<double>(total_ticks - prev.ticks) / clk_tck_;
                    peak_ratio = std::max(peak_ratio, std::clamp(delta_sec / elapsed_sec, 0.0, 1.0));
                    break;
                }
            }
        }
        prev_slots_ = next_slots;
        // Smooth EMA to avoid single-tick spikes
        last_pressure_ = std::clamp(0.55 * last_pressure_ + 0.45 * peak_ratio, 0.0, 1.0);
        return last_pressure_;
    }

private:
    struct Slot {
        int32_t tid{0};
        uint64_t ticks{0};
        bool valid{false};
    };

    bool read_tid_cpu_ticks(int32_t pid, int32_t tid, uint64_t& out_ticks) const noexcept {
        char path[256];
        const int plen = std::snprintf(
            path, sizeof(path), "%s/%d/task/%d/stat", procfs_root_.c_str(), pid, tid);
        if (plen <= 0 || static_cast<size_t>(plen) >= sizeof(path)) return false;
        UniqueFd fd(::open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
        if (!fd.valid()) return false;
        char buf[512];
        const ssize_t n = ::read(fd.get(), buf, sizeof(buf) - 1U);
        if (n <= 0) return false;
        buf[n] = '\0';
        const std::string_view raw(buf, static_cast<size_t>(n));
        // Skip past "(comm)" because comm can contain spaces or parentheses
        const size_t rparen = raw.rfind(')');
        if (rparen == std::string_view::npos || rparen + 2U >= raw.size()) return false;
        std::string_view rest = raw.substr(rparen + 2U);
        size_t pos = 0U;
        uint64_t utime = 0U, stime = 0U;
        // Field 3 is state (index 0 after ')'); field 14 is utime (index 11), field 15 is stime (index 12)
        for (int idx = 0; idx <= 12; ++idx) {
            while (pos < rest.size() && (rest[pos] == ' ' || rest[pos] == '\t')) ++pos;
            if (pos >= rest.size()) return false;
            size_t end = pos;
            while (end < rest.size() && rest[end] != ' ' && rest[end] != '\t' && rest[end] != '\n') ++end;
            const std::string_view tok = rest.substr(pos, end - pos);
            if (idx == 11) {
                const auto r = std::from_chars(tok.data(), tok.data() + tok.size(), utime);
                if (r.ec != std::errc{} || r.ptr != tok.data() + tok.size()) return false;
            } else if (idx == 12) {
                const auto r = std::from_chars(tok.data(), tok.data() + tok.size(), stime);
                if (r.ec != std::errc{} || r.ptr != tok.data() + tok.size()) return false;
            }
            pos = end;
        }
        out_ticks = utime + stime;
        return true;
    }

    std::string procfs_root_{"/proc"};
    double clk_tck_{100.0};
    int32_t last_pid_{0};
    std::array<Slot, kMaxSlots> prev_slots_{};
    double last_pressure_{0.0};
};

struct SessionMetrics {
    uint64_t started_steady_ms{0};
    uint64_t uptime_sec{0};
    uint64_t launch_bursts{0};
    uint64_t thermal_guard_events{0};
    uint64_t temp_samples{0};
    double temp_sum_celsius{0.0};
    double peak_soc_temp_celsius{-1.0};
    uint64_t scale_samples{0};
    double scale_sum{0.0};
    bool prev_thermal_guard{false};
};

struct HistoryPoint {
    uint64_t ts_ms{0};
    double soc_temp{-1.0};
    double thermal_pressure{0.0};
    double cpu_util_pct{0.0};
    double capacity_scale{1.0};
    std::string mode{"EFFICIENCY"};
};

struct ThermalZoneSnapshot {
    std::string id;
    std::string type;
    std::string category;
    double celsius{-1.0};
};

struct RuntimeStatusData {
    bool running{false};
    pid_t pid{0};
    DaemonConfig config{};
    HardwareTopology topo{};
    ContextDecision ctx{};
    bool thermal_guard{false};
    bool thermal_emergency{false};
    double soc_temp{-1.0};
    double battery_temp{-1.0};
    double thermal_pressure{0.0};
    std::string thermal_source{"unavailable"};
    double cpu_util_pct{0.0};
    double render_pressure{0.0};
    double thermal_velocity_cpm{0.0};
    // Online RC chassis model (rust/src/thermal_model.rs) driving closed-loop P_budget when confidence >= 45.
    engine::ThermalModelResult thermal_model{};
    bool thermal_model_closed_loop{false};
    bool thermal_chassis_fused{false};
    bool thermal_battery_coarse_1c{false};
    double effective_chassis_target_c{38.0};
    double power_budget_mw{-1.0};
    std::optional<double> gpu_busy_pct{};
    std::optional<double> cpu_psi{};
    std::optional<double> mem_psi{};
    std::optional<double> io_psi{};
    double capacity_scale{1.0};
    double ai_predicted_10s{0.0};
    double ai_confidence{0.0};
    ThreadSchedulerStats thread_stats{};
    StorageMemoryStats storage_stats{};
    ThermalEnvelopeStats envelope_stats{};
    v6::SemanticKnobStats semantic_stats{};
    std::vector<std::string> semantic_knob_leaves{};
    std::vector<std::string> contended_paths{};
    std::vector<std::string> oem_yielded_paths{};
    BatteryPowerTelemetry battery{};
    MemorySnapshot memory{};
    std::vector<uint64_t> cluster_cur_khz{};
    std::vector<ThermalZoneSnapshot> thermal_zones{};
    std::vector<v6::DecisionEpisode> episodes{};
    SessionMetrics session{};
    size_t baseline_nodes{0};
    bool recovery_pending{false};
    std::string last_predicted_pkg{};
    bool frame_pacing_available{false};
    bool frame_pacing_verified{false};
    std::string frame_pacing_source{"unavailable"};
    double measured_fps{0.0};
    double jank_ratio{-1.0};
    // Phase 3: Per-frame p99 deadline telemetry (strictly fail-closed on unproven/non-LTPO)
    double frame_budget_ms{16.6667};
    double p99_frame_time_ms{0.0};
    double p99_deadline_util{-1.0};
    bool p99_available{false};
    // Universal zero-eBPF schedstat starvation & /proc/vmstat thrashing telemetry
    bool schedstat_supported{false};
    double runqueue_delay_ms{0.0};
    double starvation_pressure{-1.0};
    bool vmstat_supported{false};
    double refault_file_per_sec{0.0};
    double direct_reclaim_per_sec{0.0};
    double pswpin_per_sec{0.0};
    double thrashing_pressure{0.0};
    bool direct_reclaim_storm{false};
    size_t app_dna_learned{0};
    double active_app_bias{1.0};
    double active_app_efficiency_weight{1.0};
    uint64_t app_dna_flush_count{0};
    bool charging_damped{false};
    bool boot_settle_active{false};
    double boot_settle_duration_sec{0.0};
    std::string boot_settle_exit_reason{"warm_daemon_restart"};
    double boot_ramp_progress{1.0};
    // Pillar 1: Sovereign Tamper Guard
    size_t locked_nodes{0};
    size_t quarantined_nodes{0};
    uint64_t total_tamper_events{0};
    std::vector<TamperEvent> tamper_events{};
    std::string conflicting_modules_json{"[]"};
    // Pillar 2: Coupled Multi-Domain Orchestration
    uint8_t symbiotic_regime{0};
    double memory_bus_scale{1.0};
    double scheduler_responsiveness_scale{1.0};
    double thermal_stepdown_lead{0.0};
    uint8_t coupling_mask{0};
    // Hybrid CFW2 + ONNX Neural Engine telemetry
    double ai_jank_risk{0.0};
    std::string ai_workload_class{"balanced"};
    std::string ai_backend{"embedded-rls-mlp"};
    // Unified Zero-Profile Autonomous Engine telemetry
    bool low_battery_eco{false};
    std::string autonomous_regime{"idle_cool"};
    // Online Causal Verification (`device_effectiveness.map`, CFEM1)
    std::array<v6::CausalDomainSnapshot, v6::CausalVerifier::kDomainCount> causal_domains{};
    uint32_t causal_effective_count{0};
    uint32_t causal_bypassed_count{0};
    uint64_t causal_flush_count{0};
    // Graphics API & Renderer Pipeline Telemetry (Vulkan / ANGLE / SkiaVK / Custom Driver)
    v6::GraphicsApiSnapshot graphics{};
    // Autonomous Daemon Intelligence & Self-Management Telemetry
    double awake_cadence_hz{1.0};
    uint64_t suppressed_false_janks{0};
    std::string preloader_bucket{"day"};
    uint64_t preloader_dwell_filtered{0};
    std::string sensor_health{"healthy"};
    // Phase 3: Online Silicon EDP Knee Discovery (`silicon_edp.map`, CFEDP2)
    v6::EdpSnapshot silicon_edp{};
    // Multi-Day System Observation & Continuous Self-Evaluation (`system_learning.cfsl`, CFSL1)
    v6::SystemLearningSnapshot system_learning{};
    std::vector<v6::AppDnaEntry> app_dna_entries{};
    std::vector<HistoryPoint> history{};
};

bool compute_low_battery_eco(const BatteryPowerTelemetry& b) noexcept {
    return !b.charging && b.battery_capacity_pct > 0 && b.battery_capacity_pct <= 20;
}

// Nominal chassis (battery/skin node) comfort target; closed-loop equilibrium adapts
// effective target between 38.0 C and 41.5 C when online RC ambient identification has confidence >= 45.
constexpr double kChassisTargetCelsius = 38.0;

std::string compute_autonomous_regime(const RuntimeStatusData& s) {
    if (s.config.inspection_mode) return "paused_oem";
    if (s.thermal_emergency) return "thermal_emergency";
    if (s.thermal_guard) return "thermal_guard";
    if (s.boot_settle_active) return "boot_settle";
    if (s.system_learning.active) return "system_learning";
    if (s.ctx.mode == ContextMode::Excluded) return "excluded_oem";
    if (s.ctx.mode == ContextMode::ScreenOff) return "screen_off";
    if (s.ctx.mode == ContextMode::Gaming) return "gaming_3d";
    if (s.ctx.mode == ContextMode::LaunchBurst) return "launch_burst";
    if (s.low_battery_eco) return "low_battery_eco";
    if ((std::isfinite(s.battery_temp) && s.battery_temp >= 38.5) ||
        s.capacity_scale < 0.88) {
        return "thermal_pacing";
    }
    if (s.ctx.mode == ContextMode::Interactive) return "interactive_scroll";
    return "idle_cool";
}

std::string serialize_app_dna_entries(const std::vector<v6::AppDnaEntry>& entries) {
    std::ostringstream out;
    out << '[';
    const size_t limit = std::min<size_t>(entries.size(), 48U);
    for (size_t i = 0; i < limit; ++i) {
        if (i != 0U) out << ',';
        const auto& e = entries[i];
        out << "{\"pkg\":" << json_str(e.package_name)
            << ",\"uclampBias\":" << safe_num(e.uclamp_bias, 1.0)
            << ",\"efficiencyWeight\":" << safe_num(e.efficiency_weight, 1.0)
            << ",\"samples\":" << e.sample_count
            << ",\"launches\":" << e.launch_count << '}';
    }
    out << ']';
    return out.str();
}

std::string serialize_string_array(const std::vector<std::string>& items) {
    std::ostringstream out;
    out << '[';
    for (size_t i = 0; i < items.size(); ++i) {
        if (i != 0U) out << ',';
        out << json_str(items[i]);
    }
    out << ']';
    return out.str();
}

std::string serialize_tamper_event_json(const TamperEvent& ev) {
    std::ostringstream out;
    out << "{\"id\":" << ev.ts_ms
        << ",\"tsMs\":" << ev.ts_ms
        << ",\"nodePath\":" << json_str(ev.node_path)
        << ",\"domain\":" << json_str(CentralMutationCoordinator::domain_name(ev.domain))
        << ",\"expectedValue\":" << json_str(ev.expected_value)
        << ",\"observedValue\":" << json_str(ev.observed_value)
        << ",\"reason\":" << json_str(ev.reason)
        << ",\"reclaimed\":" << (ev.reclaimed ? "true" : "false")
        << ",\"circuitBreakerOpen\":" << (ev.circuit_open ? "true" : "false")
        << ",\"attemptsInWindow\":" << ev.attempts_in_window << '}';
    return out.str();
}

std::string serialize_tamper_events_array(const std::vector<TamperEvent>& events) {
    std::ostringstream out;
    out << '[';
    for (size_t i = 0; i < events.size(); ++i) {
        if (i != 0U) out << ',';
        out << serialize_tamper_event_json(events[i]);
    }
    out << ']';
    return out.str();
}

std::string read_conflicting_modules_json() {
    const char* env_dir = std::getenv("COREFLOW_STATE_DIR");
    const std::string state_dir = (env_dir && env_dir[0] != '\0') ? std::string(env_dir) : std::string(kStateDir);
    const std::string path = state_dir + "/detected_conflicts.json";
    UniqueFd fd(::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return "[]";
    struct stat st{};
    if (::fstat(fd.get(), &st) != 0 || !S_ISREG(st.st_mode) || st.st_size <= 0 || st.st_size > 16384) {
        return "[]";
    }
    std::string raw(static_cast<size_t>(st.st_size), '\0');
    size_t off = 0;
    while (off < raw.size()) {
        const ssize_t n = ::read(fd.get(), raw.data() + off, raw.size() - off);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        off += static_cast<size_t>(n);
    }
    raw.resize(off);
    const size_t key = raw.find("\"modules\":[");
    if (key == std::string::npos) return "[]";
    const size_t start = raw.find('[', key);
    const size_t end = raw.find(']', start);
    if (start == std::string::npos || end == std::string::npos || end < start) return "[]";
    return raw.substr(start, end - start + 1U);
}

void dispatch_tamper_broadcast(const TamperEvent& ev) noexcept {
    // Only dispatch IPC broadcast on Android environments with /system/bin/am present.
    if (::access("/system/bin/am", X_OK) != 0) return;
    const std::string payload = serialize_tamper_event_json(ev);
    constexpr const char* kPackages[] = {"io.coreflow.companion", "io.coreflow.companion.debug"};
    for (const char* pkg : kPackages) {
        const pid_t child = ::fork();
        if (child < 0) continue;
        if (child == 0) {
            // Double-fork so coreflowd never blocks or leaks zombie processes.
            const pid_t grand = ::fork();
            if (grand == 0) {
                const int devnull = ::open("/dev/null", O_RDWR | O_CLOEXEC);
                if (devnull >= 0) {
                    (void)::dup2(devnull, STDIN_FILENO);
                    (void)::dup2(devnull, STDOUT_FILENO);
                    (void)::dup2(devnull, STDERR_FILENO);
                    if (devnull > STDERR_FILENO) (void)::close(devnull);
                }
                ::execl("/system/bin/am", "am", "broadcast",
                        "-a", "io.coreflow.ACTION_NODE_TAMPER",
                        "-p", pkg,
                        "--es", "payload", payload.c_str(),
                        static_cast<char*>(nullptr));
                ::_exit(127);
            }
            ::_exit(0);
        }
        int status = 0;
        (void)::waitpid(child, &status, 0);
    }
}

const char* thermal_category_name(int cat) noexcept {
    switch (cat) {
        case 1: return "compute";
        case 2: return "battery";
        case 3: return "skin";
        case 4: return "board";
        default: return "sensor";
    }
}

std::vector<ThermalZoneSnapshot> collect_thermal_zones(const coreflow::ThermalBundle& tb) {
    std::vector<ThermalZoneSnapshot> out;
    for (const auto& s : tb.assessment.readings) {
        if (!s.valid || !std::isfinite(s.celsius) || s.celsius <= 0.0f || s.celsius > 125.0f) continue;
        ThermalZoneSnapshot z{};
        z.id = s.id;
        z.type = s.type;
        z.category = thermal_category_name(s.category);
        z.celsius = static_cast<double>(s.celsius);
        out.push_back(std::move(z));
        if (out.size() >= 10U) break;
    }
    return out;
}

std::string serialize_episodes_array(const std::vector<v6::DecisionEpisode>& episodes) {
    std::ostringstream out;
    out << '[';
    for (size_t i = 0; i < episodes.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& ep = episodes[i];
        out << "{\"id\":" << ep.id
            << ",\"tsMs\":" << ep.ts_ms
            << ",\"domain\":" << json_str(ep.domain)
            << ",\"trigger\":" << json_str(ep.trigger)
            << ",\"action\":" << json_str(ep.action)
            << ",\"outcome\":" << json_str(ep.outcome)
            << ",\"socTempC\":" << (std::isfinite(ep.soc_temp_c) && ep.soc_temp_c >= 0.0 ? std::to_string(safe_num(ep.soc_temp_c)) : "null")
            << ",\"renderPressure\":" << safe_num(ep.render_pressure)
            << ",\"capacityScale\":" << safe_num(ep.capacity_scale, 1.0) << '}';
    }
    out << ']';
    return out.str();
}

std::string serialize_umbrella_json(const v5::UmbrellaKernelInfo& u) {
    std::ostringstream out;
    out << "{\"detected\":" << (u.detected ? "true" : "false")
        << ",\"source\":" << json_str(u.source)
        << ",\"schemaVersion\":" << u.schema_version
        << ",\"provider\":" << json_str(u.kernel_provider)
        << ",\"kmiSafe\":" << (u.kmi_safe ? "true" : "false")
        << ",\"capabilities\":{"
        << "\"uclampTask\":" << (u.uclamp_task ? "true" : "false")
        << ",\"uclampTaskGroup\":" << (u.uclamp_task_group ? "true" : "false")
        << ",\"schedstats\":" << (u.schedstats ? "true" : "false")
        << ",\"psi\":" << (u.psi ? "true" : "false")
        << ",\"lruGen\":" << (u.lru_gen ? "true" : "false")
        << ",\"tcpBbr\":" << (u.tcp_bbr ? "true" : "false")
        << ",\"ufsHcd\":" << (u.ufs_hcd ? "true" : "false")
        << ",\"zramWriteback\":" << (u.zram_writeback ? "true" : "false")
        << ",\"bypassChargingGki\":" << (u.bypass_charging_gki ? "true" : "false")
        << ",\"frameP99NativeGki\":" << (u.frame_p99_native_gki ? "true" : "false")
        << ",\"memoryBusDevfreqGki\":" << (u.memory_bus_devfreq_gki ? "true" : "false")
        << "}}";
    return out.str();
}

std::string build_status_json(const RuntimeStatusData& s) {
    const auto gaming_list = DaemonConfig::parse_package_list(s.config.gaming_apps);
    const auto smoothness_list = DaemonConfig::parse_package_list(s.config.smoothness_apps);
    const auto battery_list = DaemonConfig::parse_package_list(s.config.battery_apps);
    const auto excluded_list = DaemonConfig::parse_package_list(s.config.excluded_apps);
    const double avg_temp = s.session.temp_samples > 0U
        ? (s.session.temp_sum_celsius / static_cast<double>(s.session.temp_samples))
        : -1.0;
    const double avg_scale = s.session.scale_samples > 0U
        ? (s.session.scale_sum / static_cast<double>(s.session.scale_samples))
        : s.capacity_scale;

    const auto serialize_system_learning = [](const v6::SystemLearningSnapshot& sl) -> std::string {
        std::ostringstream o;
        o << "{\"active\":" << (sl.active ? "true" : "false")
          << ",\"phase\":" << json_str(sl.phase)
          << ",\"trigger\":" << json_str(sl.trigger)
          << ",\"previousVersion\":" << json_str(sl.previous_version)
          << ",\"currentVersion\":" << json_str(sl.current_version.empty() ? std::string(kVersion) : sl.current_version)
          << ",\"startedEpochMs\":" << sl.started_epoch_ms
          << ",\"elapsedSec\":" << sl.elapsed_sec
          << ",\"activeObservedSec\":" << sl.active_observed_sec
          << ",\"minWindowSec\":" << sl.min_window_sec
          << ",\"maxWindowSec\":" << sl.max_window_sec
          << ",\"remainingSec\":" << sl.remaining_sec
          << ",\"overallProgressPct\":" << sl.overall_progress_pct
          << ",\"completedSteps\":" << sl.completed_steps
          << ",\"totalSteps\":" << sl.total_steps
          << ",\"currentStepId\":" << json_str(sl.current_step_id)
          << ",\"selfEvaluation\":{"
          << "\"enabled\":" << (sl.self_evaluation.enabled ? "true" : "false")
          << ",\"evalCount\":" << sl.self_evaluation.eval_count
          << ",\"lastEvalEpochMs\":" << sl.self_evaluation.last_eval_epoch_ms
          << ",\"healthScore\":" << sl.self_evaluation.health_score
          << ",\"driftDetected\":" << (sl.self_evaluation.drift_detected ? "true" : "false")
          << ",\"summary\":" << json_str(sl.self_evaluation.summary)
          << "},\"steps\":[";
        for (size_t i = 0U; i < sl.steps.size(); ++i) {
            if (i != 0U) o << ',';
            const auto& st = sl.steps[i];
            o << "{\"id\":" << json_str(st.id)
              << ",\"status\":" << json_str(v6::SystemObservationLearner::step_status_str(st.status))
              << ",\"progressPct\":" << st.progress_pct
              << ",\"detail\":" << json_str(st.detail)
              << "}";
        }
        o << "]}";
        return o.str();
    };

    std::ostringstream out;
    out << "{\"version\":" << json_str(kVersion)
        << ",\"running\":" << (s.running ? "true" : "false")
        << ",\"pid\":" << s.pid
        << ",\"profile\":" << json_str(s.config.profile)
        << ",\"effectiveProfile\":" << json_str(ContextEngine::profile_name(s.ctx.effective_profile))
        << ",\"autonomousRegime\":" << json_str(s.autonomous_regime.empty() ? compute_autonomous_regime(s) : s.autonomous_regime)
        << ",\"lowBatteryEco\":" << (s.low_battery_eco ? "true" : "false")
        << ",\"inspectionMode\":" << (s.config.inspection_mode ? "true" : "false")
        << ",\"mode\":" << json_str(s.thermal_emergency ? "THERMAL_EMERGENCY"
                                    : s.thermal_guard ? "THERMAL_GUARD"
                                    : s.boot_settle_active ? "BOOT_SETTLE"
                                    : s.system_learning.active ? "LEARNING"
                                    : ContextEngine::mode_name(s.ctx.mode))
        << ",\"bootSettleActive\":" << (s.boot_settle_active ? "true" : "false")
        << ",\"bootSettleDurationSec\":" << safe_num(s.boot_settle_duration_sec)
        << ",\"bootSettleExitReason\":" << json_str(s.boot_settle_exit_reason)
        << ",\"bootRampProgress\":" << safe_num(s.boot_ramp_progress, 1.0)
        << ",\"foregroundPackage\":" << json_str(s.ctx.foreground_package)
        << ",\"foregroundPid\":" << s.ctx.foreground_pid
        << ",\"capacityScale\":" << safe_num(s.capacity_scale, 1.0)
        << ",\"thermalGuard\":" << (s.thermal_guard ? "true" : "false")
        << ",\"socTempCelsius\":" << (std::isfinite(s.soc_temp) && s.soc_temp >= 0.0 ? std::to_string(s.soc_temp) : "null")
        << ",\"batteryTempCelsius\":" << (std::isfinite(s.battery_temp) && s.battery_temp >= 0.0 ? std::to_string(s.battery_temp) : "null")
        << ",\"thermalPressure\":" << safe_num(s.thermal_pressure)
        << ",\"thermalVelocityCpm\":" << safe_num(s.thermal_velocity_cpm)
        << ",\"thermalModel\":{"
        << "\"valid\":" << (s.thermal_model.valid ? "true" : "false")
        << ",\"confidence\":" << s.thermal_model.confidence
        << ",\"steps\":" << s.thermal_model.steps
        << ",\"targetCelsius\":" << safe_num(kChassisTargetCelsius)
        << ",\"effectiveTargetCelsius\":" << safe_num(s.effective_chassis_target_c, kChassisTargetCelsius)
        << ",\"closedLoopActive\":" << (s.thermal_model_closed_loop ? "true" : "false")
        << ",\"chassisFused\":" << (s.thermal_chassis_fused ? "true" : "false")
        << ",\"batteryCoarse1C\":" << (s.thermal_battery_coarse_1c ? "true" : "false")
        << ",\"powerBudgetMw\":" << (s.power_budget_mw >= 0.0 ? std::to_string(safe_num(s.power_budget_mw)) : "null")
        << ",\"rThetaCPerW\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.r_theta_c_per_w)) : "null")
        << ",\"tauSec\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.tau_s)) : "null")
        << ",\"ambientCelsius\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.ambient_c)) : "null")
        << ",\"sustainablePowerMw\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.sustainable_w * 1000.0)) : "null")
        << ",\"avgPowerMw\":" << safe_num(s.thermal_model.avg_power_w * 1000.0)
        << ",\"headroomMw\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.headroom_w * 1000.0)) : "null")
        << "}"
        << ",\"thermalSource\":" << json_str(s.thermal_source)
        << ",\"cpuUtilPct\":" << safe_num(s.cpu_util_pct)
        << ",\"renderPressure\":" << safe_num(s.render_pressure)
        << ",\"gpuBusyPct\":" << (s.gpu_busy_pct ? std::to_string(safe_num(*s.gpu_busy_pct)) : "null")
        << ",\"cpuPsi\":" << (s.cpu_psi ? std::to_string(safe_num(*s.cpu_psi)) : "null")
        << ",\"memPsi\":" << (s.mem_psi ? std::to_string(safe_num(*s.mem_psi)) : "null")
        << ",\"ioPsi\":" << (s.io_psi ? std::to_string(safe_num(*s.io_psi)) : "null")
        << ",\"aiPredicted10s\":" << safe_num(s.ai_predicted_10s)
        << ",\"aiConfidence\":" << safe_num(s.ai_confidence)
        << ",\"aiJankRisk\":" << safe_num(s.ai_jank_risk)
        << ",\"aiWorkloadClass\":" << json_str(s.ai_workload_class)
        << ",\"aiBackend\":" << json_str(s.ai_backend)
        << ",\"baselineNodesSnapshotted\":" << s.baseline_nodes
        << ",\"recoveryPending\":" << (s.recovery_pending ? "true" : "false")
        << ",\"features\":{"
        << "\"frameSmoothness\":" << (s.config.enable_frame_smoothness ? "true" : "false")
        << ",\"storageBurst\":" << (s.config.enable_storage_burst ? "true" : "false")
        << ",\"memoryGuard\":" << (s.config.enable_memory_guard ? "true" : "false")
        << ",\"thermalPacing\":" << (s.config.enable_thermal_pacing ? "true" : "false")
        << ",\"batteryStepCharging\":" << (s.config.enable_battery_step_charging ? "true" : "false")
        << ",\"idleCompaction\":" << (s.config.enable_idle_compaction ? "true" : "false")
        << ",\"predictivePreload\":" << (s.config.enable_predictive_preload ? "true" : "false")
        << ",\"cameraBoost\":" << (s.config.enable_camera_boost ? "true" : "false")
        << "}"
        << ",\"hyperFluid\":{"
        << "\"idleCompactions\":" << s.storage_stats.idle_compactions_total
        << ",\"predictivePreloads\":" << s.storage_stats.predictive_preloads_total
        << ",\"lastPredictedPackage\":" << json_str(s.last_predicted_pkg)
        << ",\"cameraChainActive\":" << (s.ctx.camera_boost_active ? "true" : "false")
        << ",\"mediaPipelineActive\":" << (s.ctx.media_pipeline_active ? "true" : "false")
        << ",\"memoryHealthPct\":" << s.storage_stats.memory_health_pct
        << ",\"framePacingAvailable\":" << (s.frame_pacing_available ? "true" : "false")
        << ",\"framePacingVerified\":" << (s.frame_pacing_verified ? "true" : "false")
        << ",\"framePacingSource\":" << json_str(s.frame_pacing_source)
        << ",\"measuredFps\":" << safe_num(s.measured_fps)
        << ",\"jankRatio\":" << (s.jank_ratio >= 0.0 ? std::to_string(safe_num(s.jank_ratio)) : "null")
        << ",\"frameBudgetMs\":" << safe_num(s.frame_budget_ms, 16.6667)
        << ",\"p99FrameTimeMs\":" << (s.p99_available ? std::to_string(safe_num(s.p99_frame_time_ms)) : "null")
        << ",\"p99DeadlineUtil\":" << (s.p99_available && s.p99_deadline_util >= 0.0 ? std::to_string(safe_num(s.p99_deadline_util)) : "null")
        << ",\"p99Available\":" << (s.p99_available ? "true" : "false")
        << ",\"schedstatSupported\":" << (s.schedstat_supported ? "true" : "false")
        << ",\"runqueueDelayMs\":" << safe_num(s.runqueue_delay_ms)
        << ",\"starvationPressure\":" << (s.starvation_pressure >= 0.0 ? std::to_string(safe_num(s.starvation_pressure)) : "null")
        << ",\"vmstatSupported\":" << (s.vmstat_supported ? "true" : "false")
        << ",\"refaultFilePerSec\":" << safe_num(s.refault_file_per_sec)
        << ",\"directReclaimPerSec\":" << safe_num(s.direct_reclaim_per_sec)
        << ",\"thrashingPressure\":" << safe_num(s.thrashing_pressure)
        << ",\"directReclaimStorm\":" << (s.direct_reclaim_storm ? "true" : "false")
        << ",\"appDnaLearned\":" << s.app_dna_learned
        << ",\"activeAppBias\":" << safe_num(s.active_app_bias, 1.0)
        << ",\"activeAppEfficiencyWeight\":" << safe_num(s.active_app_efficiency_weight, 1.0)
        << ",\"appDnaFlushCount\":" << s.app_dna_flush_count
        << ",\"chargingDamped\":" << (s.charging_damped ? "true" : "false")
        << "}"
        << ",\"powerConfig\":{"
        << "\"bypassCharging\":" << (s.config.bypass_charging ? "true" : "false")
        << ",\"bypassOnGaming\":" << (s.config.bypass_on_gaming ? "true" : "false")
        << ",\"chargeLimitPct\":" << s.config.charge_limit_pct
        << "}"
        << ",\"apps\":{"
        << "\"gaming\":" << serialize_string_array(gaming_list)
        << ",\"smoothness\":" << serialize_string_array(smoothness_list)
        << ",\"battery\":" << serialize_string_array(battery_list)
        << ",\"excluded\":" << serialize_string_array(excluded_list)
        << "}"
        << ",\"appDnaEntries\":" << serialize_app_dna_entries(s.app_dna_entries)
        << ",\"actuators\":{"
        << "\"perThreadUclampSupported\":" << (s.thread_stats.supported ? "true" : "false")
        << ",\"boostedTids\":" << s.thread_stats.active_boosted_tids
        << ",\"threadUclampMin\":" << s.thread_stats.last_util_min
        << ",\"threadUclampMax\":" << s.thread_stats.last_util_max
        << ",\"storageBurstActive\":" << (s.storage_stats.burst_active ? "true" : "false")
        << ",\"readAheadKb\":" << s.storage_stats.active_read_ahead_kb
        << ",\"backgroundIsolated\":" << (s.storage_stats.background_isolated ? "true" : "false")
        << ",\"prereadFiles\":" << s.storage_stats.preread_files_total
        << ",\"prereadBytes\":" << s.storage_stats.preread_bytes_total
        << ",\"managedEnvelopeNodes\":" << s.envelope_stats.managed_nodes
        << ",\"easTopAppCapPct\":" << s.envelope_stats.eas_top_app_cap_pct
        << ",\"easCappedGroups\":" << s.envelope_stats.eas_capped_groups
        << ",\"semanticKnobsDiscovered\":" << s.semantic_stats.discovered_total
        << ",\"semanticKnobsActive\":" << s.semantic_stats.active_managed
        << ",\"memoryBusKnobs\":" << s.semantic_stats.memory_bus_knobs
        << ",\"semanticKnobLeaves\":" << serialize_string_array(s.semantic_knob_leaves)
        << ",\"contendedNodes\":" << s.contended_paths.size()
        << ",\"contendedPaths\":" << serialize_string_array(s.contended_paths)
        << ",\"oemYieldedNodes\":" << s.oem_yielded_paths.size()
        << ",\"oemYieldedPaths\":" << serialize_string_array(s.oem_yielded_paths)
        << "}"
        << ",\"tamperGuard\":{"
        << "\"enabled\":true"
        << ",\"lockedNodes\":" << s.locked_nodes
        << ",\"quarantinedNodes\":" << s.quarantined_nodes
        << ",\"totalEvents\":" << s.total_tamper_events
        << "}"
        << ",\"tamperEvents\":" << serialize_tamper_events_array(s.tamper_events)
        << ",\"coupledOrchestration\":{"
        << "\"regime\":" << static_cast<unsigned>(s.symbiotic_regime)
        << ",\"memoryBusScale\":" << safe_num(s.memory_bus_scale, 1.0)
        << ",\"schedulerResponsivenessScale\":" << safe_num(s.scheduler_responsiveness_scale, 1.0)
        << ",\"thermalStepdownLead\":" << safe_num(s.thermal_stepdown_lead, 0.0)
        << ",\"couplingMask\":" << static_cast<unsigned>(s.coupling_mask)
        << ",\"memoryBusNodes\":" << s.topo.memory_bus_nodes.size()
        << "}"
        << ",\"causalVerification\":{"
        << "\"effectiveCount\":" << s.causal_effective_count
        << ",\"bypassedCount\":" << s.causal_bypassed_count
        << ",\"flushCount\":" << s.causal_flush_count
        << ",\"domains\":{";
    for (size_t i = 0U; i < v6::CausalVerifier::kDomainCount; ++i) {
        if (i != 0U) out << ',';
        const auto& d = s.causal_domains[i];
        out << json_str(v6::CausalVerifier::domain_key(static_cast<v6::CausalDomain>(i))) << ":{"
            << "\"state\":" << json_str(v6::CausalVerifier::state_name(d.state))
            << ",\"samples\":" << d.samples
            << ",\"score\":" << safe_num(d.score)
            << ",\"confidence\":" << d.confidence
            << '}';
    }
    out << "}}"
        << ",\"siliconEdp\":{"
        << "\"calibrated\":" << (s.silicon_edp.calibrated ? "true" : "false")
        << ",\"confidence\":" << s.silicon_edp.confidence
        << ",\"blend\":" << safe_num(s.silicon_edp.blend)
        << ",\"kneeScale\":" << safe_num(s.silicon_edp.knee_scale, 0.78)
        << ",\"powerExponent\":" << safe_num(s.silicon_edp.power_exponent, 1.8)
        << ",\"effectiveExponent\":" << safe_num(s.silicon_edp.effective_exponent, 1.8)
        << ",\"samples\":" << s.silicon_edp.total_samples
        << ",\"populatedBins\":" << s.silicon_edp.populated_bins
        << ",\"flushCount\":" << s.silicon_edp.flush_count
        << "}"
        << ",\"conflictingModules\":" << (s.conflicting_modules_json.empty() ? "[]" : s.conflicting_modules_json)
        << ",\"hardware\":{"
        << "\"socModel\":" << json_str(s.topo.soc_model)
        << ",\"kernelVersion\":" << json_str(s.topo.kernel_version)
        << ",\"storageType\":" << json_str(HardwareProbe::storage_type_name(s.topo.primary_storage))
        << ",\"gpuModel\":" << json_str(s.topo.gpu.model)
        << ",\"ramBytes\":" << s.topo.total_ram_bytes
        << ",\"zramBytes\":" << s.topo.zram_bytes
        << ",\"refreshHz\":" << s.topo.refresh_hz
        << ",\"cpuClusters\":" << s.topo.cpu_clusters.size()
        << ",\"mglruAvailable\":" << (!s.topo.vm.mglru_min_ttl_path.empty() ? "true" : "false")
        << ",\"cgroupV2Available\":" << (!s.topo.cgroups.top_app_procs_path.empty() ? "true" : "false")
        << ",\"umbrellaKernel\":" << serialize_umbrella_json(s.topo.umbrella)
        << "}"
        << ",\"graphics\":{"
        << "\"gpuVendor\":" << json_str(s.graphics.gpu_vendor)
        << ",\"gpuModel\":" << json_str(s.graphics.gpu_model)
        << ",\"vulkanAvailable\":" << (s.graphics.vulkan_available ? "true" : "false")
        << ",\"vulkanHal\":" << json_str(s.graphics.vulkan_hal)
        << ",\"vulkanDriverPath\":" << json_str(s.graphics.vulkan_driver_path)
        << ",\"angleAvailable\":" << (s.graphics.angle_available ? "true" : "false")
        << ",\"customDriverDetected\":" << (s.graphics.custom_driver_detected ? "true" : "false")
        << ",\"customDriverName\":" << json_str(s.graphics.custom_driver_name)
        << ",\"hwuiRenderer\":" << json_str(s.graphics.hwui_renderer)
        << ",\"renderEngineBackend\":" << json_str(s.graphics.render_engine_backend)
        << ",\"eglDriver\":" << json_str(s.graphics.egl_driver)
        << ",\"foregroundApi\":" << json_str(v6::GraphicsApiProbe::foreground_api_name(s.graphics.foreground_api))
        << ",\"vulkanPipelineBoost\":" << (s.graphics.vulkan_pipeline_boost ? "true" : "false")
        << "}"
        << ",\"daemonIntelligence\":{"
        << "\"awakeCadenceHz\":" << safe_num(s.awake_cadence_hz, 1.0)
        << ",\"suppressedFalseJanks\":" << s.suppressed_false_janks
        << ",\"preloaderBucket\":" << json_str(s.preloader_bucket)
        << ",\"preloaderDwellFiltered\":" << s.preloader_dwell_filtered
        << ",\"sensorHealth\":" << json_str(s.sensor_health)
        << "}"
        << ",\"systemLearning\":" << serialize_system_learning(s.system_learning)
        << ",\"memory\":{"
        << "\"totalBytes\":" << s.memory.total_bytes
        << ",\"availableBytes\":" << s.memory.available_bytes
        << ",\"swapTotalBytes\":" << s.memory.swap_total_bytes
        << ",\"swapFreeBytes\":" << s.memory.swap_free_bytes
        << "}"
        << ",\"cpuClusters\":[";
    for (size_t i = 0; i < s.topo.cpu_clusters.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& c = s.topo.cpu_clusters[i];
        const uint64_t cur_khz = (i < s.cluster_cur_khz.size()) ? s.cluster_cur_khz[i] : 0U;
        const uint64_t min_khz = c.opps_khz.empty() ? 0U : c.opps_khz.front();
        const uint64_t max_khz = c.opps_khz.empty() ? 0U : c.opps_khz.back();
        out << "{\"role\":" << json_str(HardwareProbe::cluster_role_name(c.role))
            << ",\"governor\":" << json_str(c.governor)
            << ",\"curKhz\":" << cur_khz
            << ",\"minKhz\":" << min_khz
            << ",\"maxKhz\":" << max_khz
            << ",\"capacity\":" << c.capacity
            << ",\"availableGovernors\":" << serialize_string_array(c.available_governors) << '}';
    }
    out << "]"
        << ",\"thermalZones\":[";
    for (size_t i = 0; i < s.thermal_zones.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& z = s.thermal_zones[i];
        out << "{\"id\":" << json_str(z.id)
            << ",\"type\":" << json_str(z.type)
            << ",\"category\":" << json_str(z.category)
            << ",\"celsius\":" << safe_num(z.celsius) << '}';
    }
    out << "]"
        << ",\"batteryPower\":{"
        << "\"available\":" << (s.battery.available ? "true" : "false")
        << ",\"charging\":" << (s.battery.charging ? "true" : "false")
        << ",\"fastCharging\":" << (s.battery.fast_charging ? "true" : "false")
        << ",\"thermalStepActive\":" << (s.battery.thermal_step_active ? "true" : "false")
        << ",\"temperatureCelsius\":" << (s.battery.temperature_celsius >= 0.0 ? std::to_string(safe_num(s.battery.temperature_celsius)) : "null")
        << ",\"currentMa\":" << safe_num(s.battery.current_ma)
        << ",\"voltageMv\":" << safe_num(s.battery.voltage_mv)
        << ",\"powerMw\":" << safe_num(s.battery.power_mw)
        << ",\"chargeLimitUa\":" << s.battery.charge_limit_ua
        << ",\"oemBaselineUa\":" << s.battery.oem_baseline_ua
        << ",\"capacityPct\":" << (s.battery.battery_capacity_pct >= 0 ? std::to_string(s.battery.battery_capacity_pct) : "null")
        << ",\"bypassSupported\":" << (s.battery.bypass_supported ? "true" : "false")
        << ",\"bypassActive\":" << (s.battery.bypass_active ? "true" : "false")
        << ",\"bypassReason\":" << json_str(s.battery.bypass_reason)
        << ",\"chargeLimitPct\":" << s.battery.charge_limit_pct
        << ",\"status\":" << json_str(s.battery.status)
        << "}"
        << ",\"session\":{"
        << "\"uptimeSec\":" << s.session.uptime_sec
        << ",\"launchBursts\":" << s.session.launch_bursts
        << ",\"thermalGuardEvents\":" << s.session.thermal_guard_events
        << ",\"avgSocTempCelsius\":" << (avg_temp >= 0.0 ? std::to_string(safe_num(avg_temp)) : "null")
        << ",\"peakSocTempCelsius\":" << (s.session.peak_soc_temp_celsius >= 0.0 ? std::to_string(safe_num(s.session.peak_soc_temp_celsius)) : "null")
        << ",\"avgCapacityScale\":" << safe_num(avg_scale, 1.0)
        << "}"
        << ",\"episodes\":" << serialize_episodes_array(s.episodes)
        << ",\"history\":[";
    for (size_t i = 0; i < s.history.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& h = s.history[i];
        out << "{\"ts\":" << h.ts_ms
            << ",\"temp\":" << (std::isfinite(h.soc_temp) && h.soc_temp >= 0.0 ? std::to_string(h.soc_temp) : "null")
            << ",\"pressure\":" << safe_num(h.thermal_pressure)
            << ",\"cpu\":" << safe_num(h.cpu_util_pct)
            << ",\"scale\":" << safe_num(h.capacity_scale, 1.0)
            << ",\"mode\":" << json_str(h.mode) << '}';
    }
    out << "]}";
    return out.str();
}

std::string build_readonly_status_json() {
    HardwareProbe probe;
    ThermalMonitor thermal_mon;
    RuntimeStatusData data{};
    data.running = false;
    data.pid = 0;
    data.config = DaemonConfig::load_best_available(false);
    data.ctx.effective_profile = ContextEngine::parse_profile(data.config.profile);
    data.topo = probe.discover();
    data.memory = probe.read_memory_snapshot();
    for (const auto& c : data.topo.cpu_clusters) {
        data.cluster_cur_khz.push_back(probe.read_cluster_cur_freq_khz(c).value_or(0U));
    }
    const auto tb = thermal_mon.sample_bundle(false);
    data.soc_temp = tb.composite_celsius;
    data.battery_temp = tb.battery_celsius;
    data.thermal_pressure = tb.assessment.pressure;
    data.thermal_source = tb.assessment.source;
    data.thermal_zones = collect_thermal_zones(tb);
    data.gpu_busy_pct = probe.read_gpu_busy_pct(data.topo);
    data.cpu_psi = probe.read_psi_avg10("cpu");
    data.mem_psi = probe.read_psi_avg10("memory");
    data.io_psi = probe.read_psi_avg10("io");
    data.battery = HardwareLongevityManager::probe_battery_telemetry();
    data.low_battery_eco = compute_low_battery_eco(data.battery);
    data.autonomous_regime = compute_autonomous_regime(data);
    v6::GraphicsApiProbe gprobe;
    gprobe.discover(data.topo.gpu.model);
    data.graphics = gprobe.sample(false, ForegroundGraphicsApi::Unknown, false);
    data.sensor_health = (!std::isfinite(data.soc_temp) || data.soc_temp < 0.0f)
                             ? "degraded_thermal"
                             : (!data.battery.available ? "degraded_battery" : "healthy");
    data.baseline_nodes = count_journal_entries();
    data.recovery_pending = !journal_clear();
    data.conflicting_modules_json = read_conflicting_modules_json();
    return build_status_json(data);
}

void print_readonly_status() {
    std::cout << build_readonly_status_json() << "\n" << std::flush;
}

std::string build_atlas_json() {
    HardwareProbe probe;
    ThermalMonitor thermal_mon;
    const auto topo = probe.discover();
    const auto tb = thermal_mon.sample_bundle(false);
    const auto zones = collect_thermal_zones(tb);
    const auto batt = HardwareLongevityManager::probe_battery_telemetry();
    ThreadSchedulerActuator probe_sched;
    const bool per_thread_uclamp = probe_sched.probe_support();

    std::ostringstream out;
    out << "{\"atlasFormat\":\"coreflow-atlas-v6\""
        << ",\"version\":" << json_str(kVersion)
        << ",\"socModel\":" << json_str(topo.soc_model)
        << ",\"kernelVersion\":" << json_str(topo.kernel_version)
        << ",\"umbrellaKernel\":" << serialize_umbrella_json(topo.umbrella)
        << ",\"refreshHz\":" << topo.refresh_hz
        << ",\"ramBytes\":" << topo.total_ram_bytes
        << ",\"zramBytes\":" << topo.zram_bytes
        << ",\"perThreadUclampSupported\":" << (per_thread_uclamp ? "true" : "false")
        << ",\"cgroupV2Available\":" << (!topo.cgroups.top_app_procs_path.empty() ? "true" : "false")
        << ",\"mglruAvailable\":" << (!topo.vm.mglru_min_ttl_path.empty() ? "true" : "false")
        << ",\"oledDisplayPowerNodes\":" << (topo.drm_dpms_paths.size() + topo.fb_blank_paths.size())
        << ",\"gpu\":{\"available\":" << (topo.gpu.available ? "true" : "false")
        << ",\"model\":" << json_str(topo.gpu.model)
        << ",\"isKgsl\":" << (topo.gpu.is_kgsl ? "true" : "false")
        << ",\"isMtkGed\":" << (topo.gpu.is_mtk_ged ? "true" : "false")
        << ",\"hasBusySensor\":" << (!topo.gpu.busy_path.empty() ? "true" : "false")
        << ",\"oppCount\":" << (topo.gpu.is_kgsl ? topo.gpu.kgsl_num_pwrlevels : topo.gpu.devfreq_opps_hz.size())
        << "}"
        << ",\"powerControl\":{\"available\":" << (batt.available ? "true" : "false")
        << ",\"bypassSupported\":" << (batt.bypass_supported ? "true" : "false")
        << ",\"bypassNode\":" << json_str(batt.bypass_node_path)
        << ",\"capacitySupported\":" << (batt.battery_capacity_pct >= 0 ? "true" : "false")
        << ",\"stepChargingSupported\":" << (batt.charge_limit_ua > 0U ? "true" : "false")
        << "}"
        << ",\"cpuClusters\":[";
    for (size_t i = 0; i < topo.cpu_clusters.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& c = topo.cpu_clusters[i];
        const uint64_t cur_khz = probe.read_cluster_cur_freq_khz(c).value_or(0U);
        out << "{\"role\":" << json_str(HardwareProbe::cluster_role_name(c.role))
            << ",\"governor\":" << json_str(c.governor)
            << ",\"curKhz\":" << cur_khz
            << ",\"minKhz\":" << (c.opps_khz.empty() ? 0U : c.opps_khz.front())
            << ",\"maxKhz\":" << (c.opps_khz.empty() ? 0U : c.opps_khz.back())
            << ",\"capacity\":" << c.capacity
            << ",\"availableGovernors\":" << serialize_string_array(c.available_governors) << '}';
    }
    out << "],\"storageQueues\":[";
    for (size_t i = 0; i < topo.storage_queues.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& q = topo.storage_queues[i];
        out << "{\"device\":" << json_str(q.device_name)
            << ",\"type\":" << json_str(HardwareProbe::storage_type_name(q.type))
            << ",\"baselineReadAheadKb\":" << q.baseline_read_ahead_kb
            << ",\"nrRequests\":" << q.nr_requests << '}';
    }
    out << "],\"thermalZones\":[";
    for (size_t i = 0; i < zones.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& z = zones[i];
        out << "{\"id\":" << json_str(z.id)
            << ",\"type\":" << json_str(z.type)
            << ",\"category\":" << json_str(z.category)
            << ",\"celsius\":" << safe_num(z.celsius) << '}';
    }
    out << "]}";
    return out.str();
}

void print_atlas() {
    std::cout << build_atlas_json() << "\n" << std::flush;
}

std::string build_capabilities_json() {
    HardwareProbe probe;
    const auto topo = probe.discover();
    const auto batt = HardwareLongevityManager::probe_battery_telemetry();
    ThreadSchedulerActuator probe_sched;
    const bool per_thread_uclamp = probe_sched.probe_support();
    std::ostringstream out;
    out << "{\"version\":" << json_str(kVersion)
        << ",\"socModel\":" << json_str(topo.soc_model)
        << ",\"kernelVersion\":" << json_str(topo.kernel_version)
        << ",\"storageType\":" << json_str(HardwareProbe::storage_type_name(topo.primary_storage))
        << ",\"gpuModel\":" << json_str(topo.gpu.model)
        << ",\"ramBytes\":" << topo.total_ram_bytes
        << ",\"zramBytes\":" << topo.zram_bytes
        << ",\"refreshHz\":" << topo.refresh_hz
        << ",\"cpuClusters\":" << topo.cpu_clusters.size()
        << ",\"rustPidEngine\":true"
        << ",\"perThreadUclampSupported\":" << (per_thread_uclamp ? "true" : "false")
        << ",\"mglruAvailable\":" << (!topo.vm.mglru_min_ttl_path.empty() ? "true" : "false")
        << ",\"cgroupV2Available\":" << (!topo.cgroups.top_app_procs_path.empty() ? "true" : "false")
        << ",\"bypassChargingSupported\":" << (batt.bypass_supported ? "true" : "false")
        << ",\"oledDisplayPowerNodes\":" << (topo.drm_dpms_paths.size() + topo.fb_blank_paths.size())
        << ",\"umbrellaKernelDetected\":" << (topo.umbrella.detected ? "true" : "false")
        << ",\"umbrellaKernel\":" << serialize_umbrella_json(topo.umbrella)
        << "}";
    return out.str();
}

void print_capabilities() {
    std::cout << build_capabilities_json() << "\n" << std::flush;
}

std::string hex_decode_journal_field(std::string_view hex) {
    if ((hex.size() % 2U) != 0U) return {};
    std::string out;
    out.reserve(hex.size() / 2U);
    auto nibble = [](char c) -> int {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return 10 + (c - 'a');
        if (c >= 'A' && c <= 'F') return 10 + (c - 'A');
        return -1;
    };
    for (size_t i = 0; i < hex.size(); i += 2U) {
        const int hi = nibble(hex[i]);
        const int lo = nibble(hex[i + 1U]);
        if (hi < 0 || lo < 0) return {};
        out.push_back(static_cast<char>((hi << 4) | lo));
    }
    return out;
}

std::string build_journal_json() {
    struct JournalRow {
        std::string path;
        std::string factory_value;
        std::string active_value;
        bool modified{true};
    };
    std::vector<JournalRow> rows;
    const char* env_dir = std::getenv("COREFLOW_STATE_DIR");
    const std::string state_dir = (env_dir && env_dir[0] != '\0') ? std::string(env_dir) : std::string(kStateDir);
    const std::string jpath = state_dir + "/baseline.journal";
    UniqueFd fd(::open(jpath.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (fd.valid()) {
        struct stat st{};
        if (::fstat(fd.get(), &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0 && st.st_size <= 262144) {
            std::string raw(static_cast<size_t>(st.st_size), '\0');
            size_t off = 0;
            while (off < raw.size()) {
                const ssize_t n = ::read(fd.get(), raw.data() + off, raw.size() - off);
                if (n < 0 && errno == EINTR) continue;
                if (n <= 0) break;
                off += static_cast<size_t>(n);
            }
            raw.resize(off);
            std::istringstream ss(raw);
            std::string header;
            if (std::getline(ss, header) && header.rfind("CFJ", 0) == 0) {
                std::string line;
                while (std::getline(ss, line)) {
                    if (DaemonConfig::trim(line).empty()) continue;
                    std::vector<std::string> cols;
                    size_t start = 0;
                    while (start <= line.size()) {
                        const size_t tab = line.find('\t', start);
                        if (tab == std::string::npos) {
                            cols.push_back(line.substr(start));
                            break;
                        }
                        cols.push_back(line.substr(start, tab - start));
                        start = tab + 1U;
                    }
                    if (cols.size() >= 4U) {
                        JournalRow r{};
                        r.path = cols[0];
                        r.factory_value = hex_decode_journal_field(cols[1]);
                        r.active_value = hex_decode_journal_field(cols[3]);
                        r.modified = true;
                        rows.push_back(std::move(r));
                    } else if (cols.size() >= 2U) {
                        JournalRow r{};
                        r.path = cols[0];
                        r.factory_value = hex_decode_journal_field(cols[1]);
                        r.active_value = r.factory_value;
                        r.modified = true;
                        rows.push_back(std::move(r));
                    }
                }
            }
        }
    }

    std::ostringstream out;
    out << "{\"format\":\"CFJ4\",\"entryCount\":" << rows.size() << ",\"entries\":[";
    for (size_t i = 0; i < rows.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& e = rows[i];
        out << "{\"path\":" << json_str(e.path)
            << ",\"factoryValue\":" << json_str(e.factory_value)
            << ",\"activeValue\":" << json_str(e.active_value)
            << ",\"modified\":" << (e.modified ? "true" : "false") << '}';
    }
    out << "]}";
    return out.str();
}

void print_journal() {
    std::cout << build_journal_json() << "\n" << std::flush;
}

void print_episodes() {
    std::string status_json;
    const pid_t live = daemon_pid();
    if (live > 0 && read_live_status_snapshot_str(live, status_json)) {
        const size_t pos = status_json.find("\"episodes\":[");
        if (pos != std::string::npos) {
            const size_t arr_start = status_json.find('[', pos);
            int depth = 0;
            bool in_str = false;
            bool esc = false;
            size_t arr_end = std::string::npos;
            for (size_t i = arr_start; i < status_json.size(); ++i) {
                const char c = status_json[i];
                if (in_str) {
                    if (esc) { esc = false; }
                    else if (c == '\\') { esc = true; }
                    else if (c == '"') { in_str = false; }
                    continue;
                }
                if (c == '"') { in_str = true; }
                else if (c == '[') { ++depth; }
                else if (c == ']') {
                    --depth;
                    if (depth == 0) { arr_end = i; break; }
                }
            }
            if (arr_end != std::string::npos) {
                std::cout << "{\"version\":" << json_str(kVersion)
                          << ",\"running\":true,\"episodes\":"
                          << status_json.substr(arr_start, arr_end - arr_start + 1U)
                          << "}\n" << std::flush;
                return;
            }
        }
    }
    std::cout << "{\"version\":" << json_str(kVersion) << ",\"running\":false,\"episodes\":[]}\n" << std::flush;
}

void print_diag() {
    std::string status_json;
    const pid_t live = daemon_pid();
    if (!(live > 0 && read_live_status_snapshot_str(live, status_json))) {
        status_json = build_readonly_status_json();
    }
    const std::string caps_json = build_capabilities_json();
    const std::string atlas_json = build_atlas_json();
    const std::string journal_json = build_journal_json();
#ifndef COREFLOW_BUILD_COMMIT
#define COREFLOW_BUILD_COMMIT "unknown"
#endif
    std::ostringstream out;
    out << "{\"reportFormat\":\"coreflow-diag-v6\""
        << ",\"version\":" << json_str(kVersion)
        << ",\"commit\":" << json_str(COREFLOW_BUILD_COMMIT)
        << ",\"generatedAtMs\":" << epoch_now_ms()
        << ",\"safetyMarkers\":{"
        << "\"safeMode\":" << (marker_exists("/data/adb/coreflow/SAFE_MODE") ? "true" : "false")
        << ",\"disable\":" << (marker_exists("/data/adb/coreflow/DISABLE") ? "true" : "false")
        << "}"
        << ",\"capabilities\":" << caps_json
        << ",\"atlas\":" << atlas_json
        << ",\"status\":" << status_json
        << ",\"journal\":" << journal_json
        << "}";
    std::cout << out.str() << "\n" << std::flush;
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
struct SimLoopOptions {
    bool enabled{false};
    std::string sysfs_root;
    std::string procfs_root;
    std::string state_dir;
    std::string config_path;
    uint64_t start_ms{1000ULL};
};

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

std::string build_sim_ready_json(const RuntimeStatusData& s) {
    std::ostringstream out;
    out << "{\"socModel\":" << json_str(s.topo.soc_model)
        << ",\"gpuModel\":" << json_str(s.topo.gpu.model)
        << ",\"isKgsl\":" << (s.topo.gpu.is_kgsl ? "true" : "false")
        << ",\"isMtkGed\":" << (s.topo.gpu.is_mtk_ged ? "true" : "false")
        << ",\"storageType\":" << json_str(HardwareProbe::storage_type_name(s.topo.primary_storage))
        << ",\"refreshHz\":" << s.topo.refresh_hz
        << ",\"cpuClusters\":" << s.topo.cpu_clusters.size()
        << ",\"mglruAvailable\":" << (!s.topo.vm.mglru_min_ttl_path.empty() ? "true" : "false")
        << ",\"cgroupV2Available\":" << (!s.topo.cgroups.top_app_procs_path.empty() ? "true" : "false")
        << ",\"bypassSupported\":" << (s.battery.bypass_supported ? "true" : "false")
        << ",\"bootSettleActive\":" << (s.boot_settle_active ? "true" : "false")
        << ",\"semanticKnobsDiscovered\":" << s.semantic_stats.discovered_total
        << "}";
    return out.str();
}

std::string build_sim_tick_json(const RuntimeStatusData& s, uint64_t now_ms, size_t journal_entries) {
    std::ostringstream out;
    const char* mode_str = s.thermal_emergency ? "THERMAL_EMERGENCY"
        : s.thermal_guard ? "THERMAL_GUARD"
        : s.boot_settle_active ? "BOOT_SETTLE"
        : ContextEngine::mode_name(s.ctx.mode);
    out << "{\"nowMs\":" << now_ms
        << ",\"mode\":" << json_str(mode_str)
        << ",\"autonomousRegime\":" << json_str(s.autonomous_regime)
        << ",\"bootSettleActive\":" << (s.boot_settle_active ? "true" : "false")
        << ",\"bootRampProgress\":" << safe_num(s.boot_ramp_progress, 1.0)
        << ",\"capacityScale\":" << safe_num(s.capacity_scale, 1.0)
        << ",\"thermalGuard\":" << (s.thermal_guard ? "true" : "false")
        << ",\"thermalEmergency\":" << (s.thermal_emergency ? "true" : "false")
        << ",\"socTemp\":" << (std::isfinite(s.soc_temp) && s.soc_temp >= 0.0 ? std::to_string(s.soc_temp) : "null")
        << ",\"batteryTemp\":" << (std::isfinite(s.battery_temp) && s.battery_temp >= 0.0 ? std::to_string(s.battery_temp) : "null")
        << ",\"thermalPressure\":" << safe_num(s.thermal_pressure)
        << ",\"thermalVelocityCpm\":" << safe_num(s.thermal_velocity_cpm)
        << ",\"effectiveTargetC\":" << safe_num(s.effective_chassis_target_c, kChassisTargetCelsius)
        << ",\"powerBudgetMw\":" << (s.power_budget_mw >= 0.0 ? std::to_string(safe_num(s.power_budget_mw)) : "null")
        << ",\"modelValid\":" << (s.thermal_model.valid ? "true" : "false")
        << ",\"modelConfidence\":" << s.thermal_model.confidence
        << ",\"modelClosedLoop\":" << (s.thermal_model_closed_loop ? "true" : "false")
        << ",\"chassisFused\":" << (s.thermal_chassis_fused ? "true" : "false")
        << ",\"batteryCoarse1C\":" << (s.thermal_battery_coarse_1c ? "true" : "false")
        << ",\"modelAmbientC\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.ambient_c)) : "null")
        << ",\"modelRTheta\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.r_theta_c_per_w)) : "null")
        << ",\"easTopAppCapPct\":" << s.envelope_stats.eas_top_app_cap_pct
        << ",\"easCappedGroups\":" << s.envelope_stats.eas_capped_groups
        << ",\"uclampMin\":" << s.thread_stats.last_util_min
        << ",\"uclampMax\":" << s.thread_stats.last_util_max
        << ",\"boostedTids\":" << s.thread_stats.active_boosted_tids
        << ",\"framePacingAvailable\":" << (s.frame_pacing_available ? "true" : "false")
        << ",\"framePacingVerified\":" << (s.frame_pacing_verified ? "true" : "false")
        << ",\"framePacingSource\":" << json_str(s.frame_pacing_source)
        << ",\"measuredFps\":" << safe_num(s.measured_fps)
        << ",\"jankRatio\":" << (s.jank_ratio >= 0.0 ? std::to_string(safe_num(s.jank_ratio)) : "null")
        << ",\"frameBudgetMs\":" << safe_num(s.frame_budget_ms, 16.6667)
        << ",\"p99FrameTimeMs\":" << (s.p99_available ? std::to_string(safe_num(s.p99_frame_time_ms)) : "null")
        << ",\"p99DeadlineUtil\":" << (s.p99_available && s.p99_deadline_util >= 0.0 ? std::to_string(safe_num(s.p99_deadline_util)) : "null")
        << ",\"p99Available\":" << (s.p99_available ? "true" : "false")
        << ",\"schedstatSupported\":" << (s.schedstat_supported ? "true" : "false")
        << ",\"runqueueDelayMs\":" << safe_num(s.runqueue_delay_ms)
        << ",\"starvationPressure\":" << (s.starvation_pressure >= 0.0 ? std::to_string(safe_num(s.starvation_pressure)) : "null")
        << ",\"vmstatSupported\":" << (s.vmstat_supported ? "true" : "false")
        << ",\"refaultFilePerSec\":" << safe_num(s.refault_file_per_sec)
        << ",\"directReclaimPerSec\":" << safe_num(s.direct_reclaim_per_sec)
        << ",\"thrashingPressure\":" << safe_num(s.thrashing_pressure)
        << ",\"directReclaimStorm\":" << (s.direct_reclaim_storm ? "true" : "false")
        << ",\"memoryHealthPct\":" << s.storage_stats.memory_health_pct
        << ",\"readAheadKb\":" << s.storage_stats.active_read_ahead_kb
        << ",\"backgroundIsolated\":" << (s.storage_stats.background_isolated ? "true" : "false")
        << ",\"prereadFiles\":" << s.storage_stats.preread_files_total
        << ",\"bypassSupported\":" << (s.battery.bypass_supported ? "true" : "false")
        << ",\"bypassActive\":" << (s.battery.bypass_active ? "true" : "false")
        << ",\"bypassReason\":" << json_str(s.battery.bypass_reason)
        << ",\"chargingDamped\":" << (s.charging_damped ? "true" : "false")
        << ",\"contendedNodes\":" << s.contended_paths.size()
        << ",\"oemYieldedNodes\":" << s.oem_yielded_paths.size()
        << ",\"oemYieldedPaths\":" << serialize_string_array(s.oem_yielded_paths)
        << ",\"managedEnvelopeNodes\":" << s.envelope_stats.managed_nodes
        << ",\"semanticKnobsActive\":" << s.semantic_stats.active_managed
        << ",\"baselineNodes\":" << s.baseline_nodes
        << ",\"journalEntries\":" << journal_entries;
    std::vector<std::string> eff_domains;
    std::vector<std::string> byp_domains;
    for (size_t i = 0U; i < v6::CausalVerifier::kDomainCount; ++i) {
        const auto dom = static_cast<v6::CausalDomain>(i);
        if (s.causal_domains[i].state == v6::CausalState::VerifiedEffective) {
            eff_domains.emplace_back(v6::CausalVerifier::domain_key(dom));
        } else if (s.causal_domains[i].state == v6::CausalState::BypassedIneffective) {
            byp_domains.emplace_back(v6::CausalVerifier::domain_key(dom));
        }
    }
    out << ",\"lockedNodes\":" << s.locked_nodes
        << ",\"quarantinedNodes\":" << s.quarantined_nodes
        << ",\"causalEffectiveCount\":" << s.causal_effective_count
        << ",\"causalBypassedCount\":" << s.causal_bypassed_count
        << ",\"causalEffectiveDomains\":" << serialize_string_array(eff_domains)
        << ",\"causalBypassedDomains\":" << serialize_string_array(byp_domains)
        << ",\"edpCalibrated\":" << (s.silicon_edp.calibrated ? "true" : "false")
        << ",\"edpConfidence\":" << s.silicon_edp.confidence
        << ",\"edpKneeScale\":" << safe_num(s.silicon_edp.knee_scale, 0.78)
        << ",\"edpPowerExponent\":" << safe_num(s.silicon_edp.power_exponent, 1.8)
        << ",\"edpEffectiveExponent\":" << safe_num(s.silicon_edp.effective_exponent, 1.8)
        << ",\"edpSamples\":" << s.silicon_edp.total_samples
        << ",\"edpFlushCount\":" << s.silicon_edp.flush_count
        << "}";
    return out.str();
}
#endif

} // namespace

int main(int argc, char* argv[]) {
    (void)::umask(0077);
    (void)::setenv("LC_ALL", "C", 1);
    (void)std::setlocale(LC_ALL, "C");

    bool fork_daemon = false;
#ifdef COREFLOW_ENABLE_TEST_HOOKS
    SimLoopOptions sim_opts{};
    if (argc >= 2 && std::string_view(argv[1]) == "--sim-loop") {
        if (!parse_sim_loop_args(argc, argv, sim_opts)) {
            std::cerr << "Usage: coreflowd_sim --sim-loop --sysfs-root /tmp/... --procfs-root /tmp/... --state-dir /tmp/... [--config /tmp/...] [--start-ms <ms>]\n";
            return 2;
        }
        std::string sim_boot_id_path;
        if (!prepare_sim_boot_id_file(sim_opts.state_dir, sim_boot_id_path)) {
            std::cerr << "[CF-Sim] Unable to initialize isolated state directory: " << sim_opts.state_dir << "\n";
            return 1;
        }
        (void)::setenv("COREFLOW_TEST_STATE_DIR", sim_opts.state_dir.c_str(), 1);
        (void)::setenv("COREFLOW_STATE_DIR", sim_opts.state_dir.c_str(), 1);
        (void)::setenv("COREFLOW_TEST_BOOT_ID_PATH", sim_boot_id_path.c_str(), 1);
    } else
#endif
    if (argc >= 2 && std::string_view(argv[1]) == "--resolve-tamper") {
        if (argc != 4) {
            std::cerr << "Usage: coreflowd --resolve-tamper <node_path> <RESYNC|ENFORCE>\n";
            return 2;
        }
        return handle_resolve_tamper_cli(argv[2], argv[3]);
    } else if (argc >= 2 && std::string_view(argv[1]) == "--set-config") {
        if (argc < 3) {
            std::cerr << "Usage: coreflowd --set-config key=value [key=value ...]\n";
            return 2;
        }
        std::vector<std::pair<std::string, std::string>> updates;
        for (int i = 2; i < argc; ++i) {
            const std::string_view arg(argv[i]);
            const size_t eq = arg.find('=');
            if (eq == std::string_view::npos || eq == 0U) {
                std::cerr << "Invalid key=value argument: " << arg << "\n";
                return 2;
            }
            updates.emplace_back(
                DaemonConfig::trim(std::string(arg.substr(0, eq))),
                DaemonConfig::trim(std::string(arg.substr(eq + 1U))));
        }
        (void)ensure_secure_state_dir();
        const std::string conf_path = std::string(kStateDir) + "/coreflow.conf";
        if (!DaemonConfig::update_config_file(conf_path, updates)) {
            std::cerr << "Rejected or failed configuration update.\n";
            return 1;
        }
        const pid_t pid = daemon_pid();
        if (pid > 0) (void)::kill(pid, SIGHUP);
        return 0;
    } else if (argc == 2) {
        const std::string_view cmd(argv[1]);
        if (cmd == "--status") {
            const pid_t live = daemon_pid();
            if (live > 0 && print_live_status_snapshot(live)) return 0;
            print_readonly_status();
            return 0;
        }
        if (cmd == "--capabilities") {
            print_capabilities();
            return 0;
        }
        if (cmd == "--atlas") {
            print_atlas();
            return 0;
        }
        if (cmd == "--episodes") {
            print_episodes();
            return 0;
        }
        if (cmd == "--journal") {
            print_journal();
            return 0;
        }
        if (cmd == "--diag") {
            print_diag();
            return 0;
        }
        if (cmd == "--recover-only") {
            if (daemon_pid() > 0) return 0;
            return BaselineStore::instance().recover_pending() ? 0 : 1;
        }
        if (cmd == "--stop" || cmd == "--rollback-baseline") {
            return stop_daemon();
        }
        if (cmd == "--learning-skip") {
            (void)ensure_secure_state_dir();
            HardwareProbe probe_cli;
            const auto topo_cli = probe_cli.discover();
            const std::string rom_cli = v6::OemCollaborationMap::discover_rom_fingerprint("/proc");
            const bool ok = v6::SystemObservationLearner::write_skip_command(
                kStateDir, kVersion, topo_cli.kernel_version, rom_cli, epoch_now_ms());
            const pid_t pid = daemon_pid();
            if (pid > 0) (void)::kill(pid, SIGHUP);
            return ok ? 0 : 1;
        }
        if (cmd == "--learning-restart") {
            (void)ensure_secure_state_dir();
            HardwareProbe probe_cli;
            const auto topo_cli = probe_cli.discover();
            const std::string rom_cli = v6::OemCollaborationMap::discover_rom_fingerprint("/proc");
            const bool ok = v6::SystemObservationLearner::write_restart_command(
                kStateDir, kVersion, topo_cli.kernel_version, rom_cli, epoch_now_ms());
            const pid_t pid = daemon_pid();
            if (pid > 0) (void)::kill(pid, SIGHUP);
            return ok ? 0 : 1;
        }
        if (cmd == "--daemon" || cmd == "-d") {
            fork_daemon = true;
        } else {
            std::cerr << "Usage: coreflowd [--daemon|--status|--capabilities|--atlas|--episodes|--journal|--diag|--recover-only|--stop|--rollback-baseline|--learning-skip|--learning-restart|--set-config key=value ...|--resolve-tamper <node> <RESYNC|ENFORCE>]\n";
            return 2;
        }
    } else if (argc != 1) {
        std::cerr << "Usage: coreflowd [--daemon|--status|--capabilities|--atlas|--episodes|--journal|--diag|--recover-only|--stop|--rollback-baseline|--set-config key=value ...|--resolve-tamper <node> <RESYNC|ENFORCE>]\n";
        return 2;
    }

#ifdef COREFLOW_ENABLE_TEST_HOOKS
    const bool sim_mode = sim_opts.enabled;
    if (sim_mode) {
        (void)::setenv("COREFLOW_TEST_SKIP_FSYNC", "1", 1);
    }
    const std::string sysfs_root = sim_mode ? sim_opts.sysfs_root : std::string("/sys");
    const std::string procfs_root = sim_mode ? sim_opts.procfs_root : std::string("/proc");
    const std::string state_dir = sim_mode ? sim_opts.state_dir : std::string(kStateDir);
    const std::string sim_config_path = sim_mode ? sim_opts.config_path : std::string{};
    uint64_t virtual_clock_ms = sim_mode ? sim_opts.start_ms : 0ULL;
#else
    constexpr bool sim_mode = false;
    const std::string sysfs_root = "/sys";
    const std::string procfs_root = "/proc";
    const std::string state_dir = kStateDir;
    const std::string sim_config_path{};
    uint64_t virtual_clock_ms = 0ULL;
#endif

    UniqueFd pid_lock;
    if (!sim_mode) {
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

    const auto load_active_config = [&]() -> DaemonConfig {
        if (sim_mode) {
            if (!sim_config_path.empty()) {
                return DaemonConfig::load_from_file(sim_config_path);
            }
            return DaemonConfig{};
        }
        return DaemonConfig::load_best_available();
    };
    const auto clock_steady_ms = [&]() noexcept -> uint64_t {
        return sim_mode ? virtual_clock_ms : steady_now_ms();
    };
    const auto clock_epoch_ms = [&]() noexcept -> uint64_t {
        return sim_mode ? virtual_clock_ms : epoch_now_ms();
    };

    // CFAE System Framework / CoreFlow Engine v6.2.2 Runtime Composition
    DaemonConfig config = load_active_config();
    HardwareProbe probe(sysfs_root, procfs_root);
    HardwareTopology topo = probe.discover();
    ThermalMonitor thermal_mon(sysfs_root + "/class/thermal");
    NeuralPredictor neural(state_dir + "/models");
    CentralMutationCoordinator coordinator;
    HardwareLongevityManager longevity(coordinator, sysfs_root, procfs_root);

    ContextEngine context_engine(procfs_root);
    ThreadSchedulerActuator thread_scheduler(
        sim_mode
            ? ThreadSchedulerActuator::ApplierFn([](int32_t, uint32_t, uint32_t) noexcept { return 0; })
            : ThreadSchedulerActuator::ApplierFn{});
    (void)thread_scheduler.probe_support();
    const std::string rom_fp = v6::OemCollaborationMap::discover_rom_fingerprint(procfs_root);
    v6::OemCollaborationMap oem_map;
    oem_map.initialize(state_dir, topo.kernel_version, rom_fp);
    v6::CausalVerifier causal_verifier;
    causal_verifier.initialize(state_dir, topo.kernel_version, rom_fp);
    v6::EdpKneeCalibrator edp_calibrator;
    edp_calibrator.initialize(state_dir, topo.kernel_version, rom_fp);
    v6::SystemObservationLearner system_learner;
    const bool skip_initial_obs = sim_mode || (std::getenv("COREFLOW_SKIP_SYSTEM_LEARNING") != nullptr);
    system_learner.initialize(state_dir, kVersion, topo.kernel_version, rom_fp, clock_epoch_ms(), skip_initial_obs);
    v6::ChassisTempFuser chassis_fuser;
    StorageMemoryActuator storage_memory(baseline, procfs_root, &oem_map, &causal_verifier);
    ThermalEnvelopeActuator thermal_envelope(baseline, &oem_map, &causal_verifier);
    v6::SemanticKnobEngine semantic_knobs(baseline, oem_map, &coordinator, &causal_verifier);
    semantic_knobs.discover(topo, sysfs_root, procfs_root);
    v6::FramePacingSensor frame_pacing;
    frame_pacing.discover(sysfs_root, procfs_root, topo.vblank_irq_token);
    v6::GraphicsApiProbe graphics_probe(sysfs_root);
    graphics_probe.discover(topo.gpu.model);
    bool frame_pacing_quarantine_logged = false;
    v6::SchedstatSensor schedstat_sensor(procfs_root);
    v6::VmstatThrashingSensor vmstat_sensor(procfs_root);
    AndroidFrameEventBridge frame_bridge;
    v6::AppDnaStore app_dna;
    app_dna.initialize(state_dir);
    const std::string discovered_ime = ContextEngine::discover_active_ime_package();
    if (!discovered_ime.empty()) {
        context_engine.set_active_ime_package(discovered_ime);
        (void)app_dna.prune_package(discovered_ime);
    }
    (void)app_dna.prune_if([](std::string_view pkg) noexcept -> bool {
        return ContextEngine::is_system_launcher_package(pkg) ||
               ContextEngine::is_background_system_service(pkg);
    });
    (void)app_dna.prune_below_samples(v6::AppDnaStore::kMinSamplesForCommit);

    const auto apply_config_to_subsystems = [&]() {
        context_engine.set_profile(ContextEngine::parse_profile(config.profile));
        context_engine.set_app_rules(
            DaemonConfig::parse_package_list(config.gaming_apps),
            DaemonConfig::parse_package_list(config.excluded_apps),
            DaemonConfig::parse_package_list(config.smoothness_apps),
            DaemonConfig::parse_package_list(config.battery_apps));
        longevity.initialize({
            config.enable_battery_step_charging,
            config.enable_storage_burst,
            config.battery_step_temp_threshold,
            config.stepped_charge_current_ma,
            config.top_app_io_weight,
            config.background_io_weight});
    };
    apply_config_to_subsystems();

    const auto pid_target_pressure = [&config](bool generic_fallback) noexcept {
        if (!generic_fallback) return 70.0;
        const double rec = static_cast<double>(config.thermal_recover_celsius);
        const double trip = static_cast<double>(config.thermal_trip_celsius);
        const double span = std::max(1.0, trip - rec);
        const double norm = std::clamp((static_cast<double>(config.pid_target_celsius) - rec) / span, 0.0, 1.0);
        return std::clamp(65.0 + norm * 20.0, 0.0, 85.0);
    };
    bool pid_target_fallback = false;
    bool pid_initialized = false;
    auto pid_controller = engine::new_controller({
        config.pid_kp, config.pid_ki, config.pid_kd, pid_target_pressure(false)});

    EpollReactor reactor;
    NativeInputEventSource input_source(reactor);
    CpuUtilSampler cpu_sampler(procfs_root);
    RenderLoadSampler render_sampler(procfs_root);

    RuntimeStatusData live_status{};
    v6::DecisionJournal decision_journal{};
    live_status.running = true;
    live_status.pid = ::getpid();
    live_status.config = config;
    live_status.ctx.effective_profile = context_engine.profile();
    live_status.topo = topo;
    live_status.thread_stats = thread_scheduler.stats();
    live_status.battery = longevity.sample_battery_telemetry();
    live_status.low_battery_eco = compute_low_battery_eco(live_status.battery);
    live_status.frame_pacing_available = frame_pacing.verified();
    live_status.frame_pacing_verified = frame_pacing.verified();
    live_status.frame_pacing_source = frame_pacing.active_source().empty() ? "unavailable" : frame_pacing.active_source();
    live_status.app_dna_learned = app_dna.learned_count();
    live_status.app_dna_flush_count = app_dna.flush_count();
    live_status.app_dna_entries = app_dna.snapshot_entries();
    live_status.causal_domains = causal_verifier.snapshot_all();
    live_status.causal_effective_count = causal_verifier.effective_count();
    live_status.causal_bypassed_count = causal_verifier.bypassed_count();
    live_status.causal_flush_count = causal_verifier.flush_count();
    live_status.silicon_edp = edp_calibrator.snapshot();
    live_status.ai_backend = std::string(neural.last_prediction().backend);
    live_status.conflicting_modules_json = read_conflicting_modules_json();
    live_status.session.started_steady_ms = clock_steady_ms();

    // Pillar 1: Sovereign Tamper Guard event listener (DecisionJournal + circuit-breaker IPC broadcast)
    // One-off writes from OEM system daemons (e.g. perf-hal during app launch) are logged quietly in
    // DecisionJournal without spamming Android notifications; IPC alerts fire only on repeated
    // write-loop contention (circuit breaker open).
    std::unordered_map<std::string, uint64_t> last_tamper_ipc_ms;
    coordinator.set_tamper_listener([&](const TamperEvent& ev) {
        const auto slash = ev.node_path.find_last_of('/');
        const std::string leaf = slash != std::string::npos ? ev.node_path.substr(slash + 1U) : ev.node_path;
        decision_journal.record(
            clock_epoch_ms(),
            "sovereign",
            ev.circuit_open ? "TamperCircuitOpen" : "TamperBlocked",
            "Perubahan eksternal pada " + leaf + " (nilai=" + ev.observed_value +
                ", target=" + ev.expected_value + ")" +
                (ev.circuit_open ? " - Circuit breaker 30d aktif" : " - Dicatat & dikembalikan"),
            ev.circuit_open ? "quarantined" : (ev.reclaimed ? "reclaimed" : "failed"),
            live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        if (!sim_mode) {
            emit_log(true, "[CFAE][SovereignGuard] External write on " + ev.node_path +
                     " (observed=" + ev.observed_value + ", enforced=" + ev.expected_value +
                     ", reclaimed=" + (ev.reclaimed ? "yes" : "no") +
                     ", breaker=" + (ev.circuit_open ? "OPEN" : "closed") + ")");
        }
        if (!ev.circuit_open || sim_mode) {
            return;
        }
        const uint64_t now_ipc = clock_steady_ms();
        const auto it = last_tamper_ipc_ms.find(ev.node_path);
        if (it == last_tamper_ipc_ms.end() || now_ipc >= it->second + 30'000ULL) {
            last_tamper_ipc_ms[ev.node_path] = now_ipc;
            dispatch_tamper_broadcast(ev);
        }
    });

    v6::BootCalmSanctuary boot_calm;
    const double init_uptime_sec = v6::BootCalmSanctuary::read_kernel_uptime_sec(procfs_root);
    boot_calm.initialize(init_uptime_sec, live_status.session.started_steady_ms);
    bool last_screen_off = probe.is_screen_off(topo);
    v6::BootCalmDecision boot_dec = boot_calm.evaluate({
        .kernel_uptime_sec = init_uptime_sec,
        .now_ms = live_status.session.started_steady_ms,
        .screen_off = last_screen_off,
        .thermal_guard = false,
        .cpu_util_pct = 0.0,
        .io_psi_pct = 0.0,
        .soc_temp_c = -1.0,
        .thermal_velocity_cpm = 0.0,
        .touch_active = false,
        .real_foreground_app = false,
    });
    live_status.boot_settle_active = boot_dec.boot_settle_active;
    live_status.boot_settle_duration_sec = boot_dec.settle_duration_sec;
    live_status.system_learning = system_learner.snapshot();
    live_status.boot_settle_exit_reason = boot_dec.exit_reason;
    live_status.boot_ramp_progress = boot_dec.ramp_alpha;
    live_status.autonomous_regime = compute_autonomous_regime(live_status);
    bool prev_bypass_active = false;
    size_t prev_contended_count = 0U;
    ForegroundAppInfo last_fg{};
    MemorySnapshot last_mem_snap = probe.read_memory_snapshot();
    live_status.memory = last_mem_snap;
    decision_journal.record(
        clock_epoch_ms(), "context", "Boot",
        boot_dec.boot_settle_active
            ? "CFAE System Framework v6.2.2 initialized in BOOT_SETTLE sanctuary (Zero-Profile Autonomous)"
            : "CFAE System Framework v6.2.2 initialized (Zero-Profile Autonomous)",
        "verified", -1.0, 0.0, 1.0);
    live_status.episodes = decision_journal.recent(16U);
    uint64_t last_sysfs_active_ms = 0U;
    uint64_t last_state_persist_ms = 0U;
    uint64_t last_jank_episode_ms = 0U;
    uint64_t last_touch_event_ms = 0U;
    uint64_t last_awake_activity_ms = 0U;
    uint32_t thermal_stale_ticks = 0U;
    std::string pending_preload_pkg;
    uint64_t pending_preload_since_ms = 0U;
    bool pending_preload_committed = false;

    const auto current_time_bucket = [&]() noexcept -> uint8_t {
        const uint64_t epoch_sec = clock_epoch_ms() / 1000ULL;
        const std::time_t tt = static_cast<std::time_t>(epoch_sec);
        std::tm local_tm{};
        if (::localtime_r(&tt, &local_tm) == nullptr) return 2U;
        const int hr = local_tm.tm_hour;
        if (hr < 6) return 0U;   // night (00-05)
        if (hr < 12) return 1U;  // morning (06-11)
        if (hr < 18) return 2U;  // afternoon (12-17)
        return 3U;               // evening (18-23)
    };
    const auto time_bucket_name = [](uint8_t b) noexcept -> const char* {
        switch (b & 3U) {
            case 0U: return "night";
            case 1U: return "morning";
            case 2U: return "afternoon";
            default: return "evening";
        }
    };
    const auto is_preloader_utility_pkg = [](std::string_view pkg) noexcept -> bool {
        if (pkg.empty()) return true;
        if (ContextEngine::is_system_launcher_package(pkg) ||
            ContextEngine::is_background_system_service(pkg)) {
            return true;
        }
        return pkg == "com.android.quicksearchbox" ||
               pkg == "com.google.android.googlequicksearchbox" ||
               pkg == "com.miui.home" ||
               pkg == "com.android.settings";
    };
    const auto is_jank_corroborated = [&](uint64_t now_ms) noexcept -> bool {
        if (live_status.ctx.mode == ContextMode::Gaming || last_fg.has_game_thread) {
            return true;
        }
        const bool recent_touch = (last_touch_event_ms > 0U && now_ms >= last_touch_event_ms &&
                                   (now_ms - last_touch_event_ms) <= 2500ULL);
        return recent_touch ||
               live_status.gpu_busy_pct.value_or(0.0) >= 25.0 ||
               live_status.cpu_util_pct >= 35.0 ||
               live_status.runqueue_delay_ms >= 2.0 ||
               live_status.starvation_pressure >= 0.15;
    };

    (void)frame_bridge.start([&](const FrameEvent& ev) {
        if (boot_dec.boot_settle_active || system_learner.is_observing() || config.inspection_mode) {
            return;
        }
        if (ev.kind != FrameEventKind::FrameTimelineWindow || ev.frame_count == 0U || ev.missed_frames == 0U) {
            return;
        }
        if (ev.missed_frames * 100ULL >= ev.frame_count * 8ULL) {
            const uint64_t now_ms = clock_steady_ms();
            if (!is_jank_corroborated(now_ms)) {
                return; // Multi-Sensor Adaptive Jank Fusion: ignore uncorroborated LTPO idle FPS dips
            }
            if (last_jank_episode_ms == 0U || now_ms >= last_jank_episode_ms + 15'000ULL) {
                last_jank_episode_ms = now_ms;
                const uint64_t pct = (ev.missed_frames * 100ULL) / ev.frame_count;
                decision_journal.record(
                    clock_epoch_ms(), "uclamp", "FrameJankRescue",
                    "Detected " + std::to_string(pct) + "% frame drop (" +
                        (frame_pacing.active_source().empty() ? std::string("display") : frame_pacing.active_source()) +
                        "); elevating per-TID floor",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
        }
    });
    auto last_thermal_tick = std::chrono::steady_clock::now();

    const auto build_sysfs_ctx = [&](const ContextDecision& raw, uint64_t now_ms, const ForegroundAppInfo& fg) noexcept {
        ContextDecision out = raw;
        // Only prefetch assets for real visible UI apps (never system launchers already resident in RAM).
        if (fg.critical_tids.size() <= 1U || ContextEngine::is_system_launcher_package(fg.package_name)) {
            out.newly_launched_app = false;
        }
        // Anti-flap hysteresis for disk-journaled sysfs actuators: hold Interactive for 3s
        // before relaxing to Efficiency so typing/scrolling does not thrash CFJ4 nodes.
        if (raw.mode == ContextMode::Interactive || raw.mode == ContextMode::LaunchBurst ||
            raw.mode == ContextMode::Gaming) {
            last_sysfs_active_ms = now_ms;
        } else if (raw.mode == ContextMode::Efficiency && last_sysfs_active_ms > 0U &&
                   now_ms >= last_sysfs_active_ms && now_ms - last_sysfs_active_ms < 3000ULL) {
            out.mode = ContextMode::Interactive;
        }
        return out;
    };

    auto thermal_trend = engine::new_thermal_trend_analyzer();
    auto thermal_model = engine::new_thermal_model_estimator();
    double thermal_trend_ewma_c = -1.0;
    double closed_loop_power_ewma_w = -1.0;
    double closed_loop_scale_ewma = 1.0;
    double model_conf_ewma = 0.0;
    double model_r_ewma = -1.0;
    double model_tau_ewma = -1.0;
    double model_ta_ewma = -1.0;
    bool model_ewma_init = false;
    double edp_alpha_ewma = v6::EdpKneeCalibrator::kDefaultExponent;
    double edp_knee_ewma = 0.78;
    double edp_blend_ewma = 0.0;
    double edp_obs_scale_ewma = -1.0;
    double edp_obs_power_ewma = -1.0;
    uint32_t edp_steady_streak = 0U;
    int last_scale_dir = 0;
    auto preloader = engine::new_app_preloader();
    std::unordered_map<uint64_t, std::string> preloader_pkg_map;
    load_preloader_state(*preloader, preloader_pkg_map, state_dir);
    bool preloader_dirty = false;
    const auto hash_pkg_fnv1a = [](std::string_view pkg) noexcept -> uint64_t {
        if (pkg.empty()) return 0ULL;
        uint64_t h = 14695981039346656037ULL;
        for (const unsigned char c : pkg) {
            h ^= static_cast<uint64_t>(c);
            h *= 1099511628211ULL;
        }
        return h == 0ULL ? 1ULL : h;
    };
    const auto record_preloader_launch = [&](const std::string& pkg) {
        if (pkg.empty() || is_preloader_utility_pkg(pkg)) return;
        const uint64_t h = hash_pkg_fnv1a(pkg);
        if (preloader_pkg_map.size() >= 64U && !preloader_pkg_map.contains(h)) {
            preloader_pkg_map.erase(preloader_pkg_map.begin());
        }
        preloader_pkg_map[h] = pkg;
        const uint8_t bucket = current_time_bucket();
        preloader->record_launch_bucketed(h, bucket);
        live_status.preloader_bucket = time_bucket_name(bucket);
        preloader_dirty = true;
    };
    const auto build_fg_chain_tids = [&](const ForegroundAppInfo& fg, bool camera_active, uint64_t now_ms_override = 0U) {
        auto tids = fg.critical_tids;
        if (camera_active && config.enable_camera_boost) {
            const auto cam_tids = context_engine.resolve_camera_hal_tids(now_ms_override);
            tids.insert(tids.end(), cam_tids.begin(), cam_tids.end());
        }
        return tids;
    };

    auto to_dna_signature = [](AppEngineClass cls) noexcept -> v6::EngineSignature {
        return cls == AppEngineClass::HeavyGame3D
            ? v6::EngineSignature::HeavyGame3D
            : v6::EngineSignature::StandardUi;
    };

    // Feed-Forward Pre-Emptive Cancel & Coupled Multi-Domain Symbiotic Orchestrator state
    uint64_t feedforward_freeze_until_ms = 0U;
    double prev_gpu_busy_ff = -1.0;
    double prev_cpu_psi_ff = -1.0;
    double prev_io_psi_ff = -1.0;
    engine::SymbioticPlan symbiotic_plan{0, 0.0, 1.0, 0.65, false, false, false, 1.0, 1.0, 0.0, 0};
    uint8_t prev_symbiotic_regime = 0U;
    uint64_t last_symbiotic_episode_ms = 0U;

    const auto build_thread_demand = [&](uint64_t now_ms) noexcept {
        ThreadDemandContext d{};
        d.little_capacity = topo.little_capacity;
        d.mid_capacity = topo.mid_capacity;
        d.big_capacity = topo.big_capacity;
        d.refresh_hz = topo.refresh_hz;
        d.cpu_psi = live_status.cpu_psi.value_or(0.0);
        d.gpu_busy_pct = live_status.gpu_busy_pct.value_or(0.0);
        d.render_pressure = live_status.render_pressure;
        d.thermal_velocity_cpm = live_status.thermal_velocity_cpm;
        d.jank_ratio = live_status.jank_ratio;
        d.app_uclamp_bias = live_status.active_app_bias;
        d.feedforward_freeze = (now_ms <= feedforward_freeze_until_ms) ||
                               (live_status.ctx.touch_hold_remaining_ms > 0U);
        d.symbiotic_cpu_scale = std::clamp(symbiotic_plan.cpu_uclamp_scale * boot_dec.ramp_uclamp_scale, 0.88, 1.10);
        d.helper_uclamp_ratio = symbiotic_plan.helper_uclamp_ratio;
        d.starvation_pressure = live_status.starvation_pressure;
        d.p99_deadline_util = live_status.p99_available ? live_status.p99_deadline_util : -1.0;
        d.edp_knee_scale = (edp_blend_ewma > 0.001) ? edp_knee_ewma : 0.0;
        d.edp_blend = edp_blend_ewma;
        return d;
    };
    const auto build_storage_telemetry = [&](const MemorySnapshot& mem) noexcept {
        StorageMemoryTelemetry t{};
        t.io_psi = live_status.io_psi.value_or(0.0);
        t.mem_psi = live_status.mem_psi.value_or(0.0);
        t.cpu_psi = live_status.cpu_psi.value_or(0.0);
        t.memory = mem;
        t.io_supply_boost = symbiotic_plan.io_supply_boost || symbiotic_plan.boost_gpu_memory_supply;
        t.capacity_scale = live_status.capacity_scale;
        t.thermal_guard = live_status.thermal_guard;
        t.low_battery_eco = live_status.low_battery_eco;
        t.thrashing_pressure = live_status.thrashing_pressure;
        t.refault_file_per_sec = live_status.refault_file_per_sec;
        t.direct_reclaim_per_sec = live_status.direct_reclaim_per_sec;
        t.pswpin_per_sec = live_status.pswpin_per_sec;
        t.direct_reclaim_storm = live_status.direct_reclaim_storm;
        t.starvation_pressure = live_status.starvation_pressure;
        return t;
    };
    const auto build_symbiotic_hints = [&]() noexcept {
        v6::SymbioticHints h{};
        h.boost_gpu_memory_supply = symbiotic_plan.boost_gpu_memory_supply;
        h.encourage_cluster_spread = symbiotic_plan.encourage_cluster_spread;
        h.memory_bus_scale = symbiotic_plan.memory_bus_scale;
        h.scheduler_responsiveness_scale = symbiotic_plan.scheduler_responsiveness_scale;
        h.thermal_stepdown_lead = symbiotic_plan.thermal_stepdown_lead;
        return h;
    };
    const auto is_passive_media_only = [&](const ContextDecision& ctx) noexcept {
        return ctx.mode == ContextMode::Interactive &&
               ctx.media_pipeline_active &&
               !ctx.camera_boost_active &&
               ctx.touch_hold_remaining_ms == 0U &&
               live_status.render_pressure < 0.35 &&
               live_status.cpu_psi.value_or(0.0) < 12.0 &&
               live_status.gpu_busy_pct.value_or(0.0) < 25.0;
    };
    const auto build_envelope_telemetry = [&]() noexcept {
        EnvelopeTelemetry e{};
        e.cpu_psi = live_status.cpu_psi.value_or(0.0);
        e.gpu_busy_pct = live_status.gpu_busy_pct.value_or(0.0);
        e.render_pressure = live_status.render_pressure;
        e.passive_media_only = is_passive_media_only(live_status.ctx);
        e.scheduler_responsiveness_scale = symbiotic_plan.scheduler_responsiveness_scale;
        e.thermal_stepdown_lead = symbiotic_plan.thermal_stepdown_lead;
        e.jank_ratio = live_status.jank_ratio;
        e.low_battery_eco = live_status.low_battery_eco;
        return e;
    };

    const auto collect_semantic_leaves = [&]() {
        std::vector<std::string> leaves;
        for (const auto& k : semantic_knobs.knobs()) {
            if (std::find(leaves.begin(), leaves.end(), k.leaf) == leaves.end()) {
                leaves.push_back(k.leaf);
            }
        }
        return leaves;
    };
    live_status.semantic_stats = semantic_knobs.stats();
    live_status.semantic_knob_leaves = collect_semantic_leaves();
    live_status.oem_yielded_paths = oem_map.permanently_yielded_paths();
    uint64_t last_refresh_check_ms = 0U;

    const auto collect_contended_paths = [&](uint64_t now_ms) {
        return oem_map.active_contended_paths(now_ms);
    };

    const std::string live_status_dir = resolve_live_status_dir(state_dir);
    int fg_timer_fd = -1;
    int thermal_timer_fd = -1;
    bool timers_in_screen_off = false;
    bool awake_idle_cool_active = false;
    bool active_fg_idle_cool = false;
    uint32_t active_thermal_interval_ms = 0U;
    uint64_t last_status_write_ms = 0U;
    ContextMode prev_published_mode = live_status.ctx.mode;
    bool prev_published_guard = live_status.thermal_guard;
    bool prev_published_emergency = live_status.thermal_emergency;
    bool prev_published_bypass = false;

    const auto update_timer_cadence = [&](bool is_screen_off, bool charging_or_warm,
                                          bool fire_fg_now, bool fire_thermal_now,
                                          bool awake_idle_cool = false) {
        if (sim_mode) return;
        const bool obs_mode = system_learner.is_observing();
        const uint32_t base_ms = std::clamp(config.temp_monitor_interval_ms, 1000u, 60000u);
        const uint32_t target_thermal_ms = is_screen_off
            ? std::max(base_ms, charging_or_warm ? 4000u : 10000u)
            : (awake_idle_cool
                   ? std::max(base_ms, 3000u)
                   : (obs_mode ? std::max(base_ms, 2000u) : base_ms));
        const bool target_fg_idle_cool = !is_screen_off && (awake_idle_cool || obs_mode);
        live_status.awake_cadence_hz = target_thermal_ms > 0u
            ? (1000.0 / static_cast<double>(target_thermal_ms))
            : 1.0;
        if (!fire_fg_now && !fire_thermal_now &&
            is_screen_off == timers_in_screen_off &&
            target_thermal_ms == active_thermal_interval_ms &&
            target_fg_idle_cool == active_fg_idle_cool) {
            return;
        }
        timers_in_screen_off = is_screen_off;
        active_thermal_interval_ms = target_thermal_ms;
        active_fg_idle_cool = target_fg_idle_cool;
        if (fg_timer_fd >= 0) {
            itimerspec fts{};
            if (!is_screen_off) {
                if (obs_mode) {
                    fts.it_interval.tv_sec = 1;
                    fts.it_interval.tv_nsec = 0;
                    fts.it_value.tv_sec = fire_fg_now ? 0 : 1;
                    fts.it_value.tv_nsec = fire_fg_now ? 50'000'000L : 0;
                } else {
                    const long fg_ns = awake_idle_cool ? 500'000'000L : 200'000'000L;
                    fts.it_interval.tv_sec = 0;
                    fts.it_interval.tv_nsec = fg_ns;
                    fts.it_value.tv_sec = 0;
                    fts.it_value.tv_nsec = fire_fg_now ? 50'000'000L : fg_ns;
                }
            }
            (void)::timerfd_settime(fg_timer_fd, 0, &fts, nullptr);
        }
        if (thermal_timer_fd >= 0) {
            itimerspec tts{};
            tts.it_interval.tv_sec = target_thermal_ms / 1000u;
            tts.it_interval.tv_nsec = (target_thermal_ms % 1000u) * 1'000'000L;
            if (fire_thermal_now) {
                tts.it_value.tv_sec = 0;
                tts.it_value.tv_nsec = 50'000'000L;
            } else {
                tts.it_value = tts.it_interval;
            }
            (void)::timerfd_settime(thermal_timer_fd, 0, &tts, nullptr);
        }
    };

    const auto handle_touch = [&](uint64_t now_ms) {
        if (config.inspection_mode || live_status.thermal_emergency) return;
        last_touch_event_ms = now_ms;
        last_awake_activity_ms = now_ms;
        awake_idle_cool_active = false;
        if (last_screen_off) {
            last_screen_off = probe.is_screen_off(topo);
            if (last_screen_off) return;
            // Instant wake-up: re-arm 200 ms foreground timer and base thermal timer within 50 ms.
            update_timer_cadence(false, false, true, true, false);
        } else if (active_fg_idle_cool || active_thermal_interval_ms > std::clamp(config.temp_monitor_interval_ms, 1000u, 60000u)) {
            // Instant <5ms snap-back from 0.33 Hz awake-idle cadence to active 200 ms foreground cadence on touch.
            update_timer_cadence(false, false, true, false, false);
        }
        const uint64_t ctx_clock_override = sim_mode ? now_ms : 0ULL;
        feedforward_freeze_until_ms = std::max<uint64_t>(feedforward_freeze_until_ms, now_ms + uint64_t{700});
        context_engine.notify_touch(now_ms);
        if (system_learner.is_observing()) {
            return;
        }
        if (boot_dec.boot_settle_active) {
            // Touch-Aware Soft Bypass during BOOT_SETTLE: light per-TID UI/SF UClamp ONLY for real apps
            // (never system launchers), keeping 0 sysfs writes and 0 storage preread.
            const bool real_app = !last_fg.package_name.empty() &&
                                  !ContextEngine::is_system_launcher_package(last_fg.package_name);
            if (real_app && !live_status.thermal_guard && !live_status.ctx.app_excluded) {
                const auto sf_tids = context_engine.resolve_surfaceflinger_tids(ctx_clock_override);
                ThreadDemandContext soft_demand = build_thread_demand(now_ms);
                soft_demand.symbiotic_cpu_scale = 0.88;
                thread_scheduler.apply(
                    ContextMode::Interactive, live_status.ctx.effective_profile,
                    live_status.capacity_scale, live_status.thermal_guard,
                    config.enable_frame_smoothness, sf_tids, last_fg.critical_tids,
                    soft_demand, {});
                live_status.thread_stats = thread_scheduler.stats();
            }
            return;
        }
        if (live_status.ctx.mode == ContextMode::Efficiency && !live_status.ctx.app_excluded) {
            ContextSignalInput sig{};
            sig.now_ms = now_ms;
            sig.screen_off = false;
            sig.thermal_guard = live_status.thermal_guard;
            sig.cpu_util_pct = live_status.cpu_util_pct;
            sig.gpu_busy_pct = live_status.gpu_busy_pct;
            sig.foreground_pid = last_fg.pid;
            sig.foreground_package = last_fg.package_name;
            sig.has_game_thread = last_fg.has_game_thread;
            sig.is_camera_app = config.enable_camera_boost && last_fg.is_camera_app;
            sig.has_media_thread = last_fg.has_media_thread;
            sig.refresh_hz = topo.refresh_hz;
            sig.low_battery_eco = live_status.low_battery_eco;
            live_status.ctx = context_engine.evaluate(sig);
            live_status.autonomous_regime = compute_autonomous_regime(live_status);
            const auto sf_tids = context_engine.resolve_surfaceflinger_tids(ctx_clock_override);
            const auto chain_tids = build_fg_chain_tids(last_fg, live_status.ctx.camera_boost_active, ctx_clock_override);
            thread_scheduler.apply(
                live_status.ctx.mode, live_status.ctx.effective_profile,
                live_status.capacity_scale, live_status.thermal_guard,
                config.enable_frame_smoothness, sf_tids, chain_tids,
                build_thread_demand(now_ms), last_fg.helper_tids);
            live_status.thread_stats = thread_scheduler.stats();
        }
    };

    const auto handle_config_reload = [&](uint64_t) {
        thread_scheduler.reset_all();
        semantic_knobs.rollback_all();
        longevity.restore_oem_baseline();
        prev_bypass_active = false;
        (void)baseline.rollback_all();
        oem_map.reset_transient_cooldowns();
        storage_memory.reset_contention();
        thermal_envelope.reset_contention();
        config = load_active_config();
        topo = probe.discover();
        frame_pacing.discover(sysfs_root, procfs_root, topo.vblank_irq_token);
        frame_pacing_quarantine_logged = false;
        semantic_knobs.discover(topo, sysfs_root, procfs_root);
        apply_config_to_subsystems();
        pid_initialized = false;
        last_scale_dir = 0;
        pid_controller = engine::new_controller({
            config.pid_kp, config.pid_ki, config.pid_kd, pid_target_pressure(pid_target_fallback)});
        live_status.config = config;
        live_status.topo = topo;
        live_status.frame_pacing_available = frame_pacing.verified();
        live_status.frame_pacing_verified = frame_pacing.verified();
        live_status.frame_pacing_source = frame_pacing.active_source().empty() ? "unavailable" : frame_pacing.active_source();
        live_status.semantic_stats = semantic_knobs.stats();
        live_status.semantic_knob_leaves = collect_semantic_leaves();
        live_status.oem_yielded_paths = oem_map.permanently_yielded_paths();
        system_learner.reload_from_disk(kVersion, topo.kernel_version, rom_fp, clock_epoch_ms());
        live_status.system_learning = system_learner.snapshot();
        if (system_learner.is_observing()) {
            thread_scheduler.reset_all();
            (void)baseline.rollback_all();
        }
        live_status.ctx.effective_profile = context_engine.profile();
        live_status.autonomous_regime = compute_autonomous_regime(live_status);
        if (!sim_mode) {
            active_thermal_interval_ms = 0U;
            // Fire the first post-reload actuation tick promptly (50 ms) so new settings apply immediately.
            update_timer_cadence(
                last_screen_off,
                live_status.battery.charging || live_status.thermal_guard,
                !last_screen_off,
                true);
            emit_log(false, std::string("[CoreFlow] Configuration reloaded (mode=autonomous, paused=") +
                     (config.inspection_mode ? "yes" : "no") + ").");
        }
        decision_journal.record(
            clock_epoch_ms(), "context", "ConfigReload",
            config.inspection_mode ? "Paused (OEM A/B inspection mode)"
                                   : (std::string("Zero-Profile Autonomous") +
                                      (config.bypass_charging ? " · Bypass ON" : "")),
            "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        live_status.episodes = decision_journal.recent(16U);
        if (!sim_mode) {
            (void)write_status_snapshot(build_status_json(live_status), live_status_dir);
        }
    };

    // Main control path (default 1000 ms): Thermal + PSI + Online RLS/MLP + Rust PID + Dual-Timescale Equilibrium + Orthogonal Symbiotic Orchestrator
    const auto run_control_tick = [&](uint64_t now_ms, double elapsed) {
        if (now_ms >= live_status.session.started_steady_ms) {
            live_status.session.uptime_sec = (now_ms - live_status.session.started_steady_ms) / 1000ULL;
        }

        const auto tb = thermal_mon.sample_bundle(true, sim_mode ? (now_ms * 1'000'000ULL) : 0ULL);
        auto thermal = tb.assessment;
        const float soc_temp = tb.composite_celsius;
        const float batt_temp = tb.battery_celsius;
        double skin_temp = -1.0;
        for (const auto& r : tb.assessment.readings) {
            if (r.valid && r.category == 3 && std::isfinite(r.celsius) && r.celsius > 0.0f && r.celsius < 100.0f) {
                skin_temp = std::max(skin_temp, static_cast<double>(r.celsius));
            }
        }

        if (!thermal.available && (tb.profile.total_valid_sensors > 0 || soc_temp >= 0.0f || skin_temp > 0.0 || batt_temp > 0.0f)) {
            const auto fallback = evaluate_generic_thermal_fallback({
                .soc_temp_celsius = soc_temp,
                .skin_temp_celsius = skin_temp > 0.0 ? static_cast<float>(skin_temp) : tb.skin_celsius,
                .battery_temp_celsius = batt_temp,
                .chassis_recover_celsius = config.thermal_recover_celsius,
                .chassis_trip_celsius = config.thermal_trip_celsius,
                .emergency_margin_celsius = config.thermal_emergency_margin_celsius,
            });
            if (fallback.available) {
                thermal.available = fallback.available;
                thermal.fallback_active = fallback.fallback_active;
                thermal.pressure = fallback.pressure;
                thermal.source = fallback.source;
                thermal.sensor = fallback.sensor;
                thermal.emergency = fallback.emergency;
            }
        }
        if (!pid_initialized || pid_target_fallback != thermal.fallback_active) {
            pid_target_fallback = thermal.fallback_active;
            pid_controller = engine::new_controller({
                config.pid_kp, config.pid_ki, config.pid_kd, pid_target_pressure(pid_target_fallback)});
            pid_initialized = true;
        }

        const bool prev_screen_off = last_screen_off;
        const bool screen_off = probe.is_screen_off(topo);
        last_screen_off = screen_off;
        if (!screen_off && (last_refresh_check_ms == 0U || now_ms >= last_refresh_check_ms + 5000ULL)) {
            last_refresh_check_ms = now_ms;
            if (const auto live_hz = probe.read_live_refresh_hz(topo)) {
                topo.refresh_hz = *live_hz;
                live_status.topo.refresh_hz = *live_hz;
            }
        }
        const double cpu_util = cpu_sampler.sample();
        const auto gpu_busy = screen_off ? std::optional<double>{} : probe.read_gpu_busy_pct(topo);
        const auto cpu_psi = probe.read_psi_avg10("cpu");
        const auto mem_psi = probe.read_psi_avg10("memory");
        const auto io_psi = probe.read_psi_avg10("io");
        last_mem_snap = probe.read_memory_snapshot();

        // Feed-Forward Pre-Emptive Cancel detector:
        // Arm a 700ms UClamp-trim freeze when d(GPU)/dt >= 25%/s or sudden Linux PSI stall spike occurs.
        if (!screen_off) {
            bool transient_spike = false;
            if (gpu_busy.has_value() && std::isfinite(*gpu_busy)) {
                if (prev_gpu_busy_ff >= 0.0) {
                    const double d_gpu_dt = (*gpu_busy - prev_gpu_busy_ff) / elapsed;
                    if (d_gpu_dt >= 25.0 || (*gpu_busy - prev_gpu_busy_ff) >= 18.0) {
                        transient_spike = true;
                    }
                }
                prev_gpu_busy_ff = *gpu_busy;
            }
            if (cpu_psi.has_value() && std::isfinite(*cpu_psi)) {
                if (prev_cpu_psi_ff >= 0.0 && (*cpu_psi - prev_cpu_psi_ff) >= 6.0) {
                    transient_spike = true;
                }
                prev_cpu_psi_ff = *cpu_psi;
            }
            if (io_psi.has_value() && std::isfinite(*io_psi)) {
                if (prev_io_psi_ff >= 0.0 && (*io_psi - prev_io_psi_ff) >= 8.0) {
                    transient_spike = true;
                }
                prev_io_psi_ff = *io_psi;
            }
            if (transient_spike) {
                feedforward_freeze_until_ms = std::max<uint64_t>(feedforward_freeze_until_ms, now_ms + uint64_t{700});
            }
        } else {
            prev_gpu_busy_ff = -1.0;
            prev_cpu_psi_ff = -1.0;
            prev_io_psi_ff = -1.0;
        }

        live_status.soc_temp = soc_temp;
        live_status.battery_temp = batt_temp;
        live_status.thermal_pressure = thermal.pressure;
        live_status.thermal_source = thermal.source;
        live_status.thermal_zones = collect_thermal_zones(tb);
        live_status.cpu_util_pct = cpu_util;
        live_status.gpu_busy_pct = gpu_busy;
        live_status.cpu_psi = cpu_psi;
        live_status.mem_psi = mem_psi;
        live_status.io_psi = io_psi;
        live_status.memory = last_mem_snap;
        live_status.cluster_cur_khz.clear();
        if (!screen_off) {
            live_status.cluster_cur_khz.reserve(topo.cpu_clusters.size());
            for (const auto& c : topo.cpu_clusters) {
                live_status.cluster_cur_khz.push_back(probe.read_cluster_cur_freq_khz(c).value_or(0U));
            }
        }

        if (std::isfinite(soc_temp) && soc_temp > 0.0f) {
            ++live_status.session.temp_samples;
            live_status.session.temp_sum_celsius += static_cast<double>(soc_temp);
            if (live_status.session.peak_soc_temp_celsius < 0.0 ||
                static_cast<double>(soc_temp) > live_status.session.peak_soc_temp_celsius) {
                live_status.session.peak_soc_temp_celsius = static_cast<double>(soc_temp);
            }
        }

        // Zero-DC-bias complementary chassis fuser: smoothly interpolates 1°C integer battery sensors
        // using fine skin / board_average (xo-therm / ap_therm) AC detail without altering DC truth.
        // Hard thermal safety cutoffs (>= 44C guard, >= 58C emergency) & batteryTemp stay on raw batt_temp.
        const double fused_chassis_c = chassis_fuser.update(
            static_cast<double>(batt_temp),
            skin_temp,
            static_cast<double>(tb.profile.board_average),
            elapsed);
        live_status.thermal_chassis_fused = chassis_fuser.fused_active();
        live_status.thermal_battery_coarse_1c = chassis_fuser.battery_coarse_1c();

        const auto record_history_and_publish = [&](bool refresh_battery) {
            if (refresh_battery) {
                live_status.battery = longevity.sample_battery_telemetry();
            }
            live_status.low_battery_eco = compute_low_battery_eco(live_status.battery);
            live_status.autonomous_regime = compute_autonomous_regime(live_status);
            live_status.app_dna_entries = app_dna.snapshot_entries();
            live_status.contended_paths = collect_contended_paths(now_ms);
            live_status.oem_yielded_paths = oem_map.permanently_yielded_paths();
            if (live_status.contended_paths.size() > prev_contended_count) {
                std::string node_label = std::to_string(live_status.contended_paths.size()) + " sysfs node(s)";
                if (!live_status.contended_paths.empty()) {
                    const auto& first_path = live_status.contended_paths.front();
                    const auto slash = first_path.find_last_of('/');
                    const std::string leaf = slash != std::string::npos ? first_path.substr(slash + 1U) : first_path;
                    if (!leaf.empty()) {
                        node_label = live_status.contended_paths.size() == 1U
                            ? leaf
                            : (leaf + " +" + std::to_string(live_status.contended_paths.size() - 1U));
                    }
                }
                decision_journal.record(
                    clock_epoch_ms(), "thermal", "OEMContention",
                    "Yielded " + node_label + " to OEM cooldown",
                    "oem_yield", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            } else if (live_status.contended_paths.empty() && prev_contended_count > 0U) {
                decision_journal.record(
                    clock_epoch_ms(), "thermal", "OEMRecovery",
                    "Re-acquired full sysfs ownership after cooldown",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            prev_contended_count = live_status.contended_paths.size();
            const size_t active_nodes = baseline.modified_node_count();
            live_status.baseline_nodes = active_nodes;
            live_status.recovery_pending = active_nodes > 0U;
            live_status.locked_nodes = baseline.locked_node_count();
            live_status.quarantined_nodes = coordinator.quarantined_node_count(now_ms);
            live_status.total_tamper_events = coordinator.total_tamper_events();
            live_status.tamper_events = coordinator.recent_tamper_events(12U);
            live_status.symbiotic_regime = symbiotic_plan.regime;
            live_status.memory_bus_scale = symbiotic_plan.memory_bus_scale;
            live_status.scheduler_responsiveness_scale = symbiotic_plan.scheduler_responsiveness_scale;
            live_status.thermal_stepdown_lead = symbiotic_plan.thermal_stepdown_lead;
            live_status.coupling_mask = symbiotic_plan.coupling_mask;
            live_status.app_dna_flush_count = app_dna.flush_count();
            live_status.causal_domains = causal_verifier.snapshot_all();
            live_status.causal_effective_count = causal_verifier.effective_count();
            live_status.causal_bypassed_count = causal_verifier.bypassed_count();
            live_status.causal_flush_count = causal_verifier.flush_count();
            live_status.episodes = decision_journal.recent(16U);
            ++live_status.session.scale_samples;
            live_status.session.scale_sum += live_status.capacity_scale;
            const uint64_t sample_ts = clock_epoch_ms();
            live_status.history.push_back(HistoryPoint{
                .ts_ms = sample_ts,
                .soc_temp = soc_temp >= 0.0f ? static_cast<double>(soc_temp) : -1.0,
                .thermal_pressure = thermal.pressure,
                .cpu_util_pct = cpu_util,
                .capacity_scale = live_status.capacity_scale,
                .mode = live_status.thermal_emergency ? "THERMAL_EMERGENCY"
                        : live_status.thermal_guard ? "THERMAL_GUARD"
                        : live_status.boot_settle_active ? "BOOT_SETTLE"
                        : ContextEngine::mode_name(live_status.ctx.mode),
            });
            if (live_status.history.size() > 60U) {
                live_status.history.erase(live_status.history.begin());
            }
            // Compute jitter-free thermal rise/cool velocity (°C/min) via Rust OLS ring buffer
            // using monotonic steady_clock timestamps and an EWMA-damped composite chassis+die
            // temperature (tau = 15s) so 1-second CPU die bursts never trigger fake ±25°/m swings.
            double raw_trend_c = -1.0;
            const double slow_chassis_c =
                (std::isfinite(fused_chassis_c) && fused_chassis_c > 0.0) ? fused_chassis_c
                : (std::isfinite(batt_temp) && batt_temp > 0.0f) ? static_cast<double>(batt_temp)
                : (std::isfinite(skin_temp) && skin_temp > 0.0) ? skin_temp
                : -1.0;
            if (slow_chassis_c > 0.0 && std::isfinite(soc_temp) && soc_temp > 0.0f) {
                raw_trend_c = 0.65 * slow_chassis_c + 0.35 * static_cast<double>(soc_temp);
            } else if (slow_chassis_c > 0.0) {
                raw_trend_c = slow_chassis_c;
            } else if (std::isfinite(soc_temp) && soc_temp > 0.0f) {
                raw_trend_c = static_cast<double>(soc_temp);
            }
            if (raw_trend_c > 0.0 && std::isfinite(raw_trend_c)) {
                if (thermal_trend_ewma_c <= 0.0 || !std::isfinite(thermal_trend_ewma_c)) {
                    thermal_trend_ewma_c = raw_trend_c;
                } else {
                    const double alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 15.0);
                    thermal_trend_ewma_c += alpha * (raw_trend_c - thermal_trend_ewma_c);
                }
            }
            const double trip_c = slow_chassis_c > 0.0
                ? std::clamp(static_cast<double>(config.thermal_trip_celsius), 40.0, 52.0)
                : std::clamp(static_cast<double>(config.thermal_trip_celsius) + 30.0, 72.0, 82.0);
            const auto trend = thermal_trend->push_sample(
                now_ms,
                thermal_trend_ewma_c,
                trip_c);
            live_status.thermal_velocity_cpm = trend.velocity_cpm;
            // Online RC chassis identification: total system power (discharging only) vs the
            // slow chassis node. Charging/unknown power poisons the step instead of fabricating data.
            {
                const bool power_ok = live_status.battery.available && !live_status.battery.charging &&
                                      std::isfinite(live_status.battery.power_mw) &&
                                      live_status.battery.power_mw > 0.0;
                const double model_temp = slow_chassis_c > 0.0 ? slow_chassis_c : -1.0;
                live_status.thermal_model = thermal_model->push_sample(
                    now_ms, model_temp,
                    power_ok ? live_status.battery.power_mw / 1000.0 : -1.0,
                    kChassisTargetCelsius);
            }
            // Adaptive Screen-Off Sleep: disarm 200ms foreground timer and slow control cadence
            // during ScreenOff (10s cool / 4s charging-or-warm), restoring immediately on wake.
            const bool charging_or_warm =
                live_status.battery.charging || live_status.thermal_guard || live_status.thermal_emergency ||
                (std::isfinite(soc_temp) && soc_temp >= 45.0f) ||
                (std::isfinite(batt_temp) && batt_temp >= 39.0f);
            if (screen_off) {
                awake_idle_cool_active = false;
            }
            update_timer_cadence(
                screen_off, charging_or_warm, prev_screen_off && !screen_off, false,
                !screen_off && awake_idle_cool_active);
            if (!sim_mode) {
                const bool now_bypass = longevity.is_bypass_active();
                const bool status_urgent =
                    !screen_off ||
                    live_status.ctx.mode != prev_published_mode ||
                    live_status.thermal_guard != prev_published_guard ||
                    live_status.thermal_emergency != prev_published_emergency ||
                    now_bypass != prev_published_bypass ||
                    last_status_write_ms == 0U ||
                    now_ms < last_status_write_ms ||
                    (now_ms - last_status_write_ms >= 15'000ULL);
                if (status_urgent) {
                    last_status_write_ms = now_ms;
                    prev_published_mode = live_status.ctx.mode;
                    prev_published_guard = live_status.thermal_guard;
                    prev_published_emergency = live_status.thermal_emergency;
                    prev_published_bypass = now_bypass;
                    (void)write_status_snapshot(build_status_json(live_status), live_status_dir);
                }
            }
        };

        // Hard hardware safety cutoff (battery >= 58C or SoC >= 95C)
        if ((batt_temp > 0.0f && batt_temp >= 58.0f) || soc_temp >= 95.0f) {
            const bool entering_emergency = !live_status.thermal_emergency;
            live_status.thermal_emergency = true;
            live_status.thermal_guard = true;
            if (!live_status.session.prev_thermal_guard) {
                ++live_status.session.thermal_guard_events;
                live_status.session.prev_thermal_guard = true;
            }
            live_status.capacity_scale = 0.25;
            if (entering_emergency) {
                thread_scheduler.reset_all();
                semantic_knobs.rollback_all();
                longevity.restore_oem_baseline();
                prev_bypass_active = false;
                (void)baseline.rollback_all();
                decision_journal.record(
                    clock_epoch_ms(), "thermal", "EmergencyCutoff",
                    "Extreme thermal limit reached; restored OEM baseline",
                    "rolled_back", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                if (!sim_mode) {
                    emit_log(true, "[CoreFlow][Safety] Extreme thermal threshold reached; rolled back to OEM baseline.");
                }
            }
            record_history_and_publish(true);
            return;
        }
        live_status.thermal_emergency = false;

        // Both OEM thermal policy and dual-domain generic_fallback emit normalized 0..130 pressure
        // (65 = recovery threshold, 85 = thermal guard trip across chassis OR CPU silicon die).
        const bool thermal_guard =
            thermal.emergency || thermal.severity >= 3 || thermal.pressure >= 85.0 ||
            (live_status.thermal_guard && thermal.pressure > 65.0);
        if (thermal_guard && !live_status.session.prev_thermal_guard) {
            ++live_status.session.thermal_guard_events;
            decision_journal.record(
                clock_epoch_ms(), "thermal", "ThermalGuard",
                "Thermal Guard engaged; smoothly capping headroom",
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        } else if (!thermal_guard && live_status.session.prev_thermal_guard) {
            decision_journal.record(
                clock_epoch_ms(), "thermal", "ThermalRecovered",
                "Thermal Guard released; full headroom restored",
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        }
        live_status.session.prev_thermal_guard = thermal_guard;
        live_status.thermal_guard = thermal_guard;

        // 10s Hybrid CFW2/ONNX + Online RLS thermal & jank-risk lookahead (paused during ScreenOff)
        NeuralPrediction ai{};
        if (!screen_off) {
            const double charging_mw = live_status.battery.charging
                ? std::clamp(live_status.battery.power_mw, 0.0, 25000.0)
                : 0.0;
            ai = neural.infer_and_learn({
                .thermal_pressure = std::clamp(thermal.pressure, 0.0, 130.0),
                .cpu_psi = std::clamp(cpu_psi.value_or(0.0), 0.0, 100.0),
                .memory_psi = std::clamp(mem_psi.value_or(0.0), 0.0, 100.0),
                .io_psi = std::clamp(io_psi.value_or(0.0), 0.0, 100.0),
                .cpu_psi_valid = cpu_psi.has_value(),
                .memory_psi_valid = mem_psi.has_value(),
                .io_psi_valid = io_psi.has_value(),
                .current_scale = live_status.capacity_scale,
                .elapsed_seconds = elapsed,
                .gpu_busy_pct = std::clamp(gpu_busy.value_or(0.0), 0.0, 100.0),
                .render_pressure = std::clamp(live_status.render_pressure, 0.0, 1.0),
                .jank_ratio = live_status.jank_ratio >= 0.0 ? std::clamp(live_status.jank_ratio, 0.0, 1.0) : 0.0,
                .charging_power_mw = charging_mw,
            });
            live_status.ai_predicted_10s = ai.valid ? ai.predicted_pressure_10s : 0.0;
            live_status.ai_confidence = ai.valid ? ai.confidence : 0.0;
            live_status.ai_jank_risk = ai.valid ? ai.jank_risk : 0.0;
            live_status.ai_workload_class = ai.valid ? std::string(ai.workload_class) : "balanced";
            live_status.ai_backend = ai.valid ? std::string(ai.backend) : "embedded-rls-mlp";
        } else {
            live_status.ai_jank_risk = 0.0;
            live_status.ai_workload_class = "idle";
        }

        double eff_pressure = std::clamp(thermal.pressure, 0.0, 130.0);
        if (ai.valid && ai.confidence >= 0.55 && ai.predicted_pressure_10s > eff_pressure) {
            eff_pressure = std::clamp(0.70 * eff_pressure + 0.30 * ai.predicted_pressure_10s, 0.0, 130.0);
        }

        const auto pid_dec = pid_controller->step({
            eff_pressure, elapsed,
            std::clamp(cpu_psi.value_or(0.0), 0.0, 100.0),
            std::clamp(mem_psi.value_or(0.0), 0.0, 100.0),
            std::clamp(io_psi.value_or(0.0), 0.0, 100.0),
            cpu_psi.has_value(), mem_psi.has_value(), io_psi.has_value(),
            85.0, 65.0, 15.0, config.cpu_pressure_boost_pct,
            config.memory_pressure_guard_pct, config.io_pressure_guard_pct,
            config.enable_pid_equilibrium});
        bool equilibrium_guard = false;
        if (pid_dec.valid) {
            double scale = pid_dec.capacity_scale;
            if (ai.valid && ai.confidence >= 0.60 && ai.predicted_pressure_10s > 76.0) {
                // Smoothly blend advisory pre-damp across 76..82 pressure (no step cliff at 80.0),
                // keeping it bounded above 0.65 unless Thermal Guard is active.
                const double ai_floor = thermal_guard ? 0.25 : 0.65;
                const double ai_blend = std::clamp((ai.predicted_pressure_10s - 76.0) / 6.0, 0.0, 1.0);
                const double ai_cap = 1.0 - (1.0 - std::max(ai.recommended_scale, ai_floor)) * ai_blend;
                scale = std::min(scale, ai_cap);
            }
            if (thermal_guard) scale = std::min(scale, 0.75);

            // Phase-matched 30s EWMA of discharging power and applied capacity_scale:
            // Reconstructing unthrottled demand P_demand = P_ewma / s_ewma^alpha using the exact same
            // C0-blended silicon EDP exponent passed to Rust compute_thermal_equilibrium turns the
            // power-budget law into s_power = s_ewma * (P_budget / P_ewma)^(1/alpha), preserving an
            // exact overdamped fixed point at P_ewma == P_budget without step-cliffs or bounce.
            const auto edp_now = edp_calibrator.snapshot();
            live_status.silicon_edp = edp_now;
            const double edp_ewma_k = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 30.0);
            edp_alpha_ewma += edp_ewma_k * (std::clamp(edp_now.effective_exponent, 1.35, 2.80) - edp_alpha_ewma);
            edp_knee_ewma += edp_ewma_k * (std::clamp(edp_now.knee_scale, 0.55, 0.88) - edp_knee_ewma);
            edp_blend_ewma += edp_ewma_k * (std::clamp(edp_now.blend, 0.0, 1.0) - edp_blend_ewma);
            const double edp_alpha = std::clamp(edp_alpha_ewma, 1.35, 2.80);
            const double prev_scale = std::isfinite(live_status.capacity_scale)
                ? std::clamp(live_status.capacity_scale, 0.25, 1.0)
                : 1.0;
            const bool discharging_power_ok =
                live_status.battery.available && !live_status.battery.charging &&
                std::isfinite(live_status.battery.power_mw) && live_status.battery.power_mw > 50.0;
            if (discharging_power_ok) {
                const double p_now_w = std::clamp(live_status.battery.power_mw / 1000.0, 0.1, 30.0);
                if (closed_loop_power_ewma_w <= 0.0 || !std::isfinite(closed_loop_power_ewma_w)) {
                    closed_loop_power_ewma_w = p_now_w;
                    closed_loop_scale_ewma = prev_scale;
                } else {
                    const double alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 30.0);
                    closed_loop_power_ewma_w += alpha * (p_now_w - closed_loop_power_ewma_w);
                    closed_loop_scale_ewma += alpha * (prev_scale - closed_loop_scale_ewma);
                }
            }
            const double demand_power_w =
                (closed_loop_power_ewma_w > 0.0 && std::isfinite(closed_loop_power_ewma_w))
                    ? (closed_loop_power_ewma_w / std::pow(std::clamp(closed_loop_scale_ewma, 0.45, 1.0), edp_alpha))
                    : live_status.thermal_model.avg_power_w;

            // Smooth 10s-decimated RLS thermal_model outputs so discrete 10-second model steps
            // never inject sawtooth reversals. Confidence ramps slower (50s) than power EWMA (30s)
            // so rising confidence never pulls capacity_scale downward during an idle cooling lull.
            const double m_alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 25.0);
            const double c_alpha = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 30.0) / 50.0);
            if (live_status.thermal_model.valid &&
                std::isfinite(live_status.thermal_model.r_theta_c_per_w) &&
                std::isfinite(live_status.thermal_model.tau_s) &&
                std::isfinite(live_status.thermal_model.ambient_c)) {
                const double raw_conf = static_cast<double>(live_status.thermal_model.confidence);
                if (!model_ewma_init) {
                    model_ewma_init = true;
                    model_r_ewma = live_status.thermal_model.r_theta_c_per_w;
                    model_tau_ewma = live_status.thermal_model.tau_s;
                    model_ta_ewma = live_status.thermal_model.ambient_c;
                    model_conf_ewma = std::min(raw_conf, 45.0);
                } else {
                    model_r_ewma += m_alpha * (live_status.thermal_model.r_theta_c_per_w - model_r_ewma);
                    model_tau_ewma += m_alpha * (live_status.thermal_model.tau_s - model_tau_ewma);
                    model_ta_ewma += m_alpha * (live_status.thermal_model.ambient_c - model_ta_ewma);
                    model_conf_ewma += c_alpha * (raw_conf - model_conf_ewma);
                }
            } else if (model_ewma_init) {
                model_conf_ewma += c_alpha * (0.0 - model_conf_ewma);
                if (model_conf_ewma < 1.0) {
                    model_conf_ewma = 0.0;
                    model_ewma_init = false;
                }
            }
            const bool smooth_model_valid = model_ewma_init && model_conf_ewma >= 1.0;
            const uint32_t smooth_model_conf = static_cast<uint32_t>(
                std::clamp(std::llround(model_conf_ewma), 0LL, 100LL));

            const double eq_batt_c =
                (std::isfinite(batt_temp) && batt_temp >= 44.0f) ? static_cast<double>(batt_temp)
                : (chassis_fuser.fused_active() && std::isfinite(fused_chassis_c) && fused_chassis_c > 0.0)
                    ? fused_chassis_c
                    : static_cast<double>(batt_temp);
            const auto eq = engine::compute_thermal_equilibrium({
                static_cast<double>(soc_temp),
                eq_batt_c,
                skin_temp,
                live_status.thermal_velocity_cpm,
                scale,
                live_status.battery.charging,
                longevity.is_bypass_active(),
                live_status.ctx.mode == ContextMode::LaunchBurst,
                smooth_model_valid,
                smooth_model_conf,
                smooth_model_valid ? model_r_ewma : -1.0,
                smooth_model_valid ? model_tau_ewma : -1.0,
                smooth_model_valid ? model_ta_ewma : -1.0,
                demand_power_w,
                kChassisTargetCelsius,
                edp_alpha,
                edp_blend_ewma > 0.001 ? edp_knee_ewma : 0.0,
                edp_blend_ewma});
            live_status.charging_damped = eq.charging_damped;
            live_status.thermal_model_closed_loop = eq.model_closed_loop_active;
            live_status.effective_chassis_target_c = eq.effective_target_c;
            live_status.power_budget_mw = eq.power_budget_w >= 0.0 ? eq.power_budget_w * 1000.0 : -1.0;
            equilibrium_guard = eq.equilibrium_guard;
            // Slew-rate limit post-PID AI/equilibrium scale changes (max 0.08/s down, 0.06/s up)
            // with 2.5% asymmetric reversal deadband so 0.1 C quantization & confidence ramp blips never
            // cause chatter while same-direction tracking and urgent thermal guard drops remain immediate.
            const double target_scale = std::clamp(eq.effective_scale, 0.25, 1.0);
            const double max_drop = std::clamp(0.08 * elapsed, 0.02, 0.20);
            const double max_rise = std::clamp(0.06 * elapsed, 0.02, 0.15);
            double desired_delta = target_scale - prev_scale;
            const int proposed_dir = (desired_delta > 0.002) ? 1 : (desired_delta < -0.002 ? -1 : 0);
            const bool reversing = (last_scale_dir != 0 && proposed_dir != 0 && proposed_dir != last_scale_dir);
            const bool urgent_guard_drop = (thermal_guard || equilibrium_guard) && (desired_delta < 0.0);
            const bool cooling_hold =
                !urgent_guard_drop && last_scale_dir > 0 && desired_delta < 0.0 &&
                live_status.thermal_velocity_cpm <= -0.30;
            if ((reversing && !urgent_guard_drop && std::abs(desired_delta) < 0.025) || cooling_hold) {
                desired_delta = 0.0;
            }
            const double applied_delta = std::clamp(desired_delta, -max_drop, max_rise);
            double next_scale = std::clamp(prev_scale + applied_delta, 0.25, 1.0);
            if (!system_learner.is_observing() &&
                system_learner.snapshot().self_evaluation.drift_detected) {
                next_scale = std::min(next_scale, 0.92);
            }
            live_status.capacity_scale = next_scale;
            if (applied_delta > 0.002) {
                last_scale_dir = 1;
            } else if (applied_delta < -0.002) {
                last_scale_dir = -1;
            }
        } else {
            pid_controller->reset();
            live_status.charging_damped = false;
            live_status.thermal_model_closed_loop = false;
            live_status.effective_chassis_target_c = kChassisTargetCelsius;
            live_status.power_budget_mw = -1.0;
        }
        const bool effective_thermal_guard = thermal_guard || equilibrium_guard;
        live_status.thermal_guard = effective_thermal_guard;

        std::vector<int32_t> sf_tids_tick;
        const uint64_t ctx_clock_override = sim_mode ? now_ms : 0ULL;
        if (!screen_off) {
            last_fg = context_engine.resolve_foreground_app(
                topo.cgroups.top_app_procs_path, ctx_clock_override);
            sf_tids_tick = context_engine.resolve_surfaceflinger_tids(ctx_clock_override);
            double rp = render_sampler.sample(last_fg.pid, last_fg.critical_tids, elapsed);
            // Universal zero-eBPF CPU runqueue starvation sensor (/proc/<pid>/task/<tid>/schedstat)
            const auto sched_sample = schedstat_sensor.sample(
                last_fg.pid, last_fg.critical_tids, sf_tids_tick, topo.refresh_hz, elapsed);
            live_status.schedstat_supported = schedstat_sensor.supported();
            live_status.runqueue_delay_ms = sched_sample.available ? sched_sample.peak_wait_ms : 0.0;
            live_status.starvation_pressure = sched_sample.starvation_pressure;
            if (sched_sample.available && sched_sample.exec_ratio > rp) {
                rp = sched_sample.exec_ratio;
            }
            if (sched_sample.starvation_pressure >= 0.35) {
                feedforward_freeze_until_ms = std::max<uint64_t>(feedforward_freeze_until_ms, now_ms + uint64_t{700});
            }
            // Universal zero-eBPF /proc/vmstat working-set refault & direct-reclaim thrashing sensor
            const auto vm_sample = vmstat_sensor.sample(now_ms, config.enable_memory_guard);
            live_status.vmstat_supported = vmstat_sensor.supported();
            live_status.refault_file_per_sec = vm_sample.available ? vm_sample.refault_file_per_sec : 0.0;
            live_status.direct_reclaim_per_sec = vm_sample.available ? vm_sample.direct_reclaim_per_sec : 0.0;
            live_status.pswpin_per_sec = vm_sample.available ? vm_sample.pswpin_per_sec : 0.0;
            live_status.thrashing_pressure = vm_sample.available ? vm_sample.thrashing_pressure : 0.0;
            live_status.direct_reclaim_storm = vm_sample.available && vm_sample.direct_reclaim_storm;
            // Blend GPU busy / CPU PSI floor so Vulkan/GPU-bound scenes always report live render pressure
            const double gpu_floor = gpu_busy.has_value() && *gpu_busy >= 8.0
                ? std::clamp((*gpu_busy / 100.0) * 0.78, 0.0, 0.92)
                : 0.0;
            const double psi_floor = cpu_psi.has_value() && *cpu_psi >= 3.0
                ? std::clamp(*cpu_psi / 65.0, 0.0, 0.65)
                : 0.0;
            live_status.render_pressure = std::clamp(std::max({rp, gpu_floor, psi_floor}), 0.0, 1.0);
        } else {
            live_status.render_pressure = render_sampler.sample(0, {}, elapsed);
            schedstat_sensor.reset();
            (void)vmstat_sensor.sample(now_ms, false);
            live_status.runqueue_delay_ms = 0.0;
            live_status.starvation_pressure = -1.0;
            live_status.refault_file_per_sec = 0.0;
            live_status.direct_reclaim_per_sec = 0.0;
            live_status.pswpin_per_sec = 0.0;
            live_status.thrashing_pressure = 0.0;
            live_status.direct_reclaim_storm = false;
        }

        // Adaptive Post-Boot Thermal Tranquility Protocol (Boot-Calm Sanctuary)
        const bool real_fg_app = !screen_off && !last_fg.package_name.empty() &&
                                 !ContextEngine::is_system_launcher_package(last_fg.package_name);
        const bool touch_active_now = (now_ms <= feedforward_freeze_until_ms) ||
                                      (live_status.ctx.touch_hold_remaining_ms > 0U);
        if (boot_dec.boot_settle_active || boot_dec.needs_late_baseline_snapshot ||
            boot_dec.ramp_alpha < 0.999 || !boot_dec.allow_storage_and_symbiotic) {
            boot_dec = boot_calm.evaluate({
                .kernel_uptime_sec = boot_dec.boot_settle_active
                    ? v6::BootCalmSanctuary::read_kernel_uptime_sec(procfs_root)
                    : -1.0,
                .now_ms = now_ms,
                .screen_off = screen_off,
                .thermal_guard = effective_thermal_guard,
                .cpu_util_pct = cpu_util,
                .io_psi_pct = io_psi.value_or(0.0),
                .soc_temp_c = static_cast<double>(soc_temp),
                .thermal_velocity_cpm = live_status.thermal_velocity_cpm,
                .touch_active = touch_active_now,
                .real_foreground_app = real_fg_app,
            });
            live_status.boot_settle_active = boot_dec.boot_settle_active;
            live_status.boot_settle_duration_sec = boot_dec.settle_duration_sec;
            live_status.boot_settle_exit_reason = boot_dec.exit_reason;
            live_status.boot_ramp_progress = boot_dec.ramp_alpha;
        }

        if (boot_dec.needs_late_baseline_snapshot) {
            // Phase 3 Entry (Screen-ON): Re-discover & capture true post-boot OEM baselines AFTER
            // HyperOS perf-hal & mi_thermald finished boot init, preventing false OEM yields.
            topo = probe.discover();
            frame_pacing.discover(sysfs_root, procfs_root, topo.vblank_irq_token);
            frame_pacing_quarantine_logged = false;
            semantic_knobs.discover(topo, sysfs_root, procfs_root);
            live_status.topo = topo;
            live_status.frame_pacing_available = frame_pacing.verified();
            live_status.frame_pacing_verified = frame_pacing.verified();
            live_status.frame_pacing_source = frame_pacing.active_source().empty() ? "unavailable" : frame_pacing.active_source();
            live_status.semantic_stats = semantic_knobs.stats();
            live_status.semantic_knob_leaves = collect_semantic_leaves();
            decision_journal.record(
                clock_epoch_ms(), "context", "BootSettleComplete",
                "Exited BOOT_SETTLE (" + boot_dec.exit_reason + ", " +
                    std::to_string(static_cast<unsigned>(std::round(boot_dec.settle_duration_sec))) +
                    "s); captured late OEM baseline & started 30s soft-start ramp",
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        }

        // Coupled Multi-Domain Symbiotic Orchestrator: cross-cluster saturation + Compute<->Bus, Render<->Sched, Headroom<->Thermal
        if (!screen_off && boot_dec.allow_storage_and_symbiotic) {
            double little_r = 0.0, mid_r = 0.0, big_r = 0.0;
            for (size_t i = 0; i < topo.cpu_clusters.size() && i < live_status.cluster_cur_khz.size(); ++i) {
                const auto& c = topo.cpu_clusters[i];
                const uint64_t max_khz = c.opps_khz.empty() ? 0U : c.opps_khz.back();
                if (max_khz == 0U) continue;
                const double ratio = std::clamp(
                    static_cast<double>(live_status.cluster_cur_khz[i]) / static_cast<double>(max_khz),
                    0.0, 1.0);
                if (c.role == ClusterRole::Little) little_r = std::max(little_r, ratio);
                else if (c.role == ClusterRole::Mid) mid_r = std::max(mid_r, ratio);
                else if (c.role == ClusterRole::Big) big_r = std::max(big_r, ratio);
            }
            symbiotic_plan = engine::compute_symbiotic_plan({
                little_r, mid_r, big_r,
                cpu_util,
                live_status.render_pressure,
                gpu_busy.value_or(0.0),
                cpu_psi.value_or(0.0),
                mem_psi.value_or(0.0),
                io_psi.value_or(0.0),
                last_mem_snap.valid ? last_mem_snap.available_ratio() : 0.45,
                live_status.capacity_scale,
                effective_thermal_guard,
                live_status.starvation_pressure});
            if (symbiotic_plan.regime != 0U && symbiotic_plan.regime != prev_symbiotic_regime &&
                (last_symbiotic_episode_ms == 0U || now_ms >= last_symbiotic_episode_ms + 30'000ULL)) {
                last_symbiotic_episode_ms = now_ms;
                const std::string desc = symbiotic_plan.regime == 4U
                    ? ("Spread single-cluster hotspot (" +
                       std::to_string(static_cast<unsigned>(std::round(symbiotic_plan.cluster_imbalance * 100.0))) +
                       "% skew) across companion clusters")
                    : symbiotic_plan.regime == 1U
                        ? "GPU-bound co-pacing: shifted headroom & bus supply to GPU"
                        : symbiotic_plan.regime == 2U
                            ? "CPU draw-call bound: lifted parallel worker headroom"
                            : "I/O supply co-pacing: boosted asset read-ahead";
                decision_journal.record(
                    clock_epoch_ms(), "uclamp", "SymbioticBalance", desc,
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            prev_symbiotic_regime = symbiotic_plan.regime;
        } else {
            symbiotic_plan = {0, 0.0, 1.0, 0.65, false, false, false, 1.0, 1.0, 0.0, 0};
            prev_symbiotic_regime = 0U;
        }

        ContextSignalInput sig{};
        sig.now_ms = now_ms;
        sig.screen_off = screen_off;
        sig.thermal_guard = effective_thermal_guard;
        sig.cpu_util_pct = cpu_util;
        sig.gpu_busy_pct = gpu_busy;
        sig.foreground_pid = screen_off ? 0 : last_fg.pid;
        sig.foreground_package = screen_off ? std::string{} : last_fg.package_name;
        sig.has_game_thread = !screen_off && last_fg.has_game_thread;
        sig.is_camera_app = !screen_off && config.enable_camera_boost && last_fg.is_camera_app;
        sig.has_media_thread = !screen_off && last_fg.has_media_thread;
        sig.refresh_hz = topo.refresh_hz;
        sig.low_battery_eco = live_status.low_battery_eco;
        const ContextMode prev_mode = live_status.ctx.mode;
        live_status.ctx = context_engine.evaluate(sig);
        live_status.autonomous_regime = compute_autonomous_regime(live_status);
        const bool fg_is_launcher = ContextEngine::is_system_launcher_package(last_fg.package_name);
        const bool fg_learnable =
            !last_fg.package_name.empty() &&
            !fg_is_launcher &&
            (last_fg.has_render_thread || last_fg.has_game_thread) &&
            !ContextEngine::is_background_system_service(last_fg.package_name);
        if (boot_dec.allow_learning && fg_learnable && live_status.ctx.newly_launched_app) {
            ++live_status.session.launch_bursts;
            app_dna.record_launch(last_fg.package_name, now_ms, to_dna_signature(last_fg.engine_class));
        }

        // Dwell-gated (>= 5s) & Utility-filtered Time-Bucketed Markov Preloader tracking
        live_status.preloader_bucket = time_bucket_name(current_time_bucket());
        if (!screen_off && boot_dec.allow_learning && config.enable_predictive_preload) {
            if (fg_learnable && !is_preloader_utility_pkg(last_fg.package_name)) {
                if (last_fg.package_name != pending_preload_pkg) {
                    if (!pending_preload_pkg.empty() && !pending_preload_committed) {
                        ++live_status.preloader_dwell_filtered;
                    }
                    pending_preload_pkg = last_fg.package_name;
                    pending_preload_since_ms = now_ms;
                    pending_preload_committed = false;
                } else if (!pending_preload_committed && now_ms >= pending_preload_since_ms &&
                           (now_ms - pending_preload_since_ms) >= 5000ULL) {
                    record_preloader_launch(pending_preload_pkg);
                    pending_preload_committed = true;
                }
            }
        } else if (screen_off) {
            pending_preload_pkg.clear();
            pending_preload_committed = false;
        }

        // Sensor Watchdog & Adaptive Awake Cadence (1 Hz active -> 0.33 Hz cool-idle; <5ms epoll wake on touch)
        if (!std::isfinite(soc_temp) || soc_temp < 0.0f) {
            ++thermal_stale_ticks;
        } else {
            thermal_stale_ticks = 0U;
        }
        if (thermal_stale_ticks >= 5U) {
            live_status.sensor_health = "degraded_thermal";
        } else if (frame_pacing_quarantine_logged) {
            live_status.sensor_health = "degraded_fps";
        } else if (!live_status.battery.available) {
            live_status.sensor_health = "degraded_battery";
        } else {
            live_status.sensor_health = "healthy";
        }
        if (!screen_off) {
            const bool awake_busy =
                touch_active_now ||
                live_status.ctx.mode != ContextMode::Efficiency ||
                live_status.cpu_util_pct >= 20.0 ||
                gpu_busy.value_or(0.0) >= 15.0 ||
                (std::isfinite(soc_temp) && soc_temp >= 42.0f) ||
                live_status.thermal_guard ||
                boot_dec.boot_settle_active;
            if (awake_busy || last_awake_activity_ms == 0U) {
                last_awake_activity_ms = now_ms;
            }
            const bool awake_idle_cool =
                !awake_busy && now_ms >= last_awake_activity_ms &&
                (now_ms - last_awake_activity_ms) >= 10'000ULL;
            awake_idle_cool_active = awake_idle_cool;
            update_timer_cadence(false, live_status.battery.charging, false, false, awake_idle_cool);
        }

        // Pillar 3: Zero-Wear On-Device Context Learning (RAM cost-to-gain; ScreenOff significant-drift flush)
        if (!screen_off) {
            const bool active_workload =
                !boot_dec.boot_settle_active &&
                (live_status.ctx.mode == ContextMode::Interactive ||
                 live_status.ctx.mode == ContextMode::LaunchBurst ||
                 live_status.ctx.mode == ContextMode::Gaming);
            const bool screen_idle_hint =
                !boot_dec.boot_settle_active &&
                live_status.ctx.mode == ContextMode::Efficiency &&
                !touch_active_now &&
                !live_status.ctx.media_pipeline_active &&
                live_status.render_pressure < 0.05 &&
                gpu_busy.value_or(0.0) < 5.0;
            const double render_load_ratio = std::clamp(
                std::max(live_status.render_pressure, gpu_busy.value_or(0.0) / 100.0),
                0.0, 1.0);
            const auto fps_sample = frame_pacing.sample(
                topo.refresh_hz, now_ms, active_workload, &frame_bridge, screen_idle_hint,
                live_status.runqueue_delay_ms, render_load_ratio);
            // If display mode sysfs fell back to 60Hz (common on Xiaomi/HyperOS DRM panels)
            // yet verified Tier-A measured_fps exceeds current refresh_hz (e.g. 119.8 fps on a
            // 120Hz panel), auto-upgrade refresh_hz to the matching standard panel tier so p99
            // frameBudgetMs (8.33ms) and OverScroller fling hold stay accurate with 0 extra syscalls.
            if (frame_pacing.verified() && fps_sample.available &&
                fps_sample.measured_fps > static_cast<double>(topo.refresh_hz) + 5.0) {
                const double m = fps_sample.measured_fps;
                const uint32_t snapped_hz =
                    m >= 200.0 ? 240U :
                    m >= 152.0 ? 165U :
                    m >= 132.0 ? 144U :
                    m >= 102.0 ? 120U :
                    m >= 78.0  ? 90U  : topo.refresh_hz;
                if (snapped_hz > topo.refresh_hz) {
                    topo.refresh_hz = snapped_hz;
                    live_status.topo.refresh_hz = snapped_hz;
                }
            }
            live_status.frame_pacing_available = fps_sample.available || frame_pacing.verified();
            live_status.frame_pacing_verified = frame_pacing.verified();
            live_status.frame_pacing_source = frame_pacing.active_source().empty() ? "unavailable" : frame_pacing.active_source();
            live_status.measured_fps = fps_sample.measured_fps;
            // Multi-Sensor Adaptive Jank Fusion: suppress uncorroborated LTPO idle FPS dips
            // when there is no active touch, GPU/CPU load, or schedstat starvation (Gaming exempt).
            if (fps_sample.jank_ratio >= 0.08 && !is_jank_corroborated(now_ms)) {
                live_status.jank_ratio = -1.0;
                live_status.p99_frame_time_ms = 0.0;
                live_status.p99_deadline_util = -1.0;
                live_status.p99_available = false;
                ++live_status.suppressed_false_janks;
            } else {
                live_status.jank_ratio = fps_sample.jank_ratio;
                live_status.p99_frame_time_ms = fps_sample.p99_frame_time_ms;
                live_status.p99_deadline_util = fps_sample.p99_deadline_util;
                live_status.p99_available = fps_sample.p99_available;
            }
            live_status.frame_budget_ms = (topo.refresh_hz > 0U)
                ? (1000.0 / static_cast<double>(std::clamp(topo.refresh_hz, 30U, 240U)))
                : fps_sample.frame_budget_ms;
            if (fps_sample.quarantined_fixed_hz && !frame_pacing_quarantine_logged) {
                frame_pacing_quarantine_logged = true;
                decision_journal.record(
                    clock_epoch_ms(), "frame", "FramePacingFailClosed",
                    "Fixed-Hz non-LTPO display clock detected; quarantined unverified VBlank/fps source to prevent false 0% jank trims",
                    "fail_closed", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            if (fg_learnable) {
                if (active_workload && boot_dec.allow_learning) {
                    v6::ContextLearningSample ctx_sample{};
                    ctx_sample.jank_ratio = live_status.jank_ratio;
                    ctx_sample.measured_fps = live_status.measured_fps;
                    ctx_sample.target_fps = static_cast<double>(topo.refresh_hz > 0U ? topo.refresh_hz : 60U);
                    ctx_sample.thermal_velocity_cpm = live_status.thermal_velocity_cpm;
                    ctx_sample.power_mw = live_status.battery.power_mw;
                    ctx_sample.charging = live_status.battery.charging;
                    ctx_sample.low_battery = (live_status.battery.battery_capacity_pct >= 0 &&
                                              live_status.battery.battery_capacity_pct <= 20);
                    ctx_sample.in_wake_ramp = (boot_dec.ramp_alpha < 0.99);
                    ctx_sample.capacity_scale = live_status.capacity_scale;
                    app_dna.observe_context(last_fg.package_name, ctx_sample, now_ms,
                                            to_dna_signature(last_fg.engine_class));
                }
                live_status.active_app_bias = app_dna.uclamp_bias_for(last_fg.package_name);
                live_status.active_app_efficiency_weight = app_dna.efficiency_weight_for(last_fg.package_name);
                live_status.app_dna_learned = app_dna.learned_count();
            } else {
                live_status.active_app_bias = 1.0;
                live_status.active_app_efficiency_weight = 1.0;
            }
        } else {
            frame_pacing.reset();
            live_status.measured_fps = 0.0;
            live_status.jank_ratio = -1.0;
            live_status.p99_frame_time_ms = 0.0;
            live_status.p99_deadline_util = -1.0;
            live_status.p99_available = false;
            live_status.active_app_bias = 1.0;
            live_status.active_app_efficiency_weight = 1.0;
            // Zero-Wear persistence during ScreenOff ONLY (throttled <= 1x / 15 min & gated on significant drift)
            if (boot_dec.allow_learning &&
                (last_state_persist_ms == 0U || now_ms >= last_state_persist_ms + 900'000ULL)) {
                last_state_persist_ms = now_ms;
                (void)app_dna.flush_if_significant();
                (void)causal_verifier.flush_if_significant();
                (void)edp_calibrator.flush_if_significant();
                live_status.silicon_edp = edp_calibrator.snapshot();
                if (preloader_dirty && save_preloader_state(*preloader, preloader_pkg_map, state_dir)) {
                    preloader_dirty = false;
                }
            }
        }

        if (!boot_dec.boot_settle_active && live_status.ctx.mode != prev_mode) {
            decision_journal.record(
                clock_epoch_ms(), "context", "ModeShift",
                std::string(ContextEngine::mode_name(prev_mode)) + " -> " +
                    ContextEngine::mode_name(live_status.ctx.mode) +
                    (live_status.ctx.foreground_package.empty() ? "" : (" (" + live_status.ctx.foreground_package + ")")),
                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
        }

        if (!config.inspection_mode) {
            if (boot_dec.boot_settle_active || system_learner.is_observing()) {
                // Phase 1 (BOOT_SETTLE) or Multi-Day System Observation Learning Sanctuary:
                // 0 sysfs mutations, 0 LaunchBurst/preread I/O, 0 boost UClamp so the daemon observes
                // the device's true OEM behavior and user habits before taking active control.
                // Exception 1: Touch-Aware Soft Bypass on real non-launcher apps (BOOT_SETTLE only).
                // Exception 2: Emergency thermal guard cooling path remains active if device overheats.
                if (boot_dec.boot_settle_active && !system_learner.is_observing() &&
                    boot_dec.allow_touch_soft_uclamp && !live_status.ctx.app_excluded) {
                    const auto& sf_tids = sf_tids_tick;
                    ThreadDemandContext soft_demand = build_thread_demand(now_ms);
                    soft_demand.symbiotic_cpu_scale = 0.88;
                    thread_scheduler.apply(
                        ContextMode::Interactive, live_status.ctx.effective_profile,
                        live_status.capacity_scale, effective_thermal_guard,
                        config.enable_frame_smoothness, sf_tids, last_fg.critical_tids,
                        soft_demand, {});
                } else {
                    thread_scheduler.reset_all();
                }
                if (effective_thermal_guard) {
                    thermal_envelope.apply(
                        topo, ContextMode::Efficiency, live_status.ctx.effective_profile,
                        live_status.capacity_scale, true,
                        config.enable_thermal_pacing,
                        build_envelope_telemetry(), now_ms);
                    longevity.monitor_battery_thermals(soc_temp);
                } else {
                    thermal_envelope.apply(
                        topo, ContextMode::Excluded, live_status.ctx.effective_profile,
                        1.0, false, false,
                        build_envelope_telemetry(), now_ms);
                    if (baseline.has_active_mutations()) {
                        (void)baseline.rollback_all();
                    }
                }
            } else {
                // Phase 3 (Exponential Soft-Start Ramp) & Steady Active Operation:
                // 0-10s: UClamp only -> 10-20s: +ThermalEnvelope & SemanticKnobs -> 20-30s+: +Storage & Symbiotic
                const auto& sf_tids = sf_tids_tick;
                const auto chain_tids = screen_off
                    ? std::vector<int32_t>{}
                    : build_fg_chain_tids(last_fg, live_status.ctx.camera_boost_active, ctx_clock_override);
                const auto helper_tids = screen_off ? std::vector<int32_t>{} : last_fg.helper_tids;
                if (boot_dec.allow_uclamp) {
                    thread_scheduler.apply(
                        live_status.ctx.mode, live_status.ctx.effective_profile,
                        live_status.capacity_scale, effective_thermal_guard,
                        config.enable_frame_smoothness, sf_tids, chain_tids,
                        build_thread_demand(now_ms), helper_tids);
                }
                const auto sysfs_ctx = build_sysfs_ctx(live_status.ctx, now_ms, last_fg);
                const auto storage_tel = build_storage_telemetry(last_mem_snap);
                if (boot_dec.allow_storage_and_symbiotic) {
                    storage_memory.apply(
                        topo, sysfs_ctx, live_status.ctx.effective_profile,
                        config.enable_storage_burst, config.enable_memory_guard, now_ms,
                        storage_tel);

                    // HyperFluid 9-Hour Anti-Aging Guard: proactive idle memory compaction during cool ScreenOff
                    if (screen_off && config.enable_memory_guard && config.enable_idle_compaction) {
                        if (storage_memory.maybe_run_idle_compaction(topo, storage_tel, soc_temp, now_ms)) {
                            decision_journal.record(
                                clock_epoch_ms(), "memory", "IdleCompaction",
                                "Defragmented RAM during cool ScreenOff idle (anti-aging guard)",
                                "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                        }
                    }

                    // HyperFluid Rust Predictive Preloader: warm top predicted next app during calm cool Efficiency
                    // Self-gated against active /proc/vmstat thrashing so warm-up never worsens refault storms.
                    if (!screen_off && config.enable_memory_guard && config.enable_predictive_preload &&
                        live_status.ctx.mode == ContextMode::Efficiency &&
                        !last_fg.package_name.empty() &&
                        (!std::isfinite(soc_temp) || soc_temp < 42.0f) &&
                        storage_tel.mem_psi < 8.0 &&
                        storage_tel.thrashing_pressure < 0.25 &&
                        !storage_tel.direct_reclaim_storm &&
                        (!last_mem_snap.valid || last_mem_snap.available_ratio() >= 0.25)) {
                        const auto pred = preloader->predict_next_bucketed(
                            hash_pkg_fnv1a(last_fg.package_name), current_time_bucket());
                        if (pred.has_prediction) {
                            const auto pit = preloader_pkg_map.find(pred.target_hash);
                            if (pit != preloader_pkg_map.end() &&
                                pit->second != last_fg.package_name &&
                                !is_preloader_utility_pkg(pit->second)) {
                                const uint64_t basis = last_mem_snap.valid
                                    ? last_mem_snap.available_bytes
                                    : topo.total_ram_bytes;
                                const uint64_t warmed = storage_memory.prefetch_cached_package(pit->second, basis, now_ms);
                                if (warmed > 0U) {
                                    live_status.last_predicted_pkg = pit->second;
                                    decision_journal.record(
                                        clock_epoch_ms(), "storage", "PredictivePreload",
                                        "Pre-warmed " + pit->second + " (" +
                                            std::to_string(static_cast<unsigned>(pred.confidence * 100.0)) + "% match)",
                                        "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                                }
                            }
                        }
                    }
                }

                if (boot_dec.allow_envelope_and_semantic || effective_thermal_guard) {
                    thermal_envelope.apply(
                        topo, sysfs_ctx.mode, live_status.ctx.effective_profile,
                        live_status.capacity_scale, effective_thermal_guard,
                        config.enable_thermal_pacing,
                        build_envelope_telemetry(), now_ms);
                }
                if (boot_dec.allow_envelope_and_semantic) {
                    semantic_knobs.apply(
                        sysfs_ctx.mode, live_status.ctx.effective_profile,
                        live_status.capacity_scale, effective_thermal_guard,
                        config.enable_thermal_pacing || config.enable_storage_burst,
                        last_mem_snap.valid ? last_mem_snap.available_ratio() : 0.45,
                        storage_tel.mem_psi, now_ms,
                        is_passive_media_only(live_status.ctx),
                        build_symbiotic_hints());
                }
                longevity.monitor_battery_thermals(soc_temp);
                (void)longevity.apply_power_control(
                    config.bypass_charging,
                    live_status.ctx.mode == ContextMode::Gaming,
                    config.bypass_on_gaming,
                    config.charge_limit_pct);
                const bool now_bypass = longevity.is_bypass_active();
                if (now_bypass != prev_bypass_active) {
                    const auto btel = longevity.sample_battery_telemetry();
                    decision_journal.record(
                        clock_epoch_ms(), "power",
                        now_bypass ? "BypassEngaged" : "BypassReleased",
                        now_bypass ? ("Charging bypassed (" + btel.bypass_reason + ")") : "Restored OEM charging path",
                        "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                    prev_bypass_active = now_bypass;
                }
            }
        } else {
            thread_scheduler.reset_all();
            semantic_knobs.rollback_all();
        }

        live_status.thread_stats = thread_scheduler.stats();
        live_status.storage_stats = storage_memory.stats();
        live_status.envelope_stats = thermal_envelope.stats();
        live_status.semantic_stats = semantic_knobs.stats();
        {
            const bool vk_active =
                last_fg.graphics_api == ForegroundGraphicsApi::Vulkan ||
                last_fg.graphics_api == ForegroundGraphicsApi::AngleVulkan ||
                last_fg.graphics_api == ForegroundGraphicsApi::SkiaVk;
            live_status.graphics = graphics_probe.sample(
                now_ms,
                last_fg.graphics_api,
                vk_active && live_status.thread_stats.active_boosted_tids > 0U);
        }
        {
            double mean_khz = 0.0;
            size_t khz_cnt = 0U;
            double freq_ratio_weighted = 0.0;
            double cap_weight_sum = 0.0;
            const size_t n_cl = live_status.cluster_cur_khz.size();
            for (size_t ci = 0U; ci < n_cl; ++ci) {
                const uint64_t khz = live_status.cluster_cur_khz[ci];
                if (khz > 0U) {
                    mean_khz += static_cast<double>(khz);
                    ++khz_cnt;
                    if (ci < topo.cpu_clusters.size() && !topo.cpu_clusters[ci].opps_khz.empty()) {
                        const uint64_t max_khz = topo.cpu_clusters[ci].opps_khz.back();
                        if (max_khz > 0U) {
                            const double w = static_cast<double>(std::max<uint64_t>(topo.cpu_clusters[ci].capacity, 128ULL));
                            freq_ratio_weighted += w * std::clamp(
                                static_cast<double>(khz) / static_cast<double>(max_khz), 0.15, 1.0);
                            cap_weight_sum += w;
                        }
                    }
                }
            }
            if (khz_cnt > 0U) mean_khz /= static_cast<double>(khz_cnt);

            live_status.battery = longevity.sample_battery_telemetry();
            const auto& batt_causal = live_status.battery;
            if (cap_weight_sum > 0.0 && !screen_off && !boot_dec.boot_settle_active &&
                batt_causal.available && !batt_causal.charging &&
                std::isfinite(batt_causal.power_mw) && batt_causal.power_mw >= 150.0) {
                const double raw_cpu_freq_scale = std::clamp(freq_ratio_weighted / cap_weight_sum, 0.25, 1.0);
                // Domain-aware silicon load scale (CPU active frequency + GPU utilization):
                // prevents GPU-heavy gaming under EAS cap from landing in a lower scale bin than
                // brief CPU-only bursts with idle GPU (e.g. 74% CPU / 6% GPU at 1.0 W).
                const double cpu_duty = std::clamp(cpu_util / 100.0, 0.0, 1.0);
                const double cpu_active_scale = raw_cpu_freq_scale * (0.45 + 0.55 * std::sqrt(cpu_duty));
                const double gpu_active_scale = gpu_busy.has_value()
                    ? std::clamp(gpu_busy.value() / 100.0, 0.0, 1.0)
                    : cpu_active_scale;
                const double raw_silicon_scale = std::clamp(
                    0.65 * cpu_active_scale + 0.35 * gpu_active_scale, 0.25, 1.0);

                // Phase-match silicon scale against Android's 2-5s battery fuel-gauge averaging window
                // (tau = 4.0s) and require >= 2 consecutive settled ticks before admitting to EDP bins.
                if (edp_obs_scale_ewma <= 0.0 || !std::isfinite(edp_obs_scale_ewma)) {
                    edp_obs_scale_ewma = raw_silicon_scale;
                    edp_obs_power_ewma = batt_causal.power_mw;
                    edp_steady_streak = 0U;
                } else {
                    const bool scale_settled = std::abs(raw_silicon_scale - edp_obs_scale_ewma) <= 0.12;
                    const bool power_settled =
                        std::abs(batt_causal.power_mw - edp_obs_power_ewma) <= 0.25 * std::max(edp_obs_power_ewma, 300.0);
                    const double obs_k = 1.0 - std::exp(-std::clamp(elapsed, 0.1, 15.0) / 4.0);
                    edp_obs_scale_ewma += obs_k * (raw_silicon_scale - edp_obs_scale_ewma);
                    edp_obs_power_ewma += obs_k * (batt_causal.power_mw - edp_obs_power_ewma);
                    if (scale_settled && power_settled) {
                        if (edp_steady_streak < 1000U) ++edp_steady_streak;
                    } else {
                        edp_steady_streak = 0U;
                    }
                }
                v6::EdpObservation eobs{};
                eobs.now_ms = now_ms;
                eobs.effective_scale = std::clamp(edp_obs_scale_ewma, 0.25, 1.0);
                eobs.power_mw = edp_obs_power_ewma;
                eobs.power_available = true;
                eobs.charging = false;
                eobs.screen_off = false;
                eobs.cpu_util_pct = cpu_util;
                eobs.gpu_busy_pct = gpu_busy.value_or(0.0);
                eobs.steady_state_checked = true;
                eobs.steady_state_ok = (edp_steady_streak >= 2U);
                edp_calibrator.observe(eobs);
            } else if (screen_off || batt_causal.charging) {
                edp_obs_scale_ewma = -1.0;
                edp_obs_power_ewma = -1.0;
                edp_steady_streak = 0U;
            }
            live_status.silicon_edp = edp_calibrator.snapshot();
            v6::CausalObservation cobs{};
            cobs.now_ms = now_ms;
            cobs.dt_sec = elapsed;
            cobs.screen_off = screen_off;
            cobs.boot_settle = boot_dec.boot_settle_active;
            cobs.thermal_guard = effective_thermal_guard;
            cobs.inspection_mode = config.inspection_mode;
            cobs.uclamp_cap_active = (live_status.envelope_stats.eas_top_app_cap_pct <= v6::CausalVerifier::kMaxUclampTrialCapPct);
            cobs.uclamp_cap_pct = live_status.envelope_stats.eas_top_app_cap_pct;
            cobs.gpu_cap_active = live_status.envelope_stats.gpu_cap_active;
            cobs.cpu_gov_active = live_status.envelope_stats.cpu_gov_active;
            cobs.semantic_boost_active = (live_status.semantic_stats.active_cpu_gpu_boost > 0U);
            cobs.memory_bus_active = (live_status.semantic_stats.active_memory_bus > 0U);
            cobs.storage_memory_active = live_status.storage_stats.vm_or_storage_active;
            cobs.cpu_util_pct = cpu_util;
            cobs.gpu_busy_pct = gpu_busy.value_or(0.0);
            cobs.power_available = batt_causal.available;
            cobs.charging = batt_causal.charging;
            cobs.power_mw = batt_causal.power_mw;
            cobs.thermal_velocity_cpm = live_status.thermal_velocity_cpm;
            cobs.mean_cluster_khz = mean_khz;
            cobs.jank_ratio = live_status.jank_ratio;
            cobs.starvation_pressure = live_status.starvation_pressure;
            cobs.cpu_psi = cpu_psi.value_or(-1.0);
            cobs.io_psi = io_psi.value_or(-1.0);
            cobs.mem_psi = mem_psi.value_or(-1.0);
            cobs.refault_file_per_sec = live_status.refault_file_per_sec;
            cobs.direct_reclaim_per_sec = live_status.direct_reclaim_per_sec;

            const auto cres = causal_verifier.observe(cobs);
            if (cres.newly_bypassed_mask != 0U) {
                for (size_t di = 0U; di < v6::CausalVerifier::kDomainCount; ++di) {
                    if ((cres.newly_bypassed_mask & (1U << di)) == 0U) continue;
                    const auto dom = static_cast<v6::CausalDomain>(di);
                    const auto snap = causal_verifier.domain_snapshot(dom);
                    decision_journal.record(
                        clock_epoch_ms(), "causal", "CausalBypass",
                        std::string("Auto-bypassed ineffective actuator ") +
                            v6::CausalVerifier::domain_key(dom) +
                            " (" + std::to_string(snap.samples) + " trials, score=" +
                            std::to_string(safe_num(snap.score)) + "); rolled back via BaselineStore",
                        "rolled_back", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
                }
            }
        }
        {
            v6::SystemObservationInput obs_in{};
            obs_in.now_epoch_ms = clock_epoch_ms();
            obs_in.tick_delta_sec = static_cast<uint64_t>(std::max(1.0, std::round(elapsed)));
            obs_in.screen_off = screen_off;
            obs_in.boot_settle_active = boot_dec.boot_settle_active;
            obs_in.soc_model = topo.soc_model;
            obs_in.kernel_version = topo.kernel_version;
            obs_in.umbrella_detected = topo.umbrella.detected;
            obs_in.zram_bytes = topo.zram_bytes;
            obs_in.baseline_swappiness = topo.vm.baseline_swappiness;
            obs_in.baseline_nodes_snapshotted = static_cast<uint32_t>(live_status.baseline_nodes);
            obs_in.thermal_model_valid = live_status.thermal_model.valid;
            obs_in.thermal_model_confidence = live_status.thermal_model.confidence;
            obs_in.thermal_model_steps = live_status.thermal_model.steps;
            obs_in.sustainable_power_mw = live_status.thermal_model.sustainable_w * 1000.0;
            obs_in.thermal_headroom_mw = live_status.thermal_model.headroom_w * 1000.0;
            obs_in.thermal_guard = effective_thermal_guard;
            obs_in.edp_calibrated = live_status.silicon_edp.calibrated;
            obs_in.edp_confidence = live_status.silicon_edp.confidence;
            obs_in.edp_populated_bins = live_status.silicon_edp.populated_bins;
            obs_in.edp_samples = live_status.silicon_edp.total_samples;
            obs_in.memory_health_pct = live_status.storage_stats.memory_health_pct;
            obs_in.refault_file_per_sec = live_status.refault_file_per_sec;
            obs_in.direct_reclaim_per_sec = live_status.direct_reclaim_per_sec;
            obs_in.direct_reclaim_storm = live_status.direct_reclaim_storm;
            obs_in.swap_used_pct = last_mem_snap.valid ? (last_mem_snap.swap_used_ratio() * 100.0) : 0.0;
            obs_in.app_dna_learned = live_status.app_dna_learned;
            obs_in.time_bucket_index = current_time_bucket();
            obs_in.measured_fps = live_status.measured_fps;
            obs_in.suppressed_false_janks = live_status.suppressed_false_janks;
            obs_in.causal_effective_count = live_status.causal_effective_count;
            obs_in.causal_bypassed_count = live_status.causal_bypassed_count;
            if (system_learner.observe_tick(obs_in)) {
                decision_journal.record(
                    obs_in.now_epoch_ms, "learning", "SystemLearningComplete",
                    "Completed multi-day observation phase; activating autonomous optimization & continuous self-evaluation",
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            live_status.system_learning = system_learner.snapshot();
            live_status.autonomous_regime = compute_autonomous_regime(live_status);
        }
        record_history_and_publish(false);
    };

#ifdef COREFLOW_ENABLE_TEST_HOOKS
    if (sim_mode) {
        std::cout << "READY " << build_sim_ready_json(live_status) << "\n" << std::flush;
        std::string cmd_line;
        while (std::getline(std::cin, cmd_line)) {
            if (!cmd_line.empty() && cmd_line.back() == '\r') cmd_line.pop_back();
            std::istringstream iss(cmd_line);
            std::string op;
            if (!(iss >> op)) continue;
            if (op == "STEP") {
                uint64_t step_ms = 0U;
                double step_dt = 1.0;
                if (!(iss >> step_ms >> step_dt)) {
                    std::cout << "ERR invalid_step\n" << std::flush;
                    continue;
                }
                virtual_clock_ms = step_ms;
                run_control_tick(step_ms, std::clamp(step_dt, 0.001, 60.0));
                std::cout << "TICK "
                          << build_sim_tick_json(live_status, step_ms, count_journal_entries(state_dir))
                          << "\n" << std::flush;
            } else if (op == "TOUCH") {
                uint64_t touch_ms = virtual_clock_ms;
                (void)(iss >> touch_ms);
                virtual_clock_ms = std::max(virtual_clock_ms, touch_ms);
                handle_touch(virtual_clock_ms);
                std::cout << "TOUCHED {\"mode\":"
                          << json_str(ContextEngine::mode_name(live_status.ctx.mode))
                          << ",\"uclampMin\":" << live_status.thread_stats.last_util_min
                          << "}\n" << std::flush;
            } else if (op == "RELOAD") {
                uint64_t reload_ms = virtual_clock_ms;
                (void)(iss >> reload_ms);
                virtual_clock_ms = std::max(virtual_clock_ms, reload_ms);
                handle_config_reload(virtual_clock_ms);
                std::cout << "RELOADED {\"ok\":true}\n" << std::flush;
            } else if (op == "STOP") {
                break;
            } else {
                std::cout << "ERR unknown_command\n" << std::flush;
            }
        }
    } else
#endif
    {
        // Fast path 1 (< 5 ms): Touchscreen event -> instant per-TID UI/RenderThread boost + 700ms feed-forward guard
        if (!input_source.start([&](const FrameEvent&) {
                handle_touch(steady_now_ms());
            })) {
            emit_log(false, "[CoreFlow] Touchscreen evdev unavailable; running timer-driven context path.");
        }

        // Signals: SIGINT, SIGTERM, SIGHUP, SIGUSR1 (Sovereign Tamper RESYNC/ENFORCE)
        sigset_t mask{};
        sigemptyset(&mask);
        sigaddset(&mask, SIGINT);
        sigaddset(&mask, SIGTERM);
        sigaddset(&mask, SIGHUP);
        sigaddset(&mask, SIGUSR1);
        if (::pthread_sigmask(SIG_BLOCK, &mask, nullptr) != 0) {
            clear_pid(pid_lock);
            return 1;
        }

        UniqueFd signal_fd(::signalfd(-1, &mask, SFD_NONBLOCK | SFD_CLOEXEC));
        if (!signal_fd.valid() ||
            !reactor.register_fd(signal_fd.get(), EPOLLIN, [&](uint32_t) {
                signalfd_siginfo info{};
                while (::read(signal_fd.get(), &info, sizeof(info)) == static_cast<ssize_t>(sizeof(info))) {
                    if (info.ssi_signo == SIGUSR1) {
                        const char* sig_env_dir = std::getenv("COREFLOW_STATE_DIR");
                        const std::string sig_state_dir = (sig_env_dir && sig_env_dir[0] != '\0')
                            ? std::string(sig_env_dir) : std::string(kStateDir);
                        const std::string req_path = sig_state_dir + "/tamper_cmd.req";
                        UniqueFd rfd(::open(req_path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
                        if (rfd.valid()) {
                            char rbuf[1024];
                            const ssize_t rn = ::read(rfd.get(), rbuf, sizeof(rbuf) - 1U);
                            rfd.reset();
                            (void)::unlink(req_path.c_str());
                            if (rn > 0) {
                                rbuf[rn] = '\0';
                                std::string line(rbuf, static_cast<size_t>(rn));
                                const auto nl = line.find('\n');
                                if (nl != std::string::npos) line.resize(nl);
                                const auto tab = line.find('\t');
                                if (tab != std::string::npos && tab + 1U < line.size()) {
                                    const std::string action = line.substr(0, tab);
                                    const std::string node = line.substr(tab + 1U);
                                    const uint64_t now_sig_ms = steady_now_ms();
                                    bool resynced = false;
                                    if (node == "*" || node == "ALL") {
                                        for (const auto& k : semantic_knobs.knobs()) {
                                            if (semantic_knobs.force_resync_node(k.path, now_sig_ms)) {
                                                resynced = true;
                                            }
                                        }
                                    } else {
                                        resynced = semantic_knobs.force_resync_node(node, now_sig_ms);
                                        coordinator.clear_node_quarantine(node);
                                    }
                                    decision_journal.record(
                                        epoch_now_ms(), "sovereign", "TamperResync",
                                        "Perintah " + action + " pada " + node +
                                            (resynced ? " · Sinkronisasi & kunci 0444 dipulihkan"
                                                      : " · Karantina dibersihkan"),
                                        "verified", live_status.soc_temp, live_status.render_pressure,
                                        live_status.capacity_scale);
                                    live_status.locked_nodes = baseline.locked_node_count();
                                    live_status.quarantined_nodes = coordinator.quarantined_node_count(now_sig_ms);
                                    live_status.total_tamper_events = coordinator.total_tamper_events();
                                    live_status.tamper_events = coordinator.recent_tamper_events(12U);
                                    live_status.episodes = decision_journal.recent(16U);
                                    (void)write_status_snapshot(build_status_json(live_status), live_status_dir);
                                }
                            }
                        }
                    } else if (info.ssi_signo == SIGHUP) {
                        handle_config_reload(steady_now_ms());
                    } else {
                        reactor.stop();
                    }
                }
            })) {
            clear_pid(pid_lock);
            return 1;
        }

        // Fast path 2 (200 ms while screen ON; disarmed while ScreenOff): Rapid foreground app change & launch burst trigger
        fg_timer_fd = reactor.create_timerfd(std::chrono::milliseconds(200), [&](uint32_t) {
            if (last_screen_off || config.inspection_mode || live_status.thermal_emergency) return;
            const auto fg = context_engine.resolve_foreground_app(topo.cgroups.top_app_procs_path);
            const bool changed = fg.pid != last_fg.pid || fg.package_name != last_fg.package_name;
            if (!changed && live_status.ctx.mode != ContextMode::LaunchBurst &&
                live_status.ctx.mode != ContextMode::Interactive) {
                return;
            }
            last_fg = fg;
            if (boot_dec.boot_settle_active || system_learner.is_observing()) {
                // Phase 1 (BOOT_SETTLE) or System Observation phase: observe foreground package only; 0 sysfs writes.
                live_status.ctx.foreground_pid = fg.pid;
                live_status.ctx.foreground_package = fg.package_name;
                return;
            }
            const uint64_t now_ms = steady_now_ms();
            ContextSignalInput sig{};
            sig.now_ms = now_ms;
            sig.screen_off = false;
            sig.thermal_guard = live_status.thermal_guard;
            sig.cpu_util_pct = live_status.cpu_util_pct;
            sig.gpu_busy_pct = live_status.gpu_busy_pct;
            sig.foreground_pid = fg.pid;
            sig.foreground_package = fg.package_name;
            sig.has_game_thread = fg.has_game_thread;
            sig.is_camera_app = config.enable_camera_boost && fg.is_camera_app;
            sig.has_media_thread = fg.has_media_thread;
            sig.refresh_hz = topo.refresh_hz;
            sig.low_battery_eco = live_status.low_battery_eco;
            const ContextMode prev_mode = live_status.ctx.mode;
            live_status.ctx = context_engine.evaluate(sig);
            live_status.autonomous_regime = compute_autonomous_regime(live_status);
            const bool is_launcher = ContextEngine::is_system_launcher_package(fg.package_name);
            const bool fg_learnable =
                !fg.package_name.empty() &&
                !is_launcher &&
                (fg.has_render_thread || fg.has_game_thread) &&
                !ContextEngine::is_background_system_service(fg.package_name);
            if (boot_dec.allow_learning && fg_learnable && live_status.ctx.newly_launched_app) {
                ++live_status.session.launch_bursts;
                app_dna.record_launch(fg.package_name, now_ms, to_dna_signature(fg.engine_class));
                live_status.app_dna_learned = app_dna.learned_count();
                const bool cam_launch = live_status.ctx.camera_boost_active && config.enable_camera_boost;
                decision_journal.record(
                    epoch_now_ms(),
                    cam_launch ? "uclamp" : "storage",
                    cam_launch ? "CameraBoost" : "LaunchBurst",
                    (cam_launch ? "Camera HAL + UI fast-launch: " : "Boosted ") +
                        (fg.package_name.empty() ? std::string("foreground app") : fg.package_name),
                    "verified", live_status.soc_temp, live_status.render_pressure, live_status.capacity_scale);
            }
            if (changed) {
                live_status.active_app_bias = fg_learnable ? app_dna.uclamp_bias_for(fg.package_name) : 1.0;
            }
            if (changed || live_status.ctx.mode != prev_mode) {
                if (boot_dec.allow_uclamp) {
                    const auto sf_tids = context_engine.resolve_surfaceflinger_tids();
                    const auto chain_tids = build_fg_chain_tids(fg, live_status.ctx.camera_boost_active);
                    thread_scheduler.apply(
                        live_status.ctx.mode, live_status.ctx.effective_profile,
                        live_status.capacity_scale, live_status.thermal_guard,
                        config.enable_frame_smoothness, sf_tids, chain_tids,
                        build_thread_demand(now_ms), fg.helper_tids);
                }
                const auto sysfs_ctx = build_sysfs_ctx(live_status.ctx, now_ms, fg);
                if (boot_dec.allow_storage_and_symbiotic) {
                    storage_memory.apply(
                        topo, sysfs_ctx, live_status.ctx.effective_profile,
                        config.enable_storage_burst, config.enable_memory_guard, now_ms,
                        build_storage_telemetry(last_mem_snap));
                }
                if (boot_dec.allow_envelope_and_semantic) {
                    thermal_envelope.apply(
                        topo, sysfs_ctx.mode, live_status.ctx.effective_profile,
                        live_status.capacity_scale, live_status.thermal_guard,
                        config.enable_thermal_pacing,
                        build_envelope_telemetry(), now_ms);
                    semantic_knobs.apply(
                        sysfs_ctx.mode, live_status.ctx.effective_profile,
                        live_status.capacity_scale, live_status.thermal_guard,
                        config.enable_thermal_pacing || config.enable_storage_burst,
                        last_mem_snap.valid ? last_mem_snap.available_ratio() : 0.45,
                        live_status.mem_psi.value_or(0.0), now_ms,
                        is_passive_media_only(live_status.ctx),
                        build_symbiotic_hints());
                }
                if (config.bypass_on_gaming) {
                    (void)longevity.apply_power_control(
                        config.bypass_charging,
                        live_status.ctx.mode == ContextMode::Gaming,
                        config.bypass_on_gaming,
                        config.charge_limit_pct);
                }
                live_status.thread_stats = thread_scheduler.stats();
                live_status.storage_stats = storage_memory.stats();
                live_status.envelope_stats = thermal_envelope.stats();
                live_status.semantic_stats = semantic_knobs.stats();
                live_status.contended_paths = collect_contended_paths(now_ms);
                live_status.oem_yielded_paths = oem_map.permanently_yielded_paths();
            }
        });

        // Main control path (default 1000 ms; adaptive 4s/10s during ScreenOff)
        const auto interval = std::chrono::milliseconds(std::clamp(config.temp_monitor_interval_ms, 1000u, 60000u));
        thermal_timer_fd = reactor.create_timerfd(interval, [&](uint32_t) {
            if (safety_halt_requested()) {
                reactor.stop();
                return;
            }
            const auto now_tp = std::chrono::steady_clock::now();
            const double elapsed = std::clamp(
                std::chrono::duration<double>(now_tp - last_thermal_tick).count(), 0.001, 60.0);
            last_thermal_tick = now_tp;
            run_control_tick(steady_now_ms(), elapsed);
        });
        active_thermal_interval_ms = static_cast<uint32_t>(interval.count());
        update_timer_cadence(last_screen_off, live_status.battery.charging, false, false);

        (void)write_status_snapshot(build_status_json(live_status), live_status_dir);
        emit_log(false, "[CFAE] CoreFlow Engine v6.2.2 Unified Autonomous Daemon started (mode=autonomous" +
                 std::string(", storage=") + HardwareProbe::storage_type_name(topo.primary_storage) +
                 ", hz=" + std::to_string(topo.refresh_hz) +
                 ", framePacing=" + (frame_pacing.supported() ? "yes" : "no") +
                 ", appDna=" + std::to_string(app_dna.learned_count()) +
                 ", semanticKnobs=" + std::to_string(semantic_knobs.stats().discovered_total) +
                 ", memBusNodes=" + std::to_string(topo.memory_bus_nodes.size()) +
                 ", oemYielded=" + std::to_string(oem_map.yielded_count()) +
                 ", perThreadUclamp=" + (thread_scheduler.stats().supported ? "yes" : "no") +
                 ", bypassSupported=" + (longevity.is_bypass_supported() ? "yes" : "no") +
                 ", ramStatus=" + (live_status_dir != state_dir ? "yes" : "no") +
                 ", aiBackend=" + live_status.ai_backend + ").");

        reactor.run();
    }

    // Guaranteed clean shutdown, cross-reboot state persistence & OEM baseline restoration
    input_source.stop();
    frame_bridge.stop();
    (void)app_dna.flush_if_dirty();
    (void)causal_verifier.flush_if_dirty();
    (void)edp_calibrator.flush_now();
    if (preloader_dirty) {
        (void)save_preloader_state(*preloader, preloader_pkg_map, state_dir);
    }
    thread_scheduler.reset_all();
    semantic_knobs.rollback_all();
    longevity.restore_oem_baseline();
    (void)baseline.rollback_all();
    live_status.running = false;
    live_status.pid = 0;
    live_status.locked_nodes = baseline.locked_node_count();
#ifdef COREFLOW_ENABLE_TEST_HOOKS
    if (sim_mode) {
        const size_t active_mutations = baseline.modified_node_count();
        const size_t j_entries = count_journal_entries(state_dir);
        const bool j_clear = journal_clear(state_dir);
        const uint32_t rem_tids = thread_scheduler.stats().active_boosted_tids;
        std::cout << "STOPPED {\"activeMutations\":" << active_mutations
                  << ",\"journalClear\":" << (j_clear ? "true" : "false")
                  << ",\"journalEntries\":" << j_entries
                  << ",\"remainingBoostedTids\":" << rem_tids
                  << ",\"lockedNodes\":" << live_status.locked_nodes
                  << ",\"bypassActive\":" << (longevity.is_bypass_active() ? "true" : "false")
                  << "}\n" << std::flush;
        return 0;
    }
#endif
    (void)write_status_snapshot(build_status_json(live_status), state_dir);
    if (live_status_dir != state_dir) {
        const std::string ram_status_path = live_status_dir + "/status.json";
        (void)::unlink(ram_status_path.c_str());
    }
    clear_pid(pid_lock);
    emit_log(false, "[CFAE] CoreFlow Engine v6.2.2 Unified Autonomous Daemon stopped; OEM baseline restored.");
    return 0;
}
