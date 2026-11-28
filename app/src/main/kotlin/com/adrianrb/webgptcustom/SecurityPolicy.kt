package com.adrianrb.webgptcustom

import java.net.URI
import java.util.Locale

object SecurityPolicy {
    const val HOME = "https://chatgpt.com/"
    private val id = "[A-Za-z0-9_-]{1,200}"
    private val safePath = Regex("/(?:c/$id|g/$id(?:/c/$id|/project)?|share/$id)/?")
    private fun parsed(url: String?): URI? {
        if (url == null || url.length > 8192 || url.any { it <= ' ' || it == '\\' || it == '\u007f' }) return null
        return try {
            URI(url).takeIf { !it.isOpaque && it.scheme.equals("https", true) &&
                it.host != null && it.rawUserInfo == null && (it.port == -1 || it.port == 443) &&
                !it.host.endsWith(".") && it.rawAuthority?.contains('%') == false }
        } catch (_: Exception) { null }
    }
    fun isHttps(url: String?) = parsed(url) != null
    private fun hostMatches(host: String, base: String) = host == base || host.endsWith(".$base")
    fun internal(url: String?): Boolean {
        val host = parsed(url)?.host?.lowercase(Locale.ROOT) ?: return false
        return hostMatches(host, "chatgpt.com") || hostMatches(host, "auth.openai.com")
    }
    fun chatOrigin(url: String?): Boolean {
        val host = parsed(url)?.host?.lowercase(Locale.ROOT) ?: return false
        return hostMatches(host, "chatgpt.com")
    }
    // Only known non-auth routes are written to disk. Never persist queries or fragments.
    fun route(url: String?): String? {
        val u = parsed(url) ?: return null
        val host = u.host.lowercase(Locale.ROOT)
        if (host != "chatgpt.com" && host != "www.chatgpt.com") return null
        val path = u.rawPath.orEmpty()
        if (path.isEmpty() || path == "/") return HOME
        if (!safePath.matches(path)) return null
        return "https://chatgpt.com" + path.trimEnd('/')
    }
    fun download(url: String?): Boolean {
        val host = parsed(url)?.host?.lowercase(Locale.ROOT) ?: return false
        return hostMatches(host, "chatgpt.com") || hostMatches(host, "oaiusercontent.com") ||
            hostMatches(host, "openai.com")
    }
    fun safeFilename(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim(' ', '.').take(120).ifBlank { "download" }
}
