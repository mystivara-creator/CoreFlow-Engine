#include "coreflow/hardware_longevity.hpp"
#include "coreflow/baseline_store.hpp"
#include "coreflow/mutation_coordinator.hpp"
#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <string>
#include <unistd.h>
namespace fs = std::filesystem;
static void put(const fs::path& p, const std::string& v) { fs::create_directories(p.parent_path()); std::ofstream(p) << v; }
static std::string get(const fs::path& p) { std::ifstream f(p); std::string v; std::getline(f,v); return v; }
int main() {
    char name[] = "/tmp/coreflow-longevity-XXXXXX";
    const char* dir = ::mkdtemp(name); assert(dir);
    fs::path root(dir); ::setenv("COREFLOW_TEST_STATE_DIR", dir, 1);
    auto& baseline = coreflow::BaselineStore::instance(); assert(baseline.recover_pending());
    coreflow::CentralMutationCoordinator coordinator;
    coordinator.reset();
    const auto battery = root / "class/power_supply/battery";
    const auto node = battery / "constant_charge_current_max";
    put(battery / "type", "Battery"); put(node, "900000"); put(battery / "temp", "420"); put(battery / "status", "Charging");
    const auto proc = root / "proc";
    coreflow::HardwareLongevityManager guard(coordinator, root.string(), proc.string());
    coreflow::LongevityConfig config; guard.initialize(config);
    assert(!guard.monitor_battery_thermals(44)); assert(get(node) == "900000");

    // A journaled battery limit created after discovery is not this manager's
    // baseline and must not be treated as an OEM limit by the thermal stepper.
    assert(baseline.apply_mutation(node.string(), "850000"));
    assert(!guard.monitor_battery_thermals(44));
    assert(get(node) == "850000");
    assert(coordinator.active_leases().empty());
    assert(baseline.rollback(node.string()));
    assert(get(node) == "900000");
    // Start a new fixture with a higher valid OEM ceiling; never increase a low one.
    const auto other = root / "other";
    const auto other_node = other / "class/power_supply/battery/constant_charge_current_max";
    put(other_node.parent_path() / "type", "Battery"); put(other_node, "2000000"); put(other_node.parent_path() / "temp", "420"); put(other_node.parent_path() / "status", "Charging");
    coreflow::HardwareLongevityManager stepped(coordinator, other.string()); stepped.initialize(config);
    put(other_node.parent_path() / "temp", "350");
    assert(!stepped.monitor_battery_thermals(95)); // CPU junction heat is not battery temperature.
    assert(get(other_node) == "2000000");
    put(other_node.parent_path() / "temp", "420");
    assert(stepped.monitor_battery_thermals(44)); assert(get(other_node) == "1500000");
    auto battery_lease = coordinator.active_leases();
    assert(battery_lease.size() == 1);
    assert(battery_lease.front().domain == coreflow::MutationDomain::PowerLongevity);
    coordinator.emergency_preempt_all("test-battery-thermal-preemption");
    assert(get(other_node) == "2000000");
    assert(coordinator.active_leases().empty());

    assert(stepped.monitor_battery_thermals(44));
    put(other_node.parent_path() / "current_now", "2500000");
    put(other_node.parent_path() / "voltage_now", "4100000");
    const auto batt_telemetry = stepped.sample_battery_telemetry();
    assert(batt_telemetry.available);
    assert(batt_telemetry.charging);
    assert(batt_telemetry.fast_charging);
    assert(batt_telemetry.thermal_step_active);
    assert(batt_telemetry.current_ma >= 2499.0 && batt_telemetry.current_ma <= 2501.0);
    assert(batt_telemetry.voltage_mv >= 4099.0 && batt_telemetry.voltage_mv <= 4101.0);
    assert(batt_telemetry.charge_limit_ua == 1500000U);
    assert(batt_telemetry.oem_baseline_ua == 2000000U);
    put(other_node, "700000"); // A newer OEM thermal limit wins.
    assert(!stepped.monitor_battery_thermals(44));
    assert(get(other_node) == "700000");
    assert(coordinator.active_leases().empty());
    const auto foreground_group = root / "fs/cgroup/interactive-foreground";
    const auto top_app_weight = foreground_group / "io.weight";
    put(proc / "self/mountinfo", "55 1 0:55 / " + (root / "fs/cgroup").string() +
        " rw,nosuid,nodev - cgroup2 cgroup rw\n");
    put(proc / "441/cgroup", "0::/interactive-foreground\n");
    put(proc / "441/status", "Name:\ttest-app\nUid:\t10000\t10000\t10000\t10000\n");
    put(proc / "441/oom_score_adj", "0\n");
    put(foreground_group / "cpu.uclamp.min", "0.00\n");
    put(foreground_group / "cpu.uclamp.max", "max\n");
    put(foreground_group / "cgroup.threads", "441\n");
    put(foreground_group / "cgroup.procs", "441\n");
    put(top_app_weight, "default 100");
    assert(baseline.capture(top_app_weight.string()));
    assert(baseline.apply_mutation(top_app_weight.string(), "default 300"));
    assert(guard.apply_storage_pacing());
    assert(get(top_app_weight) == "default 300");
    assert(coordinator.active_leases().empty());
    assert(baseline.rollback(top_app_weight.string()));
    assert(get(top_app_weight) == "default 100");

    assert(guard.apply_storage_pacing());
    assert(get(top_app_weight) == "default 800");
    const auto io_lease = coordinator.active_leases();
    assert(io_lease.size() == 1);
    assert(io_lease.front().domain == coreflow::MutationDomain::BlockIo);
    coordinator.emergency_preempt_all("test-storage-preemption");
    assert(get(top_app_weight) == "default 100");
    assert(coordinator.active_leases().empty());

    assert(guard.apply_storage_pacing());
    put(top_app_weight, "default 200"); // OEM takes ownership.
    assert(!guard.apply_storage_pacing());
    assert(get(top_app_weight) == "default 200");
    assert(coordinator.active_leases().empty());
    assert(!baseline.has_active_mutations());

    // Real Linux/Android kernels expose /sys/class/power_supply/battery as a symlink
    // to /sys/devices/.../power_supply/battery. Verify in-tree symlinks work, escaping
    // symlinks are rejected, and low idle microampere currents (e.g. 15000 uA = 15 mA)
    // are never misreported as multi-amp fast charging.
    {
        const auto real_sys = root / "android_sys";
        const auto dev_batt = real_sys / "devices/platform/pmic/power_supply/battery";
        put(dev_batt / "type", "Battery");
        put(dev_batt / "temp", "345");
        put(dev_batt / "status", "Charging");
        put(dev_batt / "current_now", "15000");   // 15 mA in standard uA
        put(dev_batt / "voltage_now", "4150000"); // 4150 mV in standard uV
        put(dev_batt / "constant_charge_current_max", "3000000");
        fs::create_directories(real_sys / "class/power_supply");
        fs::create_directory_symlink(dev_batt, real_sys / "class/power_supply/battery");

        // Escaping symlink outside sys_root must be ignored.
        const auto outside = root / "outside_evil_batt";
        put(outside / "type", "Battery");
        put(outside / "temp", "400");
        put(outside / "status", "Charging");
        fs::create_directory_symlink(outside, real_sys / "class/power_supply/evil");

        const auto ro_probe = coreflow::HardwareLongevityManager::probe_battery_telemetry(real_sys.string());
        assert(ro_probe.available);
        assert(ro_probe.charging);
        assert(!ro_probe.fast_charging); // 15 mA is trickle/idle, NOT 15A fast charge!
        assert(ro_probe.current_ma >= 14.5 && ro_probe.current_ma <= 15.5);
        assert(ro_probe.voltage_mv >= 4149.0 && ro_probe.voltage_mv <= 4151.0);
        assert(ro_probe.temperature_celsius >= 34.4 && ro_probe.temperature_celsius <= 34.6);
        assert(ro_probe.charge_limit_ua == 3000000U);

        // Full status must not report fast_charging even if current_now is momentarily high.
        put(dev_batt / "status", "Full");
        put(dev_batt / "current_now", "2600000");
        const auto full_probe = coreflow::HardwareLongevityManager::probe_battery_telemetry(real_sys.string());
        assert(full_probe.available);
        assert(full_probe.charging);
        assert(!full_probe.fast_charging);

        // Dual-cell fast charging layout (main "battery" with charge control + secondary "bms" fuel gauge)
        const auto dev_bms = real_sys / "devices/platform/pmic/power_supply/bms";
        put(dev_bms / "type", "Battery");
        put(dev_bms / "temp", "340");
        put(dev_bms / "status", "Charging");
        fs::create_directory_symlink(dev_bms, real_sys / "class/power_supply/bms");
        const auto dual_probe = coreflow::HardwareLongevityManager::probe_battery_telemetry(real_sys.string());
        assert(dual_probe.available);
        assert(dual_probe.charge_limit_ua == 3000000U);

        // Genuinely ambiguous twin anonymous batteries must still fail closed.
        const auto amb_sys = root / "ambiguous_sys";
        put(amb_sys / "class/power_supply/cell0/type", "Battery");
        put(amb_sys / "class/power_supply/cell0/temp", "350");
        put(amb_sys / "class/power_supply/cell0/status", "Charging");
        put(amb_sys / "class/power_supply/cell1/type", "Battery");
        put(amb_sys / "class/power_supply/cell1/temp", "360");
        put(amb_sys / "class/power_supply/cell1/status", "Charging");
        const auto amb_probe = coreflow::HardwareLongevityManager::probe_battery_telemetry(amb_sys.string());
        assert(!amb_probe.available);
    }

    // CoreFlow v6: CFJ4-protected Bypass Charging & Charge Ceiling % hysteresis
    {
        const auto pwr_sys = root / "v6_bypass_sys";
        const auto pwr_bat = pwr_sys / "class/power_supply/battery";
        put(pwr_bat / "type", "Battery");
        put(pwr_bat / "temp", "360");
        put(pwr_bat / "status", "Charging");
        put(pwr_bat / "capacity", "75");
        put(pwr_bat / "input_suspend", "0");

        coreflow::CentralMutationCoordinator coord2;
        coreflow::HardwareLongevityManager mgr2(coord2, pwr_sys.string(), (root / "proc").string());
        mgr2.initialize({true, false, 41.5f, 1500, 800, 50});
        assert(mgr2.is_bypass_supported());
        assert(!mgr2.is_bypass_active());

        // 1. Manual bypass engages input_suspend=1 with read-back verification AND PowerLongevity lease (T3)
        assert(mgr2.apply_power_control(true, false, false, 0));
        assert(mgr2.is_bypass_active());
        assert(get(pwr_bat / "input_suspend") == "1");
        assert(mgr2.sample_battery_telemetry().bypass_reason == "manual");
        {
            const auto leases = coord2.active_leases();
            assert(leases.size() == 1U);
            assert(leases.front().domain == coreflow::MutationDomain::PowerLongevity);
        }

        // 1b. T3: Emergency preemption on PowerLongevity deterministically rolls back bypass & releases lease
        coord2.emergency_preempt_all("test-bypass-preemption");
        assert(!mgr2.is_bypass_active());
        assert(get(pwr_bat / "input_suspend") == "0");
        assert(coord2.active_leases().empty());

        // Re-engage manual bypass then cleanly disable
        assert(mgr2.apply_power_control(true, false, false, 0));
        assert(mgr2.is_bypass_active());
        assert(coord2.active_leases().size() == 1U);

        // 2. Disabling manual bypass cleanly rolls back input_suspend=0 via CFJ4 & releases lease
        assert(mgr2.apply_power_control(false, false, false, 0));
        assert(!mgr2.is_bypass_active());
        assert(get(pwr_bat / "input_suspend") == "0");
        assert(coord2.active_leases().empty());

        // 3. Auto bypass during Gaming mode
        assert(mgr2.apply_power_control(false, true, true, 0));
        assert(mgr2.is_bypass_active());
        assert(mgr2.sample_battery_telemetry().bypass_reason == "gaming");
        assert(get(pwr_bat / "input_suspend") == "1");
        assert(coord2.active_leases().size() == 1U);
        assert(mgr2.apply_power_control(false, false, true, 0));
        assert(!mgr2.is_bypass_active());
        assert(get(pwr_bat / "input_suspend") == "0");
        assert(coord2.active_leases().empty());

        // 4. Charge ceiling 80% with 3% hysteresis (engage at 80, hold at 79, release at 77)
        put(pwr_bat / "capacity", "80");
        assert(mgr2.apply_power_control(false, false, false, 80));
        assert(mgr2.is_bypass_active());
        assert(mgr2.sample_battery_telemetry().bypass_reason == "charge_limit");
        assert(get(pwr_bat / "input_suspend") == "1");

        put(pwr_bat / "capacity", "79");
        assert(mgr2.apply_power_control(false, false, false, 80));
        assert(mgr2.is_bypass_active());

        put(pwr_bat / "capacity", "77");
        assert(mgr2.apply_power_control(false, false, false, 80));
        assert(!mgr2.is_bypass_active());
        assert(get(pwr_bat / "input_suspend") == "0");
        assert(coord2.active_leases().empty());

        // 4b. T3: Hard lithium-ion SOC floor (<= 20% auto-releases, < 25% hysteresis blocks re-engage)
        assert(mgr2.apply_power_control(true, false, false, 0));
        assert(mgr2.is_bypass_active());
        put(pwr_bat / "capacity", "20");
        assert(!mgr2.apply_power_control(true, false, false, 0));
        assert(!mgr2.is_bypass_active());
        assert(get(pwr_bat / "input_suspend") == "0");
        assert(mgr2.sample_battery_telemetry().bypass_reason == "soc_floor");
        assert(coord2.active_leases().empty());

        // Inside hysteresis band (24% < 25%): must remain blocked
        put(pwr_bat / "capacity", "24");
        assert(!mgr2.apply_power_control(true, false, false, 0));
        assert(!mgr2.is_bypass_active());
        assert(mgr2.sample_battery_telemetry().bypass_reason == "soc_floor");

        // At >= 25%: hysteresis clears and bypass may re-engage
        put(pwr_bat / "capacity", "25");
        assert(mgr2.apply_power_control(true, false, false, 0));
        assert(mgr2.is_bypass_active());
        assert(get(pwr_bat / "input_suspend") == "1");

        // Unreadable capacity node must fail-closed and release bypass
        fs::remove(pwr_bat / "capacity");
        assert(!mgr2.apply_power_control(true, false, false, 0));
        assert(!mgr2.is_bypass_active());
        assert(get(pwr_bat / "input_suspend") == "0");
        assert(coord2.active_leases().empty());

        // 5. Fail-closed when no bypass node exists
        const auto no_bp_sys = root / "v6_no_bypass_sys";
        const auto no_bp_bat = no_bp_sys / "class/power_supply/battery";
        put(no_bp_bat / "type", "Battery");
        put(no_bp_bat / "temp", "350");
        put(no_bp_bat / "status", "Charging");
        coreflow::HardwareLongevityManager mgr3(coord2, no_bp_sys.string(), (root / "proc").string());
        mgr3.initialize({true, false, 41.5f, 1500, 800, 50});
        assert(!mgr3.is_bypass_supported());
        assert(!mgr3.apply_power_control(true, true, true, 80));
        assert(!mgr3.is_bypass_active());

        // 6. T8: Trickle current (15000 uA) without voltage_now must use constant_charge_current_max
        // to detect micro-unit ABI and never misreport 15000 mA fast charging.
        const auto no_volt_sys = root / "v6_no_voltage_sys";
        const auto no_volt_bat = no_volt_sys / "class/power_supply/battery";
        put(no_volt_bat / "type", "Battery");
        put(no_volt_bat / "temp", "330");
        put(no_volt_bat / "status", "Charging");
        put(no_volt_bat / "current_now", "15000");
        put(no_volt_bat / "constant_charge_current_max", "3000000");
        const auto no_volt_probe =
            coreflow::HardwareLongevityManager::probe_battery_telemetry(no_volt_sys.string());
        assert(no_volt_probe.available);
        assert(no_volt_probe.charging);
        assert(!no_volt_probe.fast_charging);
        assert(no_volt_probe.current_ma >= 14.5 && no_volt_probe.current_ma <= 15.5);

        coreflow::HardwareLongevityManager mgr4(coord2, no_volt_sys.string(), (root / "proc").string());
        mgr4.initialize({false, false, 41.5f, 1500, 800, 50, true});
        assert(!mgr4.battery_node_path().empty()); // Night Trickle has an independent actuator prerequisite.
        const auto no_volt_sample = mgr4.sample_battery_telemetry();
        assert(no_volt_sample.available);
        assert(!no_volt_sample.fast_charging);
        assert(no_volt_sample.current_ma >= 14.5 && no_volt_sample.current_ma <= 15.5);

        // 7. Xiaomi/Qualcomm HyperOS sibling USB power_supply bypass node (power_supply/usb/input_suspend)
        const auto usb_bp_sys = root / "v6_usb_bypass_sys";
        const auto usb_bp_bat = usb_bp_sys / "class/power_supply/battery";
        const auto usb_bp_usb = usb_bp_sys / "class/power_supply/usb";
        put(usb_bp_bat / "type", "Battery");
        put(usb_bp_bat / "temp", "345");
        put(usb_bp_bat / "status", "Charging");
        put(usb_bp_bat / "capacity", "65");
        put(usb_bp_usb / "type", "USB");
        put(usb_bp_usb / "input_suspend", "0");

        coreflow::HardwareLongevityManager mgr5(coord2, usb_bp_sys.string(), (root / "proc").string());
        mgr5.initialize({true, false, 41.5f, 1500, 800, 50});
        assert(mgr5.is_bypass_supported());
        assert(mgr5.apply_power_control(true, false, false, 0));
        assert(mgr5.is_bypass_active());
        assert(get(usb_bp_usb / "input_suspend") == "1");
        assert(mgr5.apply_power_control(false, false, false, 0));
        assert(!mgr5.is_bypass_active());
        assert(get(usb_bp_usb / "input_suspend") == "0");
        assert(coord2.active_leases().empty());

        // 8. Reject non-microampere enum/register values (e.g. "8" on Huaqin/MediaTek hq_chg_manager)
        const fs::path hq_sys = root / "sys_hq_enum";
        const fs::path hq_bat = hq_sys / "class" / "power_supply" / "battery";
        put(hq_bat / "type", "Battery");
        put(hq_bat / "temp", "350");
        put(hq_bat / "status", "Discharging");
        put(hq_bat / "capacity", "66");
        put(hq_bat / "constant_charge_current_max", "8");

        coreflow::HardwareLongevityManager mgr6(coord2, hq_sys.string(), (root / "proc").string());
        mgr6.initialize({true, false, 41.5f, 1500, 800, 50});
        const auto tel = mgr6.sample_battery_telemetry();
        assert(tel.oem_baseline_ua == 0U);
        assert(tel.charge_limit_ua == 0U);
        const auto probed = coreflow::HardwareLongevityManager::probe_battery_telemetry(hq_sys.string());
        assert(probed.charge_limit_ua == 0U);

        // 9. Gaming Thermal-Safety Auto-Bypass (>= 39.5 C latches gaming_thermal, holds at 38.5 C, releases < 37.5 C)
        const auto gt_sys = root / "sys_gaming_thermal_bp";
        const auto gt_bat = gt_sys / "class" / "power_supply" / "battery";
        put(gt_bat / "type", "Battery");
        put(gt_bat / "status", "Charging");
        put(gt_bat / "capacity", "65");
        put(gt_bat / "temp", "380"); // 38.0 C -> below 39.5 C, should NOT engage
        put(gt_bat / "input_suspend", "0");

        coreflow::HardwareLongevityManager mgr7(coord2, gt_sys.string(), (root / "proc").string());
        mgr7.initialize({true, false, 41.5f, 1500, 800, 50});
        assert(mgr7.is_bypass_supported());
        assert(mgr7.apply_power_control(false, true, false, 0, true));
        assert(!mgr7.is_bypass_active());
        assert(get(gt_bat / "input_suspend") == "0");

        // Cross 39.5 C while Gaming + Charging -> latches gaming_thermal bypass
        put(gt_bat / "temp", "396");
        assert(mgr7.apply_power_control(false, true, false, 0, true));
        assert(mgr7.is_bypass_active());
        assert(get(gt_bat / "input_suspend") == "1");
        assert(mgr7.sample_battery_telemetry().bypass_reason == "gaming_thermal");

        // Hysteresis hold at 38.5 C (>= 37.5 C) -> remains latched
        put(gt_bat / "temp", "385");
        assert(mgr7.apply_power_control(false, true, false, 0, true));
        assert(mgr7.is_bypass_active());
        assert(get(gt_bat / "input_suspend") == "1");

        // Cools below 37.5 C -> releases cleanly
        put(gt_bat / "temp", "372");
        assert(mgr7.apply_power_control(false, true, false, 0, true));
        assert(!mgr7.is_bypass_active());
        assert(get(gt_bat / "input_suspend") == "0");
        assert(coord2.active_leases().empty());

        // 9b. Unplugged ("Discharging") at 40.2 C during Gaming MUST NEVER engage gaming_thermal bypass!
        put(gt_bat / "status", "Discharging");
        put(gt_bat / "temp", "402");
        assert(mgr7.apply_power_control(false, true, false, 0, true));
        assert(!mgr7.is_bypass_active());
        assert(get(gt_bat / "input_suspend") == "0");
        assert(mgr7.sample_battery_telemetry().bypass_reason == "off");
        assert(coord2.active_leases().empty());

        // 10a. Titik #4 High-Ambient Outdoor Shift on gaming_thermal bypass (shift=1.5C -> engage>=38.0C, release<36.0C)
        put(gt_bat / "status", "Charging");
        put(gt_bat / "temp", "382"); // 38.2 C: below 39.5C indoors, above 38.0C under 40C outdoor shift!
        assert(mgr7.apply_power_control(false, true, false, 0, true, 0.0));
        assert(!mgr7.is_bypass_active());
        assert(mgr7.apply_power_control(false, true, false, 0, true, 1.5));
        assert(mgr7.is_bypass_active());
        assert(mgr7.sample_battery_telemetry().bypass_reason == "gaming_thermal");
        put(gt_bat / "temp", "365"); // Inside outdoor hysteresis band (>= 36.0 C) -> holds
        put(gt_bat / "status", "Not charging");
        assert(mgr7.apply_power_control(false, true, false, 0, true, 1.5));
        assert(mgr7.is_bypass_active());
        put(gt_bat / "temp", "358"); // Below 36.0 C -> releases cleanly
        assert(mgr7.apply_power_control(false, true, false, 0, true, 1.5));
        assert(!mgr7.is_bypass_active());
        assert(get(gt_bat / "input_suspend") == "0");

        // 10b. Titik #4 Unplugged charge_limit_pct PMIC hygiene: ceiling 80% latches while plugged
        //      and releases input_suspend=0 immediately when unplugged ("Discharging") even at 82% SOC!
        put(gt_bat / "status", "Charging");
        put(gt_bat / "capacity", "82");
        put(gt_bat / "temp", "340");
        assert(mgr7.apply_power_control(false, false, false, 80, false));
        assert(mgr7.is_bypass_active());
        assert(get(gt_bat / "input_suspend") == "1");
        put(gt_bat / "status", "Discharging");
        assert(mgr7.apply_power_control(false, false, false, 80, false));
        assert(!mgr7.is_bypass_active());
        assert(get(gt_bat / "input_suspend") == "0");
        assert(coord2.active_leases().empty());

        // 10c. Titik #4 Millidegree battery/temp normalization (39600 -> 39.6 C)
        put(gt_bat / "status", "Charging");
        put(gt_bat / "capacity", "65");
        put(gt_bat / "temp", "39600");
        const auto milli_tel = mgr7.sample_battery_telemetry();
        assert(milli_tel.available);
        assert(milli_tel.temperature_celsius >= 39.5 && milli_tel.temperature_celsius <= 39.7);
        assert(mgr7.apply_power_control(false, true, false, 0, true, 0.0));
        assert(mgr7.is_bypass_active());
        assert(mgr7.apply_power_control(false, false, false, 0, false, 0.0));
        assert(!mgr7.is_bypass_active());

        // 10d. Titik #4 Quantization-proof charging heat-rate estimator:
        //      1C integer jump after 180s steady must NOT falsely spike >= 0.45 C/min!
        double last_c = -100.0;
        double unchanged_s = 0.0;
        double rate_cpm = 0.0;
        (void)coreflow::HardwareLongevityManager::step_charging_heat_rate(38.0, 0.0, last_c, unchanged_s, rate_cpm);
        for (int i = 0; i < 90; ++i) {
            (void)coreflow::HardwareLongevityManager::step_charging_heat_rate(38.0, 2.0, last_c, unchanged_s, rate_cpm);
        }
        const double after_1c_tick = coreflow::HardwareLongevityManager::step_charging_heat_rate(
            39.0, 2.0, last_c, unchanged_s, rate_cpm);
        assert(after_1c_tick > 0.05 && after_1c_tick < 0.25); // True rate is 0.33 C/min, EWMA ~0.12 (never +2.4 C/min!)

        // Genuine fast-charge heating (+1.0 C every 45s = 1.33 C/min) DOES cross >= 0.45 C/min!
        for (int step = 1; step <= 4; ++step) {
            for (int t = 0; t < 22; ++t) {
                (void)coreflow::HardwareLongevityManager::step_charging_heat_rate(
                    39.0 + static_cast<double>(step - 1), 2.0, last_c, unchanged_s, rate_cpm);
            }
            (void)coreflow::HardwareLongevityManager::step_charging_heat_rate(
                39.0 + static_cast<double>(step), 1.0, last_c, unchanged_s, rate_cpm);
        }
        assert(rate_cpm >= 0.65);

        // Steady flat temperature for 4 minutes smoothly decays heat-rate back near 0
        for (int t = 0; t < 120; ++t) {
            (void)coreflow::HardwareLongevityManager::step_charging_heat_rate(43.0, 2.0, last_c, unchanged_s, rate_cpm);
        }
        assert(rate_cpm < 0.20);
    }

    fs::remove_all(root);
}

