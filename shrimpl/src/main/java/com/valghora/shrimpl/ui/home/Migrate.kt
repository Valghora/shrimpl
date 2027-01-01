package com.valghora.shrimpl.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.common.ConfirmDialog

/**
 * The app of [record], which another Shrimpl on this device built (docs/SHRIMPL_SPEC.md R11.14). With [otherKey] it is signed with that
 * one's key, so it has to be uninstalled before it is built here. [changed]: its settings here are newer than its last build, as after a
 * restore, so it is built with them.
 */
data class OtherShrimplsApp(
    val record: WebAppRecord,
    val otherKey: Boolean,
    val changed: Boolean,
    /** The site it opens once it is built here, which the app itself says. */
    val site: String,
    /** This Shrimpl can read its settings, and so build it. */
    val readable: Boolean = true,
    /** It was built from a newer template than this Shrimpl has. */
    val newer: Boolean = false,
    /** The other Shrimpl is still installed, to export its key and back up its settings. */
    val withShrimpl: Boolean = true,
)

/** What the notice in My Apps says of [apps], at least one. */
@Composable
internal fun migrateNotice(apps: List<OtherShrimplsApp>): String {
    val one = apps.singleOrNull()
    val signIn = apps.count { it.otherKey }
    return listOf(
        if (one != null) stringResource(R.string.migrate_notice_one, one.record.profile.name) else stringResource(R.string.migrate_notice_many),
        stringResource(
            when {
                signIn == 0 -> R.string.migrate_keeps_data
                one != null -> R.string.migrate_sign_in_one
                signIn < apps.size -> R.string.migrate_sign_in_some
                else -> R.string.migrate_sign_in_all
            },
        ),
    ).joinToString(" ")
}

/** Asks before [apps], at least one, are migrated (R11.14). [asks]: Android asks about each install. */
@Composable
internal fun MigrateDialog(apps: List<OtherShrimplsApp>, asks: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val one = apps.singleOrNull()
    ConfirmDialog(
        title = if (one != null) stringResource(R.string.migrate_title, one.record.profile.name) else pluralStringResource(R.plurals.migrate_title_many, apps.size, apps.size),
        text = (if (one != null) questionForOne(one) else questionForAll(apps, asks)).joinToString("\n\n"),
        action = stringResource(R.string.action_migrate),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun questionForOne(app: OtherShrimplsApp): List<String> = listOfNotNull(
    if (app.otherKey) stringResource(R.string.migrate_doubt, app.record.profile.name, app.site) else stringResource(R.string.migrate_text),
    if (app.otherKey) stringResource(R.string.migrate_data) else null,
    if (app.otherKey) stringResource(if (app.withShrimpl) R.string.migrate_key else R.string.migrate_key_gone) else null,
    if (app.changed) null else stringResource(if (app.withShrimpl) R.string.migrate_settings else R.string.migrate_settings_gone),
    if (app.newer) stringResource(R.string.migrate_older_one) else null,
)

@Composable
private fun questionForAll(apps: List<OtherShrimplsApp>, asks: Boolean): List<String> {
    val otherKey = apps.filter { it.otherKey }
    val newer = apps.count { it.newer }
    val names = otherKey.map { stringResource(R.string.migrate_doubt_app, it.record.profile.name, it.site) }
    return listOfNotNull(
        stringResource(if (otherKey.isEmpty()) R.string.migrate_text_all else R.string.migrate_text_all_other_key),
        if (otherKey.isEmpty()) null else (listOf(pluralStringResource(R.plurals.migrate_doubt_many, otherKey.size)) + names).joinToString("\n"),
        if (otherKey.isEmpty()) {
            null
        } else {
            val key = stringResource(if (otherKey.any { it.withShrimpl }) R.string.migrate_key else R.string.migrate_key_gone)
            "${pluralStringResource(R.plurals.migrate_data_many, otherKey.size)} $key"
        },
        if (apps.all { it.changed }) null else stringResource(if (apps.any { it.withShrimpl }) R.string.migrate_settings_all else R.string.migrate_settings_all_gone),
        if (newer > 0) pluralStringResource(R.plurals.migrate_older, newer, newer) else null,
        if (asks) stringResource(if (otherKey.isEmpty()) R.string.migrate_asks else R.string.migrate_asks_other_key) else null,
    )
}
