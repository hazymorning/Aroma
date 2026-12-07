package app.aroma.data.sync.mealie

import app.aroma.data.isPrivate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Turns user input ("mealie.home", "192.168.1.5:9000/") into candidate base URLs. */
object ServerAddress {
    fun candidates(input: String): List<HttpUrl> {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return emptyList()
        val withoutUi =
            trimmed
                .removeSuffix("/g/home")
                .removeSuffix("/login")
                .removeSuffix("/api")
                .trimEnd('/')
        val hasScheme = withoutUi.startsWith("http://", ignoreCase = true) || withoutUi.startsWith("https://", ignoreCase = true)
        if (hasScheme) return listOfNotNull("$withoutUi/".toHttpUrlOrNull())
        val secure = "https://$withoutUi/".toHttpUrlOrNull() ?: return emptyList()
        // No http fallback for public hosts: a network blocking https could otherwise expose the password.
        return if (isPrivate(secure.host)) listOfNotNull(secure, "http://$withoutUi/".toHttpUrlOrNull()) else listOf(secure)
    }

    /** Base URL as stored in the session: no trailing slash. */
    fun display(url: HttpUrl): String = url.toString().trimEnd('/')
}
