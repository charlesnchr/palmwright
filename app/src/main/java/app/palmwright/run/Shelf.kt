package app.palmwright.run

import android.content.Context
import android.net.ConnectivityManager
import android.os.storage.StorageManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.palmwright.data.ModelRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** A model that the app can fetch: one public file as it was at one commit. [hash] is its SHA-256, so nobody can put another in its place. */
class Offer(val ref: ModelRef, val file: String, val url: String, val bytes: Long, val hash: String, val licence: String, val memory: String, val format: String? = null)

sealed class Fetch {
    data class Running(val done: Long) : Fetch()
    data object Checking : Fetch()
    data class Failed(val why: String) : Fetch()
}

/** The models that this device can run: which of them are here, and how the others get here. A file has the end .part until it is whole and checked. */
class Shelf(private val context: Context, private val scope: CoroutineScope, val offers: List<Offer>, private val own: File, private val others: List<File> = emptyList()) {
    /** Where the models lie that are here, by file name. */
    var here by mutableStateOf(look())
        private set
    val fetches = mutableStateMapOf<String, Fetch>()
    val busy get() = fetches.values.any { it !is Fetch.Failed }
    private val jobs = mutableMapOf<String, Job>()
    /** Reading does not notice by itself that its job is over, so stop() ends the call too. */
    private val calls = ConcurrentHashMap<String, Call>()
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    private fun look() = offers.mapNotNull { o -> (listOf(own) + others).map { File(it, o.file) }.firstOrNull(File::canRead)?.let { o.file to it } }.toMap()
    fun file(o: Offer) = here[o.file]
    /** Whether the app fetched it itself. It cannot delete what a computer has put there. */
    fun mine(o: Offer) = here[o.file]?.parentFile == own
    private fun part(o: Offer) = File(own, "${o.file}.part")
    /** What is left of a fetch that ended early. */
    fun kept(o: Offer) = part(o).length()
    val metered get() = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    /** Call on the main thread, as the others here. [onHere] runs there too. */
    fun fetch(o: Offer, onHere: () -> Unit) {
        if (jobs[o.file]?.isActive == true || file(o) != null) return
        fetches[o.file] = Fetch.Running(kept(o))
        jobs[o.file] = scope.launch {
            try {
                withContext(Dispatchers.IO) { load(o) }
                fetches -= o.file; here = look(); onHere()
            } catch (e: CancellationException) { fetches -= o.file; throw e
            } catch (e: Exception) { Log.w("palmwright", "fetching ${o.file}", e); fetches[o.file] = Fetch.Failed(e.message ?: "It did not work") }
        }
    }
    /** What is there stays, and the next fetch goes on from it. */
    fun stop(o: Offer) { jobs.remove(o.file)?.cancel(); calls[o.file]?.cancel() }
    fun stopAll() { offers.forEach(::stop) }
    /** Delete the model, or what is there of it. */
    fun remove(o: Offer, onGone: () -> Unit) {
        val job = jobs[o.file]; stop(o)
        scope.launch { job?.join(); withContext(Dispatchers.IO) { part(o).delete(); File(own, o.file).delete() }; fetches -= o.file; here = look(); onGone() }
    }

    private suspend fun load(o: Offer) {
        val part = part(o); own.mkdirs()
        if (part.length() > o.bytes) part.delete()
        val space = context.getSystemService(StorageManager::class.java).run { getAllocatableBytes(getUuidForPath(own)) }
        val need = o.bytes - part.length() + SPARE
        if (space < need) throw IOException("There is not enough room. It needs %.1f GB more".format((need - space) / 1e9))
        var tries = 0
        while (part.length() < o.bytes) {
            val before = part.length()
            try { pull(o, part) } catch (e: Refused) { throw e } catch (e: IOException) {
                coroutineContext.ensureActive() // A call that was cut off by stop() also ends this way.
                // A train goes through a tunnel, or the phone changes from one network to another.
                tries = if (part.length() > before) 1 else tries + 1
                if (tries > TRIES) throw IOException("The connection was lost. What is here stays")
                Log.i("palmwright", "${o.file} goes on from ${part.length()} soon: $e"); delay(1000L shl (tries - 1))
            }
        }
        show(o, Fetch.Checking)
        val hash = runInterruptible { part.inputStream().use { from ->
            val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 20)
            while (true) { if (Thread.interrupted()) throw InterruptedException(); val n = from.read(b); if (n < 0) break; d.update(b, 0, n) }
            d.digest().joinToString("") { "%02x".format(it) }
        } }
        if (hash != o.hash) { part.delete(); throw IOException("The file was damaged on its way and is deleted. Try again") }
        if (!part.renameTo(File(own, o.file))) throw IOException("The file could not be put in its place")
    }
    private class Refused(why: String) : IOException(why)

    private suspend fun pull(o: Offer, part: File) {
        val from = part.length()
        val call = http.newCall(Request.Builder().url(o.url).header("Accept-Encoding", "identity").apply { if (from > 0) header("Range", "bytes=$from-") }.build())
        calls[o.file] = call
        try {
            call.execute().use { r ->
                if (r.code in 400..499 && r.code != 408 && r.code != 429) throw Refused("The model is not there any more (${r.code})")
                if (!r.isSuccessful) throw IOException("the server answered ${r.code}")
                val more = r.code == 206 // Otherwise the server sends the file from its beginning.
                var at = if (more) from else 0L; var shown = 0L
                FileOutputStream(part, more).use { to ->
                    val b = ByteArray(1 shl 16); val s = r.body.byteStream()
                    while (true) {
                        val n = s.read(b); if (n < 0) break
                        if (at + n > o.bytes) { to.close(); part.delete(); throw Refused("The file is not the one that was expected") }
                        to.write(b, 0, n); at += n
                        val now = System.nanoTime(); if (now - shown > 250_000_000) { shown = now; coroutineContext.ensureActive(); show(o, Fetch.Running(at)) }
                    }
                }
                if (at < o.bytes) throw IOException("the connection ended at $at")
            }
        } finally { calls.remove(o.file, call) }
    }
    private suspend fun show(o: Offer, f: Fetch) = withContext(Dispatchers.Main.immediate) { fetches[o.file] = f }

    private companion object {
        /** What has to stay free on the device. */
        const val SPARE = 1_000_000_000L
        const val TRIES = 6
    }
}
