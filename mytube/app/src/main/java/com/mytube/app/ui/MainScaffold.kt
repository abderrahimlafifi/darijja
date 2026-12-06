package com.mytube.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.mytube.app.ui.navigation.HomeRoute
import com.mytube.app.ui.navigation.LibraryRoute
import com.mytube.app.ui.navigation.SubscriptionsRoute
import kotlin.reflect.KClass

private data class TopLevel(
    val route: Any,
    val routeClass: KClass<*>,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

private val topLevels = listOf(
    TopLevel(HomeRoute, HomeRoute::class, "Home", Icons.Outlined.Home, Icons.Filled.Home),
    TopLevel(SubscriptionsRoute, SubscriptionsRoute::class, "Subscriptions", Icons.Outlined.Subscriptions, Icons.Filled.Subscriptions),
    TopLevel(LibraryRoute, LibraryRoute::class, "Library", Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
)

/**
 * App frame: bottom navigation for the three top-level tabs, an offline banner and an
 * optional mini player slot above the navigation bar.
 */
@Composable
fun MainScaffold(
    navController: NavHostController,
    isOnline: Boolean,
    miniPlayer: @Composable (bottomBarVisible: Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val backStack by navController.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val showBottomBar = topLevels.any { top -> destination?.hierarchy?.any { it.hasRoute(top.routeClass) } == true }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            // Off the top-level tabs there is no navigation bar to absorb the system bar inset.
            Column(if (showBottomBar) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                AnimatedVisibility(!isOnline) {
                    Text(
                        "You're offline. Showing saved data.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(6.dp),
                    )
                }
                miniPlayer(showBottomBar)
                if (showBottomBar) {
                    NavigationBar {
                        topLevels.forEach { top ->
                            val selected = destination?.hierarchy?.any { it.hasRoute(top.routeClass) } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(top.route) {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(if (selected) top.selectedIcon else top.icon, contentDescription = null) },
                                label = { Text(top.label) },
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            content()
        }
    }
}
