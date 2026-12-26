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
                withContext(Dispatchers.IO) { ZrvTelemetry.uploadQueued(applicationContext).second }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { 1 }
            jobFinished(params, pending > 0 && ZrvTelemetry.networkAvailable && ZrvTelemetry.enabled(applicationContext))
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        return ZrvTelemetry.networkAvailable && ZrvTelemetry.enabled(applicationContext)
    }

    companion object {
        private const val ID = 4111
        fun schedule(ctx: Context) {
            if (!ZrvTelemetry.networkAvailable) return
            val scheduler = ctx.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(JobInfo.Builder(ID, ComponentName(ctx, TelemetryJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(30000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build())
        }
        fun cancel(ctx: Context) { ctx.getSystemService(JobScheduler::class.java)?.cancel(ID) }
    }
}
