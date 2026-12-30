package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.input.KeyboardType
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.DialogField
import com.valghora.shrimpl.ui.form.ColorPicker
import com.valghora.shrimpl.ui.form.SizeFields
import com.valghora.shrimpl.ui.settings.PasswordFields
import com.valghora.shrimpl.ui.settings.SettingsViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * docs/SHRIMPL_SPEC.md R3.3: Enter in a dialog's field is Okay. The fields without their dialog, in which Robolectric
 * can't focus them (docs/TESTING.md, "Robolectric"); `DialogDraftTest` has the whole dialog, on the emulator.
 */
@OptIn(ExperimentalTestApi::class)
@Config(qualifiers = "w411dp-h891dp")
@RunWith(RobolectricTestRunner::class)
class DialogFieldsTest {
    @get:Rule
    val compose = createComposeRule()

    private var text by mutableStateOf("Example")
    private var okays = 0

    private val field get() = compose.onNode(hasSetTextAction())

    private fun showField() = compose.setContent {
        MaterialTheme { DialogField("Name", text, { text = it }, KeyboardType.Text, onOkay = { okays++ }) }
    }

    /** Not as the key goes down: held on, it would go to what the closed dialog uncovers. */
    @Test
    fun enterIsOkayAsItIsReleased() {
        showField()
        field.requestFocus()
        field.performKeyInput { keyDown(Key.Enter) }
        assertEquals("the key is still down", 0, okays)
        field.performKeyInput {
            advanceEventTime(2_000)
            keyUp(Key.Enter)
        }
        assertEquals(1, okays)
        assertEquals("Example", text)
    }

    @Test
    fun theOnScreenKeyboardsKeyIsOkay() {
        showField()
        field.requestFocus()
        field.performImeAction()
        assertEquals(1, okays)
    }

    @Test
    fun enterGoesFromThePasswordToItsRepeatAndThenOn() {
        val password = TextFieldState("password")
        val repeat = TextFieldState("password")
        compose.setContent { MaterialTheme { Column { PasswordFields(password, repeat) { okays++ } } } }
        val again = compose.onNode(hasSetTextAction() and hasText(string(R.string.field_password_repeat)))
        val first = compose.onNode(hasSetTextAction() and hasText(string(R.string.field_password)))
        first.requestFocus().performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
        again.assertIsFocused()
        assertEquals("the first field's Enter went on", 0, okays)
        again.performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
        assertEquals(1, okays)
    }

    @Test
    fun enterInTheOnlyPasswordGoesOn() {
        compose.setContent { MaterialTheme { Column { PasswordFields(TextFieldState("password"), repeat = null) { okays++ } } } }
        field.requestFocus().performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
        assertEquals(1, okays)
    }

    /** Each field's Enter, and then the on-screen keyboard's action key in each. */
    @Test
    fun enterGoesFromAWindowSizesWidthToItsHeightAndThenOn() {
        compose.setContent { MaterialTheme { SizeFields("1280", {}, "800", {}) { okays++ } } }
        val width = compose.onNode(hasSetTextAction() and hasText(string(R.string.field_width_dp)))
        val height = compose.onNode(hasSetTextAction() and hasText(string(R.string.field_height_dp)))
        width.requestFocus().performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
        height.assertIsFocused()
        assertEquals("the width's Enter went on", 0, okays)
        height.performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
        assertEquals(1, okays)
        width.requestFocus().performImeAction()
        height.assertIsFocused()
        assertEquals("the width's action key went on", 1, okays)
        height.performImeAction()
        assertEquals(2, okays)
    }

    @Test
    fun enterInAColorIsOkay() {
        compose.setContent { MaterialTheme { ColorPicker("#123456", text, "#5865F2", null, onOkay = { okays++ }) { text = it } } }
        field.requestFocus().performKeyInput { keyDown(Key.Enter); keyUp(Key.Enter) }
        assertEquals(1, okays)
        field.performImeAction()
        assertEquals(2, okays)
        assertEquals("Example", text)
    }

    @Test
    fun aNewPasswordIsLongEnoughAndTypedTwice() {
        assertTrue(SettingsViewModel.usable("password", "password"))
        assertFalse("too short", SettingsViewModel.usable("short", "short"))
        assertFalse("not the same", SettingsViewModel.usable("password", "passwort"))
        assertTrue("one of an older backup", SettingsViewModel.usable("short", null))
        assertFalse("nothing typed", SettingsViewModel.usable("", null))
    }
}
