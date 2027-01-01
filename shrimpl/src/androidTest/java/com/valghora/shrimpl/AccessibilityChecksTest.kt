package com.valghora.shrimpl

import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.HomeLayout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Google's Accessibility Test Framework on Shrimpl's real screens (docs/SKILLS.md, accessibility
 * skill, R1.1): touch target sizes, text contrast, missing labels and duplicate bounds, measured on a real
 * display with real fonts and colors. Robolectric can't run these checks (docs/TESTING.md, "Robolectric"), so until
 * the emulator they were left to TalkBack on the owner's devices.
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityChecksTest {
    @get:Rule
    val compose = createAndroidComposeRule<ShrimplActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container get() = (context.applicationContext as ShrimplApp).container
    private val seeded = listOf("Aurora", "Basalt", "Cinder")

    @Before
    fun seedApps() {
        runBlocking {
            seeded.forEach { name ->
                val profile = Profile(name = name, appId = "a11y${name.lowercase()}", startUrl = "https://${name.lowercase()}.example/", internalDomains = listOf("${name.lowercase()}.example"), iconBackground = "#3367D6")
                val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter(name.first()))
                container.store.save(WebAppRecord.create(profile, icons, templateVersion = 1, signerFingerprint = "AA:BB", now = 0L, backend = BackendRef.APK_BUILDER), emptyMap())
            }
        }
        compose.enableAccessibilityChecks()
    }

    @After
    fun removeApps() {
        runBlocking { seeded.forEach { container.store.delete("a11y${it.lowercase()}") } }
        container.settings.setHomeLayout(HomeLayout.LIST)
    }

    private fun waitForApps() {
        compose.waitUntil(20_000) { compose.onAllNodesWithText(seeded.first()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun homeAsAList() {
        container.settings.setHomeLayout(HomeLayout.LIST)
        waitForApps()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun homeAsTiles() {
        container.settings.setHomeLayout(HomeLayout.TILES)
        waitForApps()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun settings() {
        waitForApps()
        compose.onNodeWithContentDescription(context.getString(R.string.settings_title)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(context.getString(R.string.settings_install)).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    /** R17.9: the Plugins page, and the APK Builder's with the key. */
    @Test
    fun pluginPages() {
        waitForApps()
        compose.onNodeWithContentDescription(context.getString(R.string.settings_title)).performClick()
        await(context.getString(R.string.settings_appearance))
        compose.onNodeWithContentDescription(context.getString(R.string.plugins_title)).performClick()
        checkWindowWith(context.getString(R.string.plugin_included))
        compose.onNodeWithText(context.getString(R.string.plugin_included)).performClick()
        checkWindowWith(context.getString(R.string.plugin_included_about))
    }

    @Test
    fun newAppPage() {
        waitForApps()
        compose.onNodeWithText(context.getString(R.string.action_new_web_app)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(context.getString(R.string.create_title)).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    private fun await(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** Checks the window that shows [text], which may be a dialog's or a sheet's. */
    private fun checkWindowWith(text: String) {
        await(text)
        compose.waitForIdle()
        compose.onNode(isRoot() and hasAnyDescendant(hasText(text))).tryPerformAccessibilityChecks()
    }

    private fun openEditPage() {
        waitForApps()
        compose.onNodeWithContentDescription(context.getString(R.string.action_app_options, seeded.first())).performClick()
        compose.onNodeWithText(context.getString(R.string.action_edit)).performClick()
        checkWindowWith(context.getString(R.string.section_general))
    }

    /** R2.3: the categories, each category's settings, and what the search finds. */
    @Test
    fun editPagesCategoriesAndSearch() {
        openEditPage()
        for ((category, setting) in listOf(R.string.section_page to R.string.field_dark_mode, R.string.section_blocking to R.string.field_ad_blocking, R.string.section_permissions to R.string.field_camera)) {
            compose.onNode(hasText(context.getString(category)) and hasClickAction()).performScrollTo().performClick()
            checkWindowWith(context.getString(setting))
            if (compose.onAllNodesWithContentDescription(context.getString(R.string.action_back)).fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithContentDescription(context.getString(R.string.action_back)).performClick()
                await(context.getString(R.string.section_general))
            }
        }
        compose.onNode(hasSetTextAction()).performTextReplacement(context.getString(R.string.field_camera))
        checkWindowWith(context.getString(R.string.field_camera))
        compose.onNode(hasSetTextAction()).performTextReplacement("zzz")
        checkWindowWith(context.getString(R.string.settings_search_empty))
    }

    /** R3.3. */
    @Test
    fun domainsDialog() {
        openEditPage()
        compose.onNode(hasText(context.getString(R.string.section_general)) and hasClickAction()).performClick()
        await(context.getString(R.string.field_domains))
        compose.onNode(hasText(context.getString(R.string.field_domains)) and hasClickAction()).performScrollTo().performClick()
        checkWindowWith(context.getString(R.string.field_domains_detail))
    }

    /** R11.12: the questions before a file is picked; BackupStepsTest has the rest, which need an installed app. */
    @Test
    fun backupQuestions() {
        openEditPage()
        compose.onNodeWithContentDescription(context.getString(R.string.backup_or_restore)).performClick()
        checkWindowWith(context.getString(R.string.backup_or_restore))
        compose.onNodeWithText(context.getString(R.string.backup_title)).performClick()
        // The seeded apps aren't installed, so the page offers no "This app".
        checkWindowWith(context.getString(R.string.backup_apps))
    }
}
