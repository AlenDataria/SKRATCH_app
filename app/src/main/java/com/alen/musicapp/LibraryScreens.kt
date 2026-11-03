package com.alen.musicapp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** What a song's ⋮ menu can do with the player; provided once by MainActivity. */
class SongActions(
    val playNext: (Song) -> Unit,
    val addToQueue: (Song) -> Unit,
    val openMix: (Song) -> Unit,
)

val LocalSongActions = staticCompositionLocalOf<SongActions> { error("SongActions not provided") }

/** Id of the song the player is on, so every list can highlight it. */
val LocalNowPlaying = compositionLocalOf<String?> { null }

/** A menu entry specific to one screen, e.g. "Rimuovi dalla playlist". */
class MenuEntry(val label: String, val onClick: () -> Unit)

@Composable
fun SongMenu(song: Song, extra: List<MenuEntry> = emptyList()) {
    val context = LocalContext.current.applicationContext
    val actions = LocalSongActions.current
    val downloaded by Downloads.songs.collectAsState()
    var open by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isDownloaded = downloaded.any { it.id == song.id }

    Box {
        TextButton(onClick = { open = true }) { Text("⋮") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun Entry(label: String, action: () -> Unit) =
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })

            Entry("Riproduci dopo") { actions.playNext(song) }
            Entry("Aggiungi in coda") { actions.addToQueue(song) }
            Entry("Apri il mix") { actions.openMix(song) }
            if (isDownloaded) Entry("Elimina download") { confirmDelete = true }
            else Entry("Scarica") { Downloads.enqueue(context, listOf(song)) }
            extra.forEach { Entry(it.label, it.onClick) }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            text = "Eliminare \"${song.title}\" dal telefono?",
            onConfirm = { Downloads.delete(context, song) },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Android has no browser-style confirm(): this is the same "are you sure?" as a dialog. */
@Composable
fun ConfirmDialog(text: String, onConfirm: () -> Unit, onDismiss: () -> Unit, confirmLabel: String = "Elimina") {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text(confirmLabel, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
fun AccountScreen(onLogin: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val loggedIn by Account.loggedIn.collectAsState()

    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (loggedIn) {
                Text("Accesso effettuato", style = MaterialTheme.typography.titleMedium)
                Button(onClick = {
                    Account.logout(context)
                    Home.clear()
                }, modifier = Modifier.padding(top = 16.dp)) { Text("Esci") }
            } else {
                Text(
                    "Accedi per vedere i tuoi mix personali.\nConsiglio: usa un account Google secondario; i dati di accesso restano solo su questo telefono.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onLogin, modifier = Modifier.padding(top = 16.dp)) { Text("Accedi") }
            }
        }
    }
}

@Composable
fun LibraryScreen(onPlay: (List<Song>, Int) -> Unit) {
    val songs by Downloads.songs.collectAsState()
    val progress by Downloads.progress.collectAsState()
    val error by Downloads.error.collectAsState()

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Text("Brani scaricati", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            error?.let {
                Text("Download non riuscito: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
            }
            if (progress.isNotEmpty()) {
                Text("In download: ${progress.size} brani", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
                LinearProgressIndicator(progress = { progress.values.average().toFloat() }, modifier = Modifier.fillMaxWidth())
            }
            if (songs.isEmpty() && progress.isEmpty()) {
                Text(
                    "Nessun brano scaricato. Usa ⬇ o il menu ⋮ nei risultati della ricerca e nei mix.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
            SongRow(s, onClick = { onPlay(songs, i) }, trailing = { SongMenu(s) })
        }
    }
}
