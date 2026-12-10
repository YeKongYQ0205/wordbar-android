package io.github.wordbar.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.wordbar.di.AppContainer
import io.github.wordbar.ui.dicts.DictsScreen
import io.github.wordbar.ui.home.HomeScreen
import io.github.wordbar.ui.settings.SettingsScreen
import io.github.wordbar.ui.stats.StatsScreen

enum class MainTab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "控制", Icons.Rounded.Home),
    DICTS("dicts", "词库", Icons.AutoMirrored.Rounded.MenuBook),
    STATS("stats", "统计", Icons.Rounded.BarChart),
    SETTINGS("settings", "设置", Icons.Rounded.Settings),
}

@Composable
fun MainNavHost(
    container: AppContainer,
    startRoute: String = MainTab.HOME.route,
    pendingNavigationRoute: String? = null,
    onNavigationHandled: () -> Unit = {},
    onPinWidgetClick: (() -> Unit)? = null,
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(pendingNavigationRoute) {
        if (pendingNavigationRoute != null) {
            navigateTo(pendingNavigationRoute)
            onNavigationHandled()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = { navigateTo(tab.route) },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = startRoute,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(MainTab.HOME.route) {
                HomeScreen(
                    container = container,
                    onNavigateToDicts = { navigateTo(MainTab.DICTS.route) },
                    onNavigateToSettings = { navigateTo(MainTab.SETTINGS.route) },
                    onPinWidgetClick = onPinWidgetClick,
                )
            }
            composable(MainTab.DICTS.route) {
                DictsScreen(container = container)
            }
            composable(MainTab.STATS.route) {
                StatsScreen(container = container)
            }
            composable(MainTab.SETTINGS.route) {
                SettingsScreen(container = container)
            }
        }
    }
}
