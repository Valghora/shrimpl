package com.valghora.shrimpl.data

import com.valghora.shrimpl.BothStores
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.experimental.categories.Category

/** docs/SHRIMPL_SPEC.md R6.2: a saved install method reads back, an earlier privileged choice as Shevery. */
@Category(BothStores::class)
class InstallMethodTest {
    @Test
    fun savedMethodsReadBack() {
        InstallMethod.entries.forEach { assertEquals(it, installMethodOf(it.name)) }
    }

    @Test
    fun theEarlierPrivilegedInstallerReadsAsShevery() {
        assertEquals(InstallMethod.SHEVERY, installMethodOf("SHIZUKU"))
    }

    @Test
    fun anUnknownNameIsNone() {
        assertNull(installMethodOf("FLOPPY"))
    }
}
