package com.trypod33.storyreader

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Microsoft Edge neural voices over the same free, keyless protocol edge-tts uses.
// No account, no API key: a public read-aloud endpoint.
object EdgeTts {
    private const val TAG = "EdgeTts"
    private const val VERSION = "2-143.0.3650.75"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"
    private const val ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
    private const val WSS_URL =
        "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"

    // ShortName, display label
    val VOICES: List<Pair<String, String>> = listOf(
        "en-US-GuyNeural" to "Neural: Guy",
        "en-US-AriaNeural" to "Neural: Aria",
        "en-US-ChristopherNeural" to "Neural: Christopher",
        "en-US-AndrewNeural" to "Neural: Andrew",
        "en-US-BrianNeural" to "Neural: Brian",
        "en-US-AvaNeural" to "Neural: Ava",
        "en-US-EmmaNeural" to "Neural: Emma",
        "en-US-JennyNeural" to "Neural: Jenny",
        "en-US-EricNeural" to "Neural: Eric",
        "en-US-RogerNeural" to "Neural: Roger",
        "en-US-MichelleNeural" to "Neural: Michelle",
        "en-US-NancyNeural" to "Neural: Nancy",
        "en-GB-SoniaNeural" to "Neural: Sonia (UK)",
        "en-GB-RyanNeural" to "Neural: Ryan (UK)",
        "en-GB-LibbyNeural" to "Neural: Libby (UK)",
        "en-AU-NatashaNeural" to "Neural: Natasha (AU)",
        "en-AU-WilliamNeural" to "Neural: William (AU)",
        "en-IE-EmilyNeural" to "Neural: Emily (IE)",
        "en-IN-NeerjaNeural" to "Neural: Neerja (IN)"
    )

    class Word(val startMs: Long, val durMs: Long, val charStart: Int, val charEnd: Int)

    class Result(val mp3: ByteArray, val words: List<Word>)

    class SynthException(message: String, cause: Throwable? = null) : Exception(message, cause)

    fun synthesize(text: String, voice: String, timeoutMs: Long = 90_000L): Result {
        var last: SynthException? = null
        for (attempt in 1..2) {
            try {
                return synthesizeOnce(text, voice, timeoutMs)
            } catch (e: SynthException) {
                last = e
            }
        }
        throw last ?: SynthException("Voice service failed")
    }

    private fun synthesizeOnce(text: String, voice: String, timeoutMs: Long): Result {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val gec = Drm.secMsGecV2()
        val connectionId = UUID.randomUUID().toString().replace("-", "")
        val url = "$WSS_URL?TrustedClientToken=${Drm.TRUSTED_CLIENT_TOKEN}" +
            "&Sec-MS-GEC=$gec&Sec-MS-GEC-Version=$VERSION&ConnectionId=$connectionId"
        val request = Request.Builder().url(url)
            .header("Origin", ORIGIN)
            .header("User-Agent", UA)
            .build()

        val audio = ByteArrayOutputStream()
        val rawWords = ArrayList<Triple<Long, Long, String>>()
        val done = CountDownLatch(1)
        val lock = Object()
        var failed: Throwable? = null
        var endSeen = false

        val ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val ts = timestamp()
                val cfg = JSONObject()
                    .put("context", JSONObject().put("synthesis", JSONObject().put("audio",
                        JSONObject()
                            .put("metadataoptions", JSONObject()
                                .put("sentenceBoundaryEnabled", false)
                                .put("wordBoundaryEnabled", true))
                            .put("outputFormat", "audio-24khz-48kbitrate-mono-mp3"))))
                webSocket.send("X-Timestamp:$ts\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n$cfg")
                val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
                    "<voice name='$voice'><prosody pitch='+0Hz' rate='+0%' volume='+0%'>${escape(text)}</prosody></voice></speak>"
                webSocket.send("X-Timestamp:$ts\r\nContent-Type:application/ssml+xml\r\nX-RequestId:${connectionId}\r\nPath:ssml\r\n\r\n$ssml")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    when {
                        text.contains("Path:turn.end") -> {
                            synchronized(lock) { endSeen = true }
                            done.countDown()
                        }
                        text.contains("Path:audio.metadata") -> {
                            val body = text.substringAfter("\r\n\r\n", "")
                            if (body.isNotEmpty()) {
                                val obj = JSONObject(body)
                                val arr = obj.optJSONArray("Metadata") ?: return
                                for (i in 0 until arr.length()) {
                                    val e = arr.optJSONObject(i) ?: continue
                                    if (e.optString("Type") != "WordBoundary") continue
                                    val d = e.optJSONObject("Data") ?: continue
                                    val tw = d.optJSONObject("text") ?: continue
                                    val w = tw.optString("Text", "")
                                    if (w.isEmpty()) continue
                                    synchronized(lock) {
                                        rawWords.add(Triple(d.optLong("Offset") / 10000L, d.optLong("Duration") / 10000L, w))
                                    }
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "message parse", t)
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                try {
                    if (bytes.size < 2) return
                    val headerLen = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                    if (bytes.size <= 2 + headerLen) return
                    synchronized(lock) { audio.write(bytes.toByteArray(), 2 + headerLen, bytes.size - 2 - headerLen) }
                } catch (t: Throwable) {
                    Log.w(TAG, "audio parse", t)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                synchronized(lock) { if (failed == null) failed = t }
                done.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                synchronized(lock) { endSeen = true }
                done.countDown()
            }
        })

        try {
            if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                throw SynthException("Voice service timed out")
            }
        } finally {
            ws.cancel()
            client.dispatcher.executorService.shutdown()
        }

        val failedLocal: Throwable?
        val end: Boolean
        synchronized(lock) { failedLocal = failed; end = endSeen }
        if (!end && failedLocal != null) {
            throw SynthException("Voice service unreachable", failedLocal)
        }
        val bytes = synchronized(lock) { audio.toByteArray() }
        if (bytes.isEmpty()) throw SynthException("Voice service returned no audio")
        return Result(bytes, mapWords(text, rawWords))
    }

    // Map ms word timings onto character offsets in the chunk text.
    fun mapWords(text: String, raw: List<Triple<Long, Long, String>>): List<Word> {
        val out = ArrayList<Word>(raw.size)
        var from = 0
        for ((startMs, durMs, w) in raw) {
            if (w.isBlank()) continue
            val i = text.indexOf(w, from, ignoreCase = true)
            if (i < 0) continue
            out.add(Word(startMs, durMs, i, i + w.length))
            from = i + w.length
        }
        return out
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&apos;")

    private fun timestamp(): String =
        java.text.SimpleDateFormat("EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
}
