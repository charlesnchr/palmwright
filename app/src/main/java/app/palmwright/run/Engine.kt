package app.palmwright.run

import android.content.Context
import android.os.Build
import app.palmwright.BuildConfig
import app.palmwright.data.ModelRef
import app.palmwright.data.Settings
import kotlinx.coroutines.CoroutineScope
import java.io.File

/** A program of this app that runs models on this device: [Dimensity] or [Llama]. */
interface Engine {
    /** Whether this device can run it. */
    val here: Boolean
    /** The models that it runs, and where to get them. */
    val offers: List<Offer>
    /** Whether they run on the AI chip and not on the CPU. */
    val onNpu: Boolean
    /** What the settings say about one of them. */
    fun about(m: ModelRef): String
    /** Let go of a model before its files are deleted. False if it is answering a question. */
    fun release(id: String): Boolean
    val address: String
    val secret: String
    /** The last lines that it wrote, for when something goes wrong. */
    val log: ArrayDeque<String>
    fun start()
}

/** All that can run a model on this device. A Dimensity 9500 has two engines, every other phone one, and an emulator none. */
class Chips(context: Context, scope: CoroutineScope) {
    /** What the maker calls the chip. In an emulator a test build can say that it is another one: `adb shell setprop debug.palmwright.chip MT6993`, or SM8635. */
    private val chip = prop("debug.palmwright.chip").takeIf { BuildConfig.DEBUG && it.isNotEmpty() } ?: Build.SOC_MODEL.substringBefore('-')
    val big = Dimensity(context, scope, chip) { shelf!! }.takeIf { it.here }
    val small = Llama(context, scope, chip) { shelf!! }.takeIf { it.here }
    private val engines = listOfNotNull(big, small)
    val here = engines.isNotEmpty()
    /** Where to get models, and which are here. The app only reads those that a computer has put there. */
    val shelf: Shelf? = if (here) Shelf(context, scope, engines.flatMap { it.offers }, File(context.filesDir, "model")) { o ->
        if (o.list != null) listOf(File(BuildConfig.ENGINE_MODEL)) else FOLDERS.map { File(it, o.file) }
    } else null
    /** The models that are on this device, the one for new threads first. */
    val models get() = shelf?.run { offers.filter { file(it) != null }.map(Offer::ref) } ?: known
    /** All models that it could run, whether they are here or not. */
    val known: List<ModelRef> = shelf?.offers?.map(Offer::ref) ?: listOf(Settings.PHONE)
    /** Tokens that a chat may have. */
    val room = Settings.CONTEXT
    private fun of(id: String) = engines.firstOrNull { e -> e.offers.any { it.ref.id == id } }
    /** Which part of the device runs this model. */
    fun part(m: ModelRef) = if (of(m.id)?.onNpu != false) "AI chip" else "processor"
    fun about(m: ModelRef) = of(m.id)?.about(m) ?: ""
    fun release(id: String) = of(id)?.release(id) ?: true
    val log get() = engines.flatMap { it.log }
    fun start() = engines.forEach(Engine::start)

    companion object {
        private val FOLDERS = listOf("/data/local/tmp/palmwright", "/data/local/tmp/sd/gguf")
        fun prop(name: String) = runCatching { ProcessBuilder("getprop", name).start().inputStream.bufferedReader().readText().trim() }.getOrDefault("")
    }
}
