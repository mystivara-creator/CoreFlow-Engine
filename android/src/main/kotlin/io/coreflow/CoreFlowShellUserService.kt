package io.coreflow

import android.os.Process
import androidx.annotation.Keep
import io.coreflow.shizuku.ICoreFlowShellService
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs inside the Shizuku / AxManager privileged server process (typically UID 2000 shell).
 * Strictly bounds command execution time and output size to prevent binder stalls.
 */
@Keep
class CoreFlowShellUserService : ICoreFlowShellService.Stub() {

    override fun exec(command: String?): String {
        if (command.isNullOrBlank() || command.length > 16_384) {
            return "ERR:INVALID_CMD"
        }
        return try {
            val pb = ProcessBuilder("/system/bin/sh", "-c", command)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val sb = StringBuilder(4096)
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                val buf = CharArray(2048)
                var total = 0
                while (total < MAX_OUTPUT_CHARS) {
                    val n = reader.read(buf, 0, minOf(buf.size, MAX_OUTPUT_CHARS - total))
                    if (n <= 0) break
                    sb.append(buf, 0, n)
                    total += n
                }
            }
            val finished = proc.waitFor(8L, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return "ERR:TIMEOUT\n$sb"
            }
            val code = proc.exitValue()
            "EXIT:$code\n$sb"
        } catch (t: Throwable) {
            "ERR:${t.javaClass.simpleName}:${t.message}"
        }
    }

    override fun getUid(): Int = Process.myUid()

    override fun destroy() {
        exitProcess(0)
    }

    companion object {
        private const val MAX_OUTPUT_CHARS = 196_608
    }
}
