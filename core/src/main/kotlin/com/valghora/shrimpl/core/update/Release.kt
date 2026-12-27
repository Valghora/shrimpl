package com.valghora.shrimpl.core.update

/**
 * How often the background check runs (docs/SHRIMPL_SPEC.md R14.2): never ([DISABLED], checks only by
 * hand), or every [hours]; disabled unless the user picks an interval, so nothing reaches GitHub
 * without the user asking.
 */
enum class UpdateFrequency(val hours: Long) {
    DISABLED(0),
    HOUR(1),
    SIX_HOURS(6),
    TWELVE_HOURS(12),
    DAY(24),
    WEEK(168),
    ;

    companion object {
        val DEFAULT = DISABLED
    }
}

/**
 * A published Shrimpl release (R14.1): its version and code (R11.8), the APK to install and the file
 * holding the APK's SHA-256, and the release page.
 */
data class Release(
    val version: String,
    val code: Int,
    val apkUrl: String,
    val checksumUrl: String,
    val pageUrl: String,
)
