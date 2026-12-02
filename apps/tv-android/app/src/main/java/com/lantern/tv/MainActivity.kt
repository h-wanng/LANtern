package com.lantern.tv

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.lantern.tv.ui.LANternViewModel
import com.lantern.tv.ui.CatalogScreen
import com.lantern.tv.ui.LibraryScreen
import com.lantern.tv.ui.PlayerScreen
import com.lantern.tv.ui.ServerDiscoveryScreen
import com.lantern.tv.ui.SettingsScreen
import dagger.hilt.android.AndroidEntryPoint
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val nearbyPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (
            Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED
        ) {
            nearbyPermission.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            render()
        }
    }

    private fun render() = setContent { LANternNavigation() }
}

@Composable
private fun LANternNavigation(viewModel: LANternViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val state by viewModel.state.collectAsState()
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFF5F5F3),
            onPrimary = Color(0xFF101311),
            primaryContainer = Color(0xFF294438),
            onPrimaryContainer = Color(0xFFDFF8EB),
            secondary = Color(0xFF8CE3BA),
            background = Color(0xFF080A09),
            onBackground = Color(0xFFF5F5F3),
            surface = Color(0xFF171A18),
            onSurface = Color(0xFFF5F5F3),
            surfaceVariant = Color(0xFF222623),
            onSurfaceVariant = Color(0xFFB4BCB7),
        ),
    ) {
        val navigateTo: (String) -> Unit = { route ->
            nav.navigate(route) {
                launchSingleTop = true
                if (route != "player") popUpTo("library") { saveState = false }
            }
        }
        NavHost(navController = nav, startDestination = "library") {
            composable("connection") {
                BackHandler { navigateTo("library") }
                ServerDiscoveryScreen(
                    servers = state.servers,
                    savedUrl = state.serverUrl,
                    loading = state.loading,
                    message = state.message,
                    diagnostics = state.diagnostics,
                    onConnect = { url ->
                        viewModel.connect(url) {
                            nav.navigate("library") {
                                popUpTo("connection") { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    },
                    onBack = { navigateTo("library") },
                )
            }
            composable("library") {
                LaunchedEffect(state.authorized, state.serverUrl) {
                    if (state.authorized && state.serverUrl.isNotBlank()) viewModel.loadMedia()
                }
                LibraryScreen(
                    media = state.media,
                    loading = state.loading,
                    message = state.message,
                    serverUrl = state.serverUrl,
                    connected = state.authorized && state.serverUrl.isNotBlank(),
                    onPlay = { media -> viewModel.resolve(media) { nav.navigate("player") } },
                    onRefresh = { viewModel.loadMedia() },
                    onNavigate = navigateTo,
                    onAddConnection = { navigateTo("connection") },
                )
            }
            listOf(
                "movies" to "电影",
                "series" to "剧集",
                "favorites" to "收藏",
                "history" to "历史",
            ).forEach { (route, title) ->
                composable(route) {
                    BackHandler { navigateTo("library") }
                    CatalogScreen(
                        currentPage = route,
                        title = title,
                        media = state.media,
                        connected = state.authorized && state.serverUrl.isNotBlank(),
                        serverUrl = state.serverUrl,
                        onNavigate = navigateTo,
                        onAddConnection = { navigateTo("connection") },
                    )
                }
            }
            composable("player") {
                val context = LocalContext.current
                val backToLibrary = {
                    viewModel.stopPlayback()
                    nav.popBackStack()
                    Unit
                }
                BackHandler { backToLibrary() }
                LaunchedEffect(state.playbackPlan?.sessionId) { viewModel.attachPlayer(context) }
                PlayerScreen(state.player, state.selectedMedia, state.playbackPlan, state.message)
            }
            composable("settings") {
                BackHandler { navigateTo("library") }
                SettingsScreen(
                    serverUrl = state.serverUrl,
                    authorized = state.authorized,
                    capabilitySummary = state.capabilitySummary,
                    onNavigate = navigateTo,
                    onChangeServer = { navigateTo("connection") },
                )
            }
        }
    }
}
