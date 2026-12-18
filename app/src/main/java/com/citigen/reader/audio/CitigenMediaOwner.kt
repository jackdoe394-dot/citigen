package com.citigen.reader.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MediaOwner {
    NONE,
    RADIO,
    AUDIOBOOK,
}

/**
 * Coordinates exclusive ownership of the shared Media3 ExoPlayer between
 * RadioViewModel and AudiobookViewModel so listener callbacks, playback speed,
 * and progress persistence never bleed across modes.
 */
object CitigenMediaOwner {
    private val _current = MutableStateFlow(MediaOwner.NONE)
    val current: StateFlow<MediaOwner> = _current.asStateFlow()

    fun claim(owner: MediaOwner) {
        _current.value = owner
    }

    fun release(owner: MediaOwner) {
        if (_current.value == owner) {
            _current.value = MediaOwner.NONE
        }
    }

    fun isOwner(owner: MediaOwner): Boolean = _current.value == owner
}
