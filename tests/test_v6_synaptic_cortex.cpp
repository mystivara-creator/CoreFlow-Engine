#include "coreflow/v6/synaptic_cortex.hpp"

#include <cassert>
#include <cmath>
#include <iostream>

using namespace coreflow::v5;
using namespace coreflow::v6;

namespace {

CortexSensorFrame make_base_frame(uint64_t now_ms) {
    CortexSensorFrame f{};
    f.now_ms = now_ms;
    f.battery_available = true;
    f.battery_capacity_pct = 75;
    f.discharging = true;
    f.charging = false;
    f.battery_temp_c = 34.0;
    f.effective_chassis_c = 34.0;
    f.soc_temp_c = 41.0;
    f.ambient_c = 26.0;
    f.avail_ram_ratio = 0.45;
    f.cpu_util_valid = true;
    f.cpu_util_pct = 15.0;
    f.gpu_busy_pct = 10.0;
    return f;
}

} // namespace

int main() {
    SynapticCortex cortex;

    // 1. Exact real-world MT6769 field regression:
    //    io.coreflow.companion (SkiaVK Liquid Glass blur, 70% GPU, 22% CPU, Discharging 39.6C)
    //    MUST NEVER enter Gaming3D AND MUST NEVER allow auto bypass charging!
    {
        uint64_t ts = 10000ULL;
        for (int i = 0; i < 10; ++i, ts += 1000ULL) {
            auto f = make_base_frame(ts);
            f.foreground_pid = 25349;
            f.foreground_package = "io.coreflow.companion";
            f.graphics_api = ForegroundGraphicsApi::SkiaVk;
            f.gpu_busy_pct = 72.0;
            f.cpu_util_pct = 22.0;
            f.render_pressure = 0.75;
            f.battery_temp_c = 39.6;
            f.effective_chassis_c = 39.6;
            f.discharging = true;
            f.charging = false;
            f.app_dna_samples = 766U;
            f.app_dna_bias = 0.78;
            f.app_dna_efficiency_weight = 1.15;

            const auto c = cortex.evaluate(f);
            assert(!c.allow_gaming_mode);
            assert(!c.allow_performance_governor);
            assert(!c.allow_auto_bypass_charging);
            assert(c.dominant_intent != CortexIntent::Gaming3D);
            assert((c.veto_mask & CortexVeto::kNonGameWorkload) != 0U);
            assert((c.veto_mask & CortexVeto::kUnplugged) != 0U);
            assert(c.coherence_score < 1.0); // Detects Graphics blur vs Context UI contradiction
            assert(cortex.snapshot().context_belief.gaming_prob == 0.0);
        }
    }

    // 2. Unknown third-party UI app using SkiaVK blur (NOT on any hardcoded package list!)
    //    is still cleanly vetoed from Gaming3D solely by Graphics API physics.
    {
        cortex.reset();
        uint64_t ts = 30000ULL;
        for (int i = 0; i < 10; ++i, ts += 1000ULL) {
            auto f = make_base_frame(ts);
            f.foreground_pid = 30001;
            f.foreground_package = "com.unknown.liquidglass.reader";
            f.graphics_api = ForegroundGraphicsApi::SkiaVk;
            f.gpu_busy_pct = 82.0;
            f.cpu_util_pct = 38.0;
            const auto c = cortex.evaluate(f);
            assert(!c.allow_gaming_mode);
            assert((c.veto_mask & CortexVeto::kNonGameWorkload) != 0U);
        }
    }

    // 3. Unknown app with GPU-only blur/canvas (75% GPU) + idle CPU (18%) + unknown graphics API:
    //    Neuron 3 (CPUxGPU load coherence) inhibits false Gaming latch.
    {
        cortex.reset();
        uint64_t ts = 50000ULL;
        for (int i = 0; i < 10; ++i, ts += 1000ULL) {
            auto f = make_base_frame(ts);
            f.foreground_pid = 30002;
            f.foreground_package = "com.unknown.shaderwallpaper";
            f.graphics_api = ForegroundGraphicsApi::Unknown;
            f.gpu_busy_pct = 75.0;
            f.cpu_util_pct = 18.0;
            const auto c = cortex.evaluate(f);
            assert(!c.allow_gaming_mode);
            assert(cortex.snapshot().context_belief.neurons.load_coherence < 0.0);
        }
    }

    // 4. Genuine 3D Game (verified 3D engine thread + Vulkan + coherent CPU/GPU + cool 35.5C):
    //    Fast 2-step Bayesian latch, demand-gated performance governor, warm veto at 38.5C,
    //    outdoor ambient shift hard thermal veto, and smooth unlatch in idle lobby.
    {
        cortex.reset();
        uint64_t ts = 70000ULL;
        auto make_game = [&](uint64_t t) {
            auto f = make_base_frame(t);
            f.foreground_pid = 40001;
            f.foreground_package = "com.miHoYo.GenshinImpact";
            f.has_game_thread = true;
            f.graphics_api = ForegroundGraphicsApi::Vulkan;
            f.gpu_busy_pct = 62.0;
            f.cpu_util_pct = 54.0;
            f.render_pressure = 0.78;
            f.measured_fps = 59.0;
            f.p99_deadline_util = 0.90;
            f.frame_pacing_verified = true;
            f.touch_active = true;
            f.ms_since_last_touch = 200ULL;
            f.battery_temp_c = 35.5;
            f.effective_chassis_c = 35.5;
            return f;
        };

        // Tick 1: belief rises rapidly (alpha_up = 0.58)
        auto c1 = cortex.evaluate(make_game(ts));
        assert(!c1.allow_gaming_mode); // Needs >= 2 steps for stability
        // Rapid <750ms jitter tick MUST NOT pump belief prematurely
        auto c_jitter = cortex.evaluate(make_game(ts + 200ULL));
        assert(!c_jitter.allow_gaming_mode);

        // Tick 2 (+1000ms): belief crosses >= 0.70 -> latches Gaming3D & allows performance governor!
        ts += 1000ULL;
        auto c2 = cortex.evaluate(make_game(ts));
        assert(c2.allow_gaming_mode);
        assert(c2.allow_performance_governor);
        assert(c2.dominant_intent == CortexIntent::Gaming3D);
        assert(cortex.snapshot().context_belief.gaming_prob >= 0.70);

        // Warm chassis (38.5C): keeps Gaming3D active, but ThermalGanglion vetoes performance governor!
        ts += 1000ULL;
        auto f_warm = make_game(ts);
        f_warm.battery_temp_c = 38.5;
        f_warm.effective_chassis_c = 38.5;
        auto c_warm = cortex.evaluate(f_warm);
        assert(c_warm.allow_gaming_mode);
        assert(!c_warm.allow_performance_governor);
        assert((c_warm.veto_mask & CortexVeto::kThermalWarm) != 0U);
        assert((c_warm.veto_mask & CortexVeto::kThermalHard) == 0U);

        // High-ambient outdoor shift (ambient=40C -> 1.5C shift -> hard thermal guard trips at 40.5C!)
        ts += 1000ULL;
        auto f_outdoor = make_game(ts);
        f_outdoor.ambient_c = 40.0;
        f_outdoor.battery_temp_c = 40.6;
        f_outdoor.effective_chassis_c = 40.6;
        auto c_outdoor = cortex.evaluate(f_outdoor);
        assert((c_outdoor.veto_mask & CortexVeto::kThermalHard) != 0U);
        assert(!c_outdoor.allow_speculative_boost);
        assert(c_outdoor.dominant_intent == CortexIntent::ThermalGuard);
        assert(c_outdoor.bottleneck == WorkloadBottleneck::ThermalLimited);

        // Single brief loading-screen dip must NOT flap out of Gaming3D immediately
        ts += 1000ULL;
        auto f_dip = make_game(ts);
        f_dip.gpu_busy_pct = 8.0;
        f_dip.cpu_util_pct = 12.0;
        f_dip.render_pressure = 0.10;
        f_dip.measured_fps = 10.0;
        auto c_dip1 = cortex.evaluate(f_dip);
        assert(c_dip1.allow_gaming_mode); // Hysteresis holds across 1s dip

        // Sustained idle lobby (4+ ticks) unlatches Gaming3D cleanly EVEN without frame_pacing_verified!
        f_dip.frame_pacing_verified = false;
        f_dip.measured_fps = 0.0;
        for (int k = 0; k < 5; ++k) {
            ts += 1000ULL;
            f_dip.now_ms = ts;
            c_dip1 = cortex.evaluate(f_dip);
        }
        assert(!c_dip1.allow_gaming_mode);
        assert(cortex.snapshot().context_belief.gaming_prob <= 0.36);

        // Instant foreground-switch sync via notify_foreground_change() (200ms fast path parity)
        ts += 1000ULL;
        (void)cortex.evaluate(make_game(ts));
        ts += 1000ULL;
        assert(cortex.evaluate(make_game(ts)).allow_gaming_mode);
        cortex.notify_foreground_change(40099, "com.android.settings");
        assert(!cortex.snapshot().consensus.allow_gaming_mode);
        assert(!cortex.snapshot().consensus.allow_performance_governor);
        assert(cortex.snapshot().context_belief.gaming_prob == 0.0);
    }

    // 5. Genuine unrecognized indie 3D game (no Unity/UE thread name, but OpenGLES + coherent
    //    GPU=72% + CPU=45% + active FPS/render + touch) latches smoothly after ~5s.
    {
        cortex.reset();
        uint64_t ts = 120000ULL;
        CortexConsensus last{};
        for (int i = 0; i < 6; ++i, ts += 1000ULL) {
            auto f = make_base_frame(ts);
            f.foreground_pid = 40002;
            f.foreground_package = "com.indie.customengine3d";
            f.has_game_thread = false;
            f.graphics_api = ForegroundGraphicsApi::OpenGles;
            f.gpu_busy_pct = 72.0;
            f.cpu_util_pct = 45.0;
            f.render_pressure = 0.72;
            f.measured_fps = 58.0;
            f.p99_deadline_util = 0.80;
            f.frame_pacing_verified = true;
            f.touch_active = true;
            f.ms_since_last_touch = 300ULL;
            last = cortex.evaluate(f);
            if (i < 2) assert(!last.allow_gaming_mode); // Never snaps instantly without sustained evidence
        }
        assert(last.allow_gaming_mode);
        assert(last.dominant_intent == CortexIntent::Gaming3D);
    }

    // 6. Power Ganglion: Plugged-in vs Discharging vs Active Bypass ("Not charging") + SOC 20/25% floor
    {
        cortex.reset();
        auto f = make_base_frame(200000ULL);
        // 6a) Charging at 70% -> bypass allowed
        f.charging = true;
        f.discharging = false;
        f.battery_capacity_pct = 70;
        auto c = cortex.evaluate(f);
        assert(c.allow_auto_bypass_charging);
        assert((c.veto_mask & CortexVeto::kUnplugged) == 0U);

        // 6b) Kernel reports "Not charging" while bypass is latched on plugged cable -> still allowed!
        f.now_ms = 201000ULL;
        f.charging = false;
        f.discharging = false;
        f.bypass_currently_active = true;
        c = cortex.evaluate(f);
        assert(c.allow_auto_bypass_charging);

        // 6c) Cable unplugged -> status becomes "Discharging" -> instant kUnplugged veto!
        f.now_ms = 202000ULL;
        f.discharging = true;
        c = cortex.evaluate(f);
        assert(!c.allow_auto_bypass_charging);
        assert((c.veto_mask & CortexVeto::kUnplugged) != 0U);

        // 6d) SOC <= 20% latches kLowSocFloor, holds at 23%, releases at 25%
        f.now_ms = 203000ULL;
        f.charging = true;
        f.discharging = false;
        f.bypass_currently_active = false;
        f.battery_capacity_pct = 20;
        c = cortex.evaluate(f);
        assert(!c.allow_auto_bypass_charging);
        assert((c.veto_mask & CortexVeto::kLowSocFloor) != 0U);

        f.now_ms = 204000ULL;
        f.battery_capacity_pct = 23;
        c = cortex.evaluate(f);
        assert(!c.allow_auto_bypass_charging);

        f.now_ms = 205000ULL;
        f.battery_capacity_pct = 25;
        c = cortex.evaluate(f);
        assert(c.allow_auto_bypass_charging);
        assert((c.veto_mask & CortexVeto::kLowSocFloor) == 0U);
    }

    // 7. Memory Storm Veto + Bottleneck Separation (MemoryBound & CpuStarved)
    {
        cortex.reset();
        auto f = make_base_frame(300000ULL);
        f.foreground_pid = 50001;
        f.foreground_package = "com.example.heavyapp";
        f.direct_reclaim_storm = true;
        f.mem_psi = 22.0;
        f.avail_ram_ratio = 0.12;
        auto c = cortex.evaluate(f);
        assert(!c.allow_memory_prefetch);
        assert((c.veto_mask & CortexVeto::kMemoryStorm) != 0U);
        assert(c.dominant_intent == CortexIntent::MemoryDefense);
        assert(c.bottleneck == WorkloadBottleneck::MemoryBound);

        // CPU starvation separation (high runqueue_delay + cpu_psi, low GPU)
        f.now_ms = 301000ULL;
        f.direct_reclaim_storm = false;
        f.mem_psi = 0.0;
        f.avail_ram_ratio = 0.50;
        f.cpu_util_pct = 82.0;
        f.cpu_psi_valid = true;
        f.cpu_psi = 32.0;
        f.runqueue_delay_ms = 7.5;
        f.starvation_pressure = 0.85;
        f.gpu_busy_pct = 12.0;
        c = cortex.evaluate(f);
        assert(c.allow_memory_prefetch);
        assert(c.bottleneck == WorkloadBottleneck::CpuStarved);
    }

    // 8. ScreenOff & Observing Sanctuary Vetoes
    {
        cortex.reset();
        auto f = make_base_frame(400000ULL);
        f.observing_or_paused = true;
        f.charging = true;
        f.discharging = false;
        auto c = cortex.evaluate(f);
        assert((c.veto_mask & CortexVeto::kObserving) != 0U);
        assert(c.dominant_intent == CortexIntent::Observing);
        assert(!c.allow_speculative_boost);
        assert(!c.allow_auto_bypass_charging);
        assert(!c.allow_memory_prefetch);

        f.now_ms = 401000ULL;
        f.observing_or_paused = false;
        f.screen_off = true;
        c = cortex.evaluate(f);
        assert((c.veto_mask & CortexVeto::kScreenOff) != 0U);
        assert(c.dominant_intent == CortexIntent::ScreenOff);
        assert(!c.allow_gaming_mode);
        assert(!c.allow_speculative_boost);
        assert(!c.allow_auto_bypass_charging);
    }

    // 9. App DNA Learned Prior (Neuron 7)
    {
        cortex.reset();
        auto f = make_base_frame(500000ULL);
        f.foreground_pid = 60001;
        f.foreground_package = "com.example.learnedlightapp";
        f.gpu_busy_pct = 66.0;
        f.cpu_util_pct = 30.0;
        f.app_dna_samples = 150U;
        f.app_dna_efficiency_weight = 1.14;
        f.app_dna_bias = 0.78;
        (void)cortex.evaluate(f);
        assert(cortex.snapshot().context_belief.neurons.app_dna_prior < -0.5);

        f.foreground_pid = 60002;
        f.foreground_package = "com.example.learnedheavy3d";
        f.app_dna_bias = 1.12;
        f.app_dna_efficiency_weight = 0.90;
        f.app_dna_thermal_cpm = 2.6;
        (void)cortex.evaluate(f);
        assert(cortex.snapshot().context_belief.neurons.app_dna_prior > 0.5);
    }

    // 10. Brain 8 (SovereignGanglion): tracks active guarded_nodes coverage & tamper alertness
    {
        cortex.reset();
        auto f = make_base_frame(600000ULL);
        f.guarded_nodes = 0U;
        f.total_tamper_events = 0U;
        (void)cortex.evaluate(f);
        const auto& sov_idle = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Sovereign)];
        assert(sov_idle.state_code == 0U);
        assert(sov_idle.confidence < 0.90);

        f.now_ms = 601000ULL;
        f.guarded_nodes = 7U;
        (void)cortex.evaluate(f);
        const auto& sov_guarded = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Sovereign)];
        assert(sov_guarded.state_code == 3U);
        assert(sov_guarded.confidence >= 0.95);

        f.now_ms = 602000ULL;
        f.total_tamper_events = 1U;
        (void)cortex.evaluate(f);
        const auto& sov_tamper = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Sovereign)];
        assert(sov_tamper.state_code == 2U);
        assert(sov_tamper.excitatory > 0.0);
    }

    // 11. Brain 2 (ThermalGanglion): C0 piecewise-linear smooth braking (zero step-cliffs) + outdoor shift
    {
        cortex.reset();
        double prev_brake = 0.0;
        for (int step = 0; step <= 60; ++step) {
            auto f = make_base_frame(700000ULL + static_cast<uint64_t>(step) * 1000ULL);
            const double c_temp = 36.5 + static_cast<double>(step) * 0.1;
            f.battery_temp_c = c_temp;
            f.effective_chassis_c = c_temp;
            f.ambient_c = 28.0;
            (void)cortex.evaluate(f);
            const auto& thm = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Thermal)];
            assert(thm.inhibitory >= prev_brake - 1e-9);        // Strictly monotonic non-decreasing
            assert((thm.inhibitory - prev_brake) <= 0.035);     // C0 smooth: zero step-cliffs per 0.1 C!
            prev_brake = thm.inhibitory;
        }
        assert(prev_brake >= 0.89);

        // Verify 40C outdoor ambient shifts braking 1.5C earlier (38.0C outdoor == 39.5C indoor)
        auto f_in = make_base_frame(800000ULL);
        f_in.battery_temp_c = 39.5;
        f_in.effective_chassis_c = 39.5;
        f_in.ambient_c = 28.0;
        (void)cortex.evaluate(f_in);
        const double indoor_39_5 = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Thermal)].inhibitory;

        auto f_out = make_base_frame(801000ULL);
        f_out.battery_temp_c = 38.0;
        f_out.effective_chassis_c = 38.0;
        f_out.ambient_c = 40.0; // +1.5C shift
        (void)cortex.evaluate(f_out);
        const double outdoor_38_0 = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Thermal)].inhibitory;
        assert(std::abs(indoor_39_5 - outdoor_38_0) < 1e-6);
    }

    // 12. Titik #5 — Brain 2 (ThermalGanglion): App DNA v3 proactive thermal foresight + thermal_drift_detected
    {
        cortex.reset();
        auto f_cool = make_base_frame(810000ULL);
        f_cool.effective_chassis_c = 36.2;
        f_cool.battery_temp_c = 36.2;
        f_cool.app_dna_samples = 30U;
        f_cool.app_dna_thermal_cpm = 2.5;
        (void)cortex.evaluate(f_cool);
        // Below 36.5C chassis, App DNA thermal foresight stays dormant (0 braking)
        assert(cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Thermal)].inhibitory == 0.0);

        auto f_warm_no_dna = make_base_frame(811000ULL);
        f_warm_no_dna.effective_chassis_c = 37.5;
        f_warm_no_dna.battery_temp_c = 37.5;
        (void)cortex.evaluate(f_warm_no_dna);
        const double base_brake = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Thermal)].inhibitory;

        auto f_warm_dna = f_warm_no_dna;
        f_warm_dna.now_ms = 812000ULL;
        f_warm_dna.app_dna_samples = 30U;
        f_warm_dna.app_dna_thermal_cpm = 2.5; // +0.104 proactive foresight at 37.5C
        (void)cortex.evaluate(f_warm_dna);
        const double dna_brake = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Thermal)].inhibitory;
        assert(dna_brake > base_brake + 0.08 && dna_brake <= base_brake + 0.145);

        // Self-evaluation thermal drift adds +0.10 protective brake (post-observation only)
        auto f_drift = f_warm_no_dna;
        f_drift.now_ms = 813000ULL;
        f_drift.thermal_drift_detected = true;
        (void)cortex.evaluate(f_drift);
        const double drift_brake = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Thermal)].inhibitory;
        assert(std::abs((drift_brake - base_brake) - 0.10) < 1e-6);
    }

    // 13. Titik #5 — Brain 4 (GraphicsGanglion) & Brain 0: App DNA v3 natural_fps_cap awareness
    {
        cortex.reset();
        auto f = make_base_frame(820000ULL);
        f.foreground_pid = 70001;
        f.foreground_package = "com.miHoYo.GenshinImpact";
        f.has_game_thread = true;
        f.graphics_api = coreflow::v5::ForegroundGraphicsApi::Vulkan;
        f.gpu_busy_pct = 50.0;
        f.cpu_util_pct = 45.0;
        f.render_pressure = 0.48;
        f.frame_pacing_verified = true;
        f.measured_fps = 59.5;
        f.p99_deadline_util = 1.05; // 16.6ms on a 120Hz panel looks > 1.0 against 8.33ms panel budget
        f.jank_ratio = 0.005;
        // Without committed App DNA natural cap, Brain 4 over-excites on panel-Hz p99 and allows performance gov
        for (int i = 0; i < 4; ++i) {
            f.now_ms = 820000ULL + static_cast<uint64_t>(i) * 1000ULL;
            (void)cortex.evaluate(f);
        }
        const double raw_gfx_exc = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Graphics)].excitatory;
        assert(cortex.snapshot().consensus.allow_gaming_mode);
        assert(cortex.snapshot().consensus.allow_performance_governor);
        assert(raw_gfx_exc >= 0.78);

        // With committed App DNA proving natural 60 FPS cap and smooth 59.5 FPS (< 3% jank):
        // Brain 4 dampens p99 over-excitation and Brain 0 avoids locking Big cores to performance gov!
        f.now_ms = 824000ULL;
        f.app_dna_samples = 40U;
        f.app_dna_natural_fps_cap = 60.0;
        const auto c_capped = cortex.evaluate(f);
        const double capped_gfx_exc = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Graphics)].excitatory;
        assert(capped_gfx_exc < raw_gfx_exc - 0.20);
        assert(c_capped.allow_gaming_mode);
        assert(!c_capped.allow_performance_governor);

        // Once FPS actually drops below 94% of natural cap (52 fps) or jank spikes, full excitation returns!
        f.now_ms = 825000ULL;
        f.measured_fps = 51.0;
        f.jank_ratio = 0.08;
        const auto c_drop = cortex.evaluate(f);
        assert(cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Graphics)].excitatory >= 0.78);
        assert(c_drop.allow_performance_governor);
    }

    // 14. Titik #5 — Brain 5 (MemoryGanglion) & Brain 0: memory_drift_detected vetoes prefetch honestly
    //     WITHOUT falsely flipping dominant_intent to MemoryDefense when RAM is not in live storm.
    {
        cortex.reset();
        auto f = make_base_frame(830000ULL);
        f.avail_ram_ratio = 0.42;
        f.mem_psi = 1.0;
        f.thrashing_pressure = 0.05;
        f.direct_reclaim_storm = false;
        f.memory_drift_detected = true;
        const auto c = cortex.evaluate(f);
        const auto& mem_sig = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Memory)];
        assert(mem_sig.inhibitory >= 0.55);
        assert(mem_sig.state_code == 1U);
        assert((c.veto_mask & CortexVeto::kMemoryStorm) == 0U);
        assert(!c.allow_memory_prefetch);
        assert(c.dominant_intent != CortexIntent::MemoryDefense);
    }

    // 15. Titik #5 — Brain 8 (SovereignGanglion): system_health_score < 70 raises gentle inhibitory drag
    {
        cortex.reset();
        auto f = make_base_frame(840000ULL);
        f.system_health_score = 100U;
        (void)cortex.evaluate(f);
        assert(cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Sovereign)].inhibitory == 0.0);

        f.now_ms = 841000ULL;
        f.system_health_score = 55U; // 70 - 55 = 15 -> +0.15 drag
        (void)cortex.evaluate(f);
        const double drag = cortex.snapshot().ganglia[static_cast<size_t>(GanglionId::Sovereign)].inhibitory;
        assert(std::abs(drag - 0.15) < 1e-6);
    }

    // 16. Brain 7 (PowerGanglion) & Brain 0: Degraded-Cell & Voltage-Sag Guardian physical cross-veto
    {
        cortex.reset();
        auto f = make_base_frame(850000ULL);
        f.foreground_pid = 80001;
        f.foreground_package = "com.miHoYo.GenshinImpact";
        f.has_game_thread = true;
        f.graphics_api = coreflow::v5::ForegroundGraphicsApi::Vulkan;
        f.gpu_busy_pct = 82.0;
        f.cpu_util_pct = 68.0;
        f.render_pressure = 0.85;
        f.battery_available = true;
        f.battery_capacity_pct = 38;
        f.charging = false;
        f.discharging = true;
        for (int i = 0; i < 4; ++i) {
            f.now_ms = 850000ULL + static_cast<uint64_t>(i) * 1000ULL;
            (void)cortex.evaluate(f);
        }
        assert(cortex.snapshot().consensus.allow_gaming_mode);
        assert(cortex.snapshot().consensus.allow_performance_governor);
        assert(cortex.snapshot().consensus.recommended_headroom > 0.90);

        // Engage Degraded-Cell Shield (worn cell without active sag): vetoes performance gov & caps headroom <= 0.78
        f.now_ms = 855000ULL;
        f.cell_degraded_shield = true;
        const auto c_deg = cortex.evaluate(f);
        assert((c_deg.veto_mask & CortexVeto::kCellDegraded) != 0U);
        assert(!c_deg.allow_performance_governor);
        assert(c_deg.recommended_headroom <= 0.78 + 1e-6);

        // Live Voltage Sag: additionally vetoes speculative boost & caps headroom <= 0.70 (anti-UVLO)
        f.now_ms = 856000ULL;
        f.voltage_sag_active = true;
        const auto c_sag = cortex.evaluate(f);
        assert(!c_sag.allow_performance_governor);
        assert(!c_sag.allow_speculative_boost);
        assert(c_sag.recommended_headroom <= 0.70 + 1e-6);

        // Raised 30% SOC floor latches kLowSocFloor at 28% when cell is degraded
        f.now_ms = 857000ULL;
        f.battery_capacity_pct = 28;
        const auto c_floor = cortex.evaluate(f);
        assert((c_floor.veto_mask & CortexVeto::kLowSocFloor) != 0U);
    }

    // 17. Law 1 Single Causal Control Bus: sync_orchestrator_bottleneck maps Rust regimes 1..4
    //     when Brain 0 is None while unconditionally preserving ThermalLimited & MemoryBound overrides.
    {
        cortex.reset();
        auto f = make_base_frame(860000ULL);
        (void)cortex.evaluate(f);
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::None);

        cortex.sync_orchestrator_bottleneck(1U); // REGIME_GPU_BOUND
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::GpuBound);

        // Fresh None -> REGIME_CPU_DRAW_BOUND (2) & REGIME_SINGLE_HOTSPOT_SPREAD (4) -> CpuStarved
        (void)cortex.evaluate(f);
        cortex.sync_orchestrator_bottleneck(2U);
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::CpuStarved);
        (void)cortex.evaluate(f);
        cortex.sync_orchestrator_bottleneck(4U);
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::CpuStarved);

        // Fresh None -> REGIME_MEMORY_IO_STARVED (3) -> IoBound
        (void)cortex.evaluate(f);
        cortex.sync_orchestrator_bottleneck(3U);
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::IoBound);

        // High-priority ThermalLimited override MUST NEVER be overwritten by Rust regime 1
        auto f_thm = make_base_frame(861000ULL);
        f_thm.thermal_guard = true;
        (void)cortex.evaluate(f_thm);
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::ThermalLimited);
        cortex.sync_orchestrator_bottleneck(1U);
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::ThermalLimited);

        // High-priority MemoryBound override MUST NEVER be overwritten by Rust regime 2
        auto f_mem = make_base_frame(862000ULL);
        f_mem.direct_reclaim_storm = true;
        (void)cortex.evaluate(f_mem);
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::MemoryBound);
        cortex.sync_orchestrator_bottleneck(2U);
        assert(cortex.snapshot().consensus.bottleneck == WorkloadBottleneck::MemoryBound);
    }

    std::cout << "v6.3.0 9-Brain SynapticCortex (CentralCortex + 8 Ganglia + Unified Bottleneck Sync) tests passed\n";
    return 0;
}
