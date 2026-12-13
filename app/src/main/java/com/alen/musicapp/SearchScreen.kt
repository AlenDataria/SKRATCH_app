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
import androidx.compose.ui.focus.onFocusChanged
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
import org.json.JSONObject
import java.io.File

/** Something tapped in the search results, shown again as a recent search: a song plays, an artist or album opens. */
class RecentPick(val song: Song?, val item: HomeItem?) {
    val key get() = song?.id ?: item?.artist?.channelId ?: item?.ref?.listId.orEmpty()
}

/** The last things picked in Search, newest first, shown when the empty box is tapped (like Spotify); kept in the app's files. */
object RecentSearches {
    private const val MAX = 10
    private val _all = MutableStateFlow<List<RecentPick>>(emptyList())
    val all: StateFlow<List<RecentPick>> = _all.asStateFlow()
    private var loaded = false

    private fun file(context: Context) = File(context.filesDir, "recent_picks.json")

    @Synchronized
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val file = file(context)
        if (!file.exists()) return
        val array = JSONArray(file.readText())
        _all.value = (0 until array.length()).map { array.getJSONObject(it) }.map { o ->
            o.optJSONObject("song")?.let { RecentPick(it.toSong(), null) } ?: run {
                fun text(key: String) = if (o.has(key) && !o.isNull(key)) o.getString(key) else null
                val title = o.getString("title")
                val ref = MixRef(title, o.getString("list"), text("seed"), text("cover"))
                RecentPick(null, HomeItem(ref, o.optString("subtitle"), text("artist")?.let { Artist(it, title) }))
            }
        }
    }

    // The same pick again moves to the top instead of appearing twice.
    fun add(context: Context, pick: RecentPick) = change(context) { (listOf(pick) + it.filter { p -> p.key != pick.key }).take(MAX) }

    fun remove(context: Context, pick: RecentPick) = change(context) { it.filter { p -> p.key != pick.key } }

    @Synchronized
    private fun change(context: Context, edit: (List<RecentPick>) -> List<RecentPick>) {
        load(context)
        _all.value = edit(_all.value)
        file(context).writeText(JSONArray(_all.value.map { p ->
            p.song?.let { JSONObject().put("song", it.toJson()) } ?: p.item!!.let { i ->
                // put(null) leaves the key out.
                JSONObject().put("title", i.ref.title).put("subtitle", i.subtitle).put("cover", i.ref.thumbnailUrl)
                    .put("list", i.ref.listId).put("seed", i.ref.seedId).put("artist", i.artist?.channelId)
            }
        }).toString())
    }
}

/**
 * Spotify's search page. While typing: the user's artists and a few text suggestions, then real results with
 * pictures, updated as the words change. The search key shows the full results (best match first). The empty box,
 * once tapped, shows the recent picks; untouched, the mood and genre tiles to browse.
 */
@Composable
fun SearchScreen(onPlay: (Song) -> Unit, onOpenMix: (MixRef) -> Unit, onOpenGenre: (Genre) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val actions = LocalSongActions.current
    val focusManager = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<MusicSearch?>(null) } // after the search key
    var live by remember { mutableStateOf<MusicSearch?>(null) } // while typing
    var submitted by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { RecentSearches.load(context) } }
    val recent by RecentSearches.all.collectAsState()
    // The user's artists, read again each time a search is submitted or edited, so a song just heard counts.
    val myArtists by produceState(emptyList<Pair<String, Double>>(), submitted) {
        value = runCatching { withContext(Dispatchers.IO) { Taste.artists(context) } }.getOrDefault(value)
    }
    val taste = myArtists.associate { (name, score) -> name.lowercase() to score }
    // While typing, after a short pause (a new letter restarts the wait): suggestions and live results together.
    LaunchedEffect(query, submitted) {
        if (submitted || query.isBlank()) return@LaunchedEffect
        delay(300)
        val typed = query.trim()
        launch { suggestions = runCatching { withContext(Dispatchers.IO) { YouTubeMusic.suggestions(context, typed) } }.getOrDefault(suggestions) }
        launch { runCatching { withContext(Dispatchers.IO) { YouTubeMusic.search(context, typed) } }.onSuccess { live = it.personalized(taste) } }
    }
    // Loaded once (the page stays alive); empty if it fails, and the page just shows no tiles.
    val genres by produceState(emptyList<Pair<String, List<Genre>>>()) {
        value = runCatching { withContext(Dispatchers.IO) { YouTubeMusic.genres(context) } }.getOrDefault(emptyList())
    }

    // A result tapped: it plays or opens, and joins the recent searches.
    fun pick(song: Song) {
        focusManager.clearFocus()
        RecentSearches.add(context, RecentPick(song, null))
        onPlay(song)
    }

    fun pick(item: HomeItem) {
        focusManager.clearFocus()
        RecentSearches.add(context, RecentPick(null, item))
        item.artist?.let(actions.openArtist) ?: onOpenMix(item.ref)
    }

    fun search() {
        focusManager.clearFocus() // hides the keyboard
        submitted = true
        if (query.isBlank() || loading) return
        loading = true
        error = null
        scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { YouTubeMusic.search(context, query.trim()) }.personalized(taste)
                if (query.isNotBlank()) { // the box may have been cleared meanwhile
                    results = found
                    YouTube.prefetch(context, listOfNotNull(found.topSong?.id) + found.songs.take(2).map { it.id })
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
        submitted = false
        if (text.isBlank()) {
            suggestions = emptyList()
            results = null
            live = null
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
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        )
        when {
            submitted && loading && query.isNotBlank() -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
            submitted && error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
        }
        LazyColumn {
            val r = results
            when {
                query.isBlank() && focused && recent.isNotEmpty() -> {
                    item { SectionTitle("Ricerche recenti") }
                    items(recent, key = { "r-${it.key}" }) { p ->
                        val remove: @Composable () -> Unit = {
                            IconButton(onClick = { RecentSearches.remove(context, p) }) {
                                Icon(painterResource(R.drawable.ic_close), "Togli dalle ricerche recenti", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        p.song?.let { SongRow(it, onClick = { pick(it) }, trailing = remove) }
                        p.item?.let { ItemRow(it, trailing = remove) { pick(it) } }
                    }
                }
                query.isBlank() -> genreTiles(genres, onOpenGenre)
                !submitted -> {
                    // The user's artists whose name starts like what is typed ("18" → 18K).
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
                    // A few of YouTube's text suggestions, those naming one of the user's artists first.
                    items(suggestions.sortedByDescending { s -> taste.keys.any { it in s.lowercase() } }.take(3)) { suggestion ->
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
                    // Then the results themselves, one list like Spotify's: best match, artists, songs, albums and playlists.
                    live?.let { l ->
                        val artists = l.others.filter { it.artist != null }
                        val rest = l.others.filter { it.artist == null }
                        l.topSong?.let { song -> item { SongRow(song, onClick = { pick(song) }, trailing = { SongMenu(song) }) } }
                        l.top?.let { top -> item { ItemRow(top) { pick(top) } } }
                        items(artists) { a -> ItemRow(a) { pick(a) } }
                        items(l.songs.filter { it.id != l.topSong?.id }) { song -> SongRow(song, onClick = { pick(song) }, trailing = { SongMenu(song) }) }
                        items(rest) { a -> ItemRow(a) { pick(a) } }
                    }
                }
                r != null -> {
                    if (r.topSong != null || r.top != null) {
                        item { SectionTitle("Risultato migliore") }
                        item {
                            val song = r.topSong
                            val top = r.top
                            if (song != null) TopResult(song.thumbnailUrl, song.title, "Brano · ${song.artist}", round = false) { pick(song) }
                            else if (top != null) TopResult(top.ref.thumbnailUrl, top.ref.title, top.subtitle, round = top.artist != null) { pick(top) }
                        }
                    }
                    if (r.songs.isNotEmpty()) {
                        item { SectionTitle("Brani") }
                        items(r.songs, key = { "s-${it.id}" }) { song -> SongRow(song, onClick = { pick(song) }, trailing = { SongMenu(song) }) }
                    }
                    if (r.others.isNotEmpty()) {
                        item { SectionTitle("Artisti, album e playlist") }
                        items(r.others) { item -> ItemRow(item) { pick(item) } }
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
private fun ItemRow(item: HomeItem, trailing: @Composable () -> Unit = {}, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RemoteImage(listOfNotNull(item.ref.thumbnailUrl), Modifier.size(48.dp).clip(if (item.artist != null) CircleShape else RoundedCornerShape(4.dp)))
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(item.ref.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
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
