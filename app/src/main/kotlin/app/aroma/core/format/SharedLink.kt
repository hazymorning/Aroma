package app.aroma.core.format

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Strips tracking parameters, which identify who shared a link and would stay in the recipe's source for good. */
object SharedLink {
    private val Tracking = setOf("igsh", "igshid", "fbclid", "gclid", "si", "mibextid", "share_id", "mc_cid", "mc_eid", "ref_src")

    fun clean(link: String): String {
        val url = link.trim().toHttpUrlOrNull() ?: return link.trim()
        val tracking = url.queryParameterNames.filter { it.lowercase() in Tracking || it.lowercase().startsWith("utm_") }
        if (tracking.isEmpty()) return link.trim()
        return url
            .newBuilder()
            .apply { tracking.forEach { removeAllQueryParameters(it) } }
            .build()
            .toString()
            .removeSuffix("?")
    }
}
