package com.govorun.echo.playback

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener

/** Created only from a deliberate read action. No persistent audio or network-capable voice. */
internal class OfflineNoteVoice(private val context: Context, private val state: (Status) -> Unit) {
    enum class Status { IDLE, PREPARING, SPEAKING, UNAVAILABLE, FAILED }
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var generation = 0
    private var remaining = ArrayDeque<String>()
    private var request = 0
    private var currentUtterance: String? = null
    private var ready = false

    fun speak(text: String, offset: Int) {
        val blocks = SentenceSpeech.from(text, offset, minOf(1600, TextToSpeech.getMaxSpeechInputLength()))
        if (blocks.isEmpty()) return
        request++
        currentUtterance = null
        tts?.stop()
        remaining = ArrayDeque(blocks)
        if (ready) { speakNext(); return }
        val token = ++generation
        tts?.shutdown()
        tts = null
        val enginePackage = preferredSystemEngine() ?: run { unavailable(); return }
        state(Status.PREPARING)
        tts = runCatching {
            TextToSpeech(context.applicationContext, { result ->
                main.post { if (token == generation) initialized(result) }
            }, enginePackage)
        }.getOrElse { unavailable(); return }
    }

    @Suppress("DEPRECATION")
    private fun preferredSystemEngine(): String? {
        val pm = context.packageManager
        val default = android.provider.Settings.Secure.getString(context.contentResolver, "tts_default_synth")
        val system = pm.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            .map { it.serviceInfo }
            .filter { it.enabled && it.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 }
            .map { it.packageName }.distinct()
        // Android may fall back to its default engine if explicit binding fails.
        // Do not begin when that fallback points at an unverified third-party engine.
        if (default != null && default !in system) return null
        return default ?: system.sorted().firstOrNull()
    }

    private fun initialized(result: Int) {
        val engine = tts ?: return unavailable()
        if (result != TextToSpeech.SUCCESS) return unavailable()
        val localVoice = runCatching {
            engine.voices.orEmpty()
                .filter { it.locale.language == "ru" && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
                .sortedWith(compareByDescending<android.speech.tts.Voice> { it.quality }.thenBy { it.latency }).firstOrNull()
        }.getOrNull() ?: return unavailable()
        if (engine.setVoice(localVoice) != TextToSpeech.SUCCESS) return unavailable()
        val actualVoice = engine.voice ?: return unavailable()
        if (actualVoice.name != localVoice.name || actualVoice.isNetworkConnectionRequired) return unavailable()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { main.post { if (utteranceId == currentUtterance) speakNext() } }
            @Deprecated("Old Android callback")
            override fun onError(utteranceId: String?) { main.post { if (utteranceId == currentUtterance) failed() } }
        })
        ready = true
        speakNext()
    }

    private var sequence = 0
    private fun speakNext() {
        val next = remaining.removeFirstOrNull()
        if (next == null) { currentUtterance = null; state(Status.IDLE); return }
        val id = "text-note-" + request + "-" + ++sequence
        currentUtterance = id
        if (tts?.speak(next, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) failed()
        else state(Status.SPEAKING)
    }

    private fun failed() { stop(); state(Status.FAILED) }
    private fun unavailable() { close(); state(Status.UNAVAILABLE) }
    fun stop() { request++; currentUtterance = null; remaining.clear(); tts?.stop(); state(Status.IDLE) }
    fun close() { generation++; stop(); tts?.shutdown(); tts = null; ready = false }
}
