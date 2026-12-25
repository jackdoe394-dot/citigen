# Third-party notices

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
| **mobi-api4java** | Open Source | `com.github.csshuai:mobi-api4java` |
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
