/**
 * @file semantic_knob_engine.cpp
 * @brief CoreFlow v6.1 Dynamic Subsystem Scanner + Semantic Knob Classifier & Demand-Driven Actuator.
 * @license Apache-2.0
 */
#include "coreflow/v6/semantic_knob_engine.hpp"

#include <algorithm>
#include <cctype>
#include <cerrno>
#include <charconv>
#include <cmath>
#include <fcntl.h>
#include <filesystem>
#include <sstream>
#include <sys/stat.h>
#include <unistd.h>

namespace coreflow::v6 {
namespace fs = std::filesystem;

namespace {

std::string to_lower_copy(std::string_view s) {
    std::string out(s);
    std::transform(out.begin(), out.end(), out.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    return out;
}

std::string read_line_trimmed(const std::string& path) {
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    if (fd < 0) return {};
    struct stat st{};
    if (::fstat(fd, &st) != 0 || !S_ISREG(st.st_mode)) {
        (void)::close(fd);
        return {};
    }
    char buf[256];
    const ssize_t n = ::read(fd, buf, sizeof(buf));
    (void)::close(fd);
    if (n <= 0) return {};
    std::string out(buf, static_cast<size_t>(n));
    const auto nl = out.find('\n');
    if (nl != std::string::npos) out.resize(nl);
    while (!out.empty() && (out.back() == '\r' || out.back() == ' ' || out.back() == '\t')) out.pop_back();
    size_t start = 0;
    while (start < out.size() && (out[start] == ' ' || out[start] == '\t')) ++start;
    return out.substr(start);
}

bool is_regular_writable(const fs::path& p) noexcept {
    struct stat st{};
    return ::lstat(p.c_str(), &st) == 0 && S_ISREG(st.st_mode) && !S_ISLNK(st.st_mode) &&
           ::access(p.c_str(), R_OK | W_OK) == 0;
}

bool parse_i64_exact(std::string_view text, int64_t& out) noexcept {
    if (text.empty() || text.size() > 24U) return false;
    const auto r = std::from_chars(text.data(), text.data() + text.size(), out);
    return r.ec == std::errc{} && r.ptr == text.data() + text.size();
}

bool parse_bool_token(std::string_view raw, bool& out_val, bool& uses_yn) noexcept {
    if (raw == "0") { out_val = false; uses_yn = false; return true; }
    if (raw == "1") { out_val = true; uses_yn = false; return true; }
    if (raw == "N" || raw == "n") { out_val = false; uses_yn = true; return true; }
    if (raw == "Y" || raw == "y") { out_val = true; uses_yn = true; return true; }
    return false;
}

std::string format_bool_token(bool val, bool uses_yn, const std::string& baseline) {
    if (!uses_yn) return val ? "1" : "0";
    const bool upper = !baseline.empty() && (baseline[0] == 'Y' || baseline[0] == 'N');
    if (upper) return val ? "Y" : "N";
    return val ? "y" : "n";
}

bool parse_int_list(const std::string& raw, std::vector<int64_t>& out) {
    out.clear();
    std::istringstream ss(raw);
    std::string tok;
    while (ss >> tok && out.size() < 8U) {
        int64_t v = 0;
        if (!parse_i64_exact(tok, v)) return false;
        out.push_back(v);
    }
    return !out.empty();
}

std::string scale_migrate_values(const std::string& baseline, int64_t delta_pct, int64_t lo, int64_t hi) {
    std::vector<int64_t> vals;
    if (!parse_int_list(baseline, vals)) return {};
    std::string out;
    for (size_t i = 0; i < vals.size(); ++i) {
        if (i > 0U) out.push_back(' ');
        const int64_t adjusted = std::clamp<int64_t>(
            std::llround(static_cast<double>(vals[i]) * (1.0 + static_cast<double>(delta_pct) / 100.0)),
            lo, hi);
        out += std::to_string(adjusted);
    }
    return out;
}

uint64_t select_opp_by_fraction(const std::vector<uint64_t>& opps, double frac) noexcept {
    if (opps.empty()) return 0U;
    const double clamped = std::clamp(frac, 0.0, 1.0);
    const size_t idx = static_cast<size_t>(
        std::llround(static_cast<double>(opps.size() - 1U) * clamped));
    return opps[std::min(idx, opps.size() - 1U)];
}

} // namespace

const char* SemanticKnobEngine::family_name(KnobFamily family) noexcept {
    switch (family) {
        case KnobFamily::CpuBoost: return "cpu_boost";
        case KnobFamily::GpuLatency: return "gpu_latency";
        case KnobFamily::StorageLatency: return "storage_latency";
        case KnobFamily::MemoryCache: return "memory_cache";
        case KnobFamily::NetworkStack: return "network_stack";
        case KnobFamily::CpuGovernor: return "cpu_governor";
        default: return "unknown";
    }
}

bool SemanticKnobEngine::is_forbidden_knob_name(std::string_view leaf) noexcept {
    const std::string lower = to_lower_copy(leaf);
    constexpr std::string_view kForbidden[] = {
        "voltage", "volt", "regulator", "thermal", "trip", "throttl",
        "suspend", "reset", "panic", "reboot", "fuse", "clock", "pll",
        "freq_limit", "scaling_max", "scaling_min", "force_clk", "force_rail",
        "force_bus", "sched_boost", "debug", "trace", "dump", "power_down", "offline",
        "hotplug", "kill", "uevent", "modalias", "dev", "subsystem",
    };
    for (const auto bad : kForbidden) {
        if (lower.find(bad) != std::string::npos) return true;
    }
    return false;
}

SemanticKnobEngine::SemanticKnobEngine(
    BaselineStore& baseline,
    OemCollaborationMap& oem_map,
    CentralMutationCoordinator* coordinator,
    const CausalVerifier* causal_verifier) noexcept
    : baseline_(baseline), oem_map_(oem_map), coordinator_(coordinator), causal_verifier_(causal_verifier) {}

bool is_allowlisted_knob_name(std::string_view lower) noexcept {
    constexpr std::string_view kAllowed[] = {
        "boost", "pl", "sched_conservative_pl", "rtg_boost_freq",
        "sched_upmigrate", "sched_downmigrate",
        "sched_min_task_util_for_boost", "sched_min_task_util_for_colocation",
        "context_burst_count",
        "adrenoboost", "bus_split",
        "gx_game_mode", "gx_boost_on", "gpu_boost",
        "ged_boost_enable", "boost_gpu_enable", "boost_extra",
        "gpu_boost_level", "boost_affinity", "fpsgo_enable",
        "inflight_low_latency", "iostats", "rq_affinity",
        "clkgate_enable", "hibern8_on_idle_enable",
        "vfs_cache_pressure",
    };
    for (const auto name : kAllowed) {
        if (lower == name) return true;
    }
    return false;
}

void SemanticKnobEngine::try_register_memory_bus_node(
    const v5::MemoryBusNodeInfo& bus,
    std::unordered_map<std::string, bool>& seen) noexcept {
    if (bus.min_freq_path.empty() || bus.opps_hz.size() < 2U || seen.contains(bus.min_freq_path)) return;
    if (!is_regular_writable(bus.min_freq_path)) return;

    const std::string base = read_line_trimmed(bus.min_freq_path);
    int64_t ival = 0;
    if (base.empty() || !parse_i64_exact(base, ival) || ival <= 0) return;

    DiscoveredKnob knob{};
    knob.path = bus.min_freq_path;
    knob.leaf = bus.name + "/min_freq";
    knob.family = KnobFamily::MemoryCache;
    knob.kind = KnobValueKind::OppFreq;
    knob.baseline_value = base;
    knob.baseline_int = ival;
    knob.is_memory_bus_opp = true;
    knob.opp_table_khz = bus.opps_hz; // Sorted ascending OPP table (Hz/kHz unit preserved from node)
    knob.apply_in_launch_burst = true;
    knob.apply_in_gaming = true;
    knob.apply_in_interactive = true;

    seen[knob.path] = true;
    knobs_.push_back(std::move(knob));
}

void SemanticKnobEngine::try_register_node(
    const std::string& path,
    const std::string& leaf,
    const std::vector<uint64_t>& cluster_opps,
    std::unordered_map<std::string, bool>& seen) noexcept {
    if (path.empty() || leaf.empty() || seen.contains(path)) return;
    if (is_forbidden_knob_name(leaf)) return;

    // Zero-AVC Probe Hygiene (Android 15 / GKI 6.6):
    // Check the exact allowlisted leaf name BEFORE calling stat/access/open so restricted
    // sysctl/sysfs nodes in /proc/sys/kernel, kgsl, or ufshc are never touched at all.
    const std::string lower = to_lower_copy(leaf);
    if (!is_allowlisted_knob_name(lower)) return;
    if (!is_regular_writable(path)) return;

    const std::string base = read_line_trimmed(path);
    if (base.empty()) return;

    DiscoveredKnob knob{};
    knob.path = path;
    knob.leaf = leaf;
    knob.baseline_value = base;

    bool bval = false;
    bool uses_yn = false;
    int64_t ival = 0;

    // 1. CPU / WALT / EAS Boost & Latency Family
    if (lower == "boost") {
        // Silicon physics: per-cluster walt/boost pins cluster to hispeed even at low load.
        // Strictly limit to short transient LaunchBurst (1.2-2.4s) when OEM baseline is 0 —
        // NEVER touch Qualcomm's refcounted /proc/sys/walt/sched_boost or hold during Gaming.
        if (!parse_bool_token(base, bval, uses_yn) || bval) return;
        knob.family = KnobFamily::CpuBoost;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_burst_value = 1;
        knob.apply_in_launch_burst = true;
    } else if (lower == "pl") {
        // Qualcomm WALT Predictive Load (0/1) — workload-proportional, safe for active modes.
        if (!parse_bool_token(base, bval, uses_yn)) return;
        knob.family = KnobFamily::CpuBoost;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_burst_value = 1;
        knob.active_gaming_value = 1;
        knob.active_interactive_value = 1;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
        knob.apply_in_interactive = true;
    } else if (lower == "sched_conservative_pl") {
        if (!parse_bool_token(base, bval, uses_yn)) return;
        knob.family = KnobFamily::CpuBoost;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_burst_value = 0;
        knob.active_gaming_value = 0;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    } else if (lower == "rtg_boost_freq" && !cluster_opps.empty()) {
        // Respect OEM disabled rtg_boost_freq == 0 (e.g. Big cluster intentionally unboosted).
        // Only apply gentle OEM-relative uplift during LaunchBurst/Gaming on OEM-enabled clusters.
        if (!parse_i64_exact(base, ival) || ival <= 0) return;
        knob.family = KnobFamily::CpuBoost;
        knob.kind = KnobValueKind::OppFreq;
        knob.baseline_int = ival;
        knob.opp_table_khz = cluster_opps;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    } else if (lower == "sched_upmigrate" || lower == "sched_downmigrate") {
        std::vector<int64_t> nums;
        if (!parse_int_list(base, nums)) return;
        for (int64_t v : nums) {
            if (v < 20 || v > 100) return;
        }
        knob.family = KnobFamily::CpuBoost;
        knob.kind = KnobValueKind::MigratePair;
        // Maintain WALT's strict sched_downmigrate <= sched_upmigrate kernel invariant:
        // downmigrate lowers slightly more than upmigrate, and rollback restores upmigrate first.
        const bool is_down = (lower == "sched_downmigrate");
        knob.active_burst_value = is_down ? -10 : -8;
        knob.active_gaming_value = is_down ? -8 : -6;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    } else if (lower == "sched_min_task_util_for_boost" ||
               lower == "sched_min_task_util_for_colocation") {
        if (!parse_i64_exact(base, ival) || ival <= 0 || ival > 1000) return;
        knob.family = KnobFamily::CpuBoost;
        knob.kind = KnobValueKind::RelativeInt;
        knob.baseline_int = ival;
        knob.active_burst_value = std::max<int64_t>(10, (ival * 85) / 100);
        knob.active_gaming_value = std::max<int64_t>(10, (ival * 88) / 100);
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    } else if (lower == "context_burst_count") {
        if (!parse_i64_exact(base, ival) || ival < 0 || ival > 64) return;
        knob.family = KnobFamily::CpuBoost;
        knob.kind = KnobValueKind::RelativeInt;
        knob.baseline_int = ival;
        knob.active_burst_value = std::clamp<int64_t>(ival + 2, 2, 16);
        knob.active_gaming_value = std::clamp<int64_t>(ival + 2, 2, 16);
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    }
    // 2. GPU / Adreno / MediaTek GED Latency Family
    else if (lower == "adrenoboost") {
        if (!parse_i64_exact(base, ival) || ival < 0 || ival > 3) return;
        knob.family = KnobFamily::GpuLatency;
        knob.kind = KnobValueKind::IntLevel;
        knob.baseline_int = ival;
        knob.active_burst_value = 1;
        knob.active_gaming_value = 2;
        knob.active_interactive_value = 1;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
        knob.apply_in_interactive = true;
    } else if (lower == "bus_split") {
        if (!parse_bool_token(base, bval, uses_yn)) return;
        knob.family = KnobFamily::GpuLatency;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_gaming_value = 0; // Unified bus throughput during heavy gaming
        knob.apply_in_gaming = true;
    } else if (lower == "gx_game_mode" || lower == "gx_boost_on" || lower == "gpu_boost" ||
               lower == "ged_boost_enable" || lower == "boost_gpu_enable" || lower == "boost_extra") {
        if (!parse_bool_token(base, bval, uses_yn)) return;
        knob.family = KnobFamily::GpuLatency;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_burst_value = 1;
        knob.active_gaming_value = 1;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    } else if (lower == "gpu_boost_level") {
        // MediaTek GED gpu_boost_level (0..100 integer hint, OEM-relative gentle uplift in Gaming/Burst)
        if (!parse_i64_exact(base, ival) || ival < 0 || ival > 100) return;
        knob.family = KnobFamily::GpuLatency;
        knob.kind = KnobValueKind::RelativeInt;
        knob.baseline_int = ival;
        knob.active_burst_value = std::min<int64_t>(60, std::max<int64_t>(ival + 15, 25));
        knob.active_gaming_value = std::min<int64_t>(75, std::max<int64_t>(ival + 25, 40));
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    } else if (lower == "boost_affinity" || lower == "fpsgo_enable") {
        // MediaTek FPSGO safe affinity hint (0/1); only enable in Gaming/Burst if OEM left at 0
        if (!parse_bool_token(base, bval, uses_yn) || bval) return;
        knob.family = KnobFamily::CpuBoost;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_burst_value = 1;
        knob.active_gaming_value = 1;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    }
    // 3. UFS / Block Queue Latency Family
    else if (lower == "inflight_low_latency") {
        // Zero idle power penalty: only affects in-flight UFS commands.
        if (!parse_bool_token(base, bval, uses_yn)) return;
        knob.family = KnobFamily::StorageLatency;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_burst_value = 1;
        knob.active_gaming_value = 1;
        knob.active_interactive_value = 1;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
        knob.apply_in_interactive = true;
    } else if (lower == "iostats") {
        if (!parse_bool_token(base, bval, uses_yn)) return;
        knob.family = KnobFamily::StorageLatency;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_burst_value = 0;
        knob.active_gaming_value = 0;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    } else if (lower == "rq_affinity") {
        if (!parse_i64_exact(base, ival) || ival < 0 || ival > 2) return;
        knob.family = KnobFamily::StorageLatency;
        knob.kind = KnobValueKind::IntLevel;
        knob.baseline_int = ival;
        knob.active_burst_value = 2;
        knob.active_gaming_value = 2;
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
    } else if (lower == "clkgate_enable" || lower == "hibern8_on_idle_enable") {
        // UFS PHY physics: keeping link awake saves wake latency ONLY during short LaunchBurst
        // sequential reads; never hold disabled during sustained Gaming when flash is 99% idle.
        if (!parse_bool_token(base, bval, uses_yn)) return;
        knob.family = KnobFamily::StorageLatency;
        knob.kind = KnobValueKind::BoolToggle;
        knob.uses_yn_bool = uses_yn;
        knob.active_burst_value = 0;
        knob.apply_in_launch_burst = true;
    }
    // 4. Memory Cache Preservation Family
    else if (lower == "vfs_cache_pressure") {
        if (!parse_i64_exact(base, ival) || ival < 20 || ival > 300) return;
        knob.family = KnobFamily::MemoryCache;
        knob.kind = KnobValueKind::RelativeInt;
        knob.baseline_int = ival;
        knob.active_burst_value = std::max<int64_t>(40, (ival * 80) / 100);
        knob.active_gaming_value = std::max<int64_t>(40, (ival * 80) / 100);
        knob.active_interactive_value = std::max<int64_t>(45, (ival * 85) / 100);
        knob.apply_in_launch_burst = true;
        knob.apply_in_gaming = true;
        knob.apply_in_interactive = true;
    } else {
        return;
    }

    seen[path] = true;
    knobs_.push_back(std::move(knob));
}

void SemanticKnobEngine::discover(
    const v5::HardwareTopology& topo,
    const std::string& sysfs_root,
    const std::string& procfs_root) noexcept {
    rollback_all();
    knobs_.clear();
    stats_ = {};

    std::unordered_map<std::string, bool> seen;
    auto scan_dir = [&](const fs::path& dir, const std::vector<uint64_t>& opps) {
        std::error_code ec;
        if (!fs::is_directory(dir, ec) || ec) return;
        size_t scanned = 0U;
        for (fs::directory_iterator it(dir, fs::directory_options::skip_permission_denied, ec), end;
             !ec && it != end && scanned++ < 256U; it.increment(ec)) {
            const std::string leaf = it->path().filename().string();
            if (!is_allowlisted_knob_name(to_lower_copy(leaf))) continue;
            std::error_code iec;
            if (!it->is_regular_file(iec) || iec) continue;
            try_register_node(it->path().string(), leaf, opps, seen);
        }
    };

    // 1. CPU governor & scheduler directories (Qualcomm WALT, EAS, MediaTek FPSGO)
    for (const auto& cluster : topo.cpu_clusters) {
        if (cluster.policy_path.empty()) continue;
        const fs::path pdir(cluster.policy_path);
        if (!cluster.governor.empty()) {
            scan_dir(pdir / cluster.governor, cluster.opps_khz);
        }
        scan_dir(pdir, cluster.opps_khz);
    }
    scan_dir(fs::path(procfs_root) / "sys/walt", {});
    // Probe context_burst_count directly rather than listing /proc/sys/kernel (zero SELinux AVC on Android 15).
    try_register_node((fs::path(procfs_root) / "sys/kernel/context_burst_count").string(),
                      "context_burst_count", {}, seen);
    scan_dir(fs::path(sysfs_root) / "module/mtk_fpsgo/parameters", {});
    scan_dir(fs::path(sysfs_root) / "kernel/fpsgo/fbt", {});

    // 2. GPU device & MediaTek GED / Mali / Exynos parameters
    if (topo.gpu.available && !topo.gpu.device_path.empty()) {
        scan_dir(fs::path(topo.gpu.device_path), {});
    }
    scan_dir(fs::path(sysfs_root) / "module/ged/parameters", {});
    scan_dir(fs::path(sysfs_root) / "kernel/ged/hal", {});

    // 3. Physical storage queues & parent UFS host controller directories (Qualcomm/MediaTek/Exynos/Tensor)
    for (const auto& q : topo.storage_queues) {
        if (q.is_mapper || q.read_ahead_kb_path.empty()) continue;
        const fs::path qdir = fs::path(q.read_ahead_kb_path).parent_path();
        scan_dir(qdir, {});
        // Walk up to 5 ancestors to find UFS host controller latency knobs (e.g. ufshc/inflight_low_latency)
        fs::path anc = qdir.parent_path();
        for (int depth = 0; depth < 5 && !anc.empty() && anc != anc.root_path(); ++depth) {
            const std::string name = to_lower_copy(anc.filename().string());
            if (name.find("ufshc") != std::string::npos || name.find("ufs") != std::string::npos) {
                scan_dir(anc, {});
                break;
            }
            anc = anc.parent_path();
        }
    }

    // 4. VM cache tuning, eMMC/UFS writeback, stat_interval + Coupled Devfreq Memory Bus nodes
    const bool is_emmc = (topo.primary_storage == v5::StorageType::eMMC);
    const bool is_zstd = (topo.zram_active && topo.vm.zram_comp_algorithm == "zstd");
    auto register_int_equilibrium = [&](const std::string& path,
                                        const char* leaf,
                                        KnobFamily family,
                                        int64_t lo,
                                        int64_t hi,
                                        int64_t burst_v,
                                        int64_t game_v,
                                        int64_t inter_v,
                                        int64_t eff_v,
                                        bool keep_thermal,
                                        bool sovereign = false) {
        if (path.empty() || seen.contains(path)) return;
        const std::string base = read_line_trimmed(path);
        int64_t bval = 0;
        if (base.empty() || !parse_i64_exact(base, bval) || bval < lo || bval > hi) return;
        DiscoveredKnob k{};
        k.path = path;
        k.leaf = leaf;
        k.family = family;
        k.kind = KnobValueKind::IntLevel;
        k.baseline_value = base;
        k.baseline_int = bval;
        k.active_burst_value = burst_v;
        k.active_gaming_value = game_v;
        k.active_interactive_value = inter_v;
        k.active_efficiency_value = eff_v;
        k.apply_in_launch_burst = true;
        k.apply_in_gaming = true;
        k.apply_in_interactive = true;
        k.apply_in_efficiency = true;
        k.keep_during_thermal_guard = keep_thermal;
        k.sovereign_guard = sovereign;
        seen[path] = true;
        knobs_.push_back(std::move(k));
    };
    auto register_dynamic_writeback = [&](const std::string& path,
                                          const char* leaf,
                                          int64_t lo,
                                          int64_t hi,
                                          bool sovereign = false) {
        if (path.empty() || seen.contains(path)) return;
        const std::string base = read_line_trimmed(path);
        int64_t bval = 0;
        if (base.empty() || !parse_i64_exact(base, bval) || bval < lo || bval > hi) return;
        DiscoveredKnob k{};
        k.path = path;
        k.leaf = leaf;
        k.family = KnobFamily::MemoryCache;
        k.kind = KnobValueKind::DynamicWriteback;
        k.baseline_value = base;
        k.baseline_int = bval;
        k.apply_in_launch_burst = true;
        k.apply_in_gaming = true;
        k.apply_in_interactive = true;
        k.apply_in_efficiency = true;
        k.keep_during_thermal_guard = true;
        k.is_emmc_media = is_emmc;
        k.is_zstd_zram = is_zstd;
        k.sovereign_guard = sovereign;
        seen[path] = true;
        knobs_.push_back(std::move(k));
    };
    register_dynamic_writeback(topo.vm.vfs_cache_pressure_path, "vfs_cache_pressure", 10, 500, true);
    register_dynamic_writeback(topo.vm.dirty_ratio_path, "dirty_ratio", 5, 90, true);
    register_dynamic_writeback(topo.vm.dirty_background_ratio_path, "dirty_background_ratio", 1, 80, true);
    register_dynamic_writeback(topo.vm.dirty_writeback_cs_path, "dirty_writeback_centisecs", 50, 6000);
    register_dynamic_writeback(topo.vm.stat_interval_path, "stat_interval", 1, 60);

    // 4b. Flash storage add_random=0 (zero rotational entropy overhead on eMMC/UFS)
    for (const auto& q : topo.storage_queues) {
        if (q.is_mapper || q.add_random_path.empty() || seen.contains(q.add_random_path)) continue;
        const std::string base = read_line_trimmed(q.add_random_path);
        bool bval = false;
        bool uses_yn = false;
        if (!parse_bool_token(base, bval, uses_yn)) continue;
        DiscoveredKnob k{};
        k.path = q.add_random_path;
        k.leaf = "add_random";
        k.family = KnobFamily::StorageLatency;
        k.kind = KnobValueKind::BoolToggle;
        k.baseline_value = base;
        k.uses_yn_bool = uses_yn;
        k.active_burst_value = 0;
        k.active_gaming_value = 0;
        k.active_interactive_value = 0;
        k.active_efficiency_value = 0;
        k.apply_in_launch_burst = true;
        k.apply_in_gaming = true;
        k.apply_in_interactive = true;
        k.apply_in_efficiency = true;
        k.keep_during_thermal_guard = true;
        k.sovereign_guard = true;
        seen[q.add_random_path] = true;
        knobs_.push_back(std::move(k));
    }

    // 4c. Network / TCP Congestion Control (auto-BBR if kernel supports it, fq qdisc, TCP Fast Open)
    if (!topo.network.tcp_congestion_path.empty() && !topo.network.preferred_bbr_algo.empty() &&
        !seen.contains(topo.network.tcp_congestion_path)) {
        DiscoveredKnob k{};
        k.path = topo.network.tcp_congestion_path;
        k.leaf = "tcp_congestion_control";
        k.family = KnobFamily::NetworkStack;
        k.kind = KnobValueKind::StringToken;
        k.baseline_value = topo.network.baseline_tcp_congestion;
        k.target_string = topo.network.preferred_bbr_algo;
        k.apply_in_launch_burst = true;
        k.apply_in_gaming = true;
        k.apply_in_interactive = true;
        k.apply_in_efficiency = true;
        k.keep_during_thermal_guard = true;
        k.sovereign_guard = true;
        seen[k.path] = true;
        knobs_.push_back(std::move(k));

        if (!topo.network.default_qdisc_path.empty() && !seen.contains(topo.network.default_qdisc_path)) {
            DiscoveredKnob qk{};
            qk.path = topo.network.default_qdisc_path;
            qk.leaf = "default_qdisc";
            qk.family = KnobFamily::NetworkStack;
            qk.kind = KnobValueKind::StringToken;
            qk.baseline_value = topo.network.baseline_qdisc;
            qk.target_string = "fq";
            qk.apply_in_launch_burst = true;
            qk.apply_in_gaming = true;
            qk.apply_in_interactive = true;
            qk.apply_in_efficiency = true;
            qk.keep_during_thermal_guard = true;
            qk.sovereign_guard = true;
            seen[qk.path] = true;
            knobs_.push_back(std::move(qk));
        }
    }
    register_int_equilibrium(topo.network.tcp_fastopen_path, "tcp_fastopen",
                             KnobFamily::NetworkStack, 0, 7, 3, 3, 3, 3, true, true);

    // 4d. Coupled Dynamic EAS CPU Governor:
    //     Always evaluate available_governors against the silicon EAS hierarchy
    //     (walt > sugov_ext > sched_pixel > energy_step > schedhorizon > schedutil)
    //     so CoreFlow actively self-corrects even if a cluster was previously left on generic
    //     schedutil/powersave/conservative, while keeping CFJ4 baseline rollback 100% intact.
    for (const auto& cluster : topo.cpu_clusters) {
        if (cluster.governor_path.empty() || seen.contains(cluster.governor_path)) continue;
        std::vector<std::string> eas_cands;
        if (!cluster.available_governors.empty()) {
            for (const char* pref : {"walt", "sugov_ext", "sched_pixel", "energy_step", "schedhorizon", "schedutil"}) {
                if (std::find(cluster.available_governors.begin(),
                              cluster.available_governors.end(), pref) != cluster.available_governors.end()) {
                    eas_cands.emplace_back(pref);
                }
            }
        }
        std::string target_gov = !eas_cands.empty() ? eas_cands.front() : cluster.governor;
        if (target_gov.empty()) continue;
        if (eas_cands.empty()) eas_cands.push_back(target_gov);
        const bool has_perf = std::find(cluster.available_governors.begin(),
                                        cluster.available_governors.end(),
                                        "performance") != cluster.available_governors.end();
        DiscoveredKnob gk{};
        gk.path = cluster.governor_path;
        gk.leaf = "scaling_governor";
        gk.family = KnobFamily::CpuGovernor;
        gk.kind = KnobValueKind::StringToken;
        gk.baseline_value = cluster.governor;
        gk.target_string = target_gov;
        gk.eas_candidates = std::move(eas_cands);
        gk.is_performance_capable = has_perf;
        gk.is_big_or_mid_cluster = (cluster.role == v5::ClusterRole::Big || cluster.role == v5::ClusterRole::Mid);
        gk.apply_in_launch_burst = true;
        gk.apply_in_gaming = true;
        gk.apply_in_interactive = true;
        gk.apply_in_efficiency = true;
        gk.keep_during_thermal_guard = true;
        gk.sovereign_guard = true;
        seen[gk.path] = true;
        knobs_.push_back(std::move(gk));
    }

    for (const auto& bus : topo.memory_bus_nodes) {
        try_register_memory_bus_node(bus, seen);
    }

    // Sorted ascending: sched_downmigrate precedes sched_upmigrate during activation (lowering).
    std::sort(knobs_.begin(), knobs_.end(), [](const DiscoveredKnob& a, const DiscoveredKnob& b) {
        return a.path < b.path;
    });

    stats_.discovered_total = static_cast<uint32_t>(knobs_.size());
    for (const auto& k : knobs_) {
        switch (k.family) {
            case KnobFamily::CpuBoost: ++stats_.cpu_knobs; break;
            case KnobFamily::GpuLatency: ++stats_.gpu_knobs; break;
            case KnobFamily::StorageLatency: ++stats_.storage_knobs; break;
            case KnobFamily::MemoryCache:
                ++stats_.memory_knobs;
                if (k.is_memory_bus_opp) ++stats_.memory_bus_knobs;
                break;
            case KnobFamily::NetworkStack: ++stats_.network_knobs; break;
            case KnobFamily::CpuGovernor: ++stats_.governor_knobs; break;
        }
    }
}

bool SemanticKnobEngine::write_knob(
    const DiscoveredKnob& knob,
    const std::string& target,
    uint64_t now_ms) noexcept {
    if (knob.path.empty() || target.empty()) return false;
    // Dual-Boundary Rule: OEM-owned passive nodes remain untouched.
    if (oem_map_.is_blocked(knob.path, now_ms)) return false;
    // Sovereign Circuit Breaker: if quarantined (3 attempts / 5s), do not enter a write-loop.
    if (coordinator_ != nullptr && coordinator_->is_node_quarantined(knob.path, now_ms)) {
        return false;
    }

    const std::string live = read_line_trimmed(knob.path);
    if (live.empty()) return false;

    if (!oem_map_.check_cooldown_expired(knob.path, live, now_ms)) {
        return false;
    }

    const auto prev = last_written_.find(knob.path);
    if (prev != last_written_.end() && live != prev->second) {
        if (coordinator_ != nullptr) {
            // Sovereign Tamper Guard (Reclaim-First + 3x/5s Circuit Breaker):
            // An external writer modified a CFAE actively-leased node!
            const MutationDomain domain =
                knob.family == KnobFamily::GpuLatency ? MutationDomain::GpuDevfreq :
                knob.family == KnobFamily::StorageLatency ? MutationDomain::BlockIo :
                knob.family == KnobFamily::MemoryCache ? MutationDomain::VmMemory :
                MutationDomain::CpuPolicy;
            const std::string reason = "CFAE Sovereign Thermal & Scheduling Equilibrium";
            uint32_t attempts = 0U;
            const auto action = coordinator_->evaluate_tamper_reclaim(
                domain, knob.path, prev->second, live, now_ms, &attempts);
            if (action == TamperGuardAction::CircuitOpenQuarantine) {
                if (coordinator_->breaker_trip_count(knob.path) >= 2U) {
                    // Repeated breaker trips across quarantine windows indicate a persistent root OEM
                    // daemon (e.g. mi_thermald / perf-hal) rather than a one-off user tweaker.
                    // Unlock 0444, roll back cleanly, and hand over to OemCollaborationMap to prevent
                    // perpetual 30s tug-of-war cycles and notification spam.
                    (void)baseline_.rollback(knob.path);
                    oem_map_.record_contention(knob.path, live, now_ms);
                    last_written_.erase(knob.path);
                    return false;
                }
                (void)baseline_.lock_node_readonly(knob.path);
                coordinator_->finalize_tamper_event(
                    domain, knob.path, prev->second, live, false, true, attempts, reason, now_ms);
                return false;
            }
            // Slow-cadence persistent OEM daemon detection (e.g. HyperOS 4 perfd/joyose rewriting
            // WALT boost/colocation every 4-15s, just outside the 5s fast circuit-breaker window):
            // after 4 cumulative rewrites on the same node, roll back cleanly and yield to
            // OemCollaborationMap to guarantee 0 perpetual write-wars.
            if (coordinator_->breaker_trip_count(knob.path) == 0U &&
                coordinator_->node_tamper_count(knob.path) >= 4U) {
                (void)baseline_.rollback(knob.path);
                oem_map_.record_contention(knob.path, live, now_ms);
                last_written_.erase(knob.path);
                return false;
            }
            // Reclaim-First: restore our target value, verify readback, and re-lock 0444.
            const std::string reclaim_target = target.empty() ? prev->second : target;
            bool reclaimed = false;
            if (baseline_.reclaim_mutation(knob.path, reclaim_target)) {
                const std::string verify = read_line_trimmed(knob.path);
                if (verify == reclaim_target) {
                    (void)baseline_.lock_node_readonly(knob.path);
                    last_written_[knob.path] = verify;
                    reclaimed = true;
                }
            }
            coordinator_->finalize_tamper_event(
                domain, knob.path, reclaim_target, live, reclaimed, false, attempts, reason, now_ms);
            if (reclaimed) {
                return true;
            }
            // If kernel/OEM hardware strictly rejected reclaim, roll back cleanly and yield to OEM map.
            (void)baseline_.rollback(knob.path);
            oem_map_.record_contention(knob.path, live, now_ms);
            last_written_.erase(knob.path);
            return false;
        }
        (void)baseline_.rollback(knob.path);
        oem_map_.record_contention(knob.path, live, now_ms);
        last_written_.erase(knob.path);
        return false;
    }

    // If the kernel already holds the target value:
    // - For regular boost knobs that we never mutated, leave untouched so stats stay honest.
    // - For sovereign_guard knobs (e.g. scaling_governor, tcp_congestion_control), capture baseline
    //   and lock 0444 so external tampering is immediately detected & reclaimed by ActiveTamperGuard.
    if (live == target) {
        if (coordinator_ != nullptr) {
            if (prev != last_written_.end()) {
                (void)baseline_.lock_node_readonly(knob.path);
            } else if (knob.sovereign_guard && baseline_.capture(knob.path)) {
                (void)baseline_.lock_node_readonly(knob.path);
                last_written_[knob.path] = live;
            }
        }
        return true;
    }

    if (!baseline_.capture(knob.path)) return false;
    if (!baseline_.apply_mutation(knob.path, target)) return false;
    const std::string verify = read_line_trimmed(knob.path);
    if (verify != target) {
        (void)baseline_.rollback(knob.path);
        oem_map_.record_contention(knob.path, verify, now_ms);
        last_written_.erase(knob.path);
        return false;
    }
    if (coordinator_ != nullptr) {
        // Lock actively leased node read-only (0444) to deter external user tweakers (e.g. FKM).
        (void)baseline_.lock_node_readonly(knob.path);
    }
    last_written_[knob.path] = verify;
    return true;
}

bool SemanticKnobEngine::force_resync_node(const std::string& path, uint64_t now_ms) noexcept {
    if (path.empty()) return false;
    if (coordinator_ != nullptr) {
        coordinator_->clear_node_quarantine(path);
    }
    const auto it = last_written_.find(path);
    if (it == last_written_.end()) return false;
    if (oem_map_.is_blocked(path, now_ms)) return false;

    const std::string expected = it->second;
    if (!baseline_.reclaim_mutation(path, expected)) return false;
    const std::string verify = read_line_trimmed(path);
    if (verify != expected) return false;
    if (coordinator_ != nullptr) {
        (void)baseline_.lock_node_readonly(path);
    }
    last_written_[path] = verify;
    return true;
}

void SemanticKnobEngine::rollback_knob(const std::string& path) noexcept {
    if (!last_written_.contains(path)) return;
    (void)baseline_.rollback(path);
    last_written_.erase(path);
}

void SemanticKnobEngine::rollback_all() noexcept {
    // Deterministic reverse-lexicographical rollback ensures sched_upmigrate restores UP
    // BEFORE sched_downmigrate restores UP (preserving WALT's down <= up invariant).
    std::vector<std::string> paths;
    paths.reserve(last_written_.size());
    for (const auto& [path, _] : last_written_) {
        paths.push_back(path);
    }
    std::sort(paths.begin(), paths.end(), std::greater<std::string>());
    for (const auto& path : paths) {
        (void)baseline_.rollback(path);
    }
    last_written_.clear();
    stats_.active_managed = 0U;
    stats_.active_cpu_gpu_boost = 0U;
    stats_.active_memory_bus = 0U;
}

void SemanticKnobEngine::apply(
    v5::ContextMode mode,
    v5::PerformanceProfile profile,
    double capacity_scale,
    bool thermal_guard,
    bool enabled,
    double avail_ram_ratio,
    double mem_psi,
    uint64_t now_ms,
    bool passive_media_only,
    const SymbioticHints& hints) noexcept {
    const double scale = std::isfinite(capacity_scale) ? std::clamp(capacity_scale, 0.25, 1.0) : 1.0;

    // Hard release on disabled / Excluded / ScreenOff: 100% factory restore across ALL domains.
    const bool hard_release =
        !enabled ||
        mode == v5::ContextMode::Excluded ||
        mode == v5::ContextMode::ScreenOff;
    if (hard_release) {
        if (!last_written_.empty()) rollback_all();
        stats_.active_cpu_gpu_boost = 0U;
        stats_.active_memory_bus = 0U;
        return;
    }

    // Boost/latency knobs release on Efficiency, passive video playback, ThermalGuard, or thermal pacing,
    // while zero-power equilibrium knobs (TCP BBR, flash add_random, eMMC/UFS writeback, sovereign EAS governor)
    // remain active & TamperGuard-protected while the device is awake.
    const bool release_boost_knobs =
        thermal_guard ||
        scale < 0.90 ||
        passive_media_only ||
        !hints.allow_speculative_boost ||
        mode == v5::ContextMode::Efficiency;

    const bool bypass_boost = causal_verifier_ != nullptr &&
        causal_verifier_->is_bypassed(CausalDomain::SemanticCpuGpuBoost, thermal_guard);
    const bool bypass_bus = causal_verifier_ != nullptr &&
        causal_verifier_->is_bypassed(CausalDomain::MemoryBusFloor, thermal_guard);

    const bool is_burst = (mode == v5::ContextMode::LaunchBurst);
    const bool is_gaming = (mode == v5::ContextMode::Gaming);
    const bool is_interactive = (mode == v5::ContextMode::Interactive);
    const bool is_efficiency = (mode == v5::ContextMode::Efficiency);
    const bool battery_profile = (profile == v5::PerformanceProfile::Battery);
    const double bus_scale = std::isfinite(hints.memory_bus_scale)
        ? std::clamp(hints.memory_bus_scale, 1.0, 1.25)
        : 1.0;

    // Phase 1: Roll back any knobs that should no longer be active (reverse order preserves up >= down).
    std::vector<size_t> to_apply;
    to_apply.reserve(knobs_.size());
    for (size_t idx = knobs_.size(); idx > 0U; --idx) {
        const auto& knob = knobs_[idx - 1U];
        if (release_boost_knobs && !knob.keep_during_thermal_guard) {
            rollback_knob(knob.path);
            continue;
        }
        bool should_apply =
            (is_burst && knob.apply_in_launch_burst) ||
            (is_gaming && knob.apply_in_gaming) ||
            (is_interactive && knob.apply_in_interactive) ||
            (is_efficiency && knob.apply_in_efficiency);

        // Coupled Compute <-> Memory Bus: only raise memory bus floor when orchestrator requests > 1.02x
        // and battery profile isn't restricting non-burst boost.
        if (knob.is_memory_bus_opp) {
            should_apply = should_apply && !battery_profile && (bus_scale > 1.02);
        }

        // Symbiotic GPU/Memory co-pacing: allow GPU latency & bus supply knobs during GPU-bound Interactive
        if (!should_apply && !release_boost_knobs && is_interactive && hints.boost_gpu_memory_supply &&
            knob.family == KnobFamily::GpuLatency && knob.apply_in_gaming) {
            should_apply = true;
        }
        // Symbiotic Cluster Spread: allow WALT migration pair knobs to spread single-core saturation
        if (!should_apply && !release_boost_knobs && is_interactive && hints.encourage_cluster_spread &&
            knob.kind == KnobValueKind::MigratePair && knob.apply_in_gaming) {
            should_apply = true;
        }

        if (battery_profile && !is_burst &&
            (knob.family == KnobFamily::CpuBoost || knob.family == KnobFamily::GpuLatency)) {
            should_apply = false;
        }
        if (knob.family == KnobFamily::MemoryCache && !knob.is_memory_bus_opp && !knob.keep_during_thermal_guard &&
            (avail_ram_ratio < 0.30 || mem_psi >= 8.0)) {
            should_apply = false;
        }

        // Online Causal Verification auto-bypass: immediately roll back & skip proven no-op domains.
        if (bypass_boost && (knob.family == KnobFamily::CpuBoost || knob.family == KnobFamily::GpuLatency)) {
            should_apply = false;
        }
        if (bypass_bus && knob.is_memory_bus_opp) {
            should_apply = false;
        }

        if (!should_apply) {
            rollback_knob(knob.path);
        } else {
            to_apply.push_back(idx - 1U);
        }
    }

    // Phase 2: Apply active knobs in ascending order (downmigrate lowers before upmigrate).
    std::reverse(to_apply.begin(), to_apply.end());

    // Pre-compute coupled dirty_ratio ceiling BEFORE iterating to_apply because
    // "/proc/sys/vm/dirty_background_ratio" sorts alphabetically before "/proc/sys/vm/dirty_ratio".
    const double io_norm_phase2 = std::isfinite(hints.io_psi) ? std::clamp(hints.io_psi / 25.0, 0.0, 1.0) : 0.0;
    const double ram_tight_phase2 = std::clamp((0.40 - avail_ram_ratio) / 0.30, 0.0, 1.0);
    const bool active_latency_phase2 = (is_burst || is_gaming || is_interactive) && !release_boost_knobs;
    const bool reclaim_storm_phase2 = hints.direct_reclaim_storm || mem_psi >= 15.0 || avail_ram_ratio < 0.18;
    const auto compute_dirty_ratio_target = [&](const DiscoveredKnob& k) noexcept -> int64_t {
        const double base = static_cast<double>(std::max<int64_t>(k.baseline_int, 1));
        const double media_factor = k.is_emmc_media ? 0.65 : 0.90;
        const double storm_trim = reclaim_storm_phase2 ? 0.80 : 1.0;
        const double factor = active_latency_phase2
            ? std::clamp(media_factor + 0.10, 0.70, 0.95) * (1.0 - io_norm_phase2 * 0.25 - ram_tight_phase2 * 0.15) * storm_trim
            : std::clamp(media_factor + 0.28 * (1.0 - io_norm_phase2), 0.85, 1.0) * storm_trim;
        return std::clamp<int64_t>(std::llround(base * factor), 10, std::max<int64_t>(k.baseline_int, 15));
    };
    int64_t active_dirty_ratio_cap = 0;
    for (size_t idx : to_apply) {
        if (knobs_[idx].kind == KnobValueKind::DynamicWriteback && knobs_[idx].leaf == "dirty_ratio") {
            active_dirty_ratio_cap = compute_dirty_ratio_target(knobs_[idx]);
            break;
        }
    }
    if (active_dirty_ratio_cap == 0) {
        for (const auto& k : knobs_) {
            if (k.kind == KnobValueKind::DynamicWriteback && k.leaf == "dirty_ratio" && k.baseline_int > 0) {
                active_dirty_ratio_cap = k.baseline_int;
                break;
            }
        }
    }

    for (size_t idx : to_apply) {
        auto& knob = knobs_[idx];
        std::string target;
        switch (knob.kind) {
            case KnobValueKind::BoolToggle: {
                const bool gpu_mem_boost = hints.boost_gpu_memory_supply &&
                    (knob.family == KnobFamily::GpuLatency || knob.family == KnobFamily::MemoryCache);
                const int64_t v = is_burst ? knob.active_burst_value :
                                  (is_gaming || gpu_mem_boost) ? knob.active_gaming_value :
                                  is_efficiency ? knob.active_efficiency_value :
                                              knob.active_interactive_value;
                target = format_bool_token(v != 0, knob.uses_yn_bool, knob.baseline_value);
                break;
            }
            case KnobValueKind::IntLevel:
            case KnobValueKind::RelativeInt: {
                const bool gpu_mem_boost = hints.boost_gpu_memory_supply &&
                    (knob.family == KnobFamily::GpuLatency || knob.family == KnobFamily::MemoryCache);
                const int64_t v = is_burst ? knob.active_burst_value :
                                  (is_gaming || gpu_mem_boost) ? knob.active_gaming_value :
                                  is_efficiency ? knob.active_efficiency_value :
                                              knob.active_interactive_value;
                target = std::to_string(v);
                break;
            }
            case KnobValueKind::StringToken: {
                if (knob.family == KnobFamily::CpuGovernor) {
                    // Evidence-driven EAS self-correction (15-min window, >=30 active samples, 6h anti-flapping cooldown)
                    if ((is_interactive || is_gaming) && !thermal_guard &&
                        knob.eas_candidates.size() >= 2U && now_ms >= knob.eas_locked_until_ms) {
                        if (knob.eas_window_start_ms == 0U) knob.eas_window_start_ms = now_ms;
                        ++knob.eas_eval_samples;
                        const bool degraded =
                            (hints.runqueue_delay_ms > 4.0) ||
                            (hints.p99_deadline_util > 1.15);
                        if (degraded) ++knob.eas_bad_samples;
                        if (knob.eas_eval_samples >= 30U &&
                            now_ms >= knob.eas_window_start_ms + 900'000ULL) {
                            const double bad_ratio =
                                static_cast<double>(knob.eas_bad_samples) /
                                static_cast<double>(knob.eas_eval_samples);
                            if (bad_ratio >= 0.40) {
                                knob.active_eas_idx = (knob.active_eas_idx + 1U) % knob.eas_candidates.size();
                                knob.target_string = knob.eas_candidates[knob.active_eas_idx];
                                knob.eas_locked_until_ms = now_ms + 21'600'000ULL; // 6-hour anti-flapping cooldown
                            }
                            knob.eas_eval_samples = 0U;
                            knob.eas_bad_samples = 0U;
                            knob.eas_window_start_ms = now_ms;
                        }
                    }
                    // Demand-gated performance governor: Big/Mid only when Gaming + cool (<38C) +
                    // scale >= 0.95 + genuine frame/render demand (never wasted heat on light games).
                    const bool cool_for_perf =
                        (hints.battery_temp_c < 0.0 || hints.battery_temp_c < 38.0);
                    const bool demand_for_perf =
                        (hints.p99_deadline_util >= 0.85) ||
                        (hints.render_pressure >= 0.70) ||
                        hints.boost_gpu_memory_supply;
                    if (knob.is_performance_capable && knob.is_big_or_mid_cluster &&
                        is_gaming && !thermal_guard && scale >= 0.95 && !battery_profile &&
                        !hints.cortex_performance_veto && cool_for_perf && demand_for_perf) {
                        target = "performance";
                    } else {
                        target = knob.target_string;
                    }
                } else {
                    target = knob.target_string;
                }
                break;
            }
            case KnobValueKind::DynamicWriteback: {
                // Physics-derived, OEM-relative VM writeback, VFS cache conservation & timer jitter control:
                // Scales continuously from each device's factory baseline, storage bandwidth (eMMC vs UFS),
                // ZRAM compression algorithm, live io_psi / mem_psi / file refaults, and direct reclaim storms.
                const double base = static_cast<double>(std::max<int64_t>(knob.baseline_int, 1));
                const double io_norm = io_norm_phase2;
                const double ram_tight = ram_tight_phase2;
                const double media_factor = knob.is_emmc_media ? 0.65 : 0.90;
                const bool active_latency = active_latency_phase2;
                const bool reclaim_storm = reclaim_storm_phase2;
                int64_t dyn_val = knob.baseline_int;
                if (knob.leaf == "vfs_cache_pressure") {
                    if (reclaim_storm) {
                        // Direct-reclaim storm: release to OEM baseline so kernel immediately frees dentries/inodes.
                        dyn_val = knob.baseline_int;
                    } else if (hints.refault_file_per_sec >= 250.0) {
                        // Coupled with StorageMemoryActuator raising swappiness during file-refault wave:
                        // lower vfs_cache_pressure proportionally below active-latency floor to shield hot dentries/inodes.
                        const double severity = std::clamp((hints.refault_file_per_sec - 250.0) / 1500.0, 0.0, 1.0);
                        const double factor = 0.75 - 0.15 * severity; // 0.75 -> 0.60 of OEM baseline
                        dyn_val = std::clamp<int64_t>(std::llround(base * factor), 40, std::max<int64_t>(knob.baseline_int, 40));
                    } else if (active_latency) {
                        dyn_val = std::clamp<int64_t>(std::llround(base * 0.80), 40, std::max<int64_t>(knob.baseline_int, 40));
                    } else if (knob.is_zstd_zram && avail_ram_ratio >= 0.35 && !release_boost_knobs) {
                        dyn_val = std::clamp<int64_t>(std::llround(base * 0.85), 40, std::max<int64_t>(knob.baseline_int, 40));
                    } else {
                        dyn_val = knob.baseline_int;
                    }
                } else if (knob.leaf == "dirty_ratio") {
                    dyn_val = compute_dirty_ratio_target(knob);
                    active_dirty_ratio_cap = dyn_val;
                } else if (knob.leaf == "dirty_background_ratio") {
                    const double storm_trim = reclaim_storm ? 0.75 : 1.0;
                    const double factor = active_latency
                        ? media_factor * (1.0 - io_norm * 0.30 - ram_tight * 0.20) * storm_trim
                        : std::clamp(media_factor + 0.20 * (1.0 - io_norm), 0.75, 1.0) * storm_trim;
                    // Strict Linux VM invariant: dirty_background_ratio <= dirty_ratio - 5
                    const int64_t upper = active_dirty_ratio_cap > 8
                        ? std::min<int64_t>(std::max<int64_t>(knob.baseline_int, 5), active_dirty_ratio_cap - 5)
                        : std::max<int64_t>(knob.baseline_int, 5);
                    dyn_val = std::clamp<int64_t>(std::llround(base * factor), 3, std::max<int64_t>(upper, 3));
                } else if (knob.leaf == "dirty_writeback_centisecs") {
                    const double storm_trim = reclaim_storm ? 0.70 : 1.0;
                    const double factor = active_latency
                        ? media_factor * (1.0 - io_norm * 0.25) * storm_trim
                        : std::clamp(1.0 + (1.0 - io_norm) * (knob.is_emmc_media ? 0.25 : 0.60), 1.0, 2.0) * storm_trim;
                    dyn_val = std::clamp<int64_t>(std::llround((base * factor) / 50.0) * 50LL, 150, 1500);
                } else if (knob.leaf == "stat_interval") {
                    if (is_efficiency && mem_psi < 2.0 && io_norm < 0.15 && !reclaim_storm) {
                        dyn_val = std::clamp<int64_t>(std::max<int64_t>(knob.baseline_int * 5, 5), 5, 10);
                    } else {
                        dyn_val = knob.baseline_int;
                    }
                }
                target = std::to_string(dyn_val);
                break;
            }
            case KnobValueKind::MigratePair: {
                const int64_t base_delta = is_burst ? knob.active_burst_value : knob.active_gaming_value;
                const int64_t delta = hints.encourage_cluster_spread ? (base_delta - 4) : base_delta;
                target = scale_migrate_values(knob.baseline_value, delta, 55, 98);
                break;
            }
            case KnobValueKind::OppFreq: {
                if (knob.is_memory_bus_opp) {
                    // Strictly OEM-relative <= 1.25x baseline OPP selected from discovered devfreq table,
                    // capped below 75% OPP index and never exceeding live sibling thermal max_freq.
                    const uint64_t rel_cap = knob.baseline_int > 0
                        ? static_cast<uint64_t>(std::llround(static_cast<double>(knob.baseline_int) * bus_scale))
                        : 0U;
                    const uint64_t opp_75_cap = select_opp_by_fraction(knob.opp_table_khz, 0.75);
                    uint64_t bus_ceiling = (rel_cap > 0U && opp_75_cap > 0U)
                        ? std::min(rel_cap, opp_75_cap)
                        : rel_cap;
                    const fs::path max_freq_path = fs::path(knob.path).parent_path() / "max_freq";
                    int64_t live_max = 0;
                    if (parse_i64_exact(read_line_trimmed(max_freq_path.string()), live_max) && live_max > 0) {
                        bus_ceiling = std::min(bus_ceiling, static_cast<uint64_t>(live_max));
                    }
                    uint64_t chosen = 0U;
                    for (uint64_t freq : knob.opp_table_khz) {
                        if (freq <= bus_ceiling && static_cast<int64_t>(freq) > knob.baseline_int) {
                            chosen = freq;
                        }
                    }
                    if (chosen > 0U) {
                        target = std::to_string(chosen);
                    } else {
                        rollback_knob(knob.path);
                        continue;
                    }
                    break;
                }
                const double frac = is_burst ? 0.60 : 0.55;
                const uint64_t opp_cap = select_opp_by_fraction(knob.opp_table_khz, frac);
                const double rel_mult = is_burst ? 1.30 : 1.20;
                const uint64_t rel_cap = knob.baseline_int > 0
                    ? static_cast<uint64_t>(std::llround(static_cast<double>(knob.baseline_int) * rel_mult))
                    : 0U;
                const uint64_t ceiling = (rel_cap > 0U && opp_cap > 0U) ? std::min(opp_cap, rel_cap) : opp_cap;
                uint64_t chosen = 0U;
                for (uint64_t freq : knob.opp_table_khz) {
                    if (freq <= ceiling && static_cast<int64_t>(freq) > knob.baseline_int) {
                        chosen = freq;
                    }
                }
                if (chosen > 0U) {
                    target = std::to_string(chosen);
                } else {
                    rollback_knob(knob.path);
                    continue;
                }
                break;
            }
        }

        if (!target.empty()) {
            if (target == knob.baseline_value && (!knob.sovereign_guard || coordinator_ == nullptr)) {
                rollback_knob(knob.path);
            } else {
                (void)write_knob(knob, target, now_ms);
            }
        }
    }

    stats_.active_managed = static_cast<uint32_t>(last_written_.size());
    uint32_t active_boost = 0U;
    uint32_t active_bus = 0U;
    for (const auto& knob : knobs_) {
        if (!last_written_.contains(knob.path)) continue;
        if (knob.family == KnobFamily::CpuBoost || knob.family == KnobFamily::GpuLatency) {
            ++active_boost;
        } else if (knob.is_memory_bus_opp) {
            ++active_bus;
        }
    }
    stats_.active_cpu_gpu_boost = active_boost;
    stats_.active_memory_bus = active_bus;
}

} // namespace coreflow::v6
