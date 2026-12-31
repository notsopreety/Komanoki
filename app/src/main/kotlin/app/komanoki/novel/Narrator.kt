package app.komanoki.novel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.core.content.ContextCompat
import app.komanoki.App
import app.komanoki.MainActivity
import app.komanoki.R
import app.komanoki.data.Settings
import app.komanoki.ui.more
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uy.kohesive.injekt.api.get

data class Voice(val id: String, val name: String)

/** [at] is the paragraph being read, counted over the whole chapter. */
data class Narration(val chapterId: Long = 0, val title: String = "", val chapter: String = "", val at: Int = -1, val playing: Boolean = false)

/** Reads chapters aloud with the device's own voices. Lives with the app, so leaving the page does not stop the story. */
class Narrator(private val app: Context, private val settings: Settings, private val scope: CoroutineScope) {
    private var engine: TextToSpeech? = null
    private var lines: List<String> = emptyList()
    private val _state = MutableStateFlow(Narration())
    val state = _state.asStateFlow()

    /** Asked for when a chapter ends; answers with the next one, or null at the end. */
    var next: (suspend () -> Triple<Long, String, List<String>>?)? = null

    fun start(chapterId: Long, title: String, chapter: String, paragraphs: List<String>, from: Int) {
        lines = paragraphs
        _state.value = Narration(chapterId, title, chapter, from.coerceIn(0, (paragraphs.size - 1).coerceAtLeast(0)), true)
        ContextCompat.startForegroundService(app, Intent(app, NarratorService::class.java))
        val e = engine
        if (e != null) speak() else engine = TextToSpeech(app) { status ->
            if (status == TextToSpeech.SUCCESS) { listen(); scope.launch(Dispatchers.Main) { speak() } } else stop()
        }
    }

    private fun listen() = engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
        override fun onStart(id: String) {}
        @Deprecated("Deprecated in Java") override fun onError(id: String) = onDone(id)
        override fun onDone(id: String) {
            // Ids carry their turn, so a sentence stopped by hand does not push the story on.
            if (id != turn || !_state.value.playing) return
            scope.launch(Dispatchers.Main) { move(1) }
        }
    })

    private var turn = ""

    private fun speak() {
        val s = settings.state.value
        val now = _state.value
        val e = engine ?: return
        val text = lines.getOrNull(now.at) ?: return
        if (text.isBlank()) { move(1); return }
        e.setSpeechRate(s.voiceRate)
        e.setPitch(s.voicePitch)
        e.voices.orEmpty().firstOrNull { it.name == s.voice }?.let { e.voice = it }
        // Engines refuse very long texts, so feed them in sentences and only report the last one.
        val limit = TextToSpeech.getMaxSpeechInputLength() - 100
        val parts = if (text.length <= limit) listOf(text) else text.split(Regex("(?<=[.!?。！？])\\s*")).flatMap { it.chunked(limit) }
        turn = "u${System.nanoTime()}"
        parts.forEachIndexed { i, p -> e.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, if (i == parts.lastIndex) turn else "part") }
    }

    fun move(by: Int) {
        val now = _state.value
        val to = now.at + by
        when {
            to < 0 -> {}
            to < lines.size -> { _state.update { it.copy(at = to) }; if (now.playing) speak() }
            else -> scope.launch(Dispatchers.Main) {
                val more = next?.invoke() ?: return@launch stop()
                lines = more.third
                _state.update { it.copy(chapterId = more.first, chapter = more.second, at = 0) }
                if (_state.value.playing) speak()
            }
        }
    }

    fun jump(to: Int) { _state.update { it.copy(at = to) }; if (_state.value.playing) speak() }

    fun toggle() {
        val play = !_state.value.playing
        _state.update { it.copy(playing = play) }
        if (play) speak() else { turn = ""; engine?.stop() }
    }

    fun stop() {
        turn = ""
        engine?.stop()
        _state.value = Narration()
        app.stopService(Intent(app, NarratorService::class.java))
    }

    fun voices(): List<Voice> = engine?.voices.orEmpty().filter { !it.isNetworkConnectionRequired }.sortedBy { it.locale.toLanguageTag() }.map { Voice(it.name, "${it.locale.displayName} · ${it.name.takeLast(12)}") }

    /** Wakes the engine so [voices] has something to list. */
    fun warmUp(ready: () -> Unit) { if (engine != null) ready() else engine = TextToSpeech(app) { listen(); scope.launch(Dispatchers.Main) { ready() } } }
}

/** Keeps the narration alive in the background, with controls in the notification and on headsets. */
class NarratorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val narrator get() = (applicationContext as App).container.narrator
    private var session: MediaSession? = null

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "narration").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (!narrator.state.value.playing) narrator.toggle() }
                override fun onPause() { if (narrator.state.value.playing) narrator.toggle() }
                override fun onSkipToNext() = narrator.move(1)
                override fun onSkipToPrevious() = narrator.move(-1)
                override fun onStop() = narrator.stop()
            })
            isActive = true
        }
        show(narrator.state.value)
        scope.launch { narrator.state.collect { if (it.at >= 0) show(it) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) { "toggle" -> narrator.toggle(); "stop" -> narrator.stop(); "next" -> narrator.move(1); "back" -> narrator.move(-1) }
        return START_NOT_STICKY
    }

    private fun act(name: String) = PendingIntent.getService(this, name.hashCode(), Intent(this, NarratorService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    private fun show(n: Narration) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("narration", "Narration", NotificationManager.IMPORTANCE_LOW))
        val quiet = (applicationContext as App).container.settings.state.value.quietNotifications
        session?.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, if (quiet) "Komanoki" else n.chapter).putString(MediaMetadata.METADATA_KEY_ARTIST, if (quiet) "" else n.title).build())
        session?.setPlaybackState(
            PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP)
                .setState(if (n.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build(),
        )
        fun button(icon: Int, name: String, action: String) = Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), name, act(action)).build()
        val notification = Notification.Builder(this, "narration").setSmallIcon(R.drawable.ic_notification).setContentTitle(if (quiet) "Komanoki" else n.chapter).setContentText(if (quiet) null else n.title)
            .setContentIntent(PendingIntent.getActivity(this, 7, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
            .addAction(button(R.drawable.ic_skip_previous, "Back", "back")).addAction(button(if (n.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (n.playing) "Pause" else "Play", "toggle"))
            .addAction(button(R.drawable.ic_skip_next, "Next", "next")).addAction(button(R.drawable.ic_stop, "Stop", "stop"))
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1, 2)).setOngoing(n.playing).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(9, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(9, notification)
    }

    override fun onDestroy() {
        scope.cancel()
        session?.release()
        super.onDestroy()
    }
}
