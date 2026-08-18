package com.classbell.ui.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.classbell.data.TimetableRepository
import com.classbell.ui.editor.EditorScreen
import com.classbell.ui.editor.PeriodTimesScreen
import com.classbell.ui.home.HomeScreen
import com.classbell.ui.list.TimetableListScreen
import com.classbell.ui.settings.AlertProfilesScreen
import com.classbell.ui.settings.SettingsScreen
import com.classbell.ui.scan.ScanTimetableScreen
import com.classbell.ui.share.ShareContactsScreen
import com.classbell.ui.week.WeekScreen

object Routes {
    const val HOME = "home"
    const val TIMETABLES = "timetables"
    const val WEEK = "week"
    const val SETTINGS = "settings"

    const val EDITOR = "editor/{id}"
    const val PERIOD_TIMES = "periodTimes/{id}"
    const val ALERT_PROFILES = "alertProfiles"
    const val SHARE_CONTACTS = "shareContacts"
    const val SCAN = "scan"

    fun editor(id: Long) = "editor/$id"
    fun periodTimes(id: Long) = "periodTimes/$id"
}

private data class TabDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val TABS = listOf(
    TabDestination(Routes.HOME, "Home", Icons.Filled.Home),
    TabDestination(Routes.TIMETABLES, "Timetables", Icons.AutoMirrored.Filled.ListAlt),
    TabDestination(Routes.WEEK, "Week", Icons.Filled.CalendarViewWeek),
    TabDestination(Routes.SETTINGS, "Settings", Icons.Filled.Settings)
)

@Composable
fun ClassBellRoot(
    repository: TimetableRepository,
    /** Set when the activity was launched with a shared timetable code/file. */
    pendingImport: String?,
    onPendingImportConsumed: () -> Unit,
    navController: NavHostController = rememberNavController()
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in TABS.map { it.route }

    // An incoming share is handed to the Settings tab, where the importer lives.
    var deferredImport by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingImport) {
        if (pendingImport != null) {
            deferredImport = pendingImport
            navController.navigate(Routes.SETTINGS) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    TABS.forEach { tab ->
                        val selected = backStackEntry?.destination?.hierarchy
                            ?.any { it.route == tab.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    // Standard bottom-nav behaviour: single copy of
                                    // each tab, state preserved when switching.
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.fillMaxSize(),
            enterTransition = { fadeIn(tween(220)) },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(220)) },
            popExitTransition = { fadeOut(tween(160)) }
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    repository = repository,
                    contentPadding = innerPadding,
                    onGoToTimetables = { navController.navigate(Routes.TIMETABLES) },
                    onManageShareContacts = { navController.navigate(Routes.SHARE_CONTACTS) }
                )
            }

            composable(Routes.TIMETABLES) {
                TimetableListScreen(
                    repository = repository,
                    contentPadding = innerPadding,
                    onEdit = { id -> navController.navigate(Routes.editor(id)) },
                    onEditPeriodTimes = { id -> navController.navigate(Routes.periodTimes(id)) },
                    onScan = { navController.navigate(Routes.SCAN) }
                )
            }

            composable(Routes.WEEK) {
                WeekScreen(
                    repository = repository,
                    contentPadding = innerPadding,
                    onManageShareContacts = { navController.navigate(Routes.SHARE_CONTACTS) }
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    repository = repository,
                    contentPadding = innerPadding,
                    pendingImport = deferredImport,
                    onPendingImportConsumed = {
                        deferredImport = null
                        onPendingImportConsumed()
                    },
                    onOpenImported = { id -> navController.navigate(Routes.editor(id)) },
                    onOpenAlertProfiles = { navController.navigate(Routes.ALERT_PROFILES) },
                    onOpenShareContacts = { navController.navigate(Routes.SHARE_CONTACTS) }
                )
            }

            composable(
                route = Routes.ALERT_PROFILES,
                enterTransition = {
                    slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(260))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(260)) { it / 3 } + fadeOut(tween(200))
                }
            ) {
                AlertProfilesScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.SHARE_CONTACTS,
                enterTransition = {
                    slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(260))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(260)) { it / 3 } + fadeOut(tween(200))
                }
            ) {
                ShareContactsScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.SCAN,
                enterTransition = {
                    slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(260))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(260)) { it / 3 } + fadeOut(tween(200))
                }
            ) {
                ScanTimetableScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { id ->
                        navController.popBackStack()
                        navController.navigate(Routes.editor(id))
                    },
                    onManualEntry = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.EDITOR,
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
                enterTransition = {
                    slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(260))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(260)) { it / 3 } + fadeOut(tween(200))
                }
            ) { entry ->
                val id = entry.arguments?.getLong("id") ?: return@composable
                EditorScreen(
                    timetableId = id,
                    repository = repository,
                    onBack = { navController.popBackStack() },
                    onOpenPeriodTimes = { navController.navigate(Routes.periodTimes(id)) }
                )
            }

            composable(
                route = Routes.PERIOD_TIMES,
                arguments = listOf(navArgument("id") { type = NavType.LongType }),
                enterTransition = {
                    slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(260))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(260)) { it / 3 } + fadeOut(tween(200))
                }
            ) { entry ->
                val id = entry.arguments?.getLong("id") ?: return@composable
                PeriodTimesScreen(
                    timetableId = id,
                    repository = repository,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
