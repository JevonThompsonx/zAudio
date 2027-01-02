package com.jsquared.zaudio.ui.screens.item

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.jsquared.zaudio.data.api.AbsChapter
import com.jsquared.zaudio.playback.ChapterInfo
import com.jsquared.zaudio.playback.formatDurationMs
import com.jsquared.zaudio.ui.components.GroupedRow

/** The server's chapters, as the player's chapter type. Times are converted to whole ms. */
internal fun chapterInfos(chapters: List<AbsChapter>): List<ChapterInfo> =
    chapters.mapIndexed { index, chapter ->
        ChapterInfo(
            id = chapter.id ?: index,
            title = chapter.title.orEmpty(),
            startMs = ((chapter.start ?: 0.0) * 1000.0).toLong(),
            endMs = ((chapter.end ?: chapter.start ?: 0.0) * 1000.0).toLong(),
        )
    }

/** One chapter row. Tapping it plays the book from that chapter's start. */
@Composable
internal fun ChapterRow(
    index: Int,
    chapter: ChapterInfo,
    isNow: Boolean,
    onPlay: () -> Unit,
) {
    GroupedRow(
        title = chapter.title.ifBlank { "Chapter ${index + 1}" },
        subtitle = if (isNow) "Now \u00B7 ${formatDurationMs(chapter.startMs)}" else formatDurationMs(chapter.startMs),
        modifier = Modifier.fillMaxWidth(),
        onClick = onPlay,
    )
}

@Composable
internal fun ChapterEmptyNote() {
    Text(
        text = "This book has no chapters.",
        style = MaterialTheme.typography.bodyMedium,
    )
}
