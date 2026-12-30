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

    // 11. Brain 7 Degraded-Cell & Voltage-Sag Guardian (SoH, R_int, Voltage Sag, SOC Cliff, Gentle Charging, 80% Ceiling)
    {
        // 11a. Healthy cell must stay healthy with zero false triggers
        coreflow::CellHealthTrackerState st{};
        coreflow::BatteryPowerTelemetry healthy{};
        healthy.available = true;
        healthy.status = "Discharging";
        healthy.charging = false;
        healthy.battery_capacity_pct = 72;
        healthy.voltage_mv = 3980.0;
        healthy.current_ma = -450.0;
        healthy.soh_pct = 94.0;
        healthy.cycle_count = 120;
        healthy.kernel_health = "Good";
        coreflow::HardwareLongevityManager::evaluate_cell_health_step(healthy, 1000ULL, st);
        assert(!healthy.degraded_cell_shield);
        assert(healthy.cell_health_grade == "healthy");
        assert(healthy.cell_health_reason == "none");

        // 11b. Dynamic R_int estimator (~480 mOhm worn cell): 3 current-step transitions confirm high resistance
        coreflow::CellHealthTrackerState rint_st{};
        for (int i = 0; i < 4; ++i) {
            const uint64_t t0 = 10000ULL + static_cast<uint64_t>(i) * 20000ULL;
            coreflow::BatteryPowerTelemetry low_load{};
            low_load.available = true;
            low_load.status = "Discharging";
            low_load.charging = false;
            low_load.battery_capacity_pct = 65;
            low_load.voltage_mv = 3960.0;
            low_load.current_ma = -300.0;
            coreflow::HardwareLongevityManager::evaluate_cell_health_step(low_load, t0, rint_st);

            coreflow::BatteryPowerTelemetry hi_load = low_load;
            hi_load.voltage_mv = 3672.0; // dV = 288 mV for dI = 600 mA -> 480 mOhm!
            hi_load.current_ma = -900.0;
            coreflow::HardwareLongevityManager::evaluate_cell_health_step(hi_load, t0 + 4000ULL, rint_st);
            if (i >= 2) {
                assert(hi_load.internal_resistance_mohm >= 450.0);
                assert(hi_load.degraded_cell_shield);
                assert(hi_load.cell_health_grade == "critical");
                assert(hi_load.cell_health_reason == "high_resistance");
            }
        }

        // 11c. Under-Voltage Sag (< 3550 mV at >= 20% SOC) + 170 mV hysteresis release (>= 3720 mV)
        coreflow::CellHealthTrackerState sag_st{};
        coreflow::BatteryPowerTelemetry sag{};
        sag.available = true;
        sag.status = "Discharging";
        sag.charging = false;
        sag.battery_capacity_pct = 38;
        sag.voltage_mv = 3480.0;
        coreflow::HardwareLongevityManager::evaluate_cell_health_step(sag, 5000ULL, sag_st);
        assert(sag.voltage_sag_active);
        assert(sag.degraded_cell_shield);
        assert(sag.cell_health_grade == "critical");
        assert(sag.cell_health_reason == "voltage_sag");
        // Still latched at 3650 mV (< 3720 mV hysteresis release)
        sag.voltage_mv = 3650.0;
        coreflow::HardwareLongevityManager::evaluate_cell_health_step(sag, 6000ULL, sag_st);
        assert(sag.voltage_sag_active);
        // Cleanly releases at 3760 mV
        sag.voltage_mv = 3760.0;
        coreflow::HardwareLongevityManager::evaluate_cell_health_step(sag, 7000ULL, sag_st);
        assert(!sag.voltage_sag_active);
        assert(!sag.degraded_cell_shield);

        // 11d. Instantaneous vertical SOC plug-in rebound (35% -> 72% within 25s on modest charger)
        //      latches SOC cliff for 30 min when cell health is not corroborated as healthy.
        coreflow::CellHealthTrackerState cliff_st{};
        coreflow::BatteryPowerTelemetry pre_plug{};
        pre_plug.available = true;
        pre_plug.status = "Discharging";
        pre_plug.charging = false;
        pre_plug.battery_capacity_pct = 35;
        pre_plug.voltage_mv = 3620.0;
        pre_plug.power_mw = 4500.0;
        coreflow::HardwareLongevityManager::evaluate_cell_health_step(pre_plug, 10000ULL, cliff_st);
        assert(!pre_plug.soc_cliff_detected);

        coreflow::BatteryPowerTelemetry plugged = pre_plug;
        plugged.status = "Charging";
        plugged.charging = true;
        plugged.fast_charging = false;
        plugged.power_mw = 5000.0;
        plugged.battery_capacity_pct = 36;
        coreflow::HardwareLongevityManager::evaluate_cell_health_step(plugged, 15000ULL, cliff_st);

        plugged.battery_capacity_pct = 72; // +36% instant OCV rebound in 25s on 5W charger!
        coreflow::HardwareLongevityManager::evaluate_cell_health_step(plugged, 40000ULL, cliff_st);
        assert(plugged.soc_cliff_detected);
        assert(plugged.degraded_cell_shield);
        assert(plugged.cell_health_reason == "soc_cliff");

        // 11f. PARROTPRO v6.3.0 field regression: healthy 7-month battery (SoH 85%, R_int 25–45 mOhm)
        //      fast-charging from 1% -> 22% in 25s–90s AND discharging through low-SOC knee (10% -> 2%)
        //      MUST NEVER false-trigger CRITICAL Degraded-Cell Shield (soc_cliff).
        {
            coreflow::CellHealthTrackerState healthy_st{};
            coreflow::BatteryPowerTelemetry h{};
            h.available = true;
            h.status = "Discharging";
            h.charging = false;
            h.kernel_health = "Good";
            h.soh_pct = 85.3;
            h.internal_resistance_mohm = 45.0;
            h.voltage_mv = 3680.0;
            h.power_mw = 1800.0;
            h.battery_capacity_pct = 10;
            coreflow::HardwareLongevityManager::evaluate_cell_health_step(h, 10000ULL, healthy_st);
            h.battery_capacity_pct = 2; // natural low-SOC Li-poly knee
            coreflow::HardwareLongevityManager::evaluate_cell_health_step(h, 35000ULL, healthy_st);
            assert(!h.soc_cliff_detected);
            assert(!h.degraded_cell_shield);

            // Plug in 45W fast charger from 2% -> 22% within 90s
            h.status = "Charging";
            h.charging = true;
            h.fast_charging = true;
            h.power_mw = 28000.0;
            h.voltage_mv = 3980.0;
            h.battery_capacity_pct = 2;
            coreflow::HardwareLongevityManager::evaluate_cell_health_step(h, 40000ULL, healthy_st);
            h.battery_capacity_pct = 22;
            coreflow::HardwareLongevityManager::evaluate_cell_health_step(h, 120000ULL, healthy_st);
            assert(!h.soc_cliff_detected);
            assert(!h.degraded_cell_shield);
            assert(h.cell_health_grade == "healthy");
        }

        // 11e. End-to-end HardwareLongevityManager: low SoH (62%) triggers gentle <= 1200 mA charging,
        //      protective 80% charge ceiling ("cell_shield_80"), and raised 30%/35% SOC floor!
        const auto worn_root = root / "sys_worn_cell";
        const auto worn_bat = worn_root / "class/power_supply/battery";
        put(worn_bat / "type", "Battery");
        put(worn_bat / "status", "Charging");
        put(worn_bat / "temp", "320"); // 32.0 C (normally too cool to step-charge, but worn cell forces gentle <= 1200mA!)
        put(worn_bat / "capacity", "82");
        put(worn_bat / "voltage_now", "4250000");
        put(worn_bat / "current_now", "2500000");
        put(worn_bat / "constant_charge_current_max", "4000000");
        put(worn_bat / "charge_full", "3100000");
        put(worn_bat / "charge_full_design", "5000000"); // 62% SoH -> critical degraded_cell_shield
        put(worn_bat / "cycle_count", "920");
        put(worn_bat / "health", "Good");
        put(worn_bat / "input_suspend", "0");

        coreflow::HardwareLongevityManager mgr_worn(coordinator, worn_root.string(), proc.string());
        coreflow::LongevityConfig worn_cfg{};
        worn_cfg.enable_battery_step_charging = true;
        worn_cfg.battery_step_temp_threshold = 41.5f;
        worn_cfg.stepped_charge_current_ma = 1500U;
        mgr_worn.initialize(worn_cfg);

        const auto worn_tel = mgr_worn.sample_and_update_cell_health(1000ULL);
        assert(worn_tel.soh_pct >= 61.9 && worn_tel.soh_pct <= 62.1);
        assert(worn_tel.cycle_count == 920);
        assert(worn_tel.degraded_cell_shield);
        assert(worn_tel.cell_health_grade == "critical");
        assert(worn_tel.cell_health_reason == "low_soh");
        assert(mgr_worn.is_degraded_cell_shield_active());

        // Gentle charging caps constant_charge_current_max to 1200 mA even at 32.0 C!
        assert(mgr_worn.monitor_battery_thermals(45.0f));
        assert(get(worn_bat / "constant_charge_current_max") == "1200000");
        assert(mgr_worn.sample_battery_telemetry().smart_charging_state == "cell_shield_gentle");

        // Protective 80% charge ceiling engages automatically at 82% SOC even with user charge_limit_pct == 0!
        assert(mgr_worn.apply_power_control(false, false, false, 0, false, 0.0));
        assert(mgr_worn.is_bypass_active());
        assert(mgr_worn.sample_battery_telemetry().bypass_reason == "cell_shield_80");

        // Raised 30% SOC floor releases bypass at 28% (healthy floor would allow 28%)!
        put(worn_bat / "capacity", "28");
        assert(!mgr_worn.apply_power_control(true, false, false, 0, false, 0.0));
        assert(!mgr_worn.is_bypass_active());
        assert(mgr_worn.sample_battery_telemetry().bypass_reason == "soc_floor");

        mgr_worn.restore_oem_baseline();
        assert(get(worn_bat / "constant_charge_current_max") == "4000000");
        assert(get(worn_bat / "input_suspend") == "0");
    }

    // 12. Qualcomm SM6475 / PARROTPRO qti_battery_charger (/sys/class/qcom-battery/input_suspend)
    {
        coreflow::CentralMutationCoordinator qcom_coord;
        const auto qcom_bp_sys = root / "v6_qcom_battery_sys";
        const auto qcom_bp_bat = qcom_bp_sys / "class/power_supply/battery";
        const auto qcom_bp_dev = qcom_bp_sys / "devices/platform/qcom-battery";
        put(qcom_bp_bat / "type", "Battery");
        put(qcom_bp_bat / "temp", "350");
        put(qcom_bp_bat / "status", "Charging");
        put(qcom_bp_bat / "capacity", "72");
        put(qcom_bp_dev / "input_suspend", "0");
        fs::create_directories(qcom_bp_sys / "class");
        fs::create_directory_symlink(qcom_bp_dev, qcom_bp_sys / "class/qcom-battery");

        const auto qcom_ro = coreflow::HardwareLongevityManager::probe_battery_telemetry(qcom_bp_sys.string());
        assert(qcom_ro.available);
        assert(qcom_ro.bypass_supported);
        assert(qcom_ro.bypass_node_path == (qcom_bp_dev / "input_suspend").string());

        coreflow::HardwareLongevityManager mgr_qcom(qcom_coord, qcom_bp_sys.string(), (root / "proc").string());
        mgr_qcom.initialize({true, false, 41.5f, 1500, 800, 50});
        assert(mgr_qcom.is_bypass_supported());
        assert(mgr_qcom.apply_power_control(true, false, false, 0));
        assert(mgr_qcom.is_bypass_active());
        assert(get(qcom_bp_dev / "input_suspend") == "1");
        assert(mgr_qcom.apply_power_control(false, false, false, 0));
        assert(!mgr_qcom.is_bypass_active());
        assert(get(qcom_bp_dev / "input_suspend") == "0");
        assert(qcom_coord.active_leases().empty());

        // 12b. PM7250b real-hardware behavior:
        //      - typec_mode="Source attached (medium current)" prevents 1Hz ping-pong when
        //        input_suspend=1 flips battery/status to "Discharging" at 85% charge limit,
        //        and releases immediately when cable is physically unplugged ("Nothing attached").
        //      - restrict_chg + restrict_cur enables Smart Charging 2.0 step-charging when
        //        constant_charge_current_max is absent, with full readback & rollback.
        put(qcom_bp_bat / "status", "Charging");
        put(qcom_bp_bat / "capacity", "86");
        put(qcom_bp_bat / "temp", "425");
        put(qcom_bp_dev / "typec_mode", "Source attached (medium current)");
        put(qcom_bp_dev / "restrict_chg", "0");
        put(qcom_bp_dev / "restrict_cur", "1000000");

        const auto pm7250_ro = coreflow::HardwareLongevityManager::probe_battery_telemetry(qcom_bp_sys.string());
        assert(pm7250_ro.available);
        assert(pm7250_ro.charge_limit_ua == 1000000U); // atlas.powerControl.stepChargingSupported == true!

        coreflow::HardwareLongevityManager mgr_pm7250(qcom_coord, qcom_bp_sys.string(), (root / "proc").string());
        mgr_pm7250.initialize({true, false, 41.5f, 1500, 800, 50});
        assert(!mgr_pm7250.battery_node_path().empty());
        assert(mgr_pm7250.monitor_battery_thermals(45.0f));
        assert(mgr_pm7250.is_battery_guarded());
        assert(get(qcom_bp_dev / "restrict_chg") == "1");
        assert(get(qcom_bp_dev / "restrict_cur") == "1500000");

        // Cool down -> rolls back restrict_chg=0 and restrict_cur=1000000 cleanly
        put(qcom_bp_bat / "temp", "370");
        assert(mgr_pm7250.monitor_battery_thermals(38.0f));
        assert(!mgr_pm7250.is_battery_guarded());
        assert(get(qcom_bp_dev / "restrict_chg") == "0");
        assert(get(qcom_bp_dev / "restrict_cur") == "1000000");

        // Charge limit 85% engages at 86%; PM7250b flips status to "Discharging" under input_suspend=1
        // -> MUST stay latched while typec_mode says "Source attached...", then release on "Nothing attached"
        assert(mgr_pm7250.apply_power_control(false, false, false, 85, false));
        assert(mgr_pm7250.is_bypass_active());
        assert(get(qcom_bp_dev / "input_suspend") == "1");

        put(qcom_bp_bat / "status", "Discharging");
        assert(mgr_pm7250.apply_power_control(false, false, false, 85, false));
        assert(mgr_pm7250.is_bypass_active()); // NO ping-pong while cable still attached!
        assert(get(qcom_bp_dev / "input_suspend") == "1");

        put(qcom_bp_dev / "typec_mode", "Nothing attached");
        assert(mgr_pm7250.apply_power_control(false, false, false, 85, false));
        assert(!mgr_pm7250.is_bypass_active()); // Released IMMEDIATELY on physical cable unplug!
        assert(get(qcom_bp_dev / "input_suspend") == "0");
        assert(qcom_coord.active_leases().empty());
    }

    // 13. Creator-Verified Hardware Gate, Honest Bypass Mode Classification, & Battery Chemistry/Authenticity Physics
    {
        assert(coreflow::HardwareLongevityManager::is_verified_bypass_soc("PARROTPRO"));
        assert(coreflow::HardwareLongevityManager::is_verified_bypass_soc("parrotpro"));
        assert(coreflow::HardwareLongevityManager::is_verified_bypass_soc("SM6475"));
        assert(coreflow::HardwareLongevityManager::is_verified_bypass_soc("Qualcomm Technologies, Inc PARROTPRO"));
        assert(!coreflow::HardwareLongevityManager::is_verified_bypass_soc("PARROT"));
        assert(!coreflow::HardwareLongevityManager::is_verified_bypass_soc("MT6769"));
        assert(!coreflow::HardwareLongevityManager::is_verified_bypass_soc("SM8550"));
        assert(!coreflow::HardwareLongevityManager::is_verified_bypass_soc(""));

        coreflow::CentralMutationCoordinator gate_coord;
        const auto chem_sys = root / "v6_chem_gate_sys";
        const auto chem_bat = chem_sys / "class/power_supply/battery";
        const auto chem_qcom = chem_sys / "devices/platform/qcom-battery";
        put(chem_bat / "type", "Battery");
        put(chem_bat / "temp", "392"); // 39.2 C (below 41.5 C OEM Li-ion threshold, above 39.0 C Li-poly aftermarket threshold!)
        put(chem_bat / "status", "Charging");
        put(chem_bat / "capacity", "75");
        put(chem_bat / "voltage_now", "4150000");
        put(chem_bat / "current_now", "2200000");
        put(chem_bat / "constant_charge_current_max", "4000000");
        put(chem_bat / "technology", "Li-poly");
        put(chem_qcom / "input_suspend", "0");
        put(chem_qcom / "authentic", "0"); // Aftermarket / replacement battery
        put(chem_qcom / "battery_type", "AFTERMARKET_CELL_5500mAh");
        fs::create_directories(chem_sys / "class");
        fs::create_directory_symlink(chem_qcom, chem_sys / "class/qcom-battery");

        coreflow::HardwareLongevityManager mgr_chem(gate_coord, chem_sys.string(), (root / "proc").string());
        // Configured with 2000 mA step current & 41.5 C threshold: aftermarket + Li-poly tightens to 39.0 C and caps <= 1500 mA!
        mgr_chem.initialize({true, false, 41.5f, 2000U, 800U, 50U});
        mgr_chem.set_bypass_hardware_verified(false);

        const auto tel_unverified = mgr_chem.sample_battery_telemetry();
        assert(tel_unverified.bypass_supported);
        assert(!tel_unverified.bypass_hardware_verified);
        assert(tel_unverified.bypass_mode == "charge_pause");
        assert(tel_unverified.battery_technology == "Li-poly");
        assert(tel_unverified.battery_authentic == "aftermarket");
        assert(tel_unverified.battery_model == "AFTERMARKET_CELL_5500mAh");

        // Passive default auto_gaming_thermal_bypass on unverified device keeps bypass_reason=="off"
        assert(mgr_chem.apply_power_control(false, true, false, 0, true));
        assert(!mgr_chem.is_bypass_active());
        assert(get(chem_qcom / "input_suspend") == "0");
        assert(mgr_chem.sample_battery_telemetry().bypass_reason == "off");

        // Unverified device MUST refuse explicit manual bypass and charge ceiling fail-closed
        assert(!mgr_chem.apply_power_control(true, false, false, 0, false));
        assert(!mgr_chem.is_bypass_active());
        assert(get(chem_qcom / "input_suspend") == "0");
        assert(mgr_chem.sample_battery_telemetry().bypass_reason == "unverified_device");

        // Aftermarket + Li-poly tightens thermal taper (-2.5 C -> 39.0 C) and caps current <= 1500 mA
        assert(mgr_chem.monitor_battery_thermals(40.0f));
        assert(mgr_chem.is_battery_guarded());
        assert(get(chem_bat / "constant_charge_current_max") == "1500000");

        // Unlocking for verified hardware allows actuation and dynamically classifies bypass_mode
        mgr_chem.set_bypass_hardware_verified(true);
        assert(mgr_chem.apply_power_control(true, false, false, 0, false));
        assert(mgr_chem.is_bypass_active());
        assert(get(chem_qcom / "input_suspend") == "1");

        // Live PM7250b VBUS-cut telemetry (-384 mA Discharging) stays "charge_pause"
        put(chem_bat / "status", "Discharging");
        put(chem_bat / "current_now", "-384000");
        const auto tel_pause = mgr_chem.sample_and_update_cell_health(2000ULL);
        assert(tel_pause.bypass_mode == "charge_pause");

        // True power-path PMIC telemetry ("Not charging", 0 mA) upgrades honestly to "power_path"
        put(chem_bat / "status", "Not charging");
        put(chem_bat / "current_now", "12000"); // 12 mA <= 80 mA
        const auto tel_pp = mgr_chem.sample_and_update_cell_health(4000ULL);
        assert(tel_pp.bypass_mode == "power_path");

        // Hardware fuel-gauge /sys/class/qcom-battery/resistance (uOhm -> mOhm) works immediately on boot!
        put(chem_qcom / "resistance", "127233"); // 127.233 mOhm (PARROTPRO PM7250b)
        const auto tel_hw_rint_ok = mgr_chem.sample_and_update_cell_health(5000ULL);
        assert(std::abs(tel_hw_rint_ok.internal_resistance_mohm - 127.233) < 0.05);
        assert(!tel_hw_rint_ok.degraded_cell_shield);

        // Worn/swollen PMIC fuel-gauge resistance (420000 uOhm = 420 mOhm) immediately activates Brain 7 shield
        put(chem_qcom / "resistance", "420000");
        const auto tel_hw_rint_deg = mgr_chem.sample_and_update_cell_health(6000ULL);
        assert(std::abs(tel_hw_rint_deg.internal_resistance_mohm - 420.0) < 0.05);
        assert(tel_hw_rint_deg.degraded_cell_shield);
        assert(tel_hw_rint_deg.cell_health_grade == "degraded");
        assert(tel_hw_rint_deg.cell_health_reason == "high_resistance");

        mgr_chem.restore_oem_baseline();
        assert(get(chem_qcom / "input_suspend") == "0");
        assert(get(chem_bat / "constant_charge_current_max") == "4000000");
        assert(gate_coord.active_leases().empty());
    }

    fs::remove_all(root);
}

