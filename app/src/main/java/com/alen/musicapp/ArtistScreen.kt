package com.alen.musicapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An artist's page from YouTube Music: picture, top songs, radio, then its rows (albums, singles, similar artists…). */
@Composable
fun ArtistScreen(artist: Artist, onBack: () -> Unit, onPlay: (List<Song>, Int) -> Unit, onOpenMix: (MixRef) -> Unit, backEnabled: Boolean) {
    val context = LocalContext.current.applicationContext
    val actions = LocalSongActions.current
    var page by remember(artist) { mutableStateOf<ArtistPage?>(null) }
    var error by remember(artist) { mutableStateOf<String?>(null) }
    BackHandler(enabled = backEnabled, onBack = onBack)
    LaunchedEffect(artist) {
        try {
            page = withContext(Dispatchers.IO) { YouTubeMusic.artist(context, artist.channelId) }
        } catch (e: Exception) {
            error = (e.message ?: e.toString()).take(300)
        }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            TextButton(onClick = onBack) { IconLabel(R.drawable.ic_arrow_back, "Indietro") }
            val p = page
            when {
                error != null -> {
                    Text(artist.name, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
                }
                p == null -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
                else -> LazyColumn {
                    item {
                        // YouTube Music's artist pictures are wide banners (540×225).
                        p.pictureUrl?.let { RemoteImage(listOf(it), Modifier.fillMaxWidth().aspectRatio(540f / 225f)) }
                        Text(
                            p.name.ifEmpty { artist.name },
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        if (p.listeners.isNotEmpty()) {
                            Text(p.listeners, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            if (p.topSongs.isNotEmpty()) Button(onClick = { onPlay(p.topSongs, 0) }) { Text("Riproduci") }
                            p.radio?.let { radio -> OutlinedButton(onClick = { onOpenMix(radio) }) { Text("Radio") } }
                        }
                        if (p.topSongs.isEmpty() && p.shelves.isEmpty()) {
                            Text(
                                "Questa pagina su YouTube Music è vuota: forse è il canale di un'etichetta o di testi, non dell'artista.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        }
                    }
                    if (p.topSongs.isNotEmpty()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                                Text("Brani più ascoltati", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                p.allSongs?.let { all -> TextButton(onClick = { onOpenMix(all) }) { Text("Tutti") } }
                            }
                        }
                        itemsIndexed(p.topSongs, key = { i, s -> "top-$i-${s.id}" }) { i, s ->
                            SongRow(s, onClick = { onPlay(p.topSongs, i) }, trailing = {
                                DownloadButton(s)
                                SongMenu(s)
                            })
                        }
                    }
                    shelfItems(p.shelves, onOpenMix = onOpenMix, onOpenArtist = actions.openArtist)
                }
            }
        }
    }
}
