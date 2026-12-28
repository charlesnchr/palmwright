package app.palmwright.run

import android.content.Context
import android.os.Build
import android.util.Log
import app.palmwright.BuildConfig
import app.palmwright.data.ModelRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A small model on the Hexagon NPU of a Snapdragon: llama.cpp's server as a program of this app, built by native/snapdragon.sh.
 * It speaks the chat API itself. What this class adds is when it runs. The bridge asks over one line each way, see server/gateway.ts:
 * HOLD before a question, FREE after it, WAKE when one is about to come, and REST for how long the model may stay without one.
 */
class Snapdragon(private val context: Context, private val scope: CoroutineScope) : Chip {
    private val libs = context.applicationInfo.nativeLibraryDir
    private val program = File(libs, "libsnapdragon.so")
    /** In the emulator, which has no such chip, a test build shows the models all the same: `adb shell setprop debug.palmwright.chip SM8635`. */
    private val pretend = BuildConfig.DEBUG && prop("debug.palmwright.chip") in V73
    override val here = pretend || Build.SOC_MODEL.substringBefore('-') in V73 && program.canExecute()
    /** The second folder is for models that a computer has put there. The app only reads it. */
    override val shelf = Shelf(context, scope, OFFERS, File(context.filesDir, "model"), listOf(File("/data/local/tmp/sd/gguf")))
    override val known = OFFERS.map(Offer::ref)
    override val models get() = OFFERS.filter { shelf.file(it) != null }.map(Offer::ref)
    override val about = "It takes up to 4 GB of memory while it is loaded."
    override val room = CONTEXT
    /** For tests from a computer: `adb shell setprop debug.palmwright "PORT SECRET"` before the app starts. No other app can set that. */
    private val given = prop("debug.palmwright").split(' ').takeIf { it.size == 2 }
    override val secret = given?.get(1) ?: random()
    private val key = random()
    private val home = InetAddress.getByName("127.0.0.1")
    private val lines = if (here) ServerSocket(given?.get(0)?.toIntOrNull() ?: 0, 4, home) else null
    override val address = "127.0.0.1:${lines?.localPort ?: 0}"
    override val log = ArrayDeque<String>()
    private val kept = context.getSharedPreferences("snapdragon", Context.MODE_PRIVATE)

    private val lock = Any()
    private var process: Process? = null
    private var loaded: ModelRef? = null
    private var port = 0
    private var ready = false
    private var began = 0L
    private var why = ""
    /** Questions that wait or are being answered, and when the last one was. */
    private var held = 0
    private var used = 0L
    private var rest = 600

    override fun start() {
        if (lines == null) return
        thread(name = "engine lines", isDaemon = true) { while (true) { val s = lines.accept(); thread(isDaemon = true) { runCatching { s.use(::serve) } } } }
        scope.launch(Dispatchers.IO) {
            while (true) {
                delay(1000)
                synchronized(lock) { if (process != null && held == 0 && now() - used > rest * 1000L) { Log.i("palmwright", "the engine leaves after $rest s without a question"); stop() } }
            }
        }
    }

    private fun serve(s: Socket) {
        s.tcpNoDelay = true
        val from: BufferedReader = s.getInputStream().bufferedReader()
        fun say(line: String) { synchronized(s) { s.getOutputStream().write("$line\n".toByteArray()) } }
        if (from.readLine() != "ENGINE1 $secret") return
        // The port is the same as long as the app runs, so the bridge may keep it.
        synchronized(lock) { if (port == 0) port = ServerSocket(0, 1, home).use { it.localPort } }
        say("""HELLO {"model": "llama.cpp", "context": $CONTEXT, "chat": "http://127.0.0.1:$port/v1", "key": "$key"}""")
        var mine = 0
        fun free() { synchronized(lock) { held -= mine; mine = 0; used = now() } }
        try {
            while (true) {
                val line = from.readLine() ?: break
                when (line.substringBefore(' ')) {
                    "WAKE" -> synchronized(lock) { if (held == 0) { used = now(); begin(line.substringAfter(' ', "")) } }
                    "HOLD" -> { synchronized(lock) { if (mine == 0) { mine = 1; held++ }; begin(line.substringAfter(' ', "")) }; thread(isDaemon = true) { runCatching { await(::say) } } }
                    "FREE" -> free()
                    "LOG" -> synchronized(log) { log.forEach { say("LOG $it") } }
                    "REST" -> synchronized(lock) { rest = line.substringAfter(' ').toIntOrNull()?.coerceAtLeast(5) ?: rest }
                }
            }
        } finally { free() }
    }

    /** Say how far the start is until it is over. */
    private fun await(say: (String) -> Unit) {
        val usual = synchronized(lock) { kept.getInt("load.${loaded?.id}", 6) }
        while (true) {
            val (alive, done, since) = synchronized(lock) { Triple(process?.isAlive == true, ready, now() - began) }
            when {
                alive && done -> return say("READY")
                !alive -> return say("FAIL " + why.ifBlank { "The engine ended right after its start" }.replace('\n', ' '))
                since > 120_000 -> { synchronized(lock) { stop() }; return say("FAIL The model did not load within two minutes") }
            }
            say("LOAD ${since / 1000} $usual")
            Thread.sleep(150)
        }
    }

    override fun release(id: String) = synchronized(lock) { if (loaded?.id != id) true else if (held > 0) false else { stop(); true } }

    /** Start this model if it does not run. The caller has the lock. */
    private fun begin(id: String) {
        val all = OFFERS.mapNotNull { o -> shelf.file(o)?.let { o to it } }
        val (offer, file) = all.firstOrNull { it.first.ref.id == id } ?: all.firstOrNull() ?: run { stop(); why = "There is no model on this device yet. Get one under Settings, Models"; return }
        val ref = offer.ref
        if (process?.isAlive == true) { if (loaded == ref) return; stop() } // The memory has no room for two.
        ready = false; began = now(); why = ""; loaded = ref
        // Qwen's own chat format takes the thoughts, even empty ones, out of all earlier answers once the user writes again. Then the engine
        // no longer knows the text from the user's last question on, and reads the whole turn again, search results and all. Ours leaves them.
        val format = offer.format?.let { name -> File(context.filesDir, name).also { f -> context.assets.open(name).use { from -> f.outputStream().use(from::copyTo) } } }
        val p = try { ProcessBuilder(listOf(program.path, "-m", file.path, "-dev", "HTP0", "-ngl", "99", "-t", "5", "-c", "$CONTEXT", "-np", "1", "-fa", "on", "-ctk", "q8_0", "-ctv", "q8_0",
            "-fit", "off", "--cache-ram", "1024", "-ctxcp", "8", "--host", "127.0.0.1", "--port", "$port", "--offline") + (format?.let { listOf("--chat-template-file", it.path) } ?: emptyList())).directory(context.filesDir).redirectErrorStream(true).apply {
            // -ctxcp: a point to go back to takes 50 MB with Qwen3.5, and llama.cpp would keep 32 of them.
            // The part for the NPU lies beside the program. OPPOLL and MM_FWHT are what was measured to be fastest.
            // Android opens Qualcomm's library to apps, but a program of an app finds it only by its folder.
            environment().putAll(mapOf("LD_LIBRARY_PATH" to "$libs:/system/lib64:/vendor/lib64", "ADSP_LIBRARY_PATH" to libs, "GGML_HEXAGON_OPPOLL" to "1", "GGML_HEXAGON_MM_FWHT" to "0", "LLAMA_API_KEY" to key, "HOME" to context.filesDir.path, "TMPDIR" to context.cacheDir.path))
        }.start() } catch (e: java.io.IOException) { why = e.message ?: "It did not start"; process = null; return }
        process = p
        thread(name = "engine log", isDaemon = true) {
            runCatching { p.inputStream.bufferedReader().forEachLine { line ->
                synchronized(log) { log += line; while (log.size > 200) log.removeFirst() }
                Log.i("palmwright.engine", line)
                if (" E " in line || "error" in line) synchronized(lock) { if (process === p) why = line.substringAfter(" E ").take(200) }
            } }
            Log.i("palmwright", "the engine ended with ${p.waitFor()}")
        }
        thread(name = "engine start", isDaemon = true) {
            while (p.isAlive) {
                val ok = runCatching { (URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection).run { connectTimeout = 500; readTimeout = 1000; (responseCode == 200).also { disconnect() } } }.getOrDefault(false)
                if (ok) { synchronized(lock) { if (process === p) { ready = true; used = now() } }
                    val took = ((now() - began + 500) / 1000).toInt().coerceAtLeast(1)
                    Log.i("palmwright", "the engine is up after ${now() - began} ms"); kept.edit().putInt("load.${ref.id}", took).apply(); break }
                Thread.sleep(100)
            }
        }
    }
    private fun stop() { process?.run { destroy(); if (!waitFor(2, TimeUnit.SECONDS)) destroyForcibly() }; process = null; ready = false }
    private fun prop(name: String) = runCatching { ProcessBuilder("getprop", name).start().inputStream.bufferedReader().readText().trim() }.getOrDefault("")
    private fun now() = android.os.SystemClock.elapsedRealtime()
    private fun random() = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    private companion object {
        const val CONTEXT = 32768
        /** Chips with a Hexagon V73, the only one that native/snapdragon.sh builds for. Tried on an SM8635 alone. */
        val V73 = setOf("SM8550", "SM8635", "SM7675")
        private fun hub(repo: String, commit: String, file: String) = "https://huggingface.co/$repo/resolve/$commit/$file"
        /** Q4_0 files as their makers publish them. The engine needs nothing else done to them. */
        val OFFERS = listOf(
            Offer(ModelRef("phone", "qwen3.5", "Qwen3.5 4B", "On this device. Makes fewer mistakes"), "Qwen3.5-4B-Q4_0.gguf",
                hub("unsloth/Qwen3.5-4B-GGUF", "e87f176479d0855a907a41277aca2f8ee7a09523", "Qwen3.5-4B-Q4_0.gguf"), 2_583_221_408, "298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb", "Apache 2.0", "4 GB", "qwen3.5.jinja"),
            Offer(ModelRef("phone", "lfm3", "LFM3 1.7B", "On this device. Two to three times as fast"), "LFM3-1.7B-QAD-Q4_0.gguf",
                hub("LiquidAI/LFM3-1.7B-GGUF", "cd0c74c575b5c416f3011b5b4c298077f26ca8c2", "LFM3-1.7B-QAD-Q4_0.gguf"), 1_049_615_680, "43a7d09a0e9cba91b63eb7052488b9564569bddfd65754d2e426465e572a7452", "LFM Open License. Not for companies with a yearly revenue of 10 million dollars or more", "3 GB"),
            Offer(ModelRef("phone", "qwen3.5-2b", "Qwen3.5 2B", "On this device. Faster than the 4B, for small changes. Check what it did"), "Qwen3.5-2B-Q4_0.gguf",
                hub("unsloth/Qwen3.5-2B-GGUF", "f6d5376be1edb4d416d56da11e5397a961aca8ae", "Qwen3.5-2B-Q4_0.gguf"), 1_214_873_856, "cd70221bebaee0503e0f6717e174250cd7825aa88438b3aabec9ad55731d9bb1", "Apache 2.0", "3 GB", "qwen3.5.jinja"),
        )
    }
}
