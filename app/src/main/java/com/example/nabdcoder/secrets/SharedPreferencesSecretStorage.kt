package com.example.nabdcoder.secrets

import android.content.Context

class SharedPreferencesSecretStorage(context: Context) : SecretValueStorage {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override fun read(id: String): String? = preferences.getString(storageKey(id), null)

    override fun write(id: String, encryptedValue: String) {
        check(preferences.edit().putString(storageKey(id), encryptedValue).commit())
    }

    override fun delete(id: String) {
        check(preferences.edit().remove(storageKey(id)).commit())
    }

    override fun clear() {
        check(preferences.edit().clear().commit())
    }

    private fun storageKey(id: String): String = "secret.$id"

    private companion object {
        const val PREFERENCES_NAME = "nabd_secret_store_v1"
    }
}
