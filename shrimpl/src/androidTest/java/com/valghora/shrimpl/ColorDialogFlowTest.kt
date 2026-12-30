package com.valghora.shrimpl

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.AppScreen
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * R3.3: the color dialog on an app's settings page. Its hex field takes a typed color, its reset button
 * returns to the color found on the site, and Okay puts the color in the form. Robolectric can't test
 * the dialog: it never goes idle once a dialog's text field can take focus (docs/TESTING.md, "Robolectric").
 */
@RunWith(AndroidJUnit4::class)
class ColorDialogFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ShrimplActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container get() = (context.applicationContext as ShrimplApp).container
    private val name = "Colorful"
    private val appId = "colordialog"
    private val siteHeader = "#FAFAFA"

    @Before
    fun seedApp() {
        runBlocking {
            val profile = Profile(
                name = name, appId = appId, startUrl = "https://colorful.example/", internalDomains = listOf("colorful.example"),
                iconBackground = "#3367D6", headerMode = HeaderMode.CUSTOM, headerColor = "#123456",
            )
            val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter(name.first()))
            val record = WebAppRecord.create(profile, icons, templateVersion = 1, signerFingerprint = "AA:BB", now = 0L, siteColors = SiteColors(header = siteHeader))
            container.store.save(record, emptyMap())
        }
    }

    @After
    fun removeApp() {
        runBlocking { container.store.delete(appId) }
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun fieldShows(text: String) =
        compose.onAllNodes(hasSetTextAction() and hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun typingThenResettingThenOkay() {
        compose.waitUntil(20_000) { shown(name) }
        compose.onNodeWithContentDescription(context.getString(R.string.action_app_options, name)).performClick()
        compose.onNodeWithText(context.getString(R.string.action_edit)).performClick()
        compose.waitUntil(10_000) { shown(context.getString(R.string.section_page)) }
        compose.onNodeWithText(context.getString(R.string.section_page)).performClick()
        compose.waitUntil(10_000) { shown(context.getString(R.string.field_custom_header)) }
        compose.onNodeWithText(context.getString(R.string.field_custom_header)).performScrollTo().performClick()
        compose.waitUntil(10_000) { fieldShows("#123456") }

        compose.onNode(hasSetTextAction() and hasText("#123456"), useUnmergedTree = true).performTextReplacement("#CC5500")
        compose.waitUntil(10_000) { fieldShows("#CC5500") }
        compose.onNodeWithContentDescription(context.getString(R.string.action_reset_color)).performClick()
        compose.waitUntil(10_000) { fieldShows(siteHeader) }

        compose.onNodeWithText(context.getString(R.string.action_ok)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(10_000) { shown(siteHeader) }
    }

    /** R11.11: the app's request opens the dialog over the category it is in, once: not again when the window is recreated. */
    @Test
    fun anAppsRequestOpensTheDialogOnce() {
        compose.waitUntil(20_000) { shown(name) }
        container.appScreens.pendingIntent(context, AppScreen.Edit(appId, headerColor = true)).send()
        compose.waitUntil(10_000) { fieldShows("#123456") }
        compose.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }

        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) { shown(context.getString(R.string.field_custom_header)) }
        compose.waitForIdle()
        assertTrue("the dialog opened again", compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty())
    }
}
