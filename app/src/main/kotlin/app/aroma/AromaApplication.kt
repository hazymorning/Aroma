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

/** The app's container, from any of its contexts. */
val Context.appContainer: AppContainer get() = (applicationContext as AromaApplication).container

open class AromaApplication :
    Application(),
    SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    /** Overridden by the test app to swap in fakes for device-only dependencies. */
    protected open fun createContainer(): AppContainer = AppContainer(this)

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        container.settings.restoreLanguage()
        TimerNotifications.createChannel(this)
        ImportNotifications.createChannel(this)
        BackupNotifications.createChannel(this)
        Widgets.follow(this, container)
    }

    /** No disk cache, as the photo store already keeps every photo on disk in the sizes shown. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader
            .Builder(context)
            .components {
                add(PhotoFetcher.Factory(container.photos))
                add(PhotoFetcher.Key)
            }.diskCache(null)
            .build()
}
