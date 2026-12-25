package com.studyflow.core.knowledge

import com.studyflow.core.hash.HashUtils
import com.studyflow.core.model.Course
import com.studyflow.core.model.KnowledgeMatch
import com.studyflow.core.model.KnowledgeSearchResult
import com.studyflow.core.model.KnowledgeSection
import com.studyflow.core.model.KnowledgeTerm
import com.studyflow.core.model.Material
import com.studyflow.core.model.MaterialHeading
import java.util.Locale
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException
import kotlin.math.min
import kotlin.math.round

object KnowledgeIndex {
    private val HEADING_REGEX = Regex("^ {0,3}(#{1,4})[ \\t]+(.*)$")
    private val FENCE_REGEX = Regex("^ {0,3}(`{3,}|~{3,})(.*)$")
    private val TRAILING_HASHES_REGEX = Regex("[ \\t]+#+[ \\t]*$")
    private val PARAGRAPH_BREAK = Regex("\n[ \\t]*\n")
    private val TERM_PARTS_REGEX = Regex("^(.+?)\\s*[(（]([^()（）]+)[)）]$")
    private val HEADING_PREFIX_REGEX = Regex("^(?:第[\\d一二三四五六七八九十]+[章节]|\\d+(?:\\.\\d+)*[.、]?)\\s+")

    const val SNIPPET_LIMIT = 4500

    fun markdownHeadings(markdown: String): List<MaterialHeading> {
        val headings = mutableListOf<MaterialHeading>()
        var fence: String? = null
        val lines = markdown.split('\n')
        for (i in lines.indices) {
            val line = lines[i].removeSuffix("\r")
            val marker = FENCE_REGEX.find(line)
            if (fence != null) {
                if (marker != null &&
                    marker.groupValues[1][0] == fence[0] &&
                    marker.groupValues[1].length >= fence.length &&
                    marker.groupValues[2].isBlank()
                ) {
                    fence = null
                }
                continue
            }
            if (marker != null) {
                fence = marker.groupValues[1]
                continue
            }
            val match = HEADING_REGEX.find(line)
            if (match != null) {
                val headingText = match.groupValues[2].replace(TRAILING_HASHES_REGEX, "").trim()
                if (headingText.isNotEmpty()) {
                    headings.add(
                        MaterialHeading(
                            id = "sec-${headings.size}",
                            level = match.groupValues[1].length,
                            text = headingText,
                            startLine = i + 1
                        )
                    )
                }
            }
        }
        return headings
    }

    private fun splitLinesKeepEnds(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        var start = 0
        for (i in text.indices) {
            if (text[i] == '\n') {
                result.add(text.substring(start, i + 1))
                start = i + 1
            }
        }
        if (start < text.length) {
            result.add(text.substring(start))
        }
        return result
    }

    fun splitSections(doc: Material): List<KnowledgeSection> {
        val lines = splitLinesKeepEnds(doc.markdown)
        val headings = if (doc.headings.isEmpty() || doc.headings.first().startLine > 1) {
            listOf(MaterialHeading(id = "", level = 0, text = "", startLine = 1)) + doc.headings
        } else {
            doc.headings
        }

        val sections = mutableListOf<KnowledgeSection>()
        val parents = mutableListOf<MaterialHeading>()
        for (index in headings.indices) {
            val heading = headings[index]
            val level = heading.level
            while (parents.isNotEmpty() && parents.last().level >= level) {
                parents.removeAt(parents.lastIndex)
            }
            if (level > 0) {
                parents.add(heading)
            }
            val start = (heading.startLine - 1).coerceIn(0, lines.size)
            val end = if (index + 1 < headings.size) {
                (headings[index + 1].startLine - 1).coerceIn(start, lines.size)
            } else {
                lines.size
            }
            val markdown = lines.subList(start, end).joinToString("")
            if (markdown.isNotBlank()) {
                sections.add(
                    KnowledgeSection(
                        docHash = doc.docHash,
                        docTitle = doc.title,
                        filename = doc.filename,
                        headingId = heading.id,
                        level = level,
                        headingText = heading.text,
                        breadcrumb = parents.map { it.text },
                        markdown = markdown,
                        startLine = start + 1
                    )
                )
            }
        }
        return sections
    }

    private fun termParts(name: String): List<String> {
        val match = TERM_PARTS_REGEX.matchEntire(name) ?: return emptyList()
        return listOf(match.groupValues[1].trim(), match.groupValues[2].trim())
    }

    fun buildTerms(course: Course): List<KnowledgeTerm> {
        val terms = LinkedHashMap<String, KnowledgeTerm>()
        val seenNames = mutableSetOf<String>()

        fun add(rawName: String, aliasesInput: List<String>, rawRegex: String) {
            val name = HashUtils.normalizeText(rawName)
            val folded = name.lowercase(Locale.ROOT)
            if (name.isEmpty() || folded in seenNames) return
            val aliases = (aliasesInput + termParts(name))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            val pattern = rawRegex.ifBlank {
                (listOf(name) + aliases).distinct().joinToString("|") { Pattern.quote(it) }
            }
            terms[name] = KnowledgeTerm(
                name = name,
                kpHash = HashUtils.computeKpHash(course.id, name),
                aliases = aliases,
                regex = pattern
            )
            seenNames.add(folded)
            aliases.forEach { seenNames.add(it.lowercase(Locale.ROOT)) }
        }

        for ((name, meta) in course.knowledgeMap) {
            add(name, meta.aliases, meta.regex)
        }
        for (question in course.questions.values) {
            for (name in question.knowledgePoints) {
                add(name, emptyList(), "")
            }
        }
        for (section in course.sections) {
            val heading = section.headingText.replace(HEADING_PREFIX_REGEX, "").trim()
            if (heading.length >= 2) {
                add(heading, emptyList(), "")
            }
        }
        return terms.values.toList()
    }

    fun termLookup(terms: List<KnowledgeTerm>): Map<String, KnowledgeTerm> {
        val lookup = LinkedHashMap<String, KnowledgeTerm>()
        for (term in terms) {
            lookup[term.name.lowercase(Locale.ROOT)] = term
        }
        for (term in terms) {
            for (alias in term.aliases) {
                lookup.putIfAbsent(alias.lowercase(Locale.ROOT), term)
            }
        }
        return lookup
    }

    private fun compileSafe(patternStr: String, fallback: String): Pattern {
        val flags = Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
        return try {
            Pattern.compile(patternStr, flags)
        } catch (_: PatternSyntaxException) {
            Pattern.compile(Pattern.quote(fallback), flags)
        }
    }

    private fun capMarkdown(markdown: String): String {
        val trimmed = markdown.trimEnd()
        if (trimmed.length <= SNIPPET_LIMIT) return trimmed
        val prefix = trimmed.substring(0, SNIPPET_LIMIT)
        val lastBreak = PARAGRAPH_BREAK.findAll(prefix).lastOrNull()
        if (lastBreak != null && lastBreak.range.first > SNIPPET_LIMIT / 2) {
            return trimmed.substring(0, lastBreak.range.first).trimEnd() + "\n\n…"
        }
        return prefix.trimEnd() + "\n\n…"
    }

    private fun bodySnippet(markdown: String, pattern: Pattern): String {
        val paragraphs = markdown.trim('\n').split(PARAGRAPH_BREAK)
        val selected = sortedSetOf<Int>()
        for (index in paragraphs.indices) {
            if (pattern.matcher(paragraphs[index]).find()) {
                val from = (index - 1).coerceAtLeast(0)
                val to = (index + 1).coerceAtMost(paragraphs.lastIndex)
                for (j in from..to) selected.add(j)
            }
        }
        if (selected.isEmpty()) return capMarkdown(markdown)
        val chunks = mutableListOf<String>()
        var previous = -1
        for (index in selected) {
            if (previous >= 0 && index > previous + 1) {
                chunks.add("…")
            }
            chunks.add(paragraphs[index])
            previous = index
        }
        return capMarkdown(chunks.joinToString("\n\n"))
    }

    private fun countMatches(pattern: Pattern, text: String): Int {
        val matcher = pattern.matcher(text)
        var count = 0
        while (matcher.find()) {
            count++
        }
        return count
    }

    fun searchKnowledge(
        course: Course,
        query: String,
        kpHash: String? = null,
        limit: Int = 8
    ): KnowledgeSearchResult {
        val normalizedQuery = HashUtils.normalizeText(query)
        val term = (if (!kpHash.isNullOrBlank()) course.terms.firstOrNull { it.kpHash == kpHash } else null)
            ?: course.termsByName[normalizedQuery.lowercase(Locale.ROOT)]

        if (term == null && normalizedQuery.isEmpty()) {
            return KnowledgeSearchResult(
                query = normalizedQuery,
                term = null,
                matches = emptyList(),
                relatedQuestionCount = 0
            )
        }

        val patternStr = term?.regex?.ifBlank { null } ?: Pattern.quote(normalizedQuery)
        val pattern = compileSafe(patternStr, normalizedQuery.ifEmpty { term?.name.orEmpty() })
        val preferred = if (term != null) {
            course.knowledgeMap[term.name]?.preferredDocs.orEmpty()
        } else {
            emptyList()
        }

        data class Candidate(
            val score: Double,
            val index: Int,
            val end: Int,
            val markdown: String
        )

        val candidates = mutableListOf<Candidate>()
        val sections = course.sections
        for (index in sections.indices) {
            val section = sections[index]
            var end = index + 1
            if (pattern.matcher(section.headingText).find()) {
                while (end < sections.size &&
                    sections[end].docHash == section.docHash &&
                    sections[end].level > section.level
                ) {
                    end++
                }
                var score = 100.0
                val relPath = course.materials[section.docHash]?.relPath
                if (section.filename in preferred || (relPath != null && relPath in preferred)) {
                    score += 20.0
                }
                if (section.level <= 2 || pattern.matcher(section.headingText).matches()) {
                    score += 10.0
                }
                val combined = sections.subList(index, end).joinToString("") { it.markdown }
                candidates.add(Candidate(score, index, end, capMarkdown(combined)))
            } else {
                val count = countMatches(pattern, section.markdown)
                if (count == 0) continue
                val density = min(9.0, count * 500.0 / maxOf(1, section.markdown.length))
                val score = 40.0 + min(30.0, count * 8.0) + density
                candidates.add(Candidate(score, index, end, bodySnippet(section.markdown, pattern)))
            }
        }

        val sortedCandidates = candidates.sortedWith(
            compareByDescending<Candidate> { it.score }.thenBy { it.index }
        )

        val matches = mutableListOf<KnowledgeMatch>()
        val used = mutableSetOf<Int>()
        for (candidate in sortedCandidates) {
            if (matches.size >= limit) break
            var overlaps = false
            for (i in candidate.index until candidate.end) {
                if (i in used) {
                    overlaps = true
                    break
                }
            }
            if (overlaps) continue
            for (i in candidate.index until candidate.end) {
                used.add(i)
            }
            val section = sections[candidate.index]
            matches.add(
                KnowledgeMatch(
                    docHash = section.docHash,
                    docTitle = section.docTitle,
                    filename = section.filename,
                    headingId = section.headingId,
                    level = section.level,
                    headingText = section.headingText,
                    breadcrumb = section.breadcrumb,
                    startLine = section.startLine,
                    markdown = candidate.markdown,
                    score = round(candidate.score * 100.0) / 100.0
                )
            )
        }

        val relatedCount = course.questions.values.count { q ->
            pattern.matcher(q.explanation).find() ||
                q.knowledgePoints.any { kpName ->
                    pattern.matcher(kpName).find() ||
                        (term != null && course.termsByName[kpName.lowercase(Locale.ROOT)] == term)
                }
        }

        return KnowledgeSearchResult(
            query = normalizedQuery,
            term = term,
            matches = matches,
            relatedQuestionCount = relatedCount
        )
    }
}
