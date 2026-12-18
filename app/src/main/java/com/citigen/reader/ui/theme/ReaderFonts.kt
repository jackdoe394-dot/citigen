package com.citigen.reader.ui.theme

import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import com.citigen.reader.data.repository.ReaderFont
import com.citigen.reader.data.repository.ReaderSettings
import java.io.File

/** Resolves the active reader font, including user-imported font files. */
fun fontFamilyFor(settings: ReaderSettings): FontFamily = when (settings.fontFamily) {
    ReaderFont.SERIF -> FontFamily.Serif
    ReaderFont.SANS_SERIF -> FontFamily.SansSerif
    ReaderFont.CUSTOM -> settings.customFontPath?.let { path ->
        runCatching { FontFamily(Typeface.createFromFile(File(path))) }.getOrNull()
    } ?: FontFamily.Serif
}
