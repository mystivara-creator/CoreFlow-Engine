package io.coreflow

import android.os.Process
import androidx.annotation.Keep
import io.coreflow.shizuku.ICoreFlowShellService
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Runs inside the Shizuku / AxManager privileged server process (typically UID 2000 shell).
 * Output is drained asynchronously so a silent/stalled child cannot bypass the execution deadline.
 */
@Keep
class CoreFlowShellUserService : ICoreFlowShellService.Stub() {

    override fun exec(command: String?): String {
        if (command.isNullOrBlank() || command.length > 16_384) {
            return "ERR:INVALID_CMD"
        }
        return try {
            val proc = ProcessBuilder("/system/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val output = StringBuilder(4096)
            val reader = thread(name = "coreflow-shell-output", isDaemon = true) {
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { stream ->
                        val buffer = CharArray(2048)
                        var retained = 0
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            if (retained < MAX_OUTPUT_CHARS) {
                                val keep = minOf(count, MAX_OUTPUT_CHARS - retained)
                                synchronized(output) { output.append(buffer, 0, keep) }
                                retained += keep
                            }
                            // Keep draining after the retention cap to prevent pipe back-pressure.
                        }
                    }
                }
            }

            val finished = proc.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroy()
                if (!proc.waitFor(250L, TimeUnit.MILLISECONDS)) proc.destroyForcibly()
                proc.waitFor(500L, TimeUnit.MILLISECONDS)
                runCatching { proc.inputStream.close() }
                reader.join(500L)
                val captured = synchronized(output) { output.toString() }
                return "ERR:TIMEOUT\n$captured"
            }

            reader.join(1000L)
            if (reader.isAlive) {
                runCatching { proc.inputStream.close() }
                reader.interrupt()
            }
            val captured = synchronized(output) { output.toString() }
            "EXIT:${proc.exitValue()}\n$captured"
        } catch (t: Throwable) {
            "ERR:${t.javaClass.simpleName}:${t.message}"
        }
    }

    override fun getUid(): Int = Process.myUid()

    override fun destroy() {
        exitProcess(0)
    }

    companion object {
        private const val COMMAND_TIMEOUT_SECONDS = 8L
        private const val MAX_OUTPUT_CHARS = 196_608
    }
}
