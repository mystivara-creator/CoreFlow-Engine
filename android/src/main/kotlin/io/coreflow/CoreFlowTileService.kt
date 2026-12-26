package io.coreflow

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android Quick Settings Tile for CoreFlow Engine v6.2.0 (Zero-Profile Autonomous).
 * 1-tap toggle between Autonomous Engine and Paused (Stock OEM A/B Compare)
 * with live SoC temperature, thermal headroom, and regime subtitle.
 */
class CoreFlowTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var isPaused = false

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            CoreFlowManager.detectPrivilegeMode(applicationContext)
            val currentPaused = CoreFlowManager.getStatus().getOrNull()?.inspectionMode ?: isPaused
            val targetPaused = !currentPaused
            val res = CoreFlowManager.setPaused(targetPaused)
            if (res.isSuccess) {
                isPaused = targetPaused
                updateTileState()
            } else {
                val tile = qsTile ?: return@launch
                tile.subtitle = "Backend sync failed"
                tile.updateTile()
            }
        }
    }

    private fun updateTileState() {
        scope.launch {
            val privilege = CoreFlowManager.detectPrivilegeMode(applicationContext)
            if (privilege == CoreFlowManager.PrivilegeMode.SHIZUKU_AXMANAGER) {
                CoreFlowOverlayService.startAutonomous(applicationContext, intervalMs = 2500L)
            }
            val status = CoreFlowManager.getStatus().getOrNull()
            val tile = qsTile ?: return@launch
            val isRunning = status?.isRunning == true
            val temp = status?.socTempCelsius ?: -1f

            if (isRunning && status != null) {
                isPaused = status.inspectionMode
                tile.state = if (status.inspectionMode) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                tile.label = if (status.inspectionMode) "CoreFlow: Paused" else "CoreFlow Auto"
                tile.subtitle = when {
                    status.inspectionMode -> "Stock OEM (A/B)"
                    status.lowBatteryEco && temp > 0f ->
                        String.format(Locale.US, "Eco · %.1f°C · %d%%", temp, (status.capacityScale * 100).toInt())
                    temp > 0f ->
                        String.format(Locale.US, "%.1f°C · %d%%", temp, (status.capacityScale * 100).toInt())
                    else -> status.autonomousRegimeLabel(isIndonesian = false)
                }
            } else {
                isPaused = false
                tile.state = Tile.STATE_INACTIVE
                tile.label = "CoreFlow"
                tile.subtitle = "Stopped"
            }
            tile.updateTile()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
