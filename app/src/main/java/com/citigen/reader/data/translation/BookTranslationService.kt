package com.citigen.reader.data.translation

import com.citigen.reader.data.export.TranslatedEpubBuilder
import com.citigen.reader.data.model.BookFormat
import com.citigen.reader.data.model.TranslationJob
import com.citigen.reader.data.model.WholeBookTranslationOptions
import com.citigen.reader.data.repository.ActiveAiEngine
import com.citigen.reader.data.repository.AiProviderRouter
import com.citigen.reader.data.repository.AiRoutingConfig
import com.citigen.reader.data.repository.LibraryRepository
import com.citigen.reader.data.repository.TranslationJobRepository
import com.citigen.reader.data.repository.TranslationModule
import com.citigen.reader.reader.DocumentParserRegistry
import com.citigen.reader.reader.OcrEngine
import com.citigen.reader.reader.OcrPageRenderer
import com.citigen.reader.reader.OcrTextCache
import com.citigen.reader.CitigenApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Runs one whole-book translation job: extract segments, translate the
 * remaining ones batch by batch (checkpointing each batch), then assemble the
 * translated EPUB and import it into the library.
 *
 * The job row is the source of truth for "pause", "cancel" and "out of
 * tokens", so a run can stop and resume days later without redoing work.
 */
class BookTranslationService(
    private val libraryRepository: LibraryRepository,
    private val parsers: DocumentParserRegistry,
    private val jobs: TranslationJobRepository,
    private val configProvider: () -> AiRoutingConfig,
    private val translationModuleProvider: () -> TranslationModule,
    private val workDir: File,
) {

    sealed interface Outcome {
        data class Completed(val title: String, val outputPath: String? = null) : Outcome
        data object OutOfTokens : Outcome
        data object RetryableError : Outcome
        data object Stopped : Outcome
        data class Failed(val message: String) : Outcome
    }

    private sealed interface BatchOutcome {
        data class Ok(val translations: Map<String, String>, val keptOriginal: Int) : BatchOutcome
        data object Quota : BatchOutcome
        data class Error(val message: String) : BatchOutcome
    }

    suspend fun run(jobId: String): Outcome {
        val job = jobs.get(jobId) ?: return Outcome.Failed("This translation no longer exists.")
        val book = libraryRepository.getBook(job.bookId)
            ?: return fail(jobId, "The book is no longer in the library.")
        val source = File(book.filePath)
        if (!source.isFile) return fail(jobId, "The book file is missing.")

        return try {
            jobs.setStatus(jobId, TranslationJob.STATUS_RUNNING, "Preparing book…")
            val document = parsers.get(book.format).parse(source, source.name)
            val segments = BookSegmentExtractor.extract(document)
            
            // Automatic on-device OCR fallback for scanned PDF/DjVu pages if segments are empty or text is short
            val enhancedSegments = mutableListOf<BookSegment>()
            for ((idx, seg) in segments.withIndex()) {
                coroutineContext.ensureActive()
                var text = seg.text.trim()
                if (text.length < 20 && (document is com.citigen.reader.reader.ReaderDocument.Pdf || document is com.citigen.reader.reader.ReaderDocument.Djvu)) {
                    val pageIdx = seg.id.substringAfterLast("-", "0").toIntOrNull() ?: idx
                    val cacheKey = "ocr-pdf-${document.hashCode()}-$pageIdx"
                    val cached = OcrTextCache.readPage(cacheKey)
                    if (cached != null && cached.text.trim().length >= 20) {
                        text = cached.text.trim()
                    } else {
                        jobs.setProgress(jobId, segments.size, idx, "Running on-device OCR on page ${pageIdx + 1}…")
                        val bitmap = OcrPageRenderer.render(document, pageIdx, forIndex = false)
                        if (bitmap != null) {
                            val ocrRes = OcrEngine.recognizeWordsBlocking(bitmap)
                            bitmap.recycle()
                            if (ocrRes.text.trim().length >= 20) {
                                text = ocrRes.text.trim()
                                OcrTextCache.writePage(cacheKey, ocrRes)
                            }
                        }
                    }
                }
                if (text.isNotBlank()) {
                    enhancedSegments += seg.copy(text = text)
                }
            }

            if (enhancedSegments.isEmpty()) {
                return fail(
                    jobId,
                    "No readable text was found even after automated OCR.",
                )
            }

            val fingerprint = jobs.fingerprint(
                book, job.mode, job.targetLanguageCode, job.sourceLanguageCode,
            )
            val checkpoint = jobs.loadCheckpoint(jobId, fingerprint)
            val translated = HashMap<String, String>(checkpoint)
            var done = enhancedSegments.count { checkpoint.containsKey(it.id) }
            jobs.setProgress(jobId, enhancedSegments.size, done, "$done of ${enhancedSegments.size} translated")

            val config = configProvider()
            val useMyMemory = job.engineOverride == WholeBookTranslationOptions.ENGINE_MY_MEMORY
            val engine = if (useMyMemory) {
                ActiveAiEngine.NONE
            } else {
                resolveEngine(config, translationModuleProvider(), job.engineOverride)
            }
            if (!useMyMemory && engine == ActiveAiEngine.NONE) {
                return fail(
                    jobId,
                    "Add an OpenRouter, Groq, Cloudflare or Gemini key in Settings to translate a whole book.",
                )
            }
            val batchConfig = config.copy(
                preferredEngine = if (job.engineOverride.isBlank()) null else engine.takeUnless { it == ActiveAiEngine.NONE },
            )
            val baseBudget = if (useMyMemory) {
                1_200
            } else {
                AiProviderRouter.translationBatchCharBudget(engine)
            }
            val budget = (baseBudget * job.batchScale.coerceIn(0.25f, 3f))
                .toInt()
                .coerceIn(400, 80_000)
            val interBatchDelay = if (useMyMemory) {
                0L
            } else {
                AiProviderRouter.mapInterBatchDelayMs(engine)
            }

            val pending = enhancedSegments.filter { it.id !in checkpoint }
            val batches = batchSegments(pending, budget)
            var keptOriginal = 0

            batches.forEachIndexed { index, batch ->
                coroutineContext.ensureActive()
                val current = jobs.get(jobId)
                if (current == null ||
                    current.status == TranslationJob.STATUS_PAUSED ||
                    current.status == TranslationJob.STATUS_CANCELLED
                ) {
                    return Outcome.Stopped
                }

                val resolvedEngineForBatch = if (!useMyMemory && job.engineOverride.isBlank()) {
                    AiProviderRouter.resolveWholeBookEngine(batchConfig)
                } else {
                    engine
                }
                jobs.setProgress(
                    jobId,
                    enhancedSegments.size,
                    done,
                    "Translating with ${resolvedEngineForBatch.displayName} (${done + 1}/${enhancedSegments.size})…",
                )

                when (
                    val result = translateBatch(
                        batch = batch,
                        config = batchConfig,
                        targetLanguageName = job.targetLanguageName,
                        targetLanguageCode = job.targetLanguageCode,
                        sourceLanguageName = job.sourceLanguageName,
                        sourceLanguageCode = job.sourceLanguageCode,
                        useMyMemory = useMyMemory,
                    )
                ) {
                    is BatchOutcome.Ok -> {
                        translated.putAll(result.translations)
                        keptOriginal += result.keptOriginal
                        jobs.appendCheckpoint(jobId, fingerprint, result.translations)
                        done += result.translations.size
                        jobs.setProgress(
                            jobId,
                            enhancedSegments.size,
                            done,
                            "$done of ${enhancedSegments.size} translated",
                        )
                    }
                    BatchOutcome.Quota -> {
                        jobs.setStatus(
                            jobId,
                            TranslationJob.STATUS_OUT_OF_TOKENS,
                            "Out of tokens / rate limited. Retrying automatically or continue later.",
                        )
                        return Outcome.RetryableError
                    }
                    is BatchOutcome.Error -> {
                        val msg = result.message
                        if (isNetworkOrTemporaryError(msg)) {
                            jobs.setStatus(
                                jobId,
                                TranslationJob.STATUS_RUNNING,
                                "Temporary network issue. Retrying…",
                            )
                            return Outcome.RetryableError
                        }
                        return fail(jobId, msg)
                    }
                }
                if (index < batches.lastIndex && interBatchDelay > 0L) delay(interBatchDelay)
            }

            jobs.setStatus(jobId, TranslationJob.STATUS_RUNNING, "Building the translated EPUB…")
            val output = File(workDir, "translated-${jobId}.epub")
            TranslatedEpubBuilder.build(
                book = book,
                document = document,
                segments = enhancedSegments,
                translations = translated,
                mode = job.mode,
                language = job.targetLanguageCode.ifBlank { "en" },
                output = output,
                onProgress = { page, total ->
                    jobs.setProgress(jobId, enhancedSegments.size, done, "Building page $page of $total")
                },
            )

            // Validate through the same parser the library import will use.
            parsers.get(BookFormat.EPUB).parse(output, output.name)
            File(output.parentFile, output.nameWithoutExtension + "_epub").deleteRecursively()

            val exportTitle = "${book.title} (Translated EPUB)"
            val existing = libraryRepository.allBooks().firstOrNull { entry ->
                entry.format == BookFormat.EPUB && entry.title.equals(exportTitle, ignoreCase = true)
            }
            val saved = libraryRepository.importGeneratedEpub(
                source = output,
                title = exportTitle,
                replaceBookId = existing?.id,
            ).getOrThrow()
            output.delete()

            val note = if (keptOriginal > 0) {
                "$keptOriginal segment(s) kept in the original language."
            } else {
                "Saved to your library."
            }
            jobs.complete(jobId, saved.filePath, saved.id, note)
            Outcome.Completed(saved.title, saved.filePath)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                val current = jobs.get(jobId)
                if (current?.status == TranslationJob.STATUS_RUNNING) {
                    jobs.setStatus(
                        jobId,
                        TranslationJob.STATUS_PAUSED,
                        "Stopped. Tap Continue to resume.",
                    )
                }
            }
            throw cancelled
        } catch (error: Exception) {
            fail(jobId, error.message ?: error.javaClass.simpleName)
        }
    }

    private suspend fun fail(jobId: String, message: String): Outcome {
        jobs.setStatus(jobId, TranslationJob.STATUS_FAILED, message)
        return Outcome.Failed(message)
    }

    private fun resolveEngine(
        config: AiRoutingConfig,
        module: TranslationModule,
        override: String = "",
    ): ActiveAiEngine {
        if (override.isNotBlank()) {
            val chosen = runCatching { ActiveAiEngine.valueOf(override) }.getOrNull()
            if (chosen != null && chosen != ActiveAiEngine.NONE) return chosen
        }
        return when (module) {
            TranslationModule.AUTOMATIC -> AiProviderRouter.resolveWholeBookEngine(config)
            TranslationModule.OPENROUTER -> ActiveAiEngine.OPENROUTER
            TranslationModule.GROQ -> ActiveAiEngine.GROQ
            TranslationModule.CLOUDFLARE_WORKERS_AI -> ActiveAiEngine.CLOUDFLARE
            TranslationModule.GEMINI -> ActiveAiEngine.GEMINI
            TranslationModule.NVIDIA_NIM -> ActiveAiEngine.NVIDIA_NIM
            TranslationModule.KILO_FREE -> ActiveAiEngine.KILO_FREE
            else -> ActiveAiEngine.NONE
        }
    }

    private fun batchSegments(segments: List<BookSegment>, budget: Int): List<List<BookSegment>> {
        val safeBudget = budget.coerceAtLeast(2_000)
        val batches = mutableListOf<List<BookSegment>>()
        var current = mutableListOf<BookSegment>()
        var chars = 0
        for (segment in segments) {
            val cost = segment.text.length + 24
            if (current.isNotEmpty() && chars + cost > safeBudget) {
                batches += current
                current = mutableListOf()
                chars = 0
            }
            current += segment
            chars += cost
            // A single huge segment gets its own batch.
            if (cost > safeBudget * 3 / 4) {
                batches += current
                current = mutableListOf()
                chars = 0
            }
        }
        if (current.isNotEmpty()) batches += current
        return batches
    }

    private suspend fun translateBatch(
        batch: List<BookSegment>,
        config: AiRoutingConfig,
        targetLanguageName: String,
        targetLanguageCode: String,
        sourceLanguageName: String = "",
        sourceLanguageCode: String = "",
        useMyMemory: Boolean = false,
    ): BatchOutcome {
        if (useMyMemory) {
            return translateWithMyMemory(batch, sourceLanguageCode, targetLanguageCode)
        }
        val result = requestTranslations(
            batch, config, targetLanguageName, targetLanguageCode, sourceLanguageName,
        )
        return result.fold(
            onSuccess = { raw ->
                val parsed = parseMarked(raw)
                val translations = LinkedHashMap<String, String>()
                val missing = mutableListOf<BookSegment>()
                batch.forEachIndexed { index, segment ->
                    val text = parsed[index + 1]?.trim().orEmpty()
                    if (text.isBlank()) missing += segment else translations[segment.id] = text
                }
                var keptOriginal = 0
                if (missing.isNotEmpty()) {
                    // Retry the missing ones once as one small batch.
                    val retry = requestTranslations(
                        missing, config, targetLanguageName, targetLanguageCode,
                        sourceLanguageName,
                    )
                    val retryParsed = retry.getOrNull()?.let(::parseMarked)
                    if (retryParsed != null) {
                        missing.forEachIndexed { index, segment ->
                            val text = retryParsed[index + 1]?.trim().orEmpty()
                            if (text.isBlank()) keptOriginal++ else translations[segment.id] = text
                        }
                    } else {
                        keptOriginal += missing.size
                    }
                }
                BatchOutcome.Ok(translations, keptOriginal)
            },
            onFailure = { error ->
                if (isQuotaError(error)) {
                    BatchOutcome.Quota
                } else {
                    BatchOutcome.Error(error.message ?: error.javaClass.simpleName)
                }
            },
        )
    }

    private suspend fun translateWithMyMemory(
        batch: List<BookSegment>,
        sourceLanguageCode: String,
        targetLanguageCode: String,
    ): BatchOutcome {
        val module = MyMemoryTranslationModule()
        val translations = LinkedHashMap<String, String>()
        for (segment in batch) {
            val result = module.translate(
                text = segment.text,
                sourceLang = TranslationLanguages.resolve(sourceLanguageCode.ifBlank { "auto" }),
                targetLang = TranslationLanguages.resolve(targetLanguageCode),
            )
            if (result.isFailure) {
                val error = result.exceptionOrNull() ?: IllegalStateException("MyMemory failed.")
                return if (isQuotaError(error)) {
                    BatchOutcome.Quota
                } else {
                    BatchOutcome.Error(error.message ?: "MyMemory failed.")
                }
            }
            val text = result.getOrNull()?.text?.trim().orEmpty()
            if (text.contains("MYMEMORY WARNING", true) ||
                text.contains("USED ALL AVAILABLE FREE TRANSLATIONS", true)
            ) {
                return BatchOutcome.Quota
            }
            if (text.isNotBlank()) translations[segment.id] = text
        }
        return BatchOutcome.Ok(translations, batch.size - translations.size)
    }

    private suspend fun requestTranslations(
        batch: List<BookSegment>,
        config: AiRoutingConfig,
        targetLanguageName: String,
        targetLanguageCode: String,
        sourceLanguageName: String = "",
    ): Result<String> {
        if (batch.isEmpty()) return Result.success("")
        val payload = batch.mapIndexed { index, segment ->
            "[[${index + 1}]]\n${segment.text.replace("[[", "[ [")}"
        }.joinToString("\n\n")
        val resolvedTarget = TranslationLanguages.targetPrompt(targetLanguageName.ifBlank { targetLanguageCode })
        val resolvedSource = if (sourceLanguageName.isNotBlank()) {
            TranslationLanguages.label(TranslationLanguages.resolve(sourceLanguageName))
        } else {
            ""
        }
        val system = buildString {
            appendLine("You are a precise literary translator.")
            if (resolvedSource.isNotBlank()) {
                appendLine("The source text is in $resolvedSource.")
            }
            appendLine("Translate every numbered segment into $resolvedTarget.")
            appendLine("RULES:")
            appendLine("1. Keep each [[n]] marker exactly as written, at the start of its segment.")
            appendLine("2. Never merge, split, reorder or omit segments.")
            appendLine("3. Preserve paragraph breaks and tone inside a segment.")
            appendLine("4. Output only the translated segments.")
        }
        return AiProviderRouter.generateCompletion(
            config = config,
            systemPrompt = system,
            userMessage = "Translate all segments:\n\n$payload",
        )
    }

    /** `[[1]] text [[2]] text` → map(1 to text, 2 to text). */
    private fun parseMarked(raw: String): Map<Int, String> {
        val result = LinkedHashMap<Int, String>()
        val regex = Regex("""\[\[\s*(\d+)\s*]]""")
        val matches = regex.findAll(raw).toList()
        matches.forEachIndexed { index, match ->
            val number = match.groupValues[1].toIntOrNull() ?: return@forEachIndexed
            val start = match.range.last + 1
            val end = matches.getOrNull(index + 1)?.range?.first ?: raw.length
            result[number] = raw.substring(start, end).trim()
        }
        return result
    }

    private fun isNetworkOrTemporaryError(message: String): Boolean {
        val m = message.lowercase()
        val hints = listOf(
            "connect", "timeout", "timed out", "reset", "closed", "network",
            "unreachable", "host", "dns", "502", "503", "504", "temporary", "overloaded",
        )
        return hints.any { m.contains(it) }
    }

    private fun isQuotaError(error: Throwable): Boolean {
        val message = (error.message ?: "").lowercase()
        val hints = listOf(
            "429", "quota", "rate limit", "rate-limit", "resource_exhausted",
            "resource exhausted", "insufficient", "credit", "billing", "exceeded",
            "too many requests",
        )
        return hints.any { message.contains(it) }
    }
}
