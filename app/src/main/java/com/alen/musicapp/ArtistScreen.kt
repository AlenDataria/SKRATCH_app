package com.alen.musicapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An artist's albums and singles; a single is shown as its song, not as a one-song playlist. */
@Composable
fun ArtistScreen(artist: Artist, onBack: () -> Unit, onPlay: (List<Song>, Int) -> Unit, onOpenAlbum: (MixRef) -> Unit, backEnabled: Boolean) {
    var releases by remember(artist) { mutableStateOf<List<Release>?>(null) }
    var error by remember(artist) { mutableStateOf<String?>(null) }
    BackHandler(enabled = backEnabled, onBack = onBack)
    LaunchedEffect(artist) {
        try {
            releases = withContext(Dispatchers.IO) { YouTube.releases(artist.channelId) }
        } catch (e: Exception) {
            error = (e.message ?: e.toString()).take(300)
        }
    }
    // YouTube labels every release "Album"; one song is what makes it a single.
    val albums = releases.orEmpty().filter { it.songCount > 1 }.map {
        MixRef(it.title, it.listId, seedId = null, thumbnailUrl = "https://i.ytimg.com/vi/${it.firstSongId}/mqdefault.jpg") to it.songCount
    }
    val singles = releases.orEmpty().filter { it.songCount <= 1 }.map {
        Song(it.firstSongId, it.title, it.artist, null, "https://i.ytimg.com/vi/${it.firstSongId}/mqdefault.jpg", artist.channelId)
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            TextButton(onClick = onBack) { IconLabel(R.drawable.ic_arrow_back, "Indietro") }
            Text(artist.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when {
                error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
                releases == null -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
                releases!!.isEmpty() -> Text(
                    "Nessun album o singolo su questo canale: forse è il canale di un'etichetta o di testi, non dell'artista.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
                else -> LazyColumn {
                    if (albums.isNotEmpty()) {
                        item { Section("Album") }
                        items(albums, key = { it.first.listId }) { (album, count) ->
                            MixRow(album, subtitle = "$count brani", onClick = { onOpenAlbum(album) })
                        }
                    }
                    if (singles.isNotEmpty()) {
                        item { Section("Singoli") }
                        // The same song can be several singles (e.g. a remastered one), so the key includes the position.
                        itemsIndexed(singles, key = { i, s -> "s$i-${s.id}" }) { i, s ->
                            SongRow(s, onClick = { onPlay(singles, i) }, trailing = {
                                DownloadButton(s)
                                SongMenu(s)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
