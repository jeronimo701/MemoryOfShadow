package com.govorun.echo.recognition

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import kotlinx.coroutines.runBlocking
import java.io.File

/** End-to-end connection from the debug notebook UID into a separately installed Shadow APK. */
class NoteBridgeChecks : Instrumentation() {
    private var playbackOnly = false
    private var notebookNext = false

    override fun onCreate(arguments: Bundle?) {
        notebookNext = arguments?.getString("check") == "notebook-next"
        playbackOnly = arguments?.getString("check") == "audio-pauses"
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            val context = targetContext
            if (notebookNext) {
                result.putString("result", NotebookNextChecks.run(context))
                finish(Activity.RESULT_OK, result)
                return
            }
            if (playbackOnly) {
                result.putString("result", AudioPauseChecks(this).run())
                finish(Activity.RESULT_OK, result)
                return
            }
            check(ShadowRecognitionProvider.resolve(context) != null) { "Pinned companion component unavailable" }
            val client = RecognitionClient(context)
            val file = File.createTempFile("shadow-binder-check", ".pcm", context.cacheDir)
            try {
                file.writeBytes(ByteArray(32_000)) // Synthetic one-second silence, not user data.
                runBlocking {
                    val state = client.status()
                    check(state is Outcome.Text || state == Outcome.ModelUnavailable) { "Binder status rejected: ${state::class.simpleName}" }
                    val pcm = client.recognize(file)
                    check(pcm == Outcome.ModelUnavailable || (pcm is Outcome.Text && pcm.text.isEmpty())) {
                        "Silent fixture not handled correctly: ${pcm::class.simpleName}"
                    }
                    val (id,dir)=com.govorun.echo.notes.NoteStore.newNote(context)
                    val raw=com.govorun.echo.notes.NoteStore.pcmFile(dir)
                    context.assets.open("selftest.pcm").use { source -> raw.outputStream().use { source.copyTo(it) } }
                    val heard=client.recognize(raw)
                    check(heard is Outcome.Text && heard.text.count { it.isLetter() }>=5) { "Speech fixture not decoded: ${heard::class.simpleName}" }
                    com.govorun.echo.UserFiles.replaceText(File(dir,"text.txt"),heard.text,true)
                    com.govorun.echo.notes.NoteStore.writePhrases(dir,heard.phrases)
                    com.govorun.echo.notes.NoteStore.writeMeta(dir,org.json.JSONObject().put("state","done")
                        .put("startedAtMs",System.currentTimeMillis()).put("durationMs",com.govorun.echo.notes.NoteStore.durationMs(raw.length())),durable=true)
                    val reopened=com.govorun.echo.notes.NoteStore.list(context).firstOrNull { it.id==id }
                    check(reopened?.text==heard.text && raw.length()>32_000) { "Saved note or audio missing after reopen" }
                    val longer=File.createTempFile("shadow-stream-fixture", ".pcm", context.cacheDir)
                    try {
                        longer.outputStream().use { stream ->
                            repeat(4) { context.assets.open("selftest.pcm").use { source -> source.copyTo(stream) } }
                        }
                        val longResult=client.recognize(longer)
                        check(longResult is Outcome.Text && longResult.text.length>heard.text.length*2) {
                            "Long stream did not return its full transcript: ${longResult::class.simpleName}"
                        }
                        check(longResult.phrases.any { it.startMs>30_000L }) { "Long stream lost word timing after 30 seconds" }
                    } finally { longer.delete() }
                    result.putString("result", "PASS: authenticated Binder, actual offline speech, saved PCM and reopened transcript and >30s timed stream; timed=${heard.phrases.isNotEmpty()}")
                }
            } finally {
                file.delete()
            }
            finish(Activity.RESULT_OK, result)
        } catch (error: Throwable) {
            result.putString("result", "FAIL: ${error::class.simpleName}: ${error.message}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }
}
