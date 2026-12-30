#include "coreflow/status_serializer.hpp"

#include "coreflow/daemon_process.hpp"
#include "coreflow/telemetry_samplers.hpp"

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdlib>
#include <fcntl.h>
#include <iostream>
#include <sstream>
#include <sys/stat.h>
#include <unistd.h>

namespace coreflow::daemon {

using namespace coreflow::v5;

namespace {

const char* thermal_category_name(int cat) noexcept {
    switch (cat) {
        case 1: return "compute";
        case 2: return "battery";
        case 3: return "skin";
        case 4: return "board";
        default: return "sensor";
    }
}

std::string hex_decode_journal_field(std::string_view hex) {
    if ((hex.size() % 2U) != 0U) return {};
    std::string out;
    out.reserve(hex.size() / 2U);
    auto nibble = [](char c) -> int {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return 10 + (c - 'a');
        if (c >= 'A' && c <= 'F') return 10 + (c - 'A');
        return -1;
    };
    for (size_t i = 0; i < hex.size(); i += 2U) {
        const int hi = nibble(hex[i]);
        const int lo = nibble(hex[i + 1U]);
        if (hi < 0 || lo < 0) return {};
        out.push_back(static_cast<char>((hi << 4) | lo));
    }
    return out;
}

} // namespace

bool compute_low_battery_eco(const BatteryPowerTelemetry& b) noexcept {
    if (b.voltage_sag_active) return true;
    const int eco_cutoff = b.degraded_cell_shield ? 30 : 20;
    return !b.charging && b.battery_capacity_pct > 0 && b.battery_capacity_pct <= eco_cutoff;
}

std::string compute_autonomous_regime(const RuntimeStatusData& s) {
    if (s.config.inspection_mode) return "paused_oem";
    if (s.thermal_emergency) return "thermal_emergency";
    if (s.thermal_guard) return "thermal_guard";
    if (s.boot_settle_active) return "boot_settle";
    if (s.ctx.mode == ContextMode::Excluded) return "excluded_oem";
    if (s.ctx.mode == ContextMode::ScreenOff) return "screen_off";
    if (s.ctx.mode == ContextMode::Gaming) return "gaming_3d";
    if (s.ctx.mode == ContextMode::LaunchBurst) return "launch_burst";
    if (s.low_battery_eco) return "low_battery_eco";
    if ((std::isfinite(s.battery_temp) && s.battery_temp >= 38.5) ||
        s.capacity_scale < 0.88) {
        return "thermal_pacing";
    }
    if (s.ctx.mode == ContextMode::Interactive) return "interactive_scroll";
    return "idle_cool";
}

std::vector<ThermalZoneSnapshot> collect_thermal_zones(const coreflow::ThermalBundle& tb) {
    std::vector<ThermalZoneSnapshot> out;
    for (const auto& s : tb.assessment.readings) {
        if (!s.valid || !std::isfinite(s.celsius) || s.celsius <= 0.0f || s.celsius > 125.0f) continue;
        ThermalZoneSnapshot z{};
        z.id = s.id;
        z.type = s.type;
        z.category = thermal_category_name(s.category);
        z.celsius = static_cast<double>(s.celsius);
        out.push_back(std::move(z));
        if (out.size() >= 10U) break;
    }
    return out;
}

std::string serialize_app_dna_entries(const std::vector<v6::AppDnaEntry>& entries) {
    std::ostringstream out;
    out << '[';
    const size_t limit = std::min<size_t>(entries.size(), 48U);
    for (size_t i = 0; i < limit; ++i) {
        if (i != 0U) out << ',';
        const auto& e = entries[i];
        out << "{\"pkg\":" << json_str(e.package_name)
            << ",\"uclampBias\":" << safe_num(e.uclamp_bias, 1.0)
            << ",\"efficiencyWeight\":" << safe_num(e.efficiency_weight, 1.0)
            << ",\"naturalFpsCap\":" << static_cast<int>(std::lround(std::clamp(e.natural_fps_cap, 0.0, 240.0)))
            << ",\"thermalSensitivityCpm\":" << safe_num(e.thermal_sensitivity_cpm, 0.0)
            << ",\"samples\":" << e.sample_count
            << ",\"launches\":" << e.launch_count << '}';
    }
    out << ']';
    return out.str();
}

std::string serialize_string_array(const std::vector<std::string>& items) {
    std::ostringstream out;
    out << '[';
    for (size_t i = 0; i < items.size(); ++i) {
        if (i != 0U) out << ',';
        out << json_str(items[i]);
    }
    out << ']';
    return out.str();
}

std::string serialize_tamper_events_array(const std::vector<TamperEvent>& events) {
    std::ostringstream out;
    out << '[';
    for (size_t i = 0; i < events.size(); ++i) {
        if (i != 0U) out << ',';
        out << serialize_tamper_event_json(events[i]);
    }
    out << ']';
    return out.str();
}

std::string serialize_episodes_array(const std::vector<v6::DecisionEpisode>& episodes) {
    std::ostringstream out;
    out << '[';
    for (size_t i = 0; i < episodes.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& ep = episodes[i];
        out << "{\"id\":" << ep.id
            << ",\"tsMs\":" << ep.ts_ms
            << ",\"domain\":" << json_str(ep.domain)
            << ",\"trigger\":" << json_str(ep.trigger)
            << ",\"action\":" << json_str(ep.action)
            << ",\"outcome\":" << json_str(ep.outcome)
            << ",\"socTempC\":" << (std::isfinite(ep.soc_temp_c) && ep.soc_temp_c >= 0.0 ? std::to_string(safe_num(ep.soc_temp_c)) : "null")
            << ",\"renderPressure\":" << safe_num(ep.render_pressure)
            << ",\"capacityScale\":" << safe_num(ep.capacity_scale, 1.0) << '}';
    }
    out << ']';
    return out.str();
}

std::string serialize_umbrella_json(const v5::UmbrellaKernelInfo& u) {
    std::ostringstream out;
    out << "{\"detected\":" << (u.detected ? "true" : "false")
        << ",\"source\":" << json_str(u.source)
        << ",\"schemaVersion\":" << u.schema_version
        << ",\"provider\":" << json_str(u.kernel_provider)
        << ",\"kmiSafe\":" << (u.kmi_safe ? "true" : "false")
        << ",\"capabilities\":{"
        << "\"uclampTask\":" << (u.uclamp_task ? "true" : "false")
        << ",\"uclampTaskGroup\":" << (u.uclamp_task_group ? "true" : "false")
        << ",\"schedstats\":" << (u.schedstats ? "true" : "false")
        << ",\"psi\":" << (u.psi ? "true" : "false")
        << ",\"lruGen\":" << (u.lru_gen ? "true" : "false")
        << ",\"tcpBbr\":" << (u.tcp_bbr ? "true" : "false")
        << ",\"ufsHcd\":" << (u.ufs_hcd ? "true" : "false")
        << ",\"zramWriteback\":" << (u.zram_writeback ? "true" : "false")
        << ",\"bypassChargingGki\":" << (u.bypass_charging_gki ? "true" : "false")
        << ",\"frameP99NativeGki\":" << (u.frame_p99_native_gki ? "true" : "false")
        << ",\"memoryBusDevfreqGki\":" << (u.memory_bus_devfreq_gki ? "true" : "false")
        << "}}";
    return out.str();
}

std::string build_status_json(const RuntimeStatusData& s) {
    const auto gaming_list = DaemonConfig::parse_package_list(s.config.gaming_apps);
    const auto smoothness_list = DaemonConfig::parse_package_list(s.config.smoothness_apps);
    const auto battery_list = DaemonConfig::parse_package_list(s.config.battery_apps);
    const auto excluded_list = DaemonConfig::parse_package_list(s.config.excluded_apps);
    const double avg_temp = s.session.temp_samples > 0U
        ? (s.session.temp_sum_celsius / static_cast<double>(s.session.temp_samples))
        : -1.0;
    const double avg_scale = s.session.scale_samples > 0U
        ? (s.session.scale_sum / static_cast<double>(s.session.scale_samples))
        : s.capacity_scale;

    const auto serialize_system_learning = [](const v6::SystemLearningSnapshot& sl) -> std::string {
        std::ostringstream o;
        o << "{\"active\":" << (sl.active ? "true" : "false")
          << ",\"phase\":" << json_str(sl.phase)
          << ",\"trigger\":" << json_str(sl.trigger)
          << ",\"previousVersion\":" << json_str(sl.previous_version)
          << ",\"currentVersion\":" << json_str(sl.current_version.empty() ? std::string(kVersion) : sl.current_version)
          << ",\"startedEpochMs\":" << sl.started_epoch_ms
          << ",\"elapsedSec\":" << sl.elapsed_sec
          << ",\"activeObservedSec\":" << sl.active_observed_sec
          << ",\"minWindowSec\":" << sl.min_window_sec
          << ",\"maxWindowSec\":" << sl.max_window_sec
          << ",\"remainingSec\":" << sl.remaining_sec
          << ",\"overallProgressPct\":" << sl.overall_progress_pct
          << ",\"completedSteps\":" << sl.completed_steps
          << ",\"totalSteps\":" << sl.total_steps
          << ",\"currentStepId\":" << json_str(sl.current_step_id)
          << ",\"selfEvaluation\":{"
          << "\"enabled\":" << (sl.self_evaluation.enabled ? "true" : "false")
          << ",\"evalCount\":" << sl.self_evaluation.eval_count
          << ",\"lastEvalEpochMs\":" << sl.self_evaluation.last_eval_epoch_ms
          << ",\"healthScore\":" << sl.self_evaluation.health_score
          << ",\"driftDetected\":" << (sl.self_evaluation.drift_detected ? "true" : "false")
          << ",\"memoryDriftDetected\":" << (sl.self_evaluation.memory_drift_detected ? "true" : "false")
          << ",\"thermalDriftDetected\":" << (sl.self_evaluation.thermal_drift_detected ? "true" : "false")
          << ",\"summary\":" << json_str(sl.self_evaluation.summary)
          << "},\"steps\":[";
        for (size_t i = 0U; i < sl.steps.size(); ++i) {
            if (i != 0U) o << ',';
            const auto& st = sl.steps[i];
            o << "{\"id\":" << json_str(st.id)
              << ",\"status\":" << json_str(v6::SystemObservationLearner::step_status_str(st.status))
              << ",\"progressPct\":" << st.progress_pct
              << ",\"detail\":" << json_str(st.detail)
              << "}";
        }
        o << "]}";
        return o.str();
    };

    std::ostringstream out;
    out << "{\"version\":" << json_str(kVersion)
        << ",\"running\":" << (s.running ? "true" : "false")
        << ",\"pid\":" << s.pid
        << ",\"profile\":" << json_str(s.config.profile)
        << ",\"effectiveProfile\":" << json_str(ContextEngine::profile_name(s.ctx.effective_profile))
        << ",\"autonomousRegime\":" << json_str(s.autonomous_regime.empty() ? compute_autonomous_regime(s) : s.autonomous_regime)
        << ",\"lowBatteryEco\":" << (s.low_battery_eco ? "true" : "false")
        << ",\"inspectionMode\":" << (s.config.inspection_mode ? "true" : "false")
        << ",\"mode\":" << json_str(s.thermal_emergency ? "THERMAL_EMERGENCY"
                                    : s.thermal_guard ? "THERMAL_GUARD"
                                    : s.boot_settle_active ? "BOOT_SETTLE"
                                    : ContextEngine::mode_name(s.ctx.mode))
        << ",\"bootSettleActive\":" << (s.boot_settle_active ? "true" : "false")
        << ",\"bootSettleDurationSec\":" << safe_num(s.boot_settle_duration_sec)
        << ",\"bootSettleExitReason\":" << json_str(s.boot_settle_exit_reason)
        << ",\"bootRampProgress\":" << safe_num(s.boot_ramp_progress, 1.0)
        << ",\"foregroundPackage\":" << json_str(s.ctx.foreground_package)
        << ",\"foregroundPid\":" << s.ctx.foreground_pid
        << ",\"capacityScale\":" << safe_num(s.capacity_scale, 1.0)
        << ",\"thermalGuard\":" << (s.thermal_guard ? "true" : "false")
        << ",\"socTempCelsius\":" << (std::isfinite(s.soc_temp) && s.soc_temp >= 0.0 ? std::to_string(s.soc_temp) : "null")
        << ",\"batteryTempCelsius\":" << (std::isfinite(s.battery_temp) && s.battery_temp >= 0.0 ? std::to_string(s.battery_temp) : "null")
        << ",\"thermalPressure\":" << safe_num(s.thermal_pressure)
        << ",\"thermalVelocityCpm\":" << safe_num(s.thermal_velocity_cpm)
        << ",\"thermalModel\":{"
        << "\"valid\":" << (s.thermal_model.valid ? "true" : "false")
        << ",\"confidence\":" << s.thermal_model.confidence
        << ",\"steps\":" << s.thermal_model.steps
        << ",\"targetCelsius\":" << safe_num(kChassisTargetCelsius)
        << ",\"effectiveTargetCelsius\":" << safe_num(s.effective_chassis_target_c, kChassisTargetCelsius)
        << ",\"closedLoopActive\":" << (s.thermal_model_closed_loop ? "true" : "false")
        << ",\"chassisFused\":" << (s.thermal_chassis_fused ? "true" : "false")
        << ",\"batteryCoarse1C\":" << (s.thermal_battery_coarse_1c ? "true" : "false")
        << ",\"powerBudgetMw\":" << (s.power_budget_mw >= 0.0 ? std::to_string(safe_num(s.power_budget_mw)) : "null")
        << ",\"rThetaCPerW\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.r_theta_c_per_w)) : "null")
        << ",\"tauSec\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.tau_s)) : "null")
        << ",\"ambientCelsius\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.ambient_c)) : "null")
        << ",\"sustainablePowerMw\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.sustainable_w * 1000.0)) : "null")
        << ",\"avgPowerMw\":" << safe_num(s.thermal_model.avg_power_w * 1000.0)
        << ",\"headroomMw\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.headroom_w * 1000.0)) : "null")
        << ",\"twinFlushes\":" << s.thermal_twin_flushes
        << "}"
        << ",\"thermalSource\":" << json_str(s.thermal_source)
        << ",\"cpuUtilPct\":" << safe_num(s.cpu_util_pct)
        << ",\"renderPressure\":" << safe_num(s.render_pressure)
        << ",\"gpuBusyPct\":" << (s.gpu_busy_pct ? std::to_string(safe_num(*s.gpu_busy_pct)) : "null")
        << ",\"cpuPsi\":" << (s.cpu_psi ? std::to_string(safe_num(*s.cpu_psi)) : "null")
        << ",\"memPsi\":" << (s.mem_psi ? std::to_string(safe_num(*s.mem_psi)) : "null")
        << ",\"ioPsi\":" << (s.io_psi ? std::to_string(safe_num(*s.io_psi)) : "null")
        << ",\"aiPredicted10s\":" << safe_num(s.ai_predicted_10s)
        << ",\"aiConfidence\":" << safe_num(s.ai_confidence)
        << ",\"aiJankRisk\":" << safe_num(s.ai_jank_risk)
        << ",\"aiWorkloadClass\":" << json_str(s.ai_workload_class)
        << ",\"aiBackend\":" << json_str(s.ai_backend)
        << ",\"baselineNodesSnapshotted\":" << s.baseline_nodes
        << ",\"recoveryPending\":" << (s.recovery_pending ? "true" : "false")
        << ",\"features\":{"
        << "\"frameSmoothness\":" << (s.config.enable_frame_smoothness ? "true" : "false")
        << ",\"storageBurst\":" << (s.config.enable_storage_burst ? "true" : "false")
        << ",\"memoryGuard\":" << (s.config.enable_memory_guard ? "true" : "false")
        << ",\"thermalPacing\":" << (s.config.enable_thermal_pacing ? "true" : "false")
        << ",\"batteryStepCharging\":" << (s.config.enable_battery_step_charging ? "true" : "false")
        << ",\"idleCompaction\":" << (s.config.enable_idle_compaction ? "true" : "false")
        << ",\"predictivePreload\":" << (s.config.enable_predictive_preload ? "true" : "false")
        << ",\"cameraBoost\":" << (s.config.enable_camera_boost ? "true" : "false")
        << "}"
        << ",\"hyperFluid\":{"
        << "\"idleCompactions\":" << s.storage_stats.idle_compactions_total
        << ",\"predictivePreloads\":" << s.storage_stats.predictive_preloads_total
        << ",\"lastPredictedPackage\":" << json_str(s.last_predicted_pkg)
        << ",\"cameraChainActive\":" << (s.ctx.camera_boost_active ? "true" : "false")
        << ",\"mediaPipelineActive\":" << (s.ctx.media_pipeline_active ? "true" : "false")
        << ",\"memoryHealthPct\":" << s.storage_stats.memory_health_pct
        << ",\"framePacingAvailable\":" << (s.frame_pacing_available ? "true" : "false")
        << ",\"framePacingVerified\":" << (s.frame_pacing_verified ? "true" : "false")
        << ",\"framePacingSource\":" << json_str(s.frame_pacing_source)
        << ",\"measuredFps\":" << safe_num(s.measured_fps)
        << ",\"jankRatio\":" << (s.jank_ratio >= 0.0 ? std::to_string(safe_num(s.jank_ratio)) : "null")
        << ",\"frameBudgetMs\":" << safe_num(s.frame_budget_ms, 16.6667)
        << ",\"p99FrameTimeMs\":" << (s.p99_available ? std::to_string(safe_num(s.p99_frame_time_ms)) : "null")
        << ",\"p99DeadlineUtil\":" << (s.p99_available && s.p99_deadline_util >= 0.0 ? std::to_string(safe_num(s.p99_deadline_util)) : "null")
        << ",\"p99Available\":" << (s.p99_available ? "true" : "false")
        << ",\"schedstatSupported\":" << (s.schedstat_supported ? "true" : "false")
        << ",\"runqueueDelayMs\":" << safe_num(s.runqueue_delay_ms)
        << ",\"starvationPressure\":" << (s.starvation_pressure >= 0.0 ? std::to_string(safe_num(s.starvation_pressure)) : "null")
        << ",\"vmstatSupported\":" << (s.vmstat_supported ? "true" : "false")
        << ",\"refaultFilePerSec\":" << safe_num(s.refault_file_per_sec)
        << ",\"directReclaimPerSec\":" << safe_num(s.direct_reclaim_per_sec)
        << ",\"thrashingPressure\":" << safe_num(s.thrashing_pressure)
        << ",\"directReclaimStorm\":" << (s.direct_reclaim_storm ? "true" : "false")
        << ",\"appDnaLearned\":" << s.app_dna_learned
        << ",\"activeAppBias\":" << safe_num(s.active_app_bias, 1.0)
        << ",\"activeAppEfficiencyWeight\":" << safe_num(s.active_app_efficiency_weight, 1.0)
        << ",\"appDnaFlushCount\":" << s.app_dna_flush_count
        << ",\"chargingDamped\":" << (s.charging_damped ? "true" : "false")
        << "}"
        << ",\"powerConfig\":{"
        << "\"bypassCharging\":" << (s.config.bypass_charging ? "true" : "false")
        << ",\"bypassOnGaming\":" << (s.config.bypass_on_gaming ? "true" : "false")
        << ",\"autoGamingThermalBypass\":" << (s.config.auto_gaming_thermal_bypass ? "true" : "false")
        << ",\"chargeLimitPct\":" << s.config.charge_limit_pct
        << ",\"nightTrickleCharge\":" << (s.config.night_trickle_charge ? "true" : "false")
        << "}"
        << ",\"apps\":{"
        << "\"gaming\":" << serialize_string_array(gaming_list)
        << ",\"smoothness\":" << serialize_string_array(smoothness_list)
        << ",\"battery\":" << serialize_string_array(battery_list)
        << ",\"excluded\":" << serialize_string_array(excluded_list)
        << "}"
        << ",\"appDnaEntries\":" << serialize_app_dna_entries(s.app_dna_entries)
        << ",\"actuators\":{"
        << "\"perThreadUclampSupported\":" << (s.thread_stats.supported ? "true" : "false")
        << ",\"boostedTids\":" << s.thread_stats.active_boosted_tids
        << ",\"threadUclampMin\":" << s.thread_stats.last_util_min
        << ",\"threadUclampMax\":" << s.thread_stats.last_util_max
        << ",\"storageBurstActive\":" << (s.storage_stats.burst_active ? "true" : "false")
        << ",\"readAheadKb\":" << s.storage_stats.active_read_ahead_kb
        << ",\"backgroundIsolated\":" << (s.storage_stats.background_isolated ? "true" : "false")
        << ",\"prereadFiles\":" << s.storage_stats.preread_files_total
        << ",\"prereadBytes\":" << s.storage_stats.preread_bytes_total
        << ",\"managedEnvelopeNodes\":" << s.envelope_stats.managed_nodes
        << ",\"easTopAppCapPct\":" << s.envelope_stats.eas_top_app_cap_pct
        << ",\"easCappedGroups\":" << s.envelope_stats.eas_capped_groups
        << ",\"semanticKnobsDiscovered\":" << s.semantic_stats.discovered_total
        << ",\"semanticKnobsActive\":" << s.semantic_stats.active_managed
        << ",\"memoryBusKnobs\":" << s.semantic_stats.memory_bus_knobs
        << ",\"semanticKnobLeaves\":" << serialize_string_array(s.semantic_knob_leaves)
        << ",\"contendedNodes\":" << s.contended_paths.size()
        << ",\"contendedPaths\":" << serialize_string_array(s.contended_paths)
        << ",\"oemYieldedNodes\":" << s.oem_yielded_paths.size()
        << ",\"oemYieldedPaths\":" << serialize_string_array(s.oem_yielded_paths)
        << "}"
        << ",\"tamperGuard\":{"
        << "\"enabled\":true"
        << ",\"lockedNodes\":" << s.locked_nodes
        << ",\"guardedNodes\":" << s.guarded_nodes
        << ",\"guardedPaths\":" << serialize_string_array(s.guarded_paths)
        << ",\"quarantinedNodes\":" << s.quarantined_nodes
        << ",\"totalEvents\":" << s.total_tamper_events
        << "}"
        << ",\"tamperEvents\":" << serialize_tamper_events_array(s.tamper_events)
        << ",\"coupledOrchestration\":{"
        << "\"regime\":" << static_cast<unsigned>(s.symbiotic_regime)
        << ",\"memoryBusScale\":" << safe_num(s.memory_bus_scale, 1.0)
        << ",\"gpuHeadroomScale\":" << safe_num(s.gpu_headroom_scale, 1.0)
        << ",\"waterfillPowerTransferPct\":" << safe_num(s.waterfill_power_transfer_pct, 0.0)
        << ",\"schedulerResponsivenessScale\":" << safe_num(s.scheduler_responsiveness_scale, 1.0)
        << ",\"thermalStepdownLead\":" << safe_num(s.thermal_stepdown_lead, 0.0)
        << ",\"couplingMask\":" << static_cast<unsigned>(s.coupling_mask)
        << ",\"memoryBusNodes\":" << s.topo.memory_bus_nodes.size()
        << "}"
        << ",\"causalVerification\":{"
        << "\"effectiveCount\":" << s.causal_effective_count
        << ",\"bypassedCount\":" << s.causal_bypassed_count
        << ",\"flushCount\":" << s.causal_flush_count
        << ",\"domains\":{";
    for (size_t i = 0U; i < v6::CausalVerifier::kDomainCount; ++i) {
        if (i != 0U) out << ',';
        const auto& d = s.causal_domains[i];
        out << json_str(v6::CausalVerifier::domain_key(static_cast<v6::CausalDomain>(i))) << ":{"
            << "\"state\":" << json_str(v6::CausalVerifier::state_name(d.state))
            << ",\"samples\":" << d.samples
            << ",\"score\":" << safe_num(d.score)
            << ",\"confidence\":" << d.confidence
            << ",\"bypassReason\":" << json_str(v6::CausalVerifier::bypass_reason_name(d.bypass_reason))
            << '}';
    }
    out << "}}"
        << ",\"siliconEdp\":{"
        << "\"calibrated\":" << (s.silicon_edp.calibrated ? "true" : "false")
        << ",\"confidence\":" << s.silicon_edp.confidence
        << ",\"blend\":" << safe_num(s.silicon_edp.blend)
        << ",\"kneeScale\":" << safe_num(s.silicon_edp.knee_scale, 0.78)
        << ",\"powerExponent\":" << safe_num(s.silicon_edp.power_exponent, 1.8)
        << ",\"effectiveExponent\":" << safe_num(s.silicon_edp.effective_exponent, 1.8)
        << ",\"samples\":" << s.silicon_edp.total_samples
        << ",\"populatedBins\":" << s.silicon_edp.populated_bins
        << ",\"flushCount\":" << s.silicon_edp.flush_count
        << "}"
        << ",\"conflictingModules\":" << (s.conflicting_modules_json.empty() ? "[]" : s.conflicting_modules_json)
        << ",\"autoDisableConflicts\":" << (s.config.auto_disable_conflicts ? "true" : "false")
        << ",\"hardware\":{"
        << "\"socModel\":" << json_str(s.topo.soc_model)
        << ",\"kernelVersion\":" << json_str(s.topo.kernel_version)
        << ",\"storageType\":" << json_str(HardwareProbe::storage_type_name(s.topo.primary_storage))
        << ",\"gpuModel\":" << json_str(s.topo.gpu.model)
        << ",\"ramBytes\":" << s.topo.total_ram_bytes
        << ",\"zramBytes\":" << s.topo.zram_bytes
        << ",\"refreshHz\":" << s.topo.refresh_hz
        << ",\"cpuClusters\":" << s.topo.cpu_clusters.size()
        << ",\"mglruAvailable\":" << (!s.topo.vm.mglru_min_ttl_path.empty() ? "true" : "false")
        << ",\"cgroupV2Available\":" << (!s.topo.cgroups.top_app_procs_path.empty() ? "true" : "false")
        << ",\"umbrellaKernel\":" << serialize_umbrella_json(s.topo.umbrella)
        << "}"
        << ",\"graphics\":{"
        << "\"gpuVendor\":" << json_str(s.graphics.gpu_vendor)
        << ",\"gpuModel\":" << json_str(s.graphics.gpu_model)
        << ",\"vulkanAvailable\":" << (s.graphics.vulkan_available ? "true" : "false")
        << ",\"vulkanHal\":" << json_str(s.graphics.vulkan_hal)
        << ",\"vulkanDriverPath\":" << json_str(s.graphics.vulkan_driver_path)
        << ",\"angleAvailable\":" << (s.graphics.angle_available ? "true" : "false")
        << ",\"customDriverDetected\":" << (s.graphics.custom_driver_detected ? "true" : "false")
        << ",\"customDriverName\":" << json_str(s.graphics.custom_driver_name)
        << ",\"hwuiRenderer\":" << json_str(s.graphics.hwui_renderer)
        << ",\"renderEngineBackend\":" << json_str(s.graphics.render_engine_backend)
        << ",\"eglDriver\":" << json_str(s.graphics.egl_driver)
        << ",\"foregroundApi\":" << json_str(v6::GraphicsApiProbe::foreground_api_name(s.graphics.foreground_api))
        << ",\"vulkanPipelineBoost\":" << (s.graphics.vulkan_pipeline_boost ? "true" : "false")
        << "}"
        << ",\"daemonIntelligence\":{"
        << "\"awakeCadenceHz\":" << safe_num(s.awake_cadence_hz, 1.0)
        << ",\"suppressedFalseJanks\":" << s.suppressed_false_janks
        << ",\"preloaderBucket\":" << json_str(s.preloader_bucket)
        << ",\"preloaderDwellFiltered\":" << s.preloader_dwell_filtered
        << ",\"sensorHealth\":" << json_str(s.sensor_health)
        << "}"
        << ",\"synapticCortex\":" << [&]() -> std::string {
            const auto& sc = s.synaptic_cortex;
            const auto& cb = sc.context_belief;
            const auto& cn = cb.neurons;
            const auto& cc = sc.consensus;
            std::vector<std::string> vetoes;
            if ((cc.veto_mask & v6::CortexVeto::kScreenOff) != 0U) vetoes.emplace_back("screen_off");
            if ((cc.veto_mask & v6::CortexVeto::kAppExcluded) != 0U) vetoes.emplace_back("app_excluded");
            if ((cc.veto_mask & v6::CortexVeto::kThermalHard) != 0U) vetoes.emplace_back("thermal_hard");
            if ((cc.veto_mask & v6::CortexVeto::kThermalWarm) != 0U) vetoes.emplace_back("thermal_warm");
            if ((cc.veto_mask & v6::CortexVeto::kUnplugged) != 0U) vetoes.emplace_back("unplugged");
            if ((cc.veto_mask & v6::CortexVeto::kLowSocFloor) != 0U) vetoes.emplace_back("low_soc_floor");
            if ((cc.veto_mask & v6::CortexVeto::kNonGameWorkload) != 0U) vetoes.emplace_back("non_game_workload");
            if ((cc.veto_mask & v6::CortexVeto::kMemoryStorm) != 0U) vetoes.emplace_back("memory_storm");
            if ((cc.veto_mask & v6::CortexVeto::kObserving) != 0U) vetoes.emplace_back("observing");
            if ((cc.veto_mask & v6::CortexVeto::kCellDegraded) != 0U) vetoes.emplace_back("cell_degraded");

            std::ostringstream o;
            o << "{\"tickCount\":" << sc.tick_count
              << ",\"dominantIntent\":" << json_str(v6::SynapticCortex::intent_name(cc.dominant_intent))
              << ",\"bottleneck\":" << json_str(v6::SynapticCortex::bottleneck_name(cc.bottleneck))
              << ",\"vetoMask\":" << cc.veto_mask
              << ",\"activeVetoes\":" << serialize_string_array(vetoes)
              << ",\"consensus\":{"
              << "\"netExcitation\":" << safe_num(cc.net_excitation)
              << ",\"netInhibition\":" << safe_num(cc.net_inhibition)
              << ",\"coherenceScore\":" << safe_num(cc.coherence_score, 1.0)
              << ",\"recommendedHeadroom\":" << safe_num(cc.recommended_headroom, 1.0)
              << ",\"allowGaming\":" << (cc.allow_gaming_mode ? "true" : "false")
              << ",\"allowPerformanceGov\":" << (cc.allow_performance_governor ? "true" : "false")
              << ",\"allowAutoBypass\":" << (cc.allow_auto_bypass_charging ? "true" : "false")
              << ",\"allowSpeculativeBoost\":" << (cc.allow_speculative_boost ? "true" : "false")
              << ",\"allowMemoryPrefetch\":" << (cc.allow_memory_prefetch ? "true" : "false")
              << "},\"contextBelief\":{"
              << "\"gamingProb\":" << safe_num(cb.gaming_prob)
              << ",\"interactiveProb\":" << safe_num(cb.interactive_prob)
              << ",\"mediaProb\":" << safe_num(cb.media_prob)
              << ",\"cameraProb\":" << safe_num(cb.camera_prob)
              << ",\"idleProb\":" << safe_num(cb.idle_prob, 1.0)
              << ",\"gamingLatched\":" << (cb.gaming_latched ? "true" : "false")
              << ",\"neurons\":{"
              << "\"engine3d\":" << safe_num(cn.engine_3d)
              << ",\"graphicsApi\":" << safe_num(cn.graphics_api)
              << ",\"loadCoherence\":" << safe_num(cn.load_coherence)
              << ",\"framePacing\":" << safe_num(cn.frame_pacing)
              << ",\"touchRhythm\":" << safe_num(cn.touch_rhythm)
              << ",\"semanticInhibit\":" << safe_num(cn.semantic_inhibit)
              << ",\"appDnaPrior\":" << safe_num(cn.app_dna_prior)
              << ",\"totalLogOdds\":" << safe_num(cn.total_log_odds)
              << ",\"instantProb\":" << safe_num(cn.instant_prob)
              << "}},\"ganglia\":{";
            for (size_t gi = 0U; gi < v6::SynapticBusSnapshot::kGanglionCount; ++gi) {
                if (gi != 0U) o << ',';
                const auto& g = sc.ganglia[gi];
                o << json_str(v6::SynapticCortex::ganglion_name(static_cast<v6::GanglionId>(gi))) << ":{"
                  << "\"excitatory\":" << safe_num(g.excitatory)
                  << ",\"inhibitory\":" << safe_num(g.inhibitory)
                  << ",\"confidence\":" << safe_num(g.confidence)
                  << ",\"vetoMask\":" << g.veto_mask
                  << '}';
            }
            o << "}}";
            return o.str();
        }()
        << ",\"systemLearning\":" << serialize_system_learning(s.system_learning)
        << ",\"memory\":{"
        << "\"totalBytes\":" << s.memory.total_bytes
        << ",\"availableBytes\":" << s.memory.available_bytes
        << ",\"swapTotalBytes\":" << s.memory.swap_total_bytes
        << ",\"swapFreeBytes\":" << s.memory.swap_free_bytes
        << "}"
        << ",\"cpuClusters\":[";
    for (size_t i = 0; i < s.topo.cpu_clusters.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& c = s.topo.cpu_clusters[i];
        const uint64_t cur_khz = (i < s.cluster_cur_khz.size()) ? s.cluster_cur_khz[i] : 0U;
        const uint64_t min_khz = c.opps_khz.empty() ? 0U : c.opps_khz.front();
        const uint64_t max_khz = c.opps_khz.empty() ? 0U : c.opps_khz.back();
        out << "{\"role\":" << json_str(HardwareProbe::cluster_role_name(c.role))
            << ",\"governor\":" << json_str(c.governor)
            << ",\"curKhz\":" << cur_khz
            << ",\"minKhz\":" << min_khz
            << ",\"maxKhz\":" << max_khz
            << ",\"capacity\":" << c.capacity
            << ",\"availableGovernors\":" << serialize_string_array(c.available_governors) << '}';
    }
    out << "]"
        << ",\"thermalZones\":[";
    for (size_t i = 0; i < s.thermal_zones.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& z = s.thermal_zones[i];
        out << "{\"id\":" << json_str(z.id)
            << ",\"type\":" << json_str(z.type)
            << ",\"category\":" << json_str(z.category)
            << ",\"celsius\":" << safe_num(z.celsius) << '}';
    }
    out << "]"
        << ",\"batteryPower\":{"
        << "\"available\":" << (s.battery.available ? "true" : "false")
        << ",\"charging\":" << (s.battery.charging ? "true" : "false")
        << ",\"fastCharging\":" << (s.battery.fast_charging ? "true" : "false")
        << ",\"thermalStepActive\":" << (s.battery.thermal_step_active ? "true" : "false")
        << ",\"temperatureCelsius\":" << (s.battery.temperature_celsius >= 0.0 ? std::to_string(safe_num(s.battery.temperature_celsius)) : "null")
        << ",\"currentMa\":" << safe_num(s.battery.current_ma)
        << ",\"voltageMv\":" << safe_num(s.battery.voltage_mv)
        << ",\"powerMw\":" << safe_num(s.battery.power_mw)
        << ",\"chargeLimitUa\":" << s.battery.charge_limit_ua
        << ",\"oemBaselineUa\":" << s.battery.oem_baseline_ua
        << ",\"capacityPct\":" << (s.battery.battery_capacity_pct >= 0 ? std::to_string(s.battery.battery_capacity_pct) : "null")
        << ",\"bypassSupported\":" << (s.battery.bypass_supported ? "true" : "false")
        << ",\"bypassActive\":" << (s.battery.bypass_active ? "true" : "false")
        << ",\"bypassReason\":" << json_str(s.battery.bypass_reason)
        << ",\"bypassMode\":" << json_str(s.battery.bypass_mode)
        << ",\"bypassHardwareVerified\":" << (s.battery.bypass_hardware_verified ? "true" : "false")
        << ",\"chargeLimitPct\":" << s.battery.charge_limit_pct
        << ",\"status\":" << json_str(s.battery.status)
        << ",\"chargingHeatRateCpm\":" << safe_num(s.battery.charging_heat_rate_cpm, 0.0)
        << ",\"smartChargingState\":" << json_str(s.battery.smart_charging_state)
        << ",\"sohPct\":" << (s.battery.soh_pct >= 0.0 ? std::to_string(safe_num(s.battery.soh_pct)) : "null")
        << ",\"cycleCount\":" << (s.battery.cycle_count >= 0 ? std::to_string(s.battery.cycle_count) : "null")
        << ",\"kernelHealth\":" << json_str(s.battery.kernel_health)
        << ",\"internalResistanceMohm\":" << (s.battery.internal_resistance_mohm >= 0.0 ? std::to_string(safe_num(s.battery.internal_resistance_mohm)) : "null")
        << ",\"voltageSagActive\":" << (s.battery.voltage_sag_active ? "true" : "false")
        << ",\"socCliffDetected\":" << (s.battery.soc_cliff_detected ? "true" : "false")
        << ",\"degradedCellShield\":" << (s.battery.degraded_cell_shield ? "true" : "false")
        << ",\"cellHealthGrade\":" << json_str(s.battery.cell_health_grade)
        << ",\"cellHealthReason\":" << json_str(s.battery.cell_health_reason)
        << ",\"batteryTechnology\":" << json_str(s.battery.battery_technology)
        << ",\"batteryAuthentic\":" << json_str(s.battery.battery_authentic)
        << ",\"batteryModel\":" << json_str(s.battery.battery_model)
        << ",\"cellJouleLossMw\":" << safe_num(s.cell_joule_loss_mw, 0.0)
        << ",\"electrochemicalScaleCap\":" << safe_num(s.electrochemical_scale_cap, 1.0)
        << "}"
        << ",\"session\":{"
        << "\"uptimeSec\":" << s.session.uptime_sec
        << ",\"launchBursts\":" << s.session.launch_bursts
        << ",\"thermalGuardEvents\":" << s.session.thermal_guard_events
        << ",\"avgSocTempCelsius\":" << (avg_temp >= 0.0 ? std::to_string(safe_num(avg_temp)) : "null")
        << ",\"peakSocTempCelsius\":" << (s.session.peak_soc_temp_celsius >= 0.0 ? std::to_string(safe_num(s.session.peak_soc_temp_celsius)) : "null")
        << ",\"avgCapacityScale\":" << safe_num(avg_scale, 1.0)
        << "}"
        << ",\"episodes\":" << serialize_episodes_array(s.episodes)
        << ",\"history\":[";
    for (size_t i = 0; i < s.history.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& h = s.history[i];
        out << "{\"ts\":" << h.ts_ms
            << ",\"temp\":" << (std::isfinite(h.soc_temp) && h.soc_temp >= 0.0 ? std::to_string(h.soc_temp) : "null")
            << ",\"pressure\":" << safe_num(h.thermal_pressure)
            << ",\"cpu\":" << safe_num(h.cpu_util_pct)
            << ",\"scale\":" << safe_num(h.capacity_scale, 1.0)
            << ",\"mode\":" << json_str(h.mode) << '}';
    }
    out << "]}";
    return out.str();
}

std::string build_readonly_status_json() {
    HardwareProbe probe;
    ThermalMonitor thermal_mon;
    RuntimeStatusData data{};
    data.running = false;
    data.pid = 0;
    data.config = DaemonConfig::load_best_available(false);
    data.ctx.effective_profile = ContextEngine::parse_profile(data.config.profile);
    data.topo = probe.discover();
    data.memory = probe.read_memory_snapshot();
    for (const auto& c : data.topo.cpu_clusters) {
        data.cluster_cur_khz.push_back(probe.read_cluster_cur_freq_khz(c).value_or(0U));
    }
    const auto tb = thermal_mon.sample_bundle(false);
    data.soc_temp = tb.composite_celsius;
    data.battery_temp = tb.battery_celsius;
    data.thermal_pressure = tb.assessment.pressure;
    data.thermal_source = tb.assessment.source;
    data.thermal_zones = collect_thermal_zones(tb);
    data.gpu_busy_pct = probe.read_gpu_busy_pct(data.topo);
    data.cpu_psi = probe.read_psi_avg10("cpu");
    data.mem_psi = probe.read_psi_avg10("memory");
    data.io_psi = probe.read_psi_avg10("io");
    data.battery = HardwareLongevityManager::probe_battery_telemetry();
    data.battery.bypass_hardware_verified =
        HardwareLongevityManager::is_verified_bypass_soc(data.topo.soc_model);
    data.low_battery_eco = compute_low_battery_eco(data.battery);
    data.autonomous_regime = compute_autonomous_regime(data);
    v6::GraphicsApiProbe gprobe;
    gprobe.discover(data.topo.gpu.model);
    data.graphics = gprobe.sample(false, ForegroundGraphicsApi::Unknown, false);
    data.sensor_health = (!std::isfinite(data.soc_temp) || data.soc_temp < 0.0f)
                             ? "degraded_thermal"
                             : (!data.battery.available ? "degraded_battery" : "healthy");
    data.baseline_nodes = count_journal_entries();
    data.recovery_pending = !journal_clear();
    data.conflicting_modules_json = read_conflicting_modules_json();
    return build_status_json(data);
}

void print_readonly_status() {
    std::cout << build_readonly_status_json() << "\n" << std::flush;
}

std::string build_atlas_json() {
    HardwareProbe probe;
    ThermalMonitor thermal_mon;
    const auto topo = probe.discover();
    const auto tb = thermal_mon.sample_bundle(false);
    const auto zones = collect_thermal_zones(tb);
    const auto batt = HardwareLongevityManager::probe_battery_telemetry();
    ThreadSchedulerActuator probe_sched;
    const bool per_thread_uclamp = probe_sched.probe_support();

    std::ostringstream out;
    out << "{\"atlasFormat\":\"coreflow-atlas-v6\""
        << ",\"version\":" << json_str(kVersion)
        << ",\"socModel\":" << json_str(topo.soc_model)
        << ",\"kernelVersion\":" << json_str(topo.kernel_version)
        << ",\"umbrellaKernel\":" << serialize_umbrella_json(topo.umbrella)
        << ",\"refreshHz\":" << topo.refresh_hz
        << ",\"ramBytes\":" << topo.total_ram_bytes
        << ",\"zramBytes\":" << topo.zram_bytes
        << ",\"zramCompAlgorithm\":" << json_str(topo.vm.zram_comp_algorithm)
        << ",\"perThreadUclampSupported\":" << (per_thread_uclamp ? "true" : "false")
        << ",\"cgroupV2Available\":" << (!topo.cgroups.top_app_procs_path.empty() ? "true" : "false")
        << ",\"mglruAvailable\":" << (!topo.vm.mglru_min_ttl_path.empty() ? "true" : "false")
        << ",\"oledDisplayPowerNodes\":" << (topo.drm_dpms_paths.size() + topo.fb_blank_paths.size())
        << ",\"network\":{\"tcpCongestion\":" << json_str(topo.network.baseline_tcp_congestion)
        << ",\"availableTcp\":" << serialize_string_array(topo.network.available_tcp_congestion)
        << ",\"bbrAvailable\":" << (!topo.network.preferred_bbr_algo.empty() ? "true" : "false")
        << ",\"preferredBbr\":" << json_str(topo.network.preferred_bbr_algo)
        << ",\"defaultQdisc\":" << json_str(topo.network.baseline_qdisc)
        << "}"
        << ",\"cpuidle\":{\"driver\":" << json_str(topo.cpuidle.driver)
        << ",\"governor\":" << json_str(topo.cpuidle.governor)
        << ",\"stateCount\":" << topo.cpuidle.state_count
        << "}"
        << ",\"gpu\":{\"available\":" << (topo.gpu.available ? "true" : "false")
        << ",\"model\":" << json_str(topo.gpu.model)
        << ",\"isKgsl\":" << (topo.gpu.is_kgsl ? "true" : "false")
        << ",\"isMtkGed\":" << (topo.gpu.is_mtk_ged ? "true" : "false")
        << ",\"hasBusySensor\":" << (!topo.gpu.busy_path.empty() ? "true" : "false")
        << ",\"oppCount\":" << (topo.gpu.is_kgsl ? topo.gpu.kgsl_num_pwrlevels : topo.gpu.devfreq_opps_hz.size())
        << "}"
        << ",\"powerControl\":{\"available\":" << (batt.available ? "true" : "false")
        << ",\"bypassSupported\":" << (batt.bypass_supported ? "true" : "false")
        << ",\"bypassNode\":" << json_str(batt.bypass_node_path)
        << ",\"capacitySupported\":" << (batt.battery_capacity_pct >= 0 ? "true" : "false")
        << ",\"stepChargingSupported\":" << (batt.charge_limit_ua > 0U ? "true" : "false")
        << "}"
        << ",\"cpuClusters\":[";
    for (size_t i = 0; i < topo.cpu_clusters.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& c = topo.cpu_clusters[i];
        const uint64_t cur_khz = probe.read_cluster_cur_freq_khz(c).value_or(0U);
        out << "{\"role\":" << json_str(HardwareProbe::cluster_role_name(c.role))
            << ",\"governor\":" << json_str(c.governor)
            << ",\"curKhz\":" << cur_khz
            << ",\"minKhz\":" << (c.opps_khz.empty() ? 0U : c.opps_khz.front())
            << ",\"maxKhz\":" << (c.opps_khz.empty() ? 0U : c.opps_khz.back())
            << ",\"capacity\":" << c.capacity
            << ",\"availableGovernors\":" << serialize_string_array(c.available_governors) << '}';
    }
    out << "],\"storageQueues\":[";
    for (size_t i = 0; i < topo.storage_queues.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& q = topo.storage_queues[i];
        out << "{\"device\":" << json_str(q.device_name)
            << ",\"type\":" << json_str(HardwareProbe::storage_type_name(q.type))
            << ",\"baselineReadAheadKb\":" << q.baseline_read_ahead_kb
            << ",\"nrRequests\":" << q.nr_requests << '}';
    }
    out << "],\"thermalZones\":[";
    for (size_t i = 0; i < zones.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& z = zones[i];
        out << "{\"id\":" << json_str(z.id)
            << ",\"type\":" << json_str(z.type)
            << ",\"category\":" << json_str(z.category)
            << ",\"celsius\":" << safe_num(z.celsius) << '}';
    }
    out << "]}";
    return out.str();
}

void print_atlas() {
    std::cout << build_atlas_json() << "\n" << std::flush;
}

std::string build_capabilities_json() {
    HardwareProbe probe;
    const auto topo = probe.discover();
    const auto batt = HardwareLongevityManager::probe_battery_telemetry();
    ThreadSchedulerActuator probe_sched;
    const bool per_thread_uclamp = probe_sched.probe_support();
    std::ostringstream out;
    out << "{\"version\":" << json_str(kVersion)
        << ",\"socModel\":" << json_str(topo.soc_model)
        << ",\"kernelVersion\":" << json_str(topo.kernel_version)
        << ",\"storageType\":" << json_str(HardwareProbe::storage_type_name(topo.primary_storage))
        << ",\"gpuModel\":" << json_str(topo.gpu.model)
        << ",\"ramBytes\":" << topo.total_ram_bytes
        << ",\"zramBytes\":" << topo.zram_bytes
        << ",\"refreshHz\":" << topo.refresh_hz
        << ",\"cpuClusters\":" << topo.cpu_clusters.size()
        << ",\"rustPidEngine\":true"
        << ",\"perThreadUclampSupported\":" << (per_thread_uclamp ? "true" : "false")
        << ",\"mglruAvailable\":" << (!topo.vm.mglru_min_ttl_path.empty() ? "true" : "false")
        << ",\"cgroupV2Available\":" << (!topo.cgroups.top_app_procs_path.empty() ? "true" : "false")
        << ",\"bypassChargingSupported\":" << (batt.bypass_supported ? "true" : "false")
        << ",\"oledDisplayPowerNodes\":" << (topo.drm_dpms_paths.size() + topo.fb_blank_paths.size())
        << ",\"umbrellaKernelDetected\":" << (topo.umbrella.detected ? "true" : "false")
        << ",\"umbrellaKernel\":" << serialize_umbrella_json(topo.umbrella)
        << "}";
    return out.str();
}

void print_capabilities() {
    std::cout << build_capabilities_json() << "\n" << std::flush;
}

std::string build_journal_json() {
    struct JournalRow {
        std::string path;
        std::string factory_value;
        std::string active_value;
        bool modified{true};
    };
    std::vector<JournalRow> rows;
    const char* env_dir = std::getenv("COREFLOW_STATE_DIR");
    const std::string state_dir = (env_dir && env_dir[0] != '\0') ? std::string(env_dir) : std::string(kStateDir);
    const std::string jpath = state_dir + "/baseline.journal";
    UniqueFd fd(::open(jpath.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (fd.valid()) {
        struct stat st{};
        if (::fstat(fd.get(), &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0 && st.st_size <= 262144) {
            std::string raw(static_cast<size_t>(st.st_size), '\0');
            size_t off = 0;
            while (off < raw.size()) {
                const ssize_t n = ::read(fd.get(), raw.data() + off, raw.size() - off);
                if (n < 0 && errno == EINTR) continue;
                if (n <= 0) break;
                off += static_cast<size_t>(n);
            }
            raw.resize(off);
            std::istringstream ss(raw);
            std::string header;
            if (std::getline(ss, header) && header.rfind("CFJ", 0) == 0) {
                std::string line;
                while (std::getline(ss, line)) {
                    if (DaemonConfig::trim(line).empty()) continue;
                    std::vector<std::string> cols;
                    size_t start = 0;
                    while (start <= line.size()) {
                        const size_t tab = line.find('\t', start);
                        if (tab == std::string::npos) {
                            cols.push_back(line.substr(start));
                            break;
                        }
                        cols.push_back(line.substr(start, tab - start));
                        start = tab + 1U;
                    }
                    if (cols.size() >= 4U) {
                        JournalRow r{};
                        r.path = cols[0];
                        r.factory_value = hex_decode_journal_field(cols[1]);
                        r.active_value = hex_decode_journal_field(cols[3]);
                        r.modified = true;
                        rows.push_back(std::move(r));
                    } else if (cols.size() >= 2U) {
                        JournalRow r{};
                        r.path = cols[0];
                        r.factory_value = hex_decode_journal_field(cols[1]);
                        r.active_value = r.factory_value;
                        r.modified = true;
                        rows.push_back(std::move(r));
                    }
                }
            }
        }
    }

    std::ostringstream out;
    out << "{\"format\":\"CFJ4\",\"entryCount\":" << rows.size() << ",\"entries\":[";
    for (size_t i = 0; i < rows.size(); ++i) {
        if (i != 0U) out << ',';
        const auto& e = rows[i];
        out << "{\"path\":" << json_str(e.path)
            << ",\"factoryValue\":" << json_str(e.factory_value)
            << ",\"activeValue\":" << json_str(e.active_value)
            << ",\"modified\":" << (e.modified ? "true" : "false") << '}';
    }
    out << "]}";
    return out.str();
}

void print_journal() {
    std::cout << build_journal_json() << "\n" << std::flush;
}

void print_episodes() {
    std::string status_json;
    const pid_t live = daemon_pid();
    if (live > 0 && read_live_status_snapshot_str(live, status_json)) {
        const size_t pos = status_json.find("\"episodes\":[");
        if (pos != std::string::npos) {
            const size_t arr_start = status_json.find('[', pos);
            int depth = 0;
            bool in_str = false;
            bool esc = false;
            size_t arr_end = std::string::npos;
            for (size_t i = arr_start; i < status_json.size(); ++i) {
                const char c = status_json[i];
                if (in_str) {
                    if (esc) { esc = false; }
                    else if (c == '\\') { esc = true; }
                    else if (c == '"') { in_str = false; }
                    continue;
                }
                if (c == '"') { in_str = true; }
                else if (c == '[') { ++depth; }
                else if (c == ']') {
                    --depth;
                    if (depth == 0) { arr_end = i; break; }
                }
            }
            if (arr_end != std::string::npos) {
                std::cout << "{\"version\":" << json_str(kVersion)
                          << ",\"running\":true,\"episodes\":"
                          << status_json.substr(arr_start, arr_end - arr_start + 1U)
                          << "}\n" << std::flush;
                return;
            }
        }
    }
    std::cout << "{\"version\":" << json_str(kVersion) << ",\"running\":false,\"episodes\":[]}\n" << std::flush;
}

void print_diag() {
    std::string status_json;
    const pid_t live = daemon_pid();
    if (!(live > 0 && read_live_status_snapshot_str(live, status_json))) {
        status_json = build_readonly_status_json();
    }
    const std::string caps_json = build_capabilities_json();
    const std::string atlas_json = build_atlas_json();
    const std::string journal_json = build_journal_json();
#ifndef COREFLOW_BUILD_COMMIT
#define COREFLOW_BUILD_COMMIT "unknown"
#endif
    std::ostringstream out;
    out << "{\"reportFormat\":\"coreflow-diag-v6\""
        << ",\"version\":" << json_str(kVersion)
        << ",\"commit\":" << json_str(COREFLOW_BUILD_COMMIT)
        << ",\"generatedAtMs\":" << epoch_now_ms()
        << ",\"safetyMarkers\":{"
        << "\"safeMode\":" << (marker_exists("/data/adb/coreflow/SAFE_MODE") ? "true" : "false")
        << ",\"disable\":" << (marker_exists("/data/adb/coreflow/DISABLE") ? "true" : "false")
        << "}"
        << ",\"capabilities\":" << caps_json
        << ",\"atlas\":" << atlas_json
        << ",\"status\":" << status_json
        << ",\"journal\":" << journal_json
        << "}";
    std::cout << out.str() << "\n" << std::flush;
}

#ifdef COREFLOW_ENABLE_TEST_HOOKS
std::string build_sim_ready_json(const RuntimeStatusData& s) {
    std::ostringstream out;
    size_t unified_rl_clusters = 0U;
    for (const auto& c : s.topo.cpu_clusters) {
        if (!c.rate_limit_path.empty() && c.up_rate_limit_path.empty()) {
            ++unified_rl_clusters;
        }
    }
    out << "{\"socModel\":" << json_str(s.topo.soc_model)
        << ",\"gpuModel\":" << json_str(s.topo.gpu.model)
        << ",\"isKgsl\":" << (s.topo.gpu.is_kgsl ? "true" : "false")
        << ",\"isMtkGed\":" << (s.topo.gpu.is_mtk_ged ? "true" : "false")
        << ",\"gpuMinFreqPath\":" << (!s.topo.gpu.devfreq_min_freq_path.empty() ? "true" : "false")
        << ",\"storageType\":" << json_str(HardwareProbe::storage_type_name(s.topo.primary_storage))
        << ",\"refreshHz\":" << s.topo.refresh_hz
        << ",\"cpuClusters\":" << s.topo.cpu_clusters.size()
        << ",\"unifiedRateLimitClusters\":" << unified_rl_clusters
        << ",\"memoryBusNodes\":" << s.topo.memory_bus_nodes.size()
        << ",\"mglruAvailable\":" << (!s.topo.vm.mglru_min_ttl_path.empty() ? "true" : "false")
        << ",\"cgroupV2Available\":" << (!s.topo.cgroups.top_app_procs_path.empty() ? "true" : "false")
        << ",\"bypassSupported\":" << (s.battery.bypass_supported ? "true" : "false")
        << ",\"bootSettleActive\":" << (s.boot_settle_active ? "true" : "false")
        << ",\"semanticKnobsDiscovered\":" << s.semantic_stats.discovered_total
        << "}";
    return out.str();
}

std::string build_sim_tick_json(const RuntimeStatusData& s, uint64_t now_ms, size_t journal_entries) {
    std::ostringstream out;
    const char* mode_str = s.thermal_emergency ? "THERMAL_EMERGENCY"
        : s.thermal_guard ? "THERMAL_GUARD"
        : s.boot_settle_active ? "BOOT_SETTLE"
        : ContextEngine::mode_name(s.ctx.mode);
    out << "{\"nowMs\":" << now_ms
        << ",\"mode\":" << json_str(mode_str)
        << ",\"autonomousRegime\":" << json_str(s.autonomous_regime)
        << ",\"bootSettleActive\":" << (s.boot_settle_active ? "true" : "false")
        << ",\"bootRampProgress\":" << safe_num(s.boot_ramp_progress, 1.0)
        << ",\"capacityScale\":" << safe_num(s.capacity_scale, 1.0)
        << ",\"thermalGuard\":" << (s.thermal_guard ? "true" : "false")
        << ",\"thermalEmergency\":" << (s.thermal_emergency ? "true" : "false")
        << ",\"socTemp\":" << (std::isfinite(s.soc_temp) && s.soc_temp >= 0.0 ? std::to_string(s.soc_temp) : "null")
        << ",\"batteryTemp\":" << (std::isfinite(s.battery_temp) && s.battery_temp >= 0.0 ? std::to_string(s.battery_temp) : "null")
        << ",\"thermalPressure\":" << safe_num(s.thermal_pressure)
        << ",\"thermalVelocityCpm\":" << safe_num(s.thermal_velocity_cpm)
        << ",\"effectiveTargetC\":" << safe_num(s.effective_chassis_target_c, kChassisTargetCelsius)
        << ",\"powerBudgetMw\":" << (s.power_budget_mw >= 0.0 ? std::to_string(safe_num(s.power_budget_mw)) : "null")
        << ",\"modelValid\":" << (s.thermal_model.valid ? "true" : "false")
        << ",\"modelConfidence\":" << s.thermal_model.confidence
        << ",\"modelClosedLoop\":" << (s.thermal_model_closed_loop ? "true" : "false")
        << ",\"chassisFused\":" << (s.thermal_chassis_fused ? "true" : "false")
        << ",\"batteryCoarse1C\":" << (s.thermal_battery_coarse_1c ? "true" : "false")
        << ",\"modelAmbientC\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.ambient_c)) : "null")
        << ",\"modelRTheta\":" << (s.thermal_model.valid ? std::to_string(safe_num(s.thermal_model.r_theta_c_per_w)) : "null")
        << ",\"easTopAppCapPct\":" << s.envelope_stats.eas_top_app_cap_pct
        << ",\"easCappedGroups\":" << s.envelope_stats.eas_capped_groups
        << ",\"uclampMin\":" << s.thread_stats.last_util_min
        << ",\"uclampMax\":" << s.thread_stats.last_util_max
        << ",\"boostedTids\":" << s.thread_stats.active_boosted_tids
        << ",\"framePacingAvailable\":" << (s.frame_pacing_available ? "true" : "false")
        << ",\"framePacingVerified\":" << (s.frame_pacing_verified ? "true" : "false")
        << ",\"framePacingSource\":" << json_str(s.frame_pacing_source)
        << ",\"measuredFps\":" << safe_num(s.measured_fps)
        << ",\"jankRatio\":" << (s.jank_ratio >= 0.0 ? std::to_string(safe_num(s.jank_ratio)) : "null")
        << ",\"frameBudgetMs\":" << safe_num(s.frame_budget_ms, 16.6667)
        << ",\"p99FrameTimeMs\":" << (s.p99_available ? std::to_string(safe_num(s.p99_frame_time_ms)) : "null")
        << ",\"p99DeadlineUtil\":" << (s.p99_available && s.p99_deadline_util >= 0.0 ? std::to_string(safe_num(s.p99_deadline_util)) : "null")
        << ",\"p99Available\":" << (s.p99_available ? "true" : "false")
        << ",\"schedstatSupported\":" << (s.schedstat_supported ? "true" : "false")
        << ",\"runqueueDelayMs\":" << safe_num(s.runqueue_delay_ms)
        << ",\"starvationPressure\":" << (s.starvation_pressure >= 0.0 ? std::to_string(safe_num(s.starvation_pressure)) : "null")
        << ",\"vmstatSupported\":" << (s.vmstat_supported ? "true" : "false")
        << ",\"refaultFilePerSec\":" << safe_num(s.refault_file_per_sec)
        << ",\"directReclaimPerSec\":" << safe_num(s.direct_reclaim_per_sec)
        << ",\"thrashingPressure\":" << safe_num(s.thrashing_pressure)
        << ",\"directReclaimStorm\":" << (s.direct_reclaim_storm ? "true" : "false")
        << ",\"memoryHealthPct\":" << s.storage_stats.memory_health_pct
        << ",\"readAheadKb\":" << s.storage_stats.active_read_ahead_kb
        << ",\"backgroundIsolated\":" << (s.storage_stats.background_isolated ? "true" : "false")
        << ",\"prereadFiles\":" << s.storage_stats.preread_files_total
        << ",\"bypassSupported\":" << (s.battery.bypass_supported ? "true" : "false")
        << ",\"bypassActive\":" << (s.battery.bypass_active ? "true" : "false")
        << ",\"bypassReason\":" << json_str(s.battery.bypass_reason)
        << ",\"chargingDamped\":" << (s.charging_damped ? "true" : "false")
        << ",\"contendedNodes\":" << s.contended_paths.size()
        << ",\"oemYieldedNodes\":" << s.oem_yielded_paths.size()
        << ",\"oemYieldedPaths\":" << serialize_string_array(s.oem_yielded_paths)
        << ",\"managedEnvelopeNodes\":" << s.envelope_stats.managed_nodes
        << ",\"semanticKnobsActive\":" << s.semantic_stats.active_managed
        << ",\"baselineNodes\":" << s.baseline_nodes
        << ",\"journalEntries\":" << journal_entries;
    std::vector<std::string> eff_domains;
    std::vector<std::string> byp_domains;
    for (size_t i = 0U; i < v6::CausalVerifier::kDomainCount; ++i) {
        const auto dom = static_cast<v6::CausalDomain>(i);
        if (s.causal_domains[i].state == v6::CausalState::VerifiedEffective) {
            eff_domains.emplace_back(v6::CausalVerifier::domain_key(dom));
        } else if (s.causal_domains[i].state == v6::CausalState::BypassedIneffective) {
            byp_domains.emplace_back(v6::CausalVerifier::domain_key(dom));
        }
    }
    out << ",\"lockedNodes\":" << s.locked_nodes
        << ",\"quarantinedNodes\":" << s.quarantined_nodes
        << ",\"causalEffectiveCount\":" << s.causal_effective_count
        << ",\"causalBypassedCount\":" << s.causal_bypassed_count
        << ",\"causalEffectiveDomains\":" << serialize_string_array(eff_domains)
        << ",\"causalBypassedDomains\":" << serialize_string_array(byp_domains)
        << ",\"edpCalibrated\":" << (s.silicon_edp.calibrated ? "true" : "false")
        << ",\"edpConfidence\":" << s.silicon_edp.confidence
        << ",\"edpKneeScale\":" << safe_num(s.silicon_edp.knee_scale, 0.78)
        << ",\"edpPowerExponent\":" << safe_num(s.silicon_edp.power_exponent, 1.8)
        << ",\"edpEffectiveExponent\":" << safe_num(s.silicon_edp.effective_exponent, 1.8)
        << ",\"edpSamples\":" << s.silicon_edp.total_samples
        << ",\"edpFlushCount\":" << s.silicon_edp.flush_count
        << "}";
    return out.str();
}
#endif

} // namespace coreflow::daemon
