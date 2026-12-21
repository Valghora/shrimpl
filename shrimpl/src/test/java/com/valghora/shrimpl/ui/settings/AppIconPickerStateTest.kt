package com.valghora.shrimpl.ui.settings

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.AppIcon
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** docs/SHRIMPL_SPEC.md R2.7, R1.1: the picker keeps the icon chosen, not yet applied, across recreation. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class AppIconPickerStateTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theChosenIconSurvivesRecreation() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            ShrimplTheme(ThemeSetting.DARK) { AppIconPicker(AppIcon.ORIGINAL, onApply = {}, onDismiss = {}) }
        }
        compose.onNodeWithText(string(AppIcon.HONEY.label)).performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(string(AppIcon.HONEY.label)).assertIsSelected()
        compose.onNodeWithText(string(R.string.action_apply)).assertIsEnabled()
    }
}
