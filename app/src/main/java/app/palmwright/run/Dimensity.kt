package app.palmwright.run

import android.content.Context
import android.os.Build
import android.util.Log
import app.palmwright.BuildConfig
import app.palmwright.data.ModelRef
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
 * Qwen4 35B on the NPU of a Dimensity 9500, with the engine of https://github.com/charlesnchr/mediatek-npu-engine as a program of this app,
 * built by native/dimensity.sh. What runs all the time is only its keeper, which holds a port and 12 MB. It loads the model when
 * somebody asks, and the model leaves again.
 */
class Dimensity(private val context: Context, private val scope: CoroutineScope, chip: String, private val shelf: () -> Shelf) : Engine {
    private val program = File(context.applicationInfo.nativeLibraryDir, "libengine.so")
    override val here = chip == "MT6993" && (program.canExecute() || BuildConfig.DEBUG && chip != Build.SOC_MODEL)
    override val offers = listOf(OFFER)
    override val onNpu = true
    override fun about(m: ModelRef) = "It takes most of the phone's memory, so other apps may close while you use it."
    /** For tests from a computer: `adb shell setprop debug.palmwright.big "PORT SECRET"` before the app starts. No other app can set that. */
    private val given = Chips.prop("debug.palmwright.big").split(' ').takeIf { it.size == 2 }
    /** Two ports in a row, the second for the model itself. Other apps can reach them, but do not know the secret. */
    private val port = given?.get(0)?.toIntOrNull() ?: (1..50).firstNotNullOfOrNull {
        val p = 20000 + SecureRandom().nextInt(12000)
        val home = InetAddress.getByName("127.0.0.1")
        runCatching { ServerSocket(p, 1, home).use { ServerSocket(p + 1, 1, home).close() }; p }.getOrNull()
    } ?: 21900
    override val secret = given?.get(1) ?: ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    override val address = "127.0.0.1:$port"
    override val log = ArrayDeque<String>()
    @Volatile private var process: Process? = null

    override fun start() {
        if (program.canExecute()) scope.launch(Dispatchers.IO) {
            val own = File(context.filesDir, "engine").apply { mkdirs() }
            var short = 0
            while (isActive && short < 5) {
                val folder = shelf().file(OFFER) ?: run { short = 0; delay(1000); null } ?: continue
                val began = System.currentTimeMillis()
                try { run(folder, own) } catch (e: java.io.IOException) { Log.e("palmwright", "the engine", e) }
                short = if (System.currentTimeMillis() - began < 15_000) short + 1 else 0
                delay(1000L * (short + 1))
            }
        }
    }
    private fun run(folder: File, own: File) {
        // 256 places for the experts of a layer at most, and 1,250 MiB for others until the app says how much, see App.rest.
        val p = ProcessBuilder(program.path, "grams.records", "256", "1250", "serve", "$port").directory(folder).redirectErrorStream(true).apply {
            environment().putAll(mapOf("KEEP" to "1", "IDLE" to "600", "CONTEXT" to "${Settings.CONTEXT}", "MAIN" to "64", "LEFT" to "1000", "SECRET" to secret, "OWN" to own.path, "LIFE" to "0"))
        }.start()
        process = p
        p.inputStream.bufferedReader().forEachLine { line ->
            synchronized(log) { log += line; while (log.size > 200) log.removeFirst() }
            Log.i("palmwright.engine", line)
        }
        Log.i("palmwright", "the engine's keeper ended with ${p.waitFor()}")
        process = null
    }
    override fun release(id: String): Boolean { process?.destroy(); return true }

    private companion object {
        /** All that npu/converse.py of that project sends to a phone, at one commit. */
        val OFFER = Offer(ModelRef("phone", "qwen4", "Qwen4 35B", "On this device. The best by far"), "qwen4",
            "https://huggingface.co/charlesnchr/Qwen4-35B-A3B-Dimensity-9500/resolve/05c5cc6e1e07e4e8d2000902cccee94bec566333/phone", 19_794_336_496, "", "Apache 2.0", 0, 12, list = "qwen4.txt")
    }
}
