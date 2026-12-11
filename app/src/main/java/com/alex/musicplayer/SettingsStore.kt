package com.alex.musicplayer

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

object Keys {
    val FOLDER = stringPreferencesKey("folder")
    val ORDER = stringPreferencesKey("order")
    val THEME = stringPreferencesKey("theme")
    val RECURSIVE = booleanPreferencesKey("recursive")
    val SHUFFLE = booleanPreferencesKey("shuffle")
    val REPEAT = intPreferencesKey("repeat")
    val SORT = stringPreferencesKey("sort")
}

class SettingsStore(private val context: Context) {

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            folder = p[Keys.FOLDER],
            order = p[Keys.ORDER]?.split("\n")?.filter { it.isNotEmpty() } ?: emptyList(),
            theme = p[Keys.THEME] ?: "system",
            recursive = p[Keys.RECURSIVE] ?: true,
            shuffle = p[Keys.SHUFFLE] ?: false,
            repeat = p[Keys.REPEAT] ?: 0,
            sort = p[Keys.SORT] ?: "custom"
        )
    }

    suspend fun update(block: (MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }
}
