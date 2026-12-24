/**
 * StudyFlow Home (Main Menu) & Records/Mistakes Views
 */
import { api } from './api.js';
import {
  state,
  TYPE_LABELS,
  STRATEGY_OPTIONS,
  getCurrentCourse,
  setCurrentCourseId,
  getActiveSessionId,
  setActiveSessionId,
  getConfirmSingleChoice,
  setConfirmSingleChoice,
  getShuffleOptions,
  setShuffleOptions,
  buildKnowledgeUrl,
  escapeHtml,
  formatDuration,
  showToast,
} from './store.js';
import { renderMarkdownToElement } from './markdown.js';

const PRESET_COUNTS = [5, 10, 15, 20];
const DAILY_GOAL_OPTIONS = [10, 20, 30, 50];

const DIFFICULTY_META = {
  easy: { label: '偏基础', cls: 'is-easy' },
  medium: { label: '中等', cls: 'is-medium' },
  hard: { label: '进阶', cls: 'is-hard' },
  mixed: { label: '综合', cls: 'is-mixed' },
};

const PACK_TYPE_ORDER = [
  'single_choice',
  'multiple_choice',
  'short_answer',
  'calculation',
  'coding',
  'mixed',
];

let recordsChartInstances = [];
let recordsThemeObserver = null;
let activeAchievementTab = 'daily';
const recordsUiState = {
  selectedYear: null,
  heatmapMetric: 'sessions', // 'sessions' | 'accuracy'
};

function cleanupRecordsVisuals() {
  recordsChartInstances.forEach((c) => {
    try { c.destroy(); } catch {}
  });
  recordsChartInstances = [];
  if (recordsThemeObserver) {
    recordsThemeObserver.disconnect();
    recordsThemeObserver = null;
  }
}

// Local UI state for Custom Config so changing pills doesn't lose selections
const customState = {
  courseId: null,
  randomScope: 'all', // 'all' | 'choice_only'
  randomCount: 10,
  enabledTypes: new Set(),
  quotas: {},
  selectedModules: new Set(),
  selectedPacks: new Set(),
  strategy: 'random',
  advancedOpen: false,
};

function syncCustomDefaults(summary) {
  if (!summary) return;
  const cid = summary.course?.id;
  if (customState.courseId === cid) {
    // Prune any stale pack IDs if the summary packs changed after reload/sync
    const validIds = new Set((summary.packs || []).map((p) => p.pack_id));
    for (const pid of Array.from(customState.selectedPacks)) {
      if (!validIds.has(pid)) customState.selectedPacks.delete(pid);
    }
    return;
  }

  customState.courseId = cid;
  customState.enabledTypes = new Set();
  customState.quotas = {};
  customState.selectedModules = new Set();
  customState.selectedPacks = new Set();

  const counts = summary.type_counts || {};
  const types = Object.keys(counts).filter((t) => counts[t] > 0);
  types.forEach((t) => {
    const stock = counts[t];
    customState.quotas[t] = Math.min(stock, t === 'single_choice' ? 10 : 5);
  });

  if (types.includes('single_choice')) {
    customState.enabledTypes.add('single_choice');
  } else if (types.length > 0) {
    customState.enabledTypes.add(types[0]);
  }
}

export async function renderHomeView(containerEl, navigate) {
  cleanupRecordsVisuals();
  const course = getCurrentCourse();
  if (!course) {
    containerEl.innerHTML = `
      <div class="container-wide">
        <div class="card empty-state">
          <p>暂无可用课程，请在 <code>courses/</code> 目录添加课程后点击右上角重载。</p>
        </div>
      </div>
    `;
    return;
  }

  containerEl.innerHTML = `
    <div class="container-wide">
      <div class="loading-state">
        <div class="spinner"></div>
        <p>正在加载「${escapeHtml(course.name)}」课程概览...</p>
      </div>
    </div>
  `;

  try {
    const [summary, activeSession, overview] = await Promise.all([
      api.getCourseSummary(course.id),
      loadActiveSessionBannerData(course.id),
      api.getActivityOverview().catch(() => null),
    ]);
    state.courseSummary = summary;
    syncCustomDefaults(summary);

    paintHome(containerEl, course, summary, activeSession, overview, navigate);
  } catch (err) {
    containerEl.innerHTML = `
      <div class="container-wide">
        <div class="card empty-state">
          <p>${escapeHtml(err.message || '加载课程信息失败')}</p>
          <button type="button" class="btn btn-secondary" id="btn-retry-home">重新加载</button>
        </div>
      </div>
    `;
    containerEl.querySelector('#btn-retry-home')?.addEventListener('click', () => {
      renderHomeView(containerEl, navigate);
    });
  }
}

async function loadActiveSessionBannerData(courseId) {
  const sid = getActiveSessionId(courseId);
  if (!sid) return null;
  try {
    const session = await api.getQuizSession(sid);
    if (!session || session.status !== 'in_progress') {
      setActiveSessionId(courseId, null);
      return null;
    }
    return session;
  } catch {
    setActiveSessionId(courseId, null);
    return null;
  }
}

function buildMiniHeatmapHtml(heatmap) {
  if (!Array.isArray(heatmap) || heatmap.length === 0) return '';
  const lastCell = heatmap[heatmap.length - 1];
  const lastWeekday = Number.isInteger(lastCell?.weekday) ? lastCell.weekday : 6;
  // Last 9 full weeks (63 days) + partial current week ending on lastCell
  const targetDays = 63 + lastWeekday + 1;
  const slice = heatmap.slice(-targetDays);
  const padCount = slice.length > 0 && Number.isInteger(slice[0].weekday) ? slice[0].weekday : 0;

  const pads = Array.from({ length: padCount }, () =>
    '<span class="mini-heatmap-cell is-pad" aria-hidden="true"></span>'
  ).join('');

  const cells = slice.map((d) => {
    const lvl = Math.max(0, Math.min(4, Number(d.level) || 0));
    const title = `${d.date} · ${d.sessions ?? 0} 次练习（${d.questions ?? 0} 题）`;
    return `<span class="mini-heatmap-cell" data-level="${lvl}" title="${escapeHtml(title)}"></span>`;
  }).join('');

  return `<div class="mini-heatmap-grid" aria-label="近10周刷题热力图">${pads}${cells}</div>`;
}

function renderMotivationBannerHtml(overview) {
  if (!overview) return '';
  const streak = overview.current_streak || 0;
  const todayQ = overview.today_questions || 0;
  const goal = overview.daily_goal || 20;
  const goalMet = Boolean(overview.today_goal_met);
  const goalPct = Math.max(0, Math.min(100, Math.round(overview.today_goal_pct ?? (goal > 0 ? (todayQ / goal) * 100 : 0))));
  const remaining = Math.max(0, goal - todayQ);
  const miniStrip = buildMiniHeatmapHtml(overview.heatmap);

  const groups = overview.achievement_groups;
  const xp = groups?.xp;
  const daily = groups?.daily;
  const weekly = groups?.weekly;
  const dailyDone = Boolean(daily && daily.total_count > 0 && daily.completed_count >= daily.total_count);
  const weeklyDone = Boolean(weekly && weekly.total_count > 0 && weekly.completed_count >= weekly.total_count);

  const questPillsHtml = groups
    ? `
      <div class="motivation-quest-pills" aria-label="等级与挑战进度">
        ${xp ? `
          <button type="button" class="quest-mini-pill is-level" data-jump-records="milestone" title="查看成就与挑战中心">
            Lv.${xp.level} ${escapeHtml(xp.title || '')}
          </button>
        ` : ''}
        ${daily ? `
          <button type="button" class="quest-mini-pill ${dailyDone ? 'is-done' : ''}" data-jump-records="daily" title="查看今日日常挑战">
            日常挑战 ${daily.completed_count ?? 0}/${daily.total_count ?? 0}
          </button>
        ` : ''}
        ${weekly ? `
          <button type="button" class="quest-mini-pill ${weeklyDone ? 'is-done' : ''}" data-jump-records="weekly" title="查看本周挑战">
            每周挑战 ${weekly.completed_count ?? 0}/${weekly.total_count ?? 0}
          </button>
        ` : ''}
      </div>
    `
    : '';

  return `
    <section class="card motivation-banner" aria-label="今日打卡与连胜">
      <div class="motivation-left">
        <div class="motivation-header-row">
          <div class="motivation-title-group">
            <strong style="font-size:0.95rem">今日打卡与连胜</strong>
            <span class="streak-pill ${streak > 0 ? 'is-active' : ''}">
              ${streak > 0 ? `🔥 连续打卡 ${streak} 天` : '🌱 今日开启连胜'}
            </span>
          </div>
          ${goalMet
            ? '<span class="badge badge-correct">今日已达标 ✓</span>'
            : `<span class="badge">还差 ${remaining} 题达标</span>`}
        </div>
        <div class="motivation-goal-line">
          <span>今日目标：已刷 <strong>${todayQ}</strong> / ${goal} 题</span>
          <span class="mono text-sm">${goalPct}%</span>
        </div>
        <div class="goal-progress-track" role="progressbar" aria-valuenow="${goalPct}" aria-valuemin="0" aria-valuemax="100">
          <div class="goal-progress-fill ${goalMet ? 'is-met' : ''}" style="width:${goalPct}%"></div>
        </div>
        ${questPillsHtml}
      </div>

      <div class="motivation-right">
        ${miniStrip}
        <button type="button" class="btn btn-secondary btn-sm" id="btn-motivation-records">
          打卡热力图 &amp; 成就 →
        </button>
      </div>
    </section>
  `;
}

function computeEffectiveTypeCounts(summary) {
  const baseCounts = summary?.type_counts || {};
  const packs = Array.isArray(summary?.packs) ? summary.packs : [];
  if (customState.selectedPacks.size === 0 || packs.length === 0) {
    return baseCounts;
  }

  const summed = {};
  for (const pack of packs) {
    if (!customState.selectedPacks.has(pack.pack_id)) continue;
    const pCounts = pack.type_counts || {};
    for (const [t, n] of Object.entries(pCounts)) {
      const val = Number(n) || 0;
      if (val > 0) summed[t] = (summed[t] || 0) + val;
    }
  }

  // Clamp against total unique questions per type in course summary
  const clamped = {};
  for (const [t, total] of Object.entries(summed)) {
    const cap = Number(baseCounts[t]) || 0;
    clamped[t] = cap > 0 ? Math.min(total, cap) : total;
  }
  return clamped;
}

function buildPackPickerHtml(summary, typeLabels) {
  const packs = Array.isArray(summary?.packs) ? summary.packs : [];
  if (packs.length === 0) return '';

  const selectedCount = customState.selectedPacks.size;
  const allLabels = { ...typeLabels, mixed: '综合题单' };

  const grouped = new Map();
  for (const pack of packs) {
    const key = pack.primary_type || pack.type_folder || 'mixed';
    if (!grouped.has(key)) grouped.set(key, []);
    grouped.get(key).push(pack);
  }

  const orderedKeys = [
    ...PACK_TYPE_ORDER.filter((k) => grouped.has(k)),
    ...Array.from(grouped.keys()).filter((k) => !PACK_TYPE_ORDER.includes(k)),
  ];

  const groupsHtml = orderedKeys.map((typeKey) => {
    const groupPacks = grouped.get(typeKey) || [];
    const groupLabel = allLabels[typeKey] || typeKey;
    const chipsHtml = groupPacks.map((pack) => {
      const isSelected = customState.selectedPacks.has(pack.pack_id);
      const diff = DIFFICULTY_META[String(pack.difficulty || '').toLowerCase()];
      const qCount = Number(pack.question_count) || 0;
      return `
        <label class="pack-select-chip ${isSelected ? 'is-selected' : ''}" data-pack-card="${escapeHtml(pack.pack_id)}">
          <input
            type="checkbox"
            class="pack-select-checkbox"
            data-pack-toggle="${escapeHtml(pack.pack_id)}"
            data-pack-primary-type="${escapeHtml(pack.primary_type || pack.type_folder || '')}"
            ${isSelected ? 'checked' : ''}
          />
          <div class="pack-chip-body">
            <div class="pack-chip-top">
              <span class="pack-chip-title">${escapeHtml(pack.title || pack.pack_id)}</span>
              <span class="pack-count-pill">${qCount} 题</span>
              ${diff ? `<span class="pack-diff-badge ${diff.cls}">${escapeHtml(diff.label)}</span>` : ''}
            </div>
            ${pack.focus ? `<div class="pack-chip-focus" title="${escapeHtml(pack.focus)}">${escapeHtml(pack.focus)}</div>` : ''}
          </div>
        </label>
      `;
    }).join('');

    return `
      <div class="pack-group">
        <div class="pack-group-label">
          <span>${escapeHtml(groupLabel)}</span>
          <span class="pack-group-count">${groupPacks.length} 份</span>
        </div>
        <div class="pack-chip-grid">
          ${chipsHtml}
        </div>
      </div>
    `;
  }).join('');

  return `
    <div class="pack-picker-section" id="pack-picker-section">
      <div class="pack-picker-header">
        <div class="pack-picker-title-row">
          <span class="pack-picker-title">题单范围</span>
          <span class="badge ${selectedCount > 0 ? 'badge-accent' : ''}" id="pack-scope-badge">
            ${selectedCount === 0
              ? `全部题单 (${packs.length} 份)`
              : `已选 ${selectedCount} / ${packs.length} 份题单`}
          </span>
        </div>
        ${selectedCount > 0
          ? `<button type="button" class="btn btn-ghost btn-sm" id="btn-reset-packs" style="min-height:30px;padding:0 10px;font-size:0.78rem">恢复全部题单</button>`
          : '<span class="text-sm text-muted" style="font-size:0.76rem">不勾选则默认从全部题单抽题</span>'}
      </div>
      <div class="pack-groups-wrap">
        ${groupsHtml}
      </div>
    </div>
  `;
}

function paintHome(containerEl, course, summary, activeSession, overview, navigate) {
  const counts = summary.type_counts || {};
  const effectiveCounts = computeEffectiveTypeCounts(summary);
  const typeLabels = { ...TYPE_LABELS, ...(summary.type_labels || {}) };
  const choicePoolCount = (counts.single_choice || 0) + (counts.multiple_choice || 0);
  const randomPoolCount = customState.randomScope === 'choice_only'
    ? choicePoolCount
    : (summary.total_questions || 0);

  // Always display single_choice & multiple_choice (plus any other type that has stock)
  const availableTypes = Object.keys(TYPE_LABELS).filter(
    (t) => t === 'single_choice' || t === 'multiple_choice' || (counts[t] || 0) > 0
  );
  // Include any extra backend-defined types not in default TYPE_LABELS
  Object.keys(counts).forEach((t) => {
    if (!availableTypes.includes(t) && counts[t] > 0) availableTypes.push(t);
  });

  const packPickerHtml = buildPackPickerHtml(summary, typeLabels);
  const totalSelected = computeCustomTotal(effectiveCounts);
  const accuracyText = course.attempted_count > 0
    ? `${Math.round(course.accuracy_rate || 0)}%`
    : '--';

  const tagsHtml = (course.tags || [])
    .map((tag) => `<span class="badge">${escapeHtml(tag)}</span>`)
    .join('');

  const resumeBannerHtml = activeSession
    ? `
      <div class="resume-banner" id="resume-banner">
        <div class="resume-banner-info">
          <div class="resume-banner-title">继续上次未完成的练习（已答 ${activeSession.answered_count} / ${activeSession.total_questions}）</div>
          <div class="resume-banner-meta">支持断点续做，已锁定题目的作答记录已安全保存</div>
        </div>
        <div class="resume-banner-actions">
          <button type="button" class="btn btn-primary btn-sm" id="btn-resume-session">继续作答</button>
          <button type="button" class="btn btn-secondary btn-sm" id="btn-discard-session">放弃</button>
        </div>
      </div>
    `
    : '';

  const randomPillsHtml = PRESET_COUNTS.map((cnt) => {
    const disabled = randomPoolCount === 0;
    const isSelected = customState.randomCount === cnt;
    return `
      <button type="button" class="choice-pill ${isSelected ? 'is-selected' : ''}" data-random-count="${cnt}" ${disabled ? 'disabled' : ''}>
        ${cnt} 题
      </button>
    `;
  }).join('');

  const typeRowsHtml = availableTypes.length > 0
    ? availableTypes.map((typeKey) => {
        const stock = effectiveCounts[typeKey] || 0;
        const hasStock = stock > 0;
        const enabled = hasStock && customState.enabledTypes.has(typeKey);
        const val = hasStock
          ? Math.max(1, Math.min(stock, customState.quotas[typeKey] || Math.min(stock, 5)))
          : 0;
        if (hasStock) customState.quotas[typeKey] = val;

        const quickBtns = hasStock
          ? [5, 10, 15, 20]
              .filter((n) => n < stock)
              .map((n) => `<button type="button" class="choice-pill ${val === n ? 'is-selected' : ''}" style="min-height:30px;padding:0 10px;font-size:0.78rem" data-type-preset="${typeKey}" data-val="${n}">${n}</button>`)
              .join('')
          : '';

        const stockText = customState.selectedPacks.size > 0
          ? `所选题单 ${stock} 题`
          : `库存 ${stock} 题`;

        return `
          <div class="type-quota-row ${enabled ? 'is-enabled' : ''}" data-type-row="${typeKey}" ${hasStock ? '' : 'style="opacity:0.5"'}>
            <div class="type-quota-top">
              <label class="checkbox-label">
                <input type="checkbox" data-type-toggle="${typeKey}" ${enabled ? 'checked' : ''} ${hasStock ? '' : 'disabled'} />
                <span>${escapeHtml(typeLabels[typeKey] || typeKey)}</span>
              </label>
              <span class="type-stock-hint">${stockText}</span>
            </div>
            ${enabled ? `
              <div class="type-quota-controls">
                <div class="quota-slider-row">
                  <input type="range" class="quota-slider" min="1" max="${stock}" value="${val}" data-type-slider="${typeKey}" aria-label="${escapeHtml(typeLabels[typeKey] || typeKey)}题量" />
                  <div class="stepper">
                    <button type="button" data-type-step="${typeKey}" data-delta="-1" aria-label="减少">−</button>
                    <input type="number" min="1" max="${stock}" value="${val}" data-type-input="${typeKey}" aria-label="题数" />
                    <button type="button" data-type-step="${typeKey}" data-delta="1" aria-label="增加">+</button>
                  </div>
                </div>
                <div class="pill-group">
                  ${quickBtns}
                  <button type="button" class="choice-pill ${val === stock ? 'is-selected' : ''}" style="min-height:30px;padding:0 10px;font-size:0.78rem" data-type-preset="${typeKey}" data-val="${stock}">全部 (${stock})</button>
                </div>
              </div>
            ` : ''}
          </div>
        `;
      }).join('')
    : `<p class="text-muted text-sm">当前课程暂无题库数据。</p>`;

  const modulesHtml = (summary.modules || []).map((mod) => {
    const selected = customState.selectedModules.has(mod.name);
    return `
      <button type="button" class="choice-pill ${selected ? 'is-selected' : ''}" style="min-height:34px;font-size:0.8rem" data-module-pill="${escapeHtml(mod.name)}">
        ${escapeHtml(mod.name)} (${mod.count})
      </button>
    `;
  }).join('');

  const strategyHtml = STRATEGY_OPTIONS.map((s) => `
    <button type="button" class="choice-pill ${customState.strategy === s.value ? 'is-selected' : ''}" style="min-height:34px;font-size:0.8rem" data-strategy="${s.value}">
      ${escapeHtml(s.label)}
    </button>
  `).join('');

  containerEl.innerHTML = `
    <div class="container-wide">
      ${resumeBannerHtml}

      <div class="course-hero">
        <div>
          <h1 class="course-hero-title">${escapeHtml(course.name)}</h1>
          <p class="course-hero-desc">${escapeHtml(course.description || '选择练习模式或阅读复习资料')}</p>
          ${tagsHtml ? `<div class="tag-row">${tagsHtml}</div>` : ''}
        </div>
      </div>

      <div class="stats-strip" style="margin-bottom:16px">
        <div class="stat-tile">
          <div class="stat-tile-label">总题库</div>
          <div class="stat-tile-value">${summary.total_questions ?? 0}</div>
        </div>
        <div class="stat-tile">
          <div class="stat-tile-label">复习资料</div>
          <div class="stat-tile-value">${summary.material_count ?? 0} 篇</div>
        </div>
        <div class="stat-tile">
          <div class="stat-tile-label">待复习错题</div>
          <div class="stat-tile-value" style="color:${(summary.mistake_count || 0) > 0 ? 'var(--color-wrong)' : 'inherit'}">${summary.mistake_count ?? 0}</div>
        </div>
        <div class="stat-tile">
          <div class="stat-tile-label">综合正确率</div>
          <div class="stat-tile-value">${accuracyText}</div>
        </div>
      </div>

      ${renderMotivationBannerHtml(overview)}

      <div class="home-grid">
        <!-- Card 1: Random Practice -->
        <section class="card stack-md">
          <div class="card-header" style="margin-bottom:0">
            <div>
              <h2 class="card-title">随机练习</h2>
              <p class="card-subtitle">支持全题型或仅刷选择题，适合碎片时间即开即刷</p>
            </div>
            <span class="badge badge-accent">极速</span>
          </div>

          <div>
            <div class="section-heading">抽题范围</div>
            <div class="pill-group" id="random-scope-pills">
              <button type="button" class="choice-pill ${customState.randomScope === 'all' ? 'is-selected' : ''}" data-random-scope="all">
                全部题型 (${summary.total_questions ?? 0})
              </button>
              <button type="button" class="choice-pill ${customState.randomScope === 'choice_only' ? 'is-selected' : ''}" data-random-scope="choice_only" ${choicePoolCount === 0 ? 'disabled' : ''}>
                仅选择题 · 单选+多选 (${choicePoolCount})
              </button>
            </div>
          </div>

          <div>
            <div class="section-heading">选择题量</div>
            <div class="pill-group" id="random-count-pills">
              ${randomPillsHtml}
            </div>
          </div>

          <div class="row-between" style="margin-top:auto;padding-top:6px">
            <span class="text-sm text-secondary" id="random-pool-label">
              ${customState.randomScope === 'choice_only' ? `选择题库存共 ${choicePoolCount} 题` : `题库共 ${summary.total_questions ?? 0} 题`}
            </span>
            <button type="button" class="btn btn-primary" id="btn-start-random" ${randomPoolCount === 0 ? 'disabled' : ''}>
              立即开刷
            </button>
          </div>
        </section>

        <!-- Card 2: Quick Links to Materials & Mistakes -->
        <section class="card stack-md">
          <div class="card-header" style="margin-bottom:0">
            <div>
              <h2 class="card-title">资料与错题闭环</h2>
              <p class="card-subtitle">沉浸阅读复习讲义，或一键重刷错题本薄弱点</p>
            </div>
          </div>

          <div class="stack-sm">
            <button type="button" class="material-card" id="btn-goto-reader" style="padding:12px 14px">
              <div class="row-between" style="width:100%">
                <strong style="font-size:0.94rem">进入资料阅读</strong>
                <span class="badge">${summary.material_count ?? 0} 篇讲义</span>
              </div>
              <span class="text-sm text-secondary">支持目录大纲跳转、KaTeX 公式、页内检索与进度保存</span>
            </button>

            <button type="button" class="material-card" id="btn-goto-records" style="padding:12px 14px">
              <div class="row-between" style="width:100%">
                <strong style="font-size:0.94rem">错题本与统计档案</strong>
                <span class="badge ${(summary.mistake_count || 0) > 0 ? 'badge-wrong' : ''}">${summary.mistake_count ?? 0} 道错题</span>
              </div>
              <span class="text-sm text-secondary">查看历史战绩、薄弱知识点排行与一键消灭错题</span>
            </button>
          </div>
        </section>

        <!-- Card 3: Custom Practice -->
        <section class="card span-full stack-md" id="custom-practice-card">
          <div class="card-header" style="margin-bottom:0">
            <div>
              <h2 class="card-title">自定义练习</h2>
              <p class="card-subtitle">自由组合题型配额、章节模块、抽题策略与作答防误触偏好</p>
            </div>
            <span class="badge badge-accent" id="custom-total-badge">已选 ${totalSelected} 题</span>
          </div>

          ${packPickerHtml}

          <div class="type-quota-list" id="type-quota-list">
            ${typeRowsHtml}
          </div>

          <div>
            <button type="button" class="advanced-toggle" id="btn-toggle-advanced" aria-expanded="${customState.advancedOpen}">
              <span>${customState.advancedOpen ? '▾' : '▸'} 进阶筛选与作答偏好</span>
            </button>
            <div class="advanced-panel" id="advanced-panel" ${customState.advancedOpen ? '' : 'hidden'}>
              ${modulesHtml ? `
                <div>
                  <div class="section-heading">章节模块（不选则默认全部模块）</div>
                  <div class="pill-group">${modulesHtml}</div>
                </div>
              ` : ''}

              <div>
                <div class="section-heading">抽题策略</div>
                <div class="pill-group">${strategyHtml}</div>
              </div>

              <div class="stack-sm">
                <label class="switch-row">
                  <span>打乱选择题选项顺序</span>
                  <input type="checkbox" id="chk-shuffle-options" ${getShuffleOptions() ? 'checked' : ''} />
                </label>
                <label class="switch-row">
                  <span>单选防误触确认模式（先选中再点“提交答案”）</span>
                  <input type="checkbox" id="chk-confirm-single" ${getConfirmSingleChoice() ? 'checked' : ''} />
                </label>
              </div>
            </div>
          </div>

          <div class="row-between">
            <span class="text-sm text-secondary" id="custom-summary-line">
              本次将抽取 <strong id="custom-total-num">${totalSelected}</strong> 题
            </span>
            <button type="button" class="btn btn-primary" id="btn-start-custom" ${totalSelected === 0 ? 'disabled' : ''}>
              开始自定义练习
            </button>
          </div>
        </section>
      </div>
    </div>
  `;

  bindHomeEvents(containerEl, course, summary, activeSession, overview, navigate);
}

function computeCustomTotal(counts) {
  let sum = 0;
  customState.enabledTypes.forEach((t) => {
    const stock = counts[t] || 0;
    if (stock > 0) {
      sum += Math.max(1, Math.min(stock, customState.quotas[t] || 1));
    }
  });
  return sum;
}

function bindHomeEvents(containerEl, course, summary, activeSession, overview, navigate) {
  const counts = summary.type_counts || {};
  const effectiveCounts = computeEffectiveTypeCounts(summary);

  // Resume / Discard
  containerEl.querySelector('#btn-resume-session')?.addEventListener('click', () => {
    if (activeSession) navigate(`#/quiz/${activeSession.session_id}`);
  });

  containerEl.querySelector('#btn-discard-session')?.addEventListener('click', () => {
    setActiveSessionId(course.id, null);
    containerEl.querySelector('#resume-banner')?.remove();
    showToast('已放弃未完成的练习入口');
  });

  // Random Scope Pills
  const choicePoolCount = (counts.single_choice || 0) + (counts.multiple_choice || 0);
  containerEl.querySelectorAll('[data-random-scope]').forEach((btn) => {
    btn.addEventListener('click', () => {
      customState.randomScope = btn.dataset.randomScope;
      containerEl.querySelectorAll('[data-random-scope]').forEach((b) => b.classList.remove('is-selected'));
      btn.classList.add('is-selected');
      const poolCount = customState.randomScope === 'choice_only'
        ? choicePoolCount
        : (summary.total_questions || 0);
      const labelEl = containerEl.querySelector('#random-pool-label');
      if (labelEl) {
        labelEl.textContent = customState.randomScope === 'choice_only'
          ? `选择题库存共 ${choicePoolCount} 题`
          : `题库共 ${summary.total_questions ?? 0} 题`;
      }
      const startBtn = containerEl.querySelector('#btn-start-random');
      if (startBtn) startBtn.disabled = poolCount === 0;
    });
  });

  // Random Count Pills
  containerEl.querySelectorAll('[data-random-count]').forEach((btn) => {
    btn.addEventListener('click', () => {
      customState.randomCount = Number(btn.dataset.randomCount);
      containerEl.querySelectorAll('[data-random-count]').forEach((b) => b.classList.remove('is-selected'));
      btn.classList.add('is-selected');
    });
  });

  // Start Random
  containerEl.querySelector('#btn-start-random')?.addEventListener('click', async (e) => {
    const btn = e.currentTarget;
    btn.disabled = true;
    try {
      const isChoiceOnly = customState.randomScope === 'choice_only';
      const poolLimit = isChoiceOnly ? choicePoolCount : (summary.total_questions || customState.randomCount);
      const payload = {
        course_id: course.id,
        mode: 'random',
        total_count: Math.min(customState.randomCount, poolLimit || customState.randomCount),
        shuffle_options: getShuffleOptions(),
      };
      if (isChoiceOnly) {
        payload.allowed_types = ['single_choice', 'multiple_choice'];
      }
      const session = await api.createQuizSession(payload);
      setActiveSessionId(course.id, session.session_id);
      navigate(`#/quiz/${session.session_id}`);
    } catch (err) {
      showToast(err.message || '创建随机练习失败', 'error');
      btn.disabled = false;
    }
  });

  // Quick cards
  containerEl.querySelector('#btn-motivation-records')?.addEventListener('click', () => navigate('#/records'));
  containerEl.querySelectorAll('[data-jump-records]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const tab = btn.dataset.jumpRecords;
      if (tab === 'daily' || tab === 'weekly' || tab === 'milestone') {
        activeAchievementTab = tab;
      }
      navigate('#/records');
    });
  });
  containerEl.querySelector('#btn-goto-reader')?.addEventListener('click', () => navigate('#/reader'));
  containerEl.querySelector('#btn-goto-records')?.addEventListener('click', () => navigate('#/records'));

  // Custom Practice: Pack Selection
  containerEl.querySelectorAll('[data-pack-toggle]').forEach((chk) => {
    chk.addEventListener('change', () => {
      const pid = chk.dataset.packToggle;
      const pType = chk.dataset.packPrimaryType;
      if (chk.checked) {
        customState.selectedPacks.add(pid);
        if (pType && pType !== 'mixed' && !customState.enabledTypes.has(pType)) {
          customState.enabledTypes.add(pType);
        } else if (pType === 'mixed') {
          const packObj = (summary.packs || []).find((p) => p.pack_id === pid);
          Object.keys(packObj?.type_counts || {}).forEach((t) => {
            if ((packObj.type_counts[t] || 0) > 0 && !customState.enabledTypes.has(t)) {
              customState.enabledTypes.add(t);
            }
          });
        }
      } else {
        customState.selectedPacks.delete(pid);
      }
      paintHome(containerEl, course, summary, activeSession, overview, navigate);
    });
  });

  containerEl.querySelector('#btn-reset-packs')?.addEventListener('click', () => {
    customState.selectedPacks.clear();
    paintHome(containerEl, course, summary, activeSession, overview, navigate);
  });

  // Custom Practice: Type Toggle
  containerEl.querySelectorAll('[data-type-toggle]').forEach((chk) => {
    chk.addEventListener('change', () => {
      const t = chk.dataset.typeToggle;
      if (chk.checked) {
        customState.enabledTypes.add(t);
      } else {
        customState.enabledTypes.delete(t);
      }
      paintHome(containerEl, course, summary, activeSession, overview, navigate);
    });
  });

  function updateQuotaValue(typeKey, nextVal) {
    const stock = effectiveCounts[typeKey] || 1;
    const clamped = Math.max(1, Math.min(stock, Number(nextVal) || 1));
    customState.quotas[typeKey] = clamped;

    const slider = containerEl.querySelector(`[data-type-slider="${typeKey}"]`);
    const input = containerEl.querySelector(`[data-type-input="${typeKey}"]`);
    if (slider) slider.value = String(clamped);
    if (input) input.value = String(clamped);

    containerEl.querySelectorAll(`[data-type-preset="${typeKey}"]`).forEach((b) => {
      b.classList.toggle('is-selected', Number(b.dataset.val) === clamped);
    });

    const total = computeCustomTotal(effectiveCounts);
    const badge = containerEl.querySelector('#custom-total-badge');
    const num = containerEl.querySelector('#custom-total-num');
    const startBtn = containerEl.querySelector('#btn-start-custom');
    if (badge) badge.textContent = `已选 ${total} 题`;
    if (num) num.textContent = String(total);
    if (startBtn) startBtn.disabled = total === 0;
  }

  containerEl.querySelectorAll('[data-type-slider]').forEach((slider) => {
    slider.addEventListener('input', () => updateQuotaValue(slider.dataset.typeSlider, slider.value));
  });

  containerEl.querySelectorAll('[data-type-input]').forEach((input) => {
    input.addEventListener('change', () => updateQuotaValue(input.dataset.typeInput, input.value));
  });

  containerEl.querySelectorAll('[data-type-step]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const t = btn.dataset.typeStep;
      const delta = Number(btn.dataset.delta);
      updateQuotaValue(t, (customState.quotas[t] || 1) + delta);
    });
  });

  containerEl.querySelectorAll('[data-type-preset]').forEach((btn) => {
    btn.addEventListener('click', () => {
      updateQuotaValue(btn.dataset.typePreset, btn.dataset.val);
    });
  });

  // Advanced Options
  containerEl.querySelector('#btn-toggle-advanced')?.addEventListener('click', () => {
    customState.advancedOpen = !customState.advancedOpen;
    const panel = containerEl.querySelector('#advanced-panel');
    const toggle = containerEl.querySelector('#btn-toggle-advanced');
    if (panel) panel.hidden = !customState.advancedOpen;
    if (toggle) {
      toggle.setAttribute('aria-expanded', String(customState.advancedOpen));
      toggle.querySelector('span').textContent = `${customState.advancedOpen ? '▾' : '▸'} 进阶筛选与作答偏好`;
    }
  });

  containerEl.querySelectorAll('[data-module-pill]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const mod = btn.dataset.modulePill;
      if (customState.selectedModules.has(mod)) {
        customState.selectedModules.delete(mod);
      } else {
        customState.selectedModules.add(mod);
      }
      btn.classList.toggle('is-selected');
    });
  });

  containerEl.querySelectorAll('[data-strategy]').forEach((btn) => {
    btn.addEventListener('click', () => {
      customState.strategy = btn.dataset.strategy;
      containerEl.querySelectorAll('[data-strategy]').forEach((b) => b.classList.remove('is-selected'));
      btn.classList.add('is-selected');
    });
  });

  containerEl.querySelector('#chk-shuffle-options')?.addEventListener('change', (e) => {
    setShuffleOptions(e.target.checked);
  });

  containerEl.querySelector('#chk-confirm-single')?.addEventListener('change', (e) => {
    setConfirmSingleChoice(e.target.checked);
  });

  // Start Custom Quiz
  containerEl.querySelector('#btn-start-custom')?.addEventListener('click', async (e) => {
    const btn = e.currentTarget;
    const type_quotas = {};
    let total_count = 0;
    customState.enabledTypes.forEach((t) => {
      const stock = effectiveCounts[t] || 0;
      if (stock > 0) {
        const q = Math.max(1, Math.min(stock, customState.quotas[t] || 1));
        type_quotas[t] = q;
        total_count += q;
      }
    });

    if (total_count === 0) {
      showToast('请至少选择一种题型', 'error');
      return;
    }

    btn.disabled = true;
    try {
      const session = await api.createQuizSession({
        course_id: course.id,
        mode: 'custom',
        total_count,
        type_quotas,
        modules: Array.from(customState.selectedModules),
        pack_ids: Array.from(customState.selectedPacks),
        strategy: customState.strategy,
        shuffle_options: getShuffleOptions(),
      });
      setActiveSessionId(course.id, session.session_id);
      navigate(`#/quiz/${session.session_id}`);
    } catch (err) {
      showToast(err.message || '组卷失败，请调整筛选条件重试', 'error');
      btn.disabled = false;
    }
  });
}

/* ==========================================================================
   Records & Mistakes View (#/records)
   ========================================================================== */

export async function renderRecordsView(containerEl, navigate) {
  cleanupRecordsVisuals();
  const course = getCurrentCourse();
  if (!course) {
    containerEl.innerHTML = `<div class="container-wide"><div class="card empty-state"><p>请先选择课程。</p></div></div>`;
    return;
  }

  containerEl.innerHTML = `
    <div class="container-wide">
      <div class="loading-state">
        <div class="spinner"></div>
        <p>正在加载错题本与练习档案...</p>
      </div>
    </div>
  `;

  try {
    const [summary, historyRes, mistakesRes, overview] = await Promise.all([
      api.getCourseSummary(course.id),
      api.getHistory(course.id),
      api.getMistakes(course.id),
      api.getActivityOverview(recordsUiState.selectedYear).catch(() => null),
    ]);
    const sessions = historyRes?.sessions || [];
    const mistakes = mistakesRes?.mistakes || [];
    const weakKps = (summary?.knowledge_points || [])
      .filter((k) => (k.wrong_count || 0) > 0)
      .sort((a, b) => (b.wrong_count || 0) - (a.wrong_count || 0))
      .slice(0, 10);

    paintRecords(containerEl, course, summary, sessions, mistakes, weakKps, overview, navigate);
  } catch (err) {
    containerEl.innerHTML = `
      <div class="container-wide">
        <div class="card empty-state">
          <p>${escapeHtml(err.message || '加载学习档案失败')}</p>
        </div>
      </div>
    `;
  }
}

function renderAchievementIcon(iconName) {
  switch (iconName) {
    case 'spark':
      return `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3l1.9 5.2L19 10l-5.1 1.8L12 17l-1.9-5.2L5 10l5.1-1.8L12 3z"></path><path d="M19 16l.8 2.2L22 19l-2.2.8L19 22l-.8-2.2L16 19l2.2-.8L19 16z"></path></svg>`;
    case 'target':
      return `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"></circle><circle cx="12" cy="12" r="5"></circle><circle cx="12" cy="12" r="1.5" fill="currentColor"></circle></svg>`;
    case 'flame':
      return `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 2c1.5 3.2 4.5 5 4.5 9a4.5 4.5 0 1 1-9 0c0-2.1 1-3.9 2.2-5.3.2 1.7 1.1 2.7 2.3 3.1C11.4 6.5 11.4 4.2 12 2z"></path></svg>`;
    case 'crown':
      return `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 18h18l-1.5-9-4.5 3.5L12 6l-3 6.5L4.5 9 3 18z"></path><path d="M4 21h16"></path></svg>`;
    case 'bolt':
      return `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><polygon points="13 2 4 14 11 14 10 22 20 10 13 10 13 2"></polygon></svg>`;
    case 'trophy':
      return `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 9H4a2 2 0 0 1-2-2V5h4"></path><path d="M18 9h2a2 2 0 0 0 2-2V5h-4"></path><path d="M6 4h12v6a6 6 0 0 1-12 0V4z"></path><path d="M12 16v4"></path><path d="M8 20h8"></path></svg>`;
    case 'star':
      return `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><polygon points="12 2 15.1 8.3 22 9.3 17 14.1 18.2 21 12 17.8 5.8 21 7 14.1 2 9.3 8.9 8.3 12 2"></polygon></svg>`;
    case 'shield':
    default:
      return `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3l7 3v6c0 4.5-3 8.3-7 9.5C8 20.3 5 16.5 5 12V6l7-3z"></path><polyline points="9 12 11 14 15 10"></polyline></svg>`;
  }
}

function formatDayInspectorHtml(cell) {
  if (!cell) {
    return '<span>悬停或点击热力图方格，查看当日刷题详情</span>';
  }
  const q = Number(cell.questions) || 0;
  const s = Number(cell.sessions) || 0;
  if (q === 0 && s === 0) {
    return `<span><strong>${escapeHtml(cell.date)}</strong> · 当日暂无打卡记录</span><span>0 题</span>`;
  }
  const acc = Math.round(Number(cell.accuracy) || 0);
  const coursesText = Array.isArray(cell.courses) && cell.courses.length > 0
    ? cell.courses.map((c) => `${escapeHtml(c.name)} ${c.questions}题`).join(' · ')
    : '';
  return `
    <span>
      <strong>${escapeHtml(cell.date)}</strong> · 完成 <strong>${s}</strong> 次练习 · 共刷 <strong>${q}</strong> 题 · 正确率 <strong>${acc}%</strong>${coursesText ? ` · ${coursesText}` : ''}
    </span>
    <span class="badge badge-correct">已打卡</span>
  `;
}

function buildFullHeatmapHtml(heatmap, todayDate, metric = 'sessions') {
  const days = Array.isArray(heatmap) ? heatmap : [];
  if (days.length === 0) {
    return {
      html: '<p class="text-sm text-muted">暂无热力图数据。</p>',
      defaultIndex: -1,
    };
  }

  const padCount = Number.isInteger(days[0]?.weekday) ? days[0].weekday : 0;
  const padsHtml = Array.from({ length: padCount }, () =>
    '<span class="heatmap-cell is-pad" aria-hidden="true"></span>'
  ).join('');

  // Month labels aligned to the week column where each month begins
  const monthLabels = [];
  let prevMonth = -1;
  let lastLabelCol = -99;
  days.forEach((cell, idx) => {
    const month = Number(String(cell.date || '').slice(5, 7));
    if (!Number.isFinite(month) || month <= 0) return;
    if (month !== prevMonth) {
      const col = Math.floor((padCount + idx) / 7) + 1;
      if (col - lastLabelCol >= 3) {
        monthLabels.push(`<span class="heatmap-month-label" style="grid-column:${col}">${month}月</span>`);
        lastLabelCol = col;
      }
      prevMonth = month;
    }
  });

  let defaultIndex = days.findIndex((d) => d.date === todayDate);
  if (defaultIndex < 0) defaultIndex = days.length - 1;

  const isAcc = metric === 'accuracy';
  const cellsHtml = days.map((cell, idx) => {
    const rawLvl = isAcc ? cell.accuracy_level : cell.level;
    const lvl = Math.max(0, Math.min(4, Number(rawLvl) || 0));
    const isActive = idx === defaultIndex;
    const label = isAcc
      ? `${cell.date}：平均正确率 ${cell.questions > 0 ? `${Math.round(cell.accuracy ?? 0)}%` : '暂无记录'}`
      : `${cell.date}：${cell.sessions ?? 0} 次练习（${cell.questions ?? 0} 题）`;
    return `<button type="button" class="heatmap-cell ${isActive ? 'is-active' : ''}" data-level="${lvl}" data-heat-idx="${idx}" aria-label="${escapeHtml(label)}" title="${escapeHtml(label)}"></button>`;
  }).join('');

  const html = `
    <div class="heatmap-scroll" id="heatmap-scroll">
      <div class="heatmap-stage">
        <div class="heatmap-months-row" aria-hidden="true">${monthLabels.join('')}</div>
        <div class="heatmap-body">
          <div class="heatmap-weekdays" aria-hidden="true">
            <span></span>
            <span>一</span>
            <span></span>
            <span>三</span>
            <span></span>
            <span>五</span>
            <span></span>
          </div>
          <div class="heatmap-grid" id="heatmap-grid" role="grid" aria-label="刷题打卡热力图">
            ${padsHtml}${cellsHtml}
          </div>
        </div>
      </div>
    </div>
  `;

  return { html, defaultIndex };
}

function formatQuestCountdown(seconds, scope) {
  if (scope === 'daily') {
    const totalMins = Math.max(0, Math.floor((Number(seconds) || 0) / 60));
    const hrs = Math.floor(totalMins / 60);
    const mins = totalMins % 60;
    return `距明日刷新约 ${hrs} 小时 ${mins} 分`;
  }
  const totalHrs = Math.max(0, Math.floor((Number(seconds) || 0) / 3600));
  const days = Math.floor(totalHrs / 24);
  const hrs = totalHrs % 24;
  return `距下周一刷新约 ${days} 天 ${hrs} 小时`;
}

function renderQuestCardItemHtml(item, tierKey) {
  const unlocked = Boolean(item.unlocked);
  const pct = Math.max(0, Math.min(100, Math.round(item.progress_pct ?? 0)));
  const xpVal = Number(item.xp) || 0;
  const unitText = item.unit ? ` ${item.unit}` : '';
  const unlockedLabel = tierKey === 'milestone' ? '已解锁 ✓' : '已达成 ✓';
  const targetVal = item.target ?? 0;
  const progressVal = item.progress ?? 0;

  return `
    <div class="achievement-card ${unlocked ? 'is-unlocked' : ''}">
      <div class="achievement-top">
        <div class="achievement-icon-box">${renderAchievementIcon(item.icon)}</div>
        ${xpVal > 0 ? `<span class="xp-reward-badge">+${xpVal} XP</span>` : ''}
      </div>
      <div class="achievement-title">${escapeHtml(item.title)}</div>
      <div class="achievement-desc">${escapeHtml(item.desc)}</div>
      ${unlocked
        ? `
          <div class="achievement-status-row">
            <span class="badge badge-correct">${unlockedLabel}</span>
            ${targetVal > 0 ? `<span class="text-muted mono" style="font-size:0.72rem">${targetVal} / ${targetVal}${escapeHtml(unitText)}</span>` : ''}
          </div>
        `
        : `
          <div class="achievement-progress-wrap">
            <div class="achievement-progress-meta">
              <span>进度</span>
              <span>${progressVal} / ${targetVal}${escapeHtml(unitText)}</span>
            </div>
            <div class="achievement-progress-track">
              <div class="achievement-progress-fill" style="width:${pct}%"></div>
            </div>
          </div>
        `}
    </div>
  `;
}

function renderAchievementCenterHtml(overview, animateGrid = false) {
  const groups = overview?.achievement_groups;
  if (!groups) {
    const achievements = Array.isArray(overview?.achievements) ? overview.achievements : [];
    const unlockedCount = achievements.filter((a) => a.unlocked).length;
    return `
      <div class="row-between">
        <div>
          <h2 class="card-title">成就与挑战中心</h2>
          <p class="card-subtitle">持续刷题与保持连胜解锁更多里程碑徽章</p>
        </div>
        <span class="badge badge-accent">已解锁 ${unlockedCount} / ${achievements.length}</span>
      </div>
      <div class="achievements-grid ${animateGrid ? 'is-entering' : ''}">
        ${achievements.map((a) => renderQuestCardItemHtml(a, 'milestone')).join('')}
      </div>
    `;
  }

  if (activeAchievementTab !== 'daily' && activeAchievementTab !== 'weekly' && activeAchievementTab !== 'milestone') {
    activeAchievementTab = 'daily';
  }

  const xp = groups.xp || {
    total_xp: 0,
    level: 1,
    title: '初入学海',
    current_level_xp: 0,
    next_level_xp: 100,
    progress_pct: 0,
  };
  const xpPct = Math.max(0, Math.min(100, Math.round(xp.progress_pct ?? 0)));

  const tabs = [
    { key: 'daily', label: '日常挑战', group: groups.daily },
    { key: 'weekly', label: '每周挑战', group: groups.weekly },
    { key: 'milestone', label: '阶段里程碑', group: groups.milestone },
  ];

  const tabsHtml = tabs.map((t) => {
    const g = t.group || {};
    const isActive = activeAchievementTab === t.key;
    const completed = g.completed_count ?? 0;
    const total = g.total_count ?? (Array.isArray(g.items) ? g.items.length : 0);
    return `
      <button
        type="button"
        role="tab"
        aria-selected="${isActive ? 'true' : 'false'}"
        class="quest-tab-btn ${isActive ? 'is-active' : ''}"
        data-ach-tab="${t.key}"
      >
        <span>${t.label}</span>
        <span class="quest-tab-count">(${completed}/${total})</span>
      </button>
    `;
  }).join('');

  const activeGroup = groups[activeAchievementTab] || groups.daily || {};
  const activeItems = Array.isArray(activeGroup.items) ? activeGroup.items : [];

  let actionStripHtml = '';
  if (activeAchievementTab === 'daily' || activeAchievementTab === 'weekly') {
    actionStripHtml = `
      <div class="quest-action-strip">
        <div class="quest-period-meta">
          <span class="quest-period-tag">${escapeHtml(activeGroup.period_key || '')}</span>
          <span class="quest-countdown">${escapeHtml(formatQuestCountdown(activeGroup.seconds_until_reset, activeAchievementTab))}</span>
        </div>
        <button
          type="button"
          class="btn btn-secondary btn-sm btn-refresh-quests"
          id="btn-refresh-quests"
          data-refresh-scope="${activeAchievementTab}"
        >
          🔄 换一批
        </button>
      </div>
    `;
  } else {
    const mDone = activeGroup.completed_count ?? activeItems.filter((a) => a.unlocked).length;
    const mTotal = activeGroup.total_count ?? activeItems.length;
    actionStripHtml = `
      <div class="quest-action-strip">
        <div class="quest-period-meta">
          <span class="quest-period-tag">永久累计</span>
          <span class="quest-countdown">永久累计 · 共完成 ${mDone} / ${mTotal} 枚阶段勋章</span>
        </div>
      </div>
    `;
  }

  return `
    <div class="quest-center-header">
      <div>
        <h2 class="card-title">成就与挑战中心</h2>
        <p class="card-subtitle">完成日常与每周挑战积累经验值，解锁阶段里程碑勋章</p>
      </div>
      <div class="xp-level-pill" aria-label="成长等级与经验进度">
        <div class="xp-level-top">
          <span class="xp-level-badge">Lv.${xp.level ?? 1} ${escapeHtml(xp.title || '')}</span>
          <span class="xp-total-text">${xp.total_xp ?? 0} XP</span>
        </div>
        <div class="xp-mini-track" role="progressbar" aria-valuenow="${xpPct}" aria-valuemin="0" aria-valuemax="100">
          <div class="xp-mini-fill" style="width:${xpPct}%"></div>
        </div>
        <div class="xp-level-sub">
          <span>距下一级</span>
          <span>${xp.current_level_xp ?? 0} / ${xp.next_level_xp ?? 0} XP</span>
        </div>
      </div>
    </div>

    <div class="quest-tabs" role="tablist" aria-label="成就与挑战层级">
      ${tabsHtml}
    </div>

    ${actionStripHtml}

    <div class="achievements-grid ${animateGrid ? 'is-entering' : ''}">
      ${activeItems.map((item) => renderQuestCardItemHtml(item, activeAchievementTab)).join('')}
    </div>
  `;
}

function bindAchievementCenterEvents(containerEl, overview) {
  const cardEl = containerEl.querySelector('#achievement-center-card');
  if (!cardEl || !overview?.achievement_groups) return;

  cardEl.querySelectorAll('[data-ach-tab]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const nextTab = btn.dataset.achTab;
      if (!nextTab || nextTab === activeAchievementTab) return;
      if (nextTab !== 'daily' && nextTab !== 'weekly' && nextTab !== 'milestone') return;
      activeAchievementTab = nextTab;
      cardEl.innerHTML = renderAchievementCenterHtml(overview, true);
      bindAchievementCenterEvents(containerEl, overview);
    });
  });

  const refreshBtn = cardEl.querySelector('#btn-refresh-quests');
  refreshBtn?.addEventListener('click', async () => {
    const scope = refreshBtn.dataset.refreshScope;
    if (scope !== 'daily' && scope !== 'weekly') return;
    refreshBtn.disabled = true;
    refreshBtn.textContent = '刷新中...';
    try {
      const res = await api.refreshAchievements(scope);
      if (res?.achievement_groups) {
        overview.achievement_groups = res.achievement_groups;
        if (Array.isArray(res.achievement_groups?.milestone?.items)) {
          overview.achievements = res.achievement_groups.milestone.items;
        }
      }
      cardEl.innerHTML = renderAchievementCenterHtml(overview, true);
      bindAchievementCenterEvents(containerEl, overview);
      showToast(scope === 'daily' ? '已刷新今日日常挑战' : '已刷新本周挑战', 'success');
    } catch (err) {
      showToast(err.message || '刷新挑战失败', 'error');
      refreshBtn.disabled = false;
      refreshBtn.textContent = '🔄 换一批';
    }
  });
}

function renderOverviewSectionsHtml(overview, currentCourseId) {
  if (!overview) return '';

  const goal = overview.daily_goal || 20;
  const todayQ = overview.today_questions || 0;
  const todayAcc = Math.round(overview.today_accuracy || 0);
  const overallAcc = Math.round(overview.overall_accuracy || 0);
  const remaining = Math.max(0, goal - todayQ);
  const streak = overview.current_streak || 0;
  const longest = overview.longest_streak || 0;

  const goalQuickButtons = DAILY_GOAL_OPTIONS.map((g) => `
    <button type="button" class="goal-mini-btn ${goal === g ? 'is-selected' : ''}" data-set-goal="${g}">${g}题</button>
  `).join('');

  const kpiStripHtml = `
    <div class="stats-strip">
      <div class="stat-tile">
        <div class="stat-tile-label">🔥 当前连续打卡</div>
        <div class="stat-tile-value">${streak} 天</div>
        <div class="stat-tile-sub">最长连胜 ${longest} 天</div>
      </div>
      <div class="stat-tile">
        <div class="stat-tile-label">🎯 今日打卡进度</div>
        <div class="stat-tile-value">${todayQ} / ${goal} 题</div>
        <div class="stat-tile-sub">${overview.today_goal_met ? `今日已达标 ✓ · 正确率 ${todayAcc}%` : `还差 ${remaining} 题 · 正确率 ${todayAcc}%`}</div>
        <div class="goal-quick-pills">${goalQuickButtons}</div>
      </div>
      <div class="stat-tile">
        <div class="stat-tile-label">✅ 累计打卡活跃</div>
        <div class="stat-tile-value">${overview.active_days ?? 0} 天</div>
        <div class="stat-tile-sub">${overview.total_sessions ?? 0} 场练习 · ${overview.courses_practiced ?? 0} 门课程</div>
      </div>
      <div class="stat-tile">
        <div class="stat-tile-label">📈 累计刷题总数</div>
        <div class="stat-tile-value">${overview.total_answered ?? 0} 题</div>
        <div class="stat-tile-sub">综合正确率 ${overallAcc}% · 累计 ${formatDuration(overview.total_duration_sec || 0)}</div>
      </div>
    </div>
  `;

  // Heatmap card
  const selectedYear = overview.selected_year ?? null;
  const availableYears = Array.isArray(overview.available_years) ? overview.available_years : [];
  const yearPillsHtml = [
    `<button type="button" class="year-pill ${selectedYear === null ? 'is-selected' : ''}" data-year-pick="">近一年</button>`,
    ...availableYears.map((y) =>
      `<button type="button" class="year-pill ${Number(selectedYear) === Number(y) ? 'is-selected' : ''}" data-year-pick="${y}">${y} 年</button>`
    ),
  ].join('');

  const heatmapMetric = recordsUiState.heatmapMetric === 'accuracy' ? 'accuracy' : 'sessions';
  const isAccMode = heatmapMetric === 'accuracy';
  const heatmapDays = Array.isArray(overview.heatmap) ? overview.heatmap : [];
  const { html: heatmapGridHtml, defaultIndex } = buildFullHeatmapHtml(heatmapDays, overview.today_date, heatmapMetric);
  const initialInspectorCell = defaultIndex >= 0 ? heatmapDays[defaultIndex] : null;
  const periodLabel = selectedYear ? `${selectedYear} 年` : '近一年';

  const heatmapCardHtml = `
    <section class="card stack-md heatmap-card ${isAccMode ? 'is-accuracy-mode' : ''}" id="heatmap-card">
      <div class="heatmap-header">
        <div>
          <h2 class="card-title">刷题打卡热力图</h2>
          <p class="card-subtitle" id="heatmap-subtitle">${periodLabel}共完成 <strong>${overview.period_sessions ?? 0}</strong> 次练习 · <strong>${overview.period_questions ?? 0}</strong> 题 · ${isAccMode ? '按当日平均正确率着色' : '按当日练习次数着色'}</p>
        </div>
        <div class="heatmap-controls">
          <div class="heatmap-mode-switch" role="group" aria-label="切换热力图统计维度">
            <button type="button" class="heatmap-mode-btn ${!isAccMode ? 'is-active' : ''}" data-heatmap-metric="sessions">
              <span class="heatmap-mode-dot is-green"></span>
              练习次数
            </button>
            <button type="button" class="heatmap-mode-btn ${isAccMode ? 'is-active' : ''}" data-heatmap-metric="accuracy">
              <span class="heatmap-mode-dot is-blue"></span>
              正确率
            </button>
          </div>
          <div class="year-pills" role="group" aria-label="选择热力图年份">${yearPillsHtml}</div>
        </div>
      </div>

      ${heatmapGridHtml}

      <div class="heatmap-inspector" id="heatmap-inspector">
        ${formatDayInspectorHtml(initialInspectorCell)}
      </div>

      <div class="heatmap-footer">
        <div class="heatmap-goal-row">
          <span>每日目标:</span>
          ${goalQuickButtons}
        </div>
        <div class="heatmap-legend" id="heatmap-legend" aria-label="热力图图例">
          <span id="heatmap-legend-min">${isAccMode ? '低' : '少'}</span>
          <span class="legend-swatch" data-level="0"></span>
          <span class="legend-swatch" data-level="1"></span>
          <span class="legend-swatch" data-level="2"></span>
          <span class="legend-swatch" data-level="3"></span>
          <span class="legend-swatch" data-level="4"></span>
          <span id="heatmap-legend-max">${isAccMode ? '高' : '多'}</span>
        </div>
      </div>
    </section>
  `;

  // Achievements & Quest Center card
  const achievementsCardHtml = `
    <section class="card stack-md" id="achievement-center-card">
      ${renderAchievementCenterHtml(overview, false)}
    </section>
  `;

  // Multi-course overview & charts
  const coursesOverview = Array.isArray(overview.courses_overview) ? overview.courses_overview : [];
  const isMultiCourse = coursesOverview.length > 1;
  const coursesCardsHtml = coursesOverview.map((c) => {
    const isCurrent = c.id === currentCourseId;
    const covPct = Math.max(0, Math.min(100, Number(c.coverage_pct) || 0));
    const hasAcc = typeof c.accuracy_pct === 'number' && Number.isFinite(c.accuracy_pct);
    const accPct = hasAcc ? Math.round(c.accuracy_pct) : null;
    const accBadgeClass = accPct === null ? '' : (accPct >= 80 ? 'badge-correct' : accPct >= 60 ? 'badge-partial' : 'badge-wrong');
    return `
      <button type="button" class="course-overview-card ${isCurrent ? 'is-current' : ''}" data-switch-course="${escapeHtml(c.id)}">
        <div class="row-between" style="width:100%">
          <div class="row-wrap" style="gap:8px;min-width:0">
            <span class="course-overview-dot" style="background:${escapeHtml(c.accent_color || '#2563EB')}"></span>
            <strong style="font-size:0.95rem">${escapeHtml(c.name)}</strong>
          </div>
          ${isCurrent ? '<span class="badge badge-accent">当前课程</span>' : '<span class="badge">点击切换</span>'}
        </div>

        <div class="stack-sm" style="width:100%;gap:5px">
          <div class="row-between text-sm text-secondary">
            <span>题库覆盖度：${c.attempted_unique ?? 0} / ${c.total_questions ?? 0} 题</span>
            <strong class="mono">${covPct}%</strong>
          </div>
          <div class="course-coverage-track">
            <div class="course-coverage-fill" style="width:${covPct}%;background:${escapeHtml(c.accent_color || 'var(--accent)')}"></div>
          </div>
        </div>

        <div class="row-between text-sm text-muted" style="width:100%;flex-wrap:wrap">
          <div class="row-wrap" style="gap:6px">
            <span class="badge ${accBadgeClass}">${accPct !== null ? `正确率 ${accPct}%` : '尚未作答'}</span>
            <span class="badge ${(c.mistake_count || 0) > 0 ? 'badge-wrong' : ''}">错题 ${c.mistake_count ?? 0}</span>
          </div>
          <span>${c.completed_sessions ?? 0} 场练习${c.last_active_date ? ` · ${escapeHtml(c.last_active_date)}` : ''}</span>
        </div>
      </button>
    `;
  }).join('');

  const activeCourseOverview = coursesOverview.find((c) => c.id === currentCourseId) || coursesOverview[0];
  const compareChartTitle = isMultiCourse
    ? '各课程掌握对比'
    : `${escapeHtml(activeCourseOverview?.name || '当前课程')} · 各章节掌握度`;

  const multiCourseAndChartsHtml = `
    ${coursesOverview.length > 0 ? `
      <section class="card stack-md">
        <div class="row-between">
          <div>
            <h2 class="card-title">各课程掌握度全景</h2>
            <p class="card-subtitle">点击任意课程卡片即可切换并查看对应错题档案</p>
          </div>
          <span class="badge">${coursesOverview.length} 门课程</span>
        </div>
        <div class="courses-overview-grid ${isMultiCourse ? 'is-multi' : ''}">${coursesCardsHtml}</div>
      </section>
    ` : ''}

    <div class="charts-grid">
      <section class="card stack-sm">
        <h2 class="card-title">近 14 天刷题量与正确率趋势</h2>
        <div class="chart-box">
          <canvas id="chart-records-trend"></canvas>
        </div>
      </section>

      <section class="card stack-sm">
        <h2 class="card-title">${compareChartTitle}</h2>
        <div class="chart-box">
          <canvas id="chart-records-compare"></canvas>
        </div>
      </section>
    </div>
  `;

  return `${kpiStripHtml}${heatmapCardHtml}${achievementsCardHtml}${multiCourseAndChartsHtml}`;
}

function buildRecordsCharts(containerEl, overview, currentCourseId) {
  recordsChartInstances.forEach((c) => {
    try { c.destroy(); } catch {}
  });
  recordsChartInstances = [];
  if (!overview || !window.Chart) return;

  const styles = getComputedStyle(document.documentElement);
  const textSecondary = styles.getPropertyValue('--text-secondary').trim() || '#4B5563';
  const borderHairline = styles.getPropertyValue('--border-hairline').trim() || '#E5E7EB';
  const accent = styles.getPropertyValue('--accent').trim() || '#2563EB';
  const correctColor = styles.getPropertyValue('--color-correct').trim() || '#10B981';
  const isDark = document.documentElement.getAttribute('data-theme') === 'dark';
  const barFill = isDark ? 'rgba(59, 130, 246, 0.55)' : 'rgba(37, 99, 235, 0.45)';

  // 1. 14-day Trend Mixed Bar + Line Chart
  const trendCanvas = containerEl.querySelector('#chart-records-trend');
  const recent14 = Array.isArray(overview.recent_14_days) ? overview.recent_14_days : [];
  if (trendCanvas && recent14.length > 0) {
    const maxQ = Math.max(overview.daily_goal || 10, ...recent14.map((d) => Number(d.questions) || 0), 5);
    const trendChart = new window.Chart(trendCanvas, {
      data: {
        labels: recent14.map((d) => d.label),
        datasets: [
          {
            type: 'bar',
            label: '刷题数',
            data: recent14.map((d) => d.questions ?? 0),
            backgroundColor: barFill,
            borderColor: accent,
            borderWidth: 1,
            borderRadius: 5,
            maxBarThickness: 20,
            yAxisID: 'y',
            order: 2,
          },
          {
            type: 'line',
            label: '正确率 (%)',
            data: recent14.map((d) => (typeof d.accuracy === 'number' ? d.accuracy : null)),
            borderColor: correctColor,
            backgroundColor: correctColor,
            borderWidth: 2.2,
            pointRadius: 3.5,
            pointHoverRadius: 5,
            tension: 0.35,
            spanGaps: true,
            yAxisID: 'y1',
            order: 1,
          },
        ],
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        interaction: { mode: 'index', intersect: false },
        scales: {
          x: {
            grid: { display: false },
            ticks: { color: textSecondary, maxRotation: 0, autoSkip: true, maxTicksLimit: 7 },
          },
          y: {
            beginAtZero: true,
            suggestedMax: maxQ,
            grid: { color: borderHairline },
            ticks: { color: textSecondary, precision: 0 },
          },
          y1: {
            beginAtZero: true,
            max: 100,
            position: 'right',
            grid: { drawOnChartArea: false },
            ticks: { color: textSecondary, callback: (v) => `${v}%` },
          },
        },
        plugins: {
          legend: {
            position: 'bottom',
            labels: { color: textSecondary, boxWidth: 10, padding: 12 },
          },
        },
      },
    });
    recordsChartInstances.push(trendChart);
  }

  // 2. Multi-course or Current-course Modules Comparison Chart
  const compareCanvas = containerEl.querySelector('#chart-records-compare');
  const coursesOverview = Array.isArray(overview.courses_overview) ? overview.courses_overview : [];
  if (compareCanvas && coursesOverview.length > 0) {
    const isMulti = coursesOverview.length > 1;
    let labels = [];
    let covData = [];
    let accData = [];

    if (isMulti) {
      labels = coursesOverview.map((c) => c.short_name || c.name);
      covData = coursesOverview.map((c) => Math.round(c.coverage_pct ?? 0));
      accData = coursesOverview.map((c) => Math.round(c.accuracy_pct ?? 0));
    } else {
      const targetCourse = coursesOverview.find((c) => c.id === currentCourseId) || coursesOverview[0];
      const modules = Array.isArray(targetCourse?.modules) ? targetCourse.modules : [];
      labels = modules.map((m) => m.name);
      covData = modules.map((m) => Math.round(m.coverage_pct ?? 0));
      accData = modules.map((m) => Math.round(m.accuracy_pct ?? 0));
    }

    if (labels.length > 0) {
      const useHorizontal = !isMulti && labels.length > 4;
      const compareChart = new window.Chart(compareCanvas, {
        type: 'bar',
        data: {
          labels,
          datasets: [
            {
              label: '覆盖率 (%)',
              data: covData,
              backgroundColor: accent,
              borderRadius: 5,
              maxBarThickness: 22,
            },
            {
              label: '正确率 (%)',
              data: accData,
              backgroundColor: correctColor,
              borderRadius: 5,
              maxBarThickness: 22,
            },
          ],
        },
        options: {
          indexAxis: useHorizontal ? 'y' : 'x',
          responsive: true,
          maintainAspectRatio: false,
          scales: useHorizontal
            ? {
                x: { beginAtZero: true, max: 100, grid: { color: borderHairline }, ticks: { color: textSecondary, callback: (v) => `${v}%` } },
                y: { grid: { display: false }, ticks: { color: textSecondary } },
              }
            : {
                y: { beginAtZero: true, max: 100, grid: { color: borderHairline }, ticks: { color: textSecondary, callback: (v) => `${v}%` } },
                x: { grid: { display: false }, ticks: { color: textSecondary } },
              },
          plugins: {
            legend: {
              position: 'bottom',
              labels: { color: textSecondary, boxWidth: 10, padding: 12 },
            },
          },
        },
      });
      recordsChartInstances.push(compareChart);
    }
  }
}

function paintRecords(containerEl, course, summary, sessions, mistakes, weakKps, overview, navigate) {
  cleanupRecordsVisuals();
  let mistakeCount = mistakes.length;

  const weakKpHtml = weakKps.length > 0
    ? weakKps.map((kp) => `
        <a class="kp-bar-item" href="${escapeHtml(buildKnowledgeUrl(course.id, kp.name, kp.kp_hash))}" target="_blank" rel="noopener">
          <div class="kp-bar-top">
            <span>${escapeHtml(kp.name)}</span>
            <span class="badge badge-wrong">错 ${kp.wrong_count} 次</span>
          </div>
          <div class="text-sm text-muted">关联 ${kp.question_count ?? 0} 题 · 点击新窗口查阅资料切片</div>
        </a>
      `).join('')
    : `<p class="text-sm text-muted">暂无高频错误知识点，继续保持！</p>`;

  const sessionsHtml = sessions.length > 0
    ? sessions.slice(0, 15).map((s) => {
        const isDone = s.status === 'completed';
        const earned = s.earned_score ?? s.score ?? 0;
        const earnedText = Number.isInteger(earned) ? String(earned) : String(Number(Number(earned).toFixed(1)));
        const pct = typeof s.percentage === 'number' && Number.isFinite(s.percentage)
          ? Math.round(s.percentage)
          : (s.max_score > 0 ? Math.round((earned / s.max_score) * 100) : 0);
        const dateStr = s.started_at
          ? new Date(s.started_at).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
          : '';
        const scoreDetail = isDone && s.max_score > 0 ? ` · 得分 ${earnedText} / ${s.max_score}` : '';
        return `
          <button type="button" class="material-card" style="padding:12px 14px" data-session-jump="${escapeHtml(s.session_id)}" data-session-status="${escapeHtml(s.status)}">
            <div class="row-between" style="width:100%">
              <strong>${escapeHtml(modeLabel(s.mode))} · ${s.total_questions} 题</strong>
              <span class="badge ${isDone ? (pct >= 80 ? 'badge-correct' : pct >= 60 ? 'badge-partial' : 'badge-wrong') : 'badge-accent'}">
                ${isDone ? `${pct}%` : '进行中'}
              </span>
            </div>
            <div class="row-between text-sm text-muted" style="width:100%">
              <span>${escapeHtml(dateStr)}${escapeHtml(scoreDetail)}</span>
              <span>${isDone ? '点击查看报告' : '点击继续作答'}</span>
            </div>
          </button>
        `;
      }).join('')
    : `<p class="text-sm text-muted">暂无练习记录，快去主页开刷吧。</p>`;

  const mistakesHtml = mistakes.length > 0
    ? mistakes.map((m, i) => `
        <div class="card card-compact stack-sm" data-mistake-card="${escapeHtml(m.q_hash)}">
          <div class="row-between">
            <div class="row-wrap">
              <span class="badge">${escapeHtml(TYPE_LABELS[m.type] || m.type)}</span>
              ${m.module ? `<span class="badge">${escapeHtml(m.module)}</span>` : ''}
              ${m.wrong_count ? `<span class="badge badge-wrong">错 ${m.wrong_count} 次</span>` : ''}
            </div>
            <button type="button" class="btn btn-ghost btn-sm" data-remove-mistake="${escapeHtml(m.q_hash)}">移出错题本</button>
          </div>
          <div class="markdown-body mistake-stem" id="mistake-stem-${i}"></div>
          ${Array.isArray(m.knowledge_points) && m.knowledge_points.length > 0 ? `
            <div class="kp-chips-row">
              ${m.knowledge_points.map((kp) => `
                <a class="kp-chip" href="${escapeHtml(buildKnowledgeUrl(course.id, kp.name || kp, kp.kp_hash || ''))}" target="_blank" rel="noopener">
                  # ${escapeHtml(kp.name || kp)}
                </a>
              `).join('')}
            </div>
          ` : ''}
        </div>
      `).join('')
    : `<div class="empty-state" style="padding:28px 10px"><p>错题本空空如也，太棒了！</p></div>`;

  const overviewSectionsHtml = renderOverviewSectionsHtml(overview, course.id);

  containerEl.innerHTML = `
    <div class="container-wide stack-md">
      <div class="card row-between" style="flex-wrap:wrap;gap:14px">
        <div>
          <h1 class="card-title" style="font-size:1.2rem">${escapeHtml(course.name)} · 错题与成长档案</h1>
          <p class="card-subtitle">当前错题本共有 <strong id="records-mistake-count-top">${mistakeCount}</strong> 道待巩固题目</p>
        </div>
        <button type="button" class="btn btn-primary" id="btn-drill-mistakes" ${mistakeCount === 0 ? 'disabled' : ''}>
          一键消灭错题
        </button>
      </div>

      ${overviewSectionsHtml}

      <div class="home-grid">
        <section class="card stack-sm">
          <h2 class="card-title">薄弱知识点排行</h2>
          <p class="card-subtitle" style="margin-top:0">点击任意知识点弹出对应讲义切片</p>
          <div class="kp-bar-list">${weakKpHtml}</div>
        </section>

        <section class="card stack-sm">
          <h2 class="card-title">最近练习记录</h2>
          <div class="stack-sm">${sessionsHtml}</div>
        </section>
      </div>

      <section class="card stack-md">
        <div class="row-between">
          <h2 class="card-title">错题本明细 (<span id="records-mistake-count-list">${mistakeCount}</span>)</h2>
        </div>
        <div class="stack-sm" id="records-mistakes-list">${mistakesHtml}</div>
      </section>
    </div>
  `;

  mistakes.forEach((m, i) => {
    const el = containerEl.querySelector(`#mistake-stem-${i}`);
    if (el) renderMarkdownToElement(el, m.stem || '');
  });

  // Auto-scroll heatmap to the right edge so recent weeks/today are visible immediately on mobile
  requestAnimationFrame(() => {
    const scroller = containerEl.querySelector('#heatmap-scroll');
    if (scroller) {
      scroller.scrollLeft = scroller.scrollWidth;
    }
  });

  // Interactive Heatmap Day Inspector (hover / focus / click)
  const heatmapDays = Array.isArray(overview?.heatmap) ? overview.heatmap : [];
  const inspectorEl = containerEl.querySelector('#heatmap-inspector');
  const gridEl = containerEl.querySelector('#heatmap-grid');
  if (gridEl && inspectorEl && heatmapDays.length > 0) {
    const activateCell = (btn) => {
      const idx = Number(btn?.dataset?.heatIdx);
      const cell = heatmapDays[idx];
      if (!cell) return;
      gridEl.querySelector('.heatmap-cell.is-active')?.classList.remove('is-active');
      btn.classList.add('is-active');
      inspectorEl.innerHTML = formatDayInspectorHtml(cell);
    };

    gridEl.addEventListener('click', (e) => {
      const btn = e.target.closest('.heatmap-cell[data-heat-idx]');
      if (btn) activateCell(btn);
    });
    gridEl.addEventListener('mouseover', (e) => {
      const btn = e.target.closest('.heatmap-cell[data-heat-idx]');
      if (btn) activateCell(btn);
    });
    gridEl.addEventListener('focusin', (e) => {
      const btn = e.target.closest('.heatmap-cell[data-heat-idx]');
      if (btn) activateCell(btn);
    });
  }

  // Heatmap Two-State Metric Toggle (练习次数 Green <-> 平均正确率 Blue)
  const heatmapCardEl = containerEl.querySelector('#heatmap-card');
  containerEl.querySelectorAll('[data-heatmap-metric]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const nextMetric = btn.dataset.heatmapMetric === 'accuracy' ? 'accuracy' : 'sessions';
      if (nextMetric === recordsUiState.heatmapMetric) return;
      recordsUiState.heatmapMetric = nextMetric;
      const isAcc = nextMetric === 'accuracy';

      containerEl.querySelectorAll('[data-heatmap-metric]').forEach((b) => {
        b.classList.toggle('is-active', b.dataset.heatmapMetric === nextMetric);
      });
      if (heatmapCardEl) {
        heatmapCardEl.classList.toggle('is-accuracy-mode', isAcc);
      }
      if (gridEl && heatmapDays.length > 0) {
        gridEl.querySelectorAll('.heatmap-cell[data-heat-idx]').forEach((cellBtn) => {
          const idx = Number(cellBtn.dataset.heatIdx);
          const cell = heatmapDays[idx];
          if (!cell) return;
          const lvl = Math.max(0, Math.min(4, Number(isAcc ? cell.accuracy_level : cell.level) || 0));
          cellBtn.setAttribute('data-level', String(lvl));
          const label = isAcc
            ? `${cell.date}：平均正确率 ${cell.questions > 0 ? `${Math.round(cell.accuracy ?? 0)}%` : '暂无记录'}`
            : `${cell.date}：${cell.sessions ?? 0} 次练习（${cell.questions ?? 0} 题）`;
          cellBtn.setAttribute('aria-label', label);
          cellBtn.setAttribute('title', label);
        });
      }
      const subEl = containerEl.querySelector('#heatmap-subtitle');
      if (subEl && overview) {
        const pLabel = overview.selected_year ? `${overview.selected_year} 年` : '近一年';
        subEl.innerHTML = `${pLabel}共完成 <strong>${overview.period_sessions ?? 0}</strong> 次练习 · <strong>${overview.period_questions ?? 0}</strong> 题 · ${isAcc ? '按当日平均正确率着色' : '按当日练习次数着色'}`;
      }
      const minEl = containerEl.querySelector('#heatmap-legend-min');
      const maxEl = containerEl.querySelector('#heatmap-legend-max');
      if (minEl) minEl.textContent = isAcc ? '低' : '少';
      if (maxEl) maxEl.textContent = isAcc ? '高' : '多';
    });
  });

  // Heatmap Year Selector
  containerEl.querySelectorAll('[data-year-pick]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const raw = btn.dataset.yearPick;
      const nextYear = raw === '' ? null : Number(raw);
      if (nextYear === recordsUiState.selectedYear) return;
      recordsUiState.selectedYear = nextYear;
      containerEl.querySelectorAll('[data-year-pick]').forEach((b) => { b.disabled = true; });
      try {
        const nextOverview = await api.getActivityOverview(nextYear);
        paintRecords(containerEl, course, summary, sessions, mistakes, weakKps, nextOverview, navigate);
      } catch (err) {
        showToast(err.message || '切换热力图年份失败', 'error');
        containerEl.querySelectorAll('[data-year-pick]').forEach((b) => { b.disabled = false; });
      }
    });
  });

  // Daily Goal Quick Pills
  containerEl.querySelectorAll('[data-set-goal]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const nextGoal = Number(btn.dataset.setGoal);
      if (!nextGoal || nextGoal === overview?.daily_goal) return;
      containerEl.querySelectorAll('[data-set-goal]').forEach((b) => { b.disabled = true; });
      try {
        await api.setDailyGoal(nextGoal);
        const nextOverview = await api.getActivityOverview(recordsUiState.selectedYear);
        showToast(`每日目标已调整为 ${nextGoal} 题`, 'success');
        paintRecords(containerEl, course, summary, sessions, mistakes, weakKps, nextOverview, navigate);
      } catch (err) {
        showToast(err.message || '更新每日目标失败', 'error');
        containerEl.querySelectorAll('[data-set-goal]').forEach((b) => { b.disabled = false; });
      }
    });
  });

  // Multi-Course Switcher Cards
  containerEl.querySelectorAll('[data-switch-course]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const nextId = btn.dataset.switchCourse;
      if (!nextId || nextId === course.id) return;
      setCurrentCourseId(nextId);
      const nextCourse = state.courses.find((c) => c.id === nextId);
      const pillLabel = document.getElementById('course-pill-label');
      const pillDot = document.getElementById('course-pill-dot');
      if (pillLabel && nextCourse) {
        pillLabel.textContent = nextCourse.short_name || nextCourse.name;
      }
      if (pillDot && nextCourse?.accent_color) {
        pillDot.style.backgroundColor = nextCourse.accent_color;
      }
      renderRecordsView(containerEl, navigate);
    });
  });

  // Achievement & Quest Center interactive tabs & refresh
  bindAchievementCenterEvents(containerEl, overview);

  // Render Chart.js visualizations & observe theme switches
  buildRecordsCharts(containerEl, overview, course.id);
  if (overview) {
    recordsThemeObserver = new MutationObserver((muts) => {
      if (!containerEl.isConnected || !containerEl.querySelector('#chart-records-trend')) {
        cleanupRecordsVisuals();
        return;
      }
      if (muts.some((m) => m.attributeName === 'data-theme')) {
        buildRecordsCharts(containerEl, overview, course.id);
      }
    });
    recordsThemeObserver.observe(document.documentElement, { attributes: true });
  }

  containerEl.querySelector('#btn-drill-mistakes')?.addEventListener('click', async (e) => {
    const btn = e.currentTarget;
    btn.disabled = true;
    try {
      const session = await api.createQuizSession({
        course_id: course.id,
        mode: 'mistakes',
        total_count: Math.min(20, mistakeCount || 10),
        shuffle_options: getShuffleOptions(),
      });
      setActiveSessionId(course.id, session.session_id);
      navigate(`#/quiz/${session.session_id}`);
    } catch (err) {
      showToast(err.message || '创建错题练习失败', 'error');
      btn.disabled = false;
    }
  });

  containerEl.querySelectorAll('[data-session-jump]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const sid = btn.dataset.sessionJump;
      const st = btn.dataset.sessionStatus;
      navigate(st === 'completed' ? `#/report/${sid}` : `#/quiz/${sid}`);
    });
  });

  containerEl.querySelectorAll('[data-remove-mistake]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const qHash = btn.dataset.removeMistake;
      btn.disabled = true;
      try {
        await api.updateQuestionFlags(course.id, { q_hash: qHash, in_mistake_book: false });
        containerEl.querySelector(`[data-mistake-card="${CSS.escape(qHash)}"]`)?.remove();
        mistakeCount = Math.max(0, mistakeCount - 1);
        const topCnt = containerEl.querySelector('#records-mistake-count-top');
        const listCnt = containerEl.querySelector('#records-mistake-count-list');
        if (topCnt) topCnt.textContent = String(mistakeCount);
        if (listCnt) listCnt.textContent = String(mistakeCount);
        const drillBtn = containerEl.querySelector('#btn-drill-mistakes');
        if (drillBtn && mistakeCount === 0) drillBtn.disabled = true;
        if (mistakeCount === 0) {
          const listWrap = containerEl.querySelector('#records-mistakes-list');
          if (listWrap) listWrap.innerHTML = '<div class="empty-state" style="padding:28px 10px"><p>错题本空空如也，太棒了！</p></div>';
        }
        showToast('已从错题本移除', 'success');
      } catch (err) {
        showToast(err.message || '操作失败', 'error');
        btn.disabled = false;
      }
    });
  });
}

function modeLabel(mode) {
  switch (mode) {
    case 'random': return '随机练习';
    case 'custom': return '自定义练习';
    case 'mistakes': return '错题消灭';
    case 'retry_session': return '错题重练';
    default: return '专项练习';
  }
}
