package com.studyflow.core.sync

import com.studyflow.core.hash.HashUtils
import com.studyflow.core.knowledge.KnowledgeIndex
import com.studyflow.core.loader.CourseLoader
import com.studyflow.core.model.CourseDiff
import com.studyflow.core.model.CourseDiffSummary
import com.studyflow.core.model.FileDiff
import com.studyflow.core.model.RemoteCourseEntry
import com.studyflow.core.model.RemoteFileEntry
import com.studyflow.core.model.RemoteManifest
import com.studyflow.core.model.SyncCheckResult
import com.studyflow.core.model.SyncConfig
import com.studyflow.core.model.SyncState
import com.studyflow.core.model.SyncSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

object SyncDiffEngine {
    const val SYNC_STATE_FILENAME = ".sync_state.json"

    private val COURSE_ID_RE = Regex("^[a-zA-Z0-9_-]+$")
    private val DRIVE_RE = Regex("^[A-Za-z]:")

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun utcNowIso(): String = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()

    fun validateCourseId(courseId: String): String {
        val cid = courseId.trim()
        if (!COURSE_ID_RE.matches(cid)) {
            throw IllegalArgumentException("无效的课程 ID：$courseId")
        }
        return cid
    }

    fun validateRelPath(relPath: String): String {
        if (relPath.isEmpty() || '\u0000' in relPath) {
            throw IllegalArgumentException("无效的文件路径：$relPath")
        }
        val posix = relPath.replace('\\', '/')
        if (posix.startsWith('/') || DRIVE_RE.containsMatchIn(posix)) {
            throw IllegalArgumentException("禁止绝对路径或盘符路径：$relPath")
        }
        val parts = posix.split('/')
        for (part in parts) {
            if (part.isEmpty() || part == "." || part == ".." || part.startsWith('.')) {
                throw IllegalArgumentException("禁止非法或隐藏路径段：$relPath")
            }
        }
        val normalized = parts.joinToString("/")
        val ext = HashUtils.fileExtensionLower(normalized)
        if (ext !in HashUtils.ALLOWED_SYNC_EXTENSIONS) {
            throw IllegalArgumentException("不支持的同步文件类型：$normalized")
        }
        return normalized
    }

    fun classifyFile(relPath: String): String = when {
        relPath == "course.json" -> "meta"
        relPath == "knowledge_map.json" -> "knowledge_map"
        relPath.startsWith("materials/") -> "material"
        relPath.startsWith("questions/") -> "questions"
        else -> "asset"
    }

    data class ScannedFile(
        val path: String,
        val kind: String,
        val sha256: String,
        val size: Long
    )

    fun scanCourseFiles(courseDir: File): Map<String, ScannedFile> {
        if (!courseDir.isDirectory) return emptyMap()
        val result = sortedMapOf<String, ScannedFile>()
        val files = courseDir.walkTopDown()
            .filter { it.isFile }
            .sortedBy { CourseLoader.relativePosixPath(courseDir, it) }
            .toList()
        for (file in files) {
            val relPath = CourseLoader.relativePosixPath(courseDir, file)
            val parts = relPath.split('/')
            if (parts.any { it.startsWith('.') }) continue
            if (HashUtils.fileExtensionLower(relPath) !in HashUtils.ALLOWED_SYNC_EXTENSIONS) continue
            val raw = file.readBytes()
            result[relPath] = ScannedFile(
                path = relPath,
                kind = classifyFile(relPath),
                sha256 = HashUtils.computeSyncFileHash(relPath, raw),
                size = raw.size.toLong()
            )
        }
        return result
    }

    private fun primitiveString(obj: JsonObject?, key: String): String {
        val el = obj?.get(key) as? JsonPrimitive ?: return ""
        return el.content
    }

    private data class QuestionFileInfo(
        val qHashToType: Map<String, String>,
        val packId: String,
        val title: String,
        val typeFolder: String,
        val primaryType: String,
        val focus: String,
        val difficulty: String,
        val tags: List<String>
    )

    private fun extractQuestionFileInfo(courseId: String, file: File, relPath: String): QuestionFileInfo {
        val payload = CourseLoader.readJsonElement(file)
        val obj = payload as? JsonObject
        val isObj = obj != null
        val rows = if (isObj) obj?.get("questions") else payload

        val relNorm = relPath.ifEmpty { file.name }.replace('\\', '/')
        val relParts = relNorm.split('/')
        val typeFolder = if (relParts.size >= 3) relParts[1] else ""
        var defaultType = if (isObj) primitiveString(obj, "type").trim().lowercase(Locale.ROOT) else ""
        if (defaultType.isEmpty() && typeFolder in CourseLoader.KNOWN_TYPE_FOLDERS) {
            defaultType = typeFolder
        }

        val packId = (if (isObj) primitiveString(obj, "pack_id").trim() else "")
            .ifEmpty {
                var s = relNorm
                if (s.startsWith("questions/")) s = s.removePrefix("questions/")
                if (s.lowercase(Locale.ROOT).endsWith(".json")) s = s.dropLast(5)
                s.replace("/", "__").replace(Regex("[^\\p{L}\\p{N}_\\-]+"), "_").trim('_').ifEmpty { "pack" }
            }
        val title = (if (isObj) primitiveString(obj, "title").trim() else "")
            .ifEmpty { file.nameWithoutExtension }
        val focus = if (isObj) primitiveString(obj, "focus").trim() else ""
        val difficulty = (if (isObj) primitiveString(obj, "difficulty").trim().lowercase(Locale.ROOT) else "")
            .ifEmpty { "medium" }
        val tags = if (isObj) CourseLoader.extractStrings(obj?.get("tags")) else emptyList()

        val seen = LinkedHashMap<String, String>()
        if (rows is JsonArray) {
            for (rowEl in rows) {
                val row = rowEl as? JsonObject ?: continue
                val stem = primitiveString(row, "stem").trim()
                val qType = primitiveString(row, "type").trim().lowercase(Locale.ROOT).ifEmpty { defaultType }
                if (stem.isEmpty() || qType.isEmpty()) continue
                val options = CourseLoader.parseOptions(row["options"])
                val (qHash, _) = HashUtils.computeQuestionHash(courseId, qType, stem, options)
                seen.putIfAbsent(qHash, qType)
            }
        }

        val typeCounts = seen.values.groupingBy { it }.eachCount()
        var primaryType = defaultType
        if (primaryType.isEmpty() && typeFolder in CourseLoader.KNOWN_TYPE_FOLDERS) {
            primaryType = typeFolder
        }
        if (primaryType.isEmpty() && typeCounts.isNotEmpty()) {
            primaryType = typeCounts.entries.maxByOrNull { it.value }?.key.orEmpty()
        }

        return QuestionFileInfo(seen, packId, title, typeFolder, primaryType, focus, difficulty, tags)
    }

    data class InspectedCourse(
        val entry: RemoteCourseEntry,
        val questionHashes: Set<String>
    )

    fun inspectLocalCourse(courseDir: File): InspectedCourse {
        val folderName = courseDir.name
        val metaFile = File(courseDir, "course.json")
        val metaObj = if (metaFile.isFile) {
            try {
                CourseLoader.readJsonElement(metaFile) as? JsonObject
            } catch (_: Exception) {
                null
            }
        } else null

        val cid = primitiveString(metaObj, "id").trim().ifEmpty { folderName }
        val files = scanCourseFiles(courseDir)
        val fileHashes = files.mapValues { it.value.sha256 }
        val (courseHash, courseFullHash) = HashUtils.computeCourseHash(fileHashes)

        val allQuestionHashes = LinkedHashMap<String, String>()
        var materialCount = 0
        var totalBytes = 0L
        val manifestFiles = LinkedHashMap<String, RemoteFileEntry>()

        for ((relPath, info) in files) {
            totalBytes += info.size
            val absFile = File(courseDir, relPath)
            var entry = RemoteFileEntry(
                kind = info.kind,
                sha256 = info.sha256,
                size = info.size
            )
            if (info.kind == "material" && relPath.lowercase(Locale.ROOT).endsWith(".md")) {
                materialCount++
                val raw = absFile.readBytes()
                val (docHash, _) = HashUtils.computeDocHash(relPath, raw)
                val markdown = CourseLoader.decodeUtf8Sig(raw).replace("\r\n", "\n").replace("\r", "\n")
                val headings = KnowledgeIndex.markdownHeadings(markdown)
                val title = headings.firstOrNull { it.level == 1 }?.text ?: absFile.nameWithoutExtension
                entry = entry.copy(title = title, docHash = docHash)
            } else if (info.kind == "questions" && relPath.lowercase(Locale.ROOT).endsWith(".json")) {
                try {
                    val qInfo = extractQuestionFileInfo(cid, absFile, relPath)
                    val sortedHashes = qInfo.qHashToType.keys.sorted()
                    entry = entry.copy(
                        packId = qInfo.packId,
                        title = qInfo.title,
                        typeFolder = qInfo.typeFolder,
                        primaryType = qInfo.primaryType,
                        focus = qInfo.focus,
                        difficulty = qInfo.difficulty,
                        tags = qInfo.tags,
                        questionCount = sortedHashes.size,
                        questionHashes = sortedHashes
                    )
                    for ((qh, qt) in qInfo.qHashToType) {
                        allQuestionHashes.putIfAbsent(qh, qt)
                    }
                } catch (_: Exception) {
                    entry = entry.copy(questionCount = 0, questionHashes = emptyList())
                }
            }
            manifestFiles[relPath] = entry
        }

        val typeCounts = allQuestionHashes.values
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
            .toSortedMap()

        val courseEntry = RemoteCourseEntry(
            id = cid,
            name = primitiveString(metaObj, "name").ifBlank { cid.replace('_', ' ') },
            shortName = primitiveString(metaObj, "short_name").ifBlank { cid },
            description = primitiveString(metaObj, "description"),
            accentColor = primitiveString(metaObj, "accent_color").ifBlank { "#2563EB" },
            tags = CourseLoader.extractStrings(metaObj?.get("tags")),
            version = primitiveString(metaObj, "version").ifBlank { "1.0.0" },
            courseHash = courseHash,
            courseFullHash = courseFullHash,
            materialCount = materialCount,
            questionCount = allQuestionHashes.size,
            typeCounts = typeCounts,
            totalBytes = totalBytes,
            files = manifestFiles
        )
        return InspectedCourse(courseEntry, allQuestionHashes.keys.toSet())
    }

    fun readSyncState(courseDir: File): SyncState? {
        val stateFile = File(courseDir, SYNC_STATE_FILENAME)
        if (!stateFile.isFile) return null
        return try {
            val text = CourseLoader.decodeUtf8Sig(stateFile.readBytes())
            jsonParser.decodeFromString(SyncState.serializer(), text)
        } catch (_: Exception) {
            null
        }
    }

    fun buildManifestData(coursesRoot: File): RemoteManifest {
        val entries = mutableListOf<RemoteCourseEntry>()
        if (coursesRoot.isDirectory) {
            val dirs = coursesRoot.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith('.') }
                ?.sortedBy { it.name }
                .orEmpty()
            for (folder in dirs) {
                entries.add(inspectLocalCourse(folder).entry)
            }
        }
        entries.sortBy { it.id }
        return RemoteManifest(
            schemaVersion = 1,
            generatedAt = utcNowIso(),
            courses = entries
        )
    }

    private fun diffCourse(
        remoteEntry: RemoteCourseEntry,
        localFolder: File?
    ): CourseDiff {
        val cid = remoteEntry.id
        val remoteFiles = remoteEntry.files
        val installed = localFolder != null && localFolder.isDirectory
        val localInfo = if (installed) inspectLocalCourse(localFolder!!) else null
        val localFiles = if (installed) scanCourseFiles(localFolder!!) else emptyMap()
        val state = if (installed) readSyncState(localFolder!!) else null
        val baseHashes = state?.files.orEmpty()

        val fileDiffs = mutableListOf<FileDiff>()
        var filesToAdd = 0
        var filesToUpdate = 0
        var filesConflict = 0
        var filesUnchanged = 0
        var filesLocalOnly = 0
        var downloadBytes = 0L

        val allPaths = (remoteFiles.keys + localFiles.keys).sorted()
        for (relPath in allPaths) {
            val rInfo = remoteFiles[relPath]
            val lInfo = localFiles[relPath]

            val status: String
            val downloadable: Boolean
            val defaultSelected: Boolean
            when {
                rInfo != null && lInfo == null -> {
                    status = "new"
                    downloadable = true
                    defaultSelected = true
                    filesToAdd++
                    downloadBytes += rInfo.size
                }
                lInfo != null && rInfo == null -> {
                    status = "local_only"
                    downloadable = false
                    defaultSelected = false
                    filesLocalOnly++
                }
                else -> {
                    val rSha = rInfo!!.sha256
                    val lSha = lInfo!!.sha256
                    if (rSha.isNotEmpty() && lSha == rSha) {
                        status = "unchanged"
                        downloadable = false
                        defaultSelected = false
                        filesUnchanged++
                    } else {
                        val baseSha = baseHashes[relPath].orEmpty()
                        if (baseSha.isNotEmpty() && baseSha == lSha) {
                            status = "remote_updated"
                            downloadable = true
                            defaultSelected = true
                            filesToUpdate++
                            downloadBytes += rInfo.size
                        } else {
                            status = "conflict"
                            downloadable = true
                            defaultSelected = false
                            filesConflict++
                            downloadBytes += rInfo.size
                        }
                    }
                }
            }

            val kind = rInfo?.kind?.ifBlank { null }
                ?: lInfo?.kind
                ?: classifyFile(relPath)
            val isQuestions = kind == "questions"
            val localManifestEntry = localInfo?.entry?.files?.get(relPath)
            val packSrc = rInfo ?: localManifestEntry

            fileDiffs.add(
                FileDiff(
                    path = relPath,
                    kind = kind,
                    status = status,
                    downloadable = downloadable,
                    defaultSelected = defaultSelected,
                    remoteSha256 = rInfo?.sha256.orEmpty(),
                    localSha256 = lInfo?.sha256.orEmpty(),
                    baseSha256 = baseHashes[relPath].orEmpty(),
                    size = rInfo?.size ?: lInfo?.size ?: 0L,
                    remoteSize = rInfo?.size ?: 0L,
                    localSize = lInfo?.size ?: 0L,
                    packId = if (isQuestions) packSrc?.packId.orEmpty() else "",
                    title = if (isQuestions) packSrc?.title.orEmpty() else "",
                    typeFolder = if (isQuestions) packSrc?.typeFolder.orEmpty() else "",
                    primaryType = if (isQuestions) packSrc?.primaryType.orEmpty() else "",
                    focus = if (isQuestions) packSrc?.focus.orEmpty() else "",
                    difficulty = if (isQuestions) packSrc?.difficulty.orEmpty() else "",
                    tags = if (isQuestions) packSrc?.tags.orEmpty() else emptyList(),
                    questionCount = if (isQuestions) packSrc?.questionCount else null
                )
            )
        }

        val remoteQHashes = mutableSetOf<String>()
        var hasRemoteQHashes = false
        for (fInfo in remoteFiles.values) {
            val qhs = fInfo.questionHashes
            if (qhs != null) {
                hasRemoteQHashes = true
                remoteQHashes.addAll(qhs)
            }
        }
        val questionsAdded: Int
        val questionsRemoved: Int
        if (hasRemoteQHashes) {
            val localQHashes = localInfo?.questionHashes.orEmpty()
            questionsAdded = (remoteQHashes - localQHashes).size
            questionsRemoved = (localQHashes - remoteQHashes).size
        } else {
            questionsAdded = 0
            questionsRemoved = 0
        }

        val courseStatus = when {
            !installed -> "not_installed"
            filesToAdd == 0 && filesToUpdate == 0 && filesConflict == 0 -> "up_to_date"
            filesConflict > 0 -> "local_modified"
            else -> "update_available"
        }

        return CourseDiff(
            id = cid,
            name = remoteEntry.name.ifBlank { localInfo?.entry?.name ?: cid.replace('_', ' ') },
            shortName = remoteEntry.shortName.ifBlank { localInfo?.entry?.shortName ?: cid },
            description = remoteEntry.description.ifBlank { localInfo?.entry?.description.orEmpty() },
            accentColor = remoteEntry.accentColor.ifBlank { localInfo?.entry?.accentColor ?: "#2563EB" },
            tags = remoteEntry.tags.ifEmpty { localInfo?.entry?.tags.orEmpty() },
            version = remoteEntry.version,
            status = courseStatus,
            installed = installed,
            remoteCourseHash = remoteEntry.courseHash,
            localCourseHash = localInfo?.entry?.courseHash.orEmpty(),
            remoteMaterialCount = remoteEntry.materialCount,
            localMaterialCount = localInfo?.entry?.materialCount ?: 0,
            remoteQuestionCount = remoteEntry.questionCount,
            localQuestionCount = localInfo?.entry?.questionCount ?: 0,
            syncedAt = state?.syncedAt.orEmpty(),
            diffSummary = CourseDiffSummary(
                filesToAdd = filesToAdd,
                filesToUpdate = filesToUpdate,
                filesConflict = filesConflict,
                filesUnchanged = filesUnchanged,
                filesLocalOnly = filesLocalOnly,
                questionsAdded = questionsAdded,
                questionsRemoved = questionsRemoved,
                downloadBytes = downloadBytes
            ),
            files = fileDiffs
        )
    }

    private fun localOnlyCourseEntry(courseDir: File): CourseDiff {
        val localInfo = inspectLocalCourse(courseDir)
        val state = readSyncState(courseDir)
        val entry = localInfo.entry
        val fileDiffs = entry.files.entries
            .sortedBy { it.key }
            .map { (relPath, fInfo) ->
                FileDiff(
                    path = relPath,
                    kind = fInfo.kind,
                    status = "local_only",
                    downloadable = false,
                    defaultSelected = false,
                    remoteSha256 = "",
                    localSha256 = fInfo.sha256,
                    baseSha256 = "",
                    size = fInfo.size,
                    remoteSize = 0L,
                    localSize = fInfo.size
                )
            }
        return CourseDiff(
            id = entry.id,
            name = entry.name,
            shortName = entry.shortName,
            description = entry.description,
            accentColor = entry.accentColor,
            tags = entry.tags,
            version = entry.version,
            status = "local_only",
            installed = true,
            remoteCourseHash = "",
            localCourseHash = entry.courseHash,
            remoteMaterialCount = 0,
            localMaterialCount = entry.materialCount,
            remoteQuestionCount = 0,
            localQuestionCount = entry.questionCount ?: 0,
            syncedAt = state?.syncedAt.orEmpty(),
            diffSummary = CourseDiffSummary(
                filesLocalOnly = fileDiffs.size
            ),
            files = fileDiffs
        )
    }

    fun diffAgainstRemote(
        coursesRoot: File,
        remoteManifest: RemoteManifest,
        source: String,
        repo: String,
        branch: String
    ): SyncCheckResult {
        val seenIds = mutableSetOf<String>()
        val compared = mutableListOf<CourseDiff>()

        for (entry in remoteManifest.courses) {
            if (entry.id.isBlank()) continue
            seenIds.add(entry.id)
            val localFolder = File(coursesRoot, entry.id)
            compared.add(diffCourse(entry, if (localFolder.isDirectory) localFolder else null))
        }

        if (coursesRoot.isDirectory) {
            val localDirs = coursesRoot.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith('.') }
                ?.sortedBy { it.name }
                .orEmpty()
            for (folder in localDirs) {
                if (folder.name !in seenIds) {
                    compared.add(localOnlyCourseEntry(folder))
                }
            }
        }

        val counts = compared.groupingBy { it.status }.eachCount()
        val summary = SyncSummary(
            totalRemote = compared.count { it.status != "local_only" },
            notInstalled = counts["not_installed"] ?: 0,
            upToDate = counts["up_to_date"] ?: 0,
            updateAvailable = counts["update_available"] ?: 0,
            localModified = counts["local_modified"] ?: 0,
            localOnly = counts["local_only"] ?: 0
        )

        return SyncCheckResult(
            source = source,
            repo = repo,
            branch = branch,
            checkedAt = utcNowIso(),
            manifestGeneratedAt = remoteManifest.generatedAt,
            summary = summary,
            courses = compared
        )
    }

    fun buildRawUrl(cfg: SyncConfig, repoRelPath: String): String {
        val encoded = repoRelPath.replace('\\', '/')
            .split('/')
            .joinToString("/") { seg ->
                URLEncoder.encode(seg, Charsets.UTF_8.name()).replace("+", "%20")
            }
        val raw = "https://raw.githubusercontent.com/${cfg.repo}/${cfg.branch}/$encoded"
        val mirror = cfg.mirrorPrefix.trim().trimEnd('/')
        return when {
            mirror.isEmpty() -> raw
            "{url}" in mirror -> mirror.replace("{url}", raw)
            mirror.startsWith("http://") || mirror.startsWith("https://") -> "$mirror/$raw"
            else -> raw
        }
    }
}
