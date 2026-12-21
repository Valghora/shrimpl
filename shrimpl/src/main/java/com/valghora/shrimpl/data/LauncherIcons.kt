package com.valghora.shrimpl.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.valghora.shrimpl.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shrimpl's launcher icons (docs/SHRIMPL_SPEC.md R2.7), in the order the picker shows them. Each is an
 * activity alias of ShrimplActivity named [alias]; [background] is its adaptive icon's background
 * layer, or null for Clear, which has none. Every icon shares the white glyph and the monochrome layer.
 *
 * Invariant: the entries match the manifest's aliases, ORIGINAL's the only one enabled there.
 */
enum class AppIcon(val alias: String, @StringRes val label: Int, @DrawableRes val background: Int?) {
    ORIGINAL("MainActivity", R.string.app_icon_original, R.drawable.ic_launcher_background),
    CRIMSON("IconCrimson", R.string.app_icon_crimson, R.drawable.ic_launcher_background_crimson),
    POPPY("IconPoppy", R.string.app_icon_poppy, R.drawable.ic_launcher_background_poppy),
    VOLCANO("IconVolcano", R.string.app_icon_volcano, R.drawable.ic_launcher_background_volcano),
    CORAL("IconCoral", R.string.app_icon_coral, R.drawable.ic_launcher_background_coral),
    FLAMINGO("IconFlamingo", R.string.app_icon_flamingo, R.drawable.ic_launcher_background_flamingo),
    SUNBURST("IconSunburst", R.string.app_icon_sunburst, R.drawable.ic_launcher_background_sunburst),
    HONEY("IconHoney", R.string.app_icon_honey, R.drawable.ic_launcher_background_honey),
    LEMON("IconLemon", R.string.app_icon_lemon, R.drawable.ic_launcher_background_lemon),
    LIME("IconLime", R.string.app_icon_lime, R.drawable.ic_launcher_background_lime),
    KELP("IconKelp", R.string.app_icon_kelp, R.drawable.ic_launcher_background_kelp),
    JADE("IconJade", R.string.app_icon_jade, R.drawable.ic_launcher_background_jade),
    TROPIC("IconTropic", R.string.app_icon_tropic, R.drawable.ic_launcher_background_tropic),
    LAGOON("IconLagoon", R.string.app_icon_lagoon, R.drawable.ic_launcher_background_lagoon),
    ELECTRIC("IconElectric", R.string.app_icon_electric, R.drawable.ic_launcher_background_electric),
    MIDNIGHT("IconMidnight", R.string.app_icon_midnight, R.drawable.ic_launcher_background_midnight),
    TWILIGHT("IconTwilight", R.string.app_icon_twilight, R.drawable.ic_launcher_background_twilight),
    DUSK("IconDusk", R.string.app_icon_dusk, R.drawable.ic_launcher_background_dusk),
    ULTRAVIOLET("IconUltraviolet", R.string.app_icon_ultraviolet, R.drawable.ic_launcher_background_ultraviolet),
    CANDY("IconCandy", R.string.app_icon_candy, R.drawable.ic_launcher_background_candy),
    MAGENTA("IconMagenta", R.string.app_icon_magenta, R.drawable.ic_launcher_background_magenta),
    ROSE("IconRose", R.string.app_icon_rose, R.drawable.ic_launcher_background_rose),
    ARCTIC("IconArctic", R.string.app_icon_arctic, R.drawable.ic_launcher_background_arctic),
    CLEAR("IconClear", R.string.app_icon_clear, null),
}

/**
 * Which launcher icon Shrimpl shows (R2.7). The package manager's component states are the record:
 * nothing else is saved, so a reinstall starts again from Original.
 */
class LauncherIcons(context: Context) {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager

    private val _current = MutableStateFlow(read())

    /** The icon the launcher shows. */
    val current: StateFlow<AppIcon> = _current.asStateFlow()

    /**
     * Shows [icon] in the launcher instead of the current one. Shrimpl keeps running: the new alias is
     * enabled before the others are disabled, so Shrimpl never has no launcher entry.
     */
    fun set(icon: AppIcon) {
        if (icon == _current.value) return
        packageManager.setComponentEnabledSetting(component(icon), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        AppIcon.entries.filter { it != icon }.forEach {
            packageManager.setComponentEnabledSetting(component(it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        _current.value = icon
    }

    private fun read(): AppIcon = AppIcon.entries.firstOrNull { enabled(it) } ?: AppIcon.ORIGINAL

    private fun enabled(icon: AppIcon): Boolean = when (packageManager.getComponentEnabledSetting(component(icon))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        // The manifest's own state: only Original is enabled there.
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == AppIcon.ORIGINAL
        else -> false
    }

    private fun component(icon: AppIcon) = ComponentName(appContext, "com.valghora.shrimpl.${icon.alias}")
}
