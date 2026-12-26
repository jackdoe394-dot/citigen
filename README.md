<div align="center">

<img src="docs/assets/app_icon.jpg" width="112" alt="CITIGEN App Icon" />

# CITIGEN

**An all-in-one, privacy-first Android platform for e-books, comics, AI-assisted reading, global news & PressReader, 111+ scientific & historical databases, audiobooks, live radio, and fine art.**

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)](https://github.com/jackdoe394-dot/citigen/releases/latest)
[![Built With](https://img.shields.io/badge/Built%20with-Kotlin%20%26%20Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)](#tech-stack)
[![Latest Release](https://img.shields.io/github/v/release/jackdoe394-dot/citigen?label=Download%20APK)](https://github.com/jackdoe394-dot/citigen/releases/latest)

</div>

---

**CITIGEN** is a native Android application built with Kotlin and Jetpack Compose that brings reading, AI study tools, world newspapers, academic research, audiobooks, live radio, and fine art into one clean, local-first workspace—with **no user accounts, no tracking, and no embedded API keys**.

---

## 📸 Screenshots

<div align="center">

| Command Deck (Home) | Bookshelf & Library | Global News & PressReader |
| :---: | :---: | :---: |
| <img src="docs/screenshots/01_home.jpg" width="260" alt="Command Deck Home Screen" /> | <img src="docs/screenshots/02_library.jpg" width="260" alt="Bookshelf Library Screen" /> | <img src="docs/screenshots/03_news_pressreader.jpg" width="260" alt="Newspapers and PressReader" /> |

| Find Free Books | Science & 111+ Databases | AI Reading Companion |
| :---: | :---: | :---: |
| <img src="docs/screenshots/04_find_books.jpg" width="260" alt="Find Books Screen" /> | <img src="docs/screenshots/05_science.jpg" width="260" alt="Science Search Screen" /> | <img src="docs/screenshots/06_reading_companion.jpg" width="260" alt="AI Reading Companion" /> |

| Standalone AI Assistant | Live Internet Radio | Audiobooks |
| :---: | :---: | :---: |
| <img src="docs/screenshots/07_ai_assistant.jpg" width="260" alt="AI Assistant Screen" /> | <img src="docs/screenshots/08_radio.jpg" width="260" alt="Internet Radio Screen" /> | <img src="docs/screenshots/09_audiobooks.jpg" width="260" alt="Audiobooks Screen" /> |

| Reader Settings & Themes |
| :---: |
| <img src="docs/screenshots/10_settings.jpg" width="260" alt="Reader Settings Screen" /> |

</div>

---

## ✨ What You Can Do With CITIGEN

### 📚 Multi-Format E-Book, Document & Comic Reader
* **Wide Format Support** — Read **EPUB** (Readium Kotlin Toolkit 3.0), **PDF** (PDFium & KitePDF), **DjVu** (DjVuLibre), **MOBI**, **FB2**, **CHM**, **DOC / DOCX** (Apache POI), **HTML**, **Markdown**, **TXT**, and **ZIP** archives.
* **Dedicated Comic Reader** — Native support for **CBZ**, **CBR**, and **CB7** comic book archives.
* **Automatic OCR for Scanned Books** — On-device optical character recognition powered by **Tesseract Android** automatically builds a searchable, reusable text layer for scanned PDFs and DjVu books so text selection, search, and AI summaries work seamlessly.
* **Rich Reading Experience** — Page-curl animations, radial quick-action menu, thumbnail grid, scrub preview, bookmarks, highlights, and a Table of Contents drawer.
* **Deep Visual Customization** — 21 curated themes, custom color spectrum controls, custom fonts, typography tuning, and English / Romanian localization.

### 🤖 AI Reading Companion, Translation & Study Assistant
* **Whole-Book & Page-Level AI** — Ask questions about any open book (including scanned PDFs and DjVu documents) with clickable page citations, instant **whole-book summaries**, **character guides**, and **similar book recommendations**.
* **Full-Book Translation** — Translate passages, pages, or entire books in the background with live progress tracking and exportable **translated EPUBs**.
* **Standalone AI Hub & Voice Input** — Chat with a built-in AI assistant supporting voice dictation and saved notes.
* **BYOK & On-Device AI** — Connect your own keys (Gemini, OpenRouter, Groq, Cloudflare AI, NVIDIA NIM, OpenAI-compatible, or Kilo Auto Free) with automatic provider rotation and encrypted local storage (`SecretStore`)—or run models completely offline with **Google LiteRT-LM**.

### 🌍 Global World News & Built-In PressReader
* **Integrated PressReader Access** — **PressReader is built directly into the News section.** If you have a **public library card and PIN** (or a PressReader account), you can sign in right inside CITIGEN to read full digital newspapers and magazines from around the world in one place.
* **Global Newspaper Feeds** — Browse curated international papers with Flipboard-style topic grouping, List/Grid/Flip views, automatic cross-source deduplication, and toggleable feed discovery by country and category.
* **Clean Reading & In-App Translation** — Read articles in distraction-free Readability mode or a JavaScript-off privacy WebView, and translate foreign-language articles directly inside the app.
* **Custom Feeds & Archive Search** — Discover and import **RSS / OPML** feeds, search global archives via **GDELT** and **CommonCrawl**, and refresh feeds automatically in the background.

### 🔬 Science & Academic Research (111+ Searchable Databases)
CITIGEN includes a full academic search engine and research directory spanning **111+ databases**—combining **40 direct-API scholarly catalogs** with **71+ curated historical, museum, archaeological, and primary-source collections**.

* **Smart Academic Search** — Supports **Boolean queries**, **BM25 relevance ranking**, automatic cross-database deduplication, and **PDF-first** sorting.
* **Open-Access PDFs & Citations** — Enriches articles via **Unpaywall**, copies formatted **APA** and **BibTeX** citations in one tap, discovers related literature with **citation snowballing**, renders web articles directly to PDF, and imports papers straight into your library.

#### Databases You Can Search Inside CITIGEN

| Discipline | Included Databases & Collections |
| :--- | :--- |
| **General Science, Papers & Preprints** | OpenAlex, Crossref, OpenAIRE, DOAJ, CORE, arXiv, Semantic Scholar, Zenodo, BASE, OpenEdition, ERIC, Scholarpedia, Scopus, The Lens, LISTA, RePEc / IDEAS |
| **Medicine, Biology, Chemistry & Physics** | PubMed, Europe PMC, bioRxiv / medRxiv, ClinicalTrials.gov, PubChem, NASA ADS, GWOSC, GBIF, Catalogue of Life, IUCN Red List, Ecological Society of America |
| **Law, Government & Historic Press** | Federal Register, SCOTUS Docket, Chronicling America, DPLA, Trove (NLA Australia), ANNO (Austrian Newspapers Online), Delpher, British Newspaper Archive, Welsh Newspapers Online, Proceedings of the Old Bailey, Avalon Project |
| **World History, Classics & Ancient Near East** | Perseus Digital Library, ToposText, Theoi Greek Mythology, Pleiades Gazetteer, CDLI (Cuneiform Digital Library), ORACC, ETCSL (Oxford), SEAL (Early Akkadian Literature), Ur Online, Hethitologie Portal Mainz, Achemenet, Encyclopaedia Iranica, UCLA Encyclopedia of Egyptology, Digital Egypt for Universities, Deir el-Medina Database, Papyri.info, World History Encyclopedia, Monumenta Germaniae Historica |
| **Archaeology, Museums & Cultural Heritage** | British Museum Collection, Met Museum Open Access, Smithsonian (NMAI & Arctic Studies Center), Europeana, World Digital Library (Library of Congress), Open Context, tDAR (Digital Archaeological Record), DINAA, ARIADNEplus, RAN / cIMeC (Romania), MayaArch3D, FAMSI (LACMA), INAH Mediateca, Dumbarton Oaks Pre-Columbian, Museo Larco Online Catalog, Zamani Project, Aluka African Cultural Heritage, Bishop Museum Collections, AIATSIS Collections |
| **Asia, Europe, Americas & Oceania Archives** | Chinese Text Project, CHGIS (Harvard), CBDB (Harvard), International Dunhuang Programme, TÜRIK BITIG, TITUS (Frankfurt), GRETIL (Göttingen), IGNCA Digital Archives, Harappa.com, Nabunken Site Reports, Korean History Database, Foundation for Ainu Culture, Angkor Database (EFEO), SEAlang Library, CELT (University College Cork), Heimskringla, Skaldic Project, SKVR (Finnish Oral Poetry), Encyclopédie Berbère, Biblioteca Digital Curt Nimuendajú, Te Ara (New Zealand), Ulukau Hawaiian Library, Gallica (BnF), HathiTrust, e-codices, DigiVatLib, Digital Bodleian, Endangered Archives Programme, Digibuc, Biblioteca Digitală Națională, Hungaricana |
| **Religion, Mythology, Folklore & Open Data** | Database of Religious History (UBC), Berezkin's Folklore & Mythology Catalogue, Avesta.org (Zoroastrian Archives), Sefaria, Wisdom Library, SuttaCentral, 84000: Tibetan Buddhist Canon, Internet Sacred Text Archive, Native Languages of the Americas (Legends), Folklore.ee, Folklore & Mythology Texts (Pitt), Mythopedia, eHRAF World Cultures, JSTOR Open Access, Project Gutenberg (Mythology & Folklore), GitHub Open Research Repos (Awesome Digital History, PerseusDL, Open Greek & Latin, CDLI Data, MicroPasts) |

> *Most sources work immediately with no setup. Optional personal API keys can be added in **Settings → Science Databases & Academic Access** for expanded providers such as Scopus, The Lens, NASA ADS, Semantic Scholar, Smithsonian, Europeana, and Trove.*

### 🔍 Find Books & Open Catalogs
* Search and download free public-domain and open-access books from **Project Gutenberg**, **Standard Ebooks**, **Open Library**, **Internet Archive**, **OAPEN**, **DOAB**, and custom **OPDS 1.2 / 2.0** catalogs—with automatic download queueing and library duplicate matching.

### 🎧 Audiobooks, Live World Radio & Text-to-Speech
* **Audiobooks** — Stream or download free classic recordings (LibriVox / Internet Archive) and local audiobooks with background playback via **AndroidX Media3 / ExoPlayer**.
* **Internet Radio** — Stream live global stations (including SomaFM and discoverable feeds) with mirror failover, HLS support, favorites, and audio effects.
* **Text-to-Speech (TTS)** — Listen to any book hands-free with a persistent mini-player.

### 🖼️ Fine Art Gallery, Dictionaries & Study Tools
* **Art Explorer & Automated Wallpapers** — Browse curated fine art collections with local caching, scheduled wallpapers, and artwork-driven accent themes.
* **Offline & Online Dictionaries + Vocabulary Builder** — Tap any word inside a book for instant definitions (**dexonline.ro**, **Wiktionary**, and downloadable offline dictionaries), save words to a **Review** deck, and export lists to **CSV / JSON**.
* **Markdown Notebook, Reading Pulse & Encrypted Backups** — Track daily reading streaks, organize highlights in Markdown, scan device folders automatically, and back up your entire setup to encrypted `.ZIP` archives.

### 🔒 Privacy, Diagnostics & Keyless Auto-Updater
* **Local-First & Account-Free** — Your library, notes, vocabulary, API keys, and stats stay on your device.
* **Keyless GitHub Releases Updater** — Checks public GitHub Releases (`latest.json` and `latest.apk`) directly with zero embedded server secrets.
* **Diagnostics & Safe Mode** — Built-in Source Health monitor, crash logger, and safe-mode recovery guard.

---

## 📥 Download & Install

1. Open the [**Latest Release**](https://github.com/jackdoe394-dot/citigen/releases/latest) page.
2. Download the signed Android package (`citigen-arm64-release-signed.apk` or `latest.apk`).
3. Install the APK on any device running **Android 8.0 (API 26)** or newer.

---

## 🛠️ Build from Source

CITIGEN is developed and maintained directly on Android using **Termux** and **GitHub Actions**—no desktop PC or Android Studio is required.

* **GitHub Actions (Automated Releases):** Pushing to `main` automatically builds and signs release APKs via `.github/workflows/release-apk.yml`.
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

* **Local-First by Default:** Your books, highlights, vocabulary, and reading progress stay locally on your device.
* **Online AI & PressReader (Opt-In):** Cloud AI features are optional and use your own API keys (stored locally in encrypted storage). PressReader connects directly when you choose to sign in with your library card and PIN or PressReader account.
* **Backups, Exports & Diagnostics:** Exported backups, Markdown notebooks, vocabulary exports, and diagnostic logs may contain local library metadata or device info—store and share them privately.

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
