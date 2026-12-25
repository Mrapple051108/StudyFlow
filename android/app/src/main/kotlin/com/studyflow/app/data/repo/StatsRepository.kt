package com.studyflow.app.data.repo

import com.studyflow.app.data.db.ReadingProgressEntity
import com.studyflow.app.data.db.StudyFlowDao
import com.studyflow.app.data.db.UserSettingEntity
import com.studyflow.app.data.db.toRecord
import com.studyflow.core.model.ActivityOverview
import com.studyflow.core.model.Course
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.ReadingProgressRecord
import com.studyflow.core.model.SessionAnswerRecord
import com.studyflow.core.model.SessionRecord
import com.studyflow.core.stats.StatsCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZonedDateTime

class StatsRepository(
    private val dao: StudyFlowDao
) {
    private data class ActivityInputs(
        val sessions: List<SessionRecord>,
        val answers: List<SessionAnswerRecord>,
        val stats: List<QuestionStatRecord>,
        val readingProgress: List<ReadingProgressRecord>,
        val dailyGoal: Int,
        val dailyRotation: Int,
        val weeklyRotation: Int
    )

    suspend fun getActivityOverview(
        courses: List<Course>,
        targetYear: Int? = null
    ): ActivityOverview {
        val now = ZonedDateTime.now()
        val pKeys = StatsCalculator.periodKeys(now)
        val inputs = withContext(Dispatchers.IO) {
            val sessions = dao.getAllSessionsOrdered().map { it.toRecord() }
            val answers = dao.getAllAnswersWithCourse().map { it.answer.toRecord() }
            val stats = dao.getAllStats().map { it.toRecord() }
            val readingProgress = dao.getAllReadingProgress().map { it.toRecord() }
            val dailyGoal = getDailyGoal()
            val dailyRotation = getIntSetting(dailyRotationKey(pKeys.dailyKey), 0)
            val weeklyRotation = getIntSetting(weeklyRotationKey(pKeys.weeklyKey), 0)
            ActivityInputs(
                sessions = sessions,
                answers = answers,
                stats = stats,
                readingProgress = readingProgress,
                dailyGoal = dailyGoal,
                dailyRotation = dailyRotation,
                weeklyRotation = weeklyRotation
            )
        }

        return withContext(Dispatchers.Default) {
            StatsCalculator.computeActivityOverview(
                courses = courses,
                sessions = inputs.sessions,
                answers = inputs.answers,
                stats = inputs.stats,
                readingProgress = inputs.readingProgress,
                dailyGoal = inputs.dailyGoal,
                dailyRotation = inputs.dailyRotation,
                weeklyRotation = inputs.weeklyRotation,
                targetYear = targetYear,
                now = now
            )
        }
    }

    suspend fun getDailyGoal(): Int = withContext(Dispatchers.IO) {
        val raw = dao.getSetting(KEY_DAILY_GOAL)?.value?.toIntOrNull() ?: DEFAULT_DAILY_GOAL
        raw.coerceIn(MIN_DAILY_GOAL, MAX_DAILY_GOAL)
    }

    suspend fun setDailyGoal(goal: Int): Int = withContext(Dispatchers.IO) {
        val clamped = goal.coerceIn(MIN_DAILY_GOAL, MAX_DAILY_GOAL)
        dao.upsertSetting(
            UserSettingEntity(
                key = KEY_DAILY_GOAL,
                value = clamped.toString(),
                updatedAt = Instant.now().toString()
            )
        )
        clamped
    }

    suspend fun refreshQuestRotation(
        courses: List<Course>,
        scope: String,
        targetYear: Int? = null
    ): ActivityOverview {
        val now = ZonedDateTime.now()
        val pKeys = StatsCalculator.periodKeys(now)
        val settingKey = when (scope.lowercase()) {
            "weekly" -> weeklyRotationKey(pKeys.weeklyKey)
            else -> dailyRotationKey(pKeys.dailyKey)
        }
        withContext(Dispatchers.IO) {
            val nextRotation = getIntSetting(settingKey, 0) + 1
            dao.upsertSetting(
                UserSettingEntity(
                    key = settingKey,
                    value = nextRotation.toString(),
                    updatedAt = Instant.now().toString()
                )
            )
        }
        return getActivityOverview(courses, targetYear)
    }

    suspend fun getReadingProgressMap(courseId: String): Map<String, ReadingProgressRecord> =
        withContext(Dispatchers.IO) {
            dao.getReadingProgressByCourse(courseId)
                .associate { it.docHash to it.toRecord() }
        }

    suspend fun saveReadingProgress(
        courseId: String,
        docHash: String,
        docPath: String,
        scrollRatio: Double,
        lastHeadingId: String
    ) = withContext(Dispatchers.IO) {
        dao.upsertReadingProgress(
            ReadingProgressEntity(
                courseId = courseId,
                docHash = docHash,
                docPath = docPath,
                scrollRatio = scrollRatio.coerceIn(0.0, 1.0),
                lastHeadingId = lastHeadingId,
                updatedAt = Instant.now().toString()
            )
        )
    }

    private suspend fun getIntSetting(key: String, default: Int): Int {
        return dao.getSetting(key)?.value?.toIntOrNull() ?: default
    }

    private fun dailyRotationKey(periodKey: String): String = "quest_rot_daily_$periodKey"
    private fun weeklyRotationKey(periodKey: String): String = "quest_rot_weekly_$periodKey"

    companion object {
        private const val KEY_DAILY_GOAL = "daily_goal"
        private const val DEFAULT_DAILY_GOAL = 20
        private const val MIN_DAILY_GOAL = 1
        private const val MAX_DAILY_GOAL = 500
    }
}
