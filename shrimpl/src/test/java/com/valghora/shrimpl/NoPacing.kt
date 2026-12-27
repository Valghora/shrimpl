package com.valghora.shrimpl

import com.valghora.shrimpl.core.MinDuration
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow

/**
 * Lets tests that build for real go on at once ([TestApps.withKey][com.valghora.shrimpl.ui.TestApps.withKey]).
 * [MinDuration] keeps each step in sight for a while, and Robolectric's clock stands still, so each step would be waited
 * out in full: about 2.5 s for every build. `MinDurationTest` tests the pacing, and tests of the search for a site need it.
 */
@Implements(MinDuration::class)
class NoPacing {
    @RealObject
    private lateinit var real: MinDuration

    @Implementation
    fun remaining(): Long = if (on) 0L else Shadow.directlyOn(real, MinDuration::class.java, "remaining")

    companion object {
        @Volatile
        var on = false
    }
}
