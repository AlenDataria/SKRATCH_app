package com.alen.musicapp

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File

/** The last searches, newest first, shown in Search while the box is empty; kept in the app's private files. */
object RecentSearches {
    private const val MAX = 10
    private val _all = MutableStateFlow<List<String>>(emptyList())
    val all: StateFlow<List<String>> = _all.asStateFlow()
    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "recent_searches.json")

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val file = file(context)
        if (file.exists()) _all.value = JSONArray(file.readText()).let { a -> (0 until a.length()).map { a.getString(it) } }
    }

    // The same search again moves to the top instead of appearing twice.
    fun add(context: Context, query: String) = change(context) { (listOf(query) + it.filter { q -> !q.equals(query, ignoreCase = true) }).take(MAX) }

    fun remove(context: Context, query: String) = change(context) { it - query }

    @Synchronized
    private fun change(context: Context, edit: (List<String>) -> List<String>) {
        load(context)
        _all.value = edit(_all.value)
        file(context).writeText(JSONArray(_all.value).toString())
    }
}

/**
 * Spotify's search page: the box, suggestions while typing, YouTube Music's results (best match first),
 * and with nothing typed the mood and genre tiles to browse.
 */
@Composable
fun SearchScreen(onPlay: (Song) -> Unit, onOpenMix: (MixRef) -> Unit, onOpenGenre: (Genre) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val actions = LocalSongActions.current
    val focusManager = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<MusicSearch?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // While typing, suggestions take the place of the results; searching hides them.
    var typing by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { RecentSearches.load(context) } }
    // The user's artists, read again each time typing starts, so a song just heard counts.
    val myArtists by produceState(emptyList<Pair<String, Double>>(), typing) {
        value = runCatching { withContext(Dispatchers.IO) { Taste.artists(context) } }.getOrDefault(value)
    }
    val taste = myArtists.associate { (name, score) -> name.lowercase() to score }
    val recent by RecentSearches.all.collectAsState()
    LaunchedEffect(query, typing) {
        if (!typing || query.isBlank()) return@LaunchedEffect
        delay(250) // a new letter within this time restarts the wait, so fast typing asks only once
        suggestions = runCatching { withContext(Dispatchers.IO) { YouTubeMusic.suggestions(context, query.trim()) } }.getOrDefault(suggestions)
    }
    // Loaded once (the page stays alive); empty if it fails, and the page just shows no tiles.
    val genres by produceState(emptyList<Pair<String, List<Genre>>>()) {
        value = runCatching { withContext(Dispatchers.IO) { YouTubeMusic.genres(context) } }.getOrDefault(emptyList())
    }

    fun search() {
        focusManager.clearFocus() // hides the keyboard
        typing = false
        if (query.isBlank() || loading) return
        loading = true
        error = null
        scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { YouTubeMusic.search(context, query.trim()) }.personalized(taste)
                if (query.isNotBlank()) { // the box may have been cleared meanwhile
                    results = found
                    YouTube.prefetch(context, listOfNotNull(found.topSong?.id) + found.songs.take(2).map { it.id })
                    RecentSearches.add(context, query.trim())
                }
            } catch (e: Exception) {
                if (query.isNotBlank()) error = (e.message ?: e.toString()).take(300)
            } finally {
                loading = false
            }
        }
    }

    fun edit(text: String) {
        query = text
        typing = true
        if (text.isBlank()) {
            suggestions = emptyList()
            results = null
            error = null
        }
    }

    Column(
        modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } } // tap on empty space closes the keyboard
            .padding(horizontal = 16.dp)
    ) {
        Text("Cerca", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
        val dark = Color(0xFF121212)
        TextField(
            value = query,
            onValueChange = ::edit,
            placeholder = { Text("Cosa vuoi ascoltare?") },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
            trailingIcon = if (query.isEmpty()) null else { { IconButton(onClick = { edit("") }) { Icon(painterResource(R.drawable.ic_close), "Cancella") } } },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedTextColor = dark,
                unfocusedTextColor = dark,
                cursorColor = dark,
                focusedLeadingIconColor = dark,
                unfocusedLeadingIconColor = dark,
                focusedTrailingIconColor = dark,
                unfocusedTrailingIconColor = dark,
                focusedPlaceholderColor = Color.DarkGray,
                unfocusedPlaceholderColor = Color.DarkGray,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.fillMaxWidth(),
        )
        when {
            loading && query.isNotBlank() -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
            error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
        }
        LazyColumn {
            val r = results
            when {
                query.isBlank() -> {
                    if (recent.isNotEmpty()) {
                        item { SectionTitle("Ricerche recenti") }
                        items(recent, key = { "r-$it" }) { past ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    query = past
                                    search()
                                }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(past, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 16.dp))
                                IconButton(onClick = { RecentSearches.remove(context, past) }) {
                                    Icon(painterResource(R.drawable.ic_close), "Togli dalle ricerche recenti", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    genreTiles(genres, onOpenGenre)
                }
                typing && (suggestions.isNotEmpty() || myArtistsTyped(myArtists, query).isNotEmpty()) -> {
                    // The user's artists whose name starts like what is typed ("18" → 18K), before YouTube's suggestions.
                    items(myArtistsTyped(myArtists, query), key = { "a-$it" }) { name ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                query = name
                                search()
                            }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_person), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.padding(start = 16.dp)) {
                                Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Artista che ascolti", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    // Then YouTube's, those naming one of the user's artists first.
                    items(suggestions.sortedByDescending { s -> taste.keys.any { it in s.lowercase() } }) { suggestion ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                query = suggestion
                                search()
                            }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(suggestion, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp))
                        }
                    }
                }
                r != null -> {
                    if (r.topSong != null || r.top != null) {
                        item { SectionTitle("Risultato migliore") }
                        item {
                            val song = r.topSong
                            val top = r.top
                            if (song != null) TopResult(song.thumbnailUrl, song.title, "Brano · ${song.artist}", round = false) {
                                focusManager.clearFocus()
                                onPlay(song)
                            } else if (top != null) TopResult(top.ref.thumbnailUrl, top.ref.title, top.subtitle, round = top.artist != null) {
                                focusManager.clearFocus()
                                top.artist?.let(actions.openArtist) ?: onOpenMix(top.ref)
                            }
                        }
                    }
                    if (r.songs.isNotEmpty()) {
                        item { SectionTitle("Brani") }
                        items(r.songs, key = { "s-${it.id}" }) { song ->
                            SongRow(song, onClick = {
                                focusManager.clearFocus()
                                onPlay(song)
                            }, trailing = { SongMenu(song) })
                        }
                    }
                    if (r.others.isNotEmpty()) {
                        item { SectionTitle("Artisti, album e playlist") }
                        items(r.others) { item ->
                            ItemRow(item) {
                                focusManager.clearFocus()
                                item.artist?.let(actions.openArtist) ?: onOpenMix(item.ref)
                            }
                        }
                    }
                }
            }
        }
    }
}

// Up to 3 of the user's artists (best first) with a word of their name starting with what is typed.
private fun myArtistsTyped(artists: List<Pair<String, Double>>, typed: String): List<String> {
    val q = typed.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    return artists.map { it.first }.filter { name -> name.lowercase().let { it.startsWith(q) || it.split(' ').any { word -> word.startsWith(q) } } }.take(3)
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))

// Spotify's best-match card: a bigger picture (round for an artist), the name and what it is.
@Composable
private fun TopResult(picture: String?, title: String, subtitle: String, round: Boolean, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp)) {
            RemoteImage(listOfNotNull(picture), Modifier.size(96.dp).clip(if (round) CircleShape else RoundedCornerShape(4.dp)))
            Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// An artist, album or playlist in a list; artists have a round picture.
@Composable
private fun ItemRow(item: HomeItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RemoteImage(listOfNotNull(item.ref.thumbnailUrl), Modifier.size(48.dp).clip(if (item.artist != null) CircleShape else RoundedCornerShape(4.dp)))
        Column(Modifier.padding(start = 12.dp)) {
            Text(item.ref.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// "Sfoglia tutto": two tiles per row in each mood or genre's colour, like Spotify's.
private fun LazyListScope.genreTiles(groups: List<Pair<String, List<Genre>>>, onOpen: (Genre) -> Unit) {
    groups.forEach { (title, genres) ->
        item { SectionTitle(title) }
        items(genres.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                pair.forEach { genre ->
                    Box(
                        Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(6.dp))
                            .background(Color(genre.color).darker(0.7f))
                            .clickable { onOpen(genre) }
                            .padding(12.dp),
                    ) {
                        Text(genre.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** A mood or genre: its playlists, in rows that scroll sideways. */
@Composable
fun GenreScreen(genre: Genre, onBack: () -> Unit, onOpenMix: (MixRef) -> Unit) {
    val context = LocalContext.current.applicationContext
    val actions = LocalSongActions.current
    var shelves by remember(genre) { mutableStateOf<List<Shelf>?>(null) }
    var error by remember(genre) { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    LaunchedEffect(genre) {
        try {
            shelves = withContext(Dispatchers.IO) { YouTubeMusic.genre(context, genre) }
        } catch (e: Exception) {
            error = (e.message ?: e.toString()).take(300)
        }
    }
    Surface(Modifier.fillMaxSize()) {
        LazyColumn {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) {
                    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), "Indietro") }
                    Text(genre.title, style = MaterialTheme.typography.headlineSmall)
                }
                when {
                    error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                    shelves == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.padding(16.dp)) }
                }
            }
            shelfCarousels(shelves.orEmpty(), onOpenMix, actions.openArtist)
        }
    }
}
