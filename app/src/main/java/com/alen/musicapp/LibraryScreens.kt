package com.alen.musicapp

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What the ⋮ menu can do with the player, for one song or a selection; provided once by MainActivity. */
class SongActions(
    val playNext: (List<Song>) -> Unit,
    val addToQueue: (List<Song>) -> Unit,
    val openMix: (Song) -> Unit,
    val openArtist: (Artist) -> Unit,
)

val LocalSongActions = staticCompositionLocalOf<SongActions> { error("SongActions not provided") }

/** Id of the song the player is on, so every list can highlight it. */
val LocalNowPlaying = compositionLocalOf<String?> { null }

/** A menu entry specific to one screen, e.g. "Rimuovi dalla playlist"; gets the songs it applies to. */
class MenuEntry(val label: String, val onClick: (List<Song>) -> Unit)

/** Songs picked by long-pressing, in the order they were picked. */
class Selection {
    val songs = mutableStateListOf<Song>()
    /** Entries of the screen the selection started in, e.g. "Rimuovi dalla playlist". */
    var extra by mutableStateOf<List<MenuEntry>>(emptyList())
    val active get() = songs.isNotEmpty()

    fun isSelected(song: Song) = songs.any { it.id == song.id }

    fun toggle(song: Song) {
        if (isSelected(song)) songs.removeAll { it.id == song.id } else songs.add(song)
    }

    fun start(song: Song, extra: List<MenuEntry>) {
        if (!active) this.extra = extra
        if (!isSelected(song)) songs.add(song)
    }

    fun clear() {
        songs.clear()
        extra = emptyList()
    }
}

val LocalSelection = staticCompositionLocalOf<Selection> { error("Selection not provided") }

/** The ⋮ beside one song: the same menu as for a selection, with that one song. */
@Composable
fun SongMenu(song: Song, extra: List<MenuEntry> = emptyList()) = SongsMenu(listOf(song), extra)

@Composable
fun SongsMenu(songs: List<Song>, extra: List<MenuEntry> = emptyList(), onDone: () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val actions = LocalSongActions.current
    val downloaded by Downloads.songs.collectAsState()
    var open by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickPlaylist by remember { mutableStateOf(false) }
    val onPhone = songs.filter { s -> downloaded.any { it.id == s.id } }

    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), "Altre azioni") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            @Composable
            fun Entry(label: String, action: () -> Unit) =
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })

            Entry("Riproduci dopo") { actions.playNext(songs); onDone() }
            Entry("Aggiungi in coda") { actions.addToQueue(songs); onDone() }
            Entry("Aggiungi a playlist…") { pickPlaylist = true }
            if (songs.size == 1) Entry("Apri il mix") { actions.openMix(songs[0]); onDone() }
            songs.singleOrNull()?.channelId?.let { id ->
                Entry("Vai all'artista") { actions.openArtist(Artist(id, songs[0].artist)); onDone() }
            }
            if (onPhone.size < songs.size) Entry("Scarica") { Downloads.enqueue(context, songs); onDone() }
            if (onPhone.isNotEmpty()) Entry("Elimina download") { confirmDelete = true }
            extra.forEach { e -> Entry(e.label) { e.onClick(songs); onDone() } }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            text = if (onPhone.size == 1) "Eliminare \"${onPhone[0].title}\" dal telefono?" else "Eliminare ${onPhone.size} brani dal telefono?",
            onConfirm = {
                Downloads.delete(context, onPhone)
                onDone()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (pickPlaylist) AddToPlaylistDialog(songs, onDismiss = { pickPlaylist = false }, onAdded = onDone)
}

/** Shown instead of the tabs while songs are selected. */
@Composable
fun SelectionBar(selection: Selection) {
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = selection::clear) { Icon(painterResource(R.drawable.ic_close), "Annulla la selezione") }
            Text("${selection.songs.size} selezionati", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            SongsMenu(selection.songs.toList(), extra = selection.extra, onDone = selection::clear)
        }
    }
}

@Composable
fun AddToPlaylistDialog(songs: List<Song>, onDismiss: () -> Unit, onAdded: () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val playlists by Playlists.all.collectAsState()
    var newVirtual by remember { mutableStateOf<Boolean?>(null) } // which kind "+ Nuova" is creating

    fun addTo(playlist: Playlist) {
        Playlists.add(context, playlist.id, songs)
        val what = if (songs.size == 1) "Aggiunto" else "${songs.size} brani aggiunti"
        Toast.makeText(context, "$what a ${playlist.name}", Toast.LENGTH_SHORT).show()
        onAdded()
        onDismiss()
    }

    newVirtual?.let { virtual ->
        NameDialog(
            title = if (virtual) "Nuova playlist virtuale" else "Nuova playlist",
            onConfirm = { name -> addTo(Playlists.create(context, name, virtual)) },
            onDismiss = { newVirtual = null },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Aggiungi a playlist") },
        text = {
            LazyColumn {
                items(playlists, key = { it.id }) { p ->
                    VhsLabel(p.name, p.label, Modifier.padding(vertical = 4.dp).clickable { addTo(p) }, detail = if (p.virtual) "streaming" else "offline")
                }
                item {
                    TextButton(onClick = { newVirtual = false }) { IconLabel(R.drawable.ic_add, "Nuova playlist") }
                    TextButton(onClick = { newVirtual = true }) { IconLabel(R.drawable.ic_add, "Nuova playlist virtuale") }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

/** Asks for a playlist name; the caller decides whether that creates or renames. */
@Composable
fun NameDialog(title: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit, initial: String = "") {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nome") }) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(name)
                onDismiss()
            }, enabled = name.isNotBlank()) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
fun PlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    // Stacked with a small gap, like tapes on a shelf.
    VhsLabel(playlist.name, playlist.label, Modifier.padding(vertical = 4.dp).clickable(onClick = onClick), detail = "${playlist.songs.size}")
}

/** The list of playlists of one kind with a "+ Nuova" button, for the Library and Search pages. */
fun LazyListScope.playlistSection(title: String, playlists: List<Playlist>, onNew: () -> Unit, onOpen: (Playlist) -> Unit) {
    item {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onNew) { IconLabel(R.drawable.ic_add, "Nuova") }
        }
    }
    items(playlists, key = { "p-${it.id}" }) { PlaylistRow(it, onClick = { onOpen(it) }) }
}

@Composable
fun PlaylistScreen(
    id: String,
    onBack: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    backEnabled: Boolean,
) {
    val context = LocalContext.current.applicationContext
    val playlists by Playlists.all.collectAsState()
    val playlist = playlists.firstOrNull { it.id == id }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var choosingLabel by remember { mutableStateOf(false) }
    BackHandler(enabled = backEnabled, onBack = onBack)
    if (playlist == null) return // just deleted
    if (choosingLabel) {
        VhsStyleDialog(playlist.name, playlist.label, onPick = { Playlists.setLabel(context, id, it) }, onDismiss = { choosingLabel = false })
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            TextButton(onClick = onBack) { IconLabel(R.drawable.ic_arrow_back, "Indietro") }
            VhsLabel(playlist.name, playlist.label, Modifier.clickable { choosingLabel = true }, height = 56.dp)
            Text(
                "${playlist.songs.size} brani · " + (if (playlist.virtual) "virtuale, in streaming" else "scaricata, anche offline") +
                    " · tocca l'etichetta per cambiarla",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val songs = playlist.songs
                TextButton(onClick = { onPlay(songs, 0) }, enabled = songs.isNotEmpty()) { IconLabel(R.drawable.ic_play_arrow, "Riproduci") }
                // Shuffled here, not by the player, so songs added to the queue still play next.
                TextButton(onClick = { onPlay(songs.shuffled(), 0) }, enabled = songs.isNotEmpty()) { IconLabel(R.drawable.ic_shuffle, "Casuale") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { renaming = true }) { Text("Rinomina") }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(painterResource(R.drawable.ic_delete), "Elimina la playlist", tint = MaterialTheme.colorScheme.error)
                }
            }
            if (playlist.songs.isEmpty()) {
                Text(
                    "Ancora vuota: aggiungi brani dal menu ⋮ → \"Aggiungi a playlist…\".",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            LazyColumn {
                val removeEntry = listOf(MenuEntry("Rimuovi dalla playlist") { songs -> songs.forEach { Playlists.remove(context, id, it.id) } })
                itemsIndexed(playlist.songs, key = { _, s -> s.id }) { i, s ->
                    SongRow(s, onClick = { onPlay(playlist.songs, i) }, selectionExtra = removeEntry, trailing = {
                        DownloadButton(s)
                        SongMenu(s, extra = removeEntry)
                    })
                }
            }
        }
    }
    if (renaming) {
        NameDialog("Rinomina playlist", initial = playlist.name, onConfirm = { Playlists.rename(context, id, it) }, onDismiss = { renaming = false })
    }
    if (confirmDelete) {
        ConfirmDialog(
            text = "Eliminare la playlist \"${playlist.name}\"?" + if (playlist.virtual) "" else " I brani scaricati restano nella Libreria.",
            onConfirm = {
                Playlists.delete(context, id)
                onBack()
            },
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
fun LibraryScreen(onPlay: (List<Song>, Int) -> Unit, onOpenPlaylist: (Playlist) -> Unit) {
    val context = LocalContext.current.applicationContext
    val songs by Downloads.songs.collectAsState()
    val progress by Downloads.progress.collectAsState()
    val error by Downloads.error.collectAsState()
    val playlists by Playlists.all.collectAsState()
    var creating by remember { mutableStateOf(false) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    // Worked out from downloads and playlists each time rather than stored, so it can never drift from them.
    val inPlaylists = playlists.filter { !it.virtual }.flatMap { it.songs }.map { it.id }.toSet()
    val shown = if (showAll) songs else songs.filter { it.id !in inPlaylists }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        playlistSection("Playlist", playlists.filter { !it.virtual }, onNew = { creating = true }, onOpen = onOpenPlaylist)
        item {
            Text("Brani scaricati", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            Row {
                FilterChip(selected = !showAll, onClick = { showAll = false }, label = { Text("Non in playlist") })
                FilterChip(selected = showAll, onClick = { showAll = true }, label = { Text("Tutti (${songs.size})") }, modifier = Modifier.padding(start = 8.dp))
            }
            error?.let {
                Text("Download non riuscito: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
            }
            if (progress.isNotEmpty()) {
                Text("In download: ${progress.size} brani", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
                LinearProgressIndicator(progress = { progress.values.average().toFloat() }, modifier = Modifier.fillMaxWidth())
            }
            val empty = when {
                songs.isEmpty() && progress.isEmpty() -> "Nessun brano scaricato. Usa il pulsante Scarica o il menu ⋮ nei risultati della ricerca e nei mix."
                shown.isEmpty() && !showAll -> "Tutti i brani scaricati sono in una playlist. Tocca \"Tutti\" per vederli."
                else -> null
            }
            empty?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp)) }
        }
        itemsIndexed(shown, key = { _, s -> s.id }) { i, s ->
            SongRow(s, onClick = { onPlay(shown, i) }, trailing = { SongMenu(s) })
        }
    }
    if (creating) {
        NameDialog("Nuova playlist", onConfirm = { onOpenPlaylist(Playlists.create(context, it, virtual = false)) }, onDismiss = { creating = false })
    }
}
