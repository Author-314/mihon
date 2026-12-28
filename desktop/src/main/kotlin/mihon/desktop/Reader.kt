package mihon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun Reader(
    api: Suwayomi,
    reading: Reading,
    progressFailure: String?,
    progress: (Position) -> Unit,
    changeChapter: (Reading) -> Unit,
    back: () -> Unit,
) {
    var vertical by remember { mutableStateOf(false) }
    var rightToLeft by remember { mutableStateOf(false) }
    var retry by remember(reading.chapter.id) { mutableStateOf(0) }
    val pageState by produceState<Load<ChapterPages>>(Load.Busy, api, reading.chapter.id, retry) {
        value = Load.Busy
        value = load { api.chapterPages(reading.chapter.id) }
    }
    val view = pageState
    if (view !is Load.Ready || view.value.pages.isEmpty()) {
        Column(Modifier.fillMaxSize().background(Sidebar).padding(16.dp)) {
            TextButton(back) { Text("‹ Back") }
            when (view) {
                Load.Busy -> StatePanel("Loading chapter", busy = true)
                is Load.Failed -> StatePanel(view.message, action = "Retry") { retry++ }
                is Load.Ready -> StatePanel("No pages were returned.", action = "Retry") { retry++ }
            }
        }
        return
    }
    val pages = view.value.pages
    key(reading.chapter.id) {
        var page by remember { mutableStateOf(view.value.chapter.lastPageRead.coerceIn(pages.indices)) }
        val focus = remember { FocusRequester() }
        val scroll = rememberLazyListState(initialFirstVisibleItemIndex = page)
        val scope = rememberCoroutineScope()
        val chapterIndex = reading.chapters.indexOfFirst { it.id == reading.chapter.id }
        val previous = if (chapterIndex < 0) null else reading.chapters.getOrNull(chapterIndex + 1)
        val next = if (chapterIndex < 0) null else reading.chapters.getOrNull(chapterIndex - 1)

        fun report(index: Int) = progress(Position(reading.chapter.id, index, index == pages.lastIndex))
        fun step(change: Int) {
            val index = (page + change).coerceIn(pages.indices)
            page = index
            if (vertical) scope.launch { scroll.scrollToItem(index) }
        }

        LaunchedEffect(reading.chapter.id) { focus.requestFocus() }
        LaunchedEffect(page) { report(page) }
        LaunchedEffect(vertical, scroll) {
            if (vertical) {
                scroll.scrollToItem(page)
                snapshotFlow { scroll.firstVisibleItemIndex }.collect { page = it.coerceIn(pages.indices) }
            }
        }

        Column(
            Modifier.fillMaxSize().background(Sidebar).focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Escape -> { report(page); back() }
                        Key.DirectionLeft -> step(if (rightToLeft && !vertical) 1 else -1)
                        Key.DirectionRight -> step(if (rightToLeft && !vertical) -1 else 1)
                        Key.PageUp -> step(-1)
                        Key.PageDown -> step(1)
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }.focusable(),
        ) {
            Row(
                Modifier.fillMaxWidth().background(Panel).padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton({ report(page); back() }) { Text("‹ Back") }
                Column(Modifier.weight(1f)) {
                    Text(reading.series.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(reading.chapter.name, style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1)
                }
                FilterChip(!vertical, { vertical = false; focus.requestFocus() }, { Text("Single page") })
                FilterChip(vertical, { vertical = true; focus.requestFocus() }, { Text("Vertical") })
                OutlinedButton({ rightToLeft = !rightToLeft; focus.requestFocus() }, enabled = !vertical) {
                    Text(if (rightToLeft) "Right to left" else "Left to right")
                }
            }
            progressFailure?.let {
                Text("Reading progress could not be saved. " + it, Modifier.padding(10.dp), color = MaterialTheme.colorScheme.error)
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (vertical) {
                    LazyColumn(
                        modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth(),
                        state = scroll,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        itemsIndexed(pages, key = { index, _ -> index }) { index, path ->
                            RemoteImage(api, path, "Page " + (index + 1), Modifier.fillMaxWidth(), ContentScale.Fit, page = true, naturalHeight = true)
                        }
                    }
                } else {
                    key(page) {
                        RemoteImage(api, pages[page], "Page " + (page + 1), Modifier.fillMaxSize().padding(6.dp), ContentScale.Fit, page = true)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().background(Panel).padding(horizontal = 14.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { if (previous != null) { report(page); changeChapter(reading.copy(chapter = previous)) } },
                    enabled = previous != null,
                ) { Text("Previous chapter") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ step(-1) }, enabled = page > 0) { Text("Previous page") }
                    Text((page + 1).toString() + " / " + pages.size, color = Muted)
                    TextButton({ step(1) }, enabled = page < pages.lastIndex) { Text("Next page") }
                }
                TextButton(
                    onClick = { if (next != null) { report(page); changeChapter(reading.copy(chapter = next)) } },
                    enabled = next != null,
                ) { Text("Next chapter") }
            }
        }
    }
}
