package app.palmwright.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private val WORDS = ("abstract and as assert async await begin bool break case catch char class const continue data def default defer del delete do done double elif else elseif elsif end ensure enum except export extends extern " +
    "false False fi final finally float fn for foreach from func function global go goto if impl implements import in include inline instanceof int interface is lambda let long loop match mod module move mut namespace native new nil " +
    "None nonlocal not null object of open operator or override package pass print private protected pub public raise readonly ref require rescue return self Self short sizeof static struct super switch template then this throw throws trait " +
    "true True try type typedef typeof union undefined unless unsafe until use using val var virtual void volatile when where while with yield echo exit local select insert update create table SELECT FROM WHERE INSERT UPDATE CREATE TABLE").split(' ').toHashSet()
private val HASH = setOf("py", "python", "sh", "bash", "zsh", "shell", "console", "yaml", "yml", "toml", "rb", "ruby", "make", "makefile", "dockerfile", "conf", "ini", "r", "pl", "nix")
private val PLAIN = setOf("", "txt", "text", "md", "markdown", "log", "output", "csv", "diff")

/** Colours for code: enough to read it well, without knowing any language exactly. */
fun paint(code: String, language: String, c: Colors): AnnotatedString {
    val lang = language.lowercase()
    if (lang in PLAIN || code.length > 60_000) return AnnotatedString(code)
    val hash = lang in HASH
    val markup = lang in setOf("html", "xml", "svg", "vue", "svelte")
    return buildAnnotatedString {
        append(code)
        fun mark(from: Int, to: Int, color: Color) = addStyle(SpanStyle(color), from, to)
        var i = 0
        val n = code.length
        while (i < n) {
            val ch = code[i]
            when {
                markup && code.startsWith("<!--", i) -> { val e = code.indexOf("-->", i).let { if (it < 0) n else it + 3 }; mark(i, e, c.faint); i = e }
                !hash && code.startsWith("//", i) && (i == 0 || code[i - 1] != ':') || hash && ch == '#' && (i == 0 || code[i - 1].isWhitespace()) || lang == "sql" && code.startsWith("--", i) || lang == "lua" && code.startsWith("--", i) -> {
                    val e = code.indexOf('\n', i).let { if (it < 0) n else it }; mark(i, e, c.faint); i = e
                }
                !hash && code.startsWith("/*", i) -> { val e = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }; mark(i, e, c.faint); i = e }
                ch == '"' || ch == '\'' || ch == '`' -> {
                    val triple = hash && code.startsWith("$ch$ch$ch", i)
                    var e = i + if (triple) 3 else 1
                    while (e < n) {
                        if (triple) { if (code.startsWith("$ch$ch$ch", e)) { e += 3; break } }
                        else if (code[e] == '\\') { e += 2; continue }
                        else if (code[e] == ch) { ++e; break }
                        else if (code[e] == '\n' && ch != '`') break
                        ++e
                    }
                    e = e.coerceAtMost(n)
                    mark(i, e, if (lang == "json" && code.getOrNull(e) == ':') c.call else c.string); i = e
                }
                ch.isDigit() && (i == 0 || !(code[i - 1].isLetterOrDigit() || code[i - 1] == '_')) -> { var e = i; while (e < n && (code[e].isLetterOrDigit() || code[e] == '.' || code[e] == '_')) ++e; mark(i, e, c.number); i = e }
                ch.isLetter() || ch == '_' || ch == '@' && i + 1 < n && code[i + 1].isLetter() -> {
                    var e = i + 1
                    while (e < n && (code[e].isLetterOrDigit() || code[e] == '_')) ++e
                    val word = code.substring(i, e)
                    when {
                        markup -> if (i > 0 && (code[i - 1] == '<' || code[i - 1] == '/')) mark(i, e, c.keyword) else if (code.getOrNull(e) == '=') mark(i, e, c.call)
                        ch == '@' -> mark(i, e, c.type)
                        word in WORDS && code.getOrNull(i - 1) != '.' -> mark(i, e, c.keyword)
                        code.getOrNull(e) == '(' -> mark(i, e, c.call)
                        ch.isUpperCase() && word.length > 1 -> mark(i, e, c.type)
                        lang in setOf("yaml", "yml", "toml") && code.getOrNull(e) == ':' -> mark(i, e, c.call)
                    }
                    i = e
                }
                else -> ++i
            }
        }
    }
}

fun language(file: String) = file.substringAfterLast('/').let { if (it == "Dockerfile" || it == "Makefile") it.lowercase() else it.substringAfterLast('.', "") }

/** A box of code that scrolls sideways. */
@Composable
fun Code(code: String, language: String, modifier: Modifier = Modifier, numbers: Boolean = false) {
    val c = colors
    val painted = remember(code, language, c) { paint(code, language, c) }
    val count = if (numbers) remember(code) { code.count { it == '\n' } + 1 } else 0
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 11.dp)) {
        if (numbers) Text(remember(count) { (1..count).joinToString("\n") }, Modifier.padding(end = 14.dp), Type.mono, c.faint.copy(alpha = 0.6f), align = TextAlign.End)
        Text(painted, style = Type.mono)
    }
}

data class DiffLine(val kind: Char, val before: Int?, val after: Int?, val text: String)

fun diff(patch: String): List<DiffLine> {
    val out = ArrayList<DiffLine>()
    var before = 0
    var after = 0
    var on = false
    for (line in patch.lineSequence()) {
        val m = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@(.*)""").find(line)
        when {
            m != null -> { if (on) out += DiffLine('@', null, null, m.groupValues[3].trim()); before = m.groupValues[1].toInt(); after = m.groupValues[2].toInt(); on = true }
            !on || line.startsWith("\\") -> {}
            line.startsWith("+") -> out += DiffLine('+', null, after++, line.substring(1))
            line.startsWith("-") -> out += DiffLine('-', before++, null, line.substring(1))
            line.startsWith(" ") -> out += DiffLine(' ', before++, after++, line.substring(1))
        }
    }
    return out
}
fun added(text: String) = text.removeSuffix("\n").lineSequence().mapIndexed { i, l -> DiffLine('+', null, i + 1, l) }.toList()

@Composable
fun Diff(lines: List<DiffLine>, language: String, modifier: Modifier = Modifier, most: Int = 400) {
    val c = colors
    val shown = lines.take(most)
    val fresh = lines.all { it.kind == '+' } // A new file needs no marks.
    BoxWithConstraints(modifier) {
        Column(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).width(IntrinsicSize.Max).padding(vertical = 6.dp)) {
            for (l in shown) {
                if (l.kind == '@') { Box(Modifier.fillMaxWidth().padding(vertical = 3.dp).background(c.raised)) { Text("   ⋯  ${l.text}", Modifier.padding(horizontal = 10.dp), Type.monoSmall, c.faint) }; continue }
                val back = when (l.kind) { '+' -> if (fresh) Color.Transparent else c.goodBack; '-' -> c.badBack; else -> Color.Transparent }
                val mark = when (l.kind) { '+' -> c.good; '-' -> c.bad; else -> c.faint }
                Row(Modifier.fillMaxWidth().background(back).padding(end = 14.dp)) {
                    Text("${l.after ?: l.before ?: ""}", Modifier.width(38.dp).padding(end = 6.dp), Type.monoSmall, if (l.kind == ' ' || fresh) c.faint.copy(alpha = 0.6f) else mark.copy(alpha = 0.75f), align = TextAlign.End)
                    if (!fresh) Text(if (l.kind == ' ') " " else if (l.kind == '-') "−" else "+", Modifier.width(14.dp), Type.monoSmall, mark)
                    Text(remember(l, c) { paint(l.text, language, c) }, style = Type.monoSmall)
                }
            }
            if (lines.size > most) Text("${lines.size - most} more lines", Modifier.padding(start = 52.dp, top = 6.dp), Type.monoSmall, c.faint)
        }
    }
}
