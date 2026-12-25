package com.studyflow.app.ui.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studyflow.app.ui.components.DifficultyBadge
import com.studyflow.app.ui.components.EmptyStateCard
import com.studyflow.app.ui.components.FilterChipPill
import com.studyflow.app.ui.components.FlatCard
import com.studyflow.app.ui.components.MiniHeatmapCanvas
import com.studyflow.app.ui.components.StatusBadge
import com.studyflow.app.ui.theme.StudyFlowAppTheme
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.app.ui.theme.parseHexColor
import com.studyflow.core.model.AchievementGroup
import com.studyflow.core.model.AchievementGroups
import com.studyflow.core.model.ActivityOverview
import com.studyflow.core.model.Course
import com.studyflow.core.model.CourseMeta
import com.studyflow.core.model.HeatmapCell
import com.studyflow.core.model.Material
import com.studyflow.core.model.Question
import com.studyflow.core.model.QuestionOption
import com.studyflow.core.model.QuestionPack
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.QuizConfig
import com.studyflow.core.model.QuizTypeLabels
import com.studyflow.core.model.SessionRecord
import com.studyflow.core.model.XpLevelInfo
import java.util.Locale
import kotlin.math.roundToInt

private val RANDOM_COUNT_PRESETS = listOf(5, 10, 15, 20, 30)
private val QUOTA_PRESETS = listOf(5, 10, 15, 20)
private val STRATEGY_OPTIONS = listOf(
    "all_random" to "全随机",
    "unseen_first" to "优先未做",
    "wrong_first" to "优先错题",
    "weak_first" to "薄弱优先",
)

private fun packGroupLabel(groupKey: String): String = when (groupKey) {
    QuizTypeLabels.SINGLE_CHOICE -> "单选题单"
    QuizTypeLabels.MULTIPLE_CHOICE -> "多选题单"
    QuizTypeLabels.SHORT_ANSWER -> "简答与分析题单"
    QuizTypeLabels.CALCULATION -> "综合计算题单"
    QuizTypeLabels.CODING -> "PV/编程题单"
    "mixed" -> "综合题单"
    else -> QuizTypeLabels.labelOf(groupKey)
}

private fun sessionModeLabel(mode: String): String = when (mode) {
    "random" -> "随机练习"
    "custom" -> "自定义组卷"
    "mistakes" -> "错题重练"
    "retry_session" -> "错题再战"
    else -> mode
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    course: Course?,
    courses: List<Course>,
    overview: ActivityOverview?,
    courseStatsMap: Map<String, QuestionStatRecord>,
    activeSession: SessionRecord?,
    onResumeSession: (String) -> Unit,
    onStartQuiz: (QuizConfig) -> Unit,
    onOpenReader: () -> Unit,
    onOpenRecords: (String?) -> Unit,
    onOpenSync: () -> Unit,
    onRestoreBundled: () -> Unit,
    onImportZip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors

    if (course == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.canvas)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyStateCard(
                    title = "当前尚未安装课程",
                    subtitle = "可从远程仓库按需下载课程、导入本地 .zip 课程包，或恢复预置操作系统课程",
                    actionLabel = "从远程仓库下载",
                    onAction = onOpenSync,
                    secondaryActionLabel = "导入本地 .zip",
                    onSecondaryAction = onImportZip,
                )
                OutlinedButton(
                    onClick = onRestoreBundled,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.borderStrong),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.surface,
                        contentColor = colors.textPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "恢复预置操作系统课程",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        return
    }

    val totalQuestions = course.questions.size
    val choiceCount = remember(course.id, course.questions) {
        course.questions.values.count { it.type in QuizTypeLabels.OBJECTIVE_TYPES }
    }
    val mistakeCount = remember(course.id, course.questions, courseStatsMap) {
        course.questions.keys.count { courseStatsMap[it]?.inMistakeBook == true }
    }
    val accuracyText = remember(course.id, course.questions, courseStatsMap) {
        var totalAttempts = 0
        var totalCorrect = 0
        for (qHash in course.questions.keys) {
            val st = courseStatsMap[qHash] ?: continue
            totalAttempts += st.attempts
            totalCorrect += st.correctCount
        }
        if (totalAttempts <= 0) {
            "--"
        } else {
            val pct = (totalCorrect * 100.0) / totalAttempts
            if (pct % 1.0 == 0.0) "${pct.toInt()}%" else String.format(Locale.US, "%.1f%%", pct)
        }
    }

    val orderedPacks = remember(course.id, course.questionPacks) { course.orderedPacks() }
    val groupedPacks = remember(orderedPacks) {
        val groupMap = LinkedHashMap<String, MutableList<QuestionPack>>()
        val orderedKeys = QuizTypeLabels.TYPE_ORDER + "mixed"
        for (key in orderedKeys) {
            groupMap[key] = mutableListOf()
        }
        for (pack in orderedPacks) {
            val key = pack.primaryType.ifBlank { pack.typeFolder }.ifBlank { "mixed" }
            groupMap.getOrPut(key) { mutableListOf() }.add(pack)
        }
        groupMap.filterValues { it.isNotEmpty() }
    }
    val fullTypeCounts = remember(course.id, course.questions) {
        course.questions.values.groupingBy { it.type }.eachCount()
    }
    val allModules = remember(course.id, course.questions) {
        course.questions.values
            .map { it.module.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
    }

    // Random practice state
    var choiceOnly by remember(course.id) { mutableStateOf(false) }
    var randomCount by remember(course.id) { mutableIntStateOf(15) }

    // Custom practice state
    var selectedPacks by remember(course.id) { mutableStateOf(setOf<String>()) }
    var enabledTypes by remember(course.id) {
        mutableStateOf(
            fullTypeCounts.entries
                .filter { it.value > 0 }
                .take(2)
                .map { it.key }
                .toSet(),
        )
    }
    var typeQuotas by remember(course.id) {
        mutableStateOf(
            QuizTypeLabels.TYPE_ORDER.associateWith { qType ->
                val stock = fullTypeCounts[qType] ?: 0
                minOf(5, stock).coerceAtLeast(if (stock > 0) 1 else 0)
            },
        )
    }
    var advancedExpanded by remember(course.id) { mutableStateOf(false) }
    var selectedModules by remember(course.id) { mutableStateOf(setOf<String>()) }
    var strategy by remember(course.id) { mutableStateOf("all_random") }
    var shuffleOptions by remember(course.id) { mutableStateOf(true) }

    val effectiveTypeCounts = remember(course.id, course.questions, selectedPacks, fullTypeCounts) {
        if (selectedPacks.isEmpty()) {
            fullTypeCounts
        } else {
            val filtered = course.questions.values
                .filter { q -> q.packs.any { it in selectedPacks } }
                .groupingBy { it.type }
                .eachCount()
            QuizTypeLabels.TYPE_ORDER.associateWith { qType ->
                val full = fullTypeCounts[qType] ?: 0
                (filtered[qType] ?: 0).coerceAtMost(full)
            }
        }
    }

    val activeQuotaMap = remember(enabledTypes, typeQuotas, effectiveTypeCounts) {
        val result = LinkedHashMap<String, Int>()
        for (qType in QuizTypeLabels.TYPE_ORDER) {
            if (qType !in enabledTypes) continue
            val stock = effectiveTypeCounts[qType] ?: 0
            if (stock <= 0) continue
            val desired = (typeQuotas[qType] ?: minOf(5, stock)).coerceIn(1, stock)
            result[qType] = desired
        }
        result
    }
    val customTotal = activeQuotaMap.values.sum()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Resume Banner
        if (activeSession != null && activeSession.status == "in_progress") {
            item(key = "resume_banner") {
                FlatCard(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = colors.accentSoft,
                    borderColor = colors.accentBorder,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "检测到未完成练习",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = "${sessionModeLabel(activeSession.mode)} · 共 ${activeSession.totalQuestions} 题",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.textSecondary,
                            )
                        }
                        Button(
                            onClick = { onResumeSession(activeSession.sessionId) },
                            shape = RoundedCornerShape(10.dp),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = colors.accentContrast,
                            ),
                        ) {
                            Text(
                                text = "继续作答",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }

        // 2. Course Hero
        item(key = "course_hero") {
            val courseAccent = parseHexColor(course.metadata.accentColor, colors.accent)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(courseAccent),
                    )
                    Text(
                        text = course.metadata.name,
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (course.metadata.description.isNotBlank()) {
                    Text(
                        text = course.metadata.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                }
                val tags = course.metadata.tags.filter { it.isNotBlank() }
                if (tags.isNotEmpty() || courses.size > 1) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tags.forEach { tag ->
                            StatusBadge(
                                text = tag,
                                containerColor = colors.subtle,
                                contentColor = colors.textSecondary,
                                borderColor = colors.borderHairline,
                            )
                        }
                        if (course.metadata.version.isNotBlank()) {
                            StatusBadge(
                                text = "v${course.metadata.version}",
                                containerColor = colors.surface,
                                contentColor = colors.textMuted,
                                borderColor = colors.borderHairline,
                            )
                        }
                    }
                }
            }
        }

        // 3. 4-Tile Stats Strip (2x2 grid)
        item(key = "stats_strip") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatTile(
                        label = "总题库",
                        value = totalQuestions.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "复习资料",
                        value = "${course.materials.size} 篇",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatTile(
                        label = "待复习错题",
                        value = mistakeCount.toString(),
                        valueColor = if (mistakeCount > 0) colors.wrong else colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    StatTile(
                        label = "综合正确率",
                        value = accuracyText,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 4. Motivation Banner
        if (overview != null) {
            item(key = "motivation_banner") {
                val groups = overview.achievementGroups
                val xp = groups.xp
                val daily = groups.daily
                val weekly = groups.weekly
                val streakText = if (overview.currentStreak > 0) {
                    "🔥 连续打卡 ${overview.currentStreak} 天"
                } else {
                    "🌱 今日开启连胜"
                }
                val progress = if (overview.dailyGoal > 0) {
                    (overview.todayQuestions.toFloat() / overview.dailyGoal.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                FlatCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusBadge(
                                text = streakText,
                                containerColor = if (overview.currentStreak > 0) colors.partialSoft else colors.correctSoft,
                                contentColor = if (overview.currentStreak > 0) colors.partial else colors.correct,
                                borderColor = if (overview.currentStreak > 0) colors.partialBorder else colors.correctBorder,
                            )
                            if (overview.todayGoalMet) {
                                StatusBadge(
                                    text = "今日目标达成",
                                    containerColor = colors.correctSoft,
                                    contentColor = colors.correct,
                                    borderColor = colors.correctBorder,
                                )
                            } else {
                                val remain = (overview.dailyGoal - overview.todayQuestions).coerceAtLeast(0)
                                StatusBadge(
                                    text = "还差 $remain 题达标",
                                    containerColor = colors.subtle,
                                    contentColor = colors.textSecondary,
                                    borderColor = colors.borderHairline,
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "今日目标 ${overview.todayQuestions} / ${overview.dailyGoal} 题",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = "${overview.todayGoalPct}%",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (overview.todayGoalMet) colors.correct else colors.accent,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = if (overview.todayGoalMet) colors.correct else colors.accent,
                                trackColor = colors.subtle,
                                strokeCap = StrokeCap.Round,
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QuestMiniPill(
                                text = "Lv.${xp.level} ${xp.title}",
                                containerColor = colors.accentSoft,
                                contentColor = colors.accent,
                                borderColor = colors.accentBorder,
                                onClick = { onOpenRecords("milestone") },
                            )
                            QuestMiniPill(
                                text = "日常挑战 ${daily.completedCount}/${daily.totalCount}",
                                containerColor = colors.subtle,
                                contentColor = colors.textPrimary,
                                borderColor = colors.borderHairline,
                                onClick = { onOpenRecords("daily") },
                            )
                            QuestMiniPill(
                                text = "每周挑战 ${weekly.completedCount}/${weekly.totalCount}",
                                containerColor = colors.subtle,
                                contentColor = colors.textPrimary,
                                borderColor = colors.borderHairline,
                                onClick = { onOpenRecords("weekly") },
                            )
                        }

                        if (overview.heatmap.isNotEmpty()) {
                            MiniHeatmapCanvas(
                                cells = overview.heatmap,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                onClick = { onOpenRecords(null) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                colors = ButtonDefaults.textButtonColors(contentColor = colors.accent),
                            ) {
                                Text(
                                    text = "打卡热力图 & 成就 →",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Random Practice Card
        item(key = "random_practice") {
            val availablePoolSize = if (choiceOnly) choiceCount else totalQuestions
            val effectiveCount = randomCount.coerceIn(0, availablePoolSize)
            FlatCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "随机练习",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        StatusBadge(
                            text = "可选 $availablePoolSize 题",
                            containerColor = colors.subtle,
                            contentColor = colors.textSecondary,
                            borderColor = colors.borderHairline,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChipPill(
                            label = "全部题型 ($totalQuestions)",
                            selected = !choiceOnly,
                            onClick = { choiceOnly = false },
                        )
                        FilterChipPill(
                            label = "仅选择题 · 单选+多选 ($choiceCount)",
                            selected = choiceOnly,
                            enabled = choiceCount > 0,
                            onClick = { choiceOnly = true },
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "抽取题数",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RANDOM_COUNT_PRESETS.forEach { preset ->
                                FilterChipPill(
                                    label = "$preset 题",
                                    selected = randomCount == preset,
                                    enabled = availablePoolSize > 0,
                                    onClick = { randomCount = preset },
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            onStartQuiz(
                                QuizConfig(
                                    mode = "random",
                                    totalCount = effectiveCount.coerceAtLeast(1),
                                    allowedTypes = if (choiceOnly) {
                                        listOf(
                                            QuizTypeLabels.SINGLE_CHOICE,
                                            QuizTypeLabels.MULTIPLE_CHOICE,
                                        )
                                    } else {
                                        emptyList()
                                    },
                                ),
                            )
                        },
                        enabled = availablePoolSize > 0,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.accentContrast,
                            disabledContainerColor = colors.subtle,
                            disabledContentColor = colors.textMuted,
                        ),
                    ) {
                        Text(
                            text = if (availablePoolSize > 0) "立即开刷" else "当前范围暂无题目",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                        )
                        if (availablePoolSize > 0) {
                            Spacer(modifier = Modifier.width(6.dp))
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

        // 6. Quick Links Card
        item(key = "quick_links") {
            FlatCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(0.dp),
            ) {
                QuickLinkRow(
                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                    iconTint = colors.accent,
                    iconBg = colors.accentSoft,
                    title = "进入资料阅读 · ${course.materials.size} 篇讲义",
                    onClick = onOpenReader,
                )
                HorizontalDivider(
                    thickness = 1.dp,
                    color = colors.borderHairline,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                QuickLinkRow(
                    icon = Icons.Rounded.History,
                    iconTint = if (mistakeCount > 0) colors.wrong else colors.textSecondary,
                    iconBg = if (mistakeCount > 0) colors.wrongSoft else colors.subtle,
                    title = "错题本与统计档案 · $mistakeCount 道错题",
                    onClick = { onOpenRecords(null) },
                )
            }
        }

        // 7. Custom Practice Card
        item(key = "custom_practice") {
            FlatCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "自定义练习",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        StatusBadge(
                            text = "已选 $customTotal 题",
                            containerColor = if (customTotal > 0) colors.accentSoft else colors.subtle,
                            contentColor = if (customTotal > 0) colors.accent else colors.textMuted,
                            borderColor = if (customTotal > 0) colors.accentBorder else colors.borderHairline,
                        )
                    }

                    // Pack Picker
                    if (orderedPacks.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "题单范围",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                )
                                StatusBadge(
                                    text = if (selectedPacks.isEmpty()) {
                                        "全部题单 (${orderedPacks.size} 份)"
                                    } else {
                                        "已选 ${selectedPacks.size} / ${orderedPacks.size} 份题单"
                                    },
                                    containerColor = if (selectedPacks.isEmpty()) colors.subtle else colors.accentSoft,
                                    contentColor = if (selectedPacks.isEmpty()) colors.textSecondary else colors.accent,
                                    borderColor = if (selectedPacks.isEmpty()) colors.borderHairline else colors.accentBorder,
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                if (selectedPacks.isNotEmpty()) {
                                    TextButton(
                                        onClick = { selectedPacks = emptySet() },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        colors = ButtonDefaults.textButtonColors(contentColor = colors.accent),
                                    ) {
                                        Text(
                                            text = "恢复全部题单",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }

                            groupedPacks.forEach { (groupKey, packs) ->
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = packGroupLabel(groupKey),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = colors.textSecondary,
                                        )
                                        Text(
                                            text = "${packs.size}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = colors.textMuted,
                                        )
                                    }

                                    packs.forEach { pack ->
                                        val isChecked = pack.packId in selectedPacks
                                        val togglePack = {
                                            if (isChecked) {
                                                selectedPacks = selectedPacks - pack.packId
                                            } else {
                                                selectedPacks = selectedPacks + pack.packId
                                                val pType = pack.primaryType.ifBlank { pack.typeFolder }
                                                if (pType in QuizTypeLabels.TYPE_ORDER && pType !in enabledTypes) {
                                                    enabledTypes = enabledTypes + pType
                                                }
                                            }
                                        }
                                        Surface(
                                            onClick = togglePack,
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isChecked) colors.accentSoft else colors.canvas,
                                            border = BorderStroke(
                                                1.dp,
                                                if (isChecked) colors.accentBorder else colors.borderHairline,
                                            ),
                                            tonalElevation = 0.dp,
                                            shadowElevation = 0.dp,
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Checkbox(
                                                    checked = isChecked,
                                                    onCheckedChange = { togglePack() },
                                                    colors = CheckboxDefaults.colors(
                                                        checkedColor = colors.accent,
                                                        uncheckedColor = colors.borderStrong,
                                                        checkmarkColor = colors.accentContrast,
                                                    ),
                                                )
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        Text(
                                                            text = pack.title,
                                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                            color = colors.textPrimary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false),
                                                        )
                                                        StatusBadge(
                                                            text = "${pack.questionCount} 题",
                                                            containerColor = colors.subtle,
                                                            contentColor = colors.textSecondary,
                                                            borderColor = colors.borderHairline,
                                                        )
                                                        DifficultyBadge(difficulty = pack.difficulty)
                                                    }
                                                    if (pack.focus.isNotBlank()) {
                                                        Text(
                                                            text = pack.focus,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = colors.textSecondary,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
                    }

                    // Type Quota List
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "题型配额",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                        )
                        QuizTypeLabels.TYPE_ORDER.forEach { qType ->
                            val stock = effectiveTypeCounts[qType] ?: 0
                            val isEnabled = qType in enabledTypes && stock > 0
                            val currentQuota = if (stock > 0) {
                                (typeQuotas[qType] ?: minOf(5, stock)).coerceIn(1, stock)
                            } else {
                                0
                            }
                            val stockLabel = if (selectedPacks.isNotEmpty()) {
                                "所选题单 $stock 题"
                            } else {
                                "库存 $stock 题"
                            }

                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = if (isEnabled) colors.canvas else colors.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (isEnabled) colors.borderStrong else colors.borderHairline,
                                ),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = stock > 0) {
                                                enabledTypes = if (qType in enabledTypes) {
                                                    enabledTypes - qType
                                                } else {
                                                    enabledTypes + qType
                                                }
                                            }
                                            .padding(end = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = isEnabled,
                                            enabled = stock > 0,
                                            onCheckedChange = { checked ->
                                                enabledTypes = if (checked) {
                                                    enabledTypes + qType
                                                } else {
                                                    enabledTypes - qType
                                                }
                                            },
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = colors.accent,
                                                uncheckedColor = colors.borderStrong,
                                                checkmarkColor = colors.accentContrast,
                                            ),
                                        )
                                        Text(
                                            text = QuizTypeLabels.labelOf(qType),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = FontWeight.Medium,
                                            ),
                                            color = if (stock > 0) colors.textPrimary else colors.textMuted,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = stockLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = if (stock > 0) colors.textSecondary else colors.textMuted,
                                        )
                                    }

                                    AnimatedVisibility(
                                        visible = isEnabled,
                                        enter = expandVertically() + fadeIn(),
                                        exit = shrinkVertically() + fadeOut(),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            TypeQuotaSliderRow(
                                                quota = currentQuota,
                                                stock = stock,
                                                onQuotaChange = { next ->
                                                    if (next != currentQuota) {
                                                        typeQuotas = typeQuotas + (qType to next)
                                                    }
                                                },
                                            )

                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                val numericPresets = QUOTA_PRESETS.filter { it < stock }
                                                numericPresets.forEach { preset ->
                                                    FilterChipPill(
                                                        label = "$preset",
                                                        selected = currentQuota == preset,
                                                        onClick = {
                                                            typeQuotas = typeQuotas + (qType to preset)
                                                        },
                                                    )
                                                }
                                                FilterChipPill(
                                                    label = "全部 ($stock)",
                                                    selected = currentQuota == stock,
                                                    onClick = {
                                                        typeQuotas = typeQuotas + (qType to stock)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)

                    // Collapsible Advanced Filters
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { advancedExpanded = !advancedExpanded }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "高级筛选",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            if (selectedModules.isNotEmpty() || strategy != "all_random" || !shuffleOptions) {
                                StatusBadge(
                                    text = "已调整",
                                    containerColor = colors.accentSoft,
                                    contentColor = colors.accent,
                                    borderColor = colors.accentBorder,
                                )
                            }
                            Icon(
                                imageVector = if (advancedExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = colors.textMuted,
                            )
                        }

                        AnimatedVisibility(
                            visible = advancedExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (allModules.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "模块范围",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = colors.textSecondary,
                                            )
                                            if (selectedModules.isNotEmpty()) {
                                                TextButton(
                                                    onClick = { selectedModules = emptySet() },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                                    colors = ButtonDefaults.textButtonColors(contentColor = colors.accent),
                                                ) {
                                                    Text(
                                                        text = "清空模块",
                                                        style = MaterialTheme.typography.labelSmall,
                                                    )
                                                }
                                            }
                                        }
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            allModules.forEach { mod ->
                                                val modSelected = mod in selectedModules
                                                FilterChipPill(
                                                    label = mod,
                                                    selected = modSelected,
                                                    onClick = {
                                                        selectedModules = if (modSelected) {
                                                            selectedModules - mod
                                                        } else {
                                                            selectedModules + mod
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "出题策略",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.textSecondary,
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        STRATEGY_OPTIONS.forEach { (key, label) ->
                                            FilterChipPill(
                                                label = label,
                                                selected = strategy == key,
                                                onClick = { strategy = key },
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "打乱选择题选项顺序",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.textPrimary,
                                    )
                                    Switch(
                                        checked = shuffleOptions,
                                        onCheckedChange = { shuffleOptions = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = colors.accentContrast,
                                            checkedTrackColor = colors.accent,
                                            uncheckedThumbColor = colors.textMuted,
                                            uncheckedTrackColor = colors.subtle,
                                            uncheckedBorderColor = colors.borderStrong,
                                        ),
                                    )
                                }
                            }
                        }
                    }

                    // Primary CTA
                    Button(
                        onClick = {
                            onStartQuiz(
                                QuizConfig(
                                    mode = "custom",
                                    totalCount = customTotal,
                                    typeQuotas = activeQuotaMap,
                                    packIds = selectedPacks.toList(),
                                    modules = selectedModules.toList(),
                                    strategy = strategy,
                                    shuffleOptions = shuffleOptions,
                                ),
                            )
                        },
                        enabled = customTotal > 0,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.accentContrast,
                            disabledContainerColor = colors.subtle,
                            disabledContentColor = colors.textMuted,
                        ),
                    ) {
                        Text(
                            text = "开始自定义练习 (共 $customTotal 题)",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = StudyFlowTheme.colors.textPrimary,
) {
    val colors = StudyFlowTheme.colors
    FlatCard(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuestMiniPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun QuickLinkRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    onClick: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun TypeQuotaSliderRow(
    quota: Int,
    stock: Int,
    onQuotaChange: (Int) -> Unit,
) {
    val colors = StudyFlowTheme.colors
    var dragValue by remember(quota, stock) { mutableFloatStateOf(quota.toFloat()) }
    val displayQuota = dragValue.roundToInt().coerceIn(1, stock.coerceAtLeast(1))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StepperButton(
            icon = Icons.Rounded.Remove,
            contentDescription = "减少题数",
            enabled = displayQuota > 1,
            onClick = {
                val next = (displayQuota - 1).coerceAtLeast(1)
                dragValue = next.toFloat()
                onQuotaChange(next)
            },
        )
        Slider(
            value = dragValue,
            onValueChange = { value ->
                dragValue = value
            },
            onValueChangeFinished = {
                val rounded = dragValue.roundToInt().coerceIn(1, stock.coerceAtLeast(1))
                dragValue = rounded.toFloat()
                if (rounded != quota) {
                    onQuotaChange(rounded)
                }
            },
            valueRange = if (stock > 1) 1f..stock.toFloat() else 0f..1f,
            enabled = stock > 1,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.subtle,
            ),
        )
        StepperButton(
            icon = Icons.Rounded.Add,
            contentDescription = "增加题数",
            enabled = displayQuota < stock,
            onClick = {
                val next = (displayQuota + 1).coerceAtMost(stock)
                dragValue = next.toFloat()
                onQuotaChange(next)
            },
        )
        Text(
            text = "$displayQuota",
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = colors.accent,
            modifier = Modifier.width(28.dp),
        )
    }
}

@Composable
private fun StepperButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, if (enabled) colors.borderStrong else colors.borderHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.size(30.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (enabled) colors.textPrimary else colors.textMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun samplePreviewCourse(): Course {
    val questions = (1..12).associate { idx ->
        val hash = "q_$idx"
        hash to Question(
            qHash = hash,
            fullHash = hash,
            stem = "示例题目 $idx：进程调度的基本目标是什么？",
            type = if (idx <= 8) QuizTypeLabels.SINGLE_CHOICE else QuizTypeLabels.MULTIPLE_CHOICE,
            module = if (idx % 2 == 0) "进程管理" else "内存管理",
            difficulty = if (idx % 3 == 0) "hard" else "medium",
            options = listOf(
                QuestionOption("A", "提高吞吐量"),
                QuestionOption("B", "降低响应时间"),
            ),
            correctAnswer = "A",
            correctAnswers = if (idx > 8) listOf("A", "B") else emptyList(),
        )
    }
    val materials = mapOf(
        "m1" to Material(
            relPath = "ch1.md",
            filename = "ch1.md",
            title = "第一章 操作系统引论",
            docHash = "m1",
            fullHash = "m1",
            charCount = 3200,
            readMinutes = 12,
            markdown = "",
        ),
        "m2" to Material(
            relPath = "ch2.md",
            filename = "ch2.md",
            title = "第二章 进程与线程",
            docHash = "m2",
            fullHash = "m2",
            charCount = 4800,
            readMinutes = 18,
            markdown = "",
        ),
    )
    return Course(
        id = "os",
        metadata = CourseMeta(
            id = "os",
            name = "操作系统原理",
            shortName = "操作系统",
            description = "进程调度、死锁、虚拟内存与文件系统高频考点精选",
            accentColor = "#2563EB",
            version = "2.1.0",
            tags = listOf("核心必修", "期末冲刺"),
        ),
        materials = materials,
        questions = questions,
        knowledgeMap = emptyMap(),
    )
}

private fun samplePreviewOverview(): ActivityOverview {
    val emptyGroup = { label: String ->
        AchievementGroup(
            periodKey = "preview",
            label = label,
            resetHint = "",
            completedCount = 1,
            totalCount = 3,
            items = emptyList(),
        )
    }
    val heatmap = (0 until 70).map { i ->
        val day = (i % 28) + 1
        val month = 10 + (i / 28)
        HeatmapCell(
            date = String.format(Locale.US, "2026-%02d-%02d", month, day),
            weekday = i % 7,
            sessions = if (i % 3 == 0) 1 else 0,
            questions = (i * 7) % 24,
            accuracy = 78.0,
            level = (i * 3) % 5,
            accuracyLevel = (i * 2) % 5,
        )
    }
    return ActivityOverview(
        todayDate = "2026-12-25",
        dailyGoal = 20,
        todayQuestions = 14,
        todaySessions = 1,
        todayAccuracy = 85.7,
        todayGoalMet = false,
        todayGoalPct = 70,
        currentStreak = 6,
        longestStreak = 14,
        activeDays = 28,
        totalSessions = 42,
        totalAnswered = 480,
        overallAccuracy = 82.4,
        totalDurationSec = 14400,
        periodQuestions = 480,
        periodSessions = 42,
        coursesPracticed = 2,
        heatmap = heatmap,
        achievementGroups = AchievementGroups(
            daily = emptyGroup("日常挑战"),
            weekly = emptyGroup("每周挑战"),
            milestone = emptyGroup("里程碑"),
            xp = XpLevelInfo(
                totalXp = 1280,
                level = 5,
                title = "稳定进阶",
                currentLevelXp = 1000,
                nextLevelXp = 1500,
                progressPct = 56,
            ),
        ),
    )
}

@Preview(name = "Home - Light", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun HomeScreenLightPreview() {
    val sampleCourse = remember { samplePreviewCourse() }
    val sampleOverview = remember { samplePreviewOverview() }
    StudyFlowAppTheme(darkTheme = false, accentHex = sampleCourse.metadata.accentColor) {
        HomeScreen(
            course = sampleCourse,
            courses = listOf(sampleCourse),
            overview = sampleOverview,
            courseStatsMap = mapOf(
                "q_1" to QuestionStatRecord("os", "q_1", attempts = 3, correctCount = 2, wrongCount = 1, inMistakeBook = true),
                "q_2" to QuestionStatRecord("os", "q_2", attempts = 2, correctCount = 2, wrongCount = 0),
            ),
            activeSession = SessionRecord(
                sessionId = "s_preview",
                courseId = "os",
                mode = "random",
                totalQuestions = 15,
                status = "in_progress",
            ),
            onResumeSession = {},
            onStartQuiz = {},
            onOpenReader = {},
            onOpenRecords = {},
            onOpenSync = {},
            onRestoreBundled = {},
            onImportZip = {},
        )
    }
}

@Preview(name = "Home - Dark", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun HomeScreenDarkPreview() {
    val sampleCourse = remember { samplePreviewCourse() }
    val sampleOverview = remember { samplePreviewOverview() }
    StudyFlowAppTheme(darkTheme = true, accentHex = "#3B82F6") {
        HomeScreen(
            course = sampleCourse,
            courses = listOf(sampleCourse),
            overview = sampleOverview,
            courseStatsMap = mapOf(
                "q_1" to QuestionStatRecord("os", "q_1", attempts = 3, correctCount = 2, wrongCount = 1, inMistakeBook = true),
                "q_2" to QuestionStatRecord("os", "q_2", attempts = 2, correctCount = 2, wrongCount = 0),
            ),
            activeSession = null,
            onResumeSession = {},
            onStartQuiz = {},
            onOpenReader = {},
            onOpenRecords = {},
            onOpenSync = {},
            onRestoreBundled = {},
            onImportZip = {},
        )
    }
}
