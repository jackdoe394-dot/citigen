# CITIGEN

Native Android e-book and document reader built with Kotlin and Jetpack Compose.

## Features

- **Document & E-book Support:** Local import via Android Storage Access Framework (SAF) and "Open with" intents, backed by a Room library with reading progress, search, bookmarks, and table-of-contents navigation.
- **Format Engines:** EPUB (Readium Kotlin Toolkit), PDF (PDFium / KitePDF), DjVu (DjVuLibre), DOC/DOCX (Apache POI), CHM, MOBI, HTML/Markdown, archive extraction, and OCR (Tesseract).
- **Reader Customization:** Themes, font sizing, line height, typography controls, page-curl support, and text-to-speech / media playback.
- **AI Assistance:** Multi-provider cloud AI rotation pipeline (Bring Your Own API Key, encrypted locally via `SecretStore`) and on-device LiteRT-LM integration.
- **Keyless Auto-Updater:** Checks public GitHub Releases (`latest.json` and `latest.apk`) directly with no embedded secrets.

## Build from Source

1. Open this repository in Android Studio (or build from the command line with a JDK installed).
2. Sync Gradle and run `./gradlew :app:installDebug` (or `:app:assembleRelease`) on an Android API 26+ device or emulator.
3. Run unit tests with `./gradlew :app:testDebugUnitTest`.

## Main Dependencies

- Jetpack Compose (`compose-bom:2026.06.00`), Room `2.8.5` with KSP, WorkManager `2.12.0`, DataStore `1.1.7`, Media3 `1.3.1`
- Readium Kotlin Toolkit `3.0.0`, PDFium (`ahmer-pdfium` / `kitepdf-pdf`), DjVuLibre, Tesseract Android `5.5.0`
- LiteRT-LM Android `0.18.0`, OkHttp `4.12.0`, Coil `2.7.0`, Jsoup `1.18.3`, Apache POI `5.2.5`

See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for full dependency attributions and notices.

## License

Licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE) for details.

## Privacy & Data

- **Online AI Providers:** Cloud AI features are opt-in and require your own API key (stored encrypted locally via `SecretStore`). When used, submitted passages/prompts are sent directly to the configured third-party AI provider under that provider's privacy policy.
- **Backups & Diagnostics:** Exported backups, notebooks, and diagnostic logs may contain local library metadata, annotations, or device details—store and share them privately.
