> **Note:** This is a historical architecture/planning document. See [README.md](README.md) for current features and dependencies.

# CITIGEN — implementation plan

## Goal

Build a native Android reader that can import and read local books/documents in the formats users expect from a premium reader: `txt`, `doc`, `docx`, `html`, `pdf` and `epub`.

The code in this repository is the **foundation and first runnable slice**, not a finished clone of ReadEra Premium. It intentionally keeps heavy/commercial features (cloud sync, subscriptions, DRM, full annotation UI) in later phases.

## What is implemented now

- Native Android app, Kotlin 2.0 + Jetpack Compose, Material 3, minSdk 26.
- File import through the Android Storage Access Framework (SAF), including "open with" from other apps.
- Local library backed by Room: title, author, format, progress, page/chapter counts.
- Reader with:
  - table of contents / page list drawer,
  - bookmarks at chapter/page locations,
  - in-book search for text-based formats,
  - theme (system/light/dark/sepia), font size, line height, serif/sans font,
  - basic text-to-speech toggle.
- Independent parsers behind one `DocumentParser` interface.

## Architecture

```
UI (Compose)
  LibraryScreen ─┐
  ReaderScreen  ─┼─ ViewModels ─ Repositories ─ Room / files / TextToSpeech
  SettingsScreen┘                     │
                                      └─ DocumentParserRegistry
                                           ├─ Txt
                                           ├─ Html (Jsoup)
                                           ├─ Docx (ZIP + XML)
                                           ├─ Epub (container.xml + OPF + spine)
                                           ├─ Pdf (PdfRenderer)
                                           └─ Doc (stub → Phase 2)
```

Key files:

| Area | Path |
| --- | --- |
| App container | `app/src/main/java/com/example/readeralite/ReadEraApp.kt` |
| Navigation | `.../ui/ReaderApp.kt` |
| Screens | `.../ui/LibraryScreen.kt`, `ReaderScreen.kt`, `SettingsScreen.kt` |
| Reader components | `.../ui/components/` |
| ViewModels | `.../viewmodel/` |
| Repositories | `.../data/repository/` |
| Room database | `.../data/db/` |
| Parsers | `.../reader/` |

## Format support matrix

| Format | Status | Implementation | Notes |
| --- | --- | --- | --- |
| TXT | Working | Custom line/heading parser | UTF-8; heading detection for chapters |
| HTML / XHTML | Working | Jsoup + WebView | Scripts disabled; CSS sanitized by safelist |
| DOCX | Working | ZIP + `word/document.xml` XML | Paragraphs, headings, core metadata |
| EPUB | Working | ZIP + `container.xml` + OPF spine | Renders XHTML spine items in WebView |
| PDF | Working (render only) | Android `PdfRenderer` | Page rendering and page navigation; no text layer/search yet |
| DOC | Stub | Returns a clear "not implemented" message | Needs Apache POI HWPF or converter — Phase 2 |
| DJVU | Stub | Returns a clear "not implemented" message | Needs native DjVuLibre rendering (JNI) or converter — Phase 2 |

## Phases

### Phase 0 — Foundation (done here)

- Gradle project, Kotlin/Compose/Material 3, Room, KSP, Jsoup.
- SAF import into app-internal storage.
- Book model and persistence.
- One parser per format and a unified reader document model.

### Phase 1 — Core reading experience (done here)

- Library list with progress.
- Unified reader screen with contents/bookmarks drawer.
- Text, HTML/EPUB and PDF rendering paths.
- Search over plain text.
- Bookmarks and theme/typography settings.

### Phase 2 — Premium parity (next)

1. **Legacy DOC** — integrate Apache POI `poi-scratchpad` HWPF behind `DocDocumentParser`, or convert server-side. Keep the parser interface unchanged.
2. **DjVu** — bundle native DjVuLibre libraries and add a JNI renderer/parser behind `DjvuDocumentParser`, or convert server-side. Keep the parser interface unchanged.
3. **PDF upgrade** — replace/augment `PdfRenderer` with PDFium for broader PDF support, add text-layer extraction, search and reflow.
4. **Annotations** — add text selection → highlights/notes UI using the existing `Highlight` entity; add colored markers in the drawer.
5. **Pagination** — real page-based layout for text/EPUB instead of continuous scroll, with page numbers and page-turn animations.
6. **TTS** — chunked continuous speech across chapters, play/pause, speed and voice selection; replace the current first-4000-character implementation.
7. **Volume keys / keyboard** — wire `volumeKeysTurnPages` via `onKeyDown` in `MainActivity` and forward to `ReaderViewModel`.
8. **Import improvements** — OPDS/catalog browsing, ZIP batches, "open containing folder" bookmarks, duplicate detection by checksum.

### Phase 3 — Polish and product features

- Cloud backup/sync (Room ↔ remote; conflict resolution).
- Subscription/premium gating if required.
- Advanced EPUB: CSS, embedded fonts, external links, bookmarks by CFI.
- Accessibility pass: TalkBack labels, larger fonts, reduced motion.
- Instrumented tests with sample fixtures for every format.

## Build and run

This environment has no JDK/Gradle, so the project could not be compiled here. On a desktop with Android Studio or a local JDK:

1. Open `/root/projects/ReadEraLite` in Android Studio (Ladybug or newer).
2. Let Gradle sync; Android Studio will generate the Gradle wrapper jar if missing.
3. Run the `app` configuration on a device/emulator with API 26+.
4. Tap **Import** or open a file from another app via **Share / Open with**.

Command line alternative (requires a local Gradle installation):

```bash
cd ReadEraLite
gradle :app:installDebug
```

## Known limitations of the current slice

- `.doc` and `.djvu` are not parsed/rendered yet.
- PDF search and PDF text selection are not implemented.
- Text-to-speech reads only the first 4000 characters of the current chapter.
- `volumeKeysTurnPages` is persisted but not yet wired to key events.
- Highlights are stored in Room but there is no selection UI yet.
- No cloud sync, no DRM, no subscription flow.
- EPUB rendering uses sanitized XHTML in WebView; complex CSS/JS is intentionally dropped.

## Testing strategy for Phase 2

- Unit tests: each parser against a small fixture (`sample.txt`, `sample.html`, `sample.docx`, `sample.epub`, `sample.pdf`).
- Room migration tests when schema changes.
- Compose UI tests for library import and reader navigation.
- Manual device matrix: API 26, 30, 35; phone + tablet; dark/sepia themes.
