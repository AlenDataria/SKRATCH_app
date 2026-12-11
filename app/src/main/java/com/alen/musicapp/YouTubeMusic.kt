package com.alen.musicapp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A card on the YouTube Music home: a mix, playlist, album or song, opened as a list of songs. */
class HomeItem(val ref: MixRef, val subtitle: String)

/** A row of the YouTube Music home ("Mixed for you", "Quick picks"…). */
class Shelf(val title: String, val items: List<HomeItem>)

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
    fun home(context: Context): List<Shelf> = parseHomeShelves(browse(context, "FEmusic_home"))

    private fun browse(context: Context, browseId: String): JSONObject {
        val cookies = mapOf("SOCS" to "CAI") + youtubeCookies(context)
        val conn = URL("$ORIGIN/youtubei/v1/browse?prettyPrint=false").openConnection() as HttpURLConnection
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
        val body = JSONObject().put("context", JSONObject().put("client", client)).put("browseId", browseId)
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
fun parseHomeShelves(json: JSONObject): List<Shelf> {
    val sections = json.at("contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents") as? JSONArray
        ?: error("Home di YouTube Music non riconosciuta")
    return sections.objects().mapNotNull { it.optJSONObject("musicCarouselShelfRenderer") }.mapNotNull { shelf ->
        val title = shelf.at("header", "musicCarouselShelfBasicHeaderRenderer", "title", "runs", 0, "text") as? String ?: return@mapNotNull null
        val items = shelf.optJSONArray("contents")?.objects().orEmpty().mapNotNull {
            parseHomeItem(it.optJSONObject("musicTwoRowItemRenderer") ?: it.optJSONObject("musicResponsiveListItemRenderer") ?: return@mapNotNull null)
        }
        Shelf(title, items).takeIf { items.isNotEmpty() }
    }
}

// Cards (musicTwoRowItemRenderer) and song rows (musicResponsiveListItemRenderer) keep the same things in different places.
private fun parseHomeItem(r: JSONObject): HomeItem? {
    val flex = { column: Int -> r.at("flexColumns", column, "musicResponsiveListItemFlexColumnRenderer", "text", "runs") }
    val title = ((r.at("title", "runs") ?: flex(0)) as? JSONArray)?.optJSONObject(0)?.optString("text") ?: return null
    val subtitle = ((r.at("subtitle", "runs") ?: flex(1)) as? JSONArray)?.objects().orEmpty().joinToString("") { it.optString("text") }
    val thumbs = (r.at("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail", "thumbnails")
        ?: r.at("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails")) as? JSONArray
    val thumb = thumbs?.optJSONObject(thumbs.length() - 1)?.optString("url")
    val browseId = r.at("navigationEndpoint", "browseEndpoint", "browseId") as? String
    val watch = (r.at("navigationEndpoint", "watchEndpoint") as? JSONObject)
    val ref = when {
        // Mixes and song cards: a seed song plus its list, the same as a song's mix.
        watch != null -> songMix(title, watch, thumb)
        browseId?.startsWith("VL") == true -> MixRef(title, browseId.drop(2), null, thumb) // a playlist
        browseId?.startsWith("UC") == true -> return null // shortcut: artists open from tappa 8 on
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

// The first object found under this key, depth-first.
private fun Any?.find(key: String): JSONObject? = when (this) {
    is JSONObject -> optJSONObject(key) ?: keys().asSequence().firstNotNullOfOrNull { opt(it).find(key) }
    is JSONArray -> (0 until length()).firstNotNullOfOrNull { opt(it).find(key) }
    else -> null
}
