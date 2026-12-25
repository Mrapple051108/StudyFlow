package com.studyflow.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class SessionAnswerWithCourse(
    @ColumnInfo(name = "course_id")
    val courseId: String,
    @Embedded
    val answer: SessionAnswerEntity
)

@Dao
interface StudyFlowDao {

    // --- Sessions ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: QuizSessionEntity)

    @Query("SELECT * FROM quiz_sessions WHERE session_id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): QuizSessionEntity?

    @Query("SELECT * FROM quiz_sessions WHERE course_id = :courseId ORDER BY started_at DESC LIMIT :limit")
    suspend fun getSessionsByCourse(courseId: String, limit: Int = 30): List<QuizSessionEntity>

    @Query("SELECT * FROM quiz_sessions WHERE course_id = :courseId ORDER BY started_at DESC LIMIT :limit")
    fun observeSessionsByCourse(courseId: String, limit: Int = 30): Flow<List<QuizSessionEntity>>

    @Query("SELECT * FROM quiz_sessions ORDER BY started_at DESC")
    suspend fun getAllSessionsOrdered(): List<QuizSessionEntity>

    @Query("SELECT * FROM quiz_sessions ORDER BY started_at DESC")
    fun observeAllSessionsOrdered(): Flow<List<QuizSessionEntity>>

    @Query("UPDATE quiz_sessions SET earned_score = :earnedScore WHERE session_id = :sessionId")
    suspend fun updateSessionScore(sessionId: String, earnedScore: Double)

    @Query(
        """
        UPDATE quiz_sessions
        SET status = 'completed',
            completed_at = :completedAt,
            duration_sec = :durationSec,
            earned_score = :earnedScore
        WHERE session_id = :sessionId
        """
    )
    suspend fun completeSession(
        sessionId: String,
        completedAt: String,
        durationSec: Int,
        earnedScore: Double
    )

    @Query("DELETE FROM quiz_sessions WHERE course_id = :courseId")
    suspend fun deleteSessionsByCourse(courseId: String)

    // --- Answers ---

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnswer(answer: SessionAnswerEntity)

    @Query("SELECT * FROM session_answers WHERE session_id = :sessionId AND q_hash = :qHash LIMIT 1")
    suspend fun getAnswer(sessionId: String, qHash: String): SessionAnswerEntity?

    @Query("SELECT COALESCE(SUM(earned_score), 0.0) FROM session_answers WHERE session_id = :sessionId")
    suspend fun sumSessionScore(sessionId: String): Double

    @Query("SELECT * FROM session_answers WHERE session_id = :sessionId ORDER BY id ASC")
    suspend fun getAnswersForSession(sessionId: String): List<SessionAnswerEntity>

    @Query(
        """
        SELECT s.course_id AS course_id, a.*
        FROM session_answers a
        INNER JOIN quiz_sessions s ON s.session_id = a.session_id
        ORDER BY a.answered_at ASC
        """
    )
    suspend fun getAllAnswersWithCourse(): List<SessionAnswerWithCourse>

    @Query(
        """
        DELETE FROM session_answers
        WHERE session_id IN (
            SELECT session_id FROM quiz_sessions WHERE course_id = :courseId
        )
        """
    )
    suspend fun deleteAnswersByCourse(courseId: String)

    // --- Question Stats ---

    @Query("SELECT * FROM question_stats WHERE course_id = :courseId AND q_hash = :qHash LIMIT 1")
    suspend fun getStat(courseId: String, qHash: String): QuestionStatEntity?

    @Query("SELECT * FROM question_stats WHERE course_id = :courseId")
    suspend fun getStatsByCourse(courseId: String): List<QuestionStatEntity>

    @Query("SELECT * FROM question_stats WHERE course_id = :courseId")
    fun observeStatsByCourse(courseId: String): Flow<List<QuestionStatEntity>>

    @Query("SELECT * FROM question_stats")
    suspend fun getAllStats(): List<QuestionStatEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStat(stat: QuestionStatEntity)

    @Query("DELETE FROM question_stats WHERE course_id = :courseId")
    suspend fun deleteStatsByCourse(courseId: String)

    // --- Reading Progress ---

    @Query("SELECT * FROM reading_progress WHERE course_id = :courseId")
    suspend fun getReadingProgressByCourse(courseId: String): List<ReadingProgressEntity>

    @Query("SELECT * FROM reading_progress WHERE course_id = :courseId AND doc_hash = :docHash LIMIT 1")
    suspend fun getReadingProgress(courseId: String, docHash: String): ReadingProgressEntity?

    @Query("SELECT * FROM reading_progress")
    suspend fun getAllReadingProgress(): List<ReadingProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReadingProgress(progress: ReadingProgressEntity)

    @Query("DELETE FROM reading_progress WHERE course_id = :courseId")
    suspend fun deleteReadingProgressByCourse(courseId: String)

    // --- User Settings ---

    @Query("SELECT * FROM user_settings WHERE key = :key LIMIT 1")
    suspend fun getSetting(key: String): UserSettingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSetting(entity: UserSettingEntity)

    // --- Cascade Course Record Deletion (safe FK order) ---

    @Transaction
    suspend fun deleteAllCourseRecords(courseId: String) {
        deleteAnswersByCourse(courseId)
        deleteSessionsByCourse(courseId)
        deleteStatsByCourse(courseId)
        deleteReadingProgressByCourse(courseId)
    }
}
