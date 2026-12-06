package com.mytube.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.mytube.app.ui.MainScaffold
import com.mytube.app.ui.RootViewModel
import com.mytube.app.ui.navigation.AppNavHost
import com.mytube.app.ui.theme.MyTubeTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val rootViewModel: RootViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { rootViewModel.settings.value == null }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by rootViewModel.settings.collectAsStateWithLifecycle()
            val online by rootViewModel.isOnline.collectAsStateWithLifecycle()
            val s = settings ?: return@setContent
            MyTubeTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor) {
                val navController = rememberNavController()
                MainScaffold(navController, online, miniPlayer = {}) {
                    AppNavHost(navController)
                }
            }
        }
    }
}
