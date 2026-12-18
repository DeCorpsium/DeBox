package com.debox.app.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.debox.app.AppContainer
import com.debox.app.data.Source
import com.debox.app.data.Track
import com.debox.app.data.sourceOfId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import java.io.File

data class PlayerState(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
)

/** Wrapper around MediaController for the UI. */
class PlayerConnection(private val context: Context, private val c: AppContainer) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync()

        override fun onPlayerError(error: PlaybackException) {
            c.messages.tryEmit("Could not play the track")
            val p = controller ?: return
            if (p.hasNextMediaItem()) {
                p.seekToNextMediaItem()
                p.prepare()
                p.play()
            }
        }
    }

    init {
        scope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val ctrl = MediaController.Builder(context, token).buildAsync().await()
            ctrl.addListener(listener)
            controller = ctrl
            pending.forEach { it(ctrl) }
            pending.clear()
            sync()
            while (true) {
                delay(500)
                val p = controller ?: continue
                if (p.isPlaying) {
                    _state.update {
                        it.copy(positionMs = p.currentPosition, durationMs = p.duration.coerceAtLeast(0))
                    }
                }
            }
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        val ctrl = controller
        if (ctrl != null) block(ctrl) else pending += block
    }

    /** Last track written to the listening history (so one play counts once). */
    private var lastRecorded: String? = null

    private fun sync() {
        val p = controller ?: return
        p.currentMediaItem?.toTrack()?.let { cur ->
            if (cur.id != lastRecorded && p.playWhenReady) {
                lastRecorded = cur.id
                c.userMusic.recordPlay(cur)
            }
        }
        val queue = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).toTrack() }
        _state.value = PlayerState(
            current = p.currentMediaItem?.toTrack(),
            isPlaying = p.isPlaying,
            isBuffering = p.playbackState == Player.STATE_BUFFERING,
            positionMs = p.currentPosition,
            durationMs = p.duration.coerceAtLeast(0),
            shuffle = p.shuffleModeEnabled,
            repeatMode = p.repeatMode,
            queue = queue,
            index = p.currentMediaItemIndex,
        )
    }

    /** Play a list starting from a given track. Offline — only downloads and music on the phone. */
    fun playQueue(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        scope.launch {
            val startTrack = tracks.getOrNull(startIndex) ?: tracks.first()
            val local = c.library.localFiles(tracks.map { it.id })
            val online = c.connectivity.isOnline.value
            val playable = if (online) tracks else tracks.filter {
                local.containsKey(it.id) || it.source == Source.DEVICE
            }
            if (playable.isEmpty()) {
                c.messages.tryEmit("No network, and these tracks aren't downloaded")
                return@launch
            }
            val items = playable.map { buildItem(it, local[it.id]?.filePath, local[it.id]?.artPath) }
            val start = playable.indexOfFirst { it.id == startTrack.id }.coerceAtLeast(0)
            withController { p ->
                p.shuffleModeEnabled = shuffle
                p.setMediaItems(items, start, 0L)
                p.prepare()
                p.play()
            }
        }
    }

    fun playNext(track: Track) = enqueue(track, next = true)
    fun addToQueue(track: Track) = enqueue(track, next = false)

    private fun enqueue(track: Track, next: Boolean) {
        scope.launch {
            val local = c.library.localFiles(listOf(track.id))[track.id]
            if (local == null && track.source != Source.DEVICE && !c.connectivity.isOnline.value) {
                c.messages.tryEmit("The track isn't downloaded and there's no network")
                return@launch
            }
            val item = buildItem(track, local?.filePath, local?.artPath)
            withController { p ->
                if (p.mediaItemCount == 0) {
                    p.setMediaItem(item)
                    p.prepare()
                    p.play()
                } else if (next) {
                    p.addMediaItem(p.currentMediaItemIndex + 1, item)
                } else {
                    p.addMediaItem(item)
                }
                c.messages.tryEmit(if (next) "Playing next" else "Added to queue")
            }
        }
    }

    fun togglePlay() = withController {
        if (it.isPlaying) it.pause() else {
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            it.play()
        }
    }
    fun next() = withController { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController {
        it.seekTo(ms)
        _state.update { s -> s.copy(positionMs = ms) }
    }
    fun skipTo(index: Int) = withController { it.seekToDefaultPosition(index); it.play() }
    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
    fun stop() = withController { it.stop(); it.clearMediaItems() }

    private fun buildItem(t: Track, filePath: String?, artPath: String?): MediaItem {
        val uri: Uri = when {
            filePath != null -> Uri.fromFile(File(filePath))
            t.source == Source.DEVICE && t.streamUri != null -> Uri.parse(t.streamUri)
            t.source == Source.SOUNDCLOUD -> PlaybackService.soundCloudUri(t.id)
            t.source == Source.YOUTUBE || t.source == Source.BANDCAMP -> PlaybackService.newPipeUri(t.id)
            else -> Uri.parse(c.api.streamUrl(t.id))
        }
        val art: Uri? = when {
            artPath != null && File(artPath).exists() -> Uri.fromFile(File(artPath))
            t.artworkUrl != null -> Uri.parse(t.artworkUrl)
            else -> null
        }
        val builder = MediaItem.Builder()
            .setMediaId(t.id)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.artist)
                    .setArtworkUri(art)
                    .setExtras(
                        bundleOf(
                            EXTRA_DURATION to t.durationSec,
                            EXTRA_SOURCE to t.source.name,
                            EXTRA_LINK to t.permalink,
                            EXTRA_STREAM to t.streamUri,
                        )
                    )
                    .build()
            )
        if (t.source == Source.SOUNDCLOUD && filePath == null) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        return builder.build()
    }

    private fun sourceOf(item: MediaItem): Source =
        item.mediaMetadata.extras?.getString(EXTRA_SOURCE)?.let { name -> runCatching { Source.valueOf(name) }.getOrNull() }
            ?: sourceOfId(item.mediaId)

    private fun MediaItem.toTrack() = Track(
        id = mediaId,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        artworkUrl = mediaMetadata.artworkUri?.toString(),
        durationSec = mediaMetadata.extras?.getInt(EXTRA_DURATION) ?: 0,
        source = sourceOf(this),
        permalink = mediaMetadata.extras?.getString(EXTRA_LINK),
        streamUri = mediaMetadata.extras?.getString(EXTRA_STREAM),
    )

    private companion object {
        const val EXTRA_DURATION = "debox_duration"
        const val EXTRA_SOURCE = "debox_source"
        const val EXTRA_LINK = "debox_link"
        const val EXTRA_STREAM = "debox_stream"
    }
}
