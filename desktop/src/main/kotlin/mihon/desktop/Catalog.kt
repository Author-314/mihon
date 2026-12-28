package mihon.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun SourcesScreen(api: Suwayomi, open: (Series) -> Unit) {
    var refresh by remember { mutableStateOf(0) }
    var sourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    val sources by produceState<Load<List<Source>>>(Load.Busy, api, refresh) {
        value = load { api.sources().sortedBy { it.displayName.lowercase() } }
    }
    when (val view = sources) {
        Load.Busy -> StatePanel("Loading sources", busy = true)
        is Load.Failed -> StatePanel(view.message, action = "Retry") { refresh++ }
        is Load.Ready -> {
            val source = view.value.find { it.id == sourceId }
            if (source != null) SourceTitles(api, source, open) { sourceId = null }
            else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Heading("Sources")
                if (view.value.isEmpty()) {
                    StatePanel("Install an extension to browse its sources.")
                } else {
                    SearchField(filter, { filter = it }, "Find a source", Modifier.fillMaxWidth())
                    val visible = view.value.filter { it.displayName.contains(filter.trim(), ignoreCase = true) }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visible, key = { it.id }) { item ->
                            Row(
                                Modifier.fillMaxWidth().card().clickable { sourceId = item.id }.padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(item.displayName, fontWeight = FontWeight.SemiBold)
                                Text(item.lang.uppercase(), color = Muted)
                            }
                        }
                    }
                    if (visible.isEmpty()) StatePanel("No matching sources.")
                }
            }
        }
    }
}

@Composable
private fun SourceTitles(api: Suwayomi, source: Source, open: (Series) -> Unit, back: () -> Unit) {
    var term by rememberSaveable(source.id) { mutableStateOf("") }
    var refresh by remember { mutableStateOf(0) }
    var currentPage by remember { mutableStateOf(1) }
    var loadingMore by remember { mutableStateOf(false) }
    var moreError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<Load<SearchPage>>(Load.Busy) }

    LaunchedEffect(api, source.id, term, refresh) {
        results = Load.Busy
        currentPage = 1
        moreError = null
        if (term.isNotBlank()) delay(300)
        results = load { api.search(source, term.trim(), 1) }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(back) { Text("‹ Sources") }
        Heading(source.displayName)
        SearchField(term, { term = it }, "Search this source", Modifier.fillMaxWidth())
        when (val view = results) {
            Load.Busy -> StatePanel("Loading manga", busy = true)
            is Load.Failed -> StatePanel(view.message, action = "Retry") { refresh++ }
            is Load.Ready -> {
                val result = view.value
                moreError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (result.mangas.isEmpty()) StatePanel("No titles found.")
                else SeriesGrid(api, result.mangas, open, more = if (result.hasNextPage) {
                    {
                        val requestTerm = term
                        loadingMore = true
                        moreError = null
                        scope.launch {
                            try {
                                val next = load { api.search(source, requestTerm.trim(), currentPage + 1) }
                                if (requestTerm == term && results == view) {
                                    when (next) {
                                        is Load.Ready -> {
                                            currentPage++
                                            results = Load.Ready(next.value.copy(mangas = (result.mangas + next.value.mangas).distinctBy { it.id }))
                                        }
                                        is Load.Failed -> moreError = next.message
                                        Load.Busy -> Unit
                                    }
                                }
                            } finally {
                                loadingMore = false
                            }
                        }
                    }
                } else null, moreBusy = loadingMore)
            }
        }
    }
}

private data class SavedLibrary(val series: List<Series>, val categories: List<Category>)

@Composable
internal fun LibraryScreen(api: Suwayomi, open: (Series) -> Unit, read: (Reading) -> Unit) {
    var refresh by remember { mutableStateOf(0) }
    var filter by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<Int?>(null) }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var selecting by remember { mutableStateOf(false) }
    var create by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var move by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val library by produceState<Load<SavedLibrary>>(Load.Busy, api, refresh) {
        value = load { SavedLibrary(api.library().sortedBy { it.title.lowercase() }, api.categories()) }
    }
    fun change(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failure = null
        scope.launch {
            try {
                when (val result = load { action() }) {
                    is Load.Failed -> failure = result.message
                    else -> refresh++
                }
            } finally {
                busy = false
            }
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Heading("Library")
            OutlinedButton({ name = ""; create = true }, enabled = !busy) { Text("New category") }
        }
        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when (val view = library) {
            Load.Busy -> StatePanel("Loading library", busy = true)
            is Load.Failed -> StatePanel(view.message, action = "Retry") { refresh++ }
            is Load.Ready -> {
                val saved = view.value
                val categories = saved.categories.filter { it.id > 0 }
                if (saved.series.isEmpty()) {
                    StatePanel("Save a series from Sources to add it to your library.")
                } else {
                    SearchField(filter, { filter = it }, "Search library", Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ category = null }) { Text(if (category == null) "• All" else "All") }
                        categories.forEach { item ->
                            TextButton({ category = item.id }) { Text(if (category == item.id) "• " + item.name else item.name) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton({
                            selecting = !selecting
                            selected = emptySet()
                        }) { Text(if (selecting) "Cancel selection" else "Select series") }
                        if (selecting) {
                            OutlinedButton({ move = true }, enabled = selected.isNotEmpty() && categories.isNotEmpty() && !busy) {
                                Text("Move " + selected.size + " to category")
                            }
                        }
                    }
                    val visible = saved.series.filter { series ->
                        series.title.contains(filter.trim(), ignoreCase = true) &&
                            (category == null || series.categories.nodes.any { it.id == category })
                    }
                    if (visible.isEmpty()) StatePanel("No matching series.")
                    else SeriesGrid(
                        api = api,
                        series = visible,
                        open = { series ->
                            if (selecting) {
                                selected = if (series.id in selected) selected - series.id else selected + series.id
                            } else {
                                open(series)
                            }
                        },
                        selected = if (selecting) selected else null,
                        resume = { series ->
                            val chapter = series.lastReadChapter
                            if (chapter != null) read(Reading(series, if (chapter.isRead) series.firstUnreadChapter ?: chapter else chapter))
                        },
                    )
                }
                if (move) {
                    AlertDialog(
                        onDismissRequest = { move = false },
                        title = { Text("Move to category") },
                        text = {
                            Column {
                                categories.forEach { item ->
                                    TextButton(onClick = {
                                        val moving = selected
                                        val oldCategories = saved.series.filter { it.id in moving }
                                            .flatMap { it.categories.nodes }.map { it.id }.filter { it > 0 }.toSet()
                                        move = false
                                        change {
                                            api.moveSeries(moving, item.id, oldCategories)
                                            selected = emptySet()
                                            selecting = false
                                        }
                                    }) { Text(item.name) }
                                }
                            }
                        },
                        confirmButton = { TextButton({ move = false }) { Text("Cancel") } },
                    )
                }
            }
        }
    }
    if (create) {
        AlertDialog(
            onDismissRequest = { create = false },
            title = { Text("New category") },
            text = { SearchField(name, { name = it }, "Category name", Modifier.fillMaxWidth()) },
            confirmButton = {
                Button(onClick = {
                    val title = name.trim()
                    create = false
                    change { api.createCategory(title) }
                }, enabled = name.isNotBlank()) { Text("Create") }
            },
            dismissButton = { TextButton({ create = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SeriesGrid(
    api: Suwayomi,
    series: List<Series>,
    open: (Series) -> Unit,
    selected: Set<Int>? = null,
    resume: ((Series) -> Unit)? = null,
    more: (() -> Unit)? = null,
    moreBusy: Boolean = false,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(145.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        items(series, key = { it.id }) { item ->
            Column(Modifier.card().clickable { open(item) }) {
                Box {
                    RemoteImage(api, item.thumbnailUrl, null, Modifier.fillMaxWidth().aspectRatio(.72f))
                    if (selected != null) Checkbox(item.id in selected, { open(item) })
                }
                Text(
                    item.title,
                    Modifier.fillMaxWidth().height(57.dp).padding(horizontal = 10.dp, vertical = 7.dp),
                    color = Paper,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (resume != null && item.lastReadChapter != null && selected == null) {
                    TextButton(onClick = { resume(item) }) { Text("Continue reading") }
                }
            }
        }
        if (more != null) item(span = { GridItemSpan(maxLineSpan) }) {
            Box(contentAlignment = Alignment.Center) {
                OutlinedButton(more, enabled = !moreBusy) { Text(if (moreBusy) "Loading…" else "Load more") }
            }
        }
    }
}

@Composable
internal fun SeriesScreen(api: Suwayomi, series: Series, back: () -> Unit, open: (Reading) -> Unit) {
    val scope = rememberCoroutineScope()
    var retry by remember { mutableStateOf(0) }
    var saved by remember(series.id) { mutableStateOf(series.inLibrary) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val state by produceState<Load<SeriesDetails>>(Load.Busy, api, series.id, retry) {
        value = load { api.details(series.id) }
        (value as? Load.Ready)?.let { saved = it.value.manga.inLibrary }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(back) { Text("‹ Back") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when (val view = state) {
            Load.Busy -> StatePanel("Loading series", busy = true)
            is Load.Failed -> StatePanel(view.message, action = "Retry") { retry++ }
            is Load.Ready -> {
                val details = view.value
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    RemoteImage(api, details.manga.thumbnailUrl, null, Modifier.width(136.dp).height(186.dp).card())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Heading(details.manga.title)
                        Text(details.manga.description.orEmpty(), Modifier.heightIn(max = 92.dp).verticalScroll(rememberScrollState()), color = Muted)
                        Button(
                            onClick = {
                                val newValue = !saved
                                error = null
                                busy = true
                                scope.launch {
                                    try {
                                        when (val result = load { api.saveSeries(series.id, newValue) }) {
                                            is Load.Failed -> error = result.message
                                            else -> saved = newValue
                                        }
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy,
                        ) { Text(if (saved) "Remove from library" else "Add to library") }
                    }
                }
                Text("Chapters", style = MaterialTheme.typography.titleLarge)
                if (details.chapters.isEmpty()) StatePanel("No chapters are available.")
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(details.chapters, key = { it.id }) { chapter ->
                        Row(
                            Modifier.fillMaxWidth().card().clickable { open(Reading(details.manga, chapter, details.chapters)) }.padding(13.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(chapter.name, color = if (chapter.isRead) Muted else Paper)
                            if (chapter.isRead) Text("Read", color = Muted)
                        }
                    }
                }
            }
        }
    }
}
