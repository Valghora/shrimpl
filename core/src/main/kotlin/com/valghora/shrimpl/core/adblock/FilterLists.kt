package com.valghora.shrimpl.core.adblock

import com.valghora.shrimpl.core.AdBlocking

/**
 * The lists ad blocking and Hide app banners use (docs/SHRIMPL_SPEC.md R15.1): Shrimpl downloads them and
 * web apps read them from Shrimpl. EasyList's are GPL-3.0 or CC BY-SA 3.0, AdGuard's GPL-3.0; all are
 * downloaded on the device and never shipped in an APK. [minRules] is the fewest rules a whole download
 * of the list holds (R15.2), network and element hiding rules together ([countRules]).
 */
enum class FilterList(val id: String, val url: String, val minRules: Int) {
    EASYLIST("easylist", "https://easylist.to/easylist/easylist.txt", 1_000),
    EASYPRIVACY("easyprivacy", "https://easylist.to/easylist/easyprivacy.txt", 1_000),

    /** The Adblock Warning Removal List: unblocks bait files and hides "turn off your ad blocker" walls. */
    WARNINGS("antiadblock", "https://easylist-downloads.adblockplus.org/antiadblockfilters.txt", 200),

    /** AdGuard's Mobile App Banners filter: "get the app" banners and overlays (docs/TEMPLATE_SPEC.md T6.22). */
    APP_BANNERS("app-banners", "https://filters.adtidy.org/extension/chromium/filters/20.txt", 1_000),
    ;

    companion object {
        /**
         * The lists [level] blocks with: EasyList for ads, EasyPrivacy too for trackers, and the warning
         * list at both levels, since a site can ask to turn off ad blocking whenever ads are blocked.
         */
        fun forLevel(level: AdBlocking): List<FilterList> = when (level) {
            AdBlocking.OFF -> emptyList()
            AdBlocking.ADS -> listOf(EASYLIST, WARNINGS)
            AdBlocking.ADS_AND_TRACKERS -> listOf(EASYLIST, EASYPRIVACY, WARNINGS)
        }

        /** Whether an app with [level] and Hide app banners [appBanners] uses any list ([forSettings]). */
        fun anyForSettings(level: AdBlocking, appBanners: Boolean): Boolean = level != AdBlocking.OFF || appBanners

        /** The lists an app with [level] and Hide app banners [appBanners] uses, each once. */
        fun forSettings(level: AdBlocking, appBanners: Boolean): List<FilterList> =
            forLevel(level) + listOfNotNull(APP_BANNERS.takeIf { appBanners })

        /**
         * The rules of a downloaded list this project applies: network rules ([FilterEngine]) and element
         * hiding ([CosmeticFilter]), so a list that is mostly hiding, as the app banners list is, counts
         * what it holds.
         */
        fun countRules(list: String): Int = ParsedFilters.parse(list).ruleCount

        /** The list with [id], or null. */
        fun byId(id: String): FilterList? = entries.firstOrNull { it.id == id }

        /**
         * Whether a download of [list] with [rules] rules replaces the copy with [previousRules] (R15.2):
         * it must hold at least the list's [minRules], and at least half the previous count, since a list
         * never shrinks by half in a day; a truncated or wrong file would.
         */
        fun accept(list: FilterList, rules: Int, previousRules: Int?): Boolean =
            rules >= list.minRules && (previousRules == null || rules * 2 >= previousRules)
    }
}
