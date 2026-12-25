package com.zirakusa.gatewayhub.assistant.agent

import android.Manifest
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
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zirakusa.gatewayhub.Idioma
import com.zirakusa.gatewayhub.R
import com.zirakusa.gatewayhub.data.ExitRules
import com.zirakusa.gatewayhub.data.InternetExit
import com.zirakusa.gatewayhub.salida.Salida
import java.time.ZonedDateTime
import org.json.JSONArray
import org.json.JSONObject

/**
 * «Tareas programadas» on Android without WorkManager: one inexact AlarmManager alarm for the soonest task (it may come
 * some minutes late while the phone dozes; never early), re-armed after each run and at boot. The alarm only starts a
 * JobScheduler job, which asks the person's Workflow through «Salida a internet» and shows the answer in a notification.
 * A task is a question: its answer is text that goes to no other place, so it can't call, write, delete or say «sí» for
 * the person. With the exit off nothing is sent and the notification says so.
 */
object TaskAlarm {
    internal const val JOB_ID = 7701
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

    /** Sets the next alarm and hands to [TaskJob] what is due (a task missed with the phone off runs now, once). */
    fun check(context: Context) {
        val store = AgentStore.get(context)
        store.reloadTasks()
        arm(context, store.tasks)
        if (ScheduleRules.due(store.tasks, ZonedDateTime.now()).isNotEmpty()) runJob(context)
    }

    private fun runJob(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, TaskJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setOverrideDeadline(10 * 60_000L).build())
    }

    internal fun notify(context: Context, id: Long, title: String, text: String) {
        // Without the permission (asked on the Tareas page) the answer stays on that page only.
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, Idioma.textos(context).getString(R.string.tasks_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, id.toInt(), it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val n = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(title)
            .setContentText(text.take(200)).setStyle(NotificationCompat.BigTextStyle().bigText(text.take(3000)))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(context).notify("task", id.toInt(), n) }
    }
}

/** The alarm (not exported). */
class TaskAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = TaskAlarm.check(context)
}

/** After a reboot, an update or a clock change Android forgets alarms: set it again (not exported). */
class TaskBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_MY_PACKAGE_REPLACED)) TaskAlarm.check(context)
    }
}

/** Asks what is due, one by one. */
class TaskJob : JobService() {
    @Volatile private var parado = false

    override fun onStartJob(params: JobParameters): Boolean {
        Thread({
            runCatching { runDue(this) { parado } }
            if (!parado) jobFinished(params, false)
        }, "arka-tareas").start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { parado = true; return true }

    companion object {
        /** The tasks that are due now; with the exit off none asks anything and each says why. */
        internal fun runDue(context: Context, parado: () -> Boolean = { false }) {
            val store = AgentStore.get(context)
            store.reloadTasks()
            val now = ZonedDateTime.now()
            for (task in ScheduleRules.due(store.tasks, now)) {
                if (parado()) return
                val body = Salida.peticion(JSONArray().put(JSONObject().put("role", "user").put("content", ScheduleRules.question(task, now))).toString())
                val answer = runCatching {
                    ExitRules.content(InternetExit.chat(context, body, parado)) ?: throw InternetExit.Failed(InternetExit.Failure.FORMAT)
                }.getOrElse { if (parado()) return else Idioma.textos(context).getString(why(it)) }
                // The person deleted it, turned it off or changed it while it was being asked: its answer is not shown.
                if (store.tasks.none { it == task }) continue
                store.ran(task.id, System.currentTimeMillis(), answer)
                TaskAlarm.notify(context, task.id, task.title, answer)
            }
        }

        private fun why(e: Throwable) = when ((e as? InternetExit.Failed)?.failure) {
            InternetExit.Failure.OFF -> R.string.tasks_exit_off
            InternetExit.Failure.KEY -> R.string.tasks_exit_key
            InternetExit.Failure.BALANCE -> R.string.tasks_exit_balance
            else -> R.string.tasks_exit_failed
        }
    }
}
