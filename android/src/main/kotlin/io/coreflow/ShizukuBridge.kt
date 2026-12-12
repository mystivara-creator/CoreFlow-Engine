package io.coreflow

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import io.coreflow.shizuku.ICoreFlowShellService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/**
 * Unified Shizuku & AxManager 3.0+ bridge.
 *
 * AxManager 3.0+ exposes a Shizuku-compatible Binder protocol natively, so binding
 * through rikka.shizuku.Shizuku automatically works with BOTH Shizuku and AxManager
 * without any vendor lock-in.
 */
object ShizukuBridge {

    const val REQUEST_CODE_PERMISSION = 62401

    enum class ProviderKind(val displayName: String) {
        NONE("None"),
        SHIZUKU("Shizuku"),
        AXMANAGER("AxManager"),
        BOTH("Shizuku / AxManager"),
        COMPATIBLE("Shizuku-compatible provider"),
    }

    data class ShellOutput(
        val success: Boolean,
        val exitCode: Int,
        val output: String,
        val uid: Int = -1,
    )

    private val connectMutex = Mutex()

    @Volatile
    private var shellService: ICoreFlowShellService? = null

    @Volatile
    private var serviceUid: Int = -1

    @Volatile
    private var pendingConnect: CompletableDeferred<ICoreFlowShellService?>? = null

    @Volatile
    private var permissionCallback: ((Boolean) -> Unit)? = null

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQUEST_CODE_PERMISSION) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            permissionCallback?.invoke(granted)
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shellService = null
        serviceUid = -1
        pendingConnect?.complete(null)
        pendingConnect = null
    }

    private val serviceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, CoreFlowShellUserService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("coreflow_shizuku")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = if (binder != null && binder.pingBinder()) {
                ICoreFlowShellService.Stub.asInterface(binder)
            } else {
                null
            }
            shellService = svc
            serviceUid = runCatching { svc?.uid ?: -1 }.getOrDefault(-1)
            pendingConnect?.complete(svc)
            pendingConnect = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
            serviceUid = -1
        }
    }

    fun registerListeners(onPermissionResult: (Boolean) -> Unit) {
        permissionCallback = onPermissionResult
        runCatching {
            Shizuku.addRequestPermissionResultListener(permissionListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
        }
    }

    fun unregisterListeners() {
        permissionCallback = null
        runCatching {
            Shizuku.removeRequestPermissionResultListener(permissionListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
        }
    }

    fun detectProviderKind(context: Context): ProviderKind {
        val pm = context.packageManager
        val hasShizuku = isPackageInstalled(pm, "moe.shizuku.privileged.api")
        val hasAxManager = isPackageInstalled(pm, "com.fahrez182.axmanager") ||
            isPackageInstalled(pm, "io.github.fahrez182.axmanager") ||
            isPackageInstalled(pm, "com.axeron.manager")
        return when {
            hasShizuku && hasAxManager -> ProviderKind.BOTH
            hasAxManager -> ProviderKind.AXMANAGER
            hasShizuku -> ProviderKind.SHIZUKU
            isBinderAlive() -> ProviderKind.COMPATIBLE // Binder is live, provider package is not identified
            else -> ProviderKind.NONE
        }
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean =
        runCatching {
            pm.getPackageInfo(pkg, 0)
            true
        }.getOrDefault(false)

    fun isBinderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean {
        if (!isBinderAlive()) return false
        return runCatching {
            if (Shizuku.isPreV11()) {
                false
            } else {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }
        }.getOrDefault(false)
    }

    fun requestPermission(): Boolean {
        if (!isBinderAlive()) return false
        return runCatching {
            if (Shizuku.isPreV11()) {
                false
            } else {
                Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
                true
            }
        }.getOrDefault(false)
    }

    fun connectedUid(): Int = serviceUid

    suspend fun ensureConnected(): ICoreFlowShellService? = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext null
        val existing = shellService
        if (existing != null && runCatching { existing.asBinder().pingBinder() }.getOrDefault(false)) {
            return@withContext existing
        }
        connectMutex.withLock {
            val recheck = shellService
            if (recheck != null && runCatching { recheck.asBinder().pingBinder() }.getOrDefault(false)) {
                return@withLock recheck
            }
            val deferred = CompletableDeferred<ICoreFlowShellService?>()
            pendingConnect = deferred
            val bound = runCatching {
                Shizuku.bindUserService(serviceArgs, serviceConnection)
                true
            }.getOrDefault(false)
            if (!bound) {
                pendingConnect = null
                return@withLock null
            }
            val svc = withTimeoutOrNull(3500L) { deferred.await() }
            if (svc == null) {
                pendingConnect = null
            }
            svc
        }
    }

    suspend fun exec(command: String): ShellOutput = withContext(Dispatchers.IO) {
        val svc = ensureConnected()
            ?: return@withContext ShellOutput(false, -1, "Shizuku/AxManager service not connected")
        val uid = serviceUid
        if (uid != 2000) {
            shellService = null
            return@withContext ShellOutput(false, -1, "Refusing non-shell provider UID: $uid", uid)
        }
        val raw = runCatching { svc.exec(command) }.getOrElse { err ->
            shellService = null
            serviceUid = -1
            return@withContext ShellOutput(false, -1, err.message ?: "Binder call failed")
        }
        if (raw.startsWith("EXIT:")) {
            val nl = raw.indexOf('\n')
            val codeStr = if (nl >= 0) raw.substring(5, nl) else raw.substring(5)
            val exitCode = codeStr.trim().toIntOrNull() ?: -1
            val body = if (nl >= 0 && nl + 1 < raw.length) raw.substring(nl + 1) else ""
            ShellOutput(exitCode == 0, exitCode, body, serviceUid)
        } else {
            ShellOutput(false, -1, raw, serviceUid)
        }
    }

    fun disconnect() {
        runCatching {
            if (isBinderAlive()) {
                Shizuku.unbindUserService(serviceArgs, serviceConnection, true)
            }
        }
        shellService = null
        serviceUid = -1
    }
}
