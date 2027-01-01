package app.aroma

import android.app.Application
import android.content.Context
import app.aroma.data.backup.BackupNotifications
import app.aroma.data.photo.PhotoFetcher
import app.aroma.feature.editor.ImportNotifications
import app.aroma.timer.TimerNotifications
import app.aroma.widget.Widgets
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache

val Context.appContainer: AppContainer get() = (applicationContext as AromaApplication).container

open class AromaApplication :
    Application(),
    SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    protected open fun createContainer(): AppContainer = AppContainer(this)

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        container.settings.restoreLanguage()
        TimerNotifications.createChannels(this)
        ImportNotifications.createChannel(this)
        BackupNotifications.createChannel(this)
        Widgets.follow(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader
            .Builder(context)
            .components {
                add(PhotoFetcher.Factory(container.photos))
                add(PhotoFetcher.Key)
            }.memoryCache { MemoryCache.Builder().maxSizePercent(context, PHOTOS_IN_MEMORY).build() }
            .diskCache(null)
            .build()

    private companion object {
        /** Room for all the photos of the tabs, so that going back and forth reads none of them again. */
        const val PHOTOS_IN_MEMORY = 0.3
    }
}
