package com.studyflow.core.model

import com.studyflow.core.hash.HashUtils
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

object QuizTypeLabels {
    const val SINGLE_CHOICE = "single_choice"
    const val MULTIPLE_CHOICE = "multiple_choice"
    const val SHORT_ANSWER = "short_answer"
    const val CALCULATION = "calculation"
    const val CODING = "coding"

    val TYPE_ORDER: List<String> = listOf(
        SINGLE_CHOICE,
        MULTIPLE_CHOICE,
        SHORT_ANSWER,
        CALCULATION,
        CODING
    )

    val OBJECTIVE_TYPES: Set<String> = setOf(SINGLE_CHOICE, MULTIPLE_CHOICE)
    val SUBJECTIVE_TYPES: Set<String> = setOf(SHORT_ANSWER, CALCULATION, CODING)

    val LABELS: Map<String, String> = mapOf(
        SINGLE_CHOICE to "单选题",
        MULTIPLE_CHOICE to "多选题",
        SHORT_ANSWER to "简答与分析",
        CALCULATION to "综合计算",
        CODING to "PV/编程题"
    )

    fun labelOf(qType: String): String = LABELS[qType] ?: qType
}

@Serializable
data class CourseMeta(
    val id: String,
    val name: String,
    @SerialName("short_name") val shortName: String = id,
    val description: String = "",
    @SerialName("accent_color") val accentColor: String = "#2563EB",
    val icon: String = "book",
    val version: String = "1.0.0",
    val tags: List<String> = emptyList()
)

@Serializable
data class QuestionOption(
    val key: String,
    val text: String
)

@Serializable
data class Question(
    @SerialName("q_hash") val qHash: String,
    @SerialName("full_hash") val fullHash: String,
    val stem: String,
    val type: String,
    val module: String,
    val difficulty: String = "medium",
    val options: List<QuestionOption> = emptyList(),
    @SerialName("correct_answer") val correctAnswer: String = "",
    @SerialName("correct_answers") val correctAnswers: List<String> = emptyList(),
    val explanation: String = "",
    @SerialName("key_points") val keyPoints: List<String> = emptyList(),
    @SerialName("knowledge_points") val knowledgePoints: List<String> = emptyList(),
    val source: String = "",
    @SerialName("pack_id") val packId: String = "",
    val packs: List<String> = emptyList()
) {
    val typeLabel: String get() = QuizTypeLabels.labelOf(type)
    val isObjective: Boolean get() = type in QuizTypeLabels.OBJECTIVE_TYPES
    val isSubjective: Boolean get() = type in QuizTypeLabels.SUBJECTIVE_TYPES
}

@Serializable
data class QuestionPack(
    @SerialName("pack_id") val packId: String,
    @SerialName("rel_path") val relPath: String,
    val filename: String,
    val title: String,
    @SerialName("type_folder") val typeFolder: String = "",
    @SerialName("primary_type") val primaryType: String = "",
    val focus: String = "",
    val difficulty: String = "medium",
    val tags: List<String> = emptyList(),
    @SerialName("question_count") val questionCount: Int = 0,
    @SerialName("type_counts") val typeCounts: Map<String, Int> = emptyMap(),
    @SerialName("question_hashes") val questionHashes: List<String> = emptyList()
)

@Serializable
data class MaterialHeading(
    val id: String,
    val level: Int,
    val text: String,
    @SerialName("start_line") val startLine: Int
)

@Serializable
data class Material(
    @SerialName("rel_path") val relPath: String,
    val filename: String,
    val title: String,
    @SerialName("doc_hash") val docHash: String,
    @SerialName("full_hash") val fullHash: String,
    @SerialName("char_count") val charCount: Int,
    @SerialName("read_minutes") val readMinutes: Int,
    val markdown: String,
    val headings: List<MaterialHeading> = emptyList()
)

@Serializable
data class KnowledgeSection(
    @SerialName("doc_hash") val docHash: String,
    @SerialName("doc_title") val docTitle: String,
    val filename: String,
    @SerialName("heading_id") val headingId: String,
    val level: Int,
    @SerialName("heading_text") val headingText: String,
    val breadcrumb: List<String> = emptyList(),
    val markdown: String,
    @SerialName("start_line") val startLine: Int
)

@Serializable
data class KnowledgeTerm(
    val name: String,
    @SerialName("kp_hash") val kpHash: String,
    val aliases: List<String> = emptyList(),
    val regex: String = ""
)

@Serializable
data class KnowledgeMapEntry(
    val aliases: List<String> = emptyList(),
    val regex: String = "",
    @SerialName("preferred_docs") val preferredDocs: List<String> = emptyList()
)

@Serializable
data class KnowledgePointRef(
    val name: String,
    @SerialName("kp_hash") val kpHash: String
)

@Serializable
data class KnowledgeMatch(
    @SerialName("doc_hash") val docHash: String,
    @SerialName("doc_title") val docTitle: String,
    val filename: String,
    @SerialName("heading_id") val headingId: String,
    val level: Int,
    @SerialName("heading_text") val headingText: String,
    val breadcrumb: List<String> = emptyList(),
    @SerialName("start_line") val startLine: Int,
    val markdown: String,
    val score: Double
)

@Serializable
data class KnowledgeSearchResult(
    val query: String,
    val term: KnowledgeTerm? = null,
    val matches: List<KnowledgeMatch> = emptyList(),
    @SerialName("related_question_count") val relatedQuestionCount: Int = 0
)

@Serializable
data class CourseStorageStats(
    @SerialName("course_id") val courseId: String,
    @SerialName("total_bytes") val totalBytes: Long,
    @SerialName("file_count") val fileCount: Int
)

data class Course(
    val id: String,
    val metadata: CourseMeta,
    val materials: Map<String, Material>,
    val questions: Map<String, Question>,
    val knowledgeMap: Map<String, KnowledgeMapEntry>,
    val questionPacks: Map<String, QuestionPack> = emptyMap(),
    val sections: List<KnowledgeSection> = emptyList(),
    val terms: List<KnowledgeTerm> = emptyList(),
    val termsByName: Map<String, KnowledgeTerm> = emptyMap(),
    val courseHash: String = "",
    val diskBytes: Long = 0L
) {
    fun knowledgePoints(names: List<String>): List<KnowledgePointRef> {
        val points = LinkedHashMap<String, KnowledgePointRef>()
        for (name in names) {
            val term = termsByName[name.lowercase(Locale.ROOT)]
            val kpHash = term?.kpHash ?: HashUtils.computeKpHash(id, name)
            points[kpHash] = KnowledgePointRef(name = term?.name ?: name, kpHash = kpHash)
        }
        return points.values.toList()
    }

    fun orderedPacks(): List<QuestionPack> {
        val typeRank = QuizTypeLabels.TYPE_ORDER.withIndex().associate { (i, t) -> t to i }
        return questionPacks.values.sortedWith(
            compareBy(
                { typeRank[it.primaryType.ifBlank { it.typeFolder }] ?: QuizTypeLabels.TYPE_ORDER.size },
                { it.relPath }
            )
        )
    }
}

@Serializable
data class QuizConfig(
    val mode: String = "random",
    @SerialName("total_count") val totalCount: Int = 15,
    @SerialName("type_quotas") val typeQuotas: Map<String, Int> = emptyMap(),
    @SerialName("allowed_types") val allowedTypes: List<String> = emptyList(),
    val modules: List<String> = emptyList(),
    @SerialName("pack_ids") val packIds: List<String> = emptyList(),
    val strategy: String = "all_random",
    @SerialName("shuffle_options") val shuffleOptions: Boolean = true,
    @SerialName("source_session_id") val sourceSessionId: String? = null
)

@Serializable
data class AnswerGradeResult(
    @SerialName("q_hash") val qHash: String,
    @SerialName("q_type") val qType: String,
    @SerialName("is_correct") val isCorrect: Double,
    @SerialName("earned_score") val earnedScore: Double,
    @SerialName("max_score") val maxScore: Double = 1.0,
    @SerialName("normalized_answer") val normalizedAnswer: String = "",
    @SerialName("normalized_answers") val normalizedAnswers: List<String> = emptyList(),
    @SerialName("in_mistake_book") val inMistakeBook: Boolean
)

@Serializable
data class SessionRecord(
    @SerialName("session_id") val sessionId: String,
    @SerialName("course_id") val courseId: String,
    val mode: String,
    @SerialName("config_json") val configJson: String = "{}",
    @SerialName("question_hashes") val questionHashes: List<String> = emptyList(),
    @SerialName("option_orders") val optionOrders: Map<String, List<String>> = emptyMap(),
    val status: String = "in_progress",
    @SerialName("total_questions") val totalQuestions: Int = 0,
    @SerialName("earned_score") val earnedScore: Double = 0.0,
    @SerialName("max_score") val maxScore: Double = 0.0,
    @SerialName("started_at") val startedAt: String = "",
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("duration_sec") val durationSec: Int = 0
)

@Serializable
data class SessionAnswerRecord(
    @SerialName("session_id") val sessionId: String,
    @SerialName("q_hash") val qHash: String,
    @SerialName("q_type") val qType: String,
    @SerialName("user_answer_json") val userAnswerJson: String = "\"\"",
    @SerialName("is_correct") val isCorrect: Double = 0.0,
    @SerialName("earned_score") val earnedScore: Double = 0.0,
    @SerialName("max_score") val maxScore: Double = 1.0,
    @SerialName("knowledge_points") val knowledgePoints: List<String> = emptyList(),
    val locked: Boolean = true,
    @SerialName("answered_at") val answeredAt: String = "",
    @SerialName("time_spent_sec") val timeSpentSec: Int = 0
)

@Serializable
data class QuestionStatRecord(
    @SerialName("course_id") val courseId: String,
    @SerialName("q_hash") val qHash: String,
    val attempts: Int = 0,
    @SerialName("correct_count") val correctCount: Int = 0,
    @SerialName("wrong_count") val wrongCount: Int = 0,
    @SerialName("last_result") val lastResult: Double? = null,
    @SerialName("is_bookmarked") val isBookmarked: Boolean = false,
    @SerialName("in_mistake_book") val inMistakeBook: Boolean = false,
    @SerialName("last_practiced_at") val lastPracticedAt: String? = null
)

@Serializable
data class ReadingProgressRecord(
    @SerialName("course_id") val courseId: String,
    @SerialName("doc_hash") val docHash: String,
    @SerialName("scroll_ratio") val scrollRatio: Double = 0.0,
    @SerialName("last_heading_id") val lastHeadingId: String? = null,
    @SerialName("updated_at") val updatedAt: String = ""
)

@Serializable
data class HeatmapCourseSlice(
    val id: String,
    val name: String,
    val questions: Int
)

@Serializable
data class HeatmapCell(
    val date: String,
    val weekday: Int,
    val sessions: Int,
    val questions: Int,
    val accuracy: Double,
    val level: Int,
    @SerialName("accuracy_level") val accuracyLevel: Int,
    val courses: List<HeatmapCourseSlice> = emptyList()
)

@Serializable
data class DailyTrendPoint(
    val date: String,
    val label: String,
    val questions: Int,
    val sessions: Int,
    val accuracy: Double? = null
)

@Serializable
data class AchievementItem(
    val id: String,
    val category: String,
    val title: String,
    val desc: String,
    val icon: String,
    val xp: Int,
    val unit: String = "",
    val unlocked: Boolean,
    val progress: Int,
    val target: Int,
    @SerialName("progress_pct") val progressPct: Int
)

@Serializable
data class AchievementGroup(
    @SerialName("period_key") val periodKey: String,
    val label: String,
    @SerialName("reset_hint") val resetHint: String,
    @SerialName("seconds_until_reset") val secondsUntilReset: Long? = null,
    val rotation: Int = 0,
    @SerialName("completed_count") val completedCount: Int,
    @SerialName("total_count") val totalCount: Int,
    val items: List<AchievementItem>
)

@Serializable
data class XpLevelInfo(
    @SerialName("total_xp") val totalXp: Int,
    val level: Int,
    val title: String,
    @SerialName("current_level_xp") val currentLevelXp: Int,
    @SerialName("next_level_xp") val nextLevelXp: Int,
    @SerialName("progress_pct") val progressPct: Int
)

@Serializable
data class AchievementGroups(
    val daily: AchievementGroup,
    val weekly: AchievementGroup,
    val milestone: AchievementGroup,
    val xp: XpLevelInfo
)

@Serializable
data class ModuleOverviewStat(
    val name: String,
    val total: Int,
    val attempted: Int,
    @SerialName("coverage_pct") val coveragePct: Double,
    @SerialName("accuracy_pct") val accuracyPct: Double? = null
)

@Serializable
data class CourseOverviewStat(
    val id: String,
    val name: String,
    @SerialName("short_name") val shortName: String,
    @SerialName("accent_color") val accentColor: String,
    @SerialName("total_questions") val totalQuestions: Int,
    @SerialName("attempted_unique") val attemptedUnique: Int,
    @SerialName("coverage_pct") val coveragePct: Double,
    @SerialName("total_attempts") val totalAttempts: Int,
    @SerialName("correct_attempts") val correctAttempts: Int,
    @SerialName("accuracy_pct") val accuracyPct: Double? = null,
    @SerialName("completed_sessions") val completedSessions: Int,
    @SerialName("mistake_count") val mistakeCount: Int,
    @SerialName("last_active_date") val lastActiveDate: String? = null,
    val modules: List<ModuleOverviewStat> = emptyList()
)

@Serializable
data class ActivityOverview(
    @SerialName("selected_year") val selectedYear: Int? = null,
    @SerialName("available_years") val availableYears: List<Int> = emptyList(),
    @SerialName("today_date") val todayDate: String,
    @SerialName("daily_goal") val dailyGoal: Int,
    @SerialName("today_questions") val todayQuestions: Int,
    @SerialName("today_sessions") val todaySessions: Int,
    @SerialName("today_accuracy") val todayAccuracy: Double,
    @SerialName("today_goal_met") val todayGoalMet: Boolean,
    @SerialName("today_goal_pct") val todayGoalPct: Int,
    @SerialName("current_streak") val currentStreak: Int,
    @SerialName("longest_streak") val longestStreak: Int,
    @SerialName("active_days") val activeDays: Int,
    @SerialName("total_sessions") val totalSessions: Int,
    @SerialName("total_answered") val totalAnswered: Int,
    @SerialName("overall_accuracy") val overallAccuracy: Double,
    @SerialName("total_duration_sec") val totalDurationSec: Int,
    @SerialName("period_questions") val periodQuestions: Int,
    @SerialName("period_sessions") val periodSessions: Int,
    @SerialName("courses_practiced") val coursesPracticed: Int,
    val heatmap: List<HeatmapCell> = emptyList(),
    @SerialName("recent_14_days") val recent14Days: List<DailyTrendPoint> = emptyList(),
    @SerialName("courses_overview") val coursesOverview: List<CourseOverviewStat> = emptyList(),
    val achievements: List<AchievementItem> = emptyList(),
    @SerialName("achievement_groups") val achievementGroups: AchievementGroups
)

@Serializable
data class ReportWrongKp(
    val name: String,
    @SerialName("kp_hash") val kpHash: String,
    @SerialName("error_count") val errorCount: Int,
    @SerialName("share_pct") val sharePct: Double
)

@Serializable
data class ReportTypeBreakdown(
    val type: String,
    val label: String,
    val total: Int,
    val earned: Double,
    @SerialName("max_score") val maxScore: Double,
    @SerialName("accuracy_pct") val accuracyPct: Double
)

@Serializable
data class ReportModuleBreakdown(
    val module: String,
    val total: Int,
    val earned: Double,
    @SerialName("max_score") val maxScore: Double,
    @SerialName("accuracy_pct") val accuracyPct: Double
)

@Serializable
data class ReportQuestionItem(
    val index: Int,
    @SerialName("q_hash") val qHash: String,
    val type: String,
    @SerialName("type_label") val typeLabel: String,
    val module: String,
    val difficulty: String,
    val stem: String,
    val options: List<QuestionOption>? = null,
    val source: String = "",
    @SerialName("is_bookmarked") val isBookmarked: Boolean = false,
    @SerialName("in_mistake_book") val inMistakeBook: Boolean = false,
    val locked: Boolean = false,
    @SerialName("user_answer_json") val userAnswerJson: String? = null,
    @SerialName("is_correct") val isCorrect: Double? = null,
    @SerialName("earned_score") val earnedScore: Double? = null,
    @SerialName("max_score") val maxScore: Double = 1.0,
    @SerialName("time_spent_sec") val timeSpentSec: Int = 0,
    @SerialName("correct_answer") val correctAnswer: String? = null,
    @SerialName("correct_answers") val correctAnswers: List<String>? = null,
    val explanation: String? = null,
    @SerialName("key_points") val keyPoints: List<String>? = null,
    @SerialName("knowledge_points") val knowledgePoints: List<KnowledgePointRef>? = null
)

@Serializable
data class CourseReport(
    @SerialName("session_id") val sessionId: String,
    @SerialName("course_id") val courseId: String,
    @SerialName("course_name") val courseName: String,
    val mode: String,
    val status: String,
    @SerialName("total_questions") val totalQuestions: Int,
    @SerialName("answered_count") val answeredCount: Int,
    @SerialName("correct_count") val correctCount: Int,
    @SerialName("partial_count") val partialCount: Int,
    @SerialName("wrong_count") val wrongCount: Int,
    @SerialName("unanswered_count") val unansweredCount: Int,
    @SerialName("earned_score") val earnedScore: Double,
    @SerialName("max_score") val maxScore: Double,
    val percentage: Double,
    @SerialName("duration_sec") val durationSec: Int,
    @SerialName("started_at") val startedAt: String,
    @SerialName("completed_at") val completedAt: String? = null,
    @SerialName("wrong_knowledge_points") val wrongKnowledgePoints: List<ReportWrongKp> = emptyList(),
    @SerialName("type_breakdown") val typeBreakdown: List<ReportTypeBreakdown> = emptyList(),
    @SerialName("module_breakdown") val moduleBreakdown: List<ReportModuleBreakdown> = emptyList(),
    val items: List<ReportQuestionItem> = emptyList()
)

@Serializable
data class SyncConfig(
    val repo: String = "Mrapple051108/StudyFlow",
    val branch: String = "main",
    @SerialName("mirror_prefix") val mirrorPrefix: String = "",
    @SerialName("proxy_url") val proxyUrl: String = "",
    @SerialName("use_system_proxy") val useSystemProxy: Boolean = true,
    @SerialName("has_token") val hasToken: Boolean = false
)

@Serializable
data class DeprecatedFileEntry(
    val path: String,
    val sha256: String
)

@Serializable
data class RemoteFileEntry(
    val kind: String = "asset",
    val sha256: String = "",
    @SerialName("git_sha") val gitSha: String = "",
    val size: Long = 0L,
    val title: String = "",
    @SerialName("doc_hash") val docHash: String = "",
    @SerialName("pack_id") val packId: String = "",
    @SerialName("type_folder") val typeFolder: String = "",
    @SerialName("primary_type") val primaryType: String = "",
    val focus: String = "",
    val difficulty: String = "",
    val tags: List<String> = emptyList(),
    @SerialName("question_count") val questionCount: Int? = null,
    @SerialName("question_hashes") val questionHashes: List<String>? = null
)

@Serializable
data class RemoteCourseEntry(
    val id: String,
    val name: String = "",
    @SerialName("short_name") val shortName: String = "",
    val description: String = "",
    @SerialName("accent_color") val accentColor: String = "",
    val tags: List<String> = emptyList(),
    val version: String = "",
    @SerialName("course_hash") val courseHash: String = "",
    @SerialName("course_full_hash") val courseFullHash: String = "",
    @SerialName("material_count") val materialCount: Int = 0,
    @SerialName("question_count") val questionCount: Int? = null,
    @SerialName("type_counts") val typeCounts: Map<String, Int> = emptyMap(),
    @SerialName("total_bytes") val totalBytes: Long = 0L,
    val files: Map<String, RemoteFileEntry> = emptyMap(),
    @SerialName("deprecated_files") val deprecatedFiles: List<DeprecatedFileEntry> = emptyList()
)

@Serializable
data class RemoteManifest(
    @SerialName("schema_version") val schemaVersion: Int = 1,
    @SerialName("generated_at") val generatedAt: String = "",
    val courses: List<RemoteCourseEntry> = emptyList()
)

@Serializable
data class SyncState(
    val repo: String = "",
    val branch: String = "",
    @SerialName("synced_at") val syncedAt: String = "",
    @SerialName("course_hash") val courseHash: String = "",
    val files: Map<String, String> = emptyMap()
)

@Serializable
data class FileDiff(
    val path: String,
    val kind: String,
    val status: String,
    val downloadable: Boolean,
    @SerialName("default_selected") val defaultSelected: Boolean,
    @SerialName("remote_sha256") val remoteSha256: String = "",
    @SerialName("local_sha256") val localSha256: String = "",
    @SerialName("base_sha256") val baseSha256: String = "",
    val size: Long = 0L,
    @SerialName("remote_size") val remoteSize: Long = 0L,
    @SerialName("local_size") val localSize: Long = 0L,
    @SerialName("pack_id") val packId: String = "",
    val title: String = "",
    @SerialName("type_folder") val typeFolder: String = "",
    @SerialName("primary_type") val primaryType: String = "",
    val focus: String = "",
    val difficulty: String = "",
    val tags: List<String> = emptyList(),
    @SerialName("question_count") val questionCount: Int? = null
)

@Serializable
data class CourseDiffSummary(
    @SerialName("files_to_add") val filesToAdd: Int = 0,
    @SerialName("files_to_update") val filesToUpdate: Int = 0,
    @SerialName("files_conflict") val filesConflict: Int = 0,
    @SerialName("files_unchanged") val filesUnchanged: Int = 0,
    @SerialName("files_local_only") val filesLocalOnly: Int = 0,
    @SerialName("questions_added") val questionsAdded: Int = 0,
    @SerialName("questions_removed") val questionsRemoved: Int = 0,
    @SerialName("download_bytes") val downloadBytes: Long = 0L
)

@Serializable
data class CourseDiff(
    val id: String,
    val name: String,
    @SerialName("short_name") val shortName: String,
    val description: String = "",
    @SerialName("accent_color") val accentColor: String = "#2563EB",
    val tags: List<String> = emptyList(),
    val version: String = "",
    val status: String,
    val installed: Boolean,
    @SerialName("remote_course_hash") val remoteCourseHash: String = "",
    @SerialName("local_course_hash") val localCourseHash: String = "",
    @SerialName("remote_material_count") val remoteMaterialCount: Int = 0,
    @SerialName("local_material_count") val localMaterialCount: Int = 0,
    @SerialName("remote_question_count") val remoteQuestionCount: Int? = null,
    @SerialName("local_question_count") val localQuestionCount: Int = 0,
    @SerialName("synced_at") val syncedAt: String = "",
    @SerialName("diff_summary") val diffSummary: CourseDiffSummary,
    val files: List<FileDiff> = emptyList()
)

@Serializable
data class SyncSummary(
    @SerialName("total_remote") val totalRemote: Int = 0,
    @SerialName("not_installed") val notInstalled: Int = 0,
    @SerialName("up_to_date") val upToDate: Int = 0,
    @SerialName("update_available") val updateAvailable: Int = 0,
    @SerialName("local_modified") val localModified: Int = 0,
    @SerialName("local_only") val localOnly: Int = 0
)

@Serializable
data class SyncCheckResult(
    val source: String,
    val repo: String,
    val branch: String,
    @SerialName("checked_at") val checkedAt: String,
    @SerialName("manifest_generated_at") val manifestGeneratedAt: String = "",
    val summary: SyncSummary,
    val courses: List<CourseDiff> = emptyList()
)
