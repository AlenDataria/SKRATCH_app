package com.alen.musicapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An artist's page from YouTube Music, laid out like Spotify's: picture with the name on it, popular songs, then rows. */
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
        val p = page
        LazyColumn {
            item {
                Box(Modifier.fillMaxWidth().aspectRatio(1.6f)) {
                    // YouTube Music's artist pictures are wide banners; cropped a little taller, like Spotify's.
                    p?.pictureUrl?.let { RemoteImage(listOf(it), Modifier.matchParentSize()) }
                    // Fades into the page at the bottom, so the name stays readable on any picture.
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))))
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)),
                    ) { Icon(painterResource(R.drawable.ic_arrow_back), "Indietro") }
                    Text(
                        p?.name?.ifEmpty { null } ?: artist.name,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                    )
                }
                when {
                    error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                    p == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.padding(16.dp)) }
                    else -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            p.listeners,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        p.radio?.let { radio -> OutlinedButton(onClick = { onOpenMix(radio) }, modifier = Modifier.padding(end = 12.dp)) { Text("Radio") } }
                        if (p.topSongs.isNotEmpty()) PlayCircle(onClick = { onPlay(p.topSongs, 0) })
                    }
                }
                if (p != null && p.topSongs.isEmpty() && p.shelves.isEmpty()) {
                    Text(
                        "Questa pagina su YouTube Music è vuota: forse è il canale di un'etichetta o di testi, non dell'artista.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            if (p != null && p.topSongs.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp)) {
                        Text("Popolari", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        p.allSongs?.let { all -> TextButton(onClick = { onOpenMix(all) }) { Text("Mostra tutti") } }
                    }
                }
                // Numbered, like Spotify's popular songs.
                itemsIndexed(p.topSongs, key = { i, s -> "top-$i-${s.id}" }) { i, s ->
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp))
                        SongRow(s, onClick = { onPlay(p.topSongs, i) }, trailing = { SongMenu(s) })
                    }
                }
            }
            if (p != null) shelfCarousels(p.shelves, onOpenMix, actions.openArtist)
        }
    }
}
