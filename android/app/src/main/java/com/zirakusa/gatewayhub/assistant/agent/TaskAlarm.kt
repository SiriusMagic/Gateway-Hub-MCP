package com.zirakusa.gatewayhub.assistant.agent

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.assistant.ApiChat
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * «Tareas programadas» on Android without WorkManager: one inexact AlarmManager alarm for the soonest task (it may come
 * some minutes late while the phone dozes; never early), re-armed after each run and at boot. The alarm only starts a
 * JobScheduler job (with network), which asks through «Salida a internet» with no tools and posts the answer as a
 * notification; with the exit off nothing is sent and the notification says so.
 */
object TaskAlarm {
    private const val JOB_ID = 7701
    const val CHANNEL = "tasks"

    private fun pending(context: Context) = PendingIntent.getBroadcast(context, 0, Intent(context, TaskAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Sets the alarm for the soonest of [tasks] (or cancels it when none is due). */
    fun arm(context: Context, tasks: List<ScheduledTask>) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val soonest = ScheduleRules.soonest(tasks, ZonedDateTime.now())
        if (soonest == null) { alarms.cancel(pending(context)); return }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, soonest.second, pending(context))
    }

    fun runJob(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, TaskJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setOverrideDeadline(10 * 60_000L).build())
    }

    fun notify(context: Context, id: Long, title: String, text: String) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.tasks_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, id.toInt(), Intent(context, com.zirakusa.gatewayhub.assistant.AssistantActivity::class.java)
            .putExtra(EXTRA_PAGE, "TASKS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_lucia).setContentTitle(title)
            .setContentText(text.take(200)).setStyle(NotificationCompat.BigTextStyle().bigText(text.take(3000)))
            .setContentIntent(open).setAutoCancel(true).build()
        // Without the permission (Android 13+, asked on the Tareas page) the answer stays on that page only.
        if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context,
                android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        runCatching { NotificationManagerCompat.from(context).notify("task", id.toInt(), n) }
    }

    /** Opens Arka on a page of [com.zirakusa.gatewayhub.assistant.ArkaOrders.Page] (from a notification). */
    const val EXTRA_PAGE = "com.zirakusa.gatewayhub.extra.PAGE"
}

/** The alarm (not exported): re-arms for the next task and hands the due ones to [TaskJob]. */
class TaskAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = check(context)

    companion object {
        fun check(context: Context) {
            val store = AgentStore.get(context)
            store.reloadTasks()
            TaskAlarm.arm(context, store.tasks)
            if (ScheduleRules.due(store.tasks, ZonedDateTime.now()).isNotEmpty()) TaskAlarm.runJob(context)
        }
    }
}

/** After a reboot or a clock change Android forgets alarms: set it again (a task missed meanwhile runs now, once). */
class TaskBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED)) TaskAlarmReceiver.check(context)
    }
}

/** Runs the due tasks one by one with the person's API (no tools, so nothing outside the chat can change). */
class TaskJob : JobService() {
    private var scope: CoroutineScope? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { this.scope = it }
        scope.launch {
            runDue(this@TaskJob, scope)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { scope?.cancel(); return true }

    companion object {
        /** The tasks that are due now; with the exit off none asks anything and each says why. */
        internal suspend fun runDue(context: Context, scope: CoroutineScope) {
            val store = AgentStore.get(context)
            store.reloadTasks()
            val now = ZonedDateTime.now()
            for (task in ScheduleRules.due(store.tasks, now)) {
                val api = ApiChat(context, scope, extra = { store.context() })
                val answer = if (!api.ready) context.getString(R.string.tasks_no_api) else suspendCancellableCoroutine { go ->
                    api.ask(ScheduleRules.question(task, now)) { text, why -> if (go.isActive) go.resume(text ?: context.getString(if (why != 0) why else R.string.chat_api_failed)) }
                }
                store.ran(task.id, System.currentTimeMillis(), answer)
                TaskAlarm.notify(context, task.id, task.title, answer)
            }
        }
    }
}
