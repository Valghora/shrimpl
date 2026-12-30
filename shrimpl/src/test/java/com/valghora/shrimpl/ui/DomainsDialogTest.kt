package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.SettingDialog
import com.valghora.shrimpl.ui.form.DomainsEditor
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * R3.3: the domains dialog's body, whose field Robolectric can't focus in the dialog itself
 * (docs/TESTING.md, "Robolectric"), and the width of the dialogs that edit a setting.
 */
@Config(qualifiers = "w411dp-h891dp")
@RunWith(RobolectricTestRunner::class)
class DomainsDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private var domains by mutableStateOf(listOf("one.example", "two.example", "three.example"))
    private var typed by mutableStateOf("")
    private lateinit var input: InputModeManager

    private val field get() = compose.onNode(hasSetTextAction())
    private val add get() = compose.onNodeWithContentDescription(string(R.string.action_add))
    private fun remove(domain: String) = compose.onNodeWithContentDescription(string(R.string.action_remove_domain, domain))

    private fun showEditor() = compose.setContent {
        input = LocalInputModeManager.current
        MaterialTheme { DomainsEditor(domains, typed, onDomains = { domains = it }, onType = { typed = it }) }
    }

    @Test
    fun aTypedAddressIsAddedAsItsDomainOnce() {
        showEditor()
        add.assertIsNotEnabled()
        field.performTextReplacement("https://Four.example/page")
        add.assertIsEnabled().performClick()
        assertEquals(listOf("one.example", "two.example", "three.example", "four.example"), domains)
        assertEquals("the field keeps what was added", "", typed)
        add.assertIsNotEnabled()
        field.assertIsFocused()
        field.performTextReplacement("one.example")
        field.performImeAction()
        assertEquals("a domain is there twice", 4, domains.size)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun removingADomainLeavesKeyboardFocusOnItsNeighbor() {
        showEditor()
        // Buttons take focus only with a keyboard in use.
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        remove("two.example").requestFocus().performClick()
        remove("three.example").assertIsFocused().performClick()
        remove("one.example").assertIsFocused().performClick()
        field.assertIsFocused()
        assertEquals(emptyList<String>(), domains)
    }

    private fun contentWidth(): Float {
        compose.setContent { MaterialTheme { SettingDialog("Title", {}, {}) { Box(Modifier.fillMaxWidth().height(20.dp).testTag("content")) } } }
        return compose.onNodeWithTag("content").getUnclippedBoundsInRoot().let { it.right - it.left }.value
    }

    /** Less Material's 24 dp on each side of a dialog's contents. */
    @Test
    fun onAPhoneTheDialogIsAMarginFromTheWindowsSides() = assertEquals(411f - 2 * 24 - 2 * 24, contentWidth(), 1f)

    @Config(qualifiers = "w1280dp-h800dp")
    @Test
    fun inALargeWindowTheDialogIsMaterialsWidest() = assertEquals(560f - 2 * 24, contentWidth(), 1f)
}
