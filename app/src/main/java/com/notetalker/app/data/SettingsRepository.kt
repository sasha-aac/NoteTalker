package com.notetalker.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class SortMode(val label: String) {
    CUSTOM("Custom order"),
    EDITED("Last edited"),
    CREATED("Date created"),
    TITLE("Title"),
}

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val rate = floatPreferencesKey("tts_rate")
        val pitch = floatPreferencesKey("tts_pitch")
        val grid = booleanPreferencesKey("grid_view")
        val sort = stringPreferencesKey("sort_mode")
        val syncEnabled = booleanPreferencesKey("sync_enabled")
    }

    val ttsRate: Flow<Float> = context.dataStore.data.map { it[Keys.rate] ?: 1f }
    val ttsPitch: Flow<Float> = context.dataStore.data.map { it[Keys.pitch] ?: 1f }
    val gridView: Flow<Boolean> = context.dataStore.data.map { it[Keys.grid] ?: true }
    /** Optional "Local Server Sync" feature; off unless the user switches it on. */
    val syncEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.syncEnabled] ?: false }
    val sortMode: Flow<SortMode> = context.dataStore.data.map { prefs ->
        prefs[Keys.sort]?.let { name -> SortMode.entries.firstOrNull { it.name == name } } ?: SortMode.CUSTOM
    }

    suspend fun setTtsRate(v: Float) = context.dataStore.edit { it[Keys.rate] = v }
    suspend fun setTtsPitch(v: Float) = context.dataStore.edit { it[Keys.pitch] = v }
    suspend fun setGridView(v: Boolean) = context.dataStore.edit { it[Keys.grid] = v }
    suspend fun setSortMode(v: SortMode) = context.dataStore.edit { it[Keys.sort] = v.name }
    suspend fun setSyncEnabled(v: Boolean) = context.dataStore.edit { it[Keys.syncEnabled] = v }
}
