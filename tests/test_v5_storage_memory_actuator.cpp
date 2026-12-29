#include "coreflow/baseline_store.hpp"
#include "coreflow/v5/storage_memory_actuator.hpp"

#include <cassert>
#include <cstdlib>
#include <filesystem>
#include <sys/stat.h>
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
    char tpl[] = "/tmp/coreflow-v5-storage-XXXXXX";
    const char* created = ::mkdtemp(tpl);
    assert(created != nullptr);
    const fs::path root(created);
    assert(::setenv("COREFLOW_TEST_STATE_DIR", root.c_str(), 1) == 0);

    auto& baseline = BaselineStore::instance();
    baseline.reinitialize();
    assert(baseline.recover_pending());

    HardwareTopology topo{};
    topo.total_ram_bytes = 8ULL * 1024ULL * 1024ULL * 1024ULL;
    topo.zram_bytes = 8ULL * 1024ULL * 1024ULL * 1024ULL;
    topo.zram_active = true;
    topo.primary_storage = StorageType::UFS;

    const fs::path ra_path = root / "sys/block/sda/queue/read_ahead_kb";
    const fs::path bg_io = root / "cg/background/io.weight";
    const fs::path bg_uclamp = root / "cg/background/cpu.uclamp.max";
    const fs::path mglru_en = root / "sys/kernel/mm/lru_gen/enabled";
    const fs::path mglru = root / "sys/kernel/mm/lru_gen/min_ttl_ms";
    const fs::path page_cluster = root / "proc/sys/vm/page-cluster";
    const fs::path swappiness = root / "proc/sys/vm/swappiness";
    const fs::path compaction = root / "proc/sys/vm/compaction_proactiveness";
    const fs::path watermark = root / "proc/sys/vm/watermark_scale_factor";

    write_file(ra_path, "128\n");
    write_file(bg_io, "default 100\n");
    write_file(bg_uclamp, "max\n");
    write_file(mglru_en, "0x0007\n");
    write_file(mglru, "0\n");
    write_file(page_cluster, "3\n");
    write_file(swappiness, "100\n");
    write_file(compaction, "20\n");
    write_file(watermark, "10\n");

    StorageQueueInfo ufs_q{};
    ufs_q.device_name = "sda";
    ufs_q.type = StorageType::UFS;
    ufs_q.read_ahead_kb_path = ra_path.string();
    ufs_q.baseline_read_ahead_kb = 128;
    ufs_q.max_sectors_kb = 512;
    ufs_q.nr_requests = 64;
    topo.storage_queues.push_back(ufs_q);

    topo.cgroups.background_io_weight_path = bg_io.string();
    topo.cgroups.background_uclamp_max_path = bg_uclamp.string();
    topo.cgroups.uclamp_uses_percent = true;
    topo.vm.mglru_enabled_path = mglru_en.string();
    topo.vm.mglru_min_ttl_path = mglru.string();
    topo.vm.mglru_oem_enabled = true; // Kernel already enabled MGLRU
    topo.vm.page_cluster_path = page_cluster.string();
    topo.vm.swappiness_path = swappiness.string();
    topo.vm.compaction_proactiveness_path = compaction.string();
    topo.vm.watermark_scale_factor_path = watermark.string();
    topo.vm.baseline_watermark_scale_factor = 10U;

    StorageMemoryActuator act(baseline, (root / "proc").string());

    StorageMemoryTelemetry calm_tel{};
    calm_tel.memory.total_bytes = topo.total_ram_bytes;
    calm_tel.memory.available_bytes = 4ULL * 1024ULL * 1024ULL * 1024ULL; // 50% free
    calm_tel.memory.valid = true;

    // 1. LaunchBurst -> UFS burst widens dynamically above baseline, background isolated safely, MGLRU TTL active (OEM enabled), compaction paused
    ContextDecision launch_ctx{};
    launch_ctx.mode = ContextMode::LaunchBurst;
    launch_ctx.newly_launched_app = true;
    launch_ctx.foreground_pid = 9999;
    launch_ctx.foreground_package = "com.example.biggame";
    act.apply(topo, launch_ctx, PerformanceProfile::Balanced, true, true, 1000, calm_tel);

    const uint64_t burst_ra = std::stoull(read_file(ra_path));
    assert(burst_ra > 128U && burst_ra <= 512U);
    assert(read_file(bg_io).rfind("default ", 0) == 0 && read_file(bg_io) != "default 100");
    assert(read_file(bg_uclamp) != "max" && std::stod(read_file(bg_uclamp)) >= 30.0);
    assert(read_file(mglru_en) == "0x0007");
    const uint64_t calm_ttl = std::stoull(read_file(mglru));
    assert(calm_ttl >= 800U && calm_ttl <= 1000U);
    assert(read_file(page_cluster) == "0");
    const uint64_t calm_swap = std::stoull(read_file(swappiness));
    assert(calm_swap >= 30U && calm_swap <= 90U);
    assert(read_file(compaction) == "0");
    assert(read_file(watermark) == "10"); // Watermark only nudged during Gaming/Camera burst
    assert(act.stats().burst_active);
    assert(act.stats().background_isolated);
    assert(act.stats().contended_nodes == 0U);

    // 1b. Gaming burst nudges watermark gently <= 50 when OEM baseline < 50 and RAM plentiful
    ContextDecision gaming_wm_ctx{};
    gaming_wm_ctx.mode = ContextMode::Gaming;
    act.apply(topo, gaming_wm_ctx, PerformanceProfile::Gaming, true, true, 1500, calm_tel);
    const uint64_t gaming_wm = std::stoull(read_file(watermark));
    assert(gaming_wm > 10U && gaming_wm <= 50U);

    // 2. Dynamic memory pressure adaptation: tight RAM + high mem_psi raises swappiness, drops MGLRU TTL to 0, and rolls back watermark to OEM baseline
    StorageMemoryTelemetry tight_tel = calm_tel;
    tight_tel.memory.available_bytes = 1ULL * 1024ULL * 1024ULL * 1024ULL; // 12.5% free
    tight_tel.mem_psi = 30.0;
    ContextDecision inter_ctx{};
    inter_ctx.mode = ContextMode::Interactive;
    act.apply(topo, inter_ctx, PerformanceProfile::Balanced, true, true, 2000, tight_tel);
    const uint64_t tight_swap = std::stoull(read_file(swappiness));
    const uint64_t tight_ttl = std::stoull(read_file(mglru));
    assert(tight_swap > calm_swap);
    assert(tight_ttl == 0U && tight_ttl < calm_ttl);
    assert(read_file(watermark) == "10");

    // 3. Release-on-Calm (ScreenOff / Efficiency) -> ALL storage/background/VM nodes restore cleanly to OEM baseline
    ContextDecision off_ctx{};
    off_ctx.mode = ContextMode::ScreenOff;
    act.apply(topo, off_ctx, PerformanceProfile::Balanced, true, true, 5000, calm_tel);

    assert(read_file(ra_path) == "128");
    assert(read_file(bg_io) == "default 100");
    assert(read_file(bg_uclamp) == "max");
    assert(read_file(mglru) == "0");
    assert(read_file(page_cluster) == "3");
    assert(read_file(swappiness) == "100");
    assert(read_file(watermark) == "10");
    assert(read_file(compaction) == "20");
    assert(!act.stats().background_isolated);

    // 4. Smart pre-read via posix_fadvise on mapped app assets with 60s cooldown
    const fs::path apk_file = root / "app/base.apk";
    write_file(apk_file, std::string(4096, 'A'));
    write_file(root / "proc/9999/maps", "70000000-70001000 r--p 00000000 00:00 1 " + apk_file.string() + "\n");
    const uint64_t advised = act.prefetch_app_assets(9999, "com.example.test", calm_tel.memory.available_bytes, 10000, true);
    assert(advised == 4096U);
    assert(act.prefetch_app_assets(9999, "com.example.test", calm_tel.memory.available_bytes, 30000, true) == 0U);

    // 5. Kernel quantization tolerance on cpu.uclamp.max does NOT trigger false contention
    ContextDecision game_ctx{};
    game_ctx.mode = ContextMode::Gaming;
    act.apply(topo, game_ctx, PerformanceProfile::Gaming, true, true, 20000, calm_tel);
    const double cur_pct = std::stod(read_file(bg_uclamp));
    char quantized[32];
    std::snprintf(quantized, sizeof(quantized), "%.2f\n", cur_pct - 0.12);
    write_file(bg_uclamp, quantized); // Simulate minor kernel 1/1024 bucket rounding
    act.apply(topo, game_ctx, PerformanceProfile::Gaming, true, true, 21000, calm_tel);
    assert(act.stats().contended_nodes == 0U);

    // 6. Real OEM contention on MGLRU yields cleanly during cooldown, then recovers automatically after cooldown if OEM settles
    write_file(mglru, "250\n"); // Simulate OEM daemon overwrite
    act.apply(topo, launch_ctx, PerformanceProfile::Gaming, true, true, 25000, calm_tel);
    assert(read_file(mglru) == "250");
    assert(act.stats().contended_nodes >= 1U);
    assert(!act.contended_paths().empty());
    // Still inside 30s cooldown -> must remain yielded
    act.apply(topo, launch_ctx, PerformanceProfile::Gaming, true, true, 40000, calm_tel);
    assert(read_file(mglru) == "250");
    // Past 30s cooldown with OEM settled -> recovers control automatically
    act.apply(topo, launch_ctx, PerformanceProfile::Gaming, true, true, 60000, calm_tel);
    assert(std::stoull(read_file(mglru)) >= 800U);
    assert(act.stats().contended_nodes == 0U);

    // 7. Hardware-calibrated read_ahead reacts dynamically to queue geometry and io_psi
    StorageQueueInfo deep_ufs = ufs_q;
    deep_ufs.max_sectors_kb = 1024;
    deep_ufs.nr_requests = 128;
    const uint64_t deep_burst = StorageMemoryActuator::compute_read_ahead_kb(
        deep_ufs, ContextMode::LaunchBurst, PerformanceProfile::Balanced, 25.0);
    const uint64_t calm_steady = StorageMemoryActuator::compute_read_ahead_kb(
        deep_ufs, ContextMode::Interactive, PerformanceProfile::Balanced, 0.0);
    assert(deep_burst > calm_steady);

    // 8. HyperFluid 9-hour anti-aging idle compaction (gated by temp, RAM pressure, and 10m cooldown)
    const fs::path compact_mem = root / "vm/compact_memory";
    write_file(compact_mem, "0\n");
    topo.vm.compact_memory_path = compact_mem.string();
    StorageMemoryTelemetry aging_tel = calm_tel;
    aging_tel.memory.valid = true;
    aging_tel.memory.total_bytes = 8ULL * 1024ULL * 1024ULL * 1024ULL;
    aging_tel.memory.available_bytes = 2ULL * 1024ULL * 1024ULL * 1024ULL; // 25% available -> needs compaction
    // Hot phone (>= 42C) must skip compaction
    assert(!act.maybe_run_idle_compaction(topo, aging_tel, 45.0f, 700000));
    // Cool phone (< 42C) triggers compaction once, then honors 10m cooldown
    assert(act.maybe_run_idle_compaction(topo, aging_tel, 34.0f, 700000));
    assert(read_file(compact_mem) == "1");
    assert(act.stats().idle_compactions_total == 1U);
    assert(!act.maybe_run_idle_compaction(topo, aging_tel, 34.0f, 800000));

    // 9. HyperFluid predictive cached asset prefetch warms previously learned package assets
    const uint64_t predicted_bytes = act.prefetch_cached_package("com.example.test", 4ULL * 1024ULL * 1024ULL * 1024ULL, 900000, true);
    assert(predicted_bytes == 4096U);
    assert(act.stats().predictive_preloads_total == 1U);

    // 10. Symbiotic io_supply_boost lifts read_ahead_kb during Interactive asset/GPU supply, then releases on Efficiency
    ContextDecision sym_inter_ctx{};
    sym_inter_ctx.mode = ContextMode::Interactive;
    StorageMemoryTelemetry supply_tel = calm_tel;
    supply_tel.io_supply_boost = true;
    act.apply(topo, sym_inter_ctx, PerformanceProfile::Balanced, true, true, 950000, calm_tel);
    const uint64_t ra_calm_inter = std::stoull(read_file(ra_path));
    act.apply(topo, sym_inter_ctx, PerformanceProfile::Balanced, true, true, 960000, supply_tel);
    const uint64_t ra_boost_inter = std::stoull(read_file(ra_path));
    assert(ra_boost_inter > ra_calm_inter);
    ContextDecision sym_eff_ctx{};
    sym_eff_ctx.mode = ContextMode::Efficiency;
    act.apply(topo, sym_eff_ctx, PerformanceProfile::Balanced, true, true, 970000, supply_tel);
    assert(read_file(ra_path) == "128");

    // 11. Warm Efficiency pins background/cpu.uclamp.max strictly to Little-core capacity while keeping io.weight OEM
    topo.little_capacity = 384U; // 37.5% Little cluster capacity
    StorageMemoryTelemetry warm_bg_tel = calm_tel;
    warm_bg_tel.capacity_scale = 0.73;
    act.apply(topo, sym_eff_ctx, PerformanceProfile::Balanced, true, true, 980000, warm_bg_tel);
    assert(read_file(bg_io) == "default 100");
    assert(read_file(bg_uclamp) != "max");
    const double pinned_bg = std::stod(read_file(bg_uclamp));
    assert(pinned_bg >= 22.0 && pinned_bg <= 35.0);
    assert(act.stats().background_isolated);
    // Once cool in Efficiency, background/cpu.uclamp.max releases cleanly back to OEM "max"
    act.apply(topo, sym_eff_ctx, PerformanceProfile::Balanced, true, true, 990000, calm_tel);
    assert(read_file(bg_uclamp) == "max");
    assert(!act.stats().background_isolated);

    // 12. Two-regime /proc/vmstat thrashing defense & schedstat starvation isolation
    {
        // Regime A: Early file refaults (1500/s) while RAM plentiful & no direct reclaim storm
        // -> MGLRU min_ttl_ms boosts up to 1200ms shield, swappiness nudges up, memory health reflects thrashing.
        StorageMemoryTelemetry refault_tel = calm_tel;
        refault_tel.thrashing_pressure = 0.55;
        refault_tel.refault_file_per_sec = 1500.0;
        refault_tel.direct_reclaim_per_sec = 0.0;
        refault_tel.pswpin_per_sec = 40.0;
        act.apply(topo, inter_ctx, PerformanceProfile::Balanced, true, true, 1000000, refault_tel);
        const uint64_t refault_ttl = std::stoull(read_file(mglru));
        const uint64_t refault_swap = std::stoull(read_file(swappiness));
        assert(refault_ttl >= 1050U && refault_ttl <= 1200U);
        assert(refault_swap > calm_swap);
        assert(act.stats().memory_health_pct < 90U);

        // ZRAM swap-in storm (pswpin >= 1800/s) trims swappiness down vs file-refault regime
        StorageMemoryTelemetry swap_storm_tel = calm_tel;
        swap_storm_tel.thrashing_pressure = 0.50;
        swap_storm_tel.pswpin_per_sec = 1800.0;
        act.apply(topo, inter_ctx, PerformanceProfile::Balanced, true, true, 1010000, swap_storm_tel);
        const uint64_t swap_storm_swappiness = std::stoull(read_file(swappiness));
        assert(swap_storm_swappiness < refault_swap);

        // Regime B: Direct reclaim storm + severe thrashing -> MGLRU TTL immediately drops to 0,
        // LaunchBurst read_ahead_kb burst is suppressed back to OEM baseline 128, and prefetch is gated off!
        StorageMemoryTelemetry storm_tel = calm_tel;
        storm_tel.thrashing_pressure = 0.80;
        storm_tel.direct_reclaim_per_sec = 140.0;
        storm_tel.direct_reclaim_storm = true;
        ContextDecision storm_launch = launch_ctx;
        storm_launch.foreground_package = "com.example.stormgame";
        const uint64_t prereads_before = act.stats().preread_files_total;
        act.apply(topo, storm_launch, PerformanceProfile::Balanced, true, true, 1020000, storm_tel);
        assert(read_file(mglru) == "0");
        assert(read_file(ra_path) == "128");
        assert(!act.stats().burst_active);
        assert(act.stats().preread_files_total == prereads_before);

        // Schedstat runqueue starvation during calm Interactive (cpu_psi=0, io_psi=0) isolates background
        StorageMemoryTelemetry starv_tel = calm_tel;
        starv_tel.starvation_pressure = 0.72;
        act.apply(topo, inter_ctx, PerformanceProfile::Balanced, true, true, 1030000, starv_tel);
        assert(act.stats().background_isolated);
        assert(read_file(bg_io) != "default 100");
        assert(read_file(bg_uclamp) != "max");

        // Dominant file-refault direct-reclaim storm with OEM ZRAM baseline (95) & abundant free ZRAM:
        // even when pswpin >= 500/s, file refaults (49k/s) dominate -> swappiness MUST rise above OEM baseline,
        // never drop to 60 and starve executable/UI file cache.
        HardwareTopology umbrella_topo = topo;
        umbrella_topo.vm.baseline_swappiness = 95U;
        StorageMemoryTelemetry umbrella_storm = calm_tel;
        umbrella_storm.memory.available_bytes = 2500ULL * 1024ULL * 1024ULL;
        umbrella_storm.memory.swap_total_bytes = 8ULL * 1024ULL * 1024ULL * 1024ULL;
        umbrella_storm.memory.swap_free_bytes = 6300ULL * 1024ULL * 1024ULL; // ~21% used -> ample ZRAM headroom
        umbrella_storm.mem_psi = 8.8;
        umbrella_storm.thrashing_pressure = 0.93;
        umbrella_storm.refault_file_per_sec = 49670.0;
        umbrella_storm.direct_reclaim_per_sec = 4556.0;
        umbrella_storm.pswpin_per_sec = 1000.0;
        umbrella_storm.direct_reclaim_storm = true;
        act.apply(umbrella_topo, inter_ctx, PerformanceProfile::Balanced, true, true, 1040000, umbrella_storm);
        const uint64_t umbrella_swap = std::stoull(read_file(swappiness));
        assert(umbrella_swap >= 120U && umbrella_swap <= 160U);
    }

    // 13. Sovereign TamperGuard on vm.swappiness + ZRAM zstd compression-aware calibration
    {
        (void)baseline.rollback_all();
        CentralMutationCoordinator vm_coord;
        StorageMemoryActuator guarded_act(baseline, (root / "proc").string(), nullptr, nullptr, &vm_coord);
        HardwareTopology zstd_topo = topo;
        zstd_topo.vm.baseline_swappiness = 100U;
        zstd_topo.vm.zram_comp_algorithm = "zstd";
        write_file(swappiness, "100\n");

        guarded_act.apply(zstd_topo, inter_ctx, PerformanceProfile::Balanced, true, true, 1100000, calm_tel);
        const std::string calibrated_swap = read_file(swappiness);
        assert(std::stoull(calibrated_swap) == 90U); // 100 OEM baseline - 10 zstd interactive trim

        // Simulate external tweaker overriding vm.swappiness to "10"
        assert(::chmod(swappiness.c_str(), 0644) == 0);
        write_file(swappiness, "10\n");
        guarded_act.apply(zstd_topo, inter_ctx, PerformanceProfile::Balanced, true, true, 1101000, calm_tel);
        assert(read_file(swappiness) == calibrated_swap);
        assert(vm_coord.total_tamper_events() == 1U);
        const auto evs = vm_coord.recent_tamper_events(4U);
        assert(!evs.empty() && evs.front().reclaimed);
    }

    // 14. Titik #5: SystemObservationLearner memory_drift_defense suppresses speculative read_ahead_kb
    //     burst inflation back to OEM baseline during recovery window, and releases once cleared.
    {
        (void)baseline.rollback_all();
        StorageMemoryTelemetry drift_tel = calm_tel;
        drift_tel.io_psi = 12.0; // Normally triggers read_ahead_kb burst
        drift_tel.memory_drift_defense = true;
        ContextDecision drift_launch = launch_ctx;
        drift_launch.foreground_package = "com.example.driftapp";
        drift_launch.newly_launched_app = true;
        const uint64_t prereads_before = act.stats().preread_files_total;
        act.apply(topo, drift_launch, PerformanceProfile::Balanced, true, true, 1200000, drift_tel);
        assert(read_file(ra_path) == "128");
        assert(!act.stats().burst_active);
        assert(act.stats().preread_files_total == prereads_before);

        // Once memory drift clears, LaunchBurst read_ahead_kb burst engages normally again
        drift_tel.memory_drift_defense = false;
        act.apply(topo, drift_launch, PerformanceProfile::Balanced, true, true, 1205000, drift_tel);
        assert(std::stoull(read_file(ra_path)) > 128U);
        assert(act.stats().burst_active);
        assert(act.stats().vm_or_storage_active);
    }

    // 15. Law 5 Causal Falsification accuracy: calm Efficiency with Sovereign TamperGuard holding
    //     baseline swappiness MUST report vm_or_storage_active == false so CausalVerifier can
    //     collect clean pre-windows, then report true once genuine pressure/refault intervention engages.
    {
        (void)baseline.rollback_all();
        CentralMutationCoordinator calm_coord;
        StorageMemoryActuator causal_act(baseline, (root / "proc").string(), nullptr, nullptr, &calm_coord);
        ContextDecision eff_ctx{};
        eff_ctx.mode = ContextMode::Efficiency;
        write_file(swappiness, "100\n");
        write_file(ra_path, "128\n");
        causal_act.apply(topo, eff_ctx, PerformanceProfile::Balanced, true, true, 1250000, calm_tel);
        assert(!causal_act.stats().vm_or_storage_active);

        // Pressure-free Interactive & Gaming must ALSO stay false so CausalVerifier never latches prematurely!
        causal_act.apply(topo, inter_ctx, PerformanceProfile::Balanced, true, true, 1251000, calm_tel);
        assert(!causal_act.stats().vm_or_storage_active);
        causal_act.apply(topo, game_ctx, PerformanceProfile::Balanced, true, true, 1252000, calm_tel);
        assert(!causal_act.stats().vm_or_storage_active);

        // Engage real file-refault pressure -> vm_or_storage_active becomes true!
        StorageMemoryTelemetry pressure_tel = calm_tel;
        pressure_tel.thrashing_pressure = 0.50;
        pressure_tel.refault_file_per_sec = 1200.0;
        causal_act.apply(topo, inter_ctx, PerformanceProfile::Balanced, true, true, 1255000, pressure_tel);
        assert(causal_act.stats().vm_or_storage_active);
    }

    (void)baseline.rollback_all();
    assert(!baseline.has_active_mutations());
    assert(read_file(mglru_en) == "0x0007");
    assert(read_file(mglru) == "250");
    assert(read_file(ra_path) == "128");
    (void)::unsetenv("COREFLOW_TEST_STATE_DIR");
    fs::remove_all(root);
    std::cout << "v5/v6.3 StorageMemoryActuator tests passed (including Law 5 causal intervention signal)\n";
    return 0;
}
