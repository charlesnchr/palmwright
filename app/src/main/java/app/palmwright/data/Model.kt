package app.palmwright.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.palmwright.api.double
import app.palmwright.api.flag
import app.palmwright.api.get
import app.palmwright.api.json
import app.palmwright.api.list
import app.palmwright.api.long
import app.palmwright.api.text
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** One piece of what the agent did: words, thoughts or the use of a tool. */
sealed class Part { abstract val key: String }

class Words(override val key: String, text: String = "") : Part() { var text by mutableStateOf(text) }

class Thought(override val key: String, text: String = "", val started: Long, ended: Long? = null) : Part() {
    var text by mutableStateOf(text)
    var ended by mutableStateOf(ended)
}

enum class Doing { Writing, Running, Done, Failed }

class ToolUse(override val key: String, val name: String, val started: Long) : Part() {
    var doing by mutableStateOf(Doing.Writing)
    var input by mutableStateOf<JsonElement>(JsonObject(emptyMap()))
    /** The arguments as far as the model has written them. */
    var raw by mutableStateOf("")
    var output by mutableStateOf("")
    var metadata by mutableStateOf<JsonElement?>(null)
    var error by mutableStateOf<String?>(null)
    var ended by mutableStateOf<Long?>(null)

    fun arg(name: String) = input[name].text ?: partial(raw, name)
    val files: List<Change> get() = metadata["files"].list.mapNotNull(Change::of)
    /** A file that was written as a whole. The server gives no difference for those. */
    fun written(folder: String): Change? {
        if (name != "write" || error != null || ended == null) return null
        val lines = arg("content").orEmpty().removeSuffix("\n").lines()
        return Change(arg("path").orEmpty().removePrefix("$folder/"), "@@ -0,0 +1,${lines.size} @@\n" + lines.joinToString("\n") { "+$it" }, lines.size, 0, "added")
    }
    val exit get() = metadata["exit"].long?.toInt()
}

/** The value of a text argument in JSON that is not complete yet. */
fun partial(raw: String, name: String): String? {
    val at = raw.indexOf("\"$name\": \"").takeIf { it >= 0 } ?: return null
    val out = StringBuilder()
    var i = at + name.length + 5
    while (i < raw.length) {
        val c = raw[i]
        if (c == '"') break
        if (c == '\\') {
            if (i + 1 >= raw.length) break
            when (val e = raw[i + 1]) {
                'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r'); 'b' -> out.append('\b'); 'f' -> out.append('\u000c')
                'u' -> { if (i + 6 > raw.length) break; raw.substring(i + 2, i + 6).toIntOrNull(16)?.let { out.append(it.toChar()) }; i += 4 }
                else -> out.append(e)
            }
            i += 2
        } else { out.append(c); ++i }
    }
    return out.toString()
}

data class Change(val file: String, val patch: String, val added: Int, val removed: Int, val status: String) {
    companion object {
        fun of(e: JsonElement) = e["file"].text?.let { Change(it, e["patch"].text.orEmpty(), e["additions"].long?.toInt() ?: 0, e["deletions"].long?.toInt() ?: 0, e["status"].text ?: "modified") }
    }
}

data class Tokens(val input: Long, val output: Long, val kept: Long) {
    companion object { fun of(e: JsonElement?) = e?.let { Tokens(it["input"].long ?: 0, (it["output"].long ?: 0) + (it["reasoning"].long ?: 0), it["cache"]["read"].long ?: 0) } }
}

sealed class Message { abstract val id: String; abstract val time: Long }

class Said(override val id: String, override val time: Long, val text: String, waiting: Boolean) : Message() { var waiting by mutableStateOf(waiting) }

class Answer(override val id: String, override val time: Long) : Message() {
    val parts = mutableStateListOf<Part>()
    var error by mutableStateOf<String?>(null)
    var tokens by mutableStateOf<Tokens?>(null)
    var firstWord by mutableStateOf<Long?>(null)
    var ended by mutableStateOf<Long?>(null)
    fun tool(id: String) = parts.firstOrNull { it is ToolUse && it.key == id } as? ToolUse
}

class Ended(override val id: String, override val time: Long, val outcome: String, val error: String?) : Message()
class Shortened(override val id: String, override val time: Long, status: String) : Message() { var status by mutableStateOf(status) }

class Thread(val id: String, val folder: String, val created: Long) {
    var title by mutableStateOf<String?>(null)
    var updated by mutableLongStateOf(created)
    var running by mutableStateOf(false)
    var unseen by mutableStateOf(false)
    var archived by mutableStateOf(false)
    var parent: String? = null
    var agent by mutableStateOf("build")
    var variant by mutableStateOf<String?>(null)
    var provider by mutableStateOf<String?>(null)
    var model by mutableStateOf<String?>(null)
    var ask by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    val messages = mutableStateListOf<Message>()
    val name get() = title?.takeUnless { it.isBlank() } ?: "New thread"
    val project get() = folder.substringAfterLast('/')

    fun take(e: JsonElement) {
        title = e["title"].text
        e["agent"].text?.let { agent = it }
        e["model"].let { m -> m["variant"].text.let { variant = it.takeUnless { it == "default" } }; provider = m["providerID"].text; model = m["id"].text }
        e["time"].let { t ->
            updated = t["updated"].long ?: updated
            archived = t["archived"].long != null
            unseen = (t["idle"].long ?: 0) > (t["viewed"].long ?: 0) && t["idle"].long != null
        }
        failed = e["outcome"].text == "failed"
        ask = e["permissions"].list.any { it["effect"].text == "ask" }
        parent = e["parentID"].text
    }
}

data class Ask(val id: String, val thread: String, val action: String, val resources: List<String>, val metadata: JsonElement?, val tool: String?) {
    companion object {
        fun of(e: JsonElement) = Ask(e["id"].text!!, e["sessionID"].text!!, e["action"].text.orEmpty(), e["resources"].list.mapNotNull { it.text }, e["metadata"], e["source"]["id"].text)
    }
}

data class Choice(val value: String, val label: String, val description: String?)
data class Field(val key: String, val title: String, val description: String?, val choices: List<Choice>, val several: Boolean, val free: Boolean, val required: Boolean)
data class Question(val id: String, val thread: String, val title: String, val fields: List<Field>) {
    companion object {
        fun of(e: JsonElement) = Question(e["id"].text!!, e["sessionID"].text.orEmpty(), e["title"].text.orEmpty(), e["fields"].list.filter { it["hidden"].flag != true && it["type"].text in setOf("string", "multiselect") }.map { f ->
            Field(f["key"].text!!, f["title"].text ?: f["key"].text!!, f["description"].text, f["options"].list.map { Choice(it["value"].text.orEmpty(), it["label"].text.orEmpty(), it["description"].text) },
                f["type"].text == "multiselect", f["custom"].flag == true || f["options"].list.isEmpty(), f["required"].flag == true)
        })
    }
}

data class Step(val text: String, val status: String)

/** `kept` is the part of `total` that the engine still knew and does not read again. */
data class EngineState(val on: Boolean = false, val state: String = "idle", val model: String? = null, val context: Int? = null, val read: Int = 0, val total: Int = 0, val kept: Int = 0, val words: Int = 0, val rate: Double? = null, val why: String? = null) {
    companion object {
        fun of(e: JsonElement) = EngineState(e["engine"].text == "ready", e["state"].text ?: "idle", e["model"].text, e["context"].long?.toInt(), e["read"].long?.toInt() ?: 0, e["total"].long?.toInt() ?: 0, e["kept"].long?.toInt() ?: 0, e["words"].long?.toInt() ?: 0, e["rate"].double, e["why"].text)
    }
}

fun message(e: JsonElement): Message? {
    val id = e["id"].text ?: return null
    val time = e["time"]["created"].long ?: 0
    return when (e["type"].text) {
        "user" -> Said(id, time, e["text"].text.orEmpty(), false)
        "assistant" -> Answer(id, time).apply {
            e["content"].list.forEachIndexed { i, c ->
                when (c["type"].text) {
                    "text" -> parts += Words("$id/$i", c["text"].text.orEmpty())
                    "reasoning" -> parts += Thought("$id/$i", c["text"].text.orEmpty(), c["time"]["created"].long ?: time, c["time"]["completed"].long ?: e["time"]["completed"].long)
                    "tool" -> parts += ToolUse(c["id"].text!!, c["name"].text.orEmpty(), c["time"]["created"].long ?: time).apply {
                        val s = c["state"]
                        when (s["status"].text) {
                            "streaming" -> raw = s["input"].text.orEmpty()
                            "running" -> { doing = Doing.Running; input = s["input"] ?: input; metadata = s["metadata"] }
                            "completed" -> { doing = Doing.Done; input = s["input"] ?: input; metadata = s["metadata"]; output = output(s["content"]) }
                            "error" -> { doing = Doing.Failed; input = s["input"] ?: input; metadata = s["metadata"]; output = output(s["content"]); error = s["error"]["message"].text }
                        }
                        ended = c["time"]["completed"].long
                    }
                }
            }
            error = e["error"]["message"].text
            tokens = Tokens.of(e["tokens"])
            firstWord = e["time"]["firstToken"].long
            ended = e["time"]["completed"].long
        }
        "idle" -> Ended(id, time, e["outcome"].text ?: "succeeded", e["error"]["message"].text)
        "compaction" -> Shortened(id, time, e["status"].text ?: "completed")
        else -> null
    }
}
fun output(content: JsonElement?) = content.list.mapNotNull { it["text"].text }.joinToString("\n")
fun parse(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()
