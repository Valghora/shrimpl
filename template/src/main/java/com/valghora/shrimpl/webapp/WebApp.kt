package com.valghora.shrimpl.webapp

import android.app.Application
import android.content.Context
import com.google.android.material.color.DynamicColors
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.runtime.SiteSession
import com.valghora.shrimpl.core.profile.ProfileCodec
import com.valghora.shrimpl.core.profile.ProfileException
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Reads this web app's profile once, before any activity starts (docs/SHRIMPL_SPEC.md R7.1), and gives
 * every activity the user's Material You colors (T3.1).
 */
class WebApp : Application() {
    override fun onCreate() {
        super.onCreate()
        builder = loadBuilder(this)
        val profile = loadProfile(this)
        val host = InstalledApp(this, profile.appId, builder)
        session = sessionOf(this, profile, builder, host)
        host.startsAt(session.startHost)
        // Without this, menus, dialogs and the App options panel use Material's baseline purple, not the
        // wallpaper colors Shrimpl and the header already use.
        DynamicColors.applyToActivitiesIfAvailable(this)
    }

    companion object {
        const val PROFILE_ASSET = "shrimpl/profile.json"
        const val BUILDER_ASSET = "shrimpl/builder.json"

        /** The one site this app is, for all of its windows (T1.4). */
        lateinit var session: SiteSession
            private set

        /**
         * The Shrimpl that built this app (T5.9), the only one it takes live settings and filter lists from; null when the
         * APK doesn't name one, and then it takes them from none.
         */
        internal var builder: BuilderIdentity? = null
            private set

        /** The site and its settings as they are now. */
        val profile: Profile get() = session.profile

        /** The app as the site of [profile]. */
        internal fun sessionOf(app: Context, profile: Profile, builder: BuilderIdentity?, host: InstalledApp = InstalledApp(app, profile.appId, builder)) =
            SiteSession(app, profile, host)

        private fun loadBuilder(context: Context): BuilderIdentity? = try {
            context.assets.open(BUILDER_ASSET).bufferedReader().use { BuilderIdentity.decode(it.readText()) }
        } catch (_: IOException) {
            null
        }

        /** Fails loudly: an app without a valid profile cannot do anything useful. */
        private fun loadProfile(context: Context): Profile = try {
            context.assets.open(PROFILE_ASSET).bufferedReader().use { ProfileCodec.decode(it.readText()) }
        } catch (e: FileNotFoundException) {
            throw IllegalStateException("This APK has no $PROFILE_ASSET", e)
        } catch (e: ProfileException) {
            throw IllegalStateException("$PROFILE_ASSET in this APK is invalid: ${e.message}", e)
        }
    }
}
