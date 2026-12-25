package com.studyflow.app.data.sync

import android.content.Context
import com.studyflow.app.data.prefs.SettingsStore
import com.studyflow.app.data.prefs.TokenVault
import com.studyflow.app.data.repo.CourseRepository
import com.studyflow.core.hash.HashUtils
import com.studyflow.core.model.RemoteCourseEntry
import com.studyflow.core.model.RemoteFileEntry
import com.studyflow.core.model.RemoteManifest
import com.studyflow.core.model.SyncCheckResult
import com.studyflow.core.model.SyncConfig
import com.studyflow.core.model.SyncState
import com.studyflow.core.sync.SyncDiffEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.TimeUnit

data class LocalCourseBrief(
    val id: String,
    val name: String,
    val shortName: String,
    val accentColor: String,
    val courseHash: String,
    val materialCount: Int,
    val questionCount: Int,
    val fileCount: Int,
    val diskBytes: Long,
    val syncedAt: String
)

data class LocalSyncOverview(
    val config: SyncConfig,
    val localCourses: List<LocalCourseBrief>
)

data class SyncSelection(
    val courseId: String,
    val files: List<String>
)

data class SyncedCourseOutcome(
    val courseId: String,
    val name: String,
    val filesWritten: Int,
    val filesBackedUp: Int,
    val backupDir: String,
    val courseHash: String,
    val questionCount: Int,
    val materialCount: Int
)

data class SyncApplyResult(
    val updatedCourses: List<SyncedCourseOutcome>,
    val totalFilesWritten: Int
)

class OkHttpCourseSyncClient(
    context: Context,
    private val courseRepository: CourseRepository,
    private val settingsStore: SettingsStore,
    private val tokenVault: TokenVault
) {
    private val appContext = context.applicationContext
    private val coursesDir: File = courseRepository.coursesDir
    private val backupsDir: File = courseRepository.backupsDir

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    /**
     * Strictly local overview with ZERO network calls.
     */
    suspend fun getLocalOverview(): LocalSyncOverview = withContext(Dispatchers.IO) {
        val cfg = settingsStore.getSyncConfig()
        val briefs = mutableListOf<LocalCourseBrief>()
        if (coursesDir.isDirectory) {
            val dirs = coursesDir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith('.') }
                ?.sortedBy { it.name }
                .orEmpty()
            for (folder in dirs) {
                val inspected = SyncDiffEngine.inspectLocalCourse(folder)
                val entry = inspected.entry
                val state = SyncDiffEngine.readSyncState(folder)
                briefs.add(
                    LocalCourseBrief(
                        id = entry.id,
                        name = entry.name,
                        shortName = entry.shortName,
                        accentColor = entry.accentColor,
                        courseHash = entry.courseHash,
                        materialCount = entry.materialCount,
                        questionCount = entry.questionCount ?: 0,
                        fileCount = entry.files.size,
                        diskBytes = entry.totalBytes,
                        syncedAt = state?.syncedAt.orEmpty()
                    )
                )
            }
        }
        LocalSyncOverview(config = cfg, localCourses = briefs)
    }

    /**
     * Performs remote manifest check (falling back to GitHub Git Trees API on HTTP 404).
     * ONLY invoked on explicit user action.
     */
    suspend fun checkRemote(): SyncCheckResult = withContext(Dispatchers.IO) {
        val cfg = settingsStore.getSyncConfig()
        val client = buildClient(cfg)
        val token = tokenVault.getToken()
        val (manifest, source) = fetchRemoteManifest(client, cfg, token)
        SyncDiffEngine.diffAgainstRemote(
            coursesRoot = coursesDir,
            remoteManifest = manifest,
            source = source,
            repo = cfg.repo,
            branch = cfg.branch
        )
    }

    suspend fun applySync(
        selections: List<SyncSelection>,
        createBackup: Boolean = true
    ): SyncApplyResult = withContext(Dispatchers.IO) {
        val nonEmpty = selections.filter { it.files.isNotEmpty() }
        require(nonEmpty.isNotEmpty()) { "请至少勾选一个要同步的文件" }

        val cfg = settingsStore.getSyncConfig()
        val client = buildClient(cfg)
        val token = tokenVault.getToken()
        val (manifest, _) = fetchRemoteManifest(client, cfg, token)
        val remoteByCourse = manifest.courses.associateBy { it.id }

        val timestamp = BACKUP_TS_FORMATTER.format(Instant.now())
        val outcomes = mutableListOf<SyncedCourseOutcome>()
        var totalFilesWritten = 0

        for (selection in nonEmpty) {
            val cid = SyncDiffEngine.validateCourseId(selection.courseId)
            val remoteCourse = remoteByCourse[cid]
                ?: throw IllegalStateException("远端仓库中未找到课程：$cid")

            val uniqueRelPaths = selection.files
                .map { SyncDiffEngine.validateRelPath(it) }
                .distinct()

            for (rel in uniqueRelPaths) {
                if (rel !in remoteCourse.files) {
                    throw IllegalStateException("远端课程 $cid 中不存在文件：$rel")
                }
            }

            val stageDir = File(appContext.cacheDir, "sync_stage_${cid}_${UUID.randomUUID()}")
            stageDir.mkdirs()
            val stagedHashes = LinkedHashMap<String, String>()
            val courseDir = resolveChildSafely(coursesDir, cid)
            val backupDir = resolveChildSafely(backupsDir, "$cid/$timestamp")
            var filesBackedUp = 0

            try {
                // Stage & verify all selected files first before touching local course folder
                for (rel in uniqueRelPaths) {
                    val fileEntry = remoteCourse.files.getValue(rel)
                    val rawUrl = SyncDiffEngine.buildRawUrl(cfg, "courses/$cid/$rel")
                    val bytes = downloadBytes(client, rawUrl, token, "下载 $cid/$rel 失败")

                    val actualSha = HashUtils.computeSyncFileHash(rel, bytes)
                    if (fileEntry.sha256.isNotBlank() && actualSha != fileEntry.sha256) {
                        throw IllegalStateException("文件校验失败（SHA-256 不匹配）：$cid/$rel")
                    }

                    if (HashUtils.fileExtensionLower(rel) == ".json") {
                        validateJsonBytes(bytes, "$cid/$rel")
                    }

                    val stagedFile = resolveChildSafely(stageDir, rel)
                    stagedFile.parentFile?.mkdirs()
                    FileOutputStream(stagedFile).use { it.write(bytes) }
                    stagedHashes[rel] = actualSha
                }

                // Backup overwritten existing files & atomically move staged files in
                courseDir.mkdirs()
                for (rel in uniqueRelPaths) {
                    val stagedFile = resolveChildSafely(stageDir, rel)
                    val targetFile = resolveChildSafely(courseDir, rel)
                    if (createBackup && targetFile.isFile) {
                        val backupFile = resolveChildSafely(backupDir, rel)
                        backupFile.parentFile?.mkdirs()
                        targetFile.copyTo(backupFile, overwrite = true)
                        filesBackedUp++
                    }
                    moveFileAtomically(stagedFile, targetFile)
                }

                // Safely archive unmodified deprecated files
                val archivedPaths = mutableSetOf<String>()
                for (dep in remoteCourse.deprecatedFiles) {
                    val depRel = runCatching { SyncDiffEngine.validateRelPath(dep.path) }.getOrNull()
                        ?: continue
                    val localDep = resolveChildSafely(courseDir, depRel)
                    if (!localDep.isFile) continue
                    val localSha = HashUtils.computeSyncFileHash(depRel, localDep.readBytes())
                    if (dep.sha256.isNotBlank() && localSha == dep.sha256) {
                        val archiveTarget = resolveChildSafely(backupDir, depRel)
                        archiveTarget.parentFile?.mkdirs()
                        localDep.copyTo(archiveTarget, overwrite = true)
                        localDep.delete()
                        filesBackedUp++
                        archivedPaths.add(depRel)
                    }
                }

                // Merge hashes into .sync_state.json
                val prevState = SyncDiffEngine.readSyncState(courseDir)
                val mergedHashes = LinkedHashMap<String, String>()
                prevState?.files?.forEach { (k, v) ->
                    if (k !in archivedPaths) mergedHashes[k] = v
                }
                mergedHashes.putAll(stagedHashes)

                val inspected = SyncDiffEngine.inspectLocalCourse(courseDir)
                val updatedState = SyncState(
                    repo = cfg.repo,
                    branch = cfg.branch,
                    syncedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                    courseHash = inspected.entry.courseHash,
                    files = mergedHashes
                )
                val stateFile = File(courseDir, SyncDiffEngine.SYNC_STATE_FILENAME)
                val stateTmp = File(courseDir, "${SyncDiffEngine.SYNC_STATE_FILENAME}.tmp")
                stateTmp.writeText(json.encodeToString(SyncState.serializer(), updatedState), Charsets.UTF_8)
                moveFileAtomically(stateTmp, stateFile)

                totalFilesWritten += uniqueRelPaths.size
                outcomes.add(
                    SyncedCourseOutcome(
                        courseId = cid,
                        name = inspected.entry.name,
                        filesWritten = uniqueRelPaths.size,
                        filesBackedUp = filesBackedUp,
                        backupDir = if (filesBackedUp > 0) backupDir.absolutePath else "",
                        courseHash = inspected.entry.courseHash,
                        questionCount = inspected.entry.questionCount ?: 0,
                        materialCount = inspected.entry.materialCount
                    )
                )
            } finally {
                stageDir.deleteRecursively()
            }
        }

        courseRepository.reloadCourses()
        SyncApplyResult(
            updatedCourses = outcomes,
            totalFilesWritten = totalFilesWritten
        )
    }

    private fun buildClient(cfg: SyncConfig): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)

        val rawProxy = cfg.proxyUrl.trim()
        if (rawProxy.isNotEmpty()) {
            val normalized = if ("://" in rawProxy) rawProxy else "http://$rawProxy"
            val uri = try {
                URI(normalized)
            } catch (e: Exception) {
                throw IllegalStateException("代理地址格式无效：$rawProxy（示例：http://127.0.0.1:7890）", e)
            }
            val host = uri.host
            val port = uri.port
            if (host.isNullOrBlank() || port <= 0) {
                throw IllegalStateException("代理地址缺少有效主机或端口：$rawProxy（示例：http://127.0.0.1:7890）")
            }
            builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port)))
        } else if (!cfg.useSystemProxy) {
            builder.proxy(Proxy.NO_PROXY)
        }

        return builder.build()
    }

    private fun buildRequest(url: String, token: String): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
        if (token.isNotBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        return builder.build()
    }

    private fun fetchRemoteManifest(
        client: OkHttpClient,
        cfg: SyncConfig,
        token: String
    ): Pair<RemoteManifest, String> {
        val manifestUrl = SyncDiffEngine.buildRawUrl(cfg, "courses/manifest.json")
        val request = buildRequest(manifestUrl, token)
        try {
            client.newCall(request).execute().use { response ->
                return when {
                    response.isSuccessful -> {
                        val body = response.body?.string()
                            ?: throw IllegalStateException("远端 manifest.json 内容为空")
                        val manifest = try {
                            json.decodeFromString(RemoteManifest.serializer(), body)
                        } catch (e: Exception) {
                            throw IllegalStateException("远端 manifest.json 解析失败：${e.message}", e)
                        }
                        manifest to "manifest"
                    }
                    response.code == 404 -> {
                        val fallbackManifest = fetchFromGitTreesApi(client, cfg, token)
                        fallbackManifest to "github_trees"
                    }
                    response.code == 403 -> {
                        throw IllegalStateException("访问远端仓库被拒绝（HTTP 403），可能触发了 GitHub 限流或需要配置访问 Token。")
                    }
                    else -> {
                        throw IllegalStateException("检查远端课程失败（HTTP ${response.code}），请检查仓库地址、镜像前缀或代理设置。")
                    }
                }
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: IOException) {
            throw IllegalStateException(
                "网络连接失败（${e.message ?: "无法连接到 GitHub"}），请在同步设置中检查 HTTP 代理或 Raw 镜像前缀。",
                e
            )
        }
    }

    private fun fetchFromGitTreesApi(
        client: OkHttpClient,
        cfg: SyncConfig,
        token: String
    ): RemoteManifest {
        val apiUrl = "https://api.github.com/repos/${cfg.repo}/git/trees/${cfg.branch}?recursive=1"
        val request = buildRequest(apiUrl, token)
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val hint = when (response.code) {
                        403 -> "可能触发了 GitHub API 速率限制，请在同步设置中配置 Token 或开启代理。"
                        404 -> "未找到仓库 ${cfg.repo} 或分支 ${cfg.branch}，请检查仓库配置。"
                        else -> "请检查网络代理或稍后重试。"
                    }
                    throw IllegalStateException("GitHub API 回退检查失败（HTTP ${response.code}）：$hint")
                }
                val body = response.body?.string()
                    ?: throw IllegalStateException("GitHub Trees API 返回空内容")
                val root = json.parseToJsonElement(body) as? JsonObject
                    ?: throw IllegalStateException("GitHub Trees API 响应格式异常")
                val tree = root["tree"] as? JsonArray
                    ?: throw IllegalStateException("GitHub Trees API 缺少 tree 字段")

                val courseFiles = linkedMapOf<String, LinkedHashMap<String, RemoteFileEntry>>()
                for (el in tree) {
                    val item = el as? JsonObject ?: continue
                    val type = (item["type"] as? JsonPrimitive)?.content.orEmpty()
                    if (type != "blob") continue
                    val path = (item["path"] as? JsonPrimitive)?.content.orEmpty()
                    if (!path.startsWith("courses/")) continue
                    val rest = path.removePrefix("courses/")
                    val cid = rest.substringBefore('/', "")
                    val relPath = rest.substringAfter('/', "")
                    if (cid.isEmpty() || relPath.isEmpty()) continue
                    val validCid = runCatching { SyncDiffEngine.validateCourseId(cid) }.getOrNull()
                        ?: continue
                    val validRel = runCatching { SyncDiffEngine.validateRelPath(relPath) }.getOrNull()
                        ?: continue
                    val gitSha = (item["sha"] as? JsonPrimitive)?.content.orEmpty()
                    val size = (item["size"] as? JsonPrimitive)?.longOrNull ?: 0L
                    val map = courseFiles.getOrPut(validCid) { linkedMapOf() }
                    map[validRel] = RemoteFileEntry(
                        kind = SyncDiffEngine.classifyFile(validRel),
                        sha256 = "",
                        gitSha = gitSha,
                        size = size
                    )
                }

                val entries = courseFiles.entries.sortedBy { it.key }.map { (cid, files) ->
                    RemoteCourseEntry(
                        id = cid,
                        name = cid.replace('_', ' '),
                        shortName = cid,
                        materialCount = files.values.count { it.kind == "material" },
                        questionCount = null,
                        totalBytes = files.values.sumOf { it.size },
                        files = files
                    )
                }
                return RemoteManifest(
                    schemaVersion = 1,
                    generatedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                    courses = entries
                )
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: IOException) {
            throw IllegalStateException(
                "连接 GitHub API 失败（${e.message ?: "网络异常"}），请检查代理或镜像设置。",
                e
            )
        }
    }

    private fun downloadBytes(
        client: OkHttpClient,
        url: String,
        token: String,
        errorContext: String
    ): ByteArray {
        val request = buildRequest(url, token)
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val detail = when (response.code) {
                        403 -> "访问被拒绝（HTTP 403），请检查 Token 或代理设置"
                        404 -> "远端文件不存在（HTTP 404）"
                        else -> "HTTP ${response.code}"
                    }
                    throw IllegalStateException("$errorContext：$detail")
                }
                return response.body?.bytes()
                    ?: throw IllegalStateException("$errorContext：响应内容为空")
            }
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: IOException) {
            throw IllegalStateException("$errorContext：网络异常（${e.message ?: "连接中断"}），请检查代理或镜像设置", e)
        }
    }

    private fun validateJsonBytes(bytes: ByteArray, displayPath: String) {
        val offset = if (
            bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) 3 else 0
        val text = String(bytes, offset, bytes.size - offset, Charsets.UTF_8)
        try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw IllegalStateException("下载的文件包含无效 JSON：$displayPath", e)
        }
    }

    private fun moveFileAtomically(source: File, target: File) {
        target.parentFile?.mkdirs()
        val tempSibling = File(target.parentFile, ".${target.name}.tmp_${UUID.randomUUID().toString().take(6)}")
        source.copyTo(tempSibling, overwrite = true)
        if (!tempSibling.renameTo(target)) {
            tempSibling.copyTo(target, overwrite = true)
            tempSibling.delete()
        }
        source.delete()
    }

    private fun resolveChildSafely(baseDir: File, relativePath: String): File {
        val canonicalBase = baseDir.canonicalPath + File.separator
        val target = File(baseDir, relativePath)
        val canonicalTarget = target.canonicalPath
        if (!canonicalTarget.startsWith(canonicalBase)) {
            throw IllegalArgumentException("非法文件路径：$relativePath")
        }
        return target
    }

    companion object {
        private const val USER_AGENT = "StudyFlow-Android/1.1"
        private val BACKUP_TS_FORMATTER = DateTimeFormatter
            .ofPattern("yyyyMMdd_HHmmss")
            .withZone(ZoneOffset.UTC)
    }
}
