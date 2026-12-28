package com.valghora.shrimpl.webapp

import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.UaStore
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.ZoomStore
import com.valghora.shrimpl.core.profile.FieldError
import com.valghora.shrimpl.core.profile.ProfileCodec
import com.valghora.shrimpl.core.profile.ProfileValidator
import com.valghora.shrimpl.core.profile.sessionConfig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The profile this build ships in assets/shrimpl/profile.json (R7.1), and that its start URL loads
 * in the app (T6.6).
 */
class ProfileAssetTest {
    private val file = File(requireNotNull(System.getProperty("profileJson")) { "profileJson not set by Gradle" })
    private val profile = ProfileCodec.decodeStrict(file.readText())

    @Test
    fun profileIsValid() {
        assertEquals(emptyList<FieldError>(), ProfileValidator.validate(profile))
    }

    @Test
    fun startUrlLoadsInsideTheApp() {
        val controller = DesktopSessionController(
            zoomStore = object : ZoomStore {
                override fun load(): Int? = null
                override fun save(value: Int) = Unit
            },
            uaStore = object : UaStore {
                override var userChoice: UaMode? = null
                override var learnedDesktop: Boolean = false
            },
            config = profile.sessionConfig(),
        )
        assertEquals(UrlClass.INTERNAL, controller.classify(profile.startUrl))
    }
}
