package app.palmwright.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.palmwright.App
import app.palmwright.api.get
import app.palmwright.api.list
import app.palmwright.data.Change
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private class Leaf(val file: File, val depth: Int)

@Composable
fun FilesScreen(app: App, folder: String, onBack: () -> Unit, onFile: (String) -> Unit) {
    val c = colors
    val root = remember(folder) { app.linux.outside(folder) }
    val open = remember(folder) { mutableStateListOf<String>() }
    var hidden by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(emptyList<Leaf>()) }
    LaunchedEffect(open.size, hidden, folder) {
        rows = withContext(Dispatchers.IO) {
            val out = ArrayList<Leaf>()
            fun walk(d: File, depth: Int) { d.listFiles().orEmpty().filter { hidden || !it.name.startsWith(".") }.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })).forEach { f -> out += Leaf(f, depth); if (f.isDirectory && f.path in open && out.size < 5000) walk(f, depth + 1) } }
            walk(root, 0); out
        }
    }
    Column(Modifier.fillMaxSize().background(c.screen).statusBarsPadding()) {
        Bar(start = { IconButton(Icons.ArrowLeft, "Back", onTap = onBack) }, middle = { Text(folder.substringAfterLast('/'), style = Type.heading, lines = 1); Text(folder, style = Type.tiny, color = c.faint, lines = 1) }, end = { IconButton(Icons.Eye, "Hidden files", color = if (hidden) c.accent else c.soft) { hidden = !hidden } })
        if (rows.isEmpty()) Box(Modifier.fillMaxSize().padding(bottom = 80.dp), Alignment.Center) { Text("No files yet", color = c.faint) }
        else LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 60.dp)) {
            items(rows, { it.file.path }) { r ->
                val dir = r.file.isDirectory
                Row(Modifier.animateItem().fillMaxWidth().tap(RoundedCornerShape(10.dp), scale = 1f) { if (dir) { if (!open.remove(r.file.path)) open += r.file.path } else onFile(folder + "/" + r.file.relativeTo(root).path) }.padding(start = (10 + 18 * r.depth).dp, end = 10.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    if (dir) Chevron(r.file.path in open) else Spacer(Modifier.width(15.dp))
                    Icon(if (dir) (if (r.file.path in open) Icons.FolderOpen else Icons.Folder) else icon(r.file.name), 17.dp, if (dir) c.accent else c.faint)
                    Text(r.file.name, Modifier.weight(1f), Type.small.copy(fontSize = Type.item.fontSize), lines = 1)
                    if (!dir) Text(size(r.file.length()), style = Type.tiny, color = c.faint)
                }
            }
        }
    }
}
private fun icon(name: String) = when (name.substringAfterLast('.', "").lowercase()) { "md", "txt", "log", "" -> Icons.FileText; "zip", "gz", "tar", "xz" -> Icons.Package; else -> Icons.FileCode }
private fun size(n: Long) = when { n < 1000 -> "$n B"; n < 1_000_000 -> "%.1f kB".format(n / 1e3); else -> "%.1f MB".format(n / 1e6) }

@Composable
fun FileScreen(app: App, folder: String, path: String, onBack: () -> Unit) {
    val c = colors
    val full = if (path.startsWith("/")) path else "$folder/$path"
    val file = remember(full) { app.linux.outside(full) }
    var text by remember { mutableStateOf<String?>(null) }
    var read by remember { mutableStateOf(true) }
    var picture by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val md = file.extension.lowercase() == "md"
    LaunchedEffect(full) {
        withContext(Dispatchers.IO) {
            if (file.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")) picture = BitmapFactory.decodeFile(file.path)?.asImageBitmap()
            text = runCatching { file.inputStream().use { s -> val b = ByteArray(400_000); val n = s.read(b).coerceAtLeast(0); if (b.take(minOf(n, 2000)).any { it == 0.toByte() }) "This is not a text file (${size(file.length())})." else String(b, 0, n) } }.getOrElse { "This file is not there any more." }
        }
    }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(c.screen).statusBarsPadding()) {
        Bar(start = { IconButton(Icons.ArrowLeft, "Back", onTap = onBack) }, middle = { Text(file.name, style = Type.heading, lines = 1); Text(short(full, folder), style = Type.tiny, color = c.faint, lines = 1) }, end = {
            if (md) IconButton(if (read) Icons.FileCode else Icons.Eye, "Show the source", color = c.soft) { read = !read }
            text?.let { CopyButton(it) }
            IconButton(Icons.Share2, "Share", color = c.soft, size = 18.dp) {
                val uri = androidx.core.content.FileProvider.getUriForFile(context, "app.palmwright.files", file)
                context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType(java.net.URLConnection.guessContentTypeFromName(file.name) ?: "text/plain").putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
            }
        })
        val shown = text
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 30.dp)) {
            when {
                picture != null -> Image(picture!!, file.name, Modifier.fillMaxWidth().padding(16.dp))
                shown == null -> {}
                md && read -> SelectionContainer { Markdown(shown, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
                else -> SelectionContainer { Code(shown, language(file.name), numbers = true) }
            }
        }
    }
}

/** What a thread changed, or what git says about the project. */
@Composable
fun ChangesScreen(app: App, id: String, onBack: () -> Unit, onFile: (String) -> Unit) {
    val c = colors
    val thread = app.store.threads[id] ?: return onBack()
    var all by remember { mutableStateOf<List<Change>?>(null) }
    var why by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id, thread.running) { app.store.changes(thread).onSuccess { all = it; why = null }.onFailure { why = it.message } }
    val found = all
    Column(Modifier.fillMaxSize().background(c.screen).statusBarsPadding()) {
        Bar(start = { IconButton(Icons.ArrowLeft, "Back", onTap = onBack) }, middle = { Text("Changes", style = Type.heading); Text(thread.name, style = Type.tiny, color = c.faint, lines = 1) }, end = {
            if (!found.isNullOrEmpty()) { Text("+${found.sumOf { it.added }}", Modifier.padding(end = 8.dp), Type.mono, c.good); found.sumOf { it.removed }.let { if (it > 0) Text("−$it", Modifier.padding(end = 8.dp), Type.mono, c.bad) } }
        })
        when {
            found == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { if (why == null) Spinner(22.dp) else Text(why!!, color = c.faint) }
            found.isEmpty() -> Box(Modifier.fillMaxSize().padding(bottom = 80.dp), Alignment.Center) { Text("Nothing changed so far", color = c.faint) }
            else -> LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { items(found, { it.file }) { f -> Changed(f.file, remember(f) { diff(f.patch) }) { onFile(it) } } }
        }
    }
}
