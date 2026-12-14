package com.alex.musicplayer

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
    val BOTTOM_UP = booleanPreferencesKey("bottom_up")
    val LAST_URI = stringPreferencesKey("last_uri")
    val LAST_POS = longPreferencesKey("last_pos")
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
            bottomUp = p[Keys.BOTTOM_UP] ?: false,
            // старая сортировка по исполнителю заменена на сортировку по дате
            sort = (p[Keys.SORT] ?: "custom").let { if (it == "artist") "date" else it }
        )
    }.distinctUntilChanged()

    suspend fun update(block: (MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    /** Последний играющий трек и позиция в нём. */
    suspend fun lastPlayed(): Pair<String?, Long> {
        val p = context.dataStore.data.first()
        return Pair(p[Keys.LAST_URI], p[Keys.LAST_POS] ?: 0L)
    }

    suspend fun saveLastPlayed(uri: String, positionMs: Long) {
        context.dataStore.edit {
            it[Keys.LAST_URI] = uri
            it[Keys.LAST_POS] = positionMs
        }
    }
}
