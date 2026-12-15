package com.alen.musicapp

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import kotlin.random.Random
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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

/** The ⋮ button and its menu, a panel rising from the bottom like Spotify's, with the song on top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongsMenu(songs: List<Song>, extra: List<MenuEntry> = emptyList(), onDone: () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val actions = LocalSongActions.current
    val downloaded by Downloads.songs.collectAsState()
    val playlists by Playlists.all.collectAsState()
    var open by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickPlaylist by remember { mutableStateOf(false) }
    val onPhone = songs.filter { s -> downloaded.any { it.id == s.id } }

    IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), "Altre azioni") }
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    songs.singleOrNull()?.let { RemoteImage(listOf(it.thumbnailUrl), Modifier.size(48.dp).clip(RoundedCornerShape(4.dp))) }
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(songs.singleOrNull()?.title ?: "${songs.size} brani", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        songs.singleOrNull()?.let {
                            Text(it.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))

                @Composable
                fun Entry(label: String, action: () -> Unit) = Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clickable { open = false; action() }.padding(horizontal = 24.dp, vertical = 14.dp),
                )

                songs.singleOrNull()?.let { song ->
                    val liked = Likes.isLiked(playlists, song.id)
                    Entry(if (liked) "Togli da Mi piace" else "Mi piace") { Likes.set(context, song, !liked); onDone() }
                }
                Entry("Riproduci dopo") { actions.playNext(songs); onDone() }
                Entry("Aggiungi in coda") { actions.addToQueue(songs); onDone() }
                Entry("Aggiungi a playlist…") { pickPlaylist = true }
                if (songs.size == 1) Entry("Apri il mix") { actions.openMix(songs[0]); onDone() }
                songs.singleOrNull()?.channelId?.let { id ->
                    Entry("Vai all'artista") { actions.openArtist(Artist(id, songs[0].artist)); onDone() }
                }
                if (onPhone.size < songs.size) Entry("Scarica") { Downloads.enqueue(context, songs); onDone() }
                if (onPhone.isNotEmpty()) Entry("Condividi") { Downloads.share(context, onPhone); onDone() }
                if (onPhone.isNotEmpty()) Entry("Elimina download") { confirmDelete = true }
                extra.forEach { e -> Entry(e.label) { e.onClick(songs); onDone() } }
            }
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

/** Shown at the top while songs are selected. */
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
                items(playlists, key = { it.id }) { p -> PlaylistRow(p, onClick = { addTo(p) }) }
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

/** A playlist in a list: its first song's cover, the name and what kind it is. */
@Composable
fun PlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PlaylistCover(playlist, Modifier.size(56.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(playlist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (playlist.virtual) "Playlist virtuale" else "Playlist") + " · ${playlist.songs.size} brani",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Up to 5 of the playlist's covers scattered at random, like photos thrown on a table: the first fills the whole
 * square, the others lie on it with different sizes, places and tilts. Random from the playlist's id, so each playlist keeps its own layout; an empty one shows a music icon.
 */
@Composable
private fun PlaylistCover(playlist: Playlist, modifier: Modifier) {
    val covers = playlist.songs.map { it.thumbnailUrl }.distinct().take(5)
    BoxWithConstraints(modifier.clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (covers.isEmpty()) {
            Icon(painterResource(R.drawable.ic_queue_music), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            return@BoxWithConstraints
        }
        val random = Random(playlist.id.hashCode())
        covers.forEachIndexed { i, url ->
            val tilt = random.nextFloat() * 30f - 15f
            if (i == 0) {
                // Fills the whole square: 1.25 is enough to keep the corners covered at 15° of tilt.
                RemoteImage(listOf(url), Modifier.fillMaxSize().scale(1.25f).rotate(tilt))
                return@forEachIndexed
            }
            val size = 0.38f + random.nextFloat() * 0.22f
            val side = maxWidth * size
            RemoteImage(
                listOf(url),
                Modifier
                    .align(Alignment.TopStart)
                    .offset(maxWidth * ((1 - size) * random.nextFloat()), maxHeight * ((1 - size) * random.nextFloat()))
                    .size(side)
                    .rotate(tilt)
                    .shadow(4.dp, RoundedCornerShape(2.dp))
                    .clip(RoundedCornerShape(2.dp)),
            )
        }
    }
}

/**
 * Top of a playlist, mix or album page, like Spotify's: a big cover over its colour, the title,
 * then the page's own buttons on the left and shuffle and a round play button on the right.
 */
@Composable
fun ListHeader(
    cover: @Composable (Modifier) -> Unit,
    colorOf: String?,
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val background = MaterialTheme.colorScheme.background
    val color = coverColor(colorOf, background)
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(color, background))).padding(horizontal = 16.dp)) {
        IconButton(onClick = onBack, Modifier.offset(x = (-12).dp)) { Icon(painterResource(R.drawable.ic_arrow_back), "Indietro") }
        cover(Modifier.align(Alignment.CenterHorizontally).size(220.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 16.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            actions()
            Spacer(Modifier.weight(1f))
            onShuffle?.let { IconButton(onClick = it) { Icon(painterResource(R.drawable.ic_shuffle), "Casuale") } }
            onPlay?.let { PlayCircle(onClick = it) }
        }
    }
}

/** Spotify's round play button, in the accent colour. */
@Composable
fun PlayCircle(onClick: () -> Unit) =
    FilledIconButton(onClick = onClick, shape = CircleShape, modifier = Modifier.size(56.dp)) {
        Icon(painterResource(R.drawable.ic_play_arrow), "Riproduci", Modifier.size(32.dp))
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
    var menu by remember { mutableStateOf(false) }
    BackHandler(enabled = backEnabled, onBack = onBack)
    if (playlist == null) return // just deleted
    val songs = playlist.songs
    LaunchedEffect(id) { YouTube.prefetch(context, songs.take(2).map { it.id }) } // the first songs' audio, looked up ahead

    Surface(Modifier.fillMaxSize()) {
        LazyColumn {
            item {
                ListHeader(
                    cover = { PlaylistCover(playlist, it) },
                    colorOf = songs.firstOrNull()?.id,
                    title = playlist.name,
                    subtitle = "${songs.size} brani · " + if (playlist.virtual) "virtuale, in streaming" else "scaricata, anche offline",
                    onBack = onBack,
                    onPlay = { onPlay(songs, 0) }.takeIf { songs.isNotEmpty() },
                    // Shuffled here, not by the player, so songs added to the queue still play next.
                    onShuffle = { onPlay(songs.shuffled(), 0) }.takeIf { songs.isNotEmpty() },
                ) {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ic_more_vert), "Altre azioni") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Rinomina") }, onClick = { menu = false; renaming = true })
                            DropdownMenuItem(text = { Text("Elimina la playlist", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; confirmDelete = true })
                        }
                    }
                }
            }
            if (songs.isEmpty()) {
                item {
                    Text(
                        "Ancora vuota: aggiungi brani dal menu ⋮ → \"Aggiungi a playlist…\".",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            val removeEntry = listOf(MenuEntry("Rimuovi dalla playlist") { picked -> picked.forEach { Playlists.remove(context, id, it.id) } })
            itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    SongRow(s, onClick = { onPlay(songs, i) }, selectionExtra = removeEntry, trailing = { SongMenu(s, extra = removeEntry) })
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

    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_person), contentDescription = null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("Account", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
        Text(
            if (loggedIn) "Accesso effettuato con Google: la Home mostra i tuoi mix."
            else "Accedi per vedere i tuoi mix personali.\nConsiglio: usa un account Google secondario; i dati di accesso restano solo su questo telefono.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (loggedIn) {
            Button(onClick = {
                Account.logout(context)
                Home.clear()
            }, modifier = Modifier.padding(top = 24.dp)) { Text("Esci") }
        } else {
            Button(onClick = onLogin, modifier = Modifier.padding(top = 24.dp)) { Text("Accedi") }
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
    var newMenu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf<Boolean?>(null) } // which kind is being created: virtual or not
    var filter by rememberSaveable { mutableIntStateOf(PLAYLISTS) }
    // Worked out from downloads and playlists each time rather than stored, so it can never drift from them.
    val inPlaylists = playlists.filter { !it.virtual }.flatMap { it.songs }.map { it.id }.toSet()
    val shown = if (filter == DOWNLOADED) songs else songs.filter { it.id !in inPlaylists }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("La tua libreria", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                Box {
                    IconButton(onClick = { newMenu = true }) { Icon(painterResource(R.drawable.ic_add), "Nuova playlist") }
                    DropdownMenu(expanded = newMenu, onDismissRequest = { newMenu = false }) {
                        DropdownMenuItem(text = { Text("Playlist (scaricata, anche offline)") }, onClick = { newMenu = false; creating = false })
                        DropdownMenuItem(text = { Text("Playlist virtuale (in streaming)") }, onClick = { newMenu = false; creating = true })
                    }
                }
            }
            // Spotify's pills: the chosen one is filled with the accent colour.
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(PLAYLISTS to "Playlist", DOWNLOADED to "Scaricati (${songs.size})", NOT_IN_PLAYLIST to "Non in playlist").forEach { (f, label) ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(label) },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
            error?.let {
                Text("Download non riuscito: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
            }
            if (progress.isNotEmpty()) {
                Text("In download: ${progress.size} brani", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
                LinearProgressIndicator(progress = { progress.values.average().toFloat() }, modifier = Modifier.fillMaxWidth())
            }
            val empty = when {
                filter == PLAYLISTS && playlists.isEmpty() -> "Nessuna playlist. Creane una con +."
                filter == PLAYLISTS -> null
                songs.isEmpty() && progress.isEmpty() -> "Nessun brano scaricato. Usa \"Scarica\" nel menu ⋮ di un brano o in un mix."
                shown.isEmpty() && filter == NOT_IN_PLAYLIST -> "Tutti i brani scaricati sono in una playlist."
                else -> null
            }
            empty?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp)) }
        }
        if (filter == PLAYLISTS) {
            items(playlists, key = { "p-${it.id}" }) { PlaylistRow(it, onClick = { onOpenPlaylist(it) }) }
        } else {
            itemsIndexed(shown, key = { _, s -> s.id }) { i, s ->
                SongRow(s, onClick = { onPlay(shown, i) }, trailing = { SongMenu(s) })
            }
        }
    }
    creating?.let { virtual ->
        NameDialog(
            if (virtual) "Nuova playlist virtuale" else "Nuova playlist",
            onConfirm = { onOpenPlaylist(Playlists.create(context, it, virtual)) },
            onDismiss = { creating = null },
        )
    }
}

private const val PLAYLISTS = 0
private const val DOWNLOADED = 1
private const val NOT_IN_PLAYLIST = 2
