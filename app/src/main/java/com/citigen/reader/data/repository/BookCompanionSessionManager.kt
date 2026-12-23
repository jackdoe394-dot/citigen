package com.citigen.reader.data.repository

import android.content.Context
import com.citigen.reader.data.model.WholeBookTranslationOptions
import com.citigen.reader.ui.CompanionChatMessage
import com.citigen.reader.viewmodel.BookCompanionUiState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.*
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class BookCompanionSessionManager(
    private val appContext: Context,
    private val repository: BookCompanionRepository,
    private val aiSettingsStore: AiSettingsStore,
    private val settingsRepository: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val states = ConcurrentHashMap<String, MutableStateFlow<BookCompanionUiState>>()
    private val activeTasks = AtomicInteger(0)
    private val storeDir = File(appContext.filesDir, "companion_chats").apply { mkdirs() }

    private fun chatFile(bookId: String): File =
        File(storeDir, bookId.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".json")

    private fun saveMessages(bookId: String, msgs: List<CompanionChatMessage>) {
        val snap = msgs.toList()
        scope.launch(Dispatchers.IO) {
            runCatching {
                val f = chatFile(bookId)
                if (snap.isEmpty()) { f.delete(); return@runCatching }
                val arr = JSONArray()
                snap.forEach { m ->
                    val evArr = JSONArray()
                    m.evidence.forEach { ev ->
                        when (ev) {
                            is CitationEvidence.BookChunk -> evArr.put(JSONObject().put("t", "b").put("p", ev.pageNumber).put("ti", ev.title).put("ex", ev.excerpt))
                            is CitationEvidence.WebHit -> evArr.put(JSONObject().put("t", "w").put("i", ev.index).put("ti", ev.title).put("u", ev.url).put("sn", ev.snippet))
                        }
                    }
                    arr.put(JSONObject().put("id", m.id).put("u", m.isUser).put("tx", m.text).put("ev", evArr).put("fu", JSONArray(m.followUps)))
                }
                val tmp = File(storeDir, f.name + ".tmp")
                tmp.writeText(arr.toString())
                tmp.renameTo(f)
            }
        }
    }

    private fun loadMessages(bookId: String): List<CompanionChatMessage> = runCatching {
        val f = chatFile(bookId); if (!f.isFile) return emptyList()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).mapNotNull { idx ->
            val o = arr.optJSONObject(idx) ?: return@mapNotNull null
            val evArr = o.optJSONArray("ev")
            val evs = if (evArr != null) (0 until evArr.length()).mapNotNull { j ->
                val e = evArr.optJSONObject(j) ?: return@mapNotNull null
                when (e.optString("t")) {
                    "b" -> CitationEvidence.BookChunk(e.optInt("p", 1), e.optString("ti"), e.optString("ex"))
                    "w" -> CitationEvidence.WebHit(e.optInt("i", 1), e.optString("ti"), e.optString("u"), e.optString("sn"))
                    else -> null
                }
            } else emptyList()
            val fuArr = o.optJSONArray("fu")
            val fus = if (fuArr != null) (0 until fuArr.length()).mapNotNull { j -> fuArr.optString(j).takeIf { it.isNotBlank() } } else emptyList()
            CompanionChatMessage(o.optString("id", UUID.randomUUID().toString()), o.optBoolean("u"), o.optString("tx"), evs, fus)
        }
    }.getOrDefault(emptyList())

    private fun mergedConfig(): AiRoutingConfig {
        val s = settingsRepository.settings.value
        return mergeRoutingConfig(s.ai, s.translation, aiSettingsStore.currentConfig())
    }

    private fun isAutoMode(): Boolean = aiSettingsStore.currentConfig().preferredEngine == null

    private fun configuredEngines(): List<ActiveAiEngine> {
        val c = mergedConfig()
        return ActiveAiEngine.entries.filter { e ->
            e != ActiveAiEngine.NONE && when (e) {
                ActiveAiEngine.GEMINI -> c.geminiApiKey.isNotBlank()
                ActiveAiEngine.OPENROUTER -> c.openRouterApiKey.isNotBlank()
                ActiveAiEngine.GROQ -> c.groqApiKey.isNotBlank()
                ActiveAiEngine.CLOUDFLARE -> c.cloudflareAccountId.isNotBlank() && c.cloudflareApiToken.isNotBlank()
                ActiveAiEngine.NVIDIA_NIM -> c.nvidiaApiKey.isNotBlank()
                ActiveAiEngine.KILO_FREE -> c.kiloFallbackEnabled
                ActiveAiEngine.TINY_MODEL -> c.localModelPath.isNotBlank() && File(c.localModelPath).isFile
                ActiveAiEngine.NONE -> false
            }
        }
    }

    fun stateFlowFor(bookId: String): StateFlow<BookCompanionUiState> =
        states.computeIfAbsent(bookId) {
            MutableStateFlow(
                BookCompanionUiState(
                    bookId = bookId,
                    activeEngine = repository.activeEngine(),
                    isAutoEngine = isAutoMode(),
                    availableEngines = configuredEngines(),
                    messages = loadMessages(bookId),
                ),
            )
        }.asStateFlow()

    private fun flow(bookId: String): MutableStateFlow<BookCompanionUiState> {
        stateFlowFor(bookId)
        return states[bookId]!!
    }

    fun openForBook(bookId: String, title: String, author: String?, page: Int, passage: String?) {
        flow(bookId).update { st ->
            st.copy(
                bookId = bookId,
                bookTitle = title.ifBlank { st.bookTitle },
                bookAuthor = author ?: st.bookAuthor,
                currentPageZeroBased = page,
                activeEngine = repository.activeEngine(),
                isAutoEngine = isAutoMode(),
                availableEngines = configuredEngines(),
                attachedPassage = passage?.trim()?.takeIf { it.isNotBlank() } ?: st.attachedPassage,
                ocrMissingMessage = null,
            )
        }
    }

    fun selectEngine(engine: ActiveAiEngine?) {
        aiSettingsStore.update { it.copy(preferredEngine = engine) }
        val active = repository.activeEngine()
        val auto = engine == null
        val avail = configuredEngines()
        states.values.forEach { f -> f.update { it.copy(activeEngine = active, isAutoEngine = auto, availableEngines = avail) } }
    }

    fun toggleWebSearch(bookId: String, enabled: Boolean) = flow(bookId).update { it.copy(useWebSearch = enabled) }
    fun togglePageScope(bookId: String, pageOnly: Boolean) = flow(bookId).update { it.copy(currentPageOnly = pageOnly) }
    fun clearPassage(bookId: String) = flow(bookId).update { it.copy(attachedPassage = null) }
    fun clearExportedText(bookId: String) = flow(bookId).update { it.copy(exportedText = null) }
    fun dismissError(bookId: String) = flow(bookId).update { it.copy(errorMessage = null, ocrMissingMessage = null) }

    fun clearConversation(bookId: String) {
        flow(bookId).update { it.copy(messages = emptyList(), attachedPassage = null, errorMessage = null, ocrMissingMessage = null) }
        saveMessages(bookId, emptyList())
    }

    private fun launchPersistentTask(bookId: String, notifTitle: String, initialStatus: String, block: suspend ((String) -> Unit) -> Unit) {
        scope.launch {
            val prevCount = flow(bookId).value.messages.size
            val prevExport = flow(bookId).value.exportedText
            activeTasks.incrementAndGet()
            CompanionTaskForegroundService.startOrUpdate(appContext, notifTitle, initialStatus, bookId)
            try {
                block { status ->
                    flow(bookId).update { it.copy(batchProgress = status) }
                    CompanionTaskForegroundService.startOrUpdate(appContext, notifTitle, status, bookId)
                }
            } catch (ce: CancellationException) {
                flow(bookId).update { it.copy(isThinking = false, batchProgress = null) }
                throw ce
            } catch (e: Throwable) {
                applyFailure(bookId, e, "Could not complete request.")
            } finally {
                val after = flow(bookId).value
                when {
                    after.messages.size > prevCount && !after.messages.last().isUser ->
                        CompanionTaskForegroundService.notifyComplete(appContext, bookId, "$notifTitle — Reply ready", after.messages.last().text.replace(Regex("\\s+"), " ").take(120))
                    after.exportedText != null && after.exportedText != prevExport ->
                        CompanionTaskForegroundService.notifyComplete(appContext, bookId, "$notifTitle — Ready", "Tap to view your result.")
                    after.errorMessage != null || after.ocrMissingMessage != null ->
                        CompanionTaskForegroundService.notifyComplete(appContext, bookId, "$notifTitle — Needs attention", (after.errorMessage ?: after.ocrMissingMessage).orEmpty().take(120))
                }
                if (activeTasks.decrementAndGet() <= 0) { activeTasks.set(0); CompanionTaskForegroundService.stop(appContext) }
            }
        }
    }

    private fun applyFailure(bookId: String, err: Throwable, fallback: String, rollbackMsgId: String? = null) {
        flow(bookId).update { st ->
            val msgs = if (err is OcrLayerMissingException && rollbackMsgId != null) st.messages.filterNot { it.id == rollbackMsgId } else st.messages
            if (err is OcrLayerMissingException) st.copy(messages = msgs, isThinking = false, batchProgress = null, ocrMissingMessage = err.message ?: fallback, errorMessage = null)
            else st.copy(isThinking = false, batchProgress = null, errorMessage = err.message ?: fallback)
        }
        if (err is OcrLayerMissingException && rollbackMsgId != null) saveMessages(bookId, flow(bookId).value.messages)
    }

    fun sendMessage(bookId: String, rawQuestion: String) {
        val q = rawQuestion.trim()
        val st = flow(bookId).value
        if (q.isEmpty() || st.isThinking || st.bookId.isBlank() || st.ocrMissingMessage != null) return

        val narrow = Regex("""\b(page|pages|pagina|pagini|chapter|capitol\w*|paragraph|paragraf\w*|section|secțiun\w*|sectiun\w*|quote|passage|pasaj\w*)\b""", RegexOption.IGNORE_CASE).containsMatchIn(q)
        val asksSum = Regex("""(\bsummar(y|ize|ise|izing)\b|\brezuma\w*\b|\brezumă\w*\b|\bwhat\s+is\s+(this|the)\s+(book|document|novel|work)\s+about\b|\bdespre\s+ce\s+(este|e)\s+(cartea|documentul)\b|\bfull\s+overview\b)""", RegexOption.IGNORE_CASE).containsMatchIn(q)
        if (!st.currentPageOnly && st.attachedPassage == null && asksSum && !narrow) {
            runWholeBookMapReduceSummary(bookId, q); return
        }

        val passage = st.attachedPassage
        val userMsg = CompanionChatMessage(UUID.randomUUID().toString(), true,
            if (passage != null) "\"${passage.take(120)}${if (passage.length > 120) "…" else ""}\"\n\n$q" else q)
        val history = st.messages.map { it.isUser to it.text }
        flow(bookId).update { it.copy(messages = it.messages + userMsg, attachedPassage = null, isThinking = true, errorMessage = null, ocrMissingMessage = null) }
        saveMessages(bookId, flow(bookId).value.messages)

        launchPersistentTask(bookId, st.bookTitle.ifBlank { "Reading Companion" }, "Answering your question…") {
            repository.askCompanion(st.bookId, st.bookTitle, st.bookAuthor, st.currentPageZeroBased, st.currentPageOnly, q, passage, st.useWebSearch, history).fold(
                onSuccess = { out ->
                    val aiMsg = CompanionChatMessage(UUID.randomUUID().toString(), false, out.answer, out.evidence, out.followUpQuestions)
                    flow(bookId).update { it.copy(isThinking = false, batchProgress = null, activeEngine = out.usedEngine, messages = it.messages + aiMsg) }
                    saveMessages(bookId, flow(bookId).value.messages)
                },
                onFailure = { applyFailure(bookId, it, "Could not get a response.", rollbackMsgId = userMsg.id) },
            )
        }
    }

    fun runWholeBookMapReduceSummary(bookId: String, displayPrompt: String = "Summarize the entire book.") {
        val st = flow(bookId).value
        if (st.isThinking || st.bookId.isBlank() || st.ocrMissingMessage != null) return
        val userMsg = CompanionChatMessage(UUID.randomUUID().toString(), true, displayPrompt)
        flow(bookId).update { it.copy(messages = it.messages + userMsg, attachedPassage = null, isThinking = true, batchProgress = "Scanning all pages…", errorMessage = null, ocrMissingMessage = null) }
        saveMessages(bookId, flow(bookId).value.messages)

        launchPersistentTask(bookId, "Summarizing: ${st.bookTitle}", "Scanning all pages…") { updateStatus ->
            repository.summarizeWholeBookMapReduce(st.bookId, st.bookTitle, st.bookAuthor, onProgress = updateStatus).fold(
                onSuccess = { out ->
                    val aiMsg = CompanionChatMessage(UUID.randomUUID().toString(), false, out.answer, out.evidence, out.followUpQuestions)
                    flow(bookId).update { it.copy(isThinking = false, batchProgress = null, activeEngine = out.usedEngine, messages = it.messages + aiMsg) }
                    saveMessages(bookId, flow(bookId).value.messages)
                },
                onFailure = { applyFailure(bookId, it, "Could not summarize the book.", rollbackMsgId = userMsg.id) },
            )
        }
    }

    fun translateSelectionNow(bookId: String, targetCode: String, targetName: String) {
        val st = flow(bookId).value
        val passage = st.attachedPassage?.takeIf { it.isNotBlank() } ?: return
        if (st.isThinking) return
        val userMsg = CompanionChatMessage(UUID.randomUUID().toString(), true,
            "Translate selection to $targetName:\n\"${passage.take(140)}${if (passage.length > 140) "…" else ""}\"")
        flow(bookId).update { it.copy(messages = it.messages + userMsg, attachedPassage = null, isThinking = true, errorMessage = null) }
        saveMessages(bookId, flow(bookId).value.messages)

        launchPersistentTask(bookId, "Translating selection", "Translating to $targetName…") {
            repository.translateSelection(passage, targetCode, targetName).fold(
                onSuccess = { tr ->
                    val aiMsg = CompanionChatMessage(UUID.randomUUID().toString(), false, tr)
                    flow(bookId).update { it.copy(isThinking = false, batchProgress = null, messages = it.messages + aiMsg) }
                    saveMessages(bookId, flow(bookId).value.messages)
                },
                onFailure = { applyFailure(bookId, it, "Translation failed.") },
            )
        }
    }

    fun translateWholeBook(bookId: String, options: WholeBookTranslationOptions) {
        val st = flow(bookId).value
        if (st.bookId.isBlank() || st.isThinking) return
        flow(bookId).update { it.copy(isThinking = true, batchProgress = "Preparing book…", errorMessage = null) }
        launchPersistentTask(bookId, "Translating: ${st.bookTitle}", "Preparing book…") { updateStatus ->
            repository.translateWholeDocument(
                bookId, options.targetLanguageCode, options.targetLanguageName,
                options.sourceLanguageCode, options.engineOverride, options.batchScale,
                onProgress = { cur, tot -> updateStatus("Translating batch $cur of $tot…") },
            ).fold(
                onSuccess = { full -> flow(bookId).update { it.copy(isThinking = false, batchProgress = null, exportedText = full) } },
                onFailure = { applyFailure(bookId, it, "Whole-book translation failed.") },
            )
        }
    }

    fun exportWholeBookText(bookId: String) {
        val st = flow(bookId).value
        if (st.bookId.isBlank() || st.isThinking) return
        flow(bookId).update { it.copy(isThinking = true, batchProgress = "Extracting book text…", errorMessage = null) }
        launchPersistentTask(bookId, "Exporting: ${st.bookTitle}", "Extracting book text…") {
            repository.exportWholeDocumentText(bookId).fold(
                onSuccess = { text -> flow(bookId).update { it.copy(isThinking = false, batchProgress = null, exportedText = text) } },
                onFailure = { applyFailure(bookId, it, "Could not export text.") },
            )
        }
    }
}
