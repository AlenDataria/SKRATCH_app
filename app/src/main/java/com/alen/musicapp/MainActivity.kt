package com.alen.musicapp

import android.annotation.SuppressLint
import android.content.ComponentName
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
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
        enableEdgeToEdge()
        setContent {
            Music_appTheme {
                var mixOf by remember { mutableStateOf<MixRef?>(null) }
                var playerOpen by remember { mutableStateOf(false) }
                var tab by rememberSaveable { mutableIntStateOf(0) }
                Box {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        bottomBar = { controller?.let { MiniPlayer(it, onOpen = { playerOpen = true }) } },
                    ) { innerPadding ->
                        Column(Modifier.padding(innerPadding)) {
                            PrimaryTabRow(selectedTabIndex = tab) {
                                Tab(tab == 0, onClick = { tab = 0; mixOf = null }, text = { Text("Cerca") })
                                Tab(tab == 1, onClick = { tab = 1; mixOf = null }, text = { Text("Download") })
                                Tab(tab == 2, onClick = { tab = 2; mixOf = null }, text = { Text("Per te") })
                            }
                            Box(Modifier.weight(1f)) {
                                // Search stays composed under the other screens so its results survive switching.
                                SearchScreen(onPlay = ::playWithMix, onOpenMix = { mixOf = MixRef.of(it) })
                                if (tab == 1) DownloadsScreen(onPlay = ::play)
                                if (tab == 2) ForYouScreen(onOpenMix = { mixOf = it })
                                mixOf?.let { MixScreen(it, onBack = { mixOf = null }, onPlay = ::play) }
                            }
                        }
                    }
                    controller?.takeIf { playerOpen }?.let { PlayerScreen(it, onClose = { playerOpen = false }) }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        controllerFuture = future
        future.addListener({ controller = future.get() }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        super.onStop()
    }

    private fun play(songs: List<Song>, index: Int) {
        controller?.run {
            setMediaItems(songs.map { it.toMediaItem() }, index, 0)
            prepare()
            play()
        }
    }

    // Starts the song right away, then queues its mix behind it once loaded (~5 s).
    private fun playWithMix(song: Song) {
        play(listOf(song), 0)
        lifecycleScope.launch {
            val mix = runCatching { withContext(Dispatchers.IO) { YouTube.mix(applicationContext, MixRef.of(song)) } }.getOrNull() ?: return@launch
            val player = controller ?: return@launch
            // Skip if another song was picked meanwhile; the mix starts with the song itself.
            if (player.mediaItemCount == 1 && player.currentMediaItem?.mediaId == song.id) {
                player.addMediaItems(mix.dropWhile { it.id == song.id }.map { it.toMediaItem() })
            }
        }
    }
}

private data class PlayerUi(
    val videoId: String?,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val loading: Boolean,
    val error: String?,
    val durationMs: Long,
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

    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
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
    }
}

@Composable
fun PlayerScreen(player: Player, onClose: () -> Unit) {
    val ui = rememberPlayerUi(player)
    BackHandler(onBack = onClose)
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            delay(500)
        }
    }
    val duration = ui.durationMs.toFloat()
    val shown = dragging ?: position.toFloat().coerceIn(0f, duration)

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.Start)) { Text("▾ Chiudi") }
            Spacer(Modifier.weight(1f))
            ui.videoId?.let { id ->
                // Square crop of the video frame, like an album cover; maxres is missing on some videos.
                RemoteImage(
                    listOf("https://i.ytimg.com/vi/$id/maxresdefault.jpg", "https://i.ytimg.com/vi/$id/hqdefault.jpg"),
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)),
                )
            }
            Spacer(Modifier.height(24.dp))
            Text(ui.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
            Text(
                ui.status,
                style = MaterialTheme.typography.bodyLarge,
                color = if (ui.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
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
            PlayerButtons(player, ui, style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun PlayerButtons(player: Player, ui: PlayerUi, style: TextStyle = LocalTextStyle.current) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { player.seekToPrevious() }) { Text("⏮", style = style) }
        TextButton(onClick = {
            if (ui.error != null) player.prepare()
            if (player.isPlaying) player.pause() else player.play()
        }) { Text(if (ui.isPlaying) "⏸" else "▶", style = style) }
        TextButton(onClick = { player.seekToNext() }) { Text("⏭", style = style) }
    }
}

@Composable
fun SearchScreen(onPlay: (Song) -> Unit, onOpenMix: (Song) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val focusManager = LocalFocusManager.current

    fun search() {
        focusManager.clearFocus() // hides the keyboard
        if (query.isBlank() || loading) return
        loading = true
        error = null
        scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { YouTube.search(context, query.trim()) }
                // The box may have been cleared while the search was running.
                if (query.isNotBlank()) results = found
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
                    if (it.isBlank()) {
                        results = emptyList()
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
            items(results, key = { it.id }) { song ->
                SongRow(
                    song,
                    onClick = {
                        focusManager.clearFocus()
                        onPlay(song)
                    },
                    trailing = {
                        DownloadButton(song)
                        TextButton(onClick = {
                            focusManager.clearFocus()
                            onOpenMix(song)
                        }) { Text("Mix") }
                    },
                )
            }
        }
    }
}

@Composable
fun MixScreen(mix: MixRef, onBack: () -> Unit, onPlay: (List<Song>, Int) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    var songs by remember(mix) { mutableStateOf<List<Song>?>(null) }
    var error by remember(mix) { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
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
            TextButton(onClick = onBack) { Text("← Indietro") }
            Text(mix.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
                songs == null -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
                else -> {
                    val list = songs!!
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${list.size} brani · tocca un brano per ascoltare il mix da lì",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        TextButton(onClick = { Downloads.enqueue(context, list) }) { Text("⬇ Scarica tutto") }
                    }
                    LazyColumn {
                        // Mixes can repeat a song, so the key includes the position.
                        itemsIndexed(list, key = { i, s -> "$i-${s.id}" }) { i, s ->
                            SongRow(s, onClick = { onPlay(list, i) }, trailing = { DownloadButton(s) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsScreen(onPlay: (List<Song>, Int) -> Unit, modifier: Modifier = Modifier) {
    val songs by Downloads.songs.collectAsState()
    val progress by Downloads.progress.collectAsState()
    val error by Downloads.error.collectAsState()

    Surface(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            error?.let {
                Text("Download non riuscito: $it", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp))
            }
            if (progress.isNotEmpty()) {
                Text("In download: ${progress.size} brani", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                LinearProgressIndicator(progress = { progress.values.average().toFloat() }, modifier = Modifier.fillMaxWidth())
            }
            if (songs.isEmpty() && progress.isEmpty()) {
                Text(
                    "Nessun brano scaricato. Usa ⬇ nei risultati della ricerca o nei mix.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            LazyColumn(Modifier.padding(top = 8.dp)) {
                itemsIndexed(songs, key = { _, s -> s.id }) { i, s -> SongRow(s, onClick = { onPlay(songs, i) }) }
            }
        }
    }
}

// Survives switching tabs, so the home (~5 s) is only fetched again on "Aggiorna".
private var homeCache: List<MixRef>? = null

@Composable
fun ForYouScreen(onOpenMix: (MixRef) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(Account.isLoggedIn(context)) }
    var loggingIn by remember { mutableStateOf(false) }
    var mixes by remember { mutableStateOf(homeCache) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        if (loading) return
        loading = true
        error = null
        scope.launch {
            try {
                mixes = withContext(Dispatchers.IO) { YouTube.homeMixes(context) }.also { homeCache = it }
            } catch (e: Exception) {
                error = (e.message ?: e.toString()).take(300)
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(loggedIn) { if (loggedIn && mixes == null) refresh() }

    Surface(modifier.fillMaxSize()) {
        if (loggingIn) {
            LoginScreen(onDone = { loggedIn = true; loggingIn = false }, onCancel = { loggingIn = false })
            return@Surface
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            if (loggedIn) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("I tuoi mix", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = ::refresh, enabled = !loading) { Text("Aggiorna") }
                    TextButton(onClick = {
                        Account.logout(context)
                        homeCache = null
                        mixes = null
                        loggedIn = false
                    }) { Text("Esci") }
                }
                when {
                    loading -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
                    error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
                    mixes?.isEmpty() == true -> Text(
                        "Nessun mix trovato. Se dura, prova a uscire e rientrare.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
                LazyColumn {
                    items(mixes.orEmpty(), key = { it.listId }) { mix ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpenMix(mix) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RemoteImage(listOfNotNull(mix.thumbnailUrl), Modifier.size(96.dp, 54.dp))
                            Text(
                                mix.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(16.dp))
                Text("Accedi con Google per vedere i tuoi mix personali.", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Consiglio: usa un account Google secondario. I dati di accesso restano solo su questo telefono.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Button(onClick = { loggingIn = true }) { Text("Accedi con Google") }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled") // Google's sign-in page needs JavaScript
@Composable
fun LoginScreen(onDone: () -> Unit, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    Column {
        TextButton(onClick = onCancel) { Text("← Annulla") }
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
        songs.any { it.id == song.id } -> Text("✓", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp))
        p != null -> CircularProgressIndicator(progress = { p }, strokeWidth = 3.dp, modifier = Modifier.padding(horizontal = 12.dp).size(24.dp))
        else -> TextButton(onClick = { Downloads.enqueue(context, listOf(song)) }) { Text("⬇") }
    }
}

@Composable
fun SongRow(song: Song, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(song.thumbnailUrl)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(song.artist, formatDuration(song.durationSeconds)).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun Thumbnail(url: String) = RemoteImage(listOf(url), Modifier.size(96.dp, 54.dp))

// Shows the first of the urls that loads.
// shortcut: no cache, images re-download when scrolled back into view; switch to Coil if lists get long.
@Composable
fun RemoteImage(urls: List<String>, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, urls) {
        value = withContext(Dispatchers.IO) {
            urls.firstNotNullOfOrNull { url ->
                runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull()
            }
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}
