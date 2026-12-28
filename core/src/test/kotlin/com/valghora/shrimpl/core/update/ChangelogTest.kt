package com.valghora.shrimpl.core.update

import org.junit.Assert.assertEquals
import org.junit.Test

/** The change log as the Changelog reads it (R14.7), and as the release notes take it (R12.6). */
class ChangelogTest {
    private val text = """
        # Changelog

        ## Unreleased

        ### New

        - **App options.** Open it with Ctrl+, to switch
          settings without leaving the app.
        - Ad blocking.

        ### Fixed

        - A fix.

        ## 1.1.2

        ### New

        - Live settings.

        ## 1.0.9

        - Initial release
    """.trimIndent()

    private val releases = Changelog.parse(text)

    @Test
    fun releasesSectionsAndWrappedItemsAreRead() {
        assertEquals(listOf(null, "1.1.2", "1.0.9"), releases.map { it.version })
        val unreleased = releases[0]
        assertEquals(listOf("New", "Fixed"), unreleased.sections.map { it.heading })
        assertEquals("**App options.** Open it with Ctrl+, to switch settings without leaving the app.", unreleased.sections[0].items[0])
        assertEquals(listOf(Changelog.Section("", listOf("Initial release"))), releases[2].sections)
    }

    @Test
    fun anUpdateShowsEveryReleaseSinceTheLastSeenOne() {
        assertEquals(listOf(null, "1.1.2"), Changelog.since(releases, lastSeenCode = 109, currentCode = 116).map { it.version })
        assertEquals(listOf<String?>(null), Changelog.since(releases, lastSeenCode = 112, currentCode = 116).map { it.version })
        assertEquals("nothing new once seen", emptyList<Changelog.Release>(), Changelog.since(releases, lastSeenCode = 116, currentCode = 116))
        assertEquals("first time with this feature: the newest only", listOf<String?>(null), Changelog.since(releases, null, 116).map { it.version })
        assertEquals("a release above the build isn't shown", listOf("1.1.2"), Changelog.since(releases.drop(1), 109, 112).map { it.version })
    }

    @Test
    fun boldLeadsBecomeRuns() {
        assertEquals(
            listOf(Changelog.Run("App options.", true), Changelog.Run(" Open it.", false)),
            Changelog.runs("**App options.** Open it."),
        )
        assertEquals(listOf(Changelog.Run("Plain", false)), Changelog.runs("Plain"))
    }

    /** docs/SHRIMPL_SPEC.md R14.7: an item ending with the app update sentence shows a mark in its place. */
    @Test
    fun theAppUpdateSentenceMarksAnItem() {
        val item = "Pull to refresh reloads a page. Update your apps to get this."
        assertEquals(true, Changelog.requiresAppUpdate(item))
        assertEquals("Pull to refresh reloads a page.", Changelog.withoutAppUpdate(item))
        assertEquals(false, Changelog.requiresAppUpdate("Pages slide in and out."))
        assertEquals("Pages slide in and out.", Changelog.withoutAppUpdate("Pages slide in and out."))
    }

    /** CHANGELOG.md with the items of every store, without the marks that bundling it takes out (R14.7). */
    private fun repositorys() = java.io.File("../CHANGELOG.md").readText().replace(Regex(" <!-- (standard|play) -->"), "")

    /**
     * The sentence counts only as an item's last words, so a variant of it (a qualifier after it, other
     * wording) would show unmarked: every item that asks users to update their apps ends with it.
     */
    @Test
    fun everyAppUpdateItemEndsWithTheSentence() {
        val parsed = Changelog.parse(repositorys())
        val variants = parsed.flatMap { release -> release.sections.flatMap { it.items } }
            .filter { it.contains("update your apps", ignoreCase = true) && !Changelog.requiresAppUpdate(it) }
        assertEquals(emptyList<String>(), variants)
    }

    @Test
    fun theRepositorysChangelogParses() {
        val parsed = Changelog.parse(repositorys())
        assertEquals("the newest release has items", true, parsed.first().sections.any { it.items.isNotEmpty() })
        assertEquals("1.0.9", parsed.last().version)
    }

    /** An update shows every release since the last one seen, so a note repeated across releases is read twice. */
    @Test
    fun noReleaseRepeatsAnotherOnesNotes() {
        val parsed = Changelog.parse(repositorys())
        val repeated = parsed.flatMap { release -> release.sections.flatMap { it.items }.distinct().map { it to release.version } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
        assertEquals(emptyMap<String, List<String?>>(), repeated)
    }
}
