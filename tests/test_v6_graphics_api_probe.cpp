/**
 * @file test_v6_graphics_api_probe.cpp
 * @brief Unit tests for CoreFlow v6 GraphicsApiProbe & Foreground Graphics API detection.
 * @license Apache-2.0
 */
#include "coreflow/v5/context_engine.hpp"
#include "coreflow/v6/graphics_api_probe.hpp"

#include <cassert>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <string>
#include <unordered_map>

namespace fs = std::filesystem;

namespace {

void write_file(const fs::path& p, const std::string& content) {
    fs::create_directories(p.parent_path());
    std::ofstream f(p, std::ios::trunc);
    assert(f.is_open());
    f << content;
}

} // namespace

int main() {
    const fs::path root = fs::temp_directory_path() / "coreflow_test_graphics_api_probe";
    std::error_code ec;
    fs::remove_all(root, ec);

    // 1. Adreno + Vulkan + ANGLE + SkiaVK runtime probe
    {
        const fs::path sys = root / "case1/sys";
        const fs::path prefix = root / "case1/fs";
        write_file(sys / "class/kgsl/kgsl-3d0/gpu_model", "Adreno750v1\n");
        write_file(prefix / "vendor/lib64/hw/vulkan.adreno.so", "ELF");
        write_file(prefix / "vendor/lib64/egl/libEGL_angle.so", "ELF");

        std::unordered_map<std::string, std::string> props{
            {"ro.hardware.vulkan", "adreno"},
            {"debug.hwui.renderer", "skiavk"},
            {"debug.renderengine.backend", "skiavkthreaded"},
            {"persist.graphics.egl", "angle"},
        };
        coreflow::v6::GraphicsApiProbe probe(
            sys.string(),
            prefix.string(),
            [&](std::string_view key) -> std::string {
                auto it = props.find(std::string(key));
                return it == props.end() ? std::string{} : it->second;
            });
        probe.discover();
        const auto& snap = probe.sample(1000, coreflow::v5::ForegroundGraphicsApi::Vulkan, true);
        assert(snap.gpu_vendor == "Qualcomm Adreno");
        assert(snap.gpu_model == "Adreno750v1");
        assert(snap.vulkan_available);
        assert(snap.vulkan_hal == "adreno");
        assert(snap.angle_available);
        assert(!snap.custom_driver_detected);
        assert(snap.hwui_renderer == "skiavk");
        assert(snap.render_engine_backend == "skiavkthreaded");
        assert(snap.egl_driver == "angle");
        assert(snap.foreground_api == coreflow::v5::ForegroundGraphicsApi::Vulkan);
        assert(snap.vulkan_pipeline_boost);

        // Dynamic property refresh after 15s
        props["debug.hwui.renderer"] = "skiagl";
        const auto& snap2 = probe.sample(17000, coreflow::v5::ForegroundGraphicsApi::AngleVulkan, true);
        assert(snap2.hwui_renderer == "skiagl");
        assert(snap2.foreground_api == coreflow::v5::ForegroundGraphicsApi::AngleVulkan);
        assert(std::string(coreflow::v6::GraphicsApiProbe::foreground_api_name(snap2.foreground_api)) == "ANGLE (Vulkan)");
    }

    // 2. Custom Mesa Turnip driver module detection
    {
        const fs::path sys = root / "case2/sys";
        const fs::path prefix = root / "case2/fs";
        write_file(prefix / "vendor/lib64/hw/vulkan.turnip.so", "ELF");
        coreflow::v6::GraphicsApiProbe probe(sys.string(), prefix.string(), [](std::string_view) { return std::string{}; });
        probe.discover("Adreno 740");
        const auto& snap = probe.snapshot();
        assert(snap.vulkan_available);
        assert(snap.custom_driver_detected);
        assert(snap.custom_driver_name.find("Turnip") != std::string::npos);
        assert(snap.gpu_vendor == "Qualcomm Adreno");
    }

    // 3. ContextEngine live foreground Graphics API detection (ANGLE, Vulkan, SkiaVK, OpenGL ES)
    {
        const fs::path proc = root / "case3/proc";
        const fs::path top_app = root / "case3/top_app.procs";

        // 3a. ANGLE game process
        write_file(top_app, "4100\n");
        write_file(proc / "4100/cmdline", std::string("com.example.anglegame\0", 22));
        write_file(proc / "4100/oom_score_adj", "0\n");
        write_file(proc / "4100/stat", "4100 (anglegame) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n");
        write_file(proc / "4100/task/4101/comm", "RenderThread\n");
        write_file(proc / "4100/task/4101/stat", "4101 (RenderThread) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n");
        write_file(proc / "4100/maps", "7000-8000 r-xp 0000 00:00 0 /vendor/lib64/egl/libEGL_angle.so\n");

        coreflow::v5::ContextEngine ctx(proc.string());
        const auto fg_angle = ctx.resolve_foreground_app(top_app.string(), 1000);
        assert(fg_angle.pid == 4100);
        assert(fg_angle.graphics_api == coreflow::v5::ForegroundGraphicsApi::AngleVulkan);

        // 3b. Native Vulkan 3D game process
        write_file(top_app, "4200\n");
        write_file(proc / "4200/cmdline", std::string("com.example.vkgame\0", 19));
        write_file(proc / "4200/oom_score_adj", "0\n");
        write_file(proc / "4200/stat", "4200 (vkgame) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n");
        write_file(proc / "4200/task/4201/comm", "VulkanThread\n");
        write_file(proc / "4200/task/4201/stat", "4201 (VulkanThread) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n");
        write_file(proc / "4200/maps", "7000-8000 r-xp 0000 00:00 0 /vendor/lib64/hw/vulkan.adreno.so\n");

        const auto fg_vk = ctx.resolve_foreground_app(top_app.string(), 5000);
        assert(fg_vk.pid == 4200);
        assert(fg_vk.has_game_thread);
        assert(fg_vk.graphics_api == coreflow::v5::ForegroundGraphicsApi::Vulkan);

        // 3c. Modern Android 15-17 Compose SkiaVK app where libvulkan/vulkan.adreno.so sits past 100 KB
        //     after Zygote's preloaded libEGL/libGLESv2 mappings.
        write_file(top_app, "4300\n");
        write_file(proc / "4300/cmdline", std::string("io.coreflow.companion\0", 22));
        write_file(proc / "4300/oom_score_adj", "0\n");
        write_file(proc / "4300/stat", "4300 (companion) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n");
        write_file(proc / "4300/task/4301/comm", "RenderThread\n");
        write_file(proc / "4300/task/4301/stat", "4301 (RenderThread) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n");
        std::string large_maps = "7000-8000 r-xp 0000 00:00 0 /system/lib64/libEGL.so\n"
                                 "8000-9000 r-xp 0000 00:00 0 /system/lib64/libGLESv2.so\n";
        for (int i = 0; i < 1200; ++i) {
            large_maps += "7f000000-7f010000 rw-p 0000 00:00 0 [anon:dalvik-alloc-padding-" + std::to_string(i) + "]\n";
        }
        assert(large_maps.size() > 80000U); // Well beyond legacy 48 KB truncation!
        large_maps += "7f900000-7f910000 r-xp 0000 00:00 0 /vendor/lib64/hw/vulkan.adreno.so\n";
        write_file(proc / "4300/maps", large_maps);

        const auto fg_skiavk = ctx.resolve_foreground_app(top_app.string(), 9000);
        assert(fg_skiavk.pid == 4300);
        assert(!fg_skiavk.has_game_thread);
        assert(fg_skiavk.graphics_api == coreflow::v5::ForegroundGraphicsApi::SkiaVk);

        // 3d. Pure OpenGL ES app that inherits Zygote's libvulkan.so loader WITHOUT a real Vulkan ICD
        //     must remain OpenGles (zero SkiaVK false positives!).
        write_file(top_app, "4400\n");
        write_file(proc / "4400/cmdline", std::string("com.example.puregles\0", 21));
        write_file(proc / "4400/oom_score_adj", "0\n");
        write_file(proc / "4400/stat", "4400 (puregles) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n");
        write_file(proc / "4400/task/4401/comm", "RenderThread\n");
        write_file(proc / "4400/task/4401/stat", "4401 (RenderThread) S 1 1 1 0 -1 0 0 0 0 0 0 0 0 0 20 0 1 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0\n");
        write_file(proc / "4400/maps",
                   "7000-8000 r-xp 0000 00:00 0 /system/lib64/libEGL.so\n"
                   "8000-9000 r-xp 0000 00:00 0 /system/lib64/libGLESv2.so\n"
                   "9000-a000 r-xp 0000 00:00 0 /system/lib64/libvulkan.so\n");
        const auto fg_gles = ctx.resolve_foreground_app(top_app.string(), 13000);
        assert(fg_gles.pid == 4400);
        assert(fg_gles.graphics_api == coreflow::v5::ForegroundGraphicsApi::OpenGles);

        // 4. Universal active IME auto-discovery (both legacy Plain XML & Android 12-17 Binary XML ABX)
        const fs::path settings_xml = root / "case3/settings_secure.xml";
        write_file(settings_xml,
                   "<settings version=\"-1\">\n"
                   "  <setting id=\"42\" name=\"default_input_method\" value=\"com.custom.oem.superime/.ImeService\" />\n"
                   "</settings>\n");
        const std::string ime_pkg = coreflow::v5::ContextEngine::discover_active_ime_package(settings_xml.string());
        assert(ime_pkg == "com.custom.oem.superime");

        // 4b. Android 12-17 Binary XML (ABX\0) payload with exact big-endian uint16 length prefixes
        //     including a 65-byte component string whose length byte is 0x41 ('A') to prove ASCII length bytes never bleed.
        auto append_abx_str = [](std::string& dst, std::string_view s) {
            dst.push_back(static_cast<char>((s.size() >> 8U) & 0xFFU));
            dst.push_back(static_cast<char>(s.size() & 0xFFU));
            dst.append(s.data(), s.size());
        };
        const fs::path settings_abx = root / "case3/settings_secure_abx.xml";
        std::string abx_payload;
        abx_payload.append("ABX\0", 4);
        abx_payload.push_back('\x01');
        append_abx_str(abx_payload, "setting");
        append_abx_str(abx_payload, "name");
        append_abx_str(abx_payload, "default_input_method");
        append_abx_str(abx_payload, "value");
        const std::string ime_comp_65 = "com.vendor.customime/.VeryLongAndroidInputMethodServiceClassName1";
        assert(ime_comp_65.size() == 65U); // 0x00 0x41 ('A')!
        append_abx_str(abx_payload, ime_comp_65);
        abx_payload.append("\x00\x02", 2);
        {
            std::ofstream bf(settings_abx, std::ios::binary | std::ios::trunc);
            assert(bf.is_open());
            bf.write(abx_payload.data(), static_cast<std::streamsize>(abx_payload.size()));
        }
        const std::string abx_ime = coreflow::v5::ContextEngine::discover_active_ime_package(settings_abx.string());
        assert(abx_ime == "com.vendor.customime");

        assert(coreflow::v5::ContextEngine::is_background_system_service("com.xiaomi.type"));
        assert(coreflow::v5::ContextEngine::is_background_system_service("com.samsung.android.honeyboard"));
        assert(coreflow::v5::ContextEngine::is_background_system_service("com.hyper.gallery.plugin"));
        assert(coreflow::v5::ContextEngine::is_background_system_service("com.android.photopicker"));
    }

    fs::remove_all(root, ec);
    std::cout << "[PASS] V6GraphicsApiProbeTest\n";
    return 0;
}
