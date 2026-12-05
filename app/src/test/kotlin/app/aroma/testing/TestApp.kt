package app.aroma.testing

import androidx.room.Room
import app.aroma.AppContainer
import app.aroma.AromaApplication
import app.aroma.data.local.AromaDatabase
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.UnknownHostException

/**
 * The app as it starts on a phone, with stand-ins only for what a test cannot have: the Keystore,
 * a database file, kept in memory instead, and the internet, which no name leads to, as on a phone
 * without a connection; a test server on this machine answers by its address. Its data is kept by a
 * [SteppingClock]. Tests name it in `@Config(application = TestApp::class)`.
 */
class TestApp : AromaApplication() {
    lateinit var database: AromaDatabase
        private set

    override fun createContainer(): AppContainer {
        database = Room.inMemoryDatabaseBuilder(this, AromaDatabase::class.java).build()
        val offline = OkHttpClient.Builder().dns(Dns { throw UnknownHostException(it) }).build()
        return AppContainer(this, PlainCipher, database, SteppingClock(), offline)
    }
}
