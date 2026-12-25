package com.studyflow.app.ui.records

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studyflow.app.ui.components.EmptyStateCard
import com.studyflow.app.ui.components.FilterChipPill
import com.studyflow.app.ui.components.FlatCard
import com.studyflow.app.ui.components.FullHeatmapCanvas
import com.studyflow.app.ui.components.HeatmapLegend
import com.studyflow.app.ui.components.RecentTrendBarChart
import com.studyflow.app.ui.components.StatusBadge
import com.studyflow.app.ui.components.StudyMarkdownBlock
import com.studyflow.app.ui.components.formatDuration
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.app.ui.theme.parseHexColor
import com.studyflow.core.model.AchievementGroup
import com.studyflow.core.model.AchievementItem
import com.studyflow.core.model.ActivityOverview
import com.studyflow.core.model.Course
import com.studyflow.core.model.CourseOverviewStat
import com.studyflow.core.model.HeatmapCell
import com.studyflow.core.model.Question
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.SessionRecord
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DailyGoalOptions = listOf(10, 20, 30, 50)
private val TimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)
private val multiSpacePattern = Regex("\\s+")

private fun collapsedMistakePreview(stem: String): String =
    stem.replace('\n', ' ').replace(multiSpacePattern, " ").trim()

private fun normalizeAchievementTab(raw: String?): String = when (raw?.lowercase(Locale.ROOT)) {
    "weekly" -> "weekly"
    "milestone", "milestones" -> "milestone"
    else -> "daily"
}

private fun formatResetCountdown(seconds: Long?): String {
    if (seconds == null) return ""
    if (seconds <= 0L) return "即将重置"
    val days = seconds / 86_400L
    val hours = (seconds % 86_400L) / 3_600L
    val minutes = (seconds % 3_600L) / 60L
    return when {
        days > 0L -> "${days}天${hours}小时后重置"
        hours > 0L -> "${hours}小时${minutes}分钟后重置"
        else -> "${minutes.coerceAtLeast(1L)}分钟后重置"
    }
}

private fun achievementIconOf(name: String): ImageVector = when (name.lowercase(Locale.ROOT)) {
    "spark" -> Icons.Rounded.AutoAwesome
    "target" -> Icons.Rounded.GpsFixed
    "bolt" -> Icons.Rounded.Bolt
    "flame" -> Icons.Rounded.LocalFireDepartment
    "shield" -> Icons.Rounded.Shield
    "star" -> Icons.Rounded.Star
    "trophy" -> Icons.Rounded.EmojiEvents
    "crown" -> Icons.Rounded.WorkspacePremium
    else -> Icons.Rounded.Star
}

private fun sessionModeLabel(mode: String): String = when (mode.lowercase(Locale.ROOT)) {
    "random" -> "随机练习"
    "custom" -> "自定义练习"
    "mistake", "mistakes" -> "错题专项"
    "retry_wrong", "retry" -> "重练错题"
    else -> mode.ifBlank { "练习" }
}

private fun formatSessionTimestamp(raw: String?): String {
    if (raw.isNullOrBlank()) return "--"
    return runCatching {
        Instant.parse(raw).atZone(ZoneId.systemDefault()).format(TimestampFormatter)
    }.getOrElse {
        raw.replace('T', ' ').take(16)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecordsScreen(
    course: Course?,
    courses: List<Course>,
    overview: ActivityOverview?,
    mistakes: List<Pair<Question, QuestionStatRecord>>,
    history: List<SessionRecord>,
    initialAchievementTab: String?,
    onSelectYear: (Int?) -> Unit,
    onSetDailyGoal: (Int) -> Unit,
    onRefreshQuests: (String) -> Unit,
    onStartMistakeDrill: () -> Unit,
    onRemoveMistake: (qHash: String) -> Unit,
    onOpenReport: (sessionId: String) -> Unit,
    onOpenKnowledgeTrace: (courseId: String, query: String, kpHash: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors

    if (overview == null && course == null && courses.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.canvas)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            EmptyStateCard(
                title = "暂无学习记录",
                subtitle = "完成一次练习后，这里将展示热力图、挑战进度、错题本与历史报告。",
            )
        }
        return
    }

    var isAccuracyMode by remember { mutableStateOf(false) }
    var selectedCell by remember { mutableStateOf<HeatmapCell?>(null) }
    var activeAchievementTab by remember {
        mutableStateOf(normalizeAchievementTab(initialAchievementTab))
    }
    var expandedMistakeHashes by remember(course?.id) {
        mutableStateOf<Set<String>>(emptySet())
    }

    LaunchedEffect(initialAchievementTab) {
        if (!initialAchievementTab.isNullOrBlank()) {
            activeAchievementTab = normalizeAchievementTab(initialAchievementTab)
        }
    }

    val activeCell = remember(overview, selectedCell) {
        val cells = overview?.heatmap.orEmpty()
        val picked = selectedCell
        when {
            picked != null && cells.any { it.date == picked.date } ->
                cells.first { it.date == picked.date }
            overview != null ->
                cells.firstOrNull { it.date == overview.todayDate } ?: cells.lastOrNull()
            else -> null
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (overview != null) {
            item(key = "card_heatmap") {
                HeatmapCard(
                    overview = overview,
                    isAccuracyMode = isAccuracyMode,
                    activeCell = activeCell,
                    onToggleAccuracyMode = { isAccuracyMode = it },
                    onSelectYear = { year ->
                        selectedCell = null
                        onSelectYear(year)
                    },
                    onSelectCell = { selectedCell = it },
                    onSetDailyGoal = onSetDailyGoal,
                )
            }

            item(key = "card_achievements") {
                AchievementCenterCard(
                    overview = overview,
                    activeTab = activeAchievementTab,
                    onSelectTab = { activeAchievementTab = it },
                    onRefreshQuests = onRefreshQuests,
                )
            }

            item(key = "card_course_trend") {
                CourseMasteryAndTrendCard(overview = overview)
            }
        }

        if (course != null) {
            item(key = "card_mistakes_header") {
                MistakeBookHeaderCard(
                    mistakeCount = mistakes.size,
                    onStartMistakeDrill = onStartMistakeDrill,
                )
            }

            if (mistakes.isNotEmpty()) {
                items(
                    items = mistakes,
                    key = { (q, _) -> "mistake_${q.qHash}" },
                ) { (q, stat) ->
                    val expanded = q.qHash in expandedMistakeHashes
                    MistakeItemCard(
                        course = course,
                        q = q,
                        stat = stat,
                        expanded = expanded,
                        onToggleExpand = {
                            expandedMistakeHashes = if (q.qHash in expandedMistakeHashes) {
                                expandedMistakeHashes - q.qHash
                            } else {
                                expandedMistakeHashes + q.qHash
                            }
                        },
                        onRemoveMistake = onRemoveMistake,
                        onOpenKnowledgeTrace = onOpenKnowledgeTrace,
                    )
                }
            }

            item(key = "card_history_header") {
                PracticeHistoryHeaderCard(count = history.size)
            }

            if (history.isNotEmpty()) {
                items(
                    items = history,
                    key = { session -> "hist_${session.sessionId}" },
                ) { session ->
                    PracticeHistoryRowCard(
                        session = session,
                        onOpenReport = onOpenReport,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeatmapCard(
    overview: ActivityOverview,
    isAccuracyMode: Boolean,
    activeCell: HeatmapCell?,
    onToggleAccuracyMode: (Boolean) -> Unit,
    onSelectYear: (Int?) -> Unit,
    onSelectCell: (HeatmapCell) -> Unit,
    onSetDailyGoal: (Int) -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val periodLabel = overview.selectedYear?.let { "${it}年" } ?: "近一年"
    val modeDesc = if (isAccuracyMode) "按当日平均正确率着色" else "按当日练习次数着色"

    FlatCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "刷题打卡热力图",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            StatusBadge(
                text = "连续 ${overview.currentStreak} 天",
                containerColor = colors.correctSoft,
                contentColor = colors.correct,
                borderColor = colors.correctBorder,
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${periodLabel}共完成 ${overview.periodSessions} 次练习 · ${overview.periodQuestions} 题 · $modeDesc",
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = colors.textSecondary,
        )

        Spacer(modifier = Modifier.height(12.dp))

        HeatmapModeToggle(
            isAccuracyMode = isAccuracyMode,
            onSelect = onToggleAccuracyMode,
        )

        Spacer(modifier = Modifier.height(10.dp))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChipPill(
                label = "近一年",
                selected = overview.selectedYear == null,
                onClick = { onSelectYear(null) },
            )
            overview.availableYears.forEach { year ->
                FilterChipPill(
                    label = "${year}年",
                    selected = overview.selectedYear == year,
                    onClick = { onSelectYear(year) },
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        FullHeatmapCanvas(
            cells = overview.heatmap,
            isAccuracyMode = isAccuracyMode,
            selectedDate = activeCell?.date ?: overview.todayDate,
            onSelectCell = onSelectCell,
        )

        if (activeCell != null) {
            Spacer(modifier = Modifier.height(12.dp))
            val checkedIn = activeCell.questions > 0
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = colors.subtle,
                border = BorderStroke(1.dp, colors.borderHairline),
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${activeCell.date} · 完成 ${activeCell.sessions} 次练习 · 共刷 ${activeCell.questions} 题 · 正确率 ${activeCell.accuracy.toInt()}%",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    StatusBadge(
                        text = if (checkedIn) "已打卡" else "未打卡",
                        containerColor = if (checkedIn) colors.correctSoft else colors.surface,
                        contentColor = if (checkedIn) colors.correct else colors.textMuted,
                        borderColor = if (checkedIn) colors.correctBorder else colors.borderHairline,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
        Spacer(modifier = Modifier.height(10.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "每日目标",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                )
                DailyGoalOptions.forEach { goal ->
                    FilterChipPill(
                        label = "${goal}题",
                        selected = overview.dailyGoal == goal,
                        onClick = { onSetDailyGoal(goal) },
                    )
                }
            }
            HeatmapLegend(
                isAccuracyMode = isAccuracyMode,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun HeatmapModeToggle(
    isAccuracyMode: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val greenDot = colors.correct
    val blueDot = if (colors.isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.subtle,
        border = BorderStroke(1.dp, colors.borderHairline),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            HeatmapModeOption(
                label = "练习次数",
                dotColor = greenDot,
                selected = !isAccuracyMode,
                onClick = { onSelect(false) },
                modifier = Modifier.weight(1f),
            )
            HeatmapModeOption(
                label = "正确率",
                dotColor = blueDot,
                selected = isAccuracyMode,
                onClick = { onSelect(true) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun HeatmapModeOption(
    label: String,
    dotColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val bg by animateColorAsState(
        targetValue = if (selected) colors.surface else Color.Transparent,
        animationSpec = tween(160),
        label = "heatModeBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) colors.borderHairline else Color.Transparent,
        animationSpec = tween(160),
        label = "heatModeBorder",
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = bg,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) colors.textPrimary else colors.textSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun AchievementCenterCard(
    overview: ActivityOverview,
    activeTab: String,
    onSelectTab: (String) -> Unit,
    onRefreshQuests: (String) -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val groups = overview.achievementGroups
    val xp = groups.xp
    val currentGroup: AchievementGroup = when (activeTab) {
        "weekly" -> groups.weekly
        "milestone" -> groups.milestone
        else -> groups.daily
    }

    FlatCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "成就与挑战",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            StatusBadge(
                text = "Lv.${xp.level}",
                containerColor = colors.accentSoft,
                contentColor = colors.accent,
                borderColor = colors.accentBorder,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // XP Level Box
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = colors.subtle,
            border = BorderStroke(1.dp, colors.borderHairline),
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Lv.${xp.level} ${xp.title}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "${xp.totalXp} XP",
                        style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                        color = colors.accent,
                    )
                }

                val xpRatio = (xp.progressPct / 100f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.surface),
                ) {
                    if (xpRatio > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(xpRatio.coerceAtLeast(0.02f))
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.accent),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "距下一级 ${xp.currentLevelXp} / ${xp.nextLevelXp} XP",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.textSecondary,
                    )
                    Text(
                        text = "${xp.progressPct}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.textMuted,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // 3 Segmented Tabs
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = colors.subtle,
            border = BorderStroke(1.dp, colors.borderHairline),
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                listOf(
                    Triple("daily", "日常挑战", groups.daily),
                    Triple("weekly", "每周挑战", groups.weekly),
                    Triple("milestone", "阶段里程碑", groups.milestone),
                ).forEach { (key, label, grp) ->
                    val selected = activeTab == key
                    val tabBg by animateColorAsState(
                        targetValue = if (selected) colors.surface else Color.Transparent,
                        animationSpec = tween(160),
                        label = "achTabBg",
                    )
                    val tabBorder by animateColorAsState(
                        targetValue = if (selected) colors.borderHairline else Color.Transparent,
                        animationSpec = tween(160),
                        label = "achTabBorder",
                    )
                    Surface(
                        onClick = { onSelectTab(key) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                        color = tabBg,
                        border = BorderStroke(1.dp, tabBorder),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = if (selected) colors.textPrimary else colors.textSecondary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${grp.completedCount} / ${grp.totalCount}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (selected) colors.accent else colors.textMuted,
                            )
                        }
                    }
                }
            }
        }

        if (activeTab == "daily" || activeTab == "weekly") {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val countdown = formatResetCountdown(currentGroup.secondsUntilReset)
                        .ifBlank { currentGroup.resetHint }
                    Text(
                        text = currentGroup.periodKey,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.textPrimary,
                    )
                    Text(
                        text = countdown,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.textMuted,
                    )
                }

                OutlinedButton(
                    onClick = { onRefreshQuests(activeTab) },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, colors.borderStrong),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "换一批",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            currentGroup.items.forEach { item ->
                AchievementItemRow(item = item)
            }
        }
    }
}

@Composable
private fun AchievementItemRow(item: AchievementItem) {
    val colors = StudyFlowTheme.colors
    val ratio = (item.progressPct.coerceIn(0, 100) / 100f)
    val unitSuffix = if (item.unit.isNotBlank()) " ${item.unit}" else ""

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (item.unlocked) colors.correctSoft.copy(alpha = 0.55f) else colors.canvas,
        border = BorderStroke(1.dp, if (item.unlocked) colors.correctBorder else colors.borderHairline),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (item.unlocked) colors.correctSoft else colors.subtle),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = achievementIconOf(item.icon),
                        contentDescription = null,
                        tint = if (item.unlocked) colors.correct else colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        StatusBadge(
                            text = "+${item.xp} XP",
                            containerColor = colors.accentSoft,
                            contentColor = colors.accent,
                            borderColor = colors.accentBorder,
                        )
                    }
                    Text(
                        text = item.desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }

                if (item.unlocked) {
                    StatusBadge(
                        text = "已达成 ✓",
                        containerColor = colors.correctSoft,
                        contentColor = colors.correct,
                        borderColor = colors.correctBorder,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.subtle),
                ) {
                    if (ratio > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ratio.coerceAtLeast(0.02f))
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (item.unlocked) colors.correct else colors.accent),
                        )
                    }
                }
                Text(
                    text = "${item.progress} / ${item.target}$unitSuffix",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (item.unlocked) colors.correct else colors.textMuted,
                )
            }
        }
    }
}

@Composable
private fun CourseMasteryAndTrendCard(overview: ActivityOverview) {
    val colors = StudyFlowTheme.colors

    FlatCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "课程掌握度与近期趋势",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )

        if (overview.coursesOverview.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                overview.coursesOverview.forEach { stat ->
                    CourseMasteryRow(stat = stat)
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "近 14 天刷题趋势",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            Text(
                text = "目标 ${overview.dailyGoal} 题/日",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = colors.textMuted,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        RecentTrendBarChart(
            points = overview.recent14Days,
            dailyGoal = overview.dailyGoal,
        )
    }
}

@Composable
private fun CourseMasteryRow(stat: CourseOverviewStat) {
    val colors = StudyFlowTheme.colors
    val courseColor = parseHexColor(stat.accentColor, colors.accent)
    val coverageRatio = (stat.coveragePct / 100.0).coerceIn(0.0, 1.0).toFloat()
    val accText = stat.accuracyPct?.let { "${it.toInt()}%" } ?: "--"

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(courseColor),
            )
            Text(
                text = stat.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "正确率 $accText",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = colors.textSecondary,
            )
            if (stat.mistakeCount > 0) {
                StatusBadge(
                    text = "错题 ${stat.mistakeCount}",
                    containerColor = colors.wrongSoft,
                    contentColor = colors.wrong,
                    borderColor = colors.wrongBorder,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.subtle),
            ) {
                if (coverageRatio > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(coverageRatio.coerceAtLeast(0.02f))
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(courseColor),
                    )
                }
            }
            Text(
                text = "覆盖 ${stat.coveragePct.toInt()}%",
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = colors.textMuted,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MistakeBookHeaderCard(
    mistakeCount: Int,
    onStartMistakeDrill: () -> Unit,
) {
    val colors = StudyFlowTheme.colors

    FlatCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "错题本明细 ($mistakeCount)",
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "当前错题本共有 $mistakeCount 道待巩固题目",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.textSecondary,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = onStartMistakeDrill,
            enabled = mistakeCount > 0,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.accentContrast,
                disabledContainerColor = colors.subtle,
                disabledContentColor = colors.textMuted,
            ),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "开始错题专项复习",
                style = MaterialTheme.typography.labelLarge,
            )
        }

        if (mistakeCount == 0) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = colors.subtle,
                border = BorderStroke(1.dp, colors.borderHairline),
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colors.correct,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "当前课程没有待巩固错题，继续保持！",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MistakeItemCard(
    course: Course,
    q: Question,
    stat: QuestionStatRecord,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onRemoveMistake: (String) -> Unit,
    onOpenKnowledgeTrace: (courseId: String, query: String, kpHash: String?) -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val kpRefs = remember(course, q.knowledgePoints) {
        course.knowledgePoints(q.knowledgePoints)
    }
    val answerText = remember(q) {
        if (q.correctAnswers.isNotEmpty()) {
            q.correctAnswers.joinToString("、")
        } else {
            q.correctAnswer
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.borderHairline),
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusBadge(
                        text = q.typeLabel,
                        containerColor = colors.accentSoft,
                        contentColor = colors.accent,
                        borderColor = colors.accentBorder,
                    )
                    if (q.module.isNotBlank()) {
                        StatusBadge(
                                            text = q.module,
                                            containerColor = colors.subtle,
                                            contentColor = colors.textSecondary,
                                            borderColor = colors.borderHairline,
                                        )
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    StatusBadge(
                                        text = "错 ${stat.wrongCount} 次",
                                        containerColor = colors.wrongSoft,
                                        contentColor = colors.wrong,
                                        borderColor = colors.wrongBorder,
                                    )
                                    Icon(
                                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (expanded) "收起" else "展开",
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }

                                if (!expanded) {
                                    Text(
                                        text = remember(q.stem) { collapsedMistakePreview(q.stem) },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = expanded,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)

                                    if (expanded) {
                                        StudyMarkdownBlock(
                                            markdown = q.stem,
                                            backgroundColor = colors.surface,
                                            plainTextStyle = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }

                                    if (q.isObjective && q.options.isNotEmpty()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            q.options.forEach { opt ->
                                                val isCorrectOpt = opt.key == q.correctAnswer || opt.key in q.correctAnswers
                                                Text(
                                                    text = "${opt.key}. ${opt.text}",
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        fontWeight = if (isCorrectOpt) FontWeight.SemiBold else FontWeight.Normal,
                                                    ),
                                                    color = if (isCorrectOpt) colors.correct else colors.textSecondary,
                                                )
                                            }
                                        }
                                    }

                                    if (answerText.isNotBlank()) {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(10.dp),
                                            color = colors.correctSoft,
                                            border = BorderStroke(1.dp, colors.correctBorder),
                                            tonalElevation = 0.dp,
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    text = "参考答案",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = colors.correct,
                                                )
                                                StudyMarkdownBlock(
                                                    markdown = answerText,
                                                    backgroundColor = colors.correctSoft,
                                                    plainTextStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    knowledgeTerms = course.terms,
                                                    onKnowledgeClick = { name, kpHash ->
                                                        onOpenKnowledgeTrace(course.id, name, kpHash)
                                                    },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                    }

                                    if (q.explanation.isNotBlank()) {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = "题目解析",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = colors.textMuted,
                                            )
                                            StudyMarkdownBlock(
                                                markdown = q.explanation,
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

                                    if (kpRefs.isNotEmpty()) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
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
                                                    Text(
                                                        text = kp.name,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = colors.accent,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        OutlinedButton(
                                            onClick = { onRemoveMistake(q.qHash) },
                                            shape = RoundedCornerShape(9.dp),
                                            border = BorderStroke(1.dp, colors.borderStrong),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textSecondary),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.DeleteOutline,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "移出错题本",
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
}

@Composable
private fun PracticeHistoryHeaderCard(count: Int) {
    val colors = StudyFlowTheme.colors

    FlatCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "近期练习记录",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            StatusBadge(
                text = "$count",
                containerColor = colors.subtle,
                contentColor = colors.textSecondary,
                borderColor = colors.borderHairline,
            )
        }

        if (count == 0) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "暂无练习记录，完成一次练习后会在此显示报告入口。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
        }
    }
}

@Composable
private fun PracticeHistoryRowCard(
    session: SessionRecord,
    onOpenReport: (String) -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val pct = if (session.status != "in_progress" && session.maxScore > 0.0) {
        ((session.earnedScore / session.maxScore) * 100.0).coerceIn(0.0, 100.0)
    } else {
        null
    }
    val (scoreBg, scoreFg, scoreBorder) = when {
        pct == null -> Triple(colors.subtle, colors.textMuted, colors.borderHairline)
        pct >= 80.0 -> Triple(colors.correctSoft, colors.correct, colors.correctBorder)
        pct >= 60.0 -> Triple(colors.partialSoft, colors.partial, colors.partialBorder)
        else -> Triple(colors.wrongSoft, colors.wrong, colors.wrongBorder)
    }
    val timeLabel = remember(session.completedAt, session.startedAt) {
        formatSessionTimestamp(session.completedAt ?: session.startedAt)
    }
    val metaParts = remember(session.totalQuestions, session.durationSec, timeLabel) {
        buildList {
            add("${session.totalQuestions} 题")
            if (session.durationSec > 0) add(formatDuration(session.durationSec))
            add(timeLabel)
        }.joinToString(" · ")
    }

    Surface(
        onClick = { onOpenReport(session.sessionId) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.borderHairline),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = sessionModeLabel(session.mode),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = metaParts,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            StatusBadge(
                text = if (pct != null) "${pct.toInt()}%" else "进行中",
                containerColor = scoreBg,
                contentColor = scoreFg,
                borderColor = scoreBorder,
            )

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
