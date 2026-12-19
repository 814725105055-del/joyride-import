package inc.`fun`.joyride

import inc.`fun`.joyride.skydive.LiveLogic
import inc.`fun`.joyride.skydive.LiveTools
import org.junit.Assert.*
import org.junit.Test

class LiveLogicTest {
    @Test fun apiKeyShapeIsChecked() {
        assertTrue(LiveLogic.validKey("AIzaSyA-1234567890_abcdefghijklmnopqrs"))
        assertTrue(LiveLogic.validKey("  AIzaSyA-1234567890_abcdefghijklmnopqrs \n"))
        assertFalse(LiveLogic.validKey("short"))
        assertFalse(LiveLogic.validKey("has space inside the key 1234567890"))
        assertFalse(LiveLogic.validKey(""))
    }

    @Test fun coordinatesStayOnScreen() {
        assertEquals(0, LiveLogic.clamp(-5))
        assertEquals(999, LiveLogic.clamp(1000))
        assertEquals(500, LiveLogic.clamp(500))
    }

    @Test fun scrollDownMovesFingerUp() {
        val down = LiveLogic.scrollPath("down")!!
        assertTrue(down[1] > down[3])
        val up = LiveLogic.scrollPath(" UP ")!!
        assertTrue(up[1] < up[3])
        assertTrue(LiveLogic.scrollPath("left")!![0] < LiveLogic.scrollPath("left")!![2])
        assertNull(LiveLogic.scrollPath("sideways"))
        assertTrue(LiveLogic.scrollPath("down")!!.all { it in 0..999 })
    }

    @Test fun onlyKnownKeysAreAllowed() {
        assertTrue(LiveLogic.allowedKey("Enter"))
        assertTrue(LiveLogic.allowedKey("recents"))
        assertFalse(LiveLogic.allowedKey("power"))
        assertFalse(LiveLogic.allowedKey("ctrl+alt+delete"))
    }

    @Test fun appNamesAreMatched() {
        val apps = listOf("Chrome" to "com.android.chrome", "Camera" to "com.cam", "Settings" to "com.settings",
            "Google Maps" to "com.maps", "Maps Go" to "com.mapsgo")
        assertEquals("com.android.chrome", LiveLogic.bestApp("chrome", apps)?.second)
        assertEquals("com.settings", LiveLogic.bestApp("Sett", apps)?.second)
        assertEquals("com.mapsgo", LiveLogic.bestApp("maps", apps)?.second) // prefix match, shortest label
        assertEquals("com.maps", LiveLogic.bestApp("google maps", apps)?.second)
        assertEquals("com.android.chrome", LiveLogic.bestApp("open chrome please", apps)?.second)
        assertNull(LiveLogic.bestApp("whatsapp", apps))
        assertNull(LiveLogic.bestApp("", apps))
    }

    @Test fun failuresNeverLeakDetails() {
        assertTrue(LiveLogic.friendly("HTTP/1.1 403 Forbidden").contains("API key"))
        assertTrue(LiveLogic.friendly("429 quota exceeded").contains("quota"))
        assertTrue(LiveLogic.friendly("UnknownHostException").contains("reach"))
        assertEquals("Connection to Gemini ended.", LiveLogic.friendly(null))
    }

    @Test fun badKeyOrQuotaStopsTheModelSearch() {
        assertTrue(LiveLogic.fatal("HTTP/1.1 403 Forbidden"))
        assertTrue(LiveLogic.fatal("API key not valid"))
        assertFalse(LiveLogic.fatal("models/x is not found for API version v1beta"))
        assertFalse(LiveLogic.fatal(null))
    }

    @Test fun toolsAreDeclaredWithRequiredArguments() {
        val tools = LiveTools.declarations(blocking = true)
        val names = (0 until tools.length()).map { tools.getJSONObject(it).getString("name") }
        assertEquals(listOf("open_app", "tap", "long_press", "swipe", "scroll", "type_text", "press_key", "wait"), names)
        val tap = tools.getJSONObject(1)
        assertEquals("BLOCKING", tap.getString("behavior"))
        assertEquals(2, tap.getJSONObject("parameters").getJSONArray("required").length())
        assertFalse(LiveTools.declarations(blocking = false).getJSONObject(0).has("behavior"))
    }
}
