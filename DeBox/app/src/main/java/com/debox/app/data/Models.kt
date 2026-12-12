package com.debox.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Трек, з яким працює інтерфейс і плеєр. */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationSec: Int,
)

data class Playlist(
    val id: String,
    val name: String,
    val owner: String,
    val artworkUrl: String?,
    val trackCount: Int,
    val description: String? = null,
)

// ---------- Відповіді Audius API ----------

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
        title = title.ifBlank { "Без назви" },
        artist = user?.let { u -> u.name.ifBlank { u.handle } }?.ifBlank { null } ?: "Невідомий виконавець",
        artworkUrl = artwork?.best(),
        durationSec = duration,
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
        name = name.ifBlank { "Плейлист" },
        owner = user?.let { u -> u.name.ifBlank { u.handle } }.orEmpty(),
        artworkUrl = artwork?.best(),
        trackCount = trackCount,
        description = description,
    )
}

fun formatDuration(sec: Int): String {
    if (sec <= 0) return "0:00"
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
