package mihon.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private data class Catalog(val stores: List<Store>, val extensions: List<Extension>)

@Composable
internal fun ExtensionScreen(api: Suwayomi) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Load<Catalog>>(Load.Busy) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var installedOnly by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }

    suspend fun catalog() = Catalog(api.stores(), api.extensions())
    LaunchedEffect(api) { state = load { catalog() } }
    fun change(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                when (val result = load { action() }) {
                    is Load.Failed -> message = result.message
                    else -> state = load { catalog() }
                }
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Heading("Extensions")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { change { api.refreshExtensions() } }, enabled = !busy) { Text("Refresh") }
                OutlinedButton(onClick = { managing = true }, enabled = !busy) { Text("Manage stores") }
                Button(onClick = { url = ""; adding = true }, enabled = !busy) { Text("Add store") }
            }
        }

        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (busy) Text("Updating extensions…", color = Muted)

        when (val view = state) {
            Load.Busy -> StatePanel("Loading extensions", busy = true)
            is Load.Failed -> StatePanel(view.message, action = "Retry") { change { } }
            is Load.Ready -> {
                val catalog = view.value
                if (catalog.stores.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xFF183E3B), Color(0xFF1F2B43))))
                            .padding(horizontal = 26.dp, vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Add your first extension store", style = MaterialTheme.typography.headlineSmall, color = Paper)
                        Text("Load the Keiyoushi catalog and choose which sources to install.", color = Muted)
                        Button(
                            onClick = { change { api.addStore(KEIYOUSHI); api.refreshExtensions() } },
                            enabled = !busy,
                        ) { Text("Add Keiyoushi") }
                    }
                }
                if (catalog.stores.isNotEmpty() || catalog.extensions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        SearchField(search, { search = it }, "Search extensions", Modifier.weight(1f))
                        FilterChip(installedOnly, { installedOnly = !installedOnly }, { Text("Installed") })
                    }
                    val visible = remember(catalog, search, installedOnly) {
                        catalog.extensions.filter {
                            (!installedOnly || it.isInstalled) &&
                                (it.name.contains(search.trim(), ignoreCase = true) || it.lang.contains(search.trim(), ignoreCase = true))
                        }.sortedWith(compareByDescending<Extension> { it.isInstalled }.thenBy { it.name.lowercase() })
                    }
                    Text(visible.size.toString() + " extensions", color = Muted, style = MaterialTheme.typography.labelLarge)
                    if (visible.isEmpty()) {
                        StatePanel("No matching extensions.")
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(visible, key = { it.pkgName }) { extension ->
                                Row(
                                    Modifier.fillMaxWidth().card().padding(horizontal = 15.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(extension.name, color = Paper, fontWeight = FontWeight.SemiBold)
                                        Text(extension.lang.uppercase(), color = Muted, style = MaterialTheme.typography.labelMedium)
                                    }
                                    if (extension.isInstalled) {
                                        if (extension.hasUpdate) {
                                            Button({ change { api.changeExtension(extension, ExtensionAction.Update) } }, enabled = !busy) {
                                                Text("Update")
                                            }
                                        }
                                        TextButton({ change { api.changeExtension(extension, ExtensionAction.Uninstall) } }, enabled = !busy) {
                                            Text("Uninstall")
                                        }
                                    } else {
                                        OutlinedButton(
                                            { change { api.changeExtension(extension, ExtensionAction.Install) } },
                                            enabled = !busy && !extension.isObsolete,
                                        ) { Text("Install") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add extension store") },
            text = { SearchField(url, { url = it }, "Store URL", Modifier.fillMaxWidth()) },
            confirmButton = {
                Button(onClick = {
                    val address = url.trim()
                    adding = false
                    change { api.addStore(address); api.refreshExtensions() }
                }, enabled = url.isNotBlank()) { Text("Add store") }
            },
            dismissButton = { TextButton({ adding = false }) { Text("Cancel") } },
        )
    }

    if (managing) {
        val stores = (state as? Load.Ready)?.value?.stores.orEmpty()
        AlertDialog(
            onDismissRequest = { managing = false },
            title = { Text("Extension stores") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (stores.isEmpty()) Text("No stores added.", color = Muted)
                    stores.forEach { store ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(store.name, Modifier.weight(1f))
                            TextButton(onClick = {
                                managing = false
                                change { api.removeStore(store.indexUrl); api.refreshExtensions() }
                            }) { Text("Remove") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { managing = false }) { Text("Done") } },
        )
    }
}
