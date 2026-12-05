package dev.anglersroute

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ConditionsJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        running[params.jobId]?.cancel()
        running[params.jobId] = scope.launch {
            val retry = try {
                workLock.withLock { withContext(Dispatchers.IO) { enrichSavedRecords() } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                true
            }
            running.remove(params.jobId)
            jobFinished(params, retry && params.jobId == IMMEDIATE)
        }
        return true
    }

    private suspend fun enrichSavedRecords(): Boolean {
        val store = JournalStore.get(this)
        var retry = false
        for (item in store.catches()) {
            currentCoroutineContext().ensureActive()
            val time = item.at ?: continue
            val coordinate = item.coordinate ?: continue
            val existing = store.conditions(item.id)
            if (existing != null && !existing.transientFailure()) continue
            val updated = ConditionsProvider.fetch(time, coordinate)
            currentCoroutineContext().ensureActive()
            store.saveConditions(item, updated.mergeAvailable(existing))
            retry = retry || updated.transientFailure()
        }
        for ((trip,coordinate) in store.tripConditionTargets()) {
            val end = trip.endedAt ?: continue
            var day = (trip.startedAt + JAPAN_OFFSET_MS) / DAY_MS * DAY_MS - JAPAN_OFFSET_MS
            while (day <= end) {
                currentCoroutineContext().ensureActive()
                val existing = store.tripDayConditions(trip.id, day)
                if (existing == null || existing.transientFailure()) {
                    val updated = ConditionsProvider.fetch(maxOf(day,trip.startedAt), coordinate)
                    currentCoroutineContext().ensureActive()
                    store.saveTripConditions(trip.id, day, updated.mergeAvailable(existing))
                    retry = retry || updated.transientFailure()
                }
                day += DAY_MS
            }
        }
        return retry
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val IMMEDIATE = 60
        private const val PERIODIC = 61
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS
        private const val JAPAN_OFFSET_MS = 9 * HOUR_MS
        private val workLock = Mutex()

        fun ensureScheduled(context: Context) {
            runCatching {
                val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
                val service = ComponentName(context, ConditionsJob::class.java)
                val pending = scheduler.allPendingJobs.map(JobInfo::getId).toSet()
                if (IMMEDIATE !in pending) scheduler.schedule(JobInfo.Builder(IMMEDIATE, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
                if (PERIODIC !in pending) scheduler.schedule(JobInfo.Builder(PERIODIC, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(HOUR_MS).setPersisted(true).build())
            }
        }
    }
}

private fun ConditionValue?.transientFailure(): Boolean =
    this?.kind == DataKind.UNAVAILABLE && source.contains("再取得可能")

private fun CatchConditions.transientFailure(): Boolean =
    weather.transientFailure() || wind.transientFailure() || waterTemperature.transientFailure() ||
        (tideKind == DataKind.UNAVAILABLE && tideSource.contains("再取得可能"))

private fun CatchConditions.mergeAvailable(previous: CatchConditions?): CatchConditions {
    if (previous == null) return this
    return copy(
        weather = if (weather.transientFailure() && previous.weather?.value != null) previous.weather else weather,
        wind = if (wind.transientFailure() && previous.wind?.value != null) previous.wind else wind,
        waterTemperature = if (waterTemperature.transientFailure() && previous.waterTemperature?.value != null)
            previous.waterTemperature else waterTemperature,
        tide = if (tideKind == DataKind.UNAVAILABLE && previous.tide.isNotEmpty()) previous.tide else tide,
        tideKind = if (tideKind == DataKind.UNAVAILABLE && previous.tide.isNotEmpty()) previous.tideKind else tideKind,
        tideSource = if (tideKind == DataKind.UNAVAILABLE && previous.tide.isNotEmpty()) previous.tideSource else tideSource,
    )
}
