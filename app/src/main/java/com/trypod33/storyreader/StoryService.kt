package com.trypod33.storyreader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class StoryService : Service() {

    companion object {
        const val ACTION_OPEN = "com.trypod33.storyreader.OPEN"
        const val ACTION_TOGGLE = "com.trypod33.storyreader.TOGGLE"
        const val ACTION_PLAY = "com.trypod33.storyreader.PLAY"
        const val ACTION_PAUSE = "com.trypod33.storyreader.PAUSE"
        const val ACTION_STOP = "com.trypod33.storyreader.STOP"
        const val ACTION_SEEK_BACK = "com.trypod33.storyreader.SEEK_BACK"
        const val ACTION_SEEK_FWD = "com.trypod33.storyreader.SEEK_FWD"

        @Volatile var inst: StoryService? = null

        @JvmStatic fun speedChanged() {
            val s = inst ?: return
            val rate = Prefs.speed(s.applicationContext)
            s.tts?.setSpeechRate(rate)
            s.player?.let { p ->
                try {
                    p.playbackParams = p.playbackParams.setSpeed(rate)
                } catch (_: Exception) {}
            }
        }

        @JvmStatic fun voiceChanged() {
            inst?.restartCurrent()
        }
    }

    // --- shared playback state ---
    private var tts: TextToSpeech? = null
    private var ready = false
    private var forceDevice = false          // set when neural is unreachable
    private val DEFAULT_NEURAL_VOICE = "en-US-AvaNeural"
    private var neuralActive = false
    private var chunks: List<String> = emptyList()
    private var idx = 0
    private var book = ""
    private var paused = true
    private var stopping = false
    private var wake: PowerManager.WakeLock? = null
    private var focus: AudioFocusRequest? = null

    // --- neural engine state ---
    private var player: MediaPlayer? = null
    private var words: List<EdgeTts.Word> = emptyList()
    private var wordIdx = -1
    private var resuming = false
    private var resumeMs = 0L
    private val synthRunning = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        inst = this
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("playback", "Playback", NotificationManager.IMPORTANCE_LOW))
        }
        tts = TextToSpeech(this) { st ->
            ready = st == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.US
                applyVoice()
                if (!paused) speak()
            } else if (useNeural()) {
                // device engine missing is fine when neural voices are on
                if (!paused) speak()
            } else {
                Live.state = "No speech engine found on this device"
                updateNotif()
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utt: String?) {}
            override fun onDone(utt: String?) {
                if (stopping || paused) return
                advance()
            }
            override fun onError(utt: String?, code: Int) {
                if (stopping || paused) return
                advance()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utt: String?) {
                if (stopping || paused) return
                advance()
            }
            override fun onRangeStart(utt: String?, start: Int, end: Int, frame: Int) {
                if (stopping || paused) return
                if (Live.chunkIndex != idx) return
                if (start != Live.wordStart || end != Live.wordEnd) {
                    Live.wordStart = start
                    Live.wordEnd = end
                    Live.post()
                }
            }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        when (intent?.action) {
            ACTION_OPEN -> {
                val path = intent.getStringExtra("path") ?: return START_NOT_STICKY
                val name = intent.getStringExtra("name") ?: "book"
                val chunk = intent.getIntExtra("chunk", 0)
                val autoplay = intent.getBooleanExtra("autoplay", true)
                val text = try { File(path).readText() } catch (e: Exception) { "" }
                if (text.isBlank()) {
                    Live.state = "Could not read that file"
                    stopSelf()
                    return START_NOT_STICKY
                }
                stopAudio()
                chunks = Extract.chunkify(text)
                val pane = StringBuilder()
                val offs = ArrayList<Int>()
                for (c in chunks) {
                    if (pane.isNotEmpty()) pane.append("\n\n")
                    offs.add(pane.length)
                    pane.append(c)
                }
                Live.fullText = pane.toString()
                Live.chunkOffsets = offs.toIntArray()
                book = name
                idx = if (chunks.isEmpty()) 0 else chunk.coerceIn(0, chunks.size - 1)
                paused = !autoplay
                stopping = false
                resumeMs = Prefs.posMs(this, name)
                resuming = resumeMs > 0
                Live.book = name
                startForeground(1, buildNotif())
                if (paused) {
                    speak()
                    Live.state = "Loaded, paragraph ${idx + 1} of ${chunks.size}. Tap Play."
                    Live.post()
                } else {
                    grabFocus()
                    speak()
                }
            }
            ACTION_TOGGLE -> if (paused) resume() else pause()
            ACTION_PLAY -> { paused = false; speak() }
            ACTION_PAUSE -> if (!paused) pause()
            ACTION_STOP -> stopPlayback()
            ACTION_SEEK_BACK -> seekBy(-15)
            ACTION_SEEK_FWD -> seekBy(15)
        }
        return START_NOT_STICKY
    }

    // region engines

    // Anything not explicitly set to a device voice now reads with a neural voice.
    private fun engineLabel(): String = if (neuralActive) "neural voice" else "device voice"

    private fun useNeural(): Boolean =
        !forceDevice && Prefs.voiceKind(applicationContext) != "device"

    private fun neuralVoiceName(): String? {
        if (!useNeural()) return null
        val saved = Prefs.voiceName(applicationContext) ?: return DEFAULT_NEURAL_VOICE
        // A stored name from the old device list is not a neural voice; fall back to the default one.
        val known = EdgeTts.VOICES.any { it.first == saved }
        return if (known) saved else DEFAULT_NEURAL_VOICE
    }

    private fun speak() {
        if (chunks.isEmpty()) return
        if (idx >= chunks.size) { finished(); return }
        Live.chunkIndex = idx
        Live.chunkText = chunks[idx]
        Live.chunkOffset = if (idx < Live.chunkOffsets.size) Live.chunkOffsets[idx] else 0
        Live.wordStart = -1
        Live.wordEnd = -1
        Live.state = if (paused) "Paused at paragraph ${idx + 1} of ${chunks.size} (${engineLabel()})"
                     else "Reading, paragraph ${idx + 1} of ${chunks.size} (${engineLabel()})"
        Live.post()
        if (paused) { updateNotif(); return }   // fill the pane, play nothing
        if (wake == null) {
            wake = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "storyreader:tts")
        }
        if (wake?.isHeld == false) wake?.acquire()
        neuralActive = useNeural()
        if (neuralActive) speakNeural() else speakDevice()
        updateNotif()
    }

    // Rewind / fast-forward: neural mode seeks the audio, device mode jumps a paragraph.
    private fun seekBy(sec: Int) {
        if (chunks.isEmpty()) return
        if (useNeural()) {
            val p = player
            if (p != null && !paused) {
                val target = p.currentPosition + sec * 1000
                when {
                    target < 0 -> if (idx > 0) { idx--; speak() } else p.seekTo(0)
                    target >= p.duration -> if (idx + 1 < chunks.size) { idx++; speak() }
                    else -> {
                        p.seekTo(target)
                        if (book.isNotEmpty()) { Prefs.setPos(this, book, idx); Prefs.setPosMs(this, book, target.toLong()) }
                    }
                }
                return
            }
            // paused or between chunks: shift the resume point and start from there
            val nt = Prefs.posMs(this, book) + sec * 1000L
            if (nt < 0 && idx > 0) {
                idx--
                Prefs.setPos(this, book, idx)
                Prefs.setPosMs(this, book, 0L)
            } else {
                Prefs.setPosMs(this, book, nt.coerceAtLeast(0L))
            }
            paused = false
            resuming = true
            resumeMs = Prefs.posMs(this, book)
            speak()
        } else {
            val nidx = (idx + if (sec >= 0) 1 else -1).coerceIn(0, chunks.size - 1)
            if (nidx != idx) { idx = nidx; paused = false; speak() } else if (sec >= 0) finished()
        }
    }

    private fun restartCurrent() {
        if (chunks.isEmpty() || paused) return
        stopAudio()
        speak()
    }

    private fun advance() {
        idx++
        if (idx < chunks.size) speak() else finished()
    }

    // region device engine (system TTS)

    private fun applyVoice() {
        val t = tts ?: return
        if (Prefs.voiceKind(applicationContext) != "device") return
        val saved = Prefs.voiceName(applicationContext) ?: return
        t.voices?.find { it.name == saved }?.let { v -> t.voice = v }
    }

    private fun speakDevice() {
        val t = tts ?: return
        if (!ready) { Live.state = "No speech engine found on this device"; Live.post(); return }
        t.setSpeechRate(Prefs.speed(applicationContext))
        applyVoice()
        val b = Bundle()
        b.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f)
        t.speak(chunks[idx], TextToSpeech.QUEUE_FLUSH, b, "u$idx")
    }

    // region neural engine (Edge voices, MediaPlayer)

    private fun speakNeural() {
        val voice = neuralVoiceName()
        if (voice == null) { forceDevice = true; speakDevice(); return }
        ensureChunk(idx) { ok, file, w ->
            if (stopping || paused) return@ensureChunk
            if (!ok) {
                forceDevice = true
                Live.state = "Neural voice unreachable (offline or blocked); using device voice"
                Live.post()
                stopAudio()
                neuralActive = false
                speakDevice()
                return@ensureChunk
            }
            playFile(file, w)
        }
        if (idx + 1 < chunks.size) {
            val next = idx + 1
            ensureChunk(next) { _, _, _ -> /* prefetch only */ }
        }
    }

    private fun cacheFiles(i: Int, text: String, voice: String): Pair<File, File> {
        val dir = File(cacheDir, "neural").apply { mkdirs() }
        val key = MessageDigest.getInstance("SHA-1")
            .digest((voice + "\u0000" + text).toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format("%02x", it) }
        return Pair(File(dir, "$key.mp3"), File(dir, "$key.json"))
    }

    private fun ensureChunk(i: Int, cb: (Boolean, File, List<EdgeTts.Word>) -> Unit) {
        val voice = neuralVoiceName() ?: return cb(false, File("/"), emptyList())
        val text = chunks[i]
        val (f, wf) = cacheFiles(i, text, voice)
        if (f.exists() && wf.exists()) {
            val w = try { readWords(wf) } catch (e: Exception) { emptyList() }
            if (w.isNotEmpty()) { cb(true, f, w); return }
        }
        if (!synthRunning.compareAndSet(false, true)) {
            // another synth in flight; retry shortly on main thread
            main.postDelayed({ ensureChunk(i, cb) }, 800)
            return
        }
        if (i == idx) {
            Live.state = "Preparing neural voice, paragraph ${i + 1} of ${chunks.size}"
            Live.post()
        }
        thread(name = "edge-synth-$i") {
            try {
                val res = EdgeTts.synthesize(text, voice)
                f.writeBytes(res.mp3)
                writeWords(wf, res.words)
                main.post { synthRunning.set(false); cb(true, f, res.words) }
            } catch (e: Exception) {
                main.post { synthRunning.set(false); cb(false, File("/"), emptyList()) }
            }
        }
    }

    private fun playFile(f: File, w: List<EdgeTts.Word>) {
        stopAudio()
        words = w
        wordIdx = -1
        val p = MediaPlayer()
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build())
            p.setDataSource(f.absolutePath)
            p.setOnCompletionListener {
                releasePlayer()
                if (stopping || paused) return@setOnCompletionListener
                advance()
            }
            p.setOnErrorListener { _, _, _ ->
                releasePlayer()
                if (!stopping && !paused) advance()
                true
            }
            p.prepare()
            val rate = Prefs.speed(applicationContext)
            if (rate != 1.0f) p.playbackParams = p.playbackParams.setSpeed(rate)
            if (resuming && resumeMs > 0) {
                p.seekTo(resumeMs.toInt())
                resuming = false
                resumeMs = 0L
            }
            p.start()
            player = p
            startTicker()
        } catch (e: Exception) {
            releasePlayer()
            forceDevice = true
            Live.state = "Could not play neural audio; using device voice"
            Live.post()
            neuralActive = false
            speakDevice()
        }
    }

    private fun startTicker() {
        val tick = object : Runnable {
            override fun run() {
                val p = player
                if (p == null || paused || stopping) return
                try {
                    val pos = p.currentPosition.toLong()
                    var j = wordIdx
                    if (j < 0) j = 0
                    while (j < words.size && words[j].startMs > pos) j--
                    var k = if (j < 0) 0 else j
                    while (k < words.size && words[k].startMs <= pos) k++
                    val cur = k - 1
                    if (cur >= 0 && cur < words.size && cur != wordIdx) {
                        wordIdx = cur
                        val w = words[cur]
                        if (Live.chunkIndex == idx) {
                            Live.wordStart = w.charStart
                            Live.wordEnd = w.charEnd
                            Live.post()
                        }
                    }
                } catch (_: Exception) {}
                main.postDelayed(this, 100)
            }
        }
        main.post(tick)
    }

    private fun releasePlayer() {
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    private fun stopAudio() {
        tts?.stop()
        releasePlayer()
        wordIdx = -1
    }

    private fun writeWords(f: File, w: List<EdgeTts.Word>) {
        val sb = StringBuilder("[")
        w.forEachIndexed { i, x ->
            if (i > 0) sb.append(",")
            sb.append("[${x.startMs},${x.durMs},${x.charStart},${x.charEnd}]")
        }
        sb.append("]")
        f.writeText(sb.toString())
    }

    private fun readWords(f: File): List<EdgeTts.Word> {
        val arr = org.json.JSONArray(f.readText())
        val out = ArrayList<EdgeTts.Word>(arr.length())
        for (i in 0 until arr.length()) {
            val a = arr.getJSONArray(i)
            out.add(EdgeTts.Word(a.getLong(0), a.getLong(1), a.getInt(2), a.getInt(3)))
        }
        return out
    }

    // region transport

    private fun pause() {
        paused = true
        if (useNeural() && player != null) {
            val pos = try { player?.currentPosition?.toLong() ?: 0L } catch (e: Exception) { 0L }
            if (book.isNotEmpty()) { Prefs.setPos(this, book, idx); Prefs.setPosMs(this, book, pos) }
        } else {
            if (book.isNotEmpty()) Prefs.setPos(this, book, idx)
        }
        stopAudio()
        Live.state = "Paused at paragraph ${idx + 1} of ${chunks.size}"
        Live.wordStart = -1
        Live.wordEnd = -1
        Live.post()
        if (wake?.isHeld == true) wake?.release()
        updateNotif()
    }

    private fun resume() {
        paused = false
        if (useNeural()) {
            val ms = Prefs.posMs(this, book)
            if (ms > 0) { resuming = true; resumeMs = ms }
        }
        grabFocus()
        speak()
    }

    private fun finished() {
        paused = true
        stopAudio()
        if (book.isNotEmpty()) { Prefs.setPos(this, book, 0); Prefs.setPosMs(this, book, 0) }
        Live.state = "Finished"
        Live.chunkIndex = -1
        Live.chunkText = ""
        Live.wordStart = -1
        Live.wordEnd = -1
        Live.post()
        if (wake?.isHeld == true) wake?.release()
        abandonFocus()
        stopForeground(true)
        stopSelf()
    }

    private fun stopPlayback() {
        paused = true
        stopping = true
        if (useNeural() && player != null) {
            val pos = try { player?.currentPosition?.toLong() ?: 0L } catch (e: Exception) { 0L }
            if (book.isNotEmpty()) { Prefs.setPos(this, book, idx); Prefs.setPosMs(this, book, pos) }
        } else {
            if (book.isNotEmpty()) Prefs.setPos(this, book, idx)
        }
        stopAudio()
        Live.state = if (chunks.isEmpty()) "Idle" else "Stopped at paragraph ${idx + 1} of ${chunks.size}"
        Live.wordStart = -1
        Live.wordEnd = -1
        Live.post()
        if (wake?.isHeld == true) wake?.release()
        abandonFocus()
        stopForeground(true)
        stopSelf()
    }

    private fun grabFocus() {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) {
            if (focus == null) {
                focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
            }
            am.requestAudioFocus(focus!!)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonFocus() {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) focus?.let { am.abandonAudioFocusRequest(it) }
    }

    private fun buildNotif(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggle = PendingIntent.getService(
            this, 2, Intent(this, StoryService::class.java).setAction(ACTION_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 3, Intent(this, StoryService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "playback") else Notification.Builder(this)
        b.setContentTitle(book.ifEmpty { "Story Reader" })
            .setContentText(Live.state)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .addAction(0, if (paused) "Play" else "Pause", toggle)
            .addAction(0, "Stop", stop)
        return b.build()
    }

    private fun updateNotif() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(1, buildNotif())
    }

    override fun onDestroy() {
        stopping = true
        inst = null
        stopAudio()
        tts?.shutdown()
        tts = null
        if (wake?.isHeld == true) wake?.release()
        super.onDestroy()
    }
}
