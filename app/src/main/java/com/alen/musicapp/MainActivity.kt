package com.alen.musicapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.annotation.DrawableRes
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import com.alen.musicapp.ui.theme.Music_appTheme
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Downloads.load(applicationContext)
        // Asks once; when already granted it answers at once without showing anything.
        val audio = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) Downloads.reload(applicationContext)
        }.launch(audio)
        Account.load(applicationContext)
        History.load(applicationContext)
        Playlists.load(applicationContext)
        Home.refresh(applicationContext, lifecycleScope) // ready in Search even if the app opens on the Library
        // Light status-bar icons always: the app is dark even when the phone is in light mode.
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            Music_appTheme {
                var mixOf by remember { mutableStateOf<MixRef?>(null) }
                // Artists opened one from another (similar artists); Back returns to the previous one.
                var artists by remember { mutableStateOf(listOf<Artist>()) }
                // Each page keeps its own open playlist: normal ones in the Library, virtual ones in Search.
                var libraryPlaylist by remember { mutableStateOf<String?>(null) }
                var searchPlaylist by remember { mutableStateOf<String?>(null) }
                var playerOpen by remember { mutableStateOf(false) }
                var loggingIn by remember { mutableStateOf(false) }
                var accountOpen by remember { mutableStateOf(false) }
                val pager = rememberPagerState(initialPage = HOME_PAGE) { 3 }
                val scope = rememberCoroutineScope()
                // Mixes and artists open on top of whichever page is showing; the bottom bar closes them.
                fun openMix(mix: MixRef) {
                    mixOf = mix
                    playerOpen = false // the player's ⋮ menu can open a mix, which would stay hidden behind it
                }
                // Their albums then open as mixes on top of the artist.
                fun openArtist(artist: Artist) {
                    if (artists.lastOrNull() != artist) artists = artists + artist
                    mixOf = null
                    playerOpen = false
                }
                val actions = remember {
                    SongActions(playNext = ::playNext, addToQueue = ::addToQueue, openMix = { openMix(MixRef.of(it)) }, openArtist = ::openArtist)
                }
                // Downloads that only Android may delete: its "allow deleting?" dialog, then the answer back.
                val deleteRequest by Downloads.deleteRequest.collectAsState()
                val deleteDialog = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
                    Downloads.deleteAnswered(applicationContext, it.resultCode == RESULT_OK)
                }
                LaunchedEffect(deleteRequest) {
                    deleteRequest?.let { deleteDialog.launch(IntentSenderRequest.Builder(it.sender).build()) }
                }
                val nowPlaying = controller?.let { rememberPlayerUi(it).videoId }
                val selection = remember { Selection() }
                // A selection belongs to the page it was made on.
                LaunchedEffect(pager.currentPage) { selection.clear() }
                CompositionLocalProvider(
                    LocalSongActions provides actions,
                    LocalNowPlaying provides nowPlaying,
                    LocalSelection provides selection,
                ) {
                    Box {
                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            bottomBar = {
                                Column {
                                    controller?.let { MiniPlayer(it, onOpen = { playerOpen = true }) }
                                    NavigationBar(containerColor = MaterialTheme.colorScheme.background) {
                                        listOf(
                                            Triple("Home", R.drawable.ic_home, HOME_PAGE),
                                            Triple("Cerca", R.drawable.ic_search, SEARCH_PAGE),
                                            Triple("Libreria", R.drawable.ic_library, LIBRARY_PAGE),
                                        ).forEach { (label, icon, page) ->
                                            NavigationBarItem(
                                                selected = pager.currentPage == page,
                                                onClick = {
                                                    artists = emptyList()
                                                    mixOf = null
                                                    accountOpen = false
                                                    scope.launch { pager.scrollToPage(page) }
                                                },
                                                icon = { Icon(painterResource(icon), contentDescription = null) },
                                                label = { Text(label) },
                                                colors = NavigationBarItemDefaults.colors(
                                                    indicatorColor = Color.Transparent,
                                                    selectedIconColor = MaterialTheme.colorScheme.onBackground,
                                                    selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                ),
                                            )
                                        }
                                    }
                                }
                            },
                        ) { innerPadding ->
                            Column(Modifier.padding(innerPadding)) {
                                if (selection.active) SelectionBar(selection)
                                Box(Modifier.weight(1f)) {
                                    // All three pages stay composed, so search results survive going to another page and back.
                                    // No swiping between pages: the Home's rows scroll sideways.
                                    HorizontalPager(pager, beyondViewportPageCount = 2, userScrollEnabled = false) { page ->
                                    when (page) {
                                        HOME_PAGE -> HomeScreen(onPlay = ::playWithMix, onOpenMix = ::openMix, onOpenAccount = { accountOpen = true })
                                        LIBRARY_PAGE -> Box {
                                            LibraryScreen(onPlay = ::play, onOpenPlaylist = { libraryPlaylist = it.id })
                                            libraryPlaylist?.let {
                                                PlaylistScreen(it, onBack = { libraryPlaylist = null }, onPlay = ::play, backEnabled = pager.currentPage == LIBRARY_PAGE)
                                            }
                                        }
                                        else -> Box {
                                            SearchScreen(
                                                onPlay = ::playWithMix,
                                                onOpenPlaylist = {
                                                    searchPlaylist = it.id
                                                    mixOf = null
                                                },
                                            )
                                            searchPlaylist?.let {
                                                PlaylistScreen(it, onBack = { searchPlaylist = null }, onPlay = ::play, backEnabled = pager.currentPage == SEARCH_PAGE)
                                            }
                                        }
                                    }
                                    }
                                    artists.lastOrNull()?.let {
                                        ArtistScreen(it, onBack = { artists = artists.dropLast(1) }, onPlay = ::play, onOpenMix = { mix -> mixOf = mix }, backEnabled = true)
                                    }
                                    mixOf?.let { MixScreen(it, onBack = { mixOf = null }, onPlay = ::play, backEnabled = true) }
                                    if (accountOpen) {
                                        BackHandler { accountOpen = false }
                                        Surface(Modifier.fillMaxSize()) {
                                            Column {
                                                TextButton(onClick = { accountOpen = false }, Modifier.padding(horizontal = 16.dp)) { IconLabel(R.drawable.ic_arrow_back, "Indietro") }
                                                AccountScreen(onLogin = { loggingIn = true })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // After the pages in the tree, so back clears the selection before closing a mix or playlist.
                        BackHandler(enabled = selection.active) { selection.clear() }
                        controller?.takeIf { playerOpen }?.let { PlayerScreen(it, onClose = { playerOpen = false }) }
                        // Above the pager: swiping inside Google's page must not turn the page.
                        if (loggingIn) {
                            Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                                LoginScreen(
                                    onDone = {
                                        loggingIn = false
                                        Home.refresh(applicationContext, lifecycleScope)
                                    },
                                    onCancel = { loggingIn = false },
                                )
                            }
                        }
                        Splash() // last, so it covers everything while it shows
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        controllerFuture = future
        // onStop cancels the future when the app is left before it connects; get() would then crash.
        future.addListener({ if (!future.isCancelled) controller = future.get() }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        super.onStop()
    }

    // One copy of each song in the queue (mixes sometimes repeat one), starting from the one tapped.
    private fun play(songs: List<Song>, index: Int) {
        val unique = songs.distinctBy { it.id }
        val start = unique.indexOfFirst { it.id == songs[index].id }
        controller?.run {
            shuffleModeEnabled = false // see enqueue: shuffling is done on the list, never by the player
            setMediaItems(unique.map { it.toMediaItem() }, start, 0)
            Shuffle.newList(this)
            prepare()
            play()
        }
    }

    // The queue is the player's numbered list of items; "next" means right after the one playing.
    // Several songs keep the order they were picked in: for "next" each goes right after the current
    // one, so they are inserted last first.
    private fun playNext(songs: List<Song>) = queueSongs(songs, next = true)

    private fun addToQueue(songs: List<Song>) = queueSongs(songs, next = false)

    private fun queueSongs(songs: List<Song>, next: Boolean) {
        val player = controller ?: return
        val todo = songs.distinctBy { it.id }.filter { it.id != player.currentMediaItem?.mediaId }
        if (todo.isEmpty()) {
            Toast.makeText(this, "È già in riproduzione", Toast.LENGTH_SHORT).show()
            return
        }
        if (player.mediaItemCount == 0) {
            play(todo, 0) // an empty queue would just sit there
        } else {
            (if (next) todo.asReversed() else todo).forEach { enqueue(player, it, next) }
        }
        val what = if (todo.size == 1) todo[0].title else "${todo.size} brani"
        Toast.makeText(this, if (next) "Riproduco dopo: $what" else "In coda: $what", Toast.LENGTH_SHORT).show()
    }

    // Like Spotify: "next" goes right after the current song; "queue" goes after the songs already
    // added by hand, so they play in the order they were added, before the rest of the mix.
    private fun enqueue(player: Player, song: Song, next: Boolean) {
        // A song is in the queue once: queuing it again moves it instead of adding a copy.
        // Backwards, so removing one doesn't shift the positions still to check.
        for (i in player.mediaItemCount - 1 downTo 0) {
            if (player.getMediaItemAt(i).mediaId == song.id) player.removeMediaItem(i)
        }
        var at = player.currentMediaItemIndex + 1
        if (!next) while (at < player.mediaItemCount && player.getMediaItemAt(at).isQueued) at++
        // List order is play order: "Casuale" shuffles the list itself, so queued songs still come next.
        player.addMediaItem(at, song.toMediaItem(queued = true))
    }

    // Starts the song right away, then queues its mix behind it once loaded (~5 s).
    private fun playWithMix(song: Song) {
        play(listOf(song), 0)
        lifecycleScope.launch {
            val mix = runCatching { withContext(Dispatchers.IO) { YouTube.mix(applicationContext, MixRef.of(song)) } }.getOrNull() ?: return@launch
            val player = controller ?: return@launch
            // Skip if another song was picked meanwhile; the mix starts with the song itself.
            if (player.mediaItemCount == 1 && player.currentMediaItem?.mediaId == song.id) {
                player.addMediaItems(mix.distinctBy { it.id }.filter { it.id != song.id }.map { it.toMediaItem() })
                Shuffle.newList(player)
            }
        }
    }
}

private const val HOME_PAGE = 0
private const val SEARCH_PAGE = 1
private const val LIBRARY_PAGE = 2

private data class PlayerUi(
    val videoId: String?,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val loading: Boolean,
    val error: String?,
    val durationMs: Long,
    val channelId: String?,
) {
    val status get() = when {
        error != null -> "Errore: $error"
        loading -> "Caricamento…"
        else -> artist
    }

    companion object {
        fun from(player: Player) = PlayerUi(
            videoId = player.currentMediaItem?.mediaId,
            title = player.mediaMetadata.title?.toString().orEmpty(),
            artist = player.mediaMetadata.artist?.toString().orEmpty(),
            isPlaying = player.isPlaying,
            loading = player.playbackState == Player.STATE_BUFFERING,
            error = player.playerError?.let { it.cause?.cause?.message ?: it.message },
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            channelId = player.currentMediaItem?.channelId,
        )
    }
}

@Composable
private fun rememberPlayerUi(player: Player): PlayerUi {
    var ui by remember(player) { mutableStateOf(PlayerUi.from(player)) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                ui = PlayerUi.from(player)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return ui
}

@Composable
fun MiniPlayer(player: Player, onOpen: () -> Unit) {
    val ui = rememberPlayerUi(player)
    if (ui.videoId == null) return

    var progress by remember { mutableStateOf(0f) }
    LaunchedEffect(player) {
        while (true) {
            progress = if (player.duration > 0) player.currentPosition.toFloat() / player.duration else 0f
            delay(1000)
        }
    }
    // A card in the cover's colour, like Spotify's; the bottom bar below it handles the system insets.
    Surface(
        color = coverColor(ui.videoId, MaterialTheme.colorScheme.surfaceVariant).darker(),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RemoteImage(listOf("https://i.ytimg.com/vi/${ui.videoId}/mqdefault.jpg"), Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)))
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(ui.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    ui.status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ui.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PlayerButtons(player, ui)
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(2.dp),
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.2f),
            drawStopIndicator = {},
        )
        }
    }
}

@Composable
fun PlayerScreen(player: Player, onClose: () -> Unit) {
    val ui = rememberPlayerUi(player)
    val context = LocalContext.current
    val actions = LocalSongActions.current
    BackHandler(onBack = onClose)
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var queueOpen by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            delay(500)
        }
    }
    val duration = ui.durationMs.toFloat()
    val shown = dragging ?: position.toFloat().coerceIn(0f, duration)

    val background = MaterialTheme.colorScheme.background
    val cover = coverColor(ui.videoId, background)
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.background(Brush.verticalGradient(listOf(cover, background))).systemBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_keyboard_arrow_down), "Chiudi il player") }
                Spacer(Modifier.weight(1f))
                player.currentMediaItem?.let { SongMenu(it.toSong()) }
            }
            Spacer(Modifier.weight(1f))
            ui.videoId?.let { id ->
                // Square crop of the video frame, like an album cover; maxres is missing on some videos.
                RemoteImage(
                    listOf("https://i.ytimg.com/vi/$id/maxresdefault.jpg", "https://i.ytimg.com/vi/$id/hqdefault.jpg"),
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)),
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(ui.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
            // The artist's name opens their page, once the player shows it (not while loading or on errors).
            val artistChannel = ui.channelId?.takeIf { ui.status == ui.artist }
            Text(
                ui.status,
                style = MaterialTheme.typography.bodyLarge,
                color = if (ui.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable(enabled = artistChannel != null) {
                    artistChannel?.let { actions.openArtist(Artist(it, ui.artist)) }
                },
            )
            Spacer(Modifier.height(16.dp))
            Slider(
                value = shown,
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { player.seekTo(it.toLong()) }
                    dragging = null
                },
                valueRange = 0f..duration.coerceAtLeast(1f),
                enabled = duration > 0,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration((shown / 1000).toInt()), style = MaterialTheme.typography.bodySmall)
                Text(formatDuration((duration / 1000).toInt()), style = MaterialTheme.typography.bodySmall)
            }
            // Spotify layout: shuffle on the left, queue on the right of the play controls.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                // Like Spotify: the icon turns the accent colour while on.
                IconToggleButton(
                    checked = Shuffle.on,
                    onCheckedChange = {
                        Shuffle.set(player, it)
                        Toast.makeText(context, if (it) "Casuale attivato" else "Casuale disattivato", Toast.LENGTH_SHORT).show()
                    },
                    colors = IconButtonDefaults.iconToggleButtonColors(checkedContentColor = MaterialTheme.colorScheme.primary),
                ) { Icon(painterResource(R.drawable.ic_shuffle), "Casuale") }
                PlayerButtons(player, ui, big = true)
                IconButton(onClick = { queueOpen = true }) { Icon(painterResource(R.drawable.ic_queue_music), "Coda") }
            }
            Spacer(Modifier.weight(1f))
        }
    }
    if (queueOpen) QueueScreen(player, onClose = { queueOpen = false })
}

/** Spotify-like shuffle, done on the list itself (see enqueue): on mixes up the songs after the current one, off puts them back. */
object Shuffle {
    var on by mutableStateOf(false)
        private set
    private var order: List<String> = emptyList() // song ids as they were before shuffling

    fun set(player: Player, enabled: Boolean) {
        on = enabled
        if (enabled) shuffle(player) else reorderUpcoming(player) { rest ->
            rest.sortedBy { order.indexOf(it.mediaId).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
        }
    }

    /** A list just loaded starts shuffled while shuffle is on. */
    fun newList(player: Player) {
        if (on) shuffle(player)
    }

    private fun shuffle(player: Player) {
        order = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        reorderUpcoming(player) { it.shuffled() }
    }
}

// Same rule as "Casuale": only the songs after the current one move, and songs queued by hand stay first.
private fun reorderUpcoming(player: Player, arrange: (List<MediaItem>) -> List<MediaItem>) {
    var from = player.currentMediaItemIndex + 1
    while (from < player.mediaItemCount && player.getMediaItemAt(from).isQueued) from++
    val rest = (from until player.mediaItemCount).map { player.getMediaItemAt(it) }
    if (rest.size < 2) return
    player.removeMediaItems(from, player.mediaItemCount)
    player.addMediaItems(arrange(rest))
}

@Composable
fun QueueScreen(player: Player, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    // The list is read straight from the player, which Compose doesn't watch: bumping this on every
    // player event (move, remove, next song) is what makes the list redraw.
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                version++
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    // The song playing and what comes after it; songs already heard are left out.
    val upcoming = remember(version) {
        (player.currentMediaItemIndex until player.mediaItemCount).map { it to player.getMediaItemAt(it) }
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().padding(horizontal = 16.dp)) {
            TextButton(onClick = onClose) { IconLabel(R.drawable.ic_arrow_back, "Torna al player") }
            Text("Coda · ${upcoming.size - 1} brani dopo questo", style = MaterialTheme.typography.titleMedium)
            LazyColumn {
                itemsIndexed(upcoming, key = { _, (i, item) -> "$i-${item.mediaId}" }) { pos, (i, item) ->
                    val song = item.toSong()
                    SongRow(song, onClick = { player.seekTo(i, 0) }, selectable = false, trailing = {
                        if (pos > 0) { // the song playing stays put
                            SmallAction(R.drawable.ic_arrow_upward, "Sposta su", enabled = pos > 1) { player.moveMediaItem(i, i - 1) }
                            SmallAction(R.drawable.ic_arrow_downward, "Sposta giù", enabled = i < player.mediaItemCount - 1) { player.moveMediaItem(i, i + 1) }
                        }
                        // "Togli dalla coda" lives in the menu: a third button beside it left the title too little room.
                        SongMenu(song, extra = if (pos > 0) listOf(MenuEntry("Togli dalla coda") { player.removeMediaItem(i) }) else emptyList())
                    })
                }
            }
        }
    }
}

// Narrower than an IconButton (40 dp instead of 48), so they fit beside a song title.
@Composable
private fun SmallAction(@DrawableRes icon: Int, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(painterResource(icon), description, Modifier.size(20.dp))
    }
}

/** An icon and a label side by side, for inside a TextButton. */
@Composable
fun IconLabel(@DrawableRes icon: Int, label: String) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
    Text(label)
}

// big: the full-screen player, where play/pause sits in a filled circle like Spotify's.
@Composable
private fun PlayerButtons(player: Player, ui: PlayerUi, big: Boolean = false) {
    val side = if (big) 36.dp else 24.dp
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { player.seekToPrevious() }, Modifier.size(side + 16.dp)) {
            Icon(painterResource(R.drawable.ic_skip_previous), "Precedente", Modifier.size(side))
        }
        val playPause: @Composable () -> Unit = {
            Icon(
                painterResource(if (ui.isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow),
                if (ui.isPlaying) "Pausa" else "Riproduci",
                Modifier.size(side),
            )
        }
        val toggle = {
            if (ui.error != null) player.prepare()
            if (player.isPlaying) player.pause() else player.play()
        }
        if (big) FilledIconButton(onClick = toggle, Modifier.padding(horizontal = 16.dp).size(72.dp), content = playPause)
        else IconButton(onClick = toggle, content = playPause)
        IconButton(onClick = { player.seekToNext() }, Modifier.size(side + 16.dp)) {
            Icon(painterResource(R.drawable.ic_skip_next), "Successivo", Modifier.size(side))
        }
    }
}

@Composable
fun SearchScreen(onPlay: (Song) -> Unit, onOpenPlaylist: (Playlist) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var artists by remember { mutableStateOf<List<Artist>>(emptyList()) }
    val actions = LocalSongActions.current
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focusManager = LocalFocusManager.current
    val playlists by Playlists.all.collectAsState()
    var creatingPlaylist by remember { mutableStateOf(false) }
    // While typing, suggestions take the place of the results; searching hides them.
    var typing by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(query, typing) {
        if (!typing || query.isBlank()) return@LaunchedEffect
        delay(250) // a new letter within this time restarts the wait, so fast typing asks only once
        suggestions = runCatching { withContext(Dispatchers.IO) { YouTubeMusic.suggestions(context, query.trim()) } }.getOrDefault(suggestions)
    }

    fun search() {
        focusManager.clearFocus() // hides the keyboard
        typing = false
        if (query.isBlank() || loading) return
        loading = true
        error = null
        scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { YouTube.search(context, query.trim()) }
                // The box may have been cleared while the search was running.
                if (query.isNotBlank()) {
                    results = found.songs
                    artists = found.artists
                }
            } catch (e: Exception) {
                if (query.isNotBlank()) error = (e.message ?: e.toString()).take(300)
            } finally {
                loading = false
            }
        }
    }

    Column(
        modifier.fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } } // tap on empty space closes the keyboard
            .padding(horizontal = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    typing = true
                    if (it.isBlank()) {
                        suggestions = emptyList()
                        results = emptyList()
                        artists = emptyList()
                        error = null
                    }
                },
                label = { Text("Cerca una canzone") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { search() }, enabled = !loading, modifier = Modifier.padding(start = 8.dp)) {
                Text("Cerca")
            }
        }
        when {
            loading && query.isNotBlank() -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
            error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
        }
        LazyColumn {
            if (query.isBlank()) {
                // Empty box: the streaming playlists (recent songs and mixes are on the Home).
                playlistSection("Playlist virtuali", playlists.filter { it.virtual }, onNew = { creatingPlaylist = true }, onOpen = {
                    focusManager.clearFocus()
                    onOpenPlaylist(it)
                })
            } else if (typing && suggestions.isNotEmpty()) {
                items(suggestions) { suggestion ->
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
            } else {
                items(artists, key = { it.channelId }) { artist ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            focusManager.clearFocus()
                            actions.openArtist(artist)
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Round, like artist pictures in music apps; same width as a song's thumbnail.
                        Box(Modifier.size(96.dp, 54.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(54.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_person), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(artist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Artista", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(results, key = { it.id }) { song ->
                    SongRow(
                        song,
                        onClick = {
                            focusManager.clearFocus()
                            onPlay(song)
                        },
                        trailing = {
                            DownloadButton(song)
                            SongMenu(song)
                        },
                    )
                }
            }
        }
    }
    if (creatingPlaylist) {
        NameDialog(
            "Nuova playlist virtuale",
            onConfirm = { onOpenPlaylist(Playlists.create(context, it, virtual = true)) },
            onDismiss = { creatingPlaylist = false },
        )
    }
}

// Rows of a YouTube Music page, each a title and its cards. The same card can be in two rows, so keys use positions.
fun LazyListScope.shelfItems(shelves: List<Shelf>, onOpenMix: (MixRef) -> Unit, onOpenArtist: (Artist) -> Unit) {
    shelves.forEachIndexed { s, shelf ->
        item(key = "shelf-$s") {
            Text(shelf.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
        }
        itemsIndexed(shelf.items, key = { i, _ -> "shelf-$s-$i" }) { _, item ->
            MixRow(item.ref, subtitle = item.subtitle, onClick = { item.artist?.let(onOpenArtist) ?: onOpenMix(item.ref) })
        }
    }
}

@Composable
fun MixRow(mix: MixRef, onClick: () -> Unit, subtitle: String? = null) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RemoteImage(listOfNotNull(mix.thumbnailUrl), Modifier.size(96.dp, 54.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(mix.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun MixScreen(mix: MixRef, onBack: () -> Unit, onPlay: (List<Song>, Int) -> Unit, backEnabled: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    var songs by remember(mix) { mutableStateOf<List<Song>?>(null) }
    var error by remember(mix) { mutableStateOf<String?>(null) }
    BackHandler(enabled = backEnabled, onBack = onBack)
    LaunchedEffect(mix) {
        try {
            songs = withContext(Dispatchers.IO) { YouTube.mix(context, mix) }
        } catch (e: Exception) {
            error = (e.message ?: e.toString()).take(300)
        }
    }

    // Surface is opaque and takes the touches, so the search underneath is hidden and inert.
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            TextButton(onClick = onBack) { IconLabel(R.drawable.ic_arrow_back, "Indietro") }
            // Body, not title: a mix's or album's name is song data, so it stays out of the graffiti font.
            Text(mix.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
                songs == null -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
                else -> {
                    val list = songs!!
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${list.size} brani · tocca un brano per ascoltare da lì", // also used for albums
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        TextButton(onClick = { Downloads.enqueue(context, list) }) { IconLabel(R.drawable.ic_download, "Scarica tutto") }
                    }
                    LazyColumn {
                        // Mixes can repeat a song, so the key includes the position.
                        itemsIndexed(list, key = { i, s -> "$i-${s.id}" }) { i, s ->
                            SongRow(s, onClick = { onPlay(list, i) }, trailing = {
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

@SuppressLint("SetJavaScriptEnabled") // Google's sign-in page needs JavaScript
@Composable
fun LoginScreen(onDone: () -> Unit, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    Column {
        TextButton(onClick = onCancel) { IconLabel(R.drawable.ic_close, "Annulla") }
        AndroidView(
            modifier = Modifier.weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // Google refuses sign-in from pages it recognizes as an in-app WebView by these user-agent markers.
                    settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\S+ "), "")
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            if (Uri.parse(url).host.orEmpty().endsWith("youtube.com") && Account.saveFromWebView(ctx)) onDone()
                        }
                    }
                    loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F")
                }
            },
        )
    }
}

@Composable
fun DownloadButton(song: Song) {
    val context = LocalContext.current.applicationContext
    val songs by Downloads.songs.collectAsState()
    val progress by Downloads.progress.collectAsState()
    val p = progress[song.id]
    when {
        // All three take an IconButton's 48 dp, so the row doesn't shift when a download starts or ends.
        songs.any { it.id == song.id } -> Icon(painterResource(R.drawable.ic_download_done), "Scaricato", Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
        p != null -> CircularProgressIndicator(progress = { p }, strokeWidth = 3.dp, modifier = Modifier.padding(12.dp).size(24.dp))
        else -> IconButton(onClick = { Downloads.enqueue(context, listOf(song)) }) { Icon(painterResource(R.drawable.ic_download), "Scarica") }
    }
}

@Composable
fun SongRow(
    song: Song,
    onClick: (() -> Unit)? = null,
    selectable: Boolean = true,
    selectionExtra: List<MenuEntry> = emptyList(),
    trailing: (@Composable () -> Unit)? = null,
) {
    val selection = LocalSelection.current
    val selected = selectable && selection.isSelected(song)
    Row(
        Modifier.fillMaxWidth()
            // Long press starts selecting; while selecting, a tap adds or removes instead of playing.
            .combinedClickable(
                onClick = { if (selection.active && selectable) selection.toggle(song) else onClick?.invoke() },
                onLongClick = if (selectable) { { selection.start(song, selectionExtra) } } else null,
            )
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val playing = LocalNowPlaying.current == song.id
        Thumbnail(song.thumbnailUrl)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                song.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (playing) MaterialTheme.colorScheme.primary else Color.Unspecified,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (playing) "▶ In riproduzione"
                else listOf(song.artist, formatDuration(song.durationSeconds)).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // While selecting, actions live in the bar on top; per-row menus would compete with it.
        if (selected) Icon(painterResource(R.drawable.ic_check), "Selezionato", Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
        else if (!selection.active || !selectable) trailing?.invoke()
    }
}

@Composable
fun Thumbnail(url: String) = RemoteImage(listOf(url), Modifier.size(96.dp, 54.dp))

// Shows the first of the urls that loads; Coil keeps them in memory and on disk, so scrolling back doesn't re-download.
@Composable
fun RemoteImage(urls: List<String>, modifier: Modifier = Modifier) {
    var tried by remember(urls) { mutableIntStateOf(0) }
    AsyncImage(
        model = urls.getOrNull(tried),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        onError = { if (tried < urls.lastIndex) tried++ },
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
    )
}
