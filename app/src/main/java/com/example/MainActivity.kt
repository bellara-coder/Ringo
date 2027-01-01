package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ringo.ai.LiveTurnPhase
import com.example.ringo.core.i18n.LocalAppStrings
import com.example.ringo.ui.RingoViewModel
import com.example.ringo.ui.call.ActiveCallScreen
import com.example.ringo.ui.call.AfterCallScreen
import com.example.ringo.ui.call.TalkScreen
import com.example.ringo.ui.components.RingoOrb
import com.example.ringo.ui.history.CallHistoryScreen
import com.example.ringo.ui.home.HomeScreen
import com.example.ringo.ui.memory.MemoryScreen
import com.example.ringo.ui.onboarding.OnboardingScreen
import com.example.ringo.ui.settings.SettingsScreen
import com.example.ringo.ui.settings.VoiceTestScreen
import com.example.ringo.ui.study.StudyScreen
import com.example.ringo.ui.tasks.TaskDetailScreen
import com.example.ringo.ui.tasks.TasksScreen
import com.example.ringo.ui.tasks.WhatCanRingoDoScreen
import com.example.ringo.ui.wakeword.WakeWordScreen
import com.example.ui.theme.RingoBrandGradient
import com.example.ui.theme.RingoTheme
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

@Serializable object RouteHome
@Serializable data class RouteTasks(val initialTab: Int = 0)
@Serializable data class RouteTaskDetail(val planId: Long)
@Serializable object RouteTalk
@Serializable object RouteHistory
@Serializable object RouteMemory
@Serializable object RouteStudy
@Serializable object RouteSettings
@Serializable object RouteWakeWord
@Serializable object RouteCapabilities
@Serializable object RouteVoiceTest

class MainActivity : ComponentActivity() {
    private val vm: RingoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val prefs by vm.prefs.collectAsStateWithLifecycle()
            RingoTheme(themePreference = prefs.themePreference, appLanguage = prefs.uiLanguage) {
                RingoRootApp(
                    vm = vm,
                    onboardingCompleted = prefs.onboardingCompleted,
                    showSplash = true
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!text.isNullOrBlank()) {
                vm.handleIncomingShareText(text)
            } else {
                @Suppress("DEPRECATION")
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) {
                    if (intent.type?.startsWith("image/") == true) {
                        vm.scanImageText(uri, summarizeAfter = true)
                    } else {
                        val content = runCatching {
                            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(6000) } ?: ""
                        }.getOrDefault("")
                        if (content.isNotBlank()) vm.handleIncomingShareText(content)
                    }
                }
            }
        }
    }
}

private data class NavTab(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val isTalkCenter: Boolean = false
)

@Composable
fun RingoRootApp(
    vm: RingoViewModel,
    onboardingCompleted: Boolean,
    showSplash: Boolean = false
) {
    val activeCall by vm.activeCallState.collectAsStateWithLifecycle()
    val postCallSummary by vm.postCallSummary.collectAsStateWithLifecycle()
    val statusMsg by vm.statusMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var splashVisible by remember { mutableStateOf(showSplash) }
    LaunchedEffect(showSplash) {
        if (showSplash) {
            delay(650)
            splashVisible = false
        }
    }

    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearStatusMessage()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            activeCall.active -> {
                ActiveCallScreen(vm)
            }
            postCallSummary != null -> {
                AfterCallScreen(
                    vm = vm,
                    summary = postCallSummary!!,
                    onDone = { vm.clearPostCallSummary() }
                )
            }
            !onboardingCompleted -> {
                OnboardingScreen(vm = vm, onCompleted = {})
            }
            else -> {
                val strings = LocalAppStrings.current
                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val dest = backStackEntry?.destination

                val tabs = listOf(
                    NavTab(RouteHome, strings.navHome, Icons.Filled.Home, Icons.Outlined.Home),
                    NavTab(RouteTasks(0), strings.navTasks, Icons.Filled.CheckCircle, Icons.Outlined.CheckCircle),
                    NavTab(RouteTalk, strings.navTalk, Icons.Filled.GraphicEq, Icons.Filled.GraphicEq, isTalkCenter = true),
                    NavTab(RouteHistory, strings.navHistory, Icons.Filled.History, Icons.Outlined.History),
                    NavTab(RouteSettings, strings.navSettings, Icons.Filled.Settings, Icons.Outlined.Settings)
                )

                val showChrome = dest?.let {
                    !it.hasRoute<RouteTalk>() &&
                        !it.hasRoute<RouteTaskDetail>() &&
                        !it.hasRoute<RouteStudy>() &&
                        !it.hasRoute<RouteMemory>() &&
                        !it.hasRoute<RouteWakeWord>() &&
                        !it.hasRoute<RouteCapabilities>() &&
                        !it.hasRoute<RouteVoiceTest>()
                } ?: true

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 600.dp

                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            if (showChrome && !useRail) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    tonalElevation = 6.dp
                                ) {
                                    NavigationBar(
                                        containerColor = Color.Transparent,
                                        modifier = Modifier.navigationBarsPadding()
                                    ) {
                                        tabs.forEach { tab ->
                                            val selected = when (tab.route) {
                                                is RouteHome -> dest?.hasRoute<RouteHome>() == true
                                                is RouteTasks -> dest?.hasRoute<RouteTasks>() == true
                                                is RouteTalk -> dest?.hasRoute<RouteTalk>() == true
                                                is RouteHistory -> dest?.hasRoute<RouteHistory>() == true
                                                is RouteSettings -> dest?.hasRoute<RouteSettings>() == true
                                                else -> false
                                            }
                                            if (tab.isTalkCenter) {
                                                NavigationBarItem(
                                                    selected = selected,
                                                    onClick = {
                                                        navController.navigate(RouteTalk) {
                                                            launchSingleTop = true
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("nav_talk_center_btn"),
                                                    icon = {
                                                        Box(
                                                            contentAlignment = Alignment.Center,
                                                            modifier = Modifier
                                                                .size(40.dp)
                                                                .shadow(6.dp, CircleShape)
                                                                .clip(CircleShape)
                                                                .background(RingoBrandGradient)
                                                        ) {
                                                            Icon(
                                                                tab.selectedIcon,
                                                                contentDescription = tab.label,
                                                                tint = Color.White,
                                                                modifier = Modifier.size(22.dp)
                                                            )
                                                        }
                                                    },
                                                    label = { Text(tab.label, maxLines = 1, fontWeight = FontWeight.Bold) }
                                                )
                                            } else {
                                                NavigationBarItem(
                                                    selected = selected,
                                                    onClick = {
                                                        navController.navigate(tab.route) {
                                                            launchSingleTop = true
                                                            restoreState = true
                                                        }
                                                    },
                                                    icon = {
                                                        Icon(
                                                            if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                            contentDescription = tab.label
                                                        )
                                                    },
                                                    label = { Text(tab.label, maxLines = 1) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                            if (showChrome && useRail) {
                                NavigationRail {
                                    tabs.forEach { tab ->
                                        val selected = when (tab.route) {
                                            is RouteHome -> dest?.hasRoute<RouteHome>() == true
                                            is RouteTasks -> dest?.hasRoute<RouteTasks>() == true
                                            is RouteTalk -> dest?.hasRoute<RouteTalk>() == true
                                            is RouteHistory -> dest?.hasRoute<RouteHistory>() == true
                                            is RouteSettings -> dest?.hasRoute<RouteSettings>() == true
                                            else -> false
                                        }
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = {
                                                navController.navigate(tab.route) {
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            },
                                            icon = {
                                                if (tab.isTalkCenter) {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .clip(CircleShape)
                                                            .background(RingoBrandGradient)
                                                    ) {
                                                        Icon(tab.selectedIcon, contentDescription = tab.label, tint = Color.White)
                                                    }
                                                } else {
                                                    Icon(
                                                        if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label
                                                    )
                                                }
                                            },
                                            label = { Text(tab.label, maxLines = 1) }
                                        )
                                    }
                                }
                            }

                            Box(modifier = Modifier.weight(1f)) {
                                NavHost(navController = navController, startDestination = RouteHome) {
                                    composable<RouteHome> {
                                        HomeScreen(
                                            vm = vm,
                                            onOpenTalk = { navController.navigate(RouteTalk) },
                                            onOpenTaskDetail = { id -> navController.navigate(RouteTaskDetail(id)) },
                                            onOpenCapabilities = { navController.navigate(RouteCapabilities) },
                                            onOpenStudy = { navController.navigate(RouteStudy) },
                                            onOpenWakeWord = { navController.navigate(RouteWakeWord) },
                                            onOpenSettings = { navController.navigate(RouteSettings) }
                                        )
                                    }
                                    composable<RouteTalk> {
                                        TalkScreen(
                                            vm = vm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                    composable<RouteTasks> { entry ->
                                        val args = entry.toRoute<RouteTasks>()
                                        TasksScreen(
                                            vm = vm,
                                            initialTab = args.initialTab,
                                            snackbarHostState = snackbarHostState,
                                            onOpenTaskDetail = { id -> navController.navigate(RouteTaskDetail(id)) },
                                            onOpenCapabilities = { navController.navigate(RouteCapabilities) }
                                        )
                                    }
                                    composable<RouteTaskDetail> { entry ->
                                        val args = entry.toRoute<RouteTaskDetail>()
                                        TaskDetailScreen(
                                            vm = vm,
                                            planId = args.planId,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                    composable<RouteStudy> {
                                        StudyScreen(
                                            vm = vm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                    composable<RouteHistory> {
                                        CallHistoryScreen(vm = vm)
                                    }
                                    composable<RouteMemory> {
                                        MemoryScreen(
                                            vm = vm,
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                    composable<RouteSettings> {
                                        SettingsScreen(
                                            vm = vm,
                                            onOpenVoiceTest = { navController.navigate(RouteVoiceTest) },
                                            onOpenMemory = { navController.navigate(RouteMemory) },
                                            onOpenWakeWord = { navController.navigate(RouteWakeWord) },
                                            onOpenCapabilities = { navController.navigate(RouteCapabilities) }
                                        )
                                    }
                                    composable<RouteWakeWord> {
                                        WakeWordScreen(vm = vm, onBack = { navController.popBackStack() })
                                    }
                                    composable<RouteVoiceTest> {
                                        VoiceTestScreen(vm = vm, onBack = { navController.popBackStack() })
                                    }
                                    composable<RouteCapabilities> {
                                        WhatCanRingoDoScreen(
                                            vm = vm,
                                            onNavigateToTools = { navController.navigate(RouteTasks(initialTab = 5)) },
                                            onNavigateToStudy = { navController.navigate(RouteStudy) },
                                            onBack = { navController.popBackStack() }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Cold-launch animated Splash overlay
        AnimatedVisibility(
            visible = splashVisible,
            exit = fadeOut()
        ) {
            RingoSplashOverlay(onSkip = { splashVisible = false })
        }
    }
}

@Composable
private fun RingoSplashOverlay(onSkip: () -> Unit) {
    val strings = LocalAppStrings.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable { onSkip() },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            RingoOrb(
                phase = LiveTurnPhase.LISTENING,
                aiAmplitude = 0.65f,
                size = 136.dp
            )
            Text(
                text = strings.appName,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = strings.appTagline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
