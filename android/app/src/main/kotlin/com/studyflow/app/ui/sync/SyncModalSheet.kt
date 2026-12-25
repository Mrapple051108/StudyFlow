package com.studyflow.app.ui.sync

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studyflow.app.data.prefs.SettingsStore
import com.studyflow.app.data.sync.LocalCourseBrief
import com.studyflow.app.data.sync.LocalSyncOverview
import com.studyflow.app.data.sync.OkHttpCourseSyncClient
import com.studyflow.app.data.sync.SyncApplyResult
import com.studyflow.app.data.sync.SyncSelection
import com.studyflow.app.ui.components.DifficultyBadge
import com.studyflow.app.ui.components.EmptyStateCard
import com.studyflow.app.ui.components.FilterChipPill
import com.studyflow.app.ui.components.FlatCard
import com.studyflow.app.ui.components.StatusBadge
import com.studyflow.app.ui.components.formatBytes
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.app.ui.theme.parseHexColor
import com.studyflow.core.model.CourseDiff
import com.studyflow.core.model.FileDiff
import com.studyflow.core.model.QuizTypeLabels
import com.studyflow.core.model.SyncCheckResult
import kotlinx.coroutines.launch

private val SYNC_FILTER_OPTIONS = listOf(
    "all" to "全部",
    "update_available" to "可更新",
    "not_installed" to "未安装",
    "local_modified" to "本地有修改",
    "up_to_date" to "已最新",
)

private val PACK_TYPE_GROUP_ORDER = QuizTypeLabels.TYPE_ORDER + listOf("mixed", "other")

private fun packTypeGroupLabel(key: String): String = when (key) {
    QuizTypeLabels.SINGLE_CHOICE -> "单选题"
    QuizTypeLabels.MULTIPLE_CHOICE -> "多选题"
    QuizTypeLabels.SHORT_ANSWER -> "简答题"
    QuizTypeLabels.CALCULATION -> "计算题"
    QuizTypeLabels.CODING -> "编程题"
    "mixed" -> "综合题单"
    else -> "其他题单"
}

private fun shortHash(hash: String): String = if (hash.length > 8) hash.take(8) else hash

private fun sourceDisplayName(source: String): String = when (source) {
    "manifest" -> "manifest.json"
    "github_trees" -> "GitHub API"
    else -> source
}

private fun formatCheckedAt(iso: String): String {
    return iso.replace('T', ' ').removeSuffix("Z").take(19)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SyncModalSheet(
    syncClient: OkHttpCourseSyncClient,
    settingsStore: SettingsStore,
    lastCheckResult: SyncCheckResult?,
    onUpdateCheckResult: (SyncCheckResult?) -> Unit,
    onSynced: (SyncApplyResult) -> Unit,
    onDeleteCourse: (courseId: String, clearStudyRecords: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var localOverview by remember { mutableStateOf<LocalSyncOverview?>(null) }
    var isLoadingLocal by remember { mutableStateOf(true) }
    var isChecking by remember { mutableStateOf(false) }
    var isApplying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    // Repo settings state
    var settingsExpanded by remember { mutableStateOf(false) }
    var repoInput by remember { mutableStateOf(SettingsStore.DEFAULT_REPO) }
    var branchInput by remember { mutableStateOf(SettingsStore.DEFAULT_BRANCH) }
    var proxyInput by remember { mutableStateOf("") }
    var mirrorInput by remember { mutableStateOf("") }
    var useSystemProxy by remember { mutableStateOf(true) }
    var tokenInput by remember { mutableStateOf("") }
    var tokenVisible by remember { mutableStateOf(false) }
    var hasToken by remember { mutableStateOf(false) }
    var clearToken by remember { mutableStateOf(false) }
    var isSavingSettings by remember { mutableStateOf(false) }

    // Check & selection state (STRICT NO FORCED SYNC: starts empty)
    var activeFilter by remember { mutableStateOf("all") }
    var selectedFiles by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var conflictOptIn by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expandedCourses by remember { mutableStateOf<Set<String>>(emptySet()) }
    var coursePendingDelete by remember { mutableStateOf<LocalCourseBrief?>(null) }

    // Strictly local overview ONLY on open (ZERO network calls)
    LaunchedEffect(Unit) {
        isLoadingLocal = true
        runCatching { syncClient.getLocalOverview() }
            .onSuccess { ov ->
                localOverview = ov
                repoInput = ov.config.repo
                branchInput = ov.config.branch
                proxyInput = ov.config.proxyUrl
                mirrorInput = ov.config.mirrorPrefix
                useSystemProxy = ov.config.useSystemProxy
                hasToken = ov.config.hasToken
            }
            .onFailure { e ->
                errorMessage = e.message ?: "读取本地课程信息失败"
            }
        isLoadingLocal = false
    }

    val refreshLocalOverview: () -> Unit = {
        scope.launch {
            runCatching { syncClient.getLocalOverview() }
                .onSuccess { ov ->
                    localOverview = ov
                    repoInput = ov.config.repo
                    branchInput = ov.config.branch
                    proxyInput = ov.config.proxyUrl
                    mirrorInput = ov.config.mirrorPrefix
                    useSystemProxy = ov.config.useSystemProxy
                    hasToken = ov.config.hasToken
                }
        }
    }

    val triggerRemoteCheck: () -> Unit = {
        if (!isChecking && !isApplying) {
            scope.launch {
                isChecking = true
                errorMessage = null
                statusNotice = null
                runCatching { syncClient.checkRemote() }
                    .onSuccess { result ->
                        selectedFiles = emptyMap()
                        conflictOptIn = emptySet()
                        activeFilter = "all"
                        onUpdateCheckResult(result)
                    }
                    .onFailure { e ->
                        errorMessage = e.message ?: "检查远端更新失败"
                    }
                isChecking = false
            }
        }
    }

    // Selection aggregates
    val selectionStats = remember(lastCheckResult, selectedFiles) {
        var courseCount = 0
        var fileCount = 0
        var totalBytes = 0L
        var conflictSelectedCount = 0
        if (lastCheckResult != null) {
            for (course in lastCheckResult.courses) {
                val chosen = selectedFiles[course.id].orEmpty()
                if (chosen.isEmpty()) continue
                courseCount++
                fileCount += chosen.size
                for (f in course.files) {
                    if (f.path in chosen) {
                        totalBytes += if (f.remoteSize > 0L) f.remoteSize else f.size
                        if (f.status == "conflict") conflictSelectedCount++
                    }
                }
            }
        }
        SelectionStats(courseCount, fileCount, totalBytes, conflictSelectedCount)
    }

    val filteredCourses = remember(lastCheckResult, activeFilter) {
        val list = lastCheckResult?.courses.orEmpty()
        if (activeFilter == "all") list else list.filter { it.status == activeFilter }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 6.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.borderStrong),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding(),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 10.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "课程远程同步",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "按需检查 · 自愿勾选 · 零强制覆盖",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                    )
                }
                IconButton(onClick = { settingsExpanded = !settingsExpanded }) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "仓库设置",
                        tint = if (settingsExpanded) colors.accent else colors.textSecondary,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = colors.textSecondary,
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)

            // Main scrollable body
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Action row + Collapsible Repo Settings
                item(key = "controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = triggerRemoteCheck,
                                enabled = !isChecking && !isApplying,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                contentPadding = PaddingValues(vertical = 11.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accent,
                                    contentColor = colors.accentContrast,
                                    disabledContainerColor = colors.subtle,
                                    disabledContentColor = colors.textMuted,
                                ),
                            ) {
                                if (isChecking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.accent,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "正在检查远端...",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (lastCheckResult == null) "检查远端更新" else "重新检查",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = { settingsExpanded = !settingsExpanded },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (settingsExpanded) colors.accentBorder else colors.borderStrong,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (settingsExpanded) colors.accentSoft else colors.surface,
                                    contentColor = if (settingsExpanded) colors.accent else colors.textPrimary,
                                ),
                            ) {
                                Text(
                                    text = "仓库设置",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }

                        // Collapsible Repo Settings Panel
                        AnimatedVisibility(
                            visible = settingsExpanded,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            FlatCard(
                                modifier = Modifier.fillMaxWidth(),
                                backgroundColor = colors.canvas,
                                borderColor = colors.borderHairline,
                                contentPadding = PaddingValues(14.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = "仓库与网络设置",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.textPrimary,
                                    )

                                    val fieldColors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = colors.accent,
                                        unfocusedBorderColor = colors.borderStrong,
                                        focusedLabelColor = colors.accent,
                                        unfocusedLabelColor = colors.textMuted,
                                        cursorColor = colors.accent,
                                        focusedTextColor = colors.textPrimary,
                                        unfocusedTextColor = colors.textPrimary,
                                        focusedContainerColor = colors.surface,
                                        unfocusedContainerColor = colors.surface,
                                    )

                                    OutlinedTextField(
                                        value = repoInput,
                                        onValueChange = { repoInput = it },
                                        label = { Text("GitHub 仓库 (owner/repo)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = fieldColors,
                                    )
                                    OutlinedTextField(
                                        value = branchInput,
                                        onValueChange = { branchInput = it },
                                        label = { Text("分支 (branch)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = fieldColors,
                                    )
                                    OutlinedTextField(
                                        value = proxyInput,
                                        onValueChange = { proxyInput = it },
                                        label = { Text("HTTP 代理地址 (可选)") },
                                        placeholder = { Text("http://127.0.0.1:7890") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = fieldColors,
                                    )
                                    OutlinedTextField(
                                        value = mirrorInput,
                                        onValueChange = { mirrorInput = it },
                                        label = { Text("Raw 镜像前缀 (可选)") },
                                        placeholder = { Text("https://ghproxy.net") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = fieldColors,
                                    )

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { useSystemProxy = !useSystemProxy },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = useSystemProxy,
                                            onCheckedChange = { useSystemProxy = it },
                                            colors = CheckboxDefaults.colors(
                                                checkedColor = colors.accent,
                                                uncheckedColor = colors.borderStrong,
                                                checkmarkColor = colors.accentContrast,
                                            ),
                                        )
                                        Text(
                                            text = "使用系统代理",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textPrimary,
                                        )
                                    }

                                    OutlinedTextField(
                                        value = tokenInput,
                                        onValueChange = { tokenInput = it },
                                        label = {
                                            Text(
                                                if (hasToken) {
                                                    "GitHub Token (已加密保存，留空保持不变)"
                                                } else {
                                                    "GitHub Token (可选，用于私有库或提高限额)"
                                                },
                                            )
                                        },
                                        singleLine = true,
                                        visualTransformation = if (tokenVisible) {
                                            VisualTransformation.None
                                        } else {
                                            PasswordVisualTransformation()
                                        },
                                        trailingIcon = {
                                            IconButton(onClick = { tokenVisible = !tokenVisible }) {
                                                Icon(
                                                    imageVector = if (tokenVisible) {
                                                        Icons.Rounded.VisibilityOff
                                                    } else {
                                                        Icons.Rounded.Visibility
                                                    },
                                                    contentDescription = "切换 Token 可见性",
                                                    tint = colors.textMuted,
                                                )
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = fieldColors,
                                    )

                                    if (hasToken) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { clearToken = !clearToken },
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Checkbox(
                                                checked = clearToken,
                                                onCheckedChange = { clearToken = it },
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = colors.wrong,
                                                    uncheckedColor = colors.borderStrong,
                                                    checkmarkColor = Color.White,
                                                ),
                                            )
                                            Text(
                                                text = "清除已保存 Token",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (clearToken) colors.wrong else colors.textSecondary,
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    isSavingSettings = true
                                                    errorMessage = null
                                                    runCatching {
                                                        settingsStore.saveSyncConfig(
                                                            repo = repoInput,
                                                            branch = branchInput,
                                                            mirrorPrefix = mirrorInput,
                                                            proxyUrl = proxyInput,
                                                            useSystemProxy = useSystemProxy,
                                                            token = tokenInput.takeIf { it.isNotBlank() },
                                                            clearToken = clearToken,
                                                        )
                                                    }.onSuccess {
                                                        tokenInput = ""
                                                        clearToken = false
                                                        refreshLocalOverview()
                                                        statusNotice = "仓库设置已保存"
                                                        settingsExpanded = false
                                                    }.onFailure { e ->
                                                        errorMessage = e.message ?: "保存设置失败"
                                                    }
                                                    isSavingSettings = false
                                                }
                                            },
                                            enabled = !isSavingSettings,
                                            shape = RoundedCornerShape(10.dp),
                                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = colors.accent,
                                                contentColor = colors.accentContrast,
                                            ),
                                        ) {
                                            Text(
                                                text = if (isSavingSettings) "保存中..." else "保存设置",
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Notice / Error Banners
                        statusNotice?.let { notice ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.correctSoft,
                                border = BorderStroke(1.dp, colors.correctBorder),
                                tonalElevation = 0.dp,
                            ) {
                                Text(
                                    text = notice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.correct,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                )
                            }
                        }

                        errorMessage?.let { err ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.wrongSoft,
                                border = BorderStroke(1.dp, colors.wrongBorder),
                                tonalElevation = 0.dp,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = colors.wrong,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.wrong,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                // Idle state (no check run yet)
                if (lastCheckResult == null) {
                    item(key = "idle_banner") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.accentSoft,
                            border = BorderStroke(1.dp, colors.accentBorder),
                            tonalElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "仅在你点击「检查远端更新」时才会请求远程仓库的 courses/manifest.json；打开本窗口不会发起任何网络请求，也不会强制覆盖本地课程或自建题单。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textPrimary,
                                )
                            }
                        }
                    }

                    item(key = "local_courses_header") {
                        val count = localOverview?.localCourses?.size ?: 0
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "本地已安装课程",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.textPrimary,
                            )
                            StatusBadge(
                                text = "$count 门",
                                containerColor = colors.subtle,
                                contentColor = colors.textSecondary,
                                borderColor = colors.borderHairline,
                            )
                        }
                    }

                    val localList = localOverview?.localCourses.orEmpty()
                    if (isLoadingLocal) {
                        item(key = "local_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.accent,
                                )
                            }
                        }
                    } else if (localList.isEmpty()) {
                        item(key = "local_empty") {
                            EmptyStateCard(
                                title = "本地尚未安装课程",
                                subtitle = "点击上方「检查远端更新」可浏览并按需下载远程仓库中的课程。",
                            )
                        }
                    } else {
                        items(items = localList, key = { "local_${it.id}" }) { brief ->
                            val accent = parseHexColor(brief.accentColor, colors.accent)
                            FlatCard(
                                modifier = Modifier.fillMaxWidth(),
                                backgroundColor = colors.canvas,
                                borderColor = colors.borderHairline,
                                contentPadding = PaddingValues(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(accent),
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
                                                text = brief.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = colors.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (brief.courseHash.isNotBlank()) {
                                                HashChip(text = shortHash(brief.courseHash))
                                            }
                                        }
                                        Text(
                                            text = "${brief.questionCount} 题 · ${brief.materialCount} 篇资料 · ${formatBytes(brief.diskBytes)}",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = colors.textSecondary,
                                        )
                                    }
                                    IconButton(onClick = { coursePendingDelete = brief }) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "删除本地课程",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Checked state: timestamp, source, quick select, filter pills
                    item(key = "check_meta") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "检查时间：${formatCheckedAt(lastCheckResult.checkedAt)}",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.textSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                StatusBadge(
                                    text = sourceDisplayName(lastCheckResult.source),
                                    containerColor = colors.subtle,
                                    contentColor = colors.textSecondary,
                                    borderColor = colors.borderHairline,
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val next = LinkedHashMap<String, Set<String>>()
                                        for (course in lastCheckResult.courses) {
                                            val picks = course.files
                                                .filter { it.downloadable && it.defaultSelected }
                                                .map { it.path }
                                                .toSet()
                                            if (picks.isNotEmpty()) next[course.id] = picks
                                        }
                                        selectedFiles = next
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, colors.accentBorder),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = colors.accentSoft,
                                        contentColor = colors.accent,
                                    ),
                                ) {
                                    Text(
                                        text = "一键勾选可更新与新课程",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                    )
                                }

                                if (selectionStats.fileCount > 0) {
                                    OutlinedButton(
                                        onClick = { selectedFiles = emptyMap() },
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, colors.borderStrong),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = colors.textSecondary,
                                        ),
                                    ) {
                                        Text(
                                            text = "清空选择",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val summary = lastCheckResult.summary
                                SYNC_FILTER_OPTIONS.forEach { (key, label) ->
                                    val count = when (key) {
                                        "all" -> lastCheckResult.courses.size
                                        "update_available" -> summary.updateAvailable
                                        "not_installed" -> summary.notInstalled
                                        "local_modified" -> summary.localModified
                                        "up_to_date" -> summary.upToDate
                                        else -> 0
                                    }
                                    FilterChipPill(
                                        label = "$label ($count)",
                                        selected = activeFilter == key,
                                        onClick = { activeFilter = key },
                                    )
                                }
                            }
                        }
                    }

                    if (filteredCourses.isEmpty()) {
                        item(key = "filtered_empty") {
                            EmptyStateCard(
                                title = "该筛选下暂无课程",
                                subtitle = "可切换至「全部」查看完整的远端与本地课程对比结果。",
                            )
                        }
                    } else {
                        items(items = filteredCourses, key = { "diff_${it.id}" }) { course ->
                            val courseSelected = selectedFiles[course.id].orEmpty()
                            val includeConflicts = course.id in conflictOptIn
                            val expanded = course.id in expandedCourses

                            CourseDiffCard(
                                course = course,
                                selectedPaths = courseSelected,
                                includeConflicts = includeConflicts,
                                expanded = expanded,
                                onToggleCourse = {
                                    val candidates = course.files
                                        .filter {
                                            it.downloadable && (it.status != "conflict" || includeConflicts)
                                        }
                                        .map { it.path }
                                        .toSet()
                                    if (candidates.isNotEmpty()) {
                                        val allChosen = candidates.all { it in courseSelected }
                                        selectedFiles = if (allChosen) {
                                            selectedFiles - course.id
                                        } else {
                                            selectedFiles + (course.id to candidates)
                                        }
                                    }
                                },
                                onToggleConflictOptIn = {
                                    val nowInclude = !includeConflicts
                                    conflictOptIn = if (nowInclude) {
                                        conflictOptIn + course.id
                                    } else {
                                        conflictOptIn - course.id
                                    }
                                    if (!nowInclude) {
                                        val conflictPaths = course.files
                                            .filter { it.status == "conflict" }
                                            .map { it.path }
                                            .toSet()
                                        val updated = courseSelected - conflictPaths
                                        selectedFiles = if (updated.isEmpty()) {
                                            selectedFiles - course.id
                                        } else {
                                            selectedFiles + (course.id to updated)
                                        }
                                    }
                                },
                                onToggleExpand = {
                                    expandedCourses = if (expanded) {
                                        expandedCourses - course.id
                                    } else {
                                        expandedCourses + course.id
                                    }
                                },
                                onToggleFile = { file ->
                                    if (file.downloadable) {
                                        val next = if (file.path in courseSelected) {
                                            courseSelected - file.path
                                        } else {
                                            courseSelected + file.path
                                        }
                                        selectedFiles = if (next.isEmpty()) {
                                            selectedFiles - course.id
                                        } else {
                                            selectedFiles + (course.id to next)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // Sticky Bottom Footer
            HorizontalDivider(thickness = 1.dp, color = colors.borderHairline)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = colors.surface,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (lastCheckResult != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "已选 ${selectionStats.courseCount} 门课程 · ${selectionStats.fileCount} 个文件 · 约 ${formatBytes(selectionStats.totalBytes)}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = if (selectionStats.fileCount > 0) colors.textPrimary else colors.textMuted,
                            )
                            if (selectionStats.conflictSelectedCount > 0) {
                                Text(
                                    text = "含 ${selectionStats.conflictSelectedCount} 个冲突文件，覆盖前会自动备份本地版本至 backups/",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.partial,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isApplying,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, colors.borderStrong),
                            contentPadding = PaddingValues(vertical = 11.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = colors.textPrimary,
                            ),
                        ) {
                            Text(
                                text = "暂不更新",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }

                        if (lastCheckResult != null) {
                            Button(
                                onClick = {
                                    if (!isApplying && selectionStats.fileCount > 0) {
                                        val selections = selectedFiles
                                            .filterValues { it.isNotEmpty() }
                                            .map { (cid, paths) ->
                                                SyncSelection(courseId = cid, files = paths.toList())
                                            }
                                        scope.launch {
                                            isApplying = true
                                            errorMessage = null
                                            statusNotice = null
                                            runCatching {
                                                syncClient.applySync(selections, createBackup = true)
                                            }.onSuccess { result ->
                                                selectedFiles = emptyMap()
                                                conflictOptIn = emptySet()
                                                onUpdateCheckResult(null)
                                                refreshLocalOverview()
                                                statusNotice = "已成功同步 ${result.updatedCourses.size} 门课程，共 ${result.totalFilesWritten} 个文件"
                                                onSynced(result)
                                            }.onFailure { e ->
                                                errorMessage = e.message ?: "同步所选文件失败"
                                            }
                                            isApplying = false
                                        }
                                    }
                                },
                                enabled = !isApplying && selectionStats.fileCount > 0,
                                modifier = Modifier.weight(1.3f),
                                shape = RoundedCornerShape(10.dp),
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                                contentPadding = PaddingValues(vertical = 11.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.accent,
                                    contentColor = colors.accentContrast,
                                    disabledContainerColor = colors.subtle,
                                    disabledContentColor = colors.textMuted,
                                ),
                            ) {
                                if (isApplying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.accent,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "同步中...",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudDownload,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "同步所选",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Delete Local Course Confirmation Dialog
    coursePendingDelete?.let { target ->
        var clearStudyRecords by remember(target.id) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { coursePendingDelete = null },
            containerColor = colors.surface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "删除本地课程「${target.name}」",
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
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFeatureSettings = "tnum",
                            ),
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
                            .clickable { clearStudyRecords = !clearStudyRecords }
                            .padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = clearStudyRecords,
                            onCheckedChange = { clearStudyRecords = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.wrong,
                                uncheckedColor = colors.borderStrong,
                                checkmarkColor = Color.White,
                            ),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "同时清除该课程的刷题与错题记录（默认不清除，重新下载后可无缝恢复进度）",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (clearStudyRecords) colors.wrong else colors.textSecondary,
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
                        onDeleteCourse(target.id, clearStudyRecords)
                        coursePendingDelete = null
                        refreshLocalOverview()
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

private data class SelectionStats(
    val courseCount: Int,
    val fileCount: Int,
    val totalBytes: Long,
    val conflictSelectedCount: Int,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseDiffCard(
    course: CourseDiff,
    selectedPaths: Set<String>,
    includeConflicts: Boolean,
    expanded: Boolean,
    onToggleCourse: () -> Unit,
    onToggleConflictOptIn: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleFile: (FileDiff) -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val courseAccent = parseHexColor(course.accentColor, colors.accent)
    val downloadableCandidates = remember(course.files, includeConflicts) {
        course.files.filter {
            it.downloadable && (it.status != "conflict" || includeConflicts)
        }
    }
    val hasDownloadable = course.files.any { it.downloadable }
    val courseChecked = downloadableCandidates.isNotEmpty() &&
        downloadableCandidates.all { it.path in selectedPaths }

    val (statusLabel, statusBg, statusFg, statusBorder) = when (course.status) {
        "not_installed" -> SyncQuad("新课程", colors.accentSoft, colors.accent, colors.accentBorder)
        "update_available" -> SyncQuad("有更新", colors.correctSoft, colors.correct, colors.correctBorder)
        "local_modified" -> SyncQuad("本地有修改", colors.partialSoft, colors.partial, colors.partialBorder)
        "up_to_date" -> SyncQuad("已最新 ✓", colors.subtle, colors.textSecondary, colors.borderHairline)
        else -> SyncQuad("仅本地", colors.subtle, colors.textMuted, colors.borderHairline)
    }

    val hashDiffText = when {
        course.localCourseHash.isNotBlank() && course.remoteCourseHash.isNotBlank() -> {
            if (course.localCourseHash == course.remoteCourseHash) {
                shortHash(course.localCourseHash)
            } else {
                "${shortHash(course.localCourseHash)} → ${shortHash(course.remoteCourseHash)}"
            }
        }
        course.remoteCourseHash.isNotBlank() -> shortHash(course.remoteCourseHash)
        course.localCourseHash.isNotBlank() -> shortHash(course.localCourseHash)
        else -> ""
    }

    val summary = course.diffSummary
    val metricsText = buildString {
        if (course.installed) {
            append("本地 ${course.localQuestionCount} 题 · ${course.localMaterialCount} 篇资料")
        }
        if (course.status != "local_only") {
            if (isNotEmpty()) append("  |  ")
            val remoteQ = course.remoteQuestionCount?.toString() ?: "?"
            append("远端 $remoteQ 题 · ${course.remoteMaterialCount} 篇资料")
        }
    }

    FlatCard(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = colors.canvas,
        borderColor = if (selectedPaths.isNotEmpty()) colors.accentBorder else colors.borderHairline,
        contentPadding = PaddingValues(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Checkbox(
                    checked = courseChecked,
                    enabled = downloadableCandidates.isNotEmpty(),
                    onCheckedChange = { onToggleCourse() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.accent,
                        uncheckedColor = colors.borderStrong,
                        checkmarkColor = colors.accentContrast,
                    ),
                )
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(courseAccent),
                )
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = course.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(
                    text = statusLabel,
                    containerColor = statusBg,
                    contentColor = statusFg,
                    borderColor = statusBorder,
                )
            }

            if (hashDiffText.isNotBlank() || metricsText.isNotBlank()) {
                Column(
                    modifier = Modifier.padding(start = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (hashDiffText.isNotBlank()) {
                        HashChip(text = hashDiffText)
                    }
                    if (metricsText.isNotBlank()) {
                        Text(
                            text = metricsText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = colors.textSecondary,
                        )
                    }
                }
            }

            // Diff chips + Conflict opt-in chip
            val hasDiffChips = summary.filesToAdd > 0 ||
                summary.filesToUpdate > 0 ||
                summary.filesConflict > 0 ||
                summary.questionsAdded > 0
            if (hasDiffChips) {
                FlowRow(
                    modifier = Modifier.padding(start = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (summary.filesToAdd > 0) {
                        StatusBadge(
                            text = "+${summary.filesToAdd} 新增",
                            containerColor = colors.accentSoft,
                            contentColor = colors.accent,
                            borderColor = colors.accentBorder,
                        )
                    }
                    if (summary.filesToUpdate > 0) {
                        StatusBadge(
                            text = "~${summary.filesToUpdate} 更新",
                            containerColor = colors.correctSoft,
                            contentColor = colors.correct,
                            borderColor = colors.correctBorder,
                        )
                    }
                    if (summary.filesConflict > 0) {
                        StatusBadge(
                            text = "⚠ ${summary.filesConflict} 冲突",
                            containerColor = colors.partialSoft,
                            contentColor = colors.partial,
                            borderColor = colors.partialBorder,
                        )
                    }
                    if (summary.questionsAdded > 0) {
                        StatusBadge(
                            text = "+${summary.questionsAdded} 题",
                            containerColor = colors.correctSoft,
                            contentColor = colors.correct,
                            borderColor = colors.correctBorder,
                        )
                    }
                    if (summary.filesConflict > 0) {
                        Surface(
                            onClick = onToggleConflictOptIn,
                            shape = RoundedCornerShape(999.dp),
                            color = if (includeConflicts) colors.partialSoft else colors.surface,
                            border = BorderStroke(
                                1.dp,
                                if (includeConflicts) colors.partialBorder else colors.borderStrong,
                            ),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Text(
                                text = if (includeConflicts) "✓ 含冲突覆盖" else "含冲突覆盖",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = if (includeConflicts) colors.partial else colors.textSecondary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Expandable file hash details
            if (course.files.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleExpand)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "查看文件哈希明细 (${course.files.size})",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (hasDownloadable || expanded) colors.accent else colors.textSecondary,
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }

                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    val configAndMaterials = remember(course.files) {
                        course.files.filter { it.kind != "questions" }
                    }
                    val packGroups = remember(course.files) {
                        val map = LinkedHashMap<String, MutableList<FileDiff>>()
                        for (k in PACK_TYPE_GROUP_ORDER) map[k] = mutableListOf()
                        course.files.filter { it.kind == "questions" }.forEach { f ->
                            val rawKey = f.primaryType.ifBlank { f.typeFolder }.ifBlank { "mixed" }
                            val key = if (rawKey in PACK_TYPE_GROUP_ORDER) rawKey else "other"
                            map.getOrPut(key) { mutableListOf() }.add(f)
                        }
                        map.filterValues { it.isNotEmpty() }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (configAndMaterials.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "课程配置与复习资料",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 6.dp),
                                )
                                configAndMaterials.forEach { file ->
                                    FileDiffRow(
                                        file = file,
                                        isPack = false,
                                        checked = file.path in selectedPaths,
                                        onToggle = { onToggleFile(file) },
                                    )
                                }
                            }
                        }

                        if (packGroups.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "题单文件（按题型分组）",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(horizontal = 6.dp),
                                )
                                packGroups.forEach { (groupKey, files) ->
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "${packTypeGroupLabel(groupKey)} (${files.size})",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = colors.textMuted,
                                            modifier = Modifier.padding(horizontal = 8.dp),
                                        )
                                        files.forEach { file ->
                                            FileDiffRow(
                                                file = file,
                                                isPack = true,
                                                checked = file.path in selectedPaths,
                                                onToggle = { onToggleFile(file) },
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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileDiffRow(
    file: FileDiff,
    isPack: Boolean,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val colors = StudyFlowTheme.colors
    val (badgeText, badgeBg, badgeFg, badgeBorder) = when (file.status) {
        "new" -> SyncQuad("新增", colors.accentSoft, colors.accent, colors.accentBorder)
        "remote_updated" -> SyncQuad("更新", colors.correctSoft, colors.correct, colors.correctBorder)
        "conflict" -> SyncQuad("冲突", colors.partialSoft, colors.partial, colors.partialBorder)
        "unchanged" -> SyncQuad("未变", colors.subtle, colors.textMuted, colors.borderHairline)
        else -> SyncQuad("本地", colors.subtle, colors.textMuted, colors.borderHairline)
    }

    val hashText = when {
        file.localSha256.isNotBlank() && file.remoteSha256.isNotBlank() -> {
            if (file.localSha256 == file.remoteSha256) {
                shortHash(file.localSha256)
            } else {
                "${shortHash(file.localSha256)} → ${shortHash(file.remoteSha256)}"
            }
        }
        file.remoteSha256.isNotBlank() -> shortHash(file.remoteSha256)
        file.localSha256.isNotBlank() -> shortHash(file.localSha256)
        else -> ""
    }

    val displaySize = if (file.remoteSize > 0L) file.remoteSize else file.size

    Surface(
        onClick = onToggle,
        enabled = file.downloadable,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = if (checked) colors.accentSoft else colors.surface,
        border = BorderStroke(
            1.dp,
            if (checked) colors.accentBorder else colors.borderHairline,
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Checkbox(
                checked = checked,
                enabled = file.downloadable,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = if (file.status == "conflict") colors.partial else colors.accent,
                    uncheckedColor = colors.borderStrong,
                    checkmarkColor = Color.White,
                ),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isPack) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = file.title.ifBlank { file.path.substringAfterLast('/') },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        StatusBadge(
                            text = badgeText,
                            containerColor = badgeBg,
                            contentColor = badgeFg,
                            borderColor = badgeBorder,
                        )
                    }
                    Text(
                        text = file.path,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                        ),
                        color = colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (file.questionCount != null) {
                            StatusBadge(
                                text = "${file.questionCount} 题",
                                containerColor = colors.subtle,
                                contentColor = colors.textSecondary,
                                borderColor = colors.borderHairline,
                            )
                        }
                        if (file.difficulty.isNotBlank()) {
                            DifficultyBadge(difficulty = file.difficulty)
                        }
                    }
                    if (file.focus.isNotBlank()) {
                        Text(
                            text = file.focus,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = file.path,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                            ),
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        StatusBadge(
                            text = badgeText,
                            containerColor = badgeBg,
                            contentColor = badgeFg,
                            borderColor = badgeBorder,
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (hashText.isNotBlank()) {
                        HashChip(text = hashText)
                    }
                    Text(
                        text = formatBytes(displaySize),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = colors.textMuted,
                    )
                }

                if (file.status == "conflict") {
                    Text(
                        text = "覆盖前自动备份本地版本到 backups/",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.partial,
                    )
                } else if (file.status == "local_only" && isPack) {
                    Text(
                        text = "自建本地题单 · 同步时自动保留，不冲突",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun HashChip(text: String) {
    val colors = StudyFlowTheme.colors
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = colors.subtle,
        border = BorderStroke(1.dp, colors.borderHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
            ),
            color = colors.textMuted,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private data class SyncQuad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)
