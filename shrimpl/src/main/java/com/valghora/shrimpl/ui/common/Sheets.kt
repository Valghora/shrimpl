package com.valghora.shrimpl.ui.common

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * A bottom sheet's color (docs/SHRIMPL_SPEC.md R1.3): surfaceContainer, one tone under the
 * surfaceContainerHigh of the items in it, as the web apps' App options panel is (docs/TEMPLATE_SPEC.md T5.8).
 */
@Composable
fun sheetColor(): Color = MaterialTheme.colorScheme.surfaceContainer

/**
 * A bottom sheet's state (docs/SHRIMPL_SPEC.md R1.3): it opens at full height and has no half-open
 * stop, as App options does (docs/TEMPLATE_SPEC.md T5.8). Without that stop, content that grows or
 * shrinks while the sheet is open can't leave it resting on a stop that no longer exists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberFullSheetState(): SheetState =
    rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
