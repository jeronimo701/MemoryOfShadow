
package com.govorun.echo.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.UUID


/** Personal Markdown is separate from ASR text and timestamps. Local images never retain external URI or EXIF. */
internal object NoteBody {
    const val FIELD = "markdownBody"
    const val MAX_LENGTH = 240_000
    private const val MAX_PHOTOS = 30
    private const val MAX_IMAGE_EDGE = 1920
    private const val MAX_INPUT_BYTES = 32L * 1024 * 1024
    private val filename = Regex("[0-9a-f]{32}\\.jpg")
    val photo = Regex("!\\[([^\\]\\r\\n]*)\\]\\(photos/([0-9a-f]{32}\\.jpg)\\)")
    private val prefix = Regex("^\\s{0,3}(?:#{1,6}\\s+|[-*+]\\s+(?:\\[[xX ]\\]\\s+)?|\\d{1,2}[.)]\\s+|>\\s+)")

    fun firstLine(body: String): String = body.lineSequence().map { displayLine(it) }.firstOrNull { it.isNotBlank() }.orEmpty()
    fun displayLine(line: String): String = line.replace(photo, "").replace(prefix, "").replace("**", "").replace("__", "").trim()

    fun save(dir: File, value: String): Boolean {
        if (value.length > MAX_LENGTH || !File(dir, "meta.json").isFile) return false
        return runCatching {
            NoteStore.updateMeta(dir, durable = true) {
                put(FIELD, value)
                if (optString("mode") == NoteText.MODE && value.isNotBlank()) remove("draft")
            }
        }.isSuccess
    }

    /** On explicit conversion only. Do not replace even an intentionally empty authored body. */
    fun copyIfAbsent(dir: File, source: String): Boolean {
        if (source.isBlank() || source.length > MAX_LENGTH || !File(dir, "meta.json").isFile) return false
        return runCatching {
            var copied = false
            NoteStore.updateMeta(dir, durable = true) {
                if (!has(FIELD)) { put(FIELD, source); copied = true }
            }
            copied
        }.getOrDefault(false)
    }

    /** IDs in Markdown are not arbitrary file paths, and images are only loaded from this note. */
    fun image(dir: File, id: String): File? {
        if (!filename.matches(id)) return null
        val folder = File(dir, "photos")
        if (!Files.isDirectory(folder.toPath(), NOFOLLOW_LINKS)) return null
        return File(folder, id).takeIf { Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }
    }

    fun addPhoto(context: Context, dir: File, uri: Uri): String {
        check(File(dir, "meta.json").isFile) { "Note missing" }
        val destination = File(dir, "photos")
        check(destination.mkdir() || Files.isDirectory(destination.toPath(), NOFOLLOW_LINKS)) { "Photo folder unavailable" }
        check((destination.listFiles()?.count { filename.matches(it.name) } ?: 0) < MAX_PHOTOS) { "Photo limit" }
        check(destination.usableSpace > NoteStore.MIN_FREE_BYTES) { "Disk full" }
        val name = UUID.randomUUID().toString().replace("-", "") + ".jpg"
        val temporary = File.createTempFile("photo-import-", ".image", context.cacheDir)
        val output = File(destination, "$name.part")
        try {
            val stream = context.contentResolver.openInputStream(uri) ?: error("No image input")
            stream.use { src ->
                temporary.outputStream().use { out ->
                    val bytes = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val count = src.read(bytes)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_INPUT_BYTES) { "Photo too large" }
                        out.write(bytes, 0, count)
                    }
                }
            }
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(temporary)) { decoder, info, _ ->
                require(info.size.width > 0 && info.size.height > 0)
                val scale = minOf(1.0, MAX_IMAGE_EDGE.toDouble() / maxOf(info.size.width, info.size.height))
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            try {
                FileOutputStream(output).use {
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it))
                    it.fd.sync()
                }
            } finally { bitmap.recycle() }
            check(File(dir, "meta.json").isFile && output.renameTo(File(destination, name))) { "Cannot save photo" }
            return name
        } finally {
            temporary.delete()
            output.delete()
        }
    }

    fun textForPreview(body: String): String = body.lineSequence().map(::displayLine).filter { it.isNotBlank() }.joinToString("\n").take(400)
}

/** Conservative ordinal conversion: numbered runs have to be consecutive and start at one. Bare digits are
 * considered only within such a run; a quantity usually lacks that surrounding structure. Confirm every result. */
internal object NoteChecklist {
    private val ordinals = listOf("перв", "втор", "трет", "четв[её]рт", "пят", "шест", "седьм", "восьм", "девят", "десят")
    private val endings = "(?:ое|ый|ая|ий|ее|ье|ья|ой)"
    private val alternatives = ordinals.joinToString("|") { "$it$endings" }
    private val marker = Regex("(?<![\\p{L}\\p{N}.,:/-])($alternatives|[1-9][0-9]?)(?:(?:[.)](?=\\s+|$)|[,:;—–](?=\\s+|$))?)(?=\\s+|$)", RegexOption.IGNORE_CASE)
    private val listPrefix = Regex("^\\s*(?:[-*+]\\s+(?:\\[[xX ]\\]\\s+)?|\\d{1,2}[.)]\\s+)")
    private val noise = Regex("^(?:список(?:\\s+дел)?|план|задачи|чек[- ]?лист)\\s*[:—–]?$", RegexOption.IGNORE_CASE)
    private val task = Regex("^(\\s*[-*+]\\s+\\[)([ xX])(\\][ \\t]+)(.+)$")
    fun items(selected: String): List<String> {
        val raw = selected.trim()
        if (raw.isEmpty() || NoteBody.photo.containsMatchIn(raw)) return emptyList()
        val seen = marker.findAll(raw).toList()
        val run = mutableListOf<MatchResult>()
        for (m in seen) {
            val token = m.groupValues[1].lowercase()
            val n = token.toIntOrNull() ?: (ordinals.indexOfFirst { Regex("$it$endings").matches(token) } + 1)
            val prefix = raw.substring(0, m.range.first).trim()
            if (n == 1 && run.isEmpty() && (prefix.isEmpty() || noise.matches(prefix))) run += m
            else if (run.isNotEmpty() && n == run.size + 1) run += m
        }
        if (run.size >= 2 && raw.substring(0, run.first().range.first).trim().let { it.isEmpty() || noise.matches(it) }) {
            val items = run.mapIndexed { i, m ->
                raw.substring(m.range.last + 1, run.getOrNull(i + 1)?.range?.first ?: raw.length)
                    .trim().trim(',', ';', ':', '—', '–').trim()
            }
            if (items.all { it.isNotEmpty() }) return items
        }
        // Existing separate lines are already natural boundaries. Never split prose on commas.
        val lines = raw.lines().map { it.replace(listPrefix, "").trim() }.filter { it.isNotEmpty() }
        return lines.ifEmpty { listOf(raw) }
    }
    fun markdown(items: List<String>) = items.joinToString("\n") { "- [ ] $it" }
    fun checkbox(line: String) = task.matchEntire(line)
    fun toggle(text: String, markerOffset: Int): String? =
        text.getOrNull(markerOffset)?.takeIf { it == ' ' || it.equals('x', true) }
            ?.let { text.replaceRange(markerOffset, markerOffset + 1, if (it == ' ') "x" else " ") }
}

