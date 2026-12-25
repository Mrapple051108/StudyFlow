package com.studyflow.core

import com.studyflow.core.hash.HashUtils
import com.studyflow.core.knowledge.KnowledgeIndex
import com.studyflow.core.loader.CourseLoader
import com.studyflow.core.model.QuestionOption
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class HashAndLoaderParityTest {

    private fun resolveBundledOsDir(): File {
        val candidates = listOf(
            File("../app/src/main/assets/bundled_courses/operating_system"),
            File("app/src/main/assets/bundled_courses/operating_system"),
            File("C:/Users/17189/IdeaProjects/StudyFlow/app/src/main/assets/bundled_courses/operating_system")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Cannot find bundled operating_system course directory from cwd=${File(".").absolutePath}")
    }

    @Test
    fun `loads bundled OS course with exact Python hash parity`() {
        val osDir = resolveBundledOsDir()
        val course = CourseLoader.loadCourse(osDir)

        assertEquals("operating_system", course.id)
        assertEquals("操作系统", course.metadata.name)
        assertEquals(243, course.questions.size, "Expected 243 unique questions")
        assertEquals(10, course.questionPacks.size, "Expected 10 question packs")
        assertEquals(2, course.materials.size, "Expected 2 materials")
        assertEquals("c_5030959479ac", course.courseHash, "course_hash must match Python cli.py build-manifest")

        val material1 = course.materials.values.firstOrNull {
            it.relPath.endsWith("01_操作系统复习知识点.md")
        }
        assertNotNull(material1, "Material 1 should exist")
        assertEquals("d_2cedfaefdbc5", material1!!.docHash, "Material 1 doc_hash must match Python")
        assertTrue(course.diskBytes > 0L, "Course diskBytes should be positive")

        val storageStats = CourseLoader.computeCourseStorageStats(osDir)
        assertEquals(course.diskBytes, storageStats.totalBytes)
        assertTrue(storageStats.fileCount >= 14)
    }

    @Test
    fun `sync file hash normalizes CRLF, CR, and UTF-8 BOM identically`() {
        val lf = "{\n  \"title\": \"操作系统\"\n}\n".toByteArray(Charsets.UTF_8)
        val crlf = "{\r\n  \"title\": \"操作系统\"\r\n}\r\n".toByteArray(Charsets.UTF_8)
        val cr = "{\r  \"title\": \"操作系统\"\r}\r".toByteArray(Charsets.UTF_8)
        val bomCrlf = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + crlf

        val hLf = HashUtils.computeSyncFileHash("questions/single_choice/a.json", lf)
        assertEquals(hLf, HashUtils.computeSyncFileHash("questions/single_choice/a.json", crlf))
        assertEquals(hLf, HashUtils.computeSyncFileHash("questions/single_choice/a.json", cr))
        assertEquals(hLf, HashUtils.computeSyncFileHash("questions/single_choice/a.json", bomCrlf))

        // Binary files must NOT be altered
        val bin1 = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 0x0D, 0x0A, 0x01)
        val bin2 = byteArrayOf(0x0A, 0x01)
        assertTrue(
            HashUtils.computeSyncFileHash("images/diagram.png", bin1) !=
                HashUtils.computeSyncFileHash("images/diagram.png", bin2)
        )
    }

    @Test
    fun `normalizeText and computeQuestionHash handle Unicode and escaping cleanly`() {
        assertEquals("a b\nc d", HashUtils.normalizeText("  a   \t b\r\nc \u3000 d  "))
        val (shortHash, fullHash) = HashUtils.computeQuestionHash(
            courseId = "operating_system",
            qType = "single_choice",
            stem = "什么是\t进程？",
            options = listOf(
                QuestionOption("A", "静态程序"),
                QuestionOption("B", "动态执行过程")
            )
        )
        assertTrue(shortHash.startsWith("q_"))
        assertEquals(14, shortHash.length)
        assertEquals("q_${fullHash.take(12)}", shortHash)
        // Must match Python json.dumps(..., ensure_ascii=False, sort_keys=True, separators=(",", ":"))
        val expectedPayload = """["operating_system","single_choice","什么是 进程？",[{"key":"A","text":"静态程序"},{"key":"B","text":"动态执行过程"}]]"""
        assertEquals(HashUtils.sha256Hex(expectedPayload), fullHash)
    }

    @Test
    fun `knowledge search returns top-scored heading snippets for OS concepts`() {
        val course = CourseLoader.loadCourse(resolveBundledOsDir())

        val banker = KnowledgeIndex.searchKnowledge(course, "银行家算法")
        assertTrue(banker.matches.isNotEmpty(), "Expected matches for 银行家算法")
        assertTrue(banker.matches.first().score >= 100.0, "Top match for 银行家算法 should be a heading hit")
        assertTrue(banker.matches.first().markdown.contains("银行家"))

        val deadlock = KnowledgeIndex.searchKnowledge(course, "死锁")
        assertTrue(deadlock.matches.isNotEmpty(), "Expected matches for 死锁")
        assertTrue(deadlock.matches.first().score >= 100.0, "Top match for 死锁 should be a heading hit")
        assertTrue(deadlock.relatedQuestionCount > 0, "Expected related questions for 死锁")
    }
}
