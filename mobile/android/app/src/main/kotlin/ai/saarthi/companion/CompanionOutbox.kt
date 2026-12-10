package ai.saarthi.companion

import ai.saarthi.net.BackendConfig
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Android side of [EventOutbox]: one shared queue per process, flushed by WorkManager when the
 * network is up. In a cold process BackendConfig is empty until the app pushes it, so sends
 * return RETRY and wait for the next flush.
 */
object CompanionOutbox {
    private const val WORK_NAME = "companion_event_outbox"

    @Volatile private var shared: EventOutbox? = null

    fun get(context: Context): EventOutbox = shared ?: synchronized(this) {
        shared ?: build(context.applicationContext).also { shared = it }
    }

    /** Queues [event] and asks for a flush. Safe on any thread; no network work here. */
    fun enqueue(context: Context, event: CompanionEvent) {
        if (get(context).enqueue(event)) kick(context)
    }

    /** Schedules a flush after [delayMs], replacing any pending one. */
    fun kick(context: Context, delayMs: Long = 0L) {
        val request = OneTimeWorkRequestBuilder<OutboxFlushWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }

    private fun build(app: Context): EventOutbox {
        val consent = ConsentStore.get(app)
        val poster = CompanionEventPoster(
            baseUrl = { BackendConfig.baseUrl },
            jwt = { BackendConfig.deviceJwt },
            family = PrefsFamilyLink.get(app),
            shareWithFamilyOn = { consent.isOn(ConsentKey.SHARE_WITH_FAMILY) },
            emergencySharingOn = { consent.isOn(ConsentKey.EMERGENCY_SHARING) },
        )
        return EventOutbox(PrefsOutboxStore(app), poster::send, System::currentTimeMillis).also {
            OutboxConsent.bind(consent, it)
        }
    }
}

class OutboxFlushWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val report = withContext(Dispatchers.IO) { CompanionOutbox.get(applicationContext).flush() }
        report.nextAttemptAtMs?.let { CompanionOutbox.kick(applicationContext, it - System.currentTimeMillis()) }
        return Result.success()
    }
}
