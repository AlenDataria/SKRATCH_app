package com.alen.musicapp

import android.content.Context
import android.util.Log
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Liked songs: a virtual playlist "Brani che ti piacciono" (so the Library and playlist page show it as any other),
 * also sent to the account's likes on YouTube Music when signed in, so YouTube's suggestions learn from them.
 */
object Likes {
    const val PLAYLIST_ID = "liked"
    private const val NAME = "Brani che ti piacciono"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun songs(playlists: List<Playlist>) = playlists.firstOrNull { it.id == PLAYLIST_ID }?.songs.orEmpty()

    fun isLiked(playlists: List<Playlist>, songId: String) = songs(playlists).any { it.id == songId }

    fun set(context: Context, song: Song, liked: Boolean) {
        if (liked) {
            Playlists.ensure(context, PLAYLIST_ID, NAME)
            Playlists.add(context, PLAYLIST_ID, listOf(song))
        } else {
            Playlists.remove(context, PLAYLIST_ID, song.id)
        }
        if (Account.loggedIn.value) scope.launch {
            runCatching { YouTubeMusic.like(context, song.id, liked) }
                .onSuccess { Log.i(TAG, "Mi piace su YouTube: ${song.title} = $liked") }
                .onFailure { Log.w(TAG, "Mi piace non arrivato a YouTube: ${song.title}", it) }
        }
    }
}

/** The heart: outlined, or filled in the accent colour when the song is liked. */
@Composable
fun LikeButton(song: Song) {
    val context = LocalContext.current.applicationContext
    val playlists by Playlists.all.collectAsState()
    val liked = Likes.isLiked(playlists, song.id)
    IconButton(onClick = { Likes.set(context, song, !liked) }) {
        Icon(
            painterResource(if (liked) R.drawable.ic_favorite else R.drawable.ic_favorite_border),
            if (liked) "Togli da Mi piace" else "Mi piace",
            tint = if (liked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
    }
}

/** Tag of this app's lines in Android's log (adb logcat -s MusicApp), used to check what reached YouTube. */
const val TAG = "MusicApp"
