package com.valghora.shrimpl.plugin

import android.content.ComponentName
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which plugins this Shrimpl can use, from their manifests alone (docs/SHRIMPL_SPEC.md R17.2). Reading one from another app is the emulator's to test. */
class PluginManifestTest {
    private fun plugin(api: Int, vararg abilities: Offered) =
        PluginManifest(ComponentName("a", "b"), "A", "1.0", setOf("aa"), api, abilities.toList(), uid = 1)

    @Test
    fun whatIsNeededHasToBeKnown() {
        val sites = Offered(Ability.OPEN_SITES.key, 1, needed = true)
        val newer = sites.copy(version = 2)
        val unknown = Offered("menu-item", 1, needed = true)
        val cases = listOf(
            plugin(1, sites) to (false to true),
            plugin(2, sites) to (true to true),
            plugin(1, newer) to (true to false),
            plugin(1, newer.copy(needed = false)) to (false to false),
            plugin(1, sites, unknown) to (true to true),
            plugin(1, sites, unknown.copy(needed = false)) to (false to true),
        )
        cases.forEach { (plugin, expected) -> assertEquals("${plugin.api} ${plugin.abilities}", expected, plugin.isTooNew to plugin.has(Ability.OPEN_SITES)) }
    }
}
