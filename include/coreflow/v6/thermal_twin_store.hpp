/**
 * @file thermal_twin_store.hpp
 * @brief CoreFlow v6.3 Persistent Digital Thermal Twin (`thermal_twin.map`, CFTM1).
 *
 * Separates intrinsic physical chassis constants `(R_theta, tau)` from extrinsic
 * environmental temperature `(T_amb)`. Persists validated `(R_theta, tau, confidence)`
 * atomically with Zero-Wear flash hygiene (RAM-first while screen is ON; atomic
 * `O_NOFOLLOW` + `0600` + `fsync` + `renameat` + parent dir `fsync` only on `ScreenOff`
 * when significant drift occurs, or on clean shutdown). Auto-invalidates on kernel/ROM OTA.
 *
 * @license Apache-2.0
 */
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <fcntl.h>
#include <fstream>
#include <sstream>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

namespace coreflow::v6 {

struct ThermalTwinPrior {
    bool valid{false};
    double r_theta_c_per_w{-1.0};
    double tau_s{-1.0};
    uint32_t confidence{0U};
    uint64_t flush_count{0U};
};

class ThermalTwinStore {
public:
    static constexpr const char* kFilename = "thermal_twin.map";
    static constexpr double kMinRTheta = 1.0;
    static constexpr double kMaxRTheta = 14.0;
    static constexpr double kMinTauS = 60.0;
    static constexpr double kMaxTauS = 2400.0;
    static constexpr uint32_t kMinPersistConfidence = 60U;
    static constexpr double kSignificantRDelta = 0.35;
    static constexpr double kSignificantTauDeltaS = 45.0;

    void initialize(const std::string& state_dir,
                    const std::string& kernel_version,
                    const std::string& rom_fingerprint) noexcept {
        state_dir_ = state_dir;
        map_path_ = state_dir.empty() ? std::string{} : (state_dir + "/" + kFilename);
        kernel_version_ = sanitize_token(kernel_version);
        if (kernel_version_.empty()) kernel_version_ = "unknown-kernel";
        rom_fingerprint_ = sanitize_token(rom_fingerprint);
        if (rom_fingerprint_.empty()) rom_fingerprint_ = "unknown-rom";
        prior_ = ThermalTwinPrior{};
        persisted_r_ = -1.0;
        persisted_tau_ = -1.0;
        dirty_ = false;
        significant_dirty_ = false;
        load_from_disk();
    }

    void clear_all() noexcept {
        prior_ = ThermalTwinPrior{};
        persisted_r_ = -1.0;
        persisted_tau_ = -1.0;
        dirty_ = false;
        significant_dirty_ = false;
        if (!map_path_.empty()) {
            (void)::unlink(map_path_.c_str());
        }
    }

    void observe_live_model(bool valid,
                            double r_theta_c_per_w,
                            double tau_s,
                            uint32_t confidence) noexcept {
        if (!valid ||
            !std::isfinite(r_theta_c_per_w) ||
            !std::isfinite(tau_s) ||
            r_theta_c_per_w < kMinRTheta || r_theta_c_per_w > kMaxRTheta ||
            tau_s < kMinTauS || tau_s > kMaxTauS ||
            confidence < kMinPersistConfidence) {
            return;
        }
        if (!prior_.valid) {
            prior_.valid = true;
            prior_.r_theta_c_per_w = r_theta_c_per_w;
            prior_.tau_s = tau_s;
            prior_.confidence = std::min(confidence, 100U);
        } else {
            // Smooth intrinsic physical constants slowly so transient disturbances never corrupt the twin.
            prior_.r_theta_c_per_w = prior_.r_theta_c_per_w * 0.85 + r_theta_c_per_w * 0.15;
            prior_.tau_s = prior_.tau_s * 0.85 + tau_s * 0.15;
            prior_.confidence = std::max(prior_.confidence, std::min(confidence, 100U));
        }
        dirty_ = true;
        if (persisted_r_ <= 0.0 ||
            std::abs(prior_.r_theta_c_per_w - persisted_r_) >= kSignificantRDelta ||
            std::abs(prior_.tau_s - persisted_tau_) >= kSignificantTauDeltaS) {
            significant_dirty_ = true;
        }
    }

    [[nodiscard]] bool flush_if_significant() noexcept {
        if (!significant_dirty_ || !prior_.valid) return false;
        return persist_to_disk();
    }

    [[nodiscard]] bool flush_now() noexcept {
        if (!dirty_ || !prior_.valid) return false;
        return persist_to_disk();
    }

    [[nodiscard]] ThermalTwinPrior prior() const noexcept { return prior_; }

private:
    static std::string sanitize_token(const std::string& raw) noexcept {
        std::string out;
        out.reserve(std::min<size_t>(raw.size(), 96U));
        for (char c : raw) {
            if (out.size() >= 96U) break;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
                (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-' || c == ':' || c == '/') {
                out.push_back(c);
            }
        }
        return out;
    }

    static bool write_all_fd(int fd, const std::string& data) noexcept {
        size_t off = 0U;
        while (off < data.size()) {
            const ssize_t n = ::write(fd, data.data() + off, data.size() - off);
            if (n <= 0) return false;
            off += static_cast<size_t>(n);
        }
        return true;
    }

    void load_from_disk() noexcept {
        if (map_path_.empty()) return;
        const int fd = ::open(map_path_.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
        if (fd < 0) return;
        std::string content;
        char buf[1024];
        for (;;) {
            const ssize_t n = ::read(fd, buf, sizeof(buf));
            if (n <= 0) break;
            content.append(buf, static_cast<size_t>(n));
            if (content.size() > 8192U) break;
        }
        (void)::close(fd);
        if (content.empty()) return;

        bool fmt_ok = false;
        std::string f_kernel;
        std::string f_rom;
        double f_r = -1.0;
        double f_tau = -1.0;
        uint32_t f_conf = 0U;

        std::istringstream iss(content);
        std::string line;
        while (std::getline(iss, line)) {
            const size_t eq = line.find('=');
            if (eq == std::string::npos || eq == 0U) continue;
            const std::string k = line.substr(0U, eq);
            const std::string v = line.substr(eq + 1U);
            if (k == "format" && v == "CFTM1") {
                fmt_ok = true;
            } else if (k == "kernel_version") {
                f_kernel = v;
            } else if (k == "rom_fingerprint") {
                f_rom = v;
            } else if (k == "r_theta_c_per_w") {
                char* end = nullptr;
                const double parsed = std::strtod(v.c_str(), &end);
                if (end != v.c_str() && std::isfinite(parsed)) f_r = parsed;
            } else if (k == "tau_s") {
                char* end = nullptr;
                const double parsed = std::strtod(v.c_str(), &end);
                if (end != v.c_str() && std::isfinite(parsed)) f_tau = parsed;
            } else if (k == "confidence") {
                char* end = nullptr;
                const unsigned long parsed = std::strtoul(v.c_str(), &end, 10);
                if (end != v.c_str()) f_conf = static_cast<uint32_t>(std::min<unsigned long>(parsed, 100UL));
            }
        }

        if (!fmt_ok ||
            (!f_kernel.empty() && f_kernel != kernel_version_) ||
            (!f_rom.empty() && f_rom != rom_fingerprint_)) {
            (void)::unlink(map_path_.c_str());
            return;
        }
        if (f_r < kMinRTheta || f_r > kMaxRTheta ||
            f_tau < kMinTauS || f_tau > kMaxTauS ||
            f_conf < 50U) {
            return;
        }

        prior_.valid = true;
        prior_.r_theta_c_per_w = f_r;
        prior_.tau_s = f_tau;
        prior_.confidence = f_conf;
        persisted_r_ = f_r;
        persisted_tau_ = f_tau;
    }

    bool persist_to_disk() noexcept {
        if (state_dir_.empty() || map_path_.empty() || !prior_.valid) return false;
        const int dir_fd = ::open(state_dir_.c_str(), O_RDONLY | O_DIRECTORY | O_CLOEXEC | O_NOFOLLOW);
        if (dir_fd < 0) return false;

        std::ostringstream oss;
        oss << "format=CFTM1\n"
            << "kernel_version=" << kernel_version_ << "\n"
            << "rom_fingerprint=" << rom_fingerprint_ << "\n"
            << "r_theta_c_per_w=" << prior_.r_theta_c_per_w << "\n"
            << "tau_s=" << prior_.tau_s << "\n"
            << "confidence=" << prior_.confidence << "\n";
        const std::string payload = oss.str();

        const std::string tmp_name = std::string(kFilename) + ".tmp." + std::to_string(::getpid());
        const int fd = ::openat(dir_fd, tmp_name.c_str(),
                                O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600);
        if (fd < 0) {
            (void)::close(dir_fd);
            return false;
        }
        const bool wrote = write_all_fd(fd, payload);
        if (wrote) (void)::fsync(fd);
        (void)::close(fd);
        if (!wrote) {
            (void)::unlinkat(dir_fd, tmp_name.c_str(), 0);
            (void)::close(dir_fd);
            return false;
        }
        if (::renameat(dir_fd, tmp_name.c_str(), dir_fd, kFilename) != 0) {
            (void)::unlinkat(dir_fd, tmp_name.c_str(), 0);
            (void)::close(dir_fd);
            return false;
        }
        (void)::fsync(dir_fd);
        (void)::close(dir_fd);

        persisted_r_ = prior_.r_theta_c_per_w;
        persisted_tau_ = prior_.tau_s;
        dirty_ = false;
        significant_dirty_ = false;
        ++prior_.flush_count;
        return true;
    }

    std::string state_dir_;
    std::string map_path_;
    std::string kernel_version_;
    std::string rom_fingerprint_;
    ThermalTwinPrior prior_{};
    double persisted_r_{-1.0};
    double persisted_tau_{-1.0};
    bool dirty_{false};
    bool significant_dirty_{false};
};

} // namespace coreflow::v6
