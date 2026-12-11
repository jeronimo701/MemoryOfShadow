package com.govorun.echo.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import com.govorun.echo.R
import com.govorun.echo.playback.OfflineNoteVoice

@Composable
internal fun OfflineReadPanel(text: String, style: TextStyle, close: () -> Unit) {
    val context = LocalContext.current
    var status by remember { mutableStateOf(OfflineNoteVoice.Status.IDLE) }
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    val voice = remember(context) { OfflineNoteVoice(context.applicationContext) { status = it } }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(voice, owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) voice.close()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); voice.close() }
    }
    Column {
        Row {
            TextButton(onClick = { voice.speak(text, 0) }) { Text(stringResource(R.string.read_note_from_start)) }
            if (status == OfflineNoteVoice.Status.SPEAKING || status == OfflineNoteVoice.Status.PREPARING)
                TextButton(onClick = { voice.close() }) { Text(stringResource(R.string.read_note_stop)) }
            TextButton(onClick = close) { Text(stringResource(R.string.read_note_back)) }
        }
        val hint = when (status) {
            OfflineNoteVoice.Status.UNAVAILABLE -> R.string.read_note_unavailable
            OfflineNoteVoice.Status.FAILED -> R.string.read_note_failed
            OfflineNoteVoice.Status.PREPARING -> R.string.read_note_preparing
            else -> R.string.read_note_hint
        }
        Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
        Text(text, style = style, onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth().pointerInput(text, voice) {
                detectTapGestures { point ->
                    val result = layout ?: return@detectTapGestures
                    val line = result.getLineForVerticalPosition(point.y)
                    if (point.x < result.getLineLeft(line) || point.x > result.getLineRight(line)) return@detectTapGestures
                    voice.speak(text, result.getOffsetForPosition(point))
                }
            })
    }
}
