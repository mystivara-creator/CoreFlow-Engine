#include "coreflow/v6/system_observation_learner.hpp"

#include <cassert>
#include <filesystem>
#include <iostream>

namespace fs = std::filesystem;
using namespace coreflow::v6;

int main() {
    const fs::path root = fs::temp_directory_path() / "coreflow_test_system_learner";
    fs::remove_all(root);
    fs::create_directories(root);

    const uint64_t t0 = 1796500000000ULL;

    // 1. Fresh install triggers 24-48h observation phase
    SystemObservationLearner learner;
    learner.initialize(root.string(), "6.2.1", "6.6.144-Umbrella", "rom_fp_1", t0, false);
    assert(learner.is_observing());
    assert(learner.snapshot().active);
    assert(learner.snapshot().trigger == "fresh_install");
    assert(learner.snapshot().phase == "observing");
    assert(learner.snapshot().total_steps == 6U);

    // 2. Observing ticks advance steps without graduating before 24h
    SystemObservationInput in{};
    in.now_epoch_ms = t0 + 3600ULL * 1000ULL; // +1 hour
    in.tick_delta_sec = 1;
    in.screen_off = false;
    in.boot_settle_active = false;
    in.soc_model = "PARROTPRO";
    in.kernel_version = "6.6.144-Umbrella";
    in.umbrella_detected = true;
    in.zram_bytes = 8ULL * 1024ULL * 1024ULL * 1024ULL;
    in.baseline_swappiness = 95U;
    in.thermal_model_valid = true;
    in.thermal_model_confidence = 65U;
    in.thermal_model_steps = 400ULL;
    in.sustainable_power_mw = 1200.0;
    in.edp_calibrated = true;
    in.edp_confidence = 80U;
    in.edp_populated_bins = 6U;
    in.memory_health_pct = 86U;
    in.app_dna_learned = 8U;
    in.time_bucket_index = 1U;
    assert(!learner.observe_tick(in));
    assert(learner.is_observing());
    assert(learner.snapshot().steps[0].status == LearningStepStatus::Completed);
    assert(learner.snapshot().steps[1].status == LearningStepStatus::Completed);
    assert(learner.snapshot().steps[2].status == LearningStepStatus::Completed);
    assert(learner.snapshot().overall_progress_pct < 100U);

    // Accumulate 600 memory samples and 2 time buckets
    for (int i = 0; i < 605; ++i) {
        in.now_epoch_ms = t0 + 3600ULL * 1000ULL + static_cast<uint64_t>(i) * 1000ULL;
        in.time_bucket_index = (i % 2 == 0) ? 1U : 2U;
        (void)learner.observe_tick(in);
    }
    assert(learner.is_observing()); // Still < 24h

    // 3. After 24h with all 5 prior steps complete -> graduates to active_self_evaluating
    in.now_epoch_ms = t0 + 24ULL * 3600ULL * 1000ULL + 1000ULL;
    const bool graduated = learner.observe_tick(in);
    assert(graduated);
    assert(!learner.is_observing());
    assert(learner.snapshot().phase == "active_self_evaluating");
    assert(learner.snapshot().overall_progress_pct == 100U);
    assert(learner.snapshot().completed_steps == 6U);

    // 4. Restarting daemon with SAME version/kernel/ROM stays active (does not re-observe)
    SystemObservationLearner reloaded;
    reloaded.initialize(root.string(), "6.2.1", "6.6.144-Umbrella", "rom_fp_1", in.now_epoch_ms + 5000ULL, false);
    assert(!reloaded.is_observing());

    // 5. Continuous self-evaluation after 6 hours detects domain-specific drift if directReclaimStorm persists
    for (int i = 0; i < 35; ++i) {
        in.now_epoch_ms += 1000ULL;
        in.memory_health_pct = 45U;
        in.direct_reclaim_storm = true;
        in.thermal_headroom_mw = -500.0;
        (void)reloaded.observe_tick(in);
    }
    in.now_epoch_ms += 6ULL * 3600ULL * 1000ULL + 1000ULL;
    (void)reloaded.observe_tick(in);
    assert(reloaded.snapshot().self_evaluation.eval_count >= 1U);
    assert(reloaded.snapshot().self_evaluation.drift_detected);
    assert(reloaded.snapshot().self_evaluation.memory_drift_detected);
    assert(reloaded.snapshot().self_evaluation.thermal_drift_detected);
    assert(reloaded.snapshot().self_evaluation.health_score < 80U);

    // 5b. Fast 15-minute drift recovery re-audit clears drift_detected automatically once conditions normalize
    for (int i = 0; i < 35; ++i) {
        in.now_epoch_ms += 1000ULL;
        in.memory_health_pct = 92U;
        in.direct_reclaim_storm = false;
        in.thermal_guard = false;
        in.thermal_headroom_mw = 600.0;
        (void)reloaded.observe_tick(in);
    }
    in.now_epoch_ms += SystemObservationLearner::kDriftRecoveryEvalIntervalSec * 1000ULL + 1000ULL;
    (void)reloaded.observe_tick(in);
    assert(!reloaded.snapshot().self_evaluation.drift_detected);
    assert(!reloaded.snapshot().self_evaluation.memory_drift_detected);
    assert(!reloaded.snapshot().self_evaluation.thermal_drift_detected);
    assert(reloaded.snapshot().self_evaluation.health_score >= 85U);

    // 5c. Backward NTP wall-clock jump does not stall self-evaluation or flush_now()
    const uint64_t jumped_back = in.now_epoch_ms - 3600ULL * 1000ULL;
    in.now_epoch_ms = jumped_back;
    (void)reloaded.observe_tick(in);
    assert(reloaded.flush_now());
    in.now_epoch_ms = jumped_back + 6ULL * 3600ULL * 1000ULL + 5000ULL;
    const uint32_t prev_eval_count = reloaded.snapshot().self_evaluation.eval_count;
    (void)reloaded.observe_tick(in);
    assert(reloaded.snapshot().self_evaluation.eval_count == prev_eval_count + 1U);

    // 6. Version upgrade automatically re-enters observation phase with trigger="version_upgrade"
    //    and resets stale self_evaluation counters/drift flags from the previous version.
    SystemObservationLearner upgraded;
    upgraded.initialize(root.string(), "6.3.0", "6.6.144-Umbrella", "rom_fp_1", in.now_epoch_ms + 10000ULL, false);
    assert(upgraded.is_observing());
    assert(upgraded.snapshot().trigger == "version_upgrade");
    assert(upgraded.snapshot().previous_version == "6.2.1");
    assert(upgraded.snapshot().self_evaluation.eval_count == 0U);
    assert(!upgraded.snapshot().self_evaluation.drift_detected);
    assert(!upgraded.snapshot().self_evaluation.memory_drift_detected);
    assert(!upgraded.snapshot().self_evaluation.thermal_drift_detected);

    // 7. CLI skip & restart helpers work cleanly
    assert(SystemObservationLearner::write_skip_command(root.string(), "6.3.0", "6.6.144-Umbrella", "rom_fp_1", in.now_epoch_ms + 20000ULL));
    upgraded.reload_from_disk("6.3.0", "6.6.144-Umbrella", "rom_fp_1", in.now_epoch_ms + 20000ULL);
    assert(!upgraded.is_observing());

    assert(SystemObservationLearner::write_restart_command(root.string(), "6.3.0", "6.6.144-Umbrella", "rom_fp_1", in.now_epoch_ms + 30000ULL));
    upgraded.reload_from_disk("6.3.0", "6.6.144-Umbrella", "rom_fp_1", in.now_epoch_ms + 30000ULL);
    assert(upgraded.is_observing());
    assert(upgraded.snapshot().trigger == "manual_restart");

    fs::remove_all(root);
    std::cout << "v6 SystemObservationLearner tests passed\n";
    return 0;
}
