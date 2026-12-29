#include "coreflow/v6/system_observation_learner.hpp"
#include "coreflow/unique_fd.hpp"

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <fcntl.h>
#include <fstream>
#include <sstream>
#include <sys/stat.h>
#include <unistd.h>

namespace coreflow::v6 {

namespace {

bool write_all_fd(int fd, std::string_view data) noexcept {
    size_t off = 0U;
    while (off < data.size()) {
        const ssize_t n = ::write(fd, data.data() + off, data.size() - off);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        off += static_cast<size_t>(n);
    }
    return true;
}

void sync_fd_best_effort(int fd) noexcept {
#ifdef COREFLOW_ENABLE_TEST_HOOKS
    const char* skip = std::getenv("COREFLOW_TEST_SKIP_FSYNC");
    if (skip != nullptr && skip[0] == '1' && skip[1] == '\0') {
        return;
    }
#endif
    while (::fsync(fd) < 0 && errno == EINTR) {}
}

std::string trim_copy(std::string s) {
    size_t start = 0U;
    while (start < s.size() && (s[start] == ' ' || s[start] == '\t' || s[start] == '\r' || s[start] == '\n')) {
        ++start;
    }
    size_t end = s.size();
    while (end > start && (s[end - 1U] == ' ' || s[end - 1U] == '\t' || s[end - 1U] == '\r' || s[end - 1U] == '\n')) {
        --end;
    }
    return s.substr(start, end - start);
}

uint64_t parse_u64_safe(const std::string& s, uint64_t fallback = 0ULL) noexcept {
    if (s.empty()) return fallback;
    char* end = nullptr;
    const unsigned long long v = std::strtoull(s.c_str(), &end, 10);
    if (end == s.c_str() || (end != nullptr && *end != '\0')) return fallback;
    return static_cast<uint64_t>(v);
}

double parse_double_safe(const std::string& s, double fallback = 0.0) noexcept {
    if (s.empty()) return fallback;
    char* end = nullptr;
    const double v = std::strtod(s.c_str(), &end);
    if (end == s.c_str() || !std::isfinite(v)) return fallback;
    return v;
}

uint32_t popcount4(uint32_t mask) noexcept {
    uint32_t c = 0U;
    for (uint32_t i = 0U; i < 4U; ++i) {
        if ((mask & (1U << i)) != 0U) ++c;
    }
    return c;
}

std::string format_gb(uint64_t bytes) {
    const double gb = static_cast<double>(bytes) / (1024.0 * 1024.0 * 1024.0);
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%.1f GB", gb);
    return std::string(buf);
}

std::string format_hours(uint64_t sec) {
    const double h = static_cast<double>(sec) / 3600.0;
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%.1fh", h);
    return std::string(buf);
}

} // namespace

const char* SystemObservationLearner::step_status_str(LearningStepStatus s) noexcept {
    switch (s) {
        case LearningStepStatus::Pending: return "pending";
        case LearningStepStatus::InProgress: return "in_progress";
        case LearningStepStatus::Completed: return "completed";
    }
    return "pending";
}

bool SystemObservationLearner::load_state_file() noexcept {
    if (state_path_.empty()) return false;
    std::ifstream in(state_path_);
    if (!in.is_open()) return false;

    std::string stored_engine;
    std::string stored_prev;
    std::string stored_kernel;
    std::string stored_rom;
    bool has_format = false;

    std::string line;
    while (std::getline(in, line)) {
        const size_t eq = line.find('=');
        if (eq == std::string::npos || eq == 0U) continue;
        const std::string k = trim_copy(line.substr(0U, eq));
        const std::string v = trim_copy(line.substr(eq + 1U));
        if (k == "format" && v == "CFSL1") {
            has_format = true;
        } else if (k == "engine_version") {
            stored_engine = v;
        } else if (k == "previous_version") {
            stored_prev = v;
        } else if (k == "kernel_version") {
            stored_kernel = v;
        } else if (k == "rom_fingerprint") {
            stored_rom = v;
        } else if (k == "observing") {
            observing_ = (v == "1" || v == "true");
        } else if (k == "trigger") {
            trigger_ = v;
        } else if (k == "started_epoch_ms") {
            started_epoch_ms_ = parse_u64_safe(v, 0ULL);
        } else if (k == "completed_epoch_ms") {
            completed_epoch_ms_ = parse_u64_safe(v, 0ULL);
        } else if (k == "active_observed_sec") {
            active_observed_sec_ = parse_u64_safe(v, 0ULL);
        } else if (k == "mem_samples") {
            mem_samples_ = parse_u64_safe(v, 0ULL);
        } else if (k == "time_buckets_mask") {
            time_buckets_mask_ = static_cast<uint32_t>(parse_u64_safe(v, 0ULL) & 0xFU);
        } else if (k == "baseline_avg_mem_health") {
            baseline_avg_mem_health_ = std::clamp(parse_double_safe(v, 80.0), 10.0, 100.0);
        } else if (k == "baseline_reclaim_storm_rate") {
            baseline_reclaim_storm_rate_ = std::clamp(parse_double_safe(v, 0.0), 0.0, 1.0);
        } else if (k == "self_eval_count") {
            self_eval_.eval_count = static_cast<uint32_t>(parse_u64_safe(v, 0ULL));
        } else if (k == "last_eval_epoch_ms") {
            self_eval_.last_eval_epoch_ms = parse_u64_safe(v, 0ULL);
        } else if (k == "self_eval_health_score") {
            self_eval_.health_score = static_cast<uint32_t>(std::clamp<uint64_t>(parse_u64_safe(v, 100ULL), 0ULL, 100ULL));
        } else if (k == "self_eval_drift") {
            self_eval_.drift_detected = (v == "1" || v == "true");
        } else if (k == "self_eval_mem_drift") {
            self_eval_.memory_drift_detected = (v == "1" || v == "true");
        } else if (k == "self_eval_thermal_drift") {
            self_eval_.thermal_drift_detected = (v == "1" || v == "true");
        } else if (k == "self_eval_summary") {
            if (!v.empty()) self_eval_.summary = v;
        }
    }

    if (!has_format) return false;
    previous_version_ = stored_prev;
    // Expose loaded identity temporarily via member fields for initialize() comparison.
    engine_version_ = stored_engine;
    kernel_version_ = stored_kernel;
    rom_fingerprint_ = stored_rom;
    return true;
}

bool SystemObservationLearner::persist_state_file() noexcept {
    if (state_dir_.empty() || state_path_.empty()) return false;

    std::ostringstream out;
    out << "format=CFSL1\n"
        << "engine_version=" << engine_version_ << "\n"
        << "previous_version=" << previous_version_ << "\n"
        << "kernel_version=" << kernel_version_ << "\n"
        << "rom_fingerprint=" << rom_fingerprint_ << "\n"
        << "observing=" << (observing_ ? "1" : "0") << "\n"
        << "trigger=" << trigger_ << "\n"
        << "started_epoch_ms=" << started_epoch_ms_ << "\n"
        << "completed_epoch_ms=" << completed_epoch_ms_ << "\n"
        << "active_observed_sec=" << active_observed_sec_ << "\n"
        << "mem_samples=" << mem_samples_ << "\n"
        << "time_buckets_mask=" << time_buckets_mask_ << "\n"
        << "baseline_avg_mem_health=" << baseline_avg_mem_health_ << "\n"
        << "baseline_reclaim_storm_rate=" << baseline_reclaim_storm_rate_ << "\n"
        << "self_eval_count=" << self_eval_.eval_count << "\n"
        << "last_eval_epoch_ms=" << self_eval_.last_eval_epoch_ms << "\n"
        << "self_eval_health_score=" << self_eval_.health_score << "\n"
        << "self_eval_drift=" << (self_eval_.drift_detected ? "1" : "0") << "\n"
        << "self_eval_mem_drift=" << (self_eval_.memory_drift_detected ? "1" : "0") << "\n"
        << "self_eval_thermal_drift=" << (self_eval_.thermal_drift_detected ? "1" : "0") << "\n"
        << "self_eval_summary=" << self_eval_.summary << "\n";
    const std::string payload = out.str();

    UniqueFd dir(::open(state_dir_.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW));
    if (!dir.valid()) return false;
    const std::string tmp_name = std::string(kStateFilename) + ".tmp." + std::to_string(::getpid());
    UniqueFd fd(::openat(dir.get(), tmp_name.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600));
    if (!fd.valid()) return false;
    if (!write_all_fd(fd.get(), payload)) {
        fd.reset();
        (void)::unlinkat(dir.get(), tmp_name.c_str(), 0);
        return false;
    }
    sync_fd_best_effort(fd.get());
    fd.reset();
    if (::renameat(dir.get(), tmp_name.c_str(), dir.get(), kStateFilename) != 0) {
        (void)::unlinkat(dir.get(), tmp_name.c_str(), 0);
        return false;
    }
    sync_fd_best_effort(dir.get());
    return true;
}

void SystemObservationLearner::initialize(const std::string& state_dir,
                                          const std::string& engine_version,
                                          const std::string& kernel_version,
                                          const std::string& rom_fingerprint,
                                          uint64_t now_epoch_ms,
                                          bool skip_initial_observation) noexcept {
    state_dir_ = state_dir;
    state_path_ = state_dir.empty() ? "" : (state_dir + "/" + kStateFilename);
    initialized_ = true;

    const bool loaded = load_state_file();
    const std::string stored_engine = loaded ? engine_version_ : "";
    const std::string stored_kernel = loaded ? kernel_version_ : "";
    const std::string stored_rom = loaded ? rom_fingerprint_ : "";

    engine_version_ = engine_version;
    kernel_version_ = kernel_version;
    rom_fingerprint_ = rom_fingerprint;

    if (skip_initial_observation) {
        observing_ = false;
        trigger_ = "completed";
        if (started_epoch_ms_ == 0ULL) started_epoch_ms_ = now_epoch_ms;
        if (completed_epoch_ms_ == 0ULL) completed_epoch_ms_ = now_epoch_ms;
        self_eval_.summary = "Autonomous self-evaluation active";
        refresh_snapshot(nullptr, now_epoch_ms);
        return;
    }

    auto reset_fresh_observation_state = [&]() noexcept {
        observing_ = true;
        started_epoch_ms_ = now_epoch_ms;
        completed_epoch_ms_ = 0ULL;
        active_observed_sec_ = 0ULL;
        mem_samples_ = 0ULL;
        time_buckets_mask_ = 0U;
        baseline_avg_mem_health_ = 80.0;
        baseline_reclaim_storm_rate_ = 0.0;
        storm_ticks_window_ = 0ULL;
        eval_ticks_window_ = 0ULL;
        thermal_guard_ticks_window_ = 0ULL;
        mem_health_sum_window_ = 0.0;
        self_eval_ = SelfEvaluationSnapshot{};
        last_persist_epoch_ms_ = now_epoch_ms;
    };

    if (!loaded) {
        reset_fresh_observation_state();
        trigger_ = "fresh_install";
        previous_version_.clear();
        (void)persist_state_file();
    } else if (!stored_engine.empty() && stored_engine != engine_version) {
        reset_fresh_observation_state();
        trigger_ = "version_upgrade";
        previous_version_ = stored_engine;
        self_eval_.summary = "Active calibration overlay after upgrade from v" + stored_engine;
        (void)persist_state_file();
    } else if (!stored_kernel.empty() && !kernel_version.empty() && stored_kernel != kernel_version) {
        reset_fresh_observation_state();
        trigger_ = "kernel_changed";
        previous_version_ = stored_engine;
        self_eval_.summary = "Active calibration overlay after kernel change";
        (void)persist_state_file();
    } else if (!stored_rom.empty() && !rom_fingerprint.empty() && stored_rom != rom_fingerprint) {
        reset_fresh_observation_state();
        trigger_ = "rom_changed";
        previous_version_ = stored_engine;
        self_eval_.summary = "Active calibration overlay after ROM update";
        (void)persist_state_file();
    } else {
        if (started_epoch_ms_ == 0ULL) started_epoch_ms_ = now_epoch_ms;
        last_persist_epoch_ms_ = now_epoch_ms;
        // Auto-sanitize legacy pre-upgrade self_evaluation flags if loaded from an older CFSL1 file
        // while the active calibration overlay is still running.
        if (observing_ &&
            (self_eval_.eval_count > 0U ||
             self_eval_.drift_detected ||
             self_eval_.memory_drift_detected ||
             self_eval_.thermal_drift_detected ||
             self_eval_.summary.rfind("Re-observing", 0U) == 0U)) {
            self_eval_ = SelfEvaluationSnapshot{};
            if (trigger_ == "version_upgrade" && !previous_version_.empty()) {
                self_eval_.summary = "Active calibration overlay after upgrade from v" + previous_version_;
            } else if (trigger_ == "kernel_changed") {
                self_eval_.summary = "Active calibration overlay after kernel change";
            } else if (trigger_ == "rom_changed") {
                self_eval_.summary = "Active calibration overlay after ROM update";
            } else {
                self_eval_.summary = "Active calibration overlay";
            }
            (void)persist_state_file();
        }
    }

    refresh_snapshot(nullptr, now_epoch_ms);
}

void SystemObservationLearner::reload_from_disk(const std::string& engine_version,
                                                const std::string& kernel_version,
                                                const std::string& rom_fingerprint,
                                                uint64_t now_epoch_ms) noexcept {
    if (state_path_.empty()) return;
    if (!load_state_file()) return;
    engine_version_ = engine_version;
    kernel_version_ = kernel_version;
    rom_fingerprint_ = rom_fingerprint;
    if (started_epoch_ms_ == 0ULL) started_epoch_ms_ = now_epoch_ms;
    if (observing_ &&
        (self_eval_.eval_count > 0U ||
         self_eval_.drift_detected ||
         self_eval_.memory_drift_detected ||
         self_eval_.thermal_drift_detected)) {
        self_eval_ = SelfEvaluationSnapshot{};
        self_eval_.summary = "Active calibration overlay";
    }
    refresh_snapshot(nullptr, now_epoch_ms);
}

bool SystemObservationLearner::observe_tick(const SystemObservationInput& in) noexcept {
    if (!initialized_) return false;
    const uint64_t now_ms = in.now_epoch_ms;
    const uint64_t dt_sec = std::clamp<uint64_t>(in.tick_delta_sec, 1ULL, 30ULL);

    // NTP/RTC backward wall-clock jump guard: prevent stalled persistence or stalled self-evaluation.
    if (now_ms > 0ULL) {
        if (last_persist_epoch_ms_ > now_ms) last_persist_epoch_ms_ = now_ms;
        if (self_eval_.last_eval_epoch_ms > now_ms) self_eval_.last_eval_epoch_ms = now_ms;
        if (observing_ && started_epoch_ms_ > now_ms) started_epoch_ms_ = now_ms;
    }

    if (in.time_bucket_index < 4U && !in.screen_off) {
        time_buckets_mask_ |= (1U << in.time_bucket_index);
    }

    bool graduated_now = false;

    if (observing_) {
        if (!in.boot_settle_active) {
            if (!in.screen_off) {
                active_observed_sec_ += dt_sec;
                ++mem_samples_;
                // Exponential moving baseline for memory health & storm rate during pure OEM observation
                const double alpha = (mem_samples_ < 20ULL) ? (1.0 / static_cast<double>(mem_samples_)) : 0.02;
                baseline_avg_mem_health_ = baseline_avg_mem_health_ * (1.0 - alpha) +
                                           static_cast<double>(in.memory_health_pct) * alpha;
                const double storm_ind = in.direct_reclaim_storm ? 1.0 : 0.0;
                baseline_reclaim_storm_rate_ = baseline_reclaim_storm_rate_ * (1.0 - alpha) + storm_ind * alpha;
            }
        }

        refresh_snapshot(&in, now_ms);

        // Graduation rule:
        // - Must observe at least 24 hours (kMinObservationSec) AND complete first 5 steps, OR
        // - Reached 48 hours maximum observation window (kMaxObservationSec).
        const uint64_t elapsed_sec = snapshot_.elapsed_sec;
        const bool first_five_done =
            snapshot_.steps[0].status == LearningStepStatus::Completed &&
            snapshot_.steps[1].status == LearningStepStatus::Completed &&
            snapshot_.steps[2].status == LearningStepStatus::Completed &&
            snapshot_.steps[3].status == LearningStepStatus::Completed &&
            snapshot_.steps[4].status == LearningStepStatus::Completed;

        if ((elapsed_sec >= kMinObservationSec && first_five_done) ||
            elapsed_sec >= kMaxObservationSec) {
            observing_ = false;
            completed_epoch_ms_ = now_ms;
            graduated_now = true;
            self_eval_.last_eval_epoch_ms = now_ms;
            self_eval_.health_score = static_cast<uint32_t>(std::clamp(std::lround(baseline_avg_mem_health_), 50L, 100L));
            self_eval_.drift_detected = false;
            self_eval_.memory_drift_detected = false;
            self_eval_.thermal_drift_detected = false;
            self_eval_.summary = "Initial observation complete (" + format_hours(elapsed_sec) +
                                 "); autonomous optimization & self-evaluation active";
            refresh_snapshot(&in, now_ms);
            last_persist_epoch_ms_ = now_ms;
            (void)persist_state_file();
        } else if (now_ms >= last_persist_epoch_ms_ + kPersistIntervalSec * 1000ULL) {
            last_persist_epoch_ms_ = now_ms;
            (void)persist_state_file();
        }
    } else {
        // Continuous independent self-evaluation after activation
        if (!in.screen_off && !in.boot_settle_active) {
            ++eval_ticks_window_;
            mem_health_sum_window_ += static_cast<double>(in.memory_health_pct);
            if (in.direct_reclaim_storm) ++storm_ticks_window_;
            if (in.thermal_guard) ++thermal_guard_ticks_window_;
        }

        const bool periodic_due = (self_eval_.last_eval_epoch_ms == 0ULL) ||
                                  (now_ms >= self_eval_.last_eval_epoch_ms + kSelfEvalIntervalSec * 1000ULL);
        const bool drift_recovery_due =
            self_eval_.drift_detected && eval_ticks_window_ >= 30ULL &&
            (now_ms >= self_eval_.last_eval_epoch_ms + kDriftRecoveryEvalIntervalSec * 1000ULL);
        const bool storm_anomaly = (eval_ticks_window_ >= 30ULL && storm_ticks_window_ >= 15ULL &&
                                    now_ms >= self_eval_.last_eval_epoch_ms + 300ULL * 1000ULL);
        if (periodic_due || drift_recovery_due || storm_anomaly) {
            run_self_evaluation(in);
            last_persist_epoch_ms_ = now_ms;
            (void)persist_state_file();
        }
        refresh_snapshot(&in, now_ms);
    }

    return graduated_now;
}

void SystemObservationLearner::run_self_evaluation(const SystemObservationInput& in) noexcept {
    ++self_eval_.eval_count;
    self_eval_.last_eval_epoch_ms = in.now_epoch_ms;

    const double avg_mem = (eval_ticks_window_ > 0ULL)
        ? (mem_health_sum_window_ / static_cast<double>(eval_ticks_window_))
        : static_cast<double>(in.memory_health_pct);
    const double storm_rate = (eval_ticks_window_ > 0ULL)
        ? (static_cast<double>(storm_ticks_window_) / static_cast<double>(eval_ticks_window_))
        : (in.direct_reclaim_storm ? 1.0 : 0.0);
    const double tg_rate = (eval_ticks_window_ > 0ULL)
        ? (static_cast<double>(thermal_guard_ticks_window_) / static_cast<double>(eval_ticks_window_))
        : (in.thermal_guard ? 1.0 : 0.0);

    // Score out of 100 combining memory health, reclaim stability, thermal headroom, and causal domains
    double score = 100.0;
    score -= std::clamp((85.0 - avg_mem) * 0.65, 0.0, 35.0);
    score -= std::clamp(storm_rate * 40.0, 0.0, 30.0);
    score -= std::clamp(tg_rate * 35.0, 0.0, 25.0);
    if (in.thermal_headroom_mw < -250.0) score -= 10.0;
    if (in.causal_bypassed_count > in.causal_effective_count && in.causal_bypassed_count >= 2U) {
        score -= 8.0;
    }
    self_eval_.health_score = static_cast<uint32_t>(std::clamp(std::lround(score), 10L, 100L));

    const bool mem_drift = (avg_mem + 15.0 < baseline_avg_mem_health_) ||
                           (storm_rate > baseline_reclaim_storm_rate_ + 0.20);
    const bool thermal_drift = (tg_rate > 0.15) || (in.thermal_headroom_mw < -400.0);
    self_eval_.memory_drift_detected = mem_drift;
    self_eval_.thermal_drift_detected = thermal_drift;
    self_eval_.drift_detected = mem_drift || thermal_drift;

    std::ostringstream ss;
    if (self_eval_.drift_detected) {
        ss << "Drift detected (score " << self_eval_.health_score << "/100): ";
        if (mem_drift) ss << "elevated memory pressure vs baseline; ";
        if (thermal_drift) ss << "thermal headroom constrained; ";
        ss << "self-adjusting pacing & causal domains";
    } else {
        ss << "Healthy (score " << self_eval_.health_score << "/100): mem "
           << static_cast<int>(std::lround(avg_mem)) << "%, "
           << in.causal_effective_count << " effective causal domains, "
           << in.app_dna_learned << " apps profiled";
    }
    self_eval_.summary = ss.str();

    eval_ticks_window_ = 0ULL;
    storm_ticks_window_ = 0ULL;
    thermal_guard_ticks_window_ = 0ULL;
    mem_health_sum_window_ = 0.0;
}

bool SystemObservationLearner::skip_observation(uint64_t now_epoch_ms) noexcept {
    observing_ = false;
    completed_epoch_ms_ = now_epoch_ms;
    self_eval_.last_eval_epoch_ms = now_epoch_ms;
    self_eval_.drift_detected = false;
    self_eval_.memory_drift_detected = false;
    self_eval_.thermal_drift_detected = false;
    self_eval_.summary = "Observation skipped by user; autonomous self-evaluation active";
    refresh_snapshot(nullptr, now_epoch_ms);
    return persist_state_file();
}

bool SystemObservationLearner::restart_observation(uint64_t now_epoch_ms, const std::string& reason) noexcept {
    observing_ = true;
    trigger_ = reason;
    started_epoch_ms_ = now_epoch_ms;
    completed_epoch_ms_ = 0ULL;
    active_observed_sec_ = 0ULL;
    mem_samples_ = 0ULL;
    time_buckets_mask_ = 0U;
    baseline_avg_mem_health_ = 80.0;
    baseline_reclaim_storm_rate_ = 0.0;
    storm_ticks_window_ = 0ULL;
    eval_ticks_window_ = 0ULL;
    thermal_guard_ticks_window_ = 0ULL;
    mem_health_sum_window_ = 0.0;
    self_eval_ = SelfEvaluationSnapshot{};
    self_eval_.summary = "Active calibration & self-correction overlay (1-2 day cycle)";
    refresh_snapshot(nullptr, now_epoch_ms);
    return persist_state_file();
}

bool SystemObservationLearner::flush_now() noexcept {
    if (!initialized_ || state_dir_.empty() || state_path_.empty()) return false;
    return persist_state_file();
}

bool SystemObservationLearner::write_skip_command(const std::string& state_dir,
                                                  const std::string& engine_version,
                                                  const std::string& kernel_version,
                                                  const std::string& rom_fingerprint,
                                                  uint64_t now_epoch_ms) noexcept {
    SystemObservationLearner learner;
    learner.initialize(state_dir, engine_version, kernel_version, rom_fingerprint, now_epoch_ms, false);
    return learner.skip_observation(now_epoch_ms);
}

bool SystemObservationLearner::write_restart_command(const std::string& state_dir,
                                                     const std::string& engine_version,
                                                     const std::string& kernel_version,
                                                     const std::string& rom_fingerprint,
                                                     uint64_t now_epoch_ms) noexcept {
    SystemObservationLearner learner;
    learner.initialize(state_dir, engine_version, kernel_version, rom_fingerprint, now_epoch_ms, false);
    return learner.restart_observation(now_epoch_ms, "manual_restart");
}

void SystemObservationLearner::refresh_snapshot(const SystemObservationInput* in, uint64_t now_epoch_ms) noexcept {
    SystemLearningSnapshot s{};
    s.active = observing_;
    s.phase = observing_ ? "observing" : "active_self_evaluating";
    s.trigger = trigger_;
    s.previous_version = previous_version_;
    s.current_version = engine_version_;
    s.started_epoch_ms = started_epoch_ms_;
    s.active_observed_sec = active_observed_sec_;
    s.min_window_sec = kMinObservationSec;
    s.max_window_sec = kMaxObservationSec;
    s.self_evaluation = self_eval_;

    const uint64_t ref_end_ms = (!observing_ && completed_epoch_ms_ >= started_epoch_ms_)
        ? completed_epoch_ms_
        : now_epoch_ms;
    s.elapsed_sec = (ref_end_ms >= started_epoch_ms_ && started_epoch_ms_ > 0ULL)
        ? ((ref_end_ms - started_epoch_ms_) / 1000ULL)
        : 0ULL;
    s.remaining_sec = observing_
        ? (s.elapsed_sec < kMinObservationSec ? (kMinObservationSec - s.elapsed_sec) : 0ULL)
        : 0ULL;

    const uint32_t buckets_seen = popcount4(time_buckets_mask_);

    // Step 0: Hardware & OEM Baseline Mapping
    {
        auto& st = s.steps[0];
        st.id = "hardware_baseline";
        const bool hw_ready = !observing_ || (in != nullptr && !in->boot_settle_active);
        st.status = hw_ready ? LearningStepStatus::Completed : LearningStepStatus::InProgress;
        st.progress_pct = hw_ready ? 100U : 50U;
        if (in != nullptr && !in->soc_model.empty()) {
            std::ostringstream d;
            d << in->soc_model;
            if (in->umbrella_detected) d << " | Umbrella Kernel";
            if (in->zram_bytes > 0ULL) d << " | ZRAM " << format_gb(in->zram_bytes);
            if (in->baseline_swappiness > 0U) d << " | OEM swappiness " << in->baseline_swappiness;
            st.detail = d.str();
        } else {
            st.detail = hw_ready ? "Hardware topology & OEM sysfs baselines mapped"
                                 : "Waiting for post-boot quiescence to snapshot OEM baselines";
        }
    }

    // Step 1: Thermal & Chassis Power Characterization
    {
        auto& st = s.steps[1];
        st.id = "thermal_characterization";
        if (!observing_) {
            st.status = LearningStepStatus::Completed;
            st.progress_pct = 100U;
            st.detail = (in != nullptr && in->sustainable_power_mw > 0.0)
                ? ("Calibrated (" + std::to_string(in->thermal_model_confidence) + "% conf, ~" +
                   std::to_string(static_cast<int>(std::lround(in->sustainable_power_mw))) + " mW sustainable)")
                : "Thermal envelope & chassis power model calibrated";
        } else {
            const uint32_t conf = in != nullptr ? in->thermal_model_confidence : 0U;
            const double time_p = std::clamp(static_cast<double>(s.elapsed_sec) / (18.0 * 3600.0), 0.0, 1.0);
            const double conf_p = std::clamp(static_cast<double>(conf) / 55.0, 0.0, 1.0);
            const bool done = (in != nullptr && in->thermal_model_valid && conf >= 55U) ||
                              (s.elapsed_sec >= kMinObservationSec);
            st.status = done ? LearningStepStatus::Completed
                             : (s.steps[0].status == LearningStepStatus::Completed ? LearningStepStatus::InProgress : LearningStepStatus::Pending);
            st.progress_pct = done ? 100U : static_cast<uint32_t>(std::clamp(std::lround(std::max(conf_p, time_p) * 100.0), 5L, 99L));
            st.detail = "Thermal confidence " + std::to_string(conf) + "% (" +
                        std::to_string(in != nullptr ? in->thermal_model_steps : 0ULL) + " samples)";
        }
    }

    // Step 2: Silicon EDP Efficiency Profiling
    {
        auto& st = s.steps[2];
        st.id = "silicon_edp_profiling";
        if (!observing_) {
            st.status = LearningStepStatus::Completed;
            st.progress_pct = 100U;
            st.detail = (in != nullptr && in->edp_populated_bins > 0U)
                ? ("EDP knee profiled (" + std::to_string(in->edp_populated_bins) + " bins, " +
                   std::to_string(in->edp_confidence) + "% conf)")
                : "Silicon V/f efficiency knee profiled";
        } else {
            const uint32_t bins = in != nullptr ? in->edp_populated_bins : 0U;
            const uint32_t conf = in != nullptr ? in->edp_confidence : 0U;
            const bool done = (in != nullptr && in->edp_calibrated && bins >= 4U) ||
                              (s.elapsed_sec >= kMinObservationSec);
            const double bin_p = std::clamp(static_cast<double>(bins) / 5.0, 0.0, 1.0);
            const double time_p = std::clamp(static_cast<double>(s.elapsed_sec) / (24.0 * 3600.0), 0.0, 1.0);
            st.status = done ? LearningStepStatus::Completed
                             : (s.steps[0].status == LearningStepStatus::Completed ? LearningStepStatus::InProgress : LearningStepStatus::Pending);
            st.progress_pct = done ? 100U : static_cast<uint32_t>(std::clamp(std::lround(std::max(bin_p, time_p) * 100.0), 5L, 99L));
            st.detail = std::to_string(bins) + "/8 V/f bins populated (" + std::to_string(conf) + "% conf)";
        }
    }

    // Step 3: Memory, ZRAM & Storage Pattern Observation
    {
        auto& st = s.steps[3];
        st.id = "memory_storage_baseline";
        if (!observing_) {
            st.status = LearningStepStatus::Completed;
            st.progress_pct = 100U;
            st.detail = "Baseline mem health " + std::to_string(static_cast<int>(std::lround(baseline_avg_mem_health_))) +
                        "% (" + std::to_string(mem_samples_) + " active observations)";
        } else {
            const bool done = (mem_samples_ >= 600ULL && s.elapsed_sec >= 12ULL * 3600ULL) ||
                              (s.elapsed_sec >= kMinObservationSec);
            const double sample_p = std::clamp(static_cast<double>(mem_samples_) / 600.0, 0.0, 1.0);
            const double time_p = std::clamp(static_cast<double>(s.elapsed_sec) / (12.0 * 3600.0), 0.0, 1.0);
            const double pct = std::min(sample_p, time_p) * 0.5 + std::max(sample_p, time_p) * 0.5;
            st.status = done ? LearningStepStatus::Completed
                             : (mem_samples_ > 0ULL ? LearningStepStatus::InProgress : LearningStepStatus::Pending);
            st.progress_pct = done ? 100U : static_cast<uint32_t>(std::clamp(std::lround(pct * 100.0), 0L, 99L));
            st.detail = "Observed " + std::to_string(mem_samples_) + " samples | avg health " +
                        std::to_string(static_cast<int>(std::lround(baseline_avg_mem_health_))) + "%";
        }
    }

    // Step 4: User Usage Habits & App DNA Learning
    {
        auto& st = s.steps[4];
        st.id = "usage_app_dna";
        const uint32_t apps = in != nullptr ? in->app_dna_learned : 0U;
        if (!observing_) {
            st.status = LearningStepStatus::Completed;
            st.progress_pct = 100U;
            st.detail = std::to_string(apps) + " apps learned across " + std::to_string(std::max(buckets_seen, 1U)) + "/4 daily periods";
        } else {
            const bool done = (s.elapsed_sec >= kMinObservationSec && (apps >= 3U || buckets_seen >= 2U)) ||
                              (s.elapsed_sec >= 36ULL * 3600ULL);
            const double time_p = std::clamp(static_cast<double>(s.elapsed_sec) / static_cast<double>(kMinObservationSec), 0.0, 1.0);
            const double app_p = std::clamp(static_cast<double>(apps) / 5.0, 0.0, 1.0);
            const double bucket_p = std::clamp(static_cast<double>(buckets_seen) / 3.0, 0.0, 1.0);
            const double pct = time_p * 0.50 + app_p * 0.25 + bucket_p * 0.25;
            st.status = done ? LearningStepStatus::Completed
                             : (s.elapsed_sec > 0ULL || apps > 0U ? LearningStepStatus::InProgress : LearningStepStatus::Pending);
            st.progress_pct = done ? 100U : static_cast<uint32_t>(std::clamp(std::lround(pct * 100.0), 0L, 99L));
            st.detail = std::to_string(apps) + " apps | " + std::to_string(buckets_seen) + "/4 time periods | " +
                        format_hours(s.elapsed_sec) + " / 24-48h";
        }
    }

    // Step 5: Autonomous Readiness & Activation
    {
        auto& st = s.steps[5];
        st.id = "autonomous_readiness";
        if (!observing_) {
            st.status = LearningStepStatus::Completed;
            st.progress_pct = 100U;
            st.detail = "Autonomous engine active with continuous 6h self-evaluation";
        } else {
            const double time_p = std::clamp(static_cast<double>(s.elapsed_sec) / static_cast<double>(kMinObservationSec), 0.0, 1.0);
            st.status = (s.steps[1].status == LearningStepStatus::Completed &&
                         s.steps[3].status == LearningStepStatus::Completed)
                ? LearningStepStatus::InProgress
                : LearningStepStatus::Pending;
            st.progress_pct = static_cast<uint32_t>(std::clamp(std::lround(time_p * 95.0), 0L, 95L));
            st.detail = "Engine active now | self-correction calibration (" + format_hours(s.remaining_sec) + " left)";
        }
    }

    uint32_t completed = 0U;
    uint32_t sum_pct = 0U;
    std::string active_step = "autonomous_readiness";
    for (const auto& st : s.steps) {
        if (st.status == LearningStepStatus::Completed) ++completed;
        sum_pct += st.progress_pct;
        if (active_step == "autonomous_readiness" && st.status != LearningStepStatus::Completed) {
            active_step = st.id;
        }
    }
    s.completed_steps = completed;
    s.total_steps = static_cast<uint32_t>(s.steps.size());
    s.overall_progress_pct = observing_
        ? std::min<uint32_t>(99U, sum_pct / s.total_steps)
        : 100U;
    s.current_step_id = active_step;

    snapshot_ = std::move(s);
}

} // namespace coreflow::v6
