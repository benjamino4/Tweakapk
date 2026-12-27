package dev.tuner.app.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings Tile showing dirty key count and restoring all keys to stock on tap.
 */
class ResetTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        AppGraph.init(this)
        val dirty = runCatching { AppGraph.registryRepository.dirtyKeys.value.size }.getOrDefault(0)
        renderTile(dirty)
    }

    override fun onClick() {
        super.onClick()
        AppGraph.init(this)
        scope.launch {
            AppGraph.boostEngine.restoreAll()
            AppGraph.updateSystemStatus {
                it.copy(activeProfile = "NONE", lastCommandStatus = "RESTORE_ALL")
            }
            renderTile(0)
        }
    }

    private fun renderTile(dirtyCount: Int) {
        val tile = qsTile ?: return
        tile.label = "Reset Tweaks"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = "Dirty: $dirtyCount"
        }
        tile.state = Tile.STATE_ACTIVE
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
