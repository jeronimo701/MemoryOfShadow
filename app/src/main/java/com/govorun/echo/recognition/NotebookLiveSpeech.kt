package com.govorun.echo.recognition

import android.content.Context
import com.govorun.echo.notes.NoteStore
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

internal interface RecordingSpeechSession {
    val failed: Boolean
    val isInterim: Boolean
    fun start()
    fun feed(buffer: ByteArray, length: Int)
    fun finish()
    fun awaitText(timeoutMs: Long): String?
    fun textSoFar(): String
    fun phrases(): List<NoteStore.Phrase>
    fun cancel()
}

/** Best-effort preview and speech/end-of-command signal. Recording owns and writes the full PCM. */
internal class NotebookLiveSpeech(
    context: Context,
    private val onText: (String) -> Unit,
    private val onSpeech: (Boolean) -> Unit,
    private val onReady: () -> Unit,
    private val onFailed: (String) -> Unit,
    private val transcribePreview: Boolean,
) : RecordingSpeechSession {
    private val appContext = context.applicationContext
    private val ended = AtomicBoolean(false)
    private val queue = LinkedBlockingQueue<ByteArray>(MAX_BUFFERS)
    private val transcript = LiveTranscript()
    override val failed: Boolean get() = ended.get()
    // Preview may skip/suspend frames; final conversion always uses the preserved file and its checkpoints.
    override val isInterim = true
    @Volatile private var worker: Thread? = null

    override fun start() {
        check(worker == null)
        worker = Thread(::consume, "notebook-live-local").also { it.start() }
    }

    override fun feed(buffer: ByteArray, length: Int) {
        if (failed || length <= 0) return
        if (!queue.offer(buffer.copyOf(length and -2))) fail("local_overflow")
    }

    override fun cancel() {
        ended.set(true)
        queue.clear()
        worker?.interrupt()
    }

    override fun finish() = cancel()
    override fun awaitText(timeoutMs: Long): String? = null
    override fun textSoFar(): String = transcript.text()
    override fun phrases(): List<NoteStore.Phrase> = emptyList()

    private fun consume() {
        var ownedEngine = false
        var disabledPreview = !transcribePreview
        var engine: OfflineRecognizer? = null
        try {
            val vad = NotebookVad.open(appContext)
            try {
                checkActive()
                onReady()
                var speaking = false
                var sequence = 0L
                while (!failed) {
                    val bytes = queue.take()
                    vad.acceptWaveform(NotebookVad.floats(bytes, bytes.size / 2))
                    val activeNow = vad.isSpeechDetected()
                    if (activeNow != speaking) {
                        speaking = activeNow
                        onSpeech(activeNow)
                    }
                    while (!vad.empty() && !failed) {
                        val segment = vad.front()
                        vad.pop()
                        // VAD must not wait on a paused background transcription. It can still stop
                        // a command or notice silence when the heavy recognizer isn't available.
                        if (engine == null && !disabledPreview && NotebookLocalSpeech.tryPreview(this)) {
                            ownedEngine = true
                            engine = openEngine()
                            if (engine == null) {
                                NotebookLocalSpeech.releasePreview(this)
                                ownedEngine = false
                                disabledPreview = true
                            }
                        }
                        val activeEngine = engine ?: continue
                        val text = NotebookVad.decode(activeEngine, segment.samples)
                        if (text.isNotBlank() && !failed) {
                            transcript.add(sequence++, text)
                            onText(transcript.text())
                        }
                    }
                }
            } finally { vad.release() }
        } catch (_: InterruptedException) {
            // Expected on save, cancel, or microphone handover.
        } catch (_: RuntimeException) {
            fail("local_vad_error")
        } catch (_: LinkageError) {
            fail("local_native_error")
        } finally {
            try { engine?.release() } finally {
                if (ownedEngine) NotebookLocalSpeech.releasePreview(this)
            }
        }
    }

    private fun openEngine(): OfflineRecognizer? =
        BagSpeech.choices(appContext).firstNotNullOfOrNull { choice ->
            checkActive()
            try { BagSpeech.open(appContext, choice, ::checkActive) }
            catch (_: IOException) { null }
            catch (_: RuntimeException) { null }
            catch (_: LinkageError) { null }
        }

    private fun checkActive() {
        if (failed || Thread.currentThread().isInterrupted) throw InterruptedException()
    }

    private fun fail(reason: String) {
        if (!ended.compareAndSet(false, true)) return
        queue.clear()
        worker?.interrupt()
        onFailed(reason)
    }

    private companion object { const val MAX_BUFFERS = 400 }
}
