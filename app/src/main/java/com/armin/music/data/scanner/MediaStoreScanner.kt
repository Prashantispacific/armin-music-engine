package com.armin.music.data.scanner

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.armin.music.data.db.ArminDatabase
import com.armin.music.data.db.TrackDao
import com.armin.music.data.db.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

class MediaStoreScanner(
    private val context: Context,
    private val database: ArminDatabase,
) {
    suspend fun scanAndSync(): TrackDao.SyncStats = withContext(Dispatchers.IO) {
        val scannedTracks = queryAudioTracks()
        val syncStats = database.trackDao().syncScannedTracks(scannedTracks)
        val cutoffTimestamp = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(PLAY_EVENT_RETENTION_DAYS)
        database.playEventDao().pruneOlderThan(cutoffTimestamp)
        syncStats
    }

    private fun queryAudioTracks(): List<TrackEntity> {
        val tracks = mutableListOf<TrackEntity>()
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.DURATION)
            @Suppress("DEPRECATION")
            add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.GENRE)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf(MIN_DURATION_MS.toString())
        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder,
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            @Suppress("DEPRECATION")
            val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            val relativePathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                -1
            }
            val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
            } else {
                -1
            }

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val durationMs = cursor.getLong(durationCol)
                if (durationMs < MIN_DURATION_MS) continue

                val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                val relativePath = if (relativePathCol >= 0) cursor.getString(relativePathCol) else null
                val pathForFilter = relativePath ?: dataPath.orEmpty()

                if (isExcludedPath(pathForFilter) || isExcludedPath(dataPath.orEmpty())) {
                    continue
                }

                val rawTitle = cursor.getString(titleCol)?.trim().orEmpty()
                val title = rawTitle.ifEmpty {
                    dataPath?.let { File(it).nameWithoutExtension } ?: "Track $id"
                }

                val rawArtist = cursor.getString(artistCol)?.trim().orEmpty()
                val artist = if (rawArtist.isEmpty() || rawArtist == MediaStore.UNKNOWN_STRING) {
                    "Unknown Artist"
                } else {
                    rawArtist
                }

                val rawAlbum = cursor.getString(albumCol)?.trim().orEmpty()
                val album = if (rawAlbum.isEmpty() || rawAlbum == MediaStore.UNKNOWN_STRING) {
                    "Unknown Album"
                } else {
                    rawAlbum
                }

                val folder = deriveFolder(relativePath, dataPath)
                val genre = if (genreCol >= 0) {
                    cursor.getString(genreCol)?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                val uri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    id,
                ).toString()

                tracks.add(
                    TrackEntity(
                        id = id,
                        uri = uri,
                        title = title,
                        artist = artist,
                        album = album,
                        folder = folder,
                        genre = genre,
                        durationMs = durationMs,
                        isAvailable = true,
                    ),
                )
            }
        }

        return tracks
    }

    internal fun isExcludedPath(path: String): Boolean {
        if (path.isBlank()) return false
        return EXCLUDED_FOLDER_TOKENS.any { token ->
            path.contains(token, ignoreCase = true)
        }
    }

    private fun deriveFolder(relativePath: String?, dataPath: String?): String {
        val cleanedRelative = relativePath?.trim('/')?.takeIf { it.isNotEmpty() }
        if (cleanedRelative != null) {
            return cleanedRelative
        }
        val parent = dataPath?.let { File(it).parent }?.trim('/')?.takeIf { it.isNotEmpty() }
        return parent ?: "Music"
    }

    companion object {
        const val MIN_DURATION_MS = 30_000L
        private const val PLAY_EVENT_RETENTION_DAYS = 180L
        private val EXCLUDED_FOLDER_TOKENS = listOf(
            "WhatsApp",
            "Recordings",
            "CallRecord",
            "Ringtones",
            "Notifications",
            "Alarms",
        )
    }
}
