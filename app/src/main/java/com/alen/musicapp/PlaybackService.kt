package com.alen.musicapp

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.PlaybackException
import android.util.Log
import java.util.concurrent.Executors
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONObject
import java.io.File
import java.io.IOException

// Plays in the background and gives the notification, lock-screen and headphone controls.
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val historyQueue = Executors.newSingleThreadExecutor()
    private val autoplay = Executors.newSingleThreadExecutor() // its own queue: history calls can take ~40 s
    private val main = Handler(Looper.getMainLooper())

    // Like Spotify's Autoplay: playback never stops by itself. When the queue is 2 songs from its end, the radio of
    // its last song is added (once per song); a radio's first song is that song itself, already in the queue.
    private val extendedFrom = mutableSetOf<String>()

    private fun extendIfNearEnd(player: Player) {
        if (player.mediaItemCount == 0 || player.mediaItemCount - player.currentMediaItemIndex > 2) return
        val last = player.getMediaItemAt(player.mediaItemCount - 1).toSong()
        if (!extendedFrom.add(last.id)) return
        autoplay.execute {
            val radio = runCatching { YouTubeMusic.songs(this, MixRef.of(last)) }
                .onFailure { Log.w(TAG, "Radio per continuare non trovata: ${last.title}", it) }.getOrNull() ?: return@execute
            main.post {
                val queued = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
                val more = radio.filter { it.id !in queued }
                if (more.isEmpty()) return@post
                player.addMediaItems(more.map { it.toMediaItem() })
                Log.i(TAG, "Coda allungata con ${more.size} brani dalla radio di ${last.title}")
                // It had already ended on the last song: go on with the first song added.
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekToNextMediaItem()
                    player.play()
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        // Items carry yt:<videoId>; the stream URL is looked up only when ExoPlayer starts loading that song,
        // so the next song in a mix is resolved while the current one is still playing.
        val dataSource = ResolvingDataSource.Factory(DefaultDataSource.Factory(this)) { spec ->
            if (spec.uri.scheme != YT_SCHEME) return@Factory spec
            val id = spec.uri.schemeSpecificPart
            Downloads.fileFor(id)?.let { return@Factory spec.withUri(it.toUri()) } // downloaded: play offline
            val url = try {
                YouTube.streamUrl(this, id)
            } catch (e: Exception) {
                throw IOException(e)
            }
            spec.withUri(url.toUri())
        }
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true, // pause for calls and other apps' audio
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .build()
        // Recorded here rather than in the app's screen, which is gone while a mix plays on with the screen off.
        History.load(this)
        PlayStats.load(this)
        player.addListener(object : Player.Listener {
            // The song on and how long it has really played (pauses don't count), to tell a listen from a skip.
            private var current: Song? = null
            private var listenedMs = 0L
            private var playingSince = 0L // elapsedRealtime when it started playing; 0 while paused

            private fun listenedNow() = listenedMs + if (playingSince > 0) SystemClock.elapsedRealtime() - playingSince else 0

            // Songs that failed to load in a row; a few skips are fine, more means no network, so it stops there.
            private var failures = 0

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Brano non caricato, si passa al successivo", error)
                if (!player.playWhenReady || ++failures > 3 || !player.hasNextMediaItem()) return
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) extendIfNearEnd(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) failures = 0
                if (isPlaying) playingSince = SystemClock.elapsedRealtime()
                else {
                    listenedMs = listenedNow()
                    playingSince = 0
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                current?.let { song ->
                    val ms = listenedNow()
                    if (ms >= PlayStats.LISTENED_MS) {
                        PlayStats.played(this@PlaybackService, song)
                        // One at a time, in the background: a yt-dlp call per song heard.
                        historyQueue.execute {
                            runCatching { YouTube.markWatched(this@PlaybackService, song.id) }
                                .onSuccess { Log.i(TAG, "Nella cronologia di YouTube: ${song.title}") }
                                .onFailure { Log.w(TAG, "Cronologia di YouTube non aggiornata: ${song.title}", it) }
                        }
                    }
                    // SEEK is the user moving on (next, or tapping another song in the queue), not the song ending.
                    else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) PlayStats.skipped(this@PlaybackService, song)
                }
                current = mediaItem?.toSong()
                listenedMs = 0
                playingSince = if (player.isPlaying) SystemClock.elapsedRealtime() else 0
                mediaItem?.let { History.record(this@PlaybackService, it.toSong()) }
                // The next two songs' audio is looked up now, so "next" doesn't wait for yt-dlp.
                val next = player.currentMediaItemIndex + 1
                YouTube.prefetch(this@PlaybackService, (next until minOf(next + 2, player.mediaItemCount)).map { player.getMediaItemAt(it).mediaId })
                extendIfNearEnd(player)
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED)) {
                    LastQueue.save(this@PlaybackService, player)
                }
            }
        })
        LastQueue.restore(this, player)
        session = MediaSession.Builder(this, player).setCallback(object : MediaSession.Callback {
            // Items arriving from the app may lose their URI on the way in; rebuild it from the id.
            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
            ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                mediaItems.map { it.buildUpon().setUri("$YT_SCHEME:${it.mediaId}").build() }.toMutableList()
            )
        }).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        session?.run {
            LastQueue.save(this@PlaybackService, player) // where the song had got to
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/** The queue and the point reached, so the last song is still there, paused, when the app is reopened (like Spotify). */
private object LastQueue {
    private fun file(context: Context) = File(context.filesDir, "last_queue.json")

    fun save(context: Context, player: Player) {
        if (player.mediaItemCount == 0) return
        val songs = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).toSong() }
        file(context).writeText(
            JSONObject()
                .put("index", player.currentMediaItemIndex)
                .put("position", player.currentPosition)
                .put("songs", songs.toJsonArray())
                .toString()
        )
    }

    // shortcut: songs queued by hand come back as ordinary queue songs ("Casuale" may move them); keep the mark if that matters.
    fun restore(context: Context, player: Player) {
        val file = file(context)
        if (!file.exists()) return
        try {
            val saved = JSONObject(file.readText())
            player.setMediaItems(saved.getJSONArray("songs").toSongs().map { it.toMediaItem() }, saved.getInt("index"), saved.getLong("position"))
            player.prepare() // paused: ready for play, which does nothing on a player that isn't prepared
        } catch (e: Exception) {
            file.delete() // a broken file would fail the same way at every start
        }
    }
}

private const val YT_SCHEME = "yt"

private const val QUEUED = "queued"

/** queued = added by hand with "Riproduci dopo" / "Aggiungi in coda"; the mark rides in the item's extras. */
@OptIn(UnstableApi::class)
fun Song.toMediaItem(queued: Boolean = false): MediaItem = MediaItem.Builder()
    .setMediaId(id)
    .setUri("$YT_SCHEME:$id")
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setArtworkUri(thumbnailUrl.toUri())
            .setDurationMs(durationSeconds?.times(1000L))
            .setExtras(bundleOf(QUEUED to queued, CHANNEL to channelId))
            .build()
    )
    .build()

val MediaItem.isQueued get() = mediaMetadata.extras?.getBoolean(QUEUED) == true

private const val CHANNEL = "channel"

val MediaItem.channelId: String? get() = mediaMetadata.extras?.getString(CHANNEL)

// The way back, for songs the player reports (history).
@OptIn(UnstableApi::class)
fun MediaItem.toSong() = Song(
    id = mediaId,
    title = mediaMetadata.title?.toString().orEmpty(),
    artist = mediaMetadata.artist?.toString().orEmpty(),
    durationSeconds = mediaMetadata.durationMs?.let { (it / 1000).toInt() },
    thumbnailUrl = mediaMetadata.artworkUri?.toString() ?: "https://i.ytimg.com/vi/$mediaId/mqdefault.jpg",
    channelId = channelId,
)
