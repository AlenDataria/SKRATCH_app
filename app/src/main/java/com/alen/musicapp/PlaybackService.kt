package com.alen.musicapp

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
import java.io.IOException

// Plays in the background and gives the notification, lock-screen and headphone controls.
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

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
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaItem?.let { History.record(this@PlaybackService, it.toSong()) }
            }
        })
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
            player.release()
            release()
        }
        session = null
        super.onDestroy()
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
