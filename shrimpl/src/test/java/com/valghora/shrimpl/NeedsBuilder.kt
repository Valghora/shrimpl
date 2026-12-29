package com.valghora.shrimpl

/**
 * Marks a shared test, or a class of them, that a build without the APK Builder can't pass (docs/TESTING.md, "Robolectric"):
 * it needs Shrimpl's signing key or its install methods, such as for an app signed with another key (R11.7). The Play build never runs it.
 */
interface NeedsBuilder
