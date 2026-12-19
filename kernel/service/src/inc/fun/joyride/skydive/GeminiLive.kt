package inc.`fun`.joyride.skydive

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Gemini Live session over a WebSocket, authenticated only by the user's own API key.
 * Reads on its own thread; every [Listener] callback arrives on that thread.
 */
internal class GeminiLive(
    private val key: String,
    models: List<String>,
    private val instruction: String,
    private val functions: JSONArray,
    private val listener: Listener,
) {
    interface Listener {
        fun ready()
        fun audio(pcm: ByteArray)
        fun interrupted()
        fun toolCall(id: String, name: String, args: JSONObject)
        fun ended(reason: String?)
    }

    private companion object {
        const val URL = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        const val MAX_RECONNECTS = 3
    }

    /** One way to open the session: a model name, and whether the optional extras (resumption, compression) are sent. */
    private data class Attempt(val model: String, val extras: Boolean)

    // Each model is tried with the extras first, then with the plain setup that is known to work everywhere.
    private val attempts = models.flatMap { listOf(Attempt(it, true), Attempt(it, false)) }

    @Volatile private var socket: GeminiSocket? = null
    @Volatile private var closed = false
    @Volatile var ready = false
        private set
    private var working: Attempt? = null
    /** The model that accepted the session, or null before that. */
    val model: String? get() = working?.model
    private var handle: String? = null
    private var reconnects = 0
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "Gemini-send") }

    fun start() { Thread({ loop() }, "Gemini-read").start() }

    private fun loop() {
        var reason: String? = null
        var next = 0
        while (!closed) {
            val choice = working ?: attempts.getOrNull(next++) ?: break
            try {
                val ws = GeminiSocket(URL, "x-goog-api-key", key)
                socket = ws
                ws.send(setup(choice).toString())
                while (!closed) handle(JSONObject(ws.read() ?: break), choice)
                reason = ws.closeReason?.takeIf { it.isNotEmpty() }
            } catch (e: Exception) {
                reason = e.message ?: e.javaClass.simpleName
            }
            ready = false
            if (closed) return
            if (working != null) {
                // A resumable session survives Google's connection limit and short network drops.
                if (handle != null && reconnects < MAX_RECONNECTS) {
                    reconnects++
                    try { Thread.sleep(800) } catch (_: InterruptedException) { return }
                    continue
                }
                break
            }
            // Never reached setupComplete: a wrong key or quota will not get better with another model.
            if (LiveLogic.fatal(reason)) break
            try { Thread.sleep(300) } catch (_: InterruptedException) { return }
        }
        if (!closed) listener.ended(LiveLogic.friendly(reason))
    }

    private fun setup(choice: Attempt): JSONObject {
        val body = JSONObject()
            .put("model", "models/${choice.model}")
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO")))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruction))))
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", functions)))
            .put("outputAudioTranscription", JSONObject())
        if (choice.extras) {
            body.put("realtimeInputConfig", JSONObject()
                .put("automaticActivityDetection", JSONObject().put("silenceDurationMs", 700)))
            body.put("sessionResumption", JSONObject().also { r -> handle?.let { r.put("handle", it) } })
            body.put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
        }
        return JSONObject().put("setup", body)
    }

    private fun handle(message: JSONObject, choice: Attempt) {
        if (message.has("setupComplete")) {
            working = choice
            ready = true
            reconnects = 0
            listener.ready()
        }
        message.optJSONObject("sessionResumptionUpdate")?.let { update ->
            if (update.optBoolean("resumable")) update.optString("newHandle").takeIf { it.isNotEmpty() }?.let { handle = it }
        }
        message.optJSONObject("serverContent")?.let { content ->
            if (content.optBoolean("interrupted")) listener.interrupted()
            val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts")
            for (i in 0 until (parts?.length() ?: 0)) {
                val data = parts!!.getJSONObject(i).optJSONObject("inlineData") ?: continue
                listener.audio(Base64.decode(data.getString("data"), Base64.DEFAULT))
            }
        }
        val calls = message.optJSONObject("toolCall")?.optJSONArray("functionCalls") ?: return
        for (i in 0 until calls.length()) {
            val call = calls.getJSONObject(i)
            listener.toolCall(call.optString("id"), call.optString("name"), call.optJSONObject("args") ?: JSONObject())
        }
    }

    private fun send(message: JSONObject) {
        if (closed || sender.isShutdown) return
        sender.execute {
            val ws = socket
            try { if (ws != null && !closed && ready) ws.send(message.toString()) }
            catch (_: Exception) { ws?.close() } // the reader thread reports the closed connection
        }
    }

    private fun media(kind: String, mime: String, data: ByteArray, length: Int) = send(
        JSONObject().put("realtimeInput", JSONObject().put(kind, JSONObject()
            .put("mimeType", mime).put("data", Base64.encodeToString(data, 0, length, Base64.NO_WRAP)))))

    fun sendAudio(chunk: ByteArray, length: Int) = media("audio", "audio/pcm;rate=16000", chunk, length)

    fun sendImage(jpeg: ByteArray) = media("video", "image/jpeg", jpeg, jpeg.size)

    fun respond(id: String, name: String, result: String) = send(JSONObject().put("toolResponse",
        JSONObject().put("functionResponses", JSONArray().put(JSONObject()
            .put("id", id).put("name", name)
            .put("response", JSONObject().put("result", result))))))

    fun close() {
        closed = true
        ready = false
        socket?.close()
        sender.shutdown()
    }
}
