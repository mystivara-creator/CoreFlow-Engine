#include "coreflow/baseline_store.hpp"
#include "coreflow/v5/thermal_envelope_actuator.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <string>
#include <unistd.h>

using namespace coreflow;
using namespace coreflow::v5;
namespace fs = std::filesystem;

static void write_file(const fs::path& p, const std::string& content) {
    fs::create_directories(p.parent_path());
    std::ofstream out(p);
    assert(out.good());
    out << content;
}

static std::string read_file(const fs::path& p) {
    std::ifstream in(p);
    std::string line;
    std::getline(in, line);
    return line;
}

int main() {
    char tpl[] = "/tmp/coreflow-v5-env-XXXXXX";
    const char* created = ::mkdtemp(tpl);
    assert(created != nullptr);
    const fs::path root(created);
    assert(::setenv("COREFLOW_TEST_STATE_DIR", root.c_str(), 1) == 0);

    auto& baseline = BaselineStore::instance();
    baseline.reinitialize();
    assert(baseline.recover_pending());

    HardwareTopology topo{};
    topo.refresh_hz = 120U;

    const fs::path hispeed = root / "cpu/hispeed_freq";
    const fs::path hispeed_load = root / "cpu/hispeed_load";
    const fs::path up_rate = root / "cpu/up_rate_limit_us";
    const fs::path down_rate = root / "cpu/down_rate_limit_us";
    const fs::path gpu_idle = root / "gpu/idle_timer";
    const fs::path kgsl_max = root / "gpu/max_pwrlevel";
    const fs::path kgsl_min = root / "gpu/min_pwrlevel";
    write_file(hispeed, "1800000\n");
    write_file(hispeed_load, "90\n");
    write_file(up_rate, "0\n");
    write_file(down_rate, "0\n");
    write_file(gpu_idle, "80\n");
    write_file(kgsl_max, "0\n");
    write_file(kgsl_min, "5\n");

    CpuClusterInfo big{};
    big.role = ClusterRole::Big;
    big.governor = "walt";
    big.opps_khz = {600000, 1000000, 1400000, 1800000, 2200000, 2600000};
    big.hispeed_freq_path = hispeed.string();
    big.hispeed_load_path = hispeed_load.string();
    big.up_rate_limit_path = up_rate.string();
    big.down_rate_limit_path = down_rate.string();
    big.baseline_up_rate_limit_us = 0U;
    big.has_baseline_up_rate_limit = true;
    big.baseline_down_rate_limit_us = 0U;
    big.has_baseline_down_rate_limit = true;
    topo.cpu_clusters.push_back(big);

    topo.gpu.available = true;
    topo.gpu.is_kgsl = true;
    topo.gpu.kgsl_num_pwrlevels = 7U;
    topo.gpu.idle_timer_path = gpu_idle.string();
    topo.gpu.kgsl_max_pwrlevel_path = kgsl_max.string();
    topo.gpu.kgsl_min_pwrlevel_path = kgsl_min.string();

    ThermalEnvelopeActuator act(baseline);

    // 1. Gaming at full capacity scale -> high hispeed (below max OPP), responsive hispeed_load, fast KGSL max_pwrlevel (0), WALT 0 us preserved
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, {20.0, 70.0});
    const uint64_t gaming_hispeed = std::stoull(read_file(hispeed));
    const uint64_t gaming_load = std::stoull(read_file(hispeed_load));
    const uint64_t gaming_kgsl_max = std::stoull(read_file(kgsl_max));
    assert(gaming_hispeed >= 2200000U && gaming_hispeed < 2600000U);
    assert(gaming_load >= 70U && gaming_load <= 80U);
    assert(gaming_kgsl_max == 0U);
    assert(read_file(up_rate) == "0");
    assert(read_file(down_rate) == "0");

    // 1b. Release-on-Calm: cool Efficiency restores all CPU/GPU nodes cleanly to OEM baseline (zero lingering mutations)
    act.apply(topo, ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, {5.0, 15.0});
    assert(act.stats().managed_nodes == 0U);
    assert(read_file(hispeed) == "1800000");
    assert(read_file(kgsl_max) == "0");
    assert(read_file(kgsl_min) == "5");

    // 1c. Unconditional Release-on-Calm in EFFICIENCY even while cooling (scale = 0.91 < 0.95, !thermal_guard)
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, {20.0, 70.0});
    assert(std::stoull(read_file(hispeed)) >= 2200000U);
    act.apply(topo, ContextMode::Efficiency, PerformanceProfile::Balanced, 0.91, false, true, {8.0, 0.0});
    assert(act.stats().managed_nodes == 0U);
    assert(read_file(hispeed) == "1800000");
    assert(read_file(hispeed_load) == "90");
    assert(read_file(up_rate) == "0");
    assert(read_file(kgsl_min) == "5");

    // 2. PID capacity_scale drop + thermal_guard smoothly lowers hispeed, raises hispeed_load, and raises KGSL ceiling index (slower/cooler)
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 0.55, true, true, {10.0, 50.0});
    const uint64_t hot_hispeed = std::stoull(read_file(hispeed));
    const uint64_t hot_load = std::stoull(read_file(hispeed_load));
    const uint64_t hot_kgsl_max = std::stoull(read_file(kgsl_max));
    const uint64_t hot_kgsl_min = std::stoull(read_file(kgsl_min));
    assert(hot_hispeed < gaming_hispeed);
    assert(hot_load > gaming_load);
    assert(hot_kgsl_max > gaming_kgsl_max);
    assert(hot_kgsl_max <= hot_kgsl_min);

    // 3. OEM contention on hispeed_freq yields during 30s cooldown, then recovers once OEM settles
    write_file(hispeed, "600000\n");
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, {20.0, 70.0}, 1000);
    assert(read_file(hispeed) == "600000");
    assert(act.stats().contended_nodes == 1U);
    assert(act.contended_paths().size() == 1U);
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, {20.0, 70.0}, 15000);
    assert(read_file(hispeed) == "600000");
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, {20.0, 70.0}, 35000);
    assert(std::stoull(read_file(hispeed)) >= 2200000U);
    assert(act.stats().contended_nodes == 0U);

    // 4. Excluded app restores OEM baseline cleanly (hispeed restores to the OEM-adopted 600000)
    act.apply(topo, ContextMode::Excluded, PerformanceProfile::Gaming, 1.0, false, true, {}, 36000);
    assert(read_file(hispeed) == "600000");
    assert(read_file(hispeed_load) == "90");
    assert(read_file(kgsl_max) == "0");
    assert(read_file(kgsl_min) == "5");

    // 5. Pillar 2: Coupled Rendering <-> Scheduler Responsiveness & Headroom <-> Thermal Step-Down Lead
    topo.cpu_clusters[0].governor = "schedutil";
    topo.cpu_clusters[0].baseline_up_rate_limit_us = 2000U;
    write_file(up_rate, "2000\n");
    write_file(hispeed, "1800000\n");
    baseline.reinitialize();
    assert(baseline.recover_pending());
    act.reset_contention();

    // Neutral scheduler responsiveness (1.0) vs high render-pressure coupled responsiveness (0.70)
    // and thermal_stepdown_lead (0.14) pulling ceiling down earlier at scale=0.75
    EnvelopeTelemetry tel_neutral{15.0, 40.0, 0.25, false, 1.0, 0.0};
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 0.75, false, true, tel_neutral, 40000);
    const uint64_t up_neutral = std::stoull(read_file(up_rate));
    const uint64_t hispeed_no_lead = std::stoull(read_file(hispeed));

    EnvelopeTelemetry tel_coupled{15.0, 40.0, 0.92, false, 0.70, 0.14};
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 0.75, false, true, tel_coupled, 41000);
    const uint64_t up_tightened = std::stoull(read_file(up_rate));
    const uint64_t hispeed_early_lead = std::stoull(read_file(hispeed));
    assert(up_tightened < up_neutral);
    assert(hispeed_early_lead < hispeed_no_lead);

    // 6. Proactive 38 C Cool-Glide: warm Interactive (scale=0.78) must NEVER boost Big-cluster
    //    hispeed_freq above captured OEM factory baseline (reproducing PARROTPRO 1190000 kHz).
    write_file(hispeed, "1190000\n");
    baseline.reinitialize();
    assert(baseline.recover_pending());
    act.reset_contention();
    topo.cpu_clusters[0].opps_khz = {691200, 960000, 1190000, 1497600, 1900800, 2400000};
    topo.cpu_clusters[0].capacity = 1024U;
    act.apply(topo, ContextMode::Interactive, PerformanceProfile::Balanced, 0.78, false, true, {10.0, 20.0, 0.16}, 43000);
    const uint64_t warm_interactive_hispeed = std::stoull(read_file(hispeed));
    assert(warm_interactive_hispeed <= 1190000U);

    // 7. Hands-off passive video playback while warm (scale=0.80) releases boosted nodes so playback cools smoothly
    act.apply(topo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, {20.0, 70.0}, 43500);
    assert(act.stats().managed_nodes > 0U);
    act.apply(topo, ContextMode::Interactive, PerformanceProfile::Balanced, 0.80, false, true, {8.0, 18.0, 0.16, true}, 43800);
    assert(act.stats().managed_nodes == 0U);
    assert(read_file(hispeed) == "1190000");

    // 8. Multi-Cgroup EAS Thermal-Power Pacing (top-app, foreground, system-background):
    //    Reproduces warm PARROTPRO (battery 40C, scale=0.73), verifying real multi-cgroup capping,
    //    LaunchBurst/jank instant lift to OEM max, warm-calm capping with boosted-node rollback,
    //    and clean Release-on-Calm once cool.
    const fs::path ta_uclamp = root / "cg/top-app/cpu.uclamp.max";
    const fs::path fg_uclamp = root / "cg/foreground/cpu.uclamp.max";
    const fs::path sbg_uclamp = root / "cg/system-background/cpu.uclamp.max";
    write_file(ta_uclamp, "max\n");
    write_file(fg_uclamp, "max\n");
    write_file(sbg_uclamp, "max\n");
    topo.little_capacity = 384U;
    topo.cgroups.top_app_uclamp_max_path = ta_uclamp.string();
    topo.cgroups.foreground_uclamp_max_path = fg_uclamp.string();
    topo.cgroups.system_background_uclamp_max_path = sbg_uclamp.string();
    topo.cgroups.uclamp_uses_percent = true;

    // 8a. Warm Interactive (scale=0.73, jank-free) -> all 3 cgroups capped smoothly below voltage knee
    EnvelopeTelemetry warm_tel{10.0, 20.0, 0.20, false, 1.0, 0.0, 0.0, false};
    act.apply(topo, ContextMode::Interactive, PerformanceProfile::Balanced, 0.73, false, true, warm_tel, 45000);
    assert(read_file(ta_uclamp) != "max");
    assert(read_file(fg_uclamp) != "max");
    assert(read_file(sbg_uclamp) != "max");
    const double warm_ta = std::stod(read_file(ta_uclamp));
    const double warm_fg = std::stod(read_file(fg_uclamp));
    const double warm_sbg = std::stod(read_file(sbg_uclamp));
    assert(warm_ta >= 70.0 && warm_ta <= 82.0);
    assert(warm_fg >= 65.0 && warm_fg <= 78.0);
    assert(warm_sbg >= 48.0 && warm_sbg <= 58.0);
    assert(act.stats().eas_top_app_cap_pct < 100U);
    assert(act.stats().eas_capped_groups == 3U);

    // 8b. Warm Efficiency (scale=0.73) -> boosted CPU governor nodes release to OEM baseline,
    //     while EAS cgroups stay capped deeper to genuinely shed Watts while reading/idling
    act.apply(topo, ContextMode::Efficiency, PerformanceProfile::Balanced, 0.73, false, true, warm_tel, 46000);
    assert(read_file(hispeed) == "1190000");
    const double calm_warm_ta = std::stod(read_file(ta_uclamp));
    assert(calm_warm_ta < warm_ta && calm_warm_ta >= 55.0 && calm_warm_ta <= 68.0);
    assert(act.stats().eas_capped_groups == 3U);

    // 8c. LaunchBurst while warm (no thermal_guard) -> top-app lifts immediately to OEM "max"
    act.apply(topo, ContextMode::LaunchBurst, PerformanceProfile::Balanced, 0.73, false, true, warm_tel, 47000);
    assert(read_file(ta_uclamp) == "max");
    assert(act.stats().eas_top_app_cap_pct == 100U);
    assert(read_file(sbg_uclamp) != "max");

    // 8d. Active jank >= 3% while warm Interactive -> top-app lifts immediately to OEM "max"
    act.apply(topo, ContextMode::Interactive, PerformanceProfile::Balanced, 0.73, false, true, warm_tel, 48000);
    assert(read_file(ta_uclamp) != "max");
    EnvelopeTelemetry jank_tel = warm_tel;
    jank_tel.jank_ratio = 0.05;
    act.apply(topo, ContextMode::Interactive, PerformanceProfile::Balanced, 0.73, false, true, jank_tel, 49000);
    assert(read_file(ta_uclamp) == "max");
    assert(act.stats().eas_top_app_cap_pct == 100U);

    // 9. WALT 0 us up_rate_limit_us cleanup: thermal_guard uses meaningful >= 3000 us rate-limit,
    //    and clearing thermal_guard rolls up_rate_limit_us back to OEM "0" (no stale 909 us artifact)
    topo.cpu_clusters[0].governor = "walt";
    topo.cpu_clusters[0].baseline_up_rate_limit_us = 0U;
    topo.cpu_clusters[0].has_baseline_up_rate_limit = true;
    write_file(up_rate, "0\n");
    baseline.reinitialize();
    assert(baseline.recover_pending());
    act.reset_contention();
    act.apply(topo, ContextMode::Interactive, PerformanceProfile::Balanced, 0.65, true, true, warm_tel, 50000);
    assert(std::stoull(read_file(up_rate)) >= 3000U);
    act.apply(topo, ContextMode::Interactive, PerformanceProfile::Balanced, 0.75, false, true, warm_tel, 51000);
    assert(read_file(up_rate) == "0");

    // Final cool Release-on-Calm -> ALL nodes including EAS cgroups restore cleanly to OEM baseline
    act.apply(topo, ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, {}, 52000);
    assert(read_file(ta_uclamp) == "max");
    assert(read_file(fg_uclamp) == "max");
    assert(read_file(sbg_uclamp) == "max");
    assert(act.stats().eas_top_app_cap_pct == 100U);
    assert(act.stats().eas_capped_groups == 0U);
    assert(!baseline.has_active_mutations());

    // Multi-SoC parity: Exynos/Tensor sched_pixel unified rate_limit_us + Mali/devfreq GPU min_freq floor in cool Gaming
    {
        const fs::path rate_limit = root / "cpu0/sched_pixel/rate_limit_us";
        const fs::path gpu_min = root / "gpu/min_freq";
        const fs::path gpu_max = root / "gpu/max_freq";
        write_file(rate_limit, "2000\n");
        write_file(gpu_min, "200000000\n");
        write_file(gpu_max, "850000000\n");

        HardwareTopology mtopo{};
        mtopo.refresh_hz = 60;
        CpuClusterInfo c{};
        c.governor = "sched_pixel";
        c.role = ClusterRole::Big;
        c.capacity = 1024;
        c.opps_khz = {600000, 1400000, 2400000};
        c.rate_limit_path = rate_limit.string();
        mtopo.cpu_clusters.push_back(c);
        mtopo.gpu.available = true;
        mtopo.gpu.is_kgsl = false;
        mtopo.gpu.devfreq_opps_hz = {200000000, 400000000, 650000000, 850000000};
        mtopo.gpu.devfreq_max_freq_path = gpu_max.string();
        mtopo.gpu.devfreq_min_freq_path = gpu_min.string();

        EnvelopeTelemetry heavy_gpu{};
        heavy_gpu.gpu_busy_pct = 82.0;
        act.apply(mtopo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, heavy_gpu, 60000);
        assert(std::stoull(read_file(rate_limit)) < 2000U);
        assert(std::stoull(read_file(gpu_min)) > 200000000U);
        // When warm (scale < 0.90) or calm, devfreq GPU min_freq immediately rolls back to OEM baseline
        act.apply(mtopo, ContextMode::Gaming, PerformanceProfile::Gaming, 0.80, false, true, heavy_gpu, 65000);
        assert(read_file(gpu_min) == "200000000");
        act.apply(mtopo, ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, {}, 70000);
        assert(read_file(rate_limit) == "2000");
        assert(read_file(gpu_min) == "200000000");
        assert(read_file(gpu_max) == "850000000");
    }

    // 10. Titik #2 Governor-Change Instant Re-Bind & Stale-Path Pruning:
    //     When scaling_governor switches (e.g. sugov_ext -> schedutil), the kernel deletes the old
    //     governor sysfs subdirectory. on_governor_changed() must prune vanished paths with zero
    //     ENOENT or false contention, and immediately bind to the new governor's tunable path.
    {
        const fs::path sugov_dir = root / "cpufreq/policy0/sugov_ext";
        const fs::path sugov_hs = sugov_dir / "hispeed_freq";
        const fs::path sugov_up = sugov_dir / "up_rate_limit_us";
        write_file(sugov_hs, "1200000\n");
        write_file(sugov_up, "500\n");

        HardwareTopology gtopo{};
        gtopo.refresh_hz = 60;
        CpuClusterInfo gc{};
        gc.governor = "sugov_ext";
        gc.role = ClusterRole::Big;
        gc.capacity = 1024;
        gc.opps_khz = {600000, 1200000, 2000000};
        gc.hispeed_freq_path = sugov_hs.string();
        gc.up_rate_limit_path = sugov_up.string();
        gtopo.cpu_clusters.push_back(gc);

        act.reset_contention();
        act.apply(gtopo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, {}, 80000);
        assert(act.stats().managed_nodes >= 2U);
        assert(act.stats().contended_nodes == 0U);

        // Simulate kernel destroying cpufreq/policy0/sugov_ext and creating cpufreq/policy0/schedutil
        fs::remove_all(sugov_dir);
        const fs::path sched_rate = root / "cpufreq/policy0/schedutil/rate_limit_us";
        write_file(sched_rate, "2000\n");
        gtopo.cpu_clusters[0].governor = "schedutil";
        gtopo.cpu_clusters[0].hispeed_freq_path.clear();
        gtopo.cpu_clusters[0].up_rate_limit_path.clear();
        gtopo.cpu_clusters[0].rate_limit_path = sched_rate.string();

        act.on_governor_changed(gtopo);
        assert(act.stats().managed_nodes == 0U);
        assert(act.stats().contended_nodes == 0U);

        // Next apply cleanly binds to the new schedutil/rate_limit_us tunable!
        act.apply(gtopo, ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, {}, 81000);
        assert(std::stoull(read_file(sched_rate)) < 2000U);
        assert(act.stats().contended_nodes == 0U);
        act.apply(gtopo, ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, {}, 82000);
        assert(read_file(sched_rate) == "2000");
        assert(!baseline.has_active_mutations());
    }

    // 11. PARROTPRO v6.2.5 field regression: during THERMAL_GUARD, hispeed_freq MUST NEVER be raised
    //     above OEM factory value (e.g. factory 1190000 kHz vs OPP table entry 1344000 kHz)!
    {
        const fs::path walt_dir = root / "cpufreq/policy4/walt";
        const fs::path walt_hs = walt_dir / "hispeed_freq";
        write_file(walt_hs, "1190000\n");

        HardwareTopology ptopo{};
        ptopo.refresh_hz = 60;
        CpuClusterInfo big{};
        big.governor = "walt";
        big.role = ClusterRole::Big;
        big.capacity = 1024;
        // Simulate PARROTPRO policy4 OPP table where 25% tier picks 1344000 > OEM factory 1190000
        big.opps_khz = {691200, 1344000, 1651200, 1900800, 2400000};
        big.hispeed_freq_path = walt_hs.string();
        ptopo.cpu_clusters.push_back(big);

        act.reset_contention();
        act.apply(ptopo, ContextMode::Efficiency, PerformanceProfile::Balanced, 0.56, true, true, {}, 90000);
        assert(std::stoull(read_file(walt_hs)) <= 1190000U);
        act.apply(ptopo, ContextMode::Excluded, PerformanceProfile::Balanced, 1.0, false, false, {}, 91000);
        assert(read_file(walt_hs) == "1190000");
        assert(!baseline.has_active_mutations());
    }

    // 12. Law 3 Marginal FPS-per-Watt Water-Filling: gpu_headroom_scale modulates KGSL & devfreq GPU
    //     ceilings smoothly during warm non-guard pacing, and stays strictly neutral under thermal_guard.
    {
        const fs::path wf_gpu_max = root / "wf_gpu/max_freq";
        write_file(wf_gpu_max, "900000000\n");

        HardwareTopology wftopo{};
        wftopo.refresh_hz = 60;
        wftopo.gpu.available = true;
        wftopo.gpu.is_kgsl = false;
        wftopo.gpu.devfreq_opps_hz = {250000000, 350000000, 450000000, 550000000, 650000000, 750000000, 825000000, 900000000};
        wftopo.gpu.devfreq_max_freq_path = wf_gpu_max.string();

        // Neutral warm Gaming (scale=0.72, gpu_headroom_scale=1.0)
        EnvelopeTelemetry neutral_tel{};
        neutral_tel.gpu_busy_pct = 80.0;
        neutral_tel.gpu_headroom_scale = 1.0;
        act.apply(wftopo, ContextMode::Gaming, PerformanceProfile::Balanced, 0.72, false, true, neutral_tel, 95000);
        const uint64_t neutral_hz = std::stoull(read_file(wf_gpu_max));

        // GPU-bound water-filling (gpu_headroom_scale=1.12 -> shifts CPU watts into GPU ceiling)
        EnvelopeTelemetry gpu_boost_tel = neutral_tel;
        gpu_boost_tel.gpu_headroom_scale = 1.12;
        act.apply(wftopo, ContextMode::Gaming, PerformanceProfile::Balanced, 0.72, false, true, gpu_boost_tel, 96000);
        const uint64_t boosted_hz = std::stoull(read_file(wf_gpu_max));
        assert(boosted_hz > neutral_hz);

        // CPU draw-call water-filling (gpu_headroom_scale=0.85 -> trims excess GPU watts for CPU)
        EnvelopeTelemetry gpu_trim_tel = neutral_tel;
        gpu_trim_tel.gpu_headroom_scale = 0.85;
        act.apply(wftopo, ContextMode::Gaming, PerformanceProfile::Balanced, 0.72, false, true, gpu_trim_tel, 97000);
        const uint64_t trimmed_hz = std::stoull(read_file(wf_gpu_max));
        assert(trimmed_hz < neutral_hz);

        // Safety invariant: under thermal_guard=true, gpu_headroom_scale > 1.0 MUST NEVER lift GPU ceiling!
        act.apply(wftopo, ContextMode::Gaming, PerformanceProfile::Balanced, 0.65, true, true, neutral_tel, 98000);
        const uint64_t guard_neutral_hz = std::stoull(read_file(wf_gpu_max));
        act.apply(wftopo, ContextMode::Gaming, PerformanceProfile::Balanced, 0.65, true, true, gpu_boost_tel, 99000);
        const uint64_t guard_boost_hz = std::stoull(read_file(wf_gpu_max));
        assert(guard_boost_hz == guard_neutral_hz);

        act.apply(wftopo, ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, {}, 100000);
        assert(read_file(wf_gpu_max) == "900000000");
        assert(!baseline.has_active_mutations());
    }

    assert(baseline.verify_and_persist_clear_state());
    (void)::unsetenv("COREFLOW_TEST_STATE_DIR");
    fs::remove_all(root);
    std::cout << "v5/v6.3 Multi-Cgroup EAS + Water-Filling ThermalEnvelopeActuator tests passed\n";
    return 0;
}
