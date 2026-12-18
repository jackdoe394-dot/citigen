package com.citigen.reader.data.repository

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class CustomAiModule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
    val docsUrl: String = "",
)

data class CustomScienceDatabase(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val endpointUrl: String,
    val apiKey: String = "",
    val docsUrl: String = "",
)

data class BookTranslationLangs(
    val sourceLanguage: String,
    val targetLanguage: String,
)

class CustomModulesAndVaultStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("citigen_custom_modules_vault", Context.MODE_PRIVATE)

    // --- Custom AI Modules ---

    fun getCustomAiModules(): List<CustomAiModule> {
        val raw = prefs.getString(KEY_AI_MODULES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                CustomAiModule(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = obj.optString("name"),
                    baseUrl = obj.optString("baseUrl"),
                    model = obj.optString("model"),
                    apiKey = obj.optString("apiKey"),
                    docsUrl = obj.optString("docsUrl"),
                )
            }.filter { it.name.isNotBlank() && it.baseUrl.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveCustomAiModule(module: CustomAiModule): List<CustomAiModule> {
        val updated = getCustomAiModules().filterNot { it.id == module.id } + module
        persistAiModules(updated)
        return updated
    }

    fun removeCustomAiModule(id: String): List<CustomAiModule> {
        val updated = getCustomAiModules().filterNot { it.id == id }
        persistAiModules(updated)
        return updated
    }

    private fun persistAiModules(list: List<CustomAiModule>) {
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("name", m.name)
                    put("baseUrl", m.baseUrl)
                    put("model", m.model)
                    put("apiKey", m.apiKey)
                    put("docsUrl", m.docsUrl)
                },
            )
        }
        prefs.edit().putString(KEY_AI_MODULES, arr.toString()).apply()
    }

    // --- Custom Science Databases ---

    fun getCustomScienceDatabases(): List<CustomScienceDatabase> {
        val raw = prefs.getString(KEY_SCIENCE_DBS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                CustomScienceDatabase(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = obj.optString("name"),
                    endpointUrl = obj.optString("endpointUrl"),
                    apiKey = obj.optString("apiKey"),
                    docsUrl = obj.optString("docsUrl"),
                )
            }.filter { it.name.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveCustomScienceDatabase(db: CustomScienceDatabase): List<CustomScienceDatabase> {
        val updated = getCustomScienceDatabases().filterNot { it.id == db.id } + db
        persistScienceDbs(updated)
        return updated
    }

    fun removeCustomScienceDatabase(id: String): List<CustomScienceDatabase> {
        val updated = getCustomScienceDatabases().filterNot { it.id == id }
        persistScienceDbs(updated)
        return updated
    }

    private fun persistScienceDbs(list: List<CustomScienceDatabase>) {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(
                JSONObject().apply {
                    put("id", d.id)
                    put("name", d.name)
                    put("endpointUrl", d.endpointUrl)
                    put("apiKey", d.apiKey)
                    put("docsUrl", d.docsUrl)
                },
            )
        }
        prefs.edit().putString(KEY_SCIENCE_DBS, arr.toString()).apply()
    }

    // --- Per-Document Translation Language Isolation ---

    fun getBookTranslationLangs(
        bookId: String,
        fallbackSource: String,
        fallbackTarget: String,
    ): BookTranslationLangs {
        val map = loadBookLangMap()
        return map[bookId] ?: BookTranslationLangs(fallbackSource, fallbackTarget)
    }

    fun setBookTranslationLangs(bookId: String, source: String, target: String) {
        if (bookId.isBlank()) return
        val map = loadBookLangMap().toMutableMap()
        map[bookId] = BookTranslationLangs(source, target)
        val obj = JSONObject()
        map.forEach { (id, langs) ->
            obj.put(
                id,
                JSONObject().apply {
                    put("source", langs.sourceLanguage)
                    put("target", langs.targetLanguage)
                },
            )
        }
        prefs.edit().putString(KEY_BOOK_LANGS, obj.toString()).apply()
    }

    private fun loadBookLangMap(): Map<String, BookTranslationLangs> {
        val raw = prefs.getString(KEY_BOOK_LANGS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { bookId ->
                    val entry = obj.optJSONObject(bookId) ?: return@forEach
                    put(
                        bookId,
                        BookTranslationLangs(
                            sourceLanguage = entry.optString("source"),
                            targetLanguage = entry.optString("target"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }

    // --- Encrypted Key Vault Passphrase (PBKDF2-HMAC-SHA256) ---

    fun isVaultConfigured(): Boolean = !prefs.getString(KEY_VAULT_HASH, null).isNullOrBlank()

    fun setVaultPassphrase(passphrase: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2(passphrase, salt)
        prefs.edit()
            .putString(KEY_VAULT_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_VAULT_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .apply()
    }

    fun verifyVaultPassphrase(passphrase: String): Boolean {
        val saltB64 = prefs.getString(KEY_VAULT_SALT, null) ?: return false
        val expectedB64 = prefs.getString(KEY_VAULT_HASH, null) ?: return false
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expected = Base64.decode(expectedB64, Base64.NO_WRAP)
        val actual = pbkdf2(passphrase, salt)
        return constantTimeEquals(actual, expected)
    }

    // --- Backup / Restore JSON Snapshot ---

    fun exportSnapshotJson(): String = JSONObject().apply {
        put("aiModules", JSONArray(prefs.getString(KEY_AI_MODULES, "[]")))
        put("scienceDbs", JSONArray(prefs.getString(KEY_SCIENCE_DBS, "[]")))
        put("bookLangs", JSONObject(prefs.getString(KEY_BOOK_LANGS, "{}")))
    }.toString()

    fun restoreSnapshotJson(json: String) {
        runCatching {
            val obj = JSONObject(json)
            prefs.edit()
                .putString(KEY_AI_MODULES, obj.optJSONArray("aiModules")?.toString() ?: "[]")
                .putString(KEY_SCIENCE_DBS, obj.optJSONArray("scienceDbs")?.toString() ?: "[]")
                .putString(KEY_BOOK_LANGS, obj.optJSONObject("bookLangs")?.toString() ?: "{}")
                .apply()
        }
    }

    private fun pbkdf2(passphrase: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 120_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }

    companion object {
        private const val KEY_AI_MODULES = "custom_ai_modules_json"
        private const val KEY_SCIENCE_DBS = "custom_science_dbs_json"
        private const val KEY_BOOK_LANGS = "per_book_translation_langs_json"
        private const val KEY_VAULT_SALT = "vault_salt_b64"
        private const val KEY_VAULT_HASH = "vault_hash_b64"
    }
}
