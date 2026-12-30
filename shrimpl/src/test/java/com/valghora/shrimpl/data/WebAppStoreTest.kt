package com.valghora.shrimpl.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Saves from the UI and from web apps' binder calls run at once (R11.9); none may drop another's
 * record, and what is saved is what a new store loads (R11.1).
 */
@RunWith(RobolectricTestRunner::class)
class WebAppStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun record(id: String): WebAppRecord {
        val profile = Profile(name = id, appId = id, startUrl = "https://$id.example/", internalDomains = listOf("$id.example"), iconBackground = "#3367D6")
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter(id.first()))
        return WebAppRecord.create(profile, icons, templateVersion = 1, signerFingerprint = "AA:BB", now = 0L)
    }

    @Test
    fun concurrentSavesKeepEveryRecord() = runBlocking {
        val store = WebAppStore(context)
        val ids = (0 until 40).map { "app${'a' + it / 26}${'a' + it % 26}" }
        ids.map { id -> async(Dispatchers.Default) { store.save(record(id), emptyMap()) } }.awaitAll()
        assertEquals(ids.toSet(), store.records.value.map { it.appId }.toSet())
        assertEquals(ids.toSet(), WebAppStore(context).records.value.map { it.appId }.toSet())
    }

    /** Each change is made to the record as the one before left it, or two at once would lose one (R11.9). */
    @Test
    fun concurrentUpdatesOfOneRecordAllCount() = runBlocking {
        val store = WebAppStore(context)
        store.save(record("app"), emptyMap())
        List(40) { async(Dispatchers.Default) { store.update("app") { it.copy(buildNumber = it.buildNumber + 1) } } }.awaitAll()
        assertEquals(41, store.get("app")?.buildNumber)
        assertEquals(41, WebAppStore(context).get("app")?.buildNumber)
        assertNull("no such record", store.update("gone") { it })
        assertNull(store.get("gone"))
    }

    @Test
    fun deleteRemovesOnlyThatRecord() = runBlocking {
        val store = WebAppStore(context)
        store.save(record("keep"), emptyMap())
        store.save(record("gone"), emptyMap())
        store.delete("gone")
        assertEquals(listOf("keep"), store.records.value.map { it.appId })
        assertEquals(listOf("keep"), WebAppStore(context).records.value.map { it.appId })
    }
}
