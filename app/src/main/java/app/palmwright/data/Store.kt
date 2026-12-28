package app.palmwright.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.palmwright.api.ApiError
import app.palmwright.api.Client
import app.palmwright.api.get
import app.palmwright.api.json
import app.palmwright.api.list
import app.palmwright.api.long
import app.palmwright.api.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Everything the screens show. It lives on the main thread and follows the server's events. */
class Store(private val scope: CoroutineScope) {
    val threads = mutableStateMapOf<String, Thread>()
    val asks = mutableStateListOf<Ask>()
    val questions = mutableStateListOf<Question>()
    var engine by mutableStateOf(EngineState())
    var notice by mutableStateOf<Notice?>(null)
    var listed by mutableStateOf(false)
    /** Called when a thread's agent starts or stops. */
    var onWork: (Thread, Boolean) -> Unit = { _, _ -> }
    private var client: Client? = null
    private var jobs = listOf<Job>()
    private val pending = HashMap<String, StringBuilder>()

    class Notice(val text: String, val action: String? = null, val run: () -> Unit = {})

    fun connect(to: Client) {
        jobs.forEach { it.cancel() }
        client = to
        jobs = listOf(
            scope.launch(Dispatchers.Main) {
                while (true) {
                    runCatching { refresh() }
                    runCatching { to.events.collect { on(it["type"].text ?: "", it["data"], it["created"].long ?: System.currentTimeMillis()) } }
                    delay(400)
                }
            },
            scope.launch(Dispatchers.Main) {
                while (true) {
                    runCatching { to.engine.collect(::onEngine) }
                    delay(700)
                }
            },
        )
    }

    private var woken = 0L
    private var wokenFor = ""
    /** The model on the phone loads while the question is still being written. */
    fun wake(model: String) {
        val now = System.currentTimeMillis()
        if (now - woken < 60_000 && model == wokenFor || threads.values.any { it.running }) return
        woken = now; wokenFor = model
        scope.launch { runCatching { client?.wake(model) } }
    }

    /** The engine takes most of the phone's memory, which other apps need once the user looks at those. */
    fun rest(room: Int, seconds: Int?) {
        woken = 0
        scope.launch { runCatching { client?.rest(room, seconds) } }
    }

    /** Let other apps ask the model at this port, or none at port 0. `then` hears why it did not work, or null. */
    fun share(port: Int, key: String, then: (String?) -> Unit) {
        val to = client ?: return then(null) // It is asked again once the server is there.
        scope.launch { then(runCatching { to.share(port, key) }.exceptionOrNull()?.let { it.message ?: "It did not start" }) }
    }

    private suspend fun refresh() {
        val c = client ?: return
        val all = c.get("/api/session", "limit" to "200", "order" to "desc")["data"].list
        val active = (c.get("/api/session/active")["data"] as? JsonObject)?.keys.orEmpty()
        val found = all.mapNotNull { e -> e["id"].text?.also { id -> threads.getOrPut(id) { Thread(id, e["location"]["directory"].text.orEmpty(), e["time"]["created"].long ?: 0) }.take(e) } }.toSet()
        threads.keys.filter { it !in found }.forEach(threads::remove)
        threads.values.forEach { it.running = it.id in active }
        listed = true
        asks.clear(); questions.clear()
        threads.values.map { it.folder }.distinct().take(12).forEach { d ->
            runCatching { c.get("/api/permission/request", "location[directory]" to d)["data"].list.mapTo(asks, Ask::of) }
            runCatching { c.get("/api/form", "location[directory]" to d)["data"].list.mapTo(questions, Question::of) }
        }
        threads.values.filter { it.loaded }.forEach { load(it) }
    }

    suspend fun load(t: Thread) {
        val c = client ?: return
        val fresh = c.get("/api/session/${t.id}/message", "limit" to "200", "order" to "desc")["data"].list.reversed().mapNotNull(::message)
        t.messages.clear(); t.messages.addAll(fresh)
        t.loaded = true
    }

    private fun answer(d: JsonElement?): Answer? = threads[d["sessionID"].text]?.messages?.lastOrNull { it.id == d["assistantMessageID"].text } as? Answer

    private fun onEngine(e: JsonElement) {
        when (e["type"].text) {
            "status" -> engine = EngineState.of(e)
            "call" -> pending[e["id"].text!!] = StringBuilder()
            "arguments" -> {
                val id = e["id"].text ?: return
                val all = pending[id]?.append(e["text"].text.orEmpty()) ?: return
                threads.values.filter { it.running && it.loaded }.forEach { t -> (t.messages.lastOrNull { it is Answer } as? Answer)?.tool(id)?.let { if (it.doing == Doing.Writing) it.raw = all.toString() } }
            }
        }
    }

    private fun on(type: String, d: JsonElement?, at: Long) {
        val t = threads[d["sessionID"].text]
        when (type) {
            "session.created" -> if (t == null) scope.launch(Dispatchers.Main) { runCatching { take(client!!.get("/api/session/${d["sessionID"].text}")["data"]) } }
            "session.deleted" -> threads.remove(d["sessionID"].text)
            "session.renamed" -> t?.title = d["title"].text
            "session.archived" -> t?.archived = true
            "session.unarchived" -> t?.archived = false
            "session.viewed" -> t?.unseen = false
            "session.agent.selected" -> t?.agent = d["agent"].text ?: "build"
            "session.model.selected" -> t?.apply { variant = d["model"]["variant"].text.takeUnless { it == "default" }; provider = d["model"]["providerID"].text; model = d["model"]["id"].text }
            "session.permissions" -> t?.ask = d["permissions"].list.any { it["effect"].text == "ask" }
            "session.inbox.enqueued" -> if (t != null && d["item"]["type"].text == "user") {
                val id = d["inboxID"].text!!
                t.updated = at
                if (t.loaded && t.messages.none { it.id == id }) {
                    t.messages.removeAll { it is Said && it.id.startsWith("local") }
                    t.messages += Said(id, at, d["item"]["payload"]["text"].text.orEmpty(), true)
                }
            }
            "session.inbox.delivered" -> t?.messages?.firstOrNull { it.id == d["inboxID"].text }?.let { m ->
                (m as? Said)?.waiting = false
                if (t.messages.last() !== m) { t.messages.remove(m); t.messages += m }
            }
            "session.inbox.cancelled" -> t?.messages?.removeAll { it.id == d["inboxID"].text }
            "session.execution.started" -> t?.let { it.running = true; it.failed = false; it.updated = at; onWork(it, true) }
            "session.execution.succeeded", "session.execution.failed", "session.execution.interrupted" -> t?.let {
                it.running = false; it.updated = at; it.failed = type.endsWith("failed")
                if (open === it) seen(it) else it.unseen = true
                if (it.loaded) {
                    val outcome = type.substringAfterLast('.')
                    it.messages += Ended("end$at", at, outcome, d["error"]["message"].text)
                    for (m in it.messages) if (m is Answer) for (p in m.parts) if (p is ToolUse && p.doing < Doing.Done) { p.doing = Doing.Failed; p.error = "Stopped"; p.ended = at }
                }
                onWork(it, false)
            }
            "session.step.started" -> if (t != null && t.loaded) { val id = d["assistantMessageID"].text!!; if (t.messages.none { it.id == id }) t.messages += Answer(id, at) }
            "session.step.first-token" -> answer(d)?.firstWord = at
            "session.step.ended", "session.step.failed" -> answer(d)?.apply { ended = at; tokens = Tokens.of(d["tokens"]); error = d["error"]["message"].text }
            "session.text.started" -> answer(d)?.apply { parts += Words("$id/${parts.size}") }
            "session.text.delta" -> (answer(d)?.parts?.lastOrNull { it is Words } as? Words)?.let { it.text += d["delta"].text.orEmpty() }
            "session.text.ended" -> (answer(d)?.parts?.lastOrNull { it is Words } as? Words)?.text = d["text"].text.orEmpty()
            "session.reasoning.started" -> answer(d)?.apply { parts += Thought("$id/${parts.size}", "", at) }
            "session.reasoning.delta" -> (answer(d)?.parts?.lastOrNull { it is Thought } as? Thought)?.let { it.text += d["delta"].text.orEmpty() }
            "session.reasoning.ended" -> (answer(d)?.parts?.lastOrNull { it is Thought } as? Thought)?.let { it.text = d["text"].text.orEmpty(); it.ended = at }
            "session.tool.input.started" -> answer(d)?.apply { val id = d["id"].text!!; if (tool(id) == null) parts += ToolUse(id, d["name"].text.orEmpty(), at).also { it.raw = pending[id]?.toString().orEmpty() } }
            "session.tool.input.ended" -> answer(d)?.tool(d["id"].text.orEmpty())?.raw = d["text"].text.orEmpty()
            "session.tool.called" -> answer(d)?.tool(d["id"].text.orEmpty())?.apply { input = d["input"] ?: input; doing = Doing.Running; pending.remove(key) }
            "session.tool.progress" -> answer(d)?.tool(d["id"].text.orEmpty())?.metadata = d["metadata"]
            "session.tool.success" -> answer(d)?.tool(d["id"].text.orEmpty())?.apply { doing = Doing.Done; output = output(d["content"]); metadata = d["metadata"]; ended = at }
            "session.tool.failed" -> answer(d)?.tool(d["id"].text.orEmpty())?.apply { doing = Doing.Failed; output = output(d["content"]); error = d["error"]["message"].text; metadata = d["metadata"]; ended = at }
            "session.compaction.started" -> if (t != null && t.loaded) t.messages += Shortened(d["compactionID"].text ?: d["messageID"].text ?: "short$at", at, "running")
            "session.compaction.ended", "session.compaction.failed" -> (t?.messages?.lastOrNull { it is Shortened } as? Shortened)?.status = if (type.endsWith("ended")) "completed" else "failed"
            "permission.asked" -> d?.let { e -> if (asks.none { it.id == e["id"].text }) asks += Ask.of(e); t?.let { onWork(it, true) } }
            "permission.replied" -> asks.removeAll { it.id == d["requestID"].text }
            "form.created" -> d["form"]?.let { questions += Question.of(it) }
            "form.replied", "form.cancelled" -> questions.removeAll { it.id == (d["formID"].text ?: d["id"].text) }
        }
    }

    private fun take(e: JsonElement?): Thread? {
        val id = e["id"].text ?: return null
        return threads.getOrPut(id) { Thread(id, e["location"]["directory"].text.orEmpty(), e["time"]["created"].long ?: System.currentTimeMillis()) }.also { it.take(e!!) }
    }

    /** Runs something and tells the user when it does not work. */
    fun act(what: String, run: suspend (Client) -> Unit) = scope.launch(Dispatchers.Main) {
        try { run(client ?: throw ApiError(0, "The agent is still starting")) } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            notice = Notice("$what. ${e.message}")
        }
    }

    suspend fun create(folder: String, draft: Draft): Thread {
        val made = client!!.post("/api/session", buildJsonObject {
            putJsonObject("location") { put("directory", folder) }
            put("agent", draft.agent)
            draft.model?.let { put("model", it.json(draft.think)) }
            put("permissions", rules(draft.ask))
        })["data"]
        return take(made)!!.also { it.loaded = true }
    }

    fun send(t: Thread, text: String) {
        if (t.loaded) t.messages += Said("local${System.nanoTime()}", System.currentTimeMillis(), text, true)
        act("The message was not sent") { it.post("/api/session/${t.id}/prompt", buildJsonObject { put("text", text) }) }
    }
    fun stop(t: Thread) = act("The agent did not stop") { it.post("/api/session/${t.id}/interrupt") }
    /** The thread that the user looks at. */
    var open: Thread? = null
        set(t) { field = t; t?.let(::seen) }
    private fun seen(t: Thread) { t.unseen = false; scope.launch(Dispatchers.Main) { runCatching {
            val idle = client?.get("/api/session/${t.id}")["data"]["time"]["idle"] ?: return@launch
            client?.post("/api/session/${t.id}/view", buildJsonObject { put("idle", idle) })
        } } }
    fun rename(t: Thread, title: String) { t.title = title; act("The name was not changed") { it.patch("/api/session/${t.id}", buildJsonObject { put("title", title) }) } }
    fun delete(t: Thread) { threads.remove(t.id); act("The thread was not deleted") { it.delete("/api/session/${t.id}") } }
    fun archive(t: Thread, yes: Boolean = true) {
        t.archived = yes
        if (yes) notice = Notice("Archived ${t.name}", "Undo") { archive(t, false) }
        act("The thread was not archived") { it.patch("/api/session/${t.id}", buildJsonObject { put("archived", yes) }) }
    }
    fun compact(t: Thread) = act("The thread was not shortened") { it.post("/api/session/${t.id}/compact") }
    fun agent(t: Thread, agent: String) { t.agent = agent; act("The mode was not changed") { it.post("/api/session/${t.id}/agent", buildJsonObject { put("agent", agent) }) } }
    fun model(t: Thread, m: ModelRef, think: Boolean) {
        t.provider = m.provider; t.model = m.id; t.variant = if (think) "think" else null
        act("The model was not changed") { it.post("/api/session/${t.id}/model", buildJsonObject { put("model", m.json(think)) }) }
    }
    fun access(t: Thread, ask: Boolean) { t.ask = ask; act("The permissions were not changed") { it.patch("/api/session/${t.id}", buildJsonObject { put("permissions", rules(ask)) }) } }
    fun reply(a: Ask, decision: String) { asks.remove(a); act("The answer did not arrive") { it.post("/api/session/${a.thread}/permission/${a.id}/reply", buildJsonObject { put("decision", decision) }) } }
    fun answer(q: Question, given: Map<String, List<String>>) {
        questions.remove(q)
        act("The answer did not arrive") {
            it.post("/api/session/${q.thread}/form/${q.id}/reply", buildJsonObject {
                putJsonObject("answer") { q.fields.forEach { f -> given[f.key]?.let { v -> if (f.several) putJsonArray(f.key) { v.forEach { add(JsonPrimitive(it)) } } else if (v.isNotEmpty()) put(f.key, v.first()) } } }
            })
        }
    }
    fun dismiss(q: Question) { questions.remove(q); act("The question was not closed") { it.delete("/api/session/${q.thread}/form/${q.id}") } }

    /** The changes of all turns so far, one entry for each file. */
    suspend fun changes(t: Thread): Result<List<Change>> = runCatching {
        val c = client ?: throw ApiError(0, "The agent is still starting")
        if (!t.loaded) load(t)
        val first = t.messages.firstOrNull { it is Said } ?: return@runCatching emptyList()
        c.get("/api/session/${t.id}/diff", "from" to first.id, "context" to "3")["data"].list.mapNotNull(Change::of).ifEmpty {
            t.messages.filterIsInstance<Answer>().flatMap { it.parts }.filterIsInstance<ToolUse>().filter { it.doing == Doing.Done }.flatMap { u -> u.files.ifEmpty { listOfNotNull(u.written(t.folder)) } }
        }
    }

    private fun rules(ask: Boolean) = buildJsonArray {
        fun rule(action: String, effect: String) = add(buildJsonObject { put("action", action); put("resource", "*"); put("effect", effect) })
        if (ask) { rule("shell", "ask"); rule("edit", "ask") } else { rule("*", "allow") }
    }
}

data class ModelRef(val provider: String, val id: String, val name: String, val note: String = "") {
    fun json(think: Boolean) = buildJsonObject { put("id", id); put("providerID", provider); if (think) put("variant", "think") }
}

/** What the next message goes with. */
data class Draft(val agent: String = "build", val think: Boolean = false, val ask: Boolean = false, val model: ModelRef? = null)
