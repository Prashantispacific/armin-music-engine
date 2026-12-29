package com.armin.music

import android.app.Application
import android.content.Context
import com.armin.music.data.audio.BlissAudioAnalyzer
import com.armin.music.data.audio.MetadataFallbackAnalyzer
import com.armin.music.data.backup.TasteBackupManager
import com.armin.music.data.db.ArminDatabase
import com.armin.music.data.db.PlayEventDao
import com.armin.music.data.db.TasteVectorDao
import com.armin.music.data.db.TrackDao
import com.armin.music.data.db.TransitionDao
import com.armin.music.data.scanner.MediaStoreScanner
import com.armin.music.engine.RecommendationEngine
import com.armin.music.engine.RecommenderRepository
import com.armin.music.playback.PlaybackController

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: ArminDatabase by lazy {
        ArminDatabase.create(appContext)
    }

    val trackDao: TrackDao by lazy { database.trackDao() }
    val playEventDao: PlayEventDao by lazy { database.playEventDao() }
    val transitionDao: TransitionDao by lazy { database.transitionDao() }
    val tasteVectorDao: TasteVectorDao by lazy { database.tasteVectorDao() }

    val fallbackAnalyzer: MetadataFallbackAnalyzer by lazy {
        MetadataFallbackAnalyzer()
    }

    val blissAudioAnalyzer: BlissAudioAnalyzer by lazy {
        BlissAudioAnalyzer(appContext)
    }

    val recommendationEngine: RecommendationEngine by lazy {
        RecommendationEngine()
    }

    val recommenderRepository: RecommenderRepository by lazy {
        RecommenderRepository(
            database = database,
            fallbackAnalyzer = fallbackAnalyzer,
            engine = recommendationEngine,
        )
    }

    val mediaStoreScanner: MediaStoreScanner by lazy {
        MediaStoreScanner(appContext, database)
    }

    val tasteBackupManager: TasteBackupManager by lazy {
        TasteBackupManager(appContext, database)
    }

    val playbackController: PlaybackController by lazy {
        PlaybackController(appContext)
    }
}

class ArminApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
