package app.aroma.data.importer

import android.content.Context
import android.webkit.WebSettings

/**
 * What Chrome on a phone sends, since social platforms serve link previews to browsers. It names neither the phone nor
 * its Android version, so sites cannot tell phones apart.
 */
fun browserUserAgent(context: Context): String {
    val webView =
        try {
            WebSettings.getDefaultUserAgent(context)
        } catch (_: RuntimeException) {
            ""
        }
    val chrome = Regex("""Chrome/(\d+)""").find(webView)?.groupValues?.get(1) ?: CHROME_WITHOUT_WEB_VIEW
    return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome.0.0.0 Mobile Safari/537.36"
}

private const val CHROME_WITHOUT_WEB_VIEW = "143"
