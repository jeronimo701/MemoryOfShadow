package com.govorun.echo.recognition

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import com.govorun.echo.audio.OpusFileEncoder
import com.govorun.echo.notes.NoteStore
import com.govorun.echo.playback.NotePlayer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Uses the same Ogg playback and player as a real saved note, but no mic, transcript, or user data. */
internal class AudioPauseChecks(private val instrumentation: Instrumentation) {
    fun run(): String {
        val context = instrumentation.targetContext
        val directory = File(context.cacheDir, "audio-pauses-fixture-" + SystemClock.uptimeMillis())
        val chunks = File(directory, "chunks").apply { check(mkdirs()) }
        val audio = File(chunks, "test-tone.ogg")
        val duration = 7_100L
        val parts = listOf(NoteStore.AudioPart(audio.name, duration))
        val id = "audio-pauses-fixture"
        // Android 15 requires the real app in the foreground before granting audio focus.
        val activity = instrumentation.startActivitySync(
            Intent(context, com.govorun.echo.ui.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val player = NotePlayer.get(context)
        val oldSpeed = player.speed.value
        val oldTrim = player.skipSilence.value
        val rate = 16_000
        val raw = ByteBuffer.allocate(rate * duration.toInt() * 2 / 1_000).order(ByteOrder.LITTLE_ENDIAN)
        repeat(raw.capacity() / 2) { sample ->
            val ms = sample * 1_000L / rate
            val loud = ms < 1_100L || ms in 1_400L until 2_500L || ms >= 6_000L
            raw.putShort(if (loud) (8_000 * sin(2 * PI * 480 * sample / rate)).toInt().toShort() else 0)
        }
        val encoder = OpusFileEncoder(audio, rate)
        try {
            encoder.write(raw.array(), raw.capacity())
        } finally {
            encoder.finish()
        }
        val before = hash(audio)
        fun play(enabled: Boolean, clipped: Boolean = false): Long {
            val start = SystemClock.elapsedRealtime()
            main {
                player.setSpeed(1f)
                player.setSkipSilence(enabled)
                if (clipped) {
                    player.playPieces(id, directory, parts, listOf(0L to duration), 0L, duration)
                } else {
                    player.playFrom(id, directory, parts, 0L)
                }
                check(player.state.value.playing)
            }
            var beganAt = 0L
            var furthest = 0L
            while (player.state.value.noteId != null && SystemClock.elapsedRealtime() - start < 19_000L) {
                val position = player.state.value.positionMs
                if (beganAt == 0L && position >= 40L) beganAt = SystemClock.elapsedRealtime()
                furthest = maxOf(furthest, position)
                SystemClock.sleep(35)
            }
            check(player.state.value.noteId == null && furthest > 6_550L && beganAt != 0L) {
                "Playback did not reach the final tone: mode=$enabled clip=$clipped originalPosition=$furthest"
            }
            val elapsed = SystemClock.elapsedRealtime() - beganAt
            // Wait for the prior foreground playback service to release its audio session.
            SystemClock.sleep(1_150)
            return elapsed
        }
        try {
            val withSkip = play(enabled = true)
            val unchanged = play(enabled = false)
            val clipped = play(enabled = true, clipped = true)
            check(withSkip in 3_200L..5_750L) { "Expected three audible bursts, short gap and trimmed long gap, got $withSkip ms" }
            check(unchanged in 6_400L..10_500L && unchanged - withSkip >= 1_800L) {
                "Toggle did not shorten the 3.5s gap: enabled=$withSkip disabled=$unchanged"
            }
            check(clipped in 6_400L..10_500L && clipped - withSkip >= 1_700L) {
                "Clipped preview changed the original timing: $clipped ms"
            }
            main {
                player.cue(id, directory, parts, 6_250)
                check(abs(player.state.value.positionMs - 6_250) <= 150L) { "Source-time cue drifted" }
            }
            check(before.contentEquals(hash(audio))) { "Source audio changed during playback" }
            return "PASS: Media3 playback without transcript; source=$duration ms, skip=$withSkip ms, original=$unchanged ms, preview=$clipped ms; exact cue and source bytes unchanged"
        } finally {
            main {
                player.stop()
                player.setSpeed(oldSpeed)
                player.setSkipSilence(oldTrim)
                activity.finish()
            }
            audio.delete()
            chunks.delete()
            directory.delete()
        }
    }

    private fun main(task: () -> Unit) {
        var outcome: Result<Unit>? = null
        instrumentation.runOnMainSync { outcome = runCatching(task) }
        checkNotNull(outcome).getOrThrow()
    }

    private fun hash(file: File): ByteArray = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
}
