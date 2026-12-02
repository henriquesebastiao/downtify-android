package com.henriquesebastiao.downtify.core.data.lyrics

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LyricsSettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {
    suspend fun setLyricsTranslation(value: Boolean) {
        store.edit { it[LYRICS_TRANSLATION] = value }
    }

    suspend fun setLyricsTargetLanguage(value: String?) {
        store.edit { prefs ->
            if (value == null) prefs.remove(LYRICS_TARGET_LANGUAGE) else prefs[LYRICS_TARGET_LANGUAGE] = value
        }
    }

    internal companion object {
        val LYRICS_TRANSLATION = booleanPreferencesKey("lyrics_translation")
        val LYRICS_TARGET_LANGUAGE = stringPreferencesKey("lyrics_target_language")
    }
}
