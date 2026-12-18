package com.debox.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * "For you" recommendations built from what you listened to and liked:
 *  - your favourite artists are scored (plays, how recent, likes, your playlists);
 *  - for each of them DeBox searches new songs on the source you usually listen to them on;
 *  - YouTube "related" songs of your most played tracks bring in artists you don't know yet.
 * Nothing leaves the device except ordinary search requests.
 */
class Recommender(
    private val catalog: Catalog,
    private val newPipe: NewPipeSource,
) {
    data class ArtistRow(val artist: String, val tracks: List<Track>)

    data class ForYou(
        /** Mixed list of new songs (not heard before). */
        val mix: List<Track> = emptyList(),
        /** "Because you like X" rows. */
        val artists: List<ArtistRow> = emptyList(),
        /** Songs from artists you haven't listened to yet. */
        val discover: List<Track> = emptyList(),
        /** Recently played (for the "Jump back in" row). */
        val recent: List<Track> = emptyList(),
        /** You listened/liked too little yet. */
        val notEnoughData: Boolean = false,
    )

    private class ArtistScore(val name: String) {
        var score = 0.0
        val sources = mutableMapOf<Source, Double>()
        val seeds = mutableListOf<Pair<Track, Double>>()
    }

    suspend fun build(
        history: List<HistoryEntry>,
        liked: List<Track>,
        own: List<Track>,
        fallback: Source,
        now: Long = System.currentTimeMillis(),
    ): ForYou = coroutineScope {
        val recent = history.take(20).map { it.toTrack() }
        val known = (history.map { it.id } + liked.map { it.id } + own.map { it.id }).toSet()
        val knownSongs = (history.map { songKey(it.artist, it.title) } + liked.map { songKey(it.artist, it.title) }).toSet()

        // 1) Score artists
        val artists = mutableMapOf<String, ArtistScore>()
        fun add(t: Track, w: Double) {
            val name = primaryArtist(t.artist) ?: return
            val a = artists.getOrPut(name.lowercase()) { ArtistScore(name) }
            a.score += w
            if (t.source in ONLINE_SOURCES) a.sources[t.source] = (a.sources[t.source] ?: 0.0) + w
            a.seeds += t to w
        }
        for (h in history) {
            val ageDays = (now - h.last).coerceAtLeast(0) / 86_400_000.0
            add(h.toTrack(), h.plays.coerceAtMost(20) * exp(-ageDays / 30.0))
        }
        liked.forEach { add(it, 3.0) }
        own.forEach { add(it, 1.0) }

        val top = artists.values.filter { it.score > 0.3 }.sortedByDescending { it.score }.take(6)
        if (top.isEmpty()) return@coroutineScope ForYou(recent = recent, notEnoughData = true)

        // 2) New songs from each favourite artist (in parallel, each with a time limit)
        val rows = top.map { a ->
            async {
                val src = a.sources.maxByOrNull { it.value }?.key ?: fallback
                val found = withTimeoutOrNull(15_000) {
                    runCatching { catalog.searchTracks(src, a.name, limit = 25) }.getOrNull()
                }.orEmpty()
                val byArtist = found.filter { matchesArtist(it, a.name) }
                val list = (if (byArtist.size >= 3) byArtist else found.take(10))
                    .distinctBy { songKey(it.artist, it.title) }
                // New songs first, then the ones you already know
                val (fresh, heard) = list.partition { it.id !in known && songKey(it.artist, it.title) !in knownSongs }
                a to (fresh + heard).take(15)
            }
        }.awaitAll().filter { it.second.isNotEmpty() }

        // 3) Discover: YouTube "related" for your most played YouTube songs
        val seedsForRelated = history
            .filter { it.id.startsWith("youtube:video:") }
            .sortedByDescending { it.plays * exp(-((now - it.last).coerceAtLeast(0) / 86_400_000.0) / 30.0) }
            .take(3)
        val topNames = top.map { it.name.lowercase() }.toSet()
        val discover = seedsForRelated.map { h ->
            async { withTimeoutOrNull(15_000) { runCatching { newPipe.related(h.id) }.getOrNull() }.orEmpty() }
        }.awaitAll().flatten()
            .filter { it.id !in known && songKey(it.artist, it.title) !in knownSongs }
            .filter { (primaryArtist(it.artist)?.lowercase() ?: "") !in topNames }
            .distinctBy { songKey(it.artist, it.title) }
            .let { interleaveByArtist(it) }
            .take(20)

        // 4) The mix: favourite artists get more places; songs you haven't heard only
        if (rows.isEmpty() && discover.isEmpty()) return@coroutineScope ForYou(recent = recent)
        val maxScore = rows.maxOfOrNull { it.first.score } ?: 1.0
        val pools = rows.map { (a, tracks) ->
            val quota = max(2, (6 * a.score / maxScore).roundToInt())
            tracks.filter { it.id !in known && songKey(it.artist, it.title) !in knownSongs }.take(quota).toMutableList()
        }.toMutableList()
        val discoverPool = discover.take(8).toMutableList()
        val mix = mutableListOf<Track>()
        while (mix.size < 30 && (pools.any { it.isNotEmpty() } || discoverPool.isNotEmpty())) {
            for (p in pools) if (p.isNotEmpty()) mix += p.removeAt(0)
            if (discoverPool.isNotEmpty()) mix += discoverPool.removeAt(0)
        }
        // Same order all day, different tomorrow
        val day = Calendar.getInstance().let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
        val shuffled = mix.distinctBy { it.id }.shuffled(kotlin.random.Random(day))

        ForYou(
            mix = shuffled,
            artists = rows.map { (a, t) -> ArtistRow(a.name, t) },
            discover = discover,
            recent = recent,
            notEnoughData = false,
        )
    }

    private fun interleaveByArtist(list: List<Track>): List<Track> {
        val groups = list.groupBy { primaryArtist(it.artist)?.lowercase() ?: it.artist }.values.map { it.toMutableList() }
        val out = mutableListOf<Track>()
        while (groups.any { it.isNotEmpty() }) groups.forEach { if (it.isNotEmpty()) out += it.removeAt(0) }
        return out
    }

    companion object {
        private val SPLIT = Regex("""\s*(?:,|;|&|/|\bx\b|\bfeat\.?|\bft\.?|\bfeaturing\b|\bvs\.?|\bwith\b)\s*""", RegexOption.IGNORE_CASE)
        private val JUNK = setOf("", "unknown artist", "<unknown>", "various artists", "youtube", "soundcloud", "bandcamp", "audius")

        /** "Artist feat. Other" → "Artist"; drops YouTube's " - Topic" / "VEVO". */
        fun primaryArtist(raw: String): String? {
            val first = raw.split(SPLIT).firstOrNull()?.trim().orEmpty()
                .removeSuffix(" - Topic").replace(Regex("VEVO$", RegexOption.IGNORE_CASE), "").trim()
            return first.takeUnless { it.lowercase() in JUNK || it.length < 2 }
        }

        fun matchesArtist(t: Track, artist: String): Boolean {
            val a = artist.lowercase()
            return primaryArtist(t.artist)?.lowercase() == a ||
                t.artist.lowercase().contains(a) ||
                t.title.lowercase().startsWith("$a -")
        }

        /** Same song from different uploads → same key. */
        fun songKey(artist: String, title: String): String {
            val t = title.lowercase()
                .replace(Regex("""[(\[].*?[)\]]"""), "")
                .replace(Regex("""\b(official|video|audio|lyrics?|music|clip|hd|4k|remastered)\b"""), "")
                .substringAfter(" - ")
                .replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
            return (primaryArtist(artist)?.lowercase() ?: "") + "|" + t
        }
    }
}

/**
 * Keeps the "For you" recommendations for the home screen. Rebuilt when they get old (6 h)
 * or after you've listened to a few new songs.
 */
class ForYouFeed(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val recommender: Recommender,
    private val userMusic: UserMusic,
    private val ownTracks: suspend () -> Pair<List<Track>, List<Track>>,
    private val fallbackSource: () -> Source,
) {
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(Recommender.ForYou())
    val state: kotlinx.coroutines.flow.StateFlow<Recommender.ForYou> = _state
    private val _loading = kotlinx.coroutines.flow.MutableStateFlow(false)
    val loading: kotlinx.coroutines.flow.StateFlow<Boolean> = _loading

    private var builtAt = 0L
    private var builtWithPlays = -1
    private var job: kotlinx.coroutines.Job? = null

    /** Refreshes if needed ([force] = the refresh button). */
    fun refresh(force: Boolean = false) {
        val plays = userMusic.history.value.sumOf { it.plays }
        val stale = System.currentTimeMillis() - builtAt > 6 * 3_600_000L
        if (!force && !stale && plays - builtWithPlays < 5 && builtWithPlays >= 0) {
            // Still fresh: just update "Jump back in"
            _state.value = _state.value.copy(recent = userMusic.history.value.take(20).map { it.toTrack() })
            return
        }
        if (job?.isActive == true) return
        job = scope.launch {
            _loading.value = true
            try {
                val (liked, own) = ownTracks()
                val result = recommender.build(userMusic.history.value, liked, own, fallbackSource())
                _state.value = result
                if (result.mix.isNotEmpty() || result.artists.isNotEmpty() || result.notEnoughData) {
                    builtAt = System.currentTimeMillis()
                    builtWithPlays = plays
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                _loading.value = false
            }
        }
    }
}
