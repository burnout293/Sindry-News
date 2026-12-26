package io.github.burnout293.news.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import io.github.burnout293.news.NewsApp
import io.github.burnout293.news.ai.AiProblem
import io.github.burnout293.news.data.BriefKind
import io.github.burnout293.news.data.Config
import io.github.burnout293.news.feed.Scope
import io.github.burnout293.news.feed.Selection
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the app does while nobody looks: downloading articles, watching for news, and the morning summary. */
object Planner {
    const val DOWNLOAD = 1
    const val BRIEF = 2
    const val TRIP = 3
    const val ALERT = 4
    private const val HOUR = 3_600_000L

    fun plan(context: Context, config: Config) {
        val jobs = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        if (config.offline) {
            val network = if (config.offlineOnMobile) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED
            // Planning the same job again would start its hour afresh each time the app opens.
            @Suppress("DEPRECATION")
            if (jobs.getPendingJob(DOWNLOAD)?.networkType != network) {
                jobs.schedule(job(context, DOWNLOAD).setPeriodic(HOUR).setRequiredNetworkType(network).setRequiresBatteryNotLow(true).setPersisted(true).build())
            }
        } else {
            jobs.cancel(DOWNLOAD)
        }
        if (config.alerts.isEmpty()) jobs.cancel(ALERT) else if (jobs.getPendingJob(ALERT) == null) {
            jobs.schedule(job(context, ALERT).setPeriodic(HOUR).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).setPersisted(true).build())
        }
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val wake = PendingIntent.getBroadcast(context, 0, Intent(context, MorningReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (config.brief) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due(context, config.briefAt), wake) else {
            alarms.cancel(wake)
            rung(context)
        }
    }

    /**
     * When the morning summary is due. A phone can deliver it late: opening the app in the
     * meantime must not put it off until tomorrow, so the date is written down until it rings.
     */
    private fun due(context: Context, minutes: Int): Long {
        val notes = notes(context)
        val planned = notes.getLong("due", 0)
        if (notes.getInt("at", -1) == minutes && planned > System.currentTimeMillis() - 2 * HOUR) return planned
        return next(minutes, LocalDateTime.now()).also { notes.edit { putLong("due", it).putInt("at", minutes) } }
    }

    /** To call once the alarm has rung, or when the clock was changed. */
    fun rung(context: Context) = notes(context).edit { clear() }

    private fun notes(context: Context) = context.getSharedPreferences("morning", Context.MODE_PRIVATE)

    /** The next time the clock shows [minutes]. */
    fun next(minutes: Int, now: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): Long {
        val today = now.toLocalDate().atTime(LocalTime.of(minutes / 60, minutes % 60))
        return (if (today.isAfter(now)) today else today.plusDays(1)).atZone(zone).toInstant().toEpochMilli()
    }

    /** Downloads the articles now, for a journey without a connection. */
    fun trip(context: Context, config: Config) {
        val jobs = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        fun job() = job(context, TRIP).setRequiredNetworkType(if (config.offlineOnMobile) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED)
        val urgent = job()
        if (Build.VERSION.SDK_INT >= 31) urgent.setExpedited(true)
        if (jobs.schedule(urgent.build()) == JobScheduler.RESULT_FAILURE && Build.VERSION.SDK_INT >= 31) jobs.schedule(job().build())
    }

    fun brief(context: Context) {
        val jobs = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val job = job(context, BRIEF)
        // No network is asked for: without one, the titles already on the phone are shown.
        if (Build.VERSION.SDK_INT >= 31) job.setExpedited(true) else job.setOverrideDeadline(1_000)
        if (jobs.schedule(job.build()) == JobScheduler.RESULT_FAILURE && Build.VERSION.SDK_INT >= 31) {
            jobs.schedule(job(context, BRIEF).setOverrideDeadline(1_000).build()) // Today's share of urgent work is used up.
        }
    }

    private fun job(context: Context, id: Int) = JobInfo.Builder(id, ComponentName(context, Work::class.java))
}

/** Rings at the chosen hour, and after a restart, which erases alarms. */
class MorningReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val config = (context.applicationContext as NewsApp).store.config.value
        if (intent.action == null && config.brief) Planner.brief(context)
        // After a restart or an update, a summary still due keeps its time.
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) Planner.rung(context)
        Planner.plan(context, config)
    }
}

class Work : JobService() {
    private val running = HashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as NewsApp
        running[params.jobId] = app.scope.launch {
            try {
                when (params.jobId) {
                    Planner.DOWNLOAD -> {
                        app.news.refresh()
                        app.alert()
                        app.download()
                    }
                    Planner.TRIP -> {
                        app.trip.value = true
                        app.news.refresh(force = true)
                        app.downloadAsked()
                    }
                    Planner.ALERT -> {
                        app.news.refresh()
                        app.alert()
                    }
                    Planner.BRIEF -> brief(app)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("Work", "Job ${params.jobId} failed", e)
            }
            if (params.jobId == Planner.TRIP) app.trip.value = false
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        if (params.jobId == Planner.TRIP) (application as NewsApp).trip.value = false
        return params.jobId != Planner.DOWNLOAD && params.jobId != Planner.ALERT
    }

    private suspend fun brief(app: NewsApp) {
        app.news.awaitLoaded()
        withTimeoutOrNull(40_000) { app.news.refresh() }
        val config = app.store.config.value
        val written = if (config.briefKind == BriefKind.AI && config.ai != null) {
            try {
                withTimeoutOrNull(150_000) { app.summarize() }
            } catch (e: AiProblem) {
                Log.w("Work", "No AI summary: ${e.message}")
                null
            }
        } else null
        if (written != null) Notices.summary(app, written)
        else Notices.titles(app, Selection.top(app.feed(Scope.All), System.currentTimeMillis()))
    }
}
