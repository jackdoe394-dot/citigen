package com.citigen.reader.data.repository

import com.citigen.reader.data.scientific.WebSearchBridge
import org.json.JSONObject
import kotlin.math.ln

sealed interface CitationEvidence {
    val badgeText: String

    data class BookChunk(
        val pageNumber: Int,
        val title: String,
        val excerpt: String,
    ) : CitationEvidence {
        override val badgeText: String = "[$title]"
    }

    data class WebHit(
        val index: Int,
        val title: String,
        val url: String,
        val snippet: String,
    ) : CitationEvidence {
        override val badgeText: String = "[Web $index]"
    }
}

data class CompanionTurnOutput(
    val answer: String,
    val evidence: List<CitationEvidence>,
    val followUpQuestions: List<String>,
    val usedEngine: ActiveAiEngine,
)

object BookCompanionEngine {

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "what", "who",
        "how", "about", "into", "were", "have", "been", "their", "which",
    )

    suspend fun ask(
        bookTitle: String,
        bookAuthor: String?,
        allChunks: List<AiChapterContext>,
        currentPageTitle: String,
        question: String,
        selectedPassage: String? = null,
        includeWebSearch: Boolean = false,
        history: List<Pair<Boolean, String>> = emptyList(),
        config: AiRoutingConfig,
    ): Result<CompanionTurnOutput> {
        val engine = AiProviderRouter.resolveChatEngine(config)

        // 1. PaperQA2-style full-book BM25 evidence retrieval
        val maxChunks = if (engine == ActiveAiEngine.GEMINI || engine == ActiveAiEngine.OPENROUTER) 12 else 7
        val rankedChunks = retrieveEvidenceBm25(
            chunks = allChunks,
            query = listOfNotNull(question, selectedPassage).joinToString(" "),
            currentTitle = currentPageTitle,
            topK = maxChunks,
        )

        val bookEvidence = rankedChunks.mapIndexed { idx, ch ->
            val pageNum = Regex("""(\d+)""").find(ch.title)?.groupValues?.get(1)?.toIntOrNull() ?: (idx + 1)
            CitationEvidence.BookChunk(
                pageNumber = pageNum,
                title = ch.title,
                excerpt = ch.text.trim(),
            )
        }

        // 2. Perplexica-style live web retrieval when "+ Web" is active
        val webEvidence = if (includeWebSearch) {
            fetchWebEvidence(bookTitle, bookAuthor, question)
        } else {
            emptyList()
        }

        // 3. Synthesize grounded response + 3 follow-up chips
        val systemPrompt = buildHybridPrompt(
            bookTitle = bookTitle,
            bookAuthor = bookAuthor,
            bookEvidence = bookEvidence,
            webEvidence = webEvidence,
            selectedPassage = selectedPassage,
        )

        val rawResponse = AiProviderRouter.generateCompletion(
            config = config,
            systemPrompt = systemPrompt,
            userMessage = question,
            history = history,
        ).getOrElse { return Result.failure(it) }

        val (answer, followUps) = parseStructuredReply(rawResponse)
        return Result.success(
            CompanionTurnOutput(
                answer = answer,
                evidence = bookEvidence + webEvidence,
                followUpQuestions = followUps,
                usedEngine = engine,
            ),
        )
    }

    private fun retrieveEvidenceBm25(
        chunks: List<AiChapterContext>,
        query: String,
        currentTitle: String,
        topK: Int,
    ): List<AiChapterContext> {
        if (chunks.isEmpty()) return emptyList()
        val terms = query.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .distinct()

        if (terms.isEmpty()) return chunks.take(topK)

        val tokenized = chunks.map { ch ->
            ch.text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }
        }
        val avgLen = tokenized.map { it.size }.average().coerceAtLeast(1.0)
        val n = chunks.size.toDouble()
        val df = terms.associateWith { t -> tokenized.count { t in it } }

        return chunks.indices.map { idx ->
            val words = tokenized[idx]
            val docLen = words.size.toDouble().coerceAtLeast(1.0)
            var score = 0.0
            for (term in terms) {
                val tf = words.count { it == term }.toDouble()
                if (tf <= 0.0) continue
                val termDf = df[term] ?: 0
                val idf = ln(1.0 + (n - termDf + 0.5) / (termDf + 0.5))
                score += idf * ((tf * 2.5) / (tf + 1.5 * (0.25 + 0.75 * (docLen / avgLen))))
            }
            if (chunks[idx].title.equals(currentTitle, ignoreCase = true)) score += 2.0
            score to idx
        }
            .sortedByDescending { it.first }
            .take(topK)
            .map { chunks[it.second] }
    }

    private suspend fun fetchWebEvidence(
        bookTitle: String,
        bookAuthor: String?,
        question: String,
    ): List<CitationEvidence.WebHit> {
        val scopedQuery = buildString {
            append("\"").append(bookTitle.take(60)).append("\" ")
            if (!bookAuthor.isNullOrBlank()) append(bookAuthor.take(40)).append(" ")
            append(question.take(100))
        }.trim()

        val articles = runCatching {
            WebSearchBridge.searchFreeQuery(scopedQuery, limit = 4)
        }.getOrDefault(emptyList())

        return articles.mapIndexedNotNull { idx, article ->
            val url = article.landingUrl ?: return@mapIndexedNotNull null
            CitationEvidence.WebHit(
                index = idx + 1,
                title = article.title,
                url = url,
                snippet = article.abstractText?.take(350).orEmpty(),
            )
        }
    }

    private fun buildHybridPrompt(
        bookTitle: String,
        bookAuthor: String?,
        bookEvidence: List<CitationEvidence.BookChunk>,
        webEvidence: List<CitationEvidence.WebHit>,
        selectedPassage: String?,
    ): String = buildString {
        appendLine("You are Citigen's interactive AI Reading Companion.")
        appendLine("Book: \"$bookTitle\"" + (bookAuthor?.let { " by $it" } ?: ""))
        appendLine()
        appendLine("STRICT GROUNDING & CITATION RULES:")
        appendLine("1. Every claim about the book's plot, arguments, characters, or quotes MUST be backed by BOOK EVIDENCE below and cited inline as [Page X] (matching the exact bracketed label).")
        appendLine("2. If BOOK EVIDENCE does not contain the answer to an in-book question, state clearly that it was not found in the retrieved pages instead of guessing.")
        if (webEvidence.isNotEmpty()) {
            appendLine("3. When using external facts from WEB EVIDENCE below, cite them inline as [Web 1], [Web 2], etc.")
        } else {
            appendLine("3. For author biography, historical context, or similar book recommendations, you may use general knowledge—briefly note when drawing from outside the book.")
        }
        appendLine()
        appendLine("OUTPUT FORMAT:")
        appendLine("Respond with valid JSON ONLY (no markdown fences) in this exact shape:")
        appendLine("""{"answer": "Your markdown answer with [Page X] and [Web N] citations...", "follow_ups": ["Follow-up question 1?", "Follow-up question 2?", "Follow-up question 3?"]}""")

        if (!selectedPassage.isNullOrBlank()) {
            appendLine()
            appendLine("HIGHLIGHTED PASSAGE:")
            appendLine("\"\"\"$selectedPassage\"\"\"")
        }

        if (bookEvidence.isNotEmpty()) {
            appendLine()
            appendLine("BOOK EVIDENCE:")
            bookEvidence.forEach { chunk ->
                appendLine("--- [${chunk.title}] ---")
                appendLine(chunk.excerpt.take(2_500))
            }
        }

        if (webEvidence.isNotEmpty()) {
            appendLine()
            appendLine("WEB EVIDENCE:")
            webEvidence.forEach { hit ->
                appendLine("[Web ${hit.index}]${hit.title} (${hit.url}):${hit.snippet}")
            }
        }
    }

    private fun parseStructuredReply(raw: String): Pair<String, List<String>> {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        return runCatching {
            val obj = JSONObject(cleaned)
            val answer = obj.getString("answer").trim()
            val arr = obj.optJSONArray("follow_ups")
            val followUps = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optString(i)?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }.take(3)
            answer to followUps
        }.getOrElse {
            cleaned to emptyList()
        }
    }
}
