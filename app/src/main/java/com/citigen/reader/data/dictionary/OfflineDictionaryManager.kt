package com.citigen.reader.data.dictionary

import android.content.Context
import com.citigen.reader.data.publicbooks.PublicBookHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Installs offline dictionary archives under filesDir/dictionaries and serves
 * lookups from a normalised, sorted TSV index. Archives are never trusted:
 * entries are size-limited and checked for path traversal before extraction.
 */
class OfflineDictionaryManager(context: Context) {
    private val root = File(context.applicationContext.filesDir, "dictionaries")
    private val downloadsDir = File(root, "downloads")
    private val extractedDir = File(root, "extracted")
    private val entriesDir = File(root, "entries")
    private val metadataFile = File(root, METADATA_NAME)

    private val _installed = MutableStateFlow(emptyList<InstalledDictionary>())
    val installed: StateFlow<List<InstalledDictionary>> = _installed.asStateFlow()

    private val _progress = MutableStateFlow<DictionaryInstallProgress?>(null)
    val progress: StateFlow<DictionaryInstallProgress?> = _progress.asStateFlow()

    private val _busyIds = MutableStateFlow<Set<String>>(emptySet())
    val busyIds: StateFlow<Set<String>> = _busyIds.asStateFlow()

    init {
        listOf(root, downloadsDir, extractedDir, entriesDir).forEach { it.mkdirs() }
        _installed.value = readMetadata()
    }

    fun isInstalled(id: String): Boolean = _installed.value.any { it.id.equals(id, ignoreCase = true) }

    /** Files that are sufficient to reinstall dictionaries from a local backup. */
    fun backupFiles(): List<Pair<String, File>> = buildList {
        if (metadataFile.isFile) add(METADATA_NAME to metadataFile)
        entriesDir.listFiles().orEmpty().forEach { directory ->
            if (!directory.isDirectory) return@forEach
            val id = directory.name
            if (id.isBlank() || id != safeName(id)) return@forEach
            val index = File(directory, INDEX_NAME)
            if (index.isFile) add("entries/$id/$INDEX_NAME" to index)
        }
    }

    /** Restores backed-up dictionary indexes and metadata into this install. */
    fun restoreBackupFiles(stagedRoot: File) {
        val staged = File(stagedRoot, "dictionaries")
        if (staged.isDirectory) {
            val stagedInstalled = File(staged, METADATA_NAME)
                .takeIf { it.isFile }
                ?.let { readMetadata(it, File(staged, "entries")) }
                .orEmpty()
            val merged = readMetadata().associateBy { it.id }.toMutableMap()
            stagedInstalled.forEach { merged[it.id] = it }

            staged.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = file.relativeTo(staged).path.replace(File.separatorChar, '/')
                if (!isSafeBackupRelative(relative)) return@forEach
                val target = File(root, relative)
                target.parentFile?.mkdirs()
                if (relative == METADATA_NAME &&
                    runCatching { JSONArray(file.readText(StandardCharsets.UTF_8)) }.isFailure
                ) return@forEach
                file.copyTo(target, overwrite = true)
            }
            writeMetadata(merged.values.toList())
        }
        _installed.value = readMetadata()
    }

    private fun isSafeBackupRelative(relative: String): Boolean {
        val value = relative.replace('\\', '/').trimStart('/')
        if (value.isBlank() || value.contains("..")) return false
        if (value == METADATA_NAME) return true
        val parts = value.split('/')
        return parts.size == 3 &&
            parts[0] == "entries" &&
            parts[2] == INDEX_NAME &&
            parts[1].isNotBlank() &&
            parts[1] == safeName(parts[1])
    }

    /** Stable id derived from a custom archive URL, used for its install folder. */
    fun suggestId(url: String): String {
        val segment = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        val base = listOf(".tar.xz", ".tar.gz", ".dict.dz", ".zip", ".tgz")
            .firstOrNull { segment.endsWith(it, ignoreCase = true) }
            ?.let { segment.dropLast(it.length) }
            ?: segment
        return safeName(base)
    }

    suspend fun install(entry: OfflineDictionaryCatalogEntry): Result<InstalledDictionary> =
        installFromUrl(
            id = entry.id,
            label = entry.label,
            source = entry.source,
            url = entry.url,
            preferredFormat = entry.archiveFormat,
            maximumEntries = entry.maximumEntries,
        )

    suspend fun installFromUrl(
        id: String,
        label: String,
        source: String,
        url: String,
        preferredFormat: DictionaryArchiveFormat = DictionaryArchiveFormat.UNKNOWN,
        maximumEntries: Int = OfflineDictionaryCatalogEntry.DEFAULT_MAX_ENTRIES,
    ): Result<InstalledDictionary> = withContext(Dispatchers.IO) {
        val safeId = safeName(id)
        if (safeId != id) return@withContext Result.failure(IllegalArgumentException("Invalid dictionary id"))
        if (preferredFormat == DictionaryArchiveFormat.DEXONLINE_XML) {
            return@withContext installDexonline(safeId, label, source, url, maximumEntries)
        }
        val archive = File(downloadsDir, "$safeId.${url.archiveExtension()}")
        val tempDir = File(extractedDir, "$safeId.tmp")
        val finalIndexDir = File(entriesDir, safeId)
        val tempIndexDir = File(entriesDir, "$safeId.tmp")
        _busyIds.update { it + safeId }
        _progress.value = DictionaryInstallProgress(safeId, label, "Downloading dictionary", 0f)
        try {
            deleteRecursively(tempDir)
            deleteRecursively(tempIndexDir)
            tempDir.mkdirs()

            PublicBookHttp.download(url, archive) { fraction ->
                _progress.value = DictionaryInstallProgress(
                    safeId, label, "Downloading dictionary", (fraction * 0.50f).coerceIn(0f, 1f),
                )
            }
            _progress.value = DictionaryInstallProgress(safeId, label, "Extracting dictionary", 0.55f)
            extractArchive(archive, tempDir)

            _progress.value = DictionaryInstallProgress(safeId, label, "Building offline index", 0.72f)
            val format = if (preferredFormat == DictionaryArchiveFormat.UNKNOWN) {
                detectFormat(tempDir)
            } else {
                preferredFormat
            }
            val entries = parseEntries(tempDir, format, maximumEntries)
            if (entries.isEmpty()) error("No dictionary entries were found in this archive")

            tempIndexDir.mkdirs()
            val indexFile = File(tempIndexDir, INDEX_NAME)
            writeIndex(indexFile, entries)
            val installed = InstalledDictionary(
                id = safeId,
                label = label.ifBlank { safeId },
                source = source.ifBlank { "Custom" },
                entryCount = entries.size,
                sizeBytes = directorySize(tempIndexDir),
                format = format,
                installedAt = System.currentTimeMillis(),
            )

            _progress.value = DictionaryInstallProgress(safeId, installed.label, "Saving dictionary", 0.93f)
            deleteRecursively(finalIndexDir)
            if (!tempIndexDir.renameTo(finalIndexDir)) error("Could not save the dictionary index")
            upsertMetadata(installed)
            _installed.value = readMetadata()
            _progress.value = DictionaryInstallProgress(safeId, installed.label, "Installed", 1f)
            Result.success(installed)
        } catch (error: Throwable) {
            coroutineContext.ensureActive()
            deleteRecursively(tempIndexDir)
            Result.failure(error)
        } finally {
            deleteRecursively(tempDir)
            _busyIds.update { it - safeId }
        }
    }

    /** dexonline publishes a live XML manifest instead of one bundled archive. */
    private suspend fun installDexonline(
        safeId: String,
        label: String,
        source: String,
        manifestUrl: String,
        maximumEntries: Int,
    ): Result<InstalledDictionary> {
        val tempDir = File(extractedDir, "$safeId.tmp")
        val tempIndexDir = File(entriesDir, "$safeId.tmp")
        val finalIndexDir = File(entriesDir, safeId)
        _busyIds.update { it + safeId }
        _progress.value = DictionaryInstallProgress(safeId, label, "Downloading dictionary", 0f)
        return try {
            deleteRecursively(tempDir)
            deleteRecursively(tempIndexDir)
            tempDir.mkdirs()

            val manifest = PublicBookHttp.get(manifestUrl)
            val components = dexonlineComponents(manifest)
            val downloads = listOf(
                "entries" to components.entries,
                "definitions" to components.definitions,
                "edm" to components.entryDefinitionMap,
            )
            val componentFiles = mutableMapOf<String, File>()
            downloads.forEachIndexed { index, (name, componentUrl) ->
                coroutineContext.ensureActive()
                val target = File(tempDir, "$safeId-$name.xml.gz")
                PublicBookHttp.download(componentUrl, target) { fraction ->
                    val overall = ((index + fraction) / downloads.size) * 0.50f
                    _progress.value = DictionaryInstallProgress(
                        safeId, label, "Downloading dictionary", overall.coerceIn(0f, 1f),
                    )
                }
                componentFiles[name] = target
            }

            coroutineContext.ensureActive()
            _progress.value = DictionaryInstallProgress(safeId, label, "Building offline index", 0.56f)
            val entryKeys = parseDexEntryHeadwords(componentFiles.getValue("entries"), maximumEntries)
            coroutineContext.ensureActive()
            _progress.value = DictionaryInstallProgress(safeId, label, "Building offline index", 0.68f)
            val definitionToKeys = parseDexDefinitionToKeys(
                edmFile = componentFiles.getValue("edm"),
                entryKeys = entryKeys,
            )
            coroutineContext.ensureActive()
            _progress.value = DictionaryInstallProgress(safeId, label, "Building offline index", 0.78f)
            val entries = streamDexDefinitions(
                definitionsFile = componentFiles.getValue("definitions"),
                definitionToKeys = definitionToKeys,
                maximumEntries = maximumEntries,
            )
            if (entries.isEmpty()) error("No dexonline entries were found")

            tempIndexDir.mkdirs()
            writeIndex(File(tempIndexDir, INDEX_NAME), entries)
            val installed = InstalledDictionary(
                id = safeId,
                label = label.ifBlank { safeId },
                source = source.ifBlank { "dexonline" },
                entryCount = entries.size,
                sizeBytes = directorySize(tempIndexDir),
                format = DictionaryArchiveFormat.DEXONLINE_XML,
                installedAt = System.currentTimeMillis(),
            )

            _progress.value = DictionaryInstallProgress(safeId, installed.label, "Saving dictionary", 0.93f)
            deleteRecursively(finalIndexDir)
            if (!tempIndexDir.renameTo(finalIndexDir)) error("Could not save the dictionary index")
            upsertMetadata(installed)
            _installed.value = readMetadata()
            _progress.value = DictionaryInstallProgress(safeId, installed.label, "Installed", 1f)
            Result.success(installed)
        } catch (error: Throwable) {
            coroutineContext.ensureActive()
            deleteRecursively(tempIndexDir)
            Result.failure(error)
        } finally {
            deleteRecursively(tempDir)
            _busyIds.update { it - safeId }
        }
    }

    suspend fun remove(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            deleteRecursively(File(entriesDir, safeName(id)))
            deleteRecursively(File(downloadsDir, "${safeName(id)}.tar.xz"))
            deleteRecursively(File(downloadsDir, "${safeName(id)}.tar.gz"))
            deleteRecursively(File(downloadsDir, "${safeName(id)}.zip"))
            deleteRecursively(File(downloadsDir, "${safeName(id)}.dict.dz"))
            deleteRecursively(File(downloadsDir, "${safeName(id)}.txt"))
            deleteRecursively(File(downloadsDir, "${safeName(id)}.bin"))
            _installed.value = readMetadata()
        }
    }

    /** Browser page for a full entry from an installed offline dictionary. */
    fun entryUrlFor(match: DictionaryEntryMatch): String? {
        val word = URLEncoder.encode(match.word.trim(), "UTF-8").replace("+", "%20")
        val source = match.source.lowercase(Locale.ROOT)
        val id = match.dictionaryId.lowercase(Locale.ROOT)
        return when {
            source.contains("dexonline") || id == "ro-ro" ->
                "https://dexonline.ro/definitie/$word"
            id.startsWith("ro-") -> "https://ro.wiktionary.org/wiki/$word"
            id.startsWith("en-") -> "https://en.wiktionary.org/wiki/$word"
            else -> null
        }
    }

    /** Exact offline matches, searched across every installed dictionary. */
    suspend fun lookup(rawWord: String, limitPerDictionary: Int = 2): List<DictionaryEntryMatch> =
        withContext(Dispatchers.IO) {
            val query = normalise(rawWord)
            if (query.length < 2) return@withContext emptyList()
            val variants = linkedSetOf(query)
            query.removeSuffix("'s").let { if (it.length >= 2) variants.add(it) }
            if (query.endsWith("ies") && query.length > 4) {
                variants.add(query.dropLast(3) + "y")
            } else if (query.endsWith("es") && query.length > 4) {
                variants.add(query.dropLast(2))
            } else if (query.endsWith("s") && query.length > 3) {
                variants.add(query.dropLast(1))
            }

            val matches = mutableListOf<DictionaryEntryMatch>()
            for (dictionary in _installed.value) {
                coroutineContext.ensureActive()
                val indexFile = File(File(entriesDir, dictionary.id), INDEX_NAME)
                if (!indexFile.isFile) continue
                var found = 0
                for (variant in variants) {
                    val definition = binarySearch(indexFile, variant) ?: continue
                    matches += DictionaryEntryMatch(
                        word = variant,
                        definition = definition,
                        dictionaryId = dictionary.id,
                        dictionaryLabel = dictionary.label,
                        source = dictionary.source,
                    )
                    found++
                    if (found >= limitPerDictionary) break
                }
            }
            matches
        }

    private fun extractArchive(archive: File, target: File) {
        val name = archive.name.lowercase(Locale.ROOT)
        when {
            name.endsWith(".zip") -> extractZip(archive, target)
            name.endsWith(".tar.xz") || name.endsWith(".txz") ->
                extractTar(XZCompressorInputStream(BufferedInputStream(FileInputStream(archive))), target)
            name.endsWith(".tar.gz") || name.endsWith(".tgz") ->
                extractTar(GzipCompressorInputStream(BufferedInputStream(FileInputStream(archive))), target)
            name.endsWith(".dict.dz") || name.endsWith(".dz") ->
                writePayload(File(target, "dictionary.dict"), readCapped(GzipCompressorInputStream(BufferedInputStream(FileInputStream(archive))), MAX_PAYLOAD_BYTES))
            else -> {
                val bytes = readCapped(BufferedInputStream(FileInputStream(archive)), MAX_PAYLOAD_BYTES)
                if (looksLikeXz(bytes)) {
                    extractTar(XZCompressorInputStream(java.io.ByteArrayInputStream(bytes)), target)
                } else if (looksLikeZip(bytes)) {
                    val temporary = File(target, "archive.zip")
                    temporary.writeBytes(bytes)
                    extractZip(temporary, target).also { temporary.delete() }
                } else {
                    writePayload(File(target, "dictionary.txt"), bytes)
                }
            }
        }
    }

    private fun extractZip(archive: File, target: File) {
        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            var total = 0L
            while (entry != null) {
                val file = safeEntry(target, entry.name)
                if (entry.isDirectory || file == null) {
                    zip.closeEntry()
                    entry = zip.nextEntry
                    continue
                }
                val bytes = readCapped(zip, MAX_ENTRY_BYTES)
                total += bytes.size
                if (total > MAX_TOTAL_BYTES) error("Archive is too large")
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    private fun extractTar(input: java.io.InputStream, target: File) {
        TarArchiveInputStream(BufferedInputStream(input)).use { tar ->
            var entry: TarArchiveEntry? = tar.nextTarEntry
            var total = 0L
            while (entry != null) {
                val file = safeEntry(target, entry.name)
                if (entry.isDirectory || !tar.canReadEntryData(entry) || file == null) {
                    entry = tar.nextTarEntry
                    continue
                }
                val bytes = readCapped(tar, MAX_ENTRY_BYTES)
                total += bytes.size
                if (total > MAX_TOTAL_BYTES) error("Archive is too large")
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
                entry = tar.nextTarEntry
            }
        }
    }

    private fun safeEntry(target: File, rawName: String): File? {
        val name = rawName.replace('\\', '/').trimStart('/')
        if (name.isBlank() || name.contains("..")) return null
        val file = File(target, name)
        val targetPath = target.canonicalPath + File.separator
        if (!file.canonicalPath.startsWith(targetPath)) return null
        return file
    }

    private fun detectFormat(dir: File): DictionaryArchiveFormat = when {
        dir.walkTopDown().any { it.isFile && it.name.endsWith(".index", ignoreCase = true) } ->
            DictionaryArchiveFormat.DICT_D
        dir.walkTopDown().any {
            it.isFile && (it.name.contains("cedict", ignoreCase = true) ||
                it.name.endsWith(".u8", ignoreCase = true))
        } -> DictionaryArchiveFormat.CC_CEDICT
        dir.walkTopDown().any { it.isFile && it.name.startsWith("CIDE.", ignoreCase = true) } ->
            DictionaryArchiveFormat.GCIDE
        else -> DictionaryArchiveFormat.PLAIN_TEXT
    }

    private suspend fun parseEntries(
        dir: File,
        format: DictionaryArchiveFormat,
        maximumEntries: Int,
    ): Map<String, String> = when (format) {
        DictionaryArchiveFormat.DICT_D -> parseDictd(dir, maximumEntries)
        DictionaryArchiveFormat.CC_CEDICT -> parseCcCedict(dir, maximumEntries)
        DictionaryArchiveFormat.GCIDE -> parseGcide(dir, maximumEntries)
        DictionaryArchiveFormat.WIKTIONARY_GLOSS -> parseWiktionaryGloss(dir, maximumEntries)
        DictionaryArchiveFormat.WIKTIONARY_TSV -> parseWiktionaryTsv(dir, maximumEntries)
        DictionaryArchiveFormat.DEXONLINE_XML ->
            error("dexonline XML dictionaries are downloaded from their live manifest")
        DictionaryArchiveFormat.PLAIN_TEXT -> parsePlainText(dir, maximumEntries)
        DictionaryArchiveFormat.UNKNOWN -> parsePlainText(dir, maximumEntries)
    }

    private fun parseDictd(dir: File, maximumEntries: Int): Map<String, String> {
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        val index = files.firstOrNull { it.name.endsWith(".index", ignoreCase = true) }
            ?: error("dictd index file is missing")
        val dataFile = files.firstOrNull {
            it.name.substringBeforeLast('.').equals(index.nameWithoutExtension, ignoreCase = true) &&
                (it.name.endsWith(".dict.dz", ignoreCase = true) || it.name.endsWith(".dict", ignoreCase = true))
        } ?: error("dictd dictionary data is missing")
        val bytes = if (dataFile.name.endsWith(".dz", ignoreCase = true)) {
            readCapped(GzipCompressorInputStream(BufferedInputStream(FileInputStream(dataFile))), MAX_PAYLOAD_BYTES)
        } else {
            readCapped(BufferedInputStream(FileInputStream(dataFile)), MAX_PAYLOAD_BYTES)
        }
        val grouped = LinkedHashMap<String, StringBuilder>()
        index.forEachLine { line ->
            if (grouped.size >= maximumEntries) return@forEachLine
            val parts = line.split('\t', limit = 3)
            if (parts.size != 3 || parts[0].startsWith("00database", ignoreCase = true)) return@forEachLine
            val word = cleanWord(parts[0])
            if (word.isBlank()) return@forEachLine
            val offset = decodeDictdBase64(parts[1])
            val length = decodeDictdBase64(parts[2])
            if (offset < 0 || length <= 0 || offset + length > bytes.size) return@forEachLine
            val definition = cleanDefinition(String(bytes, offset.toInt(), length.toInt(), StandardCharsets.UTF_8), word)
            if (definition.isBlank()) return@forEachLine
            val key = normalise(word)
            val builder = grouped.getOrPut(key) { StringBuilder() }
            if (builder.isEmpty()) builder.append(definition)
            else if (builder.length < MAX_DEFINITION_CHARS) {
                builder.append(" · ").append(definition)
                if (builder.length > MAX_DEFINITION_CHARS) builder.setLength(MAX_DEFINITION_CHARS)
            }
        }
        return grouped.mapValues { it.value.toString() }
    }

    private fun parseCcCedict(dir: File, maximumEntries: Int): Map<String, String> {
        val file = dir.walkTopDown().filter { it.isFile }.firstOrNull {
            it.name.contains("cedict", ignoreCase = true) || it.name.endsWith(".u8", ignoreCase = true)
        } ?: error("CC-CEDICT text is missing")
        val grouped = LinkedHashMap<String, StringBuilder>()
        file.forEachLine { line ->
            if (grouped.size >= maximumEntries) return@forEachLine
            if (line.isBlank() || line.startsWith("#")) return@forEachLine
            val body = line.substringAfter("] ", line)
            val slash = body.indexOf('/')
            if (slash < 0) return@forEachLine
            val headwords = line.substringBefore('[')
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .take(2)
            if (headwords.isEmpty()) return@forEachLine
            val definition = cleanDefinition(body.substring(slash + 1).trimEnd('/'), "")
            if (definition.isBlank()) return@forEachLine
            headwords.map(::normalise).distinct().forEach { key ->
                if (key.isNotBlank()) grouped.putIfAbsent(key, StringBuilder(definition))
            }
        }
        return grouped.mapValues { it.value.toString() }
    }

    private fun parseGcide(dir: File, maximumEntries: Int): Map<String, String> {
        val grouped = LinkedHashMap<String, StringBuilder>()
        val entryPattern = Regex("<ent>(.*?)</ent>(.*?)(?=<ent>|$)", RegexOption.DOT_MATCHES_ALL)
        val defPattern = Regex("<def[^>]*>(.*?)</def>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        dir.walkTopDown().filter { it.isFile && it.name.startsWith("CIDE.", ignoreCase = true) }.forEach { file ->
            val text = file.readText(StandardCharsets.UTF_8)
            entryPattern.findAll(text).forEach { match ->
                if (grouped.size >= maximumEntries) return@forEach
                val word = cleanWord(stripTags(match.groupValues[1]))
                if (word.isBlank()) return@forEach
                val definitions = defPattern.findAll(match.groupValues[2])
                    .map { cleanDefinition(stripTags(it.groupValues[1]), word) }
                    .filter { it.isNotBlank() }
                    .take(4)
                    .joinToString(" · ")
                if (definitions.isBlank()) return@forEach
                val key = normalise(word)
                val builder = grouped.getOrPut(key) { StringBuilder() }
                if (builder.isEmpty()) builder.append(definitions)
                else if (builder.length < MAX_DEFINITION_CHARS) {
                    builder.append(" · ").append(definitions)
                    if (builder.length > MAX_DEFINITION_CHARS) builder.setLength(MAX_DEFINITION_CHARS)
                }
            }
        }
        return grouped.mapValues { it.value.toString() }
    }

    private fun parsePlainText(dir: File, maximumEntries: Int): Map<String, String> {
        val grouped = LinkedHashMap<String, StringBuilder>()
        dir.walkTopDown().filter { it.isFile }.forEach { file ->
            file.forEachLine { line ->
                if (grouped.size >= maximumEntries) return@forEachLine
                val separator = when {
                    line.contains('\t') -> '\t'
                    line.contains(" - ") -> '|'
                    line.contains(": ") -> '|'
                    else -> return@forEachLine
                }
                val parts = if (separator == '\t') line.split('\t', limit = 2) else line.split(separator, limit = 2)
                if (parts.size != 2) return@forEachLine
                val word = cleanWord(parts[0])
                val definition = cleanDefinition(parts[1], word)
                if (word.isBlank() || definition.isBlank()) return@forEachLine
                grouped.getOrPut(normalise(word)) { StringBuilder(definition) }
            }
        }
        return grouped.mapValues { it.value.toString() }
    }

    private suspend fun parseWiktionaryGloss(dir: File, maximumEntries: Int): Map<String, String> {
        val file = dir.walkTopDown().filter { it.isFile }.firstOrNull {
            it.name.contains("en-ro", ignoreCase = true) || it.extension.equals("txt", ignoreCase = true)
        } ?: error("Wiktionary English-Romanian text is missing")
        val grouped = LinkedHashMap<String, StringBuilder>()
        forEachLineCancellable(file) { line ->
            if (line.isBlank() || line.startsWith("#")) return@forEachLineCancellable
            val separator = line.indexOf("::")
            if (separator < 0) return@forEachLineCancellable
            val headword = cleanWord(line.substring(0, separator).substringBefore(" {"))
            val definition = cleanDefinition(line.substring(separator + 2), headword)
                .replace(Regex("\\{[^{}]*\\}"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (headword.isBlank() || definition.isBlank()) return@forEachLineCancellable
            appendGrouped(grouped, normalise(headword), definition, maximumEntries)
        }
        return grouped.mapValues { it.value.toString() }
    }

    private suspend fun parseWiktionaryTsv(dir: File, maximumEntries: Int): Map<String, String> {
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        val file = files.firstOrNull { it.extension.equals("tsv", ignoreCase = true) }
            ?: files.firstOrNull {
                it.name.contains("wiktionary", ignoreCase = true) ||
                    it.extension.equals("txt", ignoreCase = true)
            }
            ?: error("Wiktionary Romanian-English TSV is missing")
        val grouped = LinkedHashMap<String, StringBuilder>()
        forEachLineCancellable(file) { line ->
            if (line.isBlank()) return@forEachLineCancellable
            val tab = line.indexOf('\t')
            if (tab < 0) return@forEachLineCancellable
            val headwords = line.substring(0, tab)
                .split('|')
                .map(::cleanWord)
                .filter { it.isNotBlank() }
                .take(8)
            if (headwords.isEmpty()) return@forEachLineCancellable
            val definition = cleanDefinition(line.substring(tab + 1), "")
            if (definition.isBlank()) return@forEachLineCancellable
            headwords.map(::normalise).distinct().forEach { key ->
                appendGrouped(grouped, key, definition, maximumEntries)
            }
        }
        return grouped.mapValues { it.value.toString() }
    }

    private fun dexonlineComponents(manifest: String): DexonlineComponents {
        fun extract(tag: String): String {
            val match = Regex("<$tag\\s*>\\s*(https://[^<\\s]+)\\s*</$tag>", RegexOption.IGNORE_CASE)
                .find(manifest) ?: error("dexonline manifest is missing the $tag link")
            val url = match.groupValues[1]
            val host = runCatching { java.net.URL(url).host }.getOrNull()
            require(
                host.equals("dexonline.ro", ignoreCase = true) ||
                    host?.endsWith(".dexonline.ro", ignoreCase = true) == true,
            ) { "Unexpected dexonline component host" }
            return url
        }
        return DexonlineComponents(
            entries = extract("Entries"),
            definitions = extract("Definitions"),
            entryDefinitionMap = extract("EntryDefinitionMap"),
        )
    }

    /** Pass 1: maps each dexonline Entry id to its normalised Romanian headword key. */
    private suspend fun parseDexEntryHeadwords(
        entriesFile: File,
        maximumEntries: Int,
    ): HashMap<Int, String> {
        val entryKeys = HashMap<Int, String>(131_072)
        val internedKeys = HashMap<String, String>(131_072)
        GZIPInputStream(BufferedInputStream(FileInputStream(entriesFile))).use { input ->
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(input, StandardCharsets.UTF_8.name())
            var currentId: Int? = null
            var readingDescription = false
            val description = StringBuilder()
            var processed = 0
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "Entry" -> {
                            currentId = parser.getAttributeValue(null, "id")?.toIntOrNull()
                            description.setLength(0)
                        }
                        "Description" -> {
                            readingDescription = true
                            description.setLength(0)
                        }
                    }
                    XmlPullParser.TEXT -> if (readingDescription) description.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "Description" -> {
                            val id = currentId
                            if (readingDescription && id != null) {
                                val key = normalise(cleanWord(description.toString()))
                                if (key.isNotBlank()) {
                                    val existingKey = internedKeys[key]
                                    if (existingKey != null) {
                                        entryKeys[id] = existingKey
                                    } else if (internedKeys.size < maximumEntries) {
                                        internedKeys[key] = key
                                        entryKeys[id] = key
                                    }
                                }
                            }
                            readingDescription = false
                        }
                        "Entry" -> {
                            currentId = null
                            processed++
                            if (processed % 4096 == 0) coroutineContext.ensureActive()
                        }
                    }
                }
                event = parser.next()
            }
        }
        return entryKeys
    }

    /**
     * Pass 2: maps each definitionId directly to its headword key (String) or
     * list of keys (ArrayList<String>) to minimize per-entry memory overhead.
     */
    private suspend fun parseDexDefinitionToKeys(
        edmFile: File,
        entryKeys: Map<Int, String>,
    ): HashMap<Int, Any> {
        val defToKeys = HashMap<Int, Any>(262_144)
        GZIPInputStream(BufferedInputStream(FileInputStream(edmFile))).use { input ->
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(input, StandardCharsets.UTF_8.name())
            var maps = 0
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "Map") {
                    val entryId = parser.getAttributeValue(null, "entryId")?.toIntOrNull()
                    val definitionId = parser.getAttributeValue(null, "definitionId")?.toIntOrNull()
                    val key = if (entryId != null) entryKeys[entryId] else null
                    if (definitionId != null && key != null) {
                        when (val existing = defToKeys[definitionId]) {
                            null -> defToKeys[definitionId] = key
                            is String -> if (existing != key) {
                                defToKeys[definitionId] = arrayListOf(existing, key)
                            }
                            is ArrayList<*> -> {
                                @Suppress("UNCHECKED_CAST")
                                val list = existing as ArrayList<String>
                                if (!list.contains(key)) list.add(key)
                            }
                        }
                    }
                    maps++
                    if (maps % 8192 == 0) coroutineContext.ensureActive()
                }
                event = parser.next()
            }
        }
        return defToKeys
    }

    /**
     * Pass 3: streams the entire definitions XML without stopping early, keeping
     * only definitions attached to known headwords and skipping text once a
     * headword already reached MAX_DEFINITION_CHARS.
     */
    private suspend fun streamDexDefinitions(
        definitionsFile: File,
        definitionToKeys: Map<Int, Any>,
        maximumEntries: Int,
    ): Map<String, String> {
        val grouped = LinkedHashMap<String, StringBuilder>(65_536)
        GZIPInputStream(BufferedInputStream(FileInputStream(definitionsFile))).use { input ->
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(input, StandardCharsets.UTF_8.name())
            var currentTarget: Any? = null
            var readingText = false
            val text = StringBuilder()
            var processed = 0
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "Definition" -> {
                            val id = parser.getAttributeValue(null, "id")?.toIntOrNull()
                            val target = if (id != null) definitionToKeys[id] else null
                            currentTarget = if (target != null && targetNeedsMoreText(target, grouped)) {
                                target
                            } else {
                                null
                            }
                            text.setLength(0)
                        }
                        "Text" -> {
                            readingText = currentTarget != null
                            if (readingText) text.setLength(0)
                        }
                    }
                    XmlPullParser.TEXT -> if (readingText) text.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "Text" -> {
                            val target = currentTarget
                            if (readingText && target != null && text.isNotEmpty()) {
                                val cleaned = cleanDexDefinition(text.toString())
                                if (cleaned.isNotBlank()) {
                                    when (target) {
                                        is String -> appendGrouped(grouped, target, cleaned, maximumEntries)
                                        is ArrayList<*> -> {
                                            @Suppress("UNCHECKED_CAST")
                                            (target as ArrayList<String>).forEach { key ->
                                                appendGrouped(grouped, key, cleaned, maximumEntries)
                                            }
                                        }
                                    }
                                }
                            }
                            readingText = false
                        }
                        "Definition" -> {
                            currentTarget = null
                            processed++
                            if (processed % 4096 == 0) coroutineContext.ensureActive()
                        }
                    }
                }
                event = parser.next()
            }
        }
        return grouped.mapValues { it.value.toString() }
    }

    private fun targetNeedsMoreText(
        target: Any,
        grouped: Map<String, StringBuilder>,
    ): Boolean = when (target) {
        is String -> (grouped[target]?.length ?: 0) < MAX_DEFINITION_CHARS
        is ArrayList<*> -> {
            @Suppress("UNCHECKED_CAST")
            (target as ArrayList<String>).any { (grouped[it]?.length ?: 0) < MAX_DEFINITION_CHARS }
        }
        else -> false
    }

    private suspend fun forEachLineCancellable(file: File, action: suspend (String) -> Unit) {
        file.bufferedReader(StandardCharsets.UTF_8).use { reader ->
            var count = 0
            while (true) {
                if (count++ % 2048 == 0) coroutineContext.ensureActive()
                val line = reader.readLine() ?: break
                action(line)
            }
        }
    }

    private fun appendGrouped(
        grouped: MutableMap<String, StringBuilder>,
        key: String,
        definition: String,
        maximumEntries: Int,
    ) {
        if (key.isBlank() || definition.isBlank()) return
        if (grouped.size >= maximumEntries && !grouped.containsKey(key)) return
        val builder = grouped.getOrPut(key) { StringBuilder() }
        if (builder.isEmpty()) {
            builder.append(definition)
            return
        }
        if (builder.length >= MAX_DEFINITION_CHARS || builder.indexOf(definition) >= 0) return
        builder.append(" · ").append(definition)
        if (builder.length > MAX_DEFINITION_CHARS) builder.setLength(MAX_DEFINITION_CHARS)
    }

    private data class DexonlineComponents(
        val entries: String,
        val definitions: String,
        val entryDefinitionMap: String,
    )

    private fun cleanDexDefinition(value: String): String = cleanDefinition(value, "")
        .replace("@", "")
        .replace("$", "")
        .replace("#", "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(MAX_DEFINITION_CHARS)

    private fun writeIndex(file: File, entries: Map<String, String>) {
        val temporary = File(file.absolutePath + ".tmp")
        temporary.bufferedWriter(StandardCharsets.UTF_8, 64 * 1024).use { writer ->
            entries.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (word, definition) ->
                writer.write(word.replace('\t', ' ').take(MAX_WORD_CHARS))
                writer.write("\t")
                writer.write(definition.replace('\t', ' ').replace('\n', ' '))
                writer.newLine()
            }
        }
        if (file.exists() && !file.delete()) error("Could not replace the previous index")
        if (!temporary.renameTo(file)) error("Could not write the dictionary index")
    }

    private fun binarySearch(file: File, key: String): String? {
        val target = key.lowercase(Locale.ROOT)
        RandomAccessFile(file, "r").use { random ->
            var low = 0L
            var high = random.length()
            while (low < high) {
                val mid = low + (high - low) / 2
                val line = readLineAt(random, mid) ?: return null
                val cmp = line.word.compareTo(target, ignoreCase = true)
                when {
                    cmp < 0 -> low = line.nextOffset
                    cmp > 0 -> high = line.offset
                    else -> return line.definition
                }
            }
            return null
        }
    }

    private data class IndexLine(val word: String, val definition: String, val offset: Long, val nextOffset: Long)

    /**
     * Reads the full line containing [position]. Walking backward to the line's
     * true start guarantees `offset <= position < nextOffset`, so binary search
     * always shrinks `[low, high)` and never skips a line or loops.
     */
    private fun readLineAt(random: RandomAccessFile, position: Long): IndexLine? {
        val length = random.length()
        if (position >= length) return null

        var start = position
        while (start > 0L) {
            random.seek(start - 1L)
            if (random.read() == '\n'.code) break
            start--
        }

        random.seek(start)
        val bytes = ByteArrayOutputStream()
        var cursor = start
        while (cursor < length) {
            val value = random.read()
            if (value < 0) break
            cursor++
            if (value == '\n'.code) break
            if (value != '\r'.code) bytes.write(value)
        }

        val line = String(bytes.toByteArray(), StandardCharsets.UTF_8)
        val tab = line.indexOf('\t')
        if (tab <= 0) return IndexLine("", "", start, cursor)
        return IndexLine(
            word = line.substring(0, tab),
            definition = line.substring(tab + 1),
            offset = start,
            nextOffset = cursor,
        )
    }

    private fun readMetadata(): List<InstalledDictionary> = readMetadata(metadataFile, entriesDir)

    private fun readMetadata(sourceFile: File, indexRoot: File): List<InstalledDictionary> = runCatching {
        if (!sourceFile.isFile) return emptyList()
        val array = JSONArray(sourceFile.readText(StandardCharsets.UTF_8))
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id")
            if (id.isBlank() || id != safeName(id)) return@mapNotNull null
            InstalledDictionary(
                id = id,
                label = item.optString("label"),
                source = item.optString("source"),
                entryCount = item.optInt("entryCount"),
                sizeBytes = item.optLong("sizeBytes"),
                format = runCatching {
                    DictionaryArchiveFormat.valueOf(item.optString("format", "UNKNOWN"))
                }.getOrDefault(DictionaryArchiveFormat.UNKNOWN),
                installedAt = item.optLong("installedAt"),
            )
        }.filter { File(File(indexRoot, it.id), INDEX_NAME).isFile }
    }.getOrDefault(emptyList())

    private fun upsertMetadata(dictionary: InstalledDictionary) {
        val current = readMetadata().filterNot { it.id.equals(dictionary.id, ignoreCase = true) }.toMutableList()
        current += dictionary
        writeMetadata(current)
    }

    private fun writeMetadata(items: List<InstalledDictionary>) {
        val array = JSONArray()
        items.sortedBy { it.label }.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("label", item.label)
                    .put("source", item.source)
                    .put("entryCount", item.entryCount)
                    .put("sizeBytes", item.sizeBytes)
                    .put("format", item.format.name)
                    .put("installedAt", item.installedAt),
            )
        }
        metadataFile.writeText(array.toString(), StandardCharsets.UTF_8)
    }

    private fun directorySize(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) file.walkBottomUp().forEach { it.delete() }
        else file.delete()
    }

    private fun readCapped(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            if (output.size() > limit) error("Dictionary archive payload is too large")
        }
        return output.toByteArray()
    }

    private fun writePayload(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private fun looksLikeXz(bytes: ByteArray) = bytes.size > 6 &&
        bytes[0] == 0xFD.toByte() && String(bytes, 1, 5, StandardCharsets.US_ASCII) == "7zXZ"

    private fun looksLikeZip(bytes: ByteArray) = bytes.size > 4 &&
        bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    private fun decodeDictdBase64(value: String): Long {
        var result = 0L
        for (character in value) {
            val digit = DICT_BASE64.indexOf(character)
            if (digit < 0) error("Invalid dictd offset")
            result = result * 64L + digit
            if (result > Int.MAX_VALUE) error("Dictionary entry is too far into the data file")
        }
        return result
    }

    private fun cleanWord(value: String): String = stripTags(value)
        .replace('\u00A0', ' ')
        .trim()
        .take(MAX_WORD_CHARS)

    private fun cleanDefinition(value: String, word: String): String {
        var text = stripTags(value)
        val firstLine = text.indexOf('\n')
        if (firstLine > 0 && word.isNotBlank()) {
            val header = text.substring(0, firstLine)
            if (header.contains(word, ignoreCase = true)) text = text.substring(firstLine + 1)
        }
        return text
            .replace(Regex("&amp;"), "&")
            .replace(Regex("&lt;"), "<")
            .replace(Regex("&gt;"), ">")
            .replace(Regex("&quot;"), "\"")
            .replace(Regex("&#\\d+;"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_DEFINITION_CHARS)
    }

    private fun stripTags(value: String): String = value
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun normalise(value: String): String {
        val cleaned = value.trim()
            .trim { !it.isLetterOrDigit() }
            .lowercase(Locale.ROOT)
        val decomposed = Normalizer.normalize(cleaned, Normalizer.Form.NFKD)
        return decomposed
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[\\s\u00A0]+"), " ")
            .trim()
    }

    private fun String.archiveExtension(): String = when {
        endsWith(".tar.xz", ignoreCase = true) -> "tar.xz"
        endsWith(".tar.gz", ignoreCase = true) -> "tar.gz"
        endsWith(".tgz", ignoreCase = true) -> "tgz"
        endsWith(".zip", ignoreCase = true) -> "zip"
        endsWith(".dict.dz", ignoreCase = true) -> "dict.dz"
        else -> "bin"
    }

    private fun safeName(value: String): String {
        val cleaned = value.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9._-]+"), "-")
        return cleaned.trim('-').take(64).ifBlank { "custom" }
    }

    private companion object {
        const val METADATA_NAME = "installed.json"
        const val INDEX_NAME = "normalized_entries.tsv"
        const val MAX_WORD_CHARS = 120
        const val MAX_DEFINITION_CHARS = 1_400
        const val MAX_ENTRY_BYTES = 96 * 1024 * 1024
        const val MAX_PAYLOAD_BYTES = 160 * 1024 * 1024
        const val MAX_TOTAL_BYTES = 320 * 1024 * 1024
        const val DICT_BASE64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    }
}
