package com.citigen.reader.reader

import android.graphics.Bitmap
import com.citigen.reader.CitigenApp
import dev.ffmpegkit.tesseract.TesseractOCR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A single recognized word in normalized page coordinates (0..1), so the box
 * stays valid no matter what resolution the page is rendered at.
 */
data class OcrWord(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val confidence: Float = -1f,
)

/** OCR result for one page: plain text plus word boxes for highlighting/selection. */
data class OcrPageResult(
    val text: String,
    val words: List<OcrWord>,
)

/**
 * Lazy, serialized access to the native Tesseract engine.
 *
 * The native library is not loaded during app startup. It is loaded on the
 * first OCR request, which avoids launch crashes on devices with an unusable
 * or missing native library. [recognizeWordsBlocking] is safe to call from a
 * background executor thread (used by the PDF renderer).
 */
object OcrEngine {
    private const val OCR_LANGUAGES = "eng+ron"
    private const val FALLBACK_LANGUAGES = "eng"

    private var engine: TesseractOCR? = null
    private var nativeUnavailable = false

    @Volatile
    var lastError: String? = null
        private set

    /** Runs OCR and returns text + per-word boxes. Blocks only the calling background thread. */
    @Synchronized
    fun recognizeWordsBlocking(bitmap: Bitmap): OcrPageResult {
        if (nativeUnavailable) {
            lastError = "OCR native library is unavailable on this device"
            return OcrPageResult("", emptyList())
        }
        return try {
            val ocr = engine ?: TesseractOCR().also { engine = it }
            if (!ocr.isInitialized) {
                kotlinx.coroutines.runBlocking {
                    val context = CitigenApp.instance.applicationContext
                    try {
                        ocr.initialize(context, language = OCR_LANGUAGES)
                    } catch (error: Throwable) {
                        // Keep OCR usable if the Romanian data is unavailable.
                        lastError = "Romanian OCR data unavailable: ${error.message ?: error.javaClass.simpleName}"
                        ocr.initialize(context, language = FALLBACK_LANGUAGES)
                    }
                }
            }
            val result = kotlinx.coroutines.runBlocking { ocr.recognize(bitmap) }
            val w = bitmap.width.coerceAtLeast(1).toFloat()
            val h = bitmap.height.coerceAtLeast(1).toFloat()
            val words = result.words.mapNotNull { word ->
                val box = word.boundingBox ?: return@mapNotNull null
                val text = word.text.trim()
                if (text.isEmpty()) return@mapNotNull null
                OcrWord(
                    text = text,
                    left = (box.left / w).coerceIn(0f, 1f),
                    top = (box.top / h).coerceIn(0f, 1f),
                    right = (box.right / w).coerceIn(0f, 1f),
                    bottom = (box.bottom / h).coerceIn(0f, 1f),
                    confidence = wordConf(word),
                )
            }
            lastError = null
            OcrPageResult(result.text.trim(), words)
        } catch (error: UnsatisfiedLinkError) {
            nativeUnavailable = true
            engine = null
            lastError = "OCR native library is unavailable on this device"
            OcrPageResult("", emptyList())
        } catch (error: Throwable) {
            lastError = error.message ?: error.javaClass.simpleName
            OcrPageResult("", emptyList())
        }
    }

    private fun wordConf(w: Any): Float = runCatching { val v = (w.javaClass.methods.firstOrNull { it.name == "getConfidence" && it.parameterTypes.isEmpty() }?.invoke(w) as? Number)?.toFloat() ?: return -1f; (if (v > 1f) v / 100f else v).coerceIn(0f, 1f) }.getOrDefault(-1f)

    suspend fun recognize(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        recognizeWordsBlocking(bitmap).text
    }

    suspend fun recognizeWords(bitmap: Bitmap): OcrPageResult = withContext(Dispatchers.IO) {
        recognizeWordsBlocking(bitmap)
    }
}
