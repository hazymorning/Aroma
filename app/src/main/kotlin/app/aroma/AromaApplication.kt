package app.aroma

import android.app.Application
import app.aroma.data.backup.BackupNotifications
import app.aroma.data.photo.PhotoFetcher
import app.aroma.feature.editor.ImportNotifications
import app.aroma.timer.TimerNotifications
import app.aroma.widget.Widgets
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader

open class AromaApplication :
    Application(),
    SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    /** The app's long-lived objects; a test's app builds them on stand-ins for what only a phone has. */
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

    /**
     * Images are the recipes' photos, which the phone keeps itself in the sizes it shows: the loader
     * reads them from there and keeps no copies of its own on disk.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader
            .Builder(context)
            .components {
                add(PhotoFetcher.Factory(container.photos))
                add(PhotoFetcher.Key)
            }.diskCache(null)
            .build()
}
