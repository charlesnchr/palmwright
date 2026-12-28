package app.palmwright.run

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import app.palmwright.App
import app.palmwright.MainActivity
import app.palmwright.R
import app.palmwright.app
import app.palmwright.data.Answer
import app.palmwright.data.Doing
import app.palmwright.data.Thread
import app.palmwright.data.ToolUse
import app.palmwright.data.Words
import app.palmwright.ui.describe
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the app awake while an agent works, and says what it is doing. */
class WorkService : Service() {
    private var job: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (intent?.action == STOP) app.store.threads.values.filter { it.running }.let { all -> if (app.engine.shelf?.busy == true) app.engine.shelf?.stopAll() else if (all.isEmpty()) { app.settings.share = false; app.share() } else all.forEach(app.store::stop) }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        startForeground(WORK, build(app), type)
        if (job?.isActive != true) job = app.scope.launch {
            val shade = getSystemService(NotificationManager::class.java)
            // With the display off the phone would sleep in the middle of the work.
            val awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "palmwright:work")
            var last = ""
            try { while (app.settings.share || app.engine.shelf?.busy == true || app.store.threads.values.any { it.running }) {
                val busy = app.store.engine.state != "idle" || app.engine.shelf?.busy == true || app.store.threads.values.any { it.running }
                if (busy && !awake.isHeld) awake.acquire(3 * 3_600_000L) else if (!busy && awake.isHeld) awake.release()
                val now = summary(app)
                if (now.toString() != last) { last = now.toString(); shade.notify(WORK, build(app)) }
                delay(1000)
            } } finally { if (awake.isHeld) awake.release() }
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun build(app: App): Notification {
        val (title, text) = summary(app)
        val thread = app.store.threads.values.firstOrNull { it.running }
        return Notification.Builder(this, "work").setSmallIcon(R.drawable.ic_mark).setContentTitle(title).setContentText(text).setOngoing(true)
            .setContentIntent(open(this, thread?.id)).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_PROGRESS)
            .addAction(Notification.Action.Builder(null, "Stop", PendingIntent.getService(this, 1, Intent(this, WorkService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).build()
    }

    companion object {
        private const val WORK = 1
        private const val STOP = "app.palmwright.STOP"

        fun channels(context: Context) = context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel("work", "Work in progress", NotificationManager.IMPORTANCE_LOW).apply { description = "Shown while an agent works" },
            NotificationChannel("done", "Finished and questions", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When an agent is done or needs you" },
        ))

        private fun open(context: Context, thread: String?) = PendingIntent.getActivity(
            context, thread.hashCode(), Intent(context, MainActivity::class.java).putExtra("thread", thread).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun summary(app: App): Pair<String, String> {
            val working = app.store.threads.values.filter { it.running }
            val shelf = app.engine.shelf
            if (working.isEmpty() && shelf?.busy == true) shelf.offers.forEach { o -> when (val f = shelf.fetches[o.file]) {
                is Fetch.Running -> return "Getting ${o.ref.name}" to "%d%% of %.1f GB".format(100 * f.done / o.bytes, o.bytes / 1e9)
                Fetch.Checking -> return "Getting ${o.ref.name}" to "Checking the file"
                else -> {}
            } }
            val one = working.firstOrNull() ?: return if (app.settings.share) "Other apps can use the model" to (if (app.store.engine.state == "idle") "It loads when one asks" else "Answering one now") else "Finishing" to ""
            val part = (one.messages.lastOrNull { it is Answer } as? Answer)?.parts?.lastOrNull()
            val e = app.store.engine
            val text = when {
                app.store.asks.any { it.thread == one.id } || app.store.questions.any { it.thread == one.id } -> "Waiting for you"
                part is ToolUse && part.doing < Doing.Done -> describe(part, one.folder).let { "${it.verb} ${it.what}" }
                e.state == "reading" && e.total > 0 -> "Reading"
                else -> "Working"
            }
            return (if (working.size > 1) "${working.size} threads" else one.name) to text
        }

        /** Stay while other apps may use the model, or while one is on its way here. Android allows the start only while the user looks at the app. */
        fun share(app: App) { channels(app); runCatching { app.startForegroundService(Intent(app, WorkService::class.java)) } }

        fun update(app: App, thread: Thread, running: Boolean) {
            channels(app)
            val shade = app.getSystemService(NotificationManager::class.java)
            val waits = app.store.asks.any { it.thread == thread.id }
            if (running && !waits) {
                shade.cancel(thread.id, 2)
                runCatching { app.startForegroundService(Intent(app, WorkService::class.java)) }
            } else if (!app.visible && app.settings.notify && thread.parent == null) {
                val last = thread.messages.lastOrNull { it is Answer } as? Answer
                val text = when {
                    waits -> "Needs your permission"
                    thread.failed -> "Stopped with an error"
                    else -> (last?.parts?.lastOrNull { it is Words } as? Words)?.text?.take(300) ?: "Finished"
                }
                shade.notify(thread.id, 2, Notification.Builder(app, "done").setSmallIcon(R.drawable.ic_mark).setContentTitle(thread.name).setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open(app, thread.id)).build())
            }
        }
    }
}
