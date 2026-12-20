package com.valghora.shrimpl.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * A bottom sheet's color (docs/SHRIMPL_SPEC.md R1.3): surfaceContainer, one tone under the
 * surfaceContainerHigh of the items in it, as the web apps' App options panel is (docs/TEMPLATE_SPEC.md T5.8).
 */
@Composable
fun sheetColor(): Color = MaterialTheme.colorScheme.surfaceContainer
