package com.citigen.reader.data.repository

import android.content.Context

/** Remembers whether the first-launch device scan prompt has been shown. */
class DeviceScanPreferences(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("device_scan", Context.MODE_PRIVATE)
    private val legacyPreferences = context.applicationContext
        .getSharedPreferences("scan_prompt", Context.MODE_PRIVATE)

    fun shouldPrompt(): Boolean =
        !preferences.getBoolean(KEY_PROMPT_SHOWN, false) &&
            !legacyPreferences.getBoolean("prompted", false)

    fun markPromptShown() {
        preferences.edit().putBoolean(KEY_PROMPT_SHOWN, true).apply()
        legacyPreferences.edit().putBoolean("prompted", true).apply()
    }

    private companion object {
        const val KEY_PROMPT_SHOWN = "prompt_shown"
    }
}
