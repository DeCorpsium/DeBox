package com.debox.app

import com.debox.app.data.AudiusApi
import com.debox.app.data.AuthService
import com.debox.app.data.Catalog
import com.debox.app.data.CloudSync
import com.debox.app.data.Downloads
import com.debox.app.data.Library
import com.debox.app.data.NewPipeSource
import com.debox.app.data.SettingsRepository
import com.debox.app.data.SoundCloudApi
import com.debox.app.data.SpotifyImporter
import com.debox.app.data.UserMusic
import com.debox.app.data.Recommender
import com.debox.app.data.ForYouFeed
import com.debox.app.player.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.util.concurrent.TimeUnit

/** All app services, created once at start. */
class AppContainer {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(scope)

    val baseHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** Audius Bearer token; YouTube streams need the User-Agent of the client they were issued for. */
    private val interceptor = Interceptor { chain ->
        val req = chain.request()
        val host = req.url.host
        val cfg = settings.config.value
        val audiusHost = runCatching { java.net.URI(cfg.host).host }.getOrNull()
        when {
            host.endsWith("googlevideo.com") -> {
                val b = req.newBuilder()
                if (YoutubeParsingHelper.isWebStreamingUrl(req.url.toString())) {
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

    val http: OkHttpClient = baseHttp.newBuilder().addInterceptor(interceptor).build()

    val api = AudiusApi(http, settings)
    val soundCloud = SoundCloudApi(baseHttp, settings)
    val newPipe = NewPipeSource(baseHttp, http)
    val catalog = Catalog(api, soundCloud, newPipe)
    val spotify = SpotifyImporter(baseHttp)
    val library = Library(scope)

    /** Liked songs, your playlists, listening history + "For you" recommendations. */
    val userMusic = UserMusic(library, scope)
    val recommender = Recommender(catalog, newPipe)
    val forYou = ForYouFeed(
        scope = scope,
        recommender = recommender,
        userMusic = userMusic,
        ownTracks = { userMusic.ownTracks() },
        fallbackSource = { settings.source.value },
    )

    /** Short messages for the snackbar. */
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    val downloads = Downloads(scope, library, http, api, soundCloud, newPipe) { messages.tryEmit(it) }
    val auth = AuthService(baseHttp, settings)
    val cloudSync = CloudSync(scope, library, downloads, settings, auth, baseHttp).also { it.start() }

    val player: Player by lazy { Player(this) }

    // ---------- Connectivity ----------

    private val _online = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _online
    fun online() = _online.value

    init {
        scope.launch {
            val client = baseHttp.newBuilder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
            while (true) {
                _online.value = runCatching {
                    client.newCall(Request.Builder().url("https://clients3.google.com/generate_204").build()).execute()
                        .use { it.code in 200..399 }
                }.getOrDefault(false)
                delay(if (_online.value) 30_000 else 8_000)
            }
        }
    }
}
