package dev.tobins.mealplanner.server.recipes.links

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Which web addresses the server fetches a page from (issue 537), before any name is looked up: `https` on its default
 * port, with no user name or password, and a host that is a name, not a number. The address the name stands for is
 * checked apart from this ([PublicAddresses]), every time it is looked up.
 */
object PageAddress {
    /** Longer is no link a person pastes, and is not sent on. */
    const val MAX_LENGTH = 2000

    /** A label of a host name; the last one (the top-level domain) starts with a letter, so no IPv4 address in any notation passes. */
    private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private val topLevel = Regex("[a-z][a-z0-9-]*")

    /**
     * [text] as the address to fetch; null when it is not one the server fetches: another scheme than `https` (`http`
     * included), another port, credentials (`user@host`), an IP address written in any form, or a name of a single label
     * (`localhost`, `router`), which only a local network answers.
     */
    fun of(text: String): HttpUrl? {
        val trimmed = text.trim()
        // A backslash is read as a slash by some and not by others, which makes `https://a.example\@b.example` two addresses.
        if (trimmed.length > MAX_LENGTH || trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
        if (!trimmed.startsWith("https://", ignoreCase = true) || '@' in authorityOf(trimmed)) return null
        val url = trimmed.toHttpUrlOrNull() ?: return null
        return url.takeIf { it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() && isName(it.host) }
    }

    /** [location] (a redirect's `Location`, maybe relative) read against [from], checked as [of] checks a pasted one. */
    fun redirect(from: HttpUrl, location: String): HttpUrl? = from.resolve(location.trim())?.toString()?.let(::of)

    /** The part between `//` and the path, where a user name and password would be. */
    private fun authorityOf(text: String): String =
        text.substringAfter("//").takeWhile { it != '/' && it != '?' && it != '#' }

    /** Whether [host] (as [HttpUrl] gives it: lower case, international names in ASCII) is a name of two labels or more. */
    private fun isName(host: String): Boolean {
        val labels = host.removeSuffix(".").split('.')
        return labels.size >= 2 && labels.all(label::matches) && topLevel.matches(labels.last())
    }
}
