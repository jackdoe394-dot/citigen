# Third-party notices

Many thanks to the open-source maintainers, researchers, and contributors behind the GitHub repositories and libraries below—their work, engines, curated archives, and ideas made the features implemented in CITIGEN possible.

## Liseur

Liseur is used as a design reference only. Its source is MIT licensed:

> MIT License
>
> Copyright (c) 2026 chmouel
>
> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the "Software"), to deal
> in the Software without restriction, including without limitation the rights
> to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
> OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
> SOFTWARE.

CITIGEN adaptations inspired by Liseur:

- Home dashboard / continue-reading selection (`domain/LibraryIntelligence.kt`)
- Accent-insensitive library search and stable sorting (`domain/LibraryIntelligence.kt`)
- Reading-session concepts retained as future design notes
- Markdown notebook export (`domain/NotebookExport.kt`)
- Exact-snapshot page-curl behavior in `EpubReaderActivity.kt` (earlier work)

ReadEra is a proprietary application; only publicly documented behavior was
used as inspiration. No ReadEra source code was available or copied.

---

## Open-Source Dependencies

CITIGEN relies on the following open-source libraries declared in `app/build.gradle.kts`. Full license texts are available at each upstream project repository.

| Component | License | Artifact / Source |
| :--- | :--- | :--- |
| **AndroidX, Jetpack Compose, Room, WorkManager, DataStore, Media3, WebKit** | Apache-2.0 | `androidx.*` |
| **Kotlin Coroutines & Serialization** | Apache-2.0 | `org.jetbrains.kotlinx` |
| **Readium Kotlin Toolkit** | BSD-3-Clause | `org.readium.kotlin-toolkit` |
| **DjVuLibre (axet)** | GPL-2.0-or-later | `com.github.axet:djvulibre` |
| **PDFium / Ahmer PDF Viewer** | Apache-2.0 / BSD-3-Clause | `io.github.ahmerafzal1:ahmer-pdfium`, `ahmer-pdfviewer` |
| **KitePDF** | Apache-2.0 | `io.github.yuroyami:kitepdf-pdf` |
| **Tesseract Android** | Apache-2.0 | `dev.ffmpegkit-maintained:tesseract-android` |
| **LiteRT-LM Android** | Apache-2.0 | `com.google.ai.edge.litertlm:litertlm-android` |
| **Apache POI & Scratchpad** | Apache-2.0 | `org.apache.poi` |
| **Junrar** | UnRAR License | `com.github.junrar:junrar` |
| **jchmlib** | LGPL-2.1 | `com.github.chimenchen:jchmlib` |
| **mobi-api4java** | Apache-2.0 | `com.github.csshuai:mobi-api4java` |
| **CommonMark** | BSD-2-Clause | `org.commonmark:commonmark` |
| **Jsoup** | MIT | `org.jsoup:jsoup` |
| **Readability4J** | Apache-2.0 | `net.dankito.readability4j:readability4j` |
| **RSS-Parser** | Apache-2.0 | `com.prof18.rssparser:rssparser` |
| **OkHttp** | Apache-2.0 | `com.squareup.okhttp3:okhttp` |
| **Coil Compose** | Apache-2.0 | `io.coil-kt:coil-compose` |
| **PageCurl** | Apache-2.0 | `io.github.oleksandrbalan:pagecurl` |
| **Material Color Utilities** | Apache-2.0 | `com.materialkolor:material-color-utilities` |
| **Apache Commons Compress** | Apache-2.0 | `org.apache.commons:commons-compress` |
| **XZ for Java** | 0BSD / Public Domain | `org.tukaani:xz` |

## GPL-3.0 Compliance

Because CITIGEN integrates GPL-licensed components (including DjVuLibre), this repository is distributed under the **GNU General Public License v3.0** (see `LICENSE`).

## Science Search & Civilization Archives

* **[Didakt (`hexaquarks/didakt`)](https://github.com/hexaquarks/didakt)** — Inspired CITIGEN's improved Science search, subject taxonomy, and expanded open-access research database integration (OpenAlex, arXiv, DOAJ, Europe PMC, HAL, OSTI.gov, USGS, PsyArXiv, eLife, and World Bank).
* **[maehr/awesome-digital-history](https://github.com/maehr/awesome-digital-history)** — Curated source for 126 regional primary-source digital history archives integrated into CITIGEN's civilization and web search.
* **[PerseusDL](https://github.com/PerseusDL)** — Classical Greek and Latin TEI-XML corpora surfaced via the live [Scaife Viewer](https://scaife.perseus.org).
* **[OpenGreekAndLatin](https://github.com/OpenGreekAndLatin)** — Open Greek and Latin (`First1KGreek` / Latin) corpora surfaced via the live [Scaife Viewer](https://scaife.perseus.org).
* **[cdli-gh](https://github.com/cdli-gh)** — Cuneiform Digital Library Initiative catalog and API ([cdli.earth](https://cdli.earth)).
* **[micropasts](https://github.com/micropasts)** — MicroPasts Bronze Age Index ([bronze-age-index.micropasts.org](https://bronze-age-index.micropasts.org)) and British Museum / Portable Antiquities Scheme metalwork catalogs.
