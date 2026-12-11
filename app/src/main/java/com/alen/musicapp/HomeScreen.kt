package com.alen.musicapp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Calendar

/** What to listen to without searching: recent songs, then the rows of the YouTube Music home, each scrolling sideways. */
@Composable
fun HomeScreen(onPlay: (Song) -> Unit, onOpenMix: (MixRef) -> Unit, onOpenAccount: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val actions = LocalSongActions.current
    val loggedIn by Account.loggedIn.collectAsState()
    val shelves by Home.shelves.collectAsState()
    val loading by Home.loading.collectAsState()
    val error by Home.error.collectAsState()
    val history by History.songs.collectAsState()
    val dailyMixes by DailyMixes.mixes.collectAsState()
    val discover by DailyMixes.discover.collectAsState()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp)) {
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                Text(
                    when { hour < 13 -> "Buongiorno"; hour < 18 -> "Buon pomeriggio"; else -> "Buonasera" },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (loggedIn) TextButton(onClick = { Home.refresh(context, scope) }, enabled = !loading) { Text("Aggiorna") }
                IconButton(onClick = onOpenAccount) { Icon(painterResource(R.drawable.ic_person), "Account") }
            }
        }
        if (history.isNotEmpty()) {
            carousel("Ascoltati di recente") {
                items(history.take(20)) { song -> Cover(song.thumbnailUrl, song.title, song.artist) { onPlay(song) } }
            }
        }
        val madeForYou = listOfNotNull(discover) + dailyMixes
        if (madeForYou.isNotEmpty()) {
            carousel("Fatti per te") {
                items(madeForYou) { mix -> Cover(mix.ref.thumbnailUrl, mix.ref.title, mix.artists) { onOpenMix(mix.ref) } }
            }
        }
        item {
            val hint = when {
                !loggedIn -> "Accedi (icona in alto a destra) per vedere i mix per te."
                error != null -> "Errore: $error"
                shelves?.isEmpty() == true -> "Nessun mix trovato. Se dura, esci e rientra dall'Account."
                else -> null
            }
            if (loading) CircularProgressIndicator(Modifier.padding(16.dp))
            hint?.let {
                Text(
                    it,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (loggedIn) shelfCarousels(shelves.orEmpty(), onOpenMix, actions.openArtist)
    }
}

/** The rows of a YouTube Music page (home, artist), each scrolling sideways. */
fun LazyListScope.shelfCarousels(shelves: List<Shelf>, onOpenMix: (MixRef) -> Unit, onOpenArtist: (Artist) -> Unit) {
    shelves.forEach { shelf ->
        carousel(shelf.title) {
            items(shelf.items) { item ->
                Cover(item.ref.thumbnailUrl, item.ref.title, item.subtitle, round = item.artist != null) {
                    item.artist?.let(onOpenArtist) ?: onOpenMix(item.ref)
                }
            }
        }
    }
}

// A row title, then its covers side by side.
private fun LazyListScope.carousel(title: String, content: LazyListScope.() -> Unit) = item {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

// Square cover (round for artists) with two lines of text under it.
@Composable
private fun Cover(url: String?, title: String, subtitle: String, round: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.width(140.dp).clickable(onClick = onClick)) {
        RemoteImage(listOfNotNull(url), Modifier.size(140.dp).clip(if (round) CircleShape else RoundedCornerShape(6.dp)))
        Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
