package app.palmwright

import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import app.palmwright.data.Answer
import app.palmwright.data.Words
import app.palmwright.run.ServerState
import app.palmwright.ui.Appearance
import app.palmwright.ui.Block
import app.palmwright.ui.Dark
import app.palmwright.ui.blocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.util.regex.Pattern

/**
 * Uses the app as a person would and keeps pictures of what it shows, in Android/data/app.palmwright/files/shots.
 * It needs server/engine-llama.ts on the computer behind the emulator: -e engine 10.0.2.2:4190
 */
@RunWith(AndroidJUnit4::class)
class UseTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(tools)
    private val app = tools.targetContext.app
    private val args = InstrumentationRegistry.getArguments()
    private val shots = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }

    @Before fun start() {
        val engine = args.getString("engine") ?: "10.0.2.2:4190"
        app.settings.welcomed = true
        tools.uiAutomation.grantRuntimePermission("app.palmwright", "android.permission.POST_NOTIFICATIONS")
        tools.runOnMainSync { app.settings.ask = false; app.settings.think = false; app.settings.appearance = if (args.getString("look") == "light") Appearance.Light else Appearance.Dark }
        if (app.settings.engine != engine) { app.settings.engine = engine; tools.runOnMainSync { app.server.restart() }; Thread.sleep(1500) }
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        until("the server is ready", 40_000) { app.server.state is ServerState.Ready && app.store.listed && app.store.engine.on }
        if (app.settings.share) { tools.runOnMainSync { app.settings.share = false; app.share() }; Thread.sleep(1500) } // From a run that failed.
    }

    private fun until(what: String, ms: Long = 15_000, yes: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { var ok = false; tools.runOnMainSync { ok = yes() }; if (ok) return; Thread.sleep(80) }
        shot("failed"); throw AssertionError("Not in time: $what. ${app.server.state} ${app.server.log.takeLast(5)}")
    }
    private fun find(s: BySelector, ms: Long = 8000): UiObject2 {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { tools.uiAutomation.clearCache(); device.findObject(s)?.let { return it }; Thread.sleep(120) }
        shot("failed"); throw AssertionError("Not on the screen: $s. There is: " + device.findObjects(By.pkg("app.palmwright")).mapNotNull { it.text ?: it.contentDescription }.joinToString(" | "))
    }
    private fun text(t: String) = find(By.text(t))
    private fun with(t: String) = find(By.text(Pattern.compile("(?s).*${Pattern.quote(t)}.*")))
    private fun label(t: String) = find(By.desc(t))
    private fun shot(name: String) { Thread.sleep(350); tools.uiAutomation.takeScreenshot()?.let { b -> File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    private fun say(t: String, send: Boolean = true) { find(By.clazz("android.widget.EditText")).text = t; if (send) label("Send").click() }
    private fun idle(ms: Long = 60_000) { Thread.sleep(700); until("the agent is done", ms) { app.store.threads.values.none { it.running } } }
    private fun shell(c: String) = ParcelFileDescriptor.AutoCloseInputStream(tools.uiAutomation.executeShellCommand(c)).bufferedReader().readText()

    /** The engine on the computer writes down what it was told: rest 15, then rest 600. */
    @Test fun leavingTheAppGivesTheMemoryBack() {
        Thread.sleep(500); device.pressHome(); until("the app is out of sight") { !app.visible }; Thread.sleep(800)
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); until("the app is back") { app.visible }; Thread.sleep(800)
    }

    /** Asks as another app would: at the open port, with the key from the settings. "refused" if nobody listens. */
    private fun chat(key: String) = try {
        (URL("http://127.0.0.1:4180/v1/chat/completions").openConnection() as HttpURLConnection).run {
            connectTimeout = 2000; readTimeout = 60_000; doOutput = true; setRequestProperty("Authorization", "Bearer $key"); setRequestProperty("Content-Type", "application/json")
            outputStream.use { it.write("""{"messages":[{"role":"user","content":"Say only: hello"}]}""".toByteArray()) }
            "$responseCode " + (if (responseCode < 400) inputStream else errorStream).bufferedReader().readText()
        }
    } catch (e: ConnectException) { "refused" }

    @Test fun otherAppsMayUseTheModel() {
        val key = app.settings.shareKey; val shown = { "Other apps can use the model" in shell("dumpsys notification --noredact") }
        assertEquals("refused", chat(key)); assertTrue(!shown())
        label("More").click(); text("Settings").click(); text("Let other apps use the model").click(); Thread.sleep(500); shot("share")
        text("Turn on").click(); text("Turn off"); Thread.sleep(500); shot("share-on")
        device.pressHome(); until("the app is out of sight") { !app.visible }; Thread.sleep(3000)
        val said = chat(key); assertTrue(said, said.startsWith("200 ") && "hello" in said.lowercase() && "\"finish_reason\":\"stop\"" in said)
        assertTrue(chat("wrong").startsWith("401 ")); assertTrue(shown())
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); until("the app is back") { app.visible }
        // It stays on when the server starts again, and ends at once when it is turned off.
        tools.runOnMainSync { app.server.restart() }; Thread.sleep(1500); until("the server is ready", 20_000) { app.server.state is ServerState.Ready && app.store.engine.on }; Thread.sleep(700)
        assertTrue(chat(key).startsWith("200 "))
        text("Turn off").click(); text("Turn on"); Thread.sleep(1500)
        assertEquals("refused", chat(key)); assertTrue(!shown())
    }

    @Test fun writesAndRunsAProgram() {
        shot("home-first")
        text("New thread").click(); with("What shall we make?"); shot("new")
        say("Write a Python script primes.py that prints the first 15 primes, run it and show me the output."); Thread.sleep(2500); shot("chat-working")
        idle(); Thread.sleep(500); shot("chat-done")
        assertTrue(File(app.linux.projects, "scratch/primes.py").exists())
        with("Worked for").click(); Thread.sleep(500); shot("chat-open")
        find(By.text(Pattern.compile("Wrote"))).click(); Thread.sleep(500); shot("chat-file")
        label("More").click(); shot("chat-menu"); text("Changes").click(); Thread.sleep(800); shot("changes")
        device.pressBack(); Thread.sleep(500); device.pressBack(); Thread.sleep(600); shot("home")
    }

    @Test fun writesFormulas() {
        text("New thread").click(); say("Without files or tools: what is the softmax function, and what is its gradient?")
        fun said() = app.store.threads.values.maxByOrNull { it.created }?.messages.orEmpty().filterIsInstance<Answer>().flatMap { it.parts }.filterIsInstance<Words>().joinToString("\n") { it.text }
        until("a formula has begun", 60_000) { Regex("""\$\$[^$]*\\frac""").containsMatchIn(said()) }; shot("maths-chat-working")
        idle(90_000); shot("maths-chat")
        assertTrue(said(), blocks(said(), Dark).any { it is Block.Maths })
    }

    @Test fun plansSearchesAndEdits() {
        text("New thread").click()
        say("Make a todo list with three steps, then: create hello.py with a greet(name) function, change the greeting in it with the edit tool from Hello to Hej, run it, and search the web for the latest Python release. Be brief.")
        Thread.sleep(6000); shot("plan-working"); idle(90_000); shot("plan-done")
        with("Worked for").click(); Thread.sleep(600); shot("plan-open")
        assertTrue(File(app.linux.projects, "scratch/hello.py").readText().contains("Hej"))
    }

    @Test fun asksBeforeItRunsACommand() {
        text("New thread").click(); text("Auto").click()
        say("Run the command uname -a and tell me the kernel version in one sentence."); with("Run this command?"); shot("ask")
        text("Allow").click(); idle(); shot("ask-done")
        var asks = 1; tools.runOnMainSync { asks = app.store.asks.size }; assertEquals(0, asks)
        tools.runOnMainSync { app.settings.ask = false }
    }

    @Test fun showsFilesTerminalAndSettings() {
        File(app.linux.projects, "scratch/src").mkdirs()
        File(app.linux.projects, "scratch/src/fib.py").writeText("from functools import cache\n\n@cache\ndef fib(n: int) -> int:\n    \"\"\"The n-th Fibonacci number.\"\"\"\n    return n if n < 2 else fib(n - 1) + fib(n - 2)\n\nprint([fib(k) for k in range(12)])  # up to 89\n")
        text("New thread").click(); label("Files").click(); text("src").click(); shot("files"); with("fib.py").click(); shot("file")
        repeat(2) { device.pressBack(); Thread.sleep(400) }
        label("Terminal").click(); Thread.sleep(1500)
        device.executeShellCommand("input text ls%s-la%s/%s|%shead%s-5;python3%ssrc/fib.py"); device.pressEnter(); Thread.sleep(1200); shot("terminal")
        device.pressBack(); Thread.sleep(400); device.pressBack(); Thread.sleep(400)
        repeat(3) { if (device.findObject(By.text("Settings")) == null && device.findObject(By.desc("Search")) == null) { device.pressBack(); Thread.sleep(500) } }
        label("More").click(); text("Settings").click(); Thread.sleep(600); shot("settings")
    }

    @Test fun forgetsThatAThreadIsNewOnceItWasRead() {
        text("New thread").click(); say("Say only: hello"); idle(); device.pressBack(); find(By.desc("Search"))
        val it = app.store.threads.values.maxBy { it.created }
        Thread.sleep(800); assertTrue(!it.unseen)
        tools.runOnMainSync { app.server.restart() }; Thread.sleep(1500)
        until("the server is ready", 20_000) { app.server.state is ServerState.Ready && app.store.engine.on }; Thread.sleep(1200)
        assertTrue("it counts as new again after a restart", !it.unseen)
    }

    @Test fun stopsWhenItIsTold() {
        text("New thread").click(); say("Count from 1 to 500 in your answer, one number on each line. Use no tools.")
        Thread.sleep(3500); label("Stop").click(); idle(10_000); shot("stopped"); with("Stopped")
        say("Never mind the numbers. Answer only with the word ok."); idle(); shot("stopped-then")
    }

    @Test fun thinksAndAsksBack() {
        text("New thread").click(); text("Fast").click()
        say("Use the question tool to ask me whether I like red or blue better. Then tell me what I chose, in one short sentence.")
        find(By.text(Pattern.compile("(?i)red")), 40_000); shot("question"); find(By.text(Pattern.compile("(?i)red"))).click(); idle(); shot("question-done"); with("Worked for").click(); Thread.sleep(500); shot("question-open")
    }

    @Test fun saysWhenThereIsNoEngine() {
        val was = app.settings.engine
        tools.runOnMainSync { app.settings.engine = "127.0.0.1:9"; app.server.restart() }
        try {
            Thread.sleep(1500); until("the server is ready") { app.server.state is ServerState.Ready && app.store.listed && !app.store.engine.on }
            shot("no-engine"); text("New thread").click(); say("Hello"); with("The model is not running"); shot("no-engine-chat")
        } finally { tools.runOnMainSync { app.store.threads.values.filter { it.running }.forEach(app.store::stop); app.settings.engine = was; app.server.restart() }; Thread.sleep(1500) }
    }

    @Test fun showsThatTheModelLoads() {
        app.settings.engine = args.getString("loads") ?: "10.0.2.2:4192"; tools.runOnMainSync { app.server.restart() }
        Thread.sleep(1500); until("the server is ready", 40_000) { app.server.state is ServerState.Ready && app.store.engine.on }
        text("New thread").click()
        say("What is 2 + 2? Only the number.")
        with("Loading"); until("it loads") { app.store.engine.state == "loading" && app.store.engine.read >= 3 }; shot("loading")
        idle()
    }

    /** An update of the app may bring a new system. The user's files and packages have to survive it. */
    @Test fun aNewSystemKeepsWhatTheUserAdded() {
        fun sh(c: String) = kotlinx.coroutines.runBlocking { app.linux.run(app.linux.projects, "/bin/sh", "-c", c) }
        sh("apk add zstd; mkdir -p keep; echo mine > keep/file")
        File(app.filesDir, "linux.version").writeText("old"); File(app.linux.root, "etc/old").writeText("old")
        tools.runOnMainSync { app.server.restart() }
        Thread.sleep(1000); until("the new system is in place", 40_000) { app.server.state is ServerState.Ready && app.linux.ready }
        assertTrue(!File(app.linux.root, "etc/old").exists())
        val end = System.currentTimeMillis() + 20_000
        while (sh("zstd --version").first != 0 && System.currentTimeMillis() < end) Thread.sleep(500)
        assertEquals(0, sh("zstd --version").first)
        assertEquals("mine", sh("cat keep/file").second.trim())
        assertTrue(!File(app.filesDir, "linux.new").exists())
        sh("rm -r keep; apk del zstd")
    }

    /** A service can have hundreds of models, and the list shows 30. */
    @Test fun findsAModelAmongHundreds() {
        val names = (1..400).map { "maker/model-$it" } + "maker/last:free"
        val body = names.joinToString(",", "{\"data\":[", "]}") { "{\"id\":\"$it\"}" }
        val (was, used) = app.settings.remote to app.settings.useRemote
        java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1")).use { s ->
            kotlin.concurrent.thread(isDaemon = true) { runCatching { while (true) s.accept().use { c ->
                c.getInputStream().bufferedReader().let { r -> while (!r.readLine().isNullOrEmpty()) Unit }
                c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
            } } }
            try {
                tools.runOnMainSync { app.settings.remote = null; app.settings.useRemote = false }
                label("More").click(); text("Settings").click(); text("Model on another computer").click()
                find(By.clazz("android.widget.EditText")).text = "http://127.0.0.1:${s.localPort}/v1"
                text("Find models").click(); text("maker/model-1"); shot("models-many")
                device.findObjects(By.clazz("android.widget.EditText"))[2].text = ":FREE"
                text("maker/last:free").click(); shot("models-found"); text("Use this model").click()
                until("the model is chosen") { app.settings.model.id == "maker/last:free" }
            } finally { tools.runOnMainSync { app.settings.remote = was; app.settings.useRemote = used; app.server.restart() }; Thread.sleep(1500) }
        }
    }

    @Test fun lightLook() {
        tools.runOnMainSync { app.settings.appearance = Appearance.Light }
        try { Thread.sleep(400); shot("home-light"); device.findObject(By.text(Pattern.compile("(?i).*primes.*")))?.click(); Thread.sleep(1200); shot("chat-light") } finally { tools.runOnMainSync { app.settings.appearance = Appearance.Dark } }
    }
}
