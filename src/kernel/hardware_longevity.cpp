#include "coreflow/hardware_longevity.hpp"
#include "coreflow/mutation_coordinator.hpp"
#include "coreflow/baseline_store.hpp"
#include "coreflow/mount_topology.hpp"

#include <algorithm>
#include <cctype>
#include <charconv>
#include <cmath>
#include <ctime>
#include <filesystem>
#include <system_error>
#include <sys/stat.h>
#include <fstream>
#include <unistd.h>
#include <utility>

namespace coreflow {
namespace fs = std::filesystem;
namespace {
std::string line(const std::string& path) {
    std::ifstream file(path);
    std::string value;
    std::getline(file, value);
    while (!value.empty() && (value.back() == '\r' || value.back() == ' ' || value.back() == '\t')) {
        value.pop_back();
    }
    size_t start = 0;
    while (start < value.size() && (value[start] == ' ' || value[start] == '\t')) {
        ++start;
    }
    return start > 0 ? value.substr(start) : value;
}

std::string sanitize_ascii_label(std::string_view raw, size_t max_len = 64U) {
    std::string out;
    out.reserve(std::min(raw.size(), max_len));
    for (unsigned char ch : raw) {
        if (ch >= 0x20U && ch <= 0x7EU) {
            out.push_back(static_cast<char>(ch));
            if (out.size() >= max_len) break;
        }
    }
    while (!out.empty() && out.back() == ' ') out.pop_back();
    size_t start = 0;
    while (start < out.size() && out[start] == ' ') ++start;
    return start > 0 ? out.substr(start) : out;
}

bool is_lipoly_technology(std::string_view tech) noexcept {
    if (tech.empty()) return false;
    std::string lower;
    lower.reserve(tech.size());
    for (unsigned char ch : tech) {
        lower.push_back(static_cast<char>(std::tolower(ch)));
    }
    return lower.find("poly") != std::string::npos ||
           lower.find("lipo") != std::string::npos ||
           lower.find("li-po") != std::string::npos;
}

std::string classify_bypass_node_mode(std::string_view bypass_node) {
    if (bypass_node.empty()) return "unsupported";
    const std::string leaf = fs::path(bypass_node).filename().string();
    if (leaf == "charging_enabled" || leaf == "battery_charging_enabled") {
        return "power_path";
    }
    return "charge_pause";
}

bool positive(const std::string& text, uint64_t& value) {
    const auto parsed = std::from_chars(text.data(), text.data() + text.size(), value);
    return parsed.ec == std::errc{} && parsed.ptr == text.data() + text.size() && value > 0;
}

const NodeSnapshot* find_snapshot(const std::vector<NodeSnapshot>& audit,
                                  const std::string& path) {
    const auto it = std::find_if(audit.begin(), audit.end(), [&](const NodeSnapshot& node) {
        return node.path == path;
    });
    return it == audit.end() ? nullptr : &*it;
}

fs::path canonical_under(const fs::path& input, const fs::path& root) {
    std::error_code ec;
    const auto canonical_root = fs::canonical(root, ec);
    if (ec) return {};
    const auto canonical = fs::canonical(input, ec);
    if (ec || !fs::is_directory(canonical, ec) || ec) return {};
    const auto relative = canonical.lexically_relative(canonical_root);
    if (relative.empty() || relative.native().rfind("..", 0) == 0) return {};
    return canonical;
}

bool regular_non_symlink(const fs::path& path) noexcept {
    struct stat st{};
    return ::lstat(path.c_str(), &st) == 0 && S_ISREG(st.st_mode) && !S_ISLNK(st.st_mode);
}

void read_battery_identity(const std::string& battery_dir,
                           const std::string& qcom_battery_dir,
                           std::string& out_tech,
                           std::string& out_authentic,
                           std::string& out_model) {
    out_tech = "Unknown";
    out_authentic = "unknown";
    out_model.clear();

    if (!battery_dir.empty()) {
        const auto tech_path = fs::path(battery_dir) / "technology";
        if (regular_non_symlink(tech_path)) {
            const std::string t = sanitize_ascii_label(line(tech_path.string()), 32U);
            if (!t.empty()) out_tech = t;
        }
    }

    auto read_auth_file = [&](const fs::path& p) -> bool {
        if (!regular_non_symlink(p)) return false;
        const std::string v = line(p.string());
        if (v == "1") {
            out_authentic = "authentic";
            return true;
        }
        if (v == "0") {
            out_authentic = "aftermarket";
            return true;
        }
        return false;
    };
    bool auth_found = false;
    if (!qcom_battery_dir.empty()) {
        auth_found = read_auth_file(fs::path(qcom_battery_dir) / "authentic");
    }
    if (!auth_found && !battery_dir.empty()) {
        (void)read_auth_file(fs::path(battery_dir) / "authentic");
    }

    if (!qcom_battery_dir.empty()) {
        const auto bt_path = fs::path(qcom_battery_dir) / "battery_type";
        if (regular_non_symlink(bt_path)) {
            out_model = sanitize_ascii_label(line(bt_path.string()), 48U);
        }
    }
    if (out_model.empty() && !battery_dir.empty()) {
        const auto mn_path = fs::path(battery_dir) / "model_name";
        if (regular_non_symlink(mn_path)) {
            out_model = sanitize_ascii_label(line(mn_path.string()), 48U);
        }
    }
}

struct DiscoveredBatteryPaths {
    std::string dir;
    std::string qcom_battery_dir;
    std::string temp_node;
    std::string status_node;
    std::string current_node;
    std::string voltage_node;
    std::string charge_max_node;
    std::string restrict_chg_node;
    std::string restrict_cur_node;
    std::string capacity_node;
    std::string bypass_node;
    std::string bypass_enable_val;
    std::string bypass_disable_val;
    std::string typec_mode_node;
    bool valid{false};
};

void probe_bypass_node(const fs::path& dir, DiscoveredBatteryPaths& item) {
    struct Candidate {
        const char* leaf;
        const char* enable_val;
        const char* disable_val;
    };
    constexpr Candidate kCandidates[] = {
        {"input_suspend", "1", "0"},
        {"battery_input_suspend", "1", "0"},
        {"charging_enabled", "0", "1"},
        {"battery_charging_enabled", "0", "1"},
    };
    for (const auto& cand : kCandidates) {
        const fs::path p = dir / cand.leaf;
        if (!regular_non_symlink(p)) continue;
        if (::access(p.c_str(), R_OK | W_OK) != 0) continue;
        const std::string val = line(p.string());
        if (val != "0" && val != "1") continue;
        item.bypass_node = p.string();
        item.bypass_enable_val = cand.enable_val;
        item.bypass_disable_val = cand.disable_val;
        return;
    }
}

void probe_sibling_usb_bypass_node(const fs::path& supply_root,
                                   const fs::path& sys_root,
                                   DiscoveredBatteryPaths& item) {
    if (!item.bypass_node.empty()) return;
    for (const char* supply_name : {"usb", "main", "dc"}) {
        const auto resolved = canonical_under(supply_root / supply_name, sys_root);
        if (resolved.empty()) continue;
        const fs::path p = resolved / "input_suspend";
        if (!regular_non_symlink(p)) continue;
        if (::access(p.c_str(), R_OK | W_OK) != 0) continue;
        const std::string val = line(p.string());
        if (val != "0" && val != "1") continue;
        item.bypass_node = p.string();
        item.bypass_enable_val = "1";
        item.bypass_disable_val = "0";
        return;
    }
}

void probe_qcom_battery_bypass_node(const fs::path& sys_root,
                                    DiscoveredBatteryPaths& item) {
    const auto resolved = canonical_under(sys_root / "class/qcom-battery", sys_root);
    if (resolved.empty()) return;
    item.qcom_battery_dir = resolved.string();

    if (item.bypass_node.empty()) {
        const fs::path p = resolved / "input_suspend";
        if (regular_non_symlink(p) && ::access(p.c_str(), R_OK | W_OK) == 0) {
            const std::string val = line(p.string());
            if (val == "0" || val == "1") {
                item.bypass_node = p.string();
                item.bypass_enable_val = "1";
                item.bypass_disable_val = "0";
            }
        }
    }

    if (item.typec_mode_node.empty()) {
        const fs::path tc = resolved / "typec_mode";
        if (regular_non_symlink(tc) && ::access(tc.c_str(), R_OK) == 0) {
            item.typec_mode_node = tc.string();
        }
    }

    // Qualcomm PM7250b / qti_battery_charger current cap fallback (restrict_chg + restrict_cur in uA)
    // when standard power_supply/battery/constant_charge_current_max is absent.
    if (item.charge_max_node.empty() && item.restrict_chg_node.empty()) {
        const fs::path r_chg = resolved / "restrict_chg";
        const fs::path r_cur = resolved / "restrict_cur";
        if (regular_non_symlink(r_chg) && regular_non_symlink(r_cur) &&
            ::access(r_chg.c_str(), R_OK | W_OK) == 0 &&
            ::access(r_cur.c_str(), R_OK | W_OK) == 0) {
            const std::string chg_val = line(r_chg.string());
            uint64_t cur_val = 0;
            if ((chg_val == "0" || chg_val == "1") &&
                positive(line(r_cur.string()), cur_val) &&
                cur_val >= 100000U && cur_val <= 20000000U) {
                item.restrict_chg_node = r_chg.string();
                item.restrict_cur_node = r_cur.string();
            }
        }
    }
}

DiscoveredBatteryPaths find_unambiguous_battery_supply(const fs::path& sys_root) {
    const fs::path supply_root = sys_root / "class/power_supply";
    std::error_code ec;
    std::vector<fs::path> entries;
    for (fs::directory_iterator it(supply_root, fs::directory_options::skip_permission_denied, ec), end;
         !ec && it != end && entries.size() < 64U; it.increment(ec)) {
        entries.push_back(it->path());
    }
    std::sort(entries.begin(), entries.end());

    std::vector<DiscoveredBatteryPaths> matches;
    for (const auto& entry : entries) {
        // Linux /sys/class/power_supply/* entries are typically symlinks into
        // /sys/devices/...; resolve strictly within sys_root to accept real
        // kernel layouts while rejecting escaping symlinks.
        const auto resolved = canonical_under(entry, sys_root);
        if (resolved.empty()) continue;
        const std::string resolved_str = resolved.string();
        const bool duplicate = std::any_of(matches.begin(), matches.end(),
            [&](const DiscoveredBatteryPaths& item) { return item.dir == resolved_str; });
        if (duplicate) continue;

        if (!regular_non_symlink(resolved / "type")) continue;
        if (line((resolved / "type").string()) != "Battery") continue;

        const auto temp_path = resolved / "temp";
        const auto status_path = resolved / "status";
        if (!regular_non_symlink(temp_path) || !regular_non_symlink(status_path)) continue;

        DiscoveredBatteryPaths item{};
        item.dir = resolved_str;
        item.temp_node = temp_path.string();
        item.status_node = status_path.string();
        const auto current_now_path = resolved / "current_now";
        const auto voltage_now_path = resolved / "voltage_now";
        const auto charge_max_path = resolved / "constant_charge_current_max";
        const auto capacity_path = resolved / "capacity";
        if (regular_non_symlink(current_now_path)) item.current_node = current_now_path.string();
        if (regular_non_symlink(voltage_now_path)) item.voltage_node = voltage_now_path.string();
        if (regular_non_symlink(charge_max_path)) item.charge_max_node = charge_max_path.string();
        if (regular_non_symlink(capacity_path)) item.capacity_node = capacity_path.string();
        probe_bypass_node(resolved, item);
        probe_sibling_usb_bypass_node(supply_root, sys_root, item);
        probe_qcom_battery_bypass_node(sys_root, item);
        item.valid = true;
        matches.push_back(std::move(item));
    }

    if (matches.empty()) return {};
    if (matches.size() == 1U) return matches.front();

    // Dual-cell fast-charging phones often expose both an aggregate main "battery"
    // supply and secondary fuel-gauge/sub-cell supplies (e.g. bms, sub_battery).
    // Prefer a single unambiguous supply exposing writable charge control + telemetry,
    // or a single canonical "battery" aggregate supply; otherwise fail closed.
    std::vector<const DiscoveredBatteryPaths*> full_ctrl;
    const DiscoveredBatteryPaths* canonical_main = nullptr;
    size_t canonical_main_count = 0U;
    for (const auto& item : matches) {
        if (!item.charge_max_node.empty() &&
            (!item.current_node.empty() || !item.voltage_node.empty()) &&
            ::access(item.charge_max_node.c_str(), R_OK | W_OK) == 0) {
            full_ctrl.push_back(&item);
        }
        const std::string base = fs::path(item.dir).filename().string();
        if (base == "battery" || base == "BAT0") {
            canonical_main = &item;
            ++canonical_main_count;
        }
    }
    if (full_ctrl.size() == 1U) return *full_ctrl.front();
    if (canonical_main_count == 1U && canonical_main != nullptr) return *canonical_main;
    return {};
}

bool parse_battery_temp_celsius(const std::string& raw_str, double& out_c) noexcept {
    double raw_val = 0.0;
    if (!parse_ascii_double(raw_str, raw_val) || !std::isfinite(raw_val)) return false;
    double c = raw_val;
    if (std::abs(raw_val) > 1000.0) {
        c = raw_val / 1000.0; // millidegrees Celsius (e.g. 39500 -> 39.5 C)
    } else if (raw_str.find('.') == std::string::npos) {
        c = raw_val / 10.0;   // standard Android power_supply tenths Celsius (e.g. 395 -> 39.5 C)
    }
    if (c < -10.0 || c > 85.0) return false;
    out_c = c;
    return true;
}

BatteryPowerTelemetry read_battery_telemetry(
    const std::string& battery_dir,
    const std::string& qcom_battery_dir,
    const std::string& temp_node,
    const std::string& status_node,
    const std::string& current_node,
    const std::string& voltage_node,
    const std::string& capacity_node,
    const std::string& bypass_node,
    const std::string& bypass_mode,
    bool bypass_hardware_verified,
    bool thermal_step_active,
    bool bypass_active,
    const std::string& bypass_reason,
    uint32_t charge_limit_pct,
    uint64_t charge_limit_ua,
    uint64_t oem_baseline_ua) {
    BatteryPowerTelemetry out{};
    if (temp_node.empty() || status_node.empty()) return out;

    double batt_c = 0.0;
    if (parse_battery_temp_celsius(line(temp_node), batt_c)) {
        out.temperature_celsius = batt_c;
        out.available = true;
    }

    const std::string st = line(status_node);
    if (!st.empty()) {
        out.status = st;
        out.charging = (st == "Charging" || st == "Full");
        out.available = true;
    }

    const std::string cap_path = !capacity_node.empty()
        ? capacity_node
        : (!battery_dir.empty() ? (fs::path(battery_dir) / "capacity").string() : std::string{});
    if (!cap_path.empty() && regular_non_symlink(cap_path)) {
        double raw_cap = -1.0;
        if (parse_ascii_double(line(cap_path), raw_cap) && raw_cap >= 0.0 && raw_cap <= 100.0) {
            out.battery_capacity_pct = static_cast<int>(std::lround(raw_cap));
        }
    }

    bool fuel_gauge_uses_micro_units = (oem_baseline_ua > 20000U) || (charge_limit_ua > 20000U);
    if (!fuel_gauge_uses_micro_units && !battery_dir.empty()) {
        const auto charge_max_path = fs::path(battery_dir) / "constant_charge_current_max";
        if (regular_non_symlink(charge_max_path)) {
            uint64_t raw_max = 0;
            if (positive(line(charge_max_path.string()), raw_max) && raw_max > 20000U) {
                fuel_gauge_uses_micro_units = true;
            }
        }
    }
    const std::string volt_path = !voltage_node.empty()
        ? voltage_node
        : (!battery_dir.empty() ? (fs::path(battery_dir) / "voltage_now").string() : std::string{});
    if (!volt_path.empty() && regular_non_symlink(volt_path)) {
        double raw_volt = 0.0;
        if (parse_ascii_double(line(volt_path), raw_volt) && raw_volt > 0.0) {
            // Standard power_supply voltage_now is microvolts (uV).
            if (raw_volt > 20000.0) {
                fuel_gauge_uses_micro_units = true;
                out.voltage_mv = raw_volt / 1000.0;
            } else {
                out.voltage_mv = raw_volt;
            }
        }
    }

    const std::string cur_path = !current_node.empty()
        ? current_node
        : (!battery_dir.empty() ? (fs::path(battery_dir) / "current_now").string() : std::string{});
    if (!cur_path.empty() && regular_non_symlink(cur_path)) {
        double raw_cur = 0.0;
        if (parse_ascii_double(line(cur_path), raw_cur) && std::isfinite(raw_cur)) {
            // Linux power_supply current_now is microamperes (uA). When voltage_now,
            // oem_baseline_ua, charge_limit_ua, or constant_charge_current_max confirms
            // standard micro-unit ABI, always divide by 1000 so low idle/trickle currents
            // (e.g. 15000 uA = 15 mA) are never misreported as multi-amp fast charging.
            const double abs_cur = std::abs(raw_cur);
            out.current_ma = (fuel_gauge_uses_micro_units || abs_cur > 20000.0)
                ? (raw_cur / 1000.0)
                : raw_cur;
        }
    }

    if (out.voltage_mv > 0.0 && std::abs(out.current_ma) > 0.0) {
        out.power_mw = (std::abs(out.current_ma) * out.voltage_mv) / 1000.0;
    }

    if (!battery_dir.empty()) {
        const auto full_path = fs::path(battery_dir) / "charge_full";
        const auto design_path = fs::path(battery_dir) / "charge_full_design";
        if (regular_non_symlink(full_path) && regular_non_symlink(design_path)) {
            double full_val = 0.0;
            double design_val = 0.0;
            if (parse_ascii_double(line(full_path.string()), full_val) &&
                parse_ascii_double(line(design_path.string()), design_val) &&
                full_val > 0.0 && design_val > 0.0) {
                const double ratio = full_val / design_val;
                if (ratio >= 0.10 && ratio <= 1.25) {
                    out.soh_pct = std::clamp(ratio * 100.0, 10.0, 100.0);
                }
            }
        }
        const auto cycle_path = fs::path(battery_dir) / "cycle_count";
        if (regular_non_symlink(cycle_path)) {
            double raw_cycles = -1.0;
            if (parse_ascii_double(line(cycle_path.string()), raw_cycles) &&
                raw_cycles >= 0.0 && raw_cycles <= 20000.0) {
                out.cycle_count = static_cast<int>(std::lround(raw_cycles));
            }
        }
        const auto health_path = fs::path(battery_dir) / "health";
        if (regular_non_symlink(health_path)) {
            const std::string h = line(health_path.string());
            if (!h.empty()) out.kernel_health = h;
        }
    }

    // Hardware fuel-gauge internal resistance (micro-ohms on Linux POWER_SUPPLY_PROP_RESISTANCE
    // and Qualcomm PMIC /sys/class/qcom-battery/resistance). Converted cleanly to milliohms and
    // bounded to realistic Li-ion/Li-poly cell range [15..2000 mOhm] (never reads resistance_id).
    {
        auto read_hw_rint_mohm = [&](const fs::path& p) -> double {
            if (p.empty() || !regular_non_symlink(p)) return -1.0;
            double raw = -1.0;
            if (!parse_ascii_double(line(p.string()), raw) || !std::isfinite(raw) || raw <= 0.0) {
                return -1.0;
            }
            const double mohm = (raw > 3000.0) ? (raw / 1000.0) : raw;
            return (mohm >= 15.0 && mohm <= 2000.0) ? mohm : -1.0;
        };
        double hw_r = -1.0;
        if (!qcom_battery_dir.empty()) {
            hw_r = read_hw_rint_mohm(fs::path(qcom_battery_dir) / "resistance");
        }
        if (hw_r <= 0.0 && !battery_dir.empty()) {
            hw_r = read_hw_rint_mohm(fs::path(battery_dir) / "resistance");
        }
        if (hw_r > 0.0) {
            out.internal_resistance_mohm = hw_r;
        }
    }

    read_battery_identity(
        battery_dir, qcom_battery_dir,
        out.battery_technology, out.battery_authentic, out.battery_model);

    out.fast_charging = (st == "Charging") && (std::abs(out.current_ma) >= 2200.0 || out.power_mw >= 10000.0);
    out.thermal_step_active = thermal_step_active;
    out.bypass_supported = !bypass_node.empty();
    out.bypass_active = bypass_active;
    out.bypass_reason = bypass_reason;
    out.bypass_mode = bypass_node.empty()
        ? "unsupported"
        : (bypass_mode.empty() ? classify_bypass_node_mode(bypass_node) : bypass_mode);
    out.bypass_hardware_verified = bypass_hardware_verified;
    out.bypass_node_path = bypass_node;
    out.charge_limit_pct = charge_limit_pct;
    out.charge_limit_ua = charge_limit_ua;
    out.oem_baseline_ua = oem_baseline_ua;
    return out;
}
} // namespace

HardwareLongevityManager::HardwareLongevityManager(CentralMutationCoordinator& coordinator, std::string sys_root,
                                                     std::string proc_root)
    : coordinator_(coordinator), root_(std::move(sys_root)), proc_root_(std::move(proc_root)),
      controller_name_(CentralMutationCoordinator::make_controller_identity("HardwareLongevityManager")) {
    (void)coordinator_.register_preemption_handler(
        controller_name_,
        [this](MutationDomain domain, std::string_view transaction_id, std::string_view) noexcept {
            return handle_preemption(domain, transaction_id);
        });
}

HardwareLongevityManager::~HardwareLongevityManager() {
    std::vector<PendingLeaseRelease> releases;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (bypass_active_) (void)rollback_bypass_locked(releases);
        if (battery_mutation_active_ || !battery_transaction_id_.empty()) {
            (void)rollback_battery_locked(releases);
        }
        if (!storage_transaction_id_.empty()) (void)rollback_storage_locked(releases);
    }
    flush_releases(releases);
    // unregister waits for any callback that was already dispatched.
    coordinator_.unregister_preemption_handler(controller_name_);
}

void HardwareLongevityManager::flush_releases(
    std::vector<PendingLeaseRelease>& releases) noexcept {
    for (const auto& item : releases) {
        if (!item.transaction_id.empty()) {
            coordinator_.release_lease(item.domain, controller_name_, item.transaction_id);
        }
    }
    releases.clear();
}

void HardwareLongevityManager::queue_power_release_if_idle_locked(
    std::vector<PendingLeaseRelease>& releases) {
    if (!battery_transaction_id_.empty() && !battery_mutation_active_ && !bypass_active_) {
        releases.push_back({MutationDomain::PowerLongevity, std::move(battery_transaction_id_)});
        battery_transaction_id_.clear();
    }
}

bool HardwareLongevityManager::rollback_bypass_locked(
    std::vector<PendingLeaseRelease>& releases) noexcept {
    if (bypass_node_.empty() || !bypass_active_) {
        bypass_active_ = false;
        bypass_reason_ = "off";
        queue_power_release_if_idle_locked(releases);
        return true;
    }
    auto& store = BaselineStore::instance();
    const bool ok = store.rollback(bypass_node_);
    if (ok) {
        bypass_active_ = false;
        bypass_reason_ = "off";
        queue_power_release_if_idle_locked(releases);
    }
    return ok;
}

bool HardwareLongevityManager::rollback_battery_locked(
    std::vector<PendingLeaseRelease>& releases) noexcept {
    if (!battery_mutation_active_) {
        battery_stepped_ = false;
        queue_power_release_if_idle_locked(releases);
        return true;
    }
    if (battery_node_.empty()) return false;

    auto& store = BaselineStore::instance();
    if (!restrict_chg_node_.empty()) {
        if (!store.rollback(restrict_chg_node_)) return false;
        const auto chg_audit = store.get_audit_trail();
        const auto* chg_snap = find_snapshot(chg_audit, restrict_chg_node_);
        if (!chg_snap || chg_snap->is_modified || line(restrict_chg_node_) != chg_snap->factory_value) {
            return false;
        }
    }
    if (!store.rollback(battery_node_)) return false;
    const auto audit = store.get_audit_trail();
    const auto* snapshot = find_snapshot(audit, battery_node_);
    if (!snapshot || snapshot->is_modified || line(battery_node_) != snapshot->factory_value) {
        return false;
    }

    uint64_t restored = 0;
    if (!positive(line(battery_node_), restored)) return false;
    charge_baseline_ua_ = restored;
    last_charge_ua_ = restored;
    battery_stepped_ = false;
    battery_mutation_active_ = false;
    queue_power_release_if_idle_locked(releases);
    return true;
}

bool HardwareLongevityManager::rollback_storage_locked(
    std::vector<PendingLeaseRelease>& releases) noexcept {
    if (storage_transaction_id_.empty()) {
        if (storage_mutation_paths_.empty()) storage_paced_ = false;
        return storage_mutation_paths_.empty();
    }
    auto& store = BaselineStore::instance();
    for (const auto& path : storage_mutation_paths_) {
        if (!store.rollback(path)) return false;
        const auto audit = store.get_audit_trail();
        const auto* snapshot = find_snapshot(audit, path);
        if (!snapshot || snapshot->is_modified || line(path) != snapshot->factory_value) {
            return false;
        }
    }
    storage_mutation_paths_.clear();
    storage_paced_ = false;
    next_storage_probe_ = {};
    releases.push_back({MutationDomain::BlockIo, std::move(storage_transaction_id_)});
    storage_transaction_id_.clear();
    return true;
}

bool HardwareLongevityManager::handle_preemption(
    MutationDomain domain, std::string_view transaction_id) noexcept {
    std::vector<PendingLeaseRelease> releases;
    bool ok = false;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (domain == MutationDomain::PowerLongevity) {
            if (battery_transaction_id_.empty() || battery_transaction_id_ != transaction_id) {
                return false;
            }
            const bool bypass_ok = !bypass_active_ || rollback_bypass_locked(releases);
            const bool batt_ok = !battery_mutation_active_ || rollback_battery_locked(releases);
            ok = bypass_ok && batt_ok;
            if (ok && !battery_transaction_id_.empty()) {
                releases.push_back({MutationDomain::PowerLongevity, std::move(battery_transaction_id_)});
                battery_transaction_id_.clear();
            }
        } else if (domain == MutationDomain::BlockIo) {
            if (storage_transaction_id_.empty() || storage_transaction_id_ != transaction_id) {
                return false;
            }
            ok = rollback_storage_locked(releases);
        }
    }
    flush_releases(releases);
    return ok;
}

void HardwareLongevityManager::initialize(const LongevityConfig& config) {
    std::vector<PendingLeaseRelease> releases;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        const bool rollback_ok =
            (!bypass_active_ || rollback_bypass_locked(releases)) &&
            ((!battery_mutation_active_ && battery_transaction_id_.empty()) ||
             rollback_battery_locked(releases)) &&
            (storage_transaction_id_.empty() || rollback_storage_locked(releases));
        if (rollback_ok) {
            config_ = config;
            battery_stepped_ = false;
            bypass_active_ = false;
            ceiling_latched_ = false;
            soc_floor_latched_ = false;
            active_charge_limit_pct_ = 0;
            bypass_reason_ = "off";
            storage_paced_ = false;
            battery_mutation_active_ = false;
            next_storage_probe_ = {};
            cell_shield_gentle_active_ = false;
            cell_health_state_ = CellHealthTrackerState{};
            degraded_cell_shield_ = false;
            voltage_sag_active_ = false;
            soc_cliff_detected_ = false;
            cell_health_grade_ = "healthy";
            cell_health_reason_ = "none";
            discover_battery_node();
        }
    }
    flush_releases(releases);
}

void HardwareLongevityManager::set_bypass_hardware_verified(bool verified) noexcept {
    std::lock_guard<std::mutex> lock(mutex_);
    bypass_hardware_verified_ = verified;
}

bool HardwareLongevityManager::is_bypass_hardware_verified() const noexcept {
    std::lock_guard<std::mutex> lock(mutex_);
    return bypass_hardware_verified_;
}

bool HardwareLongevityManager::is_verified_bypass_soc(std::string_view soc_model) noexcept {
    if (soc_model.empty()) return false;
    std::string upper;
    upper.reserve(soc_model.size());
    for (unsigned char ch : soc_model) {
        upper.push_back(static_cast<char>(std::toupper(ch)));
    }
    return upper.find("PARROTPRO") != std::string::npos ||
           upper.find("SM6475") != std::string::npos;
}

void HardwareLongevityManager::refresh_battery_identity_locked() noexcept {
    std::string tech;
    std::string auth;
    std::string model;
    read_battery_identity(battery_dir_, qcom_battery_dir_, tech, auth, model);
    battery_is_lipoly_ = is_lipoly_technology(tech);
    battery_is_aftermarket_ = (auth == "aftermarket");
}

void HardwareLongevityManager::discover_battery_node() {
    battery_dir_.clear();
    qcom_battery_dir_.clear();
    battery_node_.clear();
    restrict_chg_node_.clear();
    battery_temp_node_.clear();
    battery_status_node_.clear();
    battery_current_node_.clear();
    battery_voltage_node_.clear();
    battery_capacity_node_.clear();
    bypass_node_.clear();
    bypass_enable_val_.clear();
    bypass_disable_val_.clear();
    bypass_mode_ = "unsupported";
    typec_mode_node_.clear();
    battery_is_lipoly_ = false;
    battery_is_aftermarket_ = false;

    // Enumerate power-supply devices and select by the power_supply type ABI,
    // never by a vendor device-directory name. Standardized constant_charge_current_max
    // is preferred, with read-back-verified Qualcomm qcom-battery restrict_chg/restrict_cur fallback.
    const auto discovered = find_unambiguous_battery_supply(fs::path(root_));
    if (!discovered.valid) return;

    battery_dir_ = discovered.dir;
    qcom_battery_dir_ = discovered.qcom_battery_dir;
    battery_temp_node_ = discovered.temp_node;
    battery_status_node_ = discovered.status_node;
    battery_current_node_ = discovered.current_node;
    battery_voltage_node_ = discovered.voltage_node;
    battery_capacity_node_ = discovered.capacity_node;
    bypass_node_ = discovered.bypass_node;
    bypass_enable_val_ = discovered.bypass_enable_val;
    bypass_disable_val_ = discovered.bypass_disable_val;
    bypass_mode_ = classify_bypass_node_mode(bypass_node_);
    typec_mode_node_ = discovered.typec_mode_node;
    refresh_battery_identity_locked();

    if (config_.enable_battery_step_charging || config_.night_trickle_charge) {
        auto& store = BaselineStore::instance();
        if (!discovered.charge_max_node.empty()) {
            const std::string& candidate = discovered.charge_max_node;
            uint64_t current = 0;
            // Standard Linux power_supply constant_charge_current_max is in microamperes (100 mA..20 A).
            // Reject tiny non-uA enum/register values (e.g. "8" on Huaqin/MediaTek hq_chg_manager).
            if (::access(candidate.c_str(), R_OK | W_OK) == 0 &&
                positive(line(candidate), current) && current >= 100000U && current <= 20000000U &&
                store.capture(candidate)) {
                const auto audit = store.get_audit_trail();
                const auto* snapshot = find_snapshot(audit, candidate);
                if (snapshot && !snapshot->is_modified) {
                    battery_node_ = candidate;
                    charge_baseline_ua_ = current;
                    last_charge_ua_ = current;
                }
            }
        } else if (!discovered.restrict_chg_node.empty() && !discovered.restrict_cur_node.empty()) {
            uint64_t cur_val = 0;
            const std::string chg_val = line(discovered.restrict_chg_node);
            if (chg_val == "0" &&
                positive(line(discovered.restrict_cur_node), cur_val) &&
                cur_val >= 100000U && cur_val <= 20000000U &&
                store.capture(discovered.restrict_chg_node) &&
                store.capture(discovered.restrict_cur_node)) {
                const auto audit = store.get_audit_trail();
                const auto* chg_snap = find_snapshot(audit, discovered.restrict_chg_node);
                const auto* cur_snap = find_snapshot(audit, discovered.restrict_cur_node);
                if (chg_snap && !chg_snap->is_modified && cur_snap && !cur_snap->is_modified) {
                    restrict_chg_node_ = discovered.restrict_chg_node;
                    battery_node_ = discovered.restrict_cur_node;
                    charge_baseline_ua_ = cur_val;
                    last_charge_ua_ = cur_val;
                }
            }
        }
    }
}

void HardwareLongevityManager::evaluate_cell_health_step(
    BatteryPowerTelemetry& tel,
    uint64_t now_ms,
    CellHealthTrackerState& state) noexcept {
    if (!tel.available) {
        tel.internal_resistance_mohm = (state.r_int_samples >= 3U && state.r_int_ewma_mohm > 0.0)
            ? state.r_int_ewma_mohm
            : -1.0;
        tel.voltage_sag_active = false;
        tel.soc_cliff_detected = false;
        tel.degraded_cell_shield = false;
        tel.cell_health_grade = "healthy";
        tel.cell_health_reason = "none";
        return;
    }

    const bool discharging =
        (tel.status == "Discharging") ||
        (!tel.charging && tel.status != "Full" && tel.status != "Not charging");

    // 1. Online dynamic internal resistance R_int = |dV| / |dI| (mOhm) within same charge state
    if (state.prev_sample_ms > 0ULL && now_ms > state.prev_sample_ms &&
        (now_ms - state.prev_sample_ms) <= 15000ULL &&
        tel.charging == state.prev_charging &&
        tel.voltage_mv >= 2500.0 && tel.voltage_mv <= 4700.0 &&
        state.prev_voltage_mv >= 2500.0 && state.prev_voltage_mv <= 4700.0) {
        const double di = std::abs(tel.current_ma - state.prev_current_ma);
        const double dv = std::abs(tel.voltage_mv - state.prev_voltage_mv);
        if (di >= 350.0 && dv >= 5.0) {
            const double inst_mohm = std::clamp((dv / di) * 1000.0, 15.0, 2000.0);
            if (state.r_int_samples == 0U || state.r_int_ewma_mohm <= 0.0) {
                state.r_int_ewma_mohm = inst_mohm;
            } else {
                state.r_int_ewma_mohm = state.r_int_ewma_mohm * 0.75 + inst_mohm * 0.25;
            }
            if (state.r_int_samples < 100000U) ++state.r_int_samples;
        }
    }

    // 2. Real-time Under-Voltage Sag Guard (170 mV hysteresis)
    if (discharging && tel.voltage_mv > 2500.0 && tel.voltage_mv < 3550.0 &&
        tel.battery_capacity_pct >= 20) {
        state.voltage_sag_latched = true;
    } else if (tel.charging || tel.voltage_mv >= 3720.0 ||
               (tel.battery_capacity_pct >= 0 && tel.battery_capacity_pct < 15)) {
        state.voltage_sag_latched = false;
    }

    // Compute physical cell resistance & health metrics first so SOC cliff detection can
    // corroborate against obviously healthy cells (preventing fast-charge / fuel-gauge quirks
    // on new batteries from falsely latching CRITICAL Degraded-Cell Shield).
    const double hw_rint_mohm =
        (std::isfinite(tel.internal_resistance_mohm) &&
         tel.internal_resistance_mohm >= 15.0 && tel.internal_resistance_mohm <= 2000.0)
            ? tel.internal_resistance_mohm
            : -1.0;
    const bool online_rint_valid = (state.r_int_samples >= 3U && state.r_int_ewma_mohm > 0.0);
    const double eff_rint_mohm = online_rint_valid ? state.r_int_ewma_mohm : hw_rint_mohm;
    const bool r_int_valid = (eff_rint_mohm > 0.0);
    const bool bad_kernel_health =
        (tel.kernel_health == "Dead" ||
         tel.kernel_health == "Unspec failure" ||
         tel.kernel_health == "Over voltage");
    const bool physically_healthy_cell =
        !bad_kernel_health &&
        !state.voltage_sag_latched &&
        r_int_valid && eff_rint_mohm < 140.0 &&
        (tel.soh_pct <= 0.0 || tel.soh_pct >= 80.0);

    // 3. SOC Cliff (rapid unexplained drain) & Vertical Plug-In Jump detector (30m latch)
    if (tel.battery_capacity_pct >= 0) {
        if (!state.prev_charging && tel.charging) {
            // Plug-in transition: record immediate pre-plug SOC baseline
            state.plug_baseline_soc_pct = tel.battery_capacity_pct;
            state.plug_transition_ms = now_ms;
            state.anchor_soc_pct = -1;
            state.anchor_soc_ms = 0ULL;
        } else if (tel.charging && state.plug_baseline_soc_pct >= 0 &&
                   now_ms >= state.plug_transition_ms &&
                   (now_ms - state.plug_transition_ms) <= 30000ULL) {
            // True OCV collapse rebound jumps >= +15% almost instantaneously (<= 30s) even on
            // modest charging power (< 12 W). Never misclassify normal 33W–120W fast charging
            // from deep discharge or fuel-gauge recalibration on a physically healthy cell.
            const bool modest_charge_power = !tel.fast_charging && tel.power_mw < 12000.0;
            if (modest_charge_power && !physically_healthy_cell &&
                (tel.battery_capacity_pct - state.plug_baseline_soc_pct) >= 15) {
                state.soc_cliff_until_ms = std::max<uint64_t>(state.soc_cliff_until_ms, now_ms + 1800000ULL);
            }
        } else if (!tel.charging) {
            state.plug_baseline_soc_pct = -1;
            state.plug_transition_ms = 0ULL;
        }

        if (discharging) {
            if (state.prev_charging || state.anchor_soc_pct < 0 ||
                now_ms < state.anchor_soc_ms ||
                (now_ms - state.anchor_soc_ms) > 300000ULL ||
                tel.battery_capacity_pct > state.anchor_soc_pct) {
                state.anchor_soc_pct = tel.battery_capacity_pct;
                state.anchor_soc_ms = now_ms;
            } else if (state.anchor_soc_pct > 12 && tel.battery_capacity_pct > 8) {
                // Exclude natural Li-poly low-SOC knee (<= 12% -> <= 8%) where healthy cells
                // also step down quickly near empty.
                const uint64_t dt_ms = now_ms - state.anchor_soc_ms;
                const int drop_pct = state.anchor_soc_pct - tel.battery_capacity_pct;
                const bool rapid_short_cliff = physically_healthy_cell
                    ? (drop_pct >= 15 && dt_ms >= 2000ULL && dt_ms <= 60000ULL)
                    : (drop_pct >= 8 && dt_ms >= 2000ULL && dt_ms <= 60000ULL);
                const bool sustained_cliff =
                    !physically_healthy_cell &&
                    (drop_pct >= 12 && dt_ms >= 2000ULL && dt_ms <= 300000ULL &&
                     (tel.power_mw <= 0.0 || tel.power_mw < 4500.0));
                if (rapid_short_cliff || sustained_cliff) {
                    state.soc_cliff_until_ms = std::max<uint64_t>(state.soc_cliff_until_ms, now_ms + 1800000ULL);
                    state.anchor_soc_pct = tel.battery_capacity_pct;
                    state.anchor_soc_ms = now_ms;
                }
            }
        }
    }

    const bool soc_cliff = (state.soc_cliff_until_ms > 0ULL && now_ms < state.soc_cliff_until_ms);
    const bool high_rint_crit = r_int_valid && eff_rint_mohm >= 450.0;
    const bool high_rint_deg = r_int_valid && eff_rint_mohm >= 350.0;
    const bool low_soh_crit = (tel.soh_pct > 0.0 && tel.soh_pct < 65.0);
    const bool low_soh_deg = (tel.soh_pct > 0.0 && tel.soh_pct < 70.0);
    const bool aging_wear =
        (tel.soh_pct > 0.0 && tel.soh_pct < 82.0) ||
        (tel.cycle_count >= 600) ||
        (r_int_valid && eff_rint_mohm >= 250.0);

    tel.internal_resistance_mohm = r_int_valid ? eff_rint_mohm : -1.0;
    tel.voltage_sag_active = state.voltage_sag_latched;
    tel.soc_cliff_detected = soc_cliff;
    tel.degraded_cell_shield =
        tel.voltage_sag_active || tel.soc_cliff_detected ||
        high_rint_deg || low_soh_deg || bad_kernel_health;

    if (tel.voltage_sag_active) {
        tel.cell_health_grade = "critical";
        tel.cell_health_reason = "voltage_sag";
    } else if (tel.soc_cliff_detected) {
        tel.cell_health_grade = "critical";
        tel.cell_health_reason = "soc_cliff";
    } else if (bad_kernel_health) {
        tel.cell_health_grade = "critical";
        tel.cell_health_reason = "kernel_health";
    } else if (high_rint_crit) {
        tel.cell_health_grade = "critical";
        tel.cell_health_reason = "high_resistance";
    } else if (low_soh_crit) {
        tel.cell_health_grade = "critical";
        tel.cell_health_reason = "low_soh";
    } else if (high_rint_deg) {
        tel.cell_health_grade = "degraded";
        tel.cell_health_reason = "high_resistance";
    } else if (low_soh_deg) {
        tel.cell_health_grade = "degraded";
        tel.cell_health_reason = "low_soh";
    } else if (aging_wear) {
        tel.cell_health_grade = "aging";
        tel.cell_health_reason = "aging_wear";
    } else {
        tel.cell_health_grade = "healthy";
        tel.cell_health_reason = "none";
    }

    state.prev_voltage_mv = tel.voltage_mv;
    state.prev_current_ma = tel.current_ma;
    state.prev_charging = tel.charging;
    state.prev_sample_ms = now_ms;
}

double HardwareLongevityManager::step_charging_heat_rate(
    double temp_c, double dt_sec,
    double& last_change_c, double& unchanged_sec, double& rate_ewma_cpm) noexcept {
    if (!std::isfinite(temp_c) || temp_c < -10.0 || temp_c > 85.0) return rate_ewma_cpm;
    if (last_change_c < -50.0 || !std::isfinite(last_change_c)) {
        last_change_c = temp_c;
        unchanged_sec = 0.0;
        rate_ewma_cpm = 0.0;
        return 0.0;
    }
    const double step_dt = (std::isfinite(dt_sec) && dt_sec > 0.0) ? std::min(dt_sec, 600.0) : 0.0;
    const double total_sec = unchanged_sec + step_dt;
    const double delta_c = temp_c - last_change_c;

    if (std::abs(delta_c) >= 0.05) {
        // Compute rate over the true elapsed interval since the previous sensor step so a
        // coarse 1.0C integer tick after 3 minutes yields 0.33 C/min instead of a +8.0 C/min spike.
        const bool coarse_jump = (std::abs(delta_c) >= 0.85);
        const double min_window_sec = coarse_jump ? 30.0 : 5.0;
        const double eff_min = std::max(total_sec, min_window_sec) / 60.0;
        const double inst_rate = std::clamp(delta_c / eff_min, -5.0, 6.0);
        const double alpha = coarse_jump ? 0.35 : 0.30;
        rate_ewma_cpm = std::clamp(rate_ewma_cpm * (1.0 - alpha) + inst_rate * alpha, -5.0, 6.0);
        last_change_c = temp_c;
        unchanged_sec = 0.0;
    } else {
        unchanged_sec = std::min(total_sec, 3600.0);
        // Smoothly decay heat-rate toward 0 when temperature remains steady for >= 60s.
        if (unchanged_sec >= 60.0 && step_dt > 0.0) {
            const double decay = std::exp(-step_dt / 90.0);
            rate_ewma_cpm *= decay;
            if (std::abs(rate_ewma_cpm) < 0.01) rate_ewma_cpm = 0.0;
        }
    }
    return rate_ewma_cpm;
}

bool HardwareLongevityManager::monitor_battery_thermals(float soc_temp) {
    (void)soc_temp; // Charge policy uses battery temperature, never CPU junction temperature.
    std::vector<PendingLeaseRelease> releases;
    std::string tx_id;
    uint64_t target = 0;
    std::string target_node;
    bool need_step_down = false;
    bool rolled_back = false;

    {
        std::lock_guard<std::mutex> lock(mutex_);
        if ((!config_.enable_battery_step_charging && !config_.night_trickle_charge && !degraded_cell_shield_) ||
            battery_node_.empty()) return false;

        auto& store = BaselineStore::instance();
        const auto battery_audit = store.get_audit_trail();
        const auto* battery_snapshot = find_snapshot(battery_audit, battery_node_);
        const auto* restrict_snapshot = restrict_chg_node_.empty()
            ? nullptr
            : find_snapshot(battery_audit, restrict_chg_node_);
        if (!battery_snapshot ||
            (battery_snapshot->is_modified && !battery_mutation_active_) ||
            (!restrict_chg_node_.empty() &&
             (!restrict_snapshot || (restrict_snapshot->is_modified && !battery_mutation_active_)))) {
            // A journaled charging mutation not owned by this manager must never be
            // treated as its OEM baseline, even if the current value looks familiar.
            battery_node_.clear();
            restrict_chg_node_.clear();
            battery_stepped_ = false;
            return false;
        }
        uint64_t current = 0;
        if (!positive(line(battery_node_), current)) {
            if (battery_mutation_active_) (void)rollback_battery_locked(releases);
            battery_node_.clear();
            restrict_chg_node_.clear();
            battery_stepped_ = false;
            goto finish;
        }
        const bool restrict_state_changed = !restrict_chg_node_.empty() &&
            (line(restrict_chg_node_) != (battery_stepped_ ? "1" : "0"));
        if (current != last_charge_ua_ || restrict_state_changed) {
            // An OEM/thermal service changed the limit. Relinquish only after the
            // journal confirms ownership loss and the current value is preserved.
            if (battery_mutation_active_ && !rollback_battery_locked(releases)) goto finish;
            battery_node_.clear();
            restrict_chg_node_.clear();
            battery_stepped_ = false;
            goto finish;
        }

        double temperature = 0.0;
        const bool battery_valid = parse_battery_temp_celsius(line(battery_temp_node_), temperature);
        const bool charging = line(battery_status_node_) == "Charging";
        if (!battery_valid || !charging) {
            prev_charge_temp_c_ = -100.0;
            prev_charge_sample_tp_ = {};
            charge_unchanged_sec_ = 0.0;
            charging_heat_rate_cpm_ = 0.0;
            night_trickle_active_ = false;
            cell_shield_gentle_active_ = false;
            if (battery_stepped_) (void)rollback_battery_locked(releases);
            goto finish;
        }

        const auto sample_now = std::chrono::steady_clock::now();
        double dt_sec = 0.0;
        if (prev_charge_sample_tp_.time_since_epoch().count() > 0) {
            dt_sec = std::chrono::duration<double>(sample_now - prev_charge_sample_tp_).count();
        }
        prev_charge_sample_tp_ = sample_now;
        (void)step_charging_heat_rate(
            temperature, dt_sec, prev_charge_temp_c_, charge_unchanged_sec_, charging_heat_rate_cpm_);

        // Optional Smart Charging 2.0 night trickle window (23:00 - 06:00 local time)
        // with clean 1.5C hysteresis (engage >= 28.0C, release <= 26.5C) to prevent chatter.
        bool in_night_window = false;
        if (config_.night_trickle_charge) {
            const std::time_t now_tt = std::time(nullptr);
            std::tm local_tm{};
            if (localtime_r(&now_tt, &local_tm) != nullptr) {
                in_night_window = (local_tm.tm_hour >= 23 || local_tm.tm_hour < 6);
            }
        }
        const double chem_margin =
            (battery_is_aftermarket_ ? 2.0 : 0.0) +
            (battery_is_lipoly_ ? 0.5 : 0.0);
        const double base_thresh = degraded_cell_shield_
            ? std::min<double>(config_.battery_step_temp_threshold, 36.5)
            : static_cast<double>(config_.battery_step_temp_threshold);
        const double eff_step_thresh = std::max(33.0, base_thresh - chem_margin);
        const bool cell_shield_gentle = degraded_cell_shield_ &&
            (temperature >= 30.0 || charging_heat_rate_cpm_ >= 0.25);
        const bool heat_rate_taper = config_.enable_battery_step_charging &&
            (charging_heat_rate_cpm_ >= (degraded_cell_shield_ ? 0.30 : 0.45) &&
             temperature >= (eff_step_thresh - 3.5));
        const bool thermal_step_trigger = config_.enable_battery_step_charging &&
            ((temperature >= eff_step_thresh) || heat_rate_taper);
        const bool night_trickle_trigger = in_night_window &&
            (night_trickle_active_ ? (temperature > 26.5) : (temperature >= 28.0));

        if ((thermal_step_trigger || night_trickle_trigger || cell_shield_gentle) && !battery_stepped_) {
            uint32_t safe_ma = config_.stepped_charge_current_ma;
            if (battery_is_aftermarket_) {
                safe_ma = std::min<uint32_t>(safe_ma, 1500U);
            }
            if (cell_shield_gentle) {
                safe_ma = std::min<uint32_t>(safe_ma, 1200U);
            }
            if (restrict_chg_node_.empty()) {
                target = std::min<uint64_t>(
                    charge_baseline_ua_,
                    static_cast<uint64_t>(safe_ma) * uint64_t{1000});
                if (target >= current) goto finish; // Never raise an OEM charging limit.
            } else {
                // qcom-battery restrict_cur is an active cap register gated by restrict_chg=1.
                target = std::clamp<uint64_t>(
                    static_cast<uint64_t>(safe_ma) * uint64_t{1000},
                    uint64_t{300000},
                    uint64_t{3000000});
            }
            tx_id = battery_transaction_id_.empty()
                ? ("battery-charge-" + std::to_string(++transaction_generation_))
                : battery_transaction_id_;
            target_node = battery_node_;
            cell_shield_gentle_active_ = cell_shield_gentle;
            night_trickle_active_ = (!cell_shield_gentle && !thermal_step_trigger && night_trickle_trigger);
            need_step_down = true;
        } else if (battery_stepped_ &&
                   ((!cell_shield_gentle && !night_trickle_trigger &&
                     temperature <= eff_step_thresh - 3.0 &&
                     charging_heat_rate_cpm_ < 0.25) ||
                    (!config_.enable_battery_step_charging && !night_trickle_trigger && !cell_shield_gentle))) {
            night_trickle_active_ = false;
            cell_shield_gentle_active_ = false;
            rolled_back = rollback_battery_locked(releases);
        } else if (battery_stepped_) {
            cell_shield_gentle_active_ = cell_shield_gentle;
            night_trickle_active_ = (!cell_shield_gentle && !thermal_step_trigger && night_trickle_trigger);
        }
    }

finish:
    flush_releases(releases);
    if (!need_step_down) return rolled_back;

    // Acquire PowerLongevity lease strictly outside `mutex_` (T7 lock-ordering invariant).
    if (!coordinator_.acquire_lease(
            MutationDomain::PowerLongevity,
            controller_name_,
            tx_id,
            ControllerPriority::ThermalStabilization)) {
        return false;
    }

    bool applied_ok = false;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (battery_node_.empty() || battery_node_ != target_node || battery_stepped_) {
            if (battery_transaction_id_.empty()) {
                releases.push_back({MutationDomain::PowerLongevity, tx_id});
            }
        } else {
            if (battery_transaction_id_.empty()) battery_transaction_id_ = tx_id;
            auto& store = BaselineStore::instance();
            const bool cur_applied = (target == charge_baseline_ua_ && !restrict_chg_node_.empty())
                ? true
                : store.apply_mutation(battery_node_, std::to_string(target));
            uint64_t readback = 0;
            const bool cur_ok = cur_applied && positive(line(battery_node_), readback) && readback == target;
            bool chg_ok = true;
            if (cur_ok && !restrict_chg_node_.empty()) {
                chg_ok = store.apply_mutation(restrict_chg_node_, "1") && (line(restrict_chg_node_) == "1");
            }
            if (!cur_ok || !chg_ok) {
                battery_mutation_active_ = true;
                (void)rollback_battery_locked(releases);
            } else {
                last_charge_ua_ = target;
                battery_stepped_ = true;
                battery_mutation_active_ = true;
                applied_ok = true;
            }
        }
    }
    flush_releases(releases);
    return applied_ok;
}

bool HardwareLongevityManager::apply_storage_pacing() {
    std::vector<PendingLeaseRelease> releases;
    std::string proc_root_copy;
    uint32_t top_app_weight = 800U;
    std::chrono::steady_clock::time_point now{};

    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (!config_.enable_ufs_burst_pacing) return true;

        auto& store = BaselineStore::instance();
        if (!storage_transaction_id_.empty()) {
            const auto audit = store.get_audit_trail();
            for (const auto& path : storage_mutation_paths_) {
                const auto* snapshot = find_snapshot(audit, path);
                if (!snapshot || !store.owns_expected_state(path, snapshot->active_value)) {
                    (void)rollback_storage_locked(releases);
                    goto release_and_fail;
                }
            }
        }
        if (storage_paced_) return true;

        // Foreground I/O discovery walks mountinfo and up to 4096 cgroup
        // directories, then inspects process membership. Back off only when the
        // resolver cannot find an eligible foreground io.weight target.
        now = std::chrono::steady_clock::now();
        if (storage_transaction_id_.empty() && now < next_storage_probe_) return true;
        proc_root_copy = proc_root_;
        top_app_weight = config_.top_app_io_weight;
    }

    // Perform potentially expensive cgroup filesystem traversal strictly outside `mutex_` (T7).
    {
        MountTopologyResolver topology(proc_root_copy);
        const auto foreground = topology.resolve_foreground_io_group();
        if (!foreground) {
            std::lock_guard<std::mutex> lock(mutex_);
            if (storage_transaction_id_.empty()) {
                next_storage_probe_ = now + std::chrono::seconds(5);
            }
            storage_paced_ = false;
            return true; // Unsupported/ambiguous I/O ABI remains observation-only.
        }

        const std::string& path = foreground->io_weight_path;
        std::string before;
        std::string target;
        std::string tx_id;
        bool need_mutation = false;

        {
            std::lock_guard<std::mutex> lock(mutex_);
            next_storage_probe_ = {};
            before = line(path);
            if (before.rfind("default ", 0) == 0 && ::access(path.c_str(), W_OK) == 0) {
                uint64_t old_weight = 0;
                if (positive(before.substr(8), old_weight) && old_weight <= 10000U) {
                    auto& store = BaselineStore::instance();
                    if (store.capture(path)) {
                        const auto audit_before = store.get_audit_trail();
                        const auto* snapshot_before = find_snapshot(audit_before, path);
                        const bool path_already_owned = std::find(
                            storage_mutation_paths_.begin(), storage_mutation_paths_.end(), path) !=
                            storage_mutation_paths_.end();
                        if (snapshot_before && (!snapshot_before->is_modified || path_already_owned)) {
                            target = "default " + std::to_string(std::clamp(top_app_weight, 1u, 10000u));
                            if (before == target) {
                                storage_paced_ = true;
                            } else {
                                tx_id = storage_transaction_id_.empty()
                                    ? ("storage-pacing-" + std::to_string(++transaction_generation_))
                                    : storage_transaction_id_;
                                need_mutation = true;
                            }
                        }
                    }
                }
            }
            if (!need_mutation) {
                if (storage_mutation_paths_.empty() && !storage_transaction_id_.empty()) {
                    releases.push_back({MutationDomain::BlockIo, std::move(storage_transaction_id_)});
                    storage_transaction_id_.clear();
                }
            }
        }
        flush_releases(releases);
        if (!need_mutation) return true;

        // Acquire BlockIo lease strictly outside `mutex_` (T7 lock-ordering invariant).
        if (!coordinator_.acquire_lease(
                MutationDomain::BlockIo,
                controller_name_,
                tx_id,
                ControllerPriority::WorkloadOptimization)) {
            {
                std::lock_guard<std::mutex> lock(mutex_);
                if (!storage_mutation_paths_.empty()) (void)rollback_storage_locked(releases);
                storage_paced_ = false;
            }
            flush_releases(releases);
            return false;
        }

        bool ok = false;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (storage_transaction_id_.empty()) storage_transaction_id_ = tx_id;
            auto& store = BaselineStore::instance();
            const bool applied = store.apply_mutation(path, target);
            const std::string readback = line(path);
            if (readback != before &&
                std::find(storage_mutation_paths_.begin(), storage_mutation_paths_.end(), path) ==
                    storage_mutation_paths_.end()) {
                storage_mutation_paths_.push_back(path);
            }
            if (!applied || readback != target) {
                if (storage_mutation_paths_.empty()) {
                    releases.push_back({MutationDomain::BlockIo, std::move(storage_transaction_id_)});
                    storage_transaction_id_.clear();
                    storage_paced_ = false;
                } else {
                    (void)rollback_storage_locked(releases);
                }
            } else {
                storage_paced_ = true;
                ok = true;
            }
        }
        flush_releases(releases);
        return ok;
    }

release_and_fail:
    flush_releases(releases);
    return false;
}

bool HardwareLongevityManager::apply_power_control(
    bool manual_bypass, bool gaming_mode, bool bypass_on_gaming,
    uint32_t charge_limit_pct, bool auto_gaming_thermal_bypass,
    double outdoor_shift_c) {
    std::vector<PendingLeaseRelease> releases;
    std::string tx_id;
    std::string bypass_node_copy;
    std::string bypass_enable_copy;
    std::string reason = "off";
    ControllerPriority lease_priority = ControllerPriority::WorkloadOptimization;
    bool need_engage = false;
    bool immediate_result = false;

    {
        std::lock_guard<std::mutex> lock(mutex_);
        const uint32_t sanitized_limit =
            (charge_limit_pct >= 60U && charge_limit_pct <= 95U) ? charge_limit_pct : 0U;
        active_charge_limit_pct_ = sanitized_limit;

        if (bypass_node_.empty()) {
            bypass_active_ = false;
            ceiling_latched_ = false;
            gaming_thermal_bypass_latched_ = false;
            soc_floor_latched_ = false;
            bypass_reason_ = "off";
            return false;
        }

        if (!bypass_hardware_verified_) {
            ceiling_latched_ = false;
            gaming_thermal_bypass_latched_ = false;
            soc_floor_latched_ = false;
            const bool explicit_user_request =
                manual_bypass || (bypass_on_gaming && gaming_mode) || (sanitized_limit > 0U);
            const bool released = !bypass_active_ || rollback_bypass_locked(releases);
            if (!bypass_active_) {
                bypass_reason_ = explicit_user_request ? "unverified_device" : "off";
            }
            immediate_result = explicit_user_request ? false : released;
            goto finish;
        }

        int cap = -1;
        if (!battery_capacity_node_.empty() && regular_non_symlink(battery_capacity_node_)) {
            double raw_cap = -1.0;
            if (parse_ascii_double(line(battery_capacity_node_), raw_cap) &&
                raw_cap >= 0.0 && raw_cap <= 100.0) {
                cap = static_cast<int>(std::lround(raw_cap));
            }
        }

        // Read live charger connection state so automatic gaming / thermal / charge-limit bypass
        // NEVER holds input_suspend=1 while running unplugged on battery ("Discharging").
        // Note: standard power-path kernels report "Not charging" under input_suspend=1, whereas
        // Qualcomm PM7250b VBUS-cut kernels report "Discharging" + usb/online=0 while USB-C CC
        // (/sys/class/qcom-battery/typec_mode) still reports "Source attached...". When typec_mode
        // is present, use physical CC attachment to prevent 1Hz ping-pong while still releasing
        // immediately on physical cable unplug ("Nothing attached").
        const std::string batt_st = (!battery_status_node_.empty() && regular_non_symlink(battery_status_node_))
            ? line(battery_status_node_)
            : std::string{};
        const bool charger_active = (batt_st == "Charging" || batt_st == "Full");
        bool unplugged_discharging = (batt_st == "Discharging");
        if (!typec_mode_node_.empty() && regular_non_symlink(typec_mode_node_)) {
            const std::string tc = line(typec_mode_node_);
            if (tc.rfind("Nothing attached", 0) == 0) {
                unplugged_discharging = true;
            } else if (bypass_active_ && tc.rfind("Source attached", 0) == 0) {
                unplugged_discharging = false;
            }
        }

        // Charge ceiling hysteresis (3% band); automatically releases if cable is unplugged ("Discharging").
        // When Degraded-Cell Shield is active and user did not configure a custom limit, enforce a
        // protective 80% ceiling to avoid high-voltage (4.35-4.45V) gas/swelling stress on worn cells.
        const bool auto_cell_shield_limit = (sanitized_limit == 0U && degraded_cell_shield_);
        const uint32_t eff_limit = auto_cell_shield_limit ? 80U : sanitized_limit;
        if (eff_limit == 0U || cap < 0 || unplugged_discharging) {
            ceiling_latched_ = false;
        } else if (cap >= static_cast<int>(eff_limit) &&
                   (charger_active || (ceiling_latched_ && bypass_active_))) {
            ceiling_latched_ = true;
        } else if (cap <= static_cast<int>(eff_limit) - 3) {
            ceiling_latched_ = false;
        }

        // Thermal-Safety Gaming Bypass synchronized with High-Ambient Outdoor Shift [0.0..1.5 C]:
        // engages at >= (39.5 - shift) C while gaming+charging, releasing cleanly once battery cools
        // below (37.5 - shift) C, cable is unplugged, or user exits the game.
        const double shift = (std::isfinite(outdoor_shift_c) && outdoor_shift_c > 0.0)
            ? std::clamp(outdoor_shift_c, 0.0, 1.5)
            : 0.0;
        const double engage_c = 39.5 - shift;
        const double release_c = 37.5 - shift;
        if (!auto_gaming_thermal_bypass || !gaming_mode || unplugged_discharging) {
            gaming_thermal_bypass_latched_ = false;
        } else if (!battery_temp_node_.empty() && regular_non_symlink(battery_temp_node_)) {
            double batt_c = 0.0;
            if (parse_battery_temp_celsius(line(battery_temp_node_), batt_c)) {
                if (batt_c >= engage_c && (charger_active || (gaming_thermal_bypass_latched_ && bypass_active_))) {
                    gaming_thermal_bypass_latched_ = true;
                } else if (batt_c < release_c) {
                    gaming_thermal_bypass_latched_ = false;
                }
            }
        }

        const bool gaming_bypass_eligible = bypass_on_gaming && gaming_mode &&
            (charger_active || (!unplugged_discharging && bypass_active_));
        const bool want_bypass =
            manual_bypass || gaming_bypass_eligible || gaming_thermal_bypass_latched_ || ceiling_latched_;

        // T3: Hard lithium-ion SOC safety floor (fail-closed if capacity unreadable,
        // auto-release at <= 20% / 25% resume; raised to 30% / 35% when cell is degraded).
        const int min_soc_floor = degraded_cell_shield_ ? kDegradedBypassMinSocFloorPct : kBypassMinSocFloorPct;
        const int resume_soc_floor = degraded_cell_shield_ ? kDegradedBypassResumeSocPct : kBypassResumeSocPct;
        if (cap < 0 || cap <= min_soc_floor) {
            soc_floor_latched_ = true;
        } else if (soc_floor_latched_ && cap >= resume_soc_floor) {
            soc_floor_latched_ = false;
        }

        if (soc_floor_latched_) {
            ceiling_latched_ = false;
            gaming_thermal_bypass_latched_ = false;
            const bool released = !bypass_active_ || rollback_bypass_locked(releases);
            if (!bypass_active_) {
                bypass_reason_ = want_bypass ? "soc_floor" : "off";
            }
            // Refuse bypass activation when below safe SOC floor.
            immediate_result = want_bypass ? false : released;
            goto finish;
        }

        if (manual_bypass) reason = "manual";
        else if (bypass_on_gaming && gaming_mode) reason = "gaming";
        else if (gaming_thermal_bypass_latched_) reason = "gaming_thermal";
        else if (ceiling_latched_) reason = auto_cell_shield_limit ? "cell_shield_80" : "charge_limit";

        if (!want_bypass) {
            if (bypass_active_) {
                immediate_result = rollback_bypass_locked(releases);
            } else {
                bypass_reason_ = "off";
                immediate_result = true;
            }
            goto finish;
        }

        // Prepare coordinated PowerLongevity lease acquisition outside `mutex_` (T3 + T7).
        lease_priority = battery_stepped_
            ? ControllerPriority::ThermalStabilization
            : ControllerPriority::WorkloadOptimization;
        tx_id = battery_transaction_id_.empty()
            ? ("power-bypass-" + std::to_string(++transaction_generation_))
            : battery_transaction_id_;
        bypass_node_copy = bypass_node_;
        bypass_enable_copy = bypass_enable_val_;
        need_engage = true;
    }

finish:
    flush_releases(releases);
    if (!need_engage) return immediate_result;

    if (!coordinator_.acquire_lease(
            MutationDomain::PowerLongevity,
            controller_name_,
            tx_id,
            lease_priority)) {
        return false;
    }

    bool ok = false;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (bypass_node_.empty() || bypass_node_ != bypass_node_copy ||
            soc_floor_latched_ || !bypass_hardware_verified_) {
            if (battery_transaction_id_.empty()) {
                releases.push_back({MutationDomain::PowerLongevity, tx_id});
            }
        } else {
            if (battery_transaction_id_.empty()) battery_transaction_id_ = tx_id;
            auto& store = BaselineStore::instance();
            if (!store.capture(bypass_node_)) {
                queue_power_release_if_idle_locked(releases);
            } else {
                const std::string cur = line(bypass_node_);
                if (cur == bypass_enable_copy) {
                    bypass_active_ = true;
                    bypass_reason_ = std::move(reason);
                    ok = true;
                } else {
                    const bool applied = store.apply_mutation(bypass_node_, bypass_enable_copy);
                    const std::string readback = line(bypass_node_);
                    if (!applied || readback != bypass_enable_copy) {
                        (void)store.rollback(bypass_node_);
                        bypass_active_ = false;
                        bypass_reason_ = "off";
                        queue_power_release_if_idle_locked(releases);
                    } else {
                        bypass_active_ = true;
                        bypass_reason_ = std::move(reason);
                        ok = true;
                    }
                }
            }
        }
    }
    flush_releases(releases);
    return ok;
}

void HardwareLongevityManager::restore_oem_baseline() {
    std::vector<PendingLeaseRelease> releases;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (bypass_active_) (void)rollback_bypass_locked(releases);
        ceiling_latched_ = false;
        soc_floor_latched_ = false;
        if (battery_mutation_active_ || !battery_transaction_id_.empty()) {
            (void)rollback_battery_locked(releases);
        }
        if (!storage_transaction_id_.empty()) (void)rollback_storage_locked(releases);
        if (storage_transaction_id_.empty() && storage_mutation_paths_.empty()) {
            storage_paced_ = false;
        }
    }
    flush_releases(releases);
}

bool HardwareLongevityManager::is_battery_guarded() const noexcept {
    std::lock_guard<std::mutex> lock(mutex_);
    return battery_stepped_;
}

bool HardwareLongevityManager::is_bypass_supported() const noexcept {
    std::lock_guard<std::mutex> lock(mutex_);
    return !bypass_node_.empty();
}

bool HardwareLongevityManager::is_bypass_active() const noexcept {
    std::lock_guard<std::mutex> lock(mutex_);
    return bypass_active_;
}

bool HardwareLongevityManager::is_storage_paced() const noexcept {
    std::lock_guard<std::mutex> lock(mutex_);
    return storage_paced_;
}

bool HardwareLongevityManager::is_degraded_cell_shield_active() const noexcept {
    std::lock_guard<std::mutex> lock(mutex_);
    return degraded_cell_shield_;
}

std::string HardwareLongevityManager::battery_node_path() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return battery_node_;
}

BatteryPowerTelemetry HardwareLongevityManager::sample_battery_telemetry() const {
    std::lock_guard<std::mutex> lock(mutex_);
    auto out = read_battery_telemetry(
        battery_dir_, qcom_battery_dir_, battery_temp_node_, battery_status_node_,
        battery_current_node_, battery_voltage_node_,
        battery_capacity_node_, bypass_node_, bypass_mode_, bypass_hardware_verified_,
        battery_stepped_, bypass_active_, bypass_reason_,
        active_charge_limit_pct_, last_charge_ua_, charge_baseline_ua_);
    out.charging_heat_rate_cpm = charging_heat_rate_cpm_;
    if (cell_health_state_.r_int_samples >= 3U && cell_health_state_.r_int_ewma_mohm > 0.0) {
        out.internal_resistance_mohm = cell_health_state_.r_int_ewma_mohm;
    }
    out.voltage_sag_active = voltage_sag_active_;
    out.soc_cliff_detected = soc_cliff_detected_;
    out.degraded_cell_shield = degraded_cell_shield_;
    out.cell_health_grade = cell_health_grade_;
    out.cell_health_reason = cell_health_reason_;
    if (bypass_active_) {
        out.smart_charging_state = "bypass_active";
    } else if (battery_stepped_) {
        out.smart_charging_state = cell_shield_gentle_active_
            ? "cell_shield_gentle"
            : (night_trickle_active_ ? "night_trickle" : "thermal_taper");
    } else {
        out.smart_charging_state = "normal";
    }
    return out;
}

BatteryPowerTelemetry HardwareLongevityManager::sample_and_update_cell_health(uint64_t now_ms) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto out = read_battery_telemetry(
        battery_dir_, qcom_battery_dir_, battery_temp_node_, battery_status_node_,
        battery_current_node_, battery_voltage_node_,
        battery_capacity_node_, bypass_node_, bypass_mode_, bypass_hardware_verified_,
        battery_stepped_, bypass_active_, bypass_reason_,
        active_charge_limit_pct_, last_charge_ua_, charge_baseline_ua_);
    battery_is_lipoly_ = is_lipoly_technology(out.battery_technology);
    battery_is_aftermarket_ = (out.battery_authentic == "aftermarket");
    if (bypass_active_ && !bypass_node_.empty()) {
        if (out.status == "Not charging" && std::abs(out.current_ma) <= 80.0) {
            bypass_mode_ = "power_path";
        } else if (out.status == "Discharging" || out.current_ma < -100.0) {
            bypass_mode_ = "charge_pause";
        }
        out.bypass_mode = bypass_mode_;
    }
    out.charging_heat_rate_cpm = charging_heat_rate_cpm_;
    evaluate_cell_health_step(out, now_ms, cell_health_state_);
    degraded_cell_shield_ = out.degraded_cell_shield;
    voltage_sag_active_ = out.voltage_sag_active;
    soc_cliff_detected_ = out.soc_cliff_detected;
    cell_health_grade_ = out.cell_health_grade;
    cell_health_reason_ = out.cell_health_reason;
    if (bypass_active_) {
        out.smart_charging_state = "bypass_active";
    } else if (battery_stepped_) {
        out.smart_charging_state = cell_shield_gentle_active_
            ? "cell_shield_gentle"
            : (night_trickle_active_ ? "night_trickle" : "thermal_taper");
    } else {
        out.smart_charging_state = "normal";
    }
    return out;
}

BatteryPowerTelemetry HardwareLongevityManager::probe_battery_telemetry(std::string_view sys_root) {
    const fs::path root_path = sys_root.empty() ? fs::path("/sys") : fs::path(sys_root);
    const auto discovered = find_unambiguous_battery_supply(root_path);
    if (!discovered.valid) return {};
    uint64_t charge_limit_ua = 0;
    if (!discovered.charge_max_node.empty()) {
        uint64_t parsed = 0;
        if (positive(line(discovered.charge_max_node), parsed) && parsed >= 100000U && parsed <= 20000000U) {
            charge_limit_ua = parsed;
        }
    } else if (!discovered.restrict_chg_node.empty() && !discovered.restrict_cur_node.empty()) {
        uint64_t parsed = 0;
        if (positive(line(discovered.restrict_cur_node), parsed) && parsed >= 100000U && parsed <= 20000000U) {
            charge_limit_ua = parsed;
        }
    }
    auto out = read_battery_telemetry(
        discovered.dir, discovered.qcom_battery_dir, discovered.temp_node, discovered.status_node,
        discovered.current_node, discovered.voltage_node,
        discovered.capacity_node, discovered.bypass_node,
        classify_bypass_node_mode(discovered.bypass_node), false,
        false, false, "off", 0U, charge_limit_ua, 0U);
    CellHealthTrackerState one_shot{};
    evaluate_cell_health_step(out, 1000ULL, one_shot);
    return out;
}

} // namespace coreflow
