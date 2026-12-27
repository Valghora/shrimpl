package com.valghora.shrimpl.core.apk

import org.junit.Assert.assertEquals
import org.junit.Test

class WebAppApkTest {
    /** R8.2: a package name says which web app it is, and that others, Shrimpl's own included, are none. */
    @Test
    fun aPackageNameHasTheAppsId() {
        assertEquals("example", WebAppApk.appIdOf(WebAppApk.packageNameFor("example")))
        for (other in listOf("", "com.valghora.shrimpl", "com.valghora.shrimpl.app", "com.valghora.shrimpl.app.", "com.valghora.shrimpl.apps.example", "org.example.com.valghora.shrimpl.app.x")) {
            assertEquals(other, null, WebAppApk.appIdOf(other))
        }
    }
}
