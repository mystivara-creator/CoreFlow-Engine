/**
 * @file graphics_api_probe.hpp
 * @brief CoreFlow v6 Graphics API & Renderer Pipeline Telemetry Probe (Vulkan / ANGLE / SkiaVK / Custom Driver).
 * @license Apache-2.0
 */
#pragma once

#include "coreflow/v5/context_engine.hpp"

#include <cstdint>
#include <functional>
#include <string>
#include <string_view>

namespace coreflow::v6 {

struct GraphicsApiSnapshot {
    std::string gpu_vendor{"Unknown"};
    std::string gpu_model{"Unknown"};
    bool vulkan_available{false};
    std::string vulkan_hal{"none"};
    std::string vulkan_driver_path;
    bool angle_available{false};
    bool custom_driver_detected{false};
    std::string custom_driver_name;
    std::string hwui_renderer{"auto"};
    std::string render_engine_backend{"auto"};
    std::string egl_driver{"default"};
    coreflow::v5::ForegroundGraphicsApi foreground_api{coreflow::v5::ForegroundGraphicsApi::Unknown};
    bool vulkan_pipeline_boost{false};
};

class GraphicsApiProbe {
public:
    using PropReader = std::function<std::string(std::string_view)>;

    explicit GraphicsApiProbe(std::string sysfs_root = "/sys",
                              std::string root_prefix = "",
                              PropReader prop_reader = {}) noexcept;

    // Probes static hardware/driver capabilities once (Vulkan HAL, ANGLE, custom Turnip/Adreno overlays).
    void discover(std::string_view topology_gpu_model = {}) noexcept;

    // Refreshes dynamic runtime graphics properties (throttled every 15s) and updates live foreground API.
    [[nodiscard]] const GraphicsApiSnapshot& sample(
        uint64_t now_ms,
        coreflow::v5::ForegroundGraphicsApi fg_api,
        bool vulkan_boost_active) noexcept;

    [[nodiscard]] const GraphicsApiSnapshot& snapshot() const noexcept { return snapshot_; }

    [[nodiscard]] static const char* foreground_api_name(coreflow::v5::ForegroundGraphicsApi api) noexcept;

private:
    std::string read_prop(std::string_view key) const noexcept;
    void refresh_runtime_props() noexcept;

    std::string sysfs_root_;
    std::string root_prefix_;
    PropReader prop_reader_;
    GraphicsApiSnapshot snapshot_{};
    bool discovered_{false};
    uint64_t last_prop_refresh_ms_{0};
};

} // namespace coreflow::v6
