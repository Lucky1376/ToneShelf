// Adapted from PixelPlayer d1ad9cc9 (GPL-3.0).
package org.toneshelf.presentation.components.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.R
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import org.toneshelf.data.chapters.SongChapter
import org.toneshelf.data.chapters.SongChapters
import androidx.compose.material3.ModalBottomSheet
import org.toneshelf.presentation.components.AutoScrollingTextOnDemand
import org.toneshelf.presentation.components.rememberModalSheetState
import org.toneshelf.utils.formatDuration

@Composable
private fun chapterName(chapter: SongChapter, index: Int): String =
    chapter.title.ifEmpty { stringResource(R.string.shelf_chapter_numbered, index + 1) }

/** The playing chapter under the artist of the full player; opens the list of all. Nothing without chapters. */
@Composable
internal fun PlayerChapterLine(
    songId: String,
    playerViewModel: PlayerViewModel,
    style: TextStyle,
    gradientEdgeColor: Color,
    expansionFractionProvider: () -> Float,
    isPlayingProvider: () -> Boolean,
    onSeek: (Long) -> Unit
) {
    val shown by playerViewModel.playingChapters.collectAsStateWithLifecycle()
    val chapters = shown?.takeIf { it.mediaId == songId } ?: return
    var isListOpen by rememberSaveable(songId) { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(R.string.shelf_chapters_show),
                role = Role.Button
            ) { isListOpen = true }
            .heightIn(min = ChapterLineHeight)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
            contentDescription = null,
            tint = style.color,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        AutoScrollingTextOnDemand(
            text = chapters.current?.let { chapterName(it, chapters.currentIndex) }
                ?: stringResource(R.string.shelf_chapters_title),
            style = style,
            gradientEdgeColor = gradientEdgeColor,
            expansionFractionProvider = expansionFractionProvider,
            modifier = Modifier.weight(1f),
            canScroll = isPlayingProvider()
        )
    }
    if (isListOpen) {
        ChapterListSheet(
            chapters = chapters,
            onChapterClick = { isListOpen = false; onSeek(it.startMs) },
            onDismiss = { isListOpen = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChapterListSheet(
    chapters: SongChapters,
    onChapterClick: (SongChapter) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    ) {
        Text(stringResource(R.string.shelf_chapters_title), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 24.dp, bottom = 16.dp))
        LazyColumn(
            state = rememberLazyListState(
                initialFirstVisibleItemIndex = (chapters.currentIndex - CHAPTERS_ABOVE_CURRENT).coerceAtLeast(0)
            ),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(
                items = chapters.chapters,
                key = { index, _ -> index },
                contentType = { _, _ -> "chapter" }
            ) { index, chapter ->
                ChapterRow(
                    name = chapterName(chapter, index),
                    startMs = chapter.startMs,
                    isCurrent = index == chapters.currentIndex,
                    onClick = { onChapterClick(chapter) }
                )
            }
        }
    }
}

@Composable
private fun ChapterRow(name: String, startMs: Long, isCurrent: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val time = remember(startMs) { formatDuration(startMs) }
    Surface(
        selected = isCurrent,
        onClick = onClick,
        shape = ChapterRowShape,
        color = if (isCurrent) colors.secondaryContainer else colors.surfaceContainerHigh,
        contentColor = if (isCurrent) colors.onSecondaryContainer else colors.onSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(text = time, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private val ChapterRowShape = RoundedCornerShape(16.dp)
private val ChapterLineHeight = 40.dp

/** Some chapters before the current one stay in sight when the list opens. */
private const val CHAPTERS_ABOVE_CURRENT = 2
