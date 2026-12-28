package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileForm
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Undo after an edit page's changes were discarded (docs/SHRIMPL_SPEC.md R2.3). */
class DiscardedChangesTest {
    private val profile = Profile(name = "Squoosh", appId = "squoosh", startUrl = "https://squoosh.app/", internalDomains = listOf("squoosh.app"), iconBackground = "#3367D6")
    private val saved = WebAppDraft(ProfileForm.from(profile), IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('S')), backend = BackendRef.APK_BUILDER)

    private fun WebAppDraft.with(change: ProfileForm.() -> ProfileForm) = copy(form = form.change())

    private val edited = saved.with { copy(name = "Squish", allowCamera = true, iconBackground = "#111111") }.withCustomIcon(byteArrayOf(1), maskable = false, origin = "a file")
    private val discarded = DiscardedChanges(edited, saved)

    @Test
    fun withNothingNewerEveryChangeComesBack() {
        assertEquals("squoosh", discarded.appId)
        assertEquals(edited, discarded.over(saved))
    }

    @Test
    fun aNewerEditStays() {
        val now = saved.with { copy(name = "Squash", allowLocation = true, iconForeground = "#222222") }
        assertEquals(edited.with { copy(name = "Squash", allowLocation = true, iconForeground = "#222222") }, discarded.over(now))
        assertEquals("#333333", discarded.over(saved.with { copy(iconBackground = "#333333") }).form.iconBackground)
    }

    @Test
    fun aNewerIconStaysWithItsImage() {
        val now = saved.withCustomIcon(byteArrayOf(2), maskable = true, origin = "another file")
        val back = discarded.over(now)
        assertEquals(now.icons, back.icons)
        assertArrayEquals(byteArrayOf(2), back.newImages[IconOptions.CUSTOM_IMAGE])
        assertEquals("Squish", back.form.name)
    }

    @Test
    fun howItOpensComesBackToo() {
        val other = DiscardedChanges(saved.copy(backend = BackendRef.SITE_WINDOW), saved)
        assertEquals(BackendRef.SITE_WINDOW, other.over(saved).backend)
    }

    /** Settings the app itself changed since are the saved ones now, those the form doesn't show included. */
    @Test
    fun whatWasSavedSinceStays() {
        val since = WebAppDraft(ProfileForm.from(profile.copy(darkMode = DarkMode.DARK)), saved.icons, backend = BackendRef.APK_BUILDER)
        assertEquals(edited.copy(form = edited.form.copy(darkMode = DarkMode.DARK, base = since.form.base)), discarded.over(since))
    }
}
