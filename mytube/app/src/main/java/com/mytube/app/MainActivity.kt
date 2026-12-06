package com.mytube.app

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.mytube.app.data.auth.AuthState
import com.mytube.app.data.settings.SettingsRepository
import com.mytube.app.data.sync.SyncScheduler
import com.mytube.app.player.PlaybackManager
import com.mytube.app.player.sameVideo
import com.mytube.app.ui.MainScaffold
import com.mytube.app.ui.RootViewModel
import com.mytube.app.ui.auth.AuthScreen
import com.mytube.app.ui.auth.VerifyEmailScreen
import com.mytube.app.ui.components.LocalWatchProgress
import com.mytube.app.ui.navigation.AppNavHost
import com.mytube.app.ui.navigation.ChannelRoute
import com.mytube.app.ui.navigation.PlaylistRoute
import com.mytube.app.ui.navigation.VideoRoute
import com.mytube.app.ui.navigation.openVideo
import com.mytube.app.ui.player.LocalPip
import com.mytube.app.ui.player.LocalPlayback
import com.mytube.app.ui.player.MiniPlayer
import com.mytube.app.ui.player.PipController
import com.mytube.app.ui.settings.SettingsScreen
import com.mytube.app.ui.theme.MyTubeTheme
import com.mytube.app.util.LinkTarget
import com.mytube.app.util.classifyLink
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var playback: PlaybackManager
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var syncScheduler: SyncScheduler

    private val rootViewModel: RootViewModel by viewModels()
    private val pip = PipController()
    private val intents = Channel<Intent>(Channel.BUFFERED)

    /** Settings: enter PiP when leaving the app while a video plays. */
    private var autoPip = true

    /** PiP was closed while the activity was not visible: the user dismissed the window. */
    private var pipClosedInBackground = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val pipListener = Consumer<PictureInPictureModeChangedInfo> { info ->
        pip.inPip = info.isInPictureInPictureMode
        if (!info.isInPictureInPictureMode) {
            if (lifecycle.currentState == Lifecycle.State.CREATED) {
                playback.pause()
            } else {
                pipClosedInBackground = true
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { rootViewModel.settings.value == null }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        pip.supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        pip.enter = ::enterPip
        addOnPictureInPictureModeChangedListener(pipListener)
        if (savedInstanceState == null) intents.trySend(intent)

        // Android 12+: enter PiP automatically when leaving the app while a video plays.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && pip.supported) {
            lifecycleScope.launch {
                snapshotFlow { pip.eligible to pip.aspectRatio }.collect { setPictureInPictureParams(pipParams()) }
            }
            lifecycleScope.launch {
                rootViewModel.settings.collect {
                    autoPip = it?.autoPip ?: true
                    setPictureInPictureParams(pipParams())
                }
            }
        }
        askNotificationPermissionOnFirstPlay()

        setContent {
            val settings by rootViewModel.settings.collectAsStateWithLifecycle()
            val online by rootViewModel.isOnline.collectAsStateWithLifecycle()
            val s = settings ?: return@setContent
            val authState by rootViewModel.authState.collectAsStateWithLifecycle()
            val progress by rootViewModel.watchProgress.collectAsStateWithLifecycle()
            MyTubeTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor) {
                // The account gate: sign in (or choose to go without an account) before the app.
                val auth = authState
                if (auth is AuthState.NeedsVerification) {
                    VerifyEmailScreen(auth.email)
                } else if (auth == AuthState.SignedOut && !s.useWithoutAccount) {
                    AuthScreen()
                } else CompositionLocalProvider(
                    LocalPlayback provides playback,
                    LocalPip provides pip,
                    LocalWatchProgress provides progress,
                ) {
                    val navController = rememberNavController()
                    LaunchedEffect(navController) {
                        intents.receiveAsFlow().collect { handleIntent(it, navController) }
                    }
                    val backStack by navController.currentBackStackEntryAsState()
                    val onVideoPage = backStack?.destination?.hasRoute(VideoRoute::class) == true
                    MainScaffold(
                        navController = navController,
                        isOnline = online,
                        miniPlayer = {
                            if (!onVideoPage) MiniPlayer(onOpen = { navController.openVideo(it) })
                        },
                    ) {
                        AppNavHost(navController, settingsScreen = { onBack -> SettingsScreen(onBack) })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intents.trySend(intent)
    }

    override fun onStart() {
        super.onStart()
        playback.setBackgroundMode(false)
        // Pick up changes made on other devices.
        syncScheduler.requestSync()
    }

    override fun onResume() {
        super.onResume()
        pipClosedInBackground = false
    }

    override fun onStop() {
        super.onStop()
        if (pipClosedInBackground) {
            pipClosedInBackground = false
            playback.pause()
        }
        // Nothing shows the video now (unless in PiP): keep the audio, stop decoding video.
        if (!pip.inPip) playback.setBackgroundMode(true)
        // Push resume positions and anything else changed in this session.
        if (!isChangingConfigurations) syncScheduler.requestSync(delaySeconds = 2)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Before Android 12 there is no auto-enter: do it when the user presses Home.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && autoPip && pip.eligible) enterPip()
    }

    override fun onDestroy() {
        removeOnPictureInPictureModeChangedListener(pipListener)
        super.onDestroy()
    }

    private fun pipParams(): PictureInPictureParams {
        val ratio = pip.aspectRatio.coerceIn(1 / 2.39f, 2.39f)
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(autoPip && pip.eligible)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
    }

    private fun enterPip() {
        if (!pip.supported || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { enterPictureInPictureMode(pipParams()) }
    }

    /**
     * Android 13+ needs POST_NOTIFICATIONS for the playback notification to show in the
     * notification drawer. Ask once, the first time something plays.
     */
    private fun askNotificationPermissionOnFirstPlay() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) return
        lifecycleScope.launch {
            if (settingsRepository.current().notificationPermissionAsked) return@launch
            playback.state.map { it.current != null }.distinctUntilChanged().filter { it }.first()
            settingsRepository.setNotificationPermissionAsked()
            notificationPermission.launch(permission)
        }
    }

    private fun handleIntent(intent: Intent, navController: NavHostController) {
        when (intent.action) {
            ACTION_OPEN_PLAYER -> {
                val current = playback.state.value.current ?: return
                val entry = navController.currentBackStackEntry
                val showing = entry?.destination?.hasRoute(VideoRoute::class) == true &&
                    sameVideo(entry.toRoute<VideoRoute>().url, current.url)
                if (!showing) navController.openVideo(current.url)
            }
            Intent.ACTION_VIEW -> intent.dataString?.let { openLink(it, navController) }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
                ?.let { URL_PATTERN.find(it)?.value }
                ?.let { openLink(it, navController) }
        }
    }

    private fun openLink(url: String, navController: NavHostController) {
        when (val target = classifyLink(url)) {
            is LinkTarget.Video -> navController.openVideo(target.url)
            is LinkTarget.Channel -> navController.navigate(ChannelRoute(target.url))
            is LinkTarget.Playlist -> navController.navigate(PlaylistRoute(target.url))
            is LinkTarget.External -> Toast.makeText(this, "MyTube can't open this link", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val ACTION_OPEN_PLAYER = "com.mytube.app.OPEN_PLAYER"
        private val URL_PATTERN = Regex("""https?://\S+""")
    }
}
