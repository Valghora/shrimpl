package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.discovery.Discovery
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.WindowSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        backend = BackendRef.APK_BUILDER,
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
        listOf(""""later"""", "[}]", "[]]", """["]""").forEach {
            assertEquals(it, none, SettingsBackup.read("""{"format":"shrimpl-settings","version":1,"apps":$it}"""))
        }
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

    /** An app that this version can't read, such as one from a later version, takes neither the others nor what can be read of it with it. */
    @Test
    fun anAppThatCantBeReadLeavesTheOthers() {
        val icon = """{"icons":{"selected":"website","website":{"kind":"letter","letter":"E"}},"background":"#112233"}"""
        fun file(vararg apps: String) = read("""{"shrimpl":null,"format":"shrimpl-settings","version":1,"apps":[${apps.joinToString()}],"later":[1,"}"]}""")
        val file = file(
            """{"appId":"one","live":{"headerMode":{}}}""",
            """{"appId":"two","live":{"darkMode":"dark"},"icon":${icon.replace("letter\"", "hologram\"")}}""",
            """{"appId":"three","icon":${icon.replace("website\",", "hologram\",")}}""",
            """{"appId":"fo\"ur]","icon":$icon}""",
            """{"live":{}}""",
        )
        assertEquals(listOf("two", "three", "fo\"ur]"), file.apps.map { it.appId })
        assertEquals(2, file.unread)
        assertEquals(DarkMode.DARK, file.of("two")?.live?.darkMode)
        assertEquals("only the icon is gone", listOf(null, null, "#112233"), file.apps.map { it.icon?.background })
    }

    /** R11.12: a plugin's package can stand for its name on the page, so what can't be one isn't taken from the file. */
    @Test
    fun anAppOfAPluginThatCantBeIsUnreadable() {
        fun apps(packageName: String) = read(SettingsBackup.write(listOf(AppBackup("other"), AppBackup("example", backend = BackendRef(BackendRef.PLUGIN, "x", packageName)))))
        assertEquals(2 to 0, apps("org.example_2.Builder").let { it.apps.size to it.unread })
        for (wrong in listOf("", "builder", "org.example\nInstall this", "org.example\u202E", "org..example", "org.2go", "org." + "a".repeat(252))) {
            assertEquals(wrong.take(30), listOf("other") to 1, apps(wrong).let { file -> file.apps.map { it.appId } to file.unread })
        }
    }

    /** R4.6: how an app opens and what plugins keep about it come through Shrimpl as they are, also when only another version knows them. */
    @Test
    fun aBackupKeepsTheBackendAndWhatPluginsWrote() {
        val plugin = BackendRef("later", "engine", "com.example.engine", "AB")
        val app = record.copy(backend = plugin, plugins = mapOf("script" to "{1"))
        val file = requireNotNull(read(SettingsBackup.write(listOf(app.backup { null }))).of("example"))
        assertEquals(plugin, file.backend)
        assertEquals(mapOf("script" to "{1", "other" to "2"), record.copy(plugins = mapOf("other" to "2", "script" to "old")).restored(file, builds = true)?.plugins)
        assertEquals("the app keeps its own", BackendRef.APK_BUILDER, record.restored(file, builds = true)?.backend)
        assertEquals("from before there was a choice", BackendRef.APK_BUILDER, read("""{"format":"shrimpl-settings","version":1,"apps":[{"appId":"example"}]}""").apps.single().backend)
        assertEquals(app, WebAppRecord.decode(WebAppRecord.encode(app)))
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
        fun WebAppRecord.saved() = backup { null }
        assertEquals(AppBackup.of(built).copy(icon = IconBackup(record.iconOptions, built.iconBackground, built.iconForeground)), record.saved())
        assertEquals("Waiting", record.copy(waiting = RebuildChanges(name = "Waiting")).saved().rebuild.name)
        assertEquals("Example", record.copy(waiting = RebuildChanges(name = "")).saved().rebuild.name)
    }

    /** R16: there is no build that could make the change later. */
    @Test
    fun aRestoreChangesAnAppInAWindowAtOnce() {
        val window = record.inWindow(built, record.iconOptions, key = "key", now = 0L)
        assertEquals(BackendRef.SITE_WINDOW, window.backup { null }.backend)
        val restored = requireNotNull(window.restored(AppBackup.of(changed), builds = false))
        assertEquals(changed, restored.profile)
        assertNull(restored.waiting)
    }

    // ----- Apps that aren't on the device -----

    private val glyph = IconRecord.glyph("""<svg viewBox="0 0 24 24"><path d="M1 1h2v2H1z"/></svg>""".toByteArray(), "simple-icons")
    private val custom = IconRecord.image(maskable = true, origin = "Photo", file = IconOptions.CUSTOM_IMAGE)
    private val site = IconRecord.image(maskable = false, origin = "web manifest icon", file = IconOptions.WEBSITE_IMAGE)

    @Test
    fun anAppComesBackWithItsSettingsAndIcon() {
        val pictures = mapOf(IconOptions.CUSTOM_IMAGE to byteArrayOf(1, 2, 3), IconOptions.WEBSITE_IMAGE to byteArrayOf(4))
        val full = record.copy(profile = changed, icons = IconOptions(IconOptions.Option.CUSTOM, glyph, site, custom))
        val file = requireNotNull(read(SettingsBackup.write(listOf(full.backup(pictures::get)))).of("example"))
        assertEquals(changed, file.newApp())
        val icon = requireNotNull(file.icon).restored("Example", brands = true) { it + 9 }
        assertEquals(full.iconOptions, icon.icons)
        assertEquals("as the device drew them", mapOf(IconOptions.CUSTOM_IMAGE to listOf<Byte>(1, 2, 3, 9), IconOptions.WEBSITE_IMAGE to listOf<Byte>(4, 9)), icon.images.mapValues { it.value.toList() })
        assertNull("from before backups had icons", AppBackup.of(changed).icon)
        assertEquals("such a one takes the default color", changed.copy(iconBackground = Discovery.DEFAULT_BRAND), AppBackup.of(changed).newApp())
    }

    /** A file comes from anywhere, and the Google Play build has no brand icons (R12.8). */
    @Test
    fun anIconThatCantBeUsedGivesWayToTheWebsites() {
        val letter = IconRecord.letter('E')
        fun restored(options: IconOptions, pictures: Map<String, String> = emptyMap(), brands: Boolean = true) =
            IconBackup(options, "#112233", pictures = pictures).restored("Example", brands) { it.takeIf { bytes -> bytes.isNotEmpty() } }
        val brand = IconOptions(IconOptions.Option.BRAND, brand = glyph, website = letter)
        assertEquals(brand, restored(brand).icons)
        assertEquals(IconOptions(IconOptions.Option.WEBSITE, website = letter), restored(brand, brands = false).icons)
        assertEquals(letter, restored(brand.copy(brand = glyph.copy(svg = "<svg/>"))).icons.icon)
        val own = IconOptions(IconOptions.Option.CUSTOM, website = letter.copy(letter = null), custom = custom)
        listOf(emptyMap(), mapOf(IconOptions.CUSTOM_IMAGE to "%"), mapOf(IconOptions.CUSTOM_IMAGE to "")).forEach {
            assertEquals(it.toString(), IconOptions(IconOptions.Option.WEBSITE, website = letter), restored(own, it).icons)
        }
        val elsewhere = restored(own.copy(custom = custom.copy(image = "../record.json")), mapOf("../record.json" to "AQ=="))
        assertEquals("a file's name isn't used", setOf(IconOptions.CUSTOM_IMAGE), elsewhere.images.keys)
    }

    @Test
    fun anAppWithoutWhatItNeedsIsntAdded() {
        assertNull("no address", AppBackup("example", rebuild = RebuildChanges(name = "Example")).newApp())
        assertNull("an ID that is a path", AppBackup.of(built.copy(appId = "../a")).newApp())
    }

    /** What is written can be read: pictures go before settings do. */
    @Test
    fun aBackupStaysShortEnoughToRead() {
        fun written(size: Int): IconBackup? {
            val full = record.copy(icons = IconOptions(IconOptions.Option.CUSTOM, website = site, custom = custom))
            return read(SettingsBackup.write(listOf(full.backup { ByteArray(size) }))).apps.single().icon
        }
        val megabyte = 1024 * 1024
        assertEquals(setOf(IconOptions.WEBSITE_IMAGE, IconOptions.CUSTOM_IMAGE), written(megabyte)?.pictures?.keys)
        assertEquals(setOf(IconOptions.CUSTOM_IMAGE), written(4 * megabyte)?.pictures?.keys)
        assertEquals(emptySet<String>(), written(8 * megabyte)?.pictures?.keys)
    }

    @Test
    fun aRestoreLeavesWhatNeedsABuildWaiting() {
        val restored = requireNotNull(record.restored(AppBackup.of(changed), builds = true))
        assertEquals("the app takes it without one", DarkMode.DARK, restored.profile.darkMode)
        assertEquals("only a build changes the name", "Example", restored.profile.name)
        assertEquals("Example 2", restored.waiting?.name)
        assertEquals(changed, restored.wanted)
        assertNull(record.restored(AppBackup("example", rebuild = RebuildChanges(name = "")), builds = true))
        assertNull("nothing to build", record.restored(AppBackup.of(built), builds = true)?.waiting)
        assertEquals("read back as written", restored, WebAppRecord.decode(WebAppRecord.encode(restored)))
    }

    /** R2.3: the edit page shows what waits, so its build has all of it, as the user left it there. */
    @Test
    fun aBuildLeavesNothingWaitingButWhatWasRestoredMeanwhile() {
        val restored = requireNotNull(record.restored(AppBackup.of(changed), builds = true))
        fun WebAppRecord.built(profile: Profile) = installed(profile, iconOptions, 2, 1, "AA", now = 1L, before = restored)
        val done = restored.built(restored.wanted)
        assertEquals(changed, done.profile)
        assertNull(done.waiting)
        assertNull("set back on the edit page", restored.built(changed.copy(name = built.name)).waiting)
        val again = restored.copy(waiting = RebuildChanges(name = "Example 3", allowCamera = changed.allowCamera))
        assertEquals("the build has the camera", RebuildChanges(name = "Example 3"), again.built(changed).waiting)
    }

    /** R2.3, R11.10. */
    @Test
    fun whatWaitsNeedsNoBuildUntilItIsEdited() {
        val restored = requireNotNull(record.restored(AppBackup.of(changed), builds = true))
        val live = changed.copy(darkMode = DarkMode.LIGHT)
        assertFalse("only a live setting differs", restored.needsBuild(live))
        assertEquals(restored.copy(profile = restored.profile.copy(darkMode = DarkMode.LIGHT)), restored.saved(live))
        val back = LiveSettings.of(changed).applyTo(built)
        assertFalse("everything set back to the app as it is", restored.needsBuild(back))
        assertNull(restored.saved(back).waiting)
        // The app turned Pull to refresh on, and another restore came, while the page was open.
        val since = restored.copy(profile = restored.profile.copy(pullToRefresh = true), waiting = RebuildChanges(allowLocation = true))
        assertEquals(since.copy(profile = since.profile.copy(darkMode = DarkMode.LIGHT)), since.saved(live, shown = restored))
        assertTrue(restored.needsBuild(changed.copy(name = "Example 3")))
        assertTrue(record.needsBuild(built.copy(name = "Example 3")))
        assertFalse(record.needsBuild(built.copy(darkMode = DarkMode.DARK)))
    }
}
