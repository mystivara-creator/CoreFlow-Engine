#include "coreflow/baseline_store.hpp"
#include "coreflow/v5/hardware_probe.hpp"
#include "coreflow/v6/oem_collaboration_map.hpp"
#include "coreflow/v6/semantic_knob_engine.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

using namespace coreflow;
using namespace coreflow::v5;
using namespace coreflow::v6;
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
    char tpl[] = "/tmp/coreflow-v6-copilot-XXXXXX";
    const char* created = ::mkdtemp(tpl);
    assert(created != nullptr);
    const fs::path root(created);
    const fs::path state = root / "state";
    const fs::path sys = root / "sys";
    const fs::path proc = root / "proc";
    fs::create_directories(state);
    assert(::setenv("COREFLOW_TEST_STATE_DIR", state.c_str(), 1) == 0);

    auto& baseline = BaselineStore::instance();
    baseline.reinitialize();
    assert(baseline.recover_pending());

    // 1. Xiaomi mi_display 120Hz live discovery + live refresh rate update
    write_file(sys / "class/mi_display/disp-DSI-0/dynamic_fps", "120\n");
    write_file(sys / "kernel/mm/lru_gen/enabled", "0x0000\n");
    write_file(sys / "kernel/mm/lru_gen/min_ttl_ms", "0\n");
    HardwareProbe probe(sys.string(), proc.string());
    HardwareTopology topo = probe.discover();
    assert(topo.refresh_hz == 120U);
    assert(!topo.refresh_rate_paths.empty());
    assert(!topo.vm.mglru_oem_enabled);

    // Switching panel refresh rate dynamically (e.g. 60Hz <-> 144Hz) is reflected live
    write_file(sys / "class/mi_display/disp-DSI-0/dynamic_fps", "144\n");
    const auto live_hz = probe.read_live_refresh_hz(topo);
    assert(live_hz.has_value() && *live_hz == 144U);

    // 2. Persistent OEM-Collaboration Map: 30s -> 2m -> 10m -> permanent yield & auto-reset on ROM/kernel change
    {
        OemCollaborationMap map1;
        map1.initialize(state.string(), "6.6.118-android15", "HyperOS-4.0-Beta");
        const std::string node = (sys / "kgsl/min_pwrlevel").string();
        map1.record_contention(node, "7", 1000);   // strike 1 -> 30s
        assert(map1.is_blocked(node, 20000));
        assert(!map1.is_blocked(node, 32000));
        assert(map1.check_cooldown_expired(node, "7", 32000));
        map1.record_contention(node, "7", 33000);  // strike 2 -> 2m (preserved strikes!)
        assert(map1.is_blocked(node, 100000));
        assert(!map1.is_blocked(node, 155000));
        map1.record_contention(node, "7", 156000); // strike 3 -> 10m
        assert(map1.is_blocked(node, 500000));
        assert(!map1.is_permanently_yielded(node));
        map1.record_contention(node, "7", 800000); // strike 4 -> permanent yield + persisted
        assert(map1.is_permanently_yielded(node));
        assert(map1.yielded_count() == 1U);

        // Reload on same kernel+ROM -> permanent yield preserved immediately at boot!
        OemCollaborationMap map2;
        map2.initialize(state.string(), "6.6.118-android15", "HyperOS-4.0-Beta");
        assert(map2.is_permanently_yielded(node));

        // Transient reset on SIGHUP preserves permanently yielded nodes
        map2.reset_transient_cooldowns();
        assert(map2.is_permanently_yielded(node));

        // Reload after OTA ROM update -> auto-resets map cleanly!
        OemCollaborationMap map3;
        map3.initialize(state.string(), "6.6.118-android15", "HyperOS-4.1-Stable");
        assert(!map3.is_permanently_yielded(node));
        assert(map3.yielded_count() == 0U);
    }

    // 3. Dynamic Semantic Knob Discovery + Safety Denylist + Instant Reflex / Release-on-Calm
    const fs::path pol4 = sys / "devices/system/cpu/cpufreq/policy4";
    const fs::path walt_boost = pol4 / "walt/boost";
    const fs::path walt_pl = pol4 / "walt/pl";
    const fs::path walt_rtg = pol4 / "walt/rtg_boost_freq";
    const fs::path bad_volt = pol4 / "walt/voltage_limit";
    const fs::path proc_walt_upmig = proc / "sys/walt/sched_upmigrate";
    const fs::path proc_ctx_burst = proc / "sys/kernel/context_burst_count";
    const fs::path gpu_dir = sys / "class/kgsl/kgsl-3d0";
    const fs::path gpu_adrenoboost = gpu_dir / "adrenoboost";
    const fs::path gpu_bus_split = gpu_dir / "bus_split";
    const fs::path bad_thermal = gpu_dir / "throttling";
    const fs::path ufshc = sys / "devices/platform/soc/1d84000.ufshc";
    const fs::path ufs_ll = ufshc / "inflight_low_latency";
    const fs::path ufs_q = ufshc / "host0/block/sda/queue";
    const fs::path ufs_ra = ufs_q / "read_ahead_kb";
    const fs::path ufs_iostats = ufs_q / "iostats";
    const fs::path ufs_rq = ufs_q / "rq_affinity";
    const fs::path vfs_cp = proc / "sys/vm/vfs_cache_pressure";
    const fs::path proc_sched_boost = proc / "sys/walt/sched_boost";
    const fs::path pol0 = sys / "devices/system/cpu/cpufreq/policy0";
    const fs::path pol0_rtg_zero = pol0 / "walt/rtg_boost_freq";

    write_file(walt_boost, "0\n");
    write_file(walt_pl, "0\n");
    write_file(walt_rtg, "1000000\n");
    write_file(pol0_rtg_zero, "0\n");
    write_file(bad_volt, "900\n");
    write_file(proc_walt_upmig, "85 95\n");
    write_file(proc_ctx_burst, "2\n");
    write_file(proc_sched_boost, "0\n");
    write_file(gpu_adrenoboost, "0\n");
    write_file(gpu_bus_split, "1\n");
    write_file(bad_thermal, "1\n");
    write_file(ufs_ll, "0\n");
    write_file(ufs_ra, "512\n");
    write_file(ufs_iostats, "1\n");
    write_file(ufs_rq, "1\n");
    write_file(vfs_cp, "100\n");

    HardwareTopology synth{};
    CpuClusterInfo little{};
    little.policy_path = pol0.string();
    little.governor = "walt";
    little.opps_khz = {691200, 1000000, 1248000, 1497600, 1804800};
    synth.cpu_clusters.push_back(little);
    CpuClusterInfo big{};
    big.policy_path = pol4.string();
    big.governor = "walt";
    big.opps_khz = {691200, 1000000, 1248000, 1497600, 1804800, 2112000, 2400000};
    synth.cpu_clusters.push_back(big);
    synth.gpu.available = true;
    synth.gpu.device_path = gpu_dir.string();
    StorageQueueInfo sq{};
    sq.device_name = "sda";
    sq.is_mapper = false;
    sq.read_ahead_kb_path = ufs_ra.string();
    synth.storage_queues.push_back(sq);
    synth.vm.vfs_cache_pressure_path = vfs_cp.string();

    OemCollaborationMap oem_map;
    oem_map.initialize(state.string(), "6.6.118-android15", "HyperOS-4.1-Stable");
    SemanticKnobEngine engine(baseline, oem_map);
    engine.discover(synth, sys.string(), proc.string());

    // Must discover all safe semantic knobs while rejecting voltage_limit, throttling,
    // Qualcomm's refcounted sched_boost, and OEM-disabled rtg_boost_freq == 0!
    assert(engine.stats().discovered_total >= 11U);
    assert(engine.stats().cpu_knobs >= 5U);
    assert(engine.stats().gpu_knobs >= 2U);
    assert(engine.stats().storage_knobs >= 3U);
    assert(engine.stats().memory_knobs == 1U);
    for (const auto& k : engine.knobs()) {
        assert(k.leaf != "voltage_limit");
        assert(k.leaf != "throttling");
        assert(k.leaf != "sched_boost");
        assert(k.path != pol0_rtg_zero.string());
    }

    // LaunchBurst -> instant reflex across CPU boost, WALT pl, upmigrate, context_burst_count, UFS latency, GPU
    engine.apply(ContextMode::LaunchBurst, PerformanceProfile::Balanced, 1.0, false, true, 0.50, 0.5, 1000);
    assert(read_file(walt_boost) == "1");
    assert(read_file(walt_pl) == "1");
    assert(read_file(walt_rtg) == "1248000"); // OEM-relative <= 1.30x baseline (1.0 MHz -> 1.248 MHz)
    assert(read_file(pol0_rtg_zero) == "0");  // OEM-disabled RTG boost never touched
    assert(read_file(proc_sched_boost) == "0");
    assert(read_file(proc_walt_upmig) == "78 87");
    assert(read_file(proc_ctx_burst) == "4");
    assert(read_file(ufs_ll) == "1");
    assert(read_file(ufs_iostats) == "0");
    assert(read_file(ufs_rq) == "2");
    assert(read_file(gpu_adrenoboost) == "1");
    assert(read_file(vfs_cp) == "80");
    assert(read_file(bad_volt) == "900");
    assert(read_file(bad_thermal) == "1");

    // Gaming -> bus_split unified (0) & adrenoboost=2, while transient LaunchBurst-only walt/boost releases to 0!
    engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5, 2000);
    assert(read_file(walt_boost) == "0");
    assert(read_file(gpu_bus_split) == "0");
    assert(read_file(gpu_adrenoboost) == "2");

    // Passive hands-off video playback -> releases ALL semantic knobs cleanly to OEM so VPU stays cool!
    engine.apply(ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, true, 0.50, 0.5, 2500, true);
    assert(engine.stats().active_managed == 0U);
    assert(read_file(gpu_adrenoboost) == "0");
    assert(read_file(walt_pl) == "0");

    // Symbiotic Hints during Interactive: cluster spread lowers WALT upmigrate further and GPU-bound lifts bus_split
    SymbioticHints hints{};
    hints.boost_gpu_memory_supply = true;
    hints.encourage_cluster_spread = true;
    engine.apply(ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, true, 0.50, 0.5, 2700, false, hints);
    assert(read_file(gpu_bus_split) == "0");
    assert(read_file(gpu_adrenoboost) == "2");
    assert(read_file(proc_walt_upmig) == "77 86"); // -10% (-6 gaming -4 spread): stricter spread than 78 87 & 85 95

    // Re-activate then test Release-on-Calm (Efficiency) -> ALL semantic knobs cleanly restored to OEM baselines!
    engine.apply(ContextMode::LaunchBurst, PerformanceProfile::Balanced, 1.0, false, true, 0.50, 0.5, 2800);
    engine.apply(ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, 0.50, 0.5, 3000);
    assert(engine.stats().active_managed == 0U);
    assert(read_file(walt_boost) == "0");
    assert(read_file(walt_pl) == "0");
    assert(read_file(walt_rtg) == "1000000");
    assert(read_file(proc_walt_upmig) == "85 95");
    assert(read_file(proc_ctx_burst) == "2");
    assert(read_file(ufs_ll) == "0");
    assert(read_file(ufs_iostats) == "1");
    assert(read_file(ufs_rq) == "1");
    assert(read_file(gpu_adrenoboost) == "0");
    assert(read_file(gpu_bus_split) == "1");
    assert(read_file(vfs_cp) == "100");
    assert(!baseline.has_active_mutations());

    // 4. Cross-SoC MediaTek GED/FPSGO & Samsung/Exynos /sys/class/panel discovery
    const fs::path mtk_ged = sys / "module/ged/parameters/ged_boost_enable";
    const fs::path mtk_fpsgo = sys / "module/mtk_fpsgo/parameters/boost_affinity";
    const fs::path exynos_panel = sys / "class/panel/panel0/refresh_rate";
    write_file(mtk_ged, "0\n");
    write_file(mtk_fpsgo, "0\n");
    write_file(exynos_panel, "90\n");

    HardwareTopology mtk_topo{};
    SemanticKnobEngine mtk_engine(baseline, oem_map);
    mtk_engine.discover(mtk_topo, sys.string(), proc.string());
    assert(mtk_engine.stats().gpu_knobs >= 1U);
    assert(mtk_engine.stats().cpu_knobs >= 1U);
    mtk_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5, 4000);
    assert(read_file(mtk_ged) == "1");
    assert(read_file(mtk_fpsgo) == "1");
    mtk_engine.apply(ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, 0.50, 0.5, 5000);
    assert(read_file(mtk_ged) == "0");
    assert(read_file(mtk_fpsgo) == "0");
    assert(!baseline.has_active_mutations());

    // Remove mi_display so probe falls back to /sys/class/panel (Samsung/OnePlus/Oppo)
    fs::remove_all(sys / "class/mi_display");
    HardwareProbe exynos_probe(sys.string(), proc.string());
    const auto exynos_topo = exynos_probe.discover();
    assert(exynos_topo.refresh_hz == 90U);

    // 5. Pillar 1 & 2: Sovereign Tamper Guard (0444 lock + Reclaim-First + 3x/5s circuit breaker + force_resync)
    //    AND Coupled Devfreq Memory Bus (<= 1.25x OEM OPP floor scaling + Release-on-Calm permission restore)
    {
        const fs::path ddr_dir = sys / "class/devfreq/soc:qcom,cpu-cpu-ddr-bw";
        const fs::path ddr_min = ddr_dir / "min_freq";
        const fs::path ddr_opps = ddr_dir / "available_frequencies";
        write_file(ddr_min, "1000000\n");
        write_file(ddr_opps, "547000 768000 1000000 1144000 1248000 1555000 2092000\n");
        ::chmod(ddr_min.c_str(), 0644);
        ::chmod(gpu_adrenoboost.c_str(), 0644);

        HardwareProbe bus_probe(sys.string(), proc.string());
        HardwareTopology bus_topo = bus_probe.discover();
        assert(bus_topo.memory_bus_nodes.size() == 1U);
        bus_topo.gpu.available = true;
        bus_topo.gpu.device_path = gpu_dir.string();

        CentralMutationCoordinator coord;
        std::vector<TamperEvent> captured_events;
        coord.set_tamper_listener([&](const TamperEvent& ev) { captured_events.push_back(ev); });

        SemanticKnobEngine sov_engine(baseline, oem_map, &coord);
        sov_engine.discover(bus_topo, sys.string(), proc.string());
        assert(sov_engine.stats().memory_bus_knobs == 1U);

        // Coupled memory_bus_scale = 1.25x -> selects 1248000 (<= 1.25x of 1000000, never 1555000) and locks 0444!
        SymbioticHints bus_hints{};
        bus_hints.memory_bus_scale = 1.25;
        sov_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5, 10000, false, bus_hints);
        assert(read_file(ddr_min) == "1248000");
        assert(read_file(gpu_adrenoboost) == "2");

        struct stat st_locked{};
        assert(::lstat(gpu_adrenoboost.c_str(), &st_locked) == 0);
        assert((st_locked.st_mode & 0777) == 0444);
        assert(baseline.locked_node_count() >= 2U);

        // Simulate external root tool (e.g. FKM) chmod'ing & tampering adrenoboost to "0" -> Reclaim-First!
        auto simulate_fkm_tamper = [&](uint64_t ts_ms) {
            assert(::chmod(gpu_adrenoboost.c_str(), 0644) == 0);
            write_file(gpu_adrenoboost, "0\n");
            sov_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5, ts_ms, false, bus_hints);
        };

        // Attempt 1 & 2 within 5s window -> reclaimed to "2" and re-locked 0444!
        simulate_fkm_tamper(11000);
        assert(read_file(gpu_adrenoboost) == "2");
        assert(::lstat(gpu_adrenoboost.c_str(), &st_locked) == 0 && (st_locked.st_mode & 0777) == 0444);
        assert(captured_events.size() == 1U && captured_events.back().reclaimed && !captured_events.back().circuit_open);

        simulate_fkm_tamper(12000);
        assert(read_file(gpu_adrenoboost) == "2");
        assert(captured_events.size() == 2U && captured_events.back().reclaimed && !captured_events.back().circuit_open);

        // Attempt 3 within 5s window -> trips circuit breaker (30s quarantine, zero write-loop, re-locks 0444)
        simulate_fkm_tamper(13000);
        assert(captured_events.size() == 3U && captured_events.back().circuit_open);
        assert(coord.is_node_quarantined(gpu_adrenoboost.string(), 14000));
        assert(coord.quarantined_node_count(14000) == 1U);

        // Inline Reply RESYNC / ENFORCE clears quarantine and immediately reclaims & re-locks 0444!
        assert(sov_engine.force_resync_node(gpu_adrenoboost.string(), 14500));
        assert(!coord.is_node_quarantined(gpu_adrenoboost.string(), 14500));
        assert(read_file(gpu_adrenoboost) == "2");
        assert(::lstat(gpu_adrenoboost.c_str(), &st_locked) == 0 && (st_locked.st_mode & 0777) == 0444);

        // Release-on-Calm (Efficiency) unlocks boost nodes (ddr_min, gpu_adrenoboost) back to 0644
        // and restores factory values, while equilibrium Sovereign nodes (vfs_cache_pressure) remain
        // guarded while awake until ScreenOff!
        sov_engine.apply(ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, 0.50, 0.5, 16000);
        assert(read_file(ddr_min) == "1000000");
        assert(read_file(gpu_adrenoboost) == "0");
        struct stat st_restored{};
        assert(::lstat(gpu_adrenoboost.c_str(), &st_restored) == 0);
        assert((st_restored.st_mode & 0777) == 0644);
        assert(::lstat(ddr_min.c_str(), &st_restored) == 0);
        assert((st_restored.st_mode & 0777) == 0644);
        assert(baseline.guarded_node_count() == 1U); // vfs_cache_pressure stays guarded while awake
        assert(!baseline.has_active_mutations());
        sov_engine.apply(ContextMode::ScreenOff, PerformanceProfile::Balanced, 1.0, false, true, 0.50, 0.5, 16500);
        assert(baseline.locked_node_count() == 0U);
        assert(baseline.guarded_node_count() == 0U);

        // 6. Thermal sibling max_freq cap on memory bus devfreq:
        //    If OEM thermal daemon lowers ddr/max_freq to 1144000, CFAE must NEVER write min_freq > 1144000!
        const fs::path ddr_max = ddr_dir / "max_freq";
        write_file(ddr_max, "1144000\n");
        sov_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5, 17000, false, bus_hints);
        assert(read_file(ddr_min) == "1144000");

        // 7. SIGKILL crash-recovery permission safety:
        //    Simulate abrupt daemon crash while gpu_adrenoboost is locked 0444, then reinitialize BaselineStore
        //    from CFJ4 journal and verify recover_if_needed() restores BOTH factory value AND writable 0644 mode!
        assert(::lstat(gpu_adrenoboost.c_str(), &st_locked) == 0 && (st_locked.st_mode & 0777) == 0444);
        baseline.reinitialize();
        assert(baseline.recover_pending());
        assert(read_file(gpu_adrenoboost) == "0");
        assert(read_file(ddr_min) == "1000000");
        assert(::lstat(gpu_adrenoboost.c_str(), &st_restored) == 0);
        assert((st_restored.st_mode & 0777) == 0644);

        // 8. Persistent multi-window root OEM daemon escalation (e.g. mi_thermald / perf-hal):
        //    After 2 circuit-breaker trips across quarantine windows, CFAE must cleanly unlock 0444,
        //    roll back, and hand over to OemCollaborationMap instead of fighting forever.
        CentralMutationCoordinator oem_coord;
        OemCollaborationMap oem_escalate_map;
        SemanticKnobEngine oem_engine(baseline, oem_escalate_map, &oem_coord);
        oem_engine.discover(bus_topo, sys.string(), proc.string());
        oem_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5, 20000, false, bus_hints);
        assert(read_file(gpu_adrenoboost) == "2");
        auto simulate_oem_overwrite = [&](uint64_t ts_ms) {
            assert(::chmod(gpu_adrenoboost.c_str(), 0644) == 0);
            write_file(gpu_adrenoboost, "0\n");
            oem_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5, ts_ms, false, bus_hints);
        };
        // Window 1: 3 overwrites -> 1st circuit breaker trip (30s quarantine)
        simulate_oem_overwrite(21000);
        simulate_oem_overwrite(22000);
        simulate_oem_overwrite(23000);
        assert(oem_coord.breaker_trip_count(gpu_adrenoboost.string()) == 1U);
        assert(!oem_escalate_map.is_blocked(gpu_adrenoboost.string(), 24000));
        // Window 2 (after 30s quarantine expires at 53000): 3 more overwrites -> 2nd breaker trip -> yields to OEM map & unlocks!
        simulate_oem_overwrite(54000);
        simulate_oem_overwrite(55000);
        simulate_oem_overwrite(56000);
        assert(oem_coord.breaker_trip_count(gpu_adrenoboost.string()) == 2U);
        assert(oem_escalate_map.is_blocked(gpu_adrenoboost.string(), 57000));
        assert(::lstat(gpu_adrenoboost.c_str(), &st_restored) == 0 && (st_restored.st_mode & 0777) == 0644);
        oem_engine.rollback_all();

        // 9. Slow-cadence persistent OEM daemon (e.g. HyperOS 4 perfd/joyose rewriting WALT every 15s,
        //    outside the 5s fast circuit-breaker window): after 4 cumulative overwrites, CFAE must
        //    cleanly roll back, unlock 0444, and yield to OemCollaborationMap (0 perpetual write-wars).
        CentralMutationCoordinator slow_coord;
        OemCollaborationMap slow_oem_map;
        SemanticKnobEngine slow_engine(baseline, slow_oem_map, &slow_coord);
        slow_engine.discover(bus_topo, sys.string(), proc.string());
        slow_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5, 100000, false, bus_hints);
        assert(read_file(gpu_adrenoboost) == "2");
        for (uint64_t step = 1; step <= 4; ++step) {
            assert(::chmod(gpu_adrenoboost.c_str(), 0644) == 0);
            write_file(gpu_adrenoboost, "0\n");
            slow_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.50, 0.5,
                              100000 + step * 15000ULL, false, bus_hints);
        }
        assert(slow_coord.breaker_trip_count(gpu_adrenoboost.string()) == 0U);
        assert(slow_coord.node_tamper_count(gpu_adrenoboost.string()) == 4U);
        assert(slow_oem_map.is_blocked(gpu_adrenoboost.string(), 161000));
        assert(::lstat(gpu_adrenoboost.c_str(), &st_restored) == 0 && (st_restored.st_mode & 0777) == 0644);
        slow_engine.rollback_all();
    }

    // 10. Multi-Domain Kernel Expansion: Auto TCP BBR + fq qdisc + TFO, eMMC dirty/stat_interval,
    //     flash add_random=0, and Sovereign scaling_governor TamperGuard reclaim + full rollback.
    {
        const fs::path exp_sys = root / "exp_sys";
        const fs::path exp_proc = root / "exp_proc";
        const fs::path tcp_cc = exp_proc / "sys/net/ipv4/tcp_congestion_control";
        const fs::path tcp_avail = exp_proc / "sys/net/ipv4/tcp_available_congestion_control";
        const fs::path qdisc = exp_proc / "sys/net/core/default_qdisc";
        const fs::path tfo = exp_proc / "sys/net/ipv4/tcp_fastopen";
        const fs::path dirty_bg = exp_proc / "sys/vm/dirty_background_ratio";
        const fs::path dirty_r = exp_proc / "sys/vm/dirty_ratio";
        const fs::path stat_iv = exp_proc / "sys/vm/stat_interval";
        const fs::path add_rnd = exp_sys / "block/mmcblk0/queue/add_random";
        const fs::path gov_node = exp_sys / "devices/system/cpu/cpufreq/policy0/scaling_governor";

        write_file(tcp_cc, "cubic\n");
        write_file(tcp_avail, "cubic reno bbr\n");
        write_file(qdisc, "pfifo_fast\n");
        write_file(tfo, "1\n");
        write_file(dirty_bg, "10\n");
        write_file(dirty_r, "20\n");
        write_file(stat_iv, "1\n");
        write_file(add_rnd, "1\n");
        write_file(gov_node, "schedutil\n");

        HardwareTopology exp_topo{};
        exp_topo.primary_storage = StorageType::eMMC;
        exp_topo.network.tcp_congestion_path = tcp_cc.string();
        exp_topo.network.baseline_tcp_congestion = "cubic";
        exp_topo.network.available_tcp_congestion = {"cubic", "reno", "bbr"};
        exp_topo.network.preferred_bbr_algo = "bbr";
        exp_topo.network.default_qdisc_path = qdisc.string();
        exp_topo.network.baseline_qdisc = "pfifo_fast";
        exp_topo.network.tcp_fastopen_path = tfo.string();
        exp_topo.vm.dirty_background_ratio_path = dirty_bg.string();
        exp_topo.vm.dirty_ratio_path = dirty_r.string();
        exp_topo.vm.stat_interval_path = stat_iv.string();
        StorageQueueInfo emmc_q{};
        emmc_q.device_name = "mmcblk0";
        emmc_q.type = StorageType::eMMC;
        emmc_q.add_random_path = add_rnd.string();
        exp_topo.storage_queues.push_back(emmc_q);
        CpuClusterInfo c0{};
        c0.policy_path = gov_node.parent_path().string();
        c0.role = ClusterRole::Big;
        c0.governor = "schedutil"; // Previously manually set to generic schedutil; CoreFlow must self-correct to sugov_ext
        c0.governor_path = gov_node.string();
        c0.available_governors = {"sugov_ext", "schedutil", "powersave", "performance"};
        exp_topo.cpu_clusters.push_back(c0);

        CentralMutationCoordinator exp_coord;
        OemCollaborationMap exp_oem;
        SemanticKnobEngine exp_engine(baseline, exp_oem, &exp_coord);
        exp_engine.discover(exp_topo, exp_sys.string(), exp_proc.string());
        assert(exp_engine.stats().network_knobs == 3U);
        assert(exp_engine.stats().governor_knobs == 1U);

        // Efficiency mode keeps zero-power equilibrium & self-corrects schedutil -> sugov_ext
        exp_engine.apply(ContextMode::Efficiency, PerformanceProfile::Balanced, 1.0, false, true, 0.55, 0.5, 200000);
        assert(read_file(tcp_cc) == "bbr");
        assert(read_file(qdisc) == "fq");
        assert(read_file(tfo) == "3");
        const int64_t eff_bg = std::stoll(read_file(dirty_bg));
        assert(eff_bg >= 7 && eff_bg <= 10);
        assert(std::stoll(read_file(stat_iv)) >= 5);
        assert(read_file(add_rnd) == "0");
        assert(read_file(gov_node) == "sugov_ext");

        // External tampering of scaling_governor ("sugov_ext" -> "powersave") is caught & reclaimed!
        assert(::chmod(gov_node.c_str(), 0644) == 0);
        write_file(gov_node, "powersave\n");
        SymbioticHints io_hints{};
        io_hints.io_psi = 12.0;
        exp_engine.apply(ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, true, 0.55, 0.5, 201000, false, io_hints);
        assert(read_file(gov_node) == "sugov_ext");
        assert(std::stoll(read_file(dirty_bg)) < eff_bg); // Physics tightens writeback under active I/O PSI
        assert(std::stoll(read_file(dirty_r)) < 20);
        assert(read_file(stat_iv) == "1");
        assert(exp_coord.total_tamper_events() >= 1U);

        // Cool sustained heavy 3D gaming dynamically shifts Big cluster to "performance", then reverts on ThermalGuard!
        SymbioticHints game_hints{};
        game_hints.boost_gpu_memory_supply = true;
        exp_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.55, 0.5, 201500, false, game_hints);
        assert(read_file(gov_node) == "performance");
        exp_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 0.85, true, true, 0.55, 0.5, 201800, false, game_hints);
        assert(read_file(gov_node) == "sugov_ext");

        // ScreenOff rolls back 100% of network, VM, flash, and governor mutations to factory baseline!
        exp_engine.apply(ContextMode::ScreenOff, PerformanceProfile::Balanced, 1.0, false, true, 0.55, 0.5, 202000);
        assert(read_file(tcp_cc) == "cubic");
        assert(read_file(qdisc) == "pfifo_fast");
        assert(read_file(tfo) == "1");
        assert(read_file(add_rnd) == "1");
        assert(read_file(gov_node) == "schedutil");

        // 11. Demand-gated performance governor (<38 C + real demand only) & evidence-driven EAS self-correction (6h cooldown)
        // 11a) Warm gaming (>= 38.0 C) must NOT switch to performance even with boost_gpu_memory_supply=true
        SymbioticHints warm_game{};
        warm_game.boost_gpu_memory_supply = true;
        warm_game.battery_temp_c = 38.5;
        warm_game.p99_deadline_util = 1.05;
        exp_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.55, 0.5, 300000, false, warm_game);
        assert(read_file(gov_node) == "sugov_ext");

        // 11b) Cool gaming without actual demand (lobby/menu) must stay on EAS governor
        SymbioticHints lobby_game{};
        lobby_game.battery_temp_c = 34.0;
        lobby_game.p99_deadline_util = 0.45;
        lobby_game.render_pressure = 0.25;
        exp_engine.apply(ContextMode::Gaming, PerformanceProfile::Gaming, 1.0, false, true, 0.55, 0.5, 301000, false, lobby_game);
        assert(read_file(gov_node) == "sugov_ext");

        // 11c) Evidence-driven EAS self-correction: 30+ degraded samples over >= 15 min switches sugov_ext -> schedutil
        //      and locks it for 6 hours (anti-flapping).
        SymbioticHints bad_sched{};
        bad_sched.runqueue_delay_ms = 6.5;
        bad_sched.p99_deadline_util = 1.25;
        uint64_t ts = 400000ULL;
        for (int i = 0; i < 32; ++i) {
            exp_engine.apply(ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, true, 0.55, 0.5, ts, false, bad_sched);
            ts += 30000ULL; // 32 * 30s = 16 min >= 15 min window
        }
        assert(read_file(gov_node) == "schedutil");
        // Within 6-hour cooldown, further degraded samples must NOT flap back to sugov_ext
        for (int i = 0; i < 32; ++i) {
            exp_engine.apply(ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, true, 0.55, 0.5, ts, false, bad_sched);
            ts += 30000ULL;
        }
        assert(read_file(gov_node) == "schedutil");
        exp_engine.rollback_all();
    }

    // 12. Titik #2 Coupled Multi-Domain VM Physics & Sovereign Guarded Node Telemetry:
    //     - vfs_cache_pressure couples with file-refault wave (drops below 80) and releases to OEM baseline on reclaim storm
    //     - Strict Linux VM invariant dirty_background_ratio <= dirty_ratio - 5 holds regardless of alphabetical sort order
    //     - BaselineStore::guarded_node_count()/guarded_node_paths() tracks all Sovereign-guarded nodes and clears on rollback
    {
        const fs::path c_sys = root / "coupled_sys";
        const fs::path c_proc = root / "coupled_proc";
        const fs::path vfs_p = c_proc / "sys/vm/vfs_cache_pressure";
        const fs::path dirty_bg = c_proc / "sys/vm/dirty_background_ratio";
        const fs::path dirty_r = c_proc / "sys/vm/dirty_ratio";
        const fs::path tcp_cc = c_proc / "sys/net/ipv4/tcp_congestion_control";
        const fs::path tcp_avail = c_proc / "sys/net/ipv4/tcp_available_congestion_control";
        const fs::path gov_p = c_sys / "devices/system/cpu/cpufreq/policy0/scaling_governor";

        write_file(vfs_p, "100\n");
        write_file(dirty_bg, "10\n"); // Intentionally tight OEM pair: 10 vs 12 -> must satisfy bg <= dirty_ratio - 5!
        write_file(dirty_r, "12\n");
        write_file(tcp_cc, "cubic\n");
        write_file(tcp_avail, "cubic bbr\n");
        write_file(gov_p, "sugov_ext\n");

        HardwareTopology c_topo{};
        c_topo.primary_storage = StorageType::UFS;
        c_topo.zram_active = true;
        c_topo.vm.zram_comp_algorithm = "zstd";
        c_topo.vm.vfs_cache_pressure_path = vfs_p.string();
        c_topo.vm.dirty_background_ratio_path = dirty_bg.string();
        c_topo.vm.dirty_ratio_path = dirty_r.string();
        c_topo.network.tcp_congestion_path = tcp_cc.string();
        c_topo.network.baseline_tcp_congestion = "cubic";
        c_topo.network.available_tcp_congestion = {"cubic", "bbr"};
        c_topo.network.preferred_bbr_algo = "bbr";
        CpuClusterInfo c0{};
        c0.policy_path = gov_p.parent_path().string();
        c0.role = ClusterRole::Big;
        c0.governor = "sugov_ext";
        c0.governor_path = gov_p.string();
        c0.available_governors = {"sugov_ext", "schedutil"};
        c_topo.cpu_clusters.push_back(c0);

        CentralMutationCoordinator c_coord;
        OemCollaborationMap c_oem;
        SemanticKnobEngine c_engine(baseline, c_oem, &c_coord);
        c_engine.discover(c_topo, c_sys.string(), c_proc.string());

        // 12a) Normal Interactive -> vfs_cache_pressure=80, dirty_background_ratio <= dirty_ratio - 5, all 5 sovereign nodes guarded
        c_engine.apply(ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, true, 0.55, 1.0, 500000);
        assert(read_file(vfs_p) == "80");
        const int64_t dr_active = std::stoll(read_file(dirty_r));
        const int64_t bg_active = std::stoll(read_file(dirty_bg));
        assert(bg_active <= dr_active - 5);
        assert(baseline.guarded_node_count() >= 5U);
        const auto guarded = baseline.guarded_node_paths();
        assert(std::find(guarded.begin(), guarded.end(), vfs_p.string()) != guarded.end());
        assert(std::find(guarded.begin(), guarded.end(), tcp_cc.string()) != guarded.end());
        assert(std::find(guarded.begin(), guarded.end(), gov_p.string()) != guarded.end());

        // 12b) File-refault wave (1200/s) -> vfs_cache_pressure drops proportionally below 80 (to ~65)
        SymbioticHints refault_hints{};
        refault_hints.refault_file_per_sec = 1200.0;
        c_engine.apply(ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, true, 0.45, 2.0, 501000, false, refault_hints);
        const int64_t vfs_refault = std::stoll(read_file(vfs_p));
        assert(vfs_refault >= 60 && vfs_refault <= 68);

        // 12c) Direct-reclaim storm -> immediately releases vfs_cache_pressure back to OEM 100 while preserving bg <= dr - 5!
        SymbioticHints storm_hints{};
        storm_hints.refault_file_per_sec = 1200.0;
        storm_hints.direct_reclaim_storm = true;
        c_engine.apply(ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, true, 0.14, 18.0, 502000, false, storm_hints);
        assert(read_file(vfs_p) == "100");
        assert(std::stoll(read_file(dirty_bg)) <= std::stoll(read_file(dirty_r)) - 5);

        // 12d) Rollback releases all guarded nodes cleanly
        c_engine.rollback_all();
        assert(baseline.guarded_node_count() == 0U);
        assert(baseline.locked_node_count() == 0U);
    }

    (void)::unsetenv("COREFLOW_TEST_STATE_DIR");
    fs::remove_all(root);
    std::cout << "v6.0.0-R Sovereign Tamper Guard, Coupled Memory Bus & Cross-SoC Semantic Co-Pilot tests passed\n";
    return 0;
}
