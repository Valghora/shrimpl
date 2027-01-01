package com.valghora.shrimpl.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.form.ProfileFormFields
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * R10.1: a Website icon that fell back to a letter has Glyph color and Background color, as Brand does;
 * the letter is drawn in them.
 */
@Config(qualifiers = "w420dp-h900dp")
@RunWith(RobolectricTestRunner::class)
class IconSettingsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aWebsiteLetterHasGlyphAndBackgroundColor() {
        val draft = WebAppDraft.create(
            ProfileForm.from(Profile(name = "Example", appId = "example", startUrl = "https://example.com/", internalDomains = listOf("example.com"), iconBackground = "#3367D6")),
            brand = null,
            website = null,
            backend = BackendRef.APK_BUILDER,
        )
        assertEquals(IconOptions.Option.WEBSITE, draft.icons.selected)
        assertEquals(IconRecord.Kind.LETTER, draft.icons.website.kind)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.height(4000.dp)) {
                    ProfileFormFields(draft, onChange = {}, hints = emptyMap(), notes = emptyList(), messages = MessageState())
                }
            }
        }
        compose.onNodeWithText(string(R.string.field_icon_foreground)).performScrollTo().assertExists()
        compose.onNodeWithText(string(R.string.field_icon_background)).performScrollTo().assertExists()
    }
}
