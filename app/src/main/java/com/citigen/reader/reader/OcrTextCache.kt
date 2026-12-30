package com.citigen.reader.reader

import com.citigen.reader.CitigenApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Persistent sidecar OCR search layer.
 *
 * OCRmyPDF and ocrodjvu make scanned documents searchable by adding a reusable
 * text layer with word positions. This app stores the same idea natively: a
 * small per-page JSON file containing recognized text and normalized word
 * boxes. The key includes the source path, modification time and page number,
 * so replacing a book invalidates its sidecars.
 */
object OcrTextCache {
    // Bumped to v2 when sidecars began storing word boxes. Old text-only files
    // are ignored so they get regenerated with positional data for highlighting
    // and selection.
    private const val VERSION = "ocr-text-v2"

    private val root: File by lazy {
        File(CitigenApp.instance.applicationContext.filesDir, "ocr_text").apply { mkdirs() }
    }

    /** Legacy text-only accessor; still used by places that only need text. */
    fun read(key: String): String? = readPage(key)?.text?.trim()?.takeIf { it.isNotBlank() }

    fun readPage(key: String): OcrPageResult? = runCatching {
        val file = fileFor(key)
        if (!file.isFile) return null
        val raw = file.readText(Charsets.UTF_8).trim()
        if (raw.isBlank()) return null

        // Older builds stored plain text. Keep them readable, but without word
        // boxes until the page is recognized again.
        if (!raw.startsWith("{")) {
            return OcrPageResult(raw, emptyList())
        }

        val json = JSONObject(raw)
        val text = json.optString("text", "").trim()
        val words = runCatching {
            val array = json.optJSONArray("words") ?: JSONArray()
            (0 until array.length()).mapNotNull { i ->
                val word = array.optJSONObject(i) ?: return@mapNotNull null
                val value = word.optString("text", "").trim()
                if (value.isEmpty()) return@mapNotNull null
                OcrWord(
                    text = value,
                    left = word.optDouble("left", 0.0).toFloat().coerceIn(0f, 1f),
                    top = word.optDouble("top", 0.0).toFloat().coerceIn(0f, 1f),
                    right = word.optDouble("right", 0.0).toFloat().coerceIn(0f, 1f),
                    bottom = word.optDouble("bottom", 0.0).toFloat().coerceIn(0f, 1f),
                    confidence = word.optDouble("conf", -1.0).toFloat(),
                )
            }
        }.getOrDefault(emptyList())
        OcrPageResult(text, words)
    }.getOrNull()

    fun writePage(key: String, result: OcrPageResult) {
        val text = result.text.trim()
        if (text.isBlank() && result.words.isEmpty()) return
        runCatching {
            val json = JSONObject().apply {
                put("version", 2)
                put("text", text)
                val array = JSONArray()
                result.words.forEach { word ->
                    array.put(JSONObject().apply {
                        put("text", word.text)
                        put("left", word.left.toDouble())
                        put("top", word.top.toDouble())
                        put("right", word.right.toDouble())
                        put("bottom", word.bottom.toDouble())
                        if (word.confidence >= 0f) put("conf", word.confidence.toDouble())
                    })
                }
                put("words", array)
            }
            writeAtomic(key, json.toString())
        }
    }

    fun write(key: String, text: String) = writePage(key, OcrPageResult(text, emptyList()))

    private fun writeAtomic(key: String, value: String) {
        val target = fileFor(key)
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
        temp.writeText(value, Charsets.UTF_8)
        target.delete()
        temp.renameTo(target)
    }

    private fun fileFor(key: String): File = File(root, "${sha256("$VERSION|$key")}.txt")

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return buildString {
            digest.forEach { byte ->
                val unsigned = byte.toInt() and 0xff
                append((unsigned or 0x100).toString(16).substring(1))
            }
        }
    }
}
