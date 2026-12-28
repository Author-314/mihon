package mihon.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Desktop as SystemDesktop
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal val Canvas = Color(0xFF111620)
internal val Sidebar = Color(0xFF0B1018)
internal val Panel = Color(0xFF192231)
internal val Outline = Color(0xFF2B3545)
internal val Muted = Color(0xFFA9B8C9)
internal val Accent = Color(0xFFA3E8D2)
internal val Paper = Color(0xFFF0F4FA)

private val palette = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF10261F),
    surface = Panel,
    onSurface = Paper,
    surfaceVariant = Color(0xFF243348),
    onSurfaceVariant = Muted,
    outline = Outline,
    background = Canvas,
    onBackground = Paper,
    error = Color(0xFFFFB4AD),
)

private enum class Tab(val label: String, val mark: String) {
    Library("Library", "▤"),
    Sources("Sources", "◈"),
    Extensions("Extensions", "⊞"),
}

internal data class Reading(val series: Series, val chapter: Chapter, val chapters: List<Chapter> = emptyList())
internal data class Position(val chapterId: Int, val page: Int, val read: Boolean)

fun main() = application {
    val engine = remember { Engine() }
    val scope = rememberCoroutineScope()
    val pendingProgress = remember { Channel<Position>(Channel.UNLIMITED) }
    var startup by remember { mutableStateOf<Load<Suwayomi>>(Load.Busy) }
    var retry by remember { mutableStateOf(0) }
    var progressFailure by remember { mutableStateOf<String?>(null) }
    var lastPosition by remember { mutableStateOf<Position?>(null) }
    var savedPosition by remember { mutableStateOf<Position?>(null) }
    var closing by remember { mutableStateOf(false) }

    LaunchedEffect(retry) { startup = load { engine.start() } }
    val api = (startup as? Load.Ready)?.value
    LaunchedEffect(api) {
        if (api != null) {
            for (position in pendingProgress) {
                val result = load { api.saveProgress(position.chapterId, position.page, position.read) }
                progressFailure = (result as? Load.Failed)?.message
                if (result is Load.Ready) savedPosition = position
            }
        }
    }

    Window(
        onCloseRequest = {
            if (!closing) {
                closing = true
                val finalPosition = lastPosition
                if (finalPosition != null && finalPosition != savedPosition) pendingProgress.trySend(finalPosition)
                pendingProgress.close()
                scope.launch {
                    withTimeoutOrNull(2500) {
                        while (api != null && finalPosition != null && finalPosition != savedPosition) {
                            delay(50)
                        }
                    }
                    withContext(Dispatchers.IO) { engine.close() }
                    exitApplication()
                }
            }
        },
        title = "Mihon for Windows",
        state = rememberWindowState(width = 1190.dp, height = 780.dp),
    ) {
        MaterialTheme(colorScheme = palette) {
            Box(Modifier.fillMaxSize().background(Canvas)) {
                CompositionLocalProvider(LocalContentColor provides Paper) {
                    when (val state = startup) {
                        Load.Busy -> StatePanel("Starting the extension engine", busy = true)
                        is Load.Failed -> StatePanel(state.message, action = "Retry", onAction = {
                            startup = Load.Busy
                            retry++
                        })
                        is Load.Ready -> Desktop(state.value, progressFailure) { position ->
                            if (position != lastPosition) {
                                lastPosition = position
                                pendingProgress.trySend(position)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Desktop(api: Suwayomi, progressFailure: String?, onProgress: (Position) -> Unit) {
    var tab by remember { mutableStateOf(Tab.Extensions) }
    var details by remember { mutableStateOf<Series?>(null) }
    var reading by remember { mutableStateOf<Reading?>(null) }
    var about by remember { mutableStateOf(false) }
    val screenState = rememberSaveableStateHolder()

    LaunchedEffect(api) {
        if ((load { api.stores() } as? Load.Ready)?.value?.isNotEmpty() == true) tab = Tab.Library
    }

    val current = reading
    if (current != null) {
        Reader(api, current, progressFailure, onProgress, { reading = it }) { reading = null }
        return
    }

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier.width(194.dp).fillMaxHeight().background(Sidebar).padding(horizontal = 14.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 7.dp, bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                Box(
                    Modifier.size(37.dp).clip(RoundedCornerShape(11.dp)).background(Accent),
                    contentAlignment = Alignment.Center,
                ) { Text("M", color = Color(0xFF14332B), fontWeight = FontWeight.Black) }
                Text("Mihon", style = MaterialTheme.typography.titleLarge, color = Paper, fontWeight = FontWeight.SemiBold)
            }
            Tab.entries.forEach { item ->
                val selected = item == tab
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Panel else Color.Transparent)
                        .clickable {
                            tab = item
                            details = null
                        }.padding(horizontal = 13.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(item.mark, color = if (selected) Accent else Muted)
                    Text(item.label, color = if (selected) Paper else Muted, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { about = true }) { Text("About") }
        }

        Box(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 24.dp)) {
            val openSeries = details
            if (openSeries != null) {
                SeriesScreen(api, openSeries, { details = null }) { reading = it }
            } else {
                screenState.SaveableStateProvider(tab.name) {
                    when (tab) {
                        Tab.Library -> LibraryScreen(api, { details = it }) {
                            details = it.series
                            reading = it
                        }
                        Tab.Sources -> SourcesScreen(api) { details = it }
                        Tab.Extensions -> ExtensionScreen(api)
                    }
                }
            }
        }
    }
    if (about) {
        AlertDialog(
            onDismissRequest = { about = false },
            title = { Text("About Mihon for Windows") },
            text = {
                Column {
                    Text("Mihon uses Apache 2.0. The installer includes Suwayomi, its Java runtime, and the libavif image decoder. Their notices are included in the installation.")
                    TextButton({ openSource("https://github.com/Author-314/mihon/blob/main/LICENSE") }) { Text("Mihon license") }
                    TextButton({ openSource("https://github.com/Suwayomi/Suwayomi-Server/tree/v2.4.2373") }) { Text("Suwayomi source and license") }
                    TextButton({ openSource("https://github.com/AOMediaCodec/libavif/tree/v1.4.2") }) { Text("libavif source and license") }
                }
            },
            confirmButton = { TextButton({ about = false }) { Text("Done") } },
        )
    }
}

private fun openSource(url: String) {
    if (SystemDesktop.isDesktopSupported()) SystemDesktop.getDesktop().browse(URI(url))
}

internal sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

internal suspend fun <T> load(action: suspend () -> T): Load<T> = try {
    Load.Ready(action())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Load.Failed(failure.message ?: "Something went wrong. Try again.")
}

@Composable
internal fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold, color = Paper)
}

@Composable
internal fun SearchField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label) },
        shape = RoundedCornerShape(10.dp),
        singleLine = true,
    )
}

@Composable
internal fun StatePanel(
    text: String,
    modifier: Modifier = Modifier.fillMaxSize(),
    busy: Boolean = false,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Box(modifier.padding(18.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(25.dp), strokeWidth = 2.dp)
            Text(text, color = Muted)
            if (action != null) Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
internal fun RemoteImage(
    api: Suwayomi,
    path: String?,
    description: String?,
    modifier: Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    page: Boolean = false,
    naturalHeight: Boolean = false,
) {
    var retry by remember(path) { mutableStateOf(0) }
    val state by produceState<Load<ImageBitmap>>(Load.Busy, api, path, retry) {
        value = Load.Busy
        value = if (path == null) {
            Load.Failed("No image available.")
        } else {
            load {
                decodeImage(api.image(path))
            }
        }
    }
    val image = (state as? Load.Ready)?.value
    val size = if (naturalHeight) {
        modifier.aspectRatio(image?.let { it.width.toFloat() / it.height } ?: .72f)
    } else {
        modifier
    }
    Box(
        size.background(if (page) Sidebar else Panel),
        contentAlignment = Alignment.Center,
    ) {
        when (val body = state) {
            is Load.Ready -> Image(body.value, description, Modifier.fillMaxSize(), contentScale = contentScale)
            is Load.Failed -> if (page) {
                StatePanel("Page image could not be loaded.", action = "Retry") { retry++ }
            } else {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Panel, Color(0xFF253D4D)))))
                Text("M", color = Muted.copy(alpha = .48f), style = MaterialTheme.typography.headlineMedium)
            }
            Load.Busy -> if (page) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
        }
    }
}

internal fun Modifier.card(): Modifier = clip(RoundedCornerShape(13.dp))
    .background(Panel)
    .border(1.dp, Outline, RoundedCornerShape(13.dp))
