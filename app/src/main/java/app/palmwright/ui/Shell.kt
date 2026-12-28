package app.palmwright.ui

import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import app.palmwright.App
import app.palmwright.R
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.terminal.TextStyle
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient

/** The terminals stay open when their screen is closed, one for each folder. */
object Shells {
    class Open(val session: TerminalSession, val client: Client)
    private val open = HashMap<String, Open>()

    class Client : TerminalSessionClient {
        var view: TerminalView? = null
        var onEnd: () -> Unit = {}
        override fun onTextChanged(s: TerminalSession) { view?.onScreenUpdated() }
        override fun onTitleChanged(s: TerminalSession) {}
        override fun onSessionFinished(s: TerminalSession) = onEnd()
        override fun onCopyTextToClipboard(s: TerminalSession, text: String) { view?.context?.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Palmwright", text)) }
        override fun onPasteTextFromClipboard(s: TerminalSession?) { view?.context?.getSystemService(android.content.ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.let { s?.emulator?.paste(it.toString()) } }
        override fun onBell(s: TerminalSession) {}
        override fun onColorsChanged(s: TerminalSession) {}
        override fun onTerminalCursorStateChange(state: Boolean) {}
        override fun getTerminalCursorStyle() = TerminalEmulator.TERMINAL_CURSOR_STYLE_BAR
        override fun logError(t: String?, m: String?) {}
        override fun logWarn(t: String?, m: String?) {}
        override fun logInfo(t: String?, m: String?) {}
        override fun logDebug(t: String?, m: String?) {}
        override fun logVerbose(t: String?, m: String?) {}
        override fun logStackTraceWithMessage(t: String?, m: String?, e: Exception?) {}
        override fun logStackTrace(t: String?, e: Exception?) {}
    }

    fun at(app: App, folder: String): Open = open[folder]?.takeIf { it.session.isRunning || it.session.pid == 0 } ?: run {
        val where = app.linux.outside(folder).apply { mkdirs() }
        val command = app.linux.command("/bin/bash", "-l")
        val client = Client()
        val env = app.linux.environment(mapOf("TERM" to "xterm-256color", "COLORTERM" to "truecolor")).map { "${it.key}=${it.value}" }.toTypedArray()
        Open(TerminalSession(command[0], where.path, command.toTypedArray(), env, 4000, client), client).also { open[folder] = it }
    }
    fun forget(folder: String) { open.remove(folder)?.session?.finishIfRunning() }
}

@Composable
fun ShellScreen(app: App, folder: String, onBack: () -> Unit) {
    val c = colors
    var turn by remember { mutableStateOf(0) }
    val shell = remember(folder, turn) { Shells.at(app, folder) }
    var control by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val size = with(LocalDensity.current) { Type.mono.fontSize.toPx() }.toInt()
    shell.client.onEnd = { Shells.forget(folder); onBack() }
    Column(Modifier.fillMaxSize().background(c.screen).statusBarsPadding().imePadding()) {
        Bar(start = { IconButton(Icons.ArrowLeft, "Back", onTap = onBack) }, middle = { Text("Terminal", style = Type.heading); Text(folder.replaceFirst("/root", "~"), style = Type.tiny, color = c.faint, lines = 1) }, end = { IconButton(Icons.RotateCcw, "New terminal", color = c.soft, size = 18.dp) { shell.client.onEnd = {}; Shells.forget(folder); ++turn } })
        androidx.compose.runtime.key(shell) {
            AndroidView({ ctx ->
                TerminalView(ctx, null).apply {
                    setTextSize(size); setTypeface(ResourcesCompat.getFont(ctx, R.font.mono_regular) ?: Typeface.MONOSPACE)
                    isFocusable = true; isFocusableInTouchMode = true
                    shell.client.view = this
                    setTerminalViewClient(object : TerminalViewClient {
                        override fun onScale(scale: Float) = 1f
                        override fun onSingleTapUp(e: MotionEvent) { requestFocus(); ctx.getSystemService(InputMethodManager::class.java).showSoftInput(this@apply, 0) }
                        override fun shouldBackButtonBeMappedToEscape() = false
                        override fun shouldEnforceCharBasedInput() = true
                        override fun shouldUseCtrlSpaceWorkaround() = false
                        override fun isTerminalViewSelected() = true
                        override fun copyModeChanged(copyMode: Boolean) {}
                        override fun onKeyDown(keyCode: Int, e: KeyEvent, s: TerminalSession) = false
                        override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
                        override fun onLongPress(event: MotionEvent) = false
                        override fun readControlKey() = control.also { control = false }
                        override fun readAltKey() = false
                        override fun readShiftKey() = false
                        override fun readFnKey() = false
                        override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, s: TerminalSession) = false
                        override fun onEmulatorSet() {
                            shell.session.emulator?.mColors?.mCurrentColors?.let { k -> k[TextStyle.COLOR_INDEX_FOREGROUND] = c.text.toArgb(); k[TextStyle.COLOR_INDEX_BACKGROUND] = c.screen.toArgb(); k[TextStyle.COLOR_INDEX_CURSOR] = c.accent.toArgb() }
                        }
                        override fun logError(t: String?, m: String?) {}
                        override fun logWarn(t: String?, m: String?) {}
                        override fun logInfo(t: String?, m: String?) {}
                        override fun logDebug(t: String?, m: String?) {}
                        override fun logVerbose(t: String?, m: String?) {}
                        override fun logStackTraceWithMessage(t: String?, m: String?, e: Exception?) {}
                        override fun logStackTrace(t: String?, e: Exception?) {}
                    })
                    attachSession(shell.session)
                    post { requestFocus(); context.getSystemService(InputMethodManager::class.java).showSoftInput(this, 0) }
                }
            }, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp))
        }
        Row(Modifier.fillMaxWidth().background(c.card).navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp)) {
            fun key(code: Int) { shell.client.view?.onKeyDown(code, KeyEvent(KeyEvent.ACTION_DOWN, code)) }
            fun text(s: String) = shell.session.write(s)
            Key("esc") { text("\u001b") }
            Key("tab") { text("\t") }
            Key("ctrl", control) { control = !control }
            Key("↑") { key(KeyEvent.KEYCODE_DPAD_UP) }
            Key("↓") { key(KeyEvent.KEYCODE_DPAD_DOWN) }
            Key("←") { key(KeyEvent.KEYCODE_DPAD_LEFT) }
            Key("→") { key(KeyEvent.KEYCODE_DPAD_RIGHT) }
            for (s in listOf("/", "-", "|", "~", "$", "&", ">", "*")) Key(s) { text(s) }
        }
    }
}

@Composable
private fun Key(text: String, on: Boolean = false, onTap: () -> Unit) = Box(Modifier.height(38.dp).widthIn(min = 42.dp).tap(RoundedCornerShape(10.dp), back = if (on) colors.action else colors.raised, scale = 0.94f, onTap = onTap).padding(horizontal = 11.dp), Alignment.Center) { Text(text, style = Type.mono, color = if (on) colors.onAction else colors.text) }
