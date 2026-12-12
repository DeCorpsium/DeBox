package com.debox.app

import android.app.Application
import android.content.Context
import com.debox.app.data.AudiusApi
import com.debox.app.data.AuthRepository
import com.debox.app.data.ConnectivityObserver
import com.debox.app.data.LibraryRepository
import com.debox.app.data.SettingsRepository
import com.debox.app.data.db.AppDatabase
import com.debox.app.player.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class DeBoxApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Простий контейнер залежностей на весь час життя застосунку. */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(context, appScope)
    val db = AppDatabase.build(context)

    /** Додає Bearer-токен (якщо задано в налаштуваннях) до запитів на хост API. */
    private val authInterceptor = Interceptor { chain ->
        val cfg = settings.config.value
        val req = chain.request()
        val apiHost = runCatching { java.net.URI(cfg.host).host }.getOrNull()
        if (cfg.bearer.isNotBlank() && req.url.host == apiHost) {
            chain.proceed(req.newBuilder().header("Authorization", "Bearer ${cfg.bearer}").build())
        } else chain.proceed(req)
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor(authInterceptor)
        .build()

    val api = AudiusApi(http, settings)
    val auth = AuthRepository(db.userDao(), settings)
    val library = LibraryRepository(context, db.libraryDao())
    val connectivity = ConnectivityObserver(context, appScope)

    /** Короткі повідомлення для Snackbar. */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    val player: PlayerConnection by lazy { PlayerConnection(context, this) }
}

val Context.container: AppContainer
    get() = (applicationContext as DeBoxApp).container
