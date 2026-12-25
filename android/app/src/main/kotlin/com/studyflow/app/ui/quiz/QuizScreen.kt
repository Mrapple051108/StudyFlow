package com.studyflow.app.ui.quiz

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studyflow.app.data.repo.QuizRepository
import com.studyflow.app.ui.components.DifficultyBadge
import com.studyflow.app.ui.components.EmptyStateCard
import com.studyflow.app.ui.components.FlatCard
import com.studyflow.app.ui.components.StatusBadge
import com.studyflow.app.ui.components.StudyMarkdownBlock
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.core.model.Course
import com.studyflow.core.model.Question
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.QuizTypeLabels
import com.studyflow.core.model.SessionAnswerRecord
import com.studyflow.core.model.SessionRecord
import com.studyflow.core.quiz.QuizEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.util.Locale

private val quizJson = Json { ignoreUnknownKeys = true }

private fun formatTimerMmSs(totalSec: Int): String {
    val safe = totalSec.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

/**
 * Isolated 1-second timer composable so ticking never recomposes the rest of QuizScreen.
 */
@Composable
private fun QuizTimerText(
    baseSec: Int,
    startElapsedMs: Long,
    isRunning: Boolean,
) {
    val colors = StudyFlowTheme.colors
    var displaySec by remember(baseSec, startElapsedMs) {
        val elapsed = ((SystemClock.elapsedRealtime() - startElapsedMs) / 1000L).toInt().coerceAtLeast(0)
        mutableIntStateOf(if (isRunning) baseSec + elapsed else baseSec)
    }

    LaunchedEffect(baseSec, startElapsedMs, isRunning) {
        if (!isRunning) return@LaunchedEffect
        while (true) {
            val elapsed = ((SystemClock.elapsedRealtime() - startElapsedMs) / 1000L).toInt().coerceAtLeast(0)
            displaySec = baseSec + elapsed
            delay(1000L)
        }
    }

    Text(
        text = formatTimerMmSs(displaySec),
        style = MaterialTheme.typography.labelSmall.copy(
            fontFeatureSettings = "tnum",
        ),
        color = colors.textMuted,
    )
}

private fun decodeSingleAnswer(rawJson: String?): String {
    if (rawJson.isNullOrBlank()) return ""
    return runCatching { quizJson.decodeFromString<String>(rawJson) }
        .getOrElse { rawJson.trim().removeSurrounding("\"") }
}

private fun decodeMultiAnswer(rawJson: String?): List<String> {
    if (rawJson.isNullOrBlank()) return emptyList()
    return runCatching { quizJson.decodeFromString<List<String>>(rawJson) }
        .getOrElse {
            decodeSingleAnswer(rawJson)
                .replace(",", " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
        }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuizScreen(
    course: Course,
    sessionId: String,
    quizRepo: QuizRepository,
    onFinishNavigateReport: (String) -> Unit,
    onOpenKnowledgeTrace: (courseId: String, query: String, kpHash: String?) -> Unit,
    onExitQuiz: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }

    var isLoading by remember(sessionId) { mutableStateOf(true) }
    var loadError by remember(sessionId) { mutableStateOf<String?>(null) }
    var session by remember(sessionId) { mutableStateOf<SessionRecord?>(null) }
    var questions by remember(sessionId) { mutableStateOf<List<Question>>(emptyList()) }
    val answersMap = remember(sessionId) { mutableStateMapOf<String, SessionAnswerRecord>() }
    val statsMap = remember(sessionId) { mutableStateMapOf<String, QuestionStatRecord>() }
    var wasMistakeBeforeSubmit by remember(sessionId) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    var currentIndex by remember(sessionId) { mutableIntStateOf(0) }
    var sessionBaseSec by remember(sessionId) { mutableIntStateOf(0) }
    var sessionStartMs by remember(sessionId) { mutableStateOf(SystemClock.elapsedRealtime()) }
    var questionStartMs by remember(sessionId) { mutableStateOf(SystemClock.elapsedRealtime()) }

    fun currentTotalElapsedSec(): Int {
        val running = ((SystemClock.elapsedRealtime() - sessionStartMs) / 1000L).toInt().coerceAtLeast(0)
        return (sessionBaseSec + running).coerceAtLeast(0)
    }

    fun currentQuestionElapsedSec(): Int {
        return ((SystemClock.elapsedRealtime() - questionStartMs) / 1000L).toInt().coerceAtLeast(1)
    }

    var selectedMultiMap by remember(sessionId) { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    val scratchpadMap = remember(sessionId) { mutableStateMapOf<String, String>() }
    var revealedSet by remember(sessionId) { mutableStateOf<Set<String>>(emptySet()) }

    var showAnswerSheet by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    var showFinishDialog by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var isFinishing by remember { mutableStateOf(false) }
    var isSessionFinished by remember(sessionId) { mutableStateOf(false) }

    LaunchedEffect(sessionId, course.id) {
        isLoading = true
        loadError = null
        try {
            val loadedSession = quizRepo.getSession(sessionId)
            if (loadedSession == null) {
                loadError = "未找到对应的练习会话，请返回主页重新开始。"
                isLoading = false
                return@LaunchedEffect
            }
            val loadedAnswers = quizRepo.getSessionAnswers(sessionId)
            val loadedStats = quizRepo.getCourseStatsMap(course.id)
            val (resolvedQuestions, firstUnanswered) = withContext(Dispatchers.Default) {
                val resolved = loadedSession.questionHashes.mapNotNull { course.questions[it] }
                val firstIdx = resolved.indexOfFirst { it.qHash !in loadedAnswers }
                resolved to firstIdx
            }
            if (resolvedQuestions.isEmpty()) {
                loadError = "该会话中的题目已不存在或被移除。"
                isLoading = false
                return@LaunchedEffect
            }

            session = loadedSession
            answersMap.clear()
            answersMap.putAll(loadedAnswers)
            statsMap.clear()
            statsMap.putAll(loadedStats)
            questions = resolvedQuestions
            sessionBaseSec = loadedSession.durationSec.coerceAtLeast(0)
            sessionStartMs = SystemClock.elapsedRealtime()
            isSessionFinished = loadedSession.status == "completed"

            currentIndex = if (firstUnanswered >= 0) firstUnanswered else 0
            questionStartMs = SystemClock.elapsedRealtime()
        } catch (e: Exception) {
            loadError = e.message ?: "加载练习会话失败"
        } finally {
            isLoading = false
        }
    }

    LaunchedEffect(currentIndex) {
        questionStartMs = SystemClock.elapsedRealtime()
    }

    val currentQuestion = questions.getOrNull(currentIndex)
    val unansweredCount by remember(sessionId) {
        derivedStateOf { questions.count { it.qHash !in answersMap } }
    }
    val allAnswered = questions.isNotEmpty() && unansweredCount == 0

    fun requestExit() {
        if (!isLoading && questions.isNotEmpty() && unansweredCount > 0 && !isSessionFinished) {
            showExitDialog = true
        } else {
            onExitQuiz()
        }
    }

    fun executeFinish() {
        if (isSubmitting || isFinishing || session == null) return
        isFinishing = true
        showFinishDialog = false
        showAnswerSheet = false
        scope.launch {
            try {
                quizRepo.finishSession(course, sessionId, currentTotalElapsedSec())
                isSessionFinished = true
                onFinishNavigateReport(sessionId)
            } catch (e: Exception) {
                isFinishing = false
                snackbarHostState.showSnackbar(e.message ?: "交卷失败，请重试")
            }
        }
    }

    fun requestFinish() {
        if (isSubmitting || isFinishing || session == null) return
        if (unansweredCount > 0) {
            showFinishDialog = true
        } else {
            executeFinish()
        }
    }

    fun submitQuestionAnswer(
        question: Question,
        userAnswer: String,
        userAnswers: List<String>,
        selfGrade: String?,
    ) {
        if (isSubmitting || question.qHash in answersMap) return
        val prevInMistake = statsMap[question.qHash]?.inMistakeBook == true
        val elapsedForThisQ = currentQuestionElapsedSec()
        isSubmitting = true
        scope.launch {
            try {
                val outcome = quizRepo.submitAnswer(
                    course = course,
                    sessionId = sessionId,
                    qHash = question.qHash,
                    userAnswer = userAnswer,
                    userAnswers = userAnswers,
                    selfGrade = selfGrade,
                    timeSpentSec = elapsedForThisQ,
                )
                wasMistakeBeforeSubmit = wasMistakeBeforeSubmit + (question.qHash to prevInMistake)
                answersMap[question.qHash] = outcome.answer
                statsMap[question.qHash] = outcome.stat

                val feedbackType = if (outcome.grade.isCorrect >= 1.0) {
                    HapticFeedbackType.TextHandleMove
                } else {
                    HapticFeedbackType.LongPress
                }
                haptic.performHapticFeedback(feedbackType)
            } catch (e: Exception) {
                snackbarHostState.showSnackbar(e.message ?: "提交答案失败")
            } finally {
                isSubmitting = false
            }
        }
    }

    fun toggleBookmark(question: Question) {
        val current = statsMap[question.qHash]?.isBookmarked == true
        scope.launch {
            try {
                val updated = quizRepo.updateQuestionFlags(
                    courseId = course.id,
                    qHash = question.qHash,
                    isBookmarked = !current,
                )
                statsMap[question.qHash] = updated
            } catch (e: Exception) {
                snackbarHostState.showSnackbar(e.message ?: "更新收藏状态失败")
            }
        }
    }

    fun toggleMistakeBook(question: Question) {
        val current = statsMap[question.qHash]?.inMistakeBook == true
        scope.launch {
            try {
                val updated = quizRepo.updateQuestionFlags(
                    courseId = course.id,
                    qHash = question.qHash,
                    inMistakeBook = !current,
                )
                statsMap[question.qHash] = updated
                snackbarHostState.showSnackbar(
                    if (updated.inMistakeBook) "已加入错题本" else "已移出错题本",
                )
            } catch (e: Exception) {
                snackbarHostState.showSnackbar(e.message ?: "更新错题本失败")
            }
        }
    }

    BackHandler(enabled = true) {
        if (showAnswerSheet) {
            showAnswerSheet = false
        } else {
            requestExit()
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
        containerColor = colors.canvas,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .statusBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { requestExit() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "退出练习",
                            tint = colors.textPrimary,
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (questions.isNotEmpty()) {
                                "第 ${currentIndex + 1} / ${questions.size} 题"
                            } else {
                                "练习中"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = colors.textPrimary,
                            maxLines = 1,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(12.dp),
                            )
                            QuizTimerText(
                                baseSec = sessionBaseSec,
                                startElapsedMs = sessionStartMs,
                                isRunning = !isLoading && !isSessionFinished && !isFinishing && session != null,
                            )
                        }
                    }

                    if (currentQuestion != null) {
                        val st = statsMap[currentQuestion.qHash]
                        val isBookmarked = st?.isBookmarked == true
                        val inMistakeBook = st?.inMistakeBook == true

                        IconButton(onClick = { toggleBookmark(currentQuestion) }) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = if (isBookmarked) "取消收藏" else "收藏题目",
                                tint = if (isBookmarked) colors.partial else colors.textSecondary,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        IconButton(onClick = { toggleMistakeBook(currentQuestion) }) {
                            Icon(
                                imageVector = if (inMistakeBook) Icons.Rounded.Error else Icons.Outlined.ErrorOutline,
                                contentDescription = if (inMistakeBook) "移出错题本" else "加入错题本",
                                tint = if (inMistakeBook) colors.wrong else colors.textSecondary,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        Surface(
                            onClick = { showAnswerSheet = true },
                            shape = RoundedCornerShape(999.dp),
                            color = colors.subtle,
                            border = BorderStroke(1.dp, colors.borderHairline),
                            tonalElevation = 0.dp,
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GridView,
                                    contentDescription = null,
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "答题卡",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                val targetProgress = if (questions.isNotEmpty()) {
                    answersMap.size.toFloat() / questions.size.toFloat()
                } else {
                    0f
                }
                val animatedProgress by animateFloatAsState(
                    targetValue = targetProgress,
                    animationSpec = tween(250),
                    label = "quizProgress",
                )
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = colors.accent,
                    trackColor = colors.borderHairline,
                )
            }
        },
        bottomBar = {
            if (!isLoading && questions.isNotEmpty() && session != null) {
                val isFirst = currentIndex <= 0
                val isLast = currentIndex >= questions.lastIndex
                val showPrimaryFinish = isLast || allAnswered

                Surface(
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.borderHairline),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { if (!isFirst) currentIndex -= 1 },
                            enabled = !isFirst && !isFinishing,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isFirst) colors.borderHairline else colors.borderStrong,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = colors.textPrimary,
                                disabledContentColor = colors.textMuted,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "上一题",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        if (showPrimaryFinish) {
                            Button(
                                onClick = { requestFinish() },
                                enabled = !isSubmitting && !isFinishing,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accent,
                                    contentColor = colors.accentContrast,
                                ),
                            ) {
                                if (isFinishing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.accentContrast,
                                    )
                                } else {
                                    Text(
                                        text = "交卷查看报告",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        } else {
                            Surface(
                                onClick = { showAnswerSheet = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                color = colors.subtle,
                                border = BorderStroke(1.dp, colors.borderHairline),
                                tonalElevation = 0.dp,
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "已答 ${answersMap.size}/${questions.size}",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFeatureSettings = "tnum",
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }

                        if (!isLast) {
                            if (showPrimaryFinish) {
                                OutlinedButton(
                                    onClick = { currentIndex += 1 },
                                    enabled = !isFinishing,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, colors.borderStrong),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = colors.textPrimary,
                                    ),
                                ) {
                                    Text(
                                        text = "下一题",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                Button(
                                    onClick = { currentIndex += 1 },
                                    enabled = !isFinishing,
                                    shape = RoundedCornerShape(10.dp),
                                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.accent,
                                        contentColor = colors.accentContrast,
                                    ),
                                ) {
                                    Text(
                                        text = "下一题",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                color = colors.accent,
                                strokeWidth = 2.5.dp,
                            )
                            Text(
                                text = "正在加载题目...",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted,
                            )
                        }
                    }
                }

                loadError != null || session == null || currentQuestion == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyStateCard(
                            title = "无法打开本次练习",
                            subtitle = loadError ?: "练习数据不可用，请返回主页重试。",
                            actionLabel = "返回主页",
                            onAction = onExitQuiz,
                        )
                    }
                }

                else -> {
                    val activeSession = session!!
                    AnimatedContent(
                        targetState = currentIndex,
                        transitionSpec = {
                            val forward = targetState >= initialState
                            val enter = slideInHorizontally(tween(240)) { w ->
                                if (forward) w / 3 else -w / 3
                            } + fadeIn(tween(200))
                            val exit = slideOutHorizontally(tween(200)) { w ->
                                if (forward) -w / 4 else w / 4
                            } + fadeOut(tween(150))
                            enter togetherWith exit
                        },
                        label = "questionTransition",
                    ) { index ->
                        val question = questions[index]
                        val answerRecord = answersMap[question.qHash]
                        val statRecord = statsMap[question.qHash]
                        val mapped = remember(question.qHash, activeSession.optionOrders[question.qHash]) {
                            QuizEngine.mapOptionsAndAnswer(question, activeSession.optionOrders[question.qHash])
                        }
                        val scrollState = rememberScrollState()

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(scrollState)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            // Metadata badges
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StatusBadge(
                                    text = question.typeLabel,
                                    containerColor = colors.accentSoft,
                                    contentColor = colors.accent,
                                    borderColor = colors.accentBorder,
                                )
                                StatusBadge(
                                    text = question.module,
                                    containerColor = colors.subtle,
                                    contentColor = colors.textSecondary,
                                    borderColor = colors.borderHairline,
                                )
                                DifficultyBadge(difficulty = question.difficulty)
                                if (question.source.isNotBlank()) {
                                    StatusBadge(
                                        text = question.source,
                                        containerColor = colors.surface,
                                        contentColor = colors.textMuted,
                                        borderColor = colors.borderHairline,
                                    )
                                }
                                if (statRecord?.inMistakeBook == true && answerRecord == null) {
                                    StatusBadge(
                                        text = "错题本中",
                                        containerColor = colors.wrongSoft,
                                        contentColor = colors.wrong,
                                        borderColor = colors.wrongBorder,
                                    )
                                }
                            }

                            // Stem card
                            FlatCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(16.dp),
                            ) {
                                StudyMarkdownBlock(
                                    markdown = question.stem,
                                    backgroundColor = colors.surface,
                                    plainTextStyle = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 25.sp,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            // Question interaction area
                            when (question.type) {
                                QuizTypeLabels.SINGLE_CHOICE -> {
                                    val isLocked = answerRecord != null
                                    val pickedKey = remember(answerRecord?.userAnswerJson) {
                                        decodeSingleAnswer(answerRecord?.userAnswerJson).uppercase(Locale.ROOT)
                                    }
                                    val correctKey = mapped.correctAnswer.trim().uppercase(Locale.ROOT)

                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        mapped.options.forEach { opt ->
                                            val optKey = opt.key.trim().uppercase(Locale.ROOT)
                                            val isPicked = isLocked && optKey == pickedKey
                                            val isCorrect = optKey == correctKey

                                            val optionBg = when {
                                                isLocked && isCorrect -> colors.correctSoft
                                                isLocked && isPicked && !isCorrect -> colors.wrongSoft
                                                else -> colors.surface
                                            }
                                            val optionBorder = when {
                                                isLocked && isCorrect -> colors.correctBorder
                                                isLocked && isPicked && !isCorrect -> colors.wrongBorder
                                                else -> colors.borderHairline
                                            }
                                            val badgeBg = when {
                                                isLocked && isCorrect -> colors.correct
                                                isLocked && isPicked && !isCorrect -> colors.wrong
                                                else -> colors.subtle
                                            }
                                            val badgeFg = when {
                                                isLocked && (isCorrect || isPicked) -> Color.White
                                                else -> colors.textPrimary
                                            }

                                            OptionCard(
                                                optionKey = opt.key,
                                                optionText = opt.text,
                                                backgroundColor = optionBg,
                                                borderColor = optionBorder,
                                                badgeBackground = badgeBg,
                                                badgeForeground = badgeFg,
                                                showCheck = isLocked && isCorrect,
                                                showWrong = isLocked && isPicked && !isCorrect,
                                                trailingTag = when {
                                                    isLocked && isCorrect && isPicked -> "你的选择 · 正确"
                                                    isLocked && isCorrect -> "正确答案"
                                                    isLocked && isPicked -> "你的选择"
                                                    else -> null
                                                },
                                                trailingColor = if (isCorrect) colors.correct else colors.wrong,
                                                enabled = !isLocked && !isSubmitting,
                                                onClick = {
                                                    // Submit mapped displayed key (QuizEngine.gradeAnswer maps with session.optionOrders)
                                                    submitQuestionAnswer(
                                                        question = question,
                                                        userAnswer = opt.key,
                                                        userAnswers = emptyList(),
                                                        selfGrade = null,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }

                                QuizTypeLabels.MULTIPLE_CHOICE -> {
                                    val isLocked = answerRecord != null
                                    val lockedPicks = remember(answerRecord?.userAnswerJson) {
                                        decodeMultiAnswer(answerRecord?.userAnswerJson)
                                            .map { it.trim().uppercase(Locale.ROOT) }
                                            .toSet()
                                    }
                                    val currentPicks = if (isLocked) {
                                        lockedPicks
                                    } else {
                                        selectedMultiMap[question.qHash].orEmpty()
                                    }
                                    val correctSet = mapped.correctAnswers
                                        .map { it.trim().uppercase(Locale.ROOT) }
                                        .toSet()

                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = if (isLocked) "多选题 · 已作答锁定" else "多选题 · 可选择多项后确认提交",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textMuted,
                                        )
                                        mapped.options.forEach { opt ->
                                            val optKey = opt.key.trim().uppercase(Locale.ROOT)
                                            val isSelected = optKey in currentPicks
                                            val isCorrect = optKey in correctSet

                                            val optionBg = when {
                                                isLocked && isCorrect -> colors.correctSoft
                                                isLocked && isSelected && !isCorrect -> colors.wrongSoft
                                                !isLocked && isSelected -> colors.accentSoft
                                                else -> colors.surface
                                            }
                                            val optionBorder = when {
                                                isLocked && isCorrect -> colors.correctBorder
                                                isLocked && isSelected && !isCorrect -> colors.wrongBorder
                                                !isLocked && isSelected -> colors.accentBorder
                                                else -> colors.borderHairline
                                            }
                                            val badgeBg = when {
                                                isLocked && isCorrect -> colors.correct
                                                isLocked && isSelected && !isCorrect -> colors.wrong
                                                !isLocked && isSelected -> colors.accent
                                                else -> colors.subtle
                                            }
                                            val badgeFg = when {
                                                isLocked && (isCorrect || isSelected) -> Color.White
                                                !isLocked && isSelected -> colors.accentContrast
                                                else -> colors.textPrimary
                                            }

                                            OptionCard(
                                                optionKey = opt.key,
                                                optionText = opt.text,
                                                backgroundColor = optionBg,
                                                borderColor = optionBorder,
                                                badgeBackground = badgeBg,
                                                badgeForeground = badgeFg,
                                                showCheck = isLocked && isCorrect,
                                                showWrong = isLocked && isSelected && !isCorrect,
                                                trailingTag = when {
                                                    isLocked && isCorrect && isSelected -> "选对了"
                                                    isLocked && isCorrect && !isSelected -> "漏选"
                                                    isLocked && isSelected && !isCorrect -> "误选"
                                                    else -> null
                                                },
                                                trailingColor = when {
                                                    isLocked && isCorrect && isSelected -> colors.correct
                                                    isLocked && isCorrect && !isSelected -> colors.partial
                                                    else -> colors.wrong
                                                },
                                                enabled = !isLocked && !isSubmitting,
                                                onClick = {
                                                    val next = if (optKey in currentPicks) {
                                                        currentPicks - optKey
                                                    } else {
                                                        currentPicks + optKey
                                                    }
                                                    selectedMultiMap = selectedMultiMap + (question.qHash to next)
                                                },
                                            )
                                        }

                                        if (!isLocked) {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Button(
                                                onClick = {
                                                    val picks = currentPicks.sorted()
                                                    submitQuestionAnswer(
                                                        question = question,
                                                        userAnswer = picks.joinToString(""),
                                                        userAnswers = picks,
                                                        selfGrade = null,
                                                    )
                                                },
                                                enabled = currentPicks.isNotEmpty() && !isSubmitting,
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(12.dp),
                                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                                contentPadding = PaddingValues(vertical = 13.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = colors.accent,
                                                    contentColor = colors.accentContrast,
                                                ),
                                            ) {
                                                Text(
                                                    text = if (currentPicks.isEmpty()) {
                                                        "请至少选择一个选项"
                                                    } else {
                                                        "确认提交（已选 ${currentPicks.sorted().joinToString("")}）"
                                                    },
                                                    style = MaterialTheme.typography.labelLarge,
                                                )
                                            }
                                        }
                                    }
                                }

                                else -> {
                                    // Subjective: short_answer, calculation, coding
                                    val isLocked = answerRecord != null
                                    val isRevealed = isLocked || question.qHash in revealedSet
                                    val lockedScratchText = if (isLocked) {
                                        decodeSingleAnswer(answerRecord?.userAnswerJson)
                                    } else {
                                        ""
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        if (!isLocked) {
                                            SubjectiveScratchpadField(
                                                qHash = question.qHash,
                                                scratchpadMap = scratchpadMap,
                                                enabled = !isSubmitting,
                                            )
                                        } else if (lockedScratchText.isNotBlank()) {
                                            FlatCard(
                                                modifier = Modifier.fillMaxWidth(),
                                                backgroundColor = colors.surface,
                                                borderColor = colors.borderHairline,
                                                contentPadding = PaddingValues(14.dp),
                                            ) {
                                                Text(
                                                    text = "我的作答记录",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.textSecondary,
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = lockedScratchText,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = colors.textPrimary,
                                                )
                                            }
                                        }

                                        if (!isRevealed) {
                                            Button(
                                                onClick = { revealedSet = revealedSet + question.qHash },
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(12.dp),
                                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                                contentPadding = PaddingValues(vertical = 13.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = colors.accent,
                                                    contentColor = colors.accentContrast,
                                                ),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Visibility,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "查看参考答案",
                                                    style = MaterialTheme.typography.labelLarge,
                                                )
                                            }
                                        } else {
                                            FlatCard(
                                                modifier = Modifier.fillMaxWidth(),
                                                backgroundColor = colors.subtle,
                                                borderColor = colors.borderHairline,
                                                contentPadding = PaddingValues(14.dp),
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.AutoAwesome,
                                                        contentDescription = null,
                                                        tint = colors.accent,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Text(
                                                        text = "参考答案",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = colors.textPrimary,
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(8.dp))
                                                StudyMarkdownBlock(
                                                    markdown = question.correctAnswer.ifBlank { "暂无参考答案" },
                                                    backgroundColor = colors.subtle,
                                                    forceRich = true,
                                                    knowledgeTerms = course.terms,
                                                    onKnowledgeClick = { name, kpHash ->
                                                        onOpenKnowledgeTrace(course.id, name, kpHash)
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }

                                            if (!isLocked) {
                                                Text(
                                                    text = "请对照参考答案完成自评并锁定：",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = colors.textSecondary,
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    SelfGradeButton(
                                                        title = "完全掌握",
                                                        subtitle = "100%",
                                                        fg = colors.correct,
                                                        bg = colors.correctSoft,
                                                        border = colors.correctBorder,
                                                        enabled = !isSubmitting,
                                                        modifier = Modifier.weight(1f),
                                                        onClick = {
                                                            submitQuestionAnswer(
                                                                question = question,
                                                                userAnswer = scratchpadMap[question.qHash].orEmpty(),
                                                                userAnswers = emptyList(),
                                                                selfGrade = "correct",
                                                            )
                                                        },
                                                    )
                                                    SelfGradeButton(
                                                        title = "部分掌握",
                                                        subtitle = "50%",
                                                        fg = colors.partial,
                                                        bg = colors.partialSoft,
                                                        border = colors.partialBorder,
                                                        enabled = !isSubmitting,
                                                        modifier = Modifier.weight(1f),
                                                        onClick = {
                                                            submitQuestionAnswer(
                                                                question = question,
                                                                userAnswer = scratchpadMap[question.qHash].orEmpty(),
                                                                userAnswers = emptyList(),
                                                                selfGrade = "partial",
                                                            )
                                                        },
                                                    )
                                                    SelfGradeButton(
                                                        title = "未掌握",
                                                        subtitle = "0%",
                                                        fg = colors.wrong,
                                                        bg = colors.wrongSoft,
                                                        border = colors.wrongBorder,
                                                        enabled = !isSubmitting,
                                                        modifier = Modifier.weight(1f),
                                                        onClick = {
                                                            submitQuestionAnswer(
                                                                question = question,
                                                                userAnswer = scratchpadMap[question.qHash].orEmpty(),
                                                                userAnswers = emptyList(),
                                                                selfGrade = "wrong",
                                                            )
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Post-lock explanation & knowledge points card
                            if (answerRecord != null) {
                                val score = answerRecord.isCorrect
                                val graduatedFromMistake = score >= 1.0 &&
                                    wasMistakeBeforeSubmit[question.qHash] == true
                                val bannerBg = when {
                                    score >= 1.0 -> colors.correctSoft
                                    score > 0.0 -> colors.partialSoft
                                    else -> colors.wrongSoft
                                }
                                val bannerBorder = when {
                                    score >= 1.0 -> colors.correctBorder
                                    score > 0.0 -> colors.partialBorder
                                    else -> colors.wrongBorder
                                }
                                val bannerFg = when {
                                    score >= 1.0 -> colors.correct
                                    score > 0.0 -> colors.partial
                                    else -> colors.wrong
                                }
                                val bannerText = when {
                                    graduatedFromMistake -> "已答对并自动移出错题本 ✓"
                                    score >= 1.0 -> "回答正确 ✓"
                                    score > 0.0 -> "部分掌握 · 已保留在错题本"
                                    else -> "回答有误 · 已加入错题本"
                                }

                                FlatCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    backgroundColor = colors.surface,
                                    borderColor = bannerBorder,
                                    contentPadding = PaddingValues(16.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = bannerBg,
                                        border = BorderStroke(1.dp, bannerBorder),
                                        tonalElevation = 0.dp,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (score >= 1.0) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
                                                contentDescription = null,
                                                tint = bannerFg,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = bannerText,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = bannerFg,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = "${if (answerRecord.earnedScore % 1.0 == 0.0) answerRecord.earnedScore.toInt() else answerRecord.earnedScore} 分",
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontFeatureSettings = "tnum",
                                                    fontWeight = FontWeight.Bold,
                                                ),
                                                color = bannerFg,
                                            )
                                        }
                                    }

                                    if (question.isObjective) {
                                        val correctDisplay = if (question.type == QuizTypeLabels.MULTIPLE_CHOICE) {
                                            mapped.correctAnswers.joinToString("")
                                        } else {
                                            mapped.correctAnswer
                                        }
                                        val userDisplay = if (question.type == QuizTypeLabels.MULTIPLE_CHOICE) {
                                            decodeMultiAnswer(answerRecord.userAnswerJson).joinToString("")
                                        } else {
                                            decodeSingleAnswer(answerRecord.userAnswerJson)
                                        }
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "正确答案：$correctDisplay",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = colors.correct,
                                            )
                                            Text(
                                                text = "你的答案：${userDisplay.ifBlank { "未作答" }}",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (score >= 1.0) colors.textSecondary else colors.wrong,
                                            )
                                        }
                                    }

                                    if (question.explanation.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Text(
                                            text = "题目解析",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.textPrimary,
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        StudyMarkdownBlock(
                                            markdown = question.explanation,
                                            backgroundColor = colors.surface,
                                            knowledgeTerms = course.terms,
                                            onKnowledgeClick = { name, kpHash ->
                                                onOpenKnowledgeTrace(course.id, name, kpHash)
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }

                                    if (question.keyPoints.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = "核心得分点",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.textSecondary,
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        question.keyPoints.forEach { kpText ->
                                            StudyMarkdownBlock(
                                                markdown = "- $kpText",
                                                backgroundColor = colors.surface,
                                                plainTextStyle = MaterialTheme.typography.bodySmall,
                                                knowledgeTerms = course.terms,
                                                onKnowledgeClick = { name, kpHash ->
                                                    onOpenKnowledgeTrace(course.id, name, kpHash)
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }

                                    val kpRefs = remember(question.qHash, course.id) {
                                        course.knowledgePoints(question.knowledgePoints)
                                    }
                                    if (kpRefs.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Text(
                                            text = "关联知识点（点击直达资料原文）",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.textMuted,
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            kpRefs.forEach { kp ->
                                                Surface(
                                                    onClick = {
                                                        onOpenKnowledgeTrace(course.id, kp.name, kp.kpHash)
                                                    },
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = colors.accentSoft,
                                                    border = BorderStroke(1.dp, colors.accentBorder),
                                                    tonalElevation = 0.dp,
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                                            contentDescription = null,
                                                            tint = colors.accent,
                                                            modifier = Modifier.size(13.dp),
                                                        )
                                                        Text(
                                                            text = kp.name,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                            color = colors.accent,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }

    // Answer Sheet Bottom Sheet
    if (showAnswerSheet && questions.isNotEmpty()) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val correctCnt = answersMap.values.count { it.isCorrect >= 1.0 }
        val partialCnt = answersMap.values.count { it.isCorrect > 0.0 && it.isCorrect < 1.0 }
        val wrongCnt = answersMap.values.count { it.isCorrect <= 0.0 }

        ModalBottomSheet(
            onDismissRequest = { showAnswerSheet = false },
            sheetState = sheetState,
            containerColor = colors.surface,
            contentColor = colors.textPrimary,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 8.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.borderStrong),
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "答题卡",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "已答 ${answersMap.size} / ${questions.size}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = colors.textSecondary,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusBadge("正确 $correctCnt", colors.correctSoft, colors.correct, colors.correctBorder)
                    if (partialCnt > 0) {
                        StatusBadge("部分 $partialCnt", colors.partialSoft, colors.partial, colors.partialBorder)
                    }
                    StatusBadge("错误 $wrongCnt", colors.wrongSoft, colors.wrong, colors.wrongBorder)
                    StatusBadge("未答 $unansweredCount", colors.subtle, colors.textSecondary, colors.borderHairline)
                }

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 48.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = questions,
                        key = { idx, q -> "${idx}_${q.qHash}" },
                    ) { idx, q ->
                        val ans = answersMap[q.qHash]
                        val isCurrent = idx == currentIndex
                        val cellBg = when {
                            ans == null -> colors.subtle
                            ans.isCorrect >= 1.0 -> colors.correctSoft
                            ans.isCorrect > 0.0 -> colors.partialSoft
                            else -> colors.wrongSoft
                        }
                        val cellFg = when {
                            ans == null -> colors.textSecondary
                            ans.isCorrect >= 1.0 -> colors.correct
                            ans.isCorrect > 0.0 -> colors.partial
                            else -> colors.wrong
                        }
                        val cellBorder = when {
                            isCurrent -> colors.accent
                            ans == null -> colors.borderHairline
                            ans.isCorrect >= 1.0 -> colors.correctBorder
                            ans.isCorrect > 0.0 -> colors.partialBorder
                            else -> colors.wrongBorder
                        }

                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(cellBg)
                                .border(
                                    width = if (isCurrent) 2.dp else 1.dp,
                                    color = cellBorder,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                .clickable {
                                    currentIndex = idx
                                    showAnswerSheet = false
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = "tnum",
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                ),
                                color = if (isCurrent && ans == null) colors.accent else cellFg,
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)

                Button(
                    onClick = { requestFinish() },
                    enabled = !isSubmitting && !isFinishing,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (allAnswered) colors.accent else colors.textPrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = if (allAnswered) "交卷查看报告" else "提前交卷（还有 $unansweredCount 题未答）",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }

    // Exit Confirmation Dialog
    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            containerColor = colors.surface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "退出练习",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Text(
                    text = "当前还有 $unansweredCount 道题未作答。已提交的进度已自动保存在本地，下次可从主页继续作答。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showExitDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.accent),
                ) {
                    Text("继续作答", style = MaterialTheme.typography.labelLarge)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExitDialog = false
                        onExitQuiz()
                    },
                    shape = RoundedCornerShape(10.dp),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.subtle,
                        contentColor = colors.textPrimary,
                    ),
                ) {
                    Text("暂存进度退出", style = MaterialTheme.typography.labelLarge)
                }
            },
        )
    }

    // Early Finish Confirmation Dialog
    if (showFinishDialog) {
        AlertDialog(
            onDismissRequest = { showFinishDialog = false },
            containerColor = colors.surface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "确认交卷",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Text(
                    text = "还有 $unansweredCount 道题未作答，未答题目将按 0 分计入本次报告。确认现在交卷吗？",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showFinishDialog = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.textSecondary),
                ) {
                    Text("继续作答", style = MaterialTheme.typography.labelLarge)
                }
            },
            confirmButton = {
                Button(
                    onClick = { executeFinish() },
                    enabled = !isSubmitting && !isFinishing,
                    shape = RoundedCornerShape(10.dp),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.accentContrast,
                    ),
                ) {
                    Text("确认交卷", style = MaterialTheme.typography.labelLarge)
                }
            },
        )
    }
}

@Composable
private fun OptionCard(
    optionKey: String,
    optionText: String,
    backgroundColor: Color,
    borderColor: Color,
    badgeBackground: Color,
    badgeForeground: Color,
    showCheck: Boolean,
    showWrong: Boolean,
    trailingTag: String?,
    trailingColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FlatCard(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = backgroundColor,
        borderColor = borderColor,
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = if (enabled) onClick else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(badgeBackground),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    showCheck -> Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = badgeForeground,
                        modifier = Modifier.size(16.dp),
                    )
                    showWrong -> Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = badgeForeground,
                        modifier = Modifier.size(16.dp),
                    )
                    else -> Text(
                        text = optionKey,
                        style = MaterialTheme.typography.labelLarge,
                        color = badgeForeground,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StudyMarkdownBlock(
                    markdown = optionText,
                    backgroundColor = backgroundColor,
                    plainTextStyle = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (trailingTag != null) {
                    Text(
                        text = trailingTag,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = trailingColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubjectiveScratchpadField(
    qHash: String,
    scratchpadMap: SnapshotStateMap<String, String>,
    enabled: Boolean,
) {
    val colors = StudyFlowTheme.colors
    OutlinedTextField(
        value = scratchpadMap[qHash].orEmpty(),
        onValueChange = { next ->
            scratchpadMap[qHash] = next
        },
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 104.dp),
        label = { Text("作答草稿 / 解题要点（可选）") },
        placeholder = {
            Text(
                text = "在此记录你的思路，随后对照参考答案进行自评",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
        },
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.borderHairline,
            focusedContainerColor = colors.surface,
            unfocusedContainerColor = colors.surface,
            focusedTextColor = colors.textPrimary,
            unfocusedTextColor = colors.textPrimary,
        ),
        textStyle = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun SelfGradeButton(
    title: String,
    subtitle: String,
    fg: Color,
    bg: Color,
    border: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = fg.copy(alpha = 0.85f),
                maxLines = 1,
            )
        }
    }
}
