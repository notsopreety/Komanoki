package app.komanoki.work

import app.komanoki.Container
import kotlinx.coroutines.flow.first
import androidx.core.content.edit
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
import app.komanoki.data.AppSettings
import app.komanoki.data.DownloadState
import app.komanoki.data.friendly
import app.komanoki.source.Status
import app.komanoki.widget.ReadingWidget
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.add
import uy.kohesive.injekt.api.get

private const val DOWNLOADS = "downloads"
private const val CHAPTERS = "chapters"
private const val SUGGESTIONS = "suggestions"
private const val DOWNLOAD_ID = 1
private const val SUGGESTION_ID = 2

private fun Context.notifier(): NotificationManagerCompat = NotificationManagerCompat.from(this).also {
    it.createNotificationChannelsCompat(
        listOf(
            NotificationChannelCompat.Builder(DOWNLOADS, NotificationManagerCompat.IMPORTANCE_LOW).setName("Downloads").build(),
            NotificationChannelCompat.Builder(CHAPTERS, NotificationManagerCompat.IMPORTANCE_DEFAULT).setName("New chapters").build(),
            NotificationChannelCompat.Builder(SUGGESTIONS, NotificationManagerCompat.IMPORTANCE_LOW).setName("Suggestions").build(),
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
            .setContentTitle(if (c.settings.state.value.quietNotifications) "Downloading" else title)
            .setContentText(if (c.settings.state.value.quietNotifications) "$done of $total" else if (total > 0) "$chapter · $done of $total" else chapter)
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

/** What the background checks did lately, for finding out why one did not come. Stays on the device. */
object CheckLog {
    private fun file(context: Context) = java.io.File(context.filesDir, "checks.txt")
    private fun now() = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date())

    @Synchronized fun start(context: Context) = add(context, "Started ${now()}")
    @Synchronized fun add(context: Context, line: String) {
        val kept = read(context).takeLast(400)
        runCatching { file(context).writeText((kept + line.replace('\n', ' ')).joinToString("\n")) }
    }
    @Synchronized fun read(context: Context): List<String> = runCatching { file(context).readLines() }.getOrDefault(emptyList()).filter { it.isNotBlank() }
    fun clear(context: Context) { file(context).delete() }
}

/** Looks for new chapters of library titles, as often as the user asked for. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val c = (context as App).container
        val s = c.settings.state.value
        CheckLog.start(context)
        val lately = if (s.checkHistory) c.db.manga().readLately(System.currentTimeMillis() - 90L * 86_400_000) else emptyList()
        val wanted = (c.db.manga().libraryOnce() + lately).filterNot { (s.skipFinished && it.state == Status.Completed) || (s.skipUnstarted && it.lastReadAt == 0L) }.mapTo(HashSet()) { it.id }
        val failed = c.library.refreshLibrary(
            wanted,
            history = s.checkHistory,
            onFailed = { m, why -> CheckLog.add(context, "${m.title}: $why") },
            onFresh = { manga, count ->
                CheckLog.add(context, "${manga.title}: $count new")
                if (s.downloadNew) c.downloads.add(c.db.chapters().list(manga.id).filter { !it.read && it.foundAt > 0 && (manga.branch == null || it.branch == manga.branch) }.take(count))
                if (context.mayNotify() && !(s.adultQuiet && manga.adult)) {
                    @Suppress("MissingPermission")
                    context.notifier().notify(
                        manga.id.hashCode(),
                        NotificationCompat.Builder(context, CHAPTERS).setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle(if (s.quietNotifications) "New chapters" else manga.title)
                            .setContentText(if (s.quietNotifications) null else if (count == 1) "1 new chapter" else "$count new chapters")
                            .setAutoCancel(true).setGroup(CHAPTERS).setContentIntent(context.open(MainActivity.TITLE, manga.id)).build(),
                    )
                }
            },
            onProgress = {},
        )
        CheckLog.add(context, "Done. ${wanted.size} titles, $failed could not be checked")
        c.trackers.retry()
        runCatching { c.updater.check() }
        ReadingWidget.refresh(context)
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, s: AppSettings) {
            val work = WorkManager.getInstance(context)
            if (!s.checkUpdates) { work.cancelUniqueWork(CHAPTERS); return }
            work.enqueueUniquePeriodicWork(
                CHAPTERS, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<UpdateWorker>(s.checkEveryHours.toLong(), TimeUnit.HOURS).setInitialDelay(1, TimeUnit.HOURS)
                    .setConstraints(Constraints(requiredNetworkType = if (s.checkOnWifi) NetworkType.UNMETERED else NetworkType.CONNECTED, requiresBatteryNotLow = true)).build(),
            )
        }
    }
}

/** Now and then, one title the user may like. */
class SuggestWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val c = (context as App).container
        if (!context.mayNotify() || c.settings.state.value.incognito) return Result.success()
        val told = c.searches.getStringSet("suggested", emptySet()).orEmpty()
        val pick = c.insights.forYou().first().firstOrNull { it.title !in told } ?: return Result.success()
        c.searches.edit { putStringSet("suggested", told + pick.title) }
        val tap = PendingIntent.getActivity(
            context, SUGGESTION_ID, Intent(context, MainActivity::class.java).setAction(MainActivity.FIND).putExtra(MainActivity.FIND, pick.title).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val quiet = c.settings.state.value.quietNotifications
        @Suppress("MissingPermission")
        context.notifier().notify(
            SUGGESTION_ID,
            NotificationCompat.Builder(context, SUGGESTIONS).setSmallIcon(R.drawable.ic_notification).setContentTitle(if (quiet) "A suggestion for you" else pick.title)
                .setContentText(if (quiet) null else "Readers of your titles like this one" + if (pick.genres.isEmpty()) "" else " · ${pick.genres.take(3).joinToString()}").setAutoCancel(true).setContentIntent(tap).build(),
        )
        return Result.success()
    }

    companion object {
        fun schedule(context: Context, on: Boolean) {
            val work = WorkManager.getInstance(context)
            if (on) work.enqueueUniquePeriodicWork(SUGGESTIONS, ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<SuggestWorker>(3, TimeUnit.DAYS).setInitialDelay(1, TimeUnit.DAYS).setConstraints(Constraints(requiredNetworkType = if ((context.applicationContext as App).container.settings.state.value.suggestOnWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)).build()) else work.cancelUniqueWork(SUGGESTIONS)
        }
    }
}

/** Meets the user's other devices in the sync folder. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (runCatching { meet((applicationContext as App).container) }.isSuccess) Result.success() else Result.retry()

    private suspend fun meet(c: Container) {
        if (c.settings.state.value.syncFolder.isNotEmpty()) c.sync.run()
        if (c.kotatsu.account.isNotEmpty()) c.kotatsu.sync()
    }

    companion object {
        /** Runs while there is a folder or a server to meet in. */
        fun schedule(context: Context) {
            val work = WorkManager.getInstance(context)
            val c = (context.applicationContext as App).container
            val on = c.settings.state.value.syncFolder.isNotEmpty() || c.kotatsu.account.isNotEmpty()
            if (on) work.enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).build()) else work.cancelUniqueWork("sync")
        }
    }
}

/** Backs up every few days, where the user asked for it. */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (runCatching { (applicationContext as App).container.autoBackup.run() }.isSuccess) Result.success() else if (runAttemptCount < 5) Result.retry() else Result.failure()

    companion object {
        fun schedule(context: Context) {
            val work = WorkManager.getInstance(context)
            val days = (context.applicationContext as App).container.settings.state.value.backupEvery
            if (days > 0) work.enqueueUniquePeriodicWork("backup", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<BackupWorker>(days.toLong(), TimeUnit.DAYS).setInitialDelay(1, TimeUnit.HOURS).build()) else work.cancelUniqueWork("backup")
        }
    }
}
