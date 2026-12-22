package com.smartstudy.ai.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smartstudy.ai.domain.repository.ProfileRepository
import androidx.navigation.navArgument
import com.smartstudy.ai.ui.challenge.ChallengeScreen
import com.smartstudy.ai.ui.library.DocumentViewerScreen
import com.smartstudy.ai.ui.library.ModuleDetailScreen
import com.smartstudy.ai.ui.progress.ModuleReportScreen
import com.smartstudy.ai.ui.settings.AccountScreen
import com.smartstudy.ai.ui.settings.SettingsScreen
import com.smartstudy.ai.ui.home.HomeScreen
import com.smartstudy.ai.ui.modules.ModulesScreen
import com.smartstudy.ai.ui.onboarding.OnboardingScreen
import com.smartstudy.ai.ui.progress.ProgressScreen
import com.smartstudy.ai.ui.revision.RevisionScreen
import com.smartstudy.ai.ui.theme.StudyTheme
import com.smartstudy.ai.ui.tutor.TutorScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface RootState {
    data object Loading : RootState
    data object NeedsOnboarding : RootState
    data object Ready : RootState
}

@HiltViewModel
class RootViewModel @Inject constructor(profiles: ProfileRepository) : ViewModel() {
    val state: StateFlow<RootState> = profiles.observeProfile()
        .map { if (it == null) RootState.NeedsOnboarding else RootState.Ready }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RootState.Loading)
}

object Routes {
    const val HOME = "home"
    const val MODULES = "modules"
    const val CHALLENGE = "challenge"
    const val TUTOR = "tutor"
    const val PROGRESS = "progress"
    const val REVISION = "revision?mode={mode}"
    const val MODULE = "module/{id}"
    const val DOCUMENT = "document/{id}?pageId={pageId}"
    const val SETTINGS = "settings"
    const val ACCOUNT = "account"
    const val REPORT = "report/{id}"
    const val GAMES = "games"
    const val GAME = "game/{id}"
    const val LESSONS = "lessons"
    const val LESSON = "lesson/{id}"

    fun revision(mode: String = "due") = "revision?mode=$mode"
    fun module(id: String) = "module/$id"
    fun document(id: String, pageId: String? = null) = "document/$id" + (pageId?.let { "?pageId=$it" } ?: "")
    fun report(id: String) = "report/$id"
    fun game(id: String) = "game/$id"
    fun lesson(id: String) = "lesson/$id"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Home", Icons.Outlined.Home),
    Tab(Routes.MODULES, "Modules", Icons.Outlined.Folder),
    Tab(Routes.CHALLENGE, "Challenge", Icons.Outlined.EmojiEvents),
    Tab(Routes.TUTOR, "Tutor", Icons.Outlined.ChatBubbleOutline),
    Tab(Routes.PROGRESS, "Progress", Icons.Outlined.BarChart),
)

@Composable
fun SmartStudyRoot(openTarget: String? = null, onTargetHandled: () -> Unit = {}, vm: RootViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (state) {
            RootState.Loading -> Unit
            RootState.NeedsOnboarding -> OnboardingScreen()
            RootState.Ready -> {
                MainShell(openTarget, onTargetHandled)
                com.smartstudy.ai.ui.engage.CelebrationHost()
            }
        }
    }
}

@Composable
private fun MainShell(openTarget: String?, onTargetHandled: () -> Unit) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val showBar = tabs.any { it.route == route }

    // Opened from a notification or the widget.
    androidx.compose.runtime.LaunchedEffect(openTarget) {
        when (openTarget) {
            com.smartstudy.ai.notifications.Notifier.OPEN_REVISION -> nav.navigate(Routes.revision())
            com.smartstudy.ai.notifications.Notifier.OPEN_CHALLENGE -> nav.navigateToTab(Routes.CHALLENGE)
        }
        if (openTarget != null) onTargetHandled()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { if (showBar) BottomBar(route, nav) },
    ) { padding ->
        NavHost(nav, startDestination = Routes.HOME, modifier = Modifier.padding(padding)) {
            composable(Routes.HOME) {
                HomeScreen(
                    onOpenChallenge = { nav.navigateToTab(Routes.CHALLENGE) },
                    onStartRevision = { nav.navigate(Routes.revision()) },
                    onOpenModules = { nav.navigateToTab(Routes.MODULES) },
                    onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                    onOpenBookmarks = { nav.navigate(Routes.revision("bookmarks")) },
                    onOpenGames = { nav.navigate(Routes.GAMES) },
                    onOpenLessons = { nav.navigate(Routes.LESSONS) },
                )
            }
            composable(Routes.MODULES) { ModulesScreen(onOpenModule = { nav.navigate(Routes.module(it)) }) }
            composable(Routes.CHALLENGE) { ChallengeScreen(onOpenSettings = { nav.navigate(Routes.ACCOUNT) }) }
            composable(Routes.TUTOR) {
                androidx.compose.foundation.layout.Column {
                    com.smartstudy.ai.ui.components.Panel(androidx.compose.ui.Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), padding = 12.dp,
                        onClick = { nav.navigate(Routes.LESSONS) }) {
                        Text("🎧  Voice lessons: your tutor teaches 2 chapters a day out loud", style = MaterialTheme.typography.bodyMedium)
                    }
                    TutorScreen(onOpenSource = { doc, page -> nav.navigate(Routes.document(doc, page)) }, onSignIn = { nav.navigate(Routes.ACCOUNT) })
                }
            }
            composable(Routes.PROGRESS) { ProgressScreen(onOpenReport = { nav.navigate(Routes.report(it)) }, onSignIn = { nav.navigate(Routes.ACCOUNT) }) }
            composable(Routes.REVISION, arguments = listOf(navArgument("mode") { defaultValue = "due" })) { e ->
                RevisionScreen(onClose = { nav.popBackStack() }, mode = e.arguments?.getString("mode") ?: "due")
            }
            composable(Routes.MODULE) { e ->
                ModuleDetailScreen(moduleId = e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() },
                    onOpenDocument = { nav.navigate(Routes.document(it)) }, onOpenReport = { nav.navigate(Routes.report(it)) })
            }
            composable(Routes.DOCUMENT, arguments = listOf(navArgument("pageId") { nullable = true; defaultValue = null })) { e ->
                DocumentViewerScreen(documentId = e.arguments?.getString("id").orEmpty(), focusPageId = e.arguments?.getString("pageId"),
                    onBack = { nav.popBackStack() })
            }
            composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }, onAccount = { nav.navigate(Routes.ACCOUNT) }) }
            composable(Routes.ACCOUNT) { AccountScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.GAMES) { com.smartstudy.ai.ui.engage.GamesScreen(onBack = { nav.popBackStack() }, onPlay = { nav.navigate(Routes.game(it)) }) }
            composable(Routes.GAME) { e -> com.smartstudy.ai.ui.engage.GamePlayScreen(e.arguments?.getString("id") ?: "speed", onBack = { nav.popBackStack() }) }
            composable(Routes.LESSONS) { com.smartstudy.ai.ui.engage.LessonsScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate(Routes.lesson(it)) }) }
            composable(Routes.LESSON) { e -> com.smartstudy.ai.ui.engage.LessonPlayerScreen(e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }) }
            composable(Routes.REPORT) { e -> ModuleReportScreen(moduleId = e.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }) }
        }
    }
}

@Composable
private fun BottomBar(current: String?, nav: NavHostController) {
    NavigationBar(containerColor = StudyTheme.colors.navBar) {
        tabs.forEach { tab ->
            NavigationBarItem(
                selected = current == tab.route,
                onClick = { nav.navigateToTab(tab.route) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = StudyTheme.colors.accentSoft,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = StudyTheme.colors.accentTint,
                    unselectedIconColor = StudyTheme.colors.muted,
                    unselectedTextColor = StudyTheme.colors.muted,
                ),
            )
        }
    }
}

private fun NavHostController.navigateToTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}
