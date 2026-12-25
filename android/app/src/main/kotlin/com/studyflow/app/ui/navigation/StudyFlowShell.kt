package com.studyflow.app.ui.navigation

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.studyflow.app.AppContainer
import com.studyflow.app.ui.components.CourseSwitcherSheet
import com.studyflow.app.ui.components.KnowledgeTraceSheet
import com.studyflow.app.ui.components.formatBytes
import com.studyflow.app.ui.home.HomeScreen
import com.studyflow.app.ui.quiz.QuizScreen
import com.studyflow.app.ui.reader.ReaderScreen
import com.studyflow.app.ui.records.RecordsScreen
import com.studyflow.app.ui.report.ReportScreen
import com.studyflow.app.ui.sync.SyncModalSheet
import com.studyflow.app.ui.theme.StudyFlowAppTheme
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.app.ui.theme.parseHexColor
import com.studyflow.core.knowledge.KnowledgeIndex
import com.studyflow.core.model.ActivityOverview
import com.studyflow.core.model.Course
import com.studyflow.core.model.KnowledgeSearchResult
import com.studyflow.core.model.Question
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.QuizConfig
import com.studyflow.core.model.SessionRecord
import com.studyflow.core.model.SyncCheckResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data class ReaderRoute(val docHash: String? = null, val headingId: String? = null)
@Serializable data class RecordsRoute(val achievementTab: String? = null)
@Serializable data class QuizRoute(val courseId: String, val sessionId: String)
@Serializable data class ReportRoute(val courseId: String, val sessionId: String)

private data class CourseDashboardTuple(
    val stats: Map<String, QuestionStatRecord>,
    val mistakes: List<Pair<Question, QuestionStatRecord>>,
    val history: List<SessionRecord>,
    val activeSession: SessionRecord?,
)

@Composable
fun StudyFlowRoot(container: AppContainer) {
    val themeMode by container.settingsStore.themeMode.collectAsState(initial = "system")
    val courses by container.courseRepository.courses.collectAsState()
    val isLoadingCourses by container.courseRepository.loading.collectAsState()
    val savedCourseId by container.settingsStore.currentCourseId.collectAsState(initial = null)
    val activeSessionsMap by container.settingsStore.activeSessionsFlow.collectAsState(initial = emptyMap())

    val currentCourse: Course? = remember(courses, savedCourseId) {
        courses.firstOrNull { it.id == savedCourseId } ?: courses.firstOrNull()
    }

    val isDark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    // Seed default bundled courses once on first launch
    LaunchedEffect(Unit) {
        container.courseRepository.ensureSeededAndLoad()
    }

    // Sync savedCourseId if courses list changed
    LaunchedEffect(courses, savedCourseId) {
        if (courses.isNotEmpty() && courses.none { it.id == savedCourseId }) {
            container.settingsStore.setCurrentCourseId(courses.first().id)
        }
    }

    StudyFlowAppTheme(
        darkTheme = isDark,
        accentHex = currentCourse?.metadata?.accentColor,
    ) {
        StudyFlowShell(
            container = container,
            courses = courses,
            isLoadingCourses = isLoadingCourses,
            currentCourse = currentCourse,
            activeSessionsMap = activeSessionsMap,
            isDark = isDark,
            onToggleTheme = {
                container.settingsStore.setThemeMode(if (isDark) "light" else "dark")
            },
        )
    }
}

@Composable
private fun StudyFlowShell(
    container: AppContainer,
    courses: List<Course>,
    isLoadingCourses: Boolean,
    currentCourse: Course?,
    activeSessionsMap: Map<String, String>,
    isDark: Boolean,
    onToggleTheme: suspend () -> Unit,
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = StudyFlowTheme.colors

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val isTopLevel = currentDest == null ||
        currentDest.hasRoute<HomeRoute>() ||
        currentDest.hasRoute<ReaderRoute>() ||
        currentDest.hasRoute<RecordsRoute>()

    // Shared reactive dashboard states
    var selectedYear by remember { mutableStateOf<Int?>(null) }
    var overview by remember { mutableStateOf<ActivityOverview?>(null) }
    // Single atomic dashboard state to avoid 4 cascading recomposition waves
    var courseStatsMap by remember { mutableStateOf<Map<String, QuestionStatRecord>>(emptyMap()) }
    var mistakes by remember { mutableStateOf<List<Pair<Question, QuestionStatRecord>>>(emptyList()) }
    var history by remember { mutableStateOf<List<SessionRecord>>(emptyList()) }
    var activeSession by remember { mutableStateOf<SessionRecord?>(null) }
    var overviewRefreshTrigger by remember { mutableStateOf(0) }
    var courseRefreshTrigger by remember { mutableStateOf(0) }

    // Modal sheets state
    var showCourseSwitcher by remember { mutableStateOf(false) }
    var showSyncSheet by remember { mutableStateOf(false) }
    var lastSyncCheck by remember { mutableStateOf<SyncCheckResult?>(null) }
    var knowledgeTraceResult by remember { mutableStateOf<KnowledgeSearchResult?>(null) }
    var knowledgeTraceCourseId by remember { mutableStateOf<String?>(null) }
    var readerTargetDoc by remember { mutableStateOf<String?>(null) }
    var readerTargetHeading by remember { mutableStateOf<String?>(null) }

    // Load cross-course overview independently so switching courses or sessions never recomputes the 365-day grid
    LaunchedEffect(courses, selectedYear, overviewRefreshTrigger) {
        overview = withContext(Dispatchers.IO) {
            container.statsRepository.getActivityOverview(courses, selectedYear)
        }
    }

    // Batch per-course Room queries into a single IO hop and single snapshot update
    LaunchedEffect(currentCourse?.id, activeSessionsMap, courseRefreshTrigger) {
        val course = currentCourse
        if (course != null) {
            val cid = course.id
            val activeSid = activeSessionsMap[cid]
            val (stats, mList, hList, activeSess) = withContext(Dispatchers.IO) {
                val s = container.quizRepository.getCourseStatsMap(cid)
                val m = container.quizRepository.deriveMistakesFromStats(course, s)
                val h = container.quizRepository.getCourseHistory(cid, 30)
                val a = if (!activeSid.isNullOrBlank()) {
                    container.quizRepository.getSession(activeSid)?.takeIf { it.status == "in_progress" }
                } else {
                    null
                }
                CourseDashboardTuple(s, m, h, a)
            }
            courseStatsMap = stats
            mistakes = mList
            history = hList
            activeSession = activeSess
        } else {
            courseStatsMap = emptyMap()
            mistakes = emptyList()
            history = emptyList()
            activeSession = null
        }
    }

    // SAF local ZIP course importer
    val zipImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                container.courseRepository.importCourseZip(context.contentResolver, uri)
            }.onSuccess { imported ->
                container.settingsStore.setCurrentCourseId(imported.id)
                lastSyncCheck = null
                overviewRefreshTrigger++
                courseRefreshTrigger++
                snackbarHostState.showSnackbar("已导入课程「${imported.metadata.name}」（${imported.questions.size} 题）")
            }.onFailure { err ->
                snackbarHostState.showSnackbar("导入失败：${err.message ?: "请检查 ZIP 课程包结构"}")
            }
        }
    }

    val triggerImportZip: () -> Unit = {
        zipImportLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
    }

    val triggerDeleteCourse: (String, Boolean) -> Unit = { courseId, clearRecords ->
        scope.launch {
            runCatching {
                container.courseRepository.deleteCourse(courseId, clearRecords)
            }.onSuccess { res ->
                lastSyncCheck = null
                overviewRefreshTrigger++
                courseRefreshTrigger++
                val recHint = if (res.clearedRecords) "并已清除该课程学习记录" else "学习记录已保留"
                snackbarHostState.showSnackbar("已删除课程，释放 ${formatBytes(res.freedBytes)}（$recHint）")
            }.onFailure { err ->
                snackbarHostState.showSnackbar("删除失败：${err.message ?: "未知错误"}")
            }
        }
    }

    val triggerRestoreBundled: () -> Unit = {
        scope.launch {
            runCatching {
                container.courseRepository.restoreBundledCourses()
            }.onSuccess { count ->
                lastSyncCheck = null
                overviewRefreshTrigger++
                courseRefreshTrigger++
                snackbarHostState.showSnackbar("已恢复预置课程（共 $count 门）")
            }.onFailure { err ->
                snackbarHostState.showSnackbar("恢复失败：${err.message ?: "未知错误"}")
            }
        }
    }

    val triggerKnowledgeTrace: (String, String, String?) -> Unit = { cid, query, kpHash ->
        scope.launch {
            val targetCourse = container.courseRepository.getCourse(cid) ?: currentCourse ?: return@launch
            val result = withContext(Dispatchers.Default) {
                KnowledgeIndex.searchKnowledge(targetCourse, query, kpHash = kpHash, limit = 8)
            }
            knowledgeTraceCourseId = targetCourse.id
            knowledgeTraceResult = result
        }
    }

    val triggerStartQuiz: (QuizConfig) -> Unit = { config ->
        val course = currentCourse
        if (course != null) {
            scope.launch {
                runCatching {
                    container.quizRepository.createSession(course, config)
                }.onSuccess { session ->
                    courseRefreshTrigger++
                    navController.navigate(QuizRoute(course.id, session.sessionId))
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: "创建练习失败")
                }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.canvas,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (isTopLevel) {
                StudyFlowTopBar(
                    currentCourse = currentCourse,
                    isDark = isDark,
                    onOpenSwitcher = { showCourseSwitcher = true },
                    onOpenSync = { showSyncSheet = true },
                    onReload = {
                        scope.launch {
                            val list = container.courseRepository.reloadCourses()
                            overviewRefreshTrigger++
                            courseRefreshTrigger++
                            val totalQ = list.sumOf { it.questions.size }
                            snackbarHostState.showSnackbar("已热重载：${list.size} 门课程 · $totalQ 题")
                        }
                    },
                    onToggleTheme = { scope.launch { onToggleTheme() } },
                )
            }
        },
        bottomBar = {
            if (isTopLevel) {
                StudyFlowBottomBar(
                    currentDestIsHome = currentDest == null || currentDest.hasRoute<HomeRoute>(),
                    currentDestIsReader = currentDest?.hasRoute<ReaderRoute>() == true,
                    currentDestIsRecords = currentDest?.hasRoute<RecordsRoute>() == true,
                    onSelectHome = {
                        navController.navigate(HomeRoute) {
                            popUpTo(HomeRoute) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onSelectReader = {
                        navController.navigate(ReaderRoute()) {
                            popUpTo(HomeRoute) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                    onSelectRecords = {
                        navController.navigate(RecordsRoute()) {
                            popUpTo(HomeRoute) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        if (isLoadingCourses && courses.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = colors.accent)
            }
        } else {
            NavHost(
                navController = navController,
                startDestination = HomeRoute,
                enterTransition = { fadeIn(tween(150)) },
                exitTransition = { fadeOut(tween(120)) },
                popEnterTransition = { fadeIn(tween(150)) },
                popExitTransition = { fadeOut(tween(120)) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                composable<HomeRoute> {
                    HomeScreen(
                        course = currentCourse,
                        courses = courses,
                        overview = overview,
                        courseStatsMap = courseStatsMap,
                        activeSession = activeSession,
                        onResumeSession = { sid ->
                            currentCourse?.let { c ->
                                navController.navigate(QuizRoute(c.id, sid))
                            }
                        },
                        onStartQuiz = triggerStartQuiz,
                        onOpenReader = {
                            navController.navigate(ReaderRoute()) {
                                popUpTo(HomeRoute) { saveState = true }
                                launchSingleTop = true
                            }
                        },
                        onOpenRecords = { tab ->
                            navController.navigate(RecordsRoute(achievementTab = tab)) {
                                popUpTo(HomeRoute) { saveState = true }
                                launchSingleTop = true
                            }
                        },
                        onOpenSync = { showSyncSheet = true },
                        onRestoreBundled = triggerRestoreBundled,
                        onImportZip = triggerImportZip,
                    )
                }

                composable<ReaderRoute> { entry ->
                    val route = entry.toRoute<ReaderRoute>()
                    ReaderScreen(
                        course = currentCourse,
                        initialDocHash = readerTargetDoc ?: route.docHash,
                        initialHeadingId = readerTargetHeading ?: route.headingId,
                        statsRepo = container.statsRepository,
                        onClearInitialTarget = {
                            readerTargetDoc = null
                            readerTargetHeading = null
                        },
                    )
                }

                composable<RecordsRoute> { entry ->
                    val route = entry.toRoute<RecordsRoute>()
                    RecordsScreen(
                        course = currentCourse,
                        courses = courses,
                        overview = overview,
                        mistakes = mistakes,
                        history = history,
                        initialAchievementTab = route.achievementTab,
                        onSelectYear = { y -> selectedYear = y },
                        onSetDailyGoal = { goal ->
                            scope.launch {
                                container.statsRepository.setDailyGoal(goal)
                                overviewRefreshTrigger++
                            }
                        },
                        onRefreshQuests = { questScope ->
                            scope.launch {
                                overview = container.statsRepository.refreshQuestRotation(courses, questScope, targetYear = selectedYear)
                            }
                        },
                        onStartMistakeDrill = {
                            triggerStartQuiz(QuizConfig(mode = "mistakes", totalCount = 0))
                        },
                        onRemoveMistake = { qHash ->
                            val cid = currentCourse?.id ?: return@RecordsScreen
                            scope.launch {
                                container.quizRepository.updateQuestionFlags(cid, qHash, inMistakeBook = false)
                                courseRefreshTrigger++
                                snackbarHostState.showSnackbar("已移出错题本")
                            }
                        },
                        onOpenReport = { sid ->
                            val cid = currentCourse?.id ?: return@RecordsScreen
                            navController.navigate(ReportRoute(cid, sid))
                        },
                        onOpenKnowledgeTrace = triggerKnowledgeTrace,
                    )
                }

                composable<QuizRoute> { entry ->
                    val route = entry.toRoute<QuizRoute>()
                    val targetCourse = container.courseRepository.getCourse(route.courseId) ?: currentCourse
                    if (targetCourse != null) {
                        QuizScreen(
                            course = targetCourse,
                            sessionId = route.sessionId,
                            quizRepo = container.quizRepository,
                            onFinishNavigateReport = { sid ->
                                overviewRefreshTrigger++
                                courseRefreshTrigger++
                                navController.navigate(ReportRoute(targetCourse.id, sid)) {
                                    popUpTo(QuizRoute(route.courseId, route.sessionId)) { inclusive = true }
                                }
                            },
                            onOpenKnowledgeTrace = triggerKnowledgeTrace,
                            onExitQuiz = {
                                courseRefreshTrigger++
                                navController.popBackStack()
                            },
                        )
                    }
                }

                composable<ReportRoute> { entry ->
                    val route = entry.toRoute<ReportRoute>()
                    val targetCourse = container.courseRepository.getCourse(route.courseId) ?: currentCourse
                    if (targetCourse != null) {
                        ReportScreen(
                            course = targetCourse,
                            sessionId = route.sessionId,
                            quizRepo = container.quizRepository,
                            onRetryWrong = { srcSid ->
                                scope.launch {
                                    runCatching {
                                        container.quizRepository.createSession(
                                            targetCourse,
                                            QuizConfig(mode = "retry_session", sourceSessionId = srcSid),
                                        )
                                    }.onSuccess { newSession ->
                                        courseRefreshTrigger++
                                        navController.navigate(QuizRoute(targetCourse.id, newSession.sessionId)) {
                                            popUpTo(ReportRoute(route.courseId, route.sessionId)) { inclusive = true }
                                        }
                                    }.onFailure { err ->
                                        snackbarHostState.showSnackbar(err.message ?: "本次没有可重练的错题")
                                    }
                                }
                            },
                            onOpenKnowledgeTrace = triggerKnowledgeTrace,
                            onBackHome = {
                                courseRefreshTrigger++
                                navController.navigate(HomeRoute) {
                                    popUpTo(HomeRoute) { inclusive = true }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showCourseSwitcher) {
        CourseSwitcherSheet(
            courses = courses,
            currentCourseId = currentCourse?.id,
            onSelectCourse = { nextId ->
                showCourseSwitcher = false
                scope.launch {
                    container.settingsStore.setCurrentCourseId(nextId)
                }
            },
            onDeleteCourse = { cid, clearRecords ->
                triggerDeleteCourse(cid, clearRecords)
            },
            onImportZip = {
                showCourseSwitcher = false
                triggerImportZip()
            },
            onRestoreBundled = {
                showCourseSwitcher = false
                triggerRestoreBundled()
            },
            onDismiss = { showCourseSwitcher = false },
        )
    }

    if (showSyncSheet) {
        SyncModalSheet(
            syncClient = container.syncClient,
            settingsStore = container.settingsStore,
            lastCheckResult = lastSyncCheck,
            onUpdateCheckResult = { lastSyncCheck = it },
            onSynced = { result ->
                overviewRefreshTrigger++
                courseRefreshTrigger++
                scope.launch {
                    val backupCount = result.updatedCourses.sumOf { it.filesBackedUp }
                    val msg = buildString {
                        append("同步完成：更新 ${result.updatedCourses.size} 门课程 / ${result.totalFilesWritten} 个文件")
                        if (backupCount > 0) append("（已自动备份 $backupCount 个本地旧文件）")
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            },
            onDeleteCourse = { cid, clearRecords ->
                triggerDeleteCourse(cid, clearRecords)
            },
            onDismiss = { showSyncSheet = false },
        )
    }

    val trace = knowledgeTraceResult
    if (trace != null) {
        KnowledgeTraceSheet(
            result = trace,
            onOpenInReader = { docHash, headingId ->
                val targetCid = knowledgeTraceCourseId
                knowledgeTraceResult = null
                scope.launch {
                    if (targetCid != null && targetCid != currentCourse?.id) {
                        container.settingsStore.setCurrentCourseId(targetCid)
                    }
                    readerTargetDoc = docHash
                    readerTargetHeading = headingId
                    navController.navigate(ReaderRoute(docHash = docHash, headingId = headingId)) {
                        launchSingleTop = true
                    }
                }
            },
            onDismiss = { knowledgeTraceResult = null },
        )
    }
}

@Composable
private fun StudyFlowTopBar(
    currentCourse: Course?,
    isDark: Boolean,
    onOpenSwitcher: () -> Unit,
    onOpenSync: () -> Unit,
    onReload: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = "StudyFlow",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.subtle)
                        .border(1.dp, colors.borderHairline, RoundedCornerShape(999.dp))
                        .clickable(onClick = onOpenSwitcher)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(parseHexColor(currentCourse?.metadata?.accentColor, colors.accent)),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = currentCourse?.metadata?.shortName?.ifBlank { currentCourse.metadata.name } ?: "无课程",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "切换课程",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenSync, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = "课程仓库与同步",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onReload, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "热重载题库",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(onClick = onToggleTheme, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = if (isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        contentDescription = "切换主题",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        HorizontalDivider(
            modifier = Modifier.align(Alignment.BottomCenter),
            thickness = 1.dp,
            color = colors.borderHairline,
        )
    }
}

@Composable
private fun StudyFlowBottomBar(
    currentDestIsHome: Boolean,
    currentDestIsReader: Boolean,
    currentDestIsRecords: Boolean,
    onSelectHome: () -> Unit,
    onSelectReader: () -> Unit,
    onSelectRecords: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface),
    ) {
        HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
        NavigationBar(
            modifier = Modifier.navigationBarsPadding(),
            containerColor = colors.surface,
            tonalElevation = 0.dp,
        ) {
            val itemColors = NavigationBarItemDefaults.colors(
                selectedIconColor = colors.accent,
                selectedTextColor = colors.accent,
                indicatorColor = colors.accentSoft,
                unselectedIconColor = colors.textSecondary,
                unselectedTextColor = colors.textSecondary,
            )
            NavigationBarItem(
                selected = currentDestIsHome,
                onClick = onSelectHome,
                icon = { Icon(Icons.Outlined.Home, contentDescription = "主页") },
                label = { Text("主页") },
                colors = itemColors,
            )
            NavigationBarItem(
                selected = currentDestIsReader,
                onClick = onSelectReader,
                icon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = "资料阅读") },
                label = { Text("资料阅读") },
                colors = itemColors,
            )
            NavigationBarItem(
                selected = currentDestIsRecords,
                onClick = onSelectRecords,
                icon = { Icon(Icons.Outlined.BarChart, contentDescription = "错题统计") },
                label = { Text("错题统计") },
                colors = itemColors,
            )
        }
    }
}
