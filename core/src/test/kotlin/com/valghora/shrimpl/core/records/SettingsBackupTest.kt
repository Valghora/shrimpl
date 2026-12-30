package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.WindowSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Backing up and restoring app settings (R11.12): the file, what a restore does, and how Shrimpl and the app agree on it. */
class SettingsBackupTest {
    private val built = Profile(
        name = "Example",
        appId = "example",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#3367D6",
    )

    /** [built] with every setting a backup holds changed. */
    private val changed = built.copy(
        name = "Example 2",
        startUrl = "https://example.org/",
        internalDomains = listOf("example.org"),
        allowMicrophone = !built.allowMicrophone,
        allowCamera = !built.allowCamera,
        allowNotifications = !built.allowNotifications,
        allowLocation = !built.allowLocation,
        stayConnected = !built.stayConnected,
        enableMultiWindow = !built.enableMultiWindow,
        defaultWindowDp = WindowSize(1000, 700),
        minWindowDp = WindowSize(300, 300),
        userAgentMode = UaMode.DESKTOP,
        headerMode = HeaderMode.CUSTOM,
        headerColor = "#112233",
        darkMode = DarkMode.DARK,
        pullToRefresh = true,
        adBlocking = AdBlocking.ADS,
        hideAppBanners = true,
        pauseWhenScreenOff = false,
        pauseOnPowerSave = true,
        hiddenElements = listOf(HiddenElement("#banner", "Banner")),
    )

    private val record = WebAppRecord.create(
        built, IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('E')), templateVersion = 1, signerFingerprint = "AA", now = 0L,
    )

    private fun read(text: String) = SettingsBackup.read(text) as SettingsBackup.Result.Read

    @Test
    fun aFileBringsEverySettingBack() {
        val file = read(SettingsBackup.write(listOf(AppBackup.of(changed), AppBackup.of(built.copy(appId = "other")))))
        assertEquals(listOf("example", "other"), file.apps.map { it.appId })
        assertNull(file.of("missing"))
        val plan = requireNotNull(requireNotNull(file.of("example")).planFor(built))
        assertEquals("the live settings", LiveSettings.of(changed), LiveSettings.of(plan.applied))
        assertEquals("only a rebuild changes the rest", LiveSettings.of(changed).applyTo(built), plan.applied)
        assertEquals(changed, plan.waiting.applyTo(plan.applied))
        assertEquals("the app already has them", RebuildChanges(), AppBackup.of(changed).planFor(changed)?.waiting)
    }

    @Test
    fun shrimplsOwnSettingsAreAFileOfTheirOwn() {
        val shrimpl = ShrimplBackup(
            theme = "DARK", badgeTheme = "MONO", appIcon = "LIME", installMethod = "ROOT", clickAction = "OPEN",
            resolveOnTap = true, hapticFeedback = false, homeLayout = "TILES", updateFrequency = "DAY", preReleases = true,
        )
        assertEquals(SettingsBackup.Result.Read(emptyList(), shrimpl), SettingsBackup.read(SettingsBackup.write(shrimpl)))
        assertNull("a file of apps has none", read(SettingsBackup.write(listOf(AppBackup.of(built)))).shrimpl)
        val later = read("""{"format":"shrimpl-settings","version":1,"shrimpl":{"theme":"DARK","added":"later"}}""")
        assertEquals("what a later version added is left out", ShrimplBackup(theme = "DARK"), later.shrimpl)
        assertEquals("a file of nothing", SettingsBackup.Result.NotABackup, SettingsBackup.read("""{"format":"shrimpl-settings","version":1}"""))
    }

    @Test
    fun onlyTheLiveSettingsThatDifferAreChanges() {
        assertEquals(LiveChanges(), LiveChanges.between(built, built.copy(name = "Another")))
        assertEquals(LiveChanges(darkMode = DarkMode.DARK), LiveChanges.between(built, built.copy(darkMode = DarkMode.DARK)))
        assertEquals(LiveSettings.of(changed), LiveSettings.of(LiveChanges.between(built, changed).applyTo(built)))
        assertNull("App options offers no Auto", AppBackup.of(built.copy(userAgentMode = UaMode.AUTO)).live.userAgentMode)
    }

    @Test
    fun aFileIsNamedForWhatItHolds() {
        assertEquals("Example settings 2026-01-31.json", SettingsBackup.fileName("Example", LocalDate.of(2026, 1, 31)))
        assertEquals("A B settings 2026-01-31.json", SettingsBackup.fileName("A/B?", LocalDate.of(2026, 1, 31)))
    }

    @Test
    fun aFileTooLongIsNoBackup() {
        val text = SettingsBackup.write(listOf(AppBackup.of(changed)))
        assertEquals(SettingsBackup.read(text), SettingsBackup.read(text.byteInputStream()))
        assertEquals(SettingsBackup.Result.NotABackup, SettingsBackup.read((text + " ".repeat(SettingsBackup.MAX_BYTES)).byteInputStream()))
    }

    @Test
    fun anythingElseIsNoBackup() {
        val none = SettingsBackup.Result.NotABackup
        listOf("", "not JSON", "[]", "{}", """{"format":"other","version":1,"apps":[]}""", """{"format":"shrimpl-settings","apps":[]}""", """{"format":"shrimpl-settings","version":1}""")
            .forEach { assertEquals(it, none, SettingsBackup.read(it)) }
        assertEquals("a cut file", none, SettingsBackup.read(SettingsBackup.write(listOf(AppBackup.of(built))).dropLast(20)))
        assertEquals("a value of another kind", none, SettingsBackup.read("""{"format":"shrimpl-settings","version":1,"apps":[{"appId":"example","live":{"headerMode":{}}}]}"""))
        assertEquals(SettingsBackup.Result.TooNew, SettingsBackup.read("""{"format":"shrimpl-settings","version":2,"apps":"later"}"""))
        assertEquals("a setting added later is skipped", listOf(AppBackup("example")), read("""{"format":"shrimpl-settings","version":1,"apps":[{"appId":"example","later":1}]}""").apps)
    }

    /** One choice this version doesn't know is left out; the rest of the app's settings and the other apps come back. */
    @Test
    fun aChoiceThisVersionDoesntKnowStaysAsItIs() {
        val file = read(
            """{"format":"shrimpl-settings","version":1,"apps":[
                {"appId":"example","live":{"headerMode":"plaid","darkMode":"dark","adBlocking":"later"},"rebuild":{"allowCamera":true}},
                {"appId":"other"}]}""",
        )
        assertEquals(listOf(AppBackup("example", LiveChanges(darkMode = DarkMode.DARK), RebuildChanges(allowCamera = true)), AppBackup("other")), file.apps)
    }

    @Test
    fun aByteOrderMarkIsSkipped() {
        val text = SettingsBackup.write(listOf(AppBackup.of(changed)))
        assertEquals(SettingsBackup.read(text), SettingsBackup.read("\uFEFF$text".byteInputStream()))
    }

    @Test
    fun aRestoreTakesOnlyValuesTheAppCouldHave() {
        val invalid = listOf(
            RebuildChanges(name = ""),
            RebuildChanges(startUrl = "javascript:alert(1)"),
            RebuildChanges(startUrl = "https://elsewhere.example/"),
            RebuildChanges(minWindowDp = WindowSize(1, 1)),
            RebuildChanges(internalDomains = listOf("example.com") + List(200) { "a$it.example" }),
        )
        invalid.forEach { assertNull(it.toString(), AppBackup("example", rebuild = it).planFor(built)) }
        assertNull(AppBackup("example", live = LiveChanges(headerColor = "red")).planFor(built))
        val hidden = listOf(HiddenElement("#a{}body", "Escapes"), HiddenElement("#b", "Fine"))
        assertEquals(listOf("#b"), AppBackup("example", live = LiveChanges(hiddenElements = hidden)).planFor(built)?.applied?.hiddenElements?.map { it.selector })
        assertEquals("a setting that is missing stays", RestorePlan(built, RebuildChanges()), AppBackup("example").planFor(built))
    }

    /** Shrimpl's own backup has what waits in the app, unless that makes no valid app. */
    @Test
    fun aRecordsBackupHasTheChangesThatWait() {
        assertEquals(AppBackup.of(built), record.backup())
        assertEquals("Waiting", record.copy(waiting = RebuildChanges(name = "Waiting")).backup().rebuild.name)
        assertEquals("Example", record.copy(waiting = RebuildChanges(name = "")).backup().rebuild.name)
    }

    @Test
    fun aRestoreWaitsUntilTheAppHasTakenIt() {
        val restored = requireNotNull(record.restored(AppBackup.of(changed), id = 7))
        assertEquals(DarkMode.DARK, restored.profile.darkMode)
        assertEquals("a rebuild is what changes the name", "Example", restored.profile.name)
        assertEquals("Example 2", restored.waiting?.name)
        assertEquals("what waited before the restore doesn't come back", restored, restored.appWaits(RebuildChanges(allowCamera = true), taken = null))
        assertEquals("nor does an earlier restore", restored, restored.appWaits(RebuildChanges(), taken = 6))

        val taken = restored.appWaits(requireNotNull(restored.waiting), taken = 7)
        assertNull(taken.restored)
        assertEquals(restored.waiting, taken.waiting)
        assertNull("the user discarded them in the app", taken.appWaits(RebuildChanges(), taken = null).waiting)
        assertNull(record.restored(AppBackup("example", rebuild = RebuildChanges(name = "")), id = 8))
        assertNull("nothing to rebuild", record.restored(AppBackup.of(built), id = 9)?.waiting)
        assertEquals("read back as written", restored, WebAppRecord.decode(WebAppRecord.encode(restored)))
    }

    /** A rebuild leaves only what it didn't make, and the app still learns that its own changes were replaced. */
    @Test
    fun aRebuildTakesTheRestoredChanges() {
        val restored = requireNotNull(record.restored(AppBackup.of(changed), id = 7))
        fun built(profile: Profile) = restored.installed(profile, restored.iconOptions, 2, 1, "AA", now = 1L)
        val done = built(requireNotNull(restored.waiting).applyTo(restored.profile))
        assertEquals(changed, done.profile)
        assertNull(done.waiting)
        assertEquals(7L, done.restored)
        val other = built(restored.profile)
        assertNotNull(other.waiting)
        assertTrue("made for another reason, it left them waiting", other.waiting == restored.waiting)
    }
}
