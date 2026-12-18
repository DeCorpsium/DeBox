package com.debox.app

import android.app.Application
import android.content.Context
import com.debox.app.data.AudiusApi
import com.debox.app.data.Catalog
import com.debox.app.data.CloudSync
import com.debox.app.data.NewPipeSource
import com.debox.app.data.SpotifyImporter
import com.debox.app.data.AuthRepository
import com.debox.app.data.ConnectivityObserver
import com.debox.app.data.LibraryRepository
import com.debox.app.data.SettingsRepository
import com.debox.app.data.SoundCloudApi
import com.debox.app.data.UserMusic
import com.debox.app.data.Recommender
import com.debox.app.data.ForYouFeed
import com.debox.app.data.db.AppDatabase
import com.debox.app.player.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.util.concurrent.TimeUnit

class DeBoxApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Simple dependency container for the app's whole lifetime. */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(context, appScope)
    val db = AppDatabase.build(context)

    /** Base client without interceptors (for APIs that set their own headers). */
    val baseHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Audius: Bearer token (if set).
     * YouTube: googlevideo streams require the User-Agent of the client they were issued for.
     */
    private val authInterceptor = Interceptor { chain ->
        val req = chain.request()
        val host = req.url.host
        val cfg = settings.config.value
        val audiusHost = runCatching { java.net.URI(cfg.host).host }.getOrNull()
        when {
            host.endsWith("googlevideo.com") -> {
                val url = req.url.toString()
                val b = req.newBuilder()
                if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
                    b.header("User-Agent", SoundCloudApi.UA)
                        .header("Origin", "https://www.youtube.com")
                        .header("Referer", "https://www.youtube.com/")
                } else {
                    b.header("User-Agent", YoutubeParsingHelper.getVisionOsUserAgent(null))
                }
                chain.proceed(b.build())
            }
            cfg.bearer.isNotBlank() && host == audiusHost ->
                chain.proceed(req.newBuilder().header("Authorization", "Bearer ${cfg.bearer}").build())
            else -> chain.proceed(req)
        }
    }

    val http: OkHttpClient = baseHttp.newBuilder().addInterceptor(authInterceptor).build()

    val api = AudiusApi(http, settings)
    val soundCloud = SoundCloudApi(baseHttp, settings)
    val newPipe = NewPipeSource(baseHttp, http)
    val catalog = Catalog(api, soundCloud, newPipe)
    val spotify = SpotifyImporter(baseHttp)
    val auth = AuthRepository(context, db.userDao(), settings)
    val library = LibraryRepository(context, db.libraryDao())

    /** Liked songs, your playlists, listening history. */
    val userMusic = UserMusic(context, db.libraryDao(), appScope)
    val recommender = Recommender(catalog, newPipe)
    val forYou = ForYouFeed(
        scope = appScope,
        recommender = recommender,
        userMusic = userMusic,
        ownTracks = {
            val dao = db.libraryDao()
            val liked = dao.getPlaylistTracks(UserMusic.LIKED_ID).map { it.toTrack() }
            val own = dao.allPlaylists().filter { it.id.startsWith(UserMusic.USER_PREFIX) }
                .flatMap { p -> dao.getPlaylistTracks(p.id).map { it.toTrack() } }
            liked to own
        },
        fallbackSource = { settings.source.value },
    )
    val connectivity = ConnectivityObserver(context, appScope)

    /** Short messages for the Snackbar. */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    val player: PlayerConnection by lazy { PlayerConnection(context, this) }

    /** Cloud sync of playlists and settings through the Firebase account. */
    val cloudSync = CloudSync(appScope, db.libraryDao(), library, settings, context, baseHttp).also { it.start() }
}

val Context.container: AppContainer
    get() = (applicationContext as DeBoxApp).container
