package app.palmwright.run

import android.app.ActivityManager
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil

/** A model that the app can fetch: one public file as it was at one commit. [hash] is its SHA-256, so nobody can put another in its place.
 * If it consists of many files, [list] names an asset with their pieces, see tools/pieces.py, [url] is the folder they lie in, and [file] the folder they come to.
 * [memory] is how many GB it takes at most, and [least] how many the device should have in all. */
class Offer(val ref: ModelRef, val file: String, val url: String, val bytes: Long, val hash: String, val licence: String, val memory: Int, val least: Int = memory + 3, val format: String? = null, val list: String? = null)

sealed class Fetch {
    data class Running(val done: Long) : Fetch()
    data object Checking : Fetch()
    data class Failed(val why: String) : Fetch()
}

/** The models that this device can run: which of them are here, and how the others get here. A file has the end .part until it is whole and checked. */
class Shelf(private val context: Context, private val scope: CoroutineScope, val offers: List<Offer>, private val own: File, private val others: (Offer) -> List<File> = { emptyList() }) {
    /** Where the models lie that are here, by file name. */
    var here by mutableStateOf(look())
        private set
    val fetches = mutableStateMapOf<String, Fetch>()
    val busy get() = fetches.values.any { it !is Fetch.Failed }
    private val jobs = mutableMapOf<String, Job>()
    /** Reading does not notice by itself that its job is over, so stop() ends the call too. */
    private val calls = ConcurrentHashMap<Call, String>()
    // A connection of its own for each piece. Over one that they share, a lost packet holds up all of them.
    private val http = OkHttpClient.Builder().protocols(listOf(Protocol.HTTP_1_1)).connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).connectionPool(ConnectionPool(ABREAST, 1, TimeUnit.MINUTES)).build()

    private fun look() = offers.mapNotNull { o -> (listOf(File(own, o.file)) + others(o)).firstOrNull { it.canRead() && (o.list == null || File(it, WHOLE).canRead()) }?.let { o.file to it } }.toMap()
    fun file(o: Offer) = here[o.file]
    /** Whether the app fetched it itself. It cannot delete what a computer has put there. */
    fun mine(o: Offer) = here[o.file]?.parentFile == own
    private fun part(o: Offer) = File(own, "${o.file}.part")
    /** What is left of a fetch that ended early. */
    fun kept(o: Offer) = if (o.list == null) part(o).length() else got.getOrPut(o.file) { done(o).values.sum() }
    /** For models of many files: how many bytes of them are here. */
    private val got = ConcurrentHashMap<String, Long>()
    /** Which pieces are here, by their number in the list, and how long they are. */
    private fun done(o: Offer) = runCatching { File(part(o), DONE).readLines() }.getOrDefault(emptyList()).mapNotNull { l -> l.split(' ').takeIf { it.size == 2 }?.let { (n, size) -> (n.toIntOrNull() ?: return@mapNotNull null) to (size.toLongOrNull() ?: return@mapNotNull null) } }.toMap()
    /** How much memory this device has, in GB as its maker counts them. */
    val memory = ActivityManager.MemoryInfo().also(context.getSystemService(ActivityManager::class.java)::getMemoryInfo).totalMem.let { ceil(it / 1.073e9).toInt() }
    val metered get() = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    /** Call on the main thread, as the others here. [onHere] runs there too. */
    fun fetch(o: Offer, onHere: () -> Unit) {
        if (jobs[o.file]?.isActive == true || file(o) != null) return
        fetches[o.file] = Fetch.Running(kept(o))
        jobs[o.file] = scope.launch {
            try {
                withContext(Dispatchers.IO) { if (o.list == null) load(o) else loadAll(o) }
                fetches -= o.file; here = look(); onHere()
            } catch (e: CancellationException) { fetches -= o.file; throw e
            } catch (e: Exception) { Log.w("palmwright", "fetching ${o.file}", e); fetches[o.file] = Fetch.Failed(e.message ?: "It did not work") }
        }
    }
    /** What is there stays, and the next fetch goes on from it. */
    fun stop(o: Offer) { jobs.remove(o.file)?.cancel(); calls.forEach { (call, file) -> if (file == o.file) call.cancel() } }
    fun stopAll() { offers.forEach(::stop) }
    /** Delete the model, or what is there of it. */
    fun remove(o: Offer, onGone: () -> Unit) {
        val job = jobs[o.file]; stop(o)
        scope.launch { job?.join(); withContext(Dispatchers.IO) { part(o).deleteRecursively(); File(own, o.file).deleteRecursively(); got -= o.file }; fetches -= o.file; here = look(); onGone() }
    }

    private fun room(bytes: Long) {
        val space = context.getSystemService(StorageManager::class.java).run { getAllocatableBytes(getUuidForPath(own)) }
        if (space < bytes + SPARE) throw IOException("There is not enough room. It needs %.1f GB more".format((bytes + SPARE - space) / 1e9))
    }

    private suspend fun load(o: Offer) {
        val part = part(o); own.mkdirs()
        if (part.length() > o.bytes) part.delete()
        room(o.bytes - part.length())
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
        val hash = runInterruptible { hash(part) }
        if (hash != o.hash) { part.delete(); throw IOException("The file was damaged on its way and is deleted. Try again") }
        if (!part.renameTo(File(own, o.file))) throw IOException("The file could not be put in its place")
    }
    private class Refused(why: String) : IOException(why)
    private fun hex(d: MessageDigest) = d.digest().joinToString("") { "%02x".format(it) }
    private fun hash(f: File, first: Long = 0, length: Long = f.length()): String = RandomAccessFile(f, "r").use { from ->
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 20); var left = length
        from.seek(first)
        while (left > 0) { if (Thread.interrupted()) throw InterruptedException(); val n = from.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (n < 0) break; d.update(b, 0, n); left -= n }
        hex(d)
    }

    /** [length] bytes of [file] from [first] on. */
    private class Piece(val number: Int, val file: String, val first: Long, val length: Long, val hash: String)

    /** Fetch a model of many files, some pieces at a time. Its folder has the end .part until all of it is here and was read once more. */
    private suspend fun loadAll(o: Offer) {
        val part = part(o); part.mkdirs()
        val pieces = mutableListOf<Piece>()
        var name = ""
        context.assets.open(o.list!!).bufferedReader().forEachLine { line ->
            val (a, b, c) = line.split(' ')
            if (a == "F") { name = b; RandomAccessFile(File(part, b), "rw").use { if (it.length() != c.toLong()) it.setLength(c.toLong()) } } // What nobody writes stays a hole.
            else pieces += Piece(pieces.size, name, a.toLong(), b.toLong(), c)
        }
        val list = File(part, DONE)
        repeat(3) {
            val here = done(o); val todo = pieces.filter { it.number !in here }
            val at = AtomicLong(here.values.sum()); got[o.file] = at.get()
            room(o.bytes - at.get())
            val next = AtomicInteger(); val shown = AtomicLong()
            FileOutputStream(list, true).use { note ->
                coroutineScope { repeat(ABREAST) { launch {
                    while (true) {
                        val p = todo.getOrNull(next.getAndIncrement()) ?: break
                        var tries = 0
                        while (true) {
                            val before = at.get(); val mine = AtomicLong()
                            try {
                                pull(o, p, File(part, p.file)) { n ->
                                    mine.addAndGet(n); val all = at.addAndGet(n); val now = System.nanoTime(); val last = shown.get()
                                    if (now - last > 250_000_000 && shown.compareAndSet(last, now)) show(o, Fetch.Running(all))
                                }
                                synchronized(note) { note.write("${p.number} ${p.length}\n".toByteArray()) }
                                got.merge(o.file, p.length, Long::plus); break
                            } catch (e: IOException) {
                                at.addAndGet(-mine.get()); coroutineContext.ensureActive()
                                if (e is Refused) throw e
                                tries = if (at.get() > before) 1 else tries + 1 // The others may have got on.
                                if (tries > TRIES) throw IOException("The connection was lost. What is here stays")
                                Log.i("palmwright", "piece ${p.number} of ${o.file} again soon: $e"); delay(1000L shl (tries - 1))
                            }
                        }
                    }
                } } }
            }
            show(o, Fetch.Checking)
            val now = AtomicInteger(); val bad = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
            coroutineScope { repeat(ABREAST) { launch { while (true) { val p = pieces.getOrNull(now.getAndIncrement()) ?: break; if (runInterruptible { hash(File(part, p.file), p.first, p.length) } != p.hash) bad += p.number } } } }
            if (bad.isEmpty()) {
                list.delete(); if (!part.renameTo(File(own, o.file))) throw IOException("The files could not be put in their place")
                got -= o.file; return
            }
            Log.w("palmwright", "${bad.size} pieces of ${o.file} are damaged"); list.writeText(done(o).filterKeys { it !in bad }.entries.joinToString("") { (n, size) -> "$n $size\n" })
        }
        throw IOException("Some files were damaged on their way. Try again")
    }
    /** Where the hub says that a file really lies. To ask it again for every piece takes longer than most of the pieces. */
    private val there = ConcurrentHashMap<String, String>()
    private suspend fun pull(o: Offer, p: Piece, to: File, more: suspend (Long) -> Unit) {
        val known = there[p.file]
        val call = http.newCall(Request.Builder().url(known ?: "${o.url}/${p.file}").header("Accept-Encoding", "identity").header("Range", "bytes=${p.first}-${p.first + p.length - 1}").build())
        calls[call] = o.file
        try {
            coroutineContext.ensureActive() // stop() may have come before the call was known to it.
            call.execute().use { r ->
                if (known != null && r.code in 400..499) { there -= p.file; throw IOException("the address is no longer good") }
                if (r.code in 400..499 && r.code != 408 && r.code != 429) throw Refused("The model is not there any more (${r.code})")
                if (r.code != 206) throw IOException("the server answered ${r.code}")
                there[p.file] = r.request.url.toString()
                val d = MessageDigest.getInstance("SHA-256"); var left = p.length
                RandomAccessFile(to, "rw").use { f ->
                    f.seek(p.first); val b = ByteArray(1 shl 16); val s = r.body.byteStream()
                    while (left > 0) { val n = s.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (n < 0) throw IOException("the connection ended"); f.write(b, 0, n); d.update(b, 0, n); left -= n; more(n.toLong()) }
                }
                if (hex(d) != p.hash) throw IOException("it was damaged on its way")
            }
        } finally { calls.remove(call) }
    }

    private suspend fun pull(o: Offer, part: File) {
        val from = part.length()
        val call = http.newCall(Request.Builder().url(o.url).header("Accept-Encoding", "identity").apply { if (from > 0) header("Range", "bytes=$from-") }.build())
        calls[call] = o.file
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
        } finally { calls.remove(call) }
    }
    private suspend fun show(o: Offer, f: Fetch) = withContext(Dispatchers.Main.immediate) { fetches[o.file] = f }

    private companion object {
        /** What has to stay free on the device. */
        const val SPARE = 1_000_000_000L
        const val TRIES = 6
        /** How many pieces come at the same time. */
        const val ABREAST = 8
        /** In the folder of a model that is on its way: the pieces that are here. */
        const val DONE = "pieces.done"
        /** A file without which a folder that a computer has filled is not whole. */
        const val WHOLE = "experts.index"
    }
}
