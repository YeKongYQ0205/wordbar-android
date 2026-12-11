package io.github.wordbar.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.wordbar.di.AppContainer
import io.github.wordbar.model.WordbookIds
import io.github.wordbar.ui.components.BounceSurface
import io.github.wordbar.ui.components.bounceClickable
import io.github.wordbar.ui.detail.WordDetailScreen
import io.github.wordbar.ui.home.HomeScreen
import io.github.wordbar.ui.search.SearchScreen
import io.github.wordbar.ui.settings.SettingsScreen
import io.github.wordbar.ui.stats.StatsScreen
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Navigation route constants and URI-safe argument builders.
 */
object AppRoutes {
    const val TABS = "tabs"
    const val SEARCH = "search"
    const val SETTINGS = "settings"

    const val WORD_DETAIL_ARG = "wordLower"
    const val WORD_DETAIL = "word_detail/{$WORD_DETAIL_ARG}"

    const val ACTIVE_BOOK = "library/active_book"
    const val RECENT_LEARNED = "library/recent"
    const val ALL_LEARNED = "library/all_learned"
    const val DATE_FILTER = "library/date_filter"
    const val WORDBOOKS = "library/wordbooks"

    const val WORDBOOK_DETAIL_ARG = "bookId"
    const val WORDBOOK_DETAIL = "library/wordbook/{$WORDBOOK_DETAIL_ARG}"

    const val SAVED_KEY_SELECTED_DATES = "selected_dates"

    fun wordDetail(wordLower: String): String =
        "word_detail/${encodeRouteArg(wordLower.trim().lowercase())}"

    fun wordbookDetail(bookId: String): String =
        "library/wordbook/${encodeRouteArg(bookId)}"

    internal fun encodeRouteArg(raw: String): String =
        URLEncoder.encode(raw, Charsets.UTF_8.name()).replace("+", "%20")

    internal fun decodeRouteArg(encoded: String): String =
        URLDecoder.decode(encoded.replace("+", "%2B"), Charsets.UTF_8.name())
}

/**
 * Top-level 3 tabs shown in the minimalist bottom bar.
 */
enum class MainTab(
    val label: String,
    val icon: ImageVector,
) {
    HOME("学习", Icons.Rounded.School),
    LIBRARY("词库", Icons.Rounded.Inventory2),
    STATS("统计", Icons.Rounded.Analytics),
}

/**
 * External navigation request issued from launcher shortcuts, widgets, or overlay actions.
 */
data class PendingNavTarget(
    val id: Long,
    val tab: MainTab? = null,
    val route: String? = null,
)

/**
 * Ghost-free root navigation host combining a stateful 3-tab shell and opaque horizontal sub-page transitions.
 */
@Composable
fun MainNavHost(
    container: AppContainer,
    initialTab: MainTab = MainTab.HOME,
    pendingNavTarget: PendingNavTarget? = null,
    onNavigationHandled: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER")
    onPinWidgetClick: (() -> Unit)? = null,
) {
    val navController = rememberNavController()
    var selectedTab by rememberSaveable { mutableStateOf(initialTab) }

    fun navigateSingleTop(route: String) {
        navController.navigate(route) {
            launchSingleTop = true
        }
    }

    fun popSafely(expectedRoute: String) {
        if (navController.currentBackStackEntry?.destination?.route == expectedRoute &&
            navController.previousBackStackEntry != null
        ) {
            navController.popBackStack()
        }
    }

    LaunchedEffect(pendingNavTarget?.id) {
        val target = pendingNavTarget ?: return@LaunchedEffect
        target.tab?.let { selectedTab = it }
        val route = target.route
        if (route != null) {
            navController.navigate(route) {
                popUpTo(AppRoutes.TABS) { inclusive = false }
                launchSingleTop = true
            }
        } else {
            navController.popBackStack(AppRoutes.TABS, inclusive = false)
        }
        onNavigationHandled()
    }

    NavHost(
        navController = navController,
        startDestination = AppRoutes.TABS,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        enterTransition = {
            slideInHorizontally(
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            ) { it }
        },
        exitTransition = {
            slideOutHorizontally(
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            ) { -(it * 0.22f).toInt() }
        },
        popEnterTransition = {
            slideInHorizontally(
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
            ) { -(it * 0.22f).toInt() }
        },
        popExitTransition = {
            slideOutHorizontally(
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
            ) { it }
        },
    ) {
        composable(AppRoutes.TABS) {
            OpaqueRouteSurface {
                MainTabsScreen(
                    container = container,
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it },
                    onNavigateRoute = ::navigateSingleTop,
                )
            }
        }

        composable(AppRoutes.SEARCH) {
            OpaqueRouteSurface {
                SearchScreen(
                    container = container,
                    onBack = { popSafely(AppRoutes.SEARCH) },
                    onNavigateToWordDetail = { wordLower ->
                        navigateSingleTop(AppRoutes.wordDetail(wordLower))
                    },
                )
            }
        }

        composable(AppRoutes.SETTINGS) {
            OpaqueRouteSurface {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    SettingsScreen(container = container)
                }
            }
        }

        composable(
            route = AppRoutes.WORD_DETAIL,
            arguments = listOf(
                navArgument(AppRoutes.WORD_DETAIL_ARG) {
                    type = NavType.StringType
                    nullable = true
                },
            ),
        ) { backStackEntry ->
            val wordLower = backStackEntry.arguments?.getString(AppRoutes.WORD_DETAIL_ARG)
                ?: if (backStackEntry.arguments?.containsKey(AppRoutes.WORD_DETAIL_ARG) == true) "null" else ""
            OpaqueRouteSurface {
                WordDetailScreen(
                    wordLower = wordLower,
                    container = container,
                    onBack = { popSafely(AppRoutes.WORD_DETAIL) },
                )
            }
        }

        composable(AppRoutes.ACTIVE_BOOK) {
            OpaqueRouteSurface {
                StubSubPageScreen(
                    title = "在学词书",
                    onBack = { popSafely(AppRoutes.ACTIVE_BOOK) },
                )
            }
        }

        composable(AppRoutes.RECENT_LEARNED) {
            OpaqueRouteSurface {
                StubSubPageScreen(
                    title = "近日已学",
                    onBack = { popSafely(AppRoutes.RECENT_LEARNED) },
                )
            }
        }

        composable(AppRoutes.ALL_LEARNED) { backStackEntry ->
            val selectedDatesList by backStackEntry.savedStateHandle
                .getStateFlow(AppRoutes.SAVED_KEY_SELECTED_DATES, arrayListOf<String>())
                .collectAsState()
            val selectedDates = remember(selectedDatesList) { selectedDatesList.toSet() }
            OpaqueRouteSurface {
                StubSubPageScreen(
                    title = "全部已学",
                    subtitle = if (selectedDates.isEmpty()) null else "已选 ${selectedDates.size} 天",
                    actionLabel = "按日期筛选",
                    onAction = { navigateSingleTop(AppRoutes.DATE_FILTER) },
                    onBack = { popSafely(AppRoutes.ALL_LEARNED) },
                )
            }
        }

        composable(AppRoutes.DATE_FILTER) {
            val initialDates = remember {
                navController.previousBackStackEntry
                    ?.savedStateHandle
                    ?.get<ArrayList<String>>(AppRoutes.SAVED_KEY_SELECTED_DATES)
                    ?.toSet()
                    .orEmpty()
            }
            OpaqueRouteSurface {
                StubSubPageScreen(
                    title = "按日期筛选",
                    subtitle = if (initialDates.isEmpty()) null else "已选 ${initialDates.size} 天",
                    actionLabel = "确定",
                    onAction = {
                        if (navController.currentBackStackEntry?.destination?.route == AppRoutes.DATE_FILTER) {
                            navController.previousBackStackEntry
                                ?.savedStateHandle
                                ?.set(AppRoutes.SAVED_KEY_SELECTED_DATES, ArrayList(initialDates))
                            popSafely(AppRoutes.DATE_FILTER)
                        }
                    },
                    onBack = { popSafely(AppRoutes.DATE_FILTER) },
                )
            }
        }

        composable(AppRoutes.WORDBOOKS) {
            OpaqueRouteSurface {
                StubSubPageScreen(
                    title = "单词本",
                    actionLabel = "生词本",
                    onAction = { navigateSingleTop(AppRoutes.wordbookDetail(WordbookIds.DEFAULT_VOCAB)) },
                    onBack = { popSafely(AppRoutes.WORDBOOKS) },
                )
            }
        }

        composable(
            route = AppRoutes.WORDBOOK_DETAIL,
            arguments = listOf(navArgument(AppRoutes.WORDBOOK_DETAIL_ARG) { type = NavType.StringType }),
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments
                ?.getString(AppRoutes.WORDBOOK_DETAIL_ARG)
                .orEmpty()
            OpaqueRouteSurface {
                StubSubPageScreen(
                    title = if (bookId == WordbookIds.DEFAULT_VOCAB) WordbookIds.DEFAULT_VOCAB_NAME else bookId,
                    onBack = { popSafely(AppRoutes.WORDBOOK_DETAIL) },
                )
            }
        }
    }
}

@Composable
private fun OpaqueRouteSurface(
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        content = content,
    )
}

@Composable
private fun MainTabsScreen(
    container: AppContainer,
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    onNavigateRoute: (String) -> Unit,
) {
    val stateHolder = rememberSaveableStateHolder()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background),
        ) {
            stateHolder.SaveableStateProvider(selectedTab) {
                when (selectedTab) {
                    MainTab.HOME -> HomeScreen(
                        container = container,
                        onNavigateToSearch = { onNavigateRoute(AppRoutes.SEARCH) },
                        onNavigateToSettings = { onNavigateRoute(AppRoutes.SETTINGS) },
                    )
                    MainTab.LIBRARY -> LibraryStubTab(
                        onNavigateRoute = onNavigateRoute,
                    )
                    MainTab.STATS -> Box(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                        StatsScreen(container = container)
                    }
                }
            }
        }

        MinimalBottomBar(
            selectedTab = selectedTab,
            onSelectTab = onSelectTab,
        )
    }
}

@Composable
private fun MinimalBottomBar(
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.0f else 0.90f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 600f),
                        label = "bottom_tab_scale",
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(durationMillis = 160),
                        label = "bottom_tab_tint",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .bounceClickable(pressedScale = 0.90f) { onSelectTab(tab) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = iconTint,
                            modifier = Modifier
                                .size(25.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryStubTab(
    onNavigateRoute: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "词库",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        listOf(
            "在学词书" to AppRoutes.ACTIVE_BOOK,
            "近日已学" to AppRoutes.RECENT_LEARNED,
            "全部已学" to AppRoutes.ALL_LEARNED,
            "单词本" to AppRoutes.WORDBOOKS,
        ).forEach { (label, route) ->
            BounceSurface(
                onClick = { onNavigateRoute(route) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = label,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            }
        }
    }
}

@Composable
private fun StubSubPageScreen(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .bounceClickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (actionLabel != null && onAction != null) {
                Text(
                    text = actionLabel,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .bounceClickable(onClick = onAction)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = subtitle,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}
