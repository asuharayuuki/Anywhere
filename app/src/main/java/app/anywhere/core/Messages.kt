package app.anywhere.core

import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** A message resolved in the UI, so it follows the app's language. */
data class Msg(@StringRes val res: Int, val args: List<Any> = emptyList()) {
    constructor(@StringRes res: Int, vararg args: Any) : this(res, args.toList())
}

/** Snackbar messages. Dropped when no screen is showing (for example after a tile click). */
object Messages {
    private val _flow = MutableSharedFlow<Msg>(extraBufferCapacity = 16)
    val flow: SharedFlow<Msg> = _flow

    fun post(msg: Msg) {
        _flow.tryEmit(msg)
    }

    fun post(@StringRes res: Int, vararg args: Any) = post(Msg(res, args.toList()))
}
