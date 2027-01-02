package app.palmwright.run

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.palmwright.api.Client
import app.palmwright.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

sealed class ServerState {
    data class Unpacking(val done: Float) : ServerState()
    data object Starting : ServerState()
    data object Ready : ServerState()
    data class Failed(val why: String) : ServerState()
}

/** opencode's server as a program of its own inside the small Linux system. It is started again when it ends. */
class Server(private val context: Context, private val scope: CoroutineScope, private val settings: Settings, private val linux: Linux, private val engine: Chips, private val onReady: (Client) -> Unit) {
    var state by mutableStateOf<ServerState>(if (linux.ready) ServerState.Starting else ServerState.Unpacking(0f))
        private set
    private val secret = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private var process: Process? = null
    private var job: Job? = null
    /** The last lines that it wrote, for when something goes wrong. */
    val log = ArrayDeque<String>()

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            try { linux.install { p -> state = ServerState.Unpacking(p) } } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.e("palmwright", "unpacking", e)
                state = ServerState.Failed("The Linux system could not be unpacked: ${e.message}"); return@launch
            }
            launch { runCatching { linux.addAgain() } }
            var short = 0
            while (isActive) {
                state = ServerState.Starting
                val began = System.currentTimeMillis()
                run()
                if (!isActive) break
                short = if (System.currentTimeMillis() - began < 15_000) short + 1 else 0
                if (short >= 4) { state = ServerState.Failed(log.takeLast(4).joinToString("\n").ifBlank { "The agent's server ended four times right after its start" }); break }
                delay(500L * (short + 1))
            }
        }
    }
    fun restart() {
        scope.launch {
            val old = job
            job = null
            state = ServerState.Starting
            old?.cancel()
            withContext(Dispatchers.IO) { process?.let(::end) }
            old?.join()
            start()
        }
    }
    /** The server ends when its input does. proot itself takes no notice of a polite signal. */
    private fun end(p: Process) {
        runCatching { p.outputStream.close() }
        if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly()
    }

    private suspend fun run() {
        configure()
        linux.names()
        val (port, gate) = ServerSocket(0).use { a -> ServerSocket(0).use { b -> a.localPort to b.localPort } }
        val own = engine.here && settings.engine == Settings.ENGINE // Unless the user has named another one.
        val main = if (own) engine.small ?: engine.big else null; val big = engine.big?.takeIf { own && it !== main }
        val began = System.currentTimeMillis()
        val p = withContext(Dispatchers.IO) {
            ProcessBuilder(linux.command(File(linux.lib, "libopencode.so").path)).directory(linux.home).redirectErrorStream(true).apply {
                environment().clear()
                environment().putAll(linux.environment(mapOf(
                    "OPENCODE_PASSWORD" to secret, "PALMWRIGHT_PORT" to "$port", "PALMWRIGHT_GATEWAY_PORT" to "$gate", "PALMWRIGHT_WORDS" to "/root/.palmwright/words.bin",
                    "PALMWRIGHT_ENGINE" to (main?.address ?: settings.engine), "PALMWRIGHT_ENGINE_SECRET" to (main?.secret ?: settings.engineSecret),
                    "OPENCODE_DISABLE_FFF" to "1", "OPENCODE_DISABLE_MODELS_FETCH" to "1", "OPENCODE_CLIENT" to "palmwright",
                    "OPENCODE_DISABLE_FREE_MODELS" to "1", // Free models on opencode's servers. Without this a question that names no model goes there, and they are meant for opencode's own apps.
                ) + (big?.let { mapOf("PALMWRIGHT_BIG" to "${it.address} ${it.secret}", "PALMWRIGHT_BIG_FIRST" to if (settings.phone.id == it.offers[0].ref.id) "1" else "") } ?: emptyMap()) +
                    if (settings.exaKey.isBlank()) emptyMap() else mapOf("EXA_API_KEY" to settings.exaKey)))
            }.start()
        }
        process = p
        try {
            p.inputStream.bufferedReader().forEachLine { line ->
                if (line.startsWith("TURN ")) { note(line.drop(5)); return@forEachLine }
                synchronized(log) { log += line; while (log.size > 300) log.removeFirst() }
                if (Log.isLoggable("palmwright", Log.DEBUG)) Log.d("palmwright", line)
                if (line.startsWith("server listening on")) {
                    Log.i("palmwright", "the server is up after ${System.currentTimeMillis() - began} ms")
                    onReady(Client("http://127.0.0.1:$port", "http://127.0.0.1:$gate", secret))
                    state = ServerState.Ready
                }
            }
        } catch (_: java.io.IOException) { // It was stopped while we read.
        } finally { end(p) }
        Log.i("palmwright", "the server ended with ${p.waitFor()}")
    }

    /** One line for each answer: how much of the chat the engine still knew, how much it read and wrote, and how long that took. Only
     * numbers. The file lies where a computer can read it: `adb shell cat /sdcard/Android/data/app.palmwright/files/turns.log` */
    private fun note(numbers: String) {
        runCatching {
            val file = File(context.getExternalFilesDir(null) ?: return, "turns.log")
            if (file.length() > 200_000) file.writeText(file.readLines().takeLast(500).joinToString("\n", postfix = "\n"))
            file.appendText("${java.time.LocalDateTime.now().withNano(0)} $numbers\n")
        }
    }

    /** What opencode reads at its start. The app owns this file, and a user's own settings go into the project's opencode.json. */
    private fun configure() {
        val own = File(linux.home, ".palmwright").apply { mkdirs() }
        fun put(asset: String, to: File) = context.assets.open(asset).use { from -> if (!to.exists() || to.length() != from.available().toLong()) { to.parentFile?.mkdirs(); to.outputStream().use(from::copyTo) } }
        put("words.bin", File(own, "words.bin"))
        val folder = File(linux.home, ".config/opencode").apply { mkdirs() }
        File(folder, "plugins").mkdirs()
        context.assets.open("pocket.ts").use { from -> File(folder, "plugins/pocket.ts").outputStream().use(from::copyTo) }
        val gate = "{env:PALMWRIGHT_GATEWAY}"
        File(folder, "opencode.json").writeText(buildJsonObject {
            put("model", settings.model.let { "${it.provider}/${it.id}" })
            put("update", "disable"); put("share", "disabled"); put("snapshots", true)
            putJsonObject("websearch") { put("provider", "exa") }
            putJsonObject("tool_output") { put("max_bytes", 8000); put("max_lines", 200) }
            putJsonObject("compaction") { put("auto", true); put("background", false); putJsonObject("keep") { put("tokens", 3000) }; put("buffer", 12000) } // A summary in the background would keep the only engine busy. With less room the summary does not go on from what the engine has read, but starts anew, which took a minute more.
            putJsonObject("experimental") { put("todo", true) }
            putJsonObject("providers") {
                putJsonObject("phone") {
                    put("name", "On this phone"); put("package", OPENAI)
                    putJsonObject("settings") { put("baseURL", gate); put("apiKey", "{env:OPENCODE_PASSWORD}") }
                    putJsonObject("models") { for (m in engine.known) putJsonObject(m.id) { model(m.name, engine.room, 4096) } }
                }
                settings.remote?.let { r ->
                    putJsonObject("server") {
                        put("name", "Another computer"); put("package", OPENAI)
                        putJsonObject("settings") { put("baseURL", r.url); put("apiKey", r.key.ifBlank { "none" }) }
                        putJsonObject("models") { putJsonObject(r.model) { model(r.name, r.context, minOf(8192, r.context / 4)) } }
                    }
                }
            }
        }.toString())
    }
    private fun JsonObjectBuilder.model(name: String, context: Int, output: Int) {
        put("name", name)
        putJsonObject("compatibility") { put("reasoningField", "reasoning_content") }
        putJsonObject("capabilities") { put("tools", true); putJsonArray("input") { add("text") }; putJsonArray("output") { add("text") } }
        putJsonObject("limit") { put("context", context); put("output", output) }
        putJsonArray("variants") { add(buildJsonObject { put("id", "think"); putJsonObject("body") { put("reasoning_effort", "high") } }) }
    }
    private companion object { const val OPENAI = "@opencode/ai/providers/openai-compatible" }
}
