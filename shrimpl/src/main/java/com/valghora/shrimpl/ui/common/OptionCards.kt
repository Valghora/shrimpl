package com.valghora.shrimpl.ui.common

import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.CardIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.ui.theme.AppShapes

/** The cards of a few options of which the user picks one (docs/DESIGN.md, "Where the user picks one of a few"), as one group. */
@Composable
fun OptionCards(modifier: Modifier = Modifier, cards: @Composable () -> Unit) =
    Column(modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(OPTION_GAP)) { cards() }

/**
 * One of the [OptionCards]: an icon, [name] and what it does. The selected one has the color of a selected item, a bold
 * name and a check. One that isn't [enabled] says in [detail] why it can't be selected.
 */
@Composable
fun OptionCard(name: String, detail: String, icon: CardIcon, selected: Boolean, onSelect: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val content = if (selected) colors.onPrimaryContainer else colors.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .clip(AppShapes.Item)
            .background(if (selected) colors.primaryContainer else colors.surfaceContainer)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 72.dp)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .alpha(if (enabled) 1f else DISABLED_ALPHA),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(if (icon == CardIcon.DEVICE) R.drawable.ic_section_install else R.drawable.ic_section_window), contentDescription = null, tint = if (selected) content else colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = if (selected) FontWeight.Bold else null, color = content)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = if (selected) content else colors.onSurfaceVariant)
        }
        // The check's place stays, so the text doesn't wrap anew when another card is selected.
        if (selected) Icon(Symbols.Check, contentDescription = null, tint = content) else Spacer(Modifier.size(24.dp))
    }
}
