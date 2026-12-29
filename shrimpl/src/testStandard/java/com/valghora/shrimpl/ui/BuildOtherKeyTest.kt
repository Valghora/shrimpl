package com.valghora.shrimpl.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.R
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.build.BuildState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * An update Android refuses because the installed copy is signed with another key (R3.4): the sheet
 * explains it in plain words and offers Fix (R11.7) instead of Try again, which would fail the same way.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class BuildOtherKeyTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = FakeBuildActions()

    private fun sheet(state: BuildState.Failed) = compose.setContent {
        MaterialTheme {
            BuildSheet(state, actions)
        }
    }

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theInstallersCodeMarksAnotherKey() {
        val pm = "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package com.example signatures do not match newer version; ignoring!]"
        assertTrue(InstallResult.Failure(pm).otherKey)
        assertFalse(InstallResult.Failure("INSTALL_FAILED_INSUFFICIENT_STORAGE").otherKey)
    }

    @Test
    fun anotherKeyWithARecordOffersFix() {
        sheet(BuildState.Failed(MESSAGE, offerSystemInstaller = false, otherKey = true, canFix = true))
        assertTrue(shown(string(R.string.build_title_other_key)))
        assertTrue(shown(string(R.string.build_other_key_detail)))
        assertFalse("Android's own message stays off the sheet", shown(MESSAGE))
        assertFalse(shown(string(R.string.action_try_again)))
        compose.onNodeWithText(string(R.string.action_fix)).performClick()
        assertEquals(listOf(FakeBuildActions.FIX), actions.pressed)
    }

    /** An app of a plugin is signed with the plugin's key, which its page has and Shrimpl's settings don't. */
    @Test
    fun thePluginsKeyIsNamedAsIts() {
        TestApps.app.container.backends.plug(emptyList(), mapOf("org.example" to Away("org.example", "Builder", Away.Why.GONE)))
        sheet(BuildState.Failed(MESSAGE, otherKey = true, canFix = true, plugin = BackendRef("plugin", "org.example", "org.example", "aa")))
        assertTrue(shown(string(R.string.build_other_key_plugin, "Builder")))
    }

    @Test
    fun anotherKeyWithoutARecordOffersNoFix() {
        sheet(BuildState.Failed(MESSAGE, offerSystemInstaller = false, otherKey = true, canFix = false))
        assertTrue(shown(string(R.string.build_other_key_detail_no_fix)))
        assertFalse(shown(string(R.string.action_fix)))
        assertFalse(shown(string(R.string.action_try_again)))
    }

    @Test
    fun otherFailuresKeepTheirMessageAndTryAgain() {
        sheet(BuildState.Failed("INSTALL_FAILED_INSUFFICIENT_STORAGE", offerSystemInstaller = false))
        assertTrue(shown(string(R.string.build_title_failed)))
        assertTrue(shown("INSTALL_FAILED_INSUFFICIENT_STORAGE"))
        assertFalse(shown(string(R.string.action_fix)))
        compose.onNodeWithText(string(R.string.action_try_again)).performClick()
        assertEquals(listOf(FakeBuildActions.RETRY), actions.pressed)
    }

    private companion object {
        const val MESSAGE = "INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package com.example signatures do not match newer version; ignoring!"
    }
}
