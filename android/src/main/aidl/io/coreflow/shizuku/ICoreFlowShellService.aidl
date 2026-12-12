package io.coreflow.shizuku;

/**
 * Shizuku & AxManager 3.0+ compatible UserService interface for executing
 * bounded UID 2000 (ADB shell) telemetry reads and reversible Android framework
 * commands on non-root devices.
 */
interface ICoreFlowShellService {
    String exec(String command) = 1;
    int getUid() = 2;
    void destroy() = 16777114;
}
