package com.studyflow.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.ReadingProgressRecord
import com.studyflow.core.model.SessionAnswerRecord
import com.studyflow.core.model.SessionRecord
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

internal val studyFlowDbJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val stringListSerializer = ListSerializer(String.serializer())
private val optionOrdersSerializer = MapSerializer(String.serializer(), stringListSerializer)

@Entity(
    tableName = "quiz_sessions",
    indices = [
        Index(
            name = "quiz_sessions_course_history",
            value = ["course_id", "started_at"],
            orders = [Index.Order.ASC, Index.Order.DESC]
        )
    ]
)
data class QuizSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "course_id")
    val courseId: String,
    @ColumnInfo(name = "mode")
    val mode: String,
    @ColumnInfo(name = "config_json")
    val configJson: String,
    @ColumnInfo(name = "question_hashes_json")
    val questionHashesJson: String,
    @ColumnInfo(name = "option_orders_json")
    val optionOrdersJson: String,
    @ColumnInfo(name = "status")
    val status: String = "in_progress",
    @ColumnInfo(name = "total_questions")
    val totalQuestions: Int,
    @ColumnInfo(name = "earned_score")
    val earnedScore: Double = 0.0,
    @ColumnInfo(name = "max_score")
    val maxScore: Double = 0.0,
    @ColumnInfo(name = "started_at")
    val startedAt: String,
    @ColumnInfo(name = "completed_at")
    val completedAt: String? = null,
    @ColumnInfo(name = "duration_sec")
    val durationSec: Int = 0
)

@Entity(
    tableName = "session_answers",
    foreignKeys = [
        ForeignKey(
            entity = QuizSessionEntity::class,
            parentColumns = ["session_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(
            name = "session_answers_session_qhash_unique",
            value = ["session_id", "q_hash"],
            unique = true
        )
    ]
)
data class SessionAnswerEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "session_id")
    val sessionId: String,
    @ColumnInfo(name = "q_hash")
    val qHash: String,
    @ColumnInfo(name = "q_type")
    val qType: String,
    @ColumnInfo(name = "user_answer_json")
    val userAnswerJson: String,
    @ColumnInfo(name = "is_correct")
    val isCorrect: Double,
    @ColumnInfo(name = "earned_score")
    val earnedScore: Double,
    @ColumnInfo(name = "max_score")
    val maxScore: Double,
    @ColumnInfo(name = "knowledge_points_json")
    val knowledgePointsJson: String,
    @ColumnInfo(name = "locked")
    val locked: Boolean = true,
    @ColumnInfo(name = "answered_at")
    val answeredAt: String,
    @ColumnInfo(name = "time_spent_sec")
    val timeSpentSec: Int = 0
)

@Entity(
    tableName = "question_stats",
    primaryKeys = ["course_id", "q_hash"]
)
data class QuestionStatEntity(
    @ColumnInfo(name = "course_id")
    val courseId: String,
    @ColumnInfo(name = "q_hash")
    val qHash: String,
    @ColumnInfo(name = "attempts")
    val attempts: Int = 0,
    @ColumnInfo(name = "correct_count")
    val correctCount: Int = 0,
    @ColumnInfo(name = "wrong_count")
    val wrongCount: Int = 0,
    @ColumnInfo(name = "last_result")
    val lastResult: Double? = null,
    @ColumnInfo(name = "is_bookmarked")
    val isBookmarked: Boolean = false,
    @ColumnInfo(name = "in_mistake_book")
    val inMistakeBook: Boolean = false,
    @ColumnInfo(name = "last_practiced_at")
    val lastPracticedAt: String? = null
)

@Entity(
    tableName = "reading_progress",
    primaryKeys = ["course_id", "doc_hash"]
)
data class ReadingProgressEntity(
    @ColumnInfo(name = "course_id")
    val courseId: String,
    @ColumnInfo(name = "doc_hash")
    val docHash: String,
    @ColumnInfo(name = "doc_path")
    val docPath: String,
    @ColumnInfo(name = "scroll_ratio")
    val scrollRatio: Double = 0.0,
    @ColumnInfo(name = "last_heading_id")
    val lastHeadingId: String = "",
    @ColumnInfo(name = "updated_at")
    val updatedAt: String
)

@Entity(tableName = "user_settings")
data class UserSettingEntity(
    @PrimaryKey
    @ColumnInfo(name = "key")
    val key: String,
    @ColumnInfo(name = "value")
    val value: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: String
)

fun QuizSessionEntity.toRecord(): SessionRecord {
    val hashes = runCatching {
        studyFlowDbJson.decodeFromString(stringListSerializer, questionHashesJson)
    }.getOrDefault(emptyList())
    val orders = runCatching {
        studyFlowDbJson.decodeFromString(optionOrdersSerializer, optionOrdersJson)
    }.getOrDefault(emptyMap())
    return SessionRecord(
        sessionId = sessionId,
        courseId = courseId,
        mode = mode,
        configJson = configJson,
        questionHashes = hashes,
        optionOrders = orders,
        status = status,
        totalQuestions = totalQuestions,
        earnedScore = earnedScore,
        maxScore = maxScore,
        startedAt = startedAt,
        completedAt = completedAt,
        durationSec = durationSec
    )
}

fun SessionRecord.toEntity(): QuizSessionEntity = QuizSessionEntity(
    sessionId = sessionId,
    courseId = courseId,
    mode = mode,
    configJson = configJson,
    questionHashesJson = studyFlowDbJson.encodeToString(stringListSerializer, questionHashes),
    optionOrdersJson = studyFlowDbJson.encodeToString(optionOrdersSerializer, optionOrders),
    status = status,
    totalQuestions = totalQuestions,
    earnedScore = earnedScore,
    maxScore = maxScore,
    startedAt = startedAt,
    completedAt = completedAt,
    durationSec = durationSec
)

fun SessionAnswerEntity.toRecord(): SessionAnswerRecord {
    val kps = runCatching {
        studyFlowDbJson.decodeFromString(stringListSerializer, knowledgePointsJson)
    }.getOrDefault(emptyList())
    return SessionAnswerRecord(
        sessionId = sessionId,
        qHash = qHash,
        qType = qType,
        userAnswerJson = userAnswerJson,
        isCorrect = isCorrect,
        earnedScore = earnedScore,
        maxScore = maxScore,
        knowledgePoints = kps,
        locked = locked,
        answeredAt = answeredAt,
        timeSpentSec = timeSpentSec
    )
}

fun SessionAnswerRecord.toEntity(id: Long = 0L): SessionAnswerEntity = SessionAnswerEntity(
    id = id,
    sessionId = sessionId,
    qHash = qHash,
    qType = qType,
    userAnswerJson = userAnswerJson,
    isCorrect = isCorrect,
    earnedScore = earnedScore,
    maxScore = maxScore,
    knowledgePointsJson = studyFlowDbJson.encodeToString(stringListSerializer, knowledgePoints),
    locked = locked,
    answeredAt = answeredAt,
    timeSpentSec = timeSpentSec
)

fun QuestionStatEntity.toRecord(): QuestionStatRecord = QuestionStatRecord(
    courseId = courseId,
    qHash = qHash,
    attempts = attempts,
    correctCount = correctCount,
    wrongCount = wrongCount,
    lastResult = lastResult,
    isBookmarked = isBookmarked,
    inMistakeBook = inMistakeBook,
    lastPracticedAt = lastPracticedAt
)

fun QuestionStatRecord.toEntity(): QuestionStatEntity = QuestionStatEntity(
    courseId = courseId,
    qHash = qHash,
    attempts = attempts,
    correctCount = correctCount,
    wrongCount = wrongCount,
    lastResult = lastResult,
    isBookmarked = isBookmarked,
    inMistakeBook = inMistakeBook,
    lastPracticedAt = lastPracticedAt
)

fun ReadingProgressEntity.toRecord(): ReadingProgressRecord = ReadingProgressRecord(
    courseId = courseId,
    docHash = docHash,
    scrollRatio = scrollRatio,
    lastHeadingId = lastHeadingId.ifEmpty { null },
    updatedAt = updatedAt
)

fun ReadingProgressRecord.toEntity(docPath: String): ReadingProgressEntity = ReadingProgressEntity(
    courseId = courseId,
    docHash = docHash,
    docPath = docPath,
    scrollRatio = scrollRatio,
    lastHeadingId = lastHeadingId.orEmpty(),
    updatedAt = updatedAt
)
