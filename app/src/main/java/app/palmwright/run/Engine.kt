package app.palmwright.run

import android.content.Context
import android.util.Log
import app.palmwright.BuildConfig
import app.palmwright.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.SecureRandom

/**
 * The model on the phone's own AI chip, as a program of this app. What runs all the time is only its keeper, which holds a port and
 * 12 MB. It loads the model when somebody asks, and the model leaves again. The program itself is not part of this project.
 */
class Engine(private val context: Context, private val scope: CoroutineScope) : Chip {
    private val program = File(context.applicationInfo.nativeLibraryDir, "libengine.so")
    /** Where the model's files may lie. The app only reads them. */
    private val folder = listOf(File(context.filesDir, "model"), File(BuildConfig.ENGINE_MODEL)).firstOrNull { File(it, "grams.records").canRead() && File(it, "experts.index").canRead() }
    override val here = folder != null && program.canExecute()
    /** For tests from a computer: `adb shell setprop debug.palmwright "PORT SECRET"` before the app starts. No other app can set that. */
    private val given = runCatching { ProcessBuilder("getprop", "debug.palmwright").start().inputStream.bufferedReader().readText().trim().split(' ') }.getOrNull()?.takeIf { it.size == 2 }
    /** Two ports in a row, the second for the model itself. Other apps can reach them, but do not know the secret. */
    private val port = given?.get(0)?.toIntOrNull() ?: (1..50).firstNotNullOfOrNull {
        val p = 20000 + SecureRandom().nextInt(12000)
        val home = InetAddress.getByName("127.0.0.1")
        runCatching { ServerSocket(p, 1, home).use { ServerSocket(p + 1, 1, home).close() }; p }.getOrNull()
    } ?: 21900
    override val secret = given?.get(1) ?: ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    override val address = "127.0.0.1:$port"
    override val models = listOf(Settings.PHONE)
    override val room = Settings.CONTEXT
    override val about = "It takes most of the phone's memory, so other apps may close while you use it."
    override val log = ArrayDeque<String>()

    override fun start() {
        if (here) scope.launch(Dispatchers.IO) {
            val own = File(context.filesDir, "engine").apply { mkdirs() }
            var short = 0
            while (isActive && short < 5) {
                val began = System.currentTimeMillis()
                try { run(own) } catch (e: java.io.IOException) { Log.e("palmwright", "the engine", e) }
                short = if (System.currentTimeMillis() - began < 15_000) short + 1 else 0
                delay(1000L * (short + 1))
            }
        }
    }
    private fun run(own: File) {
        // 256 places for the experts of a layer at most, and 1,250 MiB for others until the app says how much, see App.rest.
        val p = ProcessBuilder(program.path, "grams.records", "256", "1250", "serve", "$port").directory(folder).redirectErrorStream(true).apply {
            environment().putAll(mapOf("KEEP" to "1", "IDLE" to "600", "CONTEXT" to "32768", "MAIN" to "64", "LEFT" to "1000", "SECRET" to secret, "OWN" to own.path, "LIFE" to "0"))
        }.start()
        p.inputStream.bufferedReader().forEachLine { line ->
            synchronized(log) { log += line; while (log.size > 200) log.removeFirst() }
            Log.i("palmwright.engine", line)
        }
        Log.i("palmwright", "the engine's keeper ended with ${p.waitFor()}")
    }
}
