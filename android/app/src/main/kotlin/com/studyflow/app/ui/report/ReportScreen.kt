package com.studyflow.app.ui.report

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.studyflow.app.data.repo.QuizRepository
import com.studyflow.app.ui.components.DifficultyBadge
import com.studyflow.app.ui.components.EmptyStateCard
import com.studyflow.app.ui.components.FilterChipPill
import com.studyflow.app.ui.components.FlatCard
import com.studyflow.app.ui.components.ScoreRingCanvas
import com.studyflow.app.ui.components.StatusBadge
import com.studyflow.app.ui.components.StudyMarkdownBlock
import com.studyflow.app.ui.components.WrongKnowledgeDonutChart
import com.studyflow.app.ui.components.formatDuration
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.core.model.Course
import com.studyflow.core.model.CourseReport
import com.studyflow.core.model.QuizTypeLabels
import com.studyflow.core.model.ReportQuestionItem
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.util.Locale

private val reportJson = Json { ignoreUnknownKeys = true }

private fun formatScoreValue(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}

private fun decodeReportUserAnswer(item: ReportQuestionItem): String {
    val raw = item.userAnswerJson ?: return "未作答"
    return if (item.type == QuizTypeLabels.MULTIPLE_CHOICE) {
        val list = runCatching { reportJson.decodeFromString<List<String>>(raw) }.getOrNull()
        list?.joinToString("")?.ifBlank { "未作答" } ?: raw.trim().removeSurrounding("\"").ifBlank { "未作答" }
    } else {
        runCatching { reportJson.decodeFromString<String>(raw) }
            .getOrElse { raw.trim().removeSurrounding("\"") }
            .ifBlank { "未作答" }
    }
}

private fun decodeReportUserAnswerSet(item: ReportQuestionItem): Set<String> {
    val raw = item.userAnswerJson ?: return emptySet()
    return if (item.type == QuizTypeLabels.MULTIPLE_CHOICE) {
        runCatching { reportJson.decodeFromString<List<String>>(raw) }
            .getOrDefault(emptyList())
            .map { it.trim().uppercase(Locale.ROOT) }
            .toSet()
    } else {
        val single = runCatching { reportJson.decodeFromString<String>(raw) }
            .getOrElse { raw.trim().removeSurrounding("\"") }
            .trim()
            .uppercase(Locale.ROOT)
        if (single.isNotEmpty()) setOf(single) else emptySet()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportScreen(
    course: Course,
    sessionId: String,
    quizRepo: QuizRepository,
    onRetryWrong: (sourceSessionId: String) -> Unit,
    onOpenKnowledgeTrace: (courseId: String, query: String, kpHash: String?) -> Unit,
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors

    var isLoading by remember(sessionId) { mutableStateOf(true) }
    var loadError by remember(sessionId) { mutableStateOf<String?>(null) }
    var report by remember(sessionId) { mutableStateOf<CourseReport?>(null) }
    var onlyWrongFilter by remember(sessionId) { mutableStateOf(false) }
    var expandedHashes by remember(sessionId) { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(sessionId, course.id) {
        isLoading = true
        loadError = null
        try {
            val loaded = quizRepo.getSessionReport(course, sessionId)
            if (loaded == null) {
                loadError = "未找到本次练习报告。"
            } else {
                report = loaded
            }
        } catch (e: Exception) {
            loadError = e.message ?: "加载练习报告失败"
        } finally {
            isLoading = false
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
        containerColor = colors.canvas,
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
                    IconButton(onClick = onBackHome) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回主页",
                            tint = colors.textPrimary,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "练习报告",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                        )
                        Text(
                            text = course.metadata.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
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
                        CircularProgressIndicator(
                            color = colors.accent,
                            strokeWidth = 2.5.dp,
                        )
                    }
                }

                loadError != null || report == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyStateCard(
                            title = "报告加载失败",
                            subtitle = loadError ?: "无法获取本次练习记录。",
                            actionLabel = "返回主页",
                            onAction = onBackHome,
                        )
                    }
                }

                else -> {
                    val data = report!!
                    val retryCount = data.wrongCount + data.partialCount + data.unansweredCount
                    val wrongItems = remember(data.items) {
                        data.items.filter { (it.isCorrect ?: 0.0) < 1.0 }
                    }
                    val visibleItems = remember(data.items, wrongItems, onlyWrongFilter) {
                        if (onlyWrongFilter) wrongItems else data.items
                    }

                    val comment = when {
                        data.percentage >= 90.0 -> "表现极佳，知识点掌握非常扎实！"
                        data.percentage >= 75.0 -> "发挥稳健，针对错题复盘可更进一步。"
                        data.percentage >= 60.0 -> "基础尚可，重点回顾薄弱知识点。"
                        else -> "建议对照解析与资料原文逐题巩固。"
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 16.dp,
                            bottom = 32.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // 1. Hero Score Card
                        item(key = "hero_score") {
                            FlatCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(18.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                ) {
                                    ScoreRingCanvas(percentage = data.percentage.toFloat())
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "${formatScoreValue(data.earnedScore)} / ${formatScoreValue(data.maxScore)} 分",
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = colors.textPrimary,
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Timer,
                                                contentDescription = null,
                                                tint = colors.textMuted,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = "用时 ${formatDuration(data.durationSec)} · 共 ${data.totalQuestions} 题",
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontFeatureSettings = "tnum",
                                                ),
                                                color = colors.textSecondary,
                                            )
                                        }
                                        Text(
                                            text = comment,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textMuted,
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    MetricPill(
                                        label = "正确",
                                        value = data.correctCount,
                                        fg = colors.correct,
                                        bg = colors.correctSoft,
                                        border = colors.correctBorder,
                                        modifier = Modifier.weight(1f),
                                    )
                                    MetricPill(
                                        label = "部分",
                                        value = data.partialCount,
                                        fg = colors.partial,
                                        bg = colors.partialSoft,
                                        border = colors.partialBorder,
                                        modifier = Modifier.weight(1f),
                                    )
                                    MetricPill(
                                        label = "错误",
                                        value = data.wrongCount,
                                        fg = colors.wrong,
                                        bg = colors.wrongSoft,
                                        border = colors.wrongBorder,
                                        modifier = Modifier.weight(1f),
                                    )
                                    MetricPill(
                                        label = "未答",
                                        value = data.unansweredCount,
                                        fg = colors.textSecondary,
                                        bg = colors.subtle,
                                        border = colors.borderHairline,
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (retryCount > 0) {
                                        Button(
                                            onClick = { onRetryWrong(sessionId) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp),
                                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                            contentPadding = PaddingValues(vertical = 11.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = colors.accent,
                                                contentColor = colors.accentContrast,
                                            ),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "错题一键重练",
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = onBackHome,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, colors.borderStrong),
                                            contentPadding = PaddingValues(vertical = 11.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = colors.textPrimary,
                                            ),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Home,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "返回主页",
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    } else {
                                        Button(
                                            onClick = onBackHome,
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(10.dp),
                                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                            contentPadding = PaddingValues(vertical = 11.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = colors.accent,
                                                contentColor = colors.accentContrast,
                                            ),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Home,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "返回主页",
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 2. Wrong Knowledge Points Donut Chart
                        if (data.wrongKnowledgePoints.isNotEmpty()) {
                            item(key = "wrong_kp_chart") {
                                FlatCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(18.dp),
                                ) {
                                    Text(
                                        text = "薄弱知识点分布",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.textPrimary,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "点击任意薄弱知识点直达资料原文",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textMuted,
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    WrongKnowledgeDonutChart(
                                        items = data.wrongKnowledgePoints,
                                        onClickKp = { kp ->
                                            onOpenKnowledgeTrace(course.id, kp.name, kp.kpHash)
                                        },
                                    )
                                }
                            }
                        }

                        // 3. Type Breakdown
                        if (data.typeBreakdown.isNotEmpty()) {
                            item(key = "type_breakdown") {
                                FlatCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(18.dp),
                                ) {
                                    Text(
                                        text = "题型得分概览",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.textPrimary,
                                    )
                                    Spacer(modifier = Modifier.height(14.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        data.typeBreakdown.forEach { tb ->
                                            val pct = (tb.accuracyPct / 100.0).toFloat().coerceIn(0f, 1f)
                                            val barColor = when {
                                                tb.accuracyPct >= 80.0 -> colors.correct
                                                tb.accuracyPct >= 60.0 -> colors.partial
                                                else -> colors.wrong
                                            }
                                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Text(
                                                        text = tb.label,
                                                        style = MaterialTheme.typography.bodyMedium.copy(
                                                            fontWeight = FontWeight.Medium,
                                                        ),
                                                        color = colors.textPrimary,
                                                    )
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Text(
                                                            text = "${formatScoreValue(tb.earned)} / ${formatScoreValue(tb.maxScore)}",
                                                            style = MaterialTheme.typography.labelMedium.copy(
                                                                fontFeatureSettings = "tnum",
                                                            ),
                                                            color = colors.textSecondary,
                                                        )
                                                        Text(
                                                            text = "${formatScoreValue(tb.accuracyPct)}%",
                                                            style = MaterialTheme.typography.labelMedium.copy(
                                                                fontWeight = FontWeight.SemiBold,
                                                                fontFeatureSettings = "tnum",
                                                            ),
                                                            color = barColor,
                                                        )
                                                    }
                                                }
                                                LinearProgressIndicator(
                                                    progress = { pct },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .clip(RoundedCornerShape(999.dp)),
                                                    color = barColor,
                                                    trackColor = colors.subtle,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 4. Review Section Header + Filter Pills
                        item(key = "review_header") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "逐题解析与复盘",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.textPrimary,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChipPill(
                                        label = "全部 (${data.items.size})",
                                        selected = !onlyWrongFilter,
                                        onClick = { onlyWrongFilter = false },
                                    )
                                    FilterChipPill(
                                        label = "仅错题与未答 (${wrongItems.size})",
                                        selected = onlyWrongFilter,
                                        enabled = wrongItems.isNotEmpty(),
                                        onClick = { onlyWrongFilter = true },
                                    )
                                }
                            }
                        }

                        if (visibleItems.isEmpty()) {
                            item(key = "review_empty") {
                                EmptyStateCard(
                                    title = "当前筛选下没有题目",
                                    subtitle = "全部题目已答对，继续保持！",
                                )
                            }
                        } else {
                            items(
                                items = visibleItems,
                                key = { item -> "${item.index}_${item.qHash}" },
                            ) { item ->
                                val isExpanded = item.qHash in expandedHashes
                                ReviewQuestionCard(
                                    item = item,
                                    knowledgeTerms = course.terms,
                                    isExpanded = isExpanded,
                                    onToggleExpand = {
                                        expandedHashes = if (isExpanded) {
                                            expandedHashes - item.qHash
                                        } else {
                                            expandedHashes + item.qHash
                                        }
                                    },
                                    onOpenKp = { name, kpHash ->
                                        onOpenKnowledgeTrace(course.id, name, kpHash)
                                    },
                                )
                            }
                        }

                        item(key = "bottom_spacer") {
                            Spacer(modifier = Modifier.navigationBarsPadding())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPill(
    label: String,
    value: Int,
    fg: Color,
    bg: Color,
    border: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = fg,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg.copy(alpha = 0.9f),
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewQuestionCard(
    item: ReportQuestionItem,
    knowledgeTerms: List<com.studyflow.core.model.KnowledgeTerm>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenKp: (name: String, kpHash: String?) -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val score = item.isCorrect
    val (statusText, statusBg, statusFg, statusBorder) = when {
        score == null -> StatusQuad("未答", colors.subtle, colors.textSecondary, colors.borderHairline)
        score >= 1.0 -> StatusQuad("正确", colors.correctSoft, colors.correct, colors.correctBorder)
        score > 0.0 -> StatusQuad("部分", colors.partialSoft, colors.partial, colors.partialBorder)
        else -> StatusQuad("错误", colors.wrongSoft, colors.wrong, colors.wrongBorder)
    }

    FlatCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "#${item.index + 1}",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.textPrimary,
                )
                StatusBadge(
                    text = item.typeLabel,
                    containerColor = colors.subtle,
                    contentColor = colors.textSecondary,
                    borderColor = colors.borderHairline,
                )
                StatusBadge(
                    text = statusText,
                    containerColor = statusBg,
                    contentColor = statusFg,
                    borderColor = statusBorder,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (item.timeSpentSec > 0) {
                    Text(
                        text = formatDuration(item.timeSpentSec),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.textMuted,
                    )
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (isExpanded) "收起" else "展开",
                    tint = colors.textMuted,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (!isExpanded) {
                Text(
                    text = item.stem.replace("\n", " "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusBadge(
                        text = item.module,
                        containerColor = colors.canvas,
                        contentColor = colors.textSecondary,
                        borderColor = colors.borderHairline,
                    )
                    DifficultyBadge(difficulty = item.difficulty)
                    if (item.source.isNotBlank()) {
                        StatusBadge(
                            text = item.source,
                            containerColor = colors.canvas,
                            contentColor = colors.textMuted,
                            borderColor = colors.borderHairline,
                        )
                    }
                }

                StudyMarkdownBlock(
                    markdown = item.stem,
                    backgroundColor = colors.surface,
                    plainTextStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    modifier = Modifier.fillMaxWidth(),
                )

                val isObjective = item.type in QuizTypeLabels.OBJECTIVE_TYPES
                val userSet = remember(item.userAnswerJson, item.type) { decodeReportUserAnswerSet(item) }
                val correctSet = remember(item.correctAnswer, item.correctAnswers, item.type) {
                    if (item.type == QuizTypeLabels.MULTIPLE_CHOICE) {
                        item.correctAnswers.orEmpty().map { it.trim().uppercase(Locale.ROOT) }.toSet()
                    } else {
                        item.correctAnswer?.trim()?.uppercase(Locale.ROOT)
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { setOf(it) }
                            ?: emptySet()
                    }
                }

                val options = item.options
                if (isObjective && !options.isNullOrEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        options.forEach { opt ->
                            val k = opt.key.trim().uppercase(Locale.ROOT)
                            val isCorrect = k in correctSet
                            val isUserWrong = k in userSet && !isCorrect
                            val optBg = when {
                                isCorrect -> colors.correctSoft
                                isUserWrong -> colors.wrongSoft
                                else -> colors.canvas
                            }
                            val optBorder = when {
                                isCorrect -> colors.correctBorder
                                isUserWrong -> colors.wrongBorder
                                else -> colors.borderHairline
                            }
                            val optFg = when {
                                isCorrect -> colors.correct
                                isUserWrong -> colors.wrong
                                else -> colors.textPrimary
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = optBg,
                                border = BorderStroke(1.dp, optBorder),
                                tonalElevation = 0.dp,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = "${opt.key}.",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = optFg,
                                    )
                                    StudyMarkdownBlock(
                                        markdown = opt.text,
                                        backgroundColor = optBg,
                                        plainTextStyle = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val correctDisplay = if (item.type == QuizTypeLabels.MULTIPLE_CHOICE) {
                            item.correctAnswers.orEmpty().joinToString("")
                        } else {
                            item.correctAnswer.orEmpty()
                        }
                        Text(
                            text = "参考答案：$correctDisplay",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.correct,
                        )
                        Text(
                            text = "你的答案：${decodeReportUserAnswer(item)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = if ((item.isCorrect ?: 0.0) >= 1.0) colors.textSecondary else colors.wrong,
                        )
                    }
                } else {
                    val userText = decodeReportUserAnswer(item)
                    if (userText != "未作答") {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.canvas,
                            border = BorderStroke(1.dp, colors.borderHairline),
                            tonalElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "我的作答",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.textMuted,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = userText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textPrimary,
                                )
                            }
                        }
                    }

                    val refAnswer = item.correctAnswer
                    if (!refAnswer.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.subtle,
                            border = BorderStroke(1.dp, colors.borderHairline),
                            tonalElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "参考答案",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.textPrimary,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                StudyMarkdownBlock(
                                    markdown = refAnswer,
                                    backgroundColor = colors.subtle,
                                    forceRich = true,
                                    knowledgeTerms = knowledgeTerms,
                                    onKnowledgeClick = { name, kpHash -> onOpenKp(name, kpHash) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                val explanation = item.explanation
                if (!explanation.isNullOrBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "题目解析",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textPrimary,
                        )
                        StudyMarkdownBlock(
                            markdown = explanation,
                            backgroundColor = colors.surface,
                            knowledgeTerms = knowledgeTerms,
                            onKnowledgeClick = { name, kpHash -> onOpenKp(name, kpHash) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val kps = item.knowledgePoints.orEmpty()
                if (kps.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        kps.forEach { kp ->
                            Surface(
                                onClick = { onOpenKp(kp.name, kp.kpHash) },
                                shape = RoundedCornerShape(999.dp),
                                color = colors.accentSoft,
                                border = BorderStroke(1.dp, colors.accentBorder),
                                tonalElevation = 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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
    }
}

private data class StatusQuad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
