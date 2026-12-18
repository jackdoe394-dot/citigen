package com.citigen.reader.data.repository

data class CompanionSuggestion(
    val label: String,
    val prompt: String,
)

object BookCompanionPrompts {

    fun starterSuggestions(bookTitle: String, author: String?): List<CompanionSuggestion> = buildList {
        add(
            CompanionSuggestion(
                label = "Summarize this book",
                prompt = "Give me a clear, structured summary of the entire book \"$bookTitle\" from beginning to end, covering its main argument or plot, progression, and key takeaways.",
            ),
        )
        add(
            CompanionSuggestion(
                label = if (!author.isNullOrBlank()) "About $author" else "About the author",
                prompt = "Tell me about the author of \"$bookTitle\", their background, and how this work fits into their broader body of work.",
            ),
        )
        add(
            CompanionSuggestion(
                label = "Characters & themes",
                prompt = "What are the central themes, concepts, or key characters in \"$bookTitle\"? Cite the exact pages or chapters.",
            ),
        )
        add(
            CompanionSuggestion(
                label = "Similar books & topics",
                prompt = "Recommend 5 similar books or scholarly topics related to \"$bookTitle\" and explain why each connects to it.",
            ),
        )
    }
}
