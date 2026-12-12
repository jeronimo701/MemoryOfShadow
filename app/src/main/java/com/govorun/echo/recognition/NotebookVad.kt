package com.govorun.echo.recognition

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

/** A real Silero VAD runs in the same Sherpa package already used for speech-to-text. */
internal object NotebookVad {
    private const val ASSET = "offline-vad/silero_vad.onnx"
    const val SAMPLE_RATE = 16_000
    const val WINDOW = 512

    fun available(context: Context): Boolean =
        runCatching { context.assets.open(ASSET).use { it.read() != -1 } }.getOrDefault(false)

    fun open(context: Context): Vad =
        Vad(context.assets, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(
            model = ASSET, threshold = 0.5f, minSilenceDuration = 0.50f, minSpeechDuration = 0.20f,
            windowSize = WINDOW, maxSpeechDuration = 15f)))

    fun floats(bytes: ByteArray, count: Int): FloatArray =
        FloatArray(count) { SpeechWindows.sample(bytes, it) / 32768f }

    fun decode(engine: OfflineRecognizer, samples: FloatArray): String {
        val stream = engine.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            engine.decode(stream)
            engine.getResult(stream).text.trim()
        } finally { stream.release() }
    }
}
