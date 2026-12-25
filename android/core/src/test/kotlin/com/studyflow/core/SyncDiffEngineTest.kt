package com.studyflow.core

import com.studyflow.core.hash.HashUtils
import com.studyflow.core.model.RemoteCourseEntry
import com.studyflow.core.model.RemoteFileEntry
import com.studyflow.core.model.RemoteManifest
import com.studyflow.core.model.SyncConfig
import com.studyflow.core.model.SyncState
import com.studyflow.core.sync.SyncDiffEngine
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SyncDiffEngineTest {

    private val json = Json { encodeDefaults = true }

    private fun writeFile(root: File, rel: String, content: String): String {
        val f = File(root, rel)
        f.parentFile.mkdirs()
        val bytes = content.toByteArray(Charsets.UTF_8)
        f.writeBytes(bytes)
        return HashUtils.computeSyncFileHash(rel, bytes)
    }

    private fun writeSyncState(courseDir: File, fileHashes: Map<String, String>) {
        val state = SyncState(
            repo = "Mrapple051108/StudyFlow",
            branch = "main",
            syncedAt = "2026-05-01T00:00:00Z",
            courseHash = HashUtils.computeCourseHash(fileHashes).first,
            files = fileHashes
        )
        File(courseDir, SyncDiffEngine.SYNC_STATE_FILENAME)
            .writeText(json.encodeToString(state), Charsets.UTF_8)
    }

    @Test
    fun `diff detects all 5 statuses, custom local pack zero-conflict, and conflict defaultSelected false`(@TempDir tempDir: File) {
        // 1. up_to_date course with user custom local_only pack
        val cUp = File(tempDir, "c_up")
        val upMetaSha = writeFile(cUp, "course.json", """{"id":"c_up","name":"Up"}""")
        writeFile(cUp, "questions/single_choice/user_custom.json", """{"title":"自定义","questions":[]}""")

        // 2. update_available course (base == local, remote changed)
        val cUpdate = File(tempDir, "c_update")
        val baseSha = writeFile(cUpdate, "course.json", """{"id":"c_update","name":"Old"}""")
        writeSyncState(cUpdate, mapOf("course.json" to baseSha))

        // 3. local_modified course (local changed since base AND remote changed)
        val cConflict = File(tempDir, "c_conflict")
        val origBaseSha = HashUtils.computeSyncFileHash("course.json", """{"id":"c_conflict","name":"Base"}""".toByteArray())
        writeFile(cConflict, "course.json", """{"id":"c_conflict","name":"LocalEdit"}""")
        writeSyncState(cConflict, mapOf("course.json" to origBaseSha))

        // 4. local_only course (not in remote manifest)
        val cLocalOnly = File(tempDir, "c_local_only")
        writeFile(cLocalOnly, "course.json", """{"id":"c_local_only","name":"LocalOnly"}""")

        // 5. not_installed course (only in remote manifest)
        val remoteNewSha = HashUtils.computeSyncFileHash("course.json", """{"id":"c_new","name":"New"}""".toByteArray())
        val remoteUpdateSha = HashUtils.computeSyncFileHash("course.json", """{"id":"c_update","name":"New"}""".toByteArray())
        val remoteConflictSha = HashUtils.computeSyncFileHash("course.json", """{"id":"c_conflict","name":"RemoteEdit"}""".toByteArray())

        val manifest = RemoteManifest(
            schemaVersion = 1,
            generatedAt = "2026-05-10T00:00:00Z",
            courses = listOf(
                RemoteCourseEntry(
                    id = "c_up",
                    name = "Up",
                    files = mapOf("course.json" to RemoteFileEntry("meta", upMetaSha, size = 25))
                ),
                RemoteCourseEntry(
                    id = "c_update",
                    name = "Old",
                    files = mapOf("course.json" to RemoteFileEntry("meta", remoteUpdateSha, size = 28))
                ),
                RemoteCourseEntry(
                    id = "c_conflict",
                    name = "RemoteEdit",
                    files = mapOf("course.json" to RemoteFileEntry("meta", remoteConflictSha, size = 40))
                ),
                RemoteCourseEntry(
                    id = "c_new",
                    name = "New",
                    files = mapOf("course.json" to RemoteFileEntry("meta", remoteNewSha, size = 24))
                )
            )
        )

        val res = SyncDiffEngine.diffAgainstRemote(tempDir, manifest, "manifest", "Mrapple051108/StudyFlow", "main")
        assertEquals(1, res.summary.upToDate)
        assertEquals(1, res.summary.updateAvailable)
        assertEquals(1, res.summary.localModified)
        assertEquals(1, res.summary.notInstalled)
        assertEquals(1, res.summary.localOnly)
        assertEquals(4, res.summary.totalRemote)

        val byId = res.courses.associateBy { it.id }

        // User custom pack is local_only with zero conflict
        val upCourse = byId.getValue("c_up")
        assertEquals("up_to_date", upCourse.status)
        assertEquals(0, upCourse.diffSummary.filesConflict)
        val customPack = upCourse.files.first { it.path.endsWith("user_custom.json") }
        assertEquals("local_only", customPack.status)
        assertFalse(customPack.downloadable)

        // remote_updated defaults to selected = true
        val updFile = byId.getValue("c_update").files.first()
        assertEquals("remote_updated", updFile.status)
        assertTrue(updFile.defaultSelected)

        // conflict defaults to selected = false
        val conflictFile = byId.getValue("c_conflict").files.first()
        assertEquals("conflict", conflictFile.status)
        assertFalse(conflictFile.defaultSelected)
        assertTrue(conflictFile.downloadable)

        // not_installed new file defaults to selected = true
        val newFile = byId.getValue("c_new").files.first()
        assertEquals("new", newFile.status)
        assertTrue(newFile.defaultSelected)
    }

    @Test
    fun `path traversal, dotfiles, absolute paths and disallowed extensions are rejected`() {
        assertEquals("questions/single_choice/01.json", SyncDiffEngine.validateRelPath("questions/single_choice/01.json"))
        assertThrows(IllegalArgumentException::class.java) { SyncDiffEngine.validateRelPath("../evil.json") }
        assertThrows(IllegalArgumentException::class.java) { SyncDiffEngine.validateRelPath("questions/../../evil.json") }
        assertThrows(IllegalArgumentException::class.java) { SyncDiffEngine.validateRelPath("/etc/passwd.json") }
        assertThrows(IllegalArgumentException::class.java) { SyncDiffEngine.validateRelPath("C:/Windows/win.json") }
        assertThrows(IllegalArgumentException::class.java) { SyncDiffEngine.validateRelPath(".hidden/a.json") }
        assertThrows(IllegalArgumentException::class.java) { SyncDiffEngine.validateRelPath("materials/run.exe") }
        assertThrows(IllegalArgumentException::class.java) { SyncDiffEngine.validateCourseId("../bad") }
    }

    @Test
    fun `buildRawUrl handles direct and mirror prefix templates`() {
        val direct = SyncDiffEngine.buildRawUrl(
            SyncConfig(repo = "Mrapple051108/StudyFlow", branch = "main"),
            "courses/operating_system/course.json"
        )
        assertEquals(
            "https://raw.githubusercontent.com/Mrapple051108/StudyFlow/main/courses/operating_system/course.json",
            direct
        )

        val prefixed = SyncDiffEngine.buildRawUrl(
            SyncConfig(repo = "Mrapple051108/StudyFlow", branch = "main", mirrorPrefix = "https://ghproxy.example.com/"),
            "courses/operating_system/course.json"
        )
        assertEquals(
            "https://ghproxy.example.com/https://raw.githubusercontent.com/Mrapple051108/StudyFlow/main/courses/operating_system/course.json",
            prefixed
        )

        val templated = SyncDiffEngine.buildRawUrl(
            SyncConfig(repo = "Mrapple051108/StudyFlow", branch = "main", mirrorPrefix = "https://mirror.example/?target={url}"),
            "courses/manifest.json"
        )
        assertEquals(
            "https://mirror.example/?target=https://raw.githubusercontent.com/Mrapple051108/StudyFlow/main/courses/manifest.json",
            templated
        )
    }
}
