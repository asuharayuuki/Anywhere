package app.anywhere.ui

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.anywhere.R
import app.anywhere.core.Messages
import app.anywhere.core.state.Controller
import app.anywhere.core.state.xrayRunning
import app.anywhere.core.xray.ConfigStore
import app.anywhere.core.xray.SaveResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * The open config file. Kept outside the composition so that unsaved text survives the activity
 * being recreated (rotation, dark mode, language), and through the saved state also the process
 * being killed in the background, unless the text is too long for it.
 */
class EditorState(handle: SavedStateHandle) : ViewModel() {
    private companion object {
        const val DRAFT = "draft"
        const val HISTORY_LIMIT = 200
        const val HISTORY_GAP_MS = 600L

        /** The saved state goes through Binder, where about 1 MB for everything is a crash. */
        const val DRAFT_LIMIT = 100_000
    }

    /** The text on disk; null until loaded. */
    var saved by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var value by mutableStateOf(TextFieldValue(""))
        private set
    var working by mutableStateOf(false)
        private set
    var offerReconnect by mutableStateOf(false)
    private val history = mutableStateListOf<TextFieldValue>()
    private var lastPush = 0L
    private var job: Job? = null

    val dirty: Boolean get() = saved != null && value.text != saved
    val canUndo: Boolean get() = history.isNotEmpty()

    init {
        handle.get<Bundle>(DRAFT)?.getString("saved")?.let {
            saved = it
            value = TextFieldValue(handle.get<Bundle>(DRAFT)?.getString("text").orEmpty())
        }
        handle.setSavedStateProvider(DRAFT) {
            Bundle().apply {
                val old = saved
                if (old != null && dirty && old.length + value.text.length <= DRAFT_LIMIT) {
                    putString("saved", old)
                    putString("text", value.text)
                }
            }
        }
    }

    /** Loads the file, unless it is already open. */
    fun open() {
        if (saved != null || job?.isActive == true) return
        failed = false
        job = viewModelScope.launch {
            val text = ConfigStore.load()
            ensureActive()
            if (text == null) {
                failed = true
            } else {
                saved = text
                value = TextFieldValue(text)
            }
        }
    }

    /** Forgets the text. A save that is already writing still completes. */
    fun close() {
        job?.cancel()
        job = null
        saved = null
        failed = false
        value = TextFieldValue("")
        working = false
        offerReconnect = false
        history.clear()
        lastPush = 0L
    }

    fun edit(new: TextFieldValue) {
        if (new.text != value.text) {
            val now = System.currentTimeMillis()
            if (now - lastPush > HISTORY_GAP_MS) pushHistory()
            lastPush = now
        }
        value = new
    }

    fun replaceText(text: String) {
        pushHistory()
        value = TextFieldValue(text)
    }

    fun undo() {
        value = history.removeAt(history.lastIndex)
    }

    private fun pushHistory() {
        history.add(value)
        if (history.size > HISTORY_LIMIT) history.removeAt(0)
    }

    fun check(commit: Boolean) {
        val text = value.text
        working = true
        job = viewModelScope.launch {
            val r = ConfigStore.check(text, commit)
            ensureActive()
            when (r) {
                is SaveResult.Ok -> {
                    if (commit) saved = text
                    Messages.post(
                        when {
                            !r.tested -> R.string.msg_test_skipped
                            commit -> R.string.msg_saved
                            else -> R.string.msg_config_ok
                        },
                    )
                    if (r.nonLoopback) Messages.post(R.string.msg_config_non_loopback)
                    if (commit && Controller.status.value.xrayRunning) offerReconnect = true
                }
                is SaveResult.Fail -> Messages.post(r.msg)
            }
            working = false
        }
    }
}
