package com.valghora.shrimpl

/**
 * Marks tests that run for the Google Play build too (docs/TESTING.md, "Robolectric"): they reach code that differs with
 * the store, which is what `StoreFeatures` adds, or the start of the app. The other shared tests run for the standard
 * build alone, as both builds have the very same code there.
 */
interface BothStores
