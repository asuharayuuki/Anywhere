package app.anywhere.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.anywhere.R
import app.anywhere.core.Messages
import app.anywhere.core.state.Controller
import app.anywhere.core.state.xrayRunning
import app.anywhere.core.xray.ConfigError
import app.anywhere.core.xray.ConfigInspector
import app.anywhere.core.xray.ConfigStore
import app.anywhere.core.xray.JsonText
import app.anywhere.core.xray.SaveResult
import kotlinx.coroutines.launch

private const val HISTORY_LIMIT = 200
private const val HISTORY_GAP_MS = 600L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditorScreen(snackbar: SnackbarHostState, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val status by Controller.status.collectAsStateWithLifecycle()
    var saved by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    val history = remember { mutableStateListOf<TextFieldValue>() }
    var lastPush by remember { mutableLongStateOf(0L) }
    var working by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var offerReconnect by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val text = ConfigStore.load()
        if (text == null) {
            failed = true
        } else {
            saved = text
            value = TextFieldValue(text)
        }
    }

    val dirty = saved != null && value.text != saved
    val close = { if (dirty) confirmDiscard = true else onClose() }
    BackHandler(onBack = close)

    fun pushHistory(old: TextFieldValue) {
        history.add(old)
        if (history.size > HISTORY_LIMIT) history.removeAt(0)
    }

    fun replaceText(text: String) {
        pushHistory(value)
        value = TextFieldValue(text)
    }

    fun runCheck(commit: Boolean) {
        val text = value.text
        working = true
        scope.launch {
            when (val r = ConfigStore.check(text, commit)) {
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

    Scaffold(
        containerColor = screenBackground,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.config_file), style = MaterialTheme.typography.titleLargeEmphasized) },
                navigationIcon = { BackButton(close) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = screenBackground, scrolledContainerColor = screenBackground),
                actions = {
                    val ready = saved != null && !working
                    IconButton(enabled = ready && history.isNotEmpty(), onClick = {
                        value = history.removeAt(history.lastIndex)
                    }) {
                        Icon(painterResource(R.drawable.ic_undo), contentDescription = stringResource(R.string.undo))
                    }
                    IconButton(enabled = ready, onClick = {
                        if (ConfigInspector.inspect(value.text).error == ConfigError.SYNTAX) {
                            Messages.post(R.string.msg_config_syntax)
                        } else {
                            val formatted = JsonText.format(value.text)
                            if (formatted == null) Messages.post(R.string.msg_format_comments)
                            else if (formatted != value.text) replaceText(formatted)
                        }
                    }) {
                        Icon(painterResource(R.drawable.ic_format), contentDescription = stringResource(R.string.format))
                    }
                    IconButton(enabled = ready, onClick = { runCheck(commit = false) }) {
                        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.validate))
                    }
                    IconButton(enabled = ready && dirty, onClick = { runCheck(commit = true) }) {
                        Icon(painterResource(R.drawable.ic_save), contentDescription = stringResource(R.string.save))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            when {
                failed -> Text(
                    stringResource(R.string.status_no_permission),
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.error,
                )
                saved == null -> LoadingIndicator(Modifier.align(Alignment.Center))
                else -> CodeSurface { CodeEditor(value) { new ->
                    if (new.text != value.text) {
                        val now = System.currentTimeMillis()
                        if (now - lastPush > HISTORY_GAP_MS) {
                            pushHistory(value)
                        }
                        lastPush = now
                    }
                    value = new
                } }
            }
            if (working) LinearWavyProgressIndicator(Modifier.align(Alignment.TopCenter).padding(horizontal = 16.dp))
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.discard_title)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (offerReconnect && status.xrayRunning) {
        AlertDialog(
            onDismissRequest = { offerReconnect = false },
            title = { Text(stringResource(R.string.reconnect_title)) },
            confirmButton = {
                TextButton(onClick = {
                    offerReconnect = false
                    scope.launch { Controller.reconnect() }
                }) { Text(stringResource(R.string.reconnect)) }
            },
            dismissButton = { TextButton(onClick = { offerReconnect = false }) { Text(stringResource(R.string.later)) } },
        )
    }
}

@Composable
private fun CodeSurface(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceBright,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
        content = content,
    )
}

@Composable
private fun CodeEditor(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = colors.onSurface)
    val lines = value.text.count { it == '\n' } + 1
    val highlighter = remember(colors) { JsonHighlighter(colors) }

    // No soft wrap (the text field sits in a horizontal scroll), so line numbers stay aligned.
    Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            text = (1..lines).joinToString("\n"),
            style = style.copy(color = colors.outline, textAlign = TextAlign.End),
            modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        )
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = style,
                cursorBrush = SolidColor(colors.primary),
                visualTransformation = highlighter,
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp, end = 16.dp),
            )
        }
    }
}

private class JsonHighlighter(private val colors: ColorScheme) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val src = text.text
        val styled = buildAnnotatedString {
            append(src)
            for (t in JsonText.tokens(src)) {
                val color = when (t.kind) {
                    JsonText.Kind.KEY -> colors.primary
                    JsonText.Kind.STRING -> colors.tertiary
                    JsonText.Kind.NUMBER, JsonText.Kind.LITERAL -> colors.secondary
                    JsonText.Kind.COMMENT -> colors.outline
                }
                addStyle(SpanStyle(color = color), t.start, t.end)
            }
        }
        return TransformedText(styled, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is JsonHighlighter && other.colors == colors

    override fun hashCode() = colors.hashCode()
}
