package com.apkeditor.assistant

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class NvidiaKeyStore(context: Context) {
    private val prefs: SharedPreferences = open(context)

    fun apiKey(): String = prefs.getString(KEY, "").orEmpty()

    fun setApiKey(value: String) {
        prefs.edit().putString(KEY, value.trim()).apply()
    }

    fun hasKey(): Boolean = apiKey().isNotBlank()

    fun baseUrl(): String = prefs.getString(URL, DEFAULT_URL).orEmpty().ifBlank { DEFAULT_URL }

    fun setBaseUrl(value: String) {
        prefs.edit().putString(URL, value.trim().ifBlank { DEFAULT_URL }).apply()
    }

    fun model(): String = NvidiaWire.resolveModel(prefs.getString(MODEL, null))

    fun cachedModels(): List<String> {
        val saved = prefs.getString(CATALOG, "").orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        return saved.ifEmpty { MODELS }
    }

    fun setCachedModels(ids: List<String>) {
        val clean = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return
        prefs.edit().putString(CATALOG, clean.joinToString("\n")).apply()
    }

    fun setModel(value: String) {
        prefs.edit().putString(MODEL, value.trim()).apply()
    }

    fun temperature(): Float = prefs.getFloat(TEMP, 0.2f)

    fun setTemperature(value: Float) {
        prefs.edit().putFloat(TEMP, value.coerceIn(0f, 1.5f)).apply()
    }

    fun maxTokens(): Int = prefs.getInt(TOKENS, 2048)

    fun setMaxTokens(value: Int) {
        prefs.edit().putInt(TOKENS, value.coerceIn(128, 8192)).apply()
    }

    fun encrypted(): Boolean = secure

    companion object {
        const val DEFAULT_URL = "https://integrate.api.nvidia.com/v1"
        val MODELS = NvidiaWire.FALLBACK
        private const val KEY = "api_key"
        private const val URL = "base_url"
        private const val MODEL = "model"
        private const val CATALOG = "model_catalog"
        private const val TEMP = "temperature"
        private const val TOKENS = "max_tokens"
        private var secure = true

        private fun open(context: Context): SharedPreferences {
            return try {
                val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
                EncryptedSharedPreferences.create(
                    context,
                    "nvidia-secrets",
                    master,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            } catch (_: Throwable) {
                secure = false
                context.getSharedPreferences("nvidia-secrets-fallback", Context.MODE_PRIVATE)
            }
        }
    }
}
