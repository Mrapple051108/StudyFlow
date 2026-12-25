package com.studyflow.app.data.repo

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.studyflow.app.data.db.StudyFlowDao
import com.studyflow.app.data.prefs.SettingsStore
import com.studyflow.core.loader.CourseLoader
import com.studyflow.core.model.Course
import com.studyflow.core.sync.SyncDiffEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

data class DeleteCourseResult(
    val courseId: String,
    val freedBytes: Long,
    val clearedRecords: Boolean,
    val nextCourseId: String?
)

@Serializable
private data class BundledCourseIndex(
    val courses: List<String> = emptyList(),
    val files: List<String> = emptyList()
)

class CourseRepository(
    context: Context,
    private val dao: StudyFlowDao,
    private val settingsStore: SettingsStore
) {
    private val appContext = context.applicationContext
    val coursesDir: File = File(appContext.filesDir, "courses")
    val backupsDir: File = File(appContext.filesDir, "sync_backups")

    private val json = Json { ignoreUnknownKeys = true }
    private val seedMutex = Mutex()
    private val ioMutex = Mutex()

    private val _courses = MutableStateFlow<List<Course>>(emptyList())
    val courses: StateFlow<List<Course>> = _courses.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    suspend fun ensureSeededAndLoad(): List<Course> = seedMutex.withLock {
        withContext(Dispatchers.IO) {
            coursesDir.mkdirs()
            backupsDir.mkdirs()
            val alreadySeeded = settingsStore.seededOnce.first()
            val existingDirs = coursesDir.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith('.') }
                .orEmpty()
            if (!alreadySeeded && existingDirs.isEmpty()) {
                copyBundledCoursesInternal()
                settingsStore.markSeededOnce()
            } else if (!alreadySeeded) {
                settingsStore.markSeededOnce()
            }
        }
        val loaded = reloadCourses()
        val currentId = settingsStore.currentCourseId.first()
        if (currentId == null || loaded.none { it.id == currentId }) {
            settingsStore.setCurrentCourseId(loaded.firstOrNull()?.id)
        }
        loaded
    }

    suspend fun restoreBundledCourses(): Int = withContext(Dispatchers.IO) {
        val count = ioMutex.withLock {
            coursesDir.mkdirs()
            copyBundledCoursesInternal()
        }
        val loaded = reloadCourses()
        val currentId = settingsStore.currentCourseId.first()
        if (currentId == null || loaded.none { it.id == currentId }) {
            settingsStore.setCurrentCourseId(loaded.firstOrNull()?.id)
        }
        count
    }

    suspend fun reloadCourses(): List<Course> = withContext(Dispatchers.IO) {
        _loading.value = true
        try {
            coursesDir.mkdirs()
            val loaded = CourseLoader.loadAllCourses(coursesDir)
            _courses.value = loaded
            loaded
        } finally {
            _loading.value = false
        }
    }

    fun getCourse(courseId: String): Course? = _courses.value.firstOrNull { it.id == courseId }

    suspend fun deleteCourse(courseId: String, clearStudyRecords: Boolean): DeleteCourseResult {
        val validId = SyncDiffEngine.validateCourseId(courseId)
        val freedBytes = withContext(Dispatchers.IO) {
            ioMutex.withLock {
                val courseFolder = resolveChildSafely(coursesDir, validId)
                val backupFolder = resolveChildSafely(backupsDir, validId)
                val bytes = measureDirBytes(courseFolder) + measureDirBytes(backupFolder)
                if (courseFolder.exists()) {
                    courseFolder.deleteRecursively()
                }
                if (backupFolder.exists()) {
                    backupFolder.deleteRecursively()
                }
                bytes
            }
        }

        if (clearStudyRecords) {
            dao.deleteAllCourseRecords(validId)
        }

        settingsStore.setActiveSession(validId, null)
        val remaining = reloadCourses()

        val currentId = settingsStore.currentCourseId.first()
        val nextCourseId = if (currentId == validId) {
            remaining.firstOrNull()?.id.also { settingsStore.setCurrentCourseId(it) }
        } else {
            currentId ?: remaining.firstOrNull()?.id
        }

        return DeleteCourseResult(
            courseId = validId,
            freedBytes = freedBytes,
            clearedRecords = clearStudyRecords,
            nextCourseId = nextCourseId
        )
    }

    suspend fun importCourseZip(contentResolver: ContentResolver, uri: Uri): Course =
        withContext(Dispatchers.IO) {
            val tempDir = File(appContext.cacheDir, "course_import_${UUID.randomUUID()}")
            tempDir.mkdirs()
            try {
                val rawStream = contentResolver.openInputStream(uri)
                    ?: throw IllegalArgumentException("无法读取所选 ZIP 文件")

                rawStream.use { input ->
                    extractZipSafely(input, tempDir)
                }

                val candidateDir = detectCourseRootDir(tempDir)
                val validatedCourse = CourseLoader.loadCourse(candidateDir)
                val validId = SyncDiffEngine.validateCourseId(validatedCourse.id)

                ioMutex.withLock {
                    coursesDir.mkdirs()
                    val targetDir = resolveChildSafely(coursesDir, validId)
                    replaceDirectoryAtomically(candidateDir, targetDir)
                }

                val reloaded = reloadCourses()
                val imported = reloaded.firstOrNull { it.id == validId } ?: validatedCourse
                settingsStore.setCurrentCourseId(imported.id)
                imported
            } finally {
                tempDir.deleteRecursively()
            }
        }

    private fun copyBundledCoursesInternal(): Int {
        val indexText = appContext.assets.open(BUNDLED_INDEX_PATH).bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
        val index = json.decodeFromString(BundledCourseIndex.serializer(), indexText)
        val groupedByCourse = linkedMapOf<String, MutableList<String>>()
        for (assetRel in index.files) {
            val posix = assetRel.replace('\\', '/').trimStart('/')
            val courseId = posix.substringBefore('/', "")
            val innerRel = posix.substringAfter('/', "")
            if (courseId.isEmpty() || innerRel.isEmpty()) continue
            val validCid = SyncDiffEngine.validateCourseId(courseId)
            SyncDiffEngine.validateRelPath(innerRel)
            groupedByCourse.getOrPut(validCid) { mutableListOf() }.add(posix)
        }

        val stagingRoot = File(appContext.cacheDir, "seed_stage_${UUID.randomUUID()}")
        stagingRoot.mkdirs()
        try {
            for ((courseId, assetPaths) in groupedByCourse) {
                val stageCourseDir = File(stagingRoot, courseId)
                stageCourseDir.mkdirs()
                for (posix in assetPaths) {
                    val innerRel = posix.substringAfter('/')
                    val destFile = resolveChildSafely(stageCourseDir, innerRel)
                    destFile.parentFile?.mkdirs()
                    appContext.assets.open("$BUNDLED_ROOT_PREFIX/$posix").use { src ->
                        FileOutputStream(destFile).use { dst ->
                            src.copyTo(dst)
                        }
                    }
                }
                val targetDir = resolveChildSafely(coursesDir, courseId)
                replaceDirectoryAtomically(stageCourseDir, targetDir)
            }
            return groupedByCourse.size
        } finally {
            stagingRoot.deleteRecursively()
        }
    }

    private fun extractZipSafely(inputStream: java.io.InputStream, destDir: File) {
        val canonicalBase = destDir.canonicalPath + File.separator
        var totalBytes = 0L
        var fileCount = 0
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val rawName = entry.name.replace('\\', '/')
                if (rawName.contains('\u0000')) {
                    throw IllegalArgumentException("压缩包包含非法文件名")
                }
                val trimmed = rawName.trimStart('/')
                if (trimmed.isEmpty() ||
                    trimmed.startsWith("__MACOSX/") ||
                    trimmed.split('/').any { it == "._" || it.startsWith("._") }
                ) {
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }
                if (rawName.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(rawName)) {
                    throw IllegalArgumentException("压缩包包含非法绝对路径：$rawName")
                }
                if (trimmed.split('/').any { it == ".." }) {
                    throw IllegalArgumentException("压缩包存在路径穿越风险：$rawName")
                }

                val outFile = File(destDir, trimmed)
                val canonicalOut = outFile.canonicalPath
                if (canonicalOut != destDir.canonicalPath && !canonicalOut.startsWith(canonicalBase)) {
                    throw IllegalArgumentException("压缩包存在越界路径：$rawName")
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    fileCount++
                    if (fileCount > MAX_ZIP_FILES) {
                        throw IllegalArgumentException("压缩包文件数量超过安全上限（$MAX_ZIP_FILES）")
                    }
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read == -1) break
                            totalBytes += read
                            if (totalBytes > MAX_ZIP_BYTES) {
                                throw IllegalArgumentException("压缩包解压体积超过安全上限（200 MB）")
                            }
                            fos.write(buffer, 0, read)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (fileCount == 0) {
            throw IllegalArgumentException("压缩包为空，未找到任何课程文件")
        }
    }

    private fun detectCourseRootDir(tempDir: File): File {
        if (File(tempDir, "course.json").isFile) {
            return tempDir
        }
        val childDirs = tempDir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith('.') && it.name != "__MACOSX" }
            .orEmpty()
        if (childDirs.size == 1 && File(childDirs[0], "course.json").isFile) {
            return childDirs[0]
        }
        val withMeta = childDirs.filter { File(it, "course.json").isFile }
        if (withMeta.size == 1) {
            return withMeta[0]
        }
        throw IllegalArgumentException("未在压缩包根目录或单一子目录中找到 course.json")
    }

    private fun replaceDirectoryAtomically(sourceDir: File, targetDir: File) {
        val parent = targetDir.parentFile ?: throw IllegalStateException("无效目标目录：${targetDir.path}")
        parent.mkdirs()
        val stagingDir = File(parent, ".tmp_${targetDir.name}_${UUID.randomUUID().toString().take(8)}")
        val rollbackDir = File(parent, ".old_${targetDir.name}_${UUID.randomUUID().toString().take(8)}")

        try {
            if (!sourceDir.copyRecursively(stagingDir, overwrite = true)) {
                throw IllegalStateException("复制课程文件到暂存目录失败")
            }
            val hadExisting = targetDir.exists()
            if (hadExisting && !targetDir.renameTo(rollbackDir)) {
                throw IllegalStateException("无法切换现有课程目录：${targetDir.name}")
            }
            if (!stagingDir.renameTo(targetDir)) {
                if (hadExisting) rollbackDir.renameTo(targetDir)
                throw IllegalStateException("无法写入目标课程目录：${targetDir.name}")
            }
            if (rollbackDir.exists()) {
                rollbackDir.deleteRecursively()
            }
        } catch (e: Exception) {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            if (rollbackDir.exists() && !targetDir.exists()) rollbackDir.renameTo(targetDir)
            throw e
        }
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

    private fun measureDirBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return CourseLoader.computeCourseDiskBytes(dir)
    }

    companion object {
        private const val BUNDLED_ROOT_PREFIX = "bundled_courses"
        private const val BUNDLED_INDEX_PATH = "$BUNDLED_ROOT_PREFIX/index.json"
        private const val MAX_ZIP_FILES = 2000
        private const val MAX_ZIP_BYTES = 200L * 1024L * 1024L
    }
}
