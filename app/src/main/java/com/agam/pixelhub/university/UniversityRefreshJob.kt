package com.agam.pixelhub.university

import android.annotation.SuppressLint
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.os.PersistableBundle
import com.agam.pixelhub.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * One scheduled refresh: loading the pages can take longer than a broadcast may. It waits for a network,
 * also across a reboot. A failed refresh is left to the next scheduled time, except that one cut off
 * by a lost network is tried once more. A second job, from [hold], does no work of its own.
 */
@SuppressLint("SpecifyJobSchedulerIdRange") // its own namespace keeps the id apart from WorkManager's
class UniversityRefreshJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** By job id: Android can run both jobs at once in this one service. */
    private val work = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val network = params.network
        work[params.jobId] = scope.launch {
            if (params.jobId == HOLD_ID) {
                container.university.awaitRefresh()
                jobFinished(params, false)
            } else {
                val unreachable = container.university.refreshInJob()
                jobFinished(params, false)
                // The page can notice a lost network before Android stops the job for it. Still on the
                // same network, it was Amizone that didn't answer.
                val lostNetwork = network != getSystemService(ConnectivityManager::class.java).activeNetwork
                if (unreachable && lostNetwork && !params.extras.getBoolean(RETRY)) retry(this@UniversityRefreshJob)
            }
        }
        return true
    }

    /** True asks Android to run it again: only after losing the network, once that is back. */
    override fun onStopJob(params: JobParameters): Boolean {
        work.remove(params.jobId)?.cancel()
        return params.jobId == ID && params.stopReason == JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY
    }

    internal companion object {
        private const val ID = 1
        private const val HOLD_ID = 2
        private const val RETRY = "retry"

        /** Lets a changing network settle first. */
        private const val RETRY_DELAY_MS = 60_000L

        /**
         * Keeps a job already waiting or running, so many missed times make one catch-up refresh.
         * Only a retry is replaced: it isn't expedited, so Android may hold it back for long.
         */
        fun schedule(context: Context) {
            val pending = scheduler(context).getPendingJob(ID)
            if (pending == null || pending.extras.getBoolean(RETRY)) scheduleSoon(context) { job(context, ID).setPersisted(true) }
        }

        /**
         * Keeps the app running and online until the refresh the user just started is over: Android
         * cuts an app's network soon after they leave it.
         */
        fun hold(context: Context) = scheduleSoon(context) { job(context, HOLD_ID) }

        /** Android doesn't let an expedited job wait, so this is an ordinary one. */
        private fun retry(context: Context) {
            val extras = PersistableBundle().apply { putBoolean(RETRY, true) }
            scheduler(context).schedule(
                job(context, ID).setPersisted(true).setMinimumLatency(RETRY_DELAY_MS).setExtras(extras).build(),
            )
        }

        fun cancel(context: Context) = scheduler(context).cancel(ID)

        private fun scheduleSoon(context: Context, job: () -> JobInfo.Builder) {
            val scheduler = scheduler(context)
            if (scheduler.schedule(job().setExpedited(true).build()) == JobScheduler.RESULT_FAILURE) {
                // The day's expedited time is used up: run it as soon as Android allows instead.
                scheduler.schedule(job().build())
            }
        }

        /** Its own namespace: WorkManager (through Glance) picks job ids of its own. */
        private fun scheduler(context: Context): JobScheduler =
            context.getSystemService(JobScheduler::class.java).forNamespace("university")

        private fun job(context: Context, id: Int): JobInfo.Builder =
            JobInfo.Builder(id, ComponentName(context, UniversityRefreshJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
    }
}
