/**
 * @file storage_memory_actuator.cpp
 * @brief CoreFlow v5 Pillar 3B: Zero-Fixed-Value Dynamic UFS/eMMC Burst, Background QoS, MGLRU Anti-Stutter, and Smart Pre-Read.
 * @license Apache-2.0
 */
#include "coreflow/v5/storage_memory_actuator.hpp"
#include "coreflow/types.hpp"

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <fcntl.h>
#include <sstream>
#include <string_view>
#include <sys/stat.h>
#include <unistd.h>
#include <unordered_set>

namespace coreflow::v5 {

namespace {

std::string read_first_line_raw(const std::string& path) {
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    if (fd < 0) return {};
    char buf[256];
    std::string out;
    const ssize_t n = ::read(fd, buf, sizeof(buf));
    (void)::close(fd);
    if (n <= 0) return {};
    out.assign(buf, static_cast<size_t>(n));
    const auto nl = out.find('\n');
    if (nl != std::string::npos) out.resize(nl);
    while (!out.empty() && (out.back() == '\r' || out.back() == ' ' || out.back() == '\t')) out.pop_back();
    size_t start = 0;
    while (start < out.size() && (out[start] == ' ' || out[start] == '\t')) ++start;
    return out.substr(start);
}

std::string read_maps_bounded(const std::string& path, size_t max_bytes = 128U * 1024U) {
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    if (fd < 0) return {};
    char buf[4096];
    std::string out;
    while (out.size() < max_bytes) {
        const ssize_t n = ::read(fd, buf, std::min(sizeof(buf), max_bytes - out.size()));
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        out.append(buf, static_cast<size_t>(n));
    }
    (void)::close(fd);
    return out;
}

bool ends_with(std::string_view text, std::string_view suffix) noexcept {
    return text.size() >= suffix.size() &&
           text.substr(text.size() - suffix.size()) == suffix;
}

bool is_prefetchable_asset_path(std::string_view path, bool allow_any_root) noexcept {
    if (path.empty() || path.front() != '/') return false;
    if (path.find("..") != std::string_view::npos) return false;
    const bool valid_ext = ends_with(path, ".apk") || ends_with(path, ".odex") ||
                           ends_with(path, ".vdex") || ends_with(path, ".art") ||
                           ends_with(path, ".so");
    if (!valid_ext) return false;
    if (allow_any_root) return true;
    return path.rfind("/data/app/", 0) == 0 ||
           path.rfind("/system/", 0) == 0 ||
           path.rfind("/product/", 0) == 0 ||
           path.rfind("/system_ext/", 0) == 0 ||
           path.rfind("/vendor/", 0) == 0;
}

bool parse_hex_or_dec_mask(const std::string& raw, uint64_t& out) noexcept {
    if (raw.empty() || raw.size() > 24U) return false;
    char* end = nullptr;
    errno = 0;
    const unsigned long long v = std::strtoull(raw.c_str(), &end, 0);
    if (errno != 0 || end == raw.c_str() || *end != '\0') return false;
    out = static_cast<uint64_t>(v);
    return true;
}

bool values_equivalent(const std::string& live,
                       const std::string& target,
                       double numeric_tolerance,
                       bool verify_nonzero_mask) noexcept {
    if (live == target) return true;
    if (verify_nonzero_mask) {
        uint64_t mask = 0U;
        if (parse_hex_or_dec_mask(live, mask)) return mask != 0U;
        return live == "y" || live == "Y" || live == "1";
    }
    if (numeric_tolerance > 0.0) {
        double a = 0.0, b = 0.0;
        if (parse_ascii_double(live, a) && parse_ascii_double(target, b)) {
            return std::abs(a - b) <= numeric_tolerance;
        }
    }
    return false;
}

uint64_t round_kb_step(double raw_kb, uint64_t lo, uint64_t hi) noexcept {
    const double clamped = std::clamp(raw_kb, static_cast<double>(lo), static_cast<double>(hi));
    const uint64_t stepped = static_cast<uint64_t>(std::llround(clamped / 32.0)) * 32ULL;
    return std::clamp(stepped, lo, hi);
}

std::string format_quantized_uclamp_pct(double pct) {
    // Linux cgroup v2 cpu.uclamp.max quantizes percentages onto 1/1024 increments.
    const double clamped = std::clamp(pct, 5.0, 100.0);
    const double bucket = std::round(clamped * 10.24);
    const double exact_pct = (bucket * 100.0) / 1024.0;
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%.2f", exact_pct);
    return std::string(buf);
}

} // namespace

StorageMemoryActuator::StorageMemoryActuator(
    BaselineStore& baseline,
    std::string procfs_root,
    v6::OemCollaborationMap* oem_map,
    const v6::CausalVerifier* causal_verifier,
    CentralMutationCoordinator* coordinator) noexcept
    : baseline_(baseline),
      procfs_root_(std::move(procfs_root)),
      oem_map_(oem_map),
      causal_verifier_(causal_verifier),
      coordinator_(coordinator) {}

void StorageMemoryActuator::reset_contention() noexcept {
    contended_paths_.clear();
    last_written_.clear();
    stats_.contended_nodes = oem_map_ ? oem_map_->active_count() : 0U;
    stats_.vm_or_storage_active = false;
}

std::vector<std::string> StorageMemoryActuator::contended_paths() const {
    if (oem_map_) return oem_map_->active_contended_paths();
    std::vector<std::string> out;
    out.reserve(contended_paths_.size());
    for (const auto& [path, _] : contended_paths_) {
        out.push_back(path);
    }
    std::sort(out.begin(), out.end());
    return out;
}

void StorageMemoryActuator::record_contention(
    const std::string& path,
    const std::string& observed,
    uint64_t now_ms) noexcept {
    // Adopt OEM's external value in CFJ4 without overwriting it, so journal stays clean
    // and persistent OEM collaboration escalates cleanly without repeated tug-of-war.
    (void)baseline_.rollback(path);
    last_written_.erase(path);
    if (oem_map_) {
        oem_map_->record_contention(path, observed, now_ms);
        stats_.contended_nodes = oem_map_->active_count(now_ms);
        return;
    }
    auto& entry = contended_paths_[path];
    ++entry.strikes;
    const uint32_t shift = std::min<uint32_t>(entry.strikes - 1U, 4U);
    const uint64_t backoff = std::min<uint64_t>(
        kMaxContentionCooldownMs, kInitialContentionCooldownMs << shift);
    entry.retry_after_ms = now_ms + backoff;
    entry.observed_value = observed;
    stats_.contended_nodes = static_cast<uint32_t>(contended_paths_.size());
}

uint64_t StorageMemoryActuator::compute_read_ahead_kb(
    const StorageQueueInfo& q,
    ContextMode mode,
    PerformanceProfile profile,
    double io_psi) noexcept {
    // Derive bounds strictly from each queue's discovered hardware geometry.
    const uint64_t base = q.baseline_read_ahead_kb > 0U ? q.baseline_read_ahead_kb : 128U;
    const uint64_t media_cap = (q.type == StorageType::eMMC) ? 512U : 1024U;
    const uint64_t hw_ceiling = q.max_sectors_kb > 0U
        ? std::clamp(q.max_sectors_kb, std::max<uint64_t>(base, 128U), media_cap)
        : std::max<uint64_t>(base, q.type == StorageType::eMMC ? 384U : 512U);

    // Deeper hardware queues (e.g. UFS nr_requests >= 64..128) sustain wider sequential bursts.
    const double depth_factor = q.nr_requests > 0U
        ? std::clamp(static_cast<double>(q.nr_requests) / 64.0, 0.75, 1.50)
        : (q.type == StorageType::eMMC ? 0.85 : 1.00);
    const double psi_scale = 1.0 + std::clamp(io_psi / 50.0, 0.0, 0.60);
    const double profile_scale =
        profile == PerformanceProfile::Battery ? 0.85 : 1.00;

    if (mode == ContextMode::LaunchBurst) {
        // Sequential APK / OAT / asset loading burst scaled to hardware queue ceiling.
        const double burst_base = std::max(static_cast<double>(base) * 2.0,
                                           static_cast<double>(hw_ceiling) * 0.65);
        return round_kb_step(burst_base * depth_factor * profile_scale * psi_scale,
                             std::max<uint64_t>(128U, base), hw_ceiling);
    }

    if (mode == ContextMode::Gaming) {
        // Stay lean when GPU/CPU is steady; widen smoothly when io_psi signals level streaming.
        const double game_base = std::max<double>(static_cast<double>(base),
            (q.type == StorageType::eMMC ? 192.0 : 128.0)) * psi_scale;
        return round_kb_step(game_base * profile_scale, base, std::min<uint64_t>(hw_ceiling, 768U));
    }

    // Calm / steady state: preserve OEM baseline rather than statically slashing read_ahead_kb.
    const uint64_t steady_hi = std::min<uint64_t>(hw_ceiling, std::max<uint64_t>(base, 512U));
    return round_kb_step(static_cast<double>(base) * psi_scale, base, steady_hi);
}

uint64_t StorageMemoryActuator::compute_read_ahead_kb(
    StorageType type, ContextMode mode, PerformanceProfile profile) noexcept {
    StorageQueueInfo synth{};
    synth.type = type;
    synth.baseline_read_ahead_kb = (type == StorageType::eMMC) ? 256U : 128U;
    synth.max_sectors_kb = (type == StorageType::eMMC) ? 384U : 512U;
    synth.nr_requests = (type == StorageType::eMMC) ? 32U : 64U;
    return compute_read_ahead_kb(synth, mode, profile, 0.0);
}

bool StorageMemoryActuator::write_managed_node(
    const std::string& path,
    const std::string& target,
    uint64_t now_ms,
    double numeric_tolerance,
    bool verify_nonzero_mask,
    double deadband,
    bool sovereign_tamper_guard) noexcept {
    if (path.empty() || target.empty()) return false;

    const std::string live = read_first_line_raw(path);
    if (live.empty()) return false;

    if (oem_map_) {
        if (oem_map_->is_blocked(path, now_ms)) {
            stats_.contended_nodes = oem_map_->active_count(now_ms);
            return false;
        }
        if (const std::string* obs = oem_map_->observed_value_for(path)) {
            const bool equiv = values_equivalent(
                live, *obs, std::max(numeric_tolerance, 0.6), verify_nonzero_mask);
            if (!oem_map_->check_cooldown_expired(path, live, equiv, now_ms)) {
                stats_.contended_nodes = oem_map_->active_count(now_ms);
                return false;
            }
            stats_.contended_nodes = oem_map_->active_count(now_ms);
        }
    } else {
        // Timed exponential backoff for OEM-contended nodes: yield cleanly during cooldown,
        // then recover automatically if the external daemon has stopped modifying the node.
        const auto cit = contended_paths_.find(path);
        if (cit != contended_paths_.end()) {
            if (now_ms < cit->second.retry_after_ms) return false;
            if (!values_equivalent(live, cit->second.observed_value,
                                   std::max(numeric_tolerance, 0.6), verify_nonzero_mask)) {
                // OEM daemon is still actively mutating this node; extend cooldown without writing.
                record_contention(path, live, now_ms);
                return false;
            }
            contended_paths_.erase(cit);
            stats_.contended_nodes = static_cast<uint32_t>(contended_paths_.size());
        }
    }

    const auto prev = last_written_.find(path);
    if (prev != last_written_.end() &&
        !values_equivalent(live, prev->second, std::max(numeric_tolerance, 0.6), verify_nonzero_mask)) {
        if (sovereign_tamper_guard && coordinator_ != nullptr) {
            const std::string reason = "CFAE Sovereign Memory & Compression Equilibrium";
            uint32_t attempts = 0U;
            const auto action = coordinator_->evaluate_tamper_reclaim(
                MutationDomain::VmMemory, path, prev->second, live, now_ms, &attempts);
            if (action == TamperGuardAction::CircuitOpenQuarantine) {
                if (coordinator_->breaker_trip_count(path) >= 2U) {
                    record_contention(path, live, now_ms);
                    return false;
                }
                (void)baseline_.lock_node_readonly(path);
                coordinator_->finalize_tamper_event(
                    MutationDomain::VmMemory, path, prev->second, live, false, true, attempts, reason, now_ms);
                return false;
            }
            if (coordinator_->breaker_trip_count(path) == 0U &&
                coordinator_->node_tamper_count(path) >= 4U) {
                record_contention(path, live, now_ms);
                return false;
            }
            const std::string reclaim_target = target.empty() ? prev->second : target;
            bool reclaimed = false;
            if (baseline_.reclaim_mutation(path, reclaim_target)) {
                const std::string verify = read_first_line_raw(path);
                if (values_equivalent(verify, reclaim_target, std::max(numeric_tolerance, 0.6), verify_nonzero_mask)) {
                    (void)baseline_.lock_node_readonly(path);
                    last_written_[path] = verify;
                    reclaimed = true;
                }
            }
            coordinator_->finalize_tamper_event(
                MutationDomain::VmMemory, path, reclaim_target, live, reclaimed, false, attempts, reason, now_ms);
            if (reclaimed) return true;
        }
        record_contention(path, live, now_ms);
        return false;
    }
    if (values_equivalent(live, target, numeric_tolerance, verify_nonzero_mask)) {
        if (sovereign_tamper_guard && coordinator_ != nullptr) {
            if (prev != last_written_.end()) {
                (void)baseline_.lock_node_readonly(path);
            } else if (baseline_.capture(path)) {
                (void)baseline_.lock_node_readonly(path);
                last_written_[path] = live;
            }
        } else {
            last_written_[path] = live;
        }
        return true;
    }
    // Suppress minor PSI/RAM jitter writes so CFJ4 journal is not fsynced for negligible deltas.
    if (deadband > 0.0 && prev != last_written_.end()) {
        double live_num = 0.0, tgt_num = 0.0;
        if (parse_ascii_double(live, live_num) && parse_ascii_double(target, tgt_num) &&
            std::abs(live_num - tgt_num) <= deadband) {
            return true;
        }
    }

    // BaselineStore::apply_mutation already performs durable write-ahead journaling before writing.
    if (!baseline_.capture(path)) return false;
    if (!baseline_.apply_mutation(path, target)) return false;
    const std::string verify = read_first_line_raw(path);
    if (!values_equivalent(verify, target, std::max(numeric_tolerance, 0.6), verify_nonzero_mask)) {
        record_contention(path, verify, now_ms);
        return false;
    }
    if (sovereign_tamper_guard && coordinator_ != nullptr) {
        (void)baseline_.lock_node_readonly(path);
    }
    // Store the kernel's actual canonical readback (e.g. quantized "34.96" or "0x0003")
    // so subsequent ticks never misclassify quantization as OEM contention.
    last_written_[path] = verify;
    return true;
}

void StorageMemoryActuator::rollback_managed_node(const std::string& path) noexcept {
    if (path.empty() || !last_written_.contains(path)) return;
    (void)baseline_.rollback(path);
    last_written_.erase(path);
}

void StorageMemoryActuator::apply(
    const HardwareTopology& topo,
    const ContextDecision& ctx,
    PerformanceProfile profile,
    bool enable_storage_burst,
    bool enable_memory_guard,
    uint64_t now_ms,
    const StorageMemoryTelemetry& telemetry) noexcept {
    const double raw_io_psi = std::isfinite(telemetry.io_psi) ? std::clamp(telemetry.io_psi, 0.0, 100.0) : 0.0;
    const bool active_supply_mode =
        ctx.mode == ContextMode::LaunchBurst ||
        ctx.mode == ContextMode::Gaming ||
        ctx.mode == ContextMode::Interactive;
    const double io_psi = (telemetry.io_supply_boost && active_supply_mode)
        ? std::max(raw_io_psi, 18.0)
        : raw_io_psi;
    const double mem_psi = std::isfinite(telemetry.mem_psi) ? std::clamp(telemetry.mem_psi, 0.0, 100.0) : 0.0;
    const double cpu_psi = std::isfinite(telemetry.cpu_psi) ? std::clamp(telemetry.cpu_psi, 0.0, 100.0) : 0.0;
    const double thrashing = std::isfinite(telemetry.thrashing_pressure)
        ? std::clamp(telemetry.thrashing_pressure, 0.0, 1.0)
        : 0.0;
    const double refault_file_ps = (std::isfinite(telemetry.refault_file_per_sec) && telemetry.refault_file_per_sec > 0.0)
        ? telemetry.refault_file_per_sec
        : 0.0;
    const double direct_reclaim_ps = (std::isfinite(telemetry.direct_reclaim_per_sec) && telemetry.direct_reclaim_per_sec > 0.0)
        ? telemetry.direct_reclaim_per_sec
        : 0.0;
    const double pswpin_ps = (std::isfinite(telemetry.pswpin_per_sec) && telemetry.pswpin_per_sec > 0.0)
        ? telemetry.pswpin_per_sec
        : 0.0;
    const double starvation = (std::isfinite(telemetry.starvation_pressure) && telemetry.starvation_pressure >= 0.0)
        ? std::clamp(telemetry.starvation_pressure, 0.0, 1.0)
        : 0.0;
    const bool calm_mode = (ctx.mode == ContextMode::Efficiency || ctx.mode == ContextMode::ScreenOff);
    const double avail_ratio_pre = telemetry.memory.valid ? telemetry.memory.available_ratio() : 0.45;
    const bool emergency_reclaim = telemetry.direct_reclaim_storm ||
                                   direct_reclaim_ps >= 64.0 ||
                                   mem_psi >= 15.0 ||
                                   avail_ratio_pre < 0.18;
    const bool bypass_storage_vm = causal_verifier_ != nullptr &&
        causal_verifier_->is_bypassed(v6::CausalDomain::StorageMemoryTuning,
                                      telemetry.thermal_guard || emergency_reclaim);

    // 1. Demand-Driven UFS/eMMC Burst Readahead + Adaptive Background Isolation (Release-on-Calm)
    if (enable_storage_burst && !bypass_storage_vm && ctx.mode != ContextMode::Excluded) {
        // Under severe page-cache thrashing (>= 0.45) or active SystemObservationLearner memory drift
        // defense, hold read_ahead_kb at OEM baseline so speculative sequential I/O never evicts hot
        // foreground working-set pages while memory pressure recovers.
        const bool need_ra_burst = !telemetry.memory_drift_defense &&
                                   (thrashing < 0.45) &&
                                   ((ctx.mode == ContextMode::LaunchBurst) || (io_psi >= 5.0));
        stats_.burst_active = !telemetry.memory_drift_defense &&
                              (ctx.mode == ContextMode::LaunchBurst) && (thrashing < 0.45);
        uint64_t primary_ra = 0U;
        for (const auto& q : topo.storage_queues) {
            if (need_ra_burst) {
                const uint64_t target_ra = compute_read_ahead_kb(q, ctx.mode, profile, io_psi);
                if (target_ra > q.baseline_read_ahead_kb) {
                    if (write_managed_node(q.read_ahead_kb_path, std::to_string(target_ra), now_ms, 0.0, false, 32.0)) {
                        if (primary_ra == 0U || !q.is_mapper) primary_ra = target_ra;
                    }
                } else {
                    rollback_managed_node(q.read_ahead_kb_path);
                    if (primary_ra == 0U || !q.is_mapper) primary_ra = q.baseline_read_ahead_kb;
                }
            } else {
                // Release-on-Calm: preserve OEM baseline read_ahead_kb instead of statically cutting it.
                rollback_managed_node(q.read_ahead_kb_path);
                if (primary_ra == 0U || !q.is_mapper) primary_ra = q.baseline_read_ahead_kb;
            }
        }
        if (primary_ra > 0U) stats_.active_read_ahead_kb = primary_ra;

        // Isolate background I/O & CPU during LaunchBurst, Gaming, loaded Interactive (PSI),
        // or whenever schedstat detects real runqueue starvation on critical foreground threads.
        const bool isolate_bg_io = (ctx.mode == ContextMode::LaunchBurst ||
                                    ctx.mode == ContextMode::Gaming ||
                                    (ctx.mode == ContextMode::Interactive &&
                                     (cpu_psi >= 4.0 || io_psi >= 3.0 || starvation >= 0.25)));
        // Pin background CPU to Little-core capacity during active foreground contention OR warm thermal pacing
        // so background jobs never wake Big cores and add C*V^2*f heat while the chassis is warm.
        const double scale = std::isfinite(telemetry.capacity_scale)
            ? std::clamp(telemetry.capacity_scale, 0.25, 1.0)
            : 1.0;
        const bool warm_bg_pin = telemetry.thermal_guard || scale < 0.90 || telemetry.low_battery_eco;
        const double little_pct = topo.little_capacity > 0U
            ? std::clamp((static_cast<double>(topo.little_capacity) / 1024.0) * 100.0, 24.0, 48.0)
            : 38.0;

        bool any_bg = false;
        if (isolate_bg_io && !topo.cgroups.background_io_weight_path.empty()) {
            // Scale background I/O weight inversely with live io_psi & foreground urgency,
            // keeping a safe floor (>= 20) so synchronous SystemUI/Binder helpers never starve.
            const double base_w = (ctx.mode == ContextMode::LaunchBurst) ? 28.0 :
                                  (ctx.mode == ContextMode::Gaming) ? 32.0 : 45.0;
            const uint32_t weight_val = static_cast<uint32_t>(
                std::clamp(std::lround(base_w * (1.0 - std::clamp(io_psi / 160.0, 0.0, 0.35))), 20L, 60L));
            any_bg = write_managed_node(topo.cgroups.background_io_weight_path,
                                        "default " + std::to_string(weight_val), now_ms) || any_bg;
        } else {
            rollback_managed_node(topo.cgroups.background_io_weight_path);
        }

        if ((isolate_bg_io || warm_bg_pin) && !topo.cgroups.background_uclamp_max_path.empty()) {
            // Keep background pinned to Little cores without starving Binder/system helpers on Android 15+.
            const double starv_trim = starvation >= 0.25 ? (starvation * 6.0) : 0.0;
            double adapted_pct = 40.0;
            if (warm_bg_pin) {
                adapted_pct = std::clamp(little_pct * 0.78 - (telemetry.thermal_guard ? 4.0 : 0.0) - starv_trim * 0.5, 22.0, 35.0);
            } else if (ctx.mode == ContextMode::Gaming) {
                adapted_pct = std::clamp(little_pct * 0.92 - (cpu_psi * 0.10) - starv_trim, 26.0, 42.0);
            } else if (ctx.mode == ContextMode::LaunchBurst) {
                adapted_pct = std::clamp(little_pct * 0.96 - (cpu_psi * 0.10) - starv_trim, 26.0, 44.0);
            } else {
                adapted_pct = std::clamp(little_pct * 1.05 - (cpu_psi * 0.12) - starv_trim, 26.0, 48.0);
            }
            if (topo.cgroups.uclamp_uses_percent) {
                const std::string bg_cap = format_quantized_uclamp_pct(adapted_pct);
                any_bg = write_managed_node(topo.cgroups.background_uclamp_max_path, bg_cap, now_ms, 0.6, false, 2.5) || any_bg;
            } else {
                const uint32_t raw_cap = static_cast<uint32_t>(
                    std::clamp(std::lround(adapted_pct * 10.24), 225L, 512L));
                any_bg = write_managed_node(topo.cgroups.background_uclamp_max_path,
                                            std::to_string(raw_cap), now_ms, 4.0, false, 24.0) || any_bg;
            }
        } else {
            // Release-on-Calm: let background syncs and Android maintenance run cleanly at OEM defaults when cool.
            rollback_managed_node(topo.cgroups.background_uclamp_max_path);
        }
        stats_.background_isolated = any_bg;
    } else {
        stats_.burst_active = false;
        stats_.background_isolated = false;
        for (const auto& q : topo.storage_queues) rollback_managed_node(q.read_ahead_kb_path);
        rollback_managed_node(topo.cgroups.background_io_weight_path);
        rollback_managed_node(topo.cgroups.background_uclamp_max_path);
    }

    // 2. Demand-Driven Anti-Stutter Memory Guard (Respect OEM MGLRU Policy + Two-Regime Thrashing Defense)
    if (enable_memory_guard && ctx.mode != ContextMode::Excluded) {
        const double avail_ratio = avail_ratio_pre;
        const double mem_psi_norm = std::clamp(mem_psi / 100.0, 0.0, 1.0);
        const double zram_ratio = (topo.total_ram_bytes > 0U && topo.zram_active)
            ? std::clamp(static_cast<double>(topo.zram_bytes) / static_cast<double>(topo.total_ram_bytes), 0.0, 1.5)
            : 0.0;
        const bool reclaim_storm = emergency_reclaim;

        // Compute live Memory Health % (100 = plentiful unfragmented RAM, drops with RAM/swap/PSI/thrashing)
        const double swap_used = telemetry.memory.valid ? telemetry.memory.swap_used_ratio() : 0.0;
        const double health_raw = 100.0
            - std::clamp((0.45 - avail_ratio) / 0.35, 0.0, 1.0) * 35.0
            - std::clamp((swap_used - 0.35) / 0.55, 0.0, 1.0) * 25.0
            - mem_psi_norm * 40.0
            - thrashing * 30.0;
        stats_.memory_health_pct = static_cast<uint32_t>(std::clamp(std::lround(health_raw), 10L, 100L));

        if (bypass_storage_vm) {
            rollback_managed_node(topo.vm.mglru_enabled_path);
            rollback_managed_node(topo.vm.mglru_min_ttl_path);
            rollback_managed_node(topo.vm.page_cluster_path);
            rollback_managed_node(topo.vm.compaction_proactiveness_path);
            rollback_managed_node(topo.vm.watermark_scale_factor_path);
            // Even when speculative Storage/VM boosts are auto-bypassed by CFEM2,
            // Sovereign TamperGuard MUST continue protecting swappiness at its calibrated
            // equilibrium whenever the screen is ON (never abandoning /proc/sys/vm/swappiness
            // to external kernel tweakers like FKM).
            const bool awake_sovereign = (coordinator_ != nullptr &&
                                          !topo.vm.swappiness_path.empty() &&
                                          ctx.mode != ContextMode::ScreenOff &&
                                          ctx.mode != ContextMode::Excluded);
            if (awake_sovereign) {
                const double eq_base = topo.zram_active
                    ? (45.0 + 25.0 * std::min(zram_ratio, 1.0))
                    : 35.0;
                const double anchor = (topo.vm.baseline_swappiness >= 30U)
                    ? std::clamp(static_cast<double>(topo.vm.baseline_swappiness), 30.0, 140.0)
                    : eq_base;
                const uint32_t eq_swap = static_cast<uint32_t>(
                    std::clamp(std::lround(anchor / 5.0) * 5L, 30L, 140L));
                (void)write_managed_node(topo.vm.swappiness_path, std::to_string(eq_swap), now_ms, 0.0, false, 5.0, true);
            } else {
                rollback_managed_node(topo.vm.swappiness_path);
            }
            // Report false while bypassed so CFEM2 knows no speculative boost deltas are active.
            stats_.vm_or_storage_active = false;
            return;
        }

        bool active_pressure_intervention = false;
        // Respect OEM kernel MM policy: only tune MGLRU min_ttl_ms if the kernel/ROM already has
        // MGLRU enabled (never force-flip OEM 0x0000 on HyperOS 4 / custom mi_reclaim kernels).
        // Two-regime thrashing physics:
        //   - Regime A (early workingset_refault_file >= 250/s while RAM available & no direct reclaim):
        //     raise min_ttl_ms up to 1200 ms to shield hot executable/UI file pages from early eviction.
        //   - Regime B (direct_reclaim_storm / mem_psi >= 15% / avail < 18%):
        //     drop min_ttl_ms immediately to 0 ms so kswapd/reclaim never deadlocks UI allocations.
        if (!topo.vm.mglru_min_ttl_path.empty() && topo.vm.mglru_oem_enabled) {
            if (calm_mode) {
                rollback_managed_node(topo.vm.mglru_min_ttl_path);
            } else {
                uint32_t ttl_ms = 0U;
                if (!reclaim_storm) {
                    const double urgency = (ctx.mode == ContextMode::Gaming || ctx.mode == ContextMode::LaunchBurst)
                        ? 1.15 : 1.00;
                    const double refault_shield = refault_file_ps >= 250.0
                        ? std::clamp((refault_file_ps - 250.0) / 1500.0, 0.0, 1.0) * 350.0
                        : 0.0;
                    const double raw_ttl = 950.0 * std::clamp(avail_ratio * 2.0, 0.25, 1.0) *
                                           (1.0 - mem_psi_norm * 0.70) * urgency + refault_shield;
                    const long ttl_ceil = refault_shield > 0.0 ? 1200L : 1000L;
                    ttl_ms = static_cast<uint32_t>(
                        std::clamp(std::lround(raw_ttl / 50.0) * 50L, 100L, ttl_ceil));
                }
                const double ttl_deadband = (ttl_ms == 0U) ? 0.0 : 100.0;
                if (write_managed_node(topo.vm.mglru_min_ttl_path, std::to_string(ttl_ms), now_ms, 0.0, false, ttl_deadband)) {
                    active_pressure_intervention = true;
                }
            }
        } else {
            rollback_managed_node(topo.vm.mglru_min_ttl_path);
        }

        if (topo.zram_active && !topo.vm.page_cluster_path.empty()) {
            if (calm_mode) {
                rollback_managed_node(topo.vm.page_cluster_path);
            } else {
                if (write_managed_node(topo.vm.page_cluster_path, "0", now_ms, 0.0, false, 0.0, true)) {
                    active_pressure_intervention = true;
                }
            }
        }

        if (!topo.vm.swappiness_path.empty()) {
            // Demand-driven, ZRAM-compression-aware swappiness with Sovereign TamperGuard:
            // - Anchor ZRAM baseline to OEM swappiness (when probed) so modern ZRAM+MGLRU kernels
            //   (e.g. OEM 95..140) are never dragged down to 60..70 and starved of file page cache.
            // - Account for active ZRAM compression algorithm: zstd has higher CPU cost per swap-in
            //   than lz4/lzo-rle, so gently trim (-10) during active Gaming/Interactive when RAM is ample.
            // - Hold calibrated swappiness actively whenever screen is ON (not Excluded/ScreenOff)
            //   so ActiveTamperGuard protects it against external tweakers while yielding to OEM daemons.
            const bool awake_managed = (ctx.mode != ContextMode::ScreenOff && ctx.mode != ContextMode::Excluded);
            const bool pressure_or_active_swap = !calm_mode || avail_ratio < 0.30 || mem_psi >= 5.0 || thrashing >= 0.20;
            const bool need_swap_adapt = awake_managed && (pressure_or_active_swap || coordinator_ != nullptr);
            if (need_swap_adapt) {
                const double formula_base = topo.zram_active ? (45.0 + 25.0 * std::min(zram_ratio, 1.0)) : 35.0;
                const double base_swap = (topo.zram_active && topo.vm.baseline_swappiness > 0U)
                    ? std::clamp(static_cast<double>(topo.vm.baseline_swappiness), formula_base, 140.0)
                    : formula_base;
                const double scarcity = std::clamp((0.40 - avail_ratio) / 0.30, 0.0, 1.0);
                const bool zram_has_headroom = topo.zram_active && swap_used < 0.75;
                const bool file_refault_dominant = zram_has_headroom &&
                                                   refault_file_ps >= 250.0 &&
                                                   refault_file_ps >= pswpin_ps * 1.5;
                double thrash_delta = 0.0;
                if (file_refault_dominant) {
                    const double severity = std::clamp((refault_file_ps - 250.0) / 1500.0, 0.0, 1.0);
                    thrash_delta = severity * (reclaim_storm ? 30.0 : 15.0);
                } else if (pswpin_ps >= 500.0) {
                    thrash_delta = -std::clamp((pswpin_ps - 500.0) / 2000.0, 0.0, 1.0) * 15.0;
                }
                const double comp_delta = (topo.zram_active && topo.vm.zram_comp_algorithm == "zstd" &&
                                           !calm_mode && avail_ratio >= 0.35 && !file_refault_dominant)
                    ? -10.0 : 0.0;
                const long max_swap = topo.zram_active
                    ? (file_refault_dominant && reclaim_storm
                           ? std::max<long>(120L, std::min<long>(static_cast<long>(base_swap) + 35L, 160L))
                           : std::max<long>(100L, std::min<long>(static_cast<long>(base_swap) + 20L, 140L)))
                    : 80L;
                const double adapted_swap = base_swap + scarcity * (topo.zram_active ? 35.0 : 25.0) +
                                            mem_psi_norm * 15.0 + thrash_delta + comp_delta;
                const uint32_t swap_val = static_cast<uint32_t>(
                    std::clamp(std::lround(adapted_swap / 5.0) * 5L, 30L, max_swap));
                if (write_managed_node(topo.vm.swappiness_path, std::to_string(swap_val), now_ms, 0.0, false, 5.0, true) &&
                    pressure_or_active_swap &&
                    (avail_ratio < 0.30 || mem_psi >= 5.0 || thrashing >= 0.20 ||
                     file_refault_dominant || reclaim_storm)) {
                    active_pressure_intervention = true;
                }
            } else {
                rollback_managed_node(topo.vm.swappiness_path);
            }
        }

        // Gentle, baseline-relative watermark headroom ONLY during active Gaming/Camera burst when
        // RAM is plentiful, not thrashing, and OEM baseline < 50; rollback to OEM on calm/pressure.
        if (!topo.vm.watermark_scale_factor_path.empty()) {
            const uint32_t base_wm = topo.vm.baseline_watermark_scale_factor > 0U
                ? topo.vm.baseline_watermark_scale_factor
                : 10U;
            const bool active_dma_burst = (ctx.mode == ContextMode::Gaming || ctx.camera_boost_active);
            const bool plentiful_ram = (avail_ratio >= 0.30 && mem_psi < 8.0 && thrashing < 0.25 && !reclaim_storm);
            if (active_dma_burst && plentiful_ram && base_wm < 50U) {
                const uint32_t wm = std::min<uint32_t>(base_wm + 15U, 50U);
                if (write_managed_node(topo.vm.watermark_scale_factor_path, std::to_string(wm), now_ms, 0.0, false, 5.0)) {
                    active_pressure_intervention = true;
                }
            } else {
                rollback_managed_node(topo.vm.watermark_scale_factor_path);
            }
        }

        if (!topo.vm.compaction_proactiveness_path.empty()) {
            // Pause proactive compaction stalls ONLY during latency-critical LaunchBurst, Camera & Gaming;
            // release cleanly back to OEM baseline when calm/interactive.
            if (ctx.mode == ContextMode::LaunchBurst || ctx.mode == ContextMode::Gaming || ctx.camera_boost_active) {
                if (write_managed_node(topo.vm.compaction_proactiveness_path, "0", now_ms, 0.0, false, 0.0)) {
                    active_pressure_intervention = true;
                }
            } else {
                rollback_managed_node(topo.vm.compaction_proactiveness_path);
            }
        }

        // 3. Smart asynchronous UFS/eMMC page-cache pre-read on newly launched foreground app
        //    Self-gated: skips prefetch under memory pressure, active page-cache thrashing,
        //    or SystemObservationLearner self-evaluation memory drift defense.
        if (ctx.newly_launched_app && ctx.foreground_pid > 0 && !ctx.foreground_package.empty() &&
            !telemetry.memory_drift_defense &&
            mem_psi < 10.0 && avail_ratio >= 0.15 && thrashing < 0.25 && !reclaim_storm) {
            const uint64_t budget_basis = telemetry.memory.valid
                ? telemetry.memory.available_bytes
                : topo.total_ram_bytes;
            (void)prefetch_app_assets(ctx.foreground_pid, ctx.foreground_package,
                                      budget_basis, now_ms);
        }
        const bool genuine_mem_or_io_pressure =
            refault_file_ps >= 200.0 ||
            reclaim_storm ||
            mem_psi >= 5.0 ||
            io_psi >= 5.0 ||
            thrashing >= 0.20 ||
            avail_ratio < 0.30 ||
            telemetry.io_supply_boost ||
            stats_.burst_active;
        stats_.vm_or_storage_active =
            genuine_mem_or_io_pressure &&
            (active_pressure_intervention || stats_.burst_active || telemetry.io_supply_boost);
    } else {
        rollback_managed_node(topo.vm.mglru_enabled_path);
        rollback_managed_node(topo.vm.mglru_min_ttl_path);
        rollback_managed_node(topo.vm.page_cluster_path);
        rollback_managed_node(topo.vm.swappiness_path);
        rollback_managed_node(topo.vm.compaction_proactiveness_path);
        rollback_managed_node(topo.vm.watermark_scale_factor_path);
        stats_.vm_or_storage_active = false;
    }
}

uint64_t StorageMemoryActuator::prefetch_app_assets(
    int32_t pid,
    const std::string& package_name,
    uint64_t available_or_total_ram_bytes,
    uint64_t now_ms,
    bool allow_any_path_for_test) noexcept {
    if (pid <= 0 || package_name.empty()) return 0U;

    // Enforce 60-second per-package cooldown so rapid task-switching never spams fadvise.
    const auto prev = last_preread_ms_.find(package_name);
    if (prev != last_preread_ms_.end() && now_ms >= prev->second && now_ms - prev->second < 60000ULL) {
        return 0U;
    }
    last_preread_ms_[package_name] = now_ms;
    if (last_preread_ms_.size() > 128U) last_preread_ms_.clear();

    // Scale byte budget dynamically (~0.75% of available RAM, bounded 4..32 MiB).
    const uint64_t dynamic_budget = available_or_total_ram_bytes / 128ULL;
    const uint64_t byte_budget = std::clamp<uint64_t>(
        dynamic_budget, 4ULL * 1024ULL * 1024ULL, 32ULL * 1024ULL * 1024ULL);
    constexpr size_t kMaxFilesPerLaunch = 12U;
    constexpr uint64_t kMaxBytesPerFile = 8ULL * 1024ULL * 1024ULL;

    const std::string maps = read_maps_bounded(
        procfs_root_ + "/" + std::to_string(pid) + "/maps");
    if (maps.empty()) return 0U;

    std::unordered_set<std::string> seen;
    std::vector<std::string> discovered_paths;
    discovered_paths.reserve(10U);
    uint64_t total_advised = 0U;
    size_t files_advised = 0U;
    std::istringstream ss(maps);
    std::string line;
    while (std::getline(ss, line) && files_advised < kMaxFilesPerLaunch && total_advised < byte_budget) {
        const auto slash = line.find('/');
        if (slash == std::string::npos) continue;
        std::string file_path = line.substr(slash);
        while (!file_path.empty() && (file_path.back() == '\r' || file_path.back() == '\n' || file_path.back() == ' ')) {
            file_path.pop_back();
        }
        if (!is_prefetchable_asset_path(file_path, allow_any_path_for_test)) continue;
        if (!seen.insert(file_path).second) continue;

        const int fd = ::open(file_path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
        if (fd < 0) continue;
        struct stat st{};
        if (::fstat(fd, &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0) {
            const uint64_t remaining = byte_budget - total_advised;
            const uint64_t len = std::min<uint64_t>({static_cast<uint64_t>(st.st_size), kMaxBytesPerFile, remaining});
            if (len > 0U && ::posix_fadvise(fd, 0, static_cast<off_t>(len), POSIX_FADV_WILLNEED) == 0) {
                total_advised += len;
                ++files_advised;
                ++stats_.preread_files_total;
                stats_.preread_bytes_total += len;
                if (discovered_paths.size() < 10U) {
                    discovered_paths.push_back(file_path);
                }
            }
        }
        (void)::close(fd);
    }
    if (!discovered_paths.empty()) {
        if (cached_pkg_assets_.size() >= 16U && !cached_pkg_assets_.contains(package_name)) {
            cached_pkg_assets_.erase(cached_pkg_assets_.begin());
        }
        cached_pkg_assets_[package_name] = std::move(discovered_paths);
    }
    return total_advised;
}

uint64_t StorageMemoryActuator::prefetch_cached_package(
    const std::string& package_name,
    uint64_t available_or_total_ram_bytes,
    uint64_t now_ms,
    bool allow_any_path_for_test) noexcept {
    if (package_name.empty()) return 0U;
    const auto it = cached_pkg_assets_.find(package_name);
    if (it == cached_pkg_assets_.end() || it->second.empty()) return 0U;

    const auto prev = last_predictive_ms_.find(package_name);
    if (prev != last_predictive_ms_.end() && now_ms >= prev->second &&
        now_ms - prev->second < kPredictivePreloadCooldownMs) {
        return 0U;
    }
    last_predictive_ms_[package_name] = now_ms;
    if (last_predictive_ms_.size() > 64U) last_predictive_ms_.clear();

    // Lean predictive budget: up to 8 MiB so background warm-up never causes kswapd pressure.
    const uint64_t byte_budget = std::clamp<uint64_t>(
        available_or_total_ram_bytes / 256ULL,
        2ULL * 1024ULL * 1024ULL,
        8ULL * 1024ULL * 1024ULL);
    constexpr uint64_t kMaxBytesPerFile = 4ULL * 1024ULL * 1024ULL;

    uint64_t total_advised = 0U;
    for (const auto& file_path : it->second) {
        if (total_advised >= byte_budget) break;
        if (!is_prefetchable_asset_path(file_path, allow_any_path_for_test)) continue;
        const int fd = ::open(file_path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
        if (fd < 0) continue;
        struct stat st{};
        if (::fstat(fd, &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0) {
            const uint64_t remaining = byte_budget - total_advised;
            const uint64_t len = std::min<uint64_t>({static_cast<uint64_t>(st.st_size), kMaxBytesPerFile, remaining});
            if (len > 0U && ::posix_fadvise(fd, 0, static_cast<off_t>(len), POSIX_FADV_WILLNEED) == 0) {
                total_advised += len;
                ++stats_.preread_files_total;
                stats_.preread_bytes_total += len;
            }
        }
        (void)::close(fd);
    }
    if (total_advised > 0U) {
        ++stats_.predictive_preloads_total;
    }
    return total_advised;
}

bool StorageMemoryActuator::maybe_run_idle_compaction(
    const HardwareTopology& topo,
    const StorageMemoryTelemetry& telemetry,
    float soc_temp_celsius,
    uint64_t now_ms) noexcept {
    if (topo.vm.compact_memory_path.empty()) return false;
    if (std::isfinite(soc_temp_celsius) && soc_temp_celsius >= 42.0f) return false;
    if (last_compaction_ms_ > 0U && now_ms >= last_compaction_ms_ &&
        now_ms - last_compaction_ms_ < kIdleCompactionCooldownMs) {
        return false;
    }

    const double avail_ratio = telemetry.memory.valid ? telemetry.memory.available_ratio() : 0.5;
    const double swap_used = telemetry.memory.valid ? telemetry.memory.swap_used_ratio() : 0.0;
    const bool needs_compaction = (avail_ratio < 0.45) || (swap_used > 0.35);
    if (!needs_compaction) return false;

    // One-shot non-persistent kernel compaction trigger (write "1" to /proc/sys/vm/compact_memory).
    const int fd = ::open(topo.vm.compact_memory_path.c_str(), O_WRONLY | O_CLOEXEC | O_NOFOLLOW);
    if (fd < 0) return false;
    const char one = '1';
    const ssize_t n = ::write(fd, &one, 1);
    (void)::close(fd);
    if (n != 1) return false;

    last_compaction_ms_ = now_ms;
    ++stats_.idle_compactions_total;
    return true;
}

} // namespace coreflow::v5
