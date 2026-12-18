package com.citigen.reader.ui

import android.content.Context
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import com.citigen.reader.data.repository.AppLanguage
import com.citigen.reader.CitigenApp

/** Language used by all visible Compose text. Provided once by [ReaderApp]. */
val LocalAppLanguage = compositionLocalOf { AppLanguage.ENGLISH }

/**
 * Runtime translation for UI strings.
 *
 * Book content is never translated here — that is the AI assistant's job. This
 * only maps the app's own labels, buttons, dialogs and short status messages.
 */
object AppStrings {
    fun translate(source: String, language: AppLanguage): String {
        if (language == AppLanguage.ENGLISH || source.isBlank()) return source
        RomanianStrings.translations[source]?.let { return it }

        // Interpolated strings cannot be exact map keys, so translate the known
        // surrounding words while leaving names, numbers and file paths intact.
        val translated = dynamicRules.fold(source) { text, rule ->
            rule.first.replace(text, rule.second)
        }
        return translated
    }

    fun tr(context: Context, source: String): String {
        val language = runCatching {
            (context.applicationContext as? CitigenApp)
                ?.settingsRepository?.settings?.value?.language
        }.getOrNull() ?: AppLanguage.ENGLISH
        return translate(source, language)
    }

    // Only whole UI strings are matched here. Book text and AI answers must
    // never be altered, so no unanchored substring rules are used.
    private val dynamicRules: List<Pair<Regex, String>> = listOf(
        Regex("^AI assistant for (.+)$") to "Asistent AI pentru $1",
        Regex("^Served by (.+)$") to "Furnizat de $1",
        Regex("^Web search by (.+)$") to "Căutare web prin $1",
        Regex("^Search query: (.+)$") to "Interogare: $1",
        Regex("^Summaries will use (.+)\\.$") to "Rezumatele vor folosi $1.",
        Regex("^Download all \\((\\d+)\\)$") to "Descarcă toate ($1)",
        Regex("^Downloading… (\\d+)%$") to "Se descarcă… $1%",
        Regex("^(\\d+) installed$") to "$1 instalate",
        Regex("^Downloaded (\\d+) fonts\\. Tap Use to apply one\\.$") to
            "Descărcate $1 fonturi. Atinge Folosește pentru a aplica unul.",
        Regex("^Downloaded (\\d+) fonts; (\\d+) could not be downloaded\\.$") to
            "Descărcate $1 fonturi; $2 nu au putut fi descărcate.",
        Regex("^Downloaded (.+)\\. Tap Use to apply it\\.$") to
            "Descărcat $1. Atinge Folosește pentru a-l aplica.",
        Regex("^Delete (.+)$") to "Șterge $1",
        Regex("^Using (.+)$") to "Folosește $1",
        Regex("^Deleted (.+)$") to "Șters $1",
        Regex("^\"(.+)\" is now on your shelves\\.$") to "„$1” este acum pe rafturile tale.",
        Regex("^The catalogs answered with (\\d+) books, but none matched your shelf\\. Try another seed book\\.$") to
            "Cataloagele au răspuns cu $1 cărți, dar niciuna nu s-a potrivit raftului tău. Încearcă altă carte.",
        Regex("^The catalogs answered, but no close match was found for this book\\. Some sources failed: (.+)$") to
            "Cataloagele au răspuns, dar nu s-a găsit o potrivire apropiată pentru această carte. Unele surse au eșuat: $1",
        Regex("^The catalogs answered, but no close match was found for this book\\.$") to
            "Cataloagele au răspuns, dar nu s-a găsit o potrivire apropiată pentru această carte.",
        Regex("^Every summary model failed\\. (.+)$") to "Toate modelele de rezumare au eșuat. $1",
        Regex("^No catalog could be reached\\. (.+)$") to "Nu s-a putut accesa niciun catalog. $1",
        Regex("^More books like (.+)$") to "Mai multe cărți ca $1",
        Regex("^(GROQ|CLOUDFLARE WORKERS AI) works: (.+)$") to "$1 funcționează: $2",
        Regex("^(GROQ|CLOUDFLARE WORKERS AI) failed: (.+)$") to "$1 a eșuat: $2",
        Regex("^Summary model works: (.+)$") to "Modelul de rezumare funcționează: $1",
        Regex("^Summary model failed: (.+)$") to "Modelul de rezumare a eșuat: $1",
        Regex("^\"(.+)\" was added to your library\\.$") to "„$1” a fost adăugată în bibliotecă.",
        Regex("^Page (\\d+)$") to "Pagina $1",
        Regex("^Chapter (\\d+)$") to "Capitolul $1",
        Regex("^Page (\\d+) / (\\d+)$") to "Pagina $1 / $2",
        Regex("^Page (\\d+) of (\\d+)$") to "Pagina $1 din $2",
        Regex("^Chapter (\\d+) / (\\d+)$") to "Capitolul $1 / $2",
        Regex("^(\\d+) pages$") to "$1 pagini",
        Regex("^(\\d+) documents$") to "$1 documente",
        Regex("^Sort: (.+)$") to "Sortare: $1",
        Regex("^Restored (\\d+) books and (\\d+) files$") to "Restaurate $1 cărți și $2 fișiere",
        Regex("^(\\d+) day streak · (\\d+) pages today$") to "$1 zile consecutive · $2 pagini astăzi",
        Regex("^(\\d+) min · (\\d+) sessions this week$") to "$1 min · $2 sesiuni săptămâna aceasta",
        Regex("^(\\d+) sessions · (\\d+) pages tracked$") to "$1 sesiuni · $2 pagini înregistrate",
        Regex("^Scanned (\\d+) files · Found (\\d+) books$") to
            "Scanate $1 fișiere · Găsite $2 cărți",
        Regex("^Added (\\d+) · Already in library (\\d+)$") to
            "Adăugate $1 · Deja în bibliotecă $2",
        Regex("^Imported (\\d+) books\\. Found (\\d+); (\\d+) already in your library\\. (\\d+) could not be imported\\.$") to
            "Au fost importate $1 cărți. Găsite $2; $3 deja în bibliotecă. $4 nu au putut fi importate.",
        Regex("^Imported (\\d+) books\\. Found (\\d+); (\\d+) already in your library\\.$") to
            "Au fost importate $1 cărți. Găsite $2; $3 deja în bibliotecă.",
        Regex("^Imported (\\d+) books from the selected folder\\. Found (\\d+); (\\d+) already in your library\\. (\\d+) could not be imported\\.$") to
            "Au fost importate $1 cărți din dosarul selectat. Găsite $2; $3 deja în bibliotecă. $4 nu au putut fi importate.",
        Regex("^Imported (\\d+) books from the selected folder\\. Found (\\d+); (\\d+) already in your library\\.$") to
            "Au fost importate $1 cărți din dosarul selectat. Găsite $2; $3 deja în bibliotecă.",
        Regex("^Font size: (\\d+) sp$") to "Dimensiune font: $1 sp",
        Regex("^Line height: ([0-9.]+)$") to "Înălțime rând: $1",
        Regex("^OCR text layer  (\\d+)/(\\d+)$") to "Strat text OCR  $1/$2",
        Regex("^Building OCR text layer: (\\d+)/(\\d+) pages$") to "Construire strat text OCR: $1/$2 pagini",
        Regex("^Recognizing page (\\d+) of (\\d+)… You can keep reading; the text is saved for later\\.$") to
            "Recunosc pagina $1 din $2… Poți continua să citești; textul este salvat pentru mai târziu.",
        Regex("^Recognized text from (\\d+) pages\\. DOCX and TXT copies were saved to your library\\. Would you like to open one now\\?$") to
            "Text recunoscut din $1 pagini. Copiile DOCX și TXT au fost salvate în bibliotecă. Dorești să deschizi una acum?",
        Regex("^Recognized text from (\\d+) pages\\. Some exported copies could not be saved\\. Would you like to open one now\\?$") to
            "Text recunoscut din $1 pagini. Unele copii exportate nu au putut fi salvate. Dorești să deschizi una acum?",
        Regex("^From: (.+)$") to "Din: $1",
        Regex("^To: (.+)$") to "Către: $1",
        Regex("^Saved words \\((\\d+)\\)$") to "Cuvinte salvate ($1)",
        Regex("^No definition was found for \"(.+)\"\\.$") to
            "Nu a fost găsită nicio definiție pentru „$1”.",
        Regex("^Looking up \"(.+)\"…$") to "Se caută „$1”…",
        Regex("^Saved (.+) to your vocabulary\\.$") to "$1 a fost salvat în vocabular.",
        Regex("^Notes saved for (.+)\\.$") to "Note salvate pentru $1.",
        Regex("^Definition updated for (.+)\\.$") to "Definiție actualizată pentru $1.",
        Regex("^Removed (.+)\\.$") to "$1 a fost eliminat.",
        Regex("^Installing (.+)\\.\\.$") to "Se instalează $1…",
        Regex("^Installed (.+) \\((\\d+) entries\\)\\.$") to "Instalat $1 ($2 articole).",
        Regex("^(~?[\\d,~.]+) headwords$") to "$1 articole",
        Regex("^(~?[\\d,~.]+) entries$") to "$1 articole",
        Regex("^(.+) is already installed\\.$") to "$1 este deja instalat.",
        Regex("^A dictionary named \"(.+)\" is already installed\\.$") to
            "Un dicționar numit „$1” este deja instalat.",
        Regex("^Could not download the book: (.+)$") to
            "Nu s-a putut descărca cartea: $1",
        Regex("^Catalog search failed: (.+)$") to "Căutarea în catalog a eșuat: $1",
        Regex("^Could not install (.+)\\.?$") to "Nu s-a putut instala $1.",
        Regex("^Could not remove (.+)\\.?$") to "Nu s-a putut elimina $1.",
        Regex("^Saved (.+) from (.+) to your vocabulary\\.$") to
            "$1 din $2 a fost salvat în vocabular.",
        Regex("^(.+): Downloading dictionary$") to "$1: Se descarcă dicționarul",
        Regex("^(.+): Extracting dictionary$") to "$1: Se extrage dicționarul",
        Regex("^(.+): Building offline index$") to "$1: Se construiește indexul offline",
        Regex("^(.+): Saving dictionary$") to "$1: Se salvează dicționarul",
        Regex("^Imported (\\d+) words\\.$") to "Au fost importate $1 cuvinte.",
        Regex("^Reviewed (.+); next review in (.+)$") to
            "$1 a fost repetat; următoarea repetare în $2",
        Regex("^Note: (.+)$") to "Notă: $1",
        Regex("^Used (.+)$") to "Folosit $1",
        Regex("^Definitions and full entries open on (.+)\\.$") to
            "Definițiile și articolele complete se deschid pe $1.",
        Regex("^([A-Z]{2,3}) · streak (\\d+) · (\\d+) reviews$") to
            "$1 · serie $2 · $3 repetări",
        Regex("^Total words: (\\d+)$") to "Total cuvinte: $1",
        Regex("^New: (\\d+) · Learning: (\\d+) · Learned: (\\d+)$") to
            "Noi: $1 · În învățare: $2 · Învățate: $3",
        Regex("^Due now: (\\d+) · Reviews today: (\\d+)$") to
            "De repetat acum: $1 · Repetări astăzi: $2",

        // Scientific articles and downloaded papers
        Regex("^Downloaded papers \\((\\d+)\\)$") to "Articole descărcate ($1)",
        Regex("^(\\d+) downloaded PDFs$") to "$1 PDF-uri descărcate",
        Regex("^Cleared (\\d+) papers$") to "Șterse $1 articole",
        Regex("^Cleared (\\d+) paper$") to "Șters $1 articol",
        Regex("^Deleted \\\"(.+)\\\"$") to "Șters „$1”",
        Regex("^\\\".+\\\" will be removed from storage and your library\\.$") to
            "Va fi eliminat din stocare și din bibliotecă.",
        Regex("^This permanently deletes (\\d+) PDFs \\((.+)\\) and removes them from your library\\.$") to
            "Aceasta șterge definitiv $1 PDF-uri ($2) și le elimină din bibliotecă.",

        // Daily in-app artwork dynamic messages
        Regex("^Showing \"(.+)\" in the app$") to "„$1” este afișată în aplicație",
        Regex("^Saved \"(.+)\" to favourites$") to "„$1” a fost salvată la favorite",
        Regex("^Loaded (\\d+) artworks$") to "Au fost încărcate $1 opere de artă",
        Regex("^Loaded (\\d+) artworks from Met and Art Institute$") to
            "Au fost încărcate $1 opere de artă de la Met și Art Institute",
        Regex("^Loaded (\\d+) Art Institute artworks$") to
            "Au fost încărcate $1 opere de artă de la Art Institute",

        // Batch A — Local TinyModel device compatibility
        Regex("^(.+?) \\(unsupported\\) · (.+) RAM \\((.+) free\\) · (.+) storage free · (\\d+) cores$") to
            "$1 (necompatibil) · $2 RAM ($3 liber) · $4 stocare liberă · $5 nuclee",
        Regex("^(.+) · (.+) RAM \\((.+) free\\) · (.+) storage free · (\\d+) cores$") to
            "$1 · $2 RAM ($3 liber) · $4 stocare liberă · $5 nuclee",
        Regex("^Requires a 64-bit \\(arm64-v8a\\) processor\\. Detected: (.+)\\.$") to
            "Necesită un procesor pe 64 de biți (arm64-v8a). Detectat: $1.",
        Regex("^Needs at least (\\d+) GB RAM \\(device reports (.+)\\)\\.$") to
            "Necesită cel puțin $1 GB RAM (dispozitivul raportează $2).",
        Regex("^Needs (.+) free \\((.+) available\\)\\.$") to
            "Necesită $1 liber ($2 disponibil).",
        Regex("^Low free RAM right now \\((.+) free\\)$") to
            "RAM liber redus acum ($1 liber)",
        Regex("^Partial download saved \\((\\d+)%\\)\\. Tap Resume\\.$") to
            "Descărcare parțială salvată ($1%). Atinge Continuă.",
        Regex("^Resuming (.+) in the background\\.$") to
            "Se reia descărcarea $1 în fundal.",
        Regex("^Downloading (.+) in the background\\.$") to
            "Se descarcă $1 în fundal.",
        Regex("^Loading (.+) offline…$") to "Se încarcă $1 offline…",
        Regex("^Running an offline test on (.+)…$") to "Se testează offline $1…",
        Regex("^Could not test (.+): (.+)$") to "Nu s-a putut testa $1: $2",
        Regex("^Selected (.+), but it did not start: (.+)$") to "Selectat $1, dar nu a pornit: $2",
        Regex("^Paused at (\\d+)% — tap Download to resume$") to "Pauză la $1% — atinge Descarcă pentru a relua",

        // Navigation, Downloads & Background Scan
        Regex("^Downloaded \"(.+)\" — saved to library\\.$") to "„$1” a fost descărcată — salvată în bibliotecă.",
        Regex("^Background scan complete: all (\\d+) books are already in your library\\.$") to
            "Scanare în fundal finalizată: toate cele $1 cărți sunt deja în bibliotecă.",
        Regex("^Added 1 new book in background(.*)$") to "Adăugată 1 carte nouă în fundal$1",
        Regex("^Added (\\d+) new books? in background(.*)$") to "Adăugate $1 cărți noi în fundal$2",
        Regex("^Scanning · \\+(\\d+) added$") to "Se scanează · +$1 adăugate",
        Regex("^Scanning \\((\\d+) found\\)$") to "Se scanează ($1 găsite)",

        // Reader (EPUB / PDF / DjVu)
        Regex("^EPUB file not found: (.+)$") to "Fișierul EPUB nu a fost găsit: $1",
        Regex("^The imported file is missing: (.+)$") to "Fișierul importat lipsește: $1",
        Regex("^Page (\\d+) of (\\d+) \\((\\d+)%\\)$") to "Pagina $1 din $2 ($3%)",
        Regex("^Page (\\d+) / (\\d+) \\((\\d+)%\\)$") to "Pagina $1 / $2 ($3%)",
        Regex("^Page (\\d+) \\((\\d+)%\\)$") to "Pagina $1 ($2%)",
        Regex("^Collecting text from all (\\d+) pages…$") to "Se colectează textul din toate cele $1 pagini…",
        Regex("^Could not save translation: (.+)$") to "Nu s-a putut salva traducerea: $1",
        Regex("^Results \\((\\d+)\\)$") to "Rezultate ($1)",
        Regex("^Translating the first (\\d+) characters of this page\\.\\.\\.$") to
            "Se traduc primele $1 caractere ale acestei pagini…",

        // Radio, Audiobooks & TTS
        Regex("^Using built-in stations \\((.+)\\)\\.$") to "Se folosesc posturile integrate ($1).",
        Regex("^No playable stream URLs found for (.+)$") to "Nu s-au găsit fluxuri audio redabile pentru $1",
        Regex("^Stream dropped\\. Reconnecting in (\\d+)s…$") to "Flux întrerupt. Reconectare în $1s…",
        Regex("^Station offline \\((.+)\\)\\. Try another station\\.$") to "Post indisponibil ($1). Încearcă alt post.",
        Regex("^Imported 1 station into Favorites\\.$") to "S-a importat 1 post la Favorite.",
        Regex("^Imported (\\d+) stations? into Favorites\\.$") to "S-au importat $1 posturi la Favorite.",
        Regex("^Playback error: (.+)$") to "Eroare de redare: $1",
        Regex("^No playable audio tracks found for (.+)$") to "Nu s-au găsit piste audio redabile pentru $1",
        Regex("^Part (\\d+) of (\\d+)$") to "Partea $1 din $2",

        // Find Books, Exports, Translations & Background Workers
        Regex("^Could not look for a download: (.+)$") to "Nu s-a putut căuta o descărcare: $1",
        Regex("^\"(.+)\" was added to the download queue\\.$") to "„$1” a fost adăugată în coada de descărcare.",
        Regex("^Could not add the book to the queue: (.+)$") to "Nu s-a putut adăuga cartea în coadă: $1",
        Regex("^Switched to (.+) Resuming from saved checkpoint…$") to "Comutat la $1 Se reia din punctul salvat…",
        Regex("^(.+) is installed\\.$") to "$1 a fost instalat.",
        Regex("^Recognized page (\\d+) of (\\d+)$") to "Pagină recunoscută $1 din $2",
        Regex("^Saved (.+)$") to "Salvat: $1",
        Regex("^Could not save (.+)$") to "Nu s-a putut salva $1",
        Regex("^Preparing (.+)$") to "Se pregătește $1",
        Regex("^Translating (.+)$") to "Se traduce $1",
        Regex("^Tap to read: (.+)$") to "Atinge pentru a citi: $1",
        Regex("^(.+) failed$") to "$1 a eșuat",

        // Art (Arkivism), News & Science
        Regex("^Synced (\\d+) Arkivism artworks \\(rotates every 6h\\)$") to
            "Sincronizate $1 lucrări Arkivism (rotație la 6h)",
        Regex("^Shuffled rotation • Showing \"(.+)\"$") to "Rotație aleatorie • Se afișează „$1”",
        Regex("^Applied \"(.+)\" to Home & Library$") to "„$1” a fost aplicată pe Acasă și Bibliotecă",
        Regex("^All (.+) stories$") to "Toate articolele din $1",
        Regex("^Searching (.+)…$") to "Se caută în $1…",
        Regex("^(.+) citation copied$") to "Citare $1 copiată",
    )
}

@Composable
fun LocalizedText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    val language = LocalAppLanguage.current
    MaterialText(
        text = AppStrings.translate(text, language),
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
        style = style,
    )
}

@Composable
fun LocalizedText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    MaterialText(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
        style = style,
    )
}
