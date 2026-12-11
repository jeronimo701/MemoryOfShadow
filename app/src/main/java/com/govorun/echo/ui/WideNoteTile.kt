package com.govorun.echo.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Fill
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.fill.Star
import com.adamglin.phosphoricons.regular.DotsThree
import com.govorun.echo.R
import com.govorun.echo.notes.NoteStore
import com.govorun.echo.notes.SearchWords
import com.govorun.echo.notes.listText
import com.govorun.echo.playback.NotePlayer
import com.govorun.echo.record.RecordingBus
import com.govorun.echo.record.RecordingState
import com.product.ui.ProductTokens

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WideNoteTile(
    note: NoteStore.Entry,
    selected: Boolean,
    selecting: Boolean,
    player: NotePlayer.State?,
    actions: NotesActions,
    search: SearchWords?,
    unseen: Boolean,
    attentionLabel: String,
    failed: Boolean,
    onMore: () -> Unit,
    onCategory: ((String) -> Unit)?,
) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val recording = note.state == NoteStore.STATE_RECORDING
    Column(
        Modifier.fillMaxSize().clipToBounds()
            .background(background)
            .then(if (recording) Modifier.background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f)) else Modifier)
            .semantics { if (note.unseen != null) stateDescription = attentionLabel }
            .combinedClickable(onClick = { actions.onCardClick(note.id) }, onLongClick = { actions.onCardLongClick(note.id) })
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) { Leading(note, selected, selecting, player, actions) }
            NoteCreatedDate(note.startedAtMs, unseen)
            if (note.pinned) Icon(PhosphorIcons.Fill.Star, stringResource(R.string.note_pinned), Modifier.size(14.dp), tint = ink)
            Spacer(Modifier.weight(1f))
            if (!selecting) IconButton(onClick = onMore, modifier = Modifier.size(40.dp)) {
                Icon(PhosphorIcons.Regular.DotsThree, stringResource(R.string.action_more), Modifier.size(20.dp), tint = ink)
            }
        }
        val text = remember(note) { note.listText() }
        if (text.title.isNotBlank()) Text(
            text.title, style = MaterialTheme.typography.titleMedium.echoWeight(if (unseen) FontWeight.Bold else FontWeight.Medium),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Column(Modifier.weight(1f).clipToBounds(), verticalArrangement = Arrangement.spacedBy(ProductTokens.Spacing.Xs)) {
            val textStyle = if (text.title.isBlank()) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium
            if (recording) {
                TailText(note.text, textStyle, lines = 4)
            } else if (text.preview.isNotBlank()) {
                val highlight = MaterialTheme.colorScheme.primaryContainer
                val preview = remember(text.preview, search, highlight) {
                    buildAnnotatedString {
                        append(text.preview)
                        if (search != null) foundIn(text.preview, search).forEach {
                            addStyle(SpanStyle(background = highlight), it.first, it.last + 1)
                        }
                    }
                }
                Text(preview, style = textStyle, color = if (text.title.isBlank()) MaterialTheme.colorScheme.onSurface else ink, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            NoteAttention(note, failed)
            if (search != null && note.archived) Text(stringResource(R.string.search_in_archive), style = noteSupportingStyle(), color = ink)
        }
        if (player != null && note.audio.isNotEmpty() && !selecting) InlinePlayer(note, player, actions)
        if (note.durationMs > 0 || note.tags.isNotEmpty() || recording) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (recording) {
                    val live by RecordingBus.state.collectAsState()
                    ElapsedText((live as? RecordingState.Recording)?.startedAtMs ?: note.startedAtMs, if (note.appending) note.durationMs else 0L)
                } else NoteListDuration(note.durationMs)
                if (note.tags.isNotEmpty()) TagsInLine(note.tags, actions.tagStyles, Modifier.weight(1f), onSelect = onCategory.takeUnless { selecting })
            }
        }
    }
}

@Composable
internal fun rememberGridButtonInView(state: LazyGridState, noteId: String?): State<Boolean> {
    val density = LocalDensity.current
    val bottom = with(density) { 56.dp.roundToPx() }
    return remember(state, noteId, bottom) {
        derivedStateOf {
            val info = state.layoutInfo
            rowButtonInView(info.visibleItemsInfo.firstOrNull { it.key == noteId }?.offset?.y, info.viewportStartOffset, info.viewportEndOffset, 12, bottom)
        }
    }
}
