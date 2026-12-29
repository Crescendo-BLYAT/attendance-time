package com.crescendotime.attendancetime

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Tries the PC now and then while counts are waiting and the app is closed. */
class SendJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(p: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch { try { send(this@SendJob, (application as App).repo) } finally { jobFinished(p, false) } }
        return true
    }

    override fun onStopJob(p: JobParameters): Boolean { work?.cancel(); return false }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "sent"

        /** One try. Says so once the last saved count has reached the PC, unless the app is open and shows it anyway. */
        internal suspend fun send(context: Context, repo: Repo) {
            repo.load()
            val before = repo.state.value.unsent
            repo.sendNow()
            val s = repo.state.value
            // Without a link the counts were not sent: the PC has unpaired this phone.
            if (before && !s.unsent && s.link != null && !repo.open) tell(context, s.link.server)
        }

        private fun tell(context: Context, pc: String) {
            val m = context.getSystemService(NotificationManager::class.java) ?: return
            m.createNotificationChannel(NotificationChannel(CHANNEL, "Saved counts", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When counts made without the PC have been sent" })
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
            m.notify(ID, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.notice).setLargeIcon(Icon.createWithResource(context, R.drawable.sticker)).setColor(0xFF1784C7.toInt())
                .setContentTitle("Saved counts sent").setContentText("Everything counted without the PC is now on ${pc.ifEmpty { "the PC" }}.").setContentIntent(open).setAutoCancel(true).build())
        }

        fun plan(context: Context, on: Boolean) {
            val s = context.getSystemService(JobScheduler::class.java) ?: return
            if (!on) s.cancel(ID)
            // No network condition: Android would also ask for internet, which a Wi-Fi with only the PC on it may not have.
            else if (s.getPendingJob(ID) == null) s.schedule(JobInfo.Builder(ID, ComponentName(context, SendJob::class.java)).setPeriodic(15 * 60_000L).setPersisted(true).build())
        }
    }
}
