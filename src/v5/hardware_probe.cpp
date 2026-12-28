/**
 * @file hardware_probe.cpp
 * @brief CoreFlow v5 Pillar 1: Single-pass capability-based hardware & kernel topology probe.
 * @license Apache-2.0
 */
#include "coreflow/v5/hardware_probe.hpp"
#include "coreflow/mount_topology.hpp"
#include "coreflow/types.hpp"

#include <algorithm>
#include <array>
#include <cctype>
#include <cerrno>
#include <charconv>
#include <cmath>
#include <fcntl.h>
#include <filesystem>
#include <set>
#include <sstream>
#include <string_view>
#include <sys/stat.h>
#include <unistd.h>

namespace coreflow::v5 {
namespace fs = std::filesystem;

namespace {

constexpr size_t kSmallReadLimit = 4096U;

std::string trim_copy(std::string value) {
    const auto first = value.find_first_not_of(" \t\r\n");
    if (first == std::string::npos) return {};
    const auto last = value.find_last_not_of(" \t\r\n");
    return value.substr(first, last - first + 1U);
}

std::string to_lower_copy(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    return s;
}

std::string read_first_line(const fs::path& path) {
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    if (fd < 0) return {};
    struct stat st{};
    if (::fstat(fd, &st) != 0 || !S_ISREG(st.st_mode)) {
        (void)::close(fd);
        return {};
    }
    char buf[512];
    std::string out;
    while (out.size() < kSmallReadLimit) {
        const ssize_t n = ::read(fd, buf, std::min(sizeof(buf), kSmallReadLimit - out.size()));
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        out.append(buf, static_cast<size_t>(n));
        if (out.find('\n') != std::string::npos) break;
    }
    (void)::close(fd);
    const auto nl = out.find('\n');
    if (nl != std::string::npos) out.resize(nl);
    return trim_copy(std::move(out));
}

std::string read_bounded(const fs::path& path, size_t max_bytes) {
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    if (fd < 0) return {};
    struct stat st{};
    if (::fstat(fd, &st) != 0 || !S_ISREG(st.st_mode)) {
        (void)::close(fd);
        return {};
    }
    char buf[2048];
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

bool parse_u64(std::string_view text, uint64_t& out) noexcept {
    if (text.empty() || text.size() > 32U) return false;
    const auto r = std::from_chars(text.data(), text.data() + text.size(), out);
    return r.ec == std::errc{} && r.ptr == text.data() + text.size();
}

std::vector<uint64_t> parse_u64_list_sorted(std::string_view raw) {
    std::vector<uint64_t> values;
    std::istringstream ss{std::string(raw)};
    std::string tok;
    while (ss >> tok && values.size() < 256U) {
        uint64_t v = 0;
        if (parse_u64(tok, v) && v > 0U) values.push_back(v);
    }
    std::sort(values.begin(), values.end());
    values.erase(std::unique(values.begin(), values.end()), values.end());
    return values;
}

bool is_regular_readable(const fs::path& p) noexcept {
    struct stat st{};
    return ::lstat(p.c_str(), &st) == 0 && S_ISREG(st.st_mode) && ::access(p.c_str(), R_OK) == 0;
}

bool is_regular_writable(const fs::path& p) noexcept {
    struct stat st{};
    return ::lstat(p.c_str(), &st) == 0 && S_ISREG(st.st_mode) &&
           ::access(p.c_str(), R_OK | W_OK) == 0;
}

fs::path canonical_under(const fs::path& input, const fs::path& root) {
    std::error_code ec;
    const auto c = fs::canonical(input, ec);
    if (ec) return {};
    const auto cr = fs::canonical(root, ec);
    if (ec) return {};
    const auto rel = c.lexically_relative(cr);
    if (rel.empty() || rel.native().rfind("..", 0) == 0) return {};
    return c;
}

std::vector<fs::path> child_dirs(const fs::path& parent, size_t limit = 256U) {
    std::vector<fs::path> out;
    std::error_code ec;
    for (fs::directory_iterator it(parent, fs::directory_options::skip_permission_denied, ec), end;
         !ec && it != end && out.size() < limit; it.increment(ec)) {
        std::error_code iec;
        if (it->is_directory(iec) && !iec) out.push_back(it->path());
    }
    std::sort(out.begin(), out.end());
    return out;
}

std::vector<unsigned> parse_cpu_list(std::string_view raw) {
    std::vector<unsigned> cpus;
    size_t pos = 0;
    while (pos < raw.size()) {
        while (pos < raw.size() && (raw[pos] == ' ' || raw[pos] == '\t' || raw[pos] == ',')) ++pos;
        if (pos == raw.size()) break;
        const size_t end = raw.find(',', pos);
        std::string_view tok = raw.substr(pos, end == std::string_view::npos ? raw.size() - pos : end - pos);
        while (!tok.empty() && (tok.front() == ' ' || tok.front() == '\t')) tok.remove_prefix(1);
        while (!tok.empty() && (tok.back() == ' ' || tok.back() == '\t')) tok.remove_suffix(1);
        const size_t dash = tok.find('-');
        uint64_t a = 0, b = 0;
        if (dash == std::string_view::npos) {
            if (!parse_u64(tok, a)) return {};
            b = a;
        } else {
            if (!parse_u64(tok.substr(0, dash), a) || !parse_u64(tok.substr(dash + 1), b) || b < a) return {};
        }
        if (b > 511U) return {};
        for (uint64_t c = a; c <= b; ++c) cpus.push_back(static_cast<unsigned>(c));
        pos = end == std::string_view::npos ? raw.size() : end + 1;
    }
    std::sort(cpus.begin(), cpus.end());
    cpus.erase(std::unique(cpus.begin(), cpus.end()), cpus.end());
    return cpus;
}

std::optional<uint32_t> parse_refresh_from_text(std::string_view text) noexcept {
    uint32_t best = 0U;
    auto consider = [&](uint64_t hz) {
        if (hz >= 30U && hz <= 240U) {
            best = std::max(best, static_cast<uint32_t>(hz));
        }
    };

    for (size_t i = 0; i < text.size(); ++i) {
        // Format 1: "1080x2400@120"
        if (text[i] == '@') {
            size_t j = i + 1;
            while (j < text.size() && text[j] >= '0' && text[j] <= '9') ++j;
            uint64_t hz = 0;
            if (j > i + 1 && parse_u64(text.substr(i + 1, j - i - 1), hz)) {
                consider(hz);
            }
            continue;
        }
        // Format 2: Linux/Qualcomm DRM mode "1220x2712p120" or "U:1220x2712p-120"
        if ((text[i] == 'p' || text[i] == 'P') && i > 0 && text[i - 1] >= '0' && text[i - 1] <= '9') {
            size_t start = i + 1;
            if (start < text.size() && text[start] == '-') ++start;
            size_t j = start;
            while (j < text.size() && text[j] >= '0' && text[j] <= '9') ++j;
            uint64_t hz = 0;
            if (j > start && parse_u64(text.substr(start, j - start), hz)) {
                consider(hz);
            }
            continue;
        }
        // Format 3: "120Hz", "120.0Hz", "120 hz"
        if ((text[i] == 'h' || text[i] == 'H') && (i + 1 < text.size()) &&
            (text[i + 1] == 'z' || text[i + 1] == 'Z')) {
            size_t end = i;
            while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\t')) --end;
            size_t start = end;
            while (start > 0 && ((text[start - 1] >= '0' && text[start - 1] <= '9') || text[start - 1] == '.')) {
                --start;
            }
            double val = 0.0;
            if (end > start && parse_ascii_double(text.substr(start, end - start), val) &&
                val >= 30.0 && val <= 240.0) {
                consider(static_cast<uint64_t>(std::lround(val)));
            }
        }
    }
    if (best >= 30U && best <= 240U) return best;
    return std::nullopt;
}

fs::path find_governor_tunable(const fs::path& policy_dir, const std::string& governor, std::string_view leaf) {
    // Check direct governor subdir first (e.g. policy0/walt/hispeed_freq or policy0/schedutil/up_rate_limit_us)
    const fs::path gov_path = policy_dir / governor / leaf;
    if (is_regular_writable(gov_path)) return gov_path;
    for (const auto& sub : child_dirs(policy_dir, 16U)) {
        const fs::path cand = sub / leaf;
        if (is_regular_writable(cand)) return cand;
    }
    const fs::path direct = policy_dir / leaf;
    if (is_regular_writable(direct)) return direct;
    return {};
}

bool parse_umbrella_bool(std::string_view value) noexcept {
    if (value == "1" || value == "true" || value == "TRUE" || value == "True") {
        return true;
    }
    return false;
}

bool matches_umbrella_identity(std::string_view text) {
    if (text.empty()) return false;
    const std::string lower = to_lower_copy(std::string(text));
    if (lower.find("umbrella-mystivara") != std::string::npos ||
        lower.find("umbrella@mystivara") != std::string::npos) {
        return true;
    }
    const auto check_bounded_prefix = [&](std::string_view marker) {
        size_t pos = lower.find(marker);
        while (pos != std::string::npos) {
            const size_t after = pos + marker.size();
            if (after == lower.size()) return true;
            const unsigned char ch = static_cast<unsigned char>(lower[after]);
            if (!std::isalnum(ch)) return true;
            pos = lower.find(marker, pos + 1U);
        }
        return false;
    };
    return check_bounded_prefix("-umbrella") || check_bounded_prefix("(umbrella");
}

UmbrellaKernelInfo discover_umbrella_kernel(const fs::path& sys,
                                            const fs::path& proc,
                                            std::string_view osrelease) {
    UmbrellaKernelInfo info{};

    // 1. Primary authoritative probe: read-only sysfs capability contract v1
    //    (/sys/kernel/umbrella/version and /sys/kernel/umbrella/capabilities)
    const fs::path umbrella_dir = sys / "kernel/umbrella";
    uint64_t version_from_node = 0U;
    uint64_t version_from_caps = 0U;
    bool has_version_node = false;
    {
        const std::string ver_str = read_first_line(umbrella_dir / "version");
        if (!ver_str.empty() && parse_u64(ver_str, version_from_node) &&
            version_from_node > 0U && version_from_node <= 65535U) {
            has_version_node = true;
        }
    }

    const std::string caps_raw = read_bounded(umbrella_dir / "capabilities", kSmallReadLimit);
    if (!caps_raw.empty()) {
        std::istringstream ss(caps_raw);
        std::string line;
        size_t line_count = 0U;
        while (std::getline(ss, line) && line_count < 64U) {
            ++line_count;
            const std::string trimmed = trim_copy(std::move(line));
            if (trimmed.empty() || trimmed[0] == '#') continue;
            const auto eq = trimmed.find('=');
            if (eq == std::string::npos || eq == 0U) continue;
            const std::string key = to_lower_copy(trim_copy(trimmed.substr(0, eq)));
            const std::string val = trim_copy(trimmed.substr(eq + 1U));
            if (key == "schema_version") {
                uint64_t parsed = 0U;
                if (parse_u64(val, parsed) && parsed > 0U && parsed <= 65535U) {
                    version_from_caps = parsed;
                }
            } else if (key == "kernel_provider") {
                info.kernel_provider = val;
            } else if (key == "kmi_safe") {
                info.kmi_safe = parse_umbrella_bool(val);
            } else if (key == "uclamp_task") {
                info.uclamp_task = parse_umbrella_bool(val);
            } else if (key == "uclamp_task_group") {
                info.uclamp_task_group = parse_umbrella_bool(val);
            } else if (key == "schedstats") {
                info.schedstats = parse_umbrella_bool(val);
            } else if (key == "psi") {
                info.psi = parse_umbrella_bool(val);
            } else if (key == "lru_gen") {
                info.lru_gen = parse_umbrella_bool(val);
            } else if (key == "tcp_bbr") {
                info.tcp_bbr = parse_umbrella_bool(val);
            } else if (key == "ufs_hcd") {
                info.ufs_hcd = parse_umbrella_bool(val);
            } else if (key == "zram_writeback") {
                info.zram_writeback = parse_umbrella_bool(val);
            } else if (key == "bypass_charging_gki") {
                info.bypass_charging_gki = parse_umbrella_bool(val);
            } else if (key == "frame_p99_native_gki") {
                info.frame_p99_native_gki = parse_umbrella_bool(val);
            } else if (key == "memory_bus_devfreq_gki") {
                info.memory_bus_devfreq_gki = parse_umbrella_bool(val);
            }
        }
    }

    const bool provider_matches = to_lower_copy(info.kernel_provider) == "umbrella";
    const uint64_t resolved_version = has_version_node ? version_from_node : version_from_caps;
    if (resolved_version > 0U || provider_matches) {
        info.detected = true;
        info.source = "sysfs";
        info.schema_version = static_cast<uint32_t>(resolved_version);
        if (info.kernel_provider.empty()) {
            info.kernel_provider = "umbrella";
        }
        return info;
    }

    // Reset any partial/unvalidated capability state before checking fallback identity
    info = UmbrellaKernelInfo{};

    // 2. Secondary fallback: Umbrella kernel release/banner identity
    //    (e.g. 6.6.144-Umbrella-Mystivara or (Umbrella@Mystivara) in /proc/version).
    //    Capability flags remain fail-closed (false) when sysfs contract is absent.
    const std::string proc_version = read_first_line(proc / "version");
    if (matches_umbrella_identity(osrelease) || matches_umbrella_identity(proc_version)) {
        info.detected = true;
        info.source = "proc_version";
        info.schema_version = 0U;
        info.kernel_provider = "umbrella";
    }

    return info;
}

} // namespace

HardwareProbe::HardwareProbe(std::string sysfs_root, std::string procfs_root) noexcept
    : sysfs_root_(std::move(sysfs_root)), procfs_root_(std::move(procfs_root)) {}

const char* HardwareProbe::storage_type_name(StorageType type) noexcept {
    switch (type) {
        case StorageType::UFS: return "UFS";
        case StorageType::NVMe: return "NVMe";
        case StorageType::eMMC: return "eMMC";
        case StorageType::SolidState: return "SSD";
        default: return "Unknown";
    }
}

const char* HardwareProbe::cluster_role_name(ClusterRole role) noexcept {
    switch (role) {
        case ClusterRole::Little: return "little";
        case ClusterRole::Mid: return "mid";
        case ClusterRole::Big: return "big";
        default: return "unknown";
    }
}

HardwareTopology HardwareProbe::discover() const noexcept {
    HardwareTopology topo{};
    const fs::path sys(sysfs_root_);
    const fs::path proc(procfs_root_);

    // 1. Kernel version, Umbrella Kernel capability contract & SoC model
    const auto kver = read_first_line(proc / "sys/kernel/osrelease");
    if (!kver.empty()) topo.kernel_version = kver;
    topo.umbrella = discover_umbrella_kernel(sys, proc, kver);

    auto soc = read_first_line(sys / "devices/soc0/machine");
    if (soc.empty()) soc = read_first_line(sys / "devices/soc0/soc_id");
    if (soc.empty()) soc = read_first_line(proc / "device-tree/model");
    if (soc.empty()) {
        const auto cpuinfo = read_bounded(proc / "cpuinfo", 16384U);
        std::istringstream ss(cpuinfo);
        std::string line;
        while (std::getline(ss, line)) {
            if (line.rfind("Hardware", 0) == 0 || line.rfind("model name", 0) == 0) {
                const auto colon = line.find(':');
                if (colon != std::string::npos) {
                    soc = trim_copy(line.substr(colon + 1));
                    if (!soc.empty()) break;
                }
            }
        }
    }
    if (!soc.empty()) topo.soc_model = soc;

    // 2. RAM & ZRAM (untruncated /sys/block scan + dynamic /proc/swaps discovery)
    {
        const auto mem = read_memory_snapshot();
        topo.total_ram_bytes = mem.total_bytes;

        std::set<std::string> seen_zram;
        for (const auto& blk : child_dirs(sys / "block", 512U)) {
            const std::string name = blk.filename().string();
            if (name.rfind("zram", 0) != 0) continue;
            uint64_t sz = 0;
            if (parse_u64(read_first_line(blk / "disksize"), sz) && sz > 0U) {
                seen_zram.insert(name);
                topo.zram_bytes += sz;
                topo.zram_active = true;
            }
        }
        // Dynamic /proc/swaps fallback (catches zram even when /sys/block differs)
        const auto swaps = read_bounded(proc / "swaps", 8192U);
        std::istringstream sw_ss(swaps);
        std::string sw_line;
        while (std::getline(sw_ss, sw_line)) {
            if (sw_line.find("zram") == std::string::npos) continue;
            std::istringstream row(sw_line);
            std::string dev_path, sw_type;
            uint64_t size_kb = 0;
            if (row >> dev_path >> sw_type >> size_kb && size_kb > 0U) {
                const auto slash = dev_path.find_last_of('/');
                const std::string dev_name = slash != std::string::npos ? dev_path.substr(slash + 1U) : dev_path;
                if (seen_zram.insert(dev_name).second) {
                    topo.zram_bytes += size_kb * 1024ULL;
                }
                topo.zram_active = true;
            }
        }
    }

    // 3. CPU Clusters & Real EAS Silicon Capacities
    {
        const fs::path cpufreq_root = sys / "devices/system/cpu/cpufreq";
        std::set<uint64_t> cap_levels;
        std::set<uint64_t> max_freqs;
        bool all_have_cap = true;
        for (const auto& pdir : child_dirs(cpufreq_root, 32U)) {
            const auto name = pdir.filename().string();
            if (name.rfind("policy", 0) != 0) continue;
            auto opps = parse_u64_list_sorted(read_first_line(pdir / "scaling_available_frequencies"));
            if (opps.size() < 2U) continue;

            CpuClusterInfo info{};
            info.policy_path = pdir.string();
            const fs::path gov_path = pdir / "scaling_governor";
            info.governor = read_first_line(gov_path);
            if (is_regular_writable(gov_path)) {
                info.governor_path = gov_path.string();
            }
            {
                std::istringstream gov_ss(read_first_line(pdir / "scaling_available_governors"));
                std::string gov;
                while (gov_ss >> gov && info.available_governors.size() < 16U) {
                    if (std::find(info.available_governors.begin(), info.available_governors.end(), gov) ==
                        info.available_governors.end()) {
                        info.available_governors.push_back(std::move(gov));
                    }
                }
            }
            if (is_regular_readable(pdir / "scaling_cur_freq")) {
                info.cur_freq_path = (pdir / "scaling_cur_freq").string();
            } else if (is_regular_readable(pdir / "cpuinfo_cur_freq")) {
                info.cur_freq_path = (pdir / "cpuinfo_cur_freq").string();
            }
            info.opps_khz = std::move(opps);
            max_freqs.insert(info.opps_khz.back());

            auto cpus = parse_cpu_list(read_first_line(pdir / "related_cpus"));
            if (cpus.empty()) cpus = parse_cpu_list(read_first_line(pdir / "affected_cpus"));
            std::vector<uint64_t> caps;
            for (unsigned cpu : cpus) {
                uint64_t cap = 0;
                if (parse_u64(read_first_line(sys / "devices/system/cpu" /
                        ("cpu" + std::to_string(cpu)) / "cpu_capacity"), cap) &&
                    cap > 0U && cap <= 65536U) {
                    caps.push_back(cap);
                }
            }
            if (!caps.empty()) {
                std::sort(caps.begin(), caps.end());
                info.capacity = caps[caps.size() / 2U];
                cap_levels.insert(info.capacity);
            } else {
                all_have_cap = false;
            }

            if (!info.governor.empty() && info.governor != "performance" &&
                info.governor != "powersave" && info.governor != "userspace") {
                info.hispeed_freq_path = find_governor_tunable(pdir, info.governor, "hispeed_freq").string();
                info.hispeed_load_path = find_governor_tunable(pdir, info.governor, "hispeed_load").string();
                info.up_rate_limit_path = find_governor_tunable(pdir, info.governor, "up_rate_limit_us").string();
                info.down_rate_limit_path = find_governor_tunable(pdir, info.governor, "down_rate_limit_us").string();
                if (info.up_rate_limit_path.empty()) {
                    info.rate_limit_path = find_governor_tunable(pdir, info.governor, "rate_limit_us").string();
                }
                info.boost_path = find_governor_tunable(pdir, info.governor, "boost").string();
                uint64_t rate_val = 0U;
                if (!info.up_rate_limit_path.empty() && parse_u64(read_first_line(info.up_rate_limit_path), rate_val)) {
                    info.baseline_up_rate_limit_us = rate_val;
                    info.has_baseline_up_rate_limit = true;
                }
                if (!info.down_rate_limit_path.empty() && parse_u64(read_first_line(info.down_rate_limit_path), rate_val)) {
                    info.baseline_down_rate_limit_us = rate_val;
                    info.has_baseline_down_rate_limit = true;
                }
            }
            topo.cpu_clusters.push_back(std::move(info));
        }

        if (all_have_cap && cap_levels.size() >= 2U) {
            const uint64_t lo = *cap_levels.begin();
            const uint64_t hi = *cap_levels.rbegin();
            for (auto& c : topo.cpu_clusters) {
                if (c.capacity == lo) c.role = ClusterRole::Little;
                else if (c.capacity == hi) c.role = ClusterRole::Big;
                else c.role = ClusterRole::Mid;
            }
        } else if (max_freqs.size() >= 2U) {
            const uint64_t lo = *max_freqs.begin();
            const uint64_t hi = *max_freqs.rbegin();
            for (auto& c : topo.cpu_clusters) {
                if (c.capacity == 0U && hi > 0U) {
                    c.capacity = std::clamp<uint64_t>((c.opps_khz.back() * 1024ULL) / hi, 128ULL, 1024ULL);
                }
                if (c.opps_khz.back() == lo) c.role = ClusterRole::Little;
                else if (c.opps_khz.back() == hi) c.role = ClusterRole::Big;
                else c.role = ClusterRole::Mid;
            }
        } else if (topo.cpu_clusters.size() == 1U) {
            topo.cpu_clusters[0].role = ClusterRole::Big;
            if (topo.cpu_clusters[0].capacity == 0U) topo.cpu_clusters[0].capacity = 1024U;
        }

        // Normalize discovered EAS capacities onto Linux 0..1024 scale for self-calibrating actuators.
        uint64_t max_cap = 0U;
        for (const auto& c : topo.cpu_clusters) max_cap = std::max(max_cap, c.capacity);
        if (max_cap > 0U) {
            for (const auto& c : topo.cpu_clusters) {
                const uint32_t norm = static_cast<uint32_t>(
                    std::clamp<uint64_t>((c.capacity * 1024ULL) / max_cap, 128ULL, 1024ULL));
                if (c.role == ClusterRole::Little) {
                    topo.little_capacity = topo.little_capacity == 0U ? norm : std::min(topo.little_capacity, norm);
                } else if (c.role == ClusterRole::Mid) {
                    topo.mid_capacity = std::max(topo.mid_capacity, norm);
                } else if (c.role == ClusterRole::Big) {
                    topo.big_capacity = std::max(topo.big_capacity, norm);
                }
            }
            if (topo.little_capacity == 0U) topo.little_capacity = std::min<uint32_t>(topo.big_capacity / 2U, 448U);
            if (topo.mid_capacity == 0U) topo.mid_capacity = (topo.little_capacity + topo.big_capacity) / 2U;
        }
    }

    // 4. GPU Discovery (KGSL first, then generic devfreq Mali/Adreno/GPU)
    {
        for (const auto& entry : child_dirs(sys / "class/kgsl", 8U)) {
            const auto resolved = canonical_under(entry, sys);
            if (resolved.empty()) continue;
            const auto freqs = parse_u64_list_sorted(read_first_line(resolved / "gpu_available_frequencies"));
            uint64_t levels = 0;
            if (freqs.size() < 2U || !parse_u64(read_first_line(resolved / "num_pwrlevels"), levels) || levels < 2U) {
                continue;
            }
            topo.gpu.available = true;
            topo.gpu.is_kgsl = true;
            topo.gpu.device_path = resolved.string();
            const auto model = read_first_line(resolved / "gpu_model");
            topo.gpu.model = model.empty() ? entry.filename().string() : model;
            topo.gpu.kgsl_num_pwrlevels = levels;
            if (is_regular_writable(resolved / "max_pwrlevel") &&
                is_regular_writable(resolved / "min_pwrlevel")) {
                topo.gpu.kgsl_max_pwrlevel_path = (resolved / "max_pwrlevel").string();
                topo.gpu.kgsl_min_pwrlevel_path = (resolved / "min_pwrlevel").string();
            }
            if (is_regular_writable(resolved / "idle_timer")) {
                topo.gpu.idle_timer_path = (resolved / "idle_timer").string();
            }
            if (is_regular_readable(resolved / "gpu_busy_percentage")) {
                topo.gpu.busy_path = (resolved / "gpu_busy_percentage").string();
            } else if (is_regular_readable(resolved / "gpubusy")) {
                topo.gpu.busy_path = (resolved / "gpubusy").string();
            }
            break;
        }
        if (!topo.gpu.available) {
            for (const auto& entry : child_dirs(sys / "class/devfreq", 32U)) {
                const auto resolved = canonical_under(entry, sys);
                if (resolved.empty()) continue;
                std::string label = read_first_line(resolved / "name");
                if (label.empty()) label = entry.filename().string();
                const std::string folded = to_lower_copy(label + " " + resolved.string());
                if (folded.find("gpu") == std::string::npos &&
                    folded.find("mali") == std::string::npos &&
                    folded.find("adreno") == std::string::npos &&
                    folded.find("kgsl") == std::string::npos &&
                    folded.find("xclipse") == std::string::npos &&
                    folded.find("pvr") == std::string::npos &&
                    folded.find("rgx") == std::string::npos &&
                    folded.find("panfrost") == std::string::npos &&
                    folded.find("panthor") == std::string::npos &&
                    folded.find("gpufreq") == std::string::npos) {
                    continue;
                }
                const auto opps = parse_u64_list_sorted(read_first_line(resolved / "available_frequencies"));
                if (opps.size() < 2U) continue;
                topo.gpu.available = true;
                topo.gpu.is_kgsl = false;
                topo.gpu.device_path = resolved.string();
                topo.gpu.model = label;
                topo.gpu.devfreq_opps_hz = opps;
                if (is_regular_writable(resolved / "max_freq")) {
                    topo.gpu.devfreq_max_freq_path = (resolved / "max_freq").string();
                }
                if (is_regular_writable(resolved / "min_freq")) {
                    topo.gpu.devfreq_min_freq_path = (resolved / "min_freq").string();
                }
                if (is_regular_writable(resolved / "idle_timer")) {
                    topo.gpu.idle_timer_path = (resolved / "idle_timer").string();
                }
                if (is_regular_readable(resolved / "load")) {
                    topo.gpu.busy_path = (resolved / "load").string();
                } else if (is_regular_readable(resolved / "gpu_busy_percentage")) {
                    topo.gpu.busy_path = (resolved / "gpu_busy_percentage").string();
                } else if (is_regular_readable(resolved / "utilization")) {
                    topo.gpu.busy_path = (resolved / "utilization").string();
                }
                break;
            }
        }
        // MediaTek Dimensity/Helio GED / gpufreqv2 telemetry discovery:
        // runs both when devfreq is absent AND when Mali devfreq (e.g. 13040000.mali) exposes OPPs
        // without a devfreq-local load/utilization file.
        if (!topo.gpu.available || (!topo.gpu.is_kgsl && topo.gpu.busy_path.empty())) {
            const std::array<fs::path, 4> mtk_busy_candidates{
                sys / "kernel/ged/hal/gpu_utilization",
                sys / "module/ged/parameters/gpu_loading",
                proc / "mali/utilization",
                sys / "kernel/gpu/gpu_busy",
            };
            for (const auto& cand : mtk_busy_candidates) {
                if (!is_regular_readable(cand)) continue;
                const bool had_devfreq = topo.gpu.available;
                topo.gpu.available = true;
                topo.gpu.is_kgsl = false;
                topo.gpu.is_mtk_ged = true;
                topo.gpu.busy_path = cand.string();
                if (!had_devfreq) {
                    topo.gpu.device_path = cand.parent_path().string();
                    const auto model_txt = read_first_line(sys / "kernel/gpu/gpu_model");
                    topo.gpu.model = model_txt.empty() ? "MediaTek Mali/Immortalis (GED)" : model_txt;
                }
                if (topo.gpu.devfreq_opps_hz.size() < 2U && is_regular_writable(sys / "kernel/gpu/gpu_max_clock")) {
                    const auto opps = parse_u64_list_sorted(read_first_line(sys / "kernel/gpu/gpu_freq_table"));
                    if (opps.size() >= 2U) {
                        topo.gpu.devfreq_opps_hz = opps;
                        topo.gpu.devfreq_max_freq_path = (sys / "kernel/gpu/gpu_max_clock").string();
                        if (is_regular_writable(sys / "kernel/gpu/gpu_min_clock")) {
                            topo.gpu.devfreq_min_freq_path = (sys / "kernel/gpu/gpu_min_clock").string();
                        }
                    }
                }
                break;
            }
        }
    }

    // 4b. Safe Multi-SoC Devfreq Memory Bus Discovery
    //     Qualcomm (ddr/llcc/gpubw/memlat/bwmon/bus_dcvs), Samsung Exynos & Google Tensor (mif/devfreq_int/dsu/bci),
    //     MediaTek Dimensity/Helio (dvfsrc/emi), and generic Linux DRAM/L3 devfreq.
    {
        std::set<std::string> seen_bus_min_freq;
        for (const auto& entry : child_dirs(sys / "class/devfreq", 48U)) {
            if (topo.memory_bus_nodes.size() >= 8U) break;
            const auto resolved = canonical_under(entry, sys);
            if (resolved.empty()) continue;
            if (topo.gpu.available && !topo.gpu.device_path.empty() &&
                resolved.string() == topo.gpu.device_path) {
                continue;
            }
            const std::string dev_name = entry.filename().string();
            const std::string folded = to_lower_copy(dev_name + " " + resolved.string());
            const bool is_mem_bus =
                folded.find("ddr") != std::string::npos ||
                folded.find("llcc") != std::string::npos ||
                folded.find("gpubw") != std::string::npos ||
                folded.find("memlat") != std::string::npos ||
                folded.find("dram") != std::string::npos ||
                folded.find("l3-cpu") != std::string::npos ||
                folded.find("bwmon") != std::string::npos ||
                folded.find("bus_dcvs") != std::string::npos ||
                folded.find("bus-dcvs") != std::string::npos ||
                folded.find("devfreq_mif") != std::string::npos ||
                folded.find("-mif") != std::string::npos ||
                folded.find("_mif") != std::string::npos ||
                folded.find("devfreq_int") != std::string::npos ||
                folded.find("bus_int") != std::string::npos ||
                folded.find("devfreq_dsu") != std::string::npos ||
                folded.find("-dsu") != std::string::npos ||
                folded.find("_dsu") != std::string::npos ||
                folded.find("devfreq_bci") != std::string::npos ||
                folded.find("dvfsrc") != std::string::npos ||
                folded.find("-emi") != std::string::npos ||
                folded.find("_emi") != std::string::npos;
            if (!is_mem_bus) continue;
            // Exclude thermal/voltage/clock/debug devfreq nodes defensively
            if (folded.find("thermal") != std::string::npos ||
                folded.find("volt") != std::string::npos ||
                folded.find("debug") != std::string::npos) {
                continue;
            }
            const fs::path min_freq = resolved / "min_freq";
            if (!is_regular_writable(min_freq)) continue;
            const auto opps = parse_u64_list_sorted(read_first_line(resolved / "available_frequencies"));
            if (opps.size() < 2U) continue;
            if (!seen_bus_min_freq.insert(min_freq.string()).second) continue;
            MemoryBusNodeInfo bus{};
            bus.name = dev_name;
            bus.device_path = resolved.string();
            bus.min_freq_path = min_freq.string();
            bus.opps_hz = opps;
            topo.memory_bus_nodes.push_back(std::move(bus));
        }

        // Qualcomm SM6475 / GKI 6.6 bus_dcvs driver (/sys/devices/system/cpu/bus_dcvs/{DDR,LLCC,L3})
        const fs::path bus_dcvs_root = sys / "devices/system/cpu/bus_dcvs";
        for (const auto& domain_entry : child_dirs(bus_dcvs_root, 16U)) {
            if (topo.memory_bus_nodes.size() >= 8U) break;
            const std::string domain_name = domain_entry.filename().string();
            const std::string domain_lower = to_lower_copy(domain_name);
            if (domain_lower != "ddr" && domain_lower != "llcc" && domain_lower != "l3") continue;

            const auto resolved_domain = canonical_under(domain_entry, sys);
            if (resolved_domain.empty()) continue;

            const auto domain_opps =
                parse_u64_list_sorted(read_first_line(resolved_domain / "available_frequencies"));

            auto try_add_dcvs_node = [&](const fs::path& node_dir, const std::string& label) -> bool {
                const fs::path min_freq = node_dir / "min_freq";
                if (!is_regular_writable(min_freq)) return false;
                uint64_t cur_val = 0U;
                if (!parse_u64(read_first_line(min_freq), cur_val) || cur_val == 0U) return false;
                auto opps = parse_u64_list_sorted(read_first_line(node_dir / "available_frequencies"));
                if (opps.size() < 2U) opps = domain_opps;
                if (opps.size() < 2U) return false;
                if (!seen_bus_min_freq.insert(min_freq.string()).second) return false;
                MemoryBusNodeInfo bus{};
                bus.name = label;
                bus.device_path = node_dir.string();
                bus.min_freq_path = min_freq.string();
                bus.opps_hz = std::move(opps);
                topo.memory_bus_nodes.push_back(std::move(bus));
                return true;
            };

            // Prefer direct domain min_freq if exposed; otherwise pick the first active voter
            if (try_add_dcvs_node(resolved_domain, "bus_dcvs/" + domain_name)) continue;

            for (const auto& voter_entry : child_dirs(resolved_domain, 16U)) {
                const auto resolved_voter = canonical_under(voter_entry, sys);
                if (resolved_voter.empty()) continue;
                const std::string voter_name = voter_entry.filename().string();
                const std::string voter_lower = to_lower_copy(voter_name);
                if (voter_lower.find("thermal") != std::string::npos ||
                    voter_lower.find("volt") != std::string::npos ||
                    voter_lower.find("debug") != std::string::npos) {
                    continue;
                }
                if (try_add_dcvs_node(resolved_voter, "bus_dcvs/" + domain_name + "/" + voter_name)) {
                    break;
                }
            }
        }
    }

    // 5. Dynamic Physical + Active Mapper Storage Discovery (UFS / NVMe / eMMC + mounted /data,/system dm-*)
    {
        // Discover block major:minor IDs backing active Android partitions dynamically from mountinfo.
        std::set<std::string> active_mount_maj_min;
        const auto mountinfo = read_bounded(proc / "self/mountinfo", 65536U);
        std::istringstream mss(mountinfo);
        std::string mline;
        while (std::getline(mss, mline)) {
            std::istringstream row(mline);
            std::string id, parent, maj_min, root, mpoint;
            if (!(row >> id >> parent >> maj_min >> root >> mpoint)) continue;
            if (mpoint == "/data" || mpoint == "/system" || mpoint == "/" ||
                mpoint == "/vendor" || mpoint == "/product" || mpoint == "/system_ext") {
                active_mount_maj_min.insert(maj_min);
            }
        }

        std::set<std::string> seen_queue_paths;
        for (const auto& entry : child_dirs(sys / "class/block", 512U)) {
            const auto resolved = canonical_under(entry, sys);
            if (resolved.empty()) continue;
            const std::string res_str = resolved.string();
            const auto name = entry.filename().string();
            if (name.rfind("loop", 0) == 0 || name.rfind("zram", 0) == 0 || name.rfind("ram", 0) == 0) {
                continue;
            }
            const bool is_dm = (name.rfind("dm-", 0) == 0);
            if (is_dm) {
                // Only manage dm-* queues that actively back /data or OS partitions discovered via mountinfo.
                const std::string dev_id = read_first_line(resolved / "dev");
                if (dev_id.empty() || !active_mount_maj_min.contains(dev_id)) continue;
            } else if (res_str.find("/devices/virtual/") != std::string::npos) {
                continue;
            }

            const fs::path qdir = resolved / "queue";
            if (read_first_line(qdir / "rotational") != "0") continue;
            const fs::path ra_path = qdir / "read_ahead_kb";
            if (!is_regular_writable(ra_path)) continue;
            if (!seen_queue_paths.insert(ra_path.string()).second) continue;

            StorageQueueInfo qi{};
            qi.device_name = name;
            qi.is_mapper = is_dm;
            const std::string folded = to_lower_copy(res_str + "/" + name);
            if (folded.find("ufshc") != std::string::npos || folded.find("ufs") != std::string::npos) {
                qi.type = StorageType::UFS;
            } else if (folded.find("nvme") != std::string::npos) {
                qi.type = StorageType::NVMe;
            } else if (folded.find("mmc") != std::string::npos) {
                qi.type = StorageType::eMMC;
            } else {
                qi.type = StorageType::SolidState;
            }
            qi.read_ahead_kb_path = ra_path.string();
            uint64_t val = 0U;
            if (parse_u64(read_first_line(ra_path), val) && val > 0U) qi.baseline_read_ahead_kb = val;
            if (parse_u64(read_first_line(qdir / "max_sectors_kb"), val) && val > 0U) qi.max_sectors_kb = val;
            if (parse_u64(read_first_line(qdir / "nr_requests"), val) && val > 0U) qi.nr_requests = val;
            if (parse_u64(read_first_line(qdir / "logical_block_size"), val) && val > 0U) qi.logical_block_size = val;
            if (is_regular_writable(qdir / "nr_requests")) {
                qi.nr_requests_path = (qdir / "nr_requests").string();
            }
            if (is_regular_writable(qdir / "add_random")) {
                qi.add_random_path = (qdir / "add_random").string();
            }
            if (is_regular_readable(qdir / "scheduler")) {
                const std::string sched_raw = read_first_line(qdir / "scheduler");
                const size_t lb = sched_raw.find('[');
                const size_t rb = (lb != std::string::npos) ? sched_raw.find(']', lb + 1U) : std::string::npos;
                if (lb != std::string::npos && rb != std::string::npos && rb > lb + 1U) {
                    qi.active_scheduler = sched_raw.substr(lb + 1U, rb - lb - 1U);
                } else {
                    qi.active_scheduler = sched_raw;
                }
                if (is_regular_writable(qdir / "scheduler")) {
                    qi.scheduler_path = (qdir / "scheduler").string();
                }
            }
            if (!is_dm && (topo.primary_storage == StorageType::Unknown ||
                (topo.primary_storage == StorageType::SolidState && qi.type != StorageType::SolidState))) {
                topo.primary_storage = qi.type;
            }
            topo.storage_queues.push_back(std::move(qi));
        }
        // Inherit discovered physical storage media type onto mounted dm-* queues.
        if (topo.primary_storage != StorageType::Unknown) {
            for (auto& qi : topo.storage_queues) {
                if (qi.is_mapper && qi.type == StorageType::SolidState) {
                    qi.type = topo.primary_storage;
                }
            }
        }
    }

    // 6. VM, ZRAM Compression & MGLRU nodes
    {
        const fs::path zram_comp = sys / "block/zram0/comp_algorithm";
        if (is_regular_readable(zram_comp)) {
            const std::string raw = read_first_line(zram_comp);
            const size_t lb = raw.find('[');
            const size_t rb = (lb != std::string::npos) ? raw.find(']', lb + 1U) : std::string::npos;
            if (lb != std::string::npos && rb != std::string::npos && rb > lb + 1U) {
                topo.vm.zram_comp_algorithm = raw.substr(lb + 1U, rb - lb - 1U);
            } else if (!raw.empty()) {
                std::istringstream ss(raw);
                ss >> topo.vm.zram_comp_algorithm;
            }
        }
        const fs::path vm_root = proc / "sys/vm";
        if (is_regular_writable(vm_root / "swappiness")) {
            topo.vm.swappiness_path = (vm_root / "swappiness").string();
            uint64_t swap_val = 0U;
            if (parse_u64(read_first_line(vm_root / "swappiness"), swap_val) &&
                swap_val >= 1U && swap_val <= 200U) {
                topo.vm.baseline_swappiness = static_cast<uint32_t>(swap_val);
            }
        }
        if (is_regular_writable(vm_root / "page-cluster")) topo.vm.page_cluster_path = (vm_root / "page-cluster").string();
        if (is_regular_writable(vm_root / "vfs_cache_pressure")) topo.vm.vfs_cache_pressure_path = (vm_root / "vfs_cache_pressure").string();
        if (is_regular_writable(vm_root / "dirty_ratio")) topo.vm.dirty_ratio_path = (vm_root / "dirty_ratio").string();
        if (is_regular_writable(vm_root / "dirty_background_ratio")) topo.vm.dirty_background_ratio_path = (vm_root / "dirty_background_ratio").string();
        if (is_regular_writable(vm_root / "dirty_writeback_centisecs")) topo.vm.dirty_writeback_cs_path = (vm_root / "dirty_writeback_centisecs").string();
        if (is_regular_writable(vm_root / "stat_interval")) topo.vm.stat_interval_path = (vm_root / "stat_interval").string();
        if (is_regular_writable(vm_root / "compaction_proactiveness")) topo.vm.compaction_proactiveness_path = (vm_root / "compaction_proactiveness").string();
        if (is_regular_writable(vm_root / "watermark_scale_factor")) {
            topo.vm.watermark_scale_factor_path = (vm_root / "watermark_scale_factor").string();
            uint64_t wm_val = 0U;
            if (parse_u64(read_first_line(vm_root / "watermark_scale_factor"), wm_val) &&
                wm_val >= 1U && wm_val <= 1000U) {
                topo.vm.baseline_watermark_scale_factor = static_cast<uint32_t>(wm_val);
            }
        }
        if (is_regular_writable(vm_root / "compact_memory")) topo.vm.compact_memory_path = (vm_root / "compact_memory").string();
        if (is_regular_writable(vm_root / "extra_free_kbytes")) topo.vm.extra_free_kbytes_path = (vm_root / "extra_free_kbytes").string();
        const fs::path mglru_en = sys / "kernel/mm/lru_gen/enabled";
        if (is_regular_writable(mglru_en) || is_regular_readable(mglru_en)) {
            topo.vm.mglru_enabled_path = mglru_en.string();
            const std::string cur = read_first_line(mglru_en);
            if (cur == "y" || cur == "Y" || cur == "1") {
                topo.vm.mglru_oem_enabled = true;
            } else if (!cur.empty()) {
                char* end = nullptr;
                errno = 0;
                const unsigned long long mask = std::strtoull(cur.c_str(), &end, 0);
                if (errno == 0 && end != cur.c_str() && *end == '\0' && mask != 0ULL) {
                    topo.vm.mglru_oem_enabled = true;
                }
            }
        }
        const fs::path mglru = sys / "kernel/mm/lru_gen/min_ttl_ms";
        if (is_regular_writable(mglru)) topo.vm.mglru_min_ttl_path = mglru.string();
    }

    // 6b. Network / TCP Congestion Control & Queue Discipline discovery
    {
        const fs::path net_ipv4 = proc / "sys/net/ipv4";
        const fs::path net_core = proc / "sys/net/core";
        const fs::path tcp_cc = net_ipv4 / "tcp_congestion_control";
        if (is_regular_readable(tcp_cc)) {
            topo.network.baseline_tcp_congestion = read_first_line(tcp_cc);
            if (is_regular_writable(tcp_cc)) {
                topo.network.tcp_congestion_path = tcp_cc.string();
            }
        }
        const fs::path tcp_avail = net_ipv4 / "tcp_available_congestion_control";
        if (is_regular_readable(tcp_avail)) {
            std::istringstream ss(read_first_line(tcp_avail));
            std::string alg;
            while (ss >> alg && topo.network.available_tcp_congestion.size() < 16U) {
                if (std::find(topo.network.available_tcp_congestion.begin(),
                              topo.network.available_tcp_congestion.end(), alg) ==
                    topo.network.available_tcp_congestion.end()) {
                    topo.network.available_tcp_congestion.push_back(alg);
                }
            }
            for (const char* pref : {"bbr3", "bbr2", "bbr"}) {
                if (std::find(topo.network.available_tcp_congestion.begin(),
                              topo.network.available_tcp_congestion.end(), pref) !=
                    topo.network.available_tcp_congestion.end()) {
                    topo.network.preferred_bbr_algo = pref;
                    break;
                }
            }
        }
        const fs::path qdisc = net_core / "default_qdisc";
        if (is_regular_readable(qdisc)) {
            topo.network.baseline_qdisc = read_first_line(qdisc);
            if (is_regular_writable(qdisc)) {
                topo.network.default_qdisc_path = qdisc.string();
            }
        }
        if (is_regular_writable(net_ipv4 / "tcp_fastopen")) {
            topo.network.tcp_fastopen_path = (net_ipv4 / "tcp_fastopen").string();
        }
        if (is_regular_writable(net_ipv4 / "tcp_ecn")) {
            topo.network.tcp_ecn_path = (net_ipv4 / "tcp_ecn").string();
        }
    }

    // 6c. CPUIdle / C-State read-only topology (deep-sleep awareness, zero C-state disabling)
    {
        const fs::path idle_root = sys / "devices/system/cpu/cpuidle";
        if (is_regular_readable(idle_root / "current_driver")) {
            topo.cpuidle.driver = read_first_line(idle_root / "current_driver");
        }
        if (is_regular_readable(idle_root / "current_governor")) {
            topo.cpuidle.governor = read_first_line(idle_root / "current_governor");
        }
        for (const auto& st_dir : child_dirs(sys / "devices/system/cpu/cpu0/cpuidle", 16U)) {
            if (st_dir.filename().string().rfind("state", 0) == 0) {
                ++topo.cpuidle.state_count;
            }
        }
    }

    // 7. Backlights, Display Power (OLED/DRM/FB) & Live Refresh Rate (DRM + Graphics + Xiaomi mi_display + SDE CRTC)
    {
        for (const auto& bl : child_dirs(sys / "class/backlight", 16U)) {
            const auto resolved = canonical_under(bl, sys);
            if (!resolved.empty() && is_regular_readable(resolved / "brightness")) {
                topo.backlight_dirs.push_back(resolved.string());
            }
        }

        auto parse_hz_from_text_blob = [](const std::string& txt) -> uint32_t {
            uint32_t best = 0U;
            std::istringstream lss(txt);
            std::string line;
            while (std::getline(lss, line)) {
                const std::string trimmed = trim_copy(line);
                if (trimmed.empty()) continue;
                uint64_t direct_hz = 0;
                if (parse_u64(trimmed, direct_hz) && direct_hz >= 30U && direct_hz <= 240U) {
                    best = std::max(best, static_cast<uint32_t>(direct_hz));
                    continue;
                }
                if (const auto parsed = parse_refresh_from_text(trimmed)) {
                    best = std::max(best, *parsed);
                    continue;
                }
                // Handle key=value or key: value formats (e.g. "panel_max_fps=120", "fps: 120.0", "dfps_max:120")
                const auto sep = trimmed.find_first_of("=:");
                if (sep != std::string::npos) {
                    const std::string key = to_lower_copy(trimmed.substr(0, sep));
                    if (key.find("fps") != std::string::npos || key.find("refresh") != std::string::npos) {
                        double kv_hz = 0.0;
                        std::string val = trim_copy(trimmed.substr(sep + 1U));
                        // Strip trailing unit tokens like "Hz" or spaces
                        const auto sp = val.find_first_of(" \t");
                        if (sp != std::string::npos) val.resize(sp);
                        if (parse_ascii_double(val, kv_hz) && kv_hz >= 30.0 && kv_hz <= 240.0) {
                            best = std::max(best, static_cast<uint32_t>(std::lround(kv_hz)));
                        }
                    }
                }
            }
            return best;
        };

        std::set<std::string> seen_hz_paths;
        auto scan_display_dir = [&](const fs::path& resolved) {
            const fs::path dpms_path = resolved / "dpms";
            if (is_regular_readable(dpms_path)) {
                const std::string conn_status = to_lower_copy(read_first_line(resolved / "status"));
                if (conn_status.empty() || conn_status == "connected") {
                    topo.drm_dpms_paths.push_back(dpms_path.string());
                }
            }
            const fs::path blank_path = resolved / "blank";
            if (is_regular_readable(blank_path)) {
                topo.fb_blank_paths.push_back(blank_path.string());
            }
            for (const char* leaf : {"dynamic_fps", "refresh_rate", "fps", "cur_fps", "max_fps",
                                     "frame_rate", "panel_max_fps", "mode", "current_mode", "modes",
                                     "available_modes", "msm_fb_panel_info", "panel_info", "measured_fps"}) {
                const fs::path leaf_path = resolved / leaf;
                const bool is_live_panel_leaf =
                    std::string_view(leaf) == "dynamic_fps" ||
                    std::string_view(leaf) == "refresh_rate" ||
                    std::string_view(leaf) == "fps" ||
                    std::string_view(leaf) == "cur_fps" ||
                    std::string_view(leaf) == "mode" ||
                    std::string_view(leaf) == "current_mode";
                if (is_live_panel_leaf && is_regular_readable(leaf_path) &&
                    seen_hz_paths.insert(leaf_path.string()).second) {
                    topo.refresh_rate_paths.push_back(leaf_path.string());
                }
                const auto txt = read_bounded(leaf_path, 2048U);
                if (txt.empty()) continue;
                const uint32_t hz = parse_hz_from_text_blob(txt);
                if (hz >= 30U && hz <= 240U) {
                    if (hz > topo.refresh_hz || topo.refresh_rate_paths.empty()) {
                        topo.refresh_hz = std::max(topo.refresh_hz, hz);
                    }
                }
            }
        };

        for (const auto& root : std::array<fs::path, 4>{
                 sys / "class/mi_display", sys / "class/drm", sys / "class/graphics", sys / "class/panel"}) {
            for (const auto& dev : child_dirs(root, 32U)) {
                const auto resolved = canonical_under(dev, sys);
                if (resolved.empty()) continue;
                scan_display_dir(resolved);
                // Also inspect Qualcomm SDE CRTC subdirs (e.g. /sys/class/drm/card0/sde-crtc-0/measured_fps)
                for (const auto& sub : child_dirs(resolved, 16U)) {
                    const std::string sub_name = to_lower_copy(sub.filename().string());
                    if (sub_name.find("crtc") != std::string::npos ||
                        sub_name.find("dsi") != std::string::npos ||
                        sub_name.find("disp") != std::string::npos) {
                        const auto sub_res = canonical_under(sub, sys);
                        if (!sub_res.empty()) scan_display_dir(sub_res);
                    }
                }
            }
        }

        // One-shot scan of /proc/interrupts to cache the display DSI/DRM/MDP VBlank IRQ token
        // so FramePacingSensor never rescans IRQ metadata on custom kernels lacking vendor FPS sysfs.
        const std::string irq_raw = read_bounded(proc / "interrupts", 131072U);
        if (!irq_raw.empty()) {
            std::istringstream irq_ss(irq_raw);
            std::string line;
            uint64_t best_score = 0U;
            std::string best_token;
            while (std::getline(irq_ss, line)) {
                const std::string low = to_lower_copy(line);
                uint64_t weight = 0U;
                if (low.find("vblank") != std::string::npos || low.find("te_irq") != std::string::npos) {
                    weight = 4U;
                } else if (low.find("mdss") != std::string::npos || low.find("sde") != std::string::npos ||
                           low.find("dpu") != std::string::npos || low.find("exynos-drm") != std::string::npos ||
                           low.find("decon") != std::string::npos || low.find("mtk_disp") != std::string::npos) {
                    weight = 3U;
                } else if (low.find("dsi") != std::string::npos || low.find("disp") != std::string::npos ||
                           low.find("ovl") != std::string::npos) {
                    weight = 2U;
                }
                if (weight == 0U) continue;
                std::istringstream ls(line);
                std::string tok;
                if (!(ls >> tok) || tok.empty() || tok.back() != ':') continue;
                uint64_t total_irqs = 0U;
                std::string col;
                while (ls >> col) {
                    uint64_t n = 0U;
                    if (!parse_u64(col, n)) break;
                    total_irqs += n;
                }
                const uint64_t score = weight * 1'000'000'000ULL + std::min<uint64_t>(total_irqs, 999'999'999ULL);
                if (score > best_score) {
                    best_score = score;
                    best_token = tok;
                }
            }
            topo.vblank_irq_token = std::move(best_token);
        }
    }

    // 8. Cgroup v2 topology (dynamic via MountTopologyResolver, never hardcoded vendor paths)
    {
        MountTopologyResolver resolver(procfs_root_);
        const auto cg_mounts = resolver.discover_cgroup_mounts();
        // Prefer canonical AOSP `top-app/cgroup.procs` first (preferring a mount that also exposes
        // `cpu.uclamp.max` so cpuctl/cgroup2 top-app wins consistently). The generic resolver's
        // "most app processes" heuristic frequently lands on `background` on real Android devices.
        fs::path fallback_top_app_dir;
        for (const auto& m : cg_mounts) {
            const fs::path dir = fs::path(m.mount_point) / "top-app";
            if (!is_regular_readable(dir / "cgroup.procs")) continue;
            if (is_regular_readable(dir / "cpu.uclamp.max") || is_regular_writable(dir / "cpu.uclamp.max")) {
                topo.cgroups.top_app_dir = dir.string();
                topo.cgroups.top_app_procs_path = (dir / "cgroup.procs").string();
                break;
            }
            if (fallback_top_app_dir.empty()) fallback_top_app_dir = dir;
        }
        if (topo.cgroups.top_app_procs_path.empty() && !fallback_top_app_dir.empty()) {
            topo.cgroups.top_app_dir = fallback_top_app_dir.string();
            topo.cgroups.top_app_procs_path = (fallback_top_app_dir / "cgroup.procs").string();
        }
        if (topo.cgroups.top_app_procs_path.empty()) {
            if (const auto fg = resolver.resolve_foreground_uclamp_group()) {
                const std::string leaf_name = fs::path(fg->absolute_path).filename().string();
                const fs::path procs = fs::path(fg->absolute_path) / "cgroup.procs";
                if (leaf_name != "background" && leaf_name != "system-background" &&
                    is_regular_readable(procs)) {
                    topo.cgroups.top_app_dir = fg->absolute_path;
                    topo.cgroups.top_app_procs_path = procs.string();
                }
            }
        }
        if (topo.cgroups.top_app_procs_path.empty()) {
            for (const auto& m : cg_mounts) {
                const fs::path dir = fs::path(m.mount_point) / "foreground";
                if (is_regular_readable(dir / "cgroup.procs")) {
                    topo.cgroups.top_app_dir = dir.string();
                    topo.cgroups.top_app_procs_path = (dir / "cgroup.procs").string();
                    break;
                }
            }
        }
        bool uclamp_format_detected = false;
        const auto detect_uclamp_format = [&](const fs::path& uclamp_leaf) {
            if (uclamp_format_detected) return;
            const auto cur = read_first_line(uclamp_leaf);
            if (!cur.empty()) {
                // Android kernels commonly encode cpu.uclamp.max as "max" or percentage "0.00..100.00"
                topo.cgroups.uclamp_uses_percent =
                    cur == "max" || cur.find('.') != std::string::npos || cur == "100";
                uclamp_format_detected = true;
            }
        };
        // A power cap must only ever target the AOSP-canonical `top-app` group, otherwise we would
        // throttle cached apps while believing we paced the foreground (and fight other owners).
        if (!topo.cgroups.top_app_dir.empty() &&
            fs::path(topo.cgroups.top_app_dir).filename() == "top-app") {
            const fs::path ta_max = fs::path(topo.cgroups.top_app_dir) / "cpu.uclamp.max";
            if (is_regular_writable(ta_max)) {
                topo.cgroups.top_app_uclamp_max_path = ta_max.string();
                detect_uclamp_format(ta_max);
            }
        }
        for (const auto& m : cg_mounts) {
            const fs::path root(m.mount_point);
            if (topo.cgroups.top_app_uclamp_max_path.empty()) {
                const fs::path ta_max = root / "top-app" / "cpu.uclamp.max";
                if (is_regular_writable(ta_max)) {
                    topo.cgroups.top_app_uclamp_max_path = ta_max.string();
                    detect_uclamp_format(ta_max);
                }
            }
            if (topo.cgroups.foreground_uclamp_max_path.empty()) {
                const fs::path fg_max = root / "foreground" / "cpu.uclamp.max";
                if (is_regular_writable(fg_max)) {
                    topo.cgroups.foreground_uclamp_max_path = fg_max.string();
                    detect_uclamp_format(fg_max);
                }
            }
            if (topo.cgroups.system_background_uclamp_max_path.empty()) {
                const fs::path sbg_max = root / "system-background" / "cpu.uclamp.max";
                if (is_regular_writable(sbg_max)) {
                    topo.cgroups.system_background_uclamp_max_path = sbg_max.string();
                    detect_uclamp_format(sbg_max);
                }
            }
            const fs::path bg = root / "background";
            if (!fs::is_directory(bg)) continue;
            if (topo.cgroups.background_dir.empty()) topo.cgroups.background_dir = bg.string();
            if (topo.cgroups.background_io_weight_path.empty() && is_regular_writable(bg / "io.weight")) {
                topo.cgroups.background_io_weight_path = (bg / "io.weight").string();
            }
            if (topo.cgroups.background_uclamp_max_path.empty() && is_regular_writable(bg / "cpu.uclamp.max")) {
                topo.cgroups.background_uclamp_max_path = (bg / "cpu.uclamp.max").string();
                detect_uclamp_format(bg / "cpu.uclamp.max");
            }
        }
    }

    // Single-owner guarantee: the four EAS cap targets must be distinct nodes.
    {
        auto& cg = topo.cgroups;
        const auto clash = [](const std::string& a, const std::string& b) {
            return !a.empty() && a == b;
        };
        if (clash(cg.top_app_uclamp_max_path, cg.foreground_uclamp_max_path) ||
            clash(cg.top_app_uclamp_max_path, cg.system_background_uclamp_max_path) ||
            clash(cg.top_app_uclamp_max_path, cg.background_uclamp_max_path)) {
            cg.top_app_uclamp_max_path.clear();
        }
    }

    return topo;
}

bool HardwareProbe::is_screen_off(const HardwareTopology& topo) const noexcept {
    // 1. Check DRM DPMS connectors first when present (most authoritative on OLED / AOD panels).
    bool have_dpms = false;
    bool all_dpms_off = true;
    for (const auto& dpms_path : topo.drm_dpms_paths) {
        const std::string state = to_lower_copy(read_first_line(dpms_path));
        if (state.empty()) continue;
        have_dpms = true;
        if (state == "on") {
            all_dpms_off = false;
        }
    }
    if (have_dpms && all_dpms_off) return true;

    // 2. Check backlight brightness and bl_power (bl_power != 0 indicates FB_BLANK_POWERDOWN / AOD suspend).
    bool have_bl = false;
    bool all_bl_off = true;
    for (const auto& dir : topo.backlight_dirs) {
        uint64_t cur = 0, max_b = 0, bl_power = 0;
        if (parse_u64(read_first_line(fs::path(dir) / "bl_power"), bl_power) && bl_power != 0U) {
            have_bl = true;
            continue; // Powered down regardless of residual brightness
        }
        if (!parse_u64(read_first_line(fs::path(dir) / "brightness"), cur)) continue;
        if (parse_u64(read_first_line(fs::path(dir) / "max_brightness"), max_b) && max_b == 0U) continue;
        have_bl = true;
        if (cur != 0U) {
            all_bl_off = false;
        }
    }
    if (have_bl) return all_bl_off;

    // 3. Fallback to framebuffer blank state (/sys/class/graphics/fb*/blank != 0).
    bool have_fb = false;
    bool all_fb_blank = true;
    for (const auto& blank_path : topo.fb_blank_paths) {
        uint64_t blank = 0;
        if (!parse_u64(read_first_line(blank_path), blank)) continue;
        have_fb = true;
        if (blank == 0U) all_fb_blank = false;
    }
    return have_fb && all_fb_blank;
}

std::optional<uint32_t> HardwareProbe::read_live_refresh_hz(
    const HardwareTopology& topo) const noexcept {
    uint32_t best = 0U;
    for (const auto& path : topo.refresh_rate_paths) {
        const std::string raw = read_first_line(path);
        if (raw.empty()) continue;
        uint64_t direct = 0U;
        if (parse_u64(raw, direct) && direct >= 30U && direct <= 240U) {
            best = std::max(best, static_cast<uint32_t>(direct));
            continue;
        }
        if (const auto parsed = parse_refresh_from_text(raw)) {
            best = std::max(best, *parsed);
            continue;
        }
        const auto sep = raw.find_first_of("=:");
        if (sep != std::string::npos) {
            std::string val = trim_copy(raw.substr(sep + 1U));
            const auto sp = val.find_first_of(" \t");
            if (sp != std::string::npos) val.resize(sp);
            double f = 0.0;
            if (parse_ascii_double(val, f) && f >= 30.0 && f <= 240.0) {
                best = std::max(best, static_cast<uint32_t>(std::lround(f)));
            }
        }
    }
    if (best >= 30U && best <= 240U) return best;
    return std::nullopt;
}

std::optional<double> HardwareProbe::read_gpu_busy_pct(const HardwareTopology& topo) const noexcept {
    if (!topo.gpu.available || topo.gpu.busy_path.empty()) return std::nullopt;
    const auto raw = read_first_line(topo.gpu.busy_path);
    if (raw.empty()) return std::nullopt;
    // KGSL gpubusy: "<busy_us> <total_us>" ratio
    if (topo.gpu.busy_path.size() >= 7U &&
        topo.gpu.busy_path.compare(topo.gpu.busy_path.size() - 7U, 7U, "gpubusy") == 0) {
        std::istringstream ss(raw);
        double busy = 0.0, total = 0.0;
        if ((ss >> busy >> total) && total > 0.0 && busy >= 0.0) {
            return std::clamp((busy / total) * 100.0, 0.0, 100.0);
        }
        return std::nullopt;
    }
    // KGSL: " 42 %" / "42%". Devfreq: "42@600000000" / "42". MediaTek GED: "48 0 0" or "gpu_loading: 48".
    size_t i = 0;
    while (i < raw.size() && (raw[i] < '0' || raw[i] > '9')) ++i;
    size_t j = i;
    while (j < raw.size() && ((raw[j] >= '0' && raw[j] <= '9') || raw[j] == '.')) ++j;
    if (j <= i) return std::nullopt;
    double v = 0.0;
    if (!parse_ascii_double(std::string_view(raw).substr(i, j - i), v)) return std::nullopt;
    if (v < 0.0 || v > 100.0) return std::nullopt;
    return v;
}

std::optional<double> HardwareProbe::read_psi_avg10(const std::string& resource) const noexcept {
    const fs::path path = fs::path(procfs_root_) / "pressure" / resource;
    const auto content = read_bounded(path, 512U);
    if (content.empty()) return std::nullopt;
    size_t pos = 0;
    while (pos < content.size()) {
        const size_t eol = content.find('\n', pos);
        const std::string_view line(content.data() + pos,
            eol == std::string::npos ? content.size() - pos : eol - pos);
        pos = eol == std::string::npos ? content.size() : eol + 1;
        if (line.rfind("some ", 0) != 0) continue;
        const size_t at = line.find("avg10=");
        if (at == std::string_view::npos) continue;
        const auto rest = line.substr(at + 6);
        const size_t tok_end = rest.find_first_of(" \t\r");
        double val = 0.0;
        if (parse_ascii_double(tok_end == std::string_view::npos ? rest : rest.substr(0, tok_end), val) &&
            val >= 0.0 && val <= 100.0) {
            return val;
        }
    }
    return std::nullopt;
}

MemorySnapshot HardwareProbe::read_memory_snapshot() const noexcept {
    MemorySnapshot snap{};
    const auto meminfo = read_bounded(fs::path(procfs_root_) / "meminfo", 8192U);
    if (meminfo.empty()) return snap;
    std::istringstream ss(meminfo);
    std::string line;
    int found = 0;
    while (std::getline(ss, line) && found < 4) {
        std::istringstream row(line);
        std::string key;
        uint64_t val_kb = 0;
        if (!(row >> key >> val_kb)) continue;
        if (key == "MemTotal:") {
            snap.total_bytes = val_kb * 1024ULL;
            ++found;
        } else if (key == "MemAvailable:") {
            snap.available_bytes = val_kb * 1024ULL;
            ++found;
        } else if (key == "SwapTotal:") {
            snap.swap_total_bytes = val_kb * 1024ULL;
            ++found;
        } else if (key == "SwapFree:") {
            snap.swap_free_bytes = val_kb * 1024ULL;
            ++found;
        }
    }
    snap.valid = (snap.total_bytes > 0U);
    if (snap.valid && snap.available_bytes == 0U) {
        snap.available_bytes = snap.total_bytes / 2U;
    }
    return snap;
}

std::optional<uint64_t> HardwareProbe::read_cluster_cur_freq_khz(const CpuClusterInfo& cluster) const noexcept {
    if (cluster.cur_freq_path.empty()) return std::nullopt;
    uint64_t khz = 0;
    if (parse_u64(read_first_line(cluster.cur_freq_path), khz) && khz > 0U) {
        return khz;
    }
    return std::nullopt;
}

bool HardwareProbe::refresh_cluster_governor(CpuClusterInfo& cluster) const noexcept {
    if (cluster.policy_path.empty()) return false;
    const fs::path pdir(cluster.policy_path);
    const std::string live_gov = read_first_line(pdir / "scaling_governor");
    if (live_gov.empty() || live_gov == cluster.governor) return false;

    cluster.governor = live_gov;
    cluster.hispeed_freq_path.clear();
    cluster.hispeed_load_path.clear();
    cluster.up_rate_limit_path.clear();
    cluster.down_rate_limit_path.clear();
    cluster.rate_limit_path.clear();
    cluster.boost_path.clear();
    cluster.baseline_up_rate_limit_us = 0U;
    cluster.has_baseline_up_rate_limit = false;
    cluster.baseline_down_rate_limit_us = 0U;
    cluster.has_baseline_down_rate_limit = false;

    if (live_gov != "performance" && live_gov != "powersave" && live_gov != "userspace") {
        cluster.hispeed_freq_path = find_governor_tunable(pdir, live_gov, "hispeed_freq").string();
        cluster.hispeed_load_path = find_governor_tunable(pdir, live_gov, "hispeed_load").string();
        cluster.up_rate_limit_path = find_governor_tunable(pdir, live_gov, "up_rate_limit_us").string();
        cluster.down_rate_limit_path = find_governor_tunable(pdir, live_gov, "down_rate_limit_us").string();
        if (cluster.up_rate_limit_path.empty()) {
            cluster.rate_limit_path = find_governor_tunable(pdir, live_gov, "rate_limit_us").string();
        }
        cluster.boost_path = find_governor_tunable(pdir, live_gov, "boost").string();
        uint64_t rate_val = 0U;
        if (!cluster.up_rate_limit_path.empty() &&
            parse_u64(read_first_line(cluster.up_rate_limit_path), rate_val)) {
            cluster.baseline_up_rate_limit_us = rate_val;
            cluster.has_baseline_up_rate_limit = true;
        }
        if (!cluster.down_rate_limit_path.empty() &&
            parse_u64(read_first_line(cluster.down_rate_limit_path), rate_val)) {
            cluster.baseline_down_rate_limit_us = rate_val;
            cluster.has_baseline_down_rate_limit = true;
        }
    }
    return true;
}

} // namespace coreflow::v5
