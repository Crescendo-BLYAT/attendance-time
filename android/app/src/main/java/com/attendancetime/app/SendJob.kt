package com.attendancetime.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Tries the PC now and then while counts are waiting and the app is closed. */
class SendJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(p: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch { try { (application as App).repo.run { load(); sendNow() } } finally { jobFinished(p, false) } }
        return true
    }

    override fun onStopJob(p: JobParameters): Boolean { work?.cancel(); return false }

    companion object {
        private const val ID = 1

        fun plan(context: Context, on: Boolean) {
            val s = context.getSystemService(JobScheduler::class.java) ?: return
            if (!on) s.cancel(ID)
            // No network condition: Android would also ask for internet, which a Wi-Fi with only the PC on it may not have.
            else if (s.getPendingJob(ID) == null) s.schedule(JobInfo.Builder(ID, ComponentName(context, SendJob::class.java)).setPeriodic(15 * 60_000L).setPersisted(true).build())
        }
    }
}
