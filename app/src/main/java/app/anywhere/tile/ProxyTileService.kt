package app.anywhere.tile

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.anywhere.App
import app.anywhere.R
import app.anywhere.core.state.Controller
import app.anywhere.core.state.Status
import app.anywhere.ui.MainActivity
import kotlinx.coroutines.launch

/**
 * Shows the state stored in [Tiles] and toggles on tap. No checks of its own, no polling,
 * no listeners: onStartListening only draws.
 */
class ProxyTileService : TileService() {
    companion object {
        @Volatile
        private var listening: ProxyTileService? = null

        fun renderIfListening() {
            listening?.render()
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        listening = this
        render()
    }

    override fun onStopListening() {
        if (listening === this) listening = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val shown = Tiles.read(this).state
        if (shown == TileState.BUSY) return
        if (isLocked) unlockAndRun { toggle(shown) } else toggle(shown)
    }

    /** Acts on what the tile shows. Both actions are safe to repeat, so a stale tile is harmless. */
    private fun toggle(shown: TileState) {
        Tiles.pushBusy(this)
        App.scope.launch {
            val result = if (shown == TileState.OFF) Controller.connect() else Controller.disconnect()
            if (result is Status.NoPermission || result is Status.NotInstalled) listening?.openApp()
        }
    }

    fun render() {
        val tile = qsTile ?: return
        val snap = Tiles.read(this)
        val shown = if (snap.state == TileState.BUSY) snap.previous else snap.state
        tile.label = getString(R.string.tile_label)
        tile.state = if (shown == TileState.ON) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.icon = Icon.createWithResource(
            this,
            when (snap.state) {
                TileState.ON -> R.drawable.ic_cloud
                TileState.OFF -> R.drawable.ic_cloud_off
                TileState.ERROR -> R.drawable.ic_cloud_alert
                TileState.BUSY -> R.drawable.ic_cloud_sync
            },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                when (snap.state) {
                    TileState.ON -> R.string.status_connected
                    TileState.OFF -> R.string.status_disconnected
                    TileState.ERROR -> R.string.tile_error
                    TileState.BUSY -> R.string.status_busy
                },
            )
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        } catch (_: Exception) {
        }
    }
}
