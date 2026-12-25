package com.studyflow.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.studyflow.app.ui.theme.StudyFlowColors
import com.studyflow.app.ui.theme.StudyFlowTheme
import com.studyflow.app.ui.theme.toHexString
import com.studyflow.core.model.KnowledgeTerm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val displayMathPattern = Regex("""\$\$""")
private val fencedCodePattern = Regex("""```|~~~""")
private val tablePattern = Regex("""(?:^|\n)\|[^\n]+\|\s*\n\|[\s:\-|]+\|""")
private val inlineMathPattern = Regex("""\$(?!\$|\s)([^$\n]*?)(?<!\s)\$|\$([a-zA-Z0-9])\$""")
private val inlineLatexBackslashPattern = Regex("""\$(?!\$)[^$\n]*\\[a-zA-Z]+[^$\n]*\$""")
private val complexLatexCmdPattern = Regex(
    """\\(?:frac|dfrac|tfrac|cfrac|sum|prod|int|oint|iint|sqrt|begin|end|overline|underline|left|right|lim|binom|dbinom|tbinom|vec|hat|bar|tilde|dot|ddot|matrix|pmatrix|bmatrix|cases|aligned|text\{|textrm\{|textit\{|mathbf|mathcal|mathbb|mathrm|mathsf|operatorname|displaystyle|substack|over|choose)""",
)
private val nestedBracesPattern = Regex("""\{[^{}]*\{""")
private val nonScriptBracePattern = Regex("""(?<![_^])\{|\{[^}]*\\[a-zA-Z]+[^}]*\}""")
private val latexTokenPattern = Regex("""\\([a-zA-Z]+|[{}_% ])""")
private val headingLinePattern = Regex("""^(#{1,4})\s+(.+)$""")
private val bulletLinePattern = Regex("""^(\s*)[-*]\s+(.*)$""")
private val quoteLinePattern = Regex("""^>\s?(.*)$""")

private val unicodeSubscripts = mapOf(
    '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
    '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
    'a' to 'ₐ', 'e' to 'ₑ', 'h' to 'ₕ', 'i' to 'ᵢ', 'j' to 'ⱼ',
    'k' to 'ₖ', 'l' to 'ₗ', 'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ',
    'p' to 'ₚ', 'r' to 'ᵣ', 's' to 'ₛ', 't' to 'ₜ', 'u' to 'ᵤ',
    'v' to 'ᵥ', 'x' to 'ₓ', '+' to '₊', '-' to '₋', '=' to '₌',
    '(' to '₍', ')' to '₎',
)

private val unicodeSuperscripts = mapOf(
    '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
    '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
    'i' to 'ⁱ', 'n' to 'ⁿ', '+' to '⁺', '-' to '⁻', '=' to '⁼',
    '(' to '⁽', ')' to '⁾',
)

private fun isComplexInlineMath(expr: String): Boolean {
    if (complexLatexCmdPattern.containsMatchIn(expr)) return true
    if (nestedBracesPattern.containsMatchIn(expr)) return true
    if (nonScriptBracePattern.containsMatchIn(expr)) return true
    return false
}

/**
 * Returns true ONLY when [markdown] truly requires the offline WebView engine
 * (display math `$$`, fenced code blocks, Markdown tables, or complex LaTeX inside `$...$`).
 * Simple inline math like `$P_1$`, `$2^{10}$`, `$U \le 1$`, `$\approx 1.66$` is handled natively.
 */
fun needsRichRenderer(markdown: String): Boolean {
    if (displayMathPattern.containsMatchIn(markdown)) return true
    if (fencedCodePattern.containsMatchIn(markdown)) return true
    if (tablePattern.containsMatchIn(markdown)) return true
    if (markdown.indexOf('$') >= 0) {
        for (match in inlineMathPattern.findAll(markdown)) {
            val expr = match.groupValues[1].ifEmpty { match.groupValues[2] }
            if (isComplexInlineMath(expr)) return true
        }
    }
    return false
}

private fun shouldUseWebView(markdown: String, forceRich: Boolean): Boolean {
    if (needsRichRenderer(markdown)) return true
    if (forceRich && inlineLatexBackslashPattern.containsMatchIn(markdown)) return true
    return false
}

private fun mapScriptChars(raw: String, table: Map<Char, Char>, fallbackPrefix: Char): String {
    if (raw.isEmpty()) return ""
    val mapped = StringBuilder(raw.length)
    for (ch in raw) {
        val target = table[ch]
        if (target == null) {
            return "$fallbackPrefix$raw"
        }
        mapped.append(target)
    }
    return mapped.toString()
}

private fun convertSimpleLatexToUnicode(expr: String): String {
    val withSymbols = latexTokenPattern.replace(expr) { match ->
        when (val cmd = match.groupValues[1]) {
            "le", "leq" -> "≤"
            "ge", "geq" -> "≥"
            "ne", "neq" -> "≠"
            "times" -> "×"
            "cdot" -> "·"
            "div" -> "÷"
            "approx" -> "≈"
            "equiv" -> "≡"
            "sim" -> "∼"
            "propto" -> "∝"
            "to", "rightarrow" -> "→"
            "leftarrow" -> "←"
            "leftrightarrow" -> "↔"
            "Rightarrow" -> "⇒"
            "pm" -> "±"
            "mp" -> "∓"
            "infty" -> "∞"
            "alpha" -> "α"
            "beta" -> "β"
            "gamma" -> "γ"
            "delta" -> "δ"
            "Delta" -> "Δ"
            "epsilon", "varepsilon" -> "ε"
            "theta" -> "θ"
            "lambda" -> "λ"
            "Lambda" -> "Λ"
            "mu" -> "μ"
            "pi" -> "π"
            "rho" -> "ρ"
            "sigma" -> "σ"
            "Sigma" -> "Σ"
            "tau" -> "τ"
            "phi", "varphi" -> "φ"
            "omega" -> "ω"
            "Omega" -> "Ω"
            "in" -> "∈"
            "notin" -> "∉"
            "subset" -> "⊂"
            "subseteq" -> "⊆"
            "cup" -> "∪"
            "cap" -> "∩"
            "emptyset" -> "∅"
            "forall" -> "∀"
            "exists" -> "∃"
            "dots", "cdots", "ldots" -> "…"
            "langle" -> "⟨"
            "rangle" -> "⟩"
            "log", "ln", "max", "min", "sin", "cos", "tan", "mod", "exp" -> cmd
            "quad", "qquad" -> "  "
            "{", "}", "%", "_", " " -> cmd
            else -> match.value
        }
    }

    val out = StringBuilder(withSymbols.length)
    var i = 0
    while (i < withSymbols.length) {
        val c = withSymbols[i]
        if ((c == '_' || c == '^') && i + 1 < withSymbols.length) {
            val table = if (c == '_') unicodeSubscripts else unicodeSuperscripts
            val next = withSymbols[i + 1]
            if (next == '{') {
                val close = withSymbols.indexOf('}', i + 2)
                if (close > i + 1) {
                    val inside = withSymbols.substring(i + 2, close)
                    out.append(mapScriptChars(inside, table, c))
                    i = close + 1
                    continue
                }
            } else {
                val mapped = table[next]
                if (mapped != null) {
                    out.append(mapped)
                    i += 2
                    continue
                }
            }
        }
        if (c != '{' && c != '}') {
            out.append(c)
        }
        i++
    }
    return out.toString()
}

private fun AnnotatedString.Builder.appendInlineMarkdown(
    text: String,
    colors: StudyFlowColors,
    codeRanges: MutableList<IntRange>,
) {
    var i = 0
    val len = text.length
    while (i < len) {
        val ch = text[i]

        // Escaped markdown syntax \* \_ \` \$ \~
        if (ch == '\\' && i + 1 < len && text[i + 1] in setOf('*', '_', '`', '$', '~')) {
            append(text[i + 1])
            i += 2
            continue
        }

        // Inline code: `...`
        if (ch == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                val code = text.substring(i + 1, end)
                val start = length
                append(code)
                codeRanges.add(start until length)
                addStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = colors.subtle,
                        color = colors.textPrimary,
                    ),
                    start,
                    length,
                )
                i = end + 1
                continue
            }
        }

        // Bold: **...**
        if (ch == '*' && i + 1 < len && text[i + 1] == '*') {
            val end = text.indexOf("**", i + 2)
            if (end > i + 2) {
                val inner = text.substring(i + 2, end)
                val start = length
                appendInlineMarkdown(inner, colors, codeRanges)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                i = end + 2
                continue
            }
        }

        // Bold: __...__
        if (ch == '_' && i + 1 < len && text[i + 1] == '_') {
            val end = text.indexOf("__", i + 2)
            if (end > i + 2) {
                val inner = text.substring(i + 2, end)
                val start = length
                appendInlineMarkdown(inner, colors, codeRanges)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                i = end + 2
                continue
            }
        }

        // Strikethrough: ~~...~~
        if (ch == '~' && i + 1 < len && text[i + 1] == '~') {
            val end = text.indexOf("~~", i + 2)
            if (end > i + 2) {
                val inner = text.substring(i + 2, end)
                val start = length
                appendInlineMarkdown(inner, colors, codeRanges)
                addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), start, length)
                i = end + 2
                continue
            }
        }

        // Italic: *...*
        if (ch == '*' && i + 1 < len && !text[i + 1].isWhitespace()) {
            val end = text.indexOf('*', i + 1)
            if (end > i + 1 && !text[end - 1].isWhitespace()) {
                val inner = text.substring(i + 1, end)
                val start = length
                appendInlineMarkdown(inner, colors, codeRanges)
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                i = end + 1
                continue
            }
        }

        // Simple inline math: $...$
        if (ch == '$' && i + 1 < len && text[i + 1] != '$' && !text[i + 1].isWhitespace()) {
            val end = text.indexOf('$', i + 1)
            if (end > i + 1 && !text[end - 1].isWhitespace()) {
                val expr = text.substring(i + 1, end)
                append(convertSimpleLatexToUnicode(expr))
                i = end + 1
                continue
            }
        }

        append(ch)
        i++
    }
}

private data class KpSpanMatch(
    val start: Int,
    val endExclusive: Int,
    val term: KnowledgeTerm,
)

private fun findKnowledgeMatches(
    plainText: String,
    terms: List<KnowledgeTerm>,
    codeRanges: List<IntRange>,
): List<KpSpanMatch> {
    if (plainText.isBlank() || terms.isEmpty()) return emptyList()
    val candidates = mutableListOf<KpSpanMatch>()
    val sortedTerms = terms.sortedByDescending { it.name.length }

    for (term in sortedTerms) {
        if (term.name.isBlank()) continue
        val rx = term.regex.takeIf { it.isNotBlank() }?.let { pattern ->
            runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()
        } ?: run {
            val variants = (listOf(term.name) + term.aliases)
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
                .sortedByDescending { it.length }
            if (variants.isEmpty()) null
            else runCatching {
                Regex(variants.joinToString("|") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
            }.getOrNull()
        } ?: continue

        var guard = 0
        for (m in rx.findAll(plainText)) {
            if (guard++ >= 40) break
            val s = m.range.first
            val e = m.range.last + 1
            if (e <= s) continue
            val overlapsCode = codeRanges.any { cr -> s <= cr.last && (e - 1) >= cr.first }
            if (!overlapsCode) {
                candidates.add(KpSpanMatch(s, e, term))
            }
        }
    }

    if (candidates.isEmpty()) return emptyList()
    candidates.sortWith(compareBy<KpSpanMatch> { it.start }.thenByDescending { it.endExclusive - it.start })
    val accepted = ArrayList<KpSpanMatch>(candidates.size)
    var cursor = 0
    for (m in candidates) {
        if (m.start >= cursor) {
            accepted.add(m)
            cursor = m.endExclusive
        }
    }
    return accepted
}

/**
 * Fast native Compose Markdown + simple inline math renderer producing an [AnnotatedString]
 * with zero WebView overhead. Supports headings (`#`–`####`), blockquotes (`>`), bullets (`- ` / `* `),
 * `**bold**`, `__bold__`, `~~strike~~`, `*italic*`, `` `inline code` ``, Unicode-converted `$...$` inline math,
 * clickable inline [knowledgeTerms] links, and optional [highlightRegex] spans.
 */
fun renderNativeMarkdown(
    markdown: String,
    highlightRegex: String?,
    colors: StudyFlowColors,
    knowledgeTerms: List<KnowledgeTerm> = emptyList(),
    onKnowledgeClick: ((name: String, kpHash: String) -> Unit)? = null,
): AnnotatedString {
    val codeRanges = mutableListOf<IntRange>()
    val base = buildAnnotatedString {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        lines.forEachIndexed { idx, line ->
            if (idx > 0) append('\n')
            val headingMatch = headingLinePattern.matchEntire(line)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val content = headingMatch.groupValues[2]
                val headingSize = when (level) {
                    1 -> 18.sp
                    2 -> 16.sp
                    3 -> 15.sp
                    else -> 14.sp
                }
                val start = length
                appendInlineMarkdown(content, colors, codeRanges)
                addStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        fontSize = headingSize,
                        color = colors.textPrimary,
                    ),
                    start,
                    length,
                )
                return@forEachIndexed
            }

            val quoteMatch = quoteLinePattern.matchEntire(line)
            if (quoteMatch != null) {
                val start = length
                append("▏ ")
                appendInlineMarkdown(quoteMatch.groupValues[1], colors, codeRanges)
                addStyle(SpanStyle(color = colors.textSecondary), start, length)
                return@forEachIndexed
            }

            val bulletMatch = bulletLinePattern.matchEntire(line)
            if (bulletMatch != null) {
                append(bulletMatch.groupValues[1])
                append("• ")
                appendInlineMarkdown(bulletMatch.groupValues[2], colors, codeRanges)
                return@forEachIndexed
            }

            appendInlineMarkdown(line, colors, codeRanges)
        }
    }

    val kpMatches = if (knowledgeTerms.isNotEmpty() && onKnowledgeClick != null) {
        findKnowledgeMatches(base.text, knowledgeTerms, codeRanges)
    } else {
        emptyList()
    }

    val searchMatches = if (!highlightRegex.isNullOrBlank()) {
        runCatching { Regex(highlightRegex, RegexOption.IGNORE_CASE) }.getOrNull()
            ?.findAll(base.text)?.toList().orEmpty()
    } else {
        emptyList()
    }

    if (kpMatches.isEmpty() && searchMatches.isEmpty()) return base

    val highlightStyle = SpanStyle(
        background = colors.partialSoft,
        color = colors.textPrimary,
        fontWeight = FontWeight.SemiBold,
    )
    val kpLinkStyle = TextLinkStyles(
        style = SpanStyle(
            color = colors.accent,
            background = colors.accentSoft,
            fontWeight = FontWeight.SemiBold,
            textDecoration = TextDecoration.Underline,
        ),
    )

    return buildAnnotatedString {
        append(base)
        for (m in searchMatches) {
            if (m.range.first <= m.range.last) {
                addStyle(highlightStyle, m.range.first, m.range.last + 1)
            }
        }
        if (onKnowledgeClick != null) {
            for (km in kpMatches) {
                addLink(
                    clickable = LinkAnnotation.Clickable(
                        tag = "kp_${km.term.kpHash}",
                        styles = kpLinkStyle,
                        linkInteractionListener = {
                            onKnowledgeClick(km.term.name, km.term.kpHash)
                        },
                    ),
                    start = km.start,
                    end = km.endExclusive,
                )
            }
        }
    }
}

/**
 * Lightweight inline Markdown + KaTeX + code renderer for quiz stems, explanations, and knowledge snippets.
 * Uses native Compose [Text] with [AnnotatedString] for plain text, inline formatting, clickable knowledge links,
 * and simple inline math (zero WebView overhead), switching automatically to the offline KaTeX/Markdown WebView
 * only when complex LaTeX, display math, tables, or fenced code blocks are present.
 */
@Composable
fun StudyMarkdownBlock(
    markdown: String,
    modifier: Modifier = Modifier,
    highlightRegex: String? = null,
    backgroundColor: Color = StudyFlowTheme.colors.surface,
    plainTextStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    forceRich: Boolean = false,
    knowledgeTerms: List<KnowledgeTerm> = emptyList(),
    onKnowledgeClick: ((name: String, kpHash: String) -> Unit)? = null,
) {
    val colors = StudyFlowTheme.colors
    val useWebView = remember(markdown, forceRich) { shouldUseWebView(markdown, forceRich) }
    val currentOnKnowledgeClick by rememberUpdatedState(onKnowledgeClick)

    if (!useWebView) {
        val stableClick: ((String, String) -> Unit)? = if (onKnowledgeClick != null) {
            { name, hash -> currentOnKnowledgeClick?.invoke(name, hash) }
        } else {
            null
        }
        val annotated = remember(markdown, highlightRegex, colors, knowledgeTerms, onKnowledgeClick != null) {
            renderNativeMarkdown(
                markdown = markdown,
                highlightRegex = highlightRegex,
                colors = colors,
                knowledgeTerms = knowledgeTerms,
                onKnowledgeClick = stableClick,
            )
        }
        Text(
            text = annotated,
            style = plainTextStyle,
            color = colors.textPrimary,
            modifier = modifier,
        )
        return
    }

    var contentHeightDp by remember { mutableIntStateOf(64) }
    var renderVersion by remember { mutableIntStateOf(0) }
    var lastDispatchedVersion by remember { mutableIntStateOf(0) }
    var pageLoaded by remember { mutableStateOf(false) }
    val webViewRef = remember { mutableStateOf<WebView?>(null) }

    val currentColors by rememberUpdatedState(colors)
    val currentBgColor by rememberUpdatedState(backgroundColor)
    val currentOnContentHeight by rememberUpdatedState<(Int) -> Unit> { px ->
        if (px > 0 && lastDispatchedVersion == renderVersion) {
            contentHeightDp = px + 6
        }
    }

    LaunchedEffect(markdown) {
        contentHeightDp = 48
        renderVersion += 1
    }

    LaunchedEffect(pageLoaded, markdown, highlightRegex, knowledgeTerms) {
        if (!pageLoaded) return@LaunchedEffect
        val targetVersion = renderVersion
        val payload = withContext(Dispatchers.Default) {
            val encodedMarkdown = Json.encodeToString(markdown)
            val opts = buildJsonObject {
                put("compact", true)
                put("dark", currentColors.isDark)
                put("accent", currentColors.accent.toHexString())
                put("bg", currentBgColor.toHexString())
                if (!highlightRegex.isNullOrBlank()) put("highlightRegex", highlightRegex)
                if (knowledgeTerms.isNotEmpty() && currentOnKnowledgeClick != null) {
                    put(
                        "knowledgeTerms",
                        buildJsonArray {
                            for (t in knowledgeTerms) {
                                add(
                                    buildJsonObject {
                                        put("name", t.name)
                                        put("kp_hash", t.kpHash)
                                        if (t.regex.isNotBlank()) put("regex", t.regex)
                                        if (t.aliases.isNotEmpty()) {
                                            put(
                                                "aliases",
                                                buildJsonArray {
                                                    t.aliases.forEach { a -> add(kotlinx.serialization.json.JsonPrimitive(a)) }
                                                },
                                            )
                                        }
                                    },
                                )
                            }
                        },
                    )
                }
            }
            "window.sfRender($encodedMarkdown, $opts);"
        }
        lastDispatchedVersion = targetVersion
        webViewRef.value?.evaluateJavascript(payload, null)
    }

    LaunchedEffect(pageLoaded, colors.isDark, colors.accent, backgroundColor) {
        if (!pageLoaded) return@LaunchedEffect
        val accentHex = Json.encodeToString(colors.accent.toHexString())
        val bgHex = Json.encodeToString(backgroundColor.toHexString())
        webViewRef.value?.evaluateJavascript("window.sfSetTheme(${colors.isDark}, $accentHex, $bgHex);", null)
    }

    val context = LocalContext.current
    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.destroy()
            webViewRef.value = null
        }
    }

    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(contentHeightDp.coerceAtLeast(36).dp),
        factory = {
            createOfflineMarkdownWebView(
                context = context,
                onPageReady = { pageLoaded = true },
                onContentHeight = { px -> currentOnContentHeight(px) },
                onKnowledgeClick = { name, hash -> currentOnKnowledgeClick?.invoke(name, hash) },
            ).also { wv ->
                wv.isVerticalScrollBarEnabled = false
                wv.isHorizontalScrollBarEnabled = false
                webViewRef.value = wv
            }
        },
    )
}

/**
 * Full-screen scrollable offline Markdown + KaTeX + Highlight.js reader for long study materials.
 */
@Composable
fun FullMaterialWebView(
    markdown: String,
    initialScrollRatio: Float,
    jumpHeadingId: String?,
    searchRegex: String?,
    onScrollProgress: (Float, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = StudyFlowTheme.colors
    var pageLoaded by remember { mutableStateOf(false) }
    var renderedMarkdown by remember { mutableStateOf<String?>(null) }
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    val context = LocalContext.current

    val currentColors by rememberUpdatedState(colors)
    val currentInitialScrollRatio by rememberUpdatedState(initialScrollRatio)
    val currentJumpHeadingId by rememberUpdatedState(jumpHeadingId)
    val currentOnScrollProgress by rememberUpdatedState(onScrollProgress)

    LaunchedEffect(pageLoaded, markdown) {
        if (!pageLoaded) return@LaunchedEffect
        val encodedMarkdown = withContext(Dispatchers.Default) {
            Json.encodeToString(markdown)
        }
        val opts = buildJsonObject {
            put("compact", false)
            put("dark", currentColors.isDark)
            put("accent", currentColors.accent.toHexString())
            put("bg", currentColors.surface.toHexString())
            val jump = currentJumpHeadingId
            if (!jump.isNullOrBlank()) {
                put("jumpHeadingId", jump)
            } else if (currentInitialScrollRatio > 0.01f) {
                put("scrollRatio", currentInitialScrollRatio.toDouble())
            }
        }
        webViewRef.value?.evaluateJavascript("window.sfRender($encodedMarkdown, $opts);", null)
        renderedMarkdown = markdown
    }

    LaunchedEffect(pageLoaded, colors.isDark, colors.accent, colors.surface) {
        if (!pageLoaded) return@LaunchedEffect
        val accentHex = Json.encodeToString(colors.accent.toHexString())
        val bgHex = Json.encodeToString(colors.surface.toHexString())
        webViewRef.value?.evaluateJavascript("window.sfSetTheme(${colors.isDark}, $accentHex, $bgHex);", null)
    }

    LaunchedEffect(pageLoaded, renderedMarkdown, jumpHeadingId) {
        if (pageLoaded && renderedMarkdown == markdown && !jumpHeadingId.isNullOrBlank()) {
            webViewRef.value?.evaluateJavascript(
                "window.sfJumpToHeading(${Json.encodeToString(jumpHeadingId)});",
                null,
            )
        }
    }

    LaunchedEffect(pageLoaded, renderedMarkdown, searchRegex) {
        if (pageLoaded && renderedMarkdown == markdown) {
            val js = if (searchRegex.isNullOrBlank()) {
                "window.sfClearSearch();"
            } else {
                "window.sfSearch(${Json.encodeToString(searchRegex)});"
            }
            webViewRef.value?.evaluateJavascript(js, null)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.destroy()
            webViewRef.value = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            createOfflineMarkdownWebView(
                context = context,
                onPageReady = { pageLoaded = true },
                onScroll = { ratio, headingId -> currentOnScrollProgress(ratio, headingId) },
            ).also { wv ->
                webViewRef.value = wv
            }
        },
    )
}

@Volatile
private var cachedAssetLoader: WebViewAssetLoader? = null

private fun getOrCreateAssetLoader(context: Context): WebViewAssetLoader {
    cachedAssetLoader?.let { return it }
    val appContext = context.applicationContext
    return synchronized(WebViewAssetLoader::class.java) {
        cachedAssetLoader ?: WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(appContext))
            .build()
            .also { cachedAssetLoader = it }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createOfflineMarkdownWebView(
    context: Context,
    onPageReady: () -> Unit,
    onContentHeight: ((Int) -> Unit)? = null,
    onScroll: ((Float, String) -> Unit)? = null,
    onKnowledgeClick: ((String, String) -> Unit)? = null,
): WebView {
    val assetLoader = getOrCreateAssetLoader(context)

    return WebView(context).apply {
        setBackgroundColor(AndroidColor.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.builtInZoomControls = false
        settings.displayZoomControls = false

        addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onContentHeight(heightCssPx: Int) {
                    post { onContentHeight?.invoke(heightCssPx) }
                }

                @JavascriptInterface
                fun onScroll(ratio: Float, headingId: String) {
                    post { onScroll?.invoke(ratio, headingId) }
                }

                @JavascriptInterface
                fun onKnowledgeClick(name: String, kpHash: String) {
                    post { onKnowledgeClick?.invoke(name, kpHash) }
                }
            },
            "AndroidBridge",
        )

        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? = assetLoader.shouldInterceptRequest(request.url)

            override fun onPageFinished(view: WebView, url: String?) {
                onPageReady()
            }
        }

        loadUrl("https://appassets.androidplatform.net/assets/reader_engine/viewer.html")
    }
}
