package com.citigen.reader.data.repository

import com.citigen.reader.reader.DocumentParserRegistry
import com.citigen.reader.reader.ReaderDocument
import com.citigen.reader.reader.TextExtractor
import com.citigen.reader.data.model.WholeBookTranslationOptions
import com.citigen.reader.data.translation.MyMemoryTranslationModule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

data class AiChapterContext(
    val title: String,
    val text: String,
)

class OcrLayerMissingException(message: String) : IllegalStateException(message)

class BookCompanionRepository(
    private val libraryRepository: LibraryRepository,
    private val parsers: DocumentParserRegistry,
    private val configProvider: () -> AiRoutingConfig,
    /** The module chosen in Settings -> Side-by-side translation. */
    private val translationModuleProvider: () -> TranslationModule = {
        TranslationModule.AUTOMATIC
    },
    /**
     * Whole-book translation through the module router. Used for MyMemory and Offline AI, and for Automatic when no chat engine is configured.
     */
    private val pageTranslator: (suspend (
        pages: List<Pair<String, String>>,
        sourceLanguage: String,
        targetLanguage: String,
        onProgress: (Int, Int) -> Unit,
    ) -> Result<String>)? = null,
) {

    fun activeEngine(): ActiveAiEngine = AiProviderRouter.resolveChatEngine(configProvider())

    suspend fun loadDocument(bookId: String): Result<ReaderDocument> = runCatching {
        withContext(Dispatchers.IO) { parseBookDocument(bookId) }
    }

    private suspend fun parseBookDocument(bookId: String): ReaderDocument {
        val book = libraryRepository.getBook(bookId) ?: error("Book not found.")
        val file = File(book.filePath)
        require(file.exists()) { "The imported book file is missing." }
        return parsers.get(book.format).parse(file, file.name)
    }

    /**
     * Extracts readable text across the entire book with real 1-based page/chapter labels.
     * Never starts OCR automatically; throws [OcrLayerMissingException] on scanned PDFs without an OCR layer.
     */
    suspend fun extractAllBookChunks(bookId: String): List<AiChapterContext> = withContext(Dispatchers.IO) {
        val document = parseBookDocument(bookId)
        val rawChunks = when (document) {
            is ReaderDocument.Textual -> document.chapters.map {
                AiChapterContext(it.title.ifBlank { "Section" }, cleanText(it.plainText))
            }

            is ReaderDocument.Epub -> {
                val texts = TextExtractor.extractEpubChapters(document)
                if (texts.all { it.isBlank() }) {
                    error("This EPUB has no readable text in its spine files.")
                }
                texts.mapIndexedNotNull { index, text ->
                    cleanText(text).takeIf { it.isNotBlank() }?.let {
                        AiChapterContext("Page ${index + 1}", it)
                    }
                }
            }

            is ReaderDocument.Pdf, is ReaderDocument.Djvu -> {
                val texts = (0 until document.pageCount).mapNotNull { page ->
                    TextExtractor.extractSearchText(document, page)
                        .trim()
                        .takeIf { it.isNotBlank() }
                        ?.let { AiChapterContext("Page ${page + 1}", cleanText(it)) }
                }
                val minExpected = (document.pageCount / 10).coerceAtLeast(2)
                if (texts.isEmpty() || (document.pageCount >= 20 && texts.size < minExpected)) {
                    throw OcrLayerMissingException(
                        if (texts.isEmpty()) "No selectable text yet. Open the book menu and build its OCR text layer to use the Reading Companion."
                        else "Only ${texts.size} of ${document.pageCount} pages have selectable text. Build the OCR text layer from the book menu to analyze the entire document.",
                    )
                }
                texts
            }

            is ReaderDocument.Comic -> {
                val texts = TextExtractor.extractOcrPages(document, document.pageCount.coerceAtMost(60))
                if (texts.isEmpty()) {
                    error("OCR found no readable text in this comic.")
                }
                texts.mapIndexedNotNull { index, text ->
                    cleanText(text).takeIf { it.isNotBlank() }?.let {
                        AiChapterContext("Page ${index + 1}", it)
                    }
                }
            }

            is ReaderDocument.Unsupported ->
                error("This book could not be parsed: ${document.reason}")
        }

        require(rawChunks.isNotEmpty()) { "This book has no readable text." }
        splitIntoChapters(rawChunks, budget = 2_400)
    }

    suspend fun askCompanion(
        bookId: String,
        bookTitle: String,
        bookAuthor: String?,
        currentPageZeroBased: Int,
        currentPageOnly: Boolean,
        question: String,
        selectedPassage: String? = null,
        includeWebSearch: Boolean = false,
        history: List<Pair<Boolean, String>> = emptyList(),
    ): Result<CompanionTurnOutput> = runCatching {
        val allChunks = extractAllBookChunks(bookId)
        val currentTitle = "Page ${currentPageZeroBased + 1}"

        val scopedChunks = if (currentPageOnly) {
            allChunks.filter { it.title.startsWith(currentTitle) }.ifEmpty { allChunks.take(1) }
        } else {
            allChunks
        }

        BookCompanionEngine.ask(
            bookTitle = bookTitle,
            bookAuthor = bookAuthor,
            allChunks = scopedChunks,
            currentPageTitle = currentTitle,
            question = question,
            selectedPassage = selectedPassage,
            includeWebSearch = includeWebSearch,
            history = history,
            config = configProvider(),
        ).getOrThrow()
    }

    /**
     * Map-Reduce Whole-Book Summarizer:
     * Groups the entire book (e.g. 300+ pages) into provider-sized batches, summarizes
     * each section with [Page X] citations, and merges them into a unified final summary.
     */
    suspend fun summarizeWholeBookMapReduce(
        bookId: String,
        bookTitle: String,
        bookAuthor: String?,
        onProgress: (status: String) -> Unit = {},
    ): Result<CompanionTurnOutput> = withContext(Dispatchers.IO) {
        try {
            val config = configProvider()
            val engine = AiProviderRouter.resolveChatEngine(config)
            val allChunks = extractAllBookChunks(bookId)
            val batchBudget = AiProviderRouter.mapBatchCharBudget(engine).coerceAtLeast(6_000)
            val interBatchDelay = AiProviderRouter.mapInterBatchDelayMs(engine)
            val batches = groupChunksIntoBatches(allChunks, batchBudget)
            val totalBatches = batches.size
            val authorTag = bookAuthor?.takeIf { it.isNotBlank() }?.let { " by $it" }.orEmpty()
            val uniquePages = allChunks.mapNotNull { extractPageNumber(it.title) }.distinct().size
            val coverageText = if (uniquePages > 0) "$uniquePages pages" else "${allChunks.size} sections"

            val finalSummary = if (totalBatches == 1) {
                onProgress("Reading the entire book in a single pass ($coverageText)…")
                val b = batches.first()
                val full = b.chunks.joinToString("\n\n") { "--- [${it.title}] ---\n${it.text}" }
                summarizeWithFallback(config, b.chunks, buildFullSummaryPrompt(bookTitle, authorTag, true), "Summarize the entire book (${b.rangeLabel}):\n\n$full", interBatchDelay, bookTitle, authorTag, true, onProgress)
            } else {
                val notes = ArrayList<String>(totalBatches)
                batches.forEachIndexed { idx, b ->
                    onProgress("Reading section ${idx + 1} of $totalBatches (${b.rangeLabel})…")
                    val txt = b.chunks.joinToString("\n\n") { "--- [${it.title}] ---\n${it.text}" }
                    val note = summarizeWithFallback(config, b.chunks, buildMapPrompt(bookTitle, authorTag, b.rangeLabel), "Extract complete notes for ${b.rangeLabel}:\n\n$txt", interBatchDelay, bookTitle, authorTag, false, onProgress)
                    notes += "### ${b.rangeLabel}\n$note"
                    if (idx < totalBatches - 1 && interBatchDelay > 0L) delay(interBatchDelay)
                }
                reduceNotesHierarchically(notes, config, batchBudget.coerceAtLeast(12_000), interBatchDelay, bookTitle, authorTag, onProgress)
            }
            val passWord = if (totalBatches == 1) "pass" else "passes"
            val footer = "\n\n---\n*Whole-book coverage: analyzed $coverageText across $totalBatches $passWord.*"
            val pageEvidence = allChunks
                .groupBy { extractPageNumber(it.title) ?: 1 }
                .map { (pageNum, chunksOnPage) ->
                    CitationEvidence.BookChunk(
                        pageNumber = pageNum,
                        title = "Page $pageNum",
                        excerpt = chunksOnPage.joinToString("\n\n") { it.text }.take(2_500),
                    )
                }
            val followUps = listOf(
                "What are the strongest criticisms or limitations of this book?",
                "Explain the key characters or figures mentioned in the book.",
                "Recommend 5 similar books to read next.",
            )
            Result.success(CompanionTurnOutput(finalSummary.trim() + footer, pageEvidence, followUps, engine))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private suspend fun summarizeWithFallback(
        config: AiRoutingConfig,
        chunks: List<AiChapterContext>,
        systemPrompt: String,
        userPrompt: String,
        interBatchDelay: Long,
        bookTitle: String,
        authorTag: String,
        isFinalSynthesis: Boolean,
        onProgress: (String) -> Unit,
    ): String {
        val direct = AiProviderRouter.generateCompletion(config, systemPrompt, userPrompt, maxTokens = 4096)
        if (direct.isSuccess) return direct.getOrThrow()
        if (chunks.sumOf { it.text.length } <= 12_000 || chunks.size <= 1) {
            throw direct.exceptionOrNull() ?: IllegalStateException("Batch summary failed.")
        }
        val subs = groupChunksIntoBatches(chunks, 12_000)
        val subNotes = ArrayList<String>(subs.size)
        subs.forEachIndexed { idx, sub ->
            onProgress("Retrying smaller section ${idx + 1}/${subs.size} (${sub.rangeLabel})…")
            val text = sub.chunks.joinToString("\n\n") { "--- [${it.title}] ---\n${it.text}" }
            val note = AiProviderRouter.generateCompletion(
                config, buildMapPrompt(bookTitle, authorTag, sub.rangeLabel),
                "Extract complete notes for ${sub.rangeLabel}:\n\n$text", maxTokens = 4096,
            ).getOrThrow()
            subNotes += "### ${sub.rangeLabel}\n$note"
            if (idx < subs.size - 1 && interBatchDelay > 0L) delay(interBatchDelay)
        }
        return if (isFinalSynthesis) {
            reduceNotesHierarchically(subNotes, config, 12_000, interBatchDelay, bookTitle, authorTag, onProgress)
        } else subNotes.joinToString("\n\n")
    }

    private suspend fun reduceNotesHierarchically(
        notes: List<String>,
        config: AiRoutingConfig,
        budget: Int,
        interBatchDelay: Long,
        bookTitle: String,
        authorTag: String,
        onProgress: (String) -> Unit,
    ): String {
        var current = notes
        var pass = 1
        val safeBudget = budget.coerceAtLeast(10_000)
        while (current.size > 1 && current.sumOf { it.length + 2 } > safeBudget) {
            pass++
            val merged = mutableListOf<String>()
            val group = mutableListOf<String>()
            var chars = 0
            var gIdx = 0
            suspend fun flush() {
                if (group.isEmpty()) return
                gIdx++; onProgress("Consolidating book notes (pass $pass, part $gIdx)…")
                val res = AiProviderRouter.generateCompletion(
                    config,
                    "Consolidate these section notes of \"$bookTitle\"$authorTag without losing major plot arcs, arguments, characters, or [Page X] citations.",
                    group.joinToString("\n\n"), maxTokens = 4096,
                ).getOrThrow()
                merged += res.trim(); group.clear(); chars = 0
                if (interBatchDelay > 0L) delay(interBatchDelay)
            }
            for (n in current) {
                if (group.isNotEmpty() && chars + n.length > safeBudget) flush()
                group += n; chars += n.length + 2
            }
            flush()
            if (merged.size >= current.size) break
            current = merged
        }
        onProgress("Synthesizing final whole-book summary…")
        val finalAttempt = AiProviderRouter.generateCompletion(
            config, buildFullSummaryPrompt(bookTitle, authorTag, false), current.joinToString("\n\n"), maxTokens = 4096,
        )
        if (finalAttempt.isSuccess) return finalAttempt.getOrThrow()
        if (current.size > 1 && safeBudget > 10_000) {
            return reduceNotesHierarchically(current, config, 10_000, interBatchDelay, bookTitle, authorTag, onProgress)
        }
        throw finalAttempt.exceptionOrNull() ?: IllegalStateException("Could not synthesize final summary.")
    }

    private fun buildMapPrompt(bookTitle: String, authorTag: String, rangeLabel: String): String =
        "You are summarizing a section of \"$bookTitle\"$authorTag ($rangeLabel). " +
            "Extract all core arguments, plot developments, turning points, key concepts, and major figures. " +
            "Cite exact pages inline like [Page 12]. Write dense, factual bullets (250–400 words). Do not invent anything outside the text."

    private fun buildFullSummaryPrompt(bookTitle: String, authorTag: String, singlePass: Boolean): String = buildString {
        appendLine("You are Citigen's AI Reading Companion.")
        val src = if (singlePass) "the full book text below" else "all section notes below"
        appendLine("Write a cohesive, comprehensive summary of the ENTIRE book \"$bookTitle\"$authorTag from opening to conclusion based on $src.")
        appendLine("Structure your response with:")
        appendLine("1. **Overview & Core Thesis** (1–2 paragraphs)")
        appendLine("2. **Complete Progression (Beginning → Middle → Ending)** (cover the full arc with inline [Page X] citations)")
        appendLine("3. **Key Themes, Arguments & Figures** (bulleted with [Page X] citations)")
        appendLine("4. **Key Takeaways**")
        appendLine("Preserve exact [Page X] citations and do not omit the ending or later chapters.")
    }

    suspend fun translateSelection(
        text: String,
        targetLanguageCode: String,
        targetLanguageName: String,
    ): Result<String> = AiProviderRouter.translateSmart(
        text = text,
        targetLanguageCode = targetLanguageCode,
        targetLanguageName = targetLanguageName,
        config = configProvider(),
    )

    /**
     * Whole-book translator. The chosen Side-by-side module decides who does
     * the work: a chat module (OpenRouter, Groq, Cloudflare, Gemini) uses the
     * batched path tuned to that provider's output budget, while MyMemory, Offline AI and a keyless Automatic run section by section through
     * the module router. Automatic prefers a chat module for long books.
     */
    suspend fun translateWholeDocument(
        bookId: String,
        targetLanguageCode: String,
        targetLanguageName: String,
        sourceLanguageCode: String = "",
        engineOverride: String = "",
        batchScale: Float = 1f,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> },
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val allChunks = extractAllBookChunks(bookId)
            require(allChunks.isNotEmpty()) { "This book has no readable text." }
            val config = configProvider()
            val selected = translationModuleProvider()
            val useMyMemory = engineOverride == WholeBookTranslationOptions.ENGINE_MY_MEMORY
            val overridden = runCatching { ActiveAiEngine.valueOf(engineOverride) }
                .getOrNull()
                ?.takeUnless { it == ActiveAiEngine.NONE }
            val engine = when {
                useMyMemory -> ActiveAiEngine.NONE
                overridden != null -> overridden
                else -> when (selected) {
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

            if (useMyMemory) {
                val module = MyMemoryTranslationModule()
                val out = StringBuilder()
                allChunks.forEachIndexed { index, chunk ->
                    onProgress(index + 1, allChunks.size)
                    val translated = module.translate(
                        text = chunk.text,
                        sourceLang = sourceLanguageCode.ifBlank { "auto" },
                        targetLang = targetLanguageCode,
                    ).getOrThrow()
                    out.appendLine("### [${chunk.title}]")
                    out.appendLine(translated.text.trim())
                    out.appendLine()
                }
                return@runCatching out.toString().trim()
            }

            if (engine == ActiveAiEngine.NONE) {
                val translator = pageTranslator ?: error(
                    "Add an OpenRouter, Groq, Cloudflare or Gemini key in Settings, " +
                        "or choose MyMemory or Offline AI in Side-by-side translation.",
                )
                return@runCatching translator(
                    allChunks.map { it.title to it.text },
                    sourceLanguageCode.ifBlank { "auto" },
                    targetLanguageName,
                    onProgress,
                ).getOrThrow()
            }

            // A forced engine keeps an explicit module honest while still
            // allowing the other configured keys to rescue a failed batch.
            val batchConfig = config.copy(preferredEngine = engine)
            val batchBudget = (AiProviderRouter.translationBatchCharBudget(engine) *
                batchScale.coerceIn(0.25f, 3f))
                .toInt()
                .coerceIn(400, 80_000)
            val interBatchDelay = AiProviderRouter.mapInterBatchDelayMs(engine)
            val batches = groupChunksIntoBatches(allChunks, batchBudget)
            val totalBatches = batches.size

            val systemPrompt = buildString {
                appendLine("You are a precise literary translator.")
                if (sourceLanguageCode.isNotBlank()) {
                    appendLine("The source text is in language code $sourceLanguageCode.")
                }
                appendLine("Translate the provided book section into $targetLanguageName ($targetLanguageCode).")
                appendLine("RULES:")
                appendLine("1. Preserve every [Page X] heading marker exactly as written (e.g., ### [Page 12]).")
                appendLine("2. Preserve paragraph breaks, lists, and tone faithfully.")
                appendLine("3. Output ONLY the translated text—no introductions, summaries, or commentary.")
            }

            val out = StringBuilder()

            batches.forEachIndexed { index, batch ->
                onProgress(index + 1, totalBatches)

                val batchPayload = batch.chunks.joinToString("\n\n") { chunk ->
                    "### [${chunk.title}]\n${chunk.text}"
                }

                val translatedBatch = AiProviderRouter.generateCompletion(
                    config = batchConfig,
                    systemPrompt = systemPrompt,
                    userMessage = "Translate ${batch.rangeLabel} into $targetLanguageName:\n\n$batchPayload",
                ).getOrThrow()

                out.appendLine(translatedBatch.trim())
                out.appendLine()

                if (index < totalBatches - 1 && interBatchDelay > 0L) {
                    delay(interBatchDelay)
                }
            }

            out.toString().trim()
        }
    }

    suspend fun exportWholeDocumentText(bookId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val book = libraryRepository.getBook(bookId) ?: error("Book not found.")
            val chunks = extractAllBookChunks(bookId)
            buildString {
                appendLine("# ${book.title}")
                appendLine()
                chunks.forEach { chunk ->
                    appendLine("## ${chunk.title}")
                    appendLine(chunk.text)
                    appendLine()
                }
            }.trim()
        }
    }

    private data class PageBatch(
        val rangeLabel: String,
        val chunks: List<AiChapterContext>,
    )

    private fun groupChunksIntoBatches(
        chunks: List<AiChapterContext>,
        maxCharsPerBatch: Int,
    ): List<PageBatch> {
        val batches = mutableListOf<PageBatch>()
        var current = mutableListOf<AiChapterContext>()
        var currentChars = 0

        fun flush() {
            if (current.isEmpty()) return
            val firstPage = extractPageNumber(current.first().title)
            val lastPage = extractPageNumber(current.last().title)
            val label = when {
                firstPage != null && lastPage != null && firstPage != lastPage -> "Pages $firstPage–$lastPage"
                firstPage != null -> "Page $firstPage"
                else -> current.first().title
            }
            batches += PageBatch(rangeLabel = label, chunks = current.toList())
            current = mutableListOf()
            currentChars = 0
        }

        for (chunk in chunks) {
            if (current.isNotEmpty() && currentChars + chunk.text.length > maxCharsPerBatch) {
                flush()
            }
            current += chunk
            currentChars += chunk.text.length
        }
        flush()
        return batches
    }

    private fun extractPageNumber(title: String): Int? =
        Regex("""(\d+)""").find(title)?.groupValues?.get(1)?.toIntOrNull()

    private fun splitIntoChapters(
        chapters: List<AiChapterContext>,
        budget: Int,
        maxParts: Int = 5_000,
    ): List<AiChapterContext> {
        val limit = budget.coerceAtLeast(1_500)
        val result = ArrayList<AiChapterContext>()
        chapters.forEach { chapter ->
            var remaining = chapter.text.trim()
            var part = 0
            while (remaining.isNotBlank() && result.size < maxParts) {
                if (remaining.length <= limit) {
                    result += if (part == 0) chapter.copy(text = remaining)
                    else AiChapterContext("${chapter.title} (part ${part + 1})", remaining)
                    break
                }
                var cut = limit
                val newline = remaining.lastIndexOf('\n', limit)
                if (newline > limit / 2) cut = newline
                val piece = remaining.substring(0, cut).trim()
                if (piece.isNotBlank()) {
                    result += if (part == 0) chapter.copy(text = piece)
                    else AiChapterContext("${chapter.title} (part ${part + 1})", piece)
                }
                remaining = remaining.substring(cut).trim()
                part++
            }
        }
        return result
    }

    private fun cleanText(text: String): String =
        text.replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
}
