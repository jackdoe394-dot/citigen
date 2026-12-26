<div align="center">

# 📖 CITIGEN

**An all-in-one, privacy-first Android platform for e-books, comics, global news, scientific research, audiobooks, live radio, fine art, and AI-assisted reading.**

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)](https://github.com/jackdoe394-dot/citigen/releases/latest)
[![Built With](https://img.shields.io/badge/Built%20with-Kotlin%20%26%20Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](#tech-stack)
[![Latest Release](https://img.shields.io/github/v/release/jackdoe394-dot/citigen?label=Download%20APK)](https://github.com/jackdoe394-dot/citigen/releases/latest)

</div>

---

**CITIGEN** is a native Android application built with Kotlin and Jetpack Compose that brings reading, research, world journalism, audio, art, and AI study tools into one unified, local-first workspace—with no accounts, no tracking, and no embedded API keys.

---

## ✨ What You Can Do With CITIGEN

### 📚 Multi-Format E-Book, Document & Comic Reader
* **Wide Format Support** — Read **EPUB** (Readium Kotlin Toolkit 3.0), **PDF** (PDFium & KitePDF), **DjVu** (DjVuLibre), **MOBI**, **FB2**, **CHM**, **DOC / DOCX** (Apache POI), **HTML**, **Markdown**, **TXT**, and **ZIP** archives.
* **Dedicated Comic Reader** — Native support for **CBZ**, **CBR**, and **CB7** comic book archives.
* **Built-In OCR for Scanned Books** — Optical character recognition powered by **Tesseract Android** with cached OCR text layers and scanned-book conversion.
* **Rich Reading Controls** — Page-curl animations, radial quick-action menu, page thumbnail browser, scrub preview, page-jump dialog, text highlighting, bookmarks, and a Table of Contents drawer.
* **Deep Customization** — Multiple visual themes (Light, Dark, Sepia, Sci-Fi, Aurora, and dynamic Artwork Accent), custom font catalog & font search, typography controls, and English/Romanian localization.

### 🤖 AI Reading Companion, Translation & Study Assistant
* **AI Book Translation** — Translate passages, pages, or **entire books** in the background with live progress tracking and exportable **translated EPUBs**.
* **Find Information Within the Book** — Ask questions about what you are reading and locate specific facts, concepts, or details directly from the book's content.
* **Instant Summaries** — Generate clear summaries of chapters, sections, or whole books to review or catch up fast.
* **Character Presentations & Guides** — Get structured breakdowns of characters, roles, and relationships in complex or long-running books.
* **Discover Similar Books** — Use AI and similarity matching to find related books by the **same author** or on **similar subjects and themes**.
* **Standalone AI Hub & Voice Input** — Use a general-purpose AI assistant with saved notes and microphone voice input.
* **Bring Your Own Key (BYOK) & On-Device AI** — Connect your own cloud AI providers with automatic multi-provider rotation, circuit-breaker protection, cooldown handling, a built-in API Keys Guide, and encrypted local key storage (`SecretStore`)—or run local models on-device with **Google LiteRT-LM**.

### 🌍 Global World News & Digital Newspapers
* **News From Around the World** — Browse a curated global newspaper and magazine catalog with Flipboard-style topic grouping, freshness ranking, and duplicate detection.
* **Newspaper Reading Views** — Read articles in a folding-paper pager, PressReader-style view, clean Readability mode, or a JavaScript-off privacy WebView.
* **In-App News Translation** — Translate international articles directly inside the news reader with local translation caching.
* **Deep Global News Search & Feeds** — Search global news archives via **GDELT** and **CommonCrawl**, discover and import **RSS / OPML** feeds, and refresh feeds automatically in the background.

### 🔍 Find Books & Open Catalogs
* **Built-In Book Discovery** — Search, browse, and download free public-domain and open-access books from **Project Gutenberg**, **Internet Archive**, and custom **OPDS 1.2 / 2.0** catalogs.
* **Download Queue & Library Matching** — Queue downloads cleanly, parse book series automatically, and see which titles are already in your local library.

### 🔬 Science, Academic Papers & Research Directory
* **Scientific Article Search** — Search academic literature with **Boolean query support**, **BM25 relevance scoring**, and automatic deduplication.
* **Open-Access & Citation Tools** — Enrich papers via **Unpaywall**, format academic citations, explore related work with **citation snowballing**, read in a clean article view, or render web articles directly to PDF.
* **Downloaded Papers & Research Directory** — Organize downloaded papers in a dedicated library, import them straight into your reader, and explore curated primary sources, civilization facts, and research notes.

### 🎧 Audiobooks, World Radio & Text-to-Speech
* **Audiobooks** — Dedicated audiobook library and background player powered by **AndroidX Media3 / ExoPlayer**, complete with saved playback progress and custom audio sources.
* **Live World Radio** — Stream radio stations directly in the app with stream quality selection and built-in audio effects.
* **Text-to-Speech (TTS)** — Listen to your books hands-free with background TTS playback and a persistent mini-player.

### 🖼️ Fine Art Gallery & Dynamic Wallpapers
* **Art Explorer** — Browse curated fine art collections and **Arkivism** imports with local image caching.
* **Automated Art Wallpapers** — Set artworks as your wallpaper automatically on a schedule and adapt the app's accent colors to the artwork.

### 📕 Dictionaries, Vocabulary Builder, Notebook & Analytics
* **Offline & Online Dictionaries** — Download offline dictionaries, look up definitions via **Wiktionary**, tap words inside any book for instant definitions, or use the standalone dictionary.
* **Vocabulary Builder** — Save new words while reading, practice them in a dedicated **Review** tab, track learning stats, and import/export word lists (**CSV / JSON**).
* **Markdown Notebook & Reading Stats** — Organize notes and highlights in a Markdown notebook, track reading streaks and goals, scan your device automatically for books, auto-fetch covers, and back up/restore your library locally.

### 🔒 Privacy, Reliability & Keyless Auto-Updater
* **Local-First & Account-Free** — Your library, notes, vocabulary, and stats stay on your device in a Room database.
* **Keyless GitHub Releases Updater** — Checks public GitHub Releases (`latest.json` and `latest.apk`) directly with zero embedded server secrets.
* **Built-In Diagnostics & Safe Mode** — Includes a Source Health monitor, crash logger, and safe-mode recovery guard.

---

## 📥 Download & Install

1. Open the [**Latest Release**](https://github.com/jackdoe394-dot/citigen/releases/latest) page.
2. Download the signed Android package (`citigen-arm64-release-signed.apk` or `latest.apk`).
3. Install the APK on any device running **Android 8.0 (API 26)** or newer.

---

## 🛠️ Build from Source

CITIGEN is developed and maintained directly on Android using **Termux** and **GitHub Actions**—no desktop PC or Android Studio is required.

* **GitHub Actions (Automated Releases):** Push to `main` to automatically compile and sign release APKs via `.github/workflows/release-apk.yml`.
* **On-Device in Termux:** Clone the repository in Termux with OpenJDK and `aapt2` installed, then run:

~~~bash
git clone https://github.com/jackdoe394-dot/citigen.git
cd citigen
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
~~~

* **Desktop CLI / IDE (Optional):** Standard `./gradlew :app:assembleDebug` or importing into Android Studio also works.

---

## 🛡️ Privacy & Data

* **Local-First by Default:** Your books, annotations, vocabulary, and reading progress stay locally on your device.
* **Online AI Providers (Opt-In):** Cloud AI features are optional and require your own API key (encrypted locally via `SecretStore`). When used for translation, summaries, character guides, in-book Q&A, or book discovery, submitted text is sent directly to your configured provider under that provider's privacy policy.
* **Backups, Exports & Diagnostics:** Exported backups, Markdown notebooks, vocabulary exports, and diagnostic reports may contain local library metadata, annotations, or device details—store and share them privately.

---

## 📦 Tech Stack

* **UI & Core:** Kotlin, Jetpack Compose (`compose-bom:2026.06.00`), Material 3, Material Color Utilities, Navigation Compose
* **Data & Background:** Room `2.8.5` (KSP), DataStore `1.1.7`, WorkManager `2.12.0`, Kotlin Coroutines & Serialization
* **Document & Media Engines:** Readium Kotlin Toolkit `3.0.0`, PDFium (`ahmer-pdfium` / `kitepdf-pdf`), DjVuLibre, Tesseract `5.5.0`, Apache POI `5.2.5`, Junrar, jchmlib, CommonMark, Media3 / ExoPlayer `1.3.1`
* **AI & Web:** LiteRT-LM `0.18.0`, OkHttp `4.12.0`, Coil `2.7.0`, Jsoup `1.18.3`, Readability4J, RSS-Parser, PageCurl

For complete library attributions, license details, and design references, see [**THIRD_PARTY_NOTICES.md**](THIRD_PARTY_NOTICES.md).

---

## ⚖️ License

CITIGEN is free and open-source software licensed under the **GNU General Public License v3.0 (GPL-3.0)**.  
See [**LICENSE**](LICENSE) for the full license text.
