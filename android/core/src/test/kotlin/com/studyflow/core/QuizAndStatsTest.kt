package com.studyflow.core

import com.studyflow.core.model.Course
import com.studyflow.core.model.CourseMeta
import com.studyflow.core.model.Question
import com.studyflow.core.model.QuestionOption
import com.studyflow.core.model.QuestionPack
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.QuizConfig
import com.studyflow.core.model.QuizTypeLabels
import com.studyflow.core.model.SessionAnswerRecord
import com.studyflow.core.model.SessionRecord
import com.studyflow.core.quiz.QuizEngine
import com.studyflow.core.stats.StatsCalculator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

class QuizAndStatsTest {

    private fun sampleCourse(): Course {
        val q1 = Question(
            qHash = "q_1",
            fullHash = "1",
            stem = "单选1",
            type = QuizTypeLabels.SINGLE_CHOICE,
            module = "进程管理",
            options = listOf(QuestionOption("A", "optA"), QuestionOption("B", "optB"), QuestionOption("C", "optC")),
            correctAnswer = "B",
            knowledgePoints = listOf("PCB"),
            packId = "pack_a",
            packs = listOf("pack_a")
        )
        val q2 = Question(
            qHash = "q_2",
            fullHash = "2",
            stem = "多选1",
            type = QuizTypeLabels.MULTIPLE_CHOICE,
            module = "内存管理",
            options = listOf(QuestionOption("A", "1"), QuestionOption("B", "2"), QuestionOption("C", "3")),
            correctAnswer = "AC",
            correctAnswers = listOf("A", "C"),
            knowledgePoints = listOf("页表"),
            packId = "pack_b",
            packs = listOf("pack_b")
        )
        val q3 = Question(
            qHash = "q_3",
            fullHash = "3",
            stem = "简答1",
            type = QuizTypeLabels.SHORT_ANSWER,
            module = "死锁",
            correctAnswer = "互斥、占有并等待、非抢占、循环等待",
            knowledgePoints = listOf("死锁四个必要条件"),
            packId = "pack_a",
            packs = listOf("pack_a")
        )
        return Course(
            id = "test_course",
            metadata = CourseMeta(id = "test_course", name = "测试课程"),
            materials = emptyMap(),
            questions = mapOf(q1.qHash to q1, q2.qHash to q2, q3.qHash to q3),
            knowledgeMap = emptyMap(),
            questionPacks = mapOf(
                "pack_a" to QuestionPack("pack_a", "questions/single_choice/a.json", "a.json", "包A", questionCount = 2, questionHashes = listOf("q_1", "q_3")),
                "pack_b" to QuestionPack("pack_b", "questions/multiple_choice/b.json", "b.json", "包B", questionCount = 1, questionHashes = listOf("q_2"))
            )
        )
    }

    @Test
    fun `packIds filtering and option shuffling work accurately`() {
        val course = sampleCourse()
        val picked = QuizEngine.selectQuestions(
            course = course,
            config = QuizConfig(mode = "random", totalCount = 10, packIds = listOf("pack_a")),
            statsMap = emptyMap(),
            rng = Random(42)
        )
        assertEquals(setOf("q_1", "q_3"), picked.map { it.qHash }.toSet())

        val q1 = course.questions.getValue("q_1")
        val order = listOf("C", "B", "A")
        val mapped = QuizEngine.mapOptionsAndAnswer(q1, order)
        assertEquals("B", mapped.correctAnswer) // original B is at index 1 -> new key B
        val order2 = listOf("B", "A", "C")
        val mapped2 = QuizEngine.mapOptionsAndAnswer(q1, order2)
        assertEquals("A", mapped2.correctAnswer) // original B moved to index 0 -> new key A
    }

    @Test
    fun `grading handles single, multiple, subjective and mistake auto-graduation`() {
        val course = sampleCourse()
        val q1 = course.questions.getValue("q_1")
        val q2 = course.questions.getValue("q_2")
        val q3 = course.questions.getValue("q_3")

        val g1Wrong = QuizEngine.gradeAnswer(q1, userAnswer = "A")
        assertEquals(0.0, g1Wrong.isCorrect)
        assertTrue(g1Wrong.inMistakeBook)

        val g1Right = QuizEngine.gradeAnswer(q1, userAnswer = "b")
        assertEquals(1.0, g1Right.isCorrect)
        assertFalse(g1Right.inMistakeBook, "Answering 100% right must auto-graduate from mistake book")

        val g2PartialWrong = QuizEngine.gradeAnswer(q2, userAnswers = listOf("A"))
        assertEquals(0.0, g2PartialWrong.isCorrect)
        assertTrue(g2PartialWrong.inMistakeBook)

        val g2ExactRight = QuizEngine.gradeAnswer(q2, userAnswers = listOf("c", "a"))
        assertEquals(1.0, g2ExactRight.isCorrect)
        assertFalse(g2ExactRight.inMistakeBook)

        val g3Partial = QuizEngine.gradeAnswer(q3, userAnswer = "写了两个", selfGrade = "partial")
        assertEquals(0.5, g3Partial.earnedScore)
        assertTrue(g3Partial.inMistakeBook, "Partial subjective grade stays in mistake book")

        val g3Correct = QuizEngine.gradeAnswer(q3, userAnswer = "全对", selfGrade = "correct")
        assertEquals(1.0, g3Correct.earnedScore)
        assertFalse(g3Correct.inMistakeBook)
    }

    @Test
    fun `heatmap levels, quest rotation, XP leveling, and session report work`() {
        assertEquals(0, StatsCalculator.heatLevel(0, 0))
        assertEquals(1, StatsCalculator.heatLevel(1, 5))
        assertEquals(2, StatsCalculator.heatLevel(2, 10))
        assertEquals(3, StatsCalculator.heatLevel(3, 15))
        assertEquals(4, StatsCalculator.heatLevel(4, 20))

        assertEquals(0, StatsCalculator.accuracyLevel(0.0, 0))
        assertEquals(1, StatsCalculator.accuracyLevel(49.9, 5))
        assertEquals(2, StatsCalculator.accuracyLevel(50.0, 5))
        assertEquals(3, StatsCalculator.accuracyLevel(70.0, 5))
        assertEquals(4, StatsCalculator.accuracyLevel(85.0, 5))

        assertEquals(1, StatsCalculator.computeLevelInfo(0).level)
        assertEquals("初学启程", StatsCalculator.computeLevelInfo(0).title)
        assertEquals(2, StatsCalculator.computeLevelInfo(100).level)
        assertEquals(6, StatsCalculator.computeLevelInfo(1200).level)
        assertEquals("学科大师", StatsCalculator.computeLevelInfo(1200).title)

        val course = sampleCourse()
        val zone = ZoneId.of("UTC")
        val now = ZonedDateTime.of(2026, 5, 10, 12, 0, 0, 0, zone)
        val sessions = listOf(
            SessionRecord(
                sessionId = "s_1",
                courseId = "test_course",
                mode = "random",
                questionHashes = listOf("q_1", "q_2", "q_3"),
                status = "completed",
                totalQuestions = 3,
                earnedScore = 1.5,
                maxScore = 3.0,
                startedAt = "2026-05-09T10:00:00Z",
                completedAt = "2026-05-09T10:05:00Z",
                durationSec = 300
            ),
            SessionRecord(
                sessionId = "s_2",
                courseId = "test_course",
                mode = "random",
                questionHashes = listOf("q_1", "q_2"),
                status = "completed",
                totalQuestions = 2,
                earnedScore = 2.0,
                maxScore = 2.0,
                startedAt = "2026-05-10T09:00:00Z",
                completedAt = "2026-05-10T09:04:00Z",
                durationSec = 240
            )
        )
        val answers = listOf(
            SessionAnswerRecord("s_1", "q_1", "single_choice", "\"B\"", 1.0, 1.0, 1.0, listOf("PCB"), true, "2026-05-09T10:01:00Z"),
            SessionAnswerRecord("s_1", "q_2", "multiple_choice", "[\"A\"]", 0.0, 0.0, 1.0, listOf("页表"), true, "2026-05-09T10:02:00Z"),
            SessionAnswerRecord("s_1", "q_3", "short_answer", "\"ok\"", 0.5, 0.5, 1.0, listOf("死锁四个必要条件"), true, "2026-05-09T10:03:00Z"),
            SessionAnswerRecord("s_2", "q_1", "single_choice", "\"B\"", 1.0, 1.0, 1.0, listOf("PCB"), true, "2026-05-10T09:01:00Z"),
            SessionAnswerRecord("s_2", "q_2", "multiple_choice", "[\"A\",\"C\"]", 1.0, 1.0, 1.0, listOf("页表"), true, "2026-05-10T09:02:00Z")
        )
        val stats = listOf(
            QuestionStatRecord("test_course", "q_1", 2, 2, 0, 1.0, false, false),
            QuestionStatRecord("test_course", "q_2", 2, 1, 1, 1.0, false, false),
            QuestionStatRecord("test_course", "q_3", 1, 0, 1, 0.5, false, true)
        )

        val ov0 = StatsCalculator.computeActivityOverview(
            courses = listOf(course),
            sessions = sessions,
            answers = answers,
            stats = stats,
            dailyGoal = 2,
            dailyRotation = 0,
            weeklyRotation = 0,
            now = now
        )
        val ov1 = StatsCalculator.computeActivityOverview(
            courses = listOf(course),
            sessions = sessions,
            answers = answers,
            stats = stats,
            dailyGoal = 2,
            dailyRotation = 1,
            weeklyRotation = 1,
            now = now
        )

        assertEquals(2, ov0.currentStreak)
        assertEquals(2, ov0.longestStreak)
        assertEquals(2, ov0.todayQuestions)
        assertEquals(1, ov0.todaySessions)
        assertTrue(ov0.todayGoalMet)
        assertEquals(12, ov0.achievements.size)
        assertEquals(4, ov0.achievementGroups.daily.items.size)
        assertEquals(4, ov0.achievementGroups.weekly.items.size)
        assertTrue(
            ov0.achievementGroups.daily.items.map { it.id } != ov1.achievementGroups.daily.items.map { it.id },
            "Rotating daily quests must change the active slate"
        )

        val report = StatsCalculator.computeSessionReport(course, sessions[0], answers.take(3))
        assertEquals(1.5, report.earnedScore)
        assertEquals(50.0, report.percentage)
        assertEquals(1, report.correctCount)
        assertEquals(1, report.partialCount)
        assertEquals(1, report.wrongCount)
        assertEquals(2, report.wrongKnowledgePoints.size)
    }
}
