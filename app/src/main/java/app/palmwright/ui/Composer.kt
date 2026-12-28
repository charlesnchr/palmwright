package app.palmwright.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.palmwright.App
import app.palmwright.api.get
import app.palmwright.api.list
import app.palmwright.api.text
import app.palmwright.data.Ask
import app.palmwright.data.Draft
import app.palmwright.data.Question
import app.palmwright.data.Store
import app.palmwright.data.Thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun Composer(app: App, thread: Thread?, folder: String, draft: Draft, onDraft: (Draft) -> Unit, start: String, onSend: (String) -> Unit) {
    val c = colors
    var text by rememberSaveable(thread?.id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    val now = thread?.let { t -> Draft(t.agent, t.variant != null, t.ask, app.settings.models.run { firstOrNull { it.provider == t.provider && it.id == t.model } ?: firstOrNull { it.provider == t.provider } } ?: draft.model) } ?: draft
    fun change(d: Draft) {
        if (thread == null) onDraft(d) else {
            if (d.agent != now.agent) app.store.agent(thread, d.agent)
            if (d.think != now.think || d.model != now.model) d.model?.let { app.store.model(thread, it, d.think) }
            if (d.ask != now.ask) app.store.access(thread, d.ask)
        }
        app.settings.think = d.think; app.settings.ask = d.ask
    }
    val running = thread?.running == true
    LaunchedEffect(text.text, now.model) { now.model?.let { if (text.text.isNotEmpty() && it.provider != "server") app.store.wake(it.id) } }
    val haptic = LocalHapticFeedback.current
    var found by remember { mutableStateOf(emptyList<String>()) }
    val asked = Regex("""(?:^|\s)@([\w./-]*)$""").find(text.text.take(text.selection.end))?.groupValues?.get(1)
    LaunchedEffect(asked, folder) { found = if (asked == null) emptyList() else { delay(60); withContext(Dispatchers.IO) { files(app, folder, asked) } } }
    fun mention(path: String) { val end = text.selection.end; val at = text.text.lastIndexOf('@', end - 1); val s = text.text.take(at) + "@$path "; text = TextFieldValue(s + text.text.drop(end), TextRange(s.length)) }
    val context = LocalContext.current
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        app.store.act("The file was not copied") {
            val names = withContext(Dispatchers.IO) { uris.map { copy(context, it, app.linux.outside(folder)) } }
            if (names.isNotEmpty()) { val s = (text.text.trimEnd() + " " + names.joinToString(" ") { "@$it" } + " ").trimStart(); text = TextFieldValue(s, TextRange(s.length)) }
        }
    }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(if (c.dark) Color(0xFF161617) else c.card).border(1.dp, c.edge, RoundedCornerShape(26.dp))) {
        if (found.isNotEmpty()) Column(Modifier.heightIn(max = 210.dp).verticalScroll(rememberScrollState()).padding(6.dp)) {
            found.forEach { f -> Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(12.dp), scale = 1f) { mention(f) }.padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Icon(if (f.endsWith("/")) Icons.Folder else Icons.FileText, 16.dp, c.faint); Text(f.trimEnd('/').substringAfterLast('/'), style = Type.small, lines = 1); Text(f.trimEnd('/').substringBeforeLast('/', ""), Modifier.weight(1f), Type.tiny, c.faint, 1) } }
        }
        BasicTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(max = 190.dp).padding(start = 18.dp, end = 18.dp, top = 15.dp, bottom = 6.dp), textStyle = Type.body.copy(color = c.text), cursorBrush = SolidColor(c.accent), keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)) { field ->
            Box { if (text.text.isEmpty()) Text(if (running) "Add something while it works" else if (thread == null) "What should we build?" else "Reply", color = c.faint, lines = 1); field() }
        }
        Row(Modifier.fillMaxWidth().padding(start = 7.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Plus, "Add files", color = c.soft, size = 20.dp, box = 38.dp) { add.launch(arrayOf("*/*")) }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
                Chip(Icons.Brain, if (now.think) "Think" else "Fast", now.think) { change(now.copy(think = !now.think)) }
                Chip(if (now.agent == "plan") Icons.Map else Icons.Hammer, if (now.agent == "plan") "Plan" else "Build", now.agent == "plan") { change(now.copy(agent = if (now.agent == "plan") "build" else "plan")) }
                Chip(if (now.ask) Icons.ShieldCheck else Icons.Zap, if (now.ask) "Ask first" else "Auto", now.ask) { change(now.copy(ask = !now.ask)) }
                val models = app.settings.models
                if (models.size > 1) Box {
                    var pick by remember { mutableStateOf(false) }
                    Chip(if (now.model?.provider == "server") Icons.Server else Icons.Smartphone, now.model?.name ?: "Model", false) { pick = true }
                    Menu(pick, { pick = false }) { models.forEach { m -> MenuItem(if (m.provider == "server") Icons.Server else Icons.Smartphone, m.name, on = m == now.model, detail = if (m.provider == "server") "Another computer" else m.note.ifEmpty { "On this ${app.settings.device}" }) { pick = false; app.settings.useRemote = m.provider == "server"; if (m.provider != "server") app.settings.phone = m; change(now.copy(model = m)) } } }
                }
            }
            val send = text.text.isNotBlank()
            AnimatedContent(running && !send, transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.7f)) togetherWith (fadeOut() + scaleOut(targetScale = 0.7f)) }, label = "send") { stop ->
                val on = stop || send
                Box(Modifier.size(38.dp).tap(CircleShape, on, if (on) c.action else c.raised, 0.88f, label = if (stop) "Stop" else "Send") {
                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    if (stop) thread?.let(app.store::stop) else { onSend(text.text.trim()); text = TextFieldValue("") }
                }, Alignment.Center) { if (stop) Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(c.onAction)) else Icon(Icons.ArrowUp, 20.dp, if (on) c.onAction else c.faint) }
            }
        }
    }
}

@Composable
private fun Chip(icon: ImageVector, text: String, on: Boolean, onTap: () -> Unit) {
    val c = colors
    Row(Modifier.height(34.dp).tap(CircleShape, back = if (on) c.accentBack else Color.Transparent, scale = 0.95f, onTap = onTap).padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Icon(icon, 15.dp, if (on) c.accent else c.soft); Text(text, style = Type.label, color = if (on) c.accent else c.soft, lines = 1)
    }
}

private fun files(app: App, folder: String, part: String): List<String> {
    val root = app.linux.outside(folder)
    return root.walkTopDown().onEnter { it == root || it.name !in SKIPPED && !it.name.startsWith(".") }.maxDepth(8).filter { it != root && !it.name.startsWith(".") }.take(4000)
        .map { it.relativeTo(root).path + if (it.isDirectory) "/" else "" }.filter { part.isEmpty() || it.contains(part, true) }
        .sortedBy { p -> (if (p.trimEnd('/').substringAfterLast('/').startsWith(part, true)) 0 else 1000) + p.length }.take(20).toList()
}
val SKIPPED = setOf("node_modules", "__pycache__", "target", "dist", "build", ".git", ".venv")

private fun copy(context: android.content.Context, uri: Uri, to: File): String {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }?.replace('/', '_') ?: "file"
    to.mkdirs()
    var file = File(to, name)
    var n = 2
    while (file.exists()) file = File(to, name.substringBeforeLast('.') + "-${n++}" + if ('.' in name) "." + name.substringAfterLast('.') else "")
    context.contentResolver.openInputStream(uri)!!.use { from -> file.outputStream().use(from::copyTo) }
    return file.name
}

@Composable
fun AskCard(ask: Ask, thread: Thread, store: Store) {
    val c = colors
    Card(Modifier.fillMaxWidth(), back = if (c.dark) Color(0xFF161617) else c.card, edge = c.edge, shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            val what = when (ask.action) { "shell", "bash" -> "Run this command?"; "edit", "write" -> "Change this file?"; "webfetch" -> "Open this page?"; "websearch" -> "Search the web?"; "external_directory" -> "Go outside the project?"; "read" -> "Read this file?"; else -> "Allow ${ask.action}?" }
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.ShieldAlert, 18.dp, c.warn); Text(what, style = Type.heading) }
            val changes = ask.metadata["files"].list.mapNotNull(app.palmwright.data.Change::of)
            if (changes.isNotEmpty()) Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { changes.forEach { f -> Changed(f.file, remember(f) { diff(f.patch) }) {} } }
            else {
                val text = ask.metadata["command"].text?.let { command(it, thread.folder) } ?: ask.resources.joinToString("\n") { short(it, thread.folder) }
                Box(Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(12.dp)).background(c.raised).verticalScroll(rememberScrollState()).padding(12.dp)) { Text(remember(text, c) { paint(text, if (ask.action == "shell") "sh" else "", c) }, style = Type.mono) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button("Allow", Modifier.weight(1f), small = true) { store.reply(ask, "once") }
                Button("Always", Modifier.weight(1f), Tone.Plain, small = true) { store.reply(ask, "always") }
                Button("No", Modifier.weight(1f), Tone.Bad, small = true) { store.reply(ask, "reject") }
            }
        }
    }
}

@Composable
fun QuestionCard(q: Question, store: Store) {
    val c = colors
    var at by remember(q.id) { mutableStateOf(0) }
    var given by remember(q.id) { mutableStateOf(emptyMap<String, List<String>>()) }
    var own by remember(q.id, at) { mutableStateOf("") }
    val f = q.fields.getOrNull(at) ?: return
    fun next(answers: Map<String, List<String>>) { given = answers; if (at < q.fields.size - 1) ++at else store.answer(q, answers) }
    Card(Modifier.fillMaxWidth(), back = if (c.dark) Color(0xFF161617) else c.card, edge = c.edge, shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.title + if (q.fields.size > 1) "  ${at + 1}/${q.fields.size}" else "", Modifier.weight(1f), Type.label, c.faint)
                IconButton(Icons.X, "Close", color = c.faint, size = 16.dp, box = 30.dp) { store.dismiss(q) }
            }
            f.description?.let { Text(it, Modifier.padding(bottom = 4.dp), Type.heading) }
            val chosen = given[f.key].orEmpty()
            for (o in f.choices) {
                val on = o.value in chosen
                Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(14.dp), back = if (on) c.accentBack else c.raised) { if (f.several) given = given + (f.key to if (on) chosen - o.value else chosen + o.value) else next(given + (f.key to listOf(o.value))) }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(o.label, style = Type.item, color = if (on) c.accent else c.text); o.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = Type.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = c.soft) } }
                    if (on) Icon(Icons.Check, 17.dp, c.accent)
                }
            }
            if (f.free) Input(own, { own = it }, if (f.choices.isEmpty()) "Your answer" else "Something else", style = Type.small)
            if (f.several || own.isNotBlank()) Button(if (at < q.fields.size - 1) "Next" else "Answer", Modifier.fillMaxWidth(), small = true, enabled = own.isNotBlank() || chosen.isNotEmpty()) { next(given + (f.key to if (f.several) chosen + listOfNotNull(own.trim().ifEmpty { null }) else listOf(own.trim()))) }
        }
    }
}

/** What a new thread starts with: where to work, and a few ideas. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Fresh(app: App, project: String, onProject: (String) -> Unit, modifier: Modifier, onIdea: (String) -> Unit) {
    val c = colors
    var pick by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("What shall we make?", style = Type.display)
        Row(Modifier.padding(top = 14.dp).tap(CircleShape, back = c.raised) { pick = true }.padding(start = 10.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Tile(project.substringAfterLast('/'), 20.dp); Text(project.substringAfterLast('/'), style = Type.item); Icon(Icons.ChevronDown, 15.dp, c.faint)
        }
        // With the keyboard open there is no room for the ideas, and whoever types has one.
        if (!WindowInsets.isImeVisible) Column(Modifier.padding(top = 30.dp).widthIn(max = 460.dp), Arrangement.spacedBy(8.dp)) {
            IDEAS.forEach { (icon, name, text) ->
                Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(16.dp), back = c.card) { onIdea(text) }.border(1.dp, c.line, RoundedCornerShape(16.dp)).padding(horizontal = 15.dp, vertical = 13.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Icon(icon, 18.dp, c.soft); Text(name, Modifier.weight(1f), Type.small.copy(fontSize = Type.item.fontSize)); Icon(Icons.ArrowUp, 15.dp, c.faint) }
            }
        }
    }
    if (pick) ProjectSheet(app, project, { pick = false }) { onProject(it); pick = false }
}

private val IDEAS = listOf(
    Triple(Icons.Gauge, "Measure this phone with a small Python script", "Write a small Python script that measures how fast this phone's processor is with one and with all cores, run it, and tell me what the numbers mean."),
    Triple(Icons.Globe, "Look something up and sum it up", "Search the web for the most important technology news of this week and sum up the three that matter most, with links."),
    Triple(Icons.FolderOpen, "Explain what is in this project", "Look at the files in this project and explain briefly what it does and how it is built."),
)
