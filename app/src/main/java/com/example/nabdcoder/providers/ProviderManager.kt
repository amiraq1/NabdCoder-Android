package com.example.nabdcoder.providers

import android.content.Context
import com.example.nabdcoder.secrets.AesGcmSecretCipher
import com.example.nabdcoder.secrets.AndroidKeystoreSecretKeyProvider
import com.example.nabdcoder.secrets.SecretAccessLockedException
import com.example.nabdcoder.secrets.SecretStore
import com.example.nabdcoder.secrets.SharedPreferencesSecretStorage
import org.json.JSONObject
import java.util.UUID

class ProviderManager(
    context: Context,
    private val connectionTester: OpenAiCompatibleConnectionTester = OpenAiCompatibleConnectionTester(),
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PROVIDERS_PREFERENCES, Context.MODE_PRIVATE)
    private val secrets = SecretStore(
        SharedPreferencesSecretStorage(appContext),
        AesGcmSecretCipher(AndroidKeystoreSecretKeyProvider()),
    )
    private val chatClient = OpenAiChatClient()

    @Synchronized
    fun providers(): List<ProviderConfig> {
        val ids = preferences.getStringSet(KEY_PROVIDER_IDS, emptySet()).orEmpty().toSet().sorted()
        return ids.mapNotNull { id ->
            val name = preferences.getString(providerKey(id, "name"), null) ?: return@mapNotNull null
            val baseUrl = preferences.getString(providerKey(id, "base_url"), null) ?: return@mapNotNull null
            ProviderConfig(
                id = id,
                name = name,
                baseUrl = baseUrl,
                selectedModel = preferences.getString(providerKey(id, "model"), null),
            )
        }
    }

    @Synchronized
    fun addProvider(name: String, baseUrl: String, apiKey: String): ProviderConfig {
        val normalizedName = name.trim()
        require(normalizedName.isNotEmpty() && normalizedName.length <= MAX_NAME_LENGTH)
        require(apiKey.isNotBlank())
        val normalizedBaseUrl = connectionTester.normalizeBaseUrl(baseUrl) ?: throw IllegalArgumentException()
        val id = UUID.randomUUID().toString()
        secrets.putSecret(id, apiKey)

        val ids = preferences.getStringSet(KEY_PROVIDER_IDS, emptySet()).orEmpty().toMutableSet()
        ids.add(id)
        val stored = preferences.edit()
            .putStringSet(KEY_PROVIDER_IDS, ids)
            .putString(providerKey(id, "name"), normalizedName)
            .putString(providerKey(id, "base_url"), normalizedBaseUrl)
            .commit()
        if (!stored) {
            secrets.deleteSecret(id)
            throw IllegalStateException()
        }
        return ProviderConfig(id, normalizedName, normalizedBaseUrl, null)
    }

    @Synchronized
    fun testConnection(id: String): ConnectionTestOutcome {
        val provider = providers().firstOrNull { it.id == id }
            ?: return ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.INVALID_CONFIGURATION)
        val apiKey = try {
            secrets.getSecret(id)
        } catch (_: SecretAccessLockedException) {
            return ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.SECRET_LOCKED)
        } catch (_: Exception) {
            null
        } ?: return ConnectionTestOutcome.Failure(ConnectionTestOutcome.Reason.KEY_UNAVAILABLE)
        return connectionTester.test(provider.baseUrl, apiKey)
    }

    @Synchronized
    internal fun streamCompletion(
        id: String,
        messages: List<ChatRequestMessage>,
        tools: List<JSONObject>,
        cancellation: ChatCancellation,
        onContentDelta: (String) -> Unit,
    ): ChatCompletion {
        val provider = providers().firstOrNull { it.id == id }
            ?: throw ChatCompletionException(ChatCompletionException.Kind.INVALID_CONFIGURATION)
        val model = provider.selectedModel
            ?: throw ChatCompletionException(ChatCompletionException.Kind.INVALID_CONFIGURATION)
        val apiKey = try {
            secrets.getSecret(id)
        } catch (_: SecretAccessLockedException) {
            throw ChatCompletionException(ChatCompletionException.Kind.SECRET_LOCKED)
        } catch (_: Exception) {
            null
        } ?: throw ChatCompletionException(ChatCompletionException.Kind.INVALID_CONFIGURATION)
        return chatClient.streamCompletion(
            baseUrl = provider.baseUrl,
            apiKey = apiKey,
            model = model,
            messages = messages,
            tools = tools,
            cancellation = cancellation,
            onContentDelta = onContentDelta,
        )
    }

    @Synchronized
    fun saveSelectedModel(id: String, model: String): ProviderConfig {
        require(model.isNotBlank())
        val existing = providers().firstOrNull { it.id == id } ?: throw IllegalArgumentException()
        check(preferences.edit().putString(providerKey(id, "model"), model).commit())
        return existing.copy(selectedModel = model)
    }

    @Synchronized
    fun removeProvider(id: String) {
        val ids = preferences.getStringSet(KEY_PROVIDER_IDS, emptySet()).orEmpty().toMutableSet()
        if (!ids.remove(id)) return
        val editor = preferences.edit()
            .putStringSet(KEY_PROVIDER_IDS, ids)
            .remove(providerKey(id, "name"))
            .remove(providerKey(id, "base_url"))
            .remove(providerKey(id, "model"))
        check(editor.commit())
        secrets.deleteSecret(id)
    }

    @Synchronized
    fun deleteAllProvidersAndSecrets() {
        secrets.deleteAllSecrets()
        check(preferences.edit().clear().commit())
    }

    private fun providerKey(id: String, field: String): String = "provider.$id.$field"

    private companion object {
        const val PROVIDERS_PREFERENCES = "nabd_provider_settings_v1"
        const val KEY_PROVIDER_IDS = "provider_ids"
        const val MAX_NAME_LENGTH = 60
    }
}
