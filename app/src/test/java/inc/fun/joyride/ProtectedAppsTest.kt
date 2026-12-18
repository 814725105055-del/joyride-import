package inc.`fun`.joyride.skydive

import inc.`fun`.joyride.skydive.ProtectedApps.App
import org.junit.Assert.assertEquals
import org.junit.Test

class ProtectedAppsTest {
    @Test fun oneChoicePerPackageEvenWithLauncherAliasesAndIdenticalNames() {
        val apps = ProtectedApps.choices(
            listOf(App("joy", "Joyride"), App("b.mail", "Mail"), App("b.mail", "Compose"),
                App("a.mail", "Mail"), App("bank", "Bank")),
            "joy", emptySet()
        )
        assertEquals(listOf(App("bank", "Bank"), App("a.mail", "Mail (a.mail)"),
            App("b.mail", "Mail (b.mail)")), apps)
    }

    @Test fun savedAppsRemainRemovableWhenTheirLauncherEntryDisappears() {
        val mail = App("example.mail", "Mail")
        val apps = ProtectedApps.choices(listOf(mail), "joy", setOf("example.mail", "example.hidden"))
        assertEquals(listOf(App("example.hidden", "example.hidden"), mail), apps)
    }
}
