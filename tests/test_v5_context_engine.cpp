#include "coreflow/v5/context_engine.hpp"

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
    char tpl[] = "/tmp/coreflow-v5-ctx-XXXXXX";
    const char* created = ::mkdtemp(tpl);
    assert(created != nullptr);
    const fs::path root(created);
    const fs::path proc = root / "proc";

    // Synthetic foreground app + critical threads
    write_file(root / "top_app_procs", "4200\n4321\n");
    write_file(proc / "4200/cmdline", std::string("com.android.systemui\0", 21));
    write_file(proc / "4321/cmdline", std::string("com.example.game\0", 17));
    write_file(proc / "4321/task/4321/comm", "com.example.game\n");
    write_file(proc / "4321/task/4322/comm", "RenderThread\n");
    write_file(proc / "4321/task/4323/comm", "UnityMain\n");
    write_file(proc / "4321/task/4324/comm", "AsyncLogWorker\n");

    // Synthetic surfaceflinger
    write_file(proc / "900/cmdline", std::string("/system/bin/surfaceflinger\0", 27));
    write_file(proc / "900/task/900/comm", "surfaceflinger\n");
    write_file(proc / "900/task/901/comm", "RenderEngine\n");

    ContextEngine engine(proc.string());
    engine.set_profile(PerformanceProfile::Balanced);
    engine.set_app_rules({"com.example.forcedgame"}, {"com.android.camera"});

    const auto fg = engine.resolve_foreground_app((root / "top_app_procs").string());
    assert(fg.pid == 4321);
    assert(fg.package_name == "com.example.game");
    assert(fg.critical_tids.size() == 3U); // 4321 (UI), 4322 (RenderThread), 4323 (UnityMain)

    // HyperOS / Android 15 regression: top-app contains persistent daemons (adj < 0),
    // perceptible IME keyboard (adj = 200), bound Play Services (adj = 0 without RenderThread),
    // helper shell binaries (/.../bash), and the real fg app (adj = 0 with RenderThread).
    write_file(root / "hyperos_top_app", "1312\n2523\n5393\n13821\n18000\n22235\n27597\n");
    write_file(proc / "1312/cmdline", std::string("zygote64\0", 9));
    write_file(proc / "1312/oom_score_adj", "-1000\n");
    write_file(proc / "2523/cmdline", std::string("system_server\0", 14));
    write_file(proc / "2523/oom_score_adj", "-900\n");
    write_file(proc / "5393/cmdline", std::string("com.google.android.gms\0", 23));
    write_file(proc / "5393/oom_score_adj", "0\n");
    write_file(proc / "5393/task/5393/comm", "oid.gms\n");
    write_file(proc / "5393/task/5394/comm", "Binder:5393_1\n");
    write_file(proc / "13821/cmdline", std::string("com.preff.kb.xm\0", 16));
    write_file(proc / "13821/oom_score_adj", "200\n");
    write_file(proc / "18000/cmdline", std::string("com.termux\0", 11));
    write_file(proc / "18000/oom_score_adj", "0\n");
    write_file(proc / "18000/task/18000/comm", "com.termux\n");
    write_file(proc / "18000/task/18005/comm", "RenderThread\n");
    write_file(proc / "22235/cmdline", std::string("/data/data/com.termux/files/usr/bin/bash\0", 41));
    write_file(proc / "22235/oom_score_adj", "0\n");
    write_file(proc / "27597/cmdline", std::string("com.qti.qcc\0", 12));
    write_file(proc / "27597/oom_score_adj", "-800\n");

    const auto hyperos_fg = engine.resolve_foreground_app((root / "hyperos_top_app").string());
    assert(hyperos_fg.pid == 18000);
    assert(hyperos_fg.package_name == "com.termux");
    assert(hyperos_fg.critical_tids.size() == 2U);

    const auto sf_tids = engine.resolve_surfaceflinger_tids();
    assert(sf_tids.size() == 2U); // 900, 901

    // 1. Launching a new app enters LaunchBurst immediately
    ContextSignalInput sig{};
    sig.now_ms = 1000;
    sig.foreground_pid = 4321;
    sig.foreground_package = "com.example.browser";
    auto dec = engine.evaluate(sig);
    assert(dec.mode == ContextMode::LaunchBurst);
    assert(dec.newly_launched_app);

    // 2. After launch burst expires without touch/load -> Efficiency
    sig.now_ms = 4000;
    dec = engine.evaluate(sig);
    assert(dec.mode == ContextMode::Efficiency);
    assert(!dec.newly_launched_app);

    // 3. Touch notification -> Interactive immediately
    engine.notify_touch(4100);
    sig.now_ms = 4150;
    dec = engine.evaluate(sig);
    assert(dec.mode == ContextMode::Interactive);

    // 4. Sustained GPU load >= 65% for 5 ticks -> Gaming (hysteretic, prevents UI blur false positives)
    sig.gpu_busy_pct = 68.0;
    sig.now_ms = 5000;
    assert(engine.evaluate(sig).mode == ContextMode::Efficiency); // streak 1
    sig.now_ms = 6000;
    assert(engine.evaluate(sig).mode == ContextMode::Efficiency); // streak 2
    sig.now_ms = 7000;
    assert(engine.evaluate(sig).mode == ContextMode::Efficiency); // streak 3
    sig.now_ms = 8000;
    assert(engine.evaluate(sig).mode == ContextMode::Efficiency); // streak 4
    sig.now_ms = 9000;
    assert(engine.evaluate(sig).mode == ContextMode::Gaming);     // streak 5 -> latched

    // 5. Excluded app immediately yields stock OEM behavior
    sig.now_ms = 8000;
    sig.foreground_pid = 5555;
    sig.foreground_package = "com.android.camera";
    dec = engine.evaluate(sig);
    assert(dec.mode == ContextMode::Excluded);
    assert(dec.app_excluded);

    // 6. Legacy manual gaming/smoothness/battery app buckets are parsed safely but ignored at runtime;
    //    real-time telemetry + excluded_apps own mode decisions cleanly.
    sig.now_ms = 9000;
    sig.gpu_busy_pct = std::nullopt;
    sig.foreground_pid = 6666;
    sig.foreground_package = "com.example.forcedgame";
    assert(engine.evaluate(sig).mode == ContextMode::LaunchBurst);
    sig.now_ms = 12000;
    dec = engine.evaluate(sig);
    assert(dec.mode == ContextMode::Efficiency && !dec.app_forced_gaming);
    assert(dec.effective_profile == PerformanceProfile::Balanced);

    // 7. ScreenOff overrides everything
    sig.now_ms = 13000;
    sig.screen_off = true;
    assert(engine.evaluate(sig).mode == ContextMode::ScreenOff);

    // 8. Low-Battery Auto-Eco (<= 20% discharging) & Refresh-Rate-Adaptive OverScroller Fling Hold
    engine.set_profile(PerformanceProfile::Balanced);
    engine.set_app_rules(
        {"com.example.forcedgame"},
        {"com.android.camera"},
        {"com.instagram.android"},
        {"com.whatsapp"});
    sig.screen_off = false;
    sig.now_ms = 14000;
    sig.refresh_hz = 120;
    sig.low_battery_eco = false;
    sig.foreground_pid = 7001;
    sig.foreground_package = "com.instagram.android";
    dec = engine.evaluate(sig);
    assert(dec.effective_profile == PerformanceProfile::Balanced); // legacy smoothness_apps ignored
    // Expire launch burst, then verify 120Hz fling hold keeps Interactive alive at +850ms (<= 950ms)
    sig.now_ms = 16000;
    assert(engine.evaluate(sig).mode == ContextMode::Efficiency);
    engine.notify_touch(16100);
    sig.now_ms = 16950; // +850ms on 120Hz panel -> still Interactive (hold = 950ms)
    assert(engine.evaluate(sig).mode == ContextMode::Interactive);
    sig.now_ms = 17100; // +1000ms -> back to Efficiency
    assert(engine.evaluate(sig).mode == ContextMode::Efficiency);

    // Low-Battery Auto-Eco maps effective_profile to Battery (low_battery_eco) and trims fling hold to 500ms
    sig.now_ms = 17500;
    sig.low_battery_eco = true;
    sig.foreground_pid = 7002;
    sig.foreground_package = "com.whatsapp";
    dec = engine.evaluate(sig);
    assert(dec.effective_profile == PerformanceProfile::Battery);
    sig.now_ms = 19000;
    assert(engine.evaluate(sig).mode == ContextMode::Efficiency);
    engine.notify_touch(19100);
    sig.now_ms = 19550; // +450ms -> still Interactive (hold = 500ms)
    assert(engine.evaluate(sig).mode == ContextMode::Interactive);
    sig.now_ms = 19700; // +600ms -> relaxed to Efficiency
    assert(engine.evaluate(sig).mode == ContextMode::Efficiency);
    sig.low_battery_eco = false;

    // 9. GPU-less MediaTek/emulator auto-gaming via game engine thread + sustained CPU load
    assert(ContextEngine::is_game_engine_thread_name("EmuThread"));
    assert(ContextEngine::is_critical_render_thread_name("CrRendererMain"));
    sig.gpu_busy_pct = std::nullopt;
    sig.has_game_thread = true;
    sig.cpu_util_pct = 62.0;
    sig.foreground_pid = 7003;
    sig.foreground_package = "org.ppsspp.ppsspp";
    sig.now_ms = 20000;
    assert(engine.evaluate(sig).mode == ContextMode::LaunchBurst);
    sig.now_ms = 22500;
    (void)engine.evaluate(sig);
    sig.now_ms = 23500;
    assert(engine.evaluate(sig).mode == ContextMode::Gaming);

    // 10. HyperOS/Android background services without RenderThread must never hijack foreground or trigger LaunchBurst
    assert(ContextEngine::is_background_system_service("com.xiaomi.xmsf"));
    assert(ContextEngine::is_background_system_service("com.milink.service"));
    assert(ContextEngine::is_background_system_service("com.android.externalstorage"));
    assert(!ContextEngine::is_background_system_service("com.miHoYo.GenshinImpact"));
    write_file(root / "bg_only_top_app", "31001\n31002\n31003\n");
    write_file(proc / "31001/cmdline", std::string("com.xiaomi.xmsf\0", 16));
    write_file(proc / "31001/oom_score_adj", "0\n");
    write_file(proc / "31001/task/31001/comm", "com.xiaomi.xmsf\n");
    write_file(proc / "31002/cmdline", std::string("com.milink.service\0", 19));
    write_file(proc / "31002/oom_score_adj", "0\n");
    write_file(proc / "31002/task/31002/comm", "milink.service\n");
    write_file(proc / "31003/cmdline", std::string("com.android.externalstorage\0", 28));
    write_file(proc / "31003/oom_score_adj", "0\n");
    write_file(proc / "31003/task/31003/comm", "externalstorage\n");
    const auto bg_fg = engine.resolve_foreground_app((root / "bg_only_top_app").string());
    assert(bg_fg.pid == 0);
    assert(bg_fg.package_name.empty());

    // 11. HyperFluid Camera fast-launch & MediaCodec full-chain detection
    assert(ContextEngine::is_camera_package("com.android.camera"));
    assert(ContextEngine::is_camera_package("com.miui.camera"));
    assert(!ContextEngine::is_camera_package("com.whatsapp"));
    assert(ContextEngine::is_media_pipeline_thread_name("MediaCodec_loop"));
    assert(ContextEngine::is_media_pipeline_thread_name("ExoPlayer:Playback"));

    write_file(proc / "4100/cmdline", std::string("/system/bin/cameraserver\0", 25));
    write_file(proc / "4100/task/4100/comm", "cameraserver\n");
    write_file(proc / "4100/task/4101/comm", "Binder:4100_1\n");
    const auto cam_tids = engine.resolve_camera_hal_tids();
    assert(cam_tids.size() >= 2U);

    // Media playback stays smoothly Interactive without touch
    ContextSignalInput media_sig{};
    media_sig.now_ms = 40000;
    media_sig.foreground_pid = 8001;
    media_sig.foreground_package = "com.google.android.youtube";
    media_sig.has_media_thread = true;
    (void)engine.evaluate(media_sig); // LaunchBurst
    media_sig.now_ms = 45000;
    const auto media_dec = engine.evaluate(media_sig);
    assert(media_dec.mode == ContextMode::Interactive && media_dec.media_pipeline_active);

    // 12. Play Protect / HyperOS verifier & MSA background services are filtered, and rapid 200ms ticks
    // with one stale GPU spike cannot falsely latch Gaming mode within < 1.6s.
    assert(ContextEngine::is_background_system_service("com.google.android.verifier"));
    assert(ContextEngine::is_background_system_service("com.miui.guardprovider"));
    assert(ContextEngine::is_background_system_service("com.miui.msa.global"));
    ContextSignalInput fast_sig{};
    fast_sig.foreground_pid = 8002;
    fast_sig.foreground_package = "com.example.notes";
    fast_sig.now_ms = 50000;
    (void)engine.evaluate(fast_sig); // LaunchBurst
    fast_sig.gpu_busy_pct = 68.0;
    fast_sig.now_ms = 52000;
    assert(engine.evaluate(fast_sig).mode == ContextMode::Efficiency); // streak 1
    fast_sig.now_ms = 52200;
    assert(engine.evaluate(fast_sig).mode == ContextMode::Efficiency); // ignored (< 800ms)
    fast_sig.now_ms = 52400;
    assert(engine.evaluate(fast_sig).mode == ContextMode::Efficiency); // ignored (< 800ms)
    fast_sig.now_ms = 53000;
    assert(engine.evaluate(fast_sig).mode == ContextMode::Efficiency); // streak 2
    fast_sig.now_ms = 54000;
    assert(engine.evaluate(fast_sig).mode == ContextMode::Efficiency); // streak 3
    fast_sig.now_ms = 55000;
    assert(engine.evaluate(fast_sig).mode == ContextMode::Efficiency); // streak 4
    fast_sig.now_ms = 56000;
    assert(engine.evaluate(fast_sig).mode == ContextMode::Gaming);     // streak 5 (>= 4s sustained)

    // 13. Autonomous 3D Game thread uses 2-tick hysteresis without flapping on low CPU ticks
    engine.set_profile(PerformanceProfile::Balanced);
    ContextSignalInput gprof{};
    gprof.foreground_pid = 8003;
    gprof.foreground_package = "com.example.unitygame";
    gprof.has_game_thread = true;
    gprof.now_ms = 60000;
    (void)engine.evaluate(gprof); // LaunchBurst (2000ms for HeavyGame3D)
    gprof.now_ms = 63000;
    gprof.gpu_busy_pct = 10.0;
    gprof.cpu_util_pct = 18.0; // idle menu -> Efficiency
    assert(engine.evaluate(gprof).mode == ContextMode::Efficiency);
    gprof.now_ms = 64000;
    gprof.cpu_util_pct = 45.0;
    assert(engine.evaluate(gprof).mode == ContextMode::Efficiency); // streak 1 (needs 2 ticks)
    gprof.now_ms = 65000;
    assert(engine.evaluate(gprof).mode == ContextMode::Gaming);     // streak 2 -> latched cleanly

    // 14. Bayesian Engine Signature Detection: UnityMain thread and /proc/<pid>/maps libUE4.so -> HeavyGame3D vs StandardUi
    assert(fg.engine_class == AppEngineClass::HeavyGame3D);
    assert(hyperos_fg.engine_class == AppEngineClass::StandardUi);
    write_file(root / "ue4_top_app", "44500\n");
    write_file(proc / "44500/cmdline", std::string("com.tencent.ig\0", 15));
    write_file(proc / "44500/oom_score_adj", "0\n");
    write_file(proc / "44500/task/44500/comm", "com.tencent.ig\n");
    write_file(proc / "44500/task/44501/comm", "RenderThread\n");
    write_file(proc / "44500/maps",
               "70000000-70010000 r-xp 00000000 fd:00 1234 /data/app/com.tencent.ig/lib/arm64/libUE4.so\n");
    const auto ue4_fg = engine.resolve_foreground_app((root / "ue4_top_app").string());
    assert(ue4_fg.pid == 44500);
    assert(ue4_fg.engine_class == AppEngineClass::HeavyGame3D);

    // 15. System Launcher detection excludes launchers from LaunchBurst preread & BOOT_SETTLE soft bypass
    assert(ContextEngine::is_system_launcher_package("com.miui.home"));
    assert(ContextEngine::is_system_launcher_package("com.mi.globalminusscreen"));
    assert(ContextEngine::is_system_launcher_package("com.miui.personalassistant"));
    assert(ContextEngine::is_system_launcher_package("com.android.launcher3"));
    assert(ContextEngine::is_system_launcher_package("com.google.android.apps.nexuslauncher"));
    assert(!ContextEngine::is_system_launcher_package("com.whatsapp"));
    assert(!ContextEngine::is_system_launcher_package("com.miHoYo.GenshinImpact"));

    // 16. Anti-False-Positive 3D Gaming Guard (PARROTPRO field-test regression):
    //     GLThread/VideoThread/CPUThread are UI/media threads (NOT 3D game engines), and
    //     Instagram/media/launcher/empty-fg workloads with 55-60% GPU blur/decode spikes MUST NEVER
    //     falsely latch Gaming ("3D Auto") mode!
    assert(!ContextEngine::is_game_engine_thread_name("GLThread 123"));
    assert(!ContextEngine::is_game_engine_thread_name("VideoThread"));
    assert(!ContextEngine::is_game_engine_thread_name("CPUThread"));
    assert(ContextEngine::is_critical_render_thread_name("GLThread 123")); // Still boosted as UI render thread

    // 16a. Instagram Reels/blur at 58% GPU + 42% CPU for 10 ticks -> stays Efficiency, never Gaming
    ContextSignalInput ui_sig{};
    ui_sig.foreground_pid = 9001;
    ui_sig.foreground_package = "com.instagram.android";
    ui_sig.has_game_thread = false;
    ui_sig.now_ms = 70000;
    (void)engine.evaluate(ui_sig); // LaunchBurst
    ui_sig.gpu_busy_pct = 58.0;
    ui_sig.cpu_util_pct = 42.0;
    for (int i = 0; i < 10; ++i) {
        ui_sig.now_ms = 73000ULL + static_cast<uint64_t>(i) * 1000ULL;
        assert(engine.evaluate(ui_sig).mode != ContextMode::Gaming);
    }

    // 16b. Video/media playback (has_media_thread = true) even at 75% GPU -> stays Interactive, never Gaming
    ContextSignalInput vid_sig{};
    vid_sig.foreground_pid = 9002;
    vid_sig.foreground_package = "tw.nekomimi.nekogram";
    vid_sig.has_media_thread = true;
    vid_sig.gpu_busy_pct = 75.0;
    vid_sig.cpu_util_pct = 60.0;
    vid_sig.now_ms = 85000;
    (void)engine.evaluate(vid_sig); // LaunchBurst
    for (int i = 0; i < 8; ++i) {
        vid_sig.now_ms = 88000ULL + static_cast<uint64_t>(i) * 1000ULL;
        assert(engine.evaluate(vid_sig).mode == ContextMode::Interactive);
    }

    // 16c. System launcher or empty foreground at 80% GPU -> never Gaming
    ContextSignalInput lnch_sig{};
    lnch_sig.foreground_pid = 9003;
    lnch_sig.foreground_package = "com.miui.home";
    lnch_sig.gpu_busy_pct = 80.0;
    lnch_sig.cpu_util_pct = 60.0;
    for (int i = 0; i < 8; ++i) {
        lnch_sig.now_ms = 100000ULL + static_cast<uint64_t>(i) * 1000ULL;
        assert(engine.evaluate(lnch_sig).mode != ContextMode::Gaming);
    }
    lnch_sig.foreground_package = "";
    lnch_sig.foreground_pid = 0;
    for (int i = 0; i < 8; ++i) {
        lnch_sig.now_ms = 110000ULL + static_cast<uint64_t>(i) * 1000ULL;
        assert(engine.evaluate(lnch_sig).mode != ContextMode::Gaming);
    }
    // 16d. CoreFlow Companion (Liquid Glass SkiaVK blur) & non-game utilities MUST NEVER trigger Gaming
    assert(ContextEngine::is_non_game_utility_package("io.coreflow.companion"));
    assert(ContextEngine::is_non_game_utility_package("com.android.chrome"));
    assert(!ContextEngine::is_non_game_utility_package("com.miHoYo.GenshinImpact"));
    lnch_sig.foreground_package = "io.coreflow.companion";
    lnch_sig.foreground_pid = 9004;
    lnch_sig.gpu_busy_pct = 80.0;
    lnch_sig.cpu_util_pct = 30.0;
    for (int i = 0; i < 8; ++i) {
        lnch_sig.now_ms = 120000ULL + static_cast<uint64_t>(i) * 1000ULL;
        assert(engine.evaluate(lnch_sig).mode != ContextMode::Gaming);
    }

    // 17. Android 15 / HyperOS 4 empty top-app/cgroup.procs fallback:
    //     when apps live in per-UID leaf cgroups and top-app/cgroup.procs is empty,
    //     resolve_foreground_app() falls back to /proc (oom_score_adj == 0 + RenderThread).
    write_file(root / "a15_empty_top_app", "");
    const auto a15_fg = engine.resolve_foreground_app((root / "a15_empty_top_app").string(), 120000ULL);
    assert(a15_fg.pid == 18000 || a15_fg.pid == 44500);
    assert(!a15_fg.package_name.empty());
    assert(a15_fg.has_render_thread);

    // 18a. Android 15 cgroup v2 per-UID leaf hierarchy (<top-app>/uid_*/pid_*/cgroup.procs):
    //      resolves the leaf PID directly without needing a full /proc scan.
    {
        const fs::path a15_cg = root / "a15_cgroup" / "top-app";
        write_file(a15_cg / "cgroup.procs", "");
        write_file(a15_cg / "uid_10250" / "pid_44500" / "cgroup.procs", "44500\n");
        ContextEngine leaf_engine(proc.string());
        const auto leaf_fg = leaf_engine.resolve_foreground_app((a15_cg / "cgroup.procs").string(), 150000ULL);
        assert(leaf_fg.pid == 44500);
        assert(leaf_fg.package_name == "com.tencent.ig");
        assert(leaf_fg.engine_class == AppEngineClass::HeavyGame3D);
    }

    // 18b. O(1) sticky cache + 1000ms /proc fallback throttle with instant app-switch detection
    {
        const fs::path throttle_proc = root / "throttle_proc";
        write_file(throttle_proc / "51000/cmdline", std::string("com.example.reader\0", 19));
        write_file(throttle_proc / "51000/oom_score_adj", "0\n");
        write_file(throttle_proc / "51000/task/51000/comm", "example.reader\n");
        write_file(throttle_proc / "51000/task/51001/comm", "RenderThread\n");
        write_file(root / "throttle_empty_procs", "");

        ContextEngine thr_engine(throttle_proc.string());
        const auto t1 = thr_engine.resolve_foreground_app((root / "throttle_empty_procs").string(), 200000ULL);
        assert(t1.pid == 51000 && t1.package_name == "com.example.reader");

        // Add another adj=0 app; within < 1000ms sticky O(1) cache must keep 51000 with 0 /proc scan
        write_file(throttle_proc / "52000/cmdline", std::string("com.example.chat\0", 17));
        write_file(throttle_proc / "52000/oom_score_adj", "0\n");
        write_file(throttle_proc / "52000/task/52000/comm", "example.chat\n");
        write_file(throttle_proc / "52000/task/52001/comm", "RenderThread\n");
        const auto t2 = thr_engine.resolve_foreground_app((root / "throttle_empty_procs").string(), 200200ULL);
        assert(t2.pid == 51000 && t2.package_name == "com.example.reader");

        // As soon as 51000 moves to background (adj=700), instant switch detection finds 52000 at +400ms
        write_file(throttle_proc / "51000/oom_score_adj", "700\n");
        const auto t3 = thr_engine.resolve_foreground_app((root / "throttle_empty_procs").string(), 200400ULL);
        assert(t3.pid == 52000 && t3.package_name == "com.example.chat");

        // When no foreground app remains, empty fallback stays throttled until >= 1000ms elapses
        write_file(throttle_proc / "52000/oom_score_adj", "700\n");
        const auto t4 = thr_engine.resolve_foreground_app((root / "throttle_empty_procs").string(), 200600ULL);
        assert(t4.pid == 0);
        write_file(throttle_proc / "52000/oom_score_adj", "0\n");
        const auto t5 = thr_engine.resolve_foreground_app((root / "throttle_empty_procs").string(), 200800ULL);
        assert(t5.pid == 0); // throttled (< 1000ms since 200600)
        const auto t6 = thr_engine.resolve_foreground_app((root / "throttle_empty_procs").string(), 201700ULL);
        assert(t6.pid == 52000); // refreshed after >= 1000ms
    }

    // 18c. Expanded HyperOS / Android background service hygiene (App DNA pollution guard)
    assert(ContextEngine::is_background_system_service("com.google.android.gms.persistent"));
    assert(ContextEngine::is_background_system_service("android.process.acore"));
    assert(ContextEngine::is_background_system_service("com.google.android.syncadapters.contacts"));
    assert(ContextEngine::is_background_system_service("com.google.ar.core"));
    assert(ContextEngine::is_background_system_service("com.facebook.services"));
    assert(ContextEngine::is_background_system_service("com.facebook.appmanager"));
    assert(ContextEngine::is_background_system_service("com.facebook.system"));
    assert(ContextEngine::is_background_system_service("com.google.android.partnersetup"));
    assert(ContextEngine::is_background_system_service("com.google.android.tts"));
    assert(ContextEngine::is_background_system_service("com.google.android.cellbroadcastreceiver"));
    assert(ContextEngine::is_background_system_service("com.google.android.permissioncontroller"));
    assert(ContextEngine::is_background_system_service("com.miui.thirdappassistant"));
    assert(ContextEngine::is_background_system_service("com.mi.appfinder"));
    assert(ContextEngine::is_background_system_service("com.google.android.inputmethod.latin"));
    assert(ContextEngine::is_background_system_service("com.touchtype.swiftkey"));
    assert(ContextEngine::is_background_system_service("com.preff.kb.xm"));
    assert(ContextEngine::is_background_system_service("com.milink.runtime"));
    assert(ContextEngine::is_background_system_service("com.miui.screenshot"));
    assert(ContextEngine::is_background_system_service("com.google.android.packageinstaller"));
    assert(ContextEngine::is_background_system_service("com.android.quicksearchbox"));
    assert(ContextEngine::is_background_system_service("com.miui.securityadd.home"));
    assert(ContextEngine::is_background_system_service("com.xiaomi.mibrain.speech"));
    assert(ContextEngine::is_background_system_service("com.xiaomi.aiservice"));
    assert(ContextEngine::is_background_system_service("com.miui.voiceassist"));
    assert(!ContextEngine::is_background_system_service("com.google.android.gm"));

    // 19. Per-package LaunchBurst anti-flap cooldown (PARROTPRO v6.2.2 field fix):
    //     Rapid focus ping-pong A -> B -> A within < 6000ms must NOT re-fire LaunchBurst for A,
    //     preventing 7-in-8s CPU spikes and inflated launch counts.
    {
        ContextEngine flap_engine(proc.string());
        ContextSignalInput s{};
        s.foreground_pid = 7101;
        s.foreground_package = "tw.nekomimi.nekogram";
        s.now_ms = 500000ULL;
        const auto d1 = flap_engine.evaluate(s);
        assert(d1.mode == ContextMode::LaunchBurst && d1.newly_launched_app);

        // Bounce to another app 1.0s later -> fires once for B
        s.foreground_pid = 7102;
        s.foreground_package = "io.coreflow.companion";
        s.now_ms = 501000ULL;
        const auto d2 = flap_engine.evaluate(s);
        assert(d2.mode == ContextMode::LaunchBurst && d2.newly_launched_app);

        // Bounce back to A 2.0s after A's burst -> cooldown active, must NOT re-trigger LaunchBurst
        s.foreground_pid = 7101;
        s.foreground_package = "tw.nekomimi.nekogram";
        s.now_ms = 502000ULL;
        const auto d3 = flap_engine.evaluate(s);
        assert(!d3.newly_launched_app);

        // Wait until >= 6000ms after A's initial burst, switch B -> A -> LaunchBurst fires cleanly again
        s.foreground_pid = 7102;
        s.foreground_package = "io.coreflow.companion";
        s.now_ms = 507500ULL;
        const auto d4 = flap_engine.evaluate(s);
        assert(d4.mode == ContextMode::LaunchBurst && d4.newly_launched_app);

        s.foreground_pid = 7101;
        s.foreground_package = "tw.nekomimi.nekogram";
        s.now_ms = 508500ULL;
        const auto d5 = flap_engine.evaluate(s);
        assert(d5.mode == ContextMode::LaunchBurst && d5.newly_launched_app);

        // 19b. HyperOS search/AI overlays (quicksearchbox, aiservice) must NEVER trigger LaunchBurst
        //      and must rank below real visible apps even when owning a RenderThread!
        s.foreground_pid = 7103;
        s.foreground_package = "com.android.quicksearchbox";
        s.now_ms = 520000ULL;
        const auto d_qsb = flap_engine.evaluate(s);
        assert(d_qsb.mode != ContextMode::LaunchBurst && !d_qsb.newly_launched_app);

        s.foreground_pid = 7104;
        s.foreground_package = "com.xiaomi.aiservice";
        s.now_ms = 525000ULL;
        const auto d_ai = flap_engine.evaluate(s);
        assert(d_ai.mode != ContextMode::LaunchBurst && !d_ai.newly_launched_app);

        const fs::path overlay_proc = root / "overlay_rank_proc";
        write_file(overlay_proc / "61001/cmdline", std::string("com.android.quicksearchbox\0", 27));
        write_file(overlay_proc / "61001/oom_score_adj", "0\n");
        write_file(overlay_proc / "61001/task/61001/comm", "quicksearchbox\n");
        write_file(overlay_proc / "61001/task/61002/comm", "RenderThread\n");
        write_file(overlay_proc / "61003/cmdline", std::string("tw.nekomimi.nekogram\0", 21));
        write_file(overlay_proc / "61003/oom_score_adj", "0\n");
        write_file(overlay_proc / "61003/task/61003/comm", "nekogram\n");
        write_file(overlay_proc / "61003/task/61004/comm", "RenderThread\n");
        write_file(root / "overlay_top_app", "61001\n61003\n");
        ContextEngine overlay_engine(overlay_proc.string());
        const auto ov_fg = overlay_engine.resolve_foreground_app((root / "overlay_top_app").string(), 530000ULL);
        assert(ov_fg.pid == 61003 && ov_fg.package_name == "tw.nekomimi.nekogram");
    }

    fs::remove_all(root);
    std::cout << "v5 ContextEngine tests passed\n";
    return 0;
}
