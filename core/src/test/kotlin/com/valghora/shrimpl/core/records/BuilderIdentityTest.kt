package com.valghora.shrimpl.core.records

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** docs/TEMPLATE_SPEC.md T5.9: the builder's identity survives the trip through the APK, and a bad one is refused. */
class BuilderIdentityTest {
    private val hex = (0 until 32).joinToString(":") { "%02X".format(it) }

    @Test
    fun roundTrips() {
        val identity = BuilderIdentity("com.valghora.shrimpl", hex)
        assertEquals(identity, BuilderIdentity.decode(BuilderIdentity.encode(identity).decodeToString()))
    }

    @Test
    fun digestIsTheHexBytes() {
        assertArrayEquals(ByteArray(32) { it.toByte() }, BuilderIdentity("p", hex).digest())
        assertArrayEquals(ByteArray(32) { it.toByte() }, BuilderIdentity("p", hex.lowercase()).digest())
    }

    @Test
    fun aMalformedDigestIsNull() {
        listOf("", "AA:BB", "$hex:00", hex.replaceFirst("00", "0G"), hex.replace(":", "")).forEach {
            assertNull(it, BuilderIdentity("p", it).digest())
        }
    }

    @Test
    fun aMalformedFileIsNull() {
        assertNull(BuilderIdentity.decode("{"))
        assertNull(BuilderIdentity.decode("{\"packageName\":\"p\"}"))
        assertNull(BuilderIdentity.decode("[]"))
    }
}
