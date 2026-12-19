package inc.`fun`.joyride.skydive

/** Pure helpers for the Gemini session. No Android types, so they are unit-tested on the JVM. */
internal object LiveLogic {
    /** A Gemini API key is one token of letters, digits, '-' and '_'. We do not insist on the "AIza" prefix. */
    fun validKey(key: String): Boolean {
        val k = key.trim()
        return k.length in 20..200 && k.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' }
    }

    /** Gemini reads coordinates on a 0..1000 grid; the gesture layer needs 0..999 so the point is on screen. */
    fun clamp(v: Int): Int = v.coerceIn(0, 999)

    /** Finger path {fromX, fromY, toX, toY} that scrolls content in [direction] ("down" reveals content below). */
    fun scrollPath(direction: String): IntArray? = when (direction.trim().lowercase()) {
        "down" -> intArrayOf(500, 700, 500, 300)
        "up" -> intArrayOf(500, 300, 500, 700)
        "right" -> intArrayOf(800, 500, 200, 500)
        "left" -> intArrayOf(200, 500, 800, 500)
        else -> null
    }

    private val keys = setOf(
        "back", "esc", "escape", "home", "recents", "notifications", "enter", "return", "tab",
        "backspace", "delete", "left", "right", "up", "down", "ctrl+a",
    )

    fun allowedKey(key: String) = key.trim().lowercase() in keys

    /** Picks the launcher entry that best matches what the user said. [apps] holds (label, package) pairs. */
    fun bestApp(query: String, apps: List<Pair<String, String>>): Pair<String, String>? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        apps.firstOrNull { it.first.lowercase() == q }?.let { return it }
        apps.filter { it.first.lowercase().startsWith(q) }.minByOrNull { it.first.length }?.let { return it }
        apps.filter { it.first.lowercase().contains(q) }.minByOrNull { it.first.length }?.let { return it }
        return apps.filter { q.contains(it.first.lowercase()) && it.first.length >= 3 }
            .maxByOrNull { it.first.length }
    }

    /** True when another model or setup cannot help: the key is wrong or the quota is gone. */
    fun fatal(reason: String?): Boolean {
        val r = reason.orEmpty().lowercase()
        return r.contains("401") || r.contains("403") || r.contains("429") || r.contains("api key") || r.contains("quota")
    }

    /** Short, user-facing reason for a closed or failed connection. Never includes the key. */
    fun friendly(reason: String?): String {
        val r = reason.orEmpty().lowercase()
        return when {
            r.contains("401") || r.contains("403") || r.contains("api key") || r.contains("permission") ->
                "Google rejected the API key. Check it in Joyride options."
            r.contains("400") -> "Gemini refused the request. Check the model name and API key."
            r.contains("429") || r.contains("quota") -> "Gemini quota used up. Try again later."
            r.contains("resolve") || r.contains("unknownhost") || r.contains("timeout") || r.contains("connection") ->
                "Couldn't reach Gemini. Check your connection."
            else -> "Connection to Gemini ended."
        }
    }
}
