package com.studyflow.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.app.ui.theme.parseHexColor
import com.studyflow.core.model.Course
import com.studyflow.core.model.KnowledgeMatch
import com.studyflow.core.model.KnowledgeSearchResult
import java.util.Locale

fun formatBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
    }
}

fun formatDuration(sec: Int): String {
    val safe = sec.coerceAtLeast(0)
    return when {
        safe < 60 -> "${safe}秒"
        safe < 3600 -> {
            val m = safe / 60
            val s = safe % 60
            if (s == 0) "${m}分" else "${m}分${s}秒"
        }
        else -> {
            val h = safe / 3600
            val m = (safe % 3600) / 60
            if (m == 0) "${h}小时" else "${h}小时${m}分"
        }
    }
}

/**
 * Signature Swiss / Linear-style flat card with 1dp hairline border and zero elevation.
 */
@Composable
fun FlatCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color = StudyFlowTheme.colors.surface,
    borderColor: Color = StudyFlowTheme.colors.borderHairline,
    cornerRadius: Dp = 16.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val border = BorderStroke(1.dp, borderColor)

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = backgroundColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content,
            )
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = backgroundColor,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content,
            )
        }
    }
}

/**
 * Crisp flat pill badge for statuses, counts, and semantic tags.
 */
@Composable
fun StatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = borderColor?.let { BorderStroke(1.dp, it) },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun DifficultyBadge(
    difficulty: String,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val blue = if (colors.isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    val (label, bg, fg, border) = when (difficulty.lowercase(Locale.ROOT)) {
        "easy" -> Quad("偏基础", colors.correctSoft, colors.correct, colors.correctBorder)
        "medium" -> Quad("中等", blue.copy(alpha = if (colors.isDark) 0.16f else 0.10f), blue, blue.copy(alpha = 0.34f))
        "hard" -> Quad("进阶", colors.wrongSoft, colors.wrong, colors.wrongBorder)
        "mixed" -> Quad("综合", colors.partialSoft, colors.partial, colors.partialBorder)
        else -> Quad(
            difficulty.ifBlank { "中等" },
            colors.subtle,
            colors.textSecondary,
            colors.borderHairline,
        )
    }
    StatusBadge(
        text = label,
        containerColor = bg,
        contentColor = fg,
        borderColor = border,
        modifier = modifier,
    )
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

/**
 * Modern flat selectable pill chip.
 */
@Composable
fun FilterChipPill(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val bg by animateColorAsState(
        targetValue = if (selected) colors.accentSoft else colors.surface,
        animationSpec = tween(160),
        label = "chipBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) colors.accentBorder else colors.borderHairline,
        animationSpec = tween(160),
        label = "chipBorder",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) colors.accent else colors.textSecondary,
        animationSpec = tween(160),
        label = "chipFg",
    )

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.alpha(if (enabled) 1f else 0.45f),
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
        )
    }
}

/**
 * Flat empty state card with optional primary and secondary actions.
 */
@Composable
fun EmptyStateCard(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    FlatCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 28.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.subtle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Inbox,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
            if ((actionLabel != null && onAction != null) ||
                (secondaryActionLabel != null && onSecondaryAction != null)
            ) {
                Spacer(modifier = Modifier.height(18.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        OutlinedButton(
                            onClick = onSecondaryAction,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, colors.borderStrong),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = colors.textPrimary,
                            ),
                        ) {
                            Text(
                                text = secondaryActionLabel,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    if (actionLabel != null && onAction != null) {
                        Button(
                            onClick = onAction,
                            shape = RoundedCornerShape(10.dp),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = colors.accentContrast,
                            ),
                        ) {
                            Text(
                                text = actionLabel,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Bottom sheet for switching installed courses, viewing local disk footprints,
 * deleting courses with storage release confirmation, importing zips, and restoring defaults.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CourseSwitcherSheet(
    courses: List<Course>,
    currentCourseId: String?,
    onSelectCourse: (String) -> Unit,
    onDeleteCourse: (courseId: String, clearStudyRecords: Boolean) -> Unit,
    onImportZip: () -> Unit,
    onRestoreBundled: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var coursePendingDelete by remember { mutableStateOf<Course?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.42f),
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
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "切换课程",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    StatusBadge(
                        text = "${courses.size} 门",
                        containerColor = colors.subtle,
                        contentColor = colors.textSecondary,
                        borderColor = colors.borderHairline,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (courses.isEmpty()) {
                EmptyStateCard(
                    title = "当前没有已安装课程",
                    subtitle = "可以导入本地课程 zip 包，或一键恢复内置默认课程。",
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items = courses, key = { it.id }) { course ->
                        val isCurrent = course.id == currentCourseId
                        val courseAccent = parseHexColor(course.metadata.accentColor, colors.accent)
                        FlatCard(
                            modifier = Modifier.fillMaxWidth(),
                            backgroundColor = if (isCurrent) colors.accentSoft else colors.canvas,
                            borderColor = if (isCurrent) colors.accentBorder else colors.borderHairline,
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                            onClick = { onSelectCourse(course.id) },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(courseAccent),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = course.metadata.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (isCurrent) {
                                            StatusBadge(
                                                text = "当前",
                                                containerColor = colors.accent.copy(alpha = 0.14f),
                                                contentColor = colors.accent,
                                                borderColor = colors.accentBorder,
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${course.questions.size} 题 · ${course.materials.size} 资料 · ${course.questionPacks.size} 题包 · ${formatBytes(course.diskBytes)}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { coursePendingDelete = course },
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "删除课程",
                                        tint = colors.textMuted,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onImportZip,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.borderStrong),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderZip,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "导入本地课程 (.zip)",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                OutlinedButton(
                    onClick = onRestoreBundled,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, colors.borderHairline),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.subtle,
                        contentColor = colors.textSecondary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "恢复内置默认课程",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }

    coursePendingDelete?.let { target ->
        var clearRecords by remember(target.id) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { coursePendingDelete = null },
            containerColor = colors.surface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "删除课程「${target.metadata.name}」",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.subtle,
                        border = BorderStroke(1.dp, colors.borderHairline),
                        tonalElevation = 0.dp,
                    ) {
                        Text(
                            text = "将删除本地课程文件与备份，释放约 ${formatBytes(target.diskBytes)} 空间。",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = colors.textPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { clearRecords = !clearRecords }
                            .padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = clearRecords,
                            onCheckedChange = { clearRecords = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.wrong,
                                uncheckedColor = colors.borderStrong,
                                checkmarkColor = Color.White,
                            ),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "同时清除该课程的刷题与错题记录（默认保留，重新下载后进度无缝恢复）",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (clearRecords) colors.wrong else colors.textSecondary,
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { coursePendingDelete = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.textSecondary),
                ) {
                    Text(text = "取消", style = MaterialTheme.typography.labelLarge)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteCourse(target.id, clearRecords)
                        coursePendingDelete = null
                    },
                    shape = RoundedCornerShape(10.dp),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.wrong,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(text = "确认删除", style = MaterialTheme.typography.labelLarge)
                }
            },
        )
    }
}

private fun isHeadingMatch(match: KnowledgeMatch, result: KnowledgeSearchResult): Boolean {
    if (match.headingText.isBlank()) return false
    val pattern = result.term?.regex?.takeIf { it.isNotBlank() }
    if (pattern != null) {
        val matched = runCatching { Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(match.headingText) }
            .getOrDefault(false)
        if (matched) return true
    }
    val needle = (result.term?.name ?: result.query).trim()
    return needle.isNotEmpty() && match.headingText.contains(needle, ignoreCase = true)
}

/**
 * Bottom sheet displaying knowledge point traceability matches with inline rich Markdown
 * rendering, highlight regex, aliases, and one-tap jump to the material reader.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KnowledgeTraceSheet(
    result: KnowledgeSearchResult,
    onOpenInReader: (docHash: String, headingId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val displayName = result.term?.name?.ifBlank { result.query } ?: result.query
    val highlightRegex = remember(result) {
        result.term?.regex?.takeIf { it.isNotBlank() } ?: result.query.takeIf { it.isNotBlank() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.42f),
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
        ) {
            Text(
                text = displayName,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusBadge(
                    text = "关联 ${result.relatedQuestionCount} 道题",
                    containerColor = colors.accentSoft,
                    contentColor = colors.accent,
                    borderColor = colors.accentBorder,
                )
                StatusBadge(
                    text = "命中 ${result.matches.size} 处资料",
                    containerColor = colors.subtle,
                    contentColor = colors.textSecondary,
                    borderColor = colors.borderHairline,
                )
            }

            val aliases = result.term?.aliases.orEmpty().filter { it.isNotBlank() }
            if (aliases.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    aliases.forEach { alias ->
                        StatusBadge(
                            text = alias,
                            containerColor = colors.canvas,
                            contentColor = colors.textMuted,
                            borderColor = colors.borderHairline,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
            Spacer(modifier = Modifier.height(14.dp))

            if (result.matches.isEmpty()) {
                EmptyStateCard(
                    title = "暂未在资料中匹配到片段",
                    subtitle = "可以尝试在资料阅读器内使用关键词手动检索。",
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        items = result.matches,
                        key = { index, match -> "${index}_${match.docHash}_${match.headingId}_${match.startLine}" },
                    ) { _, match ->
                        val headingMatched = isHeadingMatch(match, result)
                        val docTitle = match.docTitle.ifBlank { match.filename }
                        val breadcrumbText = match.breadcrumb.filter { it.isNotBlank() }.joinToString(" › ")

                        FlatCard(
                            modifier = Modifier.fillMaxWidth(),
                            backgroundColor = colors.canvas,
                            borderColor = colors.borderHairline,
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = docTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                StatusBadge(
                                    text = if (headingMatched) "标题匹配" else "正文匹配",
                                    containerColor = if (headingMatched) colors.accentSoft else colors.subtle,
                                    contentColor = if (headingMatched) colors.accent else colors.textSecondary,
                                    borderColor = if (headingMatched) colors.accentBorder else colors.borderHairline,
                                )
                            }

                            if (breadcrumbText.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = breadcrumbText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            StudyMarkdownBlock(
                                markdown = match.markdown,
                                highlightRegex = highlightRegex,
                                backgroundColor = colors.canvas,
                                forceRich = true,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onOpenInReader(match.docHash, match.headingId) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Text(
                                    text = "在资料阅读器中定位查看",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.accent,
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
