package app.palmwright

import android.content.Intent
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import app.palmwright.run.Fetch
import app.palmwright.run.ServerState
import app.palmwright.ui.Appearance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/** Gets models as a person would, from the real place. Before the app starts: adb shell setprop debug.palmwright.chip SM8635. It loads about 1 GB.
 * [getsAModelOfManyFiles] is for MT6993 instead, and loads 20 GB. */
@RunWith(AndroidJUnit4::class)
class ShelfTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(tools)
    private val app = tools.targetContext.app
    private val shelf get() = app.engine.shelf ?: throw AssertionError("setprop debug.palmwright.chip SM8635 first, and end the app")
    private val offer get() = shelf.offers.minBy { it.bytes }
    private val folder = File(app.filesDir, "model")
    private val shots = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }

    private fun <T> main(what: () -> T): T { var t: T? = null; tools.runOnMainSync { t = what() }; @Suppress("UNCHECKED_CAST") return t as T }
    private fun until(what: String, ms: Long = 15_000, yes: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (main(yes)) return; Thread.sleep(80) }
        shot("shelf-failed"); throw AssertionError("Not in time: $what. ${main { shelf.fetches.toMap() }}")
    }
    private fun shot(name: String) { Thread.sleep(400); tools.uiAutomation.takeScreenshot()?.let { b -> File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    private fun text(t: String) = run {
        val end = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < end) { tools.uiAutomation.clearCache(); device.findObject(By.text(t))?.let { return@run it }; Thread.sleep(120) }
        shot("shelf-failed"); throw AssertionError("Not on the screen: $t")
    }
    private fun shell(c: String) = ParcelFileDescriptor.AutoCloseInputStream(tools.uiAutomation.executeShellCommand(c)).bufferedReader().readText()
    private fun open() { text("No model").click(); text("Get a model for this ${app.settings.device}").click() }
    private fun done() = (shelf.fetches[offer.file] as? Fetch.Running)?.done ?: 0

    @Before fun start() {
        app.settings.welcomed = true
        tools.uiAutomation.grantRuntimePermission("app.palmwright", "android.permission.POST_NOTIFICATIONS")
        main { shelf.offers.forEach { app.remove(it) }; app.settings.appearance = Appearance.Dark }
        until("the folder is empty") { shelf.here.isEmpty() && folder.listFiles().orEmpty().isEmpty() }
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        until("the server is ready", 90_000) { app.server.state is ServerState.Ready && app.store.listed }
    }
    @After fun end() { shell("svc wifi enable"); shell("svc data enable"); main { shelf.offers.forEach { app.remove(it) } }; Thread.sleep(500) }

    @Test fun getsAModelInPieces() {
        shot("shelf-home"); open(); text(offer.ref.name); shot("shelf-list")
        main { app.fetch(offer) }
        until("it loads", 30_000) { done() > 30_000_000 }; shot("shelf-loads")
        assertTrue("a notification says so", "Getting ${offer.ref.name}" in shell("dumpsys notification --noredact"))
        // Stop, and go on from there.
        main { shelf.stop(offer) }; until("it stopped") { !shelf.busy }
        val kept = main { shelf.kept(offer) }; assertTrue("$kept", kept > 30_000_000); shot("shelf-stopped")
        Thread.sleep(700); assertEquals("nothing more came", kept, main { shelf.kept(offer) })
        text("Go on").click(); until("it goes on", 30_000) { done() > kept }
        // The network goes away and comes back, with the app out of sight.
        device.pressHome(); shell("svc wifi disable"); shell("svc data disable"); Thread.sleep(4000)
        val cut = main { done() }; Thread.sleep(1500); assertEquals("the network is off", cut, main { done() })
        shell("svc wifi enable"); shell("svc data enable")
        until("it goes on after the network was gone", 90_000) { done() > cut + 5_000_000 }
        until("it is here", 420_000) { shelf.file(offer) != null }
        assertEquals(offer.bytes, File(folder, offer.file).length()); assertTrue(!File(folder, "${offer.file}.part").exists())
        assertEquals(listOf(offer.ref), main { app.settings.own }); assertEquals(offer.ref, main { app.settings.phone })
        until("the notification is gone") { "Getting ${offer.ref.name}" !in shell("dumpsys notification --noredact") }
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(800); shot("shelf-here")
        text("Delete").click(); text("Really delete").click(); until("it is gone") { shelf.file(offer) == null && app.engine.models.isEmpty() }
        assertTrue(folder.listFiles().orEmpty().isEmpty())
    }

    @Test fun getsAModelOfManyFiles() {
        val o = shelf.offers.firstOrNull { it.list != null } ?: return println("only with debug.palmwright.chip MT6993")
        val part = File(folder, "${o.file}.part"); val done = { (shelf.fetches[o.file] as? Fetch.Running)?.done ?: 0 }
        open(); text(o.ref.name); shot("big-list")
        main { app.fetch(o) }; until("it loads", 60_000) { done() > 300_000_000 }; shot("big-loads")
        main { shelf.stop(o) }; until("it stopped", 40_000) { !shelf.busy }
        val kept = main { shelf.kept(o) }; assertTrue("$kept", kept > 100_000_000); shot("big-stopped")
        text("Go on").click(); until("it goes on", 30_000) { done() > kept }
        shell("svc wifi disable"); shell("svc data disable"); Thread.sleep(6000); shell("svc wifi enable"); shell("svc data enable")
        until("it goes on after the network was gone", 90_000) { done() > kept + 500_000_000 }
        // A piece that is damaged after it came is found at the end, and fetched again.
        val (number, _) = File(part, "pieces.done").readLines()[0].split(' ')
        var name = ""; var at = -1; val first = app.assets.open(o.list!!).bufferedReader().readLines().first { l -> if (l.startsWith("F ")) name = l.split(' ')[1] else at++; !l.startsWith("F ") && at == number.toInt() }.split(' ')[0].toLong()
        RandomAccessFile(File(part, name), "rw").use { it.seek(first); val b = it.read(); it.seek(first); it.write(b xor 1) }
        until("it is here", 2_400_000) { shelf.fetches[o.file] is Fetch.Failed || shelf.file(o) != null }
        assertEquals(null, main { shelf.fetches[o.file] }); assertTrue(!part.exists()); assertEquals(o.ref, main { app.settings.phone }); shot("big-here")
        if (InstrumentationRegistry.getArguments().getString("keep") != null) Runtime.getRuntime().halt(0) // Leave it there, so that a computer can compare the files.
    }

    @Test fun refusesADamagedFile() {
        folder.mkdirs(); RandomAccessFile(File(folder, "${offer.file}.part"), "rw").use { it.setLength(offer.bytes) }
        main { app.fetch(offer) }; until("it sees that", 60_000) { shelf.fetches[offer.file] is Fetch.Failed }
        assertNull(main { shelf.file(offer) }); assertTrue(folder.listFiles().orEmpty().isEmpty())
        open(); text(offer.ref.name); shot("shelf-damaged")
    }
}
