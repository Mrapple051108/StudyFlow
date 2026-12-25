package com.studyflow.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.core.model.DailyTrendPoint
import com.studyflow.core.model.HeatmapCell
import com.studyflow.core.model.ReportWrongKp
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.min

private val DonutPalette = listOf(
    Color(0xFF2563EB),
    Color(0xFFEF4444),
    Color(0xFFF59E0B),
    Color(0xFF10B981),
    Color(0xFF8B5CF6),
    Color(0xFFEC4899),
    Color(0xFF06B6D4),
    Color(0xFF64748B),
)

private data class HeatmapWeekColumn(
    val cells: List<HeatmapCell?>,
    val monthLabel: String? = null,
)

private fun parseIsoDate(raw: String): LocalDate? =
    runCatching { LocalDate.parse(raw.trim().take(10)) }.getOrNull()

private fun buildHeatmapWeeks(cells: List<HeatmapCell>): List<HeatmapWeekColumn> {
    if (cells.isEmpty()) return emptyList()
    val sorted = cells.sortedBy { it.date }

    val parsed = sorted.map { cell -> cell to parseIsoDate(cell.date) }
    val allDatesValid = parsed.all { it.second != null }

    val rawColumns: List<List<HeatmapCell?>> = if (allDatesValid) {
        val firstDate = parsed.first().second!!
        val lastDate = parsed.last().second!!
        val firstWeekday = sorted.first().weekday.coerceIn(0, 6)
        val gridStart = firstDate.minusDays(firstWeekday.toLong())
        val totalDays = ChronoUnit.DAYS.between(gridStart, lastDate).toInt().coerceAtLeast(0)
        val weekCount = (totalDays / 7) + 1
        val grid = Array(weekCount) { arrayOfNulls<HeatmapCell>(7) }
        for ((cell, date) in parsed) {
            val offset = ChronoUnit.DAYS.between(gridStart, date!!).toInt()
            val col = offset / 7
            val row = offset % 7
            if (col in 0 until weekCount && row in 0..6) {
                grid[col][row] = cell
            }
        }
        grid.map { it.toList() }
    } else {
        val cols = mutableListOf<Array<HeatmapCell?>>()
        var current = arrayOfNulls<HeatmapCell>(7)
        var lastRow = -1
        for (cell in sorted) {
            val row = cell.weekday.coerceIn(0, 6)
            if (lastRow != -1 && row <= lastRow) {
                cols.add(current)
                current = arrayOfNulls(7)
            }
            current[row] = cell
            lastRow = row
        }
        cols.add(current)
        cols.map { it.toList() }
    }

    var lastMonth: Int? = null
    var lastLabelCol = -10
    return rawColumns.mapIndexed { colIdx, column ->
        val datesInCol = column.mapNotNull { it?.date?.let(::parseIsoDate) }
        val firstOfMonth = datesInCol.firstOrNull { it.dayOfMonth == 1 }
        val representativeMonth = firstOfMonth?.monthValue ?: datesInCol.firstOrNull()?.monthValue
        val showLabel = when {
            representativeMonth == null -> false
            firstOfMonth != null && (colIdx - lastLabelCol >= 2) -> true
            colIdx == 0 && (datesInCol.firstOrNull()?.dayOfMonth ?: 1) <= 22 -> true
            lastMonth != null && representativeMonth != lastMonth && (colIdx - lastLabelCol >= 3) -> true
            else -> false
        }
        val label = if (showLabel) {
            lastLabelCol = colIdx
            "${representativeMonth}月"
        } else {
            null
        }
        if (datesInCol.isNotEmpty()) {
            lastMonth = datesInCol.last().monthValue
        }
        HeatmapWeekColumn(cells = column, monthLabel = label)
    }
}

/**
 * Compact 10-week (up to 70 days) activity heatmap aligned by weekday (0=Mon..6=Sun).
 */
@Composable
fun MiniHeatmapCanvas(
    cells: List<HeatmapCell>,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val recentCells = remember(cells) {
        cells.sortedBy { it.date }.takeLast(70)
    }
    val weeks = remember(recentCells) { buildHeatmapWeeks(recentCells) }

    Canvas(
        modifier = modifier
            .height(78.dp)
            .semantics { contentDescription = "近期学习热力图，共 ${recentCells.size} 天" },
    ) {
        if (weeks.isEmpty()) return@Canvas
        val gap = 3.dp.toPx()
        val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        val rows = 7
        val cols = weeks.size

        val maxCellH = ((size.height - gap * (rows - 1)) / rows).coerceAtLeast(2f)
        val maxCellW = ((size.width - gap * (cols - 1)) / cols).coerceAtLeast(2f)
        val cellSize = min(maxCellH, maxCellW)
        val gridW = cols * cellSize + (cols - 1) * gap
        val gridH = rows * cellSize + (rows - 1) * gap
        val startX = (size.width - gridW).coerceAtLeast(0f)
        val startY = ((size.height - gridH) / 2f).coerceAtLeast(0f)
        val borderStroke = Stroke(width = 0.5.dp.toPx())

        weeks.forEachIndexed { colIdx, week ->
            val x = startX + colIdx * (cellSize + gap)
            week.cells.forEachIndexed { rowIdx, cell ->
                if (cell == null) return@forEachIndexed
                val y = startY + rowIdx * (cellSize + gap)
                val level = cell.level.coerceIn(0, colors.heatGreen.lastIndex)
                drawRoundRect(
                    color = colors.heatGreen[level],
                    topLeft = Offset(x, y),
                    size = Size(cellSize, cellSize),
                    cornerRadius = radius,
                )
                drawRoundRect(
                    color = colors.heatBorder,
                    topLeft = Offset(x, y),
                    size = Size(cellSize, cellSize),
                    cornerRadius = radius,
                    style = borderStroke,
                )
            }
        }
    }
}

/**
 * Full horizontally scrollable GitHub-style heatmap rendered on a single [Canvas]
 * with pinned weekday labels, month change headers, a single shared color-mode transition,
 * and O(1) tap hit-testing.
 */
@Composable
fun FullHeatmapCanvas(
    cells: List<HeatmapCell>,
    isAccuracyMode: Boolean,
    selectedDate: String?,
    onSelectCell: (HeatmapCell) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val weeks = remember(cells) { buildHeatmapWeeks(cells) }
    val scrollState = rememberScrollState()

    LaunchedEffect(weeks.size) {
        if (weeks.isNotEmpty()) {
            withFrameNanos { }
            scrollState.scrollTo(scrollState.maxValue)
        }
    }

    if (weeks.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(100.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "暂无热力图数据",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
        }
        return
    }

    val cellSize = 13.dp
    val gap = 3.dp
    val step = cellSize + gap
    val monthHeaderHeight = 18.dp
    val weekdayLabels = mapOf(0 to "一", 2 to "三", 4 to "五")

    val modeT by animateFloatAsState(
        targetValue = if (isAccuracyMode) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "heatmapModeT",
    )

    val textMeasurer = rememberTextMeasurer()
    val monthLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 10.sp,
        color = colors.textMuted,
    )
    val measuredMonthLabels = remember(weeks, monthLabelStyle, textMeasurer) {
        weeks.mapIndexedNotNull { colIdx, week ->
            week.monthLabel?.let { label ->
                colIdx to textMeasurer.measure(text = label, style = monthLabelStyle, softWrap = false, maxLines = 1)
            }
        }
    }

    val density = LocalDensity.current
    val cellPx = with(density) { cellSize.toPx() }
    val stepPx = with(density) { step.toPx() }
    val topOffsetPx = with(density) { monthHeaderHeight.toPx() }
    val gapPx = with(density) { gap.toPx() }
    val radius = with(density) { CornerRadius(3.dp.toPx(), 3.dp.toPx()) }
    val normalBorderStroke = with(density) { Stroke(width = 0.5.dp.toPx()) }
    val selectedBorderStroke = with(density) { Stroke(width = 1.5.dp.toPx()) }

    val gridWidthDp = step * weeks.size - gap
    val extraTrailingDp = with(density) {
        val lastRightPx = measuredMonthLabels.maxOfOrNull { (colIdx, layout) ->
            colIdx * stepPx + layout.size.width
        } ?: 0f
        ((lastRightPx - gridWidthDp.toPx()).coerceAtLeast(0f)).toDp()
    }
    val canvasWidth = gridWidthDp + extraTrailingDp
    val canvasHeight = monthHeaderHeight + cellSize * 7 + gap * 6

    Row(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Spacer(modifier = Modifier.height(monthHeaderHeight - gap))
            for (row in 0..6) {
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(cellSize),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    weekdayLabels[row]?.let { label ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = colors.textMuted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scrollState),
        ) {
            Canvas(
                modifier = Modifier
                    .width(canvasWidth)
                    .height(canvasHeight)
                    .semantics { contentDescription = "学习热力图，共 ${cells.size} 天" }
                    .pointerInput(weeks, stepPx, cellPx, topOffsetPx) {
                        detectTapGestures { offset ->
                            val localY = offset.y - topOffsetPx
                            if (offset.x < 0f || localY < 0f) return@detectTapGestures
                            val col = (offset.x / stepPx).toInt()
                            val row = (localY / stepPx).toInt()
                            val inCellX = offset.x - col * stepPx
                            val inCellY = localY - row * stepPx
                            if (col in weeks.indices && row in 0..6 && inCellX <= cellPx && inCellY <= cellPx) {
                                weeks[col].cells[row]?.let(onSelectCell)
                            }
                        }
                    },
            ) {
                val monthStripBottom = topOffsetPx - gapPx
                for ((colIdx, measured) in measuredMonthLabels) {
                    val labelX = colIdx * stepPx
                    val labelY = (monthStripBottom - measured.size.height).coerceAtLeast(0f)
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(labelX, labelY),
                    )
                }

                val cellSizeObj = Size(cellPx, cellPx)
                val greenMaxIdx = colors.heatGreen.lastIndex
                val blueMaxIdx = colors.heatBlue.lastIndex

                weeks.forEachIndexed { colIdx, week ->
                    val x = colIdx * stepPx
                    week.cells.forEachIndexed { rowIdx, cell ->
                        if (cell == null) return@forEachIndexed
                        val y = topOffsetPx + rowIdx * stepPx
                        val topLeft = Offset(x, y)
                        val greenColor = colors.heatGreen[cell.level.coerceIn(0, greenMaxIdx)]
                        val blueColor = colors.heatBlue[cell.accuracyLevel.coerceIn(0, blueMaxIdx)]
                        val fillColor = lerp(greenColor, blueColor, modeT)
                        drawRoundRect(
                            color = fillColor,
                            topLeft = topLeft,
                            size = cellSizeObj,
                            cornerRadius = radius,
                        )
                        val isSelected = selectedDate != null && cell.date == selectedDate
                        drawRoundRect(
                            color = if (isSelected) colors.accent else colors.heatBorder,
                            topLeft = topLeft,
                            size = cellSizeObj,
                            cornerRadius = radius,
                            style = if (isSelected) selectedBorderStroke else normalBorderStroke,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact legend accompanying [FullHeatmapCanvas] and [MiniHeatmapCanvas].
 */
@Composable
fun HeatmapLegend(
    isAccuracyMode: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val palette = if (isAccuracyMode) colors.heatBlue else colors.heatGreen
    val lowLabel = if (isAccuracyMode) "低" else "少"
    val highLabel = if (isAccuracyMode) "高" else "多"

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = lowLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = colors.textMuted,
        )
        palette.forEach { swatch ->
            val animatedSwatch by animateColorAsState(
                targetValue = swatch,
                animationSpec = tween(durationMillis = 220),
                label = "legendSwatch",
            )
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(animatedSwatch)
                    .border(0.5.dp, colors.heatBorder, RoundedCornerShape(2.dp)),
            )
        }
        Text(
            text = highLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = colors.textMuted,
        )
    }
}

/**
 * Animated donut chart visualizing wrong-knowledge distribution paired with a clickable legend.
 */
@Composable
fun WrongKnowledgeDonutChart(
    items: List<ReportWrongKp>,
    onClickKp: (ReportWrongKp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    if (items.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "暂无错题知识点分布",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
        }
        return
    }

    val totalErrors = remember(items) { items.sumOf { it.errorCount }.coerceAtLeast(1) }
    var started by remember(items) { mutableStateOf(false) }
    LaunchedEffect(items) { started = true }
    val sweepProgress by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "donutSweep",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier.size(152.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(152.dp)) {
                val strokeWidth = 20.dp.toPx()
                val inset = strokeWidth / 2f
                val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                val topLeft = Offset(inset, inset)
                val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Butt)

                drawArc(
                    color = colors.subtle,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke,
                )

                val gapAngle = if (items.size > 1) 1.8f else 0f
                var startAngle = -90f
                val maxSweepTotal = 360f * sweepProgress
                var drawnTotal = 0f

                items.forEachIndexed { idx, item ->
                    if (drawnTotal >= maxSweepTotal) return@forEachIndexed
                    val rawSlice = (item.errorCount.toFloat() / totalErrors.toFloat()) * 360f
                    val available = maxSweepTotal - drawnTotal
                    val effectiveSweep = (min(rawSlice, available) - gapAngle).coerceAtLeast(0.5f)
                    if (rawSlice > 0f) {
                        drawArc(
                            color = DonutPalette[idx % DonutPalette.size],
                            startAngle = startAngle,
                            sweepAngle = effectiveSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke,
                        )
                    }
                    startAngle += rawSlice
                    drawnTotal += rawSlice
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = totalErrors.toString(),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Bold,
                    ),
                    color = colors.textPrimary,
                )
                Text(
                    text = "错题人次",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items.forEachIndexed { idx, item ->
                val dotColor = DonutPalette[idx % DonutPalette.size]
                val pctText = if (item.sharePct % 1.0 == 0.0) {
                    "${item.sharePct.toInt()}%"
                } else {
                    String.format(Locale.US, "%.1f%%", item.sharePct)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onClickKp(item) }
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${item.errorCount} 次",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.textSecondary,
                    )
                    Text(
                        text = pctText,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = colors.textMuted,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * 14-day bar chart with rounded-top pill bars, dashed daily goal line, and non-overlapping MM-DD labels.
 */
@Composable
fun RecentTrendBarChart(
    points: List<DailyTrendPoint>,
    dailyGoal: Int,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    if (points.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(140.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "暂无近期趋势数据",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
        }
        return
    }

    val textMeasurer = rememberTextMeasurer()
    var started by remember(points) { mutableStateOf(false) }
    LaunchedEffect(points) { started = true }
    val heightFactor by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "barGrowth",
    )

    val labelStyle = TextStyle(
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        color = colors.textMuted,
        fontFeatureSettings = "tnum",
    )
    val goalLabelStyle = TextStyle(
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        color = colors.accent,
        fontFeatureSettings = "tnum",
    )

    val labelIndices = remember(points.size) {
        val count = points.size
        if (count <= 5) {
            (0 until count).toSet()
        } else {
            val step = if (count >= 12) 3 else 2
            buildSet {
                var idx = count - 1
                while (idx >= 0) {
                    add(idx)
                    idx -= step
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(148.dp)
            .semantics { contentDescription = "近 ${points.size} 天刷题趋势图，每日目标 $dailyGoal 题" },
    ) {
        val topPadding = 16.dp.toPx()
        val bottomLabelHeight = 22.dp.toPx()
        val chartBottom = size.height - bottomLabelHeight
        val chartHeight = (chartBottom - topPadding).coerceAtLeast(16f)

        val rawMax = maxOf(dailyGoal, points.maxOf { it.questions }, 1)
        val yMax = ceil(rawMax * 1.15f).coerceAtLeast(1f)

        // Baseline
        drawLine(
            color = colors.borderHairline,
            start = Offset(0f, chartBottom),
            end = Offset(size.width, chartBottom),
            strokeWidth = 1.dp.toPx(),
        )

        // Bars
        val count = points.size
        val slotW = size.width / count.toFloat()
        val barW = (slotW * 0.56f).coerceIn(4.dp.toPx(), 18.dp.toPx())
        val topRadius = CornerRadius(min(barW / 2f, 5.dp.toPx()), min(barW / 2f, 5.dp.toPx()))
        val path = Path()

        points.forEachIndexed { idx, point ->
            val centerX = slotW * idx + slotW / 2f
            val left = centerX - barW / 2f
            if (point.questions > 0) {
                val ratio = (point.questions / yMax).coerceIn(0f, 1f) * heightFactor
                val barH = (chartHeight * ratio).coerceAtLeast(2.dp.toPx())
                val top = chartBottom - barH
                val barColor = if (dailyGoal > 0 && point.questions >= dailyGoal) {
                    colors.accent
                } else {
                    colors.accent.copy(alpha = 0.45f)
                }

                path.reset()
                path.addRoundRect(
                    RoundRect(
                        rect = Rect(left, top, left + barW, chartBottom),
                        topLeft = topRadius,
                        topRight = topRadius,
                        bottomLeft = CornerRadius.Zero,
                        bottomRight = CornerRadius.Zero,
                    ),
                )
                drawPath(path = path, color = barColor)
            } else {
                // Subtle empty marker on baseline
                drawRoundRect(
                    color = colors.subtle,
                    topLeft = Offset(left, chartBottom - 2.dp.toPx()),
                    size = Size(barW, 2.dp.toPx()),
                    cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx()),
                )
            }

            if (idx in labelIndices) {
                val mmdd = point.label.ifBlank { point.date.takeLast(5) }
                val measured = textMeasurer.measure(mmdd, style = labelStyle)
                val labelX = (centerX - measured.size.width / 2f)
                    .coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(labelX, chartBottom + 6.dp.toPx()),
                )
            }
        }

        // Dashed daily goal line
        if (dailyGoal > 0) {
            val goalY = chartBottom - (dailyGoal / yMax).coerceIn(0f, 1f) * chartHeight
            drawLine(
                color = colors.accent.copy(alpha = 0.65f),
                start = Offset(0f, goalY),
                end = Offset(size.width, goalY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
            )
            val goalMeasured = textMeasurer.measure("目标 $dailyGoal", style = goalLabelStyle)
            val goalLabelY = (goalY - goalMeasured.size.height - 2.dp.toPx()).coerceAtLeast(0f)
            drawText(
                textLayoutResult = goalMeasured,
                topLeft = Offset(
                    x = (size.width - goalMeasured.size.width).coerceAtLeast(0f),
                    y = goalLabelY,
                ),
            )
        }
    }
}

/**
 * Animated circular score ring colored semantically (>=80 green, >=60 amber, <60 red).
 */
@Composable
fun ScoreRingCanvas(
    percentage: Float,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    val clamped = percentage.coerceIn(0f, 100f)
    val ringColor by animateColorAsState(
        targetValue = when {
            clamped >= 80f -> colors.correct
            clamped >= 60f -> colors.partial
            else -> colors.wrong
        },
        animationSpec = tween(durationMillis = 300),
        label = "scoreRingColor",
    )

    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val animatedPct by animateFloatAsState(
        targetValue = if (started) clamped else 0f,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "scoreRingSweep",
    )

    Box(
        modifier = modifier
            .size(104.dp)
            .semantics { contentDescription = "得分率 ${clamped.toInt()}%" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(104.dp)) {
            val strokeWidth = 9.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val topLeft = Offset(inset, inset)
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

            drawArc(
                color = colors.subtle,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke,
            )

            if (animatedPct > 0f) {
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = (animatedPct / 100f) * 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke,
                )
            }
        }

        Text(
            text = "${clamped.toInt()}%",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = colors.textPrimary,
        )
    }
}
