package com.example.storageanalyzer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.storageanalyzer.ui.screen.AccessScreen
import com.example.storageanalyzer.ui.screen.AppStorageScreen
import com.example.storageanalyzer.ui.screen.BrowserScreen
import com.example.storageanalyzer.ui.screen.FileDetailScreen
import com.example.storageanalyzer.ui.screen.HomeScreen
import com.example.storageanalyzer.ui.screen.LargeFilesScreen
import com.example.storageanalyzer.ui.screen.SearchScreen
import com.example.storageanalyzer.ui.screen.SettingsScreen
import com.example.storageanalyzer.ui.theme.StorageAnalyzerTheme
import com.example.storageanalyzer.util.ThemeMode
import com.example.storageanalyzer.viewmodel.HomeViewModel
import java.net.URLEncoder

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: HomeViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            StorageAnalyzerTheme(themeMode = settings.themeMode) {
                StorageAnalyzerApp(viewModel)
            }
        }
    }
}

private data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val bottomNavItems = listOf(
    BottomNavItem("home", "首页", Icons.Filled.Home),
    BottomNavItem("__browser__", "目录", Icons.Filled.Storage),
    BottomNavItem("large", "大文件", Icons.AutoMirrored.Filled.InsertDriveFile),
    BottomNavItem("search", "搜索", Icons.Filled.Search),
)

@Composable
private fun StorageAnalyzerApp(viewModel: HomeViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val showBottomBar = currentRoute in setOf("home", "__browser__", "large", "search")

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomNavItems.forEach { item ->
                        val selected = currentRoute == item.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    if (item.route == "__browser__") {
                                        // 目录 tab：跳转到扫描根目录（未扫描时 BrowserScreen 会提示）
                                        navController.navigate("__browser__") {
                                            popUpTo("home") { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    } else {
                                        navController.navigate(item.route) {
                                            popUpTo("home") { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                }
                            },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(padding),
        ) {
            composable("home") {
                HomeScreen(
                    viewModel = viewModel,
                    onBrowseDir = { path ->
                        navController.navigateToBrowser(path)
                    },
                    onOpenFileDetail = { path ->
                        navController.navigateToDetail(path)
                    },
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenAccess = { navController.navigate("access") },
                    onOpenAppStorage = { navController.navigate("apps") },
                )
            }

            composable("__browser__") {
                BrowserScreen(
                    encodedPath = ROOT_PLACEHOLDER,
                    navController = navController,
                    homeViewModel = viewModel,
                )
            }

            composable("browser/{path}") { entry ->
                val encodedPath = entry.arguments?.getString("path") ?: ROOT_PLACEHOLDER
                BrowserScreen(
                    encodedPath = encodedPath,
                    navController = navController,
                    homeViewModel = viewModel,
                )
            }

            composable("large") {
                LargeFilesScreen(
                    viewModel = viewModel,
                    onOpenFileDetail = { path -> navController.navigateToDetail(path) },
                )
            }

            composable("search") {
                SearchScreen(
                    viewModel = viewModel,
                    onBrowseDir = { path -> navController.navigateToBrowser(path) },
                    onOpenFileDetail = { path -> navController.navigateToDetail(path) },
                )
            }

            composable("settings") {
                SettingsScreen(navController = navController, viewModel = viewModel)
            }

            composable("access") {
                AccessScreen(navController = navController, viewModel = viewModel)
            }

            composable("apps") {
                AppStorageScreen(navController = navController, viewModel = viewModel)
            }

            composable("detail/{path}") { entry ->
                val encodedPath = entry.arguments?.getString("path") ?: return@composable
                FileDetailScreen(
                    encodedPath = encodedPath,
                    navController = navController,
                    viewModel = viewModel,
                )
            }
        }
    }
}

private const val ROOT_PLACEHOLDER = "__root__"

private fun NavHostController.navigateToBrowser(path: String) {
    val encoded = URLEncoder.encode(path, "UTF-8")
    navigate("browser/$encoded")
}

private fun NavHostController.navigateToDetail(path: String) {
    val encoded = URLEncoder.encode(path, "UTF-8")
    navigate("detail/$encoded")
}
