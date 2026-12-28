package com.valghora.shrimpl.runtime

import com.valghora.shrimpl.core.records.BuilderIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/TEMPLATE_SPEC.md T5.9: live settings and filter lists come only from the Shrimpl that built the
 * app, and a list version can't be pushed so far ahead that Shrimpl's own lists are never taken again.
 */
class BuilderTrustTest {
    private val builder = BuilderIdentity("com.valghora.shrimpl", "AA")

    @Test
    fun onlyTheBuildersProviderIsUsed() {
        val providers = listOf("com.example.rogue" to "rogue.options", "com.valghora.shrimpl" to "com.valghora.shrimpl.options")
        assertEquals(listOf("com.valghora.shrimpl.options"), trustedAuthorities(providers, builder) { true })
    }

    @Test
    fun theBuildersPackageSignedWithAnotherKeyIsRefused() {
        val providers = listOf("com.valghora.shrimpl" to "com.valghora.shrimpl.options")
        assertEquals(emptyList<String>(), trustedAuthorities(providers, builder) { false })
    }

    @Test
    fun theSignerIsCheckedForTheBuildersPackageOnly() {
        val asked = mutableListOf<String>()
        trustedAuthorities(listOf("com.example.rogue" to "rogue.options"), builder) { asked += it; true }
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun aNewerListIsTaken() {
        assertTrue(takesListVersion(offered = 2_000, own = 1_000, now = 3_000))
        assertFalse(takesListVersion(offered = 1_000, own = 1_000, now = 3_000))
    }

    @Test
    fun aVersionFromTheFutureIsRefused() {
        val day = 24 * 60 * 60 * 1000L
        assertFalse(takesListVersion(offered = Long.MAX_VALUE, own = 0, now = 0))
        assertFalse(takesListVersion(offered = day + 1, own = 0, now = 0))
        assertTrue(takesListVersion(offered = day, own = 0, now = 0))
    }

    @Test
    fun anOwnCopyFromTheFutureDoesNotBlockShrimpl() {
        assertTrue(takesListVersion(offered = 1_000, own = Long.MAX_VALUE, now = 1_000))
    }
}
