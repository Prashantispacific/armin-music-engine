package com.armin.music.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey
    val id: Long,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val folder: String,
    val genre: String? = null,
    val durationMs: Long,
    val featureVec: ByteArray? = null,
    val featureVersion: Int = FEATURE_VERSION_NONE,
    val analysisStatus: Int = ANALYSIS_PENDING,
    val analysisAttempts: Int = 0,
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0,
    val skipCount: Int = 0,
    val isLiked: Boolean = false,
    val isAvailable: Boolean = true,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TrackEntity) return false
        return id == other.id &&
            uri == other.uri &&
            title == other.title &&
            artist == other.artist &&
            album == other.album &&
            folder == other.folder &&
            genre == other.genre &&
            durationMs == other.durationMs &&
            featureVec.contentEquals(other.featureVec) &&
            featureVersion == other.featureVersion &&
            analysisStatus == other.analysisStatus &&
            analysisAttempts == other.analysisAttempts &&
            lastPlayedAt == other.lastPlayedAt &&
            playCount == other.playCount &&
            skipCount == other.skipCount &&
            isLiked == other.isLiked &&
            isAvailable == other.isAvailable
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + uri.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + artist.hashCode()
        result = 31 * result + album.hashCode()
        result = 31 * result + folder.hashCode()
        result = 31 * result + (genre?.hashCode() ?: 0)
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + (featureVec?.contentHashCode() ?: 0)
        result = 31 * result + featureVersion
        result = 31 * result + analysisStatus
        result = 31 * result + analysisAttempts
        result = 31 * result + lastPlayedAt.hashCode()
        result = 31 * result + playCount
        result = 31 * result + skipCount
        result = 31 * result + isLiked.hashCode()
        result = 31 * result + isAvailable.hashCode()
        return result
    }

    companion object {
        const val FEATURE_VERSION_NONE = 0
        const val FEATURE_VERSION_METADATA = 1
        const val FEATURE_VERSION_BLISS = 2
        const val FEATURE_VERSION_CLAP = 3

        const val ANALYSIS_PENDING = 0
        const val ANALYSIS_OK = 1
        const val ANALYSIS_FAILED = 2
    }
}

@Entity(
    tableName = "play_events",
    indices = [
        Index(value = ["trackId", "timestamp"]),
        Index(value = ["timestamp"]),
    ],
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val trackId: Long,
    val prevTrackId: Long? = null,
    val timestamp: Long,
    val timeBucket: String,
    val completionRatio: Float,
    val weight: Float,
    val listenedMs: Long = 0L,
)

@Entity(
    tableName = "transitions",
    primaryKeys = ["fromTrackId", "toTrackId"],
)
data class TransitionEntity(
    val fromTrackId: Long,
    val toTrackId: Long,
    val successCount: Int = 0,
    val skipCount: Int = 0,
)

@Entity(tableName = "taste_vectors")
data class TasteVectorEntity(
    @PrimaryKey
    val key: String,
    val vector: ByteArray,
    val featureVersion: Int,
    val updatedAt: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TasteVectorEntity) return false
        return key == other.key &&
            vector.contentEquals(other.vector) &&
            featureVersion == other.featureVersion &&
            updatedAt == other.updatedAt
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + vector.contentHashCode()
        result = 31 * result + featureVersion
        result = 31 * result + updatedAt.hashCode()
        return result
    }

    companion object {
        const val KEY_SESSION = "SESSION"
        const val KEY_MORNING = "MORNING"
        const val KEY_AFTERNOON = "AFTERNOON"
        const val KEY_EVENING = "EVENING"
        const val KEY_LATE_NIGHT = "LATE_NIGHT"
    }
}
