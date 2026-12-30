package app.palmwright.ui

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.ratex.DisplayList
import io.ratex.RaTeXEngine
import io.ratex.RaTeXException
import io.ratex.RaTeXFontLoader
import io.ratex.RaTeXRenderer
import org.commonmark.node.Block as MarkdownBlock
import org.commonmark.node.Code as CodeNode
import org.commonmark.node.CustomBlock
import org.commonmark.node.CustomNode
import org.commonmark.node.Paragraph
import org.commonmark.node.SourceSpan
import org.commonmark.parser.Parser
import org.commonmark.parser.SourceLine
import org.commonmark.parser.beta.InlineContentParser
import org.commonmark.parser.beta.InlineContentParserFactory
import org.commonmark.parser.beta.InlineParserState
import org.commonmark.parser.beta.ParsedInline
import org.commonmark.parser.beta.Scanner
import org.commonmark.parser.block.AbstractBlockParser
import org.commonmark.parser.block.BlockContinue
import org.commonmark.parser.block.BlockStart
import org.commonmark.parser.block.MatchedBlockParser
import org.commonmark.parser.block.ParserState

/** A formula in a line of text. `own` ones, from $$ or \[, get a line of their own. `source` is what the model wrote. */
class Formula(val tex: String, val own: Boolean, val source: String) : CustomNode()

/** A formula that takes up whole lines. `rest` stands behind its end on the same line. One that never ends is only text. */
class FormulaBlock : CustomBlock() { var tex = ""; var source = ""; var rest = ""; var closed = false }

/** The LaTeX of a model: what is a formula at all, what can be drawn, and how much of one that is still being written. */
object Tex {
    /** What RaTeX made of a formula, or null if it cannot draw it. The colour is part of the drawing. */
    private class Drawn(val list: DisplayList?)
    private val known = LruCache<Triple<String, Boolean, Int>, Drawn>(600)

    /** Loads the library and its fonts, so that the first formula does not have to wait for them. */
    fun load(context: Context) { RaTeXFontLoader.ensureLoaded(context); draw("x", false) }

    fun draw(tex: String, own: Boolean, color: Int = -0x1000000): DisplayList? {
        val key = Triple(tex, own, color)
        known[key]?.let { return it.list }
        val list = try { RaTeXEngine.parseBlocking(tex, own, color) } catch (e: RaTeXException) { null } catch (e: LinkageError) { null }
        return list?.takeIf { it.width > 0 && it.width < 1000 && it.height + it.depth < 400 }.also { known.put(key, Drawn(it)) }
    }

    /** As RaTeX wants it. Numbers beside equations say nothing in a chat, and a % is a percent sign there, not a comment. */
    fun clean(tex: String) = tex.replace(label, "").replace(percent, "$1\\\\%").let { if ("\\tag" in it) it else it.replace(numbered, "\\\\$1{$2*}") }.trim()
    private val label = Regex("""\\label\{[^}]*\}""")
    private val percent = Regex("""(?<!\\)((?:\\\\)*)%""")
    private val numbered = Regex("""\\(begin|end)\{(equation|align|gather|alignat|multline)\}""")

    /** Dollars and brackets also stand for money, for variables of a shell and for themselves. */
    fun likely(tex: String, dollar: Boolean, letters: Int = 4): Boolean {
        if (tex.isBlank() || tex.length > 6000 || tex.trim().let { it.length >= letters && it.all { c -> c in 'a'..'z' || c in 'A'..'Z' } }) return false
        return !dollar || !prose.containsMatchIn(tex.replace(quoted, "|").replace(command, "|"))
    }
    private val prose = Regex("""[A-Za-z]{3,}\s+[A-Za-z]{3,}""")
    private val quoted = Regex("""\\(?:text\w*|mbox|operatorname\*?|math\w+)\s*\{[^{}]*\}""")
    private val command = Regex("""\\[A-Za-z]+""")

    private val token = Regex("""\\(?:begin|end)\{[^}]*\}|\\[A-Za-z]+|\\.|.""", RegexOption.DOT_MATCHES_ALL)
    private fun tokens(tex: String) = token.findAll(tex).map { it.value }.toList()
    private val pairs = setOf("\\frac", "\\dfrac", "\\tfrac", "\\cfrac", "\\binom", "\\dbinom", "\\tbinom", "\\overset", "\\underset", "\\stackrel", "\\textcolor")

    /** The longest beginning of a formula that can be drawn, with all that is open closed. */
    fun begun(tex: String, own: Boolean): String? {
        var all = tokens(clean(tex))
        if (all.lastOrNull()?.let { it == "\\" || it.length > 1 && it[1].isLetter() && it.last() != '}' } == true) all = all.dropLast(1) // \al may become \alpha.
        for (n in all.size downTo maxOf(1, all.size - 40)) {
            if (all[n - 1].isBlank()) continue
            val t = closed(all.subList(0, n)); if (draw(t, own) != null) return t
        }
        return null
    }
    private fun closed(all: List<String>): String {
        val open = ArrayDeque<String>()
        var before = ""; var owed = false
        for (t in all) {
            if (t.isBlank()) continue
            owed = false
            when {
                t == "{" -> open += if (before in pairs) "}{}" else "}"
                t == "}" -> owed = open.removeLastOrNull() == "}{}"
                t == "\\left" -> open += "\\right."
                t.startsWith("\\begin{") -> open += "\\end" + t.substring(6)
                t == "\\right" || t.startsWith("\\end{") -> open.removeLastOrNull()
            }
            before = t
        }
        return all.joinToString("") + (if (owed) "{}" else "") + open.reversed().joinToString("")
    }

    private val relations = setOf("=", "<", ">", "\\le", "\\leq", "\\ge", "\\geq", "\\ne", "\\neq", "\\approx", "\\equiv", "\\sim", "\\simeq", "\\cong", "\\propto", "\\to", "\\rightarrow", "\\Rightarrow", "\\longrightarrow", "\\implies", "\\iff", "\\Leftrightarrow", "\\mapsto", "\\in", "\\subset", "\\subseteq", "\\mid", "\\coloneqq")
    private val signs = setOf("+", "-", "\\pm", "\\mp", "\\cup", "\\cap", "\\land", "\\lor", "\\wedge", "\\vee", "\\oplus")
    private val whole = Regex("""\\(?:over|atop|choose|color|displaystyle|textstyle|middle|def|newcommand|tag|big\w*|Big\w*)(?![A-Za-z])|\\\\|&""")

    /** A long formula in parts, between which a line may end: behind =, + and commas, as in print. Together they are the formula. */
    fun pieces(tex: String): List<String> {
        if ((draw(tex, false)?.width ?: 0.0) < 8 || whole.containsMatchIn(tex)) return listOf(tex)
        val out = ArrayList<String>(); val now = StringBuilder()
        var depth = 0; var round = 0; var before = ""
        for (t in tokens(tex)) {
            now.append(t); if (t.isBlank()) continue
            when {
                t == "{" || t == "\\left" || t.startsWith("\\begin{") -> depth++
                t == "}" || t == "\\right" || t.startsWith("\\end{") -> depth--
                t == "(" || t == "[" || t == "\\{" -> round++
                t == ")" || t == "]" || t == "\\}" -> round--
            }
            val ends = depth == 0 && before != "^" && before != "_" && (t in relations || t == "," && round == 0 || t in signs && before.isNotEmpty() && before !in relations && before !in signs && before !in "([,")
            if (ends) { out += now.toString(); now.clear() }
            before = t
        }
        if (now.isNotBlank()) out += now.toString() else if (out.isNotEmpty()) out[out.size - 1] += now.toString()
        return out.takeIf { all -> all.all { draw(part(it), false) != null } } ?: listOf(tex)
    }
    /** With something behind its last sign, so that the sign keeps its distance. */
    fun part(piece: String) = if (tokens(piece.trimEnd()).lastOrNull().let { it in relations || it in signs || it == "," }) "$piece{}" else piece
}

/**
 * Formulas in Markdown: $x$, \(x\), $$x$$, \[x\] and a bare \begin{align}. Nothing inside them is read as Markdown.
 * @param end the length of the text while more of it is coming. A formula that is open there shows as far as it goes.
 */
class Maths(private val end: Int? = null) : Parser.ParserExtension {
    override fun extend(b: Parser.Builder) {
        b.customBlockParserFactory(::start)
        b.customInlineContentParserFactory(object : InlineContentParserFactory {
            override fun getTriggerCharacters() = setOf('$', '\\')
            override fun create() = InlineContentParser { inline(it) }
        })
    }
    fun open(spans: List<SourceSpan>) = end != null && spans.lastOrNull()?.let { it.inputIndex + it.length >= end } == true

    private fun inline(p: InlineParserState): ParsedInline? {
        val s = p.scanner(); val begin = s.position(); val before = s.peekPreviousCodePoint()
        val close = when { s.next("$$") -> "$$"; s.next('$') -> "$"; s.next("\\(") -> "\\)"; s.next("\\[") -> "\\]"; else -> return ParsedInline.none() }
        val dollar = close[0] == '$'; val single = close == "$"; val own = close == "$$" || close == "\\]"
        if (dollar && (before == '$'.code || Character.isLetterOrDigit(before) || s.peek() == '$')) return ParsedInline.none()
        val from = s.position(); val spaced = s.peek().isWhitespace()
        while (s.hasNext()) {
            val at = s.position(); val last = s.peekPreviousCodePoint()
            if (s.next(close)) {
                val tex = s.getSource(from, at).content
                if (single && (Character.isWhitespace(last) != spaced || spaced && !clear(tex) || !ends(s)) || !Tex.likely(tex, dollar, if (close == "\\]") 2 else 4)) return ParsedInline.none()
                val source = s.getSource(begin, s.position()).content; val t = Tex.clean(tex)
                return if (Tex.draw(t, own) != null) ParsedInline.of(Formula(t, own, source), s.position()) else if (single) ParsedInline.none() else ParsedInline.of(CodeNode(source), s.position())
            }
            if (single && s.peek() == '$') return ParsedInline.none()
            if (s.peek() == '\\') s.next()
            if (s.hasNext()) s.next()
        }
        val rest = s.getSource(from, s.position())
        if (!open(rest.sourceSpans) || single && !(sure.containsMatchIn(rest.content) && Tex.likely(rest.content, true))) return ParsedInline.none()
        return ParsedInline.of(Formula(Tex.begun(rest.content, own).orEmpty(), own, s.getSource(begin, s.position()).content), s.position())
    }
    /** Models also write $ x $. There it has to be plain that it is a formula, because "$ make" is a command and "$ 5" is money. */
    private fun clear(tex: String) = tex.trim().let { t -> t.length == 1 && t[0].isLetter() || sure.containsMatchIn(t) || calc.containsMatchIn(t) && !words.containsMatchIn(t) }
    /** Whether a dollar can end a formula here. Not in $A$B, $(date)-$(pwd) or ${A}/${B}, but in "the $n$th". */
    private fun ends(s: Scanner): Boolean {
        val next = s.peek(); if (!next.isLetterOrDigit() && next != '(' && next != '{') return true
        val at = s.position(); val some = buildString { while (length < 3 && s.hasNext()) { append(s.peek()); s.next() } }; s.setPosition(at)
        return ordinal.matchesAt(some, 0)
    }

    private fun start(state: ParserState, matched: MatchedBlockParser): BlockStart? {
        if (state.indent >= 4 && matched.matchedBlockParser.block !is Paragraph) return BlockStart.none()
        val line = state.line.content.toString(); val head = line.substring(state.nextNonSpaceIndex)
        val open = if (head.startsWith("$$")) "$$" else if (head.startsWith("\\[")) "\\[" else environment.matchAt(head, 0)?.value ?: return BlockStart.none()
        val close = when (open) { "$$" -> "$$"; "\\[" -> "\\]"; else -> "\\end" + open.substring(6) }
        val at = find(head, close, open.length)
        val rest = if (at < 0) "" else head.substring(at + close.length)
        val tex = head.substring(open.length, if (at < 0) head.length else at)
        if (!mark.matches(rest) || (at >= 0 || tex.isNotBlank()) && !Tex.likely(tex, at < 0) || tex.startsWith("$")) return BlockStart.none()
        return BlockStart.of(Lines(open, close, tex, at >= 0, rest)).atIndex(line.length)
    }
    private fun find(text: String, what: String, from: Int): Int { var i = from; while (i < text.length) { if (text.startsWith(what, i)) return i; i += if (text[i] == '\\') 2 else 1 }; return -1 }

    private companion object {
        val calc = Regex("[=<>+]")
        val words = Regex("[A-Za-z]{3,}")
        val sure = Regex("""\\[A-Za-z]|\^|_\{""")
        val ordinal = Regex("(?:th|st|nd|rd)(?![A-Za-z])")
        val environment = Regex("""\\begin\{(?:equation|align|gather|alignat|multline|eqnarray|cases|array|[pbvBV]?matrix)\*?\}""")
        val mark = Regex("""\s*[.,;:]?\s*""")
    }

    private inner class Lines(private val open: String, private val close: String, first: String, private var closed: Boolean, private var rest: String) : AbstractBlockParser() {
        private val block = FormulaBlock(); private val text = StringBuilder(first)
        override fun getBlock(): MarkdownBlock = block
        override fun tryContinue(state: ParserState): BlockContinue? {
            if (closed || state.isBlank) return BlockContinue.none()
            val line = state.line.content.toString().substring(state.index)
            val at = find(line, close, 0); if (at < 0) return BlockContinue.atIndex(state.index)
            text.append('\n').append(line, 0, at); rest = line.substring(at + close.length); closed = true
            return BlockContinue.finished()
        }
        // The first line comes here too, without what was taken from it.
        override fun addLine(line: SourceLine) { if (line.content.isNotEmpty()) text.append('\n').append(line.content) }
        override fun closeBlock() {
            val bare = open.startsWith("\\begin"); val end = if (closed) close else ""
            block.closed = closed; block.source = "$open$text$end"; block.tex = if (bare) block.source else text.toString()
            // A full stop goes into the formula, so that it does not stand in a line of its own.
            if (closed && rest.isNotBlank() && mark.matches(rest)) { block.tex += rest.trim(); rest = "" }
            block.rest = rest.trim()
        }
    }
}

private const val TAG = "formula"
/** KaTeX's letters are smaller than those of DM Sans at the same size. */
private const val SIZE = 1.1f
/** How far the middle of DM Sans's line is above its baseline, in parts of its size: (0.992 - 0.31) / 2. */
private const val MIDDLE = 0.341f

fun AnnotatedString.Builder.append(f: Formula, own: Boolean = false) {
    if (f.tex.isEmpty()) return
    val parts = if (own) listOf(f.tex) else Tex.pieces(f.tex)
    val (left, right) = when { f.source.startsWith("$$") -> "$$" to "$$"; f.source.startsWith("\\[") -> "\\[" to "\\]"; f.source.startsWith("\\(") -> "\\(" to "\\)"; f.source.startsWith("\\begin") -> "" to ""; else -> "$" to "$" }
    parts.forEachIndexed { i, p ->
        val id = (if (own) "=" else "-") + if (parts.size > 1) Tex.part(p) else p
        // Whoever copies the text gets the LaTeX. In one line, because a line break would part the box it stands for.
        pushStringAnnotation(TAG, id); appendInlineContent(id, ((if (i == 0) left else "") + p + if (i == parts.size - 1) right else "").replace('\n', ' ')); pop()
    }
}

/** Text that may have formulas in it. They stand on its baseline, and a line grows when one is tall. */
@Composable
fun Rich(text: AnnotatedString, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = colors.text, lines: Int = Int.MAX_VALUE) {
    val ids = remember(text) { text.getStringAnnotations(TAG, 0, text.length).map { it.item }.distinct() }
    if (ids.isEmpty()) return Text(text, modifier, style, color, lines)
    val density = LocalDensity.current; val context = LocalContext.current; val window = LocalWindowInfo.current.containerSize.width
    val content = remember(ids, style.fontSize, color, density, window) {
        RaTeXFontLoader.ensureLoaded(context)
        val room = with(density) { minOf(window.toFloat(), 720.dp.toPx()) - 52.dp.toPx() }
        ids.mapNotNull { id -> Tex.draw(id.substring(1), id[0] == '=', color.toArgb())?.let { id to inline(it, id[0] == '=', with(density) { style.fontSize.toPx() }, room, density) } }.toMap()
    }
    BasicText(text, modifier, style.copy(color = color, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None, LineHeightStyle.Mode.PerLine)), maxLines = lines, overflow = TextOverflow.Ellipsis, inlineContent = content)
}

private fun inline(list: DisplayList, own: Boolean, font: Float, room: Float, density: Density): InlineTextContent {
    // One that is a little too wide gets smaller, by a fifth at most if it can be pushed aside.
    val fit = (room / (list.width.toFloat() * font * SIZE)).coerceIn(if (own) 0.8f else 0.3f, 1f)
    val r = RaTeXRenderer(list, font * SIZE * fit, RaTeXFontLoader::getTypeface)
    // Compose can centre a box on the line but not hang one on the baseline. So the box reaches as far down from the middle as up.
    val middle = font * MIDDLE; val half = maxOf(r.heightPx - middle, r.depthPx + middle)
    return with(density) {
        InlineTextContent(Placeholder(r.widthPx.toSp(), (2 * half).toSp(), PlaceholderVerticalAlign.TextCenter)) {
            Spacer(Modifier.fillMaxSize().drawBehind { translate(0f, half + middle - r.heightPx) { drawIntoCanvas { r.draw(it.nativeCanvas) } } })
        }
    }
}
