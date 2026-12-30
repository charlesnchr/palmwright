package app.palmwright

import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.palmwright.ui.Appearance
import app.palmwright.ui.Block
import app.palmwright.ui.Dark
import app.palmwright.ui.Markdown
import app.palmwright.ui.Tex
import app.palmwright.ui.Theme
import app.palmwright.ui.blocks
import app.palmwright.ui.colors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Formulas in what a model writes. Needs no server and no model. */
@RunWith(AndroidJUnit4::class)
class MathsTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext.app
    @Before fun load() = Tex.load(app)

    /** The blocks in short. A formula in a line stands in ⟨⟩, and |  is where a long one may end a line. */
    private fun outline(text: String, growing: Boolean = false) = blocks(text, Dark, growing).joinToString(" / ", transform = ::say)
    private fun say(b: Block): String = when (b) {
        is Block.Para -> say(b.text); is Block.Head -> "#" + say(b.text); is Block.Maths -> "$$" + b.text.getStringAnnotations("formula", 0, b.text.length).single().item.substring(1)
        is Block.Fence -> "`${b.language}`${b.code}"; is Block.Items -> b.items.joinToString(" ", "[", "]") { e -> e.blocks.joinToString(" / ", transform = ::say) }
        is Block.Quote -> b.blocks.joinToString(" / ", ">", transform = ::say); is Block.Grid -> b.rows.joinToString(" ; ") { r -> r.joinToString(" , ") { say(it) } }; Block.Rule -> "---"
    }
    private fun say(t: androidx.compose.ui.text.AnnotatedString): String {
        val out = StringBuilder(); var at = 0
        for (f in t.getStringAnnotations("formula", 0, t.length)) { out.append(t.text, at, f.start); if (out.endsWith("⟩") && f.start == at) { out.setLength(out.length - 1); out.append("|") } else out.append("⟨"); out.append(f.item.substring(1)).append("⟩"); at = f.end }
        return out.append(t.text, at, t.length).toString().replace("\u2060", "")
    }
    private fun check(vararg pairs: Pair<String, String>) {
        val wrong = pairs.mapNotNull { (text, want) -> outline(text).takeIf { it != want }?.let { "$text\n    is     $it\n    not    $want" } }
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
    }

    @Test fun findsFormulas() = check(
        "Let \$x^2\$ be." to "Let ⟨x^2⟩ be.",
        "So \\(a_1 * b_1 * c_1\\) holds." to "So ⟨a_1 * b_1 * c_1⟩ holds.",
        "**Area:** \$A = \\pi r^2\$." to "Area: ⟨A = \\pi r^2⟩.",
        "The \$n\$th and (\$k\$-th) one, \$x\$, \$y\$; \$z\$!" to "The ⟨n⟩th and (⟨k⟩-th) one, ⟨x⟩, ⟨y⟩; ⟨z⟩!",
        "\$\$\nE = mc^2\n\$\$" to "\$\$E = mc^2",
        "\\[ \\int_0^1 x\\,dx = \\frac{1}{2} \\]" to "\$\$\\int_0^1 x\\,dx = \\frac{1}{2}",
        "It is\n\\[\nx = 1\n\\]\nand so on." to "It is / \$\$x = 1 / and so on.",
        "We get \$\$x = 1\$\$ from it." to "We get / \$\$x = 1 / from it.",
        "\$\$x = 1\$\$." to "\$\$x = 1.",
        "\$\$x\n= 1\$\$ where \$x\$ is new" to "\$\$x\n= 1 / where ⟨x⟩ is new",
        "\\begin{align}\na &= b \\\\\n&= c\n\\end{align}" to "\$\$\\begin{align*}\na &= b \\\\\n&= c\n\\end{align*}",
        "1. First:\n   \$\$\n   x = 1\n   \$\$\n2. Then \$y\$" to "[First: / \$\$x = 1 Then ⟨y⟩]",
        "> \$\$\n> x\n> \$\$" to ">\$\$x",
        "# On \$x^2\$" to "#On ⟨x^2⟩",
        "| a | b |\n| - | - |\n| \$x_1\$ | \$\\|v\\|\$ |" to "a , b ; ⟨x_1⟩ , ⟨|v|⟩",
        "```math\nx^2\n```" to "\$\$x^2",
        "\$\$\nx = 5 % of it\n\\label{eq:a}\n\$\$" to "\$\$x = 5 \\% of it",
        "\$\$\n- a\n+ b\n= c\n\$\$" to "\$\$- a\n+ b\n= c",
        "\$P(A \\mid B)\$ and \\(\\text{speed of light}\\)" to "⟨P(A \\mid B)⟩ and ⟨\\text{speed of light}⟩",
        "Maps \$ \\mathbf{x} \$ to \$ K \$ classes, \$ a = b \$." to "Maps ⟨\\mathbf{x}⟩ to ⟨K⟩ classes, ⟨a = b⟩.",
        "\$x_1, x_2, \\dots, x_n, y_1, y_2, \\dots, y_n\$" to "⟨x_1,{}| x_2,{}| \\dots,{}| x_n,{}| y_1,{}| y_2,{}| \\dots,{}| y_n⟩",
        "\$f(a, b) = \\frac{a + b}{a - b} + g(a, b) \\cdot x^{a + b}\$" to "⟨f(a, b) ={}| \\frac{a + b}{a - b} +{}| g(a, b) \\cdot x^{a + b}⟩",
    )

    @Test fun leavesTheRestAlone() = check(
        "It costs \$5 and then \$10." to "It costs \$5 and then \$10.",
        "From \$5-\$10 or US\$3" to "From \$5-\$10 or US\$3",
        "Set \$HOME and \$PATH." to "Set \$HOME and \$PATH.",
        "In \$HOME/\$USER or \$HOME:\$PATH" to "In \$HOME/\$USER or \$HOME:\$PATH",
        "Is \$HOME\$ one?" to "Is \$HOME\$ one?",
        "Either \$5 for this or that for 10\$ more" to "Either \$5 for this or that for 10\$ more",
        "`\$x\$` and `\\(y\\)`" to "\u2009\$x\$\u2009 and \u2009\\(y\\)\u2009",
        "```sh\necho \$x \$\$ \\[ \\]\n```" to "`sh`echo \$x \$\$ \\[ \\]",
        "Costs \\\$5 \\* 3 \\[sic\\] \\(optional\\)" to "Costs \$5 * 3 [sic] (optional)",
        "\\[Note\\] and \\[link\\](here)" to "[Note] and [link](here)",
        "\$\$ is the pid of the shell\n\nMore." to "\$\$ is the pid of the shell / More.",
        "\$\$\nx = 1\n\nNever closed." to "\$\$ x = 1 / Never closed.",
        "\\[ \\nosuchthing{x} \\]" to "`latex`\\[ \\nosuchthing{x} \\]",
        "See \\(\\nosuchthing{x}\\)." to "See \u2009\\(\\nosuchthing{x}\\)\u2009.",
        "Type \$ make all \$ or \$ export A=1 then \$ ls" to "Type \$ make all \$ or \$ export A=1 then \$ ls",
        "To backup-\$(date)-\$(hostname).tar in \${HOME}/\${USER}" to "To backup-\$(date)-\$(hostname).tar in \${HOME}/\${USER}",
        "Pay \$ 5 or \$ 10 a day" to "Pay \$ 5 or \$ 10 a day",
        "\$\\nosuchthing\$" to "\$\\nosuchthing\$",
        "awk '{print \$1, \$2}' file" to "awk '{print \$1, \$2}' file",
    )

    private val long = """
        |## Quadratic equations
        |
        |For ${'$'}a \neq 0${'$'} the equation ${'$'}ax^2 + bx + c = 0${'$'} has the discriminant ${'$'}D = b^2 - 4ac${'$'}. Its roots are
        |
        |${'$'}${'$'}
        |x_{1,2} = \frac{-b \pm \sqrt{b^2 - 4ac}}{2a}
        |${'$'}${'$'}
        |
        |1. **If** ${'$'}D > 0${'$'}: two real roots, whose sum is ${'$'}x_1 + x_2 = -\frac{b}{a}${'$'} and whose product is ${'$'}x_1 x_2 = \frac{c}{a}${'$'}.
        |2. If \(D = 0\): one, at \(x = -\tfrac{b}{2a}\).
        |
        |\[
        |\begin{aligned}
        |\int_0^\infty e^{-x^2}\,dx &= \frac{\sqrt{\pi}}{2} \\
        |\sum_{k=1}^{n} k^2 &= \frac{n(n+1)(2n+1)}{6}
        |\end{aligned}
        |\]
        |
        || Term | Value |
        || --- | --- |
        || ${'$'}\binom{n}{k}${'$'} | ${'$'}\frac{n!}{k!(n-k)!}${'$'} |
        |
        |${'$'}${'$'}
        |A = \begin{pmatrix} 1 & 2 \\ 3 & 4 \end{pmatrix}, \quad \det A = -2, \quad f(x) = \begin{cases} x^2 & \text{if } x \ge 0 \\ -x & \text{otherwise} \end{cases}
        |${'$'}${'$'}
        |
        |A long one in a line: ${'$'}\mathbb{E}[X] = \sum_{i=1}^{n} x_i p_i = x_1 p_1 + x_2 p_2 + \dots + x_n p_n \le \max_i x_i${'$'}, which has to end lines.
        |""".trimMargin()

    /** As it comes from the model, a letter at a time. No LaTeX shows on the way, and nothing that was drawn goes away again. */
    @Test fun growsWithoutShowingLatex() {
        val show = Regex("""\\[a-zA-Z]+|\$\$|\\\[|\\\(""")
        val bad = ArrayList<String>(); var most = 0.0; var last = -1
        for (n in 1..long.length) {
            val t = System.nanoTime(); val all = blocks(long.take(n), Dark, true); most = maxOf(most, (System.nanoTime() - t) / 1e6)
            fun texts(b: Block): List<String> = when (b) { is Block.Para -> listOf(say(b.text)); is Block.Head -> listOf(say(b.text)); is Block.Fence -> listOf(b.code); is Block.Items -> b.items.flatMap { it.blocks }.flatMap(::texts); is Block.Quote -> b.blocks.flatMap(::texts); is Block.Grid -> b.rows.flatten().map(::say); else -> emptyList() }
            all.flatMap(::texts).map { it.replace(Regex("⟨[^⟩]*⟩"), "") }.firstOrNull(show::containsMatchIn)?.let { bad += "$n: $it" }
            val formulas = all.count { it is Block.Maths }; if (formulas < last) bad += "$n: $formulas after $last"; last = formulas
        }
        Log.i("MathsTest", "${long.length} steps, the slowest took %.1f ms".format(most))
        assertTrue(bad.take(12).joinToString("\n", "\n"), bad.isEmpty()); assertEquals(outline(long), outline(long, true))
    }

    /** A line break in the text behind a formula parts the box that Compose keeps free for it, and it shows a gap. */
    @Test fun keepsAFormulaInOneBox() {
        val all = blocks(long, Dark).filterIsInstance<Block.Maths>(); assertEquals(3, all.size)
        all.forEach { assertTrue(it.text.text, '\n' !in it.text.text && it.text.text.first() in "$\\") }
    }

    /** Shows only what is given here, in place of the app. */
    private fun page(look: () -> Appearance = { Appearance.Dark }, text: () -> String) {
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)); Thread.sleep(2500)
        tools.runOnMainSync {
            val a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first() as ComponentActivity
            a.setContent { Theme(look()) { Column(Modifier.fillMaxSize().background(colors.screen).verticalScroll(rememberScrollState()).statusBarsPadding().padding(20.dp)) { SelectionContainer { Markdown(text(), growing = true) } } } }
        }
    }

    @Test fun copiesTheLatex() {
        page { "Let \$a^2\$ be.\n\n$$\n\\frac{a}{b}\n$$\n\nThe end." }
        val device = UiDevice.getInstance(tools)
        fun find(s: BySelector) = device.wait(Until.findObject(s), 5000) ?: throw AssertionError("Not on the screen: $s")
        // On the first word, not on the formula in the middle of the line.
        find(By.textStartsWith("Let")).visibleBounds.let { b -> device.swipe(b.left + 20, b.centerY(), b.left + 20, b.centerY(), 120) }
        find(By.text("Select all")).click(); find(By.text("Copy")).click(); Thread.sleep(500)
        var got = ""; tools.runOnMainSync { got = app.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text.toString() }
        assertEquals("Let \$a^2\$ be. $$\\frac{a}{b}$$ The end.", got.replace(Regex("\\s+"), " "))
    }

    @Test fun drawsThem() {
        var text by mutableStateOf(""); var look by mutableStateOf(Appearance.Dark)
        page({ look }) { text }
        val shots = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }
        fun shot(name: String) { Thread.sleep(400); tools.uiAutomation.takeScreenshot()?.let { b -> File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        for (n in listOf("x_{1,2} = \\frac{-b", "\\frac{\\sqrt", "sum_{k=1}")) { text = long.take(long.indexOf(n) + n.length); shot("maths-grows-${text.length}") }
        text = long; shot("maths-dark"); look = Appearance.Light; shot("maths-light")
    }
}
