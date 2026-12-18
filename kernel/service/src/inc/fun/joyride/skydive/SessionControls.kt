package inc.`fun`.joyride.skydive

internal data class SessionControls(
    val guide: Boolean,
    val muted: Boolean = false,
    val paused: Boolean = false,
) {
    val recording get() = !paused && !muted

    enum class Action { RUN, POINT, EXPLAIN, BLOCK }

    fun action(method: String): Action = when {
        paused -> Action.BLOCK
        !guide -> Action.RUN
        else -> when (method) {
            "skydive_cursor", "skydive_ink", "skydive_label" -> Action.RUN
            "click", "drag" -> Action.POINT
            "type_text", "press_key" -> Action.EXPLAIN
            else -> Action.BLOCK
        }
    }
}
