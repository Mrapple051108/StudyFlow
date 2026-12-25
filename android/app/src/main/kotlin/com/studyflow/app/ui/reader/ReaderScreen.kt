package com.studyflow.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.studyflow.app.data.repo.StatsRepository
import com.studyflow.app.ui.components.EmptyStateCard
import com.studyflow.app.ui.components.FlatCard
import com.studyflow.app.ui.components.FullMaterialWebView
import com.studyflow.app.ui.components.StatusBadge
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.core.model.Course
import com.studyflow.core.model.Material
import com.studyflow.core.model.MaterialHeading
import com.studyflow.core.model.ReadingProgressRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

private val readerPersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private class PendingReadingProgress(
    @Volatile var dirty: Boolean = false,
    @Volatile var courseId: String = "",
    @Volatile var docHash: String = "",
    @Volatile var docPath: String = "",
    @Volatile var scrollRatio: Double = 0.0,
    @Volatile var headingId: String = "",
)

private fun escapeJsRegex(query: String): String {
    val specials = setOf('.', '*', '+', '?', '^', '$', '{', '}', '(', ')', '|', '[', ']', '\\')
    return buildString(query.length + 8) {
        for (ch in query) {
            if (ch in specials) append('\\')
            append(ch)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    course: Course?,
    initialDocHash: String?,
    initialHeadingId: String?,
    statsRepo: StatsRepository,
    onClearInitialTarget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val focusManager = LocalFocusManager.current

    var progressMap by remember(course?.id) {
        mutableStateOf<Map<String, ReadingProgressRecord>>(emptyMap())
    }
    var activeDocHash by remember(course?.id) { mutableStateOf<String?>(null) }
    var jumpHeadingId by remember(course?.id) { mutableStateOf<String?>(null) }
    var searchOpen by remember(course?.id) { mutableStateOf(false) }
    var searchQuery by remember(course?.id) { mutableStateOf("") }
    var debouncedSearch by remember(course?.id) { mutableStateOf("") }
    var showTocSheet by remember(course?.id) { mutableStateOf(false) }

    val pendingProgress = remember(course?.id) { PendingReadingProgress() }

    fun flushPendingProgress(syncMap: Boolean) {
        val snapshot = synchronized(pendingProgress) {
            if (!pendingProgress.dirty || pendingProgress.courseId.isBlank() || pendingProgress.docHash.isBlank()) {
                return
            }
            pendingProgress.dirty = false
            Triple(pendingProgress.courseId, pendingProgress.docHash, pendingProgress.docPath) to
                (pendingProgress.scrollRatio to pendingProgress.headingId)
        }
        val (cid, dHash, dPath) = snapshot.first
        val (ratio, heading) = snapshot.second
        if (syncMap) {
            progressMap = progressMap + (
                dHash to ReadingProgressRecord(
                    courseId = cid,
                    docHash = dHash,
                    scrollRatio = ratio,
                    lastHeadingId = heading.ifBlank { null },
                    updatedAt = Instant.now().toString(),
                )
            )
        }
        readerPersistScope.launch {
            statsRepo.saveReadingProgress(
                courseId = cid,
                docHash = dHash,
                docPath = dPath,
                scrollRatio = ratio,
                lastHeadingId = heading,
            )
        }
    }

    LaunchedEffect(searchQuery) {
        if (searchQuery.isNotBlank()) delay(250L)
        debouncedSearch = searchQuery
    }

    LaunchedEffect(course?.id) {
        progressMap = if (course != null) {
            statsRepo.getReadingProgressMap(course.id)
        } else {
            emptyMap()
        }
    }

    LaunchedEffect(course?.id, initialDocHash, initialHeadingId) {
        val targetHash = initialDocHash
        if (course != null && !targetHash.isNullOrBlank()) {
            val exists = course.materials.values.any { it.docHash == targetHash }
            if (exists) {
                flushPendingProgress(syncMap = true)
                activeDocHash = targetHash
                jumpHeadingId = initialHeadingId?.takeIf { it.isNotBlank() }
                searchOpen = false
                searchQuery = ""
                debouncedSearch = ""
                showTocSheet = false
                onClearInitialTarget()
            }
        }
    }

    val activeMaterial: Material? = remember(course, activeDocHash) {
        val hash = activeDocHash ?: return@remember null
        course?.materials?.values?.firstOrNull { it.docHash == hash }
    }

    if (activeMaterial == null || course == null) {
        MaterialListView(
            course = course,
            progressMap = progressMap,
            onOpenMaterial = { mat ->
                activeDocHash = mat.docHash
                jumpHeadingId = null
                searchOpen = false
                searchQuery = ""
                debouncedSearch = ""
                showTocSheet = false
            },
            modifier = modifier,
        )
        return
    }

    BackHandler {
        if (showTocSheet) {
            showTocSheet = false
        } else if (searchOpen) {
            searchOpen = false
            searchQuery = ""
            debouncedSearch = ""
        } else {
            flushPendingProgress(syncMap = true)
            activeDocHash = null
            jumpHeadingId = null
        }
    }

    val savedProgress = progressMap[activeMaterial.docHash]
    val initialScrollRatio = remember(course.id, activeMaterial.docHash, savedProgress?.scrollRatio != null) {
        (savedProgress?.scrollRatio ?: 0.0).coerceIn(0.0, 1.0).toFloat()
    }
    var activeProgressPct by remember(course.id, activeMaterial.docHash) {
        mutableIntStateOf(((savedProgress?.scrollRatio ?: 0.0).coerceIn(0.0, 1.0) * 100).toInt())
    }
    val escapedSearchQuery = remember(debouncedSearch) {
        debouncedSearch.trim().takeIf { it.isNotEmpty() }?.let(::escapeJsRegex)
    }

    LaunchedEffect(course.id, activeMaterial.docHash) {
        while (true) {
            delay(700L)
            if (pendingProgress.dirty) {
                flushPendingProgress(syncMap = false)
            }
        }
    }

    DisposableEffect(course.id, activeMaterial.docHash) {
        onDispose {
            flushPendingProgress(syncMap = false)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = colors.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            flushPendingProgress(syncMap = true)
                            activeDocHash = null
                            jumpHeadingId = null
                            searchOpen = false
                            searchQuery = ""
                            debouncedSearch = ""
                            showTocSheet = false
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回资料列表",
                            tint = colors.textPrimary,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                    ) {
                        Text(
                            text = activeMaterial.title.ifBlank { activeMaterial.filename },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "已读 $activeProgressPct% · 约 ${activeMaterial.readMinutes} 分钟",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    IconButton(
                        onClick = {
                            if (searchOpen) {
                                searchOpen = false
                                searchQuery = ""
                                debouncedSearch = ""
                                focusManager.clearFocus()
                            } else {
                                searchOpen = true
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "文档内搜索",
                            tint = if (searchOpen || escapedSearchQuery != null) colors.accent else colors.textSecondary,
                        )
                    }

                    IconButton(
                        onClick = { showTocSheet = true },
                        enabled = activeMaterial.headings.isNotEmpty(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                            contentDescription = "打开目录",
                            tint = if (activeMaterial.headings.isNotEmpty()) colors.textSecondary else colors.textMuted.copy(alpha = 0.45f),
                        )
                    }
                }

                AnimatedVisibility(
                    visible = searchOpen,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            textStyle = MaterialTheme.typography.bodyMedium,
                            placeholder = {
                                Text(
                                    text = "在当前文档中搜索关键词…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textMuted,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = colors.textMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        if (searchQuery.isNotEmpty()) {
                                            searchQuery = ""
                                        } else {
                                            searchOpen = false
                                            focusManager.clearFocus()
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "清除搜索",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = colors.canvas,
                                unfocusedContainerColor = colors.canvas,
                                focusedBorderColor = colors.accent,
                                unfocusedBorderColor = colors.borderHairline,
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary,
                                cursorColor = colors.accent,
                            ),
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
            }
        }

        key(course.id, activeMaterial.docHash) {
            FullMaterialWebView(
                markdown = activeMaterial.markdown,
                initialScrollRatio = initialScrollRatio,
                jumpHeadingId = jumpHeadingId,
                searchRegex = escapedSearchQuery,
                onScrollProgress = { ratio, headingId ->
                    val clamped = ratio.coerceIn(0f, 1f).toDouble()
                    val newPct = (clamped * 100).toInt()
                    if (newPct != activeProgressPct) {
                        activeProgressPct = newPct
                    }
                    synchronized(pendingProgress) {
                        pendingProgress.courseId = course.id
                        pendingProgress.docHash = activeMaterial.docHash
                        pendingProgress.docPath = activeMaterial.relPath
                        pendingProgress.scrollRatio = clamped
                        pendingProgress.headingId = headingId
                        pendingProgress.dirty = true
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
        }
    }

    if (showTocSheet) {
        val currentHeading = remember(activeMaterial.docHash, savedProgress?.lastHeadingId, jumpHeadingId) {
            val latest = synchronized(pendingProgress) {
                if (pendingProgress.docHash == activeMaterial.docHash) pendingProgress.headingId else ""
            }
            latest.ifBlank { savedProgress?.lastHeadingId ?: jumpHeadingId.orEmpty() }.ifBlank { null }
        }
        ReaderTocSheet(
            title = activeMaterial.title.ifBlank { activeMaterial.filename },
            headings = activeMaterial.headings,
            activeHeadingId = currentHeading,
            onSelectHeading = { heading ->
                jumpHeadingId = heading.id
                showTocSheet = false
            },
            onDismiss = { showTocSheet = false },
        )
    }
}

@Composable
private fun MaterialListView(
    course: Course?,
    progressMap: Map<String, ReadingProgressRecord>,
    onOpenMaterial: (Material) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors

    if (course == null || course.materials.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.canvas)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            EmptyStateCard(
                title = if (course == null) "尚未选择课程" else "当前课程暂无复习资料",
                subtitle = if (course == null) {
                    "请先在顶部切换或导入一门课程后阅读离线资料。"
                } else {
                    "可以通过课程同步下载资料包，或导入本地课程 zip 文件。"
                },
            )
        }
        return
    }

    val sortedMaterials = remember(course.materials) {
        course.materials.values.sortedBy { it.relPath }
    }
    val totalMinutes = remember(sortedMaterials) {
        sortedMaterials.sumOf { it.readMinutes }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "reader_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "复习资料",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${course.metadata.name} · 共 ${sortedMaterials.size} 篇 · 约 $totalMinutes 分钟",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StatusBadge(
                    text = "离线可阅",
                    containerColor = colors.accentSoft,
                    contentColor = colors.accent,
                    borderColor = colors.accentBorder,
                )
            }
        }

        items(
            items = sortedMaterials,
            key = { it.docHash },
        ) { mat ->
            val ratio = (progressMap[mat.docHash]?.scrollRatio ?: 0.0).coerceIn(0.0, 1.0)
            val pct = (ratio * 100).toInt()
            val isFinished = pct >= 95
            val badgeBg = when {
                isFinished -> colors.correctSoft
                pct > 0 -> colors.accentSoft
                else -> colors.subtle
            }
            val badgeFg = when {
                isFinished -> colors.correct
                pct > 0 -> colors.accent
                else -> colors.textMuted
            }
            val badgeBorder = when {
                isFinished -> colors.correctBorder
                pct > 0 -> colors.accentBorder
                else -> colors.borderHairline
            }
            val barColor = if (isFinished) colors.correct else colors.accent

            FlatCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { onOpenMaterial(mat) },
                contentPadding = PaddingValues(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.subtle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = if (pct > 0) colors.accent else colors.textMuted,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = mat.title.ifBlank { mat.filename },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = mat.filename,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = colors.textMuted,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "约 ${mat.readMinutes} 分钟 · ${mat.headings.size} 节",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.textSecondary,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusBadge(
                            text = "$pct%",
                            containerColor = badgeBg,
                            contentColor = badgeFg,
                            borderColor = badgeBorder,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.subtle),
                ) {
                    if (ratio > 0.0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(ratio.toFloat().coerceIn(0.02f, 1f))
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(barColor),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderTocSheet(
    title: String,
    headings: List<MaterialHeading>,
    activeHeadingId: String?,
    onSelectHeading: (MaterialHeading) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "文档目录",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
                StatusBadge(
                    text = "${headings.size} 节",
                    containerColor = colors.subtle,
                    contentColor = colors.textSecondary,
                    borderColor = colors.borderHairline,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
            Spacer(modifier = Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(
                    items = headings,
                    key = { "${it.id}_${it.startLine}" },
                ) { heading ->
                    val isActive = activeHeadingId != null && heading.id == activeHeadingId
                    val indentDp = ((heading.level - 1).coerceAtLeast(0) * 14).dp

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isActive) colors.accentSoft else Color.Transparent)
                            .clickable { onSelectHeading(heading) }
                            .padding(
                                start = 10.dp + indentDp,
                                end = 10.dp,
                                top = 10.dp,
                                bottom = 10.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (heading.level <= 1) 6.dp else 4.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isActive -> colors.accent
                                        heading.level <= 1 -> colors.textPrimary
                                        else -> colors.borderStrong
                                    },
                                ),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = heading.text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = when {
                                    isActive || heading.level <= 1 -> FontWeight.SemiBold
                                    else -> FontWeight.Normal
                                },
                            ),
                            color = when {
                                isActive -> colors.accent
                                heading.level <= 2 -> colors.textPrimary
                                else -> colors.textSecondary
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
