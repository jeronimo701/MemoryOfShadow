
package com.govorun.echo.recognition

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.govorun.echo.AppSettings
import com.govorun.echo.UserFiles
import com.govorun.echo.notes.NoteBody
import com.govorun.echo.notes.NoteChecklist
import com.govorun.echo.notes.NoteStore
import com.govorun.echo.notes.shownTitle
import org.json.JSONObject
import java.io.File

internal object NotebookNextChecks {
    fun run(context: Context): String {
        check(NoteChecklist.items("первое хлеб второе молоко третье сыр") == listOf("хлеб", "молоко", "сыр"))
        check(NoteChecklist.items("1 хлеб 2 молоко 3 сыр") == listOf("хлеб", "молоко", "сыр"))
        check(NoteChecklist.items("Первое: хлеб. 2) молоко; третье — сыр.") == listOf("хлеб.", "молоко", "сыр."))
        check(NoteChecklist.items("Купить 2 яблока и 3 груши") == listOf("Купить 2 яблока и 3 груши"))
        check(NoteChecklist.items("не делить, если это обычная фраза") == listOf("не делить, если это обычная фраза"))
        check(NoteChecklist.items("пункт A\nпункт B") == listOf("пункт A", "пункт B"))
        check(NoteChecklist.items(" \n ").isEmpty())
        val (id, dir) = NoteStore.newNote(context)
        val seedFile = File.createTempFile("photo-fixture", ".png", context.cacheDir)
        try {
            val original = "Исходная расшифровка из 0.1.1"
            val raw = File(dir, "text.txt")
            UserFiles.replaceText(raw, original, durable = true)
            val phrases = listOf(NoteStore.Phrase(0L, 800L, original))
            NoteStore.writePhrases(dir, phrases)
            val segmentBytes = File(dir, "segments.json").readBytes()
            NoteStore.writeMeta(dir, JSONObject().put("mode","long").put("state",NoteStore.STATE_DONE)
                .put("startedAtMs",System.currentTimeMillis()).put("pinned",true)
                .put("tags",org.json.JSONArray(listOf("test-home", "test-film"))), durable = true)
            val before = NoteStore.list(context).first { it.id == id }
            check(before.body == null && before.text == original && before.pinned && before.tags.size == 2)
            check(NoteBody.copyIfAbsent(dir, original))
            check(!NoteBody.copyIfAbsent(dir, "Do not overwrite"))
            check(NoteStore.list(context).first { it.id == id }.body == original)
            check(NoteBody.save(dir, ""))
            check(!NoteBody.copyIfAbsent(dir, "Do not overwrite intentional empty note"))
            val bitmap = Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff8245fe.toInt())
            seedFile.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            val photo = NoteBody.addPhoto(context, dir, Uri.fromFile(seedFile))
            check(seedFile.delete())
            val stored = NoteBody.image(dir, photo) ?: error("No local photo")
            check(stored.exists() && stored.length() > 0 && NoteBody.image(dir, "../$photo") == null)
            val checklist = NoteChecklist.markdown(listOf("Хлеб", "Молоко"))
            val body = "# Мой список\n\n![Фото](photos/$photo)\n\n$checklist"
            check(NoteBody.save(dir, body))
            val marker = body.indexOf("[ ]") + 1
            val ticked = NoteChecklist.toggle(body, marker) ?: error("Cannot check item")
            check(NoteBody.save(dir, ticked))
            val restored = NoteStore.list(context).first { it.id == id }
            check(restored.body == ticked && restored.body?.contains("- [x] Хлеб") == true)
            check(restored.shownTitle() == "Мой список")
            NoteStore.setTitle(NoteStore.root(context),id,"Мои покупки")
            check(NoteStore.list(context).first { it.id == id }.shownTitle() == "Мои покупки")
            check(raw.readText() == original && File(dir,"segments.json").readBytes().contentEquals(segmentBytes))
            check(restored.pinned && restored.tags == before.tags)
            List(6) { "Repeat $it" }.forEach { label ->
                NoteStore.setTitle(NoteStore.root(context), id, label)
                check(NoteStore.list(context).first { it.id == id }.shownTitle() == label)
            }
            check(NoteStore.renameTag(NoteStore.root(context), listOf(id), "test-home", "test-office").let { NoteStore.list(context).first { it.id == id }.tags.contains("test-office") })
            check(AppSettings.renamedStyles(setOf("Дом=4,1,home","Скрипты=5,0,code"), "Дом", "Работа").contains("Работа=4,1,home"))
            check(AppSettings.renamedStyles(setOf("Старое=4,1"), "Старое", "Новое").any { it.startsWith("Новое=4,1") })
            return "PASS: legacy note read, title fallback, numbered lists, private JPEG persisted, checklist saved, original speech+times unchanged, favorite and multiple categories preserved"
        } finally {
            seedFile.delete()
            dir.deleteRecursively()
        }
    }
}

