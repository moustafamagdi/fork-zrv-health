package com.obdreader.app.session

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.*

/** One network-constrained job per installation. Pending files also survive a reboot. */
class TelemetryJob : JobService() {
    private var task: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        task = CoroutineScope(Dispatchers.Main).launch {
            val pending = try {
                withContext(Dispatchers.IO) {
                    val summaries = if (ZrvTelemetry.enabled(applicationContext))
                        ZrvTelemetry.uploadQueued(applicationContext).second else 0
                    summaries + if (ArchiveSync.drain(applicationContext)) 1 else 0
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { 1 }
            jobFinished(params, (pending > 0 || ArchiveSync.fuelCounts(applicationContext).first>0) &&
                (ZrvTelemetry.enabled(applicationContext) || ArchiveSync.enabled(applicationContext)))
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        return ZrvTelemetry.enabled(applicationContext) || ArchiveSync.enabled(applicationContext)
    }

    companion object {
        private const val ID = 4111
        fun schedule(ctx: Context) {
            if (!ZrvTelemetry.enabled(ctx) && !ArchiveSync.enabled(ctx)) return
            val scheduler = ctx.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(JobInfo.Builder(ID, ComponentName(ctx, TelemetryJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build())
        }
        fun cancel(ctx: Context) { ctx.getSystemService(JobScheduler::class.java)?.cancel(ID) }
    }
}
