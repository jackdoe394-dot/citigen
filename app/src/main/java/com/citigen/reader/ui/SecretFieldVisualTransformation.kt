package com.citigen.reader.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Displays a saved secret as asterisks without changing its real value.
 * OffsetMapping.Identity keeps editing/cursor behaviour identical to a normal
 * text field, so the key remains active for the app while it is hidden on screen.
 */
object SecretFieldVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText = TransformedText(
        AnnotatedString("*".repeat(text.text.length)),
        OffsetMapping.Identity,
    )
}
