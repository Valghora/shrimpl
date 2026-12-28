package com.valghora.shrimpl

/**
 * Marks a shared test, or a class of them, that a build without the APK builder can't pass (docs/TESTING.md, "Robolectric"):
 * it is about an app signed with another key (R11.7), which only the builder's key tells. The Play build never runs it.
 */
interface NeedsBuilder
