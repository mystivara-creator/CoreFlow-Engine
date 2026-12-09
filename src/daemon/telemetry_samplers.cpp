#include "coreflow/telemetry_samplers.hpp"

#include "coreflow/unique_fd.hpp"

#include <algorithm>
#include <charconv>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <fcntl.h>
#include <sstream>
#include <unistd.h>
#include <utility>

namespace coreflow::daemon {

uint64_t steady_now_ms() noexcept {
    return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count());
}

uint64_t epoch_now_ms() noexcept {
    return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::system_clock::now().time_since_epoch()).count());
}

double safe_num(double v, double fallback) noexcept {
    return std::isfinite(v) ? v : fallback;
}

std::string json_str(std::string_view text) {
    std::string out = "\"";
    for (unsigned char c : text) {
        if (c == '\"' || c == '\\') {
            out.push_back('\\');
            out.push_back(static_cast<char>(c));
        } else if (c == '\n') {
            out += "\\n";
        } else if (c == '\r') {
            out += "\\r";
        } else if (c == '\t') {
            out += "\\t";
        } else if (c >= 32 && c < 127) {
            out.push_back(static_cast<char>(c));
        } else {
            out.push_back('?');
        }
    }
    out.push_back('\"');
    return out;
}

CpuUtilSampler::CpuUtilSampler(std::string procfs_root) noexcept
    : stat_path_(procfs_root.empty() ? std::string("/proc/stat") : (std::move(procfs_root) + "/stat")) {}

double CpuUtilSampler::sample() noexcept {
    UniqueFd fd(::open(stat_path_.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return last_pct_;
    char buf[512];
    const ssize_t n = ::read(fd.get(), buf, sizeof(buf));
    if (n <= 0) return last_pct_;
    std::istringstream ss(std::string(buf, static_cast<size_t>(n)));
    std::string label;
    uint64_t u = 0, ni = 0, s = 0, id = 0, iw = 0, irq = 0, sirq = 0, st = 0;
    if (!(ss >> label >> u >> ni >> s >> id >> iw >> irq >> sirq >> st) || label != "cpu") {
        return last_pct_;
    }
    const uint64_t total = u + ni + s + id + iw + irq + sirq + st;
    const uint64_t idle = id + iw;
    if (prev_total_ > 0U && total > prev_total_ && idle >= prev_idle_) {
        const double ratio = 1.0 - static_cast<double>(idle - prev_idle_) /
                                   static_cast<double>(total - prev_total_);
        last_pct_ = std::clamp(ratio * 100.0, 0.0, 100.0);
    }
    prev_total_ = total;
    prev_idle_ = idle;
    return last_pct_;
}

RenderLoadSampler::RenderLoadSampler(std::string procfs_root) noexcept
    : procfs_root_(procfs_root.empty() ? std::string("/proc") : std::move(procfs_root)) {
    const long hz = ::sysconf(_SC_CLK_TCK);
    clk_tck_ = (hz > 0) ? static_cast<double>(hz) : 100.0;
}

double RenderLoadSampler::sample(int32_t pid, const std::vector<int32_t>& tids, double elapsed_sec) noexcept {
    if (pid <= 0 || tids.empty() || elapsed_sec <= 0.05) {
        last_pid_ = 0;
        prev_slots_ = {};
        last_pressure_ = 0.0;
        return 0.0;
    }
    if (pid != last_pid_) {
        last_pid_ = pid;
        prev_slots_ = {};
    }
    double peak_ratio = 0.0;
    const size_t limit = std::min<size_t>(tids.size(), kMaxSlots);
    std::array<Slot, kMaxSlots> next_slots{};
    size_t next_count = 0U;
    for (size_t i = 0; i < limit; ++i) {
        const int32_t tid = tids[i];
        if (tid <= 0) continue;
        uint64_t total_ticks = 0U;
        if (!read_tid_cpu_ticks(pid, tid, total_ticks)) continue;
        next_slots[next_count++] = Slot{tid, total_ticks, true};
        for (const auto& prev : prev_slots_) {
            if (prev.valid && prev.tid == tid && total_ticks >= prev.ticks) {
                const double delta_sec = static_cast<double>(total_ticks - prev.ticks) / clk_tck_;
                peak_ratio = std::max(peak_ratio, std::clamp(delta_sec / elapsed_sec, 0.0, 1.0));
                break;
            }
        }
    }
    prev_slots_ = next_slots;
    // Smooth EMA to avoid single-tick spikes
    last_pressure_ = std::clamp(0.55 * last_pressure_ + 0.45 * peak_ratio, 0.0, 1.0);
    return last_pressure_;
}

bool RenderLoadSampler::read_tid_cpu_ticks(int32_t pid, int32_t tid, uint64_t& out_ticks) const noexcept {
    char path[256];
    const int plen = std::snprintf(
        path, sizeof(path), "%s/%d/task/%d/stat", procfs_root_.c_str(), pid, tid);
    if (plen <= 0 || static_cast<size_t>(plen) >= sizeof(path)) return false;
    UniqueFd fd(::open(path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK));
    if (!fd.valid()) return false;
    char buf[512];
    const ssize_t n = ::read(fd.get(), buf, sizeof(buf) - 1U);
    if (n <= 0) return false;
    buf[n] = '\0';
    const std::string_view raw(buf, static_cast<size_t>(n));
    // Skip past "(comm)" because comm can contain spaces or parentheses
    const size_t rparen = raw.rfind(')');
    if (rparen == std::string_view::npos || rparen + 2U >= raw.size()) return false;
    std::string_view rest = raw.substr(rparen + 2U);
    size_t pos = 0U;
    uint64_t utime = 0U, stime = 0U;
    // Field 3 is state (index 0 after ')'); field 14 is utime (index 11), field 15 is stime (index 12)
    for (int idx = 0; idx <= 12; ++idx) {
        while (pos < rest.size() && (rest[pos] == ' ' || rest[pos] == '\t')) ++pos;
        if (pos >= rest.size()) return false;
        size_t end = pos;
        while (end < rest.size() && rest[end] != ' ' && rest[end] != '\t' && rest[end] != '\n') ++end;
        const std::string_view tok = rest.substr(pos, end - pos);
        if (idx == 11) {
            const auto r = std::from_chars(tok.data(), tok.data() + tok.size(), utime);
            if (r.ec != std::errc{} || r.ptr != tok.data() + tok.size()) return false;
        } else if (idx == 12) {
            const auto r = std::from_chars(tok.data(), tok.data() + tok.size(), stime);
            if (r.ec != std::errc{} || r.ptr != tok.data() + tok.size()) return false;
        }
        pos = end;
    }
    out_ticks = utime + stime;
    return true;
}

} // namespace coreflow::daemon
