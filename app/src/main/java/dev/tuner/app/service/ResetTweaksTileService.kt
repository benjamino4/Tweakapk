package dev.tuner.app.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.tuner.app.di.AppGraph
import kotlinx.coroutines.launch

/**
 * Quick Settings Tile: "Reset Tweaks" — restores all dirty keys to stock snapshot.
 */
class ResetTweaksTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        AppGraph.ioScope.launch {
            AppGraph.registryRepository.restoreAll()
            AppGraph.updateSystemStatus {
                it.copy(activeProfile = "NONE", lastCommandStatus = "TILE_RESET")
            }
            updateTileState()
        }
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val dirtyCount = runCatching { AppGraph.registryRepository.dirtyKeys.value.size }.getOrDefault(0)
        tile.label = "Reset Tweaks"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (dirtyCount == 0) "Clean" else "$dirtyCount dirty"
        }
        tile.state = if (dirtyCount > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
