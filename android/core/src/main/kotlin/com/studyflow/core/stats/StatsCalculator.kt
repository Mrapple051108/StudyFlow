package com.studyflow.core.stats

import com.studyflow.core.hash.HashUtils
import com.studyflow.core.model.AchievementGroup
import com.studyflow.core.model.AchievementGroups
import com.studyflow.core.model.AchievementItem
import com.studyflow.core.model.ActivityOverview
import com.studyflow.core.model.Course
import com.studyflow.core.model.CourseOverviewStat
import com.studyflow.core.model.CourseReport
import com.studyflow.core.model.DailyTrendPoint
import com.studyflow.core.model.HeatmapCell
import com.studyflow.core.model.HeatmapCourseSlice
import com.studyflow.core.model.ModuleOverviewStat
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.QuizTypeLabels
import com.studyflow.core.model.ReadingProgressRecord
import com.studyflow.core.model.ReportModuleBreakdown
import com.studyflow.core.model.ReportQuestionItem
import com.studyflow.core.model.ReportTypeBreakdown
import com.studyflow.core.model.ReportWrongKp
import com.studyflow.core.model.SessionAnswerRecord
import com.studyflow.core.model.SessionRecord
import com.studyflow.core.model.XpLevelInfo
import com.studyflow.core.quiz.QuizEngine
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.WeekFields
import kotlin.math.min
import kotlin.math.round

object StatsCalculator {

    private val XP_TIERS: List<Pair<Int, String>> = listOf(
        0 to "初学启程",
        100 to "稳步进阶",
        250 to "自律笃行",
        450 to "题海精进",
        700 to "融会贯通",
        1000 to "学科大师"
    )

    private fun round1(value: Double): Double = round(value * 10.0) / 10.0
    private fun round2(value: Double): Double = round(value * 100.0) / 100.0

    fun heatLevel(sessions: Int, questions: Int): Int = when {
        sessions <= 0 && questions <= 0 -> 0
        sessions <= 1 -> 1
        sessions == 2 -> 2
        sessions == 3 -> 3
        else -> 4
    }

    fun accuracyLevel(accuracyPct: Double, questions: Int): Int = when {
        questions <= 0 -> 0
        accuracyPct < 50.0 -> 1
        accuracyPct < 70.0 -> 2
        accuracyPct < 85.0 -> 3
        else -> 4
    }

    fun parseIsoToZoned(ts: String?, zone: ZoneId): ZonedDateTime? {
        if (ts.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(ts).atZoneSameInstant(zone)
        } catch (_: Exception) {
            try {
                ZonedDateTime.parse(ts).withZoneSameInstant(zone)
            } catch (_: Exception) {
                try {
                    LocalDateTime.parse(ts).atZone(ZoneId.of("UTC")).withZoneSameInstant(zone)
                } catch (_: Exception) {
                    try {
                        LocalDate.parse(ts).atStartOfDay(zone)
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        }
    }

    fun computeLevelInfo(totalXp: Int): XpLevelInfo {
        var level = 1
        var title = XP_TIERS.first().second
        var curFloor = 0
        var nextCap = XP_TIERS[1].first
        for (idx in XP_TIERS.indices) {
            val (xpReq, tName) = XP_TIERS[idx]
            if (totalXp >= xpReq) {
                level = idx + 1
                title = tName
                curFloor = xpReq
                nextCap = if (idx + 1 < XP_TIERS.size) XP_TIERS[idx + 1].first else xpReq + 500
            }
        }
        val span = maxOf(1, nextCap - curFloor)
        val curInLevel = maxOf(0, totalXp - curFloor)
        return XpLevelInfo(
            totalXp = totalXp,
            level = level,
            title = title,
            currentLevelXp = curInLevel,
            nextLevelXp = span,
            progressPct = min(100, round((curInLevel.toDouble() / span) * 100.0).toInt())
        )
    }

    data class PeriodKeys(
        val dailyKey: String,
        val weeklyKey: String,
        val secondsDaily: Long,
        val secondsWeekly: Long
    )

    fun periodKeys(nowLocal: ZonedDateTime): PeriodKeys {
        val today = nowLocal.toLocalDate()
        val dailyKey = today.toString()
        val weekFields = WeekFields.ISO
        val isoYear = today.get(weekFields.weekBasedYear())
        val isoWeek = today.get(weekFields.weekOfWeekBasedYear())
        val weeklyKey = "%04d-W%02d".format(isoYear, isoWeek)

        val nextMidnight = today.plusDays(1).atStartOfDay(nowLocal.zone)
        val secsDaily = maxOf(60L, Duration.between(nowLocal, nextMidnight).seconds)

        val daysToMonday = 7L - (today.dayOfWeek.value - 1)
        val nextMonday = today.plusDays(daysToMonday).atStartOfDay(nowLocal.zone)
        val secsWeekly = maxOf(60L, Duration.between(nowLocal, nextMonday).seconds)
        return PeriodKeys(dailyKey, weeklyKey, secsDaily, secsWeekly)
    }

    fun selectRotated(
        pool: List<AchievementItem>,
        seedStr: String,
        rotation: Int,
        count: Int = 4
    ): List<AchievementItem> {
        if (pool.size <= count) return pool
        val order = pool.indices.sortedBy { i ->
            HashUtils.sha256Hex("$seedStr|${pool[i].id}")
        }
        val shift = ((rotation * 2) % pool.size + pool.size) % pool.size
        val rotated = order.subList(shift, order.size) + order.subList(0, shift)
        return rotated.take(count).map { pool[it] }
    }

    private fun makeBadge(
        id: String,
        title: String,
        desc: String,
        icon: String,
        prog: Int,
        target: Int,
        unlocked: Boolean,
        xp: Int,
        category: String,
        unit: String = ""
    ): AchievementItem = AchievementItem(
        id = id,
        category = category,
        title = title,
        desc = desc,
        icon = icon,
        xp = xp,
        unit = unit,
        unlocked = unlocked,
        progress = min(prog, target),
        target = target,
        progressPct = if (target > 0) min(100, round((prog.toDouble() / target) * 100.0).toInt()) else 0
    )

    private class DailyAgg(
        var sessions: Int = 0,
        var questions: Int = 0,
        var earned: Double = 0.0,
        val courses: MutableMap<String, Int> = mutableMapOf()
    )

    fun computeActivityOverview(
        courses: List<Course>,
        sessions: List<SessionRecord>,
        answers: List<SessionAnswerRecord>,
        stats: List<QuestionStatRecord>,
        readingProgress: List<ReadingProgressRecord> = emptyList(),
        dailyGoal: Int = 20,
        dailyRotation: Int = 0,
        weeklyRotation: Int = 0,
        targetYear: Int? = null,
        now: ZonedDateTime = ZonedDateTime.now()
    ): ActivityOverview {
        val zone = now.zone
        val today = now.toLocalDate()
        val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val pKeys = periodKeys(now)

        val courseNameMap = courses.associate { it.id to it.metadata.name }
        val courseQMap = courses.associate { it.id to it.questions }
        val sessionCourseMap = sessions.associate { it.sessionId to it.courseId }

        val daily = mutableMapOf<LocalDate, DailyAgg>()
        var completedSessions = 0
        var perfectSessions = 0
        var todayHighAccSessions = 0
        var todayPerfectSessions = 0
        var weekSessions = 0
        var totalDurationSec = 0
        val courseCompletedSessions = mutableMapOf<String, Int>()
        val courseLastDate = mutableMapOf<String, LocalDate>()
        val yearsSeen = mutableSetOf(today.year)

        for (s in sessions) {
            if (s.status != "completed") continue
            completedSessions++
            courseCompletedSessions[s.courseId] = (courseCompletedSessions[s.courseId] ?: 0) + 1
            totalDurationSec += s.durationSec
            val isPerf = s.totalQuestions >= 5 && s.maxScore > 0.0 && s.earnedScore >= s.maxScore
            val isHigh = s.totalQuestions >= 5 && s.maxScore > 0.0 && (s.earnedScore / s.maxScore) >= 0.8
            if (isPerf) perfectSessions++

            val d = parseIsoToZoned(s.completedAt ?: s.startedAt, zone)?.toLocalDate()
            if (d != null) {
                yearsSeen.add(d.year)
                val agg = daily.getOrPut(d) { DailyAgg() }
                agg.sessions++
                if (d == today) {
                    if (isPerf) todayPerfectSessions++
                    if (isHigh) todayHighAccSessions++
                }
                if (!d.isBefore(weekStart) && !d.isAfter(today)) {
                    weekSessions++
                }
                val prev = courseLastDate[s.courseId]
                if (prev == null || d.isAfter(prev)) {
                    courseLastDate[s.courseId] = d
                }
            }
        }

        var totalAnswered = 0
        var totalEarned = 0.0
        var todayCorrectCount = 0
        var todaySubjectiveCount = 0
        var weekQuestions = 0
        var weekEarned = 0.0
        val weekModules = mutableSetOf<String>()

        for (a in answers) {
            val cid = sessionCourseMap[a.sessionId] ?: continue
            totalAnswered++
            totalEarned += a.earnedScore

            val d = parseIsoToZoned(a.answeredAt, zone)?.toLocalDate()
            if (d != null) {
                yearsSeen.add(d.year)
                val agg = daily.getOrPut(d) { DailyAgg() }
                agg.questions++
                agg.earned += a.earnedScore
                agg.courses[cid] = (agg.courses[cid] ?: 0) + 1
                if (d == today) {
                    if (a.isCorrect >= 1.0) todayCorrectCount++
                    if (a.qType in QuizTypeLabels.SUBJECTIVE_TYPES) todaySubjectiveCount++
                }
                if (!d.isBefore(weekStart) && !d.isAfter(today)) {
                    weekQuestions++
                    weekEarned += a.earnedScore
                    val qMeta = courseQMap[cid]?.get(a.qHash)
                    if (qMeta != null) {
                        weekModules.add("$cid:${qMeta.module}")
                    }
                }
                val prev = courseLastDate[cid]
                if (prev == null || d.isAfter(prev)) {
                    courseLastDate[cid] = d
                }
            }
        }

        val todayMaterialsRead = readingProgress.count { rp ->
            rp.scrollRatio > 0.01 &&
                parseIsoToZoned(rp.updatedAt, zone)?.toLocalDate() == today
        }
        val weekActiveDays = daily.entries.count { (d, agg) ->
            !d.isBefore(weekStart) && !d.isAfter(today) && (agg.questions > 0 || agg.sessions > 0)
        }
        val weekAccuracy = if (weekQuestions > 0) round1((weekEarned / weekQuestions) * 100.0) else 0.0

        val activeDates = daily.entries
            .filter { (_, agg) -> agg.questions > 0 || agg.sessions > 0 }
            .map { it.key }
            .sorted()
        val activeSet = activeDates.toSet()

        var currentStreak = 0
        var cursor = if (today in activeSet) today else today.minusDays(1)
        while (cursor in activeSet) {
            currentStreak++
            cursor = cursor.minusDays(1)
        }

        var longestStreak = 0
        var run = 0
        var prevD: LocalDate? = null
        for (d in activeDates) {
            run = if (prevD != null && d == prevD.plusDays(1)) run + 1 else 1
            if (run > longestStreak) longestStreak = run
            prevD = d
        }

        val maxDailyQuestions = daily.values.maxOfOrNull { it.questions } ?: 0
        val todayInfo = daily[today]
        val todayQuestions = todayInfo?.questions ?: 0
        val todaySessions = todayInfo?.sessions ?: 0
        val todayAccuracy = if (todayQuestions > 0 && todayInfo != null) {
            round1((todayInfo.earned / todayQuestions) * 100.0)
        } else 0.0
        val todayGoalPct = if (dailyGoal > 0) {
            min(100, round((todayQuestions.toDouble() / dailyGoal) * 100.0).toInt())
        } else 0

        val rangeStart: LocalDate
        val rangeEnd: LocalDate
        if (targetYear != null) {
            rangeStart = LocalDate.of(targetYear, 1, 1)
            rangeEnd = LocalDate.of(targetYear, 12, 31)
        } else {
            val daysSinceSunday = today.dayOfWeek.value % 7
            rangeStart = today.minusDays((52 * 7 + daysSinceSunday).toLong())
            rangeEnd = today
        }

        val heatmap = mutableListOf<HeatmapCell>()
        var periodQuestions = 0
        var periodSessions = 0
        var cur = rangeStart
        while (!cur.isAfter(rangeEnd)) {
            val info = daily[cur]
            val qCnt = info?.questions ?: 0
            val sCnt = info?.sessions ?: 0
            val earnedDay = info?.earned ?: 0.0
            periodQuestions += qCnt
            periodSessions += sCnt
            val acc = if (qCnt > 0) round1((earnedDay / qCnt) * 100.0) else 0.0
            val slices = info?.courses?.entries
                ?.sortedByDescending { it.value }
                ?.map { (cid, cnt) ->
                    HeatmapCourseSlice(
                        id = cid,
                        name = courseNameMap[cid] ?: cid,
                        questions = cnt
                    )
                }
                .orEmpty()
            heatmap.add(
                HeatmapCell(
                    date = cur.toString(),
                    weekday = cur.dayOfWeek.value % 7,
                    sessions = sCnt,
                    questions = qCnt,
                    accuracy = acc,
                    level = heatLevel(sCnt, qCnt),
                    accuracyLevel = accuracyLevel(acc, qCnt),
                    courses = slices
                )
            )
            cur = cur.plusDays(1)
        }

        val recent14Days = (13 downTo 0).map { offset ->
            val d = today.minusDays(offset.toLong())
            val info = daily[d]
            val qCnt = info?.questions ?: 0
            val sCnt = info?.sessions ?: 0
            val earnedDay = info?.earned ?: 0.0
            DailyTrendPoint(
                date = d.toString(),
                label = "%02d/%02d".format(d.monthValue, d.dayOfMonth),
                questions = qCnt,
                sessions = sCnt,
                accuracy = if (qCnt > 0) round1((earnedDay / qCnt) * 100.0) else null
            )
        }

        val statsByCourse = stats.groupBy { it.courseId }
            .mapValues { (_, list) -> list.associateBy { it.qHash } }

        val coursesOverview = mutableListOf<CourseOverviewStat>()
        var coursesPracticed = 0
        for (c in courses) {
            val cmap = statsByCourse[c.id].orEmpty()
            val totalQ = c.questions.size
            var attemptedUnique = 0
            var totAtt = 0
            var totCor = 0
            var mistakesC = 0
            val modTot = LinkedHashMap<String, Int>()
            val modAttU = mutableMapOf<String, Int>()
            val modAttSum = mutableMapOf<String, Int>()
            val modCorSum = mutableMapOf<String, Int>()
            for ((qh, q) in c.questions) {
                val m = q.module
                modTot[m] = (modTot[m] ?: 0) + 1
                val st = cmap[qh]
                if (st != null) {
                    totAtt += st.attempts
                    totCor += st.correctCount
                    if (st.inMistakeBook) mistakesC++
                    if (st.attempts > 0) {
                        attemptedUnique++
                        modAttU[m] = (modAttU[m] ?: 0) + 1
                        modAttSum[m] = (modAttSum[m] ?: 0) + st.attempts
                        modCorSum[m] = (modCorSum[m] ?: 0) + st.correctCount
                    }
                }
            }
            val compSess = courseCompletedSessions[c.id] ?: 0
            if (totAtt > 0 || compSess > 0) coursesPracticed++
            val modulesBreakdown = modTot.keys.map { m ->
                val totalM = modTot[m] ?: 0
                val attM = modAttU[m] ?: 0
                val attSumM = modAttSum[m] ?: 0
                val corSumM = modCorSum[m] ?: 0
                ModuleOverviewStat(
                    name = m,
                    total = totalM,
                    attempted = attM,
                    coveragePct = if (totalM > 0) round1((attM.toDouble() / totalM) * 100.0) else 0.0,
                    accuracyPct = if (attSumM > 0) round1((corSumM.toDouble() / attSumM) * 100.0) else null
                )
            }

            coursesOverview.add(
                CourseOverviewStat(
                    id = c.id,
                    name = c.metadata.name,
                    shortName = c.metadata.shortName,
                    accentColor = c.metadata.accentColor,
                    totalQuestions = totalQ,
                    attemptedUnique = attemptedUnique,
                    coveragePct = if (totalQ > 0) round1((attemptedUnique.toDouble() / totalQ) * 100.0) else 0.0,
                    totalAttempts = totAtt,
                    correctAttempts = totCor,
                    accuracyPct = if (totAtt > 0) round1((totCor.toDouble() / totAtt) * 100.0) else null,
                    completedSessions = compSess,
                    mistakeCount = mistakesC,
                    lastActiveDate = courseLastDate[c.id]?.toString(),
                    modules = modulesBreakdown
                )
            )
        }

        val overallAccuracy = if (totalAnswered > 0) round1((totalEarned / totalAnswered) * 100.0) else 0.0
        val maxCourseCoverage = coursesOverview.maxOfOrNull { it.coveragePct } ?: 0.0

        val dailyPool = listOf(
            makeBadge("daily_warmup", "热身开刷", "今日完成至少 1 场完整练习", "spark", todaySessions, 1, todaySessions >= 1, 20, "daily", "场"),
            makeBadge("daily_goal", "今日达标", "今日刷满每日目标 $dailyGoal 题", "target", todayQuestions, dailyGoal, todayQuestions >= dailyGoal, 30, "daily", "题"),
            makeBadge("daily_correct_10", "精准输出", "今日累计答对至少 10 道题", "bolt", todayCorrectCount, 10, todayCorrectCount >= 10, 25, "daily", "题"),
            makeBadge("daily_multi_sessions", "碎片连刷", "今日利用碎片时间完成 3 场练习", "flame", todaySessions, 3, todaySessions >= 3, 30, "daily", "场"),
            makeBadge("daily_high_acc", "稳健发挥", "今日完成 1 场 ≥5 题且正确率 ≥80% 的练习", "shield", todayHighAccSessions, 1, todayHighAccSessions >= 1, 35, "daily", "场"),
            makeBadge("daily_perfect", "完美一局", "今日拿到 1 场 ≥5 题满分练习", "star", todayPerfectSessions, 1, todayPerfectSessions >= 1, 40, "daily", "场"),
            makeBadge("daily_subjective", "深度攻坚", "今日完成至少 2 道简答/计算/编程题", "trophy", todaySubjectiveCount, 2, todaySubjectiveCount >= 2, 35, "daily", "题"),
            makeBadge("daily_read", "温故知新", "今日阅读并推进至少 1 篇复习资料", "crown", todayMaterialsRead, 1, todayMaterialsRead >= 1, 20, "daily", "篇")
        )
        val dailyActive = selectRotated(dailyPool, "daily|${pKeys.dailyKey}", dailyRotation, 4)

        val weeklyPool = listOf(
            makeBadge("weekly_days_3", "三日打卡", "本周累计活跃打卡 3 天", "flame", weekActiveDays, 3, weekActiveDays >= 3, 60, "weekly", "天"),
            makeBadge("weekly_questions_60", "周刷六十", "本周累计完成 60 道练习题", "bolt", weekQuestions, 60, weekQuestions >= 60, 70, "weekly", "题"),
            makeBadge("weekly_sessions_8", "八场实战", "本周累计完成 8 场练习", "spark", weekSessions, 8, weekSessions >= 8, 60, "weekly", "场"),
            makeBadge("weekly_modules_4", "全面开花", "本周涉猎至少 4 个不同章节模块", "target", weekModules.size, 4, weekModules.size >= 4, 65, "weekly", "章"),
            makeBadge("weekly_days_5", "五日全勤", "本周累计活跃打卡 5 天", "crown", weekActiveDays, 5, weekActiveDays >= 5, 90, "weekly", "天"),
            makeBadge("weekly_questions_150", "百五冲刺", "本周累计完成 150 道练习题", "trophy", weekQuestions, 150, weekQuestions >= 150, 100, "weekly", "题"),
            makeBadge(
                "weekly_accuracy_75",
                "稳步提分",
                "本周刷满 25 题且综合正确率 ≥75%",
                "shield",
                if (weekQuestions >= 25) weekAccuracy.toInt() else weekQuestions,
                if (weekQuestions >= 25) 75 else 25,
                weekQuestions >= 25 && weekAccuracy >= 75.0,
                85,
                "weekly",
                if (weekQuestions >= 25) "%" else "题"
            )
        )
        val weeklyActive = selectRotated(weeklyPool, "weekly|${pKeys.weeklyKey}", weeklyRotation, 4)

        val milestones = listOf(
            makeBadge("first_session", "初露锋芒", "完成第 1 次练习打卡", "spark", completedSessions, 1, completedSessions >= 1, 50, "milestone", "场"),
            makeBadge("daily_goal_ever", "目标达成", "单日刷满 $dailyGoal 题达成每日目标", "target", maxDailyQuestions, dailyGoal, maxDailyQuestions >= dailyGoal, 60, "milestone", "题"),
            makeBadge("questions_50", "半百试炼", "累计完成 50 道练习题", "bolt", totalAnswered, 50, totalAnswered >= 50, 80, "milestone", "题"),
            makeBadge("questions_200", "两百题斩", "累计完成 200 道练习题", "trophy", totalAnswered, 200, totalAnswered >= 200, 150, "milestone", "题"),
            makeBadge("questions_500", "五百题王", "累计完成 500 道练习题", "crown", totalAnswered, 500, totalAnswered >= 500, 250, "milestone", "题"),
            makeBadge("streak_3", "三日连击", "历史连续 3 天完成刷题打卡", "flame", longestStreak, 3, longestStreak >= 3, 80, "milestone", "天"),
            makeBadge("streak_7", "自律一周", "历史连续 7 天保持刷题节奏", "flame", longestStreak, 7, longestStreak >= 7, 150, "milestone", "天"),
            makeBadge("streak_21", "习惯养成", "历史连续 21 天坚持打卡", "crown", longestStreak, 21, longestStreak >= 21, 300, "milestone", "天"),
            makeBadge("perfect_run", "满分通关", "单次 ≥5 题练习取得 100% 满分", "star", perfectSessions, 1, perfectSessions >= 1, 100, "milestone", "次"),
            makeBadge("perfect_5", "五连满分", "累计取得 5 次 ≥5 题满分练习", "star", perfectSessions, 5, perfectSessions >= 5, 200, "milestone", "次"),
            makeBadge(
                "high_accuracy",
                "稳扎稳打",
                "累计刷满 30 题且综合正确率 ≥80%",
                "shield",
                if (totalAnswered >= 30) overallAccuracy.toInt() else totalAnswered,
                if (totalAnswered >= 30) 80 else 30,
                totalAnswered >= 30 && overallAccuracy >= 80.0,
                120,
                "milestone",
                if (totalAnswered >= 30) "%" else "题"
            ),
            makeBadge("course_half", "半程精通", "任一课程题库刷题覆盖率达到 50%", "trophy", maxCourseCoverage.toInt(), 50, maxCourseCoverage >= 50.0, 150, "milestone", "%")
        )

        val totalXp = milestones.filter { it.unlocked }.sumOf { it.xp } +
            dailyActive.filter { it.unlocked }.sumOf { it.xp } +
            weeklyActive.filter { it.unlocked }.sumOf { it.xp }

        val achievementGroups = AchievementGroups(
            daily = AchievementGroup(
                periodKey = pKeys.dailyKey,
                label = "日常挑战",
                resetHint = "每日 00:00 自动刷新",
                secondsUntilReset = pKeys.secondsDaily,
                rotation = dailyRotation,
                completedCount = dailyActive.count { it.unlocked },
                totalCount = dailyActive.size,
                items = dailyActive
            ),
            weekly = AchievementGroup(
                periodKey = pKeys.weeklyKey,
                label = "每周挑战",
                resetHint = "每周一 00:00 自动刷新",
                secondsUntilReset = pKeys.secondsWeekly,
                rotation = weeklyRotation,
                completedCount = weeklyActive.count { it.unlocked },
                totalCount = weeklyActive.size,
                items = weeklyActive
            ),
            milestone = AchievementGroup(
                periodKey = "lifetime",
                label = "阶段里程碑",
                resetHint = "永久累计成就",
                secondsUntilReset = null,
                rotation = 0,
                completedCount = milestones.count { it.unlocked },
                totalCount = milestones.size,
                items = milestones
            ),
            xp = computeLevelInfo(totalXp)
        )

        return ActivityOverview(
            selectedYear = targetYear,
            availableYears = yearsSeen.sortedDescending(),
            todayDate = today.toString(),
            dailyGoal = dailyGoal,
            todayQuestions = todayQuestions,
            todaySessions = todaySessions,
            todayAccuracy = todayAccuracy,
            todayGoalMet = todayQuestions >= dailyGoal,
            todayGoalPct = todayGoalPct,
            currentStreak = currentStreak,
            longestStreak = longestStreak,
            activeDays = activeDates.size,
            totalSessions = completedSessions,
            totalAnswered = totalAnswered,
            overallAccuracy = overallAccuracy,
            totalDurationSec = totalDurationSec,
            periodQuestions = periodQuestions,
            periodSessions = periodSessions,
            coursesPracticed = coursesPracticed,
            heatmap = heatmap,
            recent14Days = recent14Days,
            coursesOverview = coursesOverview,
            achievements = milestones,
            achievementGroups = achievementGroups
        )
    }

    fun computeSessionReport(
        course: Course,
        session: SessionRecord,
        answers: List<SessionAnswerRecord>,
        statsMap: Map<String, QuestionStatRecord> = emptyMap()
    ): CourseReport {
        val ansMap = answers.associateBy { it.qHash }
        val validHashes = session.questionHashes.filter { it in course.questions }
        val maxScore = validHashes.size.toDouble()
        val earnedScore = validHashes.sumOf { ansMap[it]?.earnedScore ?: 0.0 }

        var correctCount = 0
        var partialCount = 0
        var wrongCount = 0
        var unansweredCount = 0

        val kpErrorCounter = mutableMapOf<String, Int>()
        val kpNames = mutableMapOf<String, String>()
        val typeAgg = LinkedHashMap<String, DoubleArray>() // [total, earned, maxScore]
        val moduleAgg = LinkedHashMap<String, DoubleArray>()
        val items = mutableListOf<ReportQuestionItem>()

        validHashes.forEachIndexed { idx, qh ->
            val q = course.questions.getValue(qh)
            val ar = ansMap[qh]
            val sr = statsMap[qh]
            val mapped = QuizEngine.mapOptionsAndAnswer(q, session.optionOrders[qh])
            val kpRefs = course.knowledgePoints(q.knowledgePoints)

            items.add(
                ReportQuestionItem(
                    index = idx,
                    qHash = q.qHash,
                    type = q.type,
                    typeLabel = q.typeLabel,
                    module = q.module,
                    difficulty = q.difficulty,
                    stem = q.stem,
                    options = if (q.isObjective) mapped.options else null,
                    source = q.source,
                    isBookmarked = sr?.isBookmarked ?: false,
                    inMistakeBook = sr?.inMistakeBook ?: false,
                    locked = ar != null,
                    userAnswerJson = ar?.userAnswerJson,
                    isCorrect = ar?.isCorrect,
                    earnedScore = ar?.earnedScore,
                    maxScore = ar?.maxScore ?: 1.0,
                    timeSpentSec = ar?.timeSpentSec ?: 0,
                    correctAnswer = mapped.correctAnswer,
                    correctAnswers = if (q.type == QuizTypeLabels.MULTIPLE_CHOICE) mapped.correctAnswers else null,
                    explanation = q.explanation,
                    keyPoints = q.keyPoints,
                    knowledgePoints = kpRefs
                )
            )

            val tArr = typeAgg.getOrPut(q.type) { DoubleArray(3) }
            tArr[0] += 1.0
            tArr[2] += 1.0
            val mArr = moduleAgg.getOrPut(q.module) { DoubleArray(3) }
            mArr[0] += 1.0
            mArr[2] += 1.0

            if (ar == null) {
                unansweredCount++
            } else {
                tArr[1] += ar.earnedScore
                mArr[1] += ar.earnedScore
                when {
                    ar.isCorrect >= 1.0 -> correctCount++
                    ar.isCorrect > 0.0 -> {
                        partialCount++
                        for (kp in kpRefs) {
                            kpErrorCounter[kp.kpHash] = (kpErrorCounter[kp.kpHash] ?: 0) + 1
                            kpNames[kp.kpHash] = kp.name
                        }
                    }
                    else -> {
                        wrongCount++
                        for (kp in kpRefs) {
                            kpErrorCounter[kp.kpHash] = (kpErrorCounter[kp.kpHash] ?: 0) + 1
                            kpNames[kp.kpHash] = kp.name
                        }
                    }
                }
            }
        }

        val totalKpErrors = kpErrorCounter.values.sum()
        val wrongKnowledgePoints = kpErrorCounter.entries
            .sortedByDescending { it.value }
            .map { (kpHash, count) ->
                ReportWrongKp(
                    name = kpNames[kpHash] ?: kpHash,
                    kpHash = kpHash,
                    errorCount = count,
                    sharePct = if (totalKpErrors > 0) round1((count.toDouble() / totalKpErrors) * 100.0) else 0.0
                )
            }

        val typeBreakdown = typeAgg.entries.map { (qt, arr) ->
            ReportTypeBreakdown(
                type = qt,
                label = QuizTypeLabels.labelOf(qt),
                total = arr[0].toInt(),
                earned = round2(arr[1]),
                maxScore = round2(arr[2]),
                accuracyPct = if (arr[2] > 0.0) round1((arr[1] / arr[2]) * 100.0) else 0.0
            )
        }

        val moduleBreakdown = moduleAgg.entries.map { (mod, arr) ->
            ReportModuleBreakdown(
                module = mod,
                total = arr[0].toInt(),
                earned = round2(arr[1]),
                maxScore = round2(arr[2]),
                accuracyPct = if (arr[2] > 0.0) round1((arr[1] / arr[2]) * 100.0) else 0.0
            )
        }.sortedWith(compareBy({ it.accuracyPct }, { -it.total }))

        val percentage = if (maxScore > 0.0) round1((earnedScore / maxScore) * 100.0) else 0.0

        return CourseReport(
            sessionId = session.sessionId,
            courseId = session.courseId,
            courseName = course.metadata.name,
            mode = session.mode,
            status = session.status,
            totalQuestions = validHashes.size,
            answeredCount = ansMap.size,
            correctCount = correctCount,
            partialCount = partialCount,
            wrongCount = wrongCount,
            unansweredCount = unansweredCount,
            earnedScore = round2(earnedScore),
            maxScore = round2(maxScore),
            percentage = percentage,
            durationSec = session.durationSec,
            startedAt = session.startedAt,
            completedAt = session.completedAt,
            wrongKnowledgePoints = wrongKnowledgePoints,
            typeBreakdown = typeBreakdown,
            moduleBreakdown = moduleBreakdown,
            items = items
        )
    }
}
