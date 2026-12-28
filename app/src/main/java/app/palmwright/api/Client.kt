package app.palmwright.api

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val json = Json { ignoreUnknownKeys = true; isLenient = true }

operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)?.takeIf { it !is JsonNull }
val JsonElement?.text: String? get() = (this as? JsonPrimitive)?.contentOrNull
val JsonElement?.long: Long? get() = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
val JsonElement?.double: Double? get() = (this as? JsonPrimitive)?.doubleOrNull
val JsonElement?.flag: Boolean? get() = (this as? JsonPrimitive)?.booleanOrNull
val JsonElement?.list: List<JsonElement> get() = (this as? JsonArray).orEmpty()

class ApiError(val code: Int, message: String) : IOException(message)

/** Talks to the opencode server that this app runs, and to the way from it to the engine. */
class Client(private val server: String, private val gateway: String, private val secret: String) {
    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val streams = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()
    private val basic = Credentials.basic("opencode", secret)

    private fun request(path: String, query: Map<String, String?>) = Request.Builder().header("Authorization", basic).url(
        "$server$path".toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) } }.build(),
    )
    suspend fun get(path: String, vararg query: Pair<String, String?>) = send(request(path, query.toMap()).build())
    suspend fun post(path: String, body: JsonElement = JsonObject(emptyMap()), vararg query: Pair<String, String?>) =
        send(request(path, query.toMap()).post(body.toString().toRequestBody(JSON)).build())
    suspend fun patch(path: String, body: JsonElement) = send(request(path, emptyMap()).patch(body.toString().toRequestBody(JSON)).build())
    suspend fun delete(path: String) = send(request(path, emptyMap()).delete().build())

    private suspend fun send(request: Request): JsonElement? {
        val (code, text) = suspendCancellableCoroutine { wait: CancellableContinuation<Pair<Int, String>> ->
            val call = http.newCall(request)
            wait.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { if (wait.isActive) wait.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) {
                    try { response.use { wait.resume(it.code to it.body.string()) } } catch (e: IOException) { if (wait.isActive) wait.resumeWithException(e) }
                }
            })
        }
        val body = if (text.isBlank()) null else runCatching { json.parseToJsonElement(text) }.getOrNull()
        if (code >= 400) throw ApiError(code, body["message"].text ?: body["data"]["message"].text ?: body["error"]["message"].text ?: "The server answered $code")
        return body
    }

    /** Somebody is about to ask, so the engine may load. */
    suspend fun wake(model: String) { send(Request.Builder().url("$gateway/wake?model=$model").header("Authorization", "Bearer $secret").post("".toRequestBody(JSON)).build()) }

    /** The engine shall leave so many MiB to other apps, and may go after so many seconds without a question. */
    suspend fun rest(room: Int, seconds: Int?) { send(Request.Builder().url("$gateway/rest?room=$room" + (seconds?.let { "&seconds=$it" } ?: "")).header("Authorization", "Bearer $secret").post("".toRequestBody(JSON)).build()) }

    /** Lets other apps ask the model at this port with this key. With port 0 no longer. */
    suspend fun share(port: Int, key: String) { send(Request.Builder().url("$gateway/share").header("Authorization", "Bearer $secret").post(JsonObject(mapOf("port" to JsonPrimitive(port), "key" to JsonPrimitive(key))).toString().toRequestBody(JSON)).build()) }

    val events: Flow<JsonElement> get() = stream(request("/api/event", emptyMap()).build())
    val engine: Flow<JsonElement> get() = stream(Request.Builder().url("$gateway/status/stream").header("Authorization", "Bearer $secret").build())

    /** Events until the connection ends, which counts as a failure, so that whoever listens starts again. */
    private fun stream(request: Request) = callbackFlow {
        val source = EventSources.createFactory(streams).newEventSource(request.newBuilder().header("Accept", "text/event-stream").build(), object : EventSourceListener() {
            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                runCatching { json.parseToJsonElement(data) }.getOrNull()?.let { trySendBlocking(it) }
            }
            override fun onClosed(eventSource: EventSource) { close(IOException("The stream ended")) }
            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) { close(t ?: IOException("The stream broke: ${response?.code}")) }
        })
        awaitClose { source.cancel() }
    }.buffer(4096)

    private companion object { val JSON = "application/json".toMediaType() }
}
