package com.henriquesebastiao.downtify.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncSettingsTest {
    private val store = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }

    @Test
    fun `defaults are full volume, automatic sync on and no delay`() {
        val settings = SettingsRepository(store)
        assertEquals(1f, settings.playerVolume.value, 0f)
        assertTrue(settings.syncAuto.value)
        assertEquals(0, settings.syncDelayMs.value)
    }

    @Test
    fun `values are clamped, kept and survive a new repository`() = runTest {
        val settings = SettingsRepository(store)
        settings.setPlayerVolume(0.4f)
        settings.setSyncAuto(false)
        settings.setSyncDelayMs(-120)
        assertEquals(0.4f, settings.playerVolume.value, 0f)

        val again = SettingsRepository(store)
        assertEquals(0.4f, again.playerVolume.value, 0f)
        assertEquals(false, again.syncAuto.value)
        assertEquals(-120, again.syncDelayMs.value)

        settings.setPlayerVolume(3f)
        settings.setSyncDelayMs(900)
        assertEquals(1f, settings.playerVolume.value, 0f)
        assertEquals(500, settings.syncDelayMs.value)
        settings.setPlayerVolume(-1f)
        settings.setSyncDelayMs(-900)
        assertEquals(0f, SettingsRepository(store).playerVolume.value, 0f)
        assertEquals(-500, SettingsRepository(store).syncDelayMs.value)
    }
}
