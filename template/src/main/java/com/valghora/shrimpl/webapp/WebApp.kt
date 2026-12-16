package com.valghora.shrimpl.webapp

import android.app.Application
import android.content.Context
import com.google.android.material.color.DynamicColors
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.core.records.LiveSettings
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
        profile = loadProfile(this)
        builder = loadBuilder(this)
        // Without this, menus, dialogs and the App options panel use Material's baseline purple, not the
        // wallpaper colors Shrimpl and the header already use.
        DynamicColors.applyToActivitiesIfAvailable(this)
    }

    companion object {
        const val PROFILE_ASSET = "shrimpl/profile.json"
        const val BUILDER_ASSET = "shrimpl/builder.json"

        /**
         * The Shrimpl that built this app (T5.9), the only one it takes live settings and filter lists
         * from; null when the APK doesn't name one, and then it takes them from none.
         */
        @Volatile
        var builder: BuilderIdentity? = null
            private set

        /**
         * The site this app wraps. Replaced on the main thread (T5.9) and read on WebView's network
         * thread and the ad blocker's, so it is volatile.
         */
        @Volatile
        lateinit var profile: Profile
            private set

        /**
         * Takes the live settings Shrimpl has now (docs/TEMPLATE_SPEC.md T5.9); everything else stays as
         * this build's profile has it.
         */
        fun takeLiveSettings(settings: LiveSettings) {
            profile = settings.applyTo(profile)
        }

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
