package com.debox.app.player

import com.debox.app.AppContainer
import com.debox.app.data.Source
import com.debox.app.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.provider.DiscoveryDirectoryProvider
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import java.io.File

const val REPEAT_OFF = 0
const val REPEAT_ALL = 1
const val REPEAT_ONE = 2

data class PlayerState(
    val current: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = REPEAT_OFF,
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    val volume: Int = 80,
)

/** Lets vlcj find the VLC copy bundled with the DeBox installer. */
class BundledVlcProvider : DiscoveryDirectoryProvider {
    override fun priority(): Int = 1000
    override fun supported(): Boolean = true
    override fun directories(): Array<String> = listOfNotNull(bundledVlcDir()?.absolutePath).toTypedArray()
}

fun bundledVlcDir(): File? {
    val candidates = listOfNotNull(
        System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") },
        File("resources/windows/vlc"),
    )
    return candidates.firstOrNull { File(it, "libvlc.dll").exists() || File(it, "libvlc.so").exists() }
}

/** Audio player on top of libVLC (plays MP3, AAC, Opus, FLAC, HLS — everything the sources give). */
class Player(private val c: AppContainer) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    private val _state = MutableStateFlow(PlayerState(volume = c.settings.current.value.volume))
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** Null when VLC couldn't be loaded. */
    private var factory: MediaPlayerFactory? = null
    private var mp: MediaPlayer? = null
    var loadError: String? = null
        private set

    private var queue: List<Track> = emptyList()
    private var order: List<Int> = emptyList()   // play order (shuffled or not)
    private var pos = 0                           // position in [order]
    private var loadJob: Job? = null

    init {
        try {
            bundledVlcDir()?.let { dir ->
                val p = System.getProperty("jna.library.path")
                System.setProperty("jna.library.path", if (p.isNullOrBlank()) dir.absolutePath else p + File.pathSeparator + dir.absolutePath)
            }
            val f = MediaPlayerFactory("--no-video", "--quiet", "--intf=dummy", "--http-reconnect")
            val player = f.mediaPlayers().newMediaPlayer()
            player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun finished(mediaPlayer: MediaPlayer) {
                    scope.launch { onFinished() }
                }

                override fun error(mediaPlayer: MediaPlayer) {
                    scope.launch {
                        c.messages.tryEmit("Could not play the track")
                        if (pos < order.size - 1) next()
                    }
                }

                override fun playing(mediaPlayer: MediaPlayer) {
                    scope.launch { _state.update { it.copy(isPlaying = true, isBuffering = false) } }
                }

                override fun paused(mediaPlayer: MediaPlayer) {
                    scope.launch { _state.update { it.copy(isPlaying = false) } }
                }

                override fun stopped(mediaPlayer: MediaPlayer) {
                    scope.launch { _state.update { it.copy(isPlaying = false) } }
                }

                override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
                    scope.launch { _state.update { it.copy(isBuffering = newCache < 100f) } }
                }

                override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
                    scope.launch { _state.update { it.copy(durationMs = newLength.coerceAtLeast(0)) } }
                }
            })
            player.audio().setVolume(_state.value.volume)
            factory = f
            mp = player
        } catch (e: Throwable) {
            loadError = "VLC components were not found (${e.message ?: e.javaClass.simpleName}). Reinstall DeBox or install VLC 64-bit."
        }

        scope.launch {
            while (true) {
                delay(500)
                val p = mp ?: continue
                if (p.status().isPlaying) {
                    val t = p.status().time()
                    val len = p.status().length()
                    _state.update { it.copy(positionMs = t.coerceAtLeast(0), durationMs = if (len > 0) len else it.durationMs) }
                }
            }
        }
    }

    private fun publish() {
        val cur = order.getOrNull(pos)?.let { queue.getOrNull(it) }
        _state.update {
            it.copy(
                current = cur,
                queue = order.mapNotNull { i -> queue.getOrNull(i) },
                index = pos,
            )
        }
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        queue = tracks
        val start = startIndex.coerceIn(0, tracks.size - 1)
        order = if (shuffle) listOf(start) + tracks.indices.filter { it != start }.shuffled() else tracks.indices.toList()
        pos = if (shuffle) 0 else start
        _state.update { it.copy(shuffle = shuffle) }
        playCurrent()
    }

    fun playNext(track: Track) {
        if (queue.isEmpty()) { playQueue(listOf(track)); return }
        queue = queue + track
        val newIdx = queue.size - 1
        order = order.toMutableList().apply { add((pos + 1).coerceAtMost(size), newIdx) }
        publish()
        c.messages.tryEmit("Playing next")
    }

    fun addToQueue(track: Track) {
        if (queue.isEmpty()) { playQueue(listOf(track)); return }
        queue = queue + track
        order = order + (queue.size - 1)
        publish()
        c.messages.tryEmit("Added to queue")
    }

    fun skipTo(index: Int) {
        if (index !in order.indices) return
        pos = index
        playCurrent()
    }

    fun next() {
        if (order.isEmpty()) return
        if (pos < order.size - 1) { pos++; playCurrent() }
        else if (_state.value.repeatMode == REPEAT_ALL) { pos = 0; playCurrent() }
    }

    fun previous() {
        val p = mp ?: return
        if (p.status().time() > 3000 || pos == 0) {
            p.controls().setTime(0)
        } else {
            pos--
            playCurrent()
        }
    }

    private fun onFinished() {
        when {
            _state.value.repeatMode == REPEAT_ONE -> playCurrent()
            pos < order.size - 1 -> { pos++; playCurrent() }
            _state.value.repeatMode == REPEAT_ALL && order.isNotEmpty() -> { pos = 0; playCurrent() }
            else -> _state.update { it.copy(isPlaying = false, positionMs = 0) }
        }
    }

    fun togglePlay() {
        val p = mp ?: run { loadError?.let { c.messages.tryEmit(it) }; return }
        if (_state.value.current == null) return
        if (p.status().isPlaying) p.controls().pause() else p.controls().play()
    }

    fun seekTo(ms: Long) {
        mp?.controls()?.setTime(ms)
        _state.update { it.copy(positionMs = ms) }
    }

    fun toggleShuffle() {
        if (queue.isEmpty()) {
            _state.update { it.copy(shuffle = !it.shuffle) }
            return
        }
        val currentIdx = order.getOrNull(pos) ?: 0
        val nowShuffle = !_state.value.shuffle
        order = if (nowShuffle) listOf(currentIdx) + queue.indices.filter { it != currentIdx }.shuffled() else queue.indices.toList()
        pos = if (nowShuffle) 0 else currentIdx
        _state.update { it.copy(shuffle = nowShuffle) }
        publish()
    }

    fun cycleRepeat() {
        _state.update { it.copy(repeatMode = (it.repeatMode + 1) % 3) }
    }

    fun setVolume(v: Int) {
        val vol = v.coerceIn(0, 100)
        mp?.audio()?.setVolume(vol)
        _state.update { it.copy(volume = vol) }
        scope.launch { c.settings.setVolume(vol) }
    }

    fun stop() {
        loadJob?.cancel()
        mp?.controls()?.stop()
        queue = emptyList(); order = emptyList(); pos = 0
        _state.update { it.copy(current = null, isPlaying = false, queue = emptyList(), positionMs = 0, durationMs = 0) }
    }

    fun release() {
        runCatching { mp?.release() }
        runCatching { factory?.release() }
    }

    /** Works out what VLC should open for a track: a local file or a stream URL with the right headers. */
    private suspend fun resolve(t: Track): Pair<String, Array<String>> = withContext(Dispatchers.IO) {
        c.library.localFile(t.id)?.let { return@withContext it.absolutePath to emptyArray() }
        when (t.source) {
            Source.DEVICE, Source.LOCAL -> (t.streamUri ?: throw IllegalStateException("File not found")) to emptyArray()
            Source.SOUNDCLOUD -> c.soundCloud.streamUrl(t.id) to arrayOf(":http-user-agent=${com.debox.app.data.SoundCloudApi.UA}")
            Source.YOUTUBE -> c.newPipe.streamUrl(t.id) to arrayOf(
                ":http-user-agent=${YoutubeParsingHelper.getVisionOsUserAgent(null)}",
            )
            Source.BANDCAMP -> c.newPipe.streamUrl(t.id) to emptyArray()
            Source.AUDIUS -> c.api.streamUrl(t.id) to emptyArray()
        }
    }

    private fun playCurrent() {
        publish()
        val t = _state.value.current ?: return
        val p = mp
        if (p == null) {
            c.messages.tryEmit(loadError ?: "Player is not available")
            return
        }
        if (!c.online() && c.library.localFile(t.id) == null && t.source != Source.DEVICE && t.source != Source.LOCAL) {
            c.messages.tryEmit("No internet, and this track isn't downloaded")
            return
        }
        loadJob?.cancel()
        _state.update { it.copy(isBuffering = true, positionMs = 0, durationMs = t.durationSec * 1000L) }
        loadJob = scope.launch {
            try {
                val (mrl, options) = resolve(t)
                p.media().play(mrl, *options)
                c.userMusic.recordPlay(t)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isBuffering = false) }
                c.messages.tryEmit("Could not play: ${e.message ?: "unknown error"}")
                if (pos < order.size - 1) { delay(800); next() }
            }
        }
    }
}
