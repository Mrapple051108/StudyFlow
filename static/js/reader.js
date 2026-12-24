/**
 * StudyFlow Materials Reader View (#/reader & #/reader/:docHash/:headingId?)
 */
import { api } from './api.js';
import {
  getCurrentCourse,
  getReaderFontSize,
  setReaderFontSize,
  escapeHtml,
  showToast,
} from './store.js';
import { renderMarkdownToElement, highlightQueryInContainer } from './markdown.js';

let activeCleanup = null;

export function cleanupReader() {
  if (typeof activeCleanup === 'function') {
    activeCleanup();
    activeCleanup = null;
  }
}

export async function renderReaderView(containerEl, docHash, headingId, navigate) {
  cleanupReader();

  const course = getCurrentCourse();
  if (!course) {
    containerEl.innerHTML = `<div class="container-narrow"><div class="card empty-state"><p>请先选择课程。</p></div></div>`;
    return;
  }

  if (!docHash) {
    await renderMaterialList(containerEl, course, navigate);
  } else {
    await renderMaterialDocument(containerEl, course, docHash, headingId, navigate);
  }
}

async function renderMaterialList(containerEl, course, navigate) {
  containerEl.innerHTML = `
    <div class="container-narrow">
      <div class="loading-state">
        <div class="spinner"></div>
        <p>正在加载「${escapeHtml(course.name)}」复习资料...</p>
      </div>
    </div>
  `;

  try {
    const res = await api.getMaterials(course.id);
    const materials = res?.materials || [];

    if (materials.length === 0) {
      containerEl.innerHTML = `
        <div class="container-narrow">
          <div class="card empty-state">
            <p>当前课程暂无复习资料。</p>
          </div>
        </div>
      `;
      return;
    }

    const cardsHtml = materials.map((mat) => {
      const pct = Math.max(0, Math.min(100, Math.round((mat.scroll_ratio || 0) * 100)));
      return `
        <button type="button" class="material-card" data-doc-hash="${escapeHtml(mat.doc_hash)}">
          <div class="row-between" style="width:100%;align-items:flex-start">
            <div>
              <div style="font-size:1.02rem;font-weight:700">${escapeHtml(mat.title || mat.filename)}</div>
              <div class="text-sm text-muted" style="margin-top:3px">
                ${escapeHtml(mat.filename)} · ${mat.heading_count ?? 0} 个章节 · 约 ${mat.read_minutes ?? 1} 分钟
              </div>
            </div>
            <span class="badge ${pct > 0 ? 'badge-accent' : ''}">已读 ${pct}%</span>
          </div>
          <div class="progress-mini-track">
            <div class="progress-mini-fill" style="width:${pct}%"></div>
          </div>
        </button>
      `;
    }).join('');

    containerEl.innerHTML = `
      <div class="container-narrow stack-md">
        <div class="row-between">
          <div>
            <h1 class="card-title" style="font-size:1.25rem">${escapeHtml(course.name)} · 复习资料</h1>
            <p class="card-subtitle">共 ${materials.length} 篇讲义，支持公式、表格、代码高亮与断点续读</p>
          </div>
        </div>
        <div class="stack-sm">${cardsHtml}</div>
      </div>
    `;

    containerEl.querySelectorAll('[data-doc-hash]').forEach((btn) => {
      btn.addEventListener('click', () => {
        navigate(`#/reader/${btn.dataset.docHash}`);
      });
    });
  } catch (err) {
    containerEl.innerHTML = `
      <div class="container-narrow">
        <div class="card empty-state">
          <p>${escapeHtml(err.message || '加载资料列表失败')}</p>
        </div>
      </div>
    `;
  }
}

async function renderMaterialDocument(containerEl, course, docHash, headingId, navigate) {
  containerEl.innerHTML = `
    <div class="container-narrow">
      <div class="loading-state">
        <div class="spinner"></div>
        <p>正在渲染资料正文...</p>
      </div>
    </div>
  `;

  let doc;
  try {
    doc = await api.getMaterialDetail(course.id, docHash);
  } catch (err) {
    containerEl.innerHTML = `
      <div class="container-narrow">
        <div class="card empty-state">
          <p>${escapeHtml(err.message || '加载资料失败')}</p>
          <button type="button" class="btn btn-secondary" id="btn-back-materials">返回资料列表</button>
        </div>
      </div>
    `;
    containerEl.querySelector('#btn-back-materials')?.addEventListener('click', () => navigate('#/reader'));
    return;
  }

  const toc = Array.isArray(doc.toc) ? doc.toc : [];
  const hasToc = toc.length > 0;
  let fontSize = getReaderFontSize();

  const tocItemsHtml = toc.map((item) => {
    const lvl = Math.min(4, Math.max(1, Number(item.level) || 1));
    return `
      <button type="button" class="toc-item toc-level-${lvl}" data-toc-target="${escapeHtml(item.id)}">
        ${escapeHtml(item.text)}
      </button>
    `;
  }).join('');

  containerEl.innerHTML = `
    <div class="container-wide">
      <div class="reader-toolbar">
        <div class="row-wrap">
          <button type="button" class="btn btn-secondary btn-sm" id="btn-reader-back">← 资料列表</button>
          ${hasToc ? `<button type="button" class="btn btn-secondary btn-sm" id="btn-reader-toc">目录</button>` : ''}
        </div>

        <div class="reader-search-bar">
          <input type="search" class="text-input" id="reader-search-input" placeholder="页内搜索关键词..." aria-label="页内搜索关键词" />
          <span class="text-sm text-muted mono" id="reader-search-count" style="white-space:nowrap"></span>
          <button type="button" class="btn btn-ghost btn-sm" id="btn-search-prev" title="上一个" hidden>↑</button>
          <button type="button" class="btn btn-ghost btn-sm" id="btn-search-next" title="下一个" hidden>↓</button>
        </div>

        <div class="pill-group" role="group" aria-label="阅读字号">
          <button type="button" class="choice-pill ${fontSize === 'sm' ? 'is-selected' : ''}" style="min-height:32px;padding:0 10px;font-size:0.78rem" data-font-size="sm">小</button>
          <button type="button" class="choice-pill ${fontSize === 'md' ? 'is-selected' : ''}" style="min-height:32px;padding:0 10px;font-size:0.78rem" data-font-size="md">中</button>
          <button type="button" class="choice-pill ${fontSize === 'lg' ? 'is-selected' : ''}" style="min-height:32px;padding:0 10px;font-size:0.78rem" data-font-size="lg">大</button>
        </div>
      </div>

      <div class="reader-layout ${hasToc ? 'has-toc' : ''}">
        ${hasToc ? `
          <aside class="reader-toc-desktop card card-compact">
            <div class="section-heading">章节目录</div>
            <div class="toc-list" id="desktop-toc-list">${tocItemsHtml}</div>
          </aside>
        ` : ''}

        <article class="card reader-font-${fontSize}" id="reader-article-card">
          <div style="margin-bottom:14px;padding-bottom:12px;border-bottom:1px solid var(--border-hairline)">
            <h1 style="margin:0;font-size:1.35rem;line-height:1.35">${escapeHtml(doc.title || doc.filename)}</h1>
            <div class="text-sm text-muted" style="margin-top:4px">${escapeHtml(doc.filename)}</div>
          </div>
          <div class="markdown-body" id="reader-markdown-body"></div>
        </article>
      </div>
    </div>
  `;

  const mdBody = containerEl.querySelector('#reader-markdown-body');
  renderMarkdownToElement(mdBody, doc.content || '', { toc });

  // Jump to deep-linked headingId or restore saved scroll_ratio
  requestAnimationFrame(() => {
    if (headingId) {
      jumpToHeading(containerEl, headingId);
    } else if (doc.scroll_ratio && doc.scroll_ratio > 0.02) {
      const maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
      window.scrollTo({ top: Math.round(maxScroll * doc.scroll_ratio), behavior: 'auto' });
    }
  });

  // Navigation & Font Size
  containerEl.querySelector('#btn-reader-back')?.addEventListener('click', () => navigate('#/reader'));

  containerEl.querySelectorAll('[data-font-size]').forEach((btn) => {
    btn.addEventListener('click', () => {
      fontSize = btn.dataset.fontSize;
      setReaderFontSize(fontSize);
      const card = containerEl.querySelector('#reader-article-card');
      if (card) {
        card.classList.remove('reader-font-sm', 'reader-font-md', 'reader-font-lg');
        card.classList.add(`reader-font-${fontSize}`);
      }
      containerEl.querySelectorAll('[data-font-size]').forEach((b) => {
        b.classList.toggle('is-selected', b.dataset.fontSize === fontSize);
      });
    });
  });

  // Desktop TOC clicks
  containerEl.querySelectorAll('#desktop-toc-list [data-toc-target]').forEach((btn) => {
    btn.addEventListener('click', () => {
      jumpToHeading(containerEl, btn.dataset.tocTarget);
    });
  });

  // Mobile/Quick TOC Drawer
  containerEl.querySelector('#btn-reader-toc')?.addEventListener('click', () => {
    openTocDrawer(toc, (targetId) => jumpToHeading(containerEl, targetId));
  });

  // In-page keyword search
  let searchMatches = [];
  let searchIdx = -1;
  const searchInput = containerEl.querySelector('#reader-search-input');
  const searchCountEl = containerEl.querySelector('#reader-search-count');
  const prevBtn = containerEl.querySelector('#btn-search-prev');
  const nextBtn = containerEl.querySelector('#btn-search-next');

  function focusMatch(nextIndex) {
    if (searchMatches.length === 0) return;
    searchMatches.forEach((m) => m.classList.remove('is-current'));
    searchIdx = (nextIndex + searchMatches.length) % searchMatches.length;
    const target = searchMatches[searchIdx];
    target.classList.add('is-current');
    target.scrollIntoView({ behavior: 'smooth', block: 'center' });
    if (searchCountEl) searchCountEl.textContent = `${searchIdx + 1}/${searchMatches.length}`;
  }

  let searchDebounce = null;
  searchInput?.addEventListener('input', () => {
    clearTimeout(searchDebounce);
    searchDebounce = setTimeout(() => {
      const q = searchInput.value.trim();
      searchMatches = highlightQueryInContainer(mdBody, '', q);
      searchIdx = -1;
      if (!q) {
        if (searchCountEl) searchCountEl.textContent = '';
        if (prevBtn) prevBtn.hidden = true;
        if (nextBtn) nextBtn.hidden = true;
        return;
      }
      if (prevBtn) prevBtn.hidden = searchMatches.length === 0;
      if (nextBtn) nextBtn.hidden = searchMatches.length === 0;
      if (searchMatches.length > 0) {
        focusMatch(0);
      } else if (searchCountEl) {
        searchCountEl.textContent = '0/0';
      }
    }, 180);
  });

  prevBtn?.addEventListener('click', () => focusMatch(searchIdx - 1));
  nextBtn?.addEventListener('click', () => focusMatch(searchIdx + 1));

  // Scroll Progress + Active TOC tracking
  let currentHeadingId = headingId || (toc[0]?.id || '');
  let saveTimer = null;

  const headingEls = Array.from(mdBody.querySelectorAll('h1[id], h2[id], h3[id], h4[id]'));

  const onScroll = () => {
    // Active heading detection
    for (let i = headingEls.length - 1; i >= 0; i--) {
      const rect = headingEls[i].getBoundingClientRect();
      if (rect.top <= 140) {
        currentHeadingId = headingEls[i].id;
        break;
      }
    }
    containerEl.querySelectorAll('#desktop-toc-list [data-toc-target]').forEach((btn) => {
      btn.classList.toggle('is-active', btn.dataset.tocTarget === currentHeadingId);
    });

    clearTimeout(saveTimer);
    saveTimer = setTimeout(() => {
      const maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
      const ratio = Math.max(0, Math.min(1, window.scrollY / maxScroll));
      api.saveReadingProgress(course.id, docHash, {
        scroll_ratio: Number(ratio.toFixed(4)),
        last_heading_id: currentHeadingId || null,
      }).catch(() => {});
    }, 700);
  };

  window.addEventListener('scroll', onScroll, { passive: true });
  activeCleanup = () => {
    window.removeEventListener('scroll', onScroll);
    clearTimeout(saveTimer);
    clearTimeout(searchDebounce);
  };
}

function jumpToHeading(containerEl, headingId) {
  if (!headingId) return;
  const target = document.getElementById(headingId) || containerEl.querySelector(`[id="${CSS.escape(headingId)}"]`);
  if (!target) {
    showToast('未找到对应章节锚点');
    return;
  }
  target.scrollIntoView({ behavior: 'smooth', block: 'start' });
  target.classList.remove('heading-flash');
  void target.offsetWidth;
  target.classList.add('heading-flash');
}

function openTocDrawer(toc, onSelect) {
  const backdrop = document.getElementById('modal-backdrop');
  if (!backdrop) return;

  const itemsHtml = toc.map((item) => {
    const lvl = Math.min(4, Math.max(1, Number(item.level) || 1));
    return `
      <button type="button" class="toc-item toc-level-${lvl}" data-drawer-toc="${escapeHtml(item.id)}">
        ${escapeHtml(item.text)}
      </button>
    `;
  }).join('');

  backdrop.innerHTML = `
    <div class="modal-panel" role="dialog" aria-modal="true" aria-label="章节目录">
      <div class="modal-header">
        <h3 class="modal-title">章节目录</h3>
        <button type="button" class="icon-btn" id="modal-close-btn" aria-label="关闭">✕</button>
      </div>
      <div class="modal-body toc-list">
        ${itemsHtml}
      </div>
    </div>
  `;
  backdrop.hidden = false;

  const close = () => {
    backdrop.hidden = true;
    backdrop.innerHTML = '';
  };

  backdrop.querySelector('#modal-close-btn')?.addEventListener('click', close);
  backdrop.addEventListener('click', (e) => {
    if (e.target === backdrop) close();
  }, { once: true });

  backdrop.querySelectorAll('[data-drawer-toc]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const targetId = btn.dataset.drawerToc;
      close();
      onSelect(targetId);
    });
  });
}
