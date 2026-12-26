#include "coreflow/daemon_process.hpp"

#include "coreflow/config.hpp"
#include "coreflow/mount_topology.hpp"
#include "coreflow/telemetry_samplers.hpp"

#include <algorithm>
#include <atomic>
#include <cctype>
#include <cerrno>
#include <charconv>
#include <csignal>
#include <cstdlib>
#include <dirent.h>
#include <fcntl.h>
#include <iostream>
#include <set>
#include <sstream>
#include <sys/file.h>
#include <sys/stat.h>
#include <sys/statfs.h>
#include <sys/wait.h>
#include <unistd.h>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace coreflow::daemon {

namespace {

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

} // namespace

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

bool ensure_secure_state_dir(const char* dir) {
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

bool journal_clear(const std::string& state_dir) {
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

size_t count_journal_entries(const std::string& state_dir) {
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

bool write_status_snapshot(std::string_view payload, const std::string& state_dir) noexcept {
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
                          const std::string& state_dir) noexcept {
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
                          const std::string& state_dir) noexcept {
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

namespace {

bool is_valid_module_id(std::string_view id) noexcept {
    if (id.empty() || id.size() > 96U) return false;
    if (id == "." || id == ".." || id.find("..") != std::string_view::npos) return false;
    for (unsigned char c : id) {
        if (!(std::isalnum(c) || c == '.' || c == '_' || c == '-')) return false;
    }
    return true;
}

bool is_coreflow_self_module(std::string_view id) noexcept {
    std::string lower;
    lower.reserve(id.size());
    for (unsigned char c : id) lower.push_back(static_cast<char>(std::tolower(c)));
    return lower == "coreflow" || lower == "coreflow_engine" || lower == "cfae_framework" ||
           lower.find("coreflow") != std::string::npos || lower.find("cfae") != std::string::npos;
}

bool is_known_conflicting_module_id(std::string_view id) noexcept {
    if (!is_valid_module_id(id) || is_coreflow_self_module(id)) return false;
    std::string lower;
    lower.reserve(id.size());
    for (unsigned char c : id) lower.push_back(static_cast<char>(std::tolower(c)));
    static constexpr const char* kPatterns[] = {
        "encore", "uperf", "perfmtk", "fas-rs", "fas_rs", "fasrs",
        "ktweak", "fkm", "thermal_mod", "thermalmod", "disable_thermal",
        "ram_booster", "rambooster", "zram_swap", "zramswap", "magisk_ram",
        "scene", "lkt", "nfs", "gputurbo", "celestial", "gameopt",
        "magisk_opt", "performance_tweak", "cpu_tweak", "governor_tweak"
    };
    for (const char* pat : kPatterns) {
        if (lower.find(pat) != std::string::npos) return true;
    }
    return false;
}

std::string modules_root_dir() {
    const char* env_mod = std::getenv("COREFLOW_MODULES_DIR");
    return (env_mod && env_mod[0] != '\0') ? std::string(env_mod) : std::string("/data/adb/modules");
}

bool module_is_disabled_or_removed(const std::string& mod_dir) noexcept {
    const std::string disable_path = mod_dir + "/disable";
    const std::string remove_path = mod_dir + "/remove";
    return ::access(disable_path.c_str(), F_OK) == 0 || ::access(remove_path.c_str(), F_OK) == 0;
}

} // namespace

std::vector<std::string> detect_active_conflicting_modules() {
    std::set<std::string> found;
    const std::string mod_root = modules_root_dir();

    // 1. Live scan of /data/adb/modules/* (active, non-disabled modules matching known tuning/thermal/RAM conflicts)
    if (DIR* dp = ::opendir(mod_root.c_str())) {
        while (struct dirent* ent = ::readdir(dp)) {
            const std::string_view name(ent->d_name);
            if (!is_valid_module_id(name) || is_coreflow_self_module(name)) continue;
            const std::string mod_dir = mod_root + "/" + std::string(name);
            struct stat st{};
            if (::lstat(mod_dir.c_str(), &st) != 0 || !S_ISDIR(st.st_mode)) continue;
            if (module_is_disabled_or_removed(mod_dir)) continue;
            if (is_known_conflicting_module_id(name)) {
                found.insert(std::string(name));
            }
        }
        ::closedir(dp);
    }

    // 2. Merge with install-time detected_conflicts.json, filtering out any module now disabled/removed
    const char* env_dir = std::getenv("COREFLOW_STATE_DIR");
    const std::string state_dir = (env_dir && env_dir[0] != '\0') ? std::string(env_dir) : std::string(kStateDir);
    const std::string path = state_dir + "/detected_conflicts.json";
    UniqueFd fd(::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (fd.valid()) {
        struct stat st{};
        if (::fstat(fd.get(), &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0 && st.st_size <= 16384) {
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
            if (key != std::string::npos) {
                const size_t start = raw.find('[', key);
                const size_t end = raw.find(']', start);
                if (start != std::string::npos && end != std::string::npos && end > start) {
                    size_t pos = start + 1U;
                    while (pos < end) {
                        const size_t q1 = raw.find('"', pos);
                        if (q1 == std::string::npos || q1 >= end) break;
                        const size_t q2 = raw.find('"', q1 + 1U);
                        if (q2 == std::string::npos || q2 >= end) break;
                        const std::string id = raw.substr(q1 + 1U, q2 - q1 - 1U);
                        pos = q2 + 1U;
                        if (!is_valid_module_id(id) || is_coreflow_self_module(id)) continue;
                        const std::string mod_dir = mod_root + "/" + id;
                        struct stat mst{};
                        // If modules dir exists on this system, drop entries that were already disabled or uninstalled
                        if (::stat(mod_root.c_str(), &mst) == 0 && S_ISDIR(mst.st_mode)) {
                            struct stat dst{};
                            if (::lstat(mod_dir.c_str(), &dst) != 0 || !S_ISDIR(dst.st_mode)) continue;
                            if (module_is_disabled_or_removed(mod_dir)) continue;
                        }
                        found.insert(id);
                    }
                }
            }
        }
    }

    return std::vector<std::string>(found.begin(), found.end());
}

bool disable_conflicting_module(std::string_view module_id) {
    if (!is_valid_module_id(module_id) || is_coreflow_self_module(module_id)) return false;
    const std::string mod_dir = modules_root_dir() + "/" + std::string(module_id);
    struct stat st{};
    if (::lstat(mod_dir.c_str(), &st) != 0 || !S_ISDIR(st.st_mode)) return false;
    const std::string disable_path = mod_dir + "/disable";
    UniqueFd fd(::open(disable_path.c_str(), O_WRONLY | O_CREAT | O_CLOEXEC | O_NOFOLLOW, 0600));
    if (!fd.valid()) return false;
    (void)::fsync(fd.get());
    return true;
}

std::string read_conflicting_modules_json() {
    const auto mods = detect_active_conflicting_modules();
    if (mods.empty()) return "[]";
    std::ostringstream out;
    out << '[';
    for (size_t i = 0U; i < mods.size(); ++i) {
        if (i != 0U) out << ',';
        out << json_str(mods[i]);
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

void dispatch_tamper_broadcast(const TamperEvent& ev) noexcept {
    // Only dispatch IPC broadcast on Android environments with /system/bin/am present.
    if (::access("/system/bin/am", X_OK) != 0) return;
    const std::string payload = serialize_tamper_event_json(ev);
    constexpr const char* kPackages[] = {"io.coreflow.companion", "io.coreflow.companion.debug"};
    for (size_t idx = 0U; idx < 2U; ++idx) {
        const char* pkg = kPackages[idx];
        if (idx == 1U &&
            ::access("/data/data/io.coreflow.companion.debug", F_OK) != 0 &&
            ::access("/data/user/0/io.coreflow.companion.debug", F_OK) != 0) {
            continue;
        }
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

} // namespace coreflow::daemon
