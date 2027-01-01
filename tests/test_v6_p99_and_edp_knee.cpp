/**
 * @file test_v6_p99_and_edp_knee.cpp
 * @brief Phase 3 Unit Tests: Per-Frame p99 Deadline Control (anti-false-boost static/LTPO idle
 *        + fail-closed non-LTPO) & Online Silicon EDP Knee Discovery (CFEDP1 numerical safety,
 *        C0 blend, Zero-Wear POSIX parent-dir fsync persistence, and OTA reset).
 * @license Apache-2.0
 */
#include "coreflow/v5/thread_scheduler.hpp"
#include "coreflow/v6/edp_knee_calibrator.hpp"
#include "coreflow/v6/frame_pacing_sensor.hpp"
#include "coreflow/v6/thermal_twin_store.hpp"

#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <string>
#include <unistd.h>

namespace fs = std::filesystem;
using namespace coreflow::v5;
using namespace coreflow::v6;

namespace {

fs::path make_temp_dir(const std::string& tag) {
    const fs::path dir = fs::temp_directory_path() /
                         ("coreflow_p99_edp_" + tag + "_" + std::to_string(::getpid()));
    std::error_code ec;
    fs::remove_all(dir, ec);
    fs::create_directories(dir, ec);
    assert(!ec);
    return dir;
}

void write_text(const fs::path& p, const std::string& content) {
    std::error_code ec;
    fs::create_directories(p.parent_path(), ec);
    std::ofstream out(p, std::ios::trunc);
    assert(out.is_open());
    out << content;
}

void test_p99_deadline_estimation_trim_rescue_and_cadence_switch() {
    const fs::path tmp = make_temp_dir("p99_ctrl");
    const fs::path sys = tmp / "sys";
    const fs::path proc = tmp / "proc";
    const fs::path sde_fps = sys / "class/drm/card0/sde-crtc-0/measured_fps";
    write_text(sde_fps, "fps: 120.0 duration: 1000.0 frame_count: 120\n");

    FramePacingSensor sensor;
    sensor.discover(sys.string(), proc.string());
    assert(sensor.verified());

    // 1. Smooth 120 FPS with light render load (0.45) & tiny runqueue delay (0.2ms) -> p99 <= 0.80 -> smooth trim
    uint64_t now_ms = 1000ULL;
    FramePacingSample s{};
    for (int i = 0; i < 6; ++i) {
        now_ms += 1000ULL;
        s = sensor.sample(120U, now_ms, true, nullptr, false, 0.2, 0.45);
    }
    assert(s.available && s.p99_available);
    assert(std::abs(s.frame_budget_ms - (1000.0 / 120.0)) < 0.05);
    assert(s.p99_deadline_util > 0.35 && s.p99_deadline_util <= 0.70);

    ThreadDemandContext base_demand{};
    base_demand.little_capacity = 384;
    base_demand.mid_capacity = 768;
    base_demand.big_capacity = 1024;
    base_demand.refresh_hz = 120;
    base_demand.cpu_psi = 5.0;
    base_demand.gpu_busy_pct = 35.0;
    base_demand.render_pressure = 0.35;
    base_demand.jank_ratio = -1.0;
    base_demand.p99_deadline_util = -1.0; // fail-closed / neutral reference

    const auto t_neutral = ThreadSchedulerActuator::compute_target(
        ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, base_demand);

    ThreadDemandContext comfy_demand = base_demand;
    comfy_demand.p99_deadline_util = s.p99_deadline_util;
    const auto t_comfy = ThreadSchedulerActuator::compute_target(
        ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, comfy_demand);
    assert(t_comfy.util_min < t_neutral.util_min);

    // 2. Tail spike via runqueue starvation (4.5ms delay even while FPS is still ~119!) -> p99 >= 0.92 -> rescue
    write_text(sde_fps, "fps: 118.5 duration: 1000.0 frame_count: 118\n");
    now_ms += 1000ULL;
    s = sensor.sample(120U, now_ms, true, nullptr, false, 4.5, 0.72);
    assert(s.p99_available && s.p99_deadline_util >= 1.15);

    ThreadDemandContext rescue_demand = base_demand;
    rescue_demand.jank_ratio = 0.0; // average FPS still looks smooth!
    rescue_demand.p99_deadline_util = s.p99_deadline_util;
    const auto t_rescue = ThreadSchedulerActuator::compute_target(
        ContextMode::Interactive, PerformanceProfile::Balanced, 1.0, false, rescue_demand);
    assert(t_rescue.util_min > t_neutral.util_min + 30U);

    // 3. Cadence switch 120 Hz UI -> smooth 60 FPS game resets p99 ring cleanly (no stale 120 Hz pollution)
    write_text(sde_fps, "fps: 60.0 duration: 1000.0 frame_count: 60\n");
    for (int i = 0; i < 4; ++i) {
        now_ms += 1000ULL;
        s = sensor.sample(120U, now_ms, true, nullptr, false, 0.4, 0.50);
    }
    assert(s.p99_available);
    assert(std::abs(s.frame_budget_ms - (1000.0 / 60.0)) < 0.05);
    assert(s.p99_deadline_util < 0.70);

    // 4. Multi-CRTC dynamic selection (Qualcomm Android 15): when secondary sde-crtc-1 reads 0.0
    //    while active primary sde-crtc-0 reads 119.5 fps, sensor MUST pick the active non-zero CRTC!
    {
        const fs::path mtmp = make_temp_dir("p99_multi_crtc");
        const fs::path msys = mtmp / "sys";
        const fs::path mproc = mtmp / "proc";
        const fs::path crtc0 = msys / "class/drm/card0/sde-crtc-0/measured_fps";
        const fs::path crtc1 = msys / "class/drm/card0/sde-crtc-1/measured_fps";
        write_text(crtc0, "fps: 119.5 duration: 1000.0 frame_count: 119\n");
        write_text(crtc1, "fps: 0.0 duration: 1000.0 frame_count: 0\n");
        FramePacingSensor msensor;
        msensor.discover(msys.string(), mproc.string());
        uint64_t t_ms = 5000ULL;
        FramePacingSample ms{};
        for (int i = 0; i < 4; ++i) {
            t_ms += 1000ULL;
            ms = msensor.sample(120U, t_ms, true, nullptr, false, 0.2, 0.50);
        }
        assert(ms.available && ms.measured_fps > 110.0);
        assert(ms.p99_available);
        std::error_code mec;
        fs::remove_all(mtmp, mec);
    }

    // MediaTek /sys/kernel/fpsgo/fstb/fpsgo_status tabular output with hex bufID ("0x...")
    {
        const fs::path ftmp = make_temp_dir("mtk_fpsgo_status");
        const fs::path fsys = ftmp / "sys";
        const fs::path fproc = ftmp / "proc";
        write_text(fsys / "kernel/fpsgo/fstb/fpsgo_status",
                   "tid     bufID           name            currentFPS      targetFPS       self_time\n"
                   "19204   0x0000007b12a0  RenderThread    59              60              16600\n"
                   "19288   0x0000007b12ff  SurfaceView     0               60              0\n");
        FramePacingSensor fsensor;
        fsensor.discover(fsys.string(), fproc.string());
        uint64_t t_ms = 10000ULL;
        FramePacingSample fs_out{};
        for (int i = 0; i < 4; ++i) {
            t_ms += 1000ULL;
            fs_out = fsensor.sample(60U, t_ms, true, nullptr, false, 0.2, 0.50);
        }
        assert(fs_out.available && fs_out.measured_fps >= 58.0 && fs_out.measured_fps <= 60.0);
        assert(fs_out.p99_available);
        std::error_code fec;
        fs::remove_all(ftmp, fec);
    }

    std::error_code ec;
    fs::remove_all(tmp, ec);
    std::cout << "[PASS] Per-frame p99 deadline estimation, proportional trim/rescue, cadence shift & multi-CRTC\n";
}

void test_p99_anti_false_boost_static_ltpo_and_non_ltpo_fail_closed() {
    // Part A: Tier-A / LTPO static screen drop (120 FPS -> 1..8 FPS) MUST NOT trigger false +22% boost!
    {
        const fs::path tmp = make_temp_dir("p99_ltpo_idle");
        const fs::path sys = tmp / "sys";
        const fs::path proc = tmp / "proc";
        const fs::path sde_fps = sys / "class/drm/card0/sde-crtc-0/measured_fps";
        write_text(sde_fps, "fps: 120.0 duration: 1000.0 frame_count: 120\n");

        FramePacingSensor sensor;
        sensor.discover(sys.string(), proc.string());
        uint64_t now_ms = 1000ULL;
        for (int i = 0; i < 5; ++i) {
            now_ms += 1000ULL;
            (void)sensor.sample(120U, now_ms, true, nullptr, false, 0.2, 0.50);
        }

        // 1) Screen becomes static with screen_idle_hint = true and LTPO drops to 10 FPS:
        write_text(sde_fps, "fps: 10.0 duration: 1000.0 frame_count: 10\n");
        now_ms += 1000ULL;
        auto s_idle = sensor.sample(120U, now_ms, true, nullptr, true, 0.1, 0.02);
        assert(!s_idle.p99_available && s_idle.p99_deadline_util < 0.0);

        // 2) Even if active_workload=true & screen_idle_hint=false while LTPO sits at 1.0 FPS (static reading):
        write_text(sde_fps, "fps: 1.0 duration: 1000.0 frame_count: 1\n");
        now_ms += 1000ULL;
        auto s_ltpo1 = sensor.sample(120U, now_ms, true, nullptr, false, 0.1, 0.02);
        assert(!s_ltpo1.p99_available && s_ltpo1.p99_deadline_util < 0.0 && s_ltpo1.jank_ratio < 0.0);

        // 3) Returning to active 120 FPS starts fresh without any 1000ms/100ms stale spike in ring!
        write_text(sde_fps, "fps: 120.0 duration: 1000.0 frame_count: 120\n");
        FramePacingSample s_resume{};
        for (int i = 0; i < 4; ++i) {
            now_ms += 1000ULL;
            s_resume = sensor.sample(120U, now_ms, true, nullptr, false, 0.2, 0.50);
        }
        assert(s_resume.p99_available && s_resume.p99_deadline_util < 0.70);

        std::error_code ec;
        fs::remove_all(tmp, ec);
    }

    // Part B: Fixed-Hz non-LTPO Tier-B panel MUST stay strictly fail-closed on p99 before & after quarantine
    {
        const fs::path tmp = make_temp_dir("p99_non_ltpo");
        const fs::path sys = tmp / "sys";
        const fs::path proc = tmp / "proc";
        const fs::path panel_fps = sys / "class/panel/panel/fps";
        write_text(panel_fps, "120\n");

        FramePacingSensor sensor;
        sensor.discover(sys.string(), proc.string());
        assert(!sensor.verified());

        uint64_t now_ms = 1000ULL;
        // During active probation: strictly fail-closed
        for (int i = 0; i < 4; ++i) {
            now_ms += 1000ULL;
            const auto s = sensor.sample(120U, now_ms, true, nullptr, false, 0.2, 0.50);
            assert(!s.p99_available && s.p99_deadline_util < 0.0 && s.jank_ratio < 0.0);
        }
        // 3 static-idle probes at 120 Hz -> permanently quarantined fail-closed
        for (int i = 0; i < 3; ++i) {
            now_ms += 1000ULL;
            (void)sensor.sample(120U, now_ms, false, nullptr, true, 0.0, 0.0);
        }
        assert(sensor.quarantined_fixed_hz());
        now_ms += 1000ULL;
        const auto s_post = sensor.sample(120U, now_ms, true, nullptr, false, 0.2, 0.50);
        assert(!s_post.p99_available && s_post.p99_deadline_util < 0.0 && s_post.quarantined_fixed_hz);

        std::error_code ec;
        fs::remove_all(tmp, ec);
    }

    // Part C: Demand-Gated LTPO / Slow-Scroll Idle Guard (PARROTPRO v6.1.2 field regression)
    //         38.9 fps on 60 Hz panel at light render_load_ratio=0.14 + rq=0.02ms is content-driven
    //         (coasting scroll / reading), NOT starvation -> jank_ratio stays neutral (-1.0).
    //         Same 38.9 fps at heavy render_load_ratio=0.55 -> genuine jank detected (> 0.30).
    {
        const fs::path tmp = make_temp_dir("p99_ltpo_demand_gate");
        const fs::path sys = tmp / "sys";
        const fs::path proc = tmp / "proc";
        const fs::path sde_fps = sys / "class/drm/card0/sde-crtc-0/measured_fps";
        write_text(sde_fps, "fps: 38.9 duration: 1000.0 frame_count: 39\n");

        FramePacingSensor sensor;
        sensor.discover(sys.string(), proc.string());
        assert(sensor.verified());

        const auto s_light = sensor.sample(60U, 2000ULL, true, nullptr, false, 0.02, 0.14);
        assert(s_light.available && s_light.jank_ratio < 0.0 && !s_light.p99_available);

        const auto s_heavy = sensor.sample(60U, 3000ULL, true, nullptr, false, 0.50, 0.55);
        assert(s_heavy.available && s_heavy.jank_ratio >= 0.30);

        // Zero-Starvation UI Guard (PARROTPRO v6.2.2 diag): GPU 0% + rq 0.10ms + render_load 0.45
        // during static reading / UI transition -> must stay neutral (-1.0) so uclampBias stays clean.
        const auto s_zero_starv = sensor.sample(60U, 4000ULL, true, nullptr, false, 0.10, 0.45, 0.0);
        assert(s_zero_starv.available && s_zero_starv.jank_ratio < 0.0);

        // Same render_load with active GPU workload (42%) -> genuine jank still detected!
        const auto s_gpu_loaded = sensor.sample(60U, 5000ULL, true, nullptr, false, 0.10, 0.45, 42.0);
        assert(s_gpu_loaded.available && s_gpu_loaded.jank_ratio >= 0.30);

        // Light UI compositor / chat typing (PARROTPRO v6.2.5 diag): GPU 20% + rq 0.013ms + render_load 0.42
        // -> zero scheduler contention, must stay neutral (-1.0) so FrameJankRescue does not spam.
        const auto s_chat_ui = sensor.sample(60U, 6000ULL, true, nullptr, false, 0.013, 0.42, 20.0);
        assert(s_chat_ui.available && s_chat_ui.jank_ratio < 0.0);

        // Same light GPU (20%) WITH real CPU runqueue contention (0.80ms) -> genuine jank detected!
        const auto s_chat_starved = sensor.sample(60U, 7000ULL, true, nullptr, false, 0.80, 0.42, 20.0);
        assert(s_chat_starved.available && s_chat_starved.jank_ratio >= 0.30);

        std::error_code ec;
        fs::remove_all(tmp, ec);
    }

    std::cout << "[PASS] Anti-false-boost on static screen / LTPO idle and strict fail-closed non-LTPO\n";
}

void feed_silicon_curve(EdpKneeCalibrator& cal,
                        double p_idle_mw,
                        double k_dyn_mw,
                        double alpha,
                        int reps_per_level) {
    static constexpr double kScales[7] = {0.30, 0.42, 0.54, 0.66, 0.78, 0.88, 0.96};
    uint64_t now_ms = 10000ULL;
    for (int r = 0; r < reps_per_level; ++r) {
        for (double s : kScales) {
            now_ms += 6000ULL; // steady-state spacing (> 5s transient gate)
            EdpObservation obs{};
            obs.now_ms = now_ms;
            obs.effective_scale = s;
            obs.power_mw = p_idle_mw + k_dyn_mw * std::pow(s, alpha);
            obs.power_available = true;
            obs.charging = false;
            obs.screen_off = false;
            cal.observe(obs);
        }
    }
}

void test_edp_knee_discovery_across_silicon_archetypes_and_c0_blend() {
    // 1. Steep-voltage silicon (Exynos-like, alpha = 2.40) -> lower EDP knee
    EdpKneeCalibrator steep;
    steep.initialize("", "6.6.30", "EXYNOS");
    feed_silicon_curve(steep, 650.0, 4500.0, 2.40, 8);
    const auto s_steep = steep.snapshot();
    assert(s_steep.calibrated && s_steep.confidence >= 70U && s_steep.blend >= 0.99);
    assert(s_steep.power_exponent >= 2.15 && s_steep.power_exponent <= 2.65);
    assert(s_steep.knee_scale >= 0.55 && s_steep.knee_scale <= 0.75);

    // 2. Flagship silicon (Snapdragon-like, alpha = 2.10) -> mid-upper EDP knee
    EdpKneeCalibrator flagship;
    flagship.initialize("", "6.6.30", "SNAPDRAGON");
    feed_silicon_curve(flagship, 650.0, 4200.0, 2.10, 8);
    const auto s_flag = flagship.snapshot();
    assert(s_flag.calibrated && s_flag.confidence >= 70U);
    assert(s_flag.power_exponent >= 1.90 && s_flag.power_exponent <= 2.35);
    assert(s_flag.knee_scale >= 0.65 && s_flag.knee_scale <= 0.85);
    assert(s_flag.knee_scale > s_steep.knee_scale);

    // 3. Flat low-voltage silicon (Budget 4GB, alpha = 1.55) -> high knee clamped <= 0.88
    EdpKneeCalibrator budget;
    budget.initialize("", "5.4.210", "BUDGET4G");
    feed_silicon_curve(budget, 550.0, 2200.0, 1.55, 8);
    const auto s_bud = budget.snapshot();
    assert(s_bud.calibrated && s_bud.confidence >= 70U);
    assert(s_bud.power_exponent >= 1.35 && s_bud.power_exponent <= 1.75);
    assert(s_bud.knee_scale >= 0.84 && s_bud.knee_scale <= 0.88);

    // 4. Charging & screen-off samples NEVER pollute an uncalibrated calibrator
    EdpKneeCalibrator chg_only;
    chg_only.initialize("", "6.6.30", "CHG");
    uint64_t now_ms = 10000ULL;
    for (int i = 0; i < 40; ++i) {
        now_ms += 6000ULL;
        EdpObservation obs{};
        obs.now_ms = now_ms;
        obs.effective_scale = 0.30 + (i % 7) * 0.11;
        obs.power_mw = 6000.0;
        obs.power_available = true;
        obs.charging = (i % 2 == 0);
        obs.screen_off = (i % 2 == 1);
        chg_only.observe(obs);
    }
    assert(!chg_only.snapshot().calibrated && chg_only.snapshot().total_samples == 0U);

    std::cout << "[PASS] Online silicon EDP knee discovery across steep/flagship/budget silicon & C0 blend\n";
}

void test_edp_numerical_safety_and_fail_closed_degenerate_curves() {
    static constexpr double kScales[7] = {0.30, 0.42, 0.54, 0.66, 0.78, 0.88, 0.96};

    // 1. Flat constant power curve (P = 2000 mW everywhere) -> MUST fail closed (calibrated = false)
    {
        EdpKneeCalibrator flat;
        flat.initialize("", "6.6.30", "FLAT");
        uint64_t now_ms = 10000ULL;
        for (int r = 0; r < 6; ++r) {
            for (double s : kScales) {
                now_ms += 6000ULL;
                flat.observe({now_ms, s, 2000.0, true, false, false});
            }
        }
        const auto snap = flat.snapshot();
        assert(!snap.calibrated && snap.confidence < 50U);
        assert(std::isfinite(snap.effective_exponent) && std::abs(snap.effective_exponent - 1.8) < 1e-9);
    }

    // 2. Inverted / non-monotonic curve (power drops as scale increases) -> MUST fail closed
    {
        EdpKneeCalibrator inv;
        inv.initialize("", "6.6.30", "INVERTED");
        uint64_t now_ms = 10000ULL;
        for (int r = 0; r < 6; ++r) {
            for (double s : kScales) {
                now_ms += 6000ULL;
                inv.observe({now_ms, s, 4500.0 - s * 2800.0, true, false, false});
            }
        }
        const auto snap = inv.snapshot();
        assert(!snap.calibrated && snap.confidence < 50U);
    }

    // 3. Wildly noisy curve (±65% alternating swings in every bin) -> MUST fail closed
    {
        EdpKneeCalibrator noisy;
        noisy.initialize("", "6.6.30", "NOISY");
        uint64_t now_ms = 10000ULL;
        for (int r = 0; r < 10; ++r) {
            for (double s : kScales) {
                now_ms += 6000ULL;
                const double base_p = 650.0 + 3500.0 * std::pow(s, 2.0);
                const double p = (r % 2 == 0) ? (base_p * 1.65) : (base_p * 0.35);
                noisy.observe({now_ms, s, std::max(200.0, p), true, false, false});
            }
        }
        const auto snap = noisy.snapshot();
        assert(!snap.calibrated && snap.confidence < 50U);
    }

    // 4. Garbage / NaN / Inf / tiny-power-near-P_base inputs -> zero NaN/Inf, strictly bounded
    {
        EdpKneeCalibrator edge;
        edge.initialize("", "6.6.30", "EDGE");
        edge.observe({1000ULL, NAN, 2000.0, true, false, false});
        edge.observe({7000ULL, 0.5, INFINITY, true, false, false});
        edge.observe({13000ULL, -1.0, -500.0, true, false, false});
        edge.observe({19000ULL, 0.30, 160.0, true, false, false});
        edge.observe({25000ULL, 0.30, 165.0, true, false, false});
        const auto snap = edge.snapshot();
        assert(!snap.calibrated);
        assert(std::isfinite(snap.knee_scale) && std::isfinite(snap.power_exponent));
    }

    std::cout << "[PASS] EdpKneeCalibrator numerical safety & fail-closed on flat/inverted/noisy/garbage curves\n";
}

void test_edp_zero_wear_cfedp1_persistence_and_ota_reset() {
    const fs::path tmp = make_temp_dir("cfedp1_persist");
    const fs::path state = tmp / "state";
    fs::create_directories(state);

    EdpKneeCalibrator cal;
    cal.initialize(state.string(), "6.6.30-android15", "BUILD_A");
    feed_silicon_curve(cal, 650.0, 4400.0, 2.25, 8);
    const auto orig = cal.snapshot();
    assert(orig.calibrated && orig.confidence >= 70U);

    // First ScreenOff flush writes CFEDP2 atomically with parent-dir fsync
    assert(cal.flush_if_significant());
    assert(cal.flush_count() == 1U);
    assert(fs::exists(state / "silicon_edp.map"));
    // Second call with no new drift -> Zero-Wear skip!
    assert(!cal.flush_if_significant());
    assert(cal.flush_count() == 1U);

    // Reload on SAME kernel & ROM -> restores calibrated knee & exponent immediately
    EdpKneeCalibrator reloaded;
    reloaded.initialize(state.string(), "6.6.30-android15", "BUILD_A");
    const auto rest = reloaded.snapshot();
    assert(rest.calibrated);
    assert(rest.confidence == orig.confidence);
    assert(std::abs(rest.knee_scale - orig.knee_scale) < 0.005);
    assert(std::abs(rest.power_exponent - orig.power_exponent) < 0.005);

    // Reload after OTA ROM update -> auto-resets & unlinks stale CFEDP2 map!
    EdpKneeCalibrator ota;
    ota.initialize(state.string(), "6.6.30-android15", "BUILD_B_OTA");
    assert(!ota.snapshot().calibrated);
    assert(ota.snapshot().total_samples == 0U);
    assert(!fs::exists(state / "silicon_edp.map"));

    // Legacy CFEDP1 file from pre-upgrade build -> auto-unlinked with zero manual user action!
    {
        std::ofstream legacy(state / "silicon_edp.map", std::ios::trunc);
        legacy << "CFEDP1\t6.6.30-android15\tBUILD_A\n"
               << "META\t8764\t1013.75\n"
               << "BIN\t0\t1200\t0.3200\t1600.00\t180.00\n"
               << "BIN\t7\t1200\t0.9400\t1500.00\t600.00\n";
    }
    assert(fs::exists(state / "silicon_edp.map"));
    EdpKneeCalibrator upgraded;
    upgraded.initialize(state.string(), "6.6.30-android15", "BUILD_A");
    assert(!upgraded.snapshot().calibrated);
    assert(upgraded.snapshot().total_samples == 0U);
    assert(!fs::exists(state / "silicon_edp.map"));

    // Poisoned/inverted CFEDP2 file (>= 500 samples, >= 4 bins, !calibrated) -> auto-self-heals on boot!
    {
        std::ofstream poisoned(state / "silicon_edp.map", std::ios::trunc);
        poisoned << "CFEDP2\t6.6.30-android15\tBUILD_A\n"
                 << "META\t1200\t1000.00\n"
                 << "BIN\t0\t300\t0.3000\t2200.00\t50.00\n"
                 << "BIN\t2\t300\t0.5000\t2100.00\t50.00\n"
                 << "BIN\t4\t300\t0.7000\t1900.00\t50.00\n"
                 << "BIN\t7\t300\t0.9400\t1600.00\t50.00\n";
    }
    assert(fs::exists(state / "silicon_edp.map"));
    EdpKneeCalibrator healed;
    healed.initialize(state.string(), "6.6.30-android15", "BUILD_A");
    assert(!healed.snapshot().calibrated);
    assert(healed.snapshot().total_samples == 0U);
    assert(!fs::exists(state / "silicon_edp.map"));

    std::error_code ec;
    fs::remove_all(tmp, ec);
    std::cout << "[PASS] CFEDP2 Zero-Wear atomic persistence, OTA reset, legacy CFEDP1 upgrade & self-heal\n";
}

void test_edp_rejects_idle_cstate_hispeed_spikes_and_handles_fuel_gauge_jitter() {
    // Replicates real PARROTPRO post-boot behavior:
    // 1. Idle C-state wakeups park scaling_cur_freq at 0.55..0.90 while CPU < 10% & GPU < 5%
    //    and power stays at ~1500 mW. These MUST NOT poison mid/high bins or invert monotonicity!
    // 2. Subsequent active workloads (with realistic ±4% fuel-gauge jitter) MUST converge cleanly.
    EdpKneeCalibrator cal;
    cal.initialize("", "6.1.75-android14-hyperos", "PARROTPRO");
    uint64_t now_ms = 10000ULL;

    static constexpr double kIdleSpikes[6] = {0.48, 0.58, 0.68, 0.78, 0.85, 0.92};
    for (int r = 0; r < 6; ++r) {
        for (double s : kIdleSpikes) {
            now_ms += 6000ULL;
            EdpObservation obs{};
            obs.now_ms = now_ms;
            obs.effective_scale = s;
            obs.power_mw = 1520.0 + static_cast<double>((r * 37) % 90);
            obs.power_available = true;
            obs.charging = false;
            obs.screen_off = false;
            obs.cpu_util_pct = 8.0;
            obs.gpu_busy_pct = 2.0;
            cal.observe(obs);
        }
    }
    // Idle C-state hispeed spikes must be completely ignored (0 samples in mid/high bins)
    assert(cal.snapshot().total_samples == 0U);
    assert(!cal.snapshot().calibrated);

    // Now feed active workloads across 7 bins with realistic ±4% fuel-gauge/backlight jitter
    static constexpr double kScales[7] = {0.30, 0.42, 0.54, 0.66, 0.78, 0.88, 0.96};
    for (int r = 0; r < 8; ++r) {
        for (size_t i = 0; i < 7U; ++i) {
            now_ms += 6000ULL;
            const double s = kScales[i];
            const double jitter = ((r + static_cast<int>(i)) % 2 == 0) ? 1.035 : 0.965;
            EdpObservation obs{};
            obs.now_ms = now_ms;
            obs.effective_scale = s;
            obs.power_mw = (650.0 + 4200.0 * std::pow(s, 2.15)) * jitter;
            obs.power_available = true;
            obs.charging = false;
            obs.screen_off = false;
            obs.cpu_util_pct = 25.0 + s * 55.0;
            obs.gpu_busy_pct = 18.0 + s * 60.0;
            cal.observe(obs);
        }
    }
    const auto snap = cal.snapshot();
    assert(snap.calibrated && snap.confidence >= 65U);
    assert(snap.power_exponent >= 1.90 && snap.power_exponent <= 2.45);
    assert(snap.knee_scale >= 0.60 && snap.knee_scale <= 0.85);

    std::cout << "[PASS] EdpKneeCalibrator rejects idle C-state hispeed spikes & converges with fuel-gauge jitter\n";
}

void test_edp_multi_hour_mixed_workload_and_rolling_ewma_adaptation() {
    // Replicates multi-hour PARROTPRO session (thousands of samples) mixing:
    // - Static idle floor (~980 mW)
    // - GPU-heavy gaming & moderate interactive loads across all scale bins
    // - Hundreds of brief CPU-only bursts with GPU idle (74% CPU, 6% GPU, 1013.75 mW)
    //   and unsettled transients (steady_state_ok = false)
    // Verifies siliconEdp stays calibrated (never collapses to fail_closed confidence=15)
    // AND bounded rolling EWMA (alpha >= 0.025) remains adaptive after >2000 samples.
    EdpKneeCalibrator cal;
    cal.initialize("", "6.6.118-android15-8", "PARROTPRO_HYPEROS3");
    uint64_t now_ms = 10000ULL;

    static constexpr double kScales[7] = {0.30, 0.42, 0.54, 0.66, 0.78, 0.88, 0.96};
    for (int round = 0; round < 320; ++round) { // > 2200 steady samples across 7 bins
        // 1. Calm idle sample anchoring static floor ~980 mW
        now_ms += 6000ULL;
        {
            EdpObservation idle{};
            idle.now_ms = now_ms;
            idle.effective_scale = 0.28;
            idle.power_mw = 980.0;
            idle.power_available = true;
            idle.cpu_util_pct = 8.0;
            idle.gpu_busy_pct = 2.0;
            idle.steady_state_checked = true;
            idle.steady_state_ok = true;
            cal.observe(idle);
        }

        // 2. Normal steady workloads (GPU-heavy upper bins + interactive mid/low bins)
        for (size_t i = 0; i < 7U; ++i) {
            now_ms += 6000ULL;
            const double s = kScales[i];
            EdpObservation obs{};
            obs.now_ms = now_ms;
            obs.effective_scale = s;
            obs.power_mw = 920.0 + 4000.0 * std::pow(s, 2.35);
            obs.power_available = true;
            obs.cpu_util_pct = 24.0 + s * 52.0;
            obs.gpu_busy_pct = 15.0 + s * 70.0;
            obs.steady_state_checked = true;
            obs.steady_state_ok = true;
            cal.observe(obs);
        }

        // 3. Inject PARROTPRO real-world anomaly: CPU 74.27%, GPU 6%, scale 0.85, power 1013.75 mW
        //    (both unsettled transient and high-scale near-idle-floor burst) -> MUST be rejected!
        now_ms += 6000ULL;
        {
            EdpObservation burst{};
            burst.now_ms = now_ms;
            burst.effective_scale = 0.85;
            burst.power_mw = 1013.75;
            burst.power_available = true;
            burst.cpu_util_pct = 74.27;
            burst.gpu_busy_pct = 6.0;
            burst.steady_state_checked = true;
            burst.steady_state_ok = true;
            cal.observe(burst);
        }
        now_ms += 6000ULL;
        {
            EdpObservation unsettled{};
            unsettled.now_ms = now_ms;
            unsettled.effective_scale = 0.92;
            unsettled.power_mw = 1400.0;
            unsettled.power_available = true;
            unsettled.cpu_util_pct = 68.0;
            unsettled.gpu_busy_pct = 10.0;
            unsettled.steady_state_checked = true;
            unsettled.steady_state_ok = false; // unsettled transient
            cal.observe(unsettled);
        }
    }

    const auto after_long = cal.snapshot();
    assert(after_long.total_samples >= 2000U);
    assert(after_long.calibrated && after_long.confidence >= 70U);
    assert(after_long.power_exponent >= 2.05 && after_long.power_exponent <= 2.65);
    assert(after_long.knee_scale >= 0.60 && after_long.knee_scale <= 0.85);

    // 4. Verify bounded rolling EWMA (alpha >= 0.025) adapts cleanly even after >2000 samples
    //    when shifting to a flatter silicon power curve (alpha = 1.55)
    for (int r = 0; r < 140; ++r) {
        for (double s : kScales) {
            now_ms += 6000ULL;
            EdpObservation obs{};
            obs.now_ms = now_ms;
            obs.effective_scale = s;
            obs.power_mw = 920.0 + 3600.0 * std::pow(s, 1.55);
            obs.power_available = true;
            obs.cpu_util_pct = 30.0 + s * 50.0;
            obs.gpu_busy_pct = 20.0 + s * 60.0;
            obs.steady_state_checked = true;
            obs.steady_state_ok = true;
            cal.observe(obs);
        }
    }
    const auto adapted = cal.snapshot();
    assert(adapted.calibrated && adapted.confidence >= 70U);
    assert(adapted.power_exponent < after_long.power_exponent - 0.35);

    std::cout << "[PASS] EdpKneeCalibrator survives multi-hour mixed workload & adapts via bounded rolling EWMA\n";
}

void test_thermal_twin_cftm1_persistence_and_ota_reset() {
    const fs::path tmp = make_temp_dir("thermal_twin_cftm1");
    const fs::path twin_file = tmp / "thermal_twin.map";

    ThermalTwinStore store;
    store.initialize(tmp.string(), "6.6.118-gki", "PARROTPRO_OS3");
    assert(!store.prior().valid);
    assert(store.prior().flush_count == 0U);

    // 1. Implausible / low-confidence observations are strictly ignored (Zero-Wear: no file written)
    store.observe_live_model(false, 2.5, 220.0, 80U);
    store.observe_live_model(true, 2.5, 220.0, 20U);   // confidence < 45
    store.observe_live_model(true, 0.1, 220.0, 85U);   // R_theta out of bounds
    store.observe_live_model(true, 2.5, 9000.0, 85U);  // tau_s out of bounds
    assert(!store.prior().valid);
    assert(!store.flush_if_significant());
    assert(!fs::exists(twin_file));

    // 2. Converged intrinsic chassis parameters (R_theta=2.65 C/W, tau=245s, conf=78) persist cleanly
    store.observe_live_model(true, 2.65, 245.0, 78U);
    assert(store.prior().valid);
    assert(store.flush_if_significant());
    assert(fs::exists(twin_file));
    assert(store.prior().flush_count == 1U);

    // Zero-Wear: sub-threshold drift (2.66 C/W, 247s, conf=80) does NOT rewrite flash!
    store.observe_live_model(true, 2.66, 247.0, 80U);
    assert(!store.flush_if_significant());
    assert(store.prior().flush_count == 1U);

    // Significant drift (>= kSignificantRDelta = 0.35 C/W across sustained observations) triggers atomic Zero-Wear update
    for (int i = 0; i < 15; ++i) {
        store.observe_live_model(true, 3.25, 247.0, 82U);
    }
    const double drifted_r = store.prior().r_theta_c_per_w;
    assert(drifted_r >= 3.10);
    assert(store.flush_if_significant());
    assert(store.prior().flush_count == 2U);

    // 3. Reload on identical kernel + ROM restores exact intrinsic (R_theta, tau_s, confidence)
    {
        ThermalTwinStore reloaded;
        reloaded.initialize(tmp.string(), "6.6.118-gki", "PARROTPRO_OS3");
        assert(reloaded.prior().valid);
        assert(std::abs(reloaded.prior().r_theta_c_per_w - drifted_r) < 1e-3);
        assert(std::abs(reloaded.prior().tau_s - store.prior().tau_s) < 0.1);
        assert(reloaded.prior().confidence == 82U);
    }

    // 4. Kernel or ROM OTA auto-invalidates CFTM1 cleanly
    {
        ThermalTwinStore ota;
        ota.initialize(tmp.string(), "6.6.130-gki", "PARROTPRO_OS3");
        assert(!ota.prior().valid);
        assert(!fs::exists(twin_file));
    }

    std::error_code ec;
    fs::remove_all(tmp, ec);
    std::cout << "[PASS] Persistent Digital Thermal Twin (CFTM1) round-trip, Zero-Wear drift & OTA invalidation\n";
}

} // namespace

void test_edp_unknown_gpu_is_not_treated_as_idle_gpu() {
    // Unavailable GPU counter (-1 sentinel) must not strengthen idle-C-state rejection.
    auto run = [](double gpu_pct) {
        EdpKneeCalibrator cal;
        cal.initialize("", "6.1.75-android14-hyperos", "PARROTPRO");
        uint64_t now_ms = 10000ULL;
        for (int r = 0; r < 6; ++r) {
            for (double sc : {0.58, 0.68, 0.78}) {
                now_ms += 6000ULL;
                EdpObservation obs{};
                obs.now_ms = now_ms;
                obs.effective_scale = sc;
                obs.power_mw = 1520.0;
                obs.power_available = true;
                obs.cpu_util_pct = 8.0;
                obs.gpu_busy_pct = gpu_pct;
                cal.observe(obs);
            }
        }
        return cal.snapshot().total_samples;
    };
    assert(run(2.0) == 0U);   // measured idle GPU + idle CPU: rejected
    assert(run(-1.0) > 0U);   // unknown GPU: idle classification not provable, not rejected
    std::cout << "[PASS] EdpKneeCalibrator distinguishes unknown GPU from measured idle GPU\n";
}

int main() {
    test_p99_deadline_estimation_trim_rescue_and_cadence_switch();
    test_p99_anti_false_boost_static_ltpo_and_non_ltpo_fail_closed();
    test_edp_knee_discovery_across_silicon_archetypes_and_c0_blend();
    test_edp_numerical_safety_and_fail_closed_degenerate_curves();
    test_edp_zero_wear_cfedp1_persistence_and_ota_reset();
    test_edp_rejects_idle_cstate_hispeed_spikes_and_handles_fuel_gauge_jitter();
    test_edp_unknown_gpu_is_not_treated_as_idle_gpu();
    test_edp_multi_hour_mixed_workload_and_rolling_ewma_adaptation();
    test_thermal_twin_cftm1_persistence_and_ota_reset();
    std::cout << "ALL V6 PHASE 3 P99 DEADLINE, SILICON EDP KNEE & THERMAL TWIN TESTS PASSED!\n";
    return 0;
}
