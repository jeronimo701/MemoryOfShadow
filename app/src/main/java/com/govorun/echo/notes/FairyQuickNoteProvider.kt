package com.govorun.echo.notes

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.ParcelFileDescriptor
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.govorun.echo.BuildConfig
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Local, write-only handoff from the paired Fairy. No activity launch or clipboard. */
class FairyQuickNoteProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = requireNotNull(context)
        val recording = method == "save_lapki_recording_v1"
        val source = if (recording) "ru.nanospora.fairykeyboard"
            else if (BuildConfig.DEBUG) "ru.nanospora.evashadow2.qa" else "ru.nanospora.evashadow2"
        val uid = Binder.getCallingUid()
        ctx.enforceCallingPermission(ctx.packageName + ".permission.QUICK_NOTE", "Local Fairy import only")
        if (callingPackage != source || ctx.packageManager.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("Local Fairy import only")
        }
        val body = extras?.getString("text")?.trim().orEmpty()
        if (arg == null || !ID.matches(arg) || body.length > 4000) return Bundle.EMPTY
        val id = if (recording) {
            @Suppress("DEPRECATION") val fd = extras?.getParcelable<ParcelFileDescriptor>("pcm") ?: return Bundle.EMPTY
            val count = extras.getInt("bytes", -1)
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                if (count !in 3200..1920000 || count % 2 != 0 || fd.statSize != count.toLong()) return Bundle.EMPTY
                publishRecording(NoteStore.root(ctx), arg, body, count, input)
            }
        } else {
            if (method != "save_text_v1" || body.isBlank()) return Bundle.EMPTY
            publish(NoteStore.root(ctx), arg, body)
        } ?: return Bundle.EMPTY
        return Bundle().apply { putString("note_id", id) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private val ID = Regex("[0-9]{13}-[a-f0-9]{32}")
        @Synchronized private fun publishRecording(
            root: File, id: String, text: String, count: Int, input: ParcelFileDescriptor.AutoCloseInputStream,
        ): String? = runCatching {
            val target = File(root, id)
            val origin = "lapki_recording"
            if (target.isDirectory) {
                val meta = JSONObject(File(target, "meta.json").readText())
                return@runCatching if (meta.optString("origin") == origin) id else null
            }
            val stagingRoot = File(root.parentFile, ".fairy-quick-stage")
            check(stagingRoot.isDirectory || stagingRoot.mkdirs())
            val staged = Files.createTempDirectory(stagingRoot.toPath(), "lapki-").toFile()
            val chunks = File(staged, "chunks")
            val clip = "000.wav"
            val file = File(chunks, clip)
            try {
                check(chunks.mkdir())
                val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                header.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt(count + 36)
                    .put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16)
                    .putShort(1.toShort()).putShort(1.toShort()).putInt(16000).putInt(32000)
                    .putShort(2.toShort()).putShort(16.toShort())
                    .put("data".toByteArray(Charsets.US_ASCII)).putInt(count)
                FileOutputStream(file).use { out ->
                    out.write(header.array())
                    val buffer = ByteArray(8192)
                    var remaining = count
                    while (remaining > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                        check(read > 0)
                        out.write(buffer, 0, read)
                        remaining -= read
                    }
                    check(input.read() == -1)
                    out.fd.sync()
                }
                if (text.isNotEmpty()) {
                    FileOutputStream(File(staged, "text.txt")).use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                        it.fd.sync()
                    }
                }
                val now = System.currentTimeMillis()
                val duration = NoteStore.durationMs(count.toLong())
                NoteStore.writeMeta(staged, JSONObject().put("mode", NoteImport.MODE)
                    .put("origin", origin).put("state", NoteStore.STATE_DONE).put("unseen", true)
                    .put("startedAtMs", now).put("modifiedAtMs", now).put("changedAtMs", now)
                    .put("durationMs", duration).put("totalMs", duration)
                    .put("bytes", count).put("archivedBytes", count)
                    .put("audio", JSONObject().put(clip, duration)), touched = false, durable = true)
                check(File(staged, "meta.json").isFile)
                Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                NoteChanges.signal()
                id
            } finally {
                file.delete()
                chunks.delete()
                File(staged, "text.txt").delete()
                File(staged, "meta.json").delete()
                staged.delete()
            }
        }.getOrNull()

        @Synchronized private fun publish(root: File, request: String, text: String): String? {
            val id = request
            val target = File(root, id)
            val stagingRoot = File(root.parentFile, ".fairy-quick-stage")
            return runCatching {
                if (target.isDirectory) {
                    val meta = JSONObject(File(target, "meta.json").readText())
                    // A retry must not resurrect or overwrite an edited note.
                    return@runCatching if (meta.optString("origin") == "fairy_quick") id else null
                }
                check(stagingRoot.isDirectory || stagingRoot.mkdirs())
                val staged = Files.createTempDirectory(stagingRoot.toPath(), "note-").toFile()
                try {
                    File(staged, "text.txt").writeText(text)
                    val now = System.currentTimeMillis()
                    NoteStore.writeMeta(staged, JSONObject().put("mode", NoteText.MODE).put("origin", "fairy_quick")
                        .put("state", NoteStore.STATE_DONE).put("unseen", true)
                        .put("startedAtMs", now).put("modifiedAtMs", now).put("changedAtMs", now),
                        touched = false, durable = true)
                    check(File(staged, "meta.json").isFile)
                    Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    NoteChanges.signal()
                    id
                } finally {
                    File(staged,"text.txt").delete()
                    File(staged,"meta.json").delete()
                    staged.delete()
                }
            }.getOrNull()
        }
    }
}
