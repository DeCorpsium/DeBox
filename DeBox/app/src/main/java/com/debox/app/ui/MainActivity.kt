package com.debox.app.ui

import com.debox.app.ui.components.LocalPlaylistPicker
import com.debox.app.ui.components.PlaylistPicker
import com.debox.app.ui.components.PlaylistPickerHost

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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
import com.debox.app.ui.importer.ImportScreen
import com.debox.app.ui.library.LibraryScreen
import com.debox.app.ui.player.FullPlayer
import com.debox.app.ui.player.MiniPlayer
import com.debox.app.ui.playlist.PlaylistScreen
import com.debox.app.ui.search.SearchScreen
import com.debox.app.ui.settings.SettingsScreen
import com.debox.app.ui.theme.Aqua
import com.debox.app.ui.theme.Card
import com.debox.app.ui.theme.CardHigh
import com.debox.app.ui.theme.DeBoxTheme
import com.debox.app.ui.theme.Muted
import com.debox.app.ui.theme.Night
import com.debox.app.ui.theme.OnAqua
import com.debox.app.ui.theme.Stroke

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent { DeBoxTheme { DeBoxRoot() } }
    }
}

val LocalPlayer = staticCompositionLocalOf<PlayerConnection> { error("PlayerConnection not provided") }

/** ViewModel with access to the dependency container. */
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

    Box(Modifier.fillMaxSize().background(Night)) {
        if (session == null) {
            AuthScreen()
        } else {
            CompositionLocalProvider(LocalPlayer provides c.player) {
                MainScaffold(c)
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Wave", Icons.Outlined.GraphicEq),
    Tab("search", "Search", Icons.Outlined.TravelExplore),
    Tab("library", "Library", Icons.Outlined.Explore),
)

@Composable
private fun MainScaffold(c: AppContainer) {
    val nav = rememberNavController()
    val player = LocalPlayer.current
    val playerState by player.state.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val picker = remember { PlaylistPicker() }

    LaunchedEffect(Unit) {
        c.messages.collect { msg ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    BackHandler(enabled = expanded) { expanded = false }

    // The floating bottom bar + mini player take space — pass it to screens as padding.
    val bottomSpace = if (playerState.current != null) 172.dp else 100.dp
    val contentPadding = PaddingValues(bottom = bottomSpace)

    CompositionLocalProvider(LocalPlaylistPicker provides picker) {
    Box(Modifier.fillMaxSize()) {
        NavHost(navController = nav, startDestination = "home", modifier = Modifier.fillMaxSize()) {
            composable("home") {
                HomeScreen(
                    contentPadding = contentPadding,
                    onOpenPlaylist = { nav.navigate("playlist/${Uri.encode(it)}") },
                    onSettings = { nav.navigate("settings") },
                )
            }
            composable("search") {
                SearchScreen(
                    contentPadding = contentPadding,
                    onOpenPlaylist = { nav.navigate("playlist/${Uri.encode(it)}") },
                    onSettings = { nav.navigate("settings") },
                )
            }
            composable("library") {
                LibraryScreen(
                    contentPadding = contentPadding,
                    onOpenPlaylist = { nav.navigate("playlist/${Uri.encode(it)}") },
                    onSettings = { nav.navigate("settings") },
                    onImport = { nav.navigate("import") },
                )
            }
            composable("import") {
                ImportScreen(
                    contentPadding = contentPadding,
                    onBack = { nav.popBackStack() },
                    onOpenPlaylist = { id ->
                        nav.navigate("playlist/${Uri.encode(id)}") { popUpTo("import") { inclusive = true } }
                    },
                )
            }
            composable(
                "playlist/{id}",
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
            ) { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                PlaylistScreen(id = id, contentPadding = contentPadding, onBack = { nav.popBackStack() })
            }
            composable("settings") {
                SettingsScreen(contentPadding = contentPadding, onBack = { nav.popBackStack() })
            }
        }

        // Floating bottom: mini player + navigation pill
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SnackbarHost(snackbar) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = CardHigh,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp),
                )
            }
            MiniPlayer(playerState, player, onExpand = { expanded = true })
            FloatingNav(
                currentIsTab = { route -> backStack?.destination?.hierarchy?.any { it.route == route } == true },
                onSelect = { nav.navigateTab(it) },
            )
        }

        AnimatedVisibility(
            visible = expanded && playerState.current != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            FullPlayer(playerState, player, onCollapse = { expanded = false })
        }

        PlaylistPickerHost(picker)
    }
    }
}

@Composable
private fun FloatingNav(currentIsTab: (String) -> Boolean, onSelect: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(Card.copy(alpha = 0.97f))
            .border(1.dp, Stroke, RoundedCornerShape(32.dp))
            .padding(6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { tab ->
            val selected = currentIsTab(tab.route)
            val bg by animateColorAsState(if (selected) Aqua else Color.Transparent, label = "tab")
            Row(
                Modifier
                    .weight(if (selected) 1.5f else 1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(bg)
                    .clickable { onSelect(tab.route) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(tab.icon, tab.label, tint = if (selected) OnAqua else Muted, modifier = Modifier.size(22.dp))
                if (selected) {
                    Spacer(Modifier.width(8.dp))
                    Text(tab.label, style = MaterialTheme.typography.labelLarge, color = OnAqua)
                }
            }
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
