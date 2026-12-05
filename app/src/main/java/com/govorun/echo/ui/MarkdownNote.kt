
package com.govorun.echo.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.govorun.echo.R
import com.govorun.echo.notes.NoteBody
import com.govorun.echo.notes.NoteChecklist
import com.govorun.echo.notes.NoteStore
import com.product.ui.ProductTokens
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MarkdownNoteEditor(note: NoteStore.Entry, initiallyEditing: Boolean, onChanged: () -> Unit, heading: @Composable () -> Unit) {
    val context = LocalContext.current
    val directory = remember(note.id) { NoteStore.noteDir(context, note.id) }
    val scope = rememberCoroutineScope()
    val onReload by rememberUpdatedState(onChanged)
    val fallback = note.body ?: if (note.mode == com.govorun.echo.notes.NoteText.MODE) note.text.take(NoteBody.MAX_LENGTH) else ""
    var visible by remember(note.id) { mutableStateOf(fallback) }
    var editing by rememberSaveable(note.id) { mutableStateOf(initiallyEditing) }
    var draft by rememberSaveable(note.id, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(fallback, TextRange(fallback.length)))
    }
    var ownSave by remember(note.id) { mutableStateOf<String?>(null) }
    var undo by remember(note.id) { mutableStateOf<TextFieldValue?>(null) }
    var preview by remember(note.id) { mutableStateOf<ChecklistPreview?>(null) }
    var focusedPhoto by rememberSaveable(note.id) { mutableStateOf<String?>(null) }
    var busy by remember(note.id) { mutableStateOf(false) }
    var failed by remember(note.id) { mutableStateOf(false) }
    var invalidSelection by remember(note.id) { mutableStateOf(false) }
    var discard by remember(note.id) { mutableStateOf(false) }
    val imageAlt = stringResource(R.string.note_body_photo)
    LaunchedEffect(note.body, fallback, editing) {
        if (note.body == ownSave) ownSave = null
        if (!editing && ownSave == null) visible = fallback
    }
    fun save(value: String, onSaved: () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            val result = withContext(Dispatchers.IO) { NoteBody.save(directory, value) }
            busy = false
            if (result) {
                ownSave = value
                visible = value
                onSaved()
                onReload()
            } else failed = true
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && editing && !busy) {
            busy = true
            failed = false
            val start = draft.selection.max
            val stop = start
            scope.launch {
                val name = withContext(Dispatchers.IO) { runCatching { NoteBody.addPhoto(context, directory, uri) }.getOrNull() }
                busy = false
                if (name != null) {
                    val photo = "\n![$imageAlt](photos/$name)\n"
                    val next = draft.text.replaceRange(start, stop, photo)
                    if (next.length <= NoteBody.MAX_LENGTH) draft = TextFieldValue(next, TextRange(start + photo.length))
                    else failed = true
                } else failed = true
            }
        }
    }
    val exitEdit = { editing = false; discard = false; undo = null; invalidSelection = false; failed = false }
    androidx.activity.compose.BackHandler(enabled = editing) {
        if (!busy) { if (draft.text != visible) discard = true else exitEdit() }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.note_body_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (editing) {
            if (!initiallyEditing) TextButton(enabled = !busy, onClick = { if (draft.text == visible) exitEdit() else discard = true }) { Text(stringResource(R.string.action_cancel)) }
            TextButton(enabled = !busy, onClick = {
                if (draft.text != visible || note.body == null) save(draft.text, exitEdit) else exitEdit()
            }) { Text(stringResource(R.string.note_body_done)) }
        } else {
            TextButton(enabled = !busy, onClick = {
                draft = TextFieldValue(visible, TextRange(visible.length))
                failed = false
                editing = true
            }) { Text(stringResource(R.string.note_body_edit)) }
        }
    }
    heading()
    if (editing) {
        OutlinedTextField(
            value = draft,
            onValueChange = { if (it.text.length <= NoteBody.MAX_LENGTH) { draft = it; invalidSelection = false } },
            modifier = Modifier.fillMaxWidth(),
            minLines = 4,
            textStyle = MaterialTheme.typography.bodyLarge,
            label = { Text(stringResource(R.string.note_body_markdown)) },
            placeholder = { Text(stringResource(R.string.note_body_empty)) },
            enabled = !busy,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !busy, onClick = {
                runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    .onFailure { failed = true }
            }) { Text(stringResource(R.string.note_body_photo_add)) }
            TextButton(enabled = !busy, onClick = {
                val start = draft.selection.min
                val end = draft.selection.max
                val parts = NoteChecklist.items(draft.text.substring(start, end))
                if (parts.isEmpty()) invalidSelection = true else preview = ChecklistPreview(start, end, parts)
            }) { Text(stringResource(R.string.note_body_checklist)) }
            if (undo != null) TextButton(enabled = !busy, onClick = { undo?.let { draft = it }; undo = null }) { Text(stringResource(R.string.note_body_undo)) }
        }
        if (invalidSelection) Text(stringResource(R.string.note_body_select), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val images = remember(draft.text) { NoteBody.photo.findAll(draft.text).map { it.groupValues[2] }.distinct().toList() }
        images.forEach { id -> LocalPhoto(directory, id, imageAlt) { focusedPhoto = id } }
    } else {
        if (visible.isBlank()) Text(stringResource(R.string.note_body_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else MarkdownPreview(visible, directory, !busy, onPhoto = { focusedPhoto = it }) { marker ->
            NoteChecklist.toggle(visible, marker)?.let { save(it) {} }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (failed) Text(stringResource(R.string.note_body_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    preview?.let { pending ->
        if (editing) AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(stringResource(R.string.note_body_checklist_preview)) },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    pending.items.forEach { Text("☐  $it", Modifier.padding(vertical = 5.dp)) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val block = NoteChecklist.markdown(pending.items)
                    val before = if (pending.start > 0 && draft.text[pending.start - 1] != '\n') "\n" else ""
                    val after = if (pending.end < draft.text.length && draft.text[pending.end] != '\n') "\n" else ""
                    val replacement = before + block + after
                    val next = draft.text.replaceRange(pending.start, pending.end, replacement)
                    if (next.length <= NoteBody.MAX_LENGTH) {
                        undo = draft
                        draft = TextFieldValue(next, TextRange(pending.start + replacement.length))
                    } else failed = true
                    preview = null
                }) { Text(stringResource(R.string.note_body_convert)) }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text(stringResource(R.string.fragment_discard_title)) },
        text = { Text(stringResource(R.string.fragment_discard_text)) },
        confirmButton = { TextButton(onClick = exitEdit) { Text(stringResource(R.string.fragment_discard)) } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text(stringResource(R.string.fragment_keep_editing)) } },
    )
    focusedPhoto?.let { id ->
        Dialog(onDismissRequest = { focusedPhoto = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth().padding(16.dp), shape = RoundedCornerShape(ProductTokens.Radius.Card)) {
                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.End) {
                    LocalPhoto(directory, id, imageAlt, large = true)
                    TextButton(onClick = { focusedPhoto = null }) { Text(stringResource(R.string.note_body_done)) }
                }
            }
        }
    }
}

private data class ChecklistPreview(val start: Int, val end: Int, val items: List<String>)

@Composable
private fun MarkdownPreview(text: String, dir: File, enabled: Boolean, onPhoto: (String) -> Unit, onToggle: (Int) -> Unit) {
    var start = 0
    val photoLabel = stringResource(R.string.note_body_photo)
    // Use individual line slices so checkboxes update the exact character even with duplicate labels.
    for (line in text.split('\n')) {
        val task = NoteChecklist.checkbox(line)
        val matchedImages = NoteBody.photo.findAll(line).toList()
        if (task != null && matchedImages.isEmpty()) {
            val marker = start + task.groups[2]!!.range.first
            val checked = task.groupValues[2].equals("x", true)
            Row(
                Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox) { onToggle(marker) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked, null, enabled = enabled, modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp))
                Text(inlineMarkdown(task.groupValues[4]), Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodyLarge)
            }
        } else if (matchedImages.isNotEmpty()) {
            var next = 0
            matchedImages.forEach { image ->
                line.substring(next, image.range.first).trim().takeIf { it.isNotBlank() }?.let { MarkdownLine(it) }
                val id = image.groupValues[2]
                LocalPhoto(dir, id, image.groupValues[1].ifBlank { photoLabel }) { onPhoto(id) }
                next = image.range.last + 1
            }
            line.substring(next).trim().takeIf { it.isNotBlank() }?.let { MarkdownLine(it) }
        } else if (line.isNotBlank()) MarkdownLine(line)
        else Spacer(Modifier.height(3.dp))
        start += line.length + 1
    }
}

@Composable
private fun MarkdownLine(line: String) {
    val heading = Regex("^(#{1,6})\\s+(.+)$").matchEntire(line)
    val value = when {
        heading != null -> heading.groupValues[2]
        line.startsWith("> ") -> line.removePrefix("> ")
        line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ") -> "• " + line.drop(2)
        else -> line
    }
    Text(inlineMarkdown(value), style = if (heading != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
}

private val inline = Regex("\\*\\*([^*]+)\\*\\*|__([^_]+)__|\\*([^*]+)\\*|_([^_]+)_|[\u0060]([^\u0060]+)[\u0060]")
private fun inlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var from = 0
    inline.findAll(text).forEach { m ->
        append(text.substring(from, m.range.first))
        val value = m.groupValues.drop(1).first { it.isNotEmpty() }
        when {
            m.groups[1] != null || m.groups[2] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(value) }
            m.groups[3] != null || m.groups[4] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(value) }
            else -> withStyle(SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)) { append(value) }
        }
        from = m.range.last + 1
    }
    append(text.substring(from))
}

@Composable
private fun LocalPhoto(dir: File, id: String, description: String, large: Boolean = false, onClick: (() -> Unit)? = null) {
    val file = remember(dir, id) { NoteBody.image(dir, id) }
    val bitmap by produceState<ImageBitmap?>(null, dir, id, large) {
        value = withContext(Dispatchers.IO) {
            file?.let { runCatching { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = if (large) 1 else 2 })?.asImageBitmap() }.getOrNull() }
        }
    }
    bitmap?.let { pixels ->
        val modifier = Modifier.fillMaxWidth().heightIn(max = if (large) 650.dp else 270.dp)
            .clip(RoundedCornerShape(ProductTokens.Radius.Card))
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
        Image(pixels, description, modifier, contentScale = ContentScale.Fit)
    }
}

