package app.palmwright.run

import android.content.Context
import android.net.ConnectivityManager
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.zip.GZIPInputStream

/** The small Alpine system in which the agent's commands run. It lies in the app's own folder and needs no root. */
class Linux(private val context: Context) {
    val lib = File(context.applicationInfo.nativeLibraryDir)
    val root = File(context.filesDir, "linux")
    val home = File(context.filesDir, "home")
    val projects = File(home, "projects")
    private val stamp = File(context.filesDir, "linux.version")
    private val version get() = "alpine-3.25.1-${context.assets.openFd("linux.tgz").use { it.length }}"

    /** Packages that the user had added to the system before an update replaced it. */
    private val again = File(context.filesDir, "linux.packages")

    val ready get() = runCatching { stamp.readText() == version }.getOrDefault(false)

    /** Unpack it if it is not there yet. An update replaces the system and keeps the home folder. */
    suspend fun install(progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        projects.mkdirs()
        if (!ready) {
            // Beside the old one, so that a phone that goes off in between keeps a system that works.
            val fresh = File(context.filesDir, "linux.new")
            remove(fresh)
            val size = context.assets.openFd("linux.tgz").use { it.length }
            context.assets.open("linux.tgz", android.content.res.AssetManager.ACCESS_STREAMING).use { raw ->
                val counted = Counted(raw) { progress(it.toFloat() / size) }
                unpack(BufferedInputStream(GZIPInputStream(counted, 1 shl 16), 1 shl 18), fresh)
            }
            val world = File(root, "etc/apk/world")
            val before = if (world.exists()) world.readLines() else emptyList()
            stamp.delete()
            remove(root)
            check(fresh.renameTo(root)) { "The new system could not be put in its place" }
            val own = before - world.readLines().toSet()
            if (own.isNotEmpty()) again.writeText(own.joinToString("\n"))
            File(root, "root").listFiles()?.forEach { f ->
                val to = File(home, f.name)
                if (!to.exists()) f.copyRecursively(to)
            }
            stamp.writeText(version)
        }
        names()
    }

    /** Install what the user had added before. It needs the network, so it is tried at every start until it works. */
    suspend fun addAgain() {
        if (!again.exists()) return
        val names = again.readLines().filter { it.isNotBlank() }
        if (names.isEmpty() || run(home, "apk", "add", *names.toTypedArray()).first == 0) again.delete()
    }

    /** Android has no /etc/resolv.conf, so tell the Linux programs which name servers the phone uses now. */
    fun names() {
        val net = context.getSystemService(ConnectivityManager::class.java)
        val found = net.getLinkProperties(net.activeNetwork)?.dnsServers.orEmpty().mapNotNull { it.hostAddress?.substringBefore('%') }
        val all = (found.filter { !it.startsWith("fe80") } + listOf("1.1.1.1", "8.8.8.8")).distinct().take(3)
        runCatching { File(root, "etc/resolv.conf").writeText(all.joinToString("") { "nameserver $it\n" }) }
    }

    /** Run something to its end. */
    suspend fun run(folder: File, vararg args: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        val p = ProcessBuilder(command(*args)).directory(folder.also { it.mkdirs() }).redirectErrorStream(true).apply { environment().clear(); environment().putAll(this@Linux.environment(mapOf("GIT_TERMINAL_PROMPT" to "0"))) }.start()
        p.outputStream.close()
        val text = p.inputStream.bufferedReader().readText()
        p.waitFor() to text
    }
    /** A project is a git repository from the start, because the agent's changes are followed with git. */
    suspend fun project(path: String) {
        val folder = outside(path)
        if (!File(folder, ".git").exists() && folder != home) run(folder, "git", "init", "-q")
    }
    suspend fun clone(link: String, name: String) {
        val (code, text) = run(projects, "git", "clone", "--depth", "50", link, name)
        if (code != 0) throw java.io.IOException(text.trim().lines().lastOrNull { it.isNotBlank() } ?: "git ended with $code")
    }
    /** Where a folder of the Linux system lies on the phone. */
    fun outside(path: String) = File(home, path.removePrefix("/root").trimStart('/'))

    fun command(vararg args: String) = listOf(File(lib, "libenter.so").path, *args)

    fun environment(extra: Map<String, String> = emptyMap()) = mapOf(
        "PALMWRIGHT_ROOT" to root.path, "PALMWRIGHT_HOME" to home.path, "PALMWRIGHT_LIB" to lib.path, "PATH" to "/system/bin", "TZ" to java.util.TimeZone.getDefault().id,
    ) + extra

    private class Counted(private val from: InputStream, private val tell: (Long) -> Unit) : InputStream() {
        private var read = 0L
        override fun read() = from.read().also { if (it >= 0) tell(++read) }
        override fun read(b: ByteArray, off: Int, len: Int) = from.read(b, off, len).also { if (it > 0) { read += it; tell(read) } }
    }

    companion object {
        /** Delete a folder without following its links, which may lead anywhere. */
        fun remove(folder: File) {
            if (!Files.exists(folder.toPath(), LinkOption.NOFOLLOW_LINKS)) return
            Files.walkFileTree(folder.toPath(), object : SimpleFileVisitor<Path>() {
                // Some folders forbid their owner to change them, such as those that proot makes for /system.
                override fun preVisitDirectory(d: Path, a: BasicFileAttributes) = FileVisitResult.CONTINUE.also { Os.chmod(d.toString(), 0b111_000_000) }
                override fun visitFileFailed(f: Path, e: java.io.IOException): FileVisitResult {
                    if (!Files.isDirectory(f, LinkOption.NOFOLLOW_LINKS)) throw e
                    Os.chmod(f.toString(), 0b111_000_000)
                    return FileVisitResult.SKIP_SUBTREE.also { remove(f.toFile()) }
                }
                override fun visitFile(f: Path, a: BasicFileAttributes) = FileVisitResult.CONTINUE.also { Files.delete(f) }
                override fun postVisitDirectory(d: Path, e: java.io.IOException?) = FileVisitResult.CONTINUE.also { Files.delete(d) }
            })
        }

        fun unpack(from: InputStream, to: File) {
            to.mkdirs()
            val block = ByteArray(512)
            val buffer = ByteArray(1 shl 17)
            var long: String? = null
            var longLink: String? = null
            fun full(b: ByteArray, n: Int): Boolean {
                var at = 0
                while (at < n) { val k = from.read(b, at, n - at); if (k < 0) return false; at += k }
                return true
            }
            fun text(at: Int, n: Int): String { var end = at; while (end < at + n && block[end] != 0.toByte()) ++end; return String(block, at, end - at) }
            while (full(block, 512)) {
                if (block.all { it == 0.toByte() }) break
                val size = text(124, 12).trim().ifEmpty { "0" }.toLong(8)
                val pad = ((512 - size % 512) % 512).toInt()
                val type = block[156].toInt().toChar()
                val prefix = if (text(257, 5) == "ustar" && block[262] == 0.toByte()) text(345, 155) else ""
                val name = long ?: if (prefix.isEmpty()) text(0, 100) else "$prefix/${text(0, 100)}"
                val link = longLink ?: text(157, 100)
                if (type == 'L' || type == 'K' || type == 'x' || type == 'g') {
                    val data = ByteArray(size.toInt()); full(data, data.size); full(block, pad)
                    when (type) {
                        'L' -> long = String(data).trimEnd('\u0000')
                        'K' -> longLink = String(data).trimEnd('\u0000')
                        'x' -> {
                            var at = 0
                            while (at < data.size) { // "LENGTH KEY=VALUE\n", the length in bytes
                                val space = data.indexOfFrom(' '.code.toByte(), at)
                                val n = String(data, at, space - at).toInt()
                                val (k, v) = String(data, space + 1, at + n - space - 2).split('=', limit = 2)
                                if (k == "path") long = v
                                if (k == "linkpath") longLink = v
                                at += n
                            }
                        }
                    }
                    continue
                }
                long = null; longLink = null
                val file = File(to, name.removePrefix("./"))
                val mode = text(100, 8).trim().ifEmpty { "644" }.toInt(8)
                when (type) {
                    '5' -> { file.mkdirs(); Os.chmod(file.path, mode or 0b111_000_000) }
                    '2' -> { file.parentFile?.mkdirs(); file.delete(); Os.symlink(link, file.path) }
                    '1' -> { File(to, link.removePrefix("./")).copyTo(file, true); Os.chmod(file.path, mode or 0b110_000_000) }
                    '0', '\u0000' -> {
                        file.parentFile?.mkdirs()
                        var left = size
                        file.outputStream().use { out ->
                            while (left > 0) {
                                val k = from.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                                check(k > 0) { "The archive ends early" }
                                out.write(buffer, 0, k); left -= k
                            }
                        }
                        Os.chmod(file.path, mode or 0b110_000_000)
                    }
                }
                if (type == '0' || type == '\u0000') full(block, pad)
            }
        }
        private fun ByteArray.indexOfFrom(b: Byte, from: Int): Int { var i = from; while (this[i] != b) ++i; return i }
    }
}
