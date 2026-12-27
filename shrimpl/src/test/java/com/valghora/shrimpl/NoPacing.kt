package com.valghora.shrimpl

import com.valghora.shrimpl.core.MinDuration
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/**
 * Lets builds and searches go on at once in every test (src/test/resources/robolectric.properties). [MinDuration] keeps each
 * step in sight for a while, and Robolectric's clock stands still, so each step would be waited out in full:
 * about 2.5 s for every build. `MinDurationTest` tests the pacing.
 */
@Implements(MinDuration::class)
class NoPacing {
    @Implementation
    fun remaining(): Long = 0L
}
