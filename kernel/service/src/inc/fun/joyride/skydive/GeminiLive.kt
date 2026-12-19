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
    private val model: String,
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

    @Volatile private var socket: GeminiSocket? = null
    @Volatile private var closed = false
    @Volatile var ready = false
        private set
    private var handle: String? = null
    private var reconnects = 0
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "Gemini-send") }

    fun start() { Thread({ loop() }, "Gemini-read").start() }

    private fun loop() {
        var reason: String? = null
        while (!closed) {
            try {
                val ws = GeminiSocket(URL, "x-goog-api-key", key)
                socket = ws
                ws.send(setup().toString())
                while (!closed) handle(JSONObject(ws.read() ?: break))
                reason = ws.closeReason?.takeIf { it.isNotEmpty() }
            } catch (e: Exception) {
                reason = e.message ?: e.javaClass.simpleName
            }
            ready = false
            if (closed) return
            // A resumable session survives Google's connection limit and short network drops.
            if (handle != null && reconnects < MAX_RECONNECTS) {
                reconnects++
                try { Thread.sleep(800) } catch (_: InterruptedException) { return }
                continue
            }
            break
        }
        if (!closed) listener.ended(LiveLogic.friendly(reason))
    }

    private fun setup(): JSONObject {
        val resumption = JSONObject().also { r -> handle?.let { r.put("handle", it) } }
        return JSONObject().put("setup", JSONObject()
            .put("model", "models/$model")
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO")))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instruction))))
            .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", functions)))
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put("realtimeInputConfig", JSONObject()
                .put("activityHandling", "START_OF_ACTIVITY_INTERRUPTS")
                .put("automaticActivityDetection", JSONObject().put("silenceDurationMs", 700)))
            .put("sessionResumption", resumption)
            .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject())))
    }

    private fun handle(message: JSONObject) {
        if (message.has("setupComplete")) {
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
            .put("id", id).put("name", name).put("scheduling", "WHEN_IDLE")
            .put("response", JSONObject().put("result", result))))))

    fun close() {
        closed = true
        ready = false
        socket?.close()
        sender.shutdown()
    }
}
