/**
 * StudyFlow Score & Visualization Report View (#/report/:sessionId)
 */
import { api } from './api.js';
import {
  state,
  TYPE_LABELS,
  applyCourseAccent,
  setActiveSessionId,
  getShuffleOptions,
  buildKnowledgeUrl,
  escapeHtml,
  formatDuration,
  showToast,
} from './store.js';
import {
  renderMarkdownToElement,
  highlightKnowledgeInContainer,
} from './markdown.js';

let chartInstances = [];
let activeCleanup = null;

export function cleanupReport() {
  chartInstances.forEach((c) => {
    try { c.destroy(); } catch {}
  });
  chartInstances = [];
  if (typeof activeCleanup === 'function') {
    activeCleanup();
    activeCleanup = null;
  }
}

export async function renderReportView(containerEl, sessionId, navigate) {
  cleanupReport();

  containerEl.innerHTML = `
    <div class="container-wide">
      <div class="loading-state">
        <div class="spinner"></div>
        <p>正在生成练习成绩与知识点分析报告...</p>
      </div>
    </div>
  `;

  let report;
  try {
    report = await api.getQuizReport(sessionId);
  } catch (err) {
    containerEl.innerHTML = `
      <div class="container-wide">
        <div class="card empty-state">
          <p>${escapeHtml(err.message || '加载报告失败')}</p>
          <button type="button" class="btn btn-secondary" id="btn-report-err-home">返回主页</button>
        </div>
      </div>
    `;
    containerEl.querySelector('#btn-report-err-home')?.addEventListener('click', () => navigate('#/home'));
    return;
  }

  const course = state.courses.find((c) => c.id === report.course_id);
  if (course) applyCourseAccent(course.accent_color);
  setActiveSessionId(report.course_id, null);

  let terms = state.knowledgeTermsByCourse.get(report.course_id);
  if (!terms) {
    try {
      const res = await api.getKnowledgeTerms(report.course_id);
      terms = res?.terms || [];
      state.knowledgeTermsByCourse.set(report.course_id, terms);
    } catch {
      terms = [];
    }
  }

  const pct = Math.max(0, Math.min(100, Math.round(report.percentage ?? 0)));
  const radius = 50;
  const circumference = 2 * Math.PI * radius;
  const targetOffset = circumference * (1 - pct / 100);

  const wrongKps = Array.isArray(report.wrong_knowledge_points) ? report.wrong_knowledge_points : [];
  const typeRows = Array.isArray(report.type_breakdown) ? report.type_breakdown : [];
  const moduleRows = Array.isArray(report.module_breakdown) ? report.module_breakdown : [];
  const items = Array.isArray(report.items) ? report.items : [];
  const wrongItems = items.filter((item) => item.locked && item.is_correct !== 1 && item.is_correct !== true);

  const kpBarsHtml = wrongKps.length > 0
    ? wrongKps.map((kp) => `
        <a class="kp-bar-item" href="${escapeHtml(buildKnowledgeUrl(report.course_id, kp.name, kp.kp_hash))}" target="_blank" rel="noopener">
          <div class="kp-bar-top">
            <span># ${escapeHtml(kp.name)}</span>
            <span class="mono text-sm">${kp.error_count} 次 · ${Math.round(kp.share_pct || 0)}%</span>
          </div>
          <div class="kp-bar-track">
            <div class="kp-bar-fill" style="width:${Math.max(4, Math.min(100, kp.share_pct || 0))}%"></div>
          </div>
        </a>
      `).join('')
    : `<p class="text-sm text-muted">本次作答无错误知识点记录，全对通过！</p>`;

  containerEl.innerHTML = `
    <div class="container-wide stack-md">
      <!-- Score Hero Card -->
      <section class="card stack-md">
        <div class="report-hero">
          <div class="score-ring-wrap">
            <svg class="score-ring-svg" viewBox="0 0 120 120" aria-hidden="true">
              <circle class="score-ring-bg" cx="60" cy="60" r="${radius}"></circle>
              <circle class="score-ring-fg" id="score-ring-circle" cx="60" cy="60" r="${radius}"
                stroke-dasharray="${circumference.toFixed(2)}"
                stroke-dashoffset="${circumference.toFixed(2)}"></circle>
            </svg>
            <div class="score-ring-center">
              <span class="score-ring-pct">${pct}%</span>
              <span class="score-ring-label">得分率</span>
            </div>
          </div>

          <div style="flex:1;min-width:220px">
            <div class="row-wrap" style="margin-bottom:6px">
              <span class="badge badge-accent">${escapeHtml(report.course_name || report.course_id)}</span>
              <span class="badge">用时 ${formatDuration(report.duration_sec || 0)}</span>
            </div>
            <h1 style="margin:0;font-size:1.3rem;font-weight:700">练习结算报告</h1>
            <p class="card-subtitle" style="margin-top:4px">
              总得分 <strong class="mono">${report.earned_score ?? 0} / ${report.max_score ?? 0}</strong> ·
              共 ${report.total_questions ?? 0} 题（已答 ${report.answered_count ?? 0} 题）
            </p>

            <div class="row-wrap" style="margin-top:12px">
              <span class="badge badge-correct">正确 ${report.correct_count ?? 0}</span>
              <span class="badge badge-partial">部分正确 ${report.partial_count ?? 0}</span>
              <span class="badge badge-wrong">错误 ${report.wrong_count ?? 0}</span>
              <span class="badge">未答 ${report.unanswered_count ?? 0}</span>
            </div>
          </div>
        </div>

        <div class="row-wrap" style="padding-top:12px;border-top:1px solid var(--border-hairline)">
          <button type="button" class="btn btn-primary" id="btn-retry-wrong" ${wrongItems.length === 0 ? 'disabled' : ''}>
            仅重练本次错题 (${wrongItems.length})
          </button>
          <button type="button" class="btn btn-secondary" id="btn-toggle-review" ${wrongItems.length === 0 ? 'disabled' : ''}>
            展开全部错题复盘
          </button>
          <button type="button" class="btn btn-ghost" id="btn-back-home">
            返回主菜单
          </button>
        </div>
      </section>

      <!-- Charts Section -->
      <div class="charts-grid">
        <section class="card span-full stack-md">
          <div class="card-header" style="margin-bottom:0">
            <div>
              <h2 class="card-title">错误知识点占比分析</h2>
              <p class="card-subtitle">点击任意知识点条或图例，立即弹出新窗口查看对应讲义切片</p>
            </div>
          </div>
          <div class="home-grid" style="align-items:center">
            <div class="chart-box" style="height:240px">
              ${wrongKps.length > 0 ? '<canvas id="chart-wrong-kp"></canvas>' : '<div class="empty-state" style="padding:40px 10px"><p>暂无错题知识点</p></div>'}
            </div>
            <div class="kp-bar-list">${kpBarsHtml}</div>
          </div>
        </section>

        <section class="card stack-sm">
          <h2 class="card-title">各题型得分率</h2>
          <div class="chart-box">
            ${typeRows.length > 0 ? '<canvas id="chart-type-acc"></canvas>' : '<div class="empty-state"><p>暂无题型统计</p></div>'}
          </div>
        </section>

        <section class="card stack-sm">
          <h2 class="card-title">各章节模块正确率</h2>
          <div class="chart-box">
            ${moduleRows.length > 0 ? '<canvas id="chart-module-acc"></canvas>' : '<div class="empty-state"><p>暂无模块统计</p></div>'}
          </div>
        </section>
      </div>

      <!-- Expandable Wrong Items Review -->
      <section class="stack-sm" id="wrong-review-section" hidden></section>
    </div>
  `;

  // Animate score ring
  requestAnimationFrame(() => {
    const ring = containerEl.querySelector('#score-ring-circle');
    if (ring) {
      ring.style.strokeDashoffset = String(targetOffset.toFixed(2));
    }
  });

  // Render Chart.js Charts
  const buildCharts = () => {
    chartInstances.forEach((c) => { try { c.destroy(); } catch {} });
    chartInstances = [];
    if (!window.Chart) return;

    const styles = getComputedStyle(document.documentElement);
    const textSecondary = styles.getPropertyValue('--text-secondary').trim() || '#4B5563';
    const borderHairline = styles.getPropertyValue('--border-hairline').trim() || '#E5E7EB';
    const accent = styles.getPropertyValue('--accent').trim() || '#2563EB';

    // 1. Wrong KP Donut Chart
    const kpCanvas = containerEl.querySelector('#chart-wrong-kp');
    if (kpCanvas && wrongKps.length > 0) {
      const palette = ['#EF4444', '#F59E0B', '#3B82F6', '#8B5CF6', '#10B981', '#EC4899', '#6366F1', '#14B8A6'];
      const donut = new window.Chart(kpCanvas, {
        type: 'doughnut',
        data: {
          labels: wrongKps.map((k) => k.name),
          datasets: [{
            data: wrongKps.map((k) => k.error_count),
            backgroundColor: wrongKps.map((_, idx) => palette[idx % palette.length]),
            borderWidth: 0,
          }],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          cutout: '64%',
          plugins: {
            legend: {
              position: 'bottom',
              labels: { color: textSecondary, boxWidth: 10, padding: 12 },
            },
            tooltip: {
              callbacks: {
                label(ctx) {
                  const kp = wrongKps[ctx.dataIndex];
                  return ` ${kp.name}: ${kp.error_count} 次 (${Math.round(kp.share_pct || 0)}%)`;
                },
              },
            },
          },
          onClick(_, elements) {
            if (elements.length > 0) {
              const kp = wrongKps[elements[0].index];
              if (kp) window.open(buildKnowledgeUrl(report.course_id, kp.name, kp.kp_hash), '_blank', 'noopener');
            }
          },
        },
      });
      chartInstances.push(donut);
    }

    // 2. Type Accuracy Bar Chart
    const typeCanvas = containerEl.querySelector('#chart-type-acc');
    if (typeCanvas && typeRows.length > 0) {
      const typeChart = new window.Chart(typeCanvas, {
        type: 'bar',
        data: {
          labels: typeRows.map((r) => r.label || TYPE_LABELS[r.type] || r.type),
          datasets: [{
            label: '得分率 (%)',
            data: typeRows.map((r) => Math.round(r.accuracy_pct ?? 0)),
            backgroundColor: accent,
            borderRadius: 6,
            maxBarThickness: 38,
          }],
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          scales: {
            y: { beginAtZero: true, max: 100, grid: { color: borderHairline }, ticks: { color: textSecondary } },
            x: { grid: { display: false }, ticks: { color: textSecondary } },
          },
          plugins: { legend: { display: false } },
        },
      });
      chartInstances.push(typeChart);
    }

    // 3. Module Breakdown Horizontal Bar Chart
    const modCanvas = containerEl.querySelector('#chart-module-acc');
    if (modCanvas && moduleRows.length > 0) {
      const modChart = new window.Chart(modCanvas, {
        type: 'bar',
        data: {
          labels: moduleRows.map((m) => m.module || '未分类'),
          datasets: [{
            label: '正确率 (%)',
            data: moduleRows.map((m) => Math.round(m.accuracy_pct ?? 0)),
            backgroundColor: '#10B981',
            borderRadius: 6,
            maxBarThickness: 26,
          }],
        },
        options: {
          indexAxis: 'y',
          responsive: true,
          maintainAspectRatio: false,
          scales: {
            x: { beginAtZero: true, max: 100, grid: { color: borderHairline }, ticks: { color: textSecondary } },
            y: { grid: { display: false }, ticks: { color: textSecondary } },
          },
          plugins: { legend: { display: false } },
        },
      });
      chartInstances.push(modChart);
    }
  };

  buildCharts();

  // Re-theme charts when theme switches
  const observer = new MutationObserver((muts) => {
    if (muts.some((m) => m.attributeName === 'data-theme')) {
      buildCharts();
    }
  });
  observer.observe(document.documentElement, { attributes: true });
  activeCleanup = () => observer.disconnect();

  // Actions
  containerEl.querySelector('#btn-back-home')?.addEventListener('click', () => navigate('#/home'));

  containerEl.querySelector('#btn-retry-wrong')?.addEventListener('click', async (e) => {
    const btn = e.currentTarget;
    btn.disabled = true;
    try {
      const session = await api.createQuizSession({
        course_id: report.course_id,
        mode: 'retry_session',
        source_session_id: report.session_id,
        total_count: wrongItems.length,
        shuffle_options: getShuffleOptions(),
      });
      setActiveSessionId(report.course_id, session.session_id);
      navigate(`#/quiz/${session.session_id}`);
    } catch (err) {
      showToast(err.message || '创建错题重练失败', 'error');
      btn.disabled = false;
    }
  });

  let reviewExpanded = false;
  containerEl.querySelector('#btn-toggle-review')?.addEventListener('click', (e) => {
    const section = containerEl.querySelector('#wrong-review-section');
    if (!section) return;
    reviewExpanded = !reviewExpanded;
    section.hidden = !reviewExpanded;
    e.currentTarget.textContent = reviewExpanded ? '收起错题复盘' : '展开全部错题复盘';

    if (reviewExpanded && section.childElementCount === 0) {
      renderWrongReviewCards(section, wrongItems, report.course_id, terms);
    }
    if (reviewExpanded) {
      section.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
  });
}

function renderWrongReviewCards(sectionEl, wrongItems, courseId, terms) {
  sectionEl.innerHTML = `
    <h2 class="card-title" style="margin-top:4px">本次错题详析 (${wrongItems.length})</h2>
    ${wrongItems.map((item, idx) => {
      const ansText = Array.isArray(item.correct_answer) ? item.correct_answer.join(', ') : String(item.correct_answer ?? '');
      const userText = Array.isArray(item.user_answer) ? item.user_answer.join(', ') : String(item.user_answer ?? '未作答');
      const kps = Array.isArray(item.knowledge_points) ? item.knowledge_points : [];
      return `
        <article class="card stack-sm">
          <div class="row-between">
            <div class="row-wrap">
              <span class="badge">${escapeHtml(TYPE_LABELS[item.type] || item.type)}</span>
              ${item.module ? `<span class="badge">${escapeHtml(item.module)}</span>` : ''}
            </div>
            <span class="badge ${item.is_correct === 0.5 ? 'badge-partial' : 'badge-wrong'}">
              ${item.is_correct === 0.5 ? '部分正确' : '错误'}
            </span>
          </div>
          <div class="markdown-body" id="review-stem-${idx}"></div>
          <div class="text-sm text-secondary">
            你的作答：<strong class="mono">${escapeHtml(userText)}</strong>
          </div>
          <div class="answer-block" style="margin-bottom:4px">
            <div class="answer-block-label">参考答案</div>
            <div class="markdown-body" id="review-ans-${idx}"></div>
          </div>
          ${item.explanation ? `
            <div class="answer-block" style="margin-bottom:4px">
              <div class="answer-block-label">解析</div>
              <div class="markdown-body" id="review-exp-${idx}"></div>
            </div>
          ` : ''}
          ${kps.length > 0 ? `
            <div class="kp-chips-row">
              ${kps.map((kp) => {
                const name = typeof kp === 'string' ? kp : kp.name;
                const hash = typeof kp === 'string' ? '' : (kp.kp_hash || '');
                return `<a class="kp-chip" href="${escapeHtml(buildKnowledgeUrl(courseId, name, hash))}" target="_blank" rel="noopener"># ${escapeHtml(name)}</a>`;
              }).join('')}
            </div>
          ` : ''}
        </article>
      `;
    }).join('')}
  `;

  wrongItems.forEach((item, idx) => {
    const stemEl = sectionEl.querySelector(`#review-stem-${idx}`);
    if (stemEl) renderMarkdownToElement(stemEl, item.stem || '');

    const ansEl = sectionEl.querySelector(`#review-ans-${idx}`);
    if (ansEl) {
      const ansMd = Array.isArray(item.correct_answer) ? item.correct_answer.join(', ') : String(item.correct_answer ?? '');
      renderMarkdownToElement(ansEl, ansMd);
      highlightKnowledgeInContainer(ansEl, courseId, terms);
    }

    const expEl = sectionEl.querySelector(`#review-exp-${idx}`);
    if (expEl && item.explanation) {
      renderMarkdownToElement(expEl, item.explanation);
      highlightKnowledgeInContainer(expEl, courseId, terms);
    }
  });
}
