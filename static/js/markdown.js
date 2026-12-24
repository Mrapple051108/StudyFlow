/**
 * StudyFlow Markdown + KaTeX + DOMPurify + Highlight.js + Knowledge Highlighter
 */
import { buildKnowledgeUrl } from './store.js';

/**
 * Step 1 & 2: Protect code spans/blocks first, then extract $$...$$ and $...$ math
 * using a deterministic linear scanner so LaTeX underscores/backslashes never get mangled by Marked.
 */
function protectMathOutsideCode(source) {
  const text = String(source ?? '').replace(/\r\n?/g, '\n');
  const codeTokens = [];
  const mathItems = [];

  // Protect fenced code blocks (``` or ~~~) and inline code spans (`...`)
  let codeProtected = '';
  let i = 0;
  const n = text.length;

  while (i < n) {
    const atLineStart = i === 0 || text[i - 1] === '\n';

    // Fenced code block
    if (atLineStart) {
      let ws = i;
      while (ws < n && (text[ws] === ' ' || text[ws] === '\t') && ws - i <= 3) ws++;
      const ch = text[ws];
      if ((ch === '`' || ch === '~') && text.slice(ws, ws + 3) === ch.repeat(3)) {
        let fenceLen = 3;
        while (ws + fenceLen < n && text[ws + fenceLen] === ch) fenceLen++;
        const nlIdx = text.indexOf('\n', ws + fenceLen);
        if (nlIdx !== -1) {
          let searchFrom = nlIdx + 1;
          let endIdx = n;
          while (searchFrom < n) {
            const nextNl = text.indexOf('\n', searchFrom);
            const lineEnd = nextNl === -1 ? n : nextNl;
            const line = text.slice(searchFrom, lineEnd).trim();
            if (line.startsWith(ch.repeat(fenceLen)) && /^([`~]+)$/.test(line)) {
              endIdx = nextNl === -1 ? n : nextNl + 1;
              break;
            }
            if (nextNl === -1) break;
            searchFrom = nextNl + 1;
          }
          const idx = codeTokens.length;
          codeTokens.push(text.slice(i, endIdx));
          codeProtected += `ZXCODEPROT${idx}XZ`;
          i = endIdx;
          continue;
        }
      }
    }

    // Inline code span (`...`)
    if (text[i] === '`' && (i === 0 || text[i - 1] !== '\\')) {
      let tickCount = 1;
      while (i + tickCount < n && text[i + tickCount] === '`') tickCount++;
      const closingFence = '`'.repeat(tickCount);
      let j = i + tickCount;
      let found = -1;
      while (j < n) {
        if (text[j] === '`') {
          let c = 1;
          while (j + c < n && text[j + c] === '`') c++;
          if (c === tickCount) {
            found = j + c;
            break;
          }
          j += c;
        } else {
          j++;
        }
      }
      if (found !== -1) {
        const idx = codeTokens.length;
        codeTokens.push(text.slice(i, found));
        codeProtected += `ZXCODEPROT${idx}XZ`;
        i = found;
        continue;
      }
    }

    codeProtected += text[i];
    i++;
  }

  // Extract $$...$$ and $...$ from non-code text
  let mathProtected = '';
  i = 0;
  const m = codeProtected.length;

  while (i < m) {
    // Skip escaped \$
    if (codeProtected[i] === '\\' && i + 1 < m && codeProtected[i + 1] === '$') {
      mathProtected += '\\$';
      i += 2;
      continue;
    }

    // Display math $$...$$
    if (codeProtected[i] === '$' && i + 1 < m && codeProtected[i + 1] === '$') {
      let j = i + 2;
      let found = -1;
      while (j < m - 1) {
        if (codeProtected[j] === '\\') {
          j += 2;
          continue;
        }
        if (codeProtected[j] === '$' && codeProtected[j + 1] === '$') {
          found = j;
          break;
        }
        j++;
      }
      if (found !== -1) {
        const expr = codeProtected.slice(i + 2, found).trim();
        const idx = mathItems.length;
        mathItems.push({ expr, displayMode: true });
        mathProtected += `ZXMATHBLOCK${idx}XZ`;
        i = found + 2;
        continue;
      }
    }

    // Inline math $...$
    if (codeProtected[i] === '$') {
      let j = i + 1;
      let found = -1;
      while (j < m) {
        if (codeProtected[j] === '\\') {
          j += 2;
          continue;
        }
        if (codeProtected[j] === '\n') {
          // Do not span inline math across line breaks
          break;
        }
        if (codeProtected[j] === '$') {
          found = j;
          break;
        }
        j++;
      }
      if (found !== -1 && found > i + 1) {
        const rawInner = codeProtected.slice(i + 1, found);
        // Guard against currency patterns like "$5 ... $10" where inner starts/ends awkwardly with space & pure digits
        const looksLikeCurrency = /^\s/.test(rawInner) && /\s$/.test(rawInner);
        if (!looksLikeCurrency) {
          const idx = mathItems.length;
          mathItems.push({ expr: rawInner.trim(), displayMode: false });
          mathProtected += `ZXMATHINLINE${idx}XZ`;
          i = found + 1;
          continue;
        }
      }
    }

    mathProtected += codeProtected[i];
    i++;
  }

  // CommonMark CJK punctuation flanking fix (safe: code & math are already replaced with alphanumeric tokens)
  const cjkFixed = mathProtected
    .replace(/([（()）【】「」『』《》“”‘’：；，。！？、])\*\*(?=[^\s*])/g, '$1\u200B**')
    .replace(/([^\s*])\*\*([（()）【】「」『』《》“”‘’])/g, '$1**\u200B$2');

  // Restore code tokens before Marked parses Markdown
  const restoredForMarked = cjkFixed.replace(/ZXCODEPROT(\d+)XZ/g, (_, idx) => codeTokens[Number(idx)]);
  return { restoredForMarked, mathItems };
}

function renderKatexExpr(expr, displayMode) {
  if (window.katex && typeof window.katex.renderToString === 'function') {
    return window.katex.renderToString(expr, {
      displayMode,
      throwOnError: false,
      strict: false,
    });
  }
  return displayMode ? `<pre>$$${expr}$$</pre>` : `<code>$${expr}$</code>`;
}

/**
 * Render Markdown + KaTeX + DOMPurify + Highlight.js into HTML string,
 * and post-process DOM inside a target element (table-scroll, math-scroll, heading IDs, code highlight).
 */
export function renderMarkdownToElement(containerEl, markdownText, options = {}) {
  if (!containerEl) return;

  const { restoredForMarked, mathItems } = protectMathOutsideCode(markdownText || '');

  let rawHtml = restoredForMarked;
  if (window.marked && typeof window.marked.parse === 'function') {
    rawHtml = window.marked.parse(restoredForMarked, {
      gfm: true,
      breaks: Boolean(options.breaks),
    });
  }

  let cleanHtml = rawHtml;
  if (window.DOMPurify && typeof window.DOMPurify.sanitize === 'function') {
    cleanHtml = window.DOMPurify.sanitize(rawHtml, {
      ADD_ATTR: ['id', 'class', 'data-kp', 'target', 'rel'],
    });
  }

  // Strip temporary flanking ZWS and unwrap display math blocks
  cleanHtml = cleanHtml.replace(/\u200B/g, '');
  cleanHtml = cleanHtml.replace(/<p>\s*(ZXMATHBLOCK\d+XZ)\s*<\/p>/g, '$1');

  // Restore math tokens via KaTeX
  cleanHtml = cleanHtml.replace(/ZXMATH(BLOCK|INLINE)(\d+)XZ/g, (_, kind, idxStr) => {
    const item = mathItems[Number(idxStr)];
    if (!item) return '';
    return renderKatexExpr(item.expr, kind === 'BLOCK');
  });

  containerEl.innerHTML = cleanHtml;

  // Assign deterministic heading IDs matching backend sec-1, sec-2, ... (or provided toc)
  const toc = Array.isArray(options.toc) ? options.toc : null;
  const headings = containerEl.querySelectorAll('h1, h2, h3, h4, h5, h6');
  headings.forEach((h, idx) => {
    if (toc && toc[idx] && toc[idx].id) {
      h.id = toc[idx].id;
    } else if (!h.id) {
      h.id = `sec-${idx + 1}`;
    }
  });

  // Wrap tables in horizontal scroll wrappers
  containerEl.querySelectorAll('table').forEach((table) => {
    if (table.parentElement?.classList.contains('table-scroll')) return;
    const wrapper = document.createElement('div');
    wrapper.className = 'table-scroll';
    table.parentNode.insertBefore(wrapper, table);
    wrapper.appendChild(table);
  });

  // Wrap display math in horizontal scroll wrappers
  containerEl.querySelectorAll('.katex-display').forEach((mathEl) => {
    if (mathEl.parentElement?.classList.contains('math-scroll')) return;
    const wrapper = document.createElement('div');
    wrapper.className = 'math-scroll';
    mathEl.parentNode.insertBefore(wrapper, mathEl);
    wrapper.appendChild(mathEl);
  });

  // Syntax highlight code blocks
  if (window.hljs && typeof window.hljs.highlightElement === 'function') {
    containerEl.querySelectorAll('pre code').forEach((codeEl) => {
      try {
        window.hljs.highlightElement(codeEl);
      } catch {
        // Ignore highlight failures for exotic pseudocode blocks
      }
    });
  }

  // Make external links safe
  containerEl.querySelectorAll('a[href^="http"]').forEach((a) => {
    a.setAttribute('target', '_blank');
    a.setAttribute('rel', 'noopener noreferrer');
  });
}

function escapeRegExp(str) {
  return String(str).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

function isInsideExcludedNode(node) {
  let cur = node.parentElement;
  while (cur) {
    const tag = cur.tagName;
    if (
      tag === 'A' ||
      tag === 'CODE' ||
      tag === 'PRE' ||
      tag === 'SCRIPT' ||
      tag === 'STYLE' ||
      tag === 'TEXTAREA' ||
      tag === 'BUTTON' ||
      tag === 'SVG' ||
      cur.classList.contains('katex') ||
      cur.classList.contains('katex-display') ||
      cur.classList.contains('kp-inline-link')
    ) {
      return true;
    }
    cur = cur.parentElement;
  }
  return false;
}

/**
 * Safely walk text nodes in containerEl and wrap matched knowledge terms in clickable links.
 */
export function highlightKnowledgeInContainer(containerEl, courseId, terms) {
  if (!containerEl || !courseId || !Array.isArray(terms) || terms.length === 0) return;

  // Build compiled matchers sorted by longest primary/regex preference
  const compiled = [];
  for (const term of terms) {
    if (!term || !term.name) continue;
    let re = null;
    if (term.regex) {
      try {
        re = new RegExp(term.regex, 'gi');
      } catch {
        re = null;
      }
    }
    if (!re) {
      const variants = [term.name, ...(Array.isArray(term.aliases) ? term.aliases : [])]
        .filter((v) => v && String(v).trim().length >= 2)
        .sort((a, b) => b.length - a.length)
        .map(escapeRegExp);
      if (variants.length === 0) continue;
      try {
        re = new RegExp(`(${variants.join('|')})`, 'gi');
      } catch {
        continue;
      }
    }
    compiled.push({
      name: term.name,
      kp_hash: term.kp_hash || '',
      re,
      weight: term.name.length,
    });
  }

  if (compiled.length === 0) return;
  compiled.sort((a, b) => b.weight - a.weight);

  const walker = document.createTreeWalker(containerEl, NodeFilter.SHOW_TEXT);
  const textNodes = [];
  let node;
  while ((node = walker.nextNode())) {
    if (!node.nodeValue || !node.nodeValue.trim()) continue;
    if (isInsideExcludedNode(node)) continue;
    textNodes.push(node);
  }

  for (const textNode of textNodes) {
    const text = textNode.nodeValue;
    // Collect non-overlapping matches across all terms (longest/earliest wins)
    const matches = [];
    for (const item of compiled) {
      item.re.lastIndex = 0;
      let m;
      let guard = 0;
      while ((m = item.re.exec(text)) !== null && guard++ < 50) {
        if (!m[0] || m[0].length === 0) {
          item.re.lastIndex++;
          continue;
        }
        matches.push({
          start: m.index,
          end: m.index + m[0].length,
          text: m[0],
          term: item,
        });
      }
    }
    if (matches.length === 0) continue;

    matches.sort((a, b) => a.start - b.start || (b.end - b.start) - (a.end - a.start));
    const accepted = [];
    let cursor = 0;
    for (const m of matches) {
      if (m.start >= cursor) {
        accepted.push(m);
        cursor = m.end;
      }
    }
    if (accepted.length === 0) continue;

    const frag = document.createDocumentFragment();
    let pos = 0;
    for (const m of accepted) {
      if (m.start > pos) {
        frag.appendChild(document.createTextNode(text.slice(pos, m.start)));
      }
      const a = document.createElement('a');
      a.className = 'kp-inline-link';
      a.href = buildKnowledgeUrl(courseId, m.term.name, m.term.kp_hash);
      a.target = '_blank';
      a.rel = 'noopener';
      a.title = `查看「${m.term.name}」关联资料`;
      a.textContent = m.text;
      frag.appendChild(a);
      pos = m.end;
    }
    if (pos < text.length) {
      frag.appendChild(document.createTextNode(text.slice(pos)));
    }
    textNode.parentNode.replaceChild(frag, textNode);
  }
}

/**
 * Highlight search/regex query terms in warm amber <mark class="kp-match-mark"> safely.
 * Returns array of inserted <mark> elements for prev/next navigation.
 */
export function highlightQueryInContainer(containerEl, regexStr, fallbackQuery = '') {
  if (!containerEl) return [];

  // Clear previous marks if re-running (e.g. reader in-page search)
  containerEl.querySelectorAll('mark.kp-match-mark').forEach((mark) => {
    const parent = mark.parentNode;
    if (parent) {
      parent.replaceChild(document.createTextNode(mark.textContent), mark);
      parent.normalize();
    }
  });

  let re = null;
  if (regexStr) {
    try {
      re = new RegExp(regexStr, 'gi');
    } catch {
      re = null;
    }
  }
  if (!re && fallbackQuery && fallbackQuery.trim()) {
    try {
      re = new RegExp(escapeRegExp(fallbackQuery.trim()), 'gi');
    } catch {
      re = null;
    }
  }
  if (!re) return [];

  const walker = document.createTreeWalker(containerEl, NodeFilter.SHOW_TEXT);
  const textNodes = [];
  let node;
  while ((node = walker.nextNode())) {
    if (!node.nodeValue || !node.nodeValue.trim()) continue;
    if (isInsideExcludedNode(node)) continue;
    textNodes.push(node);
  }

  const createdMarks = [];
  for (const textNode of textNodes) {
    const text = textNode.nodeValue;
    re.lastIndex = 0;
    const ranges = [];
    let m;
    let guard = 0;
    while ((m = re.exec(text)) !== null && guard++ < 80) {
      if (!m[0]) {
        re.lastIndex++;
        continue;
      }
      ranges.push({ start: m.index, end: m.index + m[0].length, text: m[0] });
    }
    if (ranges.length === 0) continue;

    const frag = document.createDocumentFragment();
    let pos = 0;
    for (const r of ranges) {
      if (r.start > pos) {
        frag.appendChild(document.createTextNode(text.slice(pos, r.start)));
      }
      const mark = document.createElement('mark');
      mark.className = 'kp-match-mark';
      mark.textContent = r.text;
      frag.appendChild(mark);
      createdMarks.push(mark);
      pos = r.end;
    }
    if (pos < text.length) {
      frag.appendChild(document.createTextNode(text.slice(pos)));
    }
    textNode.parentNode.replaceChild(frag, textNode);
  }
  return createdMarks;
}
