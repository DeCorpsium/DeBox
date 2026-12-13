package com.debox.app.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.debox.app.container
import com.debox.app.ui.MainActivity
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.IOException

/** Background playback service: music plays with the screen off, with controls in the notification shade. */
class PlaybackService : MediaSessionService() {

    companion object {
        /** Internal scheme for SoundCloud tracks: the real stream URL is resolved only right before playback. */
        const val SC_SCHEME = "debox-sc"

        fun soundCloudUri(urn: String): Uri =
            Uri.Builder().scheme(SC_SCHEME).authority("stream").appendPath(urn).appendPath("index.m3u8").build()

        /** YouTube Music / Bandcamp: direct audio stream, resolved right before playback. */
        const val NP_SCHEME = "debox-np"

        fun newPipeUri(id: String): Uri =
            Uri.Builder().scheme(NP_SCHEME).authority("stream").appendPath(id).build()
    }

    private var session: MediaSession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val c = container
        val upstream = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(c.http))
        val resolving = ResolvingDataSource.Factory(upstream) { spec ->
            if (spec.uri.scheme == SC_SCHEME) {
                val urn = spec.uri.pathSegments.firstOrNull() ?: throw IOException("Missing track id")
                val url = try {
                    runBlocking(Dispatchers.IO) { c.soundCloud.streamUrl(urn) }
                } catch (e: Exception) {
                    throw IOException("SoundCloud: ${e.message}", e)
                }
                spec.withUri(Uri.parse(url))
            } else if (spec.uri.scheme == NP_SCHEME) {
                val id = spec.uri.pathSegments.firstOrNull() ?: throw IOException("Missing track id")
                val url = try {
                    runBlocking(Dispatchers.IO) { c.newPipe.streamUrl(id) }
                } catch (e: Exception) {
                    throw IOException("Stream: ${e.message}", e)
                }
                spec.withUri(Uri.parse(url))
            } else spec
        }

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(object : MediaSession.Callback {
                // Restore the URI, because it may be dropped when passed from the controller.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> {
                    val resolved = mediaItems.map { item ->
                        val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
                        if (uri != null) {
                            val b = item.buildUpon().setUri(uri)
                            if (uri.scheme == SC_SCHEME) b.setMimeType(MimeTypes.APPLICATION_M3U8)
                            b.build()
                        } else item
                    }.toMutableList()
                    return Futures.immediateFuture(resolved)
                }
            })
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
