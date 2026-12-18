package com.citigen.reader.audio

data class AudiobookItem(
    val id: String,
    val title: String,
    val author: String,
    val language: String?,
    val year: String?,
    val coverUrl: String,
    val detailUrl: String,
)

data class AudiobookChapter(
    val index: Int,
    val title: String,
    val fileName: String,
    val streamUrl: String,
    val durationSeconds: Long,
    val sizeBytes: Long,
)
