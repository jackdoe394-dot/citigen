package com.citigen.reader.reader

import org.jsoup.safety.Safelist

object HtmlSupport {
    fun safelist(): Safelist = Safelist.relaxed()
        .addTags("h1", "h2", "h3", "h4", "h5", "h6", "article", "section", "br", "hr", "img")
        .addAttributes("img", "src", "alt", "title", "width")
        .addAttributes("a", "href", "title")

    fun stylesheet(
        settings: com.citigen.reader.data.repository.ReaderSettings,
        customFontDataUrl: String? = null,
    ): String {
        val font = when (settings.fontFamily) {
            com.citigen.reader.data.repository.ReaderFont.SERIF -> "Georgia, 'Times New Roman', serif"
            com.citigen.reader.data.repository.ReaderFont.SANS_SERIF -> "Roboto, Arial, sans-serif"
            com.citigen.reader.data.repository.ReaderFont.CUSTOM ->
                if (customFontDataUrl != null) "ReaderCustomFont, Georgia, serif" else "Georgia, 'Times New Roman', serif"
        }
        val customFontRule = if (font.startsWith("ReaderCustomFont") && customFontDataUrl != null) {
            "@font-face { font-family: 'ReaderCustomFont'; src: url('$customFontDataUrl'); }"
        } else ""
        val palette = if (settings.theme == com.citigen.reader.data.repository.ReaderTheme.SYSTEM) {
            com.citigen.reader.data.repository.ReaderTheme.LIGHT
        } else settings.theme
        val background = String.format("#%06X", 0xFFFFFF and palette.pageBackground)
        val foreground = String.format("#%06X", 0xFFFFFF and palette.pageForeground)
        return """
            $customFontRule
            body {
                font-family: $font;
                font-size: ${settings.fontSizeSp}pt;
                line-height: ${String.format("%.2f", settings.lineHeightMultiplier)};
                color: $foreground;
                background: $background;
                margin: 16px;
                padding: 0;
                max-width: 720px;
                margin-left: auto;
                margin-right: auto;
            }
            img { max-width: 100%; height: auto; }
            a { color: #4C7EF3; }
            pre, code { white-space: pre-wrap; word-break: break-word; }
        """.trimIndent()
    }
}
