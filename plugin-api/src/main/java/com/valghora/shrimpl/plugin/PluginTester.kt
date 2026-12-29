package com.valghora.shrimpl.plugin

import android.content.Intent
import android.content.pm.PackageManager
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * For the tests of a plugin, in its own process and without Shrimpl (docs/SHRIMPL_SPEC.md R17.1): [manifest] and [client] fail with a text that says what Shrimpl
 * couldn't use. [service] comes from the test's framework, such as Robolectric's `setupService`.
 */
class PluginTester(private val service: PluginService, limit: Duration = 30.seconds) {
    /** Calls the plugin as Shrimpl does, and waits for each answer for the limit at most. */
    val client = PluginClient(service.connection(), limit)

    /** What Shrimpl reads of the plugin before any of it runs. Throws when it couldn't, or when the plugin doesn't have what it names. */
    fun manifest(): PluginManifest {
        val action = Intent(PluginApi.ACTION).setPackage(service.packageName)
        val found = service.packageManager.queryIntentServices(action, PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
            .firstOrNull { it.serviceInfo.name == service.javaClass.name }
        val its = checkNotNull(found) { "The manifest has no service ${service.javaClass.name} with an intent filter for ${PluginApi.ACTION}." }
        return PluginManifest.describe(service.packageManager, its.serviceInfo).also {
            check(it.api <= PluginApi.VERSION) { "Its XML has api=\"${it.api}\", and this version of the library has ${PluginApi.VERSION}." }
            val unknown = it.abilities.filterNot(Offered::isKnown)
            check(unknown.isEmpty()) { "This version of the library doesn't know ${unknown.named { "\"$key\" version $version" }} in its XML. It knows ${Ability.entries.named { "\"$key\" version $version" }}." }
            check(it.has(Ability.MAKE_APPS) == (service.maker != null)) { "\"${Ability.MAKE_APPS.key}\" has to be in the XML when the service has a maker, and only then." }
        }
    }

    /**
     * Checks the APK of the app that the plugin made for [site] for what Shrimpl needs of it ([Site], [PluginApi.WEB_APP]), and that it is signed with the
     * key the plugin names. Throws with a text that says what is missing. Of [Site.files] it sees only that they are there: what is in them, and whether
     * Android installs the app, takes a test of its own.
     */
    suspend fun checkApp(apk: File, site: Site) = MadeApp.read(service, apk).check(site, apk, client.about().maker?.signer)

    private fun <T> List<T>.named(name: T.() -> String) = joinToString(transform = name)

    /** As when Android ends the plugin's process: what it knows of its work from now on is what is written down. */
    fun endProcess() = Jobs.endProcess()
}
