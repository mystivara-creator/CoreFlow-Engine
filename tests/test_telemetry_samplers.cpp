#include "coreflow/telemetry_samplers.hpp"

#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <unistd.h>

namespace fs = std::filesystem;
using namespace coreflow::daemon;

static void write_file(const fs::path& p, const std::string& content) {
    fs::create_directories(p.parent_path());
    std::ofstream out(p, std::ios::trunc);
    out << content;
}

int main() {
    const fs::path root = fs::temp_directory_path() / "coreflow_test_telemetry_samplers";
    fs::remove_all(root);
    fs::create_directories(root);

    // 1. safe_num & json_str invariants
    assert(safe_num(42.5) == 42.5);
    assert(safe_num(std::numeric_limits<double>::quiet_NaN(), 1.0) == 1.0);
    assert(safe_num(std::numeric_limits<double>::infinity(), -1.0) == -1.0);
    assert(json_str("hello \"world\"\n\t\\ok") == "\"hello \\\"world\\\"\\n\\t\\\\ok\"");
    assert(steady_now_ms() > 0U);
    assert(epoch_now_ms() > 0U);

    // 2. CpuUtilSampler delta calculation
    const fs::path stat_file = root / "stat";
    write_file(stat_file, "cpu  100 0 50 850 0 0 0 0\n");
    CpuUtilSampler cpu(root.string());
    assert(cpu.sample() == 0.0); // initial baseline tick
    write_file(stat_file, "cpu  140 0 60 900 0 0 0 0\n"); // +100 total, +50 idle -> 50% busy
    const double pct = cpu.sample();
    assert(std::abs(pct - 50.0) < 0.1);

    // 3. RenderLoadSampler parses "(RenderThread (gpu))" with spaces/parens in comm
    const long hz = ::sysconf(_SC_CLK_TCK);
    const uint64_t ticks_per_sec = (hz > 0) ? static_cast<uint64_t>(hz) : 100ULL;
    const fs::path tid_stat = root / "1234/task/1235/stat";
    write_file(tid_stat, "1235 (Render (gpu)) R 1 1 1 0 -1 0 0 0 0 0 100 50 0 0 20 0\n");
    RenderLoadSampler render(root.string());
    assert(render.sample(1234, {1235}, 1.0) == 0.0);
    // Advance utime+stime by 1.0s worth of ticks over 1.0s elapsed -> peak_ratio = 1.0 -> EMA = 0.45
    const uint64_t next_utime = 100ULL + ticks_per_sec;
    write_file(tid_stat, "1235 (Render (gpu)) R 1 1 1 0 -1 0 0 0 0 0 " + std::to_string(next_utime) + " 50 0 0 20 0\n");
    const double pressure = render.sample(1234, {1235}, 1.0);
    assert(std::abs(pressure - 0.45) < 0.02);

    // PID change resets slots cleanly
    assert(render.sample(0, {}, 1.0) == 0.0);

    fs::remove_all(root);
    std::cout << "Daemon telemetry_samplers tests passed\n";
    return 0;
}
