package app.aroma.testing

import androidx.room.Room
import app.aroma.AppContainer
import app.aroma.AromaApplication
import app.aroma.data.local.AromaDatabase

/**
 * The app as it starts on a phone, with stand-ins only for what a test cannot have: the Keystore,
 * and a database file, kept in memory instead. Its data is kept by a [SteppingClock]. Tests name it
 * in `@Config(application = TestApp::class)`.
 */
class TestApp : AromaApplication() {
    lateinit var database: AromaDatabase
        private set

    override fun createContainer(): AppContainer {
        database = Room.inMemoryDatabaseBuilder(this, AromaDatabase::class.java).build()
        return AppContainer(this, PlainCipher, database, SteppingClock())
    }
}
