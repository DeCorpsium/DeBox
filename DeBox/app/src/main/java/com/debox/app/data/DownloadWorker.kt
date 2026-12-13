package com.debox.app.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.debox.app.container
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Background download of playlist tracks for offline listening.
 * Already downloaded tracks are skipped, so re-running just fetches the rest.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val playlistId = inputData.getString(KEY_PLAYLIST) ?: return Result.failure()
        val dao = c.db.libraryDao()
        val playlist = dao.getPlaylist(playlistId) ?: return Result.success()

        // Playlist artwork
        if (playlist.artworkUrl != null && (playlist.artPath == null || !File(playlist.artPath).exists())) {
            runCatching {
                val f = File(c.library.artDir, "pl_${safe(playlist.id)}.jpg")
                download(c.http, playlist.artworkUrl, f)
                dao.upsertPlaylist(playlist.copy(artPath = f.absolutePath))
            }
        }

        var failed = 0
        for (t in dao.getPlaylistTracks(playlistId)) {
            if (isStopped) break
            if (t.filePath != null && File(t.filePath).exists()) continue
            val source = sourceOfId(t.id)
            if (!source.downloadable) continue
            try {
                val audio = when (source) {
                    Source.SOUNDCLOUD -> c.soundCloud.download(t.id, c.library.musicDir, safe(t.id))
                    Source.YOUTUBE, Source.BANDCAMP -> c.newPipe.download(t.id, c.library.musicDir, safe(t.id))
                    else -> File(c.library.musicDir, "${safe(t.id)}.mp3").also { download(c.http, c.api.streamUrl(t.id), it) }
                }
                val art = t.artworkUrl?.let { url ->
                    runCatching {
                        val f = File(c.library.artDir, "${safe(t.id)}.jpg")
                        download(c.http, url, f)
                        f.absolutePath
                    }.getOrNull()
                }
                dao.updateTrackFile(t.id, audio.absolutePath, art, audio.length())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
        }
        return if (failed > 0 && runAttemptCount < 5) Result.retry() else Result.success()
    }

    private suspend fun download(http: OkHttpClient, url: String, dest: File) = withContext(Dispatchers.IO) {
        val tmp = File(dest.parentFile, dest.name + ".part")
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("Empty response")
            tmp.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9_-]"), "_")

    companion object {
        private const val KEY_PLAYLIST = "playlist_id"
        private fun workName(id: String) = "download_$id"

        fun enqueue(context: Context, playlistId: String) {
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_PLAYLIST to playlistId))
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(workName(playlistId), ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        fun cancel(context: Context, playlistId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(playlistId))
        }
    }
}
