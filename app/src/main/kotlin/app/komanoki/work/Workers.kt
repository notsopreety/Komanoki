package app.komanoki.work

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.komanoki.App
import app.komanoki.MainActivity
import app.komanoki.R
import app.komanoki.data.DownloadState
import app.komanoki.data.friendly
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update

private const val DOWNLOADS = "downloads"
private const val CHAPTERS = "chapters"
private const val DOWNLOAD_ID = 1

private fun Context.notifier(): NotificationManagerCompat = NotificationManagerCompat.from(this).also {
    it.createNotificationChannelsCompat(
        listOf(
            NotificationChannelCompat.Builder(DOWNLOADS, NotificationManagerCompat.IMPORTANCE_LOW).setName("Downloads").build(),
            NotificationChannelCompat.Builder(CHAPTERS, NotificationManagerCompat.IMPORTANCE_DEFAULT).setName("New chapters").build(),
        ),
    )
}

private fun Context.open(extra: String, value: Long = 0): PendingIntent = PendingIntent.getActivity(
    this, (extra + value).hashCode(),
    Intent(this, MainActivity::class.java).putExtra(extra, value).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

private fun Context.mayNotify() = Build.VERSION.SDK_INT < 33 ||
    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/** Works through the queue one chapter at a time. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val c = (context.applicationContext as App).container

    override suspend fun getForegroundInfo() = foreground(notification("Getting ready", "", 0, 0))

    override suspend fun doWork(): Result {
        runCatching { setForeground(getForegroundInfo()) } // Not allowed from the background on some versions; the work still runs.
        val dao = c.db.downloads()
        while (true) {
            val item = dao.next() ?: return Result.success()
            val chapter = c.db.chapters().get(item.chapterId)
            if (chapter == null) {
                dao.remove(listOf(item.chapterId))
                continue
            }
            val title = c.db.manga().get(chapter.mangaId)?.title.orEmpty()
            try {
                dao.update(item.chapterId, DownloadState.Running, item.done, item.total)
                c.downloads.save(chapter) { done, total ->
                    dao.update(item.chapterId, DownloadState.Running, done, total)
                    show(notification(title, chapter.name, done, total))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Losing the network is not the chapter's fault: WorkManager restarts us when it is back.
                if (!c.net.online.value) return Result.retry()
                dao.update(item.chapterId, DownloadState.Failed, 0, 0, e.friendly())
            }
        }
    }

    private fun show(notification: Notification) {
        if (applicationContext.mayNotify()) {
            @Suppress("MissingPermission")
            applicationContext.notifier().notify(DOWNLOAD_ID, notification)
        }
    }

    private fun notification(title: String, chapter: String, done: Int, total: Int): Notification {
        val context = applicationContext
        context.notifier()
        val pause = PendingIntent.getBroadcast(
            context, 0, Intent(context, PauseReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, DOWNLOADS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(if (total > 0) "$chapter · $done of $total" else chapter)
            .setProgress(total, done, total == 0)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(context.open(MainActivity.DOWNLOADS))
            .addAction(0, "Pause", pause)
            .build()
    }

    private fun foreground(notification: Notification) = if (Build.VERSION.SDK_INT >= 29) {
        ForegroundInfo(DOWNLOAD_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    } else {
        ForegroundInfo(DOWNLOAD_ID, notification)
    }
}

class PauseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = (context.applicationContext as App).container.downloads.pause()
}

/** Looks for new chapters of library titles a few times a day. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val c = (context as App).container
        c.library.refreshLibrary(
            onFresh = { manga, count ->
                if (context.mayNotify()) {
                    @Suppress("MissingPermission")
                    context.notifier().notify(
                        manga.id.hashCode(),
                        NotificationCompat.Builder(context, CHAPTERS)
                            .setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle(manga.title)
                            .setContentText(if (count == 1) "1 new chapter" else "$count new chapters")
                            .setAutoCancel(true)
                            .setContentIntent(context.open(MainActivity.TITLE, manga.id))
                            .build(),
                    )
                }
            },
            onProgress = {},
        )
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, on: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!on) {
                work.cancelUniqueWork(CHAPTERS)
                return
            }
            work.enqueueUniquePeriodicWork(
                CHAPTERS, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<UpdateWorker>(8, TimeUnit.HOURS)
                    .setInitialDelay(1, TimeUnit.HOURS)
                    .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED, requiresBatteryNotLow = true))
                    .build(),
            )
        }
    }
}
