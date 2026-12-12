package com.govorun.echo.record

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.govorun.echo.Journal
import com.govorun.echo.R
import com.govorun.echo.notes.NoteStore
import com.govorun.echo.recognition.LiveSession
import com.govorun.echo.recognition.NotebookLiveSpeech
import com.govorun.echo.recognition.NotebookLocalSpeech
import com.govorun.echo.recognition.NotebookVad
import com.govorun.echo.recognition.RecordingSpeechSession
import com.govorun.echo.recognition.ShadowRecognitionProvider
import java.io.File

/** Owns the live preview for one recording. The PCM file remains the source for an interrupted stream. */
internal class CaptureRecognition(
    private val context: Context,
    private val dir: File,
    private val showLocalText: Boolean,
) {
    val speech = CaptureSpeech().also { it.reset() }

    @Volatile var session: RecordingSpeechSession? = null
        private set
    @Volatile var dictating = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var routeResolved = false
    private var localPreferred = false
    private var useLocal = false
    private var generation = 0
    private var carry = ""
    private var micSilenced = false
    private var closed = false
    private var retryDelay = FIRST_RETRY_MS
    private val retry = Runnable { retryStream() }

    @Synchronized
    fun start() {
        if (closed || routeResolved || session != null) return
        // RecordingService calls start on its capture worker before it consumes microphone frames.
        localPreferred = NotebookVad.available(context) && NotebookLocalSpeech.hasPreferred(context)
        useLocal = localPreferred
        routeResolved = true
        if (!micSilenced) connect(interim = false)
    }

    @Synchronized
    fun microphoneSilenced(silenced: Boolean) {
        if (closed || micSilenced == silenced) return
        micSilenced = silenced
        handler.removeCallbacks(retry)
        if (silenced) {
            val old = retireStream()
            old?.cancel()
            Journal.add(context, Journal.RECOGNITION, context.getString(R.string.journal_live_yielded))
        } else {
            useLocal = localPreferred
            connect(interim = true)
        }
    }

    /** Detach before saving so a pending retry or a late callback cannot touch the note. */
    @Synchronized
    fun detach(): RecordingSpeechSession? {
        closed = true
        handler.removeCallbacks(retry)
        generation++
        return session.also { session = null }
    }

    @Synchronized
    private fun retryStream() {
        if (closed || micSilenced || session?.failed != true) return
        retireStream()
        connect(interim = true)
    }

    private fun retireStream(): RecordingSpeechSession? {
        generation++
        val old = session
        carry = joined(old?.textSoFar().orEmpty())
        session = null
        dictating = false
        speech.interrupted()
        return old
    }

    private fun connect(interim: Boolean) {
        if (!routeResolved) return
        val current = ++generation
        val updateText: (String) -> Unit = { text ->
            forStream(current) {
                NoteStore.writeLiveText(dir, joined(text))
                RecordingBus.liveTextArrived()
            }
        }
        val updateSpeech: (Boolean) -> Unit = { active -> forStream(current) { speech.changed(active) } }
        val ready: () -> Unit = {
            forStream(current) {
                speech.ready()
                if (interim) Journal.add(context, Journal.RECOGNITION, context.getString(R.string.journal_live_back))
                RecordingBus.liveProblem.value = null
            }
        }
        val failedCallback: (String) -> Unit = { reason -> handler.post { forStream(current) { failed(reason) } } }
        val stream = if (useLocal) NotebookLiveSpeech(context, updateText, updateSpeech, ready, failedCallback, showLocalText)
        else LiveSession(context, onText = updateText, onSpeech = updateSpeech, onReady = ready,
            onFailed = failedCallback, interimOnly = interim,
            onDictation = { active -> forStream(current) { dictating = active } })
        session = stream
        stream.start()
    }

    @Synchronized
    private fun forStream(current: Int, action: () -> Unit) {
        if (!closed && current == generation) action()
    }

    private fun failed(reason: String) {
        dictating = false
        speech.interrupted()
        RecordingBus.liveProblem.value = reason
        if (micSilenced) return
        if (useLocal && reason.startsWith("local_")) {
            if (ShadowRecognitionProvider.resolve(context) != null) {
                retireStream()
                useLocal = false
                connect(interim = true)
                return
            }
            return
        }
        if (reason in PERMANENT_FAILURES) return
        handler.postDelayed(retry, retryDelay)
        retryDelay = (retryDelay * 2).coerceAtMost(MAX_RETRY_MS)
    }

    private fun joined(text: String): String = listOf(carry, text).filter { it.isNotBlank() }.joinToString(" ")

    private companion object {
        const val FIRST_RETRY_MS = 1_000L
        const val MAX_RETRY_MS = 8_000L
        val PERMANENT_FAILURES = setOf(
            "cancelled", "not_installed", "unauthorized", "protocol", "no_continuous",
            "govorun_1", "govorun_3", "govorun_4", "govorun_6", "govorun_8",
        )
    }
}
