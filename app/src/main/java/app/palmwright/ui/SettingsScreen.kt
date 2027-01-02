package app.palmwright.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.palmwright.App
import app.palmwright.BuildConfig
import app.palmwright.api.get
import app.palmwright.api.list
import app.palmwright.api.text
import app.palmwright.data.Remote
import app.palmwright.data.Settings
import app.palmwright.data.parse
import app.palmwright.run.Fetch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

@Composable
fun SettingsScreen(app: App, onBack: () -> Unit, onShell: () -> Unit) {
    val c = colors
    val s = app.settings
    val e = app.store.engine
    var sheet by remember { mutableStateOf<String?>(null) }
    var size by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { size = withContext(Dispatchers.IO) { listOf(app.linux.root, app.linux.home).sumOf { d -> d.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }.filter { it.isFile && !java.nio.file.Files.isSymbolicLink(it.toPath()) }.sumOf { it.length() } } } }
    Column(Modifier.fillMaxSize().background(c.screen).statusBarsPadding()) {
        Bar(start = { IconButton(Icons.ArrowLeft, "Back", onTap = onBack) }, middle = { Text("Settings", style = Type.heading) })
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).widthIn(max = 720.dp).padding(bottom = 30.dp)) {
            Group("Model") {
                val phone = !s.useRemote || s.remote == null
                val none = app.engine.shelf != null && app.engine.models.isEmpty()
                for (m in s.own.filter { it != s.phone }) { Item("${m.name} on this ${s.device}", icon = Icons.Cpu, detail = m.note, onTap = { s.phone = m; s.useRemote = false; app.server.restart() }); Line() }
                if (!none) Item("${s.phone.name} on this ${s.device}", icon = Icons.Cpu, detail = if (e.on) "Loads when you write. Chats up to ${"%,d".format(e.context ?: app.engine.room)} tokens" else "The engine is not running", detailColor = if (e.on) c.good else c.faint, onTap = { if (phone) sheet = "engine" else s.useRemote = false }) { if (phone) Icon(Icons.Check, 18.dp, c.accent) else Icon(Icons.ChevronRight, 16.dp, c.faint) }
                app.engine.shelf?.let { shelf ->
                    if (!none) Line()
                    val f = shelf.offers.firstNotNullOfOrNull { o -> (shelf.fetches[o.file] as? Fetch.Running)?.let { o to it.done } }
                    Item(if (none) "Get a model for this ${s.device}" else "Models", icon = Icons.Download, detail = f?.let { (o, done) -> "Getting ${o.ref.name}, ${100 * done / o.bytes}%" } ?: "${shelf.offers.size} run on this ${s.device}", detailColor = if (f != null) c.accent else c.faint, onTap = { sheet = "models" }) { Icon(Icons.ChevronRight, 16.dp, c.faint) }
                }
                Line()
                Item(s.remote?.name ?: "Model on another computer", icon = Icons.Server, detail = s.remote?.url ?: "Any server with an OpenAI-compatible API", onTap = { if (s.remote == null || !phone) sheet = "remote" else s.useRemote = true }) { if (!phone) Icon(Icons.Check, 18.dp, c.accent) else Icon(Icons.ChevronRight, 16.dp, c.faint) }
            }
            Group("Other apps") {
                Item("Let other apps use the model", icon = Icons.Link, detail = app.shareWhy ?: if (s.share) "At 127.0.0.1:${Settings.SHARED}, with a key" else "On this ${s.device}, through the usual chat API", detailColor = if (app.shareWhy != null) c.bad else if (s.share) c.good else c.faint, onTap = { sheet = "share" }) { Icon(Icons.ChevronRight, 16.dp, c.faint) }
            }
            Group("Agent") {
                Item("Ask first", icon = Icons.ShieldCheck, detail = "New threads ask before they run commands or change files", onTap = { s.ask = !s.ask }) { Toggle(s.ask) }
                Line()
                Item("Think", icon = Icons.Brain, detail = "New threads think before they answer. Slower, and better at hard problems", onTap = { s.think = !s.think }) { Toggle(s.think) }
                Line()
                Item("Web search", icon = Icons.Globe, detail = if (s.exaKey.isBlank()) "Exa, without an account" else "Exa, with your key", onTap = { sheet = "exa" }) { Icon(Icons.ChevronRight, 16.dp, c.faint) }
                Line()
                Item("Tell me when it is done", icon = Icons.MessageSquare, detail = "A notification when the app is not open", onTap = { s.notify = !s.notify }) { Toggle(s.notify) }
            }
            Group("Look") {
                Row(Modifier.padding(10.dp), Arrangement.spacedBy(8.dp)) {
                    for ((a, icon) in listOf(Appearance.System to Icons.SunMoon, Appearance.Light to Icons.Sun, Appearance.Dark to Icons.Moon)) {
                        val on = s.appearance == a
                        Column(Modifier.weight(1f).tap(RoundedCornerShape(12.dp), back = if (on) c.accentBack else c.raised) { s.appearance = a }.padding(vertical = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { Icon(icon, 19.dp, if (on) c.accent else c.soft); Text(if (a == Appearance.System) "Android" else a.label, style = Type.label, color = if (on) c.accent else c.soft) }
                    }
                }
            }
            Group("Linux") {
                Item("Terminal", icon = Icons.Terminal, detail = "Alpine Linux 3.25. Install more with apk add", onTap = onShell) { Icon(Icons.ChevronRight, 16.dp, c.faint) }
                Line()
                Item("Storage", icon = Icons.Layers, detail = size?.let { "%.0f MB for the system and your projects".format(it / 1e6) } ?: "Counting")
                Line()
                Item("Start the agent again", icon = Icons.RefreshCw, detail = "Your threads stay", onTap = { app.server.restart() })
            }
            Group("About") {
                Item("Palmwright ${BuildConfig.VERSION_NAME}", icon = Icons.Info, detail = "opencode 2.6.7 inside", onTap = { sheet = "about" }) { Icon(Icons.ChevronRight, 16.dp, c.faint) }
            }
        }
    }
    when (sheet) {
        "engine" -> Sheet({ sheet = null }, "The engine on this ${s.device}", true) {
            val own = app.engine.here
            var at by remember { mutableStateOf(if (own && s.engine == Settings.ENGINE) "" else s.engine) }
            Column(Modifier.imePadding().padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
                Text((if (own) "${s.phone.name} runs on the ${s.device}'s ${app.engine.part(s.phone)}, inside this app. It loads when you start to write." else "${s.phone.name} runs on the ${s.device}'s AI chip in a program of its own, and this app talks to it at the address below.") +
                    " ${app.engine.about(s.phone)} It leaves ten minutes after the last question, or 45 seconds after you go to another app, unless an agent is still working.", style = Type.small, color = c.soft)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) { Dot(if (e.on) c.good else c.warn, 8.dp); Text(if (e.on) "Connected to ${e.model}" else (e.why ?: "Not connected"), style = Type.small) }
                if (own) Text("To use an engine elsewhere, enter its address. Leave it empty for the one in this app.", style = Type.small, color = c.faint)
                Input(at, { at = it.trim() }, if (own) "This app's own" else Settings.ENGINE, style = Type.mono)
                Button("Save", Modifier.fillMaxWidth(), enabled = (own && at.isEmpty()) || Regex("^[\\w.-]+:\\d+$").matches(at)) { s.engine = at.ifEmpty { Settings.ENGINE }; sheet = null; app.server.restart() }
            }
        }
        "models" -> ModelsSheet(app) { sheet = null }
        "remote" -> RemoteSheet(app) { sheet = null }
        "share" -> Sheet({ sheet = null }, "Let other apps use the model", true) {
            Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
                Text("Any app on this ${s.device} that speaks OpenAI's chat API can then use ${s.phone.name}, if you give it this address and key. Nobody can reach it from outside. One question is answered at a time, and a notification stays while this is on.", style = Type.small, color = c.soft)
                for ((what, value) in listOf("Address" to "http://127.0.0.1:${Settings.SHARED}/v1", "Key" to s.shareKey)) {
                    Text(what, style = Type.label, color = c.faint)
                    Row(Modifier.fillMaxWidth().background(c.raised, RoundedCornerShape(14.dp)).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(value, Modifier.weight(1f), Type.mono, lines = 1)
                        IconButton(Icons.Copy, "Copy the ${what.lowercase()}") { app.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(what, value).apply { if (what == "Key") description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) } }) }
                    }
                }
                app.shareWhy?.let { Text(it, style = Type.small, color = c.bad) }
                Button(if (s.share) "Turn off" else "Turn on", Modifier.fillMaxWidth(), if (s.share) Tone.Bad else Tone.Main) { s.share = !s.share; app.share() }
            }
        }
        "exa" -> Sheet({ sheet = null }, "Web search with Exa", true) {
            var key by remember { mutableStateOf(s.exaKey) }
            Column(Modifier.imePadding().padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
                Text("Exa answers a limited number of searches without a key. With a key of your own the limit is that of your account.", style = Type.small, color = c.soft)
                Input(key, { key = it.trim() }, "Exa API key", style = Type.mono, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password))
                Button("Save", Modifier.fillMaxWidth()) { s.exaKey = key; sheet = null; app.server.restart() }
            }
        }
        "about" -> Sheet({ sheet = null }, "Made with") {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
                for ((name, what) in MADE_WITH) Column { Text(name, style = Type.item); Text(what, style = Type.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = c.faint) }
            }
        }
    }
}

private val MADE_WITH = listOf(
    "llama.cpp" to "Runs the model on a Snapdragon. MIT licence", "opencode" to "The agent and its tools. MIT licence", "Bun" to "Runs opencode on Android. MIT licence", "Alpine Linux" to "The system in which commands run. Various free licences",
    "RaTeX" to "Draws the formulas, with KaTeX's fonts. MIT licence, fonts OFL",
    "proot" to "Lets it run without root. GPL 2", "Termux" to "The terminal and the Android build of proot. Apache 2.0 and GPL", "Qwen4 and LFM3" to "The models. Apache 2.0, and Liquid AI's own licence",
    "T3 Code" to "The look of this app follows it. MIT licence", "DM Sans and JetBrains Mono" to "The typefaces. Open Font License", "Lucide" to "The icons. ISC licence", "Jetpack Compose, OkHttp, commonmark-java" to "Apache 2.0 and BSD licences",
)

@Composable
private fun RemoteSheet(app: App, onClose: () -> Unit) = Sheet(onClose, "A model on another computer", true) {
    val c = colors
    val old = app.settings.remote
    var url by remember { mutableStateOf(old?.url ?: "") }
    var key by remember { mutableStateOf(old?.key ?: "") }
    var model by remember { mutableStateOf(old?.model ?: "") }
    var context by remember { mutableStateOf((old?.context ?: 32768).toString()) }
    var found by remember { mutableStateOf(emptyList<String>()) }
    var part by remember { mutableStateOf("") }
    var why by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp)) {
        Text("llama.cpp, Ollama, vLLM, LM Studio and most services speak this API.", style = Type.small, color = c.soft)
        Input(url, { url = it.trim() }, "http://192.168.1.20:8080/v1", style = Type.mono, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
        Input(key, { key = it.trim() }, "Key, if it needs one", style = Type.mono, keyboard = KeyboardOptions(keyboardType = KeyboardType.Password))
        Button(if (busy) "Looking" else "Find models", Modifier.fillMaxWidth(), Tone.Plain, Icons.Search, enabled = url.startsWith("http") && !busy) {
            busy = true
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { (URL(url.trimEnd('/') + "/models").openConnection() as HttpURLConnection).run { connectTimeout = 5000; readTimeout = 8000; if (key.isNotEmpty()) setRequestProperty("Authorization", "Bearer $key"); check(responseCode == 200) { "It answered $responseCode" }; parse(inputStream.reader().readText())["data"].list.mapNotNull { it["id"].text } } } }
                    .onSuccess { found = it; why = if (it.isEmpty()) "It lists no models" else null; if (model.isEmpty()) model = it.firstOrNull().orEmpty() }.onFailure { why = "Not reached. ${it.message}" }
                busy = false
            }
        }
        why?.let { Text(it, style = Type.small, color = c.bad) }
        if (found.size > 30) Input(part, { part = it.trim() }, "Part of a name, to search ${found.size} models", style = Type.mono)
        found.filter { it.contains(part, ignoreCase = true) }.take(30).forEach { m -> Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(12.dp), back = if (m == model) c.accentBack else c.card) { model = m }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { Text(m, Modifier.weight(1f), Type.mono, if (m == model) c.accent else c.text, 1); if (m == model) Icon(Icons.Check, 16.dp, c.accent) } }
        if (found.isEmpty()) Input(model, { model = it.trim() }, "Name of the model", style = Type.mono)
        Input(context, { context = it.filter(Char::isDigit) }, "Tokens it can hold", style = Type.mono, keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
        Button("Use this model", Modifier.fillMaxWidth(), enabled = url.startsWith("http") && model.isNotEmpty()) { app.settings.remote = Remote(url, key, model, context.toIntOrNull()?.coerceAtLeast(4096) ?: 32768); app.settings.useRemote = true; onClose(); app.server.restart() }
        if (old != null) Button("Remove", Modifier.fillMaxWidth(), Tone.Bad) { app.settings.remote = null; app.settings.useRemote = false; onClose(); app.server.restart() }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp), Type.label, colors.faint)
    Card(Modifier.fillMaxWidth(), content = content)
}
