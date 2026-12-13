package com.alen.musicapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.unit.sp

/**
 * What to listen to without searching: the mixes made for the user, then the rows of the YouTube Music home, each
 * scrolling sideways. Pulling the page down reloads it, like a social feed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenMix: (MixRef) -> Unit, onOpenAccount: () -> Unit, onOpenHistory: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val actions = LocalSongActions.current
    val loggedIn by Account.loggedIn.collectAsState()
    val shelves by Home.shelves.collectAsState()
    val loading by Home.loading.collectAsState()
    val error by Home.error.collectAsState()
    val dailyMixes by DailyMixes.mixes.collectAsState()
    val discover by DailyMixes.discover.collectAsState()

    PullToRefreshBox(isRefreshing = loading, onRefresh = { Home.refresh(context, scope) }, modifier = Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp)) {
                // The logo (the tape) beside the name, as on the opening screen.
                Image(painterResource(R.drawable.skratch_logo), contentDescription = null, modifier = Modifier.height(40.dp).padding(end = 8.dp))
                SkratchName(36.sp, Modifier.weight(1f))
                IconButton(onClick = onOpenHistory) { Icon(painterResource(R.drawable.ic_history), "Cronologia") }
                IconButton(onClick = onOpenAccount) { Icon(painterResource(R.drawable.ic_person), "Account") }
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
            hint?.let {
                Text(
                    it,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (loggedIn) shelfCarousels(shelves.orEmpty().mixtapesBeforeAlbums(), onOpenMix, actions.openArtist)
    }
    }
}

// "Mixtape per te" goes just above "Album per te", wherever YouTube puts them.
fun List<Shelf>.mixtapesBeforeAlbums(): List<Shelf> {
    val mixtapes = indexOfFirst { it.title.startsWith("Mixtape", ignoreCase = true) }
    val albums = indexOfFirst { it.title.startsWith("Album per te", ignoreCase = true) }
    if (mixtapes < 0 || albums < 0 || mixtapes < albums) return this
    return toMutableList().apply { add(albums, removeAt(mixtapes)) }
}

/** The songs heard lately, newest first (what the Home's history icon opens). */
@Composable
fun HistoryScreen(onBack: () -> Unit, onPlay: (Song) -> Unit) {
    val history by History.songs.collectAsState()
    BackHandler(onBack = onBack)
    Surface(Modifier.fillMaxSize()) {
        LazyColumn {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), "Indietro") }
                    Text("Cronologia", style = MaterialTheme.typography.headlineSmall)
                }
                if (history.isEmpty()) {
                    Text("Ancora niente: qui compaiono i brani che ascolti.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                }
            }
            items(history, key = { it.id }) { song ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    SongRow(song, onClick = { onPlay(song) }, trailing = { SongMenu(song) })
                }
            }
        }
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
