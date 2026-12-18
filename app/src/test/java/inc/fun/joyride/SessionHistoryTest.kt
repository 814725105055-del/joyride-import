package inc.`fun`.joyride.skydive

import org.junit.Assert.*
import org.junit.Test

class SessionHistoryTest {
    private var now = 900_000L
    private val history = RecentSessions { now }

    @Test fun showsOnlyCategoriesAndResultsRelativeToEachSession() {
        history.record("click", true)
        history.begin()
        now += 62_500
        history.record("type_text", true)
        history.end()
        history.record("drag", true)
        history.begin()
        history.record("com.private.app secret text", false)
        assertEquals(
            "Current session\n+0:00 · Other · Failed\n\n" +
                "Last session\n+1:02 · Text input · Succeeded",
            history.message()
        )
    }

    @Test fun evictsOldActionsAndOldSessionsFirst() {
        history.begin()
        history.record("type_text", false)
        repeat(50) {
            now += 1000
            history.record("click", true)
        }
        history.end()
        val actions = history.message().lines().drop(1)
        assertEquals(50, actions.size)
        assertEquals("+0:50 · Tap · Succeeded", actions.first())
        assertEquals("+0:01 · Tap · Succeeded", actions.last())
        repeat(5) {
            history.begin()
            history.record("drag", true)
            history.end()
        }
        assertEquals(5, history.message().split("\n\n").size)
        assertFalse(history.message().contains("Tap"))
    }

    @Test fun clearingDuringASessionKeepsOnlySubsequentActions() {
        history.begin()
        history.record("click", true)
        history.end()
        history.begin()
        history.record("skydive_label", true)
        history.clear()
        assertEquals("", history.message())
        now += 3000
        history.record("press_key", false)
        history.end()
        assertEquals("Last session\n+0:03 · Key press · Failed", history.message())
    }
}
