package com.studyflow.core.loader

import com.studyflow.core.hash.HashUtils
import com.studyflow.core.knowledge.KnowledgeIndex
import com.studyflow.core.model.Course
import com.studyflow.core.model.CourseMeta
import com.studyflow.core.model.CourseStorageStats
import com.studyflow.core.model.KnowledgeMapEntry
import com.studyflow.core.model.Material
import com.studyflow.core.model.Question
import com.studyflow.core.model.QuestionOption
import com.studyflow.core.model.QuestionPack
import com.studyflow.core.model.QuizTypeLabels
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.Locale
import kotlin.math.max

object CourseLoader {
    val KNOWN_TYPE_FOLDERS: Set<String> = setOf(
        QuizTypeLabels.SINGLE_CHOICE,
        QuizTypeLabels.MULTIPLE_CHOICE,
        QuizTypeLabels.SHORT_ANSWER,
        QuizTypeLabels.CALCULATION,
        QuizTypeLabels.CODING
    )

    private val NON_SLUG_CHARS = Regex("[^\\p{L}\\p{N}_\\-]+")
    private val MULTI_KEY_SEPARATORS = listOf(",", "，", "、", ";", "；")
    private val UTF8_BOM_BYTES = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    internal fun decodeUtf8Sig(raw: ByteArray): String {
        val offset = if (
            raw.size >= 3 &&
            raw[0] == UTF8_BOM_BYTES[0] &&
            raw[1] == UTF8_BOM_BYTES[1] &&
            raw[2] == UTF8_BOM_BYTES[2]
        ) 3 else 0
        return String(raw, offset, raw.size - offset, Charsets.UTF_8)
    }

    private data class ParsedQuestionFile(
        val file: File,
        val relPath: String,
        val payload: JsonElement
    )

    internal fun parseJsonElement(raw: ByteArray, fileName: String): JsonElement {
        val text = decodeUtf8Sig(raw)
        return try {
            jsonParser.parseToJsonElement(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("$fileName 包含无效的 JSON 或 UTF-8 内容", e)
        }
    }

    internal fun readJsonElement(file: File): JsonElement {
        return parseJsonElement(file.readBytes(), file.name)
    }

    internal fun relativePosixPath(root: File, target: File): String {
        return root.toPath().toAbsolutePath().normalize()
            .relativize(target.toPath().toAbsolutePath().normalize())
            .toString()
            .replace('\\', '/')
    }

    internal fun extractStrings(element: JsonElement?): List<String> {
        val rawItems: List<JsonElement> = when (element) {
            is JsonPrimitive -> if (element.isString) listOf(element) else emptyList()
            is JsonArray -> element
            else -> emptyList()
        }
        val result = LinkedHashSet<String>()
        for (item in rawItems) {
            if (item is JsonPrimitive && item.isString) {
                val content = item.content
                if (content.isNotBlank()) {
                    result.add(HashUtils.normalizeText(content))
                }
            }
        }
        return result.toList()
    }

    private fun primitiveString(element: JsonElement?): String {
        if (element == null || element is JsonNull) return ""
        return when (element) {
            is JsonPrimitive -> element.content
            else -> element.toString()
        }
    }

    fun optionKey(index: Int): String {
        var idx = index + 1
        val sb = StringBuilder()
        while (idx > 0) {
            val rem = (idx - 1) % 26
            idx = (idx - 1) / 26
            sb.append(('A'.code + rem).toChar())
        }
        return sb.reverse().toString()
    }

    internal fun parseOptions(element: JsonElement?): List<QuestionOption> {
        if (element == null || element is JsonNull) return emptyList()
        val list: List<JsonElement> = when (element) {
            is JsonObject -> element.entries.map { (k, v) ->
                JsonObject(mapOf("key" to JsonPrimitive(k), "text" to v))
            }
            is JsonArray -> element
            else -> return emptyList()
        }
        return list.mapIndexed { index, option ->
            var key = optionKey(index)
            val text: String
            if (option is JsonObject) {
                val rawKey = primitiveString(option["key"]).trim()
                if (rawKey.isNotEmpty()) key = rawKey.uppercase(Locale.ROOT)
                text = primitiveString(option["text"]).trim()
            } else {
                text = primitiveString(option).trim()
            }
            QuestionOption(key = key, text = text)
        }
    }

    internal fun parseMultipleKeys(element: JsonElement?, optionKeys: Set<String>): List<String> {
        if (element == null || element is JsonNull) return emptyList()
        return when {
            element is JsonPrimitive && element.isString -> {
                var value = element.content.trim().uppercase(Locale.ROOT)
                if (value in optionKeys) return listOf(value)
                for (sep in MULTI_KEY_SEPARATORS) {
                    value = value.replace(sep, " ")
                }
                val words = value.split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (words.size == 1 && words[0].all { it.toString() in optionKeys }) {
                    words[0].map { it.toString() }
                } else {
                    words
                }
            }
            element is JsonArray -> element.map { primitiveString(it).trim().uppercase(Locale.ROOT) }
            else -> emptyList()
        }
    }

    internal fun slugPackId(relPath: String): String {
        var slug = relPath.replace('\\', '/')
        if (slug.startsWith("questions/")) {
            slug = slug.removePrefix("questions/")
        }
        if (slug.lowercase(Locale.ROOT).endsWith(".json")) {
            slug = slug.dropLast(5)
        }
        slug = slug.replace("/", "__")
        slug = slug.replace(NON_SLUG_CHARS, "_").trim('_')
        return slug.ifEmpty { "pack" }
    }

    private fun parseMaterial(file: File, relPath: String, raw: ByteArray): Material {
        val markdown = decodeUtf8Sig(raw).replace("\r\n", "\n").replace("\r", "\n")
        val (docHash, fullHash) = HashUtils.computeDocHash(relPath, raw)
        val headings = KnowledgeIndex.markdownHeadings(markdown)
        val title = headings.firstOrNull { it.level == 1 }?.text ?: file.nameWithoutExtension
        val readMinutes = max(1, Math.rint(markdown.length / 450.0).toInt())
        return Material(
            relPath = relPath,
            filename = file.name,
            title = title,
            docHash = docHash,
            fullHash = fullHash,
            charCount = markdown.length,
            readMinutes = readMinutes,
            markdown = markdown,
            headings = headings
        )
    }

    private fun buildQuestionsFromPayloads(
        parsedFiles: List<ParsedQuestionFile>,
        courseId: String
    ): Pair<Map<String, Question>, Map<String, QuestionPack>> {
        val questions = LinkedHashMap<String, Question>()
        val packs = LinkedHashMap<String, QuestionPack>()
        val sortedFiles = parsedFiles.sortedWith(
            compareBy(
                { item -> if (item.relPath.split('/').size >= 3) 0 else 1 },
                { item -> item.relPath }
            )
        )

        for ((file, relPath, payload) in sortedFiles) {
            val relParts = relPath.split('/')
            val typeFolder = if (relParts.size >= 3) relParts[1] else ""

            val isObj = payload is JsonObject
            val obj = payload as? JsonObject
            val rows = (if (isObj) obj?.get("questions") else payload) as? JsonArray
                ?: throw IllegalArgumentException("${file.name} 缺少题目数组")

            var defaultType = if (isObj) primitiveString(obj?.get("type")).trim().lowercase(Locale.ROOT) else ""
            if (defaultType.isEmpty() && typeFolder in KNOWN_TYPE_FOLDERS) {
                defaultType = typeFolder
            }

            val rawPackId = if (isObj) primitiveString(obj?.get("pack_id")).trim() else ""
            val basePackId = rawPackId.ifEmpty { slugPackId(relPath) }
            var packId = basePackId
            var suffix = 2
            while (packId in packs) {
                packId = "${basePackId}_$suffix"
                suffix++
            }

            val title = (if (isObj) primitiveString(obj?.get("title")).trim() else "")
                .ifEmpty { file.nameWithoutExtension }
            val focus = if (isObj) primitiveString(obj?.get("focus")).trim() else ""
            val difficulty = (if (isObj) primitiveString(obj?.get("difficulty")).trim().lowercase(Locale.ROOT) else "")
                .ifEmpty { "medium" }
            val tags = if (isObj) extractStrings(obj?.get("tags")) else emptyList()
            val packModule = if (isObj) primitiveString(obj?.get("module")).takeIf { it.isNotBlank() } else null

            val packHashesSeen = mutableSetOf<String>()
            val packHashes = mutableListOf<String>()
            val packTypeCounts = sortedMapOf<String, Int>()

            for (rowEl in rows) {
                val row = rowEl as? JsonObject
                    ?: throw IllegalArgumentException("${file.name} 包含无效题目")
                val stem = primitiveString(row["stem"]).trim()
                val qType = primitiveString(row["type"]).trim().lowercase(Locale.ROOT)
                    .ifEmpty { defaultType }
                if (stem.isEmpty() || qType.isEmpty()) {
                    throw IllegalArgumentException("${file.name} 中的题目缺少题干或题型")
                }
                val options = parseOptions(row["options"])
                val rawAnswer = row["answer"] ?: row["correct_answer"]

                val correctAnswerStr: String
                val correctAnswersList: List<String>
                when (qType) {
                    QuizTypeLabels.SINGLE_CHOICE -> {
                        correctAnswerStr = primitiveString(rawAnswer).trim().uppercase(Locale.ROOT)
                        correctAnswersList = emptyList()
                    }
                    QuizTypeLabels.MULTIPLE_CHOICE -> {
                        val keys = parseMultipleKeys(rawAnswer, options.map { it.key }.toSet())
                        correctAnswersList = keys
                        correctAnswerStr = keys.joinToString("")
                    }
                    else -> {
                        correctAnswerStr = primitiveString(rawAnswer)
                        correctAnswersList = emptyList()
                    }
                }

                val (qHash, fullHash) = HashUtils.computeQuestionHash(courseId, qType, stem, options)
                val existing = questions[qHash]
                if (existing == null) {
                    val modRaw = primitiveString(row["module"]).takeIf { it.isNotBlank() }
                        ?: packModule
                        ?: file.nameWithoutExtension
                    questions[qHash] = Question(
                        qHash = qHash,
                        fullHash = fullHash,
                        stem = stem,
                        type = qType,
                        module = HashUtils.normalizeText(modRaw),
                        difficulty = primitiveString(row["difficulty"]).ifBlank { "medium" },
                        options = options,
                        correctAnswer = correctAnswerStr,
                        correctAnswers = correctAnswersList,
                        explanation = primitiveString(row["explanation"]),
                        keyPoints = extractStrings(row["key_points"]),
                        knowledgePoints = extractStrings(row["knowledge_points"]),
                        source = primitiveString(row["source"]),
                        packId = packId,
                        packs = listOf(packId)
                    )
                } else if (packId !in existing.packs) {
                    questions[qHash] = existing.copy(packs = existing.packs + packId)
                }

                if (packHashesSeen.add(qHash)) {
                    packHashes.add(qHash)
                    packTypeCounts[qType] = (packTypeCounts[qType] ?: 0) + 1
                }
            }

            var primaryType = defaultType
            if (primaryType.isEmpty() && typeFolder in KNOWN_TYPE_FOLDERS) {
                primaryType = typeFolder
            }
            if (primaryType.isEmpty() && packTypeCounts.isNotEmpty()) {
                primaryType = packTypeCounts.entries.maxByOrNull { it.value }?.key.orEmpty()
            }

            packs[packId] = QuestionPack(
                packId = packId,
                relPath = relPath,
                filename = file.name,
                title = title,
                typeFolder = typeFolder,
                primaryType = primaryType,
                focus = focus,
                difficulty = difficulty,
                tags = tags,
                questionCount = packHashes.size,
                typeCounts = packTypeCounts.toMap(),
                questionHashes = packHashes
            )
        }

        return questions to packs
    }

    internal fun computeCourseHashAndBytes(folder: File): Pair<String, Long> {
        if (!folder.isDirectory) return "" to 0L
        val fileHashes = LinkedHashMap<String, String>()
        var totalBytes = 0L
        val files = folder.walkTopDown()
            .filter { it.isFile }
            .sortedBy { relativePosixPath(folder, it) }
            .toList()
        for (file in files) {
            val relPath = relativePosixPath(folder, file)
            val parts = relPath.split('/')
            if (parts.any { it.startsWith(".") }) continue
            val ext = HashUtils.fileExtensionLower(relPath)
            if (ext !in HashUtils.ALLOWED_SYNC_EXTENSIONS) continue
            val raw = file.readBytes()
            totalBytes += raw.size
            fileHashes[relPath] = HashUtils.computeSyncFileHash(relPath, raw)
        }
        val (shortHash, _) = HashUtils.computeCourseHash(fileHashes)
        return shortHash to totalBytes
    }

    /**
     * Measures total disk bytes of all files under a course directory (including hidden files if any).
     */
    fun computeCourseDiskBytes(courseDir: File): Long {
        if (!courseDir.isDirectory) return 0L
        return courseDir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    fun computeCourseStorageStats(courseDir: File, courseId: String = courseDir.name): CourseStorageStats {
        if (!courseDir.isDirectory) {
            return CourseStorageStats(courseId = courseId, totalBytes = 0L, fileCount = 0)
        }
        var totalBytes = 0L
        var fileCount = 0
        courseDir.walkTopDown().forEach { f ->
            if (f.isFile) {
                totalBytes += f.length()
                fileCount++
            }
        }
        return CourseStorageStats(courseId = courseId, totalBytes = totalBytes, fileCount = fileCount)
    }

    fun loadCourse(courseDir: File): Course {
        var metaObj = JsonObject(emptyMap())
        val knowledgeMap = LinkedHashMap<String, KnowledgeMapEntry>()
        val materials = LinkedHashMap<String, Material>()
        val questionPayloads = mutableListOf<ParsedQuestionFile>()
        val syncFileHashes = LinkedHashMap<String, String>()
        var diskBytes = 0L

        if (courseDir.isDirectory) {
            val allFiles = courseDir.walkTopDown()
                .filter { it.isFile }
                .map { it to relativePosixPath(courseDir, it) }
                .sortedBy { it.second }
                .toList()

            for ((file, relPath) in allFiles) {
                diskBytes += file.length()
                val relParts = relPath.split('/')
                val isHidden = relParts.any { it.startsWith(".") }
                val ext = HashUtils.fileExtensionLower(relPath)
                val isSyncAllowed = !isHidden && ext in HashUtils.ALLOWED_SYNC_EXTENSIONS
                val isMeta = relPath == "course.json"
                val isKnowledgeMap = relPath == "knowledge_map.json"
                val isMaterial = relPath.startsWith("materials/") && ext == ".md"
                val isQuestion = relPath.startsWith("questions/") && ext == ".json"

                if (!isSyncAllowed && !isMeta && !isKnowledgeMap && !isMaterial && !isQuestion) continue

                val raw = file.readBytes()
                if (isSyncAllowed) {
                    syncFileHashes[relPath] = HashUtils.computeSyncFileHash(relPath, raw)
                }

                when {
                    isMeta -> {
                        metaObj = parseJsonElement(raw, file.name) as? JsonObject
                            ?: throw IllegalArgumentException("${courseDir.name}/course.json 必须是 JSON 对象")
                    }
                    isKnowledgeMap -> {
                        val kpObj = parseJsonElement(raw, file.name) as? JsonObject
                            ?: throw IllegalArgumentException("${courseDir.name}/knowledge_map.json 必须是 JSON 对象")
                        for ((rawName, details) in kpObj) {
                            if (details is JsonObject) {
                                knowledgeMap[HashUtils.normalizeText(rawName)] = KnowledgeMapEntry(
                                    aliases = extractStrings(details["aliases"]),
                                    regex = primitiveString(details["regex"]),
                                    preferredDocs = extractStrings(details["preferred_docs"])
                                )
                            }
                        }
                    }
                    isMaterial -> {
                        val material = parseMaterial(file, relPath, raw)
                        materials[material.docHash] = material
                    }
                    isQuestion -> {
                        questionPayloads.add(
                            ParsedQuestionFile(
                                file = file,
                                relPath = relPath,
                                payload = parseJsonElement(raw, file.name)
                            )
                        )
                    }
                }
            }
        }

        val courseId = primitiveString(metaObj["id"]).trim().ifEmpty { courseDir.name }
        val meta = CourseMeta(
            id = courseId,
            name = primitiveString(metaObj["name"]).ifBlank { courseDir.name.replace('_', ' ') },
            shortName = primitiveString(metaObj["short_name"]).ifBlank { courseId },
            description = primitiveString(metaObj["description"]),
            accentColor = primitiveString(metaObj["accent_color"]).ifBlank { "#2563EB" },
            icon = primitiveString(metaObj["icon"]).ifBlank { "book" },
            version = primitiveString(metaObj["version"]).ifBlank { "1.0.0" },
            tags = extractStrings(metaObj["tags"])
        )

        val (questions, packs) = buildQuestionsFromPayloads(questionPayloads, courseId)
        val sections = materials.values.flatMap { KnowledgeIndex.splitSections(it) }
        val (courseHash, _) = if (courseDir.isDirectory) {
            HashUtils.computeCourseHash(syncFileHashes)
        } else {
            "" to ""
        }

        val baseCourse = Course(
            id = courseId,
            metadata = meta,
            materials = materials,
            questions = questions,
            knowledgeMap = knowledgeMap,
            questionPacks = packs,
            sections = sections,
            courseHash = courseHash,
            diskBytes = diskBytes
        )
        val terms = KnowledgeIndex.buildTerms(baseCourse)
        val termsByName = KnowledgeIndex.termLookup(terms)
        return baseCourse.copy(terms = terms, termsByName = termsByName)
    }

    fun loadAllCourses(coursesRoot: File): List<Course> {
        if (!coursesRoot.isDirectory) return emptyList()
        val seenIds = mutableSetOf<String>()
        val result = mutableListOf<Course>()
        val dirs = coursesRoot.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedBy { it.name }
            .orEmpty()
        for (folder in dirs) {
            val course = loadCourse(folder)
            if (!seenIds.add(course.id)) {
                throw IllegalArgumentException("课程 ID 重复：${course.id}")
            }
            result.add(course)
        }
        return result
    }
}
