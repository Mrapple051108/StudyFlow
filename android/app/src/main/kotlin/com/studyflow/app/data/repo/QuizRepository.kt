package com.studyflow.app.data.repo

import androidx.room.withTransaction
import com.studyflow.app.data.db.QuestionStatEntity
import com.studyflow.app.data.db.SessionAnswerEntity
import com.studyflow.app.data.db.StudyFlowDao
import com.studyflow.app.data.db.StudyFlowDatabase
import com.studyflow.app.data.db.studyFlowDbJson
import com.studyflow.app.data.db.toEntity
import com.studyflow.app.data.db.toRecord
import com.studyflow.app.data.prefs.SettingsStore
import com.studyflow.core.model.AnswerGradeResult
import com.studyflow.core.model.Course
import com.studyflow.core.model.CourseReport
import com.studyflow.core.model.Question
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.QuizConfig
import com.studyflow.core.model.QuizTypeLabels
import com.studyflow.core.model.SessionAnswerRecord
import com.studyflow.core.model.SessionRecord
import com.studyflow.core.quiz.QuizEngine
import com.studyflow.core.stats.StatsCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Instant
import java.util.UUID

data class SubmitAnswerOutcome(
    val grade: AnswerGradeResult,
    val answer: SessionAnswerRecord,
    val stat: QuestionStatRecord
)

class QuizRepository(
    private val database: StudyFlowDatabase,
    private val dao: StudyFlowDao,
    private val settingsStore: SettingsStore
) {
    private val stringListSerializer = ListSerializer(String.serializer())

    suspend fun createSession(course: Course, config: QuizConfig): SessionRecord {
        val (statsMap, sourceWrongHashes) = withContext(Dispatchers.IO) {
            val stats = getCourseStatsMap(course.id)
            val wrong = if (config.mode == "retry_session" && !config.sourceSessionId.isNullOrBlank()) {
                dao.getAnswersForSession(config.sourceSessionId!!)
                    .filter { it.isCorrect < 1.0 }
                    .map { it.qHash }
            } else {
                emptyList()
            }
            stats to wrong
        }

        val (record, entity) = withContext(Dispatchers.Default) {
            val selected = QuizEngine.selectQuestions(
                course = course,
                config = config,
                statsMap = statsMap,
                sourceWrongHashes = sourceWrongHashes
            )
            require(selected.isNotEmpty()) { "当前筛选条件下没有可用题目" }

            val optionOrders = QuizEngine.buildOptionOrders(selected, config.shuffleOptions)
            val sessionId = "s_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val created = SessionRecord(
                sessionId = sessionId,
                courseId = course.id,
                mode = config.mode,
                configJson = studyFlowDbJson.encodeToString(QuizConfig.serializer(), config),
                questionHashes = selected.map { it.qHash },
                optionOrders = optionOrders,
                status = "in_progress",
                totalQuestions = selected.size,
                earnedScore = 0.0,
                maxScore = selected.size.toDouble(),
                startedAt = Instant.now().toString(),
                completedAt = null,
                durationSec = 0
            )
            created to created.toEntity()
        }

        withContext(Dispatchers.IO) {
            dao.insertSession(entity)
            settingsStore.setActiveSession(course.id, record.sessionId)
        }
        return record
    }

    suspend fun getSession(sessionId: String): SessionRecord? = withContext(Dispatchers.IO) {
        dao.getSessionById(sessionId)?.toRecord()
    }

    suspend fun getSessionAnswers(sessionId: String): Map<String, SessionAnswerRecord> = withContext(Dispatchers.IO) {
        dao.getAnswersForSession(sessionId)
            .associate { it.qHash to it.toRecord() }
    }

    suspend fun submitAnswer(
        course: Course,
        sessionId: String,
        qHash: String,
        userAnswer: String,
        userAnswers: List<String>,
        selfGrade: String?,
        timeSpentSec: Int
    ): SubmitAnswerOutcome = withContext(Dispatchers.IO) {
        val question = course.questions[qHash]
            ?: throw IllegalArgumentException("题目不存在或已被移除：$qHash")
        val nowIso = Instant.now().toString()
        val kpJson = studyFlowDbJson.encodeToString(stringListSerializer, question.knowledgePoints)

        database.withTransaction {
            val session = dao.getSessionById(sessionId)?.toRecord()
                ?: throw IllegalArgumentException("未找到练习会话：$sessionId")
            require(session.courseId == course.id) { "会话所属课程不匹配" }
            if (session.status == "completed") {
                throw IllegalStateException("本次练习已交卷，无法继续作答")
            }

            val existingAnswer = dao.getAnswer(sessionId, qHash)
            if (existingAnswer != null && existingAnswer.locked) {
                throw IllegalStateException("该题已作答并锁定，无法修改")
            }

            val grade = QuizEngine.gradeAnswer(
                question = question,
                userAnswer = userAnswer,
                userAnswers = userAnswers,
                selfGrade = selfGrade,
                optionOrder = session.optionOrders[qHash]
            )

            val userAnswerJson = if (question.type == QuizTypeLabels.MULTIPLE_CHOICE) {
                studyFlowDbJson.encodeToString(stringListSerializer, grade.normalizedAnswers)
            } else {
                studyFlowDbJson.encodeToString(String.serializer(), grade.normalizedAnswer)
            }

            val answerEntity = SessionAnswerEntity(
                id = existingAnswer?.id ?: 0L,
                sessionId = sessionId,
                qHash = qHash,
                qType = grade.qType,
                userAnswerJson = userAnswerJson,
                isCorrect = grade.isCorrect,
                earnedScore = grade.earnedScore,
                maxScore = grade.maxScore,
                knowledgePointsJson = kpJson,
                locked = true,
                answeredAt = nowIso,
                timeSpentSec = timeSpentSec.coerceAtLeast(0)
            )
            dao.upsertAnswer(answerEntity)

            val prev = dao.getStat(course.id, qHash) ?: QuestionStatEntity(
                courseId = course.id,
                qHash = qHash
            )
            val isFullCorrect = grade.isCorrect >= 1.0
            val newStat = prev.copy(
                attempts = prev.attempts + 1,
                correctCount = prev.correctCount + if (isFullCorrect) 1 else 0,
                wrongCount = prev.wrongCount + if (!isFullCorrect) 1 else 0,
                lastResult = grade.isCorrect,
                inMistakeBook = grade.inMistakeBook,
                lastPracticedAt = nowIso
            )
            dao.upsertStat(newStat)

            val totalEarned = dao.sumSessionScore(sessionId)
            dao.updateSessionScore(sessionId, totalEarned)

            SubmitAnswerOutcome(
                grade = grade,
                answer = answerEntity.toRecord(),
                stat = newStat.toRecord()
            )
        }
    }

    suspend fun finishSession(course: Course, sessionId: String, durationSec: Int) = withContext(Dispatchers.IO) {
        val completedAt = Instant.now().toString()
        val safeDuration = durationSec.coerceAtLeast(0)

        database.withTransaction {
            val session = dao.getSessionById(sessionId)
                ?: throw IllegalArgumentException("未找到练习会话：$sessionId")
            require(session.courseId == course.id) { "会话所属课程不匹配" }
            val totalEarned = dao.sumSessionScore(sessionId)
            dao.completeSession(
                sessionId = sessionId,
                completedAt = completedAt,
                durationSec = safeDuration,
                earnedScore = totalEarned
            )
        }

        if (settingsStore.getActiveSession(course.id) == sessionId) {
            settingsStore.setActiveSession(course.id, null)
        }
    }

    suspend fun getSessionReport(course: Course, sessionId: String): CourseReport? {
        val data = withContext(Dispatchers.IO) {
            val session = dao.getSessionById(sessionId)?.toRecord() ?: return@withContext null
            val answers = dao.getAnswersForSession(sessionId).map { it.toRecord() }
            val statsMap = getCourseStatsMap(course.id)
            Triple(session, answers, statsMap)
        } ?: return null

        return withContext(Dispatchers.Default) {
            StatsCalculator.computeSessionReport(course, data.first, data.second, data.third)
        }
    }

    suspend fun getCourseStatsMap(courseId: String): Map<String, QuestionStatRecord> = withContext(Dispatchers.IO) {
        dao.getStatsByCourse(courseId)
            .associate { it.qHash to it.toRecord() }
    }

    suspend fun updateQuestionFlags(
        courseId: String,
        qHash: String,
        isBookmarked: Boolean? = null,
        inMistakeBook: Boolean? = null
    ): QuestionStatRecord = withContext(Dispatchers.IO) {
        database.withTransaction {
            val existing = dao.getStat(courseId, qHash) ?: QuestionStatEntity(
                courseId = courseId,
                qHash = qHash
            )
            val updated = existing.copy(
                isBookmarked = isBookmarked ?: existing.isBookmarked,
                inMistakeBook = inMistakeBook ?: existing.inMistakeBook
            )
            dao.upsertStat(updated)
            updated.toRecord()
        }
    }

    fun deriveMistakesFromStats(
        course: Course,
        statsMap: Map<String, QuestionStatRecord>
    ): List<Pair<Question, QuestionStatRecord>> {
        return statsMap.values
            .filter { it.inMistakeBook }
            .sortedWith(
                compareByDescending<QuestionStatRecord> { it.lastPracticedAt.orEmpty() }
                    .thenByDescending { it.wrongCount }
            )
            .mapNotNull { stat ->
                val q = course.questions[stat.qHash] ?: return@mapNotNull null
                q to stat
            }
    }

    suspend fun getCourseMistakes(course: Course): List<Pair<Question, QuestionStatRecord>> {
        return deriveMistakesFromStats(course, getCourseStatsMap(course.id))
    }

    suspend fun getCourseHistory(courseId: String, limit: Int = 30): List<SessionRecord> = withContext(Dispatchers.IO) {
        dao.getSessionsByCourse(courseId, limit).map { it.toRecord() }
    }
}
