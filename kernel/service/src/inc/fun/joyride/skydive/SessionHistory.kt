package inc.`fun`.joyride.skydive

import android.app.AlertDialog
import android.content.Context
import android.os.SystemClock

internal object SessionHistory {
    private val history = RecentSessions(SystemClock::elapsedRealtime)

    fun clear() = history.clear()
    fun begin() = history.begin()
    fun end() = history.end()
    fun record(method: String, success: Boolean) = history.record(method, success)

    fun show(context: Context): AlertDialog {
        val message = history.message()
        val dialog = AlertDialog.Builder(context)
            .setTitle("Session activity")
            .setMessage(message.ifEmpty { "No recent activity." })
            .setPositiveButton("Close", null)
        if (message.isNotEmpty()) {
            dialog.setNeutralButton("Clear history") { _, _ -> history.clear() }
        }
        return dialog.show()
    }
}

internal class RecentSessions(private val now: () -> Long) {
    private class Session(val start: Long) {
        val actions = ArrayDeque<String>()
    }

    private val sessions = ArrayDeque<Session>()
    private var active: Session? = null

    fun begin() {
        if (active == null) active = Session(now())
    }

    fun end() {
        active = null
    }

    fun clear() {
        sessions.clear()
        active?.actions?.clear()
    }

    fun record(method: String, success: Boolean) {
        val session = active ?: return
        val category = when (method) {
            "guide" -> "Guidance"
            "click" -> "Tap"
            "drag" -> "Drag"
            "press_key" -> "Key press"
            "type_text" -> "Text input"
            "skydive_scroll" -> "Scroll"
            "skydive_cursor" -> "Cursor movement"
            "skydive_ink" -> "Drawing"
            "skydive_label" -> "Label"
            else -> "Other"
        }
        if (session.actions.isEmpty()) {
            if (sessions.size == 5) sessions.removeLast()
            sessions.addFirst(session)
        }
        val seconds = (now() - session.start) / 1000
        val time = "+${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
        val result = if (success) "Succeeded" else "Failed"
        if (session.actions.size == 50) session.actions.removeLast()
        session.actions.addFirst("$time · $category · $result")
    }

    fun message(): String = sessions.mapIndexed { index, session ->
        val age = if (sessions.first() === active) index else index + 1
        val title = when (age) {
            0 -> "Current session"
            1 -> "Last session"
            else -> "$age sessions ago"
        }
        title + "\n" + session.actions.joinToString("\n")
    }.joinToString("\n\n")
}
