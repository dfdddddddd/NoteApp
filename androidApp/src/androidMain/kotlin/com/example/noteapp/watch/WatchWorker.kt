package com.example.noteapp.watch

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.di.inject
import com.example.noteapp.storage.StorageStartup
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/** Brings the watch up to date, also when the app has been left in the meantime. */
class WatchWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        if (StorageStartup.state.value !is StorageStartup.State.Ready || !StorageStartup.isStillMine(applicationContext)) return Result.success()
        val isDone = try {
            inject<WatchSender>().run(isAsked = inputData.getBoolean(ASKED, false))
        } catch (_: ApiException) {
            // A tablet, or a phone without Google's services or without a watch: there is nobody to send to.
            return Result.success()
        }
        return if (isDone || runAttemptCount >= MOST_TRIES) Result.success() else Result.retry()
    }

    companion object {
        private const val ASKED = "asked"
        private const val MOST_TRIES = 3
        const val NAME: String = "watch"

        /** What was sent already is not sent again, so one that is still at it can be begun anew. */
        fun enqueue(context: Context, isAsked: Boolean = false) {
            val work = OneTimeWorkRequestBuilder<WatchWorker>()
                .setInputData(workDataOf(ASKED to isAsked))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, work)
        }
    }
}

/** Notices when something for the watch may have changed, whoever changed it: a menu, the editor, sync, a lock. */
class WatchLookout(
    private val repository: LibraryRepository,
    private val locks: NoteLocks,
    private val scope: CoroutineScope,
    private val enqueue: () -> Unit,
) {
    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch(Dispatchers.IO) {
            // The first time is for what was cut short when the app was last ended.
            combine(repository.changes.onStart { emit(Unit) }, locks.changes) { _, _ -> }
                .debounce(CALM_MILLIS)
                .map { wanted() }
                .distinctUntilChanged()
                .collect { enqueue() }
        }
    }

    /** What the watch would show, in as far as it can be told without opening a note. */
    private fun wanted() = repository.allNotes().filter { it.onWatch && !locks.isLocked(it.id) }.map { Triple(it.id, it.title, it.modifiedAtMillis) }.toSet()

    companion object {
        /** Several changes often come together, and a person may think again. */
        const val CALM_MILLIS: Long = 700
    }
}

/** The app on the watch was opened and asks whether there is anything new. */
class WatchAsksService : WearableListenerService() {
    override fun onMessageReceived(message: MessageEvent) {
        if (message.path == WatchPlace.PLEASE) WatchWorker.enqueue(applicationContext, isAsked = true)
    }
}
