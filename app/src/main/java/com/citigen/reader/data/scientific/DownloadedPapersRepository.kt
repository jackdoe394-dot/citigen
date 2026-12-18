package com.citigen.reader.data.scientific

import android.content.Context
import com.citigen.reader.data.repository.LibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/** Lists, measures and deletes PDFs downloaded from the scientific sources. */
class DownloadedPapersRepository(
    context: Context,
    private val libraryRepository: LibraryRepository,
) {
    private val papersDir = ScientificStorage.papersDir(context)

    private fun diskPdfFiles(): Flow<List<File>> = flow {
        while (true) {
            val files = withContext(Dispatchers.IO) {
                papersDir.listFiles { file ->
                    file.isFile && file.extension.equals("pdf", ignoreCase = true)
                }?.sortedByDescending { it.lastModified() }.orEmpty()
            }
            emit(files)
            delay(1_500L)
        }
    }

    fun observeDownloadedPapers(): Flow<List<DownloadedPaperItem>> =
        combine(libraryRepository.observeBooks(), diskPdfFiles()) { books, diskFiles ->
            val booksByPath = books.associateBy { it.filePath }
            diskFiles.map { file ->
                val book = booksByPath[file.absolutePath]
                DownloadedPaperItem(
                    id = book?.id ?: file.nameWithoutExtension,
                    title = book?.title ?: file.nameWithoutExtension
                        .replace('_', ' ').replace('-', ' '),
                    authors = book?.author,
                    sourceLabel = book?.sourceUri?.let { uri ->
                        when {
                            uri.contains("arxiv.org") -> ScientificSource.ARXIV.displayName
                            uri.contains("europepmc.org") -> ScientificSource.EUROPE_PMC.displayName
                            uri.contains("doaj.org") -> ScientificSource.DOAJ.displayName
                            uri.contains("pubmed.ncbi.nlm.nih.gov") -> ScientificSource.PUBMED.displayName
                            uri.contains("openalex.org") -> ScientificSource.OPENALEX.displayName
                            uri.contains("openedition.org") || uri.contains("hypotheses.org") ->
                                ScientificSource.OPENEDITION.displayName
                            uri.contains("europeana.eu") -> ScientificSource.EUROPEANA.displayName
                            else -> null
                        }
                    },
                    pdfFile = file,
                    sizeBytes = file.length(),
                    lastModifiedEpochMs = file.lastModified(),
                    bookId = book?.id,
                )
            }
        }

    fun observePapersStorageBytes(): Flow<Long> = observeDownloadedPapers().map { papers ->
        papers.sumOf { item ->
            if (item.pdfFile.isFile) item.pdfFile.length() else item.sizeBytes
        }
    }

    suspend fun deletePaper(item: DownloadedPaperItem): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val book = item.bookId?.let { libraryRepository.getBook(it) }
                ?: libraryRepository.allBooks().firstOrNull { it.filePath == item.pdfFile.absolutePath }
            if (book != null) {
                libraryRepository.delete(book)
            } else if (item.pdfFile.exists() && !item.pdfFile.delete()) {
                error("Could not delete the PDF file")
            }
            val temporary = File(item.pdfFile.absolutePath + ".tmp")
            if (temporary.exists()) temporary.delete()
        }
    }

    suspend fun deleteAllDownloadedPapers(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val current = observeDownloadedPapers().first()
            var deleted = 0
            for (item in current) {
                if (deletePaper(item).isSuccess) deleted++
            }
            deleted
        }
    }
}
