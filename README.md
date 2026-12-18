# CITIGEN

Native Android document reader built with Kotlin and Jetpack Compose. It imports local `txt`, `doc`, `docx`, `html`, `pdf`, `epub` and `djvu` files, keeps them in a Room-backed library, and provides a reader with contents, bookmarks, search and display settings.

Legacy `.doc` and `.djvu` are recognized but currently show a "not implemented yet" message. See [PLAN.md](PLAN.md) for the full roadmap and current limitations.

## Open in Android Studio

1. Open this folder in Android Studio (Ladybug or newer).
2. Sync Gradle.
3. Run the `app` configuration on an API 26+ device/emulator.

Android Studio will generate the Gradle wrapper on first sync if it is missing. From a desktop terminal with Gradle and a JDK installed, `gradle :app:installDebug` also works.

## Current features

- SAF file import and "Open with" intent handling.
- Library with progress, chapter/page counts and delete.
- TXT / HTML / DOCX / EPUB text reading with chapter navigation.
- PDF page rendering and navigation via `PdfRenderer`.
- Search, bookmarks, TOC drawer.
- Light/dark/system/sepia themes, font size, line height, serif/sans font.
- Basic text-to-speech.

## Main dependencies

- Kotlin 2.0.20, AGP 8.6.1, Compose BOM 2024.09.02
- Room 2.6.1 with KSP
- Jsoup 1.18.1
- Android `PdfRenderer`

Detailed architecture and phase plan: [PLAN.md](PLAN.md).
