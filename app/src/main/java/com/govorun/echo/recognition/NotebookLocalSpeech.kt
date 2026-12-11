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
        // Speech-only filtering uses the existing Fairy VAD pipeline; do not silently ignore the option.
        if (feed?.fileSpeechFilter == true) return null
        return withContext(Dispatchers.IO) {
            gate.withLock {
                if (!automatic(context)) return@withLock null
                val alternatives = BagSpeech.choices(context)
                for (choice in alternatives) {
                    if (feed != null && !feed.beforeChunk()) return@withLock Outcome.Failed(FAILED_STOPPED)
                    try {
                        return@withLock transcribe(context, choice, file, feed)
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
