package com.valghora.shrimpl.core.backend

import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/SHRIMPL_SPEC.md R11.13: builds written down, and what is known of one from what is installed. */
class SavedWorkTest {
    private val profile = Profile(name = "Example", appId = "example", startUrl = "https://example.com/", internalDomains = listOf("example.com"), iconBackground = "#3367D6")
    private val icons = IconOptions.of(null, IconRecord.letter('E'))
    private val record = WebAppRecord.create(profile, icons, templateVersion = 1, signerFingerprint = "AA", now = 100, backend = BackendRef.APK_BUILDER)
    private val update = SavedBuild(BackendRef.APK_BUILDER, profile.copy(allowCamera = true), icons, before = record, buildNumber = 2, templateVersion = 3, signerFingerprint = "AA")
    private val new = SavedBuild(BackendRef.APK_BUILDER, profile, icons, SiteColors(header = "#112233"), buildNumber = 1, templateVersion = 3, signerFingerprint = "AA")

    private fun app(id: String, build: SavedBuild? = null) = SavedApp(id, id, "com.valghora.shrimpl.app.$id", listed = true, build = build)

    @Test
    fun itReadsWhatItWrote() {
        val failed = app("other").copy(progress = SavedApp.Progress.FAILED, why = "no", otherKey = true, removeFirst = true, uninstalled = true)
        val work = SavedWork("id", startedAt = 5, alone = false, fixing = true, apps = listOf(app("example", update), app("new", new), failed), closedAt = 7)
        assertEquals(work, SavedWork.decode(SavedWork.encode(work)))
    }

    /** Shrimpl can be updated between two starts, so what is written is upgraded as records are. */
    @Test
    fun anOlderProfileIsUpgraded() {
        val system = update.copy(profile = profile.copy(headerMode = HeaderMode.SYSTEM))
        val work = SavedWork("id", startedAt = 5, alone = true, fixing = false, apps = listOf(app("example", system)))
        val older = SavedWork.encode(work).replace("\"headerMode\":\"system\",", "").replace(Profile.DEFAULT_HEADER_COLOR, Profile.SYSTEM)
        assertTrue("headerMode\":\"system" !in older)
        assertEquals(system.profile, SavedWork.decode(older).apps.single().build?.profile)
    }

    @Test
    fun whatIsntSavedWorkIsRefused() {
        for (text in listOf("not json", "{}", """{"id":1}""")) assertThrows(text, IllegalArgumentException::class.java) { SavedWork.decode(text) }
        assertEquals(listOf(true, false, false), listOf("""{"id":1}""", """{"id":1""", "[]").map(SavedWork::isWhole))
    }

    @Test
    fun oneAppChangesAtATime() {
        val work = SavedWork("id", 5, alone = false, fixing = false, apps = listOf(app("one"), app("two")))
        val done = app("two").copy(progress = SavedApp.Progress.DONE)
        assertEquals(listOf(app("one"), done), work.with(done).apps)
        assertEquals("one it didn't have", listOf(app("one"), app("two"), app("three")), work.with(app("three")).apps)
        assertEquals(listOf(app("one")), work.without("two").apps)
        assertEquals(work, work.without("three"))
    }

    @Test
    fun itIsInstalledOnlyWithItsVersionAndCertificate() {
        assertTrue(update.isInstalled(2, "AA"))
        assertFalse("the version before", update.isInstalled(1, "AA"))
        assertFalse("another key's", update.isInstalled(2, "BB"))
        assertFalse("before its key was known", update.copy(signerFingerprint = "").isInstalled(2, ""))
    }

    @Test
    fun aRecordOfThisBuildOrALaterOneKnowsItAlready() {
        assertTrue(update.isNews(record))
        assertTrue(new.isNews(null))
        assertFalse(update.isNews(record.copy(buildNumber = 2)))
    }

    @Test
    fun anInstalledBuildIsInTheRecord() {
        val listed = record.copy(profile = profile.copy(darkMode = DarkMode.DARK))
        val updated = update.installed(listed, now = 200)
        assertEquals("what the app changed meanwhile stays", profile.copy(allowCamera = true, darkMode = DarkMode.DARK), updated.profile)
        assertEquals(listOf(2, 3, "AA"), listOf(updated.buildNumber, updated.templateVersion, updated.signerFingerprint))
        val restored = listed.copy(waiting = RebuildChanges(stayConnected = !profile.stayConnected))
        assertEquals("a restore meanwhile waits for the next build", restored.waiting, update.installed(restored, now = 200).waiting)
        assertEquals("removed from the list meanwhile", profile.copy(allowCamera = true), update.installed(null, now = 200).profile)
        val made = new.installed(null, now = 200)
        assertEquals(WebAppRecord.create(profile, icons, 3, "AA", 200, SiteColors(header = "#112233"), backend = BackendRef.APK_BUILDER), made)
        assertEquals(BackendRef.APK_BUILDER, made.backend)
        val window = record.inWindow(profile, icons, key = "key1", now = 150)
        val replaced = update.copy(before = window).installed(window, now = 200)
        assertEquals("the window is gone", listOf(BackendRef.APK_BUILDER, null), listOf(replaced.backend, replaced.windowKey))
    }
}
