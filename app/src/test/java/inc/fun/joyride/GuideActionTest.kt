package inc.`fun`.joyride.skydive

import inc.`fun`.joyride.skydive.GuideAction.*
import org.junit.Assert.*
import org.junit.Test

class GuideActionTest {
    @Test fun onlyVisualCommandsRunInGuideMode() {
        for (method in listOf("skydive_cursor", "skydive_label", "skydive_ink"))
            assertEquals(SHOW, guideAction(method))
        for (method in listOf("click", "drag")) assertEquals(POINT, guideAction(method))
        for (method in listOf("press_key", "type_text")) assertEquals(EXPLAIN, guideAction(method))
        assertEquals(BLOCK, guideAction("future_command"))
    }
}
