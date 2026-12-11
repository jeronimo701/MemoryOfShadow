package com.govorun.echo.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.govorun.echo.R

internal class NotebookEasterDeck(private val count: Int) {
    private var taps = 0
    private var last = -1
    private val remaining = ArrayDeque<Int>()

    init { require(count >= 2) }

    fun tap(): Int? {
        if (++taps < 3) return null
        taps = 0
        if (remaining.isEmpty()) {
            val shuffled = (0 until count).shuffled().toMutableList()
            if (shuffled.first() == last) {
                val next = shuffled[1]
                shuffled[1] = shuffled[0]
                shuffled[0] = next
            }
            remaining.addAll(shuffled)
        }
        return remaining.removeFirst().also { last = it }
    }
}

@Composable
internal fun NotebookPortraitCard() {
    val context = LocalContext.current
    val lines = remember(context) { context.resources.getStringArray(R.array.notebook_eva_lines) }
    val deck = remember(lines) { NotebookEasterDeck(lines.size) }
    var line by remember { mutableIntStateOf(-1) }
    val description = stringResource(R.string.notebook_eva_portrait)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView(
            modifier = Modifier.size(width = 116.dp, height = 128.dp),
            factory = { NotebookPortrait(it) },
            update = { portrait ->
                portrait.contentDescription = description
                portrait.setOnClickListener {
                    deck.tap()?.let { index ->
                        line = index
                        portrait.play(index % 3)
                    }
                }
            },
        )
        if (line in lines.indices) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(lines[line], Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
    }
}

private class NotebookPortrait(context: Context) : View(context) {
    private val art = BitmapFactory.decodeResource(resources, R.drawable.eva_about_portrait)
    private val src = Rect()
    private val dst = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rows = intArrayOf(6, 3, 4)
    private val counts = intArrayOf(6, 4, 5)
    private val duration = longArrayOf(155L, 205L, 180L)
    private var mood = 1
    private var started = 0L

    init {
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        play(1)
    }

    fun play(emotion: Int) {
        mood = emotion
        started = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sheet = art ?: return
        val w = 192
        val h = 208
        if (sheet.width != w * 8 || sheet.height != h * 7) return
        val elapsed = SystemClock.uptimeMillis() - started
        var row = 0
        var frame = 0
        if (started != 0L && ValueAnimator.areAnimatorsEnabled() && elapsed < counts[mood] * duration[mood]) {
            row = rows[mood]
            frame = (elapsed / duration[mood]).toInt()
            postInvalidateDelayed(duration[mood] - elapsed % duration[mood])
        }
        src.set(frame * w, row * h, (frame + 1) * w, (row + 1) * h)
        val scale = minOf(width.toFloat() / w, height.toFloat() / h)
        val x = (width - w * scale) / 2f
        val y = (height - h * scale) / 2f
        dst.set(x, y, x + w * scale, y + h * scale)
        canvas.drawBitmap(sheet, src, dst, paint)
    }
}
