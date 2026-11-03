package com.alen.musicapp

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

// Google login for personal mixes. The cookies give full access to the account: they stay in the
// app's private storage and are only passed to yt-dlp for personal requests.
object Account {
    private val _loggedIn = MutableStateFlow(false)
    /** Screens watch this, so Account, Library and Search all switch together on login and logout. */
    val loggedIn: StateFlow<Boolean> = _loggedIn.asStateFlow()

    fun cookieFile(context: Context) = File(context.filesDir, "cookies.txt")

    fun load(context: Context) {
        _loggedIn.value = cookieFile(context).exists()
    }

    /**
     * Copies the WebView's YouTube/Google cookies into a Netscape cookies.txt for yt-dlp.
     * Returns false until the login cookies are there.
     */
    fun saveFromWebView(context: Context): Boolean {
        val cookies = CookieManager.getInstance()
        cookies.flush()
        // WebView only gives "a=1; b=2" per site, without domain or expiry, so those are filled in here.
        val expiry = System.currentTimeMillis() / 1000 + 365L * 24 * 3600
        val lines = listOf("youtube.com", "google.com").flatMap { domain ->
            cookies.getCookie("https://www.$domain").orEmpty().split("; ").mapNotNull { pair ->
                val name = pair.substringBefore('=').trim()
                if (name.isEmpty()) null else ".$domain\tTRUE\t/\tTRUE\t$expiry\t$name\t${pair.substringAfter('=', "")}"
            }
        }
        // yt-dlp authenticates YouTube requests with SAPISID; without it the login isn't finished.
        if (lines.none { it.startsWith(".youtube.com") && it.contains("\tSAPISID\t") }) return false
        cookieFile(context).writeText("# Netscape HTTP Cookie File\n" + lines.joinToString("\n") + "\n")
        _loggedIn.value = true
        return true
    }

    fun logout(context: Context) {
        cookieFile(context).delete()
        _loggedIn.value = false
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
}
