package app.aroma.data.update

import android.content.Context
import app.aroma.data.AromaError
import app.aroma.data.TolerantJson
import app.aroma.data.await
import app.aroma.data.toFileError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

sealed interface UpdateState {
    /** Not checked since the app started. */
    data object Unknown : UpdateState

    data object Checking : UpdateState

    data object Current : UpdateState

    data class Available(val version: String, val apkUrl: String, val size: Long) : UpdateState

    data class Downloading(val update: Available, val progress: Float) : UpdateState

    data object Failed : UpdateState
}

/** What the user is told wherever they are in the app. */
sealed interface UpdateMessage {
    data class Found(val update: UpdateState.Available) : UpdateMessage

    data class Install(val apk: File) : UpdateMessage

    data class NotDownloaded(val update: UpdateState.Available, val deviceFull: Boolean) : UpdateMessage

    /** The file is another app, which Android would install beside Aroma. */
    data object NotAroma : UpdateMessage
}

/** Looks for a new version when the app starts, if the user wants that, or when they ask, never in the background. */
class Updates(
    private val http: OkHttpClient,
    private val currentVersion: String,
    private val folder: File,
    private val scope: CoroutineScope,
    private val isAroma: (File) -> Boolean,
    private val latestRelease: HttpUrl = "https://api.github.com/repos/hazymorning/Aroma/releases/latest".toHttpUrl(),
) {
    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.Unknown)
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    private val outbox = Channel<UpdateMessage>(Channel.BUFFERED)
    val messages: Flow<UpdateMessage> = outbox.receiveAsFlow()

    private val checkedAtStart = AtomicBoolean(false)

    /** Deletes earlier downloads too: by now they are installed or not wanted. */
    fun checkAtStart(enabled: suspend () -> Boolean) {
        if (!checkedAtStart.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            folder.deleteRecursively()
            if (!enabled()) return@launch
            val found = check()
            if (found is UpdateState.Available) outbox.send(UpdateMessage.Found(found))
        }
    }

    fun checkNow() {
        val current = mutableState.value
        if (current != UpdateState.Checking && current !is UpdateState.Downloading) scope.launch { check() }
    }

    fun install(update: UpdateState.Available) {
        if (mutableState.value is UpdateState.Downloading) return
        mutableState.value = UpdateState.Downloading(update, 0f)
        scope.launch(Dispatchers.IO) {
            val message =
                try {
                    val apk = download(update)
                    if (isAroma(apk)) UpdateMessage.Install(apk) else UpdateMessage.NotAroma.also { apk.delete() }
                } catch (error: IOException) {
                    // Half a download would keep a full phone full.
                    folder.deleteRecursively()
                    UpdateMessage.NotDownloaded(update, deviceFull = error.toFileError() is AromaError.DeviceFull)
                }
            mutableState.value = update
            outbox.send(message)
        }
    }

    private suspend fun check(): UpdateState {
        mutableState.value = UpdateState.Checking
        val found =
            try {
                latest()
            } catch (_: IOException) {
                UpdateState.Failed
            } catch (_: SerializationException) {
                UpdateState.Failed
            }
        mutableState.value = found
        return found
    }

    private suspend fun latest(): UpdateState {
        val request =
            Request
                .Builder()
                .url(latestRelease)
                .header("Accept", "application/vnd.github+json")
                .build()
        return http.newCall(request).await { response ->
            if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
            val release = TolerantJson.decodeFromString(Release.serializer(), response.body.string())
            val version = release.tag.removePrefix("v")
            val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
            if (apk != null && isNewer(version, currentVersion)) UpdateState.Available(version, apk.url, apk.size) else UpdateState.Current
        }
    }

    /** A download that was finished before is used again. */
    private suspend fun download(update: UpdateState.Available): File {
        val apk = File(folder, "Aroma-${update.version}.apk")
        if (apk.length() == update.size) return apk
        http.newCall(Request.Builder().url(update.apkUrl).build()).await { response ->
            if (!response.isSuccessful) throw IOException("GitHub answered ${response.code}")
            folder.deleteRecursively()
            folder.mkdirs()
            val source = response.body.source()
            var done = 0L
            apk.sink().buffer().use { file ->
                while (!source.exhausted()) {
                    source.request(update.size / 100)
                    done += source.buffer.size
                    if (done > MAX_BYTES) throw IOException("Larger than Aroma can be")
                    file.write(source.buffer, source.buffer.size)
                    mutableState.value = UpdateState.Downloading(update, (done.toFloat() / update.size).coerceAtMost(1f))
                }
            }
            if (done != update.size) throw IOException("Got $done of ${update.size} bytes")
        }
        return apk
    }

    @Serializable
    private class Release(
        @SerialName("tag_name") val tag: String,
        val assets: List<Asset> = emptyList(),
    )

    @Serializable
    private class Asset(
        val name: String,
        @SerialName("browser_download_url") val url: String,
        val size: Long,
    )

    private companion object {
        const val MAX_BYTES = 64L * 1024 * 1024
    }
}

/** Android itself refuses an Aroma that was not signed by the same developer. */
@Suppress("DEPRECATION")
internal fun Context.isAroma(apk: File): Boolean = packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName == packageName

private fun isNewer(version: String, installed: String): Boolean {
    val new = version.split('.').map { it.toIntOrNull() ?: 0 }
    val old = installed.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(i) { 0 } - old.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}
