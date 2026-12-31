package com.citigen.reader.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import com.citigen.reader.data.repository.CustomModulesAndVaultStore
import com.citigen.reader.ui.LocalizedText as Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

/** One key, including what it unlocks and exactly where to paste it. */
private data class KeyEntry(
    val name: String,
    val purpose: String,
    val cost: String,
    val needs: String,
    val where: String,
    val link: String? = null,
    val linkLabel: String = "Open link",
    val steps: List<String> = emptyList(),
    val note: String? = null,
)

private data class KeyGroup(
    val title: String,
    val entries: List<KeyEntry>,
)

private val KEY_GROUPS = listOf(
    KeyGroup(
        title = "AI models",
        entries = listOf(
            KeyEntry(
                name = "Gemini",
                purpose = "Powers the AI assistant, summaries and optional web grounding.",
                cost = "Free tier",
                needs = "A Google account. The free tier does not need a card.",
                link = "https://aistudio.google.com/app/apikey",
                where = "Settings → AI assistant → Provider: Gemini → API key. " +
                    "The same key also works in Settings → Translation.",
            ),
            KeyEntry(
                name = "Groq",
                purpose = "Fast summaries and similar-book ranking.",
                cost = "Free tier",
                needs = "An email address to create a Groq account.",
                link = "https://console.groq.com/keys",
                where = "Settings → Translation → Groq key. The AI assistant reuses " +
                    "this key when its own Groq field is empty.",
            ),
            KeyEntry(
                name = "Cloudflare Workers AI",
                purpose = "Summaries, translation and similar books.",
                cost = "Free allowance",
                needs = "A Cloudflare account.",
                steps = listOf(
                    "Copy the Account ID shown on the right of the Cloudflare dashboard.",
                    "Create an API token with the Workers AI permission.",
                ),
                link = "https://dash.cloudflare.com/profile/api-tokens",
                linkLabel = "Create a token",
                where = "Settings → Translation → Cloudflare account ID and token.",
            ),
            KeyEntry(
                name = "OpenAI",
                purpose = "Powers the AI assistant and book summaries.",
                cost = "Paid",
                needs = "An OpenAI account with billing enabled.",
                link = "https://platform.openai.com/api-keys",
                where = "Settings → AI assistant → Provider: OpenAI → API key.",
            ),
            KeyEntry(
                name = "Claude",
                purpose = "Powers the AI assistant and book summaries.",
                cost = "Paid",
                needs = "An Anthropic account with credits.",
                link = "https://console.anthropic.com/settings/keys",
                where = "Settings → AI assistant → Provider: Claude → API key.",
            ),
            KeyEntry(
                name = "DeepSeek",
                purpose = "Powers the AI assistant and book summaries.",
                cost = "Paid",
                needs = "A DeepSeek account with credits.",
                link = "https://platform.deepseek.com/api_keys",
                where = "Settings → AI assistant → Provider: DeepSeek → API key.",
            ),
            KeyEntry(
                name = "OpenRouter",
                purpose = "Many models behind one key; some of them are free.",
                cost = "Free and paid",
                needs = "An OpenRouter account.",
                link = "https://openrouter.ai/keys",
                where = "Settings → AI assistant → Provider: OpenRouter → API key.",
            ),
            KeyEntry(
                name = "NVIDIA NIM",
                purpose = "Hosted open-weight models with a free developer credit tier.",
                cost = "Free developer credits",
                needs = "A free NVIDIA Build account.",
                link = "https://build.nvidia.com/settings/api-keys",
                linkLabel = "Get NVIDIA NIM key",
                where = "Settings → AI assistant → Provider: NVIDIA NIM → API key.",
            ),
            KeyEntry(
                name = "Kilo AI Gateway",
                purpose = "Unified gateway with free and paid model routing.",
                cost = "Free and paid",
                needs = "A Kilo account with a personal access token (kilo-gateway:inference scope).",
                link = "https://app.kilo.ai/profile",
                linkLabel = "Open Kilo profile",
                where = "Settings → AI assistant → Provider: Kilo → API key.",
            ),
            KeyEntry(
                name = "Custom / OpenAI-compatible",
                purpose = "Any server that speaks the OpenAI API, such as LM Studio or vLLM.",
                cost = "Depends on the server",
                needs = "The server's base URL and, if it requires one, its key.",
                where = "Settings → AI assistant → Provider: OpenAI-compatible → " +
                    "Base URL and API key.",
            ),
            KeyEntry(
                name = "Web summary endpoint",
                purpose = "External summaries with citations, for example Perplexity Sonar.",
                cost = "Paid",
                needs = "An account with credits. Gemini grounding can reuse your " +
                    "Gemini key instead.",
                link = "https://docs.perplexity.ai",
                linkLabel = "Perplexity docs",
                where = "Settings → AI assistant → Web summary provider → Custom endpoint.",
            ),
            KeyEntry(
                name = "Ollama and TinyModel",
                purpose = "Runs the assistant locally, on your own server or on this device.",
                cost = "No key",
                needs = "An Ollama server address, or a downloaded .litertlm model.",
                link = "https://ollama.com/download",
                where = "Settings → AI assistant → Provider: Ollama or TinyModel.",
            ),
        ),
    ),
    KeyGroup(
        title = "Translation",
        entries = listOf(
            KeyEntry(
                name = "Translation keys",
                purpose = "Gemini, Groq and Cloudflare are the same keys listed under " +
                    "AI models, so you only enter them once.",
                cost = "No extra key",
                needs = "Nothing else: MyMemory works without a key.",
                where = "Settings → Translation → Choose a module.",
                note = "Automatic tries MyMemory, Groq, Cloudflare, Gemini and " +
                    "the local model in that order.",
            ),
        ),
    ),
    KeyGroup(
        title = "Books and summaries",
        entries = listOf(
            KeyEntry(
                name = "Google Books",
                purpose = "Adds Google Books metadata to similar books and web summaries.",
                cost = "Free quota",
                needs = "A Google Cloud project with the Books API enabled.",
                steps = listOf(
                    "Open Google Cloud Console and select or create a project.",
                    "Enable the Books API for it.",
                    "Create an API key and paste it in the app.",
                ),
                link = "https://console.cloud.google.com/apis/credentials",
                linkLabel = "Open Google Cloud",
                where = "Settings → AI assistant → Google Books API key.",
                note = "Without a key Google Books is skipped, because its shared quota " +
                    "is often exhausted (429).",
            ),
        ),
    ),
    KeyGroup(
        title = "Research",
        entries = listOf(
            KeyEntry(
                name = "OpenAlex",
                purpose = "Open scholarly articles in the Science screen.",
                cost = "Free",
                needs = "A free OpenAlex account.",
                link = "https://openalex.org/login?redirect=/settings/api-key",
                where = "Science screen → OpenAlex key.",
            ),
            KeyEntry(
                name = "Europeana",
                purpose = "Cultural heritage and digitised texts in the Science screen.",
                cost = "Free",
                needs = "A free Europeana account. A shared demo key is already built in.",
                link = "https://pro.europeana.eu/page/get-api",
                where = "Science screen → Europeana key.",
            ),
            KeyEntry(
                name = "Semantic Scholar",
                purpose = "Academic papers in the Science screen.",
                cost = "Free",
                needs = "Request a free key with your email.",
                link = "https://www.semanticscholar.org/product/api",
                where = "Science screen → Semantic Scholar key.",
            ),
            KeyEntry(
                name = "CORE",
                purpose = "Open-access research papers in the Science screen.",
                cost = "Free",
                needs = "A free CORE account.",
                link = "https://core.ac.uk/services/api",
                where = "Science screen → CORE key.",
            ),
            KeyEntry(
                name = "DPLA",
                purpose = "Digital collections from US libraries in the Science screen.",
                cost = "Free",
                needs = "Request a free key from DPLA.",
                link = "https://pro.dp.la/developers/api-codex",
                where = "Science screen → DPLA key.",
            ),
            KeyEntry(
                name = "NASA ADS",
                purpose = "Astronomy, astrophysics and physics literature in the Science screen.",
                cost = "Free",
                needs = "A free NASA ADS account. The token is personal and optional: without it the app falls back to the public ADS pages.",
                link = "https://ui.adsabs.harvard.edu/user/settings/token",
                where = "Science screen → NASA ADS key.",
            ),
            KeyEntry(
                name = "Trove",
                purpose = "Australian books, newspapers, pictures and archives in the Science screen.",
                cost = "Free",
                needs = "A free National Library of Australia account.",
                link = "https://trove.nla.gov.au/about/create-something/using-api",
                linkLabel = "Get a Trove key",
                where = "Science screen → Trove key.",
            ),
            KeyEntry(
                name = "Scopus",
                purpose = "Elsevier's abstract and citation database in the Science screen.",
                cost = "Free API key with an institutional or developer account",
                needs = "An Elsevier developer account. Without a key the app falls back to the public Scopus web pages.",
                link = "https://dev.elsevier.com/apikey/manage",
                linkLabel = "Get a Scopus key",
                where = "Science screen → Scopus key.",
            ),
            KeyEntry(
                name = "The Lens",
                purpose = "Scholarly and patent search in the Science screen.",
                cost = "Free API token for scholarly use",
                needs = "A Lens account. Without a token the app falls back to the public Lens web pages.",
                link = "https://docs.api.lens.org/getting-started.html",
                where = "Science screen → The Lens key.",
            ),
            KeyEntry(
                name = "Tavily (Web-search bridge)",
                purpose = "Searches non-API historical archives and specialist websites in one unified request.",
                cost = "Free tier: 1,000 searches/month (no card)",
                needs = "A free Tavily API key (also shared with AI Settings if entered there).",
                link = "https://app.tavily.com",
                linkLabel = "Get Tavily key",
                where = "Settings → Science databases → Tavily API key (or AI Settings → Tavily API Key).",
                note = "Optional. Without a key, all free academic APIs still run and matching archives open as direct WebView links.",
            ),
            KeyEntry(
                name = "Crawl4AI",
                purpose = "Renders pages that return too little readable HTML for the clean reader.",
                cost = "Free if you self-host it",
                needs = "An endpoint URL and optional bearer token for a Crawl4AI server or Crawl4AI Cloud (crawl4ai.com).",
                link = "https://github.com/unclecode/crawl4ai",
                linkLabel = "Open Crawl4AI",
                where = "Science screen → Crawl4AI key, then open a result's Clean read.",
                note = "Optional. The clean reader uses Jsoup first and only calls Crawl4AI for thin pages.",
            ),
        ),
    ),
    KeyGroup(
        title = "Art",
        entries = listOf(
            KeyEntry(
                name = "Smithsonian",
                purpose = "Smithsonian collections in the Science search.",
                cost = "Free",
                needs = "A free api.data.gov key (name and email).",
                link = "https://api.data.gov/signup/",
                where = "Science screen → Smithsonian key.",
            ),
        ),
    ),
)

/**
 * Settings help screen: every optional key, a direct link, what is needed to
 * obtain it and where it is pasted. Keys are never shown here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiKeysGuideScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val customAiModules = remember { CustomModulesAndVaultStore(context).getCustomAiModules() }

    val groups = remember(query, customAiModules) {
        KEY_GROUPS.map { group ->
            val extra = if (group.title == "AI models") {
                customAiModules.map { mod ->
                    KeyEntry(
                        name = mod.name,
                        purpose = "Custom AI module using model ${mod.model}.",
                        cost = "Your own endpoint",
                        needs = "The API key for this module, if its provider requires one.",
                        link = mod.docsUrl.takeIf { it.isNotBlank() },
                        where = "Settings → AI & Translation → Custom AI modules → Use.",
                    )
                }
            } else {
                emptyList()
            }
            group.copy(
                entries = (group.entries + extra)
                    .distinctBy { it.name }
                    .filter { it.matches(query) },
            )
        }.filter { it.entries.isNotEmpty() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("API Keys Guide") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Every key is optional; the app works without any. Keys are stored " +
                        "encrypted on this device. Backups include them, so keep backup " +
                        "files private.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    placeholder = { Text("Search a key or service") },
                )
            }
            groups.forEach { group ->
                item(key = "group-${group.title}") {
                    Text(
                        group.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(items = group.entries, key = { "${group.title}-${it.name}" }) { entry ->
                    KeyCard(entry = entry, onOpen = { url -> openLink(context, url) })
                }
            }
            if (groups.isEmpty()) {
                item {
                    Text(
                        "No key matches \"$query\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun KeyCard(entry: KeyEntry, onOpen: (String) -> Unit) {
    val clipboard = LocalClipboardManager.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                CostBadge(entry.cost)
            }
            Spacer(Modifier.height(6.dp))
            Text(entry.purpose, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            GuideLine("You need", entry.needs)
            entry.steps.forEachIndexed { index, step ->
                Text(
                    "${index + 1}. $step",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            GuideLine("Paste it", entry.where)
            entry.link?.let { url ->
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedButton(
                        onClick = { onOpen(url) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(entry.linkLabel)
                    }
                    TextButton(
                        onClick = { clipboard.setText(AnnotatedString(url)) },
                    ) {
                        Text("Copy link")
                    }
                }
                Text(
                    url,
                    style = MaterialTheme.typography.labelSmall.copy(textDecoration = TextDecoration.Underline),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { onOpen(url) }.padding(vertical = 4.dp),
                )
            }
            entry.note?.let { note ->
                Spacer(Modifier.height(6.dp))
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GuideLine(label: String, value: String) {
    Row {
        Text(
            "$label: ",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CostBadge(cost: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            cost,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

private fun KeyEntry.matches(query: String): Boolean {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return true
    return listOf(
        name,
        purpose,
        cost,
        needs,
        where,
        link.orEmpty(),
        steps.joinToString(" "),
        note.orEmpty(),
    ).any { it.lowercase().contains(needle) }
}

private fun openLink(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }
}
