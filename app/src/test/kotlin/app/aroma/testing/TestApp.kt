package app.aroma.testing

import androidx.room.Room
import app.aroma.AppContainer
import app.aroma.AromaApplication
import app.aroma.data.local.AromaDatabase
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.UnknownHostException

/** The app with an in-memory database, no Keystore, and failing DNS so only IP-addressed test servers answer. */
class TestApp : AromaApplication() {
    lateinit var database: AromaDatabase
        private set

    override fun createContainer(): AppContainer {
        database = Room.inMemoryDatabaseBuilder(this, AromaDatabase::class.java).build()
        val offline = OkHttpClient.Builder().dns(Dns { throw UnknownHostException(it) }).build()
        return AppContainer(this, PlainCipher, database, SteppingClock(), offline)
    }
}
