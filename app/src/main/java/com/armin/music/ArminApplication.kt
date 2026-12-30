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
import com.armin.music.data.update.AppUpdateChecker
import com.armin.music.data.update.AppUpdateInstaller
import com.armin.music.data.youtube.YouTubeAudioExtractor
import com.armin.music.data.youtube.YouTubeMetadataStore
import com.armin.music.engine.RecommendationEngine
import com.armin.music.engine.RecommenderRepository
import com.armin.music.playback.PlaybackController
import com.armin.music.worker.CheckUpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

    val youtubeMetadataStore: YouTubeMetadataStore by lazy {
        YouTubeMetadataStore(appContext)
    }

    val mediaStoreScanner: MediaStoreScanner by lazy {
        MediaStoreScanner(appContext, database, youtubeMetadataStore)
    }

    val tasteBackupManager: TasteBackupManager by lazy {
        TasteBackupManager(appContext, database)
    }

    val playbackController: PlaybackController by lazy {
        PlaybackController(appContext)
    }

    val youTubeAudioExtractor: YouTubeAudioExtractor by lazy {
        YouTubeAudioExtractor(appContext, youtubeMetadataStore)
    }

    val appUpdateChecker: AppUpdateChecker by lazy {
        AppUpdateChecker(appContext)
    }

    val appUpdateInstaller: AppUpdateInstaller by lazy {
        AppUpdateInstaller(appContext)
    }
}

class ArminApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        CheckUpdateWorker.schedulePeriodic(this)
    }
}
