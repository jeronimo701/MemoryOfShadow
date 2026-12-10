package com.govorun.echo.notes

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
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
        val source = if (BuildConfig.DEBUG) "ru.nanospora.evashadow2.qa" else "ru.nanospora.evashadow2"
        val uid = Binder.getCallingUid()
        ctx.enforceCallingPermission(ctx.packageName + ".permission.QUICK_NOTE", "Local Fairy import only")
        if (callingPackage != source || ctx.packageManager.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("Local Fairy import only")
        }
        val body = extras?.getString("text")?.trim().orEmpty()
        if (method != "save_text_v1" || arg == null || !ID.matches(arg) || body.isBlank() || body.length > 4000) return Bundle.EMPTY
        val id = publish(NoteStore.root(ctx), arg, body) ?: return Bundle.EMPTY
        return Bundle().apply { putString("note_id", id) }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private val ID = Regex("[0-9]{13}-[a-f0-9]{32}")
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
