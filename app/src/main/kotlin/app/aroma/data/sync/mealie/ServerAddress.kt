package app.aroma.data.sync.mealie

import app.aroma.data.isPrivate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What someone can mean with an address such as "mealie.home" or "192.168.1.5:9000". Outside the home plain http is only
 * tried if it was typed, or a network that blocks https could read the password.
 */
internal fun serverAddresses(input: String): List<HttpUrl> {
    val typed = input.trim().trimEnd('/')
    if (typed.isEmpty() || typed.any { it.isWhitespace() }) return emptyList()
    val address =
        typed
            .removeSuffix("/g/home")
            .removeSuffix("/login")
            .removeSuffix("/api")
            .trimEnd('/')
    val hasScheme = address.startsWith("http://", ignoreCase = true) || address.startsWith("https://", ignoreCase = true)
    if (hasScheme) return listOfNotNull("$address/".toHttpUrlOrNull())
    val secure = "https://$address/".toHttpUrlOrNull() ?: return emptyList()
    return if (isPrivate(secure.host)) listOfNotNull(secure, "http://$address/".toHttpUrlOrNull()) else listOf(secure)
}
