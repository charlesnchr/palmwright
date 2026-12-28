package app.palmwright.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.palmwright.App
import app.palmwright.data.Thread
import app.palmwright.run.ServerState
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar
import kotlin.math.roundToInt

@Composable
fun Home(app: App, onOpen: (String) -> Unit, onNew: (String?) -> Unit, onSettings: () -> Unit) {
    val c = colors
    val store = app.store
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    var only by rememberSaveable { mutableStateOf<String?>(null) }
    var old by rememberSaveable { mutableStateOf(false) }
    val threads = store.threads.values.filter { it.parent == null && it.archived == old }.filter { only == null || it.folder == only }.filter { t -> search.isNullOrBlank() || t.name.contains(search!!, true) || t.project.contains(search!!, true) }.sortedWith(compareByDescending<Thread> { it.running }.thenByDescending { it.updated })
    val projects = store.threads.values.filter { it.parent == null && !it.archived }.groupBy { it.folder }.entries.sortedByDescending { (_, t) -> t.maxOf { it.updated } }.map { it.key }

    Box(Modifier.fillMaxSize().background(c.screen)) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (old) { Text("Archive", style = Type.title); Spacer(Modifier.weight(1f)); IconButton(Icons.X, "Close the archive", color = c.soft) { old = false } }
                else {
                    Wordmark()
                    Spacer(Modifier.weight(1f))
                    EnginePill(app, onSettings)
                    IconButton(Icons.Search, "Search", color = c.soft) { search = if (search == null) "" else null }
                    Box {
                        var menu by remember { mutableStateOf(false) }
                        IconButton(Icons.EllipsisVertical, "More", color = c.soft) { menu = true }
                        Menu(menu, { menu = false }) { MenuItem(Icons.Settings, "Settings") { menu = false; onSettings() }; MenuItem(Icons.Archive, "Archive") { menu = false; old = true } }
                    }
                }
            }
            AnimatedVisibility(search != null) { Input(search.orEmpty(), { search = it }, "Search threads", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), icon = Icons.Search) }
            if (projects.size > 1 && !old) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 6.dp), Arrangement.spacedBy(7.dp)) {
                Filter("All", only == null) { only = null }
                projects.forEach { p -> Filter(p.substringAfterLast('/'), only == p, p) { only = if (only == p) null else p } }
            }
            when {
                app.server.state is ServerState.Failed -> Failed(app, (app.server.state as ServerState.Failed).why)
                threads.isEmpty() && store.listed -> Empty(app, old || !search.isNullOrBlank() || only != null)
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
                    var last = ""
                    for (t in threads) {
                        val day = if (t.running) "Now" else day(t.updated)
                        if (day != last) { last = day; item("day$day") { Text(day, Modifier.animateItem().padding(start = 20.dp, top = 16.dp, bottom = 4.dp), Type.tiny, c.faint) } }
                        item(t.id) { Swipe(if (old) Icons.ArchiveRestore else Icons.Archive, { store.archive(t, !old) }, Modifier.animateItem()) { ThreadRow(app, t) { onOpen(t.id) } } }
                    }
                }
            }
        }
        if (!old) Row(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp).shadow(18.dp, RoundedCornerShape(20.dp), spotColor = Color.Black.copy(alpha = 0.6f)).height(56.dp).tap(RoundedCornerShape(20.dp), back = c.action, scale = 0.95f) { onNew(only) }.padding(horizontal = 20.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) { Icon(Icons.SquarePen, 20.dp, c.onAction); Text("New thread", style = Type.heading, color = c.onAction) }
    }
}

@Composable
fun Wordmark() = Row(verticalAlignment = Alignment.Bottom) {
    Text("Palmwright", style = Type.title.copy(fontSize = Type.title.fontSize * 1.12f, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
    Box(Modifier.padding(start = 3.dp, bottom = 7.dp).size(6.dp).background(colors.accent))
}

@Composable
private fun EnginePill(app: App, onTap: () -> Unit) {
    val c = colors
    val e = app.store.engine
    val remote = app.settings.useRemote && app.settings.remote != null
    val busy = e.state != "idle"
    val (color, text) = when {
        app.server.state is ServerState.Starting || app.server.state is ServerState.Unpacking -> c.warn to "Starting"
        app.server.state is ServerState.Failed -> c.bad to "Stopped"
        remote -> c.accent to app.settings.model.name
        app.engine.shelf != null && app.engine.models.isEmpty() -> c.faint to "No model"
        !e.on -> c.faint to "No engine"
        busy -> c.accent to (e.rate?.takeIf { e.state == "writing" }?.let { "%.0f tokens/s".format(it) } ?: if (e.state == "loading") "Loading" else "Reading")
        else -> c.good to app.settings.model.name
    }
    Row(Modifier.height(32.dp).tap(CircleShape, back = c.raised, scale = 0.96f, onTap = onTap).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Dot(color, 7.dp, busy); Text(text, style = Type.tiny, color = c.soft, lines = 1) }
}

@Composable
private fun Filter(text: String, on: Boolean, project: String? = null, onTap: () -> Unit) {
    val c = colors
    Row(Modifier.height(34.dp).tap(CircleShape, back = if (on) c.action else c.raised, scale = 0.96f, onTap = onTap).padding(horizontal = 13.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { if (project != null && !on) Tile(text, 16.dp); Text(text, style = Type.label, color = if (on) c.onAction else c.soft, lines = 1) }
}

@Composable
private fun ThreadRow(app: App, t: Thread, onTap: () -> Unit) {
    val c = colors
    val waits = app.store.asks.any { it.thread == t.id } || app.store.questions.any { it.thread == t.id }
    Row(Modifier.fillMaxWidth().background(c.screen).tap(RoundedCornerShape(0.dp), scale = 1f, onTap = onTap).padding(horizontal = 20.dp, vertical = 11.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Tile(t.project, 34.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t.name, Modifier.weight(1f).shimmer(t.running && !waits), Type.item, if (t.unseen || t.running) c.text else c.text.copy(alpha = 0.92f), 1)
                Text(if (t.running) "" else ago(t.updated), style = Type.tiny, color = c.faint)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val (color, text) = when { waits -> c.warn to "Waiting for you"; t.running -> c.accent to "Working"; t.failed -> c.bad to "Stopped with an error"; t.unseen -> c.good to "Finished"; else -> null to "" }
                if (color != null) { Dot(color, 6.dp, t.running && !waits); Text("$text  ·", style = Type.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = color) }
                Text(t.project, style = Type.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = c.faint, lines = 1)
            }
        }
    }
}

/** Pull a row to the left to put it away. */
@Composable
private fun Swipe(icon: androidx.compose.ui.graphics.vector.ImageVector, onDone: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    val c = colors
    val at = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var ready by remember { mutableStateOf(false) }
    Box(modifier.background(if (at.value < -1f) (if (ready) c.accentBack else c.raised) else Color.Transparent).draggable(rememberDraggableState { d ->
        scope.launch { at.snapTo((at.value + d).coerceIn(-420f, 0f)) }
        val now = at.value < -230f
        if (now != ready) { ready = now; if (now) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }, Orientation.Horizontal, onDragStopped = { if (ready) { at.animateTo(-1600f); onDone() } else at.animateTo(0f); ready = false })) {
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 26.dp)) { if (at.value < -30f) Icon(icon, 20.dp, if (ready) c.accent else c.faint) }
        Box(Modifier.offset { IntOffset(at.value.roundToInt(), 0) }) { content() }
    }
}

@Composable
private fun Empty(app: App, filtered: Boolean) = Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, bottom = 130.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    Text(if (filtered) "Nothing here" else "No threads yet", style = Type.title)
    if (!filtered) Text("Your agent has a small Linux with git, Python and Node to itself, and the model runs on this device.", Modifier.padding(top = 8.dp), Type.small, colors.soft, align = androidx.compose.ui.text.style.TextAlign.Center)
    if (!filtered && app.engine.shelf != null && app.engine.models.isEmpty() && app.settings.remote == null) {
        var open by remember { mutableStateOf(false) }
        Button("Get a model", Modifier.padding(top = 18.dp), icon = Icons.Download) { open = true }
        if (open) ModelsSheet(app) { open = false }
    }
}

@Composable
private fun Failed(app: App, why: String) = Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(bottom = 130.dp), Arrangement.Center) {
    Icon(Icons.TriangleAlert, 26.dp, colors.bad)
    Text("The agent did not start", Modifier.padding(top = 12.dp), Type.title)
    Text(why, Modifier.padding(top = 8.dp, bottom = 16.dp), Type.monoSmall, colors.soft, 14)
    Button("Try again") { app.server.restart() }
}

fun ago(at: Long): String { val m = (System.currentTimeMillis() - at) / 60_000; return when { m < 1 -> "now"; m < 60 -> "${m}m"; m < 1440 -> "${m / 60}h"; m < 10_080 -> "${m / 1440}d"; else -> java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(at) } }
private fun day(at: Long): String {
    val today = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    return when { at >= today -> "Today"; at >= today - 86_400_000 -> "Yesterday"; at >= today - 6 * 86_400_000 -> "This week"; else -> "Earlier" }
}

/** Choose a project, make one, or fetch one with git. */
@Composable
fun ProjectSheet(app: App, now: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    val c = colors
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val all = remember { app.linux.projects.listFiles().orEmpty().filter { it.isDirectory }.sortedByDescending { it.lastModified() }.map { "/root/projects/${it.name}" } }
    Sheet(onClose, "Project", true) {
        val link = name.trim().let { it.startsWith("http") || it.startsWith("git@") || Regex("^[\\w.-]+/[\\w.-]+$").matches(it) }
        Column(Modifier.imePadding().padding(horizontal = 16.dp)) {
            Input(name, { name = it }, "New name, or a link to clone", icon = if (link) Icons.FolderGit2 else Icons.FolderPlus)
            if (name.isNotBlank()) Button(if (busy) "Cloning" else if (link) "Clone" else "Create", Modifier.fillMaxWidth().padding(top = 10.dp), enabled = !busy) {
                val made = name.trim().removeSuffix(".git").trimEnd('/').substringAfterLast('/').replace(Regex("[^\\w.-]+"), "-").trim('-', '.')
                if (made.isEmpty()) return@Button
                if (!link) { onPick("/root/projects/$made") }
                else { busy = true; app.store.act("The project was not cloned") { try { app.linux.clone(name.trim().let { if (it.startsWith("http") || it.startsWith("git@")) it else "https://github.com/$it" }, made); onPick("/root/projects/$made") } finally { busy = false } } }
            }
            Column(Modifier.padding(top = 10.dp).verticalScroll(rememberScrollState())) {
                (listOf("/root/projects/scratch") + all).distinct().forEach { p ->
                    Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(14.dp)) { onPick(p) }.padding(horizontal = 8.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Tile(p.substringAfterLast('/'), 30.dp); Text(p.substringAfterLast('/'), Modifier.weight(1f), Type.item, lines = 1); if (p == now) Icon(Icons.Check, 18.dp, c.accent) }
                }
            }
        }
    }
}
