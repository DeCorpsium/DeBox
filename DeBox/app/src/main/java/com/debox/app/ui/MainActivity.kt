package com.debox.app.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.debox.app.AppContainer
import com.debox.app.container
import com.debox.app.player.PlayerConnection
import com.debox.app.ui.auth.AuthScreen
import com.debox.app.ui.home.HomeScreen
import com.debox.app.ui.library.LibraryScreen
import com.debox.app.ui.player.FullPlayer
import com.debox.app.ui.player.MiniPlayer
import com.debox.app.ui.playlist.PlaylistScreen
import com.debox.app.ui.search.SearchScreen
import com.debox.app.ui.settings.SettingsScreen
import com.debox.app.ui.theme.DeBoxTheme
import com.debox.app.ui.theme.Surface1

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
        )
        setContent { DeBoxTheme { DeBoxRoot() } }
    }
}

val LocalPlayer = staticCompositionLocalOf<PlayerConnection> { error("PlayerConnection не надано") }

/** ViewModel з доступом до контейнера залежностей. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    crossinline create: (AppContainer) -> VM,
): VM {
    val c = LocalContext.current.container
    return viewModel(key = key) { create(c) }
}

@Composable
fun DeBoxRoot() {
    val c = LocalContext.current.container
    val session by c.settings.session.collectAsStateWithLifecycle()

    if (Build.VERSION.SDK_INT >= 33) {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    if (session == null) {
        AuthScreen()
    } else {
        CompositionLocalProvider(LocalPlayer provides c.player) {
            MainScaffold(c)
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab("home", "Головна", Icons.Outlined.Home, Icons.Filled.Home),
    Tab("search", "Пошук", Icons.Outlined.Search, Icons.Filled.Search),
    Tab("library", "Бібліотека", Icons.Outlined.LibraryMusic, Icons.Filled.LibraryMusic),
)

@Composable
private fun MainScaffold(c: AppContainer) {
    val nav = rememberNavController()
    val player = LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        c.messages.collect { msg ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    val backStack by nav.currentBackStackEntryAsState()

    BackHandler(enabled = expanded) { expanded = false }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Black,
            snackbarHost = { SnackbarHost(snackbar) },
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
            bottomBar = {
                Column {
                    MiniPlayer(playerState, player, onExpand = { expanded = true })
                    NavigationBar(containerColor = Surface1) {
                        tabs.forEach { tab ->
                            val selected = backStack?.destination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { nav.navigateTab(tab.route) },
                                icon = { Icon(if (selected) tab.selectedIcon else tab.icon, tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color.White,
                                    selectedTextColor = Color.White,
                                    indicatorColor = Color(0xFF2A2A2A),
                                    unselectedIconColor = Color(0xFFAAAAAA),
                                    unselectedTextColor = Color(0xFFAAAAAA),
                                ),
                            )
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(navController = nav, startDestination = "home") {
                composable("home") {
                    HomeScreen(
                        contentPadding = padding,
                        onOpenPlaylist = { nav.navigate("playlist/${Uri.encode(it)}") },
                        onSearch = { nav.navigateTab("search") },
                        onSettings = { nav.navigate("settings") },
                    )
                }
                composable("search") {
                    SearchScreen(
                        contentPadding = padding,
                        onOpenPlaylist = { nav.navigate("playlist/${Uri.encode(it)}") },
                    )
                }
                composable("library") {
                    LibraryScreen(
                        contentPadding = padding,
                        onOpenPlaylist = { nav.navigate("playlist/${Uri.encode(it)}") },
                        onSettings = { nav.navigate("settings") },
                    )
                }
                composable(
                    "playlist/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType }),
                ) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    PlaylistScreen(id = id, contentPadding = padding, onBack = { nav.popBackStack() })
                }
                composable("settings") {
                    SettingsScreen(contentPadding = padding, onBack = { nav.popBackStack() })
                }
            }
        }

        AnimatedVisibility(
            visible = expanded && playerState.current != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            FullPlayer(playerState, player, onCollapse = { expanded = false })
        }
    }

}

private fun NavHostController.navigateTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
