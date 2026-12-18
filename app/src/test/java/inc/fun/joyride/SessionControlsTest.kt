package inc.`fun`.joyride.skydive

import inc.`fun`.joyride.skydive.SessionControls.Action.*
import org.junit.Assert.*
import org.junit.Test

class SessionControlsTest {
    @Test fun onlyVisualCommandsRunInGuideMode() {
        val guide = SessionControls(guide = true)
        for (method in listOf("skydive_cursor", "skydive_label", "skydive_ink"))
            assertEquals(RUN, guide.action(method))
        for (method in listOf("click", "drag")) assertEquals(POINT, guide.action(method))
        for (method in listOf("press_key", "type_text")) assertEquals(EXPLAIN, guide.action(method))
        assertEquals(BLOCK, guide.action("future_command"))
    }

    @Test fun pauseSuppressesAllActionsAndPreservesTheMicrophoneChoice() {
        for (guide in listOf(true, false)) for (muted in listOf(true, false)) {
            val live = SessionControls(guide, muted)
            val paused = live.copy(paused = true)
            assertFalse(paused.recording)
            for (method in listOf("click", "drag", "press_key", "type_text", "skydive_ink"))
                assertEquals(BLOCK, paused.action(method))
            val resumed = paused.copy(paused = false)
            assertEquals(!muted, resumed.recording)
            assertEquals(if (guide) POINT else RUN, resumed.action("click"))
        }
    }
}
