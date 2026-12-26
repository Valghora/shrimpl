// R12.3: AGP runs this R8 instead of its own, so a release builds the same everywhere, as F-Droid's
// reproducible builds need (docs/BUILD_NOTES.md, "R8").
buildscript {
    repositories {
        google()
    }
    dependencies {
        classpath(libs.android.r8)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

/**
 * A version `x.y.z` as its code, x × 100 + y × 10 + z (docs/SHRIMPL_SPEC.md R11.8): Android's
 * versionCode and the number Shrimpl compares, so every version, and every earlier one, orders.
 */
fun versionCodeOf(name: String): Int {
    val parts = name.split('.').map { it.toIntOrNull() }
    val (major, minor, patch) = parts.takeIf { it.size == 3 && it.all { part -> part != null } }?.map { it!! }
        ?: error("version $name isn't major.minor.patch")
    require(major >= 1 && minor in 0..9 && patch in 0..9) { "version $name: minor and patch run 0 to 9 (R11.8)" }
    return major * 100 + minor * 10 + patch
}

/**
 * Shrimpl's code, as written in `shrimpl.appVersionCode` (R11.8): F-Droid's update check reads it from
 * there, as it can't run this build. It must be the code of `shrimpl.appVersion`, so the two never drift.
 */
fun appVersionCode(): Int {
    val name = providers.gradleProperty("shrimpl.appVersion").get()
    val written = providers.gradleProperty("shrimpl.appVersionCode").get()
    val code = versionCodeOf(name)
    require(written == code.toString()) {
        "gradle.properties: shrimpl.appVersionCode is $written, but shrimpl.appVersion $name has code $code (R11.8)"
    }
    return code
}

extra["shrimplVersionCode"] = appVersionCode()
extra["templateVersionCode"] = versionCodeOf(providers.gradleProperty("shrimpl.templateVersion").get())
