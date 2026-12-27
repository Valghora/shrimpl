package com.valghora.shrimpl

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The container is usable before [ShrimplApp.onCreate]: Android starts the App options provider (R11.9) first,
 * and a web app's call can reach it in between.
 */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class ShrimplAppTest {
    @Test
    fun containerIsReadyBeforeOnCreate() {
        val app = ShrimplApp()
        // What Android does before installing providers; onCreate is not called.
        ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
            .apply { isAccessible = true }
            .invoke(app, ApplicationProvider.getApplicationContext<Context>())
        val container = app.container
        assertSame(container, app.container)
    }
}
