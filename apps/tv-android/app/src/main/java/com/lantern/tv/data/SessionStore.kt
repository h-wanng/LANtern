package com.lantern.tv.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.sessionDataStore by preferencesDataStore(name = "lantern_session")

data class SavedSession(
    val serverUrl: String? = null,
    val token: String? = null,
)

class SessionStore(private val context: Context) {
    private val serverUrlKey = stringPreferencesKey("server_url")
    private val tokenKey = stringPreferencesKey("device_token")

    val session: Flow<SavedSession> = context.sessionDataStore.data.map { preferences ->
        SavedSession(
            serverUrl = preferences[serverUrlKey],
            token = preferences[tokenKey],
        )
    }

    suspend fun saveServer(url: String) {
        context.sessionDataStore.edit { it[serverUrlKey] = normalize(url) }
    }

    suspend fun saveAuthorization(url: String, token: String) {
        context.sessionDataStore.edit {
            it[serverUrlKey] = normalize(url)
            it[tokenKey] = token
        }
    }

    suspend fun clearAuthorization() {
        context.sessionDataStore.edit { it.remove(tokenKey) }
    }

    private fun normalize(url: String): String =
        url.trim().removeSuffix("/") + "/"
}

