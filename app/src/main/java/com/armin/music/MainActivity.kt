package com.armin.music

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.armin.music.ui.home.LibraryScreen
import com.armin.music.ui.home.LibraryViewModel
import com.armin.music.ui.theme.ArminTheme

class MainActivity : ComponentActivity() {
    private val appContainer: AppContainer
        get() = (application as ArminApplication).container

    private val libraryViewModel: LibraryViewModel by viewModels {
        LibraryViewModel.Factory(application, appContainer)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        if (savedInstanceState == null) {
            handleShareIntent(intent)
        }
        setContent {
            ArminTheme {
                LibraryScreen(viewModel = libraryViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        appContainer.playbackController.connect()
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
            libraryViewModel.handleSharedText(sharedText)
        }
    }
}
