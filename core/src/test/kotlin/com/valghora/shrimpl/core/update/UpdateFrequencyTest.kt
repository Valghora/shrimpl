package com.valghora.shrimpl.core.update

import org.junit.Assert.assertEquals
import org.junit.Test

/** docs/SHRIMPL_SPEC.md R14.2: how often Shrimpl checks for its own updates. */
class UpdateFrequencyTest {
    @Test
    fun frequenciesInHoursDisabledByDefault() {
        assertEquals("Disabled first, then each interval", listOf(0L, 1L, 6L, 12L, 24L, 168L), UpdateFrequency.entries.map { it.hours })
        assertEquals(UpdateFrequency.DISABLED, UpdateFrequency.DEFAULT)
    }
}
