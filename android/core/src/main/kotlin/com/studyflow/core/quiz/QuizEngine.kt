package com.studyflow.core.quiz

import com.studyflow.core.loader.CourseLoader
import com.studyflow.core.model.AnswerGradeResult
import com.studyflow.core.model.Course
import com.studyflow.core.model.Question
import com.studyflow.core.model.QuestionOption
import com.studyflow.core.model.QuestionStatRecord
import com.studyflow.core.model.QuizConfig
import com.studyflow.core.model.QuizTypeLabels
import java.util.Locale
import kotlin.random.Random

object QuizEngine {

    private fun prioritizePool(
        pool: List<Question>,
        statsMap: Map<String, QuestionStatRecord>,
        strategy: String,
        rng: Random
    ): List<Question> {
        val items = pool.toMutableList()
        items.shuffle(rng)
        return when (strategy) {
            "unseen_first" -> items.sortedBy { statsMap[it.qHash]?.attempts ?: 0 }
            "mistakes_only" -> items.filter { statsMap[it.qHash]?.inMistakeBook == true }
            "wrong_first", "weak_first" -> items.sortedWith(
                compareBy(
                    { q ->
                        val st = statsMap[q.qHash]
                        when {
                            st == null -> 1
                            st.inMistakeBook -> 0
                            else -> 1
                        }
                    },
                    { q ->
                        val st = statsMap[q.qHash]
                        if (st == null) -0.5 else if (st.attempts > 0) -(st.wrongCount.toDouble() / st.attempts) else 0.0
                    },
                    { q -> -(statsMap[q.qHash]?.wrongCount ?: 0) }
                )
            )
            else -> items
        }
    }

    fun selectQuestions(
        course: Course,
        config: QuizConfig,
        statsMap: Map<String, QuestionStatRecord>,
        sourceWrongHashes: List<String> = emptyList(),
        rng: Random = Random.Default
    ): List<Question> {
        var allQuestions = course.questions.values.toList()
        if (config.packIds.isNotEmpty()) {
            val packSet = config.packIds.toSet()
            allQuestions = allQuestions.filter { q -> q.packs.any { it in packSet } }
        }
        if (config.modules.isNotEmpty()) {
            val modSet = config.modules.toSet()
            allQuestions = allQuestions.filter { it.module in modSet }
        }
        if (config.allowedTypes.isNotEmpty()) {
            val typeSet = config.allowedTypes.toSet()
            allQuestions = allQuestions.filter { it.type in typeSet }
        }

        val selected = mutableListOf<Question>()
        when (config.mode) {
            "retry_session" -> {
                selected.addAll(sourceWrongHashes.mapNotNull { course.questions[it] })
                selected.shuffle(rng)
            }
            "mistakes" -> {
                val mistakePool = allQuestions
                    .filter { statsMap[it.qHash]?.inMistakeBook == true }
                    .toMutableList()
                mistakePool.shuffle(rng)
                val limit = if (config.totalCount > 0) config.totalCount else mistakePool.size
                selected.addAll(mistakePool.take(limit))
            }
            "custom" -> {
                val pickedHashes = mutableSetOf<String>()
                for ((qType, count) in config.typeQuotas) {
                    if (count <= 0) continue
                    val typePool = allQuestions.filter { it.type == qType && it.qHash !in pickedHashes }
                    val ordered = prioritizePool(typePool, statsMap, config.strategy, rng)
                    val chosen = ordered.take(count)
                    for (q in chosen) {
                        pickedHashes.add(q.qHash)
                        selected.add(q)
                    }
                }
                selected.shuffle(rng)
            }
            else -> { // random
                val ordered = prioritizePool(allQuestions, statsMap, config.strategy, rng)
                val limit = maxOf(1, config.totalCount)
                selected.addAll(ordered.take(limit).shuffled(rng))
            }
        }
        return selected
    }

    fun buildOptionOrders(
        questions: List<Question>,
        shuffleOptions: Boolean,
        rng: Random = Random.Default
    ): Map<String, List<String>> {
        if (!shuffleOptions) return emptyMap()
        val orders = LinkedHashMap<String, List<String>>()
        for (q in questions) {
            if (q.isObjective && q.options.isNotEmpty()) {
                val keys = q.options.map { it.key }.toMutableList()
                keys.shuffle(rng)
                orders[q.qHash] = keys
            }
        }
        return orders
    }

    data class MappedQuestionOptions(
        val options: List<QuestionOption>,
        val correctAnswer: String,
        val correctAnswers: List<String>
    )

    fun mapOptionsAndAnswer(
        question: Question,
        optionOrder: List<String>?
    ): MappedQuestionOptions {
        if (!question.isObjective || question.options.isEmpty()) {
            return MappedQuestionOptions(
                options = emptyList(),
                correctAnswer = question.correctAnswer,
                correctAnswers = question.correctAnswers
            )
        }
        if (optionOrder.isNullOrEmpty()) {
            return MappedQuestionOptions(
                options = question.options,
                correctAnswer = question.correctAnswer,
                correctAnswers = question.correctAnswers
            )
        }
        val byOrig = question.options.associateBy { it.key }
        val mappedOptions = mutableListOf<QuestionOption>()
        val origToNew = LinkedHashMap<String, String>()
        var idx = 0
        for (origKey in optionOrder) {
            val origOpt = byOrig[origKey] ?: continue
            val newKey = CourseLoader.optionKey(idx++)
            origToNew[origKey] = newKey
            mappedOptions.add(QuestionOption(key = newKey, text = origOpt.text))
        }

        return if (question.type == QuizTypeLabels.SINGLE_CHOICE) {
            val origAns = question.correctAnswer.trim().uppercase(Locale.ROOT)
            MappedQuestionOptions(
                options = mappedOptions,
                correctAnswer = origToNew[origAns] ?: origAns,
                correctAnswers = emptyList()
            )
        } else {
            val mappedList = question.correctAnswers
                .map { origToNew[it] ?: it }
                .sorted()
            MappedQuestionOptions(
                options = mappedOptions,
                correctAnswer = mappedList.joinToString(""),
                correctAnswers = mappedList
            )
        }
    }

    fun parseSelfGrade(raw: String?): Double {
        if (raw == null) {
            throw IllegalArgumentException("主观题自评等级无效，仅支持 correct/partial/wrong 或 1.0/0.5/0.0")
        }
        return when (raw.trim().lowercase(Locale.ROOT)) {
            "correct", "1", "1.0" -> 1.0
            "partial", "0.5" -> 0.5
            "wrong", "0", "0.0" -> 0.0
            else -> throw IllegalArgumentException("主观题自评等级无效：$raw")
        }
    }

    /**
     * Auto-graduates out of mistake book when answered 100% right.
     */
    fun nextMistakeBookFlag(isCorrect: Double): Boolean = isCorrect < 1.0

    fun gradeAnswer(
        question: Question,
        userAnswer: String? = null,
        userAnswers: List<String>? = null,
        selfGrade: String? = null,
        optionOrder: List<String>? = null
    ): AnswerGradeResult {
        val mapped = mapOptionsAndAnswer(question, optionOrder)
        return when (question.type) {
            QuizTypeLabels.SINGLE_CHOICE -> {
                val normalized = userAnswer?.trim()?.uppercase(Locale.ROOT).orEmpty()
                require(normalized.isNotEmpty()) { "请选择一个选项" }
                val score = if (normalized == mapped.correctAnswer.trim().uppercase(Locale.ROOT)) 1.0 else 0.0
                AnswerGradeResult(
                    qHash = question.qHash,
                    qType = question.type,
                    isCorrect = score,
                    earnedScore = score,
                    maxScore = 1.0,
                    normalizedAnswer = normalized,
                    inMistakeBook = nextMistakeBookFlag(score)
                )
            }
            QuizTypeLabels.MULTIPLE_CHOICE -> {
                val picks = when {
                    !userAnswers.isNullOrEmpty() -> userAnswers
                        .map { it.trim().uppercase(Locale.ROOT) }
                        .filter { it.isNotEmpty() }
                        .toSortedSet()
                        .toList()
                    !userAnswer.isNullOrBlank() -> userAnswer
                        .replace(",", " ")
                        .replace("，", " ")
                        .replace("、", " ")
                        .split(Regex("\\s+"))
                        .map { it.trim().uppercase(Locale.ROOT) }
                        .filter { it.isNotEmpty() }
                        .toSortedSet()
                        .toList()
                    else -> emptyList()
                }
                require(picks.isNotEmpty()) { "请至少选择一个选项" }
                val expectedSet = mapped.correctAnswers
                    .map { it.trim().uppercase(Locale.ROOT) }
                    .toSet()
                val score = if (picks.toSet() == expectedSet) 1.0 else 0.0
                AnswerGradeResult(
                    qHash = question.qHash,
                    qType = question.type,
                    isCorrect = score,
                    earnedScore = score,
                    maxScore = 1.0,
                    normalizedAnswer = picks.joinToString(""),
                    normalizedAnswers = picks,
                    inMistakeBook = nextMistakeBookFlag(score)
                )
            }
            in QuizTypeLabels.SUBJECTIVE_TYPES -> {
                val score = parseSelfGrade(selfGrade)
                AnswerGradeResult(
                    qHash = question.qHash,
                    qType = question.type,
                    isCorrect = score,
                    earnedScore = score,
                    maxScore = 1.0,
                    normalizedAnswer = userAnswer.orEmpty(),
                    inMistakeBook = nextMistakeBookFlag(score)
                )
            }
            else -> throw IllegalArgumentException("不支持的题型: ${question.type}")
        }
    }
}
