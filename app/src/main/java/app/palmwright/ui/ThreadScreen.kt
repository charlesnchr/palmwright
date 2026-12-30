package app.palmwright.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.palmwright.App
import app.palmwright.data.Answer
import app.palmwright.data.Change
import app.palmwright.data.Draft
import app.palmwright.data.Ended
import app.palmwright.data.Message
import app.palmwright.data.Part
import app.palmwright.data.Said
import app.palmwright.data.Shortened
import app.palmwright.data.Store
import app.palmwright.data.Thought
import app.palmwright.data.Thread
import app.palmwright.data.ToolUse
import app.palmwright.data.Words
import app.palmwright.run.ServerState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class Feed(val key: String) {
    class User(val said: Said) : Feed(said.id)
    class Step(val part: Part) : Feed(part.key)
    /** `whole` once nothing more comes and nothing was cut off. */
    class Say(val words: Words, val whole: Boolean) : Feed(words.key)
    class Folded(val turn: String, val took: Long, val steps: Int) : Feed("fold$turn")
    class Trouble(id: String, val text: String) : Feed("trouble$id")
    class Foot(id: String, val answers: List<Answer>, val outcome: String, val changes: List<Change>, val text: String) : Feed("foot$id")
    class Mark(val short: Shortened) : Feed(short.id)
}

/** The messages as rows. Once a turn is over, everything before its last words goes behind one line. */
fun rows(messages: List<Message>, running: Boolean, open: Map<String, Boolean>): List<Feed> {
    val out = ArrayList<Feed>()
    var turn = ArrayList<Answer>()
    var first: Said? = null
    fun close(end: Ended?, live: Boolean) {
        if (turn.isEmpty() && end?.error == null && end?.outcome != "interrupted") { turn = ArrayList(); return }
        val parts = turn.flatMap { it.parts }.filter { it !is Words || it.text.isNotBlank() }.let { all -> val plan = all.lastOrNull { it is ToolUse && it.name == "todowrite" }; all.filter { it !is ToolUse || it.name != "todowrite" || !live && it === plan } }
        val lastWork = parts.indexOfLast { it !is Words }
        if (live) parts.forEach { p -> out += if (p is Words) Feed.Say(p, false) else Feed.Step(p) }
        else {
            val id = turn.firstOrNull()?.id ?: first?.id ?: "none"
            val work = parts.take(lastWork + 1)
            if (work.isNotEmpty()) {
                val steps = work.count { it is ToolUse }
                out += Feed.Folded(id, (turn.last().ended ?: end?.time ?: turn.last().time) - (first?.time ?: turn.first().time), steps)
                if (open[id] == true) work.forEach { p -> out += if (p is Words) Feed.Say(p, true) else Feed.Step(p) }
            }
            val words = parts.drop(lastWork + 1).filterIsInstance<Words>()
            words.forEach { out += Feed.Say(it, end?.outcome != "interrupted") }
            val problem = (end?.error ?: turn.lastOrNull()?.error).takeIf { end?.outcome != "interrupted" }
            if (problem != null) out += Feed.Trouble(id, problem)
            val changes = parts.filterIsInstance<ToolUse>().flatMap { t -> t.files.ifEmpty { listOfNotNull(t.written("")) } }
            out += Feed.Foot(id, turn, end?.outcome ?: "succeeded", changes, words.joinToString("\n\n") { it.text })
        }
        turn = ArrayList()
    }
    for (m in messages) when (m) {
        is Said -> { if (turn.isNotEmpty() && !running) close(null, false); if (turn.isEmpty()) first = m else close(null, true); out += Feed.User(m) }
        is Answer -> turn += m
        is Ended -> close(m, false)
        is Shortened -> out += Feed.Mark(m)
    }
    if (turn.isNotEmpty()) close(null, running)
    return out
}

@Composable
fun ThreadScreen(app: App, id: String?, folder: String?, start: String, onBack: () -> Unit, onOpen: (String) -> Unit, go: (Place) -> Unit) {
    val c = colors
    val store = app.store
    val thread = id?.let { store.threads[it] }
    val open = remember(id) { mutableStateMapOf<String, Boolean>() }
    var project by rememberSaveable { mutableStateOf(folder ?: "/root/projects/scratch") }
    var draft by remember { mutableStateOf(app.settings.draft()) }
    var foot by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var follow by remember(id) { mutableStateOf(true) }
    // Once nothing is written any more, what the user opens stays under the finger.
    var settled by remember(id) { mutableStateOf(false) }
    LaunchedEffect(thread?.running, thread?.loaded) { settled = false; if (thread?.running == false && thread.loaded) { delay(900); settled = true } }
    LaunchedEffect(thread?.id, app.server.state) { if (thread != null && !thread.loaded) runCatching { store.load(thread) } }
    DisposableEffect(thread) { store.open = thread; onDispose { if (store.open === thread) store.open = null } }
    val all by remember(thread) { derivedStateOf { if (thread == null) emptyList() else rows(thread.messages, thread.running, open) } }

    // Stay at the end while something is written, until the user looks further up.
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) follow = false } }
    LaunchedEffect(list) { snapshotFlow { list.canScrollForward to list.isScrollInProgress }.collect { (more, moving) -> if (!more && !moving) follow = true } }
    LaunchedEffect(thread?.id) { snapshotFlow { Triple(all.size, list.layoutInfo.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size }, foot) }.collect { if (follow && !settled && all.isNotEmpty() && !list.isScrollInProgress) list.scrollToItem(all.size + 1, 100_000) } }

    Box(Modifier.fillMaxSize().background(c.screen)) {
        val density = LocalDensity.current
        if (thread == null) Fresh(app, project, { project = it }, Modifier.statusBarsPadding().padding(top = 56.dp, bottom = with(density) { foot.toDp() })) { text -> scope.launch { begin(app, project, draft, text)?.let(onOpen) } }
        else LazyColumn(
            Modifier.fillMaxSize(), list, horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = with(density) { foot.toDp() } + 14.dp),
        ) {
            item("top") { Spacer(Modifier.statusBarsPadding().height(64.dp)) }
            items(all, { it.key }, { it::class }) { row -> Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().animateItem(fadeOutSpec = null, placementSpec = null)) { RowView(row, thread, open, { path -> go(Place.File(thread.folder, path)) }, { go(Place.Changes(thread.id)) }) } }
            item("end") { if (thread.running) Working(app, thread, Modifier.widthIn(max = 720.dp)) else Spacer(Modifier.height(2.dp)) }
        }

        // The bar at the top.
        Column(Modifier.fillMaxWidth()) {
            var menu by remember { mutableStateOf(false) }
            var naming by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().background(c.screen).statusBarsPadding()) {
            Bar(start = { IconButton(Icons.ArrowLeft, "Back", onTap = onBack) }, middle = {
                Text(thread?.name ?: "New thread", style = Type.heading, lines = 1)
                if (thread != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Tile(thread.project, 14.dp); Text(thread.project, style = Type.tiny, color = c.faint, lines = 1) }
            }, end = {
                val where = thread?.folder ?: project
                IconButton(Icons.Folder, "Files", color = c.soft) { go(Place.Files(where)) }
                IconButton(Icons.Terminal, "Terminal", color = c.soft) { go(Place.Shell(where)) }
                if (thread != null) Box {
                    IconButton(Icons.EllipsisVertical, "More", color = c.soft) { menu = true }
                    Menu(menu, { menu = false }) {
                        MenuItem(Icons.FileDiff, "Changes") { menu = false; go(Place.Changes(thread.id)) }
                        MenuItem(Icons.Pencil, "Rename") { menu = false; naming = true }
                        MenuItem(Icons.Scissors, "Shorten", detail = "Sum up what was said so far") { menu = false; store.compact(thread) }
                        MenuItem(Icons.Archive, "Archive") { menu = false; store.archive(thread); onBack() }
                        MenuItem(Icons.Trash2, "Delete", c.bad) { menu = false; store.delete(thread); onBack() }
                    }
                }
            })
            }
            Box(Modifier.fillMaxWidth().height(12.dp).background(Brush.verticalGradient(listOf(c.screen, c.screen.copy(alpha = 0f)))))
            if (naming && thread != null) Sheet({ naming = false }, "Rename thread", true) {
                var name by remember { mutableStateOf(thread.name) }
                Column(Modifier.padding(horizontal = 20.dp).imePadding(), Arrangement.spacedBy(14.dp)) { Input(name, { name = it }, "Name"); Button("Save", Modifier.fillMaxWidth(), enabled = name.isNotBlank()) { store.rename(thread, name.trim()); naming = false } }
            }
        }

        // The composer and what waits for the user above it.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { foot = it.height }.background(Brush.verticalGradient(0f to c.screen.copy(alpha = 0f), 0.16f to c.screen.copy(alpha = 0.92f), 1f to c.screen)).imePadding().navigationBarsPadding().padding(top = 14.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val down by remember { derivedStateOf { list.canScrollForward && !follow } }
            AnimatedVisibility(down && thread != null, enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
                Box(Modifier.padding(bottom = 10.dp).size(38.dp).tap(CircleShape, back = c.raised, scale = 0.9f, label = "To the end") { scope.launch { follow = true; list.animateScrollBy(4000f); list.scrollToItem(all.size + 1, 100_000) } }.border(1.dp, c.edge, CircleShape), Alignment.Center) { Icon(Icons.ArrowDown, 18.dp, c.soft) }
            }
            Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                if (thread != null) {
                    val question = store.questions.firstOrNull { it.thread == thread.id }
                    val ask = store.asks.firstOrNull { it.thread == thread.id }
                    val lost = thread.provider == "phone" && !store.engine.on && app.server.state is ServerState.Ready
                    if (lost && thread.running) NoEngine(store.engine.why) { go(Place.Settings) }
                    if (ask != null) AskCard(ask, thread, store) else if (question != null) QuestionCard(question, store) else PlanBar(thread)
                }
                Composer(app, thread, if (thread == null) project else thread.folder, draft, { draft = it }, start) { text -> if (thread != null) { follow = true; store.send(thread, text) } else scope.launch { begin(app, project, draft, text)?.let(onOpen) } }
            }
        }
    }
}

@Composable
private fun NoEngine(why: String?, onTap: () -> Unit) {
    val c = colors
    Card(Modifier.fillMaxWidth(), back = if (c.dark) Color(0xFF161617) else c.card, edge = c.edge) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            Icon(Icons.Cpu, 18.dp, c.warn)
            Column(Modifier.weight(1f)) { Text("The model is not running", style = Type.item); Text(if (why?.contains("ECONNREFUSED") != false) "Your message goes out once its engine is there" else why, style = Type.tiny, color = c.faint, lines = 2) }
            Button("Set up", tone = Tone.Plain, small = true, onTap = onTap)
        }
    }
}

private suspend fun begin(app: App, folder: String, draft: Draft, text: String): String? = try {
    app.linux.project(folder)
    app.store.create(folder, draft).also { app.store.send(it, text) }.id
} catch (e: Exception) { app.store.notice = Store.Notice("The thread was not started. ${e.message}"); null }

@Composable
private fun RowView(row: Feed, thread: Thread, open: MutableMap<String, Boolean>, onFile: (String) -> Unit, onChanges: () -> Unit) {
    val c = colors
    when (row) {
        is Feed.User -> Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp), horizontalAlignment = Alignment.End) {
            var whole by rememberSaveable(row.key) { mutableStateOf(false) }
            val shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
            SelectionContainer { Column(Modifier.widthIn(max = 520.dp).padding(start = 44.dp).alpha(if (row.said.waiting && thread.running) 0.6f else 1f).clip(shape).background(c.raised).padding(horizontal = 15.dp, vertical = 10.dp)) {
                Text(row.said.text.trim(), lines = if (whole) Int.MAX_VALUE else 12)
                if (!whole && (row.said.text.length > 700 || row.said.text.count { it == '\n' } > 11)) Text("Show all", Modifier.tap(scale = 1f) { whole = true }.padding(top = 4.dp), Type.label, c.accent)
            } }
        }
        is Feed.Step -> WorkRow(row.part, thread.folder, onFile)
        is Feed.Say -> SelectionContainer { Markdown(row.words.text, Modifier.padding(horizontal = 6.dp, vertical = 7.dp), growing = !row.whole) }
        is Feed.Folded -> Fold("Worked for ${span(row.took)}" + if (row.steps > 1) " in ${row.steps} steps" else "", open[row.turn] == true) { open[row.turn] = open[row.turn] != true }
        is Feed.Trouble -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(c.badBack).padding(14.dp), Arrangement.spacedBy(10.dp)) { Icon(Icons.TriangleAlert, 17.dp, c.bad, Modifier.padding(top = 1.dp)); SelectionContainer { Text(row.text, style = Type.small) } }
        is Feed.Foot -> Foot(row, onChanges)
        is Feed.Mark -> Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Line() }
            Text(when (row.short.status) { "running" -> "Summing up what was said"; "failed" -> "Could not be shortened"; else -> "Earlier messages were summed up" }, Modifier.shimmer(row.short.status == "running"), Type.tiny, c.faint)
            Box(Modifier.weight(1f)) { Line() }
        }
    }
}

@Composable
private fun Foot(row: Feed.Foot, onChanges: () -> Unit) {
    val c = colors
    Column(Modifier.padding(horizontal = 6.dp).padding(top = 4.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)) {
        val files = row.changes.groupBy { it.file.substringAfterLast('/') }
        if (files.isNotEmpty()) Row(Modifier.tap(RoundedCornerShape(12.dp), back = c.card, onTap = onChanges).border(1.dp, c.line, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Icon(Icons.FileDiff, 16.dp, c.soft)
            Text(if (files.size == 1) files.keys.first() else "${files.size} files changed", Modifier.weight(1f, false), Type.small, lines = 1)
            Text("+${row.changes.sumOf { it.added }}", style = Type.monoSmall, color = c.good)
            row.changes.sumOf { it.removed }.let { if (it > 0) Text("−$it", style = Type.monoSmall, color = c.bad) }
            Icon(Icons.ChevronRight, 14.dp, c.faint)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (row.outcome == "interrupted") Text("Stopped", Modifier.padding(end = 8.dp), Type.tiny, c.faint)
            // The speed of the last answer, from its first word to its end.
            val last = row.answers.lastOrNull { (it.tokens?.output ?: 0) > 8 && it.firstWord != null && it.ended != null }
            val out = row.answers.sumOf { it.tokens?.output ?: 0 }
            val rate = last?.let { it.tokens!!.output * 1000.0 / (it.ended!! - it.firstWord!!).coerceAtLeast(1) }
            if (out > 0) Text(listOfNotNull(rate?.let { "%.0f tokens/s".format(it) }, "$out tokens").joinToString("  ·  "), Modifier.weight(1f, false), Type.tiny, c.faint, 1)
            if (row.text.isNotBlank()) CopyButton(row.text)
        }
    }
}

/** The line at the end while the agent works: what the engine does now, and how fast. */
@Composable
private fun Working(app: App, thread: Thread, modifier: Modifier) {
    val c = colors
    val e = app.store.engine
    val now = ticking(true)
    val began = thread.messages.lastOrNull { it is Said }?.time ?: now
    val local = thread.provider == "phone"
    val text = when {
        app.store.asks.any { it.thread == thread.id } || app.store.questions.any { it.thread == thread.id } -> "Waiting for you"
        local && !e.on -> "Waiting for the engine"
        local && e.state == "loading" -> "Loading the model"
        local && e.state == "reading" && e.total > e.kept -> "Reading ${"%,d".format(e.total - e.kept)} new tokens"
        local && e.state == "writing" -> e.rate?.let { "Writing at %.0f tokens/s".format(it) } ?: "Writing"
        else -> "Working"
    }
    Row(modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(18.dp), Alignment.Center) { Dot(c.accent, 7.dp, true) }
        AnimatedContent(text.substringBefore(' '), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "working") { k -> Text(if (text.startsWith(k)) text else k, Modifier.shimmer(), Type.small, c.soft, 1) }
        if (local && (e.state == "reading" && e.total - e.kept > 600 || e.state == "loading" && e.total > 0)) {
            val part by animateFloatAsState(((e.read - e.kept).toFloat() / (e.total - e.kept)).coerceIn(0f, if (e.state == "loading") 0.95f else 1f), label = "read")
            Box(Modifier.weight(1f, false).widthIn(max = 90.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(c.edge)) { Box(Modifier.fillMaxWidth(part).height(3.dp).background(c.accent)) }
        }
        Text(span(now - began), style = Type.tiny, color = c.faint)
    }
}

@Composable
private fun PlanBar(thread: Thread) {
    val c = colors
    val steps by remember(thread) { derivedStateOf { if (!thread.running) emptyList() else thread.messages.asReversed().asSequence().takeWhile { it !is Ended }.filterIsInstance<Answer>().flatMap { it.parts.asReversed() }.filterIsInstance<ToolUse>().firstOrNull { it.name == "todowrite" && steps(it).isNotEmpty() }?.let(::steps).orEmpty() } }
    if (steps.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), back = if (c.dark) Color(0xFF131314) else c.card, edge = c.edge) {
        Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(0.dp), scale = 1f) { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(Icons.ListTodo, 16.dp, c.soft)
            Text((steps.firstOrNull { it.status == "in_progress" } ?: steps.firstOrNull { it.status == "pending" } ?: steps.last()).text, Modifier.weight(1f), Type.small, lines = 1)
            Text("${steps.count { it.status == "completed" }}/${steps.size}", style = Type.tiny, color = c.faint)
            Chevron(open)
        }
        Unfold(open) { Plan(steps, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp, top = 2.dp)) }
    }
}
