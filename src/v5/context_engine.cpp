/**
 * @file context_engine.cpp
 * @brief CoreFlow v5 Pillar 2: 5-Mode Context Classifier, Foreground App & Critical Thread Resolver.
 * @license Apache-2.0
 */
#include "coreflow/v5/context_engine.hpp"

#include <algorithm>
#include <cctype>
#include <cerrno>
#include <charconv>
#include <chrono>
#include <fcntl.h>
#include <filesystem>
#include <fstream>
#include <sched.h>
#include <sstream>
#include <sys/stat.h>
#include <unistd.h>

namespace coreflow::v5 {
namespace fs = std::filesystem;

namespace {

std::string to_lower_copy(std::string_view s) {
    std::string out(s);
    std::transform(out.begin(), out.end(), out.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    return out;
}

std::string read_small_file(const fs::path& path, size_t limit = 512U) {
    const int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    if (fd < 0) return {};
    char buf[512];
    std::string out;
    while (out.size() < limit) {
        const ssize_t n = ::read(fd, buf, std::min(sizeof(buf), limit - out.size()));
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        out.append(buf, static_cast<size_t>(n));
    }
    (void)::close(fd);
    return out;
}

struct ParsedCmdline {
    std::string name;
    bool has_path_slash{false};
    bool has_service_suffix{false};
};

ParsedCmdline read_cmdline_parsed(const fs::path& proc_dir) {
    ParsedCmdline out{};
    std::string raw = read_small_file(proc_dir / "cmdline", 256U);
    if (raw.empty()) return out;
    const auto nul = raw.find('\0');
    if (nul != std::string::npos) raw.resize(nul);
    while (!raw.empty() && (raw.back() == '\n' || raw.back() == '\r' || raw.back() == ' ')) {
        raw.pop_back();
    }
    if (raw.find('/') != std::string::npos) {
        out.has_path_slash = true;
        const auto slash = raw.find_last_of('/');
        raw = raw.substr(slash + 1U);
    }
    const auto colon = raw.find(':');
    if (colon != std::string::npos && colon > 0U) {
        out.has_service_suffix = true;
        raw.resize(colon);
    }
    out.name = std::move(raw);
    return out;
}

bool parse_i32_signed(std::string_view text, int32_t& out) noexcept {
    while (!text.empty() && (text.front() == ' ' || text.front() == '\t')) text.remove_prefix(1);
    while (!text.empty() && (text.back() == '\n' || text.back() == '\r' || text.back() == ' ')) text.remove_suffix(1);
    if (text.empty() || text.size() > 12U) return false;
    const auto r = std::from_chars(text.data(), text.data() + text.size(), out);
    return r.ec == std::errc{} && r.ptr == text.data() + text.size();
}

bool parse_i32(std::string_view text, int32_t& out) noexcept {
    return parse_i32_signed(text, out) && out > 0;
}

std::optional<int32_t> read_oom_score_adj(const fs::path& proc_dir) noexcept {
    const std::string raw = read_small_file(proc_dir / "oom_score_adj", 32U);
    if (raw.empty()) return std::nullopt;
    int32_t adj = 0;
    if (!parse_i32_signed(raw, adj)) return std::nullopt;
    return adj;
}

bool is_android_user_app_package(std::string_view pkg, bool has_path_slash) noexcept {
    // Real Android app processes have package names without path separators (e.g. com.example.app).
    if (has_path_slash || pkg.size() < 3U || pkg == "coreflowd" || pkg == "surfaceflinger" ||
        pkg == "system_server" || pkg == "com.android.systemui") {
        return false;
    }
    return pkg.find('.') != std::string_view::npos;
}

bool has_app_uid_or_test_proc(const fs::path& proc_dir) noexcept {
    struct stat st{};
    if (::stat(proc_dir.c_str(), &st) != 0) return false;
    // On Android, user apps have uid >= 10000. On Linux host unit tests, allow any regular test fixture.
#ifdef __ANDROID__
    return st.st_uid >= 10000U;
#else
    return true;
#endif
}

bool is_cfs_thread(int32_t tid, const std::string& procfs_root) noexcept {
    if (procfs_root != "/proc") return true;
    const int policy = ::sched_getscheduler(static_cast<pid_t>(tid));
    if (policy < 0) return true; // Let sched_setattr decide if inaccessible
    const int base_policy = policy & ~SCHED_RESET_ON_FORK;
    // Never clamp down RT (SCHED_FIFO / SCHED_RR) or SCHED_DEADLINE threads.
    return base_policy == SCHED_OTHER || base_policy == SCHED_BATCH || base_policy == SCHED_IDLE;
}

uint64_t steady_now_ms() noexcept {
    return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count());
}

} // namespace

ContextEngine::ContextEngine(std::string procfs_root) noexcept
    : procfs_root_(std::move(procfs_root)) {}

void ContextEngine::set_profile(PerformanceProfile profile) noexcept {
    profile_ = profile;
}

void ContextEngine::set_app_rules(
    const std::vector<std::string>& gaming_apps,
    const std::vector<std::string>& excluded_apps,
    const std::vector<std::string>& smoothness_apps,
    const std::vector<std::string>& battery_apps) {
    gaming_apps_.clear();
    excluded_apps_.clear();
    smoothness_apps_.clear();
    battery_apps_.clear();
    for (const auto& pkg : gaming_apps) {
        if (!pkg.empty()) gaming_apps_.insert(to_lower_copy(pkg));
    }
    for (const auto& pkg : excluded_apps) {
        if (!pkg.empty()) excluded_apps_.insert(to_lower_copy(pkg));
    }
    for (const auto& pkg : smoothness_apps) {
        if (!pkg.empty()) smoothness_apps_.insert(to_lower_copy(pkg));
    }
    for (const auto& pkg : battery_apps) {
        if (!pkg.empty()) battery_apps_.insert(to_lower_copy(pkg));
    }
}

bool ContextEngine::is_app_excluded(std::string_view pkg) const noexcept {
    if (pkg.empty() || excluded_apps_.empty()) return false;
    return excluded_apps_.contains(to_lower_copy(pkg));
}

void ContextEngine::notify_touch(uint64_t now_ms) noexcept {
    if (now_ms >= last_touch_ms_) last_touch_ms_ = now_ms;
}

PerformanceProfile ContextEngine::parse_profile(std::string_view text) noexcept {
    const std::string lower = to_lower_copy(text);
    if (lower == "low_battery_eco") return PerformanceProfile::Battery;
    return PerformanceProfile::Balanced;
}

const char* ContextEngine::profile_name(PerformanceProfile profile) noexcept {
    switch (profile) {
        case PerformanceProfile::Battery: return "low_battery_eco";
        default: return "autonomous";
    }
}

const char* ContextEngine::mode_name(ContextMode mode) noexcept {
    switch (mode) {
        case ContextMode::LaunchBurst: return "LAUNCH_BURST";
        case ContextMode::Interactive: return "INTERACTIVE";
        case ContextMode::Gaming: return "GAMING";
        case ContextMode::ScreenOff: return "SCREEN_OFF";
        case ContextMode::Excluded: return "EXCLUDED";
        default: return "EFFICIENCY";
    }
}

bool ContextEngine::is_game_engine_thread_name(std::string_view comm) noexcept {
    if (comm.empty()) return false;
    // Strictly genuine 3D game/emulator engine threads. Do NOT include generic Android
    // UI/media threads like GLThread, VideoThread, or CPUThread (used by Instagram,
    // Telegram, Maps, Camera, WebView, and video players) to prevent false Gaming triggers.
    return comm == "UnityMain" ||
           comm.rfind("UnityGfxDevice", 0) == 0 ||
           comm == "GameThread" ||
           comm == "RHIThread" ||
           comm == "VulkanThread" ||
           comm == "VkThread" ||
           comm == "RenderThread 0" ||
           comm == "Godot" ||
           comm == "RenderServer" ||
           comm == "EmuThread" ||
           comm == "SDLThread";
}

bool ContextEngine::is_helper_pipeline_thread_name(std::string_view comm) noexcept {
    if (comm.empty()) return false;
    return comm.rfind("hwuiTask", 0) == 0 ||
           comm == "CrRendererMain" ||
           comm == "Compositor" ||
           comm == "VizCompositorTh" ||
           comm == "SkiaOutput" ||
           comm == "skia_vk" ||
           comm == "angle_worker" ||
           comm == "GPU completion" ||
           comm == "mali-cmar-backe" ||
           comm == "kgsl_worker" ||
           comm == "adreno-worker";
}

bool ContextEngine::is_critical_render_thread_name(std::string_view comm) noexcept {
    if (comm.empty()) return false;
    if (is_game_engine_thread_name(comm)) return true;
    // Android UI / HWUI / Compositor / Chromium WebView / GLSurfaceView / Vulkan & GPU worker threads
    return comm == "RenderThread" ||
           comm == "surfaceflinger" ||
           comm == "RenderEngine" ||
           comm == "Binder:sf" ||
           comm.rfind("RenderThread", 0) == 0 ||
           comm.rfind("vkQueue", 0) == 0 ||
           comm.rfind("GLThread", 0) == 0 ||
           is_helper_pipeline_thread_name(comm);
}

bool ContextEngine::is_media_pipeline_thread_name(std::string_view comm) noexcept {
    if (comm.empty()) return false;
    return comm == "MediaCodec_loop" ||
           comm == "CodecLooper" ||
           comm == "NuPlayerDriver" ||
           comm == "AudioTrack" ||
           comm == "OMXCallbackDisp" ||
           comm.rfind("ExoPlayer:Playb", 0) == 0 ||
           comm.rfind("ExoPlayer:Load", 0) == 0 ||
           comm.rfind("c2.qti.", 0) == 0 ||
           comm.rfind("c2.mtk.", 0) == 0 ||
           comm.rfind("c2.android.", 0) == 0;
}

bool ContextEngine::is_camera_package(std::string_view pkg) noexcept {
    if (pkg.empty()) return false;
    const std::string lower = to_lower_copy(pkg);
    return lower == "com.android.camera" ||
           lower == "com.miui.camera" ||
           lower == "com.google.android.googlecamera" ||
           lower == "org.codeaurora.snapcam" ||
           lower == "com.sec.android.app.camera" ||
           lower == "com.oplus.camera" ||
           lower == "com.oneplus.camera" ||
           lower == "net.sourceforge.opencamera" ||
           lower.find(".camera") != std::string::npos ||
           lower.find("gcam") != std::string::npos;
}

bool ContextEngine::is_system_launcher_package(std::string_view pkg) noexcept {
    if (pkg.empty()) return false;
    const std::string lower = to_lower_copy(pkg);
    auto starts_with = [&](std::string_view prefix) {
        return lower.size() >= prefix.size() && lower.compare(0, prefix.size(), prefix) == 0;
    };
    return lower == "com.miui.home" ||
           lower == "com.mi.android.globallauncher" ||
           lower == "com.mi.globalminusscreen" ||
           lower == "com.miui.personalassistant" ||
           starts_with("com.android.launcher") ||
           lower == "com.google.android.apps.nexuslauncher" ||
           lower == "com.sec.android.app.launcher" ||
           lower == "com.oppo.launcher" ||
           lower == "com.oneplus.launcher" ||
           lower == "com.coloros.launcher" ||
           lower == "com.bbk.launcher2" ||
           lower == "com.huawei.android.launcher" ||
           lower == "com.transsion.hilauncher";
}

bool ContextEngine::is_non_game_utility_package(std::string_view pkg) noexcept {
    if (pkg.empty()) return false;
    const std::string lower = to_lower_copy(pkg);
    auto starts_with = [&](std::string_view prefix) {
        return lower.size() >= prefix.size() && lower.compare(0, prefix.size(), prefix) == 0;
    };
    return starts_with("io.coreflow.") ||
           starts_with("dev.mystivara.") ||
           starts_with("com.android.settings") ||
           starts_with("com.android.systemui") ||
           starts_with("com.android.vending") ||
           starts_with("com.android.chrome") ||
           starts_with("com.chrome.") ||
           starts_with("org.mozilla.firefox") ||
           starts_with("com.brave.browser") ||
           starts_with("com.microsoft.emmx") ||
           starts_with("com.opera.") ||
           starts_with("com.kiwibrowser.") ||
           starts_with("org.telegram.") ||
           lower == "com.whatsapp" ||
           lower == "com.whatsapp.w4b" ||
           lower == "com.instagram.android" ||
           starts_with("com.facebook.") ||
           lower == "com.twitter.android" ||
           lower == "com.discord" ||
           lower == "jp.naver.line.android" ||
           lower == "com.zhiliaoapp.musically" ||
           starts_with("com.ss.android.ugc.") ||
           lower == "com.google.android.youtube" ||
           starts_with("com.miui.") ||
           starts_with("com.mi.") ||
           lower == "com.termux" ||
           lower == "com.franco.kernel" ||
           starts_with("me.weishu.kernelsu") ||
           lower == "com.topjohnwu.magisk" ||
           starts_with("me.bmax.apatch") ||
           starts_with("moe.shizuku.") ||
           lower == "com.openai.chatgpt" ||
           lower == "ru.zdevs.zarchiver" ||
           lower == "flar2.devcheck" ||
           lower == "com.rhmsoft.code";
}

bool ContextEngine::is_background_system_service(std::string_view pkg) noexcept {
    if (pkg.empty()) return true;
    const std::string lower = to_lower_copy(pkg);
    auto starts_with = [&](std::string_view prefix) {
        return lower.size() >= prefix.size() && lower.compare(0, prefix.size(), prefix) == 0;
    };
    auto ends_with = [&](std::string_view suffix) {
        return lower.size() >= suffix.size() &&
               lower.compare(lower.size() - suffix.size(), suffix.size(), suffix) == 0;
    };
    if (ends_with(".service") || ends_with(".provider") || ends_with(".overlay") ||
        ends_with(".providers") || ends_with(".daemon") || ends_with(".verifier") ||
        ends_with(".agent") || ends_with(".stub") || ends_with(".plugin") ||
        ends_with(".photopicker") || ends_with(".packageinstaller") ||
        ends_with(".permissioncontroller") || ends_with(".documentsui") ||
        ends_with(".wallpaper") || ends_with(".incallui") ||
        ends_with(".contentextension") || ends_with(".personalassistant") ||
        ends_with(".voiceassist") || ends_with(".honeyboard") || ends_with(".ime")) {
        return true;
    }
    if (starts_with("com.android.providers.") ||
        starts_with("android.process.") ||
        starts_with("com.google.android.gms.") ||
        starts_with("com.google.android.syncadapters.") ||
        starts_with("com.qualcomm.") ||
        starts_with("com.qti.") ||
        starts_with("com.mediatek.") ||
        starts_with("com.preff.kb.") ||
        lower.find("inputmethod") != std::string::npos ||
        lower.find("keyboard") != std::string::npos) {
        return true;
    }
    return lower == "com.xiaomi.xmsf" ||
           lower == "com.xiaomi.type" ||
           lower == "com.miui.securitymanager" ||
           lower == "com.xiaomi.joyose" ||
           lower == "com.xiaomi.metoknlp" ||
           lower == "com.xiaomi.mi_connect_service" ||
           lower == "com.xiaomi.finddevice" ||
           lower == "com.xiaomi.location.fused" ||
           lower == "com.xiaomi.account" ||
           lower == "com.xiaomi.barrage" ||
           lower == "com.xiaomi.simactivate.service" ||
           lower == "com.xiaomi.aiasst.service" ||
           lower == "com.xiaomi.discover" ||
           lower == "com.miui.daemon" ||
           lower == "com.miui.analytics" ||
           lower == "com.miui.powerkeeper" ||
           lower == "com.miui.wmsvc" ||
           lower == "com.miui.securitycore" ||
           lower == "com.miui.guardprovider" ||
           lower == "com.miui.hybrid" ||
           lower == "com.miui.cloudservice" ||
           lower == "com.miui.micloudsync" ||
           lower == "com.miui.notification" ||
           lower == "com.miui.msa.global" ||
           lower == "com.miui.systemadsolution" ||
           lower == "com.miui.miwallpaper" ||
           lower == "com.miui.aod" ||
           lower == "com.miui.mishare.connectivity" ||
           lower == "com.miui.thirdappassistant" ||
           lower == "com.miui.android.fashiongallery" ||
           lower == "com.miui.screenshot" ||
           lower == "com.miui.screenrecorder" ||
           lower == "com.miui.global.packageinstaller" ||
           lower == "com.mi.appfinder" ||
           lower == "com.milink.runtime" ||
           lower == "com.xiaomi.glgm" ||
           lower == "com.xiaomi.mirror" ||
           lower == "com.android.externalstorage" ||
           lower == "com.android.se" ||
           lower == "com.android.keychain" ||
           lower == "com.android.shell" ||
           lower == "com.android.smspush" ||
           lower == "com.android.ims" ||
           lower == "com.android.ons" ||
           lower == "com.android.stk" ||
           lower == "com.android.rkpdapp" ||
           lower == "com.android.server.telecom" ||
           lower == "com.android.cellbroadcastreceiver" ||
           lower == "com.android.dynsystem" ||
           lower == "com.android.localtransport" ||
           lower == "com.android.systemui" ||
           lower == "com.android.bluetooth" ||
           lower == "com.android.nfc" ||
           lower == "com.android.phone" ||
           lower == "com.android.permissioncontroller" ||
           lower == "com.android.networkstack" ||
           lower == "com.android.quicksearchbox" ||
           lower == "com.miui.securityadd" ||
           lower == "com.miui.securityadd.home" ||
           lower == "com.xiaomi.mibrain.speech" ||
           lower == "com.xiaomi.aiservice" ||
           lower == "com.miui.voiceassist" ||
           lower == "com.miui.cit" ||
           lower == "com.xiaomi.otrpbroker" ||
           lower == "com.xiaomi.bluetooth" ||
           lower == "com.google.android.gms" ||
           lower == "com.google.android.gsf" ||
           lower == "com.google.android.ext.services" ||
           lower == "com.google.android.verifier" ||
           lower == "com.google.android.adservices.api" ||
           lower == "com.google.android.as" ||
           lower == "com.google.android.as.oss" ||
           lower == "com.google.android.modulemetadata" ||
           lower == "com.google.ar.core" ||
           lower == "com.google.android.partnersetup" ||
           lower == "com.google.android.tts" ||
           lower == "com.google.android.cellbroadcastreceiver" ||
           lower == "com.google.android.permissioncontroller" ||
           lower == "com.google.android.packageinstaller" ||
           lower == "com.google.android.apps.wellbeing" ||
           lower == "com.touchtype.swiftkey" ||
           lower == "com.baidu.input" ||
           lower == "com.emoji.keyboard" ||
           lower == "com.facebook.services" ||
           lower == "com.facebook.appmanager" ||
           lower == "com.facebook.system";
}

std::string ContextEngine::discover_active_ime_package(std::string_view settings_secure_xml_path) noexcept {
    if (settings_secure_xml_path.empty()) return {};
    std::ifstream in{std::string(settings_secure_xml_path), std::ios::binary};
    if (!in.is_open()) return {};

    // Read bounded payload (<= 256 KB) to handle both legacy plain XML (Android <= 11)
    // and Android Binary XML (ABX\0, Android 12-17 / HyperOS / OneUI / Pixel).
    constexpr size_t kMaxBytes = 262144U;
    std::string data;
    data.resize(kMaxBytes);
    in.read(data.data(), static_cast<std::streamsize>(kMaxBytes));
    const std::streamsize got = in.gcount();
    if (got <= 0) return {};
    data.resize(static_cast<size_t>(got));

    auto is_pkg_char = [](unsigned char c) noexcept -> bool {
        return std::isalnum(c) != 0 || c == '.' || c == '_';
    };
    auto is_class_char = [](unsigned char c) noexcept -> bool {
        return std::isalnum(c) != 0 || c == '.' || c == '_' || c == '$';
    };
    auto validate_pkg = [&](std::string_view pkg) noexcept -> bool {
        if (pkg.size() < 3U || pkg.size() > 128U) return false;
        if (std::isalpha(static_cast<unsigned char>(pkg.front())) == 0) return false;
        const size_t dot = pkg.find('.');
        if (dot == std::string_view::npos || dot == 0U || dot + 1U >= pkg.size()) return false;
        for (const unsigned char c : pkg) {
            if (!is_pkg_char(c)) return false;
        }
        return true;
    };

    const bool is_abx = data.size() >= 4U &&
                        data[0] == 'A' && data[1] == 'B' && data[2] == 'X' && data[3] == '\0';
    constexpr std::string_view kKey = "default_input_method";
    size_t search_pos = 0U;

    if (is_abx) {
        while ((search_pos = data.find(kKey, search_pos)) != std::string::npos) {
            const size_t window_start = search_pos + kKey.size();
            const size_t window_end = std::min(data.size(), window_start + 256U);
            // Android Binary XML (ABX) stores UTF-8 strings with a 2-byte big-endian uint16 length prefix.
            // Decoding the exact length prefix guarantees ASCII length bytes (e.g. 0x41 'A') never bleed into pkg.
            for (size_t i = window_start; i + 2U < window_end; ++i) {
                const uint16_t str_len = static_cast<uint16_t>(
                    (static_cast<uint16_t>(static_cast<unsigned char>(data[i])) << 8U) |
                    static_cast<uint16_t>(static_cast<unsigned char>(data[i + 1U])));
                if (str_len < 6U || str_len > 192U || i + 2U + str_len > data.size()) continue;
                const std::string_view sv(data.data() + i + 2U, str_len);
                const size_t slash = sv.find('/');
                if (slash == std::string_view::npos || slash == 0U || slash + 2U > sv.size()) continue;
                if (sv.find('/', slash + 1U) != std::string_view::npos) continue;
                const std::string_view pkg = sv.substr(0U, slash);
                const std::string_view cls = sv.substr(slash + 1U);
                if (!validate_pkg(pkg)) continue;
                bool cls_ok = cls.size() >= 2U;
                for (const unsigned char c : cls) {
                    if (!is_class_char(c)) {
                        cls_ok = false;
                        break;
                    }
                }
                if (cls_ok) {
                    return to_lower_copy(pkg);
                }
            }
            search_pos = window_start;
        }
        return {};
    }

    // Legacy plain-text XML path (Android <= 11 and host tests)
    constexpr std::string_view kXmlKey = "name=\"default_input_method\"";
    while ((search_pos = data.find(kXmlKey, search_pos)) != std::string::npos) {
        const size_t line_end = data.find('\n', search_pos);
        const size_t bound = (line_end == std::string::npos) ? data.size() : line_end;
        const size_t val_pos = data.find("value=\"", search_pos);
        if (val_pos != std::string::npos && val_pos < bound) {
            const size_t start = val_pos + 7U;
            const size_t end = data.find('"', start);
            if (end != std::string::npos && end <= bound && end > start) {
                const std::string_view val(data.data() + start, end - start);
                const size_t slash = val.find('/');
                const std::string_view pkg = (slash == std::string_view::npos) ? val : val.substr(0U, slash);
                if (validate_pkg(pkg)) {
                    return to_lower_copy(pkg);
                }
            }
        }
        search_pos += kXmlKey.size();
    }
    return {};
}

void ContextEngine::set_active_ime_package(std::string pkg) noexcept {
    active_ime_pkg_ = to_lower_copy(pkg);
}

ContextDecision ContextEngine::evaluate(const ContextSignalInput& input) noexcept {
    ContextDecision out{};
    out.foreground_pid = input.foreground_pid;
    out.foreground_package = input.foreground_package;

    const std::string pkg_lower = to_lower_copy(input.foreground_package);
    out.app_excluded = !pkg_lower.empty() && excluded_apps_.contains(pkg_lower);
    // v6.1.2 Pure Zero-Profile Autonomous: ignore legacy manual app buckets at runtime.
    // Only excluded_apps (Stock OEM bypass) overrides autonomous context classification.
    out.app_forced_gaming = false;
    const bool is_cam = !out.app_excluded &&
        (input.is_camera_app || is_camera_package(input.foreground_package));
    out.camera_boost_active = is_cam && !input.screen_off;
    out.media_pipeline_active = !out.app_excluded && !input.screen_off && input.has_media_thread;

    // Low-Battery Auto-Eco (<= 20% discharging) applies smooth ~15% efficiency scaling automatically.
    const PerformanceProfile eff_profile = input.low_battery_eco
        ? PerformanceProfile::Battery
        : PerformanceProfile::Balanced;
    out.effective_profile = eff_profile;

    // Detect foreground app switch -> trigger LaunchBurst (except for excluded apps or screen-off)
    // with per-package anti-flap cooldown so MIUI/Android search/overlay focus ping-pong
    // never fires consecutive LaunchBursts in a few seconds.
    const bool fg_changed =
        !input.foreground_package.empty() &&
        (input.foreground_package != last_fg_package_ ||
         (input.foreground_pid > 0 && input.foreground_pid != last_fg_pid_));
    if (fg_changed) {
        last_fg_pid_ = input.foreground_pid;
        last_fg_package_ = input.foreground_package;
        gaming_latched_ = false;
        gpu_high_streak_ = 0;
        gpu_low_streak_ = 0;
        last_gaming_eval_ms_ = 0;
        const bool is_bg_overlay = is_background_system_service(pkg_lower);
        if (!input.screen_off && !out.app_excluded && !is_bg_overlay) {
            constexpr uint64_t kNormalBurstCooldownMs = 6000ULL;
            constexpr uint64_t kCameraBurstCooldownMs = 2000ULL;
            const uint64_t cooldown_ms = is_cam ? kCameraBurstCooldownMs : kNormalBurstCooldownMs;
            auto it = last_burst_ms_by_pkg_.find(pkg_lower);
            const bool cooled_down = (it == last_burst_ms_by_pkg_.end()) ||
                                     (input.now_ms < it->second) ||
                                     ((input.now_ms - it->second) >= cooldown_ms);
            if (cooled_down) {
                if (last_burst_ms_by_pkg_.size() >= 64U && it == last_burst_ms_by_pkg_.end()) {
                    last_burst_ms_by_pkg_.clear();
                }
                last_burst_ms_by_pkg_[pkg_lower] = input.now_ms;
                const uint64_t burst_ms = is_cam ? 2400ULL :
                    input.low_battery_eco ? 1200ULL :
                    input.has_game_thread ? 2000ULL : 1600ULL;
                launch_burst_until_ms_ = input.now_ms + burst_ms;
                out.newly_launched_app = true;
            }
        }
    }

    if (input.screen_off) {
        gaming_latched_ = false;
        gpu_high_streak_ = 0;
        gpu_low_streak_ = 0;
        last_gaming_eval_ms_ = 0;
        out.mode = ContextMode::ScreenOff;
        return out;
    }

    if (out.app_excluded) {
        gaming_latched_ = false;
        out.mode = ContextMode::Excluded;
        return out;
    }

    // Autonomous Hysteretic 3D Gaming Detection (rate-limited to >= 800 ms per sample):
    //  - Never latch Gaming on empty foreground (transitions/recents), system launchers,
    //    camera apps, or pure video/media playback without a verified 3D game engine.
    //  - Verified 3D engine thread/library (UnityMain/GameThread/VulkanThread/EmuThread/libUE4):
    //    fast 2-tick latch (GPU >= 38% or CPU >= 45%), smooth 4-tick exit (GPU < 20% && CPU < 25%).
    //  - Generic heavy GPU workload (non-3D-engine app): strict 5-tick (~4s) sustained latch
    //    (GPU >= 65% or GPU >= 55% + CPU >= 55%), 4-tick exit (GPU < 28%) so UI blur,
    //    Reels/TikTok video decode, and app transitions never falsely trigger Gaming mode.
    const bool fast_3d = input.has_game_thread;
    const bool is_skia_ui = (input.graphics_api == ForegroundGraphicsApi::SkiaVk);
    const bool gaming_ineligible =
        input.foreground_package.empty() ||
        is_cam ||
        is_system_launcher_package(input.foreground_package) ||
        (!fast_3d && is_non_game_utility_package(input.foreground_package)) ||
        (!fast_3d && is_skia_ui) ||
        (!fast_3d && input.has_media_thread);

    if (gaming_ineligible) {
        gaming_latched_ = false;
        gpu_high_streak_ = 0;
        gpu_low_streak_ = 0;
    } else if (input.cortex_gaming_override_active) {
        // Brain 0 (Central Cortex) + Brain 1 (7-Neuron Bayesian ContextGanglion) hold authoritative
        // gaming consensus on the main daemon tick so ContextMode never contradicts SynapticCortex.
        gaming_latched_ = input.cortex_gaming_decision;
        gpu_high_streak_ = gaming_latched_ ? 5U : 0U;
        gpu_low_streak_ = gaming_latched_ ? 0U : 4U;
        last_gaming_eval_ms_ = input.now_ms;
    } else {
        const bool streak_tick_ready =
            (last_gaming_eval_ms_ == 0U) ||
            (input.now_ms >= last_gaming_eval_ms_ + 800ULL) ||
            (input.now_ms < last_gaming_eval_ms_);
        if (streak_tick_ready) {
            const uint32_t enter_ticks = fast_3d ? 2U : 5U;
            const uint32_t exit_ticks = 4U;
            if (input.gpu_busy_pct.has_value()) {
                last_gaming_eval_ms_ = input.now_ms;
                const double gpu = *input.gpu_busy_pct;
                // When live CPU telemetry is available for a non-3D-engine app, require coherent
                // CPU >= 24% alongside GPU >= 65% so pure UI blur/shader spikes cannot false-latch.
                const bool cpu_coherent = !input.cpu_util_valid || input.cpu_util_pct >= 24.0;
                const bool high_load = fast_3d
                    ? (gpu >= 38.0 || input.cpu_util_pct >= 45.0)
                    : ((gpu >= 65.0 && cpu_coherent) || (gpu >= 55.0 && input.cpu_util_pct >= 55.0));
                const bool low_load = fast_3d
                    ? (gpu < 20.0 && input.cpu_util_pct < 25.0)
                    : (gpu < 28.0);
                if (high_load) {
                    ++gpu_high_streak_;
                    gpu_low_streak_ = 0;
                    if (gpu_high_streak_ >= enter_ticks) gaming_latched_ = true;
                } else if (low_load) {
                    ++gpu_low_streak_;
                    gpu_high_streak_ = 0;
                    if (gpu_low_streak_ >= exit_ticks) gaming_latched_ = false;
                } else {
                    // Mid-band load breaks an incomplete entry streak so intermittent UI spikes
                    // cannot accumulate into a false Gaming latch.
                    gpu_high_streak_ = 0;
                }
            } else if (fast_3d) {
                last_gaming_eval_ms_ = input.now_ms;
                if (input.cpu_util_pct >= 45.0) {
                    ++gpu_high_streak_;
                    gpu_low_streak_ = 0;
                    if (gpu_high_streak_ >= enter_ticks) gaming_latched_ = true;
                } else if (input.cpu_util_pct < 25.0) {
                    ++gpu_low_streak_;
                    gpu_high_streak_ = 0;
                    if (gpu_low_streak_ >= exit_ticks) gaming_latched_ = false;
                }
            }
        }
    }

    // Refresh-rate-adaptive OverScroller kinetic fling hold (shortened to 500 ms during Low-Battery Eco).
    const uint64_t touch_hold_ms =
        input.low_battery_eco ? 500ULL :
        input.refresh_hz >= 115U ? 950ULL :
        input.refresh_hz >= 85U ? 850ULL : 750ULL;

    if (launch_burst_until_ms_ > input.now_ms) {
        out.launch_burst_remaining_ms = launch_burst_until_ms_ - input.now_ms;
    }
    if (last_touch_ms_ > 0U && input.now_ms >= last_touch_ms_ &&
        input.now_ms - last_touch_ms_ < touch_hold_ms) {
        out.touch_hold_remaining_ms = touch_hold_ms - (input.now_ms - last_touch_ms_);
    }

    if (out.launch_burst_remaining_ms > 0U) {
        out.mode = ContextMode::LaunchBurst;
    } else if (gaming_latched_) {
        out.mode = ContextMode::Gaming;
    } else if (out.touch_hold_remaining_ms > 0U || input.cpu_util_pct >= 55.0 ||
               out.camera_boost_active || out.media_pipeline_active) {
        out.mode = ContextMode::Interactive;
    } else {
        out.mode = ContextMode::Efficiency;
    }
    return out;
}

ForegroundAppInfo ContextEngine::resolve_foreground_app(
    const std::string& top_app_procs_path,
    uint64_t now_ms_override) const noexcept {
    ForegroundAppInfo result{};

    const std::string content = top_app_procs_path.empty()
        ? std::string{}
        : read_small_file(top_app_procs_path, 16384U);

    auto process_has_render_thread = [&](int32_t pid) -> bool {
        if (pid == cached_fg_pid_ && !cached_fg_tids_.empty()) {
            // Fast path: already verified this PID owns a render thread (> 1 critical TID)
            if (cached_fg_tids_.size() > 1U) return true;
        }
        const fs::path task_dir = fs::path(procfs_root_) / std::to_string(pid) / "task";
        std::error_code tec;
        size_t scanned = 0U;
        for (fs::directory_iterator tit(task_dir, fs::directory_options::skip_permission_denied, tec), tend;
             !tec && tit != tend && scanned++ < 192U; tit.increment(tec)) {
            std::string comm = read_small_file(tit->path() / "comm", 64U);
            while (!comm.empty() && (comm.back() == '\n' || comm.back() == '\r')) comm.pop_back();
            if (is_critical_render_thread_name(comm)) return true;
        }
        return false;
    };

    const int32_t self_pid = static_cast<int32_t>(::getpid());
    int32_t best_pid = 0;
    std::string best_pkg;
    int best_rank = -1;

    auto consider_pid = [&](int32_t pid, bool require_adj_zero_and_rt) {
        if (pid <= 0 || pid == self_pid) return;
        const fs::path pdir = fs::path(procfs_root_) / std::to_string(pid);
        if (!has_app_uid_or_test_proc(pdir)) return;

        // Fast pre-filter for /proc fallback: check oom_score_adj == 0 before reading cmdline/task.
        const auto adj = read_oom_score_adj(pdir);
        if (require_adj_zero_and_rt && (!adj.has_value() || *adj != 0)) return;

        const auto cmd = read_cmdline_parsed(pdir);
        if (cmd.name.empty() || !is_android_user_app_package(cmd.name, cmd.has_path_slash)) return;

        const std::string pkg_lower = to_lower_copy(cmd.name);
        const bool user_configured =
            gaming_apps_.contains(pkg_lower) || smoothness_apps_.contains(pkg_lower) ||
            battery_apps_.contains(pkg_lower) || excluded_apps_.contains(pkg_lower);
        const bool is_active_ime = !active_ime_pkg_.empty() && pkg_lower == active_ime_pkg_;
        const bool is_bg_service =
            !user_configured && (cmd.has_service_suffix || is_active_ime || is_background_system_service(pkg_lower));
        if (is_active_ime && !user_configured) return;
        if (require_adj_zero_and_rt && is_bg_service) return;

        // Android ActivityManager invariant:
        //   adj == 0    -> FOREGROUND_APP_ADJ (visible foreground app OR bound BIND_ABOVE_CLIENT service)
        //   1..100      -> VISIBLE_APP_ADJ (split-screen / PiP / overlay)
        //   >= 200      -> PERCEPTIBLE_APP_ADJ (IME keyboard, background service)
        //   < 0         -> PERSISTENT_PROC_ADJ (system_server, zygote, vendor daemons)
        // Real visible UI apps own a RenderThread/GLThread/UnityMain/GameThread, whereas bound
        // services (e.g. com.xiaomi.xmsf, com.milink.service, com.android.externalstorage) do not.
        int rank = 0;
        if (adj.has_value()) {
            if (*adj < 0 || *adj >= 200) return;
            if (*adj == 0) {
                const bool has_rt = !cmd.has_service_suffix && process_has_render_thread(pid);
                if (require_adj_zero_and_rt && !has_rt) return;
                if (is_bg_service && !has_rt) return;
                rank = is_bg_service ? 2 : (has_rt ? 6 : (cmd.has_service_suffix ? 3 : 4));
            } else {
                if (is_bg_service) return;
                rank = cmd.has_service_suffix ? 1 : 2;
            }
        } else {
            const bool has_rt = !cmd.has_service_suffix && process_has_render_thread(pid);
            if (require_adj_zero_and_rt && !has_rt) return;
            if (is_bg_service && !has_rt) return;
            rank = is_bg_service ? 2 : (has_rt ? 6 : (cmd.has_service_suffix ? 3 : 4));
        }

        // Tie-breaker: keep currently tracked foreground PID sticky so sibling processes
        // in top-app do not flap LaunchBurst.
        const bool stick_with_current = (best_pid == cached_fg_pid_ && cached_fg_pid_ > 0);
        if (rank > best_rank || (rank == best_rank && (!stick_with_current || pid == cached_fg_pid_))) {
            best_rank = rank;
            best_pid = pid;
            best_pkg = cmd.name;
        }
    };

    if (!content.empty()) {
        std::istringstream ss(content);
        std::string line;
        while (std::getline(ss, line)) {
            int32_t pid = 0;
            if (parse_i32(line, pid)) {
                consider_pid(pid, false);
            }
        }
    }

    // Android 15 / cgroup v2 per-UID leaf hierarchy scan (<top_app_dir>/uid_*/[pid_*/]cgroup.procs):
    // Bounded to <= 32 UID directories and <= 64 PID leaf directories so it stays microseconds fast
    // and avoids scanning hundreds of /proc entries when apps live in per-UID leaf cgroups.
    if (best_pid <= 0 && !top_app_procs_path.empty()) {
        const fs::path top_app_dir = fs::path(top_app_procs_path).parent_path();
        std::error_code uec;
        size_t scanned_uids = 0U;
        size_t scanned_leaves = 0U;
        for (fs::directory_iterator uit(top_app_dir, fs::directory_options::skip_permission_denied, uec), uend;
             !uec && uit != uend && scanned_uids < 32U && scanned_leaves < 64U; uit.increment(uec)) {
            const std::string uname = uit->path().filename().string();
            if (uname.rfind("uid_", 0) != 0) continue;
            ++scanned_uids;
            const auto scan_leaf_procs = [&](const fs::path& leaf_procs) {
                const std::string leaf_content = read_small_file(leaf_procs, 4096U);
                if (leaf_content.empty()) return;
                std::istringstream lss(leaf_content);
                std::string lline;
                while (std::getline(lss, lline)) {
                    int32_t pid = 0;
                    if (parse_i32(lline, pid)) consider_pid(pid, false);
                }
            };
            scan_leaf_procs(uit->path() / "cgroup.procs");
            std::error_code pec;
            for (fs::directory_iterator pit(uit->path(), fs::directory_options::skip_permission_denied, pec), pend;
                 !pec && pit != pend && scanned_leaves < 64U; pit.increment(pec)) {
                const std::string pname = pit->path().filename().string();
                if (pname.rfind("pid_", 0) != 0) continue;
                ++scanned_leaves;
                scan_leaf_procs(pit->path() / "cgroup.procs");
            }
        }
    }

    // Android 15 / HyperOS 4 /proc fallback: when apps live outside top-app/cgroup.procs and leaf
    // scan found no active UI process, validate the cached foreground PID in O(1) first and rate-limit
    // full /proc scans to <= 1 Hz (or immediately if the cached foreground PID lost oom_score_adj == 0).
    const uint64_t now = (now_ms_override > 0U) ? now_ms_override : steady_now_ms();
    if (best_pid <= 0 && (content.empty() || procfs_root_ == "/proc")) {
        bool sticky_valid = false;
        bool cached_lost_fg = false;
        if (cached_fg_pid_ > 0 && !cached_fg_pkg_.empty() && cached_fg_has_render_thread_) {
            const fs::path pdir = fs::path(procfs_root_) / std::to_string(cached_fg_pid_);
            const auto adj = read_oom_score_adj(pdir);
            if (adj.has_value() && *adj == 0) {
                const auto cmd = read_cmdline_parsed(pdir);
                if (cmd.name == cached_fg_pkg_) {
                    sticky_valid = true;
                } else {
                    cached_lost_fg = true;
                }
            } else {
                cached_lost_fg = true;
            }
        }
        const bool fallback_throttled =
            (last_proc_fallback_ms_ > 0U) &&
            (now >= last_proc_fallback_ms_) &&
            (now - last_proc_fallback_ms_ < 1000ULL);
        if (fallback_throttled && sticky_valid) {
            best_pid = cached_fg_pid_;
            best_pkg = cached_fg_pkg_;
            best_rank = 6;
        } else if (!fallback_throttled || cached_lost_fg) {
            last_proc_fallback_ms_ = now;
            std::error_code pec;
            size_t scanned_procs = 0U;
            for (fs::directory_iterator pit(procfs_root_, fs::directory_options::skip_permission_denied, pec), pend;
                 !pec && pit != pend && scanned_procs < 768U; pit.increment(pec)) {
                int32_t pid = 0;
                if (!parse_i32(pit->path().filename().string(), pid)) continue;
                ++scanned_procs;
                consider_pid(pid, true);
            }
            if (best_pid <= 0) {
                cached_fg_pid_ = 0;
                cached_fg_pkg_.clear();
                cached_fg_has_render_thread_ = false;
            }
        }
    }

    if (best_pid <= 0) return result;
    result.pid = best_pid;
    result.package_name = std::move(best_pkg);
    result.is_camera_app = is_camera_package(result.package_name);
    result.has_render_thread = (best_rank == 6);

    if (best_pid == cached_fg_pid_ && now >= cached_fg_tids_ms_ &&
        now - cached_fg_tids_ms_ < 3000ULL && !cached_fg_tids_.empty()) {
        result.critical_tids = cached_fg_tids_;
        result.helper_tids = cached_fg_helper_tids_;
        result.has_game_thread = cached_fg_has_game_thread_;
        result.has_media_thread = cached_fg_has_media_thread_;
        result.engine_class = cached_fg_engine_class_;
        result.graphics_api = cached_fg_graphics_api_;
        result.has_render_thread = result.has_render_thread || cached_fg_has_render_thread_ ||
                                   (cached_fg_tids_.size() > 1U);
        cached_fg_pkg_ = result.package_name;
        cached_fg_has_render_thread_ = result.has_render_thread;
        return result;
    }

    if (is_cfs_thread(best_pid, procfs_root_)) {
        result.critical_tids.push_back(best_pid); // Main UI thread always has TID == PID
    }

    bool saw_vulkan_thread = false;
    bool saw_angle_thread = false;
    bool saw_skiavk_thread = false;

    const fs::path task_dir = fs::path(procfs_root_) / std::to_string(best_pid) / "task";
    std::error_code ec;
    for (fs::directory_iterator it(task_dir, fs::directory_options::skip_permission_denied, ec), end;
         !ec && it != end && (result.critical_tids.size() + result.helper_tids.size()) < 20U;
         it.increment(ec)) {
        int32_t tid = 0;
        if (!parse_i32(it->path().filename().string(), tid) || tid == best_pid) continue;
        std::string comm = read_small_file(it->path() / "comm", 64U);
        while (!comm.empty() && (comm.back() == '\n' || comm.back() == '\r')) comm.pop_back();
        if (comm == "VulkanThread" || comm == "VkThread" || comm.rfind("vkQueue", 0) == 0) {
            saw_vulkan_thread = true;
        } else if (comm == "angle_worker") {
            saw_angle_thread = true;
        } else if (comm == "skia_vk") {
            saw_skiavk_thread = true;
        }
        if (is_game_engine_thread_name(comm)) {
            result.has_game_thread = true;
        }
        if (is_media_pipeline_thread_name(comm)) {
            result.has_media_thread = true;
            if (is_cfs_thread(tid, procfs_root_) && result.helper_tids.size() < 8U) {
                result.helper_tids.push_back(tid);
            }
            continue;
        }
        if (is_helper_pipeline_thread_name(comm)) {
            result.has_render_thread = true;
            if (is_cfs_thread(tid, procfs_root_) && result.helper_tids.size() < 8U) {
                result.helper_tids.push_back(tid);
            }
            continue;
        }
        if (is_critical_render_thread_name(comm)) {
            result.has_render_thread = true;
            if (is_cfs_thread(tid, procfs_root_) && result.critical_tids.size() < 12U) {
                result.critical_tids.push_back(tid);
            }
        }
    }

    // Streaming line-by-line executable-segment scan of /proc/<pid>/maps (cached 3s per PID).
    // Modern Android 15-17 apps have 300 KB - 1.5 MB maps files where vulkan.*.so (real ICD),
    // libEGL_angle.so, and Unity/UE libraries sit well past the first 48 KB. Distinguish real
    // Vulkan ICD mappings (/hw/vulkan.*, libvulkan_adreno/freedreno/mali) from the generic
    // libvulkan.so loader that Zygote often preloads into OpenGL ES apps.
    bool maps_has_angle = false;
    bool maps_has_vulkan_icd = false;
    bool maps_has_vulkan_loader = false;
    bool maps_has_gles = false;
    {
        const fs::path maps_path = fs::path(procfs_root_) / std::to_string(best_pid) / "maps";
        std::ifstream maps_in(maps_path);
        if (maps_in.is_open()) {
            std::string line;
            size_t lines_scanned = 0U;
            while (std::getline(maps_in, line) && lines_scanned < 6144U) {
                ++lines_scanned;
                // Only inspect executable/rodata shared-library mappings (fast reject anon lines).
                if (line.find(".so") == std::string::npos) continue;
                if (line.find(" r-x") == std::string::npos && line.find(" r--") == std::string::npos) continue;

                if (!result.has_game_thread &&
                    (line.find("libUE4.so") != std::string::npos ||
                     line.find("libUnreal.so") != std::string::npos ||
                     line.find("libunity.so") != std::string::npos ||
                     line.find("libil2cpp.so") != std::string::npos ||
                     line.find("libgodot") != std::string::npos)) {
                    result.has_game_thread = true;
                }
                if (!maps_has_angle &&
                    (line.find("libEGL_angle.so") != std::string::npos ||
                     line.find("libGLESv2_angle.so") != std::string::npos)) {
                    maps_has_angle = true;
                }
                if (!maps_has_vulkan_icd &&
                    (line.find("/hw/vulkan.") != std::string::npos ||
                     line.find("libvulkan_adreno") != std::string::npos ||
                     line.find("libvulkan_freedreno") != std::string::npos ||
                     line.find("libvulkan_mali") != std::string::npos ||
                     line.find("libvulkan_powervr") != std::string::npos)) {
                    maps_has_vulkan_icd = true;
                } else if (!maps_has_vulkan_loader && line.find("libvulkan.so") != std::string::npos) {
                    maps_has_vulkan_loader = true;
                }
                if (!maps_has_gles &&
                    (line.find("libGLESv3") != std::string::npos ||
                     line.find("libGLESv2") != std::string::npos ||
                     line.find("libEGL") != std::string::npos)) {
                    maps_has_gles = true;
                }
                // Early exit once we've found both a game engine and the highest-priority graphics API.
                if (result.has_game_thread && maps_has_angle) break;
            }
        }
    }

    if (saw_angle_thread || maps_has_angle) {
        result.graphics_api = ForegroundGraphicsApi::AngleVulkan;
    } else if (saw_vulkan_thread || maps_has_vulkan_icd) {
        result.graphics_api = (saw_skiavk_thread || (!result.has_game_thread && !saw_vulkan_thread && result.has_render_thread))
            ? ForegroundGraphicsApi::SkiaVk
            : ForegroundGraphicsApi::Vulkan;
    } else if (saw_skiavk_thread) {
        result.graphics_api = ForegroundGraphicsApi::SkiaVk;
    } else if (maps_has_gles) {
        result.graphics_api = ForegroundGraphicsApi::OpenGles;
    } else if (maps_has_vulkan_loader) {
        result.graphics_api = ForegroundGraphicsApi::Vulkan;
    }

    result.engine_class = result.has_game_thread
        ? AppEngineClass::HeavyGame3D
        : AppEngineClass::StandardUi;

    cached_fg_pid_ = best_pid;
    cached_fg_pkg_ = result.package_name;
    cached_fg_has_render_thread_ = result.has_render_thread;
    cached_fg_tids_ms_ = now;
    cached_fg_tids_ = result.critical_tids;
    cached_fg_helper_tids_ = result.helper_tids;
    cached_fg_has_game_thread_ = result.has_game_thread;
    cached_fg_has_media_thread_ = result.has_media_thread;
    cached_fg_engine_class_ = result.engine_class;
    cached_fg_graphics_api_ = result.graphics_api;
    return result;
}

std::vector<int32_t> ContextEngine::resolve_surfaceflinger_tids(uint64_t now_ms_override) noexcept {
    const uint64_t now = (now_ms_override > 0U) ? now_ms_override : steady_now_ms();
    // Refresh SurfaceFlinger TIDs at most every 30 seconds if cached PID is still alive.
    if (cached_sf_pid_ > 0 && now >= cached_sf_checked_ms_ && now - cached_sf_checked_ms_ < 30000ULL) {
        const fs::path sf_dir = fs::path(procfs_root_) / std::to_string(cached_sf_pid_);
        if (fs::is_directory(sf_dir)) return cached_sf_tids_;
    }

    cached_sf_checked_ms_ = now;
    cached_sf_pid_ = 0;
    cached_sf_tids_.clear();

    std::error_code ec;
    for (fs::directory_iterator it(procfs_root_, fs::directory_options::skip_permission_denied, ec), end;
         !ec && it != end; it.increment(ec)) {
        int32_t pid = 0;
        if (!parse_i32(it->path().filename().string(), pid)) continue;
        const auto cmd = read_cmdline_parsed(it->path());
        if (cmd.name != "surfaceflinger") continue;
        cached_sf_pid_ = pid;
        if (is_cfs_thread(pid, procfs_root_)) {
            cached_sf_tids_.push_back(pid);
        }
        const fs::path task_dir = it->path() / "task";
        std::error_code tec;
        for (fs::directory_iterator tit(task_dir, fs::directory_options::skip_permission_denied, tec), tend;
             !tec && tit != tend && cached_sf_tids_.size() < 8U; tit.increment(tec)) {
            int32_t tid = 0;
            if (!parse_i32(tit->path().filename().string(), tid) || tid == pid) continue;
            std::string comm = read_small_file(tit->path() / "comm", 64U);
            while (!comm.empty() && (comm.back() == '\n' || comm.back() == '\r')) comm.pop_back();
            if ((comm == "RenderEngine" || comm == "surfaceflinger" || comm.rfind("app", 0) == 0) &&
                is_cfs_thread(tid, procfs_root_)) {
                cached_sf_tids_.push_back(tid);
            }
        }
        break;
    }
    return cached_sf_tids_;
}

std::vector<int32_t> ContextEngine::resolve_camera_hal_tids(uint64_t now_ms_override) noexcept {
    const uint64_t now = (now_ms_override > 0U) ? now_ms_override : steady_now_ms();
    if (!cached_cam_tids_.empty() && now >= cached_cam_checked_ms_ &&
        now - cached_cam_checked_ms_ < 15000ULL) {
        return cached_cam_tids_;
    }

    cached_cam_checked_ms_ = now;
    cached_cam_tids_.clear();

    std::error_code ec;
    for (fs::directory_iterator it(procfs_root_, fs::directory_options::skip_permission_denied, ec), end;
         !ec && it != end && cached_cam_tids_.size() < 12U; it.increment(ec)) {
        int32_t pid = 0;
        if (!parse_i32(it->path().filename().string(), pid)) continue;
        const auto cmd = read_cmdline_parsed(it->path());
        const std::string lower = to_lower_copy(cmd.name);
        const bool is_cam_daemon =
            lower == "cameraserver" ||
            lower.find("camera.provider") != std::string::npos ||
            lower.find("camerahalserver") != std::string::npos ||
            lower.find("miuicamera") != std::string::npos;
        if (!is_cam_daemon) continue;

        if (is_cfs_thread(pid, procfs_root_)) {
            cached_cam_tids_.push_back(pid);
        }
        const fs::path task_dir = it->path() / "task";
        std::error_code tec;
        size_t scanned = 0U;
        for (fs::directory_iterator tit(task_dir, fs::directory_options::skip_permission_denied, tec), tend;
             !tec && tit != tend && cached_cam_tids_.size() < 12U && scanned++ < 64U; tit.increment(tec)) {
            int32_t tid = 0;
            if (!parse_i32(tit->path().filename().string(), tid) || tid == pid) continue;
            std::string comm = read_small_file(tit->path() / "comm", 64U);
            while (!comm.empty() && (comm.back() == '\n' || comm.back() == '\r')) comm.pop_back();
            if ((comm.rfind("Binder:", 0) == 0 || comm.rfind("HwBinder:", 0) == 0 ||
                 comm.find("Cam") != std::string::npos || comm.find("ISP") != std::string::npos ||
                 comm.find("HDR") != std::string::npos) &&
                is_cfs_thread(tid, procfs_root_)) {
                cached_cam_tids_.push_back(tid);
            }
        }
    }
    return cached_cam_tids_;
}

} // namespace coreflow::v5
