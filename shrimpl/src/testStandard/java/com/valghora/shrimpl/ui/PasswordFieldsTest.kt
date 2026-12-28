package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.requestFocus
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.settings.PasswordFields
import com.valghora.shrimpl.ui.settings.SigningKeyViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The password fields of the signing key's backup (docs/SHRIMPL_SPEC.md R5.2): Enter goes from one to the next and on
 * (R3.3), and which passwords do. Without their dialog, as in `DialogFieldsTest`.
 */
@OptIn(ExperimentalTestApi::class)
@Config(qualifiers = "w411dp-h891dp")
@RunWith(RobolectricTestRunner::class)
class PasswordFieldsTest {
    @get:Rule
    val compose = createComposeRule()

    private var okays = 0

    private val field get() = compose.onNode(hasSetTextAction())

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

    @Test
    fun aNewPasswordIsLongEnoughAndTypedTwice() {
        assertTrue(SigningKeyViewModel.usable("password", "password"))
        assertFalse("too short", SigningKeyViewModel.usable("short", "short"))
        assertFalse("not the same", SigningKeyViewModel.usable("password", "passwort"))
        assertTrue("one of an older backup", SigningKeyViewModel.usable("short", null))
        assertFalse("nothing typed", SigningKeyViewModel.usable("", null))
    }
}
