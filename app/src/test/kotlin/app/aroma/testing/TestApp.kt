package app.aroma.testing

import androidx.room.Room
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.AppContainer
import app.aroma.AromaApplication
import app.aroma.data.local.AromaDatabase
import kotlinx.coroutines.cancel
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.UnknownHostException

class TestApp : AromaApplication() {
    override fun createContainer(): AppContainer {
        WorkManagerTestInitHelper.initializeTestWorkManager(this)
        val database = Room.inMemoryDatabaseBuilder(this, AromaDatabase::class.java).build()
        val offline = OkHttpClient.Builder().dns(Dns { throw UnknownHostException(it) }).build()
        return AppContainer(this, PlainCipher, database, SteppingClock(), offline)
    }

    override fun onTerminate() {
        super.onTerminate()
        container.scope.cancel()
    }
}
