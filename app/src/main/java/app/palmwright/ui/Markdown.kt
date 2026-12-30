package app.palmwright.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as TextNode
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

/** Markdown as plain values. Those that stay the same while a reply grows are not drawn again. */
@Immutable
sealed class Block {
    data class Para(val text: AnnotatedString) : Block()
    data class Head(val level: Int, val text: AnnotatedString) : Block()
    data class Fence(val code: String, val language: String) : Block()
    data class Items(val numbers: Int?, val tight: Boolean, val items: List<Entry>) : Block()
    data class Quote(val blocks: List<Block>) : Block()
    /** On lines of its own. The text holds only the formula. */
    data class Maths(val text: AnnotatedString) : Block()
    data class Grid(val rows: List<List<AnnotatedString>>) : Block()
    data object Rule : Block()
}
data class Entry(val done: Boolean?, val blocks: List<Block>)

private val extensions = listOf(TablesExtension.create(), StrikethroughExtension.create(), AutolinkExtension.create(), TaskListItemsExtension.create())
private val parser = Parser.builder().extensions(extensions + Maths()).build()
private val plain = Parser.builder().extensions(extensions).build()
private val Node.children get() = generateSequence(firstChild) { it.next }

/** @param growing whether more of the text is coming. Then a formula at its end shows as far as it goes. */
fun blocks(text: String, c: Colors, growing: Boolean = false): List<Block> {
    if (!growing) return blocks(parser.parse(text), c, null)
    val maths = Maths(text.trimEnd().length)
    return blocks(Parser.builder().extensions(extensions + maths).includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build().parse(text), c, maths)
}
private fun blocks(n: Node, c: Colors, growing: Maths?): List<Block> = n.children.flatMap { block(it, c, growing) }.toList()

private fun block(n: Node, c: Colors, growing: Maths?): List<Block> = when (n) {
    is Paragraph -> paragraph(n, c)
    is FormulaBlock -> formula(n, c, growing)
    is Heading -> listOf(Block.Head(n.level, inline(n.children, c)))
    is FencedCodeBlock -> n.info.orEmpty().substringBefore(' ').trim().let { l -> if (l == "math") maths(n.literal, n.literal) else listOf(Block.Fence(n.literal.trimEnd('\n'), l)) }
    is IndentedCodeBlock -> listOf(Block.Fence(n.literal.trimEnd('\n'), ""))
    is HtmlBlock -> listOf(Block.Fence(n.literal.trimEnd('\n'), "html"))
    is BulletList -> listOf(Block.Items(null, n.isTight, n.children.filterIsInstance<ListItem>().map { entry(it, c, growing) }.toList()))
    is OrderedList -> listOf(Block.Items(n.markerStartNumber ?: 1, n.isTight, n.children.filterIsInstance<ListItem>().map { entry(it, c, growing) }.toList()))
    is BlockQuote -> listOf(Block.Quote(blocks(n, c, growing)))
    is ThematicBreak -> listOf(Block.Rule)
    is TableBlock -> listOf(Block.Grid(n.children.flatMap { it.children }.filterIsInstance<TableRow>().map { r -> r.children.filterIsInstance<TableCell>().map { inline(it.children, c) }.toList() }.toList()))
    else -> emptyList()
}
private fun maths(tex: String, source: String): List<Block> {
    val t = Tex.clean(tex)
    return listOf(if (Tex.draw(t, true) != null) Block.Maths(buildAnnotatedString { append(Formula(t, true, source), true) }) else Block.Fence(source.trim(), "latex"))
}
private fun formula(n: FormulaBlock, c: Colors, growing: Maths?): List<Block> = when {
    n.closed -> maths(n.tex, n.source) + if (n.rest.isEmpty()) emptyList() else blocks(n.rest, c)
    growing?.open(n.sourceSpans) == true -> listOfNotNull(Tex.begun(n.tex, true)?.let { t -> Block.Maths(buildAnnotatedString { append(Formula(t, true, n.source), true) }) })
    else -> blocks(plain.parse(n.source), c, null)
}
/** A formula with $$ in the middle of a paragraph parts it. */
private fun paragraph(n: Paragraph, c: Colors): List<Block> {
    val out = ArrayList<Block>(); var line = ArrayList<Node>()
    fun end() { if (line.any { it !is SoftLineBreak && (it !is TextNode || it.literal.isNotBlank()) }) out += Block.Para(inline(line.dropWhile { it is SoftLineBreak }.asSequence(), c).trim()); line = ArrayList() }
    for (m in n.children) if (m is Formula && m.own) { end(); if (m.tex.isNotEmpty()) out += Block.Maths(buildAnnotatedString { append(m, true) }) } else line += m
    end(); return out
}
private fun AnnotatedString.trim(): AnnotatedString = indexOfFirst { it != ' ' }.let { a -> if (a < 0) this else subSequence(a, indexOfLast { it != ' ' } + 1) }
private fun entry(n: ListItem, c: Colors, growing: Maths?) = Entry((n.firstChild as? TaskListItemMarker)?.isChecked ?: (n.firstChild?.firstChild as? TaskListItemMarker)?.isChecked, blocks(n, c, growing))

private fun inline(nodes: Sequence<Node>, c: Colors): AnnotatedString = buildAnnotatedString {
    fun put(m: Node) {
        when (m) {
            // "the $n$th" stays in one piece.
            is TextNode -> { if (m.previous is Formula && m.literal.firstOrNull()?.isLetter() == true) append('\u2060'); append(m.literal) }
            is Formula -> append(m)
            is SoftLineBreak -> append(' ')
            is HardLineBreak -> append('\n')
            is org.commonmark.node.Code -> { pushStyle(SpanStyle(fontFamily = Mono, fontSize = 0.87.em, background = c.raised, color = c.text)); append("\u2009" + m.literal + "\u2009"); pop() }
            is StrongEmphasis -> { pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold)); m.children.forEach(::put); pop() }
            is Emphasis -> { pushStyle(SpanStyle(fontStyle = FontStyle.Italic)); m.children.forEach(::put); pop() }
            is Strikethrough -> { pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = c.soft)); m.children.forEach(::put); pop() }
            is Link -> {
                val style = TextLinkStyles(SpanStyle(color = c.accent), pressedStyle = SpanStyle(color = c.accent, background = c.accentBack))
                if (m.destination.startsWith("http")) { pushLink(LinkAnnotation.Url(m.destination, style)); m.children.forEach(::put); pop() } else m.children.forEach(::put)
            }
            is Image -> append(m.title ?: m.children.filterIsInstance<TextNode>().joinToString("") { it.literal }.ifEmpty { m.destination })
            is HtmlInline -> append(m.literal)
            is TaskListItemMarker -> {}
            else -> m.children.forEach(::put)
        }
    }
    nodes.forEach(::put)
}

@Composable
fun Markdown(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = colors.text, growing: Boolean = false) {
    val c = colors
    Blocks(remember(text, c, growing) { blocks(text, c, growing) }, modifier, style, color)
}

@Composable
private fun Blocks(all: List<Block>, modifier: Modifier, style: TextStyle, color: Color, gap: androidx.compose.ui.unit.Dp = 11.dp) =
    Column(modifier, Arrangement.spacedBy(gap)) { for (b in all) One(b, style, color) }

@Composable
private fun One(b: Block, style: TextStyle, color: Color) {
    val c = colors
    when (b) {
        is Block.Para -> Rich(b.text, style = style, color = color)
        is Block.Maths -> Rich(b.text, Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp), style, color)
        is Block.Head -> Rich(b.text, Modifier.padding(top = if (b.level < 3) 8.dp else 4.dp), when (b.level) { 1 -> Type.title.copy(fontWeight = FontWeight.Bold); 2 -> Type.title.copy(fontSize = Type.title.fontSize * 0.93f); else -> Type.heading }, color)
        is Block.Fence -> Fence(b.code, b.language)
        is Block.Items -> Column(verticalArrangement = Arrangement.spacedBy(if (b.tight) 5.dp else 10.dp)) {
            b.items.forEachIndexed { i, e ->
                Row {
                    when {
                        e.done != null -> Box(Modifier.width(26.dp).height(24.dp), Alignment.CenterStart) { Icon(if (e.done) Icons.CircleCheck else Icons.Circle, 16.dp, if (e.done) c.good else c.faint) }
                        b.numbers != null -> Text("${b.numbers + i}.", Modifier.widthIn(min = 26.dp).padding(end = 6.dp), style, c.soft)
                        else -> Box(Modifier.width(20.dp).height(24.dp).padding(start = 5.dp), Alignment.CenterStart) { Dot(c.faint, 5.dp) }
                    }
                    Blocks(e.blocks, Modifier.weight(1f), style, color, 6.dp)
                }
            }
        }
        is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(c.edge))
            Blocks(b.blocks, Modifier.padding(start = 13.dp), style, c.soft)
        }
        is Block.Grid -> Column(Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, c.edge, RoundedCornerShape(12.dp)).horizontalScroll(rememberScrollState())) {
            val columns = b.rows.maxOfOrNull { it.size } ?: 0
            Row {
                for (k in 0 until columns) Column(Modifier.width(IntrinsicSize.Max).widthIn(max = 280.dp)) {
                    b.rows.forEachIndexed { r, row ->
                        Box(Modifier.fillMaxWidth().background(if (r == 0) c.raised else Color.Transparent).padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Rich(row.getOrElse(k) { AnnotatedString("") }.ifEmpty { AnnotatedString(" ") }, style = if (r == 0) Type.label else Type.small, color = color, lines = 1)
                        }
                        if (r < b.rows.size - 1) Line()
                    }
                }
            }
        }
        Block.Rule -> Line(Modifier.padding(vertical = 4.dp))
    }
}
private fun AnnotatedString.ifEmpty(or: () -> AnnotatedString) = if (isEmpty()) or() else this

@Composable
fun Fence(code: String, language: String, name: String? = null) {
    val c = colors
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name ?: language.ifEmpty { "text" }, Modifier.weight(1f), Type.tiny, c.faint, 1)
            CopyButton(code)
        }
        Line()
        Code(code, language)
    }
}

@Composable
fun CopyButton(text: String, label: String = "Copy") {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var done by remember { mutableStateOf(false) }
    IconButton(if (done) Icons.Check else Icons.Copy, label, color = if (done) colors.good else colors.faint, size = 15.dp, box = 34.dp) {
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Palmwright", text))); done = true; delay(1400); done = false }
    }
}
