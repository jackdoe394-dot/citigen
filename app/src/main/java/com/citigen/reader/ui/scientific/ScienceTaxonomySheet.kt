package com.citigen.reader.ui.scientific

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.citigen.reader.data.scientific.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScienceTaxonomyBottomSheet(
    catalog: ScienceTaxonomyCatalog,
    selectedNode: ScienceTaxonomyNode?,
    onSelect: (ScienceTaxonomyNode?) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var activeField by remember { mutableStateOf<ScienceTaxonomyNode?>(null) }
    var nativeOnly by remember { mutableStateOf(false) }
    val displayed = remember(catalog, query, activeField, nativeOnly) {
        val base = when {
            query.isNotBlank() -> catalog.search(query, limit = 80)
            activeField != null -> listOf(activeField!!) + catalog.childrenOf(activeField!!.id)
            else -> catalog.fields
        }
        if (nativeOnly) base.filter { it.isCitigenNative } else base
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.82f).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (activeField != null && query.isBlank()) {
                    IconButton(onClick = { activeField = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }
                Text(
                    activeField?.takeIf { query.isBlank() }?.name ?: "Subjects (${catalog.fields.size} fields · ${catalog.subfields.size} subfields)",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (selectedNode != null) TextButton(onClick = { onSelect(null); onDismiss() }) { Text("Clear") }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text("Search fields or subfields…") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear") } },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !nativeOnly, onClick = { nativeOnly = false }, label = { Text("All (${catalog.fields.size})") })
                FilterChip(selected = nativeOnly, onClick = { nativeOnly = true }, label = { Text("CITIGEN Extended") })
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(displayed, key = { it.id }) { node ->
                    val sel = selectedNode?.id == node.id
                    val kids = query.isBlank() && activeField == null && catalog.childrenOf(node.id).isNotEmpty()
                    Row(Modifier.fillMaxWidth().clickable { onSelect(node); onDismiss() }.padding(vertical = 9.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(node.name, style = MaterialTheme.typography.bodyMedium, fontWeight = if (sel || node.level == TaxonomyLevel.FIELD) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            Text("${node.preset.shortLabel} · ${if (node.isCitigenNative) "CITIGEN" else node.code}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (kids) IconButton(onClick = { activeField = node }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Subfields") }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }
}
