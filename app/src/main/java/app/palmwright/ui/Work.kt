package app.palmwright.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.palmwright.api.get
import app.palmwright.api.list
import app.palmwright.api.text
import app.palmwright.data.Doing
import app.palmwright.data.Part
import app.palmwright.data.Step
import app.palmwright.data.Thought
import app.palmwright.data.ToolUse
import kotlinx.coroutines.delay

/** What a tool does, in the words of a list: "Edited · hello.py". */
data class Description(val icon: ImageVector, val verb: String, val what: String, val code: Boolean = false)

fun short(path: String?, folder: String) = path.orEmpty().let { p -> if (p == folder || p == ".") folder.substringAfterLast('/') else p.removePrefix("$folder/").removePrefix("./").replaceFirst(Regex("^/root/projects/"), "").replaceFirst(Regex("^/root/"), "~/") }
fun command(text: String, folder: String) = text.trim().replaceFirst(Regex("^cd ${Regex.escape(folder)}/? *(&&|;) *"), "")

fun describe(t: ToolUse, folder: String): Description {
    val now = t.doing < Doing.Done
    fun verb(doing: String, done: String) = if (now) doing else done
    fun path(name: String = "path") = short(t.arg(name) ?: t.arg("filePath"), folder)
    return when (t.name) {
        "read" -> Description(Icons.Eye, verb("Reading", "Read"), path())
        "write" -> Description(Icons.FilePlus2, verb("Writing", "Wrote"), path())
        "edit", "patch", "apply_patch" -> Description(Icons.Pencil, verb("Editing", "Edited"), path().ifEmpty { t.files.joinToString { it.file } })
        "shell", "bash" -> Description(Icons.Terminal, verb("Running", "Ran"), command(t.arg("command").orEmpty(), folder).lineSequence().firstOrNull().orEmpty(), true)
        "grep" -> Description(Icons.Search, verb("Searching for", "Searched for"), t.arg("pattern").orEmpty(), true)
        "glob" -> Description(Icons.FolderOpen, verb("Looking for", "Looked for"), t.arg("pattern").orEmpty(), true)
        "websearch" -> Description(Icons.Globe, verb("Searching the web for", "Searched the web for"), t.arg("query").orEmpty())
        "webfetch" -> Description(Icons.Link, verb("Opening", "Read"), t.arg("url").orEmpty().removePrefix("https://").removePrefix("http://").removePrefix("www."))
        "todowrite" -> Description(Icons.ListTodo, verb("Planning", "Updated the plan"), "")
        "question" -> Description(Icons.CircleHelp, verb("Asking you", "Asked you"), t.input["questions"].list.firstOrNull()["header"].text.orEmpty())
        "skill" -> Description(Icons.Sparkles, verb("Loading skill", "Loaded skill"), t.arg("id").orEmpty())
        "subagent" -> Description(Icons.Bot, verb("Handing over", "Handed over"), t.arg("description").orEmpty())
        else -> Description(Icons.Wrench, t.name, "")
    }
}

fun steps(t: ToolUse) = (t.metadata["todos"].list.ifEmpty { t.input["todos"].list }).map { Step(it["content"].text.orEmpty(), it["status"].text.orEmpty()) }

fun span(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return when { ms < 950 -> "%.1fs".format(ms / 1000.0); s < 60 -> "${s}s"; s < 3600 -> "${s / 60}m ${s % 60}s"; else -> "${s / 3600}h ${s / 60 % 60}m" } }

@Composable
fun ticking(on: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(on) { while (on) { now = System.currentTimeMillis(); delay(500) } }
    return now
}

@Composable
fun WorkRow(p: Part, folder: String, onFile: (String) -> Unit) {
    val c = colors
    var open by rememberSaveable(p.key) { mutableStateOf(false) }
    val busy = p is ToolUse && p.doing < Doing.Done || p is Thought && p.ended == null
    val d = when (p) { is ToolUse -> describe(p, folder); is Thought -> Description(Icons.Brain, if (busy) "Thinking" else "Thought for ${span((p.ended ?: p.started) - p.started)}", ""); else -> return }
    val failed = p is ToolUse && (p.doing == Doing.Failed || (p.exit ?: 0) != 0)
    val opens = p !is ToolUse || p.doing >= Doing.Done || p.name == "write" || p.name == "edit" || p.name == "shell"
    Column(Modifier.fillMaxWidth().animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))) {
        Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(10.dp), opens, scale = 1f) { open = !open }.padding(horizontal = 6.dp, vertical = 6.5.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Box(Modifier.size(18.dp), Alignment.Center) { if (busy) Spinner(14.dp) else Icon(d.icon, 16.dp, if (failed) c.bad else c.faint) }
            Row(Modifier.weight(1f).shimmer(busy), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Text(d.verb, style = Type.small, color = c.soft, lines = 1)
                if (d.what.isNotEmpty()) Text(d.what, Modifier.weight(1f, false), if (d.code) Type.monoSmall else Type.small, c.text.copy(alpha = 0.88f), 1)
            }
            if (p is ToolUse) Numbers(p)
            if (failed && p is ToolUse) Text(p.exit?.let { "exit $it" } ?: "failed", style = Type.tiny, color = c.bad)
            if (opens) Chevron(open)
        }
        // A file shows itself while it is written.
        val live = p is ToolUse && p.doing == Doing.Writing && p.name in setOf("write", "edit")
        if (live) (p as ToolUse).let { t -> (t.arg("content") ?: t.arg("newString"))?.let { Live(it, language(t.arg("path").orEmpty())) } }
        else if (open) Box(Modifier.padding(start = 34.dp, top = 2.dp, bottom = 8.dp)) { Detail(p, folder, onFile) }
    }
}

@Composable
fun Chevron(open: Boolean) {
    val turn by animateFloatAsState(if (open) 90f else 0f, spring(stiffness = Spring.StiffnessMedium), label = "chevron")
    Icon(Icons.ChevronRight, 15.dp, colors.faint.copy(alpha = 0.7f), Modifier.rotate(turn))
}

@Composable
private fun Numbers(t: ToolUse) {
    val files = t.files
    val more = if (files.isNotEmpty()) files.sumOf { it.added } else if (t.name == "write") (t.arg("content") ?: "").removeSuffix("\n").let { if (it.isEmpty()) 0 else it.count { ch -> ch == '\n' } + 1 } else 0
    val less = files.sumOf { it.removed }
    if (more > 0) Text("+$more", style = Type.monoSmall, color = colors.good)
    if (less > 0) Text("−$less", style = Type.monoSmall, color = colors.bad)
}

/** The last lines of a file that is being written. */
@Composable
private fun Live(text: String, language: String) {
    val c = colors
    val lines = remember(text) { text.lines() }
    val last = lines.takeLast(7).joinToString("\n")
    Card(Modifier.padding(start = 34.dp, top = 2.dp, bottom = 8.dp).fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(remember(lines.size) { ((lines.size - minOf(7, lines.size) + 1)..lines.size).joinToString("\n") }, Modifier.padding(end = 12.dp), Type.monoSmall, c.faint.copy(alpha = 0.6f))
            Text(remember(last, c) { paint(last, language, c) }, style = Type.monoSmall)
        }
    }
}

@Composable
private fun Detail(p: Part, folder: String, onFile: (String) -> Unit) {
    val c = colors
    if (p is Thought) { Markdown(p.text.trim(), style = Type.small, color = c.soft, growing = p.ended == null); return }
    val t = p as ToolUse
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (t.name) {
            "shell", "bash" -> Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                val run = command(t.arg("command").orEmpty(), folder)
                Row(verticalAlignment = Alignment.Top) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 12.dp, top = 9.dp, bottom = 9.dp)) { Text("$ ", style = Type.monoSmall, color = c.accent); Text(remember(run, c) { paint(run, "sh", c) }, style = Type.monoSmall) }
                    CopyButton(run)
                }
                val out = t.output.trimEnd()
                if (out.isNotEmpty()) { Line(); Text(out.takeLast(12_000), Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(12.dp), Type.monoSmall, c.soft) }
            }
            "edit", "write", "patch", "apply_patch" -> {
                val files = t.files
                if (files.isNotEmpty()) files.forEach { f -> Changed(f.file, remember(f) { diff(f.patch) }, onFile) }
                else t.arg("content")?.let { text -> Changed(short(t.arg("path"), folder), remember(text) { added(text) }, onFile) }
            }
            "websearch" -> Column {
                val uri = LocalUriHandler.current
                val found = remember(t.output) { Regex("""(?m)^## \[(.+?)]\((https?://[^)\s]+)\)""").findAll(t.output).map { it.groupValues[1] to it.groupValues[2] }.take(8).toList() }
                found.forEach { (title, url) ->
                    Column(Modifier.fillMaxWidth().tap(RoundedCornerShape(10.dp), scale = 1f) { uri.openUri(url) }.padding(horizontal = 8.dp, vertical = 7.dp)) {
                        Text(title, style = Type.small, lines = 1)
                        Text(url.removePrefix("https://").removePrefix("http://").removePrefix("www."), style = Type.tiny, color = c.faint, lines = 1)
                    }
                }
                if (found.isEmpty()) Text(t.output.take(600), style = Type.small, color = c.soft)
            }
            "todowrite" -> Plan(steps(t))
            "read" -> t.arg("path")?.let { path -> Column { Text(t.output.lineSequence().take(14).joinToString("\n"), style = Type.monoSmall, color = c.soft); Spacer(Modifier.padding(3.dp)); Button("Open file", tone = Tone.Plain, small = true) { onFile(path) } } }
            else -> if (t.output.isNotBlank()) Text(t.output.take(2500).trimEnd(), Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), Type.monoSmall, c.soft)
        }
        t.error?.let { Text(it, style = Type.small, color = c.bad) }
    }
}

@Composable
fun Changed(file: String, lines: List<DiffLine>, onFile: (String) -> Unit) = Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
    Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(0.dp), scale = 1f) { onFile(file) }.padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.FileCode, 14.dp, colors.faint)
        Text(file, Modifier.weight(1f), Type.monoSmall, lines = 1)
        Icon(Icons.ChevronRight, 14.dp, colors.faint)
    }
    Line()
    Diff(lines, language(file), most = 120)
}

@Composable
fun Plan(steps: List<Step>, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(9.dp)) {
    val c = colors
    for (s in steps) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(18.dp, 20.dp), Alignment.Center) {
            when (s.status) { "completed" -> Icon(Icons.CircleCheck, 16.dp, c.good); "in_progress" -> Icon(Icons.CircleDot, 16.dp, c.accent); "cancelled" -> Icon(Icons.CircleX, 16.dp, c.faint); else -> Icon(Icons.Circle, 16.dp, c.faint) }
        }
        Text(s.text, style = Type.small, color = if (s.status == "completed" || s.status == "cancelled") c.faint else c.text)
    }
}

/** "Worked for 14s", with everything behind it. */
@Composable
fun Fold(text: String, open: Boolean, onTap: () -> Unit) {
    val c = colors
    Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(10.dp), scale = 1f, onTap = onTap).padding(horizontal = 6.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(text, style = Type.small, color = c.soft)
        Chevron(open)
        Box(Modifier.weight(1f).padding(start = 6.dp)) { Line() }
    }
}

@Composable
fun Unfold(open: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(open, enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(), exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut()) { content() }
