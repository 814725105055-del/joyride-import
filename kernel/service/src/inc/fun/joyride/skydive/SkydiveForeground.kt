package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.*
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import inc.`fun`.joyride.ApiKeyStore
import inc.`fun`.joyride.MainActivity
import inc.`fun`.joyride.R
import inc.`fun`.joyride.StartWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * A voice session with Gemini Live using the user's own API key. Gemini hears the microphone, sees a small screenshot
 * every couple of seconds and calls tools; this service runs those tools through the accessibility layer.
 */
class SkydiveForeground : android.app.Service() {
    companion object {
        private val current = MutableStateFlow<SkydiveForeground?>(null)
        val session = current.asStateFlow()
        val active get() = current.value
        private const val FRAME_EVERY_MS = 2000L
        private const val MAX_FRAME_AGE_MS = 15_000L
    }
    private val main = Handler(Looper.getMainLooper())
    private val timing by lazy { JSONObject(assets.open("skydive/timing.json").bufferedReader()
        .use { it.readText() }) }
    private val transport get() = timing.getJSONObject("transport")
    private val handshake get() = transport.getInt("skydiveHandshakeMs")
    private val deadline = Runnable { end("Connection timed out") }
    private val start = SystemClock.elapsedRealtime()
    private lateinit var ax: SkydiveWindows
    private lateinit var screen: Rect
    private var controls: SkydiveOverlays? = null
    private var gesture: SkydiveGesture? = null
    private var gemini: GeminiLive? = null
    private var audio: LiveAudio? = null
    private var target: SkydiveWindows.Target? = null
    private var serial = 0L
    private var connectedAt = 0L
    private var frameAt = 0L
    private var frameLandscape = false
    private var capturing = false
    private var actions = 0
    @Volatile var generation = -1L
        private set
    private val locked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = end("Screen locked")
    }
    private val ticker = object : Runnable {
        override fun run() {
            if (active !== this@SkydiveForeground || connectedAt == 0L) return
            sendFrame()
            main.postDelayed(this, FRAME_EVERY_MS)
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { end(); stopSelf(); return START_NOT_STICKY }
        if (active != null) return START_NOT_STICKY
        val access = SkydiveWindows.instance
        val keys = ApiKeyStore(this)
        val apiKey = keys.read()
        if (access == null || apiKey == null) {
            if (apiKey == null) MainActivity.update("Add your Gemini API key in Joyride options.")
            stopSelf()
            return START_NOT_STICKY
        }
        ax = access
        ax.dismissEndAlert()
        val manager = getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel("session", getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
        val note = notification("Tap to stop the microphone and control")
        startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        current.value = this
        registerReceiver(locked, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        try {
            screen = ax.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
            controls = SkydiveOverlays(ax, timing.getJSONObject("overlay").getLong("announcementMs"))
            gesture = SkydiveGesture(ax, screen, controls!!, timing.getJSONObject("input").getLong("skydiveHoldMs"))
            MainActivity.update(getString(R.string.connecting))
            StartWidget.refresh(this)
            check(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
            gemini = GeminiLive(apiKey, keys.models(), LiveTools.instruction,
                LiveTools.declarations(blocking = false), listener).also { it.start() }
            main.postDelayed(deadline, handshake.toLong())
            main.postDelayed({ end(getString(R.string.pill_timeout), timedOut = true) }, transport.getLong("skydiveCallMs"))
        } catch (_: Exception) { end("Could not start. Check app control and try again.") }
        return START_NOT_STICKY
    }

    private fun notification(text: String): Notification {
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "session").setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle(getString(R.string.session_active)).setContentText(text.take(120))
            .setContentIntent(stop).setOngoing(true).setOnlyAlertOnce(true).build()
    }

    /** Shows what Gemini is doing in the notification, so a problem can be seen without a computer. */
    private fun status(text: String) {
        if (active !== this) return
        getSystemService(NotificationManager::class.java)?.notify(1, notification(text))
    }

    private val listener = object : GeminiLive.Listener {
        override fun ready() { main.post { connected() } }
        override fun audio(pcm: ByteArray) { this@SkydiveForeground.audio?.enqueue(pcm) }
        override fun interrupted() { this@SkydiveForeground.audio?.interrupt() }
        override fun toolCall(id: String, name: String, args: JSONObject) {
            main.post { if (active === this@SkydiveForeground) runTool(name, args) { gemini?.respond(id, name, it) } }
        }
        override fun ended(reason: String?) { main.post { end(reason) } }
    }

    private fun connected() {
        if (active !== this || connectedAt != 0L) return
        connectedAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(deadline)
        controls?.connected(true)
        MainActivity.update(getString(R.string.listening))
        status("Connected: ${gemini?.model ?: "?"}")
        audio = LiveAudio({ chunk, n -> gemini?.sendAudio(chunk, n) }, { why -> main.post { end(why) } }).also { it.start() }
        observe()
        main.post(ticker)
        Log.i("Joyride", "Connected in ${SystemClock.elapsedRealtime() - start} ms")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::screen.isInitialized) observe()
    }

    fun observe() {
        if (active !== this) return
        val bounds = ax.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
        val resized = bounds != screen
        val next = runCatching { ax.target() }.getOrNull()
        if (!resized && target == next) return
        // The gesture mapper shares this Rect. Invalidate old coordinates after rotation.
        if (resized) { screen.set(bounds); frameAt = 0L }
        controls?.targetChanged(next != null)
        target = next
        interruptInput()
    }

    fun interruptInput() {
        generation = if (target == null) -1L else ++serial
        gesture?.cancel()
    }

    /**
     * Send one screenshot to Gemini. Nothing is sent while no ordinary app window can be controlled, which covers the
     * lock screen, password fields and Android permission dialogs.
     */
    private fun sendFrame(done: (Boolean) -> Unit = {}) {
        if (active !== this || capturing) return done(false)
        observe()
        if (target == null) return done(false)
        capturing = true
        LiveScreen.capture(ax) { jpeg, landscape ->
            main.post {
                capturing = false
                if (active !== this) return@post done(false)
                // The screen may have changed (lock, password field, permission dialog) while the picture was taken.
                observe()
                if (jpeg != null && target != null) {
                    gemini?.sendImage(jpeg)
                    frameAt = SystemClock.elapsedRealtime()
                    frameLandscape = landscape
                }
                done(jpeg != null)
            }
        }
    }

    /** Run one Gemini tool call and answer with what actually happened. */
    private fun runTool(name: String, a: JSONObject, send: (String) -> Unit) {
        observe()
        status("Gemini asked: $name ${a.toString().take(60)}")
        val reply: (String) -> Unit = { text -> status("$name: $text"); send(text) }
        if (++actions > 200) return reply("FAILED: Action limit for one session reached. Tell the user.")
        // Wait for the app to react, then send a fresh screenshot before answering so Gemini can verify.
        fun finish(ok: Boolean, what: String) {
            main.postDelayed({ sendFrame { sent ->
                val shot = if (sent) "A new screenshot was sent. Check it, then immediately call the next tool if the user's task is not finished, or briefly say it is done."
                           else "No new screenshot could be sent; wait a moment and look again."
                reply(if (ok) "OK: $what. $shot" else "FAILED: $what. $shot")
            } }, 800)
        }
        fun frameProblem(): String? {
            if (SystemClock.elapsedRealtime() - frameAt > MAX_FRAME_AGE_MS) return "No recent screenshot yet. Wait a moment and look again."
            if (frameLandscape != (screen.width() > screen.height())) return "The screen rotated since the last screenshot. Wait for a new one."
            return null
        }
        try {
            when (name) {
                "open_app" -> {
                    val app = LiveLogic.bestApp(a.optString("name"), LiveTools.launchable(this))
                    val intent = app?.let { packageManager.getLaunchIntentForPackage(it.second) }
                    if (app == null || intent == null) return finish(false, "No installed app matches \"${a.optString("name")}\"")
                    ax.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    finish(true, "Opened ${app.first}")
                }
                "press_key" -> {
                    val key = a.optString("key").trim().lowercase()
                    if (!LiveLogic.allowedKey(key)) return reply("FAILED: Unknown key \"$key\".")
                    val global = when (key) {
                        "back", "esc", "escape" -> AccessibilityService.GLOBAL_ACTION_BACK
                        "home" -> AccessibilityService.GLOBAL_ACTION_HOME
                        "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
                        "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                        else -> null
                    }
                    if (global != null) return finish(ax.performGlobalAction(global), "Pressed $key")
                    val window = target ?: return reply(blocked())
                    finish(SkydiveEditor.apply(ax, window, JSONObject().put("key", key), null), "Pressed $key")
                }
                "type_text" -> {
                    val window = target ?: return reply(blocked())
                    val text = a.optString("text")
                    if (a.optBoolean("replace_all")) SkydiveEditor.apply(ax, window, JSONObject().put("key", "ctrl+a"), null)
                    finish(SkydiveEditor.apply(ax, window, JSONObject(), text),
                        "Typed ${text.length} characters into the focused field")
                }
                "tap", "long_press" -> {
                    if (target == null) return reply(blocked())
                    frameProblem()?.let { return reply("FAILED: $it") }
                    val x = LiveLogic.clamp(a.optInt("x", -1)); val y = LiveLogic.clamp(a.optInt("y", -1))
                    if (a.optInt("x", -1) !in 0..1000 || a.optInt("y", -1) !in 0..1000) return reply("FAILED: x and y must be 0 to 1000.")
                    val p = JSONObject().put("x", x).put("y", y)
                    if (name == "long_press") p.put("mouse_button", "right")
                    glide(x, y, onError = { reply("FAILED: Android could not run $name.") }) {
                        if (target == null) return@glide reply(blocked())
                        gesture?.apply("click", p, 1000, 1000) { ok ->
                            main.post { finish(ok, "${if (name == "tap") "Tapped" else "Long-pressed"} at ($x, $y)") }
                        }
                    }
                }
                "swipe", "scroll" -> {
                    if (target == null) return reply(blocked())
                    frameProblem()?.let { return reply("FAILED: $it") }
                    val path = if (name == "scroll") LiveLogic.scrollPath(a.optString("direction"))
                        else intArrayOf(a.optInt("from_x", -1), a.optInt("from_y", -1), a.optInt("to_x", -1), a.optInt("to_y", -1))
                    if (path == null || path.any { it !in 0..1000 }) return reply("FAILED: Invalid swipe or scroll arguments.")
                    val p = JSONObject().put("from_x", LiveLogic.clamp(path[0])).put("from_y", LiveLogic.clamp(path[1]))
                        .put("to_x", LiveLogic.clamp(path[2])).put("to_y", LiveLogic.clamp(path[3]))
                    glide(LiveLogic.clamp(path[0]), LiveLogic.clamp(path[1]),
                        onError = { reply("FAILED: Android could not run $name.") }) {
                        if (target == null) return@glide reply(blocked())
                        gesture?.apply("drag", p, 1000, 1000) { ok ->
                            main.post { finish(ok, if (name == "scroll") "Scrolled ${a.optString("direction")}" else "Swiped") }
                        }
                    }
                }
                "wait" -> {
                    val seconds = a.optInt("seconds", 1).coerceIn(1, 10)
                    main.postDelayed({ finish(true, "Waited $seconds seconds") }, seconds * 1000L)
                }
                else -> reply("FAILED: Unknown tool $name.")
            }
        } catch (e: Exception) {
            Log.w("Joyride", "Tool $name failed: ${e.javaClass.simpleName}")
            reply("FAILED: Android could not run $name.")
        }
    }

    /** Move the visible pointer to the spot first, so the user can see where Joy is about to act. */
    private fun glide(x: Int, y: Int, onError: () -> Unit, then: () -> Unit) {
        controls?.point(x * screen.width() / 1000f, y * screen.height() / 1000f, false, 350)
        main.postDelayed({
            if (active === this) {
                try { observe(); then() } catch (e: Exception) {
                    Log.w("Joyride", "Action failed: ${e.javaClass.simpleName}")
                    onError()
                }
            }
        }, 500)
    }

    private fun blocked() = "FAILED: No controllable window. The screen may be locked, a password field or Android permission dialog is showing, or Joyride is in front. Ask the user to handle it or open an app."

    fun end(reason: String? = null, timedOut: Boolean = false) {
        if (active !== this) return
        current.value = null
        ax.clearBinding()
        generation = -1
        main.removeCallbacksAndMessages(null)
        gesture?.cancel()
        runCatching { unregisterReceiver(locked) }
        gemini?.close()
        audio?.close()
        val pillShown = try {
            timedOut && reason != null && controls?.showEndPill(reason) == true
        } catch (e: RuntimeException) {
            Log.w("Joyride", "Could not show timeout message", e)
            false
        }
        if (!pillShown) controls?.close()
        StartWidget.refresh(this)
        if (reason == null && connectedAt != 0L) StartWidget.sessionCompleted(this)
        MainActivity.update(reason.orEmpty())
        if (reason != null && !pillShown) Toast.makeText(this, reason, Toast.LENGTH_SHORT).show()
        Log.i("Joyride", "${reason ?: "Session ended"} · $actions actions")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() { end(); super.onDestroy() }
}
