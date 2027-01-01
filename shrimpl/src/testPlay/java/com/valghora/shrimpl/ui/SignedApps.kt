package com.valghora.shrimpl.ui

import com.valghora.shrimpl.core.records.WebAppRecord

/** Stands in for the standard build's, for the shared tests marked `NeedsBuilder`, which compile for this build but never run in it. */
internal fun TestApps.sign(vararg records: WebAppRecord): Unit = error("the Google Play build has no signing key for ${records.size} apps")
