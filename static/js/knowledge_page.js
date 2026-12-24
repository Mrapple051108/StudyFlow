/**
 * StudyFlow Standalone Knowledge Snippet Page (static/knowledge.html)
 */
import { api } from './api.js';
import {
  initTheme,
  toggleTheme,
  applyCourseAccent,
  escapeHtml,
} from './store.js';
import {
  renderMarkdownToElement,
  highlightQueryInContainer,
} from './markdown.js';

async function bootstrapKnowledgePage() {
  initTheme();

  document.getElementById('btn-theme-toggle')?.addEventListener('click', toggleTheme);
  document.getElementById('btn-close-page')?.addEventListener('click', () => {
    window.close();
    // If browser blocks window.close() (not opened by script), fall back to main SPA
    setTimeout(() => {
      if (!window.closed) {
        window.location.href = '/';
      }
    }, 120);
  });

  const mainEl = document.getElementById('knowledge-main');
  const params = new URLSearchParams(window.location.search);
  const courseId = params.get('course') || '';
  const kpQuery = params.get('kp') || '';
  const kpHash = params.get('kp_hash') || '';

  if (!courseId || (!kpQuery && !kpHash)) {
    mainEl.innerHTML = `
      <div class="container-narrow">
        <div class="card empty-state">
          <p>缺少知识点或课程查询参数。</p>
          <a href="/" class="btn btn-secondary">返回 StudyFlow 主页</a>
        </div>
      </div>
    `;
    return;
  }

  try {
    // Sync course accent color in parallel with knowledge search
    const [searchRes, coursesRes] = await Promise.all([
      api.searchKnowledge(courseId, kpQuery, kpHash),
      api.getCourses().catch(() => ({ courses: [] })),
    ]);

    const courseObj = (coursesRes?.courses || []).find((c) => c.id === courseId);
    if (courseObj?.accent_color) {
      applyCourseAccent(courseObj.accent_color);
    }

    const title = searchRes.query || kpQuery || '知识点切片';
    document.title = `${title} · 知识点溯源 · StudyFlow`;

    const aliases = Array.isArray(searchRes.aliases) ? searchRes.aliases : [];
    const snippets = Array.isArray(searchRes.snippets) ? searchRes.snippets : [];

    const aliasesHtml = aliases.length > 0
      ? `<div class="tag-row">${aliases.map((a) => `<span class="badge">${escapeHtml(a)}</span>`).join('')}</div>`
      : '';

    const snippetsHtml = snippets.length > 0
      ? snippets.map((snip, idx) => {
          const breadcrumb = Array.isArray(snip.breadcrumb) && snip.breadcrumb.length > 0
            ? snip.breadcrumb.join(' › ')
            : (snip.doc_title || snip.filename || '课程资料');
          const isHeadingMatch = snip.match_type === 'heading' || snip.match_type === 'title';
          const readerHashUrl = `/#/reader/${encodeURIComponent(snip.doc_hash)}${snip.heading_id ? `/${encodeURIComponent(snip.heading_id)}` : ''}`;

          return `
            <article class="snippet-card">
              <div class="snippet-header">
                <div class="stack-sm" style="gap:4px">
                  <div class="row-wrap">
                    <span class="badge badge-accent">${escapeHtml(snip.doc_title || snip.filename)}</span>
                    <span class="badge ${isHeadingMatch ? 'badge-correct' : 'badge-partial'}">
                      ${isHeadingMatch ? '标题精准命中' : '正文上下文命中'}
                    </span>
                  </div>
                  <div class="breadcrumb-trail">${escapeHtml(breadcrumb)}</div>
                </div>
              </div>

              <div class="markdown-body" id="snippet-md-${idx}"></div>

              <div class="snippet-footer">
                <a class="btn btn-secondary btn-sm" href="${readerHashUrl}">
                  在完整资料中定位阅读 →
                </a>
              </div>
            </article>
          `;
        }).join('')
      : `
        <div class="card empty-state">
          <p>在当前课程资料中未匹配到「${escapeHtml(title)}」的相关切片。</p>
          <a href="/#/reader" class="btn btn-secondary">前往完整资料库浏览</a>
        </div>
      `;

    mainEl.innerHTML = `
      <div class="container-narrow stack-md">
        <section class="card">
          <div class="row-wrap" style="margin-bottom:8px">
            <span class="badge badge-accent">${escapeHtml(searchRes.course_name || courseObj?.name || courseId)}</span>
            <span class="badge">关联题库 ${searchRes.related_question_count ?? 0} 题</span>
            <span class="badge">命中切片 ${snippets.length} 处</span>
          </div>
          <h1 style="margin:0;font-size:1.35rem;font-weight:700">${escapeHtml(title)}</h1>
          ${aliasesHtml}
        </section>

        <section>${snippetsHtml}</section>
      </div>
    `;

    snippets.forEach((snip, idx) => {
      const mdEl = mainEl.querySelector(`#snippet-md-${idx}`);
      if (mdEl) {
        renderMarkdownToElement(mdEl, snip.markdown || '');
        highlightQueryInContainer(mdEl, searchRes.matched_regex, title);
      }
    });
  } catch (err) {
    mainEl.innerHTML = `
      <div class="container-narrow">
        <div class="card empty-state">
          <p>${escapeHtml(err.message || '知识点检索失败')}</p>
          <a href="/" class="btn btn-secondary">返回 StudyFlow 主页</a>
        </div>
      </div>
    `;
  }
}

bootstrapKnowledgePage();
