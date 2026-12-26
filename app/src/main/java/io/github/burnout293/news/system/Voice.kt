package io.github.burnout293.news.system

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.burnout293.news.NewsApp
import io.github.burnout293.news.R
import io.github.burnout293.news.feed.Article
import io.github.burnout293.news.feed.Block
import io.github.burnout293.news.feed.Kind
import io.github.burnout293.news.feed.Page
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [voice]: the phone has no French voice, and only its settings can help. */
data class Trouble(val text: String, val voice: Boolean)

data class VoiceState(val title: String, val source: String, val playing: Boolean, val speed: Float)

/** Reads an article, or the main titles, aloud with the phone's own voice. */
class Voice(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<VoiceState?>(null)
    val state: StateFlow<VoiceState?> = _state.asStateFlow()

    private var engine: TextToSpeech? = null
    private var ready = false
    private var parts = emptyList<String>()
    private var at = 0

    /** Why the last reading did not start. */
    private val _problem = MutableStateFlow<Trouble?>(null)
    val problem: StateFlow<Trouble?> = _problem.asStateFlow()

    /** Android only gives the sound to an app in front or to a running service: nothing is said before that. */
    private var held = false
    private var fetching: Job? = null

    /** Changes at each start, so that the end of an interrupted sentence is not taken for the end of the new one. */
    private var turn = 0
    private var speed = 1f

    private val audio = context.getSystemService(AudioManager::class.java)
    private val speech = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(speech).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { if (it < 0) pause() }.build()

    /** [onProblem] is called with a sentence for the user when the phone cannot speak. */
    fun start(article: Article, page: Page, onProblem: (String) -> Unit) {
        if (begin(article.title, article.source)) say(parts(page), onProblem)
    }

    /**
     * Reads the main titles. The service starts at once, while Android still remembers the touch;
     * the articles come after. False when Android refuses: an app out of sight may not always start one.
     */
    fun startNews(app: NewsApp, onProblem: (String) -> Unit): Boolean {
        if (!begin("Les titres de l’actualité", "Sindry News")) return false
        fetching = scope.launch {
            val top = app.top()
            if (top.isEmpty()) {
                return@launch fail(Trouble("Aucun article à lire pour le moment. Vérifie ta connexion et tes sources.", voice = false), onProblem)
            }
            say(top.flatMap { parts(Page(it.title, listOf(Block(Kind.TEXT, it.summary)))) }, onProblem)
        }
        return true
    }

    private fun begin(title: String, source: String): Boolean {
        fetching?.cancel()
        turn++
        engine?.stop()
        parts = emptyList()
        at = 0
        _problem.value = null
        _state.value = VoiceState(title, source, true, speed)
        try {
            context.startForegroundService(Intent(context, VoiceService::class.java))
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException, which older phones do not know.
            Log.w("Voice", "Service refused", e)
            stop()
            return false
        }
        return true
    }

    private fun say(text: List<String>, onProblem: (String) -> Unit) {
        parts = text
        if (ready) return go()
        fun fail(why: String) = fail(Trouble(why, voice = true), onProblem)
        engine?.shutdown()
        engine = TextToSpeech(context) { status ->
            scope.launch {
                if (_state.value == null) return@launch // Stopped in the meantime.
                val voice = engine
                if (status != TextToSpeech.SUCCESS || voice == null) return@launch fail("Ton téléphone n’a pas de synthèse vocale active.")
                val french = voice.setLanguage(Locale.FRENCH)
                if (french == TextToSpeech.LANG_MISSING_DATA || french == TextToSpeech.LANG_NOT_SUPPORTED) return@launch fail("Ajoute la voix française dans les réglages d’Android.")
                voice.setAudioAttributes(speech)
                voice.setOnUtteranceProgressListener(listener)
                ready = true
                go()
            }
        }
    }

    private fun fail(why: Trouble, onProblem: (String) -> Unit) {
        stop()
        _problem.value = why
        onProblem(why.text)
    }

    /** The service is in place. */
    fun hold() {
        if (_state.value == null || held) return
        held = true
        go()
    }

    /** Speaks once the text, the voice and the service are all there, unless paused meanwhile. */
    private fun go() {
        if (!held || !ready || parts.isEmpty() || _state.value?.playing != true) return
        if (audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) speak() else pause()
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(id: String) = Unit
        override fun onDone(id: String) = next(id)

        @Deprecated("Deprecated in Java")
        override fun onError(id: String) = next(id)
    }

    private fun next(id: String) {
        scope.launch {
            if (id != "$turn/$at") return@launch
            at++
            if (at < parts.size) speak() else stop()
        }
    }

    private fun speak() {
        val voice = engine ?: return
        turn++
        voice.setSpeechRate(speed)
        voice.speak(parts.getOrNull(at) ?: return stop(), TextToSpeech.QUEUE_FLUSH, null, "$turn/$at")
    }

    fun pause() {
        turn++
        engine?.stop()
        _state.update { it?.copy(playing = false) }
    }

    /** Goes on from the start of the sentence that was cut. */
    fun resume() {
        _state.update { it?.copy(playing = true) }
        go()
    }

    fun toggle() = if (_state.value?.playing == true) pause() else resume()

    fun faster() {
        speed = when (speed) { 1f -> 1.25f; 1.25f -> 1.5f; else -> 1f }
        _state.update { it?.copy(speed = speed) }
        if (_state.value?.playing == true) go()
    }

    fun stop() {
        fetching?.cancel()
        held = false
        parts = emptyList()
        turn++
        engine?.stop()
        engine?.shutdown()
        engine = null
        ready = false
        audio.abandonAudioFocusRequest(focus)
        _state.value = null
    }

    companion object {
        private val SENTENCE = Regex("(?<=[.!?…])\\s+(?=[\\p{Lu}«\"])")

        /** Short pieces: the voice can then stop, go on and change speed without starting over. */
        fun parts(page: Page): List<String> = (listOf(page.title) + page.blocks.filter { it.kind != Kind.IMAGE }.map { it.text })
            .flatMap { it.split(SENTENCE) }.flatMap { it.chunked(3000) }.filter { it.isNotBlank() }
    }
}

/** Keeps the reading alive with the screen off, and puts its buttons among the notifications. */
class VoiceService : Service() {
    private lateinit var session: MediaSession
    private val voice get() = (application as NewsApp).voice
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "SindryNews").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = voice.resume()
                override fun onPause() = voice.pause()
                override fun onStop() = voice.stop()
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            TOGGLE -> voice.toggle()
            STOP -> voice.stop()
        }
        val now = voice.state.value
        // Android demands a notification soon after the start, even to leave at once.
        ServiceCompat.startForeground(this, ID, notice(now), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        voice.hold()
        if (watch == null) watch = (application as NewsApp).scope.launch {
            voice.state.collect { state ->
                if (state == null) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    session.isActive = true
                    session.setPlaybackState(
                        PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
                            .setState(if (state.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, state.speed).build(),
                    )
                    getSystemService(android.app.NotificationManager::class.java).notify(ID, notice(state))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notice(state: VoiceState?): android.app.Notification {
        Notices.channels(this)
        fun action(name: String) = android.app.PendingIntent.getService(this, name.hashCode(), Intent(this, VoiceService::class.java).setAction(name), android.app.PendingIntent.FLAG_IMMUTABLE)
        val playing = state?.playing == true
        return NotificationCompat.Builder(this, Notices.VOICE).setSmallIcon(R.drawable.ic_notice).setContentTitle(state?.title ?: "Écoute")
            .setContentText(state?.source).setContentIntent(Notices.open(this)).setOngoing(playing).setOnlyAlertOnce(true).setSilent(true)
            .addAction(if (playing) R.drawable.g_pause else R.drawable.g_play, if (playing) "Mettre en pause" else "Reprendre", action(TOGGLE))
            .addAction(R.drawable.g_x, "Arrêter", action(STOP)).build()
    }

    override fun onDestroy() {
        watch?.cancel()
        session.release()
        super.onDestroy()
    }

    companion object {
        private const val ID = 2
        const val TOGGLE = "io.github.burnout293.news.TOGGLE"
        const val STOP = "io.github.burnout293.news.STOP"
    }
}
