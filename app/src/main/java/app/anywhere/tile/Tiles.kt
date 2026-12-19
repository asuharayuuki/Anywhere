package app.anywhere.tile

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import app.anywhere.core.state.Status
import kotlin.math.abs

enum class TileState { ON, OFF, ERROR, BUSY }

data class TileSnapshot(val state: TileState, val previous: TileState)

/**
 * What the tile shows. The tile never works out the state itself: the app writes it here
 * when the tile is tapped, the main screen opens, or the connection is changed in the app.
 */
object Tiles {
    /** A BUSY left behind by a killed process is shown as the state before it. */
    private const val BUSY_EXPIRY_MS = 60_000L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tile", Context.MODE_PRIVATE)

    fun read(ctx: Context): TileSnapshot {
        val p = prefs(ctx)
        val state = parse(p.getString("state", null))
        val previous = parse(p.getString("previous", null)).takeIf { it != TileState.BUSY } ?: TileState.OFF
        if (state == TileState.BUSY && abs(System.currentTimeMillis() - p.getLong("busy_at", 0)) > BUSY_EXPIRY_MS) {
            return TileSnapshot(previous, previous)
        }
        return TileSnapshot(state, previous)
    }

    fun map(status: Status): TileState? = when (status) {
        Status.Connected -> TileState.ON
        Status.Disconnected -> TileState.OFF
        Status.Busy -> TileState.BUSY
        is Status.Checking -> null
        else -> TileState.ERROR
    }

    fun push(ctx: Context, status: Status) {
        map(status)?.let { write(ctx, it) }
    }

    fun pushBusy(ctx: Context) = write(ctx, TileState.BUSY)

    private fun write(ctx: Context, state: TileState) {
        val current = read(ctx)
        val e = prefs(ctx).edit().putString("state", state.name)
        if (state == TileState.BUSY) {
            e.putString("previous", (if (current.state == TileState.BUSY) current.previous else current.state).name)
            e.putLong("busy_at", System.currentTimeMillis())
        }
        e.apply()
        try {
            TileService.requestListeningState(ctx, ComponentName(ctx, ProxyTileService::class.java))
        } catch (_: Exception) {
        }
        ProxyTileService.renderIfListening()
    }

    private fun parse(value: String?): TileState =
        value?.let { runCatching { TileState.valueOf(it) }.getOrNull() } ?: TileState.OFF
}
