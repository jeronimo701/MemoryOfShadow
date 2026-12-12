package com.govorun.echo.recognition

import android.content.Context
import com.govorun.echo.notes.NoteStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Local file recognition bounds memory and keeps the original audio and imported notes untouched. */
internal object NotebookLocalSpeech {
    private val gate = Mutex()

    // At most one heavy local recognizer in this process; preview never waits and never blocks the microphone.
    fun tryPreview(owner: Any): Boolean = gate.tryLock(owner)
    fun releasePreview(owner: Any) = gate.unlock(owner)
    private const val RATE = 16000
    private const val BYTES_PER_MS = 32L
    private const val LIMIT = 24 * RATE
    private const val LOOKBACK = 2 * RATE

    private fun automatic(context: Context): Boolean =
        ShadowRecognitionProvider.selection(context) == ShadowRecognitionProvider.Engine.AUTO

    fun preferredVersion(context: Context): String? =
        if (automatic(context)) BagSpeech.localVersion(context) else null

    fun hasPreferred(context: Context): Boolean = preferredVersion(context) != null

    /** null = not available (caller can try Fairy); blank text = valid silence, not fallback. */
    suspend fun recognize(context: Context, file: File, feed: RecognitionFeed?): Outcome? {
        if (feed?.fileSpeechFilter == true && !NotebookVad.available(context)) return null
        return withContext(Dispatchers.IO) {
            gate.withLock {
                if (!automatic(context)) return@withLock null
                val alternatives = BagSpeech.choices(context)
                for (choice in alternatives) {
                    if (feed != null && !feed.beforeChunk()) return@withLock Outcome.Failed(FAILED_STOPPED)
                    try {
                        return@withLock if (feed?.fileSpeechFilter == true) transcribeSpeechOnly(context, choice, file, feed)
                            else transcribe(context, choice, file, feed)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: IOException) {
                        // Model missing, insufficient scratch space or file changed: use existing local fallback.
                    } catch (_: RuntimeException) {
                        // The existing fallback does not reuse partial output.
                    } catch (_: LinkageError) {
                        // Old/unsupported ABI: keep using the existing recognition companion.
                    }
                }
                null
            }
        }
    }

    /** Decode only real VAD segments but retain their offsets and the original PCM in the note. */
    private suspend fun transcribeSpeechOnly(context: Context, choice: BagSpeech.Choice, file: File, feed: RecognitionFeed): Outcome {
        val phrases = ArrayList<NoteStore.Phrase>()
        val coroutine = currentCoroutineContext()
        val vad = NotebookVad.open(context)
        try {
            val engine = BagSpeech.open(context, choice) { coroutine.ensureActive() }
            try {
                RandomAccessFile(file, "r").use { input ->
                    val total = input.length() and -2L
                    var cursor = feed.fromMs.coerceIn(0L, total / BYTES_PER_MS) * BYTES_PER_MS
                    val origin = cursor
                    val remainingSamples = (total - origin) / 2
                    var decodedUntil = 0L
                    suspend fun drain(): Boolean {
                        while (!vad.empty()) {
                            coroutine.ensureActive()
                            if (!feed.beforeChunk()) return false
                            val segment = vad.front()
                            vad.pop()
                            val detectedStart = segment.start.coerceAtLeast(0L)
                            val detectedEnd = minOf(detectedStart + segment.samples.size, remainingSamples)
                            if (detectedEnd <= detectedStart || detectedEnd <= decodedUntil) continue
                            // The VAD can latch after quiet initial syllables. Decode bounded
                            // context from original PCM, rather than clipping at its threshold.
                            val start = (detectedStart - 2L * RATE).coerceAtLeast(decodedUntil)
                            val end = (detectedEnd + RATE / 3).coerceAtMost(remainingSamples)
                            val pcm = ByteArray(((end - start) * 2).toInt())
                            val scanPointer = input.filePointer
                            try {
                                input.seek(origin + start * 2L)
                                input.readFully(pcm)
                            } finally {
                                input.seek(scanPointer)
                            }
                            val text = NotebookVad.decode(engine, NotebookVad.floats(pcm, pcm.size / 2))
                            coroutine.ensureActive()
                            decodedUntil = if (text.isBlank()) detectedEnd else end
                            if (text.isNotBlank()) phrases += NoteStore.Phrase(
                                start * 1000L / RATE, end * 1000L / RATE, text)
                        }
                        return true
                    }

                    input.seek(cursor)
                    val bytes = ByteArray(16_384)
                    while (cursor < total) {
                        coroutine.ensureActive()
                        if (!feed.beforeChunk()) return Outcome.Failed(FAILED_STOPPED)
                        val length = minOf(bytes.size.toLong(), total-cursor).toInt()
                        input.readFully(bytes, 0, length)
                        vad.acceptWaveform(NotebookVad.floats(bytes, length/2))
                        if (!drain()) return Outcome.Failed(FAILED_STOPPED)
                        cursor += length
                        feed.fed(cursor / BYTES_PER_MS, total / BYTES_PER_MS)
                    }
                    // VAD consumes fixed windows. Pad its final internal window only, not the note.
                    vad.acceptWaveform(FloatArray(NotebookVad.WINDOW))
                    vad.flush()
                    if (!drain() || !feed.beforeChunk()) return Outcome.Failed(FAILED_STOPPED)
                }
            } finally { engine.release() }
        } finally { vad.release() }
        coroutine.ensureActive()
        return Outcome.Text(phrases.joinToString(" ") { it.text }, phrases)
    }

    private suspend fun transcribe(context: Context, choice: BagSpeech.Choice, file: File, feed: RecognitionFeed?): Outcome {
        val phrases = ArrayList<NoteStore.Phrase>()
        val recognitionContext = currentCoroutineContext()
        val recognizer = BagSpeech.open(context, choice) { recognitionContext.ensureActive() }
        try {
            RandomAccessFile(file, "r").use { input ->
                val total = input.length() and -2L
                var cursor = (feed?.fromMs ?: 0L).coerceIn(0L, total / BYTES_PER_MS) * BYTES_PER_MS
                val start = cursor
                val bytes = ByteArray(LIMIT * 2)
                while (cursor < total) {
                    currentCoroutineContext().ensureActive()
                    if (feed != null && !feed.beforeChunk()) return Outcome.Failed(FAILED_STOPPED)
                    input.seek(cursor)
                    val window = minOf(LIMIT.toLong(), (total - cursor) / 2).toInt()
                    input.readFully(bytes, 0, window * 2)
                    val count = if (cursor + window * 2L < total) SpeechWindows.cut(bytes, window, LOOKBACK) else window
                    val floats = FloatArray(count) { SpeechWindows.sample(bytes, it) / 32768f }
                    val stream = recognizer.createStream()
                    val text = try {
                        stream.acceptWaveform(floats, RATE)
                        recognizer.decode(stream)
                        recognizer.getResult(stream).text.trim()
                    } finally { stream.release() }
                    recognitionContext.ensureActive()
                    if (feed != null && !feed.beforeChunk()) return Outcome.Failed(FAILED_STOPPED)
                    val end = cursor + count * 2L
                    if (text.isNotBlank()) phrases += NoteStore.Phrase((cursor-start)/BYTES_PER_MS, (end-start)/BYTES_PER_MS, text)
                    cursor = end
                    feed?.fed(cursor / BYTES_PER_MS, total / BYTES_PER_MS)
                }
            }
        } finally { recognizer.release() }
        recognitionContext.ensureActive()
        // Publish only a complete pass, so a failed native model cannot overwrite Fairy checkpoints.
        return Outcome.Text(phrases.joinToString(" ") { it.text }, phrases)
    }
}
