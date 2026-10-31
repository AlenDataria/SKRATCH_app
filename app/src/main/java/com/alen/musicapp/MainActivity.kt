package com.alen.musicapp

import android.content.ComponentName
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.alen.musicapp.ui.theme.Music_appTheme
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            Music_appTheme {
                var mixOf by remember { mutableStateOf<Song?>(null) }
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    bottomBar = { controller?.let { MiniPlayer(it) } },
                ) { innerPadding ->
                    // Search stays composed under the mix so its results survive going back.
                    SearchScreen(onOpen = { mixOf = it }, modifier = Modifier.padding(innerPadding))
                    mixOf?.let {
                        MixScreen(it, onBack = { mixOf = null }, onPlay = ::play, modifier = Modifier.padding(innerPadding))
                    }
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
}

private data class PlayerUi(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val loading: Boolean,
    val error: String?,
) {
    companion object {
        fun from(player: Player) = PlayerUi(
            title = player.mediaMetadata.title?.toString().orEmpty(),
            artist = player.mediaMetadata.artist?.toString().orEmpty(),
            isPlaying = player.isPlaying,
            loading = player.playbackState == Player.STATE_BUFFERING,
            error = player.playerError?.let { it.cause?.cause?.message ?: it.message },
        )
    }
}

@Composable
fun MiniPlayer(player: Player) {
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
    if (player.mediaItemCount == 0 && ui.title.isEmpty()) return

    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(ui.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        ui.error != null -> "Errore: ${ui.error}"
                        ui.loading -> "Caricamento…"
                        else -> ui.artist
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ui.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = { player.seekToPrevious() }) { Text("⏮") }
            TextButton(onClick = {
                if (ui.error != null) player.prepare()
                if (player.isPlaying) player.pause() else player.play()
            }) { Text(if (ui.isPlaying) "⏸" else "▶") }
            TextButton(onClick = { player.seekToNext() }) { Text("⏭") }
        }
    }
}

@Composable
fun SearchScreen(onOpen: (Song) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun search() {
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

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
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
            items(results, key = { it.id }) { SongRow(it, onClick = { onOpen(it) }) }
        }
    }
}

@Composable
fun MixScreen(song: Song, onBack: () -> Unit, onPlay: (List<Song>, Int) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    var songs by remember { mutableStateOf<List<Song>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    LaunchedEffect(song.id) {
        try {
            songs = withContext(Dispatchers.IO) { YouTube.mix(context, song.id) }
        } catch (e: Exception) {
            error = (e.message ?: e.toString()).take(300)
        }
    }

    // Surface is opaque and takes the touches, so the search underneath is hidden and inert.
    Surface(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            TextButton(onClick = onBack) { Text("← Indietro") }
            Text("Mix di: ${song.title}", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                error != null -> Text("Errore: $error", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
                songs == null -> CircularProgressIndicator(Modifier.padding(16.dp).align(Alignment.CenterHorizontally))
                else -> {
                    val list = songs!!
                    Text("${list.size} brani · tocca un brano per ascoltare il mix da lì", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
                    LazyColumn {
                        // Mixes can repeat a song, so the key includes the position.
                        itemsIndexed(list, key = { i, s -> "$i-${s.id}" }) { i, s -> SongRow(s, onClick = { onPlay(list, i) }) }
                    }
                }
            }
        }
    }
}

@Composable
fun SongRow(song: Song, onClick: (() -> Unit)? = null) {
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
    }
}

// shortcut: no cache, thumbnails re-download when scrolled back into view; switch to Coil if lists get long.
@Composable
fun Thumbnail(url: String) {
    val bitmap by produceState<ImageBitmap?>(null, url) {
        value = withContext(Dispatchers.IO) {
            runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it).asImageBitmap() } }.getOrNull()
        }
    }
    Box(Modifier.size(96.dp, 54.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
        bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}
