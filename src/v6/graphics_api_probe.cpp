/**
 * @file graphics_api_probe.cpp
 * @brief CoreFlow v6 Graphics API & Renderer Pipeline Telemetry Probe (Vulkan / ANGLE / SkiaVK / Custom Driver).
 * @license Apache-2.0
 */
#include "coreflow/v6/graphics_api_probe.hpp"

#include <algorithm>
#include <cctype>
#include <filesystem>
#include <fstream>

#if defined(__ANDROID__)
#include <sys/system_properties.h>
#endif

namespace coreflow::v6 {
namespace fs = std::filesystem;

namespace {

std::string trim_copy(std::string_view sv) {
    const size_t first = sv.find_first_not_of(" \t\r\n");
    if (first == std::string_view::npos) return {};
    const size_t last = sv.find_last_not_of(" \t\r\n");
    return std::string(sv.substr(first, last - first + 1));
}

std::string to_lower_copy(std::string_view sv) {
    std::string out(sv);
    std::transform(out.begin(), out.end(), out.begin(),
                   [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return out;
}

std::string read_first_line(const fs::path& p) noexcept {
    std::ifstream f(p);
    if (!f.is_open()) return {};
    std::string line;
    std::getline(f, line);
    return trim_copy(line);
}

bool path_exists_safe(const fs::path& p) noexcept {
    std::error_code ec;
    return fs::exists(p, ec) && !ec;
}

std::string infer_gpu_vendor(std::string_view model, std::string_view vulkan_hal) {
    const std::string m = to_lower_copy(model);
    const std::string v = to_lower_copy(vulkan_hal);
    if (m.find("adreno") != std::string::npos || v.find("adreno") != std::string::npos ||
        v.find("turnip") != std::string::npos || v.find("freedreno") != std::string::npos) {
        return "Qualcomm Adreno";
    }
    if (m.find("immortalis") != std::string::npos || m.find("mali") != std::string::npos ||
        v.find("mali") != std::string::npos || v.find("arm") != std::string::npos) {
        return "ARM Mali / Immortalis";
    }
    if (m.find("xclipse") != std::string::npos || v.find("samsung") != std::string::npos ||
        v.find("xclipse") != std::string::npos) {
        return "Samsung Xclipse";
    }
    if (m.find("powervr") != std::string::npos || v.find("powervr") != std::string::npos ||
        v.find("img") != std::string::npos) {
        return "Imagination PowerVR";
    }
    return "Unknown";
}

} // namespace

GraphicsApiProbe::GraphicsApiProbe(std::string sysfs_root,
                                   std::string root_prefix,
                                   PropReader prop_reader) noexcept
    : sysfs_root_(std::move(sysfs_root)),
      root_prefix_(std::move(root_prefix)),
      prop_reader_(std::move(prop_reader)) {}

std::string GraphicsApiProbe::read_prop(std::string_view key) const noexcept {
    if (prop_reader_) {
        return trim_copy(prop_reader_(key));
    }
#if defined(__ANDROID__)
    char buf[PROP_VALUE_MAX] = {};
    const std::string key_str(key);
    const int len = __system_property_get(key_str.c_str(), buf);
    if (len > 0) {
        return trim_copy(std::string_view(buf, static_cast<size_t>(len)));
    }
#endif
    return {};
}

void GraphicsApiProbe::discover(std::string_view topology_gpu_model) noexcept {
    discovered_ = true;
    snapshot_ = GraphicsApiSnapshot{};

    // 1. GPU model from KGSL sysfs or topology fallback
    const std::string kgsl_model = read_first_line(fs::path(sysfs_root_) / "class/kgsl/kgsl-3d0/gpu_model");
    if (!kgsl_model.empty()) {
        snapshot_.gpu_model = kgsl_model;
    } else if (!topology_gpu_model.empty()) {
        snapshot_.gpu_model = trim_copy(topology_gpu_model);
    }

    // 2. Vulkan HAL & driver binary detection (zero-subprocess)
    const std::string prop_vk = read_prop("ro.hardware.vulkan");
    if (!prop_vk.empty()) {
        snapshot_.vulkan_hal = prop_vk;
        snapshot_.vulkan_available = true;
    }

    const fs::path prefix = root_prefix_.empty() ? fs::path("/") : fs::path(root_prefix_);
    const fs::path vendor_hw = prefix / "vendor/lib64/hw";
    std::error_code ec;
    if (fs::is_directory(vendor_hw, ec) && !ec) {
        for (fs::directory_iterator it(vendor_hw, fs::directory_options::skip_permission_denied, ec), end;
             !ec && it != end; it.increment(ec)) {
            const std::string fname = it->path().filename().string();
            if (fname.rfind("vulkan.", 0) == 0 && fname.size() > 10U &&
                fname.substr(fname.size() - 3U) == ".so") {
                snapshot_.vulkan_available = true;
                snapshot_.vulkan_driver_path = it->path().string();
                const std::string hal_name = fname.substr(7U, fname.size() - 10U);
                if (snapshot_.vulkan_hal == "none" || snapshot_.vulkan_hal.empty()) {
                    snapshot_.vulkan_hal = hal_name;
                }
                const std::string lower_hal = to_lower_copy(hal_name);
                if (lower_hal.find("turnip") != std::string::npos ||
                    lower_hal.find("freedreno") != std::string::npos) {
                    snapshot_.custom_driver_detected = true;
                    snapshot_.custom_driver_name = "Mesa Turnip (" + hal_name + ")";
                }
                break;
            }
        }
    }
    if (!snapshot_.vulkan_available && path_exists_safe(prefix / "system/lib64/libvulkan.so")) {
        snapshot_.vulkan_available = true;
        if (snapshot_.vulkan_hal == "none") snapshot_.vulkan_hal = "system";
    }

    // 3. ANGLE availability detection (Android 11-17 Vulkan-backed OpenGL ES translator)
    const std::string angle_prop = to_lower_copy(read_prop("ro.gfx.angle.supported"));
    if (angle_prop == "true" || angle_prop == "1" ||
        path_exists_safe(prefix / "vendor/lib64/egl/libEGL_angle.so") ||
        path_exists_safe(prefix / "system/lib64/libEGL_angle.so") ||
        path_exists_safe(prefix / "system_ext/priv-app/ANGLE") ||
        path_exists_safe(prefix / "system/priv-app/ANGLE")) {
        snapshot_.angle_available = true;
    }

    // 4. Custom Vulkan / GPU driver module detection under /data/adb/modules
    if (!snapshot_.custom_driver_detected) {
        const fs::path modules_dir = prefix / "data/adb/modules";
        std::error_code mec;
        if (fs::is_directory(modules_dir, mec) && !mec) {
            for (fs::directory_iterator it(modules_dir, fs::directory_options::skip_permission_denied, mec), end;
                 !mec && it != end; it.increment(mec)) {
                const std::string mod_name = to_lower_copy(it->path().filename().string());
                if (mod_name.find("turnip") != std::string::npos ||
                    mod_name.find("adreno") != std::string::npos ||
                    mod_name.find("vulkan_driver") != std::string::npos ||
                    mod_name.find("gpu_driver") != std::string::npos) {
                    if (!path_exists_safe(it->path() / "disable")) {
                        snapshot_.custom_driver_detected = true;
                        snapshot_.custom_driver_name = it->path().filename().string();
                        break;
                    }
                }
            }
        }
    }

    snapshot_.gpu_vendor = infer_gpu_vendor(snapshot_.gpu_model, snapshot_.vulkan_hal);
    refresh_runtime_props();
}

void GraphicsApiProbe::refresh_runtime_props() noexcept {
    const std::string hwui = to_lower_copy(read_prop("debug.hwui.renderer"));
    snapshot_.hwui_renderer = hwui.empty() ? "auto" : hwui;

    const std::string re = to_lower_copy(read_prop("debug.renderengine.backend"));
    snapshot_.render_engine_backend = re.empty() ? "auto" : re;

    const std::string egl = to_lower_copy(read_prop("persist.graphics.egl"));
    snapshot_.egl_driver = egl.empty() ? "default" : egl;
}

const GraphicsApiSnapshot& GraphicsApiProbe::sample(
    uint64_t now_ms,
    coreflow::v5::ForegroundGraphicsApi fg_api,
    bool vulkan_boost_active) noexcept {
    if (!discovered_) {
        discover();
    }
    if (last_prop_refresh_ms_ == 0U || now_ms < last_prop_refresh_ms_ ||
        (now_ms - last_prop_refresh_ms_) >= 15000ULL) {
        refresh_runtime_props();
        last_prop_refresh_ms_ = now_ms;
    }
    snapshot_.foreground_api = fg_api;
    snapshot_.vulkan_pipeline_boost = vulkan_boost_active;
    return snapshot_;
}

const char* GraphicsApiProbe::foreground_api_name(coreflow::v5::ForegroundGraphicsApi api) noexcept {
    switch (api) {
        case coreflow::v5::ForegroundGraphicsApi::Vulkan: return "Vulkan";
        case coreflow::v5::ForegroundGraphicsApi::AngleVulkan: return "ANGLE (Vulkan)";
        case coreflow::v5::ForegroundGraphicsApi::SkiaVk: return "SkiaVK";
        case coreflow::v5::ForegroundGraphicsApi::OpenGles: return "OpenGL ES";
        case coreflow::v5::ForegroundGraphicsApi::Unknown:
        default: return "Auto";
    }
}

} // namespace coreflow::v6
