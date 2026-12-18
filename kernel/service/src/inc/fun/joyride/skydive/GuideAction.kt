package inc.`fun`.joyride.skydive

internal enum class GuideAction { SHOW, POINT, EXPLAIN, BLOCK }

internal fun guideAction(method: String) = when (method) {
    "skydive_cursor", "skydive_ink", "skydive_label" -> GuideAction.SHOW
    "click", "drag" -> GuideAction.POINT
    "type_text", "press_key" -> GuideAction.EXPLAIN
    else -> GuideAction.BLOCK
}
