package com.citigen.reader.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.citigen.reader.data.model.TranslationJob
import com.citigen.reader.data.repository.TranslationJobRepository
import com.citigen.reader.jobs.cancelTranslationJob
import com.citigen.reader.jobs.enqueueTranslationJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Drives the Translation progress screen. Every action is durable: the status
 * written here is what the background worker reads before its next batch, and
 * the checkpoint keeps the finished segments for a later Continue.
 */
class TranslationProgressViewModel(
    private val jobs: TranslationJobRepository,
    private val context: Context,
) : ViewModel() {

    val jobsState: StateFlow<List<TranslationJob>> = jobs.jobs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    fun pause(job: TranslationJob) {
        viewModelScope.launch {
            jobs.setStatus(job.id, TranslationJob.STATUS_PAUSED, "Paused. Tap Continue to resume.")
            cancelTranslationJob(context, job.id)
        }
    }

    fun cancel(job: TranslationJob) {
        viewModelScope.launch {
            jobs.setStatus(job.id, TranslationJob.STATUS_CANCELLED, "Cancelled. Tap Continue to resume.")
            cancelTranslationJob(context, job.id)
        }
    }

    fun resume(job: TranslationJob) {
        viewModelScope.launch {
            jobs.setStatus(job.id, TranslationJob.STATUS_QUEUED, "Waiting for the provider…")
            enqueueTranslationJob(context, job.id)
        }
    }

    fun switchEngineAndResume(job: TranslationJob, newEngineOverride: String) {
        viewModelScope.launch {
            val label = newEngineOverride.ifBlank { "Auto" }
            jobs.switchEngineAndQueue(
                id = job.id,
                engineOverride = newEngineOverride,
                message = "Switched to $label. Resuming from saved checkpoint…",
            )
            enqueueTranslationJob(context, job.id)
        }
    }

    fun delete(job: TranslationJob) {
        viewModelScope.launch {
            cancelTranslationJob(context, job.id)
            jobs.delete(job.id)
        }
    }
}
