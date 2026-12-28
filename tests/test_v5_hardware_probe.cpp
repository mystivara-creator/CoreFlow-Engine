#include "coreflow/v5/hardware_probe.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <string>
#include <unistd.h>

using namespace coreflow::v5;
namespace fs = std::filesystem;

static void write_file(const fs::path& p, const std::string& content) {
    fs::create_directories(p.parent_path());
    std::ofstream out(p);
    assert(out.good());
    out << content;
}

int main() {
    char tpl[] = "/tmp/coreflow-v5-probe-XXXXXX";
    const char* created = ::mkdtemp(tpl);
    assert(created != nullptr);
    const fs::path root(created);
    const fs::path sys = root / "sys";
    const fs::path proc = root / "proc";

    write_file(proc / "sys/kernel/osrelease", "6.1.75-android14\n");
    write_file(sys / "devices/soc0/machine", "Snapdragon 8 Gen 3\n");
    write_file(proc / "meminfo", "MemTotal:       12288000 kB\nMemFree:        4096000 kB\n");
    write_file(sys / "block/zram0/disksize", "4294967296\n");

    // 3-cluster CPU topology
    write_file(sys / "devices/system/cpu/cpu0/cpu_capacity", "300\n");
    write_file(sys / "devices/system/cpu/cpu4/cpu_capacity", "700\n");
    write_file(sys / "devices/system/cpu/cpu7/cpu_capacity", "1024\n");

    const fs::path p0 = sys / "devices/system/cpu/cpufreq/policy0";
    write_file(p0 / "scaling_available_frequencies", "300000 800000 1500000 2000000\n");
    write_file(p0 / "scaling_governor", "walt\n");
    write_file(p0 / "related_cpus", "0-3\n");
    write_file(p0 / "walt/hispeed_freq", "1500000\n");
    write_file(p0 / "walt/hispeed_load", "90\n");

    const fs::path p4 = sys / "devices/system/cpu/cpufreq/policy4";
    write_file(p4 / "scaling_available_frequencies", "500000 1400000 2400000 2800000\n");
    write_file(p4 / "scaling_governor", "walt\n");
    write_file(p4 / "related_cpus", "4-6\n");
    write_file(p4 / "walt/hispeed_freq", "1400000\n");

    const fs::path p7 = sys / "devices/system/cpu/cpufreq/policy7";
    write_file(p7 / "scaling_available_frequencies", "600000 1800000 3000000 3300000\n");
    write_file(p7 / "scaling_governor", "walt\n");
    write_file(p7 / "related_cpus", "7\n");
    write_file(p7 / "walt/hispeed_freq", "1800000\n");

    // KGSL GPU
    const fs::path kgsl = sys / "class/kgsl/kgsl-3d0";
    write_file(kgsl / "gpu_model", "Adreno750\n");
    write_file(kgsl / "gpu_available_frequencies", "903000000 770000000 650000000 440000000 220000000\n");
    write_file(kgsl / "num_pwrlevels", "5\n");
    write_file(kgsl / "max_pwrlevel", "0\n");
    write_file(kgsl / "min_pwrlevel", "4\n");
    write_file(kgsl / "idle_timer", "80\n");
    write_file(kgsl / "gpu_busy_percentage", " 62 %\n");

    // Physical UFS block queue (must never touch iostats)
    const fs::path ufs_real = sys / "devices/platform/1d84000.ufshc/host0/block/sda";
    write_file(ufs_real / "queue/rotational", "0\n");
    write_file(ufs_real / "queue/read_ahead_kb", "512\n");
    write_file(ufs_real / "queue/nr_requests", "128\n");
    write_file(ufs_real / "queue/scheduler", "[mq-deadline] none\n");
    write_file(ufs_real / "queue/iostats", "1\n");
    fs::create_directories(sys / "class/block");
    fs::create_symlink(ufs_real, sys / "class/block/sda");

    // VM + MGLRU
    write_file(proc / "sys/vm/swappiness", "100\n");
    write_file(proc / "sys/vm/page-cluster", "3\n");
    write_file(sys / "kernel/mm/lru_gen/min_ttl_ms", "0\n");

    // Backlight & display refresh
    const fs::path bl = sys / "class/backlight/panel0";
    write_file(bl / "brightness", "500\n");
    write_file(bl / "max_brightness", "4095\n");
    write_file(sys / "class/drm/card0-DSI-1/modes", "1440x3200@120\n");

    // PSI
    write_file(proc / "pressure/cpu", "some avg10=12.50 avg60=8.00 avg300=4.00 total=100\n");

    HardwareProbe probe(sys.string(), proc.string());
    const HardwareTopology topo = probe.discover();

    assert(topo.soc_model == "Snapdragon 8 Gen 3");
    assert(topo.kernel_version == "6.1.75-android14");
    assert(topo.total_ram_bytes == 12288000ULL * 1024ULL);
    assert(topo.zram_active && topo.zram_bytes == 4294967296ULL);
    assert(topo.refresh_hz == 120U);
    assert(topo.cpu_clusters.size() == 3U);
    assert(topo.cpu_clusters[0].role == ClusterRole::Little);
    assert(topo.cpu_clusters[1].role == ClusterRole::Mid);
    assert(topo.cpu_clusters[2].role == ClusterRole::Big);
    assert(topo.gpu.available && topo.gpu.is_kgsl && topo.gpu.model == "Adreno750");
    assert(topo.gpu.kgsl_num_pwrlevels == 5U);
    assert(topo.primary_storage == StorageType::UFS);
    assert(topo.storage_queues.size() == 1U);
    assert(topo.storage_queues[0].baseline_read_ahead_kb == 512U);
    assert(!topo.vm.mglru_min_ttl_path.empty());
    assert(topo.vm.baseline_swappiness == 100U);

    assert(!probe.is_screen_off(topo));
    write_file(bl / "brightness", "0\n");
    assert(probe.is_screen_off(topo));

    const auto gpu_busy = probe.read_gpu_busy_pct(topo);
    assert(gpu_busy.has_value() && *gpu_busy == 62.0);
    const auto cpu_psi = probe.read_psi_avg10("cpu");
    assert(cpu_psi.has_value() && *cpu_psi == 12.5);

    // MediaTek GED GPU + OLED DRM DPMS / bl_power + sugov_ext custom governor probe
    {
        const fs::path mtk_sys = root / "mtk_sys";
        const fs::path mtk_proc = root / "mtk_proc";
        const fs::path mp0 = mtk_sys / "devices/system/cpu/cpufreq/policy0";
        write_file(mp0 / "scaling_available_frequencies", "400000 1200000 2000000\n");
        write_file(mp0 / "scaling_governor", "sugov_ext\n");
        write_file(mp0 / "sugov_ext/up_rate_limit_us", "500\n");
        write_file(mtk_sys / "module/ged/parameters/gpu_loading", "54 0 0\n");
        const fs::path oled_bl = mtk_sys / "class/backlight/panel0-backlight";
        write_file(oled_bl / "brightness", "120\n");
        write_file(oled_bl / "max_brightness", "4095\n");
        write_file(oled_bl / "bl_power", "0\n");
        const fs::path drm = mtk_sys / "class/drm/card0-DSI-1";
        write_file(drm / "status", "connected\n");
        write_file(drm / "dpms", "On\n");

        HardwareProbe mtk_probe(mtk_sys.string(), mtk_proc.string());
        const HardwareTopology mtk_topo = mtk_probe.discover();
        assert(mtk_topo.cpu_clusters.size() == 1U);
        assert(!mtk_topo.cpu_clusters[0].up_rate_limit_path.empty());
        assert(mtk_topo.gpu.available && mtk_topo.gpu.is_mtk_ged);
        const auto mtk_busy = mtk_probe.read_gpu_busy_pct(mtk_topo);
        assert(mtk_busy.has_value() && *mtk_busy == 54.0);
        assert(!mtk_probe.is_screen_off(mtk_topo));
        // OLED AOD / DPMS Off triggers ScreenOff even when brightness is non-zero
        write_file(drm / "dpms", "Off\n");
        assert(mtk_probe.is_screen_off(mtk_topo));
        write_file(drm / "dpms", "On\n");
        write_file(oled_bl / "bl_power", "4\n");
        assert(mtk_probe.is_screen_off(mtk_topo));
    }

    // Android cpuctl: the resolver's "most app processes" heuristic lands on `background`
    // (3 cached apps vs 1 visible app). The EAS cap target must still be the AOSP `top-app`
    // group and must never alias another managed cgroup node.
    {
        const fs::path cg_sys = root / "cg_sys";
        const fs::path cg_proc = root / "cg_proc";
        const fs::path cpuctl = root / "cpuctl";
        write_file(cg_proc / "self/mountinfo",
                   "41 30 0:42 / " + cpuctl.string() +
                       " rw,nosuid,nodev - cgroup cgroup rw,cpu,cpuacct\n");
        const auto make_group = [&](const char* name, const std::string& pids) {
            const fs::path g = cpuctl / name;
            write_file(g / "cpu.uclamp.min", "0.00\n");
            write_file(g / "cpu.uclamp.max", "max\n");
            write_file(g / "tasks", pids);
            write_file(g / "cgroup.procs", pids);
        };
        make_group("top-app", "501\n");
        make_group("foreground", "");
        make_group("system-background", "");
        make_group("background", "601\n602\n603\n");
        for (const int pid : {501, 601, 602, 603}) {
            const std::string id = std::to_string(pid);
            const char* grp = pid == 501 ? "top-app" : "background";
            write_file(cg_proc / id / "status",
                       "Name:\tapp\nUid:\t10200\t10200\t10200\t10200\nTgid:\t" + id + "\n");
            write_file(cg_proc / id / "oom_score_adj", pid == 501 ? "0\n" : "900\n");
            write_file(cg_proc / id / "cgroup", std::string("7:cpu,cpuacct:/") + grp + "\n");
        }
        HardwareProbe cg_probe(cg_sys.string(), cg_proc.string());
        const HardwareTopology cg_topo = cg_probe.discover();
        assert(fs::path(cg_topo.cgroups.top_app_dir).filename() == "top-app");
        assert(fs::path(cg_topo.cgroups.top_app_procs_path).parent_path().filename() ==
               "top-app");
        assert(fs::path(cg_topo.cgroups.top_app_uclamp_max_path).parent_path().filename() ==
               "top-app");
        assert(fs::path(cg_topo.cgroups.foreground_uclamp_max_path).parent_path().filename() ==
               "foreground");
        assert(fs::path(cg_topo.cgroups.system_background_uclamp_max_path).parent_path().filename() ==
               "system-background");
        assert(fs::path(cg_topo.cgroups.background_uclamp_max_path).parent_path().filename() ==
               "background");
        assert(cg_topo.cgroups.top_app_uclamp_max_path != cg_topo.cgroups.background_uclamp_max_path);
    }

    // 4. Display refresh_hz discovery for Qualcomm/HyperOS DRM formats (p120, p-120, 120Hz)
    //    and live dynamic_fps leaf that starts at 0 at boot then transitions to 120Hz.
    {
        const fs::path disp_root = root / "disp_test";
        const fs::path dsys = disp_root / "sys";
        const fs::path dproc = disp_root / "proc";
        fs::create_directories(dproc);
        write_file(dsys / "class/drm/card0-DSI-1/status", "connected\n");
        write_file(dsys / "class/drm/card0-DSI-1/modes", "1220x2712p120\n1220x2712p60\n");
        write_file(dsys / "class/mi_display/disp-DSI-0/dynamic_fps", "0\n");
        HardwareProbe dprobe(dsys.string(), dproc.string());
        const HardwareTopology dtopo = dprobe.discover();
        assert(dtopo.refresh_hz == 120U);
        assert(!dtopo.refresh_rate_paths.empty());
        // Live dynamic_fps updates from 0 -> 120 after display wakes up
        write_file(dsys / "class/mi_display/disp-DSI-0/dynamic_fps", "120\n");
        const auto live_hz = dprobe.read_live_refresh_hz(dtopo);
        assert(live_hz.has_value() && *live_hz == 120U);
    }

    // 5. Umbrella Kernel detection:
    //    5a) Stock kernel must remain fail-closed (not detected).
    assert(!topo.umbrella.detected);
    assert(topo.umbrella.source == "none");
    assert(topo.umbrella.schema_version == 0U);

    //    5b) Primary sysfs capability contract v1 (/sys/kernel/umbrella/{version,capabilities})
    {
        const fs::path umb_root = root / "umbrella_sysfs";
        const fs::path usys = umb_root / "sys";
        const fs::path uproc = umb_root / "proc";
        write_file(uproc / "sys/kernel/osrelease", "6.6.144-Umbrella-Mystivara\n");
        write_file(uproc / "version",
                   "Linux version 6.6.144-Umbrella-Mystivara (Umbrella@Mystivara) #1 SMP PREEMPT\n");
        write_file(usys / "kernel/umbrella/version", "1\n");
        write_file(usys / "kernel/umbrella/capabilities",
                   "schema_version=1\n"
                   "kernel_provider=umbrella\n"
                   "kmi_safe=1\n"
                   "uclamp_task=1\n"
                   "uclamp_task_group=1\n"
                   "schedstats=1\n"
                   "psi=1\n"
                   "lru_gen=1\n"
                   "tcp_bbr=1\n"
                   "ufs_hcd=1\n"
                   "zram_writeback=1\n"
                   "bypass_charging_gki=0\n"
                   "frame_p99_native_gki=0\n"
                   "memory_bus_devfreq_gki=0\n");

        HardwareProbe uprobe(usys.string(), uproc.string());
        const HardwareTopology utopo = uprobe.discover();
        assert(utopo.umbrella.detected);
        assert(utopo.umbrella.source == "sysfs");
        assert(utopo.umbrella.schema_version == 1U);
        assert(utopo.umbrella.kernel_provider == "umbrella");
        assert(utopo.umbrella.kmi_safe);
        assert(utopo.umbrella.uclamp_task);
        assert(utopo.umbrella.uclamp_task_group);
        assert(utopo.umbrella.schedstats);
        assert(utopo.umbrella.psi);
        assert(utopo.umbrella.lru_gen);
        assert(utopo.umbrella.tcp_bbr);
        assert(utopo.umbrella.ufs_hcd);
        assert(utopo.umbrella.zram_writeback);
        assert(!utopo.umbrella.bypass_charging_gki);
        assert(!utopo.umbrella.frame_p99_native_gki);
        assert(!utopo.umbrella.memory_bus_devfreq_gki);
    }

    //    5c) Secondary identity fallback (osrelease / /proc/version without sysfs node)
    {
        const fs::path umb_id_root = root / "umbrella_identity";
        const fs::path usys = umb_id_root / "sys";
        const fs::path uproc = umb_id_root / "proc";
        fs::create_directories(usys);
        write_file(uproc / "sys/kernel/osrelease", "6.6.144-Umbrella-Mystivara\n");
        write_file(uproc / "version",
                   "Linux version 6.6.144-Umbrella-Mystivara (Umbrella@Mystivara) #1 SMP PREEMPT\n");

        HardwareProbe uprobe(usys.string(), uproc.string());
        const HardwareTopology utopo = uprobe.discover();
        assert(utopo.umbrella.detected);
        assert(utopo.umbrella.source == "proc_version");
        assert(utopo.umbrella.schema_version == 0U);
        assert(utopo.umbrella.kernel_provider == "umbrella");
        // Fail-closed: capability flags remain false without sysfs contract
        assert(!utopo.umbrella.kmi_safe);
        assert(!utopo.umbrella.tcp_bbr);
    }

    //    5d) Malformed/zero sysfs version without provider must remain fail-closed
    {
        const fs::path bad_root = root / "umbrella_malformed";
        const fs::path bsys = bad_root / "sys";
        const fs::path bproc = bad_root / "proc";
        write_file(bproc / "sys/kernel/osrelease", "6.6.118-android15-8\n");
        write_file(bsys / "kernel/umbrella/version", "0\n");
        write_file(bsys / "kernel/umbrella/capabilities", "kmi_safe=1\n");

        HardwareProbe bprobe(bsys.string(), bproc.string());
        const HardwareTopology btopo = bprobe.discover();
        assert(!btopo.umbrella.detected);
        assert(btopo.umbrella.source == "none");
        assert(!btopo.umbrella.kmi_safe);
    }

    // 6. Multi-SoC fairness: Exynos/Tensor (sched_pixel rate_limit_us, Mali/Xclipse devfreq min_freq, MIF/INT/DSU bus)
    //    and MediaTek (dvfsrc bus + gpu_min_clock/gpu_max_clock)
    {
        const fs::path ex_root = root / "exynos_tensor";
        const fs::path esys = ex_root / "sys";
        const fs::path eproc = ex_root / "proc";
        const fs::path ep0 = esys / "devices/system/cpu/cpufreq/policy0";
        write_file(ep0 / "scaling_available_frequencies", "500000 1200000 2000000\n");
        write_file(ep0 / "scaling_governor", "sched_pixel\n");
        write_file(ep0 / "sched_pixel/rate_limit_us", "2000\n");
        const fs::path mali_df = esys / "class/devfreq/1c500000.mali";
        write_file(mali_df / "name", "mali-g715\n");
        write_file(mali_df / "available_frequencies", "200000000 400000000 650000000 850000000\n");
        write_file(mali_df / "max_freq", "850000000\n");
        write_file(mali_df / "min_freq", "200000000\n");
        write_file(mali_df / "utilization", "42\n");
        const fs::path mif_df = esys / "class/devfreq/17000010.devfreq_mif";
        write_file(mif_df / "available_frequencies", "421000 845000 1539000 3172000\n");
        write_file(mif_df / "min_freq", "421000\n");
        const fs::path dsu_df = esys / "class/devfreq/devfreq_dsu";
        write_file(dsu_df / "available_frequencies", "600000 1200000 1800000\n");
        write_file(dsu_df / "min_freq", "600000\n");
        const fs::path dvfsrc_df = esys / "class/devfreq/mtk-dvfsrc-devfreq";
        write_file(dvfsrc_df / "available_frequencies", "1866000 3200000 4266000\n");
        write_file(dvfsrc_df / "min_freq", "1866000\n");

        HardwareProbe eprobe(esys.string(), eproc.string());
        const HardwareTopology etopo = eprobe.discover();
        assert(etopo.cpu_clusters.size() == 1U);
        assert(etopo.cpu_clusters[0].governor == "sched_pixel");
        assert(!etopo.cpu_clusters[0].rate_limit_path.empty());
        assert(etopo.gpu.available && !etopo.gpu.is_kgsl);
        assert(!etopo.gpu.devfreq_max_freq_path.empty());
        assert(!etopo.gpu.devfreq_min_freq_path.empty());
        assert(etopo.memory_bus_nodes.size() == 3U);
    }

    // 7. MediaTek Mali devfreq (e.g. MT6769 13040000.mali) without devfreq-local load/utilization
    //    must still attach GED gpu_utilization busy sensor while preserving devfreq OPPs.
    {
        const fs::path mtk_root = root / "mtk_mali_ged_hybrid";
        const fs::path msys = mtk_root / "sys";
        const fs::path mproc = mtk_root / "proc";
        fs::create_directories(mproc);
        const fs::path mali_df = msys / "class/devfreq/13040000.mali";
        write_file(mali_df / "available_frequencies", "300000000 500000000 750000000 1000000000\n");
        write_file(mali_df / "max_freq", "1000000000\n");
        write_file(mali_df / "min_freq", "300000000\n");
        write_file(msys / "kernel/ged/hal/gpu_utilization", "63 37 0\n");

        HardwareProbe mprobe(msys.string(), mproc.string());
        const HardwareTopology mtopo = mprobe.discover();
        assert(mtopo.gpu.available);
        assert(!mtopo.gpu.is_kgsl);
        assert(mtopo.gpu.is_mtk_ged);
        assert(mtopo.gpu.model == "13040000.mali");
        assert(mtopo.gpu.devfreq_opps_hz.size() == 4U);
        assert(!mtopo.gpu.busy_path.empty());
        const auto busy = mprobe.read_gpu_busy_pct(mtopo);
        assert(busy.has_value() && std::abs(*busy - 63.0) < 0.1);
    }

    // 8. Read-only CPUIdle topology discovery (driver, governor, C-state count)
    {
        const fs::path idle_root = root / "cpuidle_test";
        const fs::path isys = idle_root / "sys";
        const fs::path iproc = idle_root / "proc";
        fs::create_directories(iproc);
        write_file(isys / "devices/system/cpu/cpuidle/current_driver", "psci_idle\n");
        write_file(isys / "devices/system/cpu/cpuidle/current_governor", "menu\n");
        write_file(isys / "devices/system/cpu/cpu0/cpuidle/state0/name", "WFI\n");
        write_file(isys / "devices/system/cpu/cpu0/cpuidle/state1/name", "cpu-sleep\n");
        write_file(isys / "devices/system/cpu/cpu0/cpuidle/state2/name", "cluster-sleep\n");

        HardwareProbe iprobe(isys.string(), iproc.string());
        const HardwareTopology itopo = iprobe.discover();
        assert(itopo.cpuidle.driver == "psci_idle");
        assert(itopo.cpuidle.governor == "menu");
        assert(itopo.cpuidle.state_count == 3U);
    }

    // 9. Qualcomm SM6475 / PARROTPRO bus_dcvs DDR, LLCC & L3 memory bus discovery
    {
        const fs::path dcvs_root = root / "qcom_bus_dcvs";
        const fs::path dsys = dcvs_root / "sys";
        const fs::path dproc = dcvs_root / "proc";
        fs::create_directories(dproc);

        const fs::path ddr = dsys / "devices/system/cpu/bus_dcvs/DDR";
        write_file(ddr / "available_frequencies", "547000 768000 1017000 1555000 2092000\n");
        write_file(ddr / "soc:qcom,memlat:ddr:silver/min_freq", "547000\n");
        write_file(ddr / "thermal_ddr/min_freq", "547000\n");

        const fs::path llcc = dsys / "devices/system/cpu/bus_dcvs/LLCC";
        write_file(llcc / "available_frequencies", "300000 600000 806400 1065600\n");
        write_file(llcc / "min_freq", "300000\n");

        const fs::path l3 = dsys / "devices/system/cpu/bus_dcvs/L3";
        write_file(l3 / "available_frequencies", "307200 556800 940800 1420800\n");
        write_file(l3 / "soc:qcom,memlat:l3:gold/min_freq", "307200\n");

        // Binary / zero-baseline DDRQOS domain must be skipped
        const fs::path ddrqos = dsys / "devices/system/cpu/bus_dcvs/DDRQOS";
        write_file(ddrqos / "available_frequencies", "0 1\n");
        write_file(ddrqos / "soc:qcom,memlat:ddrqos:gold/min_freq", "0\n");

        HardwareProbe qprobe(dsys.string(), dproc.string());
        const HardwareTopology qtopo = qprobe.discover();
        assert(qtopo.memory_bus_nodes.size() == 3U);
        bool saw_ddr = false;
        bool saw_llcc = false;
        bool saw_l3 = false;
        for (const auto& b : qtopo.memory_bus_nodes) {
            if (b.name == "bus_dcvs/DDR/soc:qcom,memlat:ddr:silver") {
                assert(b.opps_hz.size() == 5U && b.opps_hz.front() == 547000U);
                saw_ddr = true;
            } else if (b.name == "bus_dcvs/LLCC") {
                assert(b.opps_hz.size() == 4U && b.opps_hz.front() == 300000U);
                saw_llcc = true;
            } else if (b.name == "bus_dcvs/L3/soc:qcom,memlat:l3:gold") {
                assert(b.opps_hz.size() == 4U && b.opps_hz.front() == 307200U);
                saw_l3 = true;
            }
        }
        assert(saw_ddr && saw_llcc && saw_l3);
    }

    fs::remove_all(root);
    std::cout << "v5 HardwareProbe tests passed\n";
    return 0;
}
