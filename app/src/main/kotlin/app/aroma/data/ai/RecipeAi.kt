package app.aroma.data.ai

import app.aroma.core.model.Recipe
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

/** The AI that reads recipes: who answers, the address its API answers at, and the model it reads with. */
data class AiSetup(val provider: AiProvider = AiProvider.Anthropic, val address: String = ANTHROPIC, val model: String = CLAUDE) {
    /**
     * Whether a key would go to [address] without encryption across the internet: over plain HTTP to
     * anything but this phone or the home network, where Ollama or LM Studio may answer. Mealie's AI
     * takes no key of Aroma's.
     */
    val sendsKeyInTheClear: Boolean
        get() {
            if (provider == AiProvider.Mealie) return false
            val url = address.toHttpUrlOrNull() ?: return false
            return !url.isHttps && !isLocal(url.host)
        }

    /** The server [address] leads to, by scheme, host and port: a key belongs to it, whatever the path. */
    val server: String? get() = serverOf(address)

    /** The host the AI answers at, as the user is told where a request goes. */
    val host: String? get() = address.toHttpUrlOrNull()?.host

    /** The name of the service at [address], where it is one Aroma knows. */
    val serviceName: String?
        get() =
            when (provider) {
                AiProvider.Anthropic -> "Anthropic"
                AiProvider.OpenAiCompatible -> Compatible.firstOrNull { serverOf(it.address) == server }?.name
                AiProvider.Mealie -> "Mealie"
            }

    companion object {
        const val ANTHROPIC = "https://api.anthropic.com"
        const val CLAUDE = "claude-opus-5-5"

        /** Services that answer as OpenAI's API does; the model is chosen from those they offer. */
        val Compatible =
            listOf(
                CompatibleService("OpenAI", "https://api.openai.com/v1"),
                CompatibleService("Mistral", "https://api.mistral.ai/v1"),
                CompatibleService("OpenRouter", "https://openrouter.ai/api/v1"),
                CompatibleService("Ollama", "http://localhost:11434/v1"),
                CompatibleService("LM Studio", "http://localhost:1234/v1"),
            )

        /** The server [address] leads to; null where it is no web address. */
        fun serverOf(address: String): String? = address.trim().toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}:${it.port}" }

        /** Hosts on this phone or a home network, by name or address, without looking anything up. */
        private fun isLocal(host: String): Boolean {
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
            val literal = host.all { it.isDigit() || it == '.' } || ':' in host
            if (!literal) return false
            val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
            return address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
                (address.address.size == IPV6_BYTES && (address.address[0].toInt() and UNIQUE_LOCAL_MASK) == UNIQUE_LOCAL)
        }

        private const val IPV6_BYTES = 16
        private const val UNIQUE_LOCAL_MASK = 0xFE
        private const val UNIQUE_LOCAL = 0xFC
    }
}

/** Where requests to the AI at [this] setup go, as the user is told: the service by its name and host, or the host alone. */
fun AiSetup.place(): String = serviceName?.let { name -> "$name (${host ?: address})" } ?: host ?: address

/**
 * Anthropic's own API, or any that answers as OpenAI's chat completions do: OpenAI, Mistral, OpenRouter,
 * Ollama, LM Studio; or the AI the admin of the user's Mealie set up there, which needs no key of Aroma's.
 */
enum class AiProvider { Anthropic, OpenAiCompatible, Mealie }

/** A service that answers as OpenAI's API does, by its [name] and the [address] of its API. */
data class CompatibleService(val name: String, val address: String)

/**
 * What an AI is asked to read: a recipe's words, photos of it, or a [recipe] to rework, written into
 * [language] where that is set. [source] is where the words come from, for the AI to know; the
 * [categories] and [tags] there are already are the ones it files the recipe under where they fit.
 */
data class AiRequest(
    val text: String = "",
    val photos: List<ByteArray> = emptyList(),
    val source: String? = null,
    val recipe: Recipe? = null,
    val language: String? = null,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
)

/** An AI that turns what it is given into a recipe. */
fun interface RecipeAi {
    /** The recipe in [request]; null where there is none to find. */
    suspend fun read(request: AiRequest): Recipe?
}
