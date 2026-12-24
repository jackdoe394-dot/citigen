package com.citigen.reader.ui.screens.scientific

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.scientific.ScientificPaper
import com.citigen.reader.data.scientific.ScientificRepository
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScientificScreen() {
    val context = LocalContext.current
    val repository = remember { ScientificRepository(context) }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var papers by remember { mutableStateOf(listOf<ScientificPaper>()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var errorUrl by remember { mutableStateOf<String?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(errorMessage) {
        errorMessage?.let { msg ->
            scope.launch {
                val result = snackbarHostState.showSnackbar(
                    message = msg,
                    actionLabel = if (errorUrl != null) "Open in Web" else null,
                    duration = SnackbarDuration.Long
                )
                if (result == SnackbarResult.ActionPerformed && errorUrl != null) {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(errorUrl))
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                }
                errorMessage = null
                errorUrl = null
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(title = { Text("Scientific Library") })
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search papers, DOI, or topics") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    if (query.isNotBlank()) {
                        isLoading = true
                        scope.launch {
                            try {
                                papers = repository.searchAll(query)
                            } catch (e: Exception) {
                                errorMessage = "Search failed: ${e.localizedMessage}"
                            } finally {
                                isLoading = false
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Search")
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (isLoading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    items(papers) { paper ->
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(paper.title, style = MaterialTheme.typography.titleMedium)
                                if (paper.authors.isNotEmpty()) {
                                    Text("Authors: ${paper.authors.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                                }
                                Text("Source: ${paper.source} ${paper.year?.let { "($it)" } ?: ""}", style = MaterialTheme.typography.labelSmall)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            val file = File(context.cacheDir, "${paper.id.hashCode()}.pdf")
                                            val success = repository.downloadPdf(paper, file)
                                            if (!success) {
                                                errorMessage = "Failed to download PDF (403/Blocked)."
                                                errorUrl = paper.landingUrl ?: paper.pdfUrl
                                            } else {
                                                errorMessage = "Downloaded successfully to cache."
                                            }
                                        }
                                    }) {
                                        Text("Download PDF")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
