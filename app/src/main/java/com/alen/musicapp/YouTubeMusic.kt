package com.alen.musicapp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import android.util.Log

/**
 * A card on YouTube Music: a mix, playlist, album or song, opened as a list of songs, or an artist, opened as their page.
 * For an artist, ref only carries the name and picture for the row.
 */
class HomeItem(val ref: MixRef, val subtitle: String, val artist: Artist? = null)

/** A row of a YouTube Music page ("Mixed for you", "Album", "Ai fan potrebbe anche piacere"…). */
class Shelf(val title: String, val items: List<HomeItem>)

/** A search on YouTube Music: the best match (a song, or else an artist, album or playlist), songs and videos, then the rest. */
class MusicSearch(val topSong: Song?, val top: HomeItem?, val songs: List<Song>, val others: List<HomeItem>)

/** A tile of "Sfoglia tutto" (a mood or genre), in YouTube Music's colour for it. */
class Genre(val title: String, val params: String, val color: Int)

/** An artist's page on YouTube Music. Label and lyrics channels have one too, with only videos and playlists. */
class ArtistPage(
    val name: String,
    val pictureUrl: String?,
    val listeners: String,
    val radio: MixRef?,
    val topSongs: List<Song>,
    /** All the artist's songs, a playlist behind "Brani più ascoltati". */
    val allSongs: MixRef?,
    val shelves: List<Shelf>,
)

// YouTube Music's own API (InnerTube), called directly like the web app does: ~0.5 s instead of
// yt-dlp's 2-5 s, and it has what yt-dlp can't read (the YouTube Music home, artist pages, genres).
object YouTubeMusic {
    private const val ORIGIN = "https://music.youtube.com"
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    // YouTube turns away web clients that are too old, so the current version is read from the site once per run.
    private val clientVersion by lazy {
        runCatching {
            val conn = URL(ORIGIN).openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Cookie", "SOCS=CAI") // skips the EU cookie-consent page
            val html = conn.inputStream.use { it.readBytes().decodeToString() }
            Regex("\"INNERTUBE_CLIENT_VERSION\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        }.getOrNull() ?: "1.20261201.01.00"
    }

    // Blocking: call from a background thread.
    // The first page has ~6-10 rows; up to 3 more pages follow, each a "continuation" of the one before.
    fun home(context: Context): List<Shelf> {
        val first = browse(context, "FEmusic_home")
        val shelves = parseHomeShelves(first).toMutableList()
        var token = first.at("contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer",
            "continuations", 0, "nextContinuationData", "continuation") as? String
        repeat(3) {
            val next = token?.let { t -> runCatching { call(context, "browse", JSONObject().put("continuation", t)) }.getOrNull() }
            token = next?.find("nextContinuationData")?.optString("continuation")?.ifEmpty { null }
            next?.findAll("musicCarouselShelfRenderer")?.mapNotNull(::parseShelf)?.let { shelves += it }
        }
        Log.i(TAG, "Home di YouTube Music: ${shelves.size} righe")
        return shelves
    }

    // What YouTube Music proposes while typing (~0.7 s): the full searches, e.g. "lucio dalla la sera dei miracoli".
    fun suggestions(context: Context, input: String): List<String> =
        call(context, "music/get_search_suggestions", JSONObject().put("input", input))
            .findAll("searchSuggestionRenderer").mapNotNull { it.at("navigationEndpoint", "searchEndpoint", "query") as? String }

    fun search(context: Context, query: String): MusicSearch = parseSearch(call(context, "search", JSONObject().put("query", query)))

    // "Mood e momenti" and "Generi", each a list of tiles.
    fun genres(context: Context): List<Pair<String, List<Genre>>> = parseGenres(browse(context, "FEmusic_moods_and_genres"))

    // A mood or genre is a page of playlist rows, like the home.
    fun genre(context: Context, genre: Genre): List<Shelf> = parseHomeShelves(browse(context, "FEmusic_moods_and_genres_category", genre.params))

    // A radio or mix as YouTube Music plays it (~1.5 s for 50 songs, yt-dlp takes ~5): the queue of the "next" request.
    fun radio(context: Context, mix: MixRef): List<Song> = parseQueue(
        call(context, "next", JSONObject().put("playlistId", mix.listId).apply { mix.seedId?.let { put("videoId", it) } })
    )

    /** The songs of any mix, album or playlist: YouTube Music's queue (<1 s), or yt-dlp (~5 s) if that comes back empty. */
    // shortcut: the queue's first page only (24-50 songs, like yt-dlp's 50 before); follow its continuation for longer playlists.
    fun songs(context: Context, mix: MixRef): List<Song> =
        runCatching { radio(context, mix) }.getOrDefault(emptyList()).ifEmpty { YouTube.mix(context, mix) }

    // The "visionos" YouTube client (Apple's headset app) gives audio addresses without running YouTube's
    // JavaScript, which is how yt-dlp finds them too; it wants a visitor code, read once from youtube.com.
    // Anonymous, like all streaming: no account cookies here.
    private const val VISIONOS_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"
    @Volatile private var visitor: String? = null

    private fun visitorCode(): String = visitor ?: run {
        val conn = URL("https://www.youtube.com").openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", VISIONOS_UA)
        conn.setRequestProperty("Cookie", "SOCS=CAI") // skips the EU cookie-consent page
        val html = conn.inputStream.use { it.readBytes().decodeToString() }
        Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: error("Codice visitatore di YouTube non trovato")
    }.also { visitor = it }

    /** The direct address of a song's audio (the best m4a, as yt-dlp picks), in ~0.2 s; null if YouTube gives none. */
    fun audioUrl(videoId: String): String? {
        val code = visitorCode()
        val client = JSONObject().put("clientName", "VISIONOS").put("clientVersion", "1.02").put("deviceMake", "Apple")
            .put("deviceModel", "RealityDevice17,1").put("userAgent", VISIONOS_UA).put("osName", "visionOS")
            .put("osVersion", "26.5.23O471").put("hl", "it").put("gl", "IT").put("visitorData", code)
        val body = JSONObject().put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true)
            .put("context", JSONObject().put("client", client))
        val conn = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", VISIONOS_UA)
        conn.setRequestProperty("X-YouTube-Client-Name", "101")
        conn.setRequestProperty("X-YouTube-Client-Version", "1.02")
        conn.setRequestProperty("X-Goog-Visitor-Id", code)
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val json = JSONObject(conn.inputStream.use { it.readBytes().decodeToString() })
        if (json.at("playabilityStatus", "status") != "OK") {
            visitor = null // a stale code is read again next time
            return null
        }
        val audio = (json.at("streamingData", "adaptiveFormats") as? JSONArray)?.objects().orEmpty()
            .filter { it.optString("mimeType").startsWith("audio/") && it.has("url") }
        val best = audio.filter { it.optString("mimeType").startsWith("audio/mp4") }.maxByOrNull { it.optInt("bitrate") }
            ?: audio.maxByOrNull { it.optInt("bitrate") }
        return best?.optString("url")
    }

    // The account's like on YouTube Music (needs the login cookies).
    fun like(context: Context, videoId: String, liked: Boolean) {
        call(context, if (liked) "like/like" else "like/removelike", JSONObject().put("target", JSONObject().put("videoId", videoId)))
    }

    // The artist's page is the browse page of their channel id, the same id YouTube uses.
    // Kept while the app runs, so going back to an artist (or the Daily Mixes reading them) is instant.
    fun artist(context: Context, channelId: String): ArtistPage = artists.getOrPut(channelId) { parseArtistPage(browse(context, channelId)) }

    private val artists = ConcurrentHashMap<String, ArtistPage>()

    private fun browse(context: Context, browseId: String, params: String? = null) =
        call(context, "browse", JSONObject().put("browseId", browseId).apply { params?.let { put("params", it) } })

    private fun call(context: Context, endpoint: String, body: JSONObject): JSONObject {
        val cookies = mapOf("SOCS" to "CAI") + youtubeCookies(context)
        val conn = URL("$ORIGIN/youtubei/v1/$endpoint?prettyPrint=false").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Accept-Language", "it")
        conn.setRequestProperty("Origin", ORIGIN)
        conn.setRequestProperty("X-Origin", ORIGIN)
        conn.setRequestProperty("X-Goog-AuthUser", "0")
        conn.setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
        cookies["SAPISID"]?.let { conn.setRequestProperty("Authorization", sapisidHash(it)) }
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", clientVersion).put("hl", "it").put("gl", "IT")
        body.put("context", JSONObject().put("client", client))
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        if (conn.responseCode != 200) error("YouTube Music ha risposto ${conn.responseCode}")
        return JSONObject(conn.inputStream.use { it.readBytes().decodeToString() })
    }

    // The login cookies saved for yt-dlp (Netscape format: domain, …, name, value).
    private fun youtubeCookies(context: Context): Map<String, String> =
        Account.cookieFile(context).takeIf { it.exists() }?.readLines().orEmpty()
            .map { it.split('\t') }
            .filter { it.size == 7 && it[0].endsWith("youtube.com") }
            .associate { it[5] to it[6] }

    // How the web app proves the cookies are its own: SHA-1 of "time SAPISID origin".
    private fun sapisidHash(sapisid: String): String {
        val time = System.currentTimeMillis() / 1000
        val hash = MessageDigest.getInstance("SHA-1").digest("$time $sapisid $ORIGIN".toByteArray())
        return "SAPISIDHASH ${time}_" + hash.joinToString("") { "%02x".format(it) }
    }
}

// shortcut: only the first page of the home (~6-10 rows); follow its continuation if more rows are wanted.
fun parseHomeShelves(json: JSONObject): List<Shelf> =
    sections(json, "Home di YouTube Music non riconosciuta").mapNotNull { it.optJSONObject("musicCarouselShelfRenderer")?.let(::parseShelf) }

fun parseArtistPage(json: JSONObject): ArtistPage {
    // "musicImmersiveHeaderRenderer" for artists, "musicVisualHeaderRenderer" for other channels.
    val header = (json.opt("header") as? JSONObject)?.let { h -> h.keys().asSequence().firstOrNull()?.let(h::optJSONObject) }
        ?: error("Pagina dell'artista non riconosciuta")
    val name = header.at("title", "runs", 0, "text") as? String ?: ""
    val pictures = header.find("musicThumbnailRenderer")?.at("thumbnail", "thumbnails") as? JSONArray
    val picture = pictures?.optJSONObject(pictures.length() - 1)?.optString("url")
    val sections = sections(json, "Pagina dell'artista non riconosciuta")
    val songShelf = sections.firstNotNullOfOrNull { it.optJSONObject("musicShelfRenderer") }
    val allSongsId = songShelf?.at("bottomEndpoint", "browseEndpoint", "browseId") as? String
    val topSongs = songShelf?.optJSONArray("contents")?.objects().orEmpty()
        .mapNotNull { it.optJSONObject("musicResponsiveListItemRenderer")?.let(::parseSong) }
    return ArtistPage(
        name = name,
        pictureUrl = picture,
        listeners = (header.at("monthlyListenerCount", "runs", 0, "text") as? String).orEmpty(),
        topSongs = topSongs,
        // The artist's mix (RDEM…) is under "startRadioButton" for most pages, but look for it anywhere in the header.
        radio = (header.find("watchEndpoint") { it.has("videoId") && it.optString("playlistId").startsWith("RDEM") } ?: topSongs.firstOrNull()?.let { JSONObject().put("videoId", it.id) })
            ?.let { songMix("Radio di $name", it, picture) },
        allSongs = allSongsId?.takeIf { it.startsWith("VL") }?.let { MixRef("Brani di $name", it.drop(2), null, picture) },
        shelves = sections.mapNotNull { it.optJSONObject("musicCarouselShelfRenderer")?.let(::parseShelf) },
    )
}

fun parseSearch(json: JSONObject): MusicSearch {
    val sections = (json.at("contents", "tabbedSearchResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents") as? JSONArray)
        ?.objects() ?: error("Risultati di YouTube Music non riconosciuti")
    val card = sections.firstNotNullOfOrNull { it.optJSONObject("musicCardShelfRenderer") }
    // A song as the best match is a link to play it; an artist, album or playlist is a page.
    val topWatch = card?.at("title", "runs", 0, "navigationEndpoint", "watchEndpoint") as? JSONObject
    val rows = (card?.optJSONArray("contents")?.objects().orEmpty() + sections.flatMap { it.optJSONObject("itemSectionRenderer")?.optJSONArray("contents")?.objects().orEmpty() })
        .mapNotNull { it.optJSONObject("musicResponsiveListItemRenderer") }
    val (songRows, otherRows) = rows.partition { it.has("playlistItemData") }
    return MusicSearch(
        topSong = if (card == null || topWatch == null) null else {
            val id = topWatch.getString("videoId")
            val byline = card.at("subtitle", "runs") as? JSONArray
            Song(id, card.at("title", "runs", 0, "text") as? String ?: "", artistOf(byline), null, "https://i.ytimg.com/vi/$id/mqdefault.jpg", channelOf(byline))
        },
        top = if (topWatch == null) card?.let(::parseHomeItem) else null,
        songs = songRows.mapNotNull(::parseSong).distinctBy { it.id },
        // Users' channels and podcasts aren't music.
        others = otherRows.mapNotNull(::parseHomeItem).filterNot { item -> listOf("Profilo", "Podcast", "Episodio").any { item.subtitle.startsWith(it) } },
    )
}

fun parseGenres(json: JSONObject): List<Pair<String, List<Genre>>> =
    sections(json, "Generi di YouTube Music non riconosciuti").mapNotNull { it.optJSONObject("gridRenderer") }.map { grid ->
        val tiles = grid.optJSONArray("items")?.objects().orEmpty().mapNotNull { it.optJSONObject("musicNavigationButtonRenderer") }.mapNotNull { b ->
            Genre(
                title = b.at("buttonText", "runs", 0, "text") as? String ?: return@mapNotNull null,
                params = b.at("clickCommand", "browseEndpoint", "params") as? String ?: return@mapNotNull null,
                color = (b.at("solid", "leftStripeColor") as? Number)?.toInt() ?: 0xFF535353.toInt(),
            )
        }
        (grid.at("header", "gridHeaderRenderer", "title", "runs", 0, "text") as? String).orEmpty() to tiles
    }

// The queue's songs; the byline is "Lucio Dalla • Album • 1993", artists first.
fun parseQueue(json: JSONObject): List<Song> = json.findAll("playlistPanelVideoRenderer").mapNotNull { v ->
    val id = v.optString("videoId").ifEmpty { return@mapNotNull null }
    val byline = v.at("longBylineText", "runs") as? JSONArray
    val length = (v.at("lengthText", "runs", 0, "text") as? String)?.split(':')?.mapNotNull { it.toIntOrNull() }
    Song(
        id = id,
        title = v.at("title", "runs", 0, "text") as? String ?: return@mapNotNull null,
        artist = byline?.objects().orEmpty().joinToString("") { it.optString("text") }.substringBefore(" • "),
        durationSeconds = length?.takeIf { it.isNotEmpty() }?.fold(0) { total, part -> total * 60 + part }, // "4:36" or "1:02:03"
        thumbnailUrl = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
        channelId = channelOf(byline),
    )
}.distinctBy { it.id }

// "Brano • Lucio Dalla • 62 Mln" in searches, just "Lucio Dalla" on artist pages: with a type in front, the artists come second.
private fun artistOf(byline: JSONArray?): String {
    val parts = byline?.objects().orEmpty().joinToString("") { it.optString("text") }.split(" • ")
    return parts.getOrElse(1) { parts[0] }
}

private fun channelOf(byline: JSONArray?) = byline?.find("browseEndpoint")?.optString("browseId")?.takeIf { it.startsWith("UC") }

private fun sections(json: JSONObject, unknown: String) =
    (json.at("contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents") as? JSONArray)
        ?.objects() ?: error(unknown)

private fun parseShelf(shelf: JSONObject): Shelf? {
    val title = shelf.at("header", "musicCarouselShelfBasicHeaderRenderer", "title", "runs", 0, "text") as? String ?: return null
    val items = shelf.optJSONArray("contents")?.objects().orEmpty().mapNotNull {
        parseHomeItem(it.optJSONObject("musicTwoRowItemRenderer") ?: it.optJSONObject("musicResponsiveListItemRenderer") ?: return@mapNotNull null)
    }
    return Shelf(title, items).takeIf { items.isNotEmpty() }
}

// A song row (artist's "Brani più ascoltati", search results): title, then the artists, then the plays.
private fun parseSong(r: JSONObject): Song? {
    val id = r.at("playlistItemData", "videoId") as? String ?: return null
    val byline = r.at("flexColumns", 1, "musicResponsiveListItemFlexColumnRenderer", "text", "runs") as? JSONArray
    return Song(
        id = id,
        title = r.at("flexColumns", 0, "musicResponsiveListItemFlexColumnRenderer", "text", "runs", 0, "text") as? String ?: return null,
        artist = artistOf(byline),
        durationSeconds = null, // not in these rows
        thumbnailUrl = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
        channelId = channelOf(byline),
    )
}

// Cards (musicTwoRowItemRenderer) and song rows (musicResponsiveListItemRenderer) keep the same things in different places.
private fun parseHomeItem(r: JSONObject): HomeItem? {
    val flex = { column: Int -> r.at("flexColumns", column, "musicResponsiveListItemFlexColumnRenderer", "text", "runs") }
    val title = ((r.at("title", "runs") ?: flex(0)) as? JSONArray)?.optJSONObject(0)?.optString("text") ?: return null
    val subtitle = ((r.at("subtitle", "runs") ?: flex(1)) as? JSONArray)?.objects().orEmpty().joinToString("") { it.optString("text") }
    val thumbs = (r.at("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails")
        ?: r.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")) as? JSONArray
    // Google's picture links carry their size ("=w60-h60…"); asking for more keeps big covers sharp.
    val thumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")?.replace(Regex("=w\\d+-h\\d+"), "=w400-h400")
    // The search's best match keeps its link on the title instead.
    val nav = r.optJSONObject("navigationEndpoint") ?: r.at("title", "runs", 0, "navigationEndpoint") as? JSONObject
    val browseId = nav?.at("browseEndpoint", "browseId") as? String
    val watch = nav?.optJSONObject("watchEndpoint")
    val ref = when {
        // Mixes and song cards: a seed song plus its list, the same as a song's mix.
        watch != null -> songMix(title, watch, thumb)
        browseId?.startsWith("VL") == true -> MixRef(title, browseId.drop(2), null, thumb) // a playlist
        browseId?.startsWith("UC") == true -> return HomeItem(MixRef(title, "", null, thumb), subtitle, Artist(browseId, title))
        // Albums: their play button holds the album's playlist.
        else -> r.find("watchPlaylistEndpoint")?.let { MixRef(title, it.getString("playlistId"), null, thumb) }
            ?: r.find("watchEndpoint")?.let { songMix(title, it, thumb) } // song rows ("Quick picks")
            ?: return null
    }
    return HomeItem(ref, subtitle)
}

private fun songMix(title: String, watch: JSONObject, thumb: String?): MixRef {
    val seed = watch.getString("videoId")
    return MixRef(title, watch.optString("playlistId").ifEmpty { "RD$seed" }, seed, thumb)
}

// Walks a path of keys (objects) and indexes (arrays); null as soon as a step is missing.
private fun Any?.at(vararg path: Any): Any? = path.fold(this) { o, key ->
    when {
        o is JSONObject && key is String -> o.opt(key)
        o is JSONArray && key is Int -> o.opt(key)
        else -> null
    }
}

private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

// Every object found under this key, depth-first.
private fun Any?.findAll(key: String): List<JSONObject> = when (this) {
    is JSONObject -> listOfNotNull(optJSONObject(key)) + keys().asSequence().toList().flatMap { opt(it).findAll(key) }
    is JSONArray -> (0 until length()).flatMap { opt(it).findAll(key) }
    else -> emptyList()
}

// The first object found under this key (and accepted), depth-first.
private fun Any?.find(key: String, accept: (JSONObject) -> Boolean = { true }): JSONObject? = when (this) {
    is JSONObject -> optJSONObject(key)?.takeIf(accept) ?: keys().asSequence().firstNotNullOfOrNull { opt(it).find(key, accept) }
    is JSONArray -> (0 until length()).firstNotNullOfOrNull { opt(it).find(key, accept) }
    else -> null
}
