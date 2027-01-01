package com.valghora.shrimpl.data

import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.core.records.ShrimplBackup
import com.valghora.shrimpl.core.update.UpdateFrequency

/**
 * Shrimpl's own settings for a backup (docs/SHRIMPL_SPEC.md R11.12): those of R2.5 and the home layout (R2.6). The
 * signing key has an export of its own, behind a password (R5.2). A choice this build doesn't offer is left out
 * (R12.8).
 */
fun AppContainer.shrimplBackup() = ShrimplBackup(
    theme = settings.theme.value.name,
    badgeTheme = settings.badgeTheme.value.name,
    appIcon = launcherIcons.current.value.name,
    installMethod = settings.installMethod.value.name.takeIf { installMethods.methods.size > 1 },
    clickAction = settings.clickAction.value.name,
    resolveOnTap = settings.resolveOnTap.value,
    hapticFeedback = settings.hapticFeedback.value,
    homeLayout = settings.homeLayout.value.name,
    updateFrequency = settings.updateFrequency.value.name.takeIf { updates != null },
    preReleases = settings.preReleases.value.takeIf { updates != null },
)

/**
 * Takes the settings in [backup], as if each was chosen in Settings. A setting this version or build
 * lacks stays as it is. True when the backup turned on the update checks, which tell of an update in a notification
 * (R14.5): not while the user is asked first whether they allow updates (R14.9).
 */
fun AppContainer.restoreShrimpl(backup: ShrimplBackup): Boolean {
    named<ThemeSetting>(backup.theme)?.let(settings::setTheme)
    named<BadgeTheme>(backup.badgeTheme)?.let(settings::setBadgeTheme)
    named<AppIcon>(backup.appIcon)?.let(launcherIcons::set)
    named<InstallMethod>(backup.installMethod)?.takeIf { it in installMethods.methods }?.let(settings::setInstallMethod)
    named<ClickAction>(backup.clickAction)?.let(settings::setClickAction)
    backup.resolveOnTap?.let(settings::setResolveOnTap)
    backup.hapticFeedback?.let(settings::setHapticFeedback)
    named<HomeLayout>(backup.homeLayout)?.let(settings::setHomeLayout)
    if (updates == null) return false
    val frequency = named<UpdateFrequency>(backup.updateFrequency)
    if (frequency != null) {
        updates.checkEvery(frequency)
    }
    // After the frequency, which says whether this looks for updates at once.
    backup.preReleases?.let(::setPreReleases)
    return frequency != null && frequency != UpdateFrequency.DISABLED && updates.status.value.allowed
}

private inline fun <reified T : Enum<T>> named(name: String?): T? = enumValues<T>().firstOrNull { it.name == name }
