package com.debox.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a track comes from. */
enum class Source { AUDIUS, SOUNDCLOUD, YOUTUBE, BANDCAMP, LOCAL, DEVICE }

/** Sources you can search and save music from (same order as the switch). */
val ONLINE_SOURCES = listOf(Source.YOUTUBE, Source.SOUNDCLOUD, Source.AUDIUS, Source.BANDCAMP)

val Source.title: String
    get() = when (this) {
        Source.AUDIUS -> "Audius"
        Source.SOUNDCLOUD -> "SoundCloud"
        Source.YOUTUBE -> "YouTube Music"
        Source.BANDCAMP -> "Bandcamp"
        Source.LOCAL -> "Imported file"
        Source.DEVICE -> "On this phone"
    }

/** Whether tracks from this source can be saved to the phone. */
val Source.downloadable: Boolean get() = this != Source.LOCAL && this != Source.DEVICE

fun sourceOfId(id: String): Source = when {
    id.startsWith("soundcloud:") -> Source.SOUNDCLOUD
    id.startsWith("youtube:") -> Source.YOUTUBE
    id.startsWith("bandcamp:") -> Source.BANDCAMP
    id.startsWith("local:") -> Source.LOCAL
    id.startsWith("device:") -> Source.DEVICE
    else -> Source.AUDIUS
}

/** A track as used by the UI and the player. */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationSec: Int,
    val source: Source = sourceOfId(id),
    /** Link to the track page on its source site. */
    val permalink: String? = null,
    /** content:// for music stored on the phone. */
    val streamUri: String? = null,
)

data class Playlist(
    val id: String,
    val name: String,
    val owner: String,
    val artworkUrl: String?,
    val trackCount: Int,
    val description: String? = null,
    val source: Source = sourceOfId(id),
    val permalink: String? = null,
)

// ---------- Audius API responses ----------

@Serializable
data class DataResponse<T>(val data: T)

@Serializable
data class ApiArtwork(
    @SerialName("150x150") val small: String? = null,
    @SerialName("480x480") val medium: String? = null,
    @SerialName("1000x1000") val large: String? = null,
) {
    fun best(): String? = medium ?: large ?: small
}

@Serializable
data class ApiUser(
    val id: String = "",
    val name: String = "",
    val handle: String = "",
)

@Serializable
data class ApiTrack(
    val id: String,
    val title: String = "",
    val duration: Int = 0,
    val artwork: ApiArtwork? = null,
    val user: ApiUser? = null,
    @SerialName("is_streamable") val isStreamable: Boolean? = null,
) {
    fun toTrack() = Track(
        id = id,
        title = title.ifBlank { "Untitled" },
        artist = user?.let { u -> u.name.ifBlank { u.handle } }?.ifBlank { null } ?: "Unknown artist",
        artworkUrl = artwork?.best(),
        durationSec = duration,
        source = Source.AUDIUS,
    )
}

@Serializable
data class ApiPlaylist(
    val id: String,
    @SerialName("playlist_name") val name: String = "",
    val artwork: ApiArtwork? = null,
    val user: ApiUser? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    val description: String? = null,
) {
    fun toPlaylist() = Playlist(
        id = id,
        name = name.ifBlank { "Playlist" },
        owner = user?.let { u -> u.name.ifBlank { u.handle } }.orEmpty(),
        artworkUrl = artwork?.best(),
        trackCount = trackCount,
        description = description,
        source = Source.AUDIUS,
    )
}

// ---------- SoundCloud responses (unofficial api-v2, as used by soundcloud.com) ----------

@Serializable
data class ScCollection<T>(
    val collection: List<T> = emptyList(),
    @SerialName("next_href") val nextHref: String? = null,
)

@Serializable
data class ScUser(
    val username: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class ScFormat(
    val protocol: String = "",
    @SerialName("mime_type") val mimeType: String = "",
)

@Serializable
data class ScTranscoding(
    val url: String? = null,
    val preset: String = "",
    val snipped: Boolean = false,
    val format: ScFormat = ScFormat(),
    val quality: String? = null,
)

@Serializable
data class ScMedia(val transcodings: List<ScTranscoding> = emptyList())

@Serializable
data class ScTrack(
    val id: Long = 0,
    val title: String = "",
    val duration: Long = 0,
    @SerialName("full_duration") val fullDuration: Long = 0,
    @SerialName("artwork_url") val artworkUrl: String? = null,
    val user: ScUser? = null,
    @SerialName("permalink_url") val permalinkUrl: String? = null,
    val policy: String? = null,
    val media: ScMedia? = null,
    val kind: String? = null,
) {
    /** In playlists SoundCloud returns "stubs" with only an id — they must be fetched separately. */
    val isStub: Boolean get() = title.isBlank()

    fun toTrack(): Track = Track(
        id = "soundcloud:tracks:$id",
        title = title.ifBlank { "Untitled" },
        artist = user?.username?.ifBlank { null } ?: "SoundCloud",
        artworkUrl = scArtwork(artworkUrl ?: user?.avatarUrl),
        durationSec = ((if (fullDuration > 0) fullDuration else duration) / 1000).toInt(),
        source = Source.SOUNDCLOUD,
        permalink = permalinkUrl,
    )
}

@Serializable
data class ScPlaylist(
    val id: Long = 0,
    val title: String = "",
    @SerialName("artwork_url") val artworkUrl: String? = null,
    val user: ScUser? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("permalink_url") val permalinkUrl: String? = null,
    val tracks: List<ScTrack> = emptyList(),
    val kind: String? = null,
) {
    fun toPlaylist(): Playlist = Playlist(
        id = "soundcloud:playlists:$id",
        name = title.ifBlank { "Playlist" },
        owner = user?.username.orEmpty(),
        artworkUrl = scArtwork(artworkUrl ?: tracks.firstOrNull { it.artworkUrl != null }?.artworkUrl ?: user?.avatarUrl),
        trackCount = trackCount,
        source = Source.SOUNDCLOUD,
        permalink = permalinkUrl,
    )
}

@Serializable
data class ScStreamUrl(val url: String? = null)

/** SoundCloud returns small "-large" artwork; use 500x500. */
private fun scArtwork(url: String?): String? = url?.replace("-large.", "-t500x500.")

/** Numeric track/playlist id from "soundcloud:tracks:123". */
fun scNumericId(urn: String): Long = urn.substringAfterLast(':').toLong()

fun formatDuration(sec: Int): String {
    if (sec <= 0) return "0:00"
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
