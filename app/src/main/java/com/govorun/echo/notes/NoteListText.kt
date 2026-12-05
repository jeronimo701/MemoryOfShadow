package com.govorun.echo.notes

/** Only genuine saved metadata can be a title. Untitled notes remain one source preview. */
internal data class NoteListText(val title: String, val preview: String)

internal fun NoteStore.Entry.listText(): NoteListText {
    val authored = body?.let(NoteBody::textForPreview)
    val authoredFirst = authored?.substringBefore('\n').orEmpty()
    val named = typedTitle().ifBlank { authoredFirst.ifBlank { smartName() } }
    val preview = when {
        authored != null && typedTitle().isBlank() && authoredFirst == named -> authored.substringAfter('\n', "")
        authored != null -> authored
        named.isNotBlank() -> aboutLine().ifBlank { text }
        else -> text
    }
    return NoteListText(named, preview.take(400))
}
